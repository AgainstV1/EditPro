package com.editpro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.editpro.effects.EffectDefinition
import com.editpro.effects.EffectKind
import com.editpro.gpu.GpuPreviewView
import com.editpro.model.AssetKind
import com.editpro.model.ExportSettings
import com.editpro.model.Keyframe
import com.editpro.model.MediaAsset
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineMarker
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import com.editpro.model.formatTimecode
import com.editpro.viewmodel.EditorUiState
import com.editpro.viewmodel.EditorViewModel
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

// Refined dark studio palette
private val Bg = Color(0xFF0A0B0E)
private val StageBg = Color(0xFF07080A)
private val Panel = Color(0xFF12141A)
private val PanelElevated = Color(0xFF191C24)
private val Control = Color(0xFF222631)
private val Line = Color(0xFF282D3A)
private val TextMain = Color(0xFFF3F4F6)
private val TextMuted = Color(0xFF9CA3AF)
private val TextDim = Color(0xFF6B7280)
private val Accent = Color(0xFF3B82F6)
private val AccentSoft = Color(0x283B82F6)
private val PlayheadRed = Color(0xFFEF4444)
private val Gold = Color(0xFFF59E0B)
private val Green = Color(0xFF22C55E)

private enum class StudioInspectorTab(val label: String) {
    TRANSFORM("Edit"),
    LOOKS("Looks"),
    TRANSITIONS("3D FX"),
    TEXT("Text")
}

private fun trackColor(track: TimelineTrack): Color = when (track) {
    TimelineTrack.VIDEO -> Color(0xFF2563EB)
    TimelineTrack.VIDEO2 -> Color(0xFF0D9488)
    TimelineTrack.OVERLAY -> Color(0xFF7C3AED)
    TimelineTrack.TEXT -> Color(0xFFD97706)
    TimelineTrack.AUDIO -> Color(0xFF16A34A)
    TimelineTrack.AUDIO2 -> Color(0xFF059669)
}

private fun shortTrackLabel(track: TimelineTrack): String = when (track) {
    TimelineTrack.VIDEO -> "VIDEO 1"
    TimelineTrack.VIDEO2 -> "VIDEO 2"
    TimelineTrack.OVERLAY -> "OVERLAY"
    TimelineTrack.TEXT -> "TEXT"
    TimelineTrack.AUDIO -> "AUDIO 1"
    TimelineTrack.AUDIO2 -> "AUDIO 2"
}

private fun niceRulerStep(raw: Double): Double {
    val v = max(0.1, raw)
    val p = 10.0.pow(floor(log10(v)))
    val n = v / p
    return p * when {
        n <= 1.0 -> 1.0
        n <= 2.0 -> 2.0
        n <= 5.0 -> 5.0
        else -> 10.0
    }
}

@Composable
fun EditorScreen(
    vm: EditorViewModel,
    state: EditorUiState,
    onBack: () -> Unit,
    onImport: () -> Unit
) {
    var showExport by remember { mutableStateOf(false) }
    var timelineZoom by remember { mutableStateOf(64f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
    ) {
        StudioTopBar(
            state = state,
            onBack = onBack,
            onRename = vm::setProjectName,
            onUndo = vm::undo,
            onRedo = vm::redo,
            onSave = { vm.saveProject() },
            onExport = { showExport = true }
        )

        // Three-pane studio workspace: Media Bin | Preview Stage + Transport | Inspector
        Row(
            modifier = Modifier
                .weight(0.56f)
                .fillMaxWidth()
        ) {
            MediaBinPanel(
                state = state,
                onImport = onImport,
                onAddAsset = vm::addToTimeline,
                onAddText = vm::addText,
                onAddColor = { vm.addSolidColor("#1E293B", "Color Matte") },
                modifier = Modifier
                    .width(236.dp)
                    .fillMaxHeight()
            )

            Box(Modifier.width(1.dp).fillMaxHeight().background(Line))

            PreviewStagePanel(
                state = state,
                onImport = onImport,
                onPlayPause = vm::togglePlay,
                onSeek = vm::seek,
                onStepFrame = vm::stepFrames,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )

            Box(Modifier.width(1.dp).fillMaxHeight().background(Line))

            InspectorPanel(
                vm = vm,
                state = state,
                modifier = Modifier
                    .width(268.dp)
                    .fillMaxHeight()
            )
        }

        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))

        // Full-width multi-track timeline
        StudioTimeline(
            state = state,
            pxPerSec = timelineZoom,
            onZoomChange = { timelineZoom = it.coerceIn(18f, 200f) },
            onSeek = vm::seek,
            onSelect = vm::select,
            onMove = vm::moveClip,
            onTrim = vm::trimClip,
            onSnap = vm::snap,
            onSplit = vm::splitAtPlayhead,
            onDuplicate = vm::duplicateSelected,
            onRippleDelete = vm::rippleDeleteSelected,
            onDelete = vm::deleteSelected,
            onAddText = vm::addText,
            onAddMarker = vm::addMarker,
            onToggleLock = vm::toggleTrackLock,
            onToggleHidden = vm::toggleTrackHidden,
            onToggleMute = vm::toggleTrackMute,
            onToggleSolo = vm::toggleTrackSolo,
            modifier = Modifier
                .weight(0.44f)
                .fillMaxWidth()
        )
    }

    if (showExport) {
        ExportSheet(
            settings = state.exportSettings,
            useGpu = state.useGpuExport,
            exporting = state.isExporting,
            progress = state.exportProgress,
            status = state.exportStatus,
            onChange = vm::setExportSettings,
            onToggleGpu = vm::setUseGpuExport,
            onExport = vm::export,
            onCancel = vm::cancelExport,
            onDismiss = { showExport = false }
        )
    }

    state.toast?.let { message ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 20.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Text(
                text = message,
                color = TextMain,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(PanelElevated)
                    .border(0.75.dp, Line, RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }
    }
}

