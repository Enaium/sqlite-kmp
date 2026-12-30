# AGENTS.md

Developer/agent guide for `sqlite-kmp`. User-facing documentation lives in
`README.md`; keep build, cross-compilation, publishing, CI and repository
layout details here.

## Project facts

- Coordinates: group `cn.enaium.sqlite`, version `1.0.0-fixed.3.55.0`
  (`<binding>-fixed.<SQLite release>`; binding `1.0.0`, SQLite `3.55.0`,
  amalgamation package `3550000`, `SQLITE_VERSION_NUMBER` `3055000`).
- Kotlin `2.4.21`, Gradle `9.9.4` wrapper, Java 21, Android `minSdk` 24 /
  `compileSdk` 36, NDK `27.0.12077973`.
- All projects share group/version from root `build.gradle.kts`.
- Supported targets: `jvm` (JNI for Linux x64/arm64, macOS x64/arm64, Windows
  x64), `android` (AAR + `sqlite-kmp-android-jvm`), `macosArm64/X64`,
  `linuxX64/Arm64`, `mingwX64`, `iosArm64/X64/SimulatorArm64`,
  `tvosArm64/X64/SimulatorArm64`, `watchosArm64/DeviceArm64/X64/SimulatorArm64`,
  `androidNativeArm64/Arm32/X64/X86`, `js`, `wasmJs`.
- `watchosArm32` is intentionally omitted: Xcode 27's watchOS SDK no longer
  links armv7k. `wasmWasi` is not configured (no durable storage backend).
- Root `build.gradle.kts` registers the local-publish aggregate
  `publishAllToMavenLocal`.

## SQLite amalgamation (fetched, gitignored)

`sqlite/` is excluded via `/sqlite/` in `.gitignore` and treated as remotely
fetched source. Do not commit it.

- Root Gradle task `:downloadSqliteAmalgamation` downloads and extracts the
  official amalgamation into `sqlite/` if any of `sqlite3.c`, `sqlite3.h`,
  `sqlite3ext.h` is missing:
  - URL: `https://www.sqlite.org/2026/sqlite-amalgamation-3550000.zip`
  - SHA-256: `c3408626159420e3096ff78825648787eb92e3e1250ecbae1ea096cfeb1fd782`
  - Extracted files: `sqlite/sqlite3.c`, `sqlite/sqlite3.h`,
    `sqlite/sqlite3ext.h` (the ZIP also contains `shell.c`, which is ignored).
- The ZIP checksum is verified before extraction; a mismatch fails the build.
- Every consumer task depends on `:downloadSqliteAmalgamation`: all Kotlin/Native
  `configureNative_*`/`buildNative_*`/`compileNative_*_sqlite3` tasks,
  `cinteropSqlite3*`, `linkWasmSqlite`, the JNI modules' CMake configure and
  cross-compile tasks, and `:android-jvm`'s configure tasks. A fresh clone can
  run Gradle tasks directly; no manual fetch step is needed.
- Standalone CMake requires the files to exist: run
  `./gradlew downloadSqliteAmalgamation` first or pass
  `-DSQLITE_SOURCE_DIR=<path>`. Both CMakeLists print a clear error otherwise.
- To bump SQLite: update the URL/version/checksum constants in root
  `build.gradle.kts`, the project version in `allprojects`, any `3.55.0`/`3550000`
  references in build scripts, docs, and tests, and check the exported wasm
  symbols and cinterop `.def` if SQLite's API changed.

## Repository layout

```
sqlite/                   fetched SQLite 3.55.0 amalgamation (gitignored)
sqlite-kmp/               the library
  src/commonMain          public API + common implementation
  src/jvmMain             JNI actuals (cn.enaium.sqlite.Jni) + NativeLoader
  src/nativeMain          cinterop actuals + callback registry
  src/webMain             shared Kotlin/JS + Kotlin/Wasm actuals
  src/nativeInterop       cinterop def + helper header
  native/                 C helpers merged into the embedded libsqlite3.a
  wasm/                   wasm 64-bit shim + JS glue (npm package)
jni/                      JNI bridge (C), per-OS/arch Gradle modules, Android AAR
  cross/                  Linux/Windows jni_md.h headers for cross builds
  jni_sqlite.c/h          JNI implementation
  CMakeLists.txt          builds libsqlite_jni for JVM/Android
gradle/libs.versions.toml dependency/plugin versions
.github/workflows/        test.yml (Maven Local test/publish) and publish.yml
```

