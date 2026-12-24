package com.editpro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min

/** Aspect-ratio crop guide overlays fitted inside the Program Monitor canvas. */
enum class CropGuideMode(val label: String, val aspectRatio: Float) {
    OFF("Off", 0f),
    SCOPE_239("2.39:1", 2.39f),
    FLAT_185("1.85:1", 1.85f),
    CLASSIC_43("4:3", 4f / 3f),
    SQUARE_11("1:1", 1f),
    VERTICAL_45("4:5", 4f / 5f),
    SHORTS_916("9:16", 9f / 16f)
}

/** Broadcast / mobile / YouTube Shorts safe-area overlay presets. */
enum class SafeMarginMode(val label: String) {
    OFF("Off"),
    EBU_93_90("HD 93/90"),
    MOBILE_90_80("Mobile 90/80"),
    SHORTS_UI("Shorts UI")
}

/** Toggleable Program Monitor guide configuration. */
data class MonitorGuideConfig(
    val safeMargins: SafeMarginMode = SafeMarginMode.OFF,
    val ruleOfThirds: Boolean = false,
    val centerCross: Boolean = false,
    val cropGuide: CropGuideMode = CropGuideMode.OFF
) {
    val hasAnyActive: Boolean
        get() = safeMargins != SafeMarginMode.OFF ||
            ruleOfThirds ||
            centerCross ||
            cropGuide != CropGuideMode.OFF
}

private const val SHORTS_TOP_RATIO = 288f / 1920f
private const val SHORTS_BOTTOM_RATIO = 672f / 1920f
private const val SHORTS_LEFT_RATIO = 48f / 1080f
private const val SHORTS_RIGHT_RATIO = 192f / 1080f

/**
 * Pure non-interactive Canvas overlay rendering safe margins, rule-of-thirds grid,
 * center crosshair, and aspect-ratio crop masks directly over the Program Monitor.
 * Never consumes pointer input.
 */
@Composable
fun PrMonitorGuidesOverlay(
    config: MonitorGuideConfig,
    modifier: Modifier = Modifier
) {
    if (!config.hasAnyActive) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@Canvas

        // 1. Aspect-ratio crop guide (letterbox / pillarbox matte)
        if (config.cropGuide != CropGuideMode.OFF) {
            drawCropGuide(w, h, config.cropGuide.aspectRatio)
        }

        // 2. Safe margins
        when (config.safeMargins) {
            SafeMarginMode.OFF -> Unit
            SafeMarginMode.EBU_93_90 -> {
                // EBU R 95 / SMPTE ST 2046-1: 93% action (3.5% inset), 90% title (5% inset)
                drawSafeRect(w, h, insetX = 0.035f, insetY = 0.035f, color = Color(0xBBFFFFFF), dashed = false)
                drawSafeRect(w, h, insetX = 0.050f, insetY = 0.050f, color = Color(0xBB4DA6FF), dashed = true)
            }
            SafeMarginMode.MOBILE_90_80 -> {
                // Legacy SD / Mobile-crop-safe: 90% action (5% inset), 80% title (10% inset)
                drawSafeRect(w, h, insetX = 0.050f, insetY = 0.050f, color = Color(0xBBFFFFFF), dashed = false)
                drawSafeRect(w, h, insetX = 0.100f, insetY = 0.100f, color = Color(0xBBF0AD38), dashed = true)
            }
            SafeMarginMode.SHORTS_UI -> {
                // YouTube Shorts 1080x1920 UI dead zones
                val topH = h * SHORTS_TOP_RATIO
                val botH = h * SHORTS_BOTTOM_RATIO
                val leftW = w * SHORTS_LEFT_RATIO
                val rightW = w * SHORTS_RIGHT_RATIO
                val scrim = Color(0x55E04843)
                val safeW = (w - leftW - rightW).coerceAtLeast(0f)
                val safeH = (h - topH - botH).coerceAtLeast(0f)

                drawRect(scrim, Offset(0f, 0f), Size(w, topH))
                drawRect(scrim, Offset(0f, h - botH), Size(w, botH))
                drawRect(scrim, Offset(0f, topH), Size(leftW, safeH))
                drawRect(scrim, Offset(w - rightW, topH), Size(rightW, safeH))
                drawRect(
                    color = Color(0xCCF0AD38),
                    topLeft = Offset(leftW, topH),
                    size = Size(safeW, safeH),
                    style = Stroke(width = 1.4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f))
                )
            }
        }

        // 3. Rule-of-thirds grid
        if (config.ruleOfThirds) {
            val lineColor = Color(0x88FFFFFF)
            val dotColor = Color(0xCCFFFFFF)
            val x1 = w / 3f
            val x2 = w * 2f / 3f
            val y1 = h / 3f
            val y2 = h * 2f / 3f
            drawLine(lineColor, Offset(x1, 0f), Offset(x1, h), strokeWidth = 1f)
            drawLine(lineColor, Offset(x2, 0f), Offset(x2, h), strokeWidth = 1f)
            drawLine(lineColor, Offset(0f, y1), Offset(w, y1), strokeWidth = 1f)
            drawLine(lineColor, Offset(0f, y2), Offset(w, y2), strokeWidth = 1f)
            val r = min(w, h) * 0.008f
            drawCircle(dotColor, radius = r.coerceIn(2f, 4f), center = Offset(x1, y1))
            drawCircle(dotColor, radius = r.coerceIn(2f, 4f), center = Offset(x2, y1))
            drawCircle(dotColor, radius = r.coerceIn(2f, 4f), center = Offset(x1, y2))
            drawCircle(dotColor, radius = r.coerceIn(2f, 4f), center = Offset(x2, y2))
        }

        // 4. Center crosshair
        if (config.centerCross) {
            val cx = w * 0.5f
            val cy = h * 0.5f
            val arm = min(w, h) * 0.045f
            val gap = min(w, h) * 0.010f
            val tint = Color(0xD93994F5)
            drawLine(tint, Offset(cx - arm, cy), Offset(cx - gap, cy), strokeWidth = 1.4f)
            drawLine(tint, Offset(cx + gap, cy), Offset(cx + arm, cy), strokeWidth = 1.4f)
            drawLine(tint, Offset(cx, cy - arm), Offset(cx, cy - gap), strokeWidth = 1.4f)
            drawLine(tint, Offset(cx, cy + gap), Offset(cx, cy + arm), strokeWidth = 1.4f)
            drawCircle(tint, radius = 1.8f, center = Offset(cx, cy))
        }
    }
}

