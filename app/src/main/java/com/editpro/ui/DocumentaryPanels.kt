package com.editpro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlin.math.roundToInt

/** Lightweight UI item representing an Essential Graphics documentary template. */
data class TitleTemplateItem(
    val id: String,
    val label: String,
    val category: String = ""
)

val DEFAULT_WORKSPACE_PRESETS: List<String> = listOf(
    "Edit", "Doc", "Shorts", "Color", "Audio", "Graphics"
)

private val TEXT_SWATCHES: List<String> = listOf(
    "#FFFFFF", "#F5F2E9", "#F2C94C", "#3CC7D6", "#4B96FF", "#E05D6F", "#111114"
)

private val BG_SWATCHES: List<String> = listOf(
    "#000000", "#141419", "#1473E6", "#E04843", "#E59F28", "#2EA866", "#FFFFFF"
)

private val ALIGN_OPTIONS = listOf("left" to "L", "center" to "C", "right" to "R")
private val VPOS_OPTIONS = listOf("top" to "Top", "center" to "Mid", "bottom" to "Bot")
private val WEIGHT_OPTIONS = listOf(400 to "Reg", 500 to "Med", 700 to "Bold", 900 to "Heavy")
private val ANIM_OPTIONS = listOf(
    "none" to "None",
    "fade_up" to "Fade Up",
    "typewriter" to "Typewriter",
    "pop" to "Pop"
)

private val NORM_TARGETS = listOf(
    -14.0 to "-14 LUFS",
    -16.0 to "-16 LUFS",
    -23.0 to "-23 LUFS"
)

private fun parseHexColor(hex: String, fallback: Color = Color.White): Color {
    val clean = hex.trim().removePrefix("#")
    return runCatching {
        val value = clean.toLong(16)
        when (clean.length) {
            6 -> Color((0xFF000000L or value).toInt())
            8 -> Color(value.toInt())
            else -> fallback
        }
    }.getOrDefault(fallback)
}

// ---------------------------------------------------------------------------
// 1. Workspace Preset Strip
// ---------------------------------------------------------------------------

@Composable
fun PrWorkspacePresetStrip(
    activePreset: String,
    onSelectPreset: (String) -> Unit,
    presets: List<String> = DEFAULT_WORKSPACE_PRESETS,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .horizontalWheelScroll(rememberScrollState())
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        presets.forEach { preset ->
            val active = preset.equals(activePreset, ignoreCase = true)
            PrToggleChip(
                label = preset,
                active = active,
                activeColor = if (preset.equals("Doc", ignoreCase = true)) PrTheme.PurpleAdj else PrTheme.Blue
            ) { onSelectPreset(preset) }
        }
    }
}

// ---------------------------------------------------------------------------
// 2. Essential Graphics Template Strip & Text Style Controls
// ---------------------------------------------------------------------------

