# SPDX-License-Identifier: GPL-3.0-or-later
add_library(neko SHARED
    src/neko_jni.cpp
    src/process.cpp
    src/root_file.cpp
)
target_include_directories(neko PRIVATE
    include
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
nksu_stage_target(neko)
