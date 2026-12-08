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
            try {
                VisualizerService.start(this)
            } catch (e: Exception) {
                val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivityAndCollapse(
                    PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE)
                )
            }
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
