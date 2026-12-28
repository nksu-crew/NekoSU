# SPDX-License-Identifier: GPL-3.0-or-later
add_library(boot STATIC IMPORTED)
set_target_properties(boot PROPERTIES IMPORTED_LOCATION "${NKSU_LIBBOOT_A}")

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
    "${REPO_ROOT}/manager/boot/include"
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
target_link_libraries(neko PRIVATE boot kzcall log)
nksu_stage_target(neko)
