package io.github.hwebuse.shurufa.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphemeUtilsTest {

    @Test
    fun deletesFullEmojiSequencesWithoutLeavingBrokenUnits() {
        // 普通中文与 ASCII
        assertEquals(1, GraphemeUtils.lastGraphemeStart("你好"))
        assertEquals(1, GraphemeUtils.lastGraphemeStart("ab"))

        // 单代理对 Emoji 😀
        val smile = "a😀"
        assertEquals(1, GraphemeUtils.lastGraphemeStart(smile))

        // 肤色修饰 👍🏽
        val thumbSkin = "hi👍🏽"
        assertEquals(2, GraphemeUtils.lastGraphemeStart(thumbSkin))

        // VS16 爱心 ❤️
        val heart = "a❤️"
        assertEquals(1, GraphemeUtils.lastGraphemeStart(heart))

        // 国旗 🇨🇳（成对区域指示符）
        val flag = "go🇨🇳"
        assertEquals(2, GraphemeUtils.lastGraphemeStart(flag))

        // ZWJ 家庭 👨‍👩‍👧‍👦
        val family = "x👨\u200D👩\u200D👧\u200D👦"
        assertEquals(1, GraphemeUtils.lastGraphemeStart(family))
    }

    @Test
    fun pairedPunctuationHelpersWork() {
        assertEquals("（）", GraphemeUtils.pairedExpansion("（"))
        assertEquals("《》", GraphemeUtils.pairedExpansion("《"))
        assertTrue(GraphemeUtils.isEmptyPairAroundCursor("“", "”"))
        assertFalse(GraphemeUtils.isEmptyPairAroundCursor("（", "》"))
    }
}
