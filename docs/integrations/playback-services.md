# 从外部资料页到播放：源包、网盘和局域网设备

本章贯穿 TMDB／Bangumi 资料、用户选择的片源、网盘账号与接收设备。以下 Rust 符号和测试来自 `5f9f602`。资料服务只提供作品资料；找片源时按用户当前看到的名称发起搜索，选定哪个站点的结果才决定剧集、线路、授权与观看记录。通用搜索可直接输入原名，未收录短剧也能走完整流程。

## 一次订阅如何变成可查询的站点

用户给客户端一个 HTTP(S) 源包订阅地址。重构使用[源包团队与客户端统一契约](../development/source-pack-contract.md)，以下实现路径用于定位可复用的宿主代码。每次只激活一个包，包内可有多个站点。

| 清单或运行时字段 | 用途与校验 |
|---|---|
| `requires` | 必需的宿主能力名数组，缺省为空；目标宿主未实现必需能力时在激活前报错。当前基线清单校验器需按统一契约调整 |
| `packId`、`version`、`name`、`minHostVersion` | 前两项为非路径穿越的版本标识，定位缓存版本，名称与最低宿主版本用于展示兼容信息。最低宿主版本警告与不支持的 Host API 分别呈现 |
| `bundle.{url,sha256,size}` | 脚本资源、SHA-256 十六进制摘要、字节数。地址可相对清单。下载或复用旧包前校验内容。清单摘要描述字节完整性，来源认证另看传输和发布渠道 |
| `sitesConfig.{url,sha256,version}` | 同样解析相对 URL 并校验站点配置内容，`version` 可缺省。包和站点表都校验、试启动成功后再替换活动指针 |
| `pans[]`、`releaseNotes`、`publishedAt`、`signature` | 可选声明及发布元信息。存在签名字段本身不等于宿主已经验证发行方签名。实际能力应结合运行时返回和原生驱动 |
| `sites[].key/name`、`searchable`、`quickSearch`、`filterable` | 站点身份、显示与能力。`key` 用于站点路由，展示名可能重复。缺省的 `searchable` 为 false。以宿主激活后的站点列表为准 |
| `irisMeta.enabled/requiredPans/coverHint/picReferer`，`capabilities.search/detail/play` | 启停用、依赖盘、封面及站点能力。`play` 包含 `m3u8/pan/parse/none`，未知与明确不可播应区别处理。图片请求头限对应资源使用 |

[数据模型](../../shared/crates/iris-model/src/source_pack.rs) · [安装与恢复](../../shared/crates/iris-core/src/source_pack_ops.rs) · [缓存/完整性](../../shared/crates/iris-core/src/source_pack_storage.rs) · [可运行的测试清单及 bundle](../../shared/crates/iris-core/src/source_pack_tests.rs)

调用次序如下：

1. 在启用了 `js-runtime` 的宿主调用 `install_or_update_source_pack(manifest_url)`。首次请求清单并解析，同一订阅有缓存 ETag 时传 `If-None-Match`。处理 `304`、网络失败、无效 JSON、Host API 不兼容和内容摘要不一致；更新失败时避免覆盖仍能使用的上个版本。
2. 试启动运行时，初始化站点表，读取 `getSites()`，成功后持久化版本指针并刷新活动站点；重启用 `restore_cached_source_pack`。删除包和清除某网盘凭据分别执行。查更新调用 `check_source_pack_update`。无 JS 支持的构建返回 `NotSupported`，需要用目标构建配置验收。
3. 从资料页来时，保留原搜索词和来源栏目；首次缺源 → 配置 → 激活成功 → 继续原搜索。用户取消或换了目标就终止该次续接。不要把 `TMDB id`、`Bangumi subject_id` 当作源包的媒体 ID。
4. `search_active_sites_streaming_timed` 按活动站点声明搜索并逐站回调状态/耗时；该基线单站超时 30 秒、并发硬上限 256。结果状态、网站首个结果到达次序、标题相关性三者分别保存。站点分组先看是否有匹配、再比到达先后；聚合条目依次按规范化标题的完全匹配、前缀、包含、部分、无关排序，同档再按到达和站内顺序。回到搜索页保持原词与选中项。
5. `site_detail_rich(site_key, …)` 获取站点条目，返回各线路、选集键、展示名、集 token 和可能的网盘提示。`resolve_episode_rich` 处理选中的站点、条目、线路、集；过期的媒体地址重新解析。获取直链、媒体请求头、轨道等后，交接给当前端播放器；同集可定位时换线沿用原时间。以 **站点+站内条目** 保存历史或片源收藏，单独的资料收藏使用供应方类型与 ID。

