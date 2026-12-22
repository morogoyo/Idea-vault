package com.morogoyo.ideavault.core.sync

import com.morogoyo.ideavault.core.backup.BackupCrypto
import com.morogoyo.ideavault.core.backup.BackupCryptoException
import com.morogoyo.ideavault.core.backup.BackupFormat
import com.morogoyo.ideavault.core.backup.BackupLayout
import com.morogoyo.ideavault.core.backup.ManifestCodec
import com.morogoyo.ideavault.core.storage.LocalSchema
import com.morogoyo.ideavault.core.storage.SchemaMigrator
import com.morogoyo.ideavault.core.storage.SchemaVersion
import com.morogoyo.ideavault.core.storage.SqlEngine
import java.nio.file.Files

sealed class RestoreSecret {
    data class Passphrase(val value: String) : RestoreSecret()
    data class Recovery(val value: String) : RestoreSecret()
    data object Unencrypted : RestoreSecret()
}

data class RestoreReport(
    val ideaCount: Int,
    val projectCount: Int,
    val promptCount: Int,
    val blobCount: Int,
)

class RestoreFailedException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * Fresh-install restore. Failures refuse the restore and leave the destination
 * replica untouched.
 */
class RestoreEngine(
    private val destination: VaultReplica,
    private val destinationSnapshots: com.morogoyo.ideavault.core.storage.SnapshotStore,
    private val openSnapshotEngine: (java.nio.file.Path) -> SqlEngine,
    private val snapshotImporter: ((ByteArray) -> Unit)? = null,
) {
    suspend fun restore(adapter: CoreSyncAdapter, secret: RestoreSecret): RestoreReport {
        val beforeIdeas = destination.ideas.listIncludingDeleted()
        val snapshotPath = destinationSnapshots.vacuumIntoSnapshot()
        try {
            adapter.connect()
            val manifestBytes = adapter.getObject(BackupLayout.manifestPath())
                ?: throw RestoreFailedException("backup manifest is missing")
            val manifest = try {
                ManifestCodec.decode(manifestBytes)
            } catch (error: Exception) {
                throw RestoreFailedException("manifest authentication failed", error)
            }
            if (manifest.formatVersion > BackupFormat.VERSION) {
                throw RestoreFailedException("backup format is newer than this app")
            }
            val dataKey = unlock(manifest, secret)
            try {
                BackupCrypto.verifyManifest(manifest, dataKey)
            } catch (error: BackupCryptoException) {
                throw RestoreFailedException("manifest authentication failed", error)
            }
            val session = BackupSession(manifest, dataKey, manifest.encryptionEnabled)
            lastUnlockedSession = session
            val snapshotObject = latestSnapshot(adapter)
                ?: throw RestoreFailedException("backup has no snapshot")
            val snapshotRaw = adapter.getObject(snapshotObject)
                ?: throw RestoreFailedException("latest snapshot is missing")
            val snapshotPlain = decrypt(session, snapshotObject, snapshotRaw)
            val coveredSequences = snapshotCoveredSequences(snapshotPlain)
            val stagedChanges = stageChanges(adapter, session, coveredSequences)
            val stagedBlobs = stageBlobs(adapter, session, stagedChanges, snapshotPlain)
            destination.engine.inTransaction {
                importSnapshot(snapshotPlain)
                applyStagedChanges(stagedChanges, coveredSequences)
                stagedBlobs.forEach { (hash, plain) ->
                    destination.blobs.put(plain)
                    destination.syncStore.markBlob(hash, pending = false, byteSize = plain.size)
                }
            }
            destinationSnapshots.deleteSnapshot(snapshotPath)
            return RestoreReport(
                ideaCount = destination.ideas.listIncludingDeleted().size,
                projectCount = destination.projects.listAll().size,
                promptCount = destination.prompts.listAll().size,
                blobCount = destination.ideas.listIncludingDeleted().flatMap { idea ->
                    listOfNotNull(idea.audioBlob, idea.inkBlob, idea.inkPreviewBlob)
                }.distinct().count { destination.blobs.contains(it) },
            )
        } catch (error: Exception) {
            destinationSnapshots.restore(snapshotPath)
            destinationSnapshots.deleteSnapshot(snapshotPath)
            val after = destination.ideas.listIncludingDeleted()
            if (after.map { it.id to it.typedText } != beforeIdeas.map { it.id to it.typedText } &&
                beforeIdeas.isNotEmpty()
            ) {
                throw RestoreFailedException("restore failed and local state was rolled back", error)
            }
            throw if (error is RestoreFailedException) error else RestoreFailedException(
                error.message ?: "restore failed",
                error,
            )
        }
    }

    var lastUnlockedSession: BackupSession? = null
        private set

    private fun unlock(manifest: com.morogoyo.ideavault.core.backup.BackupManifest, secret: RestoreSecret): ByteArray? {
        if (!manifest.encryptionEnabled) {
            if (secret !is RestoreSecret.Unencrypted) {
                throw RestoreFailedException("backup is not encrypted; refusing passphrase restore of an unencrypted manifest")
            }
            return null
        }
        return try {
            when (secret) {
                is RestoreSecret.Passphrase -> BackupCrypto.unlockWithPassphrase(manifest, secret.value)
                is RestoreSecret.Recovery -> BackupCrypto.unlockWithRecovery(manifest, secret.value)
                RestoreSecret.Unencrypted -> throw RestoreFailedException("encrypted backup requires a passphrase or recovery key")
            }
        } catch (error: BackupCryptoException) {
            throw RestoreFailedException(error.message ?: "wrong secret", error)
        }
    }

    private suspend fun latestSnapshot(adapter: CoreSyncAdapter): String? =
        ChangePaths.latestSnapshot(
            adapter.listObjects("${BackupFormat.ROOT}/snapshots/").map { it.path },
        )

    private fun decrypt(session: BackupSession, path: String, raw: ByteArray): ByteArray =
        try {
            if (session.encryptionEnabled) {
                BackupCrypto.decryptObject(session.dataKey!!, path, raw)
            } else {
                raw
            }
        } catch (error: Exception) {
            throw RestoreFailedException("object authentication failed", error)
        }

    private fun snapshotCoveredSequences(bytes: ByteArray): Map<String, Long> {
        if (JsonVaultSnapshot.isJsonSnapshot(bytes)) {
            return JsonVaultSnapshot.coveredSequences(bytes)
        }
        val temp = Files.createTempFile("idea-vault-remote-snapshot-meta", ".db")
        return try {
            Files.write(temp, bytes)
            val source = openSnapshotEngine(temp)
            try {
                runCatching { com.morogoyo.ideavault.core.storage.SqlSyncStore(source).coveredSequences() }
                    .getOrDefault(emptyMap())
            } finally {
                source.close()
            }
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private fun importSnapshot(bytes: ByteArray) {
        if (snapshotImporter != null) {
            snapshotImporter.invoke(bytes)
            return
        }
        if (JsonVaultSnapshot.isJsonSnapshot(bytes)) {
            JsonVaultSnapshot.import(bytes, destination.engine)
            return
        }
        val temp = Files.createTempFile("idea-vault-remote-snapshot", ".db")
        try {
            Files.write(temp, bytes)
            val source = openSnapshotEngine(temp)
            try {
                destination.engine.inTransaction {
                copyReplica(source, destination.engine)
            }
            } finally {
                source.close()
            }
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private suspend fun stageChanges(
        adapter: CoreSyncAdapter,
        session: BackupSession,
        coveredSequences: Map<String, Long>,
    ): List<Pair<ChangeRecord, String>> {
        val refs = adapter.listObjects("${BackupFormat.ROOT}/changes/")
            .filter { ChangePaths.isChange(it.path) && !ChangePaths.isCollisionRename(it.path) }
            .distinctBy { it.path }
            .sortedWith(compareBy({ ChangePaths.parseDevice(it.path) }, { ChangePaths.parseSequence(it.path) ?: 0L }))
        val uncovered = refs.filter { ref ->
            val device = ChangePaths.parseDevice(ref.path).orEmpty()
            val sequence = ChangePaths.parseSequence(ref.path) ?: 0L
            sequence > (coveredSequences[device] ?: 0L)
        }
        requireContiguousChanges(uncovered.map { it.path }, coveredSequences)
        return uncovered.map { ref ->
            val raw = adapter.getObject(ref.path)
                ?: throw RestoreFailedException("change object is missing: ${ref.path}")
            val plain = decrypt(session, ref.path, raw)
            ChangeCodec.decode(plain) to BackupCrypto.sha256Hex(plain)
        }
    }

    private suspend fun stageBlobs(
        adapter: CoreSyncAdapter,
        session: BackupSession,
        changes: List<Pair<ChangeRecord, String>>,
        snapshotPlain: ByteArray,
    ): Map<String, ByteArray> {
        val hashes = (changes.flatMap { it.first.referencedBlobs() } + snapshotReferencedBlobs(snapshotPlain)).distinct()
        val staged = linkedMapOf<String, ByteArray>()
        hashes.forEach { hash ->
            val path = BackupLayout.blobPath(hash)
            val raw = adapter.getObject(path) ?: return@forEach
            val plain = decrypt(session, path, raw)
            if (BackupCrypto.sha256Hex(plain) != hash) {
                throw RestoreFailedException("blob hash mismatch for $hash")
            }
            staged[hash] = plain
        }
        return staged
    }

    private fun snapshotReferencedBlobs(bytes: ByteArray): List<String> {
        if (JsonVaultSnapshot.isJsonSnapshot(bytes)) {
            return JsonVaultSnapshot.referencedBlobs(bytes)
        }
        val temp = Files.createTempFile("idea-vault-remote-snapshot-blobs", ".db")
        return try {
            Files.write(temp, bytes)
            val source = openSnapshotEngine(temp)
            try {
                source.query("SELECT audio_blob, ink_blob, ink_preview_blob FROM ideas").flatMap { row ->
                    listOf("audio_blob", "ink_blob", "ink_preview_blob").mapNotNull { column ->
                        row[column]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
                    }
                }
            } finally {
                source.close()
            }
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private fun applyStagedChanges(changes: List<Pair<ChangeRecord, String>>, coveredSequences: Map<String, Long>) {
        val merge = MergeEngine(
            ideas = destination.ideas,
            projects = destination.projects,
            prompts = destination.prompts,
            syncStore = destination.syncStore,
            clockMs = { System.currentTimeMillis() },
        )
        changes.forEach { (record, hash) ->
            if (record.sequence > (coveredSequences[record.deviceId.value] ?: 0L)) {
                merge.apply(record, hash)
            }
        }
    }

    private fun requireContiguousChanges(paths: List<String>, coveredSequences: Map<String, Long>) {
        paths.groupBy { ChangePaths.parseDevice(it) }.forEach { (device, devicePaths) ->
            val covered = coveredSequences[device.orEmpty()] ?: 0L
            val sequences = devicePaths.mapNotNull { ChangePaths.parseSequence(it) }.sorted()
            sequences.forEachIndexed { index, seq ->
                val expected = covered + index + 1
                if (seq != expected) {
                    throw RestoreFailedException("change sequence gap for device $device: expected $expected but found $seq")
                }
            }
        }
    }
}

fun copyReplica(source: SqlEngine, destination: SqlEngine) {
    if (destination.userVersion() == 0) {
        LocalSchema.applyV1(destination)
    }
    SchemaMigrator(
        engine = destination,
        snapshots = NoOpSnapshotStore,
    ).migrateTo(SchemaVersion.CURRENT)
    destination.inTransaction {
    listOf("ideas", "projects", "prompts", "settings", "suggestion_dismissals", "attachments").forEach { table ->
        destination.execute("DELETE FROM $table")
        source.query("SELECT * FROM $table").forEach { row ->
            val columns = row.keys.toList()
            val placeholders = columns.joinToString(",") { "?" }
            destination.execute(
                "INSERT INTO $table (${columns.joinToString(",")}) VALUES ($placeholders)",
                columns.map { row[it] },
            )
        }
    }
    destination.execute("DELETE FROM ideas_fts")
    destination.query("SELECT id, title, typed_text, transcript, ocr_text, deleted FROM ideas").forEach { row ->
        val deleted = when (val value = row["deleted"]) {
            is Number -> value.toInt() != 0
            is String -> value != "0"
            else -> false
        }
        if (!deleted) {
            destination.execute(
                "INSERT INTO ideas_fts (idea_id, title, body, transcript, ocr) VALUES (?, ?, ?, ?, ?)",
                listOf(row["id"], row["title"], row["typed_text"], row["transcript"], row["ocr_text"]),
            )
        }
    }
    }
}

object NoOpSnapshotStore : com.morogoyo.ideavault.core.storage.SnapshotStore {
    override fun vacuumIntoSnapshot(): String = "noop"
    override fun restore(snapshotPath: String) = Unit
    override fun deleteSnapshot(snapshotPath: String) = Unit
}
