package com.morogoyo.ideavault.sync

import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class SignedHeaders(
    val headers: Map<String, String>,
    val canonicalRequest: String,
    val stringToSign: String,
)

/**
 * AWS Signature Version 4 signer for S3-compatible HTTPS requests.
 */
object AwsSigV4 {
    private val AMZ_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val DATE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC)

    fun sign(
        method: String,
        url: String,
        headers: Map<String, String>,
        payload: ByteArray,
        accessKey: String,
        secretKey: String,
        region: String,
        service: String = "s3",
        now: Instant = Instant.now(),
    ): SignedHeaders {
        val uri = URI(url)
        val amzDate = AMZ_DATE.format(now)
        val dateStamp = DATE_STAMP.format(now)
        val payloadHash = sha256Hex(payload)
        val host = if (uri.port == -1) uri.host else "${uri.host}:${uri.port}"
        val signed = linkedMapOf<String, String>()
        headers.forEach { (key, value) -> signed[key.lowercase()] = value.trim() }
        signed["host"] = host
        signed["x-amz-date"] = amzDate
        signed["x-amz-content-sha256"] = payloadHash
        val signedHeaderNames = signed.keys.sorted()
        val canonicalHeaders = signedHeaderNames.joinToString(separator = "") { name ->
            "$name:${signed.getValue(name)}\n"
        }
        val signedHeaders = signedHeaderNames.joinToString(separator = ";")
        val canonicalQuery = canonicalQuery(uri.rawQuery)
        val canonicalUri = canonicalUri(uri.rawPath)
        val canonicalRequest = listOf(
            method.uppercase(),
            canonicalUri,
            canonicalQuery,
            canonicalHeaders,
            signedHeaders,
            payloadHash,
        ).joinToString(separator = "\n")
        val credentialScope = "$dateStamp/$region/$service/aws4_request"
        val stringToSign = listOf(
            "AWS4-HMAC-SHA256",
            amzDate,
            credentialScope,
            sha256Hex(canonicalRequest.toByteArray(StandardCharsets.UTF_8)),
        ).joinToString(separator = "\n")
        val signingKey = signingKey(secretKey, dateStamp, region, service)
        val signature = hmacHex(signingKey, stringToSign)
        val authorization =
            "AWS4-HMAC-SHA256 Credential=$accessKey/$credentialScope, SignedHeaders=$signedHeaders, Signature=$signature"
        val out = headers.toMutableMap()
        out["Host"] = host
        out["x-amz-date"] = amzDate
        out["x-amz-content-sha256"] = payloadHash
        out["Authorization"] = authorization
        return SignedHeaders(out, canonicalRequest, stringToSign)
    }

    private fun canonicalUri(rawPath: String?): String {
        val path = if (rawPath.isNullOrEmpty()) "/" else rawPath
        return path.split('/').joinToString("/") { segment ->
            uriEncode(decode(segment), encodeSlash = false)
        }.ifEmpty { "/" }
            .let { if (path.startsWith("/") && !it.startsWith("/")) "/$it" else it }
    }

    private fun canonicalQuery(rawQuery: String?): String {
        if (rawQuery.isNullOrBlank()) return ""
        return rawQuery.split('&')
            .map { pair ->
                val idx = pair.indexOf('=')
                val key = if (idx >= 0) pair.substring(0, idx) else pair
                val value = if (idx >= 0) pair.substring(idx + 1) else ""
                uriEncode(decode(key), encodeSlash = true) to uriEncode(decode(value), encodeSlash = true)
            }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .joinToString("&") { "${it.first}=${it.second}" }
    }

    private fun signingKey(secret: String, dateStamp: String, region: String, service: String): ByteArray {
        val kDate = hmac(("AWS4$secret").toByteArray(StandardCharsets.UTF_8), dateStamp)
        val kRegion = hmac(kDate, region)
        val kService = hmac(kRegion, service)
        return hmac(kService, "aws4_request")
    }

    private fun hmac(key: ByteArray, data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data.toByteArray(StandardCharsets.UTF_8))
    }

    private fun hmacHex(key: ByteArray, data: String): String =
        hmac(key, data).joinToString(separator = "") { byte -> "%02x".format(byte) }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(separator = "") { byte -> "%02x".format(byte) }

    private fun uriEncode(value: String, encodeSlash: Boolean): String {
        val out = StringBuilder()
        value.toByteArray(StandardCharsets.UTF_8).forEach { byte ->
            val ch = byte.toInt().toChar()
            val unreserved = ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '_' || ch == '.' || ch == '~'
            if (unreserved || (!encodeSlash && ch == '/')) {
                out.append(ch)
            } else {
                out.append("%%%02X".format(byte.toInt() and 0xFF))
            }
        }
        return out.toString()
    }

    private fun decode(value: String): String = java.net.URLDecoder.decode(value, StandardCharsets.UTF_8)
}
