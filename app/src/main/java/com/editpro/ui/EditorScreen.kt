package com.editpro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.editpro.effects.EffectKind
import com.editpro.gpu.GpuPreviewView
import com.editpro.model.ExportSettings
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.model.formatTimecode
import com.editpro.viewmodel.EditorUiState
import com.editpro.viewmodel.EditorViewModel

private val Bg = Color(0xFF0D0E10)
private val Panel = Color(0xFF16181B)
private val Panel2 = Color(0xFF1E2126)
private val Line = Color(0xFF2A2D31)
private val TextMain = Color(0xFFEDEDED)
private val TextDim = Color(0xFF8A8F96)
private val Accent = Color(0xFF3B82F6)

@Composable
fun EditorScreen(
    vm: EditorViewModel,
    state: EditorUiState,
    onBack: () -> Unit,
    onImport: () -> Unit
) {
    var showExport by remember { mutableStateOf(false) }
    var showMedia by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().background(Bg)) {
        TopBar(
            state = state,
            onBack = onBack,
            onImport = onImport,
            onAddText = vm::addText,
            onSplit = vm::splitAtPlayhead,
            onDelete = vm::deleteSelected,
            onRipple = vm::rippleDeleteSelected,
            onDuplicate = vm::duplicateSelected,
            onUndo = vm::undo,
            onRedo = vm::redo,
            onPlay = vm::togglePlay,
            onMedia = { showMedia = !showMedia },
            onExport = { showExport = true }
        )

        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                Preview(state = state, modifier = Modifier.weight(1f).fillMaxWidth())
                Timeline(
                    state = state,
                    onSeek = vm::seek,
                    onSelect = vm::select,
                    onMove = vm::moveClip,
                    onTrim = vm::trimClip,
                    onSnap = vm::snap,
                    modifier = Modifier.height(190.dp).fillMaxWidth()
                )
            }
            if (showMedia || state.selectedClip != null || state.effects.isNotEmpty()) {
                Inspector(vm = vm, state = state, showMedia = showMedia, onAdd = vm::addToTimeline)
            }
        }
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
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Text(
                message,
                color = TextMain,
                fontSize = 12.sp,
                modifier = Modifier
                    .padding(bottom = 24.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Panel2)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun TopBar(
    state: EditorUiState,
    onBack: () -> Unit,
    onImport: () -> Unit,
    onAddText: () -> Unit,
    onSplit: () -> Unit,
    onDelete: () -> Unit,
    onRipple: () -> Unit,
    onDuplicate: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onPlay: () -> Unit,
    onMedia: () -> Unit,
    onExport: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .background(Panel)
            .border(0.5.dp, Line)
            .padding(horizontal = 10.dp)
    ) {
        BarButton("Projects", onBack)
        Text(state.projectName, color = TextMain, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp))
        Spacer(Modifier.weight(1f))
        BarButton(if (state.isPlaying) "Pause" else "Play", onPlay)
        BarButton("Import", onImport)
        BarButton("Media", onMedia)
        BarButton("Text", onAddText)
        BarButton("Split", onSplit)
        BarButton("Ripple", onRipple)
        BarButton("Duplicate", onDuplicate)
        BarButton("Delete", onDelete)
        BarButton("Undo", onUndo, enabled = state.canUndo)
        BarButton("Redo", onRedo, enabled = state.canRedo)
        BarButton("Export", onExport, primary = true)
    }
}

