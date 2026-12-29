package com.editpro.gpu

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Build
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import kotlinx.coroutines.flow.StateFlow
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
    playheadFlow: StateFlow<Double>? = null,
    compareEnabled: Boolean = false,
    compareSplitX: Float = 0.5f,
    scopesEnabled: Boolean = false,
    onScopesUpdated: (LumetriScopesMath.ScopeData) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val controller = remember { GpuPreviewController() }
    val latestState = rememberUpdatedState(state)
    val latestLook = rememberUpdatedState(activeLook)
    val latestTr = rememberUpdatedState(activeTransition)
    val latestSimple = rememberUpdatedState(activeSimpleTransition)
    val latestScale = rememberUpdatedState(previewScale)
    val latestRate = rememberUpdatedState(playbackRate)
    val latestCompare = rememberUpdatedState(compareEnabled)
    val latestSplit = rememberUpdatedState(compareSplitX)
    val latestScopes = rememberUpdatedState(scopesEnabled)
    val latestOnScopes = rememberUpdatedState(onScopesUpdated)

    DisposableEffect(Unit) {
        onDispose { controller.release() }
    }

    LaunchedEffect(
        state.clips,
        state.assets,
        state.trackStates,
        activeLook,
        activeTransition,
        activeSimpleTransition,
        previewScale,
        state.isPlaying,
        compareEnabled,
        compareSplitX,
        scopesEnabled,
        if (playheadFlow == null) state.playheadSec else 0.0
    ) {
        val tSec = playheadFlow?.value ?: state.playheadSec
        controller.submitRequest(
            state = state,
            playheadSec = tSec,
            activeLook = activeLook,
            activeTransition = activeTransition,
            activeSimpleTransition = activeSimpleTransition,
            previewScale = previewScale,
            playbackRate = playbackRate,
            compareEnabled = compareEnabled,
            compareSplitX = compareSplitX,
            scopesEnabled = scopesEnabled,
            onScopesUpdated = latestOnScopes.value
        )
    }

    // Collect high-frequency playhead directly without recomposing parent screens
    LaunchedEffect(playheadFlow) {
        playheadFlow?.collect { tSec ->
            controller.submitRequest(
                state = latestState.value,
                playheadSec = tSec,
                activeLook = latestLook.value,
                activeTransition = latestTr.value,
                activeSimpleTransition = latestSimple.value,
                previewScale = latestScale.value,
                playbackRate = latestRate.value,
                compareEnabled = latestCompare.value,
                compareSplitX = latestSplit.value,
                scopesEnabled = latestScopes.value,
                onScopesUpdated = latestOnScopes.value
            )
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            ProxyStore.init(context.cacheDir)
            TextureView(context).apply {
                isOpaque = true
                surfaceTextureListener = controller
            }
        }
    )
}

/** Set to false to go back to the old CPU preview. */
private const val HARDWARE_PREVIEW = true

/** Set to false to preview originals only. Needs [HARDWARE_PREVIEW]. */
private const val PREVIEW_COPIES = true

private class GpuPreviewController : TextureView.SurfaceTextureListener {

