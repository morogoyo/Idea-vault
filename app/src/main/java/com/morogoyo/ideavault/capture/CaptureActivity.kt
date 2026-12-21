package com.morogoyo.ideavault.capture

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier as ComposeModifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.morogoyo.ideavault.IdeaVaultApplication
import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.capture.CaptureClosePolicy
import com.morogoyo.ideavault.core.capture.CaptureDiscard
import com.morogoyo.ideavault.core.capture.CaptureModeAvailability
import com.morogoyo.ideavault.core.capture.EmptyCaptureGuard
import com.morogoyo.ideavault.core.capture.LowStoragePolicy
import com.morogoyo.ideavault.core.capture.MicAccess
import com.morogoyo.ideavault.core.capture.VoiceCaptureGate
import com.morogoyo.ideavault.core.usecase.SaveResult
import com.morogoyo.ideavault.ui.IdeaVaultTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class CaptureActivity : ComponentActivity() {
    private val modeState = mutableStateOf(CaptureModeExtra.TEXT)
    private val waitingForUnlockState = mutableStateOf(false)
    private val recordingState = mutableStateOf(false)
    private val pausedState = mutableStateOf(false)
    private val micDeniedState = mutableStateOf(false)
    private val recoveredDraftState = mutableStateOf<String?>(null)
    private val recoveredVoiceBytes = mutableStateOf<ByteArray?>(null)
    private lateinit var recorder: VoiceRecorder
    private val voiceCheckpoint = VoiceCheckpointCoordinator()
    private val inkController = InkCanvasController()
    private val textState = mutableStateOf("")
    private val draftStatusState = mutableStateOf("")
    private val lowStorageState = mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            micDeniedState.value = false
            startVoiceCaptureIfUnlocked()
        } else {
            micDeniedState.value = true
            recordingState.value = false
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
        recorder = VoiceRecorder(this)
        val mode = CaptureModeExtra.normalize(intent.getStringExtra(CaptureModeExtra.KEY))
        modeState.value = mode
        val session = (application as IdeaVaultApplication).session
        // First frame first: no store open and no AI model load before input (A5).
        setContent {
            IdeaVaultTheme {
                val scope = rememberCoroutineScope()
                var autosaveJob by remember { mutableStateOf<Job?>(null) }
                LaunchedEffect(Unit) {
                    session.openInBackground()
                    recoverDraft(session)
                    lowStorageState.value = LowStoragePolicy.shouldWarn(filesDir.usableSpace)
                    if (modeState.value == CaptureModeExtra.VOICE && recoveredVoiceBytes.value == null) {
                        beginVoiceCapture()
                    }
                }
                CaptureOverlay(
                    mode = modeState.value,
                    waitingForUnlock = waitingForUnlockState.value,
                    recording = recordingState.value,
                    paused = pausedState.value,
                    micDenied = micDeniedState.value,
                    recovered = recoveredDraftState.value,
                    text = textState.value,
                    draftStatus = draftStatusState.value,
                    lowStorage = lowStorageState.value,
                    inkController = inkController,
                    onTextChange = { value ->
                        textState.value = value
                        autosaveJob?.cancel()
                        autosaveJob = scope.launch {
                            delay(1_000)
                            persistTextDraft(session)
                        }
                    },
                    onUnlock = { requestUnlock() },
                    onSaveText = { scope.launch { saveText(session) } },
                    onSaveInk = { scope.launch { saveInk(session) } },
                    onUndoInk = { inkController.undo() },
                    onClearInk = { inkController.clear() },
                    onPauseVoice = { togglePause() },
                    onStopVoice = { scope.launch { saveVoice(session) } },
                    onSaveRecoveredVoice = { scope.launch { saveRecoveredVoice(session) } },
                    onUseText = { switchMode(CaptureModeExtra.TEXT) },
                    onUseStylus = { switchMode(CaptureModeExtra.STYLUS) },
                    onOpenSettings = { openAppSettings() },
                    onClose = { scope.launch { closeCapture(session) } },
                    onDiscard = { scope.launch { discardCapture(session) } },
                )
            }
        }
    }

    override fun onPause() {
        super.onPause()
        checkpointVoiceRecording()
        val session = (application as IdeaVaultApplication).session
        voiceCheckpoint.start(session.appScope()) { token ->
            persistTextDraft(session)
            persistInkDraft(session)
            persistVoiceDraft(session, token)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val mode = CaptureModeExtra.normalize(intent.getStringExtra(CaptureModeExtra.KEY))
        switchMode(mode)
    }

    override fun onDestroy() {
        if (!isChangingConfigurations && recordingState.value) {
            checkpointVoiceRecording()
        }
        super.onDestroy()
    }

    private fun checkpointVoiceRecording() {
        if (modeState.value != CaptureModeExtra.VOICE || !recordingState.value) return
        val (audio, _) = recorder.stopKeepingFile()
        recordingState.value = false
        if (audio.isNotEmpty()) {
            recoveredVoiceBytes.value = audio
            recoveredDraftState.value = "Recovered an unfinished recording"
        }
    }

    private fun switchMode(mode: String) {
        if (modeState.value == CaptureModeExtra.VOICE && mode != CaptureModeExtra.VOICE) {
            recorder.cancel()
            recordingState.value = false
        }
        modeState.value = mode
        micDeniedState.value = false
        if (mode == CaptureModeExtra.VOICE) {
            beginVoiceCapture()
        }
    }

    private suspend fun recoverDraft(session: com.morogoyo.ideavault.data.VaultSession) {
        val drafts = session.drafts()
        when (modeState.value) {
            CaptureModeExtra.TEXT -> drafts.recover(CaptureMode.TEXT)?.let {
                textState.value = it.typedText
                recoveredDraftState.value = "Recovered an unfinished draft"
            }
            CaptureModeExtra.STYLUS -> drafts.recover(CaptureMode.STYLUS)?.let {
                inkController.restore(drafts.recoverInk(it))
                recoveredDraftState.value = "Recovered an unfinished handwritten idea"
            }
            CaptureModeExtra.VOICE -> drafts.recover(CaptureMode.VOICE)?.let { draft ->
                val audio = drafts.recoverAudio(draft)
                if (audio != null && audio.isNotEmpty()) {
                    recoveredVoiceBytes.value = audio
                    recoveredDraftState.value = "Recovered an unfinished recording"
                }
            }
        }
    }

    private suspend fun persistTextDraft(session: com.morogoyo.ideavault.data.VaultSession) {
        if (modeState.value != CaptureModeExtra.TEXT) return
        if (textState.value.isBlank()) return
        session.drafts().autosaveText(TEXT_DRAFT_ID, textState.value)
        draftStatusState.value = "Draft saved"
    }

    private suspend fun persistInkDraft(session: com.morogoyo.ideavault.data.VaultSession) {
        if (modeState.value != CaptureModeExtra.STYLUS) return
        val document = inkController.document()
        if (document.isEmpty()) return
        session.drafts().autosaveInk(INK_DRAFT_ID, document)
        draftStatusState.value = "Draft saved"
    }

    private suspend fun persistVoiceDraft(
        session: com.morogoyo.ideavault.data.VaultSession,
        token: Long = voiceCheckpoint.generation,
    ) {
        if (!voiceCheckpoint.isCurrent(token)) return
        if (modeState.value != CaptureModeExtra.VOICE) return
        if (!recordingState.value && recoveredVoiceBytes.value == null) return
        val audio = recoveredVoiceBytes.value ?: return
        if (audio.isEmpty()) return
        val persisted = voiceCheckpoint.persistIfCurrent(
            token = token,
            write = {
                VoiceTempFilePolicy.persistEncryptedThenDeleteTempSuspending(
                    persistEncrypted = { session.drafts().autosaveVoice(VOICE_DRAFT_ID, audio) },
                    deleteTemp = { recorder.deleteTempFile() },
                )
            },
            undoIfStale = {
                session.ensureOpen().store.deleteDraft(VOICE_DRAFT_ID)
            },
        )
        if (!persisted) return
        recoveredDraftState.value = "Recovered an unfinished recording"
        draftStatusState.value = "Draft saved"
    }

    private suspend fun saveText(session: com.morogoyo.ideavault.data.VaultSession) {
        voiceCheckpoint.invalidate()
        val result = session.createIdea().captureText(textState.value, TEXT_DRAFT_ID, session.ensureOpen().store)
        if (result is SaveResult.Saved) {
            session.afterCapture(result.idea)
        }
        if (result is SaveResult.Saved || result is SaveResult.DiscardedEmpty) {
            finish()
        }
    }

    private suspend fun saveInk(session: com.morogoyo.ideavault.data.VaultSession) {
        val document = inkController.document()
        if (!EmptyCaptureGuard.shouldSaveInk(document)) {
            session.ensureOpen().store.deleteDraft(INK_DRAFT_ID)
            finish()
            return
        }
        voiceCheckpoint.invalidate()
        val result = session.createIdea().captureInk(
            document = document,
            previewPng = inkController.previewPng(),
            draftId = INK_DRAFT_ID,
            drafts = session.ensureOpen().store,
        )
        if (result is SaveResult.Saved) {
            session.afterCapture(result.idea)
        }
        finish()
    }

    private suspend fun saveVoice(session: com.morogoyo.ideavault.data.VaultSession) {
        voiceCheckpoint.invalidate()
        val audio = if (recordingState.value) {
            recorder.stopKeepingFile().first
        } else {
            recoveredVoiceBytes.value ?: ByteArray(0)
        }
        recordingState.value = false
        recoveredVoiceBytes.value = null
        try {
            val result = voiceCheckpoint.serialized {
                session.createIdea().captureVoice(audio, VOICE_DRAFT_ID, session.ensureOpen().store)
            }
            if (result is SaveResult.Saved) {
                session.afterCapture(result.idea)
                session.transcribeQueued().processPending()
            }
            finish()
        } finally {
            recorder.deleteTempFile()
        }
    }

    private suspend fun saveRecoveredVoice(session: com.morogoyo.ideavault.data.VaultSession) {
        saveVoice(session)
    }

    private suspend fun closeCapture(session: com.morogoyo.ideavault.data.VaultSession) {
        val mode = when (modeState.value) {
            CaptureModeExtra.STYLUS -> CaptureMode.STYLUS
            CaptureModeExtra.VOICE -> CaptureMode.VOICE
            else -> CaptureMode.TEXT
        }
        if (CaptureClosePolicy.savesOnClose(mode, explicitDiscard = false) &&
            EmptyCaptureGuard.shouldSaveText(textState.value)
        ) {
            saveText(session)
        } else if (mode == CaptureMode.TEXT) {
            finish()
        } else {
            discardCapture(session)
        }
    }

    private suspend fun discardCapture(session: com.morogoyo.ideavault.data.VaultSession) {
        voiceCheckpoint.invalidate()
        voiceCheckpoint.serialized {
            if (recordingState.value) {
                recorder.cancel()
                recordingState.value = false
            }
            recorder.deleteTempFile()
            recoveredVoiceBytes.value = null
            inkController.clear()
            val db = session.ensureOpen()
            when (modeState.value) {
                CaptureModeExtra.STYLUS -> CaptureDiscard.discardDraft(db.store, db.store, INK_DRAFT_ID, db.blobs)
                CaptureModeExtra.VOICE -> CaptureDiscard.discardDraft(db.store, db.store, VOICE_DRAFT_ID, db.blobs)
            }
        }
        finish()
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
        val access = if (granted) MicAccess.GRANTED else MicAccess.DENIED
        if (CaptureModeAvailability.isAvailable(com.morogoyo.ideavault.core.CaptureMode.VOICE, access) || !granted) {
            if (granted) {
                startVoiceCaptureIfUnlocked()
            } else {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    private fun startVoiceCaptureIfUnlocked() {
        if (!VoiceCaptureGate.canStartRecording(isKeyguardLocked())) {
            waitingForUnlockState.value = true
            return
        }
        try {
            recorder.start()
            recordingState.value = true
            pausedState.value = false
            waitingForUnlockState.value = false
            micDeniedState.value = false
        } catch (_: Exception) {
            recordingState.value = false
        }
    }

    private fun togglePause() {
        if (!recordingState.value) return
        if (pausedState.value) {
            recorder.resume()
            pausedState.value = false
        } else {
            recorder.pause()
            pausedState.value = true
        }
    }

    private fun openAppSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.fromParts("package", packageName, null)),
        )
    }

    companion object {
        private const val TEXT_DRAFT_ID = "draft-text"
        private const val INK_DRAFT_ID = "draft-ink"
        private const val VOICE_DRAFT_ID = "draft-voice"
    }
}

