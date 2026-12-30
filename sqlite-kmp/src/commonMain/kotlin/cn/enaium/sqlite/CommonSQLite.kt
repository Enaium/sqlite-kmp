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

import kotlin.concurrent.Volatile

internal class CommonSQLiteConnection(override val ptr: Long) : SQLiteConnection {

    @Volatile
    private var open = true

    override val isOpen: Boolean get() = open

    private fun requireOpen(): Long {
        if (!open) throw IllegalStateException("SQLite connection is closed")
        return ptr
    }

    override val filename: String
        get() = SQLiteNative.dbFilename(requireOpen(), "main") ?: ""

    override val isReadOnly: Boolean
        get() = SQLiteNative.dbReadonly(requireOpen(), "main") == 1

    override val lastInsertRowId: Long
        get() = SQLiteNative.lastInsertRowId(requireOpen())

    override val changes: Int
        get() = SQLiteNative.changes(requireOpen())

    override val totalChanges: Int
        get() = SQLiteNative.totalChanges(requireOpen())

    override val isAutocommit: Boolean
        get() = SQLiteNative.autocommit(requireOpen())

    override val errorCode: Int
        get() = SQLiteNative.errcode(requireOpen())

    override val extendedErrorCode: Int
        get() = SQLiteNative.extendedErrcode(requireOpen())

    override val errorMessage: String
        get() = SQLiteNative.errmsg(requireOpen())

    override val errorOffset: Int
        get() = SQLiteNative.errorOffset(requireOpen())

    override fun exec(sql: String) {
        val db = requireOpen()
        val rc = SQLiteNative.exec(db, sql)
        if (rc != SQLiteResultCode.OK) throw sqliteException(db, rc)
    }

    override fun prepare(sql: String, flags: Int): SQLiteStatement =
        prepareOrNull(sql, flags) ?: throw IllegalArgumentException("SQL contains no statement: $sql")

    override fun prepareOrNull(sql: String, flags: Int): SQLiteStatement? {
        val db = requireOpen()
        val out = LongArray(1)
        val rc = SQLiteNative.prepare(db, sql, flags and SQLitePrepareFlags.PERSISTENT.inv(), out)
        if (rc != SQLiteResultCode.OK) throw sqliteException(db, rc)
        val stmt = out[0]
        return if (stmt == 0L) null else CommonSQLiteStatement(this, db, stmt)
    }

    override fun busyTimeout(milliseconds: Int) {
        val db = requireOpen()
        val rc = SQLiteNative.busyTimeout(db, milliseconds)
        if (rc != SQLiteResultCode.OK) throw sqliteException(db, rc)
    }

    override fun busyHandler(handler: ((Int) -> Boolean)?) {
        val db = requireOpen()
        val rc = SQLiteNative.busyHandler(db, handler)
        if (rc != SQLiteResultCode.OK) throw sqliteException(db, rc)
    }

    override fun progressHandler(instructions: Int, handler: (() -> Boolean)?) {
        SQLiteNative.progressHandler(requireOpen(), instructions, handler)
    }

    override fun interrupt() {
        SQLiteNative.interrupt(requireOpen())
    }

    override fun walCheckpoint(database: String?, mode: Int): SQLiteCheckpointResult {
        val db = requireOpen()
        val out = IntArray(2)
        val rc = SQLiteNative.walCheckpoint(db, database, mode, out)
        if (rc != SQLiteResultCode.OK) throw sqliteException(db, rc)
        return SQLiteCheckpointResult(out[0], out[1])
    }

    override fun walAutocheckpoint(pages: Int) {
        val db = requireOpen()
        val rc = SQLiteNative.walAutocheckpoint(db, pages)
        if (rc != SQLiteResultCode.OK) throw sqliteException(db, rc)
    }

    override fun filename(database: String): String? =
        SQLiteNative.dbFilename(requireOpen(), database)

    override fun readonly(database: String): Boolean =
        SQLiteNative.dbReadonly(requireOpen(), database) == 1

    override fun limit(id: Int, value: Int): Int =
        SQLiteNative.limit(requireOpen(), id, value)

    override fun createFunction(
        name: String,
        argumentCount: Int,
        flags: Int,
        function: SQLiteFunction?,
    ) {
        val db = requireOpen()
        val rc = SQLiteNative.createFunction(db, name, argumentCount, flags, function)
        if (rc != SQLiteResultCode.OK) throw sqliteException(db, rc)
    }

    override fun createCollation(name: String, collation: SQLiteCollation?) {
        val db = requireOpen()
        val rc = SQLiteNative.createCollation(db, name, collation)
        if (rc != SQLiteResultCode.OK) throw sqliteException(db, rc)
    }

