# SPDX-License-Identifier: GPL-3.0-or-later
add_executable(resetprop src/main.cpp)
target_include_directories(resetprop PRIVATE "${REPO_ROOT}")
target_compile_features(resetprop PRIVATE cxx_std_20)
target_compile_options(resetprop PRIVATE -Wall -Wextra -Werror -fPIE -fno-exceptions -fno-rtti)
set_target_properties(resetprop PROPERTIES
    OUTPUT_NAME resetprop
    PREFIX lib
    SUFFIX .so
    POSITION_INDEPENDENT_CODE ON
)
target_link_options(resetprop PRIVATE -pie -Wl,-s)
nksu_sign_and_stage_target(resetprop)
