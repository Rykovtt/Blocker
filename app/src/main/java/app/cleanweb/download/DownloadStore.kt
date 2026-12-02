package app.cleanweb.download

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DownloadStatus { QUEUED, RUNNING, DONE, FAILED, CANCELED }

data class DownloadRecord(
    val id: Long,
    val url: String,
    val referer: String?,
    val name: String,
    val kind: MediaKind,
    val mime: String?,
    val status: DownloadStatus,
    val bytes: Long,
    val total: Long,
    val mediaUri: Uri?,
    val error: String?,
    val createdAt: Long,
) {
    val progress: Float get() = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
    val active: Boolean get() = status == DownloadStatus.QUEUED || status == DownloadStatus.RUNNING
}

/** Download history, kept on the phone. */
class DownloadStore(context: Context) {
    private val db = Helper(context).writableDatabase
    private val _changes = MutableStateFlow(0L)
    /** Bumped on every change; screens re-read the list when it moves. */
    val changes: StateFlow<Long> = _changes.asStateFlow()

    private fun bump() { _changes.value = System.nanoTime() }

    fun add(url: String, referer: String?, name: String, kind: MediaKind, mime: String?, status: DownloadStatus = DownloadStatus.QUEUED): Long {
        val id = db.insert("downloads", null, ContentValues().apply {
            put("url", url); put("referer", referer); put("name", name); put("kind", kind.name); put("mime", mime)
            put("status", status.name); put("bytes", 0L); put("total", -1L); put("created", System.currentTimeMillis())
        })
        bump()
        return id
    }

    fun update(id: Long, block: ContentValues.() -> Unit) {
        db.update("downloads", ContentValues().apply(block), "id = ?", arrayOf(id.toString()))
        bump()
    }

    /** Progress writes are frequent: no change notification for every one of them. */
    fun progress(id: Long, bytes: Long, total: Long, notify: Boolean) {
        db.update("downloads", ContentValues().apply { put("bytes", bytes); put("total", total) }, "id = ?", arrayOf(id.toString()))
        if (notify) bump()
    }

    fun get(id: Long): DownloadRecord? =
        db.rawQuery("SELECT * FROM downloads WHERE id = ?", arrayOf(id.toString())).use { c -> if (c.moveToFirst()) read(c) else null }

    fun all(kind: MediaKind? = null): List<DownloadRecord> {
        val where = if (kind != null) " WHERE kind = ?" else ""
        val args = if (kind != null) arrayOf(kind.name) else emptyArray()
        return db.rawQuery("SELECT * FROM downloads$where ORDER BY id DESC LIMIT 500", args).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }
    }

    fun active(): List<DownloadRecord> =
        db.rawQuery("SELECT * FROM downloads WHERE status IN ('QUEUED','RUNNING') ORDER BY id", null).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }

    fun delete(id: Long) {
        db.delete("downloads", "id = ?", arrayOf(id.toString()))
        bump()
    }

    /** Removes finished, failed and canceled entries from the list (files stay in the gallery). */
    fun clearFinished() {
        db.delete("downloads", "status IN ('DONE','FAILED','CANCELED')", null)
        bump()
    }

    /** After a crash or reboot nothing is running any more. */
    fun markInterrupted() {
        db.update("downloads", ContentValues().apply { put("status", DownloadStatus.FAILED.name); put("error", "interrupted") },
            "status IN ('QUEUED','RUNNING')", null)
        bump()
    }

    private fun read(c: Cursor) = DownloadRecord(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        url = c.getString(c.getColumnIndexOrThrow("url")),
        referer = c.getString(c.getColumnIndexOrThrow("referer")),
        name = c.getString(c.getColumnIndexOrThrow("name")),
        kind = runCatching { MediaKind.valueOf(c.getString(c.getColumnIndexOrThrow("kind"))) }.getOrDefault(MediaKind.IMAGE),
        mime = c.getString(c.getColumnIndexOrThrow("mime")),
        status = runCatching { DownloadStatus.valueOf(c.getString(c.getColumnIndexOrThrow("status"))) }.getOrDefault(DownloadStatus.FAILED),
        bytes = c.getLong(c.getColumnIndexOrThrow("bytes")),
        total = c.getLong(c.getColumnIndexOrThrow("total")),
        mediaUri = c.getString(c.getColumnIndexOrThrow("media_uri"))?.let(Uri::parse),
        error = c.getString(c.getColumnIndexOrThrow("error")),
        createdAt = c.getLong(c.getColumnIndexOrThrow("created")),
    )

    private class Helper(context: Context) : SQLiteOpenHelper(context, "downloads.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE downloads (id INTEGER PRIMARY KEY AUTOINCREMENT, url TEXT NOT NULL, referer TEXT, name TEXT NOT NULL, " +
                    "kind TEXT NOT NULL, mime TEXT, status TEXT NOT NULL, bytes INTEGER NOT NULL, total INTEGER NOT NULL, " +
                    "media_uri TEXT, error TEXT, created INTEGER NOT NULL)",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
