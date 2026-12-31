package com.vabotham.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UuidAndRankParityTest {
    @Test
    fun uuidV7IsValidUniqueAndOrdered() {
        val ids = List(200) { UuidV7.generate() }
        assertEquals(200, ids.toSet().size)
        ids.forEach { id ->
            assertEquals(36, id.length)
            assertEquals('7', id[14])
            assertTrue(id[19] in "89ab", "bad variant in $id")
            assertTrue(UuidV7.isValid(id))
        }
        assertEquals(ids.sorted(), ids)
        assertTrue(UuidV7.isValid("018f9f8a-7b3c-7abc-8def-0123456789ab"))
        assertFalse(UuidV7.isValid("not-a-uuid"))
        assertFalse(UuidV7.isValid("550e8400e29b41d4a716446655440000"))
    }

    @Test
    fun lexoRankOrderAnd500Inserts() {
        val ranks = ArrayList(LexoRank.initialRanks(3))
        assertTrue(ranks[0] < ranks[1] && ranks[1] < ranks[2])
        repeat(500) { i ->
            when (i % 3) {
                0 -> {
                    val mid = LexoRank.rankBetween(ranks[0], ranks[1])
                    assertTrue(ranks[0] < mid && mid < ranks[1])
                    ranks.add(1, mid)
                }
                1 -> {
                    val pre = LexoRank.rankBetween(null, ranks.first())
                    assertTrue(pre < ranks.first())
                    ranks.add(0, pre)
                }
                else -> {
                    val post = LexoRank.rankBetween(ranks.last(), null)
                    assertTrue(ranks.last() < post)
                    ranks.add(post)
                }
            }
        }
        assertEquals(ranks.size, ranks.toSet().size)
        for (i in 0 until ranks.lastIndex) assertTrue(ranks[i] < ranks[i + 1])
        assertFailsWith<KntException> { LexoRank.rankBetween("b", "a") }
        assertFailsWith<KntException> { LexoRank.rankBetween("invalid!", null) }
        assertEquals("invalid_rank_order", assertFailsWith<KntException> { LexoRank.rankBetween("b", "a") }.code)
        assertFalse(LexoRank.isValidRank(""))
        assertFalse(LexoRank.isValidRank("0"))
    }
}
