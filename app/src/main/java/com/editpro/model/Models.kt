package com.editpro.model

import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class AssetKind(val id: String, val label: String) {
    VIDEO("video", "▶ VIDEO"),
    AUDIO("audio", "♫ AUDIO"),
    IMAGE("image", "IMAGE"),
    COLOR("color", "SOLID");

    companion object {
        fun fromId(id: String): AssetKind = entries.find { it.id.equals(id, ignoreCase = true) } ?: VIDEO
    }
}

enum class TimelineTrack(
    val key: String,
    val label: String,
    val isVisual: Boolean,
    val isAudio: Boolean
) {
    VIDEO("video", "VIDEO 1", isVisual = true, isAudio = false),
    VIDEO2("video2", "VIDEO 2", isVisual = true, isAudio = false),
    OVERLAY("overlay", "OVERLAY", isVisual = true, isAudio = false),
    TEXT("text", "TEXT & TITLES", isVisual = false, isAudio = false),
    AUDIO("audio", "AUDIO 1", isVisual = false, isAudio = true),
    AUDIO2("audio2", "AUDIO 2", isVisual = false, isAudio = true);

    companion object {
        fun fromKey(key: String): TimelineTrack =
            entries.find { it.key.equals(key, ignoreCase = true) } ?: VIDEO
    }
}

enum class WorkspaceMode(val id: String, val label: String, val shortcutHint: String, val description: String) {
    EDIT("edit", "Normal", "Alt+1", "Normal Editing: Cut, Trim, Assemble & Text"),
    COLOR("color", "Colour", "Alt+2", "Colour Grading: 3-Way Wheels, LUTs & Live RGB Scopes"),
    MOTION("motion", "Motion", "Alt+3", "Extra Motion: Bezier Curves, 3D Rigs & Camera Optics"),
    MUSIC("music", "Music", "Alt+4", "Music Editing: 5-Band EQ, Mastering, Ducking & Beat Grid");

    fun defaultInspectorTab(): InspectorTab = when (this) {
        EDIT -> InspectorTab.CLIP
        COLOR -> InspectorTab.FX
        MOTION -> InspectorTab.MOTION
        MUSIC -> InspectorTab.AUDIO
    }
}

enum class InspectorTab(val id: String, val label: String) {
    CLIP("clip", "Clip"),
    LAYOUT("layout", "Layout"),
    MOTION("motion", "Motion"),
    FX("fx", "Effects"),
    AUDIO("audio", "Audio")
}

enum class ScopesMode(val id: String, val label: String) {
    PARADE("parade", "Parade"),
    WAVEFORM("waveform", "Luma"),
    HISTOGRAM("hist", "Hist")
}

data class TrackState(
    val locked: Boolean = false,
    val hidden: Boolean = false,
    val muted: Boolean = false,
    val solo: Boolean = false
)

data class MediaAsset(
    val id: String = generateUid(),
    val name: String,
    val mimeType: String = "",
    val kind: AssetKind,
    val sizeBytes: Long = 0L,
    val durationSec: Double = 5.0,
    val durationGuess: Boolean = false,
    val uriString: String? = null,
    val localPath: String? = null,
    val colorHex: String? = null,
    val bin: String = if (kind == AssetKind.AUDIO) "Music" else "Imported",
    val favorite: Boolean = false,
    val waveformPeaks: List<Float> = emptyList(),
    val filmstripPaths: List<String> = emptyList()
)

data class ClipFilters(
    val brightness: Double = 100.0,
    val contrast: Double = 100.0,
    val saturation: Double = 100.0,
    val blur: Double = 0.0,
    val temperature: Double = 0.0,
    val tint: Double = 0.0,
    val sharpen: Double = 0.0,
    val vignette: Double = 0.0,
    val hue: Double = 0.0,
    val sepia: Double = 0.0,
    val invert: Double = 0.0,
    val grain: Double = 0.0,
    // 3-Way Color Wheels: Lift (Shadows), Gamma (Midtones), Gain (Highlights)
    val liftR: Double = 0.0,
    val liftG: Double = 0.0,
    val liftB: Double = 0.0,
    val liftY: Double = 0.0,
    val gammaR: Double = 0.0,
    val gammaG: Double = 0.0,
    val gammaB: Double = 0.0,
    val gammaY: Double = 0.0,
    val gainR: Double = 0.0,
    val gainG: Double = 0.0,
    val gainB: Double = 0.0,
    val gainY: Double = 0.0
)

