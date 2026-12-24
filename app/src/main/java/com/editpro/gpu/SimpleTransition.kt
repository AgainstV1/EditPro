package com.editpro.gpu

import android.content.Context
import org.json.JSONObject

/** The motion models the renderer knows how to draw. Adding a transition = a new JSON, not a new enum entry. */
enum class TransitionKind { DISSOLVE, DIP, SLIDE, PUSH, ZOOM, WIPE, SHAKE, SPIN }

/**
 * A 2D transition loaded from the JSON files in the transitions asset folder.
 *
 * The list used to be a Kotlin enum. It is data now: the renderer switches on [kind], and
 * [params] carry the direction, colour or strength. A new preset is a file, not a code change.
 */
data class SimpleTransition(
    val id: String,
    val label: String,
    val durationSec: Double = 0.6,
    val kind: TransitionKind = TransitionKind.DISSOLVE,
    val params: Map<String, Double> = emptyMap()
) {
    fun num(key: String, fallback: Double): Double = params[key] ?: fallback

    /** Transitions that fade the clip edges — used for the single-clip intro/outro fade. */
    val fadesEdges: Boolean
        get() = kind == TransitionKind.DISSOLVE || kind == TransitionKind.DIP || kind == TransitionKind.WIPE
}

/** Loads and validates the transition JSON files. Bad files are reported, never thrown. */
object SimpleTransitionLibrary {

    data class Loaded(val transitions: List<SimpleTransition>, val errors: List<String>)

    private val ID = Regex("^[a-z0-9][a-z0-9-]{1,40}$")

    fun load(context: Context, dir: String = "transitions"): Loaded {
        val out = mutableListOf<SimpleTransition>()
        val errors = mutableListOf<String>()
        val names = runCatching { context.assets.list(dir)?.sorted().orEmpty() }.getOrDefault(emptyList())
        for (name in names) {
            if (!name.endsWith(".json")) continue
            val text = runCatching {
                context.assets.open("$dir/$name").bufferedReader().use { it.readText() }
            }.getOrNull()
            if (text == null) { errors += "$name: could not be read"; continue }
            when (val r = parse(text)) {
                is Result.Ok -> out += r.transition
                is Result.Failed -> errors += r.errors.map { "$name: $it" }
            }
        }
        return Loaded(out, errors)
    }

    sealed interface Result {
        data class Ok(val transition: SimpleTransition) : Result
        data class Failed(val errors: List<String>) : Result
    }

    fun parse(json: String): Result {
        val root = runCatching { JSONObject(json) }.getOrElse { return Result.Failed(listOf("not valid JSON")) }
        val errors = mutableListOf<String>()

        if (root.optString("format") != "editpro-transition") errors += "format must be \"editpro-transition\""
        if (root.optInt("version", -1) != 1) errors += "version must be 1"

        val id = root.optString("id", "").trim()
        if (!ID.matches(id)) errors += "id must be lowercase letters, digits and dashes"

        val label = root.optString("label", "").trim()
        if (label.isEmpty()) errors += "label is required"

        val duration = root.optDouble("durationSec", 0.6)
        if (duration.isNaN() || duration < 0.1 || duration > 5.0) errors += "durationSec must be between 0.1 and 5"

        val kindRaw = root.optString("kind", "").uppercase()
        val kind = TransitionKind.entries.firstOrNull { it.name == kindRaw }
        if (kind == null) errors += "kind must be one of ${TransitionKind.entries.joinToString { it.name.lowercase() }}"

        val params = mutableMapOf<String, Double>()
        root.optJSONObject("params")?.let { obj ->
            obj.keys().forEach { key ->
                val v = obj.optDouble(key, Double.NaN)
                if (v.isNaN() || v.isInfinite()) errors += "params.$key must be a number" else params[key] = v
            }
        }

        if (errors.isNotEmpty()) return Result.Failed(errors)
        return Result.Ok(SimpleTransition(id, label, duration, kind!!, params))
    }
}
