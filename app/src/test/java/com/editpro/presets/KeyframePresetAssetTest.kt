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
        assertTrue("Expected at least 48 bundled presets, found ${files.size}", files.size >= 48)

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
            "fade-black", "fade-white", "flash-white", "ken-burns", "ken-burns-out",
            "pop-in", "slide-in-right", "slide-up",
            "archival-pan-left", "archival-pan-right", "drift-tl-br",
            "subtle-push", "dramatic-push", "crash-zoom-in",
            "whip-pan-left", "handheld-subtle", "heartbeat-pulse",
            "noir-dip", "warm-flash", "cold-flash", "glitch-jitter",
            "elastic-pop", "title-rise", "lower-third-left", "end-card-drift"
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
