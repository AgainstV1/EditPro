package com.editpro

import com.editpro.gpu.GpuMath
import com.editpro.model.AssetKind
import com.editpro.model.ClipFilters
import com.editpro.model.Keyframe
import com.editpro.model.MediaAsset
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineMarker
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import com.editpro.model.VolumePoint
import com.editpro.ui.PremiereCommand
import com.editpro.ui.PremiereTool
import com.editpro.ui.PremiereWorkspace
import com.editpro.ui.formatShortcutHint
import com.editpro.ui.formatSmpte
import com.editpro.ui.mapPremiereShortcut
import com.editpro.viewmodel.PremiereEditOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PremiereEditingTest {

    @Test
    fun `maps core Premiere tool shortcuts`() {
        assertEquals(PremiereCommand.SelectTool(PremiereTool.SELECTION), mapPremiereShortcut("v"))
        assertEquals(PremiereCommand.SelectTool(PremiereTool.TRACK_SELECT), mapPremiereShortcut("a"))
        assertEquals(PremiereCommand.SelectTool(PremiereTool.RIPPLE), mapPremiereShortcut("b"))
        assertEquals(PremiereCommand.SelectTool(PremiereTool.ROLLING), mapPremiereShortcut("n"))
        assertEquals(PremiereCommand.SelectTool(PremiereTool.RATE_STRETCH), mapPremiereShortcut("r"))
        assertEquals(PremiereCommand.SelectTool(PremiereTool.RAZOR), mapPremiereShortcut("c"))
        assertEquals(PremiereCommand.SelectTool(PremiereTool.SLIP), mapPremiereShortcut("y"))
        assertEquals(PremiereCommand.SelectTool(PremiereTool.SLIDE), mapPremiereShortcut("u"))
        assertEquals(PremiereCommand.SelectTool(PremiereTool.PEN), mapPremiereShortcut("p"))
        assertEquals(PremiereCommand.SelectTool(PremiereTool.HAND), mapPremiereShortcut("h"))
        assertEquals(PremiereCommand.SelectTool(PremiereTool.ZOOM), mapPremiereShortcut("z"))
        assertEquals(PremiereCommand.SelectTool(PremiereTool.TYPE), mapPremiereShortcut("t"))
    }

    @Test
    fun `maps playback shuttle trim marks and workspaces`() {
        assertEquals(PremiereCommand.TogglePlay, mapPremiereShortcut("space"))
        assertEquals(PremiereCommand.ShuttleReverse, mapPremiereShortcut("j"))
        assertEquals(PremiereCommand.ShuttleStop, mapPremiereShortcut("k"))
        assertEquals(PremiereCommand.ShuttleForward, mapPremiereShortcut("l"))
        assertEquals(PremiereCommand.StepFrames(-5), mapPremiereShortcut("left", shift = true))
        assertEquals(PremiereCommand.StepFrames(5), mapPremiereShortcut("right", shift = true))
        assertEquals(PremiereCommand.AddEdit, mapPremiereShortcut("k", ctrl = true))
        assertEquals(PremiereCommand.AddEdit, mapPremiereShortcut("s"))
        assertEquals(PremiereCommand.ToggleSnap, mapPremiereShortcut("s", alt = true))
        assertEquals(PremiereCommand.SaveProject, mapPremiereShortcut("s", ctrl = true))
        assertEquals(PremiereCommand.AddEditAllTracks, mapPremiereShortcut("k", ctrl = true, shift = true))
        assertEquals(PremiereCommand.TrimHeadToPlayhead, mapPremiereShortcut("q"))
        assertEquals(PremiereCommand.TrimTailToPlayhead, mapPremiereShortcut("w"))
        assertEquals(PremiereCommand.RippleDelete, mapPremiereShortcut("delete", shift = true))
        assertEquals(PremiereCommand.DeleteSelected, mapPremiereShortcut("delete"))
        assertEquals(PremiereCommand.ClearInOut, mapPremiereShortcut("x", ctrl = true, shift = true))
        assertEquals(PremiereCommand.SelectWorkspace(PremiereWorkspace.COLOR), mapPremiereShortcut("2", alt = true))
        assertEquals(PremiereCommand.SelectWorkspace(PremiereWorkspace.EXPORT), mapPremiereShortcut("m", ctrl = true))
        assertEquals(PremiereCommand.ZoomFit, mapPremiereShortcut("\\"))
    }

    @Test
    fun `maps all timeline zoom in out and fit shortcuts`() {
        // Zoom Out
        assertEquals(PremiereCommand.ZoomOut, mapPremiereShortcut("-"))
        assertEquals(PremiereCommand.ZoomOut, mapPremiereShortcut("_"))
        assertEquals(PremiereCommand.ZoomOut, mapPremiereShortcut("-", shift = true))
        assertEquals(PremiereCommand.ZoomOut, mapPremiereShortcut("NumPadSubtract"))
        assertEquals(PremiereCommand.ZoomOut, mapPremiereShortcut("numpad subtract"))
        assertEquals(PremiereCommand.ZoomOut, mapPremiereShortcut("minus"))
        assertEquals(PremiereCommand.ZoomOut, mapPremiereShortcut("-", ctrl = true))
        assertEquals(PremiereCommand.ZoomOut, mapPremiereShortcut("_", ctrl = true))
        assertEquals(PremiereCommand.ZoomOut, mapPremiereShortcut("NumPadSubtract", ctrl = true))

        // Zoom In
        assertEquals(PremiereCommand.ZoomIn, mapPremiereShortcut("="))
        assertEquals(PremiereCommand.ZoomIn, mapPremiereShortcut("+"))
        assertEquals(PremiereCommand.ZoomIn, mapPremiereShortcut("=", shift = true))
        assertEquals(PremiereCommand.ZoomIn, mapPremiereShortcut("NumPadAdd"))
        assertEquals(PremiereCommand.ZoomIn, mapPremiereShortcut("numpad add"))
        assertEquals(PremiereCommand.ZoomIn, mapPremiereShortcut("NumPadEquals"))
        assertEquals(PremiereCommand.ZoomIn, mapPremiereShortcut("numpad equals"))
        assertEquals(PremiereCommand.ZoomIn, mapPremiereShortcut("equals"))
        assertEquals(PremiereCommand.ZoomIn, mapPremiereShortcut("plus"))
        assertEquals(PremiereCommand.ZoomIn, mapPremiereShortcut("=", ctrl = true))
        assertEquals(PremiereCommand.ZoomIn, mapPremiereShortcut("+", ctrl = true))
        assertEquals(PremiereCommand.ZoomIn, mapPremiereShortcut("NumPadAdd", ctrl = true))

        // Zoom Fit
        assertEquals(PremiereCommand.ZoomFit, mapPremiereShortcut("\\"))
        assertEquals(PremiereCommand.ZoomFit, mapPremiereShortcut("backslash"))
        assertEquals(PremiereCommand.ZoomFit, mapPremiereShortcut("\\", ctrl = true))
        assertEquals(PremiereCommand.ZoomFit, mapPremiereShortcut("z", shift = true))
    }

    @Test
    fun `preserves Redo and ZOOM tool precedence over ZoomFit and blocks zoom while typing`() {
        assertEquals(PremiereCommand.Redo, mapPremiereShortcut("z", ctrl = true, shift = true))
        assertEquals(PremiereCommand.Undo, mapPremiereShortcut("z", ctrl = true))
        assertEquals(PremiereCommand.SelectTool(PremiereTool.ZOOM), mapPremiereShortcut("z"))
        assertNull(mapPremiereShortcut("-", textFieldFocused = true))
        assertNull(mapPremiereShortcut("-", ctrl = true, textFieldFocused = true))
        assertNull(mapPremiereShortcut("=", ctrl = true, textFieldFocused = true))
        assertNull(mapPremiereShortcut("z", shift = true, textFieldFocused = true))
    }

    @Test
    fun `blocks single key shortcuts when text field is focused`() {
        assertNull(mapPremiereShortcut("c", textFieldFocused = true))
        assertNull(mapPremiereShortcut("space", textFieldFocused = true))
        assertNull(mapPremiereShortcut("delete", textFieldFocused = true))
        assertEquals(PremiereCommand.SaveProject, mapPremiereShortcut("s", ctrl = true, textFieldFocused = true))
    }

    @Test
    fun `formatShortcutHint uses normal keyboard labels by default`() {
        assertEquals("Ctrl+K", formatShortcutHint("Ctrl+K"))
        assertEquals("Ctrl + Shift + Z", formatShortcutHint("Ctrl + Shift + Z"))
        assertEquals("Alt+1..4", formatShortcutHint("Alt+1..4"))
        assertEquals("Shift+Delete", formatShortcutHint("Shift+Delete"))
        assertEquals("Del", formatShortcutHint("Del"))
        assertEquals("⌘K", formatShortcutHint("Ctrl+K", macStyle = true))
        assertEquals("⌘⇧Z", formatShortcutHint("Ctrl + Shift + Z", macStyle = true))
        assertEquals("⌥1..4", formatShortcutHint("Alt+1..4", macStyle = true))
        assertEquals("⇧⌫", formatShortcutHint("Shift+Delete", macStyle = true))
        assertEquals("⌫", formatShortcutHint("Del", macStyle = true))
    }

    @Test
    fun `formats SMPTE timecode accurately`() {
        assertEquals("00:00:00:00", formatSmpte(0.0, 30))
        assertEquals("00:00:01:15", formatSmpte(1.5, 30))
        assertEquals("00:01:02:12", formatSmpte(62.5, 24))
    }

    @Test
    fun `slip keeps clip duration fixed and clamps to asset bounds`() {
        val asset = MediaAsset(id = "a1", name = "clip.mp4", kind = AssetKind.VIDEO, durationSec = 20.0)
        val clip = TimelineClip(id = "c1", assetId = "a1", track = TimelineTrack.VIDEO, startAt = 2.0, trimIn = 5.0, trimOut = 10.0)
        val slipped = PremiereEditOps.slipClip(clip, 3.0, mapOf("a1" to asset))
        assertEquals(2.0, slipped.startAt, 1e-6)
        assertEquals(8.0, slipped.trimIn, 1e-6)
        assertEquals(13.0, slipped.trimOut, 1e-6)

        val clamped = PremiereEditOps.slipClip(clip, 99.0, mapOf("a1" to asset))
        assertEquals(15.0, clamped.trimIn, 1e-6)
        assertEquals(20.0, clamped.trimOut, 1e-6)
    }

    @Test
    fun `rate stretch adjusts speed to hit target end`() {
        val clip = TimelineClip(id = "c1", track = TimelineTrack.VIDEO, startAt = 0.0, trimIn = 0.0, trimOut = 6.0, speed = 1.0)
        val stretched = PremiereEditOps.rateStretch(clip, 3.0, emptyMap())
        assertEquals(2.0, stretched.speed, 1e-6)
        val slowed = PremiereEditOps.rateStretch(clip, 12.0, emptyMap())
        assertEquals(0.5, slowed.speed, 1e-6)
    }

    @Test
    fun `ripple trim tail shifts downstream clips cleanly`() {
        val c1 = TimelineClip(id = "c1", track = TimelineTrack.VIDEO, startAt = 0.0, trimIn = 0.0, trimOut = 5.0)
        val c2 = TimelineClip(id = "c2", track = TimelineTrack.VIDEO, startAt = 5.0, trimIn = 0.0, trimOut = 4.0)
        val updated = PremiereEditOps.rippleTrimTail(listOf(c1, c2), "c1", 3.0, emptyMap())
        assertEquals(3.0, updated[0].trimOut, 1e-6)
        assertEquals(3.0, updated[1].startAt, 1e-6)
    }

    @Test
    fun `rolling edit moves shared cut between adjacent clips`() {
        val left = TimelineClip(id = "l", track = TimelineTrack.VIDEO, startAt = 0.0, trimIn = 0.0, trimOut = 5.0)
        val right = TimelineClip(id = "r", track = TimelineTrack.VIDEO, startAt = 5.0, trimIn = 0.0, trimOut = 5.0)
        val rolled = PremiereEditOps.rollingEdit(listOf(left, right), "l", "r", 7.0, emptyMap())
        assertEquals(7.0, rolled[0].trimOut, 1e-6)
        assertEquals(7.0, rolled[1].startAt, 1e-6)
        assertEquals(2.0, rolled[1].trimIn, 1e-6)
    }

    @Test
    fun `razor split divides clip cleanly`() {
        val clip = TimelineClip(id = "c1", track = TimelineTrack.VIDEO, startAt = 2.0, trimIn = 1.0, trimOut = 7.0, speed = 1.0)
        val pair = PremiereEditOps.splitClip(clip, 4.0, emptyMap())
        assertNotNull(pair)
        assertEquals(3.0, pair!!.first.trimOut, 1e-6)
        assertEquals(4.0, pair.second.startAt, 1e-6)
        assertEquals(3.0, pair.second.trimIn, 1e-6)
        assertNull(PremiereEditOps.splitClip(clip, 0.5, emptyMap()))
    }

    @Test
    fun `razor split gives each half its own keyframes, shifted`() {
        val clip = TimelineClip(
            id = "c1", track = TimelineTrack.VIDEO, startAt = 2.0, trimIn = 1.0, trimOut = 7.0, speed = 1.0,
            keyframes = listOf(Keyframe(time = 1.0, scale = 110.0), Keyframe(time = 4.0, scale = 130.0)),
            volumeKeyframes = listOf(VolumePoint(time = 0.5, value = 80.0), VolumePoint(time = 3.5, value = 40.0))
        )
        val pair = PremiereEditOps.splitClip(clip, 4.0, emptyMap())!!
        // The cut is 2.0 s into the clip.
        assertEquals(listOf(1.0), pair.first.keyframes.map { it.time })
        assertEquals(listOf(2.0), pair.second.keyframes.map { it.time })
        assertEquals(130.0, pair.second.keyframes.single().scale, 1e-6)
        assertEquals(listOf(0.5), pair.first.volumeKeyframes.map { it.time })
        assertEquals(listOf(1.5), pair.second.volumeKeyframes.map { it.time })
    }

    @Test
    fun `applyAutoKeyframe updates base when empty inserts interpolated and updates within tolerance`() {
        val base = TimelineClip(id = "c1", startAt = 2.0, trimIn = 0.0, trimOut = 6.0, scale = 100.0)
        // 1. Empty keyframes -> mutates base clip directly
        val baseUpdated = PremiereEditOps.applyAutoKeyframe(
            clip = base,
            playheadSec = 4.0,
            assetsById = emptyMap(),
            mutateClip = { it.copy(scale = 140.0) },
            mutateKeyframe = { it.copy(scale = 140.0) }
        )
        assertTrue(baseUpdated.keyframes.isEmpty())
        assertEquals(140.0, baseUpdated.scale, 1e-6)

        // 2. Active keyframes -> inserts interpolated keyframe at playhead (localT = 2.0)
        val animated = base.copy(
            ease = "linear",
            keyframes = listOf(
                Keyframe(time = 0.0, scale = 100.0, opacity = 100.0),
                Keyframe(time = 4.0, scale = 200.0, opacity = 20.0)
            )
        )
        val inserted = PremiereEditOps.applyAutoKeyframe(
            clip = animated,
            playheadSec = 4.0, // localT = 2.0 (midpoint -> interpolated opacity = 60.0)
            assetsById = emptyMap(),
            mutateClip = { it.copy(scale = 175.0) },
            mutateKeyframe = { it.copy(scale = 175.0) }
        )
        assertEquals(3, inserted.keyframes.size)
        assertEquals(2.0, inserted.keyframes[1].time, 1e-6)
        assertEquals(175.0, inserted.keyframes[1].scale, 1e-6)
        assertEquals(60.0, inserted.keyframes[1].opacity, 1e-3)

        // 3. Within 0.08s tolerance -> updates existing keyframe in place
        val updatedInPlace = PremiereEditOps.applyAutoKeyframe(
            clip = inserted,
            playheadSec = 4.05, // localT = 2.05 (within 0.08s of 2.0)
            assetsById = emptyMap(),
            mutateClip = { it.copy(scale = 190.0) },
            mutateKeyframe = { it.copy(scale = 190.0) }
        )
        assertEquals(3, updatedInPlace.keyframes.size)
        assertEquals(190.0, updatedInPlace.keyframes[1].scale, 1e-6)
    }

    @Test
    fun `retimeKeyframe clamps sorts and tracks new post-sort index across neighbor swap`() {
        val clip = TimelineClip(
            id = "c1",
            startAt = 0.0,
            trimIn = 0.0,
            trimOut = 5.0,
            keyframes = listOf(
                Keyframe(time = 1.0, scale = 110.0),
                Keyframe(time = 3.0, scale = 180.0)
            )
        )
        // Drag index 0 (110%) past index 1 (3.0s) to 4.5s
        val (swapped, newIdx) = PremiereEditOps.retimeKeyframe(clip, 0, 4.5, emptyMap())
        assertEquals(1, newIdx)
        assertEquals(3.0, swapped.keyframes[0].time, 1e-6)
        assertEquals(180.0, swapped.keyframes[0].scale, 1e-6)
        assertEquals(4.5, swapped.keyframes[1].time, 1e-6)
        assertEquals(110.0, swapped.keyframes[1].scale, 1e-6)

        // Clamp above duration and below zero
        val (clampedHigh, highIdx) = PremiereEditOps.retimeKeyframe(swapped, newIdx, 99.0, emptyMap())
        assertEquals(1, highIdx)
        assertEquals(5.0, clampedHigh.keyframes[highIdx].time, 1e-6)
        val (clampedLow, lowIdx) = PremiereEditOps.retimeKeyframe(clampedHigh, highIdx, -4.0, emptyMap())
        assertEquals(0, lowIdx)
        assertEquals(0.0, clampedLow.keyframes[lowIdx].time, 1e-6)
    }

    @Test
    fun `activeVisualLayers orders V1 to V2 to OVERLAY and excludes hidden tracks`() {
        val v1 = TimelineClip(id = "v1", track = TimelineTrack.VIDEO, startAt = 0.0, trimIn = 0.0, trimOut = 5.0)
        val v2 = TimelineClip(id = "v2", track = TimelineTrack.VIDEO2, startAt = 1.0, trimIn = 0.0, trimOut = 4.0)
        val v3 = TimelineClip(id = "v3", track = TimelineTrack.OVERLAY, startAt = 2.0, trimIn = 0.0, trimOut = 3.0)
        val txt = TimelineClip(id = "t1", track = TimelineTrack.TEXT, startAt = 0.0, trimIn = 0.0, trimOut = 5.0)
        val aud = TimelineClip(id = "a1", track = TimelineTrack.AUDIO, startAt = 0.0, trimIn = 0.0, trimOut = 5.0)
        val resolved = TimelineEngine.starts(listOf(v3, v1, aud, v2, txt), emptyMap())

        val allVisible = TimelineEngine.activeVisualLayers(resolved, 2.5, emptyMap())
        assertEquals(listOf("v1", "v2", "v3"), allVisible.map { it.clip.id })

        val hiddenV2 = mapOf(TimelineTrack.VIDEO2 to TrackState(hidden = true))
        val filtered = TimelineEngine.activeVisualLayers(resolved, 2.5, hiddenV2)
        assertEquals(listOf("v1", "v3"), filtered.map { it.clip.id })
    }

    @Test
    fun `bin category filtering counts and drop routing work accurately`() {
        val v = MediaAsset(id = "v1", name = "Sunset.mp4", kind = AssetKind.VIDEO)
        val i = MediaAsset(id = "i1", name = "Logo.png", kind = AssetKind.IMAGE)
        val a = MediaAsset(id = "a1", name = "Beat.wav", kind = AssetKind.AUDIO)
        val m = MediaAsset(id = "m1", name = "Slate Matte", kind = AssetKind.COLOR)
        val assets = listOf(v, i, a, m)

        val counts = PremiereEditOps.binCategoryCounts(assets)
        assertEquals(4, counts[PremiereEditOps.BinCategory.ALL])
        assertEquals(1, counts[PremiereEditOps.BinCategory.VIDEO])
        assertEquals(1, counts[PremiereEditOps.BinCategory.IMAGES])
        assertEquals(1, counts[PremiereEditOps.BinCategory.AUDIO])
        assertEquals(1, counts[PremiereEditOps.BinCategory.MATTES])

        assertEquals(listOf(i), PremiereEditOps.filterBinAssets(assets, PremiereEditOps.BinCategory.IMAGES, ""))
        assertEquals(listOf(a), PremiereEditOps.filterBinAssets(assets, PremiereEditOps.BinCategory.ALL, "beat"))
        assertTrue(PremiereEditOps.filterBinAssets(assets, PremiereEditOps.BinCategory.VIDEO, "logo").isEmpty())

        // Drop routing
        assertEquals(
            TimelineTrack.AUDIO2,
            PremiereEditOps.resolveDropTrack(a, TimelineTrack.VIDEO, TimelineTrack.VIDEO2, TimelineTrack.AUDIO2)
        )
        assertEquals(
            TimelineTrack.VIDEO2,
            PremiereEditOps.resolveDropTrack(v, TimelineTrack.AUDIO, TimelineTrack.VIDEO2, TimelineTrack.AUDIO)
        )
        assertEquals(
            TimelineTrack.VIDEO2,
            PremiereEditOps.resolveDropTrack(v, TimelineTrack.TEXT, TimelineTrack.VIDEO2, TimelineTrack.AUDIO)
        )
        assertEquals(
            TimelineTrack.OVERLAY,
            PremiereEditOps.resolveDropTrack(i, TimelineTrack.OVERLAY, TimelineTrack.VIDEO, TimelineTrack.AUDIO)
        )
    }

    @Test
    fun `findThroughEditPairs validates adjacency continuity assetId and speed`() {
        val left = ResolvedClip(
            TimelineClip(id = "l", assetId = "a1", track = TimelineTrack.VIDEO, startAt = 0.0, trimIn = 0.0, trimOut = 3.0, speed = 1.0),
            start = 0.0,
            duration = 3.0
        )
        val validRight = ResolvedClip(
            TimelineClip(id = "r", assetId = "a1", track = TimelineTrack.VIDEO, startAt = 3.0, trimIn = 3.0, trimOut = 6.0, speed = 1.0),
            start = 3.0,
            duration = 3.0
        )
        assertEquals(1, PremiereEditOps.findThroughEditPairs(listOf(left, validRight)).size)

        // Gap rejected
        val gapped = validRight.copy(start = 3.5)
        assertTrue(PremiereEditOps.findThroughEditPairs(listOf(left, gapped)).isEmpty())

        // Asset mismatch rejected
        val otherAsset = validRight.copy(clip = validRight.clip.copy(assetId = "a2"))
        assertTrue(PremiereEditOps.findThroughEditPairs(listOf(left, otherAsset)).isEmpty())

        // Trim discontinuity rejected
        val jumpedTrim = validRight.copy(clip = validRight.clip.copy(trimIn = 4.0))
        assertTrue(PremiereEditOps.findThroughEditPairs(listOf(left, jumpedTrim)).isEmpty())

        // Speed mismatch rejected
        val diffSpeed = validRight.copy(clip = validRight.clip.copy(speed = 1.5))
        assertTrue(PremiereEditOps.findThroughEditPairs(listOf(left, diffSpeed)).isEmpty())
    }

    @Test
    fun `fxBadgeState classifies untouched motion-only and all color FX channels`() {
        val untouched = TimelineClip(id = "c0")
        assertEquals(PremiereEditOps.FxBadgeState.NONE, PremiereEditOps.fxBadgeState(untouched))
        assertFalse(PremiereEditOps.hasFxApplied(untouched))

        val motionOnly = TimelineClip(id = "c1", scale = 125.0)
        assertEquals(PremiereEditOps.FxBadgeState.MOTION_ONLY, PremiereEditOps.fxBadgeState(motionOnly))
        assertTrue(PremiereEditOps.hasFxApplied(motionOnly))

        val speedOnly = TimelineClip(id = "c2", speed = 2.0)
        assertEquals(PremiereEditOps.FxBadgeState.MOTION_ONLY, PremiereEditOps.fxBadgeState(speedOnly))

        assertEquals(PremiereEditOps.FxBadgeState.COLOR_OR_FX, PremiereEditOps.fxBadgeState(TimelineClip(filters = ClipFilters(liftG = 5.0))))
        assertEquals(PremiereEditOps.FxBadgeState.COLOR_OR_FX, PremiereEditOps.fxBadgeState(TimelineClip(filters = ClipFilters(gainB = -8.0))))
        assertEquals(PremiereEditOps.FxBadgeState.COLOR_OR_FX, PremiereEditOps.fxBadgeState(TimelineClip(filters = ClipFilters(blur = 10.0))))
        assertEquals(PremiereEditOps.FxBadgeState.COLOR_OR_FX, PremiereEditOps.fxBadgeState(TimelineClip(filters = ClipFilters(sharpen = 12.0))))
        assertEquals(PremiereEditOps.FxBadgeState.COLOR_OR_FX, PremiereEditOps.fxBadgeState(TimelineClip(filters = ClipFilters(hue = 15.0))))
        assertEquals(PremiereEditOps.FxBadgeState.COLOR_OR_FX, PremiereEditOps.fxBadgeState(TimelineClip(filters = ClipFilters(grain = 20.0))))
        assertEquals(PremiereEditOps.FxBadgeState.COLOR_OR_FX, PremiereEditOps.fxBadgeState(TimelineClip(keyframes = listOf(Keyframe(time = 0.0)))))
    }

    @Test
    fun `resolveGrade includes clamped Lift Gamma Gain wheel uniforms`() {
        val filters = ClipFilters(liftR = 25.0, gammaG = -20.0, gainB = 120.0)
        val u = GpuMath.resolveGrade(filters)
        assertEquals(0.25f, u.liftR, 1e-4f)
        assertEquals(-0.20f, u.gammaG, 1e-4f)
        assertEquals(0.60f, u.gainB, 1e-4f)
        assertTrue(u.gainB <= 0.6f)
    }

    @Test
    fun `shift question mark opens shortcuts dialog`() {
        assertEquals(PremiereCommand.ToggleShortcutsOverlay, mapPremiereShortcut("?", shift = true))
        assertEquals(PremiereCommand.ToggleShortcutsOverlay, mapPremiereShortcut("/", shift = true))
    }

    @Test
    fun `retimeKeyframe ignores NaN and infinity safely`() {
        val clip = TimelineClip(
            id = "c1",
            startAt = 0.0,
            trimIn = 0.0,
            trimOut = 5.0,
            keyframes = listOf(Keyframe(time = 1.0, scale = 120.0), Keyframe(time = 3.0, scale = 180.0))
        )
        val (nanClip, nanIdx) = PremiereEditOps.retimeKeyframe(clip, 0, Double.NaN, emptyMap())
        assertEquals(0, nanIdx)
        assertEquals(1.0, nanClip.keyframes[0].time, 1e-6)
        val (infClip, infIdx) = PremiereEditOps.retimeKeyframe(clip, 0, Double.POSITIVE_INFINITY, emptyMap())
        assertEquals(0, infIdx)
        assertEquals(1.0, infClip.keyframes[0].time, 1e-6)
    }

    @Test
    fun `nearestKeyframeIndex picks closest keyframe and handles float boundary`() {
        val kfs = listOf(Keyframe(time = 1.00, scale = 100.0), Keyframe(time = 1.06, scale = 150.0))
        // At 1.05s, index 1 (1.06s, dist 0.01) is closer than index 0 (1.00s, dist 0.05)
        assertEquals(1, PremiereEditOps.nearestKeyframeIndex(kfs, 1.05))
        // At 1.08s, 1.08 - 1.00 = 0.08000000000000007 in IEEE-754 still matches within epsilon
        assertEquals(0, PremiereEditOps.nearestKeyframeIndex(listOf(Keyframe(time = 1.0)), 1.08))
    }

    @Test
    fun `filterBinAssets trims surrounding whitespace from query`() {
        val assets = listOf(
            MediaAsset(id = "v1", name = "intro_logo.mp4", kind = AssetKind.VIDEO, durationSec = 4.0),
            MediaAsset(id = "i1", name = "sunset.png", kind = AssetKind.IMAGE, durationSec = 5.0)
        )
        val matches = PremiereEditOps.filterBinAssets(assets, PremiereEditOps.BinCategory.ALL, "  logo  ")
        assertEquals(1, matches.size)
        assertEquals("v1", matches[0].id)
    }

    @Test
    fun `KeyframePreset parses a valid preset and rejects bad ones`() {
        val ok = com.editpro.presets.KeyframePresetLibrary.parse(
            """{"format":"editpro-preset","version":1,"id":"slow-zoom-in","label":"Slow Zoom In","anchor":"full","keys":[{"at":0.0,"scale":100},{"at":1.0,"scale":118}]}"""
        )
        assertTrue(ok is com.editpro.presets.KeyframePresetLibrary.Result.Ok)
        val p = (ok as com.editpro.presets.KeyframePresetLibrary.Result.Ok).preset
        assertEquals("slow-zoom-in", p.id)
        assertEquals(com.editpro.presets.PresetAnchor.FULL, p.anchor)
        assertEquals(2, p.keys.size)
        assertEquals(118.0, p.keys[1].scale!!, 1e-9)

        val bad = com.editpro.presets.KeyframePresetLibrary.parse(
            """{"format":"nope","version":4,"id":"Bad","label":"","keys":[]}"""
        )
        assertTrue(bad is com.editpro.presets.KeyframePresetLibrary.Result.Failed)
        assertTrue((bad as com.editpro.presets.KeyframePresetLibrary.Result.Failed).errors.size >= 4)
    }

    @Test
    fun `SimpleTransition parses JSON presets and rejects malformed ones`() {
        val ok = com.editpro.gpu.SimpleTransitionLibrary.parse(
            """{"format":"editpro-transition","version":1,"id":"fade-black","label":"Fade to Black","durationSec":0.6,"kind":"dip","params":{"r":0,"g":0,"b":0}}"""
        )
        assertTrue(ok is com.editpro.gpu.SimpleTransitionLibrary.Result.Ok)
        val t = (ok as com.editpro.gpu.SimpleTransitionLibrary.Result.Ok).transition
        assertEquals("fade-black", t.id)
        assertEquals(com.editpro.gpu.TransitionKind.DIP, t.kind)
        assertEquals(0.0, t.num("r", 1.0), 1e-9)
        assertTrue(t.fadesEdges)

        val bad = com.editpro.gpu.SimpleTransitionLibrary.parse(
            """{"format":"nope","version":9,"id":"Bad Id","label":"","kind":"melt"}"""
        )
        assertTrue(bad is com.editpro.gpu.SimpleTransitionLibrary.Result.Failed)
        assertTrue((bad as com.editpro.gpu.SimpleTransitionLibrary.Result.Failed).errors.size >= 4)
    }

    @Test
    fun `Voiceovers and SFX bins stay strictly separated from general Audio bin`() {
        val music = MediaAsset(id = "a1", name = "score.wav", kind = AssetKind.AUDIO, bin = "Root")
        val vo = MediaAsset(id = "vo1", name = "narration.m4a", kind = AssetKind.AUDIO, bin = "Voiceovers")
        val sfx = MediaAsset(id = "sfx1", name = "whoosh.wav", kind = AssetKind.AUDIO, bin = "SFX")
        val vid = MediaAsset(id = "v1", name = "shot.mp4", kind = AssetKind.VIDEO, bin = "Root")
        val assets = listOf(music, vo, sfx, vid)

        val counts = PremiereEditOps.binCategoryCounts(assets)
        assertEquals(4, counts[PremiereEditOps.BinCategory.ALL])
        assertEquals(1, counts[PremiereEditOps.BinCategory.AUDIO])
        assertEquals(1, counts[PremiereEditOps.BinCategory.VOICEOVERS])
        assertEquals(1, counts[PremiereEditOps.BinCategory.SFX])
        assertEquals(1, counts[PremiereEditOps.BinCategory.VIDEO])

        assertEquals(listOf(music), PremiereEditOps.filterBinAssets(assets, PremiereEditOps.BinCategory.AUDIO, ""))
        assertEquals(listOf(vo), PremiereEditOps.filterBinAssets(assets, PremiereEditOps.BinCategory.VOICEOVERS, ""))
        assertEquals(listOf(sfx), PremiereEditOps.filterBinAssets(assets, PremiereEditOps.BinCategory.SFX, ""))
    }

    @Test
    fun `maps dedicated keyframe add remove and navigation shortcuts`() {
        assertEquals(PremiereCommand.ToggleKeyframe, mapPremiereShortcut("k", alt = true))
        assertEquals(PremiereCommand.ToggleKeyframe, mapPremiereShortcut("k", shift = true))
        assertEquals(PremiereCommand.ToggleKeyframe, mapPremiereShortcut("f9"))
        assertEquals(PremiereCommand.PrevKeyframe, mapPremiereShortcut("["))
        assertEquals(PremiereCommand.NextKeyframe, mapPremiereShortcut("]"))
        assertNull(mapPremiereShortcut("[", textFieldFocused = true))
        assertNull(mapPremiereShortcut("]", textFieldFocused = true))
        assertNull(mapPremiereShortcut("f9", textFieldFocused = true))
    }

    @Test
    fun `maps marker navigation and speed duration shortcuts`() {
        assertEquals(PremiereCommand.NextMarker, mapPremiereShortcut("m", shift = true))
        assertEquals(PremiereCommand.PrevMarker, mapPremiereShortcut("m", ctrl = true, shift = true))
        assertEquals(PremiereCommand.SpeedDuration, mapPremiereShortcut("r", ctrl = true))
        assertNull(mapPremiereShortcut("m", shift = true, textFieldFocused = true))
        assertNull(mapPremiereShortcut("r", ctrl = true, textFieldFocused = true))
    }

    @Test
    fun `DOCUMENTARY_EASINGS defines all 14 valid presets and applies cleanly to clips`() {
        val easings = PremiereEditOps.DOCUMENTARY_EASINGS
        assertEquals(14, easings.size)
        assertEquals(14, easings.map { it.id }.toSet().size)
        assertEquals(
            listOf(
                "Linear", "Ease", "Ease In", "Ease Out", "Ease In-Out", "Hold",
                "Cubic Out", "Cubic I/O", "Quart Out", "Expo Out", "Expo I/O",
                "Circ Out", "Back Out", "Elastic I/O"
            ),
            easings.map { it.label }
        )

        val base = TimelineClip(
            id = "c1",
            keyframes = listOf(
                Keyframe(time = 0.0, scale = 100.0),
                Keyframe(time = 1.0, scale = 200.0)
            )
        )
        for (preset in easings) {
            val updated = PremiereEditOps.applyEasingToClip(base, preset)
            assertEquals(preset.ease, updated.ease)
            assertEquals(preset.label, updated.curveName)
            if (preset.bezier != null) {
                assertEquals(4, updated.bezier.size)
                assertTrue(updated.bezier[0] in 0.0..1.0)
                assertTrue(updated.bezier[1] in -0.8..1.8)
                assertTrue(updated.bezier[2] in 0.0..1.0)
                assertTrue(updated.bezier[3] in -0.8..1.8)
            } else {
                assertTrue(updated.bezier.isEmpty())
            }
        }

        // Hold steps cleanly without interpolating
        val holdPreset = easings.first { it.id == "hold" }
        val heldClip = PremiereEditOps.applyEasingToClip(base, holdPreset)
        assertEquals(100.0, TimelineEngine.animatedProps(heldClip, 0.75).scale, 1e-6)

        // Back Out overshoots past 200% near the end
        val backOutPreset = easings.first { it.id == "back-out" }
        val backOutClip = PremiereEditOps.applyEasingToClip(base, backOutPreset)
        assertTrue(TimelineEngine.animatedProps(backOutClip, 0.5).scale > 200.0)
    }

    @Test
    fun `applyBezierHandles clamps x to unit range allows y overshoot and handles non-finite inputs`() {
        val base = TimelineClip(id = "c1", ease = "linear", curveName = "Linear")
        val overshoot = PremiereEditOps.applyBezierHandles(base, -0.5, -0.6, 1.4, 1.6)
        assertEquals("ease", overshoot.ease)
        assertEquals("Custom Bezier", overshoot.curveName)
        assertEquals(listOf(0.0, -0.6, 1.0, 1.6), overshoot.bezier)

        val clampedY = PremiereEditOps.applyBezierHandles(base, 0.25, -5.0, 0.75, 5.0)
        assertEquals(listOf(0.25, -0.8, 0.75, 1.8), clampedY.bezier)

        val matched = PremiereEditOps.applyBezierHandles(base, 0.34, 1.56, 0.64, 1.0)
        assertEquals("Back Out", matched.curveName)

        val safe = PremiereEditOps.applyBezierHandles(base, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN)
        assertEquals(listOf(0.42, 0.0, 0.58, 1.0), safe.bezier)
    }

    @Test
    fun `copyKeyframes normalizes unsorted keyframes and pasteKeyframesAt shifts replaces and clamps`() {
        val source = TimelineClip(
            id = "src",
            trimIn = 0.0,
            trimOut = 6.0,
            keyframes = listOf(
                Keyframe(time = 3.5, scale = 150.0),
                Keyframe(time = 1.5, scale = 100.0),
                Keyframe(time = 2.0, scale = 125.0)
            )
        )
        val copied = PremiereEditOps.copyKeyframes(source)
        assertEquals(listOf(0.0, 0.5, 2.0), copied.map { it.time })
        assertEquals(listOf(100.0, 125.0, 150.0), copied.map { it.scale })
        assertTrue(PremiereEditOps.copyKeyframes(TimelineClip(id = "empty")).isEmpty())

        // Paste into target with existing keyframes; overlapping keyframe at 1.0s is replaced
        val target = TimelineClip(
            id = "dst",
            trimIn = 0.0,
            trimOut = 4.0,
            keyframes = listOf(
                Keyframe(time = 0.2, scale = 90.0),
                Keyframe(time = 1.0, scale = 111.0),
                Keyframe(time = 3.8, scale = 180.0)
            )
        )
        val pasted = PremiereEditOps.pasteKeyframesAt(target, copied, 1.0, emptyMap())
        assertEquals(listOf(0.2, 1.0, 1.5, 3.0, 3.8), pasted.keyframes.map { it.time })
        assertEquals(100.0, pasted.keyframes[1].scale, 1e-6)
        assertEquals(125.0, pasted.keyframes[2].scale, 1e-6)
        assertEquals(150.0, pasted.keyframes[3].scale, 1e-6)

        // Clamp when pasted near the end of clip duration
        val clamped = PremiereEditOps.pasteKeyframesAt(TimelineClip(id = "short", trimIn = 0.0, trimOut = 2.0), copied, 1.5, emptyMap())
        assertTrue(clamped.keyframes.all { it.time in 0.0..2.0 })
        assertEquals(listOf(1.5, 2.0, 2.0), clamped.keyframes.map { it.time })

        // Empty clipboard leaves clip unchanged
        assertEquals(target, PremiereEditOps.pasteKeyframesAt(target, emptyList(), 1.0, emptyMap()))
    }

    @Test
    fun `deleteKeyframeAt and shiftKeyframes handle bounds clamping and sorting`() {
        val clip = TimelineClip(
            id = "c1",
            trimIn = 0.0,
            trimOut = 5.0,
            keyframes = listOf(
                Keyframe(time = 1.0, scale = 100.0),
                Keyframe(time = 2.5, scale = 120.0),
                Keyframe(time = 4.0, scale = 140.0)
            )
        )
        val deleted = PremiereEditOps.deleteKeyframeAt(clip, 1)
        assertEquals(2, deleted.keyframes.size)
        assertEquals(listOf(1.0, 4.0), deleted.keyframes.map { it.time })
        assertEquals(clip, PremiereEditOps.deleteKeyframeAt(clip, -1))
        assertEquals(clip, PremiereEditOps.deleteKeyframeAt(clip, 99))

        val shiftedForward = PremiereEditOps.shiftKeyframes(clip, 2.0, emptyMap())
        assertEquals(listOf(3.0, 4.5, 5.0), shiftedForward.keyframes.map { it.time })

        val shiftedBackward = PremiereEditOps.shiftKeyframes(clip, -3.0, emptyMap())
        assertEquals(listOf(0.0, 0.0, 1.0), shiftedBackward.keyframes.map { it.time })

        assertEquals(clip, PremiereEditOps.shiftKeyframes(clip, Double.NaN, emptyMap()))
    }

    @Test
    fun `batchApplyPresetToClips updates only target ids and sorts generated keyframes`() {
        val c1 = TimelineClip(id = "c1", track = TimelineTrack.VIDEO, trimIn = 0.0, trimOut = 4.0)
        val c2 = TimelineClip(id = "c2", track = TimelineTrack.VIDEO, trimIn = 0.0, trimOut = 6.0)
        val c3 = TimelineClip(id = "c3", track = TimelineTrack.VIDEO2, trimIn = 0.0, trimOut = 5.0)

        val result = PremiereEditOps.batchApplyPresetToClips(
            clips = listOf(c1, c2, c3),
            targetIds = setOf("c1", "c2")
        ) { clip ->
            listOf(
                Keyframe(time = clip.trimOut, scale = 120.0),
                Keyframe(time = 0.0, scale = 100.0)
            )
        }
        assertEquals(listOf(0.0, 4.0), result[0].keyframes.map { it.time })
        assertEquals(listOf(0.0, 6.0), result[1].keyframes.map { it.time })
        assertTrue(result[2].keyframes.isEmpty())
    }

    @Test
    fun `findSnapTargetSecExtended snaps to cross-track clips markers keyframes and playhead`() {
        val v1 = TimelineClip(id = "v1", track = TimelineTrack.VIDEO, startAt = 0.0, trimIn = 0.0, trimOut = 4.0)
        val v2 = TimelineClip(
            id = "v2",
            track = TimelineTrack.VIDEO2,
            startAt = 2.0,
            trimIn = 0.0,
            trimOut = 5.0,
            keyframes = listOf(Keyframe(time = 1.25, scale = 120.0)) // global 3.25s
        )
        val markers = listOf(TimelineMarker(time = 5.5, label = "Chapter 2"))
        val clips = listOf(v1, v2)

        // Cross-track clip edge snap & excludeClipId
        assertEquals(
            4.0,
            PremiereEditOps.findSnapTargetSecExtended(4.08, clips, markers, 10.0, emptyMap(), 0.15)
        )
        assertNull(
            PremiereEditOps.findSnapTargetSecExtended(4.08, clips, markers, 10.0, emptyMap(), 0.15, excludeClipId = "v1")
        )
        // Marker snap toggle
        assertEquals(
            5.5,
            PremiereEditOps.findSnapTargetSecExtended(5.42, clips, markers, 10.0, emptyMap(), 0.15, snapMarkers = true)
        )
        assertNull(
            PremiereEditOps.findSnapTargetSecExtended(5.42, clips, markers, 10.0, emptyMap(), 0.15, snapMarkers = false)
        )
        // Keyframe snap toggle
        assertEquals(
            3.25,
            PremiereEditOps.findSnapTargetSecExtended(3.31, clips, markers, 10.0, emptyMap(), 0.15, snapKeyframes = true)
        )
        assertNull(
            PremiereEditOps.findSnapTargetSecExtended(3.31, clips, markers, 10.0, emptyMap(), 0.15, snapKeyframes = false)
        )
        // Playhead snap toggle & closest winner
        assertEquals(
            8.0,
            PremiereEditOps.findSnapTargetSecExtended(8.05, clips, markers, 8.0, emptyMap(), 0.15, snapPlayhead = true)
        )
        assertNull(
            PremiereEditOps.findSnapTargetSecExtended(8.05, clips, markers, 8.0, emptyMap(), 0.15, snapPlayhead = false)
        )
        // Invalid threshold / rawSec
        assertNull(
            PremiereEditOps.findSnapTargetSecExtended(Double.NaN, clips, markers, 8.0, emptyMap(), 0.15)
        )
        assertNull(
            PremiereEditOps.findSnapTargetSecExtended(4.0, clips, markers, 8.0, emptyMap(), 0.0)
        )
    }

    @Test
    fun `applyJCut pre-laps next audio safely and clamps to source and prev clip bounds`() {
        val asset = MediaAsset(id = "a2", name = "shot2.mp4", kind = AssetKind.VIDEO, durationSec = 10.0)
        val assets = mapOf("a2" to asset)
        val prevV = TimelineClip(id = "pv", assetId = "a1", track = TimelineTrack.VIDEO, startAt = 0.0, trimIn = 0.0, trimOut = 5.0)
        val nextV = TimelineClip(id = "nv", assetId = "a2", track = TimelineTrack.VIDEO, startAt = 5.0, trimIn = 2.0, trimOut = 7.0)
        val nextA = TimelineClip(id = "na", assetId = "a2", track = TimelineTrack.AUDIO, startAt = 5.0, trimIn = 2.0, trimOut = 7.0)

        val (outPrev, outNextV, outNextA) = PremiereEditOps.applyJCut(prevV, nextV, nextA, 0.75, assets)
        assertEquals(prevV, outPrev)
        assertEquals(nextV, outNextV)
        assertEquals(4.25, outNextA!!.startAt, 1e-6)
        assertEquals(1.25, outNextA.trimIn, 1e-6)
        assertEquals(7.0, outNextA.trimOut, 1e-6)

        // Clamp to trimIn = 0.0 when source head is insufficient
        val shortHead = nextA.copy(trimIn = 0.3)
        val (_, _, clampedA) = PremiereEditOps.applyJCut(prevV, nextV, shortHead, 0.75, assets)
        assertEquals(4.7, clampedA!!.startAt, 1e-6)
        assertEquals(0.0, clampedA.trimIn, 1e-6)

        // Same-track previous audio gets trimmed back cleanly without overlap
        val prevSameTrack = TimelineClip(id = "pa", assetId = "a1", track = TimelineTrack.AUDIO, startAt = 0.0, trimIn = 0.0, trimOut = 5.0)
        val (trimmedPrev, _, shiftedNextA) = PremiereEditOps.applyJCut(prevSameTrack, nextV, nextA, 0.75, assets)
        assertEquals(4.25, trimmedPrev.trimOut, 1e-6)
        assertEquals(4.25, shiftedNextA!!.startAt, 1e-6)

        // Null nextAudio returns safely
        val (_, _, nullOut) = PremiereEditOps.applyJCut(prevV, nextV, null, 0.75, assets)
        assertNull(nullOut)
    }

    @Test
    fun `applyLCut trails prev audio safely and clamps to asset duration and next clip bounds`() {
        val asset = MediaAsset(id = "a1", name = "shot1.mp4", kind = AssetKind.VIDEO, durationSec = 6.0)
        val assets = mapOf("a1" to asset)
        val prevV = TimelineClip(id = "pv", assetId = "a1", track = TimelineTrack.VIDEO, startAt = 0.0, trimIn = 0.0, trimOut = 5.0)
        val prevA = TimelineClip(id = "pa", assetId = "a1", track = TimelineTrack.AUDIO, startAt = 0.0, trimIn = 0.0, trimOut = 5.0)
        val nextV = TimelineClip(id = "nv", assetId = "a2", track = TimelineTrack.VIDEO, startAt = 5.0, trimIn = 0.0, trimOut = 4.0)

        val (outPrevV, outPrevA, outNext) = PremiereEditOps.applyLCut(prevV, prevA, nextV, 0.75, assets)
        assertEquals(prevV, outPrevV)
        assertEquals(nextV, outNext)
        assertEquals(5.75, outPrevA!!.trimOut, 1e-6)

        // Clamp to asset duration (6.0s)
        val (_, clampedA, _) = PremiereEditOps.applyLCut(prevV, prevA, nextV, 2.5, assets)
        assertEquals(6.0, clampedA!!.trimOut, 1e-6)

        // Clamp to next clip end - min duration
        val tinyNext = nextV.copy(trimOut = 0.4)
        val (_, clampedByNext, _) = PremiereEditOps.applyLCut(prevV, prevA, tinyNext, 0.75, assets)
        assertEquals(5.3, clampedByNext!!.trimOut, 1e-6)

        // Same-track next audio shifts head forward to avoid overlap
        val nextSameTrack = TimelineClip(id = "na", assetId = "a2", track = TimelineTrack.AUDIO, startAt = 5.0, trimIn = 0.0, trimOut = 4.0)
        val (_, extendedPrevA, trimmedNextA) = PremiereEditOps.applyLCut(prevV, prevA, nextSameTrack, 0.75, assets)
        assertEquals(5.75, extendedPrevA!!.trimOut, 1e-6)
        assertEquals(5.75, trimmedNextA.startAt, 1e-6)
        assertEquals(0.75, trimmedNextA.trimIn, 1e-6)

        // Null prevAudio returns safely
        val (_, nullOut, _) = PremiereEditOps.applyLCut(prevV, null, nextV, 0.75, assets)
        assertNull(nullOut)
    }

    @Test
    fun `linkedClipIds pairs overlapping visual and audio clips sharing assetId within 0_15s`() {
        val v1 = TimelineClip(id = "v1", assetId = "a1", track = TimelineTrack.VIDEO, startAt = 2.0, trimIn = 0.0, trimOut = 5.0)
        val a1Aligned = TimelineClip(id = "a1", assetId = "a1", track = TimelineTrack.AUDIO, startAt = 2.1, trimIn = 0.0, trimOut = 5.0)
        val a1TooFar = TimelineClip(id = "a1_far", assetId = "a1", track = TimelineTrack.AUDIO, startAt = 2.25, trimIn = 0.0, trimOut = 5.0)
        val v2SameKind = TimelineClip(id = "v2", assetId = "a1", track = TimelineTrack.VIDEO2, startAt = 2.0, trimIn = 0.0, trimOut = 5.0)
        val otherAsset = TimelineClip(id = "a2", assetId = "other", track = TimelineTrack.AUDIO, startAt = 2.0, trimIn = 0.0, trimOut = 5.0)
        val noAsset = TimelineClip(id = "txt", assetId = null, track = TimelineTrack.TEXT, startAt = 2.0, trimIn = 0.0, trimOut = 5.0)
        val all = listOf(v1, a1Aligned, a1TooFar, v2SameKind, otherAsset, noAsset)

        assertEquals(setOf("v1", "a1"), PremiereEditOps.linkedClipIds(v1, all, emptyMap()))
        assertEquals(setOf("a1", "v1"), PremiereEditOps.linkedClipIds(a1Aligned, all, emptyMap()))
        assertEquals(setOf("txt"), PremiereEditOps.linkedClipIds(noAsset, all, emptyMap()))
    }
}
