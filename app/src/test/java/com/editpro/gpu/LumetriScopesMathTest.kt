package com.editpro.gpu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LumetriScopesMathTest {

    @Test
    fun `empty or mismatched input returns empty scope data`() {
        val empty = LumetriScopesMath.analyzeArgb(IntArray(0), 0, 0)
        assertEquals(0, empty.avgLumaPct)
        assertEquals(0, empty.clippedHighlightsPct)
        assertEquals(0, empty.crushedShadowsPct)

        val bad = LumetriScopesMath.analyzeArgb(IntArray(4), 10, 10)
        assertEquals(LumetriScopesMath.ScopeData.EMPTY, bad)
    }

    @Test
    fun `solid black and white frames report crushed and clipped extremes accurately`() {
        val black = IntArray(16 * 9) { 0xFF000000.toInt() }
        val bScope = LumetriScopesMath.analyzeArgb(black, 16, 9)
        assertEquals(0, bScope.avgLumaPct)
        assertEquals(100, bScope.crushedShadowsPct)
        assertEquals(0, bScope.clippedHighlightsPct)
        assertEquals(1f, bScope.histLuma[0], 1e-4f)

        val white = IntArray(16 * 9) { 0xFFFFFFFF.toInt() }
        val wScope = LumetriScopesMath.analyzeArgb(white, 16, 9)
        assertEquals(100, wScope.avgLumaPct)
        assertEquals(100, wScope.clippedHighlightsPct)
        assertEquals(0, wScope.crushedShadowsPct)
        assertEquals(1f, wScope.histLuma[LumetriScopesMath.HISTOGRAM_BINS - 1], 1e-4f)
    }

    @Test
    fun `split red left and blue right frame separates RGB parade columns`() {
        val w = 48
        val h = 16
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < w / 2) 0xFFFF0000.toInt() else 0xFF0000FF.toInt()
        }
        val scope = LumetriScopesMath.analyzeArgb(pixels, w, h)
        val rows = LumetriScopesMath.WAVEFORM_ROWS
        val topRow = rows - 1
        // Left column (col 2): red high, blue low
        assertTrue(scope.paradeR[2 * rows + topRow] > 0.5f)
        assertEquals(0f, scope.paradeB[2 * rows + topRow], 1e-4f)
        // Right column (col 40): blue high, red low
        assertTrue(scope.paradeB[40 * rows + topRow] > 0.5f)
        assertEquals(0f, scope.paradeR[40 * rows + topRow], 1e-4f)
    }
}
