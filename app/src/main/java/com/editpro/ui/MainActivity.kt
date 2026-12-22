package com.editpro.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.editpro.viewmodel.EditorViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val vm: EditorViewModel = viewModel()
            val state by vm.ui.collectAsState()
            var inEditor by remember { mutableStateOf(false) }
            var projectVersion by remember { mutableStateOf(0) }

            val picker = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenMultipleDocuments()
            ) { uris -> if (uris.isNotEmpty()) vm.importMedia(uris) }

            if (inEditor) {
                EditorScreen(
                    vm = vm,
                    state = state,
                    onBack = {
                        vm.saveProject()
                        inEditor = false
                        projectVersion++
                    },
                    onImport = { picker.launch(arrayOf("video/*", "audio/*", "image/*")) }
                )
            } else {
                HomeScreen(
                    projects = remember(projectVersion) { vm.listProjects() },
                    onOpen = { name ->
                        vm.loadProject(name)
                        inEditor = true
                    },
                    onNew = {
                        vm.newProject()
                        inEditor = true
                    },
                    onDelete = { name ->
                        vm.deleteProject(name)
                        projectVersion++
                    }
                )
            }
        }
    }
}
