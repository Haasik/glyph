package com.example.glyph

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class VisualizerTileService : TileService() {

    override fun onStartListening() = setActive(VisualizerService.running)

    override fun onClick() {
        if (VisualizerService.running) {
            VisualizerService.stop(this)
            setActive(false)
        } else {
            val i = Intent(this, ProjectionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this, 1, i,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        }
    }

    private fun setActive(active: Boolean) {
        qsTile?.apply {
            state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= 29) subtitle = if (active) "Zapnuto" else "Vypnuto"
            updateTile()
        }
    }
}