package com.editpro.audio

import com.editpro.model.MediaAsset
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin documentary audio utilities (loudness normalization, auto-ducking envelopes,
 * voice-window merging, waveform peak extraction, and equal-power crossfades).
 *
 * Kept free of `android.*` imports so every math path is directly unit-testable on JVM.
 */
object DocumentaryAudioTools {

    /** YouTube / YouTube Shorts integrated loudness target (-14 LUFS). */
    const val YOUTUBE_LUFS = -14f

    /** Music-dominant web content integrated loudness target (-16 LUFS). */
    const val MUSIC_WEB_LUFS = -16f

    /** Broadcast EBU R 128 integrated loudness target (-23 LUFS). */
    const val BROADCAST_LUFS = -23f

    /** Recommended peak ceiling (-1.5 dBTP) leaving headroom for AAC/Opus re-encoding. */
    const val YOUTUBE_CEILING_DB = -1.5f

    /** Default auto-ducking reduction applied to music beds under voiceover (-9 dB). */
    const val DEFAULT_DUCK_AMOUNT_DB = -9f

    /** Default cosine attack/release fade duration for auto-ducking (0.6 s). */
    const val DEFAULT_DUCK_FADE_SEC = 0.6f

    /** Noise floor sentinel returned for silence. */
    const val SILENCE_DB = -60f

    private const val LUFS_OFFSET_DB = -0.691f
    private const val ABSOLUTE_GATE_POWER = 1e-7 // ~ -70 dBFS
    private const val RELATIVE_GATE_RATIO = 0.1  // -10 dB below ungated mean power
    private const val MAX_BOOST_DB = 24f
    private const val MAX_CUT_DB = -36f
    private const val MIN_ENVELOPE_STEP_SEC = 0.01
    private const val MAX_ENVELOPE_POINTS = 20_000

    /**
     * Loudness measurement summary and safe normalization suggestion for a clip or track.
     */
    data class LoudnessStats(
        val rmsDbFs: Float,
        val peakDbFs: Float,
        val approxLufs: Float,
        val suggestedGainDb: Float,
        val limiterCeilingDb: Float
    )

    /** Converts decibels to linear amplitude multiplier. */
    fun dbToLinear(db: Float): Float {
        if (!db.isFinite() || db <= -120f) return 0f
        return 10.0.pow(db.toDouble() / 20.0).toFloat()
    }

    /** Converts linear amplitude `[0..∞)` to dBFS, clamped at [minDb]. */
    fun linearToDb(linear: Float, minDb: Float = SILENCE_DB): Float {
        if (!linear.isFinite() || linear <= 1e-6f) return minDb
        return (20.0 * log10(linear.toDouble())).toFloat().coerceAtLeast(minDb)
    }

    /**
     * Computes a simplified gated RMS -> LUFS approximation and peak-ceiling-safe normalization
     * gain recommendation from normalized mono/interleaved float samples (`-1f..1f`).
     *
     * Uses an ITU-R BS.1770-inspired two-pass gate (-70 dBFS absolute, -10 dB relative) and
     * applies the -0.691 dB offset so steady speech/music levels track LUFS closely while
     * clamping the suggested gain so peak level never exceeds [peakCeilingDb].
     */
    fun computeLoudnessStats(
        samples: FloatArray,
        targetLufs: Float = YOUTUBE_LUFS,
        peakCeilingDb: Float = YOUTUBE_CEILING_DB
    ): LoudnessStats = computeLoudnessStatsIndexed(
        count = samples.size,
        sampleAt = { idx -> samples[idx] },
        targetLufs = targetLufs,
        peakCeilingDb = peakCeilingDb
    )

    /**
     * Allocation-free overload for interleaved 16-bit signed PCM buffers.
     */
    fun computeLoudnessStatsFromPcm(
        pcm: ShortArray,
        targetLufs: Float = YOUTUBE_LUFS,
        peakCeilingDb: Float = YOUTUBE_CEILING_DB
    ): LoudnessStats = computeLoudnessStatsIndexed(
        count = pcm.size,
        sampleAt = { idx -> pcm[idx] / 32768f },
        targetLufs = targetLufs,
        peakCeilingDb = peakCeilingDb
    )

