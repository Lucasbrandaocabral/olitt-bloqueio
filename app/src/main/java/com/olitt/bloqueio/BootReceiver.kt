package com.olitt.bloqueio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Log
import com.olitt.bloqueio.data.Prefs
import com.olitt.bloqueio.home.HomeService
import com.olitt.bloqueio.vpn.BlockService

/** Religa a proteção quando o celular reinicia ou o app é atualizado. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (Prefs.home(context)) runCatching { HomeService.start(context) }.onFailure { Log.w("OlittBloqueio", "modo casa não voltou", it) }
        if (!Prefs.enabled(context)) return
        runCatching {
            if (VpnService.prepare(context) == null) BlockService.start(context) else BlockService.tellOff(context)
        }.onFailure {
            Log.w("OlittBloqueio", "não religou sozinho", it)
            BlockService.tellOff(context)
        }
    }
}
