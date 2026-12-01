package com.ajaz.aegis.ui.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ajaz.aegis.data.prefs.AppSettings
import com.ajaz.aegis.data.prefs.ModelChoice
import com.ajaz.aegis.data.prefs.MotionMode
import com.ajaz.aegis.data.prefs.ThemeMode
import com.ajaz.aegis.ui.AppViewModelProvider
import com.ajaz.aegis.ui.brand.AegisIcons
import com.ajaz.aegis.ui.components.CircleButton
import com.ajaz.aegis.ui.components.ConfirmDialog
import com.ajaz.aegis.ui.components.LogoMark
import com.ajaz.aegis.ui.components.pressable
import com.ajaz.aegis.ui.theme.Aegis
import com.ajaz.aegis.ui.theme.aegisTween
import kotlinx.coroutines.launch

private enum class Page(val title: String) {
    Root("Settings"), Profile("Profile"), Customize("Customize AEGIS"), Appearance("Appearance"),
    General("General"), Voice("Voice"), Privacy("Privacy & Safety"), About("About AEGIS")
}

private class Entry(val title: String, val section: String, val keywords: String, val page: Page, val icon: ImageVector)

private val index by lazy {
    listOf(
        Entry("Profile", "Profile", "name profession avatar account greeting", Page.Profile, AegisIcons.User),
        Entry("Custom instructions", "Customize AEGIS", "about you preferences personality respond", Page.Customize, AegisIcons.Gift),
        Entry("Model", "Customize AEGIS", "auto gpt fast main brain gemini vision", Page.Customize, AegisIcons.Cpu),
        Entry("Memory", "Customize AEGIS", "remember saved memories forget delete edit clear enable disable", Page.Customize, AegisIcons.Cpu),
        Entry("Account", "Profile", "email sign out logout provider verified session sync", Page.Profile, AegisIcons.User),
        Entry("Theme", "Appearance", "light dark system mode colour color", Page.Appearance, AegisIcons.Sun),
        Entry("Animations", "Appearance", "motion reduced animation movement", Page.Appearance, AegisIcons.Motion),
        Entry("API server URL", "General", "vercel base url endpoint connection test status https", Page.General, AegisIcons.Globe),
        Entry("Message context", "General", "history limit length images", Page.General, AegisIcons.Sliders),
        Entry("Read replies aloud", "Voice", "speak voice input tts speech", Page.Voice, AegisIcons.Speaker),
        Entry("How voice works", "Voice", "microphone whisper voice mode dictate", Page.Voice, AegisIcons.Mic),
        Entry("Stored on this device", "Privacy & Safety", "privacy local data storage", Page.Privacy, AegisIcons.Shield),
        Entry("Export all conversations", "Privacy & Safety", "download backup json", Page.Privacy, AegisIcons.Export),
        Entry("Clear all conversations", "Privacy & Safety", "delete history remove clear local data", Page.Privacy, AegisIcons.Trash),
        Entry("Version", "About AEGIS", "about credits build app information", Page.About, AegisIcons.Info)
    )
}

@Composable
fun SettingsScreen(onClose: () -> Unit, onClearAll: () -> Unit, onExportAll: suspend () -> String?) {
    val vm: SettingsViewModel = viewModel(factory = AppViewModelProvider.Factory)
    val settings by vm.settings.collectAsStateWithLifecycle()
    var stack by rememberSaveable { mutableStateOf(listOf(Page.Root.name)) }
    val page = Page.valueOf(stack.last())
    val colors = Aegis.colors
    val reduced = Aegis.reducedMotion

    fun go(p: Page) { stack = stack + p.name }
    fun back() { if (stack.size > 1) stack = stack.dropLast(1) else onClose() }
    BackHandler { back() }

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                if (reduced) fadeIn(aegisTweenF()) togetherWith fadeOut(aegisTweenF())
                else if (targetState.ordinal > initialState.ordinal || initialState == Page.Root)
                    (slideInHorizontally(tweenF(300)) { it / 6 } + fadeIn(tweenF(300))) togetherWith (slideOutHorizontally(tweenF(300)) { -it / 6 } + fadeOut(tweenF(200)))
                else (slideInHorizontally(tweenF(300)) { -it / 6 } + fadeIn(tweenF(300))) togetherWith (slideOutHorizontally(tweenF(300)) { it / 6 } + fadeOut(tweenF(200)))
            },
            label = "settings"
        ) { p ->
            when (p) {
                Page.Root -> RootPage(settings, onBack = ::back, onGo = ::go)
                Page.Profile -> ProfilePage(settings, vm, ::back)
                Page.Customize -> CustomizePage(settings, vm, ::back)
                Page.Appearance -> AppearancePage(settings, vm, ::back)
                Page.General -> GeneralPage(settings, vm, ::back)
                Page.Voice -> VoicePage(settings, vm, ::back)
                Page.Privacy -> PrivacyPage(onClearAll, onExportAll, ::back)
                Page.About -> AboutPage(::back)
            }
        }
    }
}

