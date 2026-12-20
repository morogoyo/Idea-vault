package com.morogoyo.ideavault.capture

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.morogoyo.ideavault.R
import com.morogoyo.ideavault.core.capture.VoiceCaptureGate
import java.io.File

class VoiceCaptureService : Service() {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopRecording()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            else -> startRecordingIfUnlocked()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopRecording()
        super.onDestroy()
    }

    private fun startRecordingIfUnlocked() {
        // Always enter the foreground first so a locked start cannot trip
        // ForegroundServiceDidNotStartInTimeException on API 26+.
        promoteToForeground()
        val keyguard = getSystemService(KeyguardManager::class.java)
        val locked = VoiceCaptureGate.isLocked(
            deviceLocked = keyguard.isDeviceLocked,
            keyguardLocked = keyguard.isKeyguardLocked,
        )
        if (!VoiceCaptureGate.canStartRecording(keyguardLocked = locked)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        startRecorder()
    }

    private fun promoteToForeground() {
        createChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startRecorder() {
        stopRecording()
        val directory = File(filesDir, "voice").apply { mkdirs() }
        val file = File(directory, "voice-capture-${System.currentTimeMillis()}.m4a")
        outputFile = file
        val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(this)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        try {
            mediaRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = mediaRecorder
        } catch (_: Exception) {
            runCatching { mediaRecorder.release() }
            recorder = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun stopRecording() {
        runCatching {
            recorder?.apply {
                stop()
                reset()
                release()
            }
        }
        recorder = null
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.voice_notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            )
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.voice_notification_title))
            .setSmallIcon(R.drawable.ic_launcher)
            .setOngoing(true)
            .build()

    companion object {
        const val ACTION_START = "com.morogoyo.ideavault.capture.START"
        const val ACTION_STOP = "com.morogoyo.ideavault.capture.STOP"
        private const val CHANNEL_ID = "voice_capture"
        private const val NOTIFICATION_ID = 41
    }
}
