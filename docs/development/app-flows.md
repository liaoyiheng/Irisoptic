# 应用启动、配置、异步续接与账户管理

本章把已确认行为串到真实共享调用。代码路径以 `5f9f602` 为基线；标为「建议新增」的状态与操作便于双端按同一语义实现。UI 的排列以正在制作的新原型为准。

## 1. 每次启动进入追剧，各服务独立初始化

| 操作 | 应用接点 | 状态和故障范围 |
|---|---|---|
| 建立核心 | Android 的 `IrisCoreProvider.createAndroidCore` 创建 native core，`IrisAppViewModel.init` 在后台获得它，再调用 `refreshCoreStatus`、`restoreCachedSourcePack`。Windows `iris_bridge_create(db_path_utf8)` 初始化 bridge 和数据库。测试可用内存库，日常使用稳定的应用私有路径 | 保存 `coreReady` 及初始化错误。先进入追剧路由，核心失败时给可恢复错误；缺单项配置应只影响该功能 |
| 首次打开追剧 | 从 `get_tmdb_config` 加载配置，读 `SecureStore[tmdb_api_key]`、普通设置里的地区、语言、API 及图片基址。默认地区 CN，提交给资料提供方的语言为简体中文。调用 `test_tmdb_connection` 或直接加载本次资料查询 | 缺 Key 时保留用户正在看的栏目。自备 Key 写安全仓，API 基址由用户确认；图片地址仅用于图片。保存成功失效旧缓存，重试原页面 |
| 切换追番 | 独立 Bangumi 主机设置；默认定位今天所处的星期，切到某日只改变当前选择。先加载日历、推荐可独立失败，再按条目 ID 获取详情 | TMDB 未配置时照常打开。WIP 的 `IrisCore::bangumi_calendar_json` 和 `IrisHubOps` 已有对应接点。主机和鉴权数据尚须按[Bangumi 章节](../integrations/bangumi.md)整合 |
| 打开直播 | 只从本地允许的三平台注册表查询目录，分平台返回状态。公开观看先用访客，已配置账号由宿主按平台读取 | 三平台中的某一个失败，仍能查看其他平台。遇必须申请开发者身份的路径，功能能力表移除该路径，不出现申请操作。详见[三平台手册](../integrations/platform-live.md) |
| 打开电视 | 从用户订阅列表和最后成功的频道快照恢复；无订阅时提示添加。添加和手动刷新时才读取频道目录 | 只显示所选源自己的频道、EPG 与错误。增加频道或刷新目录与播放某个 HLS 会话是两种操作，后者自然随媒体清单滚动。见[IPTV 实现](../integrations/iptv.md) |

[Android 创建核心](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisCoreProvider.kt) · [初始化顺序](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisAppViewModel.kt) · [Windows 句柄](../../apps/desktop/rust/src/lib.rs) · [TMDB 配置与缓存](../../shared/crates/iris-core/src/tmdb_ops.rs)

## 2. 一次操作由谁恢复

各端需要显式保存「将要完成的用户动作」，而非靠返回栈猜测。建议用下面的领域状态把获取外部配置、授权和恢复播放连起来。它是当前进程内状态；持久化的观看记录只存已确认的结果及稳定标识。二维码会话、媒体 token、网络请求序号不写成观看历史。

| 待恢复动作 | 必需信息 | 成功与取消 |
|---|---|---|
| `ReturnToCatalog` | 来源服务、条目/查询/筛选、当前页面实例序号 | 设置保存后仅刷新对应服务。用户离开原页终止自动返回 |
| `SearchAfterPackInstall` | 原词、来源栏目、搜索序号 | 首次安装成功取当前有效站点，重新提交同一原词一次。失败显示具体安装错误并保留词；用户可以取消或改词 |
| `ExpandShare` | 站点条目、线路标识、分享身份、请求代次 | 授权后只展开当次分享。授权前只有整季时，列出文件供用户选 |
| `PlaySelectedFile` | `MediaKey`、线路与集键、稳定文件 ID（如已知）、网盘 ID、恢复毫秒、请求代次 | 授权确认后再验明当前选择并重试一次。用户切集或取消则清理 pending。解析出流成功后交接播放器，实际起播时更新本机记录 |

建议通过一个接收动作结果的入口统一驱动，不让“设置页保存成功”和“播放器返回”各自触发第二次重试。可复用 [`PendingContinuation` 和 `QrAuthSession`](../../shared/crates/iris-account/src/qr_auth.rs) 的平台、媒体和选集字段，其余操作身份向上层补齐。

```text
onSelected(site, item, line, episode):
    cancelPriorResolution(); myGeneration = newGeneration()
    keepCurrentSelection(site, item, line, episode)
    await resolveSelected(myGeneration)

onResolveResult(g, result):
    if g != currentSelection.generation: return
    if result.requiresLoginForSelectedPan:
        savePendingForThisSelection(); showSupportedMethodsForPan()
    else if result.direct: handOffToPlayer(g, result.playRequest)
    else: showActionableErrorForThisSelection()

onLoginConfirmed(session, pan):
    pending = takeOnceIfSessionAndGenerationMatch(session, pan)
    if pending exists: retryThatExactActionOnce(pending)
```