    private inline fun computeLoudnessStatsIndexed(
        count: Int,
        sampleAt: (Int) -> Float,
        targetLufs: Float,
        peakCeilingDb: Float
    ): LoudnessStats {
        if (count <= 0) {
            return LoudnessStats(
                rmsDbFs = SILENCE_DB,
                peakDbFs = SILENCE_DB,
                approxLufs = SILENCE_DB,
                suggestedGainDb = 0f,
                limiterCeilingDb = peakCeilingDb
            )
        }

        var peak = 0f
        var totalSumSq = 0.0
        var finiteCount = 0

        val blockSize = if (count >= 256) 1024 else count
        val numBlocks = (count + blockSize - 1) / blockSize
        val blockMeanSq = DoubleArray(numBlocks)

        var b = 0
        var i = 0
        while (i < count) {
            val end = min(count, i + blockSize)
            var sumSq = 0.0
            var n = 0
            while (i < end) {
                val s = sampleAt(i)
                if (s.isFinite()) {
                    val a = abs(s)
                    if (a > peak) peak = a
                    val sq = s.toDouble() * s.toDouble()
                    sumSq += sq
                    totalSumSq += sq
                    n++
                    finiteCount++
                }
                i++
            }
            blockMeanSq[b] = if (n > 0) sumSq / n else 0.0
            b++
        }

        if (finiteCount == 0 || peak <= 1e-6f) {
            return LoudnessStats(
                rmsDbFs = SILENCE_DB,
                peakDbFs = SILENCE_DB,
                approxLufs = SILENCE_DB,
                suggestedGainDb = 0f,
                limiterCeilingDb = peakCeilingDb
            )
        }

        val ungatedMeanSq = totalSumSq / finiteCount

        // Pass 1: absolute gate (-70 dBFS)
        var absSum = 0.0
        var absCount = 0
        for (idx in 0 until numBlocks) {
            val ms = blockMeanSq[idx]
            if (ms > ABSOLUTE_GATE_POWER) {
                absSum += ms
                absCount++
            }
        }

        // Pass 2: relative gate (-10 dB below absolute-gated mean)
        val gatedMeanSq = if (absCount > 0) {
            val relThreshold = (absSum / absCount) * RELATIVE_GATE_RATIO
            var relSum = 0.0
            var relCount = 0
            for (idx in 0 until numBlocks) {
                val ms = blockMeanSq[idx]
                if (ms > ABSOLUTE_GATE_POWER && ms >= relThreshold) {
                    relSum += ms
                    relCount++
                }
            }
            if (relCount > 0) relSum / relCount else absSum / absCount
        } else {
            ungatedMeanSq
        }

        val rms = sqrt(max(0.0, gatedMeanSq)).toFloat()
        val rmsDbFs = linearToDb(rms).coerceIn(SILENCE_DB, 0f)
        val peakDbFs = linearToDb(peak).coerceIn(SILENCE_DB, 0f)
        val approxLufs = (rmsDbFs + LUFS_OFFSET_DB).coerceIn(SILENCE_DB, 0f)
        val suggestedGainDb = computeSuggestedGainDb(peakDbFs, approxLufs, targetLufs, peakCeilingDb)

        return LoudnessStats(
            rmsDbFs = rmsDbFs,
            peakDbFs = peakDbFs,
            approxLufs = approxLufs,
            suggestedGainDb = suggestedGainDb,
            limiterCeilingDb = peakCeilingDb
        )
    }

    private fun computeSuggestedGainDb(
        peakDbFs: Float,
        approxLufs: Float,
        targetLufs: Float,
        peakCeilingDb: Float
    ): Float {
        if (!peakDbFs.isFinite() || !approxLufs.isFinite()) return 0f
        if (peakDbFs <= SILENCE_DB + 0.5f || approxLufs <= SILENCE_DB + 0.5f) return 0f
        val neededDb = targetLufs - approxLufs
        val headroomDb = peakCeilingDb - peakDbFs
        return min(neededDb, headroomDb).coerceIn(MAX_CUT_DB, MAX_BOOST_DB)
    }

    /**
     * Computes a safe linear gain multiplier to normalize a track toward [targetLufs]
     * without letting peaks exceed [peakCeilingDb] (default `-1.5 dBTP`).
     */
    fun computeTrackNormalizationGain(
        peakDbFs: Float,
        rmsDbFs: Float,
        targetLufs: Float = YOUTUBE_LUFS,
        peakCeilingDb: Float = YOUTUBE_CEILING_DB
    ): Float {
        if (!peakDbFs.isFinite() || !rmsDbFs.isFinite()) return 1f
        if (peakDbFs <= SILENCE_DB + 0.5f || rmsDbFs <= SILENCE_DB + 0.5f) return 1f
        val approxLufs = (rmsDbFs + LUFS_OFFSET_DB).coerceIn(SILENCE_DB, 0f)
        val gainDb = computeSuggestedGainDb(peakDbFs, approxLufs, targetLufs, peakCeilingDb)
        return dbToLinear(gainDb)
    }

