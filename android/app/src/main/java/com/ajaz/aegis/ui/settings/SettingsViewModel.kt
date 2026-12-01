package com.ajaz.aegis.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ajaz.aegis.AppContainer
import com.ajaz.aegis.data.PingResult
import com.ajaz.aegis.data.auth.AuthState
import com.ajaz.aegis.data.cloud.AuthLostException
import com.ajaz.aegis.data.cloud.Memory
import com.ajaz.aegis.data.cloud.SyncStatus
import com.ajaz.aegis.data.prefs.AppSettings
import com.ajaz.aegis.data.prefs.ModelChoice
import com.ajaz.aegis.data.prefs.MotionMode
import com.ajaz.aegis.data.prefs.ThemeMode
import com.ajaz.aegis.util.ServerUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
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

sealed interface MemoryUi {
    data object Loading : MemoryUi
    data class Loaded(val items: List<Memory>) : MemoryUi
    data class Failed(val message: String) : MemoryUi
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
    fun saveProfile(name: String, profession: String) { viewModelScope.launch { store.setName(name, profession); container.sync.markProfileDirty() } }
    fun saveAbout(about: String) { viewModelScope.launch { store.setAbout(about); container.sync.markProfileDirty() } }

    // ------------------------------------------------------------------ account
    val authState: StateFlow<AuthState> = container.auth.state
    val syncStatus: StateFlow<SyncStatus> = container.sync.status

    fun syncNow() { viewModelScope.launch { container.sync.syncNow(force = true) } }

    /**
     * Signs out THIS phone only (other devices keep their sessions). Tries to upload pending changes first;
     * if some cannot be uploaded the screen asks before discarding them (force = true).
     */
    fun logout(force: Boolean = false, onUnsynced: () -> Unit = {}) {
        viewModelScope.launch {
            if (!force && !container.sync.flushForLogout()) { onUnsynced(); return@launch }
            container.sync.stop()
            container.sync.wipeLocal()
            container.auth.signOutLocal()
        }
    }

    // ------------------------------------------------------------------ memory
    val memoryEnabled: StateFlow<Boolean> = container.memory.enabled
    private val _memories = MutableStateFlow<MemoryUi>(MemoryUi.Loading)
    val memories: StateFlow<MemoryUi> = _memories.asStateFlow()
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events

    private val userId: String? get() = container.auth.currentAccount()?.userId

    fun loadMemories() {
        viewModelScope.launch {
            if (_memories.value !is MemoryUi.Loaded) _memories.value = MemoryUi.Loading
            _memories.value = try { MemoryUi.Loaded(container.memory.list()) }
            catch (e: CancellationException) { throw e }
            catch (e: AuthLostException) { MemoryUi.Failed("Please sign in again.") }
            catch (e: Exception) { MemoryUi.Failed("Couldn’t load memories. Check your connection and try again.") }
        }
    }

    private fun memoryAction(ok: String, fail: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block(); _events.tryEmit(ok); loadMemories() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _events.tryEmit(fail) }
        }
    }

    fun updateMemory(id: String, text: String) = memoryAction("Memory updated.", "Couldn’t update that memory.") { container.memory.update(id, text) }
    fun deleteMemory(id: String) = memoryAction("Memory deleted.", "Couldn’t delete that memory.") { container.memory.remove(id) }
    fun clearMemories() = memoryAction("All memories cleared.", "Couldn’t clear memories. Please try again.") { container.memory.clearAll(userId ?: error("signed out")) }

    fun setMemoryEnabled(on: Boolean) {
        viewModelScope.launch {
            try { container.memory.setEnabled(on, userId ?: error("signed out")); _events.tryEmit(if (on) "Memory turned on." else "Memory turned off.") }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _events.tryEmit("Couldn’t change memory right now. Check your connection.") }
        }
    }
}
