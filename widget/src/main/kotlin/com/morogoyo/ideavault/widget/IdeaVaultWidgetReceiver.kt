package com.morogoyo.ideavault.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class IdeaVaultWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = IdeaVaultWidget()

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            Intent.ACTION_USER_PRESENT,
            Intent.ACTION_SCREEN_OFF,
            Intent.ACTION_SCREEN_ON,
            -> refreshAll(context)
        }
    }

    private fun refreshAll(context: Context) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(
                    android.content.ComponentName(context, IdeaVaultWidgetReceiver::class.java),
                )
                val widget = IdeaVaultWidget()
                ids.forEach { appWidgetId ->
                    val glanceId = androidx.glance.appwidget.GlanceAppWidgetManager(context)
                        .getGlanceIdBy(appWidgetId)
                    widget.update(context, glanceId)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
