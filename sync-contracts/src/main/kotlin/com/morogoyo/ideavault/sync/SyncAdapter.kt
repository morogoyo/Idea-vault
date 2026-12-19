package com.morogoyo.ideavault.sync

import com.morogoyo.ideavault.core.sync.CoreSyncAdapter
import com.morogoyo.ideavault.core.sync.HealthStatus
import com.morogoyo.ideavault.core.sync.PutObjectResult
import com.morogoyo.ideavault.core.sync.RemoteObjectRef

/**
 * Adapter contract shared by S3-compatible, WebDAV, Drive, OneDrive and Dropbox.
 * Method set matches [CoreSyncAdapter] so `:core` and this module stay aligned.
 */
interface SyncAdapter : CoreSyncAdapter

data class SyncTarget(
    val id: String,
    val kind: Kind,
    val displayName: String,
    val enabled: Boolean,
) {
    enum class Kind {
        S3_COMPATIBLE,
        WEBDAV,
        GOOGLE_DRIVE,
        ONEDRIVE,
        DROPBOX,
    }
}

data class SyncState(
    val targetId: String,
    val lastPulledSequence: Long = 0,
    val lastPushedSequence: Long = 0,
    val lastBackupEpochMs: Long? = null,
)

typealias SyncHealth = HealthStatus
typealias SyncPutResult = PutObjectResult
typealias SyncRemoteRef = RemoteObjectRef
