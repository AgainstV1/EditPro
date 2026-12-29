package com.editpro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.editpro.model.TimelineClip
import com.editpro.viewmodel.PremiereEditOps
import com.editpro.viewmodel.PremiereEditOps.EasingPreset
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val GRAPH_Y_MIN = -0.68f
private const val GRAPH_Y_MAX = 1.68f
private const val GRAPH_Y_SPAN = GRAPH_Y_MAX - GRAPH_Y_MIN
private const val HANDLE_HIT_PX = 52f

private fun initialHandlesForClip(clip: TimelineClip): FloatArray = when {
    clip.bezier.size == 4 -> floatArrayOf(
        clip.bezier[0].toFloat().coerceIn(0f, 1f),
        clip.bezier[1].toFloat().coerceIn(-0.8f, 1.8f),
        clip.bezier[2].toFloat().coerceIn(0f, 1f),
        clip.bezier[3].toFloat().coerceIn(-0.8f, 1.8f)
    )
    clip.ease == "linear" -> floatArrayOf(0f, 0f, 1f, 1f)
    clip.ease == "in" -> floatArrayOf(0.42f, 0f, 1f, 1f)
    clip.ease == "out" -> floatArrayOf(0f, 0f, 0.58f, 1f)
    else -> floatArrayOf(0.42f, 0f, 0.58f, 1f)
}

