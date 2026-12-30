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

import cnames.structs.sqlite3_context
import cnames.structs.sqlite3_value
import kotlinx.cinterop.*
import sqlite3.*
// Explicitly keep the names used below visible to readers.
internal class NativeFunctionContext(
    private val context: CPointer<sqlite3_context>,
    private val argv: CPointer<CPointerVar<sqlite3_value>>?,
    override val argumentCount: Int,
) : SQLiteFunctionContext {

    private fun value(index: Int): CPointer<sqlite3_value> {
        if (index < 0 || index >= argumentCount) {
            throw IndexOutOfBoundsException("argument index $index out of range 0..<$argumentCount")
        }
        return argvAt(argv, index) ?: throw IllegalStateException("NULL sqlite3_value handle")
    }

    override fun argumentType(index: Int): SQLiteType =
        SQLiteType.from(sqlite3_value_type(value(index)))

    override fun argumentInt(index: Int): Int =
        sqlite3_value_int64(value(index)).toInt()

    override fun argumentLong(index: Int): Long =
        sqlite3_value_int64(value(index))

    override fun argumentDouble(index: Int): Double =
        sqlite3_value_double(value(index))

    override fun argumentText(index: Int): String? {
        val v = value(index)
        if (sqlite3_value_type(v) == SQLiteType.NULL.value) return null
        val text = sqlite3_value_text(v)
        val length = sqlite3_value_bytes(v)
        return readUtf8(text?.reinterpret(), length)
    }

    override fun argumentBlob(index: Int): ByteArray? {
        val v = value(index)
        if (sqlite3_value_type(v) == SQLiteType.NULL.value) return null
        val blob = sqlite3_value_blob(v)
        val length = sqlite3_value_bytes(v)
        if (length <= 0) return ByteArray(0)
        return blob?.reinterpret<ByteVar>()?.readBytes(length) ?: ByteArray(0)
    }

    override fun argumentBytes(index: Int): Int =
        sqlite3_value_bytes(value(index))

    override fun resultNull() = sqlite3_result_null(context)

    private fun resultInt64(value: Long) = sqlite3_result_int64(context, value)

    override fun resultInt(value: Int) = resultInt64(value.toLong())

    override fun resultLong(value: Long) = resultInt64(value)

    override fun resultDouble(value: Double) = sqlite3_result_double(context, value)

    override fun resultText(value: String) {
        val utf8 = value.encodeToByteArray()
        val buf = ByteArray(utf8.size + 1)
        utf8.copyInto(buf)
        buf.usePinned { pinned ->
            sqlite_kmp_result_text(context, pinned.addressOf(0), utf8.size)
        }
    }

    override fun resultBlob(value: ByteArray) {
        value.usePinnedBytes { ptr, length ->
            sqlite_kmp_result_blob(context, ptr, length)
        }
    }

    override fun resultError(message: String) {
        val utf8 = message.encodeToByteArray()
        val buf = ByteArray(utf8.size + 1)
        utf8.copyInto(buf)
        buf.usePinned { pinned ->
            sqlite3_result_error(context, pinned.addressOf(0), utf8.size)
        }
    }

    override fun resultError(code: Int, message: String) {
        resultError(message)
        sqlite3_result_error_code(context, code)
    }
}
