// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <string>

namespace nc {

// Patch an init_boot v3/v4 image: install init_path as /init (preserving the
// original as /init.real), module_path as /nksu.ko, and mark /nksu.preinit.
// Supports raw, gzip, XZ, LZ4 and LZMA ramdisks; throws std::runtime_error on
// failure.
void patch_init_boot(const std::string &image_path, const std::string &module_path,
                     const std::string &init_path, const std::string &output_path);

} // namespace nc
