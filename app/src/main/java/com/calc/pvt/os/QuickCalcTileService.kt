package com.calc.pvt.os

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.calc.pvt.MainActivity
import com.calc.pvt.overlay.FloatingOverlayService

/**
 * Quick Settings Tile launching the Floating Calculator if overlay permission is granted,
 * or opening the full Calculator app cleanly using API 34+ PendingIntent + unlockAndRun.
 */
class QuickCalcTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.label = "Calculator"
        tile.subtitle = if (Settings.canDrawOverlays(this)) "Floating" else "Open"
        tile.state = Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        unlockAndRun {
            if (Settings.canDrawOverlays(this)) {
                val overlayIntent = Intent(this, FloatingOverlayService::class.java)
                val startedOverlay = try {
                    startService(overlayIntent)
                    true
                } catch (_: SecurityException) {
                    false
                } catch (_: IllegalStateException) {
                    false
                }
                if (startedOverlay) return@unlockAndRun
            }
            launchMainAppAndCollapse()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchMainAppAndCollapse() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                REQUEST_CODE_TILE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        private const val REQUEST_CODE_TILE = 4101
    }
}
