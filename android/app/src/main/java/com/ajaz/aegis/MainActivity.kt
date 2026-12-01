package com.ajaz.aegis

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ajaz.aegis.data.auth.AuthState
import com.ajaz.aegis.ui.auth.AuthScreen
import com.ajaz.aegis.ui.components.LogoMark
import com.ajaz.aegis.ui.theme.Aegis
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
        // Android SplashScreen API: white background, no icon, no extra delay (see themes.xml).
        // It hands over immediately to the branded splash (BrandSplash) drawn in Compose.
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AegisRoot() }
        if (savedInstanceState == null) handleAuthLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthLink(intent)
    }

    override fun onResume() { super.onResume(); (application as AegisApp).container.sync.setForeground(true) }
    override fun onPause() { (application as AegisApp).container.sync.setForeground(false); super.onPause() }

    /** aegis://auth/callback: Google sign-in, e-mail confirmation, password reset (PKCE-protected). */
    private fun handleAuthLink(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "aegis" || uri.host != "auth") return
        intent.data = null   // never process the same link twice (e.g. after rotation)
        lifecycleScope.launch {
            (application as AegisApp).container.auth.handleCallback(uri)?.let { Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show() }
        }
    }

    companion object {
        /** The branded splash plays once per app launch (not on rotation or when returning from the background). */
        @Volatile private var splashPlayed = false
    }

    @Composable
    private fun AegisRoot() {
        val app = LocalContext.current.applicationContext as AegisApp
        val settings by app.container.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
        var showBrand by remember { mutableStateOf(!splashPlayed) }
        val authState by app.container.auth.state.collectAsStateWithLifecycle()

        AegisTheme(settings.theme, settings.motion) {
            Crossfade(targetState = showBrand, animationSpec = tween(300), label = "launch") { brand ->
                if (brand) BrandSplash(onFinished = { splashPlayed = true; showBrand = false })
                else when (authState) {
                    AuthState.Loading -> Box(Modifier.fillMaxSize().background(Aegis.colors.bg), contentAlignment = Alignment.Center) { LogoMark(72.dp) }
                    is AuthState.SignedIn -> AegisNav()
                    else -> AuthScreen()          // signed out, unverified, or resetting the password
                }
            }
        }
    }
}
