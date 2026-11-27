package com.ajaz.aegis.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ajaz.aegis.ui.components.LogoPlate
import com.ajaz.aegis.ui.theme.AegisAccent
import com.ajaz.aegis.ui.theme.AegisBg
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope

/**
 * Branded launch screen shown right after the (dark, icon-less) system splash.
 * The blue glow is drawn on the background container only; the logo artwork is never touched.
 */
@Composable
fun BrandSplash(onFinished: () -> Unit) {
    val content = remember { Animatable(0f) }
    val glow = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        coroutineScope {
            launch { glow.animateTo(1f, tween(durationMillis = 1000)) }
            launch { content.animateTo(1f, tween(durationMillis = 650)) }
        }
        delay(450)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AegisBg),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.alpha(content.value)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(300.dp)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(AegisAccent.copy(alpha = 0.30f * glow.value), Color.Transparent)
                            )
                        )
                )
                LogoPlate(size = 148.dp)
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = "AEGIS",
                color = Color(0xFFE6E8EC),
                fontSize = 30.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 8.sp
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Adaptive Engine for General Intelligence & Support",
                color = Color(0xFF9CA1AC),
                fontSize = 12.sp,
                letterSpacing = 0.6.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 40.dp)
            )
        }
    }
}
