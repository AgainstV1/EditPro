package com.editpro

import com.editpro.audio.AudioMixMath
import com.editpro.gpu.OesVideoMath
import com.editpro.gpu.YuvConverter
import com.editpro.model.AssetKind
import com.editpro.model.MediaAsset
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import com.editpro.viewmodel.EditorUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class StableProTest {

    @Test
    fun `yuvToArgb converts neutral black grey and white accurately`() {
        val black = YuvConverter.yuvToArgb(0, 128, 128)
        assertEquals(0xFF000000.toInt(), black)

        val white = YuvConverter.yuvToArgb(255, 128, 128)
        assertEquals(0xFFFFFFFF.toInt(), white)

        val midGrey = YuvConverter.yuvToArgb(128, 128, 128)
        assertEquals(0xFF808080.toInt(), midGrey)
    }

    @Test
    fun `yuvToArgb clamps out-of-range chroma safely with opaque alpha`() {
        val highR = YuvConverter.yuvToArgb(255, 0, 255)
        assertEquals(0xFF, (highR ushr 24) and 0xFF)
        assertEquals(255, (highR ushr 16) and 0xFF)

        val highB = YuvConverter.yuvToArgb(0, 255, 0)
        assertEquals(0xFF, (highB ushr 24) and 0xFF)
        assertEquals(0, (highB ushr 16) and 0xFF)
    }

    @Test
    fun `scaledDimensions preserves aspect ratio and never upscales`() {
        assertEquals(1280 to 720, YuvConverter.scaledDimensions(3840, 2160, 1280))
        assertEquals(640 to 360, YuvConverter.scaledDimensions(1920, 1080, 640))
        assertEquals(800 to 600, YuvConverter.scaledDimensions(800, 600, 1280))
        assertEquals(1 to 1, YuvConverter.scaledDimensions(0, 0, 640))
    }

    @Test
    fun `DecodedPcm tracks sliding window range accurately`() {
        val sr = 44_100
        val pcm = ShortArray(sr * 2 * 10) // 10s stereo
        val window = AudioMixMath.DecodedPcm(pcm, sampleRate = sr, channels = 2, startSec = 180.0)
        assertEquals(10.0, window.durationSec, 1e-6)
        assertEquals(190.0, window.endSec, 1e-6)
        assertFalse(window.covers(179.9))
        assertTrue(window.covers(180.0))
        assertTrue(window.covers(185.5))
        assertFalse(window.covers(190.0))
    }

    @Test
    fun `mixBlock mixes windowed PCM deep inside an 8 minute clip using scratch buffers`() {
        val sr = 44_100
        val frames = 1024
        val pcm = ShortArray(frames * 2) { idx -> if (idx % 2 == 0) 16_000 else -16_000 }
        val window = AudioMixMath.DecodedPcm(pcm, sampleRate = sr, channels = 2, startSec = 300.0)
        val asset = MediaAsset(
            id = "long-video",
            name = "eight-min.mp4",
            mimeType = "video/mp4",
            kind = AssetKind.VIDEO,
            sizeBytes = 500_000_000L,
            durationSec = 480.0,
            localPath = "/tmp/eight-min.mp4"
        )
        val clip = TimelineClip(
            id = "c1",
            assetId = asset.id,
            track = TimelineTrack.VIDEO,
            startAt = 0.0,
            trimIn = 0.0,
            trimOut = 480.0,
            label = "Long Clip"
        )
        val rc = ResolvedClip(clip = clip, start = 0.0, duration = 480.0)
        val out = ShortArray(frames * 2)
        val scratchL = FloatArray(frames) { 99f } // dirty buffer must be zeroed
        val scratchR = FloatArray(frames) { -99f }

        // Inside the window at 5:00 (300.0s)
        val mixedInside = AudioMixMath.mixBlock(
            clips = listOf(rc),
            assetsById = mapOf(asset.id to asset),
            decodedByAssetId = mapOf(asset.id to window),
            trackStates = mapOf(TimelineTrack.VIDEO to TrackState()),
            startTimelineSec = 300.0,
            frameCount = frames,
            outPcm = out,
            sampleRate = sr,
            scratchL = scratchL,
            scratchR = scratchR
        )
        assertTrue(mixedInside)
        assertTrue(abs(out[0].toInt()) > 10_000)

        // Before the window at 1:00 (60.0s) must stay silent
        val mixedOutside = AudioMixMath.mixBlock(
            clips = listOf(rc),
            assetsById = mapOf(asset.id to asset),
            decodedByAssetId = mapOf(asset.id to window),
            trackStates = mapOf(TimelineTrack.VIDEO to TrackState()),
            startTimelineSec = 60.0,
            frameCount = frames,
            outPcm = out,
            sampleRate = sr,
            scratchL = scratchL,
            scratchR = scratchR
        )
        assertFalse(mixedOutside)
        assertEquals(0, out[0].toInt())
    }

    @Test
    fun `EditorUiState memoizes assetsById and resolvedClips per instance`() {
        val asset = MediaAsset(
            id = "a1",
            name = "clip.mp4",
            mimeType = "video/mp4",
            kind = AssetKind.VIDEO,
            sizeBytes = 1000L,
            durationSec = 480.0
        )
        val clip = TimelineClip(
            id = "c1",
            assetId = "a1",
            track = TimelineTrack.VIDEO,
            startAt = 0.0,
            trimIn = 0.0,
            trimOut = 480.0,
            label = "Clip"
        )
        val state = EditorUiState(assets = listOf(asset), clips = listOf(clip))
        assertSame(state.assetsById, state.assetsById)
        assertSame(state.resolvedClips, state.resolvedClips)
        assertEquals(480.0, state.resolvedClips.first().duration, 1e-6)
    }

    @Test
    fun `composeOesTexMatrix flips top-down UVs for SurfaceTexture`() {
        val identity = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )
        val out = FloatArray(16)
        OesVideoMath.composeOesTexMatrix(identity, out)

        // (u=0, v=0) top-left -> (0, 1)
        val u0 = out[0] * 0f + out[4] * 0f + out[12]
        val v0 = out[1] * 0f + out[5] * 0f + out[13]
        assertEquals(0f, u0, 1e-5f)
        assertEquals(1f, v0, 1e-5f)

        // (u=1, v=1) bottom-right -> (1, 0)
        val u1 = out[0] * 1f + out[4] * 1f + out[12]
        val v1 = out[1] * 1f + out[5] * 1f + out[13]
        assertEquals(1f, u1, 1e-5f)
        assertEquals(0f, v1, 1e-5f)
    }

    @Test
    fun `decideSeekAction streams forward without seeking and seeks on jumps`() {
        // First frame seeks immediately
        assertEquals(
            OesVideoMath.SeekAction.FAST_SYNC_SEEK,
            OesVideoMath.decideSeekAction(100_000L, Long.MIN_VALUE, isPlaying = true, playbackRate = 1.0)
        )
        assertEquals(
            OesVideoMath.SeekAction.PRECISE_SEEK,
            OesVideoMath.decideSeekAction(100_000L, Long.MIN_VALUE, isPlaying = false, playbackRate = 1.0)
        )
        // Normal forward playback stays sequential (no seek thrash!)
        assertEquals(
            OesVideoMath.SeekAction.NONE,
            OesVideoMath.decideSeekAction(300_000L, 266_000L, isPlaying = true, playbackRate = 1.0)
        )
        // Large forward or backward jump seeks immediately
        assertEquals(
            OesVideoMath.SeekAction.FAST_SYNC_SEEK,
            OesVideoMath.decideSeekAction(300_000_000L, 266_000L, isPlaying = true, playbackRate = 1.0)
        )
        assertEquals(
            OesVideoMath.SeekAction.FAST_SYNC_SEEK,
            OesVideoMath.decideSeekAction(100_000L, 500_000L, isPlaying = true, playbackRate = 1.0)
        )
    }

    @Test
    fun `shouldDropFrame and waitDelayMs pace playback smoothly`() {
        // Frame 100ms behind target during forward play is dropped to catch up
        assertTrue(OesVideoMath.shouldDropFrame(1_000_000L, 1_100_000L, isPlaying = true, playbackRate = 1.0))
        // Frame slightly behind (20ms) is rendered normally
        assertFalse(OesVideoMath.shouldDropFrame(1_080_000L, 1_100_000L, isPlaying = true, playbackRate = 1.0))
        // Frame 16ms ahead waits ~16ms (clamped to <= 25ms)
        assertEquals(16L, OesVideoMath.waitDelayMs(1_016_000L, 1_000_000L, isPlaying = true, playbackRate = 1.0))
        assertEquals(25L, OesVideoMath.waitDelayMs(2_000_000L, 1_000_000L, isPlaying = true, playbackRate = 1.0))
        assertEquals(0L, OesVideoMath.waitDelayMs(1_016_000L, 1_000_000L, isPlaying = false, playbackRate = 1.0))
    }
}
