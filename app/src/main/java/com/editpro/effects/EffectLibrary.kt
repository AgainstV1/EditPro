package com.editpro.effects

import android.content.Context

/**
 * Loads effect JSON bundled in assets/effects. Bad files are reported, never thrown, so one broken
 * file cannot stop the app from starting.
 */
object EffectLibrary {

    data class Loaded(val effects: List<EffectDefinition>, val errors: List<String>)

    fun load(context: Context, dir: String = "effects"): Loaded {
        val effects = mutableListOf<EffectDefinition>()
        val errors = mutableListOf<String>()

        val names = runCatching { context.assets.list(dir)?.sorted().orEmpty() }
            .getOrDefault(emptyList())

        for (name in names) {
            if (!name.endsWith(".json")) continue
            val text = runCatching {
                context.assets.open("$dir/$name").bufferedReader().use { it.readText() }
            }.getOrNull()
            if (text == null) {
                errors += "$name: could not be read"
                continue
            }
            when (val result = EffectParser.parse(text)) {
                is EffectParseResult.Ok -> effects += result.effect
                is EffectParseResult.Failed -> errors += result.errors.map { "$name: $it" }
            }
        }
        return Loaded(effects.sortedBy { it.name }, errors)
    }
}
