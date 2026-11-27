package com.ajaz.aegis.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ajaz.aegis.AppContainer
import com.ajaz.aegis.data.PingResult
import com.ajaz.aegis.data.prefs.AppSettings
import com.ajaz.aegis.data.prefs.ModelChoice
import com.ajaz.aegis.data.prefs.ThemeMode
import com.ajaz.aegis.util.ServerUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface TestState {
    data object Idle : TestState
    data object Testing : TestState
    data class Ok(val message: String) : TestState
    data class Failed(val message: String) : TestState
}

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    private val store = container.settings

    val settings: StateFlow<AppSettings> =
        store.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    private val _urlError = MutableStateFlow<String?>(null)
    val urlError: StateFlow<String?> = _urlError.asStateFlow()

    private val _test = MutableStateFlow<TestState>(TestState.Idle)
    val test: StateFlow<TestState> = _test.asStateFlow()

    fun saveUrl(raw: String) {
        viewModelScope.launch {
            if (raw.isBlank()) {
                store.setBaseUrl("")
                _urlError.value = null
                _test.value = TestState.Idle
                return@launch
            }
            val normalized = ServerUrl.normalize(raw)
            if (normalized == null) {
                _urlError.value = "Enter a valid https:// address, for example https://your-project.vercel.app"
            } else {
                store.setBaseUrl(normalized)
                _urlError.value = null
                _test.value = TestState.Idle
            }
        }
    }

    fun testConnection() {
        val base = settings.value.baseUrl
        if (base.isBlank()) {
            _test.value = TestState.Failed("Save a server URL first.")
            return
        }
        viewModelScope.launch {
            _test.value = TestState.Testing
            _test.value = when (val r = container.repository.ping(base)) {
                is PingResult.Ok -> TestState.Ok(r.message)
                is PingResult.Problem -> TestState.Failed(r.message)
            }
        }
    }

    fun setVoiceReply(value: Boolean) { viewModelScope.launch { store.setVoiceReply(value) } }
    fun setModel(value: ModelChoice) { viewModelScope.launch { store.setModel(value) } }
    fun setTheme(value: ThemeMode) { viewModelScope.launch { store.setTheme(value) } }
    fun saveProfile(name: String, profession: String, about: String) {
        viewModelScope.launch { store.setProfile(name, profession, about) }
    }
}