data class CameraRig(
    val tiltX: Double = 0.0,
    val swivelY: Double = 0.0,
    val shutter: Double = 180.0,
    val aberration: Double = 0.0,
    val anamorphic: Double = 0.0
)

data class Keyframe(
    val time: Double,
    val scale: Double = 100.0,
    val opacity: Double = 100.0,
    val rotation: Double = 0.0,
    val x: Double = 0.0,
    val y: Double = 0.0,
    val filters: ClipFilters = ClipFilters(),
    /** Optional cubic-bezier for the segment leaving this key; overrides the clip ease. */
    val curve: List<Double>? = null
)

data class VolumePoint(
    val time: Double,
    val value: Double = 100.0
)

data class TimelineClip(
    val id: String = generateUid(),
    val assetId: String? = null,
    val track: TimelineTrack = TimelineTrack.VIDEO,
    val startAt: Double = 0.0,
    val trimIn: Double = 0.0,
    val trimOut: Double = 5.0,
    val filters: ClipFilters = ClipFilters(),
    val rig: CameraRig = CameraRig(),
    val volume: Double = 100.0,
    val text: String = "",
    val fontSize: Int = 42,
    val fontFamily: String = "system-ui",
    val fontWeight: Int = 800,
    val textColor: String = "#ffffff",
    val textAlign: String = "center",
    val verticalPosition: String = "center",
    val strokeColor: String = "#000000",
    val strokeWidth: Float = 0f,
    /** Colour of the glow behind the text, any #RRGGBB. */
    val textGlowColor: String = "#000000",
    /** Glow strength, 0 = off. */
    val textGlowStrength: Float = 0f,
    val shadow: Boolean = true,
    val opacity: Double = 100.0,
    val scale: Double = 100.0,
    val rotation: Double = 0.0,
    val x: Double = 0.0,
    val y: Double = 0.0,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val cropLeft: Double = 0.0,
    val cropTop: Double = 0.0,
    val cropRight: Double = 0.0,
    val cropBottom: Double = 0.0,
    val fadeOut: Double = 0.0,
    val fadeInAudio: Double = 0.0,
    val fadeOutAudio: Double = 0.0,
    val transition: String = "none",
    val transitionOut: String = "none",
    val transitionDuration: Double = 0.45,
    val speed: Double = 1.0,
    val ease: String = "ease",
    val bezier: List<Double> = listOf(0.42, 0.0, 0.58, 1.0),
    val curveName: String = "Cubic Smooth",
    val equipmentName: String = "",
    val audioPresetName: String = "",
    val blendMode: String = "normal",
    val cornerRadius: Int = 0,
    val audioEq: List<Double> = listOf(0.0, 0.0, 0.0, 0.0, 0.0), // 60Hz, 250Hz, 1kHz, 4kHz, 12kHz
    val audioPan: Double = 0.0,
    val audioComp: Double = 0.0,
    val audioDeess: Double = 0.0,
    val audioReverb: Double = 0.0,
    val keyframes: List<Keyframe> = emptyList(),
    val volumeKeyframes: List<VolumePoint> = emptyList(),
    val label: String = "Clip"
)

data class ResolvedClip(
    val clip: TimelineClip,
    val start: Double,
    val duration: Double
) {
    val end: Double get() = start + duration
}

data class AnimatedProperties(
    val scale: Double,
    val opacity: Double,
    val rotation: Double,
    val x: Double,
    val y: Double,
    val filters: ClipFilters
)

data class TimelineMarker(
    val time: Double,
    val label: String
)

