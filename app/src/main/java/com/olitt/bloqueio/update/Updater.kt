package com.olitt.bloqueio.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.olitt.bloqueio.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Procura versões novas nos Releases do GitHub (tags "teste-N") e instala.
 * - Com root: instala sozinho, sem tocar em nada.
 * - Sem root: abre a tela de confirmação do Android (um toque).
 */
object Updater {
    /** Repositório público onde ficam os APKs. */
    const val REPO = "Lucasbrandaocabral/olitt-bloqueio"
    private const val API = "https://api.github.com/repos/$REPO/releases?per_page=10"

    data class Release(val build: Int, val name: String, val apkUrl: String)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val progress: Float) : State
        data object Installing : State
        data object NeedsPermission : State
        data class Error(val message: String) : State
    }

    val state = MutableStateFlow<State>(State.Idle)

    val currentBuild: Int get() = BuildConfig.VERSION_CODE
    val currentName: String get() = BuildConfig.VERSION_NAME

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun fetchLatest(): Release? {
        val request = Request.Builder().url(API).header("Accept", "application/vnd.github+json").build()
        http.newCall(request).execute().use { r ->
            if (r.code == 404) throw IOException("repositório não encontrado ou privado")
            if (!r.isSuccessful) throw IOException("GitHub respondeu ${r.code}")
            val releases = JSONArray(r.body?.string() ?: "[]")
            var best: Release? = null
            for (i in 0 until releases.length()) {
                val rel = releases.getJSONObject(i)
                if (rel.optBoolean("draft")) continue
                val build = rel.optString("tag_name").substringAfterLast('-').toIntOrNull() ?: continue
                val assets = rel.optJSONArray("assets") ?: continue
                var url: String? = null
                for (j in 0 until assets.length()) {
                    val asset = assets.getJSONObject(j)
                    if (asset.optString("name").endsWith(".apk")) {
                        url = asset.optString("browser_download_url")
                        break
                    }
                }
                if (url == null) continue
                val current = best
                if (current == null || build > current.build) best = Release(build, rel.optString("name"), url)
            }
            return best
        }
    }

    /** Devolve a versão nova, se houver. Atualiza [state]. */
    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        state.value = State.Checking
        try {
            val latest = fetchLatest()
            if (latest != null && latest.build > currentBuild) {
                state.value = State.Available(latest)
                latest
            } else {
                state.value = State.UpToDate
                null
            }
        } catch (e: Exception) {
            android.util.Log.w("OlittBloqueio", "atualização", e)
            state.value = State.Error("Não deu para procurar agora. Veja a internet e tente de novo.")
            null
        }
    }

    suspend fun downloadAndInstall(ctx: Context, release: Release) = withContext(Dispatchers.IO) {
        try {
            val apk = File(ctx.cacheDir, "olitt-bloqueio-update.apk")
            download(release.apkUrl, apk)
            state.value = State.Installing

            // Com root, instala sem perguntar. Se der certo, o Android fecha e reabre o app.
            if (RootShell.available() && RootShell.installApk(apk)) return@withContext

            if (!ctx.packageManager.canRequestPackageInstalls()) {
                state.value = State.NeedsPermission
                return@withContext
            }
            installWithSession(ctx, apk)
        } catch (e: Exception) {
            state.value = State.Error("Falha ao atualizar: ${e.message}")
        }
    }

    /** Abre a tela do Android para permitir que o app instale atualizações. */
    fun openInstallPermission(ctx: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(intent) }
    }

    private fun download(url: String, dest: File) {
        state.value = State.Downloading(0f)
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("download falhou (${r.code})")
            val body = r.body ?: throw IOException("download vazio")
            val total = body.contentLength()
            body.byteStream().use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) state.value = State.Downloading(done.toFloat() / total)
                    }
                }
            }
        }
    }

    private fun installWithSession(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("olitt-bloqueio.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(
                ctx, sessionId, Intent(ctx, InstallReceiver::class.java), flags
            )
            session.commit(pending.intentSender)
        }
    }
}
