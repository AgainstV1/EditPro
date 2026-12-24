package com.editpro.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.editpro.audio.AudioMixMath
import com.editpro.audio.LiveAudioEngine
import com.editpro.effects.EffectDefinition
import com.editpro.effects.EffectKind
import com.editpro.effects.EffectLibrary
import com.editpro.gpu.GpuVideoExporter
import com.editpro.media.GalleryPublisher
import com.editpro.media.MediaEngine
import com.editpro.media.NativeVideoExporter
import com.editpro.model.ExportSettings
import com.editpro.model.MediaAsset
import com.editpro.model.ProjectSerializer
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineMarker
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import com.editpro.model.generateUid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class EditorUiState(
    val projectName: String = "Untitled",
    val assets: List<MediaAsset> = emptyList(),
    val clips: List<TimelineClip> = emptyList(),
    val trackStates: Map<TimelineTrack, TrackState> = TimelineTrack.entries.associateWith { TrackState() },
    val markers: List<TimelineMarker> = emptyList(),
    val playheadSec: Double = 0.0,
    val isPlaying: Boolean = false,
    val durationSec: Double = 0.0,
    val selectedClipId: String? = null,
    val isExporting: Boolean = false,
    val exportProgress: Int = 0,
    val exportStatus: String = "",
    val toast: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val exportSettings: ExportSettings = ExportSettings(),
    val effects: List<EffectDefinition> = emptyList(),
    val effectErrors: List<String> = emptyList(),
    val simpleTransitions: List<com.editpro.gpu.SimpleTransition> = emptyList(),
    val keyframePresets: List<com.editpro.presets.KeyframePreset> = emptyList(),
    val activeLookId: String? = null,
    val activeTransitionId: String? = null,
    val activeSimpleTransitionId: String? = null,
    val textLaneByClipId: Map<String, Int> = emptyMap(),
    val useGpuExport: Boolean = true,
    // EditPro / Premiere Pro workflow state
    val snapEnabled: Boolean = true,
    val linkedSelection: Boolean = true,
    val targetedTracks: Set<TimelineTrack> = setOf(TimelineTrack.VIDEO, TimelineTrack.AUDIO),
    val syncLockedTracks: Set<TimelineTrack> = TimelineTrack.entries.toSet(),
    val sourcePatchVideo: TimelineTrack = TimelineTrack.VIDEO,
    val sourcePatchAudio: TimelineTrack = TimelineTrack.AUDIO,
    val markInSec: Double? = null,
    val markOutSec: Double? = null,
    val playbackRate: Double = 1.0,
    val loopPlayback: Boolean = false,
    val previewResLabel: String = "Full",
    val previewScale: Float = 1f,
    val clipboardClip: TimelineClip? = null,
    val copiedAttributes: TimelineClip? = null,
    // Premiere Pro: Markers colors, Lumetri Scopes, Comparison wipe, History panel
    val markerColorByTimeKey: Map<Long, Int> = emptyMap(),
    val scopesEnabled: Boolean = false,
    val scopesMode: com.editpro.model.ScopesMode = com.editpro.model.ScopesMode.PARADE,
    val compareEnabled: Boolean = false,
    val compareSplitX: Float = 0.5f,
    val historyUndoLabels: List<String> = emptyList(),
    val historyRedoLabels: List<String> = emptyList(),
    // Text fonts (built-in + imported .ttf/.otf)
    val customFonts: List<com.editpro.fonts.EditorFont> = emptyList(),
    val fontIdByClipId: Map<String, String> = emptyMap()
) {
    val assetsById: Map<String, MediaAsset> get() = assets.associateBy { it.id }
    val resolvedClips: List<ResolvedClip> get() = TimelineEngine.starts(clips, assetsById)
    val selectedClip: TimelineClip? get() = clips.find { it.id == selectedClipId }
    val playheadResolved: List<ResolvedClip>
        get() = resolvedClips.filter { playheadSec >= it.start && playheadSec <= it.end }
    val activeLook: EffectDefinition?
        get() = effects.firstOrNull { it.id == activeLookId && it.kind == EffectKind.LOOK }
    val activeTransition: EffectDefinition?
        get() = effects.firstOrNull { it.id == activeTransitionId && it.kind == EffectKind.TRANSITION }
    val activeSimpleTransition: com.editpro.gpu.SimpleTransition?
        get() = simpleTransitions.firstOrNull { it.id == activeSimpleTransitionId }
}

private data class HistoryEntry(val label: String, val state: EditorUiState)

