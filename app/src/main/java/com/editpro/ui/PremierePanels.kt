package com.editpro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.editpro.effects.EffectDefinition
import com.editpro.effects.EffectKind
import com.editpro.model.AssetKind
import com.editpro.model.ClipFilters
import com.editpro.model.ExportSettings
import com.editpro.model.MediaAsset
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.viewmodel.EditorUiState
import com.editpro.viewmodel.EditorViewModel
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------------------
// Docked Panel Container with Premiere Active Blue Focus Border
// ---------------------------------------------------------------------------

@Composable
fun PrPanelFrame(
    focused: Boolean,
    onFocus: () -> Unit,
    tabs: List<String>,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    trailing: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val borderColor = if (focused) PrTheme.BlueFocusBorder else PrTheme.BorderSubtle
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(PrTheme.BgPanel)
            .border(if (focused) 1.25.dp else 0.75.dp, borderColor, RoundedCornerShape(3.dp))
            .clickable(onClick = onFocus)
    ) {
        // Panel tab bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(27.dp)
                .background(PrTheme.BgPanelHeader)
                .padding(horizontal = 6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                tabs.forEachIndexed { idx, title ->
                    val active = idx == selectedTab
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                            .background(if (active) PrTheme.BgPanel else Color.Transparent)
                            .clickable {
                                onFocus()
                                onSelectTab(idx)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = title,
                                style = if (active) PrTheme.PanelTabActive else PrTheme.PanelTabInactive,
                                maxLines = 1
                            )
                            if (active && focused) {
                                Spacer(Modifier.height(1.dp))
                                Box(Modifier.width(20.dp).height(1.5.dp).background(PrTheme.BlueBright))
                            }
                        }
                    }
                }
            }
            if (trailing != null) {
                trailing()
            } else {
                Spacer(Modifier.width(4.dp))
                PrGlyph(PrIcon.MENU, tint = PrTheme.TextMuted, size = 11.dp)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(PrTheme.Divider))
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            content()
        }
    }
}

// ---------------------------------------------------------------------------
// Premiere Pro Vertical Tool Rail (Expanded) & Horizontal Strip (Compact)
// ---------------------------------------------------------------------------

@Composable
fun PrToolRail(
    activeTool: PremiereTool,
    onSelectTool: (PremiereTool) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .width(34.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(3.dp))
            .background(PrTheme.BgPanel)
            .border(0.75.dp, PrTheme.BorderSubtle, RoundedCornerShape(3.dp))
            .padding(vertical = 4.dp, horizontal = 3.dp)
            .verticalScroll(rememberScrollState())
    ) {
        PremiereTool.entries.forEach { tool ->
            val selected = tool == activeTool
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (selected) PrTheme.Blue else Color.Transparent)
                    .clickable { onSelectTool(tool) }
            ) {
                ToolIcon(
                    tool = tool,
                    tint = if (selected) Color.White else PrTheme.TextSecondary,
                    size = 14.dp
                )
            }
        }
    }
}

