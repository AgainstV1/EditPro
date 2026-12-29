package com.editpro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.editpro.audio.AudioMixMath
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.editpro.model.AssetKind
import com.editpro.model.MediaAsset
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import com.editpro.viewmodel.EditorUiState
import com.editpro.viewmodel.EditorViewModel
import com.editpro.viewmodel.PremiereEditOps
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Active cross-panel drag state from Project Bin into the Timeline. */
data class BinDragState(
    val asset: MediaAsset,
    val pointerInRoot: Offset,
    val hoveredTrack: TimelineTrack? = null,
    val resolvedTrack: TimelineTrack? = null,
    val targetStartSec: Double? = null,
    val snappedToSec: Double? = null,
    val isLockedTarget: Boolean = false
)

/** Hoisted root-coordinate coordinator enabling sibling Project Bin → Timeline drag-and-drop. */
class BinDragController {
    var active by mutableStateOf<BinDragState?>(null)
        private set

    var timelineViewportInRoot: Rect? = null
    val laneBoundsInRoot = mutableStateMapOf<TimelineTrack, Rect>()
    var pxPerSec: Float = 46f
    var hScrollPx: Int = 0
    var density: Float = 1f

    fun start(asset: MediaAsset, startInRoot: Offset) {
        active = BinDragState(asset = asset, pointerInRoot = startInRoot)
    }

    fun move(pointerInRoot: Offset, state: EditorUiState) {
        val current = active ?: return
        val vp = timelineViewportInRoot
        if (vp == null || !vp.contains(pointerInRoot)) {
            active = current.copy(
                pointerInRoot = pointerInRoot,
                hoveredTrack = null,
                resolvedTrack = null,
                targetStartSec = null,
                snappedToSec = null,
                isLockedTarget = false
            )
            return
        }

        val hoveredTrack = OrderedRows.map { it.track }.distinct().firstOrNull { track ->
            laneBoundsInRoot[track]?.let { r -> pointerInRoot.y in r.top..r.bottom } == true
        }
        if (hoveredTrack == null) {
            active = current.copy(
                pointerInRoot = pointerInRoot,
                hoveredTrack = null,
                resolvedTrack = null,
                targetStartSec = null,
                snappedToSec = null,
                isLockedTarget = false
            )
            return
        }

        val safeDensity = density.coerceAtLeast(0.5f)
        val safePxPerSec = pxPerSec.coerceAtLeast(1f)
        val xInContentPx = (pointerInRoot.x - vp.left) + hScrollPx
        val desiredSec = max(0.0, (xInContentPx / safeDensity) / safePxPerSec.toDouble())
        val dur = max(0.1, current.asset.durationSec)

        val resolvedTrack = PremiereEditOps.resolveDropTrackWithOverlay(
            asset = current.asset,
            rawTrack = hoveredTrack,
            startSec = desiredSec,
            allClips = state.clips,
            assetsById = state.assetsById,
            sourcePatchVideo = state.sourcePatchVideo,
            sourcePatchAudio = state.sourcePatchAudio,
            trackStates = state.trackStates
        )
        val isLocked = state.trackStates[resolvedTrack]?.locked == true

        val snappedTarget = if (state.snapEnabled && safePxPerSec > 0f) {
            PremiereEditOps.findSnapTargetSecExtended(
                rawSec = desiredSec,
                clips = state.clips,
                markers = state.markers,
                playheadSec = state.playheadSec,
                assetsById = state.assetsById,
                thresholdSec = 11.0 / safePxPerSec.toDouble(),
                excludeClipId = null
            )
        } else null

        val targetStart = TimelineEngine.resolveTimelineStart(
            desired = desiredSec,
            duration = dur,
            track = resolvedTrack,
            clipId = "",
            scalePxPerSec = safePxPerSec.toDouble(),
            direction = 0.0,
            allClips = state.clips,
            assetsById = state.assetsById,
            playhead = state.playheadSec,
            magneticSnap = state.snapEnabled
        )

        active = current.copy(
            pointerInRoot = pointerInRoot,
            hoveredTrack = hoveredTrack,
            resolvedTrack = resolvedTrack,
            targetStartSec = targetStart,
            snappedToSec = snappedTarget,
            isLockedTarget = isLocked
        )
    }

    fun finish(onDrop: (MediaAsset, TimelineTrack, Double) -> Unit) {
        val cur = active
        active = null
        if (cur != null && cur.resolvedTrack != null && cur.targetStartSec != null && !cur.isLockedTarget) {
            onDrop(cur.asset, cur.resolvedTrack, cur.targetStartSec)
        }
    }

    fun cancel() {
        active = null
    }
}

/** Which pull-handle edge on a selected timeline clip is currently active. */
enum class TimelinePullEdge { LEFT, RIGHT }

private data class TimelineRow(
    val track: TimelineTrack,
    val textLane: Int = 0,
    val code: String
)

/** Ordered Premiere Pro track stack: titles (T2/T1) & upper video above divider, audio below. */
private val OrderedRows = listOf(
    TimelineRow(TimelineTrack.TEXT, textLane = 1, code = "T2"),
    TimelineRow(TimelineTrack.TEXT, textLane = 0, code = "T1"),
    TimelineRow(TimelineTrack.OVERLAY, code = "V3"),
    TimelineRow(TimelineTrack.VIDEO2, code = "V2"),
    TimelineRow(TimelineTrack.VIDEO, code = "V1"),
    TimelineRow(TimelineTrack.AUDIO, code = "A1"),
    TimelineRow(TimelineTrack.AUDIO2, code = "A2")
)

private val VisualDragTracks = listOf(
    TimelineTrack.OVERLAY,
    TimelineTrack.VIDEO2,
    TimelineTrack.VIDEO
)

private val AudioDragTracks = listOf(
    TimelineTrack.AUDIO,
    TimelineTrack.AUDIO2
)

/** Pure-Kotlin row top Y coordinate in content px, matching the exact Column/divider layout. */
internal fun timelineRowTopPx(
    rowIndex: Int,
    trackHeightPx: Float,
    rowDividerPx: Float,
    audioDividerPx: Float
): Float {
    var y = 0f
    for (i in 0 until rowIndex.coerceIn(0, OrderedRows.size)) {
        if (OrderedRows[i].track == TimelineTrack.AUDIO) y += audioDividerPx
        y += trackHeightPx + rowDividerPx
    }
    if (rowIndex in OrderedRows.indices && OrderedRows[rowIndex].track == TimelineTrack.AUDIO) {
        y += audioDividerPx
    }
    return y
}

/** Returns the OrderedRows index whose vertical band contains [yPx], or `-1` if outside. */
internal fun findRowIndexForY(
    yPx: Float,
    trackHeightPx: Float,
    rowDividerPx: Float,
    audioDividerPx: Float
): Int {
    for (i in OrderedRows.indices) {
        val top = timelineRowTopPx(i, trackHeightPx, rowDividerPx, audioDividerPx)
        if (yPx >= top && yPx <= top + trackHeightPx) return i
    }
    return -1
}

/** Resolves the target track when dragging a clip vertically by [rowShift] rows from [originTrack]. */
internal fun dragTargetTrack(originTrack: TimelineTrack, rowShift: Int): TimelineTrack = when {
    originTrack.isVisual -> {
        val startIdx = VisualDragTracks.indexOf(originTrack).coerceAtLeast(0)
        VisualDragTracks[(startIdx + rowShift).coerceIn(0, VisualDragTracks.lastIndex)]
    }
    originTrack.isAudio -> {
        val startIdx = AudioDragTracks.indexOf(originTrack).coerceAtLeast(0)
        AudioDragTracks[(startIdx + rowShift).coerceIn(0, AudioDragTracks.lastIndex)]
    }
    else -> originTrack
}

/**
 * Pure-Kotlin horizontal auto-scroll target during playback.
 * Returns the new scroll offset in px if the playhead moved outside the visible lead margin,
 * or `null` if the viewport should stay put.
 */
internal fun nextPlayheadScrollTargetPx(
    playheadPx: Float,
    scrollValuePx: Float,
    viewportWidthPx: Float,
    maxScrollPx: Int,
    marginPx: Float
): Int? {
    if (viewportWidthPx <= 1f || maxScrollPx <= 0) return null
    val safeMargin = marginPx.coerceIn(0f, viewportWidthPx * 0.45f)
    val viewEnd = scrollValuePx + viewportWidthPx
    return when {
        playheadPx > viewEnd - safeMargin ->
            (playheadPx - viewportWidthPx * 0.2f).roundToInt().coerceIn(0, maxScrollPx)
        playheadPx < scrollValuePx ->
            (playheadPx - safeMargin).roundToInt().coerceIn(0, maxScrollPx)
        else -> null
    }
}

/**
 * Pure-Kotlin hit-test returning every clip whose rendered rectangle intersects the marquee box
 * `[rectLeft, rectTop, rectRight, rectBottom]` in timeline content pixel coordinates.
 */
internal fun findClipsInMarqueeRect(
    resolvedClips: List<ResolvedClip>,
    rectLeft: Float,
    rectTop: Float,
    rectRight: Float,
    rectBottom: Float,
    pxPerSec: Float,
    density: Float,
    trackHeightPx: Float,
    rowDividerPx: Float,
    audioDividerPx: Float,
    textLaneByClipId: Map<String, Int> = emptyMap()
): Set<String> {
    val l = min(rectLeft, rectRight)
    val r = max(rectLeft, rectRight)
    val t = min(rectTop, rectBottom)
    val b = max(rectTop, rectBottom)
    val out = mutableSetOf<String>()
    for (rc in resolvedClips) {
        val rowIdx = OrderedRows.indexOfFirst { row ->
            if (rc.clip.track == TimelineTrack.TEXT) {
                row.track == TimelineTrack.TEXT && row.textLane == (textLaneByClipId[rc.clip.id] ?: 0)
            } else {
                row.track == rc.clip.track
            }
        }
        if (rowIdx < 0) continue
        val rowTop = timelineRowTopPx(rowIdx, trackHeightPx, rowDividerPx, audioDividerPx)
        val rowBottom = rowTop + trackHeightPx
        val clipLeft = (rc.start * pxPerSec).toFloat() * density
        val clipRight = clipLeft + max(18f, (rc.duration * pxPerSec).toFloat()) * density
        val overlapsX = clipLeft <= r && clipRight >= l
        val overlapsY = rowTop <= b && rowBottom >= t
        if (overlapsX && overlapsY) out.add(rc.clip.id)
    }
    return out
}

/** Lightweight shared thumbnail cache for timeline clip strips and Project Bin previews. */
internal object TimelineThumbCache {
    private val cache = object : android.util.LruCache<String, androidx.compose.ui.graphics.ImageBitmap>(64) {}

    fun get(path: String): androidx.compose.ui.graphics.ImageBitmap? =
        synchronized(cache) { cache.get(path) }

    fun decodeAndPut(path: String): androidx.compose.ui.graphics.ImageBitmap? {
        get(path)?.let { return it }
        val file = java.io.File(path)
        if (!file.isFile || file.length() <= 0L) return null
        val bmp = runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 240 || bounds.outHeight / sample > 160) sample *= 2
            android.graphics.BitmapFactory.decodeFile(
                path,
                android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            )
        }.getOrNull() ?: return null
        val img = bmp.asImageBitmap()
        synchronized(cache) { cache.put(path, img) }
        return img
    }
}

