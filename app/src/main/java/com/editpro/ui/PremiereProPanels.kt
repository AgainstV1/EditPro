package com.editpro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.editpro.gpu.LumetriScopesMath
import com.editpro.model.ScopesMode
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.viewmodel.EditorUiState
import com.editpro.viewmodel.EditorViewModel
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt

/** Premiere Pro marker color palette (8 classic tag colors; indices 0..5 preserved). */
val PrMarkerColors = listOf(
    Color(0xFF43C57E), // Green (Chapter)
    Color(0xFF4B96FF), // Blue
    Color(0xFFE9A93B), // Amber (B-Roll)
    Color(0xFFE05D6F), // Rose (Fact-Check)
    Color(0xFF3CC7D6), // Cyan (Audio / SFX)
    Color(0xFFA97CF8), // Purple
    Color(0xFFF0803C), // Orange
    Color(0xFFE6E6E8)  // White
)

fun markerColorFor(state: EditorUiState, timeSec: Double): Color {
    val key = round(timeSec * 1000.0).toLong()
    val idx = (state.markerColorByTimeKey[key] ?: 0).coerceIn(0, PrMarkerColors.lastIndex)
    return PrMarkerColors[idx]
}

// ---------------------------------------------------------------------------
// Live Lumetri Scopes (Parade / Luma Waveform / Histogram)
// ---------------------------------------------------------------------------

