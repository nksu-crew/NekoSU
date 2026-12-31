// SPDX-License-Identifier: GPL-3.0-or-later
#include "boot.hpp"
#include "defs.hpp"
#include "init_boot.hpp"
#include "log.hpp"
#include "module.hpp"
#include "resetprop.hpp"
#include "selinux.hpp"
#include "system_utils.hpp"
#include "util.hpp"

#include "cli11/CLI11.hpp"

#include <cstdio>
#include <cstring>
#include <exception>
#include <iostream>
#include <optional>
#include <string>
#include <vector>

int main(int argc, char **argv) {
    try {
        std::string arg0 = argc > 0 && argv[0] ? argv[0] : "";
        if (nc::ends_with(arg0, "resetprop")) {
            std::vector<std::string> args;
            for (int i = 0; i < argc; i++)
                args.emplace_back(argv[i] ? argv[i] : "");
            nc::resetprop_main(args);
        }

        CLI::App app{"NekoSU ncore " + std::string(nc::full_version())};
        app.require_subcommand(1);
        app.set_version_flag("--version,-V", "ncore " + std::string(nc::full_version()));
        app.set_help_flag("-h,--help", "Show this help message");

        // module
        auto *module = app.add_subcommand("module", "Manage KernelSU modules");
        module->require_subcommand(1);

        std::string module_zip, module_undo_id, module_uninstall_id;
        std::string module_enable_id, module_disable_id, module_action_id;
        bool module_list_json = false;

        auto *module_install = module->add_subcommand("install", "Install module <ZIP>");
        module_install->add_option("zip", module_zip, "Module ZIP path")->required();

        auto *module_undo = module->add_subcommand("undo-uninstall", "Undo module uninstall mark <id>");
        module_undo->add_option("id", module_undo_id, "Module ID")->required();

        auto *module_uninstall = module->add_subcommand("uninstall", "Uninstall module <id>");
        module_uninstall->add_option("id", module_uninstall_id, "Module ID")->required();

        auto *module_enable = module->add_subcommand("enable", "Enable module <id>");
        module_enable->add_option("id", module_enable_id, "Module ID")->required();

        auto *module_disable = module->add_subcommand("disable", "Disable module <id>");
        module_disable->add_option("id", module_disable_id, "Module ID")->required();

        auto *module_action = module->add_subcommand("action", "Run action for module <id>");
        module_action->add_option("id", module_action_id, "Module ID")->required();

        auto *module_list = module->add_subcommand("list", "List all modules as JSON");
        module_list->add_flag("--json", module_list_json, "Output JSON");

        // sepolicy
        auto *sepolicy = app.add_subcommand("sepolicy", "SELinux policy patch tool");
        sepolicy->require_subcommand(1);

        std::string sepolicy_patch_rule, sepolicy_apply_file;
        std::string sepolicy_check_rule;

        auto *sepolicy_patch = sepolicy->add_subcommand("patch", "Patch the live kernel policy with a rule");
        sepolicy_patch->add_option("sepolicy", sepolicy_patch_rule, "Policy rule")->required();

        auto *sepolicy_apply = sepolicy->add_subcommand("apply", "Apply rules from a file");
        sepolicy_apply->add_option("file", sepolicy_apply_file, "Policy file")->required();

        auto *sepolicy_check = sepolicy->add_subcommand("check", "Check whether a rule is valid/supported without applying it");
        sepolicy_check->add_option("sepolicy", sepolicy_check_rule, "Policy rule or file")->required();

        // boot / install commands
        auto *cmd_post_fs_data = app.add_subcommand("post-fs-data", "Trigger post-fs-data event");
        auto *cmd_services = app.add_subcommand("services", "Trigger service event");
        auto *cmd_boot_completed = app.add_subcommand("boot-completed", "Trigger boot-complete event");
        auto *cmd_soft_reboot = app.add_subcommand("soft-reboot", "Emulate a userspace soft reboot");
        auto *cmd_install = app.add_subcommand("install", "Install the ncore userspace component");

        auto *init_boot = app.add_subcommand("init-boot", "Patch init_boot images");
        init_boot->require_subcommand(1);

        std::string init_boot_image, init_boot_module, init_boot_init, init_boot_output;

        auto *init_boot_patch = init_boot->add_subcommand("patch", "Patch an init_boot image");
        init_boot_patch->add_option("image", init_boot_image, "Source init_boot image")->required();
        init_boot_patch->add_option("module", init_boot_module, "Kernel module (.ko)")->required();
        init_boot_patch->add_option("init", init_boot_init, "Replacement init wrapper")->required();
        init_boot_patch->add_option("output", init_boot_output, "Output image path")->required();

        // resetprop: pass every argument through untouched
        auto *resetprop = app.add_subcommand("resetprop", "Resetprop - Magisk-compatible system property tool");
        resetprop->set_help_flag("");
        resetprop->allow_extras();
        resetprop->prefix_command();

        try {
            app.parse(argc, argv);
        } catch (const CLI::ParseError &e) {
            return app.exit(e);
        }

        if (app.got_subcommand(resetprop)) {
            std::vector<std::string> args = {"resetprop"};
            auto remaining = resetprop->remaining();
            args.insert(args.end(), remaining.begin(), remaining.end());
            nc::resetprop_main(args);
        }

        if (app.got_subcommand(module)) {
            nc::switch_mnt_ns(1);
            if (module->got_subcommand(module_install)) {
                nc::install_module(module_zip);
            } else if (module->got_subcommand(module_undo)) {
                nc::undo_uninstall_module(module_undo_id);
            } else if (module->got_subcommand(module_uninstall)) {
                nc::uninstall_module(module_uninstall_id);
            } else if (module->got_subcommand(module_enable)) {
                nc::enable_module(module_enable_id);
            } else if (module->got_subcommand(module_disable)) {
                nc::disable_module(module_disable_id);
            } else if (module->got_subcommand(module_action)) {
                nc::run_action(module_action_id);
            } else if (module->got_subcommand(module_list)) {
                nc::list_modules();
            }
        } else if (app.got_subcommand(sepolicy)) {
            if (sepolicy->got_subcommand(sepolicy_patch)) {
                nc::sepolicy_live_patch(sepolicy_patch_rule);
            } else if (sepolicy->got_subcommand(sepolicy_apply)) {
                nc::sepolicy_apply_file(sepolicy_apply_file);
            } else if (sepolicy->got_subcommand(sepolicy_check)) {
                nc::sepolicy_check_rule(sepolicy_check_rule);
            }
        } else if (app.got_subcommand(init_boot)) {
            if (init_boot->got_subcommand(init_boot_patch)) {
                nc::patch_init_boot(init_boot_image, init_boot_module, init_boot_init,
                                    init_boot_output);
            }
        } else if (app.got_subcommand(cmd_post_fs_data)) {
            nc::on_post_fs_data();
        } else if (app.got_subcommand(cmd_services)) {
            nc::on_services();
        } else if (app.got_subcommand(cmd_boot_completed)) {
            nc::on_boot_completed();
        } else if (app.got_subcommand(cmd_soft_reboot)) {
            nc::soft_reboot();
        } else if (app.got_subcommand(cmd_install)) {
            nc::install();
        }
        return 0;
    } catch (const std::exception &e) {
        LOGE("Error: %s", e.what());
        fprintf(stderr, "Error: %s\n", e.what());
        return 1;
    } catch (...) {
        LOGE("Error: unknown exception");
        fprintf(stderr, "Error: unknown exception\n");
        return 1;
    }
}
