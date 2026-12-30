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

/** Storage classes reported by SQLite for a column or function argument. */
enum class SQLiteType(val value: Int) {
    INTEGER(1),
    FLOAT(2),
    TEXT(3),
    BLOB(4),
    NULL(5),
    ;

    companion object {
        fun from(value: Int): SQLiteType =
            entries.firstOrNull { it.value == value }
                ?: throw IllegalArgumentException("Unknown SQLite type code: $value")
    }
}

/** A dynamically typed SQLite value. */
sealed interface SQLiteValue {

    data object Null : SQLiteValue

    data class Integer(val value: Long) : SQLiteValue

    data class Real(val value: Double) : SQLiteValue

    data class Text(val value: String) : SQLiteValue

    class Blob(val value: ByteArray) : SQLiteValue {
        override fun equals(other: Any?): Boolean = other is Blob && value.contentEquals(other.value)

        override fun hashCode(): Int = value.contentHashCode()

        override fun toString(): String = "Blob(${value.size} bytes)"
    }
}
