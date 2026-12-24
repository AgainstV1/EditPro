package com.editpro.project

import com.editpro.model.MediaAsset
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineMarker
import com.editpro.model.TimelineTrack
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToLong

enum class SubtitleLintCode {
    LINE_TOO_LONG,
    TOO_MANY_LINES,
    READING_SPEED_TOO_FAST,
    DURATION_TOO_SHORT,
    DURATION_TOO_LONG,
    GAP_TOO_SHORT
}

enum class SubtitleLintSeverity {
    WARNING,
    ERROR
}

data class SubtitleLintIssue(
    val clipId: String,
    val code: SubtitleLintCode,
    val severity: SubtitleLintSeverity = SubtitleLintSeverity.WARNING,
    val message: String,
    val actualValue: Double,
    val limitValue: Double
)

data class ChapterExportResult(
    val text: String,
    val warnings: List<String>,
    val validForYouTube: Boolean
)

object SubtitleAndChapterCodec {
    const val MAX_CHARS_PER_LINE = 42
    const val MAX_LINES = 2
    const val MAX_CHARS_PER_SEC = 20.0
    const val MIN_DURATION_SEC = 0.833
    const val MAX_DURATION_SEC = 7.0
    const val MIN_GAP_FRAMES_24FPS = 2
    const val MIN_GAP_SEC = MIN_GAP_FRAMES_24FPS / 24.0
    const val YOUTUBE_MIN_CHAPTERS = 3
    const val YOUTUBE_MIN_CHAPTER_SEC = 10.0

    private const val EPS = 1e-6

    fun exportSrt(
        clips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset> = emptyMap(),
        shiftSec: Double = 0.0
    ): String {
        val safeShift = if (shiftSec.isFinite()) shiftSec else 0.0
        val cues = TimelineEngine.starts(
            clips.filter { it.track == TimelineTrack.TEXT && it.text.isNotBlank() },
            assetsById
        )
            .sortedWith(compareBy({ it.start }, { it.end }))
            .mapNotNull { rc ->
                val start = max(0.0, rc.start + safeShift)
                val end = max(0.0, rc.end + safeShift)
                val body = normalizeLines(rc.clip.text).trim()
                if (body.isEmpty() || end <= start + EPS) null else Triple(start, end, body)
            }

        if (cues.isEmpty()) return ""

        return buildString {
            cues.forEachIndexed { idx, (start, end, body) ->
                if (idx > 0) append("\n\n")
                append(idx + 1)
                append('\n')
                append(formatSrtTimestamp(start))
                append(" --> ")
                append(formatSrtTimestamp(end))
                append('\n')
                append(body)
            }
            append('\n')
        }
    }

    fun parseSrt(
        raw: String,
        shiftSec: Double = 0.0,
        track: TimelineTrack = TimelineTrack.TEXT
    ): List<TimelineClip> {
        val cleaned = raw.removePrefix("\uFEFF")
        if (cleaned.isBlank()) return emptyList()
        val safeShift = if (shiftSec.isFinite()) shiftSec else 0.0
        val parsed = runCatching { TimelineEngine.parseSrtToClips(cleaned) }.getOrDefault(emptyList())
        return parsed.mapNotNull { clip ->
            val origStart = if (clip.startAt.isFinite()) clip.startAt else 0.0
            val origDur = max(0.0, clip.trimOut - clip.trimIn)
            val shiftedStart = max(0.0, origStart + safeShift)
            val shiftedEnd = max(0.0, origStart + origDur + safeShift)
            val shiftedDur = shiftedEnd - shiftedStart
            if (shiftedDur <= EPS) {
                null
            } else {
                clip.copy(
                    track = track,
                    startAt = shiftedStart,
                    trimIn = 0.0,
                    trimOut = shiftedDur
                )
            }
        }
    }

