package com.ajaz.aegis.ui.chat

import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ajaz.aegis.AppContainer
import com.ajaz.aegis.audio.AudioRecorder
import com.ajaz.aegis.audio.PlaybackState
import com.ajaz.aegis.data.ApiResult
import com.ajaz.aegis.data.ChatRepository
import com.ajaz.aegis.data.local.ConversationEntity
import com.ajaz.aegis.data.local.MessageEntity
import com.ajaz.aegis.data.prefs.AppSettings
import com.ajaz.aegis.data.remote.ActivityEvent
import com.ajaz.aegis.data.remote.AudioPart
import com.ajaz.aegis.data.remote.ChatRequest
import com.ajaz.aegis.data.remote.modelLabel
import com.ajaz.aegis.data.titleFrom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

enum class ConnectionState { Unknown, Online, Offline }

data class UiMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val modelLabel: String?,
    val activity: List<ActivityEvent>,
    val isError: Boolean,
    val viaVoice: Boolean
)

data class ChatUiState(
    val messages: List<UiMessage> = emptyList(),
    val sending: Boolean = false,
    val recording: Boolean = false,
    val recordSeconds: Int = 0,
    val serverConfigured: Boolean = false,
    val connection: ConnectionState = ConnectionState.Unknown,
    val playback: PlaybackState = PlaybackState.Idle
)

