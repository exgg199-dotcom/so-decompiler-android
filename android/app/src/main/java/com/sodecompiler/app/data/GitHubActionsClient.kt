package com.sodecompiler.app.data

import android.content.Context
import android.net.Uri
import com.sodecompiler.app.model.ArtifactItem
import com.sodecompiler.app.model.ArtifactLinesResponse
import com.sodecompiler.app.model.ArtifactSearchResponse
import com.sodecompiler.app.model.ElfMetadata
import com.sodecompiler.app.model.HealthEngines
import com.sodecompiler.app.model.HealthJobs
import com.sodecompiler.app.model.HealthResponse
import com.sodecompiler.app.model.JobRecord
import com.sodecompiler.app.model.SearchMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

@Serializable
private data class GhAsset(
    val id: Long = 0L,
    val name: String = "",
    val size: Long = 0L,
    val url: String = "",
)

@Serializable
private data class GhRelease(
    val id: Long = 0L,
    @SerialName("tag_name") val tagName: String = "",
    val name: String? = null,
    val body: String? = null,
    @SerialName("upload_url") val uploadUrl: String = "",
    @SerialName("created_at") val createdAt: String = "",
    val assets: List<GhAsset> = emptyList(),
)

class GitHubActionsClient {

    companion object {
        private const val WORKFLOW_FILE = "decompile-job.yml"
        private const val JOB_TAG_PREFIX = "job-"
        private val OUTPUT_NAMES = setOf(
            "out_ghidra.c",
            "out_ghidra.h",
            "out_angr.c",
            "log.txt",
            "metadata.json",
        )
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val apiClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    // Separate client that does NOT follow redirects so Authorization header is never leaked to Azure/S3
    private val noRedirectClient = apiClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private fun validateRepo(raw: String): String {
        val cleaned = raw.trim().trim('/')
        val parts = cleaned.split("/")
        if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw IOException("Geçersiz repo formatı (owner/repo olmalı): $raw")
        }
        return cleaned
    }