// ---------------------------------------------------------------------------
// TOP BAR (clean, minimal, uncluttered)
// ---------------------------------------------------------------------------

@Composable
private fun StudioTopBar(
    state: EditorUiState,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSave: () -> Unit,
    onExport: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(Panel)
            .border(0.5.dp, Line)
            .padding(horizontal = 12.dp)
    ) {
        GhostChip("← Projects", onBack)

        Box(Modifier.width(1.dp).height(18.dp).background(Line))

        BasicTextField(
            value = state.projectName,
            onValueChange = onRename,
            singleLine = true,
            cursorBrush = SolidColor(Accent),
            textStyle = TextStyle(
                color = TextMain,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            ),
            modifier = Modifier
                .width(180.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Control.copy(alpha = 0.55f))
                .padding(horizontal = 10.dp, vertical = 5.dp)
        )

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(AccentSoft)
                .border(0.75.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                .padding(horizontal = 7.dp, vertical = 3.dp)
        ) {
            Text(
                text = "GLES 2.0",
                color = Accent,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp
            )
        }

        Spacer(Modifier.weight(1f))

        GhostChip("Undo", onUndo, enabled = state.canUndo)
        GhostChip("Redo", onRedo, enabled = state.canRedo)
        GhostChip("Save", onSave)

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .height(30.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(Accent)
                .clickable(onClick = onExport)
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = "Export",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

// ---------------------------------------------------------------------------
// LEFT PANE: MEDIA BIN
// ---------------------------------------------------------------------------

@Composable
private fun MediaBinPanel(
    state: EditorUiState,
    onImport: () -> Unit,
    onAddAsset: (MediaAsset) -> Unit,
    onAddText: () -> Unit,
    onAddColor: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(Panel)
            .padding(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            SectionLabel("MEDIA")
            Spacer(Modifier.weight(1f))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Accent)
                    .clickable(onClick = onImport)
                    .padding(horizontal = 10.dp)
            ) {
                Text("+ Import", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.weight(1f)) { GhostChip("+ Title", onAddText, fillWidth = true) }
            Box(modifier = Modifier.weight(1f)) { GhostChip("+ Matte", onAddColor, fillWidth = true) }
        }

        Spacer(Modifier.height(10.dp))

        if (state.assets.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(PanelElevated.copy(alpha = 0.6f))
                    .border(0.75.dp, Line, RoundedCornerShape(10.dp))
                    .clickable(onClick = onImport)
                    .padding(16.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("+", color = TextMuted, fontSize = 22.sp, fontWeight = FontWeight.Light)
                    Text("Import video, photo\nor audio clips", color = TextMuted, fontSize = 11.sp, textAlign = TextAlign.Center, lineHeight = 15.sp)
                }
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                state.assets.forEach { asset ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(PanelElevated)
                            .border(0.75.dp, Line, RoundedCornerShape(8.dp))
                            .clickable { onAddAsset(asset) }
                            .padding(horizontal = 8.dp, vertical = 7.dp)
                    ) {
                        val badgeColor = when (asset.kind) {
                            AssetKind.VIDEO -> Color(0xFF2563EB)
                            AssetKind.AUDIO -> Color(0xFF16A34A)
                            AssetKind.IMAGE -> Color(0xFF7C3AED)
                            AssetKind.COLOR -> runCatching { Color(android.graphics.Color.parseColor(asset.colorHex ?: "#334155")) }.getOrDefault(Color(0xFF334155))
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(width = 34.dp, height = 26.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(badgeColor.copy(alpha = 0.25f))
                                .border(0.75.dp, badgeColor.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                        ) {
                            Text(
                                text = when (asset.kind) {
                                    AssetKind.VIDEO -> "▶"
                                    AssetKind.AUDIO -> "♪"
                                    AssetKind.IMAGE -> "IMG"
                                    AssetKind.COLOR -> "CLR"
                                },
                                color = badgeColor,
                                fontSize = if (asset.kind == AssetKind.VIDEO || asset.kind == AssetKind.AUDIO) 11.sp else 7.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(asset.name, color = TextMain, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(formatTimecode(asset.durationSec), color = TextDim, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
                        }
                        Text("+", color = Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// CENTER PANE: FRAMED PREVIEW STAGE + PRO TRANSPORT BAR
// ---------------------------------------------------------------------------

@Composable
private fun PreviewStagePanel(
    state: EditorUiState,
    onImport: () -> Unit,
    onPlayPause: () -> Unit,
    onSeek: (Double) -> Unit,
    onStepFrame: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val active = state.playheadResolved
    val hasVisual = active.any { it.clip.track.isVisual && it.clip.assetId != null }
    val texts = active.filter { it.clip.track == TimelineTrack.TEXT }

    val stageAspect = when (state.exportSettings.aspect) {
        "portrait" -> 9f / 16f
        "square" -> 1f
        else -> 16f / 9f
    }

    Column(modifier = modifier.background(StageBg)) {
        // Framed 16:9 / 9:16 / 1:1 canvas stage
        BoxWithConstraints(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .aspectRatio(stageAspect, matchHeightConstraintsFirst = (maxWidth / maxHeight) > stageAspect)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color(0xFF13161E), Color(0xFF0A0B0F))
                        )
                    )
                    .border(
                        width = 1.dp,
                        color = if (state.activeLook != null || state.activeTransition != null) {
                            Accent.copy(alpha = 0.6f)
                        } else {
                            Line
                        },
                        shape = RoundedCornerShape(10.dp)
                    )
            ) {
                if (!hasVisual && texts.isEmpty()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(PanelElevated)
                                .border(1.dp, Line, CircleShape)
                        ) {
                            Text("▶", color = TextDim, fontSize = 18.sp)
                        }
                        Text(
                            text = if (state.clips.isEmpty()) "Drop a clip onto the timeline to preview" else "No clip at playhead",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                        if (state.clips.isEmpty()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(Control)
                                    .border(0.75.dp, Line, RoundedCornerShape(7.dp))
                                    .clickable(onClick = onImport)
                                    .padding(horizontal = 14.dp, vertical = 7.dp)
                            ) {
                                Text("Import Media", color = TextMain, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                } else {
                    if (hasVisual) {
                        GpuPreviewView(
                            state = state,
                            activeLook = state.activeLook,
                            activeTransition = state.activeTransition,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    texts.forEach { rc ->
                        val textAnim = TimelineEngine.animatedProps(rc.clip, state.playheadSec - rc.start)
                        Text(
                            rc.clip.text,
                            color = runCatching { Color(android.graphics.Color.parseColor(rc.clip.textColor)) }
                                .getOrDefault(Color.White),
                            fontSize = (rc.clip.fontSize * 0.48f).sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.graphicsLayer {
                                alpha = (textAnim.opacity / 100.0).toFloat().coerceIn(0f, 1f)
                                val sc = (textAnim.scale / 100.0).toFloat()
                                scaleX = sc
                                scaleY = sc
                                rotationZ = textAnim.rotation.toFloat()
                                translationX = (textAnim.x / 100.0 * size.width).toFloat()
                                translationY = (textAnim.y / 100.0 * size.height).toFloat()
                            }
                        )
                    }
                }

                // Subtle active effect pill inside top-right corner of the frame
                val activeBadge = listOfNotNull(state.activeLook?.name, state.activeTransition?.name).joinToString(" · ")
                if (activeBadge.isNotEmpty()) {
                    Text(
                        text = activeBadge,
                        color = Color.White,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(0xCC0D0E12))
                            .border(0.5.dp, Accent.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        // Dedicated Transport Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(Panel)
                .border(0.5.dp, Line)
                .padding(horizontal = 14.dp)
        ) {
            Text(
                text = "${formatTimecode(state.playheadSec)} / ${formatTimecode(state.durationSec)}",
                color = TextMuted,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.width(142.dp)
            )

            Spacer(Modifier.weight(1f))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TransportBtn("|◀") { onSeek(0.0) }
                TransportBtn("−1f") { onStepFrame(-1) }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Accent)
                        .clickable(onClick = onPlayPause)
                ) {
                    Text(
                        text = if (state.isPlaying) "Ⅱ" else "▶",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                TransportBtn("+1f") { onStepFrame(1) }
                TransportBtn("▶|") { onSeek(state.durationSec) }
            }

            Spacer(Modifier.weight(1f))

            Text(
                text = "${state.exportSettings.resolution} · ${state.exportSettings.fps}fps",
                color = TextDim,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun TransportBtn(label: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 34.dp, height = 28.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Control)
            .border(0.5.dp, Line, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
    ) {
        Text(label, color = TextMain, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ---------------------------------------------------------------------------
// RIGHT PANE: CONTEXTUAL INSPECTOR (Edit / Looks / 3D FX / Text)
// ---------------------------------------------------------------------------

@Composable
private fun InspectorPanel(
    vm: EditorViewModel,
    state: EditorUiState,
    modifier: Modifier = Modifier
) {
    var tab by remember { mutableStateOf(StudioInspectorTab.LOOKS) }
    val clip = state.selectedClip
    val looks = state.effects.filter { it.kind == EffectKind.LOOK }
    val transitions = state.effects.filter { it.kind == EffectKind.TRANSITION }

    LaunchedEffect(clip?.id) {
        if (clip != null) {
            tab = if (clip.track == TimelineTrack.TEXT) StudioInspectorTab.TEXT else StudioInspectorTab.TRANSFORM
        }
    }

    Column(
        modifier = modifier
            .background(Panel)
            .padding(12.dp)
    ) {
        // Segmented tab strip
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Bg)
                .padding(3.dp)
        ) {
            StudioInspectorTab.entries.forEach { t ->
                val active = tab == t
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(26.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) PanelElevated else Color.Transparent)
                        .clickable { tab = t }
                ) {
                    Text(
                        text = t.label,
                        color = if (active) TextMain else TextDim,
                        fontSize = 10.5.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            when (tab) {
                StudioInspectorTab.TRANSFORM -> {
                    if (clip == null) {
                        InspectorEmpty("Select a clip on the timeline to edit transform, speed, and keyframes.")
                    } else {
                        SectionLabel(clip.label.uppercase())
                        SliderRow("Scale", clip.scale.toFloat(), 10f, 300f, "%") { v ->
                            vm.updateSelected { c -> c.copy(scale = v.toDouble()) }
                        }
                        SliderRow("Opacity", clip.opacity.toFloat(), 0f, 100f, "%") { v ->
                            vm.updateSelected { c -> c.copy(opacity = v.toDouble()) }
                        }
                        SliderRow("Rotation", clip.rotation.toFloat(), -180f, 180f, "°") { v ->
                            vm.updateSelected { c -> c.copy(rotation = v.toDouble()) }
                        }
                        SliderRow("Position X", clip.x.toFloat(), -100f, 100f, "%") { v ->
                            vm.updateSelected { c -> c.copy(x = v.toDouble()) }
                        }
                        SliderRow("Position Y", clip.y.toFloat(), -100f, 100f, "%") { v ->
                            vm.updateSelected { c -> c.copy(y = v.toDouble()) }
                        }
                        SliderRow("Speed", clip.speed.toFloat(), 0.25f, 4.0f, "×", decimals = 2) { v ->
                            vm.updateSelected { c -> c.copy(speed = v.toDouble()) }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            Box(modifier = Modifier.weight(1f)) {
                                GhostChip("Flip H", { vm.updateSelected { c -> c.copy(flipH = !c.flipH) } }, active = clip.flipH, fillWidth = true)
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                GhostChip("Flip V", { vm.updateSelected { c -> c.copy(flipV = !c.flipV) } }, active = clip.flipV, fillWidth = true)
                            }
                        }

                        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                        SectionLabel("KEYFRAMES (${clip.keyframes.size})")
                        GhostChip("+ Keyframe at Playhead", {
                            val resolved = state.resolvedClips.find { it.clip.id == clip.id }
                            val local = resolved?.let { state.playheadSec - it.start } ?: 0.0
                            if (local >= 0.0) {
                                vm.snap()
                                vm.updateSelected { c ->
                                    val kf = Keyframe(time = local, scale = c.scale, opacity = c.opacity, rotation = c.rotation, x = c.x, y = c.y)
                                    c.copy(keyframes = (c.keyframes.filterNot { abs(it.time - local) < 0.01 } + kf).sortedBy { it.time })
                                }
                            }
                        }, fillWidth = true)
                        if (clip.keyframes.isNotEmpty()) {
                            clip.keyframes.forEachIndexed { idx, kf ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(PanelElevated)
                                        .clickable {
                                            val rc = state.resolvedClips.find { it.clip.id == clip.id }
                                            if (rc != null) vm.seek(rc.start + kf.time)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Text("◆", color = Gold, fontSize = 10.sp)
                                    Spacer(Modifier.width(6.dp))
                                    Text(formatTimecode(kf.time), color = TextMain, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                                    Text("×", color = TextDim, fontSize = 13.sp, modifier = Modifier.clickable { vm.removeKeyframeAt(idx) }.padding(horizontal = 4.dp))
                                }
                            }
                        }
                    }
                }

                StudioInspectorTab.LOOKS -> {
                    SectionLabel("GPU COLOR LOOKS")
                    EffectCard(
                        title = "None (Original)",
                        subtitle = "Unmodified frame colors",
                        selected = state.activeLookId == null,
                        onClick = { vm.setLook(null) }
                    )
                    looks.forEach { eff ->
                        val g = eff.grade
                        val summary = if (g != null) {
                            "B${g.brightness.toInt()} · C${g.contrast.toInt()} · S${g.saturation.toInt()} · T${g.temperature.toInt()}"
                        } else "Color grade"
                        EffectCard(
                            title = eff.name,
                            subtitle = summary,
                            selected = state.activeLookId == eff.id,
                            onClick = { vm.setLook(eff.id) }
                        )
                    }
                }

                StudioInspectorTab.TRANSITIONS -> {
                    SectionLabel("GPU 3D TRANSITIONS")
                    EffectCard(
                        title = "None (Hard Cut)",
                        subtitle = "Instant cut between clips",
                        selected = state.activeTransitionId == null,
                        onClick = { vm.setTransition(null) }
                    )
                    transitions.forEach { eff ->
                        EffectCard(
                            title = eff.name,
                            subtitle = "${eff.primitive?.name?.lowercase() ?: "3d"} · ${eff.durationSec}s · ${eff.easing}",
                            selected = state.activeTransitionId == eff.id,
                            onClick = { vm.setTransition(eff.id) }
                        )
                    }
                }

                StudioInspectorTab.TEXT -> {
                    if (clip == null || clip.track != TimelineTrack.TEXT) {
                        InspectorEmpty("Select a text clip (or tap + Title) to edit typography.")
                    } else {
                        SectionLabel("TITLE CONTENT")
                        BasicTextField(
                            value = clip.text,
                            onValueChange = { v -> vm.updateSelected { c -> c.copy(text = v, label = v.ifBlank { "Text" }) } },
                            cursorBrush = SolidColor(Accent),
                            textStyle = TextStyle(color = TextMain, fontSize = 13.sp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Control)
                                .border(0.75.dp, Line, RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        )
                        SliderRow("Font Size", clip.fontSize.toFloat(), 16f, 128f, "px") { v ->
                            vm.updateSelected { c -> c.copy(fontSize = v.toInt()) }
                        }
                        SectionLabel("COLOR")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("#ffffff", "#facc15", "#38bdf8", "#fb7185", "#4ade80").forEach { hex ->
                                val col = Color(android.graphics.Color.parseColor(hex))
                                val sel = clip.textColor.equals(hex, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(col)
                                        .border(if (sel) 2.dp else 1.dp, if (sel) Accent else Line, CircleShape)
                                        .clickable { vm.updateSelected { c -> c.copy(textColor = hex) } }
                                )
                            }
                        }
                    }
                }
            }

            if (state.effectErrors.isNotEmpty()) {
                Text("${state.effectErrors.size} effect file(s) failed validation", color = PlayheadRed, fontSize = 9.5.sp)
            }
        }
    }
}

@Composable
private fun EffectCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) AccentSoft else PanelElevated)
            .border(1.dp, if (selected) Accent else Line, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(if (selected) Accent else Control)
                .border(1.dp, if (selected) Accent else TextDim, CircleShape)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = if (selected) Color.White else TextMain, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = if (selected) Accent else TextDim, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun InspectorEmpty(text: String) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(PanelElevated.copy(alpha = 0.5f))
            .border(0.75.dp, Line, RoundedCornerShape(8.dp))
            .padding(16.dp)
    ) {
        Text(text, color = TextDim, fontSize = 11.sp, textAlign = TextAlign.Center, lineHeight = 15.sp)
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    unit: String,
    decimals: Int = 0,
    onValueChange: (Float) -> Unit
) {
    val clamped = value.coerceIn(min, max)
    Column {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(label, color = TextMuted, fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Text(
                text = "%.${decimals}f%s".format(clamped, unit),
                color = TextMain,
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Slider(
            value = clamped,
            onValueChange = onValueChange,
            valueRange = min..max,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Accent,
                inactiveTrackColor = Control
            ),
            modifier = Modifier.height(26.dp)
        )
    }
}

// ---------------------------------------------------------------------------
// FULL-WIDTH PRO MULTI-TRACK TIMELINE (fills 100% of tablet width!)
// ---------------------------------------------------------------------------

@Composable
private fun StudioTimeline(
    state: EditorUiState,
    pxPerSec: Float,
    onZoomChange: (Float) -> Unit,
    onSeek: (Double) -> Unit,
    onSelect: (String?) -> Unit,
    onMove: (String, TimelineTrack, Double) -> Unit,
    onTrim: (String, Double, Double) -> Unit,
    onSnap: () -> Unit,
    onSplit: () -> Unit,
    onDuplicate: () -> Unit,
    onRippleDelete: () -> Unit,
    onDelete: () -> Unit,
    onAddText: () -> Unit,
    onAddMarker: () -> Unit,
    onToggleLock: (TimelineTrack) -> Unit,
    onToggleHidden: (TimelineTrack) -> Unit,
    onToggleMute: (TimelineTrack) -> Unit,
    onToggleSolo: (TimelineTrack) -> Unit,
    modifier: Modifier = Modifier
) {
    val hScroll = rememberScrollState()
    val headerVScroll = rememberScrollState()
    val lanesVScroll = rememberScrollState()
    val hasSelection = state.selectedClipId != null

    LaunchedEffect(lanesVScroll.value) {
        if (headerVScroll.value != lanesVScroll.value) headerVScroll.scrollTo(lanesVScroll.value)
    }
    LaunchedEffect(headerVScroll.value) {
        if (lanesVScroll.value != headerVScroll.value) lanesVScroll.scrollTo(headerVScroll.value)
    }

    Column(modifier = modifier.background(Bg)) {
        // Timeline Toolbar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .background(Panel)
                .border(0.5.dp, Line)
                .padding(horizontal = 12.dp)
        ) {
            GhostChip("Split", onSplit, enabled = hasSelection)
            GhostChip("Duplicate", onDuplicate, enabled = hasSelection)
            GhostChip("Ripple", onRippleDelete, enabled = hasSelection)
            GhostChip("Delete", onDelete, enabled = hasSelection, danger = hasSelection)
            Box(Modifier.width(1.dp).height(16.dp).background(Line))
            GhostChip("+ Title", onAddText)
            GhostChip("+ Marker", onAddMarker)

            Spacer(Modifier.weight(1f))

            Text("−", color = TextMuted, fontSize = 14.sp, modifier = Modifier.clickable { onZoomChange(pxPerSec - 16f) }.padding(horizontal = 4.dp))
            Slider(
                value = pxPerSec,
                onValueChange = onZoomChange,
                valueRange = 18f..200f,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Accent,
                    inactiveTrackColor = Control
                ),
                modifier = Modifier.width(110.dp)
            )
            Text("+", color = TextMuted, fontSize = 14.sp, modifier = Modifier.clickable { onZoomChange(pxPerSec + 16f) }.padding(horizontal = 4.dp))
        }

        // Scrollable Multi-Track Grid (ALWAYS fills 100% of available width!)
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val headerW = 104.dp
            val rulerH = 26.dp
            val laneH = 44.dp
            val viewportLaneW = (maxWidth - headerW).coerceAtLeast(240.dp)
            val totalDur = max(14.0, state.durationSec + 8.0)
            val contentW = maxOf(viewportLaneW, (totalDur * pxPerSec).dp)

            Row(modifier = Modifier.fillMaxSize()) {
                // Sticky Left Track Header Column
                Column(
                    modifier = Modifier
                        .width(headerW)
                        .fillMaxHeight()
                        .background(Panel)
                        .border(0.5.dp, Line)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(rulerH)
                            .background(PanelElevated)
                            .border(0.5.dp, Line)
                    ) {
                        Text("TRACKS", color = TextDim, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                    }
                    Column(modifier = Modifier.verticalScroll(headerVScroll)) {
                        TimelineTrack.entries.forEach { track ->
                            val ts = state.trackStates[track] ?: TrackState()
                            val tColor = trackColor(track)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(laneH)
                                    .border(0.5.dp, Line)
                            ) {
                                Box(Modifier.width(3.dp).fillMaxHeight().background(if (ts.hidden) tColor.copy(alpha = 0.25f) else tColor))
                                Column(
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                                ) {
                                    Text(
                                        text = shortTrackLabel(track),
                                        color = if (ts.hidden) TextDim else TextMain,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                        MiniToggle("L", ts.locked) { onToggleLock(track) }
                                        MiniToggle("H", ts.hidden) { onToggleHidden(track) }
                                        if (track.isAudio) {
                                            MiniToggle("M", ts.muted) { onToggleMute(track) }
                                            MiniToggle("S", ts.solo) { onToggleSolo(track) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Horizontally Scrollable Ruler + Full-Width Track Lanes + Playhead
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .horizontalScroll(hScroll)
                ) {
                    Column(modifier = Modifier.width(contentW).fillMaxHeight()) {
                        TimeRuler(
                            totalDurationSec = totalDur,
                            pxPerSec = pxPerSec,
                            markers = state.markers,
                            onSeek = onSeek,
                            modifier = Modifier.fillMaxWidth().height(rulerH)
                        )
                        Column(modifier = Modifier.weight(1f).verticalScroll(lanesVScroll)) {
                            TimelineTrack.entries.forEach { track ->
                                val ts = state.trackStates[track] ?: TrackState()
                                val clips = state.resolvedClips.filter { it.clip.track == track }
                                TrackLane(
                                    track = track,
                                    locked = ts.locked,
                                    clips = clips,
                                    selectedClipId = state.selectedClipId,
                                    pxPerSec = pxPerSec,
                                    laneHeightDp = laneH.value,
                                    onSeek = onSeek,
                                    onSelect = onSelect,
                                    onMove = onMove,
                                    onTrim = onTrim,
                                    onSnap = onSnap
                                )
                            }
                        }
                    }

                    // Playhead Needle + Cap
                    val playheadOffsetDp = (state.playheadSec * pxPerSec).dp
                    Canvas(
                        modifier = Modifier
                            .offset(x = playheadOffsetDp)
                            .width(2.dp)
                            .fillMaxHeight()
                    ) {
                        drawLine(PlayheadRed, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = 1.8.dp.toPx())
                        val cap = Path().apply {
                            moveTo(-5.5.dp.toPx(), 0f)
                            lineTo(5.5.dp.toPx(), 0f)
                            lineTo(0f, 8.dp.toPx())
                            close()
                        }
                        drawPath(cap, PlayheadRed)
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeRuler(
    totalDurationSec: Double,
    pxPerSec: Float,
    markers: List<TimelineMarker>,
    onSeek: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val latestOnSeek by rememberUpdatedState(onSeek)
    val step = niceRulerStep(84.0 / max(1f, pxPerSec))
    val minor = step / 4.0

    Box(
        modifier = modifier
            .background(PanelElevated)
            .border(0.5.dp, Line)
            .pointerInput(pxPerSec) {
                detectTapGestures { offset ->
                    latestOnSeek(max(0.0, ((offset.x / density.density) / pxPerSec).toDouble()))
                }
            }
            .pointerInput(pxPerSec) {
                detectDragGestures(
                    onDragStart = { offset ->
                        latestOnSeek(max(0.0, ((offset.x / density.density) / pxPerSec).toDouble()))
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        latestOnSeek(max(0.0, ((change.position.x / density.density) / pxPerSec).toDouble()))
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            var idx = 0
            var t = 0.0
            while (t <= totalDurationSec + minor * 0.1) {
                val x = (t * pxPerSec).dp.toPx()
                val major = idx % 4 == 0
                val h = if (major) 9.dp.toPx() else 4.dp.toPx()
                drawLine(TextDim.copy(alpha = if (major) 0.55f else 0.25f), Offset(x, size.height - h), Offset(x, size.height), 1f)
                t += minor
                idx++
            }
        }

        var t = 0.0
        while (t <= totalDurationSec + step * 0.01) {
            Text(
                text = formatTimecode(t).take(5),
                color = TextMuted,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.offset(x = (t * pxPerSec).dp + 3.dp, y = 3.dp)
            )
            t += step
        }

        markers.forEach { m ->
            Text(
                text = "▼",
                color = Gold,
                fontSize = 9.sp,
                modifier = Modifier
                    .offset(x = (m.time * pxPerSec).dp - 4.dp, y = 0.dp)
                    .clickable { latestOnSeek(m.time) }
            )
        }
    }
}

@Composable
private fun TrackLane(
    track: TimelineTrack,
    locked: Boolean,
    clips: List<ResolvedClip>,
    selectedClipId: String?,
    pxPerSec: Float,
    laneHeightDp: Float,
    onSeek: (Double) -> Unit,
    onSelect: (String?) -> Unit,
    onMove: (String, TimelineTrack, Double) -> Unit,
    onTrim: (String, Double, Double) -> Unit,
    onSnap: () -> Unit
) {
    val density = LocalDensity.current
    val latestOnSeek by rememberUpdatedState(onSeek)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(laneHeightDp.dp)
            .background(if (locked) Panel.copy(alpha = 0.5f) else if (track.ordinal % 2 == 0) Color(0xFF0D0F14) else Color(0xFF101319))
            .border(0.5.dp, Line.copy(alpha = 0.7f))
            .pointerInput(pxPerSec) {
                detectTapGestures { offset ->
                    latestOnSeek(max(0.0, ((offset.x / density.density) / pxPerSec).toDouble()))
                }
            }
    ) {
        clips.forEach { rc ->
            ClipBox(
                rc = rc,
                selected = rc.clip.id == selectedClipId,
                pxPerSec = pxPerSec,
                heightDp = laneHeightDp - 8f,
                onSelect = onSelect,
                onMove = onMove,
                onTrim = onTrim,
                onSnap = onSnap
            )
        }
    }
}

@Composable
private fun ClipBox(
    rc: ResolvedClip,
    selected: Boolean,
    pxPerSec: Float,
    heightDp: Float,
    onSelect: (String?) -> Unit,
    onMove: (String, TimelineTrack, Double) -> Unit,
    onTrim: (String, Double, Double) -> Unit,
    onSnap: () -> Unit
) {
    val color = trackColor(rc.clip.track)
    val widthDp = max(14f, (rc.duration * pxPerSec).toFloat())
    val showHandles = widthDp >= 32f
    val latestRc by rememberUpdatedState(rc)
    val latestOnMove by rememberUpdatedState(onMove)
    val latestOnTrim by rememberUpdatedState(onTrim)
    val latestOnSnap by rememberUpdatedState(onSnap)
    val latestOnSelect by rememberUpdatedState(onSelect)

    Box(
        modifier = Modifier
            .offset(x = (rc.start * pxPerSec).dp, y = 4.dp)
            .width(widthDp.dp)
            .height(heightDp.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = if (selected) 0.95f else 0.78f))
            .border(
                width = if (selected) 1.75.dp else 0.75.dp,
                color = if (selected) Color.White else Color.White.copy(alpha = 0.22f),
                shape = RoundedCornerShape(6.dp)
            )
            .clickable { latestOnSelect(rc.clip.id) }
            .pointerInput(rc.clip.id, pxPerSec) {
                var dragStart = 0.0
                detectDragGestures(
                    onDragStart = {
                        dragStart = latestRc.clip.startAt
                        latestOnSelect(latestRc.clip.id)
                        latestOnSnap()
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        dragStart = max(0.0, dragStart + (amount.x / density) / pxPerSec)
                        latestOnMove(latestRc.clip.id, latestRc.clip.track, dragStart)
                    }
                )
            }
    ) {
        // Clip label & duration
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (showHandles) 12.dp else 4.dp, vertical = 3.dp)
        ) {
            Text(
                text = rc.clip.text.takeIf { it.isNotBlank() } ?: rc.clip.label.ifEmpty { "Clip" },
                color = Color.White,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (widthDp >= 56f) {
                Text(
                    text = formatTimecode(rc.duration),
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 8.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // Keyframe diamonds along bottom edge
        if (rc.clip.keyframes.isNotEmpty()) {
            Canvas(Modifier.fillMaxSize()) {
                val dur = max(0.1, rc.duration)
                rc.clip.keyframes.forEach { kf ->
                    val x = ((kf.time / dur).coerceIn(0.05, 0.95) * size.width).toFloat()
                    drawCircle(Gold, radius = 2.8.dp.toPx(), center = Offset(x, size.height - 4.dp.toPx()))
                }
            }
        }

        // Wired Left Trim Handle (finally invokes trimClip()!)
        if (showHandles) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(12.dp)
                    .fillMaxHeight()
                    .background(Color.White.copy(alpha = if (selected) 0.32f else 0.14f))
                    .pointerInput(rc.clip.id, pxPerSec) {
                        var trimStart = 0.0
                        var trimEnd = 0.0
                        detectDragGestures(
                            onDragStart = {
                                latestOnSelect(latestRc.clip.id)
                                latestOnSnap()
                                trimStart = latestRc.start
                                trimEnd = latestRc.end
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                trimStart = (trimStart + (amount.x / density) / pxPerSec).coerceIn(0.0, max(0.0, trimEnd - 0.1))
                                latestOnTrim(latestRc.clip.id, trimStart, trimEnd)
                            }
                        )
                    }
            ) {
                Box(Modifier.width(1.5.dp).height(12.dp).background(Color.White.copy(alpha = 0.8f), RoundedCornerShape(99.dp)))
            }

            // Wired Right Trim Handle (finally invokes trimClip()!)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(12.dp)
                    .fillMaxHeight()
                    .background(Color.White.copy(alpha = if (selected) 0.32f else 0.14f))
                    .pointerInput(rc.clip.id, pxPerSec) {
                        var trimStart = 0.0
                        var trimEnd = 0.0
                        detectDragGestures(
                            onDragStart = {
                                latestOnSelect(latestRc.clip.id)
                                latestOnSnap()
                                trimStart = latestRc.start
                                trimEnd = latestRc.end
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                trimEnd = max(trimStart + 0.1, trimEnd + (amount.x / density) / pxPerSec)
                                latestOnTrim(latestRc.clip.id, trimStart, trimEnd)
                            }
                        )
                    }
            ) {
                Box(Modifier.width(1.5.dp).height(12.dp).background(Color.White.copy(alpha = 0.8f), RoundedCornerShape(99.dp)))
            }
        }
    }
}

// ---------------------------------------------------------------------------
// SHARED UI ATOMS
// ---------------------------------------------------------------------------

@Composable
private fun GhostChip(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    active: Boolean = false,
    danger: Boolean = false,
    fillWidth: Boolean = false
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .height(28.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (active) AccentSoft else Control)
            .border(0.75.dp, if (active) Accent else Line, RoundedCornerShape(7.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp)
    ) {
        Text(
            text = label,
            color = when {
                !enabled -> TextDim.copy(alpha = 0.45f)
                danger -> PlayheadRed
                active -> Accent
                else -> TextMain
            },
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun MiniToggle(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 18.dp, height = 16.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(if (active) Accent else Control)
            .border(0.5.dp, if (active) Accent else Line, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
    ) {
        Text(label, color = if (active) Color.White else TextMuted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp)
}

@Composable
private fun ExportSheet(
    settings: ExportSettings,
    useGpu: Boolean,
    exporting: Boolean,
    progress: Int,
    status: String,
    onChange: (ExportSettings) -> Unit,
    onToggleGpu: (Boolean) -> Unit,
    onExport: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.65f))
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .width(400.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Panel)
                .border(1.dp, Line, RoundedCornerShape(14.dp))
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Export MP4", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                GhostChip("Close", onDismiss)
            }

            SectionLabel("RENDERER")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GhostChip("GPU (GLES 2.0)", { onToggleGpu(true) }, enabled = !exporting, active = useGpu)
                GhostChip("CPU Fallback", { onToggleGpu(false) }, enabled = !exporting, active = !useGpu)
            }

            SectionLabel("RESOLUTION")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("854x480", "1280x720", "1920x1080").forEach { res ->
                    GhostChip(res, { onChange(settings.copy(resolution = res)) }, enabled = !exporting, active = settings.resolution == res)
                }
            }

            SectionLabel("ASPECT & FPS")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("landscape", "portrait", "square").forEach { a ->
                    GhostChip(a.replaceFirstChar { it.uppercase() }, { onChange(settings.copy(aspect = a)) }, enabled = !exporting, active = settings.aspect == a)
                }
                Spacer(Modifier.weight(1f))
                listOf(24, 30, 60).forEach { f ->
                    GhostChip("${f}p", { onChange(settings.copy(fps = f)) }, enabled = !exporting, active = settings.fps == f)
                }
            }

            if (exporting) {
                LinearProgressIndicator(
                    progress = { (progress / 100f).coerceIn(0f, 1f) },
                    color = Accent,
                    trackColor = Control,
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp))
                )
                Text("$status  $progress%", color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            } else if (status.isNotEmpty()) {
                Text(status, color = if (status.contains("Saved") || status.contains("complete")) Green else TextMuted, fontSize = 11.sp)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (exporting) PlayheadRed else Accent)
                        .clickable { if (exporting) onCancel() else onExport() }
                ) {
                    Text(
                        text = if (exporting) "Cancel Export" else "Render MP4",
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