@Composable
private fun CaptureOverlay(
    mode: String,
    waitingForUnlock: Boolean,
    recording: Boolean,
    paused: Boolean,
    micDenied: Boolean,
    recovered: String?,
    text: String,
    draftStatus: String,
    lowStorage: Boolean,
    inkController: InkCanvasController,
    onTextChange: (String) -> Unit,
    onUnlock: () -> Unit,
    onSaveText: () -> Unit,
    onSaveInk: () -> Unit,
    onUndoInk: () -> Unit,
    onClearInk: () -> Unit,
    onPauseVoice: () -> Unit,
    onStopVoice: () -> Unit,
    onSaveRecoveredVoice: () -> Unit,
    onUseText: () -> Unit,
    onUseStylus: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit,
    onDiscard: () -> Unit,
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
                .widthIn(max = if (mode == CaptureModeExtra.STYLUS) 960.dp else 720.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            tonalElevation = 3.dp,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(modifier = ComposeModifier.padding(20.dp)) {
                if (lowStorage) {
                    Text(
                        "Storage is almost full. Free up space to keep recording.",
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(modifier = ComposeModifier.height(8.dp))
                }
                if (recovered != null) {
                    Text(recovered, style = MaterialTheme.typography.labelMedium)
                    Spacer(modifier = ComposeModifier.height(8.dp))
                }
                when {
                    waitingForUnlock -> UnlockPane(onUnlock = onUnlock, onCancel = onDiscard)
                    mode == CaptureModeExtra.STYLUS -> StylusPane(
                        controller = inkController,
                        draftStatus = draftStatus,
                        onUndo = onUndoInk,
                        onClear = onClearInk,
                        onSave = onSaveInk,
                        onClose = onDiscard,
                    )
                    mode == CaptureModeExtra.VOICE && micDenied -> MicDeniedPane(
                        onOpenSettings = onOpenSettings,
                        onUseStylus = onUseStylus,
                        onUseText = onUseText,
                    )
                    mode == CaptureModeExtra.VOICE && recovered != null && !recording -> RecoveredVoicePane(
                        onSave = onSaveRecoveredVoice,
                        onDiscard = onDiscard,
                    )
                    mode == CaptureModeExtra.VOICE -> VoicePane(
                        recording = recording,
                        paused = paused,
                        onPause = onPauseVoice,
                        onStop = onStopVoice,
                        onClose = onDiscard,
                    )
                    else -> TextPane(
                        text = text,
                        draftStatus = draftStatus,
                        onTextChange = onTextChange,
                        onSave = onSaveText,
                        onClose = onClose,
                    )
                }
            }
        }
    }
}

