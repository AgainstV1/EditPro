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
    private var fxShader: FxShader? = null
    private var texPrimary: Int = 0
    private var texSecondary: Int = 0
    private var lastPrimaryKey: Long = 0L
    private var lastSecondaryKey: Long = 0L

    /** Preview only: bitmaps that stand for a texture already on the GPU. Empty during export. */
    val textureOverrides = java.util.concurrent.ConcurrentHashMap<Bitmap, Int>()

    fun init() {
        fxShader = null // new GL context: rebuild on first use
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
        textureOverrides[bitmap]?.let {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, it)
            return it
        }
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

    /** Preserves source aspect ratio for decoded bitmaps while skipping 1x1 GPU texture override tokens. */
    private fun fitScaleForBitmap(bitmap: Bitmap?, viewportW: Int, viewportH: Int): Pair<Float, Float> {
        if (bitmap == null || bitmap.isRecycled || textureOverrides.containsKey(bitmap)) {
            return 1f to 1f
        }
        return GpuMath.containFitScale(bitmap.width, bitmap.height, viewportW, viewportH)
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
        useSecondaryTexture: Boolean = false,
        cropLeft: Float = 0f,
        cropTop: Float = 0f,
        cropRight: Float = 0f,
        cropBottom: Float = 0f
    ) {
        // Never draw an uninitialized black texture when frame decode returned null.
        if (flatColorRgba == null && externalTextureId == 0 && (bitmap == null || bitmap.isRecycled)) {
            return
        }

        val aspect = viewportW.toFloat() / max(1, viewportH).toFloat()
        val useOes = externalTextureId != 0 && bitmap == null && flatColorRgba == null
        val (fitSx, fitSy) = if (flatColorRgba == null && !useOes) {
            fitScaleForBitmap(bitmap, viewportW, viewportH)
        } else {
            1f to 1f
        }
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
            scaleX = scaleX * fitSx,
            scaleY = scaleY * fitSy
        )
        val mvp = GpuMath.multiply(proj, GpuMath.multiply(view, model))

        GLES20.glUniformMatrix4fv(program.uMvpMatrix, 1, false, mvp, 0)
        program.applyGrade(grade)
        val safeSx = max(0.05f, kotlin.math.abs(scaleX * fitSx))
        val safeSy = max(0.05f, kotlin.math.abs(scaleY * fitSy))
        program.setTexelSize(1f / (max(1, viewportW) * safeSx), 1f / (max(1, viewportH) * safeSy))
        program.setCrop(cropLeft, cropTop, cropRight, cropBottom)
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

    /** Renders a GPU-accelerated [SimpleTransition] between [outgoing] and [incoming] at `[0, 1]`, honoring each clip's scale/position/rotation. */
    fun drawSimpleTransition(
        viewportW: Int,
        viewportH: Int,
        transition: SimpleTransition,
        rawProgress: Float,
        outgoing: Bitmap?,
        incoming: Bitmap?,
        grade: GpuMath.GradeUniforms = GpuMath.GradeUniforms(),
        tx: Float = 0f,
        ty: Float = 0f,
        rotZDeg: Float = 0f,
        scaleX: Float = 1f,
        scaleY: Float = 1f,
        inTx: Float = tx,
        inTy: Float = ty,
        inRotZDeg: Float = rotZDeg,
        inScaleX: Float = scaleX,
        inScaleY: Float = scaleY
    ) {
        val p = GpuMath.ease(rawProgress.toDouble(), "easeInOut").coerceIn(0f, 1f)
        when (transition.kind) {
            TransitionKind.FX -> drawFx(
                viewportW, viewportH, transition.fx, rawProgress, outgoing, incoming, grade,
                tx = tx, ty = ty, rotZDeg = rotZDeg, scaleX = scaleX, scaleY = scaleY
            )
            TransitionKind.DISSOLVE -> {
                if (outgoing != null) drawClip(
                    viewportW, viewportH, outgoing,
                    tx = tx, ty = ty, rotZDeg = rotZDeg, scaleX = scaleX, scaleY = scaleY,
                    grade = grade.copy(opacity = 1f), useSecondaryTexture = false
                )
                if (incoming != null) drawClip(
                    viewportW, viewportH, incoming,
                    tx = inTx, ty = inTy, rotZDeg = inRotZDeg, scaleX = inScaleX, scaleY = inScaleY,
                    grade = grade.copy(opacity = p), useSecondaryTexture = true
                )
            }
            TransitionKind.DIP -> {
                val r = transition.num("r", 0.0).toFloat()
                val g = transition.num("g", 0.0).toFloat()
                val b = transition.num("b", 0.0).toFloat()
                if (p < 0.5f) {
                    val a = 1f - p * 2f
                    if (outgoing != null) drawClip(
                        viewportW, viewportH, outgoing,
                        tx = tx, ty = ty, rotZDeg = rotZDeg, scaleX = scaleX, scaleY = scaleY,
                        grade = grade.copy(opacity = a), useSecondaryTexture = false
                    )
                    drawClip(
                        viewportW, viewportH, null,
                        tx = tx, ty = ty, rotZDeg = rotZDeg, scaleX = scaleX, scaleY = scaleY,
                        flatColorRgba = floatArrayOf(r, g, b, p * 2f)
                    )
                } else {
                    val a = (p - 0.5f) * 2f
                    if (incoming != null) drawClip(
                        viewportW, viewportH, incoming,
                        tx = inTx, ty = inTy, rotZDeg = inRotZDeg, scaleX = inScaleX, scaleY = inScaleY,
                        grade = grade.copy(opacity = a), useSecondaryTexture = true
                    )
                    drawClip(
                        viewportW, viewportH, null,
                        tx = inTx, ty = inTy, rotZDeg = inRotZDeg, scaleX = inScaleX, scaleY = inScaleY,
                        flatColorRgba = floatArrayOf(r, g, b, 1f - a)
                    )
                }
            }
            TransitionKind.SLIDE, TransitionKind.PUSH -> {
                val dx = transition.num("dx", -1.0).toFloat()
                val dy = transition.num("dy", 0.0).toFloat()
                if (outgoing != null) drawClip(
                    viewportW, viewportH, outgoing,
                    tx = tx + dx * p * kotlin.math.abs(scaleX),
                    ty = ty + dy * p * kotlin.math.abs(scaleY),
                    rotZDeg = rotZDeg, scaleX = scaleX, scaleY = scaleY,
                    grade = grade, useSecondaryTexture = false
                )
                if (incoming != null) drawClip(
                    viewportW, viewportH, incoming,
                    tx = inTx - dx * (1f - p) * kotlin.math.abs(inScaleX),
                    ty = inTy - dy * (1f - p) * kotlin.math.abs(inScaleY),
                    rotZDeg = inRotZDeg, scaleX = inScaleX, scaleY = inScaleY,
                    grade = grade, useSecondaryTexture = true
                )
            }
            TransitionKind.ZOOM -> {
                val from = transition.num("fromScale", 0.72).toFloat()
                val to = transition.num("toScale", 1.45).toFloat()
                val outScale = if (to >= from) 1f + (to - 1f) * p else from - (from - 1f) * p
                val inScale = from + (1f - from) * p
                if (outgoing != null) drawClip(
                    viewportW, viewportH, outgoing,
                    tx = tx, ty = ty, rotZDeg = rotZDeg,
                    scaleX = scaleX * outScale, scaleY = scaleY * outScale,
                    grade = grade.copy(opacity = 1f - p), useSecondaryTexture = false
                )
                if (incoming != null) drawClip(
                    viewportW, viewportH, incoming,
                    tx = inTx, ty = inTy, rotZDeg = inRotZDeg,
                    scaleX = inScaleX * inScale, scaleY = inScaleY * inScale,
                    grade = grade.copy(opacity = p), useSecondaryTexture = true
                )
            }
            TransitionKind.WIPE -> {
                val dx = transition.num("dx", -1.0).toFloat()
                val dy = transition.num("dy", 0.0).toFloat()
                val wp = p * p * (3f - 2f * p)
                if (outgoing != null) drawClip(
                    viewportW, viewportH, outgoing,
                    tx = tx + dx * wp * 0.25f * kotlin.math.abs(scaleX),
                    ty = ty + dy * wp * 0.25f * kotlin.math.abs(scaleY),
                    rotZDeg = rotZDeg, scaleX = scaleX, scaleY = scaleY,
                    grade = grade.copy(opacity = 1f - wp), useSecondaryTexture = false
                )
                if (incoming != null) drawClip(
                    viewportW, viewportH, incoming,
                    tx = inTx - dx * (1f - wp) * 0.25f * kotlin.math.abs(inScaleX),
                    ty = inTy - dy * (1f - wp) * 0.25f * kotlin.math.abs(inScaleY),
                    rotZDeg = inRotZDeg, scaleX = inScaleX, scaleY = inScaleY,
                    grade = grade.copy(opacity = wp), useSecondaryTexture = true
                )
            }
            TransitionKind.SHAKE -> {
                val amp = transition.num("amplitude", 0.035).toFloat()
                val freq = transition.num("frequency", 7.0).toFloat()
                val decay = 1f - p
                val osc = kotlin.math.sin(p * freq * 6.2831853f) * amp * decay
                val cross = p.coerceIn(0f, 1f)
                if (outgoing != null) drawClip(
                    viewportW, viewportH, outgoing,
                    tx = tx + osc * kotlin.math.abs(scaleX),
                    ty = ty + osc * 0.6f * kotlin.math.abs(scaleY),
                    rotZDeg = rotZDeg, scaleX = scaleX, scaleY = scaleY,
                    grade = grade.copy(opacity = 1f - cross), useSecondaryTexture = false
                )
                if (incoming != null) drawClip(
                    viewportW, viewportH, incoming,
                    tx = inTx - osc * kotlin.math.abs(inScaleX),
                    ty = inTy - osc * 0.6f * kotlin.math.abs(inScaleY),
                    rotZDeg = inRotZDeg, scaleX = inScaleX, scaleY = inScaleY,
                    grade = grade.copy(opacity = cross), useSecondaryTexture = true
                )
            }
            TransitionKind.SPIN -> {
                val turns = transition.num("turns", 0.25).toFloat()
                val rot = p * 360f * turns
                val s = 1f - p * 0.25f
                if (outgoing != null) drawClip(
                    viewportW, viewportH, outgoing,
                    tx = tx, ty = ty, rotZDeg = rotZDeg + rot,
                    scaleX = scaleX * s, scaleY = scaleY * s,
                    grade = grade.copy(opacity = 1f - p), useSecondaryTexture = false
                )
                if (incoming != null) drawClip(
                    viewportW, viewportH, incoming,
                    tx = inTx, ty = inTy, rotZDeg = inRotZDeg + rot - 360f * turns,
                    scaleX = inScaleX * (0.75f + p * 0.25f), scaleY = inScaleY * (0.75f + p * 0.25f),
                    grade = grade.copy(opacity = p), useSecondaryTexture = true
                )
            }
        }
    }

    /** Shared preview/export path for `"kind": "fx"` recipes, transformed to follow scaled/moved material. */
    private fun drawFx(
        viewportW: Int,
        viewportH: Int,
        spec: FxSpec?,
        rawProgress: Float,
        outgoing: Bitmap?,
        incoming: Bitmap?,
        g: GpuMath.GradeUniforms,
        tx: Float = 0f,
        ty: Float = 0f,
        rotZDeg: Float = 0f,
        scaleX: Float = 1f,
        scaleY: Float = 1f
    ) {
        val first = outgoing ?: incoming ?: return
        val second = incoming ?: first
        if (spec == null || first.isRecycled || second.isRecycled) return
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val from = bindBitmapIfChanged(useSecondary = false, first)
        val to = bindBitmapIfChanged(useSecondary = true, second)
        val shader = fxShader ?: FxShader().also { fxShader = it }
        val (fitSx, fitSy) = fitScaleForBitmap(first, viewportW, viewportH)
        val finalSx = scaleX * fitSx
        val finalSy = scaleY * fitSy
        val isIdentity = tx == 0f && ty == 0f && rotZDeg == 0f && finalSx == 1f && finalSy == 1f
        val mvp = if (isIdentity) null else {
            val mat = FloatArray(16)
            android.opengl.Matrix.setIdentityM(mat, 0)
            android.opengl.Matrix.translateM(mat, 0, tx * 2f, -ty * 2f, 0f)
            android.opengl.Matrix.rotateM(mat, 0, -rotZDeg, 0f, 0f, 1f)
            android.opengl.Matrix.scaleM(mat, 0, finalSx, finalSy, 1f)
            mat
        }
        fun v(vararg x: Float) = x
        shader.draw(
            spec, rawProgress, viewportW.toFloat() / max(1, viewportH), from, to,
            mapOf(
                "uBrightness" to v(g.brightness), "uContrast" to v(g.contrast), "uSaturation" to v(g.saturation),
                "uTemperature" to v(g.temperature), "uTint" to v(g.tint), "uVignette" to v(g.vignette),
                "uOpacity" to v(1f), "uSepia" to v(g.sepia), "uInvert" to v(g.invert),
                "uLift" to v(g.liftR, g.liftG, g.liftB), "uGamma" to v(g.gammaR, g.gammaG, g.gammaB),
                "uGain" to v(g.gainR, g.gainG, g.gainB)
            ),
            mvpMatrix = mvp
        )
    }

    /**
     * Renders a JSON-defined 3D transition (`cube`, `fold`, `page`, `shards`, `plane`)
     * between [outgoing] and [incoming] at raw progress `[0, 1]`, honoring clip scale/position/rotation.
     */
    fun drawTransition(
        viewportW: Int,
        viewportH: Int,
        transition: EffectDefinition,
        rawProgress: Float,
        outgoing: Bitmap?,
        incoming: Bitmap?,
        grade: GpuMath.GradeUniforms = GpuMath.GradeUniforms(),
        tx: Float = 0f,
        ty: Float = 0f,
        rotZDeg: Float = 0f,
        scaleX: Float = 1f,
        scaleY: Float = 1f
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
        val safeSx = max(0.05f, kotlin.math.abs(scaleX))
        val safeSy = max(0.05f, kotlin.math.abs(scaleY))
        program.setTexelSize(1f / (max(1, viewportW) * safeSx), 1f / (max(1, viewportH) * safeSy))
        program.setCrop(0f, 0f, 0f, 0f)
        GLES20.glUniform1f(program.uUseLighting, 1f)
        GLES20.glUniform1f(program.uUseFlatColor, 0f)

        val outId = if (outgoing != null) bindBitmapIfChanged(useSecondary = false, outgoing) else texPrimary
        val inId = if (incoming != null) bindBitmapIfChanged(useSecondary = true, incoming) else texSecondary

        val frontBinding = transition.layers.firstOrNull { it.face == "front" }?.source ?: LayerSource.OUTGOING
        val backBinding = transition.layers.firstOrNull { it.face == "back" }?.source ?: LayerSource.INCOMING

        for (face in faces) {
            val useIncoming = when (face.face) {
                "back" -> backBinding == LayerSource.INCOMING
                "side" -> false
                else -> frontBinding == LayerSource.INCOMING
            }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            val texId = if (useIncoming && incoming != null) inId else outId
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
        fxShader?.release()
        fxShader = null
        program2d?.release()
        program2d = null
        programOes?.release()
        programOes = null
    }
}
