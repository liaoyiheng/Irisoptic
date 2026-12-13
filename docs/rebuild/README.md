# 迁移到空目录：技术栈、交付边界和开工顺序

复制 `docs/` 与 `designv2/` 两个同级目录，在新根目录从这页开始。功能依据[产品约定](../product-behavior.md)，源包双方采用[唯一发布契约](../development/source-pack-contract.md)。播放器第一项开发任务是[媒体代理与内核](media-pipeline.md)，整条链的状态、投屏、续播见[播放器开发手册](../development/player-cast.md)。其余能力按[任务索引](../development/README.md)进入。资料中 `apps/`、`shared/crates/`、`tools/`、旧提交号及旧机器临时文件仅用来追溯行为；新工程按下表创建自己的实现。历史命令只有在相应模块建立后才能运行。

## 界面和实现的分工入口

各端按[模块边界与并行开发契约](architecture.md)拆任务。具体目录、代码规范和共享文件归属见[仓库开发约定](../../AGENTS.md)。新会话从[完整开发任务书与提示词](development-sessions.md)选择自己的长期职责。UI 用同一份状态样例做预览，Rust 核心与平台引擎独立实现、导出同一组可观察结果，再经桥接联调。

## 移交内容与外部前提

- [本地样本](fixtures/)包含公开直播目录、IPTV M3U、分组 TXT、XMLTV、弹幕和 TVBox 配置样例；外部 URL 仅作解析输入。 [品牌资产](brand/)包含两个主题的应用图标、透明标记和单色矢量图。两者可随本文复制，不要求访问原仓库。
- [离线契约工具](media-smoke.mjs) 仅需 Node 20 或更高版本。直接从新根目录运行 `node docs/rebuild/media-smoke.mjs self-test`。工具读取包契约内的示范 JS，用最终资源字节生成可校验的 manifest、同机模拟上游和可解码的 Y4M 视频。`serve` 提供持续运行的本地服务，`check-proxy` 验收你实现的代理。操作和通过条件见媒体章节。
- `designv2/` 应取设计团队**最新交付**的版本，复制前分别确认 `mobile/`、`tv/`、`desktop/` 的入口和启动说明。只有 `BRIEF.md` 和提示词的目录携带的是设计要求，缺少可运行原型。原型技术栈仅服务设计演示。
- 重建所需的 Rust/NDK/Android SDK/JDK、Gradle、Qt、MSVC/CMake/Ninja、libmpv 头文件和动态库由开发环境准备。真实发行源包由源包团队提供；TMDB Key、本人授权或受限媒体样本由具备条件的测试方在联调时配置。文档和合成样本可独立开工，无法充当这些外部制品或生产权限。

如果从有并行开发的工作树整目录复制，可能还会带入 `docs/source-pack-proxy-plugin.md`、`docs/vod-playback-audit-and-fix-plan.md` 和 `docs/platform-live-implementation-plan.md`。这些工作稿用于了解已有实验或故障。尤其注意第一份里的 `contractVersion`、`playMode` 和整份 `panCreds` 映射只描述旧插件，源包团队以[重构发布契约](../development/source-pack-contract.md)列出的字段、七个 JS 方法和按请求授权为准。

## 推荐的工程边界与可复现的依赖基线