private fun DrawScope.drawSafeRect(
    w: Float,
    h: Float,
    insetX: Float,
    insetY: Float,
    color: Color,
    dashed: Boolean
) {
    val left = w * insetX
    val top = h * insetY
    val rectW = (w - left * 2f).coerceAtLeast(0f)
    val rectH = (h - top * 2f).coerceAtLeast(0f)
    drawRect(
        color = color,
        topLeft = Offset(left, top),
        size = Size(rectW, rectH),
        style = Stroke(
            width = 1.2f,
            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(7f, 5f), 0f) else null
        )
    )
}

private fun DrawScope.drawCropGuide(w: Float, h: Float, targetAspect: Float) {
    if (targetAspect <= 0f) return
    val frameAspect = w / h
    val maskColor = Color(0x99000000)
    val borderColor = Color(0xCCF0AD38)

    if (targetAspect > frameAspect) {
        // Letterbox (top/bottom bars)
        val guideH = (w / targetAspect).coerceAtMost(h)
        val barH = (h - guideH) * 0.5f
        drawRect(maskColor, Offset(0f, 0f), Size(w, barH))
        drawRect(maskColor, Offset(0f, h - barH), Size(w, barH))
        drawRect(borderColor, Offset(0f, barH), Size(w, guideH), style = Stroke(width = 1.3f))
    } else {
        // Pillarbox (left/right bars)
        val guideW = (h * targetAspect).coerceAtMost(w)
        val barW = (w - guideW) * 0.5f
        drawRect(maskColor, Offset(0f, 0f), Size(barW, h))
        drawRect(maskColor, Offset(w - barW, 0f), Size(barW, h))
        drawRect(borderColor, Offset(barW, 0f), Size(guideW, h), style = Stroke(width = 1.3f))
    }
}

/**
 * Compact Program Monitor Guides button + [PrSquircleMenu] popover.
 */
@Composable
fun PrMonitorGuidesMenu(
    config: MonitorGuideConfig,
    onChange: (MonitorGuideConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .height(22.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (config.hasAnyActive) PrTheme.BlueSoft else Color.Transparent)
                .border(
                    0.75.dp,
                    if (config.hasAnyActive) PrTheme.BlueBright.copy(alpha = 0.65f) else Color.Transparent,
                    RoundedCornerShape(4.dp)
                )
                .clickable { expanded = true }
                .padding(horizontal = 5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                PrGlyph(
                    PrIcon.GRID,
                    tint = if (config.hasAnyActive) PrTheme.BlueTimecode else PrTheme.TextSecondary,
                    size = 12.dp
                )
                PrGlyph(PrIcon.CHEVRON_DOWN, tint = PrTheme.TextMuted, size = 7.dp)
            }
        }

        PrSquircleMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            width = 218.dp,
            maxHeight = 460.dp
        ) {
            MenuSectionHeader("Composition")
            PrSquircleMenuItem(
                label = "Rule of Thirds",
                hint = if (config.ruleOfThirds) "ON" else "",
                tint = if (config.ruleOfThirds) PrTheme.BlueTimecode else PrTheme.TextPrimary
            ) {
                onChange(config.copy(ruleOfThirds = !config.ruleOfThirds))
            }
            PrSquircleMenuItem(
                label = "Center Cross",
                hint = if (config.centerCross) "ON" else "",
                tint = if (config.centerCross) PrTheme.BlueTimecode else PrTheme.TextPrimary
            ) {
                onChange(config.copy(centerCross = !config.centerCross))
            }

            PrSquircleMenuDivider()
            MenuSectionHeader("Safe Margins")
            SafeMarginMode.entries.forEach { mode ->
                val active = config.safeMargins == mode
                PrSquircleMenuItem(
                    label = mode.label,
                    hint = if (active) "●" else "",
                    tint = if (active) PrTheme.BlueTimecode else PrTheme.TextPrimary
                ) {
                    onChange(config.copy(safeMargins = mode))
                }
            }

            PrSquircleMenuDivider()
            MenuSectionHeader("Crop Guides")
            CropGuideMode.entries.forEach { mode ->
                val active = config.cropGuide == mode
                PrSquircleMenuItem(
                    label = mode.label,
                    hint = if (active) "●" else "",
                    tint = if (active) PrTheme.AmberWarn else PrTheme.TextPrimary
                ) {
                    onChange(config.copy(cropGuide = mode))
                }
            }

            if (config.hasAnyActive) {
                PrSquircleMenuDivider()
                PrSquircleMenuItem(
                    label = "Clear Guides",
                    hint = "G",
                    tint = PrTheme.Danger
                ) {
                    onChange(MonitorGuideConfig())
                    expanded = false
                }
            }
        }
    }
}

@Composable
private fun MenuSectionHeader(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text.uppercase(),
            color = PrTheme.TextMuted,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 0.6.sp
        )
        Spacer(Modifier.width(4.dp))
    }
}
