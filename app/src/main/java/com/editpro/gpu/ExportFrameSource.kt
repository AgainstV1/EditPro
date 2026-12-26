package com.editpro.gpu

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Frame-exact, zero-copy video frames for export: MediaCodec renders into a SurfaceTexture and the
 * GPU copies it into a 2D texture. Every method must be called on the export GL thread.
 *
 * [frame] returns a 1x1 token that stands for the texture in draw calls, or null when the caller
 * should use the CPU decoder instead.
 */
internal class ExportFrameSource(private val renderer: EditProGlRenderer) {

    private val callbacks = HandlerThread("EditPro-Export-Frames").apply { start() }
    private val handler = Handler(callbacks.looper)
    // One slot per clip, so two cuts of one file do not seek back and forth in a transition.
    private val slots = LinkedHashMap<String, Slot>(8, 0.75f, true)
    private val failed = HashSet<String>()
    private var blit: HardwarePreview.Blit? = null

    fun frame(clipId: String, path: String, timeUs: Long, maxSide: Int, frameIndex: Int): Bitmap? {
        if (path in failed) return null
        return try {
            val slot = slots[clipId] ?: run {
                // Phones allow few decoders at once. Never drop one already used in this frame.
                if (slots.size >= MAX_DECODERS) {
                    slots.entries.firstOrNull { it.value.lastUsed != frameIndex }?.key
                        ?.let { slots.remove(it)?.release() }
                }
                Slot(path, maxSide).also { slots[clipId] = it }
            }
            slot.lastUsed = frameIndex
            slot.seekAndDecode(timeUs)
        } catch (e: Exception) {
            Log.w("EditPro", "GPU decode failed, using CPU for $path", e)
            failed.add(path)
            slots.remove(clipId)?.release()
            null
        }
    }

    /** Frees decoders of clips that were not drawn for a while. */
    fun trim(frameIndex: Int) {
        val stale = slots.filterValues { frameIndex - it.lastUsed > IDLE_FRAMES }.keys.toList()
        stale.forEach { slots.remove(it)?.release() }
    }

    fun release() {
        slots.values.forEach { it.release() }
        slots.clear()
        blit?.release()
        blit = null
        callbacks.quitSafely()
    }

