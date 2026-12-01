package com.ajaz.aegis.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ajaz.aegis.data.auth.AuthState
import com.ajaz.aegis.data.cloud.Memory
import com.ajaz.aegis.data.cloud.SyncState
import com.ajaz.aegis.data.cloud.SyncStatus
import com.ajaz.aegis.ui.brand.AegisIcons
import com.ajaz.aegis.ui.components.ConfirmDialog
import com.ajaz.aegis.ui.components.pressable
import com.ajaz.aegis.ui.theme.Aegis

private fun syncText(s: SyncStatus): String {
    val n = s.pending
    val changes = "$n change${if (n == 1) "" else "s"}"
    return when {
        s.state == SyncState.Offline -> "Offline. $changes will sync when you’re back online. Tap to retry."
        s.state == SyncState.Syncing -> "Syncing…"
        s.state == SyncState.Error -> if (n > 0) "Couldn’t sync $changes. Will retry automatically. Tap to retry." else "Some changes couldn’t be synced. Tap to retry."
        n > 0 -> "$changes waiting to sync. Tap to sync now."
        s.lastSync > 0 -> "Up to date. Tap to sync now."
        else -> "Tap to sync now."
    }
}

/** Account information inside the existing Profile page (always the real signed-in session). */
@Composable
internal fun AccountSection(vm: SettingsViewModel) {
    val colors = Aegis.colors
    val auth by vm.authState.collectAsStateWithLifecycle()
    val sync by vm.syncStatus.collectAsStateWithLifecycle()
    val account = (auth as? AuthState.SignedIn)?.account
    var step by remember { mutableStateOf(0) } // 0 none, 1 confirm sign-out, 2 unsynced warning

    SectionLabel("Account")
    Card {
        NavRow(AegisIcons.User, "Email", subtitle = account?.email ?: "Not signed in", chevron = false)
        Divider()
        NavRow(AegisIcons.Globe, "Sign-in method", value = account?.provider ?: "—", chevron = false)
        Divider()
        NavRow(AegisIcons.Shield, "Email verification", value = if (account?.verified == true) "Verified" else "Not verified", chevron = false)
        Divider()
        NavRow(AegisIcons.Info, "Session", subtitle = "Signed in on this phone. Stays signed in after you close the app or restart the phone.", chevron = false)
        Divider()
        NavRow(AegisIcons.Refresh, "Sync", subtitle = syncText(sync), chevron = false, onClick = vm::syncNow)
    }
    PrimaryButton("Sign out", danger = true) { step = 1 }
    Text("Signing out here only ends the session on this phone. Your other devices stay signed in.", fontSize = 12.5.sp, color = colors.muted, modifier = Modifier.padding(horizontal = 8.dp))

    if (step == 1) ConfirmDialog(
        "Sign out of AEGIS?", "This signs you out on this phone only. Your chats and memories stay in your account, and your other devices stay signed in.", "Sign out",
        onConfirm = { step = 0; vm.logout(force = false, onUnsynced = { step = 2 }) }, onDismiss = { step = 0 }
    )
    if (step == 2) ConfirmDialog(
        "Some changes haven’t synced", "Signing out now will discard changes that haven’t been uploaded yet.", "Sign out anyway", danger = true,
        onConfirm = { step = 0; vm.logout(force = true) }, onDismiss = { step = 0 }
    )
}

/** Memory management inside the existing Customize AEGIS page. */
@Composable
internal fun MemorySection(vm: SettingsViewModel) {
    val colors = Aegis.colors
    val context = LocalContext.current
    val on by vm.memoryEnabled.collectAsStateWithLifecycle()
    val ui by vm.memories.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Memory?>(null) }
    var deleting by remember { mutableStateOf<Memory?>(null) }
    var clearing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.loadMemories() }
    LaunchedEffect(Unit) { vm.events.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() } }

    SectionLabel("Memory")
    Card {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Use memory", fontSize = 16.5.sp, fontWeight = FontWeight.Medium, color = colors.ink)
                Text(
                    if (on) "Memory is on. AEGIS can save lasting preferences and use relevant ones in later chats."
                    else "Memory is off. AEGIS won’t save or use memories. Existing ones are kept until you delete them.",
                    fontSize = 13.5.sp, color = colors.muted, lineHeight = 19.sp
                )
            }
            Spacer(Modifier.size(12.dp))
            Switch(checked = on, onCheckedChange = vm::setMemoryEnabled, colors = SwitchDefaults.colors(checkedTrackColor = colors.accentStrong))
        }
    }
    SectionLabel("Saved memories")
    Card {
        when (val u = ui) {
            MemoryUi.Loading -> Text("Loading…", color = colors.muted, modifier = Modifier.padding(18.dp))
            is MemoryUi.Failed -> Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(u.message, color = colors.danger, fontSize = 14.sp)
                PrimaryButton("Try again", ghost = true) { vm.loadMemories() }
            }
            is MemoryUi.Loaded -> if (u.items.isEmpty()) {
                Text("No memories yet. AEGIS saves only lasting, useful things you tell it.", color = colors.muted, fontSize = 14.sp, modifier = Modifier.padding(18.dp))
            } else u.items.forEachIndexed { i, m ->
                if (i > 0) Divider()
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.content, fontSize = 15.sp, color = colors.ink, lineHeight = 21.sp)
                        Text(m.category, fontSize = 12.5.sp, color = colors.muted)
                    }
                    Box(Modifier.size(40.dp).clip(CircleShape).pressable { editing = m }, contentAlignment = Alignment.Center) {
                        Icon(AegisIcons.Pencil, "Edit memory", tint = colors.muted, modifier = Modifier.size(19.dp))
                    }
                    Box(Modifier.size(40.dp).clip(CircleShape).pressable { deleting = m }, contentAlignment = Alignment.Center) {
                        Icon(AegisIcons.Trash, "Delete memory", tint = colors.danger, modifier = Modifier.size(19.dp))
                    }
                }
            }
        }
    }
    if ((ui as? MemoryUi.Loaded)?.items?.isNotEmpty() == true) PrimaryButton("Clear all memories", danger = true) { clearing = true }
    Text(
        "Memories are separate from chat history. They are saved to your account, shared with the web app, and never created in temporary chats or from attached images.",
        fontSize = 12.5.sp, color = colors.muted, modifier = Modifier.padding(horizontal = 8.dp)
    )

    editing?.let { m ->
        var text by remember(m.id) { mutableStateOf(m.content) }
        AlertDialog(
            onDismissRequest = { editing = null }, containerColor = colors.surface, shape = RoundedCornerShape(24.dp),
            title = { Text("Edit memory", color = colors.ink) },
            text = { OutlinedTextField(text, { text = it.take(500) }, minLines = 3, maxLines = 8, shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { if (text.isNotBlank()) { vm.updateMemory(m.id, text); editing = null } }) { Text("Save", color = colors.accent) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel", color = colors.muted) } }
        )
    }
    deleting?.let { m ->
        ConfirmDialog("Delete this memory?", m.content.take(160), "Delete", danger = true, onConfirm = { vm.deleteMemory(m.id); deleting = null }, onDismiss = { deleting = null })
    }
    if (clearing) ConfirmDialog(
        "Clear all memories?", "Every saved memory will be deleted from your account on all devices. Your chats are not affected.", "Clear all", danger = true,
        onConfirm = { vm.clearMemories(); clearing = false }, onDismiss = { clearing = false }
    )
}
