# SPDX-License-Identifier: GPL-3.0-or-later

cmake_minimum_required(VERSION 3.22)
project(nekosu CXX)

set(NEKO_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../../neko")

# neko.yml publishes libstore.so and build.yml stages it into the app's
# jniLibs directory before Gradle runs.
set(STORE_SO "${CMAKE_CURRENT_SOURCE_DIR}/../../jniLibs/arm64-v8a/libstore.so")
if(NOT EXISTS "${STORE_SO}")
    message(FATAL_ERROR "libstore.so missing at ${STORE_SO}; download the neko-arm64 artifact into app/src/main/jniLibs/arm64-v8a")
endif()

add_library(store SHARED IMPORTED)
set_target_properties(store PROPERTIES IMPORTED_LOCATION "${STORE_SO}")

set(BOOT_SO "${CMAKE_CURRENT_SOURCE_DIR}/../../jniLibs/arm64-v8a/libboot.so")
if(NOT EXISTS "${BOOT_SO}")
    message(FATAL_ERROR "libboot.so missing at ${BOOT_SO}; download the boot artifact into app/src/main/jniLibs/arm64-v8a")
endif()

add_library(boot SHARED IMPORTED)
set_target_properties(boot PROPERTIES IMPORTED_LOCATION "${BOOT_SO}")

add_library(neko SHARED neko_jni.cpp)
add_dependencies(neko su_payload)

target_include_directories(
    neko
    PRIVATE
        "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../../"
        "${NEKO_DIR}/store/include"
        "${NEKO_DIR}/boot/include"
        "${CMAKE_CURRENT_SOURCE_DIR}/../third_party"
)

target_compile_features(neko PRIVATE cxx_std_20)
target_compile_options(
    neko
    PRIVATE
        -Wall
        -Wextra
        -Wno-unused-parameter
        -fvisibility=hidden
        -fno-exceptions
        -fno-rtti
)

target_link_options(neko PRIVATE -Wl,--exclude-libs,ALL)

target_link_libraries(neko PRIVATE store boot log)