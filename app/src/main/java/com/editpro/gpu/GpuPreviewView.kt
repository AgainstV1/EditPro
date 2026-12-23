package com.editpro.gpu

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.opengl.EGLSurface
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.editpro.effects.EffectDefinition
import com.editpro.model.AssetKind
import com.editpro.model.MediaAsset
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.viewmodel.EditorUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max

/**
 * Live OpenGL ES 2.0 preview surface backed by [EditProGlRenderer].
 *
 * Uses the exact same shader, color-grading uniforms, 3D primitives, camera math,
 * and `TimelineEngine.animatedProps` keyframe evaluation as [GpuVideoExporter].
 */
@Composable
fun GpuPreviewView(
    state: EditorUiState,
    activeLook: EffectDefinition?,
    activeTransition: EffectDefinition?,
    modifier: Modifier = Modifier
) {
    val controller = remember { GpuPreviewController() }

    DisposableEffect(Unit) {
        onDispose { controller.release() }
    }

    LaunchedEffect(state.playheadSec, state.clips, state.assets, state.trackStates, activeLook, activeTransition) {
        val frame = withContext(Dispatchers.IO) {
            controller.prepareFrame(state, activeLook, activeTransition)
        }
        controller.renderFrame(frame)
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            TextureView(context).apply {
                isOpaque = true
                surfaceTextureListener = controller
            }
        }
    )
}

private class GpuPreviewController : TextureView.SurfaceTextureListener {

