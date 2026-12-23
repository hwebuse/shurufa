package io.github.hwebuse.shurufa.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WubiCodeSynthesizerTest {

    private val fullCodes = mapOf(
        '你' to "wqiy",
        '好' to "vbg",
        '中' to "khk",
        '国' to "lgyi",
        '人' to "wwww",
        '大' to "dddd",
        '模' to "sajd",
        '型' to "gajf",
        '输' to "lwgj",
        '入' to "tyi",
        '法' to "ifcy"
    )

    @Test
    fun synthesizePhraseCode_followsStandard86Rules() {
        // 2 字：各取前 2 码
        assertEquals("wqvb", WubiCodeSynthesizer.synthesizePhraseCode("你好") { fullCodes[it] })
        // 3 字：前 2 字首码 + 末字前 2 码
        assertEquals("ltif", WubiCodeSynthesizer.synthesizePhraseCode("输入法") { fullCodes[it] })
        assertEquals("dsga", WubiCodeSynthesizer.synthesizePhraseCode("大模型") { fullCodes[it] })
        // 4 字及以上：前 3 字首码 + 末字首码
        assertEquals("klwk", WubiCodeSynthesizer.synthesizePhraseCode("中国人中") { fullCodes[it] })
    }

    @Test
    fun synthesizePhraseCode_returnsNullWhenAnyCharMissing() {
        assertNull(WubiCodeSynthesizer.synthesizePhraseCode("你X") { fullCodes[it] })
        assertNull(WubiCodeSynthesizer.synthesizePhraseCode("你") { fullCodes[it] })
    }

    @Test
    fun level1ShortCodes_hasAll25Letters() {
        assertEquals(25, WubiCodeSynthesizer.LEVEL_1_SHORT_CODES.size)
        assertEquals("一", WubiCodeSynthesizer.LEVEL_1_SHORT_CODES["g"])
        assertEquals("在", WubiCodeSynthesizer.LEVEL_1_SHORT_CODES["d"])
        assertEquals("我", WubiCodeSynthesizer.LEVEL_1_SHORT_CODES["q"])
        assertNull(WubiCodeSynthesizer.LEVEL_1_SHORT_CODES["z"])
    }
}
