package com.olitt.bloqueio.dns

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * Lista de endereços guardada como números de 64 bits em ordem: 100 mil endereços
 * ocupam menos de 1 MB e a busca leva microssegundos.
 */
class BlockList(private val exact: LongArray, private val networks: LongArray) {
    val size get() = exact.size + networks.size

    fun contains(domain: String): Boolean {
        if (exact.binarySearch(hash(domain)) >= 0) return true
        var d = domain
        while (true) {
            if (networks.binarySearch(hash(d)) >= 0) return true
            val dot = d.indexOf('.')
            if (dot < 0) return false
            d = d.substring(dot + 1)
        }
    }

    companion object {
        val EMPTY = BlockList(LongArray(0), LongArray(0))

        fun hash(s: String): Long {
            var h = -0x340d631b7bdddcdbL // FNV-1a
            for (c in s) h = (h xor c.code.toLong()) * 0x100000001b3L
            return h
        }

        fun read(input: InputStream): BlockList = DataInputStream(input.buffered(1 shl 16)).use { d ->
            if (d.readInt() != 0x4F4C4231) throw IOException("lista inválida")
            val a = d.readInt()
            val b = d.readInt()
            if (a !in 0..2_000_000 || b !in 0..100_000) throw IOException("lista inválida")
            val bytes = ByteArray((a + b) * 8)
            d.readFully(bytes)
            val all = LongArray(a + b).also { ByteBuffer.wrap(bytes).asLongBuffer().get(it) }
            BlockList(all.copyOfRange(0, a), all.copyOfRange(a, a + b))
        }

        /** [domain] é [rule] ou fica dentro dela. */
        fun matches(domain: String, rules: Set<String>): Boolean {
            if (rules.isEmpty()) return false
            var d = domain
            while (true) {
                if (d in rules) return true
                val dot = d.indexOf('.')
                if (dot < 0) return false
                d = d.substring(dot + 1)
            }
        }
    }
}
