package com.morogoyo.ideavault.sync

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
)

data class HttpResponse(
    val status: Int,
    val headers: Map<String, String>,
    val body: ByteArray,
)

fun interface HttpTransport {
    fun execute(request: HttpRequest): HttpResponse
}

class UrlConnectionTransport(
    private val allowLoopbackHttpForTests: Boolean = false,
    private val pinnedCertSha256: String? = null,
) : HttpTransport {
    private val client: OkHttpClient = buildClient()

    override fun execute(request: HttpRequest): HttpResponse {
        HttpsPolicy.requireHttps(request.url, allowLoopbackHttpForTests)
        val builder = Request.Builder().url(request.url)
        request.headers.forEach { (key, value) -> builder.header(key, value) }
        val media = (request.headers["Content-Type"] ?: request.headers["content-type"] ?: "application/octet-stream")
            .toMediaType()
        val body = request.body?.toRequestBody(media)
        builder.method(request.method, if (request.method == "GET" || request.method == "HEAD") null else body ?: ByteArray(0).toRequestBody(media))
        client.newCall(builder.build()).execute().use { response ->
            val headers = response.headers.toMultimap().mapValues { it.value.joinToString(",") }
            return HttpResponse(response.code, headers, response.body?.bytes() ?: ByteArray(0))
        }
    }

    private fun buildClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
        if (!pinnedCertSha256.isNullOrBlank()) {
            val trust = PinningTrustManager(pinnedCertSha256)
            val context = SSLContext.getInstance("TLS")
            context.init(null, arrayOf<TrustManager>(trust), null)
            builder.sslSocketFactory(context.socketFactory, trust)
            builder.hostnameVerifier { _, _ -> true }
        }
        return builder.build()
    }
}

class PinningTrustManager(
    private val expectedSha256: String,
    private val delegate: X509TrustManager = systemTrustManager(),
) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
        delegate.checkClientTrusted(chain, authType)
    }

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        val fingerprint = sha256Fingerprint(chain.first())
        if (!fingerprint.equals(normalize(expectedSha256), ignoreCase = true)) {
            throw java.security.cert.CertificateException(
                "WebDAV certificate fingerprint mismatch; connection refused",
            )
        }
        try {
            delegate.checkServerTrusted(chain, authType)
        } catch (_: Exception) {
            // Self-signed / private CA certificates are accepted only when the pin matches.
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers

    companion object {
        fun sha256Fingerprint(certificate: X509Certificate): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            return digest.joinToString(separator = "") { byte -> "%02X".format(byte) }
        }

        fun normalize(fingerprint: String): String =
            fingerprint.replace(":", "").replace(" ", "").uppercase()

        fun matches(certificate: X509Certificate, expectedSha256: String): Boolean =
            sha256Fingerprint(certificate).equals(normalize(expectedSha256), ignoreCase = true)

        private fun systemTrustManager(): X509TrustManager {
            val factory = javax.net.ssl.TrustManagerFactory.getInstance(
                javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm(),
            )
            factory.init(null as java.security.KeyStore?)
            return factory.trustManagers.filterIsInstance<X509TrustManager>().first()
        }
    }
}
