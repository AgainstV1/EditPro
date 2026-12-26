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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.max

/** What the preview decoder should do for a requested time. Pure logic, unit tested. */
internal object SeekPlanner {
    enum class Action { SEEK, HOLD, DECODE }

    const val TOLERANCE_US = 16_000L
    private const val JUMP_US = 3_000_000L
    private const val JITTER_US = 15_000L // smaller backward steps are clock noise, not a scrub
    const val NONE = Long.MIN_VALUE

    fun plan(targetUs: Long, decodedUs: Long, previousUs: Long): Action {
        if (previousUs == NONE) return Action.SEEK
        val jumpedForward = targetUs - previousUs > JUMP_US
        val wentBack = targetUs < previousUs - TOLERANCE_US
        // Nothing has come out since the last seek: keep feeding unless the request moved away.
        if (decodedUs == NONE) return if (jumpedForward || wentBack) Action.SEEK else Action.DECODE
        if (previousUs - targetUs > JITTER_US && targetUs < decodedUs - TOLERANCE_US) return Action.SEEK
        if (decodedUs >= targetUs - TOLERANCE_US) return Action.HOLD
        // Being far behind alone is not a reason to seek: that is just catching up.
        if (jumpedForward && targetUs - decodedUs > JUMP_US) return Action.SEEK
        return Action.DECODE
    }
}

/**
 * Hardware preview path: MediaCodec renders into a SurfaceTexture, and each shown frame is copied
 * by the GPU into an ordinary 2D texture that [EditProGlRenderer] can draw. No CPU pixel work.
 *
 * Threads: [frame] and [releaseCodecs] run on the decode thread. All GL work runs on [gl].
 */
