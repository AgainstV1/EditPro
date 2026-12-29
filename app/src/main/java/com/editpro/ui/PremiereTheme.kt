package com.editpro.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Adobe Premiere Pro-inspired Spectrum dark design tokens for EditPro.
 * Grounded in Adobe's dvaui dark neutral ramp, macOS dark chrome, and Premiere Pro 2024–2026 UI.
 */
object PrTheme {
    // Structural dark neutral ramp
    val BgWindow = Color(0xFF141414)
    val BgWindowChrome = Color(0xFF1B1B1D)
    val BgPanel = Color(0xFF1E1E1E)
    val BgPanelDeep = Color(0xFF191919)
    val BgPanelHeader = Color(0xFF232323)
    val BgPanelElevated = Color(0xFF262626)
    val BgControl = Color(0xFF303030)
    val BgControlHover = Color(0xFF3A3A3A)
    val BgInput = Color(0xFF252525)
    val BgMonitorSurround = Color(0xFF0A0A0A)
    val BgTimelineLane = Color(0xFF1A1A1A)
    val BgTimelineLaneAlt = Color(0xFF1E1E1E)
    val BgTrackHeader = Color(0xFF222222)
    val BgRuler = Color(0xFF1C1C1C)

    // macOS frosted menu surface tokens
    val BgMenuFrosted = Color(0xEB222225)
    val MenuBorder = Color(0x2EFFFFFF)
    val MenuItemHover = Color(0xFF1473E6)

    // Borders & dividers
    val BgHover = Color(0xFF333336)
    val BgCard = Color(0xFF212124)
    val Divider = Color(0xFF0F0F0F)
    val Border = Color(0xFF353535)
    val BorderSubtle = Color(0xFF2B2B2B)
    val BorderStrong = Color(0xFF4B4B4B)
    val BorderFocus = Color(0xFF2D8CEB)
    val BorderHairline = Color(0x1FFFFFFF)

    // macOS + Premiere radii and hairline stroke widths
    val RadiusPanel = 7.dp
    val RadiusControl = 5.dp
    val RadiusMenu = 8.dp
    val RadiusCard = 9.dp
    val RadiusPill = 999.dp
    val Hairline = 0.5.dp

    // Premiere Spectrum accent blue
    val Blue = Color(0xFF1473E6)
    val BluePressed = Color(0xFF0D66D0)
    val BlueBright = Color(0xFF2D8CEB)
    val BlueTimecode = Color(0xFF3994F5)
    val BlueSoft = Color(0x331473E6)
    val BlueFocusBorder = Color(0xFF3C4046)

    // Badge colors (distinct EditPro identity matching adaptive launcher icon)
    val BadgeBg = Color(0xFF00005B)
    val BadgeSheen = Color(0xFF0A0B6E)
    val BadgeFrame = Color(0xFF8C8EFF)
    val BadgeFg = Color(0xFFB8BAFF)
    val BadgeText = Color(0xFFB3B3FF)
    val BadgeBorder = Color(0xFF4E50C8)

    // Text ramp
    val TextPrimary = Color(0xFFECECEC)
    val TextSecondary = Color(0xFFB4B4B4)
    val TextMuted = Color(0xFF8A8A8E)
    val TextDim = Color(0xFF66666B)

    // Premiere-style clip label colors
    val ClipVideo1 = Color(0xFF2D769E)       // Cerulean / Iris video
    val ClipVideo1Header = Color(0xFF4C99C4)
    val ClipVideo2 = Color(0xFF356A8A)
    val ClipVideo2Header = Color(0xFF5B93B5)
    val ClipOverlay = Color(0xFF6B4C9A)      // Violet / Lavender graphic overlay
    val ClipOverlayHeader = Color(0xFF9373C7)
    val PurpleAdj = Color(0xFF7B4EC2)        // Adjustment layer accent
    val ClipText = Color(0xFF8C4A7E)         // Rose / Magenta titles
    val ClipTextHeader = Color(0xFFB86DA8)
    val ClipAudio1 = Color(0xFF1B7A63)       // Emerald audio
    val ClipAudio1Wave = Color(0xFF3AC49F)
    val ClipAudio2 = Color(0xFF276887)       // Teal-blue music
    val ClipAudio2Wave = Color(0xFF5BB2DA)
    val ClipSolid = Color(0xFF4A5568)

    // Status & Timeline render bar
    val RenderYellow = Color(0xFFE5C02B)
    val RenderGreen = Color(0xFF2EA866)
    val RenderRed = Color(0xFFD9443B)
    val Danger = Color(0xFFE04843)
    val Warning = Color(0xFFE59F28)
    val AmberWarn = Color(0xFFF0AD38)
    val CyanMarker = Color(0xFF3CC7D6)
    val FxBadgeActive = Color(0xFF8E63CE)
    val FxBadgeNeutral = Color(0xFF4A4A4A)
    val InOutShade = Color(0x283994F5)

