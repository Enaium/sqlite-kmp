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

/** SQLite library version, e.g. `3.55.0`. */
data class SQLiteVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<SQLiteVersion> {

    override fun compareTo(other: SQLiteVersion): Int {
        major.compareTo(other.major).let { if (it != 0) return it }
        minor.compareTo(other.minor).let { if (it != 0) return it }
        return patch.compareTo(other.patch)
    }

    override fun toString(): String = "$major.$minor.$patch"
}

/** Entry point for library-wide SQLite operations. */
object SQLite {

    /** Running SQLite version (`sqlite3_libversion`). */
    val version: SQLiteVersion
        get() {
            val parts = SQLiteNative.libVersion().substringBefore('-').split('.')
            return SQLiteVersion(
                major = parts.getOrNull(0)?.toIntOrNull() ?: 0,
                minor = parts.getOrNull(1)?.toIntOrNull() ?: 0,
                patch = parts.getOrNull(2)?.toIntOrNull() ?: 0,
            )
        }

    /** Numeric SQLite version, e.g. 3055000 (`sqlite3_libversion_number`). */
    val versionNumber: Int get() = SQLiteNative.libVersionNumber()

    /** SQLite source identifier (`sqlite3_sourceid`). */
    val sourceId: String get() = SQLiteNative.sourceId()

    /** Thread-safety mode compiled into SQLite (`sqlite3_threadsafe`). */
    val threadsafe: Int get() = SQLiteNative.threadSafe()

    /** True when SQLite was compiled with the named compile-time option. */
    fun compileOptionUsed(name: String): Boolean = SQLiteNative.compileOptionUsed(name)

    /** Indexed compile-time option (`sqlite3_compileoption_get`), or null. */
    fun compileOptionGet(index: Int): String? = SQLiteNative.compileOptionGet(index)

    /** Initialize the SQLite library (`sqlite3_initialize`); returns a result code. */
    fun initialize(): Int = SQLiteNative.initialize()

    /** Shut down the SQLite library (`sqlite3_shutdown`); returns a result code. */
    fun shutdown(): Int = SQLiteNative.shutdown()

    /** English description of a result code (`sqlite3_errstr`). */
    fun errstr(code: Int): String = SQLiteNative.errstr(code)

    /**
     * Open a database connection (`sqlite3_open_v2`).
     *
     * @param filename database path, `:memory:`, or a URI when
     * [SQLiteOpenFlags.URI] is set.
     * @param flags combination of [SQLiteOpenFlags].
     * @param vfs VFS name, or null for the default VFS.
     * @throws SQLiteException when the database cannot be opened.
     */
    fun open(
        filename: String,
        flags: Int = SQLiteOpenFlags.READWRITE or SQLiteOpenFlags.CREATE,
        vfs: String? = null,
    ): SQLiteConnection {
        val out = LongArray(1)
        val rc = SQLiteNative.open(filename, flags, vfs, out)
        if (rc != SQLiteResultCode.OK) {
            val db = out[0]
            if (db != 0L) {
                val error = sqliteException(db, rc)
                SQLiteNative.close(db)
                throw error
            }
            throw SQLiteException(rc and 0xFF, rc, SQLiteNative.errstr(rc))
        }
        return CommonSQLiteConnection(out[0])
    }

    /** Open a private in-memory database. */
    fun openInMemory(): SQLiteConnection = open(":memory:")

    /** Open an existing database read-only. */
    fun openReadOnly(filename: String): SQLiteConnection =
        open(filename, SQLiteOpenFlags.READONLY)
}
