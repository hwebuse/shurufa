package io.github.hwebuse.shurufa.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateRankerTest {

    @Test
    fun mixedMode_prioritizesWubiBeforePinyin() {
        val candidates = listOf(
            Candidate("无比", "无比", "wubi", "pinyin", baseWeight = 50000L, source = CandidateSource.PINYIN_EXACT),
            Candidate("五笔", "五笔", "wubi", "wubi", baseWeight = 200L, source = CandidateSource.WUBI_EXACT)
        )
        val ranked = CandidateRanker.rank("wubi", candidates, QueryOptions(mode = InputMode.MIXED), nowMs = 1_000_000L)
        assertEquals("五笔", ranked[0].word)
        assertEquals("无比", ranked[1].word)
    }

    @Test
    fun dynamicFreq_promotesSelectedCandidateQuickly() {
        val now = 10_000_000_000L
        val candidates = listOf(
            Candidate("的", "的", "de", "pinyin", baseWeight = 318825L, source = CandidateSource.PINYIN_EXACT),
            Candidate("得", "得", "de", "pinyin", baseWeight = 134479L, userFreq = 1, lastUsedTs = now, source = CandidateSource.PINYIN_EXACT)
        )
        val ranked = CandidateRanker.rank("de", candidates, QueryOptions(mode = InputMode.PINYIN), nowMs = now)
        assertEquals("得", ranked[0].word)
    }

    @Test
    fun level1Protection_keepsShortCodeFirstUnlessPinned() {
        val now = 10_000_000_000L
        val candidates = listOf(
            Candidate("一", "一", "g", "wubi", baseWeight = 100L, source = CandidateSource.WUBI_EXACT),
            Candidate("王", "王", "g", "wubi", baseWeight = 1000L, userFreq = 5, lastUsedTs = now, source = CandidateSource.WUBI_EXACT)
        )
        val protectedRank = CandidateRanker.rank("g", candidates, QueryOptions(mode = InputMode.MIXED, protectLevel1 = true), nowMs = now)
        assertEquals("一", protectedRank[0].word)

        val pinnedCandidates = listOf(
            Candidate("一", "一", "g", "wubi", baseWeight = 100L, source = CandidateSource.WUBI_EXACT),
            Candidate("王", "王", "g", "wubi", baseWeight = 1000L, pinned = true, source = CandidateSource.WUBI_EXACT)
        )
        val pinnedRank = CandidateRanker.rank("g", pinnedCandidates, QueryOptions(mode = InputMode.MIXED, protectLevel1 = true), nowMs = now)
        assertEquals("王", pinnedRank[0].word)
    }

    @Test
    fun prefixDynamicFreqAndPin_reorderWithinPrefixWithoutHijackingExact() {
        val now = 10_000_000_000L
        val freqCandidates = listOf(
            Candidate("精确词", "精确词", "wqv", "wubi", baseWeight = 500L, source = CandidateSource.WUBI_EXACT),
            Candidate("你好", "你好", "wqvb", "wubi", wubiSuffix = "b", baseWeight = 5000L, source = CandidateSource.WUBI_PREFIX),
            Candidate("爸妈", "爸妈", "wqvc", "wubi", wubiSuffix = "c", baseWeight = 1000L, userFreq = 2, lastUsedTs = now, source = CandidateSource.WUBI_PREFIX)
        )
        val freqRank = CandidateRanker.rank("wqv", freqCandidates, QueryOptions(mode = InputMode.WUBI), nowMs = now)
        assertEquals(listOf("精确词", "爸妈", "你好"), freqRank.map { it.word })

        val pinnedPrefixCandidates = listOf(
            Candidate("精确词", "精确词", "wqv", "wubi", baseWeight = 500L, source = CandidateSource.WUBI_EXACT),
            Candidate("你好", "你好", "wqvb", "wubi", wubiSuffix = "b", baseWeight = 5000L, userFreq = 10, lastUsedTs = now, source = CandidateSource.WUBI_PREFIX),
            Candidate("爸妈", "爸妈", "wqvc", "wubi", wubiSuffix = "c", baseWeight = 100L, pinned = true, source = CandidateSource.WUBI_PREFIX)
        )
        val pinRank = CandidateRanker.rank("wqv", pinnedPrefixCandidates, QueryOptions(mode = InputMode.WUBI), nowMs = now)
        assertEquals(listOf("精确词", "爸妈", "你好"), pinRank.map { it.word })
    }
}
