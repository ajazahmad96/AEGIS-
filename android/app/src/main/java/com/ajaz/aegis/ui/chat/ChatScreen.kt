package com.ajaz.aegis.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ajaz.aegis.audio.PlaybackState
import com.ajaz.aegis.data.remote.ActivityEvent
import com.ajaz.aegis.ui.components.AegisIcons
import com.ajaz.aegis.ui.components.LogoPlate
import com.ajaz.aegis.ui.theme.StatusAmber
import com.ajaz.aegis.ui.theme.StatusGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    vm: ChatViewModel,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(Unit) { vm.events.collect { snackbar.showSnackbar(it) } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.cancelRecording() }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startRecording()
        else vm.notify("Microphone permission is needed to send voice messages.")
    }
    val onMic = {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) vm.startRecording() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { ChatTitle(state) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                actions = {
                    IconButton(onClick = onOpenHistory) {
                        Icon(AegisIcons.History, contentDescription = "Conversation history")
                    }
                    IconButton(onClick = { vm.newConversation() }, enabled = !state.sending && !state.recording) {
                        Icon(Icons.Default.Add, contentDescription = "New conversation")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
        ) {
            if (!state.serverConfigured) {
                ServerBanner(onOpenSettings)
            }

            val listState = rememberLazyListState()
            val itemCount = state.messages.size + if (state.sending) 1 else 0
            LaunchedEffect(itemCount) {
                if (itemCount > 0) listState.animateScrollToItem(itemCount - 1)
            }
            val lastId = state.messages.lastOrNull()?.id

            Box(Modifier.weight(1f)) {
                if (state.messages.isEmpty() && !state.sending) {
                    EmptyState()
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        items(state.messages, key = { it.id }) { message ->
                            MessageItem(
                                message = message,
                                showRetry = message.isError && message.id == lastId && !state.sending,
                                onRetry = vm::retry
                            )
                        }
                        if (state.sending) {
                            item(key = "thinking") { ThinkingIndicator() }
                        }
                    }
                }
            }

            if (state.playback != PlaybackState.Idle) {
                PlaybackBar(
                    paused = state.playback == PlaybackState.Paused,
                    onPause = vm::pausePlayback,
                    onResume = vm::resumePlayback,
                    onStop = vm::stopPlayback
                )
            }

            InputBar(
                state = state,
                onSend = vm::sendText,
                onMic = onMic,
                onCancelRecording = vm::cancelRecording,
                onFinishRecording = vm::finishRecording
            )
        }
    }
}

@Composable
private fun ChatTitle(state: ChatUiState) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LogoPlate(size = 32.dp)
        Spacer(Modifier.size(12.dp))
        Column {
            Text("AEGIS", style = MaterialTheme.typography.titleMedium)
            val (label, color) = when {
                !state.serverConfigured -> "Server not set" to MaterialTheme.colorScheme.onSurfaceVariant
                state.recording -> "Recording…" to MaterialTheme.colorScheme.error
                state.sending -> "Thinking…" to MaterialTheme.colorScheme.primary
                state.connection == ConnectionState.Online -> "Online" to StatusGreen
                state.connection == ConnectionState.Offline -> "Offline" to MaterialTheme.colorScheme.error
                else -> "Ready" to MaterialTheme.colorScheme.onSurfaceVariant
            }
            Text(label, style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}

@Composable
private fun ServerBanner(onOpenSettings: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Set your AEGIS server URL to start chatting.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onOpenSettings) { Text("Settings") }
        }
    }
}

