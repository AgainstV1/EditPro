package com.editpro.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import android.util.LruCache
import java.io.File
import java.io.FileInputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Deterministic animated-GIF decoder and frame cache for both live preview scrubbing and MP4 export.
 *
 * Uses `android.graphics.Movie` so any timeline timestamp `tSec` renders the exact looped animation
 * frame (unlike wall-clock `AnimatedImageDrawable`). Falls back cleanly to static `BitmapFactory`
 * decoding if a file is not animated or fails to parse as a `Movie`.
 */
object AnimatedGifCache {

    private data class CachedMovie(
        @Suppress("DEPRECATION") val movie: Movie,
        val durationMs: Int,
        val width: Int,
        val height: Int
    )

    private val movieLock = Any()
    private val movieCache = object : LruCache<String, CachedMovie>(8) {}

    // Cache decoded frames keyed by path + 40ms bucket + maxDim (~25fps GIF cadence)
    private val frameLock = Any()
    private val frameCache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    /** Pure-Kotlin magic-byte check for GIF87a / GIF89a headers. */
    fun isGifHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 6) return false
        val sig = String(bytes, 0, 6, Charsets.US_ASCII)
        return sig == "GIF87a" || sig == "GIF89a"
    }

    /** Pure-Kotlin extension check for `.gif` paths. */
    fun isGifPath(path: String?): Boolean =
        !path.isNullOrBlank() && path.substringAfterLast('.', "").equals("gif", ignoreCase = true)

    fun isGifFile(file: File): Boolean {
        if (isGifPath(file.name)) return true
        if (!file.isFile || file.length() < 6L) return false
        return runCatching {
            val hdr = ByteArray(6)
            FileInputStream(file).use { it.read(hdr) == 6 && isGifHeader(hdr) }
        }.getOrDefault(false)
    }

    /** Pure-Kotlin loop helper mapping any timeline millisecond offset into `[0, durationMs)`. */
    fun loopTimeMs(rawTimeMs: Long, durationMs: Int): Int {
        if (durationMs <= 0) return 0
        val mod = rawTimeMs % durationMs.toLong()
        return (if (mod < 0L) mod + durationMs.toLong() else mod).toInt()
    }

    @Suppress("DEPRECATION")
    private fun loadMovie(path: String): CachedMovie? {
        synchronized(movieLock) {
            movieCache.get(path)?.let { return it }
        }
        val file = File(path)
        if (!file.isFile || file.length() <= 0L) return null
        val movie = runCatching {
            FileInputStream(file).use { Movie.decodeStream(it) }
        }.getOrNull() ?: return null
        val w = movie.width()
        val h = movie.height()
        if (w <= 0 || h <= 0) return null
        val dur = movie.duration().takeIf { it > 0 } ?: 1000
        val entry = CachedMovie(movie, dur, w, h)
        synchronized(movieLock) {
            movieCache.put(path, entry)
        }
        return entry
    }

    /** Returns the GIF animation duration in seconds, or `null` if unreadable/non-GIF. */
    fun probeGifDurationSec(file: File): Double? {
        if (!isGifFile(file)) return null
        val entry = loadMovie(file.absolutePath) ?: return null
        return max(0.5, entry.durationMs / 1000.0)
    }

    /**
     * Renders the animated GIF frame at [timeSec] (looped over the GIF's duration), scaled to fit
     * within [maxDim] on the longest side.
     */
    @Suppress("DEPRECATION")
    fun frameAt(path: String, timeSec: Double, maxDim: Int = 960): Bitmap? {
        val file = File(path)
        if (!file.isFile) return null
        val entry = loadMovie(path) ?: return runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
        val loopedMs = loopTimeMs((max(0.0, timeSec) * 1000.0).toLong(), entry.durationMs)
        val bucketMs = (loopedMs / 40) * 40
        val key = "$path:$bucketMs:$maxDim"
        synchronized(frameLock) {
            frameCache.get(key)?.takeUnless { it.isRecycled }?.let { return it }
        }

        val scale = if (max(entry.width, entry.height) > maxDim) {
            maxDim.toFloat() / max(entry.width, entry.height).toFloat()
        } else 1f
        val outW = max(1, (entry.width * scale).roundToInt())
        val outH = max(1, (entry.height * scale).roundToInt())

        val bmp = runCatching {
            val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.TRANSPARENT)
            synchronized(entry.movie) {
                canvas.save()
                canvas.scale(scale, scale)
                entry.movie.setTime(bucketMs)
                entry.movie.draw(canvas, 0f, 0f)
                canvas.restore()
            }
            out
        }.getOrNull() ?: return runCatching { BitmapFactory.decodeFile(path) }.getOrNull()

        synchronized(frameLock) {
            frameCache.put(key, bmp)
        }
        return bmp
    }

    fun clear() {
        synchronized(movieLock) { movieCache.evictAll() }
        synchronized(frameLock) { frameCache.evictAll() }
    }
}
