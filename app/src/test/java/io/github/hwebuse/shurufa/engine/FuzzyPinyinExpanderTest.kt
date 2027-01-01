package io.github.hwebuse.shurufa.engine

import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzyPinyinExpanderTest {

    @Test
    fun expandsInitialAndFinalFuzzyVariantsWithinCap() {
        val initials = FuzzyPinyinExpander.expand("zhidao", fuzzyInitials = true, fuzzyFinals = false)
        assertTrue(initials.contains("zidao"))

        val finals = FuzzyPinyinExpander.expand("fangan", fuzzyInitials = false, fuzzyFinals = true)
        assertTrue(finals.contains("fangang") || finals.contains("fanan"))

        val both = FuzzyPinyinExpander.expand("zhangsan", fuzzyInitials = true, fuzzyFinals = true)
        assertTrue(both.size <= FuzzyPinyinExpander.MAX_VARIANTS)
        assertTrue(both.contains("zangsan") || both.contains("zhansan"))
    }

    @Test
    fun returnsEmptyWhenDisabled() {
        assertTrue(FuzzyPinyinExpander.expand("zhidao", fuzzyInitials = false, fuzzyFinals = false).isEmpty())
    }
}
