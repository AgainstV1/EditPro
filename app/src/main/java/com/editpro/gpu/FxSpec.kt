package com.editpro.gpu

import org.json.JSONObject

/**
 * The declarative recipe behind `"kind": "fx"` transitions. JSON only picks names and numbers;
 * all GLSL lives in [FxShader]. Identical in EditPro and MotionPro: change both together.
 */
data class FxTransform(val x: Float = 0f, val y: Float = 0f, val scale: Float = 1f, val rotate: Float = 0f)

data class FxSpec(
    val shape: Int = 0,
    val angle: Float = 0f,
    val softness: Float = 0.02f,
    val jagged: Float = 0f,
    val scale: Float = 6f,
    val count: Float = 8f,
    val seed: Float = 1f,
    val split: Float = 1.3f,
    val invert: Boolean = false,
    val edgeWidth: Float = 0f,
    val edgeColor: FloatArray = floatArrayOf(1f, 1f, 1f),
    val shadow: Float = 0f,
    val distort: Int = 0,
    val amount: Float = 0.5f,
    val out: FxTransform = FxTransform(),
    val incoming: FxTransform = FxTransform(),
    val blur: Float = 0f,
    val whip: Float = 0f,
    val rgb: Float = 0f,
    val flash: Float = 0f,
    val curve: DoubleArray = doubleArrayOf(0.42, 0.0, 0.58, 1.0)
) {
    /** Cubic-bezier timing. Bisection, so very steep curves stay stable. */
    fun ease(t: Double): Float {
        val x = t.coerceIn(0.0, 1.0)
        if (x <= 0.0) return 0f
        if (x >= 1.0) return 1f
        fun bez(s: Double, a: Double, b: Double) =
            3 * (1 - s) * (1 - s) * s * a + 3 * (1 - s) * s * s * b + s * s * s
        var lo = 0.0
        var hi = 1.0
        repeat(30) {
            val mid = (lo + hi) / 2
            if (bez(mid, curve[0], curve[2]) < x) lo = mid else hi = mid
        }
        return bez((lo + hi) / 2, curve[1], curve[3]).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        val SHAPES = listOf("fade", "linear", "circle", "diamond", "clock", "blinds", "grid", "noise", "droplets", "tear")
        val DISTORTS = listOf("none", "ripple", "wave", "swirl", "pixelate", "glitch", "bulge")
        private val KEYS = setOf(
            "shape", "angle", "softness", "jagged", "scale", "count", "seed", "split", "invert",
            "edge", "distort", "out", "in", "blur", "whip", "rgb", "flash", "curve"
        )

        /** Returns the spec, or null after adding readable messages to [errors]. */
        fun parse(o: JSONObject?, errors: MutableList<String>): FxSpec? {
            if (o == null) {
                errors += "kind \"fx\" needs an \"fx\" object"
                return null
            }
            val before = errors.size

            fun checkKeys(j: JSONObject, allowed: Set<String>, path: String) {
                j.keys().forEach { if (it !in allowed) errors += "$path.$it is not a known field" }
            }
            fun num(j: JSONObject?, key: String, def: Float, min: Float, max: Float): Float {
                if (j == null || !j.has(key)) return def
                val v = j.optDouble(key, Double.NaN)
                if (!v.isFinite()) {
                    errors += "fx: $key must be a number"
                    return def
                }
                return v.toFloat().coerceIn(min, max)
            }
            fun block(key: String, allowed: Set<String>): JSONObject? {
                if (!o.has(key)) return null
                val j = o.optJSONObject(key)
                if (j == null) errors += "fx.$key must be an object" else checkKeys(j, allowed, "fx.$key")
                return j
            }
            fun name(j: JSONObject?, key: String, list: List<String>, def: String): Int {
                val raw = j?.optString(key, def) ?: def
                val i = list.indexOf(raw.lowercase())
                if (i < 0) errors += "fx: $key must be one of ${list.joinToString()}"
                return i.coerceAtLeast(0)
            }
            fun motion(key: String): FxTransform {
                val j = block(key, setOf("x", "y", "scale", "rotate"))
                return FxTransform(
                    num(j, "x", 0f, -2f, 2f), num(j, "y", 0f, -2f, 2f),
                    num(j, "scale", 1f, 0.05f, 8f), num(j, "rotate", 0f, -1080f, 1080f)
                )
            }

            checkKeys(o, KEYS, "fx")
            val edge = block("edge", setOf("width", "color", "shadow"))
            val dist = block("distort", setOf("type", "amount"))

            val hex = edge?.optString("color", "#FFFFFF") ?: "#FFFFFF"
            val color = if (Regex("^#[0-9a-fA-F]{6}$").matches(hex)) {
                FloatArray(3) { hex.substring(1 + it * 2, 3 + it * 2).toInt(16) / 255f }
            } else {
                errors += "fx.edge.color must look like #FFF8EE"
                floatArrayOf(1f, 1f, 1f)
            }

            var curve = FxSpec().curve
            if (o.has("curve")) {
                val a = o.optJSONArray("curve")
                val v = if (a != null && a.length() == 4) DoubleArray(4) { a.optDouble(it, Double.NaN) } else null
                if (v == null || v.any { !it.isFinite() } || v[0] !in 0.0..1.0 || v[2] !in 0.0..1.0) {
                    errors += "fx.curve must be [x1,y1,x2,y2] with x1 and x2 between 0 and 1"
                } else {
                    curve = v
                }
            }

            val spec = FxSpec(
                shape = name(o, "shape", SHAPES, "fade"),
                angle = num(o, "angle", 0f, -360f, 360f),
                softness = num(o, "softness", 0.02f, 0.002f, 0.5f),
                jagged = num(o, "jagged", 0f, 0f, 0.5f),
                scale = num(o, "scale", 6f, 1f, 60f),
                count = num(o, "count", 8f, 1f, 40f),
                seed = num(o, "seed", 1f, 0f, 100f),
                split = num(o, "split", 1.3f, 1.1f, 3f),
                invert = o.optBoolean("invert", false),
                edgeWidth = num(edge, "width", 0f, 0f, 0.2f),
                edgeColor = color,
                shadow = num(edge, "shadow", 0f, 0f, 1f),
                distort = name(dist, "type", DISTORTS, "none"),
                amount = num(dist, "amount", 0.5f, 0f, 1f),
                out = motion("out"),
                incoming = motion("in"),
                blur = num(o, "blur", 0f, 0f, 1f),
                whip = num(o, "whip", 0f, 0f, 1f),
                rgb = num(o, "rgb", 0f, 0f, 1f),
                flash = num(o, "flash", 0f, 0f, 1f),
                curve = curve
            )
            return if (errors.size == before) spec else null
        }
    }
}
