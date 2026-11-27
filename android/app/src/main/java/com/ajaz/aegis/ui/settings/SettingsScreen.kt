package com.ajaz.aegis.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ajaz.aegis.data.prefs.ModelChoice
import com.ajaz.aegis.data.prefs.ThemeMode
import com.ajaz.aegis.ui.AppViewModelProvider
import com.ajaz.aegis.ui.theme.StatusGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onClearData: () -> Unit) {
    val vm: SettingsViewModel = viewModel(factory = AppViewModelProvider.Factory)
    val settings by vm.settings.collectAsStateWithLifecycle()
    val urlError by vm.urlError.collectAsStateWithLifecycle()
    val test by vm.test.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var urlText by remember(settings.baseUrl) { mutableStateOf(settings.baseUrl) }
    var name by remember(settings.profileName) { mutableStateOf(settings.profileName) }
    var profession by remember(settings.profession) { mutableStateOf(settings.profession) }
    var about by remember(settings.about) { mutableStateOf(settings.about) }
    var confirmClear by remember { mutableStateOf(false) }

    val versionName = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull() ?: "1.0.0"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ------------------------------------------------------------ server
            Section("API server") {
                OutlinedTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    label = { Text("Vercel base URL") },
                    placeholder = { Text("https://your-project.vercel.app") },
                    singleLine = true,
                    isError = urlError != null,
                    supportingText = { Text(urlError ?: "HTTPS only. The app calls POST <URL>/api/chat.") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.saveUrl(urlText) }) { Text("Save") }
                    OutlinedButton(
                        onClick = { vm.testConnection() },
                        enabled = settings.baseUrl.isNotBlank() && test != TestState.Testing
                    ) { Text(if (test == TestState.Testing) "Testing…" else "Test connection") }
                }
                when (val t = test) {
                    is TestState.Ok -> Text(t.message, color = StatusGreen, style = MaterialTheme.typography.bodySmall)
                    is TestState.Failed -> Text(t.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    else -> {}
                }
                Text(
                    if (settings.baseUrl.isBlank()) "Status: no server configured"
                    else "Saved: ${settings.baseUrl}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "The connection test only checks that the server answers. It does not call any AI model.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ------------------------------------------------------------- model
            Section("Model") {
                ModelChoice.entries.forEach { choice ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = settings.model == choice, role = Role.RadioButton) {
                                vm.setModel(choice)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = settings.model == choice, onClick = null)
                        Column(Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp)) {
                            Text(choice.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                choice.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // ------------------------------------------------------------- voice
            Section("Voice") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Speak replies aloud", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Asks the backend (Orpheus) to read replies. Long replies may only be read in part, and replies take longer.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = settings.voiceReply, onCheckedChange = vm::setVoiceReply)
                }
                Text(
                    "Voice messages use the microphone button in chat and are transcribed by the backend (Whisper). " +
                        "Microphone permission is requested only when you first record.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ------------------------------------------------------------ profile
            Section("About you (optional)") {
                Text(
                    "Sent with each request so AEGIS can personalise replies. Leave empty to send nothing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(100) },
                    label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = profession, onValueChange = { profession = it.take(100) },
                    label = { Text("Profession") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = about, onValueChange = { about = it.take(1500) },
                    label = { Text("About / preferences") }, minLines = 2, maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(onClick = { vm.saveProfile(name, profession, about) }) { Text("Save profile") }
            }

            // ---------------------------------------------------------- appearance
            Section("Theme") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.theme == mode,
                            onClick = { vm.setTheme(mode) },
                            label = { Text(mode.title) }
                        )
                    }
                }
            }

            // ---------------------------------------------------------------- data
            Section("Data") {
                Text(
                    "Conversations are stored only on this device. The AEGIS backend has no persistent memory; " +
                        "recent messages are sent along with each request so AEGIS has context.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = { confirmClear = true }) { Text("Clear local conversation data") }
            }

            // --------------------------------------------------------------- about
            Section("About") {
                Text("AEGIS", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Adaptive Engine for General Intelligence & Support",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "Version $versionName · Native Android client for your own AEGIS backend. " +
                        "No AI provider keys are stored in this app.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all conversations?") },
            text = { Text("This deletes every saved conversation on this device. It cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    onClearData()
                    confirmClear = false
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                content()
            }
        }
    }
}
