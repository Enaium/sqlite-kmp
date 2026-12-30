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
 * A prepared SQL statement.
 *
 * Call [close] (or use `use {}`) to finalize the statement. After [step]
 * returns false the statement is finished; call [reset] before executing it
 * again.
 */
interface SQLiteStatement : AutoCloseable {

    /** Opaque native statement handle; 0 after [close]. */
    val ptr: Long

    /** False after [close]. */
    val isOpen: Boolean

    /** SQL text passed to `sqlite3_prepare_v3` (null if SQLite does not report it). */
    val sql: String?

    /** SQL text with bound parameters expanded (`sqlite3_expanded_sql`). */
    val expandedSql: String

    /** True when the statement makes no direct changes to the database. */
    val isReadOnly: Boolean

    /** Number of bind parameters (`sqlite3_bind_parameter_count`). */
    val parameterCount: Int

    /** Number of result columns (`sqlite3_column_count`). */
    val columnCount: Int

    /** Name of bind parameter [index] (1-based), or null. */
    fun parameterName(index: Int): String?

    /** 1-based index of the named parameter, or 0 when not found. */
    fun parameterIndex(name: String): Int

    /** Name of result column [index] (0-based). */
    fun columnName(index: Int): String?

    /** Declared type of result column [index], or null. */
    fun columnDeclType(index: Int): String?

    /** Bind SQL NULL to parameter [index] (1-based). */
    fun bindNull(index: Int)

    /** Bind an integer to parameter [index]. */
    fun bindInt(index: Int, value: Int)

    /** Bind a 64-bit integer to parameter [index]. */
    fun bindLong(index: Int, value: Long)

    /** Bind a floating point value to parameter [index]. */
    fun bindDouble(index: Int, value: Double)

    /** Bind UTF-8 text to parameter [index]. */
    fun bindText(index: Int, value: String)

    /** Bind a BLOB to parameter [index]. */
    fun bindBlob(index: Int, value: ByteArray)

    /** Bind a zero-filled BLOB of [length] bytes to parameter [index]. */
    fun bindZeroBlob(index: Int, length: Int)

    /**
     * Bind [value] to parameter [index], choosing the binding by its runtime
     * type: null, [Int]/[Long]/[Short]/[Byte]/[Boolean] (integer),
     * [Float]/[Double] (real), [String] (text), [ByteArray] (blob).
     */
    fun bind(index: Int, value: Any?)

    /** Bind [values] to parameters 1..n in order. */
    fun bindAll(vararg values: Any?)

    /** Reset all parameter bindings to NULL (`sqlite3_clear_bindings`). */
    fun clearBindings()

    /** Reset the statement for re-execution (`sqlite3_reset`). */
    fun reset()

    /**
     * Advance the statement (`sqlite3_step`).
     *
     * @return true when a result row is available ([SQLiteResultCode.ROW]),
     * false when execution finished ([SQLiteResultCode.DONE]); throws
     * [SQLiteException] on any other result code.
     */
    fun step(): Boolean

    /** Storage class of result column [index] (0-based). */
    fun columnType(index: Int): SQLiteType

    /** Result column [index] as [Int] (`sqlite3_column_int`). */
    fun columnInt(index: Int): Int

    /** Result column [index] as [Long] (`sqlite3_column_int64`). */
    fun columnLong(index: Int): Long

    /** Result column [index] as [Double] (`sqlite3_column_double`). */
    fun columnDouble(index: Int): Double

    /** Result column [index] as text, or null when the column is NULL. */
    fun columnText(index: Int): String?

    /** Result column [index] as a BLOB, or null when the column is NULL. */
    fun columnBlob(index: Int): ByteArray?

    /** Size in bytes of result column [index] (`sqlite3_column_bytes`). */
    fun columnBytes(index: Int): Int

    /** True when result column [index] is NULL. */
    fun isNull(index: Int): Boolean = columnType(index) == SQLiteType.NULL

    /** Result column [index] as a typed [SQLiteValue]. */
    fun columnValue(index: Int): SQLiteValue {
        return when (columnType(index)) {
            SQLiteType.INTEGER -> SQLiteValue.Integer(columnLong(index))
            SQLiteType.FLOAT -> SQLiteValue.Real(columnDouble(index))
            SQLiteType.TEXT -> SQLiteValue.Text(columnText(index) ?: "")
            SQLiteType.BLOB -> SQLiteValue.Blob(columnBlob(index) ?: ByteArray(0))
            SQLiteType.NULL -> SQLiteValue.Null
        }
    }

    /** Current result row as typed values for columns 0 until [columnCount]. */
    fun row(): List<SQLiteValue> = List(columnCount) { columnValue(it) }

    /** Finalize the statement (`sqlite3_finalize`). Idempotent. */
    override fun close()
}
