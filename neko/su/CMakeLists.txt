# SPDX-License-Identifier: GPL-3.0-or-later
cmake_minimum_required(VERSION 3.22)
project(nksu_su CXX)

add_executable(su src/main.cpp src/pty.cpp)
target_compile_features(su PRIVATE cxx_std_17)
target_compile_options(su PRIVATE -Wall -Wextra -Werror -fPIE)
target_link_options(su PRIVATE -pie)
target_link_libraries(su PRIVATE log)

# Release executable is stripped by default; only the Debug configuration keeps symbols.
target_link_options(su PRIVATE
    "$<$<CONFIG:Release>:-Wl,-s>"
    "$<$<CONFIG:MinSizeRel>:-Wl,-s>"
)
