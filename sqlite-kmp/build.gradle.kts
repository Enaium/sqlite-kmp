import org.gradle.internal.os.OperatingSystem
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.maven.publish)
}

group = rootProject.group
version = rootProject.version

val sqliteDir = rootProject.projectDir.resolve("sqlite")

val hostOs = OperatingSystem.current()
val hostArch = System.getProperty("os.arch").lowercase()

fun hasMingwCrossToolchain(): Boolean {
    val name = "x86_64-w64-mingw32-gcc"
    return System.getenv("PATH")?.split(File.pathSeparator).orEmpty().any { dir ->
        val f = File(dir, name)
        f.isFile && f.canExecute()
    }
}

fun hasAarch64CrossToolchain(): Boolean {
    val name = "aarch64-linux-gnu-gcc"
    return System.getenv("PATH")?.split(File.pathSeparator).orEmpty().any { dir ->
        val f = File(dir, name)
        f.isFile && f.canExecute()
    }
}

// Kotlin/Native's Linux target toolchains are downloaded as regular K/N
// dependencies. On macOS hosts K/N ships the host LLVM (clang, llvm-ar,
// ld.lld) plus Linux GCC sysroots for cross-compiling x86_64/aarch64 Linux
// klibs and binaries, so the same toolchain can build the embedded SQLite
// static library without a Linux machine or Docker.
fun konanDataDir(): File {
    val configured = System.getenv("KONAN_DATA_DIR")?.takeIf { it.isNotBlank() }
        ?: providers.gradleProperty("konan.data.dir").orNull?.takeIf { it.isNotBlank() }
        ?: System.getProperty("konan.data.dir")?.takeIf { it.isNotBlank() }
    return File(configured ?: (System.getProperty("user.home") + "/.konan"))
}

data class KonanLinuxToolchain(
    val clang: File,
    val ar: File,
    val ldLld: File,
    val sysroot: File,
    val gccLibDir: File,
)

fun resolveKonanLinuxToolchain(triple: String): KonanLinuxToolchain {
    val depsDir = File(konanDataDir(), "dependencies")
    val llvmDir = depsDir.listFiles()
        ?.filter { it.isDirectory && it.name.startsWith("llvm-") && File(it, "bin/clang").canExecute() }
        ?.maxByOrNull {
            Regex("^llvm-(\\d+(?:\\.\\d+)?)").find(it.name)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        }
        ?: throw GradleException(
            "Kotlin/Native LLVM toolchain not found under $depsDir. " +
                "Run ':sqlite-kmp:downloadKotlinNativeDistribution' or build any Kotlin/Native target first.",
        )
    val gccPrefix = if (triple.startsWith("aarch64")) {
        "aarch64-unknown-linux-gnu-gcc"
    } else {
        "x86_64-unknown-linux-gnu-gcc"
    }
    val gccDir = depsDir.listFiles()
        ?.filter {
            it.isDirectory && it.name.startsWith("$gccPrefix-") &&
                File(it, "$triple/sysroot/usr/include").isDirectory
        }
        ?.maxByOrNull { it.name }
        ?: throw GradleException(
            "Kotlin/Native Linux GCC sysroot for $triple not found under $depsDir. " +
                "Run ':sqlite-kmp:downloadKotlinNativeDistribution' once (needs network access).",
        )
    val gccLibBase = File(gccDir, "lib/gcc/$triple")
    val gccLibDir = gccLibBase.listFiles()
        ?.filter { it.isDirectory && File(it, "libgcc.a").isFile }
        ?.maxByOrNull { it.name }
        ?: throw GradleException("Kotlin/Native GCC runtime libraries not found under $gccLibBase")
    return KonanLinuxToolchain(
        clang = File(llvmDir, "bin/clang"),
        ar = File(llvmDir, "bin/llvm-ar"),
        ldLld = File(llvmDir, "bin/ld.lld"),
        sysroot = File(gccDir, "$triple/sysroot"),
        gccLibDir = gccLibDir,
    )
}

fun localSdkDir(): String? {
    val f = rootProject.file("local.properties")
    if (!f.isFile) return null
    return f.readLines()
        .firstOrNull { it.trimStart().startsWith("sdk.dir=") }
        ?.substringAfter('=')
        ?.trim()
}

fun androidNdkPath(): String? {
    val home = System.getenv("ANDROID_HOME")
        ?: System.getenv("ANDROID_SDK_ROOT")
        ?: localSdkDir()
        ?: System.getProperty("user.home") + "/Android/Sdk"
    val ndkDir = File(home, "ndk")
    if (!ndkDir.isDirectory) return null
    return ndkDir.listFiles()
        ?.filter { it.isDirectory && it.name.matches(Regex("\\d+\\.\\d+\\.\\d+.*")) }
        ?.sortedBy { it.name }
        ?.lastOrNull()
        ?.absolutePath
}

