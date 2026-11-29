package com.ajaz.aegis.ui.chat

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ajaz.aegis.ui.brand.AegisIcons
import com.ajaz.aegis.ui.components.pressable
import com.ajaz.aegis.ui.theme.Aegis
import com.ajaz.aegis.ui.theme.aegisTween

enum class ActionState { Voice, Send, Stop }

/**
 * One composer for Home (single-line pill) and Chat (card). The text field is a movable
 * composable, so focus, cursor and keyboard survive the pill <-> card change.
 * Dynamic action button: Send (text) / Stop (generating) / Voice mode (empty).
 */
@Composable
fun Composer(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    card: Boolean,
    generating: Boolean,
    images: List<PendingImage>,
    onRemoveImage: (Long) -> Unit,
    onPickImages: () -> Unit,
    onMic: () -> Unit,
    onVoiceMode: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    val colors = Aegis.colors
    val hasContent = value.text.isNotBlank() || images.isNotEmpty()
    val actionState = when {
        generating -> ActionState.Stop
        hasContent -> ActionState.Send
        else -> ActionState.Voice
    }
    var lines by remember { mutableIntStateOf(1) }
    var focused by remember { mutableStateOf(false) }
    val expanded = card || lines > 1
    var plusMenu by remember { mutableStateOf(false) }

    val curValue by rememberUpdatedState(value)
    val curChange by rememberUpdatedState(onValueChange)
    val curCard by rememberUpdatedState(card)
    val field = remember {
        movableContentOf { mod: Modifier ->
            // read the live theme/state inside the movable content so it never goes stale
            val c = Aegis.colors
            val style = TextStyle(color = c.ink, fontSize = 17.sp, lineHeight = 24.sp)
            BasicTextField(
                value = curValue,
                onValueChange = { v -> if (v.text.length <= ChatViewModel.MAX_INPUT_CHARS) curChange(v) },
                textStyle = style,
                cursorBrush = SolidColor(c.accentStrong),
                maxLines = 6,
                onTextLayout = { lines = it.lineCount },
                modifier = mod.focusRequester(focusRequester).onFocusChanged { focused = it.isFocused },
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (curValue.text.isEmpty()) Text(if (curCard) "Message AEGIS" else "Ask AEGIS", style = style, color = c.muted)
                        inner()
                    }
                }
            )
        }
    }

    Column(modifier) {
        if (images.isNotEmpty()) {
            Row(Modifier.padding(start = 6.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                images.forEach { img ->
                    Box(Modifier.size(58.dp).clip(RoundedCornerShape(14.dp))) {
                        Image(img.thumb, contentDescription = "Attached image", contentScale = ContentScale.Crop, modifier = Modifier.size(58.dp))
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(3.dp).size(20.dp).clip(CircleShape).background(Color(0xB30F1620))
                                .pressable { onRemoveImage(img.id) },
                            contentAlignment = Alignment.Center
                        ) { Icon(AegisIcons.Close, "Remove image", tint = Color.White, modifier = Modifier.size(12.dp)) }
                    }
                }
            }
        }
        if (value.text.length >= 3400) {
            Text("${value.text.length}/${ChatViewModel.MAX_INPUT_CHARS}", style = MaterialTheme.typography.labelSmall, color = colors.muted,
                modifier = Modifier.align(Alignment.End).padding(end = 14.dp, bottom = 4.dp))
        }
        Surface(
            shape = RoundedCornerShape(if (expanded) 28.dp else 32.dp),
            color = colors.surface,
            shadowElevation = 6.dp,
            border = BorderStroke(1.dp, if (focused) colors.accentStrong else colors.hairline),
            modifier = Modifier.fillMaxWidth().animateContentSize(aegisTween(220))
        ) {
            val plus: @Composable () -> Unit = {
                Box {
                    Box(Modifier.size(42.dp).clip(CircleShape).pressable { plusMenu = true }, contentAlignment = Alignment.Center) {
                        Icon(AegisIcons.Plus, "Add attachment", tint = colors.ink)
                    }
                    DropdownMenu(expanded = plusMenu, onDismissRequest = { plusMenu = false }, modifier = Modifier.background(colors.surface)) {
                        DropdownMenuItem(
                            text = { Text("Photos & images", color = colors.ink) },
                            leadingIcon = { Icon(AegisIcons.Image, null, tint = colors.ink) },
                            onClick = { plusMenu = false; onPickImages() }
                        )
                    }
                }
            }
            val mic: @Composable () -> Unit = {
                if (!hasContent) Box(
                    Modifier.size(42.dp).clip(CircleShape).alpha(if (generating) 0.4f else 1f).pressable(enabled = !generating) { onMic() },
                    contentAlignment = Alignment.Center
                ) { Icon(AegisIcons.Mic, "Voice input", tint = colors.ink) }
            }
            val action: @Composable () -> Unit = {
                val bg = when (actionState) { ActionState.Send -> colors.navy; ActionState.Stop -> colors.ink; ActionState.Voice -> colors.accentStrong }
                val fg = if (actionState == ActionState.Stop) colors.bg else Color.White
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(bg).pressable {
                        when (actionState) { ActionState.Send -> onSend(); ActionState.Stop -> onStop(); ActionState.Voice -> onVoiceMode() }
                    },
                    contentAlignment = Alignment.Center
                ) {
                    Crossfade(actionState, animationSpec = aegisTween(180), label = "action") { st ->
                        Icon(
                            when (st) { ActionState.Send -> AegisIcons.ArrowUp; ActionState.Stop -> AegisIcons.Stop; ActionState.Voice -> AegisIcons.Wave },
                            when (st) { ActionState.Send -> "Send message"; ActionState.Stop -> "Stop generating"; ActionState.Voice -> "Voice mode" },
                            tint = fg
                        )
                    }
                }
            }
            if (expanded) {
                Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 8.dp)) {
                    field(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp))
                    Spacer(Modifier.size(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        plus(); Spacer(Modifier.weight(1f)); mic(); Spacer(Modifier.width(4.dp)); action()
                    }
                }
            } else {
                Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    plus()
                    field(Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 12.dp))
                    mic(); Spacer(Modifier.width(4.dp)); action()
                }
            }
        }
    }
}
