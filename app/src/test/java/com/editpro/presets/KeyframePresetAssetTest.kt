package com.editpro.presets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class KeyframePresetAssetTest {

    @Test
    fun allBundledPresetJsonsParseCleanlyWithUniqueIds() {
        val dir = listOf(
            File("src/main/assets/presets"),
            File("app/src/main/assets/presets")
        ).firstOrNull { it.isDirectory }
            ?: error("Could not locate assets/presets directory")

        val files = dir.listFiles { f -> f.isFile && f.extension == "json" }?.sortedBy { it.name }.orEmpty()
        assertTrue("Expected at least 19 bundled presets, found ${files.size}", files.size >= 19)

        val ids = mutableSetOf<String>()
        for (file in files) {
            val res = KeyframePresetLibrary.parse(file.readText())
            assertTrue(
                "${file.name} failed to parse: ${(res as? KeyframePresetLibrary.Result.Failed)?.errors}",
                res is KeyframePresetLibrary.Result.Ok
            )
            val preset = (res as KeyframePresetLibrary.Result.Ok).preset
            assertTrue("Duplicate preset id ${preset.id} in ${file.name}", ids.add(preset.id))
            assertFalse("Bundled preset ${preset.id} should not be marked imported", preset.isImported)
            assertTrue("Preset ${preset.id} must have a non-blank label", preset.label.isNotBlank())
            assertTrue("Preset ${preset.id} must have at least 2 keyframes", preset.keys.size >= 2)
            assertTrue(
                "Preset ${preset.id} keys must stay in [0, 1]",
                preset.keys.all { it.at in 0.0..1.0 }
            )
            if (preset.anchor != PresetAnchor.FULL) {
                assertTrue("Anchored preset ${preset.id} must have positive spanSec", preset.spanSec > 0.0)
            }
        }

        // Essential presets for basic and documentary editing
        for (required in listOf(
            "ken-burns", "ken-burns-out", "slow-zoom-in", "slow-zoom-out",
            "fade-in", "fade-out", "dim-in", "dim-out", "drift-tl-br",
            "archival-pan-left", "archival-pan-right", "lower-third-left",
            "lower-third-right", "title-drop", "title-rise",
            "subtle-push", "subtle-pull", "slow-reveal", "soft-settle"
        )) {
            assertTrue("Missing required preset $required", required in ids)
        }
    }

    @Test
    fun rejectsMalformedPresetJsonWithErrors() {
        val bad = KeyframePresetLibrary.parse("""{"format":"wrong","version":2,"id":"Bad ID","label":"","keys":[]}""")
        assertTrue(bad is KeyframePresetLibrary.Result.Failed)
        assertEquals(5, (bad as KeyframePresetLibrary.Result.Failed).errors.size)
    }
}
