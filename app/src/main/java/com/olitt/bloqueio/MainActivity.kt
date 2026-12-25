package com.olitt.bloqueio

import android.Manifest
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.olitt.bloqueio.data.ListWorker
import com.olitt.bloqueio.data.Prefs
import com.olitt.bloqueio.ui.ActivityScreen
import com.olitt.bloqueio.ui.AppsScreen
import com.olitt.bloqueio.home.HomeService
import com.olitt.bloqueio.ui.HomeScreen
import com.olitt.bloqueio.ui.HouseScreen
import com.olitt.bloqueio.ui.NavItem
import com.olitt.bloqueio.ui.OlittNavBar
import com.olitt.bloqueio.ui.OlittTheme
import com.olitt.bloqueio.ui.Paper
import com.olitt.bloqueio.ui.RulesScreen
import com.olitt.bloqueio.ui.SettingsScreen
import com.olitt.bloqueio.ui.WelcomeScreen
import com.olitt.bloqueio.update.UpdateWorker
import com.olitt.bloqueio.vpn.BlockService

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = android.graphics.Color.TRANSPARENT
        val light = SystemBarStyle.light(clear, clear)
        enableEdgeToEdge(statusBarStyle = light, navigationBarStyle = light)
        UpdateWorker.schedule(this)
        ListWorker.schedule(this)
        BlockService.pausedUntil.value = Prefs.pausedUntil(this)
        // Se o Android tiver fechado a proteção, volta ao abrir o app.
        if (Prefs.enabled(this) && !BlockService.running.value && VpnService.prepare(this) == null) BlockService.start(this)
        if (Prefs.home(this) && !HomeService.running.value) HomeService.start(this)
        setContent { OlittTheme { App() } }
    }
}

private val tabs = listOf(
    NavItem("Início", R.drawable.ic_block),
    NavItem("Atividade", R.drawable.ic_activity),
    NavItem("Casa", R.drawable.ic_house),
    NavItem("Ajustes", R.drawable.ic_tune),
)

@Composable
private fun App() {
    val ctx = LocalContext.current
    var welcomed by remember { mutableStateOf(Prefs.welcomed(ctx)) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var inner by rememberSaveable { mutableStateOf<String?>(null) }

    val askVpn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (VpnService.prepare(ctx) == null) BlockService.start(ctx)
        else BlockService.problem.value = "Sem a permissão de VPN, a proteção não liga. Toque para tentar de novo."
    }
    fun turnOnNow() {
        val permission = VpnService.prepare(ctx)
        if (permission != null) askVpn.launch(permission) else BlockService.start(ctx)
    }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { turnOnNow() }
    fun turnOn() {
        BlockService.problem.value = null
        if (Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) else turnOnNow()
    }

    val askNotifyHome = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { HomeService.start(ctx) }
    fun houseOn() {
        if (Build.VERSION.SDK_INT >= 33) askNotifyHome.launch(Manifest.permission.POST_NOTIFICATIONS) else HomeService.start(ctx)
    }

    if (!welcomed) {
        WelcomeScreen {
            Prefs.setWelcomed(ctx)
            welcomed = true
            turnOn()
        }
        return
    }

    BackHandler(enabled = inner != null || tab != 0) { if (inner != null) inner = null else tab = 0 }
    when (inner) {
        "apps" -> return AppsScreen { inner = null }
        "regras" -> return RulesScreen { inner = null }
    }
    Scaffold(containerColor = Paper, bottomBar = { OlittNavBar(tabs, tab) { tab = it } }) { padding ->
        Box(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding())) {
            when (tab) {
                0 -> HomeScreen(onTurnOn = { turnOn() }, onSettings = { tab = 3 })
                1 -> ActivityScreen()
                2 -> HouseScreen(onTurnOn = { houseOn() })
                else -> SettingsScreen(onApps = { inner = "apps" }, onRules = { inner = "regras" })
            }
        }
    }
}
