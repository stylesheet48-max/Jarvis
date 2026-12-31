package com.jarvis.assistant.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.jarvis.assistant.R
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.ui.home.MainActivity

/**
 * Compact 1x1 home-screen widget (adapted from Joyride's StartWidget)
 * for one-tap Jarvis voice session start/stop.
 */
class JarvisStartWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        manager.updateAppWidget(appWidgetIds, buildViews(context))
    }

    companion object {
        fun refresh(context: Context) {
            try {
                val manager = AppWidgetManager.getInstance(context)
                val provider = ComponentName(context, JarvisStartWidget::class.java)
                manager.updateAppWidget(provider, buildViews(context))
            } catch (_: RuntimeException) {
                // Never let launcher state break session start/stop.
            }
        }

        private fun buildViews(context: Context): RemoteViews {
            val active = JarvisConversationService.isSessionOn.value
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(if (active) "toggle_stop_session" else "auto_start_session", true)
            }
            val pending = PendingIntent.getActivity(
                context,
                404,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            return RemoteViews(context.packageName, R.layout.jarvis_start_widget).apply {
                setOnClickPendingIntent(R.id.jarvis_widget_root, pending)
                setTextViewText(R.id.jarvis_widget_label, if (active) "ON" else "JARVIS")
                setContentDescription(
                    R.id.jarvis_widget_root,
                    if (active) "Stop Jarvis session" else "Start Jarvis session"
                )
            }
        }
    }
}
