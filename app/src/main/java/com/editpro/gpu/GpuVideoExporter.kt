package com.editpro.gpu

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.view.Surface
import com.editpro.effects.EffectDefinition
import com.editpro.media.ExportResult
import com.editpro.media.TimelineAudioEncoder
import com.editpro.model.AssetKind
import com.editpro.model.ExportSettings
import com.editpro.model.MediaAsset
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import com.editpro.model.formatTimecode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * GPU-accelerated MP4 exporter sharing the exact same [EditProGlRenderer] pipeline as live preview.
 *
 * Replaces the CPU `ARGB_8888` `getPixels()` + manual NV12 byte loop with
 * `MediaCodec.createInputSurface()` + `EglCore(recordable = true)` +
 * `EGLExt.eglPresentationTimeANDROID`.
 *
 * Reuses the existing untouched [TimelineAudioEncoder] in `com.editpro.media` for AAC audio.
 */
object GpuVideoExporter {

    suspend fun exportProjectToMp4(
        context: Context,
        projectName: String,
        clips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>,
        trackStates: Map<TimelineTrack, TrackState>,
        settings: ExportSettings,
        activeLook: EffectDefinition? = null,
        activeTransition: EffectDefinition? = null,
        onProgress: (Int, String) -> Unit
    ): ExportResult = withContext(Dispatchers.Default) {
        val started = TimelineEngine.starts(clips, assetsById)
        val visibleVisuals = started.filter { rc ->
            rc.clip.track.isVisual &&
                trackStates[rc.clip.track]?.hidden != true &&
                rc.clip.assetId != null &&
                assetsById.containsKey(rc.clip.assetId)
        }
        val visibleTexts = started.filter { rc ->
            rc.clip.track == TimelineTrack.TEXT && trackStates[rc.clip.track]?.hidden != true
        }
        if (visibleVisuals.isEmpty() && visibleTexts.isEmpty()) {
            return@withContext ExportResult(
                success = false,
                message = "Add at least one visible video, image, or text clip before exporting."
            )
        }

        val deviceRamGb = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(mi)
            if (mi.totalMem > 0L) (mi.totalMem / (1024L * 1024L * 1024L)).toInt().coerceAtLeast(1) else 8
        }.getOrDefault(8)

        val (width, height) = settings.resolvedDimensions(deviceRamGb = deviceRamGb)
        val fps = settings.fps.coerceIn(24, 60)
        val bitrate = ((width * height * fps * 0.14) * 0.88.pow((settings.crf - 18) / 2.0)).roundToInt()
            .coerceIn(800_000, 24_000_000)

        val totalProjectDur = TimelineEngine.calcProjectDuration(clips, assetsById)
        val fromSec = settings.rangeInSec ?: 0.0
        val toSec = settings.rangeOutSec ?: totalProjectDur
        val renderDuration = max(0.5, toSec - fromSec)
        val totalFrames = max(1, (renderDuration * fps).roundToInt())

