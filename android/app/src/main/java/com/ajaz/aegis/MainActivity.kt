package com.ajaz.aegis

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ajaz.aegis.data.prefs.AppSettings
import com.ajaz.aegis.ui.AegisNav
import com.ajaz.aegis.ui.splash.BrandSplash
import com.ajaz.aegis.ui.theme.AegisTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Android SplashScreen API: dark background, no icon, no extra delay (see themes.xml).
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AegisRoot() }
    }
}

@Composable
private fun AegisRoot() {
    val app = LocalContext.current.applicationContext as AegisApp
    val settings by app.container.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    var showBrand by rememberSaveable { mutableStateOf(true) }

    AegisTheme(settings.theme) {
        Crossfade(targetState = showBrand, animationSpec = tween(350), label = "launch") { brand ->
            if (brand) BrandSplash(onFinished = { showBrand = false }) else AegisNav()
        }
    }
}