    /**
     * Merges active clips on [voiceTrack] into sorted, non-overlapping `(startSec, endSec)`
     * voiceover windows used for auto-ducking music beds.
     */
    fun computeVoiceWindows(
        clips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>,
        voiceTrack: TimelineTrack = TimelineTrack.AUDIO
    ): List<Pair<Double, Double>> {
        val raw = clips
            .asSequence()
            .filter { it.track == voiceTrack && it.volume > 0.0 }
            .mapNotNull { clip ->
                val start = if (clip.startAt.isFinite()) max(0.0, clip.startAt) else 0.0
                val dur = TimelineEngine.clipDuration(clip, assetsById)
                if (!dur.isFinite() || dur <= 0.0) null else start to (start + dur)
            }
            .sortedBy { it.first }
            .toList()

        if (raw.isEmpty()) return emptyList()

        val merged = ArrayList<Pair<Double, Double>>(raw.size)
        var curStart = raw[0].first
        var curEnd = raw[0].second
        for (i in 1 until raw.size) {
            val (nextStart, nextEnd) = raw[i]
            if (nextStart <= curEnd + 1e-6) {
                if (nextEnd > curEnd) curEnd = nextEnd
            } else {
                merged.add(curStart to curEnd)
                curStart = nextStart
                curEnd = nextEnd
            }
        }
        merged.add(curStart to curEnd)
        return merged
    }

    /**
     * Computes the linear auto-ducking multiplier (`0f..1f`) at [timeSec] using a smooth
     * cosine attack/release ramp in the dB domain so music dips cleanly under VO without clicking.
     *
     * Overlapping ramps take the deepest duck value, preventing brief level pumps between
     * closely spaced narration lines.
     */
    fun duckingMultiplierAt(
        timeSec: Double,
        voiceWindows: List<Pair<Double, Double>>,
        duckAmountDb: Float = DEFAULT_DUCK_AMOUNT_DB,
        fadeSec: Float = DEFAULT_DUCK_FADE_SEC
    ): Float {
        if (voiceWindows.isEmpty() || !timeSec.isFinite() || !duckAmountDb.isFinite() || duckAmountDb >= 0f) {
            return 1f
        }
        val safeDuckDb = duckAmountDb.coerceIn(-48f, 0f)
        val fade = max(0f, fadeSec).toDouble()
        var maxDepth = 0.0

        for (w in voiceWindows) {
            val start = w.first
            val end = w.second
            if (end <= start) continue
            if (timeSec >= start && timeSec <= end) {
                maxDepth = 1.0
                break
            }
            if (fade > 0.0) {
                if (timeSec >= start - fade && timeSec < start) {
                    val t = ((timeSec - (start - fade)) / fade).coerceIn(0.0, 1.0)
                    val eased = 0.5 * (1.0 - cos(PI * t))
                    if (eased > maxDepth) maxDepth = eased
                } else if (timeSec > end && timeSec <= end + fade) {
                    val t = (((end + fade) - timeSec) / fade).coerceIn(0.0, 1.0)
                    val eased = 0.5 * (1.0 - cos(PI * t))
                    if (eased > maxDepth) maxDepth = eased
                }
            }
        }

        if (maxDepth <= 0.0) return 1f
        if (maxDepth >= 1.0) return dbToLinear(safeDuckDb)
        return dbToLinear((safeDuckDb * maxDepth).toFloat())
    }

    /**
     * Builds a sampled `(timeSec, gain)` ducking envelope covering `[0.0, totalDurationSec]`
     * for visualization or baking volume keyframes.
     */
    fun buildDuckingEnvelope(
        voiceWindows: List<Pair<Double, Double>>,
        totalDurationSec: Double,
        sampleIntervalSec: Double = 0.05,
        duckAmountDb: Float = DEFAULT_DUCK_AMOUNT_DB,
        fadeSec: Float = DEFAULT_DUCK_FADE_SEC
    ): List<Pair<Double, Float>> {
        if (!totalDurationSec.isFinite() || totalDurationSec <= 0.0) {
            return listOf(0.0 to duckingMultiplierAt(0.0, voiceWindows, duckAmountDb, fadeSec))
        }
        val minStepForCap = totalDurationSec / MAX_ENVELOPE_POINTS
        val step = max(max(MIN_ENVELOPE_STEP_SEC, sampleIntervalSec), minStepForCap)
        val estimated = (totalDurationSec / step).toInt() + 2
        val points = ArrayList<Pair<Double, Float>>(estimated)

        var t = 0.0
        while (t < totalDurationSec - 1e-9) {
            points.add(t to duckingMultiplierAt(t, voiceWindows, duckAmountDb, fadeSec))
            t += step
        }
        points.add(
            totalDurationSec to duckingMultiplierAt(
                totalDurationSec,
                voiceWindows,
                duckAmountDb,
                fadeSec
            )
        )
        return points
    }

