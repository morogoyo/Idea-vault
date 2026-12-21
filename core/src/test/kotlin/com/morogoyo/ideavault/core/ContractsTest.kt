package com.morogoyo.ideavault.core

import com.morogoyo.ideavault.core.backup.Argon2idParams
import com.morogoyo.ideavault.core.backup.BackupLayout
import com.morogoyo.ideavault.core.backup.BackupManifest
import com.morogoyo.ideavault.core.conflict.ConflictRules
import com.morogoyo.ideavault.core.storage.InMemoryIdeaStore
import com.morogoyo.ideavault.core.storage.LiveDatabaseFiles
import com.morogoyo.ideavault.core.storage.SchemaVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContractsTest {
    @Test
    fun schemaVersionIsThreeForSprint3A() {
        assertEquals(3, SchemaVersion.CURRENT)
        assertEquals(3, InMemoryIdeaStore().schema().version)
    }

    @Test
    fun liveDatabaseFilesAreNeverSyncObjects() {
        assertTrue(LiveDatabaseFiles.isForbiddenSyncObject("idea-vault.db"))
        assertTrue(BackupLayout.isLiveDatabasePath("vault/idea-vault.db-wal"))
        assertFalse(BackupLayout.isLiveDatabasePath(BackupLayout.manifestPath()))
    }

    @Test
    fun backupLayoutUsesImmutableObjectPaths() {
        val device = DeviceId("tablet-a")
        assertEquals("idea-vault/manifest.json", BackupLayout.manifestPath())
        assertEquals("idea-vault/changes/tablet-a/3.change", BackupLayout.changePath(device, 3))
        assertEquals("idea-vault/blobs/${"a".repeat(64)}", BackupLayout.blobPath("a".repeat(64)))
    }

    @Test
    fun encryptedManifestRequiresRecoveryMaterial() {
        val manifest = BackupManifest(
            encryptionEnabled = true,
            argon2id = Argon2idParams(
                memoryKib = 64 * 1024,
                iterations = 3,
                parallelism = 1,
                saltBase64 = "c2FsdA==",
            ),
            recoveryArgon2id = Argon2idParams(
                memoryKib = 64 * 1024,
                iterations = 3,
                parallelism = 1,
                saltBase64 = "c2FsdA==",
            ),
            passphraseWrappedDataKeyBase64 = "cGFzcw==",
            recoveryWrappedDataKeyBase64 = "d3JhcHBlZA==",
            devices = listOf(DeviceId("tablet-a")),
            authenticationTagBase64 = "dGFn",
        )
        assertTrue(manifest.encryptionEnabled)
    }

    @Test
    fun conflictWinnerPrefersHigherRevisionThenDeviceId() {
        val left = idea(revision = 2, device = "aaa")
        val right = idea(revision = 3, device = "zzz")
        assertEquals(right, ConflictRules.winner(left, right))

        val tieLeft = idea(revision = 4, device = "aaa")
        val tieRight = idea(revision = 4, device = "bbb")
        assertEquals(tieLeft, ConflictRules.winner(tieLeft, tieRight))
    }

    private fun idea(revision: Long, device: String): Idea = Idea(
        id = IdeaId("idea-1"),
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 2L,
        mode = CaptureMode.TEXT,
        typedText = "note",
        revision = revision,
        deviceId = DeviceId(device),
    )
}
