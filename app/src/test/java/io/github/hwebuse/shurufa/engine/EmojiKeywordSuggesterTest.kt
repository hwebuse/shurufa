package io.github.hwebuse.shurufa.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiKeywordSuggesterTest {

    @Test
    fun injectsCountryFlagsAndCommonEmojisRightAfterMatchingWord() {
        val jp = EmojiKeywordSuggester.injectEmojiSuggestions(
            ranked = listOf(
                Candidate("日本", "日本", "riben", "pinyin", source = CandidateSource.PINYIN_EXACT),
                Candidate("日苯", "日苯", "riben", "pinyin", source = CandidateSource.PINYIN_EXACT)
            ),
            rawCode = "riben",
            matchedMode = "pinyin"
        )
        assertEquals(listOf("日本", "🇯🇵", "日苯"), jp.map { it.word })

        val heart = EmojiKeywordSuggester.injectEmojiSuggestions(
            ranked = listOf(
                Candidate("新", "新", "xin", "pinyin", source = CandidateSource.PINYIN_EXACT),
                Candidate("心", "心", "xin", "pinyin", source = CandidateSource.PINYIN_EXACT),
                Candidate("信", "信", "xin", "pinyin", source = CandidateSource.PINYIN_EXACT)
            ),
            rawCode = "xin",
            matchedMode = "pinyin"
        )
        assertEquals(listOf("新", "心", "❤️", "💗", "信", "✉️"), heart.map { it.word })
        assertTrue(heart[2].source.isTransientSuggestion())

        val kiss = EmojiKeywordSuggester.injectEmojiSuggestions(
            ranked = listOf(Candidate("吻", "吻", "kqr", "wubi", source = CandidateSource.WUBI_EXACT)),
            rawCode = "kqr",
            matchedMode = "wubi"
        )
        assertEquals(listOf("吻", "💋"), kiss.map { it.word })
    }

    @Test
    fun supportsThreeCodeWubiPrefixAndCapsTotalSuggestions() {
        val agj = EmojiKeywordSuggester.injectEmojiSuggestions(
            ranked = listOf(
                Candidate("蕙", "蕙", "agj", "wubi", source = CandidateSource.WUBI_EXACT),
                Candidate("苹果", "苹果", "agjs", "wubi", wubiSuffix = "s", source = CandidateSource.WUBI_PREFIX),
                Candidate("七星", "七星", "agjt", "wubi", wubiSuffix = "t", source = CandidateSource.WUBI_PREFIX)
            ),
            rawCode = "agj",
            matchedMode = "wubi"
        )
        assertEquals(listOf("蕙", "苹果", "🍎", "七星"), agj.map { it.word })

        val pub = EmojiKeywordSuggester.injectEmojiSuggestions(
            ranked = listOf(
                Candidate("裤子", "裤子", "pubb", "wubi", wubiSuffix = "b", source = CandidateSource.WUBI_PREFIX),
                Candidate("裙子", "裙子", "pubb", "wubi", wubiSuffix = "b", source = CandidateSource.WUBI_PREFIX),
                Candidate("袜子", "袜子", "pubb", "wubi", wubiSuffix = "b", source = CandidateSource.WUBI_PREFIX),
                Candidate("被子", "被子", "pubb", "wubi", wubiSuffix = "b", source = CandidateSource.WUBI_PREFIX),
                Candidate("帽子", "帽子", "pubx", "wubi", wubiSuffix = "x", source = CandidateSource.WUBI_PREFIX)
            ),
            rawCode = "pub",
            matchedMode = "wubi"
        )
        assertEquals(listOf("裤子", "👖", "裙子", "👗", "袜子", "🧦", "被子", "🛏️", "帽子"), pub.map { it.word })
        assertEquals(4, pub.count { it.source == CandidateSource.EMOJI_SUGGEST })
    }

    @Test
    fun skipsPrefixMatchesOnSingleLetterCode() {
        val single = EmojiKeywordSuggester.injectEmojiSuggestions(
            ranked = listOf(Candidate("日本", "日本", "jjsg", "wubi", source = CandidateSource.WUBI_PREFIX)),
            rawCode = "j",
            matchedMode = "wubi"
        )
        assertEquals(listOf("日本"), single.map { it.word })
    }
}