@Composable
fun PrToolStrip(
    activeTool: PremiereTool,
    onSelectTool: (PremiereTool) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .background(PrTheme.BgPanelHeader)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp)
    ) {
        PremiereTool.entries.forEach { tool ->
            val selected = tool == activeTool
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .height(26.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (selected) PrTheme.Blue else PrTheme.BgControl)
                    .clickable { onSelectTool(tool) }
                    .padding(horizontal = 7.dp)
            ) {
                ToolIcon(tool = tool, tint = if (selected) Color.White else PrTheme.TextSecondary, size = 13.dp)
                Text(tool.hotkey, color = if (selected) Color.White else PrTheme.TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Project / Media Browser Bin
// ---------------------------------------------------------------------------

@Composable
fun PrProjectBinPanel(
    state: EditorUiState,
    onImport: () -> Unit,
    onAddToTimeline: (MediaAsset) -> Unit,
    onAddText: () -> Unit,
    onAddMatte: (String, String) -> Unit,
    onTextFocusChanged: (Boolean) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var gridView by remember { mutableStateOf(true) }
    val filtered = remember(state.assets, query) {
        if (query.isBlank()) state.assets
        else state.assets.filter { it.name.contains(query, ignoreCase = true) }
    }

    Column(modifier = Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Search + quick action row
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .height(24.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(PrTheme.BgInput)
                    .border(0.75.dp, PrTheme.Border, RoundedCornerShape(3.dp))
                    .padding(horizontal = 6.dp)
            ) {
                PrGlyph(PrIcon.SEARCH, tint = PrTheme.TextMuted, size = 10.dp)
                Spacer(Modifier.width(5.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search media…", color = PrTheme.TextDim, fontSize = 10.sp)
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = PrTheme.TextPrimary, fontSize = 10.sp),
                        cursorBrush = SolidColor(PrTheme.BlueBright),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { onTextFocusChanged(it.isFocused) }
                    )
                }
            }
            PrCompactButton("Import", accent = true, onClick = onImport)
        }

        // Item count + quick create items
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                "${filtered.size} item${if (filtered.size == 1) "" else "s"}",
                color = PrTheme.TextMuted,
                fontSize = 9.5.sp,
                modifier = Modifier.weight(1f)
            )
            PrCompactButton("+ Title", onClick = onAddText)
            PrCompactButton("+ Matte", onClick = { onAddMatte("#1B2838", "Slate Matte") })
            Text(
                if (gridView) "List" else "Grid",
                color = PrTheme.TextSecondary,
                fontSize = 9.5.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .clickable { gridView = !gridView }
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }

        if (filtered.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .background(PrTheme.BgPanelDeep)
                    .border(0.75.dp, PrTheme.BorderSubtle, RoundedCornerShape(4.dp))
                    .clickable(onClick = onImport)
                    .padding(12.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PrGlyph(PrIcon.FOLDER, tint = PrTheme.TextMuted, size = 20.dp)
                    Text("Import media to start", color = PrTheme.TextSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                    Text("Tap to browse video, audio, or images (Ctrl+I)", color = PrTheme.TextDim, fontSize = 9.sp)
                }
            }
        } else if (gridView) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 88.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filtered, key = { it.id }) { asset ->
                    val swatch = assetBadgeColor(asset)
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(PrTheme.BgPanelElevated)
                            .border(0.75.dp, PrTheme.Border, RoundedCornerShape(3.dp))
                            .clickable { onAddToTimeline(asset) }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .background(
                                    if (asset.kind == AssetKind.COLOR && asset.colorHex != null) {
                                        runCatching { Color(android.graphics.Color.parseColor(asset.colorHex)) }
                                            .getOrDefault(swatch)
                                    } else swatch.copy(alpha = 0.25f)
                                )
                        ) {
                            Text(
                                asset.kind.name.take(3),
                                color = swatch,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color(0xAA000000))
                                    .padding(horizontal = 3.dp, vertical = 1.dp)
                            )
                            Text(
                                formatSmpte(asset.durationSec, state.exportSettings.fps).takeLast(8),
                                color = Color.White,
                                fontSize = 8.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(2.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color(0xAA000000))
                                    .padding(horizontal = 3.dp)
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp)
                        ) {
                            Box(Modifier.size(6.dp).clip(RoundedCornerShape(1.dp)).background(swatch))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                asset.name,
                                color = PrTheme.TextPrimary,
                                fontSize = 9.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(filtered, key = { it.id }) { asset ->
                    val swatch = assetBadgeColor(asset)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(2.dp))
                            .background(PrTheme.BgPanelElevated)
                            .clickable { onAddToTimeline(asset) }
                            .padding(horizontal = 6.dp, vertical = 5.dp)
                    ) {
                        Box(Modifier.size(7.dp).clip(RoundedCornerShape(1.dp)).background(swatch))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            asset.name,
                            color = PrTheme.TextPrimary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            formatSmpte(asset.durationSec, state.exportSettings.fps),
                            color = PrTheme.TextMuted,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

private fun assetBadgeColor(asset: MediaAsset): Color = when (asset.kind) {
    AssetKind.VIDEO -> PrTheme.ClipVideo1Header
    AssetKind.AUDIO -> PrTheme.ClipAudio1Wave
    AssetKind.IMAGE -> PrTheme.ClipOverlayHeader
    AssetKind.COLOR -> PrTheme.ClipSolid
}

// ---------------------------------------------------------------------------
// Effect Controls Panel (Premiere Motion + Stopwatch + Mini Keyframe Lane)
// ---------------------------------------------------------------------------

@Composable
fun PrEffectControlsPanel(
    state: EditorUiState,
    vm: EditorViewModel,
    onTextFocusChanged: (Boolean) -> Unit
) {
    val clip = state.selectedClip
    if (clip == null) {
        Box(Modifier.fillMaxSize().padding(14.dp), contentAlignment = Alignment.Center) {
            Text(
                "Select a clip on the timeline to inspect Motion, Opacity, Keyframes, and Text.",
                color = PrTheme.TextMuted,
                fontSize = 10.5.sp
            )
        }
        return
    }

    val dur = max(0.1, TimelineEngine.clipDuration(clip, state.assetsById))
    val localT = (state.playheadSec - clip.startAt).coerceIn(0.0, dur)
    val hasKf = clip.keyframes.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Clip header + keyframe bar
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("fx", color = PrTheme.FxBadgeActive, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(5.dp))
            Text(
                clip.label,
                color = PrTheme.TextPrimary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            // Premiere keyframe nav: ◀ ◆ ▶
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                PrIconTap(PrIcon.STEP_BACK, tint = if (hasKf) PrTheme.TextSecondary else PrTheme.TextDim, size = 10.dp) {
                    vm.jumpKeyframe(-1)
                }
                PrIconTap(
                    if (hasKf) PrIcon.KEYFRAME else PrIcon.KEYFRAME_EMPTY,
                    tint = if (hasKf) PrTheme.BlueTimecode else PrTheme.TextMuted,
                    size = 11.dp
                ) { vm.toggleKeyframeAtPlayhead() }
                PrIconTap(PrIcon.STEP_FWD, tint = if (hasKf) PrTheme.TextSecondary else PrTheme.TextDim, size = 10.dp) {
                    vm.jumpKeyframe(1)
                }
            }
            Spacer(Modifier.width(4.dp))
            PrIconTap(PrIcon.RESET, tint = PrTheme.TextMuted, size = 11.dp) { vm.resetClipTransform() }
        }

        // Mini keyframe timeline lane
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(PrTheme.BgPanelDeep)
                .border(0.75.dp, PrTheme.BorderSubtle, RoundedCornerShape(3.dp))
                .pointerInput(clip.id, dur) {
                    detectDragGestures(
                        onDragStart = { pos ->
                            val frac = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            vm.seek(clip.startAt + frac * dur)
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            vm.seek(clip.startAt + frac * dur)
                        }
                    )
                }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                // Playhead marker
                val phX = ((localT / dur) * w).toFloat().coerceIn(0f, w)
                drawLine(PrTheme.BlueBright, Offset(phX, 0f), Offset(phX, h), strokeWidth = 2f)
                // Keyframe diamonds
                clip.keyframes.forEach { kf ->
                    val x = ((kf.time / dur) * w).toFloat().coerceIn(4f, w - 4f)
                    val cy = h / 2f
                    val r = 4.5f
                    val p = Path().apply {
                        moveTo(x, cy - r)
                        lineTo(x + r, cy)
                        lineTo(x, cy + r)
                        lineTo(x - r, cy)
                        close()
                    }
                    drawPath(p, PrTheme.BlueTimecode)
                }
            }
            Text(
                "${clip.keyframes.size} kf",
                color = PrTheme.TextDim,
                fontSize = 8.5.sp,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 5.dp)
            )
        }

        // Motion section
        PrAccordionSection(title = "Motion", defaultOpen = true, onReset = { vm.resetClipTransform() }) {
            PrStopwatchRow("Scale", "${clip.scale.roundToInt()}%", hasKf, { vm.toggleKeyframeAtPlayhead() }) {
                PrSlimSlider(clip.scale.toFloat(), 10f..300f) { v -> vm.updateSelected { it.copy(scale = v.toDouble()) } }
            }
            PrStopwatchRow("Position X", "${clip.x.roundToInt()}", hasKf, { vm.toggleKeyframeAtPlayhead() }) {
                PrSlimSlider(clip.x.toFloat(), -100f..100f) { v -> vm.updateSelected { it.copy(x = v.toDouble()) } }
            }
            PrStopwatchRow("Position Y", "${clip.y.roundToInt()}", hasKf, { vm.toggleKeyframeAtPlayhead() }) {
                PrSlimSlider(clip.y.toFloat(), -100f..100f) { v -> vm.updateSelected { it.copy(y = v.toDouble()) } }
            }
            PrStopwatchRow("Rotation", "${clip.rotation.roundToInt()}°", hasKf, { vm.toggleKeyframeAtPlayhead() }) {
                PrSlimSlider(clip.rotation.toFloat(), -180f..180f) { v -> vm.updateSelected { it.copy(rotation = v.toDouble()) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(top = 2.dp)) {
                PrToggleChip("Flip H", clip.flipH) { vm.updateSelected { it.copy(flipH = !it.flipH) } }
                PrToggleChip("Flip V", clip.flipV) { vm.updateSelected { it.copy(flipV = !it.flipV) } }
            }
        }

        // Opacity & Time
        PrAccordionSection(title = "Opacity & Speed", defaultOpen = true) {
            PrStopwatchRow("Opacity", "${clip.opacity.roundToInt()}%", hasKf, { vm.toggleKeyframeAtPlayhead() }) {
                PrSlimSlider(clip.opacity.toFloat(), 0f..100f) { v -> vm.updateSelected { it.copy(opacity = v.toDouble()) } }
            }
            PrParamRow("Speed", "%.2fx".format(clip.speed)) {
                PrSlimSlider(clip.speed.toFloat(), 0.25f..4f) { v -> vm.updateSelected { it.copy(speed = v.toDouble()) } }
            }
        }

        // Text properties (only when Text clip selected)
        if (clip.track == TimelineTrack.TEXT) {
            PrAccordionSection(title = "Essential Graphics · Text", defaultOpen = true) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(3.dp))
                        .background(PrTheme.BgInput)
                        .border(0.75.dp, PrTheme.Border, RoundedCornerShape(3.dp))
                        .padding(6.dp)
                ) {
                    BasicTextField(
                        value = clip.text,
                        onValueChange = { txt -> vm.updateSelected { it.copy(text = txt, label = txt.ifBlank { "Title" }) } },
                        textStyle = TextStyle(color = PrTheme.TextPrimary, fontSize = 11.sp),
                        cursorBrush = SolidColor(PrTheme.BlueBright),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { onTextFocusChanged(it.isFocused) }
                    )
                }
                PrParamRow("Size", "${clip.fontSize}px") {
                    PrSlimSlider(clip.fontSize.toFloat(), 14f..120f) { v -> vm.updateSelected { it.copy(fontSize = v.roundToInt()) } }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Effects Panel (Lists Real EffectLibrary JSON Looks & 3D Transitions)
// ---------------------------------------------------------------------------

@Composable
fun PrEffectsPanel(
    state: EditorUiState,
    vm: EditorViewModel,
    onAddMatte: (String, String) -> Unit,
    onTextFocusChanged: (Boolean) -> Unit
) {
    var search by remember { mutableStateOf("") }
    val looks = state.effects.filter { it.kind == EffectKind.LOOK && (search.isBlank() || it.name.contains(search, true)) }
    val transitions = state.effects.filter { it.kind == EffectKind.TRANSITION && (search.isBlank() || it.name.contains(search, true)) }

    Column(modifier = Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        // Search
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(PrTheme.BgInput)
                .border(0.75.dp, PrTheme.Border, RoundedCornerShape(3.dp))
                .padding(horizontal = 6.dp)
        ) {
            PrGlyph(PrIcon.SEARCH, tint = PrTheme.TextMuted, size = 10.dp)
            Spacer(Modifier.width(5.dp))
            Box(Modifier.weight(1f)) {
                if (search.isEmpty()) Text("Filter effects & transitions…", color = PrTheme.TextDim, fontSize = 10.sp)
                BasicTextField(
                    value = search,
                    onValueChange = { search = it },
                    singleLine = true,
                    textStyle = TextStyle(color = PrTheme.TextPrimary, fontSize = 10.sp),
                    cursorBrush = SolidColor(PrTheme.BlueBright),
                    modifier = Modifier.fillMaxWidth().onFocusChanged { onTextFocusChanged(it.isFocused) }
                )
            }
        }

        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PrAccordionSection(title = "Video Looks (GLES Shader)", defaultOpen = true) {
                PrEffectListItem(
                    name = "None (Bypass)",
                    meta = "Original",
                    active = state.activeLookId == null,
                    onClick = { vm.setLook(null) }
                )
                looks.forEach { fx ->
                    PrEffectListItem(
                        name = fx.name,
                        meta = "JSON Look",
                        active = state.activeLookId == fx.id,
                        onClick = { vm.setLook(fx.id) }
                    )
                }
            }

            PrAccordionSection(title = "3D Video Transitions (GLES)", defaultOpen = true) {
                PrEffectListItem(
                    name = "None (Hard Cut)",
                    meta = "Cut",
                    active = state.activeTransitionId == null,
                    onClick = { vm.setTransition(null) }
                )
                transitions.forEach { fx ->
                    PrEffectListItem(
                        name = fx.name,
                        meta = "${fx.primitive?.name ?: "3D"} · ${fx.durationSec}s",
                        active = state.activeTransitionId == fx.id,
                        onClick = { vm.setTransition(fx.id) }
                    )
                }
            }

            PrAccordionSection(title = "Generators · Color Mattes", defaultOpen = false) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    PrCompactButton("Black", onClick = { onAddMatte("#09090B", "Black Video") })
                    PrCompactButton("Slate", onClick = { onAddMatte("#1E293B", "Slate Matte") })
                    PrCompactButton("Blue", onClick = { onAddMatte("#0D47A1", "Blue Matte") })
                }
            }

            if (state.effectErrors.isNotEmpty()) {
                Text(
                    "${state.effectErrors.size} JSON effect error(s): ${state.effectErrors.first()}",
                    color = PrTheme.Warning,
                    fontSize = 9.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun PrEffectListItem(name: String, meta: String, active: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(3.dp))
            .background(if (active) PrTheme.BlueSoft else Color.Transparent)
            .border(0.75.dp, if (active) PrTheme.BlueBright else Color.Transparent, RoundedCornerShape(3.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(16.dp, 12.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (active) PrTheme.FxBadgeActive else PrTheme.FxBadgeNeutral),
            contentAlignment = Alignment.Center
        ) {
            Text("fx", color = Color.White, fontSize = 7.5.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(6.dp))
        Text(name, color = if (active) Color.White else PrTheme.TextPrimary, fontSize = 10.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(meta, color = if (active) PrTheme.BlueTimecode else PrTheme.TextDim, fontSize = 8.5.sp)
    }
}

// ---------------------------------------------------------------------------
// Lumetri Color Panel (Matches Premiere Pro Screenshot!)
// ---------------------------------------------------------------------------

@Composable
fun PrLumetriPanel(state: EditorUiState, vm: EditorViewModel) {
    val clip = state.selectedClip
    val filters = clip?.filters ?: ClipFilters()
    var lookMenuOpen by remember { mutableStateOf(false) }
    val looks = state.effects.filter { it.kind == EffectKind.LOOK }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Premiere Lumetri target chip
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(3.dp))
                .background(PrTheme.BgPanelElevated)
                .border(0.75.dp, PrTheme.Border, RoundedCornerShape(3.dp))
                .padding(horizontal = 7.dp, vertical = 4.dp)
        ) {
            Text(
                text = clip?.let { "Sequence · ${it.label}" } ?: "No clip selected",
                color = PrTheme.TextPrimary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            PrIconTap(PrIcon.RESET, tint = PrTheme.TextMuted, size = 11.dp) {
                vm.resetClipColor()
                vm.setLook(null)
            }
        }

        // Creative Look Dropdown (wired to real EffectLibrary JSON looks!)
        PrAccordionSection(title = "Creative", defaultOpen = true) {
            Text("Look", color = PrTheme.TextSecondary, fontSize = 9.5.sp)
            Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(PrTheme.BgControl)
                        .border(0.75.dp, PrTheme.BorderStrong, RoundedCornerShape(3.dp))
                        .clickable { lookMenuOpen = true }
                        .padding(horizontal = 8.dp)
                ) {
                    Text(
                        state.activeLook?.name ?: "None",
                        color = PrTheme.TextPrimary,
                        fontSize = 10.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    PrGlyph(PrIcon.CHEVRON_DOWN, tint = PrTheme.TextSecondary, size = 9.dp)
                }
                DropdownMenu(
                    expanded = lookMenuOpen,
                    onDismissRequest = { lookMenuOpen = false },
                    modifier = Modifier.background(PrTheme.BgPanelElevated)
                ) {
                    DropdownMenuItem(
                        text = { Text("None", color = PrTheme.TextPrimary, fontSize = 11.sp) },
                        onClick = { vm.setLook(null); lookMenuOpen = false }
                    )
                    looks.forEach { look ->
                        DropdownMenuItem(
                            text = { Text(look.name, color = PrTheme.TextPrimary, fontSize = 11.sp) },
                            onClick = { vm.setLook(look.id); lookMenuOpen = false }
                        )
                    }
                }
            }
            if (clip != null) {
                PrParamRow("Sepia", "${filters.sepia.roundToInt()}%") {
                    PrSlimSlider(filters.sepia.toFloat(), 0f..100f) { v -> vm.updateSelected { it.copy(filters = it.filters.copy(sepia = v.toDouble())) } }
                }
                PrParamRow("Invert", "${filters.invert.roundToInt()}%") {
                    PrSlimSlider(filters.invert.toFloat(), 0f..100f) { v -> vm.updateSelected { it.copy(filters = it.filters.copy(invert = v.toDouble())) } }
                }
            }
        }

        // Basic Correction
        PrAccordionSection(title = "Basic Correction", defaultOpen = true, onReset = { vm.resetClipColor() }) {
            if (clip == null) {
                Text("Select a clip to adjust GPU color sliders.", color = PrTheme.TextDim, fontSize = 9.5.sp)
            } else {
                PrParamRow("Temperature", "${filters.temperature.roundToInt()}") {
                    PrSlimSlider(filters.temperature.toFloat(), -100f..100f) { v -> vm.updateSelected { it.copy(filters = it.filters.copy(temperature = v.toDouble())) } }
                }
                PrParamRow("Tint", "${filters.tint.roundToInt()}") {
                    PrSlimSlider(filters.tint.toFloat(), -100f..100f) { v -> vm.updateSelected { it.copy(filters = it.filters.copy(tint = v.toDouble())) } }
                }
                PrParamRow("Brightness", "${filters.brightness.roundToInt()}%") {
                    PrSlimSlider(filters.brightness.toFloat(), 20f..200f) { v -> vm.updateSelected { it.copy(filters = it.filters.copy(brightness = v.toDouble())) } }
                }
                PrParamRow("Contrast", "${filters.contrast.roundToInt()}%") {
                    PrSlimSlider(filters.contrast.toFloat(), 20f..200f) { v -> vm.updateSelected { it.copy(filters = it.filters.copy(contrast = v.toDouble())) } }
                }
                PrParamRow("Saturation", "${filters.saturation.roundToInt()}%") {
                    PrSlimSlider(filters.saturation.toFloat(), 0f..220f) { v -> vm.updateSelected { it.copy(filters = it.filters.copy(saturation = v.toDouble())) } }
                }
            }
        }

        // 3-Way Color Wheels (wired directly to upgraded GLSL Lift/Gamma/Gain shader!)
        PrAccordionSection(title = "Color Wheels (Lift / Gamma / Gain)", defaultOpen = true) {
            if (clip == null) {
                Text("Select a clip to grade shadows, midtones & highlights.", color = PrTheme.TextDim, fontSize = 9.5.sp)
            } else {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                ) {
                    PrColorWheel("Shadows", filters.liftR, filters.liftG, filters.liftB) { r, g, b ->
                        vm.updateSelected { it.copy(filters = it.filters.copy(liftR = r, liftG = g, liftB = b)) }
                    }
                    PrColorWheel("Midtones", filters.gammaR, filters.gammaG, filters.gammaB) { r, g, b ->
                        vm.updateSelected { it.copy(filters = it.filters.copy(gammaR = r, gammaG = g, gammaB = b)) }
                    }
                    PrColorWheel("Highlights", filters.gainR, filters.gainG, filters.gainB) { r, g, b ->
                        vm.updateSelected { it.copy(filters = it.filters.copy(gainR = r, gainG = g, gainB = b)) }
                    }
                }
            }
        }

        // Vignette
        PrAccordionSection(title = "Vignette", defaultOpen = false) {
            if (clip != null) {
                PrParamRow("Amount", "${filters.vignette.roundToInt()}%") {
                    PrSlimSlider(filters.vignette.toFloat(), 0f..100f) { v -> vm.updateSelected { it.copy(filters = it.filters.copy(vignette = v.toDouble())) } }
                }
            }
        }
    }
}

