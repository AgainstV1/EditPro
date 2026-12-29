package com.editpro

import com.editpro.ai.AiModels
import com.editpro.ai.AiTask
import com.editpro.model.ProjectSerializer
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NettoyageTest {

    @Test
    fun inferTaskFromFileName_autoDetectsKnownModelsAndFlagsAmbiguous() {
        assertEquals(AiTask.FACE, AiModels.inferTaskFromFileName("blaze_face_short_range.tflite"))
        assertEquals(AiTask.FACE, AiModels.inferTaskFromFileName("face_detector.task"))

        assertEquals(AiTask.BACKGROUND, AiModels.inferTaskFromFileName("u2netp.onnx"))
        assertEquals(AiTask.BACKGROUND, AiModels.inferTaskFromFileName("silueta.onnx"))
        assertEquals(AiTask.BACKGROUND, AiModels.inferTaskFromFileName("rmbg-1.4.onnx"))
        assertEquals(AiTask.BACKGROUND, AiModels.inferTaskFromFileName("isnet-general-use.onnx"))

        assertEquals(AiTask.TRANSCRIBE, AiModels.inferTaskFromFileName("ggml-tiny.en.bin"))
        assertEquals(AiTask.TRANSCRIBE, AiModels.inferTaskFromFileName("ggml-base.bin"))

        assertEquals(AiTask.DENOISE, AiModels.inferTaskFromFileName("nsnet2_fp32.onnx"))
        assertEquals(AiTask.DENOISE, AiModels.inferTaskFromFileName("dtln_denoise.onnx"))
        assertEquals(AiTask.DENOISE, AiModels.inferTaskFromFileName("rnnoise_weights.bin"))

        assertNull(AiModels.inferTaskFromFileName("custom_model.onnx"))
        assertNull(AiModels.inferTaskFromFileName("model.pt"))
        assertNull(AiModels.inferTaskFromFileName("ggml-tiny-q5_1.bin"))
    }

    @Test
    fun clampCrop_boundsEdgesAndPreventsCollapse() {
        val normal = TimelineEngine.clampCrop(10.0, 5.0, 15.0, 20.0)
        assertEquals(10.0, normal[0], 0.0001)
        assertEquals(5.0, normal[1], 0.0001)
        assertEquals(15.0, normal[2], 0.0001)
        assertEquals(20.0, normal[3], 0.0001)

        val clamped = TimelineEngine.clampCrop(49.0, -5.0, 60.0, Double.NaN)
        assertEquals(49.0, clamped[0], 0.0001)
        assertEquals(0.0, clamped[1], 0.0001)
        assertEquals(46.0, clamped[2], 0.0001) // 95 - 49
        assertEquals(0.0, clamped[3], 0.0001)
    }

    @Test
    fun projectSerializer_roundTripsCropFieldsAndDefaultsLegacyClips() {
        val cropped = TimelineClip(
            id = "c1",
            assetId = "a1",
            track = TimelineTrack.VIDEO,
            startAt = 0.0,
            trimIn = 0.0,
            trimOut = 4.0,
            cropLeft = 12.5,
            cropTop = 8.0,
            cropRight = 10.0,
            cropBottom = 15.0,
            label = "Cropped"
        )
        val obj = ProjectSerializer.clipToJson(cropped)
        val out = ProjectSerializer.jsonToClip(obj)
        assertEquals(12.5, out.cropLeft, 0.001)
        assertEquals(8.0, out.cropTop, 0.001)
        assertEquals(10.0, out.cropRight, 0.001)
        assertEquals(15.0, out.cropBottom, 0.001)

        // Legacy JSON with no crop fields should default cleanly to 0.0
        obj.remove("cropLeft")
        obj.remove("cropTop")
        obj.remove("cropRight")
        obj.remove("cropBottom")
        val legacy = ProjectSerializer.jsonToClip(obj)
        assertEquals(0.0, legacy.cropLeft, 0.001)
        assertEquals(0.0, legacy.cropTop, 0.001)
        assertEquals(0.0, legacy.cropRight, 0.001)
        assertEquals(0.0, legacy.cropBottom, 0.001)
    }
}
