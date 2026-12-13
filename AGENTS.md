# Irisoptic Remake 仓库开发约定

本项目在本机运行 Rust 共享业务核心，Android 使用 Kotlin/Compose，Windows 使用 Qt/QML。按[产品行为](docs/product-behavior.md)、[播放器行为](docs/player-behavior-proposal.md)、[重构架构](docs/rebuild/architecture.md)和[单一源包契约](docs/development/source-pack-contract.md)实现。旧仓文件路径和历史调研供追溯。设计师交付的 `designv2/` 到位后，各端从自己的原型取视觉与交互依据。等待设计期间可以完成页面状态、导航、输入、无障碍、预览和平台接线。

## 目录和写入权

以下是空仓的目标布局，按真实功能建目录。各业务维护自己的构建单元、测试和局部构建文件；共用入口由下表指定的人维护。[八个会话任务书](docs/rebuild/development-sessions.md)

| 目录 / 文件 | 维护会话 | 内容 |
|---|---|---|
| 根 `Cargo.toml`、`Cargo.lock`、根忽略规则、`tools/integration/` | 1 | 工作区装配、锁文件和跨端验收 |
| `shared/crates/{iris-model,iris-core,iris-store,iris-net,iris-ffi,iris-desktop-bridge}/` | 1 | 公共键和端口、用例装配、本地库、通用 HTTP、两端 Rust 导出 |
| `shared/crates/iris-catalog/` | 2 | TMDB、Bangumi、资料搜索、片名联想索引 |
| `shared/crates/{iris-source-pack,iris-pan}/` | 3 | 点播包宿主、跨站搜索、选集解析、网盘与分享授权 |
| `shared/crates/{iris-live,iris-iptv}/` | 4 | 三个平台适配器、房间与账号能力、电视源和 EPG |
| `shared/crates/{iris-playback,iris-media-proxy,iris-lan}/` | 5 | 播放会话与恢复、媒体传输、投屏、局域网输入 |
| `apps/android/player/`、`apps/desktop/player/` | 5 | Media3/mpv 和 Windows libmpv 适配器、输出视图、各自模块构建文件 |
| `apps/android/` 中除 `player/`、`ui-tv/`、`app/src/tv/` 外的目录 | 6 | Gradle 根、app 与 mobile flavor、Android 安全仓、共享 presenter、设计组件、手机和平板 UI |
| `apps/android/ui-tv/`、`apps/android/app/src/tv/` | 7 | TV 独立页面、主题、遥控与 TV flavor 入口 |
| `apps/desktop/` 中除 `player/` 外的目录 | 8 | 顶层 CMake、Qt presenter、Windows 安全仓、应用窗口、桌面 UI 和打包 |
| `docs/`、`designv2/` | 共享输入；1 维护公共契约索引，设计交付由用户导入 | 业务样本和模块测试跟随所属模块；跨端行为变更同步相应契约和固定样例 |

## 契约和并行协作

- 页面消费按功能划分的只读状态并发出用户操作。Rust 用例统一负责跨端决策；协议解析、网络、存储和渲染分别归属各自模块。宿主装配真实实现，预览入口注入样例。同一业务规则由一个模块执行。
- 功能所有者维护业务 DTO 与模块局部端口。跨模块稳定键、接口签名、可选值、错误码、单位和事件顺序由提供方与消费方对照样例，1 在公共模型和桥接处落实。共享文件由所有者写，其他会话给出具体签名、模块注册行、例子和所需时间。等待接线时继续本模块实现和定向验证。
- 输入边界校验格式、大小、身份和能力。异步任务带请求身份和取消句柄；替换、重试和退出要处理迟到的响应、重复回调和资源释放。进度使用毫秒，首帧交接按[播放样例](docs/rebuild/fixtures/playback-contract.json)。
- SQLite 修改与相应业务状态在同一提交边界内生效。历史和收藏按稳定键，账号凭据只进各端安全仓。短期 URL、授权头及原始票据留在获准的请求上下文内。

## 代码与验证

- Rust 用 `snake_case` 的模块和函数、`UpperCamelCase` 的类型，按功能组织，使用类型化错误。Kotlin 用 `UpperCamelCase` 类型和 Composable、`lowerCamelCase` 函数和属性；用受生命周期约束的协程订阅 `StateFlow`。C++ 用 RAII 管理句柄，显式记录跨 ABI 数据所有权和释放函数；Qt 回调回到所属线程后更新模型。QML 负责布局、绑定和输入，耗时工作交给后台。
- 每个文件围绕一个可说明的职责组织，生产文件通常控制在 500 行、函数或组件通常控制在 80 行内。优先命名清楚的类型、卫语句和直接调用；抽象服务于确有多个实现或需要隔离的边界。沿用模块格式，避免跨模块格式化和复制分支逻辑。
- 失败按原因和恢复动作上报。捕获异常后处理、转换或继续传播；关键取消、过期、空结果要有可预测的状态。生产入口使用真实实现，模拟数据留在测试或显式预览入口。
- 在最便宜且能证明行为的一层验证一次。解析用固定输入，持久化用临时 SQLite，媒体转接用回环 HTTP，UI 用相同快照，首帧／停旧声／投屏接管用实际输出验证。只运行改动涉及的测试或构建目标，1 汇总跨模块整合证据。基线命令和最终真实输出一起交付，写明未验证项和具体阻塞。
- 同一工作树可以有并行编辑。写入前检查现有差异，保留其他会话的工作；共享构建缓存、输出目录和设备由对应负责人协调。此任务书描述本地开发与验收范围，依赖安装、Git 提交及对外发布沿用当前会话的授权规则。
