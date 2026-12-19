package com.sodecompiler.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.sodecompiler.app.model.ServerConfig
import com.sodecompiler.app.ui.theme.AppColors

@Composable
fun SettingsDialog(
    config: ServerConfig,
    onDismiss: () -> Unit,
    onTest: (candidate: ServerConfig, onResult: (String) -> Unit) -> Unit,
    onSave: (updated: ServerConfig) -> Unit,
) {
    var mode by remember(config.mode) { mutableStateOf(config.mode) }
    var githubRepo by remember(config.githubRepo) { mutableStateOf(config.githubRepo) }
    var githubToken by remember(config.githubToken) { mutableStateOf(config.githubToken) }
    var serverUrl by remember(config.serverUrl) { mutableStateOf(config.serverUrl) }
    var apiKey by remember(config.apiKey) { mutableStateOf(config.apiKey) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    fun currentCandidate(): ServerConfig = config.copy(
        mode = mode,
        githubRepo = githubRepo,
        githubToken = githubToken,
        serverUrl = serverUrl,
        apiKey = apiKey,
    )

    val canSave = if (mode == "github") {
        githubRepo.isNotBlank() && githubToken.isNotBlank()
    } else {
        serverUrl.isNotBlank()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bağlantı Ayarları") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Çalışma Modu", style = MaterialTheme.typography.labelMedium, color = AppColors.TextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == "github",
                        onClick = {
                            mode = "github"
                            testResult = null
                        },
                        label = { Text("GitHub Actions") },
                    )
                    FilterChip(
                        selected = mode == "server",
                        onClick = {
                            mode = "server"
                            testResult = null
                        },
                        label = { Text("Docker Sunucu") },
                    )
                }

                if (mode == "github") {
                    Text(
                        text = "Sunucusuz 16 GB RAM GitHub runner kullanır. Fine-grained PAT için yalnızca bu repoya 'Contents: Read & write' ve 'Actions: Read & write' yetkisi verin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = githubRepo,
                        onValueChange = { githubRepo = it },
                        label = { Text("Worker Deposu (owner/repo)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = githubToken,
                        onValueChange = { githubToken = it },
                        label = { Text("GitHub Token (PAT)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        text = "Kendi PC veya VPS'inizdeki Docker backend adresini girin (örn. http://192.168.1.10:8000).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = { Text("Sunucu URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("API Anahtarı (isteğe bağlı)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                OutlinedButton(
                    onClick = {
                        testing = true
                        testResult = "Test ediliyor..."
                        onTest(currentCandidate()) { msg ->
                            testing = false
                            testResult = msg
                        }
                    },
                    enabled = !testing && canSave,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (testing) "Kontrol Ediliyor..." else "Bağlantıyı Test Et")
                }

                if (testResult != null) {
                    Text(
                        text = testResult!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (testResult!!.startsWith("Bağlantı başarılı")) {
                            AppColors.Success
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(currentCandidate()) },
                enabled = canSave,
            ) {
                Text("Kaydet")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("İptal")
            }
        },
    )
}
