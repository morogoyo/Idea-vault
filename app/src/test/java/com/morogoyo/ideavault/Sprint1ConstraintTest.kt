package com.morogoyo.ideavault

import com.morogoyo.ideavault.core.CaptureMode
import com.morogoyo.ideavault.core.capture.CaptureModeAvailability
import com.morogoyo.ideavault.core.capture.MicAccess
import com.morogoyo.ideavault.core.crypto.AesGcm
import com.morogoyo.ideavault.core.crypto.KeystoreWrapPolicy
import com.morogoyo.ideavault.core.crypto.SoftwareKeyWrapper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Sprint1ConstraintTest {
    @Test
    fun manifestKeepsCapturePrivateAndBackupOff() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
        assertTrue(manifest.contains("android:name=\".capture.CaptureActivity\""))
        assertTrue(manifest.contains("android:exported=\"false\""))
        assertTrue(manifest.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
        assertTrue(manifest.contains("android:fullBackupContent=\"@xml/backup_rules\""))
        assertFalse(manifest.contains(overlayPermission()))
        assertFalse(manifest.contains("VoiceCaptureService"))
    }

    @Test
    fun backupRulesExcludeVaultFiles() {
        val backup = File("src/main/res/xml/backup_rules.xml").readText()
        val extraction = File("src/main/res/xml/data_extraction_rules.xml").readText()
        listOf("root", "file", "database", "sharedpref", "external").forEach { domain ->
            assertTrue(backup.contains("domain=\"$domain\""))
            assertTrue(extraction.contains("domain=\"$domain\""))
        }
    }

    @Test
    fun gradleAndSourcesAvoidDeprecatedCryptoAndOverlayPermission() {
        val forbiddenCrypto = "security" + "-crypto"
        val forbiddenPrefs = "Encrypted" + "SharedPreferences"
        val overlay = overlayPermission()
        val roots = listOf(
            File("src/main"),
            File("build.gradle.kts"),
            File("../core/src/main"),
            File("../core/build.gradle.kts"),
            File("../widget/src/main"),
            File("../gradle/libs.versions.toml"),
        )
        roots.forEach { root ->
            val files = if (root.isFile) listOf(root) else root.walkTopDown().filter { it.isFile }.toList()
            files.forEach { file ->
                val name = file.name.lowercase()
                if (name.endsWith(".kt") || name.endsWith(".kts") || name.endsWith(".xml") || name.endsWith(".toml")) {
                    val text = file.readText()
                    assertFalse("${file.path} uses deprecated crypto helper", text.contains(forbiddenCrypto))
                    assertFalse("${file.path} uses deprecated preference helper", text.contains(forbiddenPrefs))
                    assertFalse("${file.path} requests overlay permission", text.contains(overlay))
                }
            }
        }
    }

    @Test
    fun keystorePolicyIsNonUserAuthBoundAes256Gcm() {
        assertFalse(KeystoreWrapPolicy.USER_AUTHENTICATION_REQUIRED)
        assertFalse(KeystoreWrapPolicy.USE_ENCRYPTED_SHARED_PREFERENCES)
        assertTrue(KeystoreWrapPolicy.PREFER_STRONGBOX)
        val wrapperSource = File("src/main/java/com/morogoyo/ideavault/data/AndroidKeystoreKeyWrapper.kt").readText()
        assertTrue(wrapperSource.contains("setUserAuthenticationRequired"))
        assertTrue(wrapperSource.contains("setIsStrongBoxBacked"))
        assertTrue(wrapperSource.contains("BLOCK_MODE_GCM"))
        val wrappingKey = AesGcm.randomKey()
        val wrapper = SoftwareKeyWrapper(wrappingKey)
        val raw = AesGcm.randomKey()
        assertArrayEquals(raw, wrapper.unwrap(wrapper.wrap(raw)))
    }

    @Test
    fun e05MicDeniedLeavesTypingAndInkAvailable() {
        assertTrue(CaptureModeAvailability.isAvailable(CaptureMode.TEXT, MicAccess.DENIED))
        assertTrue(CaptureModeAvailability.isAvailable(CaptureMode.STYLUS, MicAccess.DENIED))
        assertFalse(CaptureModeAvailability.isAvailable(CaptureMode.VOICE, MicAccess.DENIED))
    }

    private fun overlayPermission(): String = "SYSTEM_" + "ALERT_WINDOW"
}
