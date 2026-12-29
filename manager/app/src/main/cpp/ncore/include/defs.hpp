// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <chrono>
#include <string>

namespace nc {

inline constexpr auto kBootStageTimeout = std::chrono::seconds(35);
inline constexpr auto kHotInstallScriptTimeout = std::chrono::seconds(30);
inline constexpr auto kEmulatedSoftRebootTimeout = std::chrono::seconds(5);
inline constexpr auto kSoftRebootStopTimeout = std::chrono::seconds(10);
inline constexpr auto kSoftRebootBootTimeout = std::chrono::seconds(120);
inline constexpr const char *kBootlogTimeout = "30s";

inline constexpr const char *kAdbDir = "/data/adb/";
inline constexpr const char *kWorkingDir = "/data/adb/nksu/";
inline constexpr const char *kBinaryDir = "/data/adb/nksu/bin/";
inline constexpr const char *kLogDir = "/data/adb/nksu/log/";

inline constexpr const char *kDaemonPath = "/data/adb/ncore";
inline constexpr const char *kSuPath = "/data/adb/su";
inline constexpr const char *kResetpropPath = "/data/adb/nksu/bin/resetprop";
inline constexpr const char *kToyboxPath = "/data/adb/nksu/bin/toybox";
inline constexpr const char *kSystemToyboxPath = "/system/bin/toybox";
inline constexpr const char *kSystemShellPath = "/system/bin/sh";
inline constexpr const char *kDaemonLinkPath = "/data/adb/nksu/bin/ncore";

inline constexpr const char *kModuleDir = "/data/adb/modules/";
inline constexpr const char *kModuleUpdateDir = "/data/adb/modules_update/";
inline constexpr const char *kMetamoduleDir = "/data/adb/metamodule/";
inline constexpr const char *kHotInstallTrashDir = "/data/adb/nksu/hot_install_trash/";

inline constexpr const char *kPreinitDirVold = "/metadata/vold/nksu/";
inline constexpr const char *kPreinitDirWatchdog = "/metadata/watchdog/nksu/";
inline constexpr const char *kPreinitDirDefault = "/metadata/nksu/";
inline constexpr const char *kModuleCgroupPath = "/sys/fs/cgroup/nksu";

inline constexpr const char *kMetadataFileCon = "u:object_r:metadata_file:s0";
inline constexpr const char *kVoldMetadataFileCon = "u:object_r:vold_metadata_file:s0";
inline constexpr const char *kPreinitSubdir = "preinit";
inline constexpr const char *kModulesRcFile = "modules.rc";
inline constexpr const char *kModulesRcTmpFile = ".modules.rc.tmp";
inline constexpr const char *kPreinitManifestFile = ".manifest";
inline constexpr const char *kPreinitBootcountFile = ".preinit_bootcount";
inline constexpr const char *kPreinitStatusPath = "/data/adb/nksu/preinit_status";

inline constexpr const char *kModuleWebDir = "webroot";
inline constexpr const char *kModuleActionSh = "action.sh";
inline constexpr const char *kDisableFileName = "disable";
inline constexpr const char *kUpdateFileName = "update";
inline constexpr const char *kRemoveFileName = "remove";
inline constexpr const char *kModuleInitRcDir = "initrc";
inline constexpr const char *kModulePreinitDir = "preinit";
inline constexpr const char *kPreinitConf = "preinit.conf";

inline constexpr const char *kHotInstallMarker = ".ksu_hot_install";

inline constexpr const char *kModuleConfigDir = "/data/adb/nksu/module_configs/";
inline constexpr const char *kPersistConfigName = "persist.config";
inline constexpr const char *kTempConfigName = "tmp.config";

inline constexpr const char *kMetamoduleMountScript = "metamount.sh";
inline constexpr const char *kMetamoduleMetaInstallScript = "metainstall.sh";
inline constexpr const char *kMetamoduleMetaUninstallScript = "metauninstall.sh";

inline constexpr const char *kAntibrickPath = "/data/adb/nksu/antibrick";
inline constexpr int kKernelSuUapiVersion = 5;

const char *version_name();
int version_code();
const char *manager_cert_hash();
const char *full_version();

} // namespace nc
