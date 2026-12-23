package com.editpro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.ExperimentalFoundationApi
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import com.editpro.viewmodel.EditorUiState
import com.editpro.viewmodel.EditorViewModel
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** Ordered Premiere Pro track stack: titles & upper video above divider, audio below. */
private val OrderedTracks = listOf(
    TimelineTrack.TEXT,
    TimelineTrack.OVERLAY,
    TimelineTrack.VIDEO2,
    TimelineTrack.VIDEO,
    TimelineTrack.AUDIO,
    TimelineTrack.AUDIO2
)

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

private fun hasFxApplied(clip: TimelineClip): Boolean {
    val f = clip.filters
    return clip.keyframes.isNotEmpty() ||
        f.brightness != 100.0 || f.contrast != 100.0 || f.saturation != 100.0 ||
        f.temperature != 0.0 || f.tint != 0.0 || f.vignette != 0.0 ||
        f.sepia != 0.0 || f.invert != 0.0 ||
        f.liftR != 0.0 || f.gammaR != 0.0 || f.gainR != 0.0
}

@Composable
fun PrTimelinePanel(
    state: EditorUiState,
    vm: EditorViewModel,
    activeTool: PremiereTool,
    pxPerSec: Float,
    onZoomChange: (Float) -> Unit,
    onZoomFit: () -> Unit,
    focused: Boolean,
    onFocus: () -> Unit,
    compact: Boolean,
    showAudioMeters: Boolean,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()

    val headerWidth = if (compact) 84.dp else 128.dp
    val trackHeight = if (compact) 32.dp else 36.dp

    val totalSec = max(20.0, state.durationSec + 8.0)
    val contentWidthDp: Dp = (totalSec * pxPerSec).toFloat().dp
    val resolved = state.resolvedClips

    val borderColor = if (focused) PrTheme.BlueFocusBorder else PrTheme.BorderSubtle
    val cursorIcon = when (activeTool) {
        PremiereTool.RAZOR -> PointerIcon.Crosshair
        PremiereTool.HAND -> PointerIcon.Hand
        PremiereTool.TYPE -> PointerIcon.Text
        else -> PointerIcon.Default
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(3.dp))
            .background(PrTheme.BgPanel)
            .border(if (focused) 1.25.dp else 0.75.dp, borderColor, RoundedCornerShape(3.dp))
            .clickable(onClick = onFocus)
    ) {
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            // Sequence tab header bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .background(PrTheme.BgPanelHeader)
                    .padding(horizontal = 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                        .background(PrTheme.BgPanel)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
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

            Box(Modifier.fillMaxWidth().height(1.dp).background(PrTheme.Divider))

            // Main Timeline Area: Fixed Left Track Headers + Scrollable Track Lanes
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                // Left column: Blue Timecode + Toolbar + Track Headers
                Column(modifier = Modifier.width(headerWidth).fillMaxHeight().background(PrTheme.BgTrackHeader)) {
                    // Timecode readout cell
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (compact) 24.dp else 26.dp)
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            formatSmpte(state.playheadSec, state.exportSettings.fps),
                            style = if (compact) PrTheme.TimecodeMedium else PrTheme.TimecodeLarge,
                            maxLines = 1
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
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 4.dp)
                    ) {
                        PrIconTap(PrIcon.SNAP, tint = if (state.snapEnabled) PrTheme.BlueTimecode else PrTheme.TextMuted, size = 11.dp, activeBg = state.snapEnabled) {
                            vm.toggleSnap()
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        PrIconTap(PrIcon.LINK, tint = if (state.linkedSelection) PrTheme.BlueTimecode else PrTheme.TextMuted, size = 11.dp, activeBg = state.linkedSelection) {
                            vm.toggleLinkedSelection()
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

                    Box(Modifier.fillMaxWidth().height(1.dp).background(PrTheme.Divider))

                    // Scrollable track headers (mirrors lane vertical scroll)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(vScroll)
                    ) {
                        OrderedTracks.forEach { track ->
                            if (track == TimelineTrack.AUDIO) {
                                Box(Modifier.fillMaxWidth().height(2.dp).background(PrTheme.BorderStrong))
                            }
                            PrTrackHeaderRow(
                                track = track,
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

                Box(Modifier.width(1.dp).fillMaxHeight().background(PrTheme.BorderStrong))

                // Right column: Ruler + Tracks + Playhead with Wheel/Pinch Zoom & Scroll
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(PrTheme.BgTimelineLane)
                        .pointerHoverIcon(cursorIcon)
                        .pointerInput(pxPerSec) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.type == PointerEventType.Scroll) {
                                        val delta = event.changes.firstOrNull()?.scrollDelta ?: Offset.Zero
                                        if (event.keyboardModifiers.isAltPressed || event.keyboardModifiers.isCtrlPressed) {
                                            val factor = if (delta.y < 0f) 1.15f else 0.87f
                                            onZoomChange((pxPerSec * factor).coerceIn(10f, 220f))
                                        } else {
                                            val shiftPx = ((if (delta.x != 0f) delta.x else delta.y) * 56f).roundToInt()
                                            scope.launch {
                                                hScroll.scrollTo((hScroll.value + shiftPx).coerceIn(0, hScroll.maxValue))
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

                                // In/Out work area shade on ruler
                                val mIn = state.markInSec
                                val mOut = state.markOutSec
                                if (mIn != null || mOut != null) {
                                    val x1 = ((mIn ?: 0.0) * pxSec).toFloat()
                                    val x2 = ((mOut ?: state.durationSec) * pxSec).toFloat()
                                    drawRect(PrTheme.InOutShade, Offset(x1, 0f), androidx.compose.ui.geometry.Size(max(2f, x2 - x1), h))
                                }

                                // Premiere-style thin render status bar along bottom of ruler
                                val renderBarColor = if (state.clips.isEmpty()) PrTheme.Border else PrTheme.RenderYellow
                                drawRect(
                                    renderBarColor,
                                    Offset(0f, h - 2.5f),
                                    androidx.compose.ui.geometry.Size((max(0.0, state.durationSec) * pxSec).toFloat(), 2.5f)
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
                                        drawPath(p, Color(0xFF43C57E))
                                    }
                                }
                            }
                        }

                        Box(Modifier.width(contentWidthDp).height(1.dp).background(PrTheme.Divider))

                        // Scrollable track lanes
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .width(contentWidthDp)
                                .verticalScroll(vScroll)
                        ) {
                            Column(modifier = Modifier.width(contentWidthDp)) {
                                OrderedTracks.forEachIndexed { idx, track ->
                                    if (track == TimelineTrack.AUDIO) {
                                        Box(Modifier.fillMaxWidth().height(2.dp).background(PrTheme.BorderStrong))
                                    }
                                    val laneBg = if (idx % 2 == 0) PrTheme.BgTimelineLane else PrTheme.BgTimelineLaneAlt
                                    val trackClips = resolved.filter { it.clip.track == track }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(trackHeight)
                                            .background(laneBg)
                                            .clipToBounds()
                                            .pointerInput(activeTool, track, pxPerSec) {
                                                detectTapGestures { pos ->
                                                    val t = ((pos.x / density.density) / pxPerSec).toDouble()
                                                    when (activeTool) {
                                                        PremiereTool.TYPE -> {
                                                            vm.seek(t)
                                                            vm.addText()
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
                                            PrTimelineClipBlock(
                                                rc = rc,
                                                selected = rc.clip.id == state.selectedClipId,
                                                activeTool = activeTool,
                                                pxPerSec = pxPerSec,
                                                trackHeight = trackHeight,
                                                state = state,
                                                vm = vm,
                                                onFocus = onFocus,
                                                onHaptic = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                            )
                                        }
                                    }
                                    Box(Modifier.fillMaxWidth().height(0.75.dp).background(PrTheme.BorderSubtle))
                                }
                            }
                        }
                    }

                    // Blue Vertical Playhead + Classic Flat-Top Pentagon Handle (tracks horizontal scroll)
                    val playheadX = (state.playheadSec * pxPerSec).dp - with(density) { hScroll.value.toDp() }
                    if (playheadX >= (-8).dp && playheadX <= 2200.dp) {
                        Box(
                            modifier = Modifier
                                .offset { IntOffset((playheadX.toPx() - 1f).roundToInt(), 0) }
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(PrTheme.BlueBright)
                        )
                        Box(
                            modifier = Modifier
                                .offset { IntOffset((playheadX.toPx() - 6f).roundToInt(), if (compact) 34 else 36) }
                                .size(12.dp, 13.dp)
                        ) {
                            Canvas(Modifier.fillMaxSize()) {
                                val p = Path().apply {
                                    moveTo(0f, 0f)
                                    lineTo(size.width, 0f)
                                    lineTo(size.width, size.height * 0.58f)
                                    lineTo(size.width / 2f, size.height)
                                    lineTo(0f, size.height * 0.58f)
                                    close()
                                }
                                drawPath(p, PrTheme.BlueTimecode)
                            }
                        }
                    }
                }
            }

            // Bottom Premiere-style hollow-circle zoom & scroll bar (○━━━━○)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .background(PrTheme.BgPanelHeader)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("−", color = PrTheme.TextMuted, fontSize = 11.sp, modifier = Modifier.clickable { onZoomChange((pxPerSec * 0.78f).coerceIn(10f, 220f)) })
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(Modifier.size(8.dp).border(1.4.dp, PrTheme.TextSecondary, CircleShape))
                    Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(PrTheme.BgControlHover)) {
                        val zoomFraction = ((pxPerSec - 10f) / 210f).coerceIn(0.08f, 1f)
                        Box(
                            Modifier
                                .fillMaxWidth(zoomFraction)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(PrTheme.BorderStrong)
                        )
                    }
                    Box(Modifier.size(8.dp).border(1.4.dp, PrTheme.TextSecondary, CircleShape))
                }
                Text("+", color = PrTheme.TextMuted, fontSize = 11.sp, modifier = Modifier.clickable { onZoomChange((pxPerSec * 1.28f).coerceIn(10f, 220f)) })
                Text("${pxPerSec.roundToInt()}px/s", color = PrTheme.TextDim, fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
            }
        }

        // Right-side Premiere Audio Meters VU Strip (honest calibrated -∞ dB scale)
        if (showAudioMeters) {
            Box(Modifier.width(1.dp).fillMaxHeight().background(PrTheme.Divider))
            PrAudioMetersStrip(modifier = Modifier.width(42.dp).fillMaxHeight())
        }
    }
}

