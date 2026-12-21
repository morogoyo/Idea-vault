package com.morogoyo.ideavault.core.sync

import com.morogoyo.ideavault.core.Clock
import com.morogoyo.ideavault.core.ContentHash
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.backup.BackupCrypto
import com.morogoyo.ideavault.core.backup.BackupLayout
import com.morogoyo.ideavault.core.backup.BackupManifest
import com.morogoyo.ideavault.core.backup.ManifestCodec
import com.morogoyo.ideavault.core.storage.SqlEngine

data class TargetSyncResult(
    val targetId: String,
    val success: Boolean,
    val error: String? = null,
    val uploadedChanges: Int = 0,
    val pulledChanges: Int = 0,
)

data class FanOutResult(
    val results: List<TargetSyncResult>,
) {
    val anySuccess: Boolean get() = results.any { it.success }
}

class SyncEngine(
    private val replica: VaultReplica,
    private val clock: Clock,
    private val snapshotExporter: SnapshotExporter,
) {
    private val merge = MergeEngine(
        ideas = replica.ideas,
        projects = replica.projects,
        prompts = replica.prompts,
        syncStore = replica.syncStore,
        clockMs = { clock.nowEpochMs() },
    )
    val uploadOrder: MutableList<String> = mutableListOf()

    fun recordIdeaChange(idea: Idea) {
        val seq = replica.syncStore.nextLocalSequence(replica.deviceId)
        val kind = if (idea.deleted) ChangeKind.IDEA_TOMBSTONE else ChangeKind.IDEA_UPSERT
        val record = ChangeRecord(
            sequence = seq,
            deviceId = replica.deviceId,
            parentRevision = idea.parentRevision,
            kind = kind,
            idea = idea,
        )
        val payload = ChangeCodec.encode(record)
        replica.syncStore.appendPending(record, BackupCrypto.sha256Hex(payload), clock.nowEpochMs())
        record.referencedBlobs().forEach { hash ->
            replica.syncStore.markBlob(hash, pending = false, byteSize = 0)
        }
    }

    fun recordProjectChange(project: com.morogoyo.ideavault.core.Project) {
        val seq = replica.syncStore.nextLocalSequence(replica.deviceId)
        val record = ChangeRecord(
            sequence = seq,
            deviceId = replica.deviceId,
            parentRevision = null,
            kind = ChangeKind.PROJECT_UPSERT,
            project = project,
        )
        val payload = ChangeCodec.encode(record)
        replica.syncStore.appendPending(record, BackupCrypto.sha256Hex(payload), clock.nowEpochMs())
    }

    fun recordPromptChange(prompt: com.morogoyo.ideavault.core.Prompt) {
        val seq = replica.syncStore.nextLocalSequence(replica.deviceId)
        val record = ChangeRecord(
            sequence = seq,
            deviceId = replica.deviceId,
            parentRevision = null,
            kind = ChangeKind.PROMPT_UPSERT,
            prompt = prompt,
        )
        val payload = ChangeCodec.encode(record)
        replica.syncStore.appendPending(record, BackupCrypto.sha256Hex(payload), clock.nowEpochMs())
    }

    suspend fun syncAll(
        adapters: List<CoreSyncAdapter>,
        session: BackupSession,
    ): FanOutResult {
        val results = adapters.map { adapter ->
            try {
                syncTarget(adapter, session)
            } catch (error: Exception) {
                replica.syncStore.putState(
                    replica.syncStore.state(adapter.targetId).copy(lastError = error.message),
                )
                TargetSyncResult(adapter.targetId, success = false, error = error.message)
            }
        }
        if (results.isNotEmpty() && results.all { it.success }) {
            val watermark = adapters.minOfOrNull { replica.syncStore.state(it.targetId).lastPushedSequence } ?: 0L
            replica.syncStore.prunePendingThrough(watermark)
        }
        return FanOutResult(results)
    }

    suspend fun syncTarget(adapter: CoreSyncAdapter, session: BackupSession): TargetSyncResult {
        adapter.connect()
        uploadOrder.clear()
        ensureManifest(adapter, session)
        val pulled = pull(adapter, session)
        val pushResult = push(adapter, session)
        maybeSnapshot(adapter, session)
        compactSnapshots(adapter)
        replica.syncStore.putState(
            replica.syncStore.state(adapter.targetId).copy(
                lastBackupEpochMs = clock.nowEpochMs(),
                lastPushedSequence = pushResult.highestUploadedSequence,
                lastError = null,
            ),
        )
        return TargetSyncResult(
            targetId = adapter.targetId,
            success = true,
            uploadedChanges = pushResult.uploaded,
            pulledChanges = pulled,
        )
    }

    private suspend fun ensureManifest(adapter: CoreSyncAdapter, session: BackupSession) {
        val existing = adapter.getObject(BackupLayout.manifestPath())
        if (existing == null) {
            putEncrypted(adapter, session, BackupLayout.manifestPath(), ManifestCodec.encode(session.manifest), encrypt = false)
        } else {
            val remote = ManifestCodec.decode(existing)
            if (remote.formatVersion > session.manifest.formatVersion) {
                throw IllegalStateException("remote backup format is newer; refusing to overwrite")
            }
            if (remote.encryptionEnabled != session.encryptionEnabled) {
                throw IllegalStateException("local and remote backup encryption modes differ")
            }
            if (session.encryptionEnabled) {
                BackupCrypto.verifyManifest(remote, session.dataKey)
            } else {
                BackupCrypto.verifyManifest(remote, null)
            }
        }
    }

    private data class PushResult(val uploaded: Int, val highestUploadedSequence: Long)

    private suspend fun push(adapter: CoreSyncAdapter, session: BackupSession): PushResult {
        var uploaded = 0
        val alreadyPushed = replica.syncStore.state(adapter.targetId).lastPushedSequence
        var highest = alreadyPushed
        replica.syncStore.pendingChangesAfter(alreadyPushed).forEach { pending ->
            pending.record.referencedBlobs().forEach { hash ->
                val bytes = replica.blobs.get(com.morogoyo.ideavault.core.BlobHash(hash)) ?: return@forEach
                val path = BackupLayout.blobPath(hash)
                putEncrypted(adapter, session, path, bytes, encrypt = session.encryptionEnabled)
            }
            val path = BackupLayout.changePath(pending.record.deviceId, pending.record.sequence)
            val payload = ChangeCodec.encode(pending.record)
            putEncrypted(adapter, session, path, payload, encrypt = session.encryptionEnabled)
            uploaded++
            highest = maxOf(highest, pending.record.sequence)
        }
        return PushResult(uploaded, highest)
    }

    private suspend fun pull(adapter: CoreSyncAdapter, session: BackupSession): Int {
        var pulled = 0
        val objects = adapter.listObjects(BackupLayout.manifestPath().substringBeforeLast('/') + "/")
        objects.filter { ChangePaths.isChange(it.path) && !ChangePaths.isCollisionRename(it.path) }
            .distinctBy { it.path }
            .sortedWith(compareBy({ ChangePaths.parseDevice(it.path) }, { ChangePaths.parseSequence(it.path) ?: 0L }))
            .forEach { ref ->
                val raw = adapter.getObject(ref.path) ?: return@forEach
                val plain = decodeObject(session, ref.path, raw)
                val record = ChangeCodec.decode(plain)
                record.referencedBlobs().forEach { hash ->
                    fetchBlob(adapter, session, hash)
                }
                val outcome = merge.apply(record, BackupCrypto.sha256Hex(plain))
                if (outcome.applied) pulled++
            }
        return pulled
    }

    private suspend fun fetchBlob(adapter: CoreSyncAdapter, session: BackupSession, hash: String) {
        val blobHash = com.morogoyo.ideavault.core.BlobHash(hash)
        if (replica.blobs.contains(blobHash)) {
            replica.syncStore.markBlob(hash, pending = false, byteSize = 0)
            return
        }
        val path = BackupLayout.blobPath(hash)
        val raw = adapter.getObject(path)
        if (raw == null) {
            replica.syncStore.markBlob(hash, pending = true, byteSize = 0)
            return
        }
        val plain = decodeObject(session, path, raw)
        if (BackupCrypto.sha256Hex(plain) != hash) {
            replica.syncStore.markBlob(hash, pending = true, byteSize = 0)
            throw IllegalStateException("blob hash mismatch for $hash")
        }
        replica.blobs.put(plain)
        replica.syncStore.markBlob(hash, pending = false, byteSize = plain.size)
    }

    private suspend fun maybeSnapshot(adapter: CoreSyncAdapter, session: BackupSession) {
        val state = replica.syncStore.state(adapter.targetId)
        val pendingChanges = replica.syncStore.pendingChangesAfter(state.lastPushedSequence)
        val pending = pendingChanges.size
        val last = state.lastBackupEpochMs
        val localSequence = replica.syncStore.lastLocalSequence(replica.deviceId)
        val dueByCount = localSequence % SnapshotRetention.CADENCE_CHANGES == 0L && localSequence > 0
        val dueByDay = last == null || clock.nowEpochMs() - last >= 24L * 60L * 60L * 1000L
        val remoteSnapshots = adapter.listObjects("${com.morogoyo.ideavault.core.backup.BackupFormat.ROOT}/snapshots/")
            .map { it.path }
            .filter { ChangePaths.isSnapshot(it) }
        val noSnapshot = remoteSnapshots.isEmpty()
        val behindPrunedRange = localSequence > state.lastPushedSequence &&
            pendingChanges.none { it.seq == state.lastPushedSequence + 1 }
        if (!noSnapshot && !behindPrunedRange && !dueByCount && !dueByDay && pending == 0) return
        if (noSnapshot || behindPrunedRange) {
            uploadReferencedBlobs(adapter, session)
        }
        val bytes = snapshotExporter.exportBytes()
        val path = BackupLayout.snapshotPath(replica.deviceId, clock.nowEpochMs())
        putEncrypted(adapter, session, path, bytes, encrypt = session.encryptionEnabled)
    }

    private suspend fun uploadReferencedBlobs(adapter: CoreSyncAdapter, session: BackupSession) {
        replica.ideas.listIncludingDeleted().flatMap { idea ->
            listOfNotNull(idea.audioBlob, idea.inkBlob, idea.inkPreviewBlob)
        }.distinct().forEach { hash ->
            val bytes = replica.blobs.get(hash) ?: return@forEach
            putEncrypted(adapter, session, BackupLayout.blobPath(hash.sha256), bytes, encrypt = session.encryptionEnabled)
        }
    }

    private suspend fun compactSnapshots(adapter: CoreSyncAdapter) {
        val snapshots = adapter.listObjects("${com.morogoyo.ideavault.core.backup.BackupFormat.ROOT}/snapshots/")
            .map { it.path }
            .filter { ChangePaths.isSnapshot(it) }
        SnapshotRetention.victims(snapshots).forEach { path ->
            adapter.deleteObject(path)
        }
        val remaining = adapter.listObjects("${com.morogoyo.ideavault.core.backup.BackupFormat.ROOT}/snapshots/")
            .map { it.path }
            .filter { ChangePaths.isSnapshot(it) }
        check(remaining.isNotEmpty() || snapshots.isEmpty()) { "compaction must preserve the latest good snapshot" }
        if (snapshots.isNotEmpty()) {
            check(remaining.contains(ChangePaths.latestSnapshot(snapshots))) { "latest good snapshot must be preserved" }
        }
    }

    suspend fun putEncrypted(
        adapter: CoreSyncAdapter,
        session: BackupSession,
        path: String,
        plaintext: ByteArray,
        encrypt: Boolean,
    ) {
        SyncObjectGuard.requireAllowed(path)
        if (adapter.headObject(path) != null && (ChangePaths.isChange(path) || ChangePaths.isBlob(path) || ChangePaths.isSnapshot(path))) {
            uploadOrder += path
            return
        }
        val bytes = if (encrypt) {
            val key = session.dataKey ?: throw IllegalStateException("encrypted backup requires a data key")
            BackupCrypto.encryptObject(key, path, plaintext)
        } else {
            plaintext
        }
        uploadOrder += path
        adapter.putObject(path, bytes, BackupCrypto.sha256Hex(bytes))
    }

    fun decodeObject(session: BackupSession, path: String, raw: ByteArray): ByteArray {
        SyncObjectGuard.requireAllowed(path)
        return if (session.encryptionEnabled && !ChangePaths.isManifest(path)) {
            val key = session.dataKey ?: throw IllegalStateException("encrypted backup requires a data key")
            BackupCrypto.decryptObject(key, path, raw)
        } else {
            raw
        }
    }
}

data class BackupSession(
    val manifest: BackupManifest,
    val dataKey: ByteArray?,
    val encryptionEnabled: Boolean = manifest.encryptionEnabled,
)

interface SnapshotExporter {
    fun exportBytes(): ByteArray
    fun importBytes(bytes: ByteArray)
}

class JdbcSnapshotExporter(
    private val engine: SqlEngine,
) : SnapshotExporter {
    override fun exportBytes(): ByteArray = JsonVaultSnapshot.export(engine)

    override fun importBytes(bytes: ByteArray) {
        if (JsonVaultSnapshot.isJsonSnapshot(bytes)) {
            JsonVaultSnapshot.import(bytes, engine)
        } else {
            error("restore snapshot format is not supported")
        }
    }
}

fun contentHashOf(bytes: ByteArray): String = ContentHash.sha256Hex(bytes).sha256
