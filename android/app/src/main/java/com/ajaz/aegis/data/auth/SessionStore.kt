package com.ajaz.aegis.data.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** A started OAuth / recovery flow, kept so it survives the app being killed while the browser is open. */
data class PendingFlow(val verifier: String, val kind: String) // kind: "oauth" | "recovery"

/**
 * Stores the Supabase session in EncryptedSharedPreferences (AES-256, key in the Android Keystore).
 * The session survives closing the app and restarting the phone. Passwords are never stored.
 * If the keystore data is unreadable (e.g. restored from a backup onto a new phone) the file is reset
 * and the user simply signs in again; tokens are never written in plain text.
 */
class SessionStore(private val context: Context) {
    private val prefs: SharedPreferences? = open()
    private var memory: String? = null

    private fun create(): SharedPreferences {
        val key = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
        return EncryptedSharedPreferences.create(
            FILE, key, context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun open(): SharedPreferences? = try {
        create()
    } catch (e: Exception) {
        runCatching { context.deleteSharedPreferences(FILE) }
        try { create() } catch (e2: Exception) { null } // memory-only fallback, never plain text
    }

    @Synchronized
    fun save(s: Session) {
        val raw = buildJsonObject {
            put("at", s.accessToken); put("rt", s.refreshToken); put("exp", s.expiresAt)
            put("uid", s.account.userId); put("email", s.account.email)
            put("prov", s.account.provider); put("ver", s.account.verified)
        }.toString()
        memory = raw
        prefs?.edit()?.putString(K_SESSION, raw)?.apply()
    }

    @Synchronized
    fun load(): Session? {
        val raw = prefs?.getString(K_SESSION, null) ?: memory ?: return null
        return runCatching {
            val o: JsonObject = Json.parseToJsonElement(raw).jsonObject
            Session(
                accessToken = o["at"]!!.jsonPrimitive.content,
                refreshToken = o["rt"]!!.jsonPrimitive.content,
                expiresAt = o["exp"]!!.jsonPrimitive.longOrNull ?: 0L,
                account = Account(
                    userId = o["uid"]!!.jsonPrimitive.content,
                    email = o["email"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    provider = o["prov"]?.jsonPrimitive?.contentOrNull ?: "Email",
                    verified = o["ver"]?.jsonPrimitive?.booleanOrNull ?: false
                )
            )
        }.getOrNull()
    }

    @Synchronized
    fun clearSession() { memory = null; prefs?.edit()?.remove(K_SESSION)?.apply() }

    @Synchronized
    fun savePending(p: PendingFlow) {
        prefs?.edit()?.putString(K_PENDING, "${p.kind}|${p.verifier}")?.apply()
        pendingMemory = p
    }

    @Synchronized
    fun loadPending(): PendingFlow? {
        val raw = prefs?.getString(K_PENDING, null)
        if (raw == null) return pendingMemory
        val i = raw.indexOf('|'); if (i < 0) return null
        return PendingFlow(verifier = raw.substring(i + 1), kind = raw.substring(0, i))
    }

    @Synchronized
    fun clearPending() { pendingMemory = null; prefs?.edit()?.remove(K_PENDING)?.apply() }

    private var pendingMemory: PendingFlow? = null

    private companion object {
        const val FILE = "aegis_secure_session"
        const val K_SESSION = "session"
        const val K_PENDING = "pending_flow"
    }
}