[聚合搜索](../../shared/crates/iris-core/src/vod_search.rs) · [详情与选集](../../shared/crates/iris-core/src/vod_ops.rs) · [解析与历史回填](../../shared/crates/iris-core/src/vod_resolve.rs) · [Android 入口](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisSourcePackOps.kt) · [Windows ABI](../../apps/desktop/rust/src/source_pack_abi.rs)

## 原生网盘与授权边界

基线 `SourcePackAdapter` 给 JS `detail/play` 的凭据参数为空。重构接口移除此参数，通过统一契约的宿主分享能力完成授权和解析。JS 可以交回分享引用或播放结果，原生 `PanEngine` 识别分享、从宿主存储读该盘凭据、选定文件并解析媒体。目录、校验账号、读取分享、转存文件和播放选中的文件各是独立权限。已有 mock 能复现的调用链须再按社区/个人应用的准入条件评估。[宿主契约、离线续接样本及跨端缺口](../pan-auth-evidence/host-contract-report.md)

| 驱动 ID | 接入时采用的判断 | 开发资料 |
|---|---|---|
| `quark`、`uc` | 现有扫码和手填采用消费端会话；两家共享部分转存、取流和清理实现。第三方播放授权、扫码及具体文件准入仍需核实 | [接口与已验字段](../pan-auth-evidence/alibaba-report.md) |
| `aliyun` | 官方应用支持浏览器及扫码授权，盘内文件与外部分享受不同约束；手填字段需区分开放令牌与消费端会话 | [权限与验证](../pan-auth-evidence/alibaba-report.md) |
| `baidu` | 官方分享取流有企业付费与签名条件，个人/社区发布不依赖它。现有兼容驱动的账号态、转存条件需逐项验 | [完整链路](../pan-auth-evidence/baidu-115-xunlei-report.md) |
| `p115` | 手机扫码 PKCE 与浏览器授权的凭据/许可不同。官方本人文件播放与他人分享的接收权限分别核实 | [字段与准入](../pan-auth-evidence/baidu-115-xunlei-report.md) |
| `xunlei` | 公开下载 SDK 的 token 范围和云盘分享观看权限不同。现有手填及 mock 链路仅在已确认用途下接入 | [契约范围](../pan-auth-evidence/baidu-115-xunlei-report.md) |
| `p189` | 公开分享优先尝试匿名获取，需登录才出授权提示。TV 凭据与网页分享枚举能力不同 | [天翼链路](../pan-auth-evidence/telecom-123-mobile-report.md) |
| `p123` | 企业 OAuth 与现有 Web 驱动的 token 不能互换，公开分享按现有可行路径解析 | [123 接入](../pan-auth-evidence/telecom-123-mobile-report.md) |
| `p139` | 官方短信由平台授权页处理，开放分享接口要求签约应用。当前 Web 驱动需独立凭据类型 | [移动云盘链路](../pan-auth-evidence/telecom-123-mobile-report.md) |

### 设置与播放使用同一个账户状态

- `get_pan_capabilities` 给出当前可用网盘能力与手填字段；`supported_pan_qr_ids` 给出该构建已接入扫码的盘。表单依据 `key/label/type/required` 建立，本机可校验或清除。`save_pan_creds` 成功表示已保存，`verify_pan_creds` 返回账号有效性与可用的账号摘要。JWT、Cookie、用户名密码、刷新票据及返回签名均不得写入历史、导出和普通日志。Windows 与 Android 的存储实现见宿主报告。
- `start_pan_qr_login → poll_pan_qr_login → cancel_pan_qr_login` 按会话控制。建议在收到明确 `PAN_AUTH_REQUIRED/PAN_AUTH_EXPIRED` 时记录本地待恢复动作（站点、条目、线路、集或分享文件 ID、操作序号）。只在会话仍有效、选择未改变、凭据保存成功后重试一次；若尚未展开到文件则让用户选集。过期扫码重开新会话；取消后保留原条目。`SITE_UNAVAILABLE` 和普通网络错误不触发强制重登。
- 需要先转存时，自动清理已结束播放、可证明为本应用转存的临时副本。记录账号范围和此次转存实际返回的文件 ID。容量不足时先核对可清理范围；仍不足则保留选集。已提交基线中夸克/UC/115 配额分支可能扩大回收站清理范围，启用该链路前需校正。测试只用替身接口与合成 id。[清理路径](../../shared/crates/iris-pan/src/cleanup.rs) · [凭据与校验](../../shared/crates/iris-core/src/pan_creds_ops.rs) · [扫码会话](../../shared/crates/iris-core/src/pan_qr_ops.rs)

