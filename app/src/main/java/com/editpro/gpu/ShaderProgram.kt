package com.editpro.gpu

import android.graphics.Bitmap
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils

/**
 * Shared GLSL ES 2.0 shader program supporting both `sampler2D` (bitmaps/colors)
 * and `samplerExternalOES` (zero-copy `SurfaceTexture` video decoder frames),
 * with unified grading, vignette, sepia, invert, and subtle 3D directional lighting.
 */
class ShaderProgram(private val externalOes: Boolean = false) {

    val programId: Int
    val aPosition: Int
    val aTexCoord: Int
    val aNormal: Int
    val uMvpMatrix: Int
    val uTexture: Int
    val uBrightness: Int
    val uContrast: Int
    val uSaturation: Int
    val uTemperature: Int
    val uTint: Int
    val uVignette: Int
    val uOpacity: Int
    val uSepia: Int
    val uInvert: Int
    val uLift: Int
    val uGamma: Int
    val uGain: Int
    val uUseLighting: Int
    val uFlatColor: Int
    val uUseFlatColor: Int

    init {
        val fragSrc = if (externalOes) {
            "#extension GL_OES_EGL_image_external : require\n" +
                FRAGMENT_BODY.replace("SAMPLER_TYPE", "samplerExternalOES")
        } else {
            FRAGMENT_BODY.replace("SAMPLER_TYPE", "sampler2D")
        }
        val vs = compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragSrc)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val info = GLES20.glGetProgramInfoLog(prog)
            GLES20.glDeleteProgram(prog)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            error("GLSL link failed: $info")
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        programId = prog
        aPosition = GLES20.glGetAttribLocation(prog, "aPosition")
        aTexCoord = GLES20.glGetAttribLocation(prog, "aTexCoord")
        aNormal = GLES20.glGetAttribLocation(prog, "aNormal")
        uMvpMatrix = GLES20.glGetUniformLocation(prog, "uMvpMatrix")
        uTexture = GLES20.glGetUniformLocation(prog, "uTexture")
        uBrightness = GLES20.glGetUniformLocation(prog, "uBrightness")
        uContrast = GLES20.glGetUniformLocation(prog, "uContrast")
        uSaturation = GLES20.glGetUniformLocation(prog, "uSaturation")
        uTemperature = GLES20.glGetUniformLocation(prog, "uTemperature")
        uTint = GLES20.glGetUniformLocation(prog, "uTint")
        uVignette = GLES20.glGetUniformLocation(prog, "uVignette")
        uOpacity = GLES20.glGetUniformLocation(prog, "uOpacity")
        uSepia = GLES20.glGetUniformLocation(prog, "uSepia")
        uInvert = GLES20.glGetUniformLocation(prog, "uInvert")
        uLift = GLES20.glGetUniformLocation(prog, "uLift")
        uGamma = GLES20.glGetUniformLocation(prog, "uGamma")
        uGain = GLES20.glGetUniformLocation(prog, "uGain")
        uUseLighting = GLES20.glGetUniformLocation(prog, "uUseLighting")
        uFlatColor = GLES20.glGetUniformLocation(prog, "uFlatColor")
        uUseFlatColor = GLES20.glGetUniformLocation(prog, "uUseFlatColor")
    }

    fun use() {
        GLES20.glUseProgram(programId)
    }

    fun applyGrade(grade: GpuMath.GradeUniforms) {
        GLES20.glUniform1f(uBrightness, grade.brightness)
        GLES20.glUniform1f(uContrast, grade.contrast)
        GLES20.glUniform1f(uSaturation, grade.saturation)
        GLES20.glUniform1f(uTemperature, grade.temperature)
        GLES20.glUniform1f(uTint, grade.tint)
        GLES20.glUniform1f(uVignette, grade.vignette)
        GLES20.glUniform1f(uOpacity, grade.opacity)
        GLES20.glUniform1f(uSepia, grade.sepia)
        GLES20.glUniform1f(uInvert, grade.invert)
        GLES20.glUniform3f(uLift, grade.liftR, grade.liftG, grade.liftB)
        GLES20.glUniform3f(uGamma, grade.gammaR, grade.gammaG, grade.gammaB)
        GLES20.glUniform3f(uGain, grade.gainR, grade.gainG, grade.gainB)
    }

    fun release() {
        GLES20.glDeleteProgram(programId)
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec3 aPosition;
            attribute vec2 aTexCoord;
            attribute vec3 aNormal;
            uniform mat4 uMvpMatrix;
            varying vec2 vTexCoord;
            varying vec3 vNormal;
            void main() {
                gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
                vTexCoord = aTexCoord;
                vNormal = aNormal;
            }
        """

        private const val FRAGMENT_BODY = """
            precision mediump float;
            varying vec2 vTexCoord;
            varying vec3 vNormal;
            uniform SAMPLER_TYPE uTexture;
            uniform float uBrightness;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uTemperature;
            uniform float uTint;
            uniform float uVignette;
            uniform float uOpacity;
            uniform float uSepia;
            uniform float uInvert;
            uniform vec3 uLift;
            uniform vec3 uGamma;
            uniform vec3 uGain;
            uniform float uUseLighting;
            uniform vec4 uFlatColor;
            uniform float uUseFlatColor;
            void main() {
                vec4 base = (uUseFlatColor > 0.5)
                    ? uFlatColor
                    : texture2D(uTexture, vTexCoord);
                vec3 col = base.rgb;

                // Brightness & contrast around mid-grey
                col = (col - 0.5) * uContrast + 0.5;
                col *= uBrightness;

                // 3-Way Lift / Gamma / Gain color wheels (Premiere Lumetri style)
                float lumaRaw = clamp(dot(col, vec3(0.2126, 0.7152, 0.0722)), 0.0, 1.0);
                float wLift = (1.0 - lumaRaw) * (1.0 - lumaRaw);
                float wGain = lumaRaw * lumaRaw;
                float wGamma = clamp(1.0 - wLift - wGain, 0.0, 1.0);
                col += uLift * wLift * 0.45;
                col += uGamma * wGamma * 0.45;
                col *= (vec3(1.0) + uGain * wGain * 0.65);

                // Saturation (Rec.709)
                float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
                col = mix(vec3(luma), col, uSaturation);

                // Temperature & tint
                col.r += uTemperature * 0.16;
                col.b -= uTemperature * 0.16;
                col.g -= uTint * 0.12;

                // Sepia & invert
                if (uSepia > 0.001) {
                    vec3 sep = vec3(
                        dot(col, vec3(0.393, 0.769, 0.189)),
                        dot(col, vec3(0.349, 0.686, 0.168)),
                        dot(col, vec3(0.272, 0.534, 0.131))
                    );
                    col = mix(col, sep, uSepia);
                }
                col = mix(col, vec3(1.0) - col, uInvert);

                // Subtle directional shading for 3D primitives (cube, fold, page, shards)
                if (uUseLighting > 0.5) {
                    vec3 lightDir = normalize(vec3(0.35, 0.45, 1.0));
                    float ndl = max(abs(dot(normalize(vNormal), lightDir)), 0.35);
                    col *= mix(0.72, 1.06, ndl);
                }

                // Vignette
                if (uVignette > 0.001) {
                    float dist = distance(vTexCoord, vec2(0.5, 0.5));
                    float vig = smoothstep(0.32, 0.85, dist) * uVignette * 0.82;
                    col *= (1.0 - vig);
                }

                gl_FragColor = vec4(clamp(col, 0.0, 1.0), base.a * uOpacity);
            }
        """

        private fun compile(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val status = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                val info = GLES20.glGetShaderInfoLog(shader)
                GLES20.glDeleteShader(shader)
                error("GLSL compile error ($type): $info")
            }
            return shader
        }

        fun createTexture2D(): Int {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            val id = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            return id
        }

        fun createExternalTexture(): Int {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            val id = ids[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            return id
        }

        fun uploadBitmap(textureId: Int, bitmap: Bitmap) {
            if (bitmap.isRecycled) return
            val safe = if (bitmap.config == Bitmap.Config.ARGB_8888) {
                bitmap
            } else {
                bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: bitmap
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, safe, 0)
            if (safe !== bitmap) {
                safe.recycle()
            }
        }
    }
}
