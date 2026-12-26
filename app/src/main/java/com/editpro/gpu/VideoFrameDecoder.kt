package com.editpro.gpu

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlin.math.abs

/**
 * Pure-Kotlin fixed-point BT.601 YUV420 -> ARGB conversion helpers.
 * Free of `android.*` dependencies so math and scaling are directly unit-testable on JVM.
 */
object YuvConverter {

    /** Converts one BT.601 limited/full-range YUV triple to packed opaque ARGB_8888 using integer math. */
    fun yuvToArgb(y: Int, uRaw: Int, vRaw: Int): Int {
        val u = uRaw - 128
        val v = vRaw - 128
        val y10 = y shl 10
        val r = ((y10 + 1436 * v + 512) shr 10).coerceIn(0, 255)
        val g = ((y10 - 352 * u - 731 * v + 512) shr 10).coerceIn(0, 255)
        val b = ((y10 + 1815 * u + 512) shr 10).coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Computes output dimensions preserving aspect ratio, clamped to [maxWidth]. */
    fun scaledDimensions(srcW: Int, srcH: Int, maxWidth: Int): Pair<Int, Int> {
        if (srcW <= 0 || srcH <= 0) return 1 to 1
        val outW = if (maxWidth in 1 until srcW) maxWidth else srcW
        val outH = ((srcH.toLong() * outW) / srcW).toInt().coerceAtLeast(1)
        return outW to outH
    }
}

/**
 * Thread-safe sequential hardware frame decoder for preview.
 *
 * `MediaMetadataRetriever` cannot drive a 90 Hz preview: `OPTION_CLOSEST_SYNC` returns the nearest
 * keyframe (motion jumps), and `OPTION_CLOSEST` decodes from a keyframe on every single call, which
 * costs tens of milliseconds per frame. This keeps one `MediaCodec` instance per source and walks it
 * forward, so playback frames cost a drain instead of a seek.
 *
 * Hardening for long-form clips (8+ minutes, long GOPs, 4K sources):
 * - Serialized under an internal lock so decode & prefetch threads never race `MediaCodec`.
 * - Wall-clock deadline prevents a long GOP or stalled vendor decoder from freezing the preview.
 * - Circuit breaker detects decoders that do not expose `getOutputImage()` and fails fast to fallback.
 * - Fixed-point integer YUV conversion with reusable pixel buffer eliminates per-frame GC churn.
 * - Returned bitmaps are never prematurely recycled while the GL thread may still be uploading them.
 */
class VideoFrameDecoder(private val path: String) {

    private val lock = Any()
    private var extractor: MediaExtractor? = null
    private var codec: MediaCodec? = null
    private var trackIndex = -1
    private var lastRequestedUs = Long.MIN_VALUE
    private var lastDecodedPtsUs = Long.MIN_VALUE
    private var lastOutput: Bitmap? = null
    private var lastMaxWidth = 0
    private var previousTargetUs = Long.MIN_VALUE
    /** True when the last [frameAt] result was an in-between frame still short of the target. */
    @Volatile
    var lastWasPartial: Boolean = false
        private set
    private var width = 0
    private var height = 0
    private var consecutiveNullImages = 0
    @Volatile
    var isUnavailable: Boolean = false
        private set

    private var pixelBuffer: IntArray = IntArray(0)
    private val bufferInfo = MediaCodec.BufferInfo()