    override fun trace(callback: ((String) -> Unit)?) {
        val db = requireOpen()
        val rc = SQLiteNative.trace(db, callback)
        if (rc != SQLiteResultCode.OK) throw sqliteException(db, rc)
    }

    override fun updateHook(hook: ((SQLiteUpdateOperation, String, String, Long) -> Unit)?) {
        SQLiteNative.updateHook(requireOpen(), hook)
    }

    override fun commitHook(hook: (() -> Int)?) {
        SQLiteNative.commitHook(requireOpen(), hook)
    }

    override fun rollbackHook(hook: (() -> Unit)?) {
        SQLiteNative.rollbackHook(requireOpen(), hook)
    }

    override fun backup(
        destination: SQLiteConnection,
        destinationDatabase: String,
        sourceDatabase: String,
    ): SQLiteBackup {
        val db = requireOpen()
        require(destination.isOpen) { "Destination SQLite connection is closed" }
        val out = LongArray(1)
        val rc = SQLiteNative.backupInit(
            destination.ptr,
            destinationDatabase,
            db,
            sourceDatabase,
            out,
        )
        if (rc != SQLiteResultCode.OK) throw sqliteException(destination.ptr, rc)
        val backup = out[0]
        if (backup == 0L) throw sqliteException(destination.ptr, SQLiteNative.errcode(destination.ptr))
        return CommonSQLiteBackup(backup)
    }

    override fun openBlob(
        database: String,
        table: String,
        column: String,
        row: Long,
        flags: Int,
    ): SQLiteBlob {
        val db = requireOpen()
        val out = LongArray(1)
        val rc = SQLiteNative.blobOpen(db, database, table, column, row, flags, out)
        if (rc != SQLiteResultCode.OK) throw sqliteException(db, rc)
        return CommonSQLiteBlob(this, db, out[0])
    }

    override fun close() {
        if (!open) return
        open = false
        val rc = SQLiteNative.close(ptr)
        if (rc != SQLiteResultCode.OK) {
            throw SQLiteException(rc and 0xFF, rc, SQLiteNative.errstr(rc))
        }
    }
}

internal class CommonSQLiteStatement(
    private val connection: CommonSQLiteConnection,
    private val db: Long,
    handle: Long,
) : SQLiteStatement {

    @Volatile
    private var handle: Long = handle

    override val ptr: Long get() = handle

    override val isOpen: Boolean get() = handle != 0L

    private fun requireHandle(): Long {
        val current = handle
        if (current == 0L) throw IllegalStateException("SQLite statement is closed")
        return current
    }

    private fun errorFor(rc: Int): SQLiteException =
        if (connection.isOpen) {
            sqliteException(db, rc)
        } else {
            SQLiteException(rc and 0xFF, rc, SQLiteNative.errstr(rc))
        }

    private fun check(rc: Int) {
        if (rc != SQLiteResultCode.OK) throw errorFor(rc)
    }

    override val sql: String?
        get() = SQLiteNative.sql(requireHandle())

    override val expandedSql: String
        get() = SQLiteNative.expandedSql(requireHandle()) ?: sql ?: ""

    override val isReadOnly: Boolean
        get() = SQLiteNative.stmtReadonly(requireHandle())

    override val parameterCount: Int
        get() = SQLiteNative.parameterCount(requireHandle())

    override val columnCount: Int
        get() = SQLiteNative.columnCount(requireHandle())

    override fun parameterName(index: Int): String? =
        SQLiteNative.parameterName(requireHandle(), index)

    override fun parameterIndex(name: String): Int =
        SQLiteNative.parameterIndex(requireHandle(), name)

    override fun columnName(index: Int): String? =
        SQLiteNative.columnName(requireHandle(), index)

    override fun columnDeclType(index: Int): String? =
        SQLiteNative.columnDeclType(requireHandle(), index)

    override fun bindNull(index: Int) {
        check(SQLiteNative.bindNull(requireHandle(), index))
    }

    override fun bindInt(index: Int, value: Int) {
        check(SQLiteNative.bindInt(requireHandle(), index, value))
    }

    override fun bindLong(index: Int, value: Long) {
        check(SQLiteNative.bindLong(requireHandle(), index, value))
    }

    override fun bindDouble(index: Int, value: Double) {
        check(SQLiteNative.bindDouble(requireHandle(), index, value))
    }

    override fun bindText(index: Int, value: String) {
        check(SQLiteNative.bindText(requireHandle(), index, value))
    }

    override fun bindBlob(index: Int, value: ByteArray) {
        check(SQLiteNative.bindBlob(requireHandle(), index, value))
    }

    override fun bindZeroBlob(index: Int, length: Int) {
        check(SQLiteNative.bindZeroBlob(requireHandle(), index, length))
    }

    override fun bind(index: Int, value: Any?) {
        when (value) {
            null -> bindNull(index)
            is Int -> bindInt(index, value)
            is Long -> bindLong(index, value)
            is Short -> bindInt(index, value.toInt())
            is Byte -> bindInt(index, value.toInt())
            is Boolean -> bindInt(index, if (value) 1 else 0)
            is Float -> bindDouble(index, value.toDouble())
            is Double -> bindDouble(index, value)
            is String -> bindText(index, value)
            is ByteArray -> bindBlob(index, value)
            else -> throw IllegalArgumentException(
                "Unsupported SQLite binding type: ${value::class.simpleName}",
            )
        }
    }

    override fun bindAll(vararg values: Any?) {
        values.forEachIndexed { index, value -> bind(index + 1, value) }
    }

    override fun clearBindings() {
        check(SQLiteNative.clearBindings(requireHandle()))
    }

    override fun reset() {
        SQLiteNative.reset(requireHandle())
    }

    override fun step(): Boolean {
        return when (val rc = SQLiteNative.step(requireHandle())) {
            SQLiteResultCode.ROW -> true
            SQLiteResultCode.DONE -> false
            else -> throw errorFor(rc)
        }
    }

    override fun columnType(index: Int): SQLiteType =
        SQLiteType.from(SQLiteNative.columnType(requireHandle(), index))

    override fun columnInt(index: Int): Int =
        SQLiteNative.columnInt(requireHandle(), index)

    override fun columnLong(index: Int): Long =
        SQLiteNative.columnLong(requireHandle(), index)

    override fun columnDouble(index: Int): Double =
        SQLiteNative.columnDouble(requireHandle(), index)

    override fun columnText(index: Int): String? =
        SQLiteNative.columnText(requireHandle(), index)

    override fun columnBlob(index: Int): ByteArray? =
        SQLiteNative.columnBlob(requireHandle(), index)

    override fun columnBytes(index: Int): Int =
        SQLiteNative.columnBytes(requireHandle(), index)

    override fun close() {
        val current = handle
        if (current == 0L) return
        handle = 0L
        SQLiteNative.finalize(current)
    }
}

