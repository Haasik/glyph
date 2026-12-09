package com.example.glyph

import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class VisualizerTileService : TileService() {

    override fun onStartListening() = updateTile()

    override fun onClick() {
        if (VisualizerService.running) {
            VisualizerService.stop(this)
        } else {
            val i = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MainActivity.EXTRA_AUTOSTART, true)
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 1, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            )
        }
        updateTile()
    }

    private fun updateTile() {
        qsTile?.apply {
            state = if (VisualizerService.running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }
}