package com.jarvis.assistant.ui.widget

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.ui.home.MainActivity
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch

/**
 * Quick Settings tile (adapted from Joyride's StartTile) so users can toggle Jarvis
 * directly from the current app without leaving the screen.
 */
class JarvisQuickTile : TileService() {
    private val scope = MainScope()

    override fun onStartListening() {
        super.onStartListening()
        scope.launch {
            JarvisConversationService.isSessionOn.collect { active ->
                updateTileState(active)
            }
        }
    }

    private fun updateTileState(active: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) "Active" else "Tap to start"
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val active = JarvisConversationService.isSessionOn.value
        if (active) {
            val stopIntent = Intent(this, JarvisConversationService::class.java).apply {
                action = JarvisConversationService.ACTION_STOP_ALL
            }
            startService(stopIntent)
            updateTileState(false)
        } else {
            val openIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("auto_start_session", true)
            }
            if (isLocked) {
                unlockAndRun { launchIntent(openIntent) }
            } else {
                launchIntent(openIntent)
            }
        }
    }

    private fun launchIntent(intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    override fun onStopListening() {
        scope.coroutineContext.cancelChildren()
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
