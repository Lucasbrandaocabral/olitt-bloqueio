package com.olitt.bloqueio.dns

import java.nio.ByteBuffer

/** Um pedido de DNS que chegou pela VPN. */
class Query(val source: ByteArray, val target: ByteArray, val sourcePort: Int, val payload: ByteArray)

/** Pergunta dentro do pedido: qual endereço o app quer. */
data class Question(val name: String, val type: Int, val end: Int)

/** Lê e monta pacotes IPv4/UDP e mensagens DNS. Não depende do Android. */
object Dns {
    const val A = 1
    const val CNAME = 5
    const val AAAA = 28

    private fun ByteArray.u8(i: Int) = this[i].toInt() and 0xFF
    private fun ByteArray.u16(i: Int) = (u8(i) shl 8) or u8(i + 1)

    /** Devolve o pedido se o pacote for UDP/IPv4 na porta 53; senão, null. */
    fun parsePacket(p: ByteArray, length: Int): Query? {
        if (length < 28 || p.u8(0) shr 4 != 4 || p.u8(9) != 17) return null
        val header = (p.u8(0) and 0x0F) * 4
        val total = p.u16(2)
        if (header < 20 || total > length || total < header + 8) return null
        if (p.u16(6) and 0x3FFF != 0) return null // fragmentado
        if (p.u16(header + 2) != 53) return null
        val end = header + p.u16(header + 4)
        if (end > total || end < header + 8 + 12) return null
        return Query(p.copyOfRange(12, 16), p.copyOfRange(16, 20), p.u16(header), p.copyOfRange(header + 8, end))
    }

    /** Monta o pacote de volta para o app que perguntou. */
    fun buildPacket(q: Query, answer: ByteArray): ByteArray {
        val total = 28 + answer.size
        val b = ByteBuffer.allocate(total)
        b.put(0x45).put(0).putShort(total.toShort()).putShort(0).putShort(0x4000)
        b.put(64).put(17).putShort(0).put(q.target).put(q.source)
        b.putShort(53).putShort(q.sourcePort.toShort()).putShort((8 + answer.size).toShort()).putShort(0)
        b.put(answer)
        val out = b.array()
        var sum = 0
        for (i in 0 until 20 step 2) sum += out.u16(i)
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        val check = sum.inv() and 0xFFFF
        out[10] = (check shr 8).toByte()
        out[11] = check.toByte()
        return out
    }

    fun question(m: ByteArray): Question? {
        if (m.size < 17 || m.u16(4) != 1 || m.u8(2) and 0x80 != 0) return null
        val (name, end) = readName(m, 12) ?: return null
        if (end + 4 > m.size || name.isEmpty()) return null
        return Question(name, m.u16(end), end + 4)
    }

    /** Nome começando em [at] e a posição logo depois dele. */
    private fun readName(m: ByteArray, at: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var i = at
        var after = -1
        var jumps = 0
        while (true) {
            if (i >= m.size) return null
            val len = m.u8(i)
            when {
                len == 0 -> return sb.toString() to (if (after >= 0) after else i + 1)
                len and 0xC0 == 0xC0 -> {
                    if (i + 1 >= m.size || ++jumps > 20) return null
                    if (after < 0) after = i + 2
                    i = ((len and 0x3F) shl 8) or m.u8(i + 1)
                }
                len and 0xC0 != 0 || i + 1 + len > m.size || sb.length + len > 255 -> return null
                else -> {
                    if (sb.isNotEmpty()) sb.append('.')
                    for (k in i + 1..i + len) sb.append((m[k].toInt() and 0xFF).toChar().lowercaseChar())
                    i += len + 1
                }
            }
        }
    }

    private fun reply(m: ByteArray, q: Question, code: Int, record: ByteArray?): ByteArray {
        val out = m.copyOf(q.end + (record?.size ?: 0))
        out[2] = (0x80 or (m.u8(2) and 0x01)).toByte()
        out[3] = (0x80 or code).toByte()
        out[6] = 0
        out[7] = if (record != null) 1 else 0
        for (i in 8..11) out[i] = 0
        record?.copyInto(out, q.end)
        return out
    }

    /** "Esse endereço não leva a lugar nenhum": 0.0.0.0, :: ou resposta vazia. */
    fun blocked(m: ByteArray, q: Question): ByteArray {
        val size = when (q.type) {
            A -> 4
            AAAA -> 16
            else -> return reply(m, q, 0, null)
        }
        val r = ByteBuffer.allocate(12 + size)
        r.putShort(0xC00C.toShort()).putShort(q.type.toShort()).putShort(1).putInt(10).putShort(size.toShort())
        return reply(m, q, 0, r.array())
    }

    fun failed(m: ByteArray, q: Question): ByteArray = reply(m, q, 2, null)

    /**
     * Perguntas que existem para achar um DNS que fura o filtro. O Firefox só liga o DNS próprio
     * sozinho se o primeiro nome existir; o segundo é onde a rede anuncia DNS alternativos (RFC 9462).
     */
    fun bypass(m: ByteArray, q: Question): ByteArray? = when {
        q.name == "use-application-dns.net" -> reply(m, q, 3, null)
        q.name == "resolver.arpa" || q.name.endsWith(".resolver.arpa") -> reply(m, q, 0, null)
        else -> null
    }

    private val GOOGLE = Regex("""www\.google\.(com|cat|(com?\.)?[a-z]{2})""")

