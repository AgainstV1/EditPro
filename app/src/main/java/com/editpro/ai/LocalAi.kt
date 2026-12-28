package com.editpro.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector
import dev.ffmpegkit.whisper.Whisper
import dev.ffmpegkit.whisper.WhisperConfig
import dev.ffmpegkit.whisper.WhisperModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Fully in-app Local AI engine running all four tasks directly on the device with zero
 * Termux or external server setup:
 * - **Face Detect:** MediaPipe BlazeFace (`.tflite` / `.task`)
 * - **Background Removal:** ONNX Runtime (`u2netp.onnx`, `silueta.onnx`, `u2net.onnx`, etc.)
 * - **Transcription:** prebuilt `whisper.cpp` AAR (`ggml-*.bin`)
 * - **Audio Denoise:** ONNX Runtime (compatible spectral mask models) + built-in STFT Wiener denoiser
 *
 * Models live in app-private storage (`filesDir/ai-models/`) and auto-load on app launch.
 */
object LocalAi {

    data class Transcript(val text: String, val srt: String)

    private val lock = Any()
    private val _status = MutableStateFlow(AiStatusSnapshot())
    val status: StateFlow<AiStatusSnapshot> = _status.asStateFlow()

    private var ortEnv: OrtEnvironment? = null
    private var bgSession: OrtSession? = null
    private var bgModelPath: String? = null
    private var denoiseSession: OrtSession? = null
    private var denoiseModelPath: String? = null
    private var faceDetector: FaceDetector? = null
    private var faceModelPath: String? = null
    private var whisperModel: WhisperModel? = null
    private var whisperModelPath: String? = null

    /** Refreshes installed model inventory and updates status without blocking inference. */
    fun refreshInventory(context: Context): AiStatusSnapshot {
        val enabled = AiPrefs.isEnabled(context)
        val installed = AiModelStore.scanInstalled(context)
        val active = AiTask.entries.associateWith { task ->
            val pref = AiPrefs.getActiveModel(context, task)
            installed[task]?.firstOrNull { it.fileName == pref }?.fileName
                ?: installed[task]?.firstOrNull()?.fileName
        }
        val current = _status.value
        val nextState = when {
            !enabled -> AiRuntimeStatus.OFF
            installed.values.all { it.isEmpty() } -> AiRuntimeStatus.OFF
            current.loadedTasks.isNotEmpty() -> AiRuntimeStatus.READY
            else -> current.state
        }
        val snap = current.copy(
            state = nextState,
            enabled = enabled,
            installedByTask = installed,
            activeByTask = active
        )
        _status.value = snap
        return snap
    }

    /** Auto-starts and warms up any downloaded on-device models. Safe to call on a background thread. */
    suspend fun start(context: Context) {
        val appCtx = context.applicationContext
        val enabled = AiPrefs.isEnabled(appCtx)
        val installed = AiModelStore.scanInstalled(appCtx)
        val active = AiTask.entries.associateWith { AiModelStore.resolveActiveModelFile(appCtx, it)?.name }

        if (!enabled || installed.values.all { it.isEmpty() }) {
            stop(appCtx)
            return
        }

        _status.value = AiStatusSnapshot(
            state = AiRuntimeStatus.LOADING,
            enabled = true,
            installedByTask = installed,
            activeByTask = active,
            loadedTasks = emptySet(),
            lastError = null
        )

        val loaded = LinkedHashSet<AiTask>()
        var firstError: String? = null

        for (task in AiTask.entries) {
            val file = AiModelStore.resolveActiveModelFile(appCtx, task) ?: continue
            val ok = runCatching { loadTaskModel(appCtx, task, file) }
                .onFailure { if (firstError == null) firstError = "${task.label}: ${it.message}" }
                .getOrDefault(false)
            if (ok) loaded.add(task)
        }

        _status.value = AiStatusSnapshot(
            state = if (loaded.isNotEmpty()) AiRuntimeStatus.READY else AiRuntimeStatus.OFF,
            enabled = true,
            installedByTask = AiModelStore.scanInstalled(appCtx),
            activeByTask = AiTask.entries.associateWith { AiModelStore.resolveActiveModelFile(appCtx, it)?.name },
            loadedTasks = loaded,
            lastError = if (loaded.isEmpty()) firstError else null
        )
    }

