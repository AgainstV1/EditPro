package com.editpro.ui

import android.app.Activity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.editpro.effects.EffectKind
import com.editpro.model.AssetKind
import com.editpro.model.ClipFilters
import com.editpro.model.MediaAsset
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.viewmodel.EditorUiState
import com.editpro.viewmodel.EditorViewModel
import com.editpro.viewmodel.PremiereEditOps
import kotlin.math.abs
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
    onReselectActiveTab: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val borderColor = if (focused) PrTheme.BlueFocusBorder else PrTheme.BorderHairline
    val shape = RoundedCornerShape(PrTheme.RadiusPanel)
    Column(
        modifier = modifier
            .clip(shape)
            .background(PrTheme.BgPanel)
            .border(if (focused) 1.25.dp else PrTheme.Hairline, borderColor, shape)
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
                    .horizontalWheelScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                tabs.forEachIndexed { idx, title ->
                    val active = idx == selectedTab
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(topStart = PrTheme.RadiusControl, topEnd = PrTheme.RadiusControl))
                            .background(if (active) PrTheme.BgPanel else Color.Transparent)
                            .clickable {
                                onFocus()
                                if (active && onReselectActiveTab != null) {
                                    onReselectActiveTab()
                                } else {
                                    onSelectTab(idx)
                                }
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
                                Box(Modifier.width(20.dp).height(1.5.dp).clip(RoundedCornerShape(1.dp)).background(PrTheme.BlueBright))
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
        Box(Modifier.fillMaxWidth().height(PrTheme.Hairline).background(PrTheme.BorderHairline))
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
    val railShape = RoundedCornerShape(PrTheme.RadiusPanel)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .width(34.dp)
            .fillMaxHeight()
            .clip(railShape)
            .background(PrTheme.BgPanel)
            .border(PrTheme.Hairline, PrTheme.BorderHairline, railShape)
            .padding(vertical = 4.dp, horizontal = 3.dp)
            .verticalScroll(rememberScrollState())
    ) {
        PremiereTool.entries.forEach { tool ->
            val selected = tool == activeTool
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(PrTheme.RadiusControl))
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
            .horizontalWheelScroll(rememberScrollState())
            .padding(horizontal = 8.dp)
    ) {
        PremiereTool.entries.forEach { tool ->
            val selected = tool == activeTool
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .height(26.dp)
                    .clip(RoundedCornerShape(PrTheme.RadiusControl))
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
// Project / Media Browser Bin (with Content-Type Sections & Drag-and-Drop)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PrProjectBinPanel(
    state: EditorUiState,
    onImport: () -> Unit,
    onImportToBin: (String?) -> Unit = { onImport() },
    onAddToTimeline: (MediaAsset) -> Unit,
    onAddText: () -> Unit,
    onAddMatte: (String, String) -> Unit,
    onAssetDragStart: (MediaAsset, Offset) -> Unit = { _, _ -> },
    onAssetDragMove: (Offset) -> Unit = {},
    onAssetDragEnd: () -> Unit = {},
    onAssetDragCancel: () -> Unit = {},
    onTextFocusChanged: (Boolean) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var gridView by remember { mutableStateOf(true) }
    var selectedCategory by remember { mutableStateOf(PremiereEditOps.BinCategory.ALL) }
    val counts = remember(state.assets) { PremiereEditOps.binCategoryCounts(state.assets) }
    val filtered = remember(state.assets, selectedCategory, query) {
        PremiereEditOps.filterBinAssets(state.assets, selectedCategory, query)
    }

    val activeImportBin: String? = when (selectedCategory) {
        PremiereEditOps.BinCategory.VOICEOVERS -> "Voiceovers"
        PremiereEditOps.BinCategory.SFX -> "SFX"
        else -> null
    }
    val importBtnLabel = when (activeImportBin) {
        "Voiceovers" -> "+ VO"
        "SFX" -> "+ SFX"
        else -> "Import"
    }

    // Accept files dragged in from another app (split screen / desktop mode).
    val activity = LocalContext.current as? Activity
    val appContext = LocalContext.current.applicationContext
    val vm: EditorViewModel = viewModel()
    val dropBin by rememberUpdatedState(activeImportBin)
    var dropHover by remember { mutableStateOf(false) }
    var contextMenuAssetId by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<MediaAsset?>(null) }

    // Managed audio preview player for imported audio assets in the Project Bin
    var playingAudioId by remember { mutableStateOf<String?>(null) }
    var previewPlayer by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    fun stopAudioPreview() {
        runCatching { previewPlayer?.stop() }
        runCatching { previewPlayer?.release() }
        previewPlayer = null
        playingAudioId = null
    }
    fun toggleAudioPreview(asset: MediaAsset) {
        if (playingAudioId == asset.id) {
            stopAudioPreview()
            return
        }
        stopAudioPreview()
        val path = asset.localPath
        val uriStr = asset.uriString
        val hasLocalFile = !path.isNullOrBlank() && java.io.File(path).isFile
        if (!hasLocalFile && uriStr.isNullOrBlank()) return
        val mp = runCatching {
            android.media.MediaPlayer().apply {
                if (hasLocalFile) {
                    setDataSource(path)
                } else {
                    setDataSource(appContext, android.net.Uri.parse(uriStr))
                }
                setOnCompletionListener {
                    if (previewPlayer === it) {
                        previewPlayer = null
                        playingAudioId = null
                    }
                    runCatching { it.release() }
                }
                setOnPreparedListener {
                    if (previewPlayer !== it) {
                        runCatching { it.release() }
                        return@setOnPreparedListener
                    }
                    playingAudioId = asset.id
                    it.start()
                }
                setOnErrorListener { p, _, _ ->
                    if (previewPlayer === p) {
                        previewPlayer = null
                        playingAudioId = null
                    }
                    runCatching { p.release() }
                    true
                }
                prepareAsync()
            }
        }.getOrNull()
        previewPlayer = mp
    }
    LaunchedEffect(state.isPlaying) {
        if (state.isPlaying) stopAudioPreview()
    }
    DisposableEffect(Unit) {
        onDispose { stopAudioPreview() }
    }
    // requestDragAndDropPermissions returns an object that must stay referenced: the grant is
    // released when it is collected, which can happen before the async import reads the URIs.
    var heldPermissions by remember { mutableStateOf<android.view.DragAndDropPermissions?>(null) }
    val dropTarget = remember(activity, vm) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { dropHover = true }
            override fun onExited(event: DragAndDropEvent) { dropHover = false }
            override fun onEnded(event: DragAndDropEvent) { dropHover = false }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                dropHover = false
                val drag = event.toAndroidDragEvent()
                val clip = drag.clipData ?: return false
                val uris = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                if (uris.isEmpty()) return false
                // Kept referenced so the grant outlives the async import.
                heldPermissions = activity?.requestDragAndDropPermissions(drag)
                vm.importMedia(uris, targetBin = dropBin)
                return true
            }
        }
    }

    Column(modifier = Modifier
        .fillMaxSize()
        .dragAndDropTarget(
            shouldStartDragAndDrop = { event ->
                event.mimeTypes().any {
                    it.startsWith("audio/") || (dropBin == null &&
                        (it.startsWith("video/") || it.startsWith("image/")))
                }
            },
            target = dropTarget
        )
        .border(2.dp, if (dropHover) PrTheme.BlueBright else Color.Transparent)
        .padding(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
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
                    .clip(RoundedCornerShape(PrTheme.RadiusControl))
                    .background(PrTheme.BgInput)
                    .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
                    .padding(horizontal = 6.dp)
            ) {
                PrGlyph(PrIcon.SEARCH, tint = PrTheme.TextMuted, size = 10.dp)
                Spacer(Modifier.width(5.dp))
                Box(Modifier.weight(1f)) {
                    var binSearchFocused by remember { mutableStateOf(false) }
                    val currentOnTextFocusChanged by rememberUpdatedState(onTextFocusChanged)
                    DisposableEffect(Unit) {
                        onDispose {
                            if (binSearchFocused) {
                                binSearchFocused = false
                                currentOnTextFocusChanged(false)
                            }
                        }
                    }
                    if (query.isEmpty()) Text("Search…", color = PrTheme.TextDim, fontSize = 10.sp)
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = PrTheme.TextPrimary, fontSize = 10.sp),
                        cursorBrush = SolidColor(PrTheme.BlueBright),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged {
                                binSearchFocused = it.isFocused
                                currentOnTextFocusChanged(it.isFocused)
                            }
                    )
                }
            }
            PrCompactButton(importBtnLabel, accent = true, onClick = { onImportToBin(activeImportBin) })
        }

        // Content-type category filter pills (All, Video, Images, Audio, Voiceovers, SFX, Mattes)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalWheelScroll(rememberScrollState())
        ) {
            PremiereEditOps.BinCategory.entries.forEach { cat ->
                val count = counts[cat] ?: 0
                val active = selectedCategory == cat
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .height(20.dp)
                        .clip(RoundedCornerShape(PrTheme.RadiusPill))
                        .background(if (active) PrTheme.BlueSoft else PrTheme.BgPanelDeep)
                        .border(
                            width = PrTheme.Hairline,
                            color = if (active) PrTheme.BlueBright.copy(alpha = 0.8f) else PrTheme.BorderHairline,
                            shape = RoundedCornerShape(PrTheme.RadiusPill)
                        )
                        .clickable { selectedCategory = cat }
                        .padding(horizontal = 7.dp)
                ) {
                    Text(
                        cat.label,
                        color = if (active) PrTheme.BlueTimecode else PrTheme.TextSecondary,
                        fontSize = 9.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1
                    )
                    Text(
                        "$count",
                        color = if (active) PrTheme.BlueTimecode else PrTheme.TextDim,
                        fontSize = 8.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // Item count + quick actions (always expose +VO & +SFX)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().horizontalWheelScroll(rememberScrollState())
        ) {
            Text(
                "${filtered.size}",
                color = PrTheme.TextMuted,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace
            )
            PrCompactButton("+ VO", onClick = { onImportToBin("Voiceovers") })
            PrCompactButton("+ SFX", onClick = { onImportToBin("SFX") })
            PrCompactButton("+ Title", onClick = onAddText)
            PrCompactButton("+ Matte", onClick = { onAddMatte("#1B2838", "Slate Matte") })
            Text(
                if (gridView) "List" else "Grid",
                color = PrTheme.TextSecondary,
                fontSize = 9.5.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(PrTheme.RadiusControl))
                    .clickable { gridView = !gridView }
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }

        if (filtered.isEmpty()) {
            val emptyTitle = when {
                query.isNotBlank() -> "No matches"
                activeImportBin != null -> "No $activeImportBin"
                else -> "Empty"
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(PrTheme.RadiusControl))
                    .background(PrTheme.BgPanelDeep)
                    .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
                    .clickable { onImportToBin(activeImportBin) }
                    .padding(12.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PrGlyph(PrIcon.FOLDER, tint = PrTheme.TextMuted, size = 18.dp)
                    Text(emptyTitle, color = PrTheme.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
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
                    var cardCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    Box {
                    Column(
                        modifier = Modifier
                            .onGloballyPositioned { cardCoords = it }
                            .clip(RoundedCornerShape(PrTheme.RadiusControl))
                            .background(PrTheme.BgPanelElevated)
                            .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
                            .pointerInput(asset.id) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                            event.changes.forEach { it.consume() }
                                            contextMenuAssetId = asset.id
                                        }
                                    }
                                }
                            }
                            .clickable { onAddToTimeline(asset) }
                            // Long-press drag for touch so vertical scrolling stays smooth
                            .pointerInput(asset.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { p ->
                                        cardCoords?.localToRoot(p)?.let { onAssetDragStart(asset, it) }
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        cardCoords?.localToRoot(change.position)?.let(onAssetDragMove)
                                    },
                                    onDragEnd = { onAssetDragEnd() },
                                    onDragCancel = { onAssetDragCancel() }
                                )
                            }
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
                            // Real thumbnail for imported video / image / GIF
                            if (asset.kind == AssetKind.VIDEO || asset.kind == AssetKind.IMAGE) {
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
                                            contentDescription = asset.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            } else if (asset.kind == AssetKind.AUDIO) {
                                // Mini waveform preview for imported audio
                                val peaks = state.waveformPeaksByAssetId[asset.id]?.takeIf { it.isNotEmpty() }
                                    ?: asset.waveformPeaks
                                Canvas(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 10.dp)) {
                                    val midY = size.height / 2f
                                    if (peaks.isEmpty()) {
                                        drawLine(swatch.copy(alpha = 0.55f), Offset(0f, midY), Offset(size.width, midY), 1.5f)
                                    } else {
                                        val bars = minOf(32, peaks.size)
                                        val step = size.width / bars.coerceAtLeast(1)
                                        for (i in 0 until bars) {
                                            val amp = peaks[(i * peaks.size / bars).coerceIn(0, peaks.lastIndex)].coerceIn(0.08f, 1f)
                                            val bh = amp * size.height * 0.9f
                                            drawLine(
                                                color = swatch.copy(alpha = 0.85f),
                                                start = Offset(i * step + step * 0.5f, midY - bh / 2f),
                                                end = Offset(i * step + step * 0.5f, midY + bh / 2f),
                                                strokeWidth = maxOf(1.2f, step * 0.6f)
                                            )
                                        }
                                    }
                                }
                                val isPlayingThis = playingAudioId == asset.id
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(if (isPlayingThis) PrTheme.BlueBright else Color(0xCC000000))
                                        .border(0.75.dp, Color(0xAAFFFFFF), CircleShape)
                                        .clickable { toggleAudioPreview(asset) }
                                ) {
                                    Text(
                                        if (isPlayingThis) "■" else "▶",
                                        color = Color.White,
                                        fontSize = if (isPlayingThis) 9.sp else 10.sp
                                    )
                                }
                            }
                            Text(
                                if (asset.kind == AssetKind.IMAGE && com.editpro.media.AnimatedGifCache.isGifPath(asset.localPath ?: asset.name)) "GIF"
                                else asset.kind.name.take(3),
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
                            // Immediate drag grip (instant mouse/trackpad or thumb drag to timeline)
                            var gripCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(2.dp)
                                    .onGloballyPositioned { gripCoords = it }
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color(0x99000000))
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .pointerInput(asset.id) {
                                        detectDragGestures(
                                            onDragStart = { p ->
                                                gripCoords?.localToRoot(p)?.let { onAssetDragStart(asset, it) }
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                gripCoords?.localToRoot(change.position)?.let(onAssetDragMove)
                                            },
                                            onDragEnd = { onAssetDragEnd() },
                                            onDragCancel = { onAssetDragCancel() }
                                        )
                                    }
                                    .padding(horizontal = 3.dp, vertical = 1.dp)
                            ) {
                                Text("⋮⋮", color = Color(0xCCFFFFFF), fontSize = 8.sp)
                            }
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
                    BinAssetContextMenu(
                        expanded = contextMenuAssetId == asset.id,
                        asset = asset,
                        isPlayingAudio = playingAudioId == asset.id,
                        onDismiss = { contextMenuAssetId = null },
                        onAddToTimeline = { onAddToTimeline(asset) },
                        onToggleAudioPreview = { toggleAudioPreview(asset) },
                        onRename = { renameTarget = asset },
                        onDuplicate = { vm.duplicateAsset(asset.id) },
                        onDelete = {
                            if (playingAudioId == asset.id) stopAudioPreview()
                            vm.deleteAsset(asset.id)
                        }
                    )
                    }
                }
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(filtered, key = { it.id }) { asset ->
                    val swatch = assetBadgeColor(asset)
                    var rowCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    var gripCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    Box {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { rowCoords = it }
                            .clip(RoundedCornerShape(PrTheme.RadiusControl))
                            .background(PrTheme.BgPanelElevated)
                            .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
                            .pointerInput(asset.id) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                            event.changes.forEach { it.consume() }
                                            contextMenuAssetId = asset.id
                                        }
                                    }
                                }
                            }
                            .clickable { onAddToTimeline(asset) }
                            .pointerInput(asset.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { p ->
                                        rowCoords?.localToRoot(p)?.let { onAssetDragStart(asset, it) }
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        rowCoords?.localToRoot(change.position)?.let(onAssetDragMove)
                                    },
                                    onDragEnd = { onAssetDragEnd() },
                                    onDragCancel = { onAssetDragCancel() }
                                )
                            }
                            .padding(horizontal = 6.dp, vertical = 5.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .onGloballyPositioned { gripCoords = it }
                                .pointerHoverIcon(PointerIcon.Hand)
                                .pointerInput(asset.id) {
                                    detectDragGestures(
                                        onDragStart = { p ->
                                            gripCoords?.localToRoot(p)?.let { onAssetDragStart(asset, it) }
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            gripCoords?.localToRoot(change.position)?.let(onAssetDragMove)
                                        },
                                        onDragEnd = { onAssetDragEnd() },
                                        onDragCancel = { onAssetDragCancel() }
                                    )
                                }
                                .padding(end = 4.dp)
                        ) {
                            Text("⋮⋮", color = PrTheme.TextDim, fontSize = 9.5.sp)
                        }
                        if (asset.kind == AssetKind.VIDEO || asset.kind == AssetKind.IMAGE) {
                            val thumbPath = asset.filmstripPaths.firstOrNull()
                                ?: asset.localPath?.takeIf { asset.kind == AssetKind.IMAGE }
                            Box(
                                modifier = Modifier
                                    .size(28.dp, 18.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(swatch.copy(alpha = 0.25f))
                            ) {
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
                                            contentDescription = asset.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            }
                        } else if (asset.kind == AssetKind.AUDIO) {
                            val isPlayingThis = playingAudioId == asset.id
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(if (isPlayingThis) PrTheme.BlueBright else swatch.copy(alpha = 0.28f))
                                    .border(0.75.dp, swatch, CircleShape)
                                    .clickable { toggleAudioPreview(asset) }
                            ) {
                                Text(
                                    if (isPlayingThis) "■" else "▶",
                                    color = Color.White,
                                    fontSize = 8.sp
                                )
                            }
                        } else {
                            Box(Modifier.size(7.dp).clip(RoundedCornerShape(1.dp)).background(swatch))
                        }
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
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "⋯",
                            color = PrTheme.TextMuted,
                            fontSize = 11.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .clickable { contextMenuAssetId = asset.id }
                                .padding(horizontal = 3.dp)
                        )
                    }
                    BinAssetContextMenu(
                        expanded = contextMenuAssetId == asset.id,
                        asset = asset,
                        isPlayingAudio = playingAudioId == asset.id,
                        onDismiss = { contextMenuAssetId = null },
                        onAddToTimeline = { onAddToTimeline(asset) },
                        onToggleAudioPreview = { toggleAudioPreview(asset) },
                        onRename = { renameTarget = asset },
                        onDuplicate = { vm.duplicateAsset(asset.id) },
                        onDelete = {
                            if (playingAudioId == asset.id) stopAudioPreview()
                            vm.deleteAsset(asset.id)
                        }
                    )
                    }
                }
            }
        }
    }

    val renaming = renameTarget
    if (renaming != null) {
        var draft by remember(renaming.id) { mutableStateOf(renaming.name) }
        val currentOnTextFocus by rememberUpdatedState(onTextFocusChanged)
        var fieldFocused by remember(renaming.id) { mutableStateOf(false) }
        DisposableEffect(renaming.id) {
            onDispose { if (fieldFocused) currentOnTextFocus(false) }
        }
        Dialog(onDismissRequest = { renameTarget = null }) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(PrTheme.BgPanel)
                    .border(PrTheme.Hairline, PrTheme.BorderStrong, RoundedCornerShape(8.dp))
                    .padding(14.dp)
            ) {
                Text("Rename material", color = PrTheme.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(PrTheme.RadiusControl))
                        .background(PrTheme.BgInput)
                        .border(PrTheme.Hairline, PrTheme.BorderFocus, RoundedCornerShape(PrTheme.RadiusControl))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        singleLine = true,
                        textStyle = TextStyle(color = PrTheme.TextPrimary, fontSize = 11.sp),
                        cursorBrush = SolidColor(PrTheme.BlueBright),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged {
                                fieldFocused = it.isFocused
                                currentOnTextFocus(it.isFocused)
                            }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
                    PrCompactButton("Cancel", onClick = { renameTarget = null })
                    PrCompactButton("Save", accent = true, onClick = {
                        vm.renameAsset(renaming.id, draft)
                        renameTarget = null
                    })
                }
            }
        }
    }
}

