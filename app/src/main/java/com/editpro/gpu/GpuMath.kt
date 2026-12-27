package com.editpro.gpu

import com.editpro.effects.CameraKey
import com.editpro.effects.EffectDefinition
import com.editpro.effects.Grade
import com.editpro.model.ClipFilters
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineEngine
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure-Kotlin easing, camera, grading, and 4x4 matrix helpers for the shared GLES pipeline.
 *
 * Kept free of `android.*` imports so every calculation is directly unit-testable on the JVM.
 */
object GpuMath {

    /**
     * Evaluates an easing curve named in `EffectDefinition.easing`.
     * Matches AGENTS.md: `linear`, `easeIn`, `easeOut`, `easeInOut`, `spring`.
     */
    fun ease(rawT: Double, name: String): Float {
        val t = rawT.coerceIn(0.0, 1.0)
        val out = when (name) {
            "linear" -> t
            "easeIn" -> t * t * t
            "easeOut" -> {
                val inv = 1.0 - t
                1.0 - inv * inv * inv
            }
            "spring" -> {
                // Critically-slightly-underdamped spring settling cleanly at 1.0
                if (t == 0.0 || t == 1.0) t
                else 1.0 - exp(-6.0 * t) * cos(t * Math.PI * 3.0)
            }
            else -> { // easeInOut
                if (t < 0.5) 4.0 * t * t * t
                else {
                    val f = -2.0 * t + 2.0
                    1.0 - (f * f * f) / 2.0
                }
            }
        }
        return out.toFloat()
    }

    /** Interpolates between two camera keys at eased progress [p]. */
    fun lerpCamera(start: CameraKey?, end: CameraKey?, p: Float): CameraKey {
        val s = start ?: CameraKey(distance = 2.6, yawDeg = 0.0, pitchDeg = 0.0)
        val e = end ?: s
        val pf = p.toDouble()
        return CameraKey(
            distance = max(0.25, s.distance + (e.distance - s.distance) * pf),
            yawDeg = s.yawDeg + (e.yawDeg - s.yawDeg) * pf,
            pitchDeg = s.pitchDeg + (e.pitchDeg - s.pitchDeg) * pf
        )
    }

    /**
     * Normalized GPU fragment shader grading uniforms combining clip filters and optional look effect.
     *
     * - [grain]: normalized `0f..1f` procedural film grain intensity
     * - [hue]: hue rotation in **radians** (converted from `ClipFilters.hue` degrees)
     * - [sharpen]: normalized `0f..1f` unsharp-mask intensity
     * - [timeSec]: timeline time in seconds used to animate procedural film grain
     */
    data class GradeUniforms(
        val brightness: Float = 1f,
        val contrast: Float = 1f,
        val saturation: Float = 1f,
        val temperature: Float = 0f,
        val tint: Float = 0f,
        val vignette: Float = 0f,
        val opacity: Float = 1f,
        val sepia: Float = 0f,
        val invert: Float = 0f,
        val liftR: Float = 0f,
        val liftG: Float = 0f,
        val liftB: Float = 0f,
        val gammaR: Float = 0f,
        val gammaG: Float = 0f,
        val gammaB: Float = 0f,
        val gainR: Float = 0f,
        val gainG: Float = 0f,
        val gainB: Float = 0f,
        val grain: Float = 0f,
        val hue: Float = 0f,
        val sharpen: Float = 0f,
        val timeSec: Float = 0f
    )

