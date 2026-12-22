package com.morogoyo.ideavault.sync

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.security.KeyStore
import java.security.cert.X509Certificate

class S3WebDavAdapterTest {
    @Test
    fun s3RejectsPlainHttpInProduction() {
        val thrown = runCatching {
            S3SyncAdapter(
                targetId = "s3",
                config = S3Config(
                    endpoint = "http://example.invalid",
                    region = "us-east-1",
                    bucket = "vault",
                    accessKey = "AKIATEST",
                    secretKey = "secret",
                ),
            )
        }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
        assertTrue(thrown!!.message!!.contains("HTTPS"))
    }

    @Test
    fun webDavRejectsPlainHttpInProduction() {
        val thrown = runCatching {
            WebDavSyncAdapter(
                targetId = "dav",
                config = WebDavConfig(
                    endpoint = "http://example.invalid/remote.php/dav",
                    username = "user",
                    password = "pass",
                ),
            )
        }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
    }

    @Test
    fun s3ContractAgainstLoopbackFixture() = runBlocking {
        LoopbackS3Server("vault").use { server ->
            val adapter = S3SyncAdapter(
                targetId = "s3-loop",
                config = S3Config(
                    endpoint = server.endpoint,
                    region = "us-east-1",
                    bucket = "vault",
                    accessKey = "AKIATESTKEY",
                    secretKey = "test-secret-key",
                    allowLoopbackHttpForTests = true,
                ),
            )
            contractPutGet(adapter)
            contractCollision(adapter)
            contractRejectsLiveDb(adapter)
        }
    }

    @Test
    fun webDavContractAgainstLoopbackFixture() = runBlocking {
        LoopbackWebDavServer().use { server ->
            val adapter = WebDavSyncAdapter(
                targetId = "dav-loop",
                config = WebDavConfig(
                    endpoint = server.endpoint,
                    username = "user",
                    password = "pass",
                    allowLoopbackHttpForTests = true,
                ),
            )
            contractPutGet(adapter)
            contractCollision(adapter)
            contractRejectsLiveDb(adapter)
        }
    }

    @Test
    fun sigV4ProducesCanonicalAuthorizationHeaders() {
        val signed = AwsSigV4.sign(
            method = "PUT",
            url = "https://s3.example.test/vault/idea-vault/manifest.json",
            headers = mapOf("content-type" to "application/json"),
            payload = "{}".toByteArray(),
            accessKey = "AKIATESTKEY",
            secretKey = "test-secret-key",
            region = "us-east-1",
            now = java.time.Instant.parse("2026-01-02T03:04:05Z"),
        )
        assertTrue(signed.headers.getValue("Authorization").startsWith("AWS4-HMAC-SHA256 "))
        assertEquals("20260102T030405Z", signed.headers["x-amz-date"])
        assertTrue(signed.headers.containsKey("x-amz-content-sha256"))
        assertTrue(signed.canonicalRequest.contains("PUT"))
        assertTrue(signed.stringToSign.contains("AWS4-HMAC-SHA256"))
    }

    @Test
    fun matchingCertificatePinIsAcceptedAndMismatchIsRefused() {
        val cert = selfSignedCertificate()
        val fingerprint = PinningTrustManager.sha256Fingerprint(cert)
        assertTrue(PinningTrustManager.matches(cert, fingerprint))
        val matcher = PinningTrustManager(fingerprint)
        matcher.checkServerTrusted(arrayOf(cert), "RSA")
        val mismatch = PinningTrustManager("00".repeat(32))
        val thrown = runCatching { mismatch.checkServerTrusted(arrayOf(cert), "RSA") }.exceptionOrNull()
        assertTrue(thrown is java.security.cert.CertificateException)
        assertFalse(PinningTrustManager.matches(cert, "11".repeat(32)))
    }

    private fun selfSignedCertificate(): X509Certificate {
        val dir = Files.createTempDirectory("idea-vault-cert")
        val store = dir.resolve("test.p12")
        val keytool = ProcessBuilder(
            "keytool",
            "-genkeypair",
            "-alias", "test",
            "-keyalg", "RSA",
            "-keysize", "2048",
            "-validity", "2",
            "-keystore", store.toString(),
            "-storetype", "PKCS12",
            "-storepass", "changeit",
            "-dname", "CN=idea-vault-test",
            "-noprompt",
        ).inheritIO().start()
        check(keytool.waitFor() == 0) { "keytool failed to create a test certificate" }
        val keyStore = KeyStore.getInstance("PKCS12")
        Files.newInputStream(store).use { keyStore.load(it, "changeit".toCharArray()) }
        return keyStore.getCertificate("test") as X509Certificate
    }
}
