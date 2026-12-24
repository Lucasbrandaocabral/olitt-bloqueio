package com.olitt.bloqueio.vpn

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.olitt.bloqueio.MainActivity

/** Botão nos ajustes rápidos, ao lado do Wi-Fi e do Bluetooth. */
class BlockTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = if (BlockService.running.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
    override fun onClick() {
        when {
            BlockService.running.value -> BlockService.stop(this)
            VpnService.prepare(this) == null -> BlockService.start(this)
            else -> { // primeira vez: precisa da tela para pedir a permissão
                val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
                else startActivityAndCollapse(i)
            }
        }
    }
}
