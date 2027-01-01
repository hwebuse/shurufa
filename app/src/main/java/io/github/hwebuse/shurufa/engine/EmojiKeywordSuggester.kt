package io.github.hwebuse.shurufa.engine

/**
 * 纯离线中文词条 → Emoji / 国旗 联想引擎（主数据源为随 base_dict.db 构建的 unicode-org/cldr-json
 * 官方中文注释表 5,463 词，覆盖全部常用词与全球国旗；此处仅保留少量高频中文习惯与网络口语微调）。
 *
 * 仅不抢占汉字首选，不写入词频库或自造词库，密码框熔断期间严禁调用。
 */
object EmojiKeywordSuggester {

    /** 对少数常用词的首选顺序优化及 CLDR 未收录的中文口语补充 */
    private val SLANG_OVERRIDES: Map<String, List<String>> = mapOf(
        "苹果" to listOf("🍎", "🍏"),
        "吻" to listOf("💋", "😘"),
        "亲吻" to listOf("💋", "😘"),
        "裤子" to listOf("👖", "🩳"),
        "被子" to listOf("🛏️"),
        "心" to listOf("❤️", "💗"),
        "爱心" to listOf("❤️", "🫶"),
        "笑" to listOf("😄", "😂"),
        "笑死" to listOf("🤣", "😂"),
        "钱" to listOf("💰", "💵"),
        "发财" to listOf("💰", "🧧"),
        "红包" to listOf("🧧"),
        "比心" to listOf("🫶", "💗"),
        "么么" to listOf("😘"),
        "么么哒" to listOf("😘"),
        "吹牛" to listOf("🐮"),
        "加油" to listOf("💪", "🔥"),
        "牛" to listOf("👍", "🐮"),
        "棒" to listOf("👍", "💯"),
        "没问题" to listOf("👌"),
        "搞定" to listOf("✅"),
        "好哒" to listOf("👌"),
        "早安" to listOf("☀️"),
        "晚安" to listOf("🌙", "😴"),
        "你好" to listOf("👋", "😊"),
        "无语" to listOf("😑", "🙄"),
        "白眼" to listOf("🙄"),
        "委屈" to listOf("🥺"),
        "尴尬" to listOf("😅"),
        "过年" to listOf("🧨", "🧧"),
        "中秋" to listOf("🥮", "🌕"),
        "一家人" to listOf("👨‍👩‍👧‍👦")
    )

    fun emojisFor(word: String, dbLookup: (String) -> List<String>): List<String> =
        SLANG_OVERRIDES[word] ?: dbLookup(word)

    /**
     * 在已排序候选中为前 [scanLimit] 个精确词或前缀/简拼词插入关联 Emoji/国旗（最多插入 [maxTotal] 个）：
     * - 精确匹配词最多跟 2 个（如「心」→ ❤️ 💗）；
     * - 2~3 码五笔/拼音前缀及简拼词最多跟 1 个（如 agj → 苹果s 🍎、pub → 裤子b 👖 裙子b 👗），
     *   无需关闭「四码唯一自动上屏」即可在 3 码时直接点选 Emoji/国旗。
     */
    fun injectEmojiSuggestions(
        ranked: List<Candidate>,
        rawCode: String,
        matchedMode: String,
        scanLimit: Int = 8,
        maxTotal: Int = 4,
        dbLookup: (String) -> List<String> = { emptyList() }
    ): List<Candidate> {
        if (ranked.isEmpty() || maxTotal <= 0) return ranked
        val allowPrefix = rawCode.length >= 2
        val out = ArrayList<Candidate>(ranked.size + maxTotal)
        val addedEmojis = HashSet<String>()
        var scanned = 0
        for (c in ranked) {
            out.add(c)
            if (scanned >= scanLimit || addedEmojis.size >= maxTotal) continue
            val isExact = c.source == CandidateSource.WUBI_EXACT || c.source == CandidateSource.PINYIN_EXACT
            val isEligiblePrefix = allowPrefix && (
                c.source == CandidateSource.WUBI_PREFIX ||
                    c.source == CandidateSource.PINYIN_PREFIX ||
                    c.source == CandidateSource.PINYIN_ABBR
                )
            if (!isExact && !isEligiblePrefix) continue
            scanned++
            val emojis = emojisFor(c.word, dbLookup)
            if (emojis.isEmpty()) continue
            val perWordLimit = if (isExact) 2 else 1
            var insertedForWord = 0
            for (emoji in emojis) {
                if (insertedForWord >= perWordLimit || addedEmojis.size >= maxTotal) break
                if (addedEmojis.add(emoji)) {
                    out.add(
                        Candidate(
                            word = emoji,
                            displayWord = emoji,
                            code = rawCode,
                            matchedMode = matchedMode,
                            wubiHint = null,
                            wubiSuffix = null,
                            source = CandidateSource.EMOJI_SUGGEST
                        )
                    )
                    insertedForWord++
                }
            }
        }
        return out
    }
}