    fun lintSubtitles(
        clips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset> = emptyMap()
    ): List<SubtitleLintIssue> {
        val resolved = TimelineEngine.starts(
            clips.filter { it.track == TimelineTrack.TEXT && it.text.isNotBlank() },
            assetsById
        ).sortedWith(compareBy({ it.start }, { it.end }))

        val issues = mutableListOf<SubtitleLintIssue>()

        for (i in resolved.indices) {
            val rc = resolved[i]
            val clipId = rc.clip.id
            val lines = normalizeLines(rc.clip.text).trim().split('\n')
            val dur = rc.duration

            if (lines.size > MAX_LINES) {
                issues.add(
                    SubtitleLintIssue(
                        clipId = clipId,
                        code = SubtitleLintCode.TOO_MANY_LINES,
                        severity = SubtitleLintSeverity.ERROR,
                        message = "${lines.size} lines (max $MAX_LINES)",
                        actualValue = lines.size.toDouble(),
                        limitValue = MAX_LINES.toDouble()
                    )
                )
            }

            lines.forEachIndexed { lineIdx, line ->
                if (line.length > MAX_CHARS_PER_LINE) {
                    issues.add(
                        SubtitleLintIssue(
                            clipId = clipId,
                            code = SubtitleLintCode.LINE_TOO_LONG,
                            severity = SubtitleLintSeverity.WARNING,
                            message = "Line ${lineIdx + 1} has ${line.length} chars (max $MAX_CHARS_PER_LINE)",
                            actualValue = line.length.toDouble(),
                            limitValue = MAX_CHARS_PER_LINE.toDouble()
                        )
                    )
                }
            }

            val totalChars = lines.sumOf { it.length }
            val cps = if (dur > EPS) totalChars / dur else Double.POSITIVE_INFINITY
            if (cps > MAX_CHARS_PER_SEC + EPS) {
                issues.add(
                    SubtitleLintIssue(
                        clipId = clipId,
                        code = SubtitleLintCode.READING_SPEED_TOO_FAST,
                        severity = SubtitleLintSeverity.WARNING,
                        message = String.format(Locale.US, "%.1f CPS (max %.0f)", cps, MAX_CHARS_PER_SEC),
                        actualValue = cps,
                        limitValue = MAX_CHARS_PER_SEC
                    )
                )
            }

            if (dur < MIN_DURATION_SEC - EPS) {
                issues.add(
                    SubtitleLintIssue(
                        clipId = clipId,
                        code = SubtitleLintCode.DURATION_TOO_SHORT,
                        severity = SubtitleLintSeverity.WARNING,
                        message = String.format(Locale.US, "Duration %.2fs (min %.3fs)", dur, MIN_DURATION_SEC),
                        actualValue = dur,
                        limitValue = MIN_DURATION_SEC
                    )
                )
            } else if (dur > MAX_DURATION_SEC + EPS) {
                issues.add(
                    SubtitleLintIssue(
                        clipId = clipId,
                        code = SubtitleLintCode.DURATION_TOO_LONG,
                        severity = SubtitleLintSeverity.WARNING,
                        message = String.format(Locale.US, "Duration %.2fs (max %.1fs)", dur, MAX_DURATION_SEC),
                        actualValue = dur,
                        limitValue = MAX_DURATION_SEC
                    )
                )
            }

            if (i + 1 < resolved.size) {
                val next = resolved[i + 1]
                val gap = next.start - rc.end
                if (gap < MIN_GAP_SEC - EPS) {
                    val isOverlap = gap < -EPS
                    val msg = if (isOverlap) {
                        String.format(Locale.US, "Overlaps next cue by %.3fs", -gap)
                    } else {
                        String.format(
                            Locale.US,
                            "Gap %.3fs to next cue (min 2 frames / %.3fs)",
                            gap,
                            MIN_GAP_SEC
                        )
                    }
                    issues.add(
                        SubtitleLintIssue(
                            clipId = clipId,
                            code = SubtitleLintCode.GAP_TOO_SHORT,
                            severity = if (isOverlap) SubtitleLintSeverity.ERROR else SubtitleLintSeverity.WARNING,
                            message = msg,
                            actualValue = gap,
                            limitValue = MIN_GAP_SEC
                        )
                    )
                }
            }
        }

        return issues
    }

