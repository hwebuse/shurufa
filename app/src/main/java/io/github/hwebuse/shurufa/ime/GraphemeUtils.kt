package io.github.hwebuse.shurufa.ime

/**
 * Unicode 字素簇（Grapheme Cluster）退格边界计算工具。
 *
 * - Android 运行时优先接入 android.icu.text.BreakIterator.getCharacterInstance()；
 * - 纯 Kotlin 兜底规则同时支持代理对 Emoji、肤色修饰符、变体选择符、国旗成对区域指示符与 ZWJ 组合表情，
 *   既避免退格留下半个码点，也便于无 Robolectric 的纯 JVM 单元测试。
 */
object GraphemeUtils {

    private val PAIRED_PUNCT_MAP = mapOf(
        "（" to "（）",
        "《" to "《》",
        "“" to "“”",
        "‘" to "‘’",
        "【" to "【】",
        "(" to "()",
        "[" to "[]"
    )

    private val EMPTY_PAIRS = PAIRED_PUNCT_MAP.values.toSet()

    fun pairedExpansion(ch: String): String? = PAIRED_PUNCT_MAP[ch]

    fun isEmptyPairAroundCursor(beforeOne: String, afterOne: String): Boolean =
        beforeOne.isNotEmpty() && afterOne.isNotEmpty() && (beforeOne + afterOne) in EMPTY_PAIRS

    fun lastGraphemeStart(
        text: String,
        icuPreceding: ((String, Int) -> Int)? = null
    ): Int {
        if (text.isEmpty()) return 0
        if (icuPreceding != null) {
            val idx = icuPreceding(text, text.length)
            if (idx in 0 until text.length) return idx
        }
        return lastGraphemeStartPureKotlin(text)
    }

    /**
     * 纯 Kotlin Unicode 字素簇反向边界计算（覆盖 ZWJ / 肤色 / VS16 / 组合音标 / 国旗双字母）。
     */
    internal fun lastGraphemeStartPureKotlin(text: String): Int {
        val len = text.length
        if (len == 0) return 0
        var i = len

        // 1. 先回退一个基础码点，并吞掉其前附的 VS16 / 组合标记 / 肤色修饰符
        fun prevCp(end: Int): Pair<Int, Int>? {
            if (end <= 0) return null
            val cp = Character.codePointBefore(text, end)
            return cp to (end - Character.charCount(cp))
        }

        // 处理成对国旗（偶数个连续 Regional Indicator U+1F1E6..U+1F1FF）
        val tail = prevCp(i) ?: return 0
        if (isRegionalIndicator(tail.first)) {
            var count = 1
            var cursor = tail.second
            while (cursor > 0) {
                val p = prevCp(cursor) ?: break
                if (isRegionalIndicator(p.first)) {
                    count++
                    cursor = p.second
                } else {
                    break
                }
            }
            val take = if (count % 2 == 0) 2 else 1
            return (i - take * 2).coerceAtLeast(0)
        }

        // 正常反向吞并字素簇：Extend / Variation Selector / Skin Tone / ZWJ 链接序列
        i = tail.second
        var curCp = tail.first
        while (i > 0) {
            if (isExtender(curCp)) {
                val p = prevCp(i) ?: break
                i = p.second
                curCp = p.first
                continue
            }
            val p = prevCp(i) ?: break
            if (p.first == ZWJ) {
                val beforeZwj = prevCp(p.second) ?: break
                i = beforeZwj.second
                curCp = beforeZwj.first
                continue
            }
            break
        }
        return i.coerceIn(0, len)
    }

    private const val ZWJ = 0x200D

    private fun isRegionalIndicator(cp: Int): Boolean = cp in 0x1F1E6..0x1F1FF

    private fun isExtender(cp: Int): Boolean =
        cp == 0xFE0F || // VS16
            cp == 0xFE0E || // VS15
            cp == 0x20E3 || // Combining enclosing keycap
            cp in 0x1F3FB..0x1F3FF || // Skin tone modifiers
            cp in 0x0300..0x036F || // Combining diacritical marks
            cp in 0xE0020..0xE007F // Tag sequences (subdivision flags)
}
