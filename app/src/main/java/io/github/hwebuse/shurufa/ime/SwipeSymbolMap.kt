package io.github.hwebuse.shurufa.ime

/**
 * 26 键上滑符号映射（参考百度手机输入法 26 键布局习惯，并支持自定义覆盖）。
 *
 * - 第一排 Q~P (10 键): 1 2 3 4 5 6 7 8 9 0
 * - 第二排 A~L (9 键):  @ # $ % & * ( ) -
 * - 第三排 Z~M (7 键):  中文 ？ ~ ： ； ！ ， 。（英文自动切换为半角 ? ~ : ; ! , .）
 *   其中 Z→？、C→：、V→；、N→，、M→。 与百度手机输入法习惯对齐。
 *   中文双引号 “ ” 作为 C / V 键的长按快捷字符提供，同时将在阶段 3 符号面板收录。
 */
data class SwipeSymbolMap(
    private val rawMap: Map<Char, String> = DEFAULT_MAP
) {
    fun symbolFor(key: Char, chineseMode: Boolean): String? {
        val sym = rawMap[key.lowercaseChar()] ?: return null
        return if (chineseMode) sym else toHalfWidth(sym)
    }

    fun rawSymbolFor(key: Char): String? = rawMap[key.lowercaseChar()]

    fun withOverride(key: Char, symbol: String): SwipeSymbolMap {
        val lower = key.lowercaseChar()
        if (lower !in 'a'..'z') return this
        val cleaned = symbol.replace("\n", "").replace("\r", "").take(2)
        val next = rawMap.toMutableMap()
        // 显式写入空字符串以持久化“清除默认符号”操作
        next[lower] = cleaned
        return SwipeSymbolMap(next)
    }

    fun customOverridesOnly(): Map<Char, String> =
        rawMap.filter { (k, v) -> DEFAULT_MAP[k] != v }

    fun serializeOverrides(): String =
        customOverridesOnly()
            .entries
            .sortedBy { it.key }
            .joinToString("\n") { (k, v) -> "$k=$v" }

    companion object {
        val ROW_1_KEYS = listOf('q', 'w', 'e', 'r', 't', 'y', 'u', 'i', 'o', 'p')
        val ROW_2_KEYS = listOf('a', 's', 'd', 'f', 'g', 'h', 'j', 'k', 'l')
        val ROW_3_KEYS = listOf('z', 'x', 'c', 'v', 'b', 'n', 'm')

        val DEFAULT_MAP: Map<Char, String> = linkedMapOf(
            // 第一排：数字 1-0
            'q' to "1",
            'w' to "2",
            'e' to "3",
            'r' to "4",
            't' to "5",
            'y' to "6",
            'u' to "7",
            'i' to "8",
            'o' to "9",
            'p' to "0",
            // 第二排：常用符号
            'a' to "@",
            's' to "#",
            'd' to "$",
            'f' to "%",
            'g' to "&",
            'h' to "*",
            'j' to "(",
            'k' to ")",
            'l' to "-",
            // 第三排：高频标点（参考百度输入法）
            'z' to "？",
            'x' to "~",
            'c' to "：",
            'v' to "；",
            'b' to "！",
            'n' to "，",
            'm' to "。"
        )

        /** 长按扩展字符（例如中文引号放置于 C / V 键，不占用第三排 7 个上滑槽位） */
        val LONG_PRESS_SECONDARY: Map<Char, String> = mapOf(
            'c' to "“",
            'v' to "”"
        )

        fun default(): SwipeSymbolMap = SwipeSymbolMap(DEFAULT_MAP)

        fun deserialize(serialized: String?): SwipeSymbolMap {
            if (serialized.isNullOrBlank()) return default()
            val merged = DEFAULT_MAP.toMutableMap()
            serialized.lineSequence().forEach { line ->
                // 使用 key=value\n 格式，允许 value 为空（表示清除）或包含 = , : 等任意符号
                if (line.length >= 2 && line[1] == '=') {
                    val key = line[0].lowercaseChar()
                    if (key in 'a'..'z') {
                        val value = line.substring(2).trimEnd('\r').take(2)
                        merged[key] = value
                    }
                }
            }
            return SwipeSymbolMap(merged)
        }

        fun toHalfWidth(text: String): String = buildString(text.length) {
            for (ch in text) {
                append(
                    when (ch) {
                        '，' -> ','
                        '。' -> '.'
                        '？' -> '?'
                        '！' -> '!'
                        '：' -> ':'
                        '；' -> ';'
                        '、' -> '/'
                        '（' -> '('
                        '）' -> ')'
                        '“', '”' -> '"'
                        '‘', '’' -> '\''
                        '～' -> '~'
                        '　' -> ' '
                        else -> ch
                    }
                )
            }
        }
    }
}
