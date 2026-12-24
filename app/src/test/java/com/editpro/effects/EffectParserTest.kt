package com.editpro.effects

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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

    @Test
    fun allBundledEffectJsonsParseCleanlyWithUniqueIds() {
        val dir = listOf(
            File("src/main/assets/effects"),
            File("app/src/main/assets/effects")
        ).firstOrNull { it.isDirectory }
            ?: error("Could not locate assets/effects directory")

        val files = dir.listFiles { f -> f.isFile && f.extension == "json" }?.sortedBy { it.name }.orEmpty()
        assertTrue("Expected at least 21 bundled effects, found ${files.size}", files.size >= 21)

        val ids = mutableSetOf<String>()
        var lookCount = 0
        for (file in files) {
            val res = EffectParser.parse(file.readText())
            assertTrue(
                "${file.name} failed to parse: ${(res as? EffectParseResult.Failed)?.errors}",
                res is EffectParseResult.Ok
            )
            val effect = (res as EffectParseResult.Ok).effect
            assertTrue("Duplicate effect id ${effect.id} in ${file.name}", ids.add(effect.id))
            if (effect.kind == EffectKind.LOOK) {
                lookCount++
                assertNotNull("Look ${effect.id} must have a grade", effect.grade)
            }
        }

        assertTrue("Expected at least 18 bundled looks, found $lookCount", lookCount >= 18)
        for (required in listOf(
            "neutral", "warm-film", "cube-spin", "page-turn", "shards",
            "archival-sepia", "noir-bw", "high-contrast-bw", "vintage-16mm",
            "faded-film", "kodak-warm", "cold-thriller", "teal-and-orange",
            "muted-documentary", "bleach-bypass", "golden-hour", "night-blue",
            "newsroom-clean", "warm-sunset", "arctic-steel", "retro-vhs-warm",
            "emerald-mystery", "desert-ochre"
        )) {
            assertTrue("Missing required effect $required", required in ids)
        }
    }
}
