# SPDX-License-Identifier: GPL-3.0-or-later
set(THIRD_PARTY "${CMAKE_CURRENT_SOURCE_DIR}/../third_party")

add_library(ncore_miniz STATIC "${THIRD_PARTY}/miniz/miniz.c")
target_include_directories(ncore_miniz PUBLIC "${THIRD_PARTY}")
target_compile_definitions(ncore_miniz PRIVATE MINIZ_NO_ZLIB_COMPATIBLE_NAMES)

add_library(ncore_infback9 STATIC
    "${THIRD_PARTY}/infback9/infback9.c"
    "${THIRD_PARTY}/infback9/inftree9.c"
    "${THIRD_PARTY}/infback9/zutil.c"
)
target_include_directories(ncore_infback9 PUBLIC "${THIRD_PARTY}")

add_library(ncore_zstd STATIC
    "${THIRD_PARTY}/zstd/lib/common/debug.c"
    "${THIRD_PARTY}/zstd/lib/common/entropy_common.c"
    "${THIRD_PARTY}/zstd/lib/common/error_private.c"
    "${THIRD_PARTY}/zstd/lib/common/fse_decompress.c"
    "${THIRD_PARTY}/zstd/lib/common/pool.c"
    "${THIRD_PARTY}/zstd/lib/common/threading.c"
    "${THIRD_PARTY}/zstd/lib/common/xxhash.c"
    "${THIRD_PARTY}/zstd/lib/common/zstd_common.c"
    "${THIRD_PARTY}/zstd/lib/decompress/huf_decompress.c"
    "${THIRD_PARTY}/zstd/lib/decompress/zstd_ddict.c"
    "${THIRD_PARTY}/zstd/lib/decompress/zstd_decompress.c"
    "${THIRD_PARTY}/zstd/lib/decompress/zstd_decompress_block.c"
)
target_include_directories(ncore_zstd PUBLIC "${THIRD_PARTY}/zstd/lib")

add_library(ncore_lzma STATIC
    "${THIRD_PARTY}/lzmasdk/7zCrc.c"
    "${THIRD_PARTY}/lzmasdk/7zCrcOpt.c"
    "${THIRD_PARTY}/lzmasdk/Alloc.c"
    "${THIRD_PARTY}/lzmasdk/Bra.c"
    "${THIRD_PARTY}/lzmasdk/Bra86.c"
    "${THIRD_PARTY}/lzmasdk/CpuArch.c"
    "${THIRD_PARTY}/lzmasdk/Delta.c"
    "${THIRD_PARTY}/lzmasdk/Lzma2Dec.c"
    "${THIRD_PARTY}/lzmasdk/LzmaDec.c"
    "${THIRD_PARTY}/lzmasdk/Sha256.c"
    "${THIRD_PARTY}/lzmasdk/Sha256Opt.c"
    "${THIRD_PARTY}/lzmasdk/Xz.c"
    "${THIRD_PARTY}/lzmasdk/XzCrc64.c"
    "${THIRD_PARTY}/lzmasdk/XzCrc64Opt.c"
    "${THIRD_PARTY}/lzmasdk/XzDec.c"
)
target_include_directories(ncore_lzma PUBLIC "${THIRD_PARTY}")
target_compile_definitions(ncore_lzma PRIVATE Z7_ST)
set_target_properties(ncore_lzma PROPERTIES POSITION_INDEPENDENT_CODE ON)

find_package(Git QUIET)
set(NKSU_GIT_COMMIT_COUNT "0")
set(NKSU_GIT_DESCRIBE "")
if(GIT_FOUND)
    execute_process(
        COMMAND "${GIT_EXECUTABLE}" -C "${REPO_ROOT}" rev-list --count HEAD
        OUTPUT_VARIABLE NKSU_GIT_COMMIT_COUNT
        OUTPUT_STRIP_TRAILING_WHITESPACE
        RESULT_VARIABLE NKSU_GIT_COUNT_RESULT
        ERROR_QUIET
    )
    execute_process(
        COMMAND "${GIT_EXECUTABLE}" -C "${REPO_ROOT}" describe --tags --always
        OUTPUT_VARIABLE NKSU_GIT_DESCRIBE
        OUTPUT_STRIP_TRAILING_WHITESPACE
        RESULT_VARIABLE NKSU_GIT_DESCRIBE_RESULT
        ERROR_QUIET
    )
