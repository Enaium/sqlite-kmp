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

/** Scalar SQL function implemented in Kotlin. */
typealias SQLiteFunction = (SQLiteFunctionContext) -> Unit

/** Collation comparator: returns negative, zero or positive per [String.compareTo]. */
typealias SQLiteCollation = (String, String) -> Int

/** Argument and result access for a [SQLiteFunction] invocation. */
interface SQLiteFunctionContext {

    /** Number of arguments supplied to the function call. */
    val argumentCount: Int

    /** SQLite storage class of argument [index] (0-based). */
    fun argumentType(index: Int): SQLiteType

    /** Argument [index] as an [Int] (`sqlite3_value_int`). */
    fun argumentInt(index: Int): Int

    /** Argument [index] as a [Long] (`sqlite3_value_int64`). */
    fun argumentLong(index: Int): Long

    /** Argument [index] as a [Double] (`sqlite3_value_double`). */
    fun argumentDouble(index: Int): Double

    /** Argument [index] as UTF-8 text, or null when the argument is NULL. */
    fun argumentText(index: Int): String?

    /** Argument [index] as a BLOB, or null when the argument is NULL. */
    fun argumentBlob(index: Int): ByteArray?

    /** Size in bytes of argument [index] (`sqlite3_value_bytes`). */
    fun argumentBytes(index: Int): Int

    /** Set the function result to SQL NULL. */
    fun resultNull()

    /** Set the function result to an integer. */
    fun resultInt(value: Int)

    /** Set the function result to a 64-bit integer. */
    fun resultLong(value: Long)

    /** Set the function result to a floating point value. */
    fun resultDouble(value: Double)

    /** Set the function result to UTF-8 text. */
    fun resultText(value: String)

    /** Set the function result to a BLOB. */
    fun resultBlob(value: ByteArray)

    /** Fail the function call with [message] (SQLITE_ERROR). */
    fun resultError(message: String)

    /** Fail the function call with [message] and result [code]. */
    fun resultError(code: Int, message: String)
}