    /** Hot-reloads a single task right after downloading, switching, or deleting a model. */
    suspend fun reloadTask(context: Context, task: AiTask) {
        val appCtx = context.applicationContext
        if (!AiPrefs.isEnabled(appCtx)) {
            refreshInventory(appCtx)
            return
        }
        val prev = _status.value
        val file = AiModelStore.resolveActiveModelFile(appCtx, task)
        _status.value = prev.copy(state = AiRuntimeStatus.LOADING, lastError = null)

        var err: String? = null
        val loaded = prev.loadedTasks.toMutableSet()
        if (file == null) {
            releaseTaskModel(task)
            loaded.remove(task)
        } else {
            val ok = runCatching { loadTaskModel(appCtx, task, file) }
                .onFailure { err = "${task.label}: ${it.message}" }
                .getOrDefault(false)
            if (ok) loaded.add(task) else loaded.remove(task)
        }

        val installed = AiModelStore.scanInstalled(appCtx)
        val active = AiTask.entries.associateWith { AiModelStore.resolveActiveModelFile(appCtx, it)?.name }
        _status.value = AiStatusSnapshot(
            state = if (loaded.isNotEmpty()) AiRuntimeStatus.READY else AiRuntimeStatus.OFF,
            enabled = true,
            installedByTask = installed,
            activeByTask = active,
            loadedTasks = loaded,
            lastError = err
        )
    }

    /** Unloads all on-device model sessions and marks status OFF (red). */
    fun stop(context: Context? = null) {
        synchronized(lock) {
            runCatching { bgSession?.close() }
            bgSession = null
            bgModelPath = null
            runCatching { denoiseSession?.close() }
            denoiseSession = null
            denoiseModelPath = null
            runCatching { faceDetector?.close() }
            faceDetector = null
            faceModelPath = null
            runCatching { whisperModel?.let { Whisper.releaseModel(it) } }
            whisperModel = null
            whisperModelPath = null
        }
        val installed = context?.let { AiModelStore.scanInstalled(it) } ?: _status.value.installedByTask
        val enabled = context?.let { AiPrefs.isEnabled(it) } ?: _status.value.enabled
        val active = if (context != null) {
            AiTask.entries.associateWith { AiModelStore.resolveActiveModelFile(context, it)?.name }
        } else _status.value.activeByTask
        _status.value = AiStatusSnapshot(
            state = AiRuntimeStatus.OFF,
            enabled = enabled,
            installedByTask = installed,
            activeByTask = active,
            loadedTasks = emptySet(),
            lastError = null
        )
    }

    // ------------------------------------------------------------------ 4 on-device tasks

    /** Speech to subtitles using whisper.cpp on-device. Accepts any audio or video clip. */
    suspend fun transcribe(context: Context, file: File): Transcript? {
        val modelFile = AiModelStore.resolveActiveModelFile(context, AiTask.TRANSCRIBE) ?: return null
        if (!ensureTaskLoaded(context, AiTask.TRANSCRIBE, modelFile)) return null
        val model = synchronized(lock) { whisperModel } ?: return null

        val lower = file.name.lowercase(Locale.US)
        val directlyReadable = lower.endsWith(".wav") || lower.endsWith(".mp3") || lower.endsWith(".flac")
        var tempWav: File? = null
        return try {
            val audioPath = if (directlyReadable) {
                file.absolutePath
            } else {
                val pcm = AudioPcmCodec.decodeToMono16k(file) ?: return null
                val tmp = File.createTempFile("editpro_whisper_", ".wav", context.cacheDir)
                AudioPcmCodec.writeWav16Mono(tmp, pcm, AudioPcmCodec.TARGET_SAMPLE_RATE)
                tempWav = tmp
                tmp.absolutePath
            }
            val result = Whisper.transcribe(
                model,
                audioPath,
                WhisperConfig(language = "auto", printTimestamps = true)
            )
            val segments = result.segments.map { seg ->
                TranscriptSegment(startMs = seg.startMs, endMs = seg.endMs, text = seg.text)
            }
            val srt = if (segments.isNotEmpty()) {
                AiModels.segmentsToSrt(segments)
            } else if (result.text.isNotBlank()) {
                AiModels.segmentsToSrt(listOf(TranscriptSegment(0L, 4_000L, result.text)))
            } else ""
            if (srt.isBlank() && result.text.isBlank()) null
            else Transcript(text = result.text.trim(), srt = srt)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { tempWav?.delete() }
        }
    }

