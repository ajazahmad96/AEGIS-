package com.ajaz.aegis.util

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object ServerUrl {
    /**
     * Turns user input into a clean base URL (no trailing slash), or null if invalid.
     * - HTTPS only
     * - accepts input with or without scheme, and with a trailing /api/chat
     */
    fun normalize(input: String): String? {
        var s = input.trim()
        if (s.isEmpty()) return null
        if (!s.contains("://")) s = "https://$s"
        val url = s.toHttpUrlOrNull() ?: return null
        if (!url.isHttps) return null

        var path = url.encodedPath.trimEnd('/')
        path = when {
            path.endsWith("/api/chat") -> path.removeSuffix("/api/chat")
            path.endsWith("/api") -> path.removeSuffix("/api")
            else -> path
        }
        val root = url.newBuilder()
            .username("")
            .password("")
            .encodedPath("/")
            .query(null)
            .fragment(null)
            .build()
            .toString()
            .trimEnd('/')
        return root + path
    }

    fun chatEndpoint(base: String): String = "$base/api/chat"

    fun memoryEndpoint(base: String): String = "$base/api/memory"
}
