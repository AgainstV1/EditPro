package com.editpro.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.editpro.gpu.GpuPreviewView
import com.editpro.graphics.TitleTemplates
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.viewmodel.EditorUiState
import com.editpro.viewmodel.EditorViewModel
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * **EditPro** — Adobe Premiere Pro-inspired Android foldable, tablet & desktop editor.
 *
 * Features:
 * - Authentic Spectrum dark + macOS chrome 4-pane Editing / Color / Effects / Audio / Export workspaces
 * - Responsive adaptation for unfolded Fold/Tablet (>= 960dp), split (700..959dp), and folded (< 700dp)
 * - Full hardware keyboard shortcuts + JKL shuttle + mouse wheel/right-click + touch/haptics
 * - Shared OpenGL ES 2.0 live preview & hardware MP4 export with Lumetri 3-way color wheels
 */
@Composable
fun EditorScreen(
    vm: EditorViewModel,
    state: EditorUiState,
    onBack: () -> Unit,
    onImport: () -> Unit,
    onImportToBin: (String?) -> Unit = { onImport() }
) {
    val haptic = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val dragController = remember { BinDragController() }

    var workspace by remember { mutableStateOf<PremiereWorkspace?>(PremiereWorkspace.EDITING) }
    var activeTool by remember { mutableStateOf(PremiereTool.SELECTION) }
    var activePullEdge by remember { mutableStateOf<TimelinePullEdge?>(null) }
    var focusedPanel by remember { mutableStateOf(PremierePanel.PROGRAM_MONITOR) }
    var pxPerSec by remember { mutableFloatStateOf(46f) }
    // Screen-off can get a long export throttled or killed, so hold the screen on while it runs.
    val exportView = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(state.isExporting) {
        exportView.keepScreenOn = state.isExporting
        onDispose { exportView.keepScreenOn = false }
    }

    var showShortcuts by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var textFieldFocused by remember { mutableStateOf(false) }
    var scopesData by remember { mutableStateOf(com.editpro.gpu.LumetriScopesMath.ScopeData.EMPTY) }
    var timelineViewportPx by remember { mutableFloatStateOf(900f) }

    val srtImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) vm.importSrtFromUri(uri) }
    val srtExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-subrip")
    ) { uri -> if (uri != null) vm.exportSrtToUri(uri) }
    var pendingAiImportHintTask by remember { mutableStateOf<com.editpro.ai.AiTask?>(null) }
    var pendingAmbiguousAiImport by remember { mutableStateOf<Pair<android.net.Uri, String>?>(null) }
    val aiModelPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val hint = pendingAiImportHintTask
        pendingAiImportHintTask = null
        if (uri != null) {
            vm.importAiModelFromUri(uri, explicitTask = null) { fileName ->
                if (hint != null) {
                    vm.importAiModelFromUri(uri, explicitTask = hint)
                } else {
                    pendingAmbiguousAiImport = uri to fileName
                }
            }
        }
    }

    // Dock tab states
    var leftTopTab by remember { mutableIntStateOf(0) } // 0=Effect Controls, 1=Effects, 2=Markers, 3=History, 4=Project
    var rightTopTab by remember { mutableIntStateOf(0) } // 0=Lumetri, 1=Effects, 2=Audio, 3=Export
    var compactBottomTab by remember { mutableIntStateOf(0) } // 0=Project, 1=Motion, 2=Lumetri, 3=Effects, 4=Markers, 5=History, 6=Audio, 7=Export

    // Open Effect Controls when a new text clip is created so its title input focuses & selects immediately
    LaunchedEffect(state.textEditRequestToken) {
        if (state.textEditRequestToken > 0) {
            leftTopTab = 0
            compactBottomTab = 1
            if (workspace == null) workspace = PremiereWorkspace.EDITING
            focusedPanel = PremierePanel.SOURCE_CONTROLS
        }
    }

    // Open Effects / Transitions in the right panel when double-clicking a clip pull tag
    LaunchedEffect(state.openEffectsRequestToken) {
        if (state.openEffectsRequestToken > 0) {
            workspace = PremiereWorkspace.EFFECTS
            rightTopTab = 1
            compactBottomTab = 3
            focusedPanel = PremierePanel.INSPECTOR
        }
    }

    // Draggable split ratios
    var topSplitFraction by remember { mutableFloatStateOf(0.54f) }
    var leftDockFraction by remember { mutableFloatStateOf(0.24f) }
    var rightDockFraction by remember { mutableFloatStateOf(0.26f) }

    val markerNotesByLong = remember(state.markerMetaByTimeKey) {
        state.markerMetaByTimeKey.mapNotNull { (k, v) ->
            k.toLongOrNull()?.let { it to v.note }
        }.toMap()
    }
    val chapterKeys = remember(state.markerMetaByTimeKey) {
        state.markerMetaByTimeKey.mapNotNull { (k, v) ->
            if (v.isChapter) k.toLongOrNull() else null
        }.toSet()
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    LaunchedEffect(showShortcuts, showSpeedDialog, state.showDocExportSheet) {
        if (!showShortcuts && !showSpeedDialog && !state.showDocExportSheet) {
            runCatching { focusRequester.requestFocus() }
        }
    }
    // Locked Choreographer VSync loop so playhead glides at native 90Hz/120Hz without delay() judder
    LaunchedEffect(state.isPlaying) {
        while (state.isPlaying) {
            androidx.compose.runtime.withFrameNanos { nowNanos ->
                vm.advancePlaybackFrame(nowNanos)
            }
        }
    }

    val onAssetDragStart: (com.editpro.model.MediaAsset, Offset) -> Unit = { asset, pos ->
        dragController.start(asset, pos)
    }
    val onAssetDragMove: (Offset) -> Unit = { pos ->
        dragController.move(pos, vm.ui.value)
    }
    val onAssetDragEnd: () -> Unit = {
        dragController.finish { asset, track, startSec ->
            vm.addAssetAt(asset, track, startSec, scalePxPerSec = pxPerSec.toDouble())
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    val onAssetDragCancel: () -> Unit = {
        dragController.cancel()
    }

    // Context-switch right dock cleanly when changing Premiere Workspace tabs; tapping active pill closes it.
    fun switchWorkspace(ws: PremiereWorkspace) {
        if (workspace == ws) {
            workspace = null
            return
        }
        workspace = ws
        rightTopTab = when (ws) {
            PremiereWorkspace.EDITING -> 0
            PremiereWorkspace.COLOR -> 0
            PremiereWorkspace.EFFECTS -> 1
            PremiereWorkspace.AUDIO -> 2
            PremiereWorkspace.EXPORT -> 3
        }
        compactBottomTab = when (ws) {
            PremiereWorkspace.EDITING -> 0
            PremiereWorkspace.COLOR -> 2
            PremiereWorkspace.EFFECTS -> 3
            PremiereWorkspace.AUDIO -> 6
            PremiereWorkspace.EXPORT -> 7
        }
    }

    fun selectWorkspacePreset(name: String) {
        vm.applyWorkspacePreset(name)
        when (name.lowercase()) {
            "color" -> switchWorkspace(PremiereWorkspace.COLOR)
            "audio" -> switchWorkspace(PremiereWorkspace.AUDIO)
            "graphics" -> {
                switchWorkspace(PremiereWorkspace.EDITING)
                leftTopTab = 0
                compactBottomTab = 1
            }
            "doc" -> {
                switchWorkspace(PremiereWorkspace.EDITING)
                leftTopTab = 2
                compactBottomTab = 4
            }
            "shorts", "edit" -> switchWorkspace(PremiereWorkspace.EDITING)
        }
    }

    fun toggleSafeMargins() {
        val cur = state.monitorGuideConfig
        val nextSafe = if (cur.safeMargins == SafeMarginMode.OFF) SafeMarginMode.EBU_93_90 else SafeMarginMode.OFF
        vm.setMonitorGuides(cur.copy(safeMargins = nextSafe))
    }

    fun zoomToFit(viewportPxHint: Float = timelineViewportPx) {
        val dur = max(4.0, state.durationSec + 2.0)
        pxPerSec = (viewportPxHint / dur.toFloat()).coerceIn(10f, 180f)
    }

    fun finishTextEditing() {
        textFieldFocused = false
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        runCatching { focusRequester.requestFocus() }
    }

    fun selectToolFromAction(tool: PremiereTool, sticky: Boolean = false) {
        if (tool == PremiereTool.TYPE) vm.addText()
        if (tool == PremiereTool.PEN) vm.toggleKeyframeAtPlayhead()
        activeTool = resolveActiveToolAfterCommand(tool, sticky)
    }

    fun handleCommand(cmd: PremiereCommand) {
        when (cmd) {
            is PremiereCommand.SelectTool -> selectToolFromAction(cmd.tool, cmd.sticky)
            is PremiereCommand.SelectWorkspace -> switchWorkspace(cmd.workspace)
            PremiereCommand.TogglePlay -> vm.togglePlay()
            PremiereCommand.ShuttleReverse -> vm.shuttle(-1)
            PremiereCommand.ShuttleStop -> vm.shuttle(0)
            PremiereCommand.ShuttleForward -> vm.shuttle(1)
            is PremiereCommand.StepFrames -> vm.stepFrames(cmd.frames)
            PremiereCommand.PrevEditPoint -> vm.jumpPrevEdit()
            PremiereCommand.NextEditPoint -> vm.jumpNextEdit()
            PremiereCommand.GoToStart -> vm.seek(0.0)
            PremiereCommand.GoToEnd -> vm.seek(state.durationSec)
            PremiereCommand.MarkIn -> vm.setMarkIn()
            PremiereCommand.MarkOut -> vm.setMarkOut()
            PremiereCommand.GoToIn -> vm.goToIn()
            PremiereCommand.GoToOut -> vm.goToOut()
            PremiereCommand.ClearInOut -> vm.clearInOut()
            PremiereCommand.AddMarker -> { vm.addMarker(); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
            PremiereCommand.NextMarker -> vm.jumpMarker(1)
            PremiereCommand.PrevMarker -> vm.jumpMarker(-1)
            PremiereCommand.SpeedDuration -> if (state.selectedClip != null) showSpeedDialog = true
            PremiereCommand.ToggleSnap -> vm.toggleSnap()
            PremiereCommand.AddEdit -> { vm.splitAtPlayhead(); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
            PremiereCommand.AddEditAllTracks -> { vm.razorAllAtPlayhead(); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
            PremiereCommand.TrimHeadToPlayhead -> vm.trimHeadToPlayhead()
            PremiereCommand.TrimTailToPlayhead -> vm.trimTailToPlayhead()
            PremiereCommand.DeleteSelected -> vm.deleteSelected()
            PremiereCommand.RippleDelete -> vm.rippleDeleteSelected()
            PremiereCommand.Undo -> vm.undo()
            PremiereCommand.Redo -> vm.redo()
            PremiereCommand.Copy -> vm.copySelected()
            PremiereCommand.Cut -> vm.cutSelected()
            PremiereCommand.Paste -> vm.pasteAtPlayhead()
            PremiereCommand.Duplicate -> vm.duplicateSelected()
            PremiereCommand.ZoomIn -> pxPerSec = (pxPerSec * 1.25f).coerceIn(10f, 220f)
            PremiereCommand.ZoomOut -> pxPerSec = (pxPerSec * 0.80f).coerceIn(10f, 220f)
            PremiereCommand.ZoomFit -> zoomToFit()
            PremiereCommand.SaveProject -> vm.saveProject()
            PremiereCommand.ImportMedia -> onImport()
            PremiereCommand.ToggleShortcutsOverlay -> showShortcuts = !showShortcuts
            PremiereCommand.ToggleKeyframe -> { vm.toggleKeyframeAtPlayhead(); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
            PremiereCommand.PrevKeyframe -> vm.jumpKeyframe(-1)
            PremiereCommand.NextKeyframe -> vm.jumpKeyframe(1)
            PremiereCommand.ToggleGuides -> {
                val cur = state.monitorGuideConfig
                vm.setMonitorGuides(cur.copy(ruleOfThirds = !cur.ruleOfThirds))
            }
            PremiereCommand.ToggleAdjustment -> vm.toggleAdjustmentOnSelected()
            PremiereCommand.ExportChapters -> vm.openDocExportSheet(true)
            PremiereCommand.JCut -> { vm.applyJCut(); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
            PremiereCommand.LCut -> { vm.applyLCut(); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
            PremiereCommand.CopyKeyframes -> vm.copySelectedKeyframes()
            PremiereCommand.PasteKeyframes -> vm.pasteKeyframesAtPlayhead()
            PremiereCommand.ToggleLinkSelection -> vm.toggleLinkSelection()
            is PremiereCommand.MoveToTrackExtent -> vm.moveSelectedToTrackExtent(cmd.direction)
            is PremiereCommand.ExtendToTrackExtent -> vm.extendSelectedToTrackExtent(cmd.direction)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PrTheme.BgWindow)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val keyName = keyEventToName(keyEvent)
                val ctrl = keyEvent.isCtrlPressed || keyEvent.isMetaPressed
                val shift = keyEvent.isShiftPressed
                val alt = keyEvent.isAltPressed
                if (isFinishTextEditKey(keyName, shift = shift, ctrl = ctrl, alt = alt) && textFieldFocused) {
                    finishTextEditing()
                    return@onPreviewKeyEvent true
                }
                val cmd = mapPremiereShortcut(
                    key = keyName,
                    ctrl = ctrl,
                    shift = shift,
                    alt = alt,
                    textFieldFocused = textFieldFocused,
                    clipSelected = state.selectedClipId != null &&
                        (focusedPanel == PremierePanel.TIMELINE || activePullEdge != null)
                ) ?: return@onPreviewKeyEvent false
                handleCommand(cmd)
                true
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Premiere Pro 2024–2026 Slim Top Header Bar
            PrHeaderBar(
                projectName = state.projectName,
                workspace = workspace,
                canUndo = state.canUndo,
                canRedo = state.canRedo,
                isExporting = state.isExporting,
                exportProgress = state.exportProgress,
                onBack = onBack,
                onImport = onImport,
                onWorkspace = ::switchWorkspace,
                onUndo = { vm.undo() },
                onRedo = { vm.redo() },
                onChapters = { vm.openDocExportSheet(true) },
                onSave = { vm.saveProject() },
                onShortcuts = { showShortcuts = true },
                onExport = { switchWorkspace(PremiereWorkspace.EXPORT) }
            )

            // Compact workspace preset strip
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(PrTheme.BgPanelHeader)
                    .padding(horizontal = 6.dp)
            ) {
                PrWorkspacePresetStrip(
                    activePreset = state.activeWorkspacePreset,
                    onSelectPreset = ::selectWorkspacePreset,
                    modifier = Modifier.weight(1f)
                )
            }
            Box(Modifier.fillMaxWidth().height(PrTheme.Hairline).background(PrTheme.BorderHairline))

            // 2. Responsive Workspace Body (Expanded Fold/Tablet vs Medium vs Compact Phone)
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(3.dp)
            ) {
                val widthDp = maxWidth
                val maxWpx = constraints.maxWidth.coerceAtLeast(1).toFloat()
                val maxHpx = constraints.maxHeight.coerceAtLeast(1).toFloat()
                val isWide = widthDp >= 960.dp
                val isMedium = widthDp in 700.dp..<960.dp

                if (isWide) {
                    // --- FULL 4-PANE ADOBE PREMIERE PRO WORKSPACE (Fold Inner / Tablet) ---
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Top Row: [Source/Effect Controls] | [Tool Rail] | [Program Monitor] | [Lumetri / FX / Audio / Export]
                        Row(
                            modifier = Modifier
                                .weight(topSplitFraction.coerceIn(0.32f, 0.72f))
                                .fillMaxWidth()
                        ) {
                            PrPanelFrame(
                                focused = focusedPanel == PremierePanel.SOURCE_CONTROLS,
                                onFocus = { focusedPanel = PremierePanel.SOURCE_CONTROLS },
                                tabs = listOf("Effect Controls", "Effects", "Markers", "History", "Project"),
                                selectedTab = leftTopTab.coerceIn(0, 4),
                                onSelectTab = { leftTopTab = it },
                                modifier = Modifier.weight(leftDockFraction.coerceIn(0.16f, 0.36f)).fillMaxHeight()
                            ) {
                                when (leftTopTab.coerceIn(0, 4)) {
                                    0 -> PrEffectControlsPanel(state, vm) { textFieldFocused = it }
                                    1 -> PrEffectsPanel(state, vm, { h, n -> vm.addSolidColor(h, n) }) { textFieldFocused = it }
                                    2 -> PrMarkersPanel(
                                        state = state,
                                        vm = vm,
                                        markerNotesByTimeKey = markerNotesByLong,
                                        chapterMarkerTimeKeys = chapterKeys,
                                        onMarkerNoteChange = { idx, note -> vm.setMarkerNoteAtIndex(idx, note) },
                                        onToggleChapterMarker = { idx -> vm.toggleChapterMarkerAtIndex(idx) },
                                        onExportChapters = { vm.openDocExportSheet(true) }
                                    ) { textFieldFocused = it }
                                    3 -> PrHistoryPanel(state, vm)
                                    else -> PrProjectBinPanel(
                                        state = state,
                                        onImport = onImport,
                                        onImportToBin = onImportToBin,
                                        onAddToTimeline = vm::addToTimeline,
                                        onAddText = vm::addText,
                                        onAddMatte = { h, n -> vm.addSolidColor(h, n) },
                                        onAssetDragStart = onAssetDragStart,
                                        onAssetDragMove = onAssetDragMove,
                                        onAssetDragEnd = onAssetDragEnd,
                                        onAssetDragCancel = onAssetDragCancel,
                                        onTextFocusChanged = { textFieldFocused = it }
                                    )
                                }
                            }

                            PrVerticalSplitter { deltaPx ->
                                leftDockFraction = (leftDockFraction + deltaPx / maxWpx).coerceIn(0.16f, 0.36f)
                            }

                            PrToolRail(
                                activeTool = activeTool,
                                onSelectTool = { tool -> selectToolFromAction(tool) }
                            )

                            Spacer(Modifier.width(3.dp))

                            val monitorWeight = if (workspace != null) {
                                1f - leftDockFraction - rightDockFraction
                            } else {
                                1f - leftDockFraction
                            }
                            PrProgramMonitor(
                                state = state,
                                vm = vm,
                                onToggleSafeMargins = ::toggleSafeMargins,
                                onScopesUpdated = { scopesData = it },
                                focused = focusedPanel == PremierePanel.PROGRAM_MONITOR,
                                onFocus = {
                                    if (textFieldFocused) finishTextEditing()
                                    focusedPanel = PremierePanel.PROGRAM_MONITOR
                                },
                                compact = false,
                                modifier = Modifier.weight(monitorWeight.coerceAtLeast(0.2f)).fillMaxHeight()
                            )

                            if (workspace != null) {
                                PrVerticalSplitter { deltaPx ->
                                    rightDockFraction = (rightDockFraction - deltaPx / maxWpx).coerceIn(0.18f, 0.38f)
                                }

                                PrPanelFrame(
                                    focused = focusedPanel == PremierePanel.INSPECTOR,
                                    onFocus = { focusedPanel = PremierePanel.INSPECTOR },
                                    tabs = listOf("Lumetri Color", "Effects", "Audio", "Export", "Keyframes"),
                                    selectedTab = rightTopTab,
                                    onSelectTab = { rightTopTab = it },
                                    onReselectActiveTab = { workspace = null },
                                    modifier = Modifier.weight(rightDockFraction.coerceIn(0.18f, 0.38f)).fillMaxHeight()
                                ) {
                                    when (rightTopTab) {
                                        0 -> PrLumetriPanel(state, vm, scopesData = scopesData, onTextFocusChanged = { textFieldFocused = it })
                                        1 -> PrEffectsPanel(state, vm, { h, n -> vm.addSolidColor(h, n) }) { textFieldFocused = it }
                                        2 -> PrAudioPanel(state, vm, onOpenKeyframesPanel = { rightTopTab = 4 })
                                        3 -> PrExportPanel(state, vm)
                                        else -> PrKeyframesPanel(state, vm, onTextFocusChanged = { textFieldFocused = it })
                                    }
                                }
                            }
                        }

                        // Draggable horizontal splitter between Monitors & Timeline
                        PrHorizontalSplitter { deltaPx ->
                            topSplitFraction = (topSplitFraction + deltaPx / maxHpx).coerceIn(0.32f, 0.72f)
                        }

                        // Bottom Row: [Project Bin] | [Premiere Timeline + Audio Meters]
                        Row(
                            modifier = Modifier
                                .weight((1f - topSplitFraction).coerceIn(0.28f, 0.68f))
                                .fillMaxWidth()
                        ) {
                            PrPanelFrame(
                                focused = focusedPanel == PremierePanel.PROJECT_BIN,
                                onFocus = { focusedPanel = PremierePanel.PROJECT_BIN },
                                tabs = listOf("Project: ${state.projectName}", "Media Browser"),
                                selectedTab = 0,
                                onSelectTab = {},
                                modifier = Modifier.weight(0.25f).fillMaxHeight()
                            ) {
                                PrProjectBinPanel(
                                    state = state,
                                    onImport = onImport,
                                    onImportToBin = onImportToBin,
                                    onAddToTimeline = vm::addToTimeline,
                                    onAddText = vm::addText,
                                    onAddMatte = { h, n -> vm.addSolidColor(h, n) },
                                    onAssetDragStart = onAssetDragStart,
                                    onAssetDragMove = onAssetDragMove,
                                    onAssetDragEnd = onAssetDragEnd,
                                    onAssetDragCancel = onAssetDragCancel,
                                    onTextFocusChanged = { textFieldFocused = it }
                                )
                            }

                            Spacer(Modifier.width(3.dp))

                            PrTimelinePanel(
                                state = state,
                                vm = vm,
                                activeTool = activeTool,
                                pxPerSec = pxPerSec,
                                onZoomChange = { pxPerSec = it },
                                onZoomFit = { zoomToFit() },
                                onViewportWidthMeasured = { timelineViewportPx = it },
                                focused = focusedPanel == PremierePanel.TIMELINE,
                                onFocus = {
                                    if (textFieldFocused) finishTextEditing()
                                    focusedPanel = PremierePanel.TIMELINE
                                },
                                compact = false,
                                showAudioMeters = true,
                                dragController = dragController,
                                activePullEdge = activePullEdge,
                                onActivePullEdgeChanged = { activePullEdge = it },
                                onPullTagDoubleClick = { clipId, edge ->
                                    vm.openEffectsForClipEdge(clipId, if (edge == TimelinePullEdge.RIGHT) "out" else "in")
                                },
                                onKeyframeSelected = {
                                    if (workspace == null) workspace = PremiereWorkspace.EDITING
                                    rightTopTab = 4
                                    focusedPanel = PremierePanel.INSPECTOR
                                },
                                modifier = Modifier.weight(0.75f).fillMaxHeight()
                            )
                        }
                    }
                } else if (isMedium) {
                    // --- MEDIUM 3-PANE SPLIT (Portrait Tablet / Half-Unfolded Fold) ---
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(modifier = Modifier.weight(topSplitFraction.coerceIn(0.36f, 0.68f)).fillMaxWidth()) {
                            PrToolRail(
                                activeTool = activeTool,
                                onSelectTool = { tool -> selectToolFromAction(tool) }
                            )
                            Spacer(Modifier.width(3.dp))
                            PrProgramMonitor(
                                state = state,
                                vm = vm,
                                onToggleSafeMargins = ::toggleSafeMargins,
                                onScopesUpdated = { scopesData = it },
                                focused = focusedPanel == PremierePanel.PROGRAM_MONITOR,
                                onFocus = {
                                    if (textFieldFocused) finishTextEditing()
                                    focusedPanel = PremierePanel.PROGRAM_MONITOR
                                },
                                compact = false,
                                modifier = Modifier.weight(if (workspace != null) 0.62f else 1f).fillMaxHeight()
                            )
                            if (workspace != null) {
                                Spacer(Modifier.width(3.dp))
                                PrPanelFrame(
                                    focused = focusedPanel == PremierePanel.INSPECTOR,
                                    onFocus = { focusedPanel = PremierePanel.INSPECTOR },
                                    tabs = listOf("Project", "Motion", "Lumetri", "FX", "Markers", "History", "Export"),
                                    selectedTab = compactBottomTab.coerceIn(0, 6),
                                    onSelectTab = { compactBottomTab = it },
                                    onReselectActiveTab = { workspace = null },
                                    modifier = Modifier.weight(0.38f).fillMaxHeight()
                                ) {
                                    when (compactBottomTab.coerceIn(0, 6)) {
                                        0 -> PrProjectBinPanel(
                                            state = state,
                                            onImport = onImport,
                                            onImportToBin = onImportToBin,
                                            onAddToTimeline = vm::addToTimeline,
                                            onAddText = vm::addText,
                                            onAddMatte = { h, n -> vm.addSolidColor(h, n) },
                                            onAssetDragStart = onAssetDragStart,
                                            onAssetDragMove = onAssetDragMove,
                                            onAssetDragEnd = onAssetDragEnd,
                                            onAssetDragCancel = onAssetDragCancel,
                                            onTextFocusChanged = { textFieldFocused = it }
                                        )
                                        1 -> PrEffectControlsPanel(state, vm) { textFieldFocused = it }
                                        2 -> PrLumetriPanel(state, vm, scopesData = scopesData, onTextFocusChanged = { textFieldFocused = it })
                                        3 -> PrEffectsPanel(state, vm, { h, n -> vm.addSolidColor(h, n) }) { textFieldFocused = it }
                                        4 -> PrMarkersPanel(
                                            state = state,
                                            vm = vm,
                                            markerNotesByTimeKey = markerNotesByLong,
                                            chapterMarkerTimeKeys = chapterKeys,
                                            onMarkerNoteChange = { idx, note -> vm.setMarkerNoteAtIndex(idx, note) },
                                            onToggleChapterMarker = { idx -> vm.toggleChapterMarkerAtIndex(idx) },
                                            onExportChapters = { vm.openDocExportSheet(true) }
                                        ) { textFieldFocused = it }
                                        5 -> PrHistoryPanel(state, vm)
                                        else -> PrExportPanel(state, vm)
                                    }
                                }
                            }
                        }
                        PrHorizontalSplitter { deltaPx ->
                            topSplitFraction = (topSplitFraction + deltaPx / maxHpx).coerceIn(0.36f, 0.68f)
                        }
                        PrTimelinePanel(
                            state = state,
                            vm = vm,
                            activeTool = activeTool,
                            pxPerSec = pxPerSec,
                            onZoomChange = { pxPerSec = it },
                            onZoomFit = { zoomToFit() },
                            onViewportWidthMeasured = { timelineViewportPx = it },
                            focused = focusedPanel == PremierePanel.TIMELINE,
                            onFocus = {
                                if (textFieldFocused) finishTextEditing()
                                focusedPanel = PremierePanel.TIMELINE
                            },
                            compact = false,
                            showAudioMeters = true,
                            dragController = dragController,
                            activePullEdge = activePullEdge,
                            onActivePullEdgeChanged = { activePullEdge = it },
                                onPullTagDoubleClick = { clipId, edge ->
                                    vm.openEffectsForClipEdge(clipId, if (edge == TimelinePullEdge.RIGHT) "out" else "in")
                                },
                            onKeyframeSelected = {
                                if (workspace == null) workspace = PremiereWorkspace.EDITING
                                compactBottomTab = 1
                                focusedPanel = PremierePanel.INSPECTOR
                            },
                            modifier = Modifier.weight((1f - topSplitFraction).coerceIn(0.32f, 0.64f)).fillMaxWidth()
                        )
                    }
                } else {
                    // --- COMPACT OUTER FOLD / PHONE LAYOUT ---
                    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        PrProgramMonitor(
                            state = state,
                            vm = vm,
                            onToggleSafeMargins = ::toggleSafeMargins,
                            onScopesUpdated = { scopesData = it },
                            focused = focusedPanel == PremierePanel.PROGRAM_MONITOR,
                            onFocus = {
                                if (textFieldFocused) finishTextEditing()
                                focusedPanel = PremierePanel.PROGRAM_MONITOR
                            },
                            compact = true,
                            modifier = Modifier.weight(if (workspace != null) 0.38f else 0.54f).fillMaxWidth()
                        )
                        PrToolStrip(
                            activeTool = activeTool,
                            onSelectTool = { tool -> selectToolFromAction(tool) }
                        )
                        PrTimelinePanel(
                            state = state,
                            vm = vm,
                            activeTool = activeTool,
                            pxPerSec = pxPerSec,
                            onZoomChange = { pxPerSec = it },
                            onZoomFit = { zoomToFit() },
                            onViewportWidthMeasured = { timelineViewportPx = it },
                            focused = focusedPanel == PremierePanel.TIMELINE,
                            onFocus = {
                                if (textFieldFocused) finishTextEditing()
                                focusedPanel = PremierePanel.TIMELINE
                            },
                            compact = true,
                            showAudioMeters = false,
                            dragController = dragController,
                            activePullEdge = activePullEdge,
                            onActivePullEdgeChanged = { activePullEdge = it },
                                onPullTagDoubleClick = { clipId, edge ->
                                    vm.openEffectsForClipEdge(clipId, if (edge == TimelinePullEdge.RIGHT) "out" else "in")
                                },
                            onKeyframeSelected = {
                                if (workspace == null) workspace = PremiereWorkspace.EDITING
                                compactBottomTab = 8
                                focusedPanel = PremierePanel.INSPECTOR
                            },
                            modifier = Modifier.weight(if (workspace != null) 0.30f else 0.46f).fillMaxWidth()
                        )
                        if (workspace != null) {
                            PrPanelFrame(
                                focused = focusedPanel == PremierePanel.INSPECTOR,
                                onFocus = { focusedPanel = PremierePanel.INSPECTOR },
                                tabs = listOf("Project", "Motion", "Lumetri", "Effects", "Markers", "History", "Audio", "Export", "Keyframes"),
                                selectedTab = compactBottomTab.coerceIn(0, 8),
                                onSelectTab = { compactBottomTab = it },
                                onReselectActiveTab = { workspace = null },
                                modifier = Modifier.weight(0.32f).fillMaxWidth()
                            ) {
                                when (compactBottomTab.coerceIn(0, 8)) {
                                    0 -> PrProjectBinPanel(
                                        state = state,
                                        onImport = onImport,
                                        onImportToBin = onImportToBin,
                                        onAddToTimeline = vm::addToTimeline,
                                        onAddText = vm::addText,
                                        onAddMatte = { h, n -> vm.addSolidColor(h, n) },
                                        onAssetDragStart = onAssetDragStart,
                                        onAssetDragMove = onAssetDragMove,
                                        onAssetDragEnd = onAssetDragEnd,
                                        onAssetDragCancel = onAssetDragCancel,
                                        onTextFocusChanged = { textFieldFocused = it }
                                    )
                                    1 -> PrEffectControlsPanel(state, vm) { textFieldFocused = it }
                                    2 -> PrLumetriPanel(state, vm, scopesData = scopesData, onTextFocusChanged = { textFieldFocused = it })
                                    3 -> PrEffectsPanel(state, vm, { h, n -> vm.addSolidColor(h, n) }) { textFieldFocused = it }
                                    4 -> PrMarkersPanel(
                                        state = state,
                                        vm = vm,
                                        markerNotesByTimeKey = markerNotesByLong,
                                        chapterMarkerTimeKeys = chapterKeys,
                                        onMarkerNoteChange = { idx, note -> vm.setMarkerNoteAtIndex(idx, note) },
                                        onToggleChapterMarker = { idx -> vm.toggleChapterMarkerAtIndex(idx) },
                                        onExportChapters = { vm.openDocExportSheet(true) }
                                    ) { textFieldFocused = it }
                                    5 -> PrHistoryPanel(state, vm)
                                    6 -> PrAudioPanel(state, vm, onOpenKeyframesPanel = { compactBottomTab = 8 })
                                    7 -> PrExportPanel(state, vm)
                                    else -> PrKeyframesPanel(state, vm, onTextFocusChanged = { textFieldFocused = it })
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating Project Bin → Timeline Drag Ghost Badge (root coordinates)
        dragController.active?.let { drag ->
            val ghostShape = RoundedCornerShape(PrTheme.RadiusControl)
            val tint = if (drag.isLockedTarget) PrTheme.Danger else PrTheme.BlueBright
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (drag.pointerInRoot.x - 16f).roundToInt(),
                            (drag.pointerInRoot.y - 34f).roundToInt()
                        )
                    }
                    .alpha(0.92f)
                    .clip(ghostShape)
                    .background(PrTheme.BgMenuFrosted)
                    .border(1.dp, tint, ghostShape)
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(tint))
                Text(
                    text = drag.asset.name,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val targetLabel = when {
                    drag.isLockedTarget -> "Locked"
                    drag.resolvedTrack != null -> drag.resolvedTrack.label
                    else -> formatSmpte(drag.asset.durationSec, state.exportSettings.fps).takeLast(5)
                }
                Text(
                    text = targetLabel,
                    color = if (drag.isLockedTarget) PrTheme.Danger else PrTheme.BlueTimecode,
                    fontSize = 8.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // Toast Feedback Pill (bottom center, subtle macOS frosted pill)
        state.toast?.let { msg ->
            val toastShape = RoundedCornerShape(PrTheme.RadiusMenu)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 26.dp)
                    .clip(toastShape)
                    .background(PrTheme.BgMenuFrosted)
                    .border(PrTheme.Hairline, PrTheme.BlueBright.copy(alpha = 0.65f), toastShape)
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(msg, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
            }
        }

        if (showShortcuts) {
            PrSearchableShortcutsDialog(onDismiss = { showShortcuts = false })
        }
        if (state.showAiModelBrowser) {
            AiModelBrowserDialog(
                initialTask = state.aiBrowserTask,
                aiStatus = state.aiStatus,
                onSelectInstalled = { task, name -> vm.selectInstalledAiModel(task, name) },
                onDeleteInstalled = { task, name -> vm.deleteInstalledAiModel(task, name) },
                onModelDownloaded = { task, name -> vm.onAiModelDownloaded(task, name) },
                onImportModel = { task ->
                    pendingAiImportHintTask = task
                    aiModelPicker.launch(arrayOf("*/*"))
                },
                onDismiss = { vm.closeAiModelBrowser() }
            )
        }
        val ambigPair = pendingAmbiguousAiImport
        if (ambigPair != null) {
            val (ambigUri, ambigName) = ambigPair
            androidx.compose.ui.window.Dialog(onDismissRequest = { pendingAmbiguousAiImport = null }) {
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
                            PrCompactButton(task.label, accent = false, onClick = {
                                pendingAmbiguousAiImport = null
                                vm.importAiModelFromUri(ambigUri, explicitTask = task)
                            })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        PrCompactButton("Cancel", onClick = { pendingAmbiguousAiImport = null })
                    }
                }
            }
        }
        if (state.showDocExportSheet) {
            val chapterResult = remember(state.markers, state.durationSec, state.markerMetaByTimeKey, state.onlyChapterMarkers) {
                vm.buildChapterExport()
            }
            val lintIssues = remember(state.clips, state.assets) {
                vm.buildSubtitleLintMessages()
            }
            PrDocumentaryExportSheet(
                chaptersText = chapterResult.text,
                chapterWarnings = chapterResult.warnings,
                chapterValid = chapterResult.validForYouTube,
                subtitleIssues = lintIssues,
                onlyChapterMarkers = state.onlyChapterMarkers,
                srtShiftSec = state.srtShiftSec,
                onCopyChapters = { /* clipboard handled inside sheet */ },
                onToggleOnlyChapters = { vm.toggleOnlyChapterMarkers() },
                onImportSrt = { srtImportLauncher.launch(arrayOf("application/x-subrip", "text/plain", "*/*")) },
                onExportSrt = { srtExportLauncher.launch("${state.projectName.ifBlank { "captions" }}.srt") },
                onShiftSrt = { vm.shiftSrtOffset(it) },
                onDismiss = { vm.openDocExportSheet(false) }
            )
        }
        val speedClip = state.selectedClip
        if (showSpeedDialog && speedClip != null) {
            PrSpeedDurationDialog(
                clip = speedClip,
                state = state,
                vm = vm,
                onDismiss = { showSpeedDialog = false }
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Premiere Pro Slim Top Header Bar
// ---------------------------------------------------------------------------

@Composable
private fun PrHeaderBar(
    projectName: String,
    workspace: PremiereWorkspace?,
    canUndo: Boolean,
    canRedo: Boolean,
    isExporting: Boolean,
    exportProgress: Int,
    onBack: () -> Unit,
    onImport: () -> Unit,
    onWorkspace: (PremiereWorkspace) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onChapters: () -> Unit,
    onSave: () -> Unit,
    onShortcuts: () -> Unit,
    onExport: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PrTheme.BgWindowChrome)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // EditPro Adobe-style geometric "Ed" logo badge
            EdLogoBadge(
                size = 22.dp,
                modifier = Modifier.clickable(onClick = onBack)
            )

            Text(
                "Import",
                color = PrTheme.TextSecondary,
                fontSize = 11.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(PrTheme.RadiusControl))
                    .clickable(onClick = onImport)
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            )

            Box(Modifier.width(PrTheme.Hairline).height(16.dp).background(PrTheme.BorderHairline))

            // Workspace switcher tabs (Editing | Color | Effects | Audio | Export)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f).horizontalWheelScroll(rememberScrollState())
            ) {
                PremiereWorkspace.entries.forEach { ws ->
                    val active = ws == workspace
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(PrTheme.RadiusControl))
                            .background(if (active) PrTheme.BlueSoft else Color.Transparent)
                            .clickable { onWorkspace(ws) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            ws.label,
                            color = if (active) PrTheme.BlueTimecode else PrTheme.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    projectName,
                    color = PrTheme.TextDim,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Right utility actions (Undo / Redo pinned & always visible)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(PrTheme.RadiusControl))
                        .background(if (canUndo) PrTheme.BgControl else Color.Transparent)
                        .border(PrTheme.Hairline, if (canUndo) PrTheme.BorderStrong else PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
                        .clickable(enabled = canUndo, onClick = onUndo)
                ) {
                    PrGlyph(PrIcon.UNDO, tint = if (canUndo) PrTheme.TextPrimary else PrTheme.TextDim, size = 12.dp)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(PrTheme.RadiusControl))
                        .background(if (canRedo) PrTheme.BgControl else Color.Transparent)
                        .border(PrTheme.Hairline, if (canRedo) PrTheme.BorderStrong else PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
                        .clickable(enabled = canRedo, onClick = onRedo)
                ) {
                    PrGlyph(PrIcon.REDO, tint = if (canRedo) PrTheme.TextPrimary else PrTheme.TextDim, size = 12.dp)
                }
            }
            PrIconTap(PrIcon.CHAPTERS, tint = PrTheme.TextSecondary, size = 12.dp, onClick = onChapters)
            PrIconTap(PrIcon.KEYBOARD, tint = PrTheme.TextSecondary, size = 12.dp, onClick = onShortcuts)
            PrCompactButton("Save", onClick = onSave)
            PrCompactButton(
                label = if (isExporting) "${exportProgress}%" else "Export",
                accent = true,
                onClick = onExport
            )
        }
        Box(Modifier.fillMaxWidth().height(PrTheme.Hairline).background(PrTheme.BorderHairline))
    }
}

// ---------------------------------------------------------------------------
// Authentic Adobe Premiere Pro Program Monitor (matches program_monitor.png!)
// ---------------------------------------------------------------------------

@Composable
private fun PrProgramMonitor(
    state: EditorUiState,
    vm: EditorViewModel,
    onToggleSafeMargins: () -> Unit,
    onScopesUpdated: (com.editpro.gpu.LumetriScopesMath.ScopeData) -> Unit = {},
    focused: Boolean,
    onFocus: () -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val borderColor = if (focused) PrTheme.BlueFocusBorder else PrTheme.BorderHairline
    val panelShape = RoundedCornerShape(PrTheme.RadiusPanel)
    val fps = state.exportSettings.fps
    var resMenuOpen by remember { mutableStateOf(false) }

    val canvasAspect = when (state.exportSettings.aspect) {
        "portrait" -> 9f / 16f
        "square" -> 1f
        "classic" -> 4f / 3f
        else -> 16f / 9f
    }

    Column(
        modifier = modifier
            .clip(panelShape)
            .background(PrTheme.BgPanel)
            .border(if (focused) 1.25.dp else PrTheme.Hairline, borderColor, panelShape)
            .clickable(onClick = onFocus)
    ) {
        // Header tab
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(27.dp)
                .background(PrTheme.BgPanelHeader)
                .padding(horizontal = 8.dp)
        ) {
            Text(
                "Program: ${state.projectName}",
                style = PrTheme.PanelTabActive,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(6.dp))
            if (state.isPlaying && state.playbackRate != 1.0) {
                Text(
                    "${if (state.playbackRate > 0) "+" else ""}${state.playbackRate.toInt()}x",
                    color = PrTheme.BlueTimecode,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.weight(1f))
            PrToggleChip("Cmp", state.compareEnabled) { vm.toggleCompare() }
            Spacer(Modifier.width(6.dp))
            PrMonitorGuidesMenu(
                config = state.monitorGuideConfig,
                onChange = { vm.setMonitorGuides(it) }
            )
        }

        // Pure black monitor surround with framed GLES 2.0 canvas
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(PrTheme.BgMonitorSurround)
                .padding(horizontal = if (compact) 6.dp else 14.dp, vertical = if (compact) 4.dp else 8.dp)
        ) {
            BoxWithConstraints(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .aspectRatio(canvasAspect)
                    .fillMaxHeight()
                    .background(Color.Black)
                    .border(0.75.dp, Color(0xFF222222))
            ) {
                val canvasWpx = constraints.maxWidth.coerceAtLeast(1).toFloat()
                val canvasHpx = constraints.maxHeight.coerceAtLeast(1).toFloat()

                GpuPreviewView(
                    state = state,
                    activeLook = state.activeLook,
                    activeTransition = state.activeTransition,
                    activeSimpleTransition = state.activeSimpleTransition,
                    previewScale = state.previewScale,
                    playbackRate = state.playbackRate,
                    playheadFlow = vm.playhead,
                    compareEnabled = state.compareEnabled,
                    compareSplitX = state.compareSplitX,
                    scopesEnabled = state.scopesEnabled,
                    onScopesUpdated = onScopesUpdated,
                    modifier = Modifier.fillMaxSize()
                )

                // Live animated text overlays + on-canvas transform (isolated to vm.playhead flow)
                PrMonitorOverlays(
                    state = state,
                    vm = vm,
                    canvasWpx = canvasWpx,
                    canvasHpx = canvasHpx,
                    compact = compact
                )

                // Draggable Before / After Color Comparison wipe line
                if (state.compareEnabled) {
                    val splitX = state.compareSplitX.coerceIn(0.05f, 0.95f)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures { change, _ ->
                                    change.consume()
                                    vm.setCompareSplitX(change.position.x / size.width.coerceAtLeast(1))
                                }
                            }
                    ) {
                        Canvas(Modifier.fillMaxSize()) {
                            val sx = size.width * splitX
                            drawLine(Color.White, Offset(sx, 0f), Offset(sx, size.height), strokeWidth = 2f)
                            drawCircle(Color.White, radius = 9f, center = Offset(sx, size.height / 2f))
                            drawCircle(Color.Black, radius = 6f, center = Offset(sx, size.height / 2f))
                        }
                        Text(
                            "Before",
                            color = Color.White,
                            fontSize = 8.sp,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0x99000000))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                        Text(
                            "After",
                            color = PrTheme.BlueTimecode,
                            fontSize = 8.sp,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0x99000000))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }

                // Program Monitor guides overlay (rule-of-thirds, safe margins, crosshair, crop guides)
                PrMonitorGuidesOverlay(
                    config = state.monitorGuideConfig,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Info Row: Blue timecode · green status dot · Fit · ... · Full/1/2/1/4 · Duration
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .background(PrTheme.BgPanel)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PrLiveTimecode(playheadFlow = vm.playhead, fps = fps, compact = true)
            Box(Modifier.size(6.dp).clip(CircleShape).background(if (state.isPlaying) PrTheme.RenderGreen else PrTheme.TextDim))
            if (!compact) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(PrTheme.BgControl)
                        .border(0.5.dp, PrTheme.BorderStrong, RoundedCornerShape(2.dp))
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                ) {
                    Text("Fit", color = PrTheme.TextSecondary, fontSize = 9.sp)
                }
            }
            Spacer(Modifier.weight(1f))
            // Playback Resolution selector (actually scales decode width in GpuPreviewView!)
            Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(PrTheme.BgControl)
                        .border(0.5.dp, PrTheme.BorderStrong, RoundedCornerShape(2.dp))
                        .clickable { resMenuOpen = true }
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                ) {
                    Text(state.previewResLabel, color = PrTheme.TextSecondary, fontSize = 9.sp)
                    PrGlyph(PrIcon.CHEVRON_DOWN, tint = PrTheme.TextMuted, size = 7.dp)
                }
                PrSquircleMenu(
                    expanded = resMenuOpen,
                    onDismissRequest = { resMenuOpen = false },
                    width = 132.dp,
                    cornerRadius = 12.dp
                ) {
                    listOf("Full", "1/2", "1/4").forEach { label ->
                        PrSquircleMenuItem(label) {
                            vm.setPreviewResolution(label)
                            resMenuOpen = false
                        }
                    }
                }
            }
            Text(formatSmpte(state.durationSec, fps), style = PrTheme.TimecodeDuration)
        }

        // Scrub bar with ticks and blue pentagon playhead (isolated to vm.playhead!)
        PrMonitorScrubBar(
            playheadFlow = vm.playhead,
            durationSec = state.durationSec,
            markInSec = state.markInSec,
            markOutSec = state.markOutSec,
            onSeek = { vm.seek(it) }
        )

        // Centered Premiere Transport Bar
        val safeActive = state.monitorGuideConfig.safeMargins != SafeMarginMode.OFF
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 30.dp else 32.dp)
                .background(PrTheme.BgPanelHeader)
                .padding(horizontal = 8.dp)
        ) {
            if (!compact) {
                PrIconTap(PrIcon.SAFE_MARGINS, tint = if (safeActive) PrTheme.BlueTimecode else PrTheme.TextSecondary, size = 13.dp, activeBg = safeActive, onClick = onToggleSafeMargins)
                Spacer(Modifier.width(6.dp))
                PrIconTap(PrIcon.MARKER, tint = PrTheme.TextSecondary, size = 12.dp) { vm.addMarker() }
                Spacer(Modifier.width(4.dp))
            }
            PrIconTap(PrIcon.MARK_IN, tint = if (state.markInSec != null) PrTheme.BlueTimecode else PrTheme.TextSecondary, size = 12.dp) { vm.setMarkIn() }
            PrIconTap(PrIcon.MARK_OUT, tint = if (state.markOutSec != null) PrTheme.BlueTimecode else PrTheme.TextSecondary, size = 12.dp) { vm.setMarkOut() }
            Spacer(Modifier.width(if (compact) 6.dp else 12.dp))
            PrIconTap(PrIcon.GO_IN, tint = PrTheme.TextSecondary, size = 12.dp) { vm.goToIn() }
            PrIconTap(PrIcon.STEP_BACK, tint = PrTheme.TextSecondary, size = 13.dp) { vm.stepFrames(-1) }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .size(26.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (state.isPlaying) PrTheme.Blue else PrTheme.BgControl)
                    .clickable { vm.togglePlay() }
            ) {
                PrGlyph(if (state.isPlaying) PrIcon.PAUSE else PrIcon.PLAY, tint = Color.White, size = 13.dp)
            }
            PrIconTap(PrIcon.STEP_FWD, tint = PrTheme.TextSecondary, size = 13.dp) { vm.stepFrames(1) }
            PrIconTap(PrIcon.GO_OUT, tint = PrTheme.TextSecondary, size = 12.dp) { vm.goToOut() }
            if (!compact) {
                Spacer(Modifier.width(12.dp))
                PrIconTap(PrIcon.LOOP, tint = if (state.loopPlayback) PrTheme.BlueTimecode else PrTheme.TextSecondary, size = 12.dp, activeBg = state.loopPlayback) { vm.toggleLoopPlayback() }
            }
        }
    }
}