private fun TimelineTrack.shortCode(): String = when (this) {
    TimelineTrack.TEXT -> "T1"
    TimelineTrack.OVERLAY -> "V3"
    TimelineTrack.VIDEO2 -> "V2"
    TimelineTrack.VIDEO -> "V1"
    TimelineTrack.AUDIO -> "A1"
    TimelineTrack.AUDIO2 -> "A2"
}

private fun TimelineTrack.clipFill(): Color = when (this) {
    TimelineTrack.VIDEO -> PrTheme.ClipVideo1
    TimelineTrack.VIDEO2 -> PrTheme.ClipVideo2
    TimelineTrack.OVERLAY -> PrTheme.ClipOverlay
    TimelineTrack.TEXT -> PrTheme.ClipText
    TimelineTrack.AUDIO -> PrTheme.ClipAudio1
    TimelineTrack.AUDIO2 -> PrTheme.ClipAudio2
}

private fun TimelineTrack.clipAccent(): Color = when (this) {
    TimelineTrack.VIDEO -> PrTheme.ClipVideo1Header
    TimelineTrack.VIDEO2 -> PrTheme.ClipVideo2Header
    TimelineTrack.OVERLAY -> PrTheme.ClipOverlayHeader
    TimelineTrack.TEXT -> PrTheme.ClipTextHeader
    TimelineTrack.AUDIO -> PrTheme.ClipAudio1Wave
    TimelineTrack.AUDIO2 -> PrTheme.ClipAudio2Wave
}