@Composable
private fun PrTrackHeaderRow(
    track: TimelineTrack,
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
    val code = track.shortCode()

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
    state: EditorUiState,
    vm: EditorViewModel,
    onFocus: () -> Unit,
    onHaptic: () -> Unit
) {
    val clip = rc.clip
    val density = LocalDensity.current
    val xDp = (rc.start * pxPerSec).dp
    val wDp = max(18f, (rc.duration * pxPerSec).toFloat()).dp
    var menuOpen by remember { mutableStateOf(false) }
    var dragAccumX by remember { mutableFloatStateOf(0f) }

    val baseFill = clip.track.clipFill()
    val accent = clip.track.clipAccent()
    val asset = clip.assetId?.let { state.assetsById[it] }
    val fxOn = hasFxApplied(clip)

    Box(
        modifier = Modifier
            .offset(x = xDp, y = 2.dp)
            .width(wDp)
            .height(trackHeight - 4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(baseFill)
            .border(
                width = if (selected) 1.6.dp else 0.75.dp,
                color = if (selected) Color.White else Color(0x88000000),
                shape = RoundedCornerShape(2.dp)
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
                onLongClick = {
                    vm.select(clip.id)
                    menuOpen = true
                    onHaptic()
                }
            )
            .pointerInput(clip.id, activeTool, pxPerSec) {
                if (activeTool == PremiereTool.SELECTION || activeTool == PremiereTool.SLIDE || activeTool == PremiereTool.SLIP) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            vm.select(clip.id)
                            vm.snap()
                            dragAccumX = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            dragAccumX += dragAmount
                            val deltaSec = ((dragAmount / density.density) / pxPerSec).toDouble()
                            if (activeTool == PremiereTool.SLIP) {
                                vm.slipClip(clip.id, -deltaSec * clip.speed)
                            } else {
                                val latest = vm.ui.value.clips.find { it.id == clip.id } ?: clip
                                vm.moveClip(clip.id, latest.track, latest.startAt + deltaSec)
                            }
                        }
                    )
                }
            }
    ) {
        // Clip top Premiere label strip
        Box(Modifier.fillMaxWidth().height(4.dp).background(accent))

        // Audio real waveform peaks (only when MediaAsset has analyzed peaks; flat quiet line otherwise!)
        if (clip.track.isAudio) {
            val peaks = asset?.waveformPeaks.orEmpty()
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

        // Clip filename + speed + fx badge
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 7.dp, end = 7.dp, top = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = if (clip.track == TimelineTrack.TEXT) clip.text.ifBlank { "Title" } else clip.label,
                color = Color.White,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (clip.speed != 1.0 && wDp > 64.dp) {
                Text(
                    "%.1fx".format(clip.speed),
                    color = Color(0xFFDDEEFF),
                    fontSize = 7.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            if (wDp > 42.dp) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (fxOn) PrTheme.FxBadgeActive else Color(0x66000000))
                        .padding(horizontal = 3.dp, vertical = 0.5.dp)
                ) {
                    Text("fx", color = Color.White, fontSize = 7.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Left trim handle (wide invisible touch target for Android fingers)
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(12.dp)
                .fillMaxHeight()
                .pointerHoverIcon(PointerIcon.Default)
                .pointerInput(clip.id, pxPerSec) {
                    detectHorizontalDragGestures(
                        onDragStart = { vm.select(clip.id); vm.snap() },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val deltaSec = ((dragAmount / density.density) / pxPerSec).toDouble()
                            val latest = vm.ui.value.clips.find { it.id == clip.id } ?: clip
                            val end = latest.startAt + com.editpro.model.TimelineEngine.clipDuration(latest, vm.ui.value.assetsById)
                            val newStart = (latest.startAt + deltaSec).coerceIn(0.0, max(0.0, end - 0.1))
                            vm.trimClip(clip.id, newStart, end)
                        }
                    )
                }
        ) {
            if (selected) {
                Box(Modifier.align(Alignment.CenterStart).width(3.dp).fillMaxHeight().background(PrTheme.RenderYellow))
            }
        }

        // Right trim handle (Selection=trim, Ripple=ripple tail, Rate Stretch=speed stretch!)
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(12.dp)
                .fillMaxHeight()
                .pointerInput(clip.id, activeTool, pxPerSec) {
                    detectHorizontalDragGestures(
                        onDragStart = { vm.select(clip.id); vm.snap() },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val deltaSec = ((dragAmount / density.density) / pxPerSec).toDouble()
                            val latest = vm.ui.value.clips.find { it.id == clip.id } ?: clip
                            val end = latest.startAt + com.editpro.model.TimelineEngine.clipDuration(latest, vm.ui.value.assetsById)
                            val newEnd = max(latest.startAt + 0.1, end + deltaSec)
                            when (activeTool) {
                                PremiereTool.RIPPLE -> vm.rippleTrimTail(clip.id, newEnd)
                                PremiereTool.RATE_STRETCH -> vm.rateStretchClip(clip.id, newEnd)
                                else -> vm.trimClip(clip.id, latest.startAt, newEnd)
                            }
                        }
                    )
                }
        ) {
            if (selected) {
                Box(Modifier.align(Alignment.CenterEnd).width(3.dp).fillMaxHeight().background(PrTheme.RenderYellow))
            }
        }

        // Right-click / long-press context menu
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            modifier = Modifier.background(PrTheme.BgPanelElevated)
        ) {
            DropdownMenuItem(text = { Text("Split at Playhead (Ctrl+K)", color = PrTheme.TextPrimary, fontSize = 11.sp) }, onClick = { menuOpen = false; vm.splitAtPlayhead() })
            DropdownMenuItem(text = { Text("Ripple Trim Head (Q)", color = PrTheme.TextPrimary, fontSize = 11.sp) }, onClick = { menuOpen = false; vm.trimHeadToPlayhead() })
            DropdownMenuItem(text = { Text("Ripple Trim Tail (W)", color = PrTheme.TextPrimary, fontSize = 11.sp) }, onClick = { menuOpen = false; vm.trimTailToPlayhead() })
            DropdownMenuItem(text = { Text("Duplicate (Ctrl+D)", color = PrTheme.TextPrimary, fontSize = 11.sp) }, onClick = { menuOpen = false; vm.duplicateSelected() })
            DropdownMenuItem(text = { Text("Copy (Ctrl+C)", color = PrTheme.TextPrimary, fontSize = 11.sp) }, onClick = { menuOpen = false; vm.copySelected() })
            DropdownMenuItem(text = { Text("Reset Motion", color = PrTheme.TextPrimary, fontSize = 11.sp) }, onClick = { menuOpen = false; vm.resetClipTransform() })
            DropdownMenuItem(text = { Text("Reset Color", color = PrTheme.TextPrimary, fontSize = 11.sp) }, onClick = { menuOpen = false; vm.resetClipColor() })
            DropdownMenuItem(text = { Text("Ripple Delete (Shift+Del)", color = PrTheme.Warning, fontSize = 11.sp) }, onClick = { menuOpen = false; vm.rippleDeleteSelected() })
            DropdownMenuItem(text = { Text("Delete (Del)", color = PrTheme.Danger, fontSize = 11.sp) }, onClick = { menuOpen = false; vm.deleteSelected() })
        }
    }
}

