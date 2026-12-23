package io.github.hwebuse.shurufa.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinyinSegmenterTest {

    @Test
    fun validPinyinAndPrefixes_areDetectedAccurately() {
        assertTrue(PinyinSegmenter.isValidPinyinOrPrefix("nihao"))
        assertTrue(PinyinSegmenter.isValidPinyinOrPrefix("niha"))
        assertTrue(PinyinSegmenter.isValidPinyinOrPrefix("zhon"))
        assertTrue(PinyinSegmenter.isValidPinyinOrPrefix("zhongguo"))
        assertTrue(PinyinSegmenter.isValidPinyinOrPrefix("shur"))
        assertTrue(PinyinSegmenter.isValidPinyinOrPrefix("nv"))
        assertTrue(PinyinSegmenter.isValidPinyinOrPrefix("lv"))
        assertTrue(PinyinSegmenter.isValidPinyinOrPrefix("xian"))
    }

    @Test
    fun pureWubiCodes_doNotConflictWithPinyin() {
        assertFalse(PinyinSegmenter.isValidPinyinOrPrefix("ggtt"))
        assertFalse(PinyinSegmenter.isValidPinyinOrPrefix("wqiy"))
        assertFalse(PinyinSegmenter.isValidPinyinOrPrefix("qwer"))
        assertFalse(PinyinSegmenter.isValidPinyinOrPrefix("wqvb"))
        assertFalse(PinyinSegmenter.isValidPinyinOrPrefix("ntcy"))
    }

    @Test
    fun segmentForDisplay_separatesSyllablesClearly() {
        assertEquals("ni hao", PinyinSegmenter.segmentForDisplay("nihao"))
        assertEquals("zhong guo", PinyinSegmenter.segmentForDisplay("zhongguo"))
        assertEquals("shu ru fa", PinyinSegmenter.segmentForDisplay("shurufa"))
        assertEquals("ni ha", PinyinSegmenter.segmentForDisplay("niha"))
    }
}
