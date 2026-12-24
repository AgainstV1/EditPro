package com.editpro.presets

import android.content.Context
import org.json.JSONObject

/** Where a preset's keyframes land inside the clip. */
enum class PresetAnchor { FULL, HEAD, TAIL }

/** One keyframe of a preset. `at` is 0..1 across the preset's span; null means "leave as is". */
data class PresetKey(
    val at: Double,
    val scale: Double? = null,
    val opacity: Double? = null,
    val rotation: Double? = null,
    val x: Double? = null,
    val y: Double? = null,
    val brightness: Double? = null,
    val contrast: Double? = null,
    val saturation: Double? = null,
    val temperature: Double? = null,
    val vignette: Double? = null
)

/**
 * A keyframe preset applied to the selected clip: slow zoom, shake, fade to black, and so on.
 *
 * Unlike the cut-based transitions, a preset writes keyframes into the clip, so it animates one
 * clip over its own length and is visible in the keyframe lane afterwards.
 */
data class KeyframePreset(
    val id: String,
    val label: String,
    val anchor: PresetAnchor = PresetAnchor.FULL,
    val spanSec: Double = 0.0,
    val keys: List<PresetKey>
)

/** Loads and validates the JSON files in the presets asset folder. */
object KeyframePresetLibrary {

    data class Loaded(val presets: List<KeyframePreset>, val errors: List<String>)

    private val ID = Regex("^[a-z0-9][a-z0-9-]{1,40}$")

    fun load(context: Context, dir: String = "presets"): Loaded {
        val out = mutableListOf<KeyframePreset>()
        val errors = mutableListOf<String>()
        val names = runCatching { context.assets.list(dir)?.sorted().orEmpty() }.getOrDefault(emptyList())
        for (name in names) {
            if (!name.endsWith(".json")) continue
            val text = runCatching {
                context.assets.open("$dir/$name").bufferedReader().use { it.readText() }
            }.getOrNull()
            if (text == null) { errors += "$name: could not be read"; continue }
            when (val r = parse(text)) {
                is Result.Ok -> out += r.preset
                is Result.Failed -> errors += r.errors.map { "$name: $it" }
            }
        }
        return Loaded(out, errors)
    }

    sealed interface Result {
        data class Ok(val preset: KeyframePreset) : Result
        data class Failed(val errors: List<String>) : Result
    }

    fun parse(json: String): Result {
        val root = runCatching { JSONObject(json) }.getOrElse { return Result.Failed(listOf("not valid JSON")) }
        val errors = mutableListOf<String>()

        if (root.optString("format") != "editpro-preset") errors += "format must be \"editpro-preset\""
        if (root.optInt("version", -1) != 1) errors += "version must be 1"

        val id = root.optString("id", "").trim()
        if (!ID.matches(id)) errors += "id must be lowercase letters, digits and dashes"

        val label = root.optString("label", "").trim()
        if (label.isEmpty()) errors += "label is required"

        val anchor = when (root.optString("anchor", "full").lowercase()) {
            "full" -> PresetAnchor.FULL
            "head" -> PresetAnchor.HEAD
            "tail" -> PresetAnchor.TAIL
            else -> { errors += "anchor must be full, head or tail"; PresetAnchor.FULL }
        }

        val span = root.optDouble("spanSec", 0.0)
        if (span.isNaN() || span < 0.0) errors += "spanSec must be a positive number"

        val keys = mutableListOf<PresetKey>()
        val arr = root.optJSONArray("keys")
        if (arr == null || arr.length() < 2) {
            errors += "keys must contain at least two keyframes"
        } else {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i)
                if (o == null) { errors += "keys[$i] must be an object"; continue }
                val at = o.optDouble("at", Double.NaN)
                if (at.isNaN() || at < 0.0 || at > 1.0) { errors += "keys[$i].at must be between 0 and 1"; continue }
                fun opt(k: String): Double? =
                    if (!o.has(k)) null else o.optDouble(k, Double.NaN).also {
                        if (it.isNaN()) errors += "keys[$i].$k must be a number"
                    }
                keys += PresetKey(
                    at = at,
                    scale = opt("scale"),
                    opacity = opt("opacity"),
                    rotation = opt("rotation"),
                    x = opt("x"),
                    y = opt("y"),
                    brightness = opt("brightness"),
                    contrast = opt("contrast"),
                    saturation = opt("saturation"),
                    temperature = opt("temperature"),
                    vignette = opt("vignette")
                )
            }
        }

        if (errors.isNotEmpty()) return Result.Failed(errors)
        return Result.Ok(KeyframePreset(id, label, anchor, span, keys.sortedBy { it.at }))
    }
}
