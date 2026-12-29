package com.editpro.gpu

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import android.view.Surface
import com.editpro.effects.EffectDefinition
import com.editpro.graphics.TextBgStyle
import com.editpro.graphics.TitleTemplates
import com.editpro.media.ExportResult
import com.editpro.media.TimelineAudioEncoder
import com.editpro.model.AssetKind
import com.editpro.model.ExportSettings
import com.editpro.model.MediaAsset
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import com.editpro.model.formatTimecode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * GPU-accelerated MP4 exporter sharing the exact same [EditProGlRenderer] pipeline as live preview.
 *
 * Runs the entire EGL + `MediaCodec.createInputSurface()` session on a single dedicated OS thread
 * so `EGLContext` never hops threads, flushes GL commands via `glFinish()` before each swap,
 * falls back cleanly across `MediaMetadataRetriever` options + last-valid frame per clip, and
 * interleaves AAC audio via the untouched [TimelineAudioEncoder].
 */
object GpuVideoExporter {

    suspend fun exportProjectToMp4(
        context: Context,
        projectName: String,
        clips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>,
        trackStates: Map<TimelineTrack, TrackState>,
        settings: ExportSettings,
        activeLook: EffectDefinition? = null,
        activeTransition: EffectDefinition? = null,
        activeSimpleTransition: SimpleTransition? = null,
        fontIdByClipId: Map<String, String> = emptyMap(),
        customFonts: List<com.editpro.fonts.EditorFont> = emptyList(),
        textStyleByClipId: Map<String, TextBgStyle> = emptyMap(),
        adjustmentClipIds: Set<String> = emptySet(),
        effects: List<EffectDefinition> = emptyList(),
        simpleTransitions: List<SimpleTransition> = emptyList(),
        onProgress: (Int, String) -> Unit
    ): ExportResult {
        val executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "EditPro-GPU-Export").apply { isDaemon = true }
        }
        val dispatcher = executor.asCoroutineDispatcher()
        return try {
            withContext(dispatcher) {
                exportInternal(
                    context = context,
                    projectName = projectName,
                    clips = clips,
                    assetsById = assetsById,
                    trackStates = trackStates,
                    settings = settings,
                    activeLook = activeLook,
                    activeTransition = activeTransition,
                    activeSimpleTransition = activeSimpleTransition,
                    fontIdByClipId = fontIdByClipId,
                    customFonts = customFonts,
                    textStyleByClipId = textStyleByClipId,
                    adjustmentClipIds = adjustmentClipIds,
                    effects = effects,
                    simpleTransitions = simpleTransitions,
                    onProgress = onProgress
                )
            }
        } finally {
            dispatcher.close()
            executor.shutdown()
        }
    }

    private suspend fun exportInternal(
        context: Context,
        projectName: String,
        clips: List<TimelineClip>,
        assetsById: Map<String, MediaAsset>,
        trackStates: Map<TimelineTrack, TrackState>,
        settings: ExportSettings,
        activeLook: EffectDefinition?,
        activeTransition: EffectDefinition?,
        activeSimpleTransition: SimpleTransition?,
        fontIdByClipId: Map<String, String>,
        customFonts: List<com.editpro.fonts.EditorFont>,
        textStyleByClipId: Map<String, TextBgStyle>,
        adjustmentClipIds: Set<String>,
        effects: List<EffectDefinition>,
        simpleTransitions: List<SimpleTransition>,
        onProgress: (Int, String) -> Unit
    ): ExportResult {
        val started = TimelineEngine.starts(clips, assetsById)
        val visibleVisuals = started.filter { rc ->
            rc.clip.track.isVisual &&
                trackStates[rc.clip.track]?.hidden != true &&
                rc.clip.assetId != null &&
                assetsById.containsKey(rc.clip.assetId)
        }
        val visibleTexts = started.filter { rc ->
            rc.clip.track == TimelineTrack.TEXT && trackStates[rc.clip.track]?.hidden != true
        }
        if (visibleVisuals.isEmpty() && visibleTexts.isEmpty()) {
            return ExportResult(
                success = false,
                message = "No visible clips to export."
            )
        }

        val deviceRamGb = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(mi)
            if (mi.totalMem > 0L) (mi.totalMem / (1024L * 1024L * 1024L)).toInt().coerceAtLeast(1) else 8
        }.getOrDefault(8)

        val (rawWidth, rawHeight) = settings.resolvedDimensions(deviceRamGb = deviceRamGb)
        val fps = settings.fps.coerceIn(24, 60)
        var (width, height) = GpuMath.alignVideoSize(rawWidth, rawHeight, widthAlign = 16, heightAlign = 16)
        var bitrate = ((width * height * fps * 0.14) * 0.88.pow((settings.crf - 18) / 2.0)).roundToInt()
            .coerceIn(1_200_000, 24_000_000)

        val totalProjectDur = TimelineEngine.calcProjectDuration(clips, assetsById)
        val rawFrom = settings.rangeInSec ?: 0.0
        val rawTo = settings.rangeOutSec ?: totalProjectDur
        val (fromSec, toSec) = if (rawTo - rawFrom > 0.15) {
            rawFrom.coerceAtLeast(0.0) to rawTo.coerceAtMost(max(0.5, totalProjectDur))
        } else {
            0.0 to max(0.5, totalProjectDur)
        }
        val renderDuration = max(0.5, toSec - fromSec)
        val totalFrames = max(1, (renderDuration * fps).roundToInt())

        val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
        val safeTitle = projectName.replace(Regex("[^a-zA-Z0-9_-]+"), "_").take(40).ifEmpty { "EditPro" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outputFile = File(exportDir, "${safeTitle}_${stamp}.mp4")
        if (outputFile.exists()) outputFile.delete()

        onProgress(2, "${width}×${height} @ ${fps}fps")

        val bitmapCache = mutableMapOf<String, Bitmap>()
        val videoRetrievers = mutableMapOf<String, MediaMetadataRetriever>()
        // Sequential MediaCodec decoders. Export walks the timeline in order, so a decoder can
        // just keep draining forward instead of re-seeking for every frame.
        val videoDecoders = mutableMapOf<String, VideoFrameDecoder>()
        val lastVideoFrameByClip = mutableMapOf<String, Bitmap>()
        var eglCore: EglCore? = null
        var eglSurface: android.opengl.EGLSurface? = null
        var encoderSurface: Surface? = null
        var renderer: EditProGlRenderer? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var gpuFrames: ExportFrameSource? = null

        try {
            // Preload image bitmaps and open persistent retrievers for video clips
            for (rc in visibleVisuals) {
                val asset = assetsById[rc.clip.assetId] ?: continue
                val path = asset.localPath ?: continue
                if (!File(path).exists()) continue
                if (asset.kind == AssetKind.IMAGE && !bitmapCache.containsKey(asset.id)) {
                    val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
                    BitmapFactory.decodeFile(path, opts)?.let { bitmapCache[asset.id] = it }
                } else if (asset.kind == AssetKind.VIDEO && !videoRetrievers.containsKey(asset.id)) {
                    videoDecoders.getOrPut(asset.id) { VideoFrameDecoder(path) }
                    val ret = MediaMetadataRetriever()
                    try {
                        ret.setDataSource(path)
                        videoRetrievers[asset.id] = ret
                    } catch (_: Exception) {
                        runCatching { ret.release() }
                    }
                }
            }

            // Reuse existing untouched TimelineAudioEncoder for stereo AAC audio
            val encodedAudio = try {
                val job = coroutineContext
                TimelineAudioEncoder.encode(started, assetsById, trackStates, fromSec, fromSec + renderDuration) { done ->
                    job.ensureActive()
                    onProgress(2, "Mixing audio ${(done * 100).toInt()}%")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

            val probeEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder = probeEncoder
            val vCaps = runCatching {
                probeEncoder.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
            }.getOrNull()
            val wAlign = vCaps?.widthAlignment?.coerceAtLeast(2) ?: 16
            val hAlign = vCaps?.heightAlignment?.coerceAtLeast(2) ?: 16
            val maxSupportedW = vCaps?.supportedWidths?.upper ?: 4096
            val maxSupportedH = vCaps?.supportedHeights?.upper ?: 4096

            val candidates = buildList {
                for (scale in listOf(1.0, 0.85, 0.70, 0.55)) {
                    val sw = (rawWidth * scale).roundToInt()
                    val sh = (rawHeight * scale).roundToInt()
                    // Prefer the encoder's native alignment first (preserves crisp 1920x1080),
                    // then fall back to 16px macroblock alignment if needed.
                    add(GpuMath.alignVideoSize(sw, sh, wAlign, hAlign, maxSupportedW, maxSupportedH))
                    add(GpuMath.alignVideoSize(sw, sh, max(16, wAlign), max(16, hAlign), maxSupportedW, maxSupportedH))
                }
            }.distinct()

            var configured = false
            var attemptCount = 0
            var lastConfigError: Exception? = null
            for ((candW, candH) in candidates) {
                if (vCaps != null && !runCatching { vCaps.isSizeSupported(candW, candH) }.getOrDefault(true)) {
                    continue
                }
                val candBitrate = ((candW * candH * fps * 0.14) * 0.88.pow((settings.crf - 18) / 2.0)).roundToInt()
                    .coerceIn(1_200_000, 24_000_000)
                val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, candW, candH).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, candBitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                        setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                        setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                    }
                }
                try {
                    if (attemptCount++ > 0) runCatching { probeEncoder.reset() }
                    probeEncoder.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    width = candW
                    height = candH
                    bitrate = candBitrate
                    configured = true
                    break
                } catch (e: Exception) {
                    lastConfigError = e
                }
            }
            if (!configured) {
                // Final safe fallback: 16-aligned 1280x720 keeping orientation & recomputed bitrate
                val fallback = if (rawWidth >= rawHeight) 1280 to 720 else 720 to 1280
                val fallbackBitrate = ((fallback.first * fallback.second * fps * 0.14) * 0.88.pow((settings.crf - 18) / 2.0))
                    .roundToInt()
                    .coerceIn(1_200_000, 24_000_000)
                val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, fallback.first, fallback.second).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, fallbackBitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }
                if (attemptCount > 0) runCatching { probeEncoder.reset() }
                probeEncoder.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                width = fallback.first
                height = fallback.second
                bitrate = fallbackBitrate
                if (lastConfigError != null) onProgress(3, "${width}×${height} @ ${fps}fps")
            }
            encoderSurface = probeEncoder.createInputSurface()
            probeEncoder.start()

            eglCore = EglCore(recordable = true)
            eglSurface = eglCore.createWindowSurface(encoderSurface)
            eglCore.makeCurrent(eglSurface)

            renderer = EditProGlRenderer().apply { init() }

            val frames = ExportFrameSource(renderer)
            gpuFrames = frames
            val maxSide = maxOf(width, height, 1920)

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var videoTrackIndex = -1
            var audioTrackIndex = -1
            var audioCursor = 0
            val bufferInfo = MediaCodec.BufferInfo()
            var videoSamplesWritten = 0

            fun flushAudioUpTo(ptsUs: Long) {
                if (encodedAudio == null || audioTrackIndex < 0 || !muxerStarted) return
                while (audioCursor < encodedAudio.samples.size &&
                    encodedAudio.samples[audioCursor].ptsUs <= ptsUs
                ) {
                    val s = encodedAudio.samples[audioCursor++]
                    val aInfo = MediaCodec.BufferInfo().apply { set(0, s.data.size, s.ptsUs, s.flags) }
                    muxer.writeSampleData(audioTrackIndex, ByteBuffer.wrap(s.data), aInfo)
                }
            }

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) {
                    runCatching { encoder.signalEndOfInputStream() }
                }
                var idleTries = 0
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                            idleTries++
                            if (idleTries > 180) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            idleTries = 0
                            if (!muxerStarted) {
                                videoTrackIndex = muxer.addTrack(encoder.outputFormat)
                                if (encodedAudio != null) {
                                    audioTrackIndex = muxer.addTrack(encodedAudio.format)
                                }
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            idleTries = 0
                            val data = encoder.getOutputBuffer(outIdx)
                            if (data != null && bufferInfo.size > 0 && muxerStarted &&
                                (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                data.position(bufferInfo.offset)
                                data.limit(bufferInfo.offset + bufferInfo.size)
                                flushAudioUpTo(bufferInfo.presentationTimeUs)
                                muxer.writeSampleData(videoTrackIndex, data, bufferInfo)
                                videoSamplesWritten++
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            val primaryVisuals = started
                .filter {
                    it.clip.track == TimelineTrack.VIDEO &&
                        trackStates[it.clip.track]?.hidden != true &&
                        it.clip.id !in adjustmentClipIds
                }
                .sortedBy { it.start }

            var lastPtsNanos = -1L
            var textKey: Any? = null
            var textBmp: Bitmap? = null
            var renderedVisualDraws = 0

            var currentFrame = 0

            fun fetch(rc: ResolvedClip, tSec: Double): Bitmap? {
                val asset = rc.clip.assetId?.let { assetsById[it] } ?: return null
                val path = asset.localPath
                if (asset.kind == AssetKind.IMAGE && path != null && com.editpro.media.AnimatedGifCache.isGifPath(path)) {
                    val localT = (tSec - rc.start).coerceAtLeast(0.0)
                    com.editpro.media.AnimatedGifCache.frameAt(path, rc.clip.trimIn + localT * rc.clip.speed, maxSide)?.let { return it }
                }
                if (asset.kind == AssetKind.VIDEO && path != null) {
                    val localT = (tSec - rc.start).coerceAtLeast(0.0)
                    val targetUs = max(0L, ((rc.clip.trimIn + localT * rc.clip.speed) * 1_000_000.0).toLong())
                    frames.frame(rc.clip.id, path, targetUs, maxSide, currentFrame)?.let { return it }
                }
                return fetchFrameWithFallback(rc, tSec, assetsById, bitmapCache, videoRetrievers, lastVideoFrameByClip, videoDecoders)
            }

            val trEffectMap = effects.filter { it.kind == com.editpro.effects.EffectKind.TRANSITION }.associateBy { it.id }
            val simpleTrMap = simpleTransitions.associateBy { it.id }

            fun drawOverlaysAt(
                tSec: Double,
                allActive: List<ResolvedClip>,
                excludeIds: Set<String> = emptySet(),
                onTrack: (TimelineTrack) -> Boolean = { it != TimelineTrack.VIDEO }
            ) {
                val overlayLayers = allActive
                    .filter { onTrack(it.clip.track) && it.clip.id !in adjustmentClipIds && it.clip.id !in excludeIds }
                for (rc in overlayLayers) {
                    val asset = rc.clip.assetId?.let { assetsById[it] } ?: continue
                    val localT = tSec - rc.start
                    val anim = TimelineEngine.animatedProps(rc.clip, localT)
                    val adj = GpuMath.resolveActiveAdjustment(
                        activeLayers = allActive,
                        adjustmentClipIds = adjustmentClipIds,
                        tSec = tSec,
                        minTrackOrdinal = rc.clip.track.ordinal
                    )
                    val overlayGrade = GpuMath.applyAdjustmentIfPresent(
                        GpuMath.resolveGrade(anim.filters, activeLook, anim.opacity, timeSec = tSec),
                        adj
                    )
                    val bmp = if (asset.kind == AssetKind.COLOR) null else {
                        fetch(rc, tSec)
                    }
                    val flatRgba = if (asset.kind == AssetKind.COLOR) {
                        parseColorRgba(asset.colorHex ?: "#2678ff")
                    } else null
                    val sc = (anim.scale / 100.0).toFloat()
                    renderer.drawClip(
                        viewportW = width,
                        viewportH = height,
                        bitmap = bmp,
                        flatColorRgba = flatRgba,
                        tx = (anim.x / 100.0).toFloat(),
                        ty = (anim.y / 100.0).toFloat(),
                        rotZDeg = anim.rotation.toFloat(),
                        scaleX = sc * (if (rc.clip.flipH) -1f else 1f),
                        scaleY = sc * (if (rc.clip.flipV) -1f else 1f),
                        grade = overlayGrade,
                        cropLeft = (rc.clip.cropLeft / 100.0).toFloat(),
                        cropTop = (rc.clip.cropTop / 100.0).toFloat(),
                        cropRight = (rc.clip.cropRight / 100.0).toFloat(),
                        cropBottom = (rc.clip.cropBottom / 100.0).toFloat()
                    )
                    if (bmp != null || flatRgba != null) renderedVisualDraws++
                }
            }

            for (frameIdx in 0..totalFrames) {
                coroutineContext.ensureActive()
                drainEncoder(endOfStream = false)
                currentFrame = frameIdx
                frames.trim(frameIdx)

                val tSec = fromSec + (frameIdx.toDouble() / fps)
                val rawPts = ((frameIdx.toDouble() / fps) * 1_000_000_000.0).toLong()
                val ptsNanos = if (rawPts <= lastPtsNanos) lastPtsNanos + 1_000L else rawPts
                lastPtsNanos = ptsNanos

                renderer.clear(width, height)

                val allActive = TimelineEngine.activeVisualLayers(started, tSec, trackStates)
                val primaryAdj = GpuMath.resolveActiveAdjustment(
                    activeLayers = allActive,
                    adjustmentClipIds = adjustmentClipIds,
                    tSec = tSec,
                    minTrackOrdinal = TimelineTrack.VIDEO.ordinal
                )

                val activePerClip = com.editpro.viewmodel.PremiereEditOps.resolveClipTransitionAt(
                    resolvedClips = started.filter { it.clip.id !in adjustmentClipIds },
                    tSec = tSec,
                    trackStates = trackStates,
                    lookupDurationSec = { id -> trEffectMap[id]?.durationSec ?: simpleTrMap[id]?.durationSec }
                )

                val perClip3d = activePerClip?.let { trEffectMap[it.transitionId] }
                val perClipSimple = activePerClip?.let { simpleTrMap[it.transitionId] }

                if (activePerClip != null && (perClip3d != null || perClipSimple != null)) {
                    val outRc = activePerClip.outgoing
                    val inRc = activePerClip.incoming
                    val outBmp = outRc?.let { fetch(it, tSec) }
                    val inBmp = inRc?.let { fetch(it, tSec) }
                    val refRc = outRc ?: inRc!!
                    val refAnim = TimelineEngine.animatedProps(refRc.clip, (tSec - refRc.start).coerceAtLeast(0.0))
                    val inAnim = inRc?.let { TimelineEngine.animatedProps(it.clip, (tSec - it.start).coerceAtLeast(0.0)) } ?: refAnim
                    val refSc = (refAnim.scale / 100.0).toFloat()
                    val inSc = (inAnim.scale / 100.0).toFloat()
                    val grade = GpuMath.applyAdjustmentIfPresent(
                        GpuMath.resolveGrade(refAnim.filters, activeLook, refAnim.opacity, timeSec = tSec),
                        primaryAdj
                    )
                    val exIds = listOfNotNull(outRc?.clip?.id, inRc?.clip?.id).toSet()
                    // Tracks below the transition go down first, or they show as black.
                    drawOverlaysAt(tSec, allActive, exIds) { it.ordinal < activePerClip.track.ordinal }
                    if (perClip3d != null) {
                        renderer.drawTransition(
                            viewportW = width,
                            viewportH = height,
                            transition = perClip3d,
                            rawProgress = activePerClip.progress,
                            outgoing = outBmp,
                            incoming = inBmp,
                            grade = grade,
                            tx = (refAnim.x / 100.0).toFloat(),
                            ty = (refAnim.y / 100.0).toFloat(),
                            rotZDeg = refAnim.rotation.toFloat(),
                            scaleX = refSc * (if (refRc.clip.flipH) -1f else 1f),
                            scaleY = refSc * (if (refRc.clip.flipV) -1f else 1f)
                        )
                    } else if (perClipSimple != null) {
                        renderer.drawSimpleTransition(
                            viewportW = width,
                            viewportH = height,
                            transition = perClipSimple,
                            rawProgress = activePerClip.progress,
                            outgoing = outBmp,
                            incoming = inBmp,
                            grade = grade,
                            tx = (refAnim.x / 100.0).toFloat(),
                            ty = (refAnim.y / 100.0).toFloat(),
                            rotZDeg = refAnim.rotation.toFloat(),
                            scaleX = refSc * (if (refRc.clip.flipH) -1f else 1f),
                            scaleY = refSc * (if (refRc.clip.flipV) -1f else 1f),
                            inTx = (inAnim.x / 100.0).toFloat(),
                            inTy = (inAnim.y / 100.0).toFloat(),
                            inRotZDeg = inAnim.rotation.toFloat(),
                            inScaleX = inSc * (if ((inRc ?: refRc).clip.flipH) -1f else 1f),
                            inScaleY = inSc * (if ((inRc ?: refRc).clip.flipV) -1f else 1f)
                        )
                    }
                    if (outBmp != null || inBmp != null) renderedVisualDraws++
                    drawOverlaysAt(tSec, allActive, exIds) { it.ordinal >= activePerClip.track.ordinal }
                } else {
                    val layers = allActive.filter { it.clip.id !in adjustmentClipIds }
                    for (rc in layers) {
                        val asset = rc.clip.assetId?.let { assetsById[it] } ?: continue
                        val localT = tSec - rc.start
                        val anim = TimelineEngine.animatedProps(rc.clip, localT)
                        val layerAdj = GpuMath.resolveActiveAdjustment(
                            activeLayers = allActive,
                            adjustmentClipIds = adjustmentClipIds,
                            tSec = tSec,
                            minTrackOrdinal = rc.clip.track.ordinal
                        )
                        val grade = GpuMath.applyAdjustmentIfPresent(
                            GpuMath.resolveGrade(anim.filters, activeLook, anim.opacity, timeSec = tSec),
                            layerAdj
                        )
                        val bmp = if (asset.kind == AssetKind.COLOR) null else {
                            fetch(rc, tSec)
                        }
                        val flatRgba = if (asset.kind == AssetKind.COLOR) {
                            parseColorRgba(asset.colorHex ?: "#2678ff")
                        } else null
                        val sc = (anim.scale / 100.0).toFloat()
                        renderer.drawClip(
                            viewportW = width,
                            viewportH = height,
                            bitmap = bmp,
                            flatColorRgba = flatRgba,
                            tx = (anim.x / 100.0).toFloat(),
                            ty = (anim.y / 100.0).toFloat(),
                            rotZDeg = anim.rotation.toFloat(),
                            scaleX = sc * (if (rc.clip.flipH) -1f else 1f),
                            scaleY = sc * (if (rc.clip.flipV) -1f else 1f),
                            grade = grade,
                            cropLeft = (rc.clip.cropLeft / 100.0).toFloat(),
                            cropTop = (rc.clip.cropTop / 100.0).toFloat(),
                            cropRight = (rc.clip.cropRight / 100.0).toFloat(),
                            cropBottom = (rc.clip.cropBottom / 100.0).toFloat()
                        )
                        if (bmp != null || flatRgba != null) renderedVisualDraws++
                    }
                }

                // Draw ALL active TEXT clips simultaneously
                val texts = visibleTexts.filter { tSec in it.start..it.end }
                if (texts.isNotEmpty()) {
                    val key = texts.map { rc ->
                        val localT = (tSec - rc.start).coerceAtLeast(0.0)
                        val animated = !textStyleByClipId[rc.clip.id]?.animIn.isNullOrBlank()
                        Triple(rc.clip.id, TimelineEngine.animatedProps(rc.clip, localT), if (animated) localT else 0.0)
                    }
                    if (key != textKey) {
                    textBmp?.recycle()
                    textKey = key
                    textBmp = renderTextOverlay(
                        texts = texts,
                        tSec = tSec,
                        width = width,
                        height = height,
                        fontIdByClipId = fontIdByClipId,
                        customFonts = customFonts,
                        textStyleByClipId = textStyleByClipId
                    )
                    }
                    renderer.drawClip(
                        viewportW = width,
                        viewportH = height,
                        bitmap = textBmp
                    )
                    renderedVisualDraws++
                }

                eglCore.setPresentationTime(eglSurface, ptsNanos)
                eglCore.swapBuffers(eglSurface)
                drainEncoder(endOfStream = false)

                val pct = min(99, ((frameIdx.toDouble() / totalFrames) * 100.0).roundToInt())
                if (frameIdx % 4 == 0 || frameIdx == totalFrames) {
                    onProgress(
                        pct,
                        "$pct% (${formatTimecode(tSec - fromSec)} / ${formatTimecode(renderDuration)})"
                    )
                }
            }

            drainEncoder(endOfStream = true)
            flushAudioUpTo(Long.MAX_VALUE)

            if (!muxerStarted || videoSamplesWritten == 0 || renderedVisualDraws == 0) {
                runCatching { outputFile.delete() }
                return ExportResult(
                    success = false,
                    message = "Export produced 0 video frames (check media paths or switch to CPU)."
                )
            }

            val sizeKb = max(1L, outputFile.length() / 1024L)
            onProgress(100, "Done ($sizeKb KB)")
            return ExportResult(
                success = true,
                outputFile = outputFile,
                message = "Exported ${outputFile.name} ($sizeKb KB)"
            )
        } catch (e: CancellationException) {
            runCatching { outputFile.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { outputFile.delete() }
            return ExportResult(
                success = false,
                message = "Export failed: ${e.message ?: e.javaClass.simpleName}"
            )
        } finally {
            gpuFrames?.release()
            renderer?.release()
            eglCore?.releaseSurface(eglSurface)
            eglCore?.release()
            encoderSurface?.release()
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            lastVideoFrameByClip.values.forEach { runCatching { it.recycle() } }
            lastVideoFrameByClip.clear()
            bitmapCache.values.forEach { runCatching { it.recycle() } }
            videoRetrievers.values.forEach { runCatching { it.release() } }
            videoDecoders.values.forEach { runCatching { it.release() } }
            videoDecoders.clear()
        }
    }

    private data class TransitionPair(
        val outgoing: ResolvedClip,
        val incoming: ResolvedClip,
        val progress: Float
    )

    private fun findTransitionAt(
        clips: List<ResolvedClip>,
        tSec: Double,
        durationSec: Double
    ): TransitionPair? {
        val half = max(0.08, durationSec / 2.0)
        for (i in 0 until clips.size - 1) {
            val outClip = clips[i]
            val inClip = clips[i + 1]
            val cut = outClip.end
            if (abs(inClip.start - cut) > 0.40) continue
            val winStart = cut - half
            val winEnd = cut + half
            if (tSec in winStart..winEnd) {
                val progress = ((tSec - winStart) / (winEnd - winStart)).toFloat().coerceIn(0f, 1f)
                return TransitionPair(outClip, inClip, progress)
            }
        }
        return null
    }

    private fun fetchFrameWithFallback(
        rc: ResolvedClip,
        tSec: Double,
        assetsById: Map<String, MediaAsset>,
        bitmaps: Map<String, Bitmap>,
        retrievers: Map<String, MediaMetadataRetriever>,
        lastFrames: MutableMap<String, Bitmap>,
        decoders: Map<String, VideoFrameDecoder> = emptyMap()
    ): Bitmap? {
        val asset = rc.clip.assetId?.let { assetsById[it] } ?: return null
        return when (asset.kind) {
            AssetKind.IMAGE -> bitmaps[asset.id]
            AssetKind.VIDEO -> {
                val localT = (tSec - rc.start).coerceAtLeast(0.0)
                val targetUs = max(0L, ((rc.clip.trimIn + localT * rc.clip.speed) * 1_000_000.0).toLong())

                // Sequential hardware decode first: the export loop asks for frames in order, so
                // the decoder drains forward instead of seeking to a keyframe for every frame.
                val decoder = decoders[asset.id]
                if (decoder != null && !decoder.isUnavailable) {
                    val codecFrame = runCatching { decoder.frameAt(targetUs, 1920, 500L) }.getOrNull()
                    // The decoder owns its bitmap and reuses it for the next frame, so it must not
                    // go into lastFrames and must never be recycled here - doing so freed a frame
                    // the decoder still held, and long exports died part-way through.
                    if (codecFrame != null && !codecFrame.isRecycled) return codecFrame
                }

                val ret = retrievers[asset.id] ?: return lastFrames[rc.clip.id]?.takeUnless { it.isRecycled }
                val decoded = runCatching {
                    ret.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: ret.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_PREVIOUS_SYNC)
                        ?: ret.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST)
                }.getOrNull()
                if (decoded != null) {
                    val safe = if (decoded.config == Bitmap.Config.ARGB_8888) decoded else {
                        (decoded.copy(Bitmap.Config.ARGB_8888, false) ?: decoded).also {
                            if (it !== decoded) decoded.recycle()
                        }
                    }
                    val prev = lastFrames.put(rc.clip.id, safe)
                    if (prev != null && prev !== safe && !prev.isRecycled) {
                        prev.recycle()
                    }
                    safe
                } else {
                    lastFrames[rc.clip.id]?.takeUnless { it.isRecycled }
                }
            }
            else -> null
        }
    }

    private fun renderTextOverlay(
        texts: List<ResolvedClip>,
        tSec: Double,
        width: Int,
        height: Int,
        fontIdByClipId: Map<String, String>,
        customFonts: List<com.editpro.fonts.EditorFont>,
        textStyleByClipId: Map<String, TextBgStyle> = emptyMap()
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val scaleFactor = min(sqrt((width * height).toFloat() / (1280f * 720f)), width / 800f).coerceAtLeast(0.25f)
        for (rc in texts) {
            val localT = (tSec - rc.start).coerceAtLeast(0.0)
            val durationSec = rc.duration.coerceAtLeast(0.1)
            val clipProgress = (localT / durationSec).coerceIn(0.0, 1.0)
            val anim = TimelineEngine.animatedProps(rc.clip, localT)
            val bgStyle = textStyleByClipId[rc.clip.id]
            val rawText = rc.clip.text.ifEmpty { "Text" }

            val animIn = bgStyle?.animIn?.lowercase(Locale.US)
            var animAlpha = 1f
            var animYOffsetPx = 0f
            var animScale = 1f
            val displayText = when (animIn) {
                "typewriter" -> {
                    val revealSec = min(1.2, max(0.35, durationSec * 0.65))
                    val revealProgress = (localT / revealSec).coerceIn(0.0, 1.0)
                    TitleTemplates.typewriterSlice(rawText, revealProgress)
                }
                "fade-up" -> {
                    val (a, yFrac) = TitleTemplates.captionFadeUpOffset(clipProgress, durationSec)
                    animAlpha = a
                    animYOffsetPx = yFrac * height
                    rawText
                }
                "pop" -> {
                    val (a, s) = TitleTemplates.captionPopTransform(clipProgress, durationSec)
                    animAlpha = a
                    animScale = s
                    rawText
                }
                else -> rawText
            }
            if (displayText.isEmpty()) continue

            val finalAlphaFloat = ((anim.opacity / 100.0).toFloat() * animAlpha).coerceIn(0f, 1f)
            if (finalAlphaFloat <= 0.004f) continue
            val finalAlphaInt = (finalAlphaFloat * 255f).roundToInt().coerceIn(0, 255)

            val align = when (rc.clip.textAlign.lowercase(Locale.US)) {
                "left" -> Paint.Align.LEFT
                "right" -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            val effectiveFontId = fontIdByClipId[rc.clip.id] ?: when {
                rc.clip.fontWeight >= 850 -> "sans-black"
                rc.clip.fontWeight in 500..599 -> "sans-medium"
                rc.clip.fontWeight < 400 -> "sans-light"
                else -> "default"
            }
            val isBold = rc.clip.fontWeight >= 600
            val typeface = com.editpro.fonts.EditorFontLibrary.androidTypeface(
                fontId = effectiveFontId,
                customFonts = customFonts,
                bold = isBold
            )
            val textScale = (anim.scale / 100.0).toFloat().coerceAtLeast(0.1f) * animScale
            val textSizePx = max(12f, rc.clip.fontSize * textScale * scaleFactor)
            val useShadow = bgStyle?.shadow ?: rc.clip.shadow

            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = runCatching { Color.parseColor(rc.clip.textColor) }.getOrDefault(Color.WHITE)
                alpha = finalAlphaInt
                textSize = textSizePx
                this.typeface = typeface
                textAlign = align
                if (rc.clip.fontWeight >= 900 && effectiveFontId != "sans-black") {
                    isFakeBoldText = true
                }
                if (useShadow) {
                    setShadowLayer(8f * scaleFactor, 0f, 3f * scaleFactor, Color.argb((190f * finalAlphaFloat).roundToInt().coerceIn(0, 255), 0, 0, 0))
                }
            }

            val strokePaint = if (rc.clip.strokeWidth > 0f) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = rc.clip.strokeWidth * 2f * scaleFactor * textScale.coerceAtLeast(0.5f)
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                    color = runCatching { Color.parseColor(rc.clip.strokeColor) }.getOrDefault(Color.BLACK)
                    alpha = finalAlphaInt
                    textSize = textSizePx
                    this.typeface = typeface
                    textAlign = align
                    if (rc.clip.fontWeight >= 900 && effectiveFontId != "sans-black") {
                        isFakeBoldText = true
                    }
                }
            } else null

            val lines = displayText.split('\n')
            val fm = fillPaint.fontMetrics
            val singleLineHeight = fm.descent - fm.ascent
            val lineStep = textSizePx * 1.24f
            val blockHeight = singleLineHeight + (lines.size - 1) * lineStep
            val maxLineWidth = lines.maxOfOrNull { fillPaint.measureText(it) } ?: 0f

            val anchorX = when (align) {
                Paint.Align.LEFT -> width * 0.08f + (anim.x / 100.0).toFloat() * width
                Paint.Align.RIGHT -> width * 0.92f + (anim.x / 100.0).toFloat() * width
                else -> width / 2f + (anim.x / 100.0).toFloat() * width
            }
            val anchorCenterY = when (rc.clip.verticalPosition.lowercase(Locale.US)) {
                "top" -> height * 0.14f + (anim.y / 100.0).toFloat() * height
                "bottom" -> height * 0.84f + (anim.y / 100.0).toFloat() * height
                else -> height / 2f + (anim.y / 100.0).toFloat() * height
            } + animYOffsetPx

            val blockTopY = anchorCenterY - blockHeight / 2f
            val firstBaselineY = blockTopY - fm.ascent

            val pivotX = when (align) {
                Paint.Align.LEFT -> anchorX + maxLineWidth / 2f
                Paint.Align.RIGHT -> anchorX - maxLineWidth / 2f
                else -> anchorX
            }

            canvas.save()
            canvas.rotate(anim.rotation.toFloat(), pivotX, anchorCenterY)

            // Draw optional rounded background pill/box behind stroke & fill
            val bgHex = bgStyle?.bgHex
            if (!bgHex.isNullOrBlank() && bgStyle.bgAlpha > 0.004f) {
                val bgColor = runCatching { Color.parseColor(bgHex) }.getOrDefault(Color.BLACK)
                val bgAlphaInt = (bgStyle.bgAlpha.coerceIn(0f, 1f) * finalAlphaFloat * 255f).roundToInt().coerceIn(0, 255)
                val padH = bgStyle.bgPadH.coerceAtLeast(0f) * scaleFactor
                val padV = bgStyle.bgPadV.coerceAtLeast(0f) * scaleFactor
                val radius = bgStyle.bgRadiusDp.coerceAtLeast(0f) * scaleFactor
                val left = when (align) {
                    Paint.Align.LEFT -> anchorX - padH
                    Paint.Align.RIGHT -> anchorX - maxLineWidth - padH
                    else -> anchorX - maxLineWidth / 2f - padH
                }
                val right = when (align) {
                    Paint.Align.LEFT -> anchorX + maxLineWidth + padH
                    Paint.Align.RIGHT -> anchorX + padH
                    else -> anchorX + maxLineWidth / 2f + padH
                }
                val rect = RectF(left, blockTopY - padV, right, blockTopY + blockHeight + padV)
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = bgColor
                    alpha = bgAlphaInt
                }
                canvas.drawRoundRect(rect, radius, radius, bgPaint)
            }

            // Coloured glow: the same text drawn first with a blurred shadow in the glow colour.
            if (rc.clip.textGlowStrength > 0.001f) {
                val glowColor = runCatching { Color.parseColor(rc.clip.textGlowColor) }.getOrDefault(Color.WHITE)
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = glowColor
                    alpha = finalAlphaInt
                    textSize = textSizePx
                    this.typeface = typeface
                    textAlign = align
                    setShadowLayer(
                        rc.clip.textGlowStrength.coerceIn(0f, 1f) * 26f * scaleFactor,
                        0f, 0f, glowColor
                    )
                }
                for (i in lines.indices) {
                    canvas.drawText(lines[i], anchorX, firstBaselineY + i * lineStep, glowPaint)
                }
            }

            for (i in lines.indices) {
                val line = lines[i]
                val baselineY = firstBaselineY + i * lineStep
                if (strokePaint != null) {
                    canvas.drawText(line, anchorX, baselineY, strokePaint)
                }
                canvas.drawText(line, anchorX, baselineY, fillPaint)
            }

            canvas.restore()
        }
        return bmp
    }

    private fun parseColorRgba(hex: String): FloatArray {
        val c = runCatching { Color.parseColor(hex) }.getOrDefault(Color.DKGRAY)
        return floatArrayOf(
            Color.red(c) / 255f,
            Color.green(c) / 255f,
            Color.blue(c) / 255f,
            Color.alpha(c) / 255f
        )
    }
}
