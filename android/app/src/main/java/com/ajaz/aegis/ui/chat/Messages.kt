package com.ajaz.aegis.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ajaz.aegis.data.remote.ActivityEvent
import com.ajaz.aegis.ui.brand.AegisIcons
import com.ajaz.aegis.ui.components.LogoMark
import com.ajaz.aegis.ui.components.pressable
import com.ajaz.aegis.ui.theme.Aegis
import kotlinx.coroutines.delay

@Composable
fun MessageList(
    state: ChatUiState,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onRetry: () -> Unit,
    onRegenerate: () -> Unit,
    onEdit: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val lastId = state.messages.lastOrNull()?.id
    val count = state.messages.size + if (state.sending) 1 else 0
    // keep the newest content in view (and follow the reveal while it grows)
    LaunchedEffect(count) { if (count > 0) listState.animateScrollToItem(count - 1) }
    LaunchedEffect(state.revealChars / 80) {
        if (state.revealingId != null) {
            val info = listState.layoutInfo
            if (info.visibleItemsInfo.lastOrNull()?.index == info.totalItemsCount - 1) listState.scrollBy(10000f)
        }
    }
    LazyColumn(
        state = listState, modifier = modifier, contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(state.messages, key = { it.id }) { m ->
            Box(Modifier.fillMaxWidth()) {
                if (m.isUser) UserBubble(m, onEdit, enabled = !state.generating)
                else AiMessage(
                    m,
                    shownText = if (m.id == state.revealingId) m.text.take(state.revealChars) else m.text,
                    revealing = m.id == state.revealingId,
                    showRetry = m.isError && m.id == lastId && !state.generating,
                    showRegenerate = !m.isError && m.id == lastId && !state.generating,
                    onRetry = onRetry, onRegenerate = onRegenerate
                )
            }
        }
        if (state.sending) item(key = "thinking") { ThinkingRow() }
    }
}

@Composable
private fun UserBubble(m: UiMessage, onEdit: (String) -> Unit, enabled: Boolean) {
    val colors = Aegis.colors
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Surface(
            color = colors.bubbleBg, shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp),
            border = BorderStroke(1.dp, colors.bubbleBorder), modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                if (m.imageCount > 0) Text(
                    if (m.imageCount > 1) "${m.imageCount} images attached" else "Image attached",
                    style = MaterialTheme.typography.labelSmall, color = colors.muted, modifier = Modifier.padding(bottom = 4.dp)
                )
                SelectionContainer { Text(m.text, style = MaterialTheme.typography.bodyLarge, color = colors.ink) }
                if (m.viaVoice) Text("Voice message", style = MaterialTheme.typography.labelSmall, color = colors.muted, modifier = Modifier.padding(top = 4.dp))
            }
        }
        Box(
            Modifier.padding(top = 4.dp).size(34.dp).clip(CircleShape).alpha(if (enabled) 1f else 0.4f).pressable(enabled = enabled) { onEdit(m.text) },
            contentAlignment = Alignment.Center
        ) { Icon(AegisIcons.Pencil, "Edit message", tint = colors.muted, modifier = Modifier.size(17.dp)) }
    }
}