    private inner class Slot(path: String, maxSide: Int) {
        var lastUsed = 0
        private val token = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        private val extractor = MediaExtractor()
        private var codec: MediaCodec? = null
        private var oes = 0
        private var texture = 0
        private var fbo = 0
        private var surfaceTexture: SurfaceTexture? = null
        private var surface: Surface? = null
        private val ready = Semaphore(0)
        private val info = MediaCodec.BufferInfo()
        private val matrix = FloatArray(16)
        private var width = 0
        private var height = 0
        private var durationUs = 0L
        private var decodedUs = NONE
        private var previousUs = NONE
        private var inputDone = false
        private var ended = false
        private var hasPicture = false

        init {
            try {
                open(path, maxSide)
            } catch (e: Exception) {
                release()
                throw e
            }
        }

        private fun open(path: String, maxSide: Int) {
            extractor.setDataSource(path)
            val track = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            fun int(key: String) = if (format.containsKey(key)) format.getInteger(key) else 0
            var w = int(MediaFormat.KEY_WIDTH)
            var h = int(MediaFormat.KEY_HEIGHT)
            require(w > 0 && h > 0)
            // The decoder rotates frames itself when rendering to a surface.
            if (int("rotation-degrees") % 180 != 0) w = h.also { h = w }
            val scale = minOf(1f, maxSide.toFloat() / maxOf(w, h))
            width = maxOf(2, (w * scale).toInt())
            height = maxOf(2, (h * scale).toInt())
            if (format.containsKey(MediaFormat.KEY_DURATION)) durationUs = format.getLong(MediaFormat.KEY_DURATION)

            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            oes = ids[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oes)
            parameters(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
            texture = ShaderProgram.createTexture2D()
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            parameters(GLES20.GL_TEXTURE_2D)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null
            )
            GLES20.glGenFramebuffers(1, ids, 0)
            fbo = ids[0]
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0
            )
            val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            check(status == GLES20.GL_FRAMEBUFFER_COMPLETE) { "framebuffer $status" }

            val st = SurfaceTexture(oes)
            surfaceTexture = st
            st.setOnFrameAvailableListener({ ready.release() }, handler)
            val target = Surface(st)
            surface = target

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            // Ask the decoder to run flat out. Devices that refuse get the plain format.
            try {
                format.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE.toInt())
                decoder.configure(format, target, null, 0)
            } catch (_: Exception) {
                decoder.reset()
                format.setInteger(MediaFormat.KEY_OPERATING_RATE, 30)
                decoder.configure(format, target, null, 0)
            }
            decoder.start()
            renderer.textureOverrides[token] = texture
        }

        fun seekAndDecode(requestUs: Long): Bitmap {
            val decoder = checkNotNull(codec)
            // The last frame starts a little before the reported duration.
            val timeUs = if (durationUs > 200_000L) minOf(requestUs, durationUs - 100_000L) else requestUs
            val backwards = previousUs != NONE && timeUs < previousUs - TOLERANCE_US
            val jumped = previousUs == NONE || timeUs - previousUs > JUMP_US
            previousUs = timeUs
            if (backwards || jumped) {
                extractor.seekTo(timeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                // Flush only a decoder that has already produced output.
                if (decodedUs != NONE) decoder.flush()
                decodedUs = NONE
                inputDone = false
                ended = false
            }
            var progressNs = System.nanoTime()
            while (!ended && (decodedUs == NONE || decodedUs < timeUs - TOLERANCE_US)) {
                feed(decoder)
                val index = decoder.dequeueOutputBuffer(info, 2_000L)
                if (index >= 0) {
                    progressNs = System.nanoTime()
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    var show = false
                    if (info.size > 0) {
                        decodedUs = info.presentationTimeUs
                        show = decodedUs >= timeUs - TOLERANCE_US || eos
                    }
                    if (show) {
                        present(decoder, index)
                    } else {
                        decoder.releaseOutputBuffer(index, false)
                    }
                    if (eos) ended = true
                }
                check(System.nanoTime() - progressNs < STALL_NS) { "decoder stalled" }
            }
            check(hasPicture) { "no picture" }
            return token
        }

        private fun feed(decoder: MediaCodec) {
            var fed = 0
            while (!inputDone && fed < 4) {
                val index = decoder.dequeueInputBuffer(0L)
                if (index < 0) return
                val buffer = checkNotNull(decoder.getInputBuffer(index))
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) {
                    decoder.queueInputBuffer(index, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    inputDone = true
                } else {
                    decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                    extractor.advance()
                }
                fed++
            }
        }

        private fun present(decoder: MediaCodec, index: Int) {
            ready.drainPermits()
            decoder.releaseOutputBuffer(index, true)
            check(ready.tryAcquire(1_000L, TimeUnit.MILLISECONDS)) { "no frame from decoder" }
            val st = checkNotNull(surfaceTexture)
            st.updateTexImage()
            st.getTransformMatrix(matrix)
            val viewport = IntArray(4)
            GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, viewport, 0)
            val depth = GLES20.glIsEnabled(GLES20.GL_DEPTH_TEST)
            val program = blit ?: HardwarePreview.Blit().also { blit = it }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            program.draw(oes, matrix, width, height)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(viewport[0], viewport[1], viewport[2], viewport[3])
            if (depth) GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            hasPicture = true
        }

        private fun parameters(type: Int) {
            GLES20.glTexParameteri(type, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(type, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(type, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(type, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }

        fun release() {
            renderer.textureOverrides.remove(token)
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            codec = null
            runCatching { extractor.release() }
            surface?.release()
            surfaceTexture?.release()
            if (fbo != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
            if (oes != 0) GLES20.glDeleteTextures(2, intArrayOf(oes, texture), 0)
        }
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
        const val TOLERANCE_US = 16_000L
        const val JUMP_US = 3_000_000L
        const val STALL_NS = 2_000_000_000L
        const val MAX_DECODERS = 4
        const val IDLE_FRAMES = 30
    }
}
