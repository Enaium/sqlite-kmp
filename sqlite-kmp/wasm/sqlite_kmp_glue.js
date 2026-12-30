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

/*
 * Glue between the Emscripten-compiled SQLite module (sqlite_wasm.js) and the
 * Kotlin/JS + Kotlin/Wasm actuals in webMain.
 *
 * The host application imports this package and awaits initSqliteKmp() BEFORE
 * running any Kotlin code that touches SQLite:
 *
 *   import { initSqliteKmp } from '@enaium/sqlite-kmp'
 *   await initSqliteKmp()
 *
 * initSqliteKmp() instantiates the Emscripten module and exposes every
 * sqlite_kmp_* bridge function as a global so Kotlin's external declarations
 * can call them.
 *
 * Conventions:
 *   - JS strings cross the boundary as UTF-8 (Emscripten stringToUTF8 /
 *     TextDecoder), never as NUL-terminated-only data for SQL text or values;
 *   - 64-bit SQLite values are split into two i32 words and published through
 *     the global sqliteKmpResultI32 result buffer, read by Kotlin via
 *     sqliteKmpResultI32Get();
 *   - byte arrays are copied into the Emscripten heap only for the duration of
 *     the call (bind / blob write), and blob reads return a heap pointer that
 *     Kotlin copies out and frees with sqlite_kmp_free_ptr.
 */

