package com.sodecompiler.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sodecompiler.app.ui.HomeScreen
import com.sodecompiler.app.ui.JobDetailScreen
import com.sodecompiler.app.ui.MainViewModel
import com.sodecompiler.app.ui.SettingsDialog
import com.sodecompiler.app.ui.theme.SoDecompilerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SoDecompilerTheme {
                val vm: MainViewModel = viewModel()
                val state by vm.ui.collectAsState()
                val snackbarHostState = remember { SnackbarHostState() }

                val openDocLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) vm.onFilePicked(uri)
                }

                val createDocLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("*/*"),
                ) { uri ->
                    if (uri != null) {
                        vm.exportArtifactToUri(uri)
                    } else {
                        vm.setPendingExportArtifact(null)
                    }
                }

                LaunchedEffect(state.snackbarMessage) {
                    val msg = state.snackbarMessage
                    if (msg != null) {
                        snackbarHostState.showSnackbar(msg)
                        vm.clearSnackbar()
                    }
                }

                if (state.activeJobId != null) {
                    BackHandler { vm.closeJobDetail() }
                    JobDetailScreen(
                        state = state,
                        snackbarHostState = snackbarHostState,
                        onBack = vm::closeJobDetail,
                        onSelectTab = vm::selectDetailTab,
                        onCancel = { vm.cancelJob(state.activeJobId!!) },
                        onLoadCode = vm::loadCodeArtifact,
                        onJumpToFunction = vm::jumpToFunction,
                        onSearchQueryChange = vm::updateSearchQuery,
                        onRunSearch = { vm.runCodeSearch() },
                        onClearSearch = vm::clearSearch,
                        onRequestExport = { artifactName ->
                            vm.setPendingExportArtifact(artifactName)
                            val prefix = state.activeJob?.filename?.substringBeforeLast('.') ?: "output"
                            createDocLauncher.launch("${prefix}_${artifactName}")
                        },
                        onNotify = vm::showMessage,
                    )
                } else {
                    HomeScreen(
                        state = state,
                        snackbarHostState = snackbarHostState,
                        onPickFile = { openDocLauncher.launch(arrayOf("*/*")) },
                        onSelectTool = vm::selectTool,
                        onTimeoutChange = vm::updateTimeout,
                        onAngrMaxChange = vm::updateAngrMaxFunctions,
                        onSubmit = vm::submitSelectedFile,
                        onRefresh = vm::refreshAll,
                        onOpenSettings = { vm.openSettings(true) },
                        onOpenJob = vm::openJob,
                        onCancelJob = vm::cancelJob,
                        onDeleteJob = vm::deleteJob,
                        onDismissApkPicker = vm::dismissApkPicker,
                        onChooseApkSo = vm::onApkSoChosen,
                    )
                }

                if (state.showSettings) {
                    SettingsDialog(
                        config = state.config,
                        onDismiss = { vm.openSettings(false) },
                        onTest = vm::testConnection,
                        onSave = vm::saveSettings,
                    )
                }
            }
        }
    }
}
