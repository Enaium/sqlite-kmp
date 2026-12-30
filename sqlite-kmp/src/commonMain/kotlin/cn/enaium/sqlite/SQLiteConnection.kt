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
 * A connection to one or more SQLite databases (`sqlite3`).
 *
 * Close the connection with [close] (or `use {}`). Statements prepared from a
 * connection should be finalized with [SQLiteStatement.close] before the
 * connection is closed; [close] uses `sqlite3_close_v2`, so the connection is
 * only actually destroyed once the last outstanding statement is finalized.
 * The binding does not finalize abandoned statements automatically.
 */
interface SQLiteConnection : AutoCloseable {

    /** Opaque native connection handle; 0 after [close]. */
    val ptr: Long

    /** False after [close]. */
    val isOpen: Boolean

    /** Filename of the `main` database. */
    val filename: String

    /** True when the `main` database is opened read-only. */
    val isReadOnly: Boolean

    /** Rowid of the most recent successful INSERT (`sqlite3_last_insert_rowid`). */
    val lastInsertRowId: Long

    /** Rows modified by the most recent INSERT, UPDATE or DELETE (`sqlite3_changes`). */
    val changes: Int

    /** Total rows modified since the connection was opened (`sqlite3_total_changes`). */
    val totalChanges: Int

    /** True when no transaction is active (`sqlite3_get_autocommit`). */
    val isAutocommit: Boolean

    /** Most recent error code (`sqlite3_errcode`). */
    val errorCode: Int

    /** Most recent extended error code (`sqlite3_extended_errcode`). */
    val extendedErrorCode: Int

    /** Most recent error message (`sqlite3_errmsg`). */
    val errorMessage: String

    /** Byte offset into the SQL text of the most recent error, or -1. */
    val errorOffset: Int

    /**
     * Execute one or more SQL statements, discarding any result rows
     * (`sqlite3_exec`). Throws [SQLiteException] on failure.
     */
    fun exec(sql: String)

    /**
     * Compile the first statement in [sql] (`sqlite3_prepare_v3`).
     *
     * Throws [IllegalArgumentException] when [sql] contains no statement.
     * `SQLITE_PREPARE_PERSISTENT` is cleared internally because the binding
     * owns the SQL text buffer; see [SQLitePrepareFlags].
     */
    fun prepare(sql: String, flags: Int = SQLitePrepareFlags.NONE): SQLiteStatement

    /** Like [prepare], but returns null when [sql] contains no statement. */
    fun prepareOrNull(sql: String, flags: Int = SQLitePrepareFlags.NONE): SQLiteStatement?

    /** Set a busy timeout; SQLite retries for up to [milliseconds]. */
    fun busyTimeout(milliseconds: Int)

    /**
     * Install a custom busy handler (`sqlite3_busy_handler`); null removes it.
     *
     * Not supported on Kotlin/JS or Kotlin/Wasm; throws
     * [UnsupportedOperationException] there.
     */
    fun busyHandler(handler: ((Int) -> Boolean)? = null)

    /**
     * Install a progress handler invoked every [instructions] virtual machine
     * instructions; null (or [instructions] < 1) removes it.
     *
     * Not supported on Kotlin/JS or Kotlin/Wasm; throws
     * [UnsupportedOperationException] there.
     */
    fun progressHandler(instructions: Int = 1000, handler: (() -> Boolean)?)

    /** Interrupt any query running on this connection (`sqlite3_interrupt`). */
    fun interrupt()

    /**
     * Checkpoint the write-ahead log (`sqlite3_wal_checkpoint_v2`).
     *
     * @param database database name, or null for all databases.
     * @param mode one of [SQLiteCheckpointMode].
     */
    fun walCheckpoint(
        database: String? = null,
        mode: Int = SQLiteCheckpointMode.PASSIVE,
    ): SQLiteCheckpointResult

    /** Enable or disable automatic WAL checkpoints (`sqlite3_wal_autocheckpoint`). */
    fun walAutocheckpoint(pages: Int)

    /** Filename of [database] (`sqlite3_db_filename`), or null when unknown. */
    fun filename(database: String): String?

    /** True when [database] is read-only (`sqlite3_db_readonly`). */
    fun readonly(database: String): Boolean

    /**
     * Query or change a connection limit (`sqlite3_limit`).
     *
     * @param id one of [SQLiteLimit].
     * @param value new limit, or a negative value to query the current limit.
     * @return the previous limit value.
     */
    fun limit(id: Int, value: Int = -1): Int

    /**
     * Register (or, with a null [function], remove) a scalar SQL function
     * (`sqlite3_create_function_v2`).
     *
     * Not supported on Kotlin/JS or Kotlin/Wasm; throws
     * [UnsupportedOperationException] there.
     */
    fun createFunction(
        name: String,
        argumentCount: Int = -1,
        flags: Int = SQLiteFunctionFlags.UTF8,
        function: SQLiteFunction? = null,
    )

    /**
     * Register (or, with a null [collation], remove) a collating sequence
     * (`sqlite3_create_collation_v2`).
     *
     * Not supported on Kotlin/JS or Kotlin/Wasm; throws
     * [UnsupportedOperationException] there.
     */
    fun createCollation(name: String, collation: SQLiteCollation? = null)

    /**
     * Install an SQL trace callback (`sqlite3_trace_v2`, `SQLITE_TRACE_STMT`);
     * null disables tracing.
     *
     * Not supported on Kotlin/JS or Kotlin/Wasm; throws
     * [UnsupportedOperationException] there.
     */
    fun trace(callback: ((String) -> Unit)?)

    /**
     * Install a row update hook; null removes it.
     *
     * Not supported on Kotlin/JS or Kotlin/Wasm; throws
     * [UnsupportedOperationException] there.
     */
    fun updateHook(hook: ((SQLiteUpdateOperation, String, String, Long) -> Unit)?)

    /**
     * Install a commit hook (return non-zero to turn the commit into a
     * rollback); null removes it.
     *
     * Not supported on Kotlin/JS or Kotlin/Wasm; throws
     * [UnsupportedOperationException] there.
     */
    fun commitHook(hook: (() -> Int)?)

    /**
     * Install a rollback hook; null removes it.
     *
     * Not supported on Kotlin/JS or Kotlin/Wasm; throws
     * [UnsupportedOperationException] there.
     */
    fun rollbackHook(hook: (() -> Unit)?)

    /** Start an online backup of this connection into [destination]. */
    fun backup(
        destination: SQLiteConnection,
        destinationDatabase: String = "main",
        sourceDatabase: String = "main",
    ): SQLiteBackup

    /**
     * Open an incremental BLOB handle on a row (`sqlite3_blob_open`).
     *
     * @param flags [SQLiteBlobFlags.READONLY] or [SQLiteBlobFlags.READWRITE].
     */
    fun openBlob(
        database: String,
        table: String,
        column: String,
        row: Long,
        flags: Int = SQLiteBlobFlags.READWRITE,
    ): SQLiteBlob

    /** Close the connection (`sqlite3_close_v2`). Idempotent. */
    override fun close()
}

/**
 * Run [block] inside a transaction (`BEGIN` ... `COMMIT`), rolling back if
 * [block] throws.
 */
inline fun <T> SQLiteConnection.transaction(block: SQLiteConnection.() -> T): T {
    exec("BEGIN")
    try {
        val result = block()
        exec("COMMIT")
        return result
    } catch (t: Throwable) {
        try {
            exec("ROLLBACK")
        } catch (_: Throwable) {
            // Preserve the original failure; the transaction may already be
            // rolled back by SQLite (e.g. after certain errors).
        }
        throw t
    }
}
