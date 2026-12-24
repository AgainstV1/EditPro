package com.editpro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Crisp Adobe-style midnight navy + periwinkle geometric "Ed" logo badge,
 * matching `res/drawable/ic_launcher_background.xml` and `ic_launcher_foreground.xml`.
 */
@Composable
fun EdLogoBadge(
    size: Dp = 24.dp,
    modifier: Modifier = Modifier
) {
    val sheenPath = remember {
        PathParser().parsePathString("M0,0h108v54c-28,16 -80,16 -108,0z").toPath()
    }
    val ePath = remember {
        PathParser().parsePathString("M31,34h21v6.8h-13.2v9.2h11.6v6.6h-11.6v10.6h13.6v6.8h-21.4z").toPath()
    }
    val dPath = remember {
        PathParser().parsePathString(
            "M71.5,33.5h7.6v40.5h-6.8l-0.4,-3.8c-1.8,2.9 -4.8,4.6 -8.7,4.6" +
                "c-6.8,0 -11.7,-5.4 -11.7,-14.3c0,-9.1 5,-14.7 12.1,-14.7" +
                "c3.6,0 6.2,1.3 7.9,3.7z" +
                "M65.4,52.1c-3.8,0 -6.3,3.2 -6.3,8.3c0,5.2 2.4,8.2 6.2,8.2" +
                "c3.5,0 6.2,-2.6 6.2,-7.3v-2.1c0,-4.4 -2.5,-7.1 -6.1,-7.1z"
        ).toPath()
    }
    Canvas(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.22f))
    ) {
        val w = this.size.width
        val h = this.size.height
        // Frame occupies [18..90] in the 108x108 adaptive-icon viewport; map [10..98] -> [0..size]
        // so the rounded border and "Ed" stay bold and legible even at 18–22dp.
        val inset = 10f
        val span = 108f - inset * 2f
        val sx = w / span
        val sy = h / span

        drawRect(color = PrTheme.BadgeBg)
        withTransform({
            scale(scaleX = sx, scaleY = sy, pivot = Offset.Zero)
            translate(left = -inset, top = -inset)
        }) {
            drawPath(path = sheenPath, color = PrTheme.BadgeSheen)
            drawRoundRect(
                color = PrTheme.BadgeFrame,
                topLeft = Offset(18f, 18f),
                size = Size(72f, 72f),
                cornerRadius = CornerRadius(6f, 6f),
                style = Stroke(width = 3.5f)
            )
            drawPath(path = ePath, color = PrTheme.BadgeFg)
            drawPath(path = dPath, color = PrTheme.BadgeFg)
        }
    }
}

/**
 * Crisp Adobe Spectrum-inspired flat vector icons drawn via Compose Canvas.
 * Zero extra icon dependency; razor sharp at every foldable/tablet density.
 */
