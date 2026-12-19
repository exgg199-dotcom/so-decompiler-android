package com.sodecompiler.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sodecompiler.app.model.ApkSoEntry
import com.sodecompiler.app.model.JobRecord
import com.sodecompiler.app.model.formatBytes
import com.sodecompiler.app.ui.theme.AppColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    state: MainUiState,
    snackbarHostState: SnackbarHostState,
    onPickFile: () -> Unit,
    onSelectTool: (String) -> Unit,
    onTimeoutChange: (Int) -> Unit,
    onAngrMaxChange: (Int) -> Unit,
    onSubmit: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenJob: (String) -> Unit,
    onCancelJob: (String) -> Unit,
    onDeleteJob: (String) -> Unit,
    onDismissApkPicker: () -> Unit,
    onChooseApkSo: (ApkSoEntry) -> Unit,
) {
    var showAdvanced by remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("SO Decompiler", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Ghidra & angr Worker İstemcisi",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.TextMuted,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AppColors.Background),
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Yenile")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Ayarlar")
                    }
                },
            )
        },
        containerColor = AppColors.Background,
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                ServerStatusCard(state = state, onOpenSettings = onOpenSettings)
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
                    border = BorderStroke(1.dp, AppColors.Border),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Yeni Analiz", style = MaterialTheme.typography.titleMedium)

                        Surface(
                            color = AppColors.SurfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, AppColors.Border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !state.isPreparingFile && !state.isUploading, onClick = onPickFile),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Default.FolderOpen,
                                    contentDescription = null,
                                    tint = AppColors.Primary,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = when {
                                            state.isPreparingFile -> "Dosya hazırlanıyor..."
                                            state.selectedFile != null -> state.selectedSourceLabel
                                            else -> ".so veya .apk dosyası seç"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val subtitle = state.selectedFile?.let { formatBytes(it.length()) }
                                        ?: "APK seçersen içindeki tüm .so kütüphaneleri listelenir"
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AppColors.TextMuted,
                                    )
                                }
                                if (state.isPreparingFile) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                }
                            }
                        }

                        Text("Motor", style = MaterialTheme.typography.labelMedium, color = AppColors.TextMuted)
                        val engines = state.health?.engines
                        val tools = listOf(
                            Triple("ghidra", "Ghidra", engines?.ghidra ?: true),
                            Triple("angr", "angr", engines?.angr ?: true),
                            Triple("both", "İkisi", (engines?.ghidra ?: true) && (engines?.angr ?: true)),
                            Triple("elf_only", "Sadece ELF", true),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            tools.forEach { (id, label, available) ->
                                FilterChip(
                                    selected = state.selectedTool == id,
                                    onClick = { onSelectTool(id) },
                                    label = { Text(label) },
                                    enabled = !state.isUploading && (state.health == null || available),
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showAdvanced = !showAdvanced }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Gelişmiş Ayarlar",
                                style = MaterialTheme.typography.labelMedium,
                                color = AppColors.TextMuted,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = AppColors.TextMuted,
                            )
                        }

                        if (showAdvanced) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                var timeoutText by remember(state.timeoutSec) { mutableStateOf(state.timeoutSec.toString()) }
                                var maxFnText by remember(state.angrMaxFunctions) { mutableStateOf(state.angrMaxFunctions.toString()) }
                                OutlinedTextField(
                                    value = timeoutText,
                                    onValueChange = {
                                        timeoutText = it.filter(Char::isDigit)
                                        timeoutText.toIntOrNull()?.let(onTimeoutChange)
                                    },
                                    label = { Text("Zaman aşımı (sn)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = maxFnText,
                                    onValueChange = {
                                        maxFnText = it.filter(Char::isDigit)
                                        maxFnText.toIntOrNull()?.let(onAngrMaxChange)
                                    },
                                    label = { Text("angr maks. fonk.") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Text(
                                "angr maks. fonksiyon için 0 yazarsan tüm fonksiyonlar işlenir (büyük dosyalarda uzun sürebilir).",
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.TextMuted,
                            )
                        }

                        if (state.isUploading) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                LinearProgressIndicator(
                                    progress = { state.uploadProgress },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    "Yükleniyor: ${(state.uploadProgress * 100).toInt()}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AppColors.TextMuted,
                                )
                            }
                        }

                        Button(
                            onClick = onSubmit,
                            enabled = state.selectedFile != null && !state.isUploading && !state.isPreparingFile,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Decompile Et", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Son İşler (${state.jobs.size})",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.isLoadingJobs) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                }
            }

            if (state.jobs.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
                        border = BorderStroke(1.dp, AppColors.Border),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            text = if (state.health == null) {
                                if (state.config.isGitHubMode) {
                                    "GitHub Actions bağlı değil. Sağ üstten Ayarlar'a girip GitHub Token (PAT) ekleyin."
                                } else {
                                    "Sunucu bağlı değil. Sağ üstten Ayarlar'a girip Docker backend adresini yazın."
                                }
                            } else {
                                "Henüz analiz işi yok."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = AppColors.TextMuted,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(state.jobs, key = { it.id }) { job ->
                    JobHistoryCard(
                        job = job,
                        onClick = { onOpenJob(job.id) },
                        onCancel = { onCancelJob(job.id) },
                        onDelete = { onDeleteJob(job.id) },
                    )
                }
            }
        }
    }

    state.pendingApk?.let { pending ->
        ApkSoPickerDialog(
            pending = pending,
            onDismiss = onDismissApkPicker,
            onChoose = onChooseApkSo,
        )
    }
}