@Composable
fun PrTitleTemplateStrip(
    templates: List<TitleTemplateItem>,
    selectedTemplateId: String? = null,
    onPickTemplate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalWheelScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        templates.forEach { item ->
            val active = item.id == selectedTemplateId
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(PrTheme.RadiusControl))
                    .background(if (active) PrTheme.BlueSoft else PrTheme.BgControl)
                    .border(
                        0.75.dp,
                        if (active) PrTheme.BlueBright else PrTheme.Border,
                        RoundedCornerShape(PrTheme.RadiusControl)
                    )
                    .clickable { onPickTemplate(item.id) }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    item.label,
                    color = if (active) Color.White else PrTheme.TextPrimary,
                    fontSize = 9.5.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.category.isNotEmpty()) {
                    Text(
                        item.category.uppercase(),
                        color = if (active) PrTheme.BlueTimecode else PrTheme.TextDim,
                        fontSize = 7.5.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun PrTextStyleControls(
    textColor: String,
    strokeColor: String,
    strokeWidth: Float,
    shadowEnabled: Boolean,
    textAlign: String,
    verticalPosition: String,
    fontWeight: Int,
    bgEnabled: Boolean,
    bgColor: String,
    bgAlpha: Float,
    bgRadiusDp: Float,
    animIn: String,
    onTextColorChange: (String) -> Unit,
    onStrokeColorChange: (String) -> Unit,
    onStrokeWidthChange: (Float) -> Unit,
    onShadowToggle: (Boolean) -> Unit,
    onTextAlignChange: (String) -> Unit,
    onVerticalPositionChange: (String) -> Unit,
    onFontWeightChange: (Int) -> Unit,
    onBgToggle: (Boolean) -> Unit,
    onBgColorChange: (String) -> Unit,
    onBgAlphaChange: (Float) -> Unit,
    onBgRadiusChange: (Float) -> Unit,
    onAnimInChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Fill color
        SwatchRow("Fill", TEXT_SWATCHES, textColor, onTextColorChange)

        // Stroke color & width
        SwatchRow("Stroke", TEXT_SWATCHES, strokeColor, onStrokeColorChange)
        PrParamRow("Stroke W", "${strokeWidth.roundToInt()} px") {
            PrSlimSlider(strokeWidth, 0f..12f, onStrokeWidthChange)
        }

        // Shadow & Align
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            PrToggleChip("Shadow", shadowEnabled) { onShadowToggle(!shadowEnabled) }
            Spacer(Modifier.width(4.dp))
            ALIGN_OPTIONS.forEach { (value, lbl) ->
                PrToggleChip(lbl, textAlign.equals(value, ignoreCase = true)) {
                    onTextAlignChange(value)
                }
            }
            Spacer(Modifier.weight(1f))
            VPOS_OPTIONS.forEach { (value, lbl) ->
                PrToggleChip(lbl, verticalPosition.equals(value, ignoreCase = true)) {
                    onVerticalPositionChange(value)
                }
            }
        }

        // Font weight
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Weight", style = PrTheme.ControlLabel, modifier = Modifier.width(44.dp))
            WEIGHT_OPTIONS.forEach { (weight, lbl) ->
                PrToggleChip(lbl, fontWeight == weight) { onFontWeightChange(weight) }
            }
        }

        // Background pill controls
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            PrToggleChip("BG Pill", bgEnabled) { onBgToggle(!bgEnabled) }
            if (bgEnabled) {
                BG_SWATCHES.forEach { hex ->
                    ColorDot(hex, bgColor.equals(hex, ignoreCase = true)) { onBgColorChange(hex) }
                }
            }
        }
        if (bgEnabled) {
            PrParamRow("BG Alpha", "${(bgAlpha * 100f).roundToInt()}%") {
                PrSlimSlider(bgAlpha, 0f..1f, onBgAlphaChange)
            }
            PrParamRow("BG Radius", "${bgRadiusDp.roundToInt()} dp") {
                PrSlimSlider(bgRadiusDp, 0f..28f, onBgRadiusChange)
            }
        }

        // Animation In preset
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalWheelScroll(rememberScrollState())
        ) {
            Text("Anim In", style = PrTheme.ControlLabel, modifier = Modifier.width(44.dp))
            ANIM_OPTIONS.forEach { (id, lbl) ->
                PrToggleChip(lbl, animIn.equals(id, ignoreCase = true)) { onAnimInChange(id) }
            }
        }
    }
}

@Composable
private fun SwatchRow(
    label: String,
    swatches: List<String>,
    selectedHex: String,
    onPick: (String) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, style = PrTheme.ControlLabel, modifier = Modifier.width(44.dp))
        swatches.forEach { hex ->
            ColorDot(hex, selectedHex.equals(hex, ignoreCase = true)) { onPick(hex) }
        }
    }
}

@Composable
private fun ColorDot(hex: String, selected: Boolean, onClick: () -> Unit) {
    val swatch = parseHexColor(hex, Color.White)
    Box(
        modifier = Modifier
            .size(16.dp)
            .clip(CircleShape)
            .background(swatch)
            .border(
                width = if (selected) 2.dp else 0.75.dp,
                color = if (selected) PrTheme.BlueTimecode else PrTheme.BorderStrong,
                shape = CircleShape
            )
            .clickable(onClick = onClick)
    )
}

// ---------------------------------------------------------------------------
// 3. YouTube Chapters & SRT Sheet
// ---------------------------------------------------------------------------

