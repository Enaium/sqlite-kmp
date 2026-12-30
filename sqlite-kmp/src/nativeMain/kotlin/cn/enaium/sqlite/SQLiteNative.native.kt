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

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package cn.enaium.sqlite

import cnames.structs.sqlite3
import cnames.structs.sqlite3_backup
import cnames.structs.sqlite3_blob
import cnames.structs.sqlite3_context
import cnames.structs.sqlite3_stmt
import cnames.structs.sqlite3_value
import kotlinx.cinterop.*
import sqlite3.*

// =========================================================================
// Pointer / string helpers
// =========================================================================

internal val nativeEmptyByte = ByteArray(1)

internal inline fun <T> String.useCString(block: (CPointer<ByteVar>, Int) -> T): T {
    val utf8 = encodeToByteArray()
    val length = utf8.size
    val buf = ByteArray(length + 1)
    utf8.copyInto(buf)
    return buf.usePinned { pinned -> block(pinned.addressOf(0), length) }
}

internal inline fun <T> ByteArray.usePinnedBytes(block: (CPointer<ByteVar>, Int) -> T): T {
    val length = size
    val data = if (length == 0) nativeEmptyByte else this
    return data.usePinned { pinned -> block(pinned.addressOf(0), length) }
}

internal fun readUtf8(ptr: CPointer<ByteVar>?, length: Int): String? {
    if (ptr == null) return null
    if (length <= 0) return ""
    return ptr.readBytes(length).decodeToString()
}

internal fun argvAt(
    argv: CPointer<CPointerVar<sqlite3_value>>?,
    index: Int,
): CPointer<sqlite3_value>? {
    if (argv == null || index < 0) return null
    val slot = argv + index
    return slot?.pointed?.value
}

private fun Long.asPointerOrNull(): COpaquePointer? =
    if (this == 0L) null else toCPointer<ByteVar>()

private fun COpaquePointer?.idOrZero(): Long = this?.rawValue?.toLong() ?: 0L

private fun Long.dbPtr(): CPointer<sqlite3> =
    toCPointer<sqlite3>() ?: error("Null sqlite3 connection handle")

private fun Long.stmtPtr(): CPointer<sqlite3_stmt> =
    toCPointer<sqlite3_stmt>() ?: error("Null sqlite3 statement handle")

private fun Long.backupPtr(): CPointer<sqlite3_backup> =
    toCPointer<sqlite3_backup>() ?: error("Null sqlite3 backup handle")

private fun Long.blobPtr(): CPointer<sqlite3_blob> =
    toCPointer<sqlite3_blob>() ?: error("Null sqlite3 blob handle")

// =========================================================================
// Callback trampolines (C -> Kotlin)
// =========================================================================

private fun functionTrampoline(
    ctx: CPointer<sqlite3_context>?,
    argc: Int,
    argv: CPointer<CPointerVar<sqlite3_value>>?,
) {
    if (ctx == null) return
    val id = sqlite3_user_data(ctx)?.idOrZero() ?: return
    val function = NativeCallbacks.functions.get(id) ?: return
    try {
        function(NativeFunctionContext(ctx, argv, argc))
    } catch (t: Throwable) {
        val message = t.message ?: "Kotlin exception"
        message.useCString { ptr, length -> sqlite3_result_error(ctx, ptr, length) }
        sqlite3_result_error_code(ctx, SQLiteResultCode.ERROR)
    }
}

private fun functionDestructor(userdata: COpaquePointer?) {
    val id = userdata.idOrZero()
    if (id != 0L) NativeCallbacks.removeFunction(id)
}

private fun collationTrampoline(
    userdata: COpaquePointer?,
    lenA: Int,
    a: COpaquePointer?,
    lenB: Int,
    b: COpaquePointer?,
): Int {
    val id = userdata.idOrZero()
    if (id == 0L) return 0
    val collation = NativeCallbacks.collations.get(id) ?: return 0
    val sa = if (lenA <= 0 || a == null) "" else a.reinterpret<ByteVar>().readBytes(lenA).decodeToString()
    val sb = if (lenB <= 0 || b == null) "" else b.reinterpret<ByteVar>().readBytes(lenB).decodeToString()
    return try {
        collation(sa, sb)
    } catch (_: Throwable) {
        0
    }
}

private fun collationDestructor(userdata: COpaquePointer?) {
    val id = userdata.idOrZero()
    if (id != 0L) NativeCallbacks.removeCollation(id)
}

