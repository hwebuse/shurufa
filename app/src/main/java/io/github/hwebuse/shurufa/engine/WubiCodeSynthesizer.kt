package io.github.hwebuse.shurufa.engine

/**
 * 标准 86 五笔规则工具：
 * 1. 一级简码 25 字权威表（用于简码保护）
 * 2. 自造多字词五笔编码自动合成（严格遵循 SPEC.md 3.2）
 */
object WubiCodeSynthesizer {

    val LEVEL_1_SHORT_CODES: Map<String, String> = mapOf(
        "a" to "工", "b" to "了", "c" to "以", "d" to "在", "e" to "有",
        "f" to "地", "g" to "一", "h" to "上", "i" to "不", "j" to "是",
        "k" to "中", "l" to "国", "m" to "同", "n" to "民", "o" to "为",
        "p" to "这", "q" to "我", "r" to "的", "s" to "要", "t" to "和",
        "u" to "产", "v" to "发", "w" to "人", "x" to "经", "y" to "主"
    )

    /**
     * 按标准 86 五笔规则合成多字词编码：
     * - 2 字词：各取全码前 2 码
     * - 3 字词：前 2 字各取第 1 码 + 末字全码前 2 码
     * - 4 字及以上词：前 3 字各取第 1 码 + 末字第 1 码
     * 仅当所有单字均存在有效五笔编码且长度满足要求时才返回结果。
     */
    fun synthesizePhraseCode(word: String, fullCodeLookup: (Char) -> String?): String? {
        if (word.length < 2) return null
        val codes = ArrayList<String>(word.length)
        for (ch in word) {
            val fc = fullCodeLookup(ch)?.lowercase() ?: return null
            if (fc.isEmpty() || fc.any { it !in 'a'..'y' }) return null
            codes.add(fc)
        }
        return when (codes.size) {
            2 -> {
                if (codes[0].length < 2 || codes[1].length < 2) return null
                codes[0].substring(0, 2) + codes[1].substring(0, 2)
            }
            3 -> {
                if (codes[2].length < 2) return null
                "${codes[0][0]}${codes[1][0]}${codes[2].substring(0, 2)}"
            }
            else -> {
                val last = codes.last()
                "${codes[0][0]}${codes[1][0]}${codes[2][0]}${last[0]}"
            }
        }
    }
}
