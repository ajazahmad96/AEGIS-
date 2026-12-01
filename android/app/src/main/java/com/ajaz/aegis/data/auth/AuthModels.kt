package com.ajaz.aegis.data.auth

/** What the UI may show about the signed-in account. Always comes from the real Supabase session. */
data class Account(
    val userId: String,
    val email: String,
    /** "Google" or "Email" */
    val provider: String,
    val verified: Boolean
)

/** The persisted Supabase session (tokens stay inside [SessionStore]; the UI only sees [Account]). */
data class Session(
    val accessToken: String,
    val refreshToken: String,
    /** Epoch millis when the access token expires. */
    val expiresAt: Long,
    val account: Account
) {
    fun expiresWithin(ms: Long, now: Long = System.currentTimeMillis()) = expiresAt - now <= ms
}

sealed interface AuthState {
    /** Restoring the saved session. */
    data object Loading : AuthState
    data class SignedOut(val message: String? = null) : AuthState
    /** Registered but the e-mail address is not confirmed yet. */
    data class NeedsVerification(val email: String) : AuthState
    /** The user opened a password-reset link and must choose a new password. */
    data object Recovery : AuthState
    data class SignedIn(val account: Account) : AuthState
}

/** Result of a form action; [message] is already user-friendly. */
sealed interface AuthResult {
    data object Ok : AuthResult
    data class Info(val message: String) : AuthResult
    data class Error(val message: String) : AuthResult
}
