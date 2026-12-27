package io.github.hwebuse.shurufa.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.hwebuse.shurufa.engine.UserFreqRecord

/**
 * 可写用户词频与自定义短语库（user_dict.db，与只读 base_dict.db 物理隔离）。
 * 内建 updated_ts 与 deleted 软删除字段，为阶段 5 GitHub 私有仓智能合并同步留好数据结构。
 */
class UserDictHelper(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        // 开启 WAL 模式，减少输入法后台线程与设置页并发读写时的 SQLITE_BUSY 锁冲突
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS user_freq (
                mode TEXT NOT NULL,
                code TEXT NOT NULL,
                word TEXT NOT NULL,
                freq INTEGER NOT NULL DEFAULT 1,
                last_used_ts INTEGER NOT NULL,
                pinned INTEGER NOT NULL DEFAULT 0,
                updated_ts INTEGER NOT NULL,
                deleted INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (mode, code, word)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_user_freq_lookup ON user_freq(mode, code, deleted)"
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS custom_phrases (
                abbr TEXT PRIMARY KEY,
                content TEXT NOT NULL,
                updated_ts INTEGER NOT NULL,
                deleted INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS next_word_freq (
                prev_word TEXT NOT NULL,
                next_word TEXT NOT NULL,
                freq INTEGER NOT NULL DEFAULT 1,
                last_used_ts INTEGER NOT NULL,
                updated_ts INTEGER NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (prev_word, next_word)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_next_word_prev ON next_word_freq(prev_word, deleted, freq DESC)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
        if (oldVersion < 3) {
            runCatching { db.execSQL("ALTER TABLE next_word_freq ADD COLUMN updated_ts INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE next_word_freq ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("UPDATE next_word_freq SET updated_ts = last_used_ts WHERE updated_ts = 0") }
            runCatching { db.execSQL("DROP INDEX IF EXISTS idx_next_word_prev") }
            runCatching { db.execSQL("CREATE INDEX IF NOT EXISTS idx_next_word_prev ON next_word_freq(prev_word, deleted, freq DESC)") }
        }
    }

    fun recordCommit(mode: String, code: String, word: String, nowMs: Long = System.currentTimeMillis()) {
        if (code.isEmpty() || word.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            var existingFreq = 0
            var existingPinned = 0
            db.rawQuery(
                "SELECT freq, pinned FROM user_freq WHERE mode = ? AND code = ? AND word = ? AND deleted = 0",
                arrayOf(mode, code, word)
            ).use { c ->
                if (c.moveToFirst()) {
                    existingFreq = c.getInt(0)
                    existingPinned = c.getInt(1)
                }
            }
            val cv = ContentValues().apply {
                put("mode", mode)
                put("code", code)
                put("word", word)
                put("freq", existingFreq + 1)
                put("last_used_ts", nowMs)
                put("pinned", existingPinned)
                put("updated_ts", nowMs)
                put("deleted", 0)
            }
            db.insertWithOnConflict("user_freq", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun togglePin(mode: String, code: String, word: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val db = writableDatabase
        var curPinned = false
        var curFreq = 0
        var curLastUsed = nowMs
        db.rawQuery(
            "SELECT freq, last_used_ts, pinned FROM user_freq WHERE mode = ? AND code = ? AND word = ? AND deleted = 0",
            arrayOf(mode, code, word)
        ).use { c ->
            if (c.moveToFirst()) {
                curFreq = c.getInt(0)
                curLastUsed = c.getLong(1)
                curPinned = c.getInt(2) != 0
            }
        }
        val nextPinned = !curPinned
        val cv = ContentValues().apply {
            put("mode", mode)
            put("code", code)
            put("word", word)
            put("freq", curFreq.coerceAtLeast(1))
            put("last_used_ts", curLastUsed)
            put("pinned", if (nextPinned) 1 else 0)
            put("updated_ts", nowMs)
            put("deleted", 0)
        }
        db.insertWithOnConflict("user_freq", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        return nextPinned
    }

    /**
     * 软删除自造词 / 重置词频（置 deleted=1、freq=0、pinned=0，便于阶段 5 同步不回弹）。
     */
    fun deleteOrReset(mode: String, code: String, word: String, nowMs: Long = System.currentTimeMillis()) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("mode", mode)
            put("code", code)
            put("word", word)
            put("freq", 0)
            put("last_used_ts", 0L)
            put("pinned", 0)
            put("updated_ts", nowMs)
            put("deleted", 1)
        }
        db.insertWithOnConflict("user_freq", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun queryExact(modes: List<String>, code: String): List<UserFreqRecord> {
        if (modes.isEmpty()) return emptyList()
        val placeholders = modes.joinToString(",") { "?" }
        val args = (modes + code).toTypedArray()
        val out = ArrayList<UserFreqRecord>()
        readableDatabase.rawQuery(
            "SELECT mode, code, word, freq, last_used_ts, pinned, updated_ts, deleted " +
                "FROM user_freq WHERE mode IN ($placeholders) AND code = ? AND deleted = 0",
            args
        ).use { c ->
            while (c.moveToNext()) {
                out.add(readRecord(c))
            }
        }
        return out
    }

    fun queryPrefix(modes: List<String>, prefix: String, limit: Int = 20): List<UserFreqRecord> {
        if (modes.isEmpty()) return emptyList()
        val upper = BaseDictHelper.exclusiveUpperBound(prefix) ?: return emptyList()
        val placeholders = modes.joinToString(",") { "?" }
        val args = (modes + listOf(prefix, upper, limit.toString())).toTypedArray()
        val out = ArrayList<UserFreqRecord>()
        readableDatabase.rawQuery(
            "SELECT mode, code, word, freq, last_used_ts, pinned, updated_ts, deleted " +
                "FROM user_freq WHERE mode IN ($placeholders) AND code > ? AND code < ? AND deleted = 0 " +
                "ORDER BY pinned DESC, freq DESC, last_used_ts DESC LIMIT ?",
            args
        ).use { c ->
            while (c.moveToNext()) {
                out.add(readRecord(c))
            }
        }
        return out
    }

    fun queryCustomPhrases(abbr: String): List<String> {
        val out = ArrayList<String>()
        readableDatabase.rawQuery(
            "SELECT content FROM custom_phrases WHERE abbr = ? AND deleted = 0",
            arrayOf(abbr)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(c.getString(0))
            }
        }
        return out
    }

    fun listActiveCustomPhrases(): List<CustomPhraseRecord> {
        val out = ArrayList<CustomPhraseRecord>()
        readableDatabase.rawQuery(
            "SELECT abbr, content, updated_ts, deleted FROM custom_phrases WHERE deleted = 0 ORDER BY abbr ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(CustomPhraseRecord(c.getString(0), c.getString(1), c.getLong(2), c.getInt(3) != 0))
            }
        }
        return out
    }

    fun upsertCustomPhrase(abbr: String, content: String, nowMs: Long = System.currentTimeMillis()) {
        val cleanAbbr = abbr.trim().lowercase()
        val cleanContent = content.trim()
        if (cleanAbbr.isEmpty() || cleanContent.isEmpty()) return
        val cv = ContentValues().apply {
            put("abbr", cleanAbbr)
            put("content", cleanContent)
            put("updated_ts", nowMs)
            put("deleted", 0)
        }
        writableDatabase.insertWithOnConflict("custom_phrases", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteCustomPhrase(abbr: String, nowMs: Long = System.currentTimeMillis()) {
        val cleanAbbr = abbr.trim().lowercase()
        if (cleanAbbr.isEmpty()) return
        val cv = ContentValues().apply {
            put("updated_ts", nowMs)
            put("deleted", 1)
        }
        writableDatabase.update("custom_phrases", cv, "abbr = ?", arrayOf(cleanAbbr))
    }

    fun countActiveEntries(): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM user_freq WHERE deleted = 0",
            null
        ).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    data class NextWordRecord(
        val prevWord: String,
        val nextWord: String,
        val freq: Int,
        val lastUsedTs: Long,
        val updatedTs: Long,
        val deleted: Boolean
    )

    fun recordNextWord(prevWord: String, nextWord: String, nowMs: Long = System.currentTimeMillis()) {
        if (prevWord.isEmpty() || nextWord.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            var existingFreq = 0
            db.rawQuery(
                "SELECT freq FROM next_word_freq WHERE prev_word = ? AND next_word = ? AND deleted = 0",
                arrayOf(prevWord, nextWord)
            ).use { c ->
                if (c.moveToFirst()) existingFreq = c.getInt(0)
            }
            val cv = ContentValues().apply {
                put("prev_word", prevWord)
                put("next_word", nextWord)
                put("freq", existingFreq + 1)
                put("last_used_ts", nowMs)
                put("updated_ts", nowMs)
                put("deleted", 0)
            }
            db.insertWithOnConflict("next_word_freq", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteNextWord(prevWord: String, nextWord: String, nowMs: Long = System.currentTimeMillis()) {
        if (prevWord.isEmpty() || nextWord.isEmpty()) return
        val cv = ContentValues().apply {
            put("prev_word", prevWord)
            put("next_word", nextWord)
            put("freq", 0)
            put("last_used_ts", 0L)
            put("updated_ts", nowMs)
            put("deleted", 1)
        }
        writableDatabase.insertWithOnConflict("next_word_freq", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun queryNextWords(prevWord: String, limit: Int = 20): List<Pair<String, Pair<Int, Long>>> {
        if (prevWord.isEmpty()) return emptyList()
        val out = ArrayList<Pair<String, Pair<Int, Long>>>()
        readableDatabase.rawQuery(
            "SELECT next_word, freq, last_used_ts FROM next_word_freq WHERE prev_word = ? AND deleted = 0 ORDER BY freq DESC, last_used_ts DESC LIMIT ?",
            arrayOf(prevWord, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(c.getString(0) to (c.getInt(1) to c.getLong(2)))
            }
        }
        return out
    }

    fun countNextWordEntries(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM next_word_freq WHERE deleted = 0", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun exportAllNextWords(): List<NextWordRecord> {
        val out = ArrayList<NextWordRecord>()
        readableDatabase.rawQuery(
            "SELECT prev_word, next_word, freq, last_used_ts, updated_ts, deleted FROM next_word_freq",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    NextWordRecord(
                        prevWord = c.getString(0),
                        nextWord = c.getString(1),
                        freq = c.getInt(2),
                        lastUsedTs = c.getLong(3),
                        updatedTs = c.getLong(4),
                        deleted = c.getInt(5) != 0
                    )
                )
            }
        }
        return out
    }

    fun replaceNextWords(records: List<NextWordRecord>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (r in records) {
                val cv = ContentValues().apply {
                    put("prev_word", r.prevWord)
                    put("next_word", r.nextWord)
                    put("freq", r.freq)
                    put("last_used_ts", r.lastUsedTs)
                    put("updated_ts", r.updatedTs)
                    put("deleted", if (r.deleted) 1 else 0)
                }
                db.insertWithOnConflict("next_word_freq", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun clearAllUserFreq(nowMs: Long = System.currentTimeMillis()) {
        val cv = ContentValues().apply {
            put("freq", 0)
            put("pinned", 0)
            put("last_used_ts", 0L)
            put("updated_ts", nowMs)
            put("deleted", 1)
        }
        writableDatabase.update("user_freq", cv, "deleted = 0", null)
        val nwCv = ContentValues().apply {
            put("freq", 0)
            put("last_used_ts", 0L)
            put("updated_ts", nowMs)
            put("deleted", 1)
        }
        writableDatabase.update("next_word_freq", nwCv, "deleted = 0", null)
    }

    data class CustomPhraseRecord(
        val abbr: String,
        val content: String,
        val updatedTs: Long,
        val deleted: Boolean
    )

    fun exportAllUserFreq(): List<UserFreqRecord> {
        val out = ArrayList<UserFreqRecord>()
        readableDatabase.rawQuery(
            "SELECT mode, code, word, freq, last_used_ts, pinned, updated_ts, deleted FROM user_freq",
            null
        ).use { c ->
            while (c.moveToNext()) out.add(readRecord(c))
        }
        return out
    }

    fun replaceUserFreq(records: List<UserFreqRecord>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (r in records) {
                val cv = ContentValues().apply {
                    put("mode", r.mode)
                    put("code", r.code)
                    put("word", r.word)
                    put("freq", r.freq)
                    put("last_used_ts", r.lastUsedTs)
                    put("pinned", if (r.pinned) 1 else 0)
                    put("updated_ts", r.updatedTs)
                    put("deleted", if (r.deleted) 1 else 0)
                }
                db.insertWithOnConflict("user_freq", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun exportAllCustomPhrases(): List<CustomPhraseRecord> {
        val out = ArrayList<CustomPhraseRecord>()
        readableDatabase.rawQuery(
            "SELECT abbr, content, updated_ts, deleted FROM custom_phrases",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(CustomPhraseRecord(c.getString(0), c.getString(1), c.getLong(2), c.getInt(3) != 0))
            }
        }
        return out
    }

    fun replaceCustomPhrases(records: List<CustomPhraseRecord>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (r in records) {
                val cv = ContentValues().apply {
                    put("abbr", r.abbr)
                    put("content", r.content)
                    put("updated_ts", r.updatedTs)
                    put("deleted", if (r.deleted) 1 else 0)
                }
                db.insertWithOnConflict("custom_phrases", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun readRecord(c: android.database.Cursor): UserFreqRecord = UserFreqRecord(
        mode = c.getString(0),
        code = c.getString(1),
        word = c.getString(2),
        freq = c.getInt(3),
        lastUsedTs = c.getLong(4),
        pinned = c.getInt(5) != 0,
        updatedTs = c.getLong(6),
        deleted = c.getInt(7) != 0
    )

    companion object {
        private const val DB_NAME = "user_dict.db"
        private const val DB_VERSION = 3
    }
}
