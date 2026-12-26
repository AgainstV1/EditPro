package com.editpro

import com.editpro.media.AnimatedGifCache
import com.editpro.model.AssetKind
import com.editpro.model.MediaAsset
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import com.editpro.ui.PremiereCommand
import com.editpro.ui.PremiereTool
import com.editpro.ui.PremiereWorkspace
import com.editpro.ui.findClipsInMarqueeRect
import com.editpro.ui.mapPremiereShortcut
import com.editpro.viewmodel.PremiereEditOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MerciGeminiTest {

    // --------------------------------------------------------- 1. Per-clip transitions

    @Test
    fun `resolveClipTransitionAt applies only to clips that have their own transition set`() {
        val asset = MediaAsset(id = "v1", name = "clip.mp4", kind = AssetKind.VIDEO, durationSec = 10.0)
        val assets = mapOf(asset.id to asset)
        val c1 = TimelineClip(id = "c1", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 0.0, trimIn = 0.0, trimOut = 5.0)
        val c2 = TimelineClip(id = "c2", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 5.0, trimIn = 0.0, trimOut = 5.0, transition = "dissolve")
        val c3 = TimelineClip(id = "c3", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 10.0, trimIn = 0.0, trimOut = 5.0)
        val resolved = TimelineEngine.starts(listOf(c1, c2, c3), assets)

        // Cut between c1 and c2 (t = 5.0) has transition "dissolve" from c2.transition
        val hit = PremiereEditOps.resolveClipTransitionAt(resolved, 5.0, emptyMap()) { 0.6 }
        assertNotNull(hit)
        assertEquals("dissolve", hit!!.transitionId)
        assertEquals("c1", hit.outgoing?.clip?.id)
        assertEquals("c2", hit.incoming?.clip?.id)
        assertEquals(0.5f, hit.progress, 1e-3f)

        // Cut between c2 and c3 (t = 10.0) has NO transition -> stays a hard cut!
        val miss = PremiereEditOps.resolveClipTransitionAt(resolved, 10.0, emptyMap()) { 0.6 }
        assertNull(miss)
    }

    @Test
    fun `resolveClipTransitionAt supports standalone clip IN and OUT edge transitions`() {
        val asset = MediaAsset(id = "v1", name = "solo.mp4", kind = AssetKind.VIDEO, durationSec = 10.0)
        val assets = mapOf(asset.id to asset)
        val solo = TimelineClip(
            id = "s", assetId = "v1", track = TimelineTrack.VIDEO,
            startAt = 2.0, trimIn = 0.0, trimOut = 6.0,
            transition = "dip_black", transitionOut = "dip_black", transitionDuration = 0.8
        )
        val resolved = TimelineEngine.starts(listOf(solo), assets)

        val headHit = PremiereEditOps.resolveClipTransitionAt(resolved, 2.2, emptyMap()) { 0.8 }
        assertNotNull(headHit)
        assertNull(headHit!!.outgoing)
        assertEquals("s", headHit.incoming?.clip?.id)

        val tailHit = PremiereEditOps.resolveClipTransitionAt(resolved, 7.8, emptyMap()) { 0.8 }
        assertNotNull(tailHit)
        assertEquals("s", tailHit!!.outgoing?.clip?.id)
        assertNull(tailHit.incoming)
    }

    // --------------------------------------------------------- 2. Chunk move & marquee select

    @Test
    fun `moveClipChunk preserves relative spacing and clamps against zero and walls`() {
        val asset = MediaAsset(id = "v1", name = "c.mp4", kind = AssetKind.VIDEO, durationSec = 10.0)
        val assets = mapOf(asset.id to asset)
        val wall = TimelineClip(id = "wall", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 12.0, trimIn = 0.0, trimOut = 3.0)
        val a = TimelineClip(id = "a", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 2.0, trimIn = 0.0, trimOut = 3.0)
        val b = TimelineClip(id = "b", assetId = "v1", track = TimelineTrack.VIDEO2, startAt = 4.0, trimIn = 0.0, trimOut = 3.0)
        val all = listOf(wall, a, b)

        // Move left by -5.0 -> clamped to -2.0 so earliest clip stops at 0.0
        val leftMoved = TimelineEngine.moveClipChunk(all, setOf("a", "b"), -5.0, assets)
        assertEquals(0.0, leftMoved.first { it.id == "a" }.startAt, 1e-6)
        assertEquals(2.0, leftMoved.first { it.id == "b" }.startAt, 1e-6)

        // Move right by +10.0 -> clamped to +7.0 so clip a stops flush at wall (12.0 - 5.0 = 7.0)
        val rightMoved = TimelineEngine.moveClipChunk(all, setOf("a", "b"), 10.0, assets)
        assertEquals(9.0, rightMoved.first { it.id == "a" }.startAt, 1e-6)
        assertEquals(11.0, rightMoved.first { it.id == "b" }.startAt, 1e-6)
        assertEquals(12.0, rightMoved.first { it.id == "wall" }.startAt, 1e-6)

        // Locked track clip stays put
        val lockedMoved = TimelineEngine.moveClipChunk(all, setOf("a", "b"), 1.0, assets, lockedTracks = setOf(TimelineTrack.VIDEO2))
        assertEquals(3.0, lockedMoved.first { it.id == "a" }.startAt, 1e-6)
        assertEquals(4.0, lockedMoved.first { it.id == "b" }.startAt, 1e-6)
    }

    @Test
    fun `findClipsInMarqueeRect selects intersecting clips regardless of drag direction`() {
        val asset = MediaAsset(id = "v1", name = "c.mp4", kind = AssetKind.VIDEO, durationSec = 5.0)
        val assets = mapOf(asset.id to asset)
        val v3 = TimelineClip(id = "v3", assetId = "v1", track = TimelineTrack.OVERLAY, startAt = 2.0, trimOut = 3.0)
        val v1 = TimelineClip(id = "v1", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 3.0, trimOut = 3.0)
        val far = TimelineClip(id = "far", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 20.0, trimOut = 3.0)
        val resolved = TimelineEngine.starts(listOf(v3, v1, far), assets)

        // Dragged bottom-right to top-left covering rows 2..4 (V3..V1) and t = 1s..5s
        val picked = findClipsInMarqueeRect(
            resolvedClips = resolved,
            rectLeft = 500f, rectTop = 180f,
            rectRight = 100f, rectBottom = 80f,
            pxPerSec = 100f, density = 1f,
            trackHeightPx = 36f, rowDividerPx = 1f, audioDividerPx = 2f
        )
        assertEquals(setOf("v3", "v1"), picked)
    }

    // --------------------------------------------------------- 3. Duplicate layer jumping

    @Test
    fun `chooseDuplicateTrackAndStart jumps up a layer when same track space is tight`() {
        val asset = MediaAsset(id = "v1", name = "c.mp4", kind = AssetKind.VIDEO, durationSec = 5.0)
        val assets = mapOf(asset.id to asset)
        val c1 = TimelineClip(id = "c1", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 0.0, trimOut = 4.0)
        val c2 = TimelineClip(id = "c2", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 4.0, trimOut = 4.0)

        // Open spot right after c2 -> stays on VIDEO at 8.0
        val (trOpen, startOpen, _) = PremiereEditOps.chooseDuplicateTrackAndStart(c2, listOf(c1, c2), assets)
        assertEquals(TimelineTrack.VIDEO, trOpen)
        assertEquals(8.0, startOpen, 1e-6)

        // Tight spot after c1 (c2 occupies 4.0..8.0) -> jumps up to VIDEO2 at 0.0!
        val (trJump, startJump, _) = PremiereEditOps.chooseDuplicateTrackAndStart(c1, listOf(c1, c2), assets)
        assertEquals(TimelineTrack.VIDEO2, trJump)
        assertEquals(0.0, startJump, 1e-6)

        // If VIDEO2 is also occupied/locked -> jumps up two layers to OVERLAY!
        val (trJump2, startJump2, _) = PremiereEditOps.chooseDuplicateTrackAndStart(
            c1, listOf(c1, c2), assets,
            trackStates = mapOf(TimelineTrack.VIDEO2 to TrackState(locked = true))
        )
        assertEquals(TimelineTrack.OVERLAY, trJump2)
        assertEquals(0.0, startJump2, 1e-6)

        // Text lane 0 tight -> jumps to text lane 1!
        val t1 = TimelineClip(id = "t1", track = TimelineTrack.TEXT, startAt = 0.0, trimOut = 3.0, text = "A")
        val t2 = TimelineClip(id = "t2", track = TimelineTrack.TEXT, startAt = 3.0, trimOut = 3.0, text = "B")
        val (tTr, tStart, tLane) = PremiereEditOps.chooseDuplicateTrackAndStart(
            t1, listOf(t1, t2), assets,
            textLaneByClipId = mapOf("t1" to 0, "t2" to 0)
        )
        assertEquals(TimelineTrack.TEXT, tTr)
        assertEquals(0.0, tStart, 1e-6)
        assertEquals(1, tLane)
    }

    // --------------------------------------------------------- 4. GIF helpers

    @Test
    fun `AnimatedGifCache detects GIF headers extensions and loops timestamps`() {
        assertTrue(AnimatedGifCache.isGifHeader("GIF89a\u0001\u0000".toByteArray(Charsets.US_ASCII)))
        assertTrue(AnimatedGifCache.isGifHeader("GIF87a".toByteArray(Charsets.US_ASCII)))
        assertFalse(AnimatedGifCache.isGifHeader("PNG\r\n\u001a".toByteArray(Charsets.US_ASCII)))
        assertFalse(AnimatedGifCache.isGifHeader(byteArrayOf(0x47, 0x49)))

        assertTrue(AnimatedGifCache.isGifPath("/data/anim.GIF"))
        assertTrue(AnimatedGifCache.isGifPath("clip.gif"))
        assertFalse(AnimatedGifCache.isGifPath("photo.png"))

        assertEquals(200, AnimatedGifCache.loopTimeMs(1200L, 1000))
        assertEquals(0, AnimatedGifCache.loopTimeMs(2000L, 1000))
        assertEquals(800, AnimatedGifCache.loopTimeMs(-200L, 1000))
        assertEquals(0, AnimatedGifCache.loopTimeMs(500L, 0))
    }

    // --------------------------------------------------------- 5. Full keyboard shortcut checkup

    @Test
    fun `every Premiere keyboard shortcut maps accurately`() {
        // Ctrl chords (including Duplicate Ctrl+D!)
        assertEquals(PremiereCommand.Duplicate, mapPremiereShortcut("d", ctrl = true))
        assertEquals(PremiereCommand.Undo, mapPremiereShortcut("z", ctrl = true))
        assertEquals(PremiereCommand.Redo, mapPremiereShortcut("z", ctrl = true, shift = true))
        assertEquals(PremiereCommand.Redo, mapPremiereShortcut("y", ctrl = true))
        assertEquals(PremiereCommand.SaveProject, mapPremiereShortcut("s", ctrl = true))
        assertEquals(PremiereCommand.Copy, mapPremiereShortcut("c", ctrl = true))
        assertEquals(PremiereCommand.Cut, mapPremiereShortcut("x", ctrl = true))
        assertEquals(PremiereCommand.Paste, mapPremiereShortcut("v", ctrl = true))
        assertEquals(PremiereCommand.AddEdit, mapPremiereShortcut("k", ctrl = true))
        assertEquals(PremiereCommand.AddEditAllTracks, mapPremiereShortcut("k", ctrl = true, shift = true))
        assertEquals(PremiereCommand.PrevMarker, mapPremiereShortcut("m", ctrl = true, shift = true))
        assertEquals(PremiereCommand.ClearInOut, mapPremiereShortcut("x", ctrl = true, shift = true))
        assertEquals(PremiereCommand.ExportChapters, mapPremiereShortcut("e", ctrl = true, shift = true))
        assertEquals(PremiereCommand.CopyKeyframes, mapPremiereShortcut("c", ctrl = true, shift = true))
        assertEquals(PremiereCommand.PasteKeyframes, mapPremiereShortcut("v", ctrl = true, shift = true))
        assertEquals(PremiereCommand.ToggleLinkSelection, mapPremiereShortcut("l", ctrl = true))
        assertEquals(PremiereCommand.SpeedDuration, mapPremiereShortcut("r", ctrl = true))
        assertEquals(PremiereCommand.ImportMedia, mapPremiereShortcut("i", ctrl = true))
        assertEquals(PremiereCommand.SelectWorkspace(PremiereWorkspace.EXPORT), mapPremiereShortcut("m", ctrl = true))
        assertEquals(PremiereCommand.ToggleAdjustment, mapPremiereShortcut("a", ctrl = true, alt = true))
        assertEquals(PremiereCommand.ZoomFit, mapPremiereShortcut("\\", ctrl = true))

        // Alt chords
        assertEquals(PremiereCommand.SelectWorkspace(PremiereWorkspace.EDITING), mapPremiereShortcut("1", alt = true))
        assertEquals(PremiereCommand.SelectWorkspace(PremiereWorkspace.COLOR), mapPremiereShortcut("2", alt = true))
        assertEquals(PremiereCommand.SelectWorkspace(PremiereWorkspace.EFFECTS), mapPremiereShortcut("3", alt = true))
        assertEquals(PremiereCommand.SelectWorkspace(PremiereWorkspace.AUDIO), mapPremiereShortcut("4", alt = true))
        assertEquals(PremiereCommand.SelectWorkspace(PremiereWorkspace.EXPORT), mapPremiereShortcut("5", alt = true))
        assertEquals(PremiereCommand.ToggleKeyframe, mapPremiereShortcut("k", alt = true))
        assertEquals(PremiereCommand.ToggleSnap, mapPremiereShortcut("s", alt = true))
        assertEquals(PremiereCommand.JCut, mapPremiereShortcut("j", alt = true))
        assertEquals(PremiereCommand.LCut, mapPremiereShortcut("l", alt = true))

        // Single-key tools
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

        // Transport, marks, edit, delete, zoom
        assertEquals(PremiereCommand.TogglePlay, mapPremiereShortcut("space"))
        assertEquals(PremiereCommand.ShuttleReverse, mapPremiereShortcut("j"))
        assertEquals(PremiereCommand.ShuttleStop, mapPremiereShortcut("k"))
        assertEquals(PremiereCommand.ShuttleForward, mapPremiereShortcut("l"))
        assertEquals(PremiereCommand.DeleteSelected, mapPremiereShortcut("delete"))
        assertEquals(PremiereCommand.RippleDelete, mapPremiereShortcut("delete", shift = true))
        assertEquals(PremiereCommand.MarkIn, mapPremiereShortcut("i"))
        assertEquals(PremiereCommand.MarkOut, mapPremiereShortcut("o"))
        assertEquals(PremiereCommand.AddMarker, mapPremiereShortcut("m"))
        assertEquals(PremiereCommand.AddEdit, mapPremiereShortcut("s"))
        assertEquals(PremiereCommand.ToggleGuides, mapPremiereShortcut("g"))
        assertEquals(PremiereCommand.TrimHeadToPlayhead, mapPremiereShortcut("q"))
        assertEquals(PremiereCommand.TrimTailToPlayhead, mapPremiereShortcut("w"))
        assertEquals(PremiereCommand.PrevKeyframe, mapPremiereShortcut("["))
        assertEquals(PremiereCommand.NextKeyframe, mapPremiereShortcut("]"))
        assertEquals(PremiereCommand.ToggleKeyframe, mapPremiereShortcut("f9"))
        assertEquals(PremiereCommand.ZoomIn, mapPremiereShortcut("="))
        assertEquals(PremiereCommand.ZoomOut, mapPremiereShortcut("-"))
        assertEquals(PremiereCommand.ToggleShortcutsOverlay, mapPremiereShortcut("f1"))

        // Text field focus keeps only Ctrl+S
        assertEquals(PremiereCommand.SaveProject, mapPremiereShortcut("s", ctrl = true, textFieldFocused = true))
        assertNull(mapPremiereShortcut("d", ctrl = true, textFieldFocused = true))
        assertNull(mapPremiereShortcut("space", textFieldFocused = true))
    }
}
