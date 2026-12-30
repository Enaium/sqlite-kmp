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

#ifndef SQLITE_KMP_HELPERS_H
#define SQLITE_KMP_HELPERS_H

#include "sqlite3.h"

/*
 * SQLITE_TRANSIENT expands to a function-pointer cast that cinterop cannot
 * import, so binding/result helpers that copy their input live in C instead.
 */
int sqlite_kmp_bind_text(sqlite3_stmt *stmt, int index, const void *data, int length);
int sqlite_kmp_bind_blob(sqlite3_stmt *stmt, int index, const void *data, int length);
void sqlite_kmp_result_text(sqlite3_context *ctx, const void *data, int length);
void sqlite_kmp_result_blob(sqlite3_context *ctx, const void *data, int length);

#endif
