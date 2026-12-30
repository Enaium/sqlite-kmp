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

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SQLiteJvmTest {

    private fun tempDbPath(name: String): String {
        val dir = Files.createTempDirectory("sqlite-kmp-test")
        dir.toFile().deleteOnExit()
        return dir.resolve(name).toAbsolutePath().toString()
    }

    @Test
    fun fileDatabasePersistsAndReopensReadOnly() {
        val path = tempDbPath("data.db")
        val canonicalPath = java.io.File(path).canonicalPath
        SQLite.open(path).use { conn ->
            assertFalse(conn.isReadOnly)
            assertEquals(conn.filename, conn.filename("main"))
            assertTrue(conn.filename.endsWith("data.db"))
            assertEquals(canonicalPath, java.io.File(conn.filename).canonicalPath)
            conn.exec("CREATE TABLE t (id INTEGER PRIMARY KEY, name TEXT)")
            conn.prepare("INSERT INTO t (name) VALUES (?)").use { st ->
                st.bindText(1, "héllo 🌍")
                assertFalse(st.step())
            }
        }
        SQLite.openReadOnly(path).use { conn ->
            assertTrue(conn.isReadOnly)
            assertEquals(canonicalPath, java.io.File(conn.filename).canonicalPath)
            conn.prepare("SELECT name FROM t").use { st ->
                assertTrue(st.step())
                assertEquals("héllo 🌍", st.columnText(0))
                assertFalse(st.step())
            }
            val ex = assertFailsWith<SQLiteException> { conn.exec("INSERT INTO t (name) VALUES ('x')") }
            assertEquals(SQLiteResultCode.READONLY, ex.code)
        }
    }

    @Test
    fun walModeAndCheckpoint() {
        val path = tempDbPath("wal.db")
        SQLite.open(path).use { conn ->
            conn.prepare("PRAGMA journal_mode=WAL").use { st ->
                assertTrue(st.step())
                assertEquals("wal", st.columnText(0))
            }
            conn.exec("CREATE TABLE t (v INTEGER)")
            conn.exec("INSERT INTO t (v) VALUES (1), (2), (3)")
            val checkpoint = conn.walCheckpoint(mode = SQLiteCheckpointMode.TRUNCATE)
            assertTrue(checkpoint.log >= 0)
            assertTrue(checkpoint.checkpointed >= 0)
            conn.walAutocheckpoint(0)
            conn.walAutocheckpoint(1000)
        }
    }

    @Test
    fun uriSharedInMemoryDatabase() {
        val uri = "file:sqlite-kmp-shared-${System.nanoTime()}?mode=memory&cache=shared"
        val flags = SQLiteOpenFlags.READWRITE or SQLiteOpenFlags.CREATE or SQLiteOpenFlags.URI
        SQLite.open(uri, flags).use { conn1 ->
            SQLite.open(uri, flags).use { conn2 ->
                conn1.exec("CREATE TABLE t (v TEXT)")
                conn1.exec("INSERT INTO t VALUES ('shared')")
                conn2.prepare("SELECT v FROM t").use { st ->
                    assertTrue(st.step())
                    assertEquals("shared", st.columnText(0))
                }
            }
        }
    }

    @Test
    fun readOnlyOpenOfMissingFileFails() {
        val path = tempDbPath("missing.db")
        val ex = assertFailsWith<SQLiteException> { SQLite.openReadOnly(path) }
        assertEquals(SQLiteResultCode.CANTOPEN, ex.code)
        assertFalse(java.io.File(path).exists())
    }

    @Test
    fun busyHandlerIsInvokedWhenDatabaseIsLocked() {
        val path = tempDbPath("busy.db")
        SQLite.open(path).use { conn1 ->
            conn1.exec("CREATE TABLE t (v INTEGER)")
            SQLite.open(path).use { conn2 ->
                conn1.exec("BEGIN IMMEDIATE")
                var calls = 0
                conn2.busyHandler { calls++; false }
                val ex = assertFailsWith<SQLiteException> {
                    conn2.exec("INSERT INTO t VALUES (1)")
                }
                assertEquals(SQLiteResultCode.BUSY, ex.code)
                assertTrue(calls >= 1, "busy handler was not invoked")
                conn2.busyHandler(null)
                conn1.exec("ROLLBACK")
            }
        }
    }

    @Test
    fun limitIsConfigurableAndRestorable() {
        SQLite.openInMemory().use { conn ->
            val original = conn.limit(SQLiteLimit.LENGTH)
            assertTrue(original > 0)
            val previous = conn.limit(SQLiteLimit.LENGTH, 1_000_000)
            assertEquals(original, previous)
            assertEquals(1_000_000, conn.limit(SQLiteLimit.LENGTH, -1))
            assertEquals(1_000_000, conn.limit(SQLiteLimit.LENGTH, original))
        }
    }
}
