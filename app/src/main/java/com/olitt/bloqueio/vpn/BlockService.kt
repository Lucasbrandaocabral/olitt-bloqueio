package com.olitt.bloqueio.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.TileService
import android.system.OsConstants
import android.util.Log
import android.util.LruCache
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.olitt.bloqueio.MainActivity
import com.olitt.bloqueio.R
import com.olitt.bloqueio.data.Filter
import com.olitt.bloqueio.data.Kind
import com.olitt.bloqueio.data.Prefs
import com.olitt.bloqueio.data.Stats
import com.olitt.bloqueio.dns.Query
import com.olitt.bloqueio.dns.Resolver
import com.olitt.bloqueio.home.HomeService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.InetAddress
import java.net.InetSocketAddress
import java.text.DateFormat
import java.util.Date

/** Mantém a VPN local que filtra os endereços. Nada é enviado para servidores da Olitt. */
class BlockService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var engine: DnsEngine? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var servers: List<InetAddress> = emptyList()
    private val appNames = LruCache<Int, String>(100)
    private var dns = DNS_B
    private lateinit var cm: ConnectivityManager

    override fun onCreate() {
        super.onCreate()
        cm = getSystemService(ConnectivityManager::class.java)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        when (intent?.action) {
            STOP -> {
                Prefs.setEnabled(this, false)
                shutdown()
                return START_NOT_STICKY
            }
            PAUSE -> {
                pause(this, 10)
                return START_STICKY
            }
            RESUME -> {
                pause(this, 0)
                return START_STICKY
            }
        }
        // Também chega aqui quando o Android religa sozinho ou com "VPN sempre ativa".
        if (engine == null || intent?.action == RESTART) scope.launch { open() }
        return START_STICKY
    }

    @Synchronized
    private fun open() {
        try {
            Filter.reload(this)
            if (networkCallback == null) watchNetwork()
            // O Android guarda respostas de DNS por rede, e reaproveita a rede se a VPN nova for
            // igual à antiga. Mudar a lista de apps de fora (aqui, repetindo este) o obriga a criar
            // outra, com a memória vazia: a mudança (regra, bets, pausa) vale na hora.
            dns = if (dns == DNS_A) DNS_B else DNS_A
            val builder = Builder()
                .setSession("Olitt Bloqueio")
                .addAddress(LOCAL, 32)
                .addDnsServer(dns)
                .addRoute(dns, 32)
                .allowFamily(OsConstants.AF_INET)
                .allowFamily(OsConstants.AF_INET6)
                .setMtu(DnsEngine.MTU)
                .setBlocking(true)
                .setMetered(false)
                .setConfigureIntent(openApp())
            val outside = Prefs.freeApps(this).toList() + packageName + if (dns == DNS_A) listOf(packageName) else emptyList()
            for (app in outside) runCatching { builder.addDisallowedApplication(app) }
            val tun = builder.establish() ?: throw IllegalStateException("sem permissão de VPN")
            // A nova já está de pé quando a antiga fecha: a internet não cai na troca.
            val old = engine
            engine = DnsEngine(tun, Resolver({ servers }, { d -> if (paused()) null else Filter.check(d) }, { !paused() && Prefs.kindOn(this, Kind.ADULT) }), ::appOf) { d, why, app ->
                Stats.get(this).add(d, why, app)
            }.also { it.start() }
            old?.stop()
            Prefs.setEnabled(this, true)
            problem.value = null
            running.value = true
            getSystemService(NotificationManager::class.java).cancel(2)
            if (old == null) scope.launch { housekeeping() }
        } catch (e: Exception) {
            Log.e("OlittBloqueio", "não ligou", e)
            problem.value = "O Android não deixou ligar a proteção. Tente de novo."
            shutdown()
        }
        refreshTile(this)
    }

    /** Salva os números e atualiza a notificação de tempos em tempos. */
    private suspend fun housekeeping() {
        var last = ""
        while (scope.isActive) {
            delay(5_000)
            val until = Prefs.pausedUntil(this)
            if (until != 0L && until <= System.currentTimeMillis()) pause(this, 0)
            val today = runCatching { Stats.get(this).week().last().blocked }.getOrDefault(0)
            val text = "$today/$until"
            if (text != last && running.value) {
                last = text
                getSystemService(NotificationManager::class.java).notify(ID, notification(today))
            }
        }
    }

    private fun paused() = Prefs.pausedUntil(this) > System.currentTimeMillis()

    private fun watchNetwork() {
        fun use(lp: LinkProperties?) {
            // No modo casa o roteador pode apontar para este celular: perguntar a si mesmo não teria fim.
            val own = lp?.linkAddresses.orEmpty().map { it.address }
            val found = lp?.dnsServers.orEmpty().filter { it.hostAddress != DNS_A && it.hostAddress != DNS_B && it !in own }
            val next = (found.take(3) + FALLBACK).distinct()
            if (next != servers) {
                servers = next
                engine?.clearCache()
            }
        }
        use(cm.getLinkProperties(cm.activeNetwork))
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = use(linkProperties)
        }
        // Este app fica fora da própria VPN, então a rede padrão dele é a de verdade.
        cm.registerDefaultNetworkCallback(cb)
        networkCallback = cb
    }

    private fun appOf(q: Query): String? {
        return runCatching {
            val uid = cm.getConnectionOwnerUid(
                OsConstants.IPPROTO_UDP,
                InetSocketAddress(InetAddress.getByAddress(q.source), q.sourcePort),
                InetSocketAddress(InetAddress.getByAddress(q.target), 53),
            )
            if (uid < 10_000) return null // o próprio Android
            appNames.get(uid)?.let { return it }
            val pkg = packageManager.getPackagesForUid(uid)?.firstOrNull() ?: return null
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString().also { appNames.put(uid, it) }
        }.getOrNull()
    }

    private fun shutdown() {
        running.value = false
        networkCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        networkCallback = null
        engine?.stop()
        engine = null
        runCatching { Stats.get(this).flush() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        refreshTile(this)
    }

    /** Outra VPN tomou o lugar ou a pessoa desligou nas configurações. */
    override fun onRevoke() {
        Prefs.setEnabled(this, false)
        problem.value = "Outra VPN foi ligada, e o Android só aceita uma por vez."
        shutdown()
    }

    override fun onDestroy() {
        scope.cancel()
        if (engine != null) shutdown()
        super.onDestroy()
    }

    private fun openApp() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun action(a: String) =
        PendingIntent.getService(this, a.hashCode(), Intent(this, BlockService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)

    private fun notification(today: Int?): Notification {
        val until = Prefs.pausedUntil(this)
        val isPaused = until > System.currentTimeMillis()
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_block)
            .setColor(0xFFFF5A4F.toInt())
            .setContentTitle(if (isPaused) "Pausado até ${clock(until)}" else "Proteção ligada")
            .setContentText(if (today == null) "Barrando anúncios" else if (today == 1) "1 barrado hoje" else "$today barrados hoje")
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(0, if (isPaused) "Voltar agora" else "Pausar 10 min", action(if (isPaused) RESUME else PAUSE))
            .addAction(0, "Desligar", action(STOP))
            .build()
    }

    private fun startInForeground() {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Proteção", NotificationManager.IMPORTANCE_LOW))
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, notification(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, notification(null))
    }

    companion object {
        private const val CHANNEL = "protecao"
        private const val ID = 1
        private const val LOCAL = "10.111.222.1"
        private const val DNS_A = "10.111.222.2"
        private const val DNS_B = "10.111.222.3"
        private val FALLBACK = listOf("1.1.1.1", "8.8.8.8").map { InetAddress.getByName(it) }
        private const val START = "start"
        private const val STOP = "stop"
        private const val RESTART = "restart"
        private const val PAUSE = "pause"
        private const val RESUME = "resume"

        val running = MutableStateFlow(false)
        val problem = MutableStateFlow<String?>(null)
        val pausedUntil = MutableStateFlow(0L)

        private fun send(c: Context, a: String) =
            ContextCompat.startForegroundService(c, Intent(c, BlockService::class.java).setAction(a))

        /** Só chame depois que [VpnService.prepare] devolver null. */
        fun start(c: Context) {
            pause(c, 0)
            send(c, START)
        }

        fun stop(c: Context) {
            if (running.value) send(c, STOP) else Prefs.setEnabled(c, false)
        }

        /** Aplica a lista de apps liberados. */
        fun restart(c: Context) {
            if (running.value) send(c, RESTART)
            HomeService.reload(c)
        }

        fun pause(c: Context, minutes: Int) {
            val until = if (minutes == 0) 0L else System.currentTimeMillis() + minutes * 60_000L
            Prefs.setPausedUntil(c, until)
            pausedUntil.value = until
            restart(c)
            refreshTile(c)
        }

        /** Avisa quando a proteção não conseguiu voltar sozinha, para ninguém achar que está protegido. */
        fun tellOff(c: Context) {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("avisos", "Avisos", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            nm.notify(2, NotificationCompat.Builder(c, "avisos")
                .setSmallIcon(R.drawable.ic_block)
                .setColor(0xFFFF5A4F.toInt())
                .setContentTitle("A proteção está desligada")
                .setContentText("Ela não voltou sozinha. Toque para ligar de novo.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build())
        }

        fun clock(t: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(t))

        /** "DNS privado" com servidor fixo passa por fora do filtro. */
        fun privateDnsHost(c: Context): String? = runCatching {
            val cr = c.contentResolver
            if (Settings.Global.getString(cr, "private_dns_mode") == "hostname") Settings.Global.getString(cr, "private_dns_specifier") else null
        }.getOrNull()

        fun refreshTile(c: Context) {
            runCatching { TileService.requestListeningState(c, ComponentName(c, BlockTile::class.java)) }
        }
    }
}
