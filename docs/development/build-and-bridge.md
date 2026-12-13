# 从检出到验证：共享核心、Android 与 Windows

以下命令以仓库根目录为起点，描述基线 `5f9f602` 的工程入口。用户行为和验收目标以[产品约定](../product-behavior.md)及[播放器约定](../player-behavior-proposal.md)为准，逐领域的协议、数据来源和平台差异见[外部接入手册](../integrations/README.md)。

## 检出后先选验证入口

```text
git status --short
git rev-parse --short HEAD
cargo metadata --locked --offline --no-deps --format-version 1
```

- Rust 改动从根目录的 [Cargo workspace](../../Cargo.toml)进入。使用支持 edition 2024 的 Rust 工具链和能编译 native 依赖的宿主工具链。Windows 联系统库及生成桌面导入库时，使用 x64 MSVC Rust 工具链与 Visual Studio C++ 工具。仓库通过 `Cargo.lock` 固定依赖，按需用 `--locked`，缓存齐备时再加 `--offline`。
- Android Gradle 根目录为 `apps/android`，由已提交的 wrapper 启动。需要兼容 AGP 8.7.2 的 JDK（可用 JDK 17，Kotlin/Java 目标均为 17）和 Android SDK 35。Rust Android 库另需 Windows PowerShell、Android NDK、`cargo ndk` 以及所选 ABI 对应的 Rust target。只跑已有 JVM 测试时可以直接使用已提交的 Kotlin 绑定。
- Windows UI 构建另需 Qt 6.8 或更新且与 MSVC x64 配套的 Qt kit、VS 2022 C++、CMake ≥ 3.21、Ninja，以及同一套 x64 libmpv 的 `libmpv-2.dll` 和头文件。仓库忽略 `apps/desktop/third_party/libmpv` 下的 DLL 和 `include/`，新检出后须把它们放到 CMake 要求的位置。[Gradle 入口](../../apps/android/settings.gradle.kts) · [插件版本](../../apps/android/build.gradle.kts) · [桌面 CMake](../../apps/desktop/CMakeLists.txt) · [忽略规则](../../.gitignore)

## Rust crate 分工

| Crate | 负责的边界 |
| --- | --- |
| [iris-model](../../shared/crates/iris-model/src/lib.rs) | Serde 领域模型、稳定键、播放和资料 DTO、`IrisError` |
| [iris-parse](../../shared/crates/iris-parse/src/lib.rs) | 配置、CMS、电视 M3U/TXT、XMLTV、弹幕等文本解析 |
| [iris-net](../../shared/crates/iris-net/src/lib.rs) | HTTP fetch 抽象、请求上下文、流代理和网络实现 |
| [iris-source](../../shared/crates/iris-source/src/lib.rs) | 站点 adapter、播放地址解析及资料服务客户端 |
| [iris-store](../../shared/crates/iris-store/src/lib.rs) | `IrisStore`，SQLite 查询、写入及迁移 |
| [iris-script](../../shared/crates/iris-script/src/lib.rs) | QuickJS 脚本与 Source Pack 运行时，由 `iris-core/js-runtime` 选择 |
| [iris-plugin-ipc](../../shared/crates/iris-plugin-ipc/src/lib.rs) | 基线下桌面外部蜘蛛宿主的 IPC、进程调用和 adapter |
| [iris-account](../../shared/crates/iris-account/src/lib.rs) | 会话与敏感文本脱敏 |
| [iris-pan](../../shared/crates/iris-pan/src/lib.rs) | 网盘分享识别、各驱动的登录／解析与临时副本管理 |
| [iris-probe](../../shared/crates/iris-probe/src/lib.rs) | 媒体探测、候选筛选和分阶段探测记录 |
| [iris-lan](../../shared/crates/iris-lan/src/lib.rs) | Axum 局域网服务、设备发现／DLNA、遥控事件与快照合并 |
| [iris-core](../../shared/crates/iris-core/src/lib.rs) | `IrisCore` 编排业务和持久化，客户端通过 `PlatformInfo`、`SecureStore` 注入宿主能力 |
| [iris-ffi](../../shared/crates/iris-ffi/src/lib.rs) | Android UniFFI 导出面，负责 FFI DTO 与业务模型的转换 |
| [iris-desktop-bridge](../../apps/desktop/rust/src/lib.rs) | Windows 独立 C ABI、JSON、Tokio runtime、Windows 凭据与 SMTC |
| [iris-uniffi-bindgen](../../tools/uniffi-bindgen/src/main.rs) | 运行于构建宿主的 UniFFI CLI；读取产物里的元数据生成 Kotlin |

