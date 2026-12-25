package com.editpro.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Asynchronous, memory-bounded image and video-frame cache for preview and media library tiles.
 */
object MediaBitmapCache {

    // Adaptive heap-based byte budget (12 MB–48 MB) instead of an unbounded entry count.
    private val maxCacheBytes: Int = (Runtime.getRuntime().maxMemory() / 10L)
        .coerceIn(12L * 1024L * 1024L, 48L * 1024L * 1024L)
        .toInt()

    private val cache = object : LruCache<String, ImageBitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width.toLong() * value.height.toLong() * 4L).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    }

    fun getCached(key: String): ImageBitmap? = synchronized(cache) { cache.get(key) }

    private fun putCached(key: String, bmp: ImageBitmap) {
        synchronized(cache) { cache.put(key, bmp) }
    }

    fun clear() {
        synchronized(cache) { cache.evictAll() }
    }

    suspend fun loadImage(path: String?, maxDim: Int = 1280): ImageBitmap? {
        if (path.isNullOrBlank()) return null
        val key = "img:$path@$maxDim"
        getCached(key)?.let { return it }

        return withContext(Dispatchers.IO) {
            val file = File(path)
            if (!file.exists()) return@withContext null
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                val srcW = bounds.outWidth
                val srcH = bounds.outHeight
                if (srcW <= 0 || srcH <= 0) return@withContext null

                var sample = 1
                while (srcW / sample > maxDim * 2 || srcH / sample > maxDim * 2) {
                    sample *= 2
                }

                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = BitmapFactory.decodeFile(path, opts) ?: return@withContext null
                val imageBmp = decoded.asImageBitmap()
                putCached(key, imageBmp)
                imageBmp
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                clear()
                null
            }
        }
    }

    suspend fun loadVideoFrame(
        path: String?,
        sourceTimeSec: Double,
        filmstripPaths: List<String>,
        durationSec: Double,
        maxWidth: Int = 960
    ): ImageBitmap? {
        val clampedTime = max(0.0, sourceTimeSec)
        val bucketMs = ((clampedTime * 4.0).roundToInt() * 250L).coerceAtLeast(0L)

        if (!path.isNullOrBlank()) {
            val key = "vid:$path@$bucketMs"
            getCached(key)?.let { return it }

            val extracted = withContext(Dispatchers.IO) {
                val file = File(path)
                if (!file.exists()) return@withContext null
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(path)
                    val frame = retriever.getFrameAtTime(
                        bucketMs * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    ) ?: return@withContext null

                    val scaled = if (frame.width > maxWidth && frame.width > 0) {
                        val targetH = max(1, (frame.height * (maxWidth.toFloat() / frame.width)).roundToInt())
                        Bitmap.createScaledBitmap(frame, maxWidth, targetH, true).also {
                            if (it != frame) frame.recycle()
                        }
                    } else {
                        frame
                    }
                    val imageBmp = scaled.asImageBitmap()
                    putCached(key, imageBmp)
                    imageBmp
                } catch (_: Exception) {
                    null
                } catch (_: OutOfMemoryError) {
                    clear()
                    null
                } finally {
                    try {
                        retriever.release()
                    } catch (_: Exception) {
                    }
                }
            }
            if (extracted != null) return extracted
        }

        // Fallback to nearest extracted filmstrip frame if available
        if (filmstripPaths.isNotEmpty()) {
            val progress = if (durationSec > 0.0) (clampedTime / durationSec).coerceIn(0.0, 0.999) else 0.0
            val idx = min(filmstripPaths.lastIndex, (progress * filmstripPaths.size).toInt().coerceAtLeast(0))
            return loadImage(filmstripPaths[idx], maxDim = 480)
        }
        return null
    }
}
