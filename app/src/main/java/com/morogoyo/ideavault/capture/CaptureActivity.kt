package com.morogoyo.ideavault.capture

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier as ComposeModifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.morogoyo.ideavault.core.capture.VoiceCaptureGate

class CaptureActivity : ComponentActivity() {
    private val modeState = mutableStateOf(CaptureModeExtra.TEXT)
    private val waitingForUnlockState = mutableStateOf(false)
    private val recordingState = mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startVoiceCaptureIfUnlocked()
        }
    }

    private val unlockLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        if (isKeyguardLocked()) {
            finish()
        } else {
            waitingForUnlockState.value = false
            ensureMicPermissionThenRecord()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = CaptureModeExtra.normalize(intent.getStringExtra(CaptureModeExtra.KEY))
        modeState.value = mode
        if (mode == CaptureModeExtra.VOICE) {
            beginVoiceCapture()
        }
        setContent {
            MaterialTheme {
                CaptureOverlay(
                    mode = modeState.value,
                    waitingForUnlock = waitingForUnlockState.value,
                    recording = recordingState.value,
                    onUnlock = { requestUnlock() },
                    onStopVoice = { stopVoiceCapture() },
                    onClose = { finishCapture() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val mode = CaptureModeExtra.normalize(intent.getStringExtra(CaptureModeExtra.KEY))
        modeState.value = mode
        if (mode == CaptureModeExtra.VOICE) {
            beginVoiceCapture()
        } else {
            stopVoiceCapture()
        }
    }

    private fun beginVoiceCapture() {
        if (VoiceCaptureGate.waitingForUnlock(requestedVoice = true, keyguardLocked = isKeyguardLocked())) {
            waitingForUnlockState.value = true
            requestUnlock()
        } else {
            waitingForUnlockState.value = false
            ensureMicPermissionThenRecord()
        }
    }

    override fun onDestroy() {
        stopVoiceCapture()
        super.onDestroy()
    }

    private fun isKeyguardLocked(): Boolean {
        val keyguard = getSystemService(KeyguardManager::class.java)
        return VoiceCaptureGate.isLocked(
            deviceLocked = keyguard.isDeviceLocked,
            keyguardLocked = keyguard.isKeyguardLocked,
        )
    }

    private fun requestUnlock() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            keyguard.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        waitingForUnlockState.value = false
                        ensureMicPermissionThenRecord()
                    }

                    override fun onDismissCancelled() {
                        finish()
                    }

                    override fun onDismissError() {
                        launchCredentialPrompt()
                    }
                },
            )
        } else {
            launchCredentialPrompt()
        }
    }

    private fun launchCredentialPrompt() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        val intent = keyguard.createConfirmDeviceCredentialIntent(
            "Unlock to record",
            "Voice capture needs the tablet unlocked.",
        )
        if (intent != null) {
            unlockLauncher.launch(intent)
        } else {
            finish()
        }
    }

    private fun ensureMicPermissionThenRecord() {
        if (!VoiceCaptureGate.canStartRecording(isKeyguardLocked())) {
            waitingForUnlockState.value = true
            return
        }
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            startVoiceCaptureIfUnlocked()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startVoiceCaptureIfUnlocked() {
        if (!VoiceCaptureGate.canStartRecording(isKeyguardLocked())) {
            waitingForUnlockState.value = true
            return
        }
        val intent = Intent(this, VoiceCaptureService::class.java).setAction(VoiceCaptureService.ACTION_START)
        ContextCompat.startForegroundService(this, intent)
        recordingState.value = true
        waitingForUnlockState.value = false
    }

    private fun stopVoiceCapture() {
        if (recordingState.value) {
            startService(Intent(this, VoiceCaptureService::class.java).setAction(VoiceCaptureService.ACTION_STOP))
            recordingState.value = false
        }
    }

    private fun finishCapture() {
        stopVoiceCapture()
        finish()
    }
}

@Composable
private fun CaptureOverlay(
    mode: String,
    waitingForUnlock: Boolean,
    recording: Boolean,
    onUnlock: () -> Unit,
    onStopVoice: () -> Unit,
    onClose: () -> Unit,
) {
    Box(
        modifier = ComposeModifier
            .fillMaxSize()
            .background(Color(0x52000000)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = ComposeModifier
                .padding(24.dp)
                .widthIn(max = 720.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            tonalElevation = 3.dp,
        ) {
            Column(modifier = ComposeModifier.padding(20.dp)) {
                when {
                    waitingForUnlock -> UnlockPane(onUnlock = onUnlock, onCancel = onClose)
                    mode == CaptureModeExtra.STYLUS -> StylusPane(onClose = onClose)
                    mode == CaptureModeExtra.VOICE -> VoicePane(
                        recording = recording,
                        onStop = {
                            onStopVoice()
                            onClose()
                        },
                        onClose = onClose,
                    )
                    else -> TextPane(onClose = onClose)
                }
            }
        }
    }
}

@Composable
private fun TextPane(onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    Text(text = "New idea", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = ComposeModifier.height(12.dp))
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        modifier = ComposeModifier
            .fillMaxWidth()
            .height(160.dp),
        placeholder = { Text("What's the idea?") },
    )
    Spacer(modifier = ComposeModifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.End, modifier = ComposeModifier.fillMaxWidth()) {
        TextButton(onClick = onClose, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
            Text("Close")
        }
        Button(onClick = onClose, modifier = ComposeModifier.sizeIn(minHeight = 56.dp)) {
            Text("Save idea")
        }
    }
}

@Composable
private fun StylusPane(onClose: () -> Unit) {
    Text(text = "Handwritten idea", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = ComposeModifier.height(12.dp))
    InkCanvas(
        modifier = ComposeModifier
            .fillMaxWidth()
            .height(360.dp),
    )
    Spacer(modifier = ComposeModifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.End, modifier = ComposeModifier.fillMaxWidth()) {
        TextButton(onClick = onClose, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
            Text("Discard")
        }
        Button(onClick = onClose, modifier = ComposeModifier.sizeIn(minHeight = 56.dp)) {
            Text("Save")
        }
    }
}

@Composable
private fun VoicePane(recording: Boolean, onStop: () -> Unit, onClose: () -> Unit) {
    Text(text = "Voice idea", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = ComposeModifier.height(12.dp))
    Text(text = if (recording) "Recording" else "Preparing microphone")
    Spacer(modifier = ComposeModifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onStop, modifier = ComposeModifier.sizeIn(minHeight = 56.dp)) {
            Text("Stop and save")
        }
        TextButton(onClick = onClose, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
            Text("Cancel")
        }
    }
}

@Composable
private fun UnlockPane(onUnlock: () -> Unit, onCancel: () -> Unit) {
    Text(text = "Unlock to record a voice idea", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = ComposeModifier.height(8.dp))
    Text(text = "Voice recording needs the tablet unlocked. Your idea will not be recorded until then.")
    Spacer(modifier = ComposeModifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onUnlock, modifier = ComposeModifier.sizeIn(minHeight = 56.dp)) {
            Text("Unlock")
        }
        TextButton(onClick = onCancel, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
            Text("Cancel")
        }
    }
}
