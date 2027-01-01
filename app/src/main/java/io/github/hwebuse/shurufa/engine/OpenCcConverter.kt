package io.github.hwebuse.shurufa.engine

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.max

/**
 * 纯 Kotlin 实现的 OpenCC 词组级正向最大匹配简繁转换器。
 * 严禁使用单字一一替换，避免 “头发/发财”、“皇后/后面” 等错转。
 * 支持异步加载 assets/opencc/STPhrases.txt 与 STCharacters.txt。
 */
class OpenCcConverter {

    private class DictSnapshot(
        val phrases: Map<String, String>,
        val chars: Map<Char, String>,
        val maxPhraseLen: Int
    )

    @Volatile
    private var snapshot: DictSnapshot = DictSnapshot(emptyMap(), emptyMap(), 1)

    @Volatile
    var isLoaded: Boolean = false
        private set

    fun loadFromStreams(phrasesStream: InputStream, charsStream: InputStream) {
        val phrases = HashMap<String, String>(48000)
        var maxLen = 1
        BufferedReader(InputStreamReader(phrasesStream, Charsets.UTF_8)).useLines { lines ->
            lines.forEach { raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) return@forEach
                val tabIdx = line.indexOf('\t')
                if (tabIdx <= 0 || tabIdx >= line.lastIndex) return@forEach
                val key = line.substring(0, tabIdx)
                val targetRaw = line.substring(tabIdx + 1)
                val spaceIdx = targetRaw.indexOf(' ')
                val firstTarget = if (spaceIdx >= 0) targetRaw.substring(0, spaceIdx) else targetRaw
                if (key.isNotEmpty() && firstTarget.isNotEmpty()) {
                    phrases[key] = firstTarget
                    maxLen = max(maxLen, key.length)
                }
            }
        }

        val chars = HashMap<Char, String>(6000)
        BufferedReader(InputStreamReader(charsStream, Charsets.UTF_8)).useLines { lines ->
            lines.forEach { raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) return@forEach
                val tabIdx = line.indexOf('\t')
                if (tabIdx <= 0 || tabIdx >= line.lastIndex) return@forEach
                val key = line.substring(0, tabIdx)
                val targetRaw = line.substring(tabIdx + 1)
                val spaceIdx = targetRaw.indexOf(' ')
                val firstTarget = if (spaceIdx >= 0) targetRaw.substring(0, spaceIdx) else targetRaw
                if (key.length == 1 && firstTarget.isNotEmpty()) {
                    chars[key[0]] = firstTarget
                }
            }
        }

        snapshot = DictSnapshot(phrases, chars, maxLen)
        isLoaded = true
    }

    /**
     * 词组级正向最大匹配转换（简体 -> 繁体）。
     */
    fun toTraditional(input: String): String {
        if (input.isEmpty() || !isLoaded) return input
        val snap = snapshot
        val n = input.length
        val out = StringBuilder(n)
        var i = 0
        while (i < n) {
            val upper = (i + snap.maxPhraseLen).coerceAtMost(n)
            var matched = false
            for (end in upper downTo (i + 2)) {
                val sub = input.substring(i, end)
                val converted = snap.phrases[sub]
                if (converted != null) {
                    out.append(converted)
                    i = end
                    matched = true
                    break
                }
            }
            if (!matched) {
                val ch = input[i]
                out.append(snap.chars[ch] ?: ch)
                i += 1
            }
        }
        return out.toString()
    }
}