## 局域网扫码输入与投屏

用户同一局域网扫码输入片名时，接收端只需处理此次原始文本。项目已有 `RemoteControlCommand::InputText(String)` 及 `LanEvent`；把当前搜索入口和查询版本绑定在 UI/状态层。原词可含任意语言，建议只在用户提交时启动对应的资料或片源搜索。远程输入、媒体投送与账号授权二维码含义独立。[LAN 事件定义](../../shared/crates/iris-lan/src/events.rs)

| 阶段 | 已有支持及接入方式 | 客户端验收 |
|---|---|---|
| 发现接收器 | `discover_dlna_renderers(timeout)` 通过 SSDP 查找；`inspect_dlna_renderer(location)` 读取设备描述并确认 AVTransport。保存设备描述 URL、可显示名称及设备标识 | 同一设备在本轮发现中去重。TV 是接收端，手机是发起端，Windows 发起或开启接收。无结果与连接失败分开 |
| 发起 | `cast_to_dlna_renderer(location, uri, metadata)` 先 `SetAVTransportURI` 再 `Play`。媒体必须对接收设备可达；发送端的 loopback URI、仅本机可读的文件或依赖私密请求头的地址不能原样交付。需受控媒体出口时仅转交本次播放所需资源 | 先用可公开访问的短测试素材。对已认证来源复验代理访问、Range、清单的相对 URI 与过期重取。用户账号密钥保留在本机 |
| 接收 | 开启 LAN 服务会发布 `/dlna/device.xml`、`/dlna/avtransport.xml` 与 `/dlna/control/avtransport`。收到 `DlnaSetUri`、`DlnaTransport` 后由端侧绑定当前播放会话。接口可访问与局域网自动发现、实际出画需分别验证 | 桌面完整接收及接收端状态回传待联调；同一次投送只建一个播放会话。TV 和 Windows 开启接收后直接接单 |
| 续播与断开 | 建议按设备支持能力开启 seek/暂停/选集。当前 DLNA 基础发送路径主要覆盖 SetURI/Play；时间回报、跨设备回切、IPTV 换台及相应控制需补齐目标设备验证 | 点播从确认进度继续；上报不可用时取最后确认值。退出手机遥控界面时远端继续；转回本机需停止远端，结束播放需保存进度。直播房间不进入投屏流程 |

[DLNA 协议实现](../../shared/crates/iris-lan/src/dlna.rs) · [接收服务](../../shared/crates/iris-lan/src/server.rs) · [本地 SOAP 往返用例](../../shared/crates/iris-lan/src/tests.rs)

## 最小回归集

从仓库根目录运行。前两项需要宿主默认的 `js-runtime` 和本机支持的编译工具链；`--offline` 要求依赖已缓存。以下是本地替身、解析或 loopback 测试入口，不能代替发行源包或平台真实授权。

```bash
cargo test --offline --locked -p iris-core --lib failed_update_rolls_back_and_preserves_previous_version
cargo test --offline --locked -p iris-core --lib source_pack_zero_creds_sandbox_clears_stale_notice_and_short_circuits_play
cargo test --offline --locked -p iris-account --lib pan_qr
cargo test --offline --locked -p iris-lan --lib server_dlna_dmr_xml_and_avtransport_soap_roundtrip
```

联调需另外记录：发行方 manifest 的版本和站点数；相对资源拼接与摘要；同时安装/更新的覆盖结果；取消登录和换集时迟到回调是否被丢弃；两条不同来源对同一片名各自恢复；接收端能否解析真实媒体及是否停止旧音频。当前设备条件、账号准入和测试样本缺一时保留该项待验。
