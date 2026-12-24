package com.editpro.effects

import android.content.Context
import java.io.File

/**
 * Loads effect JSON bundled in assets/effects and user/MotionPro-imported effects from
 * filesDir/effects. Bad files are reported, never thrown, so one broken file cannot stop startup.
 */
object EffectLibrary {

    private val ID = Regex("^[a-z0-9][a-z0-9-]{1,40}$")

    data class Loaded(val effects: List<EffectDefinition>, val errors: List<String>)

    private fun userDir(context: Context): File = File(context.filesDir, "effects").apply { mkdirs() }

    fun load(context: Context, dir: String = "effects"): Loaded {
        val byId = linkedMapOf<String, EffectDefinition>()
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
                is EffectParseResult.Ok -> byId[result.effect.id] = result.effect
                is EffectParseResult.Failed -> errors += result.errors.map { "$name: $it" }
            }
        }
        // User / MotionPro-imported effects override same-id built-ins
        userDir(context).listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.sortedBy { it.name.lowercase() }
            ?.forEach { file ->
                val text = runCatching { file.readText() }.getOrNull() ?: return@forEach
                when (val result = EffectParser.parse(text)) {
                    is EffectParseResult.Ok -> byId[result.effect.id] = result.effect
                    is EffectParseResult.Failed -> errors += result.errors.map { "${file.name}: $it" }
                }
            }
        return Loaded(byId.values.sortedBy { it.name }, errors)
    }

    /** Validates and persists an `editpro-effect` JSON (e.g. sent from MotionPro) into `filesDir/effects/`. */
    fun importEffect(context: Context, jsonText: String): EffectParseResult {
        val parsed = EffectParser.parse(jsonText)
        if (parsed is EffectParseResult.Ok) {
            runCatching {
                File(userDir(context), "${parsed.effect.id}.json").writeText(jsonText)
            }.onFailure {
                return EffectParseResult.Failed(listOf("Could not save effect"))
            }
        }
        return parsed
    }

    fun deleteImported(context: Context, id: String): Boolean {
        if (!ID.matches(id)) return false
        return File(userDir(context), "$id.json").delete()
    }
}
