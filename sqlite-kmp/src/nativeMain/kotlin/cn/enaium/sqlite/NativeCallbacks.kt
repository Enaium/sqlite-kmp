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

import kotlin.concurrent.AtomicLong
import kotlin.concurrent.AtomicReference

internal object NativeHookKind {
    const val BUSY = 0
    const val PROGRESS = 1
    const val TRACE = 2
    const val UPDATE = 3
    const val COMMIT = 4
    const val ROLLBACK = 5
}

/** Lock-free copy-on-write map safe to touch from SQLite's callback threads. */
internal class AtomicMap<K, V> {
    private val ref = AtomicReference<Map<K, V>>(emptyMap())

    fun put(key: K, value: V) {
        while (true) {
            val current = ref.value
            val next = current + (key to value)
            if (ref.compareAndSet(current, next)) return
        }
    }

    fun remove(key: K): V? {
        while (true) {
            val current = ref.value
            val old = current[key] ?: return null
            if (ref.compareAndSet(current, current - key)) return old
        }
    }

    fun get(key: K): V? = ref.value[key]

    /** Atomically replace [key] using [transform]; returns the previous value. */
    fun compute(key: K, transform: (V?) -> V?): V? {
        while (true) {
            val current = ref.value
            val old = current[key]
            val updated = transform(old)
            val next = if (updated == null) current - key else current + (key to updated)
            if (ref.compareAndSet(current, next)) return old
        }
    }

    fun removeWhere(predicate: (K, V) -> Boolean) {
        while (true) {
            val current = ref.value
            val next = current.filterNot { (k, v) -> predicate(k, v) }
            if (next.size == current.size) return
            if (ref.compareAndSet(current, next)) return
        }
    }
}

/**
 * Kotlin-side callback tables for the cinterop (native) implementation.
 *
 * Callback ids are passed to SQLite as opaque `void*` userdata. Function and
 * collation entries are dropped by their SQLite destructors; the remaining
 * hooks are tracked per connection and cleared when replaced or on close.
 */
internal object NativeCallbacks {
    private val nextId = AtomicLong(0)

    val functions = AtomicMap<Long, SQLiteFunction>()
    private val functionOwners = AtomicMap<Long, Long>()

    val collations = AtomicMap<Long, SQLiteCollation>()
    private val collationOwners = AtomicMap<Long, Long>()

    val busyHandlers = AtomicMap<Long, (Int) -> Boolean>()
    val progressHandlers = AtomicMap<Long, () -> Boolean>()
    val traces = AtomicMap<Long, (String) -> Unit>()
    val updateHooks = AtomicMap<Long, (SQLiteUpdateOperation, String, String, Long) -> Unit>()
    val commitHooks = AtomicMap<Long, () -> Int>()
    val rollbackHooks = AtomicMap<Long, () -> Unit>()

    fun nextId(): Long = nextId.addAndGet(1)

    fun registerFunction(id: Long, db: Long, function: SQLiteFunction) {
        functions.put(id, function)
        functionOwners.put(id, db)
    }

    fun removeFunction(id: Long) {
        functions.remove(id)
        functionOwners.remove(id)
    }

    fun registerCollation(id: Long, db: Long, collation: SQLiteCollation) {
        collations.put(id, collation)
        collationOwners.put(id, db)
    }

    fun removeCollation(id: Long) {
        collations.remove(id)
        collationOwners.remove(id)
    }

    private data class HookIds(
        val busy: Long = 0L,
        val progress: Long = 0L,
        val trace: Long = 0L,
        val update: Long = 0L,
        val commit: Long = 0L,
        val rollback: Long = 0L,
    ) {
        fun get(kind: Int): Long = when (kind) {
            NativeHookKind.BUSY -> busy
            NativeHookKind.PROGRESS -> progress
            NativeHookKind.TRACE -> trace
            NativeHookKind.UPDATE -> update
            NativeHookKind.COMMIT -> commit
            NativeHookKind.ROLLBACK -> rollback
            else -> 0L
        }

        fun with(kind: Int, id: Long): HookIds = when (kind) {
            NativeHookKind.BUSY -> copy(busy = id)
            NativeHookKind.PROGRESS -> copy(progress = id)
            NativeHookKind.TRACE -> copy(trace = id)
            NativeHookKind.UPDATE -> copy(update = id)
            NativeHookKind.COMMIT -> copy(commit = id)
            NativeHookKind.ROLLBACK -> copy(rollback = id)
            else -> this
        }

        fun all(): List<Long> = listOf(busy, progress, trace, update, commit, rollback)

        fun isEmpty(): Boolean = all().all { it == 0L }
    }

    private val hookIds = AtomicMap<Long, HookIds>()

    fun setHook(db: Long, kind: Int, newId: Long): Long {
        var old = 0L
        hookIds.compute(db) { current ->
            val ids = current ?: HookIds()
            old = ids.get(kind)
            val updated = ids.with(kind, newId)
            if (updated.isEmpty()) null else updated
        }
        return old
    }

    fun clear(db: Long) {
        val ids = hookIds.compute(db) { null }
        if (ids != null) {
            ids.all().forEach { id ->
                if (id != 0L) {
                    busyHandlers.remove(id)
                    progressHandlers.remove(id)
                    traces.remove(id)
                    updateHooks.remove(id)
                    commitHooks.remove(id)
                    rollbackHooks.remove(id)
                }
            }
        }
        functions.removeWhere { id, _ -> functionOwners.get(id) == db }
        functionOwners.removeWhere { _, owner -> owner == db }
        collations.removeWhere { id, _ -> collationOwners.get(id) == db }
        collationOwners.removeWhere { _, owner -> owner == db }
    }
}
