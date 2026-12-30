// SPDX-License-Identifier: GPL-3.0-or-later
#include "defs.hpp"
#include "install_transaction.hpp"
#include "module_internal.hpp"
#include <cassert>
#include <fstream>

namespace fs = std::filesystem;
void nc_log_info(const char *, ...) {}
void nc_log_warn(const char *, ...) {}
static int errors;
void nc_log_error(const char *, ...) { ++errors; }

int main() {
    // run.sh supplies a private, rewritten defs.hpp.
    assert(fs::path(nc::kAdbDir).parent_path() == fs::current_path());
    const fs::path live = fs::path(nc::kModuleDir) / "demo";
    const fs::path staged = fs::path(nc::kModuleUpdateDir) / "demo";
    fs::create_directories(live);
    fs::create_directories(staged);
    std::ofstream(live / "old");
    std::ofstream(live / "module.prop") << "id=demo\n";
    std::ofstream(live / "disable");
    std::ofstream(staged / "module.prop") << "id = demo\n";
    nc::handle_updated_modules();
    assert(fs::exists(live / "old") && fs::exists(staged));

    std::ofstream(live / "update");
    try {
        nc::InstallTransaction tx(".");
        fs::create_directory(tx.root() / "new");
        tx.publish(tx.root() / "new", staged);
        tx.publish(tx.root() / "missing", live / "update");
        assert(false);
    } catch (const fs::filesystem_error &) {}
    assert(fs::exists(live / "update") && fs::exists(staged / "module.prop"));

    // Invalid entries must be reported without stopping the update pass.
    const auto invalid = staged.parent_path() / ".tmp";
    fs::create_directory(invalid);
    std::ofstream(staged / "update");
    nc::handle_updated_modules();
    assert(errors == 1);
    fs::remove(invalid);
    assert(!fs::exists(live / "update"));
    assert(!fs::exists(staged) && !fs::exists(live / "old"));
    assert(fs::exists(live / "disable") && fs::exists(live / "module.prop"));
    try {
        nc::hot_install::swap("demo");
        assert(false);
    } catch (const std::runtime_error &) {}
    assert(fs::exists(live / "module.prop") && fs::exists(live / "disable"));

    // Recreate the state after exchange but before moving the old tree to trash.
    const auto old = fs::directory_iterator(nc::kHotInstallTrashDir)->path();
    assert(fs::exists(old / "old") && fs::exists(old / "update"));
    fs::rename(old, staged);
    nc::handle_updated_modules();
    assert(!fs::exists(live / "old") && fs::exists(staged / "old"));

    // A module may disable itself during installation.
    fs::remove_all(staged);
    fs::create_directory(staged);
    std::ofstream(staged / "module.prop") << "id=demo\n";
    std::ofstream(staged / "disable");
    fs::remove(live / "disable");
    std::ofstream(live / "update");
    nc::handle_updated_modules();
    assert(fs::exists(live / "disable") && !fs::exists(staged));

    // First hot install has no live directory to exchange.
    fs::create_directory(staged.parent_path() / "fresh");
    nc::hot_install::swap("fresh");
    assert(fs::is_directory(live.parent_path() / "fresh"));
    assert(errors == 1);
}
