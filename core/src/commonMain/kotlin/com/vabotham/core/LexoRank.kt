package com.vabotham.core

/** Base-62 lexicographical fractional indexing. */
object LexoRank {
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
    private const val BASE = 62
    private const val MAX_LEN = 256

    private fun digitIndex(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'A'..'Z' -> 10 + (c - 'A')
        in 'a'..'z' -> 36 + (c - 'a')
        else -> -1
    }

    fun isValidRank(rank: String): Boolean {
        if (rank.isEmpty() || rank.length > MAX_LEN || rank.last() == ALPHABET[0]) return false
        for (c in rank) if (digitIndex(c) < 0) return false
        return true
    }

    fun initialRanks(count: Int): List<String> {
        if (count <= 0) return emptyList()
        val out = ArrayList<String>(count)
        var prev: String? = null
        repeat(count) {
            val next = rankBetween(prev, null)
            out.add(next)
            prev = next
        }
        return out
    }

    fun rankBetween(beforeOpt: String?, afterOpt: String?): String {
        val a = beforeOpt?.takeIf { it.isNotEmpty() } ?: ""
        val b = afterOpt?.takeIf { it.isNotEmpty() } ?: ""
        if (a.isNotEmpty() && !isValidRank(a)) {
            throw KntException("invalid_rank_order", "invalid lower rank bound")
        }
        if (b.isNotEmpty() && !isValidRank(b)) {
            throw KntException("invalid_rank_order", "invalid upper rank bound")
        }
        if (a.isNotEmpty() && b.isNotEmpty() && a >= b) {
            throw KntException("invalid_rank_order", "lower bound must be strictly less than upper bound")
        }
        val out = StringBuilder()
        for (i in 0 until MAX_LEN) {
            val lo = if (i < a.length) digitIndex(a[i]) else 0
            val hi = if (i < b.length) digitIndex(b[i]) else BASE
            if (lo == hi) {
                out.append(ALPHABET[lo])
                continue
            }
            if (hi - lo > 1) {
                val mid = lo + (hi - lo) / 2
                out.append(ALPHABET[mid])
                return out.toString()
            }
            out.append(ALPHABET[lo])
            if (i + 1 < b.length) {
                val nextLo = if (i + 1 < a.length) digitIndex(a[i + 1]) else 0
                val mid = nextLo + (BASE - nextLo) / 2
                if (mid > 0 && mid < BASE && (i + 1 >= a.length || mid > nextLo)) {
                    out.append(ALPHABET[mid])
                    return out.toString()
                }
            }
        }
        throw KntException("invalid_rank_order", "rank precision exhausted")
    }
}
