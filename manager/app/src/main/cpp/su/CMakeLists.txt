# SPDX-License-Identifier: GPL-3.0-or-later
add_executable(su src/main.cpp src/pty.cpp)
target_compile_features(su PRIVATE cxx_std_17)
target_compile_options(su PRIVATE -Wall -Wextra -Werror -fPIE)
set_target_properties(su PROPERTIES
    OUTPUT_NAME su
    PREFIX lib
    SUFFIX .so
    POSITION_INDEPENDENT_CODE ON
)
target_link_options(su PRIVATE -pie -Wl,-s)
nksu_sign_and_stage_target(su)