客户端接线从领域操作经各自桥接进入平台状态，界面消费该状态并发出操作。协议解析、落库与冲突规则留在对应 Rust crate。改变跨层字段时逐一核对默认值、可空性、单位、枚举值、错误映射和旧数据读取。

未合并参考中已有 `shared/crates/iris-live/`、`shared/crates/iris-lan/src/live_sync.rs` 和 `/api/live/sync-bundle`（WIP）。基线工作区仍含 `iris-plugin-ipc` 和 Android `:spider-host`，下文命令以基线成员和路由为准。

## Android 构建与装载

| Gradle module | 入口和责任 |
| --- | --- |
| `:app` | application、清单与宿主 Activity。`formFactor` 维度是 `mobile`／`tv`，分别接入 `:ui-mobile`／`:ui-tv`，共用 application ID `app.irisoptic.player` |
| `:core-bridge` | 已提交的 `uniffi.iris_ffi` Kotlin 绑定、JNA AAR 和 coroutines，打包本机构建的 `jniLibs` |
| `:platform` | `AndroidPlatformInfo`、Keystore、WebView 媒体探测等 Android 宿主能力 |
| `:feature-state` | `IrisCoreProvider`、`IrisAppViewModel`、`IrisUiState` 和各业务操作，手机与 TV 共用 |
| `:player` | `UnifiedIrisPlayerController`、Media3／mpv 引擎、媒体面板与弹幕接线 |
| `:designsystem` | Compose 主题、设计令牌、字形、动效及可复用组件 |
| `:ui-mobile` / `:ui-tv` | 各自负责导航容器、页面、控件和输入交互 |
| `:spider-host` | 基线下的 Android JAR 蜘蛛装载、沙箱服务和 `FfiJarSpiderHost` 的 Android 侧实现所依赖的宿主 |

`mobileDebug`、`tvDebug` 由 flavor 与 build type 组合得出。库的 JVM 测试用 `testDebugUnitTest`，应用打包用 `assembleMobileDebug` 或 `assembleTvDebug`。SDK 版本为 `compileSdk = 35`、`targetSdk = 35`、`minSdk = 23`，Gradle wrapper 为 8.9。两个 flavor 共用 application ID，建议用不同模拟器或测试设备分别验证冷启动和本地状态；启用 `-PirisSplitAbi=true` 时从输出中选目标 ABI 或 universal APK。[应用构建](../../apps/android/app/build.gradle.kts) · [Gradle wrapper](../../apps/android/gradle/wrapper/gradle-wrapper.properties) · [播放器构建](../../apps/android/player/build.gradle.kts)

在 Windows PowerShell 中构建。`-Abis` 接受数组，以下 `x86_64` 对应 x86-64 模拟器。ARM64 测试设备改用 `arm64-v8a`。脚本默认构建 release 库、API 23 和三个 ABI（`arm64-v8a`、`armeabi-v7a`、`x86_64`）。`ANDROID_NDK_HOME` 可直接指定已安装的 NDK。对应 Rust target 分别为 `aarch64-linux-android`、`armv7-linux-androideabi`、`x86_64-linux-android`。

```powershell
& .\tools\build-android-core.ps1 -Profile debug -Abis x86_64
Push-Location .\apps\android
try {
    .\gradlew.bat :app:assembleMobileDebug :app:assembleTvDebug
} finally {
    Pop-Location
}
```

在仅连接对应测试宿主的环境中，进入 `apps/android` 后用 `.\gradlew.bat :app:installMobileDebug` 或 `.\gradlew.bat :app:installTvDebug` 安装。打开应用并用 `adb logcat` 对照 Rust 载入、首个本地操作和界面错误。两种 flavor 分别验证，避免覆盖同 application ID 的安装。

