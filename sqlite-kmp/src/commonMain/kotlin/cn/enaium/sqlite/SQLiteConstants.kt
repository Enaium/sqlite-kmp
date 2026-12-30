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

/** Flags accepted by [SQLite.open] (`sqlite3_open_v2`). */
object SQLiteOpenFlags {
    const val READONLY = 0x00000001
    const val READWRITE = 0x00000002
    const val CREATE = 0x00000004
    const val DELETEONCLOSE = 0x00000008
    const val EXCLUSIVE = 0x00000010
    const val AUTOPROXY = 0x00000020
    const val URI = 0x00000040
    const val MEMORY = 0x00000080
    const val MAIN_DB = 0x00000100
    const val TEMP_DB = 0x00000200
    const val TRANSIENT_DB = 0x00000400
    const val MAIN_JOURNAL = 0x00000800
    const val TEMP_JOURNAL = 0x00001000
    const val SUBJOURNAL = 0x00002000
    const val SUPER_JOURNAL = 0x00004000
    const val NOMUTEX = 0x00008000
    const val FULLMUTEX = 0x00010000
    const val SHAREDCACHE = 0x00020000
    const val PRIVATECACHE = 0x00040000
    const val WAL = 0x00080000
    const val NOFOLLOW = 0x01000000
    const val EXRESCODE = 0x02000000
}

/**
 * SQLite result and extended result codes.
 *
 * Primary codes fit in the low 8 bits ([code] in [SQLiteException] is always a
 * primary code; [SQLiteException.extendedCode] carries the extended one when
 * available).
 */
object SQLiteResultCode {
    const val OK = 0
    const val ERROR = 1
    const val INTERNAL = 2
    const val PERM = 3
    const val ABORT = 4
    const val BUSY = 5
    const val LOCKED = 6
    const val NOMEM = 7
    const val READONLY = 8
    const val INTERRUPT = 9
    const val IOERR = 10
    const val CORRUPT = 11
    const val NOTFOUND = 12
    const val FULL = 13
    const val CANTOPEN = 14
    const val PROTOCOL = 15
    const val EMPTY = 16
    const val SCHEMA = 17
    const val TOOBIG = 18
    const val CONSTRAINT = 19
    const val MISMATCH = 20
    const val MISUSE = 21
    const val NOLFS = 22
    const val AUTH = 23
    const val FORMAT = 24
    const val RANGE = 25
    const val NOTADB = 26
    const val NOTICE = 27
    const val WARNING = 28
    const val ROW = 100
    const val DONE = 101

    const val ERROR_MISSING_COLLSEQ = ERROR or (1 shl 8)
    const val ERROR_RETRY = ERROR or (2 shl 8)
    const val ERROR_SNAPSHOT = ERROR or (3 shl 8)
    const val ERROR_RESERVESIZE = ERROR or (4 shl 8)
    const val ERROR_KEY = ERROR or (5 shl 8)
    const val ERROR_UNABLE = ERROR or (6 shl 8)

