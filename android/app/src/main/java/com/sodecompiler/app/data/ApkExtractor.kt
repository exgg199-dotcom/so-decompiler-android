package com.sodecompiler.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.sodecompiler.app.model.ApkSoEntry
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

object ApkExtractor {

    fun getDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val raw = cursor.getString(idx)
                    if (!raw.isNullOrBlank()) {
                        return File(raw).name
                    }
                }
            }
        }
        return "selected_file"
    }

    fun listSoEntries(context: Context, apkUri: Uri): List<ApkSoEntry> {
        val entries = mutableListOf<ApkSoEntry>()
        context.contentResolver.openInputStream(apkUri)?.use { input ->
            ZipInputStream(input).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name
                    if (!entry.isDirectory && name.startsWith("lib/") && name.endsWith(".so")) {
                        val parts = name.split("/")
                        val abi = if (parts.size >= 3) parts[1] else "unknown"
                        val fileName = parts.last()
                        entries.add(
                            ApkSoEntry(
                                zipPath = name,
                                abi = abi,
                                fileName = fileName,
                                size = entry.size,
                            )
                        )
                    }
                    zis.closeEntry()
                }
            }
        } ?: error("APK dosyası açılamadı.")

        return entries.sortedWith(
            compareBy<ApkSoEntry>(
                {
                    when (it.abi) {
                        "arm64-v8a" -> 0
                        "armeabi-v7a" -> 1
                        "x86_64" -> 2
                        "x86" -> 3
                        else -> 4
                    }
                },
                { it.fileName.lowercase() },
            )
        )
    }

    private fun prepareUploadDir(context: Context): File {
        val dir = File(context.cacheDir, "uploads")
        if (dir.exists()) {
            dir.listFiles()?.forEach { it.delete() }
        } else {
            dir.mkdirs()
        }
        return dir
    }

    fun copyUriToCache(context: Context, uri: Uri, displayName: String): File {
        val safeName = File(displayName).name.ifBlank { "library.so" }
        val outFile = File(prepareUploadDir(context), safeName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        } ?: error("Seçilen dosya okunamadı.")
        return outFile
    }

    fun extractSoToCache(context: Context, apkUri: Uri, entry: ApkSoEntry): File {
        val safeName = File(entry.fileName).name.ifBlank { "library.so" }
        val outFile = File(prepareUploadDir(context), safeName)
        var found = false
        context.contentResolver.openInputStream(apkUri)?.use { input ->
            ZipInputStream(input).use { zis ->
                while (true) {
                    val ze = zis.nextEntry ?: break
                    if (ze.name == entry.zipPath) {
                        FileOutputStream(outFile).use { output ->
                            zis.copyTo(output, bufferSize = 64 * 1024)
                        }
                        found = true
                        zis.closeEntry()
                        break
                    }
                    zis.closeEntry()
                }
            }
        } ?: error("APK dosyası açılamadı.")

        if (!found) error("APK içinde ${entry.zipPath} bulunamadı.")
        return outFile
    }
}