## Toolchain prerequisites

- JDK 21 (`export JAVA_HOME=$(/usr/libexec/java_home -v 21)` on macOS).
- CMake, Ninja (for Android NDK), Clang/Apple toolchain for Apple targets.
- Emscripten SDK for the wasm runtime module / web tests:
  `$EMSDK`, `~/emsdk`, or `-Pwasm.emsdk=...`; system `node`/`npm`.
- Android SDK + NDK (`~/Library/Android/sdk` on this machine,
  `local.properties` has `sdk.dir=...`; CI installs NDK `27.0.12077973`).
- Homebrew `mingw-w64` (`x86_64-w64-mingw32-gcc`) on macOS/Linux for
  `mingwX64` klibs and the Windows JNI DLL.
- Linux cross-compilation on macOS uses Kotlin/Native's downloaded host LLVM
  (`clang`, `llvm-ar`, `ld.lld`) and Linux GCC sysroots; no Docker required for
  building. `downloadKotlinNativeDistribution` fetches missing K/N platform
  dependencies (needs network on first use).

## Build & test

```bash
# Fetch/verify SQLite amalgamation only (usually run automatically)
./gradlew downloadSqliteAmalgamation

# JVM + JNI (host OS/arch)
./gradlew :sqlite-kmp:jvmTest
./gradlew :jni-jvm-darwin-aarch64:processResources   # or the matching jni-jvm-* module

# Native (host target; e.g. macOS arm64)
./gradlew :sqlite-kmp:macosArm64Test
./gradlew :sqlite-kmp:linuxX64Test                   # run on Linux host

# Android AAR (needs NDK)
./gradlew :android-jvm:assembleDebug

# Web (requires Node.js on PATH; Emscripten SDK at $EMSDK, ~/emsdk or -Pwasm.emsdk=...)
./gradlew :sqlite-kmp:jsNodeTest :sqlite-kmp:wasmJsNodeTest -Pwasm.emsdk="$HOME/emsdk"
./gradlew :sqlite-kmp:assembleWebNpm                 # stages @enaium/sqlite-kmp in build/npm
```

Expected test counts: `jvmTest` 21 (15 common + 6 JVM), `macosArm64Test` 15,
`linuxX64Test` 15, `jsNodeTest` 15, `wasmJsNodeTest` 15.

Web tests inject a Node `--import` preload (`build/web-test-setup.mjs`) that
calls `initSqliteKmp()` from `build/npm/sqlite_kmp_glue.js`; Kotlin JS/Wasm
tests use system Node.

## Cross-compilation

The build cross-compiles every artifact the current host can produce:

- **macOS (arm64/x64)** builds all Apple targets natively and cross-compiles:
  - `mingwX64` klibs and the Windows JNI DLL (`sqlite_jni.dll`) with Homebrew's
    `x86_64-w64-mingw32-gcc` (`brew install mingw-w64`);
  - `linuxX64` / `linuxArm64` klibs and Linux JNI `.so` files with
    Kotlin/Native's bundled LLVM (`clang`, `llvm-ar`, `ld.lld`) and Linux GCC
    sysroots. `registerLinuxCrossBuildTasks` in `sqlite-kmp/build.gradle.kts`
    compiles `sqlite3.c` + `sqlite_helpers.c` to
    `build/native/<target>/libsqlite3.a`; the Linux JNI modules cross-compile
    and link `libsqlite_jni.so` using `jni/cross/linux/jni_md.h`. Both depend
    on `:sqlite-kmp:downloadKotlinNativeDistribution` so the Linux sysroots
    exist before execution. This same path is used on Linux hosts for the
    Linux targets (not CMake) to keep the archive's glibc references compatible
    with K/N's target sysroot;
  - Android native klibs and the Android JNI AAR with the Android NDK;
  - `js`/`wasmJs` klibs (Emscripten is only needed for the wasm runtime module
    and web tests).
  Cross-compiled Linux test binaries can be linked on macOS:
  `./gradlew :sqlite-kmp:linkDebugTestLinuxX64 :sqlite-kmp:linkDebugTestLinuxArm64`
  (outputs under `sqlite-kmp/build/bin/linux*/debugTest/test.kexe`), but must
  be executed on Linux (e.g. mounted into an Ubuntu 24.04 container, native
  arm64 or `--platform linux/amd64`).