@Composable
fun PrTimelinePanel(
    state: EditorUiState,
    vm: EditorViewModel,
    activeTool: PremiereTool,
    pxPerSec: Float,
    onZoomChange: (Float) -> Unit,
    onZoomFit: () -> Unit,
    onViewportWidthMeasured: (Float) -> Unit = {},
    focused: Boolean,
    onFocus: () -> Unit,
    compact: Boolean,
    showAudioMeters: Boolean,
    dragController: BinDragController? = null,
    activePullEdge: TimelinePullEdge? = null,
    onActivePullEdgeChanged: (TimelinePullEdge?) -> Unit = {},
    onPullTagDoubleClick: (String, TimelinePullEdge) -> Unit = { _, _ -> },
    onKeyframeSelected: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()
    var clipDragSnapSec by remember { mutableStateOf<Double?>(null) }
    var viewportWidthPx by remember { mutableFloatStateOf(0f) }

    // Lifted clip-drag & marquee chunk-selection state kept above all track rows.
    var activeClipDragId by remember { mutableStateOf<String?>(null) }
    var activeClipDragLabel by remember { mutableStateOf<String?>(null) }
    var marqueeRect by remember { mutableStateOf<Rect?>(null) }

    val currentPxPerSec by rememberUpdatedState(pxPerSec)
    val currentActiveTool by rememberUpdatedState(activeTool)
    val currentState by rememberUpdatedState(state)
    val currentOnFocus by rememberUpdatedState(onFocus)
    val currentOnPullEdgeChanged by rememberUpdatedState(onActivePullEdgeChanged)

    // Clear pull-handle focus whenever selection changes or clears
    LaunchedEffect(state.selectedClipId) {
        if (activePullEdge != null) currentOnPullEdgeChanged(null)
    }

    // Keep the horizontal viewport following the playhead during playback
    LaunchedEffect(state.isPlaying) {
        if (!state.isPlaying) return@LaunchedEffect
        vm.playhead.collect { sec ->
            val pxSec = currentPxPerSec * density.density
            val playheadPx = (sec * pxSec).toFloat()
            val marginPx = min(viewportWidthPx * 0.15f, 80f * density.density)
            val target = nextPlayheadScrollTargetPx(
                playheadPx = playheadPx,
                scrollValuePx = hScroll.value.toFloat(),
                viewportWidthPx = viewportWidthPx,
                maxScrollPx = hScroll.maxValue,
                marginPx = marginPx
            )
            if (target != null && target != hScroll.value) {
                hScroll.scrollTo(target)
            }
        }
    }

    // Keep drag controller synchronized with live zoom/scroll/density
    dragController?.let { dc ->
        dc.pxPerSec = pxPerSec
        dc.hScrollPx = hScroll.value
        dc.density = density.density
    }

    val headerWidth = if (compact) 84.dp else 128.dp
    val trackHeight = if (compact) 32.dp else 36.dp

    val totalSec = max(20.0, state.durationSec + 8.0)
    val contentWidthDp: Dp = (totalSec * pxPerSec).toFloat().dp
    val resolved = state.resolvedClips
    val activeDrag = dragController?.active
    val activeSnapFlashSec = clipDragSnapSec ?: activeDrag?.snappedToSec

    val borderColor = if (focused) PrTheme.BlueFocusBorder else PrTheme.BorderHairline
    val panelShape = RoundedCornerShape(PrTheme.RadiusPanel)
    val cursorIcon = when (activeTool) {
        PremiereTool.RAZOR -> PointerIcon.Crosshair
        PremiereTool.HAND -> PointerIcon.Hand
        PremiereTool.TYPE -> PointerIcon.Text
        else -> PointerIcon.Default
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .clip(panelShape)
            .background(PrTheme.BgPanel)
            .border(if (focused) 1.25.dp else PrTheme.Hairline, borderColor, panelShape)
            .clickable(onClick = onFocus)
    ) {
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            // Sequence tab header bar with active blue accent strip
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .background(PrTheme.BgPanelHeader)
                    .padding(horizontal = 8.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(topStart = PrTheme.RadiusControl, topEnd = PrTheme.RadiusControl))
                        .background(PrTheme.BgPanel)
                ) {
                    Box(
                        Modifier
                            .width(88.dp)
                            .height(1.5.dp)
                            .background(PrTheme.BlueBright)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("×", color = PrTheme.TextMuted, fontSize = 10.sp)
                        Text(
                            "Sequence 01 · ${state.projectName}",
                            style = PrTheme.PanelTabActive,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "${activeTool.label} (${activeTool.hotkey})",
                    color = PrTheme.TextMuted,
                    fontSize = 9.sp,
                    maxLines = 1
                )
                Spacer(Modifier.width(8.dp))
                PrGlyph(PrIcon.MENU, tint = PrTheme.TextMuted, size = 10.dp)
            }

            Box(Modifier.fillMaxWidth().height(PrTheme.Hairline).background(PrTheme.BorderHairline))

            // Main Timeline Area: Fixed Left Track Headers + Scrollable Track Lanes
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                // Left column: Blue Timecode + Toolbar + Track Headers
                Column(modifier = Modifier.width(headerWidth).fillMaxHeight().background(PrTheme.BgTrackHeader)) {
                    // Timecode readout cell (isolated playhead subscription for 90Hz)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (compact) 24.dp else 26.dp)
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        PrLiveTimecode(
                            playheadFlow = vm.playhead,
                            fps = state.exportSettings.fps,
                            compact = compact
                        )
                    }
                    // Timeline quick tools row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(24.dp)
                            .background(PrTheme.BgPanelHeader)
                            .horizontalWheelScroll(rememberScrollState())
                            .padding(horizontal = 4.dp)
                    ) {
                        PrIconTap(PrIcon.SNAP, tint = if (state.snapEnabled) PrTheme.BlueTimecode else PrTheme.TextMuted, size = 11.dp, activeBg = state.snapEnabled) {
                            vm.toggleSnap()
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        PrIconTap(PrIcon.LINK, tint = if (state.linkedSelection) PrTheme.BlueTimecode else PrTheme.TextMuted, size = 11.dp, activeBg = state.linkedSelection) {
                            vm.toggleLinkedSelection()
                        }
                        PrIconTap(PrIcon.UNDO, tint = if (state.canUndo) PrTheme.TextPrimary else PrTheme.TextDim, size = 11.dp) {
                            vm.undo()
                        }
                        PrIconTap(PrIcon.REDO, tint = if (state.canRedo) PrTheme.TextPrimary else PrTheme.TextDim, size = 11.dp) {
                            vm.redo()
                        }
                        PrIconTap(PrIcon.MARKER, tint = PrTheme.TextSecondary, size = 11.dp) {
                            vm.addMarker()
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        PrIconTap(PrIcon.SPLIT, tint = PrTheme.TextSecondary, size = 11.dp) {
                            vm.splitAtPlayhead()
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        if (!compact) {
                            PrIconTap(PrIcon.TRIM_HEAD, tint = PrTheme.TextSecondary, size = 11.dp) { vm.trimHeadToPlayhead() }
                            PrIconTap(PrIcon.TRIM_TAIL, tint = PrTheme.TextSecondary, size = 11.dp) { vm.trimTailToPlayhead() }
                            PrIconTap(PrIcon.FIT, tint = PrTheme.TextSecondary, size = 11.dp) { onZoomFit() }
                        }
                    }

                    Box(Modifier.fillMaxWidth().height(PrTheme.Hairline).background(PrTheme.BorderHairline))

                    // Scrollable track headers (mirrors lane vertical scroll)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(vScroll)
                    ) {
                        OrderedRows.forEach { row ->
                            val track = row.track
                            if (track == TimelineTrack.AUDIO) {
                                Box(Modifier.fillMaxWidth().height(2.dp).background(PrTheme.BorderStrong))
                            }
                            PrTrackHeaderRow(
                                track = track,
                                codeOverride = row.code,
                                state = state,
                                trackState = state.trackStates[track] ?: TrackState(),
                                compact = compact,
                                height = trackHeight,
                                onSourcePatch = { vm.setSourcePatch(track) },
                                onTarget = { vm.toggleTrackTarget(track) },
                                onSyncLock = { vm.toggleSyncLock(track) },
                                onLock = { vm.toggleTrackLock(track) },
                                onEye = { vm.toggleTrackHidden(track) },
                                onMute = { vm.toggleTrackMute(track) },
                                onSolo = { vm.toggleTrackSolo(track) }
                            )
                            Box(Modifier.fillMaxWidth().height(0.75.dp).background(PrTheme.BorderSubtle))
                        }
                    }
                }

                Box(Modifier.width(PrTheme.Hairline).fillMaxHeight().background(PrTheme.BorderHairline))

                // Right column: Ruler + Tracks + Playhead with Wheel/Pinch Zoom & Scroll
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(PrTheme.BgTimelineLane)
                        .clipToBounds()
                        .onGloballyPositioned { coords ->
                            dragController?.timelineViewportInRoot = coords.boundsInRoot()
                            viewportWidthPx = coords.size.width.toFloat()
                            val widthDp = (coords.size.width / density.density.coerceAtLeast(0.5f))
                            if (widthDp > 40f) onViewportWidthMeasured(widthDp)
                        }
                        .pointerHoverIcon(cursorIcon)
                        .pointerInput(pxPerSec) {
                            awaitPointerEventScope {
                                while (true) {
                                    // Intercept in Initial pass so child verticalScroll NEVER also fires
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.type == PointerEventType.Scroll) {
                                        val delta = event.changes.firstOrNull()?.scrollDelta ?: Offset.Zero
                                        val mods = event.keyboardModifiers
                                        when {
                                            mods.isAltPressed || mods.isCtrlPressed -> {
                                                val factor = if (delta.y < 0f) 1.15f else 0.87f
                                                onZoomChange((pxPerSec * factor).coerceIn(10f, 220f))
                                            }
                                            mods.isShiftPressed -> {
                                                val raw = if (delta.y != 0f) delta.y else delta.x
                                                val shiftPx = (raw * 48f).roundToInt()
                                                scope.launch {
                                                    vScroll.scrollTo((vScroll.value + shiftPx).coerceIn(0, vScroll.maxValue))
                                                }
                                            }
                                            else -> {
                                                val raw = if (delta.x != 0f) delta.x else delta.y
                                                val shiftPx = (raw * 56f).roundToInt()
                                                scope.launch {
                                                    hScroll.scrollTo((hScroll.value + shiftPx).coerceIn(0, hScroll.maxValue))
                                                }
                                            }
                                        }
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        }
                        .pointerInput(activeTool, pxPerSec) {
                            if (activeTool == PremiereTool.HAND) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    scope.launch {
                                        hScroll.scrollTo((hScroll.value - dragAmount.x.roundToInt()).coerceIn(0, hScroll.maxValue))
                                    }
                                }
                            } else {
                                detectTransformGestures { _, _, zoom, _ ->
                                    if (zoom != 1f) {
                                        onZoomChange((pxPerSec * zoom).coerceIn(10f, 220f))
                                    }
                                }
                            }
                        }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .horizontalScroll(hScroll)
                    ) {
                        // Ruler aligned under timecode + toolbar (50.dp total height on expanded, 48.dp compact)
                        Box(
                            modifier = Modifier
                                .width(contentWidthDp)
                                .height(if (compact) 48.dp else 50.dp)
                                .background(PrTheme.BgRuler)
                                .pointerInput(pxPerSec) {
                                    detectTapGestures { offset ->
                                        val sec = (offset.x / density.density) / pxPerSec
                                        vm.seek(sec.toDouble())
                                        onFocus()
                                    }
                                }
                                .pointerInput(pxPerSec) {
                                    detectHorizontalDragGestures { change, _ ->
                                        change.consume()
                                        val sec = (change.position.x / density.density) / pxPerSec
                                        vm.seek(sec.toDouble())
                                    }
                                }
                        ) {
                            Canvas(Modifier.fillMaxSize()) {
                                val h = size.height
                                val pxSec = pxPerSec * density.density
                                // Minor & major tick marks
                                val stepSec = when {
                                    pxPerSec >= 100f -> 0.5
                                    pxPerSec >= 50f -> 1.0
                                    pxPerSec >= 22f -> 2.0
                                    else -> 5.0
                                }
                                val count = ceil(totalSec / stepSec).toInt()
                                for (i in 0..count) {
                                    val t = i * stepSec
                                    val x = (t * pxSec).toFloat()
                                    drawLine(PrTheme.BorderStrong, Offset(x, h - 10f), Offset(x, h - 3f), strokeWidth = 1.2f)
                                    val subX = x + (stepSec * 0.5 * pxSec).toFloat()
                                    drawLine(PrTheme.Border, Offset(subX, h - 6f), Offset(subX, h - 3f), strokeWidth = 1f)
                                }

                                // In/Out work area shade + crisp `[` / `]` bracket caps on ruler
                                val mIn = state.markInSec
                                val mOut = state.markOutSec
                                if (mIn != null || mOut != null) {
                                    val x1 = ((mIn ?: 0.0) * pxSec).toFloat()
                                    val x2 = ((mOut ?: state.durationSec) * pxSec).toFloat()
                                    drawRect(PrTheme.InOutShade, Offset(x1, 0f), Size(max(2f, x2 - x1), h))
                                    val capLen = 6f
                                    val capColor = Color(0xFFDCEBFF)
                                    if (mIn != null) {
                                        drawRect(capColor, Offset(x1, 0f), Size(2f, h))
                                        drawLine(capColor, Offset(x1, 1f), Offset(x1 + capLen, 1f), strokeWidth = 2f)
                                        drawLine(capColor, Offset(x1, h - 1f), Offset(x1 + capLen, h - 1f), strokeWidth = 2f)
                                    }
                                    if (mOut != null) {
                                        drawRect(capColor, Offset(x2 - 2f, 0f), Size(2f, h))
                                        drawLine(capColor, Offset(x2, 1f), Offset(x2 - capLen, 1f), strokeWidth = 2f)
                                        drawLine(capColor, Offset(x2, h - 1f), Offset(x2 - capLen, h - 1f), strokeWidth = 2f)
                                    }
                                }

                                // Premiere-style thin render status bar along bottom of ruler
                                val renderBarColor = if (state.clips.isEmpty()) PrTheme.Border else PrTheme.RenderYellow
                                drawRect(
                                    renderBarColor,
                                    Offset(0f, h - 2.5f),
                                    Size((max(0.0, state.durationSec) * pxSec).toFloat(), 2.5f)
                                )
                            }

                            // Numeric SMPTE ruler labels
                            val labelEvery = when {
                                pxPerSec >= 80f -> 1
                                pxPerSec >= 40f -> 2
                                pxPerSec >= 20f -> 5
                                else -> 10
                            }
                            var s = 0
                            while (s <= totalSec.toInt()) {
                                val xDp = (s * pxPerSec).dp
                                Text(
                                    formatRulerTick(s.toDouble(), state.exportSettings.fps),
                                    color = PrTheme.TextMuted,
                                    fontSize = 8.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.offset(x = xDp + 3.dp, y = 4.dp)
                                )
                                s += labelEvery
                            }

                            // Marker flags
                            state.markers.forEach { marker ->
                                val xDp = (marker.time * pxPerSec).dp
                                Box(
                                    modifier = Modifier
                                        .offset(x = xDp - 4.dp, y = 22.dp)
                                        .size(9.dp, 11.dp)
                                        .clickable { vm.seek(marker.time) }
                                ) {
                                    Canvas(Modifier.fillMaxSize()) {
                                        val p = Path().apply {
                                            moveTo(0f, 0f)
                                            lineTo(size.width, 0f)
                                            lineTo(size.width, size.height * 0.6f)
                                            lineTo(size.width / 2f, size.height)
                                            lineTo(0f, size.height * 0.6f)
                                            close()
                                        }
                                        drawPath(p, markerColorFor(state, marker.time))
                                    }
                                }
                            }
                        }

                        Box(Modifier.width(contentWidthDp).height(PrTheme.Hairline).background(PrTheme.BorderHairline))

                        // Scrollable track lanes
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .width(contentWidthDp)
                                .verticalScroll(vScroll)
                        ) {
                            val currentTrackHeight by rememberUpdatedState(trackHeight)
                            Column(
                                modifier = Modifier
                                    .width(contentWidthDp)
                                    .pointerInput(Unit) {
                                        val touchSlop = viewConfiguration.touchSlop
                                        awaitEachGesture {
                                            val down = awaitFirstDown(
                                                requireUnconsumed = false,
                                                pass = PointerEventPass.Initial
                                            )
                                            if (currentEvent.buttons.isSecondaryPressed) return@awaitEachGesture
                                            val tool = currentActiveTool
                                            if (tool != PremiereTool.SELECTION &&
                                                tool != PremiereTool.SLIDE &&
                                                tool != PremiereTool.SLIP
                                            ) return@awaitEachGesture

                                            val pxSecVal = currentPxPerSec
                                            val d = this@pointerInput.density
                                            val rowH = max(20f, currentTrackHeight.toPx())
                                            val rowDivPx = 0.75.dp.toPx()
                                            val audioDivPx = 2.dp.toPx()
                                            val rowIdx = findRowIndexForY(down.position.y, rowH, rowDivPx, audioDivPx)
                                            if (rowIdx !in OrderedRows.indices) return@awaitEachGesture
                                            val row = OrderedRows[rowIdx]
                                            val rowTop = timelineRowTopPx(rowIdx, rowH, rowDivPx, audioDivPx)

                                            val s0 = currentState
                                            val trackState0 = s0.trackStates[row.track] ?: TrackState()
                                            if (trackState0.locked) return@awaitEachGesture

                                            val hitRc = s0.resolvedClips.firstOrNull { rc ->
                                                val sameRow = if (row.track == TimelineTrack.TEXT) {
                                                    rc.clip.track == TimelineTrack.TEXT &&
                                                        (s0.textLaneByClipId[rc.clip.id] ?: 0) == row.textLane
                                                } else rc.clip.track == row.track
                                                if (!sameRow) return@firstOrNull false
                                                val xPx = (rc.start * pxSecVal).toFloat() * d
                                                val wPx = max(18f, (rc.duration * pxSecVal).toFloat()) * d
                                                if (down.position.x < xPx || down.position.x > xPx + wPx) return@firstOrNull false
                                                val edgePx = min(14.dp.toPx(), wPx * 0.28f)
                                                if (down.position.x - xPx < edgePx || (xPx + wPx) - down.position.x < edgePx) {
                                                    return@firstOrNull false
                                                }
                                                val hasAnyKf = rc.clip.keyframes.isNotEmpty() || rc.clip.volumeKeyframes.isNotEmpty()
                                                if (hasAnyKf && wPx > 26.dp.toPx()) {
                                                    val clipDur = max(0.1, rc.duration)
                                                    val padPx = 6.dp.toPx()
                                                    val laneW = max(1f, wPx - 8.dp.toPx() - padPx * 2f)
                                                    val cy = rowTop + rowH / 2f
                                                    val nearDiamond = abs(down.position.y - cy) <= 13.dp.toPx() &&
                                                        (rc.clip.keyframes.any { kf ->
                                                            val kx = xPx + 4.dp.toPx() + padPx + ((kf.time / clipDur).toFloat().coerceIn(0f, 1f) * laneW)
                                                            abs(down.position.x - kx) <= 14.dp.toPx()
                                                        } || rc.clip.volumeKeyframes.any { pt ->
                                                            val kx = xPx + 4.dp.toPx() + padPx + ((pt.time / clipDur).toFloat().coerceIn(0f, 1f) * laneW)
                                                            abs(down.position.x - kx) <= 14.dp.toPx()
                                                        })
                                                    if (nearDiamond) {
                                                        return@firstOrNull false
                                                    }
                                                }
                                                true
                                            }

                                            // Check whether down landed on ANY clip (including trim edges/keyframes)
                                            val downOnAnyClip = hitRc != null || s0.resolvedClips.any { rc ->
                                                val sameRow = if (row.track == TimelineTrack.TEXT) {
                                                    rc.clip.track == TimelineTrack.TEXT &&
                                                        (s0.textLaneByClipId[rc.clip.id] ?: 0) == row.textLane
                                                } else rc.clip.track == row.track
                                                if (!sameRow) return@any false
                                                val xPx = (rc.start * pxSecVal).toFloat() * d
                                                val wPx = max(18f, (rc.duration * pxSecVal).toFloat()) * d
                                                down.position.x >= xPx && down.position.x <= xPx + wPx
                                            }

                                            // Empty-space drag -> Marquee box-select across multiple clips!
                                            if (hitRc == null) {
                                                if (downOnAnyClip || tool != PremiereTool.SELECTION) return@awaitEachGesture
                                                val pointerId = down.id
                                                var marqueeStarted = false
                                                try {
                                                    while (true) {
                                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                                        if (!change.pressed) break
                                                        val total = change.position - down.position
                                                        if (!marqueeStarted) {
                                                            if (total.getDistance() < touchSlop) continue
                                                            marqueeStarted = true
                                                            currentOnFocus()
                                                            currentOnPullEdgeChanged(null)
                                                        }
                                                        change.consume()
                                                        val rect = Rect(
                                                            left = min(down.position.x, change.position.x),
                                                            top = min(down.position.y, change.position.y),
                                                            right = max(down.position.x, change.position.x),
                                                            bottom = max(down.position.y, change.position.y)
                                                        )
                                                        marqueeRect = rect
                                                        val sLive = vm.ui.value
                                                        val picked = findClipsInMarqueeRect(
                                                            resolvedClips = sLive.resolvedClips,
                                                            rectLeft = rect.left,
                                                            rectTop = rect.top,
                                                            rectRight = rect.right,
                                                            rectBottom = rect.bottom,
                                                            pxPerSec = currentPxPerSec,
                                                            density = d,
                                                            trackHeightPx = rowH,
                                                            rowDividerPx = rowDivPx,
                                                            audioDividerPx = audioDivPx,
                                                            textLaneByClipId = sLive.textLaneByClipId
                                                        )
                                                        vm.selectChunk(picked)
                                                    }
                                                } finally {
                                                    marqueeRect = null
                                                }
                                                return@awaitEachGesture
                                            }

                                            if (trackState0.locked) return@awaitEachGesture

                                            val pointerId = down.id
                                            var prevPos = down.position
                                            var started = false
                                            var accumSec = 0.0
                                            var accumY = 0f
                                            val originStartSec = hitRc.start
                                            val originTrack = hitRc.clip.track
                                            val originTextLane = s0.textLaneByClipId[hitRc.clip.id] ?: 0
                                            val hitClipId = hitRc.clip.id

                                            try {
                                                while (true) {
                                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                                    if (!change.pressed) break
                                                    val delta = change.position - prevPos
                                                    val ctrlHeld = event.keyboardModifiers.isCtrlPressed
                                                    if (!started) {
                                                        val total = change.position - down.position
                                                        if (total.getDistance() < touchSlop) continue
                                                        started = true
                                                        prevPos = change.position
                                                        change.consume()
                                                        val curSel = vm.ui.value.effectiveSelectedClipIds
                                                        if (!(curSel.size > 1 && hitClipId in curSel)) {
                                                            vm.select(hitClipId)
                                                        }
                                                        currentOnFocus()
                                                        currentOnPullEdgeChanged(null)
                                                        vm.snap()
                                                        activeClipDragId = hitClipId
                                                    } else {
                                                        prevPos = change.position
                                                        change.consume()
                                                    }

                                                    val livePxPerSec = currentPxPerSec
                                                    val deltaSec = ((delta.x / d) / livePxPerSec).toDouble()
                                                    accumSec += deltaSec
                                                    accumY += delta.y
                                                    val s = vm.ui.value
                                                    val latest = s.clips.find { it.id == hitClipId } ?: hitRc.clip
                                                    val liveFps = s.exportSettings.fps
                                                    val chunkActive = s.effectiveSelectedClipIds.size > 1 && hitClipId in s.effectiveSelectedClipIds

                                                    if (currentActiveTool == PremiereTool.SLIP && !chunkActive) {
                                                        vm.slipClip(hitClipId, -deltaSec * latest.speed)
                                                        val sign = if (accumSec >= 0) "+" else "−"
                                                        activeClipDragLabel = "Slip $sign${formatSmpte(abs(accumSec), liveFps).takeLast(8)}"
                                                        clipDragSnapSec = null
                                                    } else {
                                                        val rowShift = if (chunkActive) 0 else (accumY / rowH).roundToInt()
                                                        val targetTrack = if (chunkActive) originTrack else dragTargetTrack(originTrack, rowShift)
                                                        if (!chunkActive && originTrack == TimelineTrack.TEXT && rowShift != 0) {
                                                            val nextLane = (originTextLane - rowShift).coerceIn(0, 1)
                                                            if ((s.textLaneByClipId[hitClipId] ?: 0) != nextLane) {
                                                                vm.setTextLane(hitClipId, nextLane)
                                                            }
                                                        }

                                                        val desired = max(0.0, latest.startAt + deltaSec)
                                                        val snapSec = if (!ctrlHeld && !chunkActive && s.snapEnabled && livePxPerSec > 0f) {
                                                            PremiereEditOps.findSnapTargetSecExtended(
                                                                rawSec = desired,
                                                                clips = s.clips,
                                                                markers = s.markers,
                                                                playheadSec = s.playheadSec,
                                                                assetsById = s.assetsById,
                                                                thresholdSec = 11.0 / livePxPerSec.toDouble(),
                                                                excludeClipId = hitClipId
                                                            )
                                                        } else null
                                                        clipDragSnapSec = snapSec
                                                        vm.moveClip(
                                                            id = hitClipId,
                                                            track = targetTrack,
                                                            startAt = desired,
                                                            scalePxPerSec = livePxPerSec.toDouble(),
                                                            disableSnap = ctrlHeld
                                                        )
                                                        val afterClip = vm.ui.value.clips.find { it.id == hitClipId }
                                                        val afterStart = afterClip?.startAt ?: desired
                                                        val netDelta = afterStart - originStartSec
                                                        val sign = if (netDelta >= 0) "+" else "−"
                                                        val prefix = when {
                                                            ctrlHeld -> "No Snap · "
                                                            chunkActive -> "${s.effectiveSelectedClipIds.size} clips · "
                                                            originTrack == TimelineTrack.TEXT ->
                                                                if ((vm.ui.value.textLaneByClipId[hitClipId] ?: 0) == 1) "T2 · " else "T1 · "
                                                            afterClip != null && afterClip.track != originTrack ->
                                                                "${afterClip.track.shortCode()} · "
                                                            else -> ""
                                                        }
                                                        activeClipDragLabel = "$prefix$sign${formatSmpte(abs(netDelta), liveFps)}"
                                                    }
                                                }
                                            } finally {
                                                if (started) {
                                                    activeClipDragId = null
                                                    activeClipDragLabel = null
                                                    clipDragSnapSec = null
                                                }
                                            }
                                        }
                                    }
                            ) {
                                OrderedRows.forEachIndexed { idx, row ->
                                    val track = row.track
                                    if (track == TimelineTrack.AUDIO) {
                                        Box(Modifier.fillMaxWidth().height(2.dp).background(PrTheme.BorderStrong))
                                    }
                                    val laneBg = if (idx % 2 == 0) PrTheme.BgTimelineLane else PrTheme.BgTimelineLaneAlt
                                    val trackState = state.trackStates[track] ?: TrackState()
                                    val trackClips = remember(resolved, track, row.textLane, state.textLaneByClipId) {
                                        resolved.filter { rc ->
                                            if (track == TimelineTrack.TEXT) {
                                                rc.clip.track == TimelineTrack.TEXT &&
                                                    (state.textLaneByClipId[rc.clip.id] ?: 0) == row.textLane
                                            } else {
                                                rc.clip.track == track
                                            }
                                        }
                                    }
                                    val throughEditPairs = remember(trackClips) {
                                        PremiereEditOps.findThroughEditPairs(trackClips)
                                    }
                                    val isDropTarget = activeDrag?.resolvedTrack == track &&
                                        (track != TimelineTrack.TEXT || row.textLane == 0)
                                    val dropLocked = isDropTarget && activeDrag?.isLockedTarget == true

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(trackHeight)
                                            .background(
                                                when {
                                                    dropLocked -> PrTheme.Danger.copy(alpha = 0.16f)
                                                    isDropTarget -> PrTheme.BlueSoft
                                                    else -> laneBg
                                                }
                                            )
                                            .onGloballyPositioned { coords ->
                                                if (track != TimelineTrack.TEXT || row.textLane == 0) {
                                                    dragController?.laneBoundsInRoot?.set(track, coords.boundsInRoot())
                                                }
                                            }
                                            .clipToBounds()
                                            .pointerInput(activeTool, track, row.textLane, pxPerSec) {
                                                detectTapGestures { pos ->
                                                    val t = ((pos.x / density.density) / pxPerSec).toDouble()
                                                    when (activeTool) {
                                                        PremiereTool.TYPE -> {
                                                            vm.seek(t)
                                                            vm.addText(lane = row.textLane)
                                                        }
                                                        PremiereTool.ZOOM -> {
                                                            onZoomChange((pxPerSec * 1.35f).coerceIn(10f, 220f))
                                                        }
                                                        else -> {
                                                            vm.select(null)
                                                            vm.seek(t)
                                                        }
                                                    }
                                                    onFocus()
                                                }
                                            }
                                    ) {
                                        // Locked track diagonal hatch (Premiere Pro style)
                                        if (trackState.locked) {
                                            Canvas(Modifier.fillMaxSize()) {
                                                val step = 12f * density.density
                                                val h = size.height
                                                var x = -h
                                                while (x < size.width + h) {
                                                    drawLine(
                                                        color = Color(0x16FFFFFF),
                                                        start = Offset(x, h),
                                                        end = Offset(x + h, 0f),
                                                        strokeWidth = 1f
                                                    )
                                                    x += step
                                                }
                                            }
                                        }

                                        // In/Out column tint
                                        val mIn = state.markInSec
                                        val mOut = state.markOutSec
                                        if (mIn != null || mOut != null) {
                                            val x1Dp = ((mIn ?: 0.0) * pxPerSec).dp
                                            val wDp = (max(0.05, (mOut ?: state.durationSec) - (mIn ?: 0.0)) * pxPerSec).dp
                                            Box(
                                                Modifier
                                                    .offset(x = x1Dp)
                                                    .width(wDp)
                                                    .fillMaxHeight()
                                                    .background(Color(0x143994F5))
                                            )
                                        }

                                        trackClips.forEach { rc ->
                                            val partner = throughEditPairs.firstOrNull {
                                                it.first.clip.id == rc.clip.id || it.second.clip.id == rc.clip.id
                                            }
                                            PrTimelineClipBlock(
                                                rc = rc,
                                                selected = rc.clip.id in state.effectiveSelectedClipIds,
                                                activeTool = activeTool,
                                                pxPerSec = pxPerSec,
                                                trackHeight = trackHeight,
                                                trackState = trackState,
                                                throughEditPair = partner,
                                                state = state,
                                                vm = vm,
                                                onSnapFlash = { clipDragSnapSec = it },
                                                onFocus = onFocus,
                                                liftedDragDeltaLabel = if (activeClipDragId == rc.clip.id) activeClipDragLabel else null,
                                                activePullEdge = if (rc.clip.id == state.selectedClipId) activePullEdge else null,
                                                onSelectPullEdge = { edge ->
                                                    vm.select(rc.clip.id)
                                                    onFocus()
                                                    onActivePullEdgeChanged(edge)
                                                },
                                                onPullTagDoubleClick = { edge ->
                                                    onFocus()
                                                    onActivePullEdgeChanged(edge)
                                                    onPullTagDoubleClick(rc.clip.id, edge)
                                                },
                                                onKeyframeSelected = onKeyframeSelected,
                                                onHaptic = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                            )
                                        }

                                        // Through-edit `⋈` bowtie seam marker (clickable to join!)
                                        throughEditPairs.forEach { (left, right) ->
                                            val seamX = (right.start * pxPerSec).dp
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .offset(x = seamX - 8.dp, y = (trackHeight - 14.dp) / 2f)
                                                    .size(16.dp, 14.dp)
                                                    .clip(RoundedCornerShape(3.dp))
                                                    .background(Color(0xCC111113))
                                                    .border(PrTheme.Hairline, Color(0xAAFFFFFF), RoundedCornerShape(3.dp))
                                                    .clickable(enabled = !trackState.locked) {
                                                        vm.joinThroughEdit(left.clip.id, right.clip.id)
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    }
                                            ) {
                                                Canvas(Modifier.size(10.dp, 7.dp)) {
                                                    val p = Path().apply {
                                                        moveTo(0f, 0f)
                                                        lineTo(size.width / 2f, size.height / 2f)
                                                        lineTo(0f, size.height)
                                                        close()
                                                        moveTo(size.width, 0f)
                                                        lineTo(size.width / 2f, size.height / 2f)
                                                        lineTo(size.width, size.height)
                                                        close()
                                                    }
                                                    drawPath(p, Color.White)
                                                }
                                            }
                                        }

                                        // Per-clip transition badges (only on clips whose own IN/OUT transition is set)
                                        if (track.isVisual) {
                                            val simpleById = state.simpleTransitions.associateBy { it.id }
                                            val fxById = state.effects.associateBy { it.id }
                                            trackClips.forEach { rc ->
                                                val inId = rc.clip.transition.takeIf { it.isNotBlank() && !it.equals("none", ignoreCase = true) }
                                                val outId = rc.clip.transitionOut.takeIf { it.isNotBlank() && !it.equals("none", ignoreCase = true) }
                                                listOfNotNull(
                                                    inId?.let { id -> Triple(id, rc.start, true) },
                                                    outId?.let { id -> Triple(id, rc.end, false) }
                                                ).forEach { (id, edgeSec, isIn) ->
                                                    val label = simpleById[id]?.label ?: fxById[id]?.name ?: id
                                                    val dur = (simpleById[id]?.durationSec ?: fxById[id]?.durationSec ?: rc.clip.transitionDuration).coerceAtLeast(0.16)
                                                    val wPxDp = ((dur / 2.0) * pxPerSec).toFloat().coerceAtLeast(16f)
                                                    val leftDp = if (isIn) (edgeSec * pxPerSec).toFloat() else (edgeSec * pxPerSec).toFloat() - wPxDp
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier
                                                            .offset(x = leftDp.dp, y = 2.dp)
                                                            .width(wPxDp.dp)
                                                            .height(trackHeight - 4.dp)
                                                            .clip(RoundedCornerShape(2.dp))
                                                            .background(PrTheme.BlueBright.copy(alpha = 0.30f))
                                                            .border(1.dp, PrTheme.BlueTimecode.copy(alpha = 0.9f), RoundedCornerShape(2.dp))
                                                            .clickable {
                                                                vm.seek(edgeSec)
                                                                onPullTagDoubleClick(rc.clip.id, if (isIn) TimelinePullEdge.LEFT else TimelinePullEdge.RIGHT)
                                                            }
                                                    ) {
                                                        if (wPxDp >= 30f) {
                                                            Text(
                                                                label,
                                                                color = Color.White,
                                                                fontSize = 6.5.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.padding(horizontal = 2.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        // Live drag-and-drop highlight border + translucent ghost clip preview
                                        if (isDropTarget && activeDrag != null) {
                                            val hlColor = if (dropLocked) PrTheme.Danger else PrTheme.BlueBright
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .height(1.dp)
                                                    .align(Alignment.TopCenter)
                                                    .background(hlColor)
                                            )
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .height(1.dp)
                                                    .align(Alignment.BottomCenter)
                                                    .background(hlColor)
                                            )
                                            val ghostStart = activeDrag.targetStartSec
                                            if (ghostStart != null) {
                                                val gxDp = (ghostStart * pxPerSec).dp
                                                val gwDp = max(24f, (activeDrag.asset.durationSec * pxPerSec).toFloat()).dp
                                                Box(
                                                    modifier = Modifier
                                                        .offset(x = gxDp, y = 2.dp)
                                                        .width(gwDp)
                                                        .height(trackHeight - 4.dp)
                                                        .alpha(0.72f)
                                                        .clip(RoundedCornerShape(3.dp))
                                                        .background(
                                                            if (dropLocked) PrTheme.Danger.copy(alpha = 0.55f)
                                                            else track.clipFill().copy(alpha = 0.65f)
                                                        )
                                                        .border(
                                                            width = 1.25.dp,
                                                            color = if (dropLocked) PrTheme.Danger else Color.White,
                                                            shape = RoundedCornerShape(3.dp)
                                                        )
                                                ) {
                                                    Box(
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .height(3.dp)
                                                            .background(if (dropLocked) PrTheme.Danger else track.clipAccent())
                                                    )
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Text(
                                                            if (dropLocked) "Locked" else activeDrag.asset.name,
                                                            color = Color.White,
                                                            fontSize = 8.5.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        if (!dropLocked && gwDp > 56.dp) {
                                                            Text(
                                                                formatSmpte(activeDrag.asset.durationSec, state.exportSettings.fps).takeLast(5),
                                                                color = Color(0xDDEEFFFD),
                                                                fontSize = 7.5.sp,
                                                                fontFamily = FontFamily.Monospace
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Box(Modifier.fillMaxWidth().height(0.75.dp).background(PrTheme.BorderSubtle))
                                }
                            }
                            marqueeRect?.let { r ->
                                Box(
                                    modifier = Modifier
                                        .offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                                        .size(
                                            width = with(density) { max(2f, r.width).toDp() },
                                            height = with(density) { max(2f, r.height).toDp() }
                                        )
                                        .background(PrTheme.BlueBright.copy(alpha = 0.22f))
                                        .border(1.dp, PrTheme.BlueTimecode, RoundedCornerShape(1.dp))
                                )
                            }
                        }
                    }

                    // Magnetic snap flash line (1.5dp cyan-white vertical guide + tiny diamond cap)
                    if (activeSnapFlashSec != null) {
                        val snapX = (activeSnapFlashSec * pxPerSec).dp - with(density) { hScroll.value.toDp() }
                        val rulerHDp = if (compact) 48.dp else 50.dp
                        if (snapX >= (-4).dp && snapX <= 2200.dp) {
                            Box(
                                modifier = Modifier
                                    .offset { IntOffset((snapX.toPx() - 0.75.dp.toPx()).roundToInt(), 0) }
                                    .width(1.5.dp)
                                    .fillMaxHeight()
                                    .background(Color(0xEE7CE8FF))
                            )
                            Box(
                                modifier = Modifier
                                    .offset { IntOffset((snapX.toPx() - 4.dp.toPx()).roundToInt(), (rulerHDp.toPx() - 4.dp.toPx()).roundToInt()) }
                                    .size(8.dp)
                            ) {
                                Canvas(Modifier.fillMaxSize()) {
                                    val r = size.width / 2f
                                    val p = Path().apply {
                                        moveTo(r, 0f)
                                        lineTo(size.width, r)
                                        lineTo(r, size.height)
                                        lineTo(0f, r)
                                        close()
                                    }
                                    drawPath(p, Color(0xFF7CE8FF))
                                }
                            }
                        }
                    }

                    // Blue Vertical Playhead + Classic Flat-Top Pentagon Handle (isolated 90Hz GPU layer)
                    PrLivePlayheadOverlay(
                        playheadFlow = vm.playhead,
                        pxPerSec = pxPerSec,
                        hScrollValue = hScroll.value,
                        compact = compact
                    )
                }
            }

            // Bottom Premiere-style interactive hollow-circle zoom bar (○━━━━○)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .background(PrTheme.BgPanelHeader)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "−",
                    color = PrTheme.TextMuted,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .clickable { onZoomChange((pxPerSec * 0.78f).coerceIn(10f, 220f)) }
                        .padding(horizontal = 3.dp)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pointerInput(Unit) {
                            detectTapGestures { pos ->
                                val frac = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                onZoomChange((10f + frac * 210f).coerceIn(10f, 220f))
                            }
                        }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                onZoomChange((10f + frac * 210f).coerceIn(10f, 220f))
                            }
                        }
                ) {
                    Box(Modifier.size(8.dp).border(1.3.dp, PrTheme.TextSecondary, CircleShape))
                    Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(PrTheme.BgControlHover)) {
                        val zoomFraction = ((pxPerSec - 10f) / 210f).coerceIn(0.06f, 1f)
                        Box(
                            Modifier
                                .fillMaxWidth(zoomFraction)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(PrTheme.BlueBright.copy(alpha = 0.75f))
                        )
                    }
                    Box(Modifier.size(8.dp).border(1.3.dp, PrTheme.TextSecondary, CircleShape))
                }
                Text(
                    "+",
                    color = PrTheme.TextMuted,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .clickable { onZoomChange((pxPerSec * 1.28f).coerceIn(10f, 220f)) }
                        .padding(horizontal = 3.dp)
                )
                Text("${pxPerSec.roundToInt()}px/s", color = PrTheme.TextDim, fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
            }
        }

        // Right-side Premiere Audio Meters VU Strip (honest calibrated -∞ dB scale)
        if (showAudioMeters) {
            Box(Modifier.width(PrTheme.Hairline).fillMaxHeight().background(PrTheme.BorderHairline))
            val meterLevels by vm.audioMeters.collectAsState()
            PrAudioMetersStrip(
                levels = meterLevels,
                modifier = Modifier.width(44.dp).fillMaxHeight()
            )
        }
    }
}

