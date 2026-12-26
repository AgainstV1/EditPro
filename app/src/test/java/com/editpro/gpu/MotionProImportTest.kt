package com.editpro.gpu

import com.editpro.effects.EffectParser
import com.editpro.effects.EffectParseResult
import com.editpro.presets.KeyframePresetLibrary
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MotionPro builds the effects EditPro no longer bundles. These are the exact shapes its exporter
 * writes, run through EditPro's own parsers, so a template sent over the bridge is known to load.
 */
class MotionProImportTest {

    @Test
    fun fxTransitionFromMotionProParses() {
        val json = """
            {"format":"editpro-transition","version":1,"id":"glitch-cut","label":"Glitch Cut",
             "durationSec":0.5,"kind":"fx",
             "fx":{"shape":"grid","count":6,"distort":{"type":"glitch","amount":1},"rgb":1}}
        """.trimIndent()
        val result = SimpleTransitionLibrary.parse(json)
        assertTrue("rejected: $result", result is SimpleTransitionLibrary.Result.Ok)
        val t = (result as SimpleTransitionLibrary.Result.Ok).transition
        assertTrue(t.kind == TransitionKind.FX)
        assertTrue(t.fx != null)
    }

    @Test
    fun fxTearTransitionFromMotionProParses() {
        val json = """
            {"format":"editpro-transition","version":1,"id":"paper-tear","label":"Paper Tear",
             "durationSec":0.9,"kind":"fx",
             "fx":{"shape":"tear","angle":12,"jagged":0.07,"scale":6,
                   "edge":{"width":0.018,"color":"#FFF8EC","shadow":0.45},"curve":[0.5,0,0.75,0.6]}}
        """.trimIndent()
        assertTrue(SimpleTransitionLibrary.parse(json) is SimpleTransitionLibrary.Result.Ok)
    }

    @Test
    fun twoDTransitionFromMotionProParses() {
        val json = """
            {"format":"editpro-transition","version":1,"id":"dip-sepia","label":"Dip to Sepia",
             "durationSec":0.7,"kind":"dip","params":{"r":0.44,"g":0.32,"b":0.18}}
        """.trimIndent()
        val result = SimpleTransitionLibrary.parse(json)
        assertTrue(result is SimpleTransitionLibrary.Result.Ok)
        assertTrue((result as SimpleTransitionLibrary.Result.Ok).transition.kind == TransitionKind.DIP)
    }

    @Test
    fun lookFromMotionProParses() {
        val json = """
            {"format":"editpro-effect","version":1,"id":"teal-and-orange","name":"Teal & Orange",
             "kind":"look",
             "grade":{"brightness":100,"contrast":120,"saturation":118,"temperature":14,"vignette":22}}
        """.trimIndent()
        assertTrue(EffectParser.parse(json) is EffectParseResult.Ok)
    }

    @Test
    fun presetWithCurveFromMotionProParses() {
        val json = """
            {"format":"editpro-preset","version":1,"id":"crash-zoom-in","label":"Crash Zoom In",
             "anchor":"head","spanSec":0.28,
             "keys":[{"at":0.0,"scale":100,"curve":[0.05,0.85,0.2,1]},{"at":1.0,"scale":146}]}
        """.trimIndent()
        val result = KeyframePresetLibrary.parse(json)
        assertTrue("rejected: $result", result is KeyframePresetLibrary.Result.Ok)
        val p = (result as KeyframePresetLibrary.Result.Ok).preset
        assertTrue(p.keys.first().curve != null)
    }
}
