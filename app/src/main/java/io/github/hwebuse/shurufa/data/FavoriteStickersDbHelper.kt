package io.github.hwebuse.shurufa.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class FavoriteSticker(
    val url: String,
    val title: String,
    val sourceId: String,
    val updatedTs: Long,
    val deleted: Boolean = false
)

/**
 * 本地收藏表情元数据表（仅保存 URL 与元数据，不将大图塞进阶段 5 Git 同步仓）。
 */
class FavoriteStickersDbHelper(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS favorite_stickers (
                url TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                source_id TEXT NOT NULL,
                updated_ts INTEGER NOT NULL,
                deleted INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    fun addOrUpdate(url: String, title: String, sourceId: String, nowMs: Long = System.currentTimeMillis()) {
        val cv = ContentValues().apply {
            put("url", url)
            put("title", title)
            put("source_id", sourceId)
            put("updated_ts", nowMs)
            put("deleted", 0)
        }
        writableDatabase.insertWithOnConflict("favorite_stickers", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun remove(url: String, nowMs: Long = System.currentTimeMillis()) {
        val cv = ContentValues().apply {
            put("updated_ts", nowMs)
            put("deleted", 1)
        }
        writableDatabase.update("favorite_stickers", cv, "url = ?", arrayOf(url))
    }

    fun isFavorite(url: String): Boolean {
        readableDatabase.rawQuery(
            "SELECT 1 FROM favorite_stickers WHERE url = ? AND deleted = 0 LIMIT 1",
            arrayOf(url)
        ).use { c ->
            return c.moveToFirst()
        }
    }

    fun listActive(): List<FavoriteSticker> {
        val out = ArrayList<FavoriteSticker>()
        readableDatabase.rawQuery(
            "SELECT url, title, source_id, updated_ts, deleted FROM favorite_stickers WHERE deleted = 0 ORDER BY updated_ts DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    FavoriteSticker(
                        url = c.getString(0),
                        title = c.getString(1),
                        sourceId = c.getString(2),
                        updatedTs = c.getLong(3),
                        deleted = c.getInt(4) != 0
                    )
                )
            }
        }
        return out
    }

    fun listAllIncludingDeleted(): List<FavoriteSticker> {
        val out = ArrayList<FavoriteSticker>()
        readableDatabase.rawQuery(
            "SELECT url, title, source_id, updated_ts, deleted FROM favorite_stickers",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    FavoriteSticker(
                        url = c.getString(0),
                        title = c.getString(1),
                        sourceId = c.getString(2),
                        updatedTs = c.getLong(3),
                        deleted = c.getInt(4) != 0
                    )
                )
            }
        }
        return out
    }

    fun upsertMerged(items: List<FavoriteSticker>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (item in items) {
                val cv = ContentValues().apply {
                    put("url", item.url)
                    put("title", item.title)
                    put("source_id", item.sourceId)
                    put("updated_ts", item.updatedTs)
                    put("deleted", if (item.deleted) 1 else 0)
                }
                db.insertWithOnConflict("favorite_stickers", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        private const val DB_NAME = "favorite_stickers.db"
        private const val DB_VERSION = 1
    }
}