private fun busyTrampoline(userdata: COpaquePointer?, count: Int): Int {
    val id = userdata.idOrZero()
    if (id == 0L) return 0
    val handler = NativeCallbacks.busyHandlers.get(id) ?: return 0
    return try {
        if (handler(count)) 1 else 0
    } catch (_: Throwable) {
        0
    }
}

private fun progressTrampoline(userdata: COpaquePointer?): Int {
    val id = userdata.idOrZero()
    if (id == 0L) return 0
    val handler = NativeCallbacks.progressHandlers.get(id) ?: return 0
    return try {
        if (handler()) 1 else 0
    } catch (_: Throwable) {
        0
    }
}

private const val TRACE_STMT = 1

private fun traceTrampoline(
    type: UInt,
    ctx: COpaquePointer?,
    stmt: COpaquePointer?,
    x: COpaquePointer?,
): Int {
    if (type.toInt() != TRACE_STMT) return 0
    val id = ctx.idOrZero()
    if (id == 0L) return 0
    val callback = NativeCallbacks.traces.get(id) ?: return 0
    val raw = x?.reinterpret<ByteVar>()?.toKString() ?: ""
    val sql = if (stmt != null && !raw.startsWith("--")) {
        val expanded = sqlite3_expanded_sql(stmt.reinterpret())
        if (expanded != null) {
            val text = expanded.toKString()
            sqlite3_free(expanded)
            text
        } else {
            raw
        }
    } else {
        raw
    }
    try {
        callback(sql)
    } catch (_: Throwable) {
        // Never let a Kotlin exception unwind through SQLite's C frame.
    }
    return 0
}

private fun updateTrampoline(
    userdata: COpaquePointer?,
    operation: Int,
    database: CPointer<ByteVar>?,
    table: CPointer<ByteVar>?,
    rowId: Long,
) {
    val id = userdata.idOrZero()
    if (id == 0L) return
    val hook = NativeCallbacks.updateHooks.get(id) ?: return
    val op = SQLiteUpdateOperation.from(operation) ?: return
    try {
        hook(op, database?.toKString() ?: "", table?.toKString() ?: "", rowId)
    } catch (_: Throwable) {
        // Never let a Kotlin exception unwind through SQLite's C frame.
    }
}

private fun commitTrampoline(userdata: COpaquePointer?): Int {
    val id = userdata.idOrZero()
    if (id == 0L) return 0
    val hook = NativeCallbacks.commitHooks.get(id) ?: return 0
    return try {
        hook()
    } catch (_: Throwable) {
        0
    }
}

private fun rollbackTrampoline(userdata: COpaquePointer?) {
    val id = userdata.idOrZero()
    if (id == 0L) return
    val hook = NativeCallbacks.rollbackHooks.get(id) ?: return
    try {
        hook()
    } catch (_: Throwable) {
        // Never let a Kotlin exception unwind through SQLite's C frame.
    }
}

// =========================================================================
// SQLiteNative
// =========================================================================