    fun resolveGrade(
        filters: ClipFilters,
        look: EffectDefinition? = null,
        opacityPct: Double = 100.0,
        timeSec: Double = 0.0
    ): GradeUniforms {
        val g: Grade? = look?.grade
        val brightness = (filters.brightness / 100.0) * ((g?.brightness ?: 100.0) / 100.0)
        val contrast = (filters.contrast / 100.0) * ((g?.contrast ?: 100.0) / 100.0)
        val saturation = (filters.saturation / 100.0) * ((g?.saturation ?: 100.0) / 100.0)
        val temperature = ((filters.temperature + (g?.temperature ?: 0.0)) / 100.0).coerceIn(-1.5, 1.5)
        val tint = (filters.tint / 100.0).coerceIn(-1.0, 1.0)
        val vignette = ((filters.vignette + (g?.vignette ?: 0.0)) / 100.0).coerceIn(0.0, 1.0)
        val grain = (filters.grain / 100.0).coerceIn(0.0, 1.0)
        val sharpen = (filters.sharpen / 100.0).coerceIn(0.0, 1.0)
        val hueRad = Math.toRadians(filters.hue.coerceIn(-180.0, 180.0))
        return GradeUniforms(
            brightness = brightness.toFloat().coerceIn(0f, 4f),
            contrast = contrast.toFloat().coerceIn(0f, 4f),
            saturation = saturation.toFloat().coerceIn(0f, 4f),
            temperature = temperature.toFloat(),
            tint = tint.toFloat(),
            vignette = vignette.toFloat(),
            opacity = (opacityPct / 100.0).toFloat().coerceIn(0f, 1f),
            sepia = (filters.sepia / 100.0).toFloat().coerceIn(0f, 1f),
            invert = (filters.invert / 100.0).toFloat().coerceIn(0f, 1f),
            liftR = ((filters.liftR + filters.liftY) / 100.0).toFloat().coerceIn(-0.6f, 0.6f),
            liftG = ((filters.liftG + filters.liftY) / 100.0).toFloat().coerceIn(-0.6f, 0.6f),
            liftB = ((filters.liftB + filters.liftY) / 100.0).toFloat().coerceIn(-0.6f, 0.6f),
            gammaR = ((filters.gammaR + filters.gammaY) / 100.0).toFloat().coerceIn(-0.6f, 0.6f),
            gammaG = ((filters.gammaG + filters.gammaY) / 100.0).toFloat().coerceIn(-0.6f, 0.6f),
            gammaB = ((filters.gammaB + filters.gammaY) / 100.0).toFloat().coerceIn(-0.6f, 0.6f),
            gainR = ((filters.gainR + filters.gainY) / 100.0).toFloat().coerceIn(-0.6f, 0.6f),
            gainG = ((filters.gainG + filters.gainY) / 100.0).toFloat().coerceIn(-0.6f, 0.6f),
            gainB = ((filters.gainB + filters.gainY) / 100.0).toFloat().coerceIn(-0.6f, 0.6f),
            grain = grain.toFloat(),
            hue = hueRad.toFloat(),
            sharpen = sharpen.toFloat(),
            timeSec = timeSec.toFloat()
        )
    }

    /**
     * Composes an adjustment-layer grade ([adjustment]) on top of [base], weighted by
     * `adjustment.opacity` (`0f..1f`). Multiplicative controls scale relative to `1.0`;
     * additive controls accumulate proportionally to adjustment opacity.
     */
    fun blendAdjustment(base: GradeUniforms, adjustment: GradeUniforms): GradeUniforms {
        val w = adjustment.opacity.coerceIn(0f, 1f)
        if (w <= 0.0001f) return base
        fun lerp1(target: Float): Float = 1f + (target - 1f) * w
        return GradeUniforms(
            brightness = (base.brightness * lerp1(adjustment.brightness)).coerceIn(0f, 4f),
            contrast = (base.contrast * lerp1(adjustment.contrast)).coerceIn(0f, 4f),
            saturation = (base.saturation * lerp1(adjustment.saturation)).coerceIn(0f, 4f),
            temperature = (base.temperature + adjustment.temperature * w).coerceIn(-1.5f, 1.5f),
            tint = (base.tint + adjustment.tint * w).coerceIn(-1f, 1f),
            vignette = (base.vignette + adjustment.vignette * w).coerceIn(0f, 1f),
            opacity = base.opacity,
            sepia = (base.sepia + adjustment.sepia * w).coerceIn(0f, 1f),
            invert = (base.invert + adjustment.invert * w).coerceIn(0f, 1f),
            liftR = (base.liftR + adjustment.liftR * w).coerceIn(-0.6f, 0.6f),
            liftG = (base.liftG + adjustment.liftG * w).coerceIn(-0.6f, 0.6f),
            liftB = (base.liftB + adjustment.liftB * w).coerceIn(-0.6f, 0.6f),
            gammaR = (base.gammaR + adjustment.gammaR * w).coerceIn(-0.6f, 0.6f),
            gammaG = (base.gammaG + adjustment.gammaG * w).coerceIn(-0.6f, 0.6f),
            gammaB = (base.gammaB + adjustment.gammaB * w).coerceIn(-0.6f, 0.6f),
            gainR = (base.gainR + adjustment.gainR * w).coerceIn(-0.6f, 0.6f),
            gainG = (base.gainG + adjustment.gainG * w).coerceIn(-0.6f, 0.6f),
            gainB = (base.gainB + adjustment.gainB * w).coerceIn(-0.6f, 0.6f),
            grain = (base.grain + adjustment.grain * w).coerceIn(0f, 1f),
            hue = base.hue + adjustment.hue * w,
            sharpen = (base.sharpen + adjustment.sharpen * w).coerceIn(0f, 1f),
            timeSec = max(base.timeSec, adjustment.timeSec)
        )
    }

