package io.github.hwebuse.shurufa.engine

/**
 * 纯 Kotlin 轻量模糊音扩展器（默认关闭，不改动词库文件）。
 *
 * 支持两组常见开关：
 * - initials：平翘舌互换（z↔zh、c↔ch、s↔sh）
 * - finals：前后鼻音互换（an↔ang、en↔eng、in↔ing）
 * 展开结果严格封顶（≤ 8 个变体），避免拖慢检索。
 */
object FuzzyPinyinExpander {

    const val MAX_VARIANTS = 8

    fun expand(
        rawCode: String,
        fuzzyInitials: Boolean,
        fuzzyFinals: Boolean
    ): List<String> {
        if ((!fuzzyInitials && !fuzzyFinals) || rawCode.length < 2) return emptyList()
        val lower = rawCode.lowercase()
        val syls = PinyinSegmenter.segmentForDisplay(lower)
            .split(' ')
            .filter { it.isNotEmpty() }
        if (syls.isEmpty() || syls.size > 5) return emptyList()

        val perSylOptions = syls.map { syl ->
            syllableVariants(syl, fuzzyInitials, fuzzyFinals)
        }
        if (perSylOptions.all { it.size <= 1 }) return emptyList()

        val out = LinkedHashSet<String>()
        var frontier = listOf("")
        for (opts in perSylOptions) {
            val next = ArrayList<String>(minOf(frontier.size * opts.size, MAX_VARIANTS + 4))
            outer@ for (prefix in frontier) {
                for (opt in opts) {
                    next.add(prefix + opt)
                    if (next.size >= MAX_VARIANTS + 2) break@outer
                }
            }
            frontier = next
        }
        for (cand in frontier) {
            if (cand != lower && cand.isNotEmpty()) {
                out.add(cand)
                if (out.size >= MAX_VARIANTS) break
            }
        }
        return out.toList()
    }

    private fun syllableVariants(
        syl: String,
        fuzzyInitials: Boolean,
        fuzzyFinals: Boolean
    ): List<String> {
        val initialForms = ArrayList<String>(2)
        initialForms.add(syl)
        if (fuzzyInitials) {
            when {
                syl.startsWith("zh") -> initialForms.add("z" + syl.substring(2))
                syl.startsWith("ch") -> initialForms.add("c" + syl.substring(2))
                syl.startsWith("sh") -> initialForms.add("s" + syl.substring(2))
                syl.startsWith("z") && syl.length >= 2 -> initialForms.add("zh" + syl.substring(1))
                syl.startsWith("c") && syl.length >= 2 -> initialForms.add("ch" + syl.substring(1))
                syl.startsWith("s") && syl.length >= 2 -> initialForms.add("sh" + syl.substring(1))
            }
        }

        val results = LinkedHashSet<String>()
        for (form in initialForms) {
            results.add(form)
            if (fuzzyFinals) {
                when {
                    form.endsWith("ang") -> results.add(form.dropLast(1))
                    form.endsWith("eng") -> results.add(form.dropLast(1))
                    form.endsWith("ing") -> results.add(form.dropLast(1))
                    form.endsWith("an") -> results.add(form + "g")
                    form.endsWith("en") -> results.add(form + "g")
                    form.endsWith("in") -> results.add(form + "g")
                }
            }
        }
        return results.filter { it in PinyinSegmenter.SYLLABLE_PREFIXES }.ifEmpty { listOf(syl) }
    }
}