    private data class PrepareRequest(
        val state: EditorUiState,
        val playheadSec: Double,
        val activeLook: EffectDefinition?,
        val activeTransition: EffectDefinition?,
        val activeSimpleTransition: SimpleTransition?,
        val previewScale: Float,
        val playbackRate: Double,
        val compareEnabled: Boolean,
        val compareSplitX: Float,
        val scopesEnabled: Boolean,
        val onScopesUpdated: (LumetriScopesMath.ScopeData) -> Unit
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

    @Volatile
    private var eglCore: EglCore? = null
    @Volatile
    private var eglSurface: EGLSurface? = null
    @Volatile
    private var renderer: EditProGlRenderer? = null
    private var surfaceW = 1
    private var surfaceH = 1

    private data class PrefetchRequest(
        val state: EditorUiState,
        val futureSec: Double,
        val previewScale: Float
    )

    private val released = AtomicBoolean(false)

    // Single-slot conflated decode request so rapid 90Hz playhead ticks never cancel in-flight decodes
    private val pendingRequest = AtomicReference<PrepareRequest?>(null)
    private val decodeScheduled = AtomicBoolean(false)

    // Single-slot coalesced prefetch so playback never builds an unbounded backlog of stale decodes
    private val pendingPrefetch = AtomicReference<PrefetchRequest?>(null)
    private val prefetchScheduled = AtomicBoolean(false)

    // Single-slot coalesced latest frame so rapid scrubbing drops stale frames instead of queueing
    private val pendingFrame = AtomicReference<PreparedFrame?>(null)
    private val drainScheduled = AtomicBoolean(false)
    @Volatile
    private var lastSubmittedFrame: PreparedFrame = PreparedFrame.Empty

    // Hardware video path. The CPU decoder below is only a fallback (and feeds the scopes).
    private val hardware = HardwarePreview(glExecutor, { renderer }) {
        val core = eglCore
        val surf = eglSurface
        core != null && surf != null && runCatching { core.makeCurrent(surf) }.isSuccess
    }
    @Volatile
    private var lastRequest: PrepareRequest? = null
    private var needsPixels = false   // decode thread only
    private var stillCatchingUp = false // decode thread only

    // Persistent retriever & decoder caches (never recreate per frame)
    private val retrievers = mutableMapOf<String, MediaMetadataRetriever>()
    private val decoders = mutableMapOf<String, VideoFrameDecoder>()
    private val failedDecoders = mutableSetOf<String>()
    private val lastShown = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
    private val colorCache = mutableMapOf<String, FloatArray>()

    // Reusable pixel buffer for Lumetri scopes sampling (avoids per-update IntArray allocation)
    private val scopePixels = IntArray(96 * 54)

    // Adaptive heap-based byte budgets for decoded video frames and downsampled still images
    private val heapBytes = Runtime.getRuntime().maxMemory().coerceAtLeast(64L * 1024L * 1024L)
    private val maxCacheBytes = (heapBytes / 8L).coerceIn(16L * 1024L * 1024L, 64L * 1024L * 1024L)
    private val maxImageCacheBytes = (heapBytes / 10L).coerceIn(12L * 1024L * 1024L, 48L * 1024L * 1024L)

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

    private var cachedImageBytes = 0L
    private val imageCache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
            if (eldest != null && cachedImageBytes > maxImageCacheBytes && size > 2) {
                cachedImageBytes -= eldest.value.allocationByteCount.toLong()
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
        val animProgress: Float = 0f,
        val cropLeft: Float = 0f,
        val cropTop: Float = 0f,
        val cropRight: Float = 0f,
        val cropBottom: Float = 0f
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
            val overlayLayers: List<LayerDraw> = emptyList(),
            val tx: Float = 0f,
            val ty: Float = 0f,
            val rotZDeg: Float = 0f,
            val scaleX: Float = 1f,
            val scaleY: Float = 1f,
            val underLayers: List<LayerDraw> = emptyList()
        ) : PreparedFrame
        data class SimpleTransitionFrame(
            val transition: SimpleTransition,
            val progress: Float,
            val outgoing: Bitmap?,
            val incoming: Bitmap?,
            val grade: GpuMath.GradeUniforms,
            val overlayLayers: List<LayerDraw> = emptyList(),
            val tx: Float = 0f,
            val ty: Float = 0f,
            val rotZDeg: Float = 0f,
            val scaleX: Float = 1f,
            val scaleY: Float = 1f,
            val inTx: Float = tx,
            val inTy: Float = ty,
            val inRotZDeg: Float = rotZDeg,
            val inScaleX: Float = scaleX,
            val inScaleY: Float = scaleY,
            val underLayers: List<LayerDraw> = emptyList()
        ) : PreparedFrame
    }

