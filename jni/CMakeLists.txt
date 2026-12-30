# Copyright (c) 2026 Enaium
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to deal
# in the Software without restriction, including without limitation the rights
# to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
# copies of the Software, and to permit persons to whom the Software is
# furnished to do so, subject to the following conditions:
#
# The above copyright notice and this permission notice shall be included in all
# copies or substantial portions of the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
# SOFTWARE.

# Builds libsqlite_jni, the JNI bridge used by the JVM (desktop and Android)
# targets. The SQLite 3.55.0 amalgamation is compiled into the library, so the
# artifact is self-contained and has no external SQLite dependency.

cmake_minimum_required(VERSION 3.16)

project(sqlite3-kmp-jni C)
set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

if(NOT DEFINED SQLITE_SOURCE_DIR)
    set(SQLITE_SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../sqlite")
endif()
if(NOT EXISTS "${SQLITE_SOURCE_DIR}/sqlite3.c")
    message(FATAL_ERROR
        "SQLite amalgamation not found at ${SQLITE_SOURCE_DIR}. "
        "Run './gradlew downloadSqliteAmalgamation' from the repository root "
        "or pass -DSQLITE_SOURCE_DIR=<path>.")
endif()

add_library(sqlite_jni SHARED
    ${SQLITE_SOURCE_DIR}/sqlite3.c
    jni_sqlite.c
)
set_target_properties(sqlite_jni PROPERTIES
    OUTPUT_NAME sqlite_jni
    POSITION_INDEPENDENT_CODE ON
    # Keep SQLite's own symbols private so the consuming process can also
    # link/load another SQLite copy without symbol collisions.
    C_VISIBILITY_PRESET hidden
)
if(WIN32)
    # CMake's Windows-GNU platform file prefixes shared libraries with "lib";
    # NativeLoader and the Gradle modules expect sqlite_jni.dll (matching the
    # JNI library name, without the Unix "lib" prefix).
    set_target_properties(sqlite_jni PROPERTIES PREFIX "")
endif()

target_include_directories(sqlite_jni PRIVATE
    ${SQLITE_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}
)

if(ANDROID_JNI)
    # The NDK sysroot ships a self-contained jni.h; the host JDK's headers are
    # wrong for Android cross-compilation.
elseif(JNI_INCLUDE_DIR)
    target_include_directories(sqlite_jni PRIVATE ${JNI_INCLUDE_DIR})
    if(JNI_INCLUDE_DIR_PLATFORM)
        target_include_directories(sqlite_jni PRIVATE ${JNI_INCLUDE_DIR_PLATFORM})
    endif()
else()
    find_package(JNI REQUIRED)
    target_include_directories(sqlite_jni PRIVATE ${JNI_INCLUDE_DIRS})
endif()

target_compile_definitions(sqlite_jni PRIVATE
    SQLITE_THREADSAFE=1
    SQLITE_ENABLE_COLUMN_METADATA
    SQLITE_ENABLE_FTS5
    SQLITE_ENABLE_RTREE
    SQLITE_ENABLE_MATH_FUNCTIONS
)

if(WIN32)
    target_link_libraries(sqlite_jni PRIVATE kernel32)
    if(MINGW)
        # Export only the JNI entry points, never the statically linked SQLite
        # symbols, and avoid a runtime dependency on libgcc.
        target_link_options(sqlite_jni PRIVATE
            -Wl,--exclude-all-symbols
            -static-libgcc
        )
    endif()
elseif(APPLE)
    target_link_libraries(sqlite_jni PRIVATE m pthread)
elseif(ANDROID_JNI)
    # Android's libc provides pthread; only dl and m are separate NDK
    # libraries. Link every ABI with 16 KB page alignment so the .so loads on
    # Android 15+ 16 KB-page devices (required by Google Play for targetSdk 35+).
    target_link_libraries(sqlite_jni PRIVATE dl m)
    target_link_options(sqlite_jni PRIVATE
        -Wl,-z,max-page-size=16384
        -Wl,-z,common-page-size=16384
    )
else()
    target_link_libraries(sqlite_jni PRIVATE dl m pthread)
endif()