@Composable
fun PrKeyframeCurveEditor(
    clip: TimelineClip,
    localTimeSec: Double,
    hasClipboard: Boolean,
    onApplyEasing: (EasingPreset) -> Unit,
    onUpdateBezier: (x1: Float, y1: Float, x2: Float, y2: Float) -> Unit,
    onCopyKeyframes: () -> Unit,
    onPasteKeyframes: () -> Unit,
    onClearKeyframes: () -> Unit,
    onApplyToTrack: () -> Unit,
    onStepPrev: () -> Unit,
    onStepNext: () -> Unit,
    onToggleAtPlayhead: () -> Unit,
    onDeleteAtIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var curveLock by remember { mutableStateOf(false) }
    var x1 by remember { mutableFloatStateOf(0.42f) }
    var y1 by remember { mutableFloatStateOf(0f) }
    var x2 by remember { mutableFloatStateOf(0.58f) }
    var y2 by remember { mutableFloatStateOf(1f) }
    var activeHandle by remember(clip.id) { mutableIntStateOf(-1) }

    LaunchedEffect(clip.id, clip.ease, clip.bezier) {
        if (activeHandle == -1) {
            val h = initialHandlesForClip(clip)
            x1 = h[0]
            y1 = h[1]
            x2 = h[2]
            y2 = h[3]
        }
    }

    val currentOnUpdateBezier by rememberUpdatedState(onUpdateBezier)
    val currentCurveLock by rememberUpdatedState(curveLock)
    val currentIsHold by rememberUpdatedState(clip.ease == "hold")

    val outPct = (x1 * 100f).roundToInt()
    val inPct = ((1f - x2) * 100f).roundToInt()
    val isAtKeyframe = remember(clip.keyframes, localTimeSec) {
        PremiereEditOps.nearestKeyframeIndex(clip.keyframes, localTimeSec) >= 0
    }
    val hasKeyframes = clip.keyframes.isNotEmpty()
    val activePresetId = remember(clip.ease, clip.bezier, clip.curveName) {
        PremiereEditOps.DOCUMENTARY_EASINGS.firstOrNull { preset ->
            when {
                preset.ease == "hold" && clip.ease == "hold" -> true
                preset.bezier != null && clip.bezier.size == 4 && preset.ease == clip.ease ->
                    abs(preset.bezier[0] - clip.bezier[0]) < 0.01 &&
                        abs(preset.bezier[1] - clip.bezier[1]) < 0.01 &&
                        abs(preset.bezier[2] - clip.bezier[2]) < 0.01 &&
                        abs(preset.bezier[3] - clip.bezier[3]) < 0.01
                else -> preset.label.equals(clip.curveName, ignoreCase = true) && preset.ease == clip.ease
            }
        }?.id
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PrTheme.RadiusPanel))
            .background(PrTheme.BgPanel)
            .border(PrTheme.Hairline, PrTheme.Border, RoundedCornerShape(PrTheme.RadiusPanel))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Header: Curve label + Velocity readouts + Curve Lock
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = clip.curveName.ifBlank { clip.ease.uppercase() },
                    style = PrTheme.SectionTitle,
                    maxLines = 1
                )
                Text(
                    text = "Out ${outPct}%",
                    style = PrTheme.ValueReadout
                )
                Text(
                    text = "In ${inPct}%",
                    style = PrTheme.ValueReadout.copy(color = PrTheme.FxBadgeActive)
                )
            }
            CurveChip(
                label = if (curveLock) "Locked" else "Lock Y",
                active = curveLock,
                accentColor = PrTheme.Blue,
                onClick = {
                    val next = !curveLock
                    curveLock = next
                    if (next && clip.ease != "hold") {
                        y1 = 0f
                        y2 = 1f
                        currentOnUpdateBezier(x1, 0f, x2, 1f)
                    }
                }
            )
        }

        // Interactive Cubic-Bezier Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .clip(RoundedCornerShape(PrTheme.RadiusControl))
                .background(PrTheme.BgPanelDeep)
                .border(PrTheme.Hairline, PrTheme.BorderSubtle, RoundedCornerShape(PrTheme.RadiusControl))
        ) {
            Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(clip.id) {
                        detectDragGestures(
                            onDragStart = { startOffset ->
                                if (currentIsHold) return@detectDragGestures
                                val padX = 18.dp.toPx()
                                val padY = 8.dp.toPx()
                                val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                                val plotH = (size.height - padY * 2f).coerceAtLeast(1f)
                                val p1 = Offset(
                                    x = padX + x1 * plotW,
                                    y = padY + (1f - (y1 - GRAPH_Y_MIN) / GRAPH_Y_SPAN) * plotH
                                )
                                val p2 = Offset(
                                    x = padX + x2 * plotW,
                                    y = padY + (1f - (y2 - GRAPH_Y_MIN) / GRAPH_Y_SPAN) * plotH
                                )
                                val d1 = hypot(startOffset.x - p1.x, startOffset.y - p1.y)
                                val d2 = hypot(startOffset.x - p2.x, startOffset.y - p2.y)
                                activeHandle = when {
                                    d1 <= d2 && d1 <= HANDLE_HIT_PX -> 1
                                    d2 < d1 && d2 <= HANDLE_HIT_PX -> 2
                                    d1 <= d2 -> 1
                                    else -> 2
                                }
                            },
                            onDragEnd = { activeHandle = -1 },
                            onDragCancel = { activeHandle = -1 },
                            onDrag = { change, _ ->
                                if (currentIsHold || activeHandle == -1) return@detectDragGestures
                                change.consume()
                                val padX = 18.dp.toPx()
                                val padY = 8.dp.toPx()
                                val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                                val plotH = (size.height - padY * 2f).coerceAtLeast(1f)
                                val nx = ((change.position.x - padX) / plotW).coerceIn(0f, 1f)
                                val rawY = GRAPH_Y_MIN + (1f - (change.position.y - padY) / plotH) * GRAPH_Y_SPAN
                                val ny = rawY.coerceIn(-0.8f, 1.8f)
                                if (activeHandle == 1) {
                                    x1 = nx
                                    y1 = if (currentCurveLock) 0f else ny
                                } else {
                                    x2 = nx
                                    y2 = if (currentCurveLock) 1f else ny
                                }
                                currentOnUpdateBezier(x1, y1, x2, y2)
                            }
                        )
                    }
            ) {
                val padX = 18.dp.toPx()
                val padY = 8.dp.toPx()
                val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                val plotH = (size.height - padY * 2f).coerceAtLeast(1f)

                fun toPx(bx: Float, by: Float): Offset = Offset(
                    x = padX + bx * plotW,
                    y = padY + (1f - (by - GRAPH_Y_MIN) / GRAPH_Y_SPAN) * plotH
                )

                val unitTL = toPx(0f, 1f)
                val unitBR = toPx(1f, 0f)
                val unitSize = Size(unitBR.x - unitTL.x, unitBR.y - unitTL.y)

                // Unit [0..1] x [0..1] core box (overshoot/anticipation headroom sits above/below)
                drawRect(
                    color = PrTheme.BgInput,
                    topLeft = unitTL,
                    size = unitSize
                )

                // Gridlines
                for (i in 1..3) {
                    val f = i / 4f
                    val gx = unitTL.x + f * unitSize.width
                    val gy = unitTL.y + f * unitSize.height
                    drawLine(
                        color = PrTheme.BorderSubtle,
                        start = Offset(gx, unitTL.y),
                        end = Offset(gx, unitBR.y),
                        strokeWidth = 1f
                    )
                    drawLine(
                        color = PrTheme.BorderSubtle,
                        start = Offset(unitTL.x, gy),
                        end = Offset(unitBR.x, gy),
                        strokeWidth = 1f
                    )
                }

                // Unit box border
                drawRect(
                    color = PrTheme.Border,
                    topLeft = unitTL,
                    size = unitSize,
                    style = Stroke(width = 1f)
                )

                // Linear reference diagonal
                val startPt = toPx(0f, 0f)
                val endPt = toPx(1f, 1f)
                drawLine(
                    color = PrTheme.TextDim,
                    start = startPt,
                    end = endPt,
                    strokeWidth = 1.25f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))
                )

                if (clip.ease == "hold") {
                    val stepCorner = toPx(1f, 0f)
                    val fillPath = Path().apply {
                        moveTo(startPt.x, startPt.y)
                        lineTo(stepCorner.x, stepCorner.y)
                        lineTo(endPt.x, endPt.y)
                        lineTo(endPt.x, startPt.y)
                        close()
                    }
                    drawPath(fillPath, color = PrTheme.BlueSoft.copy(alpha = 0.35f))
                    val strokePath = Path().apply {
                        moveTo(startPt.x, startPt.y)
                        lineTo(stepCorner.x, stepCorner.y)
                        lineTo(endPt.x, endPt.y)
                    }
                    drawPath(strokePath, color = PrTheme.Warning, style = Stroke(width = 2.4.dp.toPx()))
                    drawCircle(color = PrTheme.Warning, radius = 4.dp.toPx(), center = startPt)
                    drawCircle(color = PrTheme.BgPanelDeep, radius = 4.dp.toPx(), center = stepCorner)
                    drawCircle(color = PrTheme.Warning, radius = 4.dp.toPx(), center = stepCorner, style = Stroke(width = 1.6.dp.toPx()))
                    drawCircle(color = PrTheme.Warning, radius = 4.dp.toPx(), center = endPt)
                } else {
                    val p1 = toPx(x1, y1)
                    val p2 = toPx(x2, y2)

                    val curvePath = Path().apply {
                        moveTo(startPt.x, startPt.y)
                        cubicTo(p1.x, p1.y, p2.x, p2.y, endPt.x, endPt.y)
                    }
                    val fillPath = Path().apply {
                        moveTo(startPt.x, startPt.y)
                        cubicTo(p1.x, p1.y, p2.x, p2.y, endPt.x, endPt.y)
                        lineTo(endPt.x, startPt.y)
                        close()
                    }

                    drawPath(fillPath, color = PrTheme.BlueSoft)
                    drawPath(
                        path = curvePath,
                        color = PrTheme.BlueBright,
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    )

                    // Tangent arms
                    drawLine(PrTheme.TextMuted, startPt, p1, strokeWidth = 1.4.dp.toPx())
                    drawLine(PrTheme.TextMuted, endPt, p2, strokeWidth = 1.4.dp.toPx())

                    // Anchor endpoints
                    drawCircle(PrTheme.TextPrimary, radius = 3.2.dp.toPx(), center = startPt)
                    drawCircle(PrTheme.TextPrimary, radius = 3.2.dp.toPx(), center = endPt)

                    // Handle P1 (Out)
                    val r1 = if (activeHandle == 1) 7.5.dp.toPx() else 6.dp.toPx()
                    drawCircle(PrTheme.Blue.copy(alpha = if (activeHandle == 1) 0.4f else 0.2f), radius = r1 + 4.dp.toPx(), center = p1)
                    drawCircle(PrTheme.Blue, radius = r1, center = p1)
                    drawCircle(PrTheme.TextPrimary, radius = 2.2.dp.toPx(), center = p1)

                    // Handle P2 (In)
                    val r2 = if (activeHandle == 2) 7.5.dp.toPx() else 6.dp.toPx()
                    drawCircle(PrTheme.FxBadgeActive.copy(alpha = if (activeHandle == 2) 0.4f else 0.2f), radius = r2 + 4.dp.toPx(), center = p2)
                    drawCircle(PrTheme.FxBadgeActive, radius = r2, center = p2)
                    drawCircle(PrTheme.TextPrimary, radius = 2.2.dp.toPx(), center = p2)
                }
            }

            // Corner coordinate readout
            Text(
                text = if (clip.ease == "hold") {
                    "HOLD STEP"
                } else {
                    "%.2f, %.2f, %.2f, %.2f".format(x1, y1, x2, y2)
                },
                color = PrTheme.TextMuted,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }

        // Documentary easing presets strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalWheelScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PremiereEditOps.DOCUMENTARY_EASINGS.forEach { preset ->
                val isActive = preset.id == activePresetId
                EasingPresetChip(
                    preset = preset,
                    active = isActive,
                    onClick = {
                        activeHandle = -1
                        if (preset.bezier != null && preset.bezier.size == 4) {
                            x1 = preset.bezier[0].toFloat()
                            y1 = preset.bezier[1].toFloat()
                            x2 = preset.bezier[2].toFloat()
                            y2 = preset.bezier[3].toFloat()
                        }
                        onApplyEasing(preset)
                    }
                )
            }
        }

        // Compact keyframe toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalWheelScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CurveChip(label = "◀", active = false, enabled = hasKeyframes, onClick = onStepPrev)
            CurveChip(
                label = "◆",
                active = isAtKeyframe,
                accentColor = PrTheme.Blue,
                onClick = onToggleAtPlayhead
            )
            CurveChip(label = "▶", active = false, enabled = hasKeyframes, onClick = onStepNext)
            Spacer(modifier = Modifier.width(2.dp))
            CurveChip(label = "Copy KF", active = false, enabled = hasKeyframes, onClick = onCopyKeyframes)
            CurveChip(label = "Paste KF", active = hasClipboard, enabled = hasClipboard, onClick = onPasteKeyframes)
            CurveChip(label = "Track Batch", active = false, enabled = hasKeyframes, onClick = onApplyToTrack)
            CurveChip(
                label = "Clear",
                active = false,
                enabled = hasKeyframes,
                textColorOverride = if (hasKeyframes) PrTheme.Danger else PrTheme.TextDim,
                onClick = onClearKeyframes
            )
        }

        // Compact keyframe list chips with timestamp + tap-to-delete
        if (hasKeyframes) {
            val indexedSorted = remember(clip.keyframes) {
                clip.keyframes.mapIndexed { idx, kf -> idx to kf }.sortedBy { it.second.time }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalWheelScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                indexedSorted.forEach { (origIdx, kf) ->
                    val isNear = abs(kf.time - localTimeSec) <= PremiereEditOps.KEYFRAME_SNAP_TOLERANCE_SEC + 1e-6
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(PrTheme.RadiusControl))
                            .background(if (isNear) PrTheme.BlueSoft else PrTheme.BgControl)
                            .border(
                                width = PrTheme.Hairline,
                                color = if (isNear) PrTheme.Blue else PrTheme.Border,
                                shape = RoundedCornerShape(PrTheme.RadiusControl)
                            )
                            .padding(start = 6.dp, end = 4.dp, top = 3.dp, bottom = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = "◆ %.2fs".format(kf.time),
                            color = if (isNear) PrTheme.BlueTimecode else PrTheme.TextSecondary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "×",
                            color = PrTheme.TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .clickable { onDeleteAtIndex(origIdx) }
                                .padding(horizontal = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EasingPresetChip(
    preset: EasingPreset,
    active: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(PrTheme.RadiusControl))
            .background(if (active) PrTheme.BlueSoft else PrTheme.BgControl)
            .border(
                width = PrTheme.Hairline,
                color = if (active) PrTheme.Blue else PrTheme.Border,
                shape = RoundedCornerShape(PrTheme.RadiusControl)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Canvas(modifier = Modifier.size(width = 14.dp, height = 10.dp)) {
            val w = size.width
            val h = size.height
            val padY = 1.5f
            val innerH = (h - padY * 2f).coerceAtLeast(1f)
            val tint = if (active) PrTheme.BlueBright else PrTheme.TextSecondary
            if (preset.ease == "hold") {
                val p = Path().apply {
                    moveTo(0f, h - padY)
                    lineTo(w, h - padY)
                    lineTo(w, padY)
                }
                drawPath(p, tint, style = Stroke(width = 1.3.dp.toPx()))
            } else {
                val b = preset.bezier ?: listOf(0.0, 0.0, 1.0, 1.0)
                val p = Path().apply {
                    moveTo(0f, h - padY)
                    cubicTo(
                        (b[0].toFloat()).coerceIn(0f, 1f) * w,
                        h - padY - (b[1].toFloat().coerceIn(-0.4f, 1.4f)) * innerH,
                        (b[2].toFloat()).coerceIn(0f, 1f) * w,
                        h - padY - (b[3].toFloat().coerceIn(-0.4f, 1.4f)) * innerH,
                        w,
                        padY
                    )
                }
                drawPath(p, tint, style = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        Text(
            text = preset.label,
            color = if (active) PrTheme.TextPrimary else PrTheme.TextSecondary,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun CurveChip(
    label: String,
    active: Boolean,
    enabled: Boolean = true,
    accentColor: Color = PrTheme.Blue,
    textColorOverride: Color? = null,
    onClick: () -> Unit
) {
    val bg = when {
        active -> accentColor.copy(alpha = 0.22f)
        else -> PrTheme.BgControl
    }
    val borderColor = when {
        active -> accentColor
        else -> PrTheme.Border
    }
    val fg = textColorOverride ?: when {
        !enabled -> PrTheme.TextDim
        active -> PrTheme.TextPrimary
        else -> PrTheme.TextSecondary
    }
    Box(
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(PrTheme.RadiusControl))
            .background(bg)
            .border(PrTheme.Hairline, borderColor, RoundedCornerShape(PrTheme.RadiusControl))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