private fun <T> tweenF(ms: Int) = androidx.compose.animation.core.tween<T>(ms)
private fun <T> aegisTweenF() = androidx.compose.animation.core.tween<T>(120)

// ----------------------------------------------------------------------------- shared building blocks

@Composable
private fun PageScaffold(title: String, onBack: () -> Unit, bottomSpace: Int = 40, content: @Composable () -> Unit) {
    val colors = Aegis.colors
    Column(Modifier.fillMaxSize().background(colors.bg)) {
        Box(Modifier.statusBarsPadding().height(64.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
            CircleButton(AegisIcons.ArrowLeft, "Back", modifier = Modifier.align(Alignment.CenterStart), onClick = onBack)
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.ink, modifier = Modifier.align(Alignment.Center))
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                content()
                Spacer(Modifier.height(bottomSpace.dp))
            }
        }
    }
}

@Composable
internal fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = Aegis.colors
    Surface(shape = RoundedCornerShape(26.dp), color = colors.surface, border = BorderStroke(1.dp, colors.hairline), modifier = modifier.fillMaxWidth()) {
        Column { content() }
    }
}

@Composable
internal fun Divider() { Box(Modifier.fillMaxWidth().height(1.dp).background(Aegis.colors.hairline)) }

@Composable
internal fun NavRow(icon: ImageVector?, title: String, subtitle: String? = null, value: String? = null, chevron: Boolean = true, onClick: (() -> Unit)? = null) {
    val colors = Aegis.colors
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.pressable { onClick() } else Modifier).padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) { Icon(icon, null, tint = colors.ink); Spacer(Modifier.size(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.5.sp, fontWeight = FontWeight.Medium, color = colors.ink)
            if (subtitle != null) Text(subtitle, fontSize = 13.5.sp, color = colors.muted, lineHeight = 19.sp)
        }
        if (value != null) Text(value, color = colors.muted, fontSize = 14.5.sp)
        if (chevron && onClick != null) { Spacer(Modifier.size(6.dp)); Icon(AegisIcons.ChevronRight, null, tint = colors.muted, modifier = Modifier.size(18.dp)) }
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(text.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, color = Aegis.colors.muted, modifier = Modifier.padding(start = 8.dp, top = 6.dp))
}

@Composable
internal fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Aegis.colors.accentStrong, unfocusedBorderColor = Aegis.colors.hairline,
    focusedTextColor = Aegis.colors.ink, unfocusedTextColor = Aegis.colors.ink, cursorColor = Aegis.colors.accentStrong,
    focusedLabelColor = Aegis.colors.accent, unfocusedLabelColor = Aegis.colors.muted,
    focusedContainerColor = Aegis.colors.bg, unfocusedContainerColor = Aegis.colors.bg
)

@Composable
internal fun PrimaryButton(text: String, enabled: Boolean = true, ghost: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    val colors = Aegis.colors
    val bg = when { danger -> colors.danger; ghost -> colors.btn; else -> colors.navy }
    Text(
        text, color = if (ghost) colors.ink else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg.copy(alpha = if (enabled) 1f else 0.5f)).pressable(enabled = enabled) { onClick() }.padding(horizontal = 22.dp, vertical = 12.dp)
    )
}