1. `build-android-core.ps1` 调 `cargo ndk ... build -p iris-ffi --no-default-features --features js-runtime --lib`，把 `libiris_ffi.so` 放进 `apps/android/core-bridge/src/main/jniLibs/<abi>/`。`-DisableJsRuntime` 只适合隔离无 JS 的验证，Source Pack 功能验收需要默认脚本配置。APK 位于 `apps/android/app/build/outputs/apk/<flavor>/debug/`。[Android 核心构建脚本](../../tools/build-android-core.ps1) · [iris-ffi features](../../shared/crates/iris-ffi/Cargo.toml)
2. `iris-ffi` 通过 `uniffi::setup_scaffolding!()`、导出方法、`Record`、枚举和回调接口产生元数据。脚本再调用 `cargo run -p iris-uniffi-bindgen -- generate --library <所选 ABI 的 so> --language kotlin --out-dir apps/android/core-bridge/src/main/kotlin`。选 ABI 时优先用传入列表里的 `arm64-v8a`，否则取第一项。版本从根 workspace 的 UniFFI 0.29 获取。修改公开 DTO、方法、枚举或回调后同时重建 APK 将包含的各 ABI 库并重新生成已跟踪的 `iris_ffi.kt`。脚本只更新指定 ABI，切换分支或只构建一个 ABI 时要检查 APK 是否还包含旧库。`-SkipBindgen` 适用于确认绑定契约保持一致的纯 Rust 实现变更。[UniFFI 导出](../../shared/crates/iris-ffi/src/lib.rs) · [bindgen 工具配置](../../tools/uniffi-bindgen/Cargo.toml) · [生成绑定](../../apps/android/core-bridge/src/main/kotlin/uniffi/iris_ffi/iris_ffi.kt)
3. 两个 `MainActivity` 接入同一个 ViewModel。`IrisCoreProvider.createAndroidCore` 创建平台信息与 `KeystoreSecureStore`，调用 `FfiIrisCore.open`，按需注册 JAR 宿主。生成绑定用 JNA `Native.load` 解析 `iris_ffi` 并校验 UniFFI contract version 和方法 checksum。状态层从 `FfiIrisCoreInterface` 调用 Rust，把 `FfiException` 映射成状态提示。编译过 APK 还应在对应 ABI 启动一次，检查 core 初始化与一个本地 action。测试替身实现了该接口，新增导出方法时也需同步更新替身。[Core provider](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisCoreProvider.kt) · [错误转换](../../shared/crates/iris-ffi/src/types.rs) · [共享测试替身](../../apps/android/feature-state/src/test/kotlin/app/irisoptic/featurestate/FakeIrisCore.kt)

## Windows 构建、C ABI 与分发

```powershell
# 在已设置 IRIS_QT_PREFIX 的 PowerShell 中，或给各脚本传 -QtPrefix。
& .\apps\desktop\build-desktop.ps1
$env:Path = (Join-Path $env:IRIS_QT_PREFIX 'bin') + ';' + $env:Path
& .\apps\desktop\build\irisoptic_desktop.exe --smoke-test
& .\apps\desktop\packaging\package-windows.ps1 -DryRun
```