internal class CommonSQLiteBackup(handle: Long) : SQLiteBackup {

    @Volatile
    private var handle: Long = handle

    private fun requireHandle(): Long {
        val current = handle
        if (current == 0L) throw IllegalStateException("SQLite backup is closed")
        return current
    }

    override val remaining: Int get() = SQLiteNative.backupRemaining(requireHandle())

    override val pageCount: Int get() = SQLiteNative.backupPageCount(requireHandle())

    override fun step(pages: Int): Int = SQLiteNative.backupStep(requireHandle(), pages)

    override fun close() {
        val current = handle
        if (current == 0L) return
        handle = 0L
        SQLiteNative.backupFinish(current)
    }
}

internal class CommonSQLiteBlob(
    private val connection: CommonSQLiteConnection,
    private val db: Long,
    handle: Long,
) : SQLiteBlob {

    @Volatile
    private var handle: Long = handle

    private fun requireHandle(): Long {
        val current = handle
        if (current == 0L) throw IllegalStateException("SQLite blob is closed")
        return current
    }

    private fun errorFor(rc: Int): SQLiteException =
        if (connection.isOpen) {
            sqliteException(db, rc)
        } else {
            SQLiteException(rc and 0xFF, rc, SQLiteNative.errstr(rc))
        }

    override val bytes: Int get() = SQLiteNative.blobBytes(requireHandle())

    override fun read(offset: Int, length: Int): ByteArray {
        val current = requireHandle()
        require(offset >= 0) { "offset must be >= 0" }
        require(length >= 0) { "length must be >= 0" }
        val total = SQLiteNative.blobBytes(current)
        if (offset >= total) return ByteArray(0)
        val count = minOf(length, total - offset)
        if (count == 0) return ByteArray(0)
        val buffer = ByteArray(count)
        val rc = SQLiteNative.blobRead(current, offset, buffer, count)
        if (rc != SQLiteResultCode.OK) throw errorFor(rc)
        return buffer
    }

    override fun write(offset: Int, data: ByteArray) {
        val current = requireHandle()
        require(offset >= 0) { "offset must be >= 0" }
        val rc = SQLiteNative.blobWrite(current, offset, data, data.size)
        if (rc != SQLiteResultCode.OK) throw errorFor(rc)
    }

    override fun reopen(row: Long) {
        val current = requireHandle()
        val rc = SQLiteNative.blobReopen(current, row)
        if (rc != SQLiteResultCode.OK) throw errorFor(rc)
    }

    override fun close() {
        val current = handle
        if (current == 0L) return
        handle = 0L
        SQLiteNative.blobClose(current)
    }
}