@Composable
private fun PrTrackHeaderRow(
    track: TimelineTrack,
    codeOverride: String = track.shortCode(),
    state: EditorUiState,
    trackState: TrackState,
    compact: Boolean,
    height: Dp,
    onSourcePatch: () -> Unit,
    onTarget: () -> Unit,
    onSyncLock: () -> Unit,
    onLock: () -> Unit,
    onEye: () -> Unit,
    onMute: () -> Unit,
    onSolo: () -> Unit
) {
    val isTargeted = track in state.targetedTracks
    val isSyncLocked = track in state.syncLockedTracks
    val isSourcePatched = (track.isVisual && state.sourcePatchVideo == track) ||
        (track.isAudio && state.sourcePatchAudio == track)
    val code = codeOverride

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .background(PrTheme.BgTrackHeader)
            .padding(horizontal = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // Source Patch column (only visual/audio)
        if (!compact && (track.isVisual || track.isAudio)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(22.dp)
                    .height(height - 8.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (isSourcePatched) PrTheme.Blue else Color.Transparent)
                    .clickable(onClick = onSourcePatch)
            ) {
                Text(
                    code,
                    color = if (isSourcePatched) Color.White else PrTheme.TextDim,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Track Lock
        PrIconTap(
            if (trackState.locked) PrIcon.LOCK else PrIcon.UNLOCK,
            tint = if (trackState.locked) PrTheme.Warning else PrTheme.TextDim,
            size = 10.dp,
            onClick = onLock
        )

        // Track Targeting blue pill (Premiere signature!)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .width(24.dp)
                .height(height - 8.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (isTargeted) PrTheme.BlueBright else PrTheme.BgControl)
                .clickable(onClick = onTarget)
        ) {
            Text(
                code,
                color = if (isTargeted) Color.White else PrTheme.TextSecondary,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (!compact) {
            PrIconTap(
                PrIcon.SYNC_LOCK,
                tint = if (isSyncLocked) PrTheme.TextSecondary else PrTheme.TextDim,
                size = 10.dp,
                onClick = onSyncLock
            )
        }

        Spacer(Modifier.weight(1f))

        // Eye (video/text) or M / S (audio)
        if (track.isAudio) {
            Text(
                "M",
                color = if (trackState.muted) Color.White else PrTheme.TextMuted,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (trackState.muted) PrTheme.Danger else Color.Transparent)
                    .clickable(onClick = onMute)
                    .padding(horizontal = 3.dp, vertical = 2.dp)
            )
            Text(
                "S",
                color = if (trackState.solo) Color.Black else PrTheme.TextMuted,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (trackState.solo) PrTheme.Warning else Color.Transparent)
                    .clickable(onClick = onSolo)
                    .padding(horizontal = 3.dp, vertical = 2.dp)
            )
        } else {
            PrIconTap(
                if (trackState.hidden) PrIcon.EYE_OFF else PrIcon.EYE,
                tint = if (trackState.hidden) PrTheme.Danger else PrTheme.TextSecondary,
                size = 11.dp,
                onClick = onEye
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PrTimelineClipBlock(
    rc: ResolvedClip,
    selected: Boolean,
    activeTool: PremiereTool,
    pxPerSec: Float,
    trackHeight: Dp,
    trackState: TrackState,
    throughEditPair: Pair<ResolvedClip, ResolvedClip>?,
    state: EditorUiState,
    vm: EditorViewModel,
    onSnapFlash: (Double?) -> Unit,
    onFocus: () -> Unit,
    liftedDragDeltaLabel: String? = null,
    activePullEdge: TimelinePullEdge? = null,
    onSelectPullEdge: (TimelinePullEdge) -> Unit = {},
    onPullTagDoubleClick: (TimelinePullEdge) -> Unit = {},
    onKeyframeSelected: () -> Unit = {},
    onHaptic: () -> Unit
) {
    val clip = rc.clip
    val density = LocalDensity.current
    val fps = state.exportSettings.fps
    val xDp = (rc.start * pxPerSec).dp
    val wDp = max(18f, (rc.duration * pxPerSec).toFloat()).dp

    var menuOpen by remember { mutableStateOf(false) }
    var dragDeltaLabel by remember { mutableStateOf<String?>(null) }

    val isAdjustment = clip.id in state.adjustmentClipIds
    val baseFill = if (isAdjustment) PrTheme.PurpleAdj.copy(alpha = 0.55f) else clip.track.clipFill()
    val accent = if (isAdjustment) PrTheme.PurpleAdj else clip.track.clipAccent()
    val asset = clip.assetId?.let { state.assetsById[it] }
    val isMediaOffline = clip.assetId != null && asset == null
    val isDimmed = trackState.hidden || trackState.muted
    val fxState = PremiereEditOps.fxBadgeState(clip)

    val hasMediaLimits = asset != null && asset.kind != AssetKind.COLOR && asset.kind != AssetKind.IMAGE
    val atMediaHead = hasMediaLimits && clip.trimIn <= 0.02
    val atMediaTail = hasMediaLimits && asset != null &&
        (clip.trimOut <= 0.0 || clip.trimOut >= asset.durationSec - 0.02)

    val clipShape = RoundedCornerShape(3.dp)

    Box(
        modifier = Modifier
            .offset(x = xDp, y = 2.dp)
            .width(wDp)
            .height(trackHeight - 4.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (isDimmed) 0.42f else 1f)
                .clip(clipShape)
                .background(if (isMediaOffline) Color(0xFF4A1B1B) else baseFill)
                .border(
                    width = if (selected) 1.5.dp else 0.75.dp,
                    color = when {
                        selected -> Color.White
                        isMediaOffline -> PrTheme.Danger.copy(alpha = 0.85f)
                        else -> Color(0x88000000)
                    },
                    shape = clipShape
                )
                // Secondary-click (mouse right-click) opens Premiere context menu
                .pointerInput(clip.id) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                vm.select(clip.id)
                                menuOpen = true
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
                .combinedClickable(
                    onClick = {
                        onFocus()
                        when (activeTool) {
                            PremiereTool.RAZOR -> {
                                vm.select(clip.id)
                                vm.splitAtPlayhead()
                                onHaptic()
                            }
                            PremiereTool.PEN -> {
                                vm.select(clip.id)
                                vm.toggleKeyframeAtPlayhead()
                            }
                            else -> vm.select(clip.id)
                        }
                    },
                    // Long press is handled below, for touch only: a mouse holding the left
                    // button is a drag, not a context menu.
                    onLongClick = {}
                )
                .pointerInput(clip.id) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (down.type != PointerType.Touch) return@awaitEachGesture
                        val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            waitForUpOrCancellation()
                        }
                        if (up == null) {
                            vm.select(clip.id)
                            menuOpen = true
                            onHaptic()
                        }
                    }
                }
        ) {
            // Filmstrip / image thumbnail strip behind clip label (cached off main thread)
            if (clip.track.isVisual && !isAdjustment && !isMediaOffline && asset != null && wDp >= 24.dp) {
                val thumbPath = asset.filmstripPaths.firstOrNull()
                    ?: asset.localPath?.takeIf { asset.kind == AssetKind.IMAGE }
                if (!thumbPath.isNullOrBlank()) {
                    var thumbImg by remember(thumbPath) { mutableStateOf(TimelineThumbCache.get(thumbPath)) }
                    LaunchedEffect(thumbPath) {
                        if (thumbImg == null) {
                            thumbImg = withContext(Dispatchers.IO) { TimelineThumbCache.decodeAndPut(thumbPath) }
                        }
                    }
                    thumbImg?.let { img ->
                        Image(
                            bitmap = img,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alpha = 0.42f,
                            modifier = Modifier.fillMaxSize().padding(top = 4.dp)
                        )
                    }
                }
            }

            // Clip top Premiere label strip
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(if (isMediaOffline) PrTheme.Danger else accent)
            )

            // Subtle media-offline diagonal stripe cue
            if (isMediaOffline) {
                Canvas(Modifier.fillMaxSize()) {
                    val step = 10f * density.density
                    val h = size.height
                    var x = -h
                    while (x < size.width + h) {
                        drawLine(
                            color = PrTheme.Danger.copy(alpha = 0.25f),
                            start = Offset(x, h),
                            end = Offset(x + h, 0f),
                            strokeWidth = 2f
                        )
                        x += step
                    }
                }
            }

            // Head/tail white corner media-limit triangles (Premiere Pro media boundary quirk)
            if (hasMediaLimits && (atMediaHead || atMediaTail)) {
                Canvas(Modifier.fillMaxSize()) {
                    val tri = 5.5f * density.density
                    if (atMediaHead) {
                        val p = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(tri, 0f)
                            lineTo(0f, tri)
                            close()
                        }
                        drawPath(p, Color(0xEEFFFFFF))
                    }
                    if (atMediaTail) {
                        val p = Path().apply {
                            moveTo(size.width, 0f)
                            lineTo(size.width - tri, 0f)
                            lineTo(size.width, tri)
                            close()
                        }
                        drawPath(p, Color(0xEEFFFFFF))
                    }
                }
            }

            // Audio real waveform peaks (sidecar/cache first, then asset.waveformPeaks; flat quiet line otherwise)
            if (clip.track.isAudio) {
                val peaks = asset?.let { state.waveformPeaksByAssetId[it.id] }
                    ?.takeIf { it.isNotEmpty() }
                    ?: asset?.waveformPeaks.orEmpty()
                Canvas(Modifier.fillMaxSize().padding(top = 12.dp, bottom = 2.dp)) {
                    val midY = size.height / 2f
                    if (peaks.isEmpty()) {
                        drawLine(accent.copy(alpha = 0.45f), Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1f)
                    } else {
                        val bars = peaks.size.coerceAtMost(80)
                        val step = size.width / bars.coerceAtLeast(1)
                        for (i in 0 until bars) {
                            val amp = peaks[(i * peaks.size / bars).coerceIn(0, peaks.lastIndex)].coerceIn(0.05f, 1f)
                            val barH = amp * size.height * 0.85f
                            drawLine(
                                accent,
                                Offset(i * step + step * 0.5f, midY - barH / 2f),
                                Offset(i * step + step * 0.5f, midY + barH / 2f),
                                strokeWidth = max(1f, step * 0.65f)
                            )
                        }
                    }
                }
            }

            // Clip filename + speed + color-coded fx / ADJ badge
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 7.dp, end = 7.dp, top = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (isAdjustment) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(2.dp))
                            .background(PrTheme.PurpleAdj)
                            .padding(horizontal = 3.dp, vertical = 0.5.dp)
                    ) {
                        Text("ADJ", color = Color.White, fontSize = 6.5.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    }
                }
                Text(
                    text = when {
                        isMediaOffline -> "Offline · ${clip.label}"
                        clip.track == TimelineTrack.TEXT -> clip.text.ifBlank { "Title" }
                        else -> clip.label
                    },
                    color = Color.White,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (abs(clip.speed - 1.0) > 0.001 && wDp > 64.dp) {
                    Text(
                        "%.1fx".format(clip.speed),
                        color = Color(0xFFDDEEFF),
                        fontSize = 7.5.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                if (wDp > 42.dp) {
                    val fxBg = when (fxState) {
                        PremiereEditOps.FxBadgeState.COLOR_OR_FX -> PrTheme.FxBadgeActive
                        PremiereEditOps.FxBadgeState.MOTION_ONLY -> PrTheme.Warning
                        PremiereEditOps.FxBadgeState.NONE -> Color(0x66000000)
                    }
                    val fxFg = if (fxState == PremiereEditOps.FxBadgeState.MOTION_ONLY) Color(0xFF181204) else Color.White
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(2.dp))
                            .background(fxBg)
                            .padding(horizontal = 3.dp, vertical = 0.5.dp)
                    ) {
                        Text("fx", color = fxFg, fontSize = 7.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Large, centered clickable keyframe diamonds (Motion/FX in cyan, Volume in green)
            val sortedMotionKfs = remember(clip.keyframes) { clip.keyframes.sortedBy { it.time } }
            val sortedVolKfs = remember(clip.volumeKeyframes) { clip.volumeKeyframes.sortedBy { it.time } }
            val hasAnyKf = sortedMotionKfs.isNotEmpty() || sortedVolKfs.isNotEmpty()
            if (hasAnyKf && wDp > 26.dp) {
                val clipDur = max(0.1, rc.duration)
                val padPx = with(density) { 6.dp.toPx() }
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .padding(horizontal = 4.dp)
                        .pointerInput(clip.id, clipDur, sortedMotionKfs, sortedVolKfs, activeTool) {
                            val hitPx = with(density) { 18.dp.toPx() }
                            detectTapGestures { pos ->
                                val w = (size.width - padPx * 2f).coerceAtLeast(1f)
                                var bestKind = "motion"
                                var bestIdx = -1
                                var bestDist = Float.MAX_VALUE
                                sortedMotionKfs.forEachIndexed { idx, kf ->
                                    val kx = padPx + ((kf.time / clipDur).toFloat().coerceIn(0f, 1f) * w)
                                    val d = abs(kx - pos.x)
                                    if (d < bestDist) { bestDist = d; bestKind = "motion"; bestIdx = idx }
                                }
                                sortedVolKfs.forEachIndexed { idx, pt ->
                                    val kx = padPx + ((pt.time / clipDur).toFloat().coerceIn(0f, 1f) * w)
                                    val d = abs(kx - pos.x)
                                    if (d < bestDist) { bestDist = d; bestKind = "volume"; bestIdx = idx }
                                }
                                if (bestIdx >= 0 && bestDist <= hitPx && activeTool != PremiereTool.RAZOR) {
                                    vm.selectKeyframe(clip.id, bestKind, bestIdx)
                                    onFocus()
                                    onKeyframeSelected()
                                } else {
                                    vm.select(clip.id)
                                    onFocus()
                                    when (activeTool) {
                                        PremiereTool.RAZOR -> { vm.splitAtPlayhead(); onHaptic() }
                                        PremiereTool.PEN -> vm.toggleKeyframeAtPlayhead()
                                        else -> Unit
                                    }
                                }
                            }
                        }
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = (size.width - padPx * 2f).coerceAtLeast(1f)
                        val cy = size.height / 2f
                        val maxR = size.height * 0.44f
                        // Subtle volume automation line for audio/video clips with volume keyframes
                        if (sortedVolKfs.size >= 2) {
                            val linePath = Path()
                            sortedVolKfs.forEachIndexed { i, pt ->
                                val kx = padPx + ((pt.time / clipDur).toFloat().coerceIn(0f, 1f) * w)
                                val ky = size.height - 2f - (pt.value.toFloat() / 200f).coerceIn(0f, 1f) * (size.height - 4f)
                                if (i == 0) linePath.moveTo(kx, ky) else linePath.lineTo(kx, ky)
                            }
                            drawPath(linePath, PrTheme.ClipAudio1Wave.copy(alpha = 0.7f), style = Stroke(width = 1.5f * density.density))
                        }
                        // Draw motion/FX diamonds
                        sortedMotionKfs.forEachIndexed { idx, kf ->
                            val kx = padPx + ((kf.time / clipDur).toFloat().coerceIn(0f, 1f) * w)
                            val isSel = selected && state.selectedKeyframeKind == "motion" && state.selectedKeyframeIndex == idx
                            val r = min(maxR, with(density) { (if (isSel) 10.dp else if (selected) 8.5.dp else 7.dp).toPx() })
                            val p = Path().apply {
                                moveTo(kx, cy - r)
                                lineTo(kx + r, cy)
                                lineTo(kx, cy + r)
                                lineTo(kx - r, cy)
                                close()
                            }
                            drawPath(p, if (isSel) Color(0xFFB8F3FF) else Color(0xFF7CE8FF))
                            drawPath(
                                p,
                                color = if (isSel) Color(0xFF3A3A3D) else Color(0xCC1A1A1D),
                                style = Stroke(width = with(density) { (if (isSel) 2.6.dp else 1.4.dp).toPx() })
                            )
                        }
                        // Draw volume diamonds
                        sortedVolKfs.forEachIndexed { idx, pt ->
                            val kx = padPx + ((pt.time / clipDur).toFloat().coerceIn(0f, 1f) * w)
                            val isSel = selected && state.selectedKeyframeKind == "volume" && state.selectedVolumeKeyframeIndex == idx
                            val r = min(maxR, with(density) { (if (isSel) 10.dp else if (selected) 8.5.dp else 7.dp).toPx() })
                            val p = Path().apply {
                                moveTo(kx, cy - r)
                                lineTo(kx + r, cy)
                                lineTo(kx, cy + r)
                                lineTo(kx - r, cy)
                                close()
                            }
                            drawPath(p, if (isSel) Color(0xFF9BFFCE) else PrTheme.ClipAudio1Wave)
                            drawPath(
                                p,
                                color = if (isSel) Color(0xFF3A3A3D) else Color(0xCC1A1A1D),
                                style = Stroke(width = with(density) { (if (isSel) 2.6.dp else 1.4.dp).toPx() })
                            )
                        }
                    }
                }
            }

            // Left trim handle / pull tag (visible when selected; click activates Shift/Ctrl+Arrow extent shortcuts)
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(14.dp)
                    .fillMaxHeight()
                    .pointerHoverIcon(PointerIcon.Default)
                    .pointerInput(clip.id) {
                        detectTapGestures(
                            onTap = { onSelectPullEdge(TimelinePullEdge.LEFT) },
                            onDoubleTap = { onPullTagDoubleClick(TimelinePullEdge.LEFT) }
                        )
                    }
                    .pointerInput(clip.id, pxPerSec) {
                        var startOrig = 0.0
                        detectHorizontalDragGestures(
                            onDragStart = {
                                vm.select(clip.id)
                                onSelectPullEdge(TimelinePullEdge.LEFT)
                                if (!trackState.locked) vm.snap()
                                startOrig = rc.start
                            },
                            onDragEnd = {
                                dragDeltaLabel = null
                                onSnapFlash(null)
                            },
                            onDragCancel = {
                                dragDeltaLabel = null
                                onSnapFlash(null)
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val deltaSec = ((dragAmount / density.density) / pxPerSec).toDouble()
                                val latest = vm.ui.value.clips.find { it.id == clip.id } ?: clip
                                val end = latest.startAt + TimelineEngine.clipDuration(latest, vm.ui.value.assetsById)
                                val newStart = (latest.startAt + deltaSec).coerceIn(0.0, max(0.0, end - 0.1))
                                vm.trimClip(clip.id, newStart, end)
                                val afterStart = vm.ui.value.clips.find { it.id == clip.id }?.startAt ?: newStart
                                val net = afterStart - startOrig
                                val sign = if (net >= 0) "+" else "−"
                                dragDeltaLabel = "$sign${formatSmpte(abs(net), fps)}"
                            }
                        )
                    }
            ) {
                if (selected) {
                    val leftActive = activePullEdge == TimelinePullEdge.LEFT
                    val tagColor = if (leftActive) Color.White else PrTheme.RenderYellow
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(8.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 4.dp, bottomEnd = 4.dp))
                            .background(tagColor)
                            .border(
                                width = 0.75.dp,
                                color = if (leftActive) PrTheme.BlueBright else Color(0x99000000),
                                shape = RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 4.dp, bottomEnd = 4.dp)
                            )
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            repeat(3) {
                                Box(Modifier.size(2.dp, 2.dp).clip(CircleShape).background(Color(0xAA1A1A1D)))
                            }
                        }
                    }
                }
            }

            // Right trim handle / pull tag (Selection=trim, Ripple=ripple tail, Rate Stretch=speed stretch!)
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(14.dp)
                    .fillMaxHeight()
                    .pointerInput(clip.id) {
                        detectTapGestures(
                            onTap = { onSelectPullEdge(TimelinePullEdge.RIGHT) },
                            onDoubleTap = { onPullTagDoubleClick(TimelinePullEdge.RIGHT) }
                        )
                    }
                    .pointerInput(clip.id, activeTool, pxPerSec) {
                        var endOrig = 0.0
                        detectHorizontalDragGestures(
                            onDragStart = {
                                vm.select(clip.id)
                                onSelectPullEdge(TimelinePullEdge.RIGHT)
                                if (!trackState.locked) vm.snap()
                                endOrig = rc.end
                            },
                            onDragEnd = {
                                dragDeltaLabel = null
                                onSnapFlash(null)
                            },
                            onDragCancel = {
                                dragDeltaLabel = null
                                onSnapFlash(null)
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val deltaSec = ((dragAmount / density.density) / pxPerSec).toDouble()
                                val latest = vm.ui.value.clips.find { it.id == clip.id } ?: clip
                                val end = latest.startAt + TimelineEngine.clipDuration(latest, vm.ui.value.assetsById)
                                val newEnd = max(latest.startAt + 0.1, end + deltaSec)
                                when (activeTool) {
                                    PremiereTool.RIPPLE -> {
                                        vm.rippleTrimTail(clip.id, newEnd)
                                        val afterClip = vm.ui.value.clips.find { it.id == clip.id }
                                        val afterEnd = if (afterClip != null) afterClip.startAt + TimelineEngine.clipDuration(afterClip, vm.ui.value.assetsById) else newEnd
                                        val net = afterEnd - endOrig
                                        val sign = if (net >= 0) "+" else "−"
                                        dragDeltaLabel = "$sign${formatSmpte(abs(net), fps)}"
                                    }
                                    PremiereTool.RATE_STRETCH -> {
                                        vm.rateStretchClip(clip.id, newEnd)
                                        val spd = vm.ui.value.clips.find { it.id == clip.id }?.speed ?: latest.speed
                                        dragDeltaLabel = "%.2fx".format(spd)
                                    }
                                    else -> {
                                        vm.trimClip(clip.id, latest.startAt, newEnd)
                                        val afterClip = vm.ui.value.clips.find { it.id == clip.id }
                                        val afterEnd = if (afterClip != null) afterClip.startAt + TimelineEngine.clipDuration(afterClip, vm.ui.value.assetsById) else newEnd
                                        val net = afterEnd - endOrig
                                        val sign = if (net >= 0) "+" else "−"
                                        dragDeltaLabel = "$sign${formatSmpte(abs(net), fps)}"
                                    }
                                }
                            }
                        )
                    }
            ) {
                if (selected) {
                    val rightActive = activePullEdge == TimelinePullEdge.RIGHT
                    val tagColor = if (rightActive) Color.White else PrTheme.RenderYellow
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .width(8.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 3.dp, bottomEnd = 3.dp))
                            .background(tagColor)
                            .border(
                                width = 0.75.dp,
                                color = if (rightActive) PrTheme.BlueBright else Color(0x99000000),
                                shape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 3.dp, bottomEnd = 3.dp)
                            )
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            repeat(3) {
                                Box(Modifier.size(2.dp, 2.dp).clip(CircleShape).background(Color(0xAA1A1A1D)))
                            }
                        }
                    }
                }
            }

            // Squircle frosted dark right-click / long-press context menu
            val localT = (state.playheadSec - clip.startAt).coerceAtLeast(0.0)
            val atKf = PremiereEditOps.nearestKeyframeIndex(clip.keyframes, localT) >= 0
            val hasClipboardClip = state.clipboardClip != null
            val hasCopiedAttrs = state.copiedAttributes != null
            val isLocked = trackState.locked

            PrSquircleMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                width = 236.dp
            ) {
                PrSquircleMenuItem("Split", "S / Ctrl+K", enabled = !isLocked) {
                    menuOpen = false; vm.splitAtPlayhead()
                }
                PrSquircleMenuItem("Add Marker", "M") {
                    menuOpen = false; vm.addMarker()
                }
                PrSquircleMenuItem("Trim Head", "Q", enabled = !isLocked) {
                    menuOpen = false; vm.trimHeadToPlayhead()
                }
                PrSquircleMenuItem("Trim Tail", "W", enabled = !isLocked) {
                    menuOpen = false; vm.trimTailToPlayhead()
                }
                if (clip.track.isVisual) {
                    PrSquircleMenuItem("J-Cut (Audio Lead)", "Alt+J", enabled = !isLocked) {
                        menuOpen = false; vm.applyJCut()
                    }
                    PrSquircleMenuItem("L-Cut (Audio Tail)", "Alt+L", enabled = !isLocked) {
                        menuOpen = false; vm.applyLCut()
                    }
                    PrSquircleMenuItem(
                        label = if (isAdjustment) "Disable Adjustment" else "Make Adjustment",
                        hint = "Ctrl+Alt+A",
                        tint = PrTheme.PurpleAdj,
                        enabled = !isLocked
                    ) {
                        menuOpen = false; vm.toggleAdjustmentOnSelected()
                    }
                }
                PrSquircleMenuDivider()
                PrSquircleMenuItem("Duplicate", "Ctrl+D", enabled = !isLocked) {
                    menuOpen = false; vm.duplicateSelected()
                }
                PrSquircleMenuItem("Copy", "Ctrl+C") {
                    menuOpen = false; vm.copySelected()
                }
                PrSquircleMenuItem("Paste", "Ctrl+V", enabled = hasClipboardClip && !isLocked) {
                    menuOpen = false; vm.pasteAtPlayhead()
                }
                PrSquircleMenuDivider()
                PrSquircleMenuItem(
                    label = if (atKf) "Remove Keyframe" else "Add Keyframe",
                    hint = "Alt+K",
                    enabled = !isLocked
                ) {
                    menuOpen = false; vm.toggleKeyframeAtPlayhead()
                }
                PrSquircleMenuItem("Copy Attributes") {
                    menuOpen = false; vm.copyAttributes()
                }
                PrSquircleMenuItem("Paste Attributes", enabled = hasCopiedAttrs && !isLocked) {
                    menuOpen = false; vm.pasteAttributes()
                }
                if (clip.track.isVisual) {
                    if (clip.track != TimelineTrack.VIDEO2) {
                        PrSquircleMenuItem("Move to V2", enabled = !isLocked && state.trackStates[TimelineTrack.VIDEO2]?.locked != true) {
                            menuOpen = false; vm.sendSelectedToTrack(TimelineTrack.VIDEO2)
                        }
                    }
                    if (clip.track != TimelineTrack.OVERLAY) {
                        PrSquircleMenuItem("Move to V3", enabled = !isLocked && state.trackStates[TimelineTrack.OVERLAY]?.locked != true) {
                            menuOpen = false; vm.sendSelectedToTrack(TimelineTrack.OVERLAY)
                        }
                    }
                    if (clip.track != TimelineTrack.VIDEO) {
                        PrSquircleMenuItem("Move to V1", enabled = !isLocked && state.trackStates[TimelineTrack.VIDEO]?.locked != true) {
                            menuOpen = false; vm.sendSelectedToTrack(TimelineTrack.VIDEO)
                        }
                    }
                } else if (clip.track.isAudio) {
                    val altAudio = if (clip.track == TimelineTrack.AUDIO) TimelineTrack.AUDIO2 else TimelineTrack.AUDIO
                    PrSquircleMenuItem("Move to ${altAudio.shortCode()}", enabled = !isLocked && state.trackStates[altAudio]?.locked != true) {
                        menuOpen = false; vm.sendSelectedToTrack(altAudio)
                    }
                }
                if (throughEditPair != null) {
                    PrSquircleMenuItem("Join Through Edit", "⋈", enabled = !isLocked) {
                        menuOpen = false; vm.joinThroughEdit(throughEditPair.first.clip.id, throughEditPair.second.clip.id)
                    }
                }
                PrSquircleMenuDivider()
                PrSquircleMenuItem("Reset Motion", enabled = !isLocked) {
                    menuOpen = false; vm.resetClipTransform()
                }
                PrSquircleMenuItem("Reset Color", enabled = !isLocked) {
                    menuOpen = false; vm.resetClipColor()
                }
                PrSquircleMenuItem(if (isLocked) "Unlock ${clip.track.shortCode()}" else "Lock ${clip.track.shortCode()}") {
                    menuOpen = false; vm.toggleTrackLock(clip.track)
                }
                PrSquircleMenuDivider()
                PrSquircleMenuItem("Ripple Delete", "Shift+Del", tint = PrTheme.Warning, enabled = !isLocked) {
                    menuOpen = false; vm.rippleDeleteSelected()
                }
                PrSquircleMenuItem("Delete", "Del", tint = PrTheme.Danger, enabled = !isLocked) {
                    menuOpen = false; vm.deleteSelected()
                }
            }
        }

        // Live drag timecode delta pill above the clip/edge
        (liftedDragDeltaLabel ?: dragDeltaLabel)?.let { label ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-20).dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xF0141416))
                    .border(PrTheme.Hairline, PrTheme.BlueBright.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    label,
                    color = Color.White,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
private fun PrContextMenuItem(
    label: String,
    hint: String,
    tint: Color = PrTheme.TextPrimary,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    PrSquircleMenuItem(label = label, hint = hint, tint = tint, enabled = enabled, onClick = onClick)
}

@Composable
private fun PrContextMenuDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
        thickness = PrTheme.Hairline,
        color = PrTheme.MenuBorder.copy(alpha = 0.5f)
    )
}