    @Volatile
    private var compareEnabledFlag: Boolean = false
    @Volatile
    private var compareSplitXFlag: Float = 0.5f
    private var lastScopesMs: Long = 0L
    private var latestScale = 1f // decode thread only

    fun submitRequest(
        state: EditorUiState,
        playheadSec: Double,
        activeLook: EffectDefinition?,
        activeTransition: EffectDefinition?,
        activeSimpleTransition: SimpleTransition?,
        previewScale: Float,
        playbackRate: Double,
        compareEnabled: Boolean,
        compareSplitX: Float,
        scopesEnabled: Boolean,
        onScopesUpdated: (LumetriScopesMath.ScopeData) -> Unit
    ) {
        if (released.get()) return
        if (HARDWARE_PREVIEW && PREVIEW_COPIES) {
            // Start copying as soon as a video is in the project, not only when it is shown.
            state.assetsById.values.forEach { asset ->
                if (asset.kind == AssetKind.VIDEO) asset.localPath?.let { ProxyStore.add(it) }
            }
        }
        compareEnabledFlag = compareEnabled
        compareSplitXFlag = compareSplitX
        pendingRequest.set(
            PrepareRequest(
                state = state,
                playheadSec = playheadSec,
                activeLook = activeLook,
                activeTransition = activeTransition,
                activeSimpleTransition = activeSimpleTransition,
                previewScale = previewScale,
                playbackRate = playbackRate,
                compareEnabled = compareEnabled,
                compareSplitX = compareSplitX,
                scopesEnabled = scopesEnabled,
                onScopesUpdated = onScopesUpdated
            ).also { lastRequest = it }
        )
        scheduleDecode()
    }

