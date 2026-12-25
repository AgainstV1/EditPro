package com.editpro.audio

import com.editpro.model.AssetKind
import com.editpro.model.MediaAsset
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure-Kotlin real-time stereo PCM mixer, panner, resampler, and dBFS peak meter math
 * shared by [LiveAudioEngine].
 *
 * Kept completely free of `android.*` imports so every math path is directly unit-testable on JVM.
 */
object AudioMixMath {

    const val SAMPLE_RATE = 44_100
    const val CHANNELS = 2
    const val MIN_DB = -60f
    const val CLIP_THRESHOLD = 32_760

    /** Decoded interleaved 16-bit signed PCM buffer for one media asset (or a time window of it). */
    class DecodedPcm(
        val pcm: ShortArray,
        val sampleRate: Int,
        val channels: Int,
        val startSec: Double = 0.0
    ) {
        val frameCount: Int get() = if (channels > 0) pcm.size / channels else 0
        val byteSize: Long get() = pcm.size.toLong() * 2L
        val durationSec: Double get() = if (sampleRate > 0) frameCount.toDouble() / sampleRate else 0.0
        val endSec: Double get() = startSec + durationSec
        fun covers(srcSec: Double): Boolean = srcSec >= startSec && srcSec < endSec
    }

    /** Real-time stereo peak levels computed directly from mixed PCM samples written to AudioTrack. */
    data class AudioMeterLevels(
        val leftDb: Float = MIN_DB,
        val rightDb: Float = MIN_DB,
        val leftNorm: Float = 0f,
        val rightNorm: Float = 0f,
        val leftClip: Boolean = false,
        val rightClip: Boolean = false
    ) {
        companion object {
            val SILENT = AudioMeterLevels()
        }
    }

    /** Returns true when a clip on [track] should be audible under current mute/hidden/solo flags. */
    fun isTrackAudible(
        track: TimelineTrack,
        trackStates: Map<TimelineTrack, TrackState>
    ): Boolean {
        val ts = trackStates[track]
        if (ts?.muted == true || ts?.hidden == true) return false
        val anySolo = TimelineTrack.entries.any { t ->
            (t.isAudio || t.isVisual) && trackStates[t]?.solo == true
        }
        return !anySolo || ts?.solo == true
    }

    /** Returns true for clips that can contribute live preview audio (`AUDIO`, `AUDIO2`, or `VIDEO` assets). */
    fun hasPreviewAudio(clipTrack: TimelineTrack, asset: MediaAsset?): Boolean {
        if (asset == null) return false
        return clipTrack.isAudio || (clipTrack.isVisual && asset.kind == AssetKind.VIDEO)
    }

    /** Maps dBFS in `[MIN_DB, 0]` to normalized bar height `[0f, 1f]` using a gentle pro-meter curve. */
    fun dbToMeterFraction(db: Float): Float {
        if (!db.isFinite() || db <= MIN_DB) return 0f
        if (db >= 0f) return 1f
        return ((db - MIN_DB) / -MIN_DB).coerceIn(0f, 1f)
    }

    private fun linearToDb(peak: Float): Float {
        if (peak <= 1e-4f) return MIN_DB
        val db = (20.0 * log10(peak.toDouble())).toFloat()
        return db.coerceIn(MIN_DB, 0f)
    }

    /**
     * Evaluates clip fade-in/out and volume automation envelope, optionally using
     * equal-power S-curve fades (`sin`/`cos` quarter-wave) for smooth J/L cuts.
     */
    fun clipEnvelope(
        clip: TimelineClip,
        localTimeSec: Double,
        clipDurationSec: Double,
        equalPowerFades: Boolean = false
    ): Double {
        if (!equalPowerFades) {
            return TimelineEngine.audioEnvelope(clip, localTimeSec, clipDurationSec)
        }
        val d = max(0.1, clipDurationSec)
        val fi = max(0.0, clip.fadeInAudio)
        val fo = max(0.0, clip.fadeOutAudio)
        var g = 1.0
        if (fi > 0.0) {
            g *= DocumentaryAudioTools.equalPowerFadeIn((localTimeSec / fi).toFloat()).toDouble()
        }
        if (fo > 0.0) {
            val fadeOutProgress = 1.0 - ((d - localTimeSec) / fo)
            g *= DocumentaryAudioTools.equalPowerFadeOut(fadeOutProgress.toFloat()).toDouble()
        }
        return g * TimelineEngine.automationGain(clip, localTimeSec)
    }

