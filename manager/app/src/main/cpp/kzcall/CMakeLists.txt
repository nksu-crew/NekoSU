# SPDX-License-Identifier: GPL-3.0-or-later
add_library(kzcall STATIC src/kzcall.cpp)
target_include_directories(kzcall PUBLIC "${CMAKE_CURRENT_SOURCE_DIR}/include" "${REPO_ROOT}")
target_compile_features(kzcall PUBLIC cxx_std_20)
target_compile_options(kzcall PRIVATE -Wall -Wextra -fPIC -fno-exceptions -fno-rtti)
