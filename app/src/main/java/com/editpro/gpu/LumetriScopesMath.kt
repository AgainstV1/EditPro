package com.editpro.gpu

import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin video scope analyzer computing real **Histogram**, **Luma Waveform**,
 * and **RGB Parade** data from packed ARGB_8888 pixels.
 *
 * Kept free of `android.*` imports so scope calculations are unit-testable on the JVM.
 */
object LumetriScopesMath {

    const val HISTOGRAM_BINS = 64
    const val WAVEFORM_COLS = 48
    const val WAVEFORM_ROWS = 24

    data class ScopeData(
        val histR: FloatArray,
        val histG: FloatArray,
        val histB: FloatArray,
        val histLuma: FloatArray,
        /** Row-major `[WAVEFORM_COLS * WAVEFORM_ROWS]` normalized intensity `0f..1f` (row 0 = shadows, top = highlights). */
        val lumaWaveform: FloatArray,
        /** Per-channel `[WAVEFORM_COLS * WAVEFORM_ROWS]` normalized intensity `0f..1f`. */
        val paradeR: FloatArray,
        val paradeG: FloatArray,
        val paradeB: FloatArray,
        val avgLumaPct: Int,
        val clippedHighlightsPct: Int,
        val crushedShadowsPct: Int
    ) {
        companion object {
            val EMPTY = ScopeData(
                histR = FloatArray(HISTOGRAM_BINS),
                histG = FloatArray(HISTOGRAM_BINS),
                histB = FloatArray(HISTOGRAM_BINS),
                histLuma = FloatArray(HISTOGRAM_BINS),
                lumaWaveform = FloatArray(WAVEFORM_COLS * WAVEFORM_ROWS),
                paradeR = FloatArray(WAVEFORM_COLS * WAVEFORM_ROWS),
                paradeG = FloatArray(WAVEFORM_COLS * WAVEFORM_ROWS),
                paradeB = FloatArray(WAVEFORM_COLS * WAVEFORM_ROWS),
                avgLumaPct = 0,
                clippedHighlightsPct = 0,
                crushedShadowsPct = 0
            )
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ScopeData) return false
            return avgLumaPct == other.avgLumaPct &&
                clippedHighlightsPct == other.clippedHighlightsPct &&
                crushedShadowsPct == other.crushedShadowsPct &&
                histLuma.contentEquals(other.histLuma)
        }

        override fun hashCode(): Int =
            31 * (31 * avgLumaPct + clippedHighlightsPct) + histLuma.contentHashCode()
    }

    /**
     * Analyzes packed ARGB_8888 pixels (`0xAARRGGBB`) into normalized scope buffers.
     *
     * Fast single-pass implementation designed for small preview thumbnails (e.g. 96x54).
     */
    fun analyzeArgb(pixels: IntArray, width: Int, height: Int): ScopeData {
        if (pixels.isEmpty() || width <= 0 || height <= 0 || pixels.size < width * height) {
            return ScopeData.EMPTY
        }

        val hR = IntArray(HISTOGRAM_BINS)
        val hG = IntArray(HISTOGRAM_BINS)
        val hB = IntArray(HISTOGRAM_BINS)
        val hY = IntArray(HISTOGRAM_BINS)

        val wf = IntArray(WAVEFORM_COLS * WAVEFORM_ROWS)
        val pR = IntArray(WAVEFORM_COLS * WAVEFORM_ROWS)
        val pG = IntArray(WAVEFORM_COLS * WAVEFORM_ROWS)
        val pB = IntArray(WAVEFORM_COLS * WAVEFORM_ROWS)

        val stepX = max(1, width / 96)
        val stepY = max(1, height / 54)

        var totalSamples = 0
        var lumaSum = 0L
        var clipped = 0
        var crushed = 0

        var y = 0
        while (y < height) {
            val rowOff = y * width
            var x = 0
            while (x < width) {
                val argb = pixels[rowOff + x]
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF
                // Rec.709 integer luminance approximation (0..255)
                val luma = ((r * 54 + g * 183 + b * 19) ushr 8).coerceIn(0, 255)

                hR[r ushr 2]++
                hG[g ushr 2]++
                hB[b ushr 2]++
                hY[luma ushr 2]++

                val col = min(WAVEFORM_COLS - 1, (x * WAVEFORM_COLS) / width)
                val colBase = col * WAVEFORM_ROWS
                wf[colBase + min(WAVEFORM_ROWS - 1, (luma * WAVEFORM_ROWS) / 256)]++
                pR[colBase + min(WAVEFORM_ROWS - 1, (r * WAVEFORM_ROWS) / 256)]++
                pG[colBase + min(WAVEFORM_ROWS - 1, (g * WAVEFORM_ROWS) / 256)]++
                pB[colBase + min(WAVEFORM_ROWS - 1, (b * WAVEFORM_ROWS) / 256)]++

                lumaSum += luma
                if (luma >= 248) clipped++
                if (luma <= 8) crushed++
                totalSamples++
                x += stepX
            }
            y += stepY
        }

        if (totalSamples == 0) return ScopeData.EMPTY

        return ScopeData(
            histR = normalize(hR),
            histG = normalize(hG),
            histB = normalize(hB),
            histLuma = normalize(hY),
            lumaWaveform = normalizeGrid(wf),
            paradeR = normalizeGrid(pR),
            paradeG = normalizeGrid(pG),
            paradeB = normalizeGrid(pB),
            avgLumaPct = ((lumaSum.toDouble() / totalSamples) * 100.0 / 255.0).toInt().coerceIn(0, 100),
            clippedHighlightsPct = ((clipped * 100.0) / totalSamples).toInt().coerceIn(0, 100),
            crushedShadowsPct = ((crushed * 100.0) / totalSamples).toInt().coerceIn(0, 100)
        )
    }

    private fun normalize(bins: IntArray): FloatArray {
        var peak = 1
        for (v in bins) if (v > peak) peak = v
        val inv = 1f / peak.toFloat()
        return FloatArray(bins.size) { (bins[it] * inv).coerceIn(0f, 1f) }
    }

    private fun normalizeGrid(grid: IntArray): FloatArray {
        var peak = 1
        for (v in grid) if (v > peak) peak = v
        val inv = 1f / peak.toFloat()
        return FloatArray(grid.size) {
            val n = grid[it] * inv
            // Gentle sqrt boost so faint trace lines remain crisp like Premiere Pro scopes
            kotlin.math.sqrt(n.coerceIn(0f, 1f))
        }
    }
}
