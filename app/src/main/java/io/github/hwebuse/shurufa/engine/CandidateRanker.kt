package io.github.hwebuse.shurufa.engine

import kotlin.math.exp
import kotlin.math.ln

/**
 * 候选项动态排序器（纯 Kotlin，零 Android 依赖，便于单元测试）。
 *
 * 排序公式（SPEC.md 3.2）：
 *   finalScore = normBaseWeight + userFreq * freqMultiplier + recencyBoost(lastUsedTs)
 *   其中 normBaseWeight = ln(1 + baseWeight) * 100，既严格保持基础词库单调排序，
 *   又避免高频词（如 jieba 的“的”=318825）压制用户动态调频响应速度。
 */
object CandidateRanker {

    private const val BASE_LOG_SCALE = 100.0
    private const val DEFAULT_FREQ_MULTIPLIER = 220.0
    private const val RECENCY_MAX_BOOST = 120.0
    private const val RECENCY_HALF_LIFE_MS = 24.0 * 60.0 * 60.0 * 1000.0 * 3.0 // 3 天半衰期

    fun recencyBoost(lastUsedTs: Long, nowMs: Long): Double {
        if (lastUsedTs <= 0L || nowMs <= lastUsedTs) {
            return if (lastUsedTs > 0L) RECENCY_MAX_BOOST else 0.0
        }
        val ageMs = (nowMs - lastUsedTs).toDouble()
        return RECENCY_MAX_BOOST * exp(-0.693147 * ageMs / RECENCY_HALF_LIFE_MS)
    }

    fun rank(
        rawCode: String,
        candidates: List<Candidate>,
        options: QueryOptions,
        nowMs: Long = System.currentTimeMillis()
    ): List<Candidate> {
        if (candidates.isEmpty()) return emptyList()

        val dynamicItems = candidates.filter { it.source == CandidateSource.DYNAMIC_TIME }
        val normalItems = if (dynamicItems.isEmpty()) candidates else candidates.filter { it.source != CandidateSource.DYNAMIC_TIME }

        // 1. 先按 word 去重，优先保留五笔精确/置顶/更高基础权重的条目，并补齐 wubiHint
        val merged = LinkedHashMap<String, Candidate>()
        for (item in normalItems) {
            val existing = merged[item.word]
            if (existing == null) {
                merged[item.word] = item.copy(
                    finalScore = computeScore(item, nowMs)
                )
            } else {
                val pickNew = shouldReplace(existing, item, nowMs)
                val winner = if (pickNew) item else existing
                val other = if (pickNew) existing else item
                val mergedFreq = maxOf(existing.userFreq, item.userFreq)
                val mergedTs = maxOf(existing.lastUsedTs, item.lastUsedTs)
                val mergedPinned = existing.pinned || item.pinned
                val mergedHint = winner.wubiHint ?: other.wubiHint
                val mergedSuffix = if (winner.source == CandidateSource.WUBI_PREFIX) winner.wubiSuffix else null
                val updated = winner.copy(
                    userFreq = mergedFreq,
                    lastUsedTs = mergedTs,
                    pinned = mergedPinned,
                    wubiHint = mergedHint,
                    wubiSuffix = mergedSuffix
                )
                merged[item.word] = updated.copy(finalScore = computeScore(updated, nowMs))
            }
        }

        // 2. 分层排序：非前缀置顶 > 来源优先级 > 前缀内置顶 > 动态分
        //    （前缀置顶仅在前缀候选组内排最前，避免 4 码置顶词抢占 2/3 码精确命中首选）
        val sorted = merged.values.sortedWith(
            compareByDescending<Candidate> { it.pinned && !it.source.isPrefix() }
                .thenBy { sourceTier(it.source, options.mode) }
                .thenByDescending { it.pinned }
                .thenByDescending { it.finalScore }
                .thenBy { it.word.length }
        ).toMutableList()

        // 3. 五笔简码首选保护（不影响用户手动置顶词）
        if (options.mode != InputMode.PINYIN && sorted.isNotEmpty() && !sorted[0].pinned) {
            val lower = rawCode.lowercase()
            if (options.protectLevel1 && lower.length == 1) {
                val lockedWord = WubiCodeSynthesizer.LEVEL_1_SHORT_CODES[lower]
                if (lockedWord != null) {
                    val idx = sorted.indexOfFirst { it.word == lockedWord }
                    if (idx > 0) {
                        val locked = sorted.removeAt(idx)
                        sorted.add(0, locked)
                    }
                }
            } else if (options.protectLevel2 && lower.length == 2) {
                // 锁定当前 2 码基础词库权重最高的五笔词在首位
                val topBaseWubi = sorted
                    .filter { it.source == CandidateSource.WUBI_EXACT }
                    .maxByOrNull { it.baseWeight }
                if (topBaseWubi != null) {
                    val idx = sorted.indexOfFirst { it.word == topBaseWubi.word }
                    if (idx > 0) {
                        val locked = sorted.removeAt(idx)
                        sorted.add(0, locked)
                    }
                }
            }
        }

        if (dynamicItems.isNotEmpty()) {
            val existingWords = sorted.mapTo(HashSet(sorted.size)) { it.word }
            val uniqueDynamic = dynamicItems.filter { it.word !in existingWords }
            if (uniqueDynamic.isNotEmpty()) {
                val insertAt = if (sorted.isEmpty()) 0 else 1
                sorted.addAll(insertAt, uniqueDynamic)
            }
        }

        return sorted.take(options.maxResults)
    }

