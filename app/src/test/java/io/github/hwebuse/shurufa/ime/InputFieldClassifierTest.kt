package io.github.hwebuse.shurufa.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputFieldClassifierTest {

    @Test
    fun textPasswordVariants_triggerPrivacyMeltdown() {
        val types = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        )
        for (t in types) {
            val profile = InputFieldClassifier.classify(t, EditorInfo.IME_ACTION_DONE)
            assertTrue("Expected password meltdown for $t", profile.isPassword)
            assertEquals(InputFieldClassifier.LayoutMode.QWERTY, profile.initialLayout)
        }
    }

    @Test
    fun numericPassword_triggersMeltdownAndNumericLayout() {
        val t = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        val profile = InputFieldClassifier.classify(t, EditorInfo.IME_ACTION_DONE)
        assertTrue(profile.isPassword)
        assertEquals(InputFieldClassifier.LayoutMode.NUMERIC, profile.initialLayout)
    }

    @Test
    fun normalTextAndEmail_doNotTriggerMeltdown() {
        val normal = InputFieldClassifier.classify(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEND)
        assertFalse(normal.isPassword)
        assertEquals(InputFieldClassifier.LayoutMode.QWERTY, normal.initialLayout)
        assertEquals("发送", normal.actionLabel)
        assertTrue(normal.performsEditorAction)

        val email = InputFieldClassifier.classify(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            EditorInfo.IME_ACTION_SEARCH
        )
        assertFalse(email.isPassword)
        assertEquals("搜索", email.actionLabel)
    }

    @Test
    fun numberAndPhone_selectNumericLayout() {
        val num = InputFieldClassifier.classify(InputType.TYPE_CLASS_NUMBER, EditorInfo.IME_ACTION_NEXT)
        assertFalse(num.isPassword)
        assertEquals(InputFieldClassifier.LayoutMode.NUMERIC, num.initialLayout)
        assertEquals("下一项", num.actionLabel)

        val phone = InputFieldClassifier.classify(InputType.TYPE_CLASS_PHONE, EditorInfo.IME_ACTION_GO)
        assertFalse(phone.isPassword)
        assertEquals(InputFieldClassifier.LayoutMode.NUMERIC, phone.initialLayout)
        assertEquals("前往", phone.actionLabel)
    }

    @Test
    fun noEnterActionFlag_forcesNewline() {
        val profile = InputFieldClassifier.classify(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION
        )
        assertFalse(profile.performsEditorAction)
        assertEquals("换行", profile.actionLabel)
    }
}
