package io.github.hwebuse.shurufa.sync

import io.github.hwebuse.shurufa.data.ClipboardItem
import io.github.hwebuse.shurufa.data.FavoriteSticker
import io.github.hwebuse.shurufa.data.UserDictHelper
import io.github.hwebuse.shurufa.engine.UserFreqRecord

/**
 * 双端冲突合并与软删除策略（纯 Kotlin，零 Android 依赖，便于单元测试）。
 * 严格遵循 finalized SPEC.md 6.1：
 * - user_freq: 软删除时间戳更新则保留墓碑防回弹；否则取 max(freq) 与 max(lastUsedTs)
 * - custom_phrases / favorite_stickers: 更新的 updatedTs 胜出
 * - pinned_clips: 仅置顶收藏并集，绝不包含普通剪贴板历史
 */
object SyncMerger {

    fun mergeUserFreq(
        local: List<UserFreqRecord>,
        remote: List<UserFreqRecord>
    ): List<UserFreqRecord> {
        val map = LinkedHashMap<String, UserFreqRecord>()
        for (r in local) map["${r.mode}\u0000${r.code}\u0000${r.word}"] = r
        for (rem in remote) {
            val k = "${rem.mode}\u0000${rem.code}\u0000${rem.word}"
            val loc = map[k]
            if (loc == null) {
                map[k] = rem
                continue
            }
            map[k] = when {
                loc.deleted && !rem.deleted -> if (loc.updatedTs >= rem.updatedTs) loc else rem
                !loc.deleted && rem.deleted -> if (rem.updatedTs >= loc.updatedTs) rem else loc
                loc.deleted && rem.deleted -> if (rem.updatedTs >= loc.updatedTs) rem else loc
                else -> {
                    val newer = if (rem.updatedTs > loc.updatedTs) rem else loc
                    UserFreqRecord(
                        mode = loc.mode,
                        code = loc.code,
                        word = loc.word,
                        freq = maxOf(loc.freq, rem.freq),
                        lastUsedTs = maxOf(loc.lastUsedTs, rem.lastUsedTs),
                        pinned = newer.pinned,
                        updatedTs = maxOf(loc.updatedTs, rem.updatedTs),
                        deleted = false
                    )
                }
            }
        }
        return map.values.toList()
    }

    fun mergeCustomPhrases(
        local: List<UserDictHelper.CustomPhraseRecord>,
        remote: List<UserDictHelper.CustomPhraseRecord>
    ): List<UserDictHelper.CustomPhraseRecord> {
        val map = LinkedHashMap<String, UserDictHelper.CustomPhraseRecord>()
        for (r in local) map[r.abbr] = r
        for (rem in remote) {
            val loc = map[rem.abbr]
            if (loc == null || rem.updatedTs >= loc.updatedTs) {
                map[rem.abbr] = rem
            }
        }
        return map.values.toList()
    }

    fun mergePinnedClips(
        local: List<ClipboardItem>,
        remote: List<ClipboardItem>
    ): List<ClipboardItem> {
        val map = LinkedHashMap<String, ClipboardItem>()
        for (item in local) {
            if (item.pinned) map[item.content] = item
        }
        for (rem in remote) {
            if (!rem.pinned) continue
            val loc = map[rem.content]
            if (loc == null || rem.createdTs > loc.createdTs) {
                map[rem.content] = rem
            }
        }
        return map.values.sortedByDescending { it.createdTs }
    }

    fun mergeFavoriteStickers(
        local: List<FavoriteSticker>,
        remote: List<FavoriteSticker>
    ): List<FavoriteSticker> {
        val map = LinkedHashMap<String, FavoriteSticker>()
        for (s in local) map[s.url] = s
        for (rem in remote) {
            val loc = map[rem.url]
            if (loc == null || rem.updatedTs >= loc.updatedTs) {
                map[rem.url] = rem
            }
        }
        return map.values.toList()
    }

    fun mergeNextWords(
        local: List<UserDictHelper.NextWordRecord>,
        remote: List<UserDictHelper.NextWordRecord>
    ): List<UserDictHelper.NextWordRecord> {
        val map = LinkedHashMap<String, UserDictHelper.NextWordRecord>()
        for (r in local) map["${r.prevWord}\u0000${r.nextWord}"] = r
        for (rem in remote) {
            val k = "${rem.prevWord}\u0000${rem.nextWord}"
            val loc = map[k]
            if (loc == null) {
                map[k] = rem
                continue
            }
            map[k] = when {
                loc.deleted && !rem.deleted -> if (loc.updatedTs >= rem.updatedTs) loc else rem
                !loc.deleted && rem.deleted -> if (rem.updatedTs >= loc.updatedTs) rem else loc
                loc.deleted && rem.deleted -> if (rem.updatedTs >= loc.updatedTs) rem else loc
                else -> UserDictHelper.NextWordRecord(
                    prevWord = loc.prevWord,
                    nextWord = loc.nextWord,
                    freq = maxOf(loc.freq, rem.freq),
                    lastUsedTs = maxOf(loc.lastUsedTs, rem.lastUsedTs),
                    updatedTs = maxOf(loc.updatedTs, rem.updatedTs),
                    deleted = false
                )
            }
        }
        return map.values.toList()
    }
}
