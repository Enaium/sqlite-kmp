/*
 * Per-OS/arch JNI artifact: linux-aarch64.
 * Ships libsqlite_jni.so as a classpath resource at
 * /cn/enaium/sqlite/native/linux-aarch64/, which NativeLoader
 * (in :sqlite-kmp's jvmMain) extracts and System.load()s at runtime.
 *
 * Linux arm64 hosts build it natively; Linux x64 hosts cross-compile it with
 * aarch64-linux-gnu-gcc when available. macOS hosts cross-compile it with the
 * Kotlin/Native host LLVM (clang/ld.lld) and Linux GCC sysroot that K/N
 * downloads for its linuxArm64 target.
 */
import org.gradle.api.tasks.TaskProvider
import org.gradle.internal.os.OperatingSystem

plugins {
    `java-library`
    alias(libs.plugins.maven.publish)
}

group = rootProject.group
version = rootProject.version

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

fun resolveCmakeExecutable(): String {
    val exeName = if (OperatingSystem.current().isWindows) "cmake.exe" else "cmake"
    System.getenv("PATH")?.split(File.pathSeparator).orEmpty().forEach { dir ->
        val candidate = File(dir, exeName)
        if (candidate.isFile && candidate.canExecute()) return candidate.absolutePath
    }
    val extraPaths = listOf("/opt/homebrew/bin", "/usr/local/bin", "/usr/bin", "/opt/local/bin")
    extraPaths.forEach { dir ->
        val candidate = File(dir, exeName)
        if (candidate.isFile && candidate.canExecute()) return candidate.absolutePath
    }
    return exeName
}

val cmakeExecutable: String by lazy { resolveCmakeExecutable() }

val jniOs = "linux"
val jniArch = "aarch64"
val classifier = "$jniOs-$jniArch"
val libFile = "libsqlite_jni.so"
val resourceDir = "cn/enaium/sqlite/native/$classifier"

val host = OperatingSystem.current()
val hostArch = System.getProperty("os.arch").lowercase()
val hostIsLinuxX64 = host.isLinux && (hostArch == "amd64" || hostArch == "x86_64")
val hostIsLinuxArm64 = host.isLinux && (hostArch == "aarch64" || hostArch == "arm64")
val hostIsMacOsX = host.isMacOsX

fun hasAarch64CrossToolchain(): Boolean {
    val name = "aarch64-linux-gnu-gcc"
    return System.getenv("PATH")?.split(File.pathSeparator).orEmpty().any { dir ->
        val f = File(dir, name)
        f.isFile && f.canExecute()
    }
}

val canBuildLinuxHere = hostIsLinuxArm64 || (hostIsLinuxX64 && hasAarch64CrossToolchain())

val nativeOutputDir = layout.buildDirectory.dir("jni-native/$classifier")
val cmakeBuildDir = layout.buildDirectory.dir("cmake-jni/$classifier")

// ---------------------------------------------------------------------------
// Linux host: CMake native or aarch64-linux-gnu cross build
// ---------------------------------------------------------------------------

val configureJniLibrary by tasks.registering(Exec::class) {
    group = "build"
    description = "cmake-configures libsqlite_jni for $classifier."
    dependsOn(":downloadSqliteAmalgamation")
    onlyIf { canBuildLinuxHere }
    val outDir = nativeOutputDir.get().asFile
    val buildDir = cmakeBuildDir.get().asFile
    doFirst {
        outDir.mkdirs()
        buildDir.mkdirs()
    }
    workingDir = buildDir
    val javaHome = System.getProperty("java.home") ?: System.getenv("JAVA_HOME") ?: ""
    val jniInclude = if (javaHome.isNotEmpty()) "$javaHome/include" else ""
    val args = mutableListOf(
        cmakeExecutable,
        rootProject.file("jni").absolutePath,
        "-DCMAKE_BUILD_TYPE=Release",
        "-DJNI_INCLUDE_DIR=$jniInclude",
        "-DJNI_INCLUDE_DIR_PLATFORM=$jniInclude/linux",
        "-DCMAKE_LIBRARY_OUTPUT_DIRECTORY=${outDir.absolutePath}",
    )
    if (hostIsLinuxX64) {
        args += listOf(
            "-DCMAKE_SYSTEM_NAME=Linux",
            "-DCMAKE_SYSTEM_PROCESSOR=aarch64",
            "-DCMAKE_C_COMPILER=aarch64-linux-gnu-gcc",
        )
    }
    commandLine(args)
}