| 组件 | 技术选择与已核对的版本 | 空工程必须先实现的边界 |
|---|---|---|
| 共享领域、网络、资料和源包 | Rust edition 2024，Cargo workspace。已有锁文件采用 Tokio 1.54.1、reqwest 0.12.28（rustls）、rusqlite 0.34.0（bundled）、rquickjs 0.14.0、UniFFI 0.29.5。新仓生成并提交自己的锁文件 | 按数据模型、纯解析、网络与代理、资料与片源、账户、SQLite、业务操作划分 crate。用 `HttpFetcher`、凭据仓与播放任务注册接口注入依赖。同一份 Rust 完成三端的源解析、代理、缓存、排序和存储 |
| Android 手机／平板／TV | Kotlin 2.0.21、Compose、Gradle 8.9、AGP 8.7.2，Java/Kotlin target 17，minSdk 23、compile/target 35。手机与 TV 分 flavor，手机和平板共用状态层 | Android library 持有单例 core、UniFFI 对象以及应用私有存储。按 `arm64-v8a`、`armeabi-v7a`、`x86_64` 的实际发布范围构建 `.so`，对应放入 `jniLibs/<abi>/`。Kotlin 生成绑定与 native 库来自同一 Rust 提交；网络和解析在后台线程，主线程只消费状态 |
| Android 播放引擎 | Media3 ExoPlayer 1.6.1，HLS、DASH、UI、session 同版本；已有 FFmpeg 扩展为 `org.jellyfin.media3:media3-ffmpeg-decoder:1.6.1+2`；可切换 `io.github.abdallahmehiz:mpv-android-lib:0.1.12` | 建立单一播放控制器与 Surface 生命周期，默认 Exo，可按用户设置/设备能力选 mpv。媒体代理的 GET/HEAD/Range 先通过，再接加载、可取消读取、seek 与首帧。FFmpeg 扩展的可用解码器按设备和包实测 |
| Windows | C++17、Qt 6.8+、Qt Quick/QML、CMake ≥3.21、Ninja、MSVC x64；Rust `cdylib` 提供 C ABI。播放器 `libmpv-2.dll`，使用与所选发行包匹配的头文件、导入库和依赖 DLL | Qt 负责窗口与渲染线程；Rust 返回的字符串用同一库的释放函数，后台回调切回 QObject 线程。mpv 使用 render API；按构建能力优先 D3D11，OpenGL 作兼容路径。运行包同时检查 Rust bridge、mpv、Qt 平台与 QML 插件 |
| 持久化与密钥 | SQLite/WAL 与应用私有缩略图目录；Android Keystore 密钥保护私有偏好，Windows Credential Manager | 历史、收藏按稳定键；媒体临时 URL、授权头、扫码票据仅在内存/安全仓。全屏/旋转仅重绑视图。历史和缓存的写入条件见[本地库](../development/library-search.md) |

版本记录提供已知组合起点。新工程锁定具体 libmpv 构建、头文件版本和 ABI（含 Android 支持架构、Windows 编译器/运行库与 Qt kit），留存制品来源、SHA-256、编译选项和许可证。尤其检查所选 libmpv 是否包含 D3D11 render 头/实现；缺少时以 OpenGL 完成最小闭环并记录能力。Qt、libmpv/FFmpeg 与重新分发的编解码组件需按实际制品履行分发条款。

## 从零组装顺序

1. **先建契约和测试宿主。** 新建 Rust 模型（`MediaKey`、`MediaCandidate`、`PlaybackRequest`、带代次的状态事件）、本地安全仓替身、SQLite 和可替换的 HTTP transport。定义 `resolve(selection) -> media | fileChoices | needsAuth | failure`，媒体含 `format`、请求头作用域、需要的转接能力、起播位置。JS 只调用唯一源包契约。先跑本页离线工具，得到一条带上游头要求的测试视频。
2. **写代理并证明字节正确。** 实现注册/过期/释放、HTTP HEAD 和渐进 Range，再实现 HLS 主/子清单和分片重写。在同一进程内对接网盘解析及源包能力；源包协作模块若提供已注册的代理任务，复用该任务。用 `check-proxy` 喂给真实实现测试，确保播放器只拿本机媒体地址也能取得正确字节。
3. **接一个内核到真实输出。** 先在 Windows libmpv 或 Android Media3 选一端，给独立渲染表面装入同一媒体，验证首帧确实对应当前请求，再分别补另外端、引擎切换与统计。虚拟源、代理和媒体可先完全脱网。此时的首帧、seek、停旧声分别验，不以接口 200 代替。
4. **串业务和原型。** 配置 → 资料 → 搜索 → 选集 → 源包或宿主解析 → 代理/直连 → 引擎渲染 → 本机恢复。电视及平台直播复用会话，独立目录；直播仅三家免申请路径。投屏单独发接收器可达的授权地址。按[逐功能完成标准](../development/README.md)补取消、切房/台、下播、坏源、授权与返回。
5. **最后验发行包。** 记录三端的目标系统、ABI、引擎版本、真实数据源、首帧、位置回报、旧声音停止、断开后回到原位置。未合并代码、脚本模拟、回环网络成功、真实设备成功分别记账。

## 离开旧仓之后的验收

仅复制上述两目录到空文件夹后，依次打开此页、源包契约、媒体链、样本和设计入口。先运行 `self-test`。实现注册调用后用同一个 `serve` 实例注册视频与 HLS 两个上游，按媒体章节做 `check-proxy`。工程尚未创建时，`cargo test -p iris-*`、Gradle 及 CMake 命令属于后续回归指引。`docs/archive/`、各项历史源码链接和调研日志只供溯源，正式对外协议以本目录链接的当前手册为准。
