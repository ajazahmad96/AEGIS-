package com.ajaz.aegis.ui.chat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ajaz.aegis.audio.PlaybackState
import com.ajaz.aegis.ui.brand.AegisIcons
import com.ajaz.aegis.ui.components.CircleButton
import com.ajaz.aegis.ui.components.ConfirmDialog
import com.ajaz.aegis.ui.components.LogoMark
import com.ajaz.aegis.ui.components.PromptDialog
import com.ajaz.aegis.ui.components.pressable
import com.ajaz.aegis.ui.theme.Aegis
import com.ajaz.aegis.ui.theme.aegisTween
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.io.OutputStreamWriter

private fun greetingFor(hour: Int): String = when (hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..20 -> "Good evening"
    else -> "Good night"
}

private fun Modifier.fadeTop(height: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val h = height.toPx()
        drawRect(
            brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = h),
            size = Size(size.width, h), blendMode = BlendMode.DstIn
        )
    }

@Composable
fun ChatScreen(vm: ChatViewModel, onOpenSettings: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val conversations by vm.conversations.collectAsStateWithLifecycle()
    val colors = Aegis.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val reduced = Aegis.reducedMotion

    LaunchedEffect(reduced) { vm.setReducedMotion(reduced) }
    LaunchedEffect(Unit) { vm.events.collect { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it) } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (state.voice.phase == VoicePhase.Listening) vm.closeVoice() }

    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val focus = remember { FocusRequester() }
    var hour by remember { mutableStateOf(LocalTime.now().hour) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); hour = LocalTime.now().hour } }

    // ---- dialogs / menus
    var convoMenu by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var clearOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var exportText by remember { mutableStateOf("") }

    // ---- system launchers
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ChatViewModel.MAX_IMAGES)) { uris ->
        val room = ChatViewModel.MAX_IMAGES - state.pendingImages.size
        vm.addImages(uris.take(room.coerceAtLeast(0)))
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) scope.launch {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { OutputStreamWriter(it, Charsets.UTF_8).use { w -> w.write(exportText) } }
            }.isSuccess
            vm.notify(if (ok) "Conversation exported." else "Couldn't export the conversation.")
        }
    }
    var pendingVoiceMode by remember { mutableStateOf(VoiceMode.Input) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.openVoice(pendingVoiceMode) else vm.notify("Microphone permission is needed for voice.")
    }
    fun startVoice(mode: VoiceMode) {
        pendingVoiceMode = mode
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) vm.openVoice(mode) else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.bg)) {
        val density = LocalDensity.current
        val fullPx = with(density) { maxWidth.toPx() }
        val halfPx = (fullPx * 0.5f).coerceIn(with(density) { 280.dp.toPx() }, with(density) { 440.dp.toPx() }).coerceAtMost(fullPx)
        val drawerW = remember { Animatable(0f) }
        val drawerSpec = aegisTween<Float>(300)
        val progress = (drawerW.value / halfPx).coerceIn(0f, 1f)

        fun animateDrawer(target: Float) { scope.launch { drawerW.animateTo(target, drawerSpec) } }
        fun closeDrawer() = animateDrawer(0f)

        BackHandler(enabled = state.voice.phase != VoicePhase.Hidden) { vm.closeVoice() }
        BackHandler(enabled = drawerW.value > 0f && state.voice.phase == VoicePhase.Hidden) { closeDrawer() }

        // ============================== main content
        Column(Modifier.fillMaxSize()) {
            if (state.isHome) {
                // Home header: menu (overlay) | AEGIS | temporary chat
                Box(Modifier.statusBarsPadding().height(64.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
                    Text("AEGIS", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.ink, modifier = Modifier.align(Alignment.Center))
                    CircleButton(
                        if (state.temporaryMode) AegisIcons.ChatTemp else AegisIcons.Chat,
                        if (state.temporaryMode) "Turn off temporary chat" else "Temporary chat",
                        modifier = Modifier.align(Alignment.CenterEnd),
                        container = if (state.temporaryMode) colors.accentSoft else colors.btn,
                        tint = if (state.temporaryMode) colors.accent else colors.ink
                    ) { vm.toggleTemporaryMode() }
                }
            } else {
                // Chat header: menu (overlay) | new chat + more
                Box(Modifier.statusBarsPadding().height(64.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
                    Row(
                        Modifier.align(Alignment.CenterEnd).height(44.dp).clip(RoundedCornerShape(50)).background(colors.btn).padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircleButton(AegisIcons.EditSquare, "New chat", size = 40.dp, container = Color.Transparent) { vm.newConversation() }
                        Box {
                            CircleButton(AegisIcons.More, "Conversation options", size = 40.dp, container = Color.Transparent) { convoMenu = true }
                            DropdownMenu(expanded = convoMenu, onDismissRequest = { convoMenu = false }, modifier = Modifier.background(colors.surface)) {
                                @Composable fun item(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, danger: Boolean = false, run: () -> Unit) =
                                    DropdownMenuItem(
                                        text = { Text(label, color = if (danger) colors.danger else colors.ink) },
                                        leadingIcon = { Icon(icon, null, tint = if (danger) colors.danger else colors.ink) },
                                        onClick = { convoMenu = false; run() }
                                    )
                                item("Rename", AegisIcons.Pencil) { renameOpen = true }
                                if (state.active?.temporary != true) item(if (state.active?.pinned == true) "Unpin chat" else "Pin chat", AegisIcons.Pin) { vm.togglePinActive() }
                                item("Share conversation", AegisIcons.Share) {
                                    scope.launch {
                                        val text = vm.activeMarkdown() ?: return@launch
                                        val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text); putExtra(Intent.EXTRA_SUBJECT, vm.activeTitle()) }
                                        context.startActivity(Intent.createChooser(send, "Share conversation"))
                                    }
                                }
                                item("Export conversation", AegisIcons.Export) {
                                    scope.launch {
                                        exportText = vm.activeMarkdown() ?: return@launch
                                        val safe = vm.activeTitle().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "conversation" }
                                        exportLauncher.launch("aegis-$safe.md")
                                    }
                                }
                                item("Clear conversation", AegisIcons.Eraser) { clearOpen = true }
                                item("Delete conversation", AegisIcons.Trash, danger = true) { deleteOpen = true }
                            }
                        }
                    }
                }
            }

            // ---- body
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (state.isHome && !state.sending) {
                    Welcome(greetingFor(hour), state.profileName, state.temporaryMode, !state.serverConfigured, onOpenSettings, Modifier.fillMaxSize())
                } else {
                    val listState = rememberLazyListState()
                    MessageList(
                        state = state, listState = listState,
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 16.dp),
                        onRetry = vm::retry, onRegenerate = vm::regenerate,
                        onEdit = { t -> field = TextFieldValue(t, TextRange(t.length)); runCatching { focus.requestFocus() } },
                        modifier = Modifier.fillMaxSize().widthIn(max = 760.dp).align(Alignment.TopCenter).fadeTop(28.dp)
                    )
                }
            }

            // ---- dock: quick actions (Home) + composer
            Column(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).padding(horizontal = 14.dp).padding(top = 6.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (state.isHome && field.text.isEmpty() && state.pendingImages.isEmpty()) {
                    QuickActions(Modifier.widthIn(max = 760.dp).fillMaxWidth()) { prompt ->
                        field = TextFieldValue(prompt, TextRange(prompt.length)); runCatching { focus.requestFocus() }
                    }
                }
                Composer(
                    value = field, onValueChange = { field = it }, card = !state.isHome, generating = state.generating,
                    images = state.pendingImages, onRemoveImage = vm::removeImage,
                    onPickImages = {
                        if (state.pendingImages.size >= ChatViewModel.MAX_IMAGES) vm.notify("You can attach up to ${ChatViewModel.MAX_IMAGES} images.")
                        else imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onMic = { startVoice(VoiceMode.Input) }, onVoiceMode = { startVoice(VoiceMode.Conversation) },
                    onSend = { if (vm.sendText(field.text)) field = TextFieldValue() },
                    onStop = vm::stop, focusRequester = focus,
                    modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()
                )
            }
        }

        // ============================== drawer layer
        if (drawerW.value > 0f) {
            Box(
                Modifier.fillMaxSize().background(colors.scrim.copy(alpha = colors.scrim.alpha * progress))
                    .pointerInput(Unit) { detectTap { closeDrawer() } }
            )
        }
        val dwDp = with(density) { drawerW.value.toDp() }
        Box(
            Modifier.fillMaxHeight().width(dwDp).clipToBounds().background(colors.bg)
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { d -> scope.launch { drawerW.snapTo((drawerW.value + d).coerceIn(0f, fullPx)) } },
                    onDragStopped = { v ->
                        val stops = listOf(0f, halfPx, fullPx)
                        val cur = drawerW.value
                        val target = when {
                            v > 1200f -> stops.firstOrNull { it > cur + 8f } ?: fullPx
                            v < -1200f -> stops.lastOrNull { it < cur - 8f } ?: 0f
                            else -> stops.minByOrNull { kotlin.math.abs(it - cur) } ?: 0f
                        }
                        scope.launch { drawerW.animateTo(target, drawerSpec) }
                    }
                )
        ) {
            DrawerContent(
                conversations = conversations, activeId = state.active?.id,
                onOpen = { id -> vm.openConversation(id); field = TextFieldValue(); closeDrawer() },
                onNewChat = { vm.newConversation(); field = TextFieldValue(); closeDrawer() },
                onSettings = { closeDrawer(); onOpenSettings() },
                modifier = Modifier.requiredWidth(maxOf(dwDp, 280.dp)).fillMaxHeight()
            )
        }

        // hamburger <-> back arrow, always above the drawer
        Box(
            Modifier.statusBarsPadding().padding(start = 16.dp, top = 10.dp).size(44.dp).clip(androidx.compose.foundation.shape.CircleShape)
                .background(colors.btn).pressable { if (drawerW.value > 0f) closeDrawer() else animateDrawer(halfPx) },
            contentAlignment = Alignment.Center
        ) {
            Icon(AegisIcons.Menu, "Open menu", tint = colors.ink, modifier = Modifier.graphicsLayer { alpha = 1f - progress; rotationZ = -70f * progress })
            Icon(AegisIcons.ArrowLeft, "Close menu", tint = colors.ink, modifier = Modifier.graphicsLayer { alpha = progress; rotationZ = 70f * (1f - progress) })
        }

        // ============================== voice + feedback layers
        VoiceOverlay(
            voice = state.voice, onClose = vm::closeVoice, onSend = vm::finishVoice, onSpeakAgain = vm::speakAgain,
            onStopGenerating = vm::stop, onStopSpeaking = vm::stopPlayback
        )
        if (state.playback != PlaybackState.Idle && state.voice.phase == VoicePhase.Hidden) {
            Row(
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 150.dp)
                    .clip(RoundedCornerShape(50)).background(colors.surface2).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (state.playback == PlaybackState.Paused) "Reply paused" else "Playing reply", color = colors.ink, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 12.dp, end = 4.dp))
                CircleButton(if (state.playback == PlaybackState.Paused) AegisIcons.Play else AegisIcons.Pause, if (state.playback == PlaybackState.Paused) "Resume" else "Pause", size = 40.dp, container = Color.Transparent) {
                    if (state.playback == PlaybackState.Paused) vm.resumePlayback() else vm.pausePlayback()
                }
                CircleButton(AegisIcons.Stop, "Stop", size = 40.dp, container = Color.Transparent) { vm.stopPlayback() }
            }
        }
        SnackbarHost(
            snackbar, modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 120.dp)
        ) { data -> Snackbar(data, shape = RoundedCornerShape(50), containerColor = colors.ink, contentColor = colors.bg) }

        if (renameOpen) PromptDialog("Rename conversation", state.active?.title.orEmpty(), onConfirm = { vm.renameActive(it); renameOpen = false }, onDismiss = { renameOpen = false })
        if (clearOpen) ConfirmDialog("Clear this conversation?", "All messages will be removed. The chat stays in your history.", "Clear", danger = true,
            onConfirm = { vm.clearActive(); clearOpen = false }, onDismiss = { clearOpen = false })
        if (deleteOpen) ConfirmDialog("Delete this conversation?", "This can't be undone.", "Delete", danger = true,
            onConfirm = { vm.deleteActive(); deleteOpen = false }, onDismiss = { deleteOpen = false })
    }
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.detectTap(onTap: () -> Unit) {
    detectTapGestures(onTap = { onTap() })
}

