package com.editpro.gpu

import android.os.Process
import android.util.Log
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Which piece of a preview copy to make next. Pure logic, unit tested. */
internal object ProxyPlan {
    const val SEGMENT_US = 10_000_000L

    fun count(durationUs: Long): Int = ((durationUs + SEGMENT_US - 1) / SEGMENT_US).toInt()

    /** Nearest to the playhead first: here, next, previous, then further out. */
    fun next(count: Int, wanted: Int, done: Set<Int>): Int? {
        val from = wanted.coerceIn(0, maxOf(0, count - 1))
        for (distance in 0 until count) {
            for (index in intArrayOf(from + distance, from - distance)) {
                if (index in 0 until count && index !in done) return index
            }
        }
        return null
    }
}

/**
 * Preview copies of videos, made in the background in 10 second pieces. Each piece is used as soon
 * as it is finished, and the original plays until then. Export never reads these files.
 */
object ProxyStore {
    internal class Piece(val path: String, val startUs: Long)

    /** Set while exporting, so the export gets the codecs to itself. */
    @Volatile
    var paused = false

    private const val MAX_BYTES = 15L * 1024 * 1024 * 1024
    private const val MIN_FREE_BYTES = 2L * 1024 * 1024 * 1024

    private class Source(val file: File, val folder: File) {
        @Volatile var durationUs = 0L
        @Volatile var wanted = 0
        @Volatile var failures = 0
        val done: MutableSet<Int> = ConcurrentHashMap.newKeySet()
        fun piece(index: Int) = File(folder, "part$index.mp4")
    }

    private val sources = ConcurrentHashMap<String, Source>()
    @Volatile private var root: File? = null
    @Volatile private var current: Source? = null
    private var worker: Thread? = null
    @Volatile private var diskFull = false

    @Synchronized
    fun init(cacheDir: File) {
        if (root != null) return
        val folder = File(cacheDir, "preview-copies").apply { mkdirs() }
        trim(folder)
        root = folder
    }

    /** Starts making a copy of this video, if not already started. Cheap to call often. */
    fun add(path: String) {
        val folder = root ?: return
        if (sources.containsKey(path)) return
        val file = File(path)
        if (!file.isFile) return
        val id = "${file.name}-${file.length()}-${file.lastModified()}".hashCode().toUInt().toString(16)
        val source = Source(file, File(folder, "$id-${file.length()}").apply { mkdirs() })
        source.folder.listFiles()?.forEach { f ->
            val index = f.name.removePrefix("part").removeSuffix(".mp4").toIntOrNull()
            if (index != null) source.done.add(index) else f.delete() // half-written leftovers
        }
        sources.putIfAbsent(path, source)
        start()
    }

    /** The finished piece covering [timeUs], or null to play the original for now. */
    internal fun lookup(path: String, timeUs: Long): Piece? {
        add(path)
        val source = sources[path] ?: return null
        val index = (timeUs / ProxyPlan.SEGMENT_US).toInt()
        source.wanted = index
        current = source
        start()
        if (index !in source.done) return null
        val file = source.piece(index)
        if (!file.exists()) { source.done.remove(index); return null }
        return Piece(file.path, index * ProxyPlan.SEGMENT_US)
    }

    private fun hasWork(source: Source) = source.failures < 3 &&
        (source.durationUs == 0L ||
            ProxyPlan.next(ProxyPlan.count(source.durationUs), source.wanted, source.done) != null)

    @Synchronized
    private fun start() {
        if (diskFull || worker != null || sources.values.none { hasWork(it) }) return
        worker = Thread({ work() }, "EditPro-Proxy").apply { isDaemon = true; start() }
    }

    private fun work() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        while (true) {
            if (paused) { Thread.sleep(500); continue }
            val source = current?.takeIf { hasWork(it) }
                ?: sources.values.firstOrNull { hasWork(it) }
                ?: break
            if ((root?.usableSpace ?: 0L) < MIN_FREE_BYTES) { diskFull = true; break }
            var temp: File? = null
            try {
                if (source.durationUs == 0L) {
                    source.durationUs = ProxyTranscoder.durationUs(source.file.path)
                    check(source.durationUs > 0L) { "unknown duration" }
                    continue
                }
                val index = ProxyPlan.next(ProxyPlan.count(source.durationUs), source.wanted, source.done)
                    ?: continue
                source.folder.mkdirs()
                val part = File(source.folder, "part$index.tmp").also { temp = it }
                val start = index * ProxyPlan.SEGMENT_US
                ProxyTranscoder.transcode(source.file.path, part, start, start + ProxyPlan.SEGMENT_US) { paused }
                // Renaming last means a piece is only ever seen when complete.
                check(part.renameTo(source.piece(index))) { "rename failed" }
                source.done.add(index)
                source.failures = 0
            } catch (e: Exception) {
                temp?.delete()
                if (!paused) {
                    source.failures++
                    Log.w("EditPro", "Preview copy failed", e)
                }
            }
        }
        synchronized(this) { worker = null }
    }

    /** Deletes the oldest videos' copies once the total is too large. */
    private fun trim(folder: File) {
        val all = folder.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        for (dir in all) {
            total += dir.listFiles()?.sumOf { it.length() } ?: 0L
            if (total > MAX_BYTES) dir.deleteRecursively()
        }
    }
}
