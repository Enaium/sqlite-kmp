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

private fun ByteArray?.utf8Text(): String? = this?.decodeToString()

private fun String.utf8Bytes(): ByteArray = encodeToByteArray()

internal actual object SQLiteNative {

    actual fun libVersion(): String = Jni.libVersion().decodeToString()
    actual fun libVersionNumber(): Int = Jni.libVersionNumber()
    actual fun sourceId(): String = Jni.sourceId().decodeToString()
    actual fun threadSafe(): Int = Jni.threadSafe()
    actual fun compileOptionUsed(name: String): Boolean = Jni.compileOptionUsed(name.utf8Bytes())
    actual fun compileOptionGet(index: Int): String? = Jni.compileOptionGet(index).utf8Text()
    actual fun initialize(): Int = Jni.initialize()
    actual fun shutdown(): Int = Jni.shutdown()
    actual fun errstr(code: Int): String = Jni.errstr(code).decodeToString()

    actual fun open(filename: String, flags: Int, vfs: String?, out: LongArray): Int =
        Jni.open(filename.utf8Bytes(), flags, vfs?.utf8Bytes(), out)

    actual fun close(db: Long): Int {
        val rc = Jni.close(db)
        if (rc == SQLiteResultCode.OK) JvmCallbacks.clear(db)
        return rc
    }

    actual fun exec(db: Long, sql: String): Int = Jni.exec(db, sql.utf8Bytes())
    actual fun prepare(db: Long, sql: String, flags: Int, out: LongArray): Int =
        Jni.prepare(db, sql.utf8Bytes(), flags, out)

    actual fun errmsg(db: Long): String = Jni.errmsg(db).decodeToString()
    actual fun errcode(db: Long): Int = Jni.errcode(db)
    actual fun extendedErrcode(db: Long): Int = Jni.extendedErrcode(db)
    actual fun errorOffset(db: Long): Int = Jni.errorOffset(db)
    actual fun lastInsertRowId(db: Long): Long = Jni.lastInsertRowId(db)
    actual fun changes(db: Long): Int = Jni.changes(db)
    actual fun totalChanges(db: Long): Int = Jni.totalChanges(db)
    actual fun autocommit(db: Long): Boolean = Jni.autocommit(db)
    actual fun interrupt(db: Long) = Jni.interrupt(db)
    actual fun busyTimeout(db: Long, milliseconds: Int): Int = Jni.busyTimeout(db, milliseconds)
    actual fun dbFilename(db: Long, database: String): String? =
        Jni.dbFilename(db, database.utf8Bytes()).utf8Text()

    actual fun dbReadonly(db: Long, database: String): Int =
        Jni.dbReadonly(db, database.utf8Bytes())

    actual fun walCheckpoint(db: Long, database: String?, mode: Int, out: IntArray): Int =
        Jni.walCheckpoint(db, database?.utf8Bytes(), mode, out)

    actual fun walAutocheckpoint(db: Long, pages: Int): Int = Jni.walAutocheckpoint(db, pages)
    actual fun limit(db: Long, id: Int, value: Int): Int = Jni.limit(db, id, value)

    actual fun finalize(stmt: Long): Int = Jni.finalize(stmt)
    actual fun reset(stmt: Long): Int = Jni.reset(stmt)
    actual fun clearBindings(stmt: Long): Int = Jni.clearBindings(stmt)
    actual fun step(stmt: Long): Int = Jni.step(stmt)
    actual fun bindNull(stmt: Long, index: Int): Int = Jni.bindNull(stmt, index)
    actual fun bindInt(stmt: Long, index: Int, value: Int): Int = Jni.bindInt(stmt, index, value)
    actual fun bindLong(stmt: Long, index: Int, value: Long): Int = Jni.bindLong(stmt, index, value)
    actual fun bindDouble(stmt: Long, index: Int, value: Double): Int = Jni.bindDouble(stmt, index, value)
    actual fun bindText(stmt: Long, index: Int, value: String): Int =
        Jni.bindText(stmt, index, value.utf8Bytes())

    actual fun bindBlob(stmt: Long, index: Int, value: ByteArray): Int =
        Jni.bindBlob(stmt, index, value)

    actual fun bindZeroBlob(stmt: Long, index: Int, length: Int): Int =
        Jni.bindZeroBlob(stmt, index, length)

    actual fun parameterCount(stmt: Long): Int = Jni.parameterCount(stmt)
    actual fun parameterName(stmt: Long, index: Int): String? =
        Jni.parameterName(stmt, index).utf8Text()

    actual fun parameterIndex(stmt: Long, name: String): Int =
        Jni.parameterIndex(stmt, name.utf8Bytes())

    actual fun columnCount(stmt: Long): Int = Jni.columnCount(stmt)
    actual fun columnName(stmt: Long, index: Int): String? =
        Jni.columnName(stmt, index).utf8Text()

    actual fun columnDeclType(stmt: Long, index: Int): String? =
        Jni.columnDeclType(stmt, index).utf8Text()

    actual fun columnType(stmt: Long, index: Int): Int = Jni.columnType(stmt, index)
    actual fun columnInt(stmt: Long, index: Int): Int = Jni.columnInt(stmt, index)
    actual fun columnLong(stmt: Long, index: Int): Long = Jni.columnLong(stmt, index)
    actual fun columnDouble(stmt: Long, index: Int): Double = Jni.columnDouble(stmt, index)
    actual fun columnText(stmt: Long, index: Int): String? =
        Jni.columnText(stmt, index).utf8Text()

    actual fun columnBlob(stmt: Long, index: Int): ByteArray? = Jni.columnBlob(stmt, index)
    actual fun columnBytes(stmt: Long, index: Int): Int = Jni.columnBytes(stmt, index)
    actual fun sql(stmt: Long): String? = Jni.sql(stmt).utf8Text()
    actual fun expandedSql(stmt: Long): String? = Jni.expandedSql(stmt).utf8Text()
    actual fun stmtReadonly(stmt: Long): Boolean = Jni.stmtReadonly(stmt)

    actual fun backupInit(
        dest: Long,
        destName: String,
        source: Long,
        sourceName: String,
        out: LongArray,
    ): Int = Jni.backupInit(dest, destName.utf8Bytes(), source, sourceName.utf8Bytes(), out)

    actual fun backupStep(backup: Long, pages: Int): Int = Jni.backupStep(backup, pages)
    actual fun backupRemaining(backup: Long): Int = Jni.backupRemaining(backup)
    actual fun backupPageCount(backup: Long): Int = Jni.backupPageCount(backup)
    actual fun backupFinish(backup: Long): Int = Jni.backupFinish(backup)

    actual fun blobOpen(
        db: Long,
        database: String,
        table: String,
        column: String,
        row: Long,
        flags: Int,
        out: LongArray,
    ): Int = Jni.blobOpen(db, database.utf8Bytes(), table.utf8Bytes(), column.utf8Bytes(), row, flags, out)

    actual fun blobClose(blob: Long): Int = Jni.blobClose(blob)
    actual fun blobBytes(blob: Long): Int = Jni.blobBytes(blob)
    actual fun blobRead(blob: Long, offset: Int, buffer: ByteArray, length: Int): Int =
        Jni.blobRead(blob, offset, buffer, length)

    actual fun blobWrite(blob: Long, offset: Int, data: ByteArray, length: Int): Int =
        Jni.blobWrite(blob, offset, data, length)

    actual fun blobReopen(blob: Long, row: Long): Int = Jni.blobReopen(blob, row)

    actual fun createFunction(
        db: Long,
        name: String,
        argumentCount: Int,
        flags: Int,
        function: SQLiteFunction?,
    ): Int {
        if (function == null) return Jni.createFunction(db, name.utf8Bytes(), argumentCount, flags, 0L)
        val id = JvmCallbacks.nextId()
        JvmCallbacks.registerFunction(id, db, function)
        val rc = Jni.createFunction(db, name.utf8Bytes(), argumentCount, flags, id)
        if (rc != SQLiteResultCode.OK) JvmCallbacks.removeFunction(id)
        return rc
    }

    actual fun createCollation(db: Long, name: String, collation: SQLiteCollation?): Int {
        if (collation == null) return Jni.createCollation(db, name.utf8Bytes(), 0L)
        val id = JvmCallbacks.nextId()
        JvmCallbacks.registerCollation(id, db, collation)
        val rc = Jni.createCollation(db, name.utf8Bytes(), id)
        if (rc != SQLiteResultCode.OK) JvmCallbacks.removeCollation(id)
        return rc
    }

    actual fun busyHandler(db: Long, handler: ((Int) -> Boolean)?): Int {
        val newId = if (handler == null) {
            0L
        } else {
            JvmCallbacks.nextId().also { JvmCallbacks.busyHandlers[it] = handler }
        }
        val rc = Jni.busyHandler(db, newId)
        if (rc != SQLiteResultCode.OK) {
            if (newId != 0L) JvmCallbacks.busyHandlers.remove(newId)
            return rc
        }
        val old = JvmCallbacks.setHook(db, HookKind.BUSY, newId)
        if (old != 0L) JvmCallbacks.busyHandlers.remove(old)
        return rc
    }

    actual fun progressHandler(db: Long, instructions: Int, handler: (() -> Boolean)?) {
        val newId = if (handler == null) {
            0L
        } else {
            JvmCallbacks.nextId().also { JvmCallbacks.progressHandlers[it] = handler }
        }
        Jni.progressHandler(db, instructions, newId)
        val old = JvmCallbacks.setHook(db, HookKind.PROGRESS, newId)
        if (old != 0L) JvmCallbacks.progressHandlers.remove(old)
    }

    actual fun trace(db: Long, callback: ((String) -> Unit)?): Int {
        val newId = if (callback == null) {
            0L
        } else {
            JvmCallbacks.nextId().also { JvmCallbacks.traces[it] = callback }
        }
        val rc = Jni.trace(db, newId)
        if (rc != SQLiteResultCode.OK) {
            if (newId != 0L) JvmCallbacks.traces.remove(newId)
            return rc
        }
        val old = JvmCallbacks.setHook(db, HookKind.TRACE, newId)
        if (old != 0L) JvmCallbacks.traces.remove(old)
        return rc
    }

    actual fun updateHook(
        db: Long,
        hook: ((SQLiteUpdateOperation, String, String, Long) -> Unit)?,
    ) {
        val newId = if (hook == null) {
            0L
        } else {
            JvmCallbacks.nextId().also { JvmCallbacks.updateHooks[it] = hook }
        }
        Jni.updateHook(db, newId)
        val old = JvmCallbacks.setHook(db, HookKind.UPDATE, newId)
        if (old != 0L) JvmCallbacks.updateHooks.remove(old)
    }

    actual fun commitHook(db: Long, hook: (() -> Int)?) {
        val newId = if (hook == null) {
            0L
        } else {
            JvmCallbacks.nextId().also { JvmCallbacks.commitHooks[it] = hook }
        }
        Jni.commitHook(db, newId)
        val old = JvmCallbacks.setHook(db, HookKind.COMMIT, newId)
        if (old != 0L) JvmCallbacks.commitHooks.remove(old)
    }

    actual fun rollbackHook(db: Long, hook: (() -> Unit)?) {
        val newId = if (hook == null) {
            0L
        } else {
            JvmCallbacks.nextId().also { JvmCallbacks.rollbackHooks[it] = hook }
        }
        Jni.rollbackHook(db, newId)
        val old = JvmCallbacks.setHook(db, HookKind.ROLLBACK, newId)
        if (old != 0L) JvmCallbacks.rollbackHooks.remove(old)
    }
}
