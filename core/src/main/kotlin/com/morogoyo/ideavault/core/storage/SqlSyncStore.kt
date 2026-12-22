package com.morogoyo.ideavault.core.storage

import com.morogoyo.ideavault.core.DeviceId
import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.IdeaId
import com.morogoyo.ideavault.core.backup.JsonLite
import com.morogoyo.ideavault.core.sync.ChangeCodec
import com.morogoyo.ideavault.core.sync.ChangeKind
import com.morogoyo.ideavault.core.sync.ChangeRecord

data class StoredSyncTarget(
    val id: String,
    val kind: String,
    val displayName: String,
    val enabled: Boolean,
    val endpoint: String,
    val region: String,
    val bucket: String,
    val prefix: String,
    val pathStyle: Boolean,
    val certFingerprint: String?,
    val createdAtEpochMs: Long,
)

data class StoredSyncState(
    val targetId: String,
    val lastPulledSequence: Long = 0,
    val lastPushedSequence: Long = 0,
    val lastBackupEpochMs: Long? = null,
    val lastError: String? = null,
    val cursorJson: String = "{}",
)

data class StoredConflictCopy(
    val id: String,
    val ideaId: IdeaId,
    val winningRevision: Long,
    val losingRevision: Long,
    val losingDeviceId: DeviceId,
    val losingIdea: Idea,
    val createdAtEpochMs: Long,
    val resolved: Boolean,
)

data class PendingChange(
    val seq: Long,
    val record: ChangeRecord,
    val contentHash: String,
    val createdAtEpochMs: Long,
)

