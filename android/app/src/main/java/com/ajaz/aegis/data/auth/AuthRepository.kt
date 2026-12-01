package com.ajaz.aegis.data.auth

import android.net.Uri
import com.ajaz.aegis.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Supabase Auth (GoTrue) over plain HTTPS, using only the PUBLISHABLE key.
 *
 *  - Session persisted in [SessionStore] (encrypted); restored on every launch; refreshed automatically.
 *  - A refresh that fails because the device is offline NEVER signs the user out. Only a definitive
 *    rejection from the server (revoked / invalid refresh token) does.
 *  - Logout uses scope=local: it ends only THIS device's session; the web session is untouched.
 *  - Google sign-in, e-mail confirmation and password reset use the browser + PKCE + the aegis://auth/callback link.
 */
class AuthRepository(
    context: android.content.Context,
    private val scope: CoroutineScope
) {
    private val base = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
    private val key = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()
    private val redirect = BuildConfig.AUTH_REDIRECT
    private val store = SessionStore(context)
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val refreshLock = Mutex()

    @Volatile private var current: Session? = null
    private var recoverySession: Session? = null

    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    val state: StateFlow<AuthState> = _state

    val configured: Boolean get() = base.isNotEmpty() && key.isNotEmpty()

    // ------------------------------------------------------------------ session lifecycle

    /** Called once at app start. Shows the app immediately when a session exists (also when offline). */
    suspend fun restore() {
        if (!configured) { _state.value = AuthState.SignedOut(NOT_CONFIGURED); return }
        val s = store.load()
        if (s == null || !s.account.verified) { store.clearSession(); _state.value = AuthState.SignedOut(); return }
        current = s
        _state.value = AuthState.SignedIn(s.account)
        if (s.expiresWithin(60_000)) scope.launch(Dispatchers.IO) { refresh(s.refreshToken) }
    }

    fun currentAccount(): Account? = current?.account

    /** A usable access token, refreshing it first if it is about to expire. Null when signed out. */
    suspend fun validAccessToken(): String? {
        val s = current ?: return null
        if (!s.expiresWithin(60_000)) return s.accessToken
        return when (val r = refresh(s.refreshToken)) {
            is Refreshed.Ok -> r.session.accessToken
            Refreshed.Network -> s.accessToken       // offline: the request will fail by itself, we stay signed in
            Refreshed.Invalid -> null
        }
    }

    /** Called after the server answered 401 for [failedToken]. Returns a new token, or null (signed out). */
    suspend fun tokenAfter401(failedToken: String?): String? {
        val s = current ?: return null
        if (failedToken != null && s.accessToken != failedToken) return s.accessToken // someone already refreshed
        return when (val r = refresh(s.refreshToken, force = true)) {
            is Refreshed.Ok -> r.session.accessToken
            else -> null
        }
    }

    private sealed interface Refreshed {
        data class Ok(val session: Session) : Refreshed
        data object Invalid : Refreshed
        data object Network : Refreshed
    }

    private suspend fun refresh(refreshToken: String, force: Boolean = false): Refreshed = refreshLock.withLock {
        val now = current
        // another caller may have refreshed while we waited for the lock
        if (now != null && now.refreshToken != refreshToken && !now.expiresWithin(60_000)) return Refreshed.Ok(now)
        if (now == null) return Refreshed.Invalid
        try {
            val (code, body) = post("/auth/v1/token?grant_type=refresh_token", buildJsonObject { put("refresh_token", now.refreshToken) })
            if (code in 200..299) {
                val s = parseSession(body) ?: return Refreshed.Network
                persist(s, announce = false)
                return Refreshed.Ok(s)
            }
            if (code == 429 || code >= 500) return Refreshed.Network
            // 400/401/403: the refresh token is revoked, reused or the session was deleted
            signOutLocal("Your session has ended. Please sign in again.")
            Refreshed.Invalid
        } catch (e: IOException) {
            Refreshed.Network
        }
    }

    private fun persist(s: Session, announce: Boolean = true) {
        store.save(s); current = s
        if (announce) _state.value = AuthState.SignedIn(s.account)
    }

    /** Ends only this device's session. Does not touch other devices. */
    fun signOutLocal(message: String? = null) {
        val tokenForRemote = current?.accessToken
        current = null; recoverySession = null
        store.clearSession(); store.clearPending()
        _state.value = AuthState.SignedOut(message)
        if (tokenForRemote != null) scope.launch(Dispatchers.IO) {          // best effort; scope=local revokes THIS session only
            runCatching { post("/auth/v1/logout?scope=local", null, tokenForRemote) }
        }
    }

    // ------------------------------------------------------------------ e-mail + password

    suspend fun signIn(email: String, password: String): AuthResult = guarded {
        val (code, body) = post("/auth/v1/token?grant_type=password", buildJsonObject { put("email", email); put("password", password) })
        if (code !in 200..299) return@guarded failure(code, body)
        val s = parseSession(body) ?: return@guarded AuthResult.Error(GENERIC)
        if (!s.account.verified) {
            runCatching { post("/auth/v1/logout?scope=local", null, s.accessToken) }
            _state.value = AuthState.NeedsVerification(email)
            return@guarded AuthResult.Info("Please verify your email first.")
        }
        persist(s); AuthResult.Ok
    }

    suspend fun signUp(email: String, password: String): AuthResult = guarded {
        val (code, body) = post("/auth/v1/signup?redirect_to=${Uri.encode(redirect)}", buildJsonObject { put("email", email); put("password", password) })
        if (code !in 200..299) return@guarded failure(code, body)
        val o = parse(body)
        val identities = o?.get("identities") as? JsonArray ?: (o?.get("user")?.jsonObject?.get("identities") as? JsonArray)
        if (identities != null && identities.isEmpty()) {
            return@guarded AuthResult.Error("An account with this email already exists. Try signing in, or reset your password.")
        }
        val s = parseSession(body)                                  // only when confirmation is switched off server-side
        if (s != null && s.account.verified) { persist(s); return@guarded AuthResult.Ok }
        if (s != null) runCatching { post("/auth/v1/logout?scope=local", null, s.accessToken) }
        _state.value = AuthState.NeedsVerification(email)
        AuthResult.Ok
    }

    suspend fun resendVerification(email: String): AuthResult = guarded {
        val (code, body) = post("/auth/v1/resend?redirect_to=${Uri.encode(redirect)}", buildJsonObject { put("type", "signup"); put("email", email) })
        if (code !in 200..299) failure(code, body)
        else AuthResult.Info("Email sent again. It can take a minute — check spam too.")
    }

    suspend fun sendPasswordReset(email: String): AuthResult = guarded {
        val verifier = Pkce.verifier()
        store.savePending(PendingFlow(verifier, "recovery"))
        val (code, body) = post(
            "/auth/v1/recover?redirect_to=${Uri.encode(redirect)}",
            buildJsonObject { put("email", email); put("code_challenge", Pkce.challenge(verifier)); put("code_challenge_method", "s256") }
        )
        if (code !in 200..299) failure(code, body)
        else AuthResult.Info("If an account exists for that email, a reset link is on its way. Open it on this phone.") // same answer either way
    }

    suspend fun setNewPassword(password: String): AuthResult = guarded {
        val s = recoverySession ?: return@guarded AuthResult.Error("That reset link has expired. Request a new one.")
        val (code, body) = put("/auth/v1/user", buildJsonObject { put("password", password) }, s.accessToken)
        if (code !in 200..299) return@guarded failure(code, body)
        recoverySession = null
        persist(s); AuthResult.Ok
    }

    // ------------------------------------------------------------------ Google (browser + PKCE)

    /** The URL to open in the browser. The code verifier is saved, so it survives the app being killed. */
    fun googleSignInUrl(): String? {
        if (!configured) return null
        val verifier = Pkce.verifier()
        store.savePending(PendingFlow(verifier, "oauth"))
        return "$base/auth/v1/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("provider", "google")
            .addQueryParameter("redirect_to", redirect)
            .addQueryParameter("code_challenge", Pkce.challenge(verifier))
            .addQueryParameter("code_challenge_method", "s256")
            .build().toString()
    }

    /** Handles aegis://auth/callback (Google, e-mail confirmation, password reset). Returns a message to show, if any. */
    suspend fun handleCallback(uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val err = uri.getQueryParameter("error_description") ?: uri.getQueryParameter("error")
            val frag = uri.encodedFragment?.let { Uri.parse("x://x?$it") }
            val fragErr = frag?.getQueryParameter("error_description") ?: frag?.getQueryParameter("error")
            if (err != null || fragErr != null) {
                store.clearPending()
                return@withContext "Sign-in didn’t complete. The link may have expired — please try again."
            }
            val code = uri.getQueryParameter("code")
            if (code != null) {
                val pending = store.loadPending()
                    ?: return@withContext "That link can’t be used on this device. Sign in with your email and password."
                val (status, body) = post(
                    "/auth/v1/token?grant_type=pkce",
                    buildJsonObject { put("auth_code", code); put("code_verifier", pending.verifier) }
                )
                store.clearPending()
                if (status !in 200..299) return@withContext (failure(status, body) as AuthResult.Error).message
                val s = parseSession(body) ?: return@withContext GENERIC
                return@withContext finishLogin(s, recovery = pending.kind == "recovery")
            }
            val at = frag?.getQueryParameter("access_token")
            val rt = frag?.getQueryParameter("refresh_token")
            if (at != null && rt != null) {                             // e-mail confirmation link (implicit flow)
                val (status, body) = get("/auth/v1/user", at)
                if (status !in 200..299) return@withContext GENERIC
                val user = parse(body) ?: return@withContext GENERIC
                val exp = frag?.getQueryParameter("expires_in")?.toLongOrNull() ?: 3600L
                val s = sessionFrom(at, rt, System.currentTimeMillis() + exp * 1000, user)
                return@withContext finishLogin(s, recovery = frag?.getQueryParameter("type") == "recovery")
            }
            null
        } catch (e: IOException) {
            "Can’t reach the server. Check your connection and open the link again."
        }
    }

    private fun finishLogin(s: Session, recovery: Boolean): String? {
        if (recovery) { recoverySession = s; _state.value = AuthState.Recovery; return null }
        if (!s.account.verified) { _state.value = AuthState.NeedsVerification(s.account.email); return "Please verify your email first." }
        persist(s); return null
    }

    // ------------------------------------------------------------------ http + parsing

    private inline fun guarded(block: () -> AuthResult): AuthResult = try {
        if (!configured) AuthResult.Error(NOT_CONFIGURED) else block()
    } catch (e: IOException) {
        AuthResult.Error("Can’t reach the server. Check your connection and try again.")
    } catch (e: Exception) {
        AuthResult.Error(GENERIC)
    }

    private fun request(path: String, token: String?): Request.Builder = Request.Builder()
        .url("$base$path")
        .header("apikey", key)
        .header("Authorization", "Bearer ${token ?: key}")

    private suspend fun post(path: String, body: JsonObject?, token: String? = null): Pair<Int, String> = withContext(Dispatchers.IO) {
        val rb = (body?.toString() ?: "{}").toRequestBody(jsonType)
        exec(request(path, token).post(rb).build())
    }

    private suspend fun put(path: String, body: JsonObject, token: String): Pair<Int, String> = withContext(Dispatchers.IO) {
        exec(request(path, token).put(body.toString().toRequestBody(jsonType)).build())
    }

    private suspend fun get(path: String, token: String): Pair<Int, String> = withContext(Dispatchers.IO) {
        exec(request(path, token).get().build())
    }

    private fun exec(req: Request): Pair<Int, String> = http.newCall(req).execute().use { it.code to (it.body?.string().orEmpty()) }

    private fun parse(raw: String): JsonObject? = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull

    private fun parseSession(raw: String): Session? {
        val o = parse(raw) ?: return null
        val at = o.str("access_token") ?: return null
        val rt = o.str("refresh_token") ?: return null
        val user = o["user"] as? JsonObject ?: return null
        val expiresAt = (o["expires_at"] as? JsonPrimitive)?.longOrNull?.let { it * 1000 }
            ?: (System.currentTimeMillis() + ((o["expires_in"] as? JsonPrimitive)?.longOrNull ?: 3600L) * 1000)
        return sessionFrom(at, rt, expiresAt, user)
    }

    private fun sessionFrom(at: String, rt: String, expiresAt: Long, user: JsonObject): Session {
        val provider = ((user["app_metadata"] as? JsonObject)?.str("provider")) ?: "email"
        val verified = !user.str("email_confirmed_at").isNullOrEmpty() || !user.str("confirmed_at").isNullOrEmpty()
        return Session(
            accessToken = at, refreshToken = rt, expiresAt = expiresAt,
            account = Account(
                userId = user.str("id").orEmpty(), email = user.str("email").orEmpty(),
                provider = if (provider == "google") "Google" else "Email", verified = verified
            )
        )
    }

    private fun failure(status: Int, raw: String): AuthResult.Error {
        val o = parse(raw)
        val code = (o?.str("error_code") ?: o?.str("error") ?: "").lowercase()
        val msg = (o?.str("msg") ?: o?.str("message") ?: o?.str("error_description") ?: "").lowercase()
        return AuthResult.Error(
            when {
                code == "invalid_credentials" || "invalid login credentials" in msg -> "That email or password isn’t right."
                code == "email_not_confirmed" || "email not confirmed" in msg -> "Please verify your email first. Check your inbox for the confirmation link."
                code == "user_already_exists" || "already registered" in msg -> "An account with this email already exists. Try signing in instead."
                code == "weak_password" || "password should" in msg -> "Choose a stronger password (at least 8 characters, mixing letters and numbers)."
                code == "same_password" -> "Choose a password you haven’t used before."
                status == 429 || "rate limit" in code || "rate limit" in msg -> "Too many attempts. Please wait a minute and try again."
                code == "validation_failed" || "invalid email" in msg || "unable to validate email" in msg -> "Enter a valid email address."
                code == "signup_disabled" -> "New sign-ups are turned off."
                "expired" in msg || "expired" in code -> "That link has expired. Request a new one."
                else -> GENERIC
            }
        )
    }

    companion object {
        const val GENERIC = "Something went wrong. Please try again."
        const val NOT_CONFIGURED = "Sign-in isn’t configured in this build (missing Supabase settings)."
        const val MIN_PASSWORD = 8
    }
}