`takeOnceIfSessionAndGenerationMatch` 应在同一次原子操作里比对、取出并标记已消费。清除凭据与取消登录使会话作废，防止迟到的轮询重新写回被清除的令牌。如果确认时用户已改为另一集，可继续展示本机已登录的真实状态，但不可跳回旧条目。若再次明确要求授权，停在错误状态，交由用户决定下一步。

### 用一个具体片段串起各层

1. 用户在 TMDB 找到一部剧，记录资料键 `tv/seriesId`；点「找片源」只传 `term="示例剧"` 和来源「追剧」。如果不在资料库，也可由通用搜索直接提交原名。异步联想与正式的跨站查询使用独立请求序号。
2. 未安装源包时保存 `SearchAfterPackInstall`，调用 `install_or_update_source_pack`。已安装时直接查询。安装确认返回的 `SourcePackStatus.installed=true` 后再刷新活动站点。不要把 TVBox 的 `urls[]` 配置确认当成 Source Pack 安装成功。[订阅与运行时](../integrations/playback-services.md)
3. 用户从多个返回中选 A 站，打开 `site_detail_rich`；进入一条线路选 E02。按 `config_id/site_key/item_id` 保存源身份，传入确切线路与 `EpisodeItem`。`resolve_episode_rich` 识别分享 token，原生网盘驱动读取该盘凭据，或给当前操作返回 `pan_notice`。有直连线路也继续保留在原详情中，选择权在用户。
4. 生成 `PlayRequest` 后把 `url/headers/format_hint/subtitles` 和 `request_generation` 交给引擎，进度从 `start_position_ms` 来。旧解析回包不能打开另一个播放器。记录归属在 E02，直到下一集确实播放。用户取消后再次选 B 站，B 站有自己的 `MediaKey` 和进度。
5. 返回资料页时恢复已有资料卡与位置，只刷新因成功播放而改变的最近观看。删除 A 的历史只按 A 的键操作。冷启动从 SQLite 重新投影，避免两端分别维护“最近”和“全部”的副本。

[媒体模型](../../shared/crates/iris-model/src/lib.rs) · [原生解析入口](../../shared/crates/iris-core/src/vod_resolve.rs) · [站点详情](../../shared/crates/iris-core/src/vod_ops.rs) · [共享存储接口](../../shared/crates/iris-core/src/store_ops.rs)

## 3. 设置项的真实存储与副作用

| 设置域 | 读写、更新与状态回报 |
|---|---|
| 资料主机、Key 和地区 | `get_tmdb_config` / `set_tmdb_config` 负责安全仓与普通设置，保存时清缓存；地区默认值与筛选草稿独立。用户修改图片主机后按新的绝对资源地址重新取图。Bangumi 另存基址与图片设置，公开日历访问优先匿名；不得将任意服务的 Key 放进另一个服务的 URL 或日志 |
| 点播订阅 | `source_pack_status` 返回安装状态和站点数量，安装/更新/卸载后刷新 `activeSites`，令条目详情缓存失效。更新包失败保留上次成功激活版本。旧收藏按稳定站点/条目键重开；站点下线时保留可见记录和重新搜索原词的操作 |
| 电视订阅 | 保存各自来源、最近成功目录及加载时间；仅初次添加和手动刷新替换该源快照。源列表管理与当前播放会话分离，删除或失效后保留可恢复的输入，而不会以同名其他源替换。建议的键/事务见[完整模型](../integrations/iptv.md) |
| 网盘账号 | `get_pan_capabilities`、`supported_pan_qr_ids`、`list_pan_account_summaries` → 用户选择该盘支持的方法 → `save_pan_creds`/QR 确认 → `verify_pan_creds`。删除调用 `delete_pan_creds`，只清本地凭据并失效相应缓存。账号探测成功与某个分享可读分别显示 |
| 直播账号 | 观众可匿名时不展示强制登录。WIP `list_live_account_summaries` 读取平台摘要，B 站扫码 start/poll/cancel，虎牙／斗鱼只有对应驱动支持的本人会话入口。登录、验证、退出只作用于独立直播域。一个网盘和一个直播平台同名也不得复用密钥。具体方法与失效语义见[直播手册](../integrations/platform-live.md) |
| 播放偏好和显示 | 自动连播默认 true，本机保存；控件显隐与焦点属于视图瞬态。全屏布局变化不新开播放会话。现有 `get_setting` / `set_setting` 可用于新增命名空间；具体键先查既有设置，保证旧值和缺省值可恢复。倍率、音轨与清晰度等按会话有效能力呈现 |
| 数据维护 | 删除历史、删除收藏、清除本地凭据、清理云端临时文件分别执行各自的操作。导出诊断和备份需复核字段白名单。当前已有备份/更新/诊断基础，可复用基础设施；已确认产品范围仍以功能约定为准 |

