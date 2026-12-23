package com.editpro.viewmodel

import com.editpro.model.MediaAsset
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.model.generateUid
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin Premiere Pro editing operations (Razor, Slip, Ripple Trim, Rolling Edit,
 * Rate Stretch, Q/W Head/Tail Ripple Trim, and Edit-Point Navigation).
 *
 * Kept free of `android.*` imports so every operation is directly unit-testable on the JVM.
 */
object PremiereEditOps {

    /** Splits [clip] at timeline time [timeSec], returning `(left, right)` or `null` if out of range. */
    fun splitClip(
        clip: TimelineClip,
        timeSec: Double,
        assetsById: Map<String, MediaAsset>
    ): Pair<TimelineClip, TimelineClip>? {
        val dur = TimelineEngine.clipDuration(clip, assetsById)
        val end = clip.startAt + dur
        if (timeSec <= clip.startAt + 0.05 || timeSec >= end - 0.05) return null
        val cutSource = clip.trimIn + (timeSec - clip.startAt) * clip.speed
        val left = clip.copy(id = generateUid(), trimOut = cutSource)
        val right = clip.copy(id = generateUid(), startAt = timeSec, trimIn = cutSource)
        return left to right
    }

    /**
     * Premiere **Slip Tool (Y)**: shifts `trimIn` and `trimOut` together by [deltaSourceSec]
     * while keeping timeline `startAt` and duration fixed, clamped to asset bounds.
     */
    fun slipClip(
        clip: TimelineClip,
        deltaSourceSec: Double,
        assetsById: Map<String, MediaAsset>
    ): TimelineClip {
        val assetDur = clip.assetId?.let { assetsById[it]?.durationSec } ?: max(clip.trimOut, 30.0)
        val span = max(0.1, (if (clip.trimOut > 0.0) clip.trimOut else assetDur) - clip.trimIn)
        val maxTrimIn = max(0.0, assetDur - span)
        val newTrimIn = (clip.trimIn + deltaSourceSec).coerceIn(0.0, maxTrimIn)
        return clip.copy(trimIn = newTrimIn, trimOut = newTrimIn + span)
    }

    /**
     * Premiere **Rate Stretch Tool (R)**: adjusts `speed` (0.25x..4.0x) so the clip fills `[startAt, newEnd]`.
     */
    fun rateStretch(
        clip: TimelineClip,
        newEndSec: Double,
        assetsById: Map<String, MediaAsset>
    ): TimelineClip {
        val sourceSpan = TimelineEngine.sourceSpanDuration(clip, assetsById)
        val targetDur = max(0.1, newEndSec - clip.startAt)
        val newSpeed = (sourceSpan / targetDur).coerceIn(0.25, 4.0)
        return clip.copy(speed = newSpeed)
    }

    /**
     * Premiere **Ripple Edit Tool (B)**: trims [clipId] to `[newStart, newEnd]` and shifts
     * all downstream clips on the same track by the tail delta to avoid leaving a gap.
     */
    fun rippleTrimTail(
        clips: List<TimelineClip>,
        clipId: String,
        newEndSec: Double,
        assetsById: Map<String, MediaAsset>
    ): List<TimelineClip> {
        val target = clips.find { it.id == clipId } ?: return clips
        val oldDur = TimelineEngine.clipDuration(target, assetsById)
        val oldEnd = target.startAt + oldDur
        val clampedEnd = max(target.startAt + 0.1, newEndSec)
        val delta = clampedEnd - oldEnd
        val newSpan = (clampedEnd - target.startAt) * target.speed
        return clips.map { c ->
            when {
                c.id == clipId -> c.copy(trimOut = c.trimIn + newSpan)
                c.track == target.track && c.startAt >= oldEnd - 0.005 ->
                    c.copy(startAt = max(clampedEnd, c.startAt + delta))
                else -> c
            }
        }
    }