data class ProjectSettings(
    val width: Int = 1280,
    val height: Int = 720,
    val fps: Int = 30
)

data class ExportSettings(
    val engine: String = "turbo", // "turbo" (Native MediaCodec Hardware) or "software"
    val aspect: String = "landscape", // landscape (16:9), portrait (9:16), square (1:1), classic (4:3)
    val resolution: String = "1280x720", // 1280x720, 1920x1080, 854x480
    val fps: Int = 30,
    val crf: Int = 23,
    val audioDucking: Boolean = true,
    val androidLowRamGuard: Boolean = true,
    val rangeInSec: Double? = null,
    val rangeOutSec: Double? = null
) {
    fun resolvedDimensions(deviceRamGb: Int = 8): Pair<Int, Int> {
        val parts = resolution.split("x")
        var w = parts.getOrNull(0)?.toIntOrNull() ?: 1280
        var h = parts.getOrNull(1)?.toIntOrNull() ?: 720
        when (aspect) {
            "portrait" -> if (w > h) { val tmp = w; w = h; h = tmp }
            "square" -> { val side = min(w, h); w = side; h = side }
            "classic" -> { h = (w * 3.0 / 4.0).roundToInt() }
        }
        if (androidLowRamGuard && deviceRamGb <= 4 && w > 1280) {
            val ratio = 1280.0 / w
            w = 1280
            h = ((h * ratio / 2.0).roundToInt() * 2)
        }
        // Ensure even dimensions for H.264 YUV420P hardware encoder compatibility
        w = max(16, (w / 2) * 2)
        h = max(16, (h / 2) * 2)
        return w to h
    }
}

data class RenderJob(
    val id: String = generateUid(),
    val name: String,
    val clips: List<TimelineClip>,
    val markers: List<TimelineMarker>,
    val settings: ExportSettings,
    val range: Pair<Double, Double>? = null,
    val queueIndex: Int? = null
)

data class EditorSnapshot(
    val clips: List<TimelineClip>,
    val markers: List<TimelineMarker>,
    val playhead: Double,
    val selectedClipId: String?,
    val projectName: String,
    val duration: Double,
    val settings: ProjectSettings
)

fun generateUid(): String = UUID.randomUUID().toString().replace("-", "").take(16)

fun formatTimecode(seconds: Double): String {
    val t = max(0.0, if (seconds.isFinite()) seconds else 0.0)
    val m = floor(t / 60.0).toInt()
    val s = floor(t % 60.0).toInt()
    val cs = floor((t % 1.0) * 100.0).toInt()
    return "%02d:%02d.%02d".format(m, s, cs)
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "—"
    return if (bytes < 1048576L) {
        "${(bytes / 1024.0).roundToInt()} KB"
    } else {
        "%.1f MB".format(bytes / 1048576.0)
    }
}

object TimelineEngine {

    /**
     * Clamps edge crop percentages so each side stays in `0..49%` and opposite pairs never exceed
     * `95%` (preventing a clip from collapsing to zero width/height).
     */
    fun clampCrop(left: Double, top: Double, right: Double, bottom: Double): DoubleArray {
        val l = left.takeIf { it.isFinite() }?.coerceIn(0.0, 49.0) ?: 0.0
        val r = right.takeIf { it.isFinite() }?.coerceIn(0.0, minOf(49.0, 95.0 - l)) ?: 0.0
        val t = top.takeIf { it.isFinite() }?.coerceIn(0.0, 49.0) ?: 0.0
        val b = bottom.takeIf { it.isFinite() }?.coerceIn(0.0, minOf(49.0, 95.0 - t)) ?: 0.0
        return doubleArrayOf(l, t, r, b)
    }

