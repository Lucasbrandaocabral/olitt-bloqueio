package com.olitt.bloqueio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olitt.bloqueio.R

// Mesma família do Olitt Fotos. Lá quem manda é o azul; aqui é o coral, com botões em
// azul-noite para o texto ficar fácil de ler.
val Coral = Color(0xFFFF5A4F)
val Peach = Color(0xFFFFD9D3)
val Green = Color(0xFF14794A)
val Sun = Color(0xFFFFC629)
val Navy = Color(0xFF16123F)
val Paper = Color(0xFFFFFFFF)
val Mist = Color(0xFFF1F2FD)
val MistHigh = Color(0xFFE2E4FA)
val Muted = Color(0xFF625F85)

val Gabarito = FontFamily(
    Font(R.font.gabarito_regular, FontWeight.Normal),
    Font(R.font.gabarito_medium, FontWeight.Medium),
    Font(R.font.gabarito_bold, FontWeight.Bold),
    Font(R.font.gabarito_extrabold, FontWeight.ExtraBold),
)

private val colors = lightColorScheme(
    primary = Navy,
    onPrimary = Color.White,
    primaryContainer = MistHigh,
    onPrimaryContainer = Navy,
    secondary = Coral,
    onSecondary = Color.White,
    secondaryContainer = MistHigh,
    onSecondaryContainer = Navy,
    background = Paper,
    onBackground = Navy,
    surface = Paper,
    onSurface = Navy,
    surfaceVariant = MistHigh,
    onSurfaceVariant = Muted,
    surfaceContainerLowest = Paper,
    surfaceContainerLow = Mist,
    surfaceContainer = Mist,
    surfaceContainerHigh = Mist,
    surfaceContainerHighest = MistHigh,
    outline = Color(0xFF8E8CB4),
    outlineVariant = MistHigh,
    error = Color(0xFFC92A22),
)

private fun style(size: Int, line: Int, weight: FontWeight, tracking: Double = 0.0) = TextStyle(
    fontFamily = Gabarito, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking.sp,
)

private val type = Typography(
    displaySmall = style(44, 48, FontWeight.ExtraBold, -0.8),
    headlineLarge = style(34, 38, FontWeight.ExtraBold, -0.5),
    headlineMedium = style(30, 34, FontWeight.ExtraBold, -0.4),
    headlineSmall = style(24, 28, FontWeight.Bold),
    titleLarge = style(21, 26, FontWeight.Bold),
    titleMedium = style(17, 22, FontWeight.Bold),
    titleSmall = style(15, 20, FontWeight.Bold),
    bodyLarge = style(17, 24, FontWeight.Normal),
    bodyMedium = style(15, 21, FontWeight.Normal),
    bodySmall = style(13, 18, FontWeight.Normal),
    labelLarge = style(16, 20, FontWeight.Bold),
    labelMedium = style(13, 16, FontWeight.Medium),
    labelSmall = style(12, 15, FontWeight.Medium),
)

@Composable
fun OlittTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = type) {
        CompositionLocalProvider(LocalContentColor provides Navy, content = content)
    }
}

/**
 * O "O" de Olitt como botão: com [on] em 1, a barra atravessa o anel e nada passa;
 * em 0, o anel fica aberto e o sol sem cor.
 */
@Composable
fun BlockMark(on: Float, modifier: Modifier = Modifier, ring: Color = Color.White, background: Color = Coral, sun: Color = Sun) {
    Canvas(modifier) {
        val u = size.minDimension / 60f
        val center = Offset(28f * u, 32f * u)
        val mid = 22.75f * u
        drawCircle(ring, mid, center, style = Stroke(10.5f * u))
        if (on > 0f) {
            val from = Offset(center.x - 14f * u, center.y - 14f * u)
            drawLine(ring, from, Offset(from.x + 28f * u * on, from.y + 28f * u * on), 9.5f * u)
        }
        val dot = Offset(46f * u, 14f * u)
        drawCircle(background, 12f * u, dot)
        drawCircle(sun, 9f * u, dot)
    }
}

/** Tela com rolagem, título grande e espaçamento padrão. */
@Composable
fun Page(title: String, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.headlineLarge)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = Muted)
            }
            content()
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
fun InfoCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Mist).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

class NavItem(val label: String, val icon: Int)

/** Barra de abas: ícone em cima, nome embaixo; a atual fica coral. */
@Composable
fun OlittNavBar(items: List<NavItem>, current: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Paper).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEachIndexed { i, item ->
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (i == current) Coral else Paper)
                    .clickable(role = Role.Tab, onClickLabel = item.label) { onSelect(i) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(painterResource(item.icon), contentDescription = null, tint = Navy)
                Text(item.label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = Navy, maxLines = 1, softWrap = false)
            }
        }
    }
}
