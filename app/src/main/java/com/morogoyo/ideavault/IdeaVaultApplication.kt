package com.morogoyo.ideavault

import android.app.Application
import com.morogoyo.ideavault.widget.WidgetLockRefresh

class IdeaVaultApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        WidgetLockRefresh.register(this)
    }
}