    fun clipDuration(clip: TimelineClip, assetsById: Map<String, MediaAsset>): Double {
        val rawAssetDur = clip.assetId?.let { assetsById[it]?.durationSec } ?: 5.0
        val assetDur = if (rawAssetDur.isFinite() && rawAssetDur > 0.0) rawAssetDur else 5.0
        val trimIn = if (clip.trimIn.isFinite()) max(0.0, clip.trimIn) else 0.0
        val trimOut = if (clip.trimOut.isFinite() && clip.trimOut > 0.0) clip.trimOut else assetDur
        val speed = if (clip.speed.isFinite()) clip.speed.coerceIn(0.25, 4.0) else 1.0
        val raw = trimOut - trimIn
        return max(0.1, raw / speed)
    }

    fun sourceSpanDuration(clip: TimelineClip, assetsById: Map<String, MediaAsset>): Double {
        val rawAssetDur = clip.assetId?.let { assetsById[it]?.durationSec } ?: 5.0
        val assetDur = if (rawAssetDur.isFinite() && rawAssetDur > 0.0) rawAssetDur else 5.0
        val trimIn = if (clip.trimIn.isFinite()) max(0.0, clip.trimIn) else 0.0
        val trimOut = if (clip.trimOut.isFinite() && clip.trimOut > 0.0) clip.trimOut else assetDur
        return max(0.1, trimOut - trimIn)
    }

    fun starts(clips: List<TimelineClip>, assetsById: Map<String, MediaAsset>): List<ResolvedClip> {
        var cursor = 0.0
        return clips.map { c ->
            val dur = clipDuration(c, assetsById)
            val st = if (c.startAt.isFinite()) max(0.0, c.startAt) else cursor
            cursor = max(cursor, st + dur)
            ResolvedClip(clip = c, start = st, duration = dur)
        }.sortedBy { it.start }
    }

    /**
     * Returns visible visual clips active at [playheadSec] in deterministic z-order
     * (VIDEO -> VIDEO2 -> OVERLAY, then chronological start).
     * Uses half-open `[start, end)` when another clip follows immediately on the same track so
     * exact edit points never double-render or flash the outgoing clip.
     */
    fun activeVisualLayers(
        resolvedClips: List<ResolvedClip>,
        playheadSec: Double,
        trackStates: Map<TimelineTrack, TrackState>
    ): List<ResolvedClip> {
        val t = if (playheadSec.isFinite()) playheadSec else 0.0
        val candidates = resolvedClips.filter { rc ->
            rc.clip.track.isVisual &&
                trackStates[rc.clip.track]?.hidden != true &&
                t >= rc.start &&
                t <= rc.end
        }
        return candidates
            .filter { rc ->
                if (t < rc.end) true
                else candidates.none { other ->
                    other.clip.id != rc.clip.id &&
                        other.clip.track == rc.clip.track &&
                        abs(other.start - rc.end) <= 0.001
                }
            }
            .sortedWith(compareBy({ it.clip.track.ordinal }, { it.start }))
    }

    fun calcProjectDuration(clips: List<TimelineClip>, assetsById: Map<String, MediaAsset>): Double {
        return starts(clips, assetsById).maxOfOrNull { it.end } ?: 0.0
    }

