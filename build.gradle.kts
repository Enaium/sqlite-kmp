import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipInputStream

plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.maven.publish) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.kmp.library) apply false
}

// ==================== Project coordinates ====================
allprojects {
    group = "cn.enaium.sqlite"
    // <binding version>-fixed.<pinned SQLite release>: 1.0.0 is this binding's
    // own version, 3.55.0 is the upstream SQLite release.
    version = "1.0.0-fixed.3.55.0"
}

// ==================== SQLite amalgamation (fetched, not tracked) ====================
// The SQLite amalgamation is treated as externally fetched source: it is
// ignored by git and downloaded on demand into sqlite/ by
// downloadSqliteAmalgamation (all compile/cinterop/CMake/wasm tasks depend on
// it). The pinned archive is the official SQLite amalgamation ZIP for 3.55.0.
val sqliteAmalgamationVersion = "3.55.0"
val sqliteAmalgamationNumber = "3550000"
val sqliteAmalgamationYear = "2026"
val sqliteAmalgamationUrl =
    "https://www.sqlite.org/$sqliteAmalgamationYear/sqlite-amalgamation-$sqliteAmalgamationNumber.zip"
val sqliteAmalgamationSha256 = "c3408626159420e3096ff78825648787eb92e3e1250ecbae1ea096cfeb1fd782"

tasks.register("downloadSqliteAmalgamation") {
    group = "build"
    description = "Downloads and verifies the SQLite $sqliteAmalgamationVersion amalgamation into sqlite/ if missing."
    val sqliteDir = layout.projectDirectory.dir("sqlite").asFile
    val requiredFileNames = listOf("sqlite3.c", "sqlite3.h", "sqlite3ext.h")
    val requiredFiles = requiredFileNames.map { File(sqliteDir, it) }
    inputs.property("url", sqliteAmalgamationUrl)
    inputs.property("sha256", sqliteAmalgamationSha256)
    outputs.files(requiredFiles)
    doLast {
        if (requiredFiles.all { it.isFile && it.length() > 0L }) return@doLast

        val connection = URI(sqliteAmalgamationUrl).toURL().openConnection()
        connection.connectTimeout = 30_000
        connection.readTimeout = 120_000
        connection.setRequestProperty("User-Agent", "sqlite-kmp-gradle")
        val zipBytes = connection.getInputStream().use { it.readBytes() }
        val actualSha256 = MessageDigest.getInstance("SHA-256")
            .digest(zipBytes)
            .joinToString("") { "%02x".format(it) }
        if (!actualSha256.equals(sqliteAmalgamationSha256, ignoreCase = true)) {
            throw GradleException(
                "SQLite amalgamation checksum mismatch for $sqliteAmalgamationUrl: " +
                    "expected $sqliteAmalgamationSha256, got $actualSha256",
            )
        }

        sqliteDir.mkdirs()
        val entryPrefix = "sqlite-amalgamation-$sqliteAmalgamationNumber/"
        val extracted = mutableSetOf<String>()
        ZipInputStream(zipBytes.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                val entryName = entry.name
                if (!entry.isDirectory && entryName.startsWith(entryPrefix)) {
                    val fileName = entryName.removePrefix(entryPrefix)
                    if (fileName in requiredFileNames) {
                        val target = File(sqliteDir, fileName)
                        val tmp = File(sqliteDir, "$fileName.tmp")
                        tmp.outputStream().use { out -> zip.copyTo(out) }
                        Files.move(
                            tmp.toPath(),
                            target.toPath(),
                            StandardCopyOption.REPLACE_EXISTING,
                        )
                        extracted += fileName
                    }
                }
            }
        }
        val missing = requiredFileNames.filterNot { it in extracted }
        if (missing.isNotEmpty()) {
            throw GradleException("SQLite amalgamation archive is missing expected files: $missing")
        }
    }
}

// ==================== Local Maven publishing ====================
// Publishes everything that can be built on the current host to Maven Local:
// the KMP module (metadata, JVM, Android, all cross-compilable native targets,
// js and wasmJs), the Android JNI AAR and every per-OS/arch JNI artifact.
// On macOS with Homebrew's mingw-w64 and the Android NDK installed this covers
// all targets (Linux/Windows JNI and Linux klibs are cross-compiled).
tasks.register("publishAllToMavenLocal") {
    group = "publishing"
    description = "Publishes all host-buildable KMP, JNI and Android artifacts to Maven Local."
    dependsOn(
        ":sqlite-kmp:publishToMavenLocal",
        ":android-jvm:publishToMavenLocal",
        ":jni-jvm-darwin-x86_64:publishToMavenLocal",
        ":jni-jvm-darwin-aarch64:publishToMavenLocal",
        ":jni-jvm-linux-x86_64:publishToMavenLocal",
        ":jni-jvm-linux-aarch64:publishToMavenLocal",
        ":jni-jvm-windows-x86_64:publishToMavenLocal",
    )
}
