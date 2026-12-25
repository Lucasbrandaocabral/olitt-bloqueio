package com.olitt.bloqueio

import com.olitt.bloqueio.data.Why
import com.olitt.bloqueio.dns.Dns
import com.olitt.bloqueio.dns.Resolver
import com.olitt.bloqueio.home.HouseServer
import com.olitt.bloqueio.home.Pump
import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import kotlin.concurrent.thread
import kotlin.random.Random

class HouseTest {
    private fun house(allow: (InetAddress) -> Boolean = { true }) = HouseServer(
        Resolver({ emptyList() }, { if (it.endsWith("ruim.com")) Why.ADS else null }, { false }), allow,
        { InetAddress.getByName("192.168.0.9") }, { _, _, _, _ -> }, 0, 0,
    ).also { it.start() }
    private fun ask(port: Int, text: String) = Socket("127.0.0.1", port).use {
        it.soTimeout = 5000
        it.getOutputStream().write(text.toByteArray())
        runCatching { it.getInputStream().readBytes().decodeToString() }.getOrDefault("")
    }

    @Test fun paginaScriptEBloqueio() {
        val h = house()
        try {
            val p = h.proxyPort
            assertTrue(ask(p, "GET / HTTP/1.1\r\nHost: x\r\nUser-Agent: Mozilla (iPhone)\r\n\r\n").contains("<details open><summary>iPhone"))
            assertTrue(ask(p, "GET /proxy.pac HTTP/1.1\r\n\r\n").contains("PROXY 192.168.0.9:$p; DIRECT"))
            assertTrue(ask(p, "GET http://olitt.internal:8118/ok.svg HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 200"))
            assertTrue(ask(p, "CONNECT ads.ruim.com:443 HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 403"))
            // Não pode servir de ponte para o próprio celular
            for (t in listOf("127.0.0.1:22", "[::1]:22", "0.0.0.0:22", "192.168.0.9:5555")) assertTrue(t, ask(p, "CONNECT $t HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 403"))
            assertTrue(ask(p, "lixo\r\n\r\n").startsWith("HTTP/1.1 400"))
        } finally { h.stop() }
    }

    @Test fun quemEDeForaNaoEAtendido() {
        val h = house { false }
        try { assertEquals("", ask(h.proxyPort, "GET / HTTP/1.1\r\n\r\n")) } finally { h.stop() }
    }

    @Test fun dnsPorTcp() {
        val h = house()
        try {
            Socket("127.0.0.1", h.dnsPort).use { s ->
                s.soTimeout = 5000
                for ((name, last) in listOf("a.ruim.com" to byteArrayOf(0, 0, 0, 0), "olitt.internal" to byteArrayOf(192.toByte(), 168.toByte(), 0, 9))) {
                    val m = Dns.query(name, 1)!!
                    s.getOutputStream().write(byteArrayOf(0, m.size.toByte()) + m)
                    val i = DataInputStream(s.getInputStream())
                    val r = ByteArray(i.readUnsignedShort()).also { i.readFully(it) }
                    assertArrayEquals(last, r.copyOfRange(r.size - 4, r.size))
                }
            }
        } finally { h.stop() }
    }

    @Test fun levaTudoSemPerderNada() {
        val pump = Pump()
        val echo = ServerSocket(0, 100, InetAddress.getLoopbackAddress())
        val front = ServerSocketChannel.open().apply { socket().bind(java.net.InetSocketAddress("127.0.0.1", 0)) }
        thread(isDaemon = true) { while (true) { val s = runCatching { echo.accept() }.getOrNull() ?: break; thread(isDaemon = true) { s.use { it.getInputStream().copyTo(it.getOutputStream()); it.shutdownOutput() } } } }
        thread(isDaemon = true) { while (true) { val a = runCatching { front.accept() }.getOrNull() ?: break; pump.add(a, SocketChannel.open(echo.localSocketAddress), "oi".toByteArray()) } }
        val bad = java.util.concurrent.atomic.AtomicInteger()
        (1..40).map { n -> thread {
            val data = Random(n).nextBytes(1_500_000)
            Socket("127.0.0.1", front.socket().localPort).use { s ->
                s.soTimeout = 20_000
                thread { s.getOutputStream().write(data); s.shutdownOutput() }
                val got = runCatching { s.getInputStream().readBytes() }.getOrDefault(ByteArray(0))
                if (!got.contentEquals("oi".toByteArray() + data)) bad.incrementAndGet()
            }
        } }.forEach { it.join() }
        assertEquals(0, bad.get())
        Thread.sleep(300); assertEquals(0, pump.size)
        pump.stop(); echo.close(); front.close()
    }

    @Test fun enderecos() {
        assertEquals("a.com" to 443, HouseServer.hostPort("A.com.", 443)); assertEquals("::1" to 80, HouseServer.hostPort("[::1]:80", 443))
        assertNull(HouseServer.hostPort("a.com:99999", 443)); assertNull(HouseServer.hostPort(":80", 443))
        assertEquals("TV", HouseServer.kind("Mozilla/5.0 (SMART-TV; Linux; Tizen 6.0)")); assertEquals("PC", HouseServer.kind("Mozilla/5.0 (Windows NT 10.0)"))
    }
}