export async function initSqliteKmp(options = {}) {
    const mod = await import('./sqlite_wasm.js');
    const loadSqlite = typeof mod.default === 'function' ? mod.default : mod;
    const Module = await loadSqlite(options);

    const malloc = Module._malloc;
    const free = Module._free;
    // ignoreBOM keeps a leading U+FEFF in TEXT values, matching the JVM and
    // native decodeToString() behavior.
    const decoder = new TextDecoder('utf-8', { ignoreBOM: true });

    /* Fixed result slots read by Kotlin (see sqliteKmpResultI32Get). */
    const R32 = new Int32Array(16);
    globalThis.sqliteKmpResultI32 = R32;
    globalThis.sqliteKmpResultI32Get = (index) => R32[index];

    /* Copy bytes out of the Emscripten heap into an independent Int8Array so
     * the returned value stays valid even if Kotlin allocates (and grows wasm
     * memory) before consuming it. */
    globalThis.sqliteKmpHeapBytes = (ptr, len) => {
        const copy = new Int8Array(len);
        if (len > 0) copy.set(Module.HEAPU8.subarray(ptr, ptr + len));
        return copy;
    };

    const allocStr = (s) => {
        if (s === null || s === undefined) return 0;
        const len = Module.lengthBytesUTF8(s);
        const p = malloc(len + 1);
        Module.stringToUTF8(s, p, len + 1);
        return p;
    };
    const strLen = (s) => (s === null || s === undefined ? 0 : Module.lengthBytesUTF8(s));
    const freeStr = (p) => {
        if (p) free(p);
    };
    const readCString = (p) => {
        if (!p) return null;
        const mem = Module.HEAPU8;
        let end = p;
        while (mem[end] !== 0) end++;
        return decoder.decode(mem.subarray(p, end));
    };
    const readBytes = (p, len) => {
        if (!p) return null;
        if (len <= 0) return '';
        return decoder.decode(Module.HEAPU8.subarray(p, p + len));
    };
    const heapI32 = (p) => Module.HEAP32[p >> 2];
    const setI64From = (slot, p) => {
        R32[slot] = heapI32(p);
        R32[slot + 1] = heapI32(p + 4);
    };
    const F = Module; // raw exported C functions

    /* ------------------------------------------------------------------
     * Library information
     * ------------------------------------------------------------------ */
    globalThis.sqlite_kmp_libversion = () => readCString(F._sqlite3_libversion()) ?? '';
    globalThis.sqlite_kmp_libversion_number = () => F._sqlite3_libversion_number();
    globalThis.sqlite_kmp_sourceid = () => readCString(F._sqlite3_sourceid()) ?? '';
    globalThis.sqlite_kmp_threadsafe = () => F._sqlite3_threadsafe();
    globalThis.sqlite_kmp_compileoption_used = (name) => {
        const p = allocStr(name);
        const rc = F._sqlite3_compileoption_used(p);
        freeStr(p);
        return rc;
    };
    globalThis.sqlite_kmp_compileoption_get = (index) =>
        readCString(F._sqlite3_compileoption_get(index));
    globalThis.sqlite_kmp_initialize = () => F._sqlite3_initialize();
    globalThis.sqlite_kmp_shutdown = () => F._sqlite3_shutdown();
    globalThis.sqlite_kmp_errstr = (code) => readCString(F._sqlite3_errstr(code)) ?? '';

    /* ------------------------------------------------------------------
     * Connections
     * ------------------------------------------------------------------ */
    globalThis.sqlite_kmp_open = (filename, flags, vfs) => {
        const np = allocStr(filename);
        const vp = vfs === null || vfs === undefined ? 0 : allocStr(vfs);
        const out = malloc(4);
        const rc = F._sqlite3_open_v2(np, out, flags, vp);
        R32[0] = heapI32(out);
        free(out);
        freeStr(np);
        freeStr(vp);
        return rc;
    };
    globalThis.sqlite_kmp_close = (db) => F._sqlite3_close_v2(db);
    globalThis.sqlite_kmp_exec = (db, sql) => {
        const p = allocStr(sql);
        const rc = F._sqlite3_exec(db, p, 0, 0, 0);
        freeStr(p);
        return rc;
    };
    globalThis.sqlite_kmp_prepare = (db, sql, flags) => {
        const p = allocStr(sql);
        const len = strLen(sql);
        const out = malloc(4);
        const rc = F._sqlite3_prepare_v3(db, p, len, flags, out, 0);
        R32[0] = heapI32(out);
        free(out);
        freeStr(p);
        return rc;
    };
    globalThis.sqlite_kmp_errmsg = (db) => readCString(F._sqlite3_errmsg(db)) ?? '';
    globalThis.sqlite_kmp_errcode = (db) => F._sqlite3_errcode(db);
    globalThis.sqlite_kmp_extended_errcode = (db) => F._sqlite3_extended_errcode(db);
    globalThis.sqlite_kmp_error_offset = (db) => F._sqlite3_error_offset(db);
    globalThis.sqlite_kmp_last_insert_rowid = (db) => {
        const out = malloc(8);
        F._sqlite_kmp_last_insert_rowid(db, out);
        setI64From(0, out);
        free(out);
    };
    globalThis.sqlite_kmp_changes = (db) => F._sqlite3_changes(db);
    globalThis.sqlite_kmp_total_changes = (db) => F._sqlite3_total_changes(db);
    globalThis.sqlite_kmp_autocommit = (db) => F._sqlite3_get_autocommit(db);
    globalThis.sqlite_kmp_interrupt = (db) => {
        F._sqlite3_interrupt(db);
    };
    globalThis.sqlite_kmp_busy_timeout = (db, ms) => F._sqlite3_busy_timeout(db, ms);
    globalThis.sqlite_kmp_db_filename = (db, database) => {
        const p = allocStr(database);
        const filename = F._sqlite3_db_filename(db, p);
        freeStr(p);
        return readCString(filename);
    };
    globalThis.sqlite_kmp_db_readonly = (db, database) => {
        const p = allocStr(database);
        const rc = F._sqlite3_db_readonly(db, p);
        freeStr(p);
        return rc;
    };
    globalThis.sqlite_kmp_wal_checkpoint = (db, database, mode) => {
        const np = database === null || database === undefined ? 0 : allocStr(database);
        const out = malloc(8);
        const rc = F._sqlite3_wal_checkpoint_v2(db, np, mode, out, out + 4);
        R32[0] = heapI32(out);
        R32[1] = heapI32(out + 4);
        free(out);
        freeStr(np);
        return rc;
    };
    globalThis.sqlite_kmp_wal_autocheckpoint = (db, pages) =>
        F._sqlite3_wal_autocheckpoint(db, pages);
    globalThis.sqlite_kmp_limit = (db, id, value) => F._sqlite3_limit(db, id, value);

    /* ------------------------------------------------------------------
     * Statements
     * ------------------------------------------------------------------ */
    globalThis.sqlite_kmp_finalize = (stmt) => F._sqlite3_finalize(stmt);
    globalThis.sqlite_kmp_reset = (stmt) => F._sqlite3_reset(stmt);
    globalThis.sqlite_kmp_clear_bindings = (stmt) => F._sqlite3_clear_bindings(stmt);
    globalThis.sqlite_kmp_step = (stmt) => F._sqlite3_step(stmt);
    globalThis.sqlite_kmp_bind_null = (stmt, index) => F._sqlite3_bind_null(stmt, index);
    globalThis.sqlite_kmp_bind_int = (stmt, index, value) =>
        F._sqlite3_bind_int(stmt, index, value);
    globalThis.sqlite_kmp_bind_int64 = (stmt, index, lo, hi) =>
        F._sqlite_kmp_bind_int64(stmt, index, lo, hi);
    globalThis.sqlite_kmp_bind_double = (stmt, index, value) =>
        F._sqlite3_bind_double(stmt, index, value);
    globalThis.sqlite_kmp_bind_text = (stmt, index, value) => {
        const p = allocStr(value);
        const len = strLen(value);
        const rc = F._sqlite_kmp_bind_text(stmt, index, p, len);
        freeStr(p);
        return rc;
    };
    globalThis.sqlite_kmp_bind_blob = (stmt, index, data) => {
        const len = data.length;
        const p = malloc(len > 0 ? len : 1);
        if (len > 0) Module.HEAPU8.set(data, p);
        const rc = F._sqlite_kmp_bind_blob(stmt, index, p, len);
        free(p);
        return rc;
    };
    globalThis.sqlite_kmp_bind_zeroblob = (stmt, index, length) =>
        F._sqlite3_bind_zeroblob(stmt, index, length);
    globalThis.sqlite_kmp_parameter_count = (stmt) => F._sqlite3_bind_parameter_count(stmt);
    globalThis.sqlite_kmp_parameter_name = (stmt, index) =>
        readCString(F._sqlite3_bind_parameter_name(stmt, index));
    globalThis.sqlite_kmp_parameter_index = (stmt, name) => {
        const p = allocStr(name);
        const rc = F._sqlite3_bind_parameter_index(stmt, p);
        freeStr(p);
        return rc;
    };
    globalThis.sqlite_kmp_column_count = (stmt) => F._sqlite3_column_count(stmt);
    globalThis.sqlite_kmp_column_name = (stmt, index) =>
        readCString(F._sqlite3_column_name(stmt, index));
    globalThis.sqlite_kmp_column_decltype = (stmt, index) =>
        readCString(F._sqlite3_column_decltype(stmt, index));
    globalThis.sqlite_kmp_column_type = (stmt, index) => F._sqlite3_column_type(stmt, index);
    globalThis.sqlite_kmp_column_int = (stmt, index) => F._sqlite3_column_int(stmt, index);
    globalThis.sqlite_kmp_column_int64 = (stmt, index) => {
        const out = malloc(8);
        F._sqlite_kmp_column_int64(stmt, index, out);
        setI64From(0, out);
        free(out);
    };
    globalThis.sqlite_kmp_column_double = (stmt, index) =>
        F._sqlite3_column_double(stmt, index);
    globalThis.sqlite_kmp_column_text = (stmt, index) => {
        if (F._sqlite3_column_type(stmt, index) === 5 /* SQLITE_NULL */) return null;
        const p = F._sqlite3_column_text(stmt, index);
        const len = F._sqlite3_column_bytes(stmt, index);
        if (!p) return null;
        return readBytes(p, len);
    };
    globalThis.sqlite_kmp_column_blob_ptr = (stmt, index) =>
        F._sqlite3_column_blob(stmt, index);
    globalThis.sqlite_kmp_column_bytes = (stmt, index) => F._sqlite3_column_bytes(stmt, index);
    globalThis.sqlite_kmp_sql = (stmt) => readCString(F._sqlite3_sql(stmt));
    globalThis.sqlite_kmp_expanded_sql = (stmt) => {
        const p = F._sqlite3_expanded_sql(stmt);
        if (!p) return null;
        const sql = readCString(p);
        F._sqlite3_free(p);
        return sql;
    };
    globalThis.sqlite_kmp_stmt_readonly = (stmt) => F._sqlite3_stmt_readonly(stmt);

    /* ------------------------------------------------------------------
     * Online backup
     * ------------------------------------------------------------------ */
    globalThis.sqlite_kmp_backup_init = (dest, destName, source, sourceName) => {
        const dp = allocStr(destName);
        const sp = allocStr(sourceName);
        const backup = F._sqlite3_backup_init(dest, dp, source, sp);
        freeStr(dp);
        freeStr(sp);
        R32[0] = backup;
        return backup ? 0 : F._sqlite3_errcode(dest);
    };
    globalThis.sqlite_kmp_backup_step = (backup, pages) => F._sqlite3_backup_step(backup, pages);
    globalThis.sqlite_kmp_backup_remaining = (backup) =>
        F._sqlite3_backup_remaining(backup);
    globalThis.sqlite_kmp_backup_page_count = (backup) =>
        F._sqlite3_backup_pagecount(backup);
    globalThis.sqlite_kmp_backup_finish = (backup) => F._sqlite3_backup_finish(backup);

    /* ------------------------------------------------------------------
     * Incremental BLOB I/O
     * ------------------------------------------------------------------ */
    globalThis.sqlite_kmp_blob_open = (db, database, table, column, rowLo, rowHi, flags) => {
        const dp = allocStr(database);
        const tp = allocStr(table);
        const cp = allocStr(column);
        const out = malloc(4);
        const rc = F._sqlite_kmp_blob_open(db, dp, tp, cp, rowLo, rowHi, flags, out);
        R32[0] = heapI32(out);
        free(out);
        freeStr(dp);
        freeStr(tp);
        freeStr(cp);
        return rc;
    };
    globalThis.sqlite_kmp_blob_close = (blob) => F._sqlite3_blob_close(blob);
    globalThis.sqlite_kmp_blob_bytes = (blob) => F._sqlite3_blob_bytes(blob);
    globalThis.sqlite_kmp_blob_read = (blob, offset, length) => {
        const p = malloc(length > 0 ? length : 1);
        const rc = F._sqlite3_blob_read(blob, p, length, offset);
        R32[0] = rc;
        if (rc !== 0) {
            free(p);
            return 0;
        }
        return p;
    };
    globalThis.sqlite_kmp_blob_write = (blob, offset, data) => {
        const len = data.length;
        const p = malloc(len > 0 ? len : 1);
        if (len > 0) Module.HEAPU8.set(data, p);
        const rc = F._sqlite3_blob_write(blob, p, len, offset);
        free(p);
        return rc;
    };
    globalThis.sqlite_kmp_blob_reopen = (blob, rowLo, rowHi) =>
        F._sqlite_kmp_blob_reopen(blob, rowLo, rowHi);
    globalThis.sqlite_kmp_free_ptr = (p) => {
        if (p) free(p);
    };

    return Module;
}