    /** Endereço da versão com busca segura, mantida pelo próprio buscador; null se não for buscador. */
    fun safeSearch(name: String): String? = when {
        name == "www.bing.com" || name == "edgeservices.bing.com" -> "strict.bing.com"
        name == "duckduckgo.com" || name == "www.duckduckgo.com" -> "safe.duckduckgo.com"
        GOOGLE.matches(name) -> "forcesafesearch.google.com"
        else -> null
    }

    private fun encode(name: String): ByteArray =
        name.split('.').fold(ByteArray(0)) { a, part -> a + part.length.toByte() + part.toByteArray(Charsets.US_ASCII) } + 0

    /** O mesmo pedido, mas perguntando por [name]. */
    fun ask(m: ByteArray, q: Question, name: String): ByteArray {
        val head = m.copyOf(12)
        for (i in 6..11) head[i] = 0
        return head + encode(name) + m.copyOfRange(q.end - 4, q.end)
    }

    /** Resposta para [q] dizendo que ele é apelido de [target], com os endereços vindos em [found]. */
    fun redirect(m: ByteArray, q: Question, target: String, found: ByteArray): ByteArray {
        val size = when (q.type) { A -> 4; AAAA -> 16; else -> 0 }
        // Sem endereço para dar: vazio, e o app usa os do IPv4 ou IPv6.
        val ips = if (size == 0) emptyList() else records(found).orEmpty().filter { it.type == q.type && it.size == size }
        if (ips.isEmpty()) return reply(m, q, 0, null)
        val name = encode(target)
        val b = ByteBuffer.allocate(12 + name.size + ips.size * (name.size + 10 + size))
        b.putShort(0xC00C.toShort()).putShort(CNAME.toShort()).putShort(1).putInt(60).putShort(name.size.toShort()).put(name)
        for (r in ips) b.put(name).putShort(q.type.toShort()).putShort(1).putInt(60).putShort(size.toShort()).put(found, r.data, size)
        return reply(m, q, 0, b.array()).also { it[7] = (1 + ips.size).toByte() }
    }

    /** Copia a resposta com a validade limitada a [max] segundos. */
    fun shorter(m: ByteArray, max: Int): ByteArray {
        val out = m.copyOf()
        for (r in records(m).orEmpty()) if (r.ttl !in 0..max) ByteBuffer.wrap(out).putInt(r.data - 6, max)
        return out
    }

    /** Pergunta nova por [name]; null se o nome não couber num pedido. */
    fun query(name: String, type: Int): ByteArray? {
        val parts = name.split('.')
        if (name.length > 253 || parts.any { it.isEmpty() || it.length > 63 }) return null
        val id = kotlin.random.Random.nextInt(65536)
        return byteArrayOf((id shr 8).toByte(), id.toByte(), 1, 0, 0, 1, 0, 0, 0, 0, 0, 0) + encode(name) + byteArrayOf(0, type.toByte(), 0, 1)
    }

    /** Endereços que vieram na resposta. */
    fun addresses(m: ByteArray, type: Int): List<java.net.InetAddress> =
        records(m).orEmpty().filter { it.type == type && it.size == if (type == A) 4 else 16 }
            .map { java.net.InetAddress.getByAddress(m.copyOfRange(it.data, it.data + it.size)) }
            .filterNot { it.isAnyLocalAddress }

    /** Resposta com um endereço IPv4 fixo (ou vazia). */
    fun here(m: ByteArray, q: Question, ip: ByteArray?): ByteArray {
        if (q.type != A || ip == null || ip.size != 4) return reply(m, q, 0, null)
        val r = ByteBuffer.allocate(16).putShort(0xC00C.toShort()).putShort(1).putShort(1).putInt(10).putShort(4).put(ip)
        return reply(m, q, 0, r.array())
    }

    /** Quem pergunta sem EDNS só aceita 512 bytes: se não couber, avisa para repetir por TCP. */
    fun fit(asked: ByteArray, answer: ByteArray): ByteArray {
        if (answer.size <= 512 || asked.u16(10) > 0) return answer
        val q = question(asked) ?: return answer
        return reply(asked, q, 0, null).also { it[2] = (it.u8(2) or 0x02).toByte() }
    }

    private class Record(val type: Int, val ttl: Int, val data: Int, val size: Int)

    /** Registros da parte de respostas; null se a mensagem estiver estragada. */
    private fun records(m: ByteArray): List<Record>? {
        if (m.size < 12) return null
        var i = 12
        repeat(m.u16(4)) { i = (readName(m, i) ?: return null).second + 4 }
        val out = ArrayList<Record>()
        repeat(m.u16(6)) {
            i = (readName(m, i) ?: return null).second
            if (i + 10 > m.size) return null
            val r = Record(m.u16(i), (m.u16(i + 4) shl 16) or m.u16(i + 6), i + 10, m.u16(i + 8))
            i = r.data + r.size
            if (i > m.size) return null
            out += r
        }
        return out
    }

    fun truncated(m: ByteArray) = m.size > 3 && m.u8(2) and 0x02 != 0

    class Answers(val aliases: List<String>, val minTtl: Int, val ok: Boolean)

    /** Apelidos (CNAME) e validade da resposta. */
    fun answers(m: ByteArray): Answers {
        val list = records(m) ?: return Answers(emptyList(), 0, false)
        val aliases = list.filter { it.type == CNAME }.mapNotNull { readName(m, it.data)?.first }
        val ttl = list.minOfOrNull { if (it.ttl < 0) 0 else it.ttl } ?: 0
        return Answers(aliases, ttl, m.u8(3) and 0x0F == 0)
    }
}
