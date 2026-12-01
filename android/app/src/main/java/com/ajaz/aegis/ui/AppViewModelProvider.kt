package com.ajaz.aegis.ui

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.ajaz.aegis.AegisApp
import com.ajaz.aegis.ui.auth.AuthViewModel
import com.ajaz.aegis.ui.chat.ChatViewModel
import com.ajaz.aegis.ui.settings.SettingsViewModel

object AppViewModelProvider {
    val Factory = viewModelFactory {
        initializer { ChatViewModel(aegisApp().container) }
        initializer { SettingsViewModel(aegisApp().container) }
        initializer { AuthViewModel(aegisApp().container) }
    }
}

private fun CreationExtras.aegisApp(): AegisApp =
    this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AegisApp
