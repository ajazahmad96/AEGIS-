package com.ajaz.aegis.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ajaz.aegis.data.local.ConversationEntity
import com.ajaz.aegis.ui.brand.AegisIcons
import com.ajaz.aegis.ui.components.CircleButton
import com.ajaz.aegis.ui.components.pressable
import com.ajaz.aegis.ui.theme.Aegis

/**
 * Drawer content (shared by Home and Chat). Header: wordmark + search. One simple list of previous
 * conversations (pinned first, then newest first), no date sections. Footer: Chat pill + Settings.
 * The hamburger/back button that controls it lives in ChatScreen so it can stay on top while open.
 */
@Composable
fun DrawerContent(
    conversations: List<ConversationEntity>,
    activeId: Long?,
    onOpen: (Long) -> Unit,
    onNewChat: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = Aegis.colors
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val shown = remember(conversations, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) conversations else conversations.filter { it.title.lowercase().contains(q) }
    }

    Column(modifier.background(colors.bg)) {
        Row(
            Modifier.statusBarsPadding().height(64.dp).fillMaxWidth().padding(start = 76.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("AEGIS", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = colors.ink)
            CircleButton(
                if (searchOpen) AegisIcons.Close else AegisIcons.Search,
                if (searchOpen) "Close search" else "Search conversations"
            ) { searchOpen = !searchOpen; if (!searchOpen) query = "" }
        }
        AnimatedVisibility(searchOpen, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Row(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(50)).background(colors.btn).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(AegisIcons.Search, null, tint = colors.muted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(10.dp))
                BasicTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    textStyle = TextStyle(color = colors.ink, fontSize = 16.sp), cursorBrush = SolidColor(colors.accentStrong),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    decorationBox = { inner -> Box { if (query.isEmpty()) Text("Search conversations", color = colors.muted, fontSize = 16.sp); inner() } }
                )
            }
            androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        }
        if (shown.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(28.dp), contentAlignment = Alignment.TopCenter) {
                Text(if (query.isBlank()) "No previous conversations" else "No matching conversations", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp)) {
                items(shown, key = { it.id }) { c ->
                    val active = c.id == activeId
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(if (active) colors.accentSoft else Color.Transparent)
                            .pressable { onOpen(c.id) }.padding(horizontal = 12.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            c.title, fontSize = 16.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (active) colors.accent else colors.ink, fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )
                        if (c.pinned) Icon(AegisIcons.Pin, "Pinned", tint = colors.muted, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                Modifier.height(52.dp).clip(RoundedCornerShape(50)).background(colors.navy).pressable { onNewChat() }.padding(start = 18.dp, end = 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(AegisIcons.EditSquare, null, tint = Color.White)
                Spacer(Modifier.size(10.dp))
                Text("Chat", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            CircleButton(AegisIcons.Settings, "Settings", onClick = onSettings)
        }
    }
}