fun canBuildNativeTarget(targetName: String): Boolean = when {
    hostOs.isMacOsX && (
        targetName.startsWith("macos") ||
            targetName.startsWith("ios") ||
            targetName.startsWith("tvos") ||
            targetName.startsWith("watchos")
        ) -> true

    hostOs.isLinux && targetName == "linuxX64" -> true
    hostOs.isLinux && targetName == "linuxArm64" &&
        (hostArch == "aarch64" || hostArch == "arm64" || hasAarch64CrossToolchain()) -> true

    // On macOS, the Linux static libraries are cross-compiled with K/N's host
    // LLVM and Linux GCC sysroot dependencies.
    hostOs.isMacOsX && (targetName == "linuxX64" || targetName == "linuxArm64") -> true

    // MinGW cross toolchains on Linux/macOS produce archives compatible with
    // Kotlin/Native's MinGW linker; Windows hosts default to MSVC, which is
    // not.
    (hostOs.isLinux || hostOs.isMacOsX) && targetName == "mingwX64" && hasMingwCrossToolchain() -> true

    targetName.startsWith("androidNative") && androidNdkPath() != null -> true
    else -> false
}

fun resolveCmakeExecutable(): String {
    val exeName = if (hostOs.isWindows) "cmake.exe" else "cmake"
    System.getenv("PATH")?.split(File.pathSeparator).orEmpty().forEach { dir ->
        val candidate = File(dir, exeName)
        if (candidate.isFile && candidate.canExecute()) return candidate.absolutePath
    }
    val extraPaths = listOf(
        "/opt/homebrew/bin",
        "/usr/local/bin",
        "/usr/bin",
        "/opt/local/bin",
    )
    extraPaths.forEach { dir ->
        val candidate = File(dir, exeName)
        if (candidate.isFile && candidate.canExecute()) return candidate.absolutePath
    }
    return exeName
}

val cmakeExecutable: String by lazy { resolveCmakeExecutable() }

// Matches Kotlin/Native 2.4's default deployment targets.
val appleDeploymentTargets = mapOf(
    "macos" to "12.0",
    "ios" to "15.0",
    "tvos" to "15.0",
    "watchos" to "8.0",
)

fun appleFlags(prefix: String, sdk: String, arch: String, minVersion: String): List<String> {
    val systemName = when (prefix) {
        "macos" -> "Darwin"
        "ios" -> "iOS"
        "tvos" -> "tvOS"
        "watchos" -> "watchOS"
        else -> error("Unknown Apple platform: $prefix")
    }
    val flags = mutableListOf(
        "-DCMAKE_SYSTEM_NAME=$systemName",
        "-DCMAKE_OSX_ARCHITECTURES=$arch",
        "-DCMAKE_OSX_DEPLOYMENT_TARGET=$minVersion",
    )
    if (prefix != "macos") {
        flags += "-DCMAKE_OSX_SYSROOT=$sdk"
    }
    return flags
}