internal class HardwarePreview(
    private val gl: ExecutorService,
    private val renderer: () -> EditProGlRenderer?,
    private val makeCurrent: () -> Boolean
) {
    /** [token] stands for the texture in draw calls. [pending] means "call again, still catching up". */
    class Result(val token: Bitmap?, val pending: Boolean)

    private val slots = LinkedHashMap<String, Slot>(8, 0.75f, true) // decode thread only
    private val targets = ConcurrentHashMap.newKeySet<Target>()     // GL objects
    private val failures = HashMap<String, Int>()                   // decode thread only
    private var blit: Blit? = null                                  // GL thread only
    private val callbacks = HandlerThread("EditPro-Frame-Ready").apply { start() }
    private val handler = Handler(callbacks.looper)

    /** Returns null when this video cannot use the hardware path, so the caller falls back. */
    fun frame(
        key: String,
        path: String,
        timeUs: Long,
        maxSide: Int,
        endMarginUs: Long = 100_000L
    ): Result? {
        if ((failures[path] ?: 0) >= MAX_FAILURES) return null
        // The surface is not ready yet. The view asks again once it is.
        if (renderer() == null) return Result(null, false)
        val slotKey = "$key|$path|$maxSide"
        return try {
            var slot = slots[slotKey]
            if (slot != null && slot.target.dead) {
                slots.remove(slotKey)
                slot.release()
                slot = null
            }
            if (slot == null) {
                while (slots.size >= MAX_DECODERS) {
                    val eldest = slots.entries.first()
                    slots.remove(eldest.key)
                    discard(eldest.value)
                }
                slot = open(path, maxSide, endMarginUs)
                slots[slotKey] = slot
            }
            val result = slot.advance(timeUs).also { failures.remove(path) }
            // Switching between the original and a preview copy: keep the old picture up until
            // the new decoder has one, then drop the old decoder.
            val older = slots.keys.filter { it != slotKey && it.startsWith("$key|") }
            if (result.token == null) {
                val held = older.mapNotNull { slots[it]?.target }.lastOrNull { it.hasPicture && !it.dead }
                if (held != null) return Result(held.token, pending = true)
            } else {
                older.forEach { name -> slots.remove(name)?.let { discard(it) } }
            }
            result
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (e: Exception) {
            val slot = slots.remove(slotKey)
            val surfaceGone = slot?.target?.dead == true
            slot?.let { discard(it) }
            if (surfaceGone) return Result(null, false)
            // A codec can be reclaimed by the system, so give up only after repeated failures.
            Log.w("EditPro", "Hardware preview failed", e)
            failures[path] = (failures[path] ?: 0) + 1
            null
        }
    }

    private fun <T> onGl(block: () -> T): T =
        gl.submit(Callable { block() }).get(1_000L, TimeUnit.MILLISECONDS)

    private fun open(path: String, maxSide: Int, endMarginUs: Long): Slot {
        val extractor = MediaExtractor()
        var target: Target? = null
        var codec: MediaCodec? = null
        try {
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
            val scale = minOf(1f, maxSide.toFloat() / max(w, h))
            val created = onGl { createTarget(max(2, (w * scale).toInt()), max(2, (h * scale).toInt())) }
            target = created
            val duration =
                if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, created.surface, null, 0)
            codec.start()
            return Slot(extractor, codec, format, created, duration, endMarginUs)
        } catch (e: Exception) {
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            target?.let { t -> runCatching { onGl { t.release() } } }
            throw e
        }
    }

    private inner class Slot(
        private val extractor: MediaExtractor,
        private val codec: MediaCodec,
        private val format: MediaFormat,
        val target: Target,
        private val durationUs: Long,
        private val endMarginUs: Long
    ) {
        private val info = MediaCodec.BufferInfo()
        private var decodedUs = SeekPlanner.NONE
        private var previousUs = SeekPlanner.NONE
        private var inputDone = false
        private var ended = false
        private var producedOutput = false
        private var lastProgressNs = System.nanoTime()
        private var lastCallNs = lastProgressNs

        fun advance(requestUs: Long): Result {
            // The last frame starts a little before the reported duration.
            val timeUs = if (durationUs > 200_000L) minOf(requestUs, durationUs - endMarginUs) else requestUs
            val action = SeekPlanner.plan(timeUs, decodedUs, previousUs)
            previousUs = timeUs
            if (action == SeekPlanner.Action.HOLD) return shown(pending = false)
            if (action == SeekPlanner.Action.SEEK) seek(timeUs)
            if (ended) return shown(pending = false)

            val start = System.nanoTime()
            // Time spent idle (paused) is not a stall.
            if (start - lastCallNs > 500_000_000L) lastProgressNs = start
            lastCallNs = start
            while (System.nanoTime() - start < PASS_NS) {
                feed()
                val index = codec.dequeueOutputBuffer(info, 2_000L)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) producedOutput = true
                if (index < 0) continue
                producedOutput = true
                lastProgressNs = System.nanoTime()
                val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                if (info.size <= 0) {
                    codec.releaseOutputBuffer(index, false)
                    if (eos) { ended = true; return shown(pending = false) }
                    continue
                }
                decodedUs = info.presentationTimeUs
                val reached = decodedUs >= timeUs - SeekPlanner.TOLERANCE_US
                // While catching up, show a progress picture now and then instead of freezing.
                val show = reached || eos || System.nanoTime() - start >= PROGRESS_NS
                if (show) {
                    present(index)
                    if (eos) ended = true
                    return shown(pending = !reached && !eos)
                }
                codec.releaseOutputBuffer(index, false)
            }
            lastCallNs = System.nanoTime()
            check(lastCallNs - lastProgressNs < STALL_NS) { "decoder stalled" }
            return shown(pending = true)
        }

        private fun shown(pending: Boolean) = Result(if (target.hasPicture) target.token else null, pending)

        private fun seek(timeUs: Long) {
            extractor.seekTo(timeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            if (producedOutput) {
                codec.flush()
            } else if (decodedUs != SeekPlanner.NONE || inputDone || fedSinceStart) {
                // Flushing before the first output can lose the codec setup data, so restart.
                codec.stop()
                codec.configure(format, target.surface, null, 0)
                codec.start()
            }
            fedSinceStart = false
            decodedUs = SeekPlanner.NONE
            inputDone = false
            ended = false
            lastProgressNs = System.nanoTime()
        }

        private var fedSinceStart = false

        private fun feed() {
            var fed = 0
            while (!inputDone && fed < 4) {
                val index = codec.dequeueInputBuffer(0L)
                if (index < 0) return
                val buffer = codec.getInputBuffer(index) ?: error("no input buffer")
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) {
                    codec.queueInputBuffer(index, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    inputDone = true
                } else {
                    codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                    extractor.advance()
                }
                fedSinceStart = true
                fed++
            }
        }

        /** Sends one decoded frame to the SurfaceTexture and copies it into the 2D texture. */
        private fun present(index: Int) {
            target.ready.drainPermits()
            codec.releaseOutputBuffer(index, true)
            check(target.ready.tryAcquire(500L, TimeUnit.MILLISECONDS)) { "no frame from decoder" }
            onGl { target.copyLatest() }
        }

        fun release() {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { extractor.release() }
        }
    }

    private fun discard(slot: Slot) {
        slot.release()
        runCatching { gl.execute { if (makeCurrent()) slot.target.release() } }
    }

    // ---- GL thread -------------------------------------------------------------------------

    private inner class Target(val width: Int, val height: Int, val oes: Int, val texture: Int, val fbo: Int) {
        val token: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val ready = Semaphore(0)
        val surfaceTexture = SurfaceTexture(oes)
        val surface = Surface(surfaceTexture)
        private val matrix = FloatArray(16)
        @Volatile var hasPicture = false
        @Volatile var dead = false

        fun copyLatest() {
            if (dead || !makeCurrent()) return
            val program = blit ?: Blit().also { blit = it }
            surfaceTexture.updateTexImage()
            surfaceTexture.getTransformMatrix(matrix)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            program.draw(oes, matrix, width, height)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            hasPicture = true
        }

        fun release() {
            if (dead) return
            dead = true
            targets.remove(this)
            renderer()?.textureOverrides?.remove(token)
            surface.release()
            surfaceTexture.release()
            GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
            GLES20.glDeleteTextures(2, intArrayOf(oes, texture), 0)
        }
    }

    private fun createTarget(width: Int, height: Int): Target {
        check(makeCurrent()) { "no GL surface" }
        val r = checkNotNull(renderer()) { "no renderer" }
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val oes = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oes)
        parameters(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        val texture = ShaderProgram.createTexture2D()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        parameters(GLES20.GL_TEXTURE_2D)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null
        )
        GLES20.glGenFramebuffers(1, ids, 0)
        val fbo = ids[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0
        )
        val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        check(status == GLES20.GL_FRAMEBUFFER_COMPLETE) { "framebuffer $status" }
        val target = Target(width, height, oes, texture, fbo)
        target.surfaceTexture.setOnFrameAvailableListener({ target.ready.release() }, handler)
        targets.add(target)
        r.textureOverrides[target.token] = texture
        return target
    }

    private fun parameters(type: Int) {
        GLES20.glTexParameteri(type, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(type, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(type, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(type, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    /** Call on the GL thread before the EGL context is destroyed. */
    fun releaseGl() {
        if (makeCurrent()) {
            targets.toList().forEach { it.release() }
            blit?.release()
        }
        targets.forEach { it.dead = true }
        targets.clear()
        blit = null
    }

    /** Call on the decode thread when the preview goes away. */
    fun releaseCodecs() {
        slots.values.forEach { it.release() }
        slots.clear()
        callbacks.quitSafely()
    }

    /** Copies an external (video) texture into the bound framebuffer. */
    internal class Blit(flip: Boolean = true) {
        private val program: Int
        private val position: Int
        private val coordinate: Int
        private val matrixLocation: Int
        private val samplerLocation: Int

        // x, y, u, v. v is flipped so row 0 of the result is the top of the picture, like a Bitmap.
        private val quad = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            val low = if (flip) 1f else 0f
            val high = 1f - low
            put(floatArrayOf(-1f, -1f, 0f, low, 1f, -1f, 1f, low, -1f, 1f, 0f, high, 1f, 1f, 1f, high))
            position(0)
        }

        init {
            fun compile(type: Int, source: String): Int {
                val shader = GLES20.glCreateShader(type)
                GLES20.glShaderSource(shader, source)
                GLES20.glCompileShader(shader)
                val ok = IntArray(1)
                GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0)
                check(ok[0] != 0) { GLES20.glGetShaderInfoLog(shader) }
                return shader
            }
            val vertex = compile(GLES20.GL_VERTEX_SHADER, VERTEX)
            val fragment = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT)
            program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, vertex)
            GLES20.glAttachShader(program, fragment)
            GLES20.glLinkProgram(program)
            GLES20.glDeleteShader(vertex)
            GLES20.glDeleteShader(fragment)
            position = GLES20.glGetAttribLocation(program, "aPosition")
            coordinate = GLES20.glGetAttribLocation(program, "aCoord")
            matrixLocation = GLES20.glGetUniformLocation(program, "uMatrix")
            samplerLocation = GLES20.glGetUniformLocation(program, "uVideo")
        }

        fun draw(oes: Int, matrix: FloatArray, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, height)
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glUseProgram(program)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oes)
            GLES20.glUniform1i(samplerLocation, 0)
            GLES20.glUniformMatrix4fv(matrixLocation, 1, false, matrix, 0)
            quad.position(0)
            GLES20.glEnableVertexAttribArray(position)
            GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 16, quad)
            quad.position(2)
            GLES20.glEnableVertexAttribArray(coordinate)
            GLES20.glVertexAttribPointer(coordinate, 2, GLES20.GL_FLOAT, false, 16, quad)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(position)
            GLES20.glDisableVertexAttribArray(coordinate)
            GLES20.glEnable(GLES20.GL_BLEND)
        }

        fun release() = GLES20.glDeleteProgram(program)

        companion object {
            private const val VERTEX = """
attribute vec4 aPosition;
attribute vec4 aCoord;
uniform mat4 uMatrix;
varying vec2 vCoord;
void main() {
    gl_Position = aPosition;
    vCoord = (uMatrix * aCoord).xy;
}
"""
            private const val FRAGMENT = """#extension GL_OES_EGL_image_external : require
precision mediump float;
uniform samplerExternalOES uVideo;
varying vec2 vCoord;
void main() {
    gl_FragColor = texture2D(uVideo, vCoord);
}
"""
        }
    }

    companion object {
        private const val MAX_DECODERS = 4
        private const val MAX_FAILURES = 3
        private const val PASS_NS = 120_000_000L
        private const val PROGRESS_NS = 50_000_000L
        private const val STALL_NS = 2_000_000_000L
    }
}
