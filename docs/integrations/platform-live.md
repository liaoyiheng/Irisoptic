# 平台直播接入开发指南

直播首版只验证哔哩哔哩、虎牙、斗鱼。每个平台以公开匿名访问起步，观众可在平台提供个人登录的场景自愿授权。观众会话只代表用户本人及其现有观看权益。平台应用身份包括开发者账号、应用 ID／密钥和审核权限。只要正常目录、展示或应用内观看的必要路径证实依赖平台应用身份或申请，该平台直接退出首版。画质、备线或弹幕单项达不到准入条件时收起该能力。对尚未证实的目录或端内播放保持关闭。平台必须能在 Irisoptic 内发现、观看和原位换房才显示入口，首版也没有平台房间收藏和投屏入口。[产品约定](../product-behavior.md) · [播放器约定](../player-behavior-proposal.md)

截至仓内 2026-12-05 的匿名取证，虎牙和斗鱼已有按区分页响应，哔哩哔哩已有分区树及公开房态。三家的官网都证实了两间房正片出画与同标签导航，但各端的 Irisoptic 内播和停旧声均待验证。下文区分仓内历史观测、主工作树 WIP 源码行为、当前可以在本地实现或测试的增量。到达 `403`、`-352`、`-412`、验证码和地区／内容限制就终止当前受限操作，保留原因和浏览位置。官网证据供复查，站点公开页面和社区源码本身均无法证明应用内观看、聚合展示或图像缓存的使用条件。[三家历史取证](../live-platform-evidence/mainland.md) · [播放与鉴权研究](../platform-live-research.md)

## 已有代码与目录契约

已提交基线 `5f9f602` 的 `iris-core::live_ops` 有 `PlatformLiveRoom`、`LiveQualityOption` 和 `select_live_room_stream`，校验在线、授权和同档线路索引。已提交的 `parse_live_playlist` 流程用于电视 IPTV。平台目录、观众账号和取流在 WIP `shared/crates/iris-live/src/lib.rs`、`shared/crates/iris-live/src/traits.rs` 和 `shared/crates/iris-live/src/model.rs`。`LiveHubRegistry::with_default_sites` 与 `LivePlatform::all()` 仅注册三家，适配器注入 `iris_net::HttpFetcher`。目录、详情、档位和候选经 `LiveSite` 返回，弹幕有独立的取消令牌。平台直播走该共享 Rust 入口，不走源包解析器。[共享基线](../../shared/crates/iris-core/src/live_ops.rs) · [基线 FFI](../../shared/crates/iris-ffi/src/lib.rs)

| 对象 | 已有行为与开发增量 |
|---|---|
| 平台与目录 | 增加按平台／设备报告的发现、分区、内播、自动播、画质、线路、弹幕能力。`live_categories`、`live_recommend_rooms`、`live_category_rooms` 已有单平台入口。WIP 聚合用同一页号、合并 `has_more` 并按 `online_count` 跨平台排序。首页改用单平台入口和独立页状态，按平台分组或轮转，各组维持原序。只有真正的平台推荐标为「平台推荐」，全站和热度式列表分别按来源标「正在直播」或「热门」。 |
| 分区与续页 | 键用 `(platformId, parentId, categoryId)`，父子 ID 可以同号，`"0"` 可是有效的「全部」。只用取得的同类图片字段，缺图显示名称或占位。现有页号从 1 起，增加实际 `nextPage?`、覆盖范围和过滤前原类目键。按平台和正式房号稳定去重，更新同一项时保持首次出现的位置。过滤后空页且上游仍有下一页时继续有界加载。 |
| 卡片与房态 | 房号跨 Rust、JSON、Kotlin、Qt 用字符串。`LiveRoomItem` 当前只有 `category_name` 等展示字段，详情 `real_room_id` 用于正式房号，`room_id` 可能是别名。增补来源类目键、可选场次 ID、观测时间以及 `online / scheduled / replay / offline / unknown`，三家均无已证实的独立场次契约，未取得时用正式房号并在每次选房重新鉴活。一页目录找不到房间时仍是未知。 |
| 指标 | `online`、`totalCount`、`ol` 对应的平台统计口径待核，用 `metric {kind, value?, observedAtMs}` 保存，对能确认的含义才显示。保留实值 `0`，缺值使用 `null`。计数、下载速度与媒体码率使用独立字段。 |
| 播放会话 | WIP `LiveQuality {quality_id, label, requires_login, sort_weight}` 与 `LivePlayUrl {quality_id, label, url, protocol, headers}`。增加当前会话的实际生效档位、线路 ID、协议、可选有效期及结构化权限和宿主状态。响应只给较低档时保留请求档和实际档。质量排序权重与真实像素、帧率、码率分别保留。单档或无备线时收起对应菜单。 |

