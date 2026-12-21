package com.morogoyo.ideavault.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier as ComposeModifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.morogoyo.ideavault.core.storage.StoredSyncTarget
import com.morogoyo.ideavault.core.sync.RestoreFailedException
import com.morogoyo.ideavault.core.sync.RestoreSecret
import com.morogoyo.ideavault.data.VaultSession
import com.morogoyo.ideavault.sync.HttpsPolicy
import com.morogoyo.ideavault.sync.SyncCoordinator
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun RestoreScreen(
    session: VaultSession,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf("S3_COMPATIBLE") }
    var endpoint by remember { mutableStateOf("https://") }
    var region by remember { mutableStateOf("us-east-1") }
    var bucket by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var fingerprint by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var recovery by remember { mutableStateOf("") }
    var useRecovery by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmOverwrite by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf(false) }
    var prefix by remember { mutableStateOf("") }
    var pathStyle by remember { mutableStateOf(true) }
    var confirmUnencrypted by remember { mutableStateOf(false) }
    var allowUnencrypted by remember { mutableStateOf(false) }
    var backupIsUnencrypted by remember { mutableStateOf(false) }

    Column(
        modifier = ComposeModifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        Text("Restore from a backup", style = MaterialTheme.typography.headlineSmall)
        TextButton(onClick = onBack, modifier = ComposeModifier.sizeIn(minHeight = 48.dp)) { Text("Back") }
        Spacer(ComposeModifier.height(12.dp))
        TextButton(onClick = { kind = "S3_COMPATIBLE" }) { Text(if (kind == "S3_COMPATIBLE") "S3 selected" else "Use S3") }
        TextButton(onClick = { kind = "WEBDAV" }) { Text(if (kind == "WEBDAV") "WebDAV selected" else "Use WebDAV") }
        OutlinedTextField(endpoint, { endpoint = it }, label = { Text("HTTPS endpoint") }, modifier = ComposeModifier.fillMaxWidth())
        if (kind == "S3_COMPATIBLE") {
            OutlinedTextField(region, { region = it }, label = { Text("Region") }, modifier = ComposeModifier.fillMaxWidth())
            OutlinedTextField(bucket, { bucket = it }, label = { Text("Bucket") }, modifier = ComposeModifier.fillMaxWidth())
            OutlinedTextField(prefix, { prefix = it }, label = { Text("Prefix") }, modifier = ComposeModifier.fillMaxWidth())
            TextButton(onClick = { pathStyle = !pathStyle }) {
                Text(if (pathStyle) "Path-style addressing" else "Virtual-hosted addressing")
            }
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
            OutlinedTextField(fingerprint, { fingerprint = it }, label = { Text("SHA-256 certificate fingerprint") }, modifier = ComposeModifier.fillMaxWidth())
        }
        TextButton(onClick = { backupIsUnencrypted = !backupIsUnencrypted }) {
            Text(if (backupIsUnencrypted) "Backup is unencrypted" else "Backup is encrypted")
        }
        if (backupIsUnencrypted) {
            Text("This backup is NOT encrypted. The storage provider can read it. Restore only if you opted out of encryption.")
        }
        TextButton(onClick = { useRecovery = !useRecovery }) {
            Text(if (useRecovery) "Use passphrase instead" else "Use recovery key instead")
        }
        if (useRecovery) {
            OutlinedTextField(
                recovery,
                { recovery = it },
                label = { Text("Recovery key") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = ComposeModifier.fillMaxWidth(),
            )
        } else {
            OutlinedTextField(
                passphrase,
                { passphrase = it },
                label = { Text("Backup passphrase") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = ComposeModifier.fillMaxWidth(),
            )
        }
        Spacer(ComposeModifier.height(12.dp))
        Button(
            onClick = {
                scope.launch {
                    if (!HttpsPolicy.isHttps(endpoint)) {
                        message = "Idea Vault only connects over HTTPS."
                        return@launch
                    }
                    val db = session.ensureOpen()
                    val coordinator = SyncCoordinator(context, db)
                    if (!coordinator.vaultIsEmpty() && !pendingRestore) {
                        confirmOverwrite = true
                        return@launch
                    }
                    pendingRestore = false
                    val target = StoredSyncTarget(
                        id = UUID.randomUUID().toString(),
                        kind = kind,
                        displayName = kind,
                        enabled = true,
                        endpoint = endpoint,
                        region = region,
                        bucket = bucket,
                        prefix = prefix,
                        pathStyle = pathStyle,
                        certFingerprint = fingerprint.ifBlank { null },
                        createdAtEpochMs = System.currentTimeMillis(),
                    )
                    val encrypted = coordinator.peekManifestEncrypted(target, "$user\n$secret")
                    if (!encrypted && !allowUnencrypted && !backupIsUnencrypted) {
                        confirmUnencrypted = true
                        return@launch
                    }
                    if (!encrypted) allowUnencrypted = true
                    val restoreSecret = when {
                        !encrypted -> RestoreSecret.Unencrypted
                        useRecovery -> RestoreSecret.Recovery(recovery)
                        else -> RestoreSecret.Passphrase(passphrase)
                    }
                    message = try {
                        coordinator.restore(target, "$user\n$secret", restoreSecret)
                        "Restore finished"
                    } catch (error: RestoreFailedException) {
                        when {
                            error.message?.contains("newer") == true ->
                                "This backup was made by a newer version of Idea Vault. Update the app to restore it."
                            error.message?.contains("authentication") == true ->
                                "This backup failed its integrity check and was not restored."
                            else -> "That passphrase or recovery key didn't work. Nothing was changed."
                        }
                    } catch (_: Exception) {
                        "Restore failed. Nothing was changed."
                    }
                }
            },
            modifier = ComposeModifier.sizeIn(minHeight = 48.dp),
        ) { Text("Restore") }
        message?.let { Text(it) }
    }

    if (confirmOverwrite) {
        AlertDialog(
            onDismissRequest = { confirmOverwrite = false },
            title = { Text("Replace ideas on this tablet?") },
            text = { Text("This vault already has ideas. Restoring will replace them with the backup.") },
            confirmButton = {
                Button(onClick = {
                    confirmOverwrite = false
                    pendingRestore = true
                    scope.launch {
                        val db = session.ensureOpen()
                        val coordinator = SyncCoordinator(context, db)
                        val target = StoredSyncTarget(
                            id = UUID.randomUUID().toString(),
                            kind = kind,
                            displayName = kind,
                            enabled = true,
                            endpoint = endpoint,
                            region = region,
                            bucket = bucket,
                            prefix = prefix,
                            pathStyle = pathStyle,
                            certFingerprint = fingerprint.ifBlank { null },
                            createdAtEpochMs = System.currentTimeMillis(),
                        )
                        val encrypted = coordinator.peekManifestEncrypted(target, "$user\n$secret")
                        if (!encrypted && !allowUnencrypted && !backupIsUnencrypted) {
                            confirmUnencrypted = true
                            pendingRestore = false
                            return@launch
                        }
                        if (!encrypted) allowUnencrypted = true
                        val restoreSecret = when {
                            !encrypted -> RestoreSecret.Unencrypted
                            useRecovery -> RestoreSecret.Recovery(recovery)
                            else -> RestoreSecret.Passphrase(passphrase)
                        }
                        message = try {
                            coordinator.restore(target, "$user\n$secret", restoreSecret)
                            "Restore finished"
                        } catch (_: Exception) {
                            "Restore failed. Nothing was changed."
                        }
                        pendingRestore = false
                    }
                }) { Text("Replace and restore") }
            },
            dismissButton = { TextButton(onClick = { confirmOverwrite = false }) { Text("Cancel") } },
        )
    }

    if (confirmUnencrypted) {
        AlertDialog(
            onDismissRequest = { confirmUnencrypted = false },
            title = { Text("This backup is NOT encrypted") },
            text = { Text("This backup is NOT encrypted. Restore anyway?") },
            confirmButton = {
                Button(onClick = {
                    confirmUnencrypted = false
                    allowUnencrypted = true
                }) { Text("Restore anyway") }
            },
            dismissButton = { TextButton(onClick = { confirmUnencrypted = false }) { Text("Cancel") } },
        )
    }
}
