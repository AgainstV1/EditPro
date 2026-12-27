package com.editpro.ui

/**
 * Adobe Premiere Pro Tools panel definitions with exact default hotkeys.
 */
enum class PremiereTool(val hotkey: String, val label: String, val hint: String) {
    SELECTION("V", "Selection Tool", "Select, move, and trim clip edges"),
    TRACK_SELECT("A", "Track Select Forward", "Select clip and clips forward on track"),
    RIPPLE("B", "Ripple Edit Tool", "Trim clip edge and shift downstream clips"),
    ROLLING("N", "Rolling Edit Tool", "Move edit point between adjacent clips"),
    RATE_STRETCH("R", "Rate Stretch Tool", "Adjust clip duration by changing speed"),
    RAZOR("C", "Razor Tool", "Click any clip on timeline to split"),
    SLIP("Y", "Slip Tool", "Shift clip in/out content keeping duration"),
    SLIDE("U", "Slide Tool", "Move clip position on track"),
    PEN("P", "Pen Tool", "Add keyframes at playhead"),
    HAND("H", "Hand Tool", "Drag to pan the timeline"),
    ZOOM("Z", "Zoom Tool", "Tap to zoom in, Shift/Alt+tap to zoom out"),
    TYPE("T", "Type Tool", "Add text / title clip at playhead")
}

/**
 * Premiere Pro top workspace tabs.
 */
enum class PremiereWorkspace(val label: String, val shortcut: String) {
    EDITING("Editing", "Alt+1"),
    COLOR("Color", "Alt+2"),
    EFFECTS("Effects", "Alt+3"),
    AUDIO("Audio", "Alt+4"),
    EXPORT("Export", "Ctrl+M")
}

/**
 * Docked panel focus identifiers (drives the active Premiere blue border).
 */
enum class PremierePanel {
    SOURCE_CONTROLS,
    PROGRAM_MONITOR,
    PROJECT_BIN,
    INSPECTOR,
    TIMELINE
}

/**
 * Pure-Kotlin command representation for EditPro / Premiere-style keyboard shortcuts.
 * Mapped in [mapPremiereShortcut] so every binding is directly unit-testable on the JVM.
 */
sealed interface PremiereCommand {
    data class SelectTool(val tool: PremiereTool, val sticky: Boolean = false) : PremiereCommand
    data class SelectWorkspace(val workspace: PremiereWorkspace) : PremiereCommand
    data object TogglePlay : PremiereCommand
    data object ShuttleReverse : PremiereCommand
    data object ShuttleStop : PremiereCommand
    data object ShuttleForward : PremiereCommand
    data class StepFrames(val frames: Int) : PremiereCommand
    data object PrevEditPoint : PremiereCommand
    data object NextEditPoint : PremiereCommand
    data object GoToStart : PremiereCommand
    data object GoToEnd : PremiereCommand
    data object MarkIn : PremiereCommand
    data object MarkOut : PremiereCommand
    data object GoToIn : PremiereCommand
    data object GoToOut : PremiereCommand
    data object ClearInOut : PremiereCommand
    data object AddMarker : PremiereCommand
    data object ToggleSnap : PremiereCommand
    data object AddEdit : PremiereCommand
    data object AddEditAllTracks : PremiereCommand
    data object TrimHeadToPlayhead : PremiereCommand
    data object TrimTailToPlayhead : PremiereCommand
    data object DeleteSelected : PremiereCommand
    data object RippleDelete : PremiereCommand
    data object Undo : PremiereCommand
    data object Redo : PremiereCommand
    data object Copy : PremiereCommand
    data object Cut : PremiereCommand
    data object Paste : PremiereCommand
    data object Duplicate : PremiereCommand
    data object ZoomIn : PremiereCommand
    data object ZoomOut : PremiereCommand
    data object ZoomFit : PremiereCommand
    data object SaveProject : PremiereCommand
    data object ImportMedia : PremiereCommand
    data object ToggleShortcutsOverlay : PremiereCommand
    data object ToggleKeyframe : PremiereCommand
    data object PrevKeyframe : PremiereCommand
    data object NextKeyframe : PremiereCommand
    data object NextMarker : PremiereCommand
    data object PrevMarker : PremiereCommand
    data object SpeedDuration : PremiereCommand
    data object ToggleGuides : PremiereCommand
    data object ToggleAdjustment : PremiereCommand
    data object ExportChapters : PremiereCommand
    data object JCut : PremiereCommand
    data object LCut : PremiereCommand
    data object CopyKeyframes : PremiereCommand
    data object PasteKeyframes : PremiereCommand
    data object ToggleLinkSelection : PremiereCommand
    data class MoveToTrackExtent(val direction: Int) : PremiereCommand
    data class ExtendToTrackExtent(val direction: Int) : PremiereCommand
}

