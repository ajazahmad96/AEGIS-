package com.ajaz.aegis.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ajaz.aegis.ui.brand.AegisLogoData
import com.ajaz.aegis.ui.brand.LogoPiece
import com.ajaz.aegis.ui.theme.Aegis
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope

/*
 * Native port of the reference splash (splash index.html): white screen, the four logo pieces
 * assemble with a short stagger, a soft blue glow pulses once, then the wordmark, tagline and a
 * slim loader fade in. Total on-screen time ~2.4 s; shown once per app launch (see MainActivity).
 * Reduced motion: pieces/text simply fade in (no movement), shorter hold.
 */

private val Ease = CubicBezierEasing(0.22f, 0.8f, 0.24f, 1f)
private val SplashInk = Color(0xFF15191F)
private val SplashMuted = Color(0xFF7B8490)

private class PieceSpec(val delayMs: Int, val dx: Float, val dy: Float)
private val specs = listOf(
    PieceSpec(0, -18f, -10f),    // top-left
    PieceSpec(100, 18f, -10f),   // top-right
    PieceSpec(200, 10f, -6f),    // middle
    PieceSpec(300, 0f, 16f)      // bottom
)

@Composable
fun BrandSplash(onFinished: () -> Unit) {
    val reduced = Aegis.reducedMotion
    val pieceAnims = remember { List(4) { Animatable(0f) } }
    val glow = remember { Animatable(0f) }
    val word = remember { Animatable(0f) }
    val tag = remember { Animatable(0f) }
    val loader = remember { Animatable(0f) }
    val loaderPos = remember { Animatable(-0.4f) }
    val exit = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        coroutineScope {
            pieceAnims.forEachIndexed { i, a ->
                launch { delay(if (reduced) 0 else specs[i].delayMs.toLong()); a.animateTo(1f, tween(if (reduced) 400 else 650, easing = Ease)) }
            }
            launch { delay(650); glow.animateTo(1f, tween(if (reduced) 0 else 550, easing = FastOutSlowInEasing)); glow.animateTo(0f, tween(if (reduced) 0 else 550)) }
            launch { delay(if (reduced) 300 else 1250); word.animateTo(1f, tween(if (reduced) 400 else 500, easing = Ease)) }
            launch { delay(if (reduced) 400 else 1450); tag.animateTo(1f, tween(if (reduced) 400 else 500, easing = Ease)) }
            launch { delay(1600); loader.animateTo(1f, tween(500)) }
            launch {
                delay(1600)
                while (true) { loaderPos.snapTo(-0.4f); loaderPos.animateTo(1f, tween(1300, easing = LinearEasing)) }
            }
            launch {
                delay(if (reduced) 1300 else 2400)
                exit.animateTo(1f, tween(if (reduced) 350 else 600))
                onFinished()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .offset(y = (-24).dp)
                .graphicsLayer {
                    alpha = 1f - exit.value
                    val s = if (reduced) 1f else 1f - 0.12f * exit.value
                    scaleX = s; scaleY = s
                }
        ) {
            val logoW = 150.dp
            val logoH = logoW * (AegisLogoData.HEIGHT / AegisLogoData.WIDTH)
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(logoW, logoH)) {
                // soft blue glow around the logo (never applied to the artwork itself)
                Box(
                    Modifier
                        .size(300.dp)
                        .alpha(glow.value * 0.55f)
                        .background(Brush.radialGradient(listOf(Color(0x555B9BD5), Color.Transparent)))
                )
                AegisLogoData.pieces.forEachIndexed { i, piece ->
                    LogoPieceCanvas(
                        piece = piece,
                        modifier = Modifier
                            .size(logoW, logoH)
                            .graphicsLayer {
                                val p = pieceAnims[i].value
                                alpha = p
                                if (!reduced) {
                                    translationX = specs[i].dx * (1f - p) * density
                                    translationY = specs[i].dy * (1f - p) * density
                                    val sc = 0.94f + 0.06f * p
                                    scaleX = sc; scaleY = sc
                                }
                            }
                    )
                }
            }
            Spacer(Modifier.height(30.dp))
            Text(
                "AEGIS",
                color = SplashInk, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 13.sp,
                modifier = Modifier.padding(start = 13.dp).alpha(word.value).offset(y = ((1f - word.value) * 8f).dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Your Intelligent Companion",
                color = SplashMuted, fontSize = 13.sp, letterSpacing = 1.sp, textAlign = TextAlign.Center,
                modifier = Modifier.alpha(tag.value).offset(y = ((1f - tag.value) * 6f).dp)
            )
        }
        // slim loader
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 56.dp)
                .alpha(loader.value * (1f - exit.value))
                .size(56.dp, 3.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFFF5F7FA))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationX = loaderPos.value * size.width }
                    .padding(end = 34.dp)
                    .background(Brush.horizontalGradient(listOf(Color(0xFF5B9BD5), Color(0xFF3478B8))))
            )
        }
    }
}

/** Draws one piece of the logo from the generated path data (AegisLogoData). */
@Composable
private fun LogoPieceCanvas(piece: LogoPiece, modifier: Modifier) {
    val paths = remember(piece) {
        piece.shapes.map { s ->
            Path().apply {
                addPath(PathParser().parsePathString(s.pathData).toPath())
                fillType = PathFillType.EvenOdd
            } to Color(s.argb)
        }
    }
    Canvas(modifier) {
        val sx = size.width / AegisLogoData.WIDTH
        val sy = size.height / AegisLogoData.HEIGHT
        val s = minOf(sx, sy)
        drawContext.canvas.save()
        drawContext.canvas.scale(s, s)
        drawContext.canvas.translate(-AegisLogoData.X, -AegisLogoData.Y)
        paths.forEach { (p, c) -> drawPath(p, c) }
        drawContext.canvas.restore()
    }
}