@Composable
private fun ServerStatusCard(state: MainUiState, onOpenSettings: () -> Unit) {
    val connected = state.health != null
    val dotColor = when {
        state.isCheckingHealth -> AppColors.Warning
        connected -> AppColors.Success
        else -> AppColors.Error
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
        border = BorderStroke(1.dp, if (connected) AppColors.Border else AppColors.Error.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (state.config.isGitHubMode) {
                    "GitHub Actions · ${state.config.githubRepo}"
                } else {
                    state.config.serverUrl
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
                val desc = when {
                    state.isCheckingHealth -> "Sunucu kontrol ediliyor..."
                    state.health != null -> {
                        val e = state.health.engines
                        val ready = listOfNotNull(
                            if (e.ghidra) "Ghidra" else null,
                            if (e.angr) "angr" else null,
                            "ELF",
                        ).joinToString(" · ")
                        "Bağlı ($ready) — Aktif: ${state.health.jobs.running}, Kuyruk: ${state.health.jobs.queued}"
                    }
                    else -> state.healthError ?: "Bağlantı yok"
                }
                Text(desc, style = MaterialTheme.typography.bodySmall, color = AppColors.TextMuted, maxLines = 2)
            }
            if (!connected) {
                OutlinedButton(onClick = onOpenSettings, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                    Text("Ayarla", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun JobHistoryCard(
    job: JobRecord,
    onClick: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
        border = BorderStroke(1.dp, AppColors.Border),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = job.filename,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusBadge(job.status)
                    Text(
                        text = buildString {
                            append(toolLabel(job.tool))
                            append(" · ")
                            append(formatBytes(job.fileSize))
                            job.durationSec?.let { append(" · %.1fs".format(it)) }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextMuted,
                    )
                }
                if (job.isActive && job.message.isNotBlank()) {
                    Text(job.message, style = MaterialTheme.typography.bodySmall, color = AppColors.Primary)
                }
            }
            if (job.isActive) {
                IconButton(onClick = onCancel) {
                    Icon(Icons.Default.Close, contentDescription = "İptal Et", tint = AppColors.Warning)
                }
            } else {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Sil", tint = AppColors.TextMuted)
                }
            }
        }
    }
}

@Composable
fun StatusBadge(status: String) {
    val (bg, fg, label) = when (status) {
        "completed" -> Triple(AppColors.Success.copy(alpha = 0.16f), AppColors.Success, "Tamamlandı")
        "running" -> Triple(AppColors.Primary.copy(alpha = 0.16f), AppColors.Primary, "Çalışıyor")
        "queued" -> Triple(AppColors.Warning.copy(alpha = 0.16f), AppColors.Warning, "Kuyrukta")
        "cancelled" -> Triple(AppColors.TextMuted.copy(alpha = 0.18f), AppColors.TextMuted, "İptal")
        "failed" -> Triple(AppColors.Error.copy(alpha = 0.16f), AppColors.Error, "Hata")
        else -> Triple(AppColors.TextMuted.copy(alpha = 0.18f), Color.White, status)
    }
    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

fun toolLabel(tool: String): String = when (tool) {
    "ghidra" -> "Ghidra"
    "angr" -> "angr"
    "both" -> "Ghidra + angr"
    "elf_only" -> "Sadece ELF"
    else -> tool
}

@Composable
private fun ApkSoPickerDialog(
    pending: PendingApkSelection,
    onDismiss: () -> Unit,
    onChoose: (ApkSoEntry) -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    val filtered = remember(pending.entries, filter) {
        val q = filter.trim().lowercase()
        if (q.isEmpty()) pending.entries
        else pending.entries.filter { it.fileName.lowercase().contains(q) || it.abi.lowercase().contains(q) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(".so Kütüphanesi Seç")
                Text(
                    "${pending.apkName} (${pending.entries.size} dosya)",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextMuted,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    placeholder = { Text("Ara (örn. arm64, main)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(filtered, key = { it.zipPath }) { entry ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onChoose(entry) }
                                .padding(vertical = 8.dp),
                        ) {
                            Text(entry.fileName, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${entry.abi} · ${if (entry.size >= 0) formatBytes(entry.size) else "boyut bilinmiyor"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.TextMuted,
                            )
                        }
                        HorizontalDivider(color = AppColors.Border)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Kapat") }
        },
    )
}