@Composable
private fun BinAssetContextMenu(
    expanded: Boolean,
    asset: MediaAsset,
    isPlayingAudio: Boolean,
    onDismiss: () -> Unit,
    onAddToTimeline: () -> Unit,
    onToggleAudioPreview: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    PrSquircleMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        cornerRadius = 12.dp
    ) {
        PrSquircleMenuItem("Add to Timeline") {
            onDismiss()
            onAddToTimeline()
        }
        if (asset.kind == AssetKind.AUDIO) {
            PrSquircleMenuItem(if (isPlayingAudio) "Stop Preview" else "Preview Audio") {
                onDismiss()
                onToggleAudioPreview()
            }
        }
        PrSquircleMenuDivider()
        PrSquircleMenuItem("Rename") {
            onDismiss()
            onRename()
        }
        PrSquircleMenuItem("Duplicate") {
            onDismiss()
            onDuplicate()
        }
        PrSquircleMenuDivider()
        PrSquircleMenuItem("Delete", tint = PrTheme.Danger) {
            onDismiss()
            onDelete()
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
                "No clip",
                color = PrTheme.TextMuted,
                fontSize = 10.5.sp
            )
        }
        return
    }

    val density = LocalDensity.current
    val dur = max(0.1, TimelineEngine.clipDuration(clip, state.assetsById))
    val localT = (state.playheadSec - clip.startAt).coerceIn(0.0, dur)
    val hasKf = clip.keyframes.isNotEmpty()
    val atKeyframe = clip.keyframes.any { abs(it.time - localT) <= PremiereEditOps.KEYFRAME_SNAP_TOLERANCE_SEC }
    val anim = TimelineEngine.animatedProps(clip, localT)
    val fps = state.exportSettings.fps

    var draggingKfIndex by remember(clip.id) { mutableStateOf<Int?>(null) }
    var draggedKfTime by remember(clip.id) { mutableDoubleStateOf(0.0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Clip header + keyframe bar
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            val fxColor = when (PremiereEditOps.fxBadgeState(clip)) {
                PremiereEditOps.FxBadgeState.COLOR_OR_FX -> PrTheme.FxBadgeActive
                PremiereEditOps.FxBadgeState.MOTION_ONLY -> PrTheme.Warning
                PremiereEditOps.FxBadgeState.NONE -> PrTheme.TextDim
            }
            Text("fx", color = fxColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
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
            if (clip.track.isVisual) {
                val isAdj = clip.id in state.adjustmentClipIds
                PrToggleChip("ADJ", isAdj, activeColor = PrTheme.PurpleAdj) {
                    vm.toggleAdjustmentOnSelected()
                }
                Spacer(Modifier.width(4.dp))
            }
            if (hasKf) {
                Text(
                    "Clear",
                    color = PrTheme.Danger,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(PrTheme.RadiusPill))
                        .background(PrTheme.Danger.copy(alpha = 0.14f))
                        .border(PrTheme.Hairline, PrTheme.Danger.copy(alpha = 0.35f), RoundedCornerShape(PrTheme.RadiusPill))
                        .clickable { vm.clearAllKeyframes() }
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
                Spacer(Modifier.width(4.dp))
            }
            // Premiere keyframe nav: ◀ ◆ ▶ (filled blue when playhead is on a keyframe)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                PrIconTap(PrIcon.STEP_BACK, tint = if (hasKf) PrTheme.TextSecondary else PrTheme.TextDim, size = 10.dp) {
                    vm.jumpKeyframe(-1)
                }
                PrIconTap(
                    if (atKeyframe) PrIcon.KEYFRAME else PrIcon.KEYFRAME_EMPTY,
                    tint = when {
                        atKeyframe -> PrTheme.BlueTimecode
                        hasKf -> PrTheme.BlueBright.copy(alpha = 0.85f)
                        else -> PrTheme.TextMuted
                    },
                    size = 11.dp
                ) { vm.toggleKeyframeAtPlayhead() }
                PrIconTap(PrIcon.STEP_FWD, tint = if (hasKf) PrTheme.TextSecondary else PrTheme.TextDim, size = 10.dp) {
                    vm.jumpKeyframe(1)
                }
            }
            Spacer(Modifier.width(4.dp))
            PrIconTap(PrIcon.RESET, tint = PrTheme.TextMuted, size = 11.dp) { vm.resetClipTransform() }
        }

        // Mini keyframe timeline lane (draggable diamonds with post-sort index tracking + tooltip)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .clip(RoundedCornerShape(PrTheme.RadiusControl))
                .background(PrTheme.BgPanelDeep)
                .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
                .pointerInput(clip.id, dur) {
                    val hitRadiusPx = with(density) { 12.dp.toPx() }
                    detectTapGestures { pos ->
                        val w = size.width.coerceAtLeast(1).toFloat()
                        val latest = vm.ui.value.selectedClip ?: return@detectTapGestures
                        val hit = latest.keyframes.withIndex().minByOrNull { (_, kf) ->
                            abs(((kf.time / dur) * w).toFloat().coerceIn(5f, w - 5f) - pos.x)
                        }?.takeIf { (_, kf) ->
                            abs(((kf.time / dur) * w).toFloat().coerceIn(5f, w - 5f) - pos.x) <= hitRadiusPx
                        }
                        if (hit != null) vm.selectKeyframe(clip.id, "motion", hit.index)
                        else vm.seek(clip.startAt + (pos.x / w).coerceIn(0f, 1f) * dur)
                    }
                }
                .pointerInput(clip.id, dur) {
                    val hitRadiusPx = with(density) { 12.dp.toPx() }
                    detectDragGestures(
                        onDragStart = { pos ->
                            val w = size.width.coerceAtLeast(1).toFloat()
                            val latestClip = vm.ui.value.selectedClip
                            val hitIdx = latestClip?.keyframes?.withIndex()?.minByOrNull { (_, kf) ->
                                val kx = ((kf.time / dur) * w).toFloat().coerceIn(5f, w - 5f)
                                abs(kx - pos.x)
                            }?.takeIf { (_, kf) ->
                                val kx = ((kf.time / dur) * w).toFloat().coerceIn(5f, w - 5f)
                                abs(kx - pos.x) <= hitRadiusPx
                            }?.index

                            if (hitIdx != null) {
                                vm.snap()
                                draggingKfIndex = hitIdx
                                draggedKfTime = latestClip.keyframes[hitIdx].time
                                vm.selectKeyframe(clip.id, "motion", hitIdx)
                            } else {
                                draggingKfIndex = null
                                val frac = (pos.x / w).coerceIn(0f, 1f)
                                vm.seek(clip.startAt + frac * dur)
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val w = size.width.coerceAtLeast(1).toFloat()
                            val frac = (change.position.x / w).coerceIn(0f, 1f)
                            val newLocalT = frac * dur
                            val activeIdx = draggingKfIndex
                            val latestClip = vm.ui.value.selectedClip
                            if (activeIdx != null && latestClip != null && activeIdx in latestClip.keyframes.indices) {
                                val (_, nextIdx) = PremiereEditOps.retimeKeyframe(
                                    latestClip, activeIdx, newLocalT, vm.ui.value.assetsById
                                )
                                vm.retimeKeyframe(activeIdx, newLocalT)
                                draggingKfIndex = nextIdx
                                draggedKfTime = newLocalT
                            } else {
                                vm.seek(clip.startAt + newLocalT)
                            }
                        },
                        onDragEnd = { draggingKfIndex = null },
                        onDragCancel = { draggingKfIndex = null }
                    )
                }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                // Subtle center guide
                drawLine(PrTheme.BorderHairline, Offset(0f, h / 2f), Offset(w, h / 2f), strokeWidth = 1f)
                // Playhead marker
                val phX = ((localT / dur) * w).toFloat().coerceIn(0f, w)
                drawLine(PrTheme.BlueBright, Offset(phX, 0f), Offset(phX, h), strokeWidth = 2f)
                // Keyframe diamonds
                clip.keyframes.forEachIndexed { idx, kf ->
                    val x = ((kf.time / dur) * w).toFloat().coerceIn(7f, w - 7f)
                    val cy = h / 2f
                    val isDragged = idx == draggingKfIndex
                    val isSelected = idx == state.selectedKeyframeIndex && state.selectedKeyframeKind == "motion"
                    val isCurrent = abs(kf.time - localT) <= PremiereEditOps.KEYFRAME_SNAP_TOLERANCE_SEC
                    val r = when {
                        isDragged -> 7.5f * density.density * 0.7f
                        isSelected -> 7f * density.density * 0.7f
                        isCurrent -> 6.2f * density.density * 0.7f
                        else -> 5.4f * density.density * 0.7f
                    }
                    val p = Path().apply {
                        moveTo(x, cy - r)
                        lineTo(x + r, cy)
                        lineTo(x, cy + r)
                        lineTo(x - r, cy)
                        close()
                    }
                    drawPath(p, if (isDragged) Color.White else PrTheme.BlueTimecode)
                    if (isSelected || isDragged || isCurrent) {
                        drawPath(
                            p,
                            color = if (isSelected || isDragged) Color(0xFF3A3A3D) else Color(0xFF2B2B2E),
                            style = Stroke(width = if (isSelected || isDragged) 2.2f * density.density else 1.4f * density.density)
                        )
                    }
                }
            }
            if (draggingKfIndex != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 1.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xEE18181B))
                        .border(PrTheme.Hairline, PrTheme.BlueBright.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
                        .padding(horizontal = 4.dp, vertical = 0.5.dp)
                ) {
                    Text(
                        formatSmpte(draggedKfTime, fps).takeLast(8),
                        color = Color.White,
                        fontSize = 7.5.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
            Text(
                if (hasKf) "${clip.keyframes.size} kf · clip-wide" else "0 kf",
                color = PrTheme.TextDim,
                fontSize = 8.sp,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 5.dp)
            )
        }

        // Motion section (live animatedProps + auto-keyframe stopwatch + scrubbable hot-text)
        val toggleStopwatch = {
            vm.toggleKeyframeAtPlayhead()
        }
        PrAccordionSection(title = "Motion", defaultOpen = true, onReset = { vm.resetClipTransform() }) {
            PrStopwatchRow(
                label = "Scale",
                active = hasKf,
                onToggleStopwatch = toggleStopwatch,
                hotText = {
                    PrHotTextValue(
                        value = anim.scale.toFloat(),
                        range = 10f..300f,
                        defaultValue = 100f,
                        formatValue = { "${it.roundToInt()}%" },
                        onDragStart = { vm.snap() },
                        onValueChange = { v ->
                            val d = v.toDouble()
                            vm.updateAnimatedProperty({ it.copy(scale = d) }, { it.copy(scale = d) })
                        },
                        onTextFocusChanged = onTextFocusChanged
                    )
                }
            ) {
                PrSlimSlider(
                    value = anim.scale.toFloat(),
                    range = 10f..300f,
                    onValueChange = { v ->
                        val d = v.toDouble()
                        vm.updateAnimatedProperty({ it.copy(scale = d) }, { it.copy(scale = d) })
                    }
                )
            }
            PrStopwatchRow(
                label = "Position X",
                active = hasKf,
                onToggleStopwatch = toggleStopwatch,
                hotText = {
                    PrHotTextValue(
                        value = anim.x.toFloat(),
                        range = -100f..100f,
                        defaultValue = 0f,
                        formatValue = { "${it.roundToInt()}" },
                        onDragStart = { vm.snap() },
                        onValueChange = { v ->
                            val d = v.toDouble()
                            vm.updateAnimatedProperty({ it.copy(x = d) }, { it.copy(x = d) })
                        },
                        onTextFocusChanged = onTextFocusChanged
                    )
                }
            ) {
                PrSlimSlider(
                    value = anim.x.toFloat(),
                    range = -100f..100f,
                    onValueChange = { v ->
                        val d = v.toDouble()
                        vm.updateAnimatedProperty({ it.copy(x = d) }, { it.copy(x = d) })
                    }
                )
            }
            PrStopwatchRow(
                label = "Position Y",
                active = hasKf,
                onToggleStopwatch = toggleStopwatch,
                hotText = {
                    PrHotTextValue(
                        value = anim.y.toFloat(),
                        range = -100f..100f,
                        defaultValue = 0f,
                        formatValue = { "${it.roundToInt()}" },
                        onDragStart = { vm.snap() },
                        onValueChange = { v ->
                            val d = v.toDouble()
                            vm.updateAnimatedProperty({ it.copy(y = d) }, { it.copy(y = d) })
                        },
                        onTextFocusChanged = onTextFocusChanged
                    )
                }
            ) {
                PrSlimSlider(
                    value = anim.y.toFloat(),
                    range = -100f..100f,
                    onValueChange = { v ->
                        val d = v.toDouble()
                        vm.updateAnimatedProperty({ it.copy(y = d) }, { it.copy(y = d) })
                    }
                )
            }
            PrStopwatchRow(
                label = "Rotation",
                active = hasKf,
                onToggleStopwatch = toggleStopwatch,
                hotText = {
                    PrHotTextValue(
                        value = anim.rotation.toFloat(),
                        range = -180f..180f,
                        defaultValue = 0f,
                        formatValue = { "${it.roundToInt()}°" },
                        onDragStart = { vm.snap() },
                        onValueChange = { v ->
                            val d = v.toDouble()
                            vm.updateAnimatedProperty({ it.copy(rotation = d) }, { it.copy(rotation = d) })
                        },
                        onTextFocusChanged = onTextFocusChanged
                    )
                }
            ) {
                PrSlimSlider(
                    value = anim.rotation.toFloat(),
                    range = -180f..180f,
                    onValueChange = { v ->
                        val d = v.toDouble()
                        vm.updateAnimatedProperty({ it.copy(rotation = d) }, { it.copy(rotation = d) })
                    }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(top = 2.dp)) {
                PrToggleChip("Flip H", clip.flipH) { vm.snap(); vm.updateSelected { it.copy(flipH = !it.flipH) } }
                PrToggleChip("Flip V", clip.flipV) { vm.snap(); vm.updateSelected { it.copy(flipV = !it.flipV) } }
            }
        }

        // Simple Crop (non-destructive GPU/CPU edge crop)
        if (clip.track.isVisual) {
            val hasCrop = clip.cropLeft > 0.0 || clip.cropTop > 0.0 || clip.cropRight > 0.0 || clip.cropBottom > 0.0
            PrAccordionSection(title = "Crop", defaultOpen = hasCrop) {
                PrParamRow(
                    label = "Left",
                    hotText = {
                        PrHotTextValue(
                            value = clip.cropLeft.toFloat(),
                            range = 0f..49f,
                            defaultValue = 0f,
                            formatValue = { "${it.roundToInt()}%" },
                            onDragStart = { vm.snap() },
                            onValueChange = { v ->
                                val c = TimelineEngine.clampCrop(v.toDouble(), clip.cropTop, clip.cropRight, clip.cropBottom)
                                vm.updateSelected { it.copy(cropLeft = c[0], cropRight = c[2]) }
                            },
                            onTextFocusChanged = onTextFocusChanged
                        )
                    }
                ) {
                    PrSlimSlider(clip.cropLeft.toFloat(), 0f..49f) { v ->
                        val c = TimelineEngine.clampCrop(v.toDouble(), clip.cropTop, clip.cropRight, clip.cropBottom)
                        vm.updateSelected { it.copy(cropLeft = c[0], cropRight = c[2]) }
                    }
                }
                PrParamRow(
                    label = "Top",
                    hotText = {
                        PrHotTextValue(
                            value = clip.cropTop.toFloat(),
                            range = 0f..49f,
                            defaultValue = 0f,
                            formatValue = { "${it.roundToInt()}%" },
                            onDragStart = { vm.snap() },
                            onValueChange = { v ->
                                val c = TimelineEngine.clampCrop(clip.cropLeft, v.toDouble(), clip.cropRight, clip.cropBottom)
                                vm.updateSelected { it.copy(cropTop = c[1], cropBottom = c[3]) }
                            },
                            onTextFocusChanged = onTextFocusChanged
                        )
                    }
                ) {
                    PrSlimSlider(clip.cropTop.toFloat(), 0f..49f) { v ->
                        val c = TimelineEngine.clampCrop(clip.cropLeft, v.toDouble(), clip.cropRight, clip.cropBottom)
                        vm.updateSelected { it.copy(cropTop = c[1], cropBottom = c[3]) }
                    }
                }
                PrParamRow(
                    label = "Right",
                    hotText = {
                        PrHotTextValue(
                            value = clip.cropRight.toFloat(),
                            range = 0f..49f,
                            defaultValue = 0f,
                            formatValue = { "${it.roundToInt()}%" },
                            onDragStart = { vm.snap() },
                            onValueChange = { v ->
                                val c = TimelineEngine.clampCrop(clip.cropLeft, clip.cropTop, v.toDouble(), clip.cropBottom)
                                vm.updateSelected { it.copy(cropLeft = c[0], cropRight = c[2]) }
                            },
                            onTextFocusChanged = onTextFocusChanged
                        )
                    }
                ) {
                    PrSlimSlider(clip.cropRight.toFloat(), 0f..49f) { v ->
                        val c = TimelineEngine.clampCrop(clip.cropLeft, clip.cropTop, v.toDouble(), clip.cropBottom)
                        vm.updateSelected { it.copy(cropLeft = c[0], cropRight = c[2]) }
                    }
                }
                PrParamRow(
                    label = "Bottom",
                    hotText = {
                        PrHotTextValue(
                            value = clip.cropBottom.toFloat(),
                            range = 0f..49f,
                            defaultValue = 0f,
                            formatValue = { "${it.roundToInt()}%" },
                            onDragStart = { vm.snap() },
                            onValueChange = { v ->
                                val c = TimelineEngine.clampCrop(clip.cropLeft, clip.cropTop, clip.cropRight, v.toDouble())
                                vm.updateSelected { it.copy(cropTop = c[1], cropBottom = c[3]) }
                            },
                            onTextFocusChanged = onTextFocusChanged
                        )
                    }
                ) {
                    PrSlimSlider(clip.cropBottom.toFloat(), 0f..49f) { v ->
                        val c = TimelineEngine.clampCrop(clip.cropLeft, clip.cropTop, clip.cropRight, v.toDouble())
                        vm.updateSelected { it.copy(cropTop = c[1], cropBottom = c[3]) }
                    }
                }
                if (hasCrop) {
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
                        PrCompactButton("Reset Crop", onClick = { vm.resetClipCrop() })
                    }
                }
            }
        }

        // Keyframe Curve Editor (Easing presets + interactive Bezier handles + clipboard/batch)
        PrAccordionSection(title = "Keyframe Curve & Easing", defaultOpen = hasKf) {
            PrKeyframeCurveEditor(
                clip = clip,
                localTimeSec = localT,
                hasClipboard = state.clipboardKeyframes.isNotEmpty(),
                onApplyEasing = { vm.applyEasingPreset(it) },
                onUpdateBezier = { x1, y1, x2, y2 -> vm.updateBezierHandles(x1, y1, x2, y2) },
                onCopyKeyframes = { vm.copySelectedKeyframes() },
                onPasteKeyframes = { vm.pasteKeyframesAtPlayhead() },
                onClearKeyframes = { vm.clearAllKeyframes() },
                onApplyToTrack = { vm.batchApplyPresetToTrack() },
                onStepPrev = { vm.jumpKeyframe(-1) },
                onStepNext = { vm.jumpKeyframe(1) },
                onToggleAtPlayhead = { vm.toggleKeyframeAtPlayhead() },
                onDeleteAtIndex = { vm.deleteSelectedKeyframeAt(it) }
            )
        }

        // Opacity & Time
        PrAccordionSection(title = "Opacity & Speed", defaultOpen = true) {
            PrStopwatchRow(
                label = "Opacity",
                active = hasKf,
                onToggleStopwatch = toggleStopwatch,
                hotText = {
                    PrHotTextValue(
                        value = anim.opacity.toFloat(),
                        range = 0f..100f,
                        defaultValue = 100f,
                        formatValue = { "${it.roundToInt()}%" },
                        onDragStart = { vm.snap() },
                        onValueChange = { v ->
                            val d = v.toDouble()
                            vm.updateAnimatedProperty({ it.copy(opacity = d) }, { it.copy(opacity = d) })
                        },
                        onTextFocusChanged = onTextFocusChanged
                    )
                }
            ) {
                PrSlimSlider(
                    value = anim.opacity.toFloat(),
                    range = 0f..100f,
                    onValueChange = { v ->
                        val d = v.toDouble()
                        vm.updateAnimatedProperty({ it.copy(opacity = d) }, { it.copy(opacity = d) })
                    }
                )
            }
            PrParamRow(
                label = "Speed",
                hotText = {
                    PrHotTextValue(
                        value = clip.speed.toFloat(),
                        range = 0.25f..4f,
                        defaultValue = 1f,
                        formatValue = { "%.2fx".format(it) },
                        rawValue = { "%.2f".format(it) },
                        sensitivity = 0.015f,
                        onDragStart = { vm.snap() },
                        onValueChange = { v -> vm.updateSelected { it.copy(speed = v.toDouble()) } },
                        onTextFocusChanged = onTextFocusChanged
                    )
                }
            ) {
                PrSlimSlider(clip.speed.toFloat(), 0.25f..4f) { v -> vm.updateSelected { it.copy(speed = v.toDouble()) } }
            }
        }

        // Text properties (only when Text clip selected)
        if (clip.track == TimelineTrack.TEXT) {
            val styleMeta = state.textStyleByClipId[clip.id] ?: com.editpro.project.TextStyleMeta()
            val templateItems = remember {
                com.editpro.graphics.TitleTemplates.all.map {
                    TitleTemplateItem(id = it.id, label = it.label, category = it.category)
                }
            }
            PrAccordionSection(title = "Essential Graphics · Text", defaultOpen = true) {
                PrTitleTemplateStrip(
                    templates = templateItems,
                    selectedTemplateId = styleMeta.templateId,
                    onPickTemplate = { vm.applyTitleTemplate(it) }
                )
                val titleFocusRequester = remember { FocusRequester() }
                val titleFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
                val titleKeyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
                val currentTitleOnFocus by rememberUpdatedState(onTextFocusChanged)
                var titleFocused by remember(clip.id) { mutableStateOf(false) }
                var textFieldValue by remember(clip.id) {
                    mutableStateOf(TextFieldValue(text = clip.text, selection = TextRange(clip.text.length)))
                }
                fun doneTitleEditing() {
                    titleFocused = false
                    currentTitleOnFocus(false)
                    titleFocusManager.clearFocus(force = true)
                    titleKeyboard?.hide()
                }
                DisposableEffect(clip.id) {
                    onDispose {
                        if (titleFocused) {
                            titleFocused = false
                            currentTitleOnFocus(false)
                        }
                    }
                }
                // Keep TextFieldValue synced if clip.text changes externally (e.g. template pick / undo)
                LaunchedEffect(clip.id, clip.text) {
                    if (textFieldValue.text != clip.text) {
                        textFieldValue = textFieldValue.copy(
                            text = clip.text,
                            selection = TextRange(0, clip.text.length)
                        )
                    }
                }
                // Auto-focus and select the default title word whenever a new text clip is created
                LaunchedEffect(state.textEditRequestToken, clip.id) {
                    if (state.textEditRequestToken > 0 && state.selectedClipId == clip.id) {
                        textFieldValue = TextFieldValue(
                            text = clip.text,
                            selection = TextRange(0, clip.text.length)
                        )
                        kotlinx.coroutines.delay(16)
                        runCatching { titleFocusRequester.requestFocus() }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(PrTheme.RadiusControl))
                        .background(PrTheme.BgInput)
                        .border(
                            PrTheme.Hairline,
                            if (titleFocused) PrTheme.BlueBright else PrTheme.BorderHairline,
                            RoundedCornerShape(PrTheme.RadiusControl)
                        )
                        .padding(6.dp)
                ) {
                    BasicTextField(
                        value = textFieldValue,
                        onValueChange = { next ->
                            textFieldValue = next
                            val txt = next.text
                            if (txt != clip.text) {
                                vm.updateSelected { it.copy(text = txt, label = txt.ifBlank { "Title" }) }
                            }
                        },
                        textStyle = TextStyle(color = PrTheme.TextPrimary, fontSize = 11.sp),
                        cursorBrush = SolidColor(PrTheme.BlueBright),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(titleFocusRequester)
                            .onFocusChanged {
                                titleFocused = it.isFocused
                                currentTitleOnFocus(it.isFocused)
                            }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown &&
                                    isFinishTextEditKey(
                                        key = when (ev.key) {
                                            Key.Enter, Key.NumPadEnter -> "enter"
                                            Key.Escape -> "escape"
                                            else -> ""
                                        },
                                        shift = ev.isShiftPressed,
                                        ctrl = ev.isCtrlPressed || ev.isMetaPressed,
                                        alt = ev.isAltPressed
                                    )
                                ) {
                                    doneTitleEditing()
                                    true
                                } else {
                                    false
                                }
                            }
                    )
                }
                if (titleFocused) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        PrCompactButton(label = "Done (⇧↵)", accent = true, onClick = { doneTitleEditing() })
                    }
                }
                PrParamRow(
                    label = "Size",
                    hotText = {
                        PrHotTextValue(
                            value = clip.fontSize.toFloat(),
                            range = 14f..120f,
                            defaultValue = 42f,
                            formatValue = { "${it.roundToInt()}px" },
                            onDragStart = { vm.snap() },
                            onValueChange = { v -> vm.updateSelected { it.copy(fontSize = v.roundToInt()) } },
                            onTextFocusChanged = onTextFocusChanged
                        )
                    }
                ) {
                    PrSlimSlider(clip.fontSize.toFloat(), 14f..120f) { v -> vm.updateSelected { it.copy(fontSize = v.roundToInt()) } }
                }

                PrTextStyleControls(
                    textColor = clip.textColor,
                    strokeColor = clip.strokeColor,
                    strokeWidth = clip.strokeWidth,
                    shadowEnabled = styleMeta.shadow,
                    textAlign = clip.textAlign,
                    verticalPosition = clip.verticalPosition,
                    fontWeight = clip.fontWeight,
                    bgEnabled = !styleMeta.bgHex.isNullOrBlank(),
                    bgColor = styleMeta.bgHex ?: "#000000",
                    bgAlpha = styleMeta.bgAlpha,
                    bgRadiusDp = styleMeta.bgRadiusDp,
                    animIn = styleMeta.animIn ?: "none",
                    onTextColorChange = { hex -> vm.updateSelected { it.copy(textColor = hex) } },
                    onStrokeColorChange = { hex -> vm.updateSelected { it.copy(strokeColor = hex) } },
                    onStrokeWidthChange = { w -> vm.updateSelected { it.copy(strokeWidth = w) } },
                    onShadowToggle = { en -> vm.updateTextStyle(clip.id) { it.copy(shadow = en) } },
                    onTextAlignChange = { align -> vm.updateSelected { it.copy(textAlign = align) } },
                    onVerticalPositionChange = { vp -> vm.updateSelected { it.copy(verticalPosition = vp) } },
                    onFontWeightChange = { wt -> vm.updateSelected { it.copy(fontWeight = wt) } },
                    onBgToggle = { en ->
                        vm.updateTextStyle(clip.id) {
                            it.copy(bgHex = if (en) (it.bgHex ?: "#000000") else null)
                        }
                    },
                    onBgColorChange = { hex -> vm.updateTextStyle(clip.id) { it.copy(bgHex = hex) } },
                    onBgAlphaChange = { a -> vm.updateTextStyle(clip.id) { it.copy(bgAlpha = a) } },
                    onBgRadiusChange = { r -> vm.updateTextStyle(clip.id) { it.copy(bgRadiusDp = r) } },
                    onAnimInChange = { animId ->
                        vm.updateTextStyle(clip.id) { it.copy(animIn = if (animId == "none") null else animId) }
                    }
                )

                val fontPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri -> if (uri != null) vm.importFontFromUri(uri) }
                val activeFontId = state.fontIdByClipId[clip.id] ?: "default"
                val allFonts = remember(state.customFonts) {
                    com.editpro.fonts.EditorFontLibrary.builtIn + state.customFonts
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                ) {
                    Text("Font", color = PrTheme.TextMuted, fontSize = 9.5.sp, modifier = Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(PrTheme.BgControl)
                            .border(0.75.dp, PrTheme.BorderStrong, RoundedCornerShape(3.dp))
                            .clickable {
                                fontPicker.launch(
                                    arrayOf("font/*", "application/x-font-ttf", "application/font-sfnt", "*/*")
                                )
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("+ Font", color = PrTheme.TextPrimary, fontSize = 9.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().horizontalWheelScroll(rememberScrollState()).padding(vertical = 2.dp)
                ) {
                    allFonts.forEach { font ->
                        val selected = activeFontId == font.id
                        val family = remember(font.id, state.customFonts) {
                            com.editpro.fonts.EditorFontLibrary.composeFontFamily(font.id, state.customFonts)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (selected) PrTheme.BlueSoft else PrTheme.BgControl)
                                    .border(
                                        0.75.dp,
                                        if (selected) PrTheme.BlueBright else PrTheme.BorderSubtle,
                                        RoundedCornerShape(3.dp)
                                    )
                                    .clickable { vm.setClipFont(clip.id, font.id) }
                                    .padding(horizontal = 7.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = font.label,
                                    color = if (selected) Color.White else PrTheme.TextPrimary,
                                    fontSize = 9.5.sp,
                                    fontFamily = family,
                                    maxLines = 1
                                )
                            }
                            if (font.isCustom) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(PrTheme.BgPanelDeep)
                                        .clickable { vm.deleteCustomFont(font.id) }
                                ) {
                                    Text("×", color = PrTheme.TextMuted, fontSize = 11.sp)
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
    val simpleTrs = state.simpleTransitions.filter { search.isBlank() || it.label.contains(search, true) }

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
                var fxSearchFocused by remember { mutableStateOf(false) }
                val currentFxOnFocus by rememberUpdatedState(onTextFocusChanged)
                DisposableEffect(Unit) {
                    onDispose {
                        if (fxSearchFocused) {
                            fxSearchFocused = false
                            currentFxOnFocus(false)
                        }
                    }
                }
                if (search.isEmpty()) Text("Filter effects & transitions…", color = PrTheme.TextDim, fontSize = 10.sp)
                BasicTextField(
                    value = search,
                    onValueChange = { search = it },
                    singleLine = true,
                    textStyle = TextStyle(color = PrTheme.TextPrimary, fontSize = 10.sp),
                    cursorBrush = SolidColor(PrTheme.BlueBright),
                    modifier = Modifier.fillMaxWidth().onFocusChanged {
                        fxSearchFocused = it.isFocused
                        currentFxOnFocus(it.isFocused)
                    }
                )
            }
        }

        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val presetPicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri -> if (uri != null) vm.importAssetFromUri(uri) }
            val presetMatches = state.keyframePresets.filter {
                search.isBlank() || it.label.contains(search, ignoreCase = true)
            }
            PrAccordionSection(title = "Keyframe Presets", defaultOpen = true) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        PrEffectListItem(
                            name = "None",
                            meta = "Clear",
                            active = state.selectedClip?.keyframes?.isEmpty() ?: true,
                            onClick = { vm.clearAllKeyframes() }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(PrTheme.BgControl)
                            .border(0.75.dp, PrTheme.BorderStrong, RoundedCornerShape(3.dp))
                            .clickable { presetPicker.launch(arrayOf("application/json", "*/*")) }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Text("+ Import", color = PrTheme.TextPrimary, fontSize = 9.sp, fontWeight = FontWeight.Medium)
                    }
                }
                presetMatches.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        pair.forEach { preset ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(PrTheme.BgControl)
                                        .border(0.75.dp, if (preset.isImported) PrTheme.BlueBright.copy(alpha = 0.6f) else PrTheme.BorderSubtle, RoundedCornerShape(3.dp))
                                        .clickable { vm.applyKeyframePreset(preset) }
                                        .padding(horizontal = 6.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        preset.label,
                                        color = PrTheme.TextPrimary,
                                        fontSize = 9.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (preset.isImported) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(PrTheme.BgPanelDeep)
                                            .clickable { vm.deleteImportedPreset(preset.id) }
                                    ) {
                                        Text("×", color = PrTheme.TextMuted, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }

            val selClip = state.selectedClip
            val selCount = state.effectiveSelectedClipIds.size
            val isOutEdge = state.activeTransitionEdge == "out"
            val activeClipTransitionId = selClip?.let { if (isOutEdge) it.transitionOut else it.transition }
                ?.takeIf { it.isNotBlank() && !it.equals("none", ignoreCase = true) }

            PrAccordionSection(title = "2D Transitions", defaultOpen = true) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)
                ) {
                    Text(
                        when {
                            selCount > 1 -> "$selCount clips"
                            selClip != null -> selClip.label
                            else -> "No clip"
                        },
                        color = PrTheme.TextMuted,
                        fontSize = 8.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    PrToggleChip("IN", active = !isOutEdge, activeColor = PrTheme.Blue) { vm.setTransitionEdge("in") }
                    PrToggleChip("OUT", active = isOutEdge, activeColor = PrTheme.Blue) { vm.setTransitionEdge("out") }
                }
                PrEffectListItem(
                    name = "None",
                    meta = "Cut",
                    active = activeClipTransitionId == null,
                    onClick = { vm.setSimpleTransition(null) }
                )
                simpleTrs.forEach { tr ->
                    val isImported = tr.id in state.importedTransitionIds
                    PrEffectListItem(
                        name = tr.label,
                        meta = "${tr.kind.name.lowercase()} · ${tr.durationSec}s",
                        active = activeClipTransitionId == tr.id,
                        onDelete = if (isImported) ({ vm.deleteImportedTransition(tr.id) }) else null,
                        onClick = { vm.setSimpleTransition(tr.id) }
                    )
                }
            }

            PrAccordionSection(title = "Local AI", defaultOpen = false) {
                var ambigLocalImport by remember { mutableStateOf<Pair<android.net.Uri, String>?>(null) }
                val localModelPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        vm.importAiModelFromUri(uri, explicitTask = null) { fileName ->
                            ambigLocalImport = uri to fileName
                        }
                    }
                }
                val aiDotColor = when (state.aiStatus.state) {
                    com.editpro.ai.AiRuntimeStatus.READY -> Color(0xFF22C55E)
                    com.editpro.ai.AiRuntimeStatus.LOADING -> Color(0xFFFACC15)
                    com.editpro.ai.AiRuntimeStatus.OFF -> Color(0xFFEF4444)
                }
                val aiStatusLabel = when {
                    !state.localAiEnabled -> "Off"
                    state.aiStatus.state == com.editpro.ai.AiRuntimeStatus.LOADING -> "Loading…"
                    state.aiStatus.state == com.editpro.ai.AiRuntimeStatus.READY -> "Ready"
                    !state.aiStatus.hasAnyModel -> "No models"
                    else -> "Off"
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(aiDotColor)
                        )
                        Text(
                            aiStatusLabel,
                            color = PrTheme.TextPrimary,
                            fontSize = 10.sp,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.aiStatus.hasAnyModel) {
                            PrCompactButton(
                                label = "Import",
                                onClick = { localModelPicker.launch(arrayOf("*/*")) }
                            )
                            PrCompactButton(
                                label = "Browse",
                                onClick = { vm.openAiModelBrowser() }
                            )
                        }
                        Switch(
                            checked = state.localAiEnabled,
                            onCheckedChange = { vm.setLocalAiEnabled(it) }
                        )
                    }
                    if (!state.aiStatus.hasAnyModel) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            PrCompactButton(
                                label = "Browse Models",
                                accent = true,
                                onClick = { vm.openAiModelBrowser() }
                            )
                            PrCompactButton(
                                label = "Import",
                                onClick = { localModelPicker.launch(arrayOf("*/*")) }
                            )
                        }
                    } else {
                        PrCompactButton("Transcribe to captions", onClick = { vm.aiTranscribeSelected() })
                        PrCompactButton("Denoise audio", onClick = { vm.aiDenoiseSelected() })
                        PrCompactButton("Remove background", onClick = { vm.aiRemoveBackgroundSelected() })
                        PrCompactButton("Centre on face", onClick = { vm.aiCenterOnFace() })
                    }
                }
                val ambig = ambigLocalImport
                if (ambig != null) {
                    val (ambigUri, ambigName) = ambig
                    Dialog(onDismissRequest = { ambigLocalImport = null }) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(PrTheme.BgPanel)
                                .border(PrTheme.Hairline, PrTheme.BorderStrong, RoundedCornerShape(8.dp))
                                .padding(14.dp)
                        ) {
                            Text("What is this model for?", color = PrTheme.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(ambigName, color = PrTheme.TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                com.editpro.ai.AiTask.entries.forEach { task ->
                                    PrCompactButton(task.label, onClick = {
                                        ambigLocalImport = null
                                        vm.importAiModelFromUri(ambigUri, explicitTask = task)
                                    })
                                }
                            }
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                PrCompactButton("Cancel", onClick = { ambigLocalImport = null })
                            }
                        }
                    }
                }
            }

            PrAccordionSection(title = "Video Looks", defaultOpen = true) {
                PrEffectListItem(
                    name = "None",
                    meta = "Bypass",
                    active = state.activeLookId == null,
                    onClick = { vm.setLook(null) }
                )
                looks.forEach { fx ->
                    val isImported = fx.id in state.importedEffectIds
                    PrEffectListItem(
                        name = fx.name,
                        meta = if (isImported) "Imported" else "Look",
                        active = state.activeLookId == fx.id,
                        onDelete = if (isImported) ({ vm.deleteImportedEffect(fx.id) }) else null,
                        onClick = { vm.setLook(fx.id) }
                    )
                }
            }

            PrAccordionSection(title = "3D Transitions", defaultOpen = false) {
                PrEffectListItem(
                    name = "None",
                    meta = "Cut",
                    active = activeClipTransitionId == null,
                    onClick = { vm.setTransition(null) }
                )
                transitions.forEach { fx ->
                    val isImported = fx.id in state.importedEffectIds
                    PrEffectListItem(
                        name = fx.name,
                        meta = "${fx.primitive?.name ?: "3D"} · ${fx.durationSec}s",
                        active = activeClipTransitionId == fx.id,
                        onDelete = if (isImported) ({ vm.deleteImportedEffect(fx.id) }) else null,
                        onClick = { vm.setTransition(fx.id) }
                    )
                }
            }

            PrAccordionSection(title = "Color Mattes & Layers", defaultOpen = false) {
                val solidColors = listOf(
                    "#09090B" to "Black",
                    "#FFFFFF" to "White",
                    "#1E293B" to "Slate",
                    "#6B7280" to "Gray",
                    "#EF4444" to "Red",
                    "#F97316" to "Orange",
                    "#EAB308" to "Yellow",
                    "#22C55E" to "Green",
                    "#06B6D4" to "Cyan",
                    "#2563EB" to "Blue",
                    "#9333EA" to "Purple",
                    "#EC4899" to "Pink"
                )
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.horizontalWheelScroll(rememberScrollState())
                    ) {
                        PrCompactButton("+ Adj Layer", accent = true, onClick = { vm.addAdjustmentLayer() })
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.fillMaxWidth().horizontalWheelScroll(rememberScrollState())
                    ) {
                        solidColors.forEach { (hex, label) ->
                            val swatchColor = runCatching { Color(android.graphics.Color.parseColor(hex)) }
                                .getOrDefault(PrTheme.Blue)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { onAddMatte(hex, label) }
                                    .padding(horizontal = 2.dp, vertical = 2.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(22.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(swatchColor)
                                        .border(PrTheme.Hairline, PrTheme.BorderStrong, RoundedCornerShape(4.dp))
                                )
                                Text(label, color = PrTheme.TextMuted, fontSize = 7.5.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }

            if (state.effectErrors.isNotEmpty()) {
                Text(
                    state.effectErrors.first(),
                    color = PrTheme.Warning,
                    fontSize = 9.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun PrEffectListItem(
    name: String,
    meta: String,
    active: Boolean,
    onDelete: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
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
        if (onDelete != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(PrTheme.BgPanelDeep)
                    .clickable(onClick = onDelete)
            ) {
                Text("×", color = PrTheme.TextMuted, fontSize = 11.sp)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Lumetri Color Panel (Matches Premiere Pro Screenshot!)
// ---------------------------------------------------------------------------

@Composable
fun PrLumetriPanel(
    state: EditorUiState,
    vm: EditorViewModel,
    scopesData: com.editpro.gpu.LumetriScopesMath.ScopeData = com.editpro.gpu.LumetriScopesMath.ScopeData.EMPTY,
    onTextFocusChanged: (Boolean) -> Unit = {}
) {
    val clip = state.selectedClip
    val dur = clip?.let { max(0.1, TimelineEngine.clipDuration(it, state.assetsById)) } ?: 0.1
    val localT = clip?.let { (state.playheadSec - it.startAt).coerceIn(0.0, dur) } ?: 0.0
    val filters = clip?.let { TimelineEngine.animatedProps(it, localT).filters } ?: ClipFilters()
    var lookMenuOpen by remember { mutableStateOf(false) }
    val looks = state.effects.filter { it.kind == EffectKind.LOOK }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Premiere Lumetri target chip + Compare + Scopes toggle
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(PrTheme.RadiusControl))
                .background(PrTheme.BgPanelElevated)
                .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
                .padding(horizontal = 7.dp, vertical = 4.dp)
        ) {
            Text(
                text = clip?.let { it.label } ?: "No clip",
                color = PrTheme.TextPrimary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            PrToggleChip("Cmp", state.compareEnabled) { vm.toggleCompare() }
            PrToggleChip("Scopes", state.scopesEnabled) { vm.toggleScopes() }
            PrIconTap(PrIcon.RESET, tint = PrTheme.TextMuted, size = 11.dp) {
                vm.resetClipColor()
                vm.setLook(null)
            }
        }

        if (state.scopesEnabled) {
            PrLumetriScopesCard(
                scopesData = scopesData,
                mode = state.scopesMode,
                onModeChange = { vm.setScopesMode(it) }
            )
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
                        .clip(RoundedCornerShape(PrTheme.RadiusControl))
                        .background(PrTheme.BgControl)
                        .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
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
                PrSquircleMenu(
                    expanded = lookMenuOpen,
                    onDismissRequest = { lookMenuOpen = false },
                    width = 190.dp,
                    cornerRadius = 14.dp
                ) {
                    PrSquircleMenuItem("None") {
                        vm.setLook(null)
                        lookMenuOpen = false
                    }
                    looks.forEach { look ->
                        PrSquircleMenuItem(look.name) {
                            vm.setLook(look.id)
                            lookMenuOpen = false
                        }
                    }
                }
            }
            if (clip != null) {
                PrLumetriParamRow("Sepia", filters.sepia.toFloat(), 0f..100f, 0f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(sepia = d)) }, { it.copy(filters = it.filters.copy(sepia = d)) })
                }
                PrLumetriParamRow("Invert", filters.invert.toFloat(), 0f..100f, 0f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(invert = d)) }, { it.copy(filters = it.filters.copy(invert = d)) })
                }
            }
        }

        // Basic Correction
        PrAccordionSection(title = "Basic Correction", defaultOpen = true, onReset = { vm.resetClipColor() }) {
            if (clip == null) {
                Text("No clip", color = PrTheme.TextDim, fontSize = 9.5.sp)
            } else {
                PrLumetriParamRow("Temperature", filters.temperature.toFloat(), -100f..100f, 0f, { "${it.roundToInt()}" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(temperature = d)) }, { it.copy(filters = it.filters.copy(temperature = d)) })
                }
                PrLumetriParamRow("Tint", filters.tint.toFloat(), -100f..100f, 0f, { "${it.roundToInt()}" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(tint = d)) }, { it.copy(filters = it.filters.copy(tint = d)) })
                }
                PrLumetriParamRow("Brightness", filters.brightness.toFloat(), 20f..200f, 100f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(brightness = d)) }, { it.copy(filters = it.filters.copy(brightness = d)) })
                }
                PrLumetriParamRow("Contrast", filters.contrast.toFloat(), 20f..200f, 100f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(contrast = d)) }, { it.copy(filters = it.filters.copy(contrast = d)) })
                }
                PrLumetriParamRow("Saturation", filters.saturation.toFloat(), 0f..220f, 100f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(saturation = d)) }, { it.copy(filters = it.filters.copy(saturation = d)) })
                }
            }
        }

        // 3-Way Color Wheels (wired directly to upgraded GLSL Lift/Gamma/Gain shader!)
        PrAccordionSection(title = "Color Wheels (Lift / Gamma / Gain)", defaultOpen = true) {
            if (clip == null) {
                Text("No clip", color = PrTheme.TextDim, fontSize = 9.5.sp)
            } else {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                ) {
                    PrColorWheel("Shadows", filters.liftR, filters.liftG, filters.liftB) { r, g, b ->
                        vm.updateAnimatedProperty(
                            { it.copy(filters = it.filters.copy(liftR = r, liftG = g, liftB = b)) },
                            { it.copy(filters = it.filters.copy(liftR = r, liftG = g, liftB = b)) }
                        )
                    }
                    PrColorWheel("Midtones", filters.gammaR, filters.gammaG, filters.gammaB) { r, g, b ->
                        vm.updateAnimatedProperty(
                            { it.copy(filters = it.filters.copy(gammaR = r, gammaG = g, gammaB = b)) },
                            { it.copy(filters = it.filters.copy(gammaR = r, gammaG = g, gammaB = b)) }
                        )
                    }
                    PrColorWheel("Highlights", filters.gainR, filters.gainG, filters.gainB) { r, g, b ->
                        vm.updateAnimatedProperty(
                            { it.copy(filters = it.filters.copy(gainR = r, gainG = g, gainB = b)) },
                            { it.copy(filters = it.filters.copy(gainR = r, gainG = g, gainB = b)) }
                        )
                    }
                }
            }
        }

        // Vignette
        PrAccordionSection(title = "Vignette", defaultOpen = false) {
            if (clip != null) {
                PrLumetriParamRow("Amount", filters.vignette.toFloat(), 0f..100f, 0f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(vignette = d)) }, { it.copy(filters = it.filters.copy(vignette = d)) })
                }
            }
        }

        // Film & Detail (GLSL ES 2.0 uniforms: uGrain, uSharpen, uHue)
        PrAccordionSection(title = "Film & Detail", defaultOpen = false) {
            if (clip != null) {
                PrLumetriParamRow("Grain", filters.grain.toFloat(), 0f..100f, 0f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(grain = d)) }, { it.copy(filters = it.filters.copy(grain = d)) })
                }
                PrLumetriParamRow("Sharpen", filters.sharpen.toFloat(), 0f..100f, 0f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(sharpen = d)) }, { it.copy(filters = it.filters.copy(sharpen = d)) })
                }
                PrLumetriParamRow("Hue", filters.hue.toFloat(), -180f..180f, 0f, { "${it.roundToInt()}°" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(hue = d)) }, { it.copy(filters = it.filters.copy(hue = d)) })
                }
            }
        }
    }
}

