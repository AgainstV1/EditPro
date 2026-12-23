package com.editpro.gpu

/**
 * Simple real-time transitions rendered on the GPU in both live preview and MP4 export.
 *
 * Pure Kotlin (no `android.*` imports) so transition math is unit-testable on the JVM.
 */
enum class SimpleTransition(val id: String, val label: String, val durationSec: Double = 0.6) {
    CROSS_DISSOLVE("cross-dissolve", "Cross Dissolve", 0.6),
    DIP_TO_BLACK("dip-black", "Dip to Black", 0.6),
    DIP_TO_WHITE("dip-white", "Dip to White", 0.6),
    SLIDE_LEFT("slide-left", "Slide Left", 0.5),
    SLIDE_RIGHT("slide-right", "Slide Right", 0.5),
    PUSH_UP("push-up", "Push Up", 0.5),
    ZOOM_IN("zoom-in", "Zoom In", 0.5),
    WIPE_FADE("soft-fade", "Fast Fade", 0.3);

    companion object {
        fun fromId(id: String?): SimpleTransition? =
            if (id.isNullOrBlank()) null else entries.firstOrNull { it.id == id }
    }
}