class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private val _ui = MutableStateFlow(EditorUiState())
    val ui: StateFlow<EditorUiState> = _ui.asStateFlow()

    /** Separate high-frequency playhead flow so 90Hz playback does NOT recompose the full editor tree. */
    private val _playhead = MutableStateFlow(0.0)
    val playhead: StateFlow<Double> = _playhead.asStateFlow()

    private val liveAudioEngine = LiveAudioEngine()
    val audioMeters: StateFlow<AudioMixMath.AudioMeterLevels> = liveAudioEngine.meterLevels

    private val undoStack = ArrayDeque<HistoryEntry>()
    private val redoStack = ArrayDeque<HistoryEntry>()
    private var playJob: Job? = null
    private var exportJob: Job? = null
    private var toastJob: Job? = null

    private var playAnchorSec = 0.0
    private var playAnchorNanos = 0L

    init {
        val loaded = EffectLibrary.load(application)
        val loadedTransitions = com.editpro.gpu.SimpleTransitionLibrary.load(application)
        val loadedPresets = com.editpro.presets.KeyframePresetLibrary.load(application)
        val loadedFonts = com.editpro.fonts.EditorFontLibrary.loadCustom(application)
        _ui.value = _ui.value.copy(
            effects = loaded.effects,
            effectErrors = loaded.errors,
            simpleTransitions = loadedTransitions.transitions,
            keyframePresets = loadedPresets.presets,
            customFonts = loadedFonts
        )
        viewModelScope.launch {
            var lastClips: List<ResolvedClip>? = null
            var lastAssets: Map<String, MediaAsset>? = null
            var lastTracks: Map<TimelineTrack, TrackState>? = null
            var lastRate = 1.0
            _ui.collect { s ->
                if (s.resolvedClips !== lastClips ||
                    s.assetsById !== lastAssets ||
                    s.trackStates !== lastTracks ||
                    s.playbackRate != lastRate
                ) {
                    lastClips = s.resolvedClips
                    lastAssets = s.assetsById
                    lastTracks = s.trackStates
                    lastRate = s.playbackRate
                    liveAudioEngine.updateState(
                        LiveAudioEngine.Snapshot(
                            isPlaying = s.isPlaying,
                            playheadSec = s.playheadSec,
                            playbackRate = s.playbackRate,
                            clips = s.resolvedClips,
                            assetsById = s.assetsById,
                            trackStates = s.trackStates
                        )
                    )
                } else {
                    liveAudioEngine.updatePlayhead(s.playheadSec, s.isPlaying)
                }
            }
        }
    }

    override fun onCleared() {
        liveAudioEngine.release()
        super.onCleared()
    }

    fun setLook(id: String?) {
        _ui.value = _ui.value.copy(activeLookId = id)
    }

    fun setTransition(id: String?) {
        _ui.value = _ui.value.copy(
            activeTransitionId = id,
            activeSimpleTransitionId = if (id != null) null else _ui.value.activeSimpleTransitionId
        )
        if (id != null) {
            val fx = _ui.value.activeTransition
            if (fx != null) {
                jumpPlayheadToNearestCutIfFar(fx.durationSec)
                toast("${fx.name} · %.1fs".format(fx.durationSec))
            }
        }
    }

    /**
     * Writes a keyframe preset into the selected clip. The clip's existing keyframes are replaced,
     * because a preset is a complete animation for the clip rather than a layer on top of one.
     */
    fun applyKeyframePreset(preset: com.editpro.presets.KeyframePreset) {
        val s = _ui.value
        val clip = s.selectedClip
        if (clip == null) { toast("Select a clip first"); return }
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        val dur = TimelineEngine.clipDuration(clip, s.assetsById)
        if (dur <= 0.0) { toast("Clip has no length"); return }

        val span = when (preset.anchor) {
            com.editpro.presets.PresetAnchor.FULL -> dur
            com.editpro.presets.PresetAnchor.HEAD,
            com.editpro.presets.PresetAnchor.TAIL -> preset.spanSec.coerceIn(0.1, dur)
        }
        val startAt = if (preset.anchor == com.editpro.presets.PresetAnchor.TAIL) dur - span else 0.0

        snap("Preset ${preset.label}")
        val base = clip.filters
        val kfs = preset.keys.map { k ->
            com.editpro.model.Keyframe(
                time = (startAt + k.at * span).coerceIn(0.0, dur),
                scale = k.scale ?: clip.scale,
                opacity = k.opacity ?: clip.opacity,
                rotation = k.rotation ?: clip.rotation,
                x = k.x ?: clip.x,
                y = k.y ?: clip.y,
                filters = base.copy(
                    brightness = k.brightness ?: base.brightness,
                    contrast = k.contrast ?: base.contrast,
                    saturation = k.saturation ?: base.saturation,
                    temperature = k.temperature ?: base.temperature,
                    vignette = k.vignette ?: base.vignette
                )
            )
        }.sortedBy { it.time }

        updateSelected { it.copy(keyframes = kfs) }
        toast(preset.label)
    }

    fun setSimpleTransition(id: String?) {
        _ui.value = _ui.value.copy(
            activeSimpleTransitionId = id,
            activeTransitionId = if (id != null) null else _ui.value.activeTransitionId
        )
        if (id != null) {
            val tr = _ui.value.activeSimpleTransition
            if (tr != null) {
                jumpPlayheadToNearestCutIfFar(tr.durationSec)
                toast("${tr.label} · %.1fs".format(tr.durationSec))
            }
        }
    }

    private fun jumpPlayheadToNearestCutIfFar(durationSec: Double) {
        val s = _ui.value
        val half = max(0.08, durationSec / 2.0)
        val cuts = mutableListOf<Double>()
        listOf(TimelineTrack.VIDEO, TimelineTrack.VIDEO2, TimelineTrack.OVERLAY).forEach { tr ->
            if (s.trackStates[tr]?.hidden == true) return@forEach
            val list = s.resolvedClips.filter { it.clip.track == tr }.sortedBy { it.start }
            for (i in 0 until list.size - 1) {
                val cut = list[i].end
                if (abs(list[i + 1].start - cut) <= 0.40) cuts.add(cut)
            }
        }
        if (cuts.isNotEmpty()) {
            val nearest = cuts.minByOrNull { abs(it - s.playheadSec) } ?: return
            if (abs(nearest - s.playheadSec) > half) {
                seek(nearest)
            }
        } else {
            val first = s.resolvedClips.firstOrNull { it.clip.track.isVisual } ?: return
            if (s.playheadSec > first.start + durationSec && s.playheadSec < first.end - durationSec) {
                seek(first.start + durationSec * 0.25)
            }
        }
    }

    fun setTextLane(clipId: String, lane: Int) {
        val clamped = lane.coerceIn(0, 1)
        _ui.value = _ui.value.copy(textLaneByClipId = _ui.value.textLaneByClipId + (clipId to clamped))
    }

    fun setUseGpuExport(enabled: Boolean) {
        _ui.value = _ui.value.copy(useGpuExport = enabled)
    }

    // ---------------------------------------------------------------- Premiere Pro helpers

    fun toggleScopes() {
        _ui.value = _ui.value.copy(scopesEnabled = !_ui.value.scopesEnabled)
    }

    fun setScopesMode(mode: com.editpro.model.ScopesMode) {
        _ui.value = _ui.value.copy(scopesMode = mode, scopesEnabled = true)
    }

    fun toggleCompare() {
        val next = !_ui.value.compareEnabled
        _ui.value = _ui.value.copy(compareEnabled = next)
        toast(if (next) "Compare: ON" else "Compare: OFF")
    }

    fun setCompareSplitX(fraction: Float) {
        _ui.value = _ui.value.copy(compareSplitX = fraction.coerceIn(0.05f, 0.95f))
    }

    fun setClipSpeed(clipId: String, speed: Double) {
        val s = _ui.value
        val clip = s.clips.find { it.id == clipId } ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        val clamped = speed.coerceIn(0.25, 4.0)
        snap("Speed %.2fx".format(clamped))
        _ui.value = _ui.value.copy(
            clips = _ui.value.clips.map { if (it.id == clipId) it.copy(speed = clamped) else it }
        )
        recalc()
        toast("Speed %.0f%%".format(clamped * 100.0))
    }

    // ---------------------------------------------------------------- AI presets & custom fonts

    fun importAssetFromUri(uri: Uri) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val text = withContext(Dispatchers.IO) {
                runCatching { app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            }
            if (text.isNullOrBlank()) { toast("Unreadable MotionPro file"); return@launch }
            val format = runCatching { org.json.JSONObject(text).optString("format", "") }.getOrDefault("")
            when (format) {
                "editpro-effect" -> when (val r = EffectLibrary.importEffect(app, text)) {
                    is com.editpro.effects.EffectParseResult.Ok -> {
                        val loaded = EffectLibrary.load(app)
                        _ui.value = _ui.value.copy(effects = loaded.effects, effectErrors = loaded.errors)
                        toast("Imported ${r.effect.name} from MotionPro")
                    }
                    is com.editpro.effects.EffectParseResult.Failed -> {
                        toast(r.errors.firstOrNull() ?: "Invalid effect JSON")
                    }
                }
                "editpro-transition" -> when (val r = com.editpro.gpu.SimpleTransitionLibrary.importTransition(app, text)) {
                    is com.editpro.gpu.SimpleTransitionLibrary.Result.Ok -> {
                        val loaded = com.editpro.gpu.SimpleTransitionLibrary.load(app)
                        _ui.value = _ui.value.copy(simpleTransitions = loaded.transitions)
                        toast("Imported ${r.transition.label} from MotionPro")
                    }
                    is com.editpro.gpu.SimpleTransitionLibrary.Result.Failed -> {
                        toast(r.errors.firstOrNull() ?: "Invalid transition JSON")
                    }
                }
                else -> importPresetFromUri(uri)
            }
        }
    }

    fun importPresetFromUri(uri: Uri) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val text = withContext(Dispatchers.IO) {
                runCatching { app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            }
            if (text.isNullOrBlank()) { toast("Unreadable file"); return@launch }
            when (val r = com.editpro.presets.KeyframePresetLibrary.importPreset(app, text)) {
                is com.editpro.presets.KeyframePresetLibrary.Result.Ok -> {
                    val refreshed = com.editpro.presets.KeyframePresetLibrary.load(app)
                    _ui.value = _ui.value.copy(keyframePresets = refreshed.presets)
                    toast("Imported ${r.preset.label}")
                }
                is com.editpro.presets.KeyframePresetLibrary.Result.Failed -> {
                    toast(r.errors.firstOrNull() ?: "Invalid preset JSON")
                }
            }
        }
    }

    fun deleteImportedPreset(presetId: String) {
        val app = getApplication<Application>()
        if (com.editpro.presets.KeyframePresetLibrary.deleteImported(app, presetId)) {
            val refreshed = com.editpro.presets.KeyframePresetLibrary.load(app)
            _ui.value = _ui.value.copy(keyframePresets = refreshed.presets)
            toast("Deleted preset")
        }
    }

    fun setClipFont(clipId: String, fontId: String) {
        snap("Font")
        _ui.value = _ui.value.copy(fontIdByClipId = _ui.value.fontIdByClipId + (clipId to fontId))
    }

    fun importFontFromUri(uri: Uri) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val result = withContext(Dispatchers.IO) {
                com.editpro.fonts.EditorFontLibrary.importFont(app, uri)
            }
            result.onSuccess { font ->
                val list = com.editpro.fonts.EditorFontLibrary.loadCustom(app)
                val sel = _ui.value.selectedClip
                val nextMap = if (sel != null && sel.track == TimelineTrack.TEXT) {
                    _ui.value.fontIdByClipId + (sel.id to font.id)
                } else {
                    _ui.value.fontIdByClipId
                }
                _ui.value = _ui.value.copy(customFonts = list, fontIdByClipId = nextMap)
                toast("Added ${font.label}")
            }.onFailure { err ->
                toast(err.message ?: "Invalid font")
            }
        }
    }

    fun deleteCustomFont(fontId: String) {
        val app = getApplication<Application>()
        if (com.editpro.fonts.EditorFontLibrary.deleteCustom(app, fontId)) {
            val list = com.editpro.fonts.EditorFontLibrary.loadCustom(app)
            val cleaned = _ui.value.fontIdByClipId.filterValues { it != fontId }
            _ui.value = _ui.value.copy(customFonts = list, fontIdByClipId = cleaned)
            toast("Deleted font")
        }
    }

    // ---------------------------------------------------------------- history

    private fun refreshHistoryLabels() {
        _ui.value = _ui.value.copy(
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
            historyUndoLabels = undoStack.map { it.label },
            historyRedoLabels = redoStack.reversed().map { it.label }
        )
    }

    fun snap(label: String = "Edit") {
        undoStack.addLast(HistoryEntry(label, _ui.value.copy(toast = null, isExporting = false, exportProgress = 0, playheadSec = _playhead.value)))
        while (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
        refreshHistoryLabels()
    }

    private fun restoreSnapshot(target: EditorUiState) {
        val cur = _ui.value
        _playhead.value = target.playheadSec
        _ui.value = target.copy(
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
            historyUndoLabels = undoStack.map { it.label },
            historyRedoLabels = redoStack.reversed().map { it.label },
            effects = cur.effects,
            effectErrors = cur.effectErrors,
            simpleTransitions = cur.simpleTransitions,
            keyframePresets = cur.keyframePresets,
            customFonts = cur.customFonts,
            useGpuExport = cur.useGpuExport,
            clipboardClip = cur.clipboardClip,
            copiedAttributes = cur.copiedAttributes,
            snapEnabled = cur.snapEnabled,
            previewResLabel = cur.previewResLabel,
            previewScale = cur.previewScale,
            scopesEnabled = cur.scopesEnabled,
            scopesMode = cur.scopesMode,
            compareEnabled = cur.compareEnabled,
            compareSplitX = cur.compareSplitX
        )
        recalc()
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        val cur = _ui.value
        redoStack.addLast(HistoryEntry(previous.label, cur.copy(toast = null, playheadSec = _playhead.value)))
        restoreSnapshot(previous.state)
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        val cur = _ui.value
        undoStack.addLast(HistoryEntry(next.label, cur.copy(toast = null, playheadSec = _playhead.value)))
        restoreSnapshot(next.state)
    }

    /** Jump directly to an undo index (`0..undoStack.size - 1`) or redo index from the History panel. */
    fun jumpToUndoIndex(index: Int) {
        if (index !in undoStack.indices) return
        val steps = undoStack.size - index
        repeat(steps) { undo() }
    }

    fun jumpToRedoIndex(index: Int) {
        val count = redoStack.size
        if (index !in 0 until count) return
        repeat(index + 1) { redo() }
    }

    fun toggleSnap() {
        val next = !_ui.value.snapEnabled
        _ui.value = _ui.value.copy(snapEnabled = next)
        toast(if (next) "Snap: ON" else "Snap: OFF")
    }

    fun toggleLinkedSelection() {
        val next = !_ui.value.linkedSelection
        _ui.value = _ui.value.copy(linkedSelection = next)
        toast(if (next) "Linked Selection: ON" else "Linked Selection: OFF")
    }

    fun toggleLoopPlayback() {
        val next = !_ui.value.loopPlayback
        _ui.value = _ui.value.copy(loopPlayback = next)
        toast(if (next) "Loop: ON" else "Loop: OFF")
    }

    fun setPreviewResolution(label: String) {
        val scale = when (label) {
            "1/4" -> 0.25f
            "1/2" -> 0.50f
            else -> 1f
        }
        _ui.value = _ui.value.copy(previewResLabel = label, previewScale = scale)
    }

    fun toggleTrackTarget(track: TimelineTrack) {
        val cur = _ui.value.targetedTracks
        val next = if (track in cur) cur - track else cur + track
        _ui.value = _ui.value.copy(targetedTracks = next)
    }

    fun toggleSyncLock(track: TimelineTrack) {
        val cur = _ui.value.syncLockedTracks
        val next = if (track in cur) cur - track else cur + track
        _ui.value = _ui.value.copy(syncLockedTracks = next)
    }

    fun setSourcePatch(track: TimelineTrack) {
        if (track.isVisual) _ui.value = _ui.value.copy(sourcePatchVideo = track)
        else if (track.isAudio) _ui.value = _ui.value.copy(sourcePatchAudio = track)
    }

    fun toggleTrackLock(track: TimelineTrack) {
        val cur = _ui.value.trackStates[track] ?: TrackState()
        _ui.value = _ui.value.copy(trackStates = _ui.value.trackStates + (track to cur.copy(locked = !cur.locked)))
    }

    fun toggleTrackHidden(track: TimelineTrack) {
        val cur = _ui.value.trackStates[track] ?: TrackState()
        _ui.value = _ui.value.copy(trackStates = _ui.value.trackStates + (track to cur.copy(hidden = !cur.hidden)))
    }

    fun toggleTrackMute(track: TimelineTrack) {
        val cur = _ui.value.trackStates[track] ?: TrackState()
        _ui.value = _ui.value.copy(trackStates = _ui.value.trackStates + (track to cur.copy(muted = !cur.muted)))
    }

    fun toggleTrackSolo(track: TimelineTrack) {
        val cur = _ui.value.trackStates[track] ?: TrackState()
        _ui.value = _ui.value.copy(trackStates = _ui.value.trackStates + (track to cur.copy(solo = !cur.solo)))
    }

    private fun markerKey(timeSec: Double): Long = kotlin.math.round(timeSec * 1000.0).toLong()

    fun addMarker(colorIndex: Int = 0) {
        snap("Add Marker")
        val t = _playhead.value
        val m = TimelineMarker(time = t, label = "M${_ui.value.markers.size + 1}")
        val key = markerKey(t)
        _ui.value = _ui.value.copy(
            playheadSec = t,
            markers = (_ui.value.markers + m).sortedBy { it.time },
            markerColorByTimeKey = _ui.value.markerColorByTimeKey + (key to (colorIndex % 6))
        )
        toast("Marker added")
    }

    fun updateMarkerLabel(index: Int, label: String) {
        val list = _ui.value.markers
        if (index !in list.indices) return
        snap("Rename Marker")
        val next = list.mapIndexed { i, m -> if (i == index) m.copy(label = label.trim().ifEmpty { "M${i + 1}" }) else m }
        _ui.value = _ui.value.copy(markers = next)
    }

    fun cycleMarkerColor(index: Int) {
        val m = _ui.value.markers.getOrNull(index) ?: return
        val key = markerKey(m.time)
        val nextColor = ((_ui.value.markerColorByTimeKey[key] ?: 0) + 1) % 6
        _ui.value = _ui.value.copy(markerColorByTimeKey = _ui.value.markerColorByTimeKey + (key to nextColor))
    }

    fun deleteMarker(index: Int) {
        val list = _ui.value.markers
        if (index !in list.indices) return
        snap("Delete Marker")
        val removed = list[index]
        _ui.value = _ui.value.copy(
            markers = list.filterIndexed { i, _ -> i != index },
            markerColorByTimeKey = _ui.value.markerColorByTimeKey - markerKey(removed.time)
        )
    }

    fun clearMarkers() {
        if (_ui.value.markers.isEmpty()) return
        snap("Clear Markers")
        _ui.value = _ui.value.copy(markers = emptyList(), markerColorByTimeKey = emptyMap())
        toast("Markers cleared")
    }

    fun jumpMarker(direction: Int) {
        val sorted = _ui.value.markers.sortedBy { it.time }
        if (sorted.isEmpty()) { toast("No markers"); return }
        val t = _playhead.value
        val target = if (direction > 0) {
            sorted.firstOrNull { it.time > t + 0.02 } ?: sorted.first()
        } else {
            sorted.lastOrNull { it.time < t - 0.02 } ?: sorted.last()
        }
        seek(target.time)
        toast(target.label)
    }

    fun addSolidColor(hex: String = "#1E293B", name: String = "Color Matte") {
        snap()
        val asset = MediaAsset(
            id = generateUid(),
            name = name,
            kind = com.editpro.model.AssetKind.COLOR,
            durationSec = 4.0,
            colorHex = hex
        )
        val end = _ui.value.resolvedClips.filter { it.clip.track == TimelineTrack.VIDEO }.maxOfOrNull { it.end } ?: 0.0
        val clip = TimelineClip(
            id = generateUid(),
            assetId = asset.id,
            track = TimelineTrack.VIDEO,
            startAt = end,
            trimIn = 0.0,
            trimOut = 4.0,
            label = name
        )
        _ui.value = _ui.value.copy(
            assets = _ui.value.assets + asset,
            clips = _ui.value.clips + clip,
            selectedClipId = clip.id
        )
        recalc()
        toast("Added $name")
    }

    fun stepFrames(frames: Int) {
        val fps = _ui.value.exportSettings.fps.coerceIn(24, 60)
        seek(_playhead.value + frames.toDouble() / fps)
    }

    fun removeKeyframeAt(index: Int) {
        val clip = _ui.value.selectedClip ?: return
        if (index !in clip.keyframes.indices) return
        snap("Remove Keyframe")
        updateSelected { c -> c.copy(keyframes = c.keyframes.filterIndexed { i, _ -> i != index }) }
    }

    private fun recalc() {
        val s = _ui.value
        val dur = TimelineEngine.calcProjectDuration(s.clips, s.assetsById)
        val clampedPh = min(_playhead.value, max(0.0, dur))
        if (clampedPh != _playhead.value) _playhead.value = clampedPh
        _ui.value = s.copy(durationSec = dur, playheadSec = clampedPh)
    }

    private fun toast(message: String) {
        toastJob?.cancel()
        _ui.value = _ui.value.copy(toast = message)
        toastJob = viewModelScope.launch {
            delay(2200)
            if (_ui.value.toast == message) _ui.value = _ui.value.copy(toast = null)
        }
    }

    // ------------------------------------------------------------------ media

    fun importMedia(uris: List<Uri>, targetBin: String? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var added = 0
            for (uri in uris) {
                val raw = withContext(Dispatchers.IO) {
                    MediaEngine.importMediaUri(getApplication(), uri)
                }
                if (raw != null) {
                    val asset = if (targetBin != null) raw.copy(bin = targetBin) else raw
                    _ui.value = _ui.value.copy(assets = _ui.value.assets + asset)
                    added++
                }
            }
            val dest = if (targetBin != null) " → $targetBin" else ""
            toast(if (added == 1) "1 imported$dest" else "$added imported$dest")
        }
    }

    fun addToTimeline(asset: MediaAsset) {
        snap()
        val s = _ui.value
        val track = if (asset.kind.id == "audio") s.sourcePatchAudio else s.sourcePatchVideo
        val end = s.resolvedClips.filter { it.clip.track == track }.maxOfOrNull { it.end } ?: 0.0
        val clip = TimelineClip(
            id = generateUid(),
            assetId = asset.id,
            track = track,
            startAt = end,
            trimIn = 0.0,
            trimOut = asset.durationSec,
            label = asset.name
        )
        _ui.value = s.copy(clips = s.clips + clip, selectedClipId = clip.id)
        recalc()
    }

    /** Places [asset] directly onto [track] at [startAtSec] (used by Project Bin drag-and-drop). */
    fun addAssetAt(
        asset: MediaAsset,
        track: TimelineTrack,
        startAtSec: Double,
        scalePxPerSec: Double = 42.0
    ) {
        val s = _ui.value
        val resolvedTrack = PremiereEditOps.resolveDropTrack(
            asset = asset,
            rawTrack = track,
            sourcePatchVideo = s.sourcePatchVideo,
            sourcePatchAudio = s.sourcePatchAudio
        )
        if (s.trackStates[resolvedTrack]?.locked == true) { toast("Track is locked"); return }
        snap()
        val start = TimelineEngine.resolveTimelineStart(
            desired = max(0.0, startAtSec),
            duration = max(0.1, asset.durationSec),
            track = resolvedTrack,
            clipId = "",
            scalePxPerSec = scalePxPerSec,
            direction = 0.0,
            allClips = s.clips,
            assetsById = s.assetsById,
            playhead = s.playheadSec,
            magneticSnap = s.snapEnabled
        )
        val clip = TimelineClip(
            id = generateUid(),
            assetId = asset.id,
            track = resolvedTrack,
            startAt = start,
            trimIn = 0.0,
            trimOut = asset.durationSec,
            label = asset.name
        )
        _ui.value = s.copy(clips = s.clips + clip, selectedClipId = clip.id)
        recalc()
        toast("Dropped ${asset.name} on ${resolvedTrack.label}")
    }

    fun addText(lane: Int = 0) {
        snap()
        val s = _ui.value
        val start = s.playheadSec
        val targetLane = lane.coerceIn(0, 1)
        val clip = TimelineClip(
            id = generateUid(),
            track = TimelineTrack.TEXT,
            startAt = start,
            trimIn = 0.0,
            trimOut = 3.0,
            text = "Title",
            label = if (targetLane == 1) "Title 2" else "Title"
        )
        _ui.value = s.copy(
            clips = s.clips + clip,
            selectedClipId = clip.id,
            textLaneByClipId = s.textLaneByClipId + (clip.id to targetLane)
        )
        recalc()
    }

    // -------------------------------------------------------------- selection

    fun select(id: String?) {
        _ui.value = _ui.value.copy(selectedClipId = id)
    }

    fun updateSelected(mutate: (TimelineClip) -> TimelineClip) {
        val id = _ui.value.selectedClipId ?: return
        _ui.value = _ui.value.copy(
            clips = _ui.value.clips.map { if (it.id == id) mutate(it) else it }
        )
        recalc()
    }

    /**
     * Premiere-style **Auto-Keyframe** update:
     * - If the clip has no keyframes, updates the base clip properties directly.
     * - If keyframes are active (stopwatch ON), updates an existing keyframe near the
     *   playhead or inserts a new keyframe at `playheadSec - clip.startAt`.
     */
    fun updateAnimatedProperty(
        mutateClip: (TimelineClip) -> TimelineClip,
        mutateKeyframe: (com.editpro.model.Keyframe) -> com.editpro.model.Keyframe
    ) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) return
        val updated = PremiereEditOps.applyAutoKeyframe(
            clip = clip,
            playheadSec = _playhead.value,
            assetsById = s.assetsById,
            mutateClip = mutateClip,
            mutateKeyframe = mutateKeyframe
        )
        updateSelected { updated }
    }

    fun retimeKeyframe(index: Int, newLocalTimeSec: Double) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) return
        if (index !in clip.keyframes.indices) return
        val (updated, _) = PremiereEditOps.retimeKeyframe(clip, index, newLocalTimeSec, s.assetsById)
        updateSelected { updated }
    }

    fun clearAllKeyframes() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        if (clip.keyframes.isEmpty()) return
        snap()
        val anim = TimelineEngine.animatedProps(clip, (s.playheadSec - clip.startAt).coerceAtLeast(0.0))
        updateSelected {
            it.copy(
                keyframes = emptyList(),
                scale = anim.scale,
                opacity = anim.opacity,
                rotation = anim.rotation,
                x = anim.x,
                y = anim.y,
                filters = anim.filters
            )
        }
        toast("Keyframes cleared")
    }

    fun copyAttributes() {
        val clip = _ui.value.selectedClip ?: return
        _ui.value = _ui.value.copy(copiedAttributes = clip)
        toast("Copied attributes from ${clip.label}")
    }

    fun pasteAttributes() {
        val s = _ui.value
        val src = s.copiedAttributes ?: run { toast("Copy attributes first"); return }
        val target = s.selectedClip ?: return
        if (s.trackStates[target.track]?.locked == true) { toast("Track is locked"); return }
        snap()
        updateSelected {
            it.copy(
                scale = src.scale,
                x = src.x,
                y = src.y,
                rotation = src.rotation,
                opacity = src.opacity,
                flipH = src.flipH,
                flipV = src.flipV,
                filters = src.filters,
                speed = src.speed
            )
        }
        toast("Pasted attributes")
    }

    fun sendSelectedToTrack(targetTrack: TimelineTrack) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Source track locked"); return }
        if (s.trackStates[targetTrack]?.locked == true) { toast("Target track locked"); return }
        if (clip.track.isAudio != targetTrack.isAudio) { toast("Incompatible track type"); return }
        if (clip.track.isVisual != targetTrack.isVisual) { toast("Incompatible track type"); return }
        if (clip.track == targetTrack) return
        snap()
        moveClip(clip.id, targetTrack, clip.startAt)
        toast("Moved to ${targetTrack.label}")
    }

    fun joinThroughEdit(leftId: String, rightId: String) {
        val s = _ui.value
        val left = s.clips.find { it.id == leftId } ?: return
        val right = s.clips.find { it.id == rightId } ?: return
        if (s.trackStates[left.track]?.locked == true) { toast("Track is locked"); return }
        if (left.assetId == null || left.assetId != right.assetId || left.track != right.track) return
        val leftEnd = left.startAt + TimelineEngine.clipDuration(left, s.assetsById)
        val adjacent = abs(leftEnd - right.startAt) <= 0.01
        val continuous = abs(left.trimOut - right.trimIn) <= 0.02
        val sameSpeed = abs(left.speed - right.speed) <= 0.001
        if (!adjacent || !continuous || !sameSpeed) return
        snap()
        val merged = left.copy(trimOut = right.trimOut)
        _ui.value = s.copy(
            clips = s.clips.filterNot { it.id == rightId }.map { if (it.id == leftId) merged else it },
            selectedClipId = merged.id
        )
        recalc()
        toast("Joined through edit")
    }

    fun resetClipTransform() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        snap()
        updateSelected { it.copy(scale = 100.0, x = 0.0, y = 0.0, rotation = 0.0, opacity = 100.0, flipH = false, flipV = false) }
        toast("Reset Motion: ${clip.label}")
    }

    fun resetClipColor() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        snap()
        updateSelected { it.copy(filters = com.editpro.model.ClipFilters()) }
        toast("Reset Lumetri Color")
    }

    fun toggleKeyframeAtPlayhead() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        val dur = TimelineEngine.clipDuration(clip, s.assetsById)
        val localT = (_playhead.value - clip.startAt).coerceIn(0.0, max(0.0, dur))
        val existingIdx = PremiereEditOps.nearestKeyframeIndex(clip.keyframes, localT)
        snap(if (existingIdx >= 0) "Remove Keyframe" else "Add Keyframe")
        if (existingIdx >= 0) {
            updateSelected { c -> c.copy(keyframes = c.keyframes.filterIndexed { i, _ -> i != existingIdx }) }
            toast("Keyframe removed")
        } else {
            val anim = TimelineEngine.animatedProps(clip, localT)
            val kf = com.editpro.model.Keyframe(
                time = localT,
                scale = anim.scale,
                opacity = anim.opacity,
                rotation = anim.rotation,
                x = anim.x,
                y = anim.y,
                filters = anim.filters
            )
            updateSelected { c -> c.copy(keyframes = (c.keyframes + kf).sortedBy { it.time }) }
            toast("Keyframe added")
        }
    }

    fun jumpKeyframe(direction: Int) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (clip.keyframes.isEmpty()) return
        val localT = _playhead.value - clip.startAt
        val sorted = clip.keyframes.map { it.time }.sorted()
        val targetLocal = if (direction < 0) {
            sorted.lastOrNull { it < localT - 0.02 } ?: sorted.first()
        } else {
            sorted.firstOrNull { it > localT + 0.02 } ?: sorted.last()
        }
        seek(clip.startAt + targetLocal)
    }

    fun moveClip(id: String, track: TimelineTrack, startAt: Double, scalePxPerSec: Double = 42.0) {
        val s = _ui.value
        if (s.trackStates[track]?.locked == true) return
        val moved = s.clips.find { it.id == id } ?: return
        if (s.trackStates[moved.track]?.locked == true) return
        val dur = TimelineEngine.clipDuration(moved, s.assetsById)
        val resolved = TimelineEngine.resolveTimelineStart(
            desired = max(0.0, startAt),
            duration = dur,
            track = track,
            clipId = id,
            scalePxPerSec = scalePxPerSec,
            direction = startAt - moved.startAt,
            allClips = s.clips,
            assetsById = s.assetsById,
            playhead = s.playheadSec,
            magneticSnap = s.snapEnabled
        )
        _ui.value = s.copy(
            clips = s.clips.map { if (it.id == id) it.copy(track = track, startAt = resolved) else it }
        )
        recalc()
    }

    fun trimClip(id: String, newStart: Double, newEnd: Double) {
        val s = _ui.value
        val target = s.clips.find { it.id == id } ?: return
        if (s.trackStates[target.track]?.locked == true) return
        _ui.value = s.copy(
            clips = s.clips.map { c ->
                if (c.id != id) return@map c
                val deltaStart = newStart - c.startAt
                val newTrimIn = (c.trimIn + deltaStart * c.speed).coerceAtLeast(0.0)
                val span = max(0.1, (newEnd - newStart) * c.speed)
                c.copy(startAt = max(0.0, newStart), trimIn = newTrimIn, trimOut = newTrimIn + span)
            }
        )
        recalc()
    }

    fun rippleTrimTail(id: String, newEnd: Double) {
        val s = _ui.value
        val target = s.clips.find { it.id == id } ?: return
        if (s.trackStates[target.track]?.locked == true) return
        _ui.value = s.copy(clips = PremiereEditOps.rippleTrimTail(s.clips, id, newEnd, s.assetsById))
        recalc()
    }

    fun rollingEdit(leftId: String, rightId: String, cutSec: Double) {
        val s = _ui.value
        _ui.value = s.copy(clips = PremiereEditOps.rollingEdit(s.clips, leftId, rightId, cutSec, s.assetsById))
        recalc()
    }

    fun slipClip(id: String, deltaSec: Double) {
        val s = _ui.value
        val target = s.clips.find { it.id == id } ?: return
        if (s.trackStates[target.track]?.locked == true) return
        _ui.value = s.copy(
            clips = s.clips.map { if (it.id == id) PremiereEditOps.slipClip(it, deltaSec, s.assetsById) else it }
        )
        recalc()
    }

    fun rateStretchClip(id: String, newEnd: Double) {
        val s = _ui.value
        val target = s.clips.find { it.id == id } ?: return
        if (s.trackStates[target.track]?.locked == true) return
        _ui.value = s.copy(
            clips = s.clips.map { if (it.id == id) PremiereEditOps.rateStretch(it, newEnd, s.assetsById) else it }
        )
        recalc()
    }

    // ---------------------------------------------------------------- editing

    fun splitClipAt(clipId: String, timeSec: Double) {
        val s = _ui.value
        val clip = s.clips.find { it.id == clipId } ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        val split = PremiereEditOps.splitClip(clip, timeSec, s.assetsById) ?: run {
            toast("Click inside the clip to split")
            return
        }
        snap()
        _ui.value = _ui.value.copy(
            clips = s.clips.flatMap { if (it.id == clip.id) listOf(split.first, split.second) else listOf(it) },
            selectedClipId = split.second.id
        )
        recalc()
        toast("Razor cut")
    }

    fun splitAtPlayhead() {
        val s = _ui.value
        val t = _playhead.value
        val selected = s.selectedClip
        if (selected != null) {
            splitClipAt(selected.id, t)
            return
        }
        // Fallback like Premiere Ctrl+K: cut clips under playhead on targeted tracks
        razorAtTime(t, s.targetedTracks)
    }

    fun razorAllAtPlayhead() {
        razorAtTime(_playhead.value, null)
    }

    private fun razorAtTime(timeSec: Double, tracks: Set<TimelineTrack>?) {
        val s = _ui.value
        var cuts = 0
        var lastRight: String? = null
        val newClips = s.clips.flatMap { c ->
            val allowed = (tracks == null || c.track in tracks) && s.trackStates[c.track]?.locked != true
            val pair = if (allowed) PremiereEditOps.splitClip(c, timeSec, s.assetsById) else null
            if (pair != null) {
                cuts++
                lastRight = pair.second.id
                listOf(pair.first, pair.second)
            } else listOf(c)
        }
        if (cuts == 0) {
            toast("No clip at playhead")
            return
        }
        snap(if (cuts == 1) "Split Clip" else "Split ($cuts)")
        _ui.value = _ui.value.copy(clips = newClips, selectedClipId = lastRight ?: s.selectedClipId)
        recalc()
        toast(if (cuts == 1) "Add Edit (1 cut)" else "Add Edit ($cuts cuts)")
    }

    fun trimHeadToPlayhead() {
        val s = _ui.value
        val t = _playhead.value
        val target = s.selectedClip ?: s.resolvedClips.firstOrNull { t >= it.start && t <= it.end && it.clip.track in s.targetedTracks }?.clip ?: return
        val updated = PremiereEditOps.rippleTrimHeadToPlayhead(s.clips, target.id, t, s.assetsById)
        if (updated === s.clips) { toast("Move playhead inside clip"); return }
        snap("Ripple Trim Head")
        _ui.value = _ui.value.copy(clips = updated, selectedClipId = target.id)
        recalc()
        toast("Ripple trim head (Q)")
    }

    fun trimTailToPlayhead() {
        val s = _ui.value
        val t = _playhead.value
        val target = s.selectedClip ?: s.resolvedClips.firstOrNull { t >= it.start && t <= it.end && it.clip.track in s.targetedTracks }?.clip ?: return
        val updated = PremiereEditOps.rippleTrimTailToPlayhead(s.clips, target.id, t, s.assetsById)
        if (updated === s.clips) { toast("Move playhead inside clip"); return }
        snap("Ripple Trim Tail")
        _ui.value = _ui.value.copy(clips = updated, selectedClipId = target.id)
        recalc()
        toast("Ripple trim tail (W)")
    }

    fun deleteSelected() {
        val id = _ui.value.selectedClipId ?: return
        val clip = _ui.value.selectedClip ?: return
        if (_ui.value.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        snap()
        _ui.value = _ui.value.copy(
            clips = _ui.value.clips.filterNot { it.id == id },
            selectedClipId = null
        )
        recalc()
    }

    fun duplicateSelected() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        snap()
        val resolved = s.resolvedClips.find { it.clip.id == clip.id }
        val copy = clip.copy(id = generateUid(), startAt = resolved?.end ?: clip.startAt)
        _ui.value = s.copy(clips = s.clips + copy, selectedClipId = copy.id)
        recalc()
    }

    fun copySelected() {
        val clip = _ui.value.selectedClip ?: return
        _ui.value = _ui.value.copy(clipboardClip = clip)
        toast("Copied ${clip.label}")
    }

    fun cutSelected() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        _ui.value = s.copy(clipboardClip = clip)
        deleteSelected()
        toast("Cut ${clip.label}")
    }

    fun pasteAtPlayhead() {
        val s = _ui.value
        val src = s.clipboardClip ?: return
        if (s.trackStates[src.track]?.locked == true) { toast("Track is locked"); return }
        snap()
        val copy = src.copy(id = generateUid(), startAt = s.playheadSec)
        _ui.value = s.copy(clips = s.clips + copy, selectedClipId = copy.id)
        recalc()
        toast("Pasted ${src.label}")
    }

    fun rippleDeleteSelected() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        val resolved = s.resolvedClips.find { it.clip.id == clip.id } ?: return
        val gap = resolved.duration
        snap()
        _ui.value = _ui.value.copy(
            clips = s.clips.filterNot { it.id == clip.id }.map { c ->
                if (c.track == clip.track && c.startAt >= resolved.end) c.copy(startAt = max(0.0, c.startAt - gap)) else c
            },
            selectedClipId = null
        )
        recalc()
        toast("Ripple delete")
    }

    // ------------------------------------------------------------- in/out & nav

    fun setMarkIn() {
        val s = _ui.value
        val t = _playhead.value.coerceIn(0.0, max(0.0, s.durationSec))
        val out = s.markOutSec?.takeIf { it > t }
        _ui.value = s.copy(
            markInSec = t,
            markOutSec = out,
            exportSettings = s.exportSettings.copy(rangeInSec = t, rangeOutSec = out)
        )
        toast("Mark In")
    }

    fun setMarkOut() {
        val s = _ui.value
        val t = _playhead.value.coerceIn(0.0, max(0.0, s.durationSec))
        val inp = s.markInSec?.takeIf { it < t }
        _ui.value = s.copy(
            markInSec = inp,
            markOutSec = t,
            exportSettings = s.exportSettings.copy(rangeInSec = inp, rangeOutSec = t)
        )
        toast("Mark Out")
    }

    fun clearInOut() {
        val s = _ui.value
        _ui.value = s.copy(
            markInSec = null,
            markOutSec = null,
            exportSettings = s.exportSettings.copy(rangeInSec = null, rangeOutSec = null)
        )
        toast("Cleared In / Out")
    }

    fun goToIn() { _ui.value.markInSec?.let { seek(it) } ?: seek(0.0) }
    fun goToOut() { _ui.value.markOutSec?.let { seek(it) } ?: seek(_ui.value.durationSec) }

    fun jumpPrevEdit() {
        val s = _ui.value
        val pts = PremiereEditOps.editPoints(s.clips, s.assetsById, s.targetedTracks.ifEmpty { null })
        seek(PremiereEditOps.prevEditPoint(pts, _playhead.value))
    }

    fun jumpNextEdit() {
        val s = _ui.value
        val pts = PremiereEditOps.editPoints(s.clips, s.assetsById, s.targetedTracks.ifEmpty { null })
        seek(PremiereEditOps.nextEditPoint(pts, _playhead.value, s.durationSec))
    }

    // -------------------------------------------------------------- transport

    fun seek(seconds: Double) {
        val clamped = seconds.coerceIn(0.0, max(0.0, _ui.value.durationSec))
        _playhead.value = clamped
        if (!_ui.value.isPlaying) {
            _ui.value = _ui.value.copy(playheadSec = clamped)
        }
        liveAudioEngine.notifySeek(clamped)
        if (_ui.value.isPlaying) {
            playAnchorSec = clamped
            playAnchorNanos = System.nanoTime()
            lastWrittenPlayhead = clamped
        }
    }

    /**
     * Premiere **J / K / L** dynamic shuttle:
     * - `-1` (J): reverse 1x → 2x → 4x
     * - `0` (K): stop
     * - `+1` (L): forward 1x → 2x → 4x
     */
    fun shuttle(direction: Int) {
        val s = _ui.value
        if (direction == 0) {
            pause()
            _ui.value = _ui.value.copy(playbackRate = 1.0, playheadSec = _playhead.value)
            return
        }
        val nextRate = if (!s.isPlaying) {
            direction.toDouble()
        } else if ((direction > 0 && s.playbackRate > 0) || (direction < 0 && s.playbackRate < 0)) {
            val mag = when {
                abs(s.playbackRate) < 1.5 -> 2.0
                abs(s.playbackRate) < 3.0 -> 4.0
                else -> 4.0
            }
            direction * mag
        } else {
            direction.toDouble()
        }
        _ui.value = s.copy(playbackRate = nextRate, playheadSec = _playhead.value)
        toast("Shuttle ${if (nextRate > 0) "+" else ""}${nextRate.toInt()}x")
        startPlayback(nextRate)
    }

    fun togglePlay() {
        val s = _ui.value
        if (s.isPlaying) { pause(); return }
        _ui.value = s.copy(playbackRate = 1.0, playheadSec = _playhead.value)
        startPlayback(1.0)
    }

    @Volatile
    private var lastFrameClockNanos: Long = 0L

    /** Called on each Choreographer `withFrameNanos` VSync pulse for locked 90Hz/120Hz playback. */
    fun advancePlaybackFrame(nowNanos: Long) {
        if (!_ui.value.isPlaying) return
        lastFrameClockNanos = nowNanos
        stepPlayback(nowNanos)
    }

    private var lastWrittenPlayhead = 0.0

    private fun stepPlayback(nowNanos: Long): Boolean {
        val cur = _ui.value
        if (!cur.isPlaying) return false
        val r = cur.playbackRate
        val curPh = _playhead.value
        if (abs(curPh - lastWrittenPlayhead) > 0.05) {
            playAnchorSec = curPh
            playAnchorNanos = nowNanos
        }
        val elapsed = (nowNanos - playAnchorNanos) / 1_000_000_000.0
        val next = playAnchorSec + elapsed * r
        val boundStart = cur.markInSec ?: 0.0
        val boundEnd = cur.markOutSec ?: cur.durationSec
        if (r > 0 && next >= boundEnd) {
            if (cur.loopPlayback && boundEnd > boundStart) {
                playAnchorSec = boundStart
                playAnchorNanos = nowNanos
                _playhead.value = boundStart
                liveAudioEngine.updatePlayhead(boundStart, true)
                lastWrittenPlayhead = boundStart
            } else {
                _playhead.value = boundEnd
                liveAudioEngine.updatePlayhead(boundEnd, false)
                _ui.value = cur.copy(playheadSec = boundEnd, isPlaying = false, playbackRate = 1.0)
                return false
            }
        } else if (r < 0 && next <= boundStart) {
            if (cur.loopPlayback && boundEnd > boundStart) {
                playAnchorSec = boundEnd
                playAnchorNanos = nowNanos
                _playhead.value = boundEnd
                liveAudioEngine.updatePlayhead(boundEnd, true)
                lastWrittenPlayhead = boundEnd
            } else {
                _playhead.value = boundStart
                liveAudioEngine.updatePlayhead(boundStart, false)
                _ui.value = cur.copy(playheadSec = boundStart, isPlaying = false, playbackRate = 1.0)
                return false
            }
        } else {
            val clamped = next.coerceIn(0.0, max(0.0, cur.durationSec))
            if (abs(clamped - curPh) >= 0.001) {
                _playhead.value = clamped
                liveAudioEngine.updatePlayhead(clamped, true)
                lastWrittenPlayhead = clamped
            }
        }
        return true
    }

    private fun startPlayback(rate: Double) {
        val s = _ui.value
        if (s.durationSec <= 0.0) { toast("Add a clip first"); return }
        var startPos = _playhead.value
        if (rate > 0 && startPos >= s.durationSec - 0.02) {
            startPos = s.markInSec ?: 0.0
        } else if (rate < 0 && startPos <= 0.02) {
            startPos = s.markOutSec ?: s.durationSec
        }
        _playhead.value = startPos
        playAnchorSec = startPos
        playAnchorNanos = System.nanoTime()
        lastWrittenPlayhead = startPos
        lastFrameClockNanos = 0L
        _ui.value = _ui.value.copy(playheadSec = startPos, isPlaying = true, playbackRate = rate)
        playJob?.cancel()
        playJob = viewModelScope.launch {
            while (isActive && _ui.value.isPlaying) {
                delay(10) // 90Hz+ safe fallback when UI frame clock is inactive
                val now = System.nanoTime()
                if (now - lastFrameClockNanos > 25_000_000L) {
                    if (!stepPlayback(now)) break
                }
            }
        }
    }

    private fun pause() {
        playJob?.cancel()
        playJob = null
        val t = _playhead.value
        liveAudioEngine.updatePlayhead(t, false)
        _ui.value = _ui.value.copy(isPlaying = false, playheadSec = t)
    }

    // ----------------------------------------------------------------- export

    fun setExportSettings(settings: ExportSettings) {
        _ui.value = _ui.value.copy(exportSettings = settings)
    }

    fun export() {
        val s = _ui.value
        if (s.isExporting) return
        if (s.clips.isEmpty()) { toast("Nothing to export"); return }
        pause()
        _ui.value = s.copy(isExporting = true, exportProgress = 0, exportStatus = "Preparing")
        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            val result = try {
                val cur = _ui.value
                if (cur.useGpuExport) {
                    GpuVideoExporter.exportProjectToMp4(
                        context = getApplication(),
                        projectName = cur.projectName,
                        clips = cur.clips,
                        assetsById = cur.assetsById,
                        trackStates = cur.trackStates,
                        settings = cur.exportSettings,
                        activeLook = cur.activeLook,
                        activeTransition = cur.activeTransition,
                        activeSimpleTransition = cur.activeSimpleTransition,
                        fontIdByClipId = cur.fontIdByClipId,
                        customFonts = cur.customFonts
                    ) { pct, status ->
                        _ui.value = _ui.value.copy(exportProgress = pct, exportStatus = status)
                    }
                } else {
                    NativeVideoExporter.exportProjectToMp4(
                        context = getApplication(),
                        projectName = cur.projectName,
                        clips = cur.clips,
                        assetsById = cur.assetsById,
                        trackStates = cur.trackStates,
                        settings = cur.exportSettings
                    ) { pct, status ->
                        _ui.value = _ui.value.copy(exportProgress = pct, exportStatus = status)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _ui.value = _ui.value.copy(isExporting = false, exportStatus = "Cancelled")
                throw e
            } catch (error: Exception) {
                com.editpro.media.ExportResult(
                    success = false,
                    message = error.message ?: "Export failed"
                )
            }
            val file = result.outputFile
            if (result.success && file != null) {
                val published = withContext(Dispatchers.IO) {
                    runCatching { GalleryPublisher.publish(getApplication(), file, "${_ui.value.projectName}.mp4") }
                }
                _ui.value = _ui.value.copy(
                    isExporting = false,
                    exportProgress = 100,
                    exportStatus = if (published.isSuccess) "Saved to Photos" else "Saved to app storage"
                )
                toast("Export complete")
            } else {
                _ui.value = _ui.value.copy(
                    isExporting = false,
                    exportStatus = result.message.ifBlank { "Export failed" }
                )
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        _ui.value = _ui.value.copy(isExporting = false, exportStatus = "Cancelled")
    }

    // ---------------------------------------------------------------- project

    fun setProjectName(name: String) {
        _ui.value = _ui.value.copy(projectName = name)
    }

    private fun projectFile(): File =
        File(getApplication<Application>().filesDir, "projects/${_ui.value.projectName.safe()}.filmcraft").also {
            it.parentFile?.mkdirs()
        }

    fun saveProject(): Boolean {
        val s = _ui.value
        val json = ProjectSerializer.serializeProject(
            name = s.projectName,
            settings = com.editpro.model.ProjectSettings(),
            clips = s.clips,
            markers = s.markers,
            assets = s.assets
        )
        return runCatching {
            val file = projectFile()
            file.writeText(json)
            toast("Saved")
            true
        }.getOrDefault(false)
    }

    fun loadProject(name: String) {
        viewModelScope.launch {
            val file = File(getApplication<Application>().filesDir, "projects/${name.safe()}.filmcraft")
            if (!file.exists()) { toast("Project not found"); return@launch }
            val loaded = withContext(Dispatchers.IO) {
                runCatching { ProjectSerializer.deserializeProject(file.readText()) }.getOrNull()
            }
            if (loaded == null) { toast("Could not open project"); return@launch }
            val prev = _ui.value
            undoStack.clear()
            redoStack.clear()
            _playhead.value = 0.0
            _ui.value = EditorUiState(
                projectName = loaded.name,
                assets = loaded.assets,
                clips = loaded.clips,
                markers = loaded.markers,
                playheadSec = 0.0,
                effects = prev.effects,
                effectErrors = prev.effectErrors,
                simpleTransitions = prev.simpleTransitions,
                keyframePresets = prev.keyframePresets,
                customFonts = prev.customFonts,
                useGpuExport = prev.useGpuExport
            )
            recalc()
            toast("Opened ${loaded.name}")
        }
    }

    fun newProject() {
        pause()
        val prev = _ui.value
        undoStack.clear()
        redoStack.clear()
        _playhead.value = 0.0
        _ui.value = EditorUiState(
            effects = prev.effects,
            effectErrors = prev.effectErrors,
            simpleTransitions = prev.simpleTransitions,
            keyframePresets = prev.keyframePresets,
            customFonts = prev.customFonts,
            useGpuExport = prev.useGpuExport
        )
    }

    fun listProjects(): List<String> {
        val dir = File(getApplication<Application>().filesDir, "projects")
        return dir.listFiles { f -> f.extension == "filmcraft" }
            ?.map { it.nameWithoutExtension }
            ?.sorted()
            ?: emptyList()
    }

    fun deleteProject(name: String) {
        File(getApplication<Application>().filesDir, "projects/${name.safe()}.filmcraft").delete()
    }

    private fun String.safe() = replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().ifEmpty { "Untitled" }
}
