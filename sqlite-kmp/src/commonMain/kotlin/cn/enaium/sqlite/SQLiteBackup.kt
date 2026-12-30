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
 * Online backup handle (`sqlite3_backup`), created by
 * [SQLiteConnection.backup].
 */
interface SQLiteBackup : AutoCloseable {

    /** Pages still to be copied; 0 when the backup is complete. */
    val remaining: Int

    /** Total number of pages in the source database. */
    val pageCount: Int

    /**
     * Copy up to [pages] pages (-1 copies all remaining pages).
     *
     * @return the raw `sqlite3_backup_step` result code: [SQLiteResultCode.DONE]
     * when complete, [SQLiteResultCode.OK] while more pages remain, or
     * [SQLiteResultCode.BUSY] / [SQLiteResultCode.LOCKED] when the caller
     * should retry later.
     */
    fun step(pages: Int = -1): Int

    /** Release the backup handle (`sqlite3_backup_finish`). Idempotent. */
    override fun close()
}

/**
 * Incremental BLOB I/O handle (`sqlite3_blob`), created by
 * [SQLiteConnection.openBlob].
 */
interface SQLiteBlob : AutoCloseable {

    /** Size of the BLOB in bytes. */
    val bytes: Int

    /** Read up to [length] bytes starting at [offset]; returns the bytes read. */
    fun read(offset: Int, length: Int): ByteArray

    /** Read the whole BLOB. */
    fun readAll(): ByteArray = read(0, bytes)

    /** Write [data] starting at [offset]; the BLOB size does not change. */
    fun write(offset: Int, data: ByteArray)

    /** Move this handle to the BLOB in row [row] of the same column. */
    fun reopen(row: Long)

    /** Close the BLOB handle (`sqlite3_blob_close`). Idempotent. */
    override fun close()
}
