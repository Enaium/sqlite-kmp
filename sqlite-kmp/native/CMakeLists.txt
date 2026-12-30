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

# Builds the SQLite amalgamation + cinterop helpers as a static archive that is
# embedded into the Kotlin/Native klib (one archive per target).

cmake_minimum_required(VERSION 3.21)

project(sqlite3-kmp C)
set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

if(NOT DEFINED SQLITE_SOURCE_DIR)
    set(SQLITE_SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../sqlite")
endif()
if(NOT EXISTS "${SQLITE_SOURCE_DIR}/sqlite3.c")
    message(FATAL_ERROR
        "SQLite amalgamation not found at ${SQLITE_SOURCE_DIR}. "
        "Run './gradlew downloadSqliteAmalgamation' from the repository root "
        "or pass -DSQLITE_SOURCE_DIR=<path>.")
endif()
if(NOT DEFINED SQLITE3_KMP_OUTPUT_DIR)
    set(SQLITE3_KMP_OUTPUT_DIR "${CMAKE_CURRENT_BINARY_DIR}/out")
endif()

add_library(sqlite3_kmp STATIC
    ${SQLITE_SOURCE_DIR}/sqlite3.c
    sqlite_helpers.c
)
target_include_directories(sqlite3_kmp PRIVATE
    ${SQLITE_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/nativeInterop/cinterop
)
target_compile_definitions(sqlite3_kmp PRIVATE
    SQLITE_THREADSAFE=1
    SQLITE_ENABLE_COLUMN_METADATA
    SQLITE_ENABLE_FTS5
    SQLITE_ENABLE_RTREE
    SQLITE_ENABLE_MATH_FUNCTIONS
)
set_target_properties(sqlite3_kmp PROPERTIES
    OUTPUT_NAME sqlite3
    ARCHIVE_OUTPUT_DIRECTORY "${SQLITE3_KMP_OUTPUT_DIR}"
    POSITION_INDEPENDENT_CODE ON
)

# The NDK's clang driver normally links the compiler-rt builtins archive
# (e.g. __aarch64_cas8_acq_rel for 64-bit atomics on arm64-v8a without LSE,
# __atomic_* on armv7) at the final link, but Kotlin/Native's linker does not.
# Merge the per-ABI builtins into libsqlite3.a so the app link resolves them.
if(ANDROID_NDK)
    if(ANDROID_ABI STREQUAL "arm64-v8a")
        set(SQLITE3_KMP_BUILTINS_ARCH aarch64)
    elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
        set(SQLITE3_KMP_BUILTINS_ARCH arm)
    elseif(ANDROID_ABI STREQUAL "x86_64")
        set(SQLITE3_KMP_BUILTINS_ARCH x86_64)
    elseif(ANDROID_ABI STREQUAL "x86")
        set(SQLITE3_KMP_BUILTINS_ARCH i686)
    endif()
    if(DEFINED SQLITE3_KMP_BUILTINS_ARCH)
        file(GLOB SQLITE3_KMP_BUILTINS_ARCHIVE
            "${ANDROID_NDK}/toolchains/llvm/prebuilt/*/lib/clang/*/lib/linux/libclang_rt.builtins-${SQLITE3_KMP_BUILTINS_ARCH}-android.a")
        list(LENGTH SQLITE3_KMP_BUILTINS_ARCHIVE SQLITE3_KMP_BUILTINS_COUNT)
        if(SQLITE3_KMP_BUILTINS_COUNT GREATER 0)
            list(GET SQLITE3_KMP_BUILTINS_ARCHIVE 0 SQLITE3_KMP_BUILTINS_ARCHIVE)
            execute_process(COMMAND ${CMAKE_AR} t ${SQLITE3_KMP_BUILTINS_ARCHIVE}
                OUTPUT_VARIABLE SQLITE3_KMP_BUILTINS_MEMBERS
                OUTPUT_STRIP_TRAILING_WHITESPACE)
            string(REPLACE "\n" ";" SQLITE3_KMP_BUILTINS_MEMBERS "${SQLITE3_KMP_BUILTINS_MEMBERS}")
            set(SQLITE3_KMP_BUILTINS_EXTRACT "${CMAKE_CURRENT_BINARY_DIR}/builtins")
            set(SQLITE3_KMP_BUILTINS_DIRS ${SQLITE3_KMP_BUILTINS_EXTRACT})
            set(SQLITE3_KMP_BUILTINS_OBJECTS "")
            foreach(mem IN LISTS SQLITE3_KMP_BUILTINS_MEMBERS)
                get_filename_component(mem_dir "${mem}" DIRECTORY)
                if(NOT mem_dir STREQUAL "" AND NOT mem_dir STREQUAL ".")
                    list(APPEND SQLITE3_KMP_BUILTINS_DIRS "${SQLITE3_KMP_BUILTINS_EXTRACT}/${mem_dir}")
                endif()
                list(APPEND SQLITE3_KMP_BUILTINS_OBJECTS "${SQLITE3_KMP_BUILTINS_EXTRACT}/${mem}")
            endforeach()
            list(REMOVE_DUPLICATES SQLITE3_KMP_BUILTINS_DIRS)
            set(SQLITE3_KMP_MERGE_COMMANDS
                COMMAND ${CMAKE_COMMAND} -E rm -rf ${SQLITE3_KMP_BUILTINS_EXTRACT}
                COMMAND ${CMAKE_COMMAND} -E make_directory ${SQLITE3_KMP_BUILTINS_EXTRACT}
            )
            foreach(dir IN LISTS SQLITE3_KMP_BUILTINS_DIRS)
                list(APPEND SQLITE3_KMP_MERGE_COMMANDS
                    COMMAND ${CMAKE_COMMAND} -E make_directory ${dir})
            endforeach()
            list(APPEND SQLITE3_KMP_MERGE_COMMANDS
                COMMAND ${CMAKE_AR} x ${SQLITE3_KMP_BUILTINS_ARCHIVE} --output=${SQLITE3_KMP_BUILTINS_EXTRACT}
                COMMAND ${CMAKE_AR} rcs $<TARGET_FILE:sqlite3_kmp> ${SQLITE3_KMP_BUILTINS_OBJECTS}
            )
            add_custom_command(TARGET sqlite3_kmp POST_BUILD
                ${SQLITE3_KMP_MERGE_COMMANDS}
                COMMENT "Merging compiler-rt builtins into libsqlite3.a"
                VERBATIM
            )
        else()
            message(WARNING
                "compiler-rt builtins archive not found for ${ANDROID_ABI}; "
                "the linked library may fail with undefined builtin symbols")
        endif()
    endif()
endif()
