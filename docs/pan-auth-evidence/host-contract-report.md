# Irisoptic 网盘授权宿主契约调研

宿主已经能用本机凭据解析源包交付的分享，也能在扫码确认后保存凭据。Windows、Android 手机／平板和 TV 目前通过设置完成授权，播放侧靠提示和手动重试。建议将播放与设置接入同一宿主授权入口，由宿主判断具体网盘、此次操作所需能力以及能在本机完成的方法。离线验证已通过，覆盖第二集缺授权、模拟扫码、重复轮询和原集重试，最终返回第二集的播放请求和 42 秒续播位置。

调研基线为宿主 `43077fb`，工作目录 `D:/Worktree/orca/Irisoptic/pencilfish`。项目源码只读，验证夹具和构建输出位于任务临时目录。

## 1. 源包与原生宿主的现有边界

| 路径 | 现行行为 | 源码 |
|---|---|---|
| 宿主调用源包 | `detail(siteKey, ids, {})` 与 `play(siteKey, flag, episodeToken, {})`。QuickJS 封装能序列化凭据映射，生产 `SourcePackAdapter` 两处明确传空，构造函数也忽略 `SecureStore` 参数。`home`、`category`、`search` 没有账户实参。 | [source_pack_adapter.rs](../../shared/crates/iris-core/src/source_pack_adapter.rs#L94)、[source_pack.rs](../../shared/crates/iris-script/src/source_pack.rs#L216) |
| JS 可取得的数据 | `irisHost` 提供版本、平台、HTTP、加密、HTML、代理和日志等能力。HTTP 返回请求自己的响应体、headers、`setCookies` 等。宿主没有向这个对象挂载客户端凭据仓库、浏览器 cookie、授权回调或账户状态。 | [source_pack_host.rs](../../shared/crates/iris-script/src/source_pack_host.rs#L193)、[HTTP 响应转换](../../shared/crates/iris-script/src/source_pack_host.rs#L316) |
| JS 可交付的数据 | `list[0]` 详情的 `vod_play_from`／`vod_play_url`，以及 `play()` 的直链或待解析 URL。解析器也接受 `error_code` 或 `errorCode`、`pan`、`message`。`requiredPans`、`panPassthrough` 和站点 `capabilities` 属于目录描述。详情级通知只有一条，可能来自多条分享中最先产生通知的线路。 | [source_pack_parse.rs](../../shared/crates/iris-script/src/source_pack_parse.rs#L35)、[站点字段](../../shared/crates/iris-model/src/source_pack.rs#L192)、[详情聚合](../../shared/crates/iris-core/src/pan_resolve_ops.rs#L85) |
| 分享进入原生宿主 | 解析原始分享链接、`iris-pan:`、旧 Batch 12 base64url 分享 token。详情尝试展开分享，剩余直连可照常展示。播放先检查选集 token，之后还检查 JS 返回的直链或待解析地址，识别到分享即交给 `PanEngine`。原生层获取对应盘的凭据并解析出流，按需注册本机 HTTP 代理。 | [分享识别](../../shared/crates/iris-pan/src/detect.rs#L29)、[token 解码](../../shared/crates/iris-pan/src/driver.rs#L217)、[播放串联](../../shared/crates/iris-core/src/vod_resolve.rs#L130)、[原生解析](../../shared/crates/iris-core/src/pan_resolve_ops.rs#L258) |
| 原集的确定性 | 只有分享 ID 时，缺授权的展开结果可能只有「整季」占位，生成的 `pan_<id>_<序号>` 及集键随详情展开变化。夸克原生解析在缺少 `fid` 或 `fid_token` 时会从列出的文件里挑首个视频。支持精确原集需保留已知 `fid`／稳定源集标识，或者在授权后让用户选择刚展开的集。 | [占位生成](../../shared/crates/iris-pan/src/lib.rs#L374)、[集键生成](../../shared/crates/iris-core/src/pan_resolve_ops.rs#L219)、[夸克目标选择](../../shared/crates/iris-pan/src/drivers/quark.rs#L249) |

本地 `D:/Projects/app/Irisoptic-Sources` 目录为空，宿主仓库包含源包的测试 bundle、装载器和历史集成测试入口。本报告对 JS 可见数据的结论来自宿主当前调用、解析代码和实际 QuickJS 夹具。发行版各站点的当前脚本内容未核对。原生分享可被验证为本机需要授权，JS 的旧 `PAN_AUTH_REQUIRED` 只适合已有提示兼容。宿主在成功展开有效原生分享后已清理这类过时提示。 [历史集成夹具](../../shared/crates/iris-core/src/pan_resolve_tests.rs#L297)、[过时提示清理](../../shared/crates/iris-core/src/pan_resolve_ops.rs#L119)

## 2. Rust 账户与当前各端链路

- **凭据保存与清除。** 当前每个盘一份字段字典，按 `pan_creds:<pan_id>` 放入 `SecureStore`，SQLite 的 `pan_configured_ids` 只记录已配置网盘 ID。保存和删除都会使详情缓存失效。保存只校验 ID／字典键等基本形状，成功摘要只表示已配置。Windows 正常运行走 Windows Credential Manager，内存模式用内存仓库。Android 手机／平板和 TV 使用 Android Keystore 的 AES-GCM 密钥加密后写入私人 SharedPreferences，应用声明 `allowBackup=false`。手动清除为本地删除，远端会话或授权撤销需另有厂商接口。 [pan_creds_ops.rs](../../shared/crates/iris-core/src/pan_creds_ops.rs#L11)、[Windows 存储](../../apps/desktop/rust/src/secure_store.rs#L45)、[Android 存储](../../apps/android/platform/src/main/kotlin/app/irisoptic/platform/KeystoreSecureStore.kt#L17)、[AndroidManifest.xml](../../apps/android/app/src/main/AndroidManifest.xml#L9)
- **验证与状态。** `verify_pan_creds` 调原生驱动，返回账户、会员、容量和错误码，能合并驱动轮换的凭据字段，例如阿里云盘的 `refresh_token`。部分 native `PanError` 在旧边界合并为 `SITE_UNAVAILABLE`，包括网络失败、分享无效和不支持。验证 `valid=false` 因而可能来自暂时网络故障。通用 `iris-account` 已有 `(platform, account_id)`、`SecretVault`、`PendingConfirm` 和 `QrAuthSession`／`PendingContinuation { media_key, line_key, episode_key, reason }`，具有状态机和单测。主线 `IrisCore` 持有 `PanEngine`、`PanQrLoginManager` 和 QR 会话映射，播放和设置目前没有接入通用续接状态机。 [凭据校验](../../shared/crates/iris-core/src/pan_creds_ops.rs#L95)、[错误映射](../../shared/crates/iris-pan/src/driver.rs#L30)、[session.rs](../../shared/crates/iris-account/src/session.rs#L18)、[qr_auth.rs](../../shared/crates/iris-account/src/qr_auth.rs#L24)、[宿主持有对象](../../shared/crates/iris-core/src/lib.rs#L174)
- **扫码回调。** Rust 进程内部发起、轮询和取消，`Confirmed` 先保存凭据，之后只向 UI 返回摘要。已结束或已取消的会话再次顺序轮询会返回未知／已关闭。轮询在锁内读取会话，释放锁后请求厂商，宿主确认分支再写入存储。现有顺序拒绝重复轮询不能作为并发轮询或取消与保存竞态的证明。`Failed` 由 UI 停轮询，现有 Rust 两张表的立即移除条件列的是 confirmed、expired、cancelled。 [会话管理](../../shared/crates/iris-account/src/pan_qr.rs#L168)、[主线保存和取消](../../shared/crates/iris-core/src/pan_qr_ops.rs#L31)
- **现有跨端接口。** Android UniFFI 与 Windows Rust C ABI＋Qt bridge 均已有读取能力／摘要、保存 JSON、清除、校验、扫码 start／poll／cancel。`cleanup_pan_temp` 作为兼容 API 目前返回由播放转存前自动管理，删除账户凭据和清理云端临时文件是两个操作。 [UniFFI](../../shared/crates/iris-ffi/src/lib.rs#L413)、[C ABI](../../apps/desktop/rust/src/source_pack_abi.rs#L79)、[Qt bridge](../../apps/desktop/cpp/CoreBridgeSourcePackPan.cpp#L134)、[清理 API](../../shared/crates/iris-core/src/pan_creds_ops.rs#L122)

| 客户端 | 设置、回调和续播现状 | 源码 |
|---|---|---|
| Windows | 账户设置可按盘扫码或填写，保存／扫码成功刷新摘要并发起校验，也可单独校验与清除。扫码弹窗按会话 ID 接收 Qt 信号，每两秒轮询并防 UI 重入。详情提示进入账户设置，手动重试取当下选中索引。播放器解析控制器另存 notice 并发送信号，扫码确认仍由设置组件消费。 | [设置与登录确认](../../apps/desktop/qml/components/SourcePackAndPanSection.qml#L755)、[扫码轮询](../../apps/desktop/qml/components/PanQrLoginDialog.qml#L98)、[详情重试](../../apps/desktop/qml/components/detail/TitleDetailPage.qml#L289)、[播放器 notice](../../apps/desktop/qml/components/player/PlayerResolveController.qml#L282) |
| Android 手机／平板 | 设置依据宿主能力渲染手填、保存、验证、清除和支持盘的二维码。选集授权提示进入设置时可关闭详情或播放器。详情级 Retry 可重载，详情播放提示可重按当前条目，播放器重试路径使用当前选择或仅关闭提示，视入口而定。共享 ViewModel 在扫码确认后刷新账户、清掉同盘授权提示并校验，未保存原选集并触发原请求。 | [手机设置](../../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/IrisMobileRoot.kt#L197)、[详情导航](../../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/IrisMobileRoot.kt#L546)、[播放器重试](../../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/IrisMobileRoot.kt#L617)、[共享确认](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisSourcePackOps.kt#L293) |
| Android TV | 与手机共用 Core 和 ViewModel，有遥控器设置页、扫码对话框和手填对话框。详情授权提示导航到设置，重试使用当前线／集，播放器按当前名称寻找索引，未命中时可回退为第一个选项。返回或取消控制当前二维码轮询，未接上授权成功后自动恢复原操作。 | [TV 设置](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvSourcePackPanSection.kt#L178)、[TV 详情重试](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvTitleDetailPage.kt#L274)、[TV 播放器重试](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvRootOverlays.kt#L367)、[共享取消](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisSourcePackOps.kt#L256) |

这三个客户端的仓库实现都只接上原生扫码的状态返回。Android 两种 launcher manifest 都未声明授权回调所需的浏览器 intent filter。Windows 已有打开网页的通用能力，网盘设置未接入授权回调或 loopback listener。三端没有统一的短信发送／提交验证、OAuth 设备码或外部浏览器授权码入口。通用播放已有请求代数和 resolver 取消，成功时读取所选集可匹配的历史位置。它们为重试实现提供底层能力，尚缺贯穿登录回调的选择标识。 [Mobile manifest](../../apps/android/app/src/mobile/AndroidManifest.xml#L6)、[TV manifest](../../apps/android/app/src/tv/AndroidManifest.xml#L14)、[播放取消](../../shared/crates/iris-core/src/vod_ops.rs#L273)、[播放历史回填](../../shared/crates/iris-core/src/vod_resolve.rs#L276)

### 各网盘宿主已有能力

`原生扫码` 列仅反映宿主的 `supported_pan_qr_ids()`。现有字段和解码器对接使用的会话格式还需和厂商允许的第三方授权、应用注册／审核、精确 scope、刷新／撤销许可，及选定分享能否播放逐项核对。没有完成这层核对的方法维持隐藏。公开免登路径以本次分享的原生返回为准。 [QR 盘清单](../../shared/crates/iris-account/src/pan_qr.rs#L22)、[原生盘清单](../../shared/crates/iris-pan/src/driver.rs#L12)

| 盘 ID | 已接入凭据／原生扫码 | 现有分享路径 | 宿主证据 |
|---|---|---|---|
| `quark` | Cookie，原生扫码回收会话 Cookie | 认证后分享列表、转存、流，可能滚动更新 Cookie | [quark.rs](../../shared/crates/iris-pan/src/drivers/quark.rs#L39) |
| `uc` | Cookie，原生扫码；驱动复用夸克结构但使用 UC 端点 | 认证后分享列表、转存、流 | [uc.rs](../../shared/crates/iris-pan/src/drivers/uc.rs#L29) |
| `aliyun` | `refresh_token`，原生扫码，驱动换取 access token 并可保存轮换 refresh token | 认证后取分享清单和分享 token、复制到临时目录、取原画或转码流 | [aliyun.rs](../../shared/crates/iris-pan/src/drivers/aliyun.rs#L58)、[续期](../../shared/crates/iris-pan/src/drivers/aliyun.rs#L191) |
| `baidu` | Cookie，原生扫码采集返回会话 Cookie | 认证后列分享、提取码处理、转存、下载／播放 | [baidu.rs](../../shared/crates/iris-pan/src/drivers/baidu.rs#L84)、[转存](../../shared/crates/iris-pan/src/drivers/baidu.rs#L229) |
| `p115` | Cookie，原生扫码生成 Cookie | 认证后的分享列表、领取／转存、下载或播放 | [p115.rs](../../shared/crates/iris-pan/src/drivers/p115.rs#L34) |
| `p189` | 手填 Cookie，原生扫码保存 `access_token`、`session_key`、`session_secret` 等 TV 会话字段 | 公开分享列表及直链，必要时使用网页 Cookie 或 TV 会话获取指定文件下载 URL；TV 会话可刷新 | [p189.rs](../../shared/crates/iris-pan/src/drivers/p189.rs#L38)、[TV 会话](../../shared/crates/iris-pan/src/drivers/p189_tv.rs#L33)、[扫码产生字段](../../shared/crates/iris-account/src/pan_qr_p189.rs#L134) |
| `p123` | 手填 `passport`＋`password` 或 `token`；现有驱动可用账号密码换取或重取 token | 公开分享列表、分享下载信息及普通下载信息回退；带凭据可参与解析，现有此路径没有分享转存调用 | [p123.rs](../../shared/crates/iris-pan/src/drivers/p123.rs#L48)、[解析](../../shared/crates/iris-pan/src/drivers/p123.rs#L151) |
| `p139` | 手填 `authorization`、备选 Cookie，原生扫码列表无此盘 | 公开外链免登列表及取下载直链，受限分享按原生响应判断 | [p139.rs](../../shared/crates/iris-pan/src/drivers/p139.rs#L35)、[解析](../../shared/crates/iris-pan/src/drivers/p139.rs#L120) |
| `xunlei` | 手填账号＋密码、refresh token 或 Cookie；原生驱动有换发及更新凭据路径 | 认证后列表、转存、下载或播放。账号登录或风控功能由当前驱动处理，未接三端短信挑战 | [xunlei.rs](../../shared/crates/iris-pan/src/drivers/xunlei.rs#L29)、[认证驱动](../../shared/crates/iris-pan/src/drivers/xunlei_auth.rs#L1) |

用户授权契约要区分账户可用、选定分享可列／可下载、可转存到本人空间及可删除应用临时文件。现有几个转存驱动会创建 `IrisopticTemp`，按文件名和大小复用匹配项。通用清理流程在配额压力下还可调用驱动的回收站清理，夸克配置实现了相关操作。新入口的写权限能力应只承诺经证据确认的应用临时对象权限，新增授权方式的放行前要核清清理范围和写权限，不用一次 OAuth 授权将账户级删除隐含进播放。 [转存清理](../../shared/crates/iris-pan/src/cleanup.rs#L27)、[夸克清理实现](../../shared/crates/iris-pan/src/drivers/quark.rs#L179)

## 3. 建议契约

### 已有字段与建议增量

| 边界 | 复用现有 | 建议增量 |
|---|---|---|
| 媒体与解析 | `MediaKey{config_id,site_key,item_id}`、`PlayLine.key`、`EpisodeItem{key,name,token}`、`PlayRequest.request_generation`、`PanNotice{error_code,pan,message}`、`SourcePackDetailOutcome` 和 `SourcePackPlayOutcome` | 富结果增加可选 `auth_requirement`。仅由原生宿主对当前操作生成，含短期 `requirement_id`、已确认 `pan_id`、`reason=missing_credentials\|credentials_expired`、`operation=expand_share\|resolve_episode`。稳定文件身份、原始 token、原选集、位置和配置快照留在原生续接记录。`PanNotice` 照常供旧 UI 展示，纯 JS 提示不产生这个字段。 |
| 账户设置 | 现有 `PanCapability{id,name,fields,supports_cleanup}`、`PanFieldSchema`、`PanAccountSummary{pan_id,configured,field_keys,masked_hint}`、`PanVerifyResult` | 单独增加由宿主发布的授权方法描述及本机可用性，字段包括 `method_id`、`kind`、`purposes`、`platforms`、`availability`、`supports_remote_revocation`。账户状态区分 `unconfigured`、`configured_unverified`、`valid`、`expired`、`verification_unavailable`，另记录内部 `credential_revision`。保留单盘单账户的存储兼容。 |
| 授权会话 | `PanQrSessionInfo` 现有 `session_id,pan_id,qr_url,qr_size,qr_bits,expires_in_sec,tip`，`PanQrPollResult` 现有 `session_id,pan_id,state,nickname,message,account_summary` | 新增公共 `auth_attempt_id`、`entry=settings\|playback`、`failure_kind`、`retry_after_ms`、`auth_challenge`、`continuation_result`。厂商挑战的扫码内部 session ID、授权码、PKCE verifier、device code 等由宿主关联维护。新类型独立于现有 QR API，Windows JSON 和 UniFFI 维护相同语义。 |

`PanCapability.fields` 本身是数据表单，`supported_pan_qr_ids()` 是现存扫码实现查询。方法的放行判定应由宿主以原生驱动已验证的凭据类型、厂商许可、所选操作、客户端能力为交集。设置按盘展示所有已放行方法及可管理状态；播放入口再筛选能完成当前分享所需的列举／读取／转存能力。回调或账户身份验证获得的 scopes 也必须覆盖该用途。默认先展示合适的一种，提供同盘其他已放行方式和取消选项。满足公开免登的分享直接播放。 [已有模型](../../shared/crates/iris-model/src/source_pack.rs#L267)、[已有 FFI](../../shared/crates/iris-ffi/src/source_pack_types.rs#L47)

### 同一个入口与响应语义

1. **取得授权入口。** 提议 `open_pan_authorization({ entry }) -> { pan_id, purpose, account_state, methods, request_id }`，其中 `entry = settings(pan_id) | playback(requirement_id)`。播放的凭据需求由被选中的源／线路／集返回，详情聚合提示仅展示状态。宿主记录该播放选择的配置信息、`MediaKey`、`line_key`、`episode_key`、原 token、可用的分享项稳定 ID、此次操作、位置和 `selection_epoch`。同一会话的新选集以新的代数使旧续接失效。UI 可把该表单呈现在原处，取消时维持原条目与焦点。
2. **开始方法。** 提议 `start_pan_authorization({ request_id, method_id }) -> AuthSnapshot`，宿主再次验证盘、用途、方法及请求是否有效。同一 active `request_id` 和方法重复点击返回已有 `auth_attempt_id`。换方法先终止旧尝试，设置调用共享同一方法处理。`AuthSnapshot` 包含 `auth_attempt_id`、`pan_id`、`state`、可选 `challenge`／`retry_after_ms`／脱敏消息。等待状态的 `challenge` 按方法有 `qr{bits,size,expires_at}`、`browser{launch_url,expires_at}`、`device{verification_uri,user_code,expires_at}` 或 `manual{fields}`。`qr_url` 若需显示／打开只交有意执行该动作的本机界面，不进入日志。只有已经有证据支持的短信接口才产生 `sms{masked_destination,expires_at,resend_after}`。
3. **输入或回调。** `advance_pan_authorization(auth_attempt_id, input)` 在原生入口消费方法输入，允许本机轮询、手填或厂商规定的挑战提交。平台从外部重定向交给宿主的 URL 先经严格校验，平台 UI 无需读取回调中的令牌内容。手填仅接收用户本人合法持有、该驱动支持的类型，按 schema 和字段组合校验，敏感值只进入本机宿主。现行 `draft` 字典不进入持久化的 UI 状态。在宿主验证方法绑定及凭据有效后，串行提交同盘安全存储中的凭据及修订号，再返回 `authorized` 和脱敏摘要。授权码交换、刷新及凭据使用只由原生宿主连接受信厂商端点，源码包、同步、导出、遥测和错误详情均排除敏感字段。授权已落盘、账户校验暂时不可用、实际分享可播放是三个可区分结果。
4. **处理续接。** `authorized` 的 `continuation_result` 为 `none`（设置）、`resolved`（原 `SourcePackPlayOutcome`）、`select_episode`（此前只知道分享容器，返回展开详情和原焦点）、`retryable_failure`（延迟后重试相同操作）或 `stale`。有效精确集只消费一次 continuation，从新凭据重跑原操作，保留同一配置／站点／条目／线路和稳定集身份。底层生成新的解析代数。应用请求播放前再比对当前选择代数，保留该集已知位置。不按重载后的索引或同名文件猜集。设置授权没有续接动作。

状态建议为 `awaiting_user`、`awaiting_confirmation`、`verifying`、`authorized`、`cancelled`、`expired`、`failed`，失败另含 `kind` 和是否可重试。`cancel_pan_authorization(auth_attempt_id)` 是幂等操作，及时停止轮询、回调 listener 或正在进行且可取消的请求。宿主用同一账户世代和尝试状态完成最终消费检查，保证一次提交和一次续接，短期终态保留以便重复请求返回已有状态。取消先提交时，迟到确认不会保存或播放。确认已提交后收到取消则终止可取消的续接，已经成功的账户记录仍按实际状态显示。切换集数／站点／来源配置时解除旧续接，用户明确改选后才建新请求。账号清除时同时使同盘待保存、刷新和待用解析结果失效。单盘并发保存和驱动轮换以 `credential_revision` 比对，迟到更新不能复活已清除的凭据。

网络超时、暂时断网、限频和 5xx 返回可重试或确认待定，保留现有账户和选中项。确证 refresh token／会话无效才进入 `credentials_expired`，提示用户选择对应盘的授权方法。分享失效／提取码错误、账号 scope 不足、配额不足、用户拒绝授权分别回报；播放流 URL 过期先用同一集重新获取流。云端转存收到结果前如果网络中断，优先查厂商任务／应用临时对象再决定是否重试写入。远端撤销只由明确支持的已注册方法调用，错误单独回报，本地清除立即阻止后续使用旧凭据。新增详细失败类型应在驱动映射为旧 `SITE_UNAVAILABLE` 前保留。

### 方法与系统回调前提

| 方法 | 发布所需证据 | 客户端处理 |
|---|---|---|
| `browser_oauth` | 厂商允许 Irisoptic 作为已注册原生公共客户端，并有支持的回调和授权码交换条件。记录 client ID、许可 scope、请求集和播放转存所需 API，确认刷新、撤销行为。 | Windows 打开系统浏览器，采用厂商注册允许的 loopback 方案，绑定 `127.0.0.1`／`[::1]` 和临时端口，只接收本次准确路径。Android 手机／平板优先外部浏览器＋已验证 HTTPS App Link，按厂商约定核对应用签名、域和 `assetlinks.json`。Android TV 只有已验证可往返的设备组合才提供浏览器入口。各端同一逻辑校验随机一次性 `state`、明确的 issuer／回调 URI、期限和盘与尝试绑定，使用 PKCE `S256`，原子消费授权码。密钥治理不能依赖在客户端内嵌厂商保密 secret。 [RFC 8252](https://datatracker.ietf.org/doc/html/rfc8252)、[RFC 9700](https://datatracker.ietf.org/doc/html/rfc9700)、[Android App Links](https://developer.android.com/training/app-links/verify-android-applinks) |
| `provider_qr` | 厂商允许第三方接入且扫码产物可在相应驱动用于选定分享，目前代码清单是实现证据。确认客户端各盘及服务端声明的格式、有效期和撤销方式。 | 三端可复用二维码绘制和轮询入口，TV 优先展示已放行 QR。若手机上没有另一台扫描设备，提供同盘已放行的浏览器或手填方式。扫描后等厂商确认，取消／换码时使旧尝试失效。 |
| `device_code` | 厂商须正式支持 OAuth Device Authorization Grant 或内容等价的第三方设备授权接口。`p189` 现有会话路径按厂商扫码处理。 | TV 优先用已放行的设备码，显示验证 URL 及用户码，可选二维码。用户在另一台设备确认，TV 本机轮询，按厂商间隔处理 `authorization_pending`、`slow_down`、拒绝、过期及退避。device code 留原生宿主。 [RFC 8628](https://datatracker.ietf.org/doc/html/rfc8628) |
| `sms` | 厂商须明确允许第三方触发并提交 OTP 并获可供同一分享路径使用的会话。厂商网页自用短信登录不证明这条授权链已具备。 | 当前三个客户端无对应授权入口。若取得许可，在单一会话绑定号码、用途和超时，有明确用户操作、重发间隔、次数限制和取消；TV 可优先选同盘可用的跨设备方法。 |
| `manual` | 用户合法持有且厂商及驱动支持该凭据类型，使用受支持的授权范围。 | 三端复用原生字段 schema，Windows／手机用私密输入，TV 提供遥控器友好输入。字段只提交到本机 Core，验证通过后进入安全存储。无可用方法时保留原选择并提示该盘暂不支持当前授权场景。 |

第三方文档证据应为每个盘单列一张方法记录，至少包含厂商文档和版本、登录与数据 API 的授予主体、三端可用性、应用审核、精确 scopes、凭据类型、刷新／过期／撤销、自己的文件／已分享对象可用能力及本地驱动夹具结果。宿主能力发布对这张记录做白名单放行。各盘官方资质和 scope 的厂商取证由对应平台调研报告提供，本报告的盘表仅形成宿主可以接入或需要补齐的事实清单。

## 4. 验收样例

| 场景 | 请求 | 可观察结果 |
|---|---|---|
| 第二集缺凭据 | 选择站点中的网盘线路 E02，E01 同时存在。原生 `resolve_episode_rich` 返回 `auth_requirement`，用户选择对应盘支持的方法 | 无播放也无云端写入。授权完成后恰好一次重试，原站点／线路／E02 的文件 ID 和播放位置正确，E01 零次。JS 账户字段为零。 |
| 详情只有「整季」 | 原始分享缺凭据，用户选择该占位并授权 | 展开同一分享，恢复到该线路；无确定集身份时返回 `select_episode`，显示列表供选集。 |
| 取消、迟到回调、重复回调 | 等待扫码、设备码、浏览器时取消，随后注入成功两次。另在正常确认后并发注入相同回调 | 取消先发生时零落盘、零播放、保留原条目；正常确认时一次保存、一次解析／播放。错误盘、过期或 `state`／PKCE 无效的回调无副作用。 |
| 授权中换集或切站 | E02 的授权等待中选择 E03 或切源，随后 E02 回调到达 | E02 的旧续接报告 `stale`，E03 选择及焦点保持。新播放请求自己判断凭据状态。 |
| 网络失败与恢复 | 轮询、token 交换、校验或重试原集分别注入超时、429／5xx | 可重试或待确认，旧凭据和选集保留。限频退避，只重跑受影响步骤；授权已保存时重试原集无需再登录。 |
| 真实失效与非授权故障 | 注入厂商定义的凭据撤销，引入一个过期流 URL、一个失效分享和一次配额不足 | 会话失效只对对应盘进入重授权。流 URL 刷新重跑原集解析。失效分享、提取码错误及配额走各自提示。 |
| 设置、清除、并发刷新 | 从设置按盘登录或验证，在后台刷新未返回时清除，再注入迟到成功 | 无播放副作用，设置和播放看到同一账户结果。清除后凭据不可读，迟到刷新不可写回，别的盘仍可用。 |
| 公开分享与方法筛选 | 公开分享、要求转存的分享、缺浏览器的 TV、厂商仅授予自有文件读取，分别测试 | 公开分享直接解析；需转存但授权能力不足时给出权限不足；TV 按本机可用方法展示；只有本人文件 scope 的方法不会被标为能播放所选分享。 |

### 已执行的最小本地验证

从 `43077fb` 导出 Rust workspace 到 host-fixture（当次临时文件 `host-fixture`），只在临时副本扩充原测试。使用 `IrisCore`、QuickJS 源包 bundle、真实 Rust 夸克扫码状态机／驱动、内存 `SecureStore` 和 SQLite、注入的 `HttpFetcher`。厂商、包和流响应均为固定夹具，流上游只指向 loopback。无需真实账号、短信、浏览器和外网请求。 Windows 本机 `rustc 1.100.0`、缓存好的 Cargo 依赖、构建工具和 QuickJS 默认 feature 是复现前提。

```bash
cd 'C:/Users/DEV-WS01/AppData/Local/Temp/tmp.MFoAlPvoKu/host-fixture'
NO_PROXY=127.0.0.1,localhost cargo test --offline --locked --target-dir ../host-cargo-target -p iris-core pan_resolve_tests::source_pack_share_requires_auth_then_retries_same_episode_after_mock_qr -- --exact --nocapture
```

```text
running 1 test
[host fixture] JS credential keys=0, selected E02 blocked, mock QR confirmed and saved, duplicate poll rejected, one E02 transfer and same selection resolved at 42000ms
test pan_resolve_tests::source_pack_share_requires_auth_then_retries_same_episode_after_mock_qr ... ok
test result: ok. 1 passed; 0 failed; 0 ignored; 0 measured; 80 filtered out; finished in 0.04s
```

夹具同时给源包详情提供 raw share、旧 token 和带稳定 `fid` 的 E01/E02。选择第二集后，宿主缺授权并且转存次数为零。模拟扫码返回 `Waiting → Confirmed`，宿主只返回已保存的脱敏摘要，重复 poll 被拒绝。夹具显式用原 `site/item/line/episode` 重调现有 API，确认转存请求只包含 E02 对应的 `f_leg`，且恰好转存一次、返回 loopback 播放链接和 `start_position_ms=42000`。再加载详情时 JS 的凭据键仍为零，过时提示消失。 夹具源码（当次临时文件 `pan_resolve_tests.rs`）、验证日志（当次临时文件 `host-fixture-test.log`）

已验证范围是现有 Rust 宿主的可复用调用链。授权后自动续接、取消竞态、换集、回调安全和网络失效的共同入口属于建议验收。未进行真机、真实厂商登录、实际流媒体取样及全量平台测试。编译有一条原有的 `pan_resolve_ops.rs:183 unused variable: idx` 警告，定向验证退出码为 0。
