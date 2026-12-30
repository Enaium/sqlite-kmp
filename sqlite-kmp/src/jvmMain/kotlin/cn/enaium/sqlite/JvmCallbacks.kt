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

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

internal object HookKind {
    const val BUSY = 0
    const val PROGRESS = 1
    const val TRACE = 2
    const val UPDATE = 3
    const val COMMIT = 4
    const val ROLLBACK = 5
}

/**
 * Kotlin-side callback tables for the JNI bridge.
 *
 * C passes a monotonically increasing callback id as `void*` userdata; SQLite
 * function/collation destructors notify the JVM to remove the entry, while the
 * remaining hooks (which have no destructor) are tracked per connection and
 * dropped on replacement or connection close.
 */
internal object JvmCallbacks {
    private val nextId = AtomicLong(0)

    val functions = ConcurrentHashMap<Long, SQLiteFunction>()
    private val functionOwners = ConcurrentHashMap<Long, Long>()

    val collations = ConcurrentHashMap<Long, SQLiteCollation>()
    private val collationOwners = ConcurrentHashMap<Long, Long>()

    val busyHandlers = ConcurrentHashMap<Long, (Int) -> Boolean>()
    val progressHandlers = ConcurrentHashMap<Long, () -> Boolean>()
    val traces = ConcurrentHashMap<Long, (String) -> Unit>()
    val updateHooks = ConcurrentHashMap<Long, (SQLiteUpdateOperation, String, String, Long) -> Unit>()
    val commitHooks = ConcurrentHashMap<Long, () -> Int>()
    val rollbackHooks = ConcurrentHashMap<Long, () -> Unit>()

    fun nextId(): Long = nextId.incrementAndGet()

    fun registerFunction(id: Long, db: Long, function: SQLiteFunction) {
        functions[id] = function
        functionOwners[id] = db
    }

    fun removeFunction(id: Long) {
        functions.remove(id)
        functionOwners.remove(id)
    }

    fun registerCollation(id: Long, db: Long, collation: SQLiteCollation) {
        collations[id] = collation
        collationOwners[id] = db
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
            HookKind.BUSY -> busy
            HookKind.PROGRESS -> progress
            HookKind.TRACE -> trace
            HookKind.UPDATE -> update
            HookKind.COMMIT -> commit
            HookKind.ROLLBACK -> rollback
            else -> 0L
        }

        fun with(kind: Int, id: Long): HookIds = when (kind) {
            HookKind.BUSY -> copy(busy = id)
            HookKind.PROGRESS -> copy(progress = id)
            HookKind.TRACE -> copy(trace = id)
            HookKind.UPDATE -> copy(update = id)
            HookKind.COMMIT -> copy(commit = id)
            HookKind.ROLLBACK -> copy(rollback = id)
            else -> this
        }

        fun all(): List<Long> = listOf(busy, progress, trace, update, commit, rollback)

        fun isEmpty(): Boolean = all().all { it == 0L }
    }

    private val hookIds = ConcurrentHashMap<Long, HookIds>()

    /** Record [newId] for [db]/[kind] and return the previous id (0 when none). */
    fun setHook(db: Long, kind: Int, newId: Long): Long {
        var old = 0L
        hookIds.compute(db) { _, current ->
            val ids = current ?: HookIds()
            old = ids.get(kind)
            val updated = ids.with(kind, newId)
            if (updated.isEmpty()) null else updated
        }
        return old
    }

    /** Drop every callback registered against [db]; called from close. */
    fun clear(db: Long) {
        val ids = hookIds.remove(db)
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
        val functionIterator = functionOwners.entries.iterator()
        while (functionIterator.hasNext()) {
            val entry = functionIterator.next()
            if (entry.value == db) {
                functions.remove(entry.key)
                functionIterator.remove()
            }
        }
        val collationIterator = collationOwners.entries.iterator()
        while (collationIterator.hasNext()) {
            val entry = collationIterator.next()
            if (entry.value == db) {
                collations.remove(entry.key)
                collationIterator.remove()
            }
        }
    }
}
