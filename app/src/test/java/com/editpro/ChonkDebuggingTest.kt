package com.editpro

import com.editpro.model.AssetKind
import com.editpro.model.MediaAsset
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import com.editpro.ui.PremiereCommand
import com.editpro.ui.dragTargetTrack
import com.editpro.ui.findRowIndexForY
import com.editpro.ui.mapPremiereShortcut
import com.editpro.ui.nextPlayheadScrollTargetPx
import com.editpro.ui.timelineRowTopPx
import com.editpro.viewmodel.PremiereEditOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChonkDebuggingTest {

    // --------------------------------------------------------- 1. Overlap & trim clamping

    @Test
    fun `furthestBoundsOnTrack computes neighbor limits accurately`() {
        val asset = MediaAsset(id = "v1", name = "clip.mp4", kind = AssetKind.VIDEO, durationSec = 20.0)
        val assets = mapOf(asset.id to asset)
        val c1 = TimelineClip(id = "c1", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 0.0, trimIn = 0.0, trimOut = 4.0)
        val c2 = TimelineClip(id = "c2", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 6.0, trimIn = 0.0, trimOut = 3.0)
        val c3 = TimelineClip(id = "c3", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 12.0, trimIn = 0.0, trimOut = 4.0)
        val otherTrack = TimelineClip(id = "o1", assetId = "v1", track = TimelineTrack.VIDEO2, startAt = 5.0, trimIn = 0.0, trimOut = 10.0)
        val all = listOf(c1, c2, c3, otherTrack)

        assertEquals(0.0 to 6.0, TimelineEngine.furthestBoundsOnTrack("c1", TimelineTrack.VIDEO, all, assets))
        assertEquals(4.0 to 12.0, TimelineEngine.furthestBoundsOnTrack("c2", TimelineTrack.VIDEO, all, assets))
        val (c3Min, c3Max) = TimelineEngine.furthestBoundsOnTrack("c3", TimelineTrack.VIDEO, all, assets)
        assertEquals(9.0, c3Min, 1e-6)
        assertTrue(c3Max.isInfinite())
    }

    @Test
    fun `clampTrimBounds prevents trimming into neighboring clips on same track`() {
        val asset = MediaAsset(id = "v1", name = "clip.mp4", kind = AssetKind.VIDEO, durationSec = 20.0)
        val assets = mapOf(asset.id to asset)
        val left = TimelineClip(id = "l", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 0.0, trimIn = 0.0, trimOut = 4.0)
        val mid = TimelineClip(id = "m", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 6.0, trimIn = 2.0, trimOut = 5.0)
        val right = TimelineClip(id = "r", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 11.0, trimIn = 0.0, trimOut = 4.0)
        val all = listOf(left, mid, right)

        // Attempt to pull left edge past left.end (4.0)
        val (headStart, headEnd) = TimelineEngine.clampTrimBounds("m", 1.5, 9.0, TimelineTrack.VIDEO, all, assets)
        assertEquals(4.0, headStart, 1e-6)
        assertEquals(9.0, headEnd, 1e-6)

        // Attempt to push right edge past right.start (11.0)
        val (tailStart, tailEnd) = TimelineEngine.clampTrimBounds("m", 6.0, 15.0, TimelineTrack.VIDEO, all, assets)
        assertEquals(6.0, tailStart, 1e-6)
        assertEquals(11.0, tailEnd, 1e-6)
    }

    // --------------------------------------------------------- 2. Cross-track drag hit-testing

    @Test
    fun `timelineRowTopPx and findRowIndexForY match row dividers including audio divider`() {
        val rowH = 36f
        val rowDiv = 1f
        val audioDiv = 2f

        // Row 0 (T2) -> 0..36
        assertEquals(0f, timelineRowTopPx(0, rowH, rowDiv, audioDiv), 1e-4f)
        assertEquals(0, findRowIndexForY(10f, rowH, rowDiv, audioDiv))

        // Row 4 (V1) -> 4 * (36 + 1) = 148
        assertEquals(148f, timelineRowTopPx(4, rowH, rowDiv, audioDiv), 1e-4f)
        assertEquals(4, findRowIndexForY(160f, rowH, rowDiv, audioDiv))

        // Row 5 (A1) -> 5 * (36 + 1) + 2 = 187
        assertEquals(187f, timelineRowTopPx(5, rowH, rowDiv, audioDiv), 1e-4f)
        assertEquals(5, findRowIndexForY(195f, rowH, rowDiv, audioDiv))

        assertEquals(-1, findRowIndexForY(-5f, rowH, rowDiv, audioDiv))
    }

    @Test
    fun `dragTargetTrack moves across visual and audio tracks and clamps at ends`() {
        assertEquals(TimelineTrack.VIDEO2, dragTargetTrack(TimelineTrack.VIDEO, -1))
        assertEquals(TimelineTrack.OVERLAY, dragTargetTrack(TimelineTrack.VIDEO, -2))
        assertEquals(TimelineTrack.OVERLAY, dragTargetTrack(TimelineTrack.VIDEO, -5))
        assertEquals(TimelineTrack.VIDEO, dragTargetTrack(TimelineTrack.OVERLAY, 2))
        assertEquals(TimelineTrack.AUDIO2, dragTargetTrack(TimelineTrack.AUDIO, 1))
        assertEquals(TimelineTrack.AUDIO, dragTargetTrack(TimelineTrack.AUDIO2, -1))
        assertEquals(TimelineTrack.TEXT, dragTargetTrack(TimelineTrack.TEXT, -1))
    }

    // --------------------------------------------------------- 3. Playhead auto-scroll

    @Test
    fun `nextPlayheadScrollTargetPx keeps playhead in viewport during playback`() {
        // Inside comfortable view -> no scroll
        assertNull(nextPlayheadScrollTargetPx(playheadPx = 200f, scrollValuePx = 0f, viewportWidthPx = 600f, maxScrollPx = 2000, marginPx = 80f))
        // Approaching right edge (550 > 600 - 80) -> scroll forward to place at 20% from left
        assertEquals(430, nextPlayheadScrollTargetPx(playheadPx = 550f, scrollValuePx = 0f, viewportWidthPx = 600f, maxScrollPx = 2000, marginPx = 80f))
        // Looped back before viewport start -> scroll backward
        assertEquals(20, nextPlayheadScrollTargetPx(playheadPx = 100f, scrollValuePx = 400f, viewportWidthPx = 600f, maxScrollPx = 2000, marginPx = 80f))
        // No overflow available -> null
        assertNull(nextPlayheadScrollTargetPx(playheadPx = 550f, scrollValuePx = 0f, viewportWidthPx = 600f, maxScrollPx = 0, marginPx = 80f))
    }

    // --------------------------------------------------------- 4. Overlay drop routing

    @Test
    fun `resolveDropTrackWithOverlay promotes overlapping visual drops to OVERLAY`() {
        val baseAsset = MediaAsset(id = "v1", name = "a.mp4", kind = AssetKind.VIDEO, durationSec = 5.0)
        val dropAsset = MediaAsset(id = "v2", name = "b.mp4", kind = AssetKind.VIDEO, durationSec = 4.0)
        val audioAsset = MediaAsset(id = "a1", name = "music.wav", kind = AssetKind.AUDIO, durationSec = 10.0)
        val existingV1 = TimelineClip(id = "c1", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 2.0, trimIn = 0.0, trimOut = 5.0)
        val assets = listOf(baseAsset, dropAsset, audioAsset).associateBy { it.id }

        assertTrue(PremiereEditOps.hasOverlapOnTrack(3.0, 4.0, TimelineTrack.VIDEO, listOf(existingV1), assets))
        assertFalse(PremiereEditOps.hasOverlapOnTrack(8.0, 4.0, TimelineTrack.VIDEO, listOf(existingV1), assets))

        // Free spot on V1 stays on V1
        assertEquals(
            TimelineTrack.VIDEO,
            PremiereEditOps.resolveDropTrackWithOverlay(
                asset = dropAsset,
                rawTrack = TimelineTrack.VIDEO,
                startSec = 8.0,
                allClips = listOf(existingV1),
                assetsById = assets,
                sourcePatchVideo = TimelineTrack.VIDEO,
                sourcePatchAudio = TimelineTrack.AUDIO
            )
        )
        // Overlapping spot on V1 automatically goes to OVERLAY (V3)
        assertEquals(
            TimelineTrack.OVERLAY,
            PremiereEditOps.resolveDropTrackWithOverlay(
                asset = dropAsset,
                rawTrack = TimelineTrack.VIDEO,
                startSec = 3.0,
                allClips = listOf(existingV1),
                assetsById = assets,
                sourcePatchVideo = TimelineTrack.VIDEO,
                sourcePatchAudio = TimelineTrack.AUDIO
            )
        )
        // If OVERLAY is locked, falls back to VIDEO2
        assertEquals(
            TimelineTrack.VIDEO2,
            PremiereEditOps.resolveDropTrackWithOverlay(
                asset = dropAsset,
                rawTrack = TimelineTrack.VIDEO,
                startSec = 3.0,
                allClips = listOf(existingV1),
                assetsById = assets,
                sourcePatchVideo = TimelineTrack.VIDEO,
                sourcePatchAudio = TimelineTrack.AUDIO,
                trackStates = mapOf(TimelineTrack.OVERLAY to TrackState(locked = true))
            )
        )
        // Audio never routes to OVERLAY
        assertEquals(
            TimelineTrack.AUDIO,
            PremiereEditOps.resolveDropTrackWithOverlay(
                asset = audioAsset,
                rawTrack = TimelineTrack.VIDEO,
                startSec = 3.0,
                allClips = listOf(existingV1),
                assetsById = assets,
                sourcePatchVideo = TimelineTrack.VIDEO,
                sourcePatchAudio = TimelineTrack.AUDIO
            )
        )
    }

    // --------------------------------------------------------- 5. Pull-handle extent shortcuts

    @Test
    fun `mapPremiereShortcut maps Shift and Ctrl arrows to track extent when clip is selected`() {
        assertEquals(PremiereCommand.MoveToTrackExtent(-1), mapPremiereShortcut("left", shift = true, clipSelected = true))
        assertEquals(PremiereCommand.MoveToTrackExtent(1), mapPremiereShortcut("right", shift = true, clipSelected = true))
        assertEquals(PremiereCommand.ExtendToTrackExtent(-1), mapPremiereShortcut("left", ctrl = true, clipSelected = true))
        assertEquals(PremiereCommand.ExtendToTrackExtent(1), mapPremiereShortcut("right", ctrl = true, clipSelected = true))

        // Without clip selection, Shift+Arrow keeps frame stepping and Ctrl+Arrow stays unassigned
        assertEquals(PremiereCommand.StepFrames(-5), mapPremiereShortcut("left", shift = true, clipSelected = false))
        assertEquals(PremiereCommand.StepFrames(5), mapPremiereShortcut("right", shift = true, clipSelected = false))
        assertNull(mapPremiereShortcut("left", ctrl = true, clipSelected = false))

        // Text field focus always suppresses editing chords
        assertNull(mapPremiereShortcut("left", shift = true, clipSelected = true, textFieldFocused = true))
        assertNull(mapPremiereShortcut("right", ctrl = true, clipSelected = true, textFieldFocused = true))
    }
}
