package com.editpro.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Manages app-private model storage (`filesDir/ai-models/`), live Hugging Face + GitHub model
 * scanning, and HTTPS model downloads with progress reporting. Zero storage permissions required.
 */
object AiModelStore {

    private const val ROOT_DIR = "ai-models"
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 12_000
    private const val DOWNLOAD_READ_TIMEOUT_MS = 60_000
    private const val MAX_REDIRECTS = 6
    private const val USER_AGENT = "EditPro-Android/1.0"

    fun rootDir(context: Context): File =
        File(context.filesDir, ROOT_DIR).apply { mkdirs() }

    fun taskDir(context: Context, task: AiTask): File =
        File(rootDir(context), task.dirName).apply { mkdirs() }

    fun scanInstalled(context: Context): Map<AiTask, List<InstalledModel>> {
        val map = LinkedHashMap<AiTask, List<InstalledModel>>()
        for (task in AiTask.entries) {
            val dir = taskDir(context, task)
            val files = dir.listFiles()?.filter { f ->
                f.isFile && f.length() > 0L && !f.name.endsWith(".part") &&
                    AiModels.isCompatibleModelFile(f.name, task)
            }?.sortedBy { it.name.lowercase() }.orEmpty()
            map[task] = files.map {
                InstalledModel(
                    task = task,
                    fileName = it.name,
                    absolutePath = it.absolutePath,
                    sizeBytes = it.length()
                )
            }
        }
        return map
    }

    fun resolveActiveModelFile(context: Context, task: AiTask): File? {
        val installed = scanInstalled(context)[task].orEmpty()
        if (installed.isEmpty()) return null
        val preferred = AiPrefs.getActiveModel(context, task)
        val picked = installed.firstOrNull { it.fileName == preferred } ?: installed.first()
        if (preferred != picked.fileName) {
            AiPrefs.setActiveModel(context, task, picked.fileName)
        }
        return File(picked.absolutePath).takeIf { it.isFile && it.length() > 0L }
    }

    fun deleteModel(context: Context, task: AiTask, fileName: String): Boolean {
        val target = File(taskDir(context, task), AiModels.safeModelFileName(fileName))
        val deleted = !target.exists() || target.delete()
        if (AiPrefs.getActiveModel(context, task) == fileName) {
            val next = scanInstalled(context)[task]?.firstOrNull()?.fileName
            AiPrefs.setActiveModel(context, task, next)
        }
        return deleted
    }

    /** Thrown when an imported model file extension/name does not uniquely identify its [AiTask]. */
    class AmbiguousModelTaskException(val displayName: String) :
        IllegalArgumentException("Select a model type for $displayName")

