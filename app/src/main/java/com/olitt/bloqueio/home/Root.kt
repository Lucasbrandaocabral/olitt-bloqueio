package com.olitt.bloqueio.home

import android.content.Context
import android.util.Log
import java.util.concurrent.TimeUnit

/** Root só para uma coisa: levar a porta 53 até o app. */
object Root {
    /** Existe um "su" no aparelho? Não pede permissão. */
    fun likely(): Boolean = (System.getenv("PATH").orEmpty().split(':') + listOf("/system/bin", "/system/xbin", "/sbin", "/product/bin", "/debug_ramdisk"))
        .any { it.isNotEmpty() && runCatching { java.io.File(it, "su").exists() }.getOrDefault(false) }

    /** Liga ou desliga o desvio da porta 53 de [ip]. O Magisk pergunta à pessoa na primeira vez. */
    fun redirect(c: Context, ip: String, port: Int, on: Boolean): Boolean = runCatching {
        require(Regex("""\d+(\.\d+){3}""").matches(ip))
        val script = c.assets.open("casa.sh").bufferedReader().use { it.readText() }
        val p = ProcessBuilder("su").redirectErrorStream(true).start()
        p.outputStream.use { it.write("IP=$ip\nPORTA=$port\nLIGAR=${if (on) 1 else 0}\n$script\n".toByteArray()) }
        var text = ""
        val reader = Thread { text = runCatching { p.inputStream.bufferedReader().readText() }.getOrDefault("") }.also { it.start() }
        if (!p.waitFor(60, TimeUnit.SECONDS)) p.destroy()
        reader.join(1000)
        if (on && "PRONTO" !in text) Log.w("OlittBloqueio", "root: $text")
        !on || "PRONTO" in text
    }.onFailure { Log.w("OlittBloqueio", "sem root", it) }.getOrDefault(false)
}
