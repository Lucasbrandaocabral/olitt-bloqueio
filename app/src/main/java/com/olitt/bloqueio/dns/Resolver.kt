package com.olitt.bloqueio.dns

import com.olitt.bloqueio.data.Why
import java.io.DataInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** Responde pedidos de DNS: barra o que está nas listas e pergunta o resto ao DNS da rede. */
class Resolver(
    private val servers: () -> List<InetAddress>,
    private val check: (String) -> Why?,
    private val safeSearch: () -> Boolean,
    private val version: () -> Int = { 0 },
) {
    private class Cached(val answer: ByteArray, val why: Why?, val until: Long)

    /** [name] é null quando o pedido não deve entrar nas contas. */
    class Result(val answer: ByteArray, val name: String?, val why: Why?)

    private val cache = object : LinkedHashMap<String, Cached>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > 1500
    }
    private var seen = version()
    @Volatile private var open = true

    fun close() { open = false }

    fun clearCache() = synchronized(cache) { cache.clear() }

    fun answer(m: ByteArray): Result? {
        val q = Dns.question(m) ?: return null
        check(q.name)?.let { return Result(Dns.blocked(m, q), q.name, it) }
        Dns.bypass(m, q)?.let { return Result(it, null, null) }
        val safe = if (safeSearch()) Dns.safeSearch(q.name) else null
        val key = "${q.name}/${q.type}"
        val now = System.currentTimeMillis()
        val old = synchronized(cache) {
            val v = version()
            if (v != seen) { cache.clear(); seen = v }
            cache[key]
        }
        fun reuse(answer: ByteArray): Result {
            answer[0] = m[0]
            answer[1] = m[1]
            return Result(answer, q.name, old!!.why)
        }
        if (old != null && old.until > now) return reuse(old.answer.copyOf())
        val raw = if (safe == null) resolve(m)
        else resolve(Dns.ask(m, q, safe))?.let { Dns.redirect(m, q, safe, it) }
        if (raw == null) {
            // Internet oscilando: melhor a última resposta conhecida do que um erro na tela.
            if (old != null && now - old.until < STALE) return reuse(Dns.shorter(old.answer, 30))
            return Result(Dns.failed(m, q), null, null)
        }
        val info = Dns.answers(raw)
        // Rastreador escondido atrás de um apelido do próprio site.
        val hidden = info.aliases.firstNotNullOfOrNull { check(it) }
        val answer = if (hidden != null) Dns.blocked(m, q) else raw
        if (info.ok && info.minTtl > 0) synchronized(cache) {
            cache[key] = Cached(answer, hidden, now + info.minTtl.coerceAtMost(120) * 1000L)
        }
        return Result(answer, q.name, hidden)
    }

    class Found(val why: Why?, val addresses: List<InetAddress>)

    /** Endereços de [name], ou o motivo de estar barrado. */
    fun lookup(name: String): Found {
        for (type in listOf(Dns.A, Dns.AAAA)) {
            val m = Dns.query(name, type) ?: return Found(null, emptyList())
            val r = answer(m) ?: return Found(null, emptyList())
            if (r.why != null) return Found(r.why, emptyList())
            val list = Dns.addresses(r.answer, type)
            if (list.isNotEmpty()) return Found(null, list)
        }
        return Found(null, emptyList())
    }

    private fun resolve(message: ByteArray): ByteArray? {
        val list = servers()
        for (server in list + list.take(1)) {
            if (!open) return null
            try {
                // Um socket por pedido: porta sorteada, mais difícil de falsificar a resposta.
                DatagramSocket().use { s ->
                    s.soTimeout = 2000
                    s.connect(InetSocketAddress(server, 53))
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
            if (size > MAX) null else ByteArray(size).also { input.readFully(it) }
        }
    }.getOrNull()

    companion object {
        /** Maior resposta que cabe num pacote da VPN (8192 menos os cabeçalhos). */
        const val MAX = 8164
        private const val STALE = 3_600_000L
    }
}
