package com.editpro.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.editpro.audio.AudioMixMath
import com.editpro.audio.DocumentaryAudioTools
import com.editpro.audio.LiveAudioEngine
import com.editpro.effects.EffectDefinition
import com.editpro.effects.EffectKind
import com.editpro.effects.EffectLibrary
import com.editpro.gpu.GpuVideoExporter
import com.editpro.gpu.ProxyStore
import com.editpro.graphics.TextBgStyle
import com.editpro.graphics.TitleTemplates
import com.editpro.media.GalleryPublisher
import com.editpro.media.MediaEngine
import com.editpro.media.NativeVideoExporter
import com.editpro.model.ExportSettings
import com.editpro.model.Keyframe
import com.editpro.model.MediaAsset
import com.editpro.model.ProjectSerializer
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineMarker
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import com.editpro.model.generateUid
import com.editpro.project.AudioMixMeta
import com.editpro.project.MarkerMeta
import com.editpro.project.ProjectMeta
import com.editpro.project.ProjectMetaStore
import com.editpro.project.SubtitleAndChapterCodec
import com.editpro.project.TextStyleMeta
import com.editpro.ui.MonitorGuideConfig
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
    /** Wall clock when the current export started, for the time-left estimate. */
    val exportStartedAtMs: Long = 0L,
    /** Local AI switch: on means downloaded on-device models auto-load while the app is open. */
    val localAiEnabled: Boolean = true,
    val aiStatus: com.editpro.ai.AiStatusSnapshot = com.editpro.ai.AiStatusSnapshot(),
    val showAiModelBrowser: Boolean = false,
    val aiBrowserTask: com.editpro.ai.AiTask = com.editpro.ai.AiTask.BACKGROUND,
    val exportStatus: String = "",
    val lastExportFile: String? = null,
    val toast: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val exportSettings: ExportSettings = ExportSettings(),
    val effects: List<EffectDefinition> = emptyList(),
    val effectErrors: List<String> = emptyList(),
    val simpleTransitions: List<com.editpro.gpu.SimpleTransition> = emptyList(),
    val keyframePresets: List<com.editpro.presets.KeyframePreset> = emptyList(),
    val importedEffectIds: Set<String> = emptySet(),
    val importedTransitionIds: Set<String> = emptySet(),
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
    val fontIdByClipId: Map<String, String> = emptyMap(),
    // Big Update: Documentary graphics, chapters, audio mix, guides, keyframe clipboard & workspace presets
    val textStyleByClipId: Map<String, TextStyleMeta> = emptyMap(),
    val markerMetaByTimeKey: Map<String, MarkerMeta> = emptyMap(),
    val adjustmentClipIds: Set<String> = emptySet(),
    val audioMix: AudioMixMeta = AudioMixMeta(),
    val waveformPeaksByAssetId: Map<String, List<Float>> = emptyMap(),
    val monitorGuideConfig: MonitorGuideConfig = MonitorGuideConfig(),
    val clipboardKeyframes: List<Keyframe> = emptyList(),
    val activeWorkspacePreset: String = "Edit",
    val showDocExportSheet: Boolean = false,
    val onlyChapterMarkers: Boolean = false,
    val srtShiftSec: Double = 0.0,
    val lastLoudnessReadout: String = "",
    val thumbnailVersion: Int = 0,
    val textEditRequestToken: Int = 0,
    val selectedClipIds: Set<String> = emptySet(),
    val activeTransitionEdge: String = "in", // "in" | "out"
    val openEffectsRequestToken: Int = 0,
    // Selected keyframe state (for timeline diamond highlight + right-panel inspector)
    val selectedKeyframeKind: String = "motion", // "motion" | "volume"
    val selectedKeyframeIndex: Int? = null,
    val selectedVolumeKeyframeIndex: Int? = null
) {
    val assetsById: Map<String, MediaAsset> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        assets.associateBy { it.id }
    }
    val resolvedClips: List<ResolvedClip> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        TimelineEngine.starts(clips, assetsById)
    }
    val selectedClip: TimelineClip? get() = clips.find { it.id == selectedClipId }
    val effectiveSelectedClipIds: Set<String>
        get() = if (selectedClipIds.isNotEmpty()) selectedClipIds else listOfNotNull(selectedClipId).toSet()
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

    private fun scanUserJsonIds(subDir: String): Set<String> {
        val dir = File(getApplication<Application>().filesDir, subDir)
        return dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.map { it.nameWithoutExtension }
            ?.toSet()
            ?: emptySet()
    }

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
            importedEffectIds = scanUserJsonIds("effects"),
            importedTransitionIds = scanUserJsonIds("transitions"),
            customFonts = loadedFonts,
            localAiEnabled = com.editpro.ai.AiPrefs.isEnabled(getApplication()),
            aiStatus = com.editpro.ai.LocalAi.refreshInventory(getApplication())
        )
        viewModelScope.launch {
            com.editpro.ai.LocalAi.status.collect { snap ->
                _ui.value = _ui.value.copy(aiStatus = snap, localAiEnabled = snap.enabled)
            }
        }
        viewModelScope.launch {
            var lastClips: List<TimelineClip>? = null
            var lastAssets: List<MediaAsset>? = null
            var lastTracks: Map<TimelineTrack, TrackState>? = null
            var lastRate = 1.0
            var lastMix: AudioMixMeta? = null
            _ui.collect { s ->
                if (s.clips !== lastClips ||
                    s.assets !== lastAssets ||
                    s.trackStates !== lastTracks ||
                    s.playbackRate != lastRate
                ) {
                    lastClips = s.clips
                    lastAssets = s.assets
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
                if (s.audioMix != lastMix) {
                    lastMix = s.audioMix
                    pushAudioMixToEngine(s.audioMix)
                }
            }
        }

        // Autosave: every 20 s, write the project if it changed since the last save. Silent,
        // so a long editing session is never lost to a crash or a dead battery.
        viewModelScope.launch {
            var lastSignature = 0
            while (isActive) {
                delay(20_000)
                val cur = _ui.value
                if (cur.clips.isEmpty() && cur.markers.isEmpty()) continue
                val signature = System.identityHashCode(cur.clips) * 31 + System.identityHashCode(cur.markers)
                if (signature == lastSignature) continue
                lastSignature = signature
                saveProject(quiet = true)
            }
        }
    }

    private fun pushAudioMixToEngine(mix: AudioMixMeta) {
        val gains = mutableMapOf<TimelineTrack, Float>()
        mix.trackGainByKey.forEach { (k, db) ->
            val track = TimelineTrack.entries.firstOrNull { it.name == k } ?: return@forEach
            gains[track] = DocumentaryAudioTools.dbToLinear(db)
        }
        val pans = mutableMapOf<TimelineTrack, Float>()
        mix.trackPanByKey.forEach { (k, p) ->
            val track = TimelineTrack.entries.firstOrNull { it.name == k } ?: return@forEach
            pans[track] = p.coerceIn(-1f, 1f)
        }
        liveAudioEngine.updateMixSettings(
            trackGains = gains,
            trackPans = pans,
            duckingEnabled = mix.duckingEnabled,
            duckAmountDb = mix.duckAmountDb,
            duckFadeMs = mix.duckFadeMs,
            voiceTrack = TimelineTrack.AUDIO,
            equalPowerFades = true
        )
    }

    override fun onCleared() {
        liveAudioEngine.release()
        super.onCleared()
    }

    fun setLook(id: String?) {
        _ui.value = _ui.value.copy(activeLookId = id)
    }

    fun setTransitionEdge(edge: String) {
        _ui.value = _ui.value.copy(activeTransitionEdge = if (edge == "out") "out" else "in")
    }

    fun openEffectsForClipEdge(clipId: String, edge: String) {
        val s = _ui.value
        val normEdge = if (edge == "out") "out" else "in"
        val clip = s.clips.find { it.id == clipId }
        val defaultKind = if (clip?.track?.isAudio == true) "volume" else "motion"
        _ui.value = s.copy(
            selectedClipId = clipId,
            selectedClipIds = setOf(clipId),
            selectedKeyframeKind = defaultKind,
            selectedKeyframeIndex = null,
            selectedVolumeKeyframeIndex = null,
            activeTransitionEdge = normEdge,
            openEffectsRequestToken = s.openEffectsRequestToken + 1
        )
    }

    private fun applyTransitionToSelected(id: String?, durationSec: Double?, label: String?) {
        val s = _ui.value
        val targets = s.effectiveSelectedClipIds
        if (targets.isEmpty()) {
            toast("Select a clip or double-click a pull tag")
            return
        }
        val edge = s.activeTransitionEdge
        val cleanId = id ?: "none"
        snap(if (id == null) "Clear Transition" else "Transition ${label ?: id}")
        _ui.value = s.copy(
            // Clear legacy global transition fields so only the targeted clip(s) receive it.
            activeTransitionId = null,
            activeSimpleTransitionId = null,
            clips = s.clips.map { c ->
                if (c.id !in targets || s.trackStates[c.track]?.locked == true) c
                else {
                    val dur = durationSec?.coerceAtLeast(0.12) ?: c.transitionDuration
                    if (edge == "out") c.copy(transitionOut = cleanId, transitionDuration = dur)
                    else c.copy(transition = cleanId, transitionDuration = dur)
                }
            }
        )
        recalc()
        if (id != null) {
            val edgeTag = if (edge == "out") "OUT" else "IN"
            val suffix = if (targets.size > 1) " (${targets.size} clips)" else ""
            toast("${label ?: id} · $edgeTag$suffix")
        } else {
            toast("Transition cleared")
        }
    }

    fun setTransition(id: String?) {
        val fx = if (id != null) _ui.value.effects.firstOrNull { it.id == id && it.kind == EffectKind.TRANSITION } else null
        applyTransitionToSelected(id, fx?.durationSec, fx?.name)
    }

    /**
     * Writes a keyframe preset into the selected clip(s). The clip's existing keyframes are replaced,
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
                curve = k.curve,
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
        val tr = if (id != null) _ui.value.simpleTransitions.firstOrNull { it.id == id } else null
        applyTransitionToSelected(id, tr?.durationSec, tr?.label)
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

    private companion object {
        const val MAX_JSON_IMPORT_BYTES = 5L * 1024L * 1024L
        const val MAX_SRT_IMPORT_BYTES = 2L * 1024L * 1024L
    }

    private fun readTextSafely(uri: Uri, maxBytes: Long): Result<String> = runCatching {
        val scheme = uri.scheme?.lowercase()
        require(scheme == "content" || scheme == "file") { "Unsupported URI scheme" }
        val app = getApplication<Application>()
        val stream = app.contentResolver.openInputStream(uri) ?: error("Unreadable file")
        stream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) error("File exceeds ${maxBytes / (1024 * 1024)} MB limit")
                out.write(buf, 0, read)
            }
            out.toString(Charsets.UTF_8.name())
        }
    }

    fun importAssetFromUri(uri: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) { readTextSafely(uri, MAX_JSON_IMPORT_BYTES) }
                .getOrElse { err -> toast(err.message ?: "Unreadable MotionPro file"); return@launch }
            if (text.isBlank()) { toast("Unreadable MotionPro file"); return@launch }
            importJsonText(text, sourceTag = " from MotionPro")
        }
    }

    fun importPresetFromUri(uri: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) { readTextSafely(uri, MAX_JSON_IMPORT_BYTES) }
                .getOrElse { err -> toast(err.message ?: "Unreadable file"); return@launch }
            if (text.isBlank()) { toast("Unreadable file"); return@launch }
            importJsonText(text, sourceTag = "")
        }
    }

    private fun importJsonText(text: String, sourceTag: String) {
        val app = getApplication<Application>()
        val format = runCatching { org.json.JSONObject(text).optString("format", "") }.getOrDefault("")
        when (format) {
            "editpro-effect" -> when (val r = EffectLibrary.importEffect(app, text)) {
                is com.editpro.effects.EffectParseResult.Ok -> {
                    val loaded = EffectLibrary.load(app)
                    _ui.value = _ui.value.copy(
                        effects = loaded.effects,
                        effectErrors = loaded.errors,
                        importedEffectIds = scanUserJsonIds("effects")
                    )
                    toast("Imported ${r.effect.name}$sourceTag")
                }
                is com.editpro.effects.EffectParseResult.Failed -> {
                    toast(r.errors.firstOrNull() ?: "Invalid effect JSON")
                }
            }
            "editpro-transition" -> when (val r = com.editpro.gpu.SimpleTransitionLibrary.importTransition(app, text)) {
                is com.editpro.gpu.SimpleTransitionLibrary.Result.Ok -> {
                    val loaded = com.editpro.gpu.SimpleTransitionLibrary.load(app)
                    _ui.value = _ui.value.copy(
                        simpleTransitions = loaded.transitions,
                        importedTransitionIds = scanUserJsonIds("transitions")
                    )
                    toast("Imported ${r.transition.label}$sourceTag")
                }
                is com.editpro.gpu.SimpleTransitionLibrary.Result.Failed -> {
                    toast(r.errors.firstOrNull() ?: "Invalid transition JSON")
                }
            }
            "editpro-preset", "" -> when (val r = com.editpro.presets.KeyframePresetLibrary.importPreset(app, text)) {
                is com.editpro.presets.KeyframePresetLibrary.Result.Ok -> {
                    val refreshed = com.editpro.presets.KeyframePresetLibrary.load(app)
                    _ui.value = _ui.value.copy(keyframePresets = refreshed.presets)
                    toast("Imported ${r.preset.label}$sourceTag")
                }
                is com.editpro.presets.KeyframePresetLibrary.Result.Failed -> {
                    toast(r.errors.firstOrNull() ?: "Invalid JSON format")
                }
            }
            else -> toast("Unknown JSON format: $format")
        }
    }

    fun deleteImportedEffect(effectId: String) {
        val app = getApplication<Application>()
        if (EffectLibrary.deleteImported(app, effectId)) {
            val loaded = EffectLibrary.load(app)
            val cur = _ui.value
            _ui.value = cur.copy(
                effects = loaded.effects,
                effectErrors = loaded.errors,
                importedEffectIds = scanUserJsonIds("effects"),
                activeLookId = if (cur.activeLookId == effectId) null else cur.activeLookId,
                activeTransitionId = if (cur.activeTransitionId == effectId) null else cur.activeTransitionId
            )
            toast("Deleted effect")
        }
    }

    fun deleteImportedTransition(transitionId: String) {
        val app = getApplication<Application>()
        if (com.editpro.gpu.SimpleTransitionLibrary.deleteImported(app, transitionId)) {
            val loaded = com.editpro.gpu.SimpleTransitionLibrary.load(app)
            val cur = _ui.value
            _ui.value = cur.copy(
                simpleTransitions = loaded.transitions,
                importedTransitionIds = scanUserJsonIds("transitions"),
                activeSimpleTransitionId = if (cur.activeSimpleTransitionId == transitionId) null else cur.activeSimpleTransitionId
            )
            toast("Deleted transition")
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
            snap("Delete Font")
            val list = com.editpro.fonts.EditorFontLibrary.loadCustom(app)
            val cleaned = _ui.value.fontIdByClipId.filterValues { it != fontId }
            val scrubbedUndo = undoStack.map { e ->
                e.copy(state = e.state.copy(fontIdByClipId = e.state.fontIdByClipId.filterValues { it != fontId }))
            }
            undoStack.clear()
            undoStack.addAll(scrubbedUndo)
            val scrubbedRedo = redoStack.map { e ->
                e.copy(state = e.state.copy(fontIdByClipId = e.state.fontIdByClipId.filterValues { it != fontId }))
            }
            redoStack.clear()
            redoStack.addAll(scrubbedRedo)
            _ui.value = _ui.value.copy(customFonts = list, fontIdByClipId = cleaned)
            refreshHistoryLabels()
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
            importedEffectIds = cur.importedEffectIds,
            importedTransitionIds = cur.importedTransitionIds,
            customFonts = cur.customFonts,
            useGpuExport = cur.useGpuExport,
            clipboardClip = cur.clipboardClip,
            clipboardKeyframes = cur.clipboardKeyframes,
            copiedAttributes = cur.copiedAttributes,
            waveformPeaksByAssetId = cur.waveformPeaksByAssetId,
            monitorGuideConfig = cur.monitorGuideConfig,
            activeWorkspacePreset = cur.activeWorkspacePreset,
            showDocExportSheet = cur.showDocExportSheet,
            onlyChapterMarkers = cur.onlyChapterMarkers,
            srtShiftSec = cur.srtShiftSec,
            lastLoudnessReadout = cur.lastLoudnessReadout,
            snapEnabled = cur.snapEnabled,
            previewResLabel = cur.previewResLabel,
            previewScale = cur.previewScale,
            scopesEnabled = cur.scopesEnabled,
            scopesMode = cur.scopesMode,
            compareEnabled = cur.compareEnabled,
            compareSplitX = cur.compareSplitX,
            selectedKeyframeKind = cur.selectedKeyframeKind,
            selectedKeyframeIndex = cur.selectedKeyframeIndex?.takeIf { idx ->
                target.selectedClip?.keyframes?.indices?.contains(idx) == true
            },
            selectedVolumeKeyframeIndex = cur.selectedVolumeKeyframeIndex?.takeIf { idx ->
                target.selectedClip?.volumeKeyframes?.indices?.contains(idx) == true
            }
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

    private fun markerKey(timeSec: Double): Long = ProjectMeta.markerTimeKey(timeSec)

    fun addMarker(colorIndex: Int = 0) {
        snap("Add Marker")
        val t = _playhead.value
        val m = TimelineMarker(time = t, label = "M${_ui.value.markers.size + 1}")
        val key = markerKey(t)
        val keyStr = key.toString()
        val color = colorIndex.coerceIn(0, 7)
        val meta = MarkerMeta(colorIndex = color, note = "", isChapter = true)
        _ui.value = _ui.value.copy(
            playheadSec = t,
            markers = (_ui.value.markers + m).sortedBy { it.time },
            markerColorByTimeKey = _ui.value.markerColorByTimeKey + (key to color),
            markerMetaByTimeKey = _ui.value.markerMetaByTimeKey + (keyStr to meta)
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
        val keyStr = key.toString()
        val nextColor = ((_ui.value.markerColorByTimeKey[key] ?: 0) + 1) % 8
        val prevMeta = _ui.value.markerMetaByTimeKey[keyStr] ?: MarkerMeta(colorIndex = nextColor)
        _ui.value = _ui.value.copy(
            markerColorByTimeKey = _ui.value.markerColorByTimeKey + (key to nextColor),
            markerMetaByTimeKey = _ui.value.markerMetaByTimeKey + (keyStr to prevMeta.copy(colorIndex = nextColor))
        )
    }

    fun setMarkerNote(timeSec: Double, note: String) {
        val key = markerKey(timeSec)
        val keyStr = key.toString()
        val prev = _ui.value.markerMetaByTimeKey[keyStr]
            ?: MarkerMeta(colorIndex = _ui.value.markerColorByTimeKey[key] ?: 0)
        _ui.value = _ui.value.copy(
            markerMetaByTimeKey = _ui.value.markerMetaByTimeKey + (keyStr to prev.copy(note = note))
        )
    }

    fun setMarkerNoteAtIndex(index: Int, note: String) {
        val m = _ui.value.markers.getOrNull(index) ?: return
        setMarkerNote(m.time, note)
    }

    fun toggleChapterMarker(timeSec: Double) {
        val key = markerKey(timeSec)
        val keyStr = key.toString()
        val prev = _ui.value.markerMetaByTimeKey[keyStr]
            ?: MarkerMeta(colorIndex = _ui.value.markerColorByTimeKey[key] ?: 0)
        val next = prev.copy(isChapter = !prev.isChapter)
        _ui.value = _ui.value.copy(
            markerMetaByTimeKey = _ui.value.markerMetaByTimeKey + (keyStr to next)
        )
    }

    fun toggleChapterMarkerAtIndex(index: Int) {
        val m = _ui.value.markers.getOrNull(index) ?: return
        toggleChapterMarker(m.time)
    }

    fun deleteMarker(index: Int) {
        val list = _ui.value.markers
        if (index !in list.indices) return
        snap("Delete Marker")
        val removed = list[index]
        val key = markerKey(removed.time)
        _ui.value = _ui.value.copy(
            markers = list.filterIndexed { i, _ -> i != index },
            markerColorByTimeKey = _ui.value.markerColorByTimeKey - key,
            markerMetaByTimeKey = _ui.value.markerMetaByTimeKey - key.toString()
        )
    }

    fun clearMarkers() {
        if (_ui.value.markers.isEmpty()) return
        snap("Clear Markers")
        _ui.value = _ui.value.copy(
            markers = emptyList(),
            markerColorByTimeKey = emptyMap(),
            markerMetaByTimeKey = emptyMap()
        )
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

    /** Removes an imported or matte asset from the Project Bin and cleans up any clips using it. */
    fun deleteAsset(assetId: String) {
        val s = _ui.value
        val asset = s.assets.find { it.id == assetId } ?: return
        snap("Delete ${asset.name}")
        val removedClipIds = s.clips.filter { it.assetId == assetId }.map { it.id }.toSet()
        val remainingClips = s.clips.filterNot { it.assetId == assetId }
        val nextSelected = s.selectedClipId?.takeUnless { it in removedClipIds }
        val nextMulti = s.selectedClipIds - removedClipIds
        _ui.value = s.copy(
            assets = s.assets.filterNot { it.id == assetId },
            clips = remainingClips,
            selectedClipId = nextSelected,
            selectedClipIds = nextMulti
        )
        recalc()
        // Only remove local copies that live inside EditPro's own filesDir; never touch user originals.
        val localPath = asset.localPath
        if (!localPath.isNullOrBlank()) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    val filesRoot = getApplication<Application>().filesDir.canonicalPath
                    val f = File(localPath)
                    if (f.canonicalPath.startsWith(filesRoot)) f.delete()
                }
            }
        }
        toast(
            if (removedClipIds.isEmpty()) "Deleted ${asset.name}"
            else "Deleted ${asset.name} (${removedClipIds.size} clip${if (removedClipIds.size == 1) "" else "s"} removed)"
        )
    }

    /** Renames an asset in the Project Bin (undoable). */
    fun renameAsset(assetId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        val s = _ui.value
        val target = s.assets.find { it.id == assetId } ?: return
        if (target.name == clean) return
        snap("Rename ${target.name}")
        _ui.value = s.copy(
            assets = s.assets.map { if (it.id == assetId) it.copy(name = clean) else it }
        )
        toast("Renamed to $clean")
    }

    /** Duplicates an asset entry in the Project Bin (useful for mattes or alternate trims). */
    fun duplicateAsset(assetId: String) {
        val s = _ui.value
        val target = s.assets.find { it.id == assetId } ?: return
        val copy = target.copy(id = generateUid(), name = "${target.name} Copy")
        snap("Duplicate ${target.name}")
        _ui.value = s.copy(assets = s.assets + copy)
        toast("Duplicated ${target.name}")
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
            val newAssets = mutableListOf<MediaAsset>()
            for (uri in uris) {
                val raw = withContext(Dispatchers.IO) {
                    MediaEngine.importMediaUri(getApplication(), uri)
                }
                if (raw != null) {
                    val asset = if (targetBin != null) raw.copy(bin = targetBin) else raw
                    _ui.value = _ui.value.copy(assets = _ui.value.assets + asset)
                    newAssets += asset
                    added++
                }
            }
            val dest = if (targetBin != null) " → $targetBin" else ""
            toast(if (added == 1) "1 imported$dest" else "$added imported$dest")
            if (newAssets.isNotEmpty()) extractWaveformsForAssets(newAssets)
        }
    }

    private fun assetPlayableUri(asset: MediaAsset): Uri? = when {
        !asset.localPath.isNullOrBlank() && File(asset.localPath).exists() -> Uri.fromFile(File(asset.localPath))
        !asset.uriString.isNullOrBlank() -> runCatching { Uri.parse(asset.uriString) }.getOrNull()
        else -> null
    }

    private fun extractWaveformsForAssets(assets: List<MediaAsset>) {
        val targets = assets.filter {
            (it.kind == com.editpro.model.AssetKind.AUDIO || it.kind == com.editpro.model.AssetKind.VIDEO) &&
                it.id !in _ui.value.waveformPeaksByAssetId
        }
        if (targets.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            targets.forEach { asset ->
                val uri = assetPlayableUri(asset) ?: return@forEach
                val peaks = runCatching { liveAudioEngine.extractPeaksForUri(app, uri, 96) }.getOrNull()
                if (!peaks.isNullOrEmpty()) {
                    _ui.value = _ui.value.copy(
                        waveformPeaksByAssetId = _ui.value.waveformPeaksByAssetId + (asset.id to peaks)
                    )
                }
            }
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
        val desiredStart = max(0.0, startAtSec)
        val resolvedTrack = PremiereEditOps.resolveDropTrackWithOverlay(
            asset = asset,
            rawTrack = track,
            startSec = desiredStart,
            allClips = s.clips,
            assetsById = s.assetsById,
            sourcePatchVideo = s.sourcePatchVideo,
            sourcePatchAudio = s.sourcePatchAudio,
            trackStates = s.trackStates
        )
        if (s.trackStates[resolvedTrack]?.locked == true) { toast("Track is locked"); return }
        snap()
        val start = TimelineEngine.resolveTimelineStart(
            desired = desiredStart,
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
        val targetLane = lane.coerceIn(0, 1)
        val sameLaneTextClips = s.clips.filter {
            it.track == TimelineTrack.TEXT && (s.textLaneByClipId[it.id] ?: 0) == targetLane
        }
        val start = TimelineEngine.resolveTimelineStart(
            desired = max(0.0, s.playheadSec),
            duration = 3.0,
            track = TimelineTrack.TEXT,
            clipId = "",
            scalePxPerSec = 42.0,
            direction = 0.0,
            allClips = sameLaneTextClips,
            assetsById = s.assetsById,
            playhead = s.playheadSec,
            magneticSnap = false
        )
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
            textLaneByClipId = s.textLaneByClipId + (clip.id to targetLane),
            textEditRequestToken = s.textEditRequestToken + 1
        )
        recalc()
    }

    // -------------------------------------------------------------- selection

    fun select(id: String?) {
        val s = _ui.value
        val newSet = if (id != null) setOf(id) else emptySet()
        if (id == s.selectedClipId && newSet == s.selectedClipIds) return
        val newClip = s.clips.find { it.id == id }
        val defaultKind = if (newClip?.track?.isAudio == true) "volume" else "motion"
        _ui.value = s.copy(
            selectedClipId = id,
            selectedClipIds = newSet,
            selectedKeyframeKind = defaultKind,
            selectedKeyframeIndex = null,
            selectedVolumeKeyframeIndex = null
        )
    }

    fun selectChunk(ids: Set<String>) {
        val s = _ui.value
        val valid = ids.filter { id -> s.clips.any { it.id == id } }.toSet()
        if (valid == s.selectedClipIds && valid.firstOrNull() == s.selectedClipId) return
        val primary = s.selectedClipId?.takeIf { it in valid } ?: valid.firstOrNull()
        _ui.value = s.copy(
            selectedClipId = primary,
            selectedClipIds = valid,
            selectedKeyframeIndex = null,
            selectedVolumeKeyframeIndex = null
        )
    }

    fun updateSelected(mutate: (TimelineClip) -> TimelineClip) {
        val s = _ui.value
        val targets = s.effectiveSelectedClipIds
        if (targets.isEmpty()) return
        _ui.value = s.copy(
            clips = s.clips.map { c ->
                if (c.id in targets && s.trackStates[c.track]?.locked != true) mutate(c) else c
            }
        )
        recalc()
    }

    /**
     * Premiere-style **Auto-Keyframe** update:
     * - If the clip has no keyframes, updates the base clip properties directly.
     * - If keyframes are active (stopwatch ON), updates an existing keyframe near the
     *   playhead or inserts a new keyframe at `playheadSec - clip.startAt`.
     * Applied to every clip in the active selection chunk.
     */
    fun updateAnimatedProperty(
        mutateClip: (TimelineClip) -> TimelineClip,
        mutateKeyframe: (com.editpro.model.Keyframe) -> com.editpro.model.Keyframe
    ) {
        val s = _ui.value
        val targets = s.effectiveSelectedClipIds
        if (targets.isEmpty()) return
        _ui.value = s.copy(
            clips = s.clips.map { c ->
                if (c.id !in targets || s.trackStates[c.track]?.locked == true) c
                else PremiereEditOps.applyAutoKeyframe(
                    clip = c,
                    playheadSec = _playhead.value,
                    assetsById = s.assetsById,
                    mutateClip = mutateClip,
                    mutateKeyframe = mutateKeyframe
                )
            }
        )
        recalc()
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
                cropLeft = src.cropLeft,
                cropTop = src.cropTop,
                cropRight = src.cropRight,
                cropBottom = src.cropBottom,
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
        updateSelected {
            it.copy(
                scale = 100.0, x = 0.0, y = 0.0, rotation = 0.0, opacity = 100.0,
                flipH = false, flipV = false,
                cropLeft = 0.0, cropTop = 0.0, cropRight = 0.0, cropBottom = 0.0
            )
        }
        toast("Reset Motion: ${clip.label}")
    }

    fun resetClipCrop() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        snap()
        updateSelected { it.copy(cropLeft = 0.0, cropTop = 0.0, cropRight = 0.0, cropBottom = 0.0) }
        toast("Reset Crop")
    }

    fun resetClipColor() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        snap()
        updateSelected { it.copy(filters = com.editpro.model.ClipFilters()) }
        toast("Reset Lumetri Color")
    }

    fun selectKeyframe(clipId: String, kind: String, index: Int) {
        val s = _ui.value
        val clip = s.clips.find { it.id == clipId } ?: return
        val resolvedKind = if (kind == "volume") "volume" else "motion"
        val targetLocal = if (resolvedKind == "volume") {
            val pts = clip.volumeKeyframes.sortedBy { it.time }
            pts.getOrNull(index)?.time ?: return
        } else {
            val kfs = clip.keyframes.sortedBy { it.time }
            kfs.getOrNull(index)?.time ?: return
        }
        val targetSec = clip.startAt + targetLocal
        _playhead.value = targetSec
        _ui.value = s.copy(
            selectedClipId = clipId,
            playheadSec = targetSec,
            selectedKeyframeKind = resolvedKind,
            selectedKeyframeIndex = if (resolvedKind == "motion") index else null,
            selectedVolumeKeyframeIndex = if (resolvedKind == "volume") index else null
        )
    }

    fun setSelectedKeyframeKind(kind: String) {
        _ui.value = _ui.value.copy(
            selectedKeyframeKind = if (kind == "volume") "volume" else "motion"
        )
    }

    fun toggleKeyframeAtPlayhead() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (clip.track.isAudio) {
            toggleVolumeKeyframeAtPlayhead()
            return
        }
        toggleMotionKeyframeAtPlayhead()
    }

    fun toggleMotionKeyframeAtPlayhead() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        val dur = TimelineEngine.clipDuration(clip, s.assetsById)
        val localT = (_playhead.value - clip.startAt).coerceIn(0.0, max(0.0, dur))
        val existingIdx = PremiereEditOps.nearestKeyframeIndex(clip.keyframes, localT)
        snap(if (existingIdx >= 0) "Remove Keyframe" else "Add Keyframe")
        if (existingIdx >= 0) {
            val nextKfs = clip.keyframes.filterIndexed { i, _ -> i != existingIdx }
            updateSelected { c -> c.copy(keyframes = nextKfs) }
            _ui.value = _ui.value.copy(selectedKeyframeIndex = null, selectedKeyframeKind = "motion")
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
            val sorted = (clip.keyframes + kf).sortedBy { it.time }
            val newIdx = sorted.indexOfFirst { abs(it.time - localT) < 1e-6 }.takeIf { it >= 0 }
            updateSelected { c -> c.copy(keyframes = sorted) }
            _ui.value = _ui.value.copy(
                selectedKeyframeKind = "motion",
                selectedKeyframeIndex = newIdx,
                selectedVolumeKeyframeIndex = null
            )
            toast("Keyframe added")
        }
    }

    fun toggleVolumeKeyframeAtPlayhead() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        val dur = TimelineEngine.clipDuration(clip, s.assetsById)
        val localT = (_playhead.value - clip.startAt).coerceIn(0.0, max(0.0, dur))
        val sortedPts = clip.volumeKeyframes.sortedBy { it.time }
        val existingIdx = sortedPts.indexOfFirst { abs(it.time - localT) <= PremiereEditOps.KEYFRAME_SNAP_TOLERANCE_SEC }
        snap(if (existingIdx >= 0) "Remove Volume Keyframe" else "Add Volume Keyframe")
        if (existingIdx >= 0) {
            val remaining = sortedPts.filterIndexed { i, _ -> i != existingIdx }
            val bakedVol = if (remaining.isEmpty()) {
                (clip.volume * TimelineEngine.automationGain(clip, localT)).coerceIn(0.0, 200.0)
            } else clip.volume
            updateSelected { c -> c.copy(volumeKeyframes = remaining, volume = bakedVol) }
            _ui.value = _ui.value.copy(selectedVolumeKeyframeIndex = null, selectedKeyframeKind = "volume")
            toast("Volume keyframe removed")
        } else {
            val effectivePct = (clip.volume * TimelineEngine.automationGain(clip, localT)).coerceIn(0.0, 200.0)
            val newPt = com.editpro.model.VolumePoint(time = localT, value = effectivePct)
            val updated = (sortedPts + newPt).sortedBy { it.time }
            val newIdx = updated.indexOfFirst { abs(it.time - localT) < 1e-6 }.takeIf { it >= 0 }
            // Normalize base clip.volume to 100% when automation starts so keyframe % == audible %
            updateSelected { c -> c.copy(volume = 100.0, volumeKeyframes = updated) }
            _ui.value = _ui.value.copy(
                selectedKeyframeKind = "volume",
                selectedVolumeKeyframeIndex = newIdx,
                selectedKeyframeIndex = null
            )
            toast("Volume keyframe added")
        }
    }

    fun updateAnimatedVolume(volumePct: Double) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) return
        val clamped = volumePct.coerceIn(0.0, 200.0)
        if (clip.volumeKeyframes.isEmpty()) {
            updateSelected { it.copy(volume = clamped) }
            return
        }
        val dur = TimelineEngine.clipDuration(clip, s.assetsById)
        val sortedPts = clip.volumeKeyframes.sortedBy { it.time }
        val localT = (_playhead.value - clip.startAt).coerceIn(0.0, max(0.0, dur))
        val targetIdx = s.selectedVolumeKeyframeIndex?.takeIf {
            it in sortedPts.indices && abs(sortedPts[it].time - localT) <= PremiereEditOps.KEYFRAME_SNAP_TOLERANCE_SEC
        } ?: sortedPts.indexOfFirst { abs(it.time - localT) <= PremiereEditOps.KEYFRAME_SNAP_TOLERANCE_SEC }

        val updated: List<com.editpro.model.VolumePoint>
        val selectedIdx: Int?
        if (targetIdx >= 0) {
            updated = sortedPts.mapIndexed { i, pt -> if (i == targetIdx) pt.copy(value = clamped) else pt }
            selectedIdx = targetIdx
        } else {
            updated = (sortedPts + com.editpro.model.VolumePoint(time = localT, value = clamped)).sortedBy { it.time }
            selectedIdx = updated.indexOfFirst { abs(it.time - localT) < 1e-6 }.takeIf { it >= 0 }
        }
        updateSelected { it.copy(volume = 100.0, volumeKeyframes = updated) }
        _ui.value = _ui.value.copy(
            selectedKeyframeKind = "volume",
            selectedVolumeKeyframeIndex = selectedIdx
        )
    }

    fun retimeVolumeKeyframe(index: Int, newLocalTimeSec: Double) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) return
        val sortedPts = clip.volumeKeyframes.sortedBy { it.time }
        if (index !in sortedPts.indices) return
        val dur = TimelineEngine.clipDuration(clip, s.assetsById)
        val clampedT = newLocalTimeSec.coerceIn(0.0, max(0.0, dur))
        val moved = sortedPts[index].copy(time = clampedT)
        val updated = sortedPts.toMutableList().apply { this[index] = moved }.sortedBy { it.time }
        val nextIdx = updated.indexOfFirst { it === moved }.takeIf { it >= 0 }
            ?: updated.indexOfFirst { abs(it.time - clampedT) < 1e-6 }.takeIf { it >= 0 }
        updateSelected { it.copy(volume = 100.0, volumeKeyframes = updated) }
        _ui.value = _ui.value.copy(selectedVolumeKeyframeIndex = nextIdx)
    }

    fun deleteVolumeKeyframeAt(index: Int) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        val sortedPts = clip.volumeKeyframes.sortedBy { it.time }
        if (index !in sortedPts.indices) return
        snap("Delete Volume Keyframe")
        val remaining = sortedPts.filterIndexed { i, _ -> i != index }
        val bakedVol = if (remaining.isEmpty()) {
            (clip.volume * TimelineEngine.automationGain(clip, (_playhead.value - clip.startAt).coerceAtLeast(0.0))).coerceIn(0.0, 200.0)
        } else clip.volume
        updateSelected { it.copy(volumeKeyframes = remaining, volume = bakedVol) }
        _ui.value = _ui.value.copy(selectedVolumeKeyframeIndex = null)
        toast("Volume keyframe deleted")
    }

    fun clearAllVolumeKeyframes() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        if (clip.volumeKeyframes.isEmpty()) return
        snap("Clear Volume Keyframes")
        val localT = (_playhead.value - clip.startAt).coerceAtLeast(0.0)
        val bakedVol = (clip.volume * TimelineEngine.automationGain(clip, localT)).coerceIn(0.0, 200.0)
        updateSelected { it.copy(volume = bakedVol, volumeKeyframes = emptyList()) }
        _ui.value = _ui.value.copy(selectedVolumeKeyframeIndex = null)
        toast("Volume keyframes cleared")
    }

    fun jumpVolumeKeyframe(direction: Int) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        val sortedPts = clip.volumeKeyframes.sortedBy { it.time }
        if (sortedPts.isEmpty()) return
        val localT = _playhead.value - clip.startAt
        val targetIdx = if (direction < 0) {
            sortedPts.indexOfLast { it.time < localT - 0.02 }.takeIf { it >= 0 } ?: 0
        } else {
            sortedPts.indexOfFirst { it.time > localT + 0.02 }.takeIf { it >= 0 } ?: sortedPts.lastIndex
        }
        val targetSec = clip.startAt + sortedPts[targetIdx].time
        _playhead.value = targetSec
        _ui.value = _ui.value.copy(
            playheadSec = targetSec,
            selectedKeyframeKind = "volume",
            selectedVolumeKeyframeIndex = targetIdx,
            selectedKeyframeIndex = null
        )
    }

    fun jumpKeyframe(direction: Int) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (clip.track.isAudio || (s.selectedKeyframeKind == "volume" && clip.volumeKeyframes.isNotEmpty())) {
            jumpVolumeKeyframe(direction)
            return
        }
        val sortedKfs = clip.keyframes.sortedBy { it.time }
        if (sortedKfs.isEmpty()) return
        val localT = _playhead.value - clip.startAt
        val targetIdx = if (direction < 0) {
            sortedKfs.indexOfLast { it.time < localT - 0.02 }.takeIf { it >= 0 } ?: 0
        } else {
            sortedKfs.indexOfFirst { it.time > localT + 0.02 }.takeIf { it >= 0 } ?: sortedKfs.lastIndex
        }
        val targetSec = clip.startAt + sortedKfs[targetIdx].time
        _playhead.value = targetSec
        _ui.value = _ui.value.copy(
            playheadSec = targetSec,
            selectedKeyframeKind = "motion",
            selectedKeyframeIndex = targetIdx,
            selectedVolumeKeyframeIndex = null
        )
    }

    fun moveClip(
        id: String,
        track: TimelineTrack,
        startAt: Double,
        scalePxPerSec: Double = 42.0,
        disableSnap: Boolean = false
    ) {
        val s = _ui.value
        val moved = s.clips.find { it.id == id } ?: return
        if (s.trackStates[moved.track]?.locked == true) return

        val chunkIds = s.effectiveSelectedClipIds
        if (chunkIds.size > 1 && id in chunkIds) {
            val delta = max(0.0, startAt) - moved.startAt
            val lockedTracks = s.trackStates.filterValues { it.locked }.keys
            val nextClips = TimelineEngine.moveClipChunk(
                allClips = s.clips,
                selectedIds = chunkIds,
                deltaSec = delta,
                assetsById = s.assetsById,
                lockedTracks = lockedTracks
            )
            if (nextClips !== s.clips) {
                _ui.value = s.copy(clips = nextClips)
                recalc()
            }
            return
        }

        if (s.trackStates[track]?.locked == true) return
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
            magneticSnap = s.snapEnabled && !disableSnap,
            laneOf = { c -> s.textLaneByClipId[c.id] ?: 0 }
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
        val collisionClips = if (target.track == TimelineTrack.TEXT) {
            val lane = s.textLaneByClipId[target.id] ?: 0
            s.clips.filter { it.id == target.id || (it.track == TimelineTrack.TEXT && (s.textLaneByClipId[it.id] ?: 0) == lane) }
        } else s.clips
        val (clampedStart, clampedEnd) = TimelineEngine.clampTrimBounds(
            clipId = id,
            desiredStart = newStart,
            desiredEnd = newEnd,
            track = target.track,
            allClips = collisionClips,
            assetsById = s.assetsById,
            minDuration = 0.1
        )
        _ui.value = s.copy(
            clips = s.clips.map { c ->
                if (c.id != id) return@map c
                val speed = if (c.speed.isFinite()) c.speed.coerceIn(0.25, 4.0) else 1.0
                val rawDeltaStart = clampedStart - c.startAt
                val maxLeftShift = -(c.trimIn / speed)
                val safeStart = if (rawDeltaStart < maxLeftShift) c.startAt + maxLeftShift else clampedStart
                val effectiveStart = safeStart.coerceIn(
                    max(0.0, clampedStart),
                    max(0.0, clampedEnd - 0.1)
                )
                val newTrimIn = (c.trimIn + (effectiveStart - c.startAt) * speed).coerceAtLeast(0.0)
                val span = max(0.1, (clampedEnd - effectiveStart) * speed)
                c.copy(startAt = effectiveStart, trimIn = newTrimIn, trimOut = newTrimIn + span)
            }
        )
        recalc()
    }

    fun moveSelectedToTrackExtent(direction: Int) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        val collisionClips = if (clip.track == TimelineTrack.TEXT) {
            val lane = s.textLaneByClipId[clip.id] ?: 0
            s.clips.filter { it.id == clip.id || (it.track == TimelineTrack.TEXT && (s.textLaneByClipId[it.id] ?: 0) == lane) }
        } else s.clips
        val dur = TimelineEngine.clipDuration(clip, s.assetsById)
        val (minStart, maxEnd) = TimelineEngine.furthestBoundsOnTrack(clip.id, clip.track, collisionClips, s.assetsById)
        val targetStart = if (direction < 0) {
            minStart
        } else {
            val rightLimit = if (maxEnd.isFinite()) maxEnd else max(clip.startAt + dur, s.durationSec)
            max(minStart, rightLimit - dur)
        }
        if (abs(targetStart - clip.startAt) <= 0.001) return
        snap(if (direction < 0) "Move Clip Left" else "Move Clip Right")
        _ui.value = s.copy(
            clips = s.clips.map { if (it.id == clip.id) it.copy(startAt = targetStart) else it }
        )
        recalc()
    }

    fun extendSelectedToTrackExtent(direction: Int) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        val collisionClips = if (clip.track == TimelineTrack.TEXT) {
            val lane = s.textLaneByClipId[clip.id] ?: 0
            s.clips.filter { it.id == clip.id || (it.track == TimelineTrack.TEXT && (s.textLaneByClipId[it.id] ?: 0) == lane) }
        } else s.clips
        val dur = TimelineEngine.clipDuration(clip, s.assetsById)
        val curEnd = clip.startAt + dur
        val (minStart, maxEnd) = TimelineEngine.furthestBoundsOnTrack(clip.id, clip.track, collisionClips, s.assetsById)
        val newStart = if (direction < 0) minStart else clip.startAt
        val newEnd = if (direction > 0) {
            if (maxEnd.isFinite()) maxEnd else max(curEnd, s.durationSec)
        } else curEnd
        if (abs(newStart - clip.startAt) <= 0.001 && abs(newEnd - curEnd) <= 0.001) return
        snap(if (direction < 0) "Extend Clip Left" else "Extend Clip Right")
        trimClip(clip.id, newStart, newEnd)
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
        val collisionClips = if (target.track == TimelineTrack.TEXT) {
            val lane = s.textLaneByClipId[target.id] ?: 0
            s.clips.filter { it.id == target.id || (it.track == TimelineTrack.TEXT && (s.textLaneByClipId[it.id] ?: 0) == lane) }
        } else s.clips
        val (_, maxEnd) = TimelineEngine.furthestBoundsOnTrack(id, target.track, collisionClips, s.assetsById)
        val clampedEnd = if (maxEnd.isFinite()) min(maxEnd, newEnd) else newEnd
        _ui.value = s.copy(
            clips = s.clips.map { if (it.id == id) PremiereEditOps.rateStretch(it, clampedEnd, s.assetsById) else it }
        )
        recalc()
    }

    // ---------------------------------------------------------------- editing

    private fun copyClipSidecarMeta(
        srcId: String,
        dstId: String,
        fontMap: MutableMap<String, String>,
        styleMap: MutableMap<String, TextStyleMeta>,
        laneMap: MutableMap<String, Int>,
        adjSet: MutableSet<String>
    ) {
        fontMap[srcId]?.let { fontMap[dstId] = it }
        styleMap[srcId]?.let { styleMap[dstId] = it }
        laneMap[srcId]?.let { laneMap[dstId] = it }
        if (srcId in adjSet) adjSet.add(dstId)
    }

    fun splitClipAt(clipId: String, timeSec: Double) {
        val s = _ui.value
        val clip = s.clips.find { it.id == clipId } ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        val split = PremiereEditOps.splitClip(clip, timeSec, s.assetsById) ?: run {
            toast("Click inside the clip to split")
            return
        }
        snap()
        val fontMap = s.fontIdByClipId.toMutableMap()
        val styleMap = s.textStyleByClipId.toMutableMap()
        val laneMap = s.textLaneByClipId.toMutableMap()
        val adjSet = s.adjustmentClipIds.toMutableSet()
        copyClipSidecarMeta(clip.id, split.first.id, fontMap, styleMap, laneMap, adjSet)
        copyClipSidecarMeta(clip.id, split.second.id, fontMap, styleMap, laneMap, adjSet)
        _ui.value = _ui.value.copy(
            clips = s.clips.flatMap { if (it.id == clip.id) listOf(split.first, split.second) else listOf(it) },
            selectedClipId = split.second.id,
            fontIdByClipId = fontMap,
            textStyleByClipId = styleMap,
            textLaneByClipId = laneMap,
            adjustmentClipIds = adjSet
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
        val fontMap = s.fontIdByClipId.toMutableMap()
        val styleMap = s.textStyleByClipId.toMutableMap()
        val laneMap = s.textLaneByClipId.toMutableMap()
        val adjSet = s.adjustmentClipIds.toMutableSet()
        val newClips = s.clips.flatMap { c ->
            val allowed = (tracks == null || c.track in tracks) && s.trackStates[c.track]?.locked != true
            val pair = if (allowed) PremiereEditOps.splitClip(c, timeSec, s.assetsById) else null
            if (pair != null) {
                cuts++
                lastRight = pair.second.id
                copyClipSidecarMeta(c.id, pair.first.id, fontMap, styleMap, laneMap, adjSet)
                copyClipSidecarMeta(c.id, pair.second.id, fontMap, styleMap, laneMap, adjSet)
                listOf(pair.first, pair.second)
            } else listOf(c)
        }
        if (cuts == 0) {
            toast("No clip at playhead")
            return
        }
        snap(if (cuts == 1) "Split Clip" else "Split ($cuts)")
        _ui.value = _ui.value.copy(
            clips = newClips,
            selectedClipId = lastRight ?: s.selectedClipId,
            fontIdByClipId = fontMap,
            textStyleByClipId = styleMap,
            textLaneByClipId = laneMap,
            adjustmentClipIds = adjSet
        )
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
        val s = _ui.value
        val targets = s.effectiveSelectedClipIds
        if (targets.isEmpty()) return
        val baseClips = s.clips.filter { it.id in targets && s.trackStates[it.track]?.locked != true }
        if (baseClips.isEmpty()) { toast("Track is locked"); return }
        val removeIds = if (s.linkedSelection && baseClips.size == 1) {
            PremiereEditOps.linkedClipIds(baseClips.first(), s.clips, s.assetsById)
                .filter { id ->
                    val tr = s.clips.find { it.id == id }?.track
                    tr != null && s.trackStates[tr]?.locked != true
                }.toSet()
        } else {
            baseClips.map { it.id }.toSet()
        }
        snap()
        _ui.value = s.copy(
            clips = s.clips.filterNot { it.id in removeIds },
            selectedClipId = null,
            selectedClipIds = emptySet(),
            fontIdByClipId = s.fontIdByClipId - removeIds,
            textStyleByClipId = s.textStyleByClipId - removeIds,
            textLaneByClipId = s.textLaneByClipId - removeIds,
            adjustmentClipIds = s.adjustmentClipIds - removeIds
        )
        recalc()
    }

    fun duplicateSelected() {
        val s = _ui.value
        val targets = s.effectiveSelectedClipIds
        val sourceClips = s.clips.filter { it.id in targets && s.trackStates[it.track]?.locked != true }
        if (sourceClips.isEmpty()) {
            if (targets.isNotEmpty()) toast("Track is locked")
            return
        }
        snap()
        val workingClips = s.clips.toMutableList()
        val fontMap = s.fontIdByClipId.toMutableMap()
        val styleMap = s.textStyleByClipId.toMutableMap()
        val laneMap = s.textLaneByClipId.toMutableMap()
        val adjSet = s.adjustmentClipIds.toMutableSet()
        val createdIds = mutableSetOf<String>()
        var jumpedLayer = false

        for (clip in sourceClips.sortedBy { it.startAt }) {
            val (targetTrack, start, targetLane) = PremiereEditOps.chooseDuplicateTrackAndStart(
                clip = clip,
                allClips = workingClips,
                assetsById = s.assetsById,
                textLaneByClipId = laneMap,
                trackStates = s.trackStates
            )
            if (targetTrack != clip.track || (clip.track == TimelineTrack.TEXT && targetLane != (laneMap[clip.id] ?: 0))) {
                jumpedLayer = true
            }
            val copy = clip.copy(id = generateUid(), track = targetTrack, startAt = start)
            copyClipSidecarMeta(clip.id, copy.id, fontMap, styleMap, laneMap, adjSet)
            if (copy.track == TimelineTrack.TEXT) {
                laneMap[copy.id] = targetLane
            }
            workingClips.add(copy)
            createdIds.add(copy.id)
        }

        _ui.value = s.copy(
            clips = workingClips,
            selectedClipId = createdIds.firstOrNull(),
            selectedClipIds = createdIds,
            fontIdByClipId = fontMap,
            textStyleByClipId = styleMap,
            textLaneByClipId = laneMap,
            adjustmentClipIds = adjSet
        )
        recalc()
        if (createdIds.size > 1) toast("Duplicated ${createdIds.size} clips")
        else if (jumpedLayer) toast("Duplicated onto upper layer")
    }

    private data class ClipboardClipMeta(
        val fontId: String? = null,
        val textStyle: TextStyleMeta? = null,
        val textLane: Int? = null,
        val isAdjustment: Boolean = false
    )

    private var clipboardClipMeta: ClipboardClipMeta? = null

    fun copySelected() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        clipboardClipMeta = ClipboardClipMeta(
            fontId = s.fontIdByClipId[clip.id],
            textStyle = s.textStyleByClipId[clip.id],
            textLane = s.textLaneByClipId[clip.id],
            isAdjustment = clip.id in s.adjustmentClipIds
        )
        _ui.value = s.copy(clipboardClip = clip)
        toast("Copied ${clip.label}")
    }

    fun cutSelected() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        clipboardClipMeta = ClipboardClipMeta(
            fontId = s.fontIdByClipId[clip.id],
            textStyle = s.textStyleByClipId[clip.id],
            textLane = s.textLaneByClipId[clip.id],
            isAdjustment = clip.id in s.adjustmentClipIds
        )
        _ui.value = s.copy(clipboardClip = clip)
        deleteSelected()
        toast("Cut ${clip.label}")
    }

    fun pasteAtPlayhead() {
        val s = _ui.value
        val src = s.clipboardClip ?: return
        if (s.trackStates[src.track]?.locked == true) { toast("Track is locked"); return }
        snap()
        val dur = TimelineEngine.clipDuration(src, s.assetsById)
        val lane = clipboardClipMeta?.textLane ?: s.textLaneByClipId[src.id] ?: 0
        val collisionClips = if (src.track == TimelineTrack.TEXT) {
            s.clips.filter { it.track == TimelineTrack.TEXT && (s.textLaneByClipId[it.id] ?: 0) == lane }
        } else s.clips
        val start = TimelineEngine.resolveTimelineStart(
            desired = max(0.0, s.playheadSec),
            duration = dur,
            track = src.track,
            clipId = "",
            scalePxPerSec = 42.0,
            direction = 1.0,
            allClips = collisionClips,
            assetsById = s.assetsById,
            playhead = s.playheadSec,
            magneticSnap = false
        )
        val copy = src.copy(id = generateUid(), startAt = start)
        val fontMap = s.fontIdByClipId.toMutableMap()
        val styleMap = s.textStyleByClipId.toMutableMap()
        val laneMap = s.textLaneByClipId.toMutableMap()
        val adjSet = s.adjustmentClipIds.toMutableSet()
        copyClipSidecarMeta(src.id, copy.id, fontMap, styleMap, laneMap, adjSet)
        clipboardClipMeta?.let { meta ->
            meta.fontId?.let { fontMap.putIfAbsent(copy.id, it) }
            meta.textStyle?.let { styleMap.putIfAbsent(copy.id, it) }
            meta.textLane?.let { laneMap.putIfAbsent(copy.id, it) }
            if (meta.isAdjustment) adjSet.add(copy.id)
        }
        _ui.value = s.copy(
            clips = s.clips + copy,
            selectedClipId = copy.id,
            fontIdByClipId = fontMap,
            textStyleByClipId = styleMap,
            textLaneByClipId = laneMap,
            adjustmentClipIds = adjSet
        )
        recalc()
        toast("Pasted ${src.label}")
    }

    fun rippleDeleteSelected() {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        val resolved = s.resolvedClips.find { it.clip.id == clip.id } ?: return
        val gap = resolved.duration
        val removeIds = if (s.linkedSelection) {
            PremiereEditOps.linkedClipIds(clip, s.clips, s.assetsById)
                .filter { id ->
                    val tr = s.clips.find { it.id == id }?.track
                    tr != null && s.trackStates[tr]?.locked != true
                }.toSet()
        } else setOf(clip.id)
        val affectedTracks = s.clips.filter { it.id in removeIds }.map { it.track }.toSet()
        snap()
        _ui.value = s.copy(
            clips = s.clips.filterNot { it.id in removeIds }.map { c ->
                if (c.track in affectedTracks && c.startAt >= resolved.end) c.copy(startAt = max(0.0, c.startAt - gap)) else c
            },
            selectedClipId = null,
            fontIdByClipId = s.fontIdByClipId - removeIds,
            textStyleByClipId = s.textStyleByClipId - removeIds,
            textLaneByClipId = s.textLaneByClipId - removeIds,
            adjustmentClipIds = s.adjustmentClipIds - removeIds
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
            // The vsync clock and the fallback timer stamp time differently, so a tick can land
            // slightly behind the last one. Never step against the playback direction.
            val forward = if (r >= 0) clamped - curPh else curPh - clamped
            if (forward >= 0.001) {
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

    // --------------------------------------------------------- Big Update ops

    // Keyframe curve & clipboard
    fun applyEasingPreset(preset: PremiereEditOps.EasingPreset) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        snap("Ease ${preset.label}")
        updateSelected { PremiereEditOps.applyEasingToClip(it, preset) }
        toast("Ease: ${preset.label}")
    }

    fun updateBezierHandles(x1: Float, y1: Float, x2: Float, y2: Float) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) return
        updateSelected {
            PremiereEditOps.applyBezierHandles(it, x1.toDouble(), y1.toDouble(), x2.toDouble(), y2.toDouble())
        }
    }

    fun copySelectedKeyframes() {
        val clip = _ui.value.selectedClip ?: run { toast("Select a clip"); return }
        val copied = PremiereEditOps.copyKeyframes(clip)
        if (copied.isEmpty()) { toast("No keyframes"); return }
        _ui.value = _ui.value.copy(clipboardKeyframes = copied)
        toast("Copied ${copied.size} KF")
    }

    fun pasteKeyframesAtPlayhead() {
        val s = _ui.value
        val clip = s.selectedClip ?: run { toast("Select a clip"); return }
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        if (s.clipboardKeyframes.isEmpty()) { toast("No copied KF"); return }
        val localT = (_playhead.value - clip.startAt).coerceAtLeast(0.0)
        snap("Paste Keyframes")
        updateSelected { PremiereEditOps.pasteKeyframesAt(it, s.clipboardKeyframes, localT, s.assetsById) }
        toast("Pasted ${s.clipboardKeyframes.size} KF")
    }

    fun batchApplyPresetToTrack() {
        val s = _ui.value
        val src = s.selectedClip ?: run { toast("Select a clip"); return }
        if (s.trackStates[src.track]?.locked == true) { toast("Track is locked"); return }
        val copied = PremiereEditOps.copyKeyframes(src)
        if (copied.isEmpty()) { toast("No keyframes to copy"); return }
        val targetIds = s.clips.filter { it.track == src.track && it.id != src.id }.map { it.id }.toSet()
        if (targetIds.isEmpty()) { toast("No other clips on ${src.track.label}"); return }
        snap("Batch KF ${src.track.label}")
        val updated = PremiereEditOps.batchApplyPresetToClips(s.clips, targetIds) { target ->
            val targetDur = max(0.1, TimelineEngine.clipDuration(target, s.assetsById))
            val srcDur = max(0.1, TimelineEngine.clipDuration(src, s.assetsById))
            val ratio = (targetDur / srcDur).coerceIn(0.25, 4.0)
            copied.map { kf -> kf.copy(time = (kf.time * ratio).coerceIn(0.0, targetDur)) }.sortedBy { it.time }
        }
        _ui.value = s.copy(clips = updated)
        recalc()
        toast("Applied KF to ${targetIds.size} clips")
    }

    fun deleteSelectedKeyframeAt(index: Int) {
        val s = _ui.value
        val clip = s.selectedClip ?: return
        if (s.trackStates[clip.track]?.locked == true) { toast("Track is locked"); return }
        if (index !in clip.keyframes.indices) return
        snap("Delete Keyframe")
        updateSelected { PremiereEditOps.deleteKeyframeAt(it, index) }
    }

    // Documentary graphics & adjustment layers
    fun applyTitleTemplate(templateId: String) {
        val template = TitleTemplates.findById(templateId) ?: return
        val s = _ui.value
        val sel = s.selectedClip
        if (sel != null && sel.track == TimelineTrack.TEXT) {
            if (s.trackStates[sel.track]?.locked == true) { toast("Track is locked"); return }
            snap("Template ${template.label}")
            val styled = TitleTemplates.applyToClip(sel, template, replaceText = false)
            val bg = template.bgStyle
            val meta = TextStyleMeta(
                bgHex = bg.bgHex,
                bgAlpha = bg.bgAlpha,
                bgRadiusDp = bg.bgRadiusDp,
                bgPadH = bg.bgPadH,
                bgPadV = bg.bgPadV,
                shadow = bg.shadow,
                templateId = template.id,
                animIn = bg.animIn
            )
            _ui.value = s.copy(
                clips = s.clips.map { if (it.id == sel.id) styled else it },
                textStyleByClipId = s.textStyleByClipId + (sel.id to meta),
                fontIdByClipId = s.fontIdByClipId + (sel.id to template.fontId)
            )
            recalc()
            toast(template.label)
        } else {
            snap("Add ${template.label}")
            val newId = generateUid()
            val lane0Clips = s.clips.filter {
                it.track == TimelineTrack.TEXT && (s.textLaneByClipId[it.id] ?: 0) == 0
            }
            val start = TimelineEngine.resolveTimelineStart(
                desired = max(0.0, _playhead.value),
                duration = template.durationSec,
                track = TimelineTrack.TEXT,
                clipId = "",
                scalePxPerSec = 42.0,
                direction = 0.0,
                allClips = lane0Clips,
                assetsById = s.assetsById,
                playhead = _playhead.value,
                magneticSnap = false
            )
            val base = TimelineClip(
                id = newId,
                track = TimelineTrack.TEXT,
                startAt = start,
                trimIn = 0.0,
                trimOut = template.durationSec,
                text = template.defaultText,
                label = template.label
            )
            val styled = TitleTemplates.applyToClip(base, template, replaceText = true)
            val bg = template.bgStyle
            val meta = TextStyleMeta(
                bgHex = bg.bgHex,
                bgAlpha = bg.bgAlpha,
                bgRadiusDp = bg.bgRadiusDp,
                bgPadH = bg.bgPadH,
                bgPadV = bg.bgPadV,
                shadow = bg.shadow,
                templateId = template.id,
                animIn = bg.animIn
            )
            _ui.value = s.copy(
                clips = s.clips + styled,
                selectedClipId = newId,
                textLaneByClipId = s.textLaneByClipId + (newId to 0),
                textStyleByClipId = s.textStyleByClipId + (newId to meta),
                fontIdByClipId = s.fontIdByClipId + (newId to template.fontId),
                textEditRequestToken = s.textEditRequestToken + 1
            )
            recalc()
            toast("Added ${template.label}")
        }
    }

    fun updateTextStyle(clipId: String, mutate: (TextStyleMeta) -> TextStyleMeta) {
        val s = _ui.value
        val cur = s.textStyleByClipId[clipId] ?: TextStyleMeta()
        _ui.value = s.copy(textStyleByClipId = s.textStyleByClipId + (clipId to mutate(cur)))
    }

    fun addAdjustmentLayer() {
        val s = _ui.value
        if (s.trackStates[TimelineTrack.OVERLAY]?.locked == true) { toast("V3 locked"); return }
        snap("Add Adjustment Layer")
        val asset = MediaAsset(
            id = generateUid(),
            name = "Adjustment",
            kind = com.editpro.model.AssetKind.COLOR,
            durationSec = 5.0,
            colorHex = "#7B61FF"
        )
        val start = TimelineEngine.resolveTimelineStart(
            desired = max(0.0, _playhead.value),
            duration = 5.0,
            track = TimelineTrack.OVERLAY,
            clipId = "",
            scalePxPerSec = 42.0,
            direction = 0.0,
            allClips = s.clips,
            assetsById = s.assetsById + (asset.id to asset),
            playhead = _playhead.value,
            magneticSnap = false
        )
        val clip = TimelineClip(
            id = generateUid(),
            assetId = asset.id,
            track = TimelineTrack.OVERLAY,
            startAt = start,
            trimIn = 0.0,
            trimOut = 5.0,
            label = "ADJ Layer"
        )
        _ui.value = s.copy(
            assets = s.assets + asset,
            clips = s.clips + clip,
            selectedClipId = clip.id,
            adjustmentClipIds = s.adjustmentClipIds + clip.id
        )
        recalc()
        toast("Added Adjustment Layer")
    }

    fun toggleAdjustmentOnSelected() {
        val s = _ui.value
        val clip = s.selectedClip ?: run { toast("Select a visual clip"); return }
        if (!clip.track.isVisual) { toast("Visual clips only"); return }
        val isAdj = clip.id in s.adjustmentClipIds
        snap(if (isAdj) "Remove Adj" else "Set Adj")
        _ui.value = s.copy(
            adjustmentClipIds = if (isAdj) s.adjustmentClipIds - clip.id else s.adjustmentClipIds + clip.id
        )
        toast(if (isAdj) "Adjustment: OFF" else "Adjustment: ON")
    }

    // SRT & YouTube Chapters
    fun openDocExportSheet(show: Boolean) {
        _ui.value = _ui.value.copy(showDocExportSheet = show)
    }

    fun toggleOnlyChapterMarkers() {
        _ui.value = _ui.value.copy(onlyChapterMarkers = !_ui.value.onlyChapterMarkers)
    }

    fun shiftSrtOffset(deltaSec: Double) {
        _ui.value = _ui.value.copy(srtShiftSec = (_ui.value.srtShiftSec + deltaSec).coerceIn(-120.0, 120.0))
    }

    fun buildChapterExport(): com.editpro.project.ChapterExportResult {
        val s = _ui.value
        return SubtitleAndChapterCodec.exportYouTubeChapters(
            markers = s.markers,
            durationSec = s.durationSec,
            markerMetaByTimeKey = s.markerMetaByTimeKey,
            onlyChapterMarkers = s.onlyChapterMarkers
        )
    }

    fun buildSubtitleLintMessages(): List<String> {
        val s = _ui.value
        return SubtitleAndChapterCodec.lintSubtitles(s.clips, s.assetsById).map { issue ->
            "${issue.code.name}: ${issue.message}"
        }
    }

    fun importSrtFromUri(uri: Uri) {
        viewModelScope.launch {
            val raw = withContext(Dispatchers.IO) { readTextSafely(uri, MAX_SRT_IMPORT_BYTES) }
                .getOrElse { err -> toast(err.message ?: "SRT read failed"); return@launch }
            val s = _ui.value
            val imported = SubtitleAndChapterCodec.parseSrt(raw, shiftSec = s.srtShiftSec, track = TimelineTrack.TEXT)
            if (imported.isEmpty()) { toast("No valid SRT cues"); return@launch }
            snap("Import SRT (${imported.size})")
            val laneMap = s.textLaneByClipId.toMutableMap()
            val styleMap = s.textStyleByClipId.toMutableMap()
            val captionStyle = TextStyleMeta(bgHex = "#000000", bgAlpha = 0.72f, bgRadiusDp = 6f, shadow = true, templateId = "subtitle-caption")
            imported.forEach { c ->
                laneMap[c.id] = 0
                styleMap[c.id] = captionStyle
            }
            _ui.value = s.copy(
                clips = s.clips + imported,
                textLaneByClipId = laneMap,
                textStyleByClipId = styleMap
            )
            recalc()
            toast("Imported ${imported.size} cues")
        }
    }

    // ---------------------------------------------------------------- local AI (in-app)

    /** Whether on-device Local AI models should stay loaded while the app is open. */
    fun setLocalAiEnabled(on: Boolean) {
        val app = getApplication<Application>()
        com.editpro.ai.AiPrefs.setEnabled(app, on)
        _ui.value = _ui.value.copy(localAiEnabled = on)
        viewModelScope.launch(Dispatchers.IO) {
            if (on) com.editpro.ai.LocalAi.start(app) else com.editpro.ai.LocalAi.stop(app)
        }
    }

    fun openAiModelBrowser(task: com.editpro.ai.AiTask? = null) {
        val nextTask = task ?: _ui.value.aiBrowserTask
        com.editpro.ai.LocalAi.refreshInventory(getApplication())
        _ui.value = _ui.value.copy(showAiModelBrowser = true, aiBrowserTask = nextTask)
    }

    fun closeAiModelBrowser() {
        _ui.value = _ui.value.copy(showAiModelBrowser = false)
    }

    fun selectInstalledAiModel(task: com.editpro.ai.AiTask, fileName: String) {
        val app = getApplication<Application>()
        com.editpro.ai.AiPrefs.setActiveModel(app, task, fileName)
        viewModelScope.launch(Dispatchers.IO) {
            com.editpro.ai.LocalAi.reloadTask(app, task)
        }
        toast("Using $fileName")
    }

    fun deleteInstalledAiModel(task: com.editpro.ai.AiTask, fileName: String) {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            com.editpro.ai.AiModelStore.deleteModel(app, task, fileName)
            com.editpro.ai.LocalAi.reloadTask(app, task)
        }
        toast("Deleted $fileName")
    }

    fun onAiModelDownloaded(task: com.editpro.ai.AiTask, fileName: String) {
        toast("${task.label} ready ($fileName)")
    }

    /**
     * Imports a user-chosen model file into app-private storage, auto-detects its task, marks it
     * active, and immediately loads it. Invokes [onNeedsTaskChoice] when the file name is ambiguous.
     */
    fun importAiModelFromUri(
        uri: Uri,
        explicitTask: com.editpro.ai.AiTask? = null,
        onNeedsTaskChoice: (String) -> Unit = {}
    ) {
        val app = getApplication<Application>()
        toast("Importing AI model…")
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                com.editpro.ai.AiModelStore.importModelFromUri(app, uri, explicitTask)
            }
            res.onSuccess { installed ->
                withContext(Dispatchers.IO) {
                    com.editpro.ai.LocalAi.reloadTask(app, installed.task)
                }
                toast("${installed.task.label} ready (${installed.fileName})")
            }.onFailure { err ->
                if (err is com.editpro.ai.AiModelStore.AmbiguousModelTaskException) {
                    onNeedsTaskChoice(err.displayName)
                } else {
                    toast(err.message ?: "Model import failed")
                }
            }
        }
    }

    private fun requireAiModelOrBrowse(task: com.editpro.ai.AiTask): Boolean {
        val app = getApplication<Application>()
        val file = com.editpro.ai.AiModelStore.resolveActiveModelFile(app, task)
        if (file == null) {
            toast("Download a ${task.label} model first")
            openAiModelBrowser(task)
            return false
        }
        if (!com.editpro.ai.AiPrefs.isEnabled(app)) {
            com.editpro.ai.AiPrefs.setEnabled(app, true)
            _ui.value = _ui.value.copy(localAiEnabled = true)
        }
        return true
    }

    private fun selectedClipFile(): Triple<TimelineClip, MediaAsset, File>? {
        val s = _ui.value
        val clip = s.selectedClip ?: return null
        val asset = clip.assetId?.let { s.assetsById[it] } ?: return null
        val path = asset.localPath ?: return null
        val file = File(path)
        if (!file.exists()) return null
        return Triple(clip, asset, file)
    }

    /** Speech in the selected clip to caption clips on the text track (on-device Whisper). */
    fun aiTranscribeSelected() {
        if (!requireAiModelOrBrowse(com.editpro.ai.AiTask.TRANSCRIBE)) return
        val picked = selectedClipFile() ?: run { toast("Select an audio or video clip"); return }
        val (clip, _, file) = picked
        val app = getApplication<Application>()
        toast("Transcribing…")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { com.editpro.ai.LocalAi.transcribe(app, file) }
            if (result == null || result.srt.isBlank()) {
                toast("Transcription failed — try another speech model")
                return@launch
            }
            val s = _ui.value
            // Cue times are source time: line them up with where the clip sits on the timeline.
            val shift = clip.startAt - clip.trimIn
            val cues = com.editpro.project.SubtitleAndChapterCodec.parseSrt(
                result.srt, shiftSec = shift, track = TimelineTrack.TEXT
            )
            if (cues.isEmpty()) { toast("No speech found"); return@launch }
            snap("Transcribe (${cues.size})")
            val laneMap = s.textLaneByClipId.toMutableMap()
            val styleMap = s.textStyleByClipId.toMutableMap()
            val captionStyle = TextStyleMeta(bgHex = "#000000", bgAlpha = 0.72f, bgRadiusDp = 6f, shadow = true, templateId = "subtitle-caption")
            cues.forEach { c -> laneMap[c.id] = 0; styleMap[c.id] = captionStyle }
            _ui.value = s.copy(
                clips = s.clips + cues,
                textLaneByClipId = laneMap,
                textStyleByClipId = styleMap
            )
            recalc()
            toast("Added ${cues.size} captions")
        }
    }

    /** Denoised copy of the selected clip's audio, swapped in for the clip (on-device). */
    fun aiDenoiseSelected() {
        if (!requireAiModelOrBrowse(com.editpro.ai.AiTask.DENOISE)) return
        val picked = selectedClipFile() ?: run { toast("Select an audio or video clip"); return }
        val (clip, asset, file) = picked
        val app = getApplication<Application>()
        toast("Denoising…")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { com.editpro.ai.LocalAi.denoise(app, file) }
            if (result == null || result.first.isEmpty()) {
                toast("Denoise failed — check the audio clip")
                return@launch
            }
            val (bytes, _) = result
            val out = withContext(Dispatchers.IO) {
                val dir = File(app.filesDir, "ai").apply { mkdirs() }
                val f = File(dir, "${asset.name.substringBeforeLast('.')}_denoised.wav")
                runCatching { f.writeBytes(bytes); f }.getOrNull()
            }
            if (out == null) { toast("Could not save the denoised audio"); return@launch }
            val newAsset = asset.copy(
                id = generateUid(),
                name = out.name,
                mimeType = "audio/wav",
                localPath = out.absolutePath,
                sizeBytes = out.length(),
                bin = "Imported"
            )
            snap("Denoise audio")
            val s = _ui.value
            _ui.value = s.copy(
                assets = s.assets + newAsset,
                clips = s.clips.map { if (it.id == clip.id) it.copy(assetId = newAsset.id) else it }
            )
            recalc()
            toast("Denoised")
        }
    }

    /** Cut the subject out of the selected image (on-device ONNX); transparent PNG replaces it. */
    fun aiRemoveBackgroundSelected() {
        if (!requireAiModelOrBrowse(com.editpro.ai.AiTask.BACKGROUND)) return
        val picked = selectedClipFile() ?: run { toast("Select an image clip"); return }
        val (clip, asset, file) = picked
        val app = getApplication<Application>()
        toast("Removing background…")
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) { com.editpro.ai.LocalAi.removeBackground(app, file) }
            if (bytes == null || bytes.isEmpty()) {
                toast("Background removal failed — try u2netp.onnx")
                return@launch
            }
            val out = withContext(Dispatchers.IO) {
                val dir = File(app.filesDir, "ai").apply { mkdirs() }
                val f = File(dir, "${asset.name.substringBeforeLast('.')}_cutout.png")
                runCatching { f.writeBytes(bytes); f }.getOrNull()
            }
            if (out == null) { toast("Could not save the cutout"); return@launch }
            val newAsset = asset.copy(
                id = generateUid(),
                name = out.name,
                mimeType = "image/png",
                localPath = out.absolutePath,
                sizeBytes = out.length(),
                bin = "Imported"
            )
            snap("Remove background")
            val s = _ui.value
            _ui.value = s.copy(
                assets = s.assets + newAsset,
                clips = s.clips.map { if (it.id == clip.id) it.copy(assetId = newAsset.id) else it }
            )
            recalc()
            toast("Background removed")
        }
    }

    /** Finds the biggest face in the selected clip's frame (on-device BlazeFace) and centres on it. */
    fun aiCenterOnFace() {
        if (!requireAiModelOrBrowse(com.editpro.ai.AiTask.FACE)) return
        val picked = selectedClipFile() ?: run { toast("Select a clip"); return }
        val (_, _, file) = picked
        val app = getApplication<Application>()
        toast("Looking for faces…")
        viewModelScope.launch {
            val faces = withContext(Dispatchers.IO) { com.editpro.ai.LocalAi.faceDetect(app, file) }
            if (faces == null) {
                toast("Face detect failed — check the BlazeFace model")
                return@launch
            }
            val best = com.editpro.ai.AiModels.pickLargestFaceBox(faces)
            if (best == null) { toast("No faces found"); return@launch }
            val cx = (best[0] + best[2]) / 2f
            val cy = (best[1] + best[3]) / 2f
            snap("Centre on face")
            updateSelected { it.copy(x = (0.5 - cx) * 200.0, y = (0.5 - cy) * 200.0) }
            toast("Centred on face")
        }
    }

    fun exportSrtToUri(uri: Uri) {
        viewModelScope.launch {
            val s = _ui.value
            val srt = SubtitleAndChapterCodec.exportSrt(s.clips, s.assetsById, shiftSec = s.srtShiftSec)
            if (srt.isBlank()) { toast("No text cues to export"); return@launch }
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val scheme = uri.scheme?.lowercase()
                    require(scheme == "content" || scheme == "file")
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(srt.toByteArray(Charsets.UTF_8))
                    } ?: error("Cannot open destination")
                }.isSuccess
            }
            toast(if (ok) "SRT exported" else "SRT export failed")
        }
    }

    // Audio documentary mix
    private var lastAudioMixSnapMs = 0L

    fun updateAudioMix(mutate: (AudioMixMeta) -> AudioMixMeta) {
        // A slider fires this on every pixel. Snapshot once per gesture (changes closer than
        // 700 ms apart belong to the same drag) so undo works without flooding the stack.
        val now = System.currentTimeMillis()
        if (now - lastAudioMixSnapMs > 700L) {
            snap("Audio mix")
            lastAudioMixSnapMs = now
        }
        val next = mutate(_ui.value.audioMix)
        _ui.value = _ui.value.copy(audioMix = next)
    }

    fun applyTrackNormalization(targetLufs: Double = _ui.value.audioMix.normalizeTargetLufs.toDouble()) {
        val s = _ui.value
        val target = targetLufs.toFloat()
        val sel = s.selectedClip
        val candidateAsset = when {
            sel?.assetId != null && s.assetsById[sel.assetId]?.kind == com.editpro.model.AssetKind.AUDIO -> s.assetsById[sel.assetId]
            else -> s.resolvedClips.firstOrNull { it.clip.track.isAudio && it.clip.assetId != null }
                ?.let { s.assetsById[it.clip.assetId] }
        }
        if (candidateAsset == null) { toast("Add an audio clip first"); return }
        val uri = assetPlayableUri(candidateAsset) ?: run { toast("Missing audio source"); return }
        _ui.value = s.copy(audioMix = s.audioMix.copy(normalizeTargetLufs = target), lastLoudnessReadout = "Measuring…")
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) {
                runCatching {
                    liveAudioEngine.measureClipLoudness(
                        context = getApplication(),
                        uri = uri,
                        targetLufs = target
                    )
                }.getOrNull()
            }
            if (stats == null) {
                _ui.value = _ui.value.copy(lastLoudnessReadout = "-- LUFS")
                toast("Loudness measure failed")
                return@launch
            }
            val cur = _ui.value
            val trackKey = (sel?.takeIf { it.track.isAudio }?.track ?: TimelineTrack.AUDIO).name
            val nextGain = stats.suggestedGainDb.coerceIn(-24f, 12f)
            _ui.value = cur.copy(
                audioMix = cur.audioMix.copy(
                    trackGainByKey = cur.audioMix.trackGainByKey + (trackKey to nextGain),
                    normalizeTargetLufs = target
                ),
                lastLoudnessReadout = "%.1f LUFS (%+.1fdB)".format(stats.approxLufs, nextGain)
            )
            toast("Normalized → %.0f LUFS".format(target))
        }
    }

    // J/L Cuts & link alias
    fun toggleLinkSelection() = toggleLinkedSelection()

    fun applyJCut(offsetSec: Double = 0.75) {
        val s = _ui.value
        val cur = s.selectedClip ?: run { toast("Select incoming clip"); return }
        if (!cur.track.isVisual) { toast("Select a video clip"); return }
        val resolved = s.resolvedClips.sortedBy { it.start }
        val curR = resolved.firstOrNull { it.clip.id == cur.id } ?: return
        val prev = resolved.lastOrNull { it.clip.track == cur.track && it.end <= curR.start + 0.05 && it.clip.id != cur.id }?.clip
            ?: run { toast("No previous clip"); return }
        val linkedAudio = PremiereEditOps.linkedClipIds(cur, s.clips, s.assetsById)
            .mapNotNull { id -> s.clips.find { it.id == id && it.track.isAudio } }
            .firstOrNull()
        val (nPrev, nVid, nAud) = PremiereEditOps.applyJCut(prev, cur, linkedAudio, offsetSec, s.assetsById)
        snap("J-Cut")
        _ui.value = s.copy(
            clips = s.clips.map { c ->
                when (c.id) {
                    nPrev.id -> nPrev
                    nVid.id -> nVid
                    nAud?.id -> nAud
                    else -> c
                }
            }
        )
        recalc()
        toast("J-Cut %.2fs".format(offsetSec))
    }

    fun applyLCut(offsetSec: Double = 0.75) {
        val s = _ui.value
        val cur = s.selectedClip ?: run { toast("Select outgoing clip"); return }
        if (!cur.track.isVisual) { toast("Select a video clip"); return }
        val resolved = s.resolvedClips.sortedBy { it.start }
        val curR = resolved.firstOrNull { it.clip.id == cur.id } ?: return
        val next = resolved.firstOrNull { it.clip.track == cur.track && it.start >= curR.end - 0.05 && it.clip.id != cur.id }?.clip
            ?: run { toast("No next clip"); return }
        val linkedAudio = PremiereEditOps.linkedClipIds(cur, s.clips, s.assetsById)
            .mapNotNull { id -> s.clips.find { it.id == id && it.track.isAudio } }
            .firstOrNull()
        val (nVid, nAud, nNext) = PremiereEditOps.applyLCut(cur, linkedAudio, next, offsetSec, s.assetsById)
        snap("L-Cut")
        _ui.value = s.copy(
            clips = s.clips.map { c ->
                when (c.id) {
                    nVid.id -> nVid
                    nAud?.id -> nAud
                    nNext.id -> nNext
                    else -> c
                }
            }
        )
        recalc()
        toast("L-Cut %.2fs".format(offsetSec))
    }

    // Monitor guides & workspace presets
    fun setMonitorGuides(cfg: MonitorGuideConfig) {
        _ui.value = _ui.value.copy(monitorGuideConfig = cfg)
    }

    fun applyWorkspacePreset(name: String) {
        val s = _ui.value
        val nextGuides = when (name.lowercase()) {
            "shorts" -> MonitorGuideConfig(
                safeMargins = com.editpro.ui.SafeMarginMode.SHORTS_UI,
                ruleOfThirds = true,
                cropGuide = com.editpro.ui.CropGuideMode.SHORTS_916
            )
            "doc" -> MonitorGuideConfig(
                safeMargins = com.editpro.ui.SafeMarginMode.EBU_93_90,
                ruleOfThirds = true
            )
            "color", "audio", "graphics", "edit" -> s.monitorGuideConfig
            else -> s.monitorGuideConfig
        }
        val nextExport = when (name.lowercase()) {
            "shorts" -> s.exportSettings.copy(aspect = "portrait")
            "doc" -> s.exportSettings.copy(aspect = "landscape")
            else -> s.exportSettings
        }
        _ui.value = s.copy(
            activeWorkspacePreset = name,
            monitorGuideConfig = nextGuides,
            exportSettings = nextExport,
            scopesEnabled = if (name.equals("Color", ignoreCase = true)) true else s.scopesEnabled
        )
        toast("Workspace: $name")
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
        _ui.value = s.copy(
            isExporting = true, exportProgress = 0, exportStatus = "Preparing",
            exportStartedAtMs = System.currentTimeMillis()
        )
        exportJob?.cancel()
        ProxyStore.paused = true // the export needs the codecs
        exportJob = viewModelScope.launch {
            var result = try {
                val cur = _ui.value
                if (cur.useGpuExport) {
                    val gpuTextStyles = cur.textStyleByClipId.mapValues { (_, m) ->
                        TextBgStyle(
                            bgHex = m.bgHex,
                            bgAlpha = m.bgAlpha,
                            bgRadiusDp = m.bgRadiusDp,
                            bgPadH = m.bgPadH,
                            bgPadV = m.bgPadV,
                            shadow = m.shadow,
                            templateId = m.templateId,
                            animIn = m.animIn
                        )
                    }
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
                        customFonts = cur.customFonts,
                        textStyleByClipId = gpuTextStyles,
                        adjustmentClipIds = cur.adjustmentClipIds,
                        effects = cur.effects,
                        simpleTransitions = cur.simpleTransitions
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
            // A GPU export can fail without throwing (unsupported codec, odd size). Try the CPU
            // exporter before reporting the failure.
            if (!result.success && _ui.value.useGpuExport) {
                _ui.value = _ui.value.copy(exportStatus = "Retrying without the GPU")
                val cur = _ui.value
                result = try {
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
                } catch (error: Exception) {
                    com.editpro.media.ExportResult(
                        success = false,
                        message = error.message ?: "Export failed"
                    )
                }
            }
            val file = result.outputFile
            if (result.success && file != null) {
                // publish() reports failure by returning a message, never by throwing, so its text
                // is the only honest status. runCatching only guards against the unexpected.
                val publishMessage = withContext(Dispatchers.IO) {
                    runCatching { GalleryPublisher.publish(getApplication(), file, "${_ui.value.projectName}.mp4") }
                        .getOrElse { "Saved in the app only (${it.message ?: "could not add to Photos"})." }
                }
                _ui.value = _ui.value.copy(
                    isExporting = false,
                    exportProgress = 100,
                    exportStatus = publishMessage,
                    lastExportFile = file.absolutePath
                )
                toast(publishMessage)
            } else {
                _ui.value = _ui.value.copy(
                    isExporting = false,
                    exportStatus = result.message.ifBlank { "Export failed" }
                )
            }
        }
        exportJob?.invokeOnCompletion { ProxyStore.paused = false }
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

    fun saveProject(quiet: Boolean = false): Boolean {
        val s = _ui.value
        val app = getApplication<Application>()
        val json = ProjectSerializer.serializeProject(
            name = s.projectName,
            settings = com.editpro.model.ProjectSettings(
                width = s.exportSettings.resolvedDimensions().first,
                height = s.exportSettings.resolvedDimensions().second,
                fps = s.exportSettings.fps
            ),
            clips = s.clips,
            markers = s.markers,
            assets = s.assets
        )
        val mergedMarkerMeta = s.markerMetaByTimeKey.toMutableMap()
        s.markerColorByTimeKey.forEach { (kLong, colorIdx) ->
            val ks = kLong.toString()
            val existing = mergedMarkerMeta[ks]
            if (existing == null) mergedMarkerMeta[ks] = MarkerMeta(colorIndex = colorIdx)
            else if (existing.colorIndex != colorIdx) mergedMarkerMeta[ks] = existing.copy(colorIndex = colorIdx)
        }
        val meta = ProjectMeta(
            fontIdByClipId = s.fontIdByClipId,
            textLaneByClipId = s.textLaneByClipId,
            markerMetaByTimeKey = mergedMarkerMeta,
            textStyleByClipId = s.textStyleByClipId,
            audioMix = s.audioMix,
            adjustmentClipIds = s.adjustmentClipIds,
            activeLookId = s.activeLookId,
            activeTransitionId = s.activeTransitionId,
            activeSimpleTransitionId = s.activeSimpleTransitionId,
            markInSec = s.markInSec,
            markOutSec = s.markOutSec,
            useGpuExport = s.useGpuExport,
            exportAspect = s.exportSettings.aspect,
            exportResolution = s.exportSettings.resolution,
            exportFps = s.exportSettings.fps,
            trackHiddenKeys = s.trackStates.filterValues { it.hidden }.keys.map { it.name }.toSet(),
            trackMutedKeys = s.trackStates.filterValues { it.muted }.keys.map { it.name }.toSet(),
            trackLockedKeys = s.trackStates.filterValues { it.locked }.keys.map { it.name }.toSet(),
            trackSoloKeys = s.trackStates.filterValues { it.solo }.keys.map { it.name }.toSet(),
            waveformPeaksByAssetId = s.waveformPeaksByAssetId
        )
        // Write off the main thread, and atomically: a crash mid-write must not leave a
        // half-written project file behind.
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val file = projectFile()
                    val tmp = File(file.parentFile, "${file.name}.tmp")
                    tmp.writeText(json)
                    if (!tmp.renameTo(file)) {
                        file.writeText(json)
                        tmp.delete()
                    }
                    ProjectMetaStore.save(app, s.projectName, meta)
                    runCatching {
                        com.editpro.project.ProjectThumbnailStore.generateAndSave(
                            context = app,
                            projectName = s.projectName,
                            clips = s.clips,
                            assetsById = s.assetsById
                        )
                    }
                    true
                }.getOrDefault(false)
            }
            if (ok) {
                _ui.value = _ui.value.copy(thumbnailVersion = _ui.value.thumbnailVersion + 1)
            }
            if (!quiet) toast(if (ok) "Saved" else "Could not save the project")
        }
        return true
    }

    fun loadProject(name: String) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val file = File(app.filesDir, "projects/${name.safe()}.filmcraft")
            if (!file.exists()) { toast("Project not found"); return@launch }
            val (loaded, meta) = withContext(Dispatchers.IO) {
                val proj = runCatching { ProjectSerializer.deserializeProject(file.readText()) }.getOrNull()
                val sidecar = if (proj != null) ProjectMetaStore.load(app, name) else ProjectMeta()
                proj to sidecar
            }
            if (loaded == null) { toast("Could not open project"); return@launch }
            val prev = _ui.value
            undoStack.clear()
            redoStack.clear()
            _playhead.value = 0.0
            val restoredTracks = TimelineTrack.entries.associateWith { tr ->
                TrackState(
                    hidden = tr.name in meta.trackHiddenKeys,
                    muted = tr.name in meta.trackMutedKeys,
                    locked = tr.name in meta.trackLockedKeys,
                    solo = tr.name in meta.trackSoloKeys
                )
            }
            val restoredColors = meta.markerMetaByTimeKey.mapNotNull { (ks, mm) ->
                ks.toLongOrNull()?.let { it to mm.colorIndex.coerceIn(0, 7) }
            }.toMap()
            val restoredExport = ExportSettings(
                aspect = meta.exportAspect ?: prev.exportSettings.aspect,
                resolution = meta.exportResolution ?: prev.exportSettings.resolution,
                fps = meta.exportFps ?: prev.exportSettings.fps,
                rangeInSec = meta.markInSec,
                rangeOutSec = meta.markOutSec
            )
            _ui.value = EditorUiState(
                projectName = loaded.name,
                assets = loaded.assets,
                clips = loaded.clips,
                markers = loaded.markers,
                trackStates = restoredTracks,
                playheadSec = 0.0,
                effects = prev.effects,
                effectErrors = prev.effectErrors,
                simpleTransitions = prev.simpleTransitions,
                keyframePresets = prev.keyframePresets,
                importedEffectIds = prev.importedEffectIds,
                importedTransitionIds = prev.importedTransitionIds,
                customFonts = prev.customFonts,
                fontIdByClipId = meta.fontIdByClipId,
                textLaneByClipId = meta.textLaneByClipId,
                textStyleByClipId = meta.textStyleByClipId,
                markerColorByTimeKey = restoredColors,
                markerMetaByTimeKey = meta.markerMetaByTimeKey,
                adjustmentClipIds = meta.adjustmentClipIds,
                audioMix = meta.audioMix,
                waveformPeaksByAssetId = meta.waveformPeaksByAssetId,
                activeLookId = meta.activeLookId,
                activeTransitionId = meta.activeTransitionId,
                activeSimpleTransitionId = meta.activeSimpleTransitionId,
                markInSec = meta.markInSec,
                markOutSec = meta.markOutSec,
                useGpuExport = meta.useGpuExport,
                exportSettings = restoredExport
            )
            recalc()
            extractWaveformsForAssets(loaded.assets)
            toast("Opened ${loaded.name}")
        }
    }

    /**
     * Starts an empty project under [requestedName]. The name is the project's identity - it is
     * the file name - so a collision gets a number instead of overwriting the earlier project.
     */
    fun newProject(requestedName: String = "") {
        pause()
        val prev = _ui.value
        undoStack.clear()
        redoStack.clear()
        _playhead.value = 0.0
        _ui.value = EditorUiState(
            projectName = uniqueProjectName(requestedName),
            effects = prev.effects,
            effectErrors = prev.effectErrors,
            simpleTransitions = prev.simpleTransitions,
            keyframePresets = prev.keyframePresets,
            importedEffectIds = prev.importedEffectIds,
            importedTransitionIds = prev.importedTransitionIds,
            customFonts = prev.customFonts,
            useGpuExport = prev.useGpuExport
        )
    }

    /** "Doc" -> "Doc", or "Doc 2", "Doc 3" ... if that name is already a saved project. */
    private fun uniqueProjectName(requested: String): String {
        val base = requested.trim().ifEmpty { "Untitled" }
        val dir = File(getApplication<Application>().filesDir, "projects")
        var candidate = base
        var n = 2
        while (File(dir, "${candidate.safe()}.filmcraft").exists()) {
            candidate = "$base $n"
            n++
        }
        return candidate
    }

    fun listProjects(): List<String> {
        val dir = File(getApplication<Application>().filesDir, "projects")
        return dir.listFiles { f -> f.extension == "filmcraft" }
            ?.map { it.nameWithoutExtension }
            ?.sorted()
            ?: emptyList()
    }

    fun projectThumbnails(): Map<String, Pair<String, Long>> {
        val app = getApplication<Application>()
        return listProjects().mapNotNull { name ->
            val f = com.editpro.project.ProjectThumbnailStore.thumbFile(app, name)
            if (f.isFile && f.length() > 0L) name to (f.absolutePath to f.lastModified()) else null
        }.toMap()
    }

    fun deleteProject(name: String) {
        val app = getApplication<Application>()
        File(app.filesDir, "projects/${name.safe()}.filmcraft").delete()
        ProjectMetaStore.delete(app, name)
        com.editpro.project.ProjectThumbnailStore.delete(app, name)
    }

    fun renameProject(oldName: String, newName: String) {
        val app = getApplication<Application>()
        val dir = File(app.filesDir, "projects")
        val target = newName.trim().ifEmpty { "Untitled" }
        if (target == oldName) return
        val oldFile = File(dir, "${oldName.safe()}.filmcraft")
        val newFile = File(dir, "${target.safe()}.filmcraft")
        if (newFile.exists()) { toast("A project called \"$target\" already exists"); return }
        if (!oldFile.exists()) return
        if (!oldFile.renameTo(newFile)) { toast("Could not rename"); return }
        val oldMeta = ProjectMetaStore.metaFile(app, oldName)
        if (oldMeta.exists()) oldMeta.renameTo(ProjectMetaStore.metaFile(app, target))
        com.editpro.project.ProjectThumbnailStore.rename(app, oldName, target)
        if (_ui.value.projectName == oldName) _ui.value = _ui.value.copy(projectName = target)
        toast("Renamed to $target")
    }

    fun duplicateProject(name: String) {
        val app = getApplication<Application>()
        val dir = File(app.filesDir, "projects")
        val src = File(dir, "${name.safe()}.filmcraft")
        if (!src.exists()) return
        val copyName = uniqueProjectName("$name copy")
        val dst = File(dir, "${copyName.safe()}.filmcraft")
        if (!runCatching { src.copyTo(dst, overwrite = false) }.isSuccess) { toast("Could not duplicate"); return }
        val srcMeta = ProjectMetaStore.metaFile(app, name)
        if (srcMeta.exists()) runCatching { srcMeta.copyTo(ProjectMetaStore.metaFile(app, copyName), overwrite = true) }
        com.editpro.project.ProjectThumbnailStore.duplicate(app, name, copyName)
        toast("Duplicated as $copyName")
    }

    private fun String.safe() = replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().ifEmpty { "Untitled" }
}
