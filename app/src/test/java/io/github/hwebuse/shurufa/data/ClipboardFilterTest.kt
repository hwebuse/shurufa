package io.github.hwebuse.shurufa.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardFilterTest {

    @Test
    fun sensitiveFlags_detectedAcrossApi31AndApi33() {
        assertFalse(ClipboardFilter.isSensitiveFlag(null, null))
        assertFalse(ClipboardFilter.isSensitiveFlag(false, false))
        assertTrue(ClipboardFilter.isSensitiveFlag(true, false))
        assertTrue(ClipboardFilter.isSensitiveFlag(null, true))
    }

    @Test
    fun shouldRecord_rejectsPasswordSensitiveAndBlank() {
        assertFalse(ClipboardFilter.shouldRecord("secret", isPasswordField = true, isSensitive = false))
        assertFalse(ClipboardFilter.shouldRecord("secret", isPasswordField = false, isSensitive = true))
        assertFalse(ClipboardFilter.shouldRecord("", isPasswordField = false, isSensitive = false))
        assertFalse(ClipboardFilter.shouldRecord("   \n\t ", isPasswordField = false, isSensitive = false))
        assertTrue(ClipboardFilter.shouldRecord("正常文本", isPasswordField = false, isSensitive = false))
    }

    @Test
    fun normalizeForStorage_capsExtremelyLongEntries() {
        val huge = "a".repeat(ClipboardFilter.MAX_ENTRY_LENGTH + 500)
        assertEquals(ClipboardFilter.MAX_ENTRY_LENGTH, ClipboardFilter.normalizeForStorage(huge).length)
    }
}