    private fun ensureStarted(): Boolean {
        if (isUnavailable) return false
        if (codec != null && extractor != null) return true
        return runCatching {
            val ex = MediaExtractor()
            ex.setDataSource(path)
            var idx = -1
            var format: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) { idx = i; format = f; break }
            }
            if (idx < 0 || format == null) {
                ex.release()
                isUnavailable = true
                return false
            }
            ex.selectTrack(idx)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val c = MediaCodec.createDecoderByType(mime)
            c.configure(format, null, null, 0)
            c.start()
            extractor = ex
            codec = c
            trackIndex = idx
            width = if (format.containsKey(MediaFormat.KEY_WIDTH)) format.getInteger(MediaFormat.KEY_WIDTH) else 0
            height = if (format.containsKey(MediaFormat.KEY_HEIGHT)) format.getInteger(MediaFormat.KEY_HEIGHT) else 0
            true
        }.getOrElse {
            releaseUnlocked()
            isUnavailable = true
            false
        }
    }

    /**
     * Returns the frame at [timeUs], or null. Sequential calls walk forward; a backwards or far
     * jump seeks to the preceding keyframe first. Bound by [maxWaitMs] so long GOPs never hang.
     */
    fun frameAt(
        timeUs: Long,
        maxWidth: Int,
        maxWaitMs: Long = DEFAULT_MAX_WAIT_MS,
        allowPartial: Boolean = false
    ): Bitmap? {
        synchronized(lock) {
            lastWasPartial = false
            if (!ensureStarted()) return null
            val ex = extractor ?: return null
            val dec = codec ?: return null

            // Reuse the last frame when we are inside the same ~11 ms bucket.
            val cached = lastOutput
            // Also hold it while time moves forward but has not passed this frame yet. Without this,
            // each call consumed a new frame, ran ahead of the playhead, then seeked back.
            if (cached != null && !cached.isRecycled && maxWidth == lastMaxWidth &&
                lastRequestedUs != Long.MIN_VALUE &&
                (abs(timeUs - lastRequestedUs) < FRAME_BUCKET_US ||
                    (timeUs >= lastRequestedUs && timeUs <= lastDecodedPtsUs + FRAME_TOLERANCE_US))
            ) {
                lastRequestedUs = timeUs
                return cached
            }

            return try {
                val anchorUs = if (lastDecodedPtsUs != Long.MIN_VALUE) lastDecodedPtsUs else lastRequestedUs
                val needsSeek = shouldSeek(timeUs, anchorUs, previousTargetUs)
                previousTargetUs = timeUs
                if (needsSeek) {
                    ex.seekTo(timeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    dec.flush()
                    lastDecodedPtsUs = Long.MIN_VALUE
                    // Remember the seek target so a timed-out call resumes instead of seeking again.
                    lastRequestedUs = timeUs
                    lastOutput = null
                }

                val deadlineNs = System.nanoTime() + maxWaitMs.coerceIn(40L, 1_500L) * 1_000_000L
                var result: Bitmap? = null
                var partial = false
                // After a jump, show the first decoded (key) frame at once, then progress frames.
                var showNow = needsSeek
                val progressNs = System.nanoTime() + PROGRESS_FRAME_NS
                var inputDone = false
                var attempts = 0

                while (attempts < MAX_DECODE_ATTEMPTS && result == null && System.nanoTime() < deadlineNs) {
                    attempts++
                    // Fill every free input buffer so catch-up decodes faster.
                    var fed = 0
                    while (!inputDone && fed < MAX_INPUTS_PER_PASS) {
                        val inIndex = dec.dequeueInputBuffer(0L)
                        if (inIndex < 0) break
                        fed++
                        run {
                            val buf = dec.getInputBuffer(inIndex)
                            if (buf != null) {
                                buf.clear()
                                val size = ex.readSampleData(buf, 0)
                                if (size < 0) {
                                    dec.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    val pts = ex.sampleTime
                                    dec.queueInputBuffer(inIndex, 0, size, pts, 0)
                                    ex.advance()
                                }
                            } else {
                                dec.queueInputBuffer(inIndex, 0, 0, 0L, 0)
                            }
                        }
                    }

                    when (val outIndex = dec.dequeueOutputBuffer(bufferInfo, DEQUEUE_TIMEOUT_US)) {
                        MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            runCatching {
                                val fmt = dec.outputFormat
                                if (fmt.containsKey(MediaFormat.KEY_WIDTH)) width = fmt.getInteger(MediaFormat.KEY_WIDTH)
                                if (fmt.containsKey(MediaFormat.KEY_HEIGHT)) height = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                            }
                        }
                        else -> if (outIndex >= 0) {
                            val pts = bufferInfo.presentationTimeUs
                            var disableDecoder = false
                            try {
                                if (bufferInfo.size > 0) {
                                    lastDecodedPtsUs = pts
                                    val reached = pts >= timeUs - FRAME_TOLERANCE_US
                                    if (reached || (allowPartial && (showNow || System.nanoTime() >= progressNs))) {
                                        val image: Image? = runCatching { dec.getOutputImage(outIndex) }.getOrNull()
                                        if (image != null) {
                                            try {
                                                consecutiveNullImages = 0
                                                result = toBitmap(image, maxWidth)
                                                partial = !reached
                                                showNow = false
                                            } finally {
                                                // MediaCodec has a small output-image pool. Closing the
                                                // Image is required even after releaseOutputBuffer or the
                                                // decoder can stall once that pool is exhausted.
                                                image.close()
                                            }
                                        } else {
                                            consecutiveNullImages++
                                            if (consecutiveNullImages >= MAX_NULL_IMAGES) {
                                                isUnavailable = true
                                                disableDecoder = true
                                            }
                                        }
                                    }
                                }
                            } finally {
                                runCatching { dec.releaseOutputBuffer(outIndex, false) }
                            }
                            if (disableDecoder) {
                                releaseUnlocked()
                                return null
                            }
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                        }
                    }
                }

                if (result != null) {
                    lastRequestedUs = timeUs
                    // Do NOT call recycle() on the previous bitmap here: the GL thread may still
                    // be uploading or drawing it. GC safely reclaims it once unreferenced.
                    // Partial frames are never held: the next call must keep decoding.
                    lastOutput = if (partial) null else result
                    lastMaxWidth = maxWidth
                    lastWasPartial = partial
                }
                result
            } catch (_: OutOfMemoryError) {
                pixelBuffer = IntArray(0)
                lastOutput = null
                null
            } catch (_: IllegalStateException) {
                // Decoder entered an unrecoverable error state; reset so caller falls back cleanly.
                releaseUnlocked()
                isUnavailable = true
                null
            } catch (_: Throwable) {
                null
            }
        }
    }

    /** Generic YUV420 (I420 / NV12 / padded) to ARGB conversion using fixed-point integer math. */
    private fun toBitmap(image: Image, maxWidth: Int): Bitmap? {
        val planes = image.planes
        if (planes.size < 3) return null
        val w = image.width
        val h = image.height
        if (w <= 0 || h <= 0) return null

        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yRow = yPlane.rowStride
        val yPix = yPlane.pixelStride
        val uRow = uPlane.rowStride
        val uPix = uPlane.pixelStride
        val vRow = vPlane.rowStride
        val vPix = vPlane.pixelStride

        val (outW, outH) = YuvConverter.scaledDimensions(w, h, maxWidth)
        val needed = outW * outH
        if (pixelBuffer.size < needed) {
            pixelBuffer = IntArray(needed)
        }
        val pixels = pixelBuffer

        // 16.16 fixed-point source coordinate stepping eliminates float casts in the inner loop.
        val stepX = if (outW > 1 && w > 1) ((w - 1) shl 16) / (outW - 1) else 0
        val stepY = if (outH > 1 && h > 1) ((h - 1) shl 16) / (outH - 1) else 0

        // Rows are independent, so convert them in bands across the CPU cores.
        // Only absolute ByteBuffer reads are used, which do not move the buffer position.
        val bands = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        java.util.stream.IntStream.range(0, bands).parallel().forEach { band ->
            for (oy in (outH * band / bands) until (outH * (band + 1) / bands)) {
                val sy = ((oy * stepY) ushr 16).coerceIn(0, h - 1)
                val yRowOff = sy * yRow
                val uRowOff = (sy ushr 1) * uRow
                val vRowOff = (sy ushr 1) * vRow
                val outOff = oy * outW
                var srcXFixed = 0
                for (ox in 0 until outW) {
                    val sx = (srcXFixed ushr 16).coerceIn(0, w - 1)
                    val uvX = sx ushr 1
                    val y = yBuf.get(yRowOff + sx * yPix).toInt() and 0xFF
                    val u = uBuf.get(uRowOff + uvX * uPix).toInt() and 0xFF
                    val v = vBuf.get(vRowOff + uvX * vPix).toInt() and 0xFF
                    pixels[outOff + ox] = YuvConverter.yuvToArgb(y, u, v)
                    srcXFixed += stepX
                }
            }
        }
        return Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    private fun releaseUnlocked() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { extractor?.release() }
        codec = null
        extractor = null
        lastOutput = null
        lastRequestedUs = Long.MIN_VALUE
        lastDecodedPtsUs = Long.MIN_VALUE
        pixelBuffer = IntArray(0)
    }

    fun release() {
        synchronized(lock) {
            releaseUnlocked()
        }
    }

    companion object {
        /**
         * Seek when going backward, or when the *request* jumps far forward. Being far ahead of
         * the decoder is not enough: while catching up from a keyframe it always is, and seeking
         * again would restart from that same keyframe forever.
         */
        internal fun shouldSeek(timeUs: Long, anchorUs: Long, previousTargetUs: Long): Boolean {
            if (anchorUs == Long.MIN_VALUE || timeUs < anchorUs - FRAME_TOLERANCE_US) return true
            val farAhead = timeUs - anchorUs > FORWARD_SEEK_THRESHOLD_US
            val jumped = previousTargetUs == Long.MIN_VALUE ||
                timeUs - previousTargetUs > FORWARD_SEEK_THRESHOLD_US
            return farAhead && jumped
        }

        private const val FRAME_BUCKET_US = 11_000L
        private const val FRAME_TOLERANCE_US = 16_000L
        private const val FORWARD_SEEK_THRESHOLD_US = 3_000_000L
        private const val DEQUEUE_TIMEOUT_US = 2_000L
        private const val MAX_DECODE_ATTEMPTS = 240
        private const val MAX_NULL_IMAGES = 8
        private const val MAX_INPUTS_PER_PASS = 4
        private const val PROGRESS_FRAME_NS = 90_000_000L
        private const val DEFAULT_MAX_WAIT_MS = 220L
    }
}
