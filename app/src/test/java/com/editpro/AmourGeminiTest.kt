package com.editpro

import com.editpro.gpu.GpuMath
import com.editpro.ui.PremiereCommand
import com.editpro.ui.PremiereTool
import com.editpro.ui.PremiereWorkspace
import com.editpro.ui.isFinishTextEditKey
import com.editpro.ui.mapPremiereShortcut
import com.editpro.ui.resolveActiveToolAfterCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmourGeminiTest {

    @Test
    fun containFitScale_preservesAspectForSquareAndPortraitImagesOn16x9() {
        val (sqX, sqY) = GpuMath.containFitScale(srcW = 500, srcH = 500, dstW = 1600, dstH = 900)
        assertEquals(900f / 1600f, sqX, 0.0005f)
        assertEquals(1f, sqY, 0.0005f)

        val (ptX, ptY) = GpuMath.containFitScale(srcW = 400, srcH = 800, dstW = 1600, dstH = 900)
        // Rendered pixel aspect: (1600 * ptX) / (900 * ptY) == 0.5
        assertEquals(0.5f, (1600f * ptX) / (900f * ptY), 0.0005f)
        assertEquals(1f, ptY, 0.0005f)
    }

    @Test
    fun containFitScale_preservesAspectForWideBannerAndMatchesSameAspect() {
        val (wX, wY) = GpuMath.containFitScale(srcW = 2000, srcH = 500, dstW = 1600, dstH = 900)
        assertEquals(1f, wX, 0.0005f)
        assertEquals(4f, (1600f * wX) / (900f * wY), 0.0005f)

        val (sameX, sameY) = GpuMath.containFitScale(srcW = 1920, srcH = 1080, dstW = 1280, dstH = 720)
        assertEquals(1f, sameX, 0.0005f)
        assertEquals(1f, sameY, 0.0005f)

        val (badX, badY) = GpuMath.containFitScale(srcW = 0, srcH = 100, dstW = 1280, dstH = 720)
        assertEquals(1f, badX, 0.0005f)
        assertEquals(1f, badY, 0.0005f)
    }

    @Test
    fun typeTool_autoReturnsToSelectionUnlessAltHeld() {
        assertEquals(
            PremiereCommand.SelectTool(PremiereTool.TYPE, sticky = false),
            mapPremiereShortcut("t")
        )
        assertEquals(
            PremiereTool.SELECTION,
            resolveActiveToolAfterCommand(PremiereTool.TYPE, sticky = false)
        )

        assertEquals(
            PremiereCommand.SelectTool(PremiereTool.TYPE, sticky = true),
            mapPremiereShortcut("t", alt = true)
        )
        assertEquals(
            PremiereTool.TYPE,
            resolveActiveToolAfterCommand(PremiereTool.TYPE, sticky = true)
        )
    }

    @Test
    fun altToolShortcuts_stickWithoutBreakingExistingAltBindings() {
        assertEquals(
            PremiereCommand.SelectTool(PremiereTool.RAZOR, sticky = true),
            mapPremiereShortcut("c", alt = true)
        )
        assertEquals(
            PremiereTool.RAZOR,
            resolveActiveToolAfterCommand(PremiereTool.RAZOR, sticky = false)
        )
        assertEquals(PremiereCommand.ToggleSnap, mapPremiereShortcut("s", alt = true))
        assertEquals(PremiereCommand.ToggleKeyframe, mapPremiereShortcut("k", alt = true))
        assertEquals(PremiereCommand.JCut, mapPremiereShortcut("j", alt = true))
        assertEquals(PremiereCommand.LCut, mapPremiereShortcut("l", alt = true))
        assertEquals(
            PremiereCommand.SelectWorkspace(PremiereWorkspace.EDITING),
            mapPremiereShortcut("1", alt = true)
        )
        assertNull(mapPremiereShortcut("t", alt = true, shift = true))
    }

    @Test
    fun finishTextEditKey_handlesShiftEnterAndEscapeOnly() {
        assertTrue(isFinishTextEditKey("enter", shift = true))
        assertTrue(isFinishTextEditKey("Enter", shift = true))
        assertTrue(isFinishTextEditKey("escape", shift = false))
        assertFalse(isFinishTextEditKey("enter", shift = false))
        assertFalse(isFinishTextEditKey("enter", shift = true, ctrl = true))
        assertFalse(isFinishTextEditKey("enter", shift = true, alt = true))
        assertFalse(isFinishTextEditKey("escape", shift = false, ctrl = true))
        assertFalse(isFinishTextEditKey("t", shift = true))

        assertNull(mapPremiereShortcut("t", textFieldFocused = true))
        assertEquals(
            PremiereCommand.SaveProject,
            mapPremiereShortcut("s", ctrl = true, textFieldFocused = true)
        )
    }
}
