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

@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package cn.enaium.sqlite

import org.khronos.webgl.Int32Array
import org.khronos.webgl.Int8Array
import org.khronos.webgl.toByteArray
import org.khronos.webgl.toInt8Array

// =========================================================================
// Globals installed by sqlite_kmp_glue.js (initSqliteKmp)
// =========================================================================

internal external val sqliteKmpResultI32: Int32Array
internal external fun sqliteKmpResultI32Get(index: Int): Int
internal external fun sqliteKmpHeapBytes(ptr: Int, len: Int): Int8Array

internal external fun sqlite_kmp_libversion(): String
internal external fun sqlite_kmp_libversion_number(): Int
internal external fun sqlite_kmp_sourceid(): String
internal external fun sqlite_kmp_threadsafe(): Int
internal external fun sqlite_kmp_compileoption_used(name: String): Int
internal external fun sqlite_kmp_compileoption_get(index: Int): String?
internal external fun sqlite_kmp_initialize(): Int
internal external fun sqlite_kmp_shutdown(): Int
internal external fun sqlite_kmp_errstr(code: Int): String

internal external fun sqlite_kmp_open(filename: String, flags: Int, vfs: String?): Int
internal external fun sqlite_kmp_close(db: Int): Int
internal external fun sqlite_kmp_exec(db: Int, sql: String): Int
internal external fun sqlite_kmp_prepare(db: Int, sql: String, flags: Int): Int
internal external fun sqlite_kmp_errmsg(db: Int): String
internal external fun sqlite_kmp_errcode(db: Int): Int
internal external fun sqlite_kmp_extended_errcode(db: Int): Int
internal external fun sqlite_kmp_error_offset(db: Int): Int
internal external fun sqlite_kmp_last_insert_rowid(db: Int)
internal external fun sqlite_kmp_changes(db: Int): Int
internal external fun sqlite_kmp_total_changes(db: Int): Int
internal external fun sqlite_kmp_autocommit(db: Int): Int
internal external fun sqlite_kmp_interrupt(db: Int)
internal external fun sqlite_kmp_busy_timeout(db: Int, milliseconds: Int): Int
internal external fun sqlite_kmp_db_filename(db: Int, database: String): String?
internal external fun sqlite_kmp_db_readonly(db: Int, database: String): Int
internal external fun sqlite_kmp_wal_checkpoint(db: Int, database: String?, mode: Int): Int
internal external fun sqlite_kmp_wal_autocheckpoint(db: Int, pages: Int): Int
internal external fun sqlite_kmp_limit(db: Int, id: Int, value: Int): Int

internal external fun sqlite_kmp_finalize(stmt: Int): Int
internal external fun sqlite_kmp_reset(stmt: Int): Int
internal external fun sqlite_kmp_clear_bindings(stmt: Int): Int
internal external fun sqlite_kmp_step(stmt: Int): Int
internal external fun sqlite_kmp_bind_null(stmt: Int, index: Int): Int
internal external fun sqlite_kmp_bind_int(stmt: Int, index: Int, value: Int): Int
internal external fun sqlite_kmp_bind_int64(stmt: Int, index: Int, lo: Int, hi: Int): Int
internal external fun sqlite_kmp_bind_double(stmt: Int, index: Int, value: Double): Int
internal external fun sqlite_kmp_bind_text(stmt: Int, index: Int, value: String): Int
internal external fun sqlite_kmp_bind_blob(stmt: Int, index: Int, data: Int8Array): Int
internal external fun sqlite_kmp_bind_zeroblob(stmt: Int, index: Int, length: Int): Int
internal external fun sqlite_kmp_parameter_count(stmt: Int): Int
internal external fun sqlite_kmp_parameter_name(stmt: Int, index: Int): String?
internal external fun sqlite_kmp_parameter_index(stmt: Int, name: String): Int
internal external fun sqlite_kmp_column_count(stmt: Int): Int
internal external fun sqlite_kmp_column_name(stmt: Int, index: Int): String?
internal external fun sqlite_kmp_column_decltype(stmt: Int, index: Int): String?
internal external fun sqlite_kmp_column_type(stmt: Int, index: Int): Int
internal external fun sqlite_kmp_column_int(stmt: Int, index: Int): Int
internal external fun sqlite_kmp_column_int64(stmt: Int, index: Int)
internal external fun sqlite_kmp_column_double(stmt: Int, index: Int): Double
internal external fun sqlite_kmp_column_text(stmt: Int, index: Int): String?
internal external fun sqlite_kmp_column_blob_ptr(stmt: Int, index: Int): Int
internal external fun sqlite_kmp_column_bytes(stmt: Int, index: Int): Int
internal external fun sqlite_kmp_sql(stmt: Int): String?
internal external fun sqlite_kmp_expanded_sql(stmt: Int): String?
internal external fun sqlite_kmp_stmt_readonly(stmt: Int): Int

