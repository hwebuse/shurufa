package io.github.hwebuse.shurufa.engine

import kotlin.math.exp
import kotlin.math.ln

/**
 * 纯 Kotlin 离线「上屏后下一词联想」排序器（零 Android 依赖，便于单元测试）。
 *
 * 三层融合策略：
 * 1. 本地用户二元搭配学习（user_dict.db next_word_freq）：选得越多、越近，排名越靠前；
 *    例如默认「你 → 的」在先，只要选择一次「你 → 好」，「好」即刻跃居首位！
 * 2. 只读基础词库前缀续词（pinyin 表中以 prevWord 开头的 2~4 字高频词截取后缀）；
 * 3. 内置高频中文起手字与语气词兜底，保证 100% 离线零联网也自然顺手。
 */
object NextWordPredictor {

    private const val BASE_LOG_SCALE = 10.0
    private const val BASE_DICT_CAP = 110.0
    private const val USER_FREQ_MULTIPLIER = 55.0
    private const val RECENCY_MAX_BOOST = 25.0
    private const val RECENCY_HALF_LIFE_MS = 24.0 * 60.0 * 60.0 * 1000.0 * 3.0 // 3 天半衰期

    private val DEFAULT_PARTICLES = listOf("的", "了", "是", "在", "不", "吗", "吧", "呢", "啊", "呀")

    private val BASE_FOLLOWUPS: Map<String, List<String>> = mapOf(
        "你" to listOf("的", "这", "不", "是", "们", "好", "了", "在", "看", "说", "要", "想"),
        "我" to listOf("的", "们", "也", "不", "是", "在", "就", "想", "要", "去", "觉", "知"),
        "他" to listOf("的", "们", "是", "不", "在", "也", "说", "就", "去", "来", "想", "会"),
        "她" to listOf("的", "们", "是", "不", "在", "也", "说", "就", "去", "来", "想", "会"),
        "它" to listOf("的", "们", "是", "不", "在", "也", "会", "能", "就"),
        "这" to listOf("个", "样", "是", "些", "种", "里", "么", "次", "边", "就"),
        "那" to listOf("个", "就", "是", "样", "么", "些", "里", "好", "行", "边"),
        "好" to listOf("的", "吧", "吗", "啊", "呀", "像", "吃", "看", "玩", "多", "久"),
        "不" to listOf("是", "会", "能", "要", "知", "好", "错", "行", "用", "然"),
        "是" to listOf("的", "不", "啊", "吧", "吗", "我", "你", "他", "这", "那"),
        "在" to listOf("哪", "这", "那", "吗", "家", "做", "干", "呢", "忙"),
        "有" to listOf("点", "没", "人", "时", "什", "些", "空", "个", "道", "趣"),
        "没" to listOf("有", "事", "关", "想", "问", "空", "错", "去", "法"),
        "会" to listOf("不", "的", "去", "来", "有", "说", "做", "很"),
        "想" to listOf("去", "吃", "要", "法", "你", "说", "看", "问", "买"),
        "要" to listOf("不", "去", "是", "吃", "买", "看", "做", "的"),
        "去" to listOf("哪", "吧", "了", "玩", "看", "吃", "买", "找", "做"),
        "来" to listOf("了", "吧", "找", "看", "吃", "玩", "到", "回"),
        "说" to listOf("的", "了", "啊", "吗", "啥", "什", "好", "得", "话"),
        "看" to listOf("看", "到", "了", "着", "起", "下", "完", "来", "吧"),
        "谢" to listOf("谢", "了", "你", "啦", "哈"),
        "谢谢" to listOf("你", "啦", "哈", "呀", "老板", "大佬"),
        "你好" to listOf("呀", "啊", "吗", "请问", "这边", "可以"),
        "晚" to listOf("安", "上", "饭", "点", "了"),
        "早" to listOf("安", "上", "饭", "点", "啊"),
        "们" to listOf("都", "也", "在", "去", "是", "就", "这", "的"),
        "真" to listOf("的", "好", "棒", "是", "强", "香", "快", "多"),
        "太" to listOf("好", "棒", "强", "多", "贵", "慢", "快", "赞"),
        "很" to listOf("好", "多", "快", "强", "难", "长", "大", "小"),
        "都" to listOf("是", "有", "不", "很", "在", "行", "好", "可以"),
        "请" to listOf("问", "稍", "假", "客", "进", "看", "把", "帮"),
        "明" to listOf("天", "白", "年", "显", "早", "晚"),
        "今" to listOf("天", "晚", "年", "早", "后"),
        "昨" to listOf("天", "晚", "日")
    )

