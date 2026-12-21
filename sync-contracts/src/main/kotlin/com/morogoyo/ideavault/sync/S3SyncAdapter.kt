package com.morogoyo.ideavault.sync

import com.morogoyo.ideavault.core.sync.HealthStatus
import com.morogoyo.ideavault.core.sync.PutObjectResult
import com.morogoyo.ideavault.core.sync.RemoteObjectRef
import com.morogoyo.ideavault.core.sync.SyncObjectGuard
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class S3Config(
    val endpoint: String,
    val region: String,
    val bucket: String,
    val prefix: String = "",
    val accessKey: String,
    val secretKey: String,
    val pathStyle: Boolean = true,
    val allowLoopbackHttpForTests: Boolean = false,
)

class S3SyncAdapter(
    override val targetId: String,
    private val config: S3Config,
    private val transport: HttpTransport = UrlConnectionTransport(config.allowLoopbackHttpForTests),
) : SyncAdapter {
    private var connected = false

    init {
        HttpsPolicy.requireHttps(config.endpoint, config.allowLoopbackHttpForTests)
    }

    override suspend fun connect() {
        connected = true
        healthCheck()
    }

    override suspend fun listChanges(sinceSequence: Long?): List<RemoteObjectRef> =
        listObjects("idea-vault/changes/").filter { ref ->
            sinceSequence == null || (ref.sequence ?: 0L) > sinceSequence
        }

    override suspend fun listObjects(prefix: String): List<RemoteObjectRef> {
        check(connected) { "adapter is not connected" }
        val keys = mutableListOf<String>()
        var token: String? = null
        do {
            val query = buildString {
                append("list-type=2&prefix=${encode(qualify(prefix))}")
                if (!token.isNullOrBlank()) append("&continuation-token=${encode(token!!)}")
            }
            val response = signed("GET", query = query, body = ByteArray(0))
            if (response.status == 404) {
                require(keys.isEmpty()) { "S3 list page returned 404 after a partial listing" }
                return emptyList()
            }
            require(response.status in 200..299) { "S3 list failed with HTTP ${response.status}" }
            val xml = response.body.toString(Charsets.UTF_8)
            keys += Regex("<Key>([^<]+)</Key>").findAll(xml).map { xmlUnescape(it.groupValues[1]) }
            val truncated = xml.contains("<IsTruncated>true</IsTruncated>", ignoreCase = true)
            token = if (truncated) {
                val next = Regex("<NextContinuationToken>([^<]+)</NextContinuationToken>").find(xml)?.groupValues?.get(1)
                require(!next.isNullOrBlank()) { "S3 list was truncated without a continuation token" }
                next
            } else {
                null
            }
        } while (!token.isNullOrBlank())
        return keys.map { key ->
            val path = unqualify(key)
            RemoteObjectRef(
                path = path,
                contentHash = "",
                sequence = path.substringAfterLast('/').substringBefore(".change").toLongOrNull(),
            )
        }
    }

    override suspend fun putObject(path: String, bytes: ByteArray, contentHash: String): PutObjectResult {
        check(connected) { "adapter is not connected" }
        SyncObjectGuard.requireAllowed(path)
        val existing = headObject(path)
        if (existing != null) {
            return PutObjectResult.ALREADY_PRESENT_SAME_HASH
        }
        putNew(path, bytes)
        return PutObjectResult.WRITTEN
    }

    override suspend fun getObject(path: String): ByteArray? {
        SyncObjectGuard.requireAllowed(path)
        val response = signed("GET", key = qualify(path), body = ByteArray(0))
        return when (response.status) {
            404 -> null
            in 200..299 -> response.body
            else -> error("S3 get failed with HTTP ${response.status}")
        }
    }

    override suspend fun headObject(path: String): RemoteObjectRef? {
        val response = signed("HEAD", key = qualify(path), body = ByteArray(0))
        return if (response.status in 200..299) {
            RemoteObjectRef(path, response.headers.entries.firstOrNull { it.key.equals("ETag", true) }?.value.orEmpty(), null)
        } else {
            null
        }
    }

    override suspend fun deleteObject(path: String) {
        val response = signed("DELETE", key = qualify(path), body = ByteArray(0))
        require(response.status in 200..299 || response.status == 204 || response.status == 404) {
            "S3 delete failed with HTTP ${response.status}"
        }
    }

    override suspend fun healthCheck(): HealthStatus {
        return try {
            val response = signed("GET", query = "list-type=2&max-keys=1", body = ByteArray(0))
            when (response.status) {
                in 200..299 -> HealthStatus.HEALTHY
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

    private fun putNew(path: String, bytes: ByteArray) {
        val response = signed("PUT", key = qualify(path), body = bytes)
        require(response.status in 200..299) { "S3 put failed with HTTP ${response.status}" }
    }

    private fun signed(method: String, key: String? = null, query: String? = null, body: ByteArray): HttpResponse {
        val url = objectUrl(key, query)
        HttpsPolicy.requireHttps(url, config.allowLoopbackHttpForTests)
        val signed = AwsSigV4.sign(
            method = method,
            url = url,
            headers = mapOf("content-type" to "application/octet-stream"),
            payload = body,
            accessKey = config.accessKey,
            secretKey = config.secretKey,
            region = config.region,
        )
        return transport.execute(HttpRequest(method, url, signed.headers, if (method == "GET" || method == "HEAD" || method == "DELETE") null else body))
    }

    private fun objectUrl(key: String?, query: String?): String {
        val endpoint = config.endpoint.trimEnd('/')
        val encodedKey = key?.split('/')?.joinToString("/") { encode(it) }
        val base = if (config.pathStyle) {
            if (encodedKey == null) "$endpoint/${config.bucket}" else "$endpoint/${config.bucket}/$encodedKey"
        } else {
            val uri = java.net.URI(endpoint)
            val hostBase = "${uri.scheme}://${config.bucket}.${uri.host}${if (uri.port == -1) "" else ":${uri.port}"}"
            if (encodedKey == null) hostBase else "$hostBase/$encodedKey"
        }
        return if (query.isNullOrBlank()) base else "$base?$query"
    }

    private fun objectPrefix(): String {
        val prefix = config.prefix.trim('/')
        return if (prefix.isEmpty()) "" else "$prefix/"
    }

    private fun qualify(path: String): String {
        val prefix = objectPrefix()
        val trimmed = path.trimStart('/')
        return if (prefix.isEmpty()) trimmed else prefix + trimmed
    }

    private fun unqualify(key: String): String {
        val prefix = objectPrefix()
        return if (prefix.isNotEmpty() && key.startsWith(prefix)) key.removePrefix(prefix) else key
    }

    private fun xmlUnescape(value: String): String =
        value.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20")

    private fun sha256(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString(separator = "") { byte -> "%02x".format(byte) }
}