/**
 * Right-side calibrated stereo dB Audio Meters strip matching Premiere's Timeline layout.
 * Driven directly by real mixed stereo PCM peak levels published from [com.editpro.audio.LiveAudioEngine].
 */
@Composable
private fun PrAudioMetersStrip(
    levels: AudioMixMath.AudioMeterLevels,
    modifier: Modifier = Modifier
) {
    val dbMarks = listOf("0", "-6", "-12", "-18", "-24", "-30", "-36", "-42", "-48", "-54")
    val peakDb = maxOf(levels.leftDb, levels.rightDb)
    val peakLabel = if (peakDb <= AudioMixMath.MIN_DB + 0.5f) "−∞" else "%.0f".format(peakDb)
    val isLive = peakDb > AudioMixMath.MIN_DB + 0.5f

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .background(PrTheme.BgPanelDeep)
            .padding(vertical = 6.dp, horizontal = 3.dp)
    ) {
        Text("dB", color = PrTheme.TextDim, fontSize = 8.sp)
        Spacer(Modifier.height(3.dp))
        // Clip LED indicators (red when either channel hits near 0 dBFS)
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, bottom = 2.dp)
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .height(3.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(if (levels.leftClip) Color(0xFFFF3B30) else Color(0xFF281212))
            )
            Box(
                Modifier
                    .weight(1f)
                    .height(3.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(if (levels.rightClip) Color(0xFFFF3B30) else Color(0xFF281212))
            )
        }
        Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxHeight()
            ) {
                dbMarks.forEach { m ->
                    Text(m, color = PrTheme.TextDim, fontSize = 6.5.sp, fontFamily = FontFamily.Monospace)
                }
            }
            // Left & Right live peak meter wells
            Row(modifier = Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                PrMeterChannelBar(fraction = levels.leftNorm, modifier = Modifier.weight(1f).fillMaxHeight())
                PrMeterChannelBar(fraction = levels.rightNorm, modifier = Modifier.weight(1f).fillMaxHeight())
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            peakLabel,
            color = if (levels.leftClip || levels.rightClip) Color(0xFFFF453A) else if (isLive) PrTheme.TextPrimary else PrTheme.TextDim,
            fontSize = 8.sp,
            fontFamily = FontFamily.Monospace
        )
        Text(
            if (isLive) "L / R" else "IDLE",
            color = if (isLive) Color(0xFF3AC49F) else PrTheme.TextDim,
            fontSize = 6.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun PrMeterChannelBar(fraction: Float, modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(1.dp))
            .background(Color(0xFF0E0E0E))
            .border(0.5.dp, PrTheme.BorderSubtle)
    ) {
        val clamped = fraction.coerceIn(0f, 1f)
        if (clamped <= 0.005f) return@Canvas
        val barH = size.height * clamped
        val top = size.height - barH
        val brush = androidx.compose.ui.graphics.Brush.verticalGradient(
            0f to Color(0xFFFF3B30),   // 0 dB red
            0.16f to Color(0xFFFFCC00), // -10 dB yellow
            0.35f to Color(0xFF30D158), // -20 dB bright green
            1f to Color(0xFF1B8A5A),    // -60 dB deep green
            startY = 0f,
            endY = size.height
        )
        drawRect(
            brush = brush,
            topLeft = Offset(0f, top),
            size = Size(size.width, barH)
        )
    }
}