- [构建脚本](../../apps/desktop/build-desktop.ps1)定位 Qt 和 VS，导入 `vcvars64.bat`，运行 `cargo build -p iris-desktop-bridge --lib --release`，校验 `target/release/iris_desktop_bridge.dll` 和 `iris_desktop_bridge.dll.lib`。也可用 `-BuildType Debug` 生成 `target/debug` 对应产物，或在已有匹配的 Rust 产物时用 `-SkipRust`。脚本按固定 `target/<profile>` 取产物，使用自定义 Cargo target 目录时需要配合 CMake 显式指定下列路径。
- `dumpbin /exports` 从 libmpv DLL 提取符号，`lib.exe` 用 `mpv.def` 生成 x64 `mpv.lib`。脚本以 Ninja 配置 `apps/desktop/build`，将 `CMAKE_PREFIX_PATH`、`MPV_IMPORT_LIB`、`IRIS_BRIDGE_IMPORT_LIB`、`IRIS_BRIDGE_DLL` 交给 CMake，再运行 `cmake --build apps/desktop/build`。可在已配置的 MSVC x64 开发 shell 中运行同一 CMake 命令增量编译。CMake 链接 Qt、D3D11 和两个导入库，将 native DLL 复制到 `irisoptic_desktop.exe` 同目录。更换 Qt kit 或显式修改配置后，用 `-ForceConfigure` 更新缓存。仓库的 `run-desktop.cmd` 写死了开发机 Qt 路径，通用运行方式是把当前 Qt 的 `bin` 加入进程 `PATH`。[CMake 目标和拷贝规则](../../apps/desktop/CMakeLists.txt) · [本机运行脚本](../../apps/desktop/run-desktop.cmd)
- 基线仍可选 JAR 和 Python 插件宿主。桌面脚本缺 JAR runtime 时尝试调用 `build-jar-host.ps1`，若所用 JDK 不在脚本默认目录，可单独用 `-JavaHome <JDK 21 路径>` 构建。该脚本运行 Gradle `test fatJar` 并用 `jlink` 生成 `jar-host/build/runtime`，同时在 `jar-host/build/libs` 生成 fat JAR。Python 宿主需要本机可调用的 Python 以及 `py-host` 脚本。两者可用性要单独在目标目录验证。[JAR 构建脚本](../../apps/desktop/jar-host/build-jar-host.ps1) · [Python 宿主](../../apps/desktop/py-host/README.md) · [运行时路径探测](../../apps/desktop/rust/src/store_abi.rs)
- 打包前用 Release 构建。`-DryRun` 检查 EXE、DLL 和 `windeployqt.exe` 路径。正式运行同一打包脚本会暂存 EXE 和 DLL，并执行 `windeployqt --release --qmldir ...`，找到时一并复制 CRT 和辅助宿主。产物在 `dist/irisoptic-v<version>-win-x64-portable.zip` 与同名 `.sha256`。需要安装版时加 `-BuildInstaller`，使用 Inno Setup 6 的 `ISCC.exe`。发布前解包到独立目录，在无开发 Qt `PATH` 的测试会话运行该包的 `--smoke-test`，确认 Qt 插件、QML import 和运行时 DLL 可由包内解析；`-DryRun` 只验证前置产物。[打包脚本](../../apps/desktop/packaging/package-windows.ps1) · [Inno Setup 配置](../../apps/desktop/packaging/irisoptic.iss)

桌面入口 `main.cpp` 构造 `CoreBridge`，注册 `Irisoptic.Core` 单例以及 `Irisoptic.Player` 的 player 类型，再加载 CMake `qt_add_qml_module` 声明的 `Irisoptic.Desktop/Main`。加入 QML 或 C++ 文件时同步更新对应 CMake 清单。C++ 负责从 FFI JSON 转到 `QVariant`、属性和信号，QML 调 `Q_INVOKABLE` 或监听信号。[应用入口](../../apps/desktop/cpp/main.cpp) · [桥接声明](../../apps/desktop/cpp/CoreBridge.h) · [QML 模块](../../apps/desktop/CMakeLists.txt)

C ABI 调用约定如下。[Rust ABI 和内存实现](../../apps/desktop/rust/src/lib.rs) · [C++ 释放与调度](../../apps/desktop/cpp/CoreBridge.cpp) · [流式搜索回调](../../apps/desktop/rust/src/desktop_abi.rs) · [Qt 搜索接线](../../apps/desktop/cpp/CoreBridgeVod.cpp)

- `iris_bridge_create` 返回不透明 `BridgeHandle*`，失败返回空指针。唯一所有权由 `iris_bridge_destroy` 释放。输入文本是调用期间有效的 UTF-8、NUL 结尾 `const char*`，可空性按具体导出约定。
- 返回的 `char*` 由 Rust 分配。C++ 用 `takeRustString` / `takeDesktopRustString` 先复制到 `QString`，再经对应的 `iris_bridge_free_string` / `iris_desktop_free_string` 释放一次。Rust 流式搜索的回调参数 `item_json` 只在回调期间借用，接收侧当场复制。`user_data` 在整次调用期间有效。
- 导出 JSON 成功含 `ok:true`，结果按函数约定放在 `data` 或具名字段（例如 `history`）。错误是 `{"ok":false,"error":"..."}`，`parseBridgeJson` 也会报告空值或坏 JSON。平台异步调用借助 Qt 线程池和 Rust runtime，结果通过 `Qt::QueuedConnection` 回到 QObject。新增异步入口需要让所有在途调用持有可用的 handle，并在页面切换或取消后忽略过期结果。现有 `runAsyncJson` 使用裸指针和有限的析构等待，长任务扩展时须明确补足所有权或终止契约。

