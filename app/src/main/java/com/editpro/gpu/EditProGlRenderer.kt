package com.editpro.gpu

import android.graphics.Bitmap
import android.opengl.GLES11Ext
import android.opengl.GLES20
import com.editpro.effects.EffectDefinition
import com.editpro.effects.EffectKind
import com.editpro.effects.LayerSource
import com.editpro.effects.Primitive
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max

/**
 * The single shared OpenGL ES 2.0 renderer used by **both** live preview
 * (`GpuPreviewView`) and hardware-surface MP4 export (`GpuVideoExporter`).
 *
 * Supports:
 * - Flat plane rendering with animated keyframe transforms and GPU color grading
 * - All five JSON 3D primitives (`plane`, `cube`, `fold`, `page`, `shards`)
 * - Interpolated 3D camera (`camera.start` -> `camera.end`) with `EffectDefinition.easing`
 * - Both `sampler2D` bitmap uploads and `samplerExternalOES` video textures
 */
class EditProGlRenderer {

    private var program2d: ShaderProgram? = null
    private var programOes: ShaderProgram? = null
    private var texPrimary: Int = 0
    private var texSecondary: Int = 0
    private var lastPrimaryKey: Long = 0L
    private var lastSecondaryKey: Long = 0L

    fun init() {
        program2d = ShaderProgram(externalOes = false)
        // Optional so hardware encoder EGL contexts without OES external support still export cleanly.
        programOes = runCatching { ShaderProgram(externalOes = true) }.getOrNull()
        texPrimary = ShaderProgram.createTexture2D()
        texSecondary = ShaderProgram.createTexture2D()
        lastPrimaryKey = 0L
        lastSecondaryKey = 0L
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    private fun bitmapKey(bmp: Bitmap): Long =
        (System.identityHashCode(bmp).toLong() shl 32) or (bmp.generationId.toLong() and 0xFFFF_FFFFL)

    private fun bindBitmapIfChanged(useSecondary: Boolean, bitmap: Bitmap): Int {
        val key = bitmapKey(bitmap)
        val texId = if (useSecondary) texSecondary else texPrimary
        if (useSecondary) {
            if (key != lastSecondaryKey) {
                ShaderProgram.uploadBitmap(texId, bitmap)
                lastSecondaryKey = key
            } else {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            }
        } else {
            if (key != lastPrimaryKey) {
                ShaderProgram.uploadBitmap(texId, bitmap)
                lastPrimaryKey = key
            } else {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            }
        }
        return texId
    }

    fun clear(viewportW: Int, viewportH: Int) {
        GLES20.glViewport(0, 0, max(1, viewportW), max(1, viewportH))
        GLES20.glClearColor(0.0f, 0.0f, 0.0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
    }

    /** Draws a single clip layer (flat plane or 3D animation effect) onto the active surface. */
    fun drawClip(
        viewportW: Int,
        viewportH: Int,
        bitmap: Bitmap?,
        externalTextureId: Int = 0,
        flatColorRgba: FloatArray? = null,
        tx: Float = 0f,
        ty: Float = 0f,
        rotZDeg: Float = 0f,
        scaleX: Float = 1f,
        scaleY: Float = 1f,
        grade: GpuMath.GradeUniforms = GpuMath.GradeUniforms(),
        animation: EffectDefinition? = null,
        animProgress: Float = 0f,
        useSecondaryTexture: Boolean = false
    ) {
        // Never draw an uninitialized black texture when frame decode returned null.
        if (flatColorRgba == null && externalTextureId == 0 && (bitmap == null || bitmap.isRecycled)) {
            return
        }

        val aspect = viewportW.toFloat() / max(1, viewportH).toFloat()
        val useOes = externalTextureId != 0 && bitmap == null && flatColorRgba == null
        val program = (if (useOes) programOes else program2d) ?: return
        program.use()

        val hasAnim = animation != null && animation.kind == EffectKind.ANIMATION && animation.primitive != null
        val eased = if (hasAnim) GpuMath.ease(animProgress.toDouble(), animation!!.easing) else 0f
        val primitive = if (hasAnim) animation!!.primitive!! else Primitive.PLANE
        val is3d = primitive != Primitive.PLANE

        // Flat 2D clip overlays (V1 -> V2 -> V3 -> Text) share z=0 and must composite
        // strictly in painter's order with alpha blending, never rejected by depth test.
        if (is3d) {
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthMask(true)
            GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
        } else {
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthMask(false)
        }

        val faces = PrimitiveGeometry.build(
            primitive = primitive,
            aspect = aspect,
            progress = eased,
            params = animation?.params.orEmpty()
        )

        val proj = GpuMath.perspective(fovYDeg = 42f, aspect = aspect, near = 0.1f, far = 30f)
        val view = if (hasAnim) {
            GpuMath.viewFromCamera(GpuMath.lerpCamera(animation!!.cameraStart, animation.cameraEnd, eased))
        } else {
            GpuMath.lookAt(0f, 0f, 2.60f, 0f, 0f, 0f, 0f, 1f, 0f)
        }
        val model = GpuMath.modelTransform(
            tx = tx * aspect * 2f,
            ty = -ty * 2f,
            rotZDeg = -rotZDeg,
            scaleX = scaleX,
            scaleY = scaleY
        )
        val mvp = GpuMath.multiply(proj, GpuMath.multiply(view, model))

        GLES20.glUniformMatrix4fv(program.uMvpMatrix, 1, false, mvp, 0)
        program.applyGrade(grade)
        GLES20.glUniform1f(program.uUseLighting, if (is3d) 1f else 0f)

        if (flatColorRgba != null) {
            GLES20.glUniform1f(program.uUseFlatColor, 1f)
            GLES20.glUniform4fv(program.uFlatColor, 1, flatColorRgba, 0)
        } else {
            GLES20.glUniform1f(program.uUseFlatColor, 0f)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            if (useOes) {
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, externalTextureId)
            } else {
                bindBitmapIfChanged(useSecondaryTexture, bitmap!!)
            }
            GLES20.glUniform1i(program.uTexture, 0)
        }

        for (face in faces) {
            drawMesh(program, face.vertices, face.vertexCount)
        }
    }

    /** Renders a GPU-accelerated [SimpleTransition] between [outgoing] and [incoming] at `[0, 1]`. */
    fun drawSimpleTransition(
        viewportW: Int,
        viewportH: Int,
        transition: SimpleTransition,
        rawProgress: Float,
        outgoing: Bitmap?,
        incoming: Bitmap?,
        grade: GpuMath.GradeUniforms = GpuMath.GradeUniforms()
    ) {
        val p = GpuMath.ease(rawProgress.toDouble(), "easeInOut").coerceIn(0f, 1f)
        when (transition) {
            SimpleTransition.CROSS_DISSOLVE -> {
                if (outgoing != null) drawClip(viewportW, viewportH, outgoing, grade = grade.copy(opacity = 1f), useSecondaryTexture = false)
                if (incoming != null) drawClip(viewportW, viewportH, incoming, grade = grade.copy(opacity = p), useSecondaryTexture = true)
            }
            SimpleTransition.WIPE_FADE -> {
                // Fast directional wipe-fade distinct from Cross Dissolve
                val wp = p * p * (3f - 2f * p)
                if (outgoing != null) drawClip(viewportW, viewportH, outgoing, tx = -wp * 0.25f, grade = grade.copy(opacity = 1f - wp), useSecondaryTexture = false)
                if (incoming != null) drawClip(viewportW, viewportH, incoming, tx = (1f - wp) * 0.25f, grade = grade.copy(opacity = wp), useSecondaryTexture = true)
            }
            SimpleTransition.DIP_TO_BLACK -> {
                if (p < 0.5f) {
                    val alpha = 1f - p * 2f
                    if (outgoing != null) drawClip(viewportW, viewportH, outgoing, grade = grade.copy(opacity = alpha), useSecondaryTexture = false)
                } else {
                    val alpha = (p - 0.5f) * 2f
                    if (incoming != null) drawClip(viewportW, viewportH, incoming, grade = grade.copy(opacity = alpha), useSecondaryTexture = true)
                }
            }
            SimpleTransition.DIP_TO_WHITE -> {
                if (p < 0.5f) {
                    if (outgoing != null) drawClip(viewportW, viewportH, outgoing, grade = grade.copy(opacity = 1f), useSecondaryTexture = false)
                    drawClip(viewportW, viewportH, null, flatColorRgba = floatArrayOf(1f, 1f, 1f, p * 2f))
                } else {
                    if (incoming != null) drawClip(viewportW, viewportH, incoming, grade = grade.copy(opacity = 1f), useSecondaryTexture = true)
                    drawClip(viewportW, viewportH, null, flatColorRgba = floatArrayOf(1f, 1f, 1f, (1f - p) * 2f))
                }
            }
            SimpleTransition.SLIDE_LEFT -> {
                if (outgoing != null) drawClip(viewportW, viewportH, outgoing, tx = -p, grade = grade, useSecondaryTexture = false)
                if (incoming != null) drawClip(viewportW, viewportH, incoming, tx = 1f - p, grade = grade, useSecondaryTexture = true)
            }
            SimpleTransition.SLIDE_RIGHT -> {
                if (outgoing != null) drawClip(viewportW, viewportH, outgoing, tx = p, grade = grade, useSecondaryTexture = false)
                if (incoming != null) drawClip(viewportW, viewportH, incoming, tx = -1f + p, grade = grade, useSecondaryTexture = true)
            }
            SimpleTransition.PUSH_UP -> {
                if (outgoing != null) drawClip(viewportW, viewportH, outgoing, ty = -p, grade = grade, useSecondaryTexture = false)
                if (incoming != null) drawClip(viewportW, viewportH, incoming, ty = 1f - p, grade = grade, useSecondaryTexture = true)
            }
            SimpleTransition.ZOOM_IN -> {
                if (outgoing != null) drawClip(viewportW, viewportH, outgoing, scaleX = 1f + p * 0.45f, scaleY = 1f + p * 0.45f, grade = grade.copy(opacity = 1f - p), useSecondaryTexture = false)
                if (incoming != null) drawClip(viewportW, viewportH, incoming, scaleX = 0.72f + p * 0.28f, scaleY = 0.72f + p * 0.28f, grade = grade.copy(opacity = p), useSecondaryTexture = true)
            }
        }
    }

    /**
     * Renders a JSON-defined 3D transition (`cube`, `fold`, `page`, `shards`, `plane`)
     * between [outgoing] and [incoming] at raw progress `[0, 1]`.
     */
    fun drawTransition(
        viewportW: Int,
        viewportH: Int,
        transition: EffectDefinition,
        rawProgress: Float,
        outgoing: Bitmap?,
        incoming: Bitmap?,
        grade: GpuMath.GradeUniforms = GpuMath.GradeUniforms()
    ) {
        val program = program2d ?: return
        program.use()

        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(true)
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)

        val aspect = viewportW.toFloat() / max(1, viewportH).toFloat()
        val p = GpuMath.ease(rawProgress.toDouble(), transition.easing)
        val primitive = transition.primitive ?: Primitive.CUBE
        val faces = PrimitiveGeometry.build(
            primitive = primitive,
            aspect = aspect,
            progress = p,
            params = transition.params
        )

        val proj = GpuMath.perspective(fovYDeg = 42f, aspect = aspect, near = 0.1f, far = 30f)
        val view = GpuMath.viewFromCamera(
            GpuMath.lerpCamera(transition.cameraStart, transition.cameraEnd, p)
        )
        val mvp = GpuMath.multiply(proj, view)

        GLES20.glUniformMatrix4fv(program.uMvpMatrix, 1, false, mvp, 0)
        program.applyGrade(grade)
        GLES20.glUniform1f(program.uUseLighting, 1f)
        GLES20.glUniform1f(program.uUseFlatColor, 0f)

        if (outgoing != null) bindBitmapIfChanged(useSecondary = false, outgoing)
        if (incoming != null) bindBitmapIfChanged(useSecondary = true, incoming)

        val frontBinding = transition.layers.firstOrNull { it.face == "front" }?.source ?: LayerSource.OUTGOING
        val backBinding = transition.layers.firstOrNull { it.face == "back" }?.source ?: LayerSource.INCOMING

        for (face in faces) {
            val useIncoming = when (face.face) {
                "back" -> backBinding == LayerSource.INCOMING
                "side" -> false
                else -> frontBinding == LayerSource.INCOMING
            }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            val texId = if (useIncoming && incoming != null) texSecondary else texPrimary
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glUniform1i(program.uTexture, 0)
            if (face.face == "side") {
                GLES20.glUniform1f(program.uUseFlatColor, 1f)
                GLES20.glUniform4f(program.uFlatColor, 0.08f, 0.09f, 0.11f, 1f)
            } else {
                GLES20.glUniform1f(program.uUseFlatColor, 0f)
            }
            drawMesh(program, face.vertices, face.vertexCount)
        }
    }