    private val glExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "EditPro-GL-Preview").apply { isDaemon = true }
    }
    private var eglCore: EglCore? = null
    private var eglSurface: EGLSurface? = null
    private var renderer: EditProGlRenderer? = null
    private var surfaceW = 1
    private var surfaceH = 1
    private var lastFrame: PreparedFrame? = null

    // Persistent retriever cache so preview doesn't recreate MediaMetadataRetriever every frame
    private val retrievers = mutableMapOf<String, MediaMetadataRetriever>()
    private val imageCache = mutableMapOf<String, Bitmap>()

    sealed interface PreparedFrame {
        data object Empty : PreparedFrame
        data class Single(
            val bitmap: Bitmap?,
            val ownsBitmap: Boolean,
            val flatRgba: FloatArray?,
            val tx: Float,
            val ty: Float,
            val rotZDeg: Float,
            val scaleX: Float,
            val scaleY: Float,
            val grade: GpuMath.GradeUniforms,
            val animation: EffectDefinition?,
            val animProgress: Float
        ) : PreparedFrame
        data class Transition(
            val effect: EffectDefinition,
            val progress: Float,
            val outgoing: Bitmap?,
            val ownsOutgoing: Boolean,
            val incoming: Bitmap?,
            val ownsIncoming: Boolean,
            val grade: GpuMath.GradeUniforms
        ) : PreparedFrame
    }

    fun prepareFrame(
        state: EditorUiState,
        activeLook: EffectDefinition?,
        activeTransition: EffectDefinition?
    ): PreparedFrame {
        val started = state.resolvedClips
        val tSec = state.playheadSec
        val assetsById = state.assetsById

        val primary = started
            .filter { it.clip.track == TimelineTrack.VIDEO && state.trackStates[it.clip.track]?.hidden != true }
            .sortedBy { it.start }

        if (activeTransition != null && primary.size >= 2) {
            val half = max(0.05, activeTransition.durationSec / 2.0)
            for (i in 0 until primary.size - 1) {
                val outRc = primary[i]
                val inRc = primary[i + 1]
                val cut = outRc.end
                if (abs(inRc.start - cut) <= 0.25 && tSec in (cut - half)..(cut + half)) {
                    val p = ((tSec - (cut - half)) / (2.0 * half)).toFloat().coerceIn(0f, 1f)
                    val outPair = loadPreviewBitmap(outRc, tSec, assetsById)
                    val inPair = loadPreviewBitmap(inRc, tSec, assetsById)
                    val anim = TimelineEngine.animatedProps(outRc.clip, tSec - outRc.start)
                    return PreparedFrame.Transition(
                        effect = activeTransition,
                        progress = p,
                        outgoing = outPair?.first,
                        ownsOutgoing = outPair?.second == true,
                        incoming = inPair?.first,
                        ownsIncoming = inPair?.second == true,
                        grade = GpuMath.resolveGrade(anim.filters, activeLook, anim.opacity)
                    )
                }
            }
        }

        val visual = TimelineEngine.activeVisualLayers(started, tSec, state.trackStates).lastOrNull()
            ?: return PreparedFrame.Empty
        val asset = visual.clip.assetId?.let { assetsById[it] } ?: return PreparedFrame.Empty
        val anim = TimelineEngine.animatedProps(visual.clip, tSec - visual.start)
        val sc = (anim.scale / 100.0).toFloat()
        val flat = if (asset.kind == AssetKind.COLOR) {
            val c = runCatching { Color.parseColor(asset.colorHex ?: "#2678ff") }.getOrDefault(Color.DKGRAY)
            floatArrayOf(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f, 1f)
        } else null
        val bmpPair = if (asset.kind == AssetKind.COLOR) null else loadPreviewBitmap(visual, tSec, assetsById)

        return PreparedFrame.Single(
            bitmap = bmpPair?.first,
            ownsBitmap = bmpPair?.second == true,
            flatRgba = flat,
            tx = (anim.x / 100.0).toFloat(),
            ty = (anim.y / 100.0).toFloat(),
            rotZDeg = anim.rotation.toFloat(),
            scaleX = sc * if (visual.clip.flipH) -1f else 1f,
            scaleY = sc * if (visual.clip.flipV) -1f else 1f,
            grade = GpuMath.resolveGrade(anim.filters, activeLook, anim.opacity),
            animation = null,
            animProgress = 0f
        )
    }

    /** Returns `(bitmap, isTransientVideoFrame)` so transient frames can be recycled after GL upload. */
    private fun loadPreviewBitmap(
        rc: ResolvedClip,
        tSec: Double,
        assetsById: Map<String, MediaAsset>
    ): Pair<Bitmap, Boolean>? {
        val asset = rc.clip.assetId?.let { assetsById[it] } ?: return null
        val path = asset.localPath ?: return null
        if (!File(path).exists()) return null
        return when (asset.kind) {
            AssetKind.IMAGE -> synchronized(imageCache) {
                val bmp = imageCache.getOrPut(asset.id) {
                    BitmapFactory.decodeFile(path) ?: return null
                }
                bmp to false
            }
            AssetKind.VIDEO -> synchronized(retrievers) {
                val ret = retrievers.getOrPut(asset.id) {
                    MediaMetadataRetriever().apply { setDataSource(path) }
                }
                val localT = (tSec - rc.start).coerceAtLeast(0.0)
                val targetUs = max(0L, ((rc.clip.trimIn + localT * rc.clip.speed) * 1_000_000.0).toLong())
                val bmp = runCatching {
                    ret.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull() ?: return null
                bmp to true
            }
            else -> null
        }
    }

    private fun recycleOwned(frame: PreparedFrame?) {
        when (frame) {
            is PreparedFrame.Single -> if (frame.ownsBitmap) frame.bitmap?.takeUnless { it.isRecycled }?.recycle()
            is PreparedFrame.Transition -> {
                if (frame.ownsOutgoing) frame.outgoing?.takeUnless { it.isRecycled }?.recycle()
                if (frame.ownsIncoming) frame.incoming?.takeUnless { it.isRecycled }?.recycle()
            }
            else -> Unit
        }
    }

    fun renderFrame(frame: PreparedFrame) {
        val prev = lastFrame
        lastFrame = frame
        glExecutor.execute {
            val core = eglCore ?: return@execute
            val surf = eglSurface ?: return@execute
            val r = renderer ?: return@execute
            runCatching {
                core.makeCurrent(surf)
                r.clear(surfaceW, surfaceH)
                when (frame) {
                    is PreparedFrame.Empty -> Unit
                    is PreparedFrame.Single -> r.drawClip(
                        viewportW = surfaceW,
                        viewportH = surfaceH,
                        bitmap = frame.bitmap?.takeUnless { it.isRecycled },
                        flatColorRgba = frame.flatRgba,
                        tx = frame.tx,
                        ty = frame.ty,
                        rotZDeg = frame.rotZDeg,
                        scaleX = frame.scaleX,
                        scaleY = frame.scaleY,
                        grade = frame.grade,
                        animation = frame.animation,
                        animProgress = frame.animProgress
                    )
                    is PreparedFrame.Transition -> r.drawTransition(
                        viewportW = surfaceW,
                        viewportH = surfaceH,
                        transition = frame.effect,
                        rawProgress = frame.progress,
                        outgoing = frame.outgoing?.takeUnless { it.isRecycled },
                        incoming = frame.incoming?.takeUnless { it.isRecycled },
                        grade = frame.grade
                    )
                }
                core.swapBuffers(surf)
            }
            if (prev != null && prev !== frame) {
                recycleOwned(prev)
            }
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        surfaceW = max(1, width)
        surfaceH = max(1, height)
        glExecutor.execute {
            runCatching {
                val core = EglCore(recordable = false)
                val surf = core.createWindowSurface(surface)
                core.makeCurrent(surf)
                val r = EditProGlRenderer().apply { init() }
                eglCore = core
                eglSurface = surf
                renderer = r
            }
            lastFrame?.let { renderFrame(it) }
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        surfaceW = max(1, width)
        surfaceH = max(1, height)
        lastFrame?.let { renderFrame(it) }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        glExecutor.execute {
            renderer?.release()
            renderer = null
            eglCore?.releaseSurface(eglSurface)
            eglSurface = null
            eglCore?.release()
            eglCore = null
        }
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    fun release() {
        glExecutor.execute {
            recycleOwned(lastFrame)
            lastFrame = null
            renderer?.release()
            renderer = null
            eglCore?.releaseSurface(eglSurface)
            eglSurface = null
            eglCore?.release()
            eglCore = null
            synchronized(retrievers) {
                retrievers.values.forEach { runCatching { it.release() } }
                retrievers.clear()
            }
            synchronized(imageCache) {
                imageCache.values.forEach { runCatching { it.recycle() } }
                imageCache.clear()
            }
        }
        glExecutor.shutdown()
    }
}
