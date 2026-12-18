package com.sodecompiler.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sodecompiler.app.model.DecompiledFunction
import com.sodecompiler.app.model.ElfMetadata
import com.sodecompiler.app.model.JobRecord
import com.sodecompiler.app.model.formatBytes
import com.sodecompiler.app.ui.theme.AppColors
import com.sodecompiler.app.ui.theme.CodeTextStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobDetailScreen(
    state: MainUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onCancel: () -> Unit,
    onLoadCode: (artifact: String, startLine: Int, highlightLine: Int?) -> Unit,
    onJumpToFunction: (artifact: String, line: Int, fallbackName: String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRunSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onRequestExport: (artifactName: String) -> Unit,
    onNotify: (String) -> Unit,
) {
    val job = state.activeJob
    val tabs = listOf("Özet", "Fonksiyonlar", "Kod", "Sembol/Metin", "Log")

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = job?.filename ?: "Yükleniyor...",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (job != null) {
                            Text(
                                text = "${toolLabel(job.tool)} · ${formatBytes(job.fileSize)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.TextMuted,
                            )
                        }
                    }
                },
                actions = {
                    if (job?.isActive == true) {
                        TextButton(onClick = onCancel) {
                            Text("İptal", color = AppColors.Warning)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AppColors.Background),
            )
        },
        containerColor = AppColors.Background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (job != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusBadge(job.status)
                    Text(
                        text = job.error ?: job.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (job.error != null) AppColors.Error else AppColors.TextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    job.durationSec?.let {
                        Text("%.1fs".format(it), style = MaterialTheme.typography.bodySmall, color = AppColors.TextMuted)
                    }
                }
                if (job.isActive) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            ScrollableTabRow(
                selectedTabIndex = state.detailTab,
                containerColor = AppColors.Surface,
                contentColor = AppColors.Primary,
                edgePadding = 12.dp,
            ) {
                tabs.forEachIndexed { idx, title ->
                    Tab(
                        selected = state.detailTab == idx,
                        onClick = { onSelectTab(idx) },
                        text = { Text(title, maxLines = 1) },
                    )
                }
            }

            when (state.detailTab) {
                0 -> SummaryTab(job = job, meta = state.activeMetadata, onRequestExport = onRequestExport)
                1 -> FunctionsTab(job = job, meta = state.activeMetadata, onJump = onJumpToFunction)
                2 -> CodeTab(
                    job = job,
                    viewer = state.codeViewer,
                    onLoadCode = onLoadCode,
                    onSearchQueryChange = onSearchQueryChange,
                    onRunSearch = onRunSearch,
                    onClearSearch = onClearSearch,
                    onRequestExport = onRequestExport,
                    onNotify = onNotify,
                )
                3 -> SymbolsAndStringsTab(meta = state.activeMetadata)
                4 -> LogTab(job = job, onNotify = onNotify)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SummaryTab(
    job: JobRecord?,
    meta: ElfMetadata?,
    onRequestExport: (String) -> Unit,
) {
    if (meta == null) {
        CenteredInfo(if (job?.isActive == true) "ELF bilgileri hazırlanıyor..." else "Metadata bulunamadı.")
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionCard("Genel ELF Bilgisi") {
                KvRow("Mimari", "${meta.arch} (${meta.bits}-bit, ${meta.endian})")
                KvRow("Tür", meta.elfType)
                KvRow("OS/ABI", meta.osAbi)
                KvRow("Entry Point", meta.entryPoint)
                if (meta.soname.isNotBlank()) KvRow("SONAME", meta.soname)
                KvRow("Stripped", if (meta.stripped) "Evet" else "Hayır")
                KvRow("Boyut", formatBytes(meta.fileSize))
                KvRow("SHA-256", meta.sha256)
                if (meta.buildId.isNotBlank()) KvRow("Build ID", meta.buildId)
            }
        }

        item {
            SectionCard("Güvenlik Bayrakları") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlagChip("PIE", meta.security.pie)
                    FlagChip("NX", meta.security.nx)
                    FlagChip("Canary", meta.security.canary)
                    FlagChip("RELRO: ${meta.security.relro}", meta.security.relro != "none")
                }
            }
        }

        if (job != null && job.artifacts.isNotEmpty()) {
            item {
                SectionCard("Üretilen Dosyalar") {
                    job.artifacts.forEach { art ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(art.name, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                                Text(formatBytes(art.size), style = MaterialTheme.typography.bodySmall, color = AppColors.TextMuted)
                            }
                            IconButton(onClick = { onRequestExport(art.name) }) {
                                Icon(Icons.Default.Download, contentDescription = "Kaydet", tint = AppColors.Primary)
                            }
                        }
                    }
                }
            }
        }

        if (meta.dependencies.isNotEmpty()) {
            item {
                SectionCard("Bağımlılıklar (DT_NEEDED — ${meta.dependencies.size})") {
                    meta.dependencies.forEach { dep ->
                        Text("• $dep", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        if (meta.sections.isNotEmpty()) {
            item {
                SectionCard("Bölümler (${meta.sections.size})") {
                    meta.sections.take(60).forEach { sec ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                        ) {
                            Text(
                                sec.name,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1.3f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                sec.address,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.TextMuted,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                formatBytes(sec.size),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.TextMuted,
                                modifier = Modifier.width(72.dp),
                            )
                            Text(
                                sec.flags,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.Secondary,
                                modifier = Modifier.width(34.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FunctionsTab(
    job: JobRecord?,
    meta: ElfMetadata?,
    onJump: (artifact: String, line: Int, fallbackName: String) -> Unit,
) {
    if (meta == null) {
        CenteredInfo("Fonksiyon verisi henüz hazır değil.")
        return
    }
    val hasGhidra = meta.ghidraFunctions.isNotEmpty()
    val hasAngr = meta.angrFunctions.isNotEmpty()
    var source by remember(hasGhidra, hasAngr) {
        mutableStateOf(
            when {
                hasGhidra -> "ghidra"
                hasAngr -> "angr"
                else -> "exports"
            }
        )
    }
    var query by remember { mutableStateOf("") }
    var hideExternal by remember { mutableStateOf(true) }

    val itemsList: List<DecompiledFunction> = remember(meta, source, query, hideExternal) {
        val base = when (source) {
            "ghidra" -> meta.ghidraFunctions
            "angr" -> meta.angrFunctions
            else -> meta.exports.filter { it.type == "STT_FUNC" }.map {
                DecompiledFunction(name = it.name, address = it.address, size = it.size)
            }
        }
        val q = query.trim().lowercase()
        base.filter { fn ->
            (!hideExternal || (!fn.isExternal && !fn.isThunk)) &&
                (q.isEmpty() || fn.name.lowercase().contains(q) || fn.address.lowercase().contains(q))
        }
    }

    val targetArtifact = when (source) {
        "ghidra" -> "out_ghidra.c"
        "angr" -> "out_angr.c"
        else -> job?.artifacts?.firstOrNull { it.name.endsWith(".c") }?.name
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hasGhidra) {
                FilterChip(selected = source == "ghidra", onClick = { source = "ghidra" }, label = { Text("Ghidra (${meta.ghidraFunctions.size})") })
            }
            if (hasAngr) {
                FilterChip(selected = source == "angr", onClick = { source = "angr" }, label = { Text("angr (${meta.angrFunctions.size})") })
            }
            FilterChip(selected = source == "exports", onClick = { source = "exports" }, label = { Text("ELF Export") })
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Fonksiyon veya adres ara...") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            FilterChip(
                selected = hideExternal,
                onClick = { hideExternal = !hideExternal },
                label = { Text("Dahili") },
            )
        }

        Text(
            "${itemsList.size} fonksiyon gösteriliyor",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextMuted,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )

        if (itemsList.isEmpty()) {
            CenteredInfo(if (job?.isActive == true) "Decompile tamamlandığında fonksiyonlar burada görünecek." else "Eşleşen fonksiyon yok.")
        } else {
            LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                items(itemsList.take(2000)) { fn ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = targetArtifact != null) {
                                if (targetArtifact != null) onJump(targetArtifact, fn.line, fn.name)
                            }
                            .padding(vertical = 8.dp),
                    ) {
                        Text(
                            fn.name,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AppColors.Primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            buildString {
                                append(fn.address)
                                append(" · ")
                                append("${fn.size} B")
                                if (fn.line > 0) append(" · satır ${fn.line}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.TextMuted,
                        )
                    }
                    HorizontalDivider(color = AppColors.Border)
                }
            }
        }
    }
}

@Composable
private fun CodeTab(
    job: JobRecord?,
    viewer: CodeViewerState,
    onLoadCode: (artifact: String, startLine: Int, highlightLine: Int?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRunSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onRequestExport: (String) -> Unit,
    onNotify: (String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val codeArtifacts = job?.artifacts?.filter { it.name.endsWith(".c") || it.name.endsWith(".h") }.orEmpty()

    if (codeArtifacts.isEmpty()) {
        CenteredInfo(if (job?.isActive == true) "Decompile işlemi devam ediyor..." else "Henüz .c veya .h çıktısı üretilmedi.")
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            codeArtifacts.forEach { art ->
                FilterChip(
                    selected = viewer.artifactName == art.name,
                    onClick = { onLoadCode(art.name, 1, null) },
                    label = { Text("${art.name} (${formatBytes(art.size)})") },
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = viewer.searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Kodda ara (sunucu tarafı)...") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onRunSearch() }),
                trailingIcon = {
                    if (viewer.searchQuery.isNotEmpty()) {
                        IconButton(onClick = onClearSearch) {
                            Icon(Icons.Default.Close, contentDescription = "Temizle")
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onRunSearch, enabled = viewer.searchQuery.isNotBlank() && !viewer.isSearching) {
                Icon(Icons.Default.Search, contentDescription = "Ara")
            }
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(viewer.content))
                    onNotify("Görünen sayfa panoya kopyalandı.")
                },
                enabled = viewer.content.isNotEmpty(),
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Kopyala")
            }
            IconButton(
                onClick = { onRequestExport(viewer.artifactName) },
                enabled = viewer.artifactName.isNotEmpty(),
            ) {
                Icon(Icons.Default.Download, contentDescription = "Kaydet")
            }
        }

        if (viewer.isSearching) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (viewer.searchMatches.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceVariant),
                border = BorderStroke(1.dp, AppColors.Border),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .heightIn(max = 150.dp),
            ) {
                LazyColumn(contentPadding = PaddingValues(8.dp)) {
                    items(viewer.searchMatches) { m ->
                        Text(
                            text = "${m.line}: ${m.text.trim()}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val start = (m.line - 5).coerceAtLeast(1)
                                    onLoadCode(viewer.artifactName, start, m.line)
                                }
                                .padding(vertical = 3.dp),
                        )
                    }
                }
            }
        }

        // Pagination bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.Surface)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = { onLoadCode(viewer.artifactName, (viewer.startLine - MainViewModel.PAGE_SIZE).coerceAtLeast(1), null) },
                enabled = !viewer.isLoading && viewer.startLine > 1,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Önceki", fontSize = 12.sp)
            }
            Text(
                text = if (viewer.totalLines > 0) "${viewer.startLine}–${viewer.endLine} / ${viewer.totalLines}" else "—",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextMuted,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            OutlinedButton(
                onClick = { onLoadCode(viewer.artifactName, viewer.endLine + 1, null) },
                enabled = !viewer.isLoading && viewer.endLine < viewer.totalLines,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text("Sonraki", fontSize = 12.sp)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }

        HorizontalDivider(color = AppColors.Border)

        when {
            viewer.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            viewer.error != null -> CenteredInfo("Hata: ${viewer.error}")
            else -> {
                val lines = remember(viewer.content) { viewer.content.split("\n") }
                val hScroll = rememberScrollState()
                SelectionContainer {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0B0E14)),
                        contentPadding = PaddingValues(vertical = 8.dp),
                    ) {
                        itemsIndexed(lines) { index, line ->
                            val lineNo = viewer.startLine + index
                            val isHighlighted = viewer.highlightLine == lineNo
                            val highlighted = remember(line) { CodeHighlighter.highlight(line) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isHighlighted) AppColors.Primary.copy(alpha = 0.22f) else Color.Transparent)
                                    .padding(horizontal = 8.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = lineNo.toString().padStart(5, ' '),
                                    style = CodeTextStyle.copy(color = AppColors.TextMuted),
                                    modifier = Modifier.padding(end = 10.dp),
                                )
                                Text(
                                    text = highlighted,
                                    style = CodeTextStyle,
                                    softWrap = false,
                                    modifier = Modifier.horizontalScroll(hScroll),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SymbolsAndStringsTab(meta: ElfMetadata?) {
    if (meta == null) {
        CenteredInfo("Sembol ve metin verisi henüz hazır değil.")
        return
    }
    var mode by remember { mutableStateOf("exports") }
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = mode == "exports", onClick = { mode = "exports" }, label = { Text("Export (${meta.exports.size})") })
            FilterChip(selected = mode == "imports", onClick = { mode = "imports" }, label = { Text("Import (${meta.imports.size})") })
            FilterChip(selected = mode == "strings", onClick = { mode = "strings" }, label = { Text("String (${meta.strings.size})") })
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Filtrele...") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
        )
        Spacer(Modifier.height(6.dp))

        LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            when (mode) {
                "strings" -> {
                    val filtered = meta.strings.filter { q.isEmpty() || it.lowercase().contains(q) }.take(2000)
                    items(filtered) { s ->
                        Text(
                            s,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                        HorizontalDivider(color = AppColors.Border)
                    }
                }
                else -> {
                    val syms = (if (mode == "exports") meta.exports else meta.imports)
                        .filter { q.isEmpty() || it.name.lowercase().contains(q) }
                        .take(2000)
                    items(syms) { sym ->
                        Column(modifier = Modifier.padding(vertical = 5.dp)) {
                            Text(
                                sym.name,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (mode == "exports") AppColors.Success else AppColors.Secondary,
                            )
                            Text(
                                "${sym.address} · ${sym.type} · ${sym.bind} · ${sym.size} B",
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.TextMuted,
                                fontSize = 11.sp,
                            )
                        }
                        HorizontalDivider(color = AppColors.Border)
                    }
                }
            }
        }
    }
}

@Composable
private fun LogTab(job: JobRecord?, onNotify: (String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    val lines = job?.logTail.orEmpty()
    if (lines.isEmpty()) {
        CenteredInfo("Henüz log satırı yok.")
        return
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(lines.joinToString("\n")))
                onNotify("Log panoya kopyalandı.")
            }) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Logu Kopyala")
            }
        }
        SelectionContainer {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0B0E14)),
                contentPadding = PaddingValues(12.dp),
            ) {
                items(lines) { ln ->
                    Text(ln, style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 15.sp))
                }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
        border = BorderStroke(1.dp, AppColors.Border),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontSize = 15.sp)
            HorizontalDivider(color = AppColors.Border)
            content()
        }
    }
}

@Composable
private fun KvRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextMuted,
            modifier = Modifier.width(96.dp),
        )
        SelectionContainer(modifier = Modifier.weight(1f)) {
            Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun FlagChip(label: String, enabled: Boolean) {
    val color = if (enabled) AppColors.Success else AppColors.TextMuted
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f)),
    ) {
        Text(
            text = label,
            color = color,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun CenteredInfo(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextMuted)
    }
}
