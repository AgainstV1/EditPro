package com.editpro.gpu

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.opengl.EGLSurface
import android.os.Build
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Live OpenGL ES 2.0 preview surface backed by [EditProGlRenderer].
 *
 * Uses the exact same shader, color-grading uniforms (including Lift/Gamma/Gain),
 * 3D primitives, camera math, and `TimelineEngine.animatedProps` keyframe evaluation
 * as [GpuVideoExporter].
 *
 * Performance optimizations:
 * - Byte-bounded LRU frame cache keyed by `(assetId, timeBucketUs, maxWidth)`
 * - Resolution scaling (`Full`, `1/2`, `1/4`) via `getScaledFrameAtTime` on API 27+
 * - Coalesced single-slot latest-frame GL submission (no backlog while scrubbing)
 * - Background look-ahead prefetching of the next frame during playback
 */
@Composable
fun GpuPreviewView(
    state: EditorUiState,
    activeLook: EffectDefinition?,
    activeTransition: EffectDefinition?,
    activeSimpleTransition: SimpleTransition? = null,
    previewScale: Float = 1f,
    playbackRate: Double = 1.0,
    modifier: Modifier = Modifier
) {
    val controller = remember { GpuPreviewController() }

    DisposableEffect(Unit) {
        onDispose { controller.release() }
    }

    LaunchedEffect(
        state.playheadSec,
        state.clips,
        state.assets,
        state.trackStates,
        activeLook,
        activeTransition,
        activeSimpleTransition,
        previewScale,
        state.isPlaying
    ) {
        controller.submitRequest(
            state = state,
            activeLook = activeLook,
            activeTransition = activeTransition,
            activeSimpleTransition = activeSimpleTransition,
            previewScale = previewScale,
            playbackRate = playbackRate
        )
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

    private data class PrepareRequest(
        val state: EditorUiState,
        val activeLook: EffectDefinition?,
        val activeTransition: EffectDefinition?,
        val activeSimpleTransition: SimpleTransition?,
        val previewScale: Float,
        val playbackRate: Double
    )

    private val glExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "EditPro-GL-Preview").apply { isDaemon = true }
    }
    private val decodeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "EditPro-Preview-Decode").apply { isDaemon = true; priority = Thread.NORM_PRIORITY }
    }
    private val prefetchExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "EditPro-Frame-Prefetch").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }

    private var eglCore: EglCore? = null
    private var eglSurface: EGLSurface? = null
    private var renderer: EditProGlRenderer? = null
    private var surfaceW = 1
    private var surfaceH = 1

    // Single-slot conflated decode request so rapid 90Hz playhead ticks never cancel in-flight decodes
    private val pendingRequest = AtomicReference<PrepareRequest?>(null)
    private val decodeScheduled = AtomicBoolean(false)

    // Single-slot coalesced latest frame so rapid scrubbing drops stale frames instead of queueing
    private val pendingFrame = AtomicReference<PreparedFrame?>(null)
    private val drainScheduled = AtomicBoolean(false)
    @Volatile
    private var lastSubmittedFrame: PreparedFrame = PreparedFrame.Empty

    // Persistent retriever cache (never recreate MediaMetadataRetriever per frame)
    private val retrievers = mutableMapOf<String, MediaMetadataRetriever>()
    private val decoders = mutableMapOf<String, VideoFrameDecoder>()
    private val imageCache = mutableMapOf<String, Bitmap>()
    private val colorCache = mutableMapOf<String, FloatArray>()

    // Byte-bounded LRU cache for decoded video preview frames (~24 MB budget)
    private val maxCacheBytes = 24L * 1024L * 1024L
    private var cachedBytes = 0L
    private val videoFrameCache = object : LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
            if (eldest != null && cachedBytes > maxCacheBytes && size > 4) {
                cachedBytes -= eldest.value.allocationByteCount.toLong()
                // Do not aggressively recycle synchronously while GL may still be reading it
                return true
            }
            return false
        }
    }

    data class LayerDraw(
        val bitmap: Bitmap?,
        val flatRgba: FloatArray?,
        val tx: Float,
        val ty: Float,
        val rotZDeg: Float,
        val scaleX: Float,
        val scaleY: Float,
        val grade: GpuMath.GradeUniforms,
        val animation: EffectDefinition? = null,
        val animProgress: Float = 0f
    )

    sealed interface PreparedFrame {
        data object Empty : PreparedFrame
        data class MultiLayer(val layers: List<LayerDraw>) : PreparedFrame
        data class Transition(
            val effect: EffectDefinition,
            val progress: Float,
            val outgoing: Bitmap?,
            val incoming: Bitmap?,
            val grade: GpuMath.GradeUniforms,
            val overlayLayers: List<LayerDraw> = emptyList()
        ) : PreparedFrame
        data class SimpleTransitionFrame(
            val transition: SimpleTransition,
            val progress: Float,
            val outgoing: Bitmap?,
            val incoming: Bitmap?,
            val grade: GpuMath.GradeUniforms,
            val overlayLayers: List<LayerDraw> = emptyList()
        ) : PreparedFrame
    }

    fun submitRequest(
        state: EditorUiState,
        activeLook: EffectDefinition?,
        activeTransition: EffectDefinition?,
        activeSimpleTransition: SimpleTransition?,
        previewScale: Float,
        playbackRate: Double
    ) {
        pendingRequest.set(
            PrepareRequest(
                state = state,
                activeLook = activeLook,
                activeTransition = activeTransition,
                activeSimpleTransition = activeSimpleTransition,
                previewScale = previewScale,
                playbackRate = playbackRate
            )
        )
        scheduleDecode()
    }

    private fun scheduleDecode() {
        if (!decodeScheduled.compareAndSet(false, true)) return
        decodeExecutor.execute {
            try {
                while (true) {
                    val req = pendingRequest.getAndSet(null) ?: break
                    val frame = runCatching {
                        prepareFrame(
                            req.state,
                            req.activeLook,
                            req.activeTransition,
                            req.activeSimpleTransition,
                            req.previewScale
                        )
                    }.getOrDefault(PreparedFrame.Empty)
                    renderFrame(frame)
                    if (req.state.isPlaying && req.playbackRate != 0.0) {
                        val step = (if (req.playbackRate > 0) 0.066 else -0.066) * abs(req.playbackRate).coerceIn(1.0, 2.0)
                        schedulePrefetch(req.state, req.state.playheadSec + step, req.previewScale)
                    }
                }
            } finally {
                decodeScheduled.set(false)
                if (pendingRequest.get() != null) {
                    scheduleDecode()
                }
            }
        }
    }

    private fun buildLayerDraw(
        visual: ResolvedClip,
        tSec: Double,
        assetsById: Map<String, MediaAsset>,
        activeLook: EffectDefinition?,
        maxW: Int,
        exactFrame: Boolean = false
    ): LayerDraw? {
        val asset = visual.clip.assetId?.let { assetsById[it] } ?: return null
        val anim = TimelineEngine.animatedProps(visual.clip, tSec - visual.start)
        val sc = (anim.scale / 100.0).toFloat()
        val flat = if (asset.kind == AssetKind.COLOR) {
            val hex = asset.colorHex ?: "#2678ff"
            synchronized(colorCache) {
                colorCache.getOrPut(hex) {
                    val c = runCatching { Color.parseColor(hex) }.getOrDefault(Color.DKGRAY)
                    floatArrayOf(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f, 1f)
                }
            }
        } else null
        val bmp = if (asset.kind == AssetKind.COLOR) null else loadPreviewBitmap(visual, tSec, assetsById, maxW, exactFrame)
        return LayerDraw(
            bitmap = bmp,
            flatRgba = flat,
            tx = (anim.x / 100.0).toFloat(),
            ty = (anim.y / 100.0).toFloat(),
            rotZDeg = anim.rotation.toFloat(),
            scaleX = sc * if (visual.clip.flipH) -1f else 1f,
            scaleY = sc * if (visual.clip.flipV) -1f else 1f,
            grade = GpuMath.resolveGrade(anim.filters, activeLook, anim.opacity)
        )
    }

    fun prepareFrame(
        state: EditorUiState,
        activeLook: EffectDefinition?,
        activeTransition: EffectDefinition?,
        activeSimpleTransition: SimpleTransition?,
        previewScale: Float
    ): PreparedFrame {
        val started = state.resolvedClips
        val tSec = state.playheadSec
        val assetsById = state.assetsById
        val maxW = targetDecodeWidth(previewScale)
        val exact = !state.isPlaying

        val allActive = TimelineEngine.activeVisualLayers(started, tSec, state.trackStates)
        val trDur = activeTransition?.durationSec ?: activeSimpleTransition?.durationSec ?: 0.0
        if (trDur > 0.0) {
            val half = max(0.08, trDur / 2.0)
            // Check cuts across V1, V2, and OVERLAY (bottom-to-top)
            val visualTracks = listOf(TimelineTrack.VIDEO, TimelineTrack.VIDEO2, TimelineTrack.OVERLAY)
            for (track in visualTracks) {
                if (state.trackStates[track]?.hidden == true) continue
                val trackClips = started.filter { it.clip.track == track }.sortedBy { it.start }
                for (i in 0 until trackClips.size - 1) {
                    val outRc = trackClips[i]
                    val inRc = trackClips[i + 1]
                    val cut = outRc.end
                    if (abs(inRc.start - cut) <= 0.40 && tSec in (cut - half)..(cut + half)) {
                        val p = ((tSec - (cut - half)) / (2.0 * half)).toFloat().coerceIn(0f, 1f)
                        val outBmp = loadPreviewBitmap(outRc, (cut - 0.03).coerceAtLeast(outRc.start), assetsById, maxW, exactFrame = true)
                        val inBmp = loadPreviewBitmap(inRc, (cut + 0.03).coerceAtLeast(inRc.start), assetsById, maxW, exactFrame = true)
                        val anim = TimelineEngine.animatedProps(outRc.clip, (tSec - outRc.start).coerceAtLeast(0.0))
                        val g = GpuMath.resolveGrade(anim.filters, activeLook, anim.opacity)
                        val overlays = allActive
                            .filter { it.clip.id != outRc.clip.id && it.clip.id != inRc.clip.id && it.clip.track.ordinal >= track.ordinal }
                            .mapNotNull { buildLayerDraw(it, tSec, assetsById, activeLook, maxW, exact) }
                        return if (activeTransition != null) {
                            PreparedFrame.Transition(activeTransition, p, outBmp, inBmp, g, overlays)
                        } else {
                            PreparedFrame.SimpleTransitionFrame(activeSimpleTransition!!, p, outBmp, inBmp, g, overlays)
                        }
                    }
                }
            }

            // Intro / outro fade fallback for single clips when a fade-style SimpleTransition is active
            val simple = activeSimpleTransition
            if (simple != null && allActive.size == 1 &&
                (simple == SimpleTransition.DIP_TO_BLACK || simple == SimpleTransition.DIP_TO_WHITE || simple == SimpleTransition.WIPE_FADE || simple == SimpleTransition.CROSS_DISSOLVE)
            ) {
                val solo = allActive.first()
                val fadeLen = simple.durationSec.coerceAtMost(solo.duration * 0.45)
                val localT = tSec - solo.start
                val rem = solo.end - tSec
                if (fadeLen > 0.05 && localT in 0.0..fadeLen) {
                    val p = (0.5f + 0.5f * (localT / fadeLen).toFloat()).coerceIn(0f, 1f)
                    val inBmp = loadPreviewBitmap(solo, tSec, assetsById, maxW, exact)
                    val anim = TimelineEngine.animatedProps(solo.clip, localT.coerceAtLeast(0.0))
                    val g = GpuMath.resolveGrade(anim.filters, activeLook, anim.opacity)
                    return PreparedFrame.SimpleTransitionFrame(simple, p, null, inBmp, g, emptyList())
                } else if (fadeLen > 0.05 && rem in 0.0..fadeLen) {
                    val p = (0.5f * (1.0 - rem / fadeLen).toFloat()).coerceIn(0f, 0.5f)
                    val outBmp = loadPreviewBitmap(solo, tSec, assetsById, maxW, exact)
                    val anim = TimelineEngine.animatedProps(solo.clip, localT.coerceAtLeast(0.0))
                    val g = GpuMath.resolveGrade(anim.filters, activeLook, anim.opacity)
                    return PreparedFrame.SimpleTransitionFrame(simple, p, outBmp, null, g, emptyList())
                }
            }
        }

        val layers = allActive.mapNotNull { buildLayerDraw(it, tSec, assetsById, activeLook, maxW, exact) }
        return if (layers.isEmpty()) PreparedFrame.Empty else PreparedFrame.MultiLayer(layers)
    }

    fun schedulePrefetch(state: EditorUiState, futureSec: Double, previewScale: Float) {
        if (futureSec < 0.0 || futureSec > state.durationSec) return
        val maxW = targetDecodeWidth(previewScale)
        prefetchExecutor.execute {
            runCatching {
                val started = state.resolvedClips
                val visual = TimelineEngine.activeVisualLayers(started, futureSec, state.trackStates).lastOrNull()
                    ?: return@execute
                loadPreviewBitmap(visual, futureSec, state.assetsById, maxW, exactFrame = false)
            }
        }
    }

    private fun targetDecodeWidth(previewScale: Float): Int = when {
        previewScale <= 0.30f -> 360
        previewScale <= 0.60f -> 640
        else -> 1280
    }

    private fun loadPreviewBitmap(
        rc: ResolvedClip,
        tSec: Double,
        assetsById: Map<String, MediaAsset>,
        maxWidth: Int,
        exactFrame: Boolean = false
    ): Bitmap? {
        val asset = rc.clip.assetId?.let { assetsById[it] } ?: return null
        val path = asset.localPath ?: return null
        if (!File(path).exists()) return null
        return when (asset.kind) {
            AssetKind.IMAGE -> synchronized(imageCache) {
                imageCache.getOrPut(asset.id) {
                    BitmapFactory.decodeFile(path) ?: return null
                }
            }
            AssetKind.VIDEO -> {
                val localT = (tSec - rc.start).coerceAtLeast(0.0)
                val targetUs = max(0L, ((rc.clip.trimIn + localT * rc.clip.speed) * 1_000_000.0).toLong())
                // ~90 fps buckets. The old 33 ms bucket capped the preview at 30 fps, so a 90 Hz
                // panel could never show more than 30 distinct frames per second.
                val bucketUs = (targetUs / 11_000L) * 11_000L

                // Sequential MediaCodec decode first: MediaMetadataRetriever snaps to keyframes
                // (visible jumps) or re-seeks per frame (too slow). Retriever stays as fallback.
                val codecFrame = runCatching {
                    synchronized(decoders) { decoders.getOrPut(asset.id) { VideoFrameDecoder(path) } }
                        .frameAt(bucketUs, maxWidth)
                }.getOrNull()
                if (codecFrame != null) return codecFrame

                val modeTag = if (exactFrame) "E" else "S"
                val cacheKey = "${asset.id}:$bucketUs:$maxWidth:$modeTag"

                synchronized(videoFrameCache) {
                    videoFrameCache[cacheKey]?.takeUnless { it.isRecycled }?.let { return it }
                    // Also reuse exact frame if already cached when asking for sync
                    if (!exactFrame) {
                        videoFrameCache["${asset.id}:$bucketUs:$maxWidth:E"]?.takeUnless { it.isRecycled }?.let { return it }
                    }
                }

                val decoded = synchronized(retrievers) {
                    val ret = retrievers.getOrPut(asset.id) {
                        MediaMetadataRetriever().apply { setDataSource(path) }
                    }
                    val opt = if (exactFrame) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && maxWidth < 1280) {
                            val maxH = (maxWidth * 9f / 16f).roundToInt().coerceAtLeast(180)
                            ret.getScaledFrameAtTime(bucketUs, opt, maxWidth, maxH)
                        } else {
                            ret.getFrameAtTime(bucketUs, opt)
                        }
                    }.getOrNull() ?: if (exactFrame) {
                        runCatching { ret.getFrameAtTime(bucketUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }.getOrNull()
                    } else null
                } ?: return null

                synchronized(videoFrameCache) {
                    val prev = videoFrameCache.put(cacheKey, decoded)
                    if (prev != null) cachedBytes -= prev.allocationByteCount.toLong()
                    cachedBytes += decoded.allocationByteCount.toLong()
                }
                decoded
            }
            else -> null
        }
    }

    fun renderFrame(frame: PreparedFrame) {
        lastSubmittedFrame = frame
        pendingFrame.set(frame)
        scheduleDrain()
    }

    private fun scheduleDrain() {
        if (!drainScheduled.compareAndSet(false, true)) return
        glExecutor.execute {
            try {
                while (true) {
                    val frame = pendingFrame.getAndSet(null) ?: break
                    drawNow(frame)
                }
            } finally {
                drainScheduled.set(false)
                if (pendingFrame.get() != null) {
                    scheduleDrain()
                }
            }
        }
    }

    private fun drawNow(frame: PreparedFrame) {
        val core = eglCore ?: return
        val surf = eglSurface ?: return
        val r = renderer ?: return
        runCatching {
            core.makeCurrent(surf)
            r.clear(surfaceW, surfaceH)
            when (frame) {
                is PreparedFrame.Empty -> Unit
                is PreparedFrame.MultiLayer -> {
                    for (layer in frame.layers) {
                        r.drawClip(
                            viewportW = surfaceW,
                            viewportH = surfaceH,
                            bitmap = layer.bitmap?.takeUnless { it.isRecycled },
                            flatColorRgba = layer.flatRgba,
                            tx = layer.tx,
                            ty = layer.ty,
                            rotZDeg = layer.rotZDeg,
                            scaleX = layer.scaleX,
                            scaleY = layer.scaleY,
                            grade = layer.grade,
                            animation = layer.animation,
                            animProgress = layer.animProgress
                        )
                    }
                }
                is PreparedFrame.Transition -> {
                    r.drawTransition(
                        viewportW = surfaceW,
                        viewportH = surfaceH,
                        transition = frame.effect,
                        rawProgress = frame.progress,
                        outgoing = frame.outgoing?.takeUnless { it.isRecycled },
                        incoming = frame.incoming?.takeUnless { it.isRecycled },
                        grade = frame.grade
                    )
                    for (layer in frame.overlayLayers) {
                        r.drawClip(
                            viewportW = surfaceW,
                            viewportH = surfaceH,
                            bitmap = layer.bitmap?.takeUnless { it.isRecycled },
                            flatColorRgba = layer.flatRgba,
                            tx = layer.tx,
                            ty = layer.ty,
                            rotZDeg = layer.rotZDeg,
                            scaleX = layer.scaleX,
                            scaleY = layer.scaleY,
                            grade = layer.grade
                        )
                    }
                }
                is PreparedFrame.SimpleTransitionFrame -> {
                    r.drawSimpleTransition(
                        viewportW = surfaceW,
                        viewportH = surfaceH,
                        transition = frame.transition,
                        rawProgress = frame.progress,
                        outgoing = frame.outgoing?.takeUnless { it.isRecycled },
                        incoming = frame.incoming?.takeUnless { it.isRecycled },
                        grade = frame.grade
                    )
                    for (layer in frame.overlayLayers) {
                        r.drawClip(
                            viewportW = surfaceW,
                            viewportH = surfaceH,
                            bitmap = layer.bitmap?.takeUnless { it.isRecycled },
                            flatColorRgba = layer.flatRgba,
                            tx = layer.tx,
                            ty = layer.ty,
                            rotZDeg = layer.rotZDeg,
                            scaleX = layer.scaleX,
                            scaleY = layer.scaleY,
                            grade = layer.grade
                        )
                    }
                }
            }
            core.swapBuffers(surf)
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
            drawNow(lastSubmittedFrame)
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        surfaceW = max(1, width)
        surfaceH = max(1, height)
        renderFrame(lastSubmittedFrame)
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
        pendingRequest.set(null)
        decodeExecutor.shutdownNow()
        prefetchExecutor.shutdownNow()
        glExecutor.execute {
            pendingFrame.set(null)
            renderer?.release()
            renderer = null
            eglCore?.releaseSurface(eglSurface)
            eglSurface = null
            eglCore?.release()
            eglCore = null
            synchronized(decoders) {
                decoders.values.forEach { runCatching { it.release() } }
                decoders.clear()
            }
            synchronized(retrievers) {
                retrievers.values.forEach { runCatching { it.release() } }
                retrievers.clear()
            }
            synchronized(imageCache) {
                imageCache.values.forEach { runCatching { it.recycle() } }
                imageCache.clear()
            }
            synchronized(colorCache) {
                colorCache.clear()
            }
            synchronized(videoFrameCache) {
                videoFrameCache.clear()
                cachedBytes = 0L
            }
        }
        glExecutor.shutdown()
    }
}
