package com.olitt.bloqueio.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.olitt.bloqueio.R
import com.olitt.bloqueio.data.Filter
import com.olitt.bloqueio.data.Prefs
import com.olitt.bloqueio.vpn.BlockService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
private fun Header(title: String, text: String, onBack: () -> Unit) {
    Row(Modifier.padding(start = 4.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)) {
        IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), contentDescription = "Voltar") }
        Column(Modifier.padding(top = 4.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Text(text, color = Muted)
        }
    }
}

private data class App(val pkg: String, val name: String)

private fun installed(c: Context): List<App> {
    val pm = c.packageManager
    return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.packageName }
        .distinct()
        .filter { it != c.packageName }
        .mapNotNull { p -> runCatching { App(p, pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString()) }.getOrNull() }
}

@Composable
fun AppsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var free by remember { mutableStateOf(Prefs.freeApps(ctx)) }
    val before = remember { Prefs.freeApps(ctx) }
    var apps by remember { mutableStateOf<List<App>?>(null) }
    var search by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        // Os já liberados primeiro.
        apps = withContext(Dispatchers.IO) { installed(ctx).sortedWith(compareBy({ it.pkg !in before }, { it.name.lowercase() })) }
    }
    // Troca a VPN uma vez só, ao sair da tela.
    DisposableEffect(Unit) { onDispose { if (Prefs.freeApps(ctx) != before) BlockService.restart(ctx) } }

    fun toggle(pkg: String) {
        free = if (pkg in free) free - pkg else free + pkg
        Prefs.setFreeApps(ctx, free)
    }

    Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {
        Header("Apps liberados", "Os ligados aqui ficam fora do filtro e voltam a mostrar anúncio.", onBack)
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Procurar app") },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        )
        val list = apps
        if (list == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            LazyColumn {
                items(list.filter { it.name.contains(search.trim(), ignoreCase = true) }, key = { it.pkg }) { app ->
                    Row(
                        Modifier.fillMaxWidth().clickable { toggle(app.pkg) }.padding(horizontal = 20.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        AppIcon(app.pkg)
                        Text(app.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Switch(
                            checked = app.pkg in free,
                            onCheckedChange = { toggle(app.pkg) },
                            colors = SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Color.White),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppIcon(pkg: String) {
    val ctx = LocalContext.current
    val icon by produceState<Bitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) { runCatching { ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96) }.getOrNull() }
    }
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(if (icon == null) Mist else Color.Transparent)) {
        icon?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize()) }
    }
}

@Composable
fun RulesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(Prefs.allowed(ctx).sorted()) }
    var denied by remember { mutableStateOf(Prefs.denied(ctx).sorted()) }

    Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {
        Header("Suas regras", "Valem para o endereço e tudo que fica dentro dele.", onBack)
        if (allowed.isEmpty() && denied.isEmpty()) {
            Text("Nenhuma regra ainda. Toque em um endereço na Atividade para liberar ou barrar.", modifier = Modifier.padding(20.dp))
        }
        LazyColumn {
            items(allowed.map { it to true } + denied.map { it to false }, key = { it.first }) { (domain, allow) ->
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(domain, style = MaterialTheme.typography.titleMedium)
                        Text(if (allow) "Liberado" else "Barrado", color = Muted)
                    }
                    TextButton(onClick = {
                        Prefs.setRule(ctx, domain, null)
                        Filter.reload(ctx)
                        BlockService.restart(ctx)
                        allowed = Prefs.allowed(ctx).sorted()
                        denied = Prefs.denied(ctx).sorted()
                    }) { Text("Tirar") }
                }
            }
        }
    }
}