@Composable
fun ToolIcon(
    tool: PremiereTool,
    tint: Color,
    size: Dp = 15.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val s = Stroke(width = w * 0.105f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (tool) {
            PremiereTool.SELECTION -> {
                val p = Path().apply {
                    moveTo(w * 0.28f, h * 0.12f)
                    lineTo(w * 0.28f, h * 0.84f)
                    lineTo(w * 0.46f, h * 0.67f)
                    lineTo(w * 0.62f, h * 0.90f)
                    lineTo(w * 0.72f, h * 0.84f)
                    lineTo(w * 0.56f, h * 0.62f)
                    lineTo(w * 0.80f, h * 0.60f)
                    close()
                }
                drawPath(p, tint)
            }
            PremiereTool.TRACK_SELECT -> {
                drawLine(tint, Offset(w * 0.12f, h * 0.20f), Offset(w * 0.12f, h * 0.80f), strokeWidth = w * 0.1f, cap = StrokeCap.Round)
                drawTriangleRight(tint, w * 0.24f, h * 0.28f, w * 0.28f, h * 0.44f)
                drawTriangleRight(tint, w * 0.58f, h * 0.28f, w * 0.28f, h * 0.44f)
            }
            PremiereTool.RIPPLE -> {
                // Vertical edit bar with rightward bracket arrow
                drawLine(tint, Offset(w * 0.50f, h * 0.15f), Offset(w * 0.50f, h * 0.85f), strokeWidth = w * 0.11f)
                drawLine(tint, Offset(w * 0.16f, h * 0.50f), Offset(w * 0.42f, h * 0.50f), strokeWidth = w * 0.10f)
                drawLine(tint, Offset(w * 0.27f, h * 0.34f), Offset(w * 0.14f, h * 0.50f), strokeWidth = w * 0.09f)
                drawLine(tint, Offset(w * 0.27f, h * 0.66f), Offset(w * 0.14f, h * 0.50f), strokeWidth = w * 0.09f)
                drawLine(tint, Offset(w * 0.58f, h * 0.50f), Offset(w * 0.84f, h * 0.50f), strokeWidth = w * 0.10f)
                drawLine(tint, Offset(w * 0.72f, h * 0.34f), Offset(w * 0.86f, h * 0.50f), strokeWidth = w * 0.09f)
                drawLine(tint, Offset(w * 0.72f, h * 0.66f), Offset(w * 0.86f, h * 0.50f), strokeWidth = w * 0.09f)
            }
            PremiereTool.ROLLING -> {
                drawLine(tint, Offset(w * 0.44f, h * 0.16f), Offset(w * 0.44f, h * 0.84f), strokeWidth = w * 0.09f)
                drawLine(tint, Offset(w * 0.56f, h * 0.16f), Offset(w * 0.56f, h * 0.84f), strokeWidth = w * 0.09f)
                drawLine(tint, Offset(w * 0.12f, h * 0.50f), Offset(w * 0.36f, h * 0.50f), strokeWidth = w * 0.09f)
                drawLine(tint, Offset(w * 0.64f, h * 0.50f), Offset(w * 0.88f, h * 0.50f), strokeWidth = w * 0.09f)
                drawLine(tint, Offset(w * 0.23f, h * 0.36f), Offset(w * 0.11f, h * 0.50f), strokeWidth = w * 0.08f)
                drawLine(tint, Offset(w * 0.23f, h * 0.64f), Offset(w * 0.11f, h * 0.50f), strokeWidth = w * 0.08f)
                drawLine(tint, Offset(w * 0.77f, h * 0.36f), Offset(w * 0.89f, h * 0.50f), strokeWidth = w * 0.08f)
                drawLine(tint, Offset(w * 0.77f, h * 0.64f), Offset(w * 0.89f, h * 0.50f), strokeWidth = w * 0.08f)
            }
            PremiereTool.RATE_STRETCH -> {
                drawLine(tint, Offset(w * 0.14f, h * 0.22f), Offset(w * 0.14f, h * 0.78f), strokeWidth = w * 0.10f)
                drawLine(tint, Offset(w * 0.86f, h * 0.22f), Offset(w * 0.86f, h * 0.78f), strokeWidth = w * 0.10f)
                drawLine(tint, Offset(w * 0.28f, h * 0.50f), Offset(w * 0.72f, h * 0.50f), strokeWidth = w * 0.09f)
                drawLine(tint, Offset(w * 0.39f, h * 0.36f), Offset(w * 0.25f, h * 0.50f), strokeWidth = w * 0.08f)
                drawLine(tint, Offset(w * 0.39f, h * 0.64f), Offset(w * 0.25f, h * 0.50f), strokeWidth = w * 0.08f)
                drawLine(tint, Offset(w * 0.61f, h * 0.36f), Offset(w * 0.75f, h * 0.50f), strokeWidth = w * 0.08f)
                drawLine(tint, Offset(w * 0.61f, h * 0.64f), Offset(w * 0.75f, h * 0.50f), strokeWidth = w * 0.08f)
            }
            PremiereTool.RAZOR -> {
                // Angled classic Premiere razor blade
                val p = Path().apply {
                    moveTo(w * 0.36f, h * 0.14f)
                    lineTo(w * 0.84f, h * 0.62f)
                    lineTo(w * 0.62f, h * 0.84f)
                    lineTo(w * 0.14f, h * 0.36f)
                    close()
                }
                drawPath(p, tint, style = s)
                drawLine(tint, Offset(w * 0.40f, h * 0.40f), Offset(w * 0.60f, h * 0.60f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
            }
            PremiereTool.SLIP -> {
                drawLine(tint, Offset(w * 0.30f, h * 0.18f), Offset(w * 0.30f, h * 0.82f), strokeWidth = w * 0.09f)
                drawLine(tint, Offset(w * 0.70f, h * 0.18f), Offset(w * 0.70f, h * 0.82f), strokeWidth = w * 0.09f)
                drawLine(tint, Offset(w * 0.10f, h * 0.50f), Offset(w * 0.24f, h * 0.50f), strokeWidth = w * 0.09f)
                drawLine(tint, Offset(w * 0.76f, h * 0.50f), Offset(w * 0.90f, h * 0.50f), strokeWidth = w * 0.09f)
                drawLine(tint, Offset(w * 0.38f, h * 0.50f), Offset(w * 0.62f, h * 0.50f), strokeWidth = w * 0.09f)
            }
            PremiereTool.SLIDE -> {
                drawRect(tint, topLeft = Offset(w * 0.28f, h * 0.24f), size = Size(w * 0.44f, h * 0.52f), style = s)
                drawLine(tint, Offset(w * 0.10f, h * 0.50f), Offset(w * 0.24f, h * 0.50f), strokeWidth = w * 0.09f)
                drawLine(tint, Offset(w * 0.76f, h * 0.50f), Offset(w * 0.90f, h * 0.50f), strokeWidth = w * 0.09f)
            }
            PremiereTool.PEN -> {
                val p = Path().apply {
                    moveTo(w * 0.50f, h * 0.12f)
                    lineTo(w * 0.76f, h * 0.54f)
                    lineTo(w * 0.64f, h * 0.86f)
                    lineTo(w * 0.36f, h * 0.86f)
                    lineTo(w * 0.24f, h * 0.54f)
                    close()
                }
                drawPath(p, tint, style = s)
                drawLine(tint, Offset(w * 0.50f, h * 0.12f), Offset(w * 0.50f, h * 0.52f), strokeWidth = w * 0.08f)
                drawCircle(tint, radius = w * 0.07f, center = Offset(w * 0.50f, h * 0.56f))
            }
            PremiereTool.HAND -> {
                // Simple crisp palm silhouette
                drawLine(tint, Offset(w * 0.34f, h * 0.52f), Offset(w * 0.34f, h * 0.22f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.48f, h * 0.50f), Offset(w * 0.48f, h * 0.14f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.62f, h * 0.50f), Offset(w * 0.62f, h * 0.20f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.75f, h * 0.56f), Offset(w * 0.75f, h * 0.32f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.20f, h * 0.58f), Offset(w * 0.34f, h * 0.70f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
                drawRoundRect(tint, topLeft = Offset(w * 0.30f, h * 0.48f), size = Size(w * 0.46f, h * 0.36f), cornerRadius = CornerRadius(w * 0.14f))
            }
            PremiereTool.ZOOM -> {
                drawCircle(tint, radius = w * 0.26f, center = Offset(w * 0.44f, h * 0.44f), style = s)
                drawLine(tint, Offset(w * 0.64f, h * 0.64f), Offset(w * 0.86f, h * 0.86f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
            }
            PremiereTool.TYPE -> {
                drawLine(tint, Offset(w * 0.20f, h * 0.22f), Offset(w * 0.80f, h * 0.22f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.22f), Offset(w * 0.50f, h * 0.82f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.20f, h * 0.22f), Offset(w * 0.20f, h * 0.32f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.80f, h * 0.22f), Offset(w * 0.80f, h * 0.32f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.38f, h * 0.82f), Offset(w * 0.62f, h * 0.82f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
            }
        }
    }
}

enum class PrIcon {
    PLAY, PAUSE, STEP_BACK, STEP_FWD, GO_IN, GO_OUT,
    MARK_IN, MARK_OUT, MARKER, SNAP, LINK, LOCK, UNLOCK,
    SYNC_LOCK, EYE, EYE_OFF, WRENCH, SAFE_MARGINS, LOOP,
    CAMERA, STOPWATCH, STOPWATCH_ACTIVE, KEYFRAME, KEYFRAME_EMPTY,
    RESET, UNDO, REDO, SEARCH, PLUS, TRASH, FOLDER, MENU, CHEVRON_RIGHT, CHEVRON_DOWN,
    TRIM_HEAD, TRIM_TAIL, SPLIT, FIT, KEYBOARD,
    GRID, LAYERS, SUBTITLE, DUCKING, CHAPTERS,
    J_CUT, L_CUT, CURVE, CROSSHAIR, SPARKLE, NORM
}

@Composable
fun PrGlyph(
    icon: PrIcon,
    tint: Color = PrTheme.TextSecondary,
    size: Dp = 14.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (icon) {
            PrIcon.PLAY -> drawTriangleRight(tint, w * 0.24f, h * 0.16f, w * 0.58f, h * 0.68f)
            PrIcon.PAUSE -> {
                drawRoundRect(tint, Offset(w * 0.22f, h * 0.18f), Size(w * 0.20f, h * 0.64f), CornerRadius(w * 0.05f))
                drawRoundRect(tint, Offset(w * 0.58f, h * 0.18f), Size(w * 0.20f, h * 0.64f), CornerRadius(w * 0.05f))
            }
            PrIcon.STEP_BACK -> {
                drawLine(tint, Offset(w * 0.24f, h * 0.22f), Offset(w * 0.24f, h * 0.78f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                drawTriangleLeft(tint, w * 0.34f, h * 0.22f, w * 0.44f, h * 0.56f)
            }
            PrIcon.STEP_FWD -> {
                drawTriangleRight(tint, w * 0.22f, h * 0.22f, w * 0.44f, h * 0.56f)
                drawLine(tint, Offset(w * 0.76f, h * 0.22f), Offset(w * 0.76f, h * 0.78f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
            }
            PrIcon.GO_IN -> {
                drawLine(tint, Offset(w * 0.22f, h * 0.18f), Offset(w * 0.22f, h * 0.82f), strokeWidth = w * 0.11f)
                drawLine(tint, Offset(w * 0.36f, h * 0.50f), Offset(w * 0.80f, h * 0.50f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.52f, h * 0.28f), Offset(w * 0.32f, h * 0.50f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.52f, h * 0.72f), Offset(w * 0.32f, h * 0.50f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
            }
            PrIcon.GO_OUT -> {
                drawLine(tint, Offset(w * 0.78f, h * 0.18f), Offset(w * 0.78f, h * 0.82f), strokeWidth = w * 0.11f)
                drawLine(tint, Offset(w * 0.20f, h * 0.50f), Offset(w * 0.64f, h * 0.50f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.48f, h * 0.28f), Offset(w * 0.68f, h * 0.50f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.48f, h * 0.72f), Offset(w * 0.68f, h * 0.50f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
            }
            PrIcon.MARK_IN -> {
                val p = Path().apply {
                    moveTo(w * 0.66f, h * 0.16f)
                    lineTo(w * 0.46f, h * 0.16f)
                    lineTo(w * 0.46f, h * 0.40f)
                    lineTo(w * 0.30f, h * 0.50f)
                    lineTo(w * 0.46f, h * 0.60f)
                    lineTo(w * 0.46f, h * 0.84f)
                    lineTo(w * 0.66f, h * 0.84f)
                }
                drawPath(p, tint, style = stroke)
            }
            PrIcon.MARK_OUT -> {
                val p = Path().apply {
                    moveTo(w * 0.34f, h * 0.16f)
                    lineTo(w * 0.54f, h * 0.16f)
                    lineTo(w * 0.54f, h * 0.40f)
                    lineTo(w * 0.70f, h * 0.50f)
                    lineTo(w * 0.54f, h * 0.60f)
                    lineTo(w * 0.54f, h * 0.84f)
                    lineTo(w * 0.34f, h * 0.84f)
                }
                drawPath(p, tint, style = stroke)
            }
            PrIcon.MARKER -> {
                val p = Path().apply {
                    moveTo(w * 0.24f, h * 0.14f)
                    lineTo(w * 0.76f, h * 0.14f)
                    lineTo(w * 0.76f, h * 0.56f)
                    lineTo(w * 0.50f, h * 0.88f)
                    lineTo(w * 0.24f, h * 0.56f)
                    close()
                }
                drawPath(p, tint)
            }
            PrIcon.SNAP -> {
                // Classic horseshoe magnet
                val p = Path().apply {
                    moveTo(w * 0.26f, h * 0.22f)
                    lineTo(w * 0.26f, h * 0.56f)
                    quadraticBezierTo(w * 0.26f, h * 0.84f, w * 0.50f, h * 0.84f)
                    quadraticBezierTo(w * 0.74f, h * 0.84f, w * 0.74f, h * 0.56f)
                    lineTo(w * 0.74f, h * 0.22f)
                }
                drawPath(p, tint, style = Stroke(width = w * 0.16f, cap = StrokeCap.Butt))
                drawRect(tint, Offset(w * 0.18f, h * 0.14f), Size(w * 0.16f, h * 0.12f))
                drawRect(tint, Offset(w * 0.66f, h * 0.14f), Size(w * 0.16f, h * 0.12f))
            }
            PrIcon.LINK -> {
                drawRoundRect(tint, Offset(w * 0.14f, h * 0.20f), Size(w * 0.44f, h * 0.34f), CornerRadius(w * 0.08f), style = stroke)
                drawRoundRect(tint, Offset(w * 0.42f, h * 0.46f), Size(w * 0.44f, h * 0.34f), CornerRadius(w * 0.08f), style = stroke)
            }
            PrIcon.LOCK, PrIcon.UNLOCK -> {
                drawRoundRect(tint, Offset(w * 0.22f, h * 0.46f), Size(w * 0.56f, h * 0.40f), CornerRadius(w * 0.08f))
                val p = Path().apply {
                    if (icon == PrIcon.LOCK) {
                        moveTo(w * 0.33f, h * 0.46f)
                        lineTo(w * 0.33f, h * 0.30f)
                        quadraticBezierTo(w * 0.33f, h * 0.14f, w * 0.50f, h * 0.14f)
                        quadraticBezierTo(w * 0.67f, h * 0.14f, w * 0.67f, h * 0.30f)
                        lineTo(w * 0.67f, h * 0.46f)
                    } else {
                        moveTo(w * 0.33f, h * 0.46f)
                        lineTo(w * 0.33f, h * 0.28f)
                        quadraticBezierTo(w * 0.33f, h * 0.12f, w * 0.52f, h * 0.14f)
                    }
                }
                drawPath(p, tint, style = Stroke(width = w * 0.11f, cap = StrokeCap.Round))
            }
            PrIcon.SYNC_LOCK -> {
                drawRoundRect(tint, Offset(w * 0.12f, h * 0.24f), Size(w * 0.40f, h * 0.24f), CornerRadius(w * 0.04f), style = stroke)
                drawRoundRect(tint, Offset(w * 0.48f, h * 0.52f), Size(w * 0.40f, h * 0.24f), CornerRadius(w * 0.04f), style = stroke)
                drawLine(tint, Offset(w * 0.48f, h * 0.22f), Offset(w * 0.48f, h * 0.78f), strokeWidth = w * 0.08f)
            }
            PrIcon.EYE -> {
                val p = Path().apply {
                    moveTo(w * 0.08f, h * 0.50f)
                    quadraticBezierTo(w * 0.50f, h * 0.14f, w * 0.92f, h * 0.50f)
                    quadraticBezierTo(w * 0.50f, h * 0.86f, w * 0.08f, h * 0.50f)
                    close()
                }
                drawPath(p, tint, style = stroke)
                drawCircle(tint, radius = w * 0.15f, center = Offset(w * 0.50f, h * 0.50f))
            }
            PrIcon.EYE_OFF -> {
                val p = Path().apply {
                    moveTo(w * 0.08f, h * 0.50f)
                    quadraticBezierTo(w * 0.50f, h * 0.18f, w * 0.92f, h * 0.50f)
                    quadraticBezierTo(w * 0.50f, h * 0.82f, w * 0.08f, h * 0.50f)
                }
                drawPath(p, tint, style = stroke)
                drawLine(tint, Offset(w * 0.16f, h * 0.84f), Offset(w * 0.84f, h * 0.16f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
            }
            PrIcon.WRENCH -> {
                drawLine(tint, Offset(w * 0.20f, h * 0.80f), Offset(w * 0.62f, h * 0.38f), strokeWidth = w * 0.16f, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 0.22f, center = Offset(w * 0.68f, h * 0.32f), style = Stroke(width = w * 0.12f))
            }
            PrIcon.SAFE_MARGINS -> {
                drawRect(tint, Offset(w * 0.12f, h * 0.18f), Size(w * 0.76f, h * 0.64f), style = Stroke(width = w * 0.09f))
                drawRect(tint, Offset(w * 0.26f, h * 0.30f), Size(w * 0.48f, h * 0.40f), style = Stroke(width = w * 0.08f))
            }
            PrIcon.LOOP -> {
                drawRoundRect(tint, Offset(w * 0.14f, h * 0.26f), Size(w * 0.72f, h * 0.48f), CornerRadius(w * 0.16f), style = stroke)
                drawTriangleRight(tint, w * 0.54f, h * 0.14f, w * 0.22f, h * 0.24f)
            }
            PrIcon.CAMERA -> {
                drawRoundRect(tint, Offset(w * 0.12f, h * 0.28f), Size(w * 0.76f, h * 0.52f), CornerRadius(w * 0.08f), style = stroke)
                drawRoundRect(tint, Offset(w * 0.34f, h * 0.16f), Size(w * 0.32f, h * 0.14f), CornerRadius(w * 0.04f))
                drawCircle(tint, radius = w * 0.16f, center = Offset(w * 0.50f, h * 0.54f), style = stroke)
            }
            PrIcon.STOPWATCH, PrIcon.STOPWATCH_ACTIVE -> {
                drawCircle(tint, radius = w * 0.34f, center = Offset(w * 0.50f, h * 0.56f), style = if (icon == PrIcon.STOPWATCH_ACTIVE) Stroke(w * 0.14f) else stroke)
                drawLine(tint, Offset(w * 0.36f, h * 0.14f), Offset(w * 0.64f, h * 0.14f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.14f), Offset(w * 0.50f, h * 0.24f), strokeWidth = w * 0.11f)
                drawLine(tint, Offset(w * 0.50f, h * 0.56f), Offset(w * 0.50f, h * 0.36f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.56f), Offset(w * 0.66f, h * 0.62f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
            }
            PrIcon.KEYFRAME, PrIcon.KEYFRAME_EMPTY -> {
                val p = Path().apply {
                    moveTo(w * 0.50f, h * 0.14f)
                    lineTo(w * 0.86f, h * 0.50f)
                    lineTo(w * 0.50f, h * 0.86f)
                    lineTo(w * 0.14f, h * 0.50f)
                    close()
                }
                if (icon == PrIcon.KEYFRAME) drawPath(p, tint) else drawPath(p, tint, style = stroke)
            }
            PrIcon.RESET -> {
                val p = Path().apply {
                    moveTo(w * 0.26f, h * 0.34f)
                    quadraticBezierTo(w * 0.50f, h * 0.10f, w * 0.78f, h * 0.32f)
                    quadraticBezierTo(w * 0.88f, h * 0.62f, w * 0.62f, h * 0.82f)
                    quadraticBezierTo(w * 0.30f, h * 0.88f, w * 0.20f, h * 0.60f)
                }
                drawPath(p, tint, style = stroke)
                drawTriangleLeft(tint, w * 0.14f, h * 0.20f, w * 0.26f, h * 0.28f)
            }
            PrIcon.UNDO -> {
                val p = Path().apply {
                    moveTo(w * 0.24f, h * 0.44f)
                    lineTo(w * 0.64f, h * 0.44f)
                    quadraticBezierTo(w * 0.84f, h * 0.44f, w * 0.84f, h * 0.62f)
                    quadraticBezierTo(w * 0.84f, h * 0.80f, w * 0.64f, h * 0.80f)
                    lineTo(w * 0.46f, h * 0.80f)
                }
                drawPath(p, tint, style = stroke)
                drawLine(tint, Offset(w * 0.40f, h * 0.26f), Offset(w * 0.20f, h * 0.44f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.40f, h * 0.62f), Offset(w * 0.20f, h * 0.44f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
            }
            PrIcon.REDO -> {
                val p = Path().apply {
                    moveTo(w * 0.76f, h * 0.44f)
                    lineTo(w * 0.36f, h * 0.44f)
                    quadraticBezierTo(w * 0.16f, h * 0.44f, w * 0.16f, h * 0.62f)
                    quadraticBezierTo(w * 0.16f, h * 0.80f, w * 0.36f, h * 0.80f)
                    lineTo(w * 0.54f, h * 0.80f)
                }
                drawPath(p, tint, style = stroke)
                drawLine(tint, Offset(w * 0.60f, h * 0.26f), Offset(w * 0.80f, h * 0.44f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.60f, h * 0.62f), Offset(w * 0.80f, h * 0.44f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
            }
            PrIcon.SEARCH -> {
                drawCircle(tint, radius = w * 0.28f, center = Offset(w * 0.42f, h * 0.42f), style = stroke)
                drawLine(tint, Offset(w * 0.64f, h * 0.64f), Offset(w * 0.86f, h * 0.86f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
            }
            PrIcon.PLUS -> {
                drawLine(tint, Offset(w * 0.50f, h * 0.18f), Offset(w * 0.50f, h * 0.82f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.18f, h * 0.50f), Offset(w * 0.82f, h * 0.50f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
            }
            PrIcon.TRASH -> {
                drawLine(tint, Offset(w * 0.18f, h * 0.28f), Offset(w * 0.82f, h * 0.28f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.36f, h * 0.16f), Offset(w * 0.64f, h * 0.16f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
                drawRoundRect(tint, Offset(w * 0.26f, h * 0.28f), Size(w * 0.48f, h * 0.56f), CornerRadius(w * 0.06f), style = stroke)
            }
            PrIcon.FOLDER -> {
                val p = Path().apply {
                    moveTo(w * 0.12f, h * 0.22f)
                    lineTo(w * 0.40f, h * 0.22f)
                    lineTo(w * 0.48f, h * 0.34f)
                    lineTo(w * 0.88f, h * 0.34f)
                    lineTo(w * 0.88f, h * 0.80f)
                    lineTo(w * 0.12f, h * 0.80f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            PrIcon.MENU -> {
                drawLine(tint, Offset(w * 0.18f, h * 0.28f), Offset(w * 0.82f, h * 0.28f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.18f, h * 0.50f), Offset(w * 0.82f, h * 0.50f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.18f, h * 0.72f), Offset(w * 0.82f, h * 0.72f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
            }
            PrIcon.CHEVRON_RIGHT -> {
                drawLine(tint, Offset(w * 0.34f, h * 0.20f), Offset(w * 0.68f, h * 0.50f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.68f, h * 0.50f), Offset(w * 0.34f, h * 0.80f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
            }
            PrIcon.CHEVRON_DOWN -> {
                drawLine(tint, Offset(w * 0.20f, h * 0.34f), Offset(w * 0.50f, h * 0.68f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.68f), Offset(w * 0.80f, h * 0.34f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
            }
            PrIcon.TRIM_HEAD -> {
                drawLine(tint, Offset(w * 0.42f, h * 0.16f), Offset(w * 0.42f, h * 0.84f), strokeWidth = w * 0.11f)
                drawRect(tint, Offset(w * 0.48f, h * 0.30f), Size(w * 0.38f, h * 0.40f))
                drawLine(tint, Offset(w * 0.14f, h * 0.50f), Offset(w * 0.34f, h * 0.50f), strokeWidth = w * 0.09f)
            }
            PrIcon.TRIM_TAIL -> {
                drawLine(tint, Offset(w * 0.58f, h * 0.16f), Offset(w * 0.58f, h * 0.84f), strokeWidth = w * 0.11f)
                drawRect(tint, Offset(w * 0.14f, h * 0.30f), Size(w * 0.38f, h * 0.40f))
                drawLine(tint, Offset(w * 0.66f, h * 0.50f), Offset(w * 0.86f, h * 0.50f), strokeWidth = w * 0.09f)
            }
            PrIcon.SPLIT -> {
                drawLine(tint, Offset(w * 0.50f, h * 0.10f), Offset(w * 0.50f, h * 0.90f), strokeWidth = w * 0.10f)
                drawRect(tint, Offset(w * 0.12f, h * 0.32f), Size(w * 0.28f, h * 0.36f), style = stroke)
                drawRect(tint, Offset(w * 0.60f, h * 0.32f), Size(w * 0.28f, h * 0.36f), style = stroke)
            }
            PrIcon.FIT -> {
                drawLine(tint, Offset(w * 0.14f, h * 0.22f), Offset(w * 0.14f, h * 0.78f), strokeWidth = w * 0.10f)
                drawLine(tint, Offset(w * 0.86f, h * 0.22f), Offset(w * 0.86f, h * 0.78f), strokeWidth = w * 0.10f)
                drawLine(tint, Offset(w * 0.26f, h * 0.50f), Offset(w * 0.74f, h * 0.50f), strokeWidth = w * 0.10f)
            }
            PrIcon.KEYBOARD -> {
                drawRoundRect(tint, Offset(w * 0.08f, h * 0.24f), Size(w * 0.84f, h * 0.52f), CornerRadius(w * 0.08f), style = stroke)
                for (r in 0..1) {
                    for (c in 0..3) {
                        drawRect(tint, Offset(w * (0.20f + c * 0.16f), h * (0.38f + r * 0.16f)), Size(w * 0.08f, h * 0.08f))
                    }
                }
            }
            PrIcon.GRID -> {
                drawRect(tint, Offset(w * 0.14f, h * 0.14f), Size(w * 0.72f, h * 0.72f), style = Stroke(width = w * 0.085f))
                drawLine(tint, Offset(w * 0.38f, h * 0.14f), Offset(w * 0.38f, h * 0.86f), strokeWidth = w * 0.075f)
                drawLine(tint, Offset(w * 0.62f, h * 0.14f), Offset(w * 0.62f, h * 0.86f), strokeWidth = w * 0.075f)
                drawLine(tint, Offset(w * 0.14f, h * 0.38f), Offset(w * 0.86f, h * 0.38f), strokeWidth = w * 0.075f)
                drawLine(tint, Offset(w * 0.14f, h * 0.62f), Offset(w * 0.86f, h * 0.62f), strokeWidth = w * 0.075f)
            }
            PrIcon.LAYERS -> {
                val top = Path().apply {
                    moveTo(w * 0.50f, h * 0.14f)
                    lineTo(w * 0.88f, h * 0.34f)
                    lineTo(w * 0.50f, h * 0.54f)
                    lineTo(w * 0.12f, h * 0.34f)
                    close()
                }
                drawPath(top, tint, style = stroke)
                val mid = Path().apply {
                    moveTo(w * 0.12f, h * 0.52f)
                    lineTo(w * 0.50f, h * 0.72f)
                    lineTo(w * 0.88f, h * 0.52f)
                }
                drawPath(mid, tint, style = stroke)
                val bot = Path().apply {
                    moveTo(w * 0.12f, h * 0.69f)
                    lineTo(w * 0.50f, h * 0.88f)
                    lineTo(w * 0.88f, h * 0.69f)
                }
                drawPath(bot, tint, style = stroke)
            }
            PrIcon.SUBTITLE -> {
                drawRoundRect(tint, Offset(w * 0.10f, h * 0.20f), Size(w * 0.80f, h * 0.60f), CornerRadius(w * 0.10f), style = stroke)
                drawLine(tint, Offset(w * 0.24f, h * 0.48f), Offset(w * 0.52f, h * 0.48f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.60f, h * 0.48f), Offset(w * 0.76f, h * 0.48f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.24f, h * 0.64f), Offset(w * 0.40f, h * 0.64f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.48f, h * 0.64f), Offset(w * 0.76f, h * 0.64f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
            }
            PrIcon.DUCKING -> {
                // Ducking envelope: high -> dip -> high under voiceover line
                val env = Path().apply {
                    moveTo(w * 0.10f, h * 0.34f)
                    lineTo(w * 0.26f, h * 0.34f)
                    lineTo(w * 0.38f, h * 0.72f)
                    lineTo(w * 0.62f, h * 0.72f)
                    lineTo(w * 0.74f, h * 0.34f)
                    lineTo(w * 0.90f, h * 0.34f)
                }
                drawPath(env, tint, style = stroke)
                drawLine(tint, Offset(w * 0.40f, h * 0.44f), Offset(w * 0.60f, h * 0.44f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
            }
            PrIcon.CHAPTERS -> {
                drawCircle(tint, radius = w * 0.07f, center = Offset(w * 0.20f, h * 0.28f))
                drawCircle(tint, radius = w * 0.07f, center = Offset(w * 0.20f, h * 0.50f))
                drawCircle(tint, radius = w * 0.07f, center = Offset(w * 0.20f, h * 0.72f))
                drawLine(tint, Offset(w * 0.36f, h * 0.28f), Offset(w * 0.86f, h * 0.28f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.36f, h * 0.50f), Offset(w * 0.86f, h * 0.50f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.36f, h * 0.72f), Offset(w * 0.72f, h * 0.72f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
            }
            PrIcon.J_CUT -> {
                // Video cut at center, audio pre-laps left (J shape)
                drawLine(tint, Offset(w * 0.54f, h * 0.16f), Offset(w * 0.54f, h * 0.50f), strokeWidth = w * 0.10f)
                drawRect(tint, Offset(w * 0.54f, h * 0.18f), Size(w * 0.34f, h * 0.26f), style = Stroke(width = w * 0.08f))
                drawLine(tint, Offset(w * 0.26f, h * 0.56f), Offset(w * 0.26f, h * 0.82f), strokeWidth = w * 0.10f)
                drawRect(tint, Offset(w * 0.26f, h * 0.56f), Size(w * 0.62f, h * 0.26f))
            }
            PrIcon.L_CUT -> {
                // Video cut at center, audio trails right (L shape)
                drawLine(tint, Offset(w * 0.46f, h * 0.16f), Offset(w * 0.46f, h * 0.50f), strokeWidth = w * 0.10f)
                drawRect(tint, Offset(w * 0.12f, h * 0.18f), Size(w * 0.34f, h * 0.26f), style = Stroke(width = w * 0.08f))
                drawLine(tint, Offset(w * 0.74f, h * 0.56f), Offset(w * 0.74f, h * 0.82f), strokeWidth = w * 0.10f)
                drawRect(tint, Offset(w * 0.12f, h * 0.56f), Size(w * 0.62f, h * 0.26f))
            }
            PrIcon.CURVE -> {
                // Cubic Bezier curve with control handles
                val curve = Path().apply {
                    moveTo(w * 0.16f, h * 0.82f)
                    cubicTo(w * 0.46f, h * 0.82f, w * 0.54f, h * 0.18f, w * 0.84f, h * 0.18f)
                }
                drawPath(curve, tint, style = stroke)
                drawLine(tint, Offset(w * 0.16f, h * 0.82f), Offset(w * 0.46f, h * 0.82f), strokeWidth = w * 0.06f)
                drawLine(tint, Offset(w * 0.84f, h * 0.18f), Offset(w * 0.54f, h * 0.18f), strokeWidth = w * 0.06f)
                drawCircle(tint, radius = w * 0.08f, center = Offset(w * 0.16f, h * 0.82f))
                drawCircle(tint, radius = w * 0.08f, center = Offset(w * 0.84f, h * 0.18f))
            }
            PrIcon.CROSSHAIR -> {
                drawCircle(tint, radius = w * 0.26f, center = Offset(w * 0.50f, h * 0.50f), style = Stroke(width = w * 0.085f))
                drawLine(tint, Offset(w * 0.50f, h * 0.10f), Offset(w * 0.50f, h * 0.34f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.66f), Offset(w * 0.50f, h * 0.90f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.10f, h * 0.50f), Offset(w * 0.34f, h * 0.50f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.66f, h * 0.50f), Offset(w * 0.90f, h * 0.50f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
            }
            PrIcon.SPARKLE -> {
                val star = Path().apply {
                    moveTo(w * 0.50f, h * 0.12f)
                    quadraticBezierTo(w * 0.54f, h * 0.46f, w * 0.88f, h * 0.50f)
                    quadraticBezierTo(w * 0.54f, h * 0.54f, w * 0.50f, h * 0.88f)
                    quadraticBezierTo(w * 0.46f, h * 0.54f, w * 0.12f, h * 0.50f)
                    quadraticBezierTo(w * 0.46f, h * 0.46f, w * 0.50f, h * 0.12f)
                    close()
                }
                drawPath(star, tint)
            }
            PrIcon.NORM -> {
                // Loudness bars with ceiling reference line
                drawLine(tint, Offset(w * 0.12f, h * 0.24f), Offset(w * 0.88f, h * 0.24f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
                drawRect(tint, Offset(w * 0.18f, h * 0.50f), Size(w * 0.14f, h * 0.34f))
                drawRect(tint, Offset(w * 0.43f, h * 0.34f), Size(w * 0.14f, h * 0.50f))
                drawRect(tint, Offset(w * 0.68f, h * 0.42f), Size(w * 0.14f, h * 0.42f))
            }
        }
    }
}

private fun DrawScope.drawTriangleRight(tint: Color, x: Float, y: Float, w: Float, h: Float) {
    val p = Path().apply {
        moveTo(x, y)
        lineTo(x + w, y + h / 2f)
        lineTo(x, y + h)
        close()
    }
    drawPath(p, tint)
}

private fun DrawScope.drawTriangleLeft(tint: Color, x: Float, y: Float, w: Float, h: Float) {
    val p = Path().apply {
        moveTo(x + w, y)
        lineTo(x, y + h / 2f)
        lineTo(x + w, y + h)
        close()
    }
    drawPath(p, tint)
}