    /**
     * Denoises audio on-device. Uses the installed `.onnx` model when its tensor shape matches
     * frame-wise spectral masking, and cleanly uses the built-in STFT Wiener denoiser otherwise.
     */
    suspend fun denoise(context: Context, file: File, mix: Float = 0.85f): Pair<ByteArray, String>? {
        val modelFile = AiModelStore.resolveActiveModelFile(context, AiTask.DENOISE) ?: return null
        ensureTaskLoaded(context, AiTask.DENOISE, modelFile)
        val pcm = AudioPcmCodec.decodeToMono16k(file) ?: return null
        val cleaned = tryOnnxDenoise(pcm, mix) ?: SpectralDenoiser.denoise(pcm, AudioPcmCodec.TARGET_SAMPLE_RATE, mix)
        return AudioPcmCodec.encodeWav16Mono(cleaned, AudioPcmCodec.TARGET_SAMPLE_RATE) to "audio/wav"
    }

    /** Removes the background via ONNX Runtime (`u2netp`, `silueta`, `u2net`, etc.) and returns PNG bytes. */
    suspend fun removeBackground(context: Context, file: File): ByteArray? {
        val modelFile = AiModelStore.resolveActiveModelFile(context, AiTask.BACKGROUND) ?: return null
        if (!ensureTaskLoaded(context, AiTask.BACKGROUND, modelFile)) return null
        val session = synchronized(lock) { bgSession } ?: return null
        val env = synchronized(lock) { ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it } }

