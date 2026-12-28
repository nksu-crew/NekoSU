# SPDX-License-Identifier: GPL-3.0-or-later
add_executable(init
    src/main.cpp
    src/perinit.cpp
    src/klog.cpp
    src/utils.cpp
)
target_include_directories(init PRIVATE include)
target_compile_features(init PRIVATE cxx_std_17)
target_compile_options(init PRIVATE -fno-exceptions -fno-rtti)
set_target_properties(init PROPERTIES
    OUTPUT_NAME init
    PREFIX lib
    SUFFIX .so
    POSITION_INDEPENDENT_CODE ON
)
target_link_options(init PRIVATE -static -s)
nksu_stage_target(init)
