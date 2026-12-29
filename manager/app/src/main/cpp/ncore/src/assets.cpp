// SPDX-License-Identifier: GPL-3.0-or-later
#include "assets.hpp"

#include "defs.hpp"
#include "util.hpp"

#include <unistd.h>

#include <filesystem>
#include <stdexcept>
#include <string>

namespace nc {

void ensure_toybox_link() {
    if (::access(kSystemToyboxPath, X_OK) != 0)
        throw std::runtime_error(std::string("system toybox is unavailable: ") +
                                 kSystemToyboxPath);

    ensure_dir_exists(kBinaryDir);
    std::error_code ec;
    const auto status = std::filesystem::symlink_status(kToyboxPath, ec);
    if (ec && ec != std::errc::no_such_file_or_directory)
        throw std::runtime_error("cannot inspect toybox link: " + ec.message());

    if (!ec && std::filesystem::is_symlink(status)) {
        const auto target = std::filesystem::read_symlink(kToyboxPath, ec);
        if (ec)
            throw std::runtime_error("cannot read toybox link: " + ec.message());
        if (target == kSystemToyboxPath)
            return;
    }

    if (!ec && status.type() != std::filesystem::file_type::not_found) {
        std::filesystem::remove(kToyboxPath, ec);
        if (ec)
            throw std::runtime_error("cannot replace stale toybox link: " + ec.message());
    }

    ec.clear();
    std::filesystem::create_symlink(kSystemToyboxPath, kToyboxPath, ec);
    if (ec)
        throw std::runtime_error("cannot link system toybox: " + ec.message());
}

} // namespace nc