    // Tabular monospace style so timecode never shifts horizontally
    val TimecodeLarge = TextStyle(
        color = BlueTimecode,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        letterSpacing = 0.2.sp
    )

    val TimecodeMedium = TextStyle(
        color = BlueTimecode,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        letterSpacing = 0.15.sp
    )

    val TimecodeDuration = TextStyle(
        color = TextSecondary,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Normal,
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        letterSpacing = 0.15.sp
    )

    val PanelTabActive = TextStyle(
        color = TextPrimary,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.05.sp
    )

    val PanelTabInactive = TextStyle(
        color = TextMuted,
        fontSize = 11.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.05.sp
    )

    val SectionTitle = TextStyle(
        color = TextPrimary,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold
    )

    val ControlLabel = TextStyle(
        color = TextSecondary,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Normal
    )

    val ValueReadout = TextStyle(
        color = BlueTimecode,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Medium,
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum"
    )
}

/**
 * Formats shortcut hint labels using standard keyboard names (`Ctrl`, `Alt`, `Shift`, `Del`)
 * by default, or macOS symbols (`⌘`, `⌥`, `⇧`, `⌫`) only when [macStyle] is explicitly true.
 */
fun formatShortcutHint(raw: String, macStyle: Boolean = false): String {
    if (!macStyle) return raw
    return raw
        .replace(Regex("\\bCtrl\\s*\\+\\s*Shift\\s*\\+\\s*", RegexOption.IGNORE_CASE), "⌘⇧")
        .replace(Regex("\\bShift\\s*\\+\\s*", RegexOption.IGNORE_CASE), "⇧")
        .replace(Regex("\\bCtrl\\s*\\+\\s*", RegexOption.IGNORE_CASE), "⌘")
        .replace(Regex("\\bAlt\\s*\\+\\s*", RegexOption.IGNORE_CASE), "⌥")
        .replace(Regex("\\b(Delete|Del)\\b", RegexOption.IGNORE_CASE), "⌫")
}

/**
 * Formats seconds as SMPTE non-drop timecode `HH:MM:SS:FF` (Premiere Pro style).
 * Pure Kotlin so it is directly unit-testable on the JVM.
 */
fun formatSmpte(seconds: Double, fps: Int = 30): String {
    val safeFps = fps.coerceIn(1, 120)
    val t = max(0.0, if (seconds.isFinite()) seconds else 0.0)
    val totalFrames = (t * safeFps).roundToInt()
    val ff = totalFrames % safeFps
    val totalSec = totalFrames / safeFps
    val ss = totalSec % 60
    val mm = (totalSec / 60) % 60
    val hh = totalSec / 3600
    return "%02d:%02d:%02d:%02d".format(hh, mm, ss, ff)
}

/** Formats ruler tick labels cleanly depending on zoom level. */
fun formatRulerTick(seconds: Double, fps: Int = 30): String {
    val t = max(0.0, seconds)
    val m = floor(t / 60.0).toInt()
    val s = floor(t % 60.0).toInt()
    val ff = floor((abs(t - floor(t))) * fps.coerceIn(1, 120)).toInt()
    return if (ff == 0) "%02d:%02d:00".format(m, s) else "%02d:%02d:%02d".format(m, s, ff)
}

/**
 * Lets vertical desktop mouse-wheel scrolling drive a horizontal [androidx.compose.foundation.ScrollState].
 * Runs on [androidx.compose.ui.input.pointer.PointerEventPass.Initial] so scrolling works even when
 * hovering directly over clickable pill/tab buttons.
 */
fun androidx.compose.ui.Modifier.mouseWheelHorizontalScroll(
    scrollState: androidx.compose.foundation.ScrollState,
    stepPx: Float = 52f
): androidx.compose.ui.Modifier = this.pointerInput(scrollState) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            if (event.type == androidx.compose.ui.input.pointer.PointerEventType.Scroll) {
                val delta = event.changes.firstOrNull()?.scrollDelta ?: continue
                val dominant = if (abs(delta.x) > abs(delta.y)) delta.x else delta.y
                if (dominant != 0f) {
                    val consumed = scrollState.dispatchRawDelta(dominant * stepPx)
                    if (consumed != 0f) {
                        event.changes.forEach { it.consume() }
                    }
                }
            }
        }
    }
}

/** Convenience wrapper combining [mouseWheelHorizontalScroll] with Compose `horizontalScroll`. */
fun androidx.compose.ui.Modifier.horizontalWheelScroll(
    scrollState: androidx.compose.foundation.ScrollState
): androidx.compose.ui.Modifier =
    this.mouseWheelHorizontalScroll(scrollState)
        .horizontalScroll(scrollState)
