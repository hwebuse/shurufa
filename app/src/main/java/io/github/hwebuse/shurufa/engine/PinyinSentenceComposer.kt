package io.github.hwebuse.shurufa.engine

import kotlin.math.ln

/**
 * 纯 Kotlin 离线拼音长句整句拼打器（零 Android 依赖，便于单元测试）。
 *
 * 当用户输入 2~8 个完整音节的连续拼音（如 jintianhenkaixin）且词库无整词收录时，
 * 按音节边界做 DP 最长词组合，返回 1 条自然整句候选（如 “今天很开心”）。
 */
object PinyinSentenceComposer {

    private const val MAX_SYLLABLES = 8
    private const val MAX_WORD_SYLLABLES = 5
    private const val MULTI_SYLLABLE_BONUS = 190.0

    fun splitFullSyllables(rawCode: String): List<String>? {
        val s = rawCode.lowercase()
        if (s.length < 2) return null
        val seg = PinyinSegmenter.segmentForDisplay(s)
        val parts = seg.split(' ').filter { it.isNotEmpty() }
        if (parts.size !in 2..MAX_SYLLABLES) return null
        // 要求每个片段都是完整合法音节（避免对半截未完拼音强行组句）
        if (parts.any { it !in PinyinSegmenter.ALL_SYLLABLES }) return null
        return parts
    }

    /**
     * @param lookupTop 返回该拼音串对应的最高权名词条 (word, weight)
     */
    fun compose(
        rawCode: String,
        lookupTop: (String) -> Pair<String, Long>?
    ): Pair<String, Long>? {
        val lower = rawCode.lowercase()
        val syls = splitFullSyllables(lower) ?: return null
        // 若完整编码本身已直接命中词库（如 jintian -> 今天），跳过拆拼避免重复候选
        if (lookupTop(lower) != null) return null
        val m = syls.size
        val bestScore = DoubleArray(m + 1) { Double.NEGATIVE_INFINITY }
        val bestText = arrayOfNulls<String>(m + 1)
        val bestMinWeight = LongArray(m + 1) { 0L }
        val bestSegCount = IntArray(m + 1) { 0 }
        bestScore[0] = 0.0
        bestText[0] = ""
        bestMinWeight[0] = Long.MAX_VALUE

        val codeCache = HashMap<String, Pair<String, Long>?>()

        for (i in 0 until m) {
            if (bestScore[i].isInfinite()) continue
            val maxEnd = (i + MAX_WORD_SYLLABLES).coerceAtMost(m)
            for (end in (i + 1)..maxEnd) {
                // 不允许用单个跨整句的词充当整句结果（整词已由 PINYIN_EXACT 覆盖）
                if (i == 0 && end == m) continue
                val key = buildString {
                    for (k in i until end) append(syls[k])
                }
                val hit = codeCache.getOrPut(key) { lookupTop(key) } ?: continue
                val span = end - i
                val segScore = ln(1.0 + hit.second.coerceAtLeast(1L).toDouble()) * 100.0 +
                    (span - 1) * MULTI_SYLLABLE_BONUS
                val candidateScore = bestScore[i] + segScore
                if (candidateScore > bestScore[end]) {
                    bestScore[end] = candidateScore
                    bestText[end] = bestText[i].orEmpty() + hit.first
                    bestMinWeight[end] = minOf(bestMinWeight[i], hit.second.coerceAtLeast(1L))
                    bestSegCount[end] = bestSegCount[i] + 1
                }
            }
        }

        val sentence = bestText[m] ?: return null
        if (bestSegCount[m] < 2 || sentence.isEmpty()) return null
        val weight = bestMinWeight[m].takeIf { it != Long.MAX_VALUE } ?: 1L
        return sentence to weight
    }
}