@Composable
private fun TextPane(
    text: String,
    draftStatus: String,
    onTextChange: (String) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
) {
    Text(
        text = "New idea",
        style = MaterialTheme.typography.titleLarge,
        modifier = ComposeModifier.semantics { contentDescription = "Type idea" },
    )
    Spacer(modifier = ComposeModifier.height(12.dp))
    OutlinedTextField(
        value = text,
        onValueChange = onTextChange,
        modifier = ComposeModifier
            .fillMaxWidth()
            .height(160.dp)
            .semantics { contentDescription = "What's the idea?" },
        placeholder = { Text("What's the idea?") },
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
    )
    Spacer(modifier = ComposeModifier.height(12.dp))
    Row(
        modifier = ComposeModifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = draftStatus,
            style = MaterialTheme.typography.labelMedium,
            modifier = ComposeModifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Row {
            TextButton(onClick = onClose, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
                Text("Close")
            }
            Button(onClick = onSave, modifier = ComposeModifier.sizeIn(minHeight = 56.dp)) {
                Text("Save idea")
            }
        }
    }
}

@Composable
private fun StylusPane(
    controller: InkCanvasController,
    draftStatus: String,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
) {
    Text(
        text = "Handwritten idea",
        style = MaterialTheme.typography.titleLarge,
        modifier = ComposeModifier.semantics { contentDescription = "Handwritten idea canvas" },
    )
    Spacer(modifier = ComposeModifier.height(12.dp))
    InkCanvas(
        controller = controller,
        modifier = ComposeModifier
            .fillMaxWidth()
            .height(360.dp),
    )
    Spacer(modifier = ComposeModifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onUndo, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) { Text("Undo") }
        TextButton(onClick = onClear, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) { Text("Clear") }
        Text(draftStatus, style = MaterialTheme.typography.labelMedium)
    }
    Row(horizontalArrangement = Arrangement.End, modifier = ComposeModifier.fillMaxWidth()) {
        TextButton(onClick = onClose, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
            Text("Discard")
        }
        Button(onClick = onSave, modifier = ComposeModifier.sizeIn(minHeight = 56.dp)) {
            Text("Save")
        }
    }
}

