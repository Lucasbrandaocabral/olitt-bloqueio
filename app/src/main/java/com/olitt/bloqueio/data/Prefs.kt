package com.olitt.bloqueio.data

import android.content.Context
import android.content.SharedPreferences

/** O que dá para barrar. */
enum class Kind(val key: String, val title: String, val text: String) {
    ADS("anuncios", "Anúncios e rastreadores", "Propaganda em sites, jogos e apps"),
    BETS("bets", "Bets e cassinos", "Casas de aposta, inclusive as .bet.br"),
    ADULT("adulto", "Conteúdo adulto", "Pornografia. Liga também a busca segura do Google"),
}

object Prefs {
    private fun sp(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences("olitt", Context.MODE_PRIVATE)

    fun welcomed(c: Context) = sp(c).getBoolean("welcomed", false)
    fun setWelcomed(c: Context) = sp(c).edit().putBoolean("welcomed", true).apply()

    /** A pessoa quer a proteção ligada (vale depois de reiniciar o celular). */
    fun enabled(c: Context) = sp(c).getBoolean("enabled", false)
    fun setEnabled(c: Context, on: Boolean) = sp(c).edit().putBoolean("enabled", on).apply()

    fun pausedUntil(c: Context) = sp(c).getLong("paused_until", 0)
    fun setPausedUntil(c: Context, t: Long) = sp(c).edit().putLong("paused_until", t).apply()

    /** Modo casa: filtrar os outros aparelhos do Wi-Fi; [homeRoot] atende também o roteador. */
    fun home(c: Context) = sp(c).getBoolean("home", false)
    fun setHome(c: Context, on: Boolean) = sp(c).edit().putBoolean("home", on).apply()
    fun homeRoot(c: Context) = sp(c).getBoolean("home_root", false)
    fun setHomeRoot(c: Context, on: Boolean) = sp(c).edit().putBoolean("home_root", on).apply()

    fun kindOn(c: Context, k: Kind) = sp(c).getBoolean("kind_${k.key}", k == Kind.ADS)
    fun setKind(c: Context, k: Kind, on: Boolean) = sp(c).edit().putBoolean("kind_${k.key}", on).apply()

    private fun set(c: Context, key: String): Set<String> = sp(c).getStringSet(key, emptySet())!!.toSet()

    /** Apps que ficam fora do filtro. */
    fun freeApps(c: Context) = set(c, "free_apps")
    fun setFreeApps(c: Context, v: Set<String>) = sp(c).edit().putStringSet("free_apps", v).apply()

    fun allowed(c: Context) = set(c, "allowed")
    fun denied(c: Context) = set(c, "denied")

    /** Regra da pessoa para um endereço: liberar (true), barrar (false) ou nenhuma (null). */
    fun setRule(c: Context, domain: String, allow: Boolean?) = sp(c).edit()
        .putStringSet("allowed", if (allow == true) allowed(c) + domain else allowed(c) - domain)
        .putStringSet("denied", if (allow == false) denied(c) + domain else denied(c) - domain)
        .apply()

    fun listsAt(c: Context) = sp(c).getLong("lists_at", 0)
    fun setListsAt(c: Context, t: Long) = sp(c).edit().putLong("lists_at", t).apply()
}
