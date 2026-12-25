package com.olitt.bloqueio.data

import android.content.Context
import android.util.Log
import com.olitt.bloqueio.dns.BlockList
import java.io.File

enum class Why(val label: String) {
    ADS("Anúncio ou rastreador"), BETS("Aposta"), ADULT("Conteúdo adulto"), MINE("Barrado por você")
}

/** Decide o que passa e o que fica. */
object Filter {
    private class Rules(val lists: List<Pair<Why, BlockList>>, val allowed: Set<String>, val denied: Set<String>)

    @Volatile private var rules = Rules(emptyList(), emptySet(), emptySet())
    /** Muda a cada recarga; quem guarda respostas usa para saber que ficaram velhas. */
    @Volatile var version = 0
        private set
    private val cache = HashMap<Kind, BlockList>()

    fun file(c: Context, k: Kind) = File(c.filesDir, "${k.key}.bin")

    @Synchronized
    fun reload(c: Context, fromDisk: Boolean = false) {
        if (fromDisk) cache.clear()
        val lists = Kind.entries.filter { Prefs.kindOn(c, it) }.map { k ->
            val list = cache.getOrPut(k) {
                runCatching { BlockList.read(file(c, k).inputStream()) }.getOrElse {
                    runCatching { BlockList.read(c.assets.open("${k.key}.bin")) }.getOrElse { e ->
                        Log.e("OlittBloqueio", "Lista ${k.key} não abriu", e)
                        BlockList.EMPTY
                    }
                }
            }
            Why.valueOf(k.name) to list
        }
        rules = Rules(lists, Prefs.allowed(c), Prefs.denied(c))
        version++
    }

    fun check(domain: String): Why? {
        val r = rules
        if (BlockList.matches(domain, r.allowed)) return null
        if (BlockList.matches(domain, r.denied)) return Why.MINE
        return r.lists.firstOrNull { it.second.contains(domain) }?.first
    }

    fun size() = rules.lists.sumOf { it.second.size }
}
