package com.editpro.gpu

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.io.File
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** Re-encodes one time range of a video as a small H.264 file made only of keyframes. */
internal object ProxyTranscoder {
    private const val MAX_SIDE = 960

    private fun videoTrack(extractor: MediaExtractor): Int = (0 until extractor.trackCount).first {
        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
    }

    fun durationUs(path: String): Long {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(path)
            val format = extractor.getTrackFormat(videoTrack(extractor))
            return if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        } finally {
            extractor.release()
        }
    }

    /** Writes frames in [startUs, endUs) to [out], with times counted from [startUs]. */
    fun transcode(path: String, out: File, startUs: Long, endUs: Long, cancelled: () -> Boolean) {
        val cleanup = ArrayList<() -> Unit>()
        try {
            val extractor = MediaExtractor().also { cleanup.add { it.release() } }
            extractor.setDataSource(path)
            val track = videoTrack(extractor)
            extractor.selectTrack(track)
            val input = extractor.getTrackFormat(track)
            fun int(key: String) = if (input.containsKey(key)) input.getInteger(key) else 0
            var w = int(MediaFormat.KEY_WIDTH)
            var h = int(MediaFormat.KEY_HEIGHT)
            require(w > 0 && h > 0)
            if (int("rotation-degrees") % 180 != 0) w = h.also { h = w }
            val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(w, h))
            // Multiples of 16 suit every encoder. The preview stretches the picture to the frame.
            val width = maxOf(16, (w * scale).toInt() / 16 * 16)
            val height = maxOf(16, (h * scale).toInt() / 16 * 16)
            val fps = runCatching { input.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(30).coerceIn(1, 120)

            val output = MediaFormat.createVideoFormat("video/avc", width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, (width.toLong() * height * fps * 6 / 10).toInt())
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0) // every frame a keyframe
                setInteger(MediaFormat.KEY_PRIORITY, 1)         // yield to the preview
            }
            val encoder = MediaCodec.createEncoderByType("video/avc").also { cleanup.add { it.release() } }
            encoder.configure(output, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val encoderSurface = encoder.createInputSurface().also { cleanup.add { it.release() } }
            encoder.start()

            val egl = EglCore(recordable = true)
            var window: EGLSurface? = null
            cleanup.add {
                window?.let { egl.releaseSurface(it) }
                egl.release()
            }
            val target = egl.createWindowSurface(encoderSurface).also { window = it }
            egl.makeCurrent(target)

            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
            for ((name, value) in listOf(
                GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR,
                GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
                GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE,
                GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE
            )) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, name, value)

            val thread = HandlerThread("EditPro-Proxy-Frame").apply { start() }
            cleanup.add { thread.quitSafely() }
            val ready = Semaphore(0)
            val texture = SurfaceTexture(ids[0]).also { cleanup.add { it.release() } }
            texture.setOnFrameAvailableListener({ ready.release() }, Handler(thread.looper))
            val decoderSurface = Surface(texture).also { cleanup.add { it.release() } }
            val blit = HardwarePreview.Blit(flip = false)
            val matrix = FloatArray(16)

            val decoder = MediaCodec.createDecoderByType(input.getString(MediaFormat.KEY_MIME)!!)
                .also { cleanup.add { it.release() } }
            decoder.configure(input, decoderSurface, null, 0)
            decoder.start()

            val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                .also { cleanup.add { it.release() } }
            var muxTrack = -1
            var written = 0
            var encoderDone = false
            val info = MediaCodec.BufferInfo()

            fun drain(waitUs: Long) {
                while (!encoderDone) {
                    val index = encoder.dequeueOutputBuffer(info, waitUs)
                    if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        muxTrack = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                    }
                    if (index < 0) continue
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!config && info.size > 0 && muxTrack >= 0) {
                        muxer.writeSampleData(muxTrack, encoder.getOutputBuffer(index)!!, info)
                        written++
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) encoderDone = true
                    encoder.releaseOutputBuffer(index, false)
                }
            }

            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val decoded = MediaCodec.BufferInfo()
            var inputDone = false
            var finished = false
            var lastProgress = System.nanoTime()
            while (!finished) {
                check(!cancelled()) { "paused" }
                check(System.nanoTime() - lastProgress < 5_000_000_000L) { "transcode stalled" }
                if (!inputDone) {
                    val index = decoder.dequeueInputBuffer(2_000L)
                    if (index >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(index, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val index = decoder.dequeueOutputBuffer(decoded, 2_000L)
                if (index >= 0) {
                    lastProgress = System.nanoTime()
                    val pts = decoded.presentationTimeUs
                    val pastEnd = decoded.size > 0 && pts >= endUs
                    val keep = decoded.size > 0 && pts >= startUs && !pastEnd
                    finished = pastEnd || decoded.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    ready.drainPermits()
                    decoder.releaseOutputBuffer(index, keep)
                    if (keep) {
                        check(ready.tryAcquire(500L, TimeUnit.MILLISECONDS)) { "no frame" }
                        texture.updateTexImage()
                        texture.getTransformMatrix(matrix)
                        blit.draw(ids[0], matrix, width, height)
                        egl.setPresentationTime(target, (pts - startUs) * 1000L)
                        check(egl.swapBuffers(target)) { "swap failed" }
                    }
                }
                drain(0L)
            }
            encoder.signalEndOfInputStream()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (!encoderDone && System.nanoTime() < deadline) drain(10_000L)
            check(encoderDone && written > 0) { "nothing written" }
            muxer.stop()
        } finally {
            cleanup.asReversed().forEach { runCatching(it) }
        }
    }
}