    /**
     * Exact native port of EditPro's `resolveTimelineStart`:
     * 1. Magnetic snapping to neighboring clip edges on the same track and playhead within 11px threshold.
     * 2. Multi-pass non-overlapping collision resolution in the direction of travel.
     */
    fun resolveTimelineStart(
        desired: Double,
        duration: Double,
        track: TimelineTrack,
        clipId: String,
        scalePxPerSec: Double,
        direction: Double,
        allClips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>,
        playhead: Double,
        magneticSnap: Boolean,
        /** Text lane of a clip; the two text lanes are separate layers and may overlap. */
        laneOf: (TimelineClip) -> Int = { 0 }
    ): Double {
        var s = max(0.0, desired)
        val resolvedAll = starts(allClips, assetsById)
        val selfLane = allClips.firstOrNull { it.id == clipId }?.let(laneOf) ?: 0
        val others = resolvedAll
            .filter {
                it.clip.id != clipId && it.clip.track == track &&
                    (track != TimelineTrack.TEXT || laneOf(it.clip) == selfLane)
            }
            .sortedBy { it.start }
        // Everything on the other layers: never blocks, only pulls the edge into line.
        val otherLayers = resolvedAll.filter { it.clip.id != clipId && it.clip.track != track }

        if (magneticSnap && scalePxPerSec > 0.0) {
            data class SnapCandidate(val start: Double, val distPx: Double)
            val candidates = mutableListOf<SnapCandidate>()
            for (q in others) {
                candidates.add(SnapCandidate(q.start - duration, abs((s + duration - q.start) * scalePxPerSec)))
                candidates.add(SnapCandidate(q.end, abs((s - q.end) * scalePxPerSec)))
            }
            candidates.add(SnapCandidate(playhead, abs((s - playhead) * scalePxPerSec)))
            val best = candidates.filter { it.distPx <= 11.0 }.minByOrNull { it.distPx }
            if (best != null) {
                s = max(0.0, best.start)
            } else {
                // A lighter pull from the layers above and below: line this clip's head or tail
                // up with theirs (head to head, tail to tail, or a cut point).
                val cross = mutableListOf<SnapCandidate>()
                for (q in otherLayers) {
                    cross.add(SnapCandidate(q.start, abs((s - q.start) * scalePxPerSec)))
                    cross.add(SnapCandidate(q.end, abs((s - q.end) * scalePxPerSec)))
                    cross.add(SnapCandidate(q.start - duration, abs((s + duration - q.start) * scalePxPerSec)))
                    cross.add(SnapCandidate(q.end - duration, abs((s + duration - q.end) * scalePxPerSec)))
                }
                val pull = cross.filter { it.distPx <= 7.0 }.minByOrNull { it.distPx }
                if (pull != null) s = max(0.0, pull.start)
            }
        }

        // Clips on the same layer may touch, but must never overlap.
        for (pass in 0 until (others.size + 2)) {
            val hit = others.find { q ->
                s < q.end - 0.001 && (s + duration) > q.start + 0.001
            } ?: break
            s = when {
                direction > 0 -> hit.end
                direction < 0 -> max(0.0, hit.start - duration)
                else -> {
                    val leftCandidate = max(0.0, hit.start - duration)
                    val rightCandidate = hit.end
                    if (abs(s - leftCandidate) <= abs(s - rightCandidate)) leftCandidate else rightCandidate
                }
            }
        }
        return max(0.0, s)
    }

    /**
     * Returns `(minStart, maxEnd)` bounds for [clipId] on [track] imposed by its immediate
     * neighboring clips on that track. `maxEnd` is `Double.POSITIVE_INFINITY` when no clip
     * follows on the same track.
     */
    fun furthestBoundsOnTrack(
        clipId: String,
        track: TimelineTrack,
        allClips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>
    ): Pair<Double, Double> {
        val resolvedAll = starts(allClips, assetsById)
        val self = resolvedAll.find { it.clip.id == clipId }
        val others = resolvedAll
            .filter { it.clip.id != clipId && it.clip.track == track }
            .sortedBy { it.start }
        if (self == null) {
            return 0.0 to Double.POSITIVE_INFINITY
        }
        val prevEnd = others
            .filter { it.end <= self.start + 0.001 || (it.start < self.start && it.end < self.end) }
            .maxOfOrNull { it.end } ?: 0.0
        val nextStart = others
            .filter { it.start >= self.end - 0.001 || (it.start > self.start && it.end > self.end) }
            .minOfOrNull { it.start } ?: Double.POSITIVE_INFINITY
        return max(0.0, prevEnd) to max(max(0.0, prevEnd), nextStart)
    }

