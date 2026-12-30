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

internal class JvmFunctionContext(
    private val context: Long,
    private val argv: Long,
    override val argumentCount: Int,
) : SQLiteFunctionContext {

    private fun value(index: Int): Long {
        if (index < 0 || index >= argumentCount) {
            throw IndexOutOfBoundsException("argument index $index out of range 0..<$argumentCount")
        }
        return Jni.valueAt(argv, index)
    }

    override fun argumentType(index: Int): SQLiteType =
        SQLiteType.from(Jni.valueType(value(index)))

    override fun argumentInt(index: Int): Int =
        Jni.valueInt64(value(index)).toInt()

    override fun argumentLong(index: Int): Long =
        Jni.valueInt64(value(index))

    override fun argumentDouble(index: Int): Double =
        Jni.valueDouble(value(index))

    override fun argumentText(index: Int): String? =
        Jni.valueText(value(index))?.decodeToString()

    override fun argumentBlob(index: Int): ByteArray? =
        Jni.valueBlob(value(index))

    override fun argumentBytes(index: Int): Int =
        Jni.valueBytes(value(index))

    override fun resultNull() = Jni.resultNull(context)

    override fun resultInt(value: Int) = Jni.resultInt64(context, value.toLong())

    override fun resultLong(value: Long) = Jni.resultInt64(context, value)

    override fun resultDouble(value: Double) = Jni.resultDouble(context, value)

    override fun resultText(value: String) = Jni.resultText(context, value.encodeToByteArray())

    override fun resultBlob(value: ByteArray) = Jni.resultBlob(context, value)

    override fun resultError(message: String) =
        Jni.resultError(context, message.encodeToByteArray())

    override fun resultError(code: Int, message: String) {
        resultError(message)
        Jni.resultErrorCode(context, code)
    }
}
