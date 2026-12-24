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

    @Test
    fun `standard documentary loudness constants match specs`() {
        assertEquals(-14f, DocumentaryAudioTools.YOUTUBE_LUFS, 1e-4f)
        assertEquals(-16f, DocumentaryAudioTools.MUSIC_WEB_LUFS, 1e-4f)
        assertEquals(-23f, DocumentaryAudioTools.BROADCAST_LUFS, 1e-4f)
        assertEquals(-1.5f, DocumentaryAudioTools.YOUTUBE_CEILING_DB, 1e-4f)
    }

    @Test
    fun `computeVoiceWindows merges overlapping and touching VO intervals`() {
        val voAsset = MediaAsset(id = "vo", name = "vo.wav", kind = AssetKind.AUDIO, durationSec = 10.0)
        val musicAsset = MediaAsset(id = "mus", name = "bg.wav", kind = AssetKind.AUDIO, durationSec = 30.0)
        val assets = mapOf("vo" to voAsset, "mus" to musicAsset)
        val clips = listOf(
            TimelineClip(id = "v1", assetId = "vo", track = TimelineTrack.AUDIO, startAt = 1.0, trimIn = 0.0, trimOut = 3.0),
            TimelineClip(id = "v2", assetId = "vo", track = TimelineTrack.AUDIO, startAt = 2.5, trimIn = 0.0, trimOut = 2.5), // overlaps -> 1..5
            TimelineClip(id = "v3", assetId = "vo", track = TimelineTrack.AUDIO, startAt = 5.0, trimIn = 0.0, trimOut = 1.0), // touches -> 1..6
            TimelineClip(id = "v4", assetId = "vo", track = TimelineTrack.AUDIO, startAt = 8.0, trimIn = 0.0, trimOut = 2.0), // disjoint -> 8..10
            TimelineClip(id = "muted", assetId = "vo", track = TimelineTrack.AUDIO, startAt = 12.0, trimIn = 0.0, trimOut = 2.0, volume = 0.0),
            TimelineClip(id = "bg", assetId = "mus", track = TimelineTrack.AUDIO2, startAt = 0.0, trimIn = 0.0, trimOut = 20.0)
        )

        val windows = DocumentaryAudioTools.computeVoiceWindows(clips, assets, TimelineTrack.AUDIO)
        assertEquals(2, windows.size)
        assertEquals(1.0, windows[0].first, 1e-4)
        assertEquals(6.0, windows[0].second, 1e-4)
        assertEquals(8.0, windows[1].first, 1e-4)
        assertEquals(10.0, windows[1].second, 1e-4)
    }

    @Test
    fun `duckingMultiplierAt applies smooth attack release ramps and holds across narrow gaps`() {
        val windows = listOf(2.0 to 4.0, 4.4 to 6.0)
        val duckDb = -12f
        val fadeSec = 0.6f
        val expectedDucked = DocumentaryAudioTools.dbToLinear(duckDb)

        // Well before ramp -> unity
        assertEquals(1f, DocumentaryAudioTools.duckingMultiplierAt(1.0, windows, duckDb, fadeSec), 1e-4f)
        // Exact attack start -> unity
        assertEquals(1f, DocumentaryAudioTools.duckingMultiplierAt(1.4, windows, duckDb, fadeSec), 1e-4f)
        // Midpoint attack -> smooth cosine halfway in dB (-6 dB)
        val midAttack = DocumentaryAudioTools.duckingMultiplierAt(1.7, windows, duckDb, fadeSec)
        assertEquals(DocumentaryAudioTools.dbToLinear(-6f), midAttack, 1e-3f)
        assertTrue(midAttack > expectedDucked && midAttack < 1f)
        // Inside voice window -> fully ducked
        assertEquals(expectedDucked, DocumentaryAudioTools.duckingMultiplierAt(3.0, windows, duckDb, fadeSec), 1e-4f)
        // Narrow gap (0.4s < 2*fadeSec) stays deeply ducked instead of popping to unity
        val gapGain = DocumentaryAudioTools.duckingMultiplierAt(4.2, windows, duckDb, fadeSec)
        assertTrue(gapGain < DocumentaryAudioTools.dbToLinear(-6f))
        // Midpoint release -> smooth cosine halfway in dB
        val midRelease = DocumentaryAudioTools.duckingMultiplierAt(6.3, windows, duckDb, fadeSec)
        assertEquals(DocumentaryAudioTools.dbToLinear(-6f), midRelease, 1e-3f)
        // After release -> unity
        assertEquals(1f, DocumentaryAudioTools.duckingMultiplierAt(7.0, windows, duckDb, fadeSec), 1e-4f)

        val env = DocumentaryAudioTools.buildDuckingEnvelope(windows, totalDurationSec = 8.0, sampleIntervalSec = 0.1, duckAmountDb = duckDb, fadeSec = fadeSec)
        assertTrue(env.isNotEmpty())
        assertEquals(0.0, env.first().first, 1e-6)
        assertEquals(8.0, env.last().first, 1e-6)
        assertEquals(1f, env.first().second, 1e-4f)
        assertEquals(1f, env.last().second, 1e-4f)
    }

    @Test
    fun `computeLoudnessStats and normalization gain clamp to ceiling`() {
        // Silence
        val silent = DocumentaryAudioTools.computeLoudnessStats(FloatArray(256))
        assertEquals(DocumentaryAudioTools.SILENCE_DB, silent.rmsDbFs, 1e-4f)
        assertEquals(DocumentaryAudioTools.SILENCE_DB, silent.peakDbFs, 1e-4f)
        assertEquals(0f, silent.suggestedGainDb, 1e-4f)
        assertEquals(1f, DocumentaryAudioTools.computeTrackNormalizationGain(-60f, -60f), 1e-4f)

        // Loud steady tone (0.5 amplitude -> -6.02 dBFS RMS/peak -> approx -6.71 LUFS -> cut to -14 LUFS)
        val steady = FloatArray(2048) { 0.5f }
        val steadyStats = DocumentaryAudioTools.computeLoudnessStats(steady, targetLufs = -14f, peakCeilingDb = -1.5f)
        assertEquals(-6.02f, steadyStats.rmsDbFs, 0.05f)
        assertEquals(-6.02f, steadyStats.peakDbFs, 0.05f)
        assertTrue(steadyStats.suggestedGainDb < -7f && steadyStats.suggestedGainDb > -8f)
        assertEquals(-1.5f, steadyStats.limiterCeilingDb, 1e-4f)

        // High crest-factor signal: quiet bed with 1.0 peak spike must clamp at -1.5 dBTP ceiling
        val spiky = FloatArray(2048) { 0.05f }
        spiky[512] = 1.0f
        val spikyStats = DocumentaryAudioTools.computeLoudnessStats(spiky, targetLufs = -14f, peakCeilingDb = -1.5f)
        assertEquals(0f, spikyStats.peakDbFs, 0.05f)
        assertEquals(-1.5f, spikyStats.suggestedGainDb, 0.05f)
        val normGain = DocumentaryAudioTools.computeTrackNormalizationGain(
            peakDbFs = spikyStats.peakDbFs,
            rmsDbFs = spikyStats.rmsDbFs,
            targetLufs = -14f,
            peakCeilingDb = -1.5f
        )
        assertEquals(DocumentaryAudioTools.dbToLinear(-1.5f), normGain, 1e-3f)

        // Quiet signal with plenty of headroom boosts cleanly toward target
        val quietGain = DocumentaryAudioTools.computeTrackNormalizationGain(
            peakDbFs = -20f,
            rmsDbFs = -24f,
            targetLufs = -14f,
            peakCeilingDb = -1.5f
        )
        assertTrue(quietGain > 3f)

        // ShortArray PCM overload matches float path closely
        val pcm = ShortArray(2048) { 16384 }
        val pcmStats = DocumentaryAudioTools.computeLoudnessStatsFromPcm(pcm)
        assertEquals(steadyStats.rmsDbFs, pcmStats.rmsDbFs, 0.05f)
        assertEquals(steadyStats.suggestedGainDb, pcmStats.suggestedGainDb, 0.05f)
    }

    @Test
    fun `extractWaveformPeaks normalizes float and stereo PCM buckets`() {
        assertTrue(DocumentaryAudioTools.extractWaveformPeaks(floatArrayOf(0.5f), buckets = 0).isEmpty())
        assertEquals(List(8) { 0f }, DocumentaryAudioTools.extractWaveformPeaks(FloatArray(0), buckets = 8))
        assertEquals(List(8) { 0f }, DocumentaryAudioTools.extractWaveformPeaks(FloatArray(64), buckets = 8))

        val samples = FloatArray(100) { idx ->
            when {
                idx < 25 -> 0.25f
                idx < 50 -> 0.5f
                idx < 75 -> -1.0f
                else -> 0.0f
            }
        }
        val peaks = DocumentaryAudioTools.extractWaveformPeaks(samples, buckets = 4)
        assertEquals(4, peaks.size)
        assertEquals(0.25f, peaks[0], 1e-4f)
        assertEquals(0.5f, peaks[1], 1e-4f)
        assertEquals(1.0f, peaks[2], 1e-4f)
        assertEquals(0.0f, peaks[3], 1e-4f)

        // Fewer samples than buckets still returns exact requested bucket count
        val upsampled = DocumentaryAudioTools.extractWaveformPeaks(floatArrayOf(0.2f, 0.4f), buckets = 8)
        assertEquals(8, upsampled.size)
        assertEquals(1.0f, upsampled.last(), 1e-4f)

        // Interleaved stereo PCM peak picks loudest channel per frame
        val stereo = ShortArray(16) { idx ->
            if (idx == 9) (-32768).toShort() else if (idx == 1) 16384 else 0
        }
        val stereoPeaks = DocumentaryAudioTools.extractWaveformPeaksFromPcm(stereo, channels = 2, buckets = 4)
        assertEquals(4, stereoPeaks.size)
        assertEquals(0.5f, stereoPeaks[0], 1e-2f)
        assertEquals(1.0f, stereoPeaks[2], 1e-2f)
    }

    @Test
    fun `computeEqualPowerCrossfade preserves constant power`() {
        val (out0, in0) = DocumentaryAudioTools.computeEqualPowerCrossfade(0f)
        assertEquals(1f, out0, 1e-4f)
        assertEquals(0f, in0, 1e-4f)

        val (outMid, inMid) = DocumentaryAudioTools.computeEqualPowerCrossfade(0.5f)
        assertEquals(0.7071f, outMid, 1e-3f)
        assertEquals(0.7071f, inMid, 1e-3f)
        assertEquals(1f, outMid * outMid + inMid * inMid, 1e-4f)

        val (out1, in1) = DocumentaryAudioTools.computeEqualPowerCrossfade(1f)
        assertEquals(0f, out1, 1e-4f)
        assertEquals(1f, in1, 1e-4f)

        // Equal-power fade envelope differs from linear midpoint (0.707 vs 0.5)
        val clip = TimelineClip(id = "f", track = TimelineTrack.AUDIO, fadeInAudio = 1.0, fadeOutAudio = 1.0)
        assertEquals(0.5, AudioMixMath.clipEnvelope(clip, 0.5, 4.0, equalPowerFades = false), 1e-3)
        assertEquals(0.7071, AudioMixMath.clipEnvelope(clip, 0.5, 4.0, equalPowerFades = true), 1e-3)
        assertEquals(0.7071, AudioMixMath.clipEnvelope(clip, 3.5, 4.0, equalPowerFades = true), 1e-3)
    }

    @Test
    fun `mixBlock applies per-track gain pan and auto-ducking`() {
        val sr = 1000
        val tone = AudioMixMath.DecodedPcm(ShortArray(sr * 4) { 10000 }, sampleRate = sr, channels = 1)
        val voAsset = MediaAsset(id = "vo", name = "vo.wav", kind = AssetKind.AUDIO, durationSec = 4.0)
        val musAsset = MediaAsset(id = "mus", name = "mus.wav", kind = AssetKind.AUDIO, durationSec = 4.0)
        val voClip = TimelineClip(id = "cVo", assetId = "vo", track = TimelineTrack.AUDIO, startAt = 1.0, trimIn = 0.0, trimOut = 2.0, volume = 100.0)
        val musClip = TimelineClip(id = "cMus", assetId = "mus", track = TimelineTrack.AUDIO2, startAt = 0.0, trimIn = 0.0, trimOut = 4.0, volume = 100.0)
        val assets = mapOf("vo" to voAsset, "mus" to musAsset)
        val decoded = mapOf("vo" to tone, "mus" to tone)
        val states = TimelineTrack.entries.associateWith { TrackState() }

        // Per-track gain + pan on AUDIO2 alone
        val halfGainOut = ShortArray(32)
        val fullGainOut = ShortArray(32)
        AudioMixMath.mixBlock(
            clips = listOf(ResolvedClip(musClip, 0.0, 4.0)),
            assetsById = assets,
            decodedByAssetId = decoded,
            trackStates = states,
            startTimelineSec = 0.5,
            frameCount = 16,
            outPcm = fullGainOut,
            sampleRate = sr
        )
        AudioMixMath.mixBlock(
            clips = listOf(ResolvedClip(musClip, 0.0, 4.0)),
            assetsById = assets,
            decodedByAssetId = decoded,
            trackStates = states,
            startTimelineSec = 0.5,
            frameCount = 16,
            outPcm = halfGainOut,
            sampleRate = sr,
            trackGains = mapOf(TimelineTrack.AUDIO2 to 0.5f),
            trackPans = mapOf(TimelineTrack.AUDIO2 to 1.0f) // hard right
        )
        assertTrue(abs(halfGainOut[0].toInt()) < 10)
        assertTrue(halfGainOut[1] > 0 && halfGainOut[1] < fullGainOut[1])

        // Auto-ducking reduces AUDIO2 inside VO window (1..3s) without ducking AUDIO VO itself
        val duckedMusicOut = ShortArray(32)
        val unduckedMusicOut = ShortArray(32)
        val bothClips = listOf(ResolvedClip(voClip, 1.0, 2.0), ResolvedClip(musClip, 0.0, 4.0))
        AudioMixMath.mixBlock(
            clips = listOf(ResolvedClip(musClip, 0.0, 4.0)),
            assetsById = assets,
            decodedByAssetId = decoded,
            trackStates = states,
            startTimelineSec = 2.0,
            frameCount = 16,
            outPcm = unduckedMusicOut,
            sampleRate = sr
        )
        AudioMixMath.mixBlock(
            clips = bothClips,
            assetsById = assets,
            decodedByAssetId = decoded,
            trackStates = states + (TimelineTrack.AUDIO to TrackState(muted = true)),
            startTimelineSec = 2.0,
            frameCount = 16,
            outPcm = duckedMusicOut,
            sampleRate = sr,
            duckingEnabled = true,
            duckAmountDb = -12f,
            duckFadeSec = 0.5f,
            voiceTrack = TimelineTrack.AUDIO
        )
        val expectedRatio = DocumentaryAudioTools.dbToLinear(-12f)
        val actualRatio = duckedMusicOut[0].toFloat() / unduckedMusicOut[0].toFloat()
        assertEquals(expectedRatio, actualRatio, 0.03f)

        // VO track itself is never ducked
        val voNormal = ShortArray(32)
        val voWithDuck = ShortArray(32)
        AudioMixMath.mixBlock(
            clips = listOf(ResolvedClip(voClip, 1.0, 2.0)),
            assetsById = assets,
            decodedByAssetId = decoded,
            trackStates = states,
            startTimelineSec = 2.0,
            frameCount = 16,
            outPcm = voNormal,
            sampleRate = sr
        )
        AudioMixMath.mixBlock(
            clips = listOf(ResolvedClip(voClip, 1.0, 2.0)),
            assetsById = assets,
            decodedByAssetId = decoded,
            trackStates = states,
            startTimelineSec = 2.0,
            frameCount = 16,
            outPcm = voWithDuck,
            sampleRate = sr,
            duckingEnabled = true,
            duckAmountDb = -12f,
            voiceTrack = TimelineTrack.AUDIO
        )
        assertEquals(voNormal[0], voWithDuck[0])
    }
}
