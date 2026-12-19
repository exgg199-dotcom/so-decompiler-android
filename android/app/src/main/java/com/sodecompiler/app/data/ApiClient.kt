package com.sodecompiler.app.data

import android.content.Context
import android.net.Uri
import com.sodecompiler.app.model.ArtifactLinesResponse
import com.sodecompiler.app.model.ArtifactSearchResponse
import com.sodecompiler.app.model.ElfMetadata
import com.sodecompiler.app.model.HealthResponse
import com.sodecompiler.app.model.JobRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiClient {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    private fun baseUrl(raw: String): String {
        val cleaned = raw.trim().trimEnd('/')
        if (cleaned.isEmpty() || cleaned.toHttpUrlOrNull() == null) {
            throw IOException("Geçersiz sunucu adresi: $raw")
        }
        return cleaned
    }

    private fun Request.Builder.withApiKey(apiKey: String): Request.Builder {
        if (apiKey.isNotBlank()) {
            header("X-API-Key", apiKey.trim())
        }
        return this
    }

    private fun parseError(code: Int, body: String): IOException {
        val detail = runCatching {
            json.parseToJsonElement(body).jsonObject["detail"]?.jsonPrimitive?.content
        }.getOrNull()
        return IOException(detail?.takeIf { it.isNotBlank() } ?: "Sunucu hatası (HTTP $code)")
    }

    suspend fun health(serverUrl: String, apiKey: String): HealthResponse = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl(serverUrl)}/api/health")
            .withApiKey(apiKey)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseError(resp.code, body)
            json.decodeFromString<HealthResponse>(body)
        }
    }

    suspend fun listJobs(serverUrl: String, apiKey: String): List<JobRecord> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl(serverUrl)}/api/jobs")
            .withApiKey(apiKey)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseError(resp.code, body)
            json.decodeFromString<List<JobRecord>>(body)
        }
    }

    suspend fun getJob(serverUrl: String, apiKey: String, jobId: String): JobRecord = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl(serverUrl)}/api/jobs/$jobId")
            .withApiKey(apiKey)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseError(resp.code, body)
            json.decodeFromString<JobRecord>(body)
        }
    }

    suspend fun submitJob(
        serverUrl: String,
        apiKey: String,
        file: File,
        tool: String,
        timeoutSec: Int,
        angrMaxFunctions: Int,
        onProgress: (Float) -> Unit,
    ): JobRecord = withContext(Dispatchers.IO) {
        val fileBody = ProgressFileRequestBody(file, "application/octet-stream".toMediaType(), onProgress)
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, fileBody)
            .addFormDataPart("tool", tool)
            .addFormDataPart("timeout", timeoutSec.toString())
            .addFormDataPart("angr_max_functions", angrMaxFunctions.toString())
            .build()

        val req = Request.Builder()
            .url("${baseUrl(serverUrl)}/api/jobs")
            .withApiKey(apiKey)
            .post(multipart)
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseError(resp.code, body)
            json.decodeFromString<JobRecord>(body)
        }
    }

    suspend fun cancelJob(serverUrl: String, apiKey: String, jobId: String): JobRecord = withContext(Dispatchers.IO) {
        val empty = RequestBody.create(null, ByteArray(0))
        val req = Request.Builder()
            .url("${baseUrl(serverUrl)}/api/jobs/$jobId/cancel")
            .withApiKey(apiKey)
            .post(empty)
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseError(resp.code, body)
            json.decodeFromString<JobRecord>(body)
        }
    }

    suspend fun deleteJob(serverUrl: String, apiKey: String, jobId: String) = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl(serverUrl)}/api/jobs/$jobId")
            .withApiKey(apiKey)
            .delete()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 204) {
                throw parseError(resp.code, resp.body?.string().orEmpty())
            }
        }
    }

    suspend fun getMetadata(serverUrl: String, apiKey: String, jobId: String): ElfMetadata = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl(serverUrl)}/api/jobs/$jobId/metadata")
            .withApiKey(apiKey)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseError(resp.code, body)
            json.decodeFromString<ElfMetadata>(body)
        }
    }

    suspend fun getArtifactLines(
        serverUrl: String,
        apiKey: String,
        jobId: String,
        name: String,
        start: Int,
        count: Int,
    ): ArtifactLinesResponse = withContext(Dispatchers.IO) {
        val url = "${baseUrl(serverUrl)}/api/jobs/$jobId/artifact/$name/lines".toHttpUrlOrNull()!!
            .newBuilder()
            .addQueryParameter("start", start.toString())
            .addQueryParameter("count", count.toString())
            .build()
        val req = Request.Builder().url(url).withApiKey(apiKey).get().build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseError(resp.code, body)
            json.decodeFromString<ArtifactLinesResponse>(body)
        }
    }

    suspend fun searchArtifact(
        serverUrl: String,
        apiKey: String,
        jobId: String,
        name: String,
        query: String,
        limit: Int = 100,
    ): ArtifactSearchResponse = withContext(Dispatchers.IO) {
        val url = "${baseUrl(serverUrl)}/api/jobs/$jobId/artifact/$name/search".toHttpUrlOrNull()!!
            .newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("limit", limit.toString())
            .build()
        val req = Request.Builder().url(url).withApiKey(apiKey).get().build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseError(resp.code, body)
            json.decodeFromString<ArtifactSearchResponse>(body)
        }
    }

    suspend fun downloadArtifactToUri(
        context: Context,
        serverUrl: String,
        apiKey: String,
        jobId: String,
        name: String,
        destUri: Uri,
    ) = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl(serverUrl)}/api/jobs/$jobId/artifact/$name")
            .withApiKey(apiKey)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw parseError(resp.code, resp.body?.string().orEmpty())
            }
            val bodyStream = resp.body?.byteStream() ?: throw IOException("Boş yanıt")
            context.contentResolver.openOutputStream(destUri)?.use { out ->
                bodyStream.copyTo(out, bufferSize = 64 * 1024)
            } ?: throw IOException("Hedef dosya açılamadı")
        }
    }
}

internal class ProgressFileRequestBody(
    private val file: File,
    private val mediaType: MediaType,
    private val onProgress: (Float) -> Unit,
) : RequestBody() {

    override fun contentType(): MediaType = mediaType
    override fun contentLength(): Long = file.length()

    override fun writeTo(sink: BufferedSink) {
        val total = contentLength().coerceAtLeast(1L)
        var uploaded = 0L
        file.source().use { source ->
            var read: Long
            while (source.read(sink.buffer, 32 * 1024).also { read = it } != -1L) {
                uploaded += read
                sink.flush()
                onProgress((uploaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
            }
        }
    }
}
