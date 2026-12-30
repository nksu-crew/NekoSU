# SPDX-License-Identifier: GPL-3.0-or-later
add_library(boot STATIC
    src/init_boot.cpp
    ../third_party/lz4/lz4.c
)
set_target_properties(boot PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_include_directories(boot PRIVATE
    include
    ../third_party/lz4
    "${REPO_ROOT}/manager/app/src/main/cpp/third_party/lzmasdk"
)
target_compile_features(boot PRIVATE cxx_std_20)
target_compile_options(boot PRIVATE -Wall -Wextra "$<$<COMPILE_LANGUAGE:CXX>:-fno-exceptions;-fno-rtti>")
target_link_libraries(boot PRIVATE ncore_lzma z)

add_library(neko SHARED
    src/boot.cpp
    src/jni_util.cpp
    src/neko_jni.cpp
    src/process.cpp
    src/root_file.cpp
)
target_include_directories(neko PRIVATE
    include
    "${REPO_ROOT}"
    "${CMAKE_CURRENT_SOURCE_DIR}/../third_party"
)
target_compile_features(neko PRIVATE cxx_std_20)
target_compile_options(neko PRIVATE
    -Wall
    -Wextra
    -Wno-unused-parameter
    -fvisibility=hidden
    -fno-exceptions
    -fno-rtti
)
target_link_options(neko PRIVATE -Wl,--exclude-libs,ALL -Wl,-s)
target_link_libraries(neko PRIVATE boot kzcall log z)
nksu_stage_target(neko)
