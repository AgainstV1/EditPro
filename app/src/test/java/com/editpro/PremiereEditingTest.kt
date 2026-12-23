package com.editpro

import com.editpro.gpu.GpuMath
import com.editpro.model.AssetKind
import com.editpro.model.ClipFilters
import com.editpro.model.MediaAsset
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineTrack
import com.editpro.ui.PremiereCommand
import com.editpro.ui.PremiereTool
import com.editpro.ui.PremiereWorkspace
import com.editpro.ui.formatSmpte
import com.editpro.ui.mapPremiereShortcut
import com.editpro.viewmodel.PremiereEditOps
import org.junit.Assert.assertEquals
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
    fun `blocks single key shortcuts when text field is focused`() {
        assertNull(mapPremiereShortcut("c", textFieldFocused = true))
        assertNull(mapPremiereShortcut("space", textFieldFocused = true))
        assertNull(mapPremiereShortcut("delete", textFieldFocused = true))
        assertEquals(PremiereCommand.SaveProject, mapPremiereShortcut("s", ctrl = true, textFieldFocused = true))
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
    fun `resolveGrade includes clamped Lift Gamma Gain wheel uniforms`() {
        val filters = ClipFilters(liftR = 25.0, gammaG = -20.0, gainB = 120.0)
        val u = GpuMath.resolveGrade(filters)
        assertEquals(0.25f, u.liftR, 1e-4f)
        assertEquals(-0.20f, u.gammaG, 1e-4f)
        assertEquals(0.60f, u.gainB, 1e-4f)
        assertTrue(u.gainB <= 0.6f)
    }
}
