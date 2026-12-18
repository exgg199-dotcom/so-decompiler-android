package com.sodecompiler.app

import com.sodecompiler.app.model.HealthResponse
import com.sodecompiler.app.model.formatBytes
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattersTest {

    @Test
    fun formatBytesFormatsExpectedUnits() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("512 B", formatBytes(512))
        assertEquals("1.0 KB", formatBytes(1024))
        assertEquals("1.00 MB", formatBytes(1024 * 1024))
    }

    @Test
    fun healthResponseDeserializes() {
        val raw = """{"status":"ok","version":"0.2.0","engines":{"elf_only":true,"ghidra":true,"angr":false},"jobs":{"queued":1,"running":0,"total":3}}"""
        val json = Json { ignoreUnknownKeys = true }
        val parsed = json.decodeFromString<HealthResponse>(raw)
        assertEquals("ok", parsed.status)
        assertTrue(parsed.engines.ghidra)
        assertEquals(3, parsed.jobs.total)
    }
}
