package io.github.hwebuse.shurufa.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class ClipboardItem(
    val id: Long,
    val content: String,
    val createdTs: Long,
    val pinned: Boolean
)

/**
 * 独立本地剪贴板数据库（clipboard_local.db）。
 * 与 user_dict.db 物理隔离，确保普通剪贴板历史绝不会被阶段 5 GitHub 同步误上传；
 * 仅 pinned = 1 的置顶收藏项将来允许导出至 pinned_clips.json。
 */
class ClipboardDbHelper(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS clipboard_items (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                content TEXT NOT NULL UNIQUE,
                created_ts INTEGER NOT NULL,
                pinned INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_clip_sort ON clipboard_items(pinned DESC, created_ts DESC)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    fun insertOrBump(rawText: String, nowMs: Long = System.currentTimeMillis()) {
        val text = ClipboardFilter.normalizeForStorage(rawText)
        val db = writableDatabase
        db.beginTransaction()
        try {
            var keepPinned = 0
            db.rawQuery(
                "SELECT pinned FROM clipboard_items WHERE content = ? LIMIT 1",
                arrayOf(text)
            ).use { c ->
                if (c.moveToFirst()) keepPinned = c.getInt(0)
            }
            val cv = ContentValues().apply {
                put("content", text)
                put("created_ts", nowMs)
                put("pinned", keepPinned)
            }
            db.insertWithOnConflict("clipboard_items", null, cv, SQLiteDatabase.CONFLICT_REPLACE)

            // 仅保留最近 20 条普通记录；置顶收藏不限数量
            db.execSQL(
                """
                DELETE FROM clipboard_items
                WHERE pinned = 0 AND id NOT IN (
                    SELECT id FROM clipboard_items
                    WHERE pinned = 0
                    ORDER BY created_ts DESC, id DESC
                    LIMIT ${ClipboardFilter.MAX_NORMAL_RECORDS}
                )
                """.trimIndent()
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun listAll(): List<ClipboardItem> {
        val out = ArrayList<ClipboardItem>()
        readableDatabase.rawQuery(
            "SELECT id, content, created_ts, pinned FROM clipboard_items ORDER BY pinned DESC, created_ts DESC, id DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ClipboardItem(
                        id = c.getLong(0),
                        content = c.getString(1),
                        createdTs = c.getLong(2),
                        pinned = c.getInt(3) != 0
                    )
                )
            }
        }
        return out
    }

    fun togglePin(id: Long): Boolean {
        val db = writableDatabase
        var pinned = false
        db.rawQuery("SELECT pinned FROM clipboard_items WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) pinned = c.getInt(0) != 0
        }
        val next = !pinned
        val cv = ContentValues().apply { put("pinned", if (next) 1 else 0) }
        db.update("clipboard_items", cv, "id = ?", arrayOf(id.toString()))
        return next
    }

    fun deleteById(id: Long) {
        writableDatabase.delete("clipboard_items", "id = ?", arrayOf(id.toString()))
    }

    fun clearUnpinned() {
        writableDatabase.delete("clipboard_items", "pinned = 0", null)
    }

    /** 严格仅导出用户手动置顶项，严禁导出普通剪贴板历史 */
    fun listPinnedOnly(): List<ClipboardItem> {
        val out = ArrayList<ClipboardItem>()
        readableDatabase.rawQuery(
            "SELECT id, content, created_ts, pinned FROM clipboard_items WHERE pinned = 1 ORDER BY created_ts DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(ClipboardItem(c.getLong(0), c.getString(1), c.getLong(2), true))
            }
        }
        return out
    }

    fun upsertPinned(content: String, createdTs: Long) {
        val cv = ContentValues().apply {
            put("content", ClipboardFilter.normalizeForStorage(content))
            put("created_ts", createdTs)
            put("pinned", 1)
        }
        writableDatabase.insertWithOnConflict("clipboard_items", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    companion object {
        private const val DB_NAME = "clipboard_local.db"
        private const val DB_VERSION = 1
    }
}
