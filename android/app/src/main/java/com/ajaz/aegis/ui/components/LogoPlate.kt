package com.ajaz.aegis.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.ajaz.aegis.R

/**
 * The official AEGIS logo, shown exactly as supplied (res/drawable-nodpi/aegis_logo.png).
 * The supplied artwork has a white background, so it sits on a white plate. The image is never
 * tinted, cropped, stretched or recoloured; the rounded plate only trims empty white corners.
 */
@Composable
fun LogoPlate(size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.22f))
            .background(Color.White)
    ) {
        Image(
            painter = painterResource(R.drawable.aegis_logo),
            contentDescription = "AEGIS logo",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
    }
}
