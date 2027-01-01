package io.github.hwebuse.shurufa.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PinyinSentenceComposerTest {

    private val miniDict = mapOf(
        "jintian" to ("今天" to 50000L),
        "hen" to ("很" to 40000L),
        "kaixin" to ("开心" to 35000L),
        "women" to ("我们" to 90000L),
        "de" to ("的" to 300000L),
        "jin" to ("今" to 10000L),
        "tian" to ("天" to 45000L),
        "kai" to ("开" to 30000L),
        "xin" to ("心" to 35000L)
    )

    @Test
    fun composesMultiWordSentencePreferringLongerWords() {
        val result = PinyinSentenceComposer.compose("jintianhenkaixin") { miniDict[it] }
        assertNotNull(result)
        assertEquals("今天很开心", result?.first)
    }

    @Test
    fun skipsSingleExactWordOrIncompletePrefix() {
        assertNull(PinyinSentenceComposer.compose("jintian") { miniDict[it] })
        assertNull(PinyinSentenceComposer.compose("jintianh") { miniDict[it] })
    }
}
