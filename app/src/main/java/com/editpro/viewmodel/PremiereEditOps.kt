package com.editpro.viewmodel

import com.editpro.model.AssetKind
import com.editpro.model.Keyframe
import com.editpro.model.MediaAsset
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineMarker
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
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
        val cutLocal = timeSec - clip.startAt   // keyframe times are clip-local seconds

        // Keyframes belong to one half or the other, not both: the left keeps the ones before the
        // cut, the right keeps the rest shifted so each still lands on the same frame of footage.
        val leftKeys = clip.keyframes.filter { it.time <= cutLocal + 1e-6 }
        val rightKeys = clip.keyframes
            .filter { it.time > cutLocal + 1e-6 }
            .map { it.copy(time = (it.time - cutLocal).coerceAtLeast(0.0)) }
        val leftVol = clip.volumeKeyframes.filter { it.time <= cutLocal + 1e-6 }
        val rightVol = clip.volumeKeyframes
            .filter { it.time > cutLocal + 1e-6 }
            .map { it.copy(time = (it.time - cutLocal).coerceAtLeast(0.0)) }

        val left = clip.copy(
            id = generateUid(),
            trimOut = cutSource,
            keyframes = leftKeys,
            volumeKeyframes = leftVol
        )
        val right = clip.copy(
            id = generateUid(),
            startAt = timeSec,
            trimIn = cutSource,
            keyframes = rightKeys,
            volumeKeyframes = rightVol
        )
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

    /** Returns true if placing `[startSec, startSec + durationSec]` on [track] overlaps any existing clip. */
    fun hasOverlapOnTrack(
        startSec: Double,
        durationSec: Double,
        track: TimelineTrack,
        allClips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>,
        excludeClipId: String? = null
    ): Boolean {
        val endSec = startSec + max(0.1, durationSec)
        return TimelineEngine.starts(allClips, assetsById).any { rc ->
            rc.clip.id != excludeClipId &&
                rc.clip.track == track &&
                startSec < rc.end - 0.001 &&
                endSec > rc.start + 0.001
        }
    }

    /**
     * Resolves a drop target track, routing visual clips to [TimelineTrack.OVERLAY] (V3) by default
     * when the target spot would overlap an existing clip on the destination track.
     */
    fun resolveDropTrackWithOverlay(
        asset: MediaAsset,
        rawTrack: TimelineTrack,
        startSec: Double,
        allClips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>,
        sourcePatchVideo: TimelineTrack,
        sourcePatchAudio: TimelineTrack,
        trackStates: Map<TimelineTrack, TrackState> = emptyMap()
    ): TimelineTrack {
        val base = resolveDropTrack(asset, rawTrack, sourcePatchVideo, sourcePatchAudio)
        if (!base.isVisual || base == TimelineTrack.OVERLAY) return base
        if (!hasOverlapOnTrack(startSec, asset.durationSec, base, allClips, assetsById)) return base
        val candidates = when (base) {
            TimelineTrack.VIDEO -> listOf(TimelineTrack.OVERLAY, TimelineTrack.VIDEO2)
            TimelineTrack.VIDEO2 -> listOf(TimelineTrack.OVERLAY)
            else -> emptyList()
        }
        return candidates.firstOrNull { tr ->
            trackStates[tr]?.locked != true &&
                !hasOverlapOnTrack(startSec, asset.durationSec, tr, allClips, assetsById)
        } ?: candidates.firstOrNull { tr ->
            trackStates[tr]?.locked != true
        } ?: base
    }

    /**
     * Picks `(track, startSec, textLane)` when duplicating [clip].
     * Places immediately after [clip] on the same track if clear; if that spot is tight/occupied,
     * jumps up a layer (e.g. `VIDEO → VIDEO2 → OVERLAY`, `AUDIO → AUDIO2`, `TEXT lane 0 ↔ 1`)
     * before falling back to pushing right along the same track.
     */
    fun chooseDuplicateTrackAndStart(
        clip: TimelineClip,
        allClips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>,
        textLaneByClipId: Map<String, Int> = emptyMap(),
        trackStates: Map<TimelineTrack, TrackState> = emptyMap()
    ): Triple<TimelineTrack, Double, Int> {
        val dur = TimelineEngine.clipDuration(clip, assetsById)
        val afterEnd = clip.startAt + dur
        val curLane = textLaneByClipId[clip.id] ?: 0

        if (clip.track == TimelineTrack.TEXT) {
            val sameLaneClips = allClips.filter {
                it.track == TimelineTrack.TEXT && (textLaneByClipId[it.id] ?: 0) == curLane
            }
            if (!hasOverlapOnTrack(afterEnd, dur, TimelineTrack.TEXT, sameLaneClips, assetsById)) {
                return Triple(TimelineTrack.TEXT, afterEnd, curLane)
            }
            val altLane = if (curLane == 0) 1 else 0
            val altLaneClips = allClips.filter {
                it.track == TimelineTrack.TEXT && (textLaneByClipId[it.id] ?: 0) == altLane
            }
            if (!hasOverlapOnTrack(clip.startAt, dur, TimelineTrack.TEXT, altLaneClips, assetsById)) {
                return Triple(TimelineTrack.TEXT, clip.startAt, altLane)
            }
            val fallbackStart = TimelineEngine.resolveTimelineStart(
                desired = afterEnd,
                duration = dur,
                track = TimelineTrack.TEXT,
                clipId = "",
                scalePxPerSec = 42.0,
                direction = 1.0,
                allClips = sameLaneClips,
                assetsById = assetsById,
                playhead = afterEnd,
                magneticSnap = false
            )
            return Triple(TimelineTrack.TEXT, fallbackStart, curLane)
        }

        if (!hasOverlapOnTrack(afterEnd, dur, clip.track, allClips, assetsById)) {
            return Triple(clip.track, afterEnd, curLane)
        }

        // Tight area on same track -> jump up a layer or two!
        val upperTracks = when (clip.track) {
            TimelineTrack.VIDEO -> listOf(TimelineTrack.VIDEO2, TimelineTrack.OVERLAY)
            TimelineTrack.VIDEO2 -> listOf(TimelineTrack.OVERLAY)
            TimelineTrack.AUDIO -> listOf(TimelineTrack.AUDIO2)
            else -> emptyList()
        }
        val freeUpper = upperTracks.firstOrNull { tr ->
            trackStates[tr]?.locked != true &&
                !hasOverlapOnTrack(clip.startAt, dur, tr, allClips, assetsById)
        }
        if (freeUpper != null) {
            return Triple(freeUpper, clip.startAt, curLane)
        }

        val fallbackStart = TimelineEngine.resolveTimelineStart(
            desired = afterEnd,
            duration = dur,
            track = clip.track,
            clipId = "",
            scalePxPerSec = 42.0,
            direction = 1.0,
            allClips = allClips,
            assetsById = assetsById,
            playhead = afterEnd,
            magneticSnap = false
        )
        return Triple(clip.track, fallbackStart, curLane)
    }

    /** Active per-clip transition hit at a given timeline timestamp `tSec`. */
    data class ActiveClipTransition(
        val transitionId: String,
        val durationSec: Double,
        val progress: Float,
        val outgoing: ResolvedClip?,
        val incoming: ResolvedClip?,
        val track: TimelineTrack
    )

    private fun String?.cleanTransitionId(): String? =
        this?.takeIf { it.isNotBlank() && !it.equals("none", ignoreCase = true) }

    /**
     * Resolves a **per-clip** transition active at [tSec] across visual tracks (`VIDEO`, `VIDEO2`, `OVERLAY`).
     * Only clips whose own `transition` (IN/left edge) or `transitionOut` (OUT/right edge) is set
     * produce a transition — other clips stay hard cuts.
     */
    fun resolveClipTransitionAt(
        resolvedClips: List<ResolvedClip>,
        tSec: Double,
        trackStates: Map<TimelineTrack, TrackState>,
        lookupDurationSec: (String) -> Double?
    ): ActiveClipTransition? {
        val visualTracks = listOf(TimelineTrack.VIDEO, TimelineTrack.VIDEO2, TimelineTrack.OVERLAY)
        // 1. Check adjacent cuts where either outgoing.transitionOut or incoming.transition is set
        for (track in visualTracks) {
            if (trackStates[track]?.hidden == true) continue
            val trackClips = resolvedClips.filter { it.clip.track == track }.sortedBy { it.start }
            for (i in 0 until trackClips.size - 1) {
                val outRc = trackClips[i]
                val inRc = trackClips[i + 1]
                val cut = outRc.end
                if (abs(inRc.start - cut) > 0.40) continue
                val inId = inRc.clip.transition.cleanTransitionId()
                val outId = outRc.clip.transitionOut.cleanTransitionId()
                val chosenId = inId ?: outId ?: continue
                val rawDur = lookupDurationSec(chosenId)
                    ?: (if (inId != null) inRc.clip.transitionDuration else outRc.clip.transitionDuration)
                val dur = rawDur.coerceAtLeast(0.16)
                val half = max(0.08, dur / 2.0)
                if (tSec in (cut - half)..(cut + half)) {
                    val p = ((tSec - (cut - half)) / (2.0 * half)).toFloat().coerceIn(0f, 1f)
                    return ActiveClipTransition(chosenId, dur, p, outRc, inRc, track)
                }
            }
        }
        // 2. Check standalone clip edge IN/OUT transitions (fade-in from black / fade-out to black)
        for (track in visualTracks) {
            if (trackStates[track]?.hidden == true) continue
            val trackClips = resolvedClips.filter { it.clip.track == track && tSec in it.start..it.end }
            for (rc in trackClips) {
                val inId = rc.clip.transition.cleanTransitionId()
                val outId = rc.clip.transitionOut.cleanTransitionId()
                if (inId != null) {
                    val dur = (lookupDurationSec(inId) ?: rc.clip.transitionDuration).coerceAtLeast(0.12)
                    val fadeLen = dur.coerceAtMost(rc.duration * 0.45)
                    val localT = tSec - rc.start
                    if (fadeLen > 0.05 && localT in 0.0..fadeLen) {
                        val p = (0.5f + 0.5f * (localT / fadeLen).toFloat()).coerceIn(0f, 1f)
                        return ActiveClipTransition(inId, dur, p, null, rc, track)
                    }
                }
                if (outId != null) {
                    val dur = (lookupDurationSec(outId) ?: rc.clip.transitionDuration).coerceAtLeast(0.12)
                    val fadeLen = dur.coerceAtMost(rc.duration * 0.45)
                    val rem = rc.end - tSec
                    if (fadeLen > 0.05 && rem in 0.0..fadeLen) {
                        val p = (0.5f * (1.0 - rem / fadeLen).toFloat()).coerceIn(0f, 0.5f)
                        return ActiveClipTransition(outId, dur, p, rc, null, track)
                    }
                }
            }
        }
        return null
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

    // ------------------------------------------------------------------ Easing & Bezier Curves

    const val MIN_CLIP_DURATION_SEC = 0.1
    const val LINKED_ALIGN_TOLERANCE_SEC = 0.15

    data class EasingPreset(
        val id: String,
        val label: String,
        val ease: String,
        val bezier: List<Double>?
    )

    /**
     * Premiere Pro / After Effects documentary easing preset library (14 curves).
     * `ease = "ease"` activates `TimelineEngine.evalCubicBezier` when 4 bezier coordinates exist.
     */
    val DOCUMENTARY_EASINGS: List<EasingPreset> = listOf(
        EasingPreset(id = "linear", label = "Linear", ease = "linear", bezier = listOf(0.0, 0.0, 1.0, 1.0)),
        EasingPreset(id = "ease", label = "Ease", ease = "ease", bezier = listOf(0.25, 0.1, 0.25, 1.0)),
        EasingPreset(id = "ease-in", label = "Ease In", ease = "in", bezier = listOf(0.42, 0.0, 1.0, 1.0)),
        EasingPreset(id = "ease-out", label = "Ease Out", ease = "out", bezier = listOf(0.0, 0.0, 0.58, 1.0)),
        EasingPreset(id = "ease-in-out", label = "Ease In-Out", ease = "ease", bezier = listOf(0.42, 0.0, 0.58, 1.0)),
        EasingPreset(id = "hold", label = "Hold", ease = "hold", bezier = null),
        EasingPreset(id = "cubic-out", label = "Cubic Out", ease = "ease", bezier = listOf(0.33, 1.0, 0.68, 1.0)),
        EasingPreset(id = "cubic-io", label = "Cubic I/O", ease = "ease", bezier = listOf(0.65, 0.0, 0.35, 1.0)),
        EasingPreset(id = "quart-out", label = "Quart Out", ease = "ease", bezier = listOf(0.25, 1.0, 0.5, 1.0)),
        EasingPreset(id = "expo-out", label = "Expo Out", ease = "ease", bezier = listOf(0.16, 1.0, 0.3, 1.0)),
        EasingPreset(id = "expo-io", label = "Expo I/O", ease = "ease", bezier = listOf(0.87, 0.0, 0.13, 1.0)),
        EasingPreset(id = "circ-out", label = "Circ Out", ease = "ease", bezier = listOf(0.0, 0.55, 0.45, 1.0)),
        EasingPreset(id = "back-out", label = "Back Out", ease = "ease", bezier = listOf(0.34, 1.56, 0.64, 1.0)),
        EasingPreset(id = "elastic-io", label = "Elastic I/O", ease = "ease", bezier = listOf(0.68, -0.6, 0.32, 1.6))
    )

    fun applyEasingToClip(clip: TimelineClip, preset: EasingPreset): TimelineClip {
        val nextBezier = preset.bezier?.takeIf { it.size == 4 }?.let { b ->
            listOf(
                b[0].coerceIn(0.0, 1.0),
                b[1].coerceIn(-0.8, 1.8),
                b[2].coerceIn(0.0, 1.0),
                b[3].coerceIn(-0.8, 1.8)
            )
        } ?: emptyList()
        return clip.copy(
            ease = preset.ease,
            curveName = preset.label,
            bezier = nextBezier
        )
    }

    /**
     * Applies custom cubic-bezier control handles to [clip].
     * Clamps `x1, x2` to `[0.0, 1.0]` and permits `y1, y2` in `[-0.8, 1.8]` for overshoot/anticipation.
     */
    fun applyBezierHandles(
        clip: TimelineClip,
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double
    ): TimelineClip {
        val cx1 = if (x1.isFinite()) x1.coerceIn(0.0, 1.0) else 0.42
        val cy1 = if (y1.isFinite()) y1.coerceIn(-0.8, 1.8) else 0.0
        val cx2 = if (x2.isFinite()) x2.coerceIn(0.0, 1.0) else 0.58
        val cy2 = if (y2.isFinite()) y2.coerceIn(-0.8, 1.8) else 1.0
        val matched = DOCUMENTARY_EASINGS.firstOrNull { preset ->
            val b = preset.bezier
            b != null && b.size == 4 &&
                abs(b[0] - cx1) < 0.005 && abs(b[1] - cy1) < 0.005 &&
                abs(b[2] - cx2) < 0.005 && abs(b[3] - cy2) < 0.005
        }
        return clip.copy(
            ease = "ease",
            curveName = matched?.label ?: "Custom Bezier",
            bezier = listOf(cx1, cy1, cx2, cy2)
        )
    }

    // ------------------------------------------------------------------ Keyframe Clipboard & Batch

    /** Copies [clip]'s keyframes sorted by time and normalized relative to the first keyframe (`time = 0.0`). */
    fun copyKeyframes(clip: TimelineClip): List<Keyframe> {
        if (clip.keyframes.isEmpty()) return emptyList()
        val sorted = clip.keyframes.sortedBy { it.time }
        val origin = sorted.first().time
        return sorted.map { it.copy(time = max(0.0, it.time - origin)) }
    }

    /**
     * Inserts or replaces [copied] keyframes shifted to [localTimeSec], clamped to [target]'s duration,
     * and sorted chronologically. Existing keyframes within `0.005s` of a pasted keyframe are replaced.
     */
    fun pasteKeyframesAt(
        target: TimelineClip,
        copied: List<Keyframe>,
        localTimeSec: Double,
        assetsById: Map<String, MediaAsset>
    ): TimelineClip {
        if (copied.isEmpty()) return target
        val dur = max(MIN_CLIP_DURATION_SEC, TimelineEngine.clipDuration(target, assetsById))
        val anchor = if (localTimeSec.isFinite()) localTimeSec.coerceIn(0.0, dur) else 0.0
        val shifted = copied.map { kf ->
            val raw = if (kf.time.isFinite()) kf.time else 0.0
            kf.copy(time = (anchor + raw).coerceIn(0.0, dur))
        }
        val remaining = target.keyframes.filterNot { existing ->
            shifted.any { incoming -> abs(incoming.time - existing.time) <= 0.005 }
        }
        return target.copy(keyframes = (remaining + shifted).sortedBy { it.time })
    }

    /** Applies [keysBuilder] across all clips whose id is in [targetIds], keeping keyframes sorted. */
    fun batchApplyPresetToClips(
        clips: List<TimelineClip>,
        targetIds: Set<String>,
        keysBuilder: (TimelineClip) -> List<Keyframe>
    ): List<TimelineClip> {
        if (targetIds.isEmpty()) return clips
        return clips.map { clip ->
            if (clip.id in targetIds) {
                clip.copy(keyframes = keysBuilder(clip).sortedBy { it.time })
            } else {
                clip
            }
        }
    }

    /** Deletes the keyframe at [index], or returns [clip] unchanged if out of bounds. */
    fun deleteKeyframeAt(clip: TimelineClip, index: Int): TimelineClip {
        if (index !in clip.keyframes.indices) return clip
        return clip.copy(keyframes = clip.keyframes.filterIndexed { i, _ -> i != index })
    }

    /** Shifts all keyframes in [clip] by [deltaSec], clamped to `[0, clipDuration]`, and sorted. */
    fun shiftKeyframes(
        clip: TimelineClip,
        deltaSec: Double,
        assetsById: Map<String, MediaAsset>
    ): TimelineClip {
        if (clip.keyframes.isEmpty() || !deltaSec.isFinite()) return clip
        val dur = max(MIN_CLIP_DURATION_SEC, TimelineEngine.clipDuration(clip, assetsById))
        val shifted = clip.keyframes
            .map { kf -> kf.copy(time = (kf.time + deltaSec).coerceIn(0.0, dur)) }
            .sortedBy { it.time }
        return clip.copy(keyframes = shifted)
    }

    // ------------------------------------------------------------------ Extended Magnetic Snap

    /**
     * Finds the nearest snap target within [thresholdSec] across cross-track clip boundaries,
     * timeline markers, clip keyframes, and the playhead. Returns `null` if none qualifies.
     */
    fun findSnapTargetSecExtended(
        rawSec: Double,
        clips: List<TimelineClip>,
        markers: List<TimelineMarker>,
        playheadSec: Double,
        assetsById: Map<String, MediaAsset>,
        thresholdSec: Double,
        excludeClipId: String? = null,
        snapClips: Boolean = true,
        snapMarkers: Boolean = true,
        snapKeyframes: Boolean = true,
        snapPlayhead: Boolean = true
    ): Double? {
        if (!rawSec.isFinite() || !thresholdSec.isFinite() || thresholdSec <= 0.0) return null
        val candidates = mutableListOf<Double>()

        if (snapClips || snapKeyframes) {
            val resolved = TimelineEngine.starts(clips, assetsById)
            for (rc in resolved) {
                if (excludeClipId != null && rc.clip.id == excludeClipId) continue
                if (snapClips) {
                    candidates.add(rc.start)
                    candidates.add(rc.end)
                }
                if (snapKeyframes) {
                    for (kf in rc.clip.keyframes) {
                        val kfTime = rc.start + kf.time
                        if (kfTime.isFinite() && kfTime >= rc.start - 1e-4 && kfTime <= rc.end + 1e-4) {
                            candidates.add(max(0.0, kfTime))
                        }
                    }
                }
            }
        }

        if (snapMarkers) {
            for (marker in markers) {
                if (marker.time.isFinite() && marker.time >= 0.0) {
                    candidates.add(marker.time)
                }
            }
        }

        if (snapPlayhead && playheadSec.isFinite() && playheadSec >= 0.0) {
            candidates.add(playheadSec)
        }

        var bestTarget: Double? = null
        var bestDist = Double.MAX_VALUE
        for (c in candidates) {
            val dist = abs(c - rawSec)
            if (dist <= thresholdSec + KEYFRAME_EPS && dist < bestDist) {
                bestDist = dist
                bestTarget = c
            }
        }
        return bestTarget
    }

    // ------------------------------------------------------------------ J-Cut / L-Cut & Linked Selection

    /**
     * Premiere **J-Cut**: pre-laps [nextAudio] ahead of the video edit by [offsetSec],
     * clamped safely to timeline `0.0`, audio source `trimIn = 0.0`, and [prevClip] start.
     * If [prevClip] shares the same track as [nextAudio], trims [prevClip]'s tail to avoid overlap.
     */
    fun applyJCut(
        prevClip: TimelineClip,
        nextVideo: TimelineClip,
        nextAudio: TimelineClip?,
        offsetSec: Double = 0.75,
        assetsById: Map<String, MediaAsset>
    ): Triple<TimelineClip, TimelineClip, TimelineClip?> {
        if (nextAudio == null) return Triple(prevClip, nextVideo, null)
        val requested = if (offsetSec.isFinite()) max(0.0, offsetSec) else 0.0
        val audioSpeed = nextAudio.speed.coerceIn(0.25, 4.0)
        val maxByTimeline = max(0.0, nextAudio.startAt)
        val maxBySource = max(0.0, nextAudio.trimIn / audioSpeed)
        val maxByPrevStart = max(0.0, nextAudio.startAt - (prevClip.startAt + MIN_CLIP_DURATION_SEC))

        val sameTrackPrev = prevClip.track == nextAudio.track
        val maxByPrevLen = if (sameTrackPrev) {
            val prevDur = TimelineEngine.clipDuration(prevClip, assetsById)
            max(0.0, prevDur - MIN_CLIP_DURATION_SEC)
        } else {
            Double.POSITIVE_INFINITY
        }

        val actualShift = min(min(requested, maxByTimeline), min(maxBySource, min(maxByPrevStart, maxByPrevLen)))
            .coerceAtLeast(0.0)
        if (actualShift <= KEYFRAME_EPS) return Triple(prevClip, nextVideo, nextAudio)

        val updatedAudio = nextAudio.copy(
            startAt = max(0.0, nextAudio.startAt - actualShift),
            trimIn = max(0.0, nextAudio.trimIn - actualShift * audioSpeed)
        )
        val updatedPrev = if (sameTrackPrev) {
            val prevSpeed = prevClip.speed.coerceIn(0.25, 4.0)
            val prevAssetDur = prevClip.assetId?.let { assetsById[it]?.durationSec } ?: max(prevClip.trimOut, 30.0)
            val prevTrimOut = if (prevClip.trimOut > 0.0) prevClip.trimOut else prevAssetDur
            val minOut = prevClip.trimIn + MIN_CLIP_DURATION_SEC * prevSpeed
            prevClip.copy(trimOut = max(minOut, prevTrimOut - actualShift * prevSpeed))
        } else {
            prevClip
        }
        return Triple(updatedPrev, nextVideo, updatedAudio)
    }

    /**
     * Premiere **L-Cut**: extends [prevAudio] past the video edit by [offsetSec],
     * clamped safely to the audio asset duration and [nextClip] end.
     * If [nextClip] shares the same track as [prevAudio], trims [nextClip]'s head to avoid overlap.
     */
    fun applyLCut(
        prevVideo: TimelineClip,
        prevAudio: TimelineClip?,
        nextClip: TimelineClip,
        offsetSec: Double = 0.75,
        assetsById: Map<String, MediaAsset>
    ): Triple<TimelineClip, TimelineClip?, TimelineClip> {
        if (prevAudio == null) return Triple(prevVideo, null, nextClip)
        val requested = if (offsetSec.isFinite()) max(0.0, offsetSec) else 0.0
        val audioSpeed = prevAudio.speed.coerceIn(0.25, 4.0)
        val assetDur = prevAudio.assetId?.let { assetsById[it]?.durationSec } ?: max(prevAudio.trimOut, 30.0)
        val currentTrimOut = if (prevAudio.trimOut > 0.0) prevAudio.trimOut else assetDur
        val maxByAsset = max(0.0, (assetDur - currentTrimOut) / audioSpeed)

        val prevAudioEnd = prevAudio.startAt + TimelineEngine.clipDuration(prevAudio, assetsById)
        val nextDur = TimelineEngine.clipDuration(nextClip, assetsById)
        val nextEnd = nextClip.startAt + nextDur
        val maxByNextEnd = max(0.0, (nextEnd - MIN_CLIP_DURATION_SEC) - prevAudioEnd)

        val sameTrackNext = nextClip.track == prevAudio.track
        val maxByNextLen = if (sameTrackNext) {
            max(0.0, nextDur - MIN_CLIP_DURATION_SEC)
        } else {
            Double.POSITIVE_INFINITY
        }

        val actualShift = min(min(requested, maxByAsset), min(maxByNextEnd, maxByNextLen))
            .coerceAtLeast(0.0)
        if (actualShift <= KEYFRAME_EPS) return Triple(prevVideo, prevAudio, nextClip)

        val updatedAudio = prevAudio.copy(
            trimOut = min(assetDur, currentTrimOut + actualShift * audioSpeed)
        )
        val updatedNext = if (sameTrackNext) {
            val nextSpeed = nextClip.speed.coerceIn(0.25, 4.0)
            val nextAssetDur = nextClip.assetId?.let { assetsById[it]?.durationSec } ?: max(nextClip.trimOut, 30.0)
            val nextTrimOut = if (nextClip.trimOut > 0.0) nextClip.trimOut else nextAssetDur
            val maxIn = max(0.0, nextTrimOut - MIN_CLIP_DURATION_SEC * nextSpeed)
            nextClip.copy(
                startAt = nextClip.startAt + actualShift,
                trimIn = min(maxIn, nextClip.trimIn + actualShift * nextSpeed)
            )
        } else {
            nextClip
        }
        return Triple(prevVideo, updatedAudio, updatedNext)
    }

    /**
     * Returns the set of clip IDs linked to [clip] (always includes `clip.id`).
     * Matches visual+audio clips sharing the same `assetId` whose `startAt` values align
     * within `0.15s` and whose timeline spans overlap.
     */
    fun linkedClipIds(
        clip: TimelineClip,
        allClips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>
    ): Set<String> {
        val assetId = clip.assetId ?: return setOf(clip.id)
        if (!clip.track.isVisual && !clip.track.isAudio) return setOf(clip.id)
        val clipEnd = clip.startAt + TimelineEngine.clipDuration(clip, assetsById)
        val result = linkedSetOf(clip.id)
        val bestPartner = allClips
            .asSequence()
            .filter { other ->
                if (other.id == clip.id || other.assetId != assetId) return@filter false
                val oppositeTrackKind = (clip.track.isVisual && other.track.isAudio) ||
                    (clip.track.isAudio && other.track.isVisual)
                if (!oppositeTrackKind) return@filter false
                if (abs(other.startAt - clip.startAt) > LINKED_ALIGN_TOLERANCE_SEC + KEYFRAME_EPS) return@filter false
                val otherEnd = other.startAt + TimelineEngine.clipDuration(other, assetsById)
                other.startAt < clipEnd && otherEnd > clip.startAt
            }
            .minWithOrNull(compareBy({ abs(it.startAt - clip.startAt) }, { it.track.ordinal }))
        if (bestPartner != null) {
            result.add(bestPartner.id)
        }
        return result
    }
}
