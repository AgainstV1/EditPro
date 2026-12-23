package com.editpro.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
    val activeLookId: String? = null,
    val activeTransitionId: String? = null,
    val useGpuExport: Boolean = true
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
}

class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private val _ui = MutableStateFlow(EditorUiState())
    val ui: StateFlow<EditorUiState> = _ui.asStateFlow()

    private val undoStack = ArrayDeque<EditorUiState>()
    private val redoStack = ArrayDeque<EditorUiState>()
    private var playJob: Job? = null
    private var exportJob: Job? = null
    private var toastJob: Job? = null

    private var playAnchorSec = 0.0
    private var playAnchorNanos = 0L

    init {
        val loaded = EffectLibrary.load(application)
        _ui.value = _ui.value.copy(
            effects = loaded.effects,
            effectErrors = loaded.errors
        )
    }

    fun setLook(id: String?) {
        _ui.value = _ui.value.copy(activeLookId = id)
    }

    fun setTransition(id: String?) {
        _ui.value = _ui.value.copy(activeTransitionId = id)
    }

    fun setUseGpuExport(enabled: Boolean) {
        _ui.value = _ui.value.copy(useGpuExport = enabled)
    }

    // ---------------------------------------------------------------- history

    fun snap() {
        undoStack.addLast(_ui.value.copy(toast = null, isExporting = false, exportProgress = 0))
        while (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
        _ui.value = _ui.value.copy(canUndo = true, canRedo = false)
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        val cur = _ui.value
        redoStack.addLast(cur.copy(toast = null))
        _ui.value = previous.copy(
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
            effects = cur.effects,
            effectErrors = cur.effectErrors,
            useGpuExport = cur.useGpuExport
        )
        recalc()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        val cur = _ui.value
        undoStack.addLast(cur.copy(toast = null))
        _ui.value = next.copy(
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
            effects = cur.effects,
            effectErrors = cur.effectErrors,
            useGpuExport = cur.useGpuExport
        )
        recalc()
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

    fun addMarker() {
        snap()
        val t = _ui.value.playheadSec
        val m = TimelineMarker(time = t, label = "M${_ui.value.markers.size + 1}")
        _ui.value = _ui.value.copy(markers = (_ui.value.markers + m).sortedBy { it.time })
        toast("Marker added")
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
        seek(_ui.value.playheadSec + frames.toDouble() / fps)
    }

    fun removeKeyframeAt(index: Int) {
        val clip = _ui.value.selectedClip ?: return
        if (index !in clip.keyframes.indices) return
        snap()
        updateSelected { c -> c.copy(keyframes = c.keyframes.filterIndexed { i, _ -> i != index }) }
    }

    private fun recalc() {
        val s = _ui.value
        val dur = TimelineEngine.calcProjectDuration(s.clips, s.assetsById)
        _ui.value = s.copy(durationSec = dur, playheadSec = min(s.playheadSec, max(0.0, dur)))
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

    fun importMedia(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var added = 0
            for (uri in uris) {
                val asset = withContext(Dispatchers.IO) {
                    MediaEngine.importMediaUri(getApplication(), uri)
                }
                if (asset != null) {
                    _ui.value = _ui.value.copy(assets = _ui.value.assets + asset)
                    added++
                }
            }
            toast(if (added == 1) "1 clip imported" else "$added clips imported")
        }
    }

    fun addToTimeline(asset: MediaAsset) {
        snap()
        val track = if (asset.kind.id == "audio") TimelineTrack.AUDIO else TimelineTrack.VIDEO
        val end = _ui.value.resolvedClips.filter { it.clip.track == track }.maxOfOrNull { it.end } ?: 0.0
        val clip = TimelineClip(
            id = generateUid(),
            assetId = asset.id,
            track = track,
            startAt = end,
            trimIn = 0.0,
            trimOut = asset.durationSec,
            label = asset.name
        )
        _ui.value = _ui.value.copy(clips = _ui.value.clips + clip, selectedClipId = clip.id)
        recalc()
    }

    fun addText() {
        snap()
        val start = _ui.value.playheadSec
        val clip = TimelineClip(
            id = generateUid(),
            track = TimelineTrack.TEXT,
            startAt = start,
            trimIn = 0.0,
            trimOut = 3.0,
            text = "Text",
            label = "Text"
        )
        _ui.value = _ui.value.copy(clips = _ui.value.clips + clip, selectedClipId = clip.id)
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

    fun moveClip(id: String, track: TimelineTrack, startAt: Double) {
        _ui.value = _ui.value.copy(
            clips = _ui.value.clips.map {
                if (it.id == id) it.copy(track = track, startAt = max(0.0, startAt)) else it
            }
        )
        recalc()
    }

    fun trimClip(id: String, newStart: Double, newEnd: Double) {
        _ui.value = _ui.value.copy(
            clips = _ui.value.clips.map { c ->
                if (c.id != id) return@map c
                val deltaStart = newStart - c.startAt
                val newTrimIn = (c.trimIn + deltaStart * c.speed).coerceAtLeast(0.0)
                val span = max(0.1, (newEnd - newStart) * c.speed)
                c.copy(startAt = max(0.0, newStart), trimIn = newTrimIn, trimOut = newTrimIn + span)
            }
        )
        recalc()
    }

    // ---------------------------------------------------------------- editing

    fun splitAtPlayhead() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        val resolved = s.resolvedClips.find { it.clip.id == clip.id } ?: return
        val t = s.playheadSec
        if (t <= resolved.start + 0.05 || t >= resolved.end - 0.05) {
            toast("Playhead is outside the clip")
            return
        }
        snap()
        val localSec = (t - resolved.start) * clip.speed
        val cut = clip.trimIn + localSec
        val left = clip.copy(id = generateUid(), trimOut = cut)
        val right = clip.copy(id = generateUid(), startAt = t, trimIn = cut)
        _ui.value = _ui.value.copy(
            clips = _ui.value.clips.flatMap { if (it.id == clip.id) listOf(left, right) else listOf(it) },
            selectedClipId = right.id
        )
        recalc()
        toast("Split")
    }

    fun deleteSelected() {
        val id = _ui.value.selectedClipId ?: return
        snap()
        _ui.value = _ui.value.copy(
            clips = _ui.value.clips.filterNot { it.id == id },
            selectedClipId = null
        )
        recalc()
    }

    fun duplicateSelected() {
        val clip = _ui.value.selectedClip ?: return
        snap()
        val resolved = _ui.value.resolvedClips.find { it.clip.id == clip.id }
        val copy = clip.copy(id = generateUid(), startAt = resolved?.end ?: clip.startAt)
        _ui.value = _ui.value.copy(clips = _ui.value.clips + copy, selectedClipId = copy.id)
        recalc()
    }

    fun rippleDeleteSelected() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        val resolved = s.resolvedClips.find { it.clip.id == clip.id } ?: return
        val gap = resolved.duration
        snap()
        _ui.value = _ui.value.copy(
            clips = s.clips.filterNot { it.id == clip.id }.map { c ->
                if (c.track == clip.track && c.startAt >= resolved.end) c.copy(startAt = c.startAt - gap) else c
            },
            selectedClipId = null
        )
        recalc()
        toast("Ripple delete")
    }

    // -------------------------------------------------------------- transport

    fun seek(seconds: Double) {
        val clamped = seconds.coerceIn(0.0, max(0.0, _ui.value.durationSec))
        _ui.value = _ui.value.copy(playheadSec = clamped)
        if (_ui.value.isPlaying) {
            playAnchorSec = clamped
            playAnchorNanos = System.nanoTime()
        }
    }

    fun togglePlay() {
        val s = _ui.value
        if (s.isPlaying) { pause(); return }
        if (s.durationSec <= 0.0) { toast("Add a clip first"); return }
        if (s.playheadSec >= s.durationSec - 0.02) _ui.value = _ui.value.copy(playheadSec = 0.0)
        playAnchorSec = _ui.value.playheadSec
        playAnchorNanos = System.nanoTime()
        _ui.value = _ui.value.copy(isPlaying = true)
        playJob?.cancel()
        playJob = viewModelScope.launch {
            var lastWritten = playAnchorSec
            while (isActive && _ui.value.isPlaying) {
                delay(16)
                val cur = _ui.value
                if (abs(cur.playheadSec - lastWritten) > 0.05) {
                    playAnchorSec = cur.playheadSec
                    playAnchorNanos = System.nanoTime()
                }
                val elapsed = (System.nanoTime() - playAnchorNanos) / 1_000_000_000.0
                val next = playAnchorSec + elapsed
                if (next >= cur.durationSec) {
                    _ui.value = cur.copy(playheadSec = cur.durationSec, isPlaying = false)
                    break
                }
                _ui.value = cur.copy(playheadSec = next)
                lastWritten = next
            }
        }
    }

    private fun pause() {
        playJob?.cancel()
        playJob = null
        _ui.value = _ui.value.copy(isPlaying = false)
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
                        activeTransition = cur.activeTransition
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
            _ui.value = EditorUiState(
                projectName = loaded.name,
                assets = loaded.assets,
                clips = loaded.clips,
                markers = loaded.markers,
                playheadSec = 0.0,
                effects = prev.effects,
                effectErrors = prev.effectErrors,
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
        _ui.value = EditorUiState(
            effects = prev.effects,
            effectErrors = prev.effectErrors,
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
