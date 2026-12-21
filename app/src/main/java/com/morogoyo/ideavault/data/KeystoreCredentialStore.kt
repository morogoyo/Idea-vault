package com.morogoyo.ideavault.data

import android.content.Context
import com.morogoyo.ideavault.core.crypto.WrappedKey
import java.io.File

/**
 * Stores S3 and WebDAV adapter credentials with Android Keystore AES-256-GCM (A14).
 * Secrets stay in memory only while a sync request is in flight.
 */
class KeystoreCredentialStore(
    context: Context,
    private val wrapper: AndroidKeystoreKeyWrapper = AndroidKeystoreKeyWrapper(CREDENTIAL_ALIAS),
) {
    private val directory = File(context.noBackupFilesDir, "vault/credentials").apply { mkdirs() }

    fun put(targetId: String, secret: String) {
        val wrapped = wrapper.wrap(secret.toByteArray(Charsets.UTF_8))
        File(directory, fileName(targetId)).writeBytes(wrapped.toStorageBytes())
    }

    fun get(targetId: String): String? {
        val file = File(directory, fileName(targetId))
        if (!file.exists()) return null
        val raw = wrapper.unwrap(WrappedKey.fromStorageBytes(file.readBytes()))
        return try {
            raw.toString(Charsets.UTF_8)
        } finally {
            raw.fill(0)
        }
    }

    fun delete(targetId: String) {
        File(directory, fileName(targetId)).delete()
    }

    private fun fileName(targetId: String): String =
        targetId.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".cred"

    companion object {
        const val CREDENTIAL_ALIAS = "idea_vault_sync_cred_wrap"
    }
}