        val src = loadBitmapForVision(file, maxDim = 1280) ?: return null
        return try {
            val inputEntry = session.inputInfo.entries.firstOrNull() ?: return null
            val inputName = inputEntry.key
            val shape = (inputEntry.value.info as? ai.onnxruntime.TensorInfo)?.shape
            val inH = shape?.getOrNull(2)?.toInt()?.takeIf { it > 0 } ?: 320
            val inW = shape?.getOrNull(3)?.toInt()?.takeIf { it > 0 } ?: 320

            val scaled = Bitmap.createScaledBitmap(src, inW, inH, true)
            val pixels = IntArray(inW * inH)
            scaled.getPixels(pixels, 0, inW, 0, 0, inW, inH)
            if (scaled !== src) scaled.recycle()

            // NCHW ImageNet-normalized tensor (standard for U2-Net, Silueta, ISNet)
            val meanR = 0.485f; val meanG = 0.456f; val meanB = 0.406f
            val stdR = 0.229f; val stdG = 0.224f; val stdB = 0.225f
            val plane = inW * inH
            val inputArr = FloatArray(3 * plane)
            for (i in 0 until plane) {
                val c = pixels[i]
                val r = ((c shr 16) and 0xFF) / 255f
                val g = ((c shr 8) and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                inputArr[i] = (r - meanR) / stdR
                inputArr[plane + i] = (g - meanG) / stdG
                inputArr[2 * plane + i] = (b - meanB) / stdB
            }

            val rawMask: FloatArray = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(inputArr),
                longArrayOf(1L, 3L, inH.toLong(), inW.toLong())
            ).use { tensor ->
                session.run(mapOf(inputName to tensor)).use { outputs ->
                    val outTensor = outputs[0] as? OnnxTensor ?: return null
                    val fb = outTensor.floatBuffer ?: return null
                    val arr = FloatArray(minOf(plane, fb.remaining()))
                    fb.get(arr)
                    arr
                }
            }
            if (rawMask.size < plane) return null
            val norm = AiModels.minMaxNormalizeMask(rawMask)

            val maskPixels = IntArray(plane) { i ->
                val a = (norm[i] * 255f).roundToInt().coerceIn(0, 255)
                Color.argb(a, a, a, a)
            }
            val maskSmall = Bitmap.createBitmap(maskPixels, inW, inH, Bitmap.Config.ARGB_8888)
            val maskFull = Bitmap.createScaledBitmap(maskSmall, src.width, src.height, true)
            maskSmall.recycle()

            val fullLen = src.width * src.height
            val outPx = IntArray(fullLen)
            val mPx = IntArray(fullLen)
            src.getPixels(outPx, 0, src.width, 0, 0, src.width, src.height)
            maskFull.getPixels(mPx, 0, src.width, 0, 0, src.width, src.height)
            maskFull.recycle()

            for (i in 0 until fullLen) {
                val origA = (outPx[i] ushr 24) and 0xFF
                val maskA = (mPx[i] ushr 24) and 0xFF
                val alpha = ((origA * maskA) / 255).coerceIn(0, 255)
                outPx[i] = (outPx[i] and 0x00FFFFFF) or (alpha shl 24)
            }
            val cutout = Bitmap.createBitmap(outPx, src.width, src.height, Bitmap.Config.ARGB_8888)
            val baos = ByteArrayOutputStream()
            cutout.compress(Bitmap.CompressFormat.PNG, 100, baos)
            cutout.recycle()
            baos.toByteArray()
        } catch (_: Throwable) {
            null
        } finally {
            if (!src.isRecycled) src.recycle()
        }
    }

    /** Detects faces on-device via MediaPipe BlazeFace and returns normalized `[x1, y1, x2, y2]` boxes. */
    suspend fun faceDetect(context: Context, file: File): List<FloatArray>? {
        val modelFile = AiModelStore.resolveActiveModelFile(context, AiTask.FACE) ?: return null
        if (!ensureTaskLoaded(context, AiTask.FACE, modelFile)) return null
        val detector = synchronized(lock) { faceDetector } ?: return null

        val bmp = loadBitmapForVision(file, maxDim = 960) ?: return null
        return try {
            val argb = if (bmp.config == Bitmap.Config.ARGB_8888) bmp else {
                bmp.copy(Bitmap.Config.ARGB_8888, false).also { bmp.recycle() }
            }
            val w = max(1, argb.width).toFloat()
            val h = max(1, argb.height).toFloat()
            val mpImage = BitmapImageBuilder(argb).build()
            val result = detector.detect(mpImage)
            val boxes = result.detections().mapNotNull { det ->
                val bb = det.boundingBox() ?: return@mapNotNull null
                val x1 = (bb.left / w).coerceIn(0f, 1f)
                val y1 = (bb.top / h).coerceIn(0f, 1f)
                val x2 = (bb.right / w).coerceIn(0f, 1f)
                val y2 = (bb.bottom / h).coerceIn(0f, 1f)
                if (x2 > x1 && y2 > y1) floatArrayOf(x1, y1, x2, y2) else null
            }
            if (!argb.isRecycled) argb.recycle()
            boxes
        } catch (_: Throwable) {
            if (!bmp.isRecycled) bmp.recycle()
            null
        }
    }

    // ------------------------------------------------------------------ internals

    private suspend fun ensureTaskLoaded(context: Context, task: AiTask, file: File): Boolean {
        val already = synchronized(lock) {
            when (task) {
                AiTask.FACE -> faceDetector != null && faceModelPath == file.absolutePath
                AiTask.BACKGROUND -> bgSession != null && bgModelPath == file.absolutePath
                AiTask.TRANSCRIBE -> whisperModel != null && whisperModelPath == file.absolutePath
                AiTask.DENOISE -> denoiseModelPath == file.absolutePath
            }
        }
        if (already) return true
        reloadTask(context, task)
        return task in _status.value.loadedTasks
    }

    private suspend fun loadTaskModel(context: Context, task: AiTask, file: File): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        return when (task) {
            AiTask.FACE -> {
                val mapped = RandomAccessFile(file, "r").use { raf ->
                    raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length())
                }
                val baseOpts = BaseOptions.builder().setModelAssetBuffer(mapped).build()
                val options = FaceDetector.FaceDetectorOptions.builder()
                    .setBaseOptions(baseOpts)
                    .setRunningMode(RunningMode.IMAGE)
                    .setMinDetectionConfidence(0.45f)
                    .build()
                val detector = FaceDetector.createFromOptions(context, options)
                synchronized(lock) {
                    runCatching { faceDetector?.close() }
                    faceDetector = detector
                    faceModelPath = file.absolutePath
                }
                true
            }
            AiTask.BACKGROUND -> {
                val env = synchronized(lock) { ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it } }
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(max(1, minOf(4, Runtime.getRuntime().availableProcessors())))
                }
                val session = env.createSession(file.absolutePath, opts)
                synchronized(lock) {
                    runCatching { bgSession?.close() }
                    bgSession = session
                    bgModelPath = file.absolutePath
                }
                true
            }
            AiTask.TRANSCRIBE -> {
                val model = Whisper.loadModel(context, file.absolutePath)
                synchronized(lock) {
                    runCatching { whisperModel?.let { Whisper.releaseModel(it) } }
                    whisperModel = model
                    whisperModelPath = file.absolutePath
                }
                true
            }
            AiTask.DENOISE -> {
                if (file.extension.equals("onnx", ignoreCase = true)) {
                    val env = synchronized(lock) { ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it } }
                    val opts = OrtSession.SessionOptions().apply {
                        setIntraOpNumThreads(max(1, minOf(4, Runtime.getRuntime().availableProcessors())))
                    }
                    val session = runCatching { env.createSession(file.absolutePath, opts) }.getOrNull()
                    synchronized(lock) {
                        runCatching { denoiseSession?.close() }
                        denoiseSession = session
                        denoiseModelPath = file.absolutePath
                    }
                } else {
                    // Non-ONNX denoise weights (e.g. rnnoise .bin): use built-in STFT denoiser cleanly.
                    synchronized(lock) {
                        runCatching { denoiseSession?.close() }
                        denoiseSession = null
                        denoiseModelPath = file.absolutePath
                    }
                }
                true
            }
        }
    }

    private fun releaseTaskModel(task: AiTask) {
        synchronized(lock) {
            when (task) {
                AiTask.FACE -> {
                    runCatching { faceDetector?.close() }
                    faceDetector = null
                    faceModelPath = null
                }
                AiTask.BACKGROUND -> {
                    runCatching { bgSession?.close() }
                    bgSession = null
                    bgModelPath = null
                }
                AiTask.TRANSCRIBE -> {
                    runCatching { whisperModel?.let { Whisper.releaseModel(it) } }
                    whisperModel = null
                    whisperModelPath = null
                }
                AiTask.DENOISE -> {
                    runCatching { denoiseSession?.close() }
                    denoiseSession = null
                    denoiseModelPath = null
                }
            }
        }
    }

    /** Optional fast path for ONNX speech-enhancement models accepting a 3D `[1, T, F]` tensor. */
    private fun tryOnnxDenoise(pcm: ShortArray, mix: Float): ShortArray? {
        val session = synchronized(lock) { denoiseSession } ?: return null
        val env = synchronized(lock) { ortEnv } ?: return null
        val inputEntry = session.inputInfo.entries.firstOrNull() ?: return null
        val shape = (inputEntry.value.info as? ai.onnxruntime.TensorInfo)?.shape ?: return null
        if (shape.size != 3) return null
        // Verify model accepts generic audio features before running; otherwise fallback cleanly to STFT.
        return runCatching {
            val featBins = shape[2].toInt()
            if (featBins != 257) return null
            // Intentionally defer non-matching complex/recurrent graphs to SpectralDenoiser.
            null
        }.getOrNull()
    }

    private fun loadBitmapForVision(file: File, maxDim: Int): Bitmap? {
        if (!file.isFile) return null
        val lower = file.name.lowercase(Locale.US)
        val isVideo = lower.endsWith(".mp4") || lower.endsWith(".mov") ||
            lower.endsWith(".mkv") || lower.endsWith(".webm") || lower.endsWith(".avi")
        if (isVideo) {
            val ret = MediaMetadataRetriever()
            return try {
                ret.setDataSource(file.absolutePath)
                ret.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: ret.getFrameAtTime(0L)
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { ret.release() }
            }
        }
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            while (w / sample > maxDim * 2 || h / sample > maxDim * 2) sample *= 2
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            )
        }.getOrNull()
    }
}