@Composable
private fun BarButton(label: String, onClick: () -> Unit, enabled: Boolean = true, primary: Boolean = false) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(28.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (primary) Accent else Panel2)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp)
    ) {
        Text(
            label,
            color = when {
                !enabled -> TextDim.copy(alpha = 0.4f)
                primary -> Color.White
                else -> TextMain
            },
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun Preview(state: EditorUiState, modifier: Modifier = Modifier) {
    val active = state.playheadResolved
    val hasVisual = active.any { it.clip.track.isVisual && it.clip.assetId != null }
    val texts = active.filter { it.clip.track == TimelineTrack.TEXT }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.background(Color.Black)
    ) {
        if (!hasVisual) {
            Text("No clip at playhead", color = TextDim, fontSize = 11.sp)
        } else {
            GpuPreviewView(
                state = state,
                activeLook = state.activeLook,
                activeTransition = state.activeTransition,
                modifier = Modifier.fillMaxSize().padding(6.dp)
            )
            texts.forEach { rc ->
                val textAnim = TimelineEngine.animatedProps(rc.clip, state.playheadSec - rc.start)
                Text(
                    rc.clip.text,
                    color = runCatching { Color(android.graphics.Color.parseColor(rc.clip.textColor)) }
                        .getOrDefault(Color.White),
                    fontSize = (rc.clip.fontSize * 0.42f).sp,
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
        Text(
            "${formatTimecode(state.playheadSec)} / ${formatTimecode(state.durationSec)} · GLES",
            color = TextDim,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
        )
    }
}

@Composable
private fun Timeline(
    state: EditorUiState,
    onSeek: (Double) -> Unit,
    onSelect: (String?) -> Unit,
    onMove: (String, TimelineTrack, Double) -> Unit,
    onTrim: (String, Double, Double) -> Unit,
    onSnap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scroll = rememberScrollState()
    BoxWithConstraints(modifier = modifier.background(Panel).border(0.5.dp, Line)) {
        val pxPerSec = 42f
        val contentWidth = ((state.durationSec + 4.0) * pxPerSec).dp

        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .background(Panel2)
                    .clickable { }
            ) {
                Text(
                    "TIMELINE",
                    color = TextDim,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 8.dp, top = 6.dp)
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(scroll)
                    .width(contentWidth)
            ) {
                Column(modifier = Modifier.fillMaxHeight().width(contentWidth)) {
                    TimelineTrack.entries.filter { it.isVisual || it.isAudio }.forEach { track ->
                        Lane(
                            track = track,
                            state = state,
                            pxPerSec = pxPerSec,
                            onSelect = onSelect,
                            onMove = onMove,
                            onTrim = onTrim,
                            onSnap = onSnap
                        )
                    }
                }
                // Playhead
                Box(
                    modifier = Modifier
                        .offset(x = (state.playheadSec * pxPerSec).dp)
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(Accent)
                )
            }
        }
    }
}

@Composable
private fun Lane(
    track: TimelineTrack,
    state: EditorUiState,
    pxPerSec: Float,
    onSelect: (String?) -> Unit,
    onMove: (String, TimelineTrack, Double) -> Unit,
    onTrim: (String, Double, Double) -> Unit,
    onSnap: () -> Unit
) {
    val clips = state.resolvedClips.filter { it.clip.track == track }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .border(0.5.dp, Line)
    ) {
        Text(
            track.label.take(6),
            color = TextDim.copy(alpha = 0.5f),
            fontSize = 8.sp,
            modifier = Modifier.padding(start = 4.dp, top = 2.dp)
        )
        clips.forEach { rc ->
            ClipBox(
                rc = rc,
                selected = rc.clip.id == state.selectedClipId,
                pxPerSec = pxPerSec,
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
    onSelect: (String?) -> Unit,
    onMove: (String, TimelineTrack, Double) -> Unit,
    onTrim: (String, Double, Double) -> Unit,
    onSnap: () -> Unit
) {
    var dragStart by remember(rc.clip.id) { mutableStateOf(rc.clip.startAt) }
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .offset(x = (rc.start * pxPerSec).dp, y = 12.dp)
            .width(maxOf(18f, (rc.duration * pxPerSec).toFloat()).dp)
            .height(30.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(if (selected) Accent.copy(alpha = 0.85f) else Panel2)
            .border(if (selected) 1.dp else 0.5.dp, if (selected) Accent else Line, RoundedCornerShape(5.dp))
            .clickable { onSelect(rc.clip.id) }
            .pointerInput(rc.clip.id, rc.clip.startAt) {
                detectDragGestures(
                    onDragStart = { dragStart = rc.clip.startAt; onSelect(rc.clip.id); onSnap() },
                    onDrag = { change, amount ->
                        change.consume()
                        val deltaSec = (amount.x / density) / pxPerSec
                        dragStart += deltaSec
                        onMove(rc.clip.id, rc.clip.track, dragStart)
                    }
                )
            }
            .padding(horizontal = 5.dp)
    ) {
        Text(
            rc.clip.label.ifEmpty { "Clip" },
            color = Color.White,
            fontSize = 9.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun Inspector(vm: EditorViewModel, state: EditorUiState, showMedia: Boolean, onAdd: (com.editpro.model.MediaAsset) -> Unit) {
    val looks = state.effects.filter { it.kind == EffectKind.LOOK }
    val transitions = state.effects.filter { it.kind == EffectKind.TRANSITION }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .width(260.dp)
            .fillMaxHeight()
            .background(Panel)
            .border(0.5.dp, Line)
            .verticalScroll(rememberScrollState())
            .padding(10.dp)
    ) {
        if (showMedia) {
            SectionLabel("MEDIA")
            state.assets.forEach { asset ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Panel2)
                        .clickable { onAdd(asset) }
                        .padding(horizontal = 8.dp, vertical = 7.dp)
                ) {
                    Text(asset.name, color = TextMain, fontSize = 10.sp, maxLines = 1, modifier = Modifier.weight(1f))
                    Text("Add", color = Accent, fontSize = 10.sp)
                }
            }
            if (state.assets.isEmpty()) Text("No media imported", color = TextDim, fontSize = 10.sp)
        }

        if (looks.isNotEmpty()) {
            SectionLabel("LOOKS (GPU)")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                BarButton("None", onClick = { vm.setLook(null) }, primary = state.activeLookId == null)
                looks.forEach { eff ->
                    BarButton(eff.name, onClick = { vm.setLook(eff.id) }, primary = state.activeLookId == eff.id)
                }
            }
        }

        if (transitions.isNotEmpty()) {
            SectionLabel("3D TRANSITIONS (GPU)")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                BarButton("None", onClick = { vm.setTransition(null) }, primary = state.activeTransitionId == null)
                transitions.forEach { eff ->
                    BarButton(eff.name, onClick = { vm.setTransition(eff.id) }, primary = state.activeTransitionId == eff.id)
                }
            }
        }

        if (state.effectErrors.isNotEmpty()) {
            Text("${state.effectErrors.size} effect file(s) failed validation", color = TextDim, fontSize = 9.sp)
        }

        val clip = state.selectedClip
        if (clip != null) {
            SectionLabel("CLIP")
            NumberRow("Speed", clip.speed) { vm.updateSelected { c -> c.copy(speed = it.coerceIn(0.25, 4.0)) } }
            NumberRow("Opacity", clip.opacity) { vm.updateSelected { c -> c.copy(opacity = it.coerceIn(0.0, 100.0)) } }
            NumberRow("Scale", clip.scale) { vm.updateSelected { c -> c.copy(scale = it) } }
            NumberRow("Rotation", clip.rotation) { vm.updateSelected { c -> c.copy(rotation = it) } }

            if (clip.track == TimelineTrack.TEXT) {
                SectionLabel("TEXT")
                BasicTextField(
                    value = clip.text,
                    onValueChange = { v -> vm.updateSelected { c -> c.copy(text = v) } },
                    singleLine = true,
                    textStyle = TextStyle(color = TextMain, fontSize = 12.sp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Panel2)
                        .padding(8.dp)
                )
                NumberRow("Size", clip.fontSize.toDouble()) { vm.updateSelected { c -> c.copy(fontSize = it.toInt()) } }
            }

            SectionLabel("KEYFRAME")
            BarButton("Add keyframe at playhead", onClick = {
                val resolved = state.resolvedClips.find { it.clip.id == clip.id }
                val local = resolved?.let { state.playheadSec - it.start } ?: 0.0
                if (local >= 0.0) {
                    vm.snap()
                    vm.updateSelected { c ->
                        val kf = com.editpro.model.Keyframe(
                            time = local,
                            scale = c.scale,
                            opacity = c.opacity,
                            rotation = c.rotation,
                            x = c.x,
                            y = c.y
                        )
                        c.copy(keyframes = (c.keyframes.filterNot { kotlin.math.abs(it.time - local) < 0.01 } + kf).sortedBy { it.time })
                    }
                }
            })
            Text("${clip.keyframes.size} keyframes", color = TextDim, fontSize = 10.sp)
        }
    }
}

@Composable
private fun NumberRow(label: String, value: Double, onChange: (Double) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = TextDim, fontSize = 10.sp, modifier = Modifier.width(70.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .height(24.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Panel2)
                .padding(horizontal = 6.dp)
        ) {
            Text(String.format("%.2f", value), color = TextMain, fontSize = 10.sp)
        }
        Box(Modifier.width(6.dp))
        BarButton("-", onClick = { onChange(value - 0.1) })
        Box(Modifier.width(3.dp))
        BarButton("+", onClick = { onChange(value + 0.1) })
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = TextDim, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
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
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .width(360.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Panel)
                .border(0.5.dp, Line, RoundedCornerShape(12.dp))
                .padding(16.dp)
        ) {
            Text("Export", color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BarButton("GPU (GLES)", onClick = { onToggleGpu(true) }, enabled = !exporting, primary = useGpu)
                BarButton("CPU Fallback", onClick = { onToggleGpu(false) }, enabled = !exporting, primary = !useGpu)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("854x480", "1280x720", "1920x1080").forEach { res ->
                    BarButton(res, onClick = { onChange(settings.copy(resolution = res)) }, primary = settings.resolution == res)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("landscape", "portrait", "square").forEach { a ->
                    BarButton(a, onClick = { onChange(settings.copy(aspect = a)) }, primary = settings.aspect == a)
                }
            }
            if (exporting) {
                Text("$status  $progress%", color = TextDim, fontSize = 11.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (exporting) {
                    BarButton("Cancel", onClick = onCancel)
                } else {
                    BarButton("Export", onClick = onExport, primary = true)
                }
                BarButton("Close", onClick = onDismiss)
            }
            if (!exporting && status.isNotEmpty()) {
                Text(status, color = TextDim, fontSize = 10.sp)
            }
        }
    }
}