## 本地状态、备份与同步

| 数据 | 基线位置或契约 |
| --- | --- |
| SQLite | Android 由 `IrisCoreProvider` 打开应用 `filesDir/irisoptic.db`。Windows 普通启动用 `QStandardPaths::AppDataLocation/irisoptic.db`。`IrisStore::open` 启用 WAL、外键和幂等迁移，迁移由 `schema_migrations` 记录。首版建 `configs`、`site_overrides`、`favorites`、`watch_history`、`search_history`、`app_settings`。 |
| 凭据 | Android 用应用私有 SharedPreferences 保存 AES-GCM 加密值，密钥由 Android Keystore 保管。Windows 普通会话用 Windows Credential Manager，服务名 `Irisoptic`。TMDB API Key 与网盘凭据经 `SecureStore`，TMDB 地区、语言和端点等设置经 SQLite。 |
| 源包和缓存 | SQLite 的 `source_pack_state_json` 记录源包安装状态，资源保存在缓存根下 `source_packs/<pack_id>/<version>`。有宿主 cache root 时使用该路径，如桌面数据库旁 `plugins` 路径或 Android 注册 JAR 宿主时的 `cacheDir/iris-spiders`；未配置时回退到系统临时目录的 `irisoptic_source_packs`。 |
| 桌面 smoke | 空 DB 路径令 bridge 使用内存 SQLite 和内存密钥库。`--smoke-test` 默认用临时外观 INI，主题测试可显式传临时文件。Qt 仍可在 `AppLocalDataLocation` 写 `irisoptic.log`，缓存目录也独立于内存 DB。需完整隔离普通启动、缓存或凭据时使用隔离账户／VM；Android 使用测试模拟器或设备实例。 |
| 本地 JSON 备份 | `LocalBackupPayload` schema 1 导出配置元数据、收藏、点播历史、搜索历史并做文本脱敏。恢复实际写后三类，`overwrite_existing = true` 时先清除后三类。Android 用 `FfiIrisCore`，桌面用 `iris_bridge_export_backup_json`、`iris_desktop_restore_backup_json`，两者返回恢复计数供 UI 刷新。 |

[数据库和迁移](../../shared/crates/iris-store/src/migrations.rs) · [Android 凭据](../../apps/android/platform/src/main/kotlin/app/irisoptic/platform/KeystoreSecureStore.kt) · [Windows 凭据](../../apps/desktop/rust/src/secure_store.rs) · [TMDB 存储](../../shared/crates/iris-core/src/tmdb_ops.rs) · [源包路径](../../shared/crates/iris-core/src/source_pack_storage.rs) · [本地备份](../../shared/crates/iris-core/src/maintenance_ops.rs)

### 局域网同步模型变更如何穿过各层

基线下，`MediaKey { config_id, site_key, item_id }` 是收藏和点播历史的存储及合并键。Windows「连接」入口调用 `CoreBridge.startLanServer` → `iris_bridge_start_lan_server_json` → `IrisCore::start_lan_server` → `LanServer::bind`。桌面首先绑定任意 IPv4 地址的随机端口，失败才回退 loopback；开发验收使用现有测试中的 `127.0.0.1:0` 和内存库。路由直接从共享 `IrisStore` 导出／写入。基线提供 HTTP 同步端点，产品确认的收藏和点播历史入口仅使用本机记录。[模型](../../shared/crates/iris-model/src/lib.rs) · [桌面启动入口](../../apps/desktop/qml/pages/ConnectPage.qml) · [核心服务入口](../../shared/crates/iris-core/src/plugin_ops.rs) · [路由](../../shared/crates/iris-lan/src/server.rs)

