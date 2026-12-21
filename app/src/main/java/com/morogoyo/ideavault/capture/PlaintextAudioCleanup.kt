package com.morogoyo.ideavault.capture

import android.content.Context
import java.io.File

/**
 * Removes leftover plaintext capture/playback audio after a crash or kill.
 */
object PlaintextAudioCleanup {
    fun sweep(context: Context): Int = sweep(
        cacheDir = context.cacheDir,
        noBackupFilesDir = context.noBackupFilesDir,
    )

    fun sweep(cacheDir: File, noBackupFilesDir: File): Int {
        val files = leftoverFiles(cacheDir, noBackupFilesDir)
        files.forEach { it.delete() }
        return files.size
    }

    fun sweepPlayback(cacheDir: File): Int {
        val files = leftoverFiles(cacheDir, File(cacheDir, "unused-nobackup"))
            .filter { it.name.lowercase().startsWith("play-") }
        files.forEach { it.delete() }
        return files.size
    }

    fun leftoverFiles(cacheDir: File, noBackupFilesDir: File): List<File> {
        val dirs = listOf(
            File(cacheDir, "voice-drafts"),
            File(cacheDir, "playback"),
            cacheDir,
            File(noBackupFilesDir, "voice-capture"),
        )
        return dirs.flatMap { dir ->
            dir.listFiles()?.filter { file ->
                file.isFile && isPlaintextAudioName(file.name)
            }.orEmpty()
        }.distinctBy { it.absolutePath }
    }

    fun isPlaintextAudioName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".m4a") && (
            lower.startsWith("draft-") ||
                lower.startsWith("play-") ||
                lower.startsWith("voice-capture-")
            )
    }
}