/**
 * Right-side calibrated stereo dB Audio Meters strip matching Premiere's Timeline layout.
 * Honestly displays static `-∞ dB` scale — no fake animated sine waves while live preview audio is unimplemented.
 */
@Composable
private fun PrAudioMetersStrip(modifier: Modifier = Modifier) {
    val dbMarks = listOf("0", "-6", "-12", "-18", "-24", "-30", "-36", "-42", "-48", "-54")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .background(PrTheme.BgPanelDeep)
            .padding(vertical = 6.dp, horizontal = 3.dp)
    ) {
        Text("dB", color = PrTheme.TextDim, fontSize = 8.sp)
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxHeight()
            ) {
                dbMarks.forEach { m ->
                    Text(m, color = PrTheme.TextDim, fontSize = 6.5.sp, fontFamily = FontFamily.Monospace)
                }
            }
            // Left & Right passive meter wells
            Row(modifier = Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(1.dp)).background(Color(0xFF0E0E0E)).border(0.5.dp, PrTheme.BorderSubtle))
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(1.dp)).background(Color(0xFF0E0E0E)).border(0.5.dp, PrTheme.BorderSubtle))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("−∞", color = PrTheme.TextDim, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
        Text("MUTE", color = PrTheme.TextDim, fontSize = 6.5.sp, fontWeight = FontWeight.Bold)
    }
}
