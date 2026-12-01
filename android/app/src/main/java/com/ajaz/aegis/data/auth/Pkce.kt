package com.ajaz.aegis.data.auth

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

/** PKCE (RFC 7636) so an intercepted redirect cannot be exchanged by another app. */
object Pkce {
    fun verifier(): String {
        val bytes = ByteArray(48)
        SecureRandom().nextBytes(bytes)
        return b64(bytes)
    }

    fun challenge(verifier: String): String =
        b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    private fun b64(bytes: ByteArray) =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
}