    private var vertexBuffer: FloatBuffer? = null

    private fun acquireVertexBuffer(vertices: FloatArray): FloatBuffer {
        val existing = vertexBuffer
        val buf = if (existing == null || existing.capacity() < vertices.size) {
            val newCap = max(vertices.size, 1024)
            ByteBuffer.allocateDirect(newCap * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .also { vertexBuffer = it }
        } else {
            existing
        }
        buf.clear()
        buf.put(vertices)
        buf.flip()
        return buf
    }

    private fun drawMesh(program: ShaderProgram, vertices: FloatArray, vertexCount: Int) {
        if (vertexCount <= 0) return
        val strideBytes = PrimitiveGeometry.FLOATS_PER_VERTEX * 4
        val buf = acquireVertexBuffer(vertices)

        buf.position(0)
        GLES20.glEnableVertexAttribArray(program.aPosition)
        GLES20.glVertexAttribPointer(program.aPosition, 3, GLES20.GL_FLOAT, false, strideBytes, buf)

        buf.position(3)
        GLES20.glEnableVertexAttribArray(program.aTexCoord)
        GLES20.glVertexAttribPointer(program.aTexCoord, 2, GLES20.GL_FLOAT, false, strideBytes, buf)

        buf.position(5)
        GLES20.glEnableVertexAttribArray(program.aNormal)
        GLES20.glVertexAttribPointer(program.aNormal, 3, GLES20.GL_FLOAT, false, strideBytes, buf)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)

        GLES20.glDisableVertexAttribArray(program.aPosition)
        GLES20.glDisableVertexAttribArray(program.aTexCoord)
        GLES20.glDisableVertexAttribArray(program.aNormal)
    }

    fun release() {
        val ids = intArrayOf(texPrimary, texSecondary).filter { it != 0 }.toIntArray()
        if (ids.isNotEmpty()) GLES20.glDeleteTextures(ids.size, ids, 0)
        texPrimary = 0
        texSecondary = 0
        lastPrimaryKey = 0L
        lastSecondaryKey = 0L
        vertexBuffer = null
        program2d?.release()
        program2d = null
        programOes?.release()
        programOes = null
    }
}
