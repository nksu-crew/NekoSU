#!/system/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
set -eu
cd "$(dirname "$0")/.."
src=$PWD
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
sed "s|/data/adb/|$PWD/|g" "$src/include/defs.hpp" > defs.hpp
clang++ -std=c++20 -Wall -Wextra -ffunction-sections -fdata-sections -Wl,--gc-sections \
  -I. -I"$src/include" -I"$src/../kzcall/include" -I"$src/../third_party" -I"$src/../../../../../.." \
  -DMINIZ_NO_ZLIB_COMPATIBLE_NAMES -DZ7_ST "$src/tests/module_update.cpp" \
  "$src/src/module.cpp" "$src/src/hot_install.cpp" "$src/src/util.cpp" -o module_update
./module_update
echo "Module update tests passed"

export BOOTMODE=true KSU_MODULE=demo
export NKSU_INSTALL_ROOT="$PWD/staging"
export TMPDIR="$NKSU_INSTALL_ROOT/tmp"
mod="$NKSU_INSTALL_ROOT/modules_update/demo"
mkdir -p "$TMPDIR" "$mod"
printf 'id = demo\nname=Demo\nauthor=Test\n' > "$mod/module.prop"
run_installer() (
    set +eu
    . "$src/assets/installer.sh"
    mount_partitions() { :; }
    api_level_arch_detect() { :; }
    chcon() { :; }
    set_perm() { test "${FAIL_PERM:-0}" = 0; }
    if [ "${FAIL_FIND:-0}" = 1 ]; then
        find() { printf '%s\n' "$1"; return 1; }
    fi
    handle_partition() { :; }
    install_module
)
if FAIL_PERM=1 run_installer; then exit 1; fi
if FAIL_FIND=1 run_installer; then exit 1; fi
echo 'false' > "$mod/customize.sh"
if run_installer; then exit 1; fi
if KSU_MODULE='' run_installer; then exit 1; fi
echo 'test "$MODID" = demo' > "$mod/customize.sh"
run_installer
test -f "$mod/module.prop"
test ! -e "$mod/customize.sh"
printf 'SKIPUNZIP=1\ncp "$TMPDIR/module.prop" "$MODPATH/"\n' > "$mod/customize.sh"
touch "$mod/unused"
run_installer
test ! -e "$mod/unused"
test -f "$mod/module.prop"
mv "$TMPDIR/source" "$TMPDIR/previous"
mkdir "$mod/common"
touch "$mod/common/service.sh"
printf '%s\n' '
LATESTARTSERVICE=true
print_modname() { :; }
on_install() { touch "$MODPATH/installed"; }
set_permissions() { :; }
' > "$mod/install.sh"
run_installer
test -f "$mod/service.sh"
test -f "$mod/installed"
echo "Installer tests passed"
