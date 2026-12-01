package com.ajaz.aegis.data.cloud

import com.ajaz.aegis.BuildConfig
import com.ajaz.aegis.data.auth.AuthRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The server answered with an error status. */
class CloudHttpException(val status: Int, val body: String) : Exception("HTTP $status") {
    /** A request the server will never accept (bad data, forbidden): retrying will not help. */
    val permanent: Boolean get() = status in 400..499 && status != 401 && status != 408 && status != 429
}

/** The session is gone (revoked / invalid). The user has been signed out locally. */
class AuthLostException : Exception("session lost")

/**
 * Minimal PostgREST client. Every call carries the signed-in user's own access token, so Postgres
 * Row Level Security decides what is visible. Only the publishable key is used; never service_role.
 */
class SupabaseRest(private val auth: AuthRepository) {
    private val base = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
    private val key = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS).build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun select(table: String, params: List<Pair<String, String>>): JsonArray =
        call { token -> req(table, params, token).get().build() }.let(::toArray)

    suspend fun upsert(table: String, rows: JsonArray, onConflict: String = "id") {
        call { token ->
            req(table, listOf("on_conflict" to onConflict), token)
                .header("Prefer", "resolution=merge-duplicates,return=minimal")
                .post(rows.toString().toRequestBody(jsonType)).build()
        }
    }

    suspend fun insert(table: String, row: JsonObject) {
        call { token -> req(table, emptyList(), token).header("Prefer", "return=minimal").post(row.toString().toRequestBody(jsonType)).build() }
    }

    /** Returns the updated rows (empty when nothing matched). */
    suspend fun patch(table: String, filters: List<Pair<String, String>>, body: JsonObject): JsonArray =
        call { token ->
            req(table, filters, token).header("Prefer", "return=representation")
                .patch(body.toString().toRequestBody(jsonType)).build()
        }.let(::toArray)

    suspend fun delete(table: String, filters: List<Pair<String, String>>) {
        call { token -> req(table, filters, token).header("Prefer", "return=minimal").delete().build() }
    }

    private fun toArray(raw: String): JsonArray =
        if (raw.isBlank()) JsonArray(emptyList()) else (Json.parseToJsonElement(raw) as? JsonArray ?: JsonArray(emptyList()))

    private fun req(table: String, params: List<Pair<String, String>>, token: String): Request.Builder {
        val url = "$base/rest/v1/$table".toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        return Request.Builder().url(url).header("apikey", key).header("Authorization", "Bearer $token").header("Accept", "application/json")
    }

    private suspend fun call(build: (String) -> Request): String = withContext(Dispatchers.IO) {
        var token = auth.validAccessToken() ?: throw AuthLostException()
        repeat(2) { attempt ->
            val (code, body) = http.newCall(build(token)).execute().use { it.code to it.body?.string().orEmpty() }
            if (code in 200..299) return@withContext body
            if (code == 401 && attempt == 0) { token = auth.tokenAfter401(token) ?: throw AuthLostException(); return@repeat }
            if (code == 401) { auth.signOutLocal("Your session has expired. Please sign in again."); throw AuthLostException() }
            throw CloudHttpException(code, body)
        }
        throw IOException("unreachable")
    }
}