    fun recencyBoost(lastUsedTs: Long, nowMs: Long): Double {
        if (lastUsedTs <= 0L || nowMs <= lastUsedTs) {
            return if (lastUsedTs > 0L) RECENCY_MAX_BOOST else 0.0
        }
        val ageMs = (nowMs - lastUsedTs).toDouble()
        return RECENCY_MAX_BOOST * exp(-0.693147 * ageMs / RECENCY_HALF_LIFE_MS)
    }

    /**
     * 融合基础词库续词、内置高频词与本地用户二元搭配，返回按动态得分降序排列的联想词列表（简体）。
     */
    fun rank(
        prevWord: String,
        dictFollowups: List<Pair<String, Long>>,
        userBigrams: List<Pair<String, Pair<Int, Long>>>,
        maxResults: Int = 14,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        val baseScores = LinkedHashMap<String, Double>()
        val userFreqs = HashMap<String, Int>()
        val userLastTs = HashMap<String, Long>()

        // 1. 内置高频起手字（让“你”默认排“的 这 不 是 们 好 了 …”）
        BASE_FOLLOWUPS[prevWord]?.forEachIndexed { idx, w ->
            val score = (105.0 - idx * 3.0).coerceAtLeast(45.0)
            baseScores[w] = maxOf(baseScores[w] ?: 0.0, score)
        }

        // 2. 基础词库前缀续词（对数归一化，封顶避免压制用户学习）
        for ((word, weight) in dictFollowups) {
            if (word.isEmpty() || word.length > 4) continue
            val norm = (ln(1.0 + weight.coerceAtLeast(0L).toDouble()) * BASE_LOG_SCALE)
                .coerceAtMost(BASE_DICT_CAP)
            baseScores[word] = maxOf(baseScores[word] ?: 0.0, norm)
        }

        // 3. 本地用户二元搭配学习（选得越多、越近，权重越高）
        for ((word, stat) in userBigrams) {
            if (word.isEmpty() || word.length > 6) continue
            val (freq, ts) = stat
            if (freq <= 0) continue
            baseScores.putIfAbsent(word, 0.0)
            userFreqs[word] = maxOf(userFreqs[word] ?: 0, freq)
            userLastTs[word] = maxOf(userLastTs[word] ?: 0L, ts)
        }

        // 4. 兜底常见语气/助词，确保联想条不会太空
        if (baseScores.size < maxResults) {
            DEFAULT_PARTICLES.forEachIndexed { idx, p ->
                baseScores.putIfAbsent(p, (36.0 - idx * 2.0).coerceAtLeast(10.0))
            }
        }

        return baseScores.entries
            .map { (word, base) ->
                val freq = userFreqs[word] ?: 0
                val ts = userLastTs[word] ?: 0L
                val finalScore = base + freq * USER_FREQ_MULTIPLIER + recencyBoost(ts, nowMs)
                Triple(word, finalScore, freq)
            }
            .sortedWith(
                compareByDescending<Triple<String, Double, Int>> { it.second }
                    .thenByDescending { it.third }
                    .thenBy { it.first.length }
            )
            .take(maxResults)
            .map { it.first }
    }
}