    /**
     * Folds all active adjustment-layer clips at [tSec] whose track ordinal is `>= minTrackOrdinal`
     * into a composite [GradeUniforms] overlay, or `null` when no adjustment layer applies.
     *
     * Shared helper so live preview (`GpuPreviewView`) and export (`GpuVideoExporter`) stay identical.
     */
    fun resolveActiveAdjustment(
        activeLayers: List<ResolvedClip>,
        adjustmentClipIds: Set<String>,
        tSec: Double,
        minTrackOrdinal: Int = 0
    ): GradeUniforms? {
        if (adjustmentClipIds.isEmpty()) return null
        var combined: GradeUniforms? = null
        for (rc in activeLayers) {
            if (rc.clip.id !in adjustmentClipIds) continue
            if (rc.clip.track.ordinal < minTrackOrdinal) continue
            val localT = (tSec - rc.start).coerceAtLeast(0.0)
            val anim = TimelineEngine.animatedProps(rc.clip, localT)
            val adjGrade = resolveGrade(
                filters = anim.filters,
                look = null,
                opacityPct = anim.opacity,
                timeSec = tSec
            )
            combined = if (combined == null) {
                blendAdjustment(GradeUniforms(timeSec = tSec.toFloat()), adjGrade)
            } else {
                blendAdjustment(combined, adjGrade)
            }
        }
        return combined
    }

    /** Applies [adjustment] onto [base] when non-null. */
    fun applyAdjustmentIfPresent(base: GradeUniforms, adjustment: GradeUniforms?): GradeUniforms =
        if (adjustment == null) base else blendAdjustment(base, adjustment)

    /** Returns an identity column-major 4x4 matrix. */
    fun identity(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f
    )

