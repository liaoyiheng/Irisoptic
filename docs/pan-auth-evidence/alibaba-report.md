# Irisoptic 夸克、UC、阿里云盘登录与播放调研

调研日期 2026-12-06。证据分为平台公开资料、仓库实现和离线模拟。HTTP 200 证明相应公开页面或文档可读，模拟通过证明预期响应下的客户端行为。线上凭证发放、实际回调、视频字节读取和终端播放尚未实测。

## 发布范围

| 平台 | 浏览器授权与回调 | 扫码与设备码 | 短信 | 手填 | 选定分享的播放能力 |
| --- | --- | --- | --- | --- | --- |
| 夸克 `quark` | 第三方通用授权、回调和 scope 待平台合作确认 | 仓库有消费者 QR/CAS 模拟。官方电视客户端和社区 TV 驱动另有链路。第三方设备码未证实 | 消费者协议涉及绑定手机号，未证实当前网盘页短信入口或第三方短信授权 | 仓库接收 `cookie`。仅在平台确认该用途及来源后启用 | 仓库模拟转存、清理和取流。合作接口能否解析、转存及播放输入分享待确认 |
| UC `uc` | 公开消费者登录页可访问。第三方网盘授权、回调和 scope 待确认 | 官网有微信扫码、UC 扫码。仓库另有消费者 QR/CAS 模拟，社区另有 TV 驱动。第三方设备码未证实 | 官网列出「短信验证」。第三方短信授权未证实 | 仓库接收 `cookie`。仅在平台确认该用途及来源后启用 | 仓库复用夸克转存及拉流逻辑，UC 模拟覆盖原文件下载分支。第三方权限待确认 |
| 阿里云盘 `aliyun` | 开放平台支持 OAuth 授权码，提供公开客户端 PKCE 和保密客户端方案 | 开放平台支持阿里云盘 App 或微信扫码，同样支持 PKCE。TV 优先用此模式。未证实通用浏览器字码 `device_code` 流程 | 公开授权文档未定义独立短信授权。手机号验证如出现在平台页面，由官方处理 | 现有 `refresh_token` 属消费者会话。开放平台应提供独立凭据类型，手填仅在平台认可的导入场景中启用 | 官方支持用户已获授权的云盘文件。FAQ #35 明确外部分享地址不得直接取视频播放链接 |

## 夸克网盘