    /**
     * Mixes [frameCount] stereo frames starting at [startTimelineSec] advancing by [playbackRate]
     * per frame into [outPcm] (length must be >= `frameCount * CHANNELS`).
     *
     * Supports:
     * - Linear-interpolation resampling (handles any source sample rate & `clip.speed`)
     * - Forward (`> 0`) and reverse (`< 0`) JKL shuttle playback
     * - Per-clip `volume`, `audioPan` (`-100..+100`), fades (linear or equal-power), and `volumeKeyframes`
     * - Per-track gain (`0f..2f`) and pan (`-1f..+1f`) overrides
     * - Auto-ducking of non-voice tracks under [voiceWindows] (or auto-derived from [voiceTrack])
     * - Track mute, hidden, and solo resolution
     *
     * Returns `true` if at least one clip wrote non-silent samples into [outPcm].
     */
    fun mixBlock(
        clips: List<ResolvedClip>,
        assetsById: Map<String, MediaAsset>,
        decodedByAssetId: Map<String, DecodedPcm>,
        trackStates: Map<TimelineTrack, TrackState>,
        startTimelineSec: Double,
        frameCount: Int,
        outPcm: ShortArray,
        sampleRate: Int = SAMPLE_RATE,
        playbackRate: Double = 1.0,
        trackGains: Map<TimelineTrack, Float> = emptyMap(),
        trackPans: Map<TimelineTrack, Float> = emptyMap(),
        duckingEnabled: Boolean = false,
        duckAmountDb: Float = DocumentaryAudioTools.DEFAULT_DUCK_AMOUNT_DB,
        duckFadeSec: Float = DocumentaryAudioTools.DEFAULT_DUCK_FADE_SEC,
        voiceWindows: List<Pair<Double, Double>> = emptyList(),
        voiceTrack: TimelineTrack = TimelineTrack.AUDIO,
        equalPowerFades: Boolean = false,
        scratchL: FloatArray? = null,
        scratchR: FloatArray? = null
    ): Boolean {
        val needed = frameCount * CHANNELS
        if (frameCount <= 0 || outPcm.size < needed || playbackRate == 0.0 || !startTimelineSec.isFinite()) {
            return false
        }

        val accL = if (scratchL != null && scratchL.size >= frameCount) {
            scratchL.fill(0f, 0, frameCount)
            scratchL
        } else FloatArray(frameCount)
        val accR = if (scratchR != null && scratchR.size >= frameCount) {
            scratchR.fill(0f, 0, frameCount)
            scratchR
        } else FloatArray(frameCount)
        var mixedAny = false

        val dt = playbackRate / sampleRate.coerceAtLeast(8000).toDouble()
        val endTimelineSec = startTimelineSec + dt * frameCount
        val winMin = min(startTimelineSec, endTimelineSec)
        val winMax = max(startTimelineSec, endTimelineSec)

        val activeVoiceWindows = if (duckingEnabled) {
            voiceWindows.ifEmpty {
                DocumentaryAudioTools.computeVoiceWindows(
                    clips = clips.map { it.clip },
                    assetsById = assetsById,
                    voiceTrack = voiceTrack
                )
            }
        } else {
            emptyList()
        }

        for (rc in clips) {
            val clip = rc.clip
            if (!isTrackAudible(clip.track, trackStates)) continue
            val asset = clip.assetId?.let { assetsById[it] } ?: continue
            if (!hasPreviewAudio(clip.track, asset)) continue
            if (rc.end < winMin || rc.start > winMax) continue
            val decoded = decodedByAssetId[asset.id] ?: continue
            if (decoded.frameCount <= 0) continue

            val trackGain = (trackGains[clip.track] ?: 1f).let { if (it.isFinite()) it.coerceIn(0f, 2f) else 1f }
            val baseGain = (clip.volume / 100.0).coerceIn(0.0, 2.0) * trackGain.toDouble()
            if (baseGain <= 0.0) continue

            // Constant-power stereo pan law combining clip.audioPan [-100, +100] and trackPan [-1, +1]
            val trackPan = (trackPans[clip.track] ?: 0f).let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
            val panNorm = ((clip.audioPan / 100.0) + trackPan.toDouble()).coerceIn(-1.0, 1.0)
            val angle = (panNorm + 1.0) * (Math.PI * 0.25)
            val panL = cos(angle).toFloat() * 1.4142135f
            val panR = sin(angle).toFloat() * 1.4142135f

            val shouldDuck = duckingEnabled && activeVoiceWindows.isNotEmpty() && clip.track != voiceTrack

            val srcRate = decoded.sampleRate
            val srcCh = decoded.channels
            val srcPcm = decoded.pcm
            val maxSrcFrame = decoded.frameCount - 1

            for (n in 0 until frameCount) {
                val timelineSec = startTimelineSec + n * dt
                val localT = timelineSec - rc.start
                if (localT < 0.0 || localT > rc.duration) continue

                val srcSec = clip.trimIn + localT * clip.speed
                if (srcSec < decoded.startSec) continue
                val srcFrameF = (srcSec - decoded.startSec) * srcRate
                val i0 = floor(srcFrameF).toInt()
                if (i0 < 0 || i0 > maxSrcFrame) continue
                val i1 = min(i0 + 1, maxSrcFrame)
                val frac = (srcFrameF - i0).toFloat()

                var gain = (baseGain * clipEnvelope(clip, localT, rc.duration, equalPowerFades)).toFloat()
                if (shouldDuck && gain > 0f) {
                    gain *= DocumentaryAudioTools.duckingMultiplierAt(
                        timeSec = timelineSec,
                        voiceWindows = activeVoiceWindows,
                        duckAmountDb = duckAmountDb,
                        fadeSec = duckFadeSec
                    )
                }
                if (gain <= 0f) continue

                val s0Base = i0 * srcCh
                val s1Base = i1 * srcCh
                val rawL = srcPcm[s0Base] + (srcPcm[s1Base] - srcPcm[s0Base]) * frac
                val rawR = if (srcCh >= 2) {
                    srcPcm[s0Base + 1] + (srcPcm[s1Base + 1] - srcPcm[s0Base + 1]) * frac
                } else {
                    rawL
                }

                accL[n] += (rawL / 32768f) * gain * panL
                accR[n] += (rawR / 32768f) * gain * panR
                mixedAny = true
            }
        }

        if (!mixedAny) {
            for (i in 0 until needed) outPcm[i] = 0
            return false
        }

        for (n in 0 until frameCount) {
            val l = (accL[n].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            val r = (accR[n].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            val base = n * CHANNELS
            outPcm[base] = l
            outPcm[base + 1] = r
        }
        return true
    }

    /** Computes smoothed stereo peak dBFS meter levels directly from interleaved 16-bit PCM. */
    fun computeMeterLevels(
        pcm: ShortArray,
        frameCount: Int,
        previous: AudioMeterLevels = AudioMeterLevels.SILENT,
        decayDbPerBlock: Float = 2.6f
    ): AudioMeterLevels {
        var maxL = 0
        var maxR = 0
        val count = min(frameCount, pcm.size / CHANNELS)
        for (n in 0 until count) {
            val l = abs(pcm[n * CHANNELS].toInt())
            val r = abs(pcm[n * CHANNELS + 1].toInt())
            if (l > maxL) maxL = l
            if (r > maxR) maxR = r
        }
        val instL = linearToDb(maxL / 32768f)
        val instR = linearToDb(maxR / 32768f)
        val lDb = max(instL, (previous.leftDb - decayDbPerBlock).coerceAtLeast(MIN_DB))
        val rDb = max(instR, (previous.rightDb - decayDbPerBlock).coerceAtLeast(MIN_DB))
        return AudioMeterLevels(
            leftDb = lDb,
            rightDb = rDb,
            leftNorm = dbToMeterFraction(lDb),
            rightNorm = dbToMeterFraction(rDb),
            leftClip = maxL >= CLIP_THRESHOLD,
            rightClip = maxR >= CLIP_THRESHOLD
        )
    }

    /** Smoothly decays meter bars toward `-60 dB` when playback stops or is silent. */
    fun decayMeters(previous: AudioMeterLevels, decayDb: Float = 4.5f): AudioMeterLevels {
        val lDb = (previous.leftDb - decayDb).coerceAtLeast(MIN_DB)
        val rDb = (previous.rightDb - decayDb).coerceAtLeast(MIN_DB)
        return AudioMeterLevels(
            leftDb = lDb,
            rightDb = rDb,
            leftNorm = dbToMeterFraction(lDb),
            rightNorm = dbToMeterFraction(rDb),
            leftClip = false,
            rightClip = false
        )
    }
}
