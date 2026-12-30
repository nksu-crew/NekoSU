#!/system/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
############################################
# NekoSU installer script
# mostly from module_installer.sh
# and util_functions.sh in Magisk
############################################

umask 022

# customize.sh may set MODULE_HOT_INSTALL_REQUEST=true to skip the reboot
export KSU_HAS_HOT_INSTALL=true

ui_print() {
  if $BOOTMODE; then
    echo "$1"
  else
    echo -e "ui_print $1\nui_print" >> /proc/self/fd/$OUTFD
  fi
}

toupper() {
  echo "$@" | tr '[:lower:]' '[:upper:]'
}

grep_cmdline() {
  local REGEX="s/^$1=//p"
  { echo $(cat /proc/cmdline)$(sed -e 's/[^"]//g' -e 's/""//g' /proc/cmdline) | xargs -n 1; \
    sed -e 's/ = /=/g' -e 's/, /,/g' -e 's/"//g' /proc/bootconfig; \
  } 2>/dev/null | sed -n "$REGEX"
}

grep_prop() {
  local REGEX="s/$1=//p"
  shift
  local FILES=$@
  [ -z "$FILES" ] && FILES='/system/build.prop'
  cat $FILES 2>/dev/null | dos2unix | sed -n "$REGEX" | head -n 1 | xargs
}

grep_get_prop() {
  local result=$(grep_prop $@)
  if [ -z "$result" ]; then
    # Fallback to getprop
    getprop "$1"
  else
    echo $result
  fi
}

is_mounted() {
  grep -q " $(readlink -f $1) " /proc/mounts 2>/dev/null
  return $?
}

abort() {
  ui_print "$1"
  $BOOTMODE || recovery_cleanup
  # ncore owns the staging tree and cleans it on every exit.
  exit 1
}

print_title() {
  local len line1len line2len bar
  line1len=$(echo -n $1 | wc -c)
  line2len=$(echo -n $2 | wc -c)
  len=$line2len
  [ $line1len -gt $line2len ] && len=$line1len
  len=$((len + 2))
  bar=$(printf "%${len}s" | tr ' ' '*')
  ui_print "$bar"
  ui_print " $1 "
  [ "$2" ] && ui_print " $2 "
  ui_print "$bar"
}

check_sepolicy() {
    /data/adb/ncore sepolicy check "$1"
    return $?
}

######################
# Environment Related
######################

setup_flashable() {
  ensure_bb
  $BOOTMODE && return
  if [ -z $OUTFD ] || readlink /proc/$$/fd/$OUTFD | grep -q /tmp; then
    # We will have to manually find out OUTFD
    for FD in `ls /proc/$$/fd`; do
      if readlink /proc/$$/fd/$FD | grep -q pipe; then
        if ps | grep -v grep | grep -qE " 3 $FD |status_fd=$FD"; then
          OUTFD=$FD
          break
        fi
      fi
    done
  fi
  recovery_actions
}

ensure_bb() {
  :
}

recovery_actions() {
  :
}

recovery_cleanup() {
  :
}

#######################
# Installation Related
#######################

