package com.editpro.gpu

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI

/** One full-screen GLSL ES 2.0 pass that draws any [FxSpec]. Create and use on the GL thread. */
class FxShader {

    private val program: Int = link()
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }
    private val locations = HashMap<String, Int>()

    private fun loc(n: String) = locations.getOrPut(n) { GLES20.glGetUniformLocation(program, n) }
    private fun f(n: String, v: Float) = GLES20.glUniform1f(loc(n), v)

    /**
     * Draws into the current viewport. [grade] holds uniform values by name;
     * anything missing uses the neutral value. When [mvpMatrix] is provided, the FX quad
     * transforms with the clip's scale, position, and rotation.
     */
    fun draw(
        spec: FxSpec,
        rawProgress: Float,
        aspect: Float,
        texOut: Int,
        texIn: Int,
        grade: Map<String, FloatArray> = emptyMap(),
        mvpMatrix: FloatArray? = null
    ) {
        GLES20.glUseProgram(program)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)

        val mat = mvpMatrix ?: IDENTITY_MATRIX
        GLES20.glUniformMatrix4fv(loc("uMvpMatrix"), 1, false, mat, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texIn)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texOut)
        GLES20.glUniform1i(loc("uFrom"), 0)
        GLES20.glUniform1i(loc("uTo"), 1)

        f("uP", spec.ease(rawProgress.toDouble()))
        f("uAspect", aspect)
        f("uShape", spec.shape.toFloat())
        f("uAngle", (spec.angle * PI / 180.0).toFloat())
        f("uSoft", spec.softness)
        f("uJag", spec.jagged)
        f("uScale", spec.scale)
        f("uCount", spec.count)
        f("uSeed", spec.seed)
        f("uSplit", spec.split)
        f("uInvertMask", if (spec.invert) 1f else 0f)
        f("uEdgeW", spec.edgeWidth)
        GLES20.glUniform3f(loc("uEdgeColor"), spec.edgeColor[0], spec.edgeColor[1], spec.edgeColor[2])
        f("uShadow", spec.shadow)
        f("uDistort", spec.distort.toFloat())
        f("uAmount", spec.amount)
        fun motion(n: String, t: FxTransform) =
            GLES20.glUniform4f(loc(n), t.x, t.y, t.scale, (t.rotate * PI / 180.0).toFloat())
        motion("uOutMove", spec.out)
        motion("uInMove", spec.incoming)
        f("uBlur", spec.blur)
        f("uWhip", spec.whip)
        f("uRgb", spec.rgb)
        f("uFlash", spec.flash)

        for (n in listOf("uBrightness", "uContrast", "uSaturation", "uOpacity")) f(n, grade[n]?.get(0) ?: 1f)
        for (n in listOf("uTemperature", "uTint", "uVignette", "uSepia", "uInvert")) f(n, grade[n]?.get(0) ?: 0f)
        for (n in listOf("uLift", "uGamma", "uGain")) {
            val v = grade[n] ?: floatArrayOf(0f, 0f, 0f)
            GLES20.glUniform3f(loc(n), v[0], v[1], v[2])
        }

        val pos = GLES20.glGetAttribLocation(program, "aPos")
        GLES20.glEnableVertexAttribArray(pos)
        GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(pos)
    }

    fun release() = GLES20.glDeleteProgram(program)

    private fun link(): Int {
        val p = GLES20.glCreateProgram()
        for ((type, src) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT)) {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "FX shader compile: " + GLES20.glGetShaderInfoLog(s) }
            GLES20.glAttachShader(p, s)
            GLES20.glDeleteShader(s)
        }
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "FX shader link: " + GLES20.glGetProgramInfoLog(p) }
        return p
    }

    companion object {
        private val IDENTITY_MATRIX = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )

        private const val VERTEX = """
attribute vec2 aPos;
uniform mat4 uMvpMatrix;
varying vec2 vUv;
void main() {
    vUv = vec2(aPos.x * 0.5 + 0.5, 0.5 - aPos.y * 0.5);
    gl_Position = uMvpMatrix * vec4(aPos, 0.0, 1.0);
}
"""

        private const val FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform sampler2D uFrom, uTo;
uniform float uP, uAspect, uShape, uAngle, uSoft, uJag, uScale, uCount, uSeed, uSplit, uInvertMask;
uniform float uEdgeW, uShadow, uDistort, uAmount, uBlur, uWhip, uRgb, uFlash;
uniform float uBrightness, uContrast, uSaturation, uTemperature, uTint, uVignette, uOpacity, uSepia, uInvert;
uniform vec3 uEdgeColor, uLift, uGamma, uGain;
uniform vec4 uOutMove, uInMove;

