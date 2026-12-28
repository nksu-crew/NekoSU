# SPDX-License-Identifier: GPL-3.0-or-later
cmake_minimum_required(VERSION 3.22)

project(nekosu LANGUAGES C CXX ASM)

# manager/app/src/main/cpp -> repository root
get_filename_component(REPO_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../.." ABSOLUTE)

set(NKSU_DEBUG_FLAG "y" CACHE STRING "Selects the native payload signing key (y=debug, n=release)")
set(NKSU_MANAGER_CERTHASH "" CACHE STRING "SHA-256 of the manager signing certificate")
set(NKSU_LIBBOOT_A "${REPO_ROOT}/manager/app/build/generated/nekosu-libboot/libboot.a"
    CACHE FILEPATH "Static Rust libboot.a to link into libneko.so")

if(CMAKE_BUILD_TYPE STREQUAL "Debug")
    set(NKSU_VARIANT "debug")
else()
    set(NKSU_VARIANT "release")
endif()

set(NKSU_NATIVE_STAGE_DIR
    "${REPO_ROOT}/manager/app/build/generated/nekosu-native/${NKSU_VARIANT}/arm64-v8a")

if(NOT EXISTS "${NKSU_LIBBOOT_A}")
    message(FATAL_ERROR
        "libboot.a not found at ${NKSU_LIBBOOT_A}; run the buildLibboot Gradle task first")
endif()

function(nksu_stage_target target)
    add_custom_command(TARGET ${target} POST_BUILD
        COMMAND ${CMAKE_COMMAND} -E make_directory "${NKSU_NATIVE_STAGE_DIR}"
        COMMAND ${CMAKE_COMMAND} -E copy_if_different
            "$<TARGET_FILE:${target}>"
            "${NKSU_NATIVE_STAGE_DIR}/$<TARGET_FILE_NAME:${target}>"
        VERBATIM
    )
endfunction()

function(nksu_sign_and_stage_target target)
    add_custom_command(TARGET ${target} POST_BUILD
        COMMAND bash "${REPO_ROOT}/tools/signing/sign_binary.sh"
            "$<TARGET_FILE:${target}>" "${NKSU_DEBUG_FLAG}"
        COMMAND ${CMAKE_COMMAND} -E make_directory "${NKSU_NATIVE_STAGE_DIR}"
        COMMAND ${CMAKE_COMMAND} -E copy_if_different
            "$<TARGET_FILE:${target}>"
            "${NKSU_NATIVE_STAGE_DIR}/$<TARGET_FILE_NAME:${target}>"
        VERBATIM
    )
endfunction()

add_subdirectory(kzcall)
add_subdirectory(init)
add_subdirectory(jni)
add_subdirectory(su)
add_subdirectory(resetprop)
add_subdirectory(ncore)
