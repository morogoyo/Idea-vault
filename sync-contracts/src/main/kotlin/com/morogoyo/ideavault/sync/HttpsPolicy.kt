package com.morogoyo.ideavault.sync

import java.net.URI

object HttpsPolicy {
    fun requireHttps(url: String, allowLoopbackHttpForTests: Boolean = false) {
        val uri = URI(url)
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme == "https") return
        val host = uri.host?.lowercase().orEmpty()
        val loopback = host == "127.0.0.1" || host == "localhost" || host == "::1"
        if (allowLoopbackHttpForTests && scheme == "http" && loopback) return
        throw IllegalArgumentException("Idea Vault only connects over HTTPS.")
    }

    fun isHttps(url: String): Boolean = runCatching {
        URI(url).scheme.equals("https", ignoreCase = true)
    }.getOrDefault(false)
}
