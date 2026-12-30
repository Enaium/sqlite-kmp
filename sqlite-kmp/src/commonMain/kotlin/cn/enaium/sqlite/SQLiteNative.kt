/*
 * Copyright (c) 2026 Enaium
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package cn.enaium.sqlite

/**
 * Platform primitive layer. Every function maps 1:1 to the SQLite C API or to
 * the platform bridge (JNI / cinterop / Emscripten glue); handle validity and
 * high-level behavior are managed in common code.
 */
internal expect object SQLiteNative {
    fun libVersion(): String
    fun libVersionNumber(): Int
    fun sourceId(): String
    fun threadSafe(): Int
    fun compileOptionUsed(name: String): Boolean
    fun compileOptionGet(index: Int): String?
    fun initialize(): Int
    fun shutdown(): Int
    fun errstr(code: Int): String

    /** Calls `sqlite3_open_v2`; writes the handle to `out[0]` even on failure. */
    fun open(filename: String, flags: Int, vfs: String?, out: LongArray): Int
    fun close(db: Long): Int
    fun exec(db: Long, sql: String): Int

    /** Calls `sqlite3_prepare_v3`; writes the statement handle (or 0) to `out[0]`. */
    fun prepare(db: Long, sql: String, flags: Int, out: LongArray): Int
    fun errmsg(db: Long): String
    fun errcode(db: Long): Int
    fun extendedErrcode(db: Long): Int
    fun errorOffset(db: Long): Int
    fun lastInsertRowId(db: Long): Long
    fun changes(db: Long): Int
    fun totalChanges(db: Long): Int
    fun autocommit(db: Long): Boolean
    fun interrupt(db: Long)
    fun busyTimeout(db: Long, milliseconds: Int): Int
    fun dbFilename(db: Long, database: String): String?
    fun dbReadonly(db: Long, database: String): Int

    /** Calls `sqlite3_wal_checkpoint_v2`; writes log/checkpointed counts to `out[0..1]`. */
    fun walCheckpoint(db: Long, database: String?, mode: Int, out: IntArray): Int
    fun walAutocheckpoint(db: Long, pages: Int): Int
    fun limit(db: Long, id: Int, value: Int): Int

    fun finalize(stmt: Long): Int
    fun reset(stmt: Long): Int
    fun clearBindings(stmt: Long): Int
    fun step(stmt: Long): Int
    fun bindNull(stmt: Long, index: Int): Int
    fun bindInt(stmt: Long, index: Int, value: Int): Int
    fun bindLong(stmt: Long, index: Int, value: Long): Int
    fun bindDouble(stmt: Long, index: Int, value: Double): Int
    fun bindText(stmt: Long, index: Int, value: String): Int
    fun bindBlob(stmt: Long, index: Int, value: ByteArray): Int
    fun bindZeroBlob(stmt: Long, index: Int, length: Int): Int
    fun parameterCount(stmt: Long): Int
    fun parameterName(stmt: Long, index: Int): String?
    fun parameterIndex(stmt: Long, name: String): Int
    fun columnCount(stmt: Long): Int
    fun columnName(stmt: Long, index: Int): String?
    fun columnDeclType(stmt: Long, index: Int): String?
    fun columnType(stmt: Long, index: Int): Int
    fun columnInt(stmt: Long, index: Int): Int
    fun columnLong(stmt: Long, index: Int): Long
    fun columnDouble(stmt: Long, index: Int): Double
    fun columnText(stmt: Long, index: Int): String?
    fun columnBlob(stmt: Long, index: Int): ByteArray?
    fun columnBytes(stmt: Long, index: Int): Int
    fun sql(stmt: Long): String?
    fun expandedSql(stmt: Long): String?
    fun stmtReadonly(stmt: Long): Boolean

    /** Calls `sqlite3_backup_init`; writes the backup handle to `out[0]`. */
    fun backupInit(dest: Long, destName: String, source: Long, sourceName: String, out: LongArray): Int
    fun backupStep(backup: Long, pages: Int): Int
    fun backupRemaining(backup: Long): Int
    fun backupPageCount(backup: Long): Int
    fun backupFinish(backup: Long): Int

    /** Calls `sqlite3_blob_open`; writes the blob handle to `out[0]`. */
    fun blobOpen(db: Long, database: String, table: String, column: String, row: Long, flags: Int, out: LongArray): Int
    fun blobClose(blob: Long): Int
    fun blobBytes(blob: Long): Int
    fun blobRead(blob: Long, offset: Int, buffer: ByteArray, length: Int): Int
    fun blobWrite(blob: Long, offset: Int, data: ByteArray, length: Int): Int
    fun blobReopen(blob: Long, row: Long): Int

    fun createFunction(db: Long, name: String, argumentCount: Int, flags: Int, function: SQLiteFunction?): Int
    fun createCollation(db: Long, name: String, collation: SQLiteCollation?): Int
    fun busyHandler(db: Long, handler: ((Int) -> Boolean)?): Int
    fun progressHandler(db: Long, instructions: Int, handler: (() -> Boolean)?)
    fun trace(db: Long, callback: ((String) -> Unit)?): Int
    fun updateHook(db: Long, hook: ((SQLiteUpdateOperation, String, String, Long) -> Unit)?)
    fun commitHook(db: Long, hook: (() -> Int)?)
    fun rollbackHook(db: Long, hook: (() -> Unit)?)
}

/**
 * Build a [SQLiteException] for [rc] using the error state of [db] when it
 * describes the same failure (bind/misuse errors do not always update the
 * connection error state).
 */
internal fun sqliteException(db: Long, rc: Int): SQLiteException {
    val primary = rc and 0xFF
    if (db == 0L) return SQLiteException(primary, rc, SQLiteNative.errstr(rc))
    val matching = (SQLiteNative.errcode(db) and 0xFF) == primary
    val extended = if (matching) {
        SQLiteNative.extendedErrcode(db).let { if (it == 0) rc else it }
    } else {
        rc
    }
    val message = if (matching) SQLiteNative.errmsg(db) else ""
    return SQLiteException(primary, extended, message.ifEmpty { SQLiteNative.errstr(rc) })
}
