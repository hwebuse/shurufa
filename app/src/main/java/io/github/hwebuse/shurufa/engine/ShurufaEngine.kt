package io.github.hwebuse.shurufa.engine

import android.content.Context
import io.github.hwebuse.shurufa.data.BaseDictHelper
import io.github.hwebuse.shurufa.data.UserDictHelper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shurufa 核心离线输入引擎（动静双库 + 五拼混输 + 动态调频 + 自造词 + OpenCC 简繁）。
 * 严守隐私红线：全程 100% 本地 SQLite，零联网；密码框熔断期间上层不会调用本引擎查询或写入。
 */
class ShurufaEngine(context: Context) {

    private val appContext = context.applicationContext
    val baseDict = BaseDictHelper(appContext)
    val userDict = UserDictHelper(appContext)
    val openCc = OpenCcConverter()

    private val warmedUp = AtomicBoolean(false)
    private val wubiHintCache = object : LinkedHashMap<String, String>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 1024
    }
    private val nextWordDictCache = object : LinkedHashMap<String, List<Pair<String, Long>>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Pair<String, Long>>>?): Boolean = size > 64
    }
    private val emojiLookupCache = object : LinkedHashMap<String, List<String>>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?): Boolean = size > 512
    }

    fun warmUp() {
        if (warmedUp.get()) return
        baseDict.ensureOpen()
        // 触发可写库建表
        userDict.readableDatabase
        if (!openCc.isLoaded) {
            runCatching {
                appContext.assets.open("opencc/STPhrases.txt").use { phrases ->
                    appContext.assets.open("opencc/STCharacters.txt").use { chars ->
                        openCc.loadFromStreams(phrases, chars)
                    }
                }
            }
        }
        warmedUp.set(true)
    }

    fun close() {
        baseDict.close()
        userDict.close()
    }

    fun query(rawCodeInput: String, options: QueryOptions): LookupResult {
        val rawCode = rawCodeInput.lowercase()
        if (rawCode.isEmpty()) {
            return LookupResult(rawCode = "", displayComposing = "", candidates = emptyList())
        }

        val collected = ArrayList<Candidate>(64)
        val userExactMap = HashMap<String, UserFreqRecord>()

        val modesForUser = when (options.mode) {
            InputMode.WUBI -> listOf("wubi")
            InputMode.PINYIN -> listOf("pinyin")
            InputMode.MIXED -> listOf("wubi", "pinyin")
        }
        val exactUsers = userDict.queryExact(modesForUser, rawCode)
        for (rec in exactUsers) {
            userExactMap["${rec.mode}:${rec.word}"] = rec
        }

        // 0. 自定义快捷短语命中
        for (phrase in userDict.queryCustomPhrases(rawCode)) {
            collected.add(
                Candidate(
                    word = phrase,
                    displayWord = formatDisplay(phrase, options.traditionalMode),
                    code = rawCode,
                    matchedMode = "wubi",
                    pinned = true,
                    source = CandidateSource.USER_PHRASE,
                    isUserCreated = true
                )
            )
        }

        // 1. 五笔检索（混输模式下：z 在首位优先走全拼；第 2~4 位触发五笔万能通配；纯五笔可选 z 引导临时拼音反查）
        val zReversePinyinInWubi = options.mode == InputMode.WUBI &&
            options.pureWubiZReversePinyin &&
            rawCode.length >= 2 &&
            rawCode[0] == 'z' &&
            'z' !in rawCode.substring(1)
        val wubiWildcardAllowed = !zReversePinyinInWubi && when (options.mode) {
            InputMode.WUBI -> rawCode.length <= 4 && 'z' in rawCode
            InputMode.MIXED -> rawCode.length in 2..4 && rawCode[0] != 'z' && 'z' in rawCode
            InputMode.PINYIN -> false
        }

        var wubiExactCount = 0
        if (zReversePinyinInWubi) {
            val pyQuery = rawCode.substring(1)
            val seenRev = HashSet<String>()
            val revExact = baseDict.queryPinyinExact(pyQuery, 30)
            for (r in revExact) {
                if (!seenRev.add(r.word)) continue
                collected.add(
                    Candidate(
                        word = r.word,
                        displayWord = formatDisplay(r.word, options.traditionalMode),
                        code = r.code,
                        matchedMode = "pinyin",
                        wubiHint = lookupCachedWubiHint(r.word),
                        baseWeight = r.weight,
                        source = CandidateSource.PINYIN_EXACT
                    )
                )
            }
            if (revExact.size < 12 && pyQuery.length >= 2) {
                for (r in baseDict.queryPinyinPrefix(pyQuery, 15)) {
                    if (!seenRev.add(r.word)) continue
                    collected.add(
                        Candidate(
                            word = r.word,
                            displayWord = formatDisplay(r.word, options.traditionalMode),
                            code = r.code,
                            matchedMode = "pinyin",
                            wubiHint = lookupCachedWubiHint(r.word),
                            baseWeight = r.weight,
                            source = CandidateSource.PINYIN_PREFIX
                        )
                    )
                }
            }
        } else if (options.mode != InputMode.PINYIN && rawCode.length <= 4) {
            if (wubiWildcardAllowed) {
                val rows = baseDict.queryWubiWildcard(rawCode, 40)
                for (r in rows) {
                    val u = userExactMap["wubi:${r.word}"]
                    collected.add(
                        Candidate(
                            word = r.word,
                            displayWord = formatDisplay(r.word, options.traditionalMode),
                            code = r.code,
                            matchedMode = "wubi",
                            wubiHint = if (options.showWubiReverseHint) r.code else null,
                            baseWeight = r.weight,
                            userFreq = u?.freq ?: 0,
                            lastUsedTs = u?.lastUsedTs ?: 0L,
                            pinned = u?.pinned ?: false,
                            source = CandidateSource.WUBI_WILDCARD
                        )
                    )
                }
            } else if ('z' !in rawCode) {
                val exactRows = baseDict.queryWubiExact(rawCode, 45)
                wubiExactCount = exactRows.size
                val seenWubi = HashSet<String>(exactRows.size)
                for (r in exactRows) {
                    seenWubi.add(r.word)
                    val u = userExactMap["wubi:${r.word}"]
                    collected.add(
                        Candidate(
                            word = r.word,
                            displayWord = formatDisplay(r.word, options.traditionalMode),
                            code = r.code,
                            matchedMode = "wubi",
                            baseWeight = r.weight,
                            userFreq = u?.freq ?: 0,
                            lastUsedTs = u?.lastUsedTs ?: 0L,
                            pinned = u?.pinned ?: false,
                            source = CandidateSource.WUBI_EXACT
                        )
                    )
                }
                // 补充五笔用户自造词（不在基础词库中的）
                for (u in exactUsers) {
                    if (u.mode == "wubi" && u.word !in seenWubi) {
                        collected.add(
                            Candidate(
                                word = u.word,
                                displayWord = formatDisplay(u.word, options.traditionalMode),
                                code = u.code,
                                matchedMode = "wubi",
                                userFreq = u.freq,
                                lastUsedTs = u.lastUsedTs,
                                pinned = u.pinned,
                                source = CandidateSource.WUBI_EXACT,
                                isUserCreated = true
                            )
                        )
                        wubiExactCount++
                    }
                }
                // 2~3 码时补充五笔前缀补全候选并融合用户词频/置顶，以 wubiSuffix 展示剩余编码（如 wq -> 父u / 爷b / 你们wu）
                if (rawCode.length in 2..3) {
                    val wubiPrefixUsers = userDict.queryPrefix(listOf("wubi"), rawCode, 20)
                    val wubiPrefixUserMap = wubiPrefixUsers.associateBy { "${it.code}:${it.word}" }
                    val seenWubiPrefix = HashSet<String>()
                    val prefixRows = baseDict.queryWubiPrefix(rawCode, 18)
                    for (r in prefixRows) {
                        if (r.word in seenWubi) continue
                        seenWubiPrefix.add("${r.code}:${r.word}")
                        val u = wubiPrefixUserMap["${r.code}:${r.word}"]
                        val suffix = r.code.removePrefix(rawCode).takeIf { it.isNotEmpty() }
                        collected.add(
                            Candidate(
                                word = r.word,
                                displayWord = formatDisplay(r.word, options.traditionalMode),
                                code = r.code,
                                matchedMode = "wubi",
                                wubiHint = null,
                                wubiSuffix = suffix,
                                baseWeight = r.weight,
                                userFreq = u?.freq ?: 0,
                                lastUsedTs = u?.lastUsedTs ?: 0L,
                                pinned = u?.pinned ?: false,
                                source = CandidateSource.WUBI_PREFIX
                            )
                        )
                    }
                    // 补充未进入基础库前 18 条的高频/置顶或用户自造五笔前缀词
                    for (u in wubiPrefixUsers) {
                        if (u.code.length > 4 || u.word in seenWubi) continue
                        if (!seenWubiPrefix.add("${u.code}:${u.word}")) continue
                        val suffix = u.code.removePrefix(rawCode).takeIf { it.isNotEmpty() }
                        collected.add(
                            Candidate(
                                word = u.word,
                                displayWord = formatDisplay(u.word, options.traditionalMode),
                                code = u.code,
                                matchedMode = "wubi",
                                wubiHint = null,
                                wubiSuffix = suffix,
                                userFreq = u.freq,
                                lastUsedTs = u.lastUsedTs,
                                pinned = u.pinned,
                                source = CandidateSource.WUBI_PREFIX,
                                isUserCreated = true
                            )
                        )
                    }
                }
            }
        }

        // 2. 全拼检索（精确 + 声母简拼 + 前缀补全）
        if (options.mode != InputMode.WUBI) {
            val seenPy = HashSet<String>()
            val pyExactRows = baseDict.queryPinyinExact(rawCode, 50)
            for (r in pyExactRows) {
                seenPy.add(r.word)
                val u = userExactMap["pinyin:${r.word}"]
                collected.add(
                    Candidate(
                        word = r.word,
                        displayWord = formatDisplay(r.word, options.traditionalMode),
                        code = r.code,
                        matchedMode = "pinyin",
                        wubiHint = if (options.showWubiReverseHint) lookupCachedWubiHint(r.word) else null,
                        baseWeight = r.weight,
                        userFreq = u?.freq ?: 0,
                        lastUsedTs = u?.lastUsedTs ?: 0L,
                        pinned = u?.pinned ?: false,
                        source = CandidateSource.PINYIN_EXACT
                    )
                )
            }
            // 用户自造拼音词
            for (u in exactUsers) {
                if (u.mode == "pinyin" && u.word !in seenPy) {
                    seenPy.add(u.word)
                    collected.add(
                        Candidate(
                            word = u.word,
                            displayWord = formatDisplay(u.word, options.traditionalMode),
                            code = u.code,
                            matchedMode = "pinyin",
                            wubiHint = if (options.showWubiReverseHint) lookupCachedWubiHint(u.word) else null,
                            userFreq = u.freq,
                            lastUsedTs = u.lastUsedTs,
                            pinned = u.pinned,
                            source = CandidateSource.PINYIN_EXACT,
                            isUserCreated = true
                        )
                    )
                }
            }
            // 声母简拼（如 nh -> 你好, zg -> 中国）
            if (rawCode.length in 2..6) {
                val abbrRows = baseDict.queryPinyinAbbr(rawCode, 20)
                for (r in abbrRows) {
                    if (r.word in seenPy) continue
                    seenPy.add(r.word)
                    val u = userExactMap["pinyin:${r.word}"]
                    collected.add(
                        Candidate(
                            word = r.word,
                            displayWord = formatDisplay(r.word, options.traditionalMode),
                            code = r.code,
                            matchedMode = "pinyin",
                            wubiHint = if (options.showWubiReverseHint) lookupCachedWubiHint(r.word) else null,
                            baseWeight = r.weight,
                            userFreq = u?.freq ?: 0,
                            lastUsedTs = u?.lastUsedTs ?: 0L,
                            pinned = u?.pinned ?: false,
                            source = CandidateSource.PINYIN_ABBR
                        )
                    )
                }
            }
            // 预先读取拼音前缀用户词频，同时用于基础前缀重排与补充自造词
            val pyPrefixUsers = if (rawCode.length >= 2) {
                userDict.queryPrefix(listOf("pinyin"), rawCode, 15)
            } else {
                emptyList()
            }
            val pyPrefixUserMap = pyPrefixUsers.associateBy { "${it.code}:${it.word}" }

            // 全拼前缀补全（确保打 nih 或 zhon 时就能实时预选候选词并按用户词频动态排序）
            if (rawCode.length >= 2 && pyExactRows.size < 16) {
                val prefixRows = baseDict.queryPinyinPrefix(rawCode, 18)
                for (r in prefixRows) {
                    if (r.word in seenPy) continue
                    seenPy.add(r.word)
                    val u = pyPrefixUserMap["${r.code}:${r.word}"]
                    collected.add(
                        Candidate(
                            word = r.word,
                            displayWord = formatDisplay(r.word, options.traditionalMode),
                            code = r.code,
                            matchedMode = "pinyin",
                            wubiHint = if (options.showWubiReverseHint) lookupCachedWubiHint(r.word) else null,
                            baseWeight = r.weight,
                            userFreq = u?.freq ?: 0,
                            lastUsedTs = u?.lastUsedTs ?: 0L,
                            pinned = u?.pinned ?: false,
                            source = CandidateSource.PINYIN_PREFIX
                        )
                    )
                }
            }
            // 补充单字/词前缀的用户词频
            for (u in pyPrefixUsers) {
                if (u.word in seenPy) continue
                collected.add(
                    Candidate(
                        word = u.word,
                        displayWord = formatDisplay(u.word, options.traditionalMode),
                        code = u.code,
                        matchedMode = "pinyin",
                        wubiHint = if (options.showWubiReverseHint) lookupCachedWubiHint(u.word) else null,
                        userFreq = u.freq,
                        lastUsedTs = u.lastUsedTs,
                        pinned = u.pinned,
                        source = CandidateSource.PINYIN_PREFIX,
                        isUserCreated = true
                    )
                )
            }

            // 可选模糊音扩展（默认关闭，仅查有限变体且权重略低于精确拼音）
            if (options.fuzzyInitials || options.fuzzyFinals) {
                val variants = FuzzyPinyinExpander.expand(rawCode, options.fuzzyInitials, options.fuzzyFinals)
                for (alt in variants) {
                    for (r in baseDict.queryPinyinExact(alt, 8)) {
                        if (!seenPy.add(r.word)) continue
                        collected.add(
                            Candidate(
                                word = r.word,
                                displayWord = formatDisplay(r.word, options.traditionalMode),
                                code = r.code,
                                matchedMode = "pinyin",
                                wubiHint = if (options.showWubiReverseHint) lookupCachedWubiHint(r.word) else null,
                                baseWeight = (r.weight * 72L) / 100L,
                                source = CandidateSource.PINYIN_EXACT
                            )
                        )
                    }
                }
            }

            // 拼音长句整句拼打（≥ 2 个完整音节时通过 DP 组合成自然整句）
            if (rawCode.length >= 4 && PinyinSegmenter.isValidPinyinOrPrefix(rawCode)) {
                val sentenceCache = HashMap<String, Pair<String, Long>?>()
                val composed = PinyinSentenceComposer.compose(rawCode) { segCode ->
                    sentenceCache.getOrPut(segCode) {
                        baseDict.queryPinyinExact(segCode, 1).firstOrNull()?.let { it.word to it.weight }
                    }
                }
                if (composed != null && composed.first !in seenPy) {
                    collected.add(
                        Candidate(
                            word = composed.first,
                            displayWord = formatDisplay(composed.first, options.traditionalMode),
                            code = rawCode,
                            matchedMode = "pinyin",
                            wubiHint = if (options.showWubiReverseHint) "整句" else null,
                            baseWeight = composed.second,
                            source = CandidateSource.PINYIN_SENTENCE
                        )
                    )
                }
            }
        }

        // 2.5 动态日期 / 时间 / 星期候选（纯离线，不写入词频与自造词）
        val dynamicEntries = DynamicTimeProvider.candidatesFor(rawCode, options.mode)
        for (entry in dynamicEntries) {
            collected.add(
                Candidate(
                    word = entry.value,
                    displayWord = formatDisplay(entry.value, options.traditionalMode),
                    code = rawCode,
                    matchedMode = if (options.mode == InputMode.WUBI) "wubi" else "pinyin",
                    wubiHint = entry.label,
                    source = CandidateSource.DYNAMIC_TIME
                )
            )
        }

        val rankedBase = CandidateRanker.rank(rawCode, collected, options)
        // 纯离线 Emoji / 国旗联想（CLDR-JSON 官方中文索引 + 少量口语微调，紧跟精确或前缀词后）
        val ranked = if (options.emojiSuggestEnabled && !zReversePinyinInWubi) {
            EmojiKeywordSuggester.injectEmojiSuggestions(
                ranked = rankedBase,
                rawCode = rawCode,
                matchedMode = if (options.mode == InputMode.WUBI) "wubi" else "pinyin",
                dbLookup = ::lookupCachedEmojis
            )
        } else {
            rankedBase
        }

        // 防冲突四码自动上屏判定（SPEC.md 3.2）：
        // 仅满 4 码、非纯拼音、无 z 通配、五笔精确唯一命中，且该 4 码不是合法拼音音节/前缀或动态时间触发码时才自动上屏
        val autoCommit = if (
            options.mode != InputMode.PINYIN &&
            options.autoCommit4Code &&
            rawCode.length == 4 &&
            'z' !in rawCode &&
            wubiExactCount == 1 &&
            dynamicEntries.isEmpty() &&
            ranked.isNotEmpty()
        ) {
            val conflictWithPinyin = options.mode == InputMode.MIXED &&
                (PinyinSegmenter.isValidPinyinOrPrefix(rawCode) || baseDict.hasPinyinExactOrPrefix(rawCode))
            if (!conflictWithPinyin && ranked[0].source == CandidateSource.WUBI_EXACT) {
                ranked[0]
            } else {
                null
            }
        } else {
            null
        }

        val displayComposing = if (options.mode == InputMode.WUBI) {
            rawCode
        } else if (PinyinSegmenter.isValidPinyinOrPrefix(rawCode)) {
            PinyinSegmenter.segmentForDisplay(rawCode)
        } else {
            rawCode
        }

        return LookupResult(
            rawCode = rawCode,
            displayComposing = displayComposing,
            candidates = ranked,
            autoCommitCandidate = autoCommit
        )
    }

    /**
     * 判断第 5 键是否触发五码顶字上屏。
     */
    fun shouldPushCommitOnFifthKey(
        currentComposing: String,
        nextChar: Char,
        options: QueryOptions
    ): Boolean {
        if (options.mode == InputMode.PINYIN || !options.pushCommit5Code) return false
        if (currentComposing.length != 4) return false
        if (nextChar !in 'a'..'z') return false
        if (options.mode == InputMode.WUBI) return true
        val combined = currentComposing + nextChar
        return !PinyinSegmenter.isValidPinyinOrPrefix(combined) &&
            !baseDict.hasPinyinExactOrPrefix(combined)
    }

    fun formatDisplay(simplifiedWord: String, traditionalMode: Boolean): String =
        if (traditionalMode && openCc.isLoaded) openCc.toTraditional(simplifiedWord) else simplifiedWord

    fun recordSelection(candidate: Candidate) {
        if (candidate.source.isTransientSuggestion()) return
        // 底层词频始终按简体统一累计
        userDict.recordCommit(candidate.matchedMode, candidate.code, candidate.word)
    }

    /**
     * 记录「上一词 → 下一词」二元搭配频次（简体统一存储，密码框严禁调用）。
     */
    fun recordNextWord(prevSimplified: String, nextSimplified: String) {
        if (prevSimplified.isEmpty() || nextSimplified.isEmpty()) return
        if (prevSimplified.any { it.code !in 0x3400..0x9FFF } || nextSimplified.any { it.code !in 0x3400..0x9FFF }) return
        userDict.recordNextWord(prevSimplified, nextSimplified)
    }

    /**
     * 软删除单条「上一词 → 下一词」二元搭配（防止误点一次就长期霸榜，并同步删除墓碑）。
     */
    fun deleteNextWord(prevSimplified: String, nextSimplified: String) {
        if (prevSimplified.isEmpty() || nextSimplified.isEmpty()) return
        userDict.deleteNextWord(prevSimplified, nextSimplified)
    }

    /**
     * 上屏后离线下一词联想（融合本地二元学习 + 缓存的基础词库前缀续词 + 高频起手词兜底）。
     */
    fun predictNextWords(prevSimplified: String, traditionalMode: Boolean, limit: Int = 14): List<PredictionItem> {
        if (prevSimplified.isEmpty() || prevSimplified.any { it.code !in 0x3400..0x9FFF }) return emptyList()
        val dictFollowups = synchronized(nextWordDictCache) {
            nextWordDictCache[prevSimplified]
        } ?: baseDict.queryNextWordCandidates(prevSimplified, 24).also { fetched ->
            synchronized(nextWordDictCache) {
                nextWordDictCache[prevSimplified] = fetched
            }
        }
        val userBigrams = userDict.queryNextWords(prevSimplified, 20)
        val merged = NextWordPredictor.rank(
            prevWord = prevSimplified,
            dictFollowups = dictFollowups,
            userBigrams = userBigrams,
            maxResults = limit
        )
        return merged.map { w -> PredictionItem(w, formatDisplay(w, traditionalMode)) }
    }

    /**
     * 自造词自动记忆：根据连续选中的单字/短词合成 86 五笔编码与全拼编码写入 user_freq。
     */
    fun recordAutoPhrase(simplifiedPhrase: String) {
        if (simplifiedPhrase.length !in 2..6) return
        if (simplifiedPhrase.any { it.code !in 0x3400..0x9FFF }) return
        val wubiCode = WubiCodeSynthesizer.synthesizePhraseCode(simplifiedPhrase) { ch ->
            baseDict.lookupWubiFullCode(ch)
        }
        if (wubiCode != null) {
            userDict.recordCommit("wubi", wubiCode, simplifiedPhrase)
        }
        val pyParts = ArrayList<String>(simplifiedPhrase.length)
        for (ch in simplifiedPhrase) {
            val py = baseDict.lookupPrimaryPinyinForChar(ch) ?: return
            pyParts.add(py)
        }
        val pyCode = pyParts.joinToString("")
        if (pyCode.isNotEmpty()) {
            userDict.recordCommit("pinyin", pyCode, simplifiedPhrase)
        }
    }

    fun togglePin(candidate: Candidate): Boolean {
        if (candidate.source.isTransientSuggestion()) return false
        return userDict.togglePin(candidate.matchedMode, candidate.code, candidate.word)
    }

    fun deleteOrReset(candidate: Candidate) {
        if (candidate.source.isTransientSuggestion()) return
        userDict.deleteOrReset(candidate.matchedMode, candidate.code, candidate.word)
    }

    private fun lookupCachedWubiHint(word: String): String? {
        synchronized(wubiHintCache) {
            wubiHintCache[word]?.let { return it }
        }
        val found = baseDict.lookupWubiHint(word) ?: return null
        synchronized(wubiHintCache) {
            wubiHintCache[word] = found
        }
        return found
    }

    private fun lookupCachedEmojis(word: String): List<String> {
        synchronized(emojiLookupCache) {
            emojiLookupCache[word]?.let { return it }
        }
        val found = baseDict.lookupEmojis(word)
        synchronized(emojiLookupCache) {
            emojiLookupCache[word] = found
        }
        return found
    }
}
