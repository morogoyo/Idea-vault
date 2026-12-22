package com.morogoyo.ideavault.ui

import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier as ComposeModifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.morogoyo.ideavault.core.storage.StoredSyncTarget
import com.morogoyo.ideavault.data.VaultSession
import com.morogoyo.ideavault.sync.HttpsPolicy
import com.morogoyo.ideavault.sync.SyncCoordinator
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun SettingsScreen(
    session: VaultSession,
    onBack: () -> Unit,
    onRestore: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? android.app.Activity
    val scope = rememberCoroutineScope()
    var targets by remember { mutableStateOf<List<StoredSyncTarget>>(emptyList()) }
    var encryptionOn by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf<String?>(null) }
    var showAddS3 by remember { mutableStateOf(false) }
    var showAddWebDav by remember { mutableStateOf(false) }
    var showEncryptionOff by remember { mutableStateOf(false) }
    var recoveryKey by remember { mutableStateOf<String?>(null) }
    var passphrase by remember { mutableStateOf("") }
    var encryptionSetup by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            val db = session.ensureOpen()
            val coordinator = SyncCoordinator(context, db)
            targets = coordinator.targets()
            encryptionOn = coordinator.encryptionEnabled()
            encryptionSetup = coordinator.encryptionAlreadySetUp()
        }
    }

    LaunchedEffect(Unit) { reload() }

    Column(
        modifier = ComposeModifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        Row(modifier = ComposeModifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Sync & Backup", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onBack, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) { Text("Back") }
        }
        Spacer(ComposeModifier.height(16.dp))
        Text("Client-side backup encryption", style = MaterialTheme.typography.titleMedium)
        Text(
            if (encryptionOn) "On — backups are encrypted before upload"
            else "Off — your storage provider can read your backups",
            color = if (encryptionOn) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
        )
        Switch(
            checked = encryptionOn,
            onCheckedChange = { checked ->
                if (!checked) showEncryptionOff = true
                else {
                    scope.launch {
                        SyncCoordinator(context, session.ensureOpen()).setEncryptionEnabled(true)
                        encryptionOn = true
                    }
                }
            },
            modifier = ComposeModifier.semantics { contentDescription = "Client-side backup encryption" },
        )
        Spacer(ComposeModifier.height(8.dp))
        OutlinedTextField(
            value = passphrase,
            onValueChange = { passphrase = it },
            label = { Text("Backup passphrase") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = ComposeModifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                scope.launch {
                    val coordinator = SyncCoordinator(context, session.ensureOpen())
                    if (passphrase.isBlank()) {
                        status = "Set a backup passphrase before backing up."
                        return@launch
                    }
                    if (encryptionSetup) {
                        status = "Encryption is already set up."
                        return@launch
                    }
                    try {
                        val material = coordinator.setupEncryption(passphrase)
                        recoveryKey = material.recoveryKeyFormatted
                        encryptionSetup = true
                        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } catch (error: Exception) {
                        status = error.message ?: "Encryption is already set up."
                    }
                }
            },
            enabled = !encryptionSetup,
            modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
        ) { Text(if (encryptionSetup) "Encryption is already set up" else "Set up encryption") }
        Spacer(ComposeModifier.height(16.dp))
        if (targets.isEmpty()) {
            Text("No backup target yet. Your ideas are saved on this tablet.")
        }
        targets.forEach { target ->
            Column(modifier = ComposeModifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text("${target.displayName} · ${target.kind}", style = MaterialTheme.typography.titleMedium)
                val last = scope.let {
                    "Independent replica"
                }
                Text(last, style = MaterialTheme.typography.bodyMedium)
                TextButton(
                    onClick = {
                        scope.launch {
                            SyncCoordinator(context, session.ensureOpen()).removeTarget(target.id)
                            reload()
                        }
                    },
                    modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
                ) { Text("Remove") }
            }
        }
        Spacer(ComposeModifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { showAddS3 = true }, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
                Text("Add S3 target")
            }
            OutlinedButton(onClick = { showAddWebDav = true }, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
                Text("Add WebDAV target")
            }
        }
        Spacer(ComposeModifier.height(12.dp))
        Button(
            onClick = {
                scope.launch {
                    val coordinator = SyncCoordinator(context, session.ensureOpen())
                    if (!coordinator.encryptionReady()) {
                        status = "Finish encryption setup and save the recovery key before backing up."
                        return@launch
                    }
                    val result = coordinator.backupNow()
                    val certChanged = result.results.any { it.error?.contains("fingerprint", ignoreCase = true) == true }
                    status = when {
                        certChanged -> "WebDAV certificate changed. Re-confirm the SHA-256 fingerprint."
                        result.results.all { it.success } -> "Backup finished"
                        else -> "Backup failed"
                    }
                    reload()
                }
            },
            modifier = ComposeModifier.sizeIn(minHeight = 48.dp).semantics { contentDescription = "Back up now" },
        ) { Text("Back up now") }
        Spacer(ComposeModifier.height(8.dp))
        OutlinedButton(onClick = onRestore, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) {
            Text("Restore from a backup")
        }
        status?.let { Text(it) }
    }

    if (showEncryptionOff) {
        var understood by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showEncryptionOff = false },
            title = { Text("Turn off backup encryption?") },
            text = {
                Column {
                    Text("Your backups will no longer be encrypted by Idea Vault. Anyone who can access your storage provider account or server could read your ideas.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = understood, onCheckedChange = { understood = it })
                        Text("I understand my backup provider will be able to read my ideas.")
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showEncryptionOff = false }) { Text("Keep encryption on") }
            },
            dismissButton = {
                OutlinedButton(
                    enabled = understood,
                    onClick = {
                        scope.launch {
                            SyncCoordinator(context, session.ensureOpen()).setEncryptionEnabled(false)
                            encryptionOn = false
                            showEncryptionOff = false
                        }
                    },
                ) { Text("Turn off encryption") }
            },
        )
    }

    if (showAddS3) {
        TargetDialog(
            title = "Add S3-compatible target",
            webDav = false,
            onDismiss = { showAddS3 = false },
            onSave = { target, secret ->
                scope.launch {
                    SyncCoordinator(context, session.ensureOpen()).saveTarget(target, secret)
                    showAddS3 = false
                    reload()
                }
            },
        )
    }
    if (showAddWebDav) {
        TargetDialog(
            title = "Add WebDAV target",
            webDav = true,
            onDismiss = { showAddWebDav = false },
            onSave = { target, secret ->
                scope.launch {
                    SyncCoordinator(context, session.ensureOpen()).saveTarget(target, secret)
                    showAddWebDav = false
                    reload()
                }
            },
        )
    }
    recoveryKey?.let { key ->
        RecoveryKeyCard(
            key = key,
            onAcknowledged = {
                scope.launch {
                    SyncCoordinator(context, session.ensureOpen()).acknowledgeRecoveryKey()
                    recoveryKey = null
                    activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            },
        )
    }
}