    private fun validateToken(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) {
            throw IOException("GitHub Token (PAT) girilmedi. Ayarlar'dan ekleyin.")
        }
        return t
    }

    private fun ghRequest(url: String, token: String, accept: String = "application/vnd.github+json"): Request.Builder {
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", accept)
            .header("X-GitHub-Api-Version", "2022-11-28")
    }

    private fun parseGhError(code: Int, body: String): IOException {
        val msg = runCatching {
            json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.content
        }.getOrNull()
        val hint = when (code) {
            401 -> "GitHub Token geçersiz veya süresi dolmuş."
            403 -> "Token yetkisi yetersiz (Contents + Actions: Read & write gerekli)."
            404 -> "Repo, workflow ($WORKFLOW_FILE) veya iş bulunamadı."
            else -> null
        }
        return IOException(listOfNotNull(hint, msg?.takeIf { it.isNotBlank() }).joinToString(" — ").ifEmpty { "GitHub API hatası (HTTP $code)" })
    }

    private fun releaseToJob(rel: GhRelease): JobRecord {
        val jobId = rel.tagName.removePrefix(JOB_TAG_PREFIX)
        val parsed = runCatching {
            val b = rel.body?.trim().orEmpty()
            if (b.startsWith("{")) json.decodeFromString<JobRecord>(b) else null
        }.getOrNull()

        val assetArtifacts = rel.assets
            .filter { it.name in OUTPUT_NAMES }
            .map { ArtifactItem(name = it.name, size = it.size) }

        return if (parsed != null) {
            parsed.copy(
                id = parsed.id.ifBlank { jobId },
                filename = parsed.filename.ifBlank { rel.name ?: "unknown.so" },
                createdAt = parsed.createdAt.ifBlank { rel.createdAt },
                artifacts = if (assetArtifacts.isNotEmpty()) assetArtifacts else parsed.artifacts,
            )
        } else {
            JobRecord(
                id = jobId,
                filename = rel.name ?: rel.tagName,
                status = if (assetArtifacts.isNotEmpty()) "completed" else "queued",
                phase = if (assetArtifacts.isNotEmpty()) "completed" else "queued",
                createdAt = rel.createdAt,
                artifacts = assetArtifacts,
            )
        }
    }

    private fun fetchReleaseByJobId(repo: String, token: String, jobId: String): GhRelease {
        val req = ghRequest("https://api.github.com/repos/$repo/releases/tags/$JOB_TAG_PREFIX$jobId", token).get().build()
        apiClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseGhError(resp.code, body)
            return json.decodeFromString(body)
        }
    }

    suspend fun health(rawRepo: String, rawToken: String): HealthResponse = withContext(Dispatchers.IO) {
        val repo = validateRepo(rawRepo)
        val token = validateToken(rawToken)

        val wfReq = ghRequest("https://api.github.com/repos/$repo/actions/workflows/$WORKFLOW_FILE", token).get().build()
        apiClient.newCall(wfReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseGhError(resp.code, body)
        }

        val jobs = runCatching { listJobsInternal(repo, token) }.getOrDefault(emptyList())
        HealthResponse(
            status = "ok",
            version = "GH Actions (16 GB)",
            engines = HealthEngines(elfOnly = true, ghidra = true, angr = true),
            jobs = HealthJobs(
                queued = jobs.count { it.status == "queued" },
                running = jobs.count { it.status == "running" },
                total = jobs.size,
            ),
            maxUploadMb = 100,
            defaultTimeout = 600,
        )
    }

    private fun listJobsInternal(repo: String, token: String): List<JobRecord> {
        val req = ghRequest("https://api.github.com/repos/$repo/releases?per_page=30", token).get().build()
        apiClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseGhError(resp.code, body)
            val releases = json.decodeFromString<List<GhRelease>>(body)
            return releases
                .filter { it.tagName.startsWith(JOB_TAG_PREFIX) }
                .map(::releaseToJob)
        }
    }

    suspend fun listJobs(rawRepo: String, rawToken: String): List<JobRecord> = withContext(Dispatchers.IO) {
        listJobsInternal(validateRepo(rawRepo), validateToken(rawToken))
    }

    suspend fun getJob(rawRepo: String, rawToken: String, jobId: String): JobRecord = withContext(Dispatchers.IO) {
        releaseToJob(fetchReleaseByJobId(validateRepo(rawRepo), validateToken(rawToken), jobId))
    }

    suspend fun submitJob(
        rawRepo: String,
        rawToken: String,
        file: File,
        tool: String,
        timeoutSec: Int,
        angrMaxFunctions: Int,
        onProgress: (Float) -> Unit,
    ): JobRecord = withContext(Dispatchers.IO) {
        val repo = validateRepo(rawRepo)
        val token = validateToken(rawToken)
        val jobId = UUID.randomUUID().toString().replace("-", "")
        val nowIso = Instant.now().toString()

        val initialJob = JobRecord(
            id = jobId,
            filename = file.name,
            fileSize = file.length(),
            tool = tool,
            timeout = timeoutSec,
            angrMaxFunctions = angrMaxFunctions,
            status = "queued",
            phase = "queued",
            message = "GitHub Actions iş kuyruğuna alındı...",
            createdAt = nowIso,
        )

        val createPayload = buildJsonObject {
            put("tag_name", "$JOB_TAG_PREFIX$jobId")
            put("target_commitish", "main")
            put("name", file.name)
            put("body", json.encodeToString(initialJob))
            put("draft", false)
            put("prerelease", true)
        }.toString()

        val createReq = ghRequest("https://api.github.com/repos/$repo/releases", token)
            .post(createPayload.toRequestBody(jsonMedia))
            .build()

        val release = apiClient.newCall(createReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseGhError(resp.code, body)
            json.decodeFromString<GhRelease>(body)
        }

        // Upload input.so to release
        val baseUploadUrl = release.uploadUrl.substringBefore("{")
        val uploadReq = ghRequest("$baseUploadUrl?name=input.so", token)
            .post(ProgressFileRequestBody(file, "application/octet-stream".toMediaType(), onProgress))
            .build()

        apiClient.newCall(uploadReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                runCatching { deleteReleaseAndTag(repo, token, release.id, jobId) }
                throw parseGhError(resp.code, body)
            }
        }

        // Trigger workflow_dispatch
        val dispatchPayload = buildJsonObject {
            put("ref", "main")
            putJsonObject("inputs") {
                put("job_id", jobId)
                put("tool", tool)
                put("timeout", timeoutSec.toString())
                put("angr_max_functions", angrMaxFunctions.toString())
            }
        }.toString()

        val dispatchReq = ghRequest(
            "https://api.github.com/repos/$repo/actions/workflows/$WORKFLOW_FILE/dispatches",
            token,
        ).post(dispatchPayload.toRequestBody(jsonMedia)).build()

        apiClient.newCall(dispatchReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful && resp.code != 204) {
                runCatching { deleteReleaseAndTag(repo, token, release.id, jobId) }
                throw parseGhError(resp.code, body)
            }
        }

        initialJob
    }

    suspend fun cancelJob(rawRepo: String, rawToken: String, jobId: String): JobRecord = withContext(Dispatchers.IO) {
        val repo = validateRepo(rawRepo)
        val token = validateToken(rawToken)
        val rel = fetchReleaseByJobId(repo, token, jobId)
        val job = releaseToJob(rel)

        if (job.runId != null) {
            val cancelReq = ghRequest("https://api.github.com/repos/$repo/actions/runs/${job.runId}/cancel", token)
                .post(ByteArray(0).toRequestBody(null))
                .build()
            apiClient.newCall(cancelReq).execute().use { /* ignore 409 if already finished */ }
        }

        val updated = job.copy(
            status = if (job.runId == null) "cancelled" else job.status,
            phase = if (job.runId == null) "cancelled" else job.phase,
            message = if (job.runId == null) "İptal edildi" else "İptal ediliyor...",
        )
        val patchPayload = buildJsonObject { put("body", json.encodeToString(updated)) }.toString()
        val patchReq = ghRequest("https://api.github.com/repos/$repo/releases/${rel.id}", token)
            .patch(patchPayload.toRequestBody(jsonMedia))
            .build()
        apiClient.newCall(patchReq).execute().use { }

        updated
    }

    private fun deleteReleaseAndTag(repo: String, token: String, releaseId: Long, jobId: String) {
        val delRel = ghRequest("https://api.github.com/repos/$repo/releases/$releaseId", token).delete().build()
        apiClient.newCall(delRel).execute().use { }
        val delTag = ghRequest("https://api.github.com/repos/$repo/git/refs/tags/$JOB_TAG_PREFIX$jobId", token).delete().build()
        apiClient.newCall(delTag).execute().use { }
    }

    suspend fun deleteJob(context: Context, rawRepo: String, rawToken: String, jobId: String) = withContext(Dispatchers.IO) {
        val repo = validateRepo(rawRepo)
        val token = validateToken(rawToken)
        val rel = fetchReleaseByJobId(repo, token, jobId)
        deleteReleaseAndTag(repo, token, rel.id, jobId)
        File(context.cacheDir, "gh_jobs/$jobId").deleteRecursively()
    }

    private fun ensureArtifactCached(
        context: Context,
        repo: String,
        token: String,
        jobId: String,
        name: String,
        forceRefresh: Boolean = false,
    ): File {
        if (name !in OUTPUT_NAMES) throw IOException("İzin verilmeyen dosya: $name")
        val dir = File(context.cacheDir, "gh_jobs/$jobId")
        val target = File(dir, name)
        if (!forceRefresh && target.isFile && target.length() > 0L) {
            return target
        }

        val rel = fetchReleaseByJobId(repo, token, jobId)
        val asset = rel.assets.firstOrNull { it.name == name }
            ?: throw IOException("Dosya henüz üretilmedi: $name")

        dir.mkdirs()
        val tmp = File(dir, "$name.tmp")

        val assetReq = ghRequest(asset.url, token, accept = "application/octet-stream").get().build()
        noRedirectClient.newCall(assetReq).execute().use { resp ->
            when (resp.code) {
                302, 301, 307, 308 -> {
                    val loc = resp.header("Location")
                        ?: throw IOException("İndirme yönlendirme adresi eksik")
                    val dlReq = Request.Builder().url(loc).get().build()
                    apiClient.newCall(dlReq).execute().use { dlResp ->
                        if (!dlResp.isSuccessful) throw IOException("Asset indirme hatası (HTTP ${dlResp.code})")
                        val stream = dlResp.body?.byteStream() ?: throw IOException("Boş dosya yanıtı")
                        FileOutputStream(tmp).use { out -> stream.copyTo(out, bufferSize = 64 * 1024) }
                    }
                }
                200 -> {
                    val stream = resp.body?.byteStream() ?: throw IOException("Boş dosya yanıtı")
                    FileOutputStream(tmp).use { out -> stream.copyTo(out, bufferSize = 64 * 1024) }
                }
                else -> throw parseGhError(resp.code, resp.body?.string().orEmpty())
            }
        }

        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        return target
    }

    suspend fun getMetadata(
        context: Context,
        rawRepo: String,
        rawToken: String,
        jobId: String,
        forceRefresh: Boolean = false,
    ): ElfMetadata = withContext(Dispatchers.IO) {
        val file = ensureArtifactCached(
            context,
            validateRepo(rawRepo),
            validateToken(rawToken),
            jobId,
            "metadata.json",
            forceRefresh = forceRefresh,
        )
        json.decodeFromString(file.readText(Charsets.UTF_8))
    }

    suspend fun getArtifactLines(
        context: Context,
        rawRepo: String,
        rawToken: String,
        jobId: String,
        name: String,
        start: Int,
        count: Int,
    ): ArtifactLinesResponse = withContext(Dispatchers.IO) {
        val file = ensureArtifactCached(context, validateRepo(rawRepo), validateToken(rawToken), jobId, name)
        val safeStart = start.coerceAtLeast(1)
        val endTarget = safeStart + count - 1
        val selected = ArrayList<String>(count.coerceAtMost(500))
        var totalLines = 0
        file.bufferedReader(Charsets.UTF_8).useLines { seq ->
            seq.forEachIndexed { idx0, line ->
                val idx = idx0 + 1
                totalLines = idx
                if (idx in safeStart..endTarget) {
                    selected.add(line)
                }
            }
        }
        val endLine = if (selected.isNotEmpty()) safeStart + selected.size - 1 else 0
        ArtifactLinesResponse(
            name = name,
            startLine = safeStart,
            endLine = endLine,
            totalLines = totalLines,
            content = selected.joinToString("\n"),
        )
    }

    suspend fun searchArtifact(
        context: Context,
        rawRepo: String,
        rawToken: String,
        jobId: String,
        name: String,
        query: String,
        limit: Int = 100,
    ): ArtifactSearchResponse = withContext(Dispatchers.IO) {
        val file = ensureArtifactCached(context, validateRepo(rawRepo), validateToken(rawToken), jobId, name)
        val needle = query.lowercase()
        val matches = mutableListOf<SearchMatch>()
        file.bufferedReader(Charsets.UTF_8).useLines { seq ->
            var idx = 0
            for (line in seq) {
                idx++
                if (line.lowercase().contains(needle)) {
                    matches.add(SearchMatch(line = idx, text = line.take(300)))
                    if (matches.size >= limit) break
                }
            }
        }
        ArtifactSearchResponse(name = name, query = query, matches = matches)
    }

    suspend fun downloadArtifactToUri(
        context: Context,
        rawRepo: String,
        rawToken: String,
        jobId: String,
        name: String,
        destUri: Uri,
    ) = withContext(Dispatchers.IO) {
        val file = ensureArtifactCached(context, validateRepo(rawRepo), validateToken(rawToken), jobId, name)
        file.inputStream().use { input ->
            context.contentResolver.openOutputStream(destUri)?.use { out ->
                input.copyTo(out, bufferSize = 64 * 1024)
            } ?: throw IOException("Hedef dosya açılamadı")
        }
    }
}
