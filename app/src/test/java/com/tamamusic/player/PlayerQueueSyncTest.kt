package com.tamamusic.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerQueueSyncTest {

    private fun applied(current: List<String>, moves: List<Pair<Int, Int>>): List<String> {
        val working = current.toMutableList()
        moves.forEach { (from, to) -> working.add(to, working.removeAt(from)) }
        return working
    }

    @Test
    fun identityNeedsNoMoves() {
        assertTrue(permutationMoves(listOf("a", "b", "c"), listOf("a", "b", "c")).isEmpty())
    }

    @Test
    fun movesProduceTargetOrder() {
        val current = listOf("a", "b", "c", "d")
        val target = listOf("d", "a", "c", "b")
        assertEquals(target, applied(current, permutationMoves(current, target)))
    }

    @Test
    fun reversalProducesTargetOrder() {
        val current = listOf("a", "b", "c")
        val target = current.reversed()
        assertEquals(target, applied(current, permutationMoves(current, target)))
    }

    @Test
    fun mismatchedIdsProduceNoMoves() {
        assertTrue(permutationMoves(listOf("a", "b"), listOf("a", "x")).isEmpty())
        assertTrue(permutationMoves(listOf("a", "b"), listOf("a")).isEmpty())
        assertTrue(permutationMoves(emptyList(), emptyList()).isEmpty())
    }
}