val buildJniLibraryCmake by tasks.registering(Exec::class) {
    group = "build"
    description = "Builds libsqlite_jni.so for $classifier on Linux."
    onlyIf { canBuildLinuxHere }
    dependsOn(configureJniLibrary)
    workingDir = cmakeBuildDir.get().asFile
    commandLine(cmakeExecutable, "--build", ".", "--config", "Release")
    inputs.files(
        rootProject.file("jni/CMakeLists.txt"),
        rootProject.file("jni/jni_sqlite.h"),
        rootProject.file("jni/jni_sqlite.c"),
    )
    inputs.dir(rootProject.file("sqlite"))
    outputs.file(nativeOutputDir.map { it.file(libFile) })
}

// ---------------------------------------------------------------------------
// macOS host: cross-compile with Kotlin/Native's clang + Linux sysroot
// ---------------------------------------------------------------------------

fun konanDataDir(): File {
    val configured = System.getenv("KONAN_DATA_DIR")?.takeIf { it.isNotBlank() }
        ?: providers.gradleProperty("konan.data.dir").orNull?.takeIf { it.isNotBlank() }
    return File(configured ?: (System.getProperty("user.home") + "/.konan"))
}

data class KonanLinuxToolchain(
    val clang: File,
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
                "Run ':sqlite-kmp:downloadKotlinNativeDistribution' first.",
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
                "Run ':sqlite-kmp:downloadKotlinNativeDistribution' (needs network access on first use).",
        )
    val gccLibBase = File(gccDir, "lib/gcc/$triple")
    val gccLibDir = gccLibBase.listFiles()
        ?.filter { it.isDirectory && File(it, "libgcc.a").isFile }
        ?.maxByOrNull { it.name }
        ?: throw GradleException("Kotlin/Native GCC runtime libraries not found under $gccLibBase")
    return KonanLinuxToolchain(
        clang = File(llvmDir, "bin/clang"),
        ldLld = File(llvmDir, "bin/ld.lld"),
        sysroot = File(gccDir, "$triple/sysroot"),
        gccLibDir = gccLibDir,
    )
}

val crossTriple = "aarch64-unknown-linux-gnu"
val crossObjDir = layout.buildDirectory.dir("jni-obj/$classifier")
val crossSqliteObj = crossObjDir.map { it.file("sqlite3.o") }
val crossJniObj = crossObjDir.map { it.file("jni_sqlite.o") }
val crossOutputFile = nativeOutputDir.map { it.file(libFile) }
val crossCompileFlags = listOf(
    "-O2",
    "-fPIC",
    "-fvisibility=hidden",
    "-DNDEBUG",
    "-DSQLITE_THREADSAFE=1",
    "-DSQLITE_ENABLE_COLUMN_METADATA",
    "-DSQLITE_ENABLE_FTS5",
    "-DSQLITE_ENABLE_RTREE",
    "-DSQLITE_ENABLE_MATH_FUNCTIONS",
)

fun jdkIncludeDir(): String {
    val javaHome = System.getProperty("java.home") ?: System.getenv("JAVA_HOME") ?: ""
    return if (javaHome.isNotEmpty()) "$javaHome/include" else ""
}

val compileJniSqliteCross by tasks.registering(Exec::class) {
    group = "build"
    description = "Cross-compiles sqlite3.c for $classifier with Kotlin/Native's clang."
    onlyIf { hostIsMacOsX }
    dependsOn(":sqlite-kmp:downloadKotlinNativeDistribution", ":downloadSqliteAmalgamation")
    inputs.files(
        rootProject.file("sqlite/sqlite3.c"),
        rootProject.file("sqlite/sqlite3.h"),
    )
    inputs.property("triple", crossTriple)
    inputs.property("flags", crossCompileFlags.joinToString(" "))
    outputs.file(crossSqliteObj)
    doFirst {
        crossObjDir.get().asFile.mkdirs()
        val tc = resolveKonanLinuxToolchain(crossTriple)
        commandLine(
            listOf(
                tc.clang.absolutePath,
                "--target=$crossTriple",
                "--sysroot=${tc.sysroot.absolutePath}",
            ) + crossCompileFlags + listOf(
                "-I", rootProject.file("sqlite").absolutePath,
                "-c", rootProject.file("sqlite/sqlite3.c").absolutePath,
                "-o", crossSqliteObj.get().asFile.absolutePath,
            ),
        )
    }
}