@Composable
private fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val colors = Aegis.colors
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(colors.btn).padding(3.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) colors.surface else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(value) }).padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) { Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (on) colors.ink else colors.muted) }
        }
    }
}

@Composable
private fun Avatar(name: String, size: Int, font: Int) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Color(0xFF5CC0F5)), contentAlignment = Alignment.Center) {
        Text((name.trim().firstOrNull()?.uppercaseChar() ?: 'A').toString(), color = Color.White, fontSize = font.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ----------------------------------------------------------------------------- pages

@Composable
private fun RootPage(settings: AppSettings, onBack: () -> Unit, onGo: (Page) -> Unit) {
    val colors = Aegis.colors
    var query by rememberSaveable { mutableStateOf("") }
    val hits = remember(query) {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) emptyList()
        else index.filter { e -> val hay = (e.title + " " + e.section + " " + e.keywords).lowercase(); words.all { hay.contains(it) } }
    }
    Box(Modifier.fillMaxSize()) {
        PageScaffold("Settings", onBack, bottomSpace = 96) {
            if (query.isBlank()) {
                Card {
                    Row(Modifier.fillMaxWidth().pressable { onGo(Page.Profile) }.padding(horizontal = 20.dp, vertical = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(settings.profileName, 68, 32)
                        Spacer(Modifier.size(18.dp))
                        Text(settings.profileName.ifBlank { "Your profile" }, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.ink, modifier = Modifier.weight(1f))
                        Icon(AegisIcons.ChevronRight, null, tint = colors.muted, modifier = Modifier.size(18.dp))
                    }
                }
                Card { NavRow(AegisIcons.Gift, "Customize AEGIS", "Instructions, model and more") { onGo(Page.Customize) } }
                Card {
                    NavRow(AegisIcons.Sun, "Appearance", value = settings.theme.title) { onGo(Page.Appearance) }; Divider()
                    NavRow(AegisIcons.Sliders, "General") { onGo(Page.General) }; Divider()
                    NavRow(AegisIcons.Speaker, "Voice") { onGo(Page.Voice) }; Divider()
                    NavRow(AegisIcons.Shield, "Privacy & Safety") { onGo(Page.Privacy) }; Divider()
                    NavRow(AegisIcons.Info, "About AEGIS") { onGo(Page.About) }
                }
            } else if (hits.isEmpty()) {
                Text("No matching settings", color = colors.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(28.dp))
            } else {
                Card {
                    hits.forEachIndexed { i, h ->
                        if (i > 0) Divider()
                        NavRow(h.icon, h.title, h.section) { query = ""; onGo(h.page) }
                    }
                }
            }
        }
        // search pill at the bottom
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).padding(horizontal = 16.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
            Row(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(50)).background(colors.surface)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(AegisIcons.Search, null, tint = colors.muted, modifier = Modifier.size(19.dp))
                Spacer(Modifier.size(10.dp))
                BasicTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    textStyle = TextStyle(color = colors.ink, fontSize = 16.sp), cursorBrush = SolidColor(colors.accentStrong),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner -> Box { if (query.isEmpty()) Text("Search settings", color = colors.muted, fontSize = 16.sp); inner() } }
                )
                if (query.isNotEmpty()) Box(Modifier.size(32.dp).clip(CircleShape).pressable { query = "" }, contentAlignment = Alignment.Center) {
                    Icon(AegisIcons.Close, "Clear search", tint = colors.muted, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun ProfilePage(s: AppSettings, vm: SettingsViewModel, onBack: () -> Unit) {
    val colors = Aegis.colors
    var name by rememberSaveable(s.profileName) { mutableStateOf(s.profileName) }
    var prof by rememberSaveable(s.profession) { mutableStateOf(s.profession) }
    PageScaffold("Profile", onBack) {
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) { Avatar(name, 84, 40) }
        Card {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it.take(60) }, label = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Used in your greeting and sent to AEGIS so it can address you.", color = colors.muted) })
                OutlinedTextField(prof, { prof = it.take(100) }, label = { Text("Profession / field") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            }
        }
        PrimaryButton("Save profile") { vm.saveProfile(name, prof); onBack() }
        AccountSection(vm)
    }
}

@Composable
private fun CustomizePage(s: AppSettings, vm: SettingsViewModel, onBack: () -> Unit) {
    val colors = Aegis.colors
    var about by rememberSaveable(s.about) { mutableStateOf(s.about) }
    var saved by remember { mutableStateOf(false) }
    PageScaffold("Customize AEGIS", onBack) {
        SectionLabel("Custom instructions")
        Card {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    about, { about = it.take(1500); saved = false }, label = { Text("About you & how AEGIS should respond") }, minLines = 5, maxLines = 9,
                    shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("e.g. I prefer concise answers and simple explanations first.", color = colors.muted) }
                )
                Text("Sent with every message. Saved to your account so it follows you across devices.", fontSize = 12.5.sp, color = colors.muted)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PrimaryButton("Save instructions") { vm.saveAbout(about); saved = true }
            if (saved) Text("Saved", color = colors.success, fontSize = 14.sp)
        }
        SectionLabel("Model")
        Card {
            ModelChoice.entries.forEachIndexed { i, m ->
                if (i > 0) Divider()
                Row(
                    Modifier.fillMaxWidth().selectable(selected = s.model == m, role = Role.RadioButton) { vm.setModel(m) }.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = s.model == m, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = colors.accentStrong, unselectedColor = colors.hairline))
                    Spacer(Modifier.size(14.dp))
                    Column {
                        Text(m.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = colors.ink)
                        Text(m.subtitle, fontSize = 13.sp, color = colors.muted)
                    }
                }
            }
        }
        MemorySection(vm)
    }
}

