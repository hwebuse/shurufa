package io.github.hwebuse.shurufa.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NextWordPredictorTest {

    @Test
    fun rank_initialOrderPutsDeFirstForNi() {
        val list = NextWordPredictor.rank(
            prevWord = "你",
            dictFollowups = listOf("们" to 21386L, "好" to 725L),
            userBigrams = emptyList(),
            nowMs = 10_000_000L
        )
        assertEquals("的", list.first())
        assertTrue(list.contains("好"))
        assertTrue(list.contains("们"))
    }

    @Test
    fun rank_selectingNiHaoPromotesHaoImmediately() {
        val now = 10_000_000L
        val list = NextWordPredictor.rank(
            prevWord = "你",
            dictFollowups = listOf("们" to 21386L, "好" to 725L),
            userBigrams = listOf("好" to (1 to now)),
            nowMs = now
        )
        assertEquals("好", list.first())
    }

    @Test
    fun rank_customNewFollowupOvertakesDefaultAfterTwoUses() {
        val now = 10_000_000L
        val list = NextWordPredictor.rank(
            prevWord = "你",
            dictFollowups = listOf("们" to 21386L, "好" to 725L),
            userBigrams = listOf("棒" to (2 to now)),
            nowMs = now
        )
        assertEquals("棒", list.first())
    }

    @Test
    fun rank_higherFreqWordOvertakesEarlierChoice() {
        val now = 10_000_000L
        val list = NextWordPredictor.rank(
            prevWord = "你",
            dictFollowups = listOf("们" to 21386L, "好" to 725L),
            userBigrams = listOf(
                "好" to (1 to now),
                "们" to (2 to now)
            ),
            nowMs = now
        )
        assertEquals("们", list.first())
        assertEquals("好", list[1])
    }

    @Test
    fun rank_fillsWithDefaultParticlesForUnknownWord() {
        val list = NextWordPredictor.rank(
            prevWord = "火星",
            dictFollowups = emptyList(),
            userBigrams = emptyList(),
            maxResults = 8,
            nowMs = 10_000_000L
        )
        assertEquals(8, list.size)
        assertTrue(list.contains("的"))
    }
}