    /**
     * Clamps a clip trim request `[desiredStart, desiredEnd]` so it can never overlap neighboring
     * clips on the same track and always preserves at least [minDuration] seconds (when space allows).
     */
    fun clampTrimBounds(
        clipId: String,
        desiredStart: Double,
        desiredEnd: Double,
        track: TimelineTrack,
        allClips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>,
        minDuration: Double = 0.1
    ): Pair<Double, Double> {
        val (minStart, maxEnd) = furthestBoundsOnTrack(clipId, track, allClips, assetsById)
        val safeStart = if (desiredStart.isFinite()) desiredStart else minStart
        val safeEnd = if (desiredEnd.isFinite()) desiredEnd else max(safeStart + minDuration, minStart + minDuration)

        var start = safeStart.coerceAtLeast(minStart)
        var end = if (maxEnd.isFinite()) safeEnd.coerceAtMost(maxEnd) else safeEnd
        if (maxEnd.isFinite() && maxEnd - minStart <= minDuration) {
            return minStart to max(minStart + 0.01, maxEnd)
        }
        if (end - start < minDuration) {
            val orig = starts(allClips, assetsById).find { it.clip.id == clipId }
            val movingHead = orig != null && abs(safeEnd - orig.end) <= 0.001
            if (movingHead) {
                start = max(minStart, end - minDuration)
            } else {
                end = if (maxEnd.isFinite()) min(maxEnd, start + minDuration) else start + minDuration
                if (end - start < minDuration) {
                    start = max(minStart, end - minDuration)
                }
            }
        }
        return start to end
    }

    /**
     * Moves a chunk of selected clips together by [deltaSec] horizontally (clamped so no selected
     * clip goes below `0.0` or overlaps any non-selected clip on its track).
     * Returns the updated clip list.
     */
    fun moveClipChunk(
        allClips: List<TimelineClip>,
        selectedIds: Set<String>,
        deltaSec: Double,
        assetsById: Map<String, MediaAsset>,
        lockedTracks: Set<TimelineTrack> = emptySet()
    ): List<TimelineClip> {
        if (selectedIds.isEmpty() || !deltaSec.isFinite() || abs(deltaSec) < 1e-6) return allClips
        val movable = allClips.filter { it.id in selectedIds && it.track !in lockedTracks }
        if (movable.isEmpty()) return allClips
        val movableIds = movable.map { it.id }.toSet()
        val resolvedAll = starts(allClips, assetsById)
        val nonSelected = resolvedAll.filter { it.clip.id !in movableIds }

        // Clamp delta so earliest movable clip never crosses 0.0
        var clampedDelta = deltaSec
        val minStart = movable.minOf { it.startAt }
        if (minStart + clampedDelta < 0.0) clampedDelta = -minStart

        // Clamp delta so no movable clip overlaps a stationary clip on its same track
        for (rc in resolvedAll.filter { it.clip.id in movableIds }) {
            val others = nonSelected.filter { it.clip.track == rc.clip.track }
            if (clampedDelta < 0.0) {
                val leftWall = others.filter { it.end <= rc.start + 0.001 }.maxOfOrNull { it.end } ?: 0.0
                val maxNeg = leftWall - rc.start
                if (clampedDelta < maxNeg) clampedDelta = maxNeg
            } else if (clampedDelta > 0.0) {
                val rightWall = others.filter { it.start >= rc.end - 0.001 }.minOfOrNull { it.start }
                if (rightWall != null) {
                    val maxPos = rightWall - rc.end
                    if (clampedDelta > maxPos) clampedDelta = maxPos
                }
            }
        }
        if (abs(clampedDelta) < 1e-6) return allClips
        return allClips.map { c ->
            if (c.id in movableIds) c.copy(startAt = max(0.0, c.startAt + clampedDelta)) else c
        }
    }

    /**
     * Exact Newton-Raphson solver for cubic-bezier(x1, y1, x2, y2) velocity curves.
     */
    fun evalCubicBezier(t: Double, x1: Double, y1: Double, x2: Double, y2: Double): Double {
        val u = if (t.isFinite()) t.coerceIn(0.0, 1.0) else 0.0
        val cx1 = if (x1.isFinite()) x1.coerceIn(0.0, 1.0) else 0.0
        val cx2 = if (x2.isFinite()) x2.coerceIn(0.0, 1.0) else 1.0
        val cy1 = if (y1.isFinite()) y1 else 0.0
        val cy2 = if (y2.isFinite()) y2 else 1.0
        var s = u
        for (i in 0 until 8) {
            val inv = 1.0 - s
            val x = 3.0 * inv * inv * s * cx1 + 3.0 * inv * s * s * cx2 + s * s * s - u
            val dx = 3.0 * inv * inv * cx1 + 6.0 * inv * s * (cx2 - cx1) + 3.0 * s * s * (1.0 - cx2)
            if (abs(dx) < 1e-5) break
            s = (s - x / dx).coerceIn(0.0, 1.0)
        }
        val inv = 1.0 - s
        return 3.0 * inv * inv * s * cy1 + 3.0 * inv * s * s * cy2 + s * s * s
    }

