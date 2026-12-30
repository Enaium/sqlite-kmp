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
 * JNI bridge for the JVM and Android targets.
 *
 * Every `external fun` maps 1:1 to a `Java_cn_enaium_sqlite_Jni_<name>`
 * function in `jni/jni_sqlite.c`. Text crossing the boundary is UTF-8 encoded
 * as `ByteArray` so arbitrary Unicode (including supplementary characters and
 * embedded NULs) never passes through JNI's modified UTF-8 helpers.
 *
 * The `@JvmStatic` callback methods are invoked from C through cached JNI
 * method IDs; R8/ProGuard must keep this class (see the Android consumer rules).
 */
@Suppress("unused")
internal object Jni {

    init {
        NativeLoader.load()
        initCallbackBridge()
    }

    private external fun initCallbackBridge()

    // =========================================================================
    // Callback dispatch (invoked from C)
    // =========================================================================

    @JvmStatic
    fun onFunctionCallback(id: Long, context: Long, argc: Int, argv: Long) {
        val function = JvmCallbacks.functions[id] ?: return
        val ctx = JvmFunctionContext(context, argv, argc)
        try {
            function(ctx)
        } catch (t: Throwable) {
            ctx.resultError(t.message ?: t::class.simpleName ?: "Kotlin exception")
        }
    }

    @JvmStatic
    fun onFunctionDestroyed(id: Long) {
        JvmCallbacks.removeFunction(id)
    }

    @JvmStatic
    fun onCollationCallback(id: Long, a: ByteArray, b: ByteArray): Int {
        val collation = JvmCallbacks.collations[id] ?: return 0
        return try {
            collation(a.decodeToString(), b.decodeToString())
        } catch (_: Throwable) {
            0
        }
    }

    @JvmStatic
    fun onCollationDestroyed(id: Long) {
        JvmCallbacks.removeCollation(id)
    }

    @JvmStatic
    fun onBusyCallback(id: Long, count: Int): Boolean {
        val handler = JvmCallbacks.busyHandlers[id] ?: return false
        return try {
            handler(count)
        } catch (_: Throwable) {
            false
        }
    }

    @JvmStatic
    fun onProgressCallback(id: Long): Boolean {
        val handler = JvmCallbacks.progressHandlers[id] ?: return false
        return try {
            handler()
        } catch (_: Throwable) {
            false
        }
    }

    @JvmStatic
    fun onTraceCallback(id: Long, sql: ByteArray?) {
        val callback = JvmCallbacks.traces[id] ?: return
        try {
            callback(sql?.decodeToString() ?: "")
        } catch (_: Throwable) {
            // Never let a Kotlin exception unwind through SQLite's C frame.
        }
    }

    @JvmStatic
    fun onUpdateCallback(id: Long, operation: Int, database: ByteArray, table: ByteArray, rowId: Long) {
        val hook = JvmCallbacks.updateHooks[id] ?: return
        val op = SQLiteUpdateOperation.from(operation) ?: return
        try {
            hook(op, database.decodeToString(), table.decodeToString(), rowId)
        } catch (_: Throwable) {
            // Never let a Kotlin exception unwind through SQLite's C frame.
        }
    }

    @JvmStatic
    fun onCommitCallback(id: Long): Int {
        val hook = JvmCallbacks.commitHooks[id] ?: return 0
        return try {
            hook()
        } catch (_: Throwable) {
            0
        }
    }

    @JvmStatic
    fun onRollbackCallback(id: Long) {
        val hook = JvmCallbacks.rollbackHooks[id] ?: return
        try {
            hook()
        } catch (_: Throwable) {
            // Never let a Kotlin exception unwind through SQLite's C frame.
        }
    }

    // =========================================================================
    // Library information
    // =========================================================================

    external fun libVersion(): ByteArray
    external fun libVersionNumber(): Int
    external fun sourceId(): ByteArray
    external fun threadSafe(): Int
    external fun compileOptionUsed(name: ByteArray): Boolean
    external fun compileOptionGet(index: Int): ByteArray?
    external fun initialize(): Int
    external fun shutdown(): Int
    external fun errstr(code: Int): ByteArray

    // =========================================================================
    // Connection
    // =========================================================================

    external fun open(filename: ByteArray, flags: Int, vfs: ByteArray?, out: LongArray): Int
    external fun close(db: Long): Int
    external fun exec(db: Long, sql: ByteArray): Int
    external fun prepare(db: Long, sql: ByteArray, flags: Int, out: LongArray): Int
    external fun errmsg(db: Long): ByteArray
    external fun errcode(db: Long): Int
    external fun extendedErrcode(db: Long): Int
    external fun errorOffset(db: Long): Int
    external fun lastInsertRowId(db: Long): Long
    external fun changes(db: Long): Int
    external fun totalChanges(db: Long): Int
    external fun autocommit(db: Long): Boolean
    external fun interrupt(db: Long)
    external fun busyTimeout(db: Long, milliseconds: Int): Int
    external fun dbFilename(db: Long, database: ByteArray): ByteArray?
    external fun dbReadonly(db: Long, database: ByteArray): Int
    external fun walCheckpoint(db: Long, database: ByteArray?, mode: Int, out: IntArray): Int
    external fun walAutocheckpoint(db: Long, pages: Int): Int
    external fun limit(db: Long, id: Int, value: Int): Int

