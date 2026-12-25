package com.olitt.bloqueio.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olitt.bloqueio.R
import com.olitt.bloqueio.data.Day
import com.olitt.bloqueio.data.Stats
import com.olitt.bloqueio.data.Top
import com.olitt.bloqueio.vpn.BlockService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.format.TextStyle
import java.util.Locale

private val ptBR = Locale("pt", "BR")
private fun number(n: Int): String = NumberFormat.getIntegerInstance(ptBR).format(n)

private class Numbers(val week: List<Day>, val owners: List<Top>, val apps: List<Top>)

@Composable
fun HomeScreen(onTurnOn: () -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val running by BlockService.running.collectAsState()
    val problem by BlockService.problem.collectAsState()
    val pausedUntil by BlockService.pausedUntil.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var numbers by remember { mutableStateOf<Numbers?>(null) }
    var privateDns by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            privateDns = BlockService.privateDnsHost(ctx)
            numbers = withContext(Dispatchers.IO) {
                val s = Stats.get(ctx)
                runCatching { Numbers(s.week(), s.top("dono"), s.top("app")) }.getOrNull() ?: numbers
            }
            delay(1_500)
        }
    }

    val paused = running && pausedUntil > now
    val on = running && !paused
    val background by animateColorAsState(if (on) Coral else if (paused) Sun else MistHigh, tween(350), label = "fundo")
    val bar by animateFloatAsState(if (on) 1f else 0f, tween(350), label = "barra")
    val ink = if (on) Color.White else Navy
    val today = numbers?.week?.lastOrNull()

    val scroll = rememberScrollState()
    var heroHeight by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val strip = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val pastHero by remember { derivedStateOf { scroll.value > heroHeight - 80 } }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
        Column(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { heroHeight = it.height }
                .clip(RoundedCornerShape(bottomStart = 40.dp, bottomEnd = 40.dp))
                .background(background)
                .statusBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BlockMark(
                on = bar,
                ring = Color.White,
                background = background,
                sun = if (on) Sun else if (paused) Coral else Color(0xFFB9BCDF),
                modifier = Modifier
                    .size(230.dp)
                    .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Switch) {
                        when {
                            paused -> BlockService.pause(ctx, 0)
                            running -> BlockService.stop(ctx)
                            else -> onTurnOn()
                        }
                    }
                    .semantics {
                        contentDescription = "Proteção"
                        stateDescription = if (on) "ligada" else if (paused) "pausada" else "desligada"
                    },
            )
            Text(
                when {
                    paused -> "Pausado"
                    !running -> "Desligado"
                    today == null -> "Protegido"
                    else -> number(today.blocked)
                },
                style = MaterialTheme.typography.displaySmall,
                color = ink,
                modifier = Modifier.padding(top = 10.dp),
            )
            Text(
                when {
                    paused -> "Volta sozinho às ${BlockService.clock(pausedUntil)}"
                    !running -> problem ?: "Toque no O para barrar os anúncios"
                    today?.blocked == 1 -> "barrado hoje"
                    else -> "barrados hoje"
                },
                style = MaterialTheme.typography.titleMedium,
                color = Navy,
                textAlign = TextAlign.Center,
            )
            Box(Modifier.padding(top = 16.dp)) {
                if (!running) {
                    Button(onClick = onTurnOn, modifier = Modifier.height(54.dp)) { Text("Ligar a proteção") }
                } else if (paused) {
                    Button(onClick = { BlockService.pause(ctx, 0) }, modifier = Modifier.height(54.dp)) { Text("Voltar agora") }
                } else {
                    PauseButton()
                }
            }
        }

        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            privateDns?.let { host ->
                InfoCard {
                    Text("O DNS privado está passando por fora", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Seu Android usa \"$host\" direto, então o filtro não vê nada. Nas configurações do celular, procure DNS privado e escolha Automático.",
                        color = Muted,
                    )
                }
            }
            val n = numbers
            if (n != null && n.week.any { it.total > 0 }) {
                WeekCard(n.week)
                if (n.owners.isNotEmpty()) TopCard("Quem mais tentou", "Donos dos anúncios barrados na semana", n.owners)
                if (n.apps.isNotEmpty()) TopCard("De onde vieram", "Apps e aparelhos que mais chamaram anúncio", n.apps)
            } else {
                InfoCard {
                    Text("Os números aparecem aqui", style = MaterialTheme.typography.titleMedium)
                    Text("Abra um site ou um jogo com a proteção ligada e volte para ver o que foi barrado.", color = Muted)
                }
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Sun).clickable(onClick = onSettings).padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(painterResource(R.drawable.ic_bets), contentDescription = null, tint = Navy, modifier = Modifier.size(30.dp))
                Column(Modifier.weight(1f)) {
                    Text("Dá para barrar bets também", style = MaterialTheme.typography.titleMedium)
                    Text("E conteúdo adulto. Ligue em Ajustes.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
    // Mantém a hora e a bateria legíveis enquanto a tela rola.
    Box(Modifier.fillMaxWidth().height(strip).background(if (pastHero) Paper else background))
    }
}

@Composable
private fun PauseButton() {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Navy).clickable(role = Role.Button) { open = true }
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource(R.drawable.ic_pause), contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Text("Pausar", style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
    DropdownMenu(open, onDismissRequest = { open = false }, containerColor = Paper) {
        listOf(5 to "5 minutos", 30 to "30 minutos", 120 to "2 horas").forEach { (m, label) ->
            DropdownMenuItem(
                text = { Text(label, style = MaterialTheme.typography.titleMedium) },
                onClick = { open = false; BlockService.pause(ctx, m) },
            )
        }
    }
}

@Composable
private fun WeekCard(week: List<Day>) {
    val blocked = week.sumOf { it.blocked }
    val total = week.sumOf { it.total }
    val top = week.maxOf { it.blocked }.coerceAtLeast(1)
    InfoCard {
        Text("${number(blocked)} na semana", style = MaterialTheme.typography.titleLarge)
        Text("De cada 100 pedidos à internet, ${if (total == 0) 0 else blocked * 100 / total} foram barrados.", color = Muted)
        Row(
            Modifier.fillMaxWidth().height(132.dp).padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            week.forEachIndexed { i, d ->
                val isToday = i == week.lastIndex
                val name = if (isToday) "Hoje" else d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, ptBR).trimEnd('.')
                Column(
                    Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants = true) { contentDescription = "$name: ${d.blocked} barrados" },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        Box(
                            Modifier.fillMaxWidth().fillMaxHeight((d.blocked.toFloat() / top).coerceAtLeast(0.05f))
                                .clip(RoundedCornerShape(8.dp)).background(if (d.blocked == 0) MistHigh else if (isToday) Coral else Navy)
                        )
                    }
                    Text(name, style = MaterialTheme.typography.labelSmall, color = if (isToday) Navy else Muted, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun TopCard(title: String, text: String, list: List<Top>) {
    InfoCard {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(text, color = Muted)
        val max = list.first().count
        list.forEach { t ->
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row {
                    Text(t.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(number(t.count), style = MaterialTheme.typography.titleSmall)
                }
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(MistHigh)) {
                    Box(Modifier.fillMaxWidth((t.count.toFloat() / max).coerceAtLeast(0.03f)).fillMaxHeight().clip(RoundedCornerShape(50)).background(Coral))
                }
            }
        }
    }
}