# find_block [partname...]
find_block() {
  local BLOCK DEV DEVICE DEVNAME PARTNAME UEVENT
  for BLOCK in "$@"; do
    DEVICE=`find /dev/block \( -type b -o -type c -o -type l \) -iname $BLOCK | head -n 1` 2>/dev/null
    if [ ! -z $DEVICE ]; then
      readlink -f $DEVICE
      return 0
    fi
  done
  # Fallback by parsing sysfs uevents
  for UEVENT in /sys/dev/block/*/uevent; do
    DEVNAME=`grep_prop DEVNAME $UEVENT`
    PARTNAME=`grep_prop PARTNAME $UEVENT`
    for BLOCK in "$@"; do
      if [ "$(toupper $BLOCK)" = "$(toupper $PARTNAME)" ]; then
        echo /dev/block/$DEVNAME
        return 0
      fi
    done
  done
  # Look just in /dev in case we're dealing with MTD/NAND without /dev/block devices/links
  for DEV in "$@"; do
    DEVICE=`find /dev \( -type b -o -type c -o -type l \) -maxdepth 1 -iname $DEV | head -n 1` 2>/dev/null
    if [ ! -z $DEVICE ]; then
      readlink -f $DEVICE
      return 0
    fi
  done
  return 1
}

# setup_mntpoint <mountpoint>
setup_mntpoint() {
  local POINT=$1
  [ -L $POINT ] && mv -f $POINT ${POINT}_link
  if [ ! -d $POINT ]; then
    rm -f $POINT
    mkdir -p $POINT
  fi
}

# mount_name <partname(s)> <mountpoint> <flag>
mount_name() {
  local PART=$1
  local POINT=$2
  local FLAG=$3
  setup_mntpoint $POINT
  is_mounted $POINT && return
  # First try mounting with fstab
  mount $FLAG $POINT 2>/dev/null
  if ! is_mounted $POINT; then
    local BLOCK=$(find_block $PART)
    mount $FLAG $BLOCK $POINT || return
  fi
  ui_print "- Mounting $POINT"
}

# mount_ro_ensure <partname(s)> <mountpoint>
mount_ro_ensure() {
  # We handle ro partitions only in recovery
  $BOOTMODE && return
  local PART=$1
  local POINT=$2
  mount_name "$PART" $POINT '-o ro'
  is_mounted $POINT || abort "! Cannot mount $POINT"
}

mount_partitions() {
  # Check A/B slot
  SLOT=`grep_cmdline androidboot.slot_suffix`
  if [ -z $SLOT ]; then
    SLOT=`grep_cmdline androidboot.slot`
    [ -z $SLOT ] || SLOT=_${SLOT}
  fi
  [ -z $SLOT ] || ui_print "- Current boot slot: $SLOT"

  # Mount ro partitions
  if is_mounted /system_root; then
    umount /system 2&>/dev/null
    umount /system_root 2&>/dev/null
  fi
  mount_ro_ensure "system$SLOT app$SLOT" /system
  if [ -f /system/init -o -L /system/init ]; then
    SYSTEM_ROOT=true
    setup_mntpoint /system_root
    if ! mount --move /system /system_root; then
      umount /system
      umount -l /system 2>/dev/null
      mount_ro_ensure "system$SLOT app$SLOT" /system_root
    fi
    mount -o bind /system_root/system /system
  else
    SYSTEM_ROOT=false
    grep ' / ' /proc/mounts | grep -qv 'rootfs' || grep -q ' /system_root ' /proc/mounts && SYSTEM_ROOT=true
  fi
  # /vendor is used only on some older devices for recovery AVBv1 signing so is not critical if fails
  [ -L /system/vendor ] && mount_name vendor$SLOT /vendor '-o ro'
  $SYSTEM_ROOT && ui_print "- Device is system-as-root"

  # Mount sepolicy rules dir locations in recovery (best effort)
  if ! $BOOTMODE; then
    mount_name "cache cac" /cache
    mount_name metadata /metadata
    mount_name persist /persist
  fi
}

api_level_arch_detect() {
  API=$(grep_get_prop ro.build.version.sdk)
  ABI=$(grep_get_prop ro.product.cpu.abi)
  if [ "$ABI" = "x86" ]; then
    ARCH=x86
    ABI32=x86
    IS64BIT=false
  elif [ "$ABI" = "arm64-v8a" ]; then
    ARCH=arm64
    ABI32=armeabi-v7a
    IS64BIT=true
  elif [ "$ABI" = "x86_64" ]; then
    ARCH=x64
    ABI32=x86
    IS64BIT=true
  elif [ "$ABI" = "riscv64" ]; then
    ARCH=riscv64
    ABI32=
    IS64BIT=true
  else
    ARCH=arm
    ABI=armeabi-v7a
    ABI32=armeabi-v7a
    IS64BIT=false
  fi
}

#################
# Module Related
#################

check_managed_features() {
  local PROP_FILE=$1
  local MANAGED_FEATURES=$(grep_prop managedFeatures "$PROP_FILE")

  [ -z "$MANAGED_FEATURES" ] && return 0

  ui_print "- Checking managed features: $MANAGED_FEATURES"

  # Split features by comma
  echo "$MANAGED_FEATURES" | tr ',' '\n' | while read -r feature; do
    # Trim whitespace
    feature=$(echo "$feature" | xargs)
    [ -z "$feature" ] && continue

    # Check feature status using ncore
    local status=$(/data/adb/ncore feature check "$feature" 2>/dev/null)

    case "$status" in
      "unsupported")
        ui_print "! WARNING: Feature '$feature' is NOT SUPPORTED by kernel"
        ui_print "!          This module may not work correctly!"
        ;;
      "managed")
        ui_print "! WARNING: Feature '$feature' is already MANAGED by another module"
        ui_print "!          Feature conflicts may occur!"
        ;;
      "supported")
        ui_print "- Feature '$feature' is supported and available"
        ;;
      *)
        ui_print "! WARNING: Unable to check feature '$feature' status"
        ;;
    esac
  done
}

set_perm() {
  chown "$2:$3" "$1" || return 1
  chmod "$4" "$1" || return 1
  chcon "${5:-u:object_r:system_file:s0}" "$1" || return 1
}

set_perm_recursive() (
  set -o pipefail
  [ -d "$1" ] || return 0
  # Do not follow module symlinks when changing permissions.
  find "$1" -type d -o -type f | while IFS= read -r file; do
    if [ -d "$file" ]; then
      set_perm "$file" "$2" "$3" "$4" "$6" || exit 1
    else
      set_perm "$file" "$2" "$3" "$5" "$6" || exit 1
    fi
  done
)

mktouch() {
  mkdir -p ${1%/*} 2>/dev/null
  [ -z $2 ] && touch $1 || echo $2 > $1
  chmod 644 $1
}

mark_replace() {
  mkdir -p "$1" && touch "$1/.replace"
}

mark_remove() {
  mkdir -p ${1%/*} 2>/dev/null
  mknod "$1" c 0 0 || return 1
  chmod 644 $1
}

request_size_check() {
  reqSizeM=`du -ms "$1" | cut -f1`
}

request_zip_size_check() {
  reqSizeM=`unzip -l "$1" | tail -n 1 | awk '{ print int(($1 - 1) / 1048576 + 1) }'`
}

boot_actions() { return; }

handle_partition() {
    # if /system/vendor is a symlink, we need to move it out of $MODPATH/system
    # if /system/vendor is a normal directory, no special handling is needed.
    if [ ! -e $MODPATH/system/$1 ]; then
        # no partition found
        return;
    fi

    # we move the folder to / only if it is a native folder that is not a symlink
    if [ -d "/$1" ] && [ ! -L "/$1" ]; then
        ui_print "- Handle partition /$1"
        # we create a symlink if module want to access $MODPATH/system/$1
        # but it doesn't always work(ie. write it in post-fs-data.sh would fail because it is readonly)
        mv -f "$MODPATH/system/$1" "$MODPATH/$1" && ln -sf "../$1" "$MODPATH/system/$1" ||
          abort "! Cannot relocate $1"
    fi
}

# ncore validates the ID and extracts the archive into a private staging tree.
install_module() {
  case "$KSU_MODULE" in
    ''|[!a-zA-Z]*|*[!a-zA-Z0-9._-]*|?) abort "! Invalid module ID" ;;
  esac
  [ -n "$NKSU_INSTALL_ROOT" ] && [ "$TMPDIR" = "$NKSU_INSTALL_ROOT/tmp" ] ||
    abort "! Invalid install directory"
  MODID=$KSU_MODULE
  local MODULEROOT="$NKSU_INSTALL_ROOT/modules_update"
  MODPATH="$MODULEROOT/$MODID"
  [ -f "$MODPATH/module.prop" ] || abort "! Missing module.prop"
  chcon u:object_r:system_file:s0 "$TMPDIR" || abort "! Cannot label temporary directory"
  cd "$TMPDIR" || abort "! Cannot enter temporary directory"

  mount_partitions
  api_level_arch_detect
  boot_actions
  cp -af "$MODPATH/module.prop" "$TMPDIR/" || abort "! Cannot copy module.prop"
  MODNAME=$(grep_prop name "$TMPDIR/module.prop")
  MODAUTH=$(grep_prop author "$TMPDIR/module.prop")
  check_managed_features "$TMPDIR/module.prop"

  if [ -f "$MODPATH/install.sh" ]; then
    cp -af "$MODPATH/install.sh" "$TMPDIR/" || abort "! Cannot copy install.sh"
    if [ -f "$MODPATH/uninstall.sh" ]; then
      cp -af "$MODPATH/uninstall.sh" "$TMPDIR/" || abort "! Cannot copy uninstall.sh"
    fi
    if [ -d "$MODPATH/common" ]; then
      for file in "$MODPATH"/common/*; do
        [ -f "$file" ] || continue
        cp -af "$file" "$TMPDIR/" || abort "! Cannot copy $file"
      done
    fi
    mv "$MODPATH" "$TMPDIR/source" && mkdir "$MODPATH" || abort "! Cannot stage legacy module"

    # Load install script
    . "$TMPDIR/install.sh" || abort "! Cannot load install.sh"

    # Callbacks
    print_modname
    on_install || abort "! on_install failed"

    if [ -f "$TMPDIR/uninstall.sh" ]; then
      cp -af "$TMPDIR/uninstall.sh" "$MODPATH/" || abort "! Cannot install uninstall.sh"
    fi
    if [ "$SKIPMOUNT" = true ]; then touch "$MODPATH/skip_mount" || abort "! Cannot mark skip_mount"; fi
    if [ "$PROPFILE" = true ]; then
      cp -af "$TMPDIR/system.prop" "$MODPATH/" || abort "! Cannot install system.prop"
    fi
    cp -af "$TMPDIR/module.prop" "$MODPATH/" || abort "! Cannot install module.prop"
    if [ "$POSTFSDATA" = true ]; then
      cp -af "$TMPDIR/post-fs-data.sh" "$MODPATH/" || abort "! Cannot install post-fs-data.sh"
    fi
    if [ "$LATESTARTSERVICE" = true ]; then
      cp -af "$TMPDIR/service.sh" "$MODPATH/" || abort "! Cannot install service.sh"
    fi

    ui_print "- Setting permissions"
    set_permissions || abort "! set_permissions failed"
  else
    print_title "$MODNAME" "by $MODAUTH"
    print_title "Powered by NekoSU"

    if grep -q '^SKIPUNZIP=1$' "$MODPATH/customize.sh" 2>/dev/null; then
      mv "$MODPATH" "$TMPDIR/source" && mkdir "$MODPATH" &&
        cp -af "$TMPDIR/source/customize.sh" "$MODPATH/" || abort "! Cannot stage customize.sh"
    else
      rm -rf "$MODPATH/META-INF" || abort "! Cannot remove META-INF"

      # Default permissions
      set_perm_recursive $MODPATH 0 0 0755 0644 || abort "! Cannot set permissions"
      set_perm_recursive $MODPATH/preinit 0 0 0755 0755 || abort "! Cannot set permissions"
      set_perm_recursive $MODPATH/system/bin 0 2000 0755 0755 || abort "! Cannot set permissions"
      set_perm_recursive $MODPATH/system/xbin 0 2000 0755 0755 || abort "! Cannot set permissions"
      set_perm_recursive $MODPATH/system/system_ext/bin 0 2000 0755 0755 || abort "! Cannot set permissions"
      set_perm_recursive $MODPATH/system/vendor 0 2000 0755 0755 u:object_r:vendor_file:s0 || abort "! Cannot set permissions"
    fi

    # Load customization script
    if [ -f "$MODPATH/customize.sh" ]; then
      . "$MODPATH/customize.sh" || abort "! customize.sh failed"
    fi
  fi

  # Handle replace folders
  for TARGET in $REPLACE; do
    ui_print "- Replace target: $TARGET"
    mark_replace "$MODPATH$TARGET" || abort "! Cannot mark $TARGET for replacement"
  done

  # Handle remove files
  for TARGET in $REMOVE; do
    ui_print "- Remove target: $TARGET"
    mark_remove "$MODPATH$TARGET" || abort "! Cannot mark $TARGET for removal"
  done

  handle_partition vendor
  handle_partition system_ext
  handle_partition product
  handle_partition odm

  if [ "$MODULE_HOT_INSTALL_REQUEST" = "true" ]; then
    echo "$MODULE_HOT_RUN_SCRIPT" > "$MODPATH/.ksu_hot_install" || abort "! Cannot request hot install"
  else
    rm -f "$MODPATH/.ksu_hot_install" || abort "! Cannot clear hot install request"
  fi

  rm -rf "$MODPATH/system/placeholder" "$MODPATH/customize.sh" \
    "$MODPATH/README.md" "$MODPATH"/.git* || abort "! Cannot clean module"
  cd / || abort "! Cannot leave temporary directory"
  ui_print "- Done"
}

##########
# Presets
##########

# Detect whether in boot mode
[ -z $BOOTMODE ] && ps | grep zygote | grep -qv grep && BOOTMODE=true
[ -z $BOOTMODE ] && ps -A 2>/dev/null | grep zygote | grep -qv grep && BOOTMODE=true
[ -z $BOOTMODE ] && BOOTMODE=false

NVBASE=/data/adb
POSTFSDATAD=$NVBASE/post-fs-data.d
SERVICED=$NVBASE/service.d

# Some modules dependents on this
export MAGISK_VER=25.2
export MAGISK_VER_CODE=25200
