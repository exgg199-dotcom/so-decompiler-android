package com.sodecompiler.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sodecompiler.app.data.ApiClient
import com.sodecompiler.app.data.ApkExtractor
import com.sodecompiler.app.data.GitHubActionsClient
import com.sodecompiler.app.data.SettingsStore
import com.sodecompiler.app.model.ApkSoEntry
import com.sodecompiler.app.model.ElfMetadata
import com.sodecompiler.app.model.HealthResponse
import com.sodecompiler.app.model.JobRecord
import com.sodecompiler.app.model.SearchMatch
import com.sodecompiler.app.model.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class PendingApkSelection(
    val apkUri: Uri,
    val apkName: String,
    val entries: List<ApkSoEntry>,
)

data class CodeViewerState(
    val artifactName: String = "",
    val startLine: Int = 1,
    val endLine: Int = 0,
    val totalLines: Int = 0,
    val content: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    val highlightLine: Int? = null,
    val searchQuery: String = "",
    val searchMatches: List<SearchMatch> = emptyList(),
    val isSearching: Boolean = false,
)

data class MainUiState(
    val config: ServerConfig = ServerConfig(),
    val health: HealthResponse? = null,
    val healthError: String? = null,
    val isCheckingHealth: Boolean = false,
    val showSettings: Boolean = false,

    val selectedFile: File? = null,
    val selectedSourceLabel: String = "",
    val isPreparingFile: Boolean = false,
    val pendingApk: PendingApkSelection? = null,

    val selectedTool: String = "ghidra",
    val timeoutSec: Int = 600,
    val angrMaxFunctions: Int = 200,
    val isUploading: Boolean = false,
    val uploadProgress: Float = 0f,

    val jobs: List<JobRecord> = emptyList(),
    val isLoadingJobs: Boolean = false,

    val activeJobId: String? = null,
    val activeJob: JobRecord? = null,
    val activeMetadata: ElfMetadata? = null,
    val detailTab: Int = 0,
    val codeViewer: CodeViewerState = CodeViewerState(),
    val pendingExportArtifact: String? = null,

    val snackbarMessage: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsStore = SettingsStore(application)
    private val serverApi = ApiClient()
    private val ghApi = GitHubActionsClient()

    private val _ui = MutableStateFlow(MainUiState())
    val ui: StateFlow<MainUiState> = _ui.asStateFlow()

    private var pollJob: Job? = null
    private var initialLoaded = false

    companion object {
        const val PAGE_SIZE = 300
    }

    init {
        viewModelScope.launch {
            settingsStore.configFlow.collect { cfg ->
                _ui.update {
                    it.copy(
                        config = cfg,
                        selectedTool = if (!initialLoaded) cfg.defaultTool else it.selectedTool,
                        timeoutSec = if (!initialLoaded) cfg.timeoutSec else it.timeoutSec,
                        angrMaxFunctions = if (!initialLoaded) cfg.angrMaxFunctions else it.angrMaxFunctions,
                    )
                }
                if (!initialLoaded) {
                    initialLoaded = true
                    refreshAll()
                }
            }
        }
    }

    fun clearSnackbar() {
        _ui.update { it.copy(snackbarMessage = null) }
    }

    fun showMessage(msg: String) {
        _ui.update { it.copy(snackbarMessage = msg) }
    }

    fun openSettings(open: Boolean) {
        _ui.update { it.copy(showSettings = open) }
    }

    fun saveSettings(updated: ServerConfig) {
        viewModelScope.launch {
            val cleaned = updated.copy(
                githubRepo = updated.githubRepo.trim().trim('/'),
                githubToken = updated.githubToken.trim(),
                serverUrl = updated.serverUrl.trim().trimEnd('/'),
                apiKey = updated.apiKey.trim(),
            )
            settingsStore.save(cleaned)
            _ui.update { it.copy(config = cleaned, showSettings = false) }
            refreshAll()
        }
    }

    fun testConnection(candidate: ServerConfig, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val res = runCatching {
                if (candidate.isGitHubMode) {
                    ghApi.health(candidate.githubRepo, candidate.githubToken)
                } else {
                    serverApi.health(candidate.serverUrl, candidate.apiKey)
                }
            }
            res.onSuccess { h ->
                val engines = buildList {
                    if (h.engines.ghidra) add("Ghidra")
                    if (h.engines.angr) add("angr")
                    add("ELF")
                }.joinToString(", ")
                onResult("Bağlantı başarılı (${h.version}) — Motorlar: $engines")
            }.onFailure { e ->
                onResult("Bağlantı hatası: ${e.message}")
            }
        }
    }

    fun refreshAll() {
        val cfg = _ui.value.config
        viewModelScope.launch {
            _ui.update { it.copy(isCheckingHealth = true, isLoadingJobs = true) }
            val hRes = runCatching {
                if (cfg.isGitHubMode) {
                    ghApi.health(cfg.githubRepo, cfg.githubToken)
                } else {
                    serverApi.health(cfg.serverUrl, cfg.apiKey)
                }
            }
            hRes.onSuccess { h ->
                _ui.update { it.copy(health = h, healthError = null, isCheckingHealth = false) }
            }.onFailure { e ->
                _ui.update {
                    it.copy(
                        health = null,
                        healthError = e.message ?: "Bağlantı kurulamadı",
                        isCheckingHealth = false,
                    )
                }
            }

            val jRes = runCatching {
                if (cfg.isGitHubMode) {
                    ghApi.listJobs(cfg.githubRepo, cfg.githubToken)
                } else {
                    serverApi.listJobs(cfg.serverUrl, cfg.apiKey)
                }
            }
            jRes.onSuccess { list ->
                _ui.update { it.copy(jobs = list, isLoadingJobs = false) }
            }.onFailure {
                _ui.update { it.copy(jobs = emptyList(), isLoadingJobs = false) }
            }
        }
    }

    fun selectTool(tool: String) {
        _ui.update { it.copy(selectedTool = tool) }
    }

    fun updateTimeout(sec: Int) {
        _ui.update { it.copy(timeoutSec = sec.coerceIn(15, 3600)) }
    }

    fun updateAngrMaxFunctions(maxFn: Int) {
        _ui.update { it.copy(angrMaxFunctions = maxFn.coerceIn(0, 5000)) }
    }

    fun onFilePicked(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _ui.update { it.copy(isPreparingFile = true) }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val name = ApkExtractor.getDisplayName(ctx, uri)
                    if (name.lowercase().endsWith(".apk")) {
                        val entries = ApkExtractor.listSoEntries(ctx, uri)
                        if (entries.isEmpty()) error("APK içinde hiç .so kütüphanesi bulunamadı.")
                        PendingApkSelection(uri, name, entries)
                    } else {
                        val file = ApkExtractor.copyUriToCache(ctx, uri, name)
                        Pair(file, name)
                    }
                }
            }
            result.onSuccess { payload ->
                when (payload) {
                    is PendingApkSelection -> _ui.update {
                        it.copy(isPreparingFile = false, pendingApk = payload)
                    }
                    is Pair<*, *> -> {
                        val file = payload.first as File
                        val label = payload.second as String
                        _ui.update {
                            it.copy(
                                isPreparingFile = false,
                                selectedFile = file,
                                selectedSourceLabel = label,
                            )
                        }
                    }
                }
            }.onFailure { e ->
                _ui.update { it.copy(isPreparingFile = false, snackbarMessage = e.message ?: "Dosya hazırlanamadı") }
            }
        }
    }

    fun dismissApkPicker() {
        _ui.update { it.copy(pendingApk = null) }
    }

    fun onApkSoChosen(entry: ApkSoEntry) {
        val pending = _ui.value.pendingApk ?: return
        val ctx = getApplication<Application>()
        _ui.update { it.copy(pendingApk = null, isPreparingFile = true) }
        viewModelScope.launch {
            val res = runCatching {
                withContext(Dispatchers.IO) {
                    ApkExtractor.extractSoToCache(ctx, pending.apkUri, entry)
                }
            }
            res.onSuccess { file ->
                _ui.update {
                    it.copy(
                        isPreparingFile = false,
                        selectedFile = file,
                        selectedSourceLabel = "${pending.apkName} → ${entry.abi}/${entry.fileName}",
                    )
                }
            }.onFailure { e ->
                _ui.update { it.copy(isPreparingFile = false, snackbarMessage = e.message ?: ".so çıkarılamadı") }
            }
        }
    }

    fun submitSelectedFile() {
        val state = _ui.value
        val file = state.selectedFile
        if (file == null || !file.exists()) {
            showMessage("Önce bir .so veya .apk dosyası seçin.")
            return
        }
        val cfg = state.config
        viewModelScope.launch {
            _ui.update { it.copy(isUploading = true, uploadProgress = 0f) }
            val res = runCatching {
                if (cfg.isGitHubMode) {
                    ghApi.submitJob(
                        rawRepo = cfg.githubRepo,
                        rawToken = cfg.githubToken,
                        file = file,
                        tool = state.selectedTool,
                        timeoutSec = state.timeoutSec,
                        angrMaxFunctions = state.angrMaxFunctions,
                    ) { progress ->
                        _ui.update { it.copy(uploadProgress = progress) }
                    }
                } else {
                    serverApi.submitJob(
                        serverUrl = cfg.serverUrl,
                        apiKey = cfg.apiKey,
                        file = file,
                        tool = state.selectedTool,
                        timeoutSec = state.timeoutSec,
                        angrMaxFunctions = state.angrMaxFunctions,
                    ) { progress ->
                        _ui.update { it.copy(uploadProgress = progress) }
                    }
                }
            }
            res.onSuccess { job ->
                settingsStore.save(
                    cfg.copy(
                        defaultTool = state.selectedTool,
                        timeoutSec = state.timeoutSec,
                        angrMaxFunctions = state.angrMaxFunctions,
                    )
                )
                _ui.update {
                    it.copy(
                        isUploading = false,
                        uploadProgress = 0f,
                        jobs = listOf(job) + it.jobs.filterNot { j -> j.id == job.id },
                    )
                }
                openJob(job.id)
            }.onFailure { e ->
                _ui.update {
                    it.copy(
                        isUploading = false,
                        uploadProgress = 0f,
                        snackbarMessage = e.message ?: "Gönderim başarısız",
                    )
                }
            }
        }
    }

    fun openJob(jobId: String) {
        pollJob?.cancel()
        _ui.update {
            it.copy(
                activeJobId = jobId,
                activeJob = it.jobs.firstOrNull { j -> j.id == jobId },
                activeMetadata = null,
                detailTab = 0,
                codeViewer = CodeViewerState(),
            )
        }
        startPolling(jobId)
    }

    fun closeJobDetail() {
        pollJob?.cancel()
        pollJob = null
        _ui.update { it.copy(activeJobId = null, activeJob = null, activeMetadata = null) }
        refreshAll()
    }

    private fun startPolling(jobId: String) {
        pollJob?.cancel()
        val ctx = getApplication<Application>()
        pollJob = viewModelScope.launch {
            var metadataFetchedFinal = false
            while (isActive && _ui.value.activeJobId == jobId) {
                val cfg = _ui.value.config
                val jobRes = runCatching {
                    if (cfg.isGitHubMode) {
                        ghApi.getJob(cfg.githubRepo, cfg.githubToken, jobId)
                    } else {
                        serverApi.getJob(cfg.serverUrl, cfg.apiKey, jobId)
                    }
                }
                val job = jobRes.getOrNull()
                if (job != null) {
                    _ui.update { st ->
                        st.copy(
                            activeJob = job,
                            jobs = st.jobs.map { if (it.id == job.id) job else it },
                        )
                    }
                    val hasMeta = job.artifacts.any { it.name == "metadata.json" }
                    if (hasMeta && (_ui.value.activeMetadata == null || (!job.isActive && !metadataFetchedFinal))) {
                        runCatching {
                            if (cfg.isGitHubMode) {
                                ghApi.getMetadata(ctx, cfg.githubRepo, cfg.githubToken, jobId, forceRefresh = !job.isActive)
                            } else {
                                serverApi.getMetadata(cfg.serverUrl, cfg.apiKey, jobId)
                            }
                        }.onSuccess { meta ->
                            _ui.update { it.copy(activeMetadata = meta) }
                            if (!job.isActive) metadataFetchedFinal = true
                        }
                    }
                    if (!job.isActive) {
                        val firstCode = preferredCodeArtifact(job)
                        if (firstCode != null && _ui.value.codeViewer.artifactName.isEmpty()) {
                            loadCodeArtifact(firstCode, startLine = 1, highlightLine = null)
                        }
                        break
                    }
                }
                delay(if (cfg.isGitHubMode) 3000L else 1500L)
            }
        }
    }

    private fun preferredCodeArtifact(job: JobRecord): String? {
        val names = job.artifacts.map { it.name }
        return listOf("out_ghidra.c", "out_angr.c", "out_ghidra.h").firstOrNull { it in names }
    }

    fun selectDetailTab(tab: Int) {
        _ui.update { it.copy(detailTab = tab) }
        if (tab == 2 && _ui.value.codeViewer.artifactName.isEmpty()) {
            val job = _ui.value.activeJob ?: return
            preferredCodeArtifact(job)?.let { loadCodeArtifact(it, 1, null) }
        }
    }

    fun cancelJob(jobId: String) {
        val cfg = _ui.value.config
        viewModelScope.launch {
            runCatching {
                if (cfg.isGitHubMode) {
                    ghApi.cancelJob(cfg.githubRepo, cfg.githubToken, jobId)
                } else {
                    serverApi.cancelJob(cfg.serverUrl, cfg.apiKey, jobId)
                }
            }.onSuccess { updated ->
                _ui.update { st ->
                    st.copy(
                        activeJob = if (st.activeJob?.id == jobId) updated else st.activeJob,
                        snackbarMessage = "İptal isteği gönderildi.",
                    )
                }
            }.onFailure { e -> showMessage(e.message ?: "İptal edilemedi") }
        }
    }

    fun deleteJob(jobId: String) {
        val cfg = _ui.value.config
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            runCatching {
                if (cfg.isGitHubMode) {
                    ghApi.deleteJob(ctx, cfg.githubRepo, cfg.githubToken, jobId)
                } else {
                    serverApi.deleteJob(cfg.serverUrl, cfg.apiKey, jobId)
                }
            }.onSuccess {
                if (_ui.value.activeJobId == jobId) {
                    closeJobDetail()
                } else {
                    _ui.update { it.copy(jobs = it.jobs.filterNot { j -> j.id == jobId }) }
                }
                showMessage("İş silindi.")
            }.onFailure { e -> showMessage(e.message ?: "Silinemedi") }
        }
    }

    fun loadCodeArtifact(artifactName: String, startLine: Int, highlightLine: Int?) {
        val jobId = _ui.value.activeJobId ?: return
        val cfg = _ui.value.config
        val ctx = getApplication<Application>()
        val safeStart = startLine.coerceAtLeast(1)
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    codeViewer = it.codeViewer.copy(
                        artifactName = artifactName,
                        isLoading = true,
                        error = null,
                        highlightLine = highlightLine,
                    )
                )
            }
            val res = runCatching {
                if (cfg.isGitHubMode) {
                    ghApi.getArtifactLines(ctx, cfg.githubRepo, cfg.githubToken, jobId, artifactName, safeStart, PAGE_SIZE)
                } else {
                    serverApi.getArtifactLines(cfg.serverUrl, cfg.apiKey, jobId, artifactName, safeStart, PAGE_SIZE)
                }
            }
            res.onSuccess { page ->
                _ui.update {
                    it.copy(
                        codeViewer = it.codeViewer.copy(
                            artifactName = page.name,
                            startLine = page.startLine,
                            endLine = page.endLine,
                            totalLines = page.totalLines,
                            content = page.content,
                            isLoading = false,
                            error = null,
                            highlightLine = highlightLine,
                        )
                    )
                }
            }.onFailure { e ->
                _ui.update {
                    it.copy(
                        codeViewer = it.codeViewer.copy(
                            isLoading = false,
                            error = e.message ?: "Kod yüklenemedi",
                        )
                    )
                }
            }
        }
    }

    fun jumpToFunction(artifactName: String, line: Int, fallbackName: String) {
        _ui.update { it.copy(detailTab = 2) }
        if (line > 0) {
            val start = (line - 5).coerceAtLeast(1)
            loadCodeArtifact(artifactName, start, highlightLine = line)
        } else {
            updateSearchQuery(fallbackName)
            loadCodeArtifact(artifactName, 1, null)
            runCodeSearch(artifactNameOverride = artifactName, queryOverride = fallbackName)
        }
    }

    fun updateSearchQuery(query: String) {
        _ui.update { it.copy(codeViewer = it.codeViewer.copy(searchQuery = query)) }
    }

    fun clearSearch() {
        _ui.update {
            it.copy(codeViewer = it.codeViewer.copy(searchQuery = "", searchMatches = emptyList(), isSearching = false))
        }
    }

    fun runCodeSearch(artifactNameOverride: String? = null, queryOverride: String? = null) {
        val jobId = _ui.value.activeJobId ?: return
        val artifact = artifactNameOverride ?: _ui.value.codeViewer.artifactName
        val query = (queryOverride ?: _ui.value.codeViewer.searchQuery).trim()
        if (artifact.isEmpty() || query.isEmpty()) return
        val cfg = _ui.value.config
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _ui.update { it.copy(codeViewer = it.codeViewer.copy(isSearching = true)) }
            val res = runCatching {
                if (cfg.isGitHubMode) {
                    ghApi.searchArtifact(ctx, cfg.githubRepo, cfg.githubToken, jobId, artifact, query)
                } else {
                    serverApi.searchArtifact(cfg.serverUrl, cfg.apiKey, jobId, artifact, query)
                }
            }
            res.onSuccess { resp ->
                _ui.update {
                    it.copy(codeViewer = it.codeViewer.copy(searchMatches = resp.matches, isSearching = false))
                }
                if (resp.matches.isEmpty()) {
                    showMessage("'$query' için eşleşme bulunamadı.")
                }
            }.onFailure { e ->
                _ui.update { it.copy(codeViewer = it.codeViewer.copy(isSearching = false)) }
                showMessage(e.message ?: "Arama hatası")
            }
        }
    }

    fun setPendingExportArtifact(artifactName: String?) {
        _ui.update { it.copy(pendingExportArtifact = artifactName) }
    }

    fun exportArtifactToUri(destUri: Uri) {
        val jobId = _ui.value.activeJobId ?: return
        val artifact = _ui.value.pendingExportArtifact ?: return
        val cfg = _ui.value.config
        val ctx = getApplication<Application>()
        _ui.update { it.copy(pendingExportArtifact = null) }
        viewModelScope.launch {
            showMessage("İndiriliyor: $artifact...")
            val res = runCatching {
                if (cfg.isGitHubMode) {
                    ghApi.downloadArtifactToUri(ctx, cfg.githubRepo, cfg.githubToken, jobId, artifact, destUri)
                } else {
                    serverApi.downloadArtifactToUri(ctx, cfg.serverUrl, cfg.apiKey, jobId, artifact, destUri)
                }
            }
            res.onSuccess { showMessage("Kaydedildi: $artifact") }
                .onFailure { e -> showMessage("Kaydetme hatası: ${e.message}") }
        }
    }

    override fun onCleared() {
        super.onCleared()
        pollJob?.cancel()
    }
}