@Composable
private fun PrLumetriParamRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    defaultValue: Float,
    formatValue: (Float) -> String,
    vm: EditorViewModel,
    onTextFocusChanged: (Boolean) -> Unit,
    onChange: (Double) -> Unit
) {
    PrParamRow(
        label = label,
        hotText = {
            PrHotTextValue(
                value = value,
                range = range,
                defaultValue = defaultValue,
                formatValue = formatValue,
                onDragStart = { vm.snap() },
                onValueChange = { onChange(it.toDouble()) },
                onTextFocusChanged = onTextFocusChanged
            )
        }
    ) {
        PrSlimSlider(value, range) { onChange(it.toDouble()) }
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
fun PrAudioPanel(
    state: EditorUiState,
    vm: EditorViewModel,
    onOpenKeyframesPanel: () -> Unit = {}
) {
    val clip = state.selectedClip
    val playheadSec by vm.playhead.collectAsState()
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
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
                    Text(if (ts.muted) "Muted" else if (ts.solo) "Solo" else "Live", color = PrTheme.TextDim, fontSize = 9.sp)
                }
            }
        }

        if (clip != null) {
            val dur = max(0.1, TimelineEngine.clipDuration(clip, state.assetsById))
            val localT = (playheadSec - clip.startAt).coerceIn(0.0, dur)
            val volPct = (clip.volume * TimelineEngine.automationGain(clip, localT)).coerceIn(0.0, 200.0)
            val hasVolKf = clip.volumeKeyframes.isNotEmpty()
            val sortedVolPts = remember(clip.volumeKeyframes) { clip.volumeKeyframes.sortedBy { it.time } }

            PrAccordionSection(title = "Volume & Keyframes · ${clip.label}", defaultOpen = true) {
                PrVolumeKeyframeLane(
                    clip = clip,
                    dur = dur,
                    localT = localT,
                    selectedVolIdx = state.selectedVolumeKeyframeIndex.takeIf { state.selectedKeyframeKind == "volume" },
                    fps = state.exportSettings.fps,
                    vm = vm
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    PrCompactButton("◀", onClick = { vm.jumpVolumeKeyframe(-1) })
                    PrCompactButton(if (hasVolKf) "◆ KF" else "+ KF", accent = hasVolKf, onClick = { vm.toggleVolumeKeyframeAtPlayhead() })
                    PrCompactButton("▶", onClick = { vm.jumpVolumeKeyframe(1) })
                    if (hasVolKf) {
                        PrCompactButton("Clear", onClick = { vm.clearAllVolumeKeyframes() })
                    }
                    Spacer(Modifier.weight(1f))
                    PrCompactButton("Graph", onClick = onOpenKeyframesPanel)
                }
                PrStopwatchRow(
                    label = "Volume",
                    active = hasVolKf,
                    onToggleStopwatch = { vm.toggleVolumeKeyframeAtPlayhead() },
                    hotText = {
                        Text(
                            "${volPct.roundToInt()}%",
                            color = if (hasVolKf) PrTheme.ClipAudio1Wave else PrTheme.TextPrimary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                ) {
                    PrSlimSlider(volPct.toFloat(), 0f..200f) { v -> vm.updateAnimatedVolume(v.toDouble()) }
                }
                if (sortedVolPts.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth().horizontalWheelScroll(rememberScrollState())
                    ) {
                        sortedVolPts.forEachIndexed { idx, pt ->
                            val isSel = state.selectedKeyframeKind == "volume" && state.selectedVolumeKeyframeIndex == idx
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isSel) PrTheme.BgControl else PrTheme.BgPanelDeep)
                                    .border(
                                        if (isSel) 1.5.dp else 0.75.dp,
                                        if (isSel) Color(0xFF3A3A3D) else PrTheme.BorderHairline,
                                        RoundedCornerShape(4.dp)
                                    )
                                    .clickable { vm.selectKeyframe(clip.id, "volume", idx) }
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    "%.1fs · %d%%".format(pt.time, pt.value.roundToInt()),
                                    color = if (isSel) PrTheme.ClipAudio1Wave else PrTheme.TextPrimary,
                                    fontSize = 8.5.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    "×",
                                    color = PrTheme.TextMuted,
                                    fontSize = 9.sp,
                                    modifier = Modifier
                                        .clickable { vm.deleteVolumeKeyframeAt(idx) }
                                        .padding(start = 2.dp)
                                )
                            }
                        }
                    }
                }
                val panLabel = when {
                    clip.audioPan < -2.0 -> "L ${(-clip.audioPan).roundToInt()}"
                    clip.audioPan > 2.0 -> "R ${clip.audioPan.roundToInt()}"
                    else -> "Center"
                }
                PrParamRow("Pan", panLabel) {
                    PrSlimSlider(clip.audioPan.toFloat(), -100f..100f) { v -> vm.updateSelected { it.copy(audioPan = v.toDouble()) } }
                }
                PrParamRow("Fade In", "%.1fs".format(clip.fadeInAudio)) {
                    PrSlimSlider(clip.fadeInAudio.toFloat(), 0f..5f) { v -> vm.updateSelected { it.copy(fadeInAudio = v.toDouble()) } }
                }
                PrParamRow("Fade Out", "%.1fs".format(clip.fadeOutAudio)) {
                    PrSlimSlider(clip.fadeOutAudio.toFloat(), 0f..5f) { v -> vm.updateSelected { it.copy(fadeOutAudio = v.toDouble()) } }
                }
            }
        }

        PrAccordionSection(title = "Documentary Mix", defaultOpen = true) {
            val mix = state.audioMix
            val a1Key = TimelineTrack.AUDIO.name
            val a2Key = TimelineTrack.AUDIO2.name
            PrDocAudioMixControls(
                duckingEnabled = mix.duckingEnabled,
                duckAmountDb = mix.duckAmountDb,
                duckFadeMs = mix.duckFadeMs.toFloat(),
                normalizeTargetLufs = mix.normalizeTargetLufs.toDouble(),
                loudnessReadout = state.lastLoudnessReadout,
                a1GainDb = mix.trackGainByKey[a1Key] ?: 0f,
                a1Pan = mix.trackPanByKey[a1Key] ?: 0f,
                a2GainDb = mix.trackGainByKey[a2Key] ?: 0f,
                a2Pan = mix.trackPanByKey[a2Key] ?: 0f,
                onDuckingToggle = { en -> vm.updateAudioMix { it.copy(duckingEnabled = en) } },
                onDuckAmountChange = { db -> vm.updateAudioMix { it.copy(duckAmountDb = db) } },
                onDuckFadeChange = { ms -> vm.updateAudioMix { it.copy(duckFadeMs = ms.roundToInt()) } },
                onNormalizeTargetChange = { lufs -> vm.updateAudioMix { it.copy(normalizeTargetLufs = lufs.toFloat()) } },
                onApplyNormalize = { vm.applyTrackNormalization() },
                onA1GainChange = { db -> vm.updateAudioMix { it.copy(trackGainByKey = it.trackGainByKey + (a1Key to db)) } },
                onA1PanChange = { pan -> vm.updateAudioMix { it.copy(trackPanByKey = it.trackPanByKey + (a1Key to pan)) } },
                onA2GainChange = { db -> vm.updateAudioMix { it.copy(trackGainByKey = it.trackGainByKey + (a2Key to db)) } },
                onA2PanChange = { pan -> vm.updateAudioMix { it.copy(trackPanByKey = it.trackPanByKey + (a2Key to pan)) } }
            )
        }
    }
}

