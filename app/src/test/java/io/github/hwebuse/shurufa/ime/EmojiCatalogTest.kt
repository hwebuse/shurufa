package io.github.hwebuse.shurufa.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiCatalogTest {

    @Test
    fun allCategories_nonEmptyAndUniquePerCategory() {
        for (cat in EmojiCatalog.EMOJI_CATEGORIES + EmojiCatalog.SYMBOL_CATEGORIES) {
            assertTrue("Empty category: ${cat.id}", cat.items.isNotEmpty())
            assertEquals("Duplicate item in category: ${cat.id}", cat.items.toSet().size, cat.items.size)
        }
    }

    @Test
    fun commonHyphenAndUnderscore_existInSymbols() {
        val cn = EmojiCatalog.SYMBOL_CATEGORIES.first { it.id == "sym_cn" }.items
        val en = EmojiCatalog.SYMBOL_CATEGORIES.first { it.id == "sym_en" }.items
        assertTrue("-" in en && "_" in en)
        assertTrue("－" in cn && "＿" in cn)
    }
}