- `GET /api/sync/export` 返回 `SyncSnapshot` schema 1，字段为 `schema_version`、`exported_at_ms`、`favorites`、`history`。导出先按字段脱敏，再检查序列化 JSON。快照字段只覆盖这两类记录。
- `POST /api/sync/import` 接收下方 JSON，成功返回 `SyncMergeReport`，每类提供 `added`、`updated`、`skipped` 计数。schema 0 或高于支持版本返回 HTTP 400，存储失败返回 500。`upload` 在接收侧合并时直接返回空计数；`download` 先清空再写两类记录；`bidirectional` 对输入去重，以收藏 `added_at_ms` 和历史 `updated_at_ms` 分别比较，严格较新时更新，同时间保留本地。现有清空与批量写入分步执行，也未表示删除墓碑和逐记录删除同步。[同步模型与合并](../../shared/crates/iris-lan/src/sync.rs)

```json
{
  "mode": "bidirectional",
  "snapshot": {
    "schema_version": 1,
    "exported_at_ms": 1710000000000,
    "favorites": [],
    "history": []
  }
}
```

改变持久记录时，先更新 `iris-model` 的领域 DTO、`iris-store` 的迁移与读写，并用旧数据验证。接着检查 `iris-core` 本地备份及 `iris-lan` wire schema、快照构造、字段脱敏、比较与返回统计。给兼容的新字段明确 Serde 缺省及旧快照预期。若改变键或语义，定义双方支持的版本和迁移规则，在旧端拒绝未知 schema 的情况下明确请求如何处理。若将来需要覆盖导入原子化，应将清空与两类写入放入同一事务并验证失败回滚。

如果记录也经应用读取或写入，再过一遍 `iris-ffi` 的 Record 与双向转换、Kotlin 类型和 ViewModel 状态、桌面 Serde JSON 及 `QVariantMap` 到 QML 的映射。若需求只改 HTTP 快照的元数据，验证范围可停在 `iris-lan` 的请求与响应。用现有回环测试做起点，检查新旧时间的计数、有效键下的现场读回、重复导入、错误版本零写入和快照的敏感字段排除。对新增兼容字段再用旧版样本走一遍反序列化，以真实响应和数据断言收口。[回环测试](../../shared/crates/iris-lan/src/tests.rs) · [本地备份的 Android 状态接线](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisPrefsBackupOps.kt)

## 小功能示例：按完整键删除一条点播记录

[产品约定](../product-behavior.md)要求单条删除后同步更新历史和继续观看并保留收藏。公开输入可复用现有 `MediaKey` / `FfiMediaKey`，例如 `{"config_id":"fixture-config","site_key":"site-a","item_id":"episode-series-42"}`。这条链路适合用来核对 DTO、action、存储和返回。

| 层 | 已实现 | 该变更需补齐的增量 |
| --- | --- | --- |
| `iris-model` → `iris-core` → `iris-store` | `WatchHistoryRecord.media_key` 已含三个字段，`IrisCore::remove_watch_history(&MediaKey)` 调 SQLite 按完整主键删除 | 复用现有 DTO 和按键删除，无需表变更。约定重复删除为成功，空键报告输入错误。 |
| Android | 两端已调用 `IrisAppViewModel.deleteWatchHistoryItem(siteKey, itemId)`；目前 `IrisWatchHistoryOps` 先列最多 100 条、按两个键过滤、清空再写回 | UI 把记录的完整 `FfiMediaKey` 传入 action，在 `FfiIrisCore` 导出一个 `remove_watch_history(key: FfiMediaKey) -> Result<(), FfiError>`，重新生成绑定。状态层调用后重读并发布同一份 `watchHistory`，失败保留原显示并写 `lastError`。 |
| Windows | `RecordsPage` 调 `CoreBridge.deleteWatchHistory(siteKey, itemId)` → `iris_desktop_delete_watch_history`，会删除所有匹配两字段的配置记录；成功后刷新历史并删缩略图 | 按完整键贯穿 QML、`Q_INVOKABLE`、Rust ABI，扩展 ABI 时成对更新导出和声明。返回沿用现有 `{"ok":true,"data":true}` 或错误 JSON。检查缩略图键也只影响目标记录，成功后刷新记录和继续观看数据。 |