核心发现和 URL 入口见 WIP `shared/crates/iris-core/src/live_platform_ops.rs`，模型和错误见 WIP `shared/crates/iris-live/src/model.rs`、`shared/crates/iris-live/src/error.rs`。目录缓存只保存准许保存的元数据，键包含平台、接口、父子区、分页和当前可见性主体。失败允许呈现同键上次成功的陈旧卡片并标时间，起播前重新鉴活。短链按 `live_parse_share_url` 支持范围解析，验证 HTTPS、平台公开房间路径、重定向目标和跳数，用户链接不得携带观众凭据发往其他域。媒体地址、授权头及弹幕票据保持在当前内存会话。日志只留平台、阶段、业务码、HTTP 状态、端、匿名／个人登录分类及耗时。

## 三家平台

以下 `GET` 示例展示仓内证据的匿名目录形态。开发从现有适配器和固定响应开始；上线按相应平台的使用条件与目标端实际完成的观看、切房验收决定。用户登录可补足该账号已有的观看权限，不能替代开发者申请。

### 哔哩哔哩

- **目录与示例。** `GET https://api.live.bilibili.com/room/v1/Area/getList?need_entrance=1&parent_id=0` 历史匿名成功，有 12 个父区。`categories → parse_categories` 读取 `data[].id/name/list` 及子区 `id/parent_id/name/pic`。例如父 `"2"` 网游 → 子 `"86"` 英雄联盟，`pic` 已有匿名 PNG 观测。WIP 的 `recommend_rooms` 使用 `second/getListByArea` 的 `sort=online&page_size=30`；`category_rooms("86", "2", 1)` 走 `second/getList`，带父子区与页号。`parse_area_rooms` 读取 `data.list/has_more`，房卡用 `roomid/title/uname/cover|system_cover|user_cover/face/area_name|parent_name/online/live_status`。`has_more` 支持整数和布尔，缺时当前以 30 条推断。历史对父 `2`、子 `86` 的两个列表样本都返回 `-352`，所以当前只以成功的分区树做本地映射，列表的匿名性、严格类目匹配和续页仍缺证据，不能作为默认候选。官网「推荐直播」原序与 WIP 热度式列表分别表述。[历史目录与列表拒绝](../live-platform-evidence/mainland.md#哔哩哔哩直播)
- **房态与观看。** 公开 `GET https://api.live.bilibili.com/room/v1/Room/room_init?id=31057885` 曾返回 `data.room_id` 与 `live_status=1`，`1918663802` 同样有在线证据。WIP `room_detail` 用 `getInfoByRoom → parse_room_detail`，读取 `room_info.room_id/short_id/live_status/cover/keyframe`、`anchor_info.base_info.uname/face`。在线后 `play_qualities → play_urls` 从 `getRoomPlayInfo` 用 `accept_qn/g_qn_desc` 映射档位和 FLV／HLS 候选。WIP 对访客 `qn >= 400` 标记需登录，检查会话字段存在也会当作已登录，二者都需由实际权益响应校准。媒体候选中的显示档跟随请求；增量应核对实际返回档与已渲染轨道。目前只有官网双房出画，Windows Chromium 的 H5 样本只见播放器壳。保留目录和档位的解析测试；未证实应用内允许的媒体途径之前，本端保持关闭。WIP 搜索、弹幕还含默认访客标识和签名相关分支，生产只接平台正常会话及当前端允许的接口，拒绝时结束操作。WIP `shared/crates/iris-live/src/sites/bilibili.rs`、`shared/crates/iris-live/src/sites/bilibili_parse.rs`。[双房、H5 与控制历史](../live-platform-evidence/mainland.md#哔哩哔哩直播)
- **固定响应。** 仓内真实分区样本固定父 `"2"`、子 `"86"` 和 PNG 字段；下面命令另用成功、`-352` 合成响应区分成功的空列表和访问拒绝。WIP `shared/crates/iris-live/src/sites/bilibili_tests.rs` 中 `categories_and_recommend_rooms_parse_correctly` 验两级树、卡片与续页，`play_qualities_and_urls_enforce_login_and_attach_headers` 验访客档位限制和媒体头。增量用固定响应断言实际返回档与请求档不一致时的状态，以及风险拒绝没有播放重试或登录弹窗。

### 虎牙

- **目录与示例。** `GET https://www.huya.com/cache.php?m=LiveList&do=getLiveListByPage&tagAll=0&gameId=1&page=2` 的历史第 1、2 页各 120 条，`data.totalPage=6` 且 `gid="1"`。游戏 `8` 的第 1 页有 54 条，第 2 页为空。全站历史用 `tagAll=0`，WIP `recommend_rooms → fetch_live_list` 另明确 `gameId=0`；`category_rooms` 使用子区的 `gameId`，当前忽略父区。`parse_live_list_page` 从 `data.datas` 取 `profileRoom/introduction/nick/screenshot/gameFullName/totalCount/liveStatus`，`data.page/totalPage` 判尾。`gid` 当前投影丢失，增量先核对并保留。`totalCount` 样本是十进制字符串，语义待核。WIP `categories` 并发接 `bussLive` 四个父类 `1/2/3/8`，解析 `gid`、`gameFullName/gameShortName` 和 `gameImg/pic`，缺图当前会拼接 JPG。历史官网 `/g` 可见分类和游戏 `1` 的 PNG，`bussLive` 样本仅为 HTML 片段。分区树需要验证当前响应形态，单一父区失败时保留其他有效项，只展示可证实的图片。WIP `shared/crates/iris-live/src/sites/huya.rs`、`shared/crates/iris-live/src/sites/huya_parse.rs`。[历史官网、分区图与两页目录](../live-platform-evidence/mainland.md#虎牙)
- **房态与观看。** `room_detail → fetch_room_detail_inner` 数字房号先读 `profileRoom`，WIP 解析失败时还会读移动房页 `HNF_GLOBAL_INIT` 以识别别名、房态。可保留正常公开别名解析，明确访问被拒时直接结束。历史 `586937`、`988` 的官网房态分别验得 `state=ON/isOn=true/isReplay=false` 和正片。`play_qualities` 用 `vMultiStreamInfo` 的 `iBitRate/sDisplayName`，`play_urls` 以同房档和 `sCdnType` 构造候选，WIP 有 FLV 及满足条件的 HLS、存在媒体签名处理。两个方法都忽略单独传入的 Cookie，档位标记 `requires_login=false`；此前请求的房间数据可随所持会话变化。历史已验证官网观看。工程上先用固定房间响应验证档位/候选投影，再用平台正常提供的媒体候选在本端验首帧与切房。若唯一可用路径要求开发者申请或绕过访问限制，结束该项。WIP `shared/crates/iris-live/src/sites/huya_room_parse.rs`。[双房、线路 DOM 与播放器边界](../live-platform-evidence/mainland.md#虎牙)
- **固定响应。** 下面命令用真实 `profileRoom="10188"`／`totalCount="9052429"` 房卡核对字段类型，并用合成分区卡片、分页外层断言严格类目和尾页。WIP `shared/crates/iris-live/src/sites/huya_tests.rs` 中 `categories_aggregates_four_buss_types`、`recommend_and_category_rooms_parse_live_list`、`room_detail_falls_back_to_hnf_global_init_for_alias_and_replay` 覆盖四类、续页、别名与回放。新增固定响应覆盖父区部分成功以及 `403` 截断详情回退。

### 斗鱼

- **目录与示例。** `GET https://m.douyu.com/api/cate/list` 历史匿名成功；`categories → parse_categories_response` 把 `data.cate1Info[].cate1Id/cate1Name` 和 `data.cate2Info[].cate1Id/cate2Id/cate2Name/icon` 按父 ID 关联。英雄联盟实际父 `1`、子 `1`，已有 208×208 PNG。`recommend_rooms` 用 `GET https://www.douyu.com/japi/weblist/apinc/allpage/6/1`，历史 `data.rl` 有 40 项 `type=1`，与官网「为你推荐」分开命名。`category_rooms("1", "1", 2)` 用 `GET https://www.douyu.com/gapi/rkc/directory/mixList/2_1/2`，`2_` 是接口路由片段，父区关联仍取 `cate1Id`。历史两页各 120 条，只有 105、118 条匹配 `cid2=1`。`parse_room_list_response` 投影 `rid/rn/nn/rs16/ol/c2name/videoLoop`，当前忽略 `cid2`，`pgcnt` 缺失时用非空推断续页。增量按 `cid2` 过滤、按正式房号去重、用 `pgcnt` 判尾，缺页数时以空页、重复页或有界上限收口，记录过滤前后数量。`ol` 的统计含义待核。WIP `shared/crates/iris-live/src/sites/douyu.rs`、`shared/crates/iris-live/src/sites/douyu_parse.rs`。[历史类目、混合列表和分页](../live-platform-evidence/mainland.md#斗鱼)
- **房态与观看。** WIP `room_detail` 读 `betard → parse_room_detail_response`，从 `room.room_id/show_status/videoLoop` 判正式房号、在线和循环回放。`play_qualities`／`play_urls` 调用私有 Web 路径 `fetch_signed_params → fetch_h5_play`，档位为 `multirates.rate/name/bit`，`bit` 用作排序，按同档 `cdnsWithName.cdn/name` 生成候选。源码可带存量个人 Cookie，但尚无可核实的正常应用内取流路径、账户高档权益或声画证据。先用合成响应跑通映射、候选选择与播放交接，再用正常可用的播放路径补两场应用内播放证据。遇到访问限制就返回相应错误。官网 `999` 与 `5681268` 都曾持续解码 1920×1080，`999` 显示「蓝光4M」及赛事视角；视角和 CDN 线路是不同能力。现有证据仅支持官网观看事实及公开目录取样。[双房和控制历史](../live-platform-evidence/mainland.md#斗鱼)
- **固定响应。** 下面命令用仓内 `cid2=6` 的真实房卡和同名类目组合仿混合两页，断言过滤、同号父子键及下一页。WIP `shared/crates/iris-live/src/sites/douyu_tests.rs` 的 `categories_parses_two_level_tree`、`room_detail_maps_online_scheduled_and_offline`、`play_qualities_and_multi_cdn_play_urls` 验两级树、三态和同档多 CDN 映射。增量再验第一页过滤为空仍可继续、第二页去重及缺 `pgcnt` 时停在重复页。

## 观众账号与访问状态

| 平台 | WIP 已实现 | 首版可呈现的动作与缺口 |
|---|---|---|
| 哔哩哔哩 | `start_live_qr_login` 从平台 QR 生成接口读 `data.url/qrcode_key`，返回客户端绘制使用的布尔矩阵；`poll_live_qr_login` 映射 `86101 → WaitingScan`、`86090 → PendingConfirm`、`86038 → Expired`、`0 → Confirmed`，其余码为 `Failed`。确认分支接收平台本次授权返回的会话，安全保存后读 `nav.data.isLogin/uname/mid`。源码 `Confirmed` 也可能带校验失败的 summary。Android 和 Windows 均有桥接入口。 | 先访客看播，只有同房同档明确需要个人登录且当前端支持该正常入口时才展示二维码。用户在平台客户端扫码确认，核验 `summary.status=Valid` 后仅为仍处于原 generation 的房间重做一次原档位请求。取消、过期、明确拒绝或换房立即停止轮询；已授权也仍服从该房权益。WIP 票面声明 180 秒，内存插入时清理阈值 10 分钟，查询时无 TTL 验证，已有飞行中的 poll 在取消后仍可能落库。增量在查找、确认落库前和登出后检查同一活动会话及账号版本；超时按正常票面期限收口。刷新令牌有存储字段，未见此链路的续期或上游撤销实现。 |
| 虎牙 | WIP `save_live_account_cookie` 可存用户传入会话，`verify_simple_probe` 请求 `www.huya.com/`，HTTP 2xx 即返回 `Valid`，没有当前账户身份校验。档位、取流与弹幕实现没有单独按账号兑现权益。 | 访客路径，无扫码和账号输入 UI。源码未证实有能在 Irisoptic 使用的个人授权、会话验证和账号专属档位。首页 2xx 仅按可达处理，存量仅提供清除。 |
| 斗鱼 | WIP 同样可保存会话并探测 `www.douyu.com/`，2xx 即 `Valid`。部分 Web 请求可带会话，没有按账户区分档位的契约；弹幕连接不依赖该会话。 | 访客路径，无扫码和账号输入 UI。主页探测不能确定谁已登录或某档已解锁，存量仅提供清除。 |

账号代码在 WIP `shared/crates/iris-core/src/live_account_ops.rs`、`shared/crates/iris-core/src/live_account_qr.rs`、`shared/crates/iris-core/src/live_account_helpers.rs`。已有 `StoredLiveCreds` 经 `SecureStore` 按 `live_creds:<platform>` 存单账号，`app_settings` 的 `live_account_meta:<platform>` 仅存摘要（显示名、观测状态、时间、脱敏提示及错误等）。Windows 实际使用 `WindowsKeyringStore`／Credential Manager；Android 的 `KeystoreSecureStore` 用 Keystore AES-GCM 加密后写私有偏好。WIP `live_site_and_cookie` 读到会话就传给适配器，和摘要状态没有绑定；网络异常落 `PendingConfirm`，探测 401／403 都落 `Expired`，B 站缺 `isLogin` 的 JSON 也视为过期。增量将明确未登录或失效与权限拒绝、限流、返回异常分开，按当前账号版本读取已验证会话，明确失效时立即停止发送旧会话。公开目录优先匿名。账号摘要与凭据变更需同一版本，防止旧探活覆盖登出。Cookie 与令牌仅在 Rust 授权和同域请求层使用，不写入日志、导出、备份、源包或媒体请求头。[Windows 安全存储](../../apps/desktop/rust/src/secure_store.rs) · [Android 安全存储](../../apps/android/platform/src/main/kotlin/app/irisoptic/platform/KeystoreSecureStore.kt)

`logout_live_account` 当前删除本地安全键并清空摘要。增量同时关闭该平台的 QR、授权续作及会话相关请求，撤掉当前账户的媒体和弹幕，清理该可见性主体的缓存与客户端摘要。可用时由用户继续匿名观看，当前仍需授权的房间停在详情。验清除后同端重启、隔离其他平台、拒绝迟到的扫码／校验完成，并核查数据备份与日志均无凭据。状态建议用未登录／待核验／已登录／明确失效，校验中的暂时失败可保留脱敏原因和手动复查入口。账号设置与高档提示接 WIP `apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisLiveAccountOps.kt`、`apps/desktop/qml/components/LiveAccountLoginModal.qml`。

## 从适配器到实际播放

| 层 | 已有调用顺序 | 要补的行为 |
|---|---|---|
| adapter → core | `LiveSite::{categories,recommend_rooms,category_rooms}` → `IrisCore::live_*`。`live_enter_room` 先 `room_detail`，仅在线执行 `play_qualities → play_urls`；默认取第一个档，明确需登录时可在同房选择免登录档并返回 `fallback_notice`。`live_resolve_play_urls` 重查详情、档位和当前档候选；取流时的 `AuthRequired` 映射为 `auth_required=true`、空 `urls`。WIP 房间入口即写历史，Android 再写一次。 | 入房和切档均重新验证在线与权益，明确支持时默认自动档。只有平台实际允许的同房访客档才能降级。空候选、下播、受限各有状态；若保留已有历史，统一在当前节目出画后写一次。请求携带可取消的 generation 与账号版本，杜绝旧房异步结果提交。WIP `shared/crates/iris-core/src/live_platform_room.rs`、`shared/crates/iris-core/src/live_platform_ops.rs`。 |
| core → Windows → 播放器 | Rust `iris_desktop_live_recommend/category_rooms/enter_room/resolve_urls` → `CoreBridgeNetLive.cpp` 的 Qt 异步 JSON → `NetLivePage` 目录与 `NetLiveHeroStage` 封面。主动打开房间时 `NetLivePage.openRoomRequested → Main.qml → LiveRoomOverlay → MpvVideoItem::loadMediaWithHeaders`。现有 `stopRoomSessionOnly` 停 mpv 和弹幕，完成信号缺独立请求标识，类目结果缺父区 ID。 | Bridge 回传浏览请求 ID、父子区键、房间 generation／画质请求 ID，同房 A→B→A 也按请求世代提交。取流结果进入同一播放器拥有者，先停止旧房，再起新房。以当前房实际呈现和时间／帧推进确认首帧，`MPV_EVENT_PLAYBACK_RESTART` 可用于引擎状态。WIP `apps/desktop/rust/src/live_abi.rs`、`apps/desktop/cpp/CoreBridgeNetLive.cpp`、`apps/desktop/qml/pages/NetLivePage.qml`、`apps/desktop/qml/pages/NetLiveHeroStage.qml`、`apps/desktop/qml/components/LiveRoomOverlay.qml`。[mpv 基线](../../apps/desktop/cpp/MpvVideoItem.cpp) |
| core → Android → 播放器 | `net_live_ops/types/conversions` 经 UniFFI 生成 `iris_ffi.kt`，由 `IrisAppViewModel` 调用 `IrisNetLiveDiscoveryOps` 和 `IrisNetLiveOps`。`enterNetLiveRoom`／`selectNetLiveQuality` 调 `liveEnterRoom`／`liveResolvePlayUrls`；手机和平板 `LiveRoomStreamEffect`、TV `TvLiveStreamEffect` 用 `PlaybackMediaSpec(isLive=true, formatHint, headers)` → `UnifiedIrisPlayerController.load`。已有房间 generation、协程取消、弹幕 session ID 和释放逻辑。 | 补每次画质与线路请求身份和换房时立即停止旧引擎；已请求档或线路在真实首帧后才标为生效。Media3 `onRenderedFirstFrame` 绑定当前媒体；WIP Android mpv 的 `hasRenderedFirstFrame` 部分分支可由加载／缓冲推断，发行验收需真实渲染证据。引擎按设备实际支持的容器和编码选用。WIP `shared/crates/iris-ffi/src/net_live_ops.rs`、`shared/crates/iris-ffi/src/net_live_types.rs`、`shared/crates/iris-ffi/src/net_live_conversions.rs`、`apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisNetLiveOps.kt`、`apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/LiveRoomScreen.kt`、`apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvLivePlayerScreen.kt`。[Android 播放控制器基线](../../apps/android/player/src/main/kotlin/app/irisoptic/player/engine/UnifiedIrisPlayerController.kt) · [绑定脚本](../../tools/build-android-core.ps1) |

首页并行读取可用平台目录，各自保留加载、空页和失败状态。由 `live_enter_room` 内部的 `room_detail` 核对房态，从本端允许自动播放的候选起播，用户主动选房时取消正在执行的自动任务。仅在当前组件明确报告手势要求时原位提供播放按钮。每次换房或退出递增 generation，取消旧详情、取流、授权续作和弹幕，停止旧媒体和音频输出，清空旧流量／尺寸数据。锁定当前输出所有者，只有新会话真实出画才标为播放中。保留本次选中的平台、分区、房间、已加载页、滚动和焦点。换档或同档换线可在旧授权有效时预备新流，在独占输出交接点切换，失败可保留仍可用的同房线路。记录 `selectAt → detailReadyAt → playbackReadyAt → firstContentFrameAt` 与实际节目帧／时间推进，播放器壳、广告和候选 URL 不计入首帧。

| 阶段与结果 | 前端处理 |
|---|---|
| 目录／详情的业务拒绝、`403`、`-352`、`-412`、验证码、地区限制 | 保留原业务原因，结束当前操作并留在原位。对已允许缓存的目录可标陈旧。没有当前端正常观看路径时关闭该平台的入口。 |
| 已确认失效／明确需要个人登录 | 仅打开平台当前支持且允许使用的个人授权入口。用户拒绝、取消或超时，保留同房合法访客流或停在详情。未知 `403` 仍是访问拒绝。 |
| 限流／网络超时／载荷错误 | 429 尊重 `Retry-After` 或窗口，避免同平台请求风暴。可恢复的网络失败有限退避；格式错误和空结果单独显示。媒体超时最多尝试一次同档、同房且当前可用的备线或重试。 |
| 已下播／预告／回放、空媒体候选、不支持、解码错误 | 保留当前目标和正确状态。下播、预告、回放结束自动尝试；实际设备不支持、无候选、解码错误分别提供重试或换房。 |
| 取消或迟到 | 静默丢弃，只有当前房间、generation、档位与账号版本匹配的结果能更新播放器、统计或提示。 |

WIP `LiveError → IrisError` 会把离线、预告及登录映射为字符串前缀的 `InvalidInput`，风险为 `Network("risk_control: …")`，其他 HTTP 场景也有类型丢失。增量在 `map_live_error` 前保留 `stage / reason / httpStatus? / businessCode? / retryAfter?` 并经过 C ABI、UniFFI 和端状态回传。限制类错误保留结构化原因，不交由通用重试或备用协议的分支处理。错误与缓存继续使用当前平台身份，媒体候选只交给会话允许的协议和域。必要的媒体头随生效会话传给引擎，禁止把个人账号会话头附给媒体 CDN 或跨域重定向。WIP `MpvVideoItem::loadMediaWithHeaders` 会记录完整 URL，启用前将该日志替换为协议、线路标识与错误类别等非敏感字段。

### 流量统计

WIP `apps/desktop/cpp/MpvVideoItem.cpp` 和 `apps/android/player/src/main/kotlin/app/irisoptic/player/mpv/MpvPlayerEngine.kt` 观察 `cache-speed` 与视频尺寸，Windows 在文件切换事件清零旧尺寸等状态。WIP `apps/android/player/src/main/kotlin/app/irisoptic/player/exo/ExoPlayerEngine.kt` 的 `ExoMediaTransferTracker` 用 500 ms 桶，在最长 2 s 窗口采样网络媒体字节，跳过非网络请求和列入排除集的 URI／`.m3u8`。`onRenderedFirstFrame`、`onVideoSizeChanged` 与下载采样各报告自己的数据。接直播信息条时按当前媒体 generation 重置实际宽高、线路、下载速度和采样状态，过滤旧下载回调；换档、换线、换房、退出都走同一路径。下载速度用字节/秒，界面转 KB/s 或 MB/s，媒体码率另用 Mb/s。mpv `cache-speed` 在各端以本地已知传输夹具校验口径；环回读取、缓存和目录／封面／弹幕流量不计入媒体网络下载。缺测量时隐藏，已测 0 与尚无数据分开。[播放器信息条约定](../player-behavior-proposal.md) · [Windows 播放器接口基线](../../apps/desktop/cpp/MpvVideoItem.h)

### 弹幕

- 哔哩哔哩 WIP `connect_danmaku` 以正式房号和观众状态查 `getDanmuInfo`，从响应 `token/host_list` 建独立会话，`decode_packets` 映射普通弹幕、醒目留言、礼物与下播。官网匿名样本的弹幕访问要求登录；有正常可用的读取契约及实际权限时才打开连接。WIP `shared/crates/iris-live/src/danmaku/bilibili_ws.rs`。[观众访问历史](../live-platform-evidence/mainland.md#哔哩哔哩直播)
- 虎牙 WIP 用房间详情 `lYyid` 注册分组，`decode_ws_command` 解 Tars 聊天和人数事件；斗鱼 WIP 用正式房号建立 STT 会话，`decode_frames` 以 `chatmsg`、`rss` 映射聊天与下播。两者的方法忽略观众 Cookie。已有的是协议实现与解析证据，未验当前的允许读取范围、端到端持续连接或发送权限。WIP `shared/crates/iris-live/src/danmaku/huya_ws.rs`、`shared/crates/iris-live/src/danmaku/douyu_ws.rs`。
- core `live_start_danmaku` 已有单活 generation、有界队列（128）、本地屏蔽、首条事件后才报 `connected`，`live_stop_danmaku` 可按 session 停止。经 Windows `live_abi_danmaku.rs` 或 UniFFI `FfiLiveDanmakuListener` 把 `sessionId` 和状态交给端。增量将连接条件绑定当前房间、账号和弹幕开关；切房、关闭、登出必停，按 generation／`sessionId` 过滤迟到事件并清空旧覆盖层。只有已证实的事件类型才进入 UI。连接失败只更新弹幕状态，视频继续。下播事件与房态核对后再停止媒体。WIP `shared/crates/iris-core/src/live_platform_room.rs`、`apps/desktop/rust/src/live_abi_danmaku.rs`、`shared/crates/iris-ffi/src/net_live_ops.rs`。

## 本地固定响应与设备验收

从仓库根目录运行下方命令，不访问网络。房卡与类目来自已提交夹具，外层分页、额外房卡及拒绝响应为合成数据。断言验证本指南字段和结果示例，WIP Rust 解析器与客户端另用下方定向入口。[四条目录夹具](../rebuild/fixtures/sample_live_platform_directory.json)

```sh
node -e '
const assert = require("node:assert/strict")
const f = require("./docs/rebuild/fixtures/sample_live_platform_directory.json")
const biliCategories = {code: 0, data: [{id: "2", name: "网游", list: [f.bilibiliCategory]}]}
const biliOK = {code: 0, data: {list: [], has_more: false}}
const biliPage = {code: 0, data: {list: [{roomid: 31057885, title: "固定房卡", uname: "样本主播", online: 0}], has_more: 1}}
const biliDenied = {code: -352, message: "访问受限"}
const classifyBili = (r) => r.code === -352 ? "restricted" : r.code === 0 && r.data.list.length === 0 ? "empty" : "other"
const child = biliCategories.data[0].list[0]
assert.deepEqual([child.parent_id, child.id, child.name], ["2", "86", "英雄联盟"])
assert.match(child.pic, /\.png$/i)
assert.equal(classifyBili(biliOK), "empty")
assert.equal(classifyBili(biliDenied), "restricted")
assert.equal(String(biliPage.data.list[0].roomid), "31057885")
assert.equal(biliPage.data.list[0].online ?? null, 0)
assert.equal([true, 1].includes(biliPage.data.has_more), true)
console.log("bilibili directory and refusal OK")
const huya = {data: {page: 1, totalPage: 2, datas: [{profileRoom: "42", gid: "8"}]}}
const huyaLast = {data: {page: 2, totalPage: 2, datas: []}}
const huyaNext = ({data}) => data.page < data.totalPage ? data.page + 1 : null
const huyaRows = ({data}, gid) => data.datas.filter((row) => row.gid === gid)
assert.equal(huyaRows(huya, "1").length, 0)
assert.equal(huyaRows(huya, "8")[0].profileRoom, "42")
assert.equal(f.huyaRoom.profileRoom, "10188")
assert.equal(f.huyaRoom.totalCount, "9052429")
assert.equal(huyaNext(huya), 2)
assert.equal(huyaNext(huyaLast), null)
console.log("huya directory and paging OK")
const c = f.douyuCategory
const douyuKey = ["douyu", String(c.cate1Id), String(c.cate2Id)]
const douyuPages = [
  {data: {pgcnt: 2, rl: [f.douyuRoom]}},
  {data: {pgcnt: 2, rl: [{rid: 42, cid2: 1}, {rid: 42, cid2: 1}]}},
]
const douyuRows = ({data}) => [...new Set(data.rl.filter((row) => String(row.cid2) === douyuKey[2]).map((row) => String(row.rid)))]
const douyuNext = ({data}, page) => page < data.pgcnt ? page + 1 : null
assert.deepEqual(douyuKey, ["douyu", "1", "1"])
assert.deepEqual(douyuRows(douyuPages[0]), [])
assert.equal(douyuNext(douyuPages[0], 1), 2)
assert.deepEqual(douyuRows(douyuPages[1]), ["42"])
assert.equal(douyuNext(douyuPages[1], 2), null)
console.log("douyu directory, filtering and paging OK")'
```

本次固定响应断言分别输出 `bilibili directory and refusal OK`、`huya directory and paging OK`、`douyu directory, filtering and paging OK`。另在含未合并实现的主工作树用默认 feature 和离线测试验证：`cargo test --offline --locked -p iris-live --lib` 通过 41 项；`cargo test --offline --locked -p iris-core --lib live_account_ops_tests` 通过 8 项；同命令过滤 `live_platform_ops_tests` 通过 8 项。这些是适配器解析、模拟传输、账号状态和房间编排证据。真实账号、目标端首帧和有声切房待联调。WIP 关闭默认 feature 时，`pan_resolve_tests.rs` 引用被 feature 条件屏蔽的 `PanErrorCode`，测试目标报 `E0433`；验证上述 WIP 账号/房间用例请使用默认 feature，并将裁剪构建的测试导入列为整合修正项。

| 定向入口 | 断言 |
|---|---|
| 基线 `cargo test --offline -p iris-core platform_live_room_enforces_status_auth_and_same_tier_line_switching` | 房态、权限和同档线路索引，覆盖基线选流逻辑。 |
| WIP `cargo test --offline -p iris-live --lib` | 三家固定响应的分区、分页、房态、档位与弹幕解析，具体用例见各平台节。后续补拒绝分支、串区、重复页和无权限媒体候选。 |
| WIP `cargo test --offline -p iris-core live_account_`、`cargo test --offline -p iris-core live_platform_` | `MockLiveFetcher`／`MockSite` 覆盖 B 站扫码、过期、取消、会话校验和清除、访客档限制与老弹幕取消。增量断言上一轮扫码或校验在退出后无法重新写凭据，虎牙和斗鱼主页 2xx 无法标记已登录。WIP `shared/crates/iris-core/src/live_account_ops_tests.rs`、`shared/crates/iris-core/src/live_platform_ops_tests.rs`。 |
| WIP `cargo test --offline -p iris-ffi net_live_ops::tests`；Android 在 `apps/android` 执行 `./gradlew.bat --offline :feature-state:testDebugUnitTest --tests '*IrisNetLiveOpsTest'` | 既有 FFI 账号和事件投影、Android 房间 bundle、弹幕、档位授权后恢复。增量让 request ID、父子键、拒绝原因和首帧事件通过正常客户端入口，补同房 `A→B→A` 和同房前档迟回断言。WIP `shared/crates/iris-ffi/src/net_live_ops_tests.rs`、`apps/android/feature-state/src/test/kotlin/app/irisoptic/featurestate/IrisNetLiveOpsTest.kt`。 |

| 开启前验收 | 通过证据 |
|---|---|
| 正常目录 | 逐平台使用可用身份取首、次、尾页和一次空结果，查类目键、覆盖范围、同名或同号分区、去重、原序、有效图片和陈旧状态。B 站在正常路径仍受拒时记录退出依据，虎牙和斗鱼的目录成功也须等此端可合法内播才显示入口。 |
| 首页、首帧与原位切房 | 在本地获准的测试媒体先验 A→B→A、离开、旧响应迟回及明确手势要求。用 A 440 Hz／B 880 Hz 的测试音轨验证切房停旧声且只有一个节目输出，再对每家每端取两个正常可看的新鲜公开房间复验。记录匿名／个人授权状态、第一帧时间、实际节目尺寸与两时点推进。无证据的端保持关闭。 |
| 画质、线路、流量与弹幕 | 只验该会话支持并展示的档和线路，检查实际轨尺寸／帧率、当前媒体字节样本及旧数据清零。弹幕独立验证开关、旧 session 迟回、掉线和登出，视频可继续。 |
| 错误与设备 | Windows 用实际客户端验证全屏、Esc 和音频停止，Android 手机／平板验证触屏、旋转与暂停恢复，TV 验确认、返回、焦点恢复和全屏退出。在本地固定响应复现下播、访问拒绝、429、断网、过期与取消，返回仍处于原分区、房间和滚动位置。 |

## 其他十家排除依据

| 平台 | 排除依据 |
|---|---|
| 抖音直播 | 匿名样本进入验证码页，两房均无视频帧。[历史证据](../live-platform-evidence/mainland.md#抖音直播) |
| SOOP | 匿名目录响应 `-1100`，回环嵌入仅白框。[历史证据](../live-platform-evidence/korea-taiwan.md#soop统一站) |
| NAVER CHZZK | 匿名目录 401，历史直播嵌入无正片证据。[历史证据](../live-platform-evidence/korea-taiwan.md#naver-chzzk) |
| TwitCasting | 外嵌曾出正片，匿名目录 401。[历史证据](../live-platform-evidence/japan.md#twitcastingツイキャス) |
| Niconico Live | 官网可播，观察房间的嵌入响应为 `SAMEORIGIN`，缺正常程序目录证据。[历史证据](../live-platform-evidence/japan.md) |
| OPENREC／mellow-fan | 旧目录已迁移，新站样本只有会员节目的试看证据。[历史证据](../live-platform-evidence/japan.md) |
| 17LIVE 台湾 | 目录和公开房间的匿名样本都遇到 Access Denied。[历史证据](../live-platform-evidence/korea-taiwan.md#17live-台湾) |
| Twitch | 回环嵌入曾出正片，匿名目录 401。[历史证据](../live-platform-evidence/global.md#twitch) |
| Kick | 回环嵌入曾出正片，匿名目录 401。[历史证据](../live-platform-evidence/global.md#kick) |
| YouTube Live | 匿名目录 403，两条嵌入样本均无正片。[历史证据](../live-platform-evidence/global.md#youtube-live) |
