package com.editpro.gpu

import com.editpro.effects.CameraKey
import com.editpro.effects.EffectDefinition
import com.editpro.effects.EffectKind
import com.editpro.effects.Grade
import com.editpro.effects.Primitive
import com.editpro.model.ClipFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GpuPipelineTest {

    @Test
    fun allEasingsStayBoundedAtEndpoints() {
        for (name in listOf("linear", "easeIn", "easeOut", "easeInOut", "spring")) {
            assertEquals("$name start", 0f, GpuMath.ease(0.0, name), 1e-4f)
            assertEquals("$name end", 1f, GpuMath.ease(1.0, name), 1e-4f)
        }
        assertTrue(GpuMath.ease(0.25, "easeIn") < 0.25f)
        assertTrue(GpuMath.ease(0.25, "easeOut") > 0.25f)
    }

    @Test
    fun lerpCameraInterpolatesYawAndProtectsDistance() {
        val start = CameraKey(distance = 3.0, yawDeg = 0.0, pitchDeg = 0.0)
        val end = CameraKey(distance = 2.0, yawDeg = 90.0, pitchDeg = 20.0)
        val mid = GpuMath.lerpCamera(start, end, 0.5f)
        assertEquals(2.5, mid.distance, 1e-6)
        assertEquals(45.0, mid.yawDeg, 1e-6)
        assertEquals(10.0, mid.pitchDeg, 1e-6)
    }

    @Test
    fun resolveGradeCombinesClipFiltersAndLookEffect() {
        val warmFilm = EffectDefinition(
            id = "warm-film",
            name = "Warm Film",
            kind = EffectKind.LOOK,
            grade = Grade(brightness = 110.0, contrast = 120.0, saturation = 90.0, temperature = 15.0, vignette = 20.0)
        )
        val uniforms = GpuMath.resolveGrade(ClipFilters(), warmFilm, opacityPct = 80.0)
        assertEquals(1.1f, uniforms.brightness, 1e-4f)
        assertEquals(1.2f, uniforms.contrast, 1e-4f)
        assertEquals(0.9f, uniforms.saturation, 1e-4f)
        assertEquals(0.15f, uniforms.temperature, 1e-4f)
        assertEquals(0.2f, uniforms.vignette, 1e-4f)
        assertEquals(0.8f, uniforms.opacity, 1e-4f)
    }

    @Test
    fun allFivePrimitivesProduceValidFiniteTriangles() {
        for (primitive in Primitive.entries) {
            val faces = PrimitiveGeometry.build(
                primitive = primitive,
                aspect = 16f / 9f,
                progress = 0.5f,
                params = mapOf("count" to 12.0, "spread" to 0.5, "curl" to 0.35)
            )
            assertTrue("$primitive should have at least one face", faces.isNotEmpty())
            for (face in faces) {
                assertTrue("${primitive}/${face.face} has vertices", face.vertexCount > 0)
                assertEquals("${primitive}/${face.face} divisible by 3", 0, face.vertexCount % 3)
                assertTrue("${primitive}/${face.face} finite", face.vertices.all { it.isFinite() })
            }
        }
    }

    @Test
    fun cubeHasFrontAndBackFacesForTransitionBindings() {
        val faces = PrimitiveGeometry.build(Primitive.CUBE, aspect = 1.77f, progress = 0.0f)
        val names = faces.map { it.face }.toSet()
        assertTrue(names.contains("front"))
        assertTrue(names.contains("back"))
        assertTrue(names.contains("side"))
    }

    @Test
    fun shardsAndPageAnimateOverProgress() {
        val page0 = PrimitiveGeometry.build(Primitive.PAGE, 1.5f, 0f, mapOf("curl" to 0.4))
            .first { it.face == "front" }.vertices
        val page1 = PrimitiveGeometry.build(Primitive.PAGE, 1.5f, 0.7f, mapOf("curl" to 0.4))
            .first { it.face == "front" }.vertices
        assertTrue("page vertices must move over progress", !page0.contentEquals(page1))

        val shards0 = PrimitiveGeometry.build(Primitive.SHARDS, 1.5f, 0f, mapOf("count" to 12.0, "spread" to 0.6))
            .first { it.face == "front" }.vertices
        val shards1 = PrimitiveGeometry.build(Primitive.SHARDS, 1.5f, 0.8f, mapOf("count" to 12.0, "spread" to 0.6))
            .first { it.face == "front" }.vertices
        assertTrue("shards vertices must scatter over progress", !shards0.contentEquals(shards1))
    }

    @Test
    fun matrixMultiplyWithIdentityIsNoOp() {
        val p = GpuMath.perspective(42f, 16f / 9f, 0.1f, 30f)
        val prod = GpuMath.multiply(p, GpuMath.identity())
        for (i in 0..15) {
            assertEquals(p[i], prod[i], 1e-6f)
        }
    }

    @Test
    fun alignVideoSizeAlignsOddAspectRatiosToMacroblocks() {
        val cases = listOf(
            // 480p, 720p, 1080p, 2K across 16:9, 9:16, 1:1, 4:3
            854 to 480, 480 to 854, 480 to 480, 854 to 640,
            1280 to 720, 720 to 1280, 720 to 720, 1280 to 960,
            1920 to 1080, 1080 to 1920, 1080 to 1080, 1920 to 1440,
            2560 to 1440, 1440 to 2560, 1440 to 1440, 2560 to 1920
        )
        for ((rawW, rawH) in cases) {
            val (w, h) = GpuMath.alignVideoSize(rawW, rawH)
            assertEquals("${rawW}x$rawH width aligned", 0, w % 16)
            assertEquals("${rawW}x$rawH height aligned", 0, h % 16)
            assertTrue("${rawW}x$rawH min width", w >= 64)
            assertTrue("${rawW}x$rawH min height", h >= 64)
            val rawAspect = rawW.toFloat() / rawH.toFloat()
            val outAspect = w.toFloat() / h.toFloat()
            assertTrue("${rawW}x$rawH aspect drift $rawAspect vs $outAspect", kotlin.math.abs(rawAspect - outAspect) < 0.04f)
        }
    }

    @Test
    fun alignVideoSizeRespectsCustomMaxAndAlignment() {
        val (w, h) = GpuMath.alignVideoSize(1440, 2560, widthAlign = 16, heightAlign = 16, maxW = 1920, maxH = 1920)
        assertTrue(w <= 1920 && h <= 1920)
        assertEquals(0, w % 16)
        assertEquals(0, h % 16)
        assertEquals(1088, w)
        assertEquals(1920, h)

        val (w1080, h1080) = GpuMath.alignVideoSize(1920, 1080, widthAlign = 2, heightAlign = 2)
        assertEquals(1920, w1080)
        assertEquals(1080, h1080)
    }

    @Test
    fun resolveGradeMapsGrainHueSharpenAndTimeSec() {
        val defaults = GpuMath.resolveGrade(ClipFilters())
        assertEquals(0f, defaults.grain, 1e-6f)
        assertEquals(0f, defaults.hue, 1e-6f)
        assertEquals(0f, defaults.sharpen, 1e-6f)
        assertEquals(0f, defaults.timeSec, 1e-6f)

        val graded = GpuMath.resolveGrade(
            ClipFilters(grain = 45.0, hue = 90.0, sharpen = 30.0),
            timeSec = 12.5
        )
        assertEquals(0.45f, graded.grain, 1e-5f)
        assertEquals((Math.PI / 2.0).toFloat(), graded.hue, 1e-5f)
        assertEquals(0.30f, graded.sharpen, 1e-5f)
        assertEquals(12.5f, graded.timeSec, 1e-5f)

        val clamped = GpuMath.resolveGrade(ClipFilters(grain = 250.0, hue = 360.0, sharpen = -10.0))
        assertEquals(1f, clamped.grain, 1e-6f)
        assertEquals(Math.PI.toFloat(), clamped.hue, 1e-5f)
        assertEquals(0f, clamped.sharpen, 1e-6f)
    }

    @Test
    fun blendAndResolveAdjustmentLayersRespectOpacityAndTrackOrder() {
        val base = GpuMath.resolveGrade(ClipFilters(brightness = 100.0, grain = 10.0), opacityPct = 100.0)
        val adjClip = com.editpro.model.TimelineClip(
            id = "adj-1",
            track = com.editpro.model.TimelineTrack.OVERLAY,
            opacity = 50.0,
            filters = ClipFilters(brightness = 140.0, grain = 40.0, vignette = 60.0)
        )
        val resolved = com.editpro.model.ResolvedClip(adjClip, start = 0.0, duration = 5.0)
        val activeAdj = GpuMath.resolveActiveAdjustment(
            activeLayers = listOf(resolved),
            adjustmentClipIds = setOf("adj-1"),
            tSec = 2.0,
            minTrackOrdinal = com.editpro.model.TimelineTrack.VIDEO.ordinal
        )
        assertTrue(activeAdj != null)
        val combined = GpuMath.applyAdjustmentIfPresent(base, activeAdj)
        assertEquals(1.2f, combined.brightness, 1e-4f)
        assertEquals(0.30f, combined.grain, 1e-4f)
        assertEquals(0.30f, combined.vignette, 1e-4f)
        assertEquals(1.0f, combined.opacity, 1e-4f)

        // Zero-opacity adjustment is a no-op
        val zeroAdj = GpuMath.resolveGrade(ClipFilters(contrast = 180.0, grain = 100.0), opacityPct = 0.0)
        assertEquals(base, GpuMath.blendAdjustment(base, zeroAdj))
    }

    @Test
    fun titleTemplatesCatalogHasTwelveUniqueTemplates() {
        val templates = com.editpro.graphics.TitleTemplates.all
        assertTrue("Expected >= 12 templates, got ${templates.size}", templates.size >= 12)
        val ids = templates.map { it.id }.toSet()
        assertEquals("Template IDs must be unique", templates.size, ids.size)
        for (required in listOf(
            "lower-third-clean", "lower-third-minimal", "lower-third-right",
            "chapter-card", "chapter-banner", "quote-callout",
            "date-stamp", "location-tag", "subtitle-caption",
            "big-stat", "source-credit", "breaking-badge"
        )) {
            assertTrue("Missing required template $required", required in ids)
        }
        assertTrue(com.editpro.graphics.TitleTemplates.categories().isNotEmpty())
        assertEquals("date-stamp", com.editpro.graphics.TitleTemplates.findById("date-stamp")?.id)
    }

    @Test
    fun typewriterSliceRevealsMonotonicallyAndHandlesEdges() {
        val sample = "OCT 1989 · BERLIN"
        assertEquals("", com.editpro.graphics.TitleTemplates.typewriterSlice(sample, -0.5))
        assertEquals("", com.editpro.graphics.TitleTemplates.typewriterSlice(sample, 0.0))
        assertEquals(sample, com.editpro.graphics.TitleTemplates.typewriterSlice(sample, 1.0))
        assertEquals(sample, com.editpro.graphics.TitleTemplates.typewriterSlice(sample, 1.5))

        var prevLen = 0
        for (step in 1..10) {
            val slice = com.editpro.graphics.TitleTemplates.typewriterSlice(sample, step / 10.0)
            assertTrue(slice.length >= prevLen)
            assertTrue(sample.startsWith(slice))
            prevLen = slice.length
        }
    }

    @Test
    fun captionFadeUpOffsetAndPopTransformSettleCleanly() {
        val (a0, y0) = com.editpro.graphics.TitleTemplates.captionFadeUpOffset(0.0, 4.0)
        assertEquals(0f, a0, 1e-4f)
        assertTrue("Expected positive downward start offset", y0 > 0f)

        val (aMid, yMid) = com.editpro.graphics.TitleTemplates.captionFadeUpOffset(0.5, 4.0)
        assertEquals(1f, aMid, 1e-4f)
        assertEquals(0f, yMid, 1e-4f)

        val (aEnd, yEnd) = com.editpro.graphics.TitleTemplates.captionFadeUpOffset(1.0, 4.0)
        assertEquals(0f, aEnd, 1e-4f)
        assertEquals(0f, yEnd, 1e-4f)

        val (pa0, ps0) = com.editpro.graphics.TitleTemplates.captionPopTransform(0.0, 3.0)
        val (paMid, psMid) = com.editpro.graphics.TitleTemplates.captionPopTransform(0.5, 3.0)
        assertEquals(0f, pa0, 1e-4f)
        assertTrue(ps0 < 1f)
        assertEquals(1f, paMid, 1e-4f)
        assertEquals(1f, psMid, 1e-4f)
    }

    @Test
    fun applyToClipPreservesTimingAndUserTextByDefault() {
        val template = com.editpro.graphics.TitleTemplates.findById("lower-third-clean")!!
        val blankClip = com.editpro.model.TimelineClip(
            id = "txt-1",
            track = com.editpro.model.TimelineTrack.TEXT,
            startAt = 3.5,
            trimIn = 0.0,
            trimOut = 6.0,
            text = ""
        )
        val appliedBlank = com.editpro.graphics.TitleTemplates.applyToClip(blankClip, template)
        assertEquals("txt-1", appliedBlank.id)
        assertEquals(3.5, appliedBlank.startAt, 1e-6)
        assertEquals(6.0, appliedBlank.trimOut, 1e-6)
        assertEquals(template.defaultText, appliedBlank.text)
        assertEquals(template.textAlign, appliedBlank.textAlign)
        assertEquals(template.verticalPosition, appliedBlank.verticalPosition)
        assertEquals(template.fontWeight, appliedBlank.fontWeight)
        assertEquals(template.fontSize, appliedBlank.fontSize)

        val userClip = blankClip.copy(text = "JANE DOE\nProducer")
        val appliedUser = com.editpro.graphics.TitleTemplates.applyToClip(userClip, template)
        assertEquals("JANE DOE\nProducer", appliedUser.text)
        assertEquals(template.textAlign, appliedUser.textAlign)
    }
}