[IrisCore 存储操作](../../shared/crates/iris-core/src/store_ops.rs) · [SQLite CRUD](../../shared/crates/iris-store/src/media.rs) · [Android 历史操作](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisWatchHistoryOps.kt) · [桌面历史页](../../apps/desktop/qml/pages/RecordsPage.qml) · [桌面 ABI](../../apps/desktop/rust/src/desktop_extra_abi.rs) · [C++ 动作](../../apps/desktop/cpp/CoreBridgeExtras.cpp)

用两份配置的同站点／同条目、另一站点的同条目、以及一条同键收藏做夹具。删除其中一条历史后读回，断言只少该记录，其他历史和收藏保留，重复删除仍成功。对 Android 用例还应放一条超过首 100 项的记录，断言它保留；错误分支保持列表并有错误提示。现有 `watch_history_isolation_and_resume_update` 验证存储键隔离，现有桌面 ABI 用例验证成功响应及删除后读空，新增跨配置断言放到对应 action／ABI 测试，再分别从手机和 TV 的历史入口、桌面记录页检查列表及时刷新。[存储测试](../../shared/crates/iris-store/src/tests.rs) · [桌面 ABI 测试](../../apps/desktop/rust/src/desktop_extra_abi_tests.rs)

## 导航、主题和播放接入点

- Android 的持久业务状态与操作在共享 ViewModel，手机的返回目标、面板和窗宽适配在 `IrisMobileRoot`，TV 的焦点恢复、遥控和面板层级在 `IrisTvRoot`／`TvRootOverlays`。新页面的数据状态和错误经共享 action 接入，返回目标和遥控焦点落到具体端。`MainActivity` 从 `IrisUiState.darkTheme` 驱动 `IrisTheme`。[状态](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisUiState.kt) · [手机根容器](../../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/IrisMobileRoot.kt) · [电视根容器](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/IrisTvRoot.kt) · [TV 覆盖层](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvRootOverlays.kt)
- Windows 的 `Main.qml` 持有 `currentPage` 和返回栈，`MainPageStack.qml` 按页装载，`MainOverlays.qml` 负责覆盖层。`Theme.qml` 注册为桌面模块单例，`Main.qml` 通过 `CoreBridge` 保存 `desktop_dark_mode`。共用令牌以 `shared/design-tokens/tokens.json` 为输入，从仓库根运行 `& .\tools\gen-design-tokens.ps1` 更新 `IrisThemeTokens.kt` 与 `Theme.qml`，检查两份生成差异。[桌面根容器](../../apps/desktop/qml/Main.qml) · [桌面页面容器](../../apps/desktop/qml/shell/MainPageStack.qml) · [桌面覆盖层](../../apps/desktop/qml/shell/MainOverlays.qml) · [令牌](../../shared/design-tokens/tokens.json) · [生成器](../../tools/gen-design-tokens.ps1)
- 播放器操作以当前引擎能力为输入。Android 从 `UnifiedIrisPlayerController` 到 Media3／mpv，Windows 从 `PlayerPage.qml` 到 `MpvVideoItem`／原生 HDR 路径。增加观测字段时，让引擎上报当前媒体的值，切换媒体时重置旧采样。首帧、遥控焦点、桌面快捷键和不同场景的控件验收按播放器约定走目标宿主。[Android 控制器](../../apps/android/player/src/main/kotlin/app/irisoptic/player/engine/UnifiedIrisPlayerController.kt) · [桌面播放器页](../../apps/desktop/qml/pages/PlayerPage.qml) · [桌面播放器属性](../../apps/desktop/cpp/MpvVideoItem.h)

## 选择验证与定位故障

