package com.editpro.gpu

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlin.math.abs

/**
 * Sequential hardware frame decoder for preview.
 *
 * `MediaMetadataRetriever` cannot drive a 90 Hz preview: `OPTION_CLOSEST_SYNC` returns the nearest
 * keyframe (motion jumps), and `OPTION_CLOSEST` decodes from a keyframe on every single call, which
 * costs tens of milliseconds per frame. This keeps one `MediaCodec` instance per source and walks it
 * forward, so playback frames cost a drain instead of a seek.
 *
 * Every entry point returns null on any failure. Callers keep the retriever as a fallback, so a
 * device that refuses this path degrades to the old behaviour rather than showing nothing.
 */
class VideoFrameDecoder(private val path: String) {

    private var extractor: MediaExtractor? = null
    private var codec: MediaCodec? = null
    private var trackIndex = -1
    private var lastRequestedUs = Long.MIN_VALUE
    private var lastOutput: Bitmap? = null
    private var width = 0
    private var height = 0
    private val bufferInfo = MediaCodec.BufferInfo()

    private fun ensureStarted(): Boolean {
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
            if (idx < 0 || format == null) { ex.release(); return false }
            ex.selectTrack(idx)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val c = MediaCodec.createDecoderByType(mime)
            c.configure(format, null, null, 0)
            c.start()
            extractor = ex
            codec = c
            trackIndex = idx
            width = format.getInteger(MediaFormat.KEY_WIDTH)
            height = format.getInteger(MediaFormat.KEY_HEIGHT)
            true
        }.getOrDefault(false)
    }

    /**
     * Returns the frame at [timeUs], or null. Sequential calls walk forward; a backwards jump seeks
     * to the preceding keyframe first.
     */
    fun frameAt(timeUs: Long, maxWidth: Int): Bitmap? {
        if (!ensureStarted()) return null
        val ex = extractor ?: return null
        val dec = codec ?: return null

        // Reuse the last frame when we are inside the same ~11 ms bucket.
        val cached = lastOutput
        if (cached != null && !cached.isRecycled &&
            lastRequestedUs != Long.MIN_VALUE && abs(timeUs - lastRequestedUs) < 11_000L
        ) {
            return cached
        }

        return runCatching {
            val needsSeek = lastRequestedUs == Long.MIN_VALUE ||
                timeUs < lastRequestedUs ||
                timeUs - lastRequestedUs > 400_000L
            if (needsSeek) {
                ex.seekTo(timeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                dec.flush()
            }

            var result: Bitmap? = null
            var attempts = 0
            while (attempts < 600 && result == null) {
                attempts++
                val inIndex = dec.dequeueInputBuffer(10_000L)
                if (inIndex >= 0) {
                    val buf = dec.getInputBuffer(inIndex) ?: continue
                    buf.clear()
                    val size = ex.readSampleData(buf, 0)
                    if (size < 0) {
                        dec.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    } else {
                        val pts = ex.sampleTime
                        dec.queueInputBuffer(inIndex, 0, size, pts, 0)
                        ex.advance()
                    }
                }

                when (val outIndex = dec.dequeueOutputBuffer(bufferInfo, 10_000L)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    else -> if (outIndex >= 0) {
                        val pts = bufferInfo.presentationTimeUs
                        val image: Image? = runCatching { dec.getOutputImage(outIndex) }.getOrNull()
                        if (image != null && bufferInfo.size > 0) {
                            if (pts >= timeUs - 16_000L) {
                                result = toBitmap(image, maxWidth)
                            }
                        }
                        dec.releaseOutputBuffer(outIndex, false)
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }

            lastRequestedUs = timeUs
            result?.also {
                lastOutput?.takeIf { old -> old !== it && !old.isRecycled }?.recycle()
                lastOutput = it
            }
        }.getOrNull()
    }

    /** Generic YUV420 (I420 / NV12 / padded) to ARGB conversion from the codec's output planes. */
    private fun toBitmap(image: Image, maxWidth: Int): Bitmap? {
        val planes = image.planes
        if (planes.size < 3) return null
        val w = image.width
        val h = image.height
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

        val outW = if (maxWidth in 1 until w) maxWidth else w
        val scale = outW.toFloat() / w
        val outH = (h * scale).toInt().coerceAtLeast(1)
        val pixels = IntArray(outW * outH)
        val step = if (scale < 1f) (1f / scale) else 1f

        var oy = 0
        while (oy < outH) {
            val sy = (oy * step).toInt().coerceIn(0, h - 1)
            val yRowOff = sy * yRow
            val uvRow = (sy / 2) * uRow
            val uvRowV = (sy / 2) * vRow
            var ox = 0
            while (ox < outW) {
                val sx = (ox * step).toInt().coerceIn(0, w - 1)
                val y = yBuf.get(yRowOff + sx * yPix).toInt() and 0xFF
                val u = (uBuf.get(uvRow + (sx / 2) * uPix).toInt() and 0xFF) - 128
                val v = (vBuf.get(uvRowV + (sx / 2) * vPix).toInt() and 0xFF) - 128
                val r = (y + 1.402f * v).toInt().coerceIn(0, 255)
                val g = (y - 0.344136f * u - 0.714136f * v).toInt().coerceIn(0, 255)
                val b = (y + 1.772f * u).toInt().coerceIn(0, 255)
                pixels[oy * outW + ox] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                ox++
            }
            oy++
        }
        return Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    fun release() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { extractor?.release() }
        codec = null
        extractor = null
        lastOutput?.takeIf { !it.isRecycled }?.recycle()
        lastOutput = null
        lastRequestedUs = Long.MIN_VALUE
    }
}
