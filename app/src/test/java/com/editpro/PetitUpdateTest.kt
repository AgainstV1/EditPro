package com.editpro

import com.editpro.media.MediaEngine
import com.editpro.model.AssetKind
import com.editpro.model.MediaAsset
import com.editpro.model.ProjectSerializer
import com.editpro.model.ProjectSettings
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineMarker
import com.editpro.model.TimelineTrack
import com.editpro.project.ProjectThumbnailStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PetitUpdateTest {

    // --------------------------------------------------------- Thumbnails

    @Test
    fun `selectFirstVisualClip ignores audio and text and prefers earliest visual then lower track`() {
        val videoAsset = MediaAsset(id = "v1", name = "shot.mp4", kind = AssetKind.VIDEO, durationSec = 10.0)
        val imageAsset = MediaAsset(id = "i1", name = "still.png", kind = AssetKind.IMAGE, durationSec = 5.0)
        val audioAsset = MediaAsset(id = "a1", name = "music.wav", kind = AssetKind.AUDIO, durationSec = 20.0)
        val assets = listOf(videoAsset, imageAsset, audioAsset).associateBy { it.id }

        val clips = listOf(
            TimelineClip(id = "cAudio", assetId = "a1", track = TimelineTrack.AUDIO, startAt = 0.0, trimOut = 10.0),
            TimelineClip(id = "cText", assetId = null, track = TimelineTrack.TEXT, startAt = 0.0, trimOut = 4.0, text = "Title"),
            TimelineClip(id = "cV2Early", assetId = "i1", track = TimelineTrack.VIDEO2, startAt = 1.5, trimOut = 5.0),
            TimelineClip(id = "cV1Tie", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 1.5, trimOut = 6.0),
            TimelineClip(id = "cV1Later", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 8.0, trimOut = 4.0),
            TimelineClip(id = "cMissing", assetId = "does-not-exist", track = TimelineTrack.VIDEO, startAt = 0.0, trimOut = 5.0)
        )

        val chosen = ProjectThumbnailStore.selectFirstVisualClip(clips, assets)
        assertNotNull(chosen)
        assertEquals("cV1Tie", chosen!!.clip.id)
    }

    @Test
    fun `selectFirstVisualClip returns null when timeline has no backed visual clips`() {
        val audio = MediaAsset(id = "a1", name = "vo.wav", kind = AssetKind.AUDIO, durationSec = 8.0)
        val clips = listOf(
            TimelineClip(id = "c1", assetId = "a1", track = TimelineTrack.AUDIO, startAt = 0.0, trimOut = 8.0),
            TimelineClip(id = "c2", assetId = null, track = TimelineTrack.TEXT, startAt = 1.0, trimOut = 3.0)
        )
        assertNull(ProjectThumbnailStore.selectFirstVisualClip(clips, mapOf(audio.id to audio)))
    }

    @Test
    fun `centerCropSourceRect crops landscape and portrait sources to 16 by 9`() {
        // Ultra-wide 2160x720 -> crop width to 1280 centered at x=440
        assertArrayEquals(
            intArrayOf(440, 0, 1720, 720),
            ProjectThumbnailStore.centerCropSourceRect(srcW = 2160, srcH = 720, dstW = 480, dstH = 270)
        )
        // Portrait 1080x1920 -> crop height to 608 centered vertically
        assertArrayEquals(
            intArrayOf(0, 656, 1080, 1264),
            ProjectThumbnailStore.centerCropSourceRect(srcW = 1080, srcH = 1920, dstW = 480, dstH = 270)
        )
    }

    // --------------------------------------------------------- TimelineEngine (model/)

    @Test
    fun `clipDuration and sourceSpanDuration guard NaN and infinite values`() {
        val nanAsset = MediaAsset(id = "v1", name = "bad.mp4", kind = AssetKind.VIDEO, durationSec = Double.NaN)
        val clip = TimelineClip(
            id = "c1",
            assetId = "v1",
            startAt = 0.0,
            trimIn = Double.NaN,
            trimOut = Double.POSITIVE_INFINITY,
            speed = Double.NaN
        )
        val assets = mapOf(nanAsset.id to nanAsset)
        assertEquals(5.0, TimelineEngine.sourceSpanDuration(clip, assets), 1e-6)
        assertEquals(5.0, TimelineEngine.clipDuration(clip, assets), 1e-6)

        val validClip = clip.copy(trimIn = 1.0, trimOut = 5.0, speed = Double.NaN)
        assertEquals(4.0, TimelineEngine.clipDuration(validClip, assets), 1e-6)
    }

    @Test
    fun `activeVisualLayers uses half-open interval at exact cut boundaries`() {
        val asset = MediaAsset(id = "v1", name = "shot.mp4", kind = AssetKind.VIDEO, durationSec = 10.0)
        val assets = mapOf(asset.id to asset)
        val clipA = TimelineClip(id = "a", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 0.0, trimIn = 0.0, trimOut = 5.0)
        val clipB = TimelineClip(id = "b", assetId = "v1", track = TimelineTrack.VIDEO, startAt = 5.0, trimIn = 0.0, trimOut = 5.0)
        val resolved = TimelineEngine.starts(listOf(clipA, clipB), assets)

        // Exact cut boundary at 5.0s should only render incoming clip B
        val atCut = TimelineEngine.activeVisualLayers(resolved, 5.0, emptyMap())
        assertEquals(listOf("b"), atCut.map { it.clip.id })

        // Final frame at 10.0s with no successor stays visible
        val atEnd = TimelineEngine.activeVisualLayers(resolved, 10.0, emptyMap())
        assertEquals(listOf("b"), atEnd.map { it.clip.id })

        // NaN playhead is safely normalized to 0.0
        val atNaN = TimelineEngine.activeVisualLayers(resolved, Double.NaN, emptyMap())
        assertEquals(listOf("a"), atNaN.map { it.clip.id })
    }

    @Test
    fun `evalCubicBezier respects endpoints monotonicity and guards NaN controls`() {
        assertEquals(0.0, TimelineEngine.evalCubicBezier(0.0, 0.42, 0.0, 0.58, 1.0), 1e-4)
        assertEquals(1.0, TimelineEngine.evalCubicBezier(1.0, 0.42, 0.0, 0.58, 1.0), 1e-4)

        val mid = TimelineEngine.evalCubicBezier(0.5, 0.42, 0.0, 0.58, 1.0)
        assertEquals(0.5, mid, 1e-3)

        val clamped = TimelineEngine.evalCubicBezier(0.5, Double.NaN, Double.NaN, Double.POSITIVE_INFINITY, Double.NaN)
        assertTrue(clamped.isFinite())
        assertEquals(0.5, clamped, 1e-3)

        // Out-of-range x1/x2 clamped into [0, 1] remain finite
        val outOfRange = TimelineEngine.evalCubicBezier(0.3, -2.0, 0.0, 3.0, 1.0)
        assertTrue(outOfRange.isFinite())
    }

    // --------------------------------------------------------- ProjectSerializer (model/)

    @Test
    fun `deserializeProject preserves createdAt and durationGuess and clamps invalid numbers`() {
        val asset = MediaAsset(
            id = "a1",
            name = "clip.mp4",
            kind = AssetKind.VIDEO,
            durationSec = 12.0,
            durationGuess = true
        )
        val clip = TimelineClip(id = "c1", assetId = "a1", track = TimelineTrack.VIDEO, startAt = 0.0, trimIn = 1.0, trimOut = 6.0)
        val json = ProjectSerializer.serializeProject(
            name = "RoundTrip",
            settings = ProjectSettings(width = 1920, height = 1080, fps = 30),
            clips = listOf(clip),
            markers = listOf(TimelineMarker(time = 2.5, label = "Beat")),
            assets = listOf(asset)
        )
        val roundTripped = ProjectSerializer.deserializeProject(json)
        assertEquals("RoundTrip", roundTripped.name)
        assertTrue(roundTripped.assets.single().durationGuess)

        val customTimestamp = "2026-01-15T12:34:56Z"
        val mutated = org.json.JSONObject(json)
        mutated.put("createdAt", customTimestamp)
        val clipObj = mutated.getJSONArray("clips").getJSONObject(0)
        clipObj.put("startAt", -5.0)
        clipObj.put("speed", 99.0)
        clipObj.put("opacity", 250.0)
        clipObj.put("audioPan", -300.0)
        clipObj.put("transitionDuration", 0.0)
        val parsed = ProjectSerializer.deserializeProject(mutated.toString())
        assertEquals(customTimestamp, parsed.createdAt)
        val c = parsed.clips.single()
        assertEquals(0.0, c.startAt, 1e-6)
        assertEquals(4.0, c.speed, 1e-6)
        assertEquals(100.0, c.opacity, 1e-6)
        assertEquals(-100.0, c.audioPan, 1e-6)
        assertEquals(0.05, c.transitionDuration, 1e-6)
    }

    // --------------------------------------------------------- MediaEngine.parseWavInfo (media/)

    private fun buildTestWav(
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int,
        numFrames: Int,
        extraChunks: List<Pair<String, ByteArray>> = emptyList()
    ): ByteArray {
        val dataBytes = ByteArray(numFrames * channels * (bitsPerSample / 8))
        val fmtPayload = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(1) // PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(sampleRate * channels * (bitsPerSample / 8))
            putShort((channels * (bitsPerSample / 8)).toShort())
            putShort(bitsPerSample.toShort())
        }.array()

        val body = ByteArrayOutputStream()
        body.write("WAVE".toByteArray(Charsets.US_ASCII))
        fun writeChunk(id: String, payload: ByteArray) {
            body.write(id.toByteArray(Charsets.US_ASCII))
            body.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(payload.size).array())
            body.write(payload)
            if ((payload.size and 1) != 0) body.write(0)
        }
        writeChunk("fmt ", fmtPayload)
        for ((id, payload) in extraChunks) writeChunk(id, payload)
        writeChunk("data", dataBytes)

        val bodyBytes = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(bodyBytes.size).array())
        out.write(bodyBytes)
        return out.toByteArray()
    }

    @Test
    fun `parseWavInfo parses canonical 44-byte mono WAV`() {
        val wav = buildTestWav(sampleRate = 44100, channels = 1, bitsPerSample = 16, numFrames = 100)
        val info = MediaEngine.parseWavInfo(wav)
        assertNotNull(info)
        assertEquals(44100, info!!.sampleRate)
        assertEquals(1, info.channels)
        assertEquals(16, info.bitsPerSample)
        assertEquals(44, info.dataOffset)
        assertEquals(200, info.dataSize)
        assertEquals(100, info.totalFrames)
    }

    @Test
    fun `parseWavInfo skips odd-sized LIST chunk and computes stereo frame layout`() {
        val metadata = "INFOtitle!".toByteArray(Charsets.US_ASCII) + byteArrayOf('x'.code.toByte()) // 11 bytes (odd, padded to 12)
        val wav = buildTestWav(
            sampleRate = 48000,
            channels = 2,
            bitsPerSample = 16,
            numFrames = 250,
            extraChunks = listOf("LIST" to metadata)
        )
        val info = MediaEngine.parseWavInfo(wav)
        assertNotNull(info)
        assertEquals(48000, info!!.sampleRate)
        assertEquals(2, info.channels)
        assertEquals(4, info.frameSize)
        // 44 canonical + 8 (LIST header) + 12 (11 + 1 pad) = 64
        assertEquals(64, info.dataOffset)
        assertEquals(1000, info.dataSize)
        assertEquals(250, info.totalFrames)
    }
}
