package com.sodecompiler.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sodecompiler.app.model.ServerConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "so_decompiler_settings")

class SettingsStore(private val context: Context) {

    private object Keys {
        val BACKEND_MODE = stringPreferencesKey("backend_mode")
        val GITHUB_REPO = stringPreferencesKey("github_repo")
        val GITHUB_TOKEN = stringPreferencesKey("github_token")
        val SERVER_URL = stringPreferencesKey("server_url")
        val API_KEY = stringPreferencesKey("api_key")
        val DEFAULT_TOOL = stringPreferencesKey("default_tool")
        val TIMEOUT_SEC = intPreferencesKey("timeout_sec")
        val ANGR_MAX_FUNCTIONS = intPreferencesKey("angr_max_functions")
    }

    val configFlow: Flow<ServerConfig> = context.dataStore.data.map { prefs ->
        ServerConfig(
            mode = prefs[Keys.BACKEND_MODE] ?: "github",
            githubRepo = prefs[Keys.GITHUB_REPO] ?: "exgg199-dotcom/so-decompiler-jobs",
            githubToken = prefs[Keys.GITHUB_TOKEN] ?: "",
            serverUrl = prefs[Keys.SERVER_URL] ?: "http://192.168.1.100:8000",
            apiKey = prefs[Keys.API_KEY] ?: "",
            defaultTool = prefs[Keys.DEFAULT_TOOL] ?: "ghidra",
            timeoutSec = prefs[Keys.TIMEOUT_SEC] ?: 600,
            angrMaxFunctions = prefs[Keys.ANGR_MAX_FUNCTIONS] ?: 200,
        )
    }

    suspend fun save(config: ServerConfig) {
        val normalizedUrl = config.serverUrl.trim().trimEnd('/')
        val normalizedRepo = config.githubRepo.trim().trim('/')
        context.dataStore.edit { prefs ->
            prefs[Keys.BACKEND_MODE] = if (config.mode == "server") "server" else "github"
            prefs[Keys.GITHUB_REPO] = normalizedRepo.ifEmpty { "exgg199-dotcom/so-decompiler-jobs" }
            prefs[Keys.GITHUB_TOKEN] = config.githubToken.trim()
            prefs[Keys.SERVER_URL] = normalizedUrl.ifEmpty { "http://192.168.1.100:8000" }
            prefs[Keys.API_KEY] = config.apiKey.trim()
            prefs[Keys.DEFAULT_TOOL] = config.defaultTool
            prefs[Keys.TIMEOUT_SEC] = config.timeoutSec.coerceIn(15, 3600)
            prefs[Keys.ANGR_MAX_FUNCTIONS] = config.angrMaxFunctions.coerceIn(0, 5000)
        }
    }
}
