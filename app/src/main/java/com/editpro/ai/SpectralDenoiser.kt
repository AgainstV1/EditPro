package com.editpro.ai

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin STFT Wiener / spectral-subtraction denoiser for mono 16-bit PCM audio.
 *
 * Used directly by on-device denoising when an `.onnx` audio model uses an unsupported graph
 * layout, or when cleaning speech clips with zero external server setup.
 */
object SpectralDenoiser {

    private const val FFT_SIZE = 512
    private const val HOP_SIZE = 256
    private const val HALF_BINS = FFT_SIZE / 2 + 1

    private val hann: FloatArray = FloatArray(FFT_SIZE) { n ->
        (0.5 * (1.0 - cos(2.0 * PI * n / FFT_SIZE))).toFloat()
    }

    /**
     * Returns denoised mono 16-bit PCM of identical length to [input].
     * [mix] blends `0f` (dry original) to `1f` (full noise suppression).
     */
    fun denoise(input: ShortArray, sampleRate: Int = 16_000, mix: Float = 0.85f): ShortArray {
        if (input.size < FFT_SIZE) return input.copyOf()
        val wet = mix.coerceIn(0f, 1f)
        if (wet <= 0.001f) return input.copyOf()

        val n = input.size
        val floatIn = FloatArray(n) { input[it] / 32768f }
        val numFrames = max(1, (n - FFT_SIZE) / HOP_SIZE + 1)

        // Pass 1: estimate stationary noise floor power spectrum from the quietest 20% of frames.
        val frameEnergies = FloatArray(numFrames)
        val re = FloatArray(FFT_SIZE)
        val im = FloatArray(FFT_SIZE)
        for (f in 0 until numFrames) {
            val offset = f * HOP_SIZE
            var e = 0f
            for (i in 0 until FFT_SIZE) {
                val s = floatIn[offset + i] * hann[i]
                e += s * s
            }
            frameEnergies[f] = e
        }
        val sortedIdx = (0 until numFrames).sortedBy { frameEnergies[it] }
        val noiseFrameCount = max(1, min(numFrames, (numFrames * 0.2f).toInt().coerceAtLeast(3)))
        val noisePower = FloatArray(HALF_BINS)
        for (k in 0 until noiseFrameCount) {
            val offset = sortedIdx[k] * HOP_SIZE
            for (i in 0 until FFT_SIZE) {
                re[i] = floatIn[offset + i] * hann[i]
                im[i] = 0f
            }
            fft(re, im, inverse = false)
            for (b in 0 until HALF_BINS) {
                noisePower[b] += (re[b] * re[b] + im[b] * im[b]) / noiseFrameCount
            }
        }
        // Slight floor bias avoids completely zeroing bins during very quiet recordings.
        for (b in 0 until HALF_BINS) {
            noisePower[b] = max(noisePower[b] * 1.35f, 1e-9f)
        }

        // Pass 2: overlap-add Wiener spectral gain with temporal smoothing to prevent musical noise.
        val out = FloatArray(n)
        val weight = FloatArray(n)
        val prevGain = FloatArray(HALF_BINS) { 1f }
        val alpha = 0.72f
        val minGain = 0.08f
        val gainBuf = FloatArray(HALF_BINS)

        for (f in 0 until numFrames) {
            val offset = f * HOP_SIZE
            for (i in 0 until FFT_SIZE) {
                re[i] = floatIn[offset + i] * hann[i]
                im[i] = 0f
            }
            fft(re, im, inverse = false)
            for (b in 0 until HALF_BINS) {
                val pwr = re[b] * re[b] + im[b] * im[b]
                val np = noisePower[b]
                val rawGain = if (pwr > np) ((pwr - np) / pwr) else 0f
                val targetGain = sqrt(rawGain.coerceIn(0f, 1f)).coerceIn(minGain, 1f)
                val g = alpha * prevGain[b] + (1f - alpha) * targetGain
                prevGain[b] = g
                gainBuf[b] = g
                re[b] *= g
                im[b] *= g
            }
            // Mirror conjugate symmetry for real-valued IFFT
            for (b in 1 until FFT_SIZE / 2) {
                re[FFT_SIZE - b] = re[b]
                im[FFT_SIZE - b] = -im[b]
            }
            fft(re, im, inverse = true)
            for (i in 0 until FFT_SIZE) {
                val w = hann[i]
                out[offset + i] += re[i] * w
                weight[offset + i] += w * w
            }
        }

        val result = ShortArray(n)
        for (i in 0 until n) {
            val w = weight[i]
            val clean = if (w > 1e-5f) out[i] / w else floatIn[i]
            val blended = floatIn[i] * (1f - wet) + clean * wet
            result[i] = (blended.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        return result
    }

    /** Computes RMS amplitude (useful for unit tests verifying noise floor reduction). */
    fun rms(pcm: ShortArray, from: Int = 0, to: Int = pcm.size): Double {
        val lo = from.coerceIn(0, pcm.size)
        val hi = to.coerceIn(lo, pcm.size)
        if (hi <= lo) return 0.0
        var sumSq = 0.0
        for (i in lo until hi) {
            val v = pcm[i] / 32768.0
            sumSq += v * v
        }
        return sqrt(sumSq / (hi - lo))
    }

    private fun fft(re: FloatArray, im: FloatArray, inverse: Boolean) {
        val n = re.size
        // Bit-reversal permutation
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        // Cooley-Tukey butterflies
        var len = 2
        val sign = if (inverse) 1.0 else -1.0
        while (len <= n) {
            val half = len shr 1
            val ang = sign * 2.0 * PI / len
            val wStepRe = cos(ang).toFloat()
            val wStepIm = sin(ang).toFloat()
            var start = 0
            while (start < n) {
                var wRe = 1f
                var wIm = 0f
                for (k in 0 until half) {
                    val u = start + k
                    val v = u + half
                    val tRe = re[v] * wRe - im[v] * wIm
                    val tIm = re[v] * wIm + im[v] * wRe
                    re[v] = re[u] - tRe
                    im[v] = im[u] - tIm
                    re[u] += tRe
                    im[u] += tIm
                    val nextWRe = wRe * wStepRe - wIm * wStepIm
                    wIm = wRe * wStepIm + wIm * wStepRe
                    wRe = nextWRe
                }
                start += len
            }
            len = len shl 1
        }
        if (inverse) {
            val invN = 1f / n
            for (i in 0 until n) {
                re[i] *= invN
                im[i] *= invN
            }
        }
    }
}