    private fun scheduleDecode() {
        if (released.get()) return
        if (!decodeScheduled.compareAndSet(false, true)) return
        try {
            decodeExecutor.execute {
                try {
                    while (!released.get()) {
                        val req = pendingRequest.getAndSet(null) ?: break
                        needsPixels = req.scopesEnabled
                        stillCatchingUp = false
                        val frame = runCatching {
                            prepareFrame(
                                req.state,
                                req.playheadSec,
                                req.activeLook,
                                req.activeTransition,
                                req.activeSimpleTransition,
                                req.previewScale
                            )
                        }.getOrDefault(PreparedFrame.Empty)
                        renderFrame(frame)
                        // Keep going until the exact frame is up, unless a newer request arrived.
                        if (stillCatchingUp) pendingRequest.compareAndSet(null, req)
                        if (req.scopesEnabled) {
                            val nowMs = System.currentTimeMillis()
                            if (nowMs - lastScopesMs >= 120L) {
                                lastScopesMs = nowMs
                                sampleScopes(frame, req.onScopesUpdated)
                            }
                        }
                    }
                } finally {
                    decodeScheduled.set(false)
                    if (!released.get() && pendingRequest.get() != null) {
                        scheduleDecode()
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            decodeScheduled.set(false)
        }
    }

    private fun sampleScopes(frame: PreparedFrame, onScopesUpdated: (LumetriScopesMath.ScopeData) -> Unit) {
        val bmp = when (frame) {
            is PreparedFrame.MultiLayer -> frame.layers.lastOrNull { it.bitmap != null }?.bitmap
            is PreparedFrame.Transition -> frame.incoming ?: frame.outgoing
            is PreparedFrame.SimpleTransitionFrame -> frame.incoming ?: frame.outgoing
            is PreparedFrame.Empty -> null
        } ?: return
        if (bmp.isRecycled) return
        runCatching {
            val safe = if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false) ?: return
            val tw = 96
            val th = 54
            val scaled = Bitmap.createScaledBitmap(safe, tw, th, false)
            scaled.getPixels(scopePixels, 0, tw, 0, 0, tw, th)
            val data = LumetriScopesMath.analyzeArgb(scopePixels, tw, th)
            if (scaled !== safe) scaled.recycle()
            if (safe !== bmp) safe.recycle()
            onScopesUpdated(data)
        }
    }

    private fun buildLayerDraw(
        visual: ResolvedClip,
        tSec: Double,
        assetsById: Map<String, MediaAsset>,
        activeLook: EffectDefinition?,
        maxW: Int,
        exactFrame: Boolean = false,
        adjustmentLayers: List<ResolvedClip> = emptyList(),
        adjustmentIds: Set<String> = emptySet()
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
            grade = GpuMath.applyAdjustmentIfPresent(
                GpuMath.resolveGrade(anim.filters, activeLook, anim.opacity),
                GpuMath.resolveActiveAdjustment(
                    adjustmentLayers, adjustmentIds, tSec, visual.clip.track.ordinal
                )
            ),
            cropLeft = (visual.clip.cropLeft / 100.0).toFloat(),
            cropTop = (visual.clip.cropTop / 100.0).toFloat(),
            cropRight = (visual.clip.cropRight / 100.0).toFloat(),
            cropBottom = (visual.clip.cropBottom / 100.0).toFloat()
        )
    }

    fun prepareFrame(
        state: EditorUiState,
        tSec: Double,
        activeLook: EffectDefinition?,
        activeTransition: EffectDefinition?,
        activeSimpleTransition: SimpleTransition?,
        previewScale: Float
    ): PreparedFrame {
        latestScale = previewScale
        val started = state.resolvedClips
        val assetsById = state.assetsById
        // Frames are converted on the CPU, so use a smaller size while playing; full size when paused.
        val fullW = targetDecodeWidth(previewScale)
        val maxW = if (state.isPlaying) minOf(fullW, 640) else fullW
        val exact = !state.isPlaying

        val allActive = TimelineEngine.activeVisualLayers(started, tSec, state.trackStates)
        // Adjustment clips grade the layers below them; they are never drawn themselves.
        val adjIds = state.adjustmentClipIds
        val drawable = allActive.filter { it.clip.id !in adjIds }

        val trEffectMap = state.effects.filter { it.kind == com.editpro.effects.EffectKind.TRANSITION }.associateBy { it.id }
        val simpleTrMap = state.simpleTransitions.associateBy { it.id }
        val activePerClip = com.editpro.viewmodel.PremiereEditOps.resolveClipTransitionAt(
            resolvedClips = started.filter { it.clip.id !in adjIds },
            tSec = tSec,
            trackStates = state.trackStates,
            lookupDurationSec = { id -> trEffectMap[id]?.durationSec ?: simpleTrMap[id]?.durationSec }
        )
        if (activePerClip != null) {
            val perClip3d = trEffectMap[activePerClip.transitionId]
            val perClipSimple = simpleTrMap[activePerClip.transitionId]
            if (perClip3d != null || perClipSimple != null) {
                val outRc = activePerClip.outgoing
                val inRc = activePerClip.incoming
                val outBmp = outRc?.let {
                    loadPreviewBitmap(it, (tSec).coerceIn(it.start, it.end), assetsById, maxW, exactFrame = true)
                }
                val inBmp = inRc?.let {
                    loadPreviewBitmap(it, (tSec).coerceIn(it.start, it.end), assetsById, maxW, exactFrame = true, slot = "in")
                }
                val refRc = outRc ?: inRc!!
                val refAnim = TimelineEngine.animatedProps(refRc.clip, (tSec - refRc.start).coerceAtLeast(0.0))
                val inAnim = inRc?.let { TimelineEngine.animatedProps(it.clip, (tSec - it.start).coerceAtLeast(0.0)) } ?: refAnim
                val refSc = (refAnim.scale / 100.0).toFloat()
                val inSc = (inAnim.scale / 100.0).toFloat()
                val g = GpuMath.resolveGrade(refAnim.filters, activeLook, refAnim.opacity)
                val overlays = drawable
                    .filter { it.clip.id != outRc?.clip?.id && it.clip.id != inRc?.clip?.id && it.clip.track.ordinal >= activePerClip.track.ordinal }
                    .mapNotNull {
                        buildLayerDraw(it, tSec, assetsById, activeLook, maxW, exact, allActive, adjIds)
                    }
                val underlays = drawable
                    .filter { it.clip.id != outRc?.clip?.id && it.clip.id != inRc?.clip?.id && it.clip.track.ordinal < activePerClip.track.ordinal }
                    .mapNotNull {
                        buildLayerDraw(it, tSec, assetsById, activeLook, maxW, exact, allActive, adjIds)
                    }
                return if (perClip3d != null) {
                    PreparedFrame.Transition(
                        perClip3d, activePerClip.progress, outBmp, inBmp, g, overlays,
                        tx = (refAnim.x / 100.0).toFloat(),
                        ty = (refAnim.y / 100.0).toFloat(),
                        rotZDeg = refAnim.rotation.toFloat(),
                        scaleX = refSc * (if (refRc.clip.flipH) -1f else 1f),
                        scaleY = refSc * (if (refRc.clip.flipV) -1f else 1f),
                        underLayers = underlays
                    )
                } else {
                    PreparedFrame.SimpleTransitionFrame(
                        perClipSimple!!, activePerClip.progress, outBmp, inBmp, g, overlays,
                        tx = (refAnim.x / 100.0).toFloat(),
                        ty = (refAnim.y / 100.0).toFloat(),
                        rotZDeg = refAnim.rotation.toFloat(),
                        scaleX = refSc * (if (refRc.clip.flipH) -1f else 1f),
                        scaleY = refSc * (if (refRc.clip.flipV) -1f else 1f),
                        inTx = (inAnim.x / 100.0).toFloat(),
                        inTy = (inAnim.y / 100.0).toFloat(),
                        inRotZDeg = inAnim.rotation.toFloat(),
                        inScaleX = inSc * (if ((inRc ?: refRc).clip.flipH) -1f else 1f),
                        inScaleY = inSc * (if ((inRc ?: refRc).clip.flipV) -1f else 1f),
                        underLayers = underlays
                    )
                }
            }
        }

        val layers = drawable.mapNotNull { buildLayerDraw(it, tSec, assetsById, activeLook, maxW, exact, allActive, adjIds) }
        return if (layers.isEmpty()) PreparedFrame.Empty else PreparedFrame.MultiLayer(layers)
    }

    fun schedulePrefetch(state: EditorUiState, futureSec: Double, previewScale: Float) {
        if (released.get() || futureSec < 0.0 || futureSec > state.durationSec) return
        pendingPrefetch.set(PrefetchRequest(state, futureSec, previewScale))
        if (!prefetchScheduled.compareAndSet(false, true)) return
        try {
            prefetchExecutor.execute {
                try {
                    while (!released.get()) {
                        val req = pendingPrefetch.getAndSet(null) ?: break
                        // Never race active playback/scrubbing decodes on the same VideoFrameDecoder
                        if (decodeScheduled.get() || pendingRequest.get() != null) break
                        runCatching {
                            val maxW = targetDecodeWidth(req.previewScale)
                            val visual = TimelineEngine.activeVisualLayers(
                                req.state.resolvedClips,
                                req.futureSec,
                                req.state.trackStates
                            ).lastOrNull() ?: return@runCatching
                            loadPreviewBitmap(visual, req.futureSec, req.state.assetsById, maxW, exactFrame = false, isPrefetch = true)
                        }
                    }
                } finally {
                    prefetchScheduled.set(false)
                    if (!released.get() && pendingPrefetch.get() != null && !decodeScheduled.get()) {
                        val next = pendingPrefetch.getAndSet(null)
                        if (next != null) schedulePrefetch(next.state, next.futureSec, next.previewScale)
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            prefetchScheduled.set(false)
        }
    }

    private fun targetDecodeWidth(previewScale: Float): Int = when {
        previewScale <= 0.30f -> 360
        previewScale <= 0.60f -> 640
        else -> 1280
    }

    private fun decodeSampledImage(path: String, maxDim: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null
            var sample = 1
            while (srcW / sample > maxDim * 2 || srcH / sample > maxDim * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(path, opts)
        } catch (_: OutOfMemoryError) {
            evictCaches()
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun evictCaches() {
        synchronized(videoFrameCache) {
            videoFrameCache.clear()
            cachedBytes = 0L
        }
        synchronized(imageCache) {
            imageCache.clear()
            cachedImageBytes = 0L
        }
    }

    private fun loadPreviewBitmap(
        rc: ResolvedClip,
        tSec: Double,
        assetsById: Map<String, MediaAsset>,
        maxWidth: Int,
        exactFrame: Boolean = false,
        isPrefetch: Boolean = false,
        slot: String = ""
    ): Bitmap? {
        val asset = rc.clip.assetId?.let { assetsById[it] } ?: return null
        val path = asset.localPath ?: return null
        if (!File(path).exists()) return null
        return try {
            when (asset.kind) {
                AssetKind.IMAGE -> {
                    if (com.editpro.media.AnimatedGifCache.isGifPath(path)) {
                        val localT = (tSec - rc.start).coerceAtLeast(0.0)
                        return com.editpro.media.AnimatedGifCache.frameAt(
                            path = path,
                            timeSec = rc.clip.trimIn + localT * rc.clip.speed,
                            maxDim = maxWidth
                        )
                    }
                    val imgKey = "${asset.id}:$maxWidth"
                    synchronized(imageCache) {
                        imageCache[imgKey]?.takeUnless { it.isRecycled }?.let { return it }
                    }
                    val decoded = decodeSampledImage(path, maxWidth) ?: return null
                    synchronized(imageCache) {
                        val prev = imageCache.put(imgKey, decoded)
                        if (prev != null) cachedImageBytes -= prev.allocationByteCount.toLong()
                        cachedImageBytes += decoded.allocationByteCount.toLong()
                    }
                    decoded
                }
                AssetKind.VIDEO -> {
                    val localT = (tSec - rc.start).coerceAtLeast(0.0)
                    val targetUs = max(0L, ((rc.clip.trimIn + localT * rc.clip.speed) * 1_000_000.0).toLong())

                    if (HARDWARE_PREVIEW && !needsPixels && !isPrefetch) {
                        val maxSide = if (maxWidth <= 360) 640 else if (latestScale <= 0.60f) 960 else 1920
                        // One decoder per video and track, so it carries on across cuts.
                        // A transition needs a second one to show both sides at once.
                        val key = "${asset.id}:${rc.clip.track}:$slot"
                        // Use the preview copy where it is ready, otherwise the original.
                        val piece = if (PREVIEW_COPIES) ProxyStore.lookup(path, targetUs) else null
                        val result = piece?.let {
                            hardware.frame(key, it.path, targetUs - it.startUs, maxSide, 40_000L)
                        } ?: hardware.frame(key, path, targetUs, maxSide)
                        if (result != null) {
                            if (result.pending) stillCatchingUp = true
                            return result.token
                        }
                    }
                    // ~90 fps buckets so high-refresh panels receive smooth frame cadence
                    val bucketUs = (targetUs / 11_000L) * 11_000L
                    val modeTag = if (exactFrame) "E" else "S"
                    val cacheKey = "${asset.id}:$bucketUs:$maxWidth:$modeTag"

                    synchronized(videoFrameCache) {
                        videoFrameCache[cacheKey]?.takeUnless { it.isRecycled }?.let { lastShown[asset.id] = it; return it }
                        if (!exactFrame) {
                            videoFrameCache["${asset.id}:$bucketUs:$maxWidth:E"]?.takeUnless { it.isRecycled }?.let { lastShown[asset.id] = it; return it }
                        }
                    }

                    // Sequential MediaCodec decode first unless circuit breaker already tripped for this asset.
                    val codecUnavailable = synchronized(failedDecoders) { asset.id in failedDecoders }
                    if (!codecUnavailable) {
                        val decoder = synchronized(decoders) {
                            decoders.getOrPut(asset.id) { VideoFrameDecoder(path) }
                        }
                        val waitMs = when {
                            isPrefetch -> 120L
                            exactFrame -> 550L
                            else -> 160L
                        }
                        val codecFrame = runCatching {
                            decoder.frameAt(bucketUs, maxWidth, waitMs, allowPartial = !exactFrame)
                        }.getOrNull()
                        if (decoder.isUnavailable) {
                            synchronized(failedDecoders) { failedDecoders.add(asset.id) }
                            synchronized(decoders) { decoders.remove(asset.id)?.release() }
                        }
                        if (codecFrame != null && !codecFrame.isRecycled) {
                            // An in-between frame: show it, but do not cache it as this timestamp.
                            if (decoder.lastWasPartial) {
                                lastShown[asset.id] = codecFrame
                                return codecFrame
                            }
                            synchronized(videoFrameCache) {
                                val prev = videoFrameCache.put(cacheKey, codecFrame)
                                if (prev != null) cachedBytes -= prev.allocationByteCount.toLong()
                                cachedBytes += codecFrame.allocationByteCount.toLong()
                            }
                            lastShown[asset.id] = codecFrame
                            return codecFrame
                        }
                        // Late during playback: hold the previous picture, not black or a keyframe jump.
                        if (!exactFrame && !decoder.isUnavailable) {
                            lastShown[asset.id]?.let { return it }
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
        } catch (_: OutOfMemoryError) {
            evictCaches()
            null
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
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
            r.clear(surfaceW, surfaceH)
            val doCompare = compareEnabledFlag && surfaceW > 4
            val splitPx = (surfaceW * compareSplitXFlag.coerceIn(0.05f, 0.95f)).roundToInt()

            fun drawUnder(layers: List<LayerDraw>, ungraded: Boolean) {
                for (layer in layers) {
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
                        grade = if (ungraded) GpuMath.GradeUniforms(opacity = layer.grade.opacity) else layer.grade,
                        animation = layer.animation,
                        animProgress = layer.animProgress,
                        cropLeft = layer.cropLeft,
                        cropTop = layer.cropTop,
                        cropRight = layer.cropRight,
                        cropBottom = layer.cropBottom
                    )
                }
            }

            fun drawScene(ungraded: Boolean) {
                when (frame) {
                    is PreparedFrame.Empty -> Unit
                    is PreparedFrame.MultiLayer -> {
                        for (layer in frame.layers) {
                            val g = if (ungraded) GpuMath.GradeUniforms(opacity = layer.grade.opacity) else layer.grade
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
                                grade = g,
                                animation = layer.animation,
                                animProgress = layer.animProgress,
                                cropLeft = layer.cropLeft,
                                cropTop = layer.cropTop,
                                cropRight = layer.cropRight,
                                cropBottom = layer.cropBottom
                            )
                        }
                    }
                    is PreparedFrame.Transition -> {
                        val g = if (ungraded) GpuMath.GradeUniforms(opacity = frame.grade.opacity) else frame.grade
                        drawUnder(frame.underLayers, ungraded)
                        r.drawTransition(
                            viewportW = surfaceW,
                            viewportH = surfaceH,
                            transition = frame.effect,
                            rawProgress = frame.progress,
                            outgoing = frame.outgoing?.takeUnless { it.isRecycled },
                            incoming = frame.incoming?.takeUnless { it.isRecycled },
                            grade = g,
                            tx = frame.tx,
                            ty = frame.ty,
                            rotZDeg = frame.rotZDeg,
                            scaleX = frame.scaleX,
                            scaleY = frame.scaleY
                        )
                        for (layer in frame.overlayLayers) {
                            val og = if (ungraded) GpuMath.GradeUniforms(opacity = layer.grade.opacity) else layer.grade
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
                                grade = og,
                                cropLeft = layer.cropLeft,
                                cropTop = layer.cropTop,
                                cropRight = layer.cropRight,
                                cropBottom = layer.cropBottom
                            )
                        }
                    }
                    is PreparedFrame.SimpleTransitionFrame -> {
                        val g = if (ungraded) GpuMath.GradeUniforms(opacity = frame.grade.opacity) else frame.grade
                        drawUnder(frame.underLayers, ungraded)
                        r.drawSimpleTransition(
                            viewportW = surfaceW,
                            viewportH = surfaceH,
                            transition = frame.transition,
                            rawProgress = frame.progress,
                            outgoing = frame.outgoing?.takeUnless { it.isRecycled },
                            incoming = frame.incoming?.takeUnless { it.isRecycled },
                            grade = g,
                            tx = frame.tx,
                            ty = frame.ty,
                            rotZDeg = frame.rotZDeg,
                            scaleX = frame.scaleX,
                            scaleY = frame.scaleY,
                            inTx = frame.inTx,
                            inTy = frame.inTy,
                            inRotZDeg = frame.inRotZDeg,
                            inScaleX = frame.inScaleX,
                            inScaleY = frame.inScaleY
                        )
                        for (layer in frame.overlayLayers) {
                            val og = if (ungraded) GpuMath.GradeUniforms(opacity = layer.grade.opacity) else layer.grade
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
                                grade = og,
                                cropLeft = layer.cropLeft,
                                cropTop = layer.cropTop,
                                cropRight = layer.cropRight,
                                cropBottom = layer.cropBottom
                            )
                        }
                    }
                }
            }

            if (doCompare) {
                GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
                // Left side: Before (ungraded)
                GLES20.glScissor(0, 0, splitPx, surfaceH)
                drawScene(ungraded = true)
                // Right side: After (graded)
                GLES20.glScissor(splitPx, 0, surfaceW - splitPx, surfaceH)
                drawScene(ungraded = false)
                GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
            } else {
                drawScene(ungraded = false)
            }
            core.swapBuffers(surf)
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        if (released.get()) return
        surfaceW = max(1, width)
        surfaceH = max(1, height)
        runCatching {
            glExecutor.execute {
                if (released.get()) return@execute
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
                // Video textures belong to the old context, so ask for the frame again.
                lastRequest?.let {
                    pendingRequest.compareAndSet(null, it)
                    scheduleDecode()
                }
            }
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        if (released.get()) return
        surfaceW = max(1, width)
        surfaceH = max(1, height)
        renderFrame(lastSubmittedFrame)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        runCatching {
            glExecutor.execute {
                hardware.releaseGl()
                renderer?.release()
                renderer = null
                eglCore?.releaseSurface(eglSurface)
                eglSurface = null
                eglCore?.release()
                eglCore = null
            }
        }
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    fun release() {
        if (!released.compareAndSet(false, true)) return
        pendingRequest.set(null)
        pendingPrefetch.set(null)
        // Codecs are released on their own thread, after any decode in progress.
        runCatching { decodeExecutor.execute { hardware.releaseCodecs() } }
        decodeExecutor.shutdown()
        prefetchExecutor.shutdownNow()
        runCatching {
            glExecutor.execute {
                pendingFrame.set(null)
                hardware.releaseGl()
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
                lastShown.clear()
                synchronized(failedDecoders) {
                    failedDecoders.clear()
                }
                synchronized(retrievers) {
                    retrievers.values.forEach { runCatching { it.release() } }
                    retrievers.clear()
                }
                synchronized(imageCache) {
                    imageCache.clear()
                    cachedImageBytes = 0L
                }
                synchronized(colorCache) {
                    colorCache.clear()
                }
                synchronized(videoFrameCache) {
                    videoFrameCache.clear()
                    cachedBytes = 0L
                }
            }
        }
        glExecutor.shutdown()
    }
}
