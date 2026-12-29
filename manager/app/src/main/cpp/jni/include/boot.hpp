// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <optional>
#include <string>

namespace nekosu::jni
{

// Returns std::nullopt on success, or the error message reported by the patcher.
std::optional<std::string> patch_init_boot(const char *image_path, const char *module_path,
					   const char *init_path, const char *output_path);

} // namespace nekosu::jni
