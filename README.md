# sqlite-kmp

[![License](https://img.shields.io/github/license/Enaium/sqlite-kmp)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Platforms](https://img.shields.io/badge/platform-JVM%20%7C%20Native%20%7C%20Web%20%7C%20Android-6A4C93)]()

Kotlin Multiplatform bindings for [SQLite](https://www.sqlite.org/) 3.55.0.
One common API (`cn.enaium.sqlite`) for JVM, Kotlin/Native, Android, Kotlin/JS
and Kotlin/Wasm.

- **Self-contained** — no system SQLite and no extra runtime setup; SQLite
  ships inside the library artifacts.
- **Native** — SQLite is embedded in every klib, so a consumer binary needs no
  extra link options.
- **JVM** — the matching native library is resolved transitively and loaded
  automatically from the classpath.
- **Android** — per-ABI native libraries are bundled in the Android JVM
  artifact; Android native targets embed SQLite directly in their klibs.
- **Web** — a WebAssembly build of SQLite is available through the
  `@enaium/sqlite-kmp` npm package for Kotlin/JS and Kotlin/Wasm.
- **Version scheme** — `<binding>-fixed.<SQLite release>`, e.g.
  `1.0.0-fixed.3.55.0`. The binding version is `1.0.0`; the suffix pins
  SQLite `3.55.0` (`SQLite.versionNumber` is `3055000`).

## Supported platforms

| Platform | Targets |
|---|---|
| JVM | `jvm` (Linux x64, Linux arm64, macOS x64, macOS arm64, Windows x64) |
| macOS | `macosArm64`, `macosX64` |
| Linux | `linuxX64`, `linuxArm64` |
| Windows | `mingwX64` |
| iOS | `iosArm64`, `iosX64`, `iosSimulatorArm64` |
| tvOS | `tvosArm64`, `tvosX64`, `tvosSimulatorArm64` |
| watchOS | `watchosArm64`, `watchosDeviceArm64`, `watchosX64`, `watchosSimulatorArm64` |
| Android (native) | `androidNativeArm64`, `androidNativeArm32`, `androidNativeX64`, `androidNativeX86` |
| Android (JVM) | `android` (compileSdk 36 / minSdk 24; `sqlite-kmp-android` + `sqlite-kmp-android-jvm`) |
| Web | `js`, `wasmJs` (Node, browser, worker) |

Not supported:

- `watchosArm32` — Xcode 27's watchOS SDK no longer links the armv7k
  architecture.
- `wasmWasi` — no durable storage backend.
- Native callbacks on JS/Wasm — custom functions, collations, hooks and
  handlers throw `UnsupportedOperationException`; they work on JVM, Android and
  all native targets. `busyTimeout` works on every platform.

## SQLite features

- FTS5 full-text search, R-Tree, math functions and column metadata.
- Thread-safe (serialized) mode on JVM, Android and native targets;
  single-threaded on JS/Wasm.

## Install

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("cn.enaium.sqlite:sqlite-kmp:1.0.0-fixed.3.55.0")
        }
    }
}
```

No extra runtime dependency is needed on JVM, Android or native targets: the
matching JNI artifact is resolved transitively, Android bundles per-ABI
libraries in `sqlite-kmp-android-jvm`, and native klibs carry SQLite.

JVM and Android artifacts target Java 21 (Android `minSdk` 24). The klibs
target Kotlin 2.4.21; keep your Kotlin version in sync — a different
Kotlin/Native version can fail at link time.

### Web (JavaScript / WebAssembly)

Kotlin/JS and Kotlin/Wasm use the Emscripten-compiled SQLite module and JS
glue available as `@enaium/sqlite-kmp` on npm. Load and initialize it before
running any Kotlin code that touches SQLite:

```js
import { initSqliteKmp } from '@enaium/sqlite-kmp'

await initSqliteKmp()
// now import/run the Kotlin/JS or Kotlin/Wasm module
```

## Quick start

```kotlin
import cn.enaium.sqlite.*

fun main() {
    SQLite.openInMemory().use { conn ->
        conn.exec(
            """
            CREATE TABLE user (id INTEGER PRIMARY KEY, name TEXT NOT NULL, score REAL);
            INSERT INTO user (name, score) VALUES ('Ada', 99.5), ('Grace', 98.0);
            """.trimIndent(),
        )

        conn.prepare("SELECT id, name, score FROM user WHERE score >= ? ORDER BY id").use { st ->
            st.bindDouble(1, 99.0)
            while (st.step()) {
                println("${st.columnLong(0)}: ${st.columnText(1)} (${st.columnDouble(2)})")
            }
        }
    }
}
```

Transactions, typed values and statement helpers:

```kotlin
SQLite.open("app.db").use { conn ->
    conn.transaction {
        conn.prepare("INSERT INTO user (name, score) VALUES (?, ?)").use { st ->
            st.bindAll("Linus", 97.5)
            st.step()
        }
    }

    conn.prepare("SELECT id, name, score FROM user").use { st ->
        while (st.step()) {
            val values: List<SQLiteValue> = st.row()
            val name: String? = st.columnText(1)
        }
    }
}
```

## API overview

- `SQLite` — version/source id/compile options, `open`, `openInMemory`,
  `openReadOnly`, `initialize`, `shutdown`, `errstr`.
- `SQLiteConnection` — `exec`, `prepare` / `prepareOrNull`, `busyTimeout`,
  `busyHandler`, `progressHandler`, `interrupt`, `walCheckpoint`,
  `walAutocheckpoint`, `limit`, `filename`, `readonly`, `createFunction`,
  `createCollation`, `trace`, `updateHook`, `commitHook`, `rollbackHook`,
  `backup`, `openBlob`, plus `transaction { }`.
- `SQLiteStatement` — typed binding (`bindInt`, `bindLong`, `bindDouble`,
  `bindText`, `bindBlob`, `bindZeroBlob`, `bindAll`), `step`, `reset`,
  `clearBindings`, `column*`, `columnValue`, `row`, `expandedSql`.
- `SQLiteBackup` — online backup API (`step`, `remaining`, `pageCount`).
- `SQLiteBlob` — incremental BLOB I/O (`read`, `write`, `reopen`).
- `SQLiteException` — primary `code` and `extendedCode` (e.g.
  `SQLiteResultCode.CONSTRAINT_UNIQUE`), `isBusy`, `isLocked`, `isConstraint`.

All failures throw `SQLiteException`; statements and connections are
`AutoCloseable` and idempotent to close. `SQLITE_PREPARE_PERSISTENT` is cleared
internally because the binding owns the SQL text buffer (SQLite makes its own
copy when needed).

### Callbacks (JVM, Android and native targets)

```kotlin
conn.createFunction("reverse", 1, SQLiteFunctionFlags.UTF8 or SQLiteFunctionFlags.DETERMINISTIC) { ctx ->
    ctx.resultText(ctx.argumentText(0)?.reversed())
}

conn.createCollation("reverse") { a, b -> b.compareTo(a) }
```

Custom scalar functions, collations, busy/progress handlers, trace, update,
commit and rollback hooks are available on JVM, Android and all native targets.
On JS/Wasm these registration calls throw `UnsupportedOperationException`;
`busyTimeout` works on every platform.

## License

[MIT](LICENSE)