@Composable
private fun PrVolumeKeyframeLane(
    clip: com.editpro.model.TimelineClip,
    dur: Double,
    localT: Double,
    selectedVolIdx: Int?,
    fps: Int,
    vm: EditorViewModel
) {
    val density = LocalDensity.current
    var draggingIdx by remember { mutableStateOf<Int?>(null) }
    var draggedTime by remember { mutableDoubleStateOf(0.0) }
    val sortedPts = remember(clip.volumeKeyframes) { clip.volumeKeyframes.sortedBy { it.time } }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(PrTheme.RadiusControl))
            .background(PrTheme.BgPanelDeep)
            .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
            .pointerInput(clip.id, dur) {
                val hitRadiusPx = with(density) { 14.dp.toPx() }
                detectTapGestures { pos ->
                    val w = size.width.coerceAtLeast(1).toFloat()
                    val latest = vm.ui.value.selectedClip ?: return@detectTapGestures
                    val pts = latest.volumeKeyframes.sortedBy { it.time }
                    val hit = pts.withIndex().minByOrNull { (_, pt) ->
                        abs(((pt.time / dur) * w).toFloat().coerceIn(7f, w - 7f) - pos.x)
                    }?.takeIf { (_, pt) ->
                        abs(((pt.time / dur) * w).toFloat().coerceIn(7f, w - 7f) - pos.x) <= hitRadiusPx
                    }
                    if (hit != null) vm.selectKeyframe(clip.id, "volume", hit.index)
                    else vm.seek(clip.startAt + (pos.x / w).coerceIn(0f, 1f) * dur)
                }
            }
            .pointerInput(clip.id, dur) {
                val hitRadiusPx = with(density) { 14.dp.toPx() }
                detectDragGestures(
                    onDragStart = { pos ->
                        val w = size.width.coerceAtLeast(1).toFloat()
                        val latest = vm.ui.value.selectedClip
                        val pts = latest?.volumeKeyframes?.sortedBy { it.time }.orEmpty()
                        val hitIdx = pts.withIndex().minByOrNull { (_, pt) ->
                            abs(((pt.time / dur) * w).toFloat().coerceIn(7f, w - 7f) - pos.x)
                        }?.takeIf { (_, pt) ->
                            abs(((pt.time / dur) * w).toFloat().coerceIn(7f, w - 7f) - pos.x) <= hitRadiusPx
                        }?.index
                        if (hitIdx != null) {
                            vm.snap()
                            draggingIdx = hitIdx
                            draggedTime = pts[hitIdx].time
                            vm.selectKeyframe(clip.id, "volume", hitIdx)
                        } else {
                            draggingIdx = null
                            vm.seek(clip.startAt + (pos.x / w).coerceIn(0f, 1f) * dur)
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val w = size.width.coerceAtLeast(1).toFloat()
                        val h = size.height.coerceAtLeast(1).toFloat()
                        val newLocalT = (change.position.x / w).coerceIn(0f, 1f) * dur
                        val active = draggingIdx
                        if (active != null) {
                            vm.retimeVolumeKeyframe(active, newLocalT)
                            val newVol = ((1f - (change.position.y / h)).coerceIn(0f, 1f) * 200f).toDouble()
                            vm.updateAnimatedVolume(newVol)
                            draggedTime = newLocalT
                            draggingIdx = vm.ui.value.selectedVolumeKeyframeIndex
                        } else {
                            vm.seek(clip.startAt + newLocalT)
                        }
                    },
                    onDragEnd = { draggingIdx = null },
                    onDragCancel = { draggingIdx = null }
                )
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // 100% unity line
            val unityY = h * 0.5f
            drawLine(PrTheme.BorderSubtle, Offset(0f, unityY), Offset(w, unityY), strokeWidth = 1f)
            // Volume envelope polyline
            if (sortedPts.isNotEmpty()) {
                val path = Path()
                val firstY = h - (sortedPts.first().value.toFloat() / 200f).coerceIn(0f, 1f) * (h - 10f) - 5f
                path.moveTo(0f, firstY)
                sortedPts.forEach { pt ->
                    val px = ((pt.time / dur) * w).toFloat().coerceIn(7f, w - 7f)
                    val py = h - (pt.value.toFloat() / 200f).coerceIn(0f, 1f) * (h - 10f) - 5f
                    path.lineTo(px, py)
                }
                val lastY = h - (sortedPts.last().value.toFloat() / 200f).coerceIn(0f, 1f) * (h - 10f) - 5f
                path.lineTo(w, lastY)
                drawPath(path, PrTheme.ClipAudio1Wave.copy(alpha = 0.85f), style = Stroke(width = 2f))
            }
            // Playhead line
            val phX = ((localT / dur) * w).toFloat().coerceIn(0f, w)
            drawLine(PrTheme.BlueBright, Offset(phX, 0f), Offset(phX, h), strokeWidth = 1.8f)
            // Volume diamonds
            sortedPts.forEachIndexed { idx, pt ->
                val px = ((pt.time / dur) * w).toFloat().coerceIn(7f, w - 7f)
                val py = h - (pt.value.toFloat() / 200f).coerceIn(0f, 1f) * (h - 10f) - 5f
                val isSel = idx == selectedVolIdx || idx == draggingIdx
                val r = (if (isSel) 7.5f else 5.8f) * density.density * 0.75f
                val dPath = Path().apply {
                    moveTo(px, py - r)
                    lineTo(px + r, py)
                    lineTo(px, py + r)
                    lineTo(px - r, py)
                    close()
                }
                drawPath(dPath, if (isSel) Color(0xFF9BFFCE) else PrTheme.ClipAudio1Wave)
                drawPath(
                    dPath,
                    color = if (isSel) Color(0xFF3A3A3D) else Color(0xFF1A2820),
                    style = Stroke(width = if (isSel) 2.2f * density.density else 1f * density.density)
                )
            }
        }
        Text(
            if (draggingIdx != null) formatSmpte(draggedTime, fps).takeLast(8) else "${sortedPts.size} vol kf",
            color = PrTheme.TextDim,
            fontSize = 7.5.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 5.dp, top = 2.dp)
        )
    }
}

