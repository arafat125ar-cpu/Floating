package com.arafat125ar.floating

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

class FloatingTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        unlockAndRun { toggleFromTile() }
    }

    private fun toggleFromTile() {
        if (FloatingController.isOn(this)) {
            FloatingController.stop(this)
        } else if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Floating: age overlay permission din", Toast.LENGTH_LONG).show()
            openSetup()
        } else {
            val started = FloatingController.start(this)
            if (!started) {
                Toast.makeText(this, "Floating window start kora jayni", Toast.LENGTH_LONG).show()
            }
        }
        updateTile()
    }

    private fun openSetup() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val pending = PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        } catch (t: Throwable) {
            CrashLogger.log(this, "FloatingTileService.openSetup", t)
        }
    }

    private fun updateTile() {
        val tile: Tile = qsTile ?: return
        val on = FloatingController.isOn(this)
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_label)
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = if (on) "Window on" else "Tap to open"
        }
        try {
            tile.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        } catch (_: Throwable) {
            // Icon is optional; the manifest icon is still used.
        }
        tile.updateTile()
    }
}
