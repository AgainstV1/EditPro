package com.editpro.ai

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.max

/** The four on-device Local AI tasks supported directly inside EditPro. */
enum class AiTask(
    val id: String,
    val label: String,
    val shortLabel: String,
    val dirName: String,
    val actionLabel: String,
    val extensions: Set<String>
) {
    FACE(
        id = "face",
        label = "Face Detect",
        shortLabel = "Face",
        dirName = "face",
        actionLabel = "Centre on face",
        extensions = setOf("tflite", "task")
    ),
    BACKGROUND(
        id = "bg",
        label = "Background Removal",
        shortLabel = "BG",
        dirName = "bg",
        actionLabel = "Remove background",
        extensions = setOf("onnx")
    ),
    TRANSCRIBE(
        id = "transcribe",
        label = "Transcription",
        shortLabel = "Captions",
        dirName = "transcribe",
        actionLabel = "Transcribe to captions",
        extensions = setOf("bin")
    ),
    DENOISE(
        id = "denoise",
        label = "Audio Denoise",
        shortLabel = "Denoise",
        dirName = "denoise",
        actionLabel = "Denoise audio",
        extensions = setOf("onnx", "bin")
    )
}

/** Indicator light states shown in Effects -> Local AI (red / yellow / green). */
enum class AiRuntimeStatus {
    OFF,      // Red: disabled, failed, or no models downloaded
    LOADING,  // Yellow: warming up / loading model(s)
    READY     // Green: on-device AI active and ready
}

enum class ModelSource(val badge: String) {
    CURATED("Curated"),
    HUGGING_FACE("HF"),
    GITHUB("GitHub")
}

data class AiModelEntry(
    val id: String,
    val name: String,
    val repo: String,
    val fileName: String,
    val task: AiTask,
    val sizeBytes: Long?,
    val downloadUrl: String,
    val source: ModelSource,
    val note: String = ""
)

data class InstalledModel(
    val task: AiTask,
    val fileName: String,
    val absolutePath: String,
    val sizeBytes: Long
)

data class AiStatusSnapshot(
    val state: AiRuntimeStatus = AiRuntimeStatus.OFF,
    val enabled: Boolean = true,
    val installedByTask: Map<AiTask, List<InstalledModel>> = emptyMap(),
    val activeByTask: Map<AiTask, String?> = emptyMap(),
    val loadedTasks: Set<AiTask> = emptySet(),
    val lastError: String? = null
) {
    val totalInstalled: Int get() = installedByTask.values.sumOf { it.size }
    val hasAnyModel: Boolean get() = totalInstalled > 0
    fun hasModelFor(task: AiTask): Boolean = !installedByTask[task].isNullOrEmpty()
    fun activeModelName(task: AiTask): String? = activeByTask[task]
        ?: installedByTask[task]?.firstOrNull()?.fileName
}

data class TranscriptSegment(val startMs: Long, val endMs: Long, val text: String)

/**
 * Pure-Kotlin helpers for Local AI model discovery, validation, SRT formatting, and versioning.
 * Kept free of `android.*` imports so every rule is unit-testable on the JVM.
 */
object AiModels {

    /** Release tag always overrides CI workflow run number. */
    fun formatVersionDisplay(baseVersion: String, ciRunNumber: Int?, releaseTag: String?): String {
        val tag = releaseTag?.trim().orEmpty()
        if (tag.isNotBlank()) return tag
        return if (ciRunNumber != null) "v$baseVersion · run #$ciRunNumber" else "v$baseVersion · dev"
    }

