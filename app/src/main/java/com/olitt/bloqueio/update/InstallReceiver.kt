package com.olitt.bloqueio.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat

/** Recebe o resultado da instalação e abre a confirmação do Android quando necessário. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm == null) {
                    Updater.state.value = Updater.State.Error("O Android não abriu a confirmação. Tente de novo.")
                    return
                }
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(confirm) }.onFailure {
                    Updater.state.value = Updater.State.Error("Abra o app e toque em Atualizar.")
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.state.value = Updater.State.Idle
            else -> Updater.state.value = Updater.State.Error(
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Instalação cancelada"
            )
        }
    }
}
