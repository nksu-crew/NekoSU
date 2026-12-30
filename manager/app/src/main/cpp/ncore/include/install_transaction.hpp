// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include "log.hpp"

#include <cerrno>
#include <cstdlib>
#include <filesystem>
#include <stdexcept>
#include <system_error>
#include <utility>
#include <vector>

namespace nc {

// Work outside both module trees. Keep replaced paths until every publish succeeds.
class InstallTransaction {
    using Path = std::filesystem::path;
    Path root_;
    std::vector<std::pair<Path, Path>> moves_;

    void move(const Path &from, const Path &to) {
        moves_.emplace_back(from, to);
        std::error_code ec;
        std::filesystem::rename(from, to, ec);
        if (ec) {
            moves_.pop_back();
            throw std::filesystem::filesystem_error("module rename", from, to, ec);
        }
    }

public:
    explicit InstallTransaction(const Path &base) {
        auto pattern = (base / ".install-XXXXXX").string();
        if (!::mkdtemp(pattern.data()))
            throw std::system_error(errno, std::generic_category(), "create install directory");
        root_ = pattern;
    }
    InstallTransaction(const InstallTransaction &) = delete;
    InstallTransaction &operator=(const InstallTransaction &) = delete;

    const Path &root() const { return root_; }

    void stash(const Path &path) {
        if (std::filesystem::exists(std::filesystem::symlink_status(path)))
            move(path, root_ / ("backup-" + std::to_string(moves_.size())));
    }

    void publish(const Path &from, const Path &to) {
        stash(to);
        move(from, to);
    }

    void commit() { moves_.clear(); }

    ~InstallTransaction() {
        std::error_code ec;
        for (auto it = moves_.rbegin(); it != moves_.rend(); ++it) {
            std::filesystem::rename(it->second, it->first, ec);
            if (ec) {
                LOGE("Rollback failed for %s: %s. Preserving %s", it->first.c_str(),
                     ec.message().c_str(), root_.c_str());
                return;
            }
        }
        std::filesystem::remove_all(root_, ec);
        if (ec)
            LOGW("Failed to clean %s: %s", root_.c_str(), ec.message().c_str());
    }
};

} // namespace nc