// ---------------------------------------------------------------------------
// Unified Right-Panel Keyframe Inspector (Motion + Effect/Color + Volume + Graph)
// ---------------------------------------------------------------------------

@Composable
fun PrKeyframesPanel(
    state: EditorUiState,
    vm: EditorViewModel,
    onTextFocusChanged: (Boolean) -> Unit
) {
    val clip = state.selectedClip
    val playheadSec by vm.playhead.collectAsState()
    if (clip == null) {
        Box(modifier = Modifier.fillMaxSize().padding(14.dp), contentAlignment = Alignment.Center) {
            Text("Select a clip or keyframe", color = PrTheme.TextDim, fontSize = 10.sp)
        }
        return
    }
    val dur = max(0.1, TimelineEngine.clipDuration(clip, state.assetsById))
    val localT = (playheadSec - clip.startAt).coerceIn(0.0, dur)
    val anim = TimelineEngine.animatedProps(clip, localT)
    val filters = anim.filters
    val volPct = (clip.volume * TimelineEngine.automationGain(clip, localT)).coerceIn(0.0, 200.0)
    val hasMotionKf = clip.keyframes.isNotEmpty()
    val hasVolKf = clip.volumeKeyframes.isNotEmpty()
    val isVolMode = state.selectedKeyframeKind == "volume" || (clip.track.isAudio && state.selectedKeyframeKind != "motion")
    val activeIdx = if (isVolMode) state.selectedVolumeKeyframeIndex else state.selectedKeyframeIndex
    val activeCount = if (isVolMode) clip.volumeKeyframes.size else clip.keyframes.size

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Header + selected keyframe pill
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(PrTheme.BgPanelElevated)
                .border(
                    if (activeIdx != null) 1.5.dp else PrTheme.Hairline,
                    if (activeIdx != null) Color(0xFF3A3A3D) else PrTheme.BorderHairline,
                    RoundedCornerShape(4.dp)
                )
                .padding(horizontal = 7.dp, vertical = 5.dp)
        ) {
            Text(clip.label, color = PrTheme.TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(
                if (activeIdx != null) "KF #${activeIdx + 1}/$activeCount" else "$activeCount kf",
                color = if (isVolMode) PrTheme.ClipAudio1Wave else PrTheme.BlueTimecode,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace
            )
            PrCompactButton("◀", onClick = { if (isVolMode) vm.jumpVolumeKeyframe(-1) else vm.jumpKeyframe(-1) })
            PrCompactButton(
                "◆",
                accent = true,
                onClick = { if (isVolMode) vm.toggleVolumeKeyframeAtPlayhead() else vm.toggleMotionKeyframeAtPlayhead() }
            )
            PrCompactButton("▶", onClick = { if (isVolMode) vm.jumpVolumeKeyframe(1) else vm.jumpKeyframe(1) })
        }

        // Mode switcher: Volume vs Motion / FX
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            PrToggleChip("Volume ($activeCount)".takeIf { isVolMode } ?: "Volume (${clip.volumeKeyframes.size})", isVolMode, activeColor = PrTheme.ClipAudio1Wave) {
                vm.setSelectedKeyframeKind("volume")
            }
            PrToggleChip("Motion / FX (${clip.keyframes.size})", !isVolMode, activeColor = PrTheme.BlueBright) {
                vm.setSelectedKeyframeKind("motion")
            }
        }

        // Volume Keyframes section (always accessible)
        PrAccordionSection(title = "Volume Keyframes", defaultOpen = isVolMode || clip.track.isAudio) {
            PrVolumeKeyframeLane(
                clip = clip,
                dur = dur,
                localT = localT,
                selectedVolIdx = state.selectedVolumeKeyframeIndex.takeIf { state.selectedKeyframeKind == "volume" },
                fps = state.exportSettings.fps,
                vm = vm
            )
            PrStopwatchRow(
                label = "Volume",
                active = hasVolKf,
                onToggleStopwatch = { vm.toggleVolumeKeyframeAtPlayhead() },
                hotText = {
                    Text(
                        "${volPct.roundToInt()}%",
                        color = if (hasVolKf) PrTheme.ClipAudio1Wave else PrTheme.TextPrimary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            ) {
                PrSlimSlider(volPct.toFloat(), 0f..200f) { v -> vm.updateAnimatedVolume(v.toDouble()) }
            }
            if (clip.volumeKeyframes.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().horizontalWheelScroll(rememberScrollState())
                ) {
                    clip.volumeKeyframes.sortedBy { it.time }.forEachIndexed { idx, pt ->
                        val isSel = state.selectedKeyframeKind == "volume" && state.selectedVolumeKeyframeIndex == idx
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (isSel) PrTheme.BgControl else PrTheme.BgPanelDeep)
                                .border(
                                    if (isSel) 1.5.dp else 0.75.dp,
                                    if (isSel) Color(0xFF3A3A3D) else PrTheme.BorderHairline,
                                    RoundedCornerShape(4.dp)
                                )
                                .clickable { vm.selectKeyframe(clip.id, "volume", idx) }
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Text("%.1fs · %d%%".format(pt.time, pt.value.roundToInt()), color = if (isSel) PrTheme.ClipAudio1Wave else PrTheme.TextPrimary, fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
                            Text("×", color = PrTheme.TextMuted, fontSize = 9.sp, modifier = Modifier.clickable { vm.deleteVolumeKeyframeAt(idx) }.padding(start = 2.dp))
                        }
                    }
                }
                PrCompactButton("Clear Volume KF", onClick = { vm.clearAllVolumeKeyframes() })
            }
        }

        // Motion Properties (editable on selected keyframe)
        if (!clip.track.isAudio) {
            PrAccordionSection(title = "Motion", defaultOpen = !isVolMode) {
                val toggle = { vm.toggleMotionKeyframeAtPlayhead() }
                PrStopwatchRow("Scale", hasMotionKf, toggle, hotText = { Text("${anim.scale.roundToInt()}%", color = PrTheme.TextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }) {
                    PrSlimSlider(anim.scale.toFloat(), 10f..300f) { v -> vm.updateAnimatedProperty({ it.copy(scale = v.toDouble()) }, { it.copy(scale = v.toDouble()) }) }
                }
                PrStopwatchRow("Position X", hasMotionKf, toggle, hotText = { Text("${anim.x.roundToInt()}", color = PrTheme.TextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }) {
                    PrSlimSlider(anim.x.toFloat(), -100f..100f) { v -> vm.updateAnimatedProperty({ it.copy(x = v.toDouble()) }, { it.copy(x = v.toDouble()) }) }
                }
                PrStopwatchRow("Position Y", hasMotionKf, toggle, hotText = { Text("${anim.y.roundToInt()}", color = PrTheme.TextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }) {
                    PrSlimSlider(anim.y.toFloat(), -100f..100f) { v -> vm.updateAnimatedProperty({ it.copy(y = v.toDouble()) }, { it.copy(y = v.toDouble()) }) }
                }
                PrStopwatchRow("Rotation", hasMotionKf, toggle, hotText = { Text("${anim.rotation.roundToInt()}°", color = PrTheme.TextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }) {
                    PrSlimSlider(anim.rotation.toFloat(), -180f..180f) { v -> vm.updateAnimatedProperty({ it.copy(rotation = v.toDouble()) }, { it.copy(rotation = v.toDouble()) }) }
                }
                PrStopwatchRow("Opacity", hasMotionKf, toggle, hotText = { Text("${anim.opacity.roundToInt()}%", color = PrTheme.TextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }) {
                    PrSlimSlider(anim.opacity.toFloat(), 0f..100f) { v -> vm.updateAnimatedProperty({ it.copy(opacity = v.toDouble()) }, { it.copy(opacity = v.toDouble()) }) }
                }
            }

            // Effects / Color Properties (editable on selected keyframe)
            PrAccordionSection(title = "Effects & Color", defaultOpen = !isVolMode) {
                PrLumetriParamRow("Brightness", filters.brightness.toFloat(), 20f..200f, 100f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(brightness = d)) }, { it.copy(filters = it.filters.copy(brightness = d)) })
                }
                PrLumetriParamRow("Contrast", filters.contrast.toFloat(), 20f..200f, 100f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(contrast = d)) }, { it.copy(filters = it.filters.copy(contrast = d)) })
                }
                PrLumetriParamRow("Saturation", filters.saturation.toFloat(), 0f..220f, 100f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(saturation = d)) }, { it.copy(filters = it.filters.copy(saturation = d)) })
                }
                PrLumetriParamRow("Temp", filters.temperature.toFloat(), -100f..100f, 0f, { "${it.roundToInt()}" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(temperature = d)) }, { it.copy(filters = it.filters.copy(temperature = d)) })
                }
                PrLumetriParamRow("Vignette", filters.vignette.toFloat(), 0f..100f, 0f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(vignette = d)) }, { it.copy(filters = it.filters.copy(vignette = d)) })
                }
                PrLumetriParamRow("Grain", filters.grain.toFloat(), 0f..100f, 0f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(grain = d)) }, { it.copy(filters = it.filters.copy(grain = d)) })
                }
                PrLumetriParamRow("Sharpen", filters.sharpen.toFloat(), 0f..100f, 0f, { "${it.roundToInt()}%" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(sharpen = d)) }, { it.copy(filters = it.filters.copy(sharpen = d)) })
                }
                PrLumetriParamRow("Hue", filters.hue.toFloat(), -180f..180f, 0f, { "${it.roundToInt()}°" }, vm, onTextFocusChanged) { d ->
                    vm.updateAnimatedProperty({ it.copy(filters = it.filters.copy(hue = d)) }, { it.copy(filters = it.filters.copy(hue = d)) })
                }
            }
        }

        // Graph & Curve Editor (always visible in Keyframes tab)
        PrAccordionSection(title = "Graph Editor & Easing", defaultOpen = true) {
            PrKeyframeCurveEditor(
                clip = clip,
                localTimeSec = localT,
                hasClipboard = state.clipboardKeyframes.isNotEmpty(),
                onApplyEasing = { vm.applyEasingPreset(it) },
                onUpdateBezier = { x1, y1, x2, y2 -> vm.updateBezierHandles(x1, y1, x2, y2) },
                onCopyKeyframes = { vm.copySelectedKeyframes() },
                onPasteKeyframes = { vm.pasteKeyframesAtPlayhead() },
                onClearKeyframes = { if (isVolMode) vm.clearAllVolumeKeyframes() else vm.clearAllKeyframes() },
                onApplyToTrack = { vm.batchApplyPresetToTrack() },
                onStepPrev = { if (isVolMode) vm.jumpVolumeKeyframe(-1) else vm.jumpKeyframe(-1) },
                onStepNext = { if (isVolMode) vm.jumpVolumeKeyframe(1) else vm.jumpKeyframe(1) },
                onToggleAtPlayhead = { if (isVolMode) vm.toggleVolumeKeyframeAtPlayhead() else vm.toggleMotionKeyframeAtPlayhead() },
                onDeleteAtIndex = { idx -> if (isVolMode) vm.deleteVolumeKeyframeAt(idx) else vm.deleteSelectedKeyframeAt(idx) }
            )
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
        Text("Export · H.264 MP4", style = PrTheme.SectionTitle)
        Text(
            "${dims.first}×${dims.second} · ${es.fps} fps · ${if (state.useGpuExport) "GPU" else "CPU"}",
            color = PrTheme.BlueTimecode,
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace
        )

        PrAccordionSection(title = "Renderer", defaultOpen = true) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                PrToggleChip("GPU", state.useGpuExport) { vm.setUseGpuExport(true) }
                PrToggleChip("CPU", !state.useGpuExport) { vm.setUseGpuExport(false) }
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
                listOf("854x480" to "480p", "1280x720" to "720p", "1920x1080" to "1080p", "2560x1440" to "2K").forEach { (res, lbl) ->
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
                    // Time left: elapsed time scaled by how much is still to do.
                    val etaText = remember(state.exportProgress, state.exportStartedAtMs) {
                        val p = state.exportProgress
                        if (p in 3..98 && state.exportStartedAtMs > 0L) {
                            val elapsed = (System.currentTimeMillis() - state.exportStartedAtMs) / 1000.0
                            val left = (elapsed * (100 - p) / p).toLong()
                            if (left > 0) "%d:%02d left".format(left / 60, left % 60) else null
                        } else null
                    }
                    Text(
                        "${state.exportProgress}% · ${state.exportStatus}" + (etaText?.let { " · $it" } ?: ""),
                        color = PrTheme.TextSecondary,
                        fontSize = 9.5.sp,
                        modifier = Modifier.weight(1f)
                    )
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
            val exportedPath = state.lastExportFile
            if (exportedPath != null) {
                val ctx = LocalContext.current
                PrCompactButton("Share", onClick = {
                    runCatching {
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            ctx, "${ctx.packageName}.fileprovider", java.io.File(exportedPath)
                        )
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "video/mp4"
                            putExtra(android.content.Intent.EXTRA_STREAM, uri)
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        ctx.startActivity(android.content.Intent.createChooser(send, "Share video"))
                    }
                })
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
                    "EditPro — Keyboard & Mouse Shortcuts",
                    color = PrTheme.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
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
            Box(Modifier.fillMaxWidth().height(PrTheme.Hairline).background(PrTheme.MenuBorder))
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

// ---------------------------------------------------------------------------
// Reusable Compact Spectrum & macOS Controls
// ---------------------------------------------------------------------------

@Composable
fun PrAccordionSection(
    title: String,
    defaultOpen: Boolean = true,
    onReset: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    var open by remember { mutableStateOf(defaultOpen) }
    val shape = RoundedCornerShape(PrTheme.RadiusControl)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PrTheme.BgPanelElevated)
            .border(PrTheme.Hairline, PrTheme.BorderHairline, shape)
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
            Box(Modifier.fillMaxWidth().height(PrTheme.Hairline).background(PrTheme.BorderHairline))
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                content()
            }
        }
    }
}

