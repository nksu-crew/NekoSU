// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

namespace nc {

extern "C" {
extern const char kAssetInstaller[];
extern const char kAssetBanner[];
}

void ensure_toybox_link();

} // namespace nc
