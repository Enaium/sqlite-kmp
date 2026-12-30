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
 * 64-bit marshaling helpers for the Emscripten build.
 *
 * WebAssembly JS cannot pass i64 values directly without BigInt, so every
 * sqlite3_int64 crossing the JS boundary is split into two 32-bit words
 * (lo, hi). These shims keep SQLite's 64-bit APIs intact while the JS glue
 * only deals with i32 values.
 */

#include <stdint.h>

#include "sqlite3.h"

static sqlite3_int64 sqlite_kmp_join_i64(int lo, int hi) {
    // Shift in unsigned arithmetic: shifting a signed value with the high bit
    // set is undefined behavior in C.
    return (sqlite3_int64)(((sqlite3_uint64)(uint32_t)hi << 32) | (sqlite3_uint64)(uint32_t)lo);
}

static void sqlite_kmp_split_i64(sqlite3_int64 value, int *out) {
    sqlite3_uint64 bits = (sqlite3_uint64)value;
    out[0] = (int)(uint32_t)(bits & 0xffffffffu);
    out[1] = (int)(uint32_t)(bits >> 32);
}

int sqlite_kmp_bind_int64(sqlite3_stmt *stmt, int index, int lo, int hi) {
    return sqlite3_bind_int64(stmt, index, sqlite_kmp_join_i64(lo, hi));
}

void sqlite_kmp_column_int64(sqlite3_stmt *stmt, int index, int *out) {
    sqlite_kmp_split_i64(sqlite3_column_int64(stmt, index), out);
}

void sqlite_kmp_last_insert_rowid(sqlite3 *db, int *out) {
    sqlite_kmp_split_i64(sqlite3_last_insert_rowid(db), out);
}

int sqlite_kmp_blob_open(
    sqlite3 *db,
    const char *database,
    const char *table,
    const char *column,
    int row_lo,
    int row_hi,
    int flags,
    sqlite3_blob **out
) {
    return sqlite3_blob_open(
        db, database, table, column, sqlite_kmp_join_i64(row_lo, row_hi), flags, out);
}

int sqlite_kmp_blob_reopen(sqlite3_blob *blob, int row_lo, int row_hi) {
    return sqlite3_blob_reopen(blob, sqlite_kmp_join_i64(row_lo, row_hi));
}