@Composable
internal fun PrLiveTimecode(
    playheadFlow: kotlinx.coroutines.flow.StateFlow<Double>,
    fps: Int,
    compact: Boolean
) {
    val sec by playheadFlow.collectAsState()
    Text(
        formatSmpte(sec, fps),
        style = if (compact) PrTheme.TimecodeMedium else PrTheme.TimecodeLarge,
        maxLines = 1
    )
}

@Composable
private fun PrLivePlayheadOverlay(
    playheadFlow: kotlinx.coroutines.flow.StateFlow<Double>,
    pxPerSec: Float,
    hScrollValue: Int,
    compact: Boolean
) {
    val sec by playheadFlow.collectAsState()
    val density = LocalDensity.current
    val playheadPx = with(density) { (sec * pxPerSec).dp.toPx() - hScrollValue }
    val pentagonPath = remember { Path() }
    val headTopPx = if (compact) 34f else 36f
    val headWPx = with(density) { 12.dp.toPx() }
    val headHPx = with(density) { 13.dp.toPx() }
    Canvas(
        modifier = Modifier
            .fillMaxHeight()
            .width(14.dp)
            .graphicsLayer {
                translationX = playheadPx - size.width / 2f
            }
    ) {
        val cx = size.width / 2f
        drawRect(Color(0x88000000), Offset(cx - 1.5f, 0f), Size(3f, size.height))
        drawRect(PrTheme.BlueBright, Offset(cx - 0.5f, 0f), Size(1.2f, size.height))
        val left = cx - headWPx / 2f
        val right = cx + headWPx / 2f
        val midY = headTopPx + headHPx * 0.58f
        val botY = headTopPx + headHPx
        pentagonPath.reset()
        pentagonPath.moveTo(left, headTopPx)
        pentagonPath.lineTo(right, headTopPx)
        pentagonPath.lineTo(right, midY)
        pentagonPath.lineTo(cx, botY)
        pentagonPath.lineTo(left, midY)
        pentagonPath.close()
        drawPath(pentagonPath, PrTheme.BlueTimecode)
        drawPath(pentagonPath, Color(0x66000000), style = Stroke(width = 1f))
    }
}