@Composable
private fun TargetDialog(
    title: String,
    webDav: Boolean,
    onDismiss: () -> Unit,
    onSave: (StoredSyncTarget, String) -> Unit,
) {
    var name by remember { mutableStateOf(if (webDav) "WebDAV" else "S3") }
    var endpoint by remember { mutableStateOf("https://") }
    var region by remember { mutableStateOf("us-east-1") }
    var bucket by remember { mutableStateOf("") }
    var prefix by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var fingerprint by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = ComposeModifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, modifier = ComposeModifier.fillMaxWidth())
                OutlinedTextField(endpoint, { endpoint = it }, label = { Text("HTTPS endpoint") }, modifier = ComposeModifier.fillMaxWidth())
                if (!webDav) {
                    OutlinedTextField(region, { region = it }, label = { Text("Region") }, modifier = ComposeModifier.fillMaxWidth())
                    OutlinedTextField(bucket, { bucket = it }, label = { Text("Bucket") }, modifier = ComposeModifier.fillMaxWidth())
                    OutlinedTextField(prefix, { prefix = it }, label = { Text("Prefix") }, modifier = ComposeModifier.fillMaxWidth())
                    OutlinedTextField(user, { user = it }, label = { Text("Access key") }, modifier = ComposeModifier.fillMaxWidth())
                    OutlinedTextField(
                        secret,
                        { secret = it },
                        label = { Text("Secret key") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = ComposeModifier.fillMaxWidth(),
                    )
                } else {
                    OutlinedTextField(user, { user = it }, label = { Text("Username") }, modifier = ComposeModifier.fillMaxWidth())
                    OutlinedTextField(
                        secret,
                        { secret = it },
                        label = { Text("Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = ComposeModifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        fingerprint,
                        { fingerprint = it },
                        label = { Text("SHA-256 certificate fingerprint (optional pin)") },
                        modifier = ComposeModifier.fillMaxWidth(),
                    )
                    Text("Self-signed certificates are accepted only when this fingerprint matches. A mismatch refuses the connection.")
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (!HttpsPolicy.isHttps(endpoint)) {
                    error = "Idea Vault only connects over HTTPS."
                    return@Button
                }
                val target = StoredSyncTarget(
                    id = UUID.randomUUID().toString(),
                    kind = if (webDav) "WEBDAV" else "S3_COMPATIBLE",
                    displayName = name,
                    enabled = true,
                    endpoint = endpoint,
                    region = region,
                    bucket = bucket,
                    prefix = prefix,
                    pathStyle = true,
                    certFingerprint = fingerprint.ifBlank { null },
                    createdAtEpochMs = System.currentTimeMillis(),
                )
                onSave(target, "$user\n$secret")
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun RecoveryKeyCard(key: String, onAcknowledged: () -> Unit) {
    var revealed by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Your recovery key") },
        text = {
            Column {
                Text("If this tablet is lost or reset, this key or your passphrase is the only way to restore encrypted backups.")
                Text(
                    if (revealed) key else "••••  ••••  ••••  ••••  ••••  ••••  ••••  ••••",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 20.sp,
                )
                Row {
                    TextButton(onClick = { revealed = !revealed }) { Text(if (revealed) "Hide" else "Reveal") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = saved, onCheckedChange = { saved = it })
                    Text("I have saved my recovery key somewhere safe.")
                }
            }
        },
        confirmButton = {
            Button(enabled = saved, onClick = onAcknowledged) { Text("Continue") }
        },
    )
}