/**
 * Maps a normalized key name + modifier flags to a [PremiereCommand].
 *
 * Returns `null` whenever [textFieldFocused] is true (except safe Ctrl+S / Ctrl+Z chords)
 * so typing in a text clip or search box never accidentally triggers razor/delete/play!
 */
fun mapPremiereShortcut(
    key: String,
    ctrl: Boolean = false,
    shift: Boolean = false,
    alt: Boolean = false,
    textFieldFocused: Boolean = false,
    clipSelected: Boolean = false
): PremiereCommand? {
    val k = key.lowercase()

    // Always allow save while typing
    if (ctrl && !alt && !shift && k == "s") return PremiereCommand.SaveProject

    // Block editing & single-key tool shortcuts while typing inside Text/Search inputs
    if (textFieldFocused) return null

    // Ctrl + Alt chords
    if (ctrl && alt && !shift) {
        return when (k) {
            "a" -> PremiereCommand.ToggleAdjustment
            else -> null
        }
    }

    // Ctrl chords (keep Ctrl+Shift+Z as Redo higher priority than ZoomFit)
    if (ctrl && !alt) {
        return when {
            !shift && k == "z" -> PremiereCommand.Undo
            shift && k == "z" -> PremiereCommand.Redo
            !shift && k == "y" -> PremiereCommand.Redo
            !shift && (k == "arrowleft" || k == "left") && clipSelected -> PremiereCommand.ExtendToTrackExtent(-1)
            !shift && (k == "arrowright" || k == "right") && clipSelected -> PremiereCommand.ExtendToTrackExtent(1)
            !shift && k == "k" -> PremiereCommand.AddEdit
            shift && k == "k" -> PremiereCommand.AddEditAllTracks
            shift && k == "m" -> PremiereCommand.PrevMarker
            shift && k == "x" -> PremiereCommand.ClearInOut
            shift && k == "e" -> PremiereCommand.ExportChapters
            shift && k == "c" -> PremiereCommand.CopyKeyframes
            shift && k == "v" -> PremiereCommand.PasteKeyframes
            !shift && k == "l" -> PremiereCommand.ToggleLinkSelection
            !shift && k == "r" -> PremiereCommand.SpeedDuration
            !shift && k == "c" -> PremiereCommand.Copy
            !shift && k == "x" -> PremiereCommand.Cut
            !shift && k == "v" -> PremiereCommand.Paste
            !shift && k == "d" -> PremiereCommand.Duplicate
            !shift && k == "i" -> PremiereCommand.ImportMedia
            !shift && k == "m" -> PremiereCommand.SelectWorkspace(PremiereWorkspace.EXPORT)
            isZoomOutKey(k) -> PremiereCommand.ZoomOut
            isZoomInKey(k) -> PremiereCommand.ZoomIn
            k == "\\" || k == "backslash" -> PremiereCommand.ZoomFit
            else -> null
        }
    }

    // Alt (+ optional Shift) workspace switching, keyframe toggle, J/L cuts, and sticky tools
    if (alt && !ctrl) {
        return when (k) {
            "1" -> PremiereCommand.SelectWorkspace(PremiereWorkspace.EDITING)
            "2" -> PremiereCommand.SelectWorkspace(PremiereWorkspace.COLOR)
            "3" -> PremiereCommand.SelectWorkspace(PremiereWorkspace.EFFECTS)
            "4" -> PremiereCommand.SelectWorkspace(PremiereWorkspace.AUDIO)
            "5" -> PremiereCommand.SelectWorkspace(PremiereWorkspace.EXPORT)
            "k" -> PremiereCommand.ToggleKeyframe
            "s" -> PremiereCommand.ToggleSnap
            "j" -> PremiereCommand.JCut
            "l" -> PremiereCommand.LCut
            else -> if (!shift) {
                PremiereTool.entries.firstOrNull { it.hotkey.equals(k, ignoreCase = true) }
                    ?.let { PremiereCommand.SelectTool(it, sticky = true) }
            } else {
                null
            }
        }
    }

    // Delete / Backspace
    if (k == "delete" || k == "backspace" || k == "del") {
        return if (shift) PremiereCommand.RippleDelete else PremiereCommand.DeleteSelected
    }

    // Shift-modified navigation, keyframe, marker & zoom chords
    if (shift && !ctrl && !alt) {
        return when {
            k == "arrowleft" || k == "left" ->
                if (clipSelected) PremiereCommand.MoveToTrackExtent(-1) else PremiereCommand.StepFrames(-5)
            k == "arrowright" || k == "right" ->
                if (clipSelected) PremiereCommand.MoveToTrackExtent(1) else PremiereCommand.StepFrames(5)
            k == "k" -> PremiereCommand.ToggleKeyframe
            k == "m" -> PremiereCommand.NextMarker
            k == "i" -> PremiereCommand.GoToIn
            k == "o" -> PremiereCommand.GoToOut
            k == "z" -> PremiereCommand.ZoomFit
            isZoomOutKey(k) -> PremiereCommand.ZoomOut
            isZoomInKey(k) -> PremiereCommand.ZoomIn
            k == "/" || k == "?" -> PremiereCommand.ToggleShortcutsOverlay // '?'
            else -> null
        }
    }

    // Single-key Premiere Pro default shortcuts
    return when {
        k == " " || k == "space" -> PremiereCommand.TogglePlay
        k == "j" -> PremiereCommand.ShuttleReverse
        k == "k" -> PremiereCommand.ShuttleStop
        k == "l" -> PremiereCommand.ShuttleForward
        k == "arrowleft" || k == "left" -> PremiereCommand.StepFrames(-1)
        k == "arrowright" || k == "right" -> PremiereCommand.StepFrames(1)
        k == "arrowup" || k == "up" -> PremiereCommand.PrevEditPoint
        k == "arrowdown" || k == "down" -> PremiereCommand.NextEditPoint
        k == "home" -> PremiereCommand.GoToStart
        k == "end" -> PremiereCommand.GoToEnd

        // Tools
        k == "v" -> PremiereCommand.SelectTool(PremiereTool.SELECTION)
        k == "a" -> PremiereCommand.SelectTool(PremiereTool.TRACK_SELECT)
        k == "b" -> PremiereCommand.SelectTool(PremiereTool.RIPPLE)
        k == "n" -> PremiereCommand.SelectTool(PremiereTool.ROLLING)
        k == "r" -> PremiereCommand.SelectTool(PremiereTool.RATE_STRETCH)
        k == "c" -> PremiereCommand.SelectTool(PremiereTool.RAZOR)
        k == "y" -> PremiereCommand.SelectTool(PremiereTool.SLIP)
        k == "u" -> PremiereCommand.SelectTool(PremiereTool.SLIDE)
        k == "p" -> PremiereCommand.SelectTool(PremiereTool.PEN)
        k == "h" -> PremiereCommand.SelectTool(PremiereTool.HAND)
        k == "z" -> PremiereCommand.SelectTool(PremiereTool.ZOOM)
        k == "t" -> PremiereCommand.SelectTool(PremiereTool.TYPE)

        // Keyframes
        k == "f9" -> PremiereCommand.ToggleKeyframe
        k == "[" || k == "leftbracket" -> PremiereCommand.PrevKeyframe
        k == "]" || k == "rightbracket" -> PremiereCommand.NextKeyframe

        // Marks, Trim, Snap, Guides, Zoom
        k == "i" -> PremiereCommand.MarkIn
        k == "o" -> PremiereCommand.MarkOut
        k == "m" -> PremiereCommand.AddMarker
        k == "s" -> PremiereCommand.AddEdit
        k == "g" -> PremiereCommand.ToggleGuides
        k == "q" -> PremiereCommand.TrimHeadToPlayhead
        k == "w" -> PremiereCommand.TrimTailToPlayhead
        isZoomInKey(k) -> PremiereCommand.ZoomIn
        isZoomOutKey(k) -> PremiereCommand.ZoomOut
        k == "\\" || k == "backslash" -> PremiereCommand.ZoomFit
        k == "?" || k == "f1" -> PremiereCommand.ToggleShortcutsOverlay
        else -> null
    }
}