internal actual object SQLiteNative {

    actual fun libVersion(): String = sqlite3_libversion()?.toKString() ?: ""
    actual fun libVersionNumber(): Int = sqlite3_libversion_number()
    actual fun sourceId(): String = sqlite3_sourceid()?.toKString() ?: ""
    actual fun threadSafe(): Int = sqlite3_threadsafe()

    actual fun compileOptionUsed(name: String): Boolean =
        name.useCString { ptr, _ -> sqlite3_compileoption_used(ptr) != 0 }

    actual fun compileOptionGet(index: Int): String? =
        sqlite3_compileoption_get(index)?.toKString()

    actual fun initialize(): Int = sqlite3_initialize()
    actual fun shutdown(): Int = sqlite3_shutdown()
    actual fun errstr(code: Int): String = sqlite3_errstr(code)?.toKString() ?: ""

    actual fun open(filename: String, flags: Int, vfs: String?, out: LongArray): Int {
        filename.useCString { namePtr, _ ->
            memScoped {
                val dbVar = alloc<CPointerVar<sqlite3>>()
                val rc = if (vfs == null) {
                    sqlite3_open_v2(namePtr, dbVar.ptr, flags, null)
                } else {
                    vfs.useCString { vfsPtr, _ ->
                        sqlite3_open_v2(namePtr, dbVar.ptr, flags, vfsPtr)
                    }
                }
                out[0] = dbVar.value?.rawValue?.toLong() ?: 0L
                return rc
            }
        }
    }

    actual fun close(db: Long): Int {
        val rc = sqlite3_close_v2(db.dbPtr())
        if (rc == SQLiteResultCode.OK) NativeCallbacks.clear(db)
        return rc
    }

    actual fun exec(db: Long, sql: String): Int =
        sql.useCString { ptr, _ -> sqlite3_exec(db.dbPtr(), ptr, null, null, null) }

    actual fun prepare(db: Long, sql: String, flags: Int, out: LongArray): Int {
        // SQLITE_PREPARE_PERSISTENT is cleared by the common layer; the SQL
        // buffer below is only alive for the duration of this call.
        return sql.useCString { ptr, length ->
            memScoped {
                val stmtVar = alloc<CPointerVar<sqlite3_stmt>>()
                val rc = sqlite3_prepare_v3(db.dbPtr(), ptr, length, flags.toUInt(), stmtVar.ptr, null)
                out[0] = stmtVar.value?.rawValue?.toLong() ?: 0L
                rc
            }
        }
    }

    actual fun errmsg(db: Long): String =
        sqlite3_errmsg(db.dbPtr())?.toKString() ?: ""

    actual fun errcode(db: Long): Int = sqlite3_errcode(db.dbPtr())
    actual fun extendedErrcode(db: Long): Int = sqlite3_extended_errcode(db.dbPtr())
    actual fun errorOffset(db: Long): Int = sqlite3_error_offset(db.dbPtr())
    actual fun lastInsertRowId(db: Long): Long = sqlite3_last_insert_rowid(db.dbPtr())
    actual fun changes(db: Long): Int = sqlite3_changes(db.dbPtr())
    actual fun totalChanges(db: Long): Int = sqlite3_total_changes(db.dbPtr())
    actual fun autocommit(db: Long): Boolean = sqlite3_get_autocommit(db.dbPtr()) != 0
    actual fun interrupt(db: Long) = sqlite3_interrupt(db.dbPtr())
    actual fun busyTimeout(db: Long, milliseconds: Int): Int =
        sqlite3_busy_timeout(db.dbPtr(), milliseconds)

    actual fun dbFilename(db: Long, database: String): String? =
        database.useCString { ptr, _ -> sqlite3_db_filename(db.dbPtr(), ptr)?.toKString() }

    actual fun dbReadonly(db: Long, database: String): Int =
        database.useCString { ptr, _ -> sqlite3_db_readonly(db.dbPtr(), ptr) }

    actual fun walCheckpoint(db: Long, database: String?, mode: Int, out: IntArray): Int {
        return memScoped {
            val log = alloc<IntVar>()
            val checkpointed = alloc<IntVar>()
            val rc = if (database == null) {
                sqlite3_wal_checkpoint_v2(db.dbPtr(), null, mode, log.ptr, checkpointed.ptr)
            } else {
                database.useCString { ptr, _ ->
                    sqlite3_wal_checkpoint_v2(db.dbPtr(), ptr, mode, log.ptr, checkpointed.ptr)
                }
            }
            out[0] = log.value
            out[1] = checkpointed.value
            rc
        }
    }

    actual fun walAutocheckpoint(db: Long, pages: Int): Int =
        sqlite3_wal_autocheckpoint(db.dbPtr(), pages)

    actual fun limit(db: Long, id: Int, value: Int): Int =
        sqlite3_limit(db.dbPtr(), id, value)

    actual fun finalize(stmt: Long): Int = sqlite3_finalize(stmt.stmtPtr())
    actual fun reset(stmt: Long): Int = sqlite3_reset(stmt.stmtPtr())
    actual fun clearBindings(stmt: Long): Int = sqlite3_clear_bindings(stmt.stmtPtr())
    actual fun step(stmt: Long): Int = sqlite3_step(stmt.stmtPtr())
    actual fun bindNull(stmt: Long, index: Int): Int = sqlite3_bind_null(stmt.stmtPtr(), index)
    actual fun bindInt(stmt: Long, index: Int, value: Int): Int =
        sqlite3_bind_int(stmt.stmtPtr(), index, value)

    actual fun bindLong(stmt: Long, index: Int, value: Long): Int =
        sqlite3_bind_int64(stmt.stmtPtr(), index, value)

    actual fun bindDouble(stmt: Long, index: Int, value: Double): Int =
        sqlite3_bind_double(stmt.stmtPtr(), index, value)

    actual fun bindText(stmt: Long, index: Int, value: String): Int {
        val utf8 = value.encodeToByteArray()
        val buf = ByteArray(utf8.size + 1)
        utf8.copyInto(buf)
        return buf.usePinned { pinned ->
            sqlite_kmp_bind_text(stmt.stmtPtr(), index, pinned.addressOf(0), utf8.size)
        }
    }

    actual fun bindBlob(stmt: Long, index: Int, value: ByteArray): Int =
        value.usePinnedBytes { ptr, length ->
            sqlite_kmp_bind_blob(stmt.stmtPtr(), index, ptr, length)
        }

    actual fun bindZeroBlob(stmt: Long, index: Int, length: Int): Int =
        sqlite3_bind_zeroblob(stmt.stmtPtr(), index, length)

    actual fun parameterCount(stmt: Long): Int =
        sqlite3_bind_parameter_count(stmt.stmtPtr())

    actual fun parameterName(stmt: Long, index: Int): String? =
        sqlite3_bind_parameter_name(stmt.stmtPtr(), index)?.toKString()

    actual fun parameterIndex(stmt: Long, name: String): Int =
        name.useCString { ptr, _ -> sqlite3_bind_parameter_index(stmt.stmtPtr(), ptr) }

    actual fun columnCount(stmt: Long): Int = sqlite3_column_count(stmt.stmtPtr())

    actual fun columnName(stmt: Long, index: Int): String? =
        sqlite3_column_name(stmt.stmtPtr(), index)?.toKString()

    actual fun columnDeclType(stmt: Long, index: Int): String? =
        sqlite3_column_decltype(stmt.stmtPtr(), index)?.toKString()

    actual fun columnType(stmt: Long, index: Int): Int =
        sqlite3_column_type(stmt.stmtPtr(), index)

    actual fun columnInt(stmt: Long, index: Int): Int =
        sqlite3_column_int(stmt.stmtPtr(), index)

    actual fun columnLong(stmt: Long, index: Int): Long =
        sqlite3_column_int64(stmt.stmtPtr(), index)

    actual fun columnDouble(stmt: Long, index: Int): Double =
        sqlite3_column_double(stmt.stmtPtr(), index)

    actual fun columnText(stmt: Long, index: Int): String? {
        val s = stmt.stmtPtr()
        if (sqlite3_column_type(s, index) == SQLiteType.NULL.value) return null
        val text = sqlite3_column_text(s, index)
        val length = sqlite3_column_bytes(s, index)
        if (length <= 0) return ""
        return text?.reinterpret<ByteVar>()?.readBytes(length)?.decodeToString() ?: ""
    }

    actual fun columnBlob(stmt: Long, index: Int): ByteArray? {
        val s = stmt.stmtPtr()
        if (sqlite3_column_type(s, index) == SQLiteType.NULL.value) return null
        val blob = sqlite3_column_blob(s, index)
        val length = sqlite3_column_bytes(s, index)
        if (length <= 0) return ByteArray(0)
        return blob?.reinterpret<ByteVar>()?.readBytes(length) ?: ByteArray(0)
    }

    actual fun columnBytes(stmt: Long, index: Int): Int =
        sqlite3_column_bytes(stmt.stmtPtr(), index)

    actual fun sql(stmt: Long): String? = sqlite3_sql(stmt.stmtPtr())?.toKString()

    actual fun expandedSql(stmt: Long): String? {
        val expanded = sqlite3_expanded_sql(stmt.stmtPtr()) ?: return null
        val text = expanded.toKString()
        sqlite3_free(expanded)
        return text
    }

    actual fun stmtReadonly(stmt: Long): Boolean = sqlite3_stmt_readonly(stmt.stmtPtr()) != 0

    actual fun backupInit(
        dest: Long,
        destName: String,
        source: Long,
        sourceName: String,
        out: LongArray,
    ): Int {
        return destName.useCString { destPtr, _ ->
            sourceName.useCString { sourcePtr, _ ->
                val backup = sqlite3_backup_init(dest.dbPtr(), destPtr, source.dbPtr(), sourcePtr)
                out[0] = backup?.rawValue?.toLong() ?: 0L
                if (backup != null) SQLiteResultCode.OK else sqlite3_errcode(dest.dbPtr())
            }
        }
    }

    actual fun backupStep(backup: Long, pages: Int): Int =
        sqlite3_backup_step(backup.backupPtr(), pages)

    actual fun backupRemaining(backup: Long): Int =
        sqlite3_backup_remaining(backup.backupPtr())

    actual fun backupPageCount(backup: Long): Int =
        sqlite3_backup_pagecount(backup.backupPtr())

    actual fun backupFinish(backup: Long): Int =
        sqlite3_backup_finish(backup.backupPtr())

    actual fun blobOpen(
        db: Long,
        database: String,
        table: String,
        column: String,
        row: Long,
        flags: Int,
        out: LongArray,
    ): Int {
        return database.useCString { dbPtr, _ ->
            table.useCString { tablePtr, _ ->
                column.useCString { columnPtr, _ ->
                    memScoped {
                        val blobVar = alloc<CPointerVar<sqlite3_blob>>()
                        val rc = sqlite3_blob_open(
                            db.dbPtr(), dbPtr, tablePtr, columnPtr, row, flags, blobVar.ptr,
                        )
                        out[0] = blobVar.value?.rawValue?.toLong() ?: 0L
                        rc
                    }
                }
            }
        }
    }

    actual fun blobClose(blob: Long): Int = sqlite3_blob_close(blob.blobPtr())
    actual fun blobBytes(blob: Long): Int = sqlite3_blob_bytes(blob.blobPtr())

    actual fun blobRead(blob: Long, offset: Int, buffer: ByteArray, length: Int): Int {
        if (length == 0) return SQLiteResultCode.OK
        if (length < 0 || buffer.size < length) return SQLiteResultCode.RANGE
        return buffer.usePinned { pinned ->
            sqlite3_blob_read(blob.blobPtr(), pinned.addressOf(0), length, offset)
        }
    }

    actual fun blobWrite(blob: Long, offset: Int, data: ByteArray, length: Int): Int {
        if (length == 0) return SQLiteResultCode.OK
        if (length < 0 || data.size < length) return SQLiteResultCode.RANGE
        return data.usePinned { pinned ->
            sqlite3_blob_write(blob.blobPtr(), pinned.addressOf(0), length, offset)
        }
    }

    actual fun blobReopen(blob: Long, row: Long): Int = sqlite3_blob_reopen(blob.blobPtr(), row)

    actual fun createFunction(
        db: Long,
        name: String,
        argumentCount: Int,
        flags: Int,
        function: SQLiteFunction?,
    ): Int {
        if (function == null) {
            return name.useCString { ptr, _ ->
                sqlite3_create_function_v2(
                    db.dbPtr(), ptr, argumentCount, flags, null, null, null, null, null,
                )
            }
        }
        val id = NativeCallbacks.nextId()
        NativeCallbacks.registerFunction(id, db, function)
        val rc = name.useCString { ptr, _ ->
            sqlite3_create_function_v2(
                db.dbPtr(),
                ptr,
                argumentCount,
                flags,
                id.asPointerOrNull(),
                staticCFunction(::functionTrampoline),
                null,
                null,
                staticCFunction(::functionDestructor),
            )
        }
        if (rc != SQLiteResultCode.OK) NativeCallbacks.removeFunction(id)
        return rc
    }

    actual fun createCollation(db: Long, name: String, collation: SQLiteCollation?): Int {
        if (collation == null) {
            return name.useCString { ptr, _ ->
                sqlite3_create_collation_v2(db.dbPtr(), ptr, 1, null, null, null)
            }
        }
        val id = NativeCallbacks.nextId()
        NativeCallbacks.registerCollation(id, db, collation)
        val rc = name.useCString { ptr, _ ->
            sqlite3_create_collation_v2(
                db.dbPtr(),
                ptr,
                1, // SQLITE_UTF8
                id.asPointerOrNull(),
                staticCFunction(::collationTrampoline),
                staticCFunction(::collationDestructor),
            )
        }
        if (rc != SQLiteResultCode.OK) NativeCallbacks.removeCollation(id)
        return rc
    }

    actual fun busyHandler(db: Long, handler: ((Int) -> Boolean)?): Int {
        val newId = if (handler == null) {
            0L
        } else {
            NativeCallbacks.nextId().also { NativeCallbacks.busyHandlers.put(it, handler) }
        }
        val rc = if (newId == 0L) {
            sqlite3_busy_handler(db.dbPtr(), null, null)
        } else {
            sqlite3_busy_handler(
                db.dbPtr(),
                staticCFunction(::busyTrampoline),
                newId.asPointerOrNull(),
            )
        }
        if (rc != SQLiteResultCode.OK) {
            if (newId != 0L) NativeCallbacks.busyHandlers.remove(newId)
            return rc
        }
        val old = NativeCallbacks.setHook(db, NativeHookKind.BUSY, newId)
        if (old != 0L) NativeCallbacks.busyHandlers.remove(old)
        return rc
    }

    actual fun progressHandler(db: Long, instructions: Int, handler: (() -> Boolean)?) {
        val newId = if (handler == null) {
            0L
        } else {
            NativeCallbacks.nextId().also { NativeCallbacks.progressHandlers.put(it, handler) }
        }
        if (newId == 0L) {
            sqlite3_progress_handler(db.dbPtr(), instructions, null, null)
        } else {
            sqlite3_progress_handler(
                db.dbPtr(),
                instructions,
                staticCFunction(::progressTrampoline),
                newId.asPointerOrNull(),
            )
        }
        val old = NativeCallbacks.setHook(db, NativeHookKind.PROGRESS, newId)
        if (old != 0L) NativeCallbacks.progressHandlers.remove(old)
    }

    actual fun trace(db: Long, callback: ((String) -> Unit)?): Int {
        val newId = if (callback == null) {
            0L
        } else {
            NativeCallbacks.nextId().also { NativeCallbacks.traces.put(it, callback) }
        }
        val rc = if (newId == 0L) {
            sqlite3_trace_v2(db.dbPtr(), 0u, null, null)
        } else {
            sqlite3_trace_v2(
                db.dbPtr(),
                TRACE_STMT.toUInt(),
                staticCFunction(::traceTrampoline),
                newId.asPointerOrNull(),
            )
        }
        if (rc != SQLiteResultCode.OK) {
            if (newId != 0L) NativeCallbacks.traces.remove(newId)
            return rc
        }
        val old = NativeCallbacks.setHook(db, NativeHookKind.TRACE, newId)
        if (old != 0L) NativeCallbacks.traces.remove(old)
        return rc
    }

    actual fun updateHook(
        db: Long,
        hook: ((SQLiteUpdateOperation, String, String, Long) -> Unit)?,
    ) {
        val newId = if (hook == null) {
            0L
        } else {
            NativeCallbacks.nextId().also { NativeCallbacks.updateHooks.put(it, hook) }
        }
        if (newId == 0L) {
            sqlite3_update_hook(db.dbPtr(), null, null)
        } else {
            sqlite3_update_hook(
                db.dbPtr(),
                staticCFunction(::updateTrampoline),
                newId.asPointerOrNull(),
            )
        }
        val old = NativeCallbacks.setHook(db, NativeHookKind.UPDATE, newId)
        if (old != 0L) NativeCallbacks.updateHooks.remove(old)
    }

    actual fun commitHook(db: Long, hook: (() -> Int)?) {
        val newId = if (hook == null) {
            0L
        } else {
            NativeCallbacks.nextId().also { NativeCallbacks.commitHooks.put(it, hook) }
        }
        if (newId == 0L) {
            sqlite3_commit_hook(db.dbPtr(), null, null)
        } else {
            sqlite3_commit_hook(
                db.dbPtr(),
                staticCFunction(::commitTrampoline),
                newId.asPointerOrNull(),
            )
        }
        val old = NativeCallbacks.setHook(db, NativeHookKind.COMMIT, newId)
        if (old != 0L) NativeCallbacks.commitHooks.remove(old)
    }

    actual fun rollbackHook(db: Long, hook: (() -> Unit)?) {
        val newId = if (hook == null) {
            0L
        } else {
            NativeCallbacks.nextId().also { NativeCallbacks.rollbackHooks.put(it, hook) }
        }
        if (newId == 0L) {
            sqlite3_rollback_hook(db.dbPtr(), null, null)
        } else {
            sqlite3_rollback_hook(
                db.dbPtr(),
                staticCFunction(::rollbackTrampoline),
                newId.asPointerOrNull(),
            )
        }
        val old = NativeCallbacks.setHook(db, NativeHookKind.ROLLBACK, newId)
        if (old != 0L) NativeCallbacks.rollbackHooks.remove(old)
    }
}