    /**
     * Evaluates keyframe-interpolated transform and filter properties at clip-local time `localTimeSec`.
     */
    fun animatedProps(clip: TimelineClip, localTimeSec: Double): AnimatedProperties {
        val base = AnimatedProperties(
            scale = clip.scale,
            opacity = clip.opacity,
            rotation = clip.rotation,
            x = clip.x,
            y = clip.y,
            filters = clip.filters
        )
        val ks = clip.keyframes.sortedBy { it.time }
        if (ks.isEmpty()) return base

        fun toProps(k: Keyframe) = AnimatedProperties(
            scale = k.scale,
            opacity = k.opacity,
            rotation = k.rotation,
            x = k.x,
            y = k.y,
            filters = k.filters
        )

        var left: Keyframe? = null
        var right: Keyframe? = null
        for (k in ks) {
            if (k.time <= localTimeSec) {
                left = k
            } else {
                right = k
                break
            }
        }
        if (left == null) return toProps(right!!)
        if (right == null) return toProps(left)

        var u = ((localTimeSec - left.time) / max(0.001, right.time - left.time)).coerceIn(0.0, 1.0)
        val own = left.curve
        if (own != null && own.size == 4) {
            u = evalCubicBezier(u, own[0], own[1], own[2], own[3])
        } else if (clip.bezier.size == 4 && clip.ease == "ease") {
            u = evalCubicBezier(u, clip.bezier[0], clip.bezier[1], clip.bezier[2], clip.bezier[3])
        } else {
            u = when (clip.ease) {
                "ease" -> u * u * (3.0 - 2.0 * u)
                "in" -> u * u
                "out" -> 1.0 - (1.0 - u) * (1.0 - u)
                "hold" -> 0.0
                else -> u
            }
        }

        fun lerp(a: Double, b: Double): Double = a + (b - a) * u
        val lf = left.filters
        val rf = right.filters

        return AnimatedProperties(
            scale = lerp(left.scale, right.scale),
            opacity = lerp(left.opacity, right.opacity),
            rotation = lerp(left.rotation, right.rotation),
            x = lerp(left.x, right.x),
            y = lerp(left.y, right.y),
            filters = ClipFilters(
                brightness = lerp(lf.brightness, rf.brightness),
                contrast = lerp(lf.contrast, rf.contrast),
                saturation = lerp(lf.saturation, rf.saturation),
                blur = lerp(lf.blur, rf.blur),
                temperature = lerp(lf.temperature, rf.temperature),
                tint = lerp(lf.tint, rf.tint),
                sharpen = lerp(lf.sharpen, rf.sharpen),
                vignette = lerp(lf.vignette, rf.vignette),
                hue = lerp(lf.hue, rf.hue),
                sepia = lerp(lf.sepia, rf.sepia),
                invert = lerp(lf.invert, rf.invert),
                grain = lerp(lf.grain, rf.grain),
                liftR = lerp(lf.liftR, rf.liftR),
                liftG = lerp(lf.liftG, rf.liftG),
                liftB = lerp(lf.liftB, rf.liftB),
                liftY = lerp(lf.liftY, rf.liftY),
                gammaR = lerp(lf.gammaR, rf.gammaR),
                gammaG = lerp(lf.gammaG, rf.gammaG),
                gammaB = lerp(lf.gammaB, rf.gammaB),
                gammaY = lerp(lf.gammaY, rf.gammaY),
                gainR = lerp(lf.gainR, rf.gainR),
                gainG = lerp(lf.gainG, rf.gainG),
                gainB = lerp(lf.gainB, rf.gainB),
                gainY = lerp(lf.gainY, rf.gainY)
            )
        )
    }

