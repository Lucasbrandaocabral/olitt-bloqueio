package com.olitt.bloqueio.home

import java.nio.ByteBuffer
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/** Leva os dados de um lado para o outro em todas as conexões, com uma linha de execução só. */
class Pump {
    private class Side(val ch: SocketChannel) {
        lateinit var peer: Side
        var key: SelectionKey? = null
        /** O que falta entregar para este lado. */
        val out: ByteBuffer = ByteBuffer.allocate(16 * 1024)
        var ended = false
        var shut = false
        var used = System.currentTimeMillis()
    }

    private val selector = Selector.open()
    private val waiting = ConcurrentLinkedQueue<Side>()
    private val count = AtomicInteger()
    @Volatile private var running = true
    private val thread = Thread({ loop() }, "olitt-casa").also { it.isDaemon = true; it.start() }

    val size get() = count.get()

    /** Liga [a] e [b]; [first] já foi lido de [a] e segue para [b] antes de tudo. */
    fun add(a: SocketChannel, b: SocketChannel, first: ByteArray) {
        var sent = ByteBuffer.wrap(first)
        // O começo pode ser maior que o espaço: manda ainda em modo simples.
        while (sent.hasRemaining()) b.write(sent)
        sent = ByteBuffer.allocate(0)
        a.configureBlocking(false)
        b.configureBlocking(false)
        val x = Side(a)
        val y = Side(b)
        x.peer = y
        y.peer = x
        count.incrementAndGet()
        waiting += x
        selector.wakeup()
        if (!running) stop()
    }

    fun stop() {
        running = false
        selector.wakeup()
        if (Thread.currentThread() != thread) thread.join(1000)
    }

    private fun loop() {
        var swept = System.currentTimeMillis()
        while (running) {
            try {
                selector.select(30_000)
                while (true) {
                    val s = waiting.poll() ?: break
                    try {
                        s.key = s.ch.register(selector, SelectionKey.OP_READ, s)
                        s.peer.key = s.peer.ch.register(selector, SelectionKey.OP_READ, s.peer)
                    } catch (_: Exception) {
                        close(s)
                    }
                }
                val it = selector.selectedKeys().iterator()
                while (it.hasNext()) {
                    val k = it.next()
                    it.remove()
                    val s = k.attachment() as Side
                    try {
                        if (k.isValid && k.isReadable) read(s)
                        if (k.isValid && k.isWritable) flush(s)
                        if (s.shut && s.peer.shut) close(s) else { interest(s); interest(s.peer) }
                    } catch (_: Exception) {
                        close(s)
                    }
                }
                val now = System.currentTimeMillis()
                if (now - swept > 30_000) {
                    swept = now
                    selector.keys().mapNotNull { k -> k.attachment() as? Side }
                        .filter { s -> now - maxOf(s.used, s.peer.used) > IDLE }.forEach { s -> close(s) }
                }
            } catch (_: Exception) {
                // uma conexão ruim não derruba as outras
            }
        }
        selector.keys().mapNotNull { it.attachment() as? Side }.forEach { close(it) }
        while (true) close(waiting.poll() ?: break)
        runCatching { selector.close() }
    }

    private fun read(s: Side) {
        val into = s.peer.out
        if (!into.hasRemaining()) return
        if (s.ch.read(into) < 0) s.ended = true
        s.used = System.currentTimeMillis()
        flush(s.peer)
    }

    private fun flush(s: Side) {
        s.out.flip()
        try {
            s.ch.write(s.out)
        } finally {
            s.out.compact()
        }
        if (s.peer.ended && s.out.position() == 0 && !s.shut) {
            s.shut = true
            runCatching { s.ch.socket().shutdownOutput() }
        }
    }

    private fun interest(s: Side) {
        val k = s.key ?: return
        if (!k.isValid) return
        var ops = 0
        if (!s.ended && s.peer.out.hasRemaining()) ops = SelectionKey.OP_READ
        if (s.out.position() > 0) ops = ops or SelectionKey.OP_WRITE
        k.interestOps(ops)
    }

    private fun close(s: Side) {
        val first = s.ch.isOpen || s.peer.ch.isOpen
        s.key?.cancel()
        s.peer.key?.cancel()
        runCatching { s.ch.close() }
        runCatching { s.peer.ch.close() }
        if (first) count.decrementAndGet()
    }

    private companion object {
        const val IDLE = 10 * 60_000L
    }
}