    // =========================================================================
    // Statement
    // =========================================================================

    external fun finalize(stmt: Long): Int
    external fun reset(stmt: Long): Int
    external fun clearBindings(stmt: Long): Int
    external fun step(stmt: Long): Int
    external fun bindNull(stmt: Long, index: Int): Int
    external fun bindInt(stmt: Long, index: Int, value: Int): Int
    external fun bindLong(stmt: Long, index: Int, value: Long): Int
    external fun bindDouble(stmt: Long, index: Int, value: Double): Int
    external fun bindText(stmt: Long, index: Int, value: ByteArray): Int
    external fun bindBlob(stmt: Long, index: Int, value: ByteArray): Int
    external fun bindZeroBlob(stmt: Long, index: Int, length: Int): Int
    external fun parameterCount(stmt: Long): Int
    external fun parameterName(stmt: Long, index: Int): ByteArray?
    external fun parameterIndex(stmt: Long, name: ByteArray): Int
    external fun columnCount(stmt: Long): Int
    external fun columnName(stmt: Long, index: Int): ByteArray?
    external fun columnDeclType(stmt: Long, index: Int): ByteArray?
    external fun columnType(stmt: Long, index: Int): Int
    external fun columnInt(stmt: Long, index: Int): Int
    external fun columnLong(stmt: Long, index: Int): Long
    external fun columnDouble(stmt: Long, index: Int): Double
    external fun columnText(stmt: Long, index: Int): ByteArray?
    external fun columnBlob(stmt: Long, index: Int): ByteArray?
    external fun columnBytes(stmt: Long, index: Int): Int
    external fun sql(stmt: Long): ByteArray?
    external fun expandedSql(stmt: Long): ByteArray?
    external fun stmtReadonly(stmt: Long): Boolean

    // =========================================================================
    // Backup
    // =========================================================================

    external fun backupInit(
        dest: Long,
        destName: ByteArray,
        source: Long,
        sourceName: ByteArray,
        out: LongArray,
    ): Int
    external fun backupStep(backup: Long, pages: Int): Int
    external fun backupRemaining(backup: Long): Int
    external fun backupPageCount(backup: Long): Int
    external fun backupFinish(backup: Long): Int

    // =========================================================================
    // Blob
    // =========================================================================

    external fun blobOpen(
        db: Long,
        database: ByteArray,
        table: ByteArray,
        column: ByteArray,
        row: Long,
        flags: Int,
        out: LongArray,
    ): Int
    external fun blobClose(blob: Long): Int
    external fun blobBytes(blob: Long): Int
    external fun blobRead(blob: Long, offset: Int, buffer: ByteArray, length: Int): Int
    external fun blobWrite(blob: Long, offset: Int, data: ByteArray, length: Int): Int
    external fun blobReopen(blob: Long, row: Long): Int

    // =========================================================================
    // Callback registration
    // =========================================================================

    external fun createFunction(
        db: Long,
        name: ByteArray,
        argumentCount: Int,
        flags: Int,
        id: Long,
    ): Int
    external fun createCollation(db: Long, name: ByteArray, id: Long): Int
    external fun busyHandler(db: Long, id: Long): Int
    external fun progressHandler(db: Long, instructions: Int, id: Long)
    external fun trace(db: Long, id: Long): Int
    external fun updateHook(db: Long, id: Long)
    external fun commitHook(db: Long, id: Long)
    external fun rollbackHook(db: Long, id: Long)

    // =========================================================================
    // Function context helpers
    // =========================================================================

    external fun valueAt(argv: Long, index: Int): Long
    external fun valueType(value: Long): Int
    external fun valueInt64(value: Long): Long
    external fun valueDouble(value: Long): Double
    external fun valueText(value: Long): ByteArray?
    external fun valueBlob(value: Long): ByteArray?
    external fun valueBytes(value: Long): Int
    external fun resultNull(context: Long)
    external fun resultInt64(context: Long, value: Long)
    external fun resultDouble(context: Long, value: Double)
    external fun resultText(context: Long, value: ByteArray)
    external fun resultBlob(context: Long, value: ByteArray)
    external fun resultError(context: Long, message: ByteArray)
    external fun resultErrorCode(context: Long, code: Int)
}