@Composable
private fun PrMonitorOverlays(
    state: EditorUiState,
    vm: EditorViewModel,
    canvasWpx: Float,
    canvasHpx: Float,
    compact: Boolean
) {
    val playheadSec by vm.playhead.collectAsState()
    val activeTexts = remember(playheadSec, state.clips, state.trackStates, state.textLaneByClipId) {
        if (state.trackStates[TimelineTrack.TEXT]?.hidden == true) emptyList()
        else state.resolvedClips
            .filter { rc ->
                rc.clip.track == TimelineTrack.TEXT &&
                    playheadSec >= rc.start && playheadSec <= rc.end
            }
            .sortedBy { rc -> state.textLaneByClipId[rc.clip.id] ?: 0 }
    }

    val activeAdj = remember(playheadSec, state.clips, state.adjustmentClipIds, state.trackStates) {
        state.resolvedClips.any { rc ->
            rc.clip.id in state.adjustmentClipIds &&
                state.trackStates[rc.clip.track]?.hidden != true &&
                playheadSec >= rc.start && playheadSec <= rc.end
        }
    }

    val activeSelectedRc = remember(playheadSec, state.clips, state.selectedClipId, state.trackStates) {
        val selId = state.selectedClipId ?: return@remember null
        state.resolvedClips.firstOrNull { rc ->
            rc.clip.id == selId &&
                rc.clip.track != TimelineTrack.AUDIO &&
                rc.clip.track != TimelineTrack.AUDIO2 &&
                state.trackStates[rc.clip.track]?.hidden != true &&
                state.trackStates[rc.clip.track]?.locked != true &&
                playheadSec >= rc.start && playheadSec <= rc.end
        }
    }

    if (activeAdj) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp)
        ) {
            Text(
                "ADJ",
                color = Color.White,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .clip(RoundedCornerShape(3.dp))
                    .background(PrTheme.PurpleAdj.copy(alpha = 0.85f))
                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
            )
        }
    }

    if (activeSelectedRc != null && activeSelectedRc.clip.track != TimelineTrack.TEXT && !state.compareEnabled) {
        PrPreviewTransformOverlay(
            rc = activeSelectedRc,
            playheadSec = playheadSec,
            canvasWpx = canvasWpx,
            canvasHpx = canvasHpx,
            vm = vm
        )
    }

    activeTexts.forEach { rc ->
        val localT = (playheadSec - rc.start).coerceAtLeast(0.0)
        val dur = max(0.1, rc.duration)
        val progress = (localT / dur).coerceIn(0.0, 1.0)
        val anim = TimelineEngine.animatedProps(rc.clip, localT)
        val styleMeta = state.textStyleByClipId[rc.clip.id]
        val textColor = remember(rc.clip.textColor) {
            runCatching { Color(android.graphics.Color.parseColor(rc.clip.textColor)) }.getOrDefault(Color.White)
        }
        val strokeColor = remember(rc.clip.strokeColor) {
            runCatching { Color(android.graphics.Color.parseColor(rc.clip.strokeColor)) }.getOrDefault(Color.Black)
        }
        val baseScale = if (compact) 0.40f else 0.56f
        val fontFamily = remember(state.fontIdByClipId[rc.clip.id], state.customFonts) {
            com.editpro.fonts.EditorFontLibrary.composeFontFamily(state.fontIdByClipId[rc.clip.id], state.customFonts)
        }

        val rawText = rc.clip.text.ifEmpty { "Title" }
        var animAlpha = 1f
        var animYOffsetPx = 0f
        var animScaleMul = 1f
        val shownText = when (styleMeta?.animIn?.lowercase()) {
            "typewriter" -> TitleTemplates.typewriterSlice(rawText, progress)
            "fade-up", "fade_up" -> {
                val (a, yFrac) = TitleTemplates.captionFadeUpOffset(progress, dur)
                animAlpha = a
                animYOffsetPx = yFrac * canvasHpx
                rawText
            }
            "pop" -> {
                val (a, s) = TitleTemplates.captionPopTransform(progress, dur)
                animAlpha = a
                animScaleMul = s
                rawText
            }
            else -> rawText
        }

        val align = when (rc.clip.textAlign.lowercase()) {
            "left" -> TextAlign.Start
            "right" -> TextAlign.End
            else -> TextAlign.Center
        }
        val boxAlignment = when (rc.clip.verticalPosition.lowercase()) {
            "top" -> when (rc.clip.textAlign.lowercase()) {
                "left" -> Alignment.TopStart
                "right" -> Alignment.TopEnd
                else -> Alignment.TopCenter
            }
            "bottom" -> when (rc.clip.textAlign.lowercase()) {
                "left" -> Alignment.BottomStart
                "right" -> Alignment.BottomEnd
                else -> Alignment.BottomCenter
            }
            else -> when (rc.clip.textAlign.lowercase()) {
                "left" -> Alignment.CenterStart
                "right" -> Alignment.CenterEnd
                else -> Alignment.Center
            }
        }
        val fontWeight = when {
            rc.clip.fontWeight >= 900 -> FontWeight.Black
            rc.clip.fontWeight >= 700 -> FontWeight.Bold
            rc.clip.fontWeight >= 500 -> FontWeight.Medium
            else -> FontWeight.Normal
        }
        val finalAlpha = ((anim.opacity / 100.0).toFloat() * animAlpha).coerceIn(0f, 1f)
        val hasBg = !styleMeta?.bgHex.isNullOrBlank() && (styleMeta?.bgAlpha ?: 0f) > 0.01f
        val bgColor = remember(styleMeta?.bgHex, styleMeta?.bgAlpha) {
            styleMeta?.bgHex?.let { hex ->
                runCatching {
                    Color(android.graphics.Color.parseColor(hex)).copy(alpha = styleMeta.bgAlpha.coerceIn(0f, 1f))
                }.getOrNull()
            }
        }
        val shadowStyle = if (styleMeta?.shadow != false || rc.clip.strokeWidth > 0f) {
            Shadow(
                color = if (rc.clip.strokeWidth > 0f) strokeColor.copy(alpha = 0.9f) else Color.Black.copy(alpha = 0.72f),
                offset = Offset(1.5f, 2f),
                blurRadius = if (rc.clip.strokeWidth > 0f) (rc.clip.strokeWidth * 1.1f).coerceAtLeast(2f) else 6f
            )
        } else null

        Box(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 12.dp)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(boxAlignment)
                    .graphicsLayer {
                        translationX = (anim.x / 100.0).toFloat() * canvasWpx
                        translationY = (anim.y / 100.0).toFloat() * canvasHpx + animYOffsetPx
                        rotationZ = anim.rotation.toFloat()
                        scaleX = animScaleMul
                        scaleY = animScaleMul
                        alpha = finalAlpha
                    }
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) {
                        vm.select(rc.clip.id)
                    }
                    .then(
                        if (hasBg && bgColor != null) {
                            Modifier
                                .clip(RoundedCornerShape((styleMeta?.bgRadiusDp ?: 6f).dp))
                                .background(bgColor)
                                .padding(
                                    horizontal = (styleMeta?.bgPadH ?: 10f).dp * 0.7f,
                                    vertical = (styleMeta?.bgPadV ?: 5f).dp * 0.7f
                                )
                        } else Modifier
                    )
            ) {
                if (rc.clip.textGlowStrength > 0.001f) {
                    val glowColor = remember(rc.clip.textGlowColor) {
                        runCatching { Color(android.graphics.Color.parseColor(rc.clip.textGlowColor)) }.getOrDefault(Color.White)
                    }
                    Text(
                        text = shownText,
                        color = glowColor,
                        fontSize = (rc.clip.fontSize * (anim.scale / 100.0).toFloat() * baseScale).coerceAtLeast(6f).sp,
                        fontWeight = fontWeight,
                        fontFamily = fontFamily,
                        textAlign = align,
                        style = TextStyle(
                            shadow = Shadow(
                                color = glowColor,
                                offset = Offset.Zero,
                                blurRadius = rc.clip.textGlowStrength.coerceIn(0f, 1f) * 26f
                            )
                        )
                    )
                }
                Text(
                    text = shownText,
                    color = textColor,
                    fontSize = (rc.clip.fontSize * (anim.scale / 100.0).toFloat() * baseScale).coerceAtLeast(6f).sp,
                    fontWeight = fontWeight,
                    fontFamily = fontFamily,
                    textAlign = align,
                    style = TextStyle(shadow = shadowStyle)
                )
            }
        }
    }

    if (activeSelectedRc != null && activeSelectedRc.clip.track == TimelineTrack.TEXT && !state.compareEnabled) {
        PrPreviewTransformOverlay(
            rc = activeSelectedRc,
            playheadSec = playheadSec,
            canvasWpx = canvasWpx,
            canvasHpx = canvasHpx,
            vm = vm
        )
    }
}