@Composable
private fun Welcome(greeting: String, name: String, temporary: Boolean, needsServer: Boolean, onSetup: () -> Unit, modifier: Modifier) {
    val colors = Aegis.colors
    Column(modifier.padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        LogoMark(128.dp)
        Spacer(Modifier.height(30.dp))
        Text(if (name.isBlank()) greeting else "$greeting, $name", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = colors.ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text("How can I help you today?", fontSize = 18.sp, color = colors.muted, textAlign = TextAlign.Center)
        if (needsServer) {
            Spacer(Modifier.height(16.dp))
            Text(
                "Connect to your AEGIS server", color = colors.accent, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(colors.accentSoft).pressable { onSetup() }.padding(horizontal = 16.dp, vertical = 9.dp)
            )
        }
        if (temporary) {
            Spacer(Modifier.height(14.dp))
            Row(Modifier.clip(RoundedCornerShape(50)).background(colors.accentSoft).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(AegisIcons.ChatTemp, null, tint = colors.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text("Temporary chat · not saved", style = MaterialTheme.typography.bodySmall, color = colors.accent)
            }
        }
    }
}

@Composable
private fun QuickActions(modifier: Modifier, onPick: (String) -> Unit) {
    val colors = Aegis.colors
    Column(modifier.padding(start = 8.dp, bottom = 8.dp)) {
        listOf(
            Triple(AegisIcons.Graduation, "Learn something", "I want to learn something new. Teach me about "),
            Triple(AegisIcons.Image, "Create an image", "Help me create an image of "),
            Triple(AegisIcons.Pencil, "Write or edit", "Help me write or edit: ")
        ).forEach { (icon, label, prompt) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).pressable { onPick(prompt) }.padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, tint = colors.muted)
                Spacer(Modifier.size(16.dp))
                Text(label, fontSize = 17.sp, color = colors.muted)
            }
        }
    }
}
