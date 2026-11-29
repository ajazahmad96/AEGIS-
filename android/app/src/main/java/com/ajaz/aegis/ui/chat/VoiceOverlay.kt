package com.ajaz.aegis.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ajaz.aegis.ui.brand.AegisIcons
import com.ajaz.aegis.ui.components.CircleButton
import com.ajaz.aegis.ui.components.LogoMark
import com.ajaz.aegis.ui.components.pressable
import com.ajaz.aegis.ui.theme.Aegis

/**
 * Full-screen voice experience, shared by the microphone button (voice input: reply arrives as text)
 * and the waveform button (voice mode: reply is spoken).
 * States: Listening -> Thinking -> Speaking -> Done (Your turn) / Error.
 */
@Composable
fun VoiceOverlay(
    voice: VoiceUi,
    onClose: () -> Unit,
    onSend: () -> Unit,
    onSpeakAgain: () -> Unit,
    onStopGenerating: () -> Unit,
    onStopSpeaking: () -> Unit
) {
    val colors = Aegis.colors
    AnimatedVisibility(visible = voice.phase != VoicePhase.Hidden, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.fillMaxSize().background(colors.bg).pointerInput(Unit) { /* swallow touches */ },
            contentAlignment = Alignment.Center
        ) {
            CircleButton(AegisIcons.Close, "Close voice", modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 16.dp, top = 10.dp), onClick = onClose)

            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 28.dp)) {
                Orb(voice.phase)
                Spacer(Modifier.height(26.dp))
                Bars(voice.phase)
                Spacer(Modifier.height(22.dp))
                val (title, sub) = when (voice.phase) {
                    VoicePhase.Listening -> "Listening…" to "Speak naturally. Tap Send when you're done."
                    VoicePhase.Thinking -> "Thinking…" to "AEGIS is preparing a reply."
                    VoicePhase.Speaking -> "Speaking…" to voice.message.ifBlank { "The full reply is also in the chat." }
                    VoicePhase.Done -> "Your turn" to voice.message.ifBlank { "Tap to speak again, or close to read the chat." }
                    VoicePhase.Error -> "That didn't work" to voice.message.ifBlank { "Please try again." }
                    VoicePhase.Hidden -> "" to ""
                }
                Text(title, style = MaterialTheme.typography.headlineSmall, color = colors.ink)
                Spacer(Modifier.height(8.dp))
                Text(sub, style = MaterialTheme.typography.bodyMedium, color = colors.muted, textAlign = TextAlign.Center, modifier = Modifier.height(44.dp))
                if (voice.phase == VoicePhase.Listening) {
                    Text("%d:%02d".format(voice.seconds / 60, voice.seconds % 60), style = MaterialTheme.typography.labelLarge, color = colors.muted)
                }
                Spacer(Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (voice.phase) {
                        VoicePhase.Listening -> { Pill("Cancel", null, false, onClose); Pill("Send", AegisIcons.ArrowUp, true, onSend) }
                        VoicePhase.Thinking -> Pill("Stop", AegisIcons.Stop, false, onStopGenerating)
                        VoicePhase.Speaking -> Pill("Stop speaking", AegisIcons.Stop, false, onStopSpeaking)
                        VoicePhase.Done, VoicePhase.Error -> { Pill("Close", null, false, onClose); Pill(if (voice.phase == VoicePhase.Done) "Speak again" else "Try again", AegisIcons.Mic, true, onSpeakAgain) }
                        VoicePhase.Hidden -> {}
                    }
                }
            }
        }
    }
}

@Composable
private fun Orb(phase: VoicePhase) {
    val colors = Aegis.colors
    val t = rememberInfiniteTransition(label = "orb")
    val active = phase == VoicePhase.Listening || phase == VoicePhase.Speaking || phase == VoicePhase.Thinking
    val p1 by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart), label = "r1")
    val p2 by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, delayMillis = 600, easing = LinearEasing), RepeatMode.Restart), label = "r2")
    val breathe by t.animateFloat(0.86f, 1.0f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "b")
    val still = Aegis.reducedMotion
    Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
        if (active) {
            if (phase == VoicePhase.Thinking) {
                Box(Modifier.size(150.dp).scale(if (still) 1f else breathe).clip(CircleShape).background(colors.accentSoft))
            } else {
                Box(Modifier.size(160.dp).scale(if (still) 1f else 0.7f + 0.55f * p1).alpha(if (still) 0.5f else 0.9f * (1f - p1)).clip(CircleShape).background(colors.accentSoft))
                Box(Modifier.size(160.dp).scale(if (still) 1f else 0.7f + 0.55f * p2).alpha(if (still) 0.3f else 0.9f * (1f - p2)).clip(CircleShape).background(colors.accentSoft))
            }
        }
        LogoMark(86.dp)
    }
}

@Composable
private fun Bars(phase: VoicePhase) {
    val colors = Aegis.colors
    val t = rememberInfiniteTransition(label = "bars")
    val live = (phase == VoicePhase.Listening || phase == VoicePhase.Speaking) && !Aegis.reducedMotion
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(36.dp)) {
        repeat(5) { i ->
            val h by t.animateFloat(10f, 34f, infiniteRepeatable(tween(1000, delayMillis = i * 120), RepeatMode.Reverse), label = "bar$i")
            Box(Modifier.width(5.dp).height(if (live) h.dp else 10.dp).clip(RoundedCornerShape(3.dp)).background(colors.accentStrong.copy(alpha = if (live) 0.9f else 0.4f)))
        }
    }
}

@Composable
private fun Pill(label: String, icon: ImageVector?, filled: Boolean, onClick: () -> Unit) {
    val colors = Aegis.colors
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (filled) colors.navy else colors.btn).pressable { onClick() }
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) { Icon(icon, null, tint = if (filled) Color.White else colors.ink, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (filled) Color.White else colors.ink)
    }
}