    fun exportYouTubeChapters(
        markers: List<TimelineMarker>,
        durationSec: Double,
        markerMetaByTimeKey: Map<String, MarkerMeta> = emptyMap(),
        onlyChapterMarkers: Boolean = false
    ): ChapterExportResult {
        val safeDuration = if (durationSec.isFinite() && durationSec > 0.0) durationSec else 0.0
        val warnings = mutableListOf<String>()

        data class ChapterEntry(val timeSec: Double, val label: String)

        val filtered = markers
            .filter { it.time.isFinite() }
            .filter { m ->
                if (!onlyChapterMarkers) return@filter true
                val key = ProjectMeta.markerTimeKeyString(m.time)
                markerMetaByTimeKey[key]?.isChapter ?: true
            }
            .map { m ->
                val t = max(0.0, m.time)
                val cleanLabel = m.label.replace(Regex("[\\r\\n\\t]+"), " ").trim()
                ChapterEntry(t, cleanLabel)
            }
            .sortedBy { it.timeSec }

        if (filtered.isEmpty()) {
            warnings.add("YouTube requires at least $YOUTUBE_MIN_CHAPTERS chapters (found 0)")
            return ChapterExportResult(text = "", warnings = warnings, validForYouTube = false)
        }

        val entries = mutableListOf<ChapterEntry>()
        if (filtered.first().timeSec > 0.5) {
            entries.add(ChapterEntry(0.0, "Intro"))
            warnings.add("First marker starts after 00:00; added 00:00 Intro")
        }
        filtered.forEachIndexed { idx, entry ->
            val t = if (entries.isEmpty() && idx == 0 && entry.timeSec <= 0.5) 0.0 else entry.timeSec
            val label = entry.label.ifEmpty { "Chapter ${entries.size + 1}" }
            entries.add(ChapterEntry(t, label))
        }

        val maxMarkerSec = entries.maxOf { it.timeSec }
        val useHours = safeDuration >= 3600.0 || maxMarkerSec >= 3600.0

        val stamped = entries.map { entry ->
            val sec = floor(entry.timeSec + EPS).toLong()
            sec to entry.label
        }

        var valid = true
        if (stamped.first().first != 0L) {
            valid = false
            warnings.add("First chapter must start at 00:00")
        }
        if (stamped.size < YOUTUBE_MIN_CHAPTERS) {
            valid = false
            warnings.add("YouTube requires at least $YOUTUBE_MIN_CHAPTERS chapters (found ${stamped.size})")
        }

        for (i in 0 until stamped.size - 1) {
            val gap = stamped[i + 1].first - stamped[i].first
            if (gap < YOUTUBE_MIN_CHAPTER_SEC.toLong()) {
                valid = false
                warnings.add(
                    "Chapter \"${stamped[i].second}\" is ${gap}s long (minimum 10s required)"
                )
            }
        }

        if (safeDuration > 0.0) {
            val lastGap = safeDuration - stamped.last().first.toDouble()
            if (lastGap < YOUTUBE_MIN_CHAPTER_SEC - EPS) {
                valid = false
                val rounded = floor(max(0.0, lastGap) + EPS).toLong()
                warnings.add(
                    "Final chapter \"${stamped.last().second}\" is ${rounded}s long (minimum 10s to end required)"
                )
            }
        }

        val text = stamped.joinToString("\n") { (sec, label) ->
            "${formatChapterTimestamp(sec, useHours)} $label"
        }

        return ChapterExportResult(
            text = text,
            warnings = warnings,
            validForYouTube = valid
        )
    }

    fun formatSrtTimestamp(seconds: Double): String {
        val totalMs = (max(0.0, if (seconds.isFinite()) seconds else 0.0) * 1000.0).roundToLong()
        val hours = totalMs / 3_600_000L
        val remAfterH = totalMs % 3_600_000L
        val mins = remAfterH / 60_000L
        val remAfterM = remAfterH % 60_000L
        val secs = remAfterM / 1_000L
        val ms = remAfterM % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, mins, secs, ms)
    }

    fun formatChapterTimestamp(totalSeconds: Long, useHours: Boolean): String {
        val s = max(0L, totalSeconds)
        val hours = s / 3600L
        val mins = (s % 3600L) / 60L
        val secs = s % 60L
        return if (useHours) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs)
        } else {
            val totalMins = s / 60L
            String.format(Locale.US, "%02d:%02d", totalMins, secs)
        }
    }

    private fun normalizeLines(text: String): String =
        text.replace("\r\n", "\n").replace("\r", "\n")
}
