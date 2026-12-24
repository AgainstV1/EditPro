package com.editpro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlin.math.min

/**
 * True continuous-curvature squircle (superellipse-approximated cubic Bezier) shape.
 * Matches modern tablet/desktop context menus with zero boxy Material3 halo.
 */
fun squircleShape(cornerRadiusPx: Float): Shape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    val r = min(cornerRadiusPx, min(w, h) * 0.45f)
    // Smooth shoulder offset (~1.42x) creates an unmistakable squircle curve
    val s = min(r * 1.42f, min(w, h) * 0.5f)
    val c = r * 0.34f

    moveTo(s, 0f)
    lineTo(w - s, 0f)
    cubicTo(w - c, 0f, w, c, w, s)
    lineTo(w, h - s)
    cubicTo(w, h - c, w - c, h, w - s, h)
    lineTo(s, h)
    cubicTo(c, h, 0f, h - c, 0f, h - s)
    lineTo(0f, s)
    cubicTo(0f, c, c, 0f, s, 0f)
    close()
}

/**
 * Frosted dark squircle context menu rendered directly via [Popup] to eliminate the
 * double-rounded outer Surface artifact from Material3 1.2.x `DropdownMenu`.
 */
@Composable
fun PrSquircleMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    width: Dp = 236.dp,
    maxHeight: Dp = 420.dp,
    cornerRadius: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    if (!expanded) return
    val density = LocalDensity.current
    val radiusPx = with(density) { cornerRadius.toPx() }
    val offsetYPx = with(density) { 4.dp.roundToPx() }
    val shape = squircleShape(radiusPx)

    Popup(
        alignment = Alignment.TopStart,
        offset = IntOffset(0, offsetYPx),
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true)
    ) {
        Column(
            modifier = Modifier
                .width(width)
                .heightIn(max = maxHeight)
                .shadow(elevation = 14.dp, shape = shape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(shape)
                .background(Color(0xF4181A1F))
                .border(0.75.dp, Color(0x38FFFFFF), shape)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 5.dp, vertical = 6.dp),
            content = content
        )
    }
}

@Composable
fun PrSquircleMenuItem(
    label: String,
    hint: String = "",
    tint: Color = PrTheme.TextPrimary,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.5.dp)
    ) {
        Text(
            label,
            color = if (enabled) tint else PrTheme.TextDim,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (hint.isNotEmpty()) {
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (enabled) Color(0x22FFFFFF) else Color.Transparent)
                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
            ) {
                Text(
                    formatShortcutHint(hint),
                    color = if (enabled) PrTheme.TextSecondary else PrTheme.TextDim,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
fun PrSquircleMenuDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .height(0.75.dp)
            .background(Color(0x1EFFFFFF))
    )
}