/**
 * Premiere Pro-style **scrubbable blue hot-text** numeric readout:
 * - Horizontal drag scrubs value clamped to [range] (fires [onDragStart] once)
 * - Single tap opens an inline [BasicTextField] (fires [onTextFocusChanged])
 * - Double tap resets immediately to [defaultValue]
 */
@Composable
fun PrHotTextValue(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    defaultValue: Float,
    formatValue: (Float) -> String,
    rawValue: (Float) -> String = { v ->
        if (abs(v - v.roundToInt()) < 0.01f) v.roundToInt().toString() else "%.2f".format(v)
    },
    sensitivity: Float = (range.endInclusive - range.start) / 180f,
    onDragStart: () -> Unit = {},
    onValueChange: (Float) -> Unit,
    onTextFocusChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val resizeCursor = remember(context) {
        runCatching {
            PointerIcon(
                android.view.PointerIcon.getSystemIcon(
                    context,
                    android.view.PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW
                )
            )
        }.getOrDefault(PointerIcon.Hand)
    }

    val currentValue by rememberUpdatedState(value)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnTextFocusChanged by rememberUpdatedState(onTextFocusChanged)

    var editing by remember { mutableStateOf(false) }
    var scrubbing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var scrubValue by remember { mutableFloatStateOf(value) }
    var hadFocus by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    DisposableEffect(Unit) {
        onDispose {
            if (hadFocus || editing) {
                currentOnTextFocusChanged(false)
            }
        }
    }

    LaunchedEffect(editing) {
        if (editing) {
            draft = rawValue(currentValue)
            hadFocus = false
            runCatching { focusRequester.requestFocus() }
        }
    }

    fun commitEdit() {
        val parsed = draft.trim().replace(",", ".").toFloatOrNull()
        if (parsed != null && parsed.isFinite()) {
            currentOnDragStart()
            currentOnValueChange(parsed.coerceIn(range.start, range.endInclusive))
        }
        editing = false
        hadFocus = false
        currentOnTextFocusChanged(false)
    }

    if (editing) {
        BasicTextField(
            value = draft,
            onValueChange = { draft = it },
            singleLine = true,
            textStyle = PrTheme.ValueReadout.copy(color = PrTheme.TextPrimary, textAlign = TextAlign.End),
            cursorBrush = SolidColor(PrTheme.BlueBright),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commitEdit() }),
            modifier = Modifier
                .widthIn(min = 42.dp, max = 68.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(PrTheme.BgInput)
                .border(1.dp, PrTheme.BlueBright, RoundedCornerShape(3.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp)
                .focusRequester(focusRequester)
                .onFocusChanged { fs ->
                    if (fs.isFocused) {
                        hadFocus = true
                        currentOnTextFocusChanged(true)
                    } else if (hadFocus) {
                        commitEdit()
                    }
                }
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                        editing = false
                        hadFocus = false
                        currentOnTextFocusChanged(false)
                        true
                    } else {
                        false
                    }
                }
        )
    } else {
        Text(
            text = formatValue(value),
            style = PrTheme.ValueReadout,
            modifier = Modifier
                .clip(RoundedCornerShape(3.dp))
                .background(if (scrubbing) PrTheme.BlueSoft else Color.Transparent)
                .pointerHoverIcon(resizeCursor)
                .pointerInput(range, defaultValue) {
                    detectTapGestures(
                        onTap = { editing = true },
                        onDoubleTap = {
                            currentOnDragStart()
                            currentOnValueChange(defaultValue.coerceIn(range.start, range.endInclusive))
                        }
                    )
                }
                .pointerInput(range, sensitivity) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            scrubbing = true
                            scrubValue = currentValue
                            currentOnDragStart()
                        },
                        onDragEnd = { scrubbing = false },
                        onDragCancel = { scrubbing = false },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            scrubValue = (scrubValue + dragAmount * sensitivity)
                                .coerceIn(range.start, range.endInclusive)
                            currentOnValueChange(scrubValue)
                        }
                    )
                }
                .drawBehind {
                    val y = size.height - 1f
                    drawLine(
                        color = PrTheme.BlueTimecode.copy(alpha = if (scrubbing) 0.9f else 0.35f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 2f), 0f)
                    )
                }
                .padding(horizontal = 3.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun PrStopwatchRow(
    label: String,
    active: Boolean,
    onToggleStopwatch: () -> Unit,
    hotText: @Composable () -> Unit,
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
            hotText()
        }
        slider()
    }
}

@Composable
private fun PrParamRow(
    label: String,
    hotText: @Composable () -> Unit,
    slider: @Composable () -> Unit
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(label, style = PrTheme.ControlLabel, modifier = Modifier.weight(1f))
            hotText()
        }
        slider()
    }
}

@Composable
internal fun PrParamRow(label: String, value: String, slider: @Composable () -> Unit) {
    PrParamRow(label = label, hotText = { Text(value, style = PrTheme.ValueReadout) }, slider = slider)
}

@Composable
internal fun PrSlimSlider(value: Float, range: ClosedFloatingPointRange<Float>, onValueChange: (Float) -> Unit) {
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
