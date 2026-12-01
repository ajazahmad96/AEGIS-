package com.ajaz.aegis.data.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * Wire format of the EXISTING AEGIS backend (POST /api/chat).
 * Source of truth: api/chat.js and core/input.js in this repository.
 */

@Serializable
data class ChatRequest(
    val contents: List<Content>,
    val images: List<ImagePart> = emptyList(),
    val audio: AudioPart? = null,
    val voiceReply: Boolean = false,
    val userProfile: UserProfile? = null,
    val modelOverride: String? = null
)

@Serializable
data class Content(val role: String, val parts: List<Part>)

@Serializable
data class Part(val text: String)

/** Base64 image attached to the latest user message. (Backend supports it; the app UI does not send images yet.) */
@Serializable
data class ImagePart(val mimeType: String, val data: String)

/** Base64 voice recording. Backend accepts audio/mp4, webm, ogg, m4a, mp3, wav, flac. */
@Serializable
data class AudioPart(val mimeType: String, val data: String)

@Serializable
data class UserProfile(
    val name: String? = null,
    val profession: String? = null,
    val about: String? = null
)

@Serializable
data class ChatResponse(
    val text: String = "",
    // The backend returns an object { role, label, provider, manual }. Kept as JsonElement so a plain string also works.
    val model: JsonElement? = null,
    val activity: List<ActivityEvent> = emptyList(),
    val transcript: String? = null,
    val audio: AudioReply? = null,
    val candidates: List<Candidate> = emptyList()
) {
    fun displayText(): String {
        if (text.isNotBlank()) return text
        val fromCandidate = candidates.firstOrNull()?.content?.parts?.firstOrNull()?.text
        return fromCandidate?.takeIf { it.isNotBlank() } ?: ""
    }
}

@Serializable
data class Candidate(val content: Content? = null)

@Serializable
data class ActivityEvent(
    val id: Int = 0,
    val type: String = "tool",
    val title: String = "",
    val description: String = "",
    val status: String = "info",
    val t: Long = 0
)

/** Spoken reply: a list of base64 audio chunks (WAV) to be played in order. */
@Serializable
data class AudioReply(
    val format: String = "wav",
    val chunks: List<String> = emptyList(),
    val truncated: Boolean = false
)

@Serializable
data class ErrorBody(val error: String? = null)

fun JsonElement?.modelLabel(): String? = when (this) {
    is JsonPrimitive -> this.contentOrNull
    is JsonObject -> (this["label"] as? JsonPrimitive)?.contentOrNull
    else -> null
}

@kotlinx.serialization.Serializable
data class ExtractRequest(val action: String = "extract", val userText: String, val assistantText: String)
