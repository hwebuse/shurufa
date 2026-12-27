package io.github.hwebuse.shurufa.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.concurrent.atomic.AtomicInteger

data class NetworkAuditEntry(
    val id: Long,
    val ts: Long,
    val method: String,
    val host: String,
    val urlRedacted: String,
    val httpStatus: Int,
    val txBytes: Long,
    val rxBytes: Long,
    val durationMs: Long,
    val allowed: Boolean,
    val errorMsg: String?
)

/**
 * 本地网络审计日志库（network_audit.db）。
 * 每次 OkHttp 网络请求（包括被白名单拦截的请求及重定向目标）均在此落盘，供用户在设置页随时自查。
 */
class NetworkAuditDbHelper(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS audit_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                method TEXT NOT NULL,
                host TEXT NOT NULL,
                url_redacted TEXT NOT NULL,
                http_status INTEGER NOT NULL,
                tx_bytes INTEGER NOT NULL,
                rx_bytes INTEGER NOT NULL,
                duration_ms INTEGER NOT NULL,
                allowed INTEGER NOT NULL,
                error_msg TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_audit_ts ON audit_logs(ts DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    fun append(
        ts: Long,
        method: String,
        host: String,
        urlRedacted: String,
        httpStatus: Int,
        txBytes: Long,
        rxBytes: Long,
        durationMs: Long,
        allowed: Boolean,
        errorMsg: String?
    ) {
        runCatching {
            val db = writableDatabase
            val cv = ContentValues().apply {
                put("ts", ts)
                put("method", method)
                put("host", host)
                put("url_redacted", urlRedacted)
                put("http_status", httpStatus)
                put("tx_bytes", txBytes.coerceAtLeast(0L))
                put("rx_bytes", rxBytes.coerceAtLeast(0L))
                put("duration_ms", durationMs.coerceAtLeast(0L))
                put("allowed", if (allowed) 1 else 0)
                put("error_msg", errorMsg)
            }
            db.insert("audit_logs", null, cv)
            // 每 20 次写入再执行一次超过 500 条的清理，减少单次请求 SQLite 写放大
            if (writeCounter.incrementAndGet() % PRUNE_EVERY_N == 0) {
                db.execSQL(
                    """
                    DELETE FROM audit_logs WHERE id NOT IN (
                        SELECT id FROM audit_logs ORDER BY id DESC LIMIT $MAX_LOGS
                    )
                    """.trimIndent()
                )
            }
        }
    }

    fun listRecent(limit: Int = 200): List<NetworkAuditEntry> {
        val out = ArrayList<NetworkAuditEntry>()
        readableDatabase.rawQuery(
            "SELECT id, ts, method, host, url_redacted, http_status, tx_bytes, rx_bytes, duration_ms, allowed, error_msg " +
                "FROM audit_logs ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    NetworkAuditEntry(
                        id = c.getLong(0),
                        ts = c.getLong(1),
                        method = c.getString(2),
                        host = c.getString(3),
                        urlRedacted = c.getString(4),
                        httpStatus = c.getInt(5),
                        txBytes = c.getLong(6),
                        rxBytes = c.getLong(7),
                        durationMs = c.getLong(8),
                        allowed = c.getInt(9) != 0,
                        errorMsg = c.getString(10)
                    )
                )
            }
        }
        return out
    }

    fun clearAll() {
        writableDatabase.delete("audit_logs", null, null)
    }

    companion object {
        private const val DB_NAME = "network_audit.db"
        private const val DB_VERSION = 1
        private const val MAX_LOGS = 500
        private const val PRUNE_EVERY_N = 20
        private val writeCounter = AtomicInteger(0)
    }
}