@Composable
private fun PrColorWheel(
    label: String,
    rVal: Double,
    gVal: Double,
    bVal: Double,
    onChange: (Double, Double, Double) -> Unit
) {
    // Project RGB offset back onto a 2D puck position inside the wheel
    val px = ((rVal - bVal) / 100.0).toFloat().coerceIn(-0.9f, 0.9f)
    val py = ((-gVal + (rVal + bVal) * 0.5) / 100.0).toFloat().coerceIn(-0.9f, 0.9f)

    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val rad = cx.coerceAtLeast(1f)
                        val dx = change.position.x - cx
                        val dy = change.position.y - cy
                        val dist = hypot(dx, dy).coerceAtMost(rad)
                        val norm = dist / rad
                        val angle = atan2(dy, dx)
                        val rr = cos(angle) * norm * 55.0
                        val gg = cos(angle - 2.0944f) * norm * 55.0
                        val bb = cos(angle + 2.0944f) * norm * 55.0
                        onChange(rr, gg, bb)
                    }
                }
                .clickable { onChange(0.0, 0.0, 0.0) }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val rad = size.minDimension / 2f
                drawCircle(
                    brush = Brush.sweepGradient(
                        listOf(
                            Color(0xFFCC4444),
                            Color(0xFFCCCC44),
                            Color(0xFF44CC55),
                            Color(0xFF44CCCC),
                            Color(0xFF4466CC),
                            Color(0xFFCC44CC),
                            Color(0xFFCC4444)
                        ),
                        center = c
                    ),
                    radius = rad
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFF333333), Color(0x44333333), Color.Transparent),
                        center = c,
                        radius = rad
                    ),
                    radius = rad
                )
                drawCircle(PrTheme.BorderStrong, radius = rad - 0.5f, style = Stroke(1.5f))
                drawLine(Color(0x55FFFFFF), Offset(c.x - 6f, c.y), Offset(c.x + 6f, c.y), 1f)
                drawLine(Color(0x55FFFFFF), Offset(c.x, c.y - 6f), Offset(c.x, c.y + 6f), 1f)
                val puck = Offset(c.x + px * (rad - 6f), c.y + py * (rad - 6f))
                drawCircle(Color.White, radius = 4.5f, center = puck)
                drawCircle(Color.Black, radius = 4.5f, center = puck, style = Stroke(1.2f))
            }
        }
        Text(label, color = PrTheme.TextSecondary, fontSize = 9.sp)
    }
}