kotlin {
    // ==================== JVM ====================
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }
        testRuns["test"].executionTask.configure {
            useJUnitPlatform()
        }
    }

    // ==================== Android (JVM) ====================
    // The Android target shares the JVM JNI implementation (src/jvmMain) and
    // depends on the sqlite-kmp-android-jvm AAR, which packages the per-ABI
    // libsqlite_jni.so in jniLibs. NativeLoader falls back to
    // System.loadLibrary("sqlite_jni") on Android.
    android {
        namespace = "cn.enaium.sqlite"
        compileSdk = 36
        minSdk = 24

        compilations.configureEach {
            compileTaskProvider.configure {
                compilerOptions {
                    jvmTarget.set(JvmTarget.JVM_21)
                }
            }
        }
    }

    // ==================== Native ====================
    macosArm64()
    macosX64()

    linuxX64()
    linuxArm64()

    mingwX64()

    iosArm64()
    iosX64()
    iosSimulatorArm64()

    tvosArm64()
    tvosX64()
    tvosSimulatorArm64()

    watchosArm64()
    watchosDeviceArm64()
    watchosX64()
    watchosSimulatorArm64()

    androidNativeArm64()
    androidNativeArm32()
    androidNativeX64()
    androidNativeX86()

    // ==================== Web ====================
    js {
        nodejs()
    }
    wasmJs {
        nodejs()
    }

    // ==================== cinterop for all native targets ====================
    targets.withType<KotlinNativeTarget> {
        val targetName = this.name
        val canBuild = canBuildNativeTarget(targetName)
        val nativeOutputDir = layout.buildDirectory.dir("native/$targetName").get().asFile

        compilations.getByName("main") {
            cinterops {
                create("sqlite3") {
                    defFile(project.file("src/nativeInterop/cinterop/sqlite3.def"))
                    includeDirs(
                        project.file("src/nativeInterop/cinterop"),
                        rootProject.file("sqlite"),
                    )
                    if (canBuild) {
                        // Embed the per-target static SQLite archive in the
                        // produced cinterop klib.
                        extraOpts(
                            "-libraryPath", nativeOutputDir.absolutePath,
                            "-staticLibrary", "libsqlite3.a",
                        )
                    }
                }
            }
            defaultSourceSet.kotlin.srcDir("src/nativeMain/kotlin")
        }
        compilations.getByName("test").defaultSourceSet.kotlin.srcDir("src/nativeTest/kotlin")

        val buildTaskName = "buildNative_$targetName"
        tasks.matching {
            it.name.startsWith("cinteropSqlite3") &&
                it.name.endsWith(targetName.replaceFirstChar { c -> c.uppercase() })
        }.configureEach {
            dependsOn(":downloadSqliteAmalgamation")
            if (canBuild) {
                dependsOn(buildTaskName)
                // The cinterop task only tracks headers and the .def file, so
                // the archive must be an explicit input or stale klibs would be
                // reused after a SQLite/flag change.
                inputs.file(nativeOutputDir.resolve("libsqlite3.a"))
            }
        }

        if (!canBuild) {
            // The bindings-only klib for this target can be compiled for API
            // checks on any host, but must never be published: it would not
            // contain the embedded libsqlite3.a and consumers would fail to
            // link. Fail the target's publication tasks with a clear message.
            val publicationMarker =
                targetName.replaceFirstChar { c -> c.uppercase() } + "Publication"
            tasks.matching {
                it.name.startsWith("publish") && it.name.contains(publicationMarker)
            }.configureEach {
                doFirst {
                    throw GradleException(
                        "Cannot publish $targetName from this host (${hostOs.name}): " +
                            "the klib would not contain the embedded SQLite static library. " +
                            "Run this publication on a host with the required toolchain " +
                            "(see README.md / .github/workflows).",
                    )
                }
            }
        }
    }

    // ==================== Source sets ====================
    sourceSets {
        commonMain {
            dependencies {
                implementation(kotlin("stdlib-common"))
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        jvmMain {
            dependencies {
                runtimeOnly(project(":jni-jvm-linux-x86_64"))
                runtimeOnly(project(":jni-jvm-linux-aarch64"))
                runtimeOnly(project(":jni-jvm-darwin-x86_64"))
                runtimeOnly(project(":jni-jvm-darwin-aarch64"))
                runtimeOnly(project(":jni-jvm-windows-x86_64"))
            }
        }

        jvmTest {
            dependencies {
                implementation(libs.junit.jupiter)
                runtimeOnly(libs.junit.platform.launcher)
            }
        }

        getByName("androidMain") {
            kotlin.srcDir("src/jvmMain/kotlin")
            dependencies {
                api(project(":android-jvm"))
            }
        }

        val webMain by creating {
            dependsOn(commonMain.get())
            dependencies {
                // Typed arrays (Int32Array / Int8Array) for the JS bridge,
                // shared by Kotlin/JS and Kotlin/Wasm.
                implementation("org.jetbrains.kotlinx:kotlinx-browser:0.5.0")
            }
        }
        jsMain {
            dependsOn(webMain)
        }
        wasmJsMain {
            dependsOn(webMain)
        }
    }
}

// ==================== Native: build static SQLite for each target ====================
val nativeDir = projectDir.resolve("native")

fun registerNativeBuildTasks(targetName: String, cmakeFlags: List<String> = emptyList()) {
    val outputDir = layout.buildDirectory.dir("native/$targetName").get().asFile
    val cmakeBuildDir = layout.buildDirectory.dir("cmake-$targetName").get().asFile

    val commonFlags = listOf(
        cmakeExecutable, nativeDir.absolutePath,
        "-DCMAKE_BUILD_TYPE=Release",
        "-DSQLITE_SOURCE_DIR=${sqliteDir.absolutePath}",
        "-DSQLITE3_KMP_OUTPUT_DIR=${outputDir.absolutePath}",
    )

    val configureTask = tasks.register<Exec>("configureNative_$targetName") {
        dependsOn(":downloadSqliteAmalgamation")
        onlyIf { canBuildNativeTarget(targetName) }
        doFirst {
            cmakeBuildDir.mkdirs()
            outputDir.mkdirs()
        }
        workingDir = cmakeBuildDir
        commandLine(commonFlags + cmakeFlags)
    }

    val buildTask = tasks.register<Exec>("buildNative_$targetName") {
        onlyIf { canBuildNativeTarget(targetName) }
        dependsOn(configureTask, ":downloadSqliteAmalgamation")
        workingDir = cmakeBuildDir
        commandLine(cmakeExecutable, "--build", ".", "--config", "Release")
        inputs.dir(sqliteDir)
        inputs.files(
            nativeDir.resolve("CMakeLists.txt"),
            nativeDir.resolve("sqlite_helpers.c"),
            project.file("src/nativeInterop/cinterop/sqlite_helpers.h"),
        )
        outputs.file(outputDir.resolve("libsqlite3.a"))
    }
}

// Builds the SQLite static archive for a Linux target using the Kotlin/Native
// LLVM toolchain and the Linux GCC sysroot that K/N downloads for Linux
// targets (on macOS this cross-compiles; on Linux it uses the native host
// K/N toolchain). Task names match the CMake-based path
// (buildNative_<target>, build/native/<target>/libsqlite3.a), so cinterop and
// publication need no special cases.
fun registerLinuxCrossBuildTasks(targetName: String, triple: String) {
    val outputDir = layout.buildDirectory.dir("native/$targetName").get().asFile
    val objDir = File(outputDir, "obj")
    val sqliteObj = File(objDir, "sqlite3.o")
    val helpersObj = File(objDir, "sqlite_helpers.o")
    val archive = File(outputDir, "libsqlite3.a")

    val compileFlags = listOf(
        "-O2",
        "-fPIC",
        "-fvisibility=hidden",
        "-DNDEBUG",
        "-DSQLITE_THREADSAFE=1",
        "-DSQLITE_ENABLE_COLUMN_METADATA",
        "-DSQLITE_ENABLE_FTS5",
        "-DSQLITE_ENABLE_RTREE",
        "-DSQLITE_ENABLE_MATH_FUNCTIONS",
        "-I", sqliteDir.absolutePath,
        "-I", nativeDir.absolutePath,
        "-I", project.file("src/nativeInterop/cinterop").absolutePath,
    )
    val sourceInputs = listOf(
        sqliteDir.resolve("sqlite3.c"),
        sqliteDir.resolve("sqlite3.h"),
        nativeDir.resolve("sqlite_helpers.c"),
        project.file("src/nativeInterop/cinterop/sqlite_helpers.h"),
    )
    val downloadDeps = "downloadKotlinNativeDistribution"

    val compileSqlite = tasks.register<Exec>("compileNative_${targetName}_sqlite3") {
        group = "build"
        description = "Cross-compiles sqlite3.c for $targetName with Kotlin/Native's clang."
        dependsOn(downloadDeps, ":downloadSqliteAmalgamation")
        onlyIf { canBuildNativeTarget(targetName) }
        inputs.files(sourceInputs)
        inputs.property("target", triple)
        inputs.property("flags", compileFlags.joinToString(" "))
        outputs.file(sqliteObj)
        doFirst {
            objDir.mkdirs()
            val toolchain = resolveKonanLinuxToolchain(triple)
            commandLine(
                listOf(
                    toolchain.clang.absolutePath,
                    "--target=$triple",
                    "--sysroot=${toolchain.sysroot.absolutePath}",
                ) + compileFlags + listOf(
                    "-c", sqliteDir.resolve("sqlite3.c").absolutePath,
                    "-o", sqliteObj.absolutePath,
                ),
            )
        }
    }

    val compileHelpers = tasks.register<Exec>("compileNative_${targetName}_helpers") {
        group = "build"
        description = "Cross-compiles sqlite_helpers.c for $targetName with Kotlin/Native's clang."
        dependsOn(downloadDeps, ":downloadSqliteAmalgamation")
        onlyIf { canBuildNativeTarget(targetName) }
        inputs.files(sourceInputs)
        inputs.property("target", triple)
        inputs.property("flags", compileFlags.joinToString(" "))
        outputs.file(helpersObj)
        doFirst {
            objDir.mkdirs()
            val toolchain = resolveKonanLinuxToolchain(triple)
            commandLine(
                listOf(
                    toolchain.clang.absolutePath,
                    "--target=$triple",
                    "--sysroot=${toolchain.sysroot.absolutePath}",
                ) + compileFlags + listOf(
                    "-c", nativeDir.resolve("sqlite_helpers.c").absolutePath,
                    "-o", helpersObj.absolutePath,
                ),
            )
        }
    }

    val archiveTask = tasks.register<Exec>("archiveNative_$targetName") {
        group = "build"
        description = "Archives the cross-compiled SQLite objects for $targetName."
        dependsOn(compileSqlite, compileHelpers)
        onlyIf { canBuildNativeTarget(targetName) }
        inputs.files(sqliteObj, helpersObj)
        outputs.file(archive)
        doFirst {
            outputDir.mkdirs()
            archive.delete()
            val toolchain = resolveKonanLinuxToolchain(triple)
            commandLine(
                toolchain.ar.absolutePath,
                "rcs",
                archive.absolutePath,
                sqliteObj.absolutePath,
                helpersObj.absolutePath,
            )
        }
    }

    tasks.register("buildNative_$targetName") {
        group = "build"
        description = "Builds the cross-compiled SQLite static library for $targetName."
        dependsOn(archiveTask)
    }
}

fun appleTargetFlags(prefix: String, sdk: String, arch: String): List<String> =
    appleFlags(prefix, sdk, arch, appleDeploymentTargets.getValue(prefix))

if (hostOs.isMacOsX) {
    registerNativeBuildTasks("macosArm64", appleTargetFlags("macos", "macosx", "arm64"))
    registerNativeBuildTasks("macosX64", appleTargetFlags("macos", "macosx", "x86_64"))

    registerNativeBuildTasks("iosArm64", appleTargetFlags("ios", "iphoneos", "arm64"))
    registerNativeBuildTasks("iosX64", appleTargetFlags("ios", "iphonesimulator", "x86_64"))
    registerNativeBuildTasks("iosSimulatorArm64", appleTargetFlags("ios", "iphonesimulator", "arm64"))

    registerNativeBuildTasks("tvosArm64", appleTargetFlags("tvos", "appletvos", "arm64"))
    registerNativeBuildTasks("tvosX64", appleTargetFlags("tvos", "appletvsimulator", "x86_64"))
    registerNativeBuildTasks("tvosSimulatorArm64", appleTargetFlags("tvos", "appletvsimulator", "arm64"))

    registerNativeBuildTasks("watchosArm64", appleTargetFlags("watchos", "watchos", "arm64_32"))
    registerNativeBuildTasks(
        "watchosDeviceArm64",
        appleFlags("watchos", "watchos", "arm64", "9.0"),
    )
    registerNativeBuildTasks("watchosX64", appleTargetFlags("watchos", "watchsimulator", "x86_64"))
    registerNativeBuildTasks(
        "watchosSimulatorArm64",
        appleTargetFlags("watchos", "watchsimulator", "arm64"),
    )

    // Linux targets are cross-compiled with K/N's clang + Linux sysroots.
    registerLinuxCrossBuildTasks("linuxX64", "x86_64-unknown-linux-gnu")
    registerLinuxCrossBuildTasks("linuxArm64", "aarch64-unknown-linux-gnu")

    if (hasMingwCrossToolchain()) {
        registerNativeBuildTasks(
            "mingwX64",
            listOf(
                "-DCMAKE_SYSTEM_NAME=Windows",
                "-DCMAKE_SYSTEM_PROCESSOR=x86_64",
                "-DCMAKE_C_COMPILER=x86_64-w64-mingw32-gcc",
            ),
        )
    }
} else if (hostOs.isLinux) {
    // Use K/N's clang + Linux sysroot on Linux hosts too, matching the glibc
    // baseline of the Kotlin/Native target. Compiling with the host compiler
    // can emit newer libc references (e.g. fcntl64 against glibc 2.39) that
    // K/N's target sysroot does not provide at link time.
    registerLinuxCrossBuildTasks("linuxX64", "x86_64-unknown-linux-gnu")
    registerLinuxCrossBuildTasks("linuxArm64", "aarch64-unknown-linux-gnu")
    registerNativeBuildTasks(
        "mingwX64",
        listOf(
            "-DCMAKE_SYSTEM_NAME=Windows",
            "-DCMAKE_SYSTEM_PROCESSOR=x86_64",
            "-DCMAKE_C_COMPILER=x86_64-w64-mingw32-gcc",
        ),
    )
}

androidNdkPath()?.let { ndk ->
    val toolchain = "$ndk/build/cmake/android.toolchain.cmake"
    val androidFlags = { abi: String ->
        listOf(
            "-DCMAKE_TOOLCHAIN_FILE=$toolchain",
            "-DANDROID_ABI=$abi",
            "-DANDROID_PLATFORM=android-24",
            "-DANDROID_NDK=$ndk",
        )
    }
    registerNativeBuildTasks("androidNativeArm64", androidFlags("arm64-v8a"))
    registerNativeBuildTasks("androidNativeArm32", androidFlags("armeabi-v7a"))
    registerNativeBuildTasks("androidNativeX64", androidFlags("x86_64"))
    registerNativeBuildTasks("androidNativeX86", androidFlags("x86"))
}

// ==================== Web: Emscripten SQLite module + npm package ====================
fun emsdkPath(): String {
    System.getenv("EMSDK")?.takeIf { it.isNotBlank() }?.let { return it }
    providers.gradleProperty("wasm.emsdk").orNull?.takeIf { it.isNotBlank() }?.let { return it }
    val home = System.getProperty("user.home")
    listOf(File(home, "emsdk"), File(home, "sdk/emsdk")).forEach {
        if (it.isDirectory) return it.absolutePath
    }
    return ""
}

val wasmEmsdk = emsdkPath()
val wasmEmcc: File = run {
    val dir = File(wasmEmsdk, "upstream/emscripten")
    if (hostOs.isWindows) {
        listOf(File(dir, "emcc.bat"), File(dir, "emcc.py")).firstOrNull { it.isFile } ?: File(dir, "emcc.py")
    } else {
        File(dir, "emcc")
    }
}

fun wasmEnv(): Map<String, String> {
    if (wasmEmsdk.isEmpty()) return emptyMap()
    val env = mutableMapOf<String, String>()
    env["EMSDK"] = wasmEmsdk
    val pythonDir = File(wasmEmsdk, "python").listFiles()
        ?.filter { it.isDirectory }
        ?.sortedBy { it.name }
        ?.lastOrNull()
    if (pythonDir != null) {
        val pythonBin = File(pythonDir, if (hostOs.isWindows) "Scripts" else "bin")
        if (pythonBin.isDirectory) {
            env["PATH"] = pythonBin.absolutePath + File.pathSeparator + (System.getenv("PATH") ?: "")
        }
    }
    val config = File(wasmEmsdk, ".emscripten")
    if (config.isFile) env["EM_CONFIG"] = config.absolutePath
    return env
}

val wasmDir = projectDir.resolve("wasm")
val wasmOutputDir = layout.buildDirectory.dir("wasm").get().asFile
val wasmJsFile = File(wasmOutputDir, "sqlite_wasm.js")
val wasmWasmFile = File(wasmOutputDir, "sqlite_wasm.wasm")

val wasmExportedFunctions = listOf(
    "_sqlite_kmp_bind_text",
    "_sqlite_kmp_bind_blob",
    "_sqlite_kmp_bind_int64",
    "_sqlite_kmp_column_int64",
    "_sqlite_kmp_last_insert_rowid",
    "_sqlite_kmp_blob_open",
    "_sqlite_kmp_blob_reopen",
    "_sqlite3_open_v2",
    "_sqlite3_close_v2",
    "_sqlite3_exec",
    "_sqlite3_prepare_v3",
    "_sqlite3_errmsg",
    "_sqlite3_errcode",
    "_sqlite3_extended_errcode",
    "_sqlite3_error_offset",
    "_sqlite3_changes",
    "_sqlite3_total_changes",
    "_sqlite3_get_autocommit",
    "_sqlite3_interrupt",
    "_sqlite3_busy_timeout",
    "_sqlite3_db_filename",
    "_sqlite3_db_readonly",
    "_sqlite3_wal_checkpoint_v2",
    "_sqlite3_wal_autocheckpoint",
    "_sqlite3_limit",
    "_sqlite3_libversion",
    "_sqlite3_libversion_number",
    "_sqlite3_sourceid",
    "_sqlite3_threadsafe",
    "_sqlite3_compileoption_used",
    "_sqlite3_compileoption_get",
    "_sqlite3_initialize",
    "_sqlite3_shutdown",
    "_sqlite3_errstr",
    "_sqlite3_finalize",
    "_sqlite3_reset",
    "_sqlite3_clear_bindings",
    "_sqlite3_step",
    "_sqlite3_bind_null",
    "_sqlite3_bind_int",
    "_sqlite3_bind_double",
    "_sqlite3_bind_zeroblob",
    "_sqlite3_bind_parameter_count",
    "_sqlite3_bind_parameter_name",
    "_sqlite3_bind_parameter_index",
    "_sqlite3_column_count",
    "_sqlite3_column_name",
    "_sqlite3_column_decltype",
    "_sqlite3_column_type",
    "_sqlite3_column_int",
    "_sqlite3_column_double",
    "_sqlite3_column_text",
    "_sqlite3_column_blob",
    "_sqlite3_column_bytes",
    "_sqlite3_sql",
    "_sqlite3_expanded_sql",
    "_sqlite3_free",
    "_sqlite3_stmt_readonly",
    "_sqlite3_backup_init",
    "_sqlite3_backup_step",
    "_sqlite3_backup_remaining",
    "_sqlite3_backup_pagecount",
    "_sqlite3_backup_finish",
    "_sqlite3_blob_close",
    "_sqlite3_blob_bytes",
    "_sqlite3_blob_read",
    "_sqlite3_blob_write",
    "_malloc",
    "_free",
)

val linkWasmSqlite = tasks.register<Exec>("linkWasmSqlite") {
    group = "build"
    description = "Compiles SQLite 3.55.0 + the wasm shim into sqlite_wasm.js/.wasm with Emscripten."
    dependsOn(":downloadSqliteAmalgamation")
    onlyIf { wasmEmsdk.isNotEmpty() && wasmEmcc.isFile }
    doFirst {
        wasmOutputDir.mkdirs()
    }
    environment(wasmEnv())
    val args = mutableListOf(
        wasmEmcc.absolutePath,
        sqliteDir.resolve("sqlite3.c").absolutePath,
        nativeDir.resolve("sqlite_helpers.c").absolutePath,
        wasmDir.resolve("sqlite_wasm_shim.c").absolutePath,
        "-I", sqliteDir.absolutePath,
        "-I", nativeDir.absolutePath,
        "-I", project.file("src/nativeInterop/cinterop").absolutePath,
        "-O2",
        "-DSQLITE_THREADSAFE=0",
        "-DSQLITE_ENABLE_COLUMN_METADATA",
        "-DSQLITE_ENABLE_FTS5",
        "-DSQLITE_ENABLE_RTREE",
        "-DSQLITE_ENABLE_MATH_FUNCTIONS",
        "-DSQLITE_OMIT_LOAD_EXTENSION",
        "-sMODULARIZE=1",
        "-sEXPORT_NAME=SQLiteModule",
        "-sEXPORT_ES6=1",
        "-sALLOW_MEMORY_GROWTH=1",
        "-sINITIAL_MEMORY=67108864",
        "-sENVIRONMENT=web,worker,node",
        "-sFILESYSTEM=1",
        "-sEXPORTED_FUNCTIONS=${wasmExportedFunctions.joinToString(",")}",
        "-sEXPORTED_RUNTIME_METHODS=ccall,cwrap,UTF8ToString,stringToUTF8,lengthBytesUTF8,HEAPU8,HEAP32,HEAPU32",
        "--no-entry",
        "-o", wasmJsFile.absolutePath,
    )
    if (hostOs.isWindows) {
        commandLine(listOf("cmd", "/c") + args)
    } else {
        commandLine(args)
    }
    inputs.files(
        sqliteDir.resolve("sqlite3.c"),
        sqliteDir.resolve("sqlite3.h"),
        nativeDir.resolve("sqlite_helpers.c"),
        project.file("src/nativeInterop/cinterop/sqlite_helpers.h"),
        wasmDir.resolve("sqlite_wasm_shim.c"),
    )
    outputs.files(wasmJsFile, wasmWasmFile)
}

// ==================== Web: npm package ====================
// The Emscripten module and JS glue ship as the @enaium/sqlite-kmp npm
// package instead of a Maven "assets" jar: web apps import
// { initSqliteKmp } from "@enaium/sqlite-kmp" and await it before running
// Kotlin/JS or Kotlin/Wasm code that calls SQLite.

val npmPackageVersion: String by lazy { rootProject.version.toString() }
val wasmNpmDir = layout.buildDirectory.dir("npm").get().asFile
val wasmGlue = wasmDir.resolve("sqlite_kmp_glue.js")

tasks.register("assembleWebNpm") {
    group = "build"
    description = "Stages the @enaium/sqlite-kmp npm package in build/npm."
    dependsOn(linkWasmSqlite)
    inputs.file(wasmGlue)
    inputs.property("npmPackageVersion", npmPackageVersion)
    inputs.file(wasmJsFile)
    inputs.file(wasmWasmFile)
    outputs.dir(wasmNpmDir)
    doLast {
        wasmNpmDir.deleteRecursively()
        wasmNpmDir.mkdirs()
        wasmGlue.copyTo(wasmNpmDir.resolve("sqlite_kmp_glue.js"), overwrite = true)
        wasmJsFile.copyTo(wasmNpmDir.resolve("sqlite_wasm.js"), overwrite = true)
        wasmWasmFile.copyTo(wasmNpmDir.resolve("sqlite_wasm.wasm"), overwrite = true)
        wasmNpmDir.resolve("package.json").writeText(
            """
            {
              "name": "@enaium/sqlite-kmp",
              "version": "$npmPackageVersion",
              "description": "Emscripten-compiled SQLite 3.55.0 module and JS glue for the sqlite-kmp js and wasmJs targets",
              "license": "MIT",
              "type": "module",
              "exports": {
                ".": "./sqlite_kmp_glue.js",
                "./sqlite_wasm.js": "./sqlite_wasm.js",
                "./package.json": "./package.json"
              },
              "files": ["sqlite_kmp_glue.js", "sqlite_wasm.js", "sqlite_wasm.wasm"],
              "homepage": "https://github.com/Enaium/sqlite-kmp",
              "repository": {
                "type": "git",
                "url": "git+https://github.com/Enaium/sqlite-kmp.git"
              }
            }
            """.trimIndent() + "\n",
        )
    }
}

tasks.register<Exec>("publishWebNpm") {
    group = "publishing"
    description = "Publishes @enaium/sqlite-kmp to npm (token: npm.publish.key)."
    dependsOn("assembleWebNpm")
    workingDir = wasmNpmDir
    val npmKey = providers.gradleProperty("npm.publish.key")
    doFirst {
        val key = npmKey.orNull?.takeIf { it.isNotBlank() }
            ?: throw GradleException(
                "npm.publish.key is not set: add it to ~/.gradle/gradle.properties " +
                    "or pass -Pnpm.publish.key=<token>",
            )
        environment("NODE_AUTH_TOKEN", key)
        wasmNpmDir.resolve(".npmrc").writeText(
            "//registry.npmjs.org/:_authToken=\${NODE_AUTH_TOKEN}\n",
        )
    }
    commandLine("npm", "publish", "--access", "public", "--tag", "latest")
}

// ==================== Web tests: preload the Emscripten module in Node ====================
// Kotlin/JS and Kotlin/Wasm tests run in Node; the SQLite Emscripten module
// must be instantiated (and its sqlite_kmp_* globals installed) before the
// test module loads. Node's --import preloads an ES module that awaits
// initSqliteKmp() before the Kotlin test runner executes.

val webTestSetupFile = layout.buildDirectory.file("web-test-setup.mjs")
val prepareWebTestSetup = tasks.register("prepareWebTestSetup") {
    description = "Generates the Node --import preload that initializes the SQLite wasm module."
    dependsOn("assembleWebNpm")
    val setup = webTestSetupFile.get().asFile
    outputs.file(setup)
    doLast {
        setup.parentFile.mkdirs()
        val glueUrl = wasmNpmDir.resolve("sqlite_kmp_glue.js").toURI().toASCIIString()
        setup.writeText(
            "import { initSqliteKmp } from \"$glueUrl\";\n" +
                "await initSqliteKmp();\n",
        )
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest>().configureEach {
    dependsOn(prepareWebTestSetup)
    environment(
        "NODE_OPTIONS",
        "--import=${webTestSetupFile.get().asFile.toURI().toASCIIString()}",
    )
}

// Use the Node.js already installed on the host/CI instead of downloading a
// separate distribution. The SQLite module is driven through system node.
fun useSystemNode(project: Project) {
    project.extensions.findByType(org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec::class.java)?.apply {
        download.set(false)
        command.set("node")
    }
    project.extensions.findByType(org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsEnvSpec::class.java)?.apply {
        download.set(false)
        command.set("node")
    }
}
useSystemNode(project)
useSystemNode(rootProject)

// ==================== Publishing (Maven Central) ====================
// ==================== Publishing (Maven Central) ====================
mavenPublishing {
    publishToMavenCentral(automaticRelease = true)
    if (providers.gradleProperty("skipSigning").orNull != "true") {
        signAllPublications()
    }

    coordinates(
        groupId = group.toString(),
        artifactId = "sqlite-kmp",
        version = null,
    )

    pom {
        name.set("sqlite-kmp")
        description.set(
            "Kotlin Multiplatform bindings for SQLite 3.55.0. " +
                "JVM uses a self-contained JNI shared library built from the SQLite amalgamation; " +
                "native targets embed the statically compiled SQLite library into the published klib; " +
                "js/wasmJs drive an Emscripten-compiled SQLite module.",
        )
        url.set("https://github.com/Enaium/sqlite-kmp")
        inceptionYear.set("2026")

        licenses {
            license {
                name.set("MIT")
                url.set("https://opensource.org/license/mit")
                distribution.set("repo")
            }
        }

        developers {
            developer {
                id.set("Enaium")
            }
        }

        scm {
            url.set("https://github.com/Enaium/sqlite-kmp")
            connection.set("scm:git:git@github.com:Enaium/sqlite-kmp.git")
            developerConnection.set("scm:git:git@github.com:Enaium/sqlite-kmp.git")
        }

        issueManagement {
            system.set("GitHub")
            url.set("https://github.com/Enaium/sqlite-kmp/issues")
        }
    }
}
