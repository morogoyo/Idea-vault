package com.morogoyo.ideavault.data

import com.morogoyo.ideavault.core.BlobHash
import com.morogoyo.ideavault.core.ContentHash
import com.morogoyo.ideavault.core.crypto.AesGcm
import com.morogoyo.ideavault.core.crypto.KeyWrapper
import com.morogoyo.ideavault.core.crypto.WrappedKey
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

    @Synchronized
    override fun put(bytes: ByteArray): BlobHash {
        val hash = ContentHash.sha256Hex(bytes)
        if (isComplete(hash)) return hash
        val fileKey = AesGcm.randomKey()
        try {
            val ciphertext = AesGcm.encrypt(fileKey, bytes, aad = hash.sha256.toByteArray())
            val wrapped = keyWrapper.wrap(fileKey).toStorageBytes()
            val keyTemp = File(directory, "${hash.sha256}.key.tmp")
            val blobTemp = File(directory, "${hash.sha256}.blob.tmp")
            keyTemp.writeBytes(wrapped)
            blobTemp.writeBytes(ciphertext)
            if (!keyTemp.renameTo(keyFile(hash))) {
                throw IllegalStateException("Could not atomically store wrapped blob key")
            }
            if (!blobTemp.renameTo(blobFile(hash))) {
                keyFile(hash).delete()
                throw IllegalStateException("Could not atomically store encrypted blob")
            }
        } finally {
            fileKey.fill(0)
        }
        return hash
    }

    override fun get(hash: BlobHash): ByteArray? {
        if (!isComplete(hash)) return null
        val fileKey = keyWrapper.unwrap(WrappedKey.fromStorageBytes(keyFile(hash).readBytes()))
        return try {
            AesGcm.decrypt(fileKey, blobFile(hash).readBytes(), aad = hash.sha256.toByteArray())
        } finally {
            fileKey.fill(0)
        }
    }

    override fun delete(hash: BlobHash) {
        blobFile(hash).delete()
        keyFile(hash).delete()
        File(directory, "${hash.sha256}.blob.tmp").delete()
        File(directory, "${hash.sha256}.key.tmp").delete()
    }

    override fun contains(hash: BlobHash): Boolean = isComplete(hash)

    private fun isComplete(hash: BlobHash): Boolean =
        blobFile(hash).exists() && keyFile(hash).exists()

    private fun blobFile(hash: BlobHash): File = File(directory, "${hash.sha256}.blob")

    private fun keyFile(hash: BlobHash): File = File(directory, "${hash.sha256}.key")
}
