package com.editpro.gpu

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Pure-Kotlin helpers for zero-copy OES `SurfaceTexture` playback pacing and UV math.
 * Free of `android.*` dependencies so every decision is directly unit-testable on JVM.
 */
object OesVideoMath {

    enum class SeekAction {
        NONE,
        FAST_SYNC_SEEK,
        PRECISE_SEEK
    }

    /**
     * Composes `out = stMatrix * FLIP_V_MATRIX` (column-major 4x4) so `PrimitiveGeometry`'s
     * top-down Bitmap UVs (`v=0` top, `v=1` bottom) map accurately onto Android's bottom-up
     * `SurfaceTexture` coordinate space before applying crop/orientation transforms.
     */
    fun composeOesTexMatrix(stMatrix: FloatArray, out: FloatArray) {
        if (stMatrix.size < 16 || out.size < 16) return
        // FLIP_V_MATRIX maps (u, v, 0, 1) -> (u, 1 - v, 0, 1).
        // Column 0: unchanged
        out[0] = stMatrix[0]
        out[1] = stMatrix[1]
        out[2] = stMatrix[2]
        out[3] = stMatrix[3]
        // Column 1: negated (v -> -v)
        out[4] = -stMatrix[4]
        out[5] = -stMatrix[5]
        out[6] = -stMatrix[6]
        out[7] = -stMatrix[7]
        // Column 2: unchanged
        out[8] = stMatrix[8]
        out[9] = stMatrix[9]
        out[10] = stMatrix[10]
        out[11] = stMatrix[11]
        // Column 3: shifted by column 1 (+1 in v)
        out[12] = stMatrix[12] + stMatrix[4]
        out[13] = stMatrix[13] + stMatrix[5]
        out[14] = stMatrix[14] + stMatrix[6]
        out[15] = stMatrix[15] + stMatrix[7]
    }

    /** Decides whether the decoder should seek or keep streaming sequentially. */
    fun decideSeekAction(
        targetUs: Long,
        lastPtsUs: Long,
        isPlaying: Boolean,
        playbackRate: Double
    ): SeekAction {
        if (lastPtsUs == Long.MIN_VALUE) {
            return if (isPlaying) SeekAction.FAST_SYNC_SEEK else SeekAction.PRECISE_SEEK
        }
        val deltaUs = targetUs - lastPtsUs
        // During forward playback, never seek unless we jumped backward or far forward (> 650ms).
        if (isPlaying && playbackRate > 0.0) {
            if (deltaUs < -120_000L || deltaUs > 650_000L) return SeekAction.FAST_SYNC_SEEK
            return SeekAction.NONE
        }
        // Reverse shuttle steps back via fast keyframes so scrubbing/JKL reverse stays responsive.
        if (isPlaying && playbackRate < 0.0) {
            if (abs(deltaUs) > 40_000L) return SeekAction.FAST_SYNC_SEEK
            return SeekAction.NONE
        }
        // Paused / scrubbing: only seek if moved meaningfully from last rendered frame.
        return if (abs(deltaUs) > 25_000L) {
            if (deltaUs > 0L && deltaUs <= 500_000L) SeekAction.NONE else SeekAction.PRECISE_SEEK
        } else {
            SeekAction.NONE
        }
    }

    /** Returns true when a decoded frame at [ptsUs] is too far behind [targetUs] and should be dropped. */
    fun shouldDropFrame(
        ptsUs: Long,
        targetUs: Long,
        isPlaying: Boolean,
        playbackRate: Double
    ): Boolean {
        if (isPlaying && playbackRate > 0.0) {
            val lagToleranceUs = if (playbackRate > 1.5) 45_000L else 70_000L
            return ptsUs < targetUs - lagToleranceUs
        }
        if (!isPlaying) {
            return ptsUs < targetUs - 20_000L
        }
        return false
    }

    /** Returns how many milliseconds to wait before presenting a frame that is ahead of [targetUs]. */
    fun waitDelayMs(
        ptsUs: Long,
        targetUs: Long,
        isPlaying: Boolean,
        playbackRate: Double
    ): Long {
        if (!isPlaying || playbackRate <= 0.0) return 0L
        val aheadUs = ptsUs - targetUs
        if (aheadUs <= 4_000L) return 0L
        val realAheadMs = ((aheadUs / 1_000.0) / playbackRate.coerceAtLeast(0.1)).toLong()
        return realAheadMs.coerceIn(1L, 25L)
    }
}

