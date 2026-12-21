package com.morogoyo.ideavault.capture

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Foreground-only recorder owned by CaptureActivity (A4).
 * MediaRecorder writes a short-lived plaintext file under noBackupFilesDir;
 * callers encrypt it immediately and delete the plaintext copy.
 */
class VoiceRecorder(
    private val context: Context,
) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    var isRecording: Boolean = false
        private set
    var isPaused: Boolean = false
        private set

    fun start(): File {
        stopInternal(delete = true)
        val directory = captureDir(context)
        val file = File(directory, "draft-${System.currentTimeMillis()}.m4a")
        val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mediaRecorder.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = mediaRecorder
        outputFile = file
        activeRecordingPath = file.absolutePath
        isRecording = true
        isPaused = false
        return file
    }

    fun pause() {
        if (isRecording && !isPaused) {
            recorder?.pause()
            isPaused = true
        }
    }

    fun resume() {
        if (isRecording && isPaused) {
            recorder?.resume()
            isPaused = false
        }
    }

    fun stop(): ByteArray = stopKeepingFile().first

    /**
     * Stops recording and returns plaintext bytes while leaving the temp file
     * on disk until the caller encrypts and persists the draft.
     */
    fun stopKeepingFile(): Pair<ByteArray, java.io.File?> {
        val file = outputFile
        stopInternal(delete = false)
        val bytes = file?.takeIf { it.exists() }?.readBytes() ?: ByteArray(0)
        return bytes to file
    }

    fun deleteTempFile() {
        outputFile?.delete()
        outputFile = null
    }

    fun cancel() {
        stopInternal(delete = true)
    }

    private fun stopInternal(delete: Boolean) {
        runCatching {
            recorder?.apply {
                runCatching { stop() }
                reset()
                release()
            }
        }
        recorder = null
        isRecording = false
        isPaused = false
        activeRecordingPath = null
        if (delete) {
            outputFile?.delete()
            outputFile = null
        }
    }

    fun releaseKeepingFile() {
        stopInternal(delete = false)
    }

    companion object {
        val processStartedAtMs: Long = System.currentTimeMillis()

        @Volatile
        var activeRecordingPath: String? = null

        fun captureDir(context: Context): File =
            File(context.noBackupFilesDir, "voice-capture").apply { mkdirs() }

        fun leftoverPlaintextFiles(context: Context): List<File> {
            val dirs = listOf(
                captureDir(context),
                File(context.cacheDir, "voice-drafts"),
                File(context.cacheDir, "playback"),
            )
            return dirs.flatMap { dir ->
                dir.listFiles()?.filter { it.isFile } ?: emptyList()
            }
        }
    }
}
