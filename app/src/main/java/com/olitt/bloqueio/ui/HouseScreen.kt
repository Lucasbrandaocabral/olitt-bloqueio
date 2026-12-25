package com.olitt.bloqueio.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olitt.bloqueio.home.Device
import com.olitt.bloqueio.home.HomeService
import com.olitt.bloqueio.home.HouseServer
import kotlinx.coroutines.delay

/** Casa com o "O" da Olitt na porta e o sol no canto. */
@Composable
private fun HouseMark(background: Color, sun: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 60f
        val house = Path().apply {
            moveTo(28f * u, 10f * u); lineTo(51f * u, 30f * u); lineTo(51f * u, 54f * u)
            lineTo(5f * u, 54f * u); lineTo(5f * u, 30f * u); close()
        }
        drawPath(house, Color.White, style = Fill)
        drawPath(house, Color.White, style = Stroke(6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(background, 9.5f * u, Offset(28f * u, 38f * u), style = Stroke(5.5f * u))
        drawCircle(background, 11.5f * u, Offset(48f * u, 13f * u))
        drawCircle(sun, 8.5f * u, Offset(48f * u, 13f * u))
    }
}

@Composable
fun HouseScreen(onTurnOn: () -> Unit) {
    val ctx = LocalContext.current
    val running by HomeService.running.collectAsState()
    val address by HomeService.address.collectAsState()
    val root by HomeService.root.collectAsState()
    val rootBusy by HomeService.rootBusy.collectAsState()
    val problem by HomeService.problem.collectAsState()
    var devices by remember { mutableStateOf(emptyList<Device>()) }
    var asleep by remember { mutableStateOf(false) }
    LaunchedEffect(running) {
        while (true) {
            devices = HomeService.devices.values.filter { it.ip != "127.0.0.1" || it.total > 0 }.sortedByDescending { it.last }
            asleep = !ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
            delay(1_500)
        }
    }
    val background by animateColorAsState(if (running) Sun else MistHigh, tween(350), label = "casa")
    val scroll = rememberScrollState()
    var heroHeight by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val strip = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val pastHero by remember { derivedStateOf { scroll.value > heroHeight - 80 } }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Column(
                Modifier.fillMaxWidth().onSizeChanged { heroHeight = it.height }.clip(RoundedCornerShape(bottomStart = 40.dp, bottomEnd = 40.dp)).background(background)
                    .padding(top = strip).padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HouseMark(background, if (running) Coral else Color(0xFFB9BCDF), Modifier.size(150.dp))
                Text(
                    if (!running) "Modo casa" else if (root) "Casa protegida" else "Modo casa ligado",
                    style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp),
                )
                Text(
                    if (!running) "Este celular barra os anúncios do PC, da TV e dos outros celulares da casa."
                    else if (address == null) "Conecte este celular ao Wi-Fi de casa."
                    else if (root) "Atendendo a rede toda." else "Atendendo os aparelhos que você ligar a ele.",
                    style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
                )
                Button(
                    onClick = { if (running) HomeService.stop(ctx) else onTurnOn() },
                    modifier = Modifier.padding(top = 18.dp).height(54.dp),
                ) { Text(if (running) "Desligar o modo casa" else "Ligar o modo casa") }
            }
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                problem?.let { InfoCard { Text(it, style = MaterialTheme.typography.titleSmall) } }
                val ip = address
                if (running && ip != null) {
                    InfoCard {
                        Text("Casa toda, pelo roteador", style = MaterialTheme.typography.titleLarge)
                        if (root) {
                            Text("No painel do roteador, coloque este número como DNS e deixe o segundo vazio:", color = Muted)
                            Big(ip)
                            Text("Depois desligue e ligue o Wi-Fi dos aparelhos. Reserve esse número para este celular no roteador, para ele não mudar.", color = Muted)
                        } else {
                            Text("Precisa de root neste celular. Aí nenhum aparelho precisa de ajuste, nem a TV.", color = Muted)
                            OutlinedButton(enabled = !rootBusy, onClick = { HomeService.tryRoot(ctx) }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (rootBusy) "Esperando a permissão..." else "Usar o root")
                            }
                        }
                    }
                    val link = "$ip:${HouseServer.PROXY}"
                    InfoCard {
                        Text(if (root) "Ou um aparelho de cada vez" else "Ligar um aparelho", style = MaterialTheme.typography.titleLarge)
                        Text("No PC ou no outro celular, abra isto no navegador. A página ensina o resto.", color = Muted)
                        Big(link)
                        OutlinedButton(onClick = { share(ctx, "http://$link") }, modifier = Modifier.fillMaxWidth()) { Text("Enviar o endereço") }
                    }
                    InfoCard {
                        Text("Aparelhos atendidos", style = MaterialTheme.typography.titleLarge)
                        if (devices.isEmpty()) Text("Quando um aparelho usar o filtro, ele aparece aqui.", color = Muted)
                        devices.take(20).forEach { d ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(d.name ?: "Aparelho", style = MaterialTheme.typography.titleMedium)
                                    Text(d.ip, style = MaterialTheme.typography.bodyMedium, color = Muted)
                                }
                                Text(if (d.blocked == 1) "1 barrado" else "${d.blocked} barrados", style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
                InfoCard {
                    Text("Para funcionar sem parar", style = MaterialTheme.typography.titleLarge)
                    Text("Use um celular que fica em casa, no carregador e no Wi-Fi.", color = Muted)
                    if (running && root) Text("Se ele desligar, os aparelhos da casa ficam sem abrir sites até ele voltar ou você tirar o DNS do roteador.", color = Muted)
                    if (asleep) OutlinedButton(onClick = { stayAwake(ctx) }, modifier = Modifier.fillMaxWidth()) { Text("Não deixar o Android dormir") }
                }
            }
        }
        // Mantém a hora e a bateria legíveis enquanto a tela rola.
        Box(Modifier.fillMaxWidth().height(strip).background(if (pastHero) Paper else background))
    }
}

@Composable
private fun Big(text: String) {
    SelectionContainer {
        Text(
            text, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Paper).padding(vertical = 14.dp),
        )
    }
}

private fun share(c: Context, text: String) = runCatching {
    c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Enviar o endereço"))
}

@SuppressLint("BatteryLife") // o app não vai para a Play Store, e o modo casa precisa ficar acordado
private fun stayAwake(c: Context) = runCatching {
    c.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}")))
}