class SqlSyncStore(
    private val engine: SqlEngine,
) {
    fun upsertTarget(target: StoredSyncTarget) {
        engine.execute(
            """
            INSERT INTO sync_targets (
              id, kind, display_name, enabled, endpoint, region, bucket, prefix, path_style, cert_fingerprint, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
              kind = excluded.kind,
              display_name = excluded.display_name,
              enabled = excluded.enabled,
              endpoint = excluded.endpoint,
              region = excluded.region,
              bucket = excluded.bucket,
              prefix = excluded.prefix,
              path_style = excluded.path_style,
              cert_fingerprint = excluded.cert_fingerprint
            """.trimIndent(),
            listOf(
                target.id,
                target.kind,
                target.displayName,
                if (target.enabled) 1 else 0,
                target.endpoint,
                target.region,
                target.bucket,
                target.prefix,
                if (target.pathStyle) 1 else 0,
                target.certFingerprint,
                target.createdAtEpochMs,
            ),
        )
        engine.execute(
            "INSERT OR IGNORE INTO sync_state (target_id) VALUES (?)",
            listOf(target.id),
        )
    }

    fun deleteTarget(id: String) {
        engine.execute("DELETE FROM sync_state WHERE target_id = ?", listOf(id))
        engine.execute("DELETE FROM sync_targets WHERE id = ?", listOf(id))
    }

    fun listTargets(): List<StoredSyncTarget> =
        engine.query("SELECT * FROM sync_targets ORDER BY created_at ASC").map { it.toTarget() }

    fun enabledTargets(): List<StoredSyncTarget> = listTargets().filter { it.enabled }

    fun getTarget(id: String): StoredSyncTarget? =
        engine.query("SELECT * FROM sync_targets WHERE id = ?", listOf(id)).firstOrNull()?.toTarget()

    fun state(targetId: String): StoredSyncState =
        engine.query("SELECT * FROM sync_state WHERE target_id = ?", listOf(targetId)).firstOrNull()?.toState()
            ?: StoredSyncState(targetId)

    fun putState(state: StoredSyncState) {
        engine.execute(
            """
            INSERT INTO sync_state (
              target_id, last_pulled_sequence, last_pushed_sequence, last_backup_epoch_ms, last_error, cursor_json
            ) VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(target_id) DO UPDATE SET
              last_pulled_sequence = excluded.last_pulled_sequence,
              last_pushed_sequence = excluded.last_pushed_sequence,
              last_backup_epoch_ms = excluded.last_backup_epoch_ms,
              last_error = excluded.last_error,
              cursor_json = excluded.cursor_json
            """.trimIndent(),
            listOf(
                state.targetId,
                state.lastPulledSequence,
                state.lastPushedSequence,
                state.lastBackupEpochMs,
                state.lastError,
                state.cursorJson,
            ),
        )
    }

    fun nextLocalSequence(deviceId: DeviceId): Long {
        val current = engine.query(
            "SELECT last_sequence FROM device_seq WHERE device_id = ?",
            listOf(deviceId.value),
        ).firstOrNull()?.long("last_sequence") ?: 0L
        val next = current + 1
        engine.execute(
            """
            INSERT INTO device_seq (device_id, last_sequence) VALUES (?, ?)
            ON CONFLICT(device_id) DO UPDATE SET last_sequence = excluded.last_sequence
            """.trimIndent(),
            listOf(deviceId.value, next),
        )
        return next
    }

    fun lastLocalSequence(deviceId: DeviceId): Long =
        engine.query(
            "SELECT last_sequence FROM device_seq WHERE device_id = ?",
            listOf(deviceId.value),
        ).firstOrNull()?.long("last_sequence") ?: 0L

    fun coveredSequences(): Map<String, Long> {
        val covered = linkedMapOf<String, Long>()
        engine.query("SELECT device_id, last_sequence FROM device_seq").forEach { row ->
            covered[row.string("device_id")] = row.long("last_sequence")
        }
        engine.query("SELECT device_id, MAX(seq) AS last_sequence FROM applied_changes GROUP BY device_id").forEach { row ->
            val device = row.string("device_id")
            covered[device] = maxOf(covered[device] ?: 0L, row.long("last_sequence"))
        }
        return covered
    }

    fun appendPending(record: ChangeRecord, contentHash: String, createdAtEpochMs: Long) {
        engine.execute(
            "INSERT INTO pending_changes (seq, payload, content_hash, created_at) VALUES (?, ?, ?, ?)",
            listOf(record.sequence, ChangeCodec.encode(record).toString(Charsets.UTF_8), contentHash, createdAtEpochMs),
        )
    }

    fun pendingChanges(): List<PendingChange> = pendingChangesAfter(0)

    fun prunePendingThrough(sequence: Long) {
        engine.execute("DELETE FROM pending_changes WHERE seq <= ?", listOf(sequence))
    }

    fun pendingChangesAfter(sequence: Long): List<PendingChange> =
        engine.query("SELECT * FROM pending_changes WHERE seq > ? ORDER BY seq ASC", listOf(sequence)).map { row ->
            PendingChange(
                seq = row.long("seq"),
                record = ChangeCodec.decode(row.string("payload").toByteArray(Charsets.UTF_8)),
                contentHash = row.string("content_hash"),
                createdAtEpochMs = row.long("created_at"),
            )
        }

    fun markApplied(deviceId: DeviceId, seq: Long, contentHash: String) {
        engine.execute(
            "INSERT OR REPLACE INTO applied_changes (device_id, seq, content_hash) VALUES (?, ?, ?)",
            listOf(deviceId.value, seq, contentHash),
        )
    }

    fun isApplied(deviceId: DeviceId, seq: Long): Boolean =
        engine.query(
            "SELECT 1 FROM applied_changes WHERE device_id = ? AND seq = ?",
            listOf(deviceId.value, seq),
        ).isNotEmpty()

    fun appliedSequences(deviceId: DeviceId): Set<Long> =
        engine.query(
            "SELECT seq FROM applied_changes WHERE device_id = ?",
            listOf(deviceId.value),
        ).map { it.long("seq") }.toSet()

    fun insertConflict(copy: StoredConflictCopy) {
        engine.execute(
            """
            INSERT OR REPLACE INTO conflict_copies (
              id, idea_id, winning_revision, losing_revision, losing_device_id, losing_payload, created_at, resolved
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            listOf(
                copy.id,
                copy.ideaId.value,
                copy.winningRevision,
                copy.losingRevision,
                copy.losingDeviceId.value,
                JsonLite.stringify(ideaPayload(copy.losingIdea)),
                copy.createdAtEpochMs,
                if (copy.resolved) 1 else 0,
            ),
        )
    }

    fun openConflicts(): List<StoredConflictCopy> =
        engine.query("SELECT * FROM conflict_copies WHERE resolved = 0 ORDER BY created_at ASC").map { it.toConflict() }

    fun conflict(id: String): StoredConflictCopy? =
        engine.query("SELECT * FROM conflict_copies WHERE id = ?", listOf(id)).firstOrNull()?.toConflict()

    fun resolveConflict(id: String) {
        engine.execute("UPDATE conflict_copies SET resolved = 1 WHERE id = ?", listOf(id))
    }

    fun markBlob(sha256: String, pending: Boolean, byteSize: Int) {
        engine.execute(
            """
            INSERT INTO blob_refs (sha256, pending, byte_size) VALUES (?, ?, ?)
            ON CONFLICT(sha256) DO UPDATE SET pending = excluded.pending, byte_size = excluded.byte_size
            """.trimIndent(),
            listOf(sha256, if (pending) 1 else 0, byteSize),
        )
    }

    fun pendingBlobs(): List<String> =
        engine.query("SELECT sha256 FROM blob_refs WHERE pending = 1").map { it.string("sha256") }

    private fun Map<String, Any?>.toTarget(): StoredSyncTarget = StoredSyncTarget(
        id = string("id"),
        kind = string("kind"),
        displayName = string("display_name"),
        enabled = long("enabled") != 0L,
        endpoint = string("endpoint"),
        region = string("region"),
        bucket = string("bucket"),
        prefix = string("prefix"),
        pathStyle = long("path_style") != 0L,
        certFingerprint = optionalString("cert_fingerprint"),
        createdAtEpochMs = long("created_at"),
    )

    private fun Map<String, Any?>.toState(): StoredSyncState = StoredSyncState(
        targetId = string("target_id"),
        lastPulledSequence = long("last_pulled_sequence"),
        lastPushedSequence = long("last_pushed_sequence"),
        lastBackupEpochMs = optionalLong("last_backup_epoch_ms"),
        lastError = optionalString("last_error"),
        cursorJson = string("cursor_json").ifBlank { "{}" },
    )

    private fun Map<String, Any?>.toConflict(): StoredConflictCopy {
        val payload = JsonLite.parseObject(string("losing_payload"))
        return StoredConflictCopy(
            id = string("id"),
            ideaId = IdeaId(string("idea_id")),
            winningRevision = long("winning_revision"),
            losingRevision = long("losing_revision"),
            losingDeviceId = DeviceId(string("losing_device_id")),
            losingIdea = payloadToIdea(payload),
            createdAtEpochMs = long("created_at"),
            resolved = long("resolved") != 0L,
        )
    }
}

internal fun ideaPayload(idea: Idea): Map<String, Any?> = linkedMapOf(
    "id" to idea.id.value,
    "createdAtEpochMs" to idea.createdAtEpochMs,
    "updatedAtEpochMs" to idea.updatedAtEpochMs,
    "mode" to idea.mode.name,
    "title" to idea.title,
    "typedText" to idea.typedText,
    "transcript" to idea.transcript,
    "ocrText" to idea.ocrText,
    "transcriptStatus" to idea.transcriptStatus.name,
    "audioBlob" to idea.audioBlob?.sha256,
    "inkBlob" to idea.inkBlob?.sha256,
    "inkPreviewBlob" to idea.inkPreviewBlob?.sha256,
    "projectId" to idea.projectId?.value,
    "priority" to idea.priority,
    "status" to idea.status.name,
    "deleted" to idea.deleted,
    "revision" to idea.revision,
    "parentRevision" to idea.parentRevision,
    "deviceId" to idea.deviceId.value,
)

internal fun payloadToIdea(map: Map<String, Any?>): Idea {
    val encoded = ChangeCodec.encode(
        ChangeRecord(
            sequence = 1,
            deviceId = DeviceId(map["deviceId"].toString()),
            parentRevision = null,
            kind = ChangeKind.IDEA_UPSERT,
            idea = Idea(
                id = IdeaId(map["id"].toString()),
                createdAtEpochMs = (map["createdAtEpochMs"] as Number).toLong(),
                updatedAtEpochMs = (map["updatedAtEpochMs"] as Number).toLong(),
                mode = com.morogoyo.ideavault.core.CaptureMode.valueOf(map["mode"].toString()),
                typedText = map["typedText"]?.toString().orEmpty(),
                deviceId = DeviceId(map["deviceId"].toString()),
            ),
        ),
    )
    // Re-decode through ChangeCodec for consistent field handling.
    val roundTrip = JsonLite.parseObject(
        JsonLite.stringify(
            linkedMapOf(
                "sequence" to 1,
                "deviceId" to map["deviceId"],
                "parentRevision" to map["parentRevision"],
                "kind" to "IDEA_UPSERT",
                "idea" to map,
                "blobHashes" to emptyList<String>(),
            ),
        ),
    )
    return ChangeCodec.decode(JsonLite.stringify(roundTrip).toByteArray()).idea!!
}

private fun Map<String, Any?>.string(key: String): String = this[key]?.toString().orEmpty()

private fun Map<String, Any?>.optionalString(key: String): String? =
    this[key]?.toString()?.takeIf { it.isNotEmpty() }

private fun Map<String, Any?>.long(key: String): Long = when (val value = this[key]) {
    is Number -> value.toLong()
    is String -> value.toLong()
    else -> 0L
}

private fun Map<String, Any?>.optionalLong(key: String): Long? = when (val value = this[key]) {
    null -> null
    is Number -> value.toLong()
    is String -> value.toLongOrNull()
    else -> null
}
