package com.ajaz.aegis.ui

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.ajaz.aegis.ui.chat.ChatScreen
import com.ajaz.aegis.ui.chat.ChatViewModel
import com.ajaz.aegis.ui.history.HistoryScreen
import com.ajaz.aegis.ui.settings.SettingsScreen

@Composable
fun AegisNav() {
    val nav = rememberNavController()
    // Scoped to the Activity, so the open conversation survives navigation between screens.
    val chatVm: ChatViewModel = viewModel(factory = AppViewModelProvider.Factory)

    NavHost(navController = nav, startDestination = "chat") {
        composable("chat") {
            ChatScreen(
                vm = chatVm,
                onOpenHistory = { nav.navigate("history") },
                onOpenSettings = { nav.navigate("settings") }
            )
        }
        composable("history") {
            HistoryScreen(vm = chatVm, onBack = { nav.popBackStack() })
        }
        composable("settings") {
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onClearData = { chatVm.clearAllConversations() }
            )
        }
    }
}
