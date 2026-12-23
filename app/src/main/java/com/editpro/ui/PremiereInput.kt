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
 * Pure-Kotlin command representation for Adobe Premiere Pro keyboard shortcuts.
 * Mapped in [mapPremiereShortcut] so every binding is directly unit-testable on the JVM.
 */
sealed interface PremiereCommand {
    data class SelectTool(val tool: PremiereTool) : PremiereCommand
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
    textFieldFocused: Boolean = false
): PremiereCommand? {
    val k = key.lowercase()

    // Always allow save while typing
    if (ctrl && !alt && !shift && k == "s") return PremiereCommand.SaveProject

    // Block editing & single-key tool shortcuts while typing inside Text/Search inputs
    if (textFieldFocused) return null

    // Ctrl / Cmd chords
    if (ctrl && !alt) {
        return when {
            !shift && k == "z" -> PremiereCommand.Undo
            shift && k == "z" -> PremiereCommand.Redo
            !shift && k == "y" -> PremiereCommand.Redo
            !shift && k == "k" -> PremiereCommand.AddEdit
            shift && k == "k" -> PremiereCommand.AddEditAllTracks
            shift && k == "x" -> PremiereCommand.ClearInOut
            !shift && k == "c" -> PremiereCommand.Copy
            !shift && k == "x" -> PremiereCommand.Cut
            !shift && k == "v" -> PremiereCommand.Paste
            !shift && k == "d" -> PremiereCommand.Duplicate
            !shift && k == "i" -> PremiereCommand.ImportMedia
            !shift && k == "m" -> PremiereCommand.SelectWorkspace(PremiereWorkspace.EXPORT)
            else -> null
        }
    }

    // Alt (+ optional Shift) workspace switching (Premiere Alt+Shift+1..5 and Fold Edit Pro Alt+1..5)
    if (alt && !ctrl) {
        return when (k) {
            "1" -> PremiereCommand.SelectWorkspace(PremiereWorkspace.EDITING)
            "2" -> PremiereCommand.SelectWorkspace(PremiereWorkspace.COLOR)
            "3" -> PremiereCommand.SelectWorkspace(PremiereWorkspace.EFFECTS)
            "4" -> PremiereCommand.SelectWorkspace(PremiereWorkspace.AUDIO)
            "5" -> PremiereCommand.SelectWorkspace(PremiereWorkspace.EXPORT)
            else -> null
        }
    }

    // Delete / Backspace
    if (k == "delete" || k == "backspace" || k == "del") {
        return if (shift) PremiereCommand.RippleDelete else PremiereCommand.DeleteSelected
    }

    // Shift-modified navigation
    if (shift && !ctrl && !alt) {
        return when (k) {
            "arrowleft", "left" -> PremiereCommand.StepFrames(-5)
            "arrowright", "right" -> PremiereCommand.StepFrames(5)
            "i" -> PremiereCommand.GoToIn
            "o" -> PremiereCommand.GoToOut
            "/" -> PremiereCommand.ToggleShortcutsOverlay // '?'
            else -> null
        }
    }

    // Single-key Premiere Pro default shortcuts
    return when (k) {
        " ", "space" -> PremiereCommand.TogglePlay
        "j" -> PremiereCommand.ShuttleReverse
        "k" -> PremiereCommand.ShuttleStop
        "l" -> PremiereCommand.ShuttleForward
        "arrowleft", "left" -> PremiereCommand.StepFrames(-1)
        "arrowright", "right" -> PremiereCommand.StepFrames(1)
        "arrowup", "up" -> PremiereCommand.PrevEditPoint
        "arrowdown", "down" -> PremiereCommand.NextEditPoint
        "home" -> PremiereCommand.GoToStart
        "end" -> PremiereCommand.GoToEnd

        // Tools
        "v" -> PremiereCommand.SelectTool(PremiereTool.SELECTION)
        "a" -> PremiereCommand.SelectTool(PremiereTool.TRACK_SELECT)
        "b" -> PremiereCommand.SelectTool(PremiereTool.RIPPLE)
        "n" -> PremiereCommand.SelectTool(PremiereTool.ROLLING)
        "r" -> PremiereCommand.SelectTool(PremiereTool.RATE_STRETCH)
        "c" -> PremiereCommand.SelectTool(PremiereTool.RAZOR)
        "y" -> PremiereCommand.SelectTool(PremiereTool.SLIP)
        "u" -> PremiereCommand.SelectTool(PremiereTool.SLIDE)
        "p" -> PremiereCommand.SelectTool(PremiereTool.PEN)
        "h" -> PremiereCommand.SelectTool(PremiereTool.HAND)
        "z" -> PremiereCommand.SelectTool(PremiereTool.ZOOM)
        "t" -> PremiereCommand.SelectTool(PremiereTool.TYPE)

        // Marks, Trim, Snap, Zoom
        "i" -> PremiereCommand.MarkIn
        "o" -> PremiereCommand.MarkOut
        "m" -> PremiereCommand.AddMarker
        "s" -> PremiereCommand.ToggleSnap
        "q" -> PremiereCommand.TrimHeadToPlayhead
        "w" -> PremiereCommand.TrimTailToPlayhead
        "=", "+" -> PremiereCommand.ZoomIn
        "-", "_" -> PremiereCommand.ZoomOut
        "\\", "backslash" -> PremiereCommand.ZoomFit
        "?", "f1" -> PremiereCommand.ToggleShortcutsOverlay
        else -> null
    }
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
            PremiereTool.entries.map { Entry(it.hotkey, it.label) }
        ),
        Group(
            "Playback & Shuttle",
            listOf(
                Entry("Space", "Play / Pause"),
                Entry("J / K / L", "Shuttle Reverse / Stop / Forward (1x → 2x → 4x)"),
                Entry("← / →", "Step 1 Frame Back / Forward"),
                Entry("Shift + ← / →", "Step 5 Frames Back / Forward"),
                Entry("↑ / ↓", "Previous / Next Edit Point"),
                Entry("Home / End", "Go to Sequence Start / End")
            )
        ),
        Group(
            "Trim & Edit",
            listOf(
                Entry("Ctrl + K", "Add Edit (Split at Playhead)"),
                Entry("Ctrl + Shift + K", "Add Edit on All Tracks"),
                Entry("Q / W", "Ripple Trim Head / Tail to Playhead"),
                Entry("Delete", "Delete Selected Clip"),
                Entry("Shift + Delete", "Ripple Delete Selected Clip"),
                Entry("Ctrl + Z / Ctrl + Shift + Z", "Undo / Redo"),
                Entry("Ctrl + C / X / V", "Copy / Cut / Paste Clip"),
                Entry("Ctrl + D", "Duplicate Selected Clip")
            )
        ),
        Group(
            "Marks, Timeline & Mouse",
            listOf(
                Entry("I / O", "Mark In / Mark Out (Export Range)"),
                Entry("Shift + I / O", "Go to In / Out Point"),
                Entry("Ctrl + Shift + X", "Clear In & Out"),
                Entry("M", "Add Marker"),
                Entry("S", "Toggle Magnetic Snap"),
                Entry("= / - / \\", "Zoom In / Out / Fit Sequence"),
                Entry("Mouse Wheel", "Scroll Timeline (Alt+Wheel = Zoom)"),
                Entry("Right-Click Clip", "Open Context Menu"),
                Entry("Alt + 1..4 / Ctrl + M", "Switch Workspace / Export")
            )
        )
    )
}