    const val IOERR_READ = IOERR or (1 shl 8)
    const val IOERR_SHORT_READ = IOERR or (2 shl 8)
    const val IOERR_WRITE = IOERR or (3 shl 8)
    const val IOERR_FSYNC = IOERR or (4 shl 8)
    const val IOERR_DIR_FSYNC = IOERR or (5 shl 8)
    const val IOERR_TRUNCATE = IOERR or (6 shl 8)
    const val IOERR_FSTAT = IOERR or (7 shl 8)
    const val IOERR_UNLOCK = IOERR or (8 shl 8)
    const val IOERR_RDLOCK = IOERR or (9 shl 8)
    const val IOERR_DELETE = IOERR or (10 shl 8)
    const val IOERR_BLOCKED = IOERR or (11 shl 8)
    const val IOERR_NOMEM = IOERR or (12 shl 8)
    const val IOERR_ACCESS = IOERR or (13 shl 8)
    const val IOERR_CHECKRESERVEDLOCK = IOERR or (14 shl 8)
    const val IOERR_LOCK = IOERR or (15 shl 8)
    const val IOERR_CLOSE = IOERR or (16 shl 8)
    const val IOERR_DIR_CLOSE = IOERR or (17 shl 8)
    const val IOERR_SHMOPEN = IOERR or (18 shl 8)
    const val IOERR_SHMSIZE = IOERR or (19 shl 8)
    const val IOERR_SHMLOCK = IOERR or (20 shl 8)
    const val IOERR_SHMMAP = IOERR or (21 shl 8)
    const val IOERR_SEEK = IOERR or (22 shl 8)
    const val IOERR_DELETE_NOENT = IOERR or (23 shl 8)
    const val IOERR_MMAP = IOERR or (24 shl 8)
    const val IOERR_GETTEMPPATH = IOERR or (25 shl 8)
    const val IOERR_CONVPATH = IOERR or (26 shl 8)
    const val IOERR_VNODE = IOERR or (27 shl 8)
    const val IOERR_AUTH = IOERR or (28 shl 8)
    const val IOERR_BEGIN_ATOMIC = IOERR or (29 shl 8)
    const val IOERR_COMMIT_ATOMIC = IOERR or (30 shl 8)
    const val IOERR_ROLLBACK_ATOMIC = IOERR or (31 shl 8)
    const val IOERR_DATA = IOERR or (32 shl 8)
    const val IOERR_CORRUPTFS = IOERR or (33 shl 8)
    const val IOERR_IN_PAGE = IOERR or (34 shl 8)
    const val IOERR_BADKEY = IOERR or (35 shl 8)
    const val IOERR_CODEC = IOERR or (36 shl 8)

    const val LOCKED_SHAREDCACHE = LOCKED or (1 shl 8)
    const val LOCKED_VTAB = LOCKED or (2 shl 8)

    const val BUSY_RECOVERY = BUSY or (1 shl 8)
    const val BUSY_SNAPSHOT = BUSY or (2 shl 8)
    const val BUSY_TIMEOUT = BUSY or (3 shl 8)

    const val CANTOPEN_NOTEMPDIR = CANTOPEN or (1 shl 8)
    const val CANTOPEN_ISDIR = CANTOPEN or (2 shl 8)
    const val CANTOPEN_FULLPATH = CANTOPEN or (3 shl 8)
    const val CANTOPEN_CONVPATH = CANTOPEN or (4 shl 8)
    const val CANTOPEN_DIRTYWAL = CANTOPEN or (5 shl 8)
    const val CANTOPEN_SYMLINK = CANTOPEN or (6 shl 8)

    const val CORRUPT_VTAB = CORRUPT or (1 shl 8)
    const val CORRUPT_SEQUENCE = CORRUPT or (2 shl 8)
    const val CORRUPT_INDEX = CORRUPT or (3 shl 8)

    const val READONLY_RECOVERY = READONLY or (1 shl 8)
    const val READONLY_CANTLOCK = READONLY or (2 shl 8)
    const val READONLY_ROLLBACK = READONLY or (3 shl 8)
    const val READONLY_DBMOVED = READONLY or (4 shl 8)
    const val READONLY_CANTINIT = READONLY or (5 shl 8)
    const val READONLY_DIRECTORY = READONLY or (6 shl 8)

    const val ABORT_ROLLBACK = ABORT or (2 shl 8)

    const val CONSTRAINT_CHECK = CONSTRAINT or (1 shl 8)
    const val CONSTRAINT_COMMITHOOK = CONSTRAINT or (2 shl 8)
    const val CONSTRAINT_FOREIGNKEY = CONSTRAINT or (3 shl 8)
    const val CONSTRAINT_FUNCTION = CONSTRAINT or (4 shl 8)
    const val CONSTRAINT_NOTNULL = CONSTRAINT or (5 shl 8)
    const val CONSTRAINT_PRIMARYKEY = CONSTRAINT or (6 shl 8)
    const val CONSTRAINT_TRIGGER = CONSTRAINT or (7 shl 8)
    const val CONSTRAINT_UNIQUE = CONSTRAINT or (8 shl 8)
    const val CONSTRAINT_VTAB = CONSTRAINT or (9 shl 8)
    const val CONSTRAINT_ROWID = CONSTRAINT or (10 shl 8)
    const val CONSTRAINT_PINNED = CONSTRAINT or (11 shl 8)
    const val CONSTRAINT_DATATYPE = CONSTRAINT or (12 shl 8)

