package com.olitt.bloqueio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun WelcomeScreen(onStart: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Coral).safeDrawingPadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BlockMark(1f, Modifier.padding(top = 12.dp, bottom = 8.dp).size(140.dp))
            Text("Anúncio aqui\nnão entra.", style = MaterialTheme.typography.displaySmall, color = Color.White)
            Text(
                "O Olitt Bloqueio barra a maior parte da propaganda em sites, jogos e apps, no Wi-Fi e no 4G ou 5G.",
                style = MaterialTheme.typography.bodyLarge,
                color = Navy,
            )
            Spacer(Modifier.height(4.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color.White).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Point("Vai aparecer um aviso de VPN", "É assim que o Android deixa filtrar. O filtro roda no seu celular, e nós não vemos o que você acessa.")
                Point("O que ele não barra", "YouTube, Instagram, Facebook e TikTok misturam os anúncios com o conteúdo. Neles, eles continuam.")
            }
        }
        Button(onClick = onStart, modifier = Modifier.fillMaxWidth().padding(24.dp).height(60.dp)) {
            Text("Ligar a proteção", style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun Point(title: String, text: String) {
    Row {
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = Muted)
        }
    }
}
