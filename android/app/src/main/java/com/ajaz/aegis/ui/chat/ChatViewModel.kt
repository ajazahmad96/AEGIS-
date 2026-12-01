package com.ajaz.aegis.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
import com.ajaz.aegis.data.remote.ImagePart
import com.ajaz.aegis.data.remote.modelLabel
import com.ajaz.aegis.data.titleFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonArray
import java.io.ByteArrayOutputStream
import kotlin.math.max

enum class ConnectionState { Unknown, Online, Offline }
enum class VoiceMode { Input, Conversation }
enum class VoicePhase { Hidden, Listening, Thinking, Speaking, Done, Error }

data class VoiceUi(
    val phase: VoicePhase = VoicePhase.Hidden,
    val mode: VoiceMode = VoiceMode.Input,
    val message: String = "",
    val seconds: Int = 0
)

class PendingImage(val id: Long, val thumb: ImageBitmap, val mime: String, val data: String)

data class ConversationInfo(val id: Long, val title: String, val pinned: Boolean, val temporary: Boolean)

data class UiMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val modelLabel: String?,
    val activity: List<ActivityEvent>,
    val isError: Boolean,
    val viaVoice: Boolean,
    val imageCount: Int
)

data class ChatUiState(
    val messages: List<UiMessage> = emptyList(),
    val active: ConversationInfo? = null,
    val sending: Boolean = false,
    val revealingId: Long? = null,
    val revealChars: Int = 0,
    val voice: VoiceUi = VoiceUi(),
    val temporaryMode: Boolean = false,
    val pendingImages: List<PendingImage> = emptyList(),
    val serverConfigured: Boolean = false,
    val connection: ConnectionState = ConnectionState.Unknown,
    val playback: PlaybackState = PlaybackState.Idle,
    val profileName: String = ""
) {
    val generating: Boolean get() = sending || revealingId != null
    val isHome: Boolean get() = messages.isEmpty()
}

