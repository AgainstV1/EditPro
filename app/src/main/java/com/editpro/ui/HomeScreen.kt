package com.editpro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Adobe Premiere Pro-inspired dark Spectrum Home Screen for **Fold Edit Pro**.
 */
@Composable
fun HomeScreen(
    projects: List<String>,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onDelete: (String) -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(PrTheme.BgWindow)
    ) {
        val showSideRail = maxWidth >= 680.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (showSideRail) {
                Column(
                    modifier = Modifier
                        .width(210.dp)
                        .fillMaxHeight()
                        .background(PrTheme.BgPanel)
                        .border(0.75.dp, PrTheme.Divider)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(PrTheme.BadgeBg)
                                .border(1.25.dp, PrTheme.BadgeBorder, RoundedCornerShape(6.dp))
                        ) {
                            Text("Fe", color = PrTheme.BadgeText, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Column {
                            Text("Fold Edit Pro", color = PrTheme.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text("GLES 2.0 · Android", color = PrTheme.TextMuted, fontSize = 9.5.sp)
                        }
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(PrTheme.Blue)
                            .clickable(onClick = onNew)
                    ) {
                        Text("New Project", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Box(Modifier.fillMaxWidth().height(1.dp).background(PrTheme.BorderSubtle))

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                                .background(PrTheme.BlueSoft)
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            PrGlyph(PrIcon.FOLDER, tint = PrTheme.BlueTimecode, size = 12.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Home", color = PrTheme.BlueTimecode, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("PREMIERE-COMPATIBLE INPUT", color = PrTheme.TextDim, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                        Text("Space · J/K/L · C Razor · V Select", color = PrTheme.TextMuted, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
                        Text("Ctrl+K Cut · Q/W Trim · Alt+1..4", color = PrTheme.TextMuted, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = if (showSideRail) 28.dp else 18.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!showSideRail) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(PrTheme.BadgeBg)
                                .border(1.dp, PrTheme.BadgeBorder, RoundedCornerShape(5.dp))
                        ) {
                            Text("Fe", color = PrTheme.BadgeText, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (showSideRail) "Welcome to Fold Edit Pro" else "Fold Edit Pro",
                            color = PrTheme.TextPrimary,
                            fontSize = if (showSideRail) 20.sp else 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Multi-track OpenGL ES 2.0 editor for foldables, tablets & desktop mode",
                            color = PrTheme.TextMuted,
                            fontSize = 11.sp
                        )
                    }
                    if (!showSideRail) {
                        PrCompactButton("New Project", accent = true, onClick = onNew)
                    }
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(PrTheme.BorderSubtle))

                Text("RECENT PROJECTS", color = PrTheme.TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)

                if (projects.isEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(PrTheme.BgPanel)
                            .border(0.75.dp, PrTheme.Border, RoundedCornerShape(6.dp))
                            .padding(28.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(PrTheme.BgControl)
                            ) {
                                PrGlyph(PrIcon.PLAY, tint = PrTheme.BlueTimecode, size = 18.dp)
                            }
                            Text("No projects yet", color = PrTheme.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Create a sequence with Premiere Pro shortcuts, Lumetri color wheels, 3D JSON transitions, and hardware MP4 export.",
                                color = PrTheme.TextMuted,
                                fontSize = 11.5.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(17.dp))
                                    .background(PrTheme.Blue)
                                    .clickable(onClick = onNew)
                                    .padding(horizontal = 22.dp)
                            ) {
                                Text("Create First Project", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 190.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(projects) { name ->
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(PrTheme.BgPanel)
                                    .border(0.75.dp, PrTheme.Border, RoundedCornerShape(5.dp))
                                    .clickable { onOpen(name) }
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .background(PrTheme.BgMonitorSurround)
                                ) {
                                    PrGlyph(PrIcon.PLAY, tint = PrTheme.BlueTimecode.copy(alpha = 0.7f), size = 20.dp)
                                    Text(
                                        ".filmcraft",
                                        color = PrTheme.TextDim,
                                        fontSize = 8.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        name,
                                        color = PrTheme.TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    PrIconTap(PrIcon.TRASH, tint = PrTheme.TextMuted, size = 11.dp) {
                                        onDelete(name)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