    /**
     * Premiere **Rolling Edit Tool (N)**: moves the edit point between adjacent clips
     * [leftId] and [rightId] on the same track to [cutTimeSec].
     */
    fun rollingEdit(
        clips: List<TimelineClip>,
        leftId: String,
        rightId: String,
        cutTimeSec: Double,
        assetsById: Map<String, MediaAsset>
    ): List<TimelineClip> {
        val left = clips.find { it.id == leftId } ?: return clips
        val right = clips.find { it.id == rightId } ?: return clips
        if (left.track != right.track) return clips
        val rightEnd = right.startAt + TimelineEngine.clipDuration(right, assetsById)
        val minCut = left.startAt + 0.1
        val maxCut = rightEnd - 0.1
        if (minCut >= maxCut) return clips
        val cut = cutTimeSec.coerceIn(minCut, maxCut)
        val newLeftTrimOut = left.trimIn + (cut - left.startAt) * left.speed
        val rightShift = cut - right.startAt
        val newRightTrimIn = (right.trimIn + rightShift * right.speed).coerceAtLeast(0.0)
        val newRightSpan = max(0.1, (rightEnd - cut) * right.speed)
        return clips.map { c ->
            when (c.id) {
                leftId -> c.copy(trimOut = newLeftTrimOut)
                rightId -> c.copy(startAt = cut, trimIn = newRightTrimIn, trimOut = newRightTrimIn + newRightSpan)
                else -> c
            }
        }
    }

    /** Premiere **Q** — Ripple trim clip head (left edge) up to [playheadSec]. */
    fun rippleTrimHeadToPlayhead(
        clips: List<TimelineClip>,
        clipId: String,
        playheadSec: Double,
        assetsById: Map<String, MediaAsset>
    ): List<TimelineClip> {
        val target = clips.find { it.id == clipId } ?: return clips
        val dur = TimelineEngine.clipDuration(target, assetsById)
        val end = target.startAt + dur
        if (playheadSec <= target.startAt + 0.05 || playheadSec >= end - 0.05) return clips
        val removed = playheadSec - target.startAt
        val newTrimIn = target.trimIn + removed * target.speed
        return clips.map { c ->
            when {
                c.id == clipId -> c.copy(startAt = target.startAt, trimIn = newTrimIn)
                c.track == target.track && c.startAt >= end - 0.005 ->
                    c.copy(startAt = max(0.0, c.startAt - removed))
                else -> c
            }
        }
    }

    /** Premiere **W** — Ripple trim clip tail (right edge) down to [playheadSec]. */
    fun rippleTrimTailToPlayhead(
        clips: List<TimelineClip>,
        clipId: String,
        playheadSec: Double,
        assetsById: Map<String, MediaAsset>
    ): List<TimelineClip> {
        val target = clips.find { it.id == clipId } ?: return clips
        val dur = TimelineEngine.clipDuration(target, assetsById)
        val end = target.startAt + dur
        if (playheadSec <= target.startAt + 0.05 || playheadSec >= end - 0.05) return clips
        return rippleTrimTail(clips, clipId, playheadSec, assetsById)
    }

    /** Returns sorted unique edit points (0.0 + all clip starts and ends). */
    fun editPoints(
        clips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>,
        tracks: Set<TimelineTrack>? = null
    ): List<Double> {
        val resolved = TimelineEngine.starts(clips, assetsById)
            .filter { tracks == null || it.clip.track in tracks }
        val pts = sortedSetOf<Double>()
        pts.add(0.0)
        for (rc in resolved) {
            pts.add(rc.start)
            pts.add(rc.end)
        }
        return pts.toList()
    }

    fun prevEditPoint(points: List<Double>, playheadSec: Double): Double {
        return points.lastOrNull { it < playheadSec - 0.01 } ?: 0.0
    }

    fun nextEditPoint(points: List<Double>, playheadSec: Double, durationSec: Double): Double {
        return points.firstOrNull { it > playheadSec + 0.01 } ?: max(0.0, durationSec)
    }
}
