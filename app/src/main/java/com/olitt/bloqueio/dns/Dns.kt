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
        r.putShort(0xC00C.toShort()).putShort(q.type.toShort()).putShort(1).putInt(30).putShort(size.toShort())
        return reply(m, q, 0, r.array())
    }

    fun failed(m: ByteArray, q: Question): ByteArray = reply(m, q, 2, null)

    fun truncated(m: ByteArray) = m.size > 3 && m.u8(2) and 0x02 != 0

    class Answers(val aliases: List<String>, val minTtl: Int, val ok: Boolean)

    /** Apelidos (CNAME) e validade da resposta. */
    fun answers(m: ByteArray): Answers {
        val none = Answers(emptyList(), 0, false)
        if (m.size < 12) return none
        var i = 12
        repeat(m.u16(4)) { i = (readName(m, i) ?: return none).second + 4 }
        val aliases = ArrayList<String>()
        var ttl = Int.MAX_VALUE
        repeat(m.u16(6)) {
            i = (readName(m, i) ?: return none).second
            if (i + 10 > m.size) return none
            val type = m.u16(i)
            val t = (m.u16(i + 4) shl 16) or m.u16(i + 6)
            val size = m.u16(i + 8)
            if (t in 0 until ttl) ttl = t
            if (type == CNAME) readName(m, i + 10)?.let { aliases += it.first }
            i += 10 + size
            if (i > m.size) return none
        }
        val count = m.u16(6)
        return Answers(aliases, if (count == 0) 0 else ttl, m.u8(3) and 0x0F == 0)
    }
}
