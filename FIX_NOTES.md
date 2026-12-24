# UI lag fix and drag and drop

NOT COMPILED OR DEVICE-TESTED (no Android SDK where this was written). Let CI build it on a PR.

## Apply
    git checkout -b fix/ui-lag-and-bin-drop main
    git am editpro-fix.patch

## Changes
- New `fast` build type (non-debuggable, debug-signed, installs beside the old app as com.editpro.fast).
- CI uploads it as `editpro-fast-apk`.
- Project bin accepts files dragged from another app (split screen / desktop mode).
  VO and SFX tabs accept audio only.

## Still to do if lag remains (from code reading, not profiled)
`MainActivity` collects the whole `EditorUiState` and passes it to `EditorScreen`. Playback writes
`playheadSec` into it every frame, which likely recomposes most of the editor per frame.
Move the playhead into its own StateFlow and read it only in the timeline playhead, timecode and
preview. Drag movement in the timeline and bin is also worth profiling.
