package com.morogoyo.ideavault

import android.app.Application
import com.morogoyo.ideavault.capture.PlaintextAudioCleanup
import com.morogoyo.ideavault.data.VaultSession
import com.morogoyo.ideavault.widget.EncryptedWidgetContentLoader
import com.morogoyo.ideavault.widget.EncryptedWidgetPromptHandler
import com.morogoyo.ideavault.widget.WidgetContentBridge
import com.morogoyo.ideavault.sync.SyncWorker
import com.morogoyo.ideavault.widget.WidgetLockRefresh
import com.morogoyo.ideavault.widget.WidgetPromptActions
import java.io.File

class IdeaVaultApplication : Application() {
    lateinit var session: VaultSession
        private set

    override fun onCreate() {
        super.onCreate()
        session = VaultSession(this)
        WidgetContentBridge.loader = EncryptedWidgetContentLoader()
        WidgetPromptActions.handler = EncryptedWidgetPromptHandler()
        WidgetLockRefresh.register(this)
        // Snapshot crash leftovers before any Activity can start a new recording.
        session.snapshotStartupLeftovers()
        // Remove leftover plaintext playback files immediately. Capture drafts are
        // salvaged into the encrypted store, then deleted, once the store opens.
        PlaintextAudioCleanup.sweepPlayback(cacheDir)
        File(cacheDir, "voice-drafts").listFiles()?.forEach { file ->
            if (PlaintextAudioCleanup.isPlaintextAudioName(file.name)) file.delete()
        }
        // Store opens lazily after the first frame; no AI models are loaded here (A5).
        session.openInBackground()
        SyncWorker.enqueue(this)
    }
}