    /**
     * Computes piecewise-linear volume automation gain [0.0 .. 2.0] at `localTimeSec`.
     */
    fun automationGain(clip: TimelineClip, localTimeSec: Double): Double {
        val pts = clip.volumeKeyframes.sortedBy { it.time }
        if (pts.isEmpty()) return 1.0
        val t = max(0.0, localTimeSec)
        if (t <= pts.first().time) return (pts.first().value / 100.0).coerceIn(0.0, 2.0)
        if (t >= pts.last().time) return (pts.last().value / 100.0).coerceIn(0.0, 2.0)
        for (i in 1 until pts.size) {
            if (t <= pts[i].time) {
                val a = pts[i - 1]
                val b = pts[i]
                val p = (t - a.time) / max(0.001, b.time - a.time)
                val v = a.value + (b.value - a.value) * p
                return (v / 100.0).coerceIn(0.0, 2.0)
            }
        }
        return 1.0
    }

    /**
     * Computes combined audio fade-in, fade-out, and automation envelope multiplier.
     */
    fun audioEnvelope(clip: TimelineClip, localTimeSec: Double, clipDurationSec: Double): Double {
        val d = max(0.1, clipDurationSec)
        val fi = max(0.0, clip.fadeInAudio)
        val fo = max(0.0, clip.fadeOutAudio)
        var g = 1.0
        if (fi > 0.0) g *= (localTimeSec / fi).coerceIn(0.0, 1.0)
        if (fo > 0.0) g *= ((d - localTimeSec) / fo).coerceIn(0.0, 1.0)
        return g * automationGain(clip, localTimeSec)
    }

    /**
     * Parses SubRip (.srt) subtitle content into TimelineClip items on the TEXT track.
     */
    fun parseSrtToClips(srtContent: String): List<TimelineClip> {
        val blocks = srtContent.replace("\r", "").trim().split(Regex("\\n\\s*\\n"))
        val result = mutableListOf<TimelineClip>()
        val timeRegex = Regex("(?:(\\d+):)?(\\d{2}):(\\d{2})[,.](\\d{3})")

        fun parseTime(raw: String): Double {
            val match = timeRegex.find(raw) ?: return 0.0
            val hours = match.groupValues[1].toDoubleOrNull() ?: 0.0
            val mins = match.groupValues[2].toDoubleOrNull() ?: 0.0
            val secs = match.groupValues[3].toDoubleOrNull() ?: 0.0
            val millis = match.groupValues[4].toDoubleOrNull() ?: 0.0
            return hours * 3600.0 + mins * 60.0 + secs + millis / 1000.0
        }

        var count = 0
        for (block in blocks) {
            val lines = block.split("\n")
            val ti = lines.indexOfFirst { it.contains("-->") }
            if (ti < 0) continue
            val pair = lines[ti].split("-->").map { it.trim() }
            if (pair.size < 2) continue
            val start = parseTime(pair[0])
            val end = parseTime(pair[1])
            val text = lines.drop(ti + 1)
                .joinToString("\n")
                .replace(Regex("<[^>]+>"), "")
                .trim()
            if (text.isEmpty() || end <= start) continue
            count++
            result.add(
                TimelineClip(
                    id = generateUid(),
                    assetId = null,
                    track = TimelineTrack.TEXT,
                    startAt = start,
                    trimIn = 0.0,
                    trimOut = end - start,
                    text = text,
                    fontSize = 30,
                    fontFamily = "system-ui",
                    fontWeight = 700,
                    textColor = "#ffffff",
                    textAlign = "center",
                    verticalPosition = "bottom",
                    strokeColor = "#000000",
                    strokeWidth = 1f,
                    shadow = true,
                    label = "Subtitle $count"
                )
            )
        }
        return result
    }
}
