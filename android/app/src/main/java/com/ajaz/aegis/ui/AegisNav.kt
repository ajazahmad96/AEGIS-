package com.ajaz.aegis.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.ajaz.aegis.ui.chat.ChatScreen
import com.ajaz.aegis.ui.chat.ChatViewModel
import com.ajaz.aegis.ui.settings.SettingsScreen
import com.ajaz.aegis.ui.theme.Aegis

@Composable
fun AegisNav() {
    val nav = rememberNavController()
    // Scoped to the Activity so the open conversation survives navigation.
    val chatVm: ChatViewModel = viewModel(factory = AppViewModelProvider.Factory)
    val reduced = Aegis.reducedMotion
    val ms = if (reduced) 90 else 300

    NavHost(
        navController = nav, startDestination = "chat",
        enterTransition = { fadeIn(tween(ms)) },
        exitTransition = { fadeOut(tween(ms)) },
        popEnterTransition = { fadeIn(tween(ms)) },
        popExitTransition = { fadeOut(tween(ms)) }
    ) {
        composable("chat") { ChatScreen(vm = chatVm, onOpenSettings = { nav.navigate("settings") }) }
        composable(
            "settings",
            enterTransition = { if (reduced) fadeIn(tween(ms)) else slideInHorizontally(tween(ms)) { it / 5 } + fadeIn(tween(ms)) },
            popExitTransition = { if (reduced) fadeOut(tween(ms)) else slideOutHorizontally(tween(ms)) { it / 5 } + fadeOut(tween(ms)) }
        ) {
            SettingsScreen(
                onClose = { nav.popBackStack() },
                onClearAll = { chatVm.clearAllConversations() },
                onExportAll = { chatVm.exportAllJson() }
            )
        }
    }
}