    const val NOTICE_RECOVER_WAL = NOTICE or (1 shl 8)
    const val NOTICE_RECOVER_ROLLBACK = NOTICE or (2 shl 8)
    const val NOTICE_RBU = NOTICE or (3 shl 8)

    const val WARNING_AUTOINDEX = WARNING or (1 shl 8)

    const val AUTH_USER = AUTH or (1 shl 8)

    const val OK_LOAD_PERMANENTLY = OK or (1 shl 8)
    const val OK_SYMLINK = OK or (2 shl 8)
}

/**
 * Flags for [SQLiteConnection.openBlob] (`sqlite3_blob_open`).
 *
 * SQLite 3.55 treats any non-zero flags value as read/write and zero as
 * read-only; these constants make that contract explicit.
 */
object SQLiteBlobFlags {
    const val READONLY = 0
    const val READWRITE = 1
}

/** Flags for [SQLiteConnection.prepare] (`sqlite3_prepare_v3`). */
object SQLitePrepareFlags {
    const val NONE = 0

    /**
     * SQLite's `SQLITE_PREPARE_PERSISTENT` hint is cleared by this binding
     * before the statement is prepared: the binding owns the SQL text buffer
     * for the duration of the call, so SQLite must copy the text when it needs
     * it beyond that call.
     */
    const val PERSISTENT = 0x01
    const val NORMALIZE = 0x02
    const val NO_VTAB = 0x04
    const val DONT_LOG = 0x10
    const val FROM_DDL = 0x20
}

/** Flags for [SQLiteConnection.createFunction] (`sqlite3_create_function_v2`). */
object SQLiteFunctionFlags {
    const val UTF8 = 1
    const val DETERMINISTIC = 0x000000800
    const val DIRECTONLY = 0x000080000
    const val SUBTYPE = 0x000100000
    const val INNOCUOUS = 0x000200000
    const val RESULT_SUBTYPE = 0x001000000
}

/** Modes for [SQLiteConnection.walCheckpoint] (`sqlite3_wal_checkpoint_v2`). */
object SQLiteCheckpointMode {
    const val PASSIVE = 0
    const val FULL = 1
    const val RESTART = 2
    const val TRUNCATE = 3
}

/** Database connection limits for [SQLiteConnection.limit] (`sqlite3_limit`). */
object SQLiteLimit {
    const val LENGTH = 0
    const val SQL_LENGTH = 1
    const val COLUMN = 2
    const val EXPR_DEPTH = 3
    const val COMPOUND_SELECT = 4
    const val VDBE_OP = 5
    const val FUNCTION_ARG = 6
    const val ATTACHED = 7
    const val LIKE_PATTERN_LENGTH = 8
    const val VARIABLE_NUMBER = 9
    const val TRIGGER_DEPTH = 10
    const val WORKER_THREADS = 11
    const val PARSER_DEPTH = 12
    const val SCHEMA = 13
    const val TRIGGER_STEPS = 14
    const val CTES = 15
}

/** Outcome of [SQLiteConnection.walCheckpoint]. */
data class SQLiteCheckpointResult(
    /** Number of modified pages in the log file, or -1 if not applicable. */
    val log: Int,
    /** Number of pages moved from the log file into the database, or -1. */
    val checkpointed: Int,
)

/** Operation reported to [SQLiteConnection.updateHook]. */
enum class SQLiteUpdateOperation(val value: Int) {
    DELETE(9),
    INSERT(18),
    UPDATE(23),
    ;

    companion object {
        fun from(value: Int): SQLiteUpdateOperation? = entries.firstOrNull { it.value == value }
    }
}
