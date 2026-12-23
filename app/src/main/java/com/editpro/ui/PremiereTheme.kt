package com.editpro.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Adobe Premiere Pro-inspired Spectrum dark design tokens for Fold Edit Pro.
 * Grounded in Adobe's dvaui dark neutral ramp and Premiere Pro 2024–2026 UI.
 */
object PrTheme {
    // Structural dark neutral ramp
    val BgWindow = Color(0xFF141414)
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

    // Borders & dividers
    val Divider = Color(0xFF0F0F0F)
    val Border = Color(0xFF353535)
    val BorderSubtle = Color(0xFF2B2B2B)
    val BorderStrong = Color(0xFF4B4B4B)

    // Premiere Spectrum accent blue
    val Blue = Color(0xFF1473E6)
    val BluePressed = Color(0xFF0D66D0)
    val BlueBright = Color(0xFF2D8CEB)
    val BlueTimecode = Color(0xFF3994F5)
    val BlueSoft = Color(0x331473E6)
    val BlueFocusBorder = Color(0xFF2D8CEB)

    // Badge colors (distinct Fold Edit Pro identity with NLE heritage)
    val BadgeBg = Color(0xFF00005B)
    val BadgeText = Color(0xFFB3B3FF)
    val BadgeBorder = Color(0xFF4E50C8)

    // Text ramp
    val TextPrimary = Color(0xFFECECEC)
    val TextSecondary = Color(0xFFB4B4B4)
    val TextMuted = Color(0xFF7D7D7D)
    val TextDim = Color(0xFF5E5E5E)

    // Premiere-style clip label colors
    val ClipVideo1 = Color(0xFF2D769E)       // Cerulean / Iris video
    val ClipVideo1Header = Color(0xFF4C99C4)
    val ClipVideo2 = Color(0xFF356A8A)
    val ClipVideo2Header = Color(0xFF5B93B5)
    val ClipOverlay = Color(0xFF6B4C9A)      // Violet / Lavender graphic overlay
    val ClipOverlayHeader = Color(0xFF9373C7)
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
