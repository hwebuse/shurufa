package io.github.hwebuse.shurufa.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import io.github.hwebuse.shurufa.BuildConfig
import java.io.File
import java.io.FileOutputStream

/**
 * 只读基础词库管理（物理隔离于 user_dict.db）。
 * 首次启动或 APK 版本/词库元信息变更时，原子化释放 assets/base_dict.db 到应用私有目录并以只读模式打开。
 */
class BaseDictHelper(private val context: Context) {

    data class DictRow(
        val code: String,
        val word: String,
        val weight: Long,
        val syllables: String? = null
    )

    @Volatile
    private var db: SQLiteDatabase? = null

    private val lock = Any()
    private val metaPrefs = context.applicationContext.getSharedPreferences("shurufa_dict_meta", Context.MODE_PRIVATE)

    fun ensureOpen(): SQLiteDatabase? {
        db?.let { if (it.isOpen) return it }
        synchronized(lock) {
            db?.let { if (it.isOpen) return it }
            val dbFile = context.getDatabasePath(DB_NAME)
            val assetSize = runCatching {
                context.assets.openFd(ASSET_NAME).use { it.length }
            }.getOrDefault(-1L)
            val stamp = "${BuildConfig.VERSION_CODE}:$assetSize"
            val cachedStamp = metaPrefs.getString(KEY_ASSET_STAMP, null)

            if (!dbFile.exists() || dbFile.length() == 0L || cachedStamp != stamp) {
                copyAtomically(dbFile)
                metaPrefs.edit().putString(KEY_ASSET_STAMP, stamp).apply()
            }

            return runCatching {
                SQLiteDatabase.openDatabase(
                    dbFile.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
                ).also { db = it }
            }.getOrNull()
        }
    }

