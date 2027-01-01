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
        assertEquals(listOf("新", "心", "❤️", "💗", "信"), heart.map { it.word })
        assertTrue(heart[2].source.isTransientSuggestion())

        val apple = EmojiKeywordSuggester.injectEmojiSuggestions(
            ranked = listOf(Candidate("苹果", "苹果", "pingguo", "pinyin", source = CandidateSource.PINYIN_EXACT)),
            rawCode = "pingguo",
            matchedMode = "pinyin"
        )
        assertEquals(listOf("苹果", "🍎"), apple.map { it.word })
    }

    @Test
    fun skipsPrefixMatchesAndCapsTotalSuggestions() {
        val prefixOnly = EmojiKeywordSuggester.injectEmojiSuggestions(
            ranked = listOf(Candidate("日本", "日本", "riben", "wubi", source = CandidateSource.WUBI_PREFIX)),
            rawCode = "rib",
            matchedMode = "wubi"
        )
        assertEquals(listOf("日本"), prefixOnly.map { it.word })

        val many = EmojiKeywordSuggester.injectEmojiSuggestions(
            ranked = listOf(
                Candidate("心", "心", "x", "pinyin", source = CandidateSource.PINYIN_EXACT),
                Candidate("笑", "笑", "x", "pinyin", source = CandidateSource.PINYIN_EXACT)
            ),
            rawCode = "x",
            matchedMode = "pinyin"
        )
        assertEquals(2, many.count { it.source == CandidateSource.EMOJI_SUGGEST })
    }
}