    private fun computeScore(c: Candidate, nowMs: Long): Double =
        ln(1.0 + c.baseWeight.coerceAtLeast(0L).toDouble()) * BASE_LOG_SCALE +
            c.userFreq * DEFAULT_FREQ_MULTIPLIER +
            recencyBoost(c.lastUsedTs, nowMs)

    private fun sourceTier(source: CandidateSource, mode: InputMode): Int {
        return when (mode) {
            InputMode.WUBI -> when (source) {
                CandidateSource.WUBI_EXACT -> 0
                CandidateSource.WUBI_WILDCARD -> 1
                CandidateSource.USER_PHRASE -> 1
                CandidateSource.WUBI_PREFIX -> 2
                CandidateSource.PINYIN_EXACT -> 3
                CandidateSource.PINYIN_SENTENCE -> 3
                else -> 4
            }
            InputMode.PINYIN -> when (source) {
                CandidateSource.PINYIN_EXACT -> 0
                CandidateSource.USER_PHRASE -> 0
                CandidateSource.PINYIN_SENTENCE -> 1
                CandidateSource.PINYIN_ABBR -> 2
                CandidateSource.PINYIN_PREFIX -> 3
                else -> 4
            }
            InputMode.MIXED -> when (source) {
                // 混输铁律：同编码下五笔命中优先，拼音命中紧随其后，整句紧跟精确词之后
                CandidateSource.WUBI_EXACT -> 0
                CandidateSource.WUBI_WILDCARD -> 1
                CandidateSource.PINYIN_EXACT -> 2
                CandidateSource.USER_PHRASE -> 2
                CandidateSource.PINYIN_SENTENCE -> 3
                CandidateSource.WUBI_PREFIX -> 4
                CandidateSource.PINYIN_ABBR -> 5
                CandidateSource.PINYIN_PREFIX -> 6
                CandidateSource.DYNAMIC_TIME -> 7
                CandidateSource.EMOJI_SUGGEST -> 8
            }
        }
    }

    private fun CandidateSource.isPrefix(): Boolean =
        this == CandidateSource.WUBI_PREFIX || this == CandidateSource.PINYIN_PREFIX

    private fun shouldReplace(existing: Candidate, incoming: Candidate, nowMs: Long): Boolean {
        if (incoming.pinned != existing.pinned) return incoming.pinned
        val tNew = sourceTier(incoming.source, InputMode.MIXED)
        val tOld = sourceTier(existing.source, InputMode.MIXED)
        if (tNew != tOld) return tNew < tOld
        return computeScore(incoming, nowMs) > computeScore(existing, nowMs)
    }
}
