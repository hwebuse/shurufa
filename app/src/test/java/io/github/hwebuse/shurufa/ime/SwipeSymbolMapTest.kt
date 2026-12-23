package io.github.hwebuse.shurufa.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class SwipeSymbolMapTest {

    @Test
    fun rowCountsAndDefaults_matchSpecAndBaiduReference() {
        val map = SwipeSymbolMap.default()
        assertEquals(10, SwipeSymbolMap.ROW_1_KEYS.size)
        assertEquals(9, SwipeSymbolMap.ROW_2_KEYS.size)
        assertEquals(7, SwipeSymbolMap.ROW_3_KEYS.size)

        // 第一排 1-0
        assertEquals("1234567890", SwipeSymbolMap.ROW_1_KEYS.joinToString("") { map.symbolFor(it, true).orEmpty() })
        // 第二排 @#$%&*()-
        assertEquals("@#$%&*()-", SwipeSymbolMap.ROW_2_KEYS.joinToString("") { map.symbolFor(it, true).orEmpty() })
        // 第三排中文（参考百度手机输入法习惯）
        assertEquals("？", map.symbolFor('z', true))
        assertEquals("：", map.symbolFor('c', true))
        assertEquals("；", map.symbolFor('v', true))
        assertEquals("，", map.symbolFor('n', true))
        assertEquals("。", map.symbolFor('m', true))
        assertEquals("~", map.symbolFor('x', true))
        assertEquals("！", map.symbolFor('b', true))
    }

    @Test
    fun englishMode_convertsFullWidthPunctuationToHalfWidth() {
        val map = SwipeSymbolMap.default()
        assertEquals("?", map.symbolFor('z', false))
        assertEquals(":", map.symbolFor('c', false))
        assertEquals(";", map.symbolFor('v', false))
        assertEquals(",", map.symbolFor('n', false))
        assertEquals(".", map.symbolFor('m', false))
        assertEquals("!", map.symbolFor('b', false))
    }

    @Test
    fun customOverrides_surviveSpecialDelimitersRoundTrip() {
        val original = SwipeSymbolMap.default()
            .withOverride('a', "=")
            .withOverride('s', ",")
            .withOverride('d', ":")
            .withOverride('z', "、")
        val serialized = original.serializeOverrides()
        val restored = SwipeSymbolMap.deserialize(serialized)

        assertEquals("=", restored.symbolFor('a', true))
        assertEquals(",", restored.symbolFor('s', true))
        assertEquals(":", restored.symbolFor('d', true))
        assertEquals("、", restored.symbolFor('z', true))
        assertEquals("/", restored.symbolFor('z', false))
        // Unchanged keys stay at defaults
        assertEquals("1", restored.symbolFor('q', true))
        assertEquals("。", restored.symbolFor('m', true))
    }

    @Test
    fun clearedOverride_persistsAsEmptyAcrossRoundTrip() {
        val cleared = SwipeSymbolMap.default().withOverride('x', "")
        val serialized = cleared.serializeOverrides()
        val restored = SwipeSymbolMap.deserialize(serialized)

        assertEquals("", restored.symbolFor('x', true))
        assertEquals("", restored.symbolFor('x', false))
    }
}
