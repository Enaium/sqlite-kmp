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
 * Thrown when an SQLite operation fails.
 *
 * @property code primary result code (the low 8 bits, one of [SQLiteResultCode]).
 * @property extendedCode extended result code when SQLite provides one, otherwise [code].
 */
class SQLiteException(
    val code: Int,
    val extendedCode: Int = code,
    message: String = "",
) : Exception(message.ifEmpty { "SQLite error $code" }) {

    /** True when the primary result code is [SQLiteResultCode.BUSY]. */
    val isBusy: Boolean get() = code == SQLiteResultCode.BUSY

    /** True when the primary result code is [SQLiteResultCode.LOCKED]. */
    val isLocked: Boolean get() = code == SQLiteResultCode.LOCKED

    /** True when the primary result code is [SQLiteResultCode.CONSTRAINT]. */
    val isConstraint: Boolean get() = code == SQLiteResultCode.CONSTRAINT

    override fun toString(): String =
        "SQLiteException(code=$code, extendedCode=$extendedCode, message=${message ?: ""})"
}
