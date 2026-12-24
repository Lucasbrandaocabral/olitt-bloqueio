package com.olitt.bloqueio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.olitt.bloqueio.R
import com.olitt.bloqueio.data.Filter
import com.olitt.bloqueio.data.Kind
import com.olitt.bloqueio.data.ListWorker
import com.olitt.bloqueio.data.Prefs
import com.olitt.bloqueio.data.Stats
import com.olitt.bloqueio.vpn.BlockService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(onApps: () -> Unit, onRules: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var kinds by remember { mutableStateOf(Kind.entries.filter { Prefs.kindOn(ctx, it) }.toSet()) }
    var listsAt by remember { mutableLongStateOf(Prefs.listsAt(ctx)) }
    var size by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        size = withContext(Dispatchers.IO) { Filter.reload(ctx); Filter.size() }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Ajustes", style = MaterialTheme.typography.headlineLarge)

        InfoCard {
            Text("O que barrar", style = MaterialTheme.typography.titleLarge)
            Kind.entries.forEach { k ->
                val icon = when (k) {
                    Kind.ADS -> R.drawable.ic_block
                    Kind.BETS -> R.drawable.ic_bets
                    Kind.ADULT -> R.drawable.ic_adult
                }
                Line(icon, k.title, k.text) {
                    Switch(
                        checked = k in kinds,
                        onCheckedChange = { on ->
                            kinds = if (on) kinds + k else kinds - k
                            Prefs.setKind(ctx, k, on)
                            scope.launch {
                                size = withContext(Dispatchers.IO) { Filter.reload(ctx); Filter.size() }
                                BlockService.restart(ctx)
                            }
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Color.White),
                    )
                }
            }
        }

        InfoCard {
            Text("Quando algo não funcionar", style = MaterialTheme.typography.titleLarge)
            val apps = Prefs.freeApps(ctx).size
            Line(R.drawable.ic_apps, "Apps liberados", if (apps == 0) "Para apps que reclamam de VPN, como alguns bancos" else if (apps == 1) "1 app fora do filtro" else "$apps apps fora do filtro", onApps)
            val rules = Prefs.allowed(ctx).size + Prefs.denied(ctx).size
            Line(R.drawable.ic_link, "Suas regras", if (rules == 0) "Endereços que você liberar ou barrar na Atividade" else if (rules == 1) "1 endereço" else "$rules endereços", onRules)
        }

        InfoCard {
            Text("Listas", style = MaterialTheme.typography.titleLarge)
            Text("${NumberFormat.getIntegerInstance(Locale("pt", "BR")).format(size)} endereços na mira agora", style = MaterialTheme.typography.titleSmall)
            Text(
                if (listsAt == 0L) "Usando as que vieram com o app. Elas se atualizam sozinhas."
                else "Atualizadas em ${DateFormat.getDateInstance(DateFormat.LONG, Locale("pt", "BR")).format(Date(listsAt))}",
                color = Muted,
            )
            message?.let { Text(it, color = Muted) }
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        val ok = ListWorker.update(ctx)
                        size = Filter.size()
                        listsAt = Prefs.listsAt(ctx)
                        message = if (ok) "Listas novas em uso." else "Não consegui baixar agora. As atuais continuam valendo."
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) "Baixando..." else "Atualizar listas agora") }
        }

        UpdateCard()

        TextButton(onClick = { scope.launch(Dispatchers.IO) { Stats.get(ctx).clear() }; message = null }) { Text("Zerar os números") }
        Text(
            "Listas: StevenBlack/hosts, AdAway (CC BY 3.0), Tiuxo (CC BY 4.0), anudeepND, AdGuard CNAME, Sinfonietta e outras. Fonte Gabarito (OFL).",
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
        )
    }
}

@Composable
private fun Line(icon: Int, title: String, text: String, onClick: (() -> Unit)? = null, end: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Paper), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, tint = Navy)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = Muted)
        }
        end?.invoke()
    }
}