/**
 * Returns the tool that should remain active after executing a tool selection command.
 * [PremiereTool.TYPE] is one-shot by default and auto-returns to [PremiereTool.SELECTION]
 * unless [sticky] is true (e.g. `Alt + T`).
 */
fun resolveActiveToolAfterCommand(tool: PremiereTool, sticky: Boolean): PremiereTool =
    if (tool == PremiereTool.TYPE && !sticky) PremiereTool.SELECTION else tool

/**
 * True when a key chord should commit/finish text input editing and restore editor shortcuts.
 * `Shift + Enter` exits typing while letting plain `Enter` insert newlines inside title clips.
 */
fun isFinishTextEditKey(
    key: String,
    shift: Boolean,
    ctrl: Boolean = false,
    alt: Boolean = false
): Boolean {
    val k = key.lowercase()
    return !ctrl && !alt && ((k == "enter" && shift) || k == "escape")
}

private fun isZoomOutKey(k: String): Boolean = when (k) {
    "-", "_", "minus", "numpadsubtract", "numpad subtract" -> true
    else -> false
}

private fun isZoomInKey(k: String): Boolean = when (k) {
    "=", "+", "equals", "plus", "numpadadd", "numpad add", "numpadequals", "numpad equals" -> true
    else -> false
}

/**
 * Organized cheat sheet entries shown in the Keyboard Shortcuts modal (`?` or `F1`).
 */
