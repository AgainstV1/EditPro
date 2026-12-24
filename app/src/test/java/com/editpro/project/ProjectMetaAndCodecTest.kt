package com.editpro.project

import com.editpro.model.MediaAsset
import com.editpro.model.AssetKind
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineMarker
import com.editpro.model.TimelineTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class ProjectMetaAndCodecTest {

    @Test
    fun projectMeta_fullRoundTrip() {
        val original = ProjectMeta(
            version = 1,
            fontIdByClipId = mapOf("c1" to "inter_bold", "c2" to "custom:serif.ttf"),
            textLaneByClipId = mapOf("c1" to 0, "c2" to 1),
            markerMetaByTimeKey = mapOf(
                "0" to MarkerMeta(colorIndex = 0, note = "Opening", isChapter = true),
                "15250" to MarkerMeta(colorIndex = 2, note = "Check citation", isChapter = false)
            ),
            textStyleByClipId = mapOf(
                "c1" to TextStyleMeta(
                    bgHex = "#101418",
                    bgAlpha = 0.85f,
                    bgRadiusDp = 8f,
                    bgPadH = 14f,
                    bgPadV = 6f,
                    shadow = false,
                    templateId = "lower_third_left",
                    animIn = "slide_in"
                ),
                "c2" to TextStyleMeta(bgHex = null, shadow = true)
            ),
            audioMix = AudioMixMeta(
                trackGainByKey = mapOf("audio" to 1.15f, "audio2" to 0.7f),
                trackPanByKey = mapOf("audio" to -0.2f, "audio2" to 0.35f),
                duckingEnabled = true,
                duckAmountDb = -11f,
                duckSensitivity = 0.65f,
                duckFadeMs = 800,
                normalizeTargetLufs = -16f
            ),
            adjustmentClipIds = setOf("adj1", "adj2"),
            activeLookId = "teal-and-orange",
            activeTransitionId = "page-turn",
            activeSimpleTransitionId = "cross-dissolve",
            markInSec = 1.5,
            markOutSec = 42.25,
            useGpuExport = false,
            exportAspect = "portrait",
            exportResolution = "1920x1080",
            exportFps = 60,
            trackHiddenKeys = setOf("video2"),
            trackMutedKeys = setOf("audio2"),
            trackLockedKeys = setOf("video"),
            trackSoloKeys = setOf("audio"),
            waveformPeaksByAssetId = mapOf("a1" to listOf(0.1f, 0.5f, 0.95f, 0.2f))
        )

        val restored = ProjectMeta.fromJson(original.toJson())

        assertEquals(original, restored)
    }

    @Test
    fun projectMeta_defaultsAndCorruptJsonFallback() {
        val defaults = ProjectMeta()
        val roundTripped = ProjectMeta.fromJson(defaults.toJson())
        assertEquals(defaults, roundTripped)
        assertNull(roundTripped.activeLookId)
        assertNull(roundTripped.markInSec)
        assertNull(roundTripped.exportFps)

        assertEquals(defaults, ProjectMeta.fromJson(""))
        assertEquals(defaults, ProjectMeta.fromJson("   "))
        assertEquals(defaults, ProjectMeta.fromJson("{not valid json"))
        assertEquals(defaults, ProjectMeta.fromJson("[]"))

        val partialCorrupt = ProjectMeta.fromJson(
            """
            {
              "version": 1,
              "activeLookId": "noir-bw",
              "fontIdByClipId": "invalid-type",
              "markerMetaByTimeKey": {
                "500": "bad-entry",
                "1000": { "colorIndex": 3, "note": "Valid", "isChapter": false }
              },
              "adjustmentClipIds": ["adjA", 123, ""],
              "exportFps": null,
              "markInSec": "oops"
            }
            """.trimIndent()
        )
        assertEquals("noir-bw", partialCorrupt.activeLookId)
        assertTrue(partialCorrupt.fontIdByClipId.isEmpty())
        assertEquals(1, partialCorrupt.markerMetaByTimeKey.size)
        assertEquals(MarkerMeta(3, "Valid", false), partialCorrupt.markerMetaByTimeKey["1000"])
        assertEquals(setOf("adjA"), partialCorrupt.adjustmentClipIds)
        assertNull(partialCorrupt.exportFps)
        assertNull(partialCorrupt.markInSec)
    }

    @Test
    fun projectMeta_nonFiniteFloatsHandledSafely() {
        val meta = ProjectMeta(
            audioMix = AudioMixMeta(
                trackGainByKey = mapOf("audio" to Float.NaN, "audio2" to 0.5f),
                duckAmountDb = Float.POSITIVE_INFINITY
            ),
            waveformPeaksByAssetId = mapOf("a1" to listOf(0.2f, Float.NaN, 0.8f))
        )
        val restored = ProjectMeta.fromJson(meta.toJson())
        assertFalse(restored.audioMix.trackGainByKey.containsKey("audio"))
        assertEquals(0.5f, restored.audioMix.trackGainByKey["audio2"])
        assertEquals(-9f, restored.audioMix.duckAmountDb, 1e-4f)
        assertEquals(listOf(0.2f, 0f, 0.8f), restored.waveformPeaksByAssetId["a1"])
    }

    @Test
    fun projectMetaStore_saveLoadDeleteAndCorruptFile() {
        val dir = Files.createTempDirectory("editpro-meta-test").toFile()
        try {
            val name = "Doc: Episode / 01?"
            assertFalse(ProjectMetaStore.exists(dir, name))
            assertEquals(ProjectMeta(), ProjectMetaStore.load(dir, name))

            val meta = ProjectMeta(
                activeLookId = "kodak-warm",
                markInSec = 2.0,
                markOutSec = 10.0,
                textStyleByClipId = mapOf("t1" to TextStyleMeta(bgHex = "#000000", bgAlpha = 0.6f))
            )
            assertTrue(ProjectMetaStore.save(dir, name, meta))
            assertTrue(ProjectMetaStore.exists(dir, name))
            val expectedFile = ProjectMetaStore.metaFile(dir, name)
            assertTrue(expectedFile.name.endsWith(".editpro.meta.json"))
            assertEquals(meta, ProjectMetaStore.load(dir, name))

            expectedFile.writeText("{corrupt json!!!")
            assertEquals(ProjectMeta(), ProjectMetaStore.load(dir, name))

            assertTrue(ProjectMetaStore.delete(dir, name))
            assertFalse(ProjectMetaStore.exists(dir, name))
            assertFalse(ProjectMetaStore.delete(dir, name))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun srt_exportImportAndShiftRoundTrip() {
        val clips = listOf(
            TimelineClip(
                id = "t2",
                track = TimelineTrack.TEXT,
                startAt = 4.25,
                trimIn = 0.0,
                trimOut = 2.5,
                text = "Second line one\nSecond line two"
            ),
            TimelineClip(
                id = "v1",
                assetId = "assetV",
                track = TimelineTrack.VIDEO,
                startAt = 0.0,
                trimIn = 0.0,
                trimOut = 10.0,
                text = "Should be ignored"
            ),
            TimelineClip(
                id = "t1",
                track = TimelineTrack.TEXT,
                startAt = 1.0,
                trimIn = 0.0,
                trimOut = 2.0,
                text = "First cue"
            ),
            TimelineClip(
                id = "tEmpty",
                track = TimelineTrack.TEXT,
                startAt = 8.0,
                trimIn = 0.0,
                trimOut = 1.0,
                text = "   "
            )
        )
        val assets = mapOf(
            "assetV" to MediaAsset(id = "assetV", name = "clip.mp4", kind = AssetKind.VIDEO, durationSec = 10.0)
        )

        val srt = SubtitleAndChapterCodec.exportSrt(clips, assets)
        assertFalse(srt.startsWith("\uFEFF"))
        val expected = """
            1
            00:00:01,000 --> 00:00:03,000
            First cue

            2
            00:00:04,250 --> 00:00:06,750
            Second line one
            Second line two
            
        """.trimIndent()
        assertEquals(expected, srt)

        // Round-trip parse with UTF-8 BOM and positive shift
        val parsed = SubtitleAndChapterCodec.parseSrt("\uFEFF$srt", shiftSec = 2.0)
        assertEquals(2, parsed.size)
        assertEquals(TimelineTrack.TEXT, parsed[0].track)
        assertEquals(3.0, parsed[0].startAt, 1e-4)
        assertEquals(2.0, parsed[0].trimOut, 1e-4)
        assertEquals("First cue", parsed[0].text)
        assertEquals(6.25, parsed[1].startAt, 1e-4)
        assertEquals(2.5, parsed[1].trimOut, 1e-4)

        // Negative shift clamps to >= 0 and drops cues fully before 0
        val shiftedNeg = SubtitleAndChapterCodec.parseSrt(srt, shiftSec = -3.5)
        assertEquals(1, shiftedNeg.size)
        assertEquals(0.75, shiftedNeg[0].startAt, 1e-4)
        assertEquals(2.5, shiftedNeg[0].trimOut, 1e-4)

        val clampedStart = SubtitleAndChapterCodec.parseSrt(srt, shiftSec = -2.0)
        assertEquals(2, clampedStart.size)
        assertEquals(0.0, clampedStart[0].startAt, 1e-4)
        assertEquals(1.0, clampedStart[0].trimOut, 1e-4)
        assertEquals(2.25, clampedStart[1].startAt, 1e-4)
    }

    @Test
    fun srt_exportTimestampRoundingAndEmpty() {
        assertEquals("", SubtitleAndChapterCodec.exportSrt(emptyList()))
        assertEquals("00:00:02,000", SubtitleAndChapterCodec.formatSrtTimestamp(1.9999))
        assertEquals("01:02:03,456", SubtitleAndChapterCodec.formatSrtTimestamp(3723.456))
    }

    @Test
    fun subtitleLint_netflixQcRules() {
        val good = listOf(
            TimelineClip(
                id = "ok1",
                track = TimelineTrack.TEXT,
                startAt = 0.0,
                trimIn = 0.0,
                trimOut = 2.5,
                text = "Short clean subtitle\non two lines."
            ),
            TimelineClip(
                id = "ok2",
                track = TimelineTrack.TEXT,
                startAt = 2.5 + (2.0 / 24.0),
                trimIn = 0.0,
                trimOut = 2.0,
                text = "Exactly two frames later."
            )
        )
        assertTrue(SubtitleAndChapterCodec.lintSubtitles(good).isEmpty())

        val bad = listOf(
            TimelineClip(
                id = "cLine",
                track = TimelineTrack.TEXT,
                startAt = 0.0,
                trimIn = 0.0,
                trimOut = 3.0,
                text = "1234567890123456789012345678901234567890123" // 43 chars
            ),
            TimelineClip(
                id = "cLines",
                track = TimelineTrack.TEXT,
                startAt = 4.0,
                trimIn = 0.0,
                trimOut = 4.0,
                text = "One\nTwo\nThree"
            ),
            TimelineClip(
                id = "cFastShort",
                track = TimelineTrack.TEXT,
                startAt = 9.0,
                trimIn = 0.0,
                trimOut = 0.5,
                text = "Too fast and brief" // 18 chars in 0.5s = 36 CPS, < 0.833s
            ),
            TimelineClip(
                id = "cGap",
                track = TimelineTrack.TEXT,
                startAt = 9.54, // gap = 0.04s < 0.0833s
                trimIn = 0.0,
                trimOut = 7.5, // > 7.0s
                text = "Long cue."
            )
        )
        val issues = SubtitleAndChapterCodec.lintSubtitles(bad)
        val codes = issues.map { it.clipId to it.code }.toSet()

        assertTrue(("cLine" to SubtitleLintCode.LINE_TOO_LONG) in codes)
        assertTrue(("cLines" to SubtitleLintCode.TOO_MANY_LINES) in codes)
        assertTrue(("cFastShort" to SubtitleLintCode.DURATION_TOO_SHORT) in codes)
        assertTrue(("cFastShort" to SubtitleLintCode.READING_SPEED_TOO_FAST) in codes)
        assertTrue(("cFastShort" to SubtitleLintCode.GAP_TOO_SHORT) in codes)
        assertTrue(("cGap" to SubtitleLintCode.DURATION_TOO_LONG) in codes)
    }

    @Test
    fun youTubeChapters_validAndAutoIntro() {
        val markers = listOf(
            TimelineMarker(15.0, "The Setup"),
            TimelineMarker(72.0, "Archive Footage"),
            TimelineMarker(125.0, "Conclusion")
        )
        val res = SubtitleAndChapterCodec.exportYouTubeChapters(markers, durationSec = 180.0)
        assertTrue(res.validForYouTube)
        assertEquals(1, res.warnings.size)
        assertTrue(res.warnings[0].contains("00:00 Intro"))
        assertEquals(
            "00:00 Intro\n00:15 The Setup\n01:12 Archive Footage\n02:05 Conclusion",
            res.text
        )
    }

    @Test
    fun youTubeChapters_edgeCasesAndHoursFormat() {
        // Empty markers
        val empty = SubtitleAndChapterCodec.exportYouTubeChapters(emptyList(), durationSec = 60.0)
        assertFalse(empty.validForYouTube)
        assertEquals("", empty.text)
        assertTrue(empty.warnings.isNotEmpty())

        // Too few chapters
        val two = SubtitleAndChapterCodec.exportYouTubeChapters(
            listOf(TimelineMarker(0.0, "Intro"), TimelineMarker(20.0, "End")),
            durationSec = 60.0
        )
        assertFalse(two.validForYouTube)
        assertTrue(two.warnings.any { it.contains("at least 3") })

        // Gap < 10s + final chapter < 10s
        val tight = SubtitleAndChapterCodec.exportYouTubeChapters(
            listOf(
                TimelineMarker(0.0, "Intro"),
                TimelineMarker(8.0, "TooSoon"),
                TimelineMarker(55.0, "ShortTail")
            ),
            durationSec = 60.0
        )
        assertFalse(tight.validForYouTube)
        assertEquals(2, tight.warnings.size)

        // onlyChapterMarkers filters out non-chapter markers
        val m1 = TimelineMarker(0.0, "Intro")
        val m2 = TimelineMarker(20.0, "Fix typo")
        val m3 = TimelineMarker(40.0, "Main")
        val m4 = TimelineMarker(70.0, "Outro")
        val metaMap = mapOf(
            ProjectMeta.markerTimeKeyString(20.0) to MarkerMeta(colorIndex = 1, note = "typo", isChapter = false)
        )
        val filtered = SubtitleAndChapterCodec.exportYouTubeChapters(
            listOf(m1, m2, m3, m4),
            durationSec = 100.0,
            markerMetaByTimeKey = metaMap,
            onlyChapterMarkers = true
        )
        assertTrue(filtered.validForYouTube)
        assertEquals("00:00 Intro\n00:40 Main\n01:10 Outro", filtered.text)

        // HH:MM:SS format when duration >= 3600s
        val longRes = SubtitleAndChapterCodec.exportYouTubeChapters(
            listOf(
                TimelineMarker(0.0, "Start"),
                TimelineMarker(1805.0, "Act II"),
                TimelineMarker(3661.0, "Epilogue")
            ),
            durationSec = 4000.0
        )
        assertTrue(longRes.validForYouTube)
        assertTrue(longRes.warnings.isEmpty())
        assertEquals("00:00:00 Start\n00:30:05 Act II\n01:01:01 Epilogue", longRes.text)
    }
}
