package com.editpro

import com.editpro.ai.AiModels
import com.editpro.ai.AiTask
import com.editpro.ai.ModelSource
import com.editpro.ai.SpectralDenoiser
import com.editpro.ai.TranscriptSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class LocalAiUpdateTest {

    @Test
    fun versionDisplay_releaseTagOverridesRunNumber() {
        assertEquals("v0.4.0", AiModels.formatVersionDisplay("0.3.0", 42, "v0.4.0"))
        assertEquals("v0.3.0 · run #42", AiModels.formatVersionDisplay("0.3.0", 42, null))
        assertEquals("v0.3.0 · run #42", AiModels.formatVersionDisplay("0.3.0", 42, "   "))
        assertEquals("v0.3.0 · dev", AiModels.formatVersionDisplay("0.3.0", null, ""))
    }

    @Test
    fun formatModelSize_formatsBytesKbMbGb() {
        assertEquals("Size TBD", AiModels.formatModelSize(null))
        assertEquals("Size TBD", AiModels.formatModelSize(0L))
        assertEquals("512 B", AiModels.formatModelSize(512L))
        assertEquals("225 KB", AiModels.formatModelSize(230_000L))
        assertEquals("4.4 MB", AiModels.formatModelSize(4_574_861L))
        assertEquals("74 MB", AiModels.formatModelSize(77_704_715L))
        assertEquals("1.50 GB", AiModels.formatModelSize((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun isCompatibleModelFile_filtersByTaskAndFormat() {
        assertTrue(AiModels.isCompatibleModelFile("blaze_face_short_range.tflite", AiTask.FACE))
        assertTrue(AiModels.isCompatibleModelFile("face_detector.task", AiTask.FACE))
        assertFalse(AiModels.isCompatibleModelFile("model.onnx", AiTask.FACE))

        assertTrue(AiModels.isCompatibleModelFile("u2netp.onnx", AiTask.BACKGROUND))
        assertFalse(AiModels.isCompatibleModelFile("u2netp.pt", AiTask.BACKGROUND))

        assertTrue(AiModels.isCompatibleModelFile("ggml-tiny.en.bin", AiTask.TRANSCRIBE))
        assertTrue(AiModels.isCompatibleModelFile("ggml-base.bin", AiTask.TRANSCRIBE))
        assertFalse(AiModels.isCompatibleModelFile("ggml-tiny-q5_1.bin", AiTask.TRANSCRIBE))
        assertFalse(AiModels.isCompatibleModelFile("ggml-tiny-encoder.mlmodelc.zip", AiTask.TRANSCRIBE))

        assertTrue(AiModels.isCompatibleModelFile("nsnet2.onnx", AiTask.DENOISE))
        assertTrue(AiModels.isCompatibleModelFile("rnnoise_weights.bin", AiTask.DENOISE))
        assertFalse(AiModels.isCompatibleModelFile("random.bin", AiTask.DENOISE))
    }

    @Test
    fun parseHuggingFaceSearchJson_skipsGatedAndFiltersExtensions() {
        val json = """
            [
              {
                "id": "edgetools/u2netp",
                "gated": false,
                "siblings": [
                  { "rfilename": "README.md" },
                  { "rfilename": "u2netp.onnx", "size": 4574861 },
                  { "rfilename": "weights.safetensors", "size": 9000000 }
                ]
              },
              {
                "id": "private/gated-seg",
                "gated": "manual",
                "siblings": [
                  { "rfilename": "model.onnx", "size": 12345 }
                ]
              }
            ]
        """.trimIndent()
        val parsed = AiModels.parseHuggingFaceSearchJson(json, AiTask.BACKGROUND)
        assertEquals(1, parsed.size)
        assertEquals("u2netp.onnx", parsed[0].fileName)
        assertEquals(4_574_861L, parsed[0].sizeBytes)
        assertEquals(ModelSource.HUGGING_FACE, parsed[0].source)
        assertTrue(parsed[0].downloadUrl.startsWith("https://huggingface.co/edgetools/u2netp/resolve/main/"))
    }

    @Test
    fun parseGitHubApis_extractReposAndCompatibleReleaseAssets() {
        val searchJson = """
            {
              "items": [
                { "full_name": "danielgatis/rembg" },
                { "full_name": "invalid-slug" }
              ]
            }
        """.trimIndent()
        assertEquals(listOf("danielgatis/rembg"), AiModels.parseGitHubRepoSearchJson(searchJson))

        val releaseJson = """
            [
              {
                "assets": [
                  {
                    "name": "silueta.onnx",
                    "size": 44160000,
                    "browser_download_url": "https://github.com/danielgatis/rembg/releases/download/v0.0.0/silueta.onnx"
                  },
                  {
                    "name": "insecure.onnx",
                    "size": 1000,
                    "browser_download_url": "http://example.com/insecure.onnx"
                  },
                  {
                    "name": "source.zip",
                    "size": 5000,
                    "browser_download_url": "https://github.com/danielgatis/rembg/releases/download/v0.0.0/source.zip"
                  }
                ]
              }
            ]
        """.trimIndent()
        val assets = AiModels.parseGitHubReleasesJson(releaseJson, "danielgatis/rembg", AiTask.BACKGROUND)
        assertEquals(1, assets.size)
        assertEquals("silueta.onnx", assets[0].fileName)
        assertEquals(44_160_000L, assets[0].sizeBytes)
        assertEquals(ModelSource.GITHUB, assets[0].source)
    }

    @Test
    fun segmentsToSrt_andMaskNormalization_andFacePick() {
        val srt = AiModels.segmentsToSrt(
            listOf(
                TranscriptSegment(0L, 1_500L, "Hello world"),
                TranscriptSegment(2_000L, 2_050L, "  Second line  "),
                TranscriptSegment(3_000L, 4_000L, "   ")
            )
        )
        assertTrue(srt.contains("1\n00:00:00,000 --> 00:00:01,500\nHello world"))
        assertTrue(srt.contains("2\n00:00:02,000 --> 00:00:02,250\nSecond line"))
        assertFalse(srt.contains("3\n"))

        val norm = AiModels.minMaxNormalizeMask(floatArrayOf(2f, 4f, 6f, Float.NaN))
        assertEquals(0f, norm[0], 0.001f)
        assertEquals(0.5f, norm[1], 0.001f)
        assertEquals(1f, norm[2], 0.001f)
        assertEquals(0f, norm[3], 0.001f)

        val biggest = AiModels.pickLargestFaceBox(
            listOf(
                floatArrayOf(0.1f, 0.1f, 0.2f, 0.2f),
                floatArrayOf(0.2f, 0.1f, 0.7f, 0.8f),
                floatArrayOf(0.8f, 0.8f, 0.7f, 0.7f) // invalid
            )
        )
        assertNotNull(biggest)
        assertEquals(0.2f, biggest!![0], 0.001f)
    }

    @Test
    fun spectralDenoiser_reducesStationaryNoiseFloorWhileKeepingTone() {
        val sr = 16_000
        val total = sr * 2 // 1s noise, 1s tone + noise
        val rng = Random(42)
        val input = ShortArray(total) { i ->
            val noise = (rng.nextDouble() - 0.5) * 1800.0
            val tone = if (i >= sr) sin(2.0 * PI * 440.0 * i / sr) * 9000.0 else 0.0
            (noise + tone).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        val denoised = SpectralDenoiser.denoise(input, sampleRate = sr, mix = 0.9f)
        val noiseBefore = SpectralDenoiser.rms(input, 2000, 14000)
        val noiseAfter = SpectralDenoiser.rms(denoised, 2000, 14000)
        val toneAfter = SpectralDenoiser.rms(denoised, sr + 2000, total - 2000)

        assertTrue("Expected noise RMS to drop ($noiseAfter vs $noiseBefore)", noiseAfter < noiseBefore * 0.65)
        assertTrue("Expected speech/tone energy to be preserved ($toneAfter vs $noiseAfter)", toneAfter > noiseAfter * 3.0)
    }

    @Test
    fun starterCatalog_coversAllFourTasksWithHttpsUrls() {
        for (task in AiTask.entries) {
            val entries = AiModels.starterModels.filter { it.task == task }
            assertTrue("Expected starter model(s) for $task", entries.isNotEmpty())
            assertTrue(entries.all { it.downloadUrl.startsWith("https://") })
            assertTrue(entries.all { AiModels.isCompatibleModelFile(it.fileName, task) })
        }
    }
}
