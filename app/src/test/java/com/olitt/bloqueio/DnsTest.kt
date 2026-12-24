package com.olitt.bloqueio

import com.olitt.bloqueio.dns.BlockList
import com.olitt.bloqueio.dns.Dns
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import kotlin.random.Random

class DnsTest {
    private fun name(n: String) = n.split('.').flatMap { listOf(it.length.toByte()) + it.toByteArray().toList() }.toByteArray() + 0
    private fun query(n: String, type: Int = 1): ByteArray =
        byteArrayOf(0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 1) + name(n) + byteArrayOf(0, type.toByte(), 0, 1) +
            byteArrayOf(0, 0, 41, 16, 0, 0, 0, 0, 0, 0, 0) // EDNS, como o Android manda
    private fun packet(dns: ByteArray, port: Int = 53): ByteArray {
        val b = ByteBuffer.allocate(28 + dns.size)
        b.put(0x45).put(0).putShort((28 + dns.size).toShort()).putInt(0).put(64).put(17).putShort(0)
        b.put(byteArrayOf(10, 111, 222.toByte(), 1)).put(byteArrayOf(10, 111, 222.toByte(), 2))
        b.putShort(40000.toShort()).putShort(port.toShort()).putShort((8 + dns.size).toShort()).putShort(0).put(dns)
        return b.array()
    }

    @Test fun leOPedido() {
        val p = packet(query("Ads.DoubleClick.net"))
        val q = Dns.parsePacket(p, p.size)!!
        assertEquals(40000, q.sourcePort)
        assertEquals("ads.doubleclick.net", Dns.question(q.payload)!!.name)
        assertNull(Dns.parsePacket(packet(query("a.com"), 853), p.size))
    }

    @Test fun respondeZeroQuandoBarrado() {
        for ((type, size) in listOf(1 to 4, 28 to 16, 65 to 0)) {
            val m = query("ads.com", type)
            val r = Dns.blocked(m, Dns.question(m)!!)
            assertEquals(0x12, r[0].toInt()); assertEquals(0x81, r[2].toInt() and 0xFF)
            assertEquals(if (size == 0) 0 else 1, r[7].toInt()); assertEquals(0, r[11].toInt())
            assertTrue(r.takeLast(size).all { it.toInt() == 0 })
            assertTrue(Dns.answers(r).ok)
        }
    }

    @Test fun pacoteDeVoltaTemSomaCerta() {
        val p = packet(query("a.com")); val q = Dns.parsePacket(p, p.size)!!
        val r = Dns.buildPacket(q, q.payload)
        var sum = 0
        for (i in 0 until 20 step 2) sum += ((r[i].toInt() and 0xFF) shl 8) or (r[i + 1].toInt() and 0xFF)
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        assertEquals(0xFFFF, sum)
        assertArrayEquals(q.target, r.copyOfRange(12, 16)); assertArrayEquals(q.source, r.copyOfRange(16, 20))
    }

    @Test fun achaApelido() {
        val m = query("loja.com"); val end = Dns.question(m)!!.end
        val alias = name("x.adnxs.com")
        val r = m.copyOf(end); r[2] = 0x81.toByte(); r[7] = 1; r[11] = 0
        val full = r + byteArrayOf(0xC0.toByte(), 0x0C, 0, 5, 0, 1, 0, 0, 0, 60, 0, alias.size.toByte()) + alias
        val a = Dns.answers(full)
        assertEquals(listOf("x.adnxs.com"), a.aliases); assertEquals(60, a.minTtl)
    }

    @Test fun lixoNaoDerruba() {
        val r = Random(7)
        repeat(200_000) {
            val b = r.nextBytes(r.nextInt(0, 120))
            if (b.isNotEmpty() && it % 2 == 0) b[0] = 0x45
            Dns.parsePacket(b, b.size); Dns.question(b); Dns.answers(b)
        }
    }

    private fun list(n: String) = BlockList.read(File("src/main/assets/$n.bin").inputStream())

    @Test fun listasDeVerdade() {
        val ads = list("anuncios"); val bets = list("bets"); val adult = list("adulto")
        for (d in listOf("googleads.g.doubleclick.net", "pagead2.googlesyndication.com", "ms.applovin.com", "unityads.unity3d.com", "cdn.taboola.com", "app-measurement.com")) assertTrue(d, ads.contains(d))
        for (d in listOf("www.bet365.com", "betano.bet.br", "www.kto.bet.br")) assertTrue(d, bets.contains(d))
        assertTrue(adult.contains("www.pornhub.com"))
        // O que não pode parar de funcionar
        for (d in listOf("google.com", "www.google.com", "youtube.com", "i.ytimg.com", "whatsapp.net", "web.whatsapp.com", "mmg.whatsapp.net", "instagram.com", "graph.facebook.com",
            "itau.com.br", "bb.com.br", "caixa.gov.br", "nubank.com.br", "bradesco.com.br", "santander.com.br", "mercadopago.com.br", "mercadolivre.com.br", "gov.br", "pix.bcb.gov.br",
            "globo.com", "uol.com.br", "ifood.com.br", "uber.com", "99app.com", "netflix.com", "spotify.com", "shopee.com.br", "magazineluiza.com.br", "github.com", "claude.ai",
            "firebaseremoteconfig.googleapis.com", "fcm.googleapis.com", "mtalk.google.com", "play.googleapis.com", "android.clients.google.com", "connectivitycheck.gstatic.com")) {
            assertFalse("anuncios barrou $d", ads.contains(d)); assertFalse("bets barrou $d", bets.contains(d)); assertFalse("adulto barrou $d", adult.contains(d))
        }
    }

    @Test fun regrasDaPessoaValemParaSubdominios() {
        assertTrue(BlockList.matches("a.b.loja.com", setOf("loja.com")))
        assertFalse(BlockList.matches("minhaloja.com", setOf("loja.com")))
    }
}