/**
 * Zero-copy hardware video decoder rendering directly into a `Surface(SurfaceTexture)` backed by
 * `GL_TEXTURE_EXTERNAL_OES`.
 *
 * This eliminates the CPU readback bottleneck (`getOutputImage` -> YUV->RGB Kotlin loop ->
 * `Bitmap` -> `glTexImage2D`) so 8-minute / 4K videos play and scrub at native 60/90/120 Hz on
 * the hardware video DSP + GPU shader pipeline.
 */
class SurfaceVideoDecoder(
    val assetId: String,
    private val path: String,
    private val surfaceTexture: SurfaceTexture,
    private val onFrameAvailable: () -> Unit
) {
    private val targetUs = AtomicLong(0L)
    private val isPlaying = AtomicBoolean(false)
    private val playbackRateBits = AtomicLong(java.lang.Double.doubleToRawLongBits(1.0))
    private val released = AtomicBoolean(false)
    private val wakeFlag = AtomicBoolean(false)
    private val frameReadyForGl = AtomicBoolean(false)
    private val signalLock = Object()

    @Volatile
    var isFailed: Boolean = false
        private set

    @Volatile
    var hasRenderedFrame: Boolean = false
        private set

    @Volatile
    var rotationDegrees: Int = 0
        private set

    @Volatile
    var videoWidth: Int = 0
        private set

    @Volatile
    var videoHeight: Int = 0
        private set

    @Volatile
    private var lastRenderedPtsUs: Long = Long.MIN_VALUE

    private var surface: Surface? = null
    private var workerThread: Thread? = null

    init {
        surfaceTexture.setOnFrameAvailableListener {
            frameReadyForGl.set(true)
            hasRenderedFrame = true
            onFrameAvailable()
        }
    }

    fun start(initialTimeUs: Long, playing: Boolean, rate: Double) {
        targetUs.set(initialTimeUs.coerceAtLeast(0L))
        isPlaying.set(playing)
        playbackRateBits.set(java.lang.Double.doubleToRawLongBits(rate))
        val t = Thread({ runLoop() }, "EditPro-OES-Decode-$assetId").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY + 1
        }
        workerThread = t
        t.start()
    }

    fun updateTarget(timeUs: Long, playing: Boolean, rate: Double) {
        val clamped = timeUs.coerceAtLeast(0L)
        val prevPlaying = isPlaying.getAndSet(playing)
        val prevTarget = targetUs.getAndSet(clamped)
        playbackRateBits.set(java.lang.Double.doubleToRawLongBits(rate))
        if (prevPlaying != playing || abs(clamped - prevTarget) > 15_000L) {
            wakeWorker()
        }
    }

    /** Called ONLY on the GL thread to latch the newest hardware buffer into the OES texture. */
    fun updateTexImageIfReady(stMatrix: FloatArray, composedMatrix: FloatArray): Boolean {
        if (released.get() || isFailed) return hasRenderedFrame
        if (frameReadyForGl.getAndSet(false)) {
            runCatching {
                surfaceTexture.updateTexImage()
                surfaceTexture.getTransformMatrix(stMatrix)
                OesVideoMath.composeOesTexMatrix(stMatrix, composedMatrix)
            }
        }
        return hasRenderedFrame
    }

    private fun wakeWorker() {
        synchronized(signalLock) {
            wakeFlag.set(true)
            signalLock.notifyAll()
        }
    }

    private fun awaitSignal(timeoutMs: Long) {
        if (timeoutMs <= 0L || released.get()) return
        synchronized(signalLock) {
            if (!wakeFlag.getAndSet(false) && !released.get()) {
                runCatching { signalLock.wait(timeoutMs) }
            }
        }
    }

    private fun runLoop() {
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        var outSurface: Surface? = null
        try {
            val ex = MediaExtractor()
            ex.setDataSource(path)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) {
                ex.release()
                isFailed = true
                return
            }
            ex.selectTrack(trackIndex)

            if (format.containsKey(MediaFormat.KEY_WIDTH)) videoWidth = format.getInteger(MediaFormat.KEY_WIDTH)
            if (format.containsKey(MediaFormat.KEY_HEIGHT)) videoHeight = format.getInteger(MediaFormat.KEY_HEIGHT)
            if (format.containsKey(MediaFormat.KEY_ROTATION)) rotationDegrees = format.getInteger(MediaFormat.KEY_ROTATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1) }
            }

            outSurface = Surface(surfaceTexture)
            surface = outSurface

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val dec = MediaCodec.createDecoderByType(mime)
            dec.configure(format, outSurface, null, 0)
            dec.start()
            extractor = ex
            codec = dec

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var reachedEof = false
            var seekMode = OesVideoMath.SeekAction.NONE
            var lastHandledTargetUs = Long.MIN_VALUE

            while (!released.get()) {
                val curTargetUs = targetUs.get()
                val playing = isPlaying.get()
                val rate = java.lang.Double.longBitsToDouble(playbackRateBits.get())

                // When paused and already rendered at the target frame, sleep with zero CPU usage.
                if (!playing && hasRenderedFrame && lastHandledTargetUs != Long.MIN_VALUE &&
                    abs(curTargetUs - lastHandledTargetUs) < 20_000L
                ) {
                    awaitSignal(40L)
                    continue
                }

                val action = OesVideoMath.decideSeekAction(curTargetUs, lastRenderedPtsUs, playing, rate)
                if (action != OesVideoMath.SeekAction.NONE) {
                    val flag = if (action == OesVideoMath.SeekAction.FAST_SYNC_SEEK) {
                        MediaExtractor.SEEK_TO_CLOSEST_SYNC
                    } else {
                        MediaExtractor.SEEK_TO_PREVIOUS_SYNC
                    }
                    ex.seekTo(curTargetUs, flag)
                    dec.flush()
                    inputDone = false
                    reachedEof = false
                    lastRenderedPtsUs = Long.MIN_VALUE
                    seekMode = action
                }

                if (reachedEof && playing && rate > 0.0) {
                    awaitSignal(24L)
                    continue
                }

                if (!inputDone) {
                    val inIdx = dec.dequeueInputBuffer(2_500L)
                    if (inIdx >= 0) {
                        val buf = dec.getInputBuffer(inIdx)
                        if (buf != null) {
                            buf.clear()
                            val size = ex.readSampleData(buf, 0)
                            if (size < 0) {
                                dec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                dec.queueInputBuffer(inIdx, 0, size, ex.sampleTime, 0)
                                ex.advance()
                            }
                        } else {
                            dec.queueInputBuffer(inIdx, 0, 0, 0L, 0)
                        }
                    }
                }

                val outIdx = dec.dequeueOutputBuffer(bufferInfo, 2_500L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        runCatching {
                            val fmt = dec.outputFormat
                            if (fmt.containsKey(MediaFormat.KEY_WIDTH)) videoWidth = fmt.getInteger(MediaFormat.KEY_WIDTH)
                            if (fmt.containsKey(MediaFormat.KEY_HEIGHT)) videoHeight = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                        }
                    }
                    outIdx >= 0 -> {
                        val pts = bufferInfo.presentationTimeUs
                        val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val latestTarget = targetUs.get()
                        val latestPlaying = isPlaying.get()
                        val latestRate = java.lang.Double.longBitsToDouble(playbackRateBits.get())

                        if (bufferInfo.size <= 0) {
                            dec.releaseOutputBuffer(outIdx, false)
                        } else {
                            val drop = when {
                                seekMode == OesVideoMath.SeekAction.FAST_SYNC_SEEK -> false
                                !latestPlaying && isEos -> false
                                else -> OesVideoMath.shouldDropFrame(pts, latestTarget, latestPlaying, latestRate)
                            }
                            if (drop) {
                                dec.releaseOutputBuffer(outIdx, false)
                            } else {
                                val waitMs = if (seekMode == OesVideoMath.SeekAction.NONE) {
                                    OesVideoMath.waitDelayMs(pts, latestTarget, latestPlaying, latestRate)
                                } else 0L
                                if (waitMs > 0L) {
                                    awaitSignal(waitMs)
                                }
                                if (!released.get()) {
                                    // Zero-copy hardware render straight into SurfaceTexture!
                                    dec.releaseOutputBuffer(outIdx, true)
                                    lastRenderedPtsUs = pts
                                    lastHandledTargetUs = latestTarget
                                    seekMode = OesVideoMath.SeekAction.NONE
                                } else {
                                    dec.releaseOutputBuffer(outIdx, false)
                                }
                            }
                        }

                        if (isEos) {
                            reachedEof = true
                            lastHandledTargetUs = latestTarget
                        }
                    }
                }
            }
        } catch (_: Throwable) {
            if (!released.get()) {
                isFailed = true
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor?.release() }
            runCatching { outSurface?.release() }
            surface = null
            runCatching { surfaceTexture.setOnFrameAvailableListener(null) }
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        wakeWorker()
        runCatching { workerThread?.join(450L) }
        workerThread = null
    }
}
