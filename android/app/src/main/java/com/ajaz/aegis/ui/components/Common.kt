package com.ajaz.aegis.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ajaz.aegis.R
import com.ajaz.aegis.ui.theme.Aegis
import com.ajaz.aegis.ui.theme.aegisTween

/** Tap with a subtle scale-down (disabled when reduced motion is on). */
@Composable
fun Modifier.pressable(enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !Aegis.reducedMotion) 0.94f else 1f,
        animationSpec = aegisTween(120), label = "press"
    )
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/** Light-grey circular icon button used in every header. */
@Composable
fun CircleButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    container: Color = Aegis.colors.btn,
    tint: Color = Aegis.colors.ink,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(container)
            .pressable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(22.dp)) }
}

/**
 * The official AEGIS logo (vector, drawn from the traced SVG master).
 * On the dark theme it sits on a white plate so its colours are never altered.
 */
@Composable
fun LogoMark(size: Dp, modifier: Modifier = Modifier) {
    if (Aegis.colors.isDark) {
        Box(
            modifier = modifier.size(size).clip(RoundedCornerShape(size * 0.26f)).background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            Image(painterResource(R.drawable.aegis_logo), contentDescription = "AEGIS logo", contentScale = ContentScale.Fit, modifier = Modifier.size(size * 0.78f))
        }
    } else {
        Image(painterResource(R.drawable.aegis_logo), contentDescription = "AEGIS logo", contentScale = ContentScale.Fit, modifier = modifier.size(size))
    }
}