float hash(vec2 p) { return fract(sin(dot(p + uSeed, vec2(127.1, 311.7))) * 43758.5453); }
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
               mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}
float fbm(vec2 p) { return (noise(p) + 0.5 * noise(p * 2.1) + 0.25 * noise(p * 4.3)) / 1.75; }
float mid() { return sin(clamp(uP, 0.0, 1.0) * 3.14159265); }
vec2 rot(vec2 v, float a) { return vec2(v.x * cos(a) - v.y * sin(a), v.x * sin(a) + v.y * cos(a)); }

vec2 moved(vec2 uv, vec4 m, float k) {
    vec2 a = vec2(uAspect, 1.0);
    vec2 q = (uv - 0.5 - m.xy * k) * a;
    q = rot(q, -m.w * k) / mix(1.0, m.z, k);
    return q / a + 0.5;
}

vec2 distort(vec2 uv) {
    float k = uAmount * mid();
    if (uDistort < 0.5 || k <= 0.01) return uv;
    vec2 c = (uv - 0.5) * vec2(uAspect, 1.0);
    float r = length(c);
    if (uDistort < 1.5) uv += c / max(r, 0.001) * sin(r * 40.0 - uP * 25.0) * k * 0.04;
    else if (uDistort < 2.5) uv.x += sin(uv.y * 18.0 + uP * 12.0) * k * 0.06;
    else if (uDistort < 3.5) uv = rot(c, max(0.0, 0.8 - r) * k * 8.0) / vec2(uAspect, 1.0) + 0.5;
    else if (uDistort < 4.5) {
        vec2 n = vec2(uAspect, 1.0) * mix(400.0, 24.0, k);
        uv = (floor(uv * n) + 0.5) / n;
    } else if (uDistort < 5.5) {
        float h = hash(vec2(floor(uv.y * 18.0), floor(uP * 14.0)));
        if (h > 0.55) uv.x += (h - 0.78) * k * 0.5;
    } else uv = 0.5 + (uv - 0.5) * (1.0 - k * 0.6 * max(0.0, 1.0 - r * 1.6));
    return uv;
}

vec3 tex(sampler2D s, vec2 uv) {
    return texture2D(s, 1.0 - abs(mod(uv, 2.0) - 1.0)).rgb;
}

vec3 look(sampler2D s, vec2 uv) {
    float m = mid();
    vec2 step_ = (uv - 0.5) * uBlur * m * 0.12 + vec2(uWhip * m * 0.04, 0.0);
    vec3 c = tex(s, uv);
    if (uBlur + uWhip > 0.0) {
        for (int i = 1; i < 6; i++) c += tex(s, uv - step_ * float(i));
        c /= 6.0;
    }
    if (uRgb > 0.0) {
        c.r = mix(c.r, tex(s, uv + vec2(uRgb * m * 0.035, 0.0)).r, 0.9);
        c.b = mix(c.b, tex(s, uv - vec2(uRgb * m * 0.035, 0.0)).b, 0.9);
    }
    return c;
}

float field(vec2 uv) {
    vec2 a = vec2(uAspect, 1.0);
    vec2 c = (uv - 0.5) * a;
    vec2 d = vec2(cos(uAngle), sin(uAngle));
    float line = dot(uv - 0.5, d) / (abs(d.x) + abs(d.y)) + 0.5;
    float t = uP;
    if (uShape < 0.5) return 0.5;
    if (uShape < 1.5) t = line;
    else if (uShape < 2.5) t = length(c) / length(0.5 * a);
    else if (uShape < 3.5) t = (abs(c.x) + abs(c.y)) / (0.5 * uAspect + 0.5);
    else if (uShape < 4.5) t = fract((atan(c.x, -c.y) - uAngle) / 6.2831853);
    else if (uShape < 5.5) t = fract(line * floor(uCount));
    else if (uShape < 6.5) t = hash(floor(uv * a * uCount));
    else t = (fbm(uv * a * uScale) - 0.5) * 1.5 + 0.5;
    t += (noise(uv * a * uScale * 3.0) - 0.5) * uJag;
    return clamp(t, 0.0, 1.0);
}