internal external fun sqlite_kmp_backup_init(
    dest: Int,
    destName: String,
    source: Int,
    sourceName: String,
): Int
internal external fun sqlite_kmp_backup_step(backup: Int, pages: Int): Int
internal external fun sqlite_kmp_backup_remaining(backup: Int): Int
internal external fun sqlite_kmp_backup_page_count(backup: Int): Int
internal external fun sqlite_kmp_backup_finish(backup: Int): Int

internal external fun sqlite_kmp_blob_open(
    db: Int,
    database: String,
    table: String,
    column: String,
    rowLo: Int,
    rowHi: Int,
    flags: Int,
): Int
internal external fun sqlite_kmp_blob_close(blob: Int): Int
internal external fun sqlite_kmp_blob_bytes(blob: Int): Int
internal external fun sqlite_kmp_blob_read(blob: Int, offset: Int, length: Int): Int
internal external fun sqlite_kmp_blob_write(blob: Int, offset: Int, data: Int8Array): Int
internal external fun sqlite_kmp_blob_reopen(blob: Int, rowLo: Int, rowHi: Int): Int
internal external fun sqlite_kmp_free_ptr(ptr: Int)

// =========================================================================
// Conversion helpers
// =========================================================================

private fun r32(index: Int): Int = sqliteKmpResultI32Get(index)

private fun r64(index: Int): Long =
    (r32(index + 1).toLong() shl 32) or (r32(index).toLong() and 0xFFFFFFFFL)

private fun Int.toHandle(): Long = toLong() and 0xFFFFFFFFL

private fun Long.lo(): Int = toInt()

private fun Long.hi(): Int = (this shr 32).toInt()

private fun unsupportedCallbacks(): Nothing =
    throw UnsupportedOperationException(
        "SQLite callbacks are not supported on Kotlin/JS and Kotlin/Wasm",
    )

