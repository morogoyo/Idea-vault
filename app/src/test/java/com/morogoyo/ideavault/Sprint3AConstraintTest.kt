package com.morogoyo.ideavault

import com.morogoyo.ideavault.core.crypto.KeystoreWrapPolicy
import com.morogoyo.ideavault.sync.HttpsPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Sprint3AConstraintTest {
    @Test
    fun settingsAndRestoreScreensExist() {
        val settings = File("src/main/java/com/morogoyo/ideavault/ui/SettingsScreen.kt").readText()
        val restore = File("src/main/java/com/morogoyo/ideavault/ui/RestoreScreen.kt").readText()
        val conflicts = File("src/main/java/com/morogoyo/ideavault/ui/ConflictsScreen.kt").readText()
        assertTrue(settings.contains("Back up now"))
        assertTrue(settings.contains("Client-side backup encryption"))
        assertTrue(settings.contains("I understand my backup provider will be able to read my ideas."))
        assertTrue(settings.contains("SHA-256 certificate fingerprint"))
        assertTrue(restore.contains("Restore from a backup"))
        assertTrue(restore.contains("Use recovery key instead"))
        assertTrue(conflicts.contains("Keep Local"))
        assertTrue(conflicts.contains("Keep Remote"))
        assertTrue(conflicts.contains("Keep Both"))
        assertTrue(conflicts.contains("Merge"))
    }

    @Test
    fun credentialsUseKeystoreWithoutDeprecatedHelpers() {
        val store = File("src/main/java/com/morogoyo/ideavault/data/KeystoreCredentialStore.kt").readText()
        assertTrue(store.contains("AndroidKeystoreKeyWrapper"))
        assertFalse(store.contains("Encrypted" + "SharedPreferences"))
        assertFalse(KeystoreWrapPolicy.USE_ENCRYPTED_SHARED_PREFERENCES)
    }

    @Test
    fun productionHttpsPolicyRejectsHttp() {
        val thrown = runCatching { HttpsPolicy.requireHttps("http://example.invalid/bucket") }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
        HttpsPolicy.requireHttps("https://example.invalid/bucket")
    }

    @Test
    fun workManagerSyncWorkerIsPresent() {
        val worker = File("src/main/java/com/morogoyo/ideavault/sync/SyncWorker.kt").readText()
        assertTrue(worker.contains("NetworkType.CONNECTED"))
        assertTrue(worker.contains("BackoffPolicy.EXPONENTIAL"))
        assertTrue(worker.contains("setRequiresBatteryNotLow(true)"))
        assertTrue(worker.contains("result.results.all { it.success }"))
        val coordinator = File("src/main/java/com/morogoyo/ideavault/sync/SyncCoordinator.kt").readText()
        assertFalse(coordinator.contains("temporary-setup-passphrase"))
        val settings = File("src/main/java/com/morogoyo/ideavault/ui/SettingsScreen.kt").readText()
        assertTrue(settings.contains("PasswordVisualTransformation"))
        val exporter = File("src/main/java/com/morogoyo/ideavault/data/AndroidSnapshotExporter.kt").readText()
        assertFalse(exporter.contains("cacheDir"))
        assertTrue(exporter.contains("JsonVaultSnapshot"))
        val restore = File("src/main/java/com/morogoyo/ideavault/ui/RestoreScreen.kt").readText()
        assertTrue(restore.contains("This backup is NOT encrypted. Restore anyway?"))
        assertTrue(restore.contains("RestoreSecret.Unencrypted"))
        assertTrue(restore.contains("Backup is unencrypted"))
        assertTrue(restore.contains("prefix = prefix"))
        assertTrue(restore.contains("pathStyle = pathStyle"))
        assertTrue(settings.contains("Encryption is already set up") || settings.contains("error.message"))
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.INTERNET"))
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
        assertFalse(manifest.contains("SYSTEM_" + "ALERT_WINDOW"))
    }
}
