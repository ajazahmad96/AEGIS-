package com.ajaz.aegis.data.auth

import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

private fun Request.isProtectedAegisCall(): Boolean {
    val p = url.encodedPath
    return p.endsWith("/api/chat") || p.endsWith("/api/memory")
}

/** Adds the Supabase access token (Authorization: Bearer) to calls to the AEGIS backend. */
class AuthInterceptor(private val auth: AuthRepository) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        if (!req.isProtectedAegisCall()) return chain.proceed(req)
        val token = runBlocking { auth.validAccessToken() } ?: return chain.proceed(req)   // no token -> server answers 401
        return chain.proceed(req.newBuilder().header("Authorization", "Bearer $token").build())
    }
}

/** On HTTP 401: refresh the session once and retry. If the session is really gone the user is signed out. */
class TokenAuthenticator(private val auth: AuthRepository) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        if (!response.request.isProtectedAegisCall()) return null
        if (response.priorResponse != null) return null                       // already retried once
        val failed = response.request.header("Authorization")?.removePrefix("Bearer ")
        val fresh = runBlocking { auth.tokenAfter401(failed) } ?: return null
        return response.request.newBuilder().header("Authorization", "Bearer $fresh").build()
    }
}
