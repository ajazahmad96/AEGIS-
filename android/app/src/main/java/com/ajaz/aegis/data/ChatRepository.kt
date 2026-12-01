package com.ajaz.aegis.data

import com.ajaz.aegis.data.cloud.SyncEngine
import com.ajaz.aegis.data.local.ChatDao
import com.ajaz.aegis.data.local.ConversationEntity
import com.ajaz.aegis.data.local.MessageEntity
import com.ajaz.aegis.data.remote.AegisApi
import com.ajaz.aegis.data.remote.ChatRequest
import com.ajaz.aegis.data.remote.ChatResponse
import com.ajaz.aegis.data.remote.Content
import com.ajaz.aegis.data.remote.ErrorBody
import com.ajaz.aegis.data.remote.Part
import com.ajaz.aegis.util.ServerUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.SocketTimeoutException

sealed interface ApiResult {
    data class Success(val value: ChatResponse) : ApiResult
    data class Failure(val message: String, val network: Boolean = false) : ApiResult
}

sealed interface PingResult {
    data class Ok(val message: String) : PingResult
    data class Problem(val message: String) : PingResult
}

class ChatRepository(
    private val dao: ChatDao,
    private val api: AegisApi,
    private val json: Json
) {
    /** Set by the app container; null only in tests. Every change below is queued for cloud sync (never for temporary chats). */
    var sync: SyncEngine? = null

    companion object {
        const val ROLE_USER = "user"
        const val ROLE_MODEL = "model"
        const val HISTORY_LIMIT = 20 // backend keeps only the last 20 messages anyway (MAX_MESSAGES)
        const val VOICE_TITLE = "Voice message"
    }

    fun conversations(): Flow<List<ConversationEntity>> = dao.conversations()
    fun messages(id: Long): Flow<List<MessageEntity>> = dao.messages(id)

    fun conversation(id: Long): Flow<ConversationEntity?> = dao.conversation(id)

    suspend fun createConversation(title: String, temporary: Boolean = false): Long {
        val now = System.currentTimeMillis()
        val id = dao.insertConversation(
            ConversationEntity(title = title, createdAt = now, updatedAt = now, temporary = temporary, metaAt = now, ownerId = sync?.userId)
        )
        if (!temporary) sync?.enqueueConv(id)
        return id
    }

    /** Returns the id of the inserted message. */
    suspend fun addMessage(
        conversationId: Long,
        role: String,
        text: String,
        modelLabel: String? = null,
        activityJson: String? = null,
        isError: Boolean = false,
        viaVoice: Boolean = false,
        imageCount: Int = 0
    ): Long {
        val now = System.currentTimeMillis()
        // Attachment metadata is never persisted: the count is deliberately NOT written to the database
        // (the parameter is kept so callers compile; the view model remembers it in memory for this session).
        val id = dao.insertMessage(
            MessageEntity(
                conversationId = conversationId,
                role = role,
                text = text,
                modelLabel = modelLabel,
                activityJson = activityJson,
                isError = isError,
                viaVoice = viaVoice,
                createdAt = now,
                imageCount = 0
            )
        )
        dao.touch(conversationId, now)
        if (!isError) sync?.enqueueConv(conversationId)
        return id
    }

    suspend fun updateMessageText(messageId: Long, text: String) {
        dao.updateMessageText(messageId, text)
        dao.messageById(messageId)?.let { sync?.enqueueConv(it.conversationId) }
    }

    suspend fun deleteMessage(messageId: Long) {
        val m = dao.messageById(messageId)
        dao.deleteMessage(messageId)
        if (m != null && (m.synced || !m.isError)) sync?.enqueueMessageDelete(m, dao.conversationById(m.conversationId))
    }

    suspend fun rename(id: Long, title: String) {
        dao.rename(id, titleFrom(title), System.currentTimeMillis()); sync?.enqueueConv(id)
    }

    suspend fun setPinned(id: Long, pinned: Boolean) {
        dao.setPinned(id, pinned, System.currentTimeMillis()); sync?.enqueueConv(id)
    }

    suspend fun clearMessages(id: Long) {
        val conv = dao.conversationById(id)
        val at = System.currentTimeMillis()
        dao.clearMessages(id)
        dao.markCleared(id, at)
        if (conv != null) sync?.enqueueClear(conv, at)
    }
    suspend fun messagesOnce(id: Long): List<MessageEntity> = dao.messagesOnce(id)
    suspend fun allConversationsOnce(): List<ConversationEntity> = dao.conversationsOnce()
    suspend fun deleteTemporary() = dao.deleteTemporary()

    suspend fun renameIfVoiceDefault(id: Long, newTitle: String) {
        if (dao.title(id) == VOICE_TITLE) { dao.rename(id, titleFrom(newTitle), System.currentTimeMillis()); sync?.enqueueConv(id) }
    }

    suspend fun deleteTrailingError(id: Long) = dao.deleteTrailingError(id)
    suspend fun deleteConversation(id: Long) {
        val conv = dao.conversationById(id)
        dao.deleteConversation(id)
        if (conv != null) sync?.enqueueDelete(conv)
    }

    suspend fun clearAll() {
        val all = dao.conversationsOnce()
        dao.deleteAll()
        all.forEach { sync?.enqueueDelete(it) }
    }

    suspend fun isTemporary(id: Long): Boolean = dao.conversationById(id)?.temporary == true

    suspend fun lastUserText(id: Long): String? = dao.recentNonError(id, 4).firstOrNull { it.role == ROLE_USER }?.text

    /** Aligns one conversation with the cloud when it is opened. */
    suspend fun openConversation(id: Long) { sync?.openConversation(id) }

    /** Recent history in the shape the backend expects (oldest first). Error bubbles are never sent. */
    suspend fun history(id: Long): List<Content> =
        dao.recentNonError(id, HISTORY_LIMIT).reversed().map {
            Content(role = if (it.role == ROLE_USER) ROLE_USER else ROLE_MODEL, parts = listOf(Part(it.text)))
        }

    suspend fun send(baseUrl: String, request: ChatRequest): ApiResult = withContext(Dispatchers.IO) {
        try {
            val response = api.chat(ServerUrl.chatEndpoint(baseUrl), request)
            if (response.isSuccessful) {
                val body = response.body()
                if (body == null) ApiResult.Failure("AEGIS returned an empty response.")
                else ApiResult.Success(body)
            } else {
                val message = parseError(response.errorBody()?.string()) ?: statusMessage(response.code())
                ApiResult.Failure(message)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            ApiResult.Failure("AEGIS took too long to respond. Please try again.", network = true)
        } catch (e: IOException) {
            ApiResult.Failure("Can't reach AEGIS. Check your internet connection and the server URL.", network = true)
        } catch (e: SerializationException) {
            ApiResult.Failure("AEGIS sent a response the app couldn't read.")
        } catch (e: Exception) {
            ApiResult.Failure("Something went wrong. Please try again.")
        }
    }

    suspend fun ping(baseUrl: String): PingResult = withContext(Dispatchers.IO) {
        try {
            val response = api.ping(ServerUrl.chatEndpoint(baseUrl))
            val code = response.code()
            response.errorBody()?.close()
            response.body()?.close()
            when (code) {
                405 -> PingResult.Ok("Server reachable. The AEGIS endpoint responded.")
                404 -> PingResult.Problem("The server answered, but /api/chat was not found. Check the URL.")
                401, 403 -> PingResult.Problem(
                    "The server requires authentication (Vercel Deployment Protection may be on for this URL)."
                )
                else -> PingResult.Problem("Unexpected response from the server (HTTP $code).")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            PingResult.Problem("The server did not respond in time.")
        } catch (e: IOException) {
            PingResult.Problem("Can't reach the server. Check your internet connection and the URL.")
        } catch (e: Exception) {
            PingResult.Problem("Connection test failed.")
        }
    }

    private fun parseError(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.decodeFromString(ErrorBody.serializer(), raw).error }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    private fun statusMessage(code: Int): String = when {
        code == 429 -> "AEGIS is handling a lot of requests right now. Please wait a moment and try again."
        code == 413 -> "That request is too large to send."
        code in 500..599 -> "The AEGIS server had a problem. Please try again in a moment."
        else -> "The server returned an error (HTTP $code)."
    }
}

fun titleFrom(text: String): String {
    val oneLine = text.trim().replace(Regex("\\s+"), " ")
    return if (oneLine.length <= 60) oneLine.ifEmpty { "New conversation" } else oneLine.take(60).trimEnd() + "…"
}