@Composable
private fun AiMessage(
    m: UiMessage, shownText: String, revealing: Boolean, showRetry: Boolean, showRegenerate: Boolean,
    onRetry: () -> Unit, onRegenerate: () -> Unit
) {
    val colors = Aegis.colors
    val clipboard = LocalClipboardManager.current
    var stepsOpen by rememberSaveable(m.id) { mutableStateOf(false) }
    var copied by remember(m.id) { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1800); copied = false } }

    Column(Modifier.fillMaxWidth()) {
        if (m.activity.isNotEmpty() && !m.isError) {
            ThinkingToggle(m.activity, stepsOpen) { stepsOpen = !stepsOpen }
            Spacer(Modifier.size(8.dp))
        }
        if (m.isError) {
            Surface(color = colors.danger.copy(alpha = 0.12f), shape = RoundedCornerShape(16.dp)) {
                Text(m.text, style = MaterialTheme.typography.bodyMedium, color = colors.danger, modifier = Modifier.padding(14.dp))
            }
        } else {
            // plain text on the page, no bubble
            SelectionContainer { MarkdownText(shownText, streaming = revealing) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            if (!m.isError && !revealing) {
                Box(Modifier.size(38.dp).clip(CircleShape).pressable { clipboard.setText(AnnotatedString(m.text)); copied = true }, contentAlignment = Alignment.Center) {
                    Icon(if (copied) AegisIcons.Check else AegisIcons.Copy, "Copy reply", tint = if (copied) colors.success else colors.muted, modifier = Modifier.size(18.dp))
                }
                if (showRegenerate) Box(Modifier.size(38.dp).clip(CircleShape).pressable { onRegenerate() }, contentAlignment = Alignment.Center) {
                    Icon(AegisIcons.Refresh, "Regenerate reply", tint = colors.muted, modifier = Modifier.size(18.dp))
                }
                if (!m.modelLabel.isNullOrBlank()) Text(
                    m.modelLabel, style = MaterialTheme.typography.labelSmall, color = colors.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp)
                )
            }
            if (showRetry) TextButton(onClick = onRetry) { Text("Retry", color = colors.accent) }
        }
    }
}

@Composable
private fun ThinkingToggle(events: List<ActivityEvent>, open: Boolean, onToggle: () -> Unit) {
    val colors = Aegis.colors
    val failed = events.none { it.type == "complete" }
    Column {
        Surface(
            shape = RoundedCornerShape(50), color = colors.surface, border = BorderStroke(1.dp, if (open) colors.accent else colors.hairline),
            modifier = Modifier.clip(RoundedCornerShape(50)).pressable { onToggle() }
        ) {
            Row(Modifier.padding(start = 12.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (failed) AegisIcons.Warning else AegisIcons.Check, null, tint = if (failed) colors.warning else colors.success, modifier = Modifier.size(15.dp))
                Spacer(Modifier.size(7.dp))
                Text(if (open) "Hide thinking" else "Show thinking", style = MaterialTheme.typography.labelLarge, color = if (open) colors.ink else colors.muted)
            }
        }
        AnimatedVisibility(visible = open, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Surface(
                shape = RoundedCornerShape(14.dp), color = colors.surface, border = BorderStroke(1.dp, colors.hairline),
                modifier = Modifier.padding(top = 8.dp).widthIn(max = 380.dp)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("STEPS", style = MaterialTheme.typography.labelSmall, color = colors.muted)
                    events.forEach { e ->
                        Row(verticalAlignment = Alignment.Top) {
                            val dot = when (e.status) { "success" -> colors.success; "warning" -> colors.warning; "error" -> colors.danger; else -> colors.accent }
                            Box(Modifier.padding(top = 7.dp).size(8.dp).clip(CircleShape).background(dot))
                            Spacer(Modifier.size(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.title, style = MaterialTheme.typography.labelLarge, color = colors.ink)
                                if (e.description.isNotBlank()) Text(e.description, style = MaterialTheme.typography.bodySmall, color = colors.muted)
                            }
                            Text("+${e.t} ms", style = MaterialTheme.typography.labelSmall, color = colors.muted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThinkingRow() {
    val colors = Aegis.colors
    val transition = rememberInfiniteTransition(label = "thinking")
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
        repeat(3) { i ->
            val a by transition.animateFloat(
                initialValue = 0.25f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(550, delayMillis = i * 140), RepeatMode.Reverse), label = "dot$i"
            )
            Box(Modifier.padding(end = 6.dp).size(8.dp).alpha(if (Aegis.reducedMotion) 0.7f else a).clip(CircleShape).background(colors.accent))
        }
        Text("AEGIS is thinking", style = MaterialTheme.typography.labelSmall, color = colors.muted, modifier = Modifier.padding(start = 4.dp))
    }
}
