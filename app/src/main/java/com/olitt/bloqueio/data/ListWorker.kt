package com.olitt.bloqueio.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.olitt.bloqueio.dns.BlockList
import com.olitt.bloqueio.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Baixa listas novas, prontas, do repositório da Olitt (duas vezes por semana). */
class ListWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = if (update(applicationContext)) Result.success() else Result.retry()

    companion object {
        private const val URL = "https://github.com/${Updater.REPO}/releases/download/listas/"
        private val http = OkHttpClient.Builder().callTimeout(90, TimeUnit.SECONDS).build()

        suspend fun update(c: Context): Boolean = withContext(Dispatchers.IO) {
            runCatching {
                // Só troca depois que todas baixaram e abriram direito.
                val ready = Kind.entries.map { k ->
                    val tmp = File(c.cacheDir, "${k.key}.tmp")
                    http.newCall(Request.Builder().url("$URL${k.key}.bin").build()).execute().use { r ->
                        if (!r.isSuccessful) throw IOException("lista ${r.code}")
                        tmp.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
                    }
                    val bundled = BlockList.read(c.assets.open("${k.key}.bin")).size
                    if (BlockList.read(tmp.inputStream()).size < bundled / 2) throw IOException("lista incompleta")
                    k to tmp
                }
                ready.forEach { (k, tmp) -> tmp.copyTo(Filter.file(c, k), overwrite = true); tmp.delete() }
                Prefs.setListsAt(c, System.currentTimeMillis())
                Filter.reload(c, fromDisk = true)
            }.isSuccess
        }

        fun schedule(c: Context) {
            val request = PeriodicWorkRequestBuilder<ListWorker>(3, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("listas", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
