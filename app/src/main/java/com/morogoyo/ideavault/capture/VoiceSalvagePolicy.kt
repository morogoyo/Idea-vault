package com.morogoyo.ideavault.capture

import java.io.File

/**
 * Crash-leftover salvage may only touch files snapshotted at process start,
 * and never the file an active recorder is writing.
 */
object VoiceSalvagePolicy {
    fun shouldSalvage(
        file: File,
        startupSnapshot: Set<String>,
        activeRecordingPath: String?,
    ): Boolean {
        if (!file.isFile) return false
        if (file.absolutePath !in startupSnapshot) return false
        if (activeRecordingPath != null && file.absolutePath == activeRecordingPath) return false
        return file.name.lowercase().endsWith(".m4a")
    }
}
