package com.ajaz.aegis.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ajaz.aegis.AppContainer
import com.ajaz.aegis.data.PingResult
import com.ajaz.aegis.data.prefs.AppSettings
import com.ajaz.aegis.data.prefs.ModelChoice
import com.ajaz.aegis.data.prefs.MotionMode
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
        store.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val _urlError = MutableStateFlow<String?>(null)
    val urlError: StateFlow<String?> = _urlError.asStateFlow()

    private val _test = MutableStateFlow<TestState>(TestState.Idle)
    val test: StateFlow<TestState> = _test.asStateFlow()

    fun saveUrl(raw: String) {
        viewModelScope.launch {
            if (raw.isBlank()) { store.setBaseUrl(""); _urlError.value = null; _test.value = TestState.Idle; return@launch }
            val normalized = ServerUrl.normalize(raw)
            if (normalized == null) {
                _urlError.value = "Enter a valid https:// address, for example https://your-project.vercel.app"
            } else {
                store.setBaseUrl(normalized); _urlError.value = null; _test.value = TestState.Idle
            }
        }
    }

    fun testConnection() {
        val base = settings.value.baseUrl
        if (base.isBlank()) { _test.value = TestState.Failed("Save a server URL first."); return }
        viewModelScope.launch {
            _test.value = TestState.Testing
            _test.value = when (val r = container.repository.ping(base)) {
                is PingResult.Ok -> TestState.Ok(r.message)
                is PingResult.Problem -> TestState.Failed(r.message)
            }
        }
    }

    fun setVoiceInputReply(v: Boolean) { viewModelScope.launch { store.setVoiceInputReply(v) } }
    fun setModel(v: ModelChoice) { viewModelScope.launch { store.setModel(v) } }
    fun setTheme(v: ThemeMode) { viewModelScope.launch { store.setTheme(v) } }
    fun setMotion(v: MotionMode) { viewModelScope.launch { store.setMotion(v) } }
    fun saveProfile(name: String, profession: String) { viewModelScope.launch { store.setName(name, profession) } }
    fun saveAbout(about: String) { viewModelScope.launch { store.setAbout(about) } }
}