- **Linux** builds the `linuxX64`/`linuxArm64` SQLite static archives with the
  same Kotlin/Native clang + Linux sysroot path as macOS (so libc symbols match
  K/N's target glibc baseline instead of emitting host-only symbols such as
  `fcntl64`), cross-compiles `mingwX64` (`x86_64-w64-mingw32-gcc`), builds
  Android targets with the NDK, and builds the Linux JNI `.so` files via CMake
  (including `aarch64-linux-gnu-gcc` cross for arm64 when supported by the host).
  `linuxArm64` klib publication on Linux x64 still requires
  `aarch64-linux-gnu-gcc` on PATH (`canBuildNativeTarget`).
- **Windows** builds the Windows JNI DLL with MinGW via CMake; native klibs are
  built on macOS/Linux.

Implementation notes:

- `canBuildNativeTarget()` in `sqlite-kmp/build.gradle.kts` decides which native
  targets can be built on the host. If false, the target's bindings-only klib
  can still be compiled for API checks, but its `publish*<Target>Publication`
  tasks fail fast with a clear message because the klib would lack the embedded
  `libsqlite3.a`.
- The cinterop task tracks headers and the `.def` file only; the generated
  archive (`build/native/<target>/libsqlite3.a`) is registered as an explicit
  input so stale klibs are not reused after SQLite/flag changes.
- Windows JNI uses `jni/cross/win32/jni_md.h` and links with
  `-Wl,--exclude-all-symbols -static-libgcc`, producing `sqlite_jni.dll`
  (`PREFIX ""`) that exports only the JNI entry points (89 `Java_*` symbols, 0
  `sqlite3_*` exports).

## Local Maven publishing

```bash
# Publishes the KMP module (metadata, JVM, Android, every native target
# buildable on this host, js and wasmJs), the Android JNI AAR and all five JNI
# artifacts to ~/.m2/repository.
./gradlew publishAllToMavenLocal
```

- Root `publishAllToMavenLocal` depends on `:sqlite-kmp:publishToMavenLocal`,
  `:android-jvm:publishToMavenLocal` and the five
  `:jni-jvm-{darwin-x86_64,darwin-aarch64,linux-x86_64,linux-aarch64,windows-x86_64}:publishToMavenLocal`
  tasks.
- On macOS with Homebrew `mingw-w64` and the Android NDK installed, this covers
  every target (Linux/mingw klibs and Linux/Windows JNI are cross-compiled). On
  other hosts, or when a toolchain is missing, publication of a native target
  that cannot be built fails fast instead of publishing a klib without the
  embedded SQLite static library. Individual publications can be run directly,
  e.g. `:sqlite-kmp:publishMacosArm64PublicationToMavenLocal` or
  `:jni-jvm-linux-x86_64:publishToMavenLocal`.
- Signing uses standard Gradle properties (`signing.keyId`,
  `signing.secretKeyRingFile`, `signing.password`), read from
  `~/.gradle/gradle.properties` or passed with `-P`. Never print or commit
  secret values; never copy them into repository files.
- `-PskipSigning=true` skips `signAllPublications()` in every publishing module
  and produces unsigned Maven Local artifacts (no `.asc` files). The test
  workflow uses it because repository signing secrets are not required for
  tests; never pass it to release publishing.
- Artifacts expected under `~/.m2/repository/cn/enaium/sqlite`:
  `sqlite-kmp`, `sqlite-kmp-jvm`, `sqlite-kmp-android`,
  `sqlite-kmp-android-jvm`, `sqlite-kmp-js`, `sqlite-kmp-wasm-js`, all Apple
  target artifacts (`macos*`, `ios*`, `tvos*`, `watchos*`),
  `sqlite-kmp-linuxx64`, `sqlite-kmp-linuxarm64`, `sqlite-kmp-mingwx64`, four
  `sqlite-kmp-androidnative*` artifacts, and five
  `sqlite-kmp-jni-jvm-{os}-{arch}` artifacts.
- Verification quick checks:
  - for signed publications, every published file (except `*.asc` and
    `maven-metadata*`) has a `.asc` containing `BEGIN PGP SIGNATURE`;
  - Linux JNI jars contain
    `cn/enaium/sqlite/native/linux-{x86_64,aarch64}/libsqlite_jni.so`, Windows
    JNI jar contains `cn/enaium/sqlite/native/windows-x86_64/sqlite_jni.dll`,
    Darwin JNI jars contain `.../libsqlite_jni.dylib`;
  - `sqlite-kmp-linuxx64`, `linuxarm64` and `mingwx64` cinterop klibs contain
    `included/libsqlite3.a` (hash equals `build/native/<target>/libsqlite3.a`);
  - generated `sqlite-kmp-jvm` POM declares the five JNI artifacts as runtime
    dependencies;
  - Linux JNI `.so` export 89 JNI symbols, 0 `sqlite3_*` symbols; `NEEDED` is
    `libdl`, `libm`, `libpthread`, `libc`;
  - Windows DLL PE export table has 89 JNI exports and 0 `sqlite3_*` exports.