@Composable
private fun PrMonitorScrubBar(
    playheadFlow: kotlinx.coroutines.flow.StateFlow<Double>,
    durationSec: Double,
    markInSec: Double?,
    markOutSec: Double?,
    onSeek: (Double) -> Unit
) {
    val playheadSec by playheadFlow.collectAsState()
    val pentagon = remember { Path() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(16.dp)
            .background(PrTheme.BgPanelDeep)
            .pointerInput(durationSec) {
                detectTapGestures { pos ->
                    val frac = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onSeek(frac * durationSec)
                }
            }
            .pointerInput(durationSec) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onSeek(frac * durationSec)
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val ticks = 48
            for (i in 0..ticks) {
                val x = (i / ticks.toFloat()) * w
                val tall = i % 8 == 0
                drawLine(PrTheme.BorderStrong, Offset(x, h - (if (tall) 9f else 5f)), Offset(x, h - 1f), 1f)
            }
            val dur = max(0.01, durationSec)
            if (markInSec != null || markOutSec != null) {
                val x1 = ((markInSec ?: 0.0) / dur).toFloat().coerceIn(0f, 1f) * w
                val x2 = ((markOutSec ?: dur) / dur).toFloat().coerceIn(0f, 1f) * w
                drawRect(PrTheme.InOutShade, Offset(x1, 0f), Size(max(2f, x2 - x1), h))
            }
            val phX = (playheadSec / dur).toFloat().coerceIn(0f, 1f) * w
            pentagon.reset()
            pentagon.moveTo(phX - 5f, 1f)
            pentagon.lineTo(phX + 5f, 1f)
            pentagon.lineTo(phX + 5f, 8f)
            pentagon.lineTo(phX, 14f)
            pentagon.lineTo(phX - 5f, 8f)
            pentagon.close()
            drawPath(pentagon, PrTheme.BlueTimecode)
        }
    }
}

