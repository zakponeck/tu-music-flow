package com.zakponeck.tumusicflow.widget

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.zakponeck.tumusicflow.MainActivity
import com.zakponeck.tumusicflow.player.PlayerController

/** Mosaico de ajustes rápidos: play/pausa. Si no hay nada sonando, abre la app. */
class MusicTileService : TileService() {
    override fun onStartListening() { refrescar() }

    override fun onClick() {
        if (PlayerController.current == null) {
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(android.app.PendingIntent.getActivity(this, 0, i, android.app.PendingIntent.FLAG_IMMUTABLE))
            } else {
                @Suppress("DEPRECATION") startActivityAndCollapse(i)
            }
        } else PlayerController.toggle()
        refrescar()
    }

    private fun refrescar() {
        val t = qsTile ?: return
        val cur = PlayerController.current
        t.state = if (PlayerController.isPlaying) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = cur?.title ?: "Tu Music Flow"
        t.updateTile()
    }
}
