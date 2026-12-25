package com.olitt.bloqueio.vpn

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import com.olitt.bloqueio.data.Why
import com.olitt.bloqueio.dns.Dns
import com.olitt.bloqueio.dns.Query
import com.olitt.bloqueio.dns.Resolver
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Lê os pedidos de DNS que chegam pela VPN local, responde na hora os que são de anúncio
 * e repassa os outros para o DNS da própria rede. Só DNS passa por aqui: o resto da
 * internet do celular nem entra na VPN, então não fica mais lento.
 */
class DnsEngine(
    private val tun: ParcelFileDescriptor,
    private val resolver: Resolver,
    private val appOf: (Query) -> String?,
    private val report: (String, Why?, String?) -> Unit,
) {
    private val pipe = Os.pipe()
    private val pool = ThreadPoolExecutor(48, 48, 20, TimeUnit.SECONDS, LinkedBlockingQueue(4000), ThreadPoolExecutor.DiscardPolicy())
        .apply { allowCoreThreadTimeOut(true) } // rajada espera na fila em vez de se perder
    private val out = FileOutputStream(tun.fileDescriptor)
    @Volatile private var running = true

    private val reader = Thread({ loop() }, "olitt-dns")
    fun start() = reader.start()

    fun clearCache() = resolver.clearCache()

    fun stop() {
        running = false
        resolver.close()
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
        val r = resolver.answer(q.payload) ?: return
        send(q, r.answer)
        if (r.name != null) report(r.name, r.why, appOf(q))
    }

    private fun send(q: Query, answer: ByteArray) {
        val packet = Dns.buildPacket(q, answer)
        synchronized(out) { if (running) out.write(packet) }
    }

    companion object {
        private const val TAG = "OlittBloqueio"
        const val MTU = 8192
    }
}