@Composable
private fun PrPreviewTransformOverlay(
    rc: com.editpro.model.ResolvedClip,
    playheadSec: Double,
    canvasWpx: Float,
    canvasHpx: Float,
    vm: EditorViewModel
) {
    val anim = TimelineEngine.animatedProps(rc.clip, (playheadSec - rc.start).coerceAtLeast(0.0))
    val isText = rc.clip.track == TimelineTrack.TEXT
    val density = androidx.compose.ui.platform.LocalDensity.current
    val cornerHitPx = with(density) { 20.dp.toPx() }
    val bodyPadPx = with(density) { 10.dp.toPx() }
    val handleSizePx = with(density) { 7.dp.toPx() }
    val strokePx = with(density) { 1.25.dp.toPx() }
    val latestAnim by rememberUpdatedState(anim)
    val latestW by rememberUpdatedState(canvasWpx)
    val latestH by rememberUpdatedState(canvasHpx)
    val latestVm by rememberUpdatedState(vm)

    var dragging by remember(rc.clip.id) { mutableStateOf(false) }
    var dragMode by remember(rc.clip.id) { mutableStateOf(0) } // 0=none, 1=move, 2=scale
    var startCenter by remember(rc.clip.id) { mutableStateOf(Offset.Zero) }
    var startPos by remember(rc.clip.id) { mutableStateOf(Offset.Zero) }
    var startX by remember(rc.clip.id) { mutableStateOf(0.0) }
    var startY by remember(rc.clip.id) { mutableStateOf(0.0) }
    var startScale by remember(rc.clip.id) { mutableStateOf(100.0) }
    var startDist by remember(rc.clip.id) { mutableFloatStateOf(1f) }

    val sc = (anim.scale / 100.0).toFloat().coerceIn(0.10f, 3.0f)
    val cx = canvasWpx / 2f + (anim.x / 100.0).toFloat() * canvasWpx
    val cy = canvasHpx / 2f + (anim.y / 100.0).toFloat() * canvasHpx
    val minBoxW = with(density) { 44.dp.toPx() }
    val minBoxH = with(density) { 28.dp.toPx() }
    val boxW = max(minBoxW, canvasWpx * (if (isText) 0.44f else 1f) * sc)
    val boxH = max(minBoxH, canvasHpx * (if (isText) 0.20f else 1f) * sc)
    val halfW = boxW / 2f
    val halfH = boxH / 2f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(rc.clip.id) {
                detectTapGestures(
                    onDoubleTap = {
                        latestVm.snap()
                        latestVm.updateAnimatedProperty(
                            { it.copy(x = 0.0, y = 0.0, scale = 100.0) },
                            { it.copy(x = 0.0, y = 0.0, scale = 100.0) }
                        )
                    }
                )
            }
            .pointerInput(rc.clip.id) {
                detectDragGestures(
                    onDragStart = { pos ->
                        val a = latestAnim
                        val w = latestW
                        val h = latestH
                        val s = (a.scale / 100.0).toFloat().coerceIn(0.10f, 3.0f)
                        val cX = w / 2f + (a.x / 100.0).toFloat() * w
                        val cY = h / 2f + (a.y / 100.0).toFloat() * h
                        val hW = max(minBoxW, w * (if (isText) 0.44f else 1f) * s) / 2f
                        val hH = max(minBoxH, h * (if (isText) 0.20f else 1f) * s) / 2f

                        val corners = listOf(
                            Offset(cX - hW, cY - hH),
                            Offset(cX + hW, cY - hH),
                            Offset(cX - hW, cY + hH),
                            Offset(cX + hW, cY + hH)
                        )
                        val hitCorner = corners.any { hypot(pos.x - it.x, pos.y - it.y) <= cornerHitPx }
                        val hitBody = abs(pos.x - cX) <= hW + bodyPadPx && abs(pos.y - cY) <= hH + bodyPadPx
                        if (!hitCorner && !hitBody) {
                            dragMode = 0
                            dragging = false
                            return@detectDragGestures
                        }

                        latestVm.snap()
                        startCenter = Offset(cX, cY)
                        startPos = pos
                        startX = a.x
                        startY = a.y
                        startScale = a.scale
                        startDist = hypot(pos.x - cX, pos.y - cY).coerceAtLeast(16f)
                        dragMode = if (hitCorner) 2 else 1
                        dragging = true
                    },
                    onDragEnd = {
                        dragging = false
                        dragMode = 0
                    },
                    onDragCancel = {
                        dragging = false
                        dragMode = 0
                    },
                    onDrag = { change, _ ->
                        if (dragMode == 0) return@detectDragGestures
                        change.consume()
                        val w = latestW.coerceAtLeast(1f)
                        val h = latestH.coerceAtLeast(1f)
                        if (dragMode == 1) {
                            val newX = (startX + ((change.position.x - startPos.x) / w) * 100.0).coerceIn(-100.0, 100.0)
                            val newY = (startY + ((change.position.y - startPos.y) / h) * 100.0).coerceIn(-100.0, 100.0)
                            latestVm.updateAnimatedProperty(
                                { it.copy(x = newX, y = newY) },
                                { it.copy(x = newX, y = newY) }
                            )
                        } else if (dragMode == 2) {
                            val curDist = hypot(change.position.x - startCenter.x, change.position.y - startCenter.y)
                            val ratio = (curDist / startDist).coerceIn(0.05f, 8f)
                            val newScale = (startScale * ratio).coerceIn(10.0, 300.0)
                            latestVm.updateAnimatedProperty(
                                { it.copy(scale = newScale) },
                                { it.copy(scale = newScale) }
                            )
                        }
                    }
                )
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val topLeft = Offset(cx - halfW, cy - halfH)
            val outlineColor = if (dragging) PrTheme.BlueTimecode else PrTheme.BlueBright.copy(alpha = 0.72f)
            drawRect(
                color = outlineColor,
                topLeft = topLeft,
                size = Size(boxW, boxH),
                style = Stroke(width = if (dragging) strokePx * 1.4f else strokePx)
            )
            // Center crosshair anchor dot
            drawCircle(outlineColor, radius = handleSizePx * 0.35f, center = Offset(cx, cy))
            // 4 corner resize handles
            listOf(
                Offset(cx - halfW, cy - halfH),
                Offset(cx + halfW, cy - halfH),
                Offset(cx - halfW, cy + halfH),
                Offset(cx + halfW, cy + halfH)
            ).forEach { corner ->
                drawRect(Color.White, Offset(corner.x - handleSizePx / 2f, corner.y - handleSizePx / 2f), Size(handleSizePx, handleSizePx))
                drawRect(PrTheme.BlueBright, Offset(corner.x - handleSizePx / 2f, corner.y - handleSizePx / 2f), Size(handleSizePx, handleSizePx), style = Stroke(strokePx))
            }
        }

        if (dragging) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(PrTheme.RadiusControl))
                    .background(PrTheme.BgMenuFrosted)
                    .border(PrTheme.Hairline, PrTheme.BlueBright.copy(alpha = 0.65f), RoundedCornerShape(PrTheme.RadiusControl))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    "X ${anim.x.roundToInt()}  Y ${anim.y.roundToInt()}  ${anim.scale.roundToInt()}%",
                    color = PrTheme.BlueTimecode,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Draggable Panel Splitters
