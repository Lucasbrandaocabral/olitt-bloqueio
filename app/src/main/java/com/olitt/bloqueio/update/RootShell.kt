package com.olitt.bloqueio.update

import java.io.File
import java.util.concurrent.TimeUnit

/** Comandos como root (só funciona em aparelhos com root). */
object RootShell {

    fun run(command: String, timeoutSeconds: Long = 60): Boolean = try {
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor(timeoutSeconds, TimeUnit.SECONDS) && process.exitValue() == 0
    } catch (e: Exception) {
        false
    }

    fun available(): Boolean = run("id", 15)

    /** Instala o APK sem pedir confirmação. O app é fechado e reaberto pelo Android. */
    fun installApk(apk: File): Boolean {
        val tmp = "/data/local/tmp/olitt-bloqueio-update.apk"
        return run("cp '${apk.absolutePath}' $tmp && chmod 644 $tmp && pm install -r $tmp", 180)
    }
}
