package com.olitt.bloqueio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olitt.bloqueio.R
import com.olitt.bloqueio.data.Event
import com.olitt.bloqueio.data.Filter
import com.olitt.bloqueio.data.Owners
import com.olitt.bloqueio.data.Prefs
import com.olitt.bloqueio.data.Stats
import com.olitt.bloqueio.vpn.BlockService
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen() {
    val ctx = LocalContext.current
    var all by remember { mutableStateOf(Stats.get(ctx).recent()) }
    var onlyBlocked by remember { mutableStateOf(true) }
    var open by remember { mutableStateOf<Event?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            all = Stats.get(ctx).recent()
        }
    }
    val shown = remember(all, onlyBlocked) { if (onlyBlocked) all.filter { it.why != null } else all }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
            Text("Atividade", style = MaterialTheme.typography.headlineLarge)
            Text("Só neste celular. Some quando a proteção reinicia.", color = Muted)
            Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = onlyBlocked, onClick = { onlyBlocked = true }, label = { Text("Barrados") })
                FilterChip(selected = !onlyBlocked, onClick = { onlyBlocked = false }, label = { Text("Tudo") })
            }
        }
        if (shown.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            ) {
                BlockMark(1f, Modifier.size(96.dp), ring = MistHigh, background = Paper)
                Text("Nada por enquanto", style = MaterialTheme.typography.titleLarge)
                Text("Use o celular normalmente. O que for barrado aparece aqui na hora.", color = Muted, textAlign = TextAlign.Center)
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                items(shown, key = { it.id }) { e -> EventRow(e) { open = e } }
            }
        }
    }

    open?.let { e ->
        ModalBottomSheet(onDismissRequest = { open = null }, containerColor = Paper) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(e.domain, style = MaterialTheme.typography.headlineSmall)
                Text(
                    listOfNotNull(e.why?.label ?: "Passou pelo filtro", "de ${Owners.of(e.domain)}", e.app?.let { "pedido por $it" }).joinToString(", "),
                    color = Muted,
                )
                val allow = e.why != null
                Button(
                    onClick = {
                        Prefs.setRule(ctx, e.domain, allow)
                        Filter.reload(ctx)
                        BlockService.restart(ctx) // esquece respostas guardadas
                        open = null
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                ) { Text(if (allow) "Liberar este endereço" else "Barrar este endereço") }
                OutlinedButton(onClick = { open = null }, modifier = Modifier.fillMaxWidth().height(54.dp)) { Text("Deixar como está") }
                Text(
                    if (allow) "Use quando um site ou app parar de funcionar direito." else "Se algo parar de funcionar, libere de novo em Ajustes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                )
            }
        }
    }
}

@Composable
private fun EventRow(e: Event, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(if (e.why != null) Coral else Mist),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(if (e.why != null) R.drawable.ic_block else R.drawable.ic_check),
                contentDescription = if (e.why != null) "Barrado" else "Passou",
                tint = Navy,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(e.domain, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(Owners.of(e.domain).takeIf { it != e.domain }, e.app).joinToString(", ").ifEmpty { "Sistema" },
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(BlockService.clock(e.time), style = MaterialTheme.typography.labelSmall, color = Muted)
            if (e.count > 1) Text("${e.count} vezes", style = MaterialTheme.typography.labelSmall, color = Muted)
        }
    }
}
