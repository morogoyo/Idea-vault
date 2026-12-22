package com.morogoyo.ideavault.core.backup

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.SecureRandom
import java.util.Base64

object Argon2idFloor {
    const val MEMORY_KIB: Int = 64 * 1024
    const val ITERATIONS: Int = 3
    const val PARALLELISM_MIN: Int = 1
    const val PARALLELISM_MAX: Int = 4
    const val DEFAULT_PARALLELISM: Int = 1
    const val SALT_BYTES: Int = 16
    const val KEY_BYTES: Int = 32

    fun requireFloor(params: Argon2idParams) {
        require(params.memoryKib >= MEMORY_KIB) { "Argon2id memory floor is 64 MiB" }
        require(params.iterations >= ITERATIONS) { "Argon2id iterations floor is 3" }
        require(params.parallelism in PARALLELISM_MIN..PARALLELISM_MAX) {
            "Argon2id parallelism must be 1..4"
        }
    }

    fun production(salt: ByteArray, parallelism: Int = DEFAULT_PARALLELISM): Argon2idParams =
        Argon2idParams(
            memoryKib = MEMORY_KIB,
            iterations = ITERATIONS,
            parallelism = parallelism,
            saltBase64 = Base64.getEncoder().encodeToString(salt),
        )

    fun randomSalt(random: SecureRandom = SecureRandom()): ByteArray =
        ByteArray(SALT_BYTES).also { random.nextBytes(it) }
}

/**
 * Pure-JVM Argon2id KDF (A11). Parameters below the documented floor are rejected
 * before any derivation runs.
 */
object Argon2idKdf {
    fun derive(secret: CharArray, params: Argon2idParams): ByteArray {
        Argon2idFloor.requireFloor(params)
        val salt = Base64.getDecoder().decode(params.saltBase64)
        require(salt.isNotEmpty()) { "Argon2id salt must not be empty" }
        val builder = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(params.iterations)
            .withMemoryAsKB(params.memoryKib)
            .withParallelism(params.parallelism)
            .withSalt(salt)
        val generator = Argon2BytesGenerator()
        generator.init(builder.build())
        val out = ByteArray(Argon2idFloor.KEY_BYTES)
        val password = String(secret).toByteArray(Charsets.UTF_8)
        try {
            generator.generateBytes(password, out)
        } finally {
            password.fill(0)
        }
        return out
    }

    fun derive(secret: String, params: Argon2idParams): ByteArray =
        derive(secret.toCharArray(), params)
}
