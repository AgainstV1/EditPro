package com.editpro.viewmodel

import com.editpro.model.AssetKind
import com.editpro.model.Keyframe
import com.editpro.model.MediaAsset
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.model.generateUid
import kotlin.math.abs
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

    // ------------------------------------------------------------------ Bin Categories

    enum class BinCategory(val label: String) {
        ALL("All"),
        VIDEO("Video"),
        IMAGES("Images"),
        AUDIO("Audio"),
        VOICEOVERS("Voiceovers"),
        SFX("SFX"),
        MATTES("Mattes")
    }

    fun assetMatchesCategory(asset: MediaAsset, category: BinCategory): Boolean = when (category) {
        BinCategory.ALL -> true
        BinCategory.VIDEO -> asset.kind == AssetKind.VIDEO
        BinCategory.IMAGES -> asset.kind == AssetKind.IMAGE
        BinCategory.AUDIO -> asset.kind == AssetKind.AUDIO &&
            !asset.bin.equals("Voiceovers", ignoreCase = true) &&
            !asset.bin.equals("SFX", ignoreCase = true)
        BinCategory.VOICEOVERS -> asset.bin.equals("Voiceovers", ignoreCase = true)
        BinCategory.SFX -> asset.bin.equals("SFX", ignoreCase = true)
        BinCategory.MATTES -> asset.kind == AssetKind.COLOR
    }

    fun filterBinAssets(
        assets: List<MediaAsset>,
        category: BinCategory,
        query: String
    ): List<MediaAsset> = assets.filter { asset ->
        val trimmed = query.trim()
        assetMatchesCategory(asset, category) &&
            (trimmed.isEmpty() || asset.name.contains(trimmed, ignoreCase = true))
    }

    fun binCategoryCounts(assets: List<MediaAsset>): Map<BinCategory, Int> =
        BinCategory.entries.associateWith { cat -> assets.count { assetMatchesCategory(it, cat) } }

    // ------------------------------------------------------------------ Drop Routing

    fun resolveDropTrack(
        asset: MediaAsset,
        rawTrack: TimelineTrack,
        sourcePatchVideo: TimelineTrack,
        sourcePatchAudio: TimelineTrack
    ): TimelineTrack = when {
        asset.kind == AssetKind.AUDIO && !rawTrack.isAudio -> sourcePatchAudio
        asset.kind != AssetKind.AUDIO && rawTrack.isAudio -> sourcePatchVideo
        rawTrack == TimelineTrack.TEXT && asset.kind != AssetKind.AUDIO -> sourcePatchVideo
        else -> rawTrack
    }

    // ------------------------------------------------------------------ Auto-Keyframe & Retime

    const val KEYFRAME_SNAP_TOLERANCE_SEC = 0.08
    private const val KEYFRAME_EPS = 1e-9

    /**
     * Returns the index of the nearest keyframe within [KEYFRAME_SNAP_TOLERANCE_SEC] of [localT],
     * or `-1` if none is close enough.
     */
    fun nearestKeyframeIndex(keyframes: List<Keyframe>, localT: Double): Int {
        var bestIdx = -1
        var bestDist = Double.MAX_VALUE
        for (i in keyframes.indices) {
            val d = abs(keyframes[i].time - localT)
            if (d <= KEYFRAME_SNAP_TOLERANCE_SEC + KEYFRAME_EPS && d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    /**
     * Premiere-style **Auto-Keyframe** update:
     * - When the clip has no keyframes, mutates base clip properties via [mutateClip].
     * - When keyframes are active, updates the nearest existing keyframe within `0.08s` of playhead
     *   or inserts a new interpolated keyframe at `playheadSec - clip.startAt`.
     */
    fun applyAutoKeyframe(
        clip: TimelineClip,
        playheadSec: Double,
        assetsById: Map<String, MediaAsset>,
        mutateClip: (TimelineClip) -> TimelineClip,
        mutateKeyframe: (Keyframe) -> Keyframe
    ): TimelineClip {
        if (clip.keyframes.isEmpty()) return mutateClip(clip)
        val dur = TimelineEngine.clipDuration(clip, assetsById)
        val localT = (playheadSec - clip.startAt).coerceIn(0.0, max(0.0, dur))
        val idx = nearestKeyframeIndex(clip.keyframes, localT)
        val updatedKfs = if (idx >= 0) {
            clip.keyframes.mapIndexed { i, kf -> if (i == idx) mutateKeyframe(kf) else kf }
        } else {
            val anim = TimelineEngine.animatedProps(clip, localT)
            val created = mutateKeyframe(
                Keyframe(
                    time = localT,
                    scale = anim.scale,
                    opacity = anim.opacity,
                    rotation = anim.rotation,
                    x = anim.x,
                    y = anim.y,
                    filters = anim.filters
                )
            )
            (clip.keyframes + created).sortedBy { it.time }
        }
        return clip.copy(keyframes = updatedKfs)
    }

    /**
     * Moves keyframe [index] to [newLocalTimeSec] (clamped to clip duration) and re-sorts by time.
     * Returns `(updatedClip, newPostSortIndex)` so UI drags stay locked to the same diamond.
     */
    fun retimeKeyframe(
        clip: TimelineClip,
        index: Int,
        newLocalTimeSec: Double,
        assetsById: Map<String, MediaAsset>
    ): Pair<TimelineClip, Int> {
        if (index !in clip.keyframes.indices || !newLocalTimeSec.isFinite()) return clip to index
        val dur = max(0.1, TimelineEngine.clipDuration(clip, assetsById))
        val clamped = newLocalTimeSec.coerceIn(0.0, dur)
        val movedKf = clip.keyframes[index].copy(time = clamped)
        val tagged = clip.keyframes.mapIndexed { i, kf ->
            if (i == index) (i to movedKf) else (i to kf)
        }.sortedBy { it.second.time }
        val newIndex = tagged.indexOfFirst { it.first == index }.coerceAtLeast(0)
        return clip.copy(keyframes = tagged.map { it.second }) to newIndex
    }

    // ------------------------------------------------------------------ Through-Edit Detection

    fun findThroughEditPairs(trackClips: List<ResolvedClip>): List<Pair<ResolvedClip, ResolvedClip>> {
        val sorted = trackClips.sortedBy { it.start }
        val pairs = mutableListOf<Pair<ResolvedClip, ResolvedClip>>()
        for (i in 0 until sorted.lastIndex) {
            val left = sorted[i]
            val right = sorted[i + 1]
            val sameAsset = left.clip.assetId != null && left.clip.assetId == right.clip.assetId
            val sameTrack = left.clip.track == right.clip.track
            val adjacent = abs(left.end - right.start) <= 0.01
            val continuous = abs(left.clip.trimOut - right.clip.trimIn) <= 0.02
            val sameSpeed = abs(left.clip.speed - right.clip.speed) <= 0.001
            if (sameAsset && sameTrack && adjacent && continuous && sameSpeed) {
                pairs.add(left to right)
            }
        }
        return pairs
    }

    // ------------------------------------------------------------------ FX Badge Classification

    enum class FxBadgeState { NONE, MOTION_ONLY, COLOR_OR_FX }

    fun fxBadgeState(clip: TimelineClip): FxBadgeState {
        val f = clip.filters
        val hasColorOrFx = clip.keyframes.isNotEmpty() ||
            f.brightness != 100.0 || f.contrast != 100.0 || f.saturation != 100.0 ||
            f.temperature != 0.0 || f.tint != 0.0 || f.vignette != 0.0 ||
            f.sepia != 0.0 || f.invert != 0.0 ||
            f.blur != 0.0 || f.sharpen != 0.0 || f.hue != 0.0 || f.grain != 0.0 ||
            f.liftR != 0.0 || f.liftG != 0.0 || f.liftB != 0.0 || f.liftY != 0.0 ||
            f.gammaR != 0.0 || f.gammaG != 0.0 || f.gammaB != 0.0 || f.gammaY != 0.0 ||
            f.gainR != 0.0 || f.gainG != 0.0 || f.gainB != 0.0 || f.gainY != 0.0
        if (hasColorOrFx) return FxBadgeState.COLOR_OR_FX
        val hasMotionOrSpeed = clip.scale != 100.0 ||
            clip.x != 0.0 || clip.y != 0.0 || clip.rotation != 0.0 ||
            clip.opacity != 100.0 || clip.flipH || clip.flipV ||
            abs(clip.speed - 1.0) > 0.001
        return if (hasMotionOrSpeed) FxBadgeState.MOTION_ONLY else FxBadgeState.NONE
    }

    fun hasFxApplied(clip: TimelineClip): Boolean = fxBadgeState(clip) != FxBadgeState.NONE
}
