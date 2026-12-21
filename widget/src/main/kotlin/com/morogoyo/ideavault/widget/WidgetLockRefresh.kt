package com.morogoyo.ideavault.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.glance.appwidget.GlanceAppWidgetManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Runtime registration is required on API 26+: USER_PRESENT / SCREEN_OFF / SCREEN_ON
 * are not delivered to manifest-declared implicit receivers.
 */
object WidgetLockRefresh {
    @Volatile
    private var registered = false

    @Volatile
    var forceLocked: Boolean = false
        private set

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    forceLocked = true
                    refreshAll(context.applicationContext)
                }
                Intent.ACTION_USER_PRESENT -> {
                    forceLocked = false
                    refreshAll(context.applicationContext)
                }
                Intent.ACTION_SCREEN_ON -> refreshAll(context.applicationContext)
            }
        }
    }

    fun lockedForRender(keyguardLocked: Boolean): Boolean =
        WidgetLockPolicy.isLocked(keyguardLocked = keyguardLocked, forceLocked = forceLocked)

    fun register(context: Context) {
        if (registered) return
        val appContext = context.applicationContext
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            appContext.registerReceiver(receiver, filter)
        }
        registered = true
    }

    fun refreshAll(context: Context) {
        CoroutineScope(Dispatchers.Default).launch {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, IdeaVaultWidgetReceiver::class.java),
            )
            val widget = IdeaVaultWidget()
            val glanceManager = GlanceAppWidgetManager(context)
            ids.forEach { appWidgetId ->
                widget.update(context, glanceManager.getGlanceIdBy(appWidgetId))
            }
        }
    }
}
