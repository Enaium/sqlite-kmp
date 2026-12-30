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

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SQLiteCommonTest {

    @Test
    fun versionAndCompileOptions() {
        assertEquals(SQLiteVersion(3, 55, 0), SQLite.version)
        assertEquals("3.55.0", SQLite.version.toString())
        assertEquals(3055000, SQLite.versionNumber)
        assertTrue(SQLite.sourceId.isNotEmpty())
        assertTrue(SQLite.compileOptionUsed("ENABLE_FTS5"))
        assertTrue(SQLite.compileOptionUsed("ENABLE_RTREE"))
        assertTrue(SQLite.compileOptionUsed("ENABLE_MATH_FUNCTIONS"))
        assertTrue(SQLite.compileOptionUsed("ENABLE_COLUMN_METADATA"))
        assertFalse(SQLite.compileOptionUsed("NOT_A_REAL_OPTION"))
        assertNotNull(SQLite.compileOptionGet(0))
        assertNull(SQLite.compileOptionGet(100000))
        assertEquals(0, SQLite.initialize())
        assertTrue(SQLite.errstr(SQLiteResultCode.BUSY).isNotEmpty())
        assertTrue(SQLite.version >= SQLiteVersion(3, 0, 0))
        assertTrue(SQLite.threadsafe == 0 || SQLite.threadsafe == 1)
    }

    @Test
    fun openAndClose() {
        val conn = SQLite.openInMemory()
        assertTrue(conn.isOpen)
        assertTrue(conn.ptr != 0L)
        assertFalse(conn.isReadOnly)
        assertTrue(conn.isAutocommit)
        assertEquals(0, conn.changes)
        assertEquals(0, conn.totalChanges)
        assertEquals(SQLiteResultCode.OK, conn.errorCode)
        assertNotNull(conn.filename("main"))

        conn.close()
        assertFalse(conn.isOpen)
        conn.close() // idempotent

        assertFailsWith<IllegalStateException> { conn.exec("SELECT 1") }
        assertFailsWith<IllegalStateException> { conn.prepare("SELECT 1") }
        assertFailsWith<IllegalStateException> { conn.lastInsertRowId }
    }

    @Test
    fun openFailureThrows() {
        val ex = assertFailsWith<SQLiteException> {
            SQLite.open("/definitely/not/a/real/directory/db.sqlite")
        }
        assertEquals(SQLiteResultCode.CANTOPEN, ex.code)
        assertTrue(ex.message?.isNotEmpty() == true)
        assertTrue(ex.extendedCode and 0xFF == SQLiteResultCode.CANTOPEN)
    }

    @Test
    fun execChangesAndRowId() {
        SQLite.openInMemory().use { conn ->
            conn.exec(
                """
                CREATE TABLE t (id INTEGER PRIMARY KEY, name TEXT);
                INSERT INTO t (name) VALUES ('a'), ('b');
                """.trimIndent(),
            )
            assertEquals(2, conn.changes)
            assertEquals(2, conn.totalChanges)
            assertEquals(2L, conn.lastInsertRowId)

            conn.exec("UPDATE t SET name = 'c' WHERE id = 1")
            assertEquals(1, conn.changes)
            assertEquals(3, conn.totalChanges)

            conn.prepare("SELECT count(*) FROM t").use { st ->
                assertTrue(st.step())
                assertEquals(2, st.columnInt(0))
                assertEquals(2L, st.columnLong(0))
                assertFalse(st.step())
            }
        }
    }

    @Test
    fun bindAndReadAllTypes() {
        SQLite.openInMemory().use { conn ->
            conn.exec("CREATE TABLE t (id INTEGER PRIMARY KEY, i INTEGER, r REAL, s TEXT, b BLOB)")
            val text = "héllo 🌍\u0000tail"

            conn.prepare("INSERT INTO t (i, r, s, b) VALUES (?, ?, ?, ?)").use { st ->
                st.bindInt(1, Int.MIN_VALUE)
                st.bindDouble(2, -123.5)
                st.bindText(3, text)
                st.bindBlob(4, byteArrayOf(1, 2, 0, -1))
                assertFalse(st.step())
            }
            assertEquals(1L, conn.lastInsertRowId)

            conn.prepare("INSERT INTO t (b) VALUES (zeroblob(?))").use { st ->
                st.bindInt(1, 4)
                assertFalse(st.step())
            }
            assertEquals(2L, conn.lastInsertRowId)

            conn.prepare("INSERT INTO t (i, r, s, b) VALUES (?, ?, ?, ?)").use { st ->
                st.bind(1, Long.MAX_VALUE)
                st.bind(2, null)
                st.bind(3, "")
                st.bind(4, ByteArray(0))
                assertFalse(st.step())
            }
            assertEquals(3L, conn.lastInsertRowId)

            conn.prepare("SELECT i, r, s, b FROM t ORDER BY id").use { st ->
                assertTrue(st.step())
                assertEquals(SQLiteType.INTEGER, st.columnType(0))
                assertEquals(Int.MIN_VALUE, st.columnInt(0))
                assertEquals(Int.MIN_VALUE.toLong(), st.columnLong(0))
                assertEquals(SQLiteType.FLOAT, st.columnType(1))
                assertEquals(-123.5, st.columnDouble(1))
                assertEquals(SQLiteType.TEXT, st.columnType(2))
                assertEquals(text, st.columnText(2))
                assertEquals(text.encodeToByteArray().size, st.columnBytes(2))
                assertEquals(SQLiteType.BLOB, st.columnType(3))
                assertContentEquals(byteArrayOf(1, 2, 0, -1), st.columnBlob(3))

                assertTrue(st.step())
                assertEquals(SQLiteType.NULL, st.columnType(0))
                assertNull(st.columnBlob(0))
                assertEquals(SQLiteType.NULL, st.columnType(2))
                assertNull(st.columnText(2))
                assertEquals(SQLiteType.BLOB, st.columnType(3))
                assertContentEquals(ByteArray(4), st.columnBlob(3))
                assertEquals(4, st.columnBytes(3))

                assertTrue(st.step())
                assertEquals(Long.MAX_VALUE, st.columnLong(0))
                assertEquals(SQLiteType.NULL, st.columnType(1))
                assertNull(st.columnText(1))
                assertEquals(SQLiteType.TEXT, st.columnType(2))
                assertEquals("", st.columnText(2))
                assertEquals(SQLiteType.BLOB, st.columnType(3))
                assertContentEquals(ByteArray(0), st.columnBlob(3))
                assertFalse(st.isNull(3))
                assertTrue(st.isNull(1))
                assertFalse(st.step())
            }
        }
    }

    @Test
    fun typedValuesAndGrid() {
        SQLite.openInMemory().use { conn ->
            conn.exec("CREATE TABLE t (id INTEGER PRIMARY KEY, name TEXT, score REAL, data BLOB)")
            conn.prepare("INSERT INTO t (name, score, data) VALUES (?, ?, ?)").use { st ->
                st.bindText(1, "ada")
                st.bindDouble(2, 2.5)
                st.bindBlob(3, byteArrayOf(0x0A, 0xFF.toByte()))
                assertFalse(st.step())
            }
            conn.prepare("SELECT id, name AS n, score, data, NULL FROM t").use { st ->
                assertEquals(5, st.columnCount)
                assertEquals("id", st.columnName(0))
                assertEquals("n", st.columnName(1))
                assertEquals("INTEGER", st.columnDeclType(0))
                assertEquals("TEXT", st.columnDeclType(1))
                assertEquals("REAL", st.columnDeclType(2))
                assertEquals("BLOB", st.columnDeclType(3))
                assertNull(st.columnDeclType(4))
                assertTrue(st.step())
                val row = st.row()
                assertEquals(5, row.size)
                assertEquals(SQLiteValue.Integer(1), row[0])
                assertEquals(SQLiteValue.Text("ada"), row[1])
                assertEquals(SQLiteValue.Real(2.5), row[2])
                assertEquals(SQLiteValue.Blob(byteArrayOf(0x0A, 0xFF.toByte())), row[3])
                assertEquals(SQLiteValue.Null, row[4])
                assertEquals(row[3].hashCode(), SQLiteValue.Blob(byteArrayOf(0x0A, 0xFF.toByte())).hashCode())
                assertFalse(st.step())
            }
        }
    }

    @Test
    fun namedParameters() {
        SQLite.openInMemory().use { conn ->
            conn.prepare("SELECT :a, @b, \$c, ?4").use { st ->
                assertEquals(4, st.parameterCount)
                assertEquals(":a", st.parameterName(1))
                assertEquals("@b", st.parameterName(2))
                assertEquals("\$c", st.parameterName(3))
                assertEquals(1, st.parameterIndex(":a"))
                assertEquals(2, st.parameterIndex("@b"))
                assertEquals(3, st.parameterIndex("\$c"))
                assertEquals(0, st.parameterIndex(":missing"))
                assertNull(st.parameterName(0))
                assertNull(st.parameterName(5))

                st.bindInt(st.parameterIndex(":a"), 10)
                st.bindLong(st.parameterIndex("@b"), 20L)
                st.bindDouble(st.parameterIndex("\$c"), 2.5)
                st.bindText(4, "four")
                assertTrue(st.step())
                assertEquals(10, st.columnInt(0))
                assertEquals(20L, st.columnLong(1))
                assertEquals(2.5, st.columnDouble(2))
                assertEquals("four", st.columnText(3))
                assertFalse(st.step())
            }

            // A leading U+FEFF is data, not a UTF-8 BOM to strip.
            val bomText = "\uFEFFleading-bom"
            conn.prepare("SELECT ?").use { st ->
                st.bindText(1, bomText)
                assertTrue(st.step())
                assertEquals(bomText, st.columnText(0))
                assertEquals(bomText.encodeToByteArray().size, st.columnBytes(0))
            }
        }
    }

    @Test
    fun statementMetadataAndReset() {
        SQLite.openInMemory().use { conn ->
            conn.exec("CREATE TABLE t (v INTEGER)")
            conn.prepare("INSERT INTO t VALUES (?)", SQLitePrepareFlags.PERSISTENT).use { st ->
                assertFalse(st.isReadOnly)
                assertNotNull(st.sql)
                assertTrue(st.expandedSql.contains("INSERT INTO t VALUES"))
                st.bindInt(1, 1)
                assertFalse(st.step())
                assertTrue(st.expandedSql.contains("1"))
                st.reset()
                st.bindInt(1, 2)
                assertFalse(st.step())
                st.reset()
                st.clearBindings()
                assertFalse(st.step())
            }
            conn.prepare("SELECT v FROM t ORDER BY v").use { st ->
                assertTrue(st.isReadOnly)
                assertTrue(st.step())
                assertNull(st.columnInt(0).let { if (st.isNull(0)) null else it })
                assertTrue(st.step())
                assertEquals(1, st.columnInt(0))
                assertTrue(st.step())
                assertEquals(2, st.columnInt(0))
                assertFalse(st.step())
            }
            assertNull(conn.prepareOrNull(""))
            assertNull(conn.prepareOrNull("   -- only a comment\n"))
            assertFailsWith<IllegalArgumentException> { conn.prepare("-- comment only") }
        }
    }

    @Test
    fun statementCloseIsIdempotentAndGuardsUse() {
        SQLite.openInMemory().use { conn ->
            val st = conn.prepare("SELECT 1")
            assertTrue(st.isOpen)
            assertTrue(st.step())
            st.close()
            assertFalse(st.isOpen)
            assertEquals(0L, st.ptr)
            st.close()
            assertFailsWith<IllegalStateException> { st.step() }
            assertFailsWith<IllegalStateException> { st.bindInt(1, 1) }
        }
    }

    @Test
    fun errors() {
        SQLite.openInMemory().use { conn ->
            val syntax = assertFailsWith<SQLiteException> { conn.exec("SELEC nope") }
            assertEquals(SQLiteResultCode.ERROR, syntax.code)
            assertTrue(syntax.message?.isNotEmpty() == true)
            assertFalse(syntax.isBusy)

            val missing = assertFailsWith<SQLiteException> { conn.prepare("SELECT * FROM missing_table") }
            assertEquals(SQLiteResultCode.ERROR, missing.code)
            assertTrue(missing.message?.contains("missing_table") == true)
            assertTrue(missing.message != null)

            conn.exec("CREATE TABLE u (v TEXT UNIQUE)")
            conn.exec("INSERT INTO u VALUES ('a')")
            val unique = assertFailsWith<SQLiteException> { conn.exec("INSERT INTO u VALUES ('a')") }
            assertEquals(SQLiteResultCode.CONSTRAINT, unique.code)
            assertEquals(SQLiteResultCode.CONSTRAINT_UNIQUE, unique.extendedCode)
            assertTrue(unique.isConstraint)
            assertTrue(unique.message?.contains("UNIQUE") == true)

            conn.prepare("SELECT ?").use { st ->
                val range = assertFailsWith<SQLiteException> { st.bindInt(2, 1) }
                assertEquals(SQLiteResultCode.RANGE, range.code)
                assertEquals(SQLiteResultCode.RANGE, range.extendedCode)
            }
        }
    }

    @Test
    fun transactionsCommitAndRollback() {
        SQLite.openInMemory().use { conn ->
            conn.exec("CREATE TABLE t (v INTEGER)")
            conn.transaction {
                exec("INSERT INTO t VALUES (1)")
                exec("INSERT INTO t VALUES (2)")
            }
            assertTrue(conn.isAutocommit)

            assertFailsWith<IllegalStateException> {
                conn.transaction {
                    exec("INSERT INTO t VALUES (3)")
                    error("boom")
                }
            }
            assertTrue(conn.isAutocommit)
            conn.prepare("SELECT count(*) FROM t").use { st ->
                assertTrue(st.step())
                assertEquals(2, st.columnInt(0))
            }
        }
    }

    @Test
    fun backupCopiesDatabase() {
        SQLite.openInMemory().use { source ->
            source.exec("CREATE TABLE t (id INTEGER PRIMARY KEY, name TEXT)")
            source.exec("INSERT INTO t (name) VALUES ('a'), ('b'), ('c')")
            SQLite.openInMemory().use { dest ->
                source.backup(dest).use { backup ->
                    assertTrue(backup.pageCount >= 0)
                    val rc = backup.step()
                    assertEquals(SQLiteResultCode.DONE, rc)
                    assertEquals(0, backup.remaining)
                }
                dest.prepare("SELECT count(*) FROM t").use { st ->
                    assertTrue(st.step())
                    assertEquals(3, st.columnInt(0))
                }
                dest.prepare("SELECT name FROM t ORDER BY id").use { st ->
                    val names = mutableListOf<String>()
                    while (st.step()) names += st.columnText(0)!!
                    assertEquals(listOf("a", "b", "c"), names)
                }
            }
        }
    }

    @Test
    fun incrementalBlobIo() {
        SQLite.openInMemory().use { conn ->
            conn.exec("CREATE TABLE b (id INTEGER PRIMARY KEY, data BLOB)")
            conn.exec("INSERT INTO b (data) VALUES (zeroblob(8))")
            conn.exec("INSERT INTO b (data) VALUES (x'0102')")

            conn.openBlob("main", "b", "data", 1, SQLiteBlobFlags.READWRITE).use { blob ->
                assertEquals(8, blob.bytes)
                blob.write(2, byteArrayOf(9, 8, 7))
                assertContentEquals(byteArrayOf(0, 0, 9, 8, 7, 0, 0, 0), blob.readAll())
                assertContentEquals(byteArrayOf(9, 8), blob.read(2, 2))
                assertContentEquals(byteArrayOf(8, 7, 0, 0, 0), blob.read(3, 10))
                assertContentEquals(ByteArray(0), blob.read(8, 5))
                assertContentEquals(ByteArray(0), blob.read(100, 5))
                // Empty writes are a no-op on every platform.
                blob.write(8, ByteArray(0))
                blob.write(100, ByteArray(0))
                assertContentEquals(byteArrayOf(0, 0, 9, 8, 7, 0, 0, 0), blob.readAll())
            }

            conn.openBlob("main", "b", "data", 2, SQLiteBlobFlags.READONLY).use { blob ->
                assertEquals(2, blob.bytes)
                assertContentEquals(byteArrayOf(1, 2), blob.readAll())
                assertFailsWith<SQLiteException> { blob.write(0, byteArrayOf(3)) }
            }

            conn.openBlob("main", "b", "data", 1, SQLiteBlobFlags.READONLY).use { blob ->
                blob.reopen(2)
                assertEquals(2, blob.bytes)
                assertContentEquals(byteArrayOf(1, 2), blob.readAll())
            }

            val missing = assertFailsWith<SQLiteException> {
                conn.openBlob("main", "b", "data", 999, SQLiteBlobFlags.READONLY)
            }
            assertEquals(SQLiteResultCode.ERROR, missing.code)

            conn.prepare("SELECT data FROM b WHERE id = 1").use { st ->
                assertTrue(st.step())
                assertContentEquals(byteArrayOf(0, 0, 9, 8, 7, 0, 0, 0), st.columnBlob(0))
            }
        }
    }

    @Test
    fun limitsWalAndInterrupt() {
        SQLite.openInMemory().use { conn ->
            val columns = conn.limit(SQLiteLimit.COLUMN)
            assertTrue(columns >= 2000)
            assertEquals(columns, conn.limit(SQLiteLimit.COLUMN, columns))
            assertEquals(columns, conn.limit(SQLiteLimit.COLUMN, -1))
            conn.walAutocheckpoint(100)
            val checkpoint = conn.walCheckpoint()
            assertTrue(checkpoint.log >= -1)
            assertTrue(checkpoint.checkpointed >= -1)
            conn.busyTimeout(0)
            conn.interrupt()
        }
    }

    @Test
    fun callbacks() {
        SQLite.openInMemory().use { conn ->
            val supported = try {
                conn.busyHandler(null)
                true
            } catch (_: UnsupportedOperationException) {
                false
            }
            if (!supported) {
                assertFailsWith<UnsupportedOperationException> {
                    conn.createFunction("f", 0) { it.resultInt(1) }
                }
                assertFailsWith<UnsupportedOperationException> { conn.createCollation("c") { a, b -> a.compareTo(b) } }
                assertFailsWith<UnsupportedOperationException> { conn.progressHandler(10) { false } }
                assertFailsWith<UnsupportedOperationException> { conn.trace { } }
                assertFailsWith<UnsupportedOperationException> { conn.updateHook { _, _, _, _ -> } }
                assertFailsWith<UnsupportedOperationException> { conn.commitHook { 0 } }
                assertFailsWith<UnsupportedOperationException> { conn.rollbackHook { } }
                return@use
            }

            // Scalar function, arguments and results.
            conn.createFunction(
                "add_one",
                1,
                SQLiteFunctionFlags.UTF8 or SQLiteFunctionFlags.DETERMINISTIC,
            ) { ctx ->
                assertEquals(1, ctx.argumentCount)
                assertEquals(SQLiteType.INTEGER, ctx.argumentType(0))
                ctx.resultLong(ctx.argumentLong(0) + 1)
            }
            conn.prepare("SELECT add_one(41)").use { st ->
                assertTrue(st.step())
                assertEquals(42, st.columnInt(0))
                assertFalse(st.step())
            }

            conn.createFunction("describe", 2) { ctx ->
                val text = ctx.argumentText(0)
                val blob = ctx.argumentBlob(1)
                if (text == null && blob == null) {
                    ctx.resultNull()
                } else {
                    ctx.resultText("$text:${blob?.size}")
                }
            }
            conn.prepare("SELECT describe('héllo', x'010203'), describe(NULL, NULL)").use { st ->
                assertTrue(st.step())
                assertEquals("héllo:3", st.columnText(0))
                assertNull(st.columnText(1))
            }

            conn.createFunction("boom", 0) { ctx -> ctx.resultError("kaboom") }
            val boom = assertFailsWith<SQLiteException> {
                conn.prepare("SELECT boom()").use { it.step() }
            }
            assertTrue(boom.message?.contains("kaboom") == true)

            conn.createFunction("add_one", 1, SQLiteFunctionFlags.UTF8, null)
            assertFailsWith<SQLiteException> { conn.prepare("SELECT add_one(1)") }

            // Collation.
            conn.createCollation("reverse") { a, b -> b.compareTo(a) }
            conn.exec("CREATE TABLE c (v TEXT)")
            conn.exec("INSERT INTO c VALUES ('a'), ('c'), ('é'), ('b')")
            conn.prepare("SELECT v FROM c ORDER BY v COLLATE reverse").use { st ->
                val values = mutableListOf<String>()
                while (st.step()) values += st.columnText(0)!!
                assertEquals(listOf("é", "c", "b", "a"), values)
            }
            conn.createCollation("reverse", null)

            // Progress handler interrupts a long query.
            conn.progressHandler(10) { true }
            val interrupted = assertFailsWith<SQLiteException> {
                conn.prepare(
                    "WITH RECURSIVE cnt(x) AS (SELECT 1 UNION ALL SELECT x + 1 FROM cnt WHERE x < 100000) " +
                        "SELECT count(*) FROM cnt",
                ).use { it.step() }
            }
            assertEquals(SQLiteResultCode.INTERRUPT, interrupted.code)
            conn.progressHandler(0, null)

            // Trace receives the expanded SQL.
            val traced = mutableListOf<String>()
            conn.trace { traced += it }
            conn.prepare("SELECT ?").use { st ->
                st.bindInt(1, 123)
                assertTrue(st.step())
            }
            conn.trace(null)
            assertTrue(traced.any { it.contains("123") }, "trace=$traced")

            // Update hook.
            val updates = mutableListOf<Triple<SQLiteUpdateOperation, String, Long>>()
            conn.updateHook { op, _, table, rowId -> updates += Triple(op, table, rowId) }
            conn.exec("CREATE TABLE u (id INTEGER PRIMARY KEY, v TEXT)")
            conn.exec("INSERT INTO u VALUES (1, 'a')")
            conn.exec("UPDATE u SET v = 'b' WHERE id = 1")
            conn.exec("DELETE FROM u WHERE id = 1")
            assertEquals(
                listOf(
                    SQLiteUpdateOperation.INSERT,
                    SQLiteUpdateOperation.UPDATE,
                    SQLiteUpdateOperation.DELETE,
                ),
                updates.map { it.first },
            )
            assertTrue(updates.all { it.second == "u" })
            assertEquals(1L, updates[0].third)
            conn.updateHook(null)

            // Commit and rollback hooks.
            var commits = 0
            var rollbacks = 0
            conn.commitHook { commits++; 0 }
            conn.rollbackHook { rollbacks++ }
            conn.transaction { exec("INSERT INTO u VALUES (2, 'c')") }
            assertEquals(1, commits)
            assertFailsWith<IllegalStateException> {
                conn.transaction {
                    exec("INSERT INTO u VALUES (3, 'd')")
                    error("rollback")
                }
            }
            assertEquals(1, rollbacks)
            conn.commitHook(null)
            conn.rollbackHook(null)

            // Busy handler install/clear.
            conn.busyHandler { true }
            conn.busyTimeout(0)
            conn.busyHandler(null)
        }
    }
}
