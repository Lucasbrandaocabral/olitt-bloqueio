package com.olitt.bloqueio.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate

data class Event(val id: Long, val time: Long, val domain: String, val why: Why?, val app: String?, val count: Int)
data class Day(val date: LocalDate, val total: Int, val blocked: Int)
data class Top(val name: String, val count: Int)

/**
 * Contadores e atividade recente. Tudo fica no aparelho: os endereços recentes só
 * na memória, e no banco apenas os totais do que foi barrado nos últimos 30 dias.
 */
class Stats private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "numeros.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE day (day INTEGER PRIMARY KEY, total INTEGER NOT NULL, blocked INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE top (day INTEGER, kind TEXT, name TEXT, n INTEGER NOT NULL, PRIMARY KEY (day, kind, name))")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    private val recent = ArrayDeque<Event>()
    private var nextId = 0L
    private var total = 0
    private var blocked = 0
    private val tops = HashMap<Pair<String, String>, Int>()

    @Synchronized
    fun add(domain: String, why: Why?, app: String?) {
        total++
        if (why != null) {
            blocked++
            tops.merge("dono" to Owners.of(domain), 1, Int::plus)
            if (app != null) tops.merge("app" to app, 1, Int::plus)
        }
        val now = System.currentTimeMillis()
        // O mesmo pedido repetido em seguida (IPv4, IPv6...) vira uma linha só.
        val last = recent.take(12).firstOrNull { it.domain == domain && it.why == why && (it.app == app || it.app == null || app == null) }
        if (last != null) {
            recent.remove(last)
            recent.addFirst(last.copy(time = now, app = app ?: last.app, count = last.count + 1))
        } else {
            recent.addFirst(Event(nextId++, now, domain, why, app, 1))
            if (recent.size > 500) recent.removeLast()
        }
    }

    @Synchronized fun recent(): List<Event> = recent.toList()

    @Synchronized
    fun flush() {
        if (total == 0) return
        val db = writableDatabase
        val today = LocalDate.now().toEpochDay()
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR IGNORE INTO day VALUES (?, 0, 0)", arrayOf(today))
            db.execSQL("UPDATE day SET total = total + ?, blocked = blocked + ? WHERE day = ?", arrayOf(total, blocked, today))
            for ((k, n) in tops) {
                db.execSQL("INSERT OR IGNORE INTO top VALUES (?, ?, ?, 0)", arrayOf(today, k.first, k.second))
                db.execSQL("UPDATE top SET n = n + ? WHERE day = ? AND kind = ? AND name = ?", arrayOf(n, today, k.first, k.second))
            }
            db.execSQL("DELETE FROM day WHERE day < ?", arrayOf(today - 30))
            db.execSQL("DELETE FROM top WHERE day < ?", arrayOf(today - 30))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        total = 0
        blocked = 0
        tops.clear()
    }

    /** Últimos 7 dias, do mais antigo para hoje. */
    fun week(): List<Day> {
        flush()
        val today = LocalDate.now()
        val found = HashMap<Long, Pair<Int, Int>>()
        readableDatabase.rawQuery("SELECT day, total, blocked FROM day WHERE day > ?", arrayOf("${today.toEpochDay() - 7}")).use {
            while (it.moveToNext()) found[it.getLong(0)] = it.getInt(1) to it.getInt(2)
        }
        return (6L downTo 0L).map { back ->
            val d = today.minusDays(back)
            val v = found[d.toEpochDay()] ?: (0 to 0)
            Day(d, v.first, v.second)
        }
    }

    /** Quem mais foi barrado na semana. [kind] é "dono" ou "app". */
    fun top(kind: String, limit: Int = 5): List<Top> {
        val since = LocalDate.now().toEpochDay() - 6
        val sql = "SELECT name, SUM(n) s FROM top WHERE kind = ? AND day >= ? GROUP BY name ORDER BY s DESC LIMIT $limit"
        val out = ArrayList<Top>()
        readableDatabase.rawQuery(sql, arrayOf(kind, "$since")).use { while (it.moveToNext()) out += Top(it.getString(0), it.getInt(1)) }
        return out
    }

    @Synchronized
    fun clear() {
        recent.clear()
        total = 0
        blocked = 0
        tops.clear()
        writableDatabase.execSQL("DELETE FROM day")
        writableDatabase.execSQL("DELETE FROM top")
    }

    companion object {
        @Volatile private var instance: Stats? = null
        fun get(c: Context): Stats = instance ?: synchronized(this) {
            instance ?: Stats(c.applicationContext).also { instance = it }
        }
    }
}

/** Troca o endereço técnico pelo nome de quem está por trás. */
object Owners {
    private val known = mapOf(
        "Google" to "doubleclick.net googlesyndication.com googleadservices.com google-analytics.com app-measurement.com googletagservices.com admob.com 2mdn.net googletagmanager.com crashlytics.com google.com",
        "Facebook" to "an.facebook.com pixel.facebook.com",
        "Amazon" to "amazon-adsystem.com",
        "Unity" to "unityads.unity3d.com", "AppLovin" to "applovin.com applvn.com", "ironSource" to "ironsrc.com ironsrc.mobi supersonicads.com",
        "Criteo" to "criteo.com criteo.net", "Taboola" to "taboola.com taboolasyndication.com", "Outbrain" to "outbrain.com outbrainimg.com zemanta.com",
        "TikTok" to "pangleglobal.com pangle.io analytics.tiktok.com ads.tiktok.com", "Vungle" to "vungle.com liftoff.io", "InMobi" to "inmobi.com inmobicdn.net",
        "Xandr" to "adnxs.com", "Rubicon" to "rubiconproject.com", "PubMatic" to "pubmatic.com", "The Trade Desk" to "adsrvr.org", "Teads" to "teads.tv", "Hotjar" to "hotjar.com", "Comscore" to "scorecardresearch.com", "Chartbeat" to "chartbeat.com chartbeat.net", "Permutive" to "permutive.app permutive.com",
    ).flatMap { (n, ds) -> ds.split(' ').map { it to n } }.toMap()
    private val second = setOf("com", "net", "org", "gov", "bet", "co", "edu", "blog", "ind", "art", "tv")

    fun of(domain: String): String {
        var d = domain
        while (true) {
            known[d]?.let { return it }
            val dot = d.indexOf('.')
            if (dot < 0) break
            d = d.substring(dot + 1)
        }
        val p = domain.split('.')
        val keep = if (p.size > 2 && p.last().length == 2 && p[p.size - 2] in second) 3 else 2
        return p.takeLast(keep).joinToString(".")
    }
}
