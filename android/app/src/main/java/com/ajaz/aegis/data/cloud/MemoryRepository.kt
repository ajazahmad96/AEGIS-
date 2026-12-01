package com.ajaz.aegis.data.cloud

import android.content.SharedPreferences
import com.ajaz.aegis.data.remote.AegisApi
import com.ajaz.aegis.data.remote.ExtractRequest
import com.ajaz.aegis.util.ServerUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

data class Memory(val id: String, val content: String, val category: String, val updatedAt: String)

/**
 * Cloud memory (separate from chat history). View / edit / delete / clear / enable-disable all go to
 * Supabase under RLS, so the web app sees the same data. Relevant-memory retrieval and automatic
 * extraction happen server-side (api/chat.js, api/memory.js).
 */
class MemoryRepository(
    private val rest: SupabaseRest,
    private val prefs: SharedPreferences,
    private val api: AegisApi
) {
    private val _enabled = MutableStateFlow(prefs.getBoolean(K_ENABLED, true))
    val enabled: StateFlow<Boolean> = _enabled

    fun applyCloudEnabled(on: Boolean) { prefs.edit().putBoolean(K_ENABLED, on).apply(); _enabled.value = on }

    suspend fun list(): List<Memory> =
        rest.select("memories", listOf("select" to "id,content,category,updated_at", "order" to "updated_at.desc", "limit" to "500"))
            .mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                Memory(
                    id = o.s("id") ?: return@mapNotNull null, content = o.s("content").orEmpty(),
                    category = o.s("category") ?: "fact", updatedAt = o.s("updated_at").orEmpty()
                )
            }

    suspend fun update(id: String, content: String) {
        val text = content.trim().take(500)
        require(text.isNotEmpty())
        rest.patch(
            "memories", listOf("id" to "eq.$id"),
            buildJsonObject { put("content", text); put("source", "user"); put("updated_at", java.time.Instant.now().toString()) }
        )
    }

    suspend fun remove(id: String) = rest.delete("memories", listOf("id" to "eq.$id"))

    suspend fun clearAll(userId: String) = rest.delete("memories", listOf("user_id" to "eq.$userId"))

    /** Turn memory on/off for the whole account (stored in profiles.memory_enabled). */
    suspend fun setEnabled(on: Boolean, userId: String) {
        val body = buildJsonObject { put("memory_enabled", on) }
        val updated = rest.patch("profiles", listOf("id" to "eq.$userId"), body)
        if (updated.isEmpty()) rest.upsert("profiles", kotlinx.serialization.json.JsonArray(listOf(buildJsonObject { put("id", userId); put("memory_enabled", on) })))
        applyCloudEnabled(on)
    }

    /** Fire-and-forget after a finished reply in a NORMAL chat (never temporary, never with images). */
    suspend fun extract(baseUrl: String, userText: String, assistantText: String) {
        if (!_enabled.value || baseUrl.isBlank()) return
        runCatching {
            api.memory(ServerUrl.memoryEndpoint(baseUrl), ExtractRequest(userText = userText.take(2000), assistantText = assistantText.take(4000))).also {
                it.body()?.close(); it.errorBody()?.close()
            }
        }
    }

    private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull

    private companion object { const val K_ENABLED = "memory_on" }
}