@Composable
private fun RecoveredVoicePane(
    onSave: () -> Unit,
    onDiscard: () -> Unit,
) {
    Text(text = "Recovered voice idea", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = ComposeModifier.height(8.dp))
    Text("An unfinished recording was restored from the encrypted draft.")
    Spacer(modifier = ComposeModifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onSave, modifier = ComposeModifier.sizeIn(minHeight = 56.dp)) {
            Text("Save idea")
        }
        TextButton(onClick = onDiscard, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
            Text("Discard")
        }
    }
}

@Composable
private fun VoicePane(
    recording: Boolean,
    paused: Boolean,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onClose: () -> Unit,
) {
    Text(
        text = "Voice idea",
        style = MaterialTheme.typography.titleLarge,
        modifier = ComposeModifier.semantics { contentDescription = "Recording voice idea" },
    )
    Spacer(modifier = ComposeModifier.height(12.dp))
    Text(text = when {
        paused -> "Paused"
        recording -> "Recording"
        else -> "Preparing microphone"
    })
    Spacer(modifier = ComposeModifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = onPause, modifier = ComposeModifier.sizeIn(minHeight = 56.dp)) {
            Text(if (paused) "Resume" else "Pause")
        }
        Button(onClick = onStop, modifier = ComposeModifier.sizeIn(minHeight = 56.dp)) {
            Text("Stop and save")
        }
        TextButton(onClick = onClose, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
            Text("Cancel")
        }
    }
}

@Composable
private fun MicDeniedPane(
    onOpenSettings: () -> Unit,
    onUseStylus: () -> Unit,
    onUseText: () -> Unit,
) {
    Text("Microphone access is off. Voice capture needs it.", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = ComposeModifier.height(8.dp))
    Text("Typing and stylus capture still work.")
    Spacer(modifier = ComposeModifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onOpenSettings, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
            Text("Open settings")
        }
        TextButton(onClick = onUseStylus, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
            Text("Use stylus")
        }
        TextButton(onClick = onUseText, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
            Text("Use text")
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