    fun queryDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = c.getString(idx)?.trim()
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "model.bin"
    }

    /**
     * Copies a user-selected model [Uri] into app-private storage, auto-detecting its [AiTask]
     * from filename/extension (or using [explicitTask] if supplied), and marks it active.
     */
    fun importModelFromUri(
        context: Context,
        uri: Uri,
        explicitTask: AiTask? = null
    ): Result<InstalledModel> = runCatching {
        val rawName = queryDisplayName(context, uri)
        val safeName = AiModels.safeModelFileName(rawName)
        val task = explicitTask
            ?: AiModels.inferTaskFromFileName(safeName)
            ?: throw AmbiguousModelTaskException(safeName)
        require(AiModels.isCompatibleModelFile(safeName, task)) {
            "Unsupported file '$safeName' for ${task.label} (${task.extensions.joinToString(", ") { ".$it" }})"
        }
        val dir = taskDir(context, task)
        val finalFile = File(dir, safeName)
        val partFile = File(dir, "$safeName.part")
        if (partFile.exists()) partFile.delete()
        try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Could not open selected file")
            stream.use { input ->
                partFile.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            }
            if (partFile.length() <= 0L) {
                throw IllegalStateException("Selected model file is empty")
            }
            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            AiPrefs.setActiveModel(context, task, finalFile.name)
            InstalledModel(
                task = task,
                fileName = finalFile.name,
                absolutePath = finalFile.absolutePath,
                sizeBytes = finalFile.length()
            )
        } catch (t: Throwable) {
            if (partFile.exists()) partFile.delete()
            throw t
        }
    }

    /**
     * Searches curated starter models plus live Hugging Face Hub and GitHub Releases APIs.
     * Results are filtered strictly to compatible on-device formats for [task].
     */
    fun searchModels(task: AiTask, rawQuery: String): List<AiModelEntry> {
        val q = rawQuery.trim()
        val effectiveQuery = q.ifBlank { AiModels.defaultSearchQuery(task) }
        val results = LinkedHashMap<String, AiModelEntry>()

        // 1. Curated starter entries first so new users always see reliable small options immediately.
        for (item in AiModels.starterModels) {
            if (item.task != task) continue
            if (q.isBlank() ||
                item.name.contains(q, ignoreCase = true) ||
                item.fileName.contains(q, ignoreCase = true) ||
                item.repo.contains(q, ignoreCase = true) ||
                item.note.contains(q, ignoreCase = true)
            ) {
                results[item.downloadUrl] = item
            }
        }

        // 2. Live Hugging Face API query
        val hfEnc = URLEncoder.encode(effectiveQuery, "UTF-8")
        val hfUrl = "https://huggingface.co/api/models?search=$hfEnc&full=true&limit=10&sort=downloads"
        val hfJson = httpGetText(hfUrl)
        if (hfJson != null) {
            val hfItems = AiModels.parseHuggingFaceSearchJson(hfJson, task, maxPerRepo = 4)
            var headChecks = 0
            for (entry in hfItems) {
                if (results.containsKey(entry.downloadUrl)) continue
                val sized = if (entry.sizeBytes == null && headChecks < 6) {
                    headChecks++
                    entry.copy(sizeBytes = httpContentLength(entry.downloadUrl))
                } else entry
                results[sized.downloadUrl] = sized
                if (results.size >= 24) break
            }
        }

        // 3. Live GitHub repo search + release asset scan
        if (results.size < 24) {
            val ghEnc = URLEncoder.encode(effectiveQuery, "UTF-8")
            val ghSearch = httpGetText(
                "https://api.github.com/search/repositories?q=$ghEnc&sort=stars&per_page=5",
                accept = "application/vnd.github+json"
            )
            val repos = if (ghSearch != null) AiModels.parseGitHubRepoSearchJson(ghSearch, maxRepos = 4) else emptyList()
            for (repo in repos) {
                val relJson = httpGetText(
                    "https://api.github.com/repos/$repo/releases?per_page=3",
                    accept = "application/vnd.github+json"
                ) ?: continue
                for (entry in AiModels.parseGitHubReleasesJson(relJson, repo, task, maxAssets = 4)) {
                    if (!results.containsKey(entry.downloadUrl)) {
                        results[entry.downloadUrl] = entry
                    }
                    if (results.size >= 28) break
                }
                if (results.size >= 28) break
            }
        }

        return results.values.toList()
    }

    /** Downloads a model over HTTPS into app-private storage and marks it active for its task. */
    fun downloadModel(
        context: Context,
        entry: AiModelEntry,
        onProgress: (Float) -> Unit
    ): Result<File> = runCatching {
        require(entry.downloadUrl.startsWith("https://")) { "Only HTTPS downloads are allowed" }
        val dir = taskDir(context, entry.task)
        val finalName = AiModels.safeModelFileName(entry.fileName)
        val finalFile = File(dir, finalName)
        val partFile = File(dir, "$finalName.part")
        if (partFile.exists()) partFile.delete()

        val conn = openFollowingRedirects(entry.downloadUrl, DOWNLOAD_READ_TIMEOUT_MS)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Download failed (HTTP $code)")
            }
            val total = conn.contentLengthLong.takeIf { it > 0L } ?: entry.sizeBytes ?: -1L
            var received = 0L
            conn.inputStream.use { input ->
                partFile.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var lastEmit = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        received += read
                        val now = System.currentTimeMillis()
                        if (total > 0L && now - lastEmit >= 120L) {
                            onProgress((received.toFloat() / total.toFloat()).coerceIn(0f, 0.99f))
                            lastEmit = now
                        }
                    }
                    out.flush()
                }
            }
            if (partFile.length() <= 0L) {
                partFile.delete()
                throw IllegalStateException("Downloaded file was empty")
            }
            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            AiPrefs.setActiveModel(context, entry.task, finalFile.name)
            onProgress(1f)
            finalFile
        } finally {
            conn.disconnect()
        }
    }.onFailure {
        val partFile = File(taskDir(context, entry.task), "${AiModels.safeModelFileName(entry.fileName)}.part")
        if (partFile.exists()) partFile.delete()
    }

    private fun openFollowingRedirects(startUrl: String, readTimeoutMs: Int, method: String = "GET"): HttpURLConnection {
        var current = startUrl
        repeat(MAX_REDIRECTS) {
            val url = URL(current)
            require(url.protocol.equals("https", ignoreCase = true)) { "Blocked non-HTTPS redirect" }
            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Redirect missing Location header")
                current = if (loc.startsWith("http")) loc else URL(url, loc).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun httpGetText(url: String, accept: String = "application/json"): String? = runCatching {
        val conn = openFollowingRedirects(url, READ_TIMEOUT_MS)
        try {
            conn.setRequestProperty("Accept", accept)
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else null
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun httpContentLength(url: String): Long? = runCatching {
        val conn = openFollowingRedirects(url, CONNECT_TIMEOUT_MS, method = "HEAD")
        try {
            if (conn.responseCode in 200..299) {
                conn.contentLengthLong.takeIf { it > 0L }
            } else null
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
