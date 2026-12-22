<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="designv2/shared/assets/brand/brand_icon_dark_512.png" />
  <source media="(prefers-color-scheme: light)" srcset="designv2/shared/assets/brand/brand_icon_light_512.png" />
  <img src="designv2/shared/assets/brand/brand_icon_dark_512.png" alt="Irisoptic Remake" width="112" />
</picture>

# Irisoptic Remake

**跨端模块化影音客户端重构 —— 共享 Rust 业务核心 · Android 手机/平板 & TV (Compose) · Windows (Qt/QML + libmpv)**

<p>
  <img alt="Rust Edition 2024" src="https://img.shields.io/badge/Rust-Edition_2024-000000?style=flat-square&logo=rust&logoColor=white" />
  <img alt="Android Compose" src="https://img.shields.io/badge/Android-Compose_%2F_API_23--35-3DDC84?style=flat-square&logo=android&logoColor=white" />
  <img alt="Windows Qt 6.8" src="https://img.shields.io/badge/Windows-Qt_6.8_%2B_libmpv-41CD52?style=flat-square&logo=qt&logoColor=white" />
  <img alt="Playback Engine" src="https://img.shields.io/badge/Player-Media3_%2F_libmpv-1F6FEB?style=flat-square" />
  <img alt="License MIT" src="https://img.shields.io/badge/License-MIT-blue?style=flat-square" />
</p>

<p>
  <a href="#核心能力">核心能力</a> ·
  <a href="#架构总览">架构总览</a> ·
  <a href="#设计原型预览">设计原型</a> ·
  <a href="#仓库结构">仓库结构</a> ·
  <a href="#快速开始">快速开始</a> ·
  <a href="#离线契约验证">契约验证</a> ·
  <a href="#文档导航">文档导航</a>
</p>

</div>

---

> [!NOTE]
> 本仓库是 Irisoptic 的**进程内模块化重构工程**，目前仍在持续开发中。应用不内置任何第三方片源、直播账号或 TMDB API Key，所有资料源、订阅源包、IPTV 列表与个人网盘凭据均由用户自行配置并保存在本机。

---

## 为什么做这次重构

Irisoptic 的目标是让 **Android 手机 / 平板、Android TV、Windows 桌面端** 共享同一套经过验证的业务规则与状态机，而各端保留最贴合交互习惯的原生界面与渲染内核：

- **单一业务真源**：搜索排序、请求代次、首帧确认、同集换线续播、凭据作用域与历史/收藏归属全部收敛在 Rust 核心层，避免多端实现漂移。
- **进程内桥接**：Android 通过 UniFFI（`iris-ffi`）、Windows 通过 C ABI（`iris-desktop-bridge`）直接调用 Rust 用例；HTTP 仅用于外部服务、进程内回环媒体代理与局域网投屏。
- **可独立预览与验收**：UI 层只消费按功能划分的只读状态并发出动作，可在无账号、无动态库、无真实媒体的预览入口下重放统一契约样例。

---

## 核心能力

| 模块 | 能力与实现要点 |
| --- | --- |
| **追剧（TMDB）** | 自备 TMDB API Key 与 API/图片加速源；支持电影、剧集、纪录片与综艺分类 Discover 筛选、作品/人员/相关推荐互跳、本地继续观看 |
| **追番（Bangumi）** | 今日放送日历与按星期浏览、独立 Bangumi 加速源配置、推荐与分类、角色/声优/关联作品联动 |
| **跨站找源与搜索** | 基于 `rquickjs` 的点播源包宿主与订阅清单管理；多站并发搜索、按相关度与到达顺序增量返回、选站/选线/选集；支持拼音首字母联想与 TV 局域网扫码输入 |
| **直播** | 聚焦哔哩哔哩、虎牙、斗鱼三家免申请路径，优先匿名播放；支持原位换房、分区浏览、账号管理与 WebSocket 实时弹幕 |
| **电视（IPTV）** | 支持多订阅源管理、M3U 与 TVBox 分组 TXT 解析、XMLTV 节目单（EPG）及回看地址生成；仅在手动刷新时更新目录，失败时保留上次可用频道表 |
| **网盘与磁力** | 内置 10 个网盘驱动（夸克、UC、阿里云盘、百度、115、天翼 189、123、移动 139、迅雷、光鸭），支持按文件 ID 追踪并自动清理应用产生的临时转存；集成 `libtorrent 2.0.11` 实现磁力/种子边下边播与缓存管理 |
| **统一播放与媒体代理** | 进程内回环 HTTP 代理（`axum`），支持渐进 Range、HLS 清单/分片重写与上游请求头隔离；基于请求代次过滤过期帧与迟到回调；Android 提供 Media3 ExoPlayer（含 FFmpeg 解码）+ `mpv-android-lib` 双引擎，Windows 使用 `libmpv` Render API |
| **投屏与本地库** | 支持 SSDP/DLNA 投屏发现与控制权交接、断点进度同步；本地采用 SQLite（WAL 模式，v1–v6 迁移），收藏与观看历史按稳定键幂等写入 |

---

## 架构总览

```mermaid
flowchart TB
    subgraph UI["端侧原生界面（液态玻璃设计语言）"]
        M["Android 手机 / 平板<br/>Jetpack Compose · :ui-mobile"]
        T["Android TV<br/>Jetpack Compose · :ui-tv"]
        W["Windows 桌面端<br/>Qt 6.8 Quick / QML"]
    end

    subgraph Bridge["端侧 Presenter 与进程内桥接"]
        KP["Kotlin 功能 Presenter<br/>:feature-state (StateFlow)"]
        QP["Qt C++ 功能 Presenter<br/>QObject 属性与主线程队列"]
        FFI["iris-ffi (UniFFI 0.29.5)"]
        CABI["iris-desktop-bridge (C ABI)"]
    end

    subgraph Core["Rust 共享业务核心（15 Crates）"]
        IC["iris-core<br/>用例装配 · SWR 缓存 · 续播 · 嗅探"]
        DOM["iris-catalog · iris-source-pack · iris-pan<br/>iris-live · iris-iptv · iris-torrent<br/>iris-playback · iris-lan"]
        INFRA["iris-model · iris-net · iris-store<br/>iris-media-proxy (回环 HTTP)"]
    end

    subgraph Host["平台宿主与存储边界"]
        AP["Android 播放器<br/>Media3 + FFmpeg / mpv-android-lib"]
        WP["Windows 播放器<br/>libmpv Render API"]
        DB["SQLite (WAL)<br/>收藏 · 历史 · IPTV · 缓存"]
        SEC["安全凭据仓<br/>Android Keystore / Credential Manager"]
    end

    M --> KP
    T --> KP
    W --> QP
    KP --> FFI
    QP --> CABI
    FFI --> IC
    CABI --> IC
    IC --> DOM
    DOM --> INFRA
    INFRA --> DB
    INFRA --> SEC
    KP -.-> AP
    QP -.-> WP
    INFRA -. "回环媒体流" .-> AP
    INFRA -. "回环媒体流" .-> WP
```

**端侧实现状态一览：**

| 端 | 技术栈 | 当前包含模块 |
| --- | --- | --- |
| **Rust 共享核心** | Rust Edition 2024 · Tokio · Axum · rusqlite · rquickjs · libtorrent | 15 个核心 crate + `uniffi-bindgen` 与 `integration` 工具 crate |
| **Android 手机 / 平板** | Kotlin · Jetpack Compose · Material 3 · Media3 1.6.1 · mpv-android-lib | `:designsystem`（含 `liquid/` 光学组件）、`:platform`、`:core-bridge`、`:player`、`:feature-state`、`:ui-mobile`、`:app`（`mobile` flavor） |
| **Android TV** | Kotlin · Jetpack Compose · 遥控焦点引擎 · 扫码远程输入 | `:ui-tv` + `:app`（`tv` flavor），复用 `:feature-state` 与 `:player` |
| **Windows 桌面端** | C++17 · Qt 6.8 Quick / QML · libmpv | 独立 `iris_desktop_player` 模块、功能 Presenter、`PreviewCore` 与 27 个 QML 页面/组件 |

---

## 设计原型预览

> 下图来自仓库内的 [`designv2/`](designv2/) **交互原型截图**（用于确立视觉语言、信息密度与交互规范），并非各端最终实机运行截图。

| TV 追剧首页（液态玻璃） | TV 点播播放器 |
| :---: | :---: |
| <img src="designv2/tv/screenshots/final-06-drama-liquid-glass.png" alt="TV 追剧首页原型" width="460" /> | <img src="designv2/tv/screenshots/final-01-vod-player.png" alt="TV 点播播放器原型" width="460" /> |

| TV 直播间与实时弹幕 | 平板端直播与弹幕 |
| :---: | :---: |
| <img src="designv2/tv/screenshots/final-03-live-room.png" alt="TV 直播间原型" width="460" /> | <img src="designv2/mobile/screenshots/M05-tablet-live-dark.png" alt="平板端直播原型" width="460" /> |

---

## 仓库结构

```text
Irisoptic-Remake/
├── shared/crates/                 # Rust 共享核心（workspace）
│   ├── iris-model                 # 公共稳定键、DTO、错误码、取消令牌、安全仓端口
│   ├── iris-net                   # 通用 HTTP / rustls TLS 客户端
│   ├── iris-store                 # SQLite (WAL)、migrations v1–v6、备份与资料缓存
│   ├── iris-catalog               # TMDB、Bangumi、海报匹配、本地片名与拼音联想索引
│   ├── iris-source-pack           # rquickjs 源包宿主、清单管理、并发搜索与排序
│   ├── iris-pan                   # 10 大网盘驱动、扫码/登录授权与临时副本清理
│   ├── iris-live                  # B 站 / 虎牙 / 斗鱼适配器、签名与 WebSocket 弹幕
│   ├── iris-iptv                  # M3U / TVBox TXT、XMLTV EPG、回看与目录缓存
│   ├── iris-torrent               # libtorrent 2.0.11 磁力/种子边下边播与缓存回收
│   ├── iris-media-proxy           # 回环 HTTP 媒体代理、渐进 Range 与 HLS 重写
│   ├── iris-playback              # 播放会话、请求代次、首帧确认与投屏交接
│   ├── iris-lan                   # SSDP / DLNA 投屏、局域网服务与扫码输入
│   ├── iris-core                  # 跨端业务用例装配、SWR 缓存、续播与嗅探
│   ├── iris-ffi                   # Android UniFFI 0.29.5 导出层
│   └── iris-desktop-bridge        # Windows C ABI 导出层与 Credential Manager
├── apps/
│   ├── android/                   # Gradle 多模块工程（mobile / tv 双 flavor）
│   │   ├── app/                   # 应用入口与双形态清单
│   │   ├── core-bridge/           # UniFFI 绑定与预览网关
│   │   ├── designsystem/          # 主题令牌、液态玻璃光学组件与图片预取
│   │   ├── feature-state/         # 按功能拆分的 Kotlin Presenter 与 StateFlow
│   │   ├── platform/              # Android Keystore 安全仓与平台信息
│   │   ├── player/                # Media3 (FFmpeg) + mpv 双引擎、回环数据源与弹幕
│   │   ├── ui-mobile/             # 手机 / 平板 Compose 页面
│   │   └── ui-tv/                 # Android TV Compose 页面与遥控焦点导航
│   └── desktop/                   # Windows Qt 6.8 + C++17 + QML + libmpv
│       ├── cpp/                   # Bridge、Presenter 与 PreviewCore
│       ├── player/                # iris_desktop_player（libmpv Render API）
│       └── qml/                   # 页面与液态玻璃组件
├── tools/
│   ├── build-android-core.ps1     # 交叉编译 Android 原生核心并校验 16KB 对齐
│   ├── prepare-libtorrent.ps1     # 准备 Windows / Android 版 libtorrent 2.0.11 缓存
│   ├── uniffi-bindgen/            # UniFFI 代码生成工具
│   └── integration/               # 跨端 Rust 集成测试 crate
├── designv2/                      # 手机/平板、TV、桌面端交互原型与品牌资产
└── docs/                          # 产品行为、重构架构、外部接入与离线契约工具
```

---

## 快速开始

### 环境准备

| 目标 | 所需依赖 |
| --- | --- |
| **通用 / Rust 核心** | Rust 工具链（支持 Edition 2024）、Node.js 20+（用于离线契约脚本） |
| **Android** | JDK 17、Android SDK（`compileSdk 35` / `minSdk 23`）、Android NDK `27.3.13750724`、`libtorrent 2.0.11` 预编译缓存 |
| **Windows 桌面端** | Visual Studio 2022 C++ x64 工具链、CMake 3.21+、Ninja、Qt `6.8.3`（`msvc2022_64`）、`libmpv-2.dll` 与头文件 |

> [!TIP]
> 构建脚本默认引用本机缓存路径，可在其他环境通过环境变量或参数覆盖：`ANDROID_NDK_HOME`、`IRIS_LIBTORRENT_DIR`、`IRIS_QT_PREFIX`，以及 `build-desktop.ps1` 的 `-QtPrefix` / `-LibMpvDir`。

### 1. 准备 `libtorrent 2.0.11` 依赖缓存（Windows PowerShell）

```powershell
.\tools\prepare-libtorrent.ps1 -Targets 'x86_64-pc-windows-msvc','aarch64-linux-android','x86_64-linux-android'
```

### 2. 运行 Rust 共享核心测试

```powershell
cargo test --workspace
```

### 3. 构建 Android 原生核心与 APK

```powershell
# 交叉编译 Rust + libtorrent 并生成 UniFFI 绑定（脚本会自动校验 ELF 0x4000 页对齐与静态 C++ 运行时）
.\tools\build-android-core.ps1 -Profile debug -Abis arm64-v8a

# 构建手机/平板或 TV 变体
.\apps\android\gradlew.bat -p apps/android :app:assembleMobileDebug
.\apps\android\gradlew.bat -p apps/android :app:assembleTvDebug
```

### 4. 构建 Windows 桌面端

```powershell
.\apps\desktop\build-desktop.ps1 `
  -BuildType Release `
  -QtPrefix 'C:\Qt\6.8.3\msvc2022_64' `
  -LibMpvDir 'C:\deps\libmpv'
```

---

## 离线契约验证

无需账号、动态库或真实外网媒体，即可验证播放状态机契约与媒体代理数据面：

```powershell
# 查看冻结的「选集 → 首帧 → 失败 → 重试 → 同集换线」状态快照
node docs/rebuild/playback-contract.mjs preview

# 校验自定义测试驱动导出的状态投影
node docs/rebuild/playback-contract.mjs check capture.json

# 运行媒体代理离线自检（生成合成上游与 Y4M 视频）
node docs/rebuild/media-smoke.mjs self-test
```

---

## 隐私、安全与边界

- **凭据隔离**：网盘与直播账号凭据仅保存在端侧安全仓（Android Keystore / Windows Credential Manager），按平台作用域注入，不会写入播放历史或暴露给 UI 状态快照。
- **短期地址保护**：签名 URL 与上游鉴权请求头仅存在于获准的请求上下文与进程内媒体代理中，历史记录只保存稳定键（站点、作品、线路、集数与毫秒进度）。
- **临时文件清理**：网盘播放触发的临时转存副本按网盘、账号与转存文件 ID 记录归属，避免误删用户自有文件。
- **敏感文件忽略**：本地测试凭据 `irisoptic-pan-creds.json`、构建产物、数据库与动态库已加入 [`.gitignore`](.gitignore)。

---

## 文档导航

- [仓库开发约定与模块写入权](AGENTS.md)
- [产品行为约定](docs/product-behavior.md)
- [播放器交互与手势方案](docs/player-behavior-proposal.md)
- [重构架构与模块边界](docs/rebuild/architecture.md)
- [媒体代理与播放链路](docs/rebuild/media-pipeline.md)
- [点播源包发布契约](docs/development/source-pack-contract.md)
- [播放器与投屏开发手册](docs/development/player-cast.md)
- [网盘凭据契约（客户端 ↔ 源包）](PAN-CREDENTIALS.md)

---

## 许可与声明

本项目以 **MIT** 许可声明（详见 [`Cargo.toml`](Cargo.toml)）。Irisoptic 面向个人自用与社区学习交流，不提供、不存储、也不分发任何受版权保护的影视内容或第三方账号服务；使用涉及 Qt、libmpv、FFmpeg、libtorrent 等第三方组件时，请遵循其各自的分发条款。