The npm package is published separately:

```bash
./gradlew :sqlite-kmp:publishWebNpm -Pnpm.publish.key=<token>
```

## CI workflows

- `.github/workflows/test.yml` (`workflow_dispatch`): jobs `test-macos` (builds
  Apple targets, cross-compiles Linux/mingw klibs + Linux/Windows JNI with
  MinGW + K/N sysroot and publishes them to Maven Local, verifies artifacts,
  runs JVM and macosArm64 tests), `test-linux` (native linuxX64, cross
  linuxArm64/mingwX64, Linux JNI, JVM + linuxX64 tests), `test-android`
  (androidNative klibs + AAR), `test-web` (js/wasmJs + npm package + Node
  tests), `test-windows` (native MinGW Windows JNI + JVM tests). All Maven
  Local test publications are unsigned (`-PskipSigning=true`) so the workflow
  needs no signing secrets; artifact contents are still verified.
- `.github/workflows/publish.yml` (`workflow_dispatch`): release workflow
  publishing each group from its native host (`publish-macos`, `publish-linux`,
  `publish-android`, `publish-web`, `publish-windows`) to Maven Central with
  signing; npm is published separately via `publishWebNpm`.

## Architecture & behavior notes

- Public API lives in `sqlite-kmp/src/commonMain/kotlin/cn/enaium/sqlite/`:
  `SQLite`, `SQLiteConnection`, `SQLiteStatement`, `SQLiteConstants`,
  `SQLiteValue`, `SQLiteException`, `SQLiteCallbacks`, `SQLiteBackup`
  (`SQLiteBackup` + `SQLiteBlob`), `CommonSQLite`, and internal expect
  `SQLiteNative`.
- JVM/Android actual: `jni/Jni.kt` (89 externals), `NativeLoader` (extracts the
  matching resource from `sqlite-kmp-jni-jvm-{os}-{arch}` or falls back to
  `System.loadLibrary("sqlite_jni")`), JNI callbacks bridge, plus `jni/` C code.
  Android AAR in `jni/android-jvm` bundles per-ABI `.so`s and builds every ABI
  with the NDK (`-Wl,-z,max-page-size=16384` for Android 15+ 16 KB pages).
- Native actuals in `sqlite-kmp/src/nativeMain` use cinterop (`sqlite3.def`)
  plus C helpers (`sqlite-kmp/native/sqlite_helpers.c`) merged into
  `libsqlite3.a`; archive is linked into the klib through cinterop `-libraryPath`
  / `-staticLibrary`. Callback registry is in `NativeCallbacks.kt`.
- Web (`js` + `wasmJs`) shares `sqlite-kmp/src/webMain/kotlin/.../SQLiteNative.web.kt`;
  Emscripten module (`sqlite-kmp/wasm/sqlite_wasm_shim.c`, built with
  `-DSQLITE_THREADSAFE=0`) and `sqlite_kmp_glue.js` are staged by
  `assembleWebNpm`. Web callbacks throw `UnsupportedOperationException`;
  `busyTimeout` works.
- Compile options for JVM/native: `SQLITE_THREADSAFE=1`,
  `SQLITE_ENABLE_COLUMN_METADATA`, `SQLITE_ENABLE_FTS5`, `SQLITE_ENABLE_RTREE`,
  `SQLITE_ENABLE_MATH_FUNCTIONS` (Web adds `-DSQLITE_THREADSAFE=0` and
  `-DSQLITE_OMIT_LOAD_EXTENSION`).
- `SQLITE_PREPARE_PERSISTENT` is cleared in the binding because the binding owns
  the SQL text buffer.
- Export hygiene: JNI libraries use hidden visibility / `--exclude-all-symbols`
  so only `Java_*` entry points are exported; SQLite's own symbols stay private.
- `README.md` must stay user-facing (platforms, install, usage, API,
  limitations). Put build/release/cross-compilation/repository details in this
  file.