| 变更范围 | 从最小入口开始 | 通过条件 |
| --- | --- | --- |
| 解析、模型或存储 | `cargo test --locked -p iris-parse parses_m3u_and_merges_only_within_same_group` 或 `cargo test --locked -p iris-store watch_history_isolation_and_resume_update` | 以[随附样本](../rebuild/fixtures/)检查解析结果或 SQLite 读回，包含分组／主键隔离。迁移改动再用 `idempotent_migrations_and_wal_reopen`，并覆盖旧 schema 升级。 |
| 备份／LAN 快照 | `cargo test --locked -p iris-lan server_sync_export_and_bidirectional_merge_without_credentials` 或 `cargo test --locked -p iris-core backup_export_never_leaks_secure_store_and_restores_all_collections` | LAN 测试只绑定 loopback，验证导出 200、脱敏和各方向合并。备份测试验证安全存储内容不进入导出，以及恢复的集合和计数。 |
| Android 状态 | 在 `apps/android` 运行 `.\gradlew.bat :feature-state:testDebugUnitTest --tests app.irisoptic.featurestate.IrisLivePrefsBackupViewModelTest.localBackupExportsAndRestoresState`；播放器模块可跑 `:player:testDebugUnitTest` | JVM 假桥接观察请求参数、前后状态与出错后的页面数据。本机 native 装载在 Kotlin 成功构建后用目标 ABI 的 `mobileDebug`／`tvDebug` 启动核对。 |
| Windows C ABI | `cargo test --locked -p iris-desktop-bridge --lib extra_abi_configs_meta_settings_skip_backup_and_history_delete` | 使用内存 handle，断言 JSON 结果与读回记录，覆盖返回字符串释放。 |
| Qt／QML／打包 | `irisoptic_desktop.exe --smoke-test`，需可初始化 Qt 平台与图形设备的 Windows 会话 | 退出码 0、`SMOKE_TEST_OK`，版本和基线配置读回正常、libmpv 和 HDR 初始化通过；SMTC 与 WebView2 可用性在输出中查看。主题变更可加 `--smoke-theme-file <临时 INI>` 并检查 `theme restored`、`theme saved`。播放首帧与切换交互另用本地样片走对应入口。 |

- Android 报 SDK/NDK 缺失时分别查 Gradle 的 SDK 路径与脚本打印的 NDK 路径。`UnsatisfiedLinkError` 先核对设备 ABI、APK 内 `lib/<abi>/libiris_ffi.so` 及本机库依赖；checksum／contract version 不匹配时从同次 Rust 构建重生成绑定并重打 APK。Gradle/Kotlin 缓存或输出出现锁冲突时，先检查同一目录是否有另一构建，再在独立 checkout／缓存复验。[构建脚本](../../tools/build-android-core.ps1) · [绑定装载](../../apps/android/core-bridge/src/main/kotlin/uniffi/iris_ffi/iris_ffi.kt)
- 桌面 LNK 错误先查机器架构、Rust profile 与 DLL `.lib`、libmpv `mpv.lib` 是否匹配；运行阶段找不到 DLL 查 EXE 邻接文件和 Qt `bin`。Qt 报 import 缺失则查 CMake 的 QML 清单，以及打包后是否走了 `windeployqt --qmldir`。`SMOKE_TEST_FAIL` 取 stdout 和 Qt 的 `irisoptic.log` 定位具体断点。[CMake 配置](../../apps/desktop/CMakeLists.txt) · [smoke 和日志入口](../../apps/desktop/cpp/main.cpp)
- 存储或“恢复空白”问题，先区分内存会话、普通应用库与测试库，再检查权限、迁移和 `config_id/site_key/item_id`。回环测试出现端口或访问错误时先检查监听地址与本机网络规则。用 `.invalid`、本地字节 fixture 或已有测试替身重现外部故障并记录状态与响应，涉及真实服务的验证按对应接入章节使用其公开匿名入口或用户本人授权。[存储入口](../../shared/crates/iris-store/src/lib.rs) · [回环测试](../../shared/crates/iris-lan/src/tests.rs) · [接入手册](../integrations/README.md)

### 基线核验记录

- `cargo metadata --locked --offline --no-deps --format-version 1` 解析出 15 个 workspace crate。
- `cargo test --locked --offline -p iris-store --jobs 2 watch_history_isolation_and_resume_update` 和 `cargo test --locked --offline -p iris-lan --jobs 2 server_sync_export_and_bidirectional_merge_without_credentials` 各通过 1 个测试。后者使用回环地址和内存库。Android 核心构建、桌面构建、桌面打包和令牌生成脚本通过 PowerShell 静态语法检查。
- Android APK 装载、Windows EXE／安装包 smoke 及设备交互仍待相应宿主验证。示例中的跨端删除增量和断言随产品代码变更验收。