跨介质持久化要处理部分失败。例如 `save_pan_creds` 先写安全仓，再把网盘 ID 加入 SQLite 的 `pan_configured_ids`；读取摘要时重新检查对应安全项。若中途失败，返回可重试错误而不显示授权成功，重试幂等更新 ID，修复索引。删除时逆向核对两处并取消对应盘的轮询/刷新。对网络失败标「待确认」，只在明确凭据失效后要求重新授权。[凭据实现](../../shared/crates/iris-core/src/pan_creds_ops.rs) · [扫码实现](../../shared/crates/iris-core/src/pan_qr_ops.rs) · [维护接口](../../shared/crates/iris-core/src/maintenance_ops.rs)

### 播放临时副本怎样自动清理

核心已有 `TempDirOps` 和 `prepare_temp_and_save`。基线会枚举临时目录、按名称与大小复用、按目录内容删除；额度错误可能触发不限定本应用文件的回收站清理。主工作树 WIP 也要单独检查该分支。开发时先修改这条实际调用链，再启用自动清理。目标是直接清理属于本次播放的已用完副本，无需弹窗。

1. 建议新增副本台账，键为 `(pan, account_ref, remote_file_id)`，另存转存请求 ID、分享文件 ID、临时目录 ID 和状态。`account_ref` 用稳定的本机账号引用，禁止填入 Cookie、手机号或令牌。厂商返回目标文件 ID 后才确认归属；同名文件不足以认定归属。已有账号没有台账的旧文件保持原状。
2. 使用前领取租约，播放和投屏可各自持有；再次使用同一副本时复用租约并计数。结束、切集成功或显式停止时释放，最后持有方退出后标记可清理。执行删除前以当前账号和台账复核，只向驱动传已确认的文件 ID。厂商只提供整盘清空回收站时，报告仍然空间不足。
3. 删除结果按 ID 更新。重复回调/重试遇已不存在视为已清理；超时保留待确认记录，下次使用相同账号复核。转存远程成功但本地崩溃、缺少返回 ID 时，只有能从该次任务查到确切目标 ID 才重建归属。断网或退出账号时避免在新账号上清理旧账号 ID。
4. 用本地替身在同一目录造 `owned_finished`、`owned_playing`、`user_added` 三条和一条其他账号同名文件，另给回收站造一条用户文件。配额不足、并发换集及恢复后断言所有删除请求只包含 `owned_finished`。真实用户网盘不参与回归。[现有清理路径](../../shared/crates/iris-pan/src/cleanup.rs)

## 4. 界面状态、返回与失败重试

建议四个一级入口各保留自己的导航栈，进程重启默认追剧。分层返回顺序由播放器/面板状态管理：先处理输入法、展开面板或选择器，再退全屏到页内、详情到列表，最后才离开该栏目。Android TV 的焦点恢复用稳定内容 key；Windows 恢复选中对象及滚动位置；手机旋转只重新绑定视图。主题、动画与焦点反馈应从呈现层消费同一个状态，不能触发第二次解析或写库。切投屏设备与退出遥控界面也要区分。[交互及统计语义](../player-behavior-proposal.md)

| 错误类别 | 可落地的处理与示例 |
|---|---|
| 缺资料配置／包不兼容 | 回到原操作的设置入口；保存后重放合适的动作。清单 `requires` 含宿主未实现的必需能力时提示不兼容，不当作站点无结果 |
| 取消、网络与空结果 | `IrisError::Cancelled` 收起加载；`Network` 给重试；HTTP 200 的 HTML 登录/错误页映射为协议错误，不能覆盖成功空列表。单站失败隔离，其他站照常完成 |
| 登录与实际分享权限 | `PAN_AUTH_REQUIRED`、已确认的 `PAN_AUTH_EXPIRED` 可开启该盘方法；提取码、已失效分享、播放权益、限流与空间不足分别提示。用户取消保留当前站点及选集 |
| 不可播、鬼影与静音残留 | 只接受当前请求的首帧和状态回报；准备媒体失败不提交成功记录。换房、换台后清旧统计、弹幕、音轨。直播无可用能力时原位显示重试/选房；不转外站 |
| 权限或来源失效 | 部分授权过期仍可显示已公开资料。用户自己配置的订阅失效后保留本源上次有效快照；没有快照时展示本源不可用，避免从另一源借数据 |

## 5. 针对共享逻辑的本地验收命令

```bash
cargo test --offline --locked -p iris-core --lib tmdb_config_persists_with_secure_store_isolation_and_normalization
cargo test --offline --locked -p iris-core --lib e2e_vod_flow_resolve_headers_resume_and_cross_line_match
cargo test --offline --locked -p iris-core --lib resolve_episode_cancels_previous_inflight_request
cargo test --offline --locked -p iris-account --lib continuation_only_released_after_confirmed
```

上述四条命令在 `5f9f602` 离线定向运行，各有 1 项通过。它们覆盖配置、共享解析、续播参数、取消和已确认会话的待恢复动作。完整设置页续接需要另用状态层替身验证「配置成功只搜一次」「取消后不自动选线路」「切账号后迟到回调不落库」。现有 Android 的 `tryAutoFallbackNextLine` 是播放错误恢复接点；对网盘登录取消和用户手动换线失败应显式返回当前选择，避免被通用回退接走。[Android 恢复逻辑](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisPlaybackRecoveryOps.kt)
