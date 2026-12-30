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

#include "jni_sqlite.h"

#include <stdlib.h>
#include <string.h>

/* ========================================================================= */
/* Helpers                                                                   */
/* ========================================================================= */

static sqlite3 *db_of(jlong handle) {
    return (sqlite3 *)(intptr_t)handle;
}

static sqlite3_stmt *stmt_of(jlong handle) {
    return (sqlite3_stmt *)(intptr_t)handle;
}

static sqlite3_backup *backup_of(jlong handle) {
    return (sqlite3_backup *)(intptr_t)handle;
}

static sqlite3_blob *blob_of(jlong handle) {
    return (sqlite3_blob *)(intptr_t)handle;
}

static sqlite3_context *context_of(jlong handle) {
    return (sqlite3_context *)(intptr_t)handle;
}

static sqlite3_value *value_of(jlong handle) {
    return (sqlite3_value *)(intptr_t)handle;
}

/* Copies a Java byte[] (UTF-8 text) to a NUL-terminated C string. The caller
 * frees the result with free(). */
static char *copy_cstr(JNIEnv *env, jbyteArray arr, int *out_len) {
    if (arr == NULL) {
        return NULL;
    }
    jsize len = (*env)->GetArrayLength(env, arr);
    char *buf = (char *)malloc((size_t)len + 1);
    if (buf == NULL) {
        return NULL;
    }
    if (len > 0) {
        (*env)->GetByteArrayRegion(env, arr, 0, len, (jbyte *)buf);
    }
    buf[len] = '\0';
    if (out_len != NULL) {
        *out_len = (int)len;
    }
    return buf;
}

/* Creates a Java byte[] from a UTF-8 buffer. Returns NULL for a NULL buffer. */
static jbyteArray new_bytes(JNIEnv *env, const void *data, size_t len) {
    if (data == NULL) {
        return NULL;
    }
    jbyteArray arr = (*env)->NewByteArray(env, (jsize)len);
    if (arr == NULL) {
        return NULL;
    }
    if (len > 0) {
        (*env)->SetByteArrayRegion(env, arr, 0, (jsize)len, (const jbyte *)data);
    }
    return arr;
}

static jbyteArray new_cstr_bytes(JNIEnv *env, const char *text) {
    if (text == NULL) {
        return NULL;
    }
    return new_bytes(env, text, strlen(text));
}

static void set_out_long(JNIEnv *env, jlongArray out, jlong value) {
    (*env)->SetLongArrayRegion(env, out, 0, 1, &value);
}

/* ========================================================================= */
/* Callback bridge (C -> JVM)                                                */
/* ========================================================================= */

static JavaVM *g_vm = NULL;
static jclass g_jni_class = NULL;
static jmethodID g_on_function = NULL;
static jmethodID g_on_function_destroyed = NULL;
static jmethodID g_on_collation = NULL;
static jmethodID g_on_collation_destroyed = NULL;
static jmethodID g_on_busy = NULL;
static jmethodID g_on_progress = NULL;
static jmethodID g_on_trace = NULL;
static jmethodID g_on_update = NULL;
static jmethodID g_on_commit = NULL;
static jmethodID g_on_rollback = NULL;

static JNIEnv *jni_env(void) {
    if (g_vm == NULL) {
        return NULL;
    }
    JNIEnv *env = NULL;
    jint rc = (*g_vm)->GetEnv(g_vm, (void **)&env, JNI_VERSION_1_6);
    if (rc != JNI_OK) {
        (*g_vm)->AttachCurrentThreadAsDaemon(g_vm, (void **)&env, NULL);
    }
    return env;
}

static void sqlite_kmp_func_trampoline(sqlite3_context *ctx, int argc, sqlite3_value **argv) {
    JNIEnv *env = jni_env();
    if (env == NULL || g_jni_class == NULL) {
        sqlite3_result_error_code(ctx, SQLITE_NOMEM);
        return;
    }
    jlong id = (jlong)(intptr_t)sqlite3_user_data(ctx);
    (*env)->CallStaticVoidMethod(
        env, g_jni_class, g_on_function,
        id, (jlong)(intptr_t)ctx, (jint)argc, (jlong)(intptr_t)argv);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        sqlite3_result_error_code(ctx, SQLITE_ERROR);
    }
}

static void sqlite_kmp_func_destructor(void *userdata) {
    JNIEnv *env = jni_env();
    if (env == NULL || g_jni_class == NULL) {
        return;
    }
    (*env)->CallStaticVoidMethod(env, g_jni_class, g_on_function_destroyed, (jlong)(intptr_t)userdata);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    }
}

static int sqlite_kmp_collation_trampoline(void *userdata, int len_a, const void *a, int len_b, const void *b) {
    JNIEnv *env = jni_env();
    if (env == NULL || g_jni_class == NULL) {
        return 0;
    }
    jbyteArray ja = new_bytes(env, len_a > 0 && a != NULL ? a : "", (size_t)(len_a > 0 ? len_a : 0));
    jbyteArray jb = new_bytes(env, len_b > 0 && b != NULL ? b : "", (size_t)(len_b > 0 ? len_b : 0));
    jint result = (*env)->CallStaticIntMethod(
        env, g_jni_class, g_on_collation, (jlong)(intptr_t)userdata, ja, jb);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        result = 0;
    }
    if (ja != NULL) {
        (*env)->DeleteLocalRef(env, ja);
    }
    if (jb != NULL) {
        (*env)->DeleteLocalRef(env, jb);
    }
    return (int)result;
}

static void sqlite_kmp_collation_destructor(void *userdata) {
    JNIEnv *env = jni_env();
    if (env == NULL || g_jni_class == NULL) {
        return;
    }
    (*env)->CallStaticVoidMethod(env, g_jni_class, g_on_collation_destroyed, (jlong)(intptr_t)userdata);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    }
}

static int sqlite_kmp_busy_trampoline(void *userdata, int count) {
    JNIEnv *env = jni_env();
    if (env == NULL || g_jni_class == NULL) {
        return 0;
    }
    jboolean ret = (*env)->CallStaticBooleanMethod(
        env, g_jni_class, g_on_busy, (jlong)(intptr_t)userdata, (jint)count);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return 0;
    }
    return ret == JNI_TRUE ? 1 : 0;
}

static int sqlite_kmp_progress_trampoline(void *userdata) {
    JNIEnv *env = jni_env();
    if (env == NULL || g_jni_class == NULL) {
        return 0;
    }
    jboolean ret = (*env)->CallStaticBooleanMethod(
        env, g_jni_class, g_on_progress, (jlong)(intptr_t)userdata);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return 0;
    }
    return ret == JNI_TRUE ? 1 : 0;
}

static int sqlite_kmp_trace_trampoline(unsigned type, void *ctx, void *stmt, void *x) {
    if (type != SQLITE_TRACE_STMT) {
        return 0;
    }
    JNIEnv *env = jni_env();
    if (env == NULL || g_jni_class == NULL) {
        return 0;
    }
    const char *sql = (const char *)x;
    char *expanded = NULL;
    if (stmt != NULL && sql != NULL && strncmp(sql, "--", 2) != 0) {
        expanded = sqlite3_expanded_sql((sqlite3_stmt *)stmt);
        if (expanded != NULL) {
            sql = expanded;
        }
    }
    jbyteArray jsql = new_cstr_bytes(env, sql);
    (*env)->CallStaticVoidMethod(env, g_jni_class, g_on_trace, (jlong)(intptr_t)ctx, jsql);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    }
    if (jsql != NULL) {
        (*env)->DeleteLocalRef(env, jsql);
    }
    if (expanded != NULL) {
        sqlite3_free(expanded);
    }
    return 0;
}

static void sqlite_kmp_update_trampoline(void *userdata, int op, const char *db, const char *table, sqlite3_int64 rowid) {
    JNIEnv *env = jni_env();
    if (env == NULL || g_jni_class == NULL) {
        return;
    }
    jbyteArray jdb = new_bytes(env, db != NULL ? db : "", db != NULL ? strlen(db) : 0);
    jbyteArray jtable = new_bytes(env, table != NULL ? table : "", table != NULL ? strlen(table) : 0);
    (*env)->CallStaticVoidMethod(
        env, g_jni_class, g_on_update,
        (jlong)(intptr_t)userdata, (jint)op, jdb, jtable, (jlong)rowid);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    }
    if (jdb != NULL) {
        (*env)->DeleteLocalRef(env, jdb);
    }
    if (jtable != NULL) {
        (*env)->DeleteLocalRef(env, jtable);
    }
}

static int sqlite_kmp_commit_trampoline(void *userdata) {
    JNIEnv *env = jni_env();
    if (env == NULL || g_jni_class == NULL) {
        return 0;
    }
    jint ret = (*env)->CallStaticIntMethod(
        env, g_jni_class, g_on_commit, (jlong)(intptr_t)userdata);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return 0;
    }
    return (int)ret;
}

static void sqlite_kmp_rollback_trampoline(void *userdata) {
    JNIEnv *env = jni_env();
    if (env == NULL || g_jni_class == NULL) {
        return;
    }
    (*env)->CallStaticVoidMethod(env, g_jni_class, g_on_rollback, (jlong)(intptr_t)userdata);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    }
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved;
    g_vm = vm;
    return JNI_VERSION_1_6;
}

SQLITE_KMP_JNI_EXPORT(void) SQLITE_KMP_JNI_NAME(initCallbackBridge)(JNIEnv *env, jclass unused) {
    (void)unused;
    if (g_jni_class != NULL) {
        return;
    }
    if (g_vm == NULL) {
        (*env)->GetJavaVM(env, &g_vm);
    }
    jclass cls = (*env)->FindClass(env, "cn/enaium/sqlite/Jni");
    if (cls == NULL) {
        (*env)->ExceptionClear(env);
        return;
    }
    g_jni_class = (jclass)(*env)->NewGlobalRef(env, cls);
    (*env)->DeleteLocalRef(env, cls);

    g_on_function = (*env)->GetStaticMethodID(env, g_jni_class, "onFunctionCallback", "(JJIJ)V");
    g_on_function_destroyed = (*env)->GetStaticMethodID(env, g_jni_class, "onFunctionDestroyed", "(J)V");
    g_on_collation = (*env)->GetStaticMethodID(env, g_jni_class, "onCollationCallback", "(J[B[B)I");
    g_on_collation_destroyed = (*env)->GetStaticMethodID(env, g_jni_class, "onCollationDestroyed", "(J)V");
    g_on_busy = (*env)->GetStaticMethodID(env, g_jni_class, "onBusyCallback", "(JI)Z");
    g_on_progress = (*env)->GetStaticMethodID(env, g_jni_class, "onProgressCallback", "(J)Z");
    g_on_trace = (*env)->GetStaticMethodID(env, g_jni_class, "onTraceCallback", "(J[B)V");
    g_on_update = (*env)->GetStaticMethodID(env, g_jni_class, "onUpdateCallback", "(JI[B[BJ)V");
    g_on_commit = (*env)->GetStaticMethodID(env, g_jni_class, "onCommitCallback", "(J)I");
    g_on_rollback = (*env)->GetStaticMethodID(env, g_jni_class, "onRollbackCallback", "(J)V");
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    }
}

