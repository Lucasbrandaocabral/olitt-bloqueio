package com.olitt.bloqueio.home

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.olitt.bloqueio.MainActivity
import com.olitt.bloqueio.R
import com.olitt.bloqueio.data.Filter
import com.olitt.bloqueio.data.Kind
import com.olitt.bloqueio.data.Prefs
import com.olitt.bloqueio.data.Stats
import com.olitt.bloqueio.data.Why
import com.olitt.bloqueio.dns.Resolver
import kotlinx.coroutines.flow.MutableStateFlow
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class Device(val ip: String, val name: String?, val total: Int, val blocked: Int, val last: Long) {
    val label get() = (name ?: "Aparelho") + " ." + ip.substringAfterLast('.')
}

/** Modo casa: mantém o filtro no ar para os outros aparelhos do Wi-Fi. */
class HomeService : Service() {
    private var server: HouseServer? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var wifi: WifiManager.WifiLock? = null
    private var awake: PowerManager.WakeLock? = null
    @Volatile private var lan: LinkAddress? = null
    @Volatile private var upstream: List<InetAddress> = FALLBACK
    private var redirected: String? = null
    private lateinit var cm: ConnectivityManager
    /** Tudo que mexe em rede ou root acontece aqui, um de cada vez. */
    private val worker = Executors.newSingleThreadExecutor()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        cm = getSystemService(ConnectivityManager::class.java)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        when (intent?.action) {
            STOP -> {
                Prefs.setHome(this, false)
                running.value = false
                worker.execute { shutdown() }
                return START_NOT_STICKY
            }
            ROOT -> worker.execute { useRoot() }
            else -> worker.execute { open() }
        }
        return START_STICKY
    }

    private fun open() {
        if (server != null) return
        try {
            Filter.reload(this)
            val resolver = Resolver({ upstream }, { Filter.check(it) }, { Prefs.kindOn(this, Kind.ADULT) }, { Filter.version })
            server = HouseServer(resolver, ::isNear, { lan?.address }, ::count).also { it.start() }
            stayAwake()
            watch()
            Prefs.setHome(this, true)
            problem.value = null
            running.value = true
            look()
            // Primeira vez num aparelho com root: já tenta o jeito que pega a casa toda.
            if (Root.likely() && !Prefs.homeRoot(this)) useRoot()
        } catch (e: Exception) {
            Log.e("OlittBloqueio", "modo casa não ligou", e)
            problem.value = "Não deu para ligar. Outro app pode estar usando a mesma porta."
            running.value = false
            shutdown()
        }
    }

    private fun useRoot() {
        val ip = lan?.address?.hostAddress ?: return
        rootBusy.value = true
        val ok = Root.redirect(this, ip, HouseServer.DNS, true)
        rootBusy.value = false
        redirected = if (ok) ip else null
        Prefs.setHomeRoot(this, ok)
        root.value = ok
        if (!ok) problem.value = if (Root.likely()) "O root não foi liberado. Abra o Magisk, permita o Olitt Bloqueio e tente de novo." else null
        else problem.value = null
    }

    /** Descobre o endereço no Wi-Fi e o DNS da rede. */
    private fun look() {
        val props = cm.allNetworks.mapNotNull { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@mapNotNull null
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return@mapNotNull null
            cm.getLinkProperties(n)
        }
        val found = props.firstNotNullOfOrNull { p -> p.linkAddresses.firstOrNull { it.address is Inet4Address }?.let { p to it } }
        lan = found?.second
        // O roteador pode apontar para este celular: perguntar a si mesmo não teria fim.
        val own = found?.first?.linkAddresses.orEmpty().map { it.address }
        upstream = (found?.first?.dnsServers.orEmpty().filter { it !in own && !it.isLinkLocalAddress }.take(2) + FALLBACK).distinct()
        val ip = lan?.address?.hostAddress
        address.value = ip
        server?.moved()
        if (ip != null && Prefs.homeRoot(this) && redirected != ip) useRoot()
    }

    private fun watch() {
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = again()
            override fun onLost(network: Network) = again()
            private fun again() { runCatching { worker.execute { if (server != null) look() } } }
        }
        cm.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), cb)
        callback = cb
    }

    /** Mesma rede deste celular (ou ele próprio). Quem vem de fora não é atendido. */
    private fun isNear(peer: InetAddress): Boolean {
        if (peer.isLoopbackAddress) return true
        val mine = lan ?: return false
        val a = mine.address.address
        val b = peer.address
        if (a.size != b.size) return false
        var bits = mine.prefixLength
        for (i in a.indices) {
            if (bits <= 0) return true
            val mask = if (bits >= 8) 0xFF else (0xFF shl (8 - bits)) and 0xFF
            if ((a[i].toInt() xor b[i].toInt()) and mask != 0) return false
            bits -= 8
        }
        return true
    }

    private fun count(peer: InetAddress, agent: String?, domain: String, why: Why?) {
        val ip = peer.hostAddress ?: return
        val d = devices.compute(ip) { _, old ->
            Device(ip, HouseServer.kind(agent) ?: old?.name, (old?.total ?: 0) + 1, (old?.blocked ?: 0) + if (why != null) 1 else 0, System.currentTimeMillis())
        }!!
        Stats.get(this).add(domain, why, d.label)
    }

    @Suppress("DEPRECATION")
    private fun stayAwake() {
        wifi = getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "olitt:casa").also { it.acquire() }
        awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "olitt:casa").also { it.acquire() }
    }

    private fun shutdown() {
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
        redirected?.let { Root.redirect(this, it, HouseServer.DNS, false) }
        redirected = null
        server?.stop()
        server = null
        runCatching { wifi?.release() }
        runCatching { awake?.release() }
        wifi = null
        awake = null
        root.value = false
        address.value = null
        devices.clear()
        runCatching { Stats.get(this).flush() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (server != null) worker.execute { running.value = false; shutdown() }
        worker.shutdown()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 77, Intent(this, HomeService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_house)
            .setColor(0xFFFF5A4F.toInt())
            .setContentTitle("Modo casa ligado")
            .setContentText("Filtrando os aparelhos do Wi-Fi. Deixe no carregador.")
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(0, "Desligar", stop)
            .build()
    }

    private fun startInForeground() {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Modo casa", NotificationManager.IMPORTANCE_LOW))
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, notification())
    }

    companion object {
        private const val CHANNEL = "casa"
        private const val ID = 3
        private const val START = "start"
        private const val STOP = "stop"
        private const val ROOT = "root"
        private val FALLBACK = listOf("1.1.1.1", "8.8.8.8").map { InetAddress.getByName(it) }

        val running = MutableStateFlow(false)
        val address = MutableStateFlow<String?>(null)
        val root = MutableStateFlow(false)
        val rootBusy = MutableStateFlow(false)
        val problem = MutableStateFlow<String?>(null)
        val devices = ConcurrentHashMap<String, Device>()

        private fun send(c: Context, a: String) =
            ContextCompat.startForegroundService(c, Intent(c, HomeService::class.java).setAction(a))

        fun start(c: Context) { send(c, START) }
        fun stop(c: Context) { if (running.value) send(c, STOP) else Prefs.setHome(c, false) }
        fun tryRoot(c: Context) { if (running.value) send(c, ROOT) }

        /** Aplica regras e opções novas também para a casa. */
        fun reload(c: Context) {
            if (running.value) Thread { Filter.reload(c.applicationContext) }.start()
        }
    }
}
