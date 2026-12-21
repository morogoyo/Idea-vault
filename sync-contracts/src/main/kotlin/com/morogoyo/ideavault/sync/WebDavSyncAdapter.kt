package com.morogoyo.ideavault.sync

import com.morogoyo.ideavault.core.sync.HealthStatus
import com.morogoyo.ideavault.core.sync.PutObjectResult
import com.morogoyo.ideavault.core.sync.RemoteObjectRef
import com.morogoyo.ideavault.core.sync.SyncObjectGuard
import java.util.Base64

data class WebDavConfig(
    val endpoint: String,
    val username: String,
    val password: String,
    val certFingerprintSha256: String? = null,
    val allowLoopbackHttpForTests: Boolean = false,
)

class WebDavSyncAdapter(
    override val targetId: String,
    private val config: WebDavConfig,
    private val transport: HttpTransport = UrlConnectionTransport(
        allowLoopbackHttpForTests = config.allowLoopbackHttpForTests,
        pinnedCertSha256 = config.certFingerprintSha256,
    ),
) : SyncAdapter {
    private var connected = false

    init {
        HttpsPolicy.requireHttps(config.endpoint, config.allowLoopbackHttpForTests)
    }

    override suspend fun connect() {
        connected = true
        mkcolParents("idea-vault/")
        mkcolParents("idea-vault/snapshots/")
        mkcolParents("idea-vault/changes/")
        mkcolParents("idea-vault/blobs/")
    }

    override suspend fun listChanges(sinceSequence: Long?): List<RemoteObjectRef> =
        listObjects("idea-vault/changes/").filter { ref ->
            sinceSequence == null || (ref.sequence ?: 0L) > sinceSequence
        }

    override suspend fun listObjects(prefix: String): List<RemoteObjectRef> {
        check(connected) { "adapter is not connected" }
        val collected = mutableListOf<RemoteObjectRef>()
        walk(prefix.trimEnd('/') + "/", collected)
        return collected.filter { !it.path.endsWith("/") }
    }

    override suspend fun putObject(path: String, bytes: ByteArray, contentHash: String): PutObjectResult {
        check(connected) { "adapter is not connected" }
        SyncObjectGuard.requireAllowed(path)
        mkcolParents(path.substringBeforeLast('/', missingDelimiterValue = "") + "/")
        val existing = headObject(path)
        if (existing != null) {
            return PutObjectResult.ALREADY_PRESENT_SAME_HASH
        }
        putNew(path, bytes)
        return PutObjectResult.WRITTEN
    }

    override suspend fun getObject(path: String): ByteArray? {
        SyncObjectGuard.requireAllowed(path)
        val response = request("GET", path)
        return when (response.status) {
            404 -> null
            in 200..299 -> response.body
            else -> error("WebDAV get failed with HTTP ${response.status}")
        }
    }

    override suspend fun headObject(path: String): RemoteObjectRef? {
        val response = request("HEAD", path)
        return if (response.status in 200..299) RemoteObjectRef(path, "", null) else null
    }

    override suspend fun deleteObject(path: String) {
        val response = request("DELETE", path)
        require(response.status in 200..299 || response.status == 204 || response.status == 404) {
            "WebDAV delete failed with HTTP ${response.status}"
        }
    }

    override suspend fun healthCheck(): HealthStatus {
        return try {
            val response = request("PROPFIND", "", extraHeaders = mapOf("Depth" to "0"))
            when (response.status) {
                in 200..299, 207 -> HealthStatus.HEALTHY
                401, 403 -> HealthStatus.AUTH_REQUIRED
                else -> HealthStatus.UNREACHABLE
            }
        } catch (_: Exception) {
            HealthStatus.UNREACHABLE
        }
    }

    override suspend fun disconnect() {
        connected = false
    }

    private fun walk(prefix: String, into: MutableList<RemoteObjectRef>) {
        val response = request(
            "PROPFIND",
            prefix,
            extraHeaders = mapOf("Depth" to "1"),
            body = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/></d:prop></d:propfind>"""
                .toByteArray(),
        )
        if (response.status == 404) return
        val xml = response.body.toString(Charsets.UTF_8)
        val hrefs = Regex("<(?:[A-Za-z0-9]+:)?href>([^<]+)</(?:[A-Za-z0-9]+:)?href>", RegexOption.IGNORE_CASE)
            .findAll(xml)
            .map { it.groupValues[1] }
            .toList()
        hrefs.forEach { href ->
            val path = relativePath(href)
            if (path.trimEnd('/') == prefix.trimEnd('/')) return@forEach
            if (path.endsWith("/") || href.endsWith("/")) {
                if (path.startsWith(prefix.trimEnd('/'))) walk(path, into)
            } else if (path.isNotBlank()) {
                into += RemoteObjectRef(
                    path = path,
                    contentHash = "",
                    sequence = path.substringAfterLast('/').substringBefore(".change").toLongOrNull(),
                )
            }
        }
    }

    private fun mkcolParents(path: String) {
        val parts = path.trim('/').split('/').filter { it.isNotEmpty() }
        var current = ""
        parts.forEach { part ->
            current = if (current.isEmpty()) "$part/" else "$current$part/"
            request("MKCOL", current)
        }
    }

    private fun putNew(path: String, bytes: ByteArray) {
        val response = request("PUT", path, body = bytes)
        require(response.status in 200..299 || response.status == 201 || response.status == 204) {
            "WebDAV put failed with HTTP ${response.status}"
        }
    }

    private fun request(
        method: String,
        path: String,
        extraHeaders: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
    ): HttpResponse {
        val url = config.endpoint.trimEnd('/') + "/" + path.trimStart('/')
        HttpsPolicy.requireHttps(url, config.allowLoopbackHttpForTests)
        val token = Base64.getEncoder().encodeToString("${config.username}:${config.password}".toByteArray())
        val headers = mutableMapOf(
            "Authorization" to "Basic $token",
        )
        headers.putAll(extraHeaders)
        return transport.execute(HttpRequest(method, url, headers, body))
    }

    private fun relativePath(href: String): String {
        val endpoint = java.net.URI(config.endpoint)
        val basePath = endpoint.path.orEmpty().trimEnd('/')
        val hrefPath = when {
            href.startsWith("http://") || href.startsWith("https://") -> java.net.URI(href).path.orEmpty()
            else -> href
        }
        val decoded = decodePercent(hrefPath)
        val stripped = when {
            basePath.isEmpty() -> decoded
            decoded == basePath || decoded == "$basePath/" -> ""
            decoded.startsWith("$basePath/") -> decoded.removePrefix(basePath)
            else -> decoded
        }
        return stripped.trimStart('/')
    }

    private fun decodePercent(value: String): String {
        val out = StringBuilder()
        var index = 0
        while (index < value.length) {
            val ch = value[index]
            if (ch == '%' && index + 2 < value.length) {
                val hex = value.substring(index + 1, index + 3)
                out.append(hex.toInt(16).toChar())
                index += 3
            } else {
                out.append(ch)
                index++
            }
        }
        return out.toString()
    }
}
