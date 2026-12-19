package com.sodecompiler.app.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class HealthEngines(
    @SerialName("elf_only") val elfOnly: Boolean = true,
    val ghidra: Boolean = false,
    val angr: Boolean = false,
)

@Serializable
data class HealthJobs(
    val queued: Int = 0,
    val running: Int = 0,
    val total: Int = 0,
)

@Serializable
data class HealthResponse(
    val status: String = "",
    val version: String = "",
    val engines: HealthEngines = HealthEngines(),
    val jobs: HealthJobs = HealthJobs(),
    @SerialName("max_upload_mb") val maxUploadMb: Int = 100,
    @SerialName("default_timeout") val defaultTimeout: Int = 600,
)

@Serializable
data class ArtifactItem(
    val name: String = "",
    val size: Long = 0L,
)

@Serializable
data class JobRecord(
    val id: String = "",
    val filename: String = "",
    @SerialName("file_size") val fileSize: Long = 0L,
    val tool: String = "ghidra",
    val timeout: Int = 600,
    @SerialName("angr_max_functions") val angrMaxFunctions: Int = 200,
    val status: String = "queued",
    val phase: String = "queued",
    val message: String = "",
    val error: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("finished_at") val finishedAt: String? = null,
    @SerialName("duration_sec") val durationSec: Double? = null,
    val artifacts: List<ArtifactItem> = emptyList(),
    @SerialName("log_tail") val logTail: List<String> = emptyList(),
    @SerialName("run_id") val runId: Long? = null,
) {
    val isActive: Boolean get() = status == "queued" || status == "running"
}

@Serializable
data class SecurityFlags(
    val pie: Boolean = false,
    val nx: Boolean = false,
    val relro: String = "none",
    val canary: Boolean = false,
)

@Serializable
data class ElfSection(
    val name: String = "",
    val type: String = "",
    val address: String = "0x0",
    val size: Long = 0L,
    val flags: String = "",
)

@Serializable
data class ElfSymbol(
    val name: String = "",
    val address: String = "0x0",
    val size: Long = 0L,
    val type: String = "",
    val bind: String = "",
)

@Serializable
data class DecompiledFunction(
    val name: String = "",
    val address: String = "0x0",
    val size: Long = 0L,
    @SerialName("is_external") val isExternal: Boolean = false,
    @SerialName("is_thunk") val isThunk: Boolean = false,
    val signature: String = "",
    val line: Int = 0,
)

@Serializable
data class ElfMetadata(
    @SerialName("file_name") val fileName: String = "",
    @SerialName("file_size") val fileSize: Long = 0L,
    val sha256: String = "",
    @SerialName("is_elf") val isElf: Boolean = false,
    val arch: String = "unknown",
    val bits: Int = 0,
    val endian: String = "unknown",
    @SerialName("elf_type") val elfType: String = "unknown",
    @SerialName("os_abi") val osAbi: String = "unknown",
    @SerialName("entry_point") val entryPoint: String = "0x0",
    val soname: String = "",
    val stripped: Boolean = true,
    @SerialName("build_id") val buildId: String = "",
    val security: SecurityFlags = SecurityFlags(),
    val dependencies: List<String> = emptyList(),
    val sections: List<ElfSection> = emptyList(),
    val exports: List<ElfSymbol> = emptyList(),
    val imports: List<ElfSymbol> = emptyList(),
    val strings: List<String> = emptyList(),
    @SerialName("ghidra_functions") val ghidraFunctions: List<DecompiledFunction> = emptyList(),
    @SerialName("angr_functions") val angrFunctions: List<DecompiledFunction> = emptyList(),
)

@Serializable
data class ArtifactLinesResponse(
    val name: String = "",
    @SerialName("start_line") val startLine: Int = 1,
    @SerialName("end_line") val endLine: Int = 0,
    @SerialName("total_lines") val totalLines: Int = 0,
    val content: String = "",
)

@Serializable
data class SearchMatch(
    val line: Int = 1,
    val text: String = "",
)

@Serializable
data class ArtifactSearchResponse(
    val name: String = "",
    val query: String = "",
    val matches: List<SearchMatch> = emptyList(),
)

data class ApkSoEntry(
    val zipPath: String,
    val abi: String,
    val fileName: String,
    val size: Long,
)

data class ServerConfig(
    val mode: String = "github", // "github" | "server"
    val githubRepo: String = "exgg199-dotcom/so-decompiler-jobs",
    val githubToken: String = "",
    val serverUrl: String = "http://192.168.1.100:8000",
    val apiKey: String = "",
    val defaultTool: String = "ghidra",
    val timeoutSec: Int = 600,
    val angrMaxFunctions: Int = 200,
) {
    val isGitHubMode: Boolean get() = mode == "github"
}

fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "?"
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.2f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