@Composable
private fun EmptyState() {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        LogoPlate(size = 84.dp)
        Spacer(Modifier.height(20.dp))
        Text("AEGIS", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            "Adaptive Engine for General Intelligence & Support",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun MessageItem(message: UiMessage, showRetry: Boolean, onRetry: () -> Unit) {
    if (message.isUser) UserBubble(message) else ModelMessage(message, showRetry, onRetry)
}

@Composable
private fun UserBubble(message: UiMessage) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp),
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                SelectionContainer {
                    Text(
                        message.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                if (message.viaVoice) {
                    Text(
                        "Voice message",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelMessage(message: UiMessage, showRetry: Boolean, onRetry: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var stepsOpen by rememberSaveable(message.id) { mutableStateOf(false) }
    var copied by remember(message.id) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoPlate(size = 20.dp)
            Spacer(Modifier.size(8.dp))
            Text("AEGIS", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            if (!message.modelLabel.isNullOrBlank()) {
                Text(
                    "  ·  ${message.modelLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        if (message.isError) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            SelectionContainer { MarkdownText(message.text) }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!message.isError) {
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(message.text))
                        copied = true
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        AegisIcons.Copy,
                        contentDescription = "Copy response",
                        tint = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (copied) {
                    Text("Copied", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (showRetry) {
                TextButton(onClick = onRetry) { Text("Retry") }
            }
            if (message.activity.isNotEmpty()) {
                TextButton(onClick = { stepsOpen = !stepsOpen }) {
                    Text(if (stepsOpen) "Hide steps" else "Steps (${message.activity.size})")
                }
            }
        }

        AnimatedVisibility(visible = stepsOpen) {
            ActivitySteps(message.activity)
        }
    }
}

@Composable
private fun ActivitySteps(events: List<ActivityEvent>) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            events.forEach { e ->
                Row(verticalAlignment = Alignment.Top) {
                    val dot = when (e.status) {
                        "success" -> StatusGreen
                        "warning" -> StatusAmber
                        "error" -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Box(
                        Modifier
                            .padding(top = 6.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dot)
                    )
                    Spacer(Modifier.size(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = MaterialTheme.typography.labelLarge)
                        if (e.description.isNotBlank()) {
                            Text(
                                e.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        "+${e.t} ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ThinkingIndicator() {
    val transition = rememberInfiniteTransition(label = "thinking")
    Row(verticalAlignment = Alignment.CenterVertically) {
        LogoPlate(size = 20.dp)
        Spacer(Modifier.size(10.dp))
        repeat(3) { i ->
            val a by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 600, delayMillis = i * 150),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "dot$i"
            )
            Box(
                Modifier
                    .padding(end = 6.dp)
                    .size(8.dp)
                    .alpha(a)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        Text(
            "AEGIS is working on it",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PlaybackBar(paused: Boolean, onPause: () -> Unit, onResume: () -> Unit, onStop: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (paused) "Reply paused" else "Playing reply",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = if (paused) onResume else onPause) {
                Icon(
                    if (paused) AegisIcons.Play else AegisIcons.Pause,
                    contentDescription = if (paused) "Resume" else "Pause"
                )
            }
            IconButton(onClick = onStop) { Icon(AegisIcons.Stop, contentDescription = "Stop") }
        }
    }
}

@Composable
private fun InputBar(
    state: ChatUiState,
    onSend: (String) -> Boolean,
    onMic: () -> Unit,
    onCancelRecording: () -> Unit,
    onFinishRecording: () -> Unit
) {
    var text by rememberSaveable { mutableStateOf("") }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        if (state.recording) {
            RecordingBar(state.recordSeconds, onCancelRecording, onFinishRecording)
        } else {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= ChatViewModel.MAX_INPUT_CHARS) text = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Message AEGIS") },
                shape = RoundedCornerShape(26.dp),
                maxLines = 5,
                enabled = !state.sending,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    disabledBorderColor = MaterialTheme.colorScheme.outlineVariant
                )
            )
            Spacer(Modifier.size(8.dp))
            if (text.isBlank()) {
                FilledIconButton(
                    onClick = onMic,
                    enabled = !state.sending,
                    modifier = Modifier.size(52.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                ) { Icon(AegisIcons.Mic, contentDescription = "Record voice message") }
            } else {
                FilledIconButton(
                    onClick = { if (onSend(text)) text = "" },
                    enabled = !state.sending,
                    modifier = Modifier.size(52.dp)
                ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send") }
            }
        }
    }
}

@Composable
private fun RecordingBar(seconds: Int, onCancel: () -> Unit, onFinish: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(26.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error)
            )
            Spacer(Modifier.size(10.dp))
            Text(
                "Recording  %d:%02d".format(seconds / 60, seconds % 60),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onCancel) { Icon(Icons.Default.Close, contentDescription = "Cancel recording") }
            FilledIconButton(onClick = onFinish) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send recording")
            }
        }
    }
}