internal actual object SQLiteNative {

    actual fun libVersion(): String = sqlite_kmp_libversion()
    actual fun libVersionNumber(): Int = sqlite_kmp_libversion_number()
    actual fun sourceId(): String = sqlite_kmp_sourceid()
    actual fun threadSafe(): Int = sqlite_kmp_threadsafe()
    actual fun compileOptionUsed(name: String): Boolean = sqlite_kmp_compileoption_used(name) != 0
    actual fun compileOptionGet(index: Int): String? = sqlite_kmp_compileoption_get(index)
    actual fun initialize(): Int = sqlite_kmp_initialize()
    actual fun shutdown(): Int = sqlite_kmp_shutdown()
    actual fun errstr(code: Int): String = sqlite_kmp_errstr(code)

    actual fun open(filename: String, flags: Int, vfs: String?, out: LongArray): Int {
        val rc = sqlite_kmp_open(filename, flags, vfs)
        out[0] = r32(0).toHandle()
        return rc
    }

    actual fun close(db: Long): Int = sqlite_kmp_close(db.lo())

    actual fun exec(db: Long, sql: String): Int = sqlite_kmp_exec(db.lo(), sql)

    actual fun prepare(db: Long, sql: String, flags: Int, out: LongArray): Int {
        val rc = sqlite_kmp_prepare(db.lo(), sql, flags)
        out[0] = r32(0).toHandle()
        return rc
    }

    actual fun errmsg(db: Long): String = sqlite_kmp_errmsg(db.lo())
    actual fun errcode(db: Long): Int = sqlite_kmp_errcode(db.lo())
    actual fun extendedErrcode(db: Long): Int = sqlite_kmp_extended_errcode(db.lo())
    actual fun errorOffset(db: Long): Int = sqlite_kmp_error_offset(db.lo())

    actual fun lastInsertRowId(db: Long): Long {
        sqlite_kmp_last_insert_rowid(db.lo())
        return r64(0)
    }

    actual fun changes(db: Long): Int = sqlite_kmp_changes(db.lo())
    actual fun totalChanges(db: Long): Int = sqlite_kmp_total_changes(db.lo())
    actual fun autocommit(db: Long): Boolean = sqlite_kmp_autocommit(db.lo()) != 0
    actual fun interrupt(db: Long) = sqlite_kmp_interrupt(db.lo())
    actual fun busyTimeout(db: Long, milliseconds: Int): Int =
        sqlite_kmp_busy_timeout(db.lo(), milliseconds)

    actual fun dbFilename(db: Long, database: String): String? =
        sqlite_kmp_db_filename(db.lo(), database)

    actual fun dbReadonly(db: Long, database: String): Int =
        sqlite_kmp_db_readonly(db.lo(), database)

    actual fun walCheckpoint(db: Long, database: String?, mode: Int, out: IntArray): Int {
        val rc = sqlite_kmp_wal_checkpoint(db.lo(), database, mode)
        out[0] = r32(0)
        out[1] = r32(1)
        return rc
    }

    actual fun walAutocheckpoint(db: Long, pages: Int): Int =
        sqlite_kmp_wal_autocheckpoint(db.lo(), pages)

    actual fun limit(db: Long, id: Int, value: Int): Int =
        sqlite_kmp_limit(db.lo(), id, value)

    actual fun finalize(stmt: Long): Int = sqlite_kmp_finalize(stmt.lo())
    actual fun reset(stmt: Long): Int = sqlite_kmp_reset(stmt.lo())
    actual fun clearBindings(stmt: Long): Int = sqlite_kmp_clear_bindings(stmt.lo())
    actual fun step(stmt: Long): Int = sqlite_kmp_step(stmt.lo())
    actual fun bindNull(stmt: Long, index: Int): Int = sqlite_kmp_bind_null(stmt.lo(), index)
    actual fun bindInt(stmt: Long, index: Int, value: Int): Int =
        sqlite_kmp_bind_int(stmt.lo(), index, value)

    actual fun bindLong(stmt: Long, index: Int, value: Long): Int =
        sqlite_kmp_bind_int64(stmt.lo(), index, value.lo(), value.hi())

    actual fun bindDouble(stmt: Long, index: Int, value: Double): Int =
        sqlite_kmp_bind_double(stmt.lo(), index, value)

    actual fun bindText(stmt: Long, index: Int, value: String): Int =
        sqlite_kmp_bind_text(stmt.lo(), index, value)

    actual fun bindBlob(stmt: Long, index: Int, value: ByteArray): Int =
        sqlite_kmp_bind_blob(stmt.lo(), index, value.toInt8Array())

    actual fun bindZeroBlob(stmt: Long, index: Int, length: Int): Int =
        sqlite_kmp_bind_zeroblob(stmt.lo(), index, length)

    actual fun parameterCount(stmt: Long): Int = sqlite_kmp_parameter_count(stmt.lo())
    actual fun parameterName(stmt: Long, index: Int): String? =
        sqlite_kmp_parameter_name(stmt.lo(), index)

    actual fun parameterIndex(stmt: Long, name: String): Int =
        sqlite_kmp_parameter_index(stmt.lo(), name)

    actual fun columnCount(stmt: Long): Int = sqlite_kmp_column_count(stmt.lo())
    actual fun columnName(stmt: Long, index: Int): String? =
        sqlite_kmp_column_name(stmt.lo(), index)

    actual fun columnDeclType(stmt: Long, index: Int): String? =
        sqlite_kmp_column_decltype(stmt.lo(), index)

    actual fun columnType(stmt: Long, index: Int): Int =
        sqlite_kmp_column_type(stmt.lo(), index)

    actual fun columnInt(stmt: Long, index: Int): Int =
        sqlite_kmp_column_int(stmt.lo(), index)

    actual fun columnLong(stmt: Long, index: Int): Long {
        sqlite_kmp_column_int64(stmt.lo(), index)
        return r64(0)
    }

    actual fun columnDouble(stmt: Long, index: Int): Double =
        sqlite_kmp_column_double(stmt.lo(), index)

    actual fun columnText(stmt: Long, index: Int): String? =
        sqlite_kmp_column_text(stmt.lo(), index)

    actual fun columnBlob(stmt: Long, index: Int): ByteArray? {
        val s = stmt.lo()
        if (sqlite_kmp_column_type(s, index) == SQLiteType.NULL.value) return null
        // SQLite requires column_blob() before column_bytes(): the former may
        // convert the value's in-memory representation.
        val ptr = sqlite_kmp_column_blob_ptr(s, index)
        val length = sqlite_kmp_column_bytes(s, index)
        if (length <= 0) return ByteArray(0)
        if (ptr == 0) return ByteArray(0)
        return sqliteKmpHeapBytes(ptr, length).toByteArray()
    }

    actual fun columnBytes(stmt: Long, index: Int): Int =
        sqlite_kmp_column_bytes(stmt.lo(), index)

    actual fun sql(stmt: Long): String? = sqlite_kmp_sql(stmt.lo())
    actual fun expandedSql(stmt: Long): String? = sqlite_kmp_expanded_sql(stmt.lo())
    actual fun stmtReadonly(stmt: Long): Boolean = sqlite_kmp_stmt_readonly(stmt.lo()) != 0

    actual fun backupInit(
        dest: Long,
        destName: String,
        source: Long,
        sourceName: String,
        out: LongArray,
    ): Int {
        val rc = sqlite_kmp_backup_init(dest.lo(), destName, source.lo(), sourceName)
        out[0] = r32(0).toHandle()
        return rc
    }

    actual fun backupStep(backup: Long, pages: Int): Int =
        sqlite_kmp_backup_step(backup.lo(), pages)

    actual fun backupRemaining(backup: Long): Int = sqlite_kmp_backup_remaining(backup.lo())
    actual fun backupPageCount(backup: Long): Int = sqlite_kmp_backup_page_count(backup.lo())
    actual fun backupFinish(backup: Long): Int = sqlite_kmp_backup_finish(backup.lo())

    actual fun blobOpen(
        db: Long,
        database: String,
        table: String,
        column: String,
        row: Long,
        flags: Int,
        out: LongArray,
    ): Int {
        val rc = sqlite_kmp_blob_open(
            db.lo(), database, table, column, row.lo(), row.hi(), flags,
        )
        out[0] = r32(0).toHandle()
        return rc
    }

    actual fun blobClose(blob: Long): Int = sqlite_kmp_blob_close(blob.lo())
    actual fun blobBytes(blob: Long): Int = sqlite_kmp_blob_bytes(blob.lo())

    actual fun blobRead(blob: Long, offset: Int, buffer: ByteArray, length: Int): Int {
        if (length == 0) return SQLiteResultCode.OK
        if (length < 0 || buffer.size < length) return SQLiteResultCode.RANGE
        val ptr = sqlite_kmp_blob_read(blob.lo(), offset, length)
        val rc = r32(0)
        if (rc != SQLiteResultCode.OK || ptr == 0) {
            if (ptr != 0) sqlite_kmp_free_ptr(ptr)
            return rc
        }
        val bytes = sqliteKmpHeapBytes(ptr, length).toByteArray()
        sqlite_kmp_free_ptr(ptr)
        bytes.copyInto(buffer, 0, 0, minOf(bytes.size, length))
        return rc
    }

    actual fun blobWrite(blob: Long, offset: Int, data: ByteArray, length: Int): Int {
        if (length == 0) return SQLiteResultCode.OK
        if (length != data.size) return SQLiteResultCode.RANGE
        return sqlite_kmp_blob_write(blob.lo(), offset, data.toInt8Array())
    }

    actual fun blobReopen(blob: Long, row: Long): Int =
        sqlite_kmp_blob_reopen(blob.lo(), row.lo(), row.hi())

    actual fun createFunction(
        db: Long,
        name: String,
        argumentCount: Int,
        flags: Int,
        function: SQLiteFunction?,
    ): Int = unsupportedCallbacks()

    actual fun createCollation(db: Long, name: String, collation: SQLiteCollation?): Int =
        unsupportedCallbacks()

    actual fun busyHandler(db: Long, handler: ((Int) -> Boolean)?): Int = unsupportedCallbacks()

    actual fun progressHandler(db: Long, instructions: Int, handler: (() -> Boolean)?): Unit =
        unsupportedCallbacks()

    actual fun trace(db: Long, callback: ((String) -> Unit)?): Int = unsupportedCallbacks()

    actual fun updateHook(
        db: Long,
        hook: ((SQLiteUpdateOperation, String, String, Long) -> Unit)?,
    ): Unit = unsupportedCallbacks()

    actual fun commitHook(db: Long, hook: (() -> Int)?): Unit = unsupportedCallbacks()

    actual fun rollbackHook(db: Long, hook: (() -> Unit)?): Unit = unsupportedCallbacks()
}
