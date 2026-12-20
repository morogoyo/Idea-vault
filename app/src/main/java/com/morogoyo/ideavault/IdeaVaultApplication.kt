package com.morogoyo.ideavault

import android.app.Application
import com.morogoyo.ideavault.data.VaultSession
import com.morogoyo.ideavault.widget.WidgetLockRefresh

class IdeaVaultApplication : Application() {
    lateinit var session: VaultSession
        private set

    override fun onCreate() {
        super.onCreate()
        session = VaultSession(this)
        WidgetLockRefresh.register(this)
        // Store opens lazily after the first frame; no AI models are loaded here (A5).
    }
}