@Composable
fun PrDocumentaryExportSheet(
    chaptersText: String,
    chapterWarnings: List<String>,
    chapterValid: Boolean,
    subtitleIssues: List<String>,
    onlyChapterMarkers: Boolean,
    srtShiftSec: Double,
    onCopyChapters: () -> Unit,
    onToggleOnlyChapters: () -> Unit,
    onImportSrt: () -> Unit,
    onExportSrt: () -> Unit,
    onShiftSrt: (Double) -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current

    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(PrTheme.RadiusMenu)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(PrTheme.BgMenuFrosted)
                .border(PrTheme.Hairline, PrTheme.MenuBorder, shape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                PrGlyph(PrIcon.CHAPTERS, tint = PrTheme.BlueTimecode, size = 14.dp)
                Spacer(Modifier.width(7.dp))
                Text(
                    "Chapters & SRT",
                    color = PrTheme.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (chapterValid) PrTheme.RenderGreen.copy(alpha = 0.2f) else PrTheme.AmberWarn.copy(alpha = 0.2f))
                        .border(
                            0.75.dp,
                            if (chapterValid) PrTheme.RenderGreen else PrTheme.AmberWarn,
                            RoundedCornerShape(4.dp)
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        if (chapterValid) "YT VALID" else "CHECK RULES",
                        color = if (chapterValid) PrTheme.RenderGreen else PrTheme.AmberWarn,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "Close",
                    color = PrTheme.BlueTimecode,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(PrTheme.RadiusControl))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }

            Box(Modifier.fillMaxWidth().height(PrTheme.Hairline).background(PrTheme.MenuBorder))

            // Chapters controls
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                PrToggleChip("CH Only", onlyChapterMarkers, activeColor = PrTheme.RenderGreen) {
                    onToggleOnlyChapters()
                }
                Spacer(Modifier.weight(1f))
                PrCompactButton("Copy Chapters", accent = true) {
                    clipboard.setText(AnnotatedString(chaptersText))
                    onCopyChapters()
                }
            }

            // Formatted chapters preview box
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 68.dp, max = 140.dp)
                    .clip(RoundedCornerShape(PrTheme.RadiusControl))
                    .background(PrTheme.BgPanelDeep)
                    .border(PrTheme.Hairline, PrTheme.Border, RoundedCornerShape(PrTheme.RadiusControl))
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp)
            ) {
                Text(
                    chaptersText.ifBlank { "00:00 Intro" },
                    color = PrTheme.TextPrimary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 14.sp
                )
            }

            if (chapterWarnings.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    chapterWarnings.forEach { warn ->
                        Text(
                            "! $warn",
                            color = PrTheme.AmberWarn,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Box(Modifier.fillMaxWidth().height(PrTheme.Hairline).background(PrTheme.BorderSubtle))

            // SRT actions + shift
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                PrGlyph(PrIcon.SUBTITLE, tint = PrTheme.TextSecondary, size = 13.dp)
                Text("SRT", color = PrTheme.TextPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                PrCompactButton("Import SRT") { onImportSrt() }
                PrCompactButton("Export SRT", accent = true) { onExportSrt() }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Shift", style = PrTheme.ControlLabel)
                Spacer(Modifier.width(4.dp))
                PrCompactButton("-2s") { onShiftSrt(-2.0) }
                PrCompactButton("-0.5s") { onShiftSrt(-0.5) }
                PrCompactButton("+0.5s") { onShiftSrt(0.5) }
                PrCompactButton("+2s") { onShiftSrt(2.0) }
                Spacer(Modifier.weight(1f))
                Text(
                    "%+.1fs".format(srtShiftSec),
                    color = PrTheme.BlueTimecode,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            if (subtitleIssues.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 76.dp)
                        .clip(RoundedCornerShape(PrTheme.RadiusControl))
                        .background(PrTheme.BgPanelDeep)
                        .verticalScroll(rememberScrollState())
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        "QC (${subtitleIssues.size})",
                        color = PrTheme.AmberWarn,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    subtitleIssues.forEach { issue ->
                        Text(
                            issue,
                            color = PrTheme.TextSecondary,
                            fontSize = 8.5.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 4. Audio Documentary Mix Controls
// ---------------------------------------------------------------------------

@Composable
fun PrDocAudioMixControls(
    duckingEnabled: Boolean,
    duckAmountDb: Float,
    duckFadeMs: Float,
    normalizeTargetLufs: Double,
    loudnessReadout: String,
    a1GainDb: Float,
    a1Pan: Float,
    a2GainDb: Float,
    a2Pan: Float,
    onDuckingToggle: (Boolean) -> Unit,
    onDuckAmountChange: (Float) -> Unit,
    onDuckFadeChange: (Float) -> Unit,
    onNormalizeTargetChange: (Double) -> Unit,
    onApplyNormalize: () -> Unit,
    onA1GainChange: (Float) -> Unit,
    onA1PanChange: (Float) -> Unit,
    onA2GainChange: (Float) -> Unit,
    onA2PanChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Auto-ducking header + toggle
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            PrGlyph(PrIcon.DUCKING, tint = if (duckingEnabled) PrTheme.BlueTimecode else PrTheme.TextMuted, size = 13.dp)
            PrToggleChip("Auto-Duck", duckingEnabled) { onDuckingToggle(!duckingEnabled) }
            Spacer(Modifier.weight(1f))
            Text(
                loudnessReadout.ifBlank { "-- LUFS" },
                color = PrTheme.BlueTimecode,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        if (duckingEnabled) {
            PrParamRow("Duck dB", "${duckAmountDb.roundToInt()} dB") {
                PrSlimSlider(duckAmountDb, -18f..-6f, onDuckAmountChange)
            }
            PrParamRow("Fade ms", "${duckFadeMs.roundToInt()} ms") {
                PrSlimSlider(duckFadeMs, 300f..1500f, onDuckFadeChange)
            }
        }

        // Loudness normalization target chips
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            PrGlyph(PrIcon.NORM, tint = PrTheme.TextSecondary, size = 12.dp)
            NORM_TARGETS.forEach { (lufs, label) ->
                PrToggleChip(label, kotlin.math.abs(normalizeTargetLufs - lufs) < 0.25) {
                    onNormalizeTargetChange(lufs)
                }
            }
            Spacer(Modifier.weight(1f))
            PrCompactButton("Apply Normalize", accent = true) { onApplyNormalize() }
        }

        Box(Modifier.fillMaxWidth().height(PrTheme.Hairline).background(PrTheme.BorderSubtle))

        // Per-track A1 / A2 slim gain & pan sliders
        TrackMixRow("A1", PrTheme.ClipAudio1Wave, a1GainDb, a1Pan, onA1GainChange, onA1PanChange)
        TrackMixRow("A2", PrTheme.ClipAudio2Wave, a2GainDb, a2Pan, onA2GainChange, onA2PanChange)
    }
}

@Composable
private fun TrackMixRow(
    label: String,
    accent: Color,
    gainDb: Float,
    pan: Float,
    onGainChange: (Float) -> Unit,
    onPanChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PrTheme.RadiusControl))
            .background(PrTheme.BgCard)
            .border(PrTheme.Hairline, PrTheme.BorderSubtle, RoundedCornerShape(PrTheme.RadiusControl))
            .padding(horizontal = 7.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
            Text(label, color = PrTheme.TextPrimary, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            Spacer(Modifier.weight(1f))
            Text(
                "%+.1f dB".format(gainDb),
                color = PrTheme.BlueTimecode,
                fontSize = 8.5.sp,
                fontFamily = FontFamily.Monospace
            )
            Spacer(Modifier.width(8.dp))
            Text(
                panLabel(pan),
                color = PrTheme.TextSecondary,
                fontSize = 8.5.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(Modifier.weight(1.3f)) { PrSlimSlider(gainDb, -24f..12f, onGainChange) }
            Box(Modifier.weight(1f)) { PrSlimSlider(pan, -1f..1f, onPanChange) }
        }
    }
}

private fun panLabel(pan: Float): String {
    val pct = (pan * 100f).roundToInt()
    return when {
        pct == 0 -> "C"
        pct < 0 -> "L${-pct}"
        else -> "R$pct"
    }
}
