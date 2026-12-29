// SPDX-License-Identifier: GPL-3.0-or-later

    .section .rodata

    .global kAssetInstaller
    .type kAssetInstaller, @object
kAssetInstaller:
    .incbin "manager/app/src/main/cpp/ncore/assets/installer.sh"
    .byte 0

    .global kAssetBanner
    .type kAssetBanner, @object
kAssetBanner:
    .incbin "manager/app/src/main/cpp/ncore/assets/banner"
    .byte 0