@Composable
private fun AppearancePage(s: AppSettings, vm: SettingsViewModel, onBack: () -> Unit) {
    val colors = Aegis.colors
    PageScaffold("Appearance", onBack) {
        SectionLabel("Theme")
        Card { Box(Modifier.padding(18.dp)) { Segmented(ThemeMode.entries.map { it to it.title }, s.theme, vm::setTheme) } }
        SectionLabel("Animations")
        Card {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Segmented(MotionMode.entries.map { it to it.title }, s.motion, vm::setMotion)
                Text("Reduced removes movement and keeps only gentle fades. \"System\" follows your device's remove-animations setting.", fontSize = 12.5.sp, color = colors.muted)
            }
        }
    }
}

@Composable
private fun GeneralPage(s: AppSettings, vm: SettingsViewModel, onBack: () -> Unit) {
    val colors = Aegis.colors
    val urlError by vm.urlError.collectAsStateWithLifecycle()
    val test by vm.test.collectAsStateWithLifecycle()
    var url by rememberSaveable(s.baseUrl) { mutableStateOf(s.baseUrl) }
    PageScaffold("General", onBack) {
        SectionLabel("API server")
        Card {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    url, { url = it }, label = { Text("Vercel base URL") }, placeholder = { Text("https://your-project.vercel.app", color = colors.muted) },
                    singleLine = true, isError = urlError != null, shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text(urlError ?: "HTTPS only. The app calls POST <URL>/api/chat.", color = if (urlError != null) colors.danger else colors.muted) }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Save") { vm.saveUrl(url) }
                    PrimaryButton(if (test == TestState.Testing) "Testing…" else "Test connection", enabled = s.baseUrl.isNotBlank() && test != TestState.Testing, ghost = true) { vm.testConnection() }
                }
                when (val t = test) {
                    is TestState.Ok -> Text(t.message, color = colors.success, fontSize = 14.sp)
                    is TestState.Failed -> Text(t.message, color = colors.danger, fontSize = 14.sp)
                    else -> {}
                }
                Text(if (s.baseUrl.isBlank()) "No server configured." else "Saved: ${s.baseUrl}", fontSize = 12.5.sp, color = colors.muted)
                Text("The connection test only checks that the server answers. It does not call any AI model.", fontSize = 12.5.sp, color = colors.muted)
            }
        }
        SectionLabel("Messages")
        Card { NavRow(null, "Context", "The last 20 messages are sent with each request. Messages can be up to 4,000 characters; up to 3 images can be attached.") }
    }
}

