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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.editpro.ai.AiModelEntry
import com.editpro.ai.AiModelStore
import com.editpro.ai.AiModels
import com.editpro.ai.AiRuntimeStatus
import com.editpro.ai.AiStatusSnapshot
import com.editpro.ai.AiTask
import com.editpro.ai.LocalAi
import com.editpro.ai.ModelSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Compact dark Spectrum mini browser for discovering and installing compatible on-device AI
 * models directly from Hugging Face and GitHub Releases into app-private storage.
 */
@Composable
fun AiModelBrowserDialog(
    initialTask: AiTask,
    aiStatus: AiStatusSnapshot,
    onSelectInstalled: (AiTask, String) -> Unit,
    onDeleteInstalled: (AiTask, String) -> Unit,
    onModelDownloaded: (AiTask, String) -> Unit,
    onImportModel: ((AiTask) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()

    var selectedTask by remember { mutableStateOf(initialTask) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AiModelEntry>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var searchNote by remember { mutableStateOf<String?>(null) }
    val downloadingProgress = remember { mutableStateMapOf<String, Float>() }
    var downloadError by remember { mutableStateOf<String?>(null) }

    fun runSearch(task: AiTask, q: String) {
        scope.launch {
            isSearching = true
            searchNote = null
            val list = withContext(Dispatchers.IO) { AiModelStore.searchModels(task, q) }
            results = list
            isSearching = false
            if (list.isEmpty()) searchNote = "No compatible models found for ${task.label}."
        }
    }

    LaunchedEffect(selectedTask) {
        runSearch(selectedTask, query)
    }

    val dotColor = when (aiStatus.state) {
        AiRuntimeStatus.READY -> Color(0xFF22C55E)
        AiRuntimeStatus.LOADING -> Color(0xFFFACC15)
        AiRuntimeStatus.OFF -> Color(0xFFEF4444)
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(PrTheme.BgPanel)
                .border(PrTheme.Hairline, PrTheme.BorderStrong, RoundedCornerShape(8.dp))
                .padding(12.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                Text(
                    "Local AI Models",
                    color = PrTheme.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${aiStatus.totalInstalled} installed",
                    color = PrTheme.TextDim,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace
                )
                if (onImportModel != null) {
                    PrCompactButton("Import", onClick = { onImportModel(selectedTask) })
                }
                PrCompactButton("Close", onClick = onDismiss)
            }

            // Task filter chips
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().horizontalWheelScroll(rememberScrollState())
            ) {
                AiTask.entries.forEach { task ->
                    val active = task == selectedTask
                    val hasModel = aiStatus.hasModelFor(task)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (active) PrTheme.BlueSoft else PrTheme.BgControl)
                            .border(
                                PrTheme.Hairline,
                                if (active) PrTheme.BlueBright else PrTheme.BorderHairline,
                                RoundedCornerShape(4.dp)
                            )
                            .clickable { selectedTask = task }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Box(
                            Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(if (hasModel) Color(0xFF22C55E) else PrTheme.TextDim)
                        )
                        Text(
                            task.shortLabel,
                            color = if (active) PrTheme.BlueTimecode else PrTheme.TextSecondary,
                            fontSize = 9.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }

            // Search bar (queries curated + Hugging Face + GitHub)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .height(26.dp)
                        .clip(RoundedCornerShape(PrTheme.RadiusControl))
                        .background(PrTheme.BgInput)
                        .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(PrTheme.RadiusControl))
                        .padding(horizontal = 7.dp)
                ) {
                    PrGlyph(PrIcon.SEARCH, tint = PrTheme.TextMuted, size = 10.dp)
                    Spacer(Modifier.width(5.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text(
                                "Search Hugging Face & GitHub…",
                                color = PrTheme.TextDim,
                                fontSize = 9.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = PrTheme.TextPrimary, fontSize = 10.sp),
                            cursorBrush = SolidColor(PrTheme.BlueBright),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                PrCompactButton("Scan", accent = true, onClick = { runSearch(selectedTask, query) })
            }

            // Installed models for this task
            val installedForTask = aiStatus.installedByTask[selectedTask].orEmpty()
            val activeFileName = aiStatus.activeModelName(selectedTask)
            if (installedForTask.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .background(PrTheme.BgPanelDeep)
                        .border(PrTheme.Hairline, PrTheme.BorderHairline, RoundedCornerShape(4.dp))
                        .padding(6.dp)
                ) {
                    Text(
                        "INSTALLED · ${selectedTask.label.uppercase()}",
                        color = PrTheme.TextDim,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                    installedForTask.forEach { inst ->
                        val isActive = inst.fileName == activeFileName
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (isActive) Color(0xFF22C55E) else PrTheme.TextDim)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    inst.fileName,
                                    color = PrTheme.TextPrimary,
                                    fontSize = 9.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    AiModels.formatModelSize(inst.sizeBytes),
                                    color = PrTheme.TextDim,
                                    fontSize = 8.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            if (isActive) {
                                Text(
                                    "Active",
                                    color = Color(0xFF22C55E),
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            } else {
                                PrCompactButton("Use", onClick = { onSelectInstalled(selectedTask, inst.fileName) })
                            }
                            PrIconTap(PrIcon.TRASH, tint = PrTheme.TextMuted, size = 10.dp) {
                                onDeleteInstalled(selectedTask, inst.fileName)
                            }
                        }
                    }
                }
            }

            if (isSearching) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = PrTheme.BlueBright,
                    trackColor = PrTheme.BgControl
                )
            }
            if (downloadError != null) {
                Text(downloadError!!, color = PrTheme.Warning, fontSize = 9.sp, maxLines = 2)
            }
            if (searchNote != null && !isSearching) {
                Text(searchNote!!, color = PrTheme.TextMuted, fontSize = 9.5.sp)
            }

            // Results list
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)
            ) {
                items(results, key = { it.id }) { entry ->
                    val safeName = AiModels.safeModelFileName(entry.fileName)
                    val isInstalled = installedForTask.any { it.fileName == safeName }
                    val isActive = activeFileName == safeName && isInstalled
                    val progress = downloadingProgress[entry.id]

                    Column(
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(PrTheme.BgPanelDeep)
                            .border(
                                PrTheme.Hairline,
                                if (isActive) Color(0xFF22C55E).copy(alpha = 0.5f) else PrTheme.BorderHairline,
                                RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        entry.name,
                                        color = PrTheme.TextPrimary,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    val badgeColor = when (entry.source) {
                                        ModelSource.CURATED -> PrTheme.BlueTimecode
                                        ModelSource.HUGGING_FACE -> Color(0xFFF59E0B)
                                        ModelSource.GITHUB -> PrTheme.TextSecondary
                                    }
                                    Text(
                                        entry.source.badge,
                                        color = badgeColor,
                                        fontSize = 7.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    "${entry.repo} · ${AiModels.formatModelSize(entry.sizeBytes)}",
                                    color = PrTheme.TextMuted,
                                    fontSize = 8.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (entry.note.isNotBlank()) {
                                    Text(
                                        entry.note,
                                        color = PrTheme.TextDim,
                                        fontSize = 8.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            when {
                                progress != null -> {
                                    Text(
                                        "${(progress * 100).toInt()}%",
                                        color = PrTheme.BlueTimecode,
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                isActive -> {
                                    Text(
                                        "Active",
                                        color = Color(0xFF22C55E),
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                isInstalled -> {
                                    PrCompactButton("Use", onClick = { onSelectInstalled(entry.task, safeName) })
                                }
                                else -> {
                                    PrCompactButton("Get", accent = true, onClick = {
                                        downloadError = null
                                        downloadingProgress[entry.id] = 0f
                                        scope.launch {
                                            val dl = withContext(Dispatchers.IO) {
                                                AiModelStore.downloadModel(context, entry) { p ->
                                                    scope.launch { downloadingProgress[entry.id] = p }
                                                }
                                            }
                                            downloadingProgress.remove(entry.id)
                                            dl.onSuccess { file ->
                                                withContext(Dispatchers.IO) {
                                                    LocalAi.reloadTask(context, entry.task)
                                                }
                                                onModelDownloaded(entry.task, file.name)
                                            }.onFailure { err ->
                                                downloadError = err.message ?: "Download failed"
                                            }
                                        }
                                    })
                                }
                            }
                        }
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(2.dp),
                                color = PrTheme.BlueBright,
                                trackColor = PrTheme.BgControl
                            )
                        }
                    }
                }
            }
        }
    }
}