private data class Live(
    val sending: Boolean,
    val recording: Boolean,
    val seconds: Int,
    val connection: ConnectionState
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(private val container: AppContainer) : ViewModel() {
    companion object {
        const val MAX_INPUT_CHARS = 8000
        private const val MAX_AUDIO_BASE64_CHARS = 3_900_000 // backend limit is 4,000,000 (core/input.js)
    }

    private val repo = container.repository
    private val json = container.json
    private val player = container.player
    private val recorder = container.recorder

    private val settings: StateFlow<AppSettings> =
        container.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val conversationId = MutableStateFlow<Long?>(null)
    private val sending = MutableStateFlow(false)
    private val recording = MutableStateFlow(false)
    private val recordSeconds = MutableStateFlow(0)
    private val connection = MutableStateFlow(ConnectionState.Unknown)

    /** Kept in memory only, so a failed voice message can be retried. */
    private var pendingAudio: AudioPart? = null
    private var recordTimer: Job? = null

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val conversations: StateFlow<List<ConversationEntity>> =
        repo.conversations().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val messagesFlow = conversationId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repo.messages(id)
    }

    private val live = combine(sending, recording, recordSeconds, connection) { s, r, sec, c ->
        Live(s, r, sec, c)
    }

    val state: StateFlow<ChatUiState> = combine(
        messagesFlow, live, settings, player.state
    ) { messages, l, s, playback ->
        ChatUiState(
            messages = messages.map { it.toUi() },
            sending = l.sending,
            recording = l.recording,
            recordSeconds = l.seconds,
            serverConfigured = s.serverConfigured,
            connection = l.connection,
            playback = playback
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatUiState())

    private fun MessageEntity.toUi() = UiMessage(
        id = id,
        isUser = role == ChatRepository.ROLE_USER,
        text = text,
        modelLabel = modelLabel,
        activity = parseActivity(activityJson),
        isError = isError,
        viaVoice = viaVoice
    )

    private fun parseActivity(raw: String?): List<ActivityEvent> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(ActivityEvent.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    private val busy: Boolean get() = sending.value || recording.value

    fun notify(message: String) {
        _events.tryEmit(message)
    }

    private suspend fun ensureConversation(title: String): Long {
        conversationId.value?.let { return it }
        val id = repo.createConversation(title)
        conversationId.value = id
        return id
    }

    // ------------------------------------------------------------------ text

    /** Returns true if the message was accepted, so the UI can clear its input field. */
    fun sendText(raw: String): Boolean {
        val text = raw.trim().take(MAX_INPUT_CHARS)
        if (text.isEmpty() || busy) return false
        if (!settings.value.serverConfigured) {
            notify("Set your AEGIS server URL in Settings first.")
            return false
        }
        viewModelScope.launch {
            player.stop()
            val id = ensureConversation(titleFrom(text))
            repo.addMessage(id, ChatRepository.ROLE_USER, text)
            pendingAudio = null
            request(id, null)
        }
        return true
    }

    fun retry() {
        val id = conversationId.value ?: return
        if (busy) return
        viewModelScope.launch {
            repo.deleteTrailingError(id)
            request(id, pendingAudio)
        }
    }

    private suspend fun request(id: Long, audio: AudioPart?) {
        val s = settings.value
        sending.value = true
        try {
            val body = ChatRequest(
                contents = repo.history(id),
                audio = audio,
                voiceReply = s.voiceReply,
                userProfile = s.userProfile(),
                modelOverride = s.model.wire
            )
            when (val result = repo.send(s.baseUrl, body)) {
                is ApiResult.Success -> {
                    connection.value = ConnectionState.Online
                    pendingAudio = null
                    val r = result.value
                    val transcript = r.transcript?.trim().orEmpty()
                    if (transcript.isNotEmpty()) {
                        repo.addMessage(id, ChatRepository.ROLE_USER, transcript, viaVoice = true)
                        repo.renameIfVoiceDefault(id, transcript)
                    }
                    val reply = r.displayText().ifBlank { "AEGIS returned an empty reply." }
                    repo.addMessage(
                        id,
                        ChatRepository.ROLE_MODEL,
                        reply,
                        modelLabel = r.model.modelLabel(),
                        activityJson = if (r.activity.isEmpty()) null
                        else json.encodeToString(ListSerializer(ActivityEvent.serializer()), r.activity)
                    )
                    val chunks = r.audio?.chunks.orEmpty()
                    if (s.voiceReply && chunks.isNotEmpty()) player.play(chunks)
                }
                is ApiResult.Failure -> {
                    connection.value = if (result.network) ConnectionState.Offline else ConnectionState.Online
                    repo.addMessage(id, ChatRepository.ROLE_MODEL, result.message, isError = true)
                }
            }
        } finally {
            sending.value = false
        }
    }

    // ----------------------------------------------------------------- voice

    fun startRecording() {
        if (busy) return
        if (!settings.value.serverConfigured) {
            notify("Set your AEGIS server URL in Settings first.")
            return
        }
        player.stop()
        try {
            recorder.start()
        } catch (e: Exception) {
            notify("Couldn't start the microphone.")
            return
        }
        recording.value = true
        recordSeconds.value = 0
        recordTimer = viewModelScope.launch {
            while (true) {
                delay(1_000)
                recordSeconds.value += 1
                if (recordSeconds.value >= AudioRecorder.MAX_SECONDS) {
                    finishRecording()
                    break
                }
            }
        }
    }

    fun cancelRecording() {
        if (!recording.value) return
        recordTimer?.cancel()
        recorder.cancel()
        recording.value = false
    }

    fun finishRecording() {
        if (!recording.value) return
        recordTimer?.cancel()
        recording.value = false
        val file = recorder.stop()
        if (file == null) {
            notify("That recording was too short.")
            return
        }
        viewModelScope.launch {
            val encoded = withContext(Dispatchers.IO) {
                val bytes = file.readBytes()
                file.delete()
                Base64.encodeToString(bytes, Base64.NO_WRAP)
            }
            if (encoded.length > MAX_AUDIO_BASE64_CHARS) {
                notify("That recording is too long. Please keep it shorter.")
                return@launch
            }
            val audio = AudioPart(AudioRecorder.MIME_TYPE, encoded)
            pendingAudio = audio
            val id = ensureConversation(ChatRepository.VOICE_TITLE)
            request(id, audio)
        }
    }

    // -------------------------------------------------------------- playback

    fun pausePlayback() = player.pause()
    fun resumePlayback() = player.resume()
    fun stopPlayback() = player.stop()

    // ---------------------------------------------------------- conversations

    fun newConversation() {
        if (busy) return
        player.stop()
        pendingAudio = null
        conversationId.value = null
    }

    fun openConversation(id: Long) {
        if (busy) return
        player.stop()
        pendingAudio = null
        conversationId.value = id
    }

    fun deleteConversation(id: Long) {
        viewModelScope.launch {
            if (conversationId.value == id) {
                if (busy) return@launch
                conversationId.value = null
            }
            repo.deleteConversation(id)
        }
    }

    fun clearAllConversations() {
        viewModelScope.launch {
            if (busy) {
                notify("Wait for the current request to finish first.")
                return@launch
            }
            player.stop()
            conversationId.value = null
            pendingAudio = null
            repo.clearAll()
            notify("Local conversations cleared.")
        }
    }

    val activeConversation: StateFlow<Long?> = conversationId

    override fun onCleared() {
        recordTimer?.cancel()
        recorder.cancel()
        player.stop()
    }
}
