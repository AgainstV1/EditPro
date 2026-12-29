package com.editpro.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Adobe Premiere Pro-inspired dark Spectrum Home Screen for **EditPro**.
 */
@Composable
fun HomeScreen(
    projects: List<String>,
    toast: String? = null,
    thumbnails: Map<String, Pair<String, Long>> = emptyMap(),
    versionLabel: String = com.editpro.BuildConfig.VERSION_DISPLAY,
    onOpen: (String) -> Unit,
    onNew: (String) -> Unit,
    onDelete: (String) -> Unit,
    onRename: (String, String) -> Unit = { _, _ -> },
    onDuplicate: (String) -> Unit = {}
) {
    var newProjectDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    var pendingRename by remember { mutableStateOf<String?>(null) }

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
                        .width(214.dp)
                        .fillMaxHeight()
                        .background(PrTheme.BgWindowChrome)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        EdLogoBadge(size = 30.dp)
                        Text("EditPro", color = PrTheme.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .clip(RoundedCornerShape(PrTheme.RadiusPill))
                            .background(PrTheme.Blue)
                            .clickable { newProjectDialog = true }
                    ) {
                        Text("New Project", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Box(Modifier.fillMaxWidth().height(PrTheme.Hairline).background(PrTheme.BorderHairline))

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(PrTheme.RadiusControl))
                                .background(PrTheme.BlueSoft)
                                .border(PrTheme.Hairline, PrTheme.BlueBright.copy(alpha = 0.25f), RoundedCornerShape(PrTheme.RadiusControl))
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            PrGlyph(PrIcon.FOLDER, tint = PrTheme.BlueTimecode, size = 12.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Home", color = PrTheme.BlueTimecode, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    Column(
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(PrTheme.RadiusControl))
                            .background(PrTheme.BgPanelDeep)
                            .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
                            .padding(horizontal = 9.dp, vertical = 7.dp)
                    ) {
                        Text("VERSION", color = PrTheme.TextDim, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                        Text(
                            versionLabel,
                            color = PrTheme.TextSecondary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(Modifier.width(PrTheme.Hairline).fillMaxHeight().background(PrTheme.BorderHairline))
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
                        EdLogoBadge(size = 28.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            "EditPro",
                            color = PrTheme.TextPrimary,
                            fontSize = if (showSideRail) 20.sp else 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (!showSideRail) {
                            Text(
                                versionLabel,
                                color = PrTheme.TextDim,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (!showSideRail) {
                        PrCompactButton("New Project", accent = true, onClick = { newProjectDialog = true })
                    }
                }

                Box(Modifier.fillMaxWidth().height(PrTheme.Hairline).background(PrTheme.BorderHairline))

                Text("RECENT PROJECTS", color = PrTheme.TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)

                if (projects.isEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(PrTheme.RadiusCard))
                            .background(PrTheme.BgPanel)
                            .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusCard))
                            .padding(28.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(PrTheme.RadiusCard))
                                    .background(PrTheme.BgControl)
                                    .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusCard))
                            ) {
                                PrGlyph(PrIcon.PLAY, tint = PrTheme.BlueTimecode, size = 18.dp)
                            }
                            Text("No projects", color = PrTheme.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(PrTheme.RadiusPill))
                                    .background(PrTheme.Blue)
                                    .clickable { newProjectDialog = true }
                                    .padding(horizontal = 22.dp)
                            ) {
                                Text("New Project", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
                                    .clip(RoundedCornerShape(PrTheme.RadiusCard))
                                    .background(PrTheme.BgPanel)
                                    .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusCard))
                                    .clickable { onOpen(name) }
                            ) {
                                val thumbEntry = thumbnails[name]
                                var thumbBitmap by remember(thumbEntry) { mutableStateOf<ImageBitmap?>(null) }
                                LaunchedEffect(thumbEntry) {
                                    thumbBitmap = if (thumbEntry != null) {
                                        withContext(Dispatchers.IO) {
                                            runCatching {
                                                val f = File(thumbEntry.first)
                                                if (f.isFile && f.length() > 0L) {
                                                    BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap()
                                                } else null
                                            }.getOrNull()
                                        }
                                    } else null
                                }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .background(PrTheme.BgMonitorSurround)
                                ) {
                                    val bmp = thumbBitmap
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = "$name thumbnail",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        PrGlyph(PrIcon.PLAY, tint = PrTheme.BlueTimecode.copy(alpha = 0.7f), size = 20.dp)
                                        Text(
                                            ".filmcraft",
                                            color = PrTheme.TextDim,
                                            fontSize = 8.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                                        )
                                    }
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
                                    Text(
                                        "Copy",
                                        color = PrTheme.TextMuted,
                                        fontSize = 10.sp,
                                        modifier = Modifier
                                            .clickable { onDuplicate(name) }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                    Text(
                                        "Rename",
                                        color = PrTheme.TextMuted,
                                        fontSize = 10.sp,
                                        modifier = Modifier
                                            .clickable { pendingRename = name }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                    PrIconTap(PrIcon.TRASH, tint = PrTheme.TextMuted, size = 11.dp) {
                                        pendingDelete = name
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (!toast.isNullOrBlank()) {
            val toastShape = RoundedCornerShape(PrTheme.RadiusMenu)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp)
                    .clip(toastShape)
                    .background(PrTheme.BgMenuFrosted)
                    .border(PrTheme.Hairline, PrTheme.BlueBright.copy(alpha = 0.65f), toastShape)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(toast, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        }

        if (newProjectDialog) {
            NameDialog(
                title = "New project",
                confirmLabel = "Create",
                onDismiss = { newProjectDialog = false },
                onConfirm = { name ->
                    newProjectDialog = false
                    onNew(name)
                }
            )
        }

        pendingRename?.let { name ->
            NameDialog(
                title = "Rename project",
                confirmLabel = "Rename",
                initial = name,
                onDismiss = { pendingRename = null },
                onConfirm = { newName ->
                    pendingRename = null
                    onRename(name, newName)
                }
            )
        }

        pendingDelete?.let { name ->
            ConfirmDialog(
                title = "Delete \"$name\"?",
                message = "This cannot be undone.",
                confirmLabel = "Delete",
                onDismiss = { pendingDelete = null },
                onConfirm = {
                    pendingDelete = null
                    onDelete(name)
                }
            )
        }
    }
}

@Composable
private fun NameDialog(
    title: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    initial: String = ""
) {
    var name by remember { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .width(320.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(PrTheme.BgPanel)
                .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(8.dp))
                .padding(16.dp)
        ) {
            Text(title, color = PrTheme.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(PrTheme.BgInput)
                    .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                BasicTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    textStyle = TextStyle(color = PrTheme.TextPrimary, fontSize = 12.sp),
                    cursorBrush = SolidColor(PrTheme.BlueBright),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                PrCompactButton("Cancel", onClick = onDismiss)
                PrCompactButton(confirmLabel, accent = true, onClick = { onConfirm(name) })
            }
        }
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .width(300.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(PrTheme.BgPanel)
                .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(8.dp))
                .padding(16.dp)
        ) {
            Text(title, color = PrTheme.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(message, color = PrTheme.TextMuted, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                PrCompactButton("Cancel", onClick = onDismiss)
                PrCompactButton(confirmLabel, danger = true, onClick = onConfirm)
            }
        }
    }
}