- **消费者入口。** 桌面 UA 的官网返回 HTTP 200，页面标题为「夸克网盘 - 网页版丨客户端下载丨安全存储丨极速传输丨阿里云守护」，列出 Windows、电视、手机和平板客户端。「扫码下载」是客户端下载入口。公开页和协议可以证明消费者入口与手机号绑定，本次未确认具体短信登录选项、第三方短信授权、受支持的浏览器回调或字符设备码。打开官网可作为普通浏览入口，产品不可据此宣称能回收播放凭证。 [夸克网盘官网](https://pan.quark.cn/) · [夸克网盘服务协议](https://terms.alicdn.com/legal-agreement/terms/c_platform_service_agreement/20260130142844546/20260130142844546.html)
- **第三方授权证据。** OpenList 的 QuarkTV 文档记录手机扫码后得到 `refresh_token`、设备 ID 和查询令牌，访问范围描述为访问与下载。其「夸克 Open」文档称需自行取得 `AppID` 和 `SignKey`，并明确该接口缺少公开文档。夸克官网还链接了网盘 Skill 的专项场景。上述材料没有给出 Irisoptic 可申请的通用授权合同、scope、回调、凭据期限、撤销、外部分享解析或转存权限。上线前应向夸克确认媒体播放场景、账号主体和申请条件、应用标识、各端回调/扫码、权限清单和流量限制，不借用他方客户端凭据。 [OpenList 夸克/TV/Open](https://github.com/OpenListTeam/OpenList-Docs/blob/51da8eef42200ef985d8ac7cb977108a6e686374/pages/guide/drivers/quark.md) · [夸克网盘 Skill](https://b.quark.cn/apps/quarkcloud_skill_info/routes/V-sc7gOBT)
- **当前实现。** 消费者 QR/CAS 专用流程把确认结果转换为 `cookie`。手填也接收 `cookie`。个人会话无可引用的第三方 scope 或固定寿命。驱动读 `Set-Cookie` 增量更新，识别失效后要求重新授权。设置删除属于本地行为，平台端会话管理及撤销效果待确认。不要在 UI 提供从浏览器提取 Cookie 的步骤。 [pan_qr_providers.rs](../../shared/crates/iris-account/src/pan_qr_providers.rs#L70) · [CAS 轮询](../../shared/crates/iris-account/src/pan_qr_providers.rs#L180) · [quark.rs](../../shared/crates/iris-pan/src/drivers/quark.rs#L39)
- **播放权限。** 驱动持消费者 Cookie 获取分享 `stoken`/列表，随后向账号中的 `IrisopticTemp` 转存，生成原文件下载或转码播放地址，部分请求携带 Cookie、Referer 和 UA。该链使用分享访问、账号文件写入、读取和清理。网页登录、分享提取码和社区 TV 下载都不足以证明这些权限。容量不足分支会传 `None` 调用回收站清理，可永久移除未限定到 `IrisopticTemp` 的项目。上线应将清理限制在应用创建的条目，避免将此动作绑定到登录成功后的自动重试。 [分享及转存](../../shared/crates/iris-pan/src/drivers/quark.rs#L132) · [回收站清理](../../shared/crates/iris-pan/src/drivers/quark.rs#L303) · [取流](../../shared/crates/iris-pan/src/drivers/quark.rs#L354) · [容量重试](../../shared/crates/iris-pan/src/cleanup.rs#L29)

## UC 网盘

- **消费者入口。** 官方桌面网页 HTTP 200，HTML 中列出「微信扫码」「UC扫码」「短信验证」「密码登录」。网站支持手机、电脑、网页和电视的消费者登录。未发短信或扫描二维码。消费者页面的成功会话仍处在平台流程内，未找到能向 Irisoptic 返回网盘授权的官方公开浏览器/短信/设备码合同。 [UC 网盘官网](https://drive.uc.cn/)
- **第三方授权证据。** OpenList 的 UC TV 驱动记录手机扫码、设备及令牌字段以及访问/下载。它描述 TV 客户端链路。UC 网盘通用开发者门户、第三方应用资质、callback/state/PKCE、scope、合法导入来源、刷新和撤销均待 UC 网盘确认。`api.open.uc.cn` 出现在仓库的 UC CAS 配置中，域名中的 `open` 无法证明网盘 OpenAPI 或第三方接入许可。 [OpenList UC/TV](https://github.com/OpenListTeam/OpenList-Docs/blob/51da8eef42200ef985d8ac7cb977108a6e686374/pages/guide/drivers/uc.md) · [UC CAS 配置](../../shared/crates/iris-account/src/pan_qr_providers.rs#L82)
- **当前实现及播放。** `UcDriver` 使用 UC 自己的 endpoint、Referer、UA，复用夸克 `CloudProfile` 的 Cookie 校验、增量更新、分享令牌/列表、转存、取流和清理。手填字段为 `cookie`，凭据期限和云端撤销缺乏公开第三方约定。UC QR mock 覆盖过期、重开并确认。驱动 mock 覆盖账号验证、列表、从分享补齐条目、转存和原文件取流。线上对分辨率、会员、账号容量以及实际媒体读取的支持待验证。复用的回收站容量回退同样存在不可逆的全局清理风险。 [uc.rs](../../shared/crates/iris-pan/src/drivers/uc.rs#L13) · [UC mock](../../shared/crates/iris-pan/src/drivers/uc.rs#L94) · [UC QR mock](../../shared/crates/iris-account/src/pan_qr_tests.rs#L183)

## 阿里云盘及开放平台

### 应用资质与授权

- 创建开发者账号，提供对接应用、ICP备案信息和钉钉联系方式，完成资质审核及客户端实人认证。官方指南预计资质审核约 7 个工作日。通过后注册独立应用，取得自己的 `appId` 和相应接入凭证，配置应用形态及回调，再为接口申请权限。Android 官方 SDK 需在后台启用「公开客户端」「移动端接入」，按文档登记包名和应用签名并实现指定回调 Activity。移动端优先评估系统浏览器及官方 SDK，SDK 接入需要按目标包名和签名实测。 [开发者门户](https://www.alipan.com/developer/f) · [接入流程](https://www.yuque.com/aliyundrive/zpfszx/btw0tw) · [Android 接入](https://www.yuque.com/aliyundrive/zpfszx/qkwg88uf4t483tdi)
- **浏览器。** 官方授权码 `response_type=code`，浏览器经 `GET /oauth/authorize` 后将 code 与原 `state` 回传 `redirect_uri`，通过 `POST /oauth/access_token` 换取 Bearer。文档将 state 设为可选，Irisoptic 应为每次会话生成高熵 state 并严格核对，回调只接受与本次请求匹配的 URI 和平台，匹配成功后一次性消费。公开客户端启用 PKCE `S256`，客户端保留本次 verifier 用于换码，code 10 分钟、一次有效。公开模式文档说明 `access_token` 默认 30 天且不支持刷新。保密客户端在受控后端持有 secret，使用 `expires_in`，刷新令牌 90 天且单次用，串行刷新并持久化替换后的令牌。门户配置及官方 FAQ 支持测试用 IP/局域网 http，并要求已登记的 host 和协议匹配。生产使用受控 HTTPS 回调为稳妥方案，按精确 origin、路径和会话校验，待自有应用实际确认 Windows loopback/动态端口、Android App Links 或自定义 scheme 的支持。 [访问凭证](https://www.yuque.com/aliyundrive/zpfszx/efabcs) · [公开客户端 PKCE](https://www.yuque.com/aliyundrive/zpfszx/eam8ls1lmawwwksv) · [FAQ 第 4 至 6、60、62、69、70 项](https://www.yuque.com/aliyundrive/zpfszx/zscu11)
- **手机扫码。** `POST /oauth/authorize/qrcode` 给出 QR 图片地址和 `sid`，支持 `scopes` 与 PKCE。由阿里云盘 App 或微信扫码，创建设备绑定的本地会话，轮询该 `sid`，识别 `WaitLogin`、`ScanSuccess`、`LoginSuccess` 和 `QRCodeExpired`。`LoginSuccess` 的 `authCode` 用原会话 verifier（公开客户端）或后端（保密客户端）换取 OpenAPI token。无浏览器 redirect。默认 3 分钟，过期或取消停止轮询，旧 `sid` 的迟到结果应拒绝。文档未给出可手输的短设备码。 [手机扫码授权](https://www.yuque.com/aliyundrive/zpfszx/ttfoy0xt2pza8lof) · [FAQ 第 75 项](https://www.yuque.com/aliyundrive/zpfszx/zscu11)
- **短信与手填。** 开放平台列出浏览器授权与手机扫码，未发现允许第三方收集手机号和短信码的 grant/API。官方授权截图中有「获取你的手机号码」的授权示例，这是数据访问权限。公开消费者登录路由可访问，本次未确认官方页面当前是否显示短信选项。现有仓库 QR 走消费者 passport，解析出 `refresh_token`，现有表单手填也送到消费者 `/v2/account/token` 换 token。将 Open Bearer 或 Open refresh token 填给此驱动不会构成已验证接入。新实现应分开保存 issuer、授权类型、应用 ID、scope、有效期及 token，公开客户端只能导入平台确认可供当前应用使用的访问令牌，保密客户端保存和刷新由后端负责。官方基础凭据文档未定义通用手填导入流程，默认隐藏该入口。 [公开授权文档及截图](https://www.yuque.com/aliyundrive/zpfszx/efabcs) · [消费者登录页](https://www.alipan.com/sign/in) · [仓库 QR](../../shared/crates/iris-account/src/pan_qr_providers.rs#L280) · [仓库换码](../../shared/crates/iris-pan/src/drivers/aliyun.rs#L173)
- **清除与撤销。** 本地清除应使该网盘的授权会话及播放链接缓存失效。云端撤销由用户在「阿里云盘 App → 我的 → 设置 → 隐私设置 → 授权管理」执行。开发最佳实践列出撤销后 API 返回 `403 PermissionDenied`。历史授权按增量合并，要降回只读，先撤销再进行只读授权。链接过期、配额不足或访问受限拥有不同处置。 [权限列表](https://www.yuque.com/aliyundrive/zpfszx/dspik0) · [最佳实践](https://www.yuque.com/aliyundrive/zpfszx/rgg2p1qnsfdux61r) · [FAQ 第 59 项](https://www.yuque.com/aliyundrive/zpfszx/zscu11)

### 文件与实际拉流边界

- **自己网盘。** `user:base` 可查基础账号、容量和会员信息。播放再申请 `file:all:read`，并尊重用户选择的备份盘、资源库及文件夹边界。OpenAPI `getVideoPreviewPlayInfo` 用 `drive_id`、`file_id` 和已获授权的 Bearer 取 m3u8，`getDownloadUrl` 取原文件 URL。官方说明分辨率取决于三方权益包，例如无权益包时文档写 LD/SD。处理转码 `running`、地址 TTL、分段 Range 与并发。当前普通/认证应用的下载 URL 等级为 15 分钟/4 小时，普通应用的分片并发上限是单应用单用户 1 秒窗口 3 个。依据接口实际有效期刷新链接，CDN 403 先按链接问题处理。 [权限清单](https://www.yuque.com/aliyundrive/zpfszx/dspik0) · [视频文件播放](https://www.yuque.com/aliyundrive/zpfszx/xegh9q) · [文件下载](https://www.yuque.com/aliyundrive/zpfszx/gogo34oi2gy98w5d#mN50J) · [应用分级](https://www.yuque.com/aliyundrive/zpfszx/mqocg38hlxzc5vcd)
- **选定外部分享。** FAQ 第 35 项直接答复「不能，也不要这样做」。`file:share:write` 对应从已能访问的盘文件 `createShare`。`file:all:write` 对应在已获授权盘内新建、移动、复制、删除，官方文件复制接口输入盘和文件 ID，未提供外部 `share_id` 或提取码转存合同。可让用户去官方网盘自行保存允许转存的内容，再在 Irisoptic 选择已授权盘/文件夹中的具体文件，播放由 OpenAPI 实现。没有可验证的分享与已保存文件对应关系时由用户选文件，别按同名或第一项替代。禁止分发开发者账号凭证和用户取得的私有下载/预览地址。 [FAQ 第 35 项](https://www.yuque.com/aliyundrive/zpfszx/zscu11) · [创建文件分享](https://www.yuque.com/aliyundrive/zpfszx/lylz73ifo1epqz70) · [复制文件](https://www.yuque.com/aliyundrive/zpfszx/gzeh9ecpxihziqrc) · [接入流程的使用场景限制](https://www.yuque.com/aliyundrive/zpfszx/btw0tw)
- **现有仓库。** `AliyunDriver` 可以在缺消费者凭据时尝试列分享。播放先要求消费者 token，尝试向账号临时目录复制后取下载/转码 URL，特定复制错误再尝试非 OpenAPI 的直接分享下载。`AuthExpired` 或取消不会走该回退。驱动 mock 覆盖 token 轮换、`AuthExpired`、分享列表、临时目录清理后转存和取流。OpenAPI 不能复用该 driver 的账号换码、写盘或分享直链分支。建议新建独立只读适配并为外部分享输出不可直取的能力状态。官方应用分级把调用非开放 API 列为风险应用情形。 [aliyun.rs](../../shared/crates/iris-pan/src/drivers/aliyun.rs#L58) · [消费者复制](../../shared/crates/iris-pan/src/drivers/aliyun.rs#L141) · [下载与回退](../../shared/crates/iris-pan/src/drivers/aliyun.rs#L332) · [应用分级](https://www.yuque.com/aliyundrive/zpfszx/mqocg38hlxzc5vcd)

## 终端入口及播放恢复

| 终端 | 已有入口 | 开放平台与降级路径 |
| --- | --- | --- |
| Windows | QML 设置按网盘显示扫码及凭据管理。当前播放失败提示进入设置，播放页有重试当前目标操作。 | 阿里首选默认浏览器及已登记 HTTPS 回调。回到应用无法确认时，可取消该会话并使用官方扫码；loopback 通过登记和实际回调验证后再启用。夸克和 UC 可提示官方网页及返回原条目，导入或扫码需已确认第三方资格。 |
| Android 手机/平板 | 设置有扫码和手填，登录确认后更新摘要、清除对应通知并发起校验。 | 阿里优先系统浏览器和经验证的 App Link，或官方 SDK 已登记的 App/H5 跳转。没有可用回调时走扫码，尤其适合有第二台设备的场景。同屏扫码不可作为唯一入口。夸克、UC 的官方网页登录留在外部浏览器。 |
| Android TV | TV 设置有独立 QR 对话框和手填表单。 | 阿里优先官方二维码并在手机确认，TV 以 `sid` 轮询。能否拉起 TV 浏览器及可靠回调取决于设备和已验证路由，不作为默认依赖。夸克、UC 的社区 TV 通道无法替代合作授权。手填只针对平台允许的类型并保留遥控器返回。 |

源码位置分别是 [Windows 设置](../../apps/desktop/qml/components/SourcePackAndPanSection.qml#L43)、[Windows 播放](../../apps/desktop/qml/pages/PlayerPage.qml#L405)、[手机设置](../../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/MobileSourcePackPanSection.kt#L130)、[TV 设置](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvSettingsScreen.kt#L224) 与 [Android 确认处理](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisSourcePackOps.kt#L293)。`supported_pan_qr_ids` 是本地 QR 驱动的静态清单。核心确认时存入 `SecureStore`，设置已有保存、校验、删除与掩码摘要。`QrAuthSession` 有独立的 `PendingContinuation` 状态模型，当前播放入口没有将它接到扫码或浏览器授权成功路径。 [QR 清单](../../shared/crates/iris-account/src/pan_qr.rs#L22) · [确认持久化](../../shared/crates/iris-core/src/pan_qr_ops.rs#L67) · [凭据管理](../../shared/crates/iris-core/src/pan_creds_ops.rs#L16) · [续播模型](../../shared/crates/iris-account/src/qr_auth.rs#L24)

建议让能力声明同时包含网盘、授权类型、主机及播放作用域。待续操作记录站点、条目、线路、集数和 resolver 输入。仅对可恢复的 `PAN_AUTH_REQUIRED` / `PAN_AUTH_EXPIRED` 展示支持的方法。授权确认且完成所需权限校验后仅重试原操作一次，按会话和目标处理迟到结果，取消回原条目。网络、限流、转码等待、分享过期、无写入权限、容量或链接过期分别提示。明确同意转存后才可写盘，源包、日志和播放器 URL 中避免暴露账号凭据。

## 非实机验证

在仓库根目录用 Git Bash 执行，使用离线 Cargo、本机依赖缓存和本任务的独立临时构建目录。

```bash
export CARGO_TARGET_DIR="$(cygpath -w /tmp/tmp.MFoAlPvoKu)/alibaba-cargo-target"
cargo test --offline --locked -p iris-account --lib pan_qr_tests::
cargo test --offline --locked -p iris-account --lib qr_auth::tests
cargo test --offline --locked -p iris-pan --lib drivers::quark::tests
cargo test --offline --locked -p iris-pan --lib drivers::uc::tests
cargo test --offline --locked -p iris-pan --lib drivers::aliyun::tests
```

| 命令过滤器 | 实际结果 |
| --- | --- |
| `pan_qr_tests::` | 8 通过，0 失败，1 忽略。忽略项会访问线上 QR 端点，未运行。包括 3 家的扫码模拟。 |
| `qr_auth::tests` | 3 通过，0 失败。覆盖成功后释放续播、过期后保留目标、瞬时失败无需登录及日志脱敏。 |
| 三家 `drivers::<provider>::tests` | 各 3 通过，合计 9 通过，0 失败。覆盖请求、解析、转存与生成流地址的模拟。 |

公开资料用 `curl -LsS` 读取，桌面 UA 下 `https://pan.quark.cn/`、`https://drive.uc.cn/` 均返回 HTTP 200，UC 的 HTML 匹配到 `微信扫码|UC扫码|短信验证`。阿里语雀目录和接入、授权码、公开客户端、扫码、权限、FAQ、视频、下载、复制及创建分享等文档的公开 Markdown 读取返回 HTTP 200，最小复核命令如下。

```bash
curl -fsSL 'https://www.yuque.com/aliyundrive/zpfszx/ttfoy0xt2pza8lof/markdown?plain=true' | rg -a 'QRCodeExpired|authCode|code_challenge'
curl -fsSL 'https://www.yuque.com/aliyundrive/zpfszx/zscu11/markdown?plain=true' | rg -a -A2 '别人分享的地址'
```

待验收项包括自有应用与已审批 scope 下的三端真实授权回调、拒绝或取消后的原条目恢复、平台端撤销、已授权素材原文件的 Range 206 和 m3u8 分片读取、会员清晰度，以及复授权后仅重试原集数。分享转存要另外核验供应商许可、用户同意、个人文件隔离及清理范围。按指南未使用真实账号或凭据，未发短信、操作账号或进行设备验收。