endif()

if(NKSU_GIT_COUNT_RESULT EQUAL 0 AND NKSU_GIT_DESCRIBE_RESULT EQUAL 0)
    math(EXPR NKSU_VERSION_CODE "30000 + ${NKSU_GIT_COMMIT_COUNT}")
    string(REGEX REPLACE "^v" "" NKSU_VERSION_NAME "${NKSU_GIT_DESCRIBE}")
else()
    set(NKSU_VERSION_CODE 0)
    set(NKSU_VERSION_NAME "0.0.0")
endif()
string(REPLACE "\\" "\\\\" NKSU_MANAGER_CERTHASH_ESCAPED "${NKSU_MANAGER_CERTHASH}")
string(REPLACE "\"" "\\\"" NKSU_MANAGER_CERTHASH_ESCAPED "${NKSU_MANAGER_CERTHASH_ESCAPED}")
string(REPLACE "\\" "\\\\" NKSU_VERSION_NAME_ESCAPED "${NKSU_VERSION_NAME}")
string(REPLACE "\"" "\\\"" NKSU_VERSION_NAME_ESCAPED "${NKSU_VERSION_NAME_ESCAPED}")

file(MAKE_DIRECTORY "${CMAKE_CURRENT_BINARY_DIR}/generated")
file(READ "${CMAKE_CURRENT_SOURCE_DIR}/ncore_version.cpp.in" NKSU_VERSION_TEMPLATE)
string(REPLACE "@NKSU_VERSION_NAME@" "${NKSU_VERSION_NAME_ESCAPED}" NKSU_VERSION_TEMPLATE "${NKSU_VERSION_TEMPLATE}")
string(REPLACE "@NKSU_VERSION_CODE@" "${NKSU_VERSION_CODE}" NKSU_VERSION_TEMPLATE "${NKSU_VERSION_TEMPLATE}")
string(REPLACE "@NKSU_MANAGER_CERTHASH@" "${NKSU_MANAGER_CERTHASH_ESCAPED}" NKSU_VERSION_TEMPLATE "${NKSU_VERSION_TEMPLATE}")
file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/generated/ncore_version.cpp" "${NKSU_VERSION_TEMPLATE}")

add_executable(ncore
    src/assets.cpp
    src/boot.cpp
    src/hot_install.cpp
    src/log.cpp
    src/main.cpp
    src/manager.cpp
    src/metamodule.cpp
    src/module.cpp
    src/module_config.cpp
    src/preinit.cpp
    src/resetprop.cpp
    src/selinux.cpp
    src/soft_reboot.cpp
    src/system_utils.cpp
    src/util.cpp
    "${CMAKE_CURRENT_BINARY_DIR}/generated/ncore_version.cpp"
    assets/embedded_assets.S
)
target_include_directories(ncore PRIVATE
    include
    "${REPO_ROOT}"
    "${REPO_ROOT}/manager/app/src/main/cpp/kzcall/include"
    "${THIRD_PARTY}"
    "${THIRD_PARTY}/zstd/lib"
    "${CMAKE_CURRENT_BINARY_DIR}/generated"
)
target_compile_features(ncore PRIVATE cxx_std_20)
target_compile_definitions(ncore PRIVATE
    CLI11_HAS_CODECVT=0
    MINIZ_NO_ZLIB_COMPATIBLE_NAMES
    Z7_ST
)
target_compile_options(ncore PRIVATE
    -Wall
    -Wextra
    -fPIE
    -fexceptions
)
set_target_properties(ncore PROPERTIES
    OUTPUT_NAME ncore
    PREFIX lib
    SUFFIX .so
    POSITION_INDEPENDENT_CODE ON
)
target_link_options(ncore PRIVATE -Wl,--exclude-libs,ALL -Wl,-s)
target_link_libraries(ncore PRIVATE
    kzcall
    ncore_miniz
    ncore_infback9
    ncore_zstd
    ncore_lzma
    log
    z
)
nksu_sign_and_stage_target(ncore)
