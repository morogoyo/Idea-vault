package com.morogoyo.ideavault.core.sync

import com.morogoyo.ideavault.core.Idea
import com.morogoyo.ideavault.core.conflict.ConflictRules
import com.morogoyo.ideavault.core.storage.IdeaRepository
import com.morogoyo.ideavault.core.storage.ProjectRepository
import com.morogoyo.ideavault.core.storage.PromptRepository
import com.morogoyo.ideavault.core.storage.SqlSyncStore
import com.morogoyo.ideavault.core.storage.StoredConflictCopy

data class MergeOutcome(
    val applied: Boolean,
    val conflictCreated: Boolean,
)

/**
 * Clock-independent merge: concurrent edits keep both versions. The winner is
 * chosen by higher revision, then device ID. Deletes never drop a newer edit.
 */
class MergeEngine(
    private val ideas: IdeaRepository,
    private val projects: ProjectRepository,
    private val prompts: PromptRepository,
    private val syncStore: SqlSyncStore,
    private val clockMs: () -> Long,
) {
    fun apply(record: ChangeRecord, contentHash: String): MergeOutcome {
        if (syncStore.isApplied(record.deviceId, record.sequence)) {
            return MergeOutcome(applied = false, conflictCreated = false)
        }
        val outcome = when (record.kind) {
            ChangeKind.IDEA_UPSERT, ChangeKind.IDEA_TOMBSTONE -> applyIdea(record)
            ChangeKind.PROJECT_UPSERT -> {
                record.project?.let { projects.upsert(it) }
                MergeOutcome(applied = true, conflictCreated = false)
            }
            ChangeKind.PROMPT_UPSERT -> {
                record.prompt?.let { prompts.upsert(it) }
                MergeOutcome(applied = true, conflictCreated = false)
            }
        }
        syncStore.markApplied(record.deviceId, record.sequence, contentHash)
        return outcome
    }

    private fun applyIdea(record: ChangeRecord): MergeOutcome {
        val remote = record.idea ?: return MergeOutcome(applied = false, conflictCreated = false)
        val local = ideas.get(remote.id) ?: ideas.listIncludingDeleted().firstOrNull { it.id == remote.id }
        if (local == null) {
            ideas.upsert(remote)
            return MergeOutcome(applied = true, conflictCreated = false)
        }
        if (sameContent(local, remote)) {
            return MergeOutcome(applied = false, conflictCreated = false)
        }
        val concurrent = isConcurrent(local, remote)
        val remoteTombstoneNewerEdit = remote.deleted && !local.deleted && local.revision > remote.revision
        val localTombstoneNewerEdit = local.deleted && !remote.deleted && remote.revision > local.revision
        if (concurrent || remoteTombstoneNewerEdit || localTombstoneNewerEdit) {
            val winner = ConflictRules.winner(local, remote)
            val loser = if (winner === local || sameIdentity(winner, local)) remote else local
            ideas.upsert(winner)
            syncStore.insertConflict(
                StoredConflictCopy(
                    id = "${remote.id.value}-${loser.revision}-${loser.deviceId.value}",
                    ideaId = remote.id,
                    winningRevision = winner.revision,
                    losingRevision = loser.revision,
                    losingDeviceId = loser.deviceId,
                    losingIdea = loser,
                    createdAtEpochMs = clockMs(),
                    resolved = false,
                ),
            )
            return MergeOutcome(applied = true, conflictCreated = true)
        }
        if (remote.revision > local.revision ||
            (remote.revision == local.revision && remote.deviceId.value < local.deviceId.value)
        ) {
            ideas.upsert(remote)
            return MergeOutcome(applied = true, conflictCreated = false)
        }
        return MergeOutcome(applied = false, conflictCreated = false)
    }

    private fun isConcurrent(local: Idea, remote: Idea): Boolean {
        if (local.revision == remote.revision && local.deviceId != remote.deviceId) return true
        val localParent = local.parentRevision
        val remoteParent = remote.parentRevision ?: recordParent(remote)
        return ConflictRules.isConcurrent(localParent, remoteParent, local.revision, remote.revision) ||
            (localParent != null && localParent == remote.parentRevision && local.deviceId != remote.deviceId)
    }

    private fun recordParent(remote: Idea): Long? = remote.parentRevision

    private fun sameContent(left: Idea, right: Idea): Boolean =
        left.revision == right.revision &&
            left.deviceId == right.deviceId &&
            left.typedText == right.typedText &&
            left.deleted == right.deleted &&
            left.transcript == right.transcript &&
            left.ocrText == right.ocrText

    private fun sameIdentity(left: Idea, right: Idea): Boolean =
        left.revision == right.revision && left.deviceId == right.deviceId
}

enum class ConflictResolution {
    KEEP_LOCAL,
    KEEP_REMOTE,
    KEEP_BOTH,
    MERGE,
}

class ConflictResolutionUseCase(
    private val ideas: IdeaRepository,
    private val syncStore: SqlSyncStore,
    private val clockMs: () -> Long,
    private val localDeviceId: com.morogoyo.ideavault.core.DeviceId,
) {
    fun resolve(conflictId: String, resolution: ConflictResolution, mergedText: String? = null): Idea? {
        val conflict = syncStore.conflict(conflictId) ?: return null
        val current = ideas.get(conflict.ideaId)
            ?: ideas.listIncludingDeleted().firstOrNull { it.id == conflict.ideaId }
            ?: return null
        val other = conflict.losingIdea
        val chosen = when (resolution) {
            ConflictResolution.KEEP_LOCAL -> current
            ConflictResolution.KEEP_REMOTE -> other
            ConflictResolution.KEEP_BOTH -> current
            ConflictResolution.MERGE -> current.copy(
                typedText = mergedText ?: listOf(current.typedText, other.typedText)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(separator = "\n\n"),
                transcript = listOf(current.transcript, other.transcript).filter { it.isNotBlank() }.distinct()
                    .joinToString(separator = "\n"),
                ocrText = listOf(current.ocrText, other.ocrText).filter { it.isNotBlank() }.distinct()
                    .joinToString(separator = "\n"),
            )
        }
        val next = chosen.copy(
            updatedAtEpochMs = maxOf(clockMs(), chosen.createdAtEpochMs),
            revision = maxOf(current.revision, other.revision) + 1,
            parentRevision = maxOf(current.revision, other.revision),
            deviceId = localDeviceId,
            deleted = chosen.deleted,
        )
        ideas.upsert(next)
        if (resolution == ConflictResolution.KEEP_BOTH) {
            val copyId = com.morogoyo.ideavault.core.IdeaId("${other.id.value}-kept-${other.revision}")
            ideas.upsert(
                other.copy(
                    id = copyId,
                    title = other.title.ifBlank { "Conflict copy" },
                    deleted = false,
                    status = com.morogoyo.ideavault.core.IdeaStatus.ACTIVE,
                ),
            )
        }
        syncStore.resolveConflict(conflictId)
        return next
    }
}
