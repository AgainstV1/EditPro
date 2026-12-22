package com.editpro.effects

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectParserTest {

    private fun transitionJson(
        id: String = "cube-spin",
        primitive: String = "\"primitive\": \"cube\",",
        layers: String = "\"layers\": [{\"source\":\"outgoing\",\"face\":\"front\"},{\"source\":\"incoming\",\"face\":\"back\"}],"
    ) = """
        {
          "format": "editpro-effect",
          "version": 1,
          "id": "$id",
          "name": "Cube Spin",
          "kind": "transition",
          "durationSec": 0.8,
          $primitive
          $layers
          "camera": {
            "start": { "distance": 3.0, "yawDeg": 0, "pitchDeg": 0 },
            "end":   { "distance": 3.0, "yawDeg": 90, "pitchDeg": 0 }
          }
        }
    """.trimIndent()

    private fun ok(json: String): EffectDefinition {
        val result = EffectParser.parse(json)
        assertTrue("expected success, got $result", result is EffectParseResult.Ok)
        return (result as EffectParseResult.Ok).effect
    }

    private fun errors(json: String): List<String> {
        val result = EffectParser.parse(json)
        assertTrue("expected failure, got $result", result is EffectParseResult.Failed)
        return (result as EffectParseResult.Failed).errors
    }

    @Test
    fun parsesAValidTransition() {
        val effect = ok(transitionJson())
        assertEquals("cube-spin", effect.id)
        assertEquals(EffectKind.TRANSITION, effect.kind)
        assertEquals(Primitive.CUBE, effect.primitive)
        assertEquals(2, effect.layers.size)
        assertEquals(90.0, effect.cameraEnd!!.yawDeg, 1e-9)
    }

    @Test
    fun parsesAValidLook() {
        val effect = ok(
            """
            {
              "format": "editpro-effect",
              "version": 1,
              "id": "warm-film",
              "name": "Warm Film",
              "kind": "look",
              "grade": { "brightness": 102, "contrast": 112, "saturation": 92, "temperature": 12, "vignette": 18 }
            }
            """.trimIndent()
        )
        assertEquals(EffectKind.LOOK, effect.kind)
        assertEquals(112.0, effect.grade!!.contrast, 1e-9)
    }

    @Test
    fun rejectsWrongFormat() {
        val json = transitionJson().replace("editpro-effect", "something-else")
        assertTrue(errors(json).any { it.contains("format") })
    }

    @Test
    fun rejectsBadId() {
        assertTrue(errors(transitionJson(id = "Cube Spin!")).any { it.contains("id must be") })
    }

    @Test
    fun rejectsUnknownPrimitive() {
        val json = transitionJson(primitive = "\"primitive\": \"torus\",")
        assertTrue(errors(json).any { it.contains("primitive must be one of") })
    }

    @Test
    fun rejectsTransitionWithoutLayers() {
        val json = transitionJson(layers = "\"layers\": [],")
        assertTrue(errors(json).any { it.contains("at least one layer") })
    }

    @Test
    fun rejectsOutOfRangeDuration() {
        val json = transitionJson().replace("\"durationSec\": 0.8", "\"durationSec\": 45")
        assertTrue(errors(json).any { it.contains("durationSec") })
    }

    @Test
    fun rejectsLookWithoutGrade() {
        val json = """
            { "format": "editpro-effect", "version": 1, "id": "plain", "name": "Plain", "kind": "look" }
        """.trimIndent()
        assertTrue(errors(json).any { it.contains("needs a grade") })
    }

    @Test
    fun rejectsInvalidJson() {
        assertEquals(listOf("not valid JSON"), errors("{ not json"))
    }

    @Test
    fun rejectsNonNumericParam() {
        val json = transitionJson().replace(
            "\"camera\"",
            "\"params\": { \"segments\": \"lots\" },\n          \"camera\""
        )
        assertTrue(errors(json).any { it.contains("params.segments") })
    }

    @Test
    fun rejectsCameraBehindTheEye() {
        val json = transitionJson().replace("\"distance\": 3.0, \"yawDeg\": 0", "\"distance\": 0.0, \"yawDeg\": 0")
        assertTrue(errors(json).any { it.contains("distance must be greater than 0") })
    }
}
