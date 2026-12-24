package com.olitt.bloqueio.vpn

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import android.util.LruCache
import com.olitt.bloqueio.data.Why
import com.olitt.bloqueio.dns.Dns
import com.olitt.bloqueio.dns.Query
import com.olitt.bloqueio.dns.Question
import java.io.DataInputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Lê os pedidos de DNS que chegam pela VPN local, responde na hora os que são de anúncio
 * e repassa os outros para o DNS da própria rede. Só DNS passa por aqui: o resto da
 * internet do celular nem entra na VPN, então não fica mais lento.
 */
class DnsEngine(
    private val tun: ParcelFileDescriptor,
    private val servers: () -> List<InetAddress>,
    private val check: (String) -> Why?,
    private val safeSearch: () -> Boolean,
    private val appOf: (Query) -> String?,
    private val report: (String, Why?, String?) -> Unit,
) {
    private class Cached(val answer: ByteArray, val why: Why?, val until: Long)

    private val pipe = Os.pipe()
    private val pool = ThreadPoolExecutor(2, 64, 20, TimeUnit.SECONDS, SynchronousQueue(), ThreadPoolExecutor.DiscardPolicy())
    private val out = FileOutputStream(tun.fileDescriptor)
    private val cache = LruCache<String, Cached>(800)
    @Volatile private var running = true

    private val reader = Thread({ loop() }, "olitt-dns")
    fun start() = reader.start()

    fun clearCache() = cache.evictAll()

    fun stop() {
        running = false
        runCatching { Os.write(pipe[1], byteArrayOf(1), 0, 1) }
        if (Thread.currentThread() != reader) reader.join(1500)
        pool.shutdownNow()
        runCatching { tun.close() }
        pipe.forEach { runCatching { Os.close(it) } }
    }

    private fun loop() {
        val input = FileInputStream(tun.fileDescriptor)
        val buf = ByteArray(32 * 1024)
        val events = OsConstants.POLLIN.toShort()
        val a = StructPollfd().apply { fd = tun.fileDescriptor; this.events = events }
        val b = StructPollfd().apply { fd = pipe[0]; this.events = events }
        try {
            while (running) {
                a.revents = 0
                b.revents = 0
                try {
                    Os.poll(arrayOf(a, b), -1)
                } catch (e: android.system.ErrnoException) {
                    if (e.errno == OsConstants.EINTR) continue else throw e
                }
                if (!running || b.revents.toInt() != 0) break
                if (a.revents.toInt() and OsConstants.POLLIN == 0) break
                val n = input.read(buf)
                if (n <= 0) continue
                val q = Dns.parsePacket(buf, n) ?: continue
                pool.execute { runCatching { handle(q) }.onFailure { if (running) Log.w(TAG, "pedido falhou", it) } }
            }
        } catch (e: Exception) {
            if (running) Log.e(TAG, "leitura da VPN parou", e)
        }
    }

    private fun handle(q: Query) {
        val question = Dns.question(q.payload) ?: return
        val why = check(question.name)
        if (why != null) {
            send(q, Dns.blocked(q.payload, question))
            report(question.name, why, appOf(q))
            return
        }
        Dns.bypass(q.payload, question)?.let {
            send(q, it)
            return
        }
        val safe = if (safeSearch()) Dns.safeSearch(question.name) else null
        val key = "${question.name}/${question.type}"
        val now = System.currentTimeMillis()
        val old = cache.get(key)
        fun reuse(hit: Cached, answer: ByteArray) {
            answer[0] = q.payload[0]
            answer[1] = q.payload[1]
            send(q, answer)
            report(question.name, hit.why, appOf(q))
        }
        if (old != null && old.until > now) return reuse(old, old.answer.copyOf())
        val raw = if (safe == null) resolve(q.payload)
        else resolve(Dns.ask(q.payload, question, safe))?.let { Dns.redirect(q.payload, question, safe, it) }
        if (raw == null) {
            // Internet oscilando: melhor a última resposta conhecida do que um erro na tela.
            if (old != null && now - old.until < STALE) return reuse(old, Dns.shorter(old.answer, 30))
            send(q, Dns.failed(q.payload, question))
            return
        }
        val info = Dns.answers(raw)
        // Rastreador escondido atrás de um apelido do próprio site.
        val hidden = info.aliases.firstNotNullOfOrNull { check(it) }
        val answer = if (hidden != null) Dns.blocked(q.payload, question) else raw
        if (info.ok && info.minTtl > 0) cache.put(key, Cached(answer, hidden, now + info.minTtl.coerceAtMost(120) * 1000L))
        send(q, answer)
        report(question.name, hidden, appOf(q))
    }

    private fun send(q: Query, answer: ByteArray) {
        val packet = Dns.buildPacket(q, answer)
        synchronized(out) { if (running) out.write(packet) }
    }

    private fun resolve(message: ByteArray): ByteArray? {
        val list = servers()
        for (server in list + list.take(1)) {
            if (!running) return null
            try {
                // Um socket por pedido: porta sorteada, mais difícil de falsificar a resposta.
                DatagramSocket().use { s ->
                    s.soTimeout = 2000
                    s.connect(server, 53)
                    s.send(DatagramPacket(message, message.size))
                    val buf = ByteArray(8192)
                    val p = DatagramPacket(buf, buf.size)
                    while (true) {
                        s.receive(p)
                        if (p.length >= 12 && buf[0] == message[0] && buf[1] == message[1]) break
                    }
                    val answer = buf.copyOf(p.length)
                    return if (Dns.truncated(answer)) overTcp(server, message) ?: answer else answer
                }
            } catch (_: Exception) {
                // tenta o próximo servidor
            }
        }
        return null
    }

    private fun overTcp(server: InetAddress, message: ByteArray): ByteArray? = runCatching {
        Socket().use { s ->
            s.soTimeout = 3000
            s.connect(InetSocketAddress(server, 53), 2000)
            s.getOutputStream().write(byteArrayOf((message.size shr 8).toByte(), message.size.toByte()) + message)
            val input = DataInputStream(s.getInputStream())
            val size = input.readUnsignedShort()
            if (size > MTU - 28) null else ByteArray(size).also { input.readFully(it) }
        }
    }.getOrNull()

    companion object {
        private const val TAG = "OlittBloqueio"
        const val MTU = 8192
        private const val STALE = 3_600_000L
    }
}