val compileJniBridgeCross by tasks.registering(Exec::class) {
    group = "build"
    description = "Cross-compiles jni_sqlite.c for $classifier with Kotlin/Native's clang."
    onlyIf { hostIsMacOsX }
    dependsOn(":sqlite-kmp:downloadKotlinNativeDistribution", ":downloadSqliteAmalgamation")
    inputs.files(
        rootProject.file("jni/jni_sqlite.c"),
        rootProject.file("jni/jni_sqlite.h"),
        rootProject.file("jni/cross/linux/jni_md.h"),
        rootProject.file("sqlite/sqlite3.h"),
    )
    inputs.property("triple", crossTriple)
    inputs.property("flags", crossCompileFlags.joinToString(" "))
    outputs.file(crossJniObj)
    doFirst {
        crossObjDir.get().asFile.mkdirs()
        val tc = resolveKonanLinuxToolchain(crossTriple)
        commandLine(
            listOf(
                tc.clang.absolutePath,
                "--target=$crossTriple",
                "--sysroot=${tc.sysroot.absolutePath}",
            ) + crossCompileFlags + listOf(
                "-I", rootProject.file("sqlite").absolutePath,
                "-I", rootProject.file("jni").absolutePath,
                "-I", jdkIncludeDir(),
                "-I", rootProject.file("jni/cross/linux").absolutePath,
                "-c", rootProject.file("jni/jni_sqlite.c").absolutePath,
                "-o", crossJniObj.get().asFile.absolutePath,
            ),
        )
    }
}

val buildJniLibraryCross by tasks.registering(Exec::class) {
    group = "build"
    description = "Cross-links libsqlite_jni.so for $classifier with Kotlin/Native's clang/ld.lld."
    onlyIf { hostIsMacOsX }
    dependsOn(compileJniSqliteCross, compileJniBridgeCross)
    inputs.files(crossSqliteObj, crossJniObj)
    outputs.file(crossOutputFile)
    doFirst {
        nativeOutputDir.get().asFile.mkdirs()
        val tc = resolveKonanLinuxToolchain(crossTriple)
        commandLine(
            tc.clang.absolutePath,
            "--target=$crossTriple",
            "--sysroot=${tc.sysroot.absolutePath}",
            "--ld-path=${tc.ldLld.absolutePath}",
            "-B", tc.gccLibDir.absolutePath,
            "-L", tc.gccLibDir.absolutePath,
            "-shared",
            "-fPIC",
            "-Wl,-soname,$libFile",
            "-o", crossOutputFile.get().asFile.absolutePath,
            crossJniObj.get().asFile.absolutePath,
            crossSqliteObj.get().asFile.absolutePath,
            "-ldl",
            "-lm",
            "-lpthread",
        )
    }
}

val buildJniLibrary: TaskProvider<out Task> =
    if (hostIsMacOsX) buildJniLibraryCross else buildJniLibraryCmake

tasks.named<Copy>("processResources") {
    dependsOn(buildJniLibrary)
    from(buildJniLibrary.map { it.outputs.files }) {
        include(libFile)
        into(resourceDir)
    }
}

mavenPublishing {
    publishToMavenCentral(automaticRelease = true)
    if (providers.gradleProperty("skipSigning").orNull != "true") {
        signAllPublications()
    }
    coordinates(
        groupId = rootProject.group.toString(),
        artifactId = "sqlite-kmp-jni-jvm-$classifier",
        version = rootProject.version.toString(),
    )
    pom {
        name.set("sqlite-kmp-jni-jvm-$classifier")
        description.set(
            "Prebuilt JNI shared library for sqlite-kmp on $jniOs/$jniArch. " +
                "Loaded automatically by NativeLoader; not intended to be depended on directly.",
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