    fun formatModelSize(bytes: Long?): String {
        if (bytes == null || bytes <= 0L) return "Size TBD"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, if (bytes >= 10 * mb) "%.0f MB" else "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun safeModelFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringBefore('?').trim()
        return base.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "model.bin" }
    }

    fun isCompatibleModelFile(fileName: String, task: AiTask): Boolean {
        val clean = fileName.substringAfterLast('/').substringBefore('?').lowercase(Locale.US)
        if (clean.isBlank()) return false
        val ext = clean.substringAfterLast('.', "")
        if (ext !in task.extensions) return false
        return when (task) {
            AiTask.FACE -> clean.contains("face") || ext == "tflite" || ext == "task"
            AiTask.BACKGROUND -> ext == "onnx"
            AiTask.TRANSCRIBE -> ext == "bin" && clean.startsWith("ggml-") &&
                !clean.contains("-encoder") && !clean.contains("vocab") &&
                // The free whisper-android AAR supports unquantized ggml tiny/base/small models reliably.
                !clean.contains("-q4_") && !clean.contains("-q5_") && !clean.contains("-q8_")
            AiTask.DENOISE -> ext == "onnx" || (ext == "bin" && (clean.contains("rnnoise") || clean.contains("weights")))
        }
    }

    /**
     * Auto-detects the most likely [AiTask] for a user-imported model file from its extension and name.
     * Returns `null` when ambiguous (e.g. generic `model.onnx`) so the UI can ask the user once.
     */
    fun inferTaskFromFileName(fileName: String): AiTask? {
        val clean = fileName.substringAfterLast('/').substringBefore('?').lowercase(Locale.US)
        val ext = clean.substringAfterLast('.', "")
        return when (ext) {
            "tflite", "task" -> AiTask.FACE
            "bin" -> when {
                isCompatibleModelFile(clean, AiTask.TRANSCRIBE) -> AiTask.TRANSCRIBE
                clean.contains("rnnoise") || clean.contains("denoise") || clean.contains("weights") -> AiTask.DENOISE
                else -> null
            }
            "onnx" -> when {
                listOf("u2net", "silueta", "rmbg", "isnet", "modnet", "rembg", "matting", "cutout", "bg", "seg")
                    .any { clean.contains(it) } -> AiTask.BACKGROUND
                listOf("nsnet", "dtln", "denoise", "rnnoise", "noise", "deepfilter", "gtcrn", "enhance", "speech")
                    .any { clean.contains(it) } -> AiTask.DENOISE
                else -> null
            }
            else -> null
        }
    }

    fun defaultSearchQuery(task: AiTask): String = when (task) {
        AiTask.FACE -> "blazeface tflite"
        AiTask.BACKGROUND -> "u2netp onnx"
        AiTask.TRANSCRIBE -> "whisper.cpp"
        AiTask.DENOISE -> "nsnet2 onnx"
    }

    /** Small, well-known starter models users can grab with one tap right out of the box. */
    val starterModels: List<AiModelEntry> = listOf(
        // Face detection (MediaPipe BlazeFace .tflite)
        AiModelEntry(
            id = "curated:face:blazeface-short",
            name = "BlazeFace Short Range",
            repo = "junjiang/GestureFace",
            fileName = "blaze_face_short_range.tflite",
            task = AiTask.FACE,
            sizeBytes = 230_000L,
            downloadUrl = "https://huggingface.co/junjiang/GestureFace/resolve/main/blaze_face_short_range.tflite",
            source = ModelSource.CURATED,
            note = "Fastest · close-up & talking head"
        ),
        // Background removal (ONNX segmentation)
        AiModelEntry(
            id = "curated:bg:u2netp",
            name = "U²-Net Small (u2netp)",
            repo = "edgetools/u2netp",
            fileName = "u2netp.onnx",
            task = AiTask.BACKGROUND,
            sizeBytes = 4_574_861L,
            downloadUrl = "https://huggingface.co/edgetools/u2netp/resolve/main/u2netp.onnx",
            source = ModelSource.CURATED,
            note = "Smallest & fastest cutout"
        ),
        AiModelEntry(
            id = "curated:bg:silueta",
            name = "Silueta",
            repo = "danielgatis/rembg",
            fileName = "silueta.onnx",
            task = AiTask.BACKGROUND,
            sizeBytes = 44_160_000L,
            downloadUrl = "https://github.com/danielgatis/rembg/releases/download/v0.0.0/silueta.onnx",
            source = ModelSource.CURATED,
            note = "Better edges · medium size"
        ),
        AiModelEntry(
            id = "curated:bg:u2net",
            name = "U²-Net Full",
            repo = "danielgatis/rembg",
            fileName = "u2net.onnx",
            task = AiTask.BACKGROUND,
            sizeBytes = 175_900_000L,
            downloadUrl = "https://github.com/danielgatis/rembg/releases/download/v0.0.0/u2net.onnx",
            source = ModelSource.CURATED,
            note = "High detail · larger"
        ),
        // Transcription (whisper.cpp GGML .bin)
        AiModelEntry(
            id = "curated:transcribe:tiny-en",
            name = "Whisper Tiny (EN)",
            repo = "ggerganov/whisper.cpp",
            fileName = "ggml-tiny.en.bin",
            task = AiTask.TRANSCRIBE,
            sizeBytes = 77_704_715L,
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.en.bin",
            source = ModelSource.CURATED,
            note = "Fastest · English only"
        ),
        AiModelEntry(
            id = "curated:transcribe:tiny",
            name = "Whisper Tiny (Multi)",
            repo = "ggerganov/whisper.cpp",
            fileName = "ggml-tiny.bin",
            task = AiTask.TRANSCRIBE,
            sizeBytes = 77_691_713L,
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.bin",
            source = ModelSource.CURATED,
            note = "Fast · 99 languages"
        ),
        AiModelEntry(
            id = "curated:transcribe:base-en",
            name = "Whisper Base (EN)",
            repo = "ggerganov/whisper.cpp",
            fileName = "ggml-base.en.bin",
            task = AiTask.TRANSCRIBE,
            sizeBytes = 147_964_211L,
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.en.bin",
            source = ModelSource.CURATED,
            note = "Balanced · English only"
        ),
        AiModelEntry(
            id = "curated:transcribe:base",
            name = "Whisper Base (Multi)",
            repo = "ggerganov/whisper.cpp",
            fileName = "ggml-base.bin",
            task = AiTask.TRANSCRIBE,
            sizeBytes = 147_951_465L,
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.bin",
            source = ModelSource.CURATED,
            note = "Balanced · 99 languages"
        ),
        // Audio denoising (ONNX + built-in STFT fallback)
        AiModelEntry(
            id = "curated:denoise:nsnet2-sparse",
            name = "NSNet2 Sparse FP32",
            repo = "claroche1/sparse-nsnet2-checkpoints",
            fileName = "nsnet2_g_best_fp32.onnx",
            task = AiTask.DENOISE,
            sizeBytes = 8_420_000L,
            downloadUrl = "https://huggingface.co/claroche1/sparse-nsnet2-checkpoints/resolve/main/vs_butterfly_fc_s1234/g_best_fp32.onnx",
            source = ModelSource.CURATED,
            note = "Compact speech denoiser (ONNX)"
        )
    )

    /** Parses `GET https://huggingface.co/api/models?search=...&full=true&limit=...`. */
    fun parseHuggingFaceSearchJson(body: String, task: AiTask, maxPerRepo: Int = 4): List<AiModelEntry> {
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        val out = ArrayList<AiModelEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val repoId = obj.optString("id", "").trim()
            if (repoId.isBlank()) continue
            val gated = obj.opt("gated")
            if (gated == true || (gated is String && gated.isNotBlank() && gated != "false")) continue
            val siblings = obj.optJSONArray("siblings") ?: continue
            var added = 0
            for (j in 0 until siblings.length()) {
                if (added >= maxPerRepo) break
                val sib = siblings.optJSONObject(j) ?: continue
                val relPath = sib.optString("rfilename", "").trim()
                if (!isCompatibleModelFile(relPath, task)) continue
                val fileName = safeModelFileName(relPath)
                val sizeVal = sib.optLong("size", -1L).takeIf { it > 0L }
                    ?: sib.optJSONObject("lfs")?.optLong("size", -1L)?.takeIf { it > 0L }
                val prettyName = fileName.substringBeforeLast('.')
                    .replace('_', ' ')
                    .replace('-', ' ')
                    .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
                val url = "https://huggingface.co/$repoId/resolve/main/$relPath"
                out.add(
                    AiModelEntry(
                        id = "hf:${task.id}:$repoId:$relPath",
                        name = prettyName,
                        repo = repoId,
                        fileName = fileName,
                        task = task,
                        sizeBytes = sizeVal,
                        downloadUrl = url,
                        source = ModelSource.HUGGING_FACE,
                        note = repoId.substringAfterLast('/')
                    )
                )
                added++
            }
        }
        return out
    }

    /** Parses `GET https://api.github.com/search/repositories?q=...` into `owner/repo` slugs. */
    fun parseGitHubRepoSearchJson(body: String, maxRepos: Int = 6): List<String> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val items = root.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until minOf(items.length(), maxRepos)) {
            val fullName = items.optJSONObject(i)?.optString("full_name", "")?.trim().orEmpty()
            if (fullName.contains('/')) out.add(fullName)
        }
        return out
    }

    /** Parses `GET https://api.github.com/repos/{repo}/releases/latest` (or releases array). */
    fun parseGitHubReleasesJson(body: String, repo: String, task: AiTask, maxAssets: Int = 6): List<AiModelEntry> {
        val releases = if (body.trimStart().startsWith("[")) {
            runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        } else {
            val single = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
            JSONArray().put(single)
        }
        val out = ArrayList<AiModelEntry>()
        for (i in 0 until releases.length()) {
            val assets = releases.optJSONObject(i)?.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                if (out.size >= maxAssets) return out
                val a = assets.optJSONObject(j) ?: continue
                val name = a.optString("name", "").trim()
                val dl = a.optString("browser_download_url", "").trim()
                if (!dl.startsWith("https://") || !isCompatibleModelFile(name, task)) continue
                val size = a.optLong("size", -1L).takeIf { it > 0L }
                val pretty = name.substringBeforeLast('.')
                    .replace('_', ' ')
                    .replace('-', ' ')
                    .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
                out.add(
                    AiModelEntry(
                        id = "gh:${task.id}:$repo:$name",
                        name = pretty,
                        repo = repo,
                        fileName = safeModelFileName(name),
                        task = task,
                        sizeBytes = size,
                        downloadUrl = dl,
                        source = ModelSource.GITHUB,
                        note = "Release asset"
                    )
                )
            }
        }
        return out
    }

    /** Formats milliseconds into standard SRT timestamp `HH:MM:SS,mmm`. */
    fun formatSrtTimestamp(ms: Long): String {
        val clamped = max(0L, ms)
        val hours = clamped / 3_600_000L
        val minutes = (clamped % 3_600_000L) / 60_000L
        val seconds = (clamped % 60_000L) / 1_000L
        val millis = clamped % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }

    /** Converts timed transcript segments into valid SRT subtitle text. */
    fun segmentsToSrt(segments: List<TranscriptSegment>): String {
        val sb = StringBuilder()
        var idx = 1
        for (seg in segments) {
            val clean = seg.text.trim()
            if (clean.isEmpty()) continue
            val start = max(0L, seg.startMs)
            val end = max(start + 250L, seg.endMs)
            if (idx > 1) sb.append('\n')
            sb.append(idx).append('\n')
            sb.append(formatSrtTimestamp(start)).append(" --> ").append(formatSrtTimestamp(end)).append('\n')
            sb.append(clean).append('\n')
            idx++
        }
        return sb.toString()
    }

    /** Min-max normalizes a raw saliency mask into `[0, 1]`. */
    fun minMaxNormalizeMask(raw: FloatArray): FloatArray {
        if (raw.isEmpty()) return raw
        var lo = Float.POSITIVE_INFINITY
        var hi = Float.NEGATIVE_INFINITY
        for (v in raw) {
            if (!v.isFinite()) continue
            if (v < lo) lo = v
            if (v > hi) hi = v
        }
        if (!lo.isFinite() || !hi.isFinite()) return FloatArray(raw.size)
        val span = hi - lo
        if (span < 1e-6f) {
            val fill = if (hi > 0.5f) 1f else 0f
            return FloatArray(raw.size) { fill }
        }
        return FloatArray(raw.size) { i ->
            val v = raw[i]
            if (v.isFinite()) ((v - lo) / span).coerceIn(0f, 1f) else 0f
        }
    }

    /** Returns the largest normalized `[x1, y1, x2, y2]` face box by area. */
    fun pickLargestFaceBox(boxes: List<FloatArray>): FloatArray? =
        boxes.filter { it.size >= 4 && it[2] > it[0] && it[3] > it[1] }
            .maxByOrNull { (it[2] - it[0]) * (it[3] - it[1]) }
}