    /**
     * Downsamples [samples] into [buckets] normalized peak amplitudes (`0f..1f`)
     * for timeline clip waveform rendering.
     */
    fun extractWaveformPeaks(samples: FloatArray, buckets: Int = 128): List<Float> {
        if (buckets <= 0) return emptyList()
        if (samples.isEmpty()) return List(buckets) { 0f }
        return extractPeaksIndexed(
            frameCount = samples.size,
            framePeakAt = { frame ->
                val s = samples[frame]
                if (s.isFinite()) abs(s) else 0f
            },
            buckets = buckets
        )
    }

    /**
     * Downsamples interleaved 16-bit signed PCM into [buckets] normalized peak amplitudes (`0f..1f`).
     */
    fun extractWaveformPeaksFromPcm(
        pcm: ShortArray,
        channels: Int = 1,
        buckets: Int = 128
    ): List<Float> {
        if (buckets <= 0) return emptyList()
        val ch = channels.coerceAtLeast(1)
        val frameCount = pcm.size / ch
        if (frameCount <= 0) return List(buckets) { 0f }
        return extractPeaksIndexed(
            frameCount = frameCount,
            framePeakAt = { frame ->
                val base = frame * ch
                var peak = 0
                for (c in 0 until ch) {
                    val v = abs(pcm[base + c].toInt())
                    if (v > peak) peak = v
                }
                peak / 32768f
            },
            buckets = buckets
        )
    }

    private inline fun extractPeaksIndexed(
        frameCount: Int,
        framePeakAt: (Int) -> Float,
        buckets: Int
    ): List<Float> {
        val raw = FloatArray(buckets)
        var maxPeak = 0f

        if (frameCount >= buckets) {
            val framesPerBucket = frameCount.toDouble() / buckets.toDouble()
            for (b in 0 until buckets) {
                val start = floor(b * framesPerBucket).toInt().coerceIn(0, frameCount - 1)
                val end = floor((b + 1) * framesPerBucket).toInt().coerceIn(start + 1, frameCount)
                var bucketMax = 0f
                for (f in start until end) {
                    val p = framePeakAt(f)
                    if (p > bucketMax) bucketMax = p
                }
                raw[b] = bucketMax
                if (bucketMax > maxPeak) maxPeak = bucketMax
            }
        } else {
            for (b in 0 until buckets) {
                val idx = ((b.toLong() * frameCount) / buckets).toInt().coerceIn(0, frameCount - 1)
                val p = framePeakAt(idx)
                raw[b] = p
                if (p > maxPeak) maxPeak = p
            }
        }

        if (maxPeak <= 1e-6f) return List(buckets) { 0f }
        val inv = 1f / maxPeak
        return List(buckets) { idx -> (raw[idx] * inv).coerceIn(0f, 1f) }
    }

    /**
     * Equal-power crossfade gains `(fadeOutGain, fadeInGain)` for normalized progress `t in 0..1`:
     * `(cos(t * PI/2), sin(t * PI/2))`, preserving constant perceived power (`out² + in² == 1`).
     */
    fun computeEqualPowerCrossfade(t: Float): Pair<Float, Float> {
        val clamped = if (t.isFinite()) t.coerceIn(0f, 1f) else 0f
        val angle = clamped * (PI * 0.5)
        return cos(angle).toFloat() to sin(angle).toFloat()
    }

    /** Equal-power fade-in gain `sin(t * PI/2)` for `t in 0..1`. */
    fun equalPowerFadeIn(t: Float): Float {
        val clamped = if (t.isFinite()) t.coerceIn(0f, 1f) else 0f
        return sin(clamped * (PI * 0.5)).toFloat()
    }

    /** Equal-power fade-out gain `cos(t * PI/2)` for `t in 0..1`. */
    fun equalPowerFadeOut(t: Float): Float {
        val clamped = if (t.isFinite()) t.coerceIn(0f, 1f) else 0f
        return cos(clamped * (PI * 0.5)).toFloat()
    }
}
