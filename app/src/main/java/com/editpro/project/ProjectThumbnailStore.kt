package com.editpro.project

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadataRetriever
import com.editpro.model.AssetKind
import com.editpro.model.MediaAsset
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Generates and manages per-project 16:9 Home screen thumbnails stored beside `.filmcraft` files
 * at `filesDir/projects/<safeName>.thumb.jpg`.
 *
 * Captures the **first frame of the earliest visual clip** on the timeline at save time.
 */
object ProjectThumbnailStore {
    const val THUMB_SUFFIX = ".thumb.jpg"
    private const val THUMB_W = 480
    private const val THUMB_H = 270
    private const val JPEG_QUALITY = 82

    fun thumbFile(projectsDir: File, projectName: String): File =
        File(projectsDir, "${ProjectMetaStore.safeProjectName(projectName)}$THUMB_SUFFIX")

    fun thumbFile(context: Context, projectName: String): File =
        thumbFile(ProjectMetaStore.projectsDir(context), projectName)

    /**
     * Pure-Kotlin selector returning the earliest visual clip that has a backing asset.
     * Ties on start time prefer lower track ordinal (`VIDEO` before `VIDEO2` before `OVERLAY`).
     */
    fun selectFirstVisualClip(
        clips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>
    ): ResolvedClip? {
        return TimelineEngine.starts(clips, assetsById)
            .filter { rc ->
                rc.clip.track.isVisual &&
                    rc.clip.assetId != null &&
                    assetsById.containsKey(rc.clip.assetId)
            }
            .minWithOrNull(compareBy({ it.start }, { it.clip.track.ordinal }))
    }

    /** Computes a center-crop scale-to-fill rect dimensions preserving aspect ratio. */
    fun centerCropSourceRect(srcW: Int, srcH: Int, dstW: Int = THUMB_W, dstH: Int = THUMB_H): IntArray {
        val sw = max(1, srcW)
        val sh = max(1, srcH)
        val dstAspect = dstW.toFloat() / max(1, dstH).toFloat()
        val srcAspect = sw.toFloat() / sh.toFloat()
        return if (srcAspect > dstAspect) {
            val cropW = max(1, (sh * dstAspect).roundToInt()).coerceAtMost(sw)
            val left = (sw - cropW) / 2
            intArrayOf(left, 0, left + cropW, sh)
        } else {
            val cropH = max(1, (sw / dstAspect).roundToInt()).coerceAtMost(sh)
            val top = (sh - cropH) / 2
            intArrayOf(0, top, sw, top + cropH)
        }
    }

    /**
     * Generates and atomically saves the project's Home screen thumbnail from the first frame of
     * the first visual clip on the timeline. Returns true if a thumbnail was written.
     */
    fun generateAndSave(
        context: Context,
        projectName: String,
        clips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>
    ): Boolean {
        val projectsDir = ProjectMetaStore.projectsDir(context)
        if (!projectsDir.exists()) projectsDir.mkdirs()
        val target = thumbFile(projectsDir, projectName)

        val first = selectFirstVisualClip(clips, assetsById)
        if (first == null) {
            if (target.exists()) target.delete()
            return false
        }
        val asset = assetsById[first.clip.assetId] ?: return false
        val raw = extractFirstFrame(asset, first.clip.trimIn) ?: return false
        val scaled = renderThumbBitmap(raw)
        if (scaled !== raw) raw.recycle()

        return try {
            val tmp = File(projectsDir, "${target.name}.tmp")
            FileOutputStream(tmp).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            true
        } catch (_: Exception) {
            false
        } finally {
            scaled.recycle()
        }
    }

    private fun extractFirstFrame(asset: MediaAsset, trimInSec: Double): Bitmap? {
        return when (asset.kind) {
            AssetKind.COLOR -> {
                val color = runCatching { Color.parseColor(asset.colorHex ?: "#2678ff") }
                    .getOrDefault(Color.parseColor("#2678ff"))
                Bitmap.createBitmap(THUMB_W, THUMB_H, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(color)
                }
            }
            AssetKind.IMAGE -> {
                val path = asset.localPath ?: return null
                if (!File(path).exists()) return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
                var sample = 1
                while (bounds.outWidth / sample > THUMB_W * 2 || bounds.outHeight / sample > THUMB_H * 2) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                })
            }
            AssetKind.VIDEO -> {
                val path = asset.localPath
                if (!path.isNullOrBlank() && File(path).exists()) {
                    val ret = MediaMetadataRetriever()
                    val frame = try {
                        ret.setDataSource(path)
                        val timeUs = max(0L, (max(0.0, trimInSec) * 1_000_000.0).toLong())
                        ret.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                            ?: ret.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?: ret.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } catch (_: Exception) {
                        null
                    } finally {
                        runCatching { ret.release() }
                    }
                    if (frame != null) return frame
                }
                val fallback = asset.filmstripPaths.firstOrNull { File(it).exists() } ?: return null
                BitmapFactory.decodeFile(fallback)
            }
            AssetKind.AUDIO -> null
        }
    }

    private fun renderThumbBitmap(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(THUMB_W, THUMB_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val crop = centerCropSourceRect(src.width, src.height, THUMB_W, THUMB_H)
        val srcRect = android.graphics.Rect(crop[0], crop[1], crop[2], crop[3])
        val dstRect = android.graphics.Rect(0, 0, THUMB_W, THUMB_H)
        canvas.drawBitmap(src, srcRect, dstRect, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        return out
    }

    fun delete(context: Context, projectName: String): Boolean {
        val target = thumbFile(context, projectName)
        return if (target.exists()) target.delete() else false
    }

    fun rename(context: Context, oldName: String, newName: String) {
        val oldFile = thumbFile(context, oldName)
        if (oldFile.exists()) {
            oldFile.renameTo(thumbFile(context, newName))
        }
    }

    fun duplicate(context: Context, srcName: String, dstName: String) {
        val srcFile = thumbFile(context, srcName)
        if (srcFile.exists()) {
            runCatching { srcFile.copyTo(thumbFile(context, dstName), overwrite = true) }
        }
    }
}
