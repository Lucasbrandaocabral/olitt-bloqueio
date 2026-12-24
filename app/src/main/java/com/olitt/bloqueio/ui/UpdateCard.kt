package com.olitt.bloqueio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.olitt.bloqueio.R
import com.olitt.bloqueio.update.Updater
import kotlinx.coroutines.launch

/** Mostra a versão atual e atualiza o app pelo GitHub. */
@Composable
fun UpdateCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Updater.state.collectAsState()

    // Confere uma vez sempre que a tela abre.
    LaunchedEffect(Unit) {
        if (Updater.state.value is Updater.State.Idle) Updater.check()
    }

    InfoCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(R.drawable.ic_update), contentDescription = null, tint = Navy)
            Text("Atualizações", style = MaterialTheme.typography.titleMedium)
        }
        Text("Versão instalada: ${Updater.currentName}", color = Muted)

        when (val s = state) {
            Updater.State.Idle, Updater.State.UpToDate -> {
                if (s == Updater.State.UpToDate) Text("Você está na versão mais nova", color = Green)
                OutlinedButton(onClick = { scope.launch { Updater.check() } }, modifier = Modifier.fillMaxWidth()) {
                    Text("Procurar atualização")
                }
            }
            Updater.State.Checking -> {
                Text("Procurando...")
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            is Updater.State.Available -> {
                Text("Nova versão disponível: ${s.release.name}", color = Green)
                Button(
                    onClick = { scope.launch { Updater.downloadAndInstall(ctx, s.release) } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Atualizar agora") }
            }
            is Updater.State.Downloading -> {
                Text("Baixando... ${(s.progress * 100).toInt()}%")
                LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
            }
            Updater.State.Installing -> {
                Text("Instalando... o app vai fechar e abrir de novo.")
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Updater.State.NeedsPermission -> {
                Text("Permita que o Olitt Bloqueio instale atualizações e toque em Atualizar de novo.")
                Button(onClick = { Updater.openInstallPermission(ctx) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Abrir permissão")
                }
                OutlinedButton(onClick = { scope.launch { Updater.check() } }, modifier = Modifier.fillMaxWidth()) {
                    Text("Já permiti")
                }
            }
            is Updater.State.Error -> {
                Text(s.message, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { scope.launch { Updater.check() } }, modifier = Modifier.fillMaxWidth()) {
                    Text("Tentar de novo")
                }
            }
        }
    }
}