vec3 droplets(vec2 uv, vec3 from, vec2 toUv) {
    vec2 a = vec2(uAspect, 1.0);
    vec2 g = uv * a * uCount;
    float best = 9.0;
    vec2 offset = vec2(0.0);
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec2 id = floor(g) + vec2(float(x), float(y));
            vec2 centre = id + 0.15 + 0.7 * vec2(hash(id), hash(id + 7.3));
            float radius = (uP - hash(id + 3.1) * 0.55) * (1.8 + hash(id + 9.9));
            if (radius > 0.001) {
                float d = length(g - centre) / radius;
                if (d < best) {
                    best = d;
                    offset = (g - centre) / uCount / a;
                }
            }
        }
    }
    vec3 col = from;
    if (best < 1.0) {
        vec3 drop = look(uTo, toUv - offset * uAmount * (1.0 - uP));
        float shine = smoothstep(0.3, 0.0, length(offset * a * uCount / max(uP * 1.6, 0.2) + vec2(0.3)));
        drop *= 1.0 - 0.45 * smoothstep(0.65, 1.0, best) * (1.0 - uP);
        drop += shine * 0.5 * (1.0 - uP);
        col = mix(from, drop, smoothstep(1.0, 0.92, best));
    }
    return mix(col, look(uTo, toUv), smoothstep(0.75, 1.0, uP));
}

vec3 tear(vec2 uv, vec3 to) {
    vec2 n = vec2(cos(uAngle), sin(uAngle));
    vec2 along = vec2(-n.y, n.x);
    float off = uSplit * uP;
    float width = uEdgeW * min(1.0, uP * 10.0);
    vec3 col = to;
    for (int i = 0; i < 2; i++) {
        float side = i == 0 ? -1.0 : 1.0;
        vec2 src = uv - n * off * side;
        float s = dot(src - 0.5, along);
        float cut = (noise(vec2(s * uScale, 0.5)) - 0.5) * uJag * 2.0
                  + (noise(vec2(s * uScale * 7.0, 2.5)) - 0.5) * uJag * 0.35;
        float dist = (dot(src - 0.5, n) - cut) * side;
        bool inside = src.x >= 0.0 && src.x <= 1.0 && src.y >= 0.0 && src.y <= 1.0;
        if (inside && dist >= 0.0) {
            float paper = width * (0.5 + noise(vec2(s * 90.0, side)));
            vec3 piece = look(uFrom, moved(src, uOutMove, uP));
            return dist < paper ? uEdgeColor * (0.9 + 0.1 * noise(src * 300.0)) : piece;
        }
        if (inside) col *= 1.0 - uShadow * min(1.0, uP * 10.0) * smoothstep(-0.05, 0.0, dist);
    }
    return col;
}

vec3 grade(vec3 col) {
    col = ((col - 0.5) * uContrast + 0.5) * uBrightness;
    float l = clamp(dot(col, vec3(0.2126, 0.7152, 0.0722)), 0.0, 1.0);
    float wl = (1.0 - l) * (1.0 - l);
    float wg = l * l;
    col += uLift * wl * 0.45 + uGamma * clamp(1.0 - wl - wg, 0.0, 1.0) * 0.45;
    col *= vec3(1.0) + uGain * wg * 0.65;
    col = mix(vec3(dot(col, vec3(0.2126, 0.7152, 0.0722))), col, uSaturation);
    col.r += uTemperature * 0.16;
    col.b -= uTemperature * 0.16;
    col.g -= uTint * 0.12;
    vec3 sep = vec3(dot(col, vec3(0.393, 0.769, 0.189)), dot(col, vec3(0.349, 0.686, 0.168)),
                    dot(col, vec3(0.272, 0.534, 0.131)));
    col = mix(col, sep, uSepia);
    col = mix(col, vec3(1.0) - col, uInvert);
    col *= 1.0 - smoothstep(0.32, 0.85, distance(vUv, vec2(0.5))) * uVignette * 0.82;
    return col;
}

void main() {
    vec2 uv = distort(vUv);
    vec2 toUv = moved(uv, uInMove, 1.0 - uP);
    vec3 col;
    if (uP <= 0.0) col = tex(uFrom, vUv);
    else if (uP >= 1.0) col = tex(uTo, vUv);
    else if (uShape > 8.5) col = tear(uv, look(uTo, toUv));
    else {
        vec3 from = look(uFrom, moved(uv, uOutMove, uP));
        if (uShape > 7.5) col = droplets(uv, from, toUv);
        else {
            float t = field(uv);
            if (uInvertMask > 0.5) t = 1.0 - t;
            float soft = uShape < 0.5 ? 0.5 : uSoft;
            float front = uP * (1.0 + 2.0 * soft) - soft;
            col = mix(from, look(uTo, toUv), smoothstep(t - soft, t + soft, front));
            if (uEdgeW > 0.0) {
                float band = 1.0 - smoothstep(0.0, uEdgeW, abs(t - front));
                col = mix(col, uEdgeColor, band * min(1.0, mid() * 4.0));
            }
        }
    }
    col += uFlash * mid() * mid();
    gl_FragColor = vec4(clamp(grade(col), 0.0, 1.0), uOpacity);
}
"""
    }
}