// ---------------------------------------------------------------------------

@Composable
private fun PrVerticalSplitter(onDragDelta: (Float) -> Unit) {
    Box(
        modifier = Modifier
            .width(5.dp)
            .fillMaxHeight()
            .pointerHoverIcon(PointerIcon.Default)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDragDelta(dragAmount.x)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.width(1.dp).height(28.dp).background(PrTheme.BorderStrong))
    }
}

@Composable
private fun PrHorizontalSplitter(onDragDelta: (Float) -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(5.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDragDelta(dragAmount.y)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.width(36.dp).height(1.dp).background(PrTheme.BorderStrong))
    }
}

/** Converts a Compose KeyEvent into the normalized key name expected by [mapPremiereShortcut]. */
private fun keyEventToName(event: androidx.compose.ui.input.key.KeyEvent): String {
    return when (val k = event.key) {
        Key.A -> "a"
        Key.B -> "b"
        Key.C -> "c"
        Key.D -> "d"
        Key.E -> "e"
        Key.F -> "f"
        Key.G -> "g"
        Key.H -> "h"
        Key.I -> "i"
        Key.J -> "j"
        Key.K -> "k"
        Key.L -> "l"
        Key.M -> "m"
        Key.N -> "n"
        Key.O -> "o"
        Key.P -> "p"
        Key.Q -> "q"
        Key.R -> "r"
        Key.S -> "s"
        Key.T -> "t"
        Key.U -> "u"
        Key.V -> "v"
        Key.W -> "w"
        Key.X -> "x"
        Key.Y -> "y"
        Key.Z -> "z"
        Key.Zero -> "0"
        Key.One -> "1"
        Key.Two -> "2"
        Key.Three -> "3"
        Key.Four -> "4"
        Key.Five -> "5"
        Key.Six -> "6"
        Key.Seven -> "7"
        Key.Eight -> "8"
        Key.Nine -> "9"
        Key.Spacebar -> "space"
        Key.Delete -> "delete"
        Key.Backspace -> "backspace"
        Key.DirectionLeft -> "left"
        Key.DirectionRight -> "right"
        Key.DirectionUp -> "up"
        Key.DirectionDown -> "down"
        Key.MoveHome -> "home"
        Key.MoveEnd -> "end"
        Key.Backslash -> "\\"
        Key.Slash -> "/"
        Key.Equals -> "="
        Key.Minus -> "-"
        Key.NumPadSubtract -> "-"
        Key.NumPadAdd -> "+"
        Key.Plus -> "+"
        Key.NumPadEquals -> "="
        Key.F1 -> "f1"
        Key.F9 -> "f9"
        Key.LeftBracket -> "["
        Key.RightBracket -> "]"
        Key.Comma -> ","
        Key.Period -> "."
        Key.Semicolon -> ";"
        Key.Apostrophe -> "'"
        Key.Grave -> "`"
        Key.Enter, Key.NumPadEnter -> "enter"
        Key.Escape -> "escape"
        Key.Tab -> "tab"
        else -> {
            val cp = event.utf16CodePoint
            if (cp in 32..126) cp.toChar().lowercaseChar().toString()
            else k.toString().substringAfterLast("Key: ").substringAfterLast("Key.").trim().lowercase()
        }
    }
}
