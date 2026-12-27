package com.jarvis.companion.quick

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.jarvis.companion.activation.ActivationEvaluator
import com.jarvis.companion.activation.ActivationManager
import com.jarvis.companion.activation.ActivationSource
import com.jarvis.companion.screenintel.ScreenIntelligenceActivity

/**
 * Android Quick Settings Tile that activates JARVIS Screen Intelligence from any app.
 * Reflects real active/inactive state and handles API 24–34+ safely.
 */
class JarvisTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val launch = {
            val intent = Intent(this, ScreenIntelligenceActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(ScreenIntelligenceActivity.EXTRA_ACTIVATION_SOURCE, ActivationSource.QUICK_SETTINGS_TILE.label)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    1001,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
        if (isLocked) {
            unlockAndRun { launch() }
        } else {
            launch()
        }
    }

    private fun refreshTileState() {
        val active = ActivationEvaluator.isQuickTileActive(
            isScreenIntelligenceActive = ActivationManager.isScreenIntelligenceActive(),
            isBubbleRunning = ActivationManager.isBubbleRunning()
        )
        qsTile?.apply {
            state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = "JARVIS"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = if (active) "Active" else "Ask Screen"
            }
            updateTile()
        }
    }
}