// ---------------------------------------------------------------------------
// Audio Mixer Panel (Honest: Mute/Solo + Clip Gain/Fades, no fake VU waves)
// ---------------------------------------------------------------------------

@Composable
fun PrAudioPanel(state: EditorUiState, vm: EditorViewModel) {
    val clip = state.selectedClip
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            "Audio export encodes AAC via MediaCodec. Live preview audio playback is not yet implemented.",
            color = PrTheme.TextMuted,
            fontSize = 9.5.sp,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(3.dp))
                .background(PrTheme.BgPanelDeep)
                .border(0.75.dp, PrTheme.BorderSubtle, RoundedCornerShape(3.dp))
                .padding(7.dp)
        )

        PrAccordionSection(title = "Track Mixer", defaultOpen = true) {
            listOf(TimelineTrack.AUDIO, TimelineTrack.AUDIO2).forEach { track ->
                val ts = state.trackStates[track] ?: com.editpro.model.TrackState()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        if (track == TimelineTrack.AUDIO) "A1" else "A2",
                        color = PrTheme.ClipAudio1Wave,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(24.dp)
                    )
                    PrToggleChip("M", ts.muted, activeColor = PrTheme.Danger) { vm.toggleTrackMute(track) }
                    PrToggleChip("S", ts.solo, activeColor = PrTheme.Warning) { vm.toggleTrackSolo(track) }
                    Spacer(Modifier.weight(1f))
                    Text("Exported", color = PrTheme.TextDim, fontSize = 9.sp)
                }
            }
        }

        if (clip != null) {
            PrAccordionSection(title = "Clip Gain & Fades · ${clip.label}", defaultOpen = true) {
                PrParamRow("Volume", "${clip.volume.roundToInt()}%") {
                    PrSlimSlider(clip.volume.toFloat(), 0f..200f) { v -> vm.updateSelected { it.copy(volume = v.toDouble()) } }
                }
                PrParamRow("Fade In", "%.1fs".format(clip.fadeInAudio)) {
                    PrSlimSlider(clip.fadeInAudio.toFloat(), 0f..5f) { v -> vm.updateSelected { it.copy(fadeInAudio = v.toDouble()) } }
                }
                PrParamRow("Fade Out", "%.1fs".format(clip.fadeOutAudio)) {
                    PrSlimSlider(clip.fadeOutAudio.toFloat(), 0f..5f) { v -> vm.updateSelected { it.copy(fadeOutAudio = v.toDouble()) } }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Export Panel (Premiere Style + Real In-to-Out Range + Cancel!)
// ---------------------------------------------------------------------------

@Composable
fun PrExportPanel(state: EditorUiState, vm: EditorViewModel) {
    val es = state.exportSettings
    val hasInOut = state.markInSec != null || state.markOutSec != null
    val dims = es.resolvedDimensions()

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Export Media · H.264 MP4", style = PrTheme.SectionTitle)
        Text(
            "Output: ${dims.first}×${dims.second} · ${es.fps} fps · ${if (state.useGpuExport) "OpenGL ES 2.0 Surface" else "Legacy CPU"}",
            color = PrTheme.BlueTimecode,
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace
        )

        PrAccordionSection(title = "Renderer", defaultOpen = true) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                PrToggleChip("GPU (GLES 2.0)", state.useGpuExport) { vm.setUseGpuExport(true) }
                PrToggleChip("Legacy CPU", !state.useGpuExport) { vm.setUseGpuExport(false) }
            }
        }

        PrAccordionSection(title = "Video Format", defaultOpen = true) {
            Text("Aspect Ratio", color = PrTheme.TextMuted, fontSize = 9.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("landscape" to "16:9", "portrait" to "9:16", "square" to "1:1", "classic" to "4:3").forEach { (id, lbl) ->
                    PrToggleChip(lbl, es.aspect == id) { vm.setExportSettings(es.copy(aspect = id)) }
                }
            }
            Text("Resolution", color = PrTheme.TextMuted, fontSize = 9.sp, modifier = Modifier.padding(top = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("854x480" to "480p", "1280x720" to "720p", "1920x1080" to "1080p").forEach { (res, lbl) ->
                    PrToggleChip(lbl, es.resolution == res) { vm.setExportSettings(es.copy(resolution = res)) }
                }
            }
            Text("Frame Rate", color = PrTheme.TextMuted, fontSize = 9.sp, modifier = Modifier.padding(top = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(24, 30, 60).forEach { f ->
                    PrToggleChip("${f}fps", es.fps == f) { vm.setExportSettings(es.copy(fps = f)) }
                }
            }
        }

        PrAccordionSection(title = "Source Range", defaultOpen = true) {
            val rangeDesc = if (hasInOut) {
                "${formatSmpte(state.markInSec ?: 0.0, es.fps)} → ${formatSmpte(state.markOutSec ?: state.durationSec, es.fps)}"
            } else "Entire Sequence (${formatSmpte(state.durationSec, es.fps)})"
            Text(rangeDesc, color = PrTheme.TextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            if (hasInOut) {
                PrCompactButton("Clear In / Out", onClick = { vm.clearInOut() })
            }
        }

        if (state.isExporting) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                LinearProgressIndicator(
                    progress = { (state.exportProgress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                    color = PrTheme.BlueBright,
                    trackColor = PrTheme.BgControl
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${state.exportProgress}% · ${state.exportStatus}", color = PrTheme.TextSecondary, fontSize = 9.5.sp, modifier = Modifier.weight(1f))
                    PrCompactButton("Cancel", danger = true, onClick = { vm.cancelExport() })
                }
            }
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(PrTheme.Blue)
                    .clickable { vm.export() }
            ) {
                Text("Export MP4", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
            if (state.exportStatus.isNotBlank()) {
                Text(state.exportStatus, color = PrTheme.TextSecondary, fontSize = 9.5.sp)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Keyboard Shortcuts Cheat Sheet Modal (`?` / `F1`)
// ---------------------------------------------------------------------------

@Composable
fun PrShortcutsDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(PrTheme.BgPanel)
                .border(1.dp, PrTheme.BorderStrong, RoundedCornerShape(6.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PrGlyph(PrIcon.KEYBOARD, tint = PrTheme.BlueTimecode, size = 16.dp)
                Spacer(Modifier.width(8.dp))
                Text("Premiere Pro Keyboard & Mouse Shortcuts", color = PrTheme.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("Close", color = PrTheme.BlueTimecode, fontSize = 11.sp, modifier = Modifier.clickable(onClick = onDismiss).padding(4.dp))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(PrTheme.Border))
            Column(
                modifier = Modifier.height(360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PremiereShortcutReference.groups.forEach { grp ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(grp.title.uppercase(), color = PrTheme.BlueTimecode, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                        grp.entries.forEach { entry ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)
                            ) {
                                Text(entry.action, color = PrTheme.TextSecondary, fontSize = 10.5.sp, modifier = Modifier.weight(1f))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(PrTheme.BgControl)
                                        .border(0.75.dp, PrTheme.BorderStrong, RoundedCornerShape(3.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(entry.keys, color = PrTheme.TextPrimary, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Reusable Compact Spectrum Controls
// ---------------------------------------------------------------------------

@Composable
fun PrAccordionSection(
    title: String,
    defaultOpen: Boolean = true,
    onReset: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    var open by remember { mutableStateOf(defaultOpen) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(3.dp))
            .background(PrTheme.BgPanelElevated)
            .border(0.75.dp, PrTheme.BorderSubtle, RoundedCornerShape(3.dp))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .clickable { open = !open }
                .padding(horizontal = 6.dp)
        ) {
            PrGlyph(if (open) PrIcon.CHEVRON_DOWN else PrIcon.CHEVRON_RIGHT, tint = PrTheme.TextSecondary, size = 9.dp)
            Spacer(Modifier.width(5.dp))
            Text(title, style = PrTheme.SectionTitle, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (onReset != null) {
                PrIconTap(PrIcon.RESET, tint = PrTheme.TextMuted, size = 10.dp, onClick = onReset)
            }
        }
        if (open) {
            Box(Modifier.fillMaxWidth().height(0.75.dp).background(PrTheme.BorderSubtle))
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun PrStopwatchRow(
    label: String,
    value: String,
    active: Boolean,
    onToggleStopwatch: () -> Unit,
    slider: @Composable () -> Unit
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            PrIconTap(
                if (active) PrIcon.STOPWATCH_ACTIVE else PrIcon.STOPWATCH,
                tint = if (active) PrTheme.BlueTimecode else PrTheme.TextMuted,
                size = 11.dp,
                onClick = onToggleStopwatch
            )
            Spacer(Modifier.width(4.dp))
            Text(label, style = PrTheme.ControlLabel, modifier = Modifier.weight(1f))
            Text(value, style = PrTheme.ValueReadout)
        }
        slider()
    }
}

@Composable
private fun PrParamRow(label: String, value: String, slider: @Composable () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(label, style = PrTheme.ControlLabel, modifier = Modifier.weight(1f))
            Text(value, style = PrTheme.ValueReadout)
        }
        slider()
    }
}

@Composable
private fun PrSlimSlider(value: Float, range: ClosedFloatingPointRange<Float>, onValueChange: (Float) -> Unit) {
    Slider(
        value = value.coerceIn(range.start, range.endInclusive),
        onValueChange = onValueChange,
        valueRange = range,
        modifier = Modifier.fillMaxWidth().height(20.dp),
        colors = SliderDefaults.colors(
            thumbColor = PrTheme.TextPrimary,
            activeTrackColor = PrTheme.BlueBright,
            inactiveTrackColor = PrTheme.BgControlHover
        )
    )
}

@Composable
fun PrToggleChip(
    label: String,
    active: Boolean,
    activeColor: Color = PrTheme.Blue,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(22.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(if (active) activeColor else PrTheme.BgControl)
            .border(0.75.dp, if (active) activeColor else PrTheme.Border, RoundedCornerShape(3.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp)
    ) {
        Text(label, color = if (active) Color.White else PrTheme.TextSecondary, fontSize = 9.5.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
fun PrCompactButton(
    label: String,
    accent: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val bg = when {
        danger -> PrTheme.Danger
        accent -> PrTheme.Blue
        else -> PrTheme.BgControl
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(22.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(bg)
            .border(0.75.dp, if (accent || danger) Color.Transparent else PrTheme.BorderStrong, RoundedCornerShape(3.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp)
    ) {
        Text(label, color = if (accent || danger) Color.White else PrTheme.TextPrimary, fontSize = 9.5.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun PrIconTap(
    icon: PrIcon,
    tint: Color = PrTheme.TextSecondary,
    size: androidx.compose.ui.unit.Dp = 13.dp,
    activeBg: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(max(20f, size.value + 9f).dp)
            .clip(RoundedCornerShape(3.dp))
            .background(if (activeBg) PrTheme.BlueSoft else Color.Transparent)
            .clickable(onClick = onClick)
    ) {
        PrGlyph(icon, tint = if (activeBg) PrTheme.BlueTimecode else tint, size = size)
    }
}