@Composable
private fun VoicePage(s: AppSettings, vm: SettingsViewModel, onBack: () -> Unit) {
    val colors = Aegis.colors
    PageScaffold("Voice", onBack) {
        Card {
            Row(Modifier.fillMaxWidth().clickable { vm.setVoiceInputReply(!s.voiceInputReply) }.padding(horizontal = 18.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(AegisIcons.Speaker, null, tint = colors.ink)
                Spacer(Modifier.size(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Read voice-input replies aloud", fontSize = 16.5.sp, fontWeight = FontWeight.Medium, color = colors.ink)
                    Text("When on, replies to the microphone button are also spoken. Voice mode always speaks its replies.", fontSize = 13.5.sp, color = colors.muted)
                }
                Spacer(Modifier.size(10.dp))
                Switch(
                    checked = s.voiceInputReply, onCheckedChange = vm::setVoiceInputReply,
                    colors = SwitchDefaults.colors(checkedTrackColor = colors.accentStrong, checkedThumbColor = Color.White, uncheckedTrackColor = colors.hairline, uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent)
                )
            }
        }
        Card {
            NavRow(
                AegisIcons.Mic, "How voice works",
                "Microphone: dictate a message; AEGIS answers in text.\nVoice mode (waveform button): speak, and AEGIS answers out loud. Speech is transcribed and spoken by the AEGIS server; replies are spoken in English. Recording is limited to 2 minutes."
            )
        }
    }
}

@Composable
private fun PrivacyPage(onClearAll: () -> Unit, onExportAll: suspend () -> String?, onBack: () -> Unit) {
    val colors = Aegis.colors
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var exportText by remember { mutableStateOf("") }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val ok = runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(exportText.toByteArray(Charsets.UTF_8)) } }.isSuccess
            message = if (ok) "Conversations exported." else "Couldn't export the conversations."
        }
    }
    PageScaffold("Privacy & Safety", onBack) {
        Card {
            NavRow(AegisIcons.Shield, "Stored on this device", "Signed in, your conversations, memories and profile are saved to your AEGIS account and cached on this phone. Temporary chats, attached images and files are never saved. Messages are processed by your AEGIS server and its AI providers to produce replies. No provider keys are stored in this app.")
            Divider()
            NavRow(AegisIcons.Mic, "Microphone", "Requested only when you start a voice recording, and released when it ends.")
        }
        SectionLabel("Your data")
        Card {
            NavRow(AegisIcons.Export, "Export all conversations", "Save a JSON backup") {
                scope.launch {
                    val text = onExportAll()
                    if (text == null) message = "There are no conversations to export." else { exportText = text; export.launch("aegis-conversations.json") }
                }
            }
            Divider()
            NavRow(AegisIcons.Trash, "Clear all conversations", "Deletes every saved chat from your account and this device") { confirm = true }
        }
        message?.let { Text(it, color = colors.accent, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp)) }
    }
    if (confirm) ConfirmDialog("Clear all conversations?", "Every saved chat will be deleted from your account and this device. This can't be undone.", "Clear all", danger = true,
        onConfirm = { onClearAll(); confirm = false; message = "All conversations cleared." }, onDismiss = { confirm = false })
}

@Composable
private fun AboutPage(onBack: () -> Unit) {
    val colors = Aegis.colors
    val context = LocalContext.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "2.0.0" }
    PageScaffold("About AEGIS", onBack) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LogoMark(90.dp)
            Text("AEGIS", fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = colors.ink)
            Text("Adaptive Engine for General Intelligence & Support", color = colors.muted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 280.dp))
        }
        Card {
            NavRow(null, "Version", value = version, chevron = false); Divider()
            NavRow(null, "Platform", value = "Android", chevron = false); Divider()
            NavRow(null, "Credits", "Designed and built by Ajaz.")
        }
    }
}