object PremiereShortcutReference {
    data class Entry(val keys: String, val action: String)
    data class Group(val title: String, val entries: List<Entry>)

    val groups: List<Group> = listOf(
        Group(
            "Tools",
            PremiereTool.entries.map { Entry(it.hotkey, it.label) } + listOf(
                Entry("Alt + T", "Keep Type Tool Selected (Sticky)"),
                Entry("Shift + Enter / Esc", "Done Editing Text (Restore Shortcuts)")
            )
        ),
        Group(
            "Keyframes",
            listOf(
                Entry("Alt + K / Shift + K / F9", "Add / Remove Keyframe at Playhead"),
                Entry("Ctrl + Shift + C", "Copy Keyframes"),
                Entry("Ctrl + Shift + V", "Paste Keyframes at Playhead"),
                Entry("P", "Pen Tool (also toggles keyframe)"),
                Entry("[ / ]", "Previous / Next Keyframe")
            )
        ),
        Group(
            "Playback & Shuttle",
            listOf(
                Entry("Space", "Play / Pause"),
                Entry("J / K / L", "Shuttle Reverse / Stop / Forward (1x to 4x)"),
                Entry("Left / Right", "Step 1 Frame Back / Forward"),
                Entry("Shift + Left / Right", "Step 5 Frames Back / Forward"),
                Entry("Up / Down", "Previous / Next Edit Point"),
                Entry("Home / End", "Go to Sequence Start / End")
            )
        ),
        Group(
            "Trim & Edit",
            listOf(
                Entry("S / Ctrl + K", "Add Edit (Split at Playhead)"),
                Entry("Ctrl + Shift + K", "Add Edit on All Tracks"),
                Entry("Alt + J", "J-Cut (Audio Pre-Lap)"),
                Entry("Alt + L", "L-Cut (Audio Trail)"),
                Entry("Ctrl + L", "Toggle Linked Selection"),
                Entry("Ctrl + Alt + A", "Toggle Adjustment Layer"),
                Entry("Ctrl + R", "Speed / Duration Dialog"),
                Entry("Q / W", "Ripple Trim Head / Tail to Playhead"),
                Entry("Del", "Delete Selected Clip"),
                Entry("Shift + Del", "Ripple Delete Selected Clip"),
                Entry("Ctrl + Z / Ctrl + Shift + Z", "Undo / Redo"),
                Entry("Ctrl + C / X / V", "Copy / Cut / Paste Clip"),
                Entry("Ctrl + D", "Duplicate Selected Clip")
            )
        ),
        Group(
            "Documentary & Guides",
            listOf(
                Entry("G", "Toggle Program Monitor Guides"),
                Entry("Ctrl + Shift + E", "Export YouTube Chapters & SRT"),
                Entry("M", "Add Marker"),
                Entry("Shift + M / Ctrl + Shift + M", "Next / Previous Marker"),
                Entry("Ctrl + S", "Save Project"),
                Entry("Ctrl + I", "Import Media"),
                Entry("Ctrl + M", "Export Workspace")
            )
        ),
        Group(
            "Marks, Timeline & Mouse",
            listOf(
                Entry("I / O", "Mark In / Mark Out (Export Range)"),
                Entry("Shift + I / O", "Go to In / Out Point"),
                Entry("Ctrl + Shift + X", "Clear In & Out"),
                Entry("Alt + S", "Toggle Magnetic Snap"),
                Entry("= / + / Ctrl + =", "Zoom In Timeline (incl. NumPad +)"),
                Entry("- / _ / Ctrl + -", "Zoom Out Timeline (incl. NumPad -)"),
                Entry("\\ / Shift + Z", "Zoom Fit Sequence"),
                Entry("Mouse Wheel", "Scroll Timeline (Shift = Layers, Alt/Ctrl = Zoom)"),
                Entry("Right-Click Clip", "Open Context Menu"),
                Entry("Alt + 1..4 / Ctrl + M", "Switch Workspace / Export")
            )
        )
    )
}
