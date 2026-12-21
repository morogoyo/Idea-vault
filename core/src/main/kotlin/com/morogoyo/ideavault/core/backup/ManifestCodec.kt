package com.morogoyo.ideavault.core.backup

import com.morogoyo.ideavault.core.DeviceId

object ManifestCodec {
    fun encode(manifest: BackupManifest): ByteArray = JsonLite.stringify(toMap(manifest, includeTag = true))
        .toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray): BackupManifest {
        val root = try {
            JsonLite.parseObject(bytes.toString(Charsets.UTF_8))
        } catch (error: Exception) {
            throw BackupCryptoException("manifest is not valid JSON", error)
        }
        val encryptionEnabled = root.jsonBoolean("encryptionEnabled")
        return BackupManifest(
            formatVersion = root.jsonLong("formatVersion").toInt().let { if (it == 0) BackupFormat.VERSION else it },
            encryptionEnabled = encryptionEnabled,
            argon2id = root.jsonObject("argon2id")?.toParams(),
            recoveryArgon2id = root.jsonObject("recoveryArgon2id")?.toParams(),
            passphraseWrappedDataKeyBase64 = root.jsonStringOrNull("passphraseWrappedDataKeyBase64"),
            recoveryWrappedDataKeyBase64 = root.jsonStringOrNull("recoveryWrappedDataKeyBase64"),
            devices = root.jsonList("devices").map { DeviceId(it.toString()) },
            authenticationTagBase64 = root.jsonStringOrNull("authenticationTagBase64"),
        )
    }

    fun canonicalBytes(manifest: BackupManifest): ByteArray =
        JsonLite.stringify(toMap(manifest, includeTag = false)).toByteArray(Charsets.UTF_8)

    private fun toMap(manifest: BackupManifest, includeTag: Boolean): Map<String, Any?> {
        val map = linkedMapOf<String, Any?>(
            "formatVersion" to manifest.formatVersion,
            "encryptionEnabled" to manifest.encryptionEnabled,
            "argon2id" to manifest.argon2id?.toMap(),
            "recoveryArgon2id" to manifest.recoveryArgon2id?.toMap(),
            "passphraseWrappedDataKeyBase64" to manifest.passphraseWrappedDataKeyBase64,
            "recoveryWrappedDataKeyBase64" to manifest.recoveryWrappedDataKeyBase64,
            "devices" to manifest.devices.map { it.value },
        )
        if (includeTag) {
            map["authenticationTagBase64"] = manifest.authenticationTagBase64
        }
        return map
    }

    private fun Argon2idParams.toMap(): Map<String, Any?> = linkedMapOf(
        "memoryKib" to memoryKib,
        "iterations" to iterations,
        "parallelism" to parallelism,
        "saltBase64" to saltBase64,
    )

    private fun Map<String, Any?>.toParams(): Argon2idParams = Argon2idParams(
        memoryKib = jsonLong("memoryKib").toInt(),
        iterations = jsonLong("iterations").toInt(),
        parallelism = jsonLong("parallelism").toInt(),
        saltBase64 = jsonString("saltBase64"),
    )
}
