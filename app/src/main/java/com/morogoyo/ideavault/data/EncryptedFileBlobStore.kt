package com.morogoyo.ideavault.data

import com.morogoyo.ideavault.core.BlobHash
import com.morogoyo.ideavault.core.ContentHash
import com.morogoyo.ideavault.core.crypto.AesGcm
import com.morogoyo.ideavault.core.crypto.KeyWrapper
import com.morogoyo.ideavault.core.storage.BlobStore
import java.io.File

/**
 * App-private encrypted blob files. Each blob uses a random AES-256-GCM file key
 * wrapped by Keystore. Backup/extraction rules exclude this directory.
 */
class EncryptedFileBlobStore(
    private val directory: File,
    private val keyWrapper: KeyWrapper,
) : BlobStore {
    init {
        directory.mkdirs()
    }

    override fun put(bytes: ByteArray): BlobHash {
        val hash = ContentHash.sha256Hex(bytes)
        val blobFile = blobFile(hash)
        val keyFile = keyFile(hash)
        if (!blobFile.exists()) {
            val fileKey = AesGcm.randomKey()
            val ciphertext = AesGcm.encrypt(fileKey, bytes, aad = hash.sha256.toByteArray())
            blobFile.writeBytes(ciphertext)
            keyFile.writeBytes(keyWrapper.wrap(fileKey).toStorageBytes())
            fileKey.fill(0)
        }
        return hash
    }

    override fun get(hash: BlobHash): ByteArray? {
        val blobFile = blobFile(hash)
        val keyFile = keyFile(hash)
        if (!blobFile.exists() || !keyFile.exists()) return null
        val fileKey = keyWrapper.unwrap(com.morogoyo.ideavault.core.crypto.WrappedKey.fromStorageBytes(keyFile.readBytes()))
        return try {
            AesGcm.decrypt(fileKey, blobFile.readBytes(), aad = hash.sha256.toByteArray())
        } finally {
            fileKey.fill(0)
        }
    }

    override fun delete(hash: BlobHash) {
        blobFile(hash).delete()
        keyFile(hash).delete()
    }

    override fun contains(hash: BlobHash): Boolean = blobFile(hash).exists()

    private fun blobFile(hash: BlobHash): File = File(directory, "${hash.sha256}.blob")

    private fun keyFile(hash: BlobHash): File = File(directory, "${hash.sha256}.key")
}
