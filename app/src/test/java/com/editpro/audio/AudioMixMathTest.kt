package com.editpro.audio

import com.editpro.model.AssetKind
import com.editpro.model.MediaAsset
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AudioMixMathTest {

    @Test
    fun `isTrackAudible honors mute hidden and solo`() {
        val defaults = TimelineTrack.entries.associateWith { TrackState() }
        assertTrue(AudioMixMath.isTrackAudible(TimelineTrack.AUDIO, defaults))

        val muted = defaults + (TimelineTrack.AUDIO to TrackState(muted = true))
        assertFalse(AudioMixMath.isTrackAudible(TimelineTrack.AUDIO, muted))
        assertTrue(AudioMixMath.isTrackAudible(TimelineTrack.AUDIO2, muted))

        val soloA2 = defaults + (TimelineTrack.AUDIO2 to TrackState(solo = true))
        assertFalse(AudioMixMath.isTrackAudible(TimelineTrack.AUDIO, soloA2))
        assertTrue(AudioMixMath.isTrackAudible(TimelineTrack.AUDIO2, soloA2))

        val hiddenV1 = defaults + (TimelineTrack.VIDEO to TrackState(hidden = true))
        assertFalse(AudioMixMath.isTrackAudible(TimelineTrack.VIDEO, hiddenV1))
    }

    @Test
    fun `hasPreviewAudio includes audio and video assets only`() {
        val video = MediaAsset(id = "v", name = "v.mp4", kind = AssetKind.VIDEO)
        val audio = MediaAsset(id = "a", name = "a.wav", kind = AssetKind.AUDIO)
        val image = MediaAsset(id = "i", name = "i.png", kind = AssetKind.IMAGE)
        val color = MediaAsset(id = "c", name = "matte", kind = AssetKind.COLOR)

        assertTrue(AudioMixMath.hasPreviewAudio(TimelineTrack.AUDIO, audio))
        assertTrue(AudioMixMath.hasPreviewAudio(TimelineTrack.VIDEO, video))
        assertFalse(AudioMixMath.hasPreviewAudio(TimelineTrack.VIDEO, image))
        assertFalse(AudioMixMath.hasPreviewAudio(TimelineTrack.VIDEO, color))
        assertFalse(AudioMixMath.hasPreviewAudio(TimelineTrack.TEXT, null))
    }

    @Test
    fun `mixBlock pans stereo clips and respects reverse shuttle`() {
        val sr = 1000
        val monoPcm = ShortArray(sr) { 16384 } // constant +0.5
        val decoded = AudioMixMath.DecodedPcm(monoPcm, sampleRate = sr, channels = 1)
        val asset = MediaAsset(id = "a1", name = "tone.wav", kind = AssetKind.AUDIO, durationSec = 1.0)
        val hardLeftClip = TimelineClip(
            id = "c1",
            assetId = "a1",
            track = TimelineTrack.AUDIO,
            startAt = 0.0,
            trimIn = 0.0,
            trimOut = 1.0,
            volume = 100.0,
            audioPan = -100.0
        )
        val out = ShortArray(16 * 2)
        val mixed = AudioMixMath.mixBlock(
            clips = listOf(ResolvedClip(hardLeftClip, start = 0.0, duration = 1.0)),
            assetsById = mapOf("a1" to asset),
            decodedByAssetId = mapOf("a1" to decoded),
            trackStates = TimelineTrack.entries.associateWith { TrackState() },
            startTimelineSec = 0.1,
            frameCount = 16,
            outPcm = out,
            sampleRate = sr,
            playbackRate = 1.0
        )
        assertTrue(mixed)
        assertTrue(out[0] > 10_000)
        assertTrue(abs(out[1].toInt()) < 10)

        // Reverse shuttle from 0.5s backwards stays inside clip and produces output
        val revOut = ShortArray(16 * 2)
        val revMixed = AudioMixMath.mixBlock(
            clips = listOf(ResolvedClip(hardLeftClip.copy(audioPan = 0.0), start = 0.0, duration = 1.0)),
            assetsById = mapOf("a1" to asset),
            decodedByAssetId = mapOf("a1" to decoded),
            trackStates = TimelineTrack.entries.associateWith { TrackState() },
            startTimelineSec = 0.5,
            frameCount = 16,
            outPcm = revOut,
            sampleRate = sr,
            playbackRate = -1.0
        )
        assertTrue(revMixed)
        assertTrue(revOut[0] > 10_000 && revOut[1] > 10_000)
    }

    @Test
    fun `computeMeterLevels detects peaks clipping and smooth decay`() {
        val loud = ShortArray(64) { if (it % 2 == 0) 32767 else 16384 }
        val levels = AudioMixMath.computeMeterLevels(loud, frameCount = 32)
        assertTrue(levels.leftClip)
        assertFalse(levels.rightClip)
        assertTrue(levels.leftDb > levels.rightDb)
        assertEquals(1f, AudioMixMath.dbToMeterFraction(0f), 1e-4f)
        assertEquals(0f, AudioMixMath.dbToMeterFraction(AudioMixMath.MIN_DB), 1e-4f)

        val decayed = AudioMixMath.decayMeters(levels, decayDb = 6f)
        assertTrue(decayed.leftDb < levels.leftDb)
        assertFalse(decayed.leftClip)
    }

    @Test
    fun `mixBlock silences muted tracks`() {
        val sr = 1000
        val decoded = AudioMixMath.DecodedPcm(ShortArray(sr) { 16384 }, sampleRate = sr, channels = 1)
        val asset = MediaAsset(id = "a1", name = "tone.wav", kind = AssetKind.AUDIO, durationSec = 1.0)
        val clip = TimelineClip(id = "c1", assetId = "a1", track = TimelineTrack.AUDIO, trimIn = 0.0, trimOut = 1.0)
        val out = ShortArray(32) { 999 }
        val mixed = AudioMixMath.mixBlock(
            clips = listOf(ResolvedClip(clip, start = 0.0, duration = 1.0)),
            assetsById = mapOf("a1" to asset),
            decodedByAssetId = mapOf("a1" to decoded),
            trackStates = mapOf(TimelineTrack.AUDIO to TrackState(muted = true)),
            startTimelineSec = 0.0,
            frameCount = 16,
            outPcm = out,
            sampleRate = sr
        )
        assertFalse(mixed)
        assertTrue(out.all { it.toInt() == 0 })
    }
}
