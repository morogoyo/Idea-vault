package com.morogoyo.ideavault.widget

import android.content.Context

/**
 * App registers a loader that reads recent ideas and prompts from the encrypted
 * SQLCipher store. The widget never writes a plaintext recent-ideas cache.
 */
fun interface WidgetUnlockedLoader {
    fun load(context: Context): WidgetUnlockedSnapshot
}

object WidgetContentBridge {
    @Volatile
    var loader: WidgetUnlockedLoader? = null

    fun loadUnlocked(context: Context): WidgetUnlockedSnapshot {
        val current = loader ?: return WidgetUnlockedSnapshot(
            storeAvailable = true,
            vaultOpened = false,
        )
        return runCatching { current.load(context) }.getOrElse {
            WidgetUnlockedSnapshot(storeAvailable = false, vaultOpened = true)
        }
    }
}
