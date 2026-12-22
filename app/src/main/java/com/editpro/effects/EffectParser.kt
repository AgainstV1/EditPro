package com.editpro.effects

import org.json.JSONObject

sealed interface EffectParseResult {
    data class Ok(val effect: EffectDefinition) : EffectParseResult
    data class Failed(val errors: List<String>) : EffectParseResult
}

/**
 * Parses the one JSON format the app accepts, for both transitions and looks.
 *
 * Every field is checked and a file either produces a complete [EffectDefinition] or a list of
 * human-readable problems. Nothing half-valid ever reaches the renderer, and a bad file from an
 * agent is reported rather than crashing the app.
 */
object EffectParser {

    const val FORMAT = "editpro-effect"
    const val VERSION = 1

    private val ID_PATTERN = Regex("^[a-z0-9][a-z0-9-]{1,40}$")
    private val EASINGS = setOf("linear", "easeIn", "easeOut", "easeInOut", "spring")

    fun parse(json: String): EffectParseResult {
        val root = runCatching { JSONObject(json) }.getOrElse {
            return EffectParseResult.Failed(listOf("not valid JSON"))
        }

        val errors = mutableListOf<String>()

        val format = root.optString("format", "")
        if (format != FORMAT) errors += "format must be \"$FORMAT\", found \"$format\""

        val version = root.optInt("version", -1)
        if (version != VERSION) errors += "version must be $VERSION, found $version"

        val id = root.optString("id", "").trim()
        if (!ID_PATTERN.matches(id)) {
            errors += "id must be lowercase letters, digits and dashes (2-41 chars), found \"$id\""
        }

        val name = root.optString("name", "").trim()
        if (name.isEmpty()) errors += "name is required"
        if (name.length > 40) errors += "name must be 40 characters or fewer"

        val kindRaw = root.optString("kind", "").uppercase()
        val kind = EffectKind.entries.firstOrNull { it.name == kindRaw }
        if (kind == null) {
            errors += "kind must be one of ${EffectKind.entries.joinToString { it.name.lowercase() }}"
        }

        val duration = root.optDouble("durationSec", 0.8)
        if (duration.isNaN() || duration < 0.1 || duration > 10.0) {
            errors += "durationSec must be between 0.1 and 10"
        }

        val easing = root.optString("easing", "easeInOut")
        if (easing !in EASINGS) {
            errors += "easing must be one of ${EASINGS.joinToString()}"
        }

        val primitive = root.optString("primitive", "").uppercase()
            .takeIf { it.isNotEmpty() }
            ?.let { raw ->
                Primitive.entries.firstOrNull { it.name == raw }.also {
                    if (it == null) errors += "primitive must be one of ${Primitive.entries.joinToString { p -> p.name.lowercase() }}"
                }
            }

        val camera = root.optJSONObject("camera")
        val cameraStart = camera?.optJSONObject("start")?.let { parseCamera(it, "camera.start", errors) }
        val cameraEnd = camera?.optJSONObject("end")?.let { parseCamera(it, "camera.end", errors) }

        val layers = mutableListOf<LayerBinding>()
        root.optJSONArray("layers")?.let { array ->
            for (i in 0 until array.length()) {
                val entry = array.optJSONObject(i)
                if (entry == null) {
                    errors += "layers[$i] must be an object"
                    continue
                }
                val sourceRaw = entry.optString("source", "").uppercase()
                val source = LayerSource.entries.firstOrNull { it.name == sourceRaw }
                if (source == null) {
                    errors += "layers[$i].source must be outgoing or incoming"
                    continue
                }
                layers += LayerBinding(source, entry.optString("face", "front"))
            }
        }

        val params = mutableMapOf<String, Double>()
        root.optJSONObject("params")?.let { obj ->
            obj.keys().forEach { key ->
                val value = obj.optDouble(key, Double.NaN)
                if (value.isNaN() || value.isInfinite()) {
                    errors += "params.$key must be a number"
                } else {
                    params[key] = value
                }
            }
        }

        val grade = root.optJSONObject("grade")?.let { parseGrade(it, errors) }

        when (kind) {
            EffectKind.TRANSITION -> {
                if (primitive == null) errors += "a transition needs a primitive"
                if (layers.isEmpty()) errors += "a transition needs at least one layer"
            }
            EffectKind.LOOK -> if (grade == null) errors += "a look needs a grade block"
            EffectKind.ANIMATION -> if (primitive == null) errors += "an animation needs a primitive"
            null -> Unit
        }

        if (errors.isNotEmpty()) return EffectParseResult.Failed(errors)

        return EffectParseResult.Ok(
            EffectDefinition(
                id = id,
                name = name,
                kind = kind!!,
                durationSec = duration,
                primitive = primitive,
                easing = easing,
                cameraStart = cameraStart,
                cameraEnd = cameraEnd,
                layers = layers,
                params = params,
                grade = grade
            )
        )
    }

    private fun parseCamera(obj: JSONObject, path: String, errors: MutableList<String>): CameraKey? {
        val distance = obj.optDouble("distance", Double.NaN)
        val yaw = obj.optDouble("yawDeg", 0.0)
        val pitch = obj.optDouble("pitchDeg", 0.0)
        if (distance.isNaN() || distance <= 0.0) {
            errors += "$path.distance must be greater than 0"
            return null
        }
        if (yaw < -360.0 || yaw > 360.0) errors += "$path.yawDeg must be between -360 and 360"
        if (pitch < -180.0 || pitch > 180.0) errors += "$path.pitchDeg must be between -180 and 180"
        return CameraKey(distance, yaw, pitch)
    }

    private fun parseGrade(obj: JSONObject, errors: MutableList<String>): Grade? {
        fun read(key: String, default: Double, min: Double, max: Double): Double {
            val value = obj.optDouble(key, default)
            if (value.isNaN() || value < min || value > max) {
                errors += "grade.$key must be between $min and $max"
                return default
            }
            return value
        }
        return Grade(
            brightness = read("brightness", 100.0, 0.0, 300.0),
            contrast = read("contrast", 100.0, 0.0, 300.0),
            saturation = read("saturation", 100.0, 0.0, 300.0),
            temperature = read("temperature", 0.0, -100.0, 100.0),
            vignette = read("vignette", 0.0, 0.0, 100.0)
        )
    }
}