/* ========================================================================= */
/* Library information                                                       */
/* ========================================================================= */

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(libVersion)(JNIEnv *env, jclass unused) {
    (void)unused;
    return new_cstr_bytes(env, sqlite3_libversion());
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(libVersionNumber)(JNIEnv *env, jclass unused) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_libversion_number();
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(sourceId)(JNIEnv *env, jclass unused) {
    (void)unused;
    return new_cstr_bytes(env, sqlite3_sourceid());
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(threadSafe)(JNIEnv *env, jclass unused) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_threadsafe();
}

SQLITE_KMP_JNI_EXPORT(jboolean) SQLITE_KMP_JNI_NAME(compileOptionUsed)(JNIEnv *env, jclass unused, jbyteArray name) {
    (void)unused;
    char *cname = copy_cstr(env, name, NULL);
    if (cname == NULL) {
        return JNI_FALSE;
    }
    int used = sqlite3_compileoption_used(cname);
    free(cname);
    return used ? JNI_TRUE : JNI_FALSE;
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(compileOptionGet)(JNIEnv *env, jclass unused, jint index) {
    (void)unused;
    return new_cstr_bytes(env, sqlite3_compileoption_get((int)index));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(initialize)(JNIEnv *env, jclass unused) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_initialize();
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(shutdown)(JNIEnv *env, jclass unused) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_shutdown();
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(errstr)(JNIEnv *env, jclass unused, jint code) {
    (void)unused;
    return new_cstr_bytes(env, sqlite3_errstr((int)code));
}

/* ========================================================================= */
/* Connection                                                                */
/* ========================================================================= */

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(open)(
    JNIEnv *env, jclass unused, jbyteArray filename, jint flags, jbyteArray vfs, jlongArray out) {
    (void)unused;
    char *name = copy_cstr(env, filename, NULL);
    if (name == NULL) {
        set_out_long(env, out, 0);
        return SQLITE_NOMEM;
    }
    char *vfs_name = NULL;
    if (vfs != NULL) {
        vfs_name = copy_cstr(env, vfs, NULL);
        if (vfs_name == NULL) {
            free(name);
            set_out_long(env, out, 0);
            return SQLITE_NOMEM;
        }
    }
    sqlite3 *db = NULL;
    int rc = sqlite3_open_v2(name, &db, (int)flags, vfs_name);
    free(name);
    free(vfs_name);
    set_out_long(env, out, (jlong)(intptr_t)db);
    return (jint)rc;
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(close)(JNIEnv *env, jclass unused, jlong db) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_close_v2(db_of(db));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(exec)(JNIEnv *env, jclass unused, jlong db, jbyteArray sql) {
    (void)unused;
    char *csql = copy_cstr(env, sql, NULL);
    if (csql == NULL) {
        return SQLITE_NOMEM;
    }
    int rc = sqlite3_exec(db_of(db), csql, NULL, NULL, NULL);
    free(csql);
    return (jint)rc;
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(prepare)(
    JNIEnv *env, jclass unused, jlong db, jbyteArray sql, jint flags, jlongArray out) {
    (void)unused;
    int len = 0;
    char *csql = copy_cstr(env, sql, &len);
    if (csql == NULL) {
        set_out_long(env, out, 0);
        return SQLITE_NOMEM;
    }
    sqlite3_stmt *stmt = NULL;
    int rc = sqlite3_prepare_v3(db_of(db), csql, len, (int)flags, &stmt, NULL);
    free(csql);
    set_out_long(env, out, (jlong)(intptr_t)stmt);
    return (jint)rc;
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(errmsg)(JNIEnv *env, jclass unused, jlong db) {
    (void)unused;
    return new_cstr_bytes(env, sqlite3_errmsg(db_of(db)));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(errcode)(JNIEnv *env, jclass unused, jlong db) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_errcode(db_of(db));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(extendedErrcode)(JNIEnv *env, jclass unused, jlong db) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_extended_errcode(db_of(db));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(errorOffset)(JNIEnv *env, jclass unused, jlong db) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_error_offset(db_of(db));
}

SQLITE_KMP_JNI_EXPORT(jlong) SQLITE_KMP_JNI_NAME(lastInsertRowId)(JNIEnv *env, jclass unused, jlong db) {
    (void)env;
    (void)unused;
    return (jlong)sqlite3_last_insert_rowid(db_of(db));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(changes)(JNIEnv *env, jclass unused, jlong db) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_changes(db_of(db));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(totalChanges)(JNIEnv *env, jclass unused, jlong db) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_total_changes(db_of(db));
}

SQLITE_KMP_JNI_EXPORT(jboolean) SQLITE_KMP_JNI_NAME(autocommit)(JNIEnv *env, jclass unused, jlong db) {
    (void)env;
    (void)unused;
    return sqlite3_get_autocommit(db_of(db)) ? JNI_TRUE : JNI_FALSE;
}

SQLITE_KMP_JNI_EXPORT(void) SQLITE_KMP_JNI_NAME(interrupt)(JNIEnv *env, jclass unused, jlong db) {
    (void)env;
    (void)unused;
    sqlite3_interrupt(db_of(db));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(busyTimeout)(JNIEnv *env, jclass unused, jlong db, jint milliseconds) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_busy_timeout(db_of(db), (int)milliseconds);
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(dbFilename)(JNIEnv *env, jclass unused, jlong db, jbyteArray database) {
    (void)unused;
    char *name = copy_cstr(env, database, NULL);
    if (name == NULL) {
        return NULL;
    }
    const char *filename = sqlite3_db_filename(db_of(db), name);
    free(name);
    return new_cstr_bytes(env, filename);
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(dbReadonly)(JNIEnv *env, jclass unused, jlong db, jbyteArray database) {
    (void)unused;
    char *name = copy_cstr(env, database, NULL);
    if (name == NULL) {
        return -1;
    }
    int rc = sqlite3_db_readonly(db_of(db), name);
    free(name);
    return (jint)rc;
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(walCheckpoint)(
    JNIEnv *env, jclass unused, jlong db, jbyteArray database, jint mode, jintArray out) {
    (void)unused;
    char *name = NULL;
    if (database != NULL) {
        name = copy_cstr(env, database, NULL);
        if (name == NULL) {
            return SQLITE_NOMEM;
        }
    }
    int log = 0;
    int checkpointed = 0;
    int rc = sqlite3_wal_checkpoint_v2(db_of(db), name, (int)mode, &log, &checkpointed);
    free(name);
    jint values[2];
    values[0] = (jint)log;
    values[1] = (jint)checkpointed;
    (*env)->SetIntArrayRegion(env, out, 0, 2, values);
    return (jint)rc;
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(walAutocheckpoint)(JNIEnv *env, jclass unused, jlong db, jint pages) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_wal_autocheckpoint(db_of(db), (int)pages);
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(limit)(JNIEnv *env, jclass unused, jlong db, jint id, jint value) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_limit(db_of(db), (int)id, (int)value);
}

/* ========================================================================= */
/* Statement                                                                 */
/* ========================================================================= */

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(finalize)(JNIEnv *env, jclass unused, jlong stmt) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_finalize(stmt_of(stmt));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(reset)(JNIEnv *env, jclass unused, jlong stmt) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_reset(stmt_of(stmt));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(clearBindings)(JNIEnv *env, jclass unused, jlong stmt) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_clear_bindings(stmt_of(stmt));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(step)(JNIEnv *env, jclass unused, jlong stmt) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_step(stmt_of(stmt));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(bindNull)(JNIEnv *env, jclass unused, jlong stmt, jint index) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_bind_null(stmt_of(stmt), (int)index);
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(bindInt)(JNIEnv *env, jclass unused, jlong stmt, jint index, jint value) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_bind_int(stmt_of(stmt), (int)index, (int)value);
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(bindLong)(JNIEnv *env, jclass unused, jlong stmt, jint index, jlong value) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_bind_int64(stmt_of(stmt), (int)index, (sqlite3_int64)value);
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(bindDouble)(JNIEnv *env, jclass unused, jlong stmt, jint index, jdouble value) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_bind_double(stmt_of(stmt), (int)index, (double)value);
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(bindText)(JNIEnv *env, jclass unused, jlong stmt, jint index, jbyteArray value) {
    (void)unused;
    if (value == NULL) {
        return (jint)sqlite3_bind_null(stmt_of(stmt), (int)index);
    }
    jsize len = (*env)->GetArrayLength(env, value);
    if (len == 0) {
        return (jint)sqlite3_bind_text(stmt_of(stmt), (int)index, "", 0, SQLITE_TRANSIENT);
    }
    jbyte *bytes = (*env)->GetByteArrayElements(env, value, NULL);
    if (bytes == NULL) {
        return SQLITE_NOMEM;
    }
    int rc = sqlite3_bind_text(stmt_of(stmt), (int)index, (const char *)bytes, (int)len, SQLITE_TRANSIENT);
    (*env)->ReleaseByteArrayElements(env, value, bytes, JNI_ABORT);
    return (jint)rc;
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(bindBlob)(JNIEnv *env, jclass unused, jlong stmt, jint index, jbyteArray value) {
    (void)unused;
    if (value == NULL) {
        return (jint)sqlite3_bind_null(stmt_of(stmt), (int)index);
    }
    jsize len = (*env)->GetArrayLength(env, value);
    if (len == 0) {
        return (jint)sqlite3_bind_blob(stmt_of(stmt), (int)index, "", 0, SQLITE_TRANSIENT);
    }
    jbyte *bytes = (*env)->GetByteArrayElements(env, value, NULL);
    if (bytes == NULL) {
        return SQLITE_NOMEM;
    }
    int rc = sqlite3_bind_blob(stmt_of(stmt), (int)index, bytes, (int)len, SQLITE_TRANSIENT);
    (*env)->ReleaseByteArrayElements(env, value, bytes, JNI_ABORT);
    return (jint)rc;
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(bindZeroBlob)(JNIEnv *env, jclass unused, jlong stmt, jint index, jint length) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_bind_zeroblob(stmt_of(stmt), (int)index, (int)length);
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(parameterCount)(JNIEnv *env, jclass unused, jlong stmt) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_bind_parameter_count(stmt_of(stmt));
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(parameterName)(JNIEnv *env, jclass unused, jlong stmt, jint index) {
    (void)unused;
    return new_cstr_bytes(env, sqlite3_bind_parameter_name(stmt_of(stmt), (int)index));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(parameterIndex)(JNIEnv *env, jclass unused, jlong stmt, jbyteArray name) {
    (void)unused;
    char *cname = copy_cstr(env, name, NULL);
    if (cname == NULL) {
        return 0;
    }
    int index = sqlite3_bind_parameter_index(stmt_of(stmt), cname);
    free(cname);
    return (jint)index;
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(columnCount)(JNIEnv *env, jclass unused, jlong stmt) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_column_count(stmt_of(stmt));
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(columnName)(JNIEnv *env, jclass unused, jlong stmt, jint index) {
    (void)unused;
    return new_cstr_bytes(env, sqlite3_column_name(stmt_of(stmt), (int)index));
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(columnDeclType)(JNIEnv *env, jclass unused, jlong stmt, jint index) {
    (void)unused;
    return new_cstr_bytes(env, sqlite3_column_decltype(stmt_of(stmt), (int)index));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(columnType)(JNIEnv *env, jclass unused, jlong stmt, jint index) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_column_type(stmt_of(stmt), (int)index);
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(columnInt)(JNIEnv *env, jclass unused, jlong stmt, jint index) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_column_int(stmt_of(stmt), (int)index);
}

SQLITE_KMP_JNI_EXPORT(jlong) SQLITE_KMP_JNI_NAME(columnLong)(JNIEnv *env, jclass unused, jlong stmt, jint index) {
    (void)env;
    (void)unused;
    return (jlong)sqlite3_column_int64(stmt_of(stmt), (int)index);
}

SQLITE_KMP_JNI_EXPORT(jdouble) SQLITE_KMP_JNI_NAME(columnDouble)(JNIEnv *env, jclass unused, jlong stmt, jint index) {
    (void)env;
    (void)unused;
    return (jdouble)sqlite3_column_double(stmt_of(stmt), (int)index);
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(columnText)(JNIEnv *env, jclass unused, jlong stmt, jint index) {
    (void)unused;
    sqlite3_stmt *s = stmt_of(stmt);
    if (sqlite3_column_type(s, (int)index) == SQLITE_NULL) {
        return NULL;
    }
    const unsigned char *text = sqlite3_column_text(s, (int)index);
    int len = sqlite3_column_bytes(s, (int)index);
    if (len <= 0) {
        return new_bytes(env, "", 0);
    }
    return new_bytes(env, text, (size_t)len);
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(columnBlob)(JNIEnv *env, jclass unused, jlong stmt, jint index) {
    (void)unused;
    sqlite3_stmt *s = stmt_of(stmt);
    if (sqlite3_column_type(s, (int)index) == SQLITE_NULL) {
        return NULL;
    }
    const void *blob = sqlite3_column_blob(s, (int)index);
    int len = sqlite3_column_bytes(s, (int)index);
    if (len <= 0) {
        return new_bytes(env, "", 0);
    }
    return new_bytes(env, blob, (size_t)len);
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(columnBytes)(JNIEnv *env, jclass unused, jlong stmt, jint index) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_column_bytes(stmt_of(stmt), (int)index);
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(sql)(JNIEnv *env, jclass unused, jlong stmt) {
    (void)unused;
    return new_cstr_bytes(env, sqlite3_sql(stmt_of(stmt)));
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(expandedSql)(JNIEnv *env, jclass unused, jlong stmt) {
    (void)unused;
    char *expanded = sqlite3_expanded_sql(stmt_of(stmt));
    if (expanded == NULL) {
        return NULL;
    }
    jbyteArray result = new_bytes(env, expanded, strlen(expanded));
    sqlite3_free(expanded);
    return result;
}

SQLITE_KMP_JNI_EXPORT(jboolean) SQLITE_KMP_JNI_NAME(stmtReadonly)(JNIEnv *env, jclass unused, jlong stmt) {
    (void)env;
    (void)unused;
    return sqlite3_stmt_readonly(stmt_of(stmt)) ? JNI_TRUE : JNI_FALSE;
}

/* ========================================================================= */
/* Backup                                                                    */
/* ========================================================================= */

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(backupInit)(
    JNIEnv *env, jclass unused, jlong dest, jbyteArray destName, jlong source, jbyteArray sourceName, jlongArray out) {
    (void)unused;
    char *dname = copy_cstr(env, destName, NULL);
    char *sname = copy_cstr(env, sourceName, NULL);
    if (dname == NULL || sname == NULL) {
        free(dname);
        free(sname);
        set_out_long(env, out, 0);
        return SQLITE_NOMEM;
    }
    sqlite3_backup *backup = sqlite3_backup_init(db_of(dest), dname, db_of(source), sname);
    int rc = backup != NULL ? SQLITE_OK : sqlite3_errcode(db_of(dest));
    free(dname);
    free(sname);
    set_out_long(env, out, (jlong)(intptr_t)backup);
    return (jint)rc;
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(backupStep)(JNIEnv *env, jclass unused, jlong backup, jint pages) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_backup_step(backup_of(backup), (int)pages);
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(backupRemaining)(JNIEnv *env, jclass unused, jlong backup) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_backup_remaining(backup_of(backup));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(backupPageCount)(JNIEnv *env, jclass unused, jlong backup) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_backup_pagecount(backup_of(backup));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(backupFinish)(JNIEnv *env, jclass unused, jlong backup) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_backup_finish(backup_of(backup));
}

/* ========================================================================= */
/* Blob                                                                      */
/* ========================================================================= */

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(blobOpen)(
    JNIEnv *env, jclass unused, jlong db, jbyteArray database, jbyteArray table, jbyteArray column,
    jlong row, jint flags, jlongArray out) {
    (void)unused;
    char *dbname = copy_cstr(env, database, NULL);
    char *tname = copy_cstr(env, table, NULL);
    char *cname = copy_cstr(env, column, NULL);
    if (dbname == NULL || tname == NULL || cname == NULL) {
        free(dbname);
        free(tname);
        free(cname);
        set_out_long(env, out, 0);
        return SQLITE_NOMEM;
    }
    sqlite3_blob *blob = NULL;
    int rc = sqlite3_blob_open(db_of(db), dbname, tname, cname, (sqlite3_int64)row, (int)flags, &blob);
    free(dbname);
    free(tname);
    free(cname);
    set_out_long(env, out, (jlong)(intptr_t)blob);
    return (jint)rc;
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(blobClose)(JNIEnv *env, jclass unused, jlong blob) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_blob_close(blob_of(blob));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(blobBytes)(JNIEnv *env, jclass unused, jlong blob) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_blob_bytes(blob_of(blob));
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(blobRead)(
    JNIEnv *env, jclass unused, jlong blob, jint offset, jbyteArray buffer, jint length) {
    (void)unused;
    if (length < 0 || (*env)->GetArrayLength(env, buffer) < length) {
        return SQLITE_RANGE;
    }
    if (length == 0) {
        return SQLITE_OK;
    }
    jbyte *bytes = (*env)->GetByteArrayElements(env, buffer, NULL);
    if (bytes == NULL) {
        return SQLITE_NOMEM;
    }
    int rc = sqlite3_blob_read(blob_of(blob), bytes, (int)length, (int)offset);
    (*env)->ReleaseByteArrayElements(env, buffer, bytes, rc == SQLITE_OK ? 0 : JNI_ABORT);
    return (jint)rc;
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(blobWrite)(
    JNIEnv *env, jclass unused, jlong blob, jint offset, jbyteArray data, jint length) {
    (void)unused;
    if (length < 0 || (*env)->GetArrayLength(env, data) < length) {
        return SQLITE_RANGE;
    }
    if (length == 0) {
        return SQLITE_OK;
    }
    jbyte *bytes = (*env)->GetByteArrayElements(env, data, NULL);
    if (bytes == NULL) {
        return SQLITE_NOMEM;
    }
    int rc = sqlite3_blob_write(blob_of(blob), bytes, (int)length, (int)offset);
    (*env)->ReleaseByteArrayElements(env, data, bytes, JNI_ABORT);
    return (jint)rc;
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(blobReopen)(JNIEnv *env, jclass unused, jlong blob, jlong row) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_blob_reopen(blob_of(blob), (sqlite3_int64)row);
}

/* ========================================================================= */
/* Callback registration                                                     */
/* ========================================================================= */

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(createFunction)(
    JNIEnv *env, jclass unused, jlong db, jbyteArray name, jint argumentCount, jint flags, jlong id) {
    (void)unused;
    char *cname = copy_cstr(env, name, NULL);
    if (cname == NULL) {
        return SQLITE_NOMEM;
    }
    void *userdata = (void *)(intptr_t)id;
    int rc = sqlite3_create_function_v2(
        db_of(db), cname, (int)argumentCount, (int)flags, id != 0 ? userdata : NULL,
        id != 0 ? sqlite_kmp_func_trampoline : NULL,
        NULL,
        NULL,
        id != 0 ? sqlite_kmp_func_destructor : NULL);
    free(cname);
    return (jint)rc;
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(createCollation)(
    JNIEnv *env, jclass unused, jlong db, jbyteArray name, jlong id) {
    (void)unused;
    char *cname = copy_cstr(env, name, NULL);
    if (cname == NULL) {
        return SQLITE_NOMEM;
    }
    void *userdata = (void *)(intptr_t)id;
    int rc = sqlite3_create_collation_v2(
        db_of(db), cname, SQLITE_UTF8, id != 0 ? userdata : NULL,
        id != 0 ? sqlite_kmp_collation_trampoline : NULL,
        id != 0 ? sqlite_kmp_collation_destructor : NULL);
    free(cname);
    return (jint)rc;
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(busyHandler)(JNIEnv *env, jclass unused, jlong db, jlong id) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_busy_handler(
        db_of(db), id != 0 ? sqlite_kmp_busy_trampoline : NULL, (void *)(intptr_t)id);
}

SQLITE_KMP_JNI_EXPORT(void) SQLITE_KMP_JNI_NAME(progressHandler)(
    JNIEnv *env, jclass unused, jlong db, jint instructions, jlong id) {
    (void)env;
    (void)unused;
    sqlite3_progress_handler(
        db_of(db), (int)instructions, id != 0 ? sqlite_kmp_progress_trampoline : NULL, (void *)(intptr_t)id);
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(trace)(JNIEnv *env, jclass unused, jlong db, jlong id) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_trace_v2(
        db_of(db), id != 0 ? SQLITE_TRACE_STMT : 0,
        id != 0 ? sqlite_kmp_trace_trampoline : NULL, (void *)(intptr_t)id);
}

SQLITE_KMP_JNI_EXPORT(void) SQLITE_KMP_JNI_NAME(updateHook)(JNIEnv *env, jclass unused, jlong db, jlong id) {
    (void)env;
    (void)unused;
    sqlite3_update_hook(db_of(db), id != 0 ? sqlite_kmp_update_trampoline : NULL, (void *)(intptr_t)id);
}

SQLITE_KMP_JNI_EXPORT(void) SQLITE_KMP_JNI_NAME(commitHook)(JNIEnv *env, jclass unused, jlong db, jlong id) {
    (void)env;
    (void)unused;
    sqlite3_commit_hook(db_of(db), id != 0 ? sqlite_kmp_commit_trampoline : NULL, (void *)(intptr_t)id);
}

SQLITE_KMP_JNI_EXPORT(void) SQLITE_KMP_JNI_NAME(rollbackHook)(JNIEnv *env, jclass unused, jlong db, jlong id) {
    (void)env;
    (void)unused;
    sqlite3_rollback_hook(db_of(db), id != 0 ? sqlite_kmp_rollback_trampoline : NULL, (void *)(intptr_t)id);
}

/* ========================================================================= */
/* Function context helpers                                                  */
/* ========================================================================= */

SQLITE_KMP_JNI_EXPORT(jlong) SQLITE_KMP_JNI_NAME(valueAt)(JNIEnv *env, jclass unused, jlong argv, jint index) {
    (void)env;
    (void)unused;
    sqlite3_value **values = (sqlite3_value **)(intptr_t)argv;
    if (values == NULL || index < 0) {
        return 0;
    }
    return (jlong)(intptr_t)values[index];
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(valueType)(JNIEnv *env, jclass unused, jlong value) {
    (void)env;
    (void)unused;
    sqlite3_value *v = value_of(value);
    return v != NULL ? (jint)sqlite3_value_type(v) : (jint)SQLITE_NULL;
}

SQLITE_KMP_JNI_EXPORT(jlong) SQLITE_KMP_JNI_NAME(valueInt64)(JNIEnv *env, jclass unused, jlong value) {
    (void)env;
    (void)unused;
    return (jlong)sqlite3_value_int64(value_of(value));
}

SQLITE_KMP_JNI_EXPORT(jdouble) SQLITE_KMP_JNI_NAME(valueDouble)(JNIEnv *env, jclass unused, jlong value) {
    (void)env;
    (void)unused;
    return (jdouble)sqlite3_value_double(value_of(value));
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(valueText)(JNIEnv *env, jclass unused, jlong value) {
    (void)unused;
    sqlite3_value *v = value_of(value);
    if (v == NULL || sqlite3_value_type(v) == SQLITE_NULL) {
        return NULL;
    }
    const unsigned char *text = sqlite3_value_text(v);
    int len = sqlite3_value_bytes(v);
    if (len <= 0) {
        return new_bytes(env, "", 0);
    }
    return new_bytes(env, text, (size_t)len);
}

SQLITE_KMP_JNI_EXPORT(jbyteArray) SQLITE_KMP_JNI_NAME(valueBlob)(JNIEnv *env, jclass unused, jlong value) {
    (void)unused;
    sqlite3_value *v = value_of(value);
    if (v == NULL || sqlite3_value_type(v) == SQLITE_NULL) {
        return NULL;
    }
    const void *blob = sqlite3_value_blob(v);
    int len = sqlite3_value_bytes(v);
    if (len <= 0) {
        return new_bytes(env, "", 0);
    }
    return new_bytes(env, blob, (size_t)len);
}

SQLITE_KMP_JNI_EXPORT(jint) SQLITE_KMP_JNI_NAME(valueBytes)(JNIEnv *env, jclass unused, jlong value) {
    (void)env;
    (void)unused;
    return (jint)sqlite3_value_bytes(value_of(value));
}

SQLITE_KMP_JNI_EXPORT(void) SQLITE_KMP_JNI_NAME(resultNull)(JNIEnv *env, jclass unused, jlong context) {
    (void)env;
    (void)unused;
    sqlite3_result_null(context_of(context));
}

SQLITE_KMP_JNI_EXPORT(void) SQLITE_KMP_JNI_NAME(resultInt64)(JNIEnv *env, jclass unused, jlong context, jlong value) {
    (void)env;
    (void)unused;
    sqlite3_result_int64(context_of(context), (sqlite3_int64)value);
}

SQLITE_KMP_JNI_EXPORT(void) SQLITE_KMP_JNI_NAME(resultDouble)(JNIEnv *env, jclass unused, jlong context, jdouble value) {
    (void)env;
    (void)unused;
    sqlite3_result_double(context_of(context), (double)value);
}

SQLITE_KMP_JNI_EXPORT(void) SQLITE_KMP_JNI_NAME(resultText)(JNIEnv *env, jclass unused, jlong context, jbyteArray value) {
    (void)unused;
    sqlite3_context *ctx = context_of(context);
    if (value == NULL) {
        sqlite3_result_null(ctx);
        return;
    }
    jsize len = (*env)->GetArrayLength(env, value);
    if (len == 0) {
        sqlite3_result_text(ctx, "", 0, SQLITE_STATIC);
        return;
    }
    jbyte *bytes = (*env)->GetByteArrayElements(env, value, NULL);
    if (bytes == NULL) {
        sqlite3_result_error_nomem(ctx);
        return;
    }
    sqlite3_result_text(ctx, (const char *)bytes, (int)len, SQLITE_TRANSIENT);
    (*env)->ReleaseByteArrayElements(env, value, bytes, JNI_ABORT);
}

SQLITE_KMP_JNI_EXPORT(void) SQLITE_KMP_JNI_NAME(resultBlob)(JNIEnv *env, jclass unused, jlong context, jbyteArray value) {
    (void)unused;
    sqlite3_context *ctx = context_of(context);
    if (value == NULL) {
        sqlite3_result_null(ctx);
        return;
    }
    jsize len = (*env)->GetArrayLength(env, value);
    if (len == 0) {
        sqlite3_result_blob(ctx, "", 0, SQLITE_STATIC);
        return;
    }
    jbyte *bytes = (*env)->GetByteArrayElements(env, value, NULL);
    if (bytes == NULL) {
        sqlite3_result_error_nomem(ctx);
        return;
    }
    sqlite3_result_blob(ctx, bytes, (int)len, SQLITE_TRANSIENT);
    (*env)->ReleaseByteArrayElements(env, value, bytes, JNI_ABORT);
}

SQLITE_KMP_JNI_EXPORT(void) SQLITE_KMP_JNI_NAME(resultError)(JNIEnv *env, jclass unused, jlong context, jbyteArray message) {
    (void)unused;
    sqlite3_context *ctx = context_of(context);
    if (message == NULL) {
        sqlite3_result_error(ctx, "error", -1);
        return;
    }
    jsize len = (*env)->GetArrayLength(env, message);
    if (len == 0) {
        sqlite3_result_error(ctx, "", 0);
        return;
    }
    jbyte *bytes = (*env)->GetByteArrayElements(env, message, NULL);
    if (bytes == NULL) {
        sqlite3_result_error_nomem(ctx);
        return;
    }
    sqlite3_result_error(ctx, (const char *)bytes, (int)len);
    (*env)->ReleaseByteArrayElements(env, message, bytes, JNI_ABORT);
}

SQLITE_KMP_JNI_EXPORT(void) SQLITE_KMP_JNI_NAME(resultErrorCode)(JNIEnv *env, jclass unused, jlong context, jint code) {
    (void)env;
    (void)unused;
    sqlite3_result_error_code(context_of(context), (int)code);
}
