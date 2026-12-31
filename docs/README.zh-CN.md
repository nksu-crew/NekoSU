<!-- SPDX-License-Identifier: GPL-3.0-or-later -->

<div align="center">
  <img src="../asset/6018.png" alt="NekoSU 图标" width="128">

  <h1>NekoSU</h1>

  <p><strong>面向 Android 的内核级 root 实现。</strong><br>
  Compose 管理器、C++ 用户态运行时及启动镜像修补器，以及 GKI 内核模块。</p>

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
C++ 用户态组件承担。

管理器 APK 使用位于 `manager/` 的 Gradle 工程构建，其 C++ 用户态二进制直接由
Bazel 构建并产出到 `jniLibs`。Bazel 仍是内核模块和原生产物的构建入口，并通过
包装目标调用 Gradle 打包 APK。项目遵循快速失败（fast-fail）原则：任何错误都会
明确暴露，而不是被静默忽略。内核模块通过动态符号解析访问未导出符号，因此
`nksu` 可以直接通过 `insmod` 加载，无需依赖用户态工具。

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

管理器原生二进制与内核模块使用 Bazel 构建，APK 使用 `manager/` 下的 Gradle
Wrapper 打包。完整的工具链要求与构建说明请参阅 [docs/Build.md](Build.md)。

```sh
# 管理器 APK（Bazel 包装目标先构建 jniLibs，再调用 Gradle 打包）
bazel build -c opt //manager/app:nekosu_release
# 或先用 Bazel 构建 jniLibs，再直接使用 Gradle 打包
bazel build //manager/app/src/main/cpp:jni_libs
(cd manager && ./gradlew :app:assembleRelease)

# 针对已准备的内核源码树构建内核模块
KDIR=/path/to/kernel/tree bazel build //kernel:nksu
```

## 致谢

启动镜像解析和修补逻辑位于 `manager/app/src/main/cpp/ncore/`。
`manager/app/src/main/cpp/third_party/`
下的第三方组件保留其原始许可证。

## 许可证

NekoSU 是自由软件：你可以根据自由软件基金会发布的 GNU 通用公共许可证（GPL）
第 3 版或（由你选择）任何更高版本的条款重新发布和/或修改本软件。

完整的许可证文本请参阅 [LICENSE](../LICENSE)。
