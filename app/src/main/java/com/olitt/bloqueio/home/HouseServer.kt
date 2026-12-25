package com.olitt.bloqueio.home

import com.olitt.bloqueio.data.Why
import com.olitt.bloqueio.dns.Dns
import com.olitt.bloqueio.dns.Resolver
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Filtra os outros aparelhos da casa de dois jeitos: como proxy (o aparelho aponta para cá,
 * não precisa de root) e como DNS (o roteador aponta para cá, precisa de root para a porta 53).
 * O conteúdo passa fechado (HTTPS); daqui só dá para ver o endereço. Não depende do Android.
 */
class HouseServer(
    private val resolver: Resolver,
    /** Só atende quem está na mesma rede: fora dela isto seria um proxy aberto. */
    private val allow: (InetAddress) -> Boolean,
    /** Endereço deste celular no Wi-Fi. */
    private val me: () -> InetAddress?,
    private val report: (InetAddress, String?, String, Why?) -> Unit,
    proxyPort: Int = PROXY,
    dnsPort: Int = DNS,
) {
    private val web = ServerSocketChannel.open().apply {
        socket().reuseAddress = true
        socket().bind(InetSocketAddress(proxyPort), 128)
    }
    private val tcp = ServerSocket()
    private val udp: DatagramSocket
    private var lanUdp: DatagramSocket? = null
    val proxyPort = web.socket().localPort
    val dnsPort: Int

    init {
        try {
            tcp.reuseAddress = true
            tcp.bind(InetSocketAddress(dnsPort), 32)
            this.dnsPort = tcp.localPort
            udp = DatagramSocket(this.dnsPort, InetAddress.getByName("127.0.0.1"))
        } catch (e: Exception) {
            runCatching { web.close() }
            runCatching { tcp.close() }
            throw e
        }
    }

    private val pool = ThreadPoolExecutor(2, 160, 20, TimeUnit.SECONDS, SynchronousQueue())
    private val dnsPool = ThreadPoolExecutor(48, 48, 20, TimeUnit.SECONDS, LinkedBlockingQueue(4000), ThreadPoolExecutor.DiscardPolicy())
        .apply { allowCoreThreadTimeOut(true) }
    private val pump = Pump()
    @Volatile private var running = true

    fun start() {
        run("olitt-casa-web") { web.accept().let { c -> serve(c.socket()) { client(c) } } }
        run("olitt-casa-dns-tcp") { tcp.accept().let { c -> serve(c) { dnsOverTcp(c) } } }
        listen(udp)
        moved()
    }

    /**
     * O UDP responde pelo endereço em que está preso. Solto, o Android escolheria um por conta
     * própria, e quem veio pelo desvio da porta 53 não reconheceria a resposta.
     */
    @Synchronized
    fun moved() {
        val ip = me()
        if (!running || lanUdp?.localAddress == ip) return
        runCatching { lanUdp?.close() }
        lanUdp = if (ip == null || ip.isLoopbackAddress) null else runCatching { DatagramSocket(dnsPort, ip) }.getOrNull()?.also { listen(it) }
    }

    private fun listen(socket: DatagramSocket) = Thread({
        val buf = ByteArray(4096)
        while (running && !socket.isClosed) try {
            val p = DatagramPacket(buf, buf.size)
            socket.receive(p)
            val from = p.address
            val port = p.port
            val m = buf.copyOf(p.length)
            if (allow(from)) dnsPool.execute {
                runCatching {
                    answer(m, from)?.let { a ->
                        val fit = Dns.fit(m, a)
                        socket.send(DatagramPacket(fit, fit.size, from, port))
                    }
                }
            }
        } catch (_: Exception) {
            if (running && !socket.isClosed) Thread.sleep(50)
        }
    }, "olitt-casa-dns").also { it.isDaemon = true }.start()

    fun stop() {
        running = false
        runCatching { web.close() }
        runCatching { tcp.close() }
        runCatching { udp.close() }
        synchronized(this) { runCatching { lanUdp?.close() } }
        pool.shutdownNow()
        dnsPool.shutdownNow()
        pump.stop()
        resolver.close()
    }

    private fun run(name: String, step: () -> Unit) = Thread({
        while (running) try { step() } catch (_: Exception) { if (running) Thread.sleep(50) }
    }, name).also { it.isDaemon = true }.start()

    private fun serve(s: Socket, work: () -> Unit) {
        try {
            if (!allow(s.inetAddress)) throw SecurityException()
            pool.execute { try { work() } catch (_: Exception) { runCatching { s.close() } } }
        } catch (_: Exception) {
            runCatching { s.close() }
        }
    }

    // ---- DNS ----

    private fun answer(m: ByteArray, from: InetAddress): ByteArray? {
        val q = Dns.question(m) ?: return null
        if (q.name == NAME) return Dns.here(m, q, me()?.address)
        val r = resolver.answer(m) ?: return null
        if (r.name != null) report(from, null, r.name, r.why)
        return r.answer
    }

    private fun dnsOverTcp(s: Socket) = s.use {
        s.soTimeout = 8000
        val input = DataInputStream(s.getInputStream())
        repeat(50) {
            val size = input.readUnsignedShort()
            if (size !in 17..4096) return@use
            val m = ByteArray(size).also { b -> input.readFully(b) }
            val a = answer(m, s.inetAddress) ?: return@use
            s.getOutputStream().write(byteArrayOf((a.size shr 8).toByte(), a.size.toByte()) + a)
        }
    }

    // ---- Proxy e página de ajuda ----

    private fun client(ch: SocketChannel) {
        val s = ch.socket()
        s.soTimeout = 20_000
        s.tcpNoDelay = true
        val got = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var end = -1
        while (end < 0) {
            val n = s.getInputStream().read(buf)
            if (n < 0 || got.size() > 64 * 1024) return s.close()
            got.write(buf, 0, n)
            end = headEnd(got.toByteArray())
        }
        val all = got.toByteArray()
        val lines = String(all, 0, end, Charsets.ISO_8859_1).split("\r\n")
        val rest = all.copyOfRange(end + 4, all.size)
        val first = lines[0].split(' ')
        if (first.size != 3) return say(s, "400 Bad Request", "")
        val (method, target, version) = first
        val agent = lines.firstOrNull { it.startsWith("user-agent:", true) }?.substringAfter(':')?.trim()

        val connect = method == "CONNECT"
        if (!connect && target.startsWith("/")) return page(s, target, agent)
        if (!connect && !target.startsWith("http://", true)) return say(s, "400 Bad Request", "")
        val spot = if (connect) target else target.substring(7).substringBefore('/').substringBefore('?')
        val path = if (connect) "" else target.substring(7 + spot.length).let { if (it.startsWith("/")) it else "/$it" }
        val (host, port) = hostPort(spot.substringAfterLast('@'), if (connect) 443 else 80) ?: return say(s, "400 Bad Request", "")

        if (host == NAME) return if (connect) say(s, "403 Forbidden", "") else page(s, path, agent)
        val found = if (isIp(host)) listOf(InetAddress.getByName(host)) else {
            val r = resolver.lookup(host)
            report(s.inetAddress, agent, host, r.why)
            if (r.why != null) return say(s, "403 Barrado", "Barrado pelo Olitt Bloqueio: ${r.why.label.lowercase()}.")
            r.addresses
        }
        val mine = me()
        val safe = found.filterNot { it.isLoopbackAddress || it.isAnyLocalAddress || it.isLinkLocalAddress || it.isMulticastAddress }
        if (!connect && port == proxyPort && mine != null && mine in safe) return page(s, path, agent)
        if (found.isNotEmpty() && (safe.isEmpty() || (mine != null && mine in safe))) return say(s, "403 Forbidden", "")
        if (pump.size > 900) return say(s, "503 Ocupado", "")
        val out = safe.take(3).firstNotNullOfOrNull { ip -> open(ip, port) }
            ?: return say(s, "502 Sem resposta", "O site $host não respondeu.")
        try {
            out.socket().tcpNoDelay = true
            if (connect) {
                s.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".toByteArray())
                pump.add(ch, out, rest)
            } else {
                // Uma conexão por pedido: simples, e quase tudo hoje já vem por HTTPS.
                val head = buildString {
                    append("$method $path $version\r\n")
                    for (l in lines.drop(1)) {
                        val name = l.substringBefore(':').trim().lowercase()
                        if (name != "connection" && name != "keep-alive" && !name.startsWith("proxy-")) append(l).append("\r\n")
                    }
                    append("Connection: close\r\n\r\n")
                }
                pump.add(ch, out, head.toByteArray(Charsets.ISO_8859_1) + rest)
            }
        } catch (e: Exception) {
            runCatching { out.close() }
            throw e
        }
    }

    private fun open(ip: InetAddress, port: Int): SocketChannel? {
        val c = SocketChannel.open()
        return try {
            c.socket().connect(InetSocketAddress(ip, port), 6000)
            c
        } catch (_: Exception) {
            runCatching { c.close() }
            null
        }
    }

    private fun page(s: Socket, path: String, agent: String?) {
        val base = "${me()?.hostAddress ?: "127.0.0.1"}:$proxyPort"
        when (path.substringBefore('?')) {
            "/proxy.pac", "/wpad.dat" -> say(s, "200 OK", HelpPage.pac(base), "application/x-ns-proxy-autoconfig")
            "/ok.svg" -> say(s, "200 OK", "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1\" height=\"1\"/>", "image/svg+xml")
            "/" -> say(s, "200 OK", HelpPage.html(base, agent.orEmpty()), "text/html; charset=utf-8")
            else -> say(s, "404 Not Found", "")
        }
    }

    private fun say(s: Socket, status: String, body: String, type: String = "text/plain; charset=utf-8") {
        val b = body.toByteArray()
        s.use {
            it.getOutputStream().write(
                "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${b.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray() + b,
            )
            it.shutdownOutput()
        }
    }

    companion object {
        const val PROXY = 8118
        const val DNS = 5300
        /** Nome que só existe para quem já está passando pelo filtro; a página usa para conferir. */
        const val NAME = "olitt.internal"

        fun headEnd(b: ByteArray): Int {
            for (i in 0..b.size - 4) if (b[i] == 13.toByte() && b[i + 1] == 10.toByte() && b[i + 2] == 13.toByte() && b[i + 3] == 10.toByte()) return i
            return -1
        }

        fun hostPort(s: String, default: Int): Pair<String, Int>? {
            val v6 = s.startsWith("[")
            val host = if (v6) s.substringAfter('[').substringBefore(']') else s.substringBefore(':')
            val tail = if (v6) s.substringAfter(']', "") else s.substring(host.length)
            val port = if (tail.isEmpty()) default else tail.removePrefix(":").toIntOrNull() ?: return null
            if (host.isEmpty() || host.length > 253 || port !in 1..65535) return null
            return host.lowercase().trimEnd('.') to port
        }

        fun isIp(h: String) = ':' in h || Regex("""\d+(\.\d+){3}""").matches(h)

        /** Nome amigável do aparelho a partir do navegador dele. */
        fun kind(agent: String?): String? = when {
            agent == null -> null
            Regex("SMART-TV|SmartTV|Tizen|Web0S|webOS|BRAVIA|GoogleTV|AFT[A-Z]|Roku", RegexOption.IGNORE_CASE).containsMatchIn(agent) -> "TV"
            "iPhone" in agent -> "iPhone"
            "iPad" in agent -> "iPad"
            "Android" in agent -> "Android"
            "Windows" in agent -> "PC"
            "Macintosh" in agent || "Darwin" in agent -> "Mac"
            "Linux" in agent || "CrOS" in agent -> "PC"
            else -> null
        }
    }
}
