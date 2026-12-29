package com.editpro.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.editpro.ai.AiBackendService
import com.editpro.ai.AiPrefs
import com.editpro.ai.LocalAi
import com.editpro.viewmodel.EditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var pendingBridgeUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableHighRefreshRate()
        captureBridgeIntent(intent)
        startLocalAi()
        setContent {
            val vm: EditorViewModel = viewModel()
            val state by vm.ui.collectAsState()
            var inEditor by remember { mutableStateOf(false) }
            var projectVersion by remember { mutableStateOf(0) }
            var pendingImportBin by remember { mutableStateOf<String?>(null) }

            LaunchedEffect(pendingBridgeUri) {
                pendingBridgeUri?.let { uri ->
                    vm.importAssetFromUri(uri)
                    pendingBridgeUri = null
                }
            }

            // Android 8/9: saving the exported video to Movies needs WRITE_EXTERNAL_STORAGE.
            // Android 10+ needs nothing, so only ask there.
            val storagePermission = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { }
            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                    ContextCompat.checkSelfPermission(
                        this@MainActivity, Manifest.permission.WRITE_EXTERNAL_STORAGE
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }

            val picker = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenMultipleDocuments()
            ) { uris ->
                if (uris.isNotEmpty()) {
                    vm.importMedia(uris, targetBin = pendingImportBin)
                }
                pendingImportBin = null
            }

            if (inEditor) {
                EditorScreen(
                    vm = vm,
                    state = state,
                    onBack = {
                        vm.saveProject()
                        inEditor = false
                        projectVersion++
                    },
                    onImport = {
                        pendingImportBin = null
                        picker.launch(arrayOf("video/*", "audio/*", "image/*"))
                    },
                    onImportToBin = { bin ->
                        pendingImportBin = bin
                        val mime = if (bin == "Voiceovers" || bin == "SFX") {
                            arrayOf("audio/*")
                        } else {
                            arrayOf("video/*", "audio/*", "image/*")
                        }
                        picker.launch(mime)
                    }
                )
            } else {
                HomeScreen(
                    projects = remember(projectVersion, state.thumbnailVersion) { vm.listProjects() },
                    thumbnails = remember(projectVersion, state.thumbnailVersion) { vm.projectThumbnails() },
                    toast = state.toast,
                    onOpen = { name ->
                        vm.loadProject(name)
                        inEditor = true
                    },
                    onNew = { name ->
                        vm.newProject(name)
                        inEditor = true
                    },
                    onDelete = { name ->
                        vm.deleteProject(name)
                        projectVersion++
                    },
                    onRename = { oldName, newName ->
                        vm.renameProject(oldName, newName)
                        projectVersion++
                    },
                    onDuplicate = { name ->
                        vm.duplicateProject(name)
                        projectVersion++
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureBridgeIntent(intent)
    }

    private fun captureBridgeIntent(intent: Intent?) {
        if (intent?.action != "com.editpro.action.IMPORT_ASSET") return
        val candidate: Uri? = intent.data
            ?: extractExtraStreamUri(intent)
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        val scheme = candidate?.scheme?.lowercase()
        if (candidate != null && (scheme == "content" || scheme == "file")) {
            pendingBridgeUri = candidate
        }
    }

    private fun extractExtraStreamUri(intent: Intent): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }

    private fun enableHighRefreshRate() {
        window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            } ?: return
            val current = activeDisplay.mode
            val best = activeDisplay.supportedModes
                .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
                .maxByOrNull { it.refreshRate }
                ?: activeDisplay.supportedModes.maxByOrNull { it.refreshRate }
            if (best != null && best.refreshRate > current.refreshRate) {
                window.attributes = window.attributes.apply {
                    preferredDisplayModeId = best.modeId
                }
            }
        }
    }

    /** Local AI runs inside the app: auto-load downloaded models on launch and unload on task removal. */
    private fun startLocalAi() {
        if (!AiPrefs.isEnabled(this)) {
            LocalAi.refreshInventory(this)
            return
        }
        runCatching { startService(Intent(this, AiBackendService::class.java)) }
        LocalAi.refreshInventory(this)
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { LocalAi.start(applicationContext) }
        }
    }
}