    private fun copyAtomically(target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "$DB_NAME.tmp")
        context.assets.open(ASSET_NAME).use { input ->
            FileOutputStream(tmp).use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
                output.fd.sync()
            }
        }
        if (target.exists()) {
            target.delete()
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    fun close() {
        synchronized(lock) {
            runCatching { db?.close() }
            db = null
        }
    }

    fun queryWubiExact(code: String, limit: Int): List<DictRow> {
        val database = ensureOpen() ?: return emptyList()
        val out = ArrayList<DictRow>()
        database.rawQuery(
            "SELECT code, word, weight FROM wubi86 WHERE code = ? ORDER BY weight DESC LIMIT ?",
            arrayOf(code, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(DictRow(c.getString(0), c.getString(1), c.getLong(2)))
            }
        }
        return out
    }

    fun queryWubiWildcard(patternWithZ: String, limit: Int): List<DictRow> {
        val database = ensureOpen() ?: return emptyList()
        val sqlPattern = patternWithZ.map { ch ->
            when (ch) {
                'z' -> '_'
                in 'a'..'y' -> ch
                else -> return emptyList()
            }
        }.joinToString("")
        val out = ArrayList<DictRow>()
        database.rawQuery(
            "SELECT code, word, weight FROM wubi86 WHERE code LIKE ? ORDER BY weight DESC LIMIT ?",
            arrayOf(sqlPattern, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(DictRow(c.getString(0), c.getString(1), c.getLong(2)))
            }
        }
        return out
    }

    fun queryWubiPrefix(prefix: String, limit: Int): List<DictRow> {
        val database = ensureOpen() ?: return emptyList()
        val upper = exclusiveUpperBound(prefix) ?: return emptyList()
        val out = ArrayList<DictRow>()
        database.rawQuery(
            "SELECT code, word, weight FROM wubi86 WHERE code > ? AND code < ? ORDER BY weight DESC LIMIT ?",
            arrayOf(prefix, upper, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(DictRow(c.getString(0), c.getString(1), c.getLong(2)))
            }
        }
        return out
    }

    fun queryPinyinExact(code: String, limit: Int): List<DictRow> {
        val database = ensureOpen() ?: return emptyList()
        val out = ArrayList<DictRow>()
        database.rawQuery(
            "SELECT code, word, weight, syllables FROM pinyin WHERE code = ? ORDER BY weight DESC LIMIT ?",
            arrayOf(code, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(DictRow(c.getString(0), c.getString(1), c.getLong(2), c.getString(3)))
            }
        }
        return out
    }

    fun queryPinyinAbbr(abbr: String, limit: Int): List<DictRow> {
        val database = ensureOpen() ?: return emptyList()
        val out = ArrayList<DictRow>()
        database.rawQuery(
            "SELECT code, word, weight, syllables FROM pinyin WHERE abbr = ? ORDER BY weight DESC LIMIT ?",
            arrayOf(abbr, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(DictRow(c.getString(0), c.getString(1), c.getLong(2), c.getString(3)))
            }
        }
        return out
    }

    fun queryPinyinPrefix(prefix: String, limit: Int): List<DictRow> {
        val database = ensureOpen() ?: return emptyList()
        val upper = exclusiveUpperBound(prefix) ?: return emptyList()
        val out = ArrayList<DictRow>()
        database.rawQuery(
            "SELECT code, word, weight, syllables FROM pinyin WHERE code > ? AND code < ? ORDER BY weight DESC LIMIT ?",
            arrayOf(prefix, upper, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(DictRow(c.getString(0), c.getString(1), c.getLong(2), c.getString(3)))
            }
        }
        return out
    }

    fun hasPinyinExactOrPrefix(code: String): Boolean {
        val database = ensureOpen() ?: return false
        val upper = exclusiveUpperBound(code) ?: return false
        database.rawQuery(
            "SELECT 1 FROM pinyin WHERE code >= ? AND code < ? LIMIT 1",
            arrayOf(code, upper)
        ).use { c ->
            return c.moveToFirst()
        }
    }

    /**
     * 离线下一词联想：检索 pinyin 词库中以 prevWord 开头的常用多字词，截取其后缀。
     */
    fun queryNextWordCandidates(prevWord: String, limit: Int = 24): List<Pair<String, Long>> {
        if (prevWord.isEmpty() || prevWord.length > 4) return emptyList()
        val database = ensureOpen() ?: return emptyList()
        val last = prevWord.last()
        if (last.code >= 0xFFFF) return emptyList()
        val upper = prevWord.dropLast(1) + (last + 1)
        val bestBySuffix = LinkedHashMap<String, Long>()
        database.rawQuery(
            "SELECT word, weight FROM pinyin WHERE word > ? AND word < ? ORDER BY weight DESC LIMIT ?",
            arrayOf(prevWord, upper, (limit * 2).toString())
        ).use { c ->
            while (c.moveToNext()) {
                val full = c.getString(0)
                val wt = c.getLong(1)
                val suffix = full.removePrefix(prevWord)
                if (suffix.length in 1..2) {
                    val prev = bestBySuffix[suffix]
                    if (prev == null || wt > prev) {
                        bestBySuffix[suffix] = wt
                    }
                    if (bestBySuffix.size >= limit) break
                }
            }
        }
        return bestBySuffix.entries.map { it.key to it.value }
    }

    fun lookupWubiHint(word: String): String? {
        val database = ensureOpen() ?: return null
        database.rawQuery(
            "SELECT code FROM wubi_reverse WHERE word = ? LIMIT 1",
            arrayOf(word)
        ).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    fun lookupEmojis(word: String): List<String> {
        if (word.isEmpty() || word.length > 6) return emptyList()
        val database = ensureOpen() ?: return emptyList()
        database.rawQuery(
            "SELECT emojis FROM emoji_map WHERE word = ? LIMIT 1",
            arrayOf(word)
        ).use { c ->
            if (!c.moveToFirst()) return emptyList()
            val raw = c.getString(0)
            return if (raw.isNullOrEmpty()) emptyList() else raw.split(' ').filter { it.isNotEmpty() }
        }
    }

    fun lookupWubiFullCode(ch: Char): String? {
        val database = ensureOpen() ?: return null
        database.rawQuery(
            "SELECT full_code FROM wubi_reverse WHERE word = ? LIMIT 1",
            arrayOf(ch.toString())
        ).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    fun lookupPrimaryPinyinForChar(ch: Char): String? {
        val database = ensureOpen() ?: return null
        database.rawQuery(
            "SELECT code FROM pinyin WHERE word = ? ORDER BY weight DESC LIMIT 1",
            arrayOf(ch.toString())
        ).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    fun readMetaSummary(): Map<String, String> {
        val database = ensureOpen() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        database.rawQuery("SELECT key, value FROM meta", null).use { c ->
            while (c.moveToNext()) {
                out[c.getString(0)] = c.getString(1)
            }
        }
        return out
    }

    companion object {
        private const val DB_NAME = "base_dict.db"
        private const val ASSET_NAME = "base_dict.db"
        private const val KEY_ASSET_STAMP = "base_dict_asset_stamp"

        fun exclusiveUpperBound(prefix: String): String? {
            if (prefix.isEmpty()) return null
            val last = prefix.last()
            if (last == Char.MAX_VALUE) return null
            return prefix.dropLast(1) + (last + 1)
        }
    }
}
