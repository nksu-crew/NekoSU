<!-- SPDX-License-Identifier: GPL-3.0-or-later -->

<div align="center">
  <h1>NekoSU</h1>

  <p><strong>面向 Android 的内核级 root 实现。</strong><br>
  Compose 管理器、C++ 用户态运行时、Rust 启动镜像修补器以及 GKI 内核模块。</p>

  <p>
    <a href="https://github.com/nksu-crew/NekoSU/actions/workflows/build.yml"><img src="https://github.com/nksu-crew/NekoSU/actions/workflows/build.yml/badge.svg" alt="Build"></a>
    <a href="https://github.com/nksu-crew/NekoSU/releases"><img src="https://img.shields.io/github/v/release/nksu-crew/NekoSU?style=flat-square&include_prereleases&label=release" alt="Release"></a>
    <img src="https://img.shields.io/badge/Android-12%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 12+">
    <img src="https://img.shields.io/badge/Kotlin-2.4-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin">
    <a href="../LICENSE"><img src="https://img.shields.io/github/license/nksu-crew/NekoSU?style=flat-square" alt="License"></a>
  </p>

  <p>
    <a href="README.md">English</a> ·
    <a href="README.zh-CN.md">简体中文</a>
  </p>
</div>

---

## 概述

NekoSU 是面向现代 Android 设备的内核级 root 实现。特权操作集中于一个小型
GKI 内核模块中，而策略决策、模块管理、启动镜像修补以及面向管理器的 API 则由
C++ 与 Rust 实现的用户态组件承担。

项目采用单一的 Bazel 工作区进行组织，并遵循快速失败（fast-fail）原则：任何
错误都会明确暴露，而不是被静默忽略。内核模块通过动态符号解析访问未导出符号，
因此 `nksu` 可以直接通过 `insmod` 加载，无需依赖用户态工具。

## 组件构成

| 组件 | 位置 | 说明 |
| --- | --- | --- |
| 管理器 | `manager/app` | Jetpack Compose Android 应用（Mochi / Material 3 界面） |
| 用户态运行时 | `manager/app/src/main/cpp/ncore` | C++ 运行时（`libncore.so`），负责模块生命周期、`su` 策略与设备初始化 |
| JNI 桥接层 | `manager/app/src/main/cpp/jni` | 连接内核控制通道与启动镜像修补器的原生桥（`libneko.so`） |
| 启动镜像修补器 | `manager/boot` | 基于 `bootparse` 的 Rust `init_boot` 修补程序（`libboot.so`） |
| 内核模块 | `kernel` | 通过 Kbuild 构建的 GKI 树外模块（`nksu.ko`） |
| 共享 UAPI | `uapi` | 内核与用户态运行时共用的头文件 |

完整的目录结构请参阅
[docs/RepositoryLayout.md](RepositoryLayout.md)，管理器架构说明请参阅
[docs/ManagerArchitecture.md](ManagerArchitecture.md)。

## 环境要求

- Android 12 及以上（`minSdk 31`）
- `arm64-v8a` ABI
- 支持 `nksu` 模块的兼容 GKI 内核

## 安装方法

1. 从 [Releases](https://github.com/nksu-crew/NekoSU/releases) 下载最新的管理器 APK。
2. 备份当前的 `init_boot` 分区。
3. 打开管理器，使用内置安装器修补 `init_boot` 镜像。
4. 刷入修补后的 `init_boot` 镜像。

> [!WARNING]
> NekoSU 仍在积极开发中。**请勿使用 CI 构建产物。** GitHub Actions 生成的
> 构建可能不稳定，并可能导致设备无法启动。请始终使用官方发布版本中的产物。

## 从源码构建

项目使用 Bazel 9.4.0 与 Bzlmod 构建。完整的工具链要求与构建说明请参阅
[docs/Build.md](Build.md)。

```sh
# 管理器 APK（优化后的发布配置）
bazel build -c opt //manager/app:nekosu_release

# 针对已准备的内核源码树构建内核模块
KDIR=/path/to/kernel/tree bazel build //kernel:nksu
```

## 致谢

启动镜像解析由固定版本的 `bootparse` 依赖提供。`manager/app/src/main/cpp/third_party/`
下的第三方组件保留其原始许可证。

## 许可证

NekoSU 是自由软件：你可以根据自由软件基金会发布的 GNU 通用公共许可证（GPL）
第 3 版或（由你选择）任何更高版本的条款重新发布和/或修改本软件。

完整的许可证文本请参阅 [LICENSE](../LICENSE)。