        val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
        val safeTitle = projectName.replace(Regex("[^a-zA-Z0-9_-]+"), "_").take(40).ifEmpty { "EditPro" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outputFile = File(exportDir, "${safeTitle}_gpu_${stamp}.mp4")
        if (outputFile.exists()) outputFile.delete()

        onProgress(2, "Initializing GPU H.264 encoder (${width}×${height} @ ${fps}fps)…")

        val bitmapCache = mutableMapOf<String, Bitmap>()
        val videoRetrievers = mutableMapOf<String, MediaMetadataRetriever>()
        var eglCore: EglCore? = null
        var eglSurface: android.opengl.EGLSurface? = null
        var encoderSurface: Surface? = null
        var renderer: EditProGlRenderer? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            // Preload images and open retrievers for video clips
            for (rc in visibleVisuals) {
                val asset = assetsById[rc.clip.assetId] ?: continue
                val path = asset.localPath ?: continue
                if (asset.kind == AssetKind.IMAGE && !bitmapCache.containsKey(asset.id)) {
                    BitmapFactory.decodeFile(path)?.let { bitmapCache[asset.id] = it }
                } else if (asset.kind == AssetKind.VIDEO && !videoRetrievers.containsKey(asset.id)) {
                    val ret = MediaMetadataRetriever()
                    try {
                        ret.setDataSource(path)
                        videoRetrievers[asset.id] = ret
                    } catch (_: Exception) {
                        ret.release()
                    }
                }
            }

            // Reuse existing untouched TimelineAudioEncoder for stereo AAC audio
            val encodedAudio = try {
                TimelineAudioEncoder.encode(started, assetsById, trackStates, fromSec, fromSec + renderDuration)
            } catch (_: Exception) {
                null
            }

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            encoderSurface = encoder.createInputSurface()
            encoder.start()

            eglCore = EglCore(recordable = true)
            eglSurface = eglCore.createWindowSurface(encoderSurface)
            eglCore.makeCurrent(eglSurface)

            renderer = EditProGlRenderer().apply { init() }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var videoTrackIndex = -1
            var audioTrackIndex = -1
            var audioCursor = 0
            val bufferInfo = MediaCodec.BufferInfo()

            fun flushAudioUpTo(ptsUs: Long) {
                if (encodedAudio == null || audioTrackIndex < 0 || !muxerStarted) return
                while (audioCursor < encodedAudio.samples.size &&
                    encodedAudio.samples[audioCursor].ptsUs <= ptsUs
                ) {
                    val s = encodedAudio.samples[audioCursor++]
                    val aInfo = MediaCodec.BufferInfo().apply { set(0, s.data.size, s.ptsUs, s.flags) }
                    muxer.writeSampleData(audioTrackIndex, ByteBuffer.wrap(s.data), aInfo)
                }
            }

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) encoder.signalEndOfInputStream()
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) break
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> if (!muxerStarted) {
                            videoTrackIndex = muxer.addTrack(encoder.outputFormat)
                            if (encodedAudio != null) {
                                audioTrackIndex = muxer.addTrack(encodedAudio.format)
                            }
                            muxer.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            val data = encoder.getOutputBuffer(outIdx)
                            if (data != null && bufferInfo.size > 0 && muxerStarted &&
                                (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                data.position(bufferInfo.offset)
                                data.limit(bufferInfo.offset + bufferInfo.size)
                                flushAudioUpTo(bufferInfo.presentationTimeUs)
                                muxer.writeSampleData(videoTrackIndex, data, bufferInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            // Build ordered primary visual clips for detecting cut boundaries for 3D transitions
            val primaryVisuals = started
                .filter { it.clip.track == TimelineTrack.VIDEO && trackStates[it.clip.track]?.hidden != true }
                .sortedBy { it.start }

            for (frameIdx in 0..totalFrames) {
                coroutineContext.ensureActive()
                val tSec = fromSec + (frameIdx.toDouble() / fps)
                val ptsNanos = ((frameIdx.toDouble() / fps) * 1_000_000_000.0).toLong()

                renderer.clear(width, height)

                // Check if inside an active 3D transition between two adjacent VIDEO clips
                val transitionPair = if (activeTransition != null) {
                    findTransitionAt(primaryVisuals, tSec, activeTransition.durationSec)
                } else null

                if (transitionPair != null && activeTransition != null) {
                    val (outgoingRc, incomingRc, progress) = transitionPair
                    val outBmp = fetchFrame(outgoingRc, tSec, assetsById, bitmapCache, videoRetrievers)
                    val inBmp = fetchFrame(incomingRc, tSec, assetsById, bitmapCache, videoRetrievers)
                    val outAnim = TimelineEngine.animatedProps(outgoingRc.clip, tSec - outgoingRc.start)
                    val grade = GpuMath.resolveGrade(outAnim.filters, activeLook, outAnim.opacity)
                    renderer.drawTransition(
                        viewportW = width,
                        viewportH = height,
                        transition = activeTransition,
                        rawProgress = progress,
                        outgoing = outBmp,
                        incoming = inBmp,
                        grade = grade
                    )
                    if (assetsById[outgoingRc.clip.assetId]?.kind == AssetKind.VIDEO) outBmp?.recycle()
                    if (assetsById[incomingRc.clip.assetId]?.kind == AssetKind.VIDEO) inBmp?.recycle()

                    val overlayLayers = TimelineEngine.activeVisualLayers(started, tSec, trackStates)
                        .filter { it.clip.track != TimelineTrack.VIDEO }
                    for (rc in overlayLayers) {
                        val asset = rc.clip.assetId?.let { assetsById[it] } ?: continue
                        val localT = tSec - rc.start
                        val anim = TimelineEngine.animatedProps(rc.clip, localT)
                        val grade = GpuMath.resolveGrade(anim.filters, activeLook, anim.opacity)
                        val bmp = if (asset.kind == AssetKind.COLOR) null else {
                            fetchFrame(rc, tSec, assetsById, bitmapCache, videoRetrievers)
                        }
                        val flatRgba = if (asset.kind == AssetKind.COLOR) {
                            parseColorRgba(asset.colorHex ?: "#2678ff")
                        } else null
                        val sc = (anim.scale / 100.0).toFloat()
                        renderer.drawClip(
                            viewportW = width,
                            viewportH = height,
                            bitmap = bmp,
                            flatColorRgba = flatRgba,
                            tx = (anim.x / 100.0).toFloat(),
                            ty = (anim.y / 100.0).toFloat(),
                            rotZDeg = anim.rotation.toFloat(),
                            scaleX = sc * (if (rc.clip.flipH) -1f else 1f),
                            scaleY = sc * (if (rc.clip.flipV) -1f else 1f),
                            grade = grade
                        )
                        if (asset.kind == AssetKind.VIDEO) bmp?.recycle()
                    }
                } else {
                    val layers = TimelineEngine.activeVisualLayers(started, tSec, trackStates)
                    for (rc in layers) {
                        val asset = rc.clip.assetId?.let { assetsById[it] } ?: continue
                        val localT = tSec - rc.start
                        val anim = TimelineEngine.animatedProps(rc.clip, localT)
                        val grade = GpuMath.resolveGrade(anim.filters, activeLook, anim.opacity)
                        val bmp = if (asset.kind == AssetKind.COLOR) null else {
                            fetchFrame(rc, tSec, assetsById, bitmapCache, videoRetrievers)
                        }
                        val flatRgba = if (asset.kind == AssetKind.COLOR) {
                            parseColorRgba(asset.colorHex ?: "#2678ff")
                        } else null
                        val sc = (anim.scale / 100.0).toFloat()
                        renderer.drawClip(
                            viewportW = width,
                            viewportH = height,
                            bitmap = bmp,
                            flatColorRgba = flatRgba,
                            tx = (anim.x / 100.0).toFloat(),
                            ty = (anim.y / 100.0).toFloat(),
                            rotZDeg = anim.rotation.toFloat(),
                            scaleX = sc * (if (rc.clip.flipH) -1f else 1f),
                            scaleY = sc * (if (rc.clip.flipV) -1f else 1f),
                            grade = grade
                        )
                        if (asset.kind == AssetKind.VIDEO) bmp?.recycle()
                    }
                }

                // Draw active TEXT track overlay as a crisp transparent GPU texture
                val texts = visibleTexts.filter { tSec in it.start..it.end }
                if (texts.isNotEmpty()) {
                    val textBmp = renderTextOverlay(texts, tSec, width, height)
                    renderer.drawClip(
                        viewportW = width,
                        viewportH = height,
                        bitmap = textBmp
                    )
                    textBmp.recycle()
                }

                eglCore.setPresentationTime(eglSurface, ptsNanos)
                eglCore.swapBuffers(eglSurface)
                drainEncoder(endOfStream = false)

                val pct = min(99, ((frameIdx.toDouble() / totalFrames) * 100.0).roundToInt())
                if (frameIdx % 4 == 0 || frameIdx == totalFrames) {
                    onProgress(
                        pct,
                        "GPU GLES export: $pct% (${formatTimecode(tSec - fromSec)} / ${formatTimecode(renderDuration)})"
                    )
                }
            }

            drainEncoder(endOfStream = true)
            flushAudioUpTo(Long.MAX_VALUE)

            val sizeKb = max(1L, outputFile.length() / 1024L)
            onProgress(100, "GPU export complete ($sizeKb KB)")
            ExportResult(
                success = true,
                outputFile = outputFile,
                message = "Exported ${outputFile.name} ($sizeKb KB)"
            )
        } catch (e: CancellationException) {
            runCatching { outputFile.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { outputFile.delete() }
            ExportResult(
                success = false,
                message = "GPU export failed: ${e.message ?: e.javaClass.simpleName}"
            )
        } finally {
            renderer?.release()
            eglCore?.releaseSurface(eglSurface)
            eglCore?.release()
            encoderSurface?.release()
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            bitmapCache.values.forEach { runCatching { it.recycle() } }
            videoRetrievers.values.forEach { runCatching { it.release() } }
        }
    }

    private data class TransitionPair(
        val outgoing: com.editpro.model.ResolvedClip,
        val incoming: com.editpro.model.ResolvedClip,
        val progress: Float
    )

    private fun findTransitionAt(
        clips: List<com.editpro.model.ResolvedClip>,
        tSec: Double,
        durationSec: Double
    ): TransitionPair? {
        val half = max(0.05, durationSec / 2.0)
        for (i in 0 until clips.size - 1) {
            val outClip = clips[i]
            val inClip = clips[i + 1]
            val cut = outClip.end
            // Trigger across cuts that are adjacent or nearly touching
            if (kotlin.math.abs(inClip.start - cut) > 0.25) continue
            val winStart = cut - half
            val winEnd = cut + half
            if (tSec in winStart..winEnd) {
                val progress = ((tSec - winStart) / (winEnd - winStart)).toFloat().coerceIn(0f, 1f)
                return TransitionPair(outClip, inClip, progress)
            }
        }
        return null
    }

    private fun fetchFrame(
        rc: com.editpro.model.ResolvedClip,
        tSec: Double,
        assetsById: Map<String, MediaAsset>,
        bitmaps: Map<String, Bitmap>,
        retrievers: Map<String, MediaMetadataRetriever>
    ): Bitmap? {
        val asset = rc.clip.assetId?.let { assetsById[it] } ?: return null
        return when (asset.kind) {
            AssetKind.IMAGE -> bitmaps[asset.id]
            AssetKind.VIDEO -> {
                val ret = retrievers[asset.id] ?: return null
                val localT = (tSec - rc.start).coerceAtLeast(0.0)
                val targetUs = max(0L, ((rc.clip.trimIn + localT * rc.clip.speed) * 1_000_000.0).toLong())
                runCatching {
                    ret.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: ret.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull()
            }
            else -> null
        }
    }

    private fun renderTextOverlay(
        texts: List<com.editpro.model.ResolvedClip>,
        tSec: Double,
        width: Int,
        height: Int
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val scaleFactor = min(width / 1280f, height / 720f)
        for (rc in texts) {
            val anim = TimelineEngine.animatedProps(rc.clip, tSec - rc.start)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = runCatching { Color.parseColor(rc.clip.textColor) }.getOrDefault(Color.WHITE)
                alpha = ((anim.opacity / 100.0) * 255).roundToInt().coerceIn(0, 255)
                textSize = max(12f, rc.clip.fontSize * (anim.scale / 100.0).toFloat() * scaleFactor)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                if (rc.clip.shadow) setShadowLayer(8f, 0f, 3f, Color.argb(190, 0, 0, 0))
            }
            val cx = width / 2f + (anim.x / 100.0).toFloat() * width
            val cy = height / 2f + (anim.y / 100.0).toFloat() * height + paint.textSize * 0.35f
            canvas.drawText(rc.clip.text.ifEmpty { "Text" }, cx, cy, paint)
        }
        return bmp
    }

    private fun parseColorRgba(hex: String): FloatArray {
        val c = runCatching { Color.parseColor(hex) }.getOrDefault(Color.DKGRAY)
        return floatArrayOf(
            Color.red(c) / 255f,
            Color.green(c) / 255f,
            Color.blue(c) / 255f,
            Color.alpha(c) / 255f
        )
    }
}