private data class LiveState(
    val sending: Boolean = false,
    val revealingId: Long? = null,
    val revealChars: Int = 0,
    val voice: VoiceUi = VoiceUi(),
    val temporaryMode: Boolean = false,
    val pendingImages: List<PendingImage> = emptyList(),
    val connection: ConnectionState = ConnectionState.Unknown,
    /** Attachment counts for the CURRENT session only (in memory). Never written to the database or the cloud. */
    val imageCounts: Map<Long, Int> = emptyMap()
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(private val container: AppContainer) : ViewModel() {
    companion object {
        const val MAX_INPUT_CHARS = 4000       // same limit as the web client / backend validation
        const val MAX_IMAGES = 3
        private const val MAX_AUDIO_BASE64_CHARS = 3_900_000   // backend limit is 4,000,000 (core/input.js)
    }

    private val repo = container.repository
    private val json = container.json
    private val player = container.player
    private val recorder = container.recorder

    private val settings: StateFlow<AppSettings> =
        container.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val conversationId = MutableStateFlow<Long?>(null)
    private val tr = MutableStateFlow(LiveState())

    init {
        // After sign-out the open conversation belongs to the previous session: go back to the home state.
        viewModelScope.launch {
            container.auth.state.collect { st ->
                if (st is com.ajaz.aegis.data.auth.AuthState.SignedOut) { generationJob?.cancel(); conversationId.value = null }
            }
        }
    }

    private var generationJob: Job? = null
    private var recordTimer: Job? = null
    private var pendingAudio: AudioPart? = null
    private var imageSeq = 0L
    @Volatile private var reducedMotion = false

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val conversations: StateFlow<List<ConversationEntity>> =
        repo.conversations().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val messagesFlow = conversationId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repo.messages(id)
    }
    private val activeFlow = conversationId.flatMapLatest { id ->
        if (id == null) flowOf(null) else repo.conversation(id).map { c ->
            c?.let { ConversationInfo(it.id, it.title, it.pinned, it.temporary) }
        }
    }

    val state: StateFlow<ChatUiState> = combine(
        messagesFlow, activeFlow, tr, settings, player.state
    ) { messages, active, t, s, playback ->
        ChatUiState(
            messages = messages.map { it.toUi(t.imageCounts) },
            active = active,
            sending = t.sending,
            revealingId = t.revealingId,
            revealChars = t.revealChars,
            voice = t.voice,
            temporaryMode = t.temporaryMode,
            pendingImages = t.pendingImages,
            serverConfigured = s.serverConfigured,
            connection = t.connection,
            playback = playback,
            profileName = s.profileName
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatUiState())

    fun setReducedMotion(value: Boolean) { reducedMotion = value }

    private fun MessageEntity.toUi(counts: Map<Long, Int>) = UiMessage(
        id = id, isUser = role == ChatRepository.ROLE_USER, text = text, modelLabel = modelLabel,
        activity = parseActivity(activityJson), isError = isError, viaVoice = viaVoice, imageCount = counts[id] ?: 0
    )

    private fun parseActivity(raw: String?): List<ActivityEvent> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(ListSerializer(ActivityEvent.serializer()), raw) }.getOrDefault(emptyList())
    }

    private val generating: Boolean get() = tr.value.sending || tr.value.revealingId != null
    private val recording: Boolean get() = tr.value.voice.phase == VoicePhase.Listening
    private val busy: Boolean get() = generating || recording

    fun notify(message: String) { _events.tryEmit(message) }

    private suspend fun ensureConversation(title: String): Long {
        conversationId.value?.let { return it }
        val id = repo.createConversation(title, temporary = tr.value.temporaryMode)
        conversationId.value = id
        tr.update { it.copy(temporaryMode = false) }
        return id
    }

    // ------------------------------------------------------------------ sending

    /** Returns true if the message was accepted, so the UI can clear its input field. */
    fun sendText(raw: String): Boolean {
        val text = raw.trim().take(MAX_INPUT_CHARS)
        val images = tr.value.pendingImages
        if ((text.isEmpty() && images.isEmpty()) || busy) return false
        if (!settings.value.serverConfigured) { notify("Set your AEGIS server URL in Settings first."); return false }
        val finalText = text.ifEmpty { "What's in this image?" }
        val parts = images.map { ImagePart(it.mime, it.data) }
        val count = images.size
        tr.update { it.copy(pendingImages = emptyList()) }
        generationJob = viewModelScope.launch {
            player.stop()
            val id = ensureConversation(titleFrom(finalText))
            val sentId = repo.addMessage(id, ChatRepository.ROLE_USER, finalText)
            if (count > 0) tr.update { it.copy(imageCounts = it.imageCounts + (sentId to count)) }
            pendingAudio = null
            runRequest(id, null, parts, speak = false)
        }
        return true
    }

    /** Stop button: cancels the request or the reveal. What was already shown is kept. */
    fun stop() {
        generationJob?.cancel()
        player.stop()
    }

    fun retry() {
        val id = conversationId.value ?: return
        if (busy) return
        val audio = pendingAudio
        generationJob = viewModelScope.launch {
            repo.deleteTrailingError(id)
            runRequest(id, audio, emptyList(), speak = audio != null && settings.value.voiceInputReply)
        }
    }

    /** Regenerate the latest reply (same history, user message kept). */
    fun regenerate() {
        val id = conversationId.value ?: return
        if (busy) return
        val msgs = state.value.messages
        val last = msgs.lastOrNull() ?: return
        val prev = msgs.getOrNull(msgs.size - 2)
        if (last.isUser || last.isError) return
        if (prev != null && prev.imageCount > 0) { notify("Messages with images can't be regenerated. Attach the image again."); return }
        generationJob = viewModelScope.launch {
            repo.deleteMessage(last.id)
            runRequest(id, null, emptyList(), speak = false)
        }
    }

    private suspend fun runRequest(id: Long, audio: AudioPart?, images: List<ImagePart>, speak: Boolean) {
        val s = settings.value
        tr.update { it.copy(sending = true) }
        try {
            val body = ChatRequest(
                contents = repo.history(id), images = images, audio = audio,
                voiceReply = audio != null && speak, userProfile = s.userProfile(), modelOverride = s.model.wire
            )
            when (val result = repo.send(s.baseUrl, body)) {
                is ApiResult.Success -> {
                    val r = result.value
                    pendingAudio = null
                    tr.update { it.copy(connection = ConnectionState.Online) }
                    val transcript = r.transcript?.trim().orEmpty()
                    if (transcript.isNotEmpty()) {
                        repo.addMessage(id, ChatRepository.ROLE_USER, transcript, viaVoice = true)
                        repo.renameIfVoiceDefault(id, transcript)
                    }
                    val reply = r.displayText().ifBlank { "AEGIS returned an empty reply." }
                    val messageId = repo.addMessage(
                        id, ChatRepository.ROLE_MODEL, reply, modelLabel = r.model.modelLabel(),
                        // "thinking" steps are kept on this device only, and not at all when an image was involved
                        activityJson = if (r.activity.isEmpty() || images.isNotEmpty()) null
                        else json.encodeToString(ListSerializer(ActivityEvent.serializer()), r.activity)
                    )
                    tr.update { it.copy(sending = false) }
                    // Long-term memory: only normal chats, never temporary ones, never exchanges with images.
                    if (images.isEmpty() && !repo.isTemporary(id)) {
                        val said = transcript.ifEmpty { repo.lastUserText(id).orEmpty() }
                        if (said.isNotBlank()) container.appScope.launch { container.memory.extract(s.baseUrl, said, reply) }
                    }
                    val chunks = r.audio?.chunks.orEmpty()
                    var speaking: Job? = null
                    if (speak && chunks.isNotEmpty()) {
                        setVoicePhase(VoicePhase.Speaking, "The full reply is also in the chat.")
                        speaking = viewModelScope.launch {
                            player.play(chunks)
                            player.state.first { it == PlaybackState.Idle }
                        }
                    }
                    reveal(messageId, reply)
                    speaking?.join()
                    finishVoiceTurn(if (chunks.isEmpty() && speak) "AEGIS replied in text." else "")
                }
                is ApiResult.Failure -> {
                    tr.update { it.copy(connection = if (result.network) ConnectionState.Offline else ConnectionState.Online) }
                    repo.addMessage(id, ChatRepository.ROLE_MODEL, result.message, isError = true)
                    failVoiceTurn(result.message)
                }
            }
        } catch (e: CancellationException) {
            finishVoiceTurn("Stopped.")
            throw e
        } finally {
            tr.update { it.copy(sending = false, revealingId = null) }
        }
    }

    /** Shows a finished reply progressively (the backend returns the whole reply at once). */
    private suspend fun reveal(messageId: Long, text: String) {
        if (reducedMotion || text.length < 60) return
        val total = text.length
        val duration = (total * 8L).coerceIn(900L, 4200L)
        val start = SystemClock.uptimeMillis()
        var shown = 0
        tr.update { it.copy(revealingId = messageId, revealChars = 0) }
        try {
            while (true) {
                val p = ((SystemClock.uptimeMillis() - start).toFloat() / duration).coerceAtMost(1f)
                shown = (total * p).toInt()
                if (p >= 1f) break
                tr.update { it.copy(revealChars = shown) }
                delay(45)
            }
        } catch (e: CancellationException) {
            val kept = text.take(max(1, shown)).trimEnd()
            withContext(NonCancellable) { repo.updateMessageText(messageId, kept) }
            throw e
        } finally {
            tr.update { it.copy(revealingId = null) }
        }
    }

    // ------------------------------------------------------------------ attachments

    fun addImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            for (uri in uris) {
                if (tr.value.pendingImages.size >= MAX_IMAGES) { notify("You can attach up to $MAX_IMAGES images."); break }
                val img = withContext(Dispatchers.IO) { runCatching { compressImage(container.appContext, uri, ++imageSeq) }.getOrNull() }
                if (img == null) notify("That image couldn't be read. Please try another one.")
                else tr.update { it.copy(pendingImages = it.pendingImages + img) }
            }
        }
    }

    fun removeImage(id: Long) { tr.update { t -> t.copy(pendingImages = t.pendingImages.filterNot { it.id == id }) } }

    private fun compressImage(context: Context, uri: Uri, id: Long): PendingImage {
        val maxSide = 1600
        val bitmap: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val side = max(info.size.width, info.size.height)
                val scale = if (side > maxSide) maxSide.toFloat() / side else 1f
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1)
                )
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: throw IllegalStateException("decode failed")
            val side = max(raw.width, raw.height)
            if (side > maxSide) {
                val sc = maxSide.toFloat() / side
                Bitmap.createScaledBitmap(raw, (raw.width * sc).toInt().coerceAtLeast(1), (raw.height * sc).toInt().coerceAtLeast(1), true)
            } else raw
        }
        var quality = 85
        var data: String
        do {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            data = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            quality -= 10
        } while (data.length > 1_500_000 && quality > 40)
        val thumbSide = 160
        val ts = thumbSide.toFloat() / max(bitmap.width, bitmap.height)
        val thumb = Bitmap.createScaledBitmap(bitmap, (bitmap.width * ts).toInt().coerceAtLeast(1), (bitmap.height * ts).toInt().coerceAtLeast(1), true)
        return PendingImage(id, thumb.asImageBitmap(), "image/jpeg", data)
    }

    // ------------------------------------------------------------------ voice

    private fun setVoicePhase(phase: VoicePhase, message: String = "") {
        tr.update { t -> if (t.voice.phase == VoicePhase.Hidden) t else t.copy(voice = t.voice.copy(phase = phase, message = message)) }
    }

    private fun finishVoiceTurn(note: String) {
        tr.update { t ->
            val v = t.voice
            when {
                v.phase == VoicePhase.Hidden || v.phase == VoicePhase.Listening -> t
                v.mode == VoiceMode.Conversation -> t.copy(voice = v.copy(phase = VoicePhase.Done, message = note))
                else -> t.copy(voice = VoiceUi())
            }
        }
    }

    private fun failVoiceTurn(message: String) {
        tr.update { t -> if (t.voice.phase == VoicePhase.Hidden) t else t.copy(voice = t.voice.copy(phase = VoicePhase.Error, message = message)) }
    }

    /** The UI has already obtained the microphone permission. */
    fun openVoice(mode: VoiceMode) {
        if (busy) return
        if (!settings.value.serverConfigured) { notify("Set your AEGIS server URL in Settings first."); return }
        player.stop()
        beginRecording(mode)
    }

    fun speakAgain() { if (!busy) beginRecording(tr.value.voice.mode) }

    private fun beginRecording(mode: VoiceMode) {
        try { recorder.start() } catch (e: Exception) {
            tr.update { it.copy(voice = VoiceUi(VoicePhase.Error, mode, "Couldn't start the microphone.")) }
            return
        }
        tr.update { it.copy(voice = VoiceUi(VoicePhase.Listening, mode, "", 0)) }
        recordTimer?.cancel()
        recordTimer = viewModelScope.launch {
            while (true) {
                delay(1_000)
                tr.update { it.copy(voice = it.voice.copy(seconds = it.voice.seconds + 1)) }
                if (tr.value.voice.seconds >= AudioRecorder.MAX_SECONDS) { finishVoice(); break }
            }
        }
    }

    fun finishVoice() {
        if (!recording) return
        val mode = tr.value.voice.mode
        recordTimer?.cancel()
        val file = recorder.stop()
        if (file == null) {
            tr.update { it.copy(voice = VoiceUi(VoicePhase.Error, mode, "That was too short. Hold on a little longer and try again.")) }
            return
        }
        tr.update { it.copy(voice = it.voice.copy(phase = VoicePhase.Thinking, message = "")) }
        generationJob = viewModelScope.launch {
            val encoded = withContext(Dispatchers.IO) {
                val bytes = file.readBytes(); file.delete(); Base64.encodeToString(bytes, Base64.NO_WRAP)
            }
            if (encoded.length > MAX_AUDIO_BASE64_CHARS) {
                tr.update { it.copy(voice = VoiceUi(VoicePhase.Error, mode, "That recording is too long. Please keep it shorter.")) }
                return@launch
            }
            val audio = AudioPart(AudioRecorder.MIME_TYPE, encoded)
            pendingAudio = audio
            val id = ensureConversation(ChatRepository.VOICE_TITLE)
            // Microphone (voice input): overlay closes, reply arrives as text. Voice mode: overlay stays and speaks.
            if (mode == VoiceMode.Input) tr.update { it.copy(voice = VoiceUi()) }
            runRequest(id, audio, emptyList(), speak = mode == VoiceMode.Conversation || settings.value.voiceInputReply)
        }
    }

    /** Close the voice overlay (cancels a recording, stops speech; a request already sent keeps running). */
    fun closeVoice() {
        if (recording) { recordTimer?.cancel(); recorder.cancel() }
        player.stop()
        tr.update { it.copy(voice = VoiceUi()) }
    }

    fun pausePlayback() = player.pause()
    fun resumePlayback() = player.resume()
    fun stopPlayback() { player.stop(); finishVoiceTurn("") }

    // ------------------------------------------------------------------ conversations

    fun toggleTemporaryMode() {
        if (conversationId.value != null && state.value.messages.isNotEmpty()) return
        val next = !tr.value.temporaryMode
        tr.update { it.copy(temporaryMode = next) }
        notify(if (next) "Temporary chat on. This chat won't be saved." else "Temporary chat off.")
    }

    fun newConversation() {
        stop(); recorderCleanup()
        pendingAudio = null
        conversationId.value = null
        tr.update { it.copy(temporaryMode = false, pendingImages = emptyList(), voice = VoiceUi()) }
    }

    fun openConversation(id: Long) {
        if (conversationId.value == id) return
        stop(); recorderCleanup()
        pendingAudio = null
        conversationId.value = id
        tr.update { it.copy(temporaryMode = false, pendingImages = emptyList(), voice = VoiceUi()) }
        viewModelScope.launch { repo.openConversation(id) }   // pick up changes made on other devices
    }

    private fun recorderCleanup() { if (recording) { recordTimer?.cancel(); recorder.cancel() } }

    fun renameActive(title: String) {
        val id = conversationId.value ?: return
        val t = title.trim()
        if (t.isEmpty()) { notify("A name can't be empty."); return }
        viewModelScope.launch { repo.rename(id, t); notify("Renamed.") }
    }

    fun togglePinActive() {
        val info = state.value.active ?: return
        viewModelScope.launch { repo.setPinned(info.id, !info.pinned); notify(if (info.pinned) "Chat unpinned." else "Chat pinned.") }
    }

    fun clearActive() {
        val id = conversationId.value ?: return
        stop()
        viewModelScope.launch { repo.clearMessages(id); notify("Conversation cleared.") }
    }

    fun deleteActive() {
        val id = conversationId.value ?: return
        stop()
        conversationId.value = null
        viewModelScope.launch { repo.deleteConversation(id); notify("Conversation deleted.") }
    }

    fun clearAllConversations() {
        stop()
        conversationId.value = null
        viewModelScope.launch { repo.clearAll(); notify("All conversations cleared.") }
    }

    /** Markdown transcript of the open conversation (used by Share and Export). */
    suspend fun activeMarkdown(): String? {
        val info = state.value.active ?: return null
        val name = settings.value.profileName.ifBlank { "You" }
        val sb = StringBuilder("# ${info.title}\n\n_Exported from AEGIS_\n\n")
        repo.messagesOnce(info.id).filterNot { it.isError }.forEach { m ->
            sb.append("**").append(if (m.role == ChatRepository.ROLE_USER) name else "AEGIS").append(":**\n\n").append(m.text).append("\n\n")
        }
        return sb.toString()
    }

    fun activeTitle(): String = state.value.active?.title ?: "conversation"

    suspend fun exportAllJson(): String? {
        val all = repo.allConversationsOnce()
        if (all.isEmpty()) return null
        val arr: JsonArray = buildJsonArray {
            for (c in all) add(buildJsonObject {
                put("title", c.title); put("pinned", c.pinned); put("updatedAt", c.updatedAt)
                put("messages", buildJsonArray {
                    for (m in repo.messagesOnce(c.id).filterNot { it.isError }) add(buildJsonObject { put("role", m.role); put("text", m.text) })
                })
            })
        }
        return arr.toString()
    }

    override fun onCleared() {
        recordTimer?.cancel()
        recorder.cancel()
        player.stop()
    }
}
