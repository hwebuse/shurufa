package io.github.hwebuse.shurufa.engine

enum class InputMode(val value: Int, val label: String) {
    MIXED(0, "五拼混输"),
    WUBI(1, "纯五笔"),
    PINYIN(2, "纯拼音");

    companion object {
        fun fromValue(value: Int): InputMode =
            entries.firstOrNull { it.value == value } ?: MIXED
    }
}

enum class CandidateSource {
    WUBI_EXACT,
    WUBI_WILDCARD,
    WUBI_PREFIX,
    PINYIN_EXACT,
    PINYIN_SENTENCE,
    PINYIN_ABBR,
    PINYIN_PREFIX,
    USER_PHRASE,
    DYNAMIC_TIME,
    EMOJI_SUGGEST
}

fun CandidateSource.isTransientSuggestion(): Boolean =
    this == CandidateSource.DYNAMIC_TIME || this == CandidateSource.EMOJI_SUGGEST

data class UserFreqRecord(
    val mode: String,
    val code: String,
    val word: String,
    val freq: Int,
    val lastUsedTs: Long,
    val pinned: Boolean,
    val updatedTs: Long = lastUsedTs,
    val deleted: Boolean = false
)

data class Candidate(
    val word: String,
    val displayWord: String,
    val code: String,
    val matchedMode: String, // "wubi" or "pinyin"
    val wubiHint: String? = null,
    val wubiSuffix: String? = null,
    val baseWeight: Long = 0L,
    val userFreq: Int = 0,
    val lastUsedTs: Long = 0L,
    val pinned: Boolean = false,
    val finalScore: Double = 0.0,
    val source: CandidateSource = CandidateSource.WUBI_EXACT,
    val isUserCreated: Boolean = false
)

data class PredictionItem(
    val simplified: String,
    val display: String
)

data class QueryOptions(
    val mode: InputMode = InputMode.MIXED,
    val protectLevel1: Boolean = true,
    val protectLevel2: Boolean = false,
    val autoCommit4Code: Boolean = true,
    val pushCommit5Code: Boolean = true,
    val showWubiReverseHint: Boolean = true,
    val pureWubiZReversePinyin: Boolean = false,
    val fuzzyInitials: Boolean = false,
    val fuzzyFinals: Boolean = false,
    val emojiSuggestEnabled: Boolean = true,
    val traditionalMode: Boolean = false,
    val maxResults: Int = 80
)

data class LookupResult(
    val rawCode: String,
    val displayComposing: String,
    val candidates: List<Candidate>,
    val autoCommitCandidate: Candidate? = null
)