@Composable
fun PrLumetriScopesCard(
    scopesData: LumetriScopesMath.ScopeData,
    mode: ScopesMode,
    onModeChange: (ScopesMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            ScopesMode.entries.forEach { m ->
                PrToggleChip(m.label, mode == m) { onModeChange(m) }
            }
            Spacer(Modifier.weight(1f))
            Text(
                "${scopesData.avgLumaPct}%",
                color = PrTheme.BlueTimecode,
                fontSize = 8.5.sp,
                fontFamily = FontFamily.Monospace
            )
            if (scopesData.clippedHighlightsPct > 2) {
                Text(
                    "▲${scopesData.clippedHighlightsPct}%",
                    color = PrTheme.Warning,
                    fontSize = 8.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .clip(RoundedCornerShape(PrTheme.RadiusControl))
                .background(Color(0xFF0A0B0D))
                .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
                .padding(4.dp)
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                // IRE graticule lines (0, 25, 50, 75, 100)
                val gridColor = Color(0x28FFFFFF)
                for (i in 0..4) {
                    val y = h * (i / 4f)
                    drawLine(gridColor, Offset(0f, y), Offset(w, y), 0.7f)
                }

                when (mode) {
                    ScopesMode.HISTOGRAM -> {
                        val bins = LumetriScopesMath.HISTOGRAM_BINS
                        val bw = w / bins.toFloat()
                        for (i in 0 until bins) {
                            val x = i * bw
                            val lH = scopesData.histLuma[i] * h
                            val rH = scopesData.histR[i] * h
                            val gH = scopesData.histG[i] * h
                            val bH = scopesData.histB[i] * h
                            drawRect(Color(0x66FFFFFF), Offset(x, h - lH), Size(bw.coerceAtLeast(1f), lH))
                            drawRect(Color(0x88FF4B4B), Offset(x, h - rH), Size(bw.coerceAtLeast(1f), rH))
                            drawRect(Color(0x884BE87A), Offset(x, h - gH), Size(bw.coerceAtLeast(1f), gH))
                            drawRect(Color(0x884B96FF), Offset(x, h - bH), Size(bw.coerceAtLeast(1f), bH))
                        }
                    }
                    ScopesMode.WAVEFORM -> {
                        val cols = LumetriScopesMath.WAVEFORM_COLS
                        val rows = LumetriScopesMath.WAVEFORM_ROWS
                        val cw = w / cols.toFloat()
                        val rh = h / rows.toFloat()
                        for (c in 0 until cols) {
                            val base = c * rows
                            val x = c * cw
                            for (r in 0 until rows) {
                                val v = scopesData.lumaWaveform[base + r]
                                if (v > 0.04f) {
                                    val y = h - (r + 1) * rh
                                    drawRect(
                                        Color(0xFF7CE8FF).copy(alpha = (v * 0.92f).coerceIn(0f, 1f)),
                                        Offset(x, y),
                                        Size(cw.coerceAtLeast(1f), rh.coerceAtLeast(1f))
                                    )
                                }
                            }
                        }
                    }
                    ScopesMode.PARADE -> {
                        val cols = LumetriScopesMath.WAVEFORM_COLS
                        val rows = LumetriScopesMath.WAVEFORM_ROWS
                        val secW = w / 3f
                        val cw = (secW - 2f) / cols.toFloat()
                        val rh = h / rows.toFloat()
                        drawLine(Color(0x33FFFFFF), Offset(secW, 0f), Offset(secW, h), 0.7f)
                        drawLine(Color(0x33FFFFFF), Offset(secW * 2f, 0f), Offset(secW * 2f, h), 0.7f)

                        val channels = arrayOf(
                            scopesData.paradeR to Color(0xFFFF4D4D),
                            scopesData.paradeG to Color(0xFF4BE87A),
                            scopesData.paradeB to Color(0xFF4B96FF)
                        )
                        for ((chIdx, pair) in channels.withIndex()) {
                            val grid = pair.first
                            val tint = pair.second
                            val ox = chIdx * secW + 1f
                            for (c in 0 until cols) {
                                val base = c * rows
                                val x = ox + c * cw
                                for (r in 0 until rows) {
                                    val v = grid[base + r]
                                    if (v > 0.05f) {
                                        val y = h - (r + 1) * rh
                                        drawRect(
                                            tint.copy(alpha = (v * 0.92f).coerceIn(0f, 1f)),
                                            Offset(x, y),
                                            Size(cw.coerceAtLeast(1f), rh.coerceAtLeast(1f))
                                        )
                                    }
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
// Markers Panel (Premiere Pro colored marker list, jump, rename & delete)
// ---------------------------------------------------------------------------

@Composable
fun PrMarkersPanel(
    state: EditorUiState,
    vm: EditorViewModel,
    markerNotesByTimeKey: Map<Long, String> = emptyMap(),
    chapterMarkerTimeKeys: Set<Long> = emptySet(),
    onMarkerNoteChange: (Int, String) -> Unit = { _, _ -> },
    onToggleChapterMarker: (Int) -> Unit = {},
    onExportChapters: () -> Unit = {},
    onTextFocusChanged: (Boolean) -> Unit
) {
    val fps = state.exportSettings.fps
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var editingText by remember { mutableStateOf("") }
    var editingNoteIndex by remember { mutableStateOf<Int?>(null) }
    var editingNoteText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            PrCompactButton("+ Marker", accent = true) { vm.addMarker() }
            PrCompactButton("Prev") { vm.jumpMarker(-1) }
            PrCompactButton("Next") { vm.jumpMarker(1) }
            PrCompactButton("Chapters") { onExportChapters() }
            Spacer(Modifier.weight(1f))
            if (state.markers.isNotEmpty()) {
                PrCompactButton("Clear") { vm.clearMarkers() }
            }
        }

        if (state.markers.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No markers", color = PrTheme.TextMuted, fontSize = 10.sp)
            }
            return@Column
        }

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            state.markers.forEachIndexed { idx, marker ->
                val timeKey = round(marker.time * 1000.0).toLong()
                val color = markerColorFor(state, marker.time)
                val isEditing = editingIndex == idx
                val isEditingNote = editingNoteIndex == idx
                val isChapter = timeKey in chapterMarkerTimeKeys
                val note = markerNotesByTimeKey[timeKey].orEmpty()

                Column(
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(PrTheme.RadiusControl))
                        .background(PrTheme.BgPanelElevated)
                        .border(PrTheme.Hairline, if (isChapter) PrTheme.RenderGreen.copy(alpha = 0.55f) else PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
                        .clickable { vm.seek(marker.time) }
                        .padding(horizontal = 7.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Color tag dot (tap to cycle Premiere marker color)
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(color)
                                .clickable { vm.cycleMarkerColor(idx) }
                        )
                        Text(
                            formatSmpte(marker.time, fps),
                            color = PrTheme.BlueTimecode,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        if (isEditing) {
                            var labelFocused by remember(idx) { mutableStateOf(false) }
                            val currentLabelOnFocus by androidx.compose.runtime.rememberUpdatedState(onTextFocusChanged)
                            androidx.compose.runtime.DisposableEffect(idx) {
                                onDispose {
                                    if (labelFocused) {
                                        labelFocused = false
                                        currentLabelOnFocus(false)
                                    }
                                }
                            }
                            BasicTextField(
                                value = editingText,
                                onValueChange = { editingText = it },
                                singleLine = true,
                                textStyle = TextStyle(color = PrTheme.TextPrimary, fontSize = 10.sp),
                                cursorBrush = SolidColor(PrTheme.BlueBright),
                                modifier = Modifier
                                    .weight(1f)
                                    .background(PrTheme.BgInput, RoundedCornerShape(2.dp))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                    .onFocusChanged { f ->
                                        labelFocused = f.isFocused
                                        currentLabelOnFocus(f.isFocused)
                                        if (!f.isFocused && editingIndex == idx) {
                                            vm.updateMarkerLabel(idx, editingText)
                                            editingIndex = null
                                        }
                                    }
                            )
                        } else {
                            Text(
                                marker.label,
                                color = PrTheme.TextPrimary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        editingIndex = idx
                                        editingText = marker.label
                                    }
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .height(16.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (isChapter) PrTheme.RenderGreen.copy(alpha = 0.25f) else PrTheme.BgControl)
                                .border(
                                    0.75.dp,
                                    if (isChapter) PrTheme.RenderGreen else PrTheme.Border,
                                    RoundedCornerShape(3.dp)
                                )
                                .clickable { onToggleChapterMarker(idx) }
                                .padding(horizontal = 4.dp)
                        ) {
                            Text(
                                "CH",
                                color = if (isChapter) PrTheme.RenderGreen else PrTheme.TextMuted,
                                fontSize = 7.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        PrIconTap(PrIcon.TRASH, tint = PrTheme.TextMuted, size = 10.dp) {
                            vm.deleteMarker(idx)
                        }
                    }

                    // Inline marker note row
                    if (isEditingNote) {
                        var noteFocused by remember(idx) { mutableStateOf(false) }
                        val currentNoteOnFocus by androidx.compose.runtime.rememberUpdatedState(onTextFocusChanged)
                        androidx.compose.runtime.DisposableEffect(idx) {
                            onDispose {
                                if (noteFocused) {
                                    noteFocused = false
                                    currentNoteOnFocus(false)
                                }
                            }
                        }
                        BasicTextField(
                            value = editingNoteText,
                            onValueChange = { editingNoteText = it },
                            singleLine = true,
                            textStyle = TextStyle(color = PrTheme.TextSecondary, fontSize = 9.sp),
                            cursorBrush = SolidColor(PrTheme.BlueBright),
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(PrTheme.BgInput, RoundedCornerShape(3.dp))
                                .border(PrTheme.Hairline, PrTheme.BorderFocus, RoundedCornerShape(3.dp))
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                .onFocusChanged { f ->
                                    noteFocused = f.isFocused
                                    currentNoteOnFocus(f.isFocused)
                                    if (!f.isFocused && editingNoteIndex == idx) {
                                        onMarkerNoteChange(idx, editingNoteText)
                                        editingNoteIndex = null
                                    }
                                }
                        )
                    } else {
                        Text(
                            if (note.isNotBlank()) note else "Add note...",
                            color = if (note.isNotBlank()) PrTheme.TextSecondary else PrTheme.TextDim,
                            fontSize = 8.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(2.dp))
                                .clickable {
                                    editingNoteIndex = idx
                                    editingNoteText = note
                                }
                                .padding(horizontal = 16.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// History Panel (Premiere Pro named Undo/Redo timeline with jump-to-state)
// ---------------------------------------------------------------------------

@Composable
fun PrHistoryPanel(
    state: EditorUiState,
    vm: EditorViewModel
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            PrCompactButton("Undo", onClick = { vm.undo() })
            PrCompactButton("Redo", onClick = { vm.redo() })
            Spacer(Modifier.weight(1f))
            Text(
                "${state.historyUndoLabels.size} / ${state.historyUndoLabels.size + state.historyRedoLabels.size}",
                color = PrTheme.TextMuted,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            state.historyUndoLabels.forEachIndexed { idx, label ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(3.dp))
                        .background(PrTheme.BgPanelDeep)
                        .clickable { vm.jumpToUndoIndex(idx) }
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                ) {
                    Text(
                        "${idx + 1}",
                        color = PrTheme.TextDim,
                        fontSize = 8.5.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.width(18.dp)
                    )
                    Text(label, color = PrTheme.TextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            // Current live state row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(3.dp))
                    .background(PrTheme.BlueSoft)
                    .border(PrTheme.Hairline, PrTheme.BlueBright.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(PrTheme.BlueTimecode))
                Spacer(Modifier.width(12.dp))
                Text("Current", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }

            state.historyRedoLabels.forEachIndexed { idx, label ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color.Transparent)
                        .clickable { vm.jumpToRedoIndex(idx) }
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                ) {
                    Text(
                        "+${idx + 1}",
                        color = PrTheme.TextDim,
                        fontSize = 8.5.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.width(18.dp)
                    )
                    Text(label, color = PrTheme.TextDim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Clip Speed / Duration Dialog (Premiere Pro Ctrl+R)
// ---------------------------------------------------------------------------

@Composable
fun PrSpeedDurationDialog(
    clip: TimelineClip,
    state: EditorUiState,
    vm: EditorViewModel,
    onDismiss: () -> Unit
) {
    var speedPct by remember(clip.id) { mutableFloatStateOf((clip.speed * 100.0).toFloat().coerceIn(25f, 400f)) }
    val baseDur = max(0.1, TimelineEngine.clipDuration(clip.copy(speed = 1.0), state.assetsById))
    val newDur = baseDur / (speedPct / 100.0)
    val fps = state.exportSettings.fps

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(300.dp)
                .clip(RoundedCornerShape(PrTheme.RadiusMenu))
                .background(PrTheme.BgMenuFrosted)
                .border(1.dp, PrTheme.MenuBorder, RoundedCornerShape(PrTheme.RadiusMenu))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Speed / Duration", color = PrTheme.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(formatShortcutHint("Ctrl+R"), color = PrTheme.TextDim, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            }

            PrParamRow("Speed", "${speedPct.roundToInt()}%") {
                PrSlimSlider(speedPct, 25f..400f) { speedPct = it }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(50f to "0.5x", 100f to "1x", 150f to "1.5x", 200f to "2x", 400f to "4x").forEach { (pct, lbl) ->
                    PrToggleChip(lbl, kotlin.math.abs(speedPct - pct) < 1f) { speedPct = pct }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Duration", color = PrTheme.TextSecondary, fontSize = 10.sp, modifier = Modifier.weight(1f))
                Text(formatSmpte(newDur, fps), color = PrTheme.BlueTimecode, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                PrToggleChip("Flip H", clip.flipH) {
                    vm.updateSelected { it.copy(flipH = !it.flipH) }
                }
                PrToggleChip("Flip V", clip.flipV) {
                    vm.updateSelected { it.copy(flipV = !it.flipV) }
                }
                Spacer(Modifier.weight(1f))
                PrCompactButton("Cancel", onClick = onDismiss)
                PrCompactButton("Apply", accent = true) {
                    vm.setClipSpeed(clip.id, speedPct / 100.0)
                    onDismiss()
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Searchable Keyboard & Workflow Shortcuts Dialog
// (Placed here so PremierePanels.kt stays untouched; final-integrator swaps call site)
// ---------------------------------------------------------------------------

@Composable
fun PrSearchableShortcutsDialog(
    onDismiss: () -> Unit,
    extraGroups: List<PremiereShortcutReference.Group> = emptyList()
) {
    var query by remember { mutableStateOf("") }
    val allGroups = remember(extraGroups) { PremiereShortcutReference.groups + extraGroups }
    val trimmed = query.trim().lowercase()
    val filteredGroups = remember(allGroups, trimmed) {
        if (trimmed.isEmpty()) {
            allGroups
        } else {
            allGroups.mapNotNull { grp ->
                val matchesTitle = grp.title.lowercase().contains(trimmed)
                val entries = if (matchesTitle) {
                    grp.entries
                } else {
                    grp.entries.filter {
                        it.action.lowercase().contains(trimmed) ||
                            it.keys.lowercase().contains(trimmed)
                    }
                }
                if (entries.isEmpty()) null else grp.copy(entries = entries)
            }
        }
    }
    val totalCount = remember(filteredGroups) { filteredGroups.sumOf { it.entries.size } }

    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(PrTheme.RadiusMenu)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(PrTheme.BgMenuFrosted)
                .border(PrTheme.Hairline, PrTheme.MenuBorder, shape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EdLogoBadge(size = 18.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    "Shortcuts",
                    color = PrTheme.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "$totalCount",
                    color = PrTheme.TextDim,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "Close",
                    color = PrTheme.BlueTimecode,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(PrTheme.RadiusControl))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }

            // Live search filter box
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(PrTheme.RadiusControl))
                    .background(PrTheme.BgInput)
                    .border(PrTheme.Hairline, PrTheme.Border, RoundedCornerShape(PrTheme.RadiusControl))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                PrGlyph(PrIcon.SEARCH, tint = PrTheme.TextMuted, size = 12.dp)
                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            "Filter shortcuts or keys...",
                            color = PrTheme.TextDim,
                            fontSize = 10.5.sp
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = PrTheme.TextPrimary, fontSize = 10.5.sp),
                        cursorBrush = SolidColor(PrTheme.BlueBright),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (query.isNotEmpty()) {
                    Text(
                        "Clear",
                        color = PrTheme.TextMuted,
                        fontSize = 9.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .clickable { query = "" }
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }

            Box(Modifier.fillMaxWidth().height(PrTheme.Hairline).background(PrTheme.MenuBorder))

            if (filteredGroups.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No matching shortcuts", color = PrTheme.TextMuted, fontSize = 10.5.sp)
                }
            } else {
                Column(
                    modifier = Modifier.height(340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    filteredGroups.forEach { grp ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                grp.title.uppercase(),
                                color = PrTheme.BlueTimecode,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            )
                            grp.entries.forEach { entry ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)
                                ) {
                                    Text(
                                        entry.action,
                                        color = PrTheme.TextSecondary,
                                        fontSize = 10.5.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(PrTheme.BgControl)
                                            .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(4.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            formatShortcutHint(entry.keys),
                                            color = PrTheme.TextPrimary,
                                            fontSize = 9.5.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