    /** Multiplies two column-major 4x4 matrices: out = a * b. */
    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (col in 0..3) {
            for (row in 0..3) {
                var sum = 0f
                for (k in 0..3) {
                    sum += a[k * 4 + row] * b[col * 4 + k]
                }
                out[col * 4 + row] = sum
            }
        }
        return out
    }

    /** Builds a column-major perspective projection matrix. */
    fun perspective(fovYDeg: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val f = (1.0 / tan(Math.toRadians(fovYDeg.toDouble()) * 0.5)).toFloat()
        val nf = 1f / (near - far)
        val out = FloatArray(16)
        out[0] = f / max(0.01f, aspect)
        out[5] = f
        out[10] = (far + near) * nf
        out[11] = -1f
        out[14] = (2f * far * near) * nf
        return out
    }

    /** Builds a column-major lookAt view matrix orbiting the origin by [camera]. */
    fun viewFromCamera(camera: CameraKey): FloatArray {
        val yawRad = Math.toRadians(camera.yawDeg)
        val pitchRad = Math.toRadians(camera.pitchDeg)
        val d = max(0.25, camera.distance)
        val eyeX = (d * cos(pitchRad) * sin(yawRad)).toFloat()
        val eyeY = (d * sin(pitchRad)).toFloat()
        val eyeZ = (d * cos(pitchRad) * cos(yawRad)).toFloat()
        return lookAt(eyeX, eyeY, eyeZ, 0f, 0f, 0f, 0f, 1f, 0f)
    }

    fun lookAt(
        eyeX: Float, eyeY: Float, eyeZ: Float,
        centerX: Float, centerY: Float, centerZ: Float,
        upX: Float, upY: Float, upZ: Float
    ): FloatArray {
        var fx = centerX - eyeX
        var fy = centerY - eyeY
        var fz = centerZ - eyeZ
        val rlf = 1f / max(1e-6f, sqrt(fx * fx + fy * fy + fz * fz))
        fx *= rlf; fy *= rlf; fz *= rlf

        var sx = fy * upZ - fz * upY
        var sy = fz * upX - fx * upZ
        var sz = fx * upY - fy * upX
        val rls = 1f / max(1e-6f, sqrt(sx * sx + sy * sy + sz * sz))
        sx *= rls; sy *= rls; sz *= rls

        val ux = sy * fz - sz * fy
        val uy = sz * fx - sx * fz
        val uz = sx * fy - sy * fx

        return floatArrayOf(
            sx, ux, -fx, 0f,
            sy, uy, -fy, 0f,
            sz, uz, -fz, 0f,
            -(sx * eyeX + sy * eyeY + sz * eyeZ),
            -(ux * eyeX + uy * eyeY + uz * eyeZ),
            (fx * eyeX + fy * eyeY + fz * eyeZ),
            1f
        )
    }

    /** Builds a model matrix combining normalized translation, Z rotation, and scale. */
    fun modelTransform(
        tx: Float = 0f,
        ty: Float = 0f,
        rotZDeg: Float = 0f,
        scaleX: Float = 1f,
        scaleY: Float = 1f
    ): FloatArray {
        val rad = Math.toRadians(rotZDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return floatArrayOf(
            c * scaleX, s * scaleX, 0f, 0f,
            -s * scaleY, c * scaleY, 0f, 0f,
            0f, 0f, 1f, 0f,
            tx, ty, 0f, 1f
        )
    }

    /**
     * Aligns and scales `(rawW, rawH)` to hardware encoder alignment (typically 16x16 macroblocks)
     * and maximum supported bounds while preserving the requested aspect ratio.
     */
    fun alignVideoSize(
        rawW: Int,
        rawH: Int,
        widthAlign: Int = 16,
        heightAlign: Int = 16,
        maxW: Int = 4096,
        maxH: Int = 4096,
        minW: Int = 64,
        minH: Int = 64
    ): Pair<Int, Int> {
        val wa = max(2, widthAlign)
        val ha = max(2, heightAlign)
        var w = max(minW, rawW).toDouble()
        var h = max(minH, rawH).toDouble()
        val scale = minOf(1.0, maxW.toDouble() / w, maxH.toDouble() / h)
        w *= scale
        h *= scale
        val outW = max(minW, ((kotlin.math.round(w / wa).toInt()) * wa))
            .let { if (it > maxW) (maxW / wa) * wa else it }
            .coerceAtLeast(wa)
        val outH = max(minH, ((kotlin.math.round(h / ha).toInt()) * ha))
            .let { if (it > maxH) (maxH / ha) * ha else it }
            .coerceAtLeast(ha)
        return outW to outH
    }

    /**
     * Computes contain-fit multipliers `(scaleX, scaleY)` so a source of size `[srcW] x [srcH]`
     * preserves its natural aspect ratio inside a `[dstW] x [dstH]` viewport without stretching.
     */
    fun containFitScale(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Pair<Float, Float> {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) return 1f to 1f
        val srcAspect = srcW.toFloat() / srcH.toFloat()
        val dstAspect = dstW.toFloat() / dstH.toFloat()
        return if (srcAspect >= dstAspect) {
            1f to (dstAspect / srcAspect)
        } else {
            (srcAspect / dstAspect) to 1f
        }
    }
}
