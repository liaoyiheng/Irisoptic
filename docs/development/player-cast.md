# 播放器、播放会话与局域网投屏

对应[产品约定](../product-behavior.md)与[播放器交互约定](../player-behavior-proposal.md)。实现对照基线 `5f9f602`。标为 WIP 的证据来自同一提交上的未合并工作区。首版投屏开放点播与 IPTV，平台直播间不支持投屏。平台直播接入范围为 B 站、虎牙、斗鱼。

## 媒体代理先于引擎装载

从空目录重建时，先实现源包解析结果到代理任务的路由、Range、HLS 子资源与任务释放，取得内核可读取的媒体地址，再绑定播放器。完整调用链和独立冒烟工具见[媒体代理与内核](../rebuild/media-pipeline.md)。

## 三种播放器共享播放会话

Android 手机、平板和 TV 共用 Media3/mpv 适配器，Windows 用 mpv。点播、平台直播、IPTV 各自提供控件和目标解析，复用同一套会话状态和引擎回调语义。平台要求官方嵌入时，可用它公开的宿主接口实现同一适配器；某项能力未公开时按未知处理。重构时，Rust 播放用例统一处理目标身份、回调代次、续播与历史确认；各端实现本机渲染表面、引擎命令和回报适配。每次输出所有权交接由播放会话协调。界面和核心使用[同一组状态与换线样例](../rebuild/architecture.md)。

**基线已实现。** Android 已有 `PlaybackLaunchSpec` → `PlaybackMediaSpec` → `UnifiedIrisPlayerController.load`，控制器暴露 `PlayerSnapshot`、`PlayerProgress`，并负责停用非活动引擎。Media3 的 `ExoPlayerEngine.load` 准备媒体源和外挂字幕，mpv 的 `MpvPlayerEngine.loadInternal` 设置媒体请求头并加载。手机在 `MobilePlayerControllerHost` 绑定 Compose 会话，TV 在 `TvTestPlayerScreen` 绑定。Windows 的 `PlayerSessionLogic.loadPlayback` 把媒体 URL、请求头送到 `MpvVideoItem`，再由 `PlayerPage` 把状态信号转回会话逻辑。现有共有接口主要覆盖原生播放控制，业务目标和错误恢复仍分布在各入口。 [Android 契约](../../apps/android/player/src/main/kotlin/app/irisoptic/player/engine/PlayerContracts.kt) · [控制器](../../apps/android/player/src/main/kotlin/app/irisoptic/player/engine/UnifiedIrisPlayerController.kt) · [Media3](../../apps/android/player/src/main/kotlin/app/irisoptic/player/exo/ExoPlayerEngine.kt) · [Android mpv](../../apps/android/player/src/main/kotlin/app/irisoptic/player/mpv/MpvPlayerEngine.kt) · [手机宿主](../../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/MobilePlayerControllerHost.kt) · [TV 宿主](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvTestPlayerScreen.kt) · [Windows 会话](../../apps/desktop/qml/components/player/PlayerSessionLogic.qml) · [Windows 播放页](../../apps/desktop/qml/pages/PlayerPage.qml) · [Windows mpv](../../apps/desktop/cpp/MpvVideoItem.cpp)

**建议增量。** 复用现有状态容器。每个媒体请求携带递增 `requestId`、`kind`、媒体身份、当前活动线路和预期起播位置。区分正在申请的目标和已确认播放的目标。

| 数据 | 字段和更新边界 |
|---|---|
| 媒体身份 | 点播用 `MediaKey`、`episodeKey`、`lineKey` 加展示标题与选集。平台直播用 `platform`、`roomId`、档位、CDN 候选。IPTV 用源、分组、频道和线路身份。 |
| 解析请求 | 归一为 URL、头、协议或 `formatHint`、可用字幕、档位候选。URL 和请求头留在内存；签名链接过期就重新解析。 |
| 反馈 | `Resolving` → `Connecting` → `Buffering` / `WaitingFirstFrame` → `Playing`、`Paused`、`Ended` 或 `Failed`。播放中可重新缓冲。单独保存当前请求的首帧、位置范围、轨道、实际解码尺寸、统计及最后一次确认的进度。 |
| 能力 | 每次装载和轨道变化更新 `seek` / `seekWindow`、`selectAudio`、`selectSubtitle`、`quality`、`downloadStats` 和投屏能力。加载中未知时禁用对应操作。普通直播、电视直播位置随直播边缘，只有确认时移窗口后才显示可拖动的时间轴。 |
| 失败 | 解析不支持、需解析器、账号授权、连接中断、协议/格式/解码或 DRM 不支持、首帧超时，以及投屏发现/准备/控制失败分别处理。保留目标和可理解的原因，提供重试和对应的选线、换房或选台。取消授权回到原选择，成功后对同一目标重试一次。 |

```text
select(target, resumeIntent):
  request = nextRequest(target)
  persistCheckpoint(confirmed, lastConfirmedPosition)
  invalidatePreviousResolveLoadAndTimers()
  resetStatsAndTransientControls(request.id)
  adapter.stopOldOutputBeforeReplace()
  resolved = resolve(target)
  if current(request): adapter.load(resolved, request.id)

onFeedback(requestId, event):
  if requestId != current.id: return
  updateStateAndCapabilities(event)
  if resumePending and seekSupported: seekOnce(clampToSeekWindow(resumeMs))
  if firstPresentedFrameForCurrentTarget: commitTargetOnce()
  if confirmedProgressForCommittedTarget: persistThrottledProgress()
  if naturalEndForCurrentVod and autoNext: playNextOnCurrentLineOnce()
```

`READY`、下载开始、`FILE_LOADED` 和收到 `Play` 的 HTTP 成功响应只推进各自阶段。Media3 以关联当前媒体的 `onRenderedFirstFrame` 提交视频成功。基线 Android 的 `hasRenderedFirstFrame` 可由其他状态提前置位，手机和 TV 上报线路验证时还存在 `READY && isPlaying && position > initialPosition` 路径。Android mpv 也需把加载／重配置事件与确认出画分开。Windows 可从 `MpvRenderer` 的 `MPV_RENDER_UPDATE_FRAME` 路径取得候选帧信号，在渲染提交后带上当前加载代次，屏蔽退出、Surface 替换或换流穿插的旧帧。无视频的明确音频模式以引擎确认音频输出进入播放作为成功，IPTV 的成功落库仍要求出画。建议 `stop`、解绑 Surface/渲染回调、取消采样和清理会话资源幂等。 [Media3 首帧](../../apps/android/player/src/main/kotlin/app/irisoptic/player/exo/ExoPlayerEngine.kt) · [Android mpv 事件](../../apps/android/player/src/main/kotlin/app/irisoptic/player/mpv/MpvPlayerEngine.kt) · [Windows mpv 渲染](../../apps/desktop/cpp/MpvRenderer.cpp)

### 内核选择、切换与退出

Android 的 `UnifiedIrisPlayerController` 构造器默认 `PlayerEngineKind.EXO`，可选择 mpv。`load` 在启动选定引擎前停止另一个引擎；`switchEngine` 读取旧引擎位置、停止它并以新的 `PlaybackMediaSpec` 重载。Windows 复用 `MpvVideoItem` 和 `MpvRenderer`，播放器业务层只持有会话和当前媒体代次。重构落地时按以下条件移交：

| 操作 | 引擎处理 | 可验收结果 |
|---|---|---|
| 同集改内核／解码设置 | 冻结已确认位置和暂停状态，终止旧音视频输出，向新引擎传本次媒体、请求头和可选字幕，重新枚举轨道。在新引擎报告可定位且媒体身份仍匹配时只 seek 一次 | 仅新引擎推进画面，暂停状态可恢复，首帧前失败不覆盖旧进度 |
| 房间或频道改引擎 | 维持房间/频道身份，从当前节目重新取得有效候选；普通直播从直播边缘起，可时移的流才应用其有效窗口 | 清除旧尺寸、缓存和线路显示，回调仅更新新会话 |
| 进出全屏、退出页面 | 全屏仅移交视图或渲染表面。真正退出才停止播放、解除观察者、释放 surface/渲染上下文、代理任务及采样器；投屏中返回浏览页保留远端会话 | 全屏切换不触发第二次解析，连续返回两次不会残留旧声；迟到 EOF 不会误触连播 |

源包只交付所选媒体及必要请求信息，见[统一对接契约](source-pack-contract.md)。内核初始偏好和源提供的 `format` 属于输入；实际可播放格式、可用轨道、渲染尺寸及硬解生效情况均以该端当前引擎反馈为准。

## 点播解析、续播与本地记录

1. Android `IrisPlaybackOps.playEpisode` 经 UniFFI 调用 `IrisCore::resolve_episode_rich`。Windows `PlayerResolveController.startEpisodeResolve` 调 `CoreBridge.resolveEpisodeAsync`，经 `vod_abi.rs` 输出 `direct`、`needs_parser` 或 `unsupported` 及附带的档位、网盘提示。Rust 解析源包站点、线路和集令牌，并在 `finalize_direct_play_request` 中根据同站作品历史尝试匹配本次集数。`Direct` 进入本机引擎，`NeedsParser` 走现有允许的解析路径。Android 首次播放走 `handleNeedsParserOutcome`，基线 `switchPlayerLineAndEpisode` 的对应分支只给换线提示。Windows `handleLineResolveResult`、`handleMediaSniffed` 最终调用 `PlayerSessionLogic.applyResolvedStream`。带头流按引擎适配传递，签名和头不进入历史。 [Android 入口](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisPlaybackOps.kt) · [Rust 解析](../../shared/crates/iris-core/src/vod_resolve.rs) · [Windows ABI](../../apps/desktop/rust/src/vod_abi.rs) · [Windows 解析控制](../../apps/desktop/qml/components/player/PlayerResolveController.qml) · [Windows 会话](../../apps/desktop/qml/components/player/PlayerSessionLogic.qml)
2. **切集与换线。** 手动换集先保存即将离开的旧集。可信的同集匹配优先用稳定集标识，其次用可唯一对应的季集信息；未知时先让用户在目标线路选集。匹配成功后用切换瞬间的已确认位置，等新流声明可定位后将位置限制在新窗口内并只定位一次。不同集以该集合法初始位置起播，不能继承旧集位置。目标不支持定位时显示从头播放。基线 Android 换线通常使用 Rust 返回的起播位置，`launchResolvedPlayback` 虽已有 `resumePositionMs`，手动切换未普遍传值。Windows `startEpisodeResolve` 的即时续播位置主要给中途 URL 刷新，目前普通手动换线传 `0`。两端都补 `同集匹配 → 快照位置 → canSeek → 首帧确认`。启动失败可调用既有 `decide_playback_recovery`，中途授权链接失效按次数有界刷新；用户取消、退出和自然结束分开归类。 [Android 恢复](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisPlaybackRecoveryOps.kt) · [共享恢复规则](../../shared/crates/iris-core/src/playback_ops.rs) · [Windows 解析控制](../../apps/desktop/qml/components/player/PlayerResolveController.qml)
3. **连播及记录。** 首次自动连播开启，设置改动存本机。仅在自然结束时检查当前线路下一集，关掉开关或最后一集即停在片尾。复用 Android `playNextEpisode` 与 Windows `playNextEpisode`、`handleStateTextChanged`；Windows 还存在片尾跳过自动进下一集的路径，需按确认的自然结束语义处理与跳过片尾的关系。SQLite `watch_history` 键为 `(config_id, site_key, item_id)`，集与线路是记录字段；`IrisStore::upsert_watch_history` 同时服务历史与继续观看。Android `launchResolvedPlayback` 目前在出画前就写初始历史，`IrisWatchHistoryOps.reportPlaybackProgress` 再更新。Windows `saveWatchProgress` 从 mpv 状态写历史；`applyResolvedStream` 在装载时就换 `activeWatchMeta`，需给保存加已确认请求门槛。新集或新线路首帧才改记录，失败保留前一条成功进度。退出、暂停、换流前存最近已确认快照，禁止隐私模式写盘；记录更新后两处列表同步。截图按已确认的媒体身份更新，无法截图时沿用源封面或占位图。线路健康验证单独调用 `report_playback_verified(candidateId, startupLatencyMs, checkedAtMs)`。 [Android 进度](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisWatchHistoryOps.kt) · [记录模型](../../shared/crates/iris-ffi/src/playback_types.rs) · [存储实现](../../shared/crates/iris-store/src/media.rs) · [主键](../../shared/crates/iris-store/src/migrations.rs) · [线路验证](../../shared/crates/iris-core/src/playback_health.rs)

## IPTV 目录、首帧与全屏选台

**基线已实现。** Rust `parse_live_playlist` 支持 M3U、TVBox TXT，`parse_xmltv_guide` 解析 XMLTV。Android `IrisLiveCastOps.loadLiveChannels` → `playLiveChannel` 创建 `isLive` 请求并携带头，手机和 TV 的 `LiveTabScreen` / `TvLiveTabScreen` 提供频道入口。TV 的 `jumpByDigits` 在目录页可用。Windows `LivePage.launchChannel` 将直播目标交给通用播放器，选台通常离开目录，桥接可能只传 URL 数组。Rust `remember_last_live_channel` / `get_last_live_channel` 在 `app_settings` 使用 `live.last_channel.<source_id>`，含源、分组、频道和线路下标，产品入口仍需接入。 [Rust IPTV](../../shared/crates/iris-core/src/live_ops.rs) · [Android IPTV](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisLiveCastOps.kt) · [手机目录](../../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/LiveTabScreen.kt) · [TV 目录](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvLiveTabScreen.kt) · [Windows 目录](../../apps/desktop/qml/pages/LivePage.qml) · [Windows 格式桥接](../../apps/desktop/rust/src/desktop_extra_abi.rs)

**建议增量。** 电视页持有同一个会话，在页内和全屏共享源、分组、频道和备线面板。首次添加源加载并保存成功目录，后续只手动刷新；带上 `sourceId` 和目录请求 ID，仅新鲜响应可更新对应缓存。刷新失败保留该源的旧目录与正在播放的节目。进入电视页恢复最近成功源及节目，恢复时优先匹配源内唯一 `tvg-id`，必要时以源内分组、名称、稳定线路身份消歧。Windows ABI 保留每条线的请求头和协议提示。源切换只影响浏览，用户确认新频道或备线时才停止旧声、按直播边缘启动并等新首帧。失败保留上次成功记录并显示重试、换源、换台。成功后在一次设置提交里记录最近成功源和该频道身份，能读现有按源的旧格式；IPTV 不写点播进度，也不把节目单时间条当成媒体进度。`can_catchup_program` 可供标记授权回看资格，真正能拖动仍依赖播放器给出有效窗口。切换全屏时保留当前目录、频道、线路和播放请求。 [已有电视播放调研](../tv-playback-research.md) · [M3U fixture](../rebuild/fixtures/sample_iptv.m3u) · [TXT fixture](../rebuild/fixtures/sample_tvbox_lives.txt)

## 平台直播原位换房

基线 [Rust 直播模型](../../shared/crates/iris-core/src/live_ops.rs) 有 `PlatformLiveRoom`、`LiveQualityOption`、`select_live_room_stream` 和状态/登录/同档切线的测试。三平台的实际房间流水线参考下表 WIP。

| 平台 | WIP 已有 | 建议增量与断言 |
|---|---|---|
| B 站 | WIP `shared/crates/iris-live/src/sites/bilibili.rs` 提供房间、档位、地址和请求头；WIP `shared/crates/iris-live/src/danmaku/bilibili_ws.rs` 接实时弹幕。 | 访客有可播档才自动起播。高档要求登录时保持原档，授权后对同房重试所选档。人气按平台含义命名。 |
| 虎牙 | WIP `shared/crates/iris-live/src/sites/huya.rs` 提供直播状态、档位和播放地址，WIP `shared/crates/iris-live/src/danmaku/huya_ws.rs` 接房间弹幕。 | 更换同档 CDN 保留档位，若拿不到实际尺寸只显示接口档名。下播、无可播线路时原位显示原因。 |
| 斗鱼 | WIP `shared/crates/iris-live/src/sites/douyu.rs` 提供房间及同档多 CDN，WIP `shared/crates/iris-live/src/danmaku/douyu_ws.rs` 接弹幕。 | 对房间状态、线路不可播和档位受限分开反馈。候选只在当前请求和档位内可用。 |

**WIP 调用顺序。** Android 手机 `LiveRoomScreen` → `LiveRoomStreamEffect`，TV `TvLivePlayerScreen` → `TvLiveStreamEffect`。两端经 WIP `apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisNetLiveOps.kt::enterNetLiveRoom` 调 WIP `shared/crates/iris-ffi/src/net_live_ops.rs`，再到 WIP `shared/crates/iris-core/src/live_platform_room.rs::live_enter_room`；`live_resolve_play_urls` 更新档位及带头线路，`selectNetLiveLine` 从同档候选选择播放。Windows WIP `apps/desktop/qml/components/LiveRoomOverlay.qml::openRoom` → WIP `apps/desktop/cpp/CoreBridgeNetLive.cpp::liveEnterRoomAsync` → WIP `apps/desktop/rust/src/live_abi.rs` → 同一 Rust 核心 → `playStreamEntry` → mpv。弹幕 `live_start_danmaku` / `live_stop_danmaku` 另有房间级生命周期，随离房、换房取消。Android WIP 已有 `roomGeneration` 和房间弹幕过滤；Windows WIP 面板有 `stopRoomSessionOnly`，桥接的房间/画质回包仍应携带请求代次做匹配。Android 两个房间 UI 的文件是 WIP `apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/LiveRoomScreen.kt`、WIP `apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvLivePlayerScreen.kt`。

**建议增量。** 直播首页先从该端有播放能力的推荐房间中尝试自动起播，只有宿主明确需要手势时在原位显示播放按钮。原位选房先显示候选平台、房名和主播，保留当前布局；确认后清除旧声、旧尺寸和聊天，取消上一房解析与弹幕订阅，只接收当前房间及加载代次对应的事件。同一房内快速切两个档位也要对档位请求单独编号。失败原位给重试、换房、允许时切同档 CDN。无时移能力仅显示直播状态，有已知窗口时才提供回看及「回到直播」。访客与用户本人授权能力通过现有适配层；官方组件的指标和快捷键按公开接口。WIP Rust `live_enter_room` 在成功取到房间资料及初始档位后就写历史，WIP Android 又在同一回包到达时调用 `liveRecordHistory`。建议统一从当前房间首次实际播放确认触发一次写入，房间历史继续与点播独立，按 `(platform, roomId)` 保存最近观看时间，并保留隐私模式。 [直播 fixture](../rebuild/fixtures/sample_live_platform_directory.json)

## 统计、档位、字幕与控件

| 项目 | 已有实现 | 建议增量 |
|---|---|---|
| 实际尺寸、下载速度、缓冲 | 基线 Media3 有轨道尺寸与标称码率、进度和缓冲百分比，Windows mpv 有进度和缓冲百分比。WIP 修改 Android `PlayerSnapshot`，`ExoPlayerEngine.onVideoSizeChanged` 和 `ExoMediaTransferTracker` 已产出尺寸、速度/阶段；Android mpv 与 Windows `MpvVideoItem` 已读 `cache-speed` 及尺寸。 | `width×height` 取当前解码输出，切媒体先清空。Media3 用 `max(bufferedPosition - currentPosition, 0)` 得缓冲时长；mpv 用已验证可用的 `demuxer-cache-duration`，`cache-buffering-state` 留给百分比。未知尺寸、无采样和真实零速分别表示。缓冲范围走时间戳；码率 Mb/s 与下载速度 KB/s、MB/s 独立。 |
| 路由和线路 | Rust `probe_play_lines` 和 `report_playback_verified` 记录候选线路状态/探测延迟及本机起播验证，Windows `probeCurrentEpisode` / `applyLineProbeResults` 绑定当集探针结果。 | 流界面分别显示站点/电视源、线路、CDN 和档位。详细信息可标路由类型（直连、本机转接、投屏转接、嵌入）和带时间的线路探测延迟、首帧耗时、缓冲耗时。旧探针只作为历史，当前媒体切换后清除测速和即时状态。 |
| 画质与选轨 | Android `selectPlayerQuality`、Media3 `selectVideoTrack` / `selectAudioTrack` / `selectSubtitleTrack`，mpv 同类方法，Windows `selectQualityByIndex` 及 `MpvTrackHelper`。 | 区分解析器提供的流档位与引擎的自适应轨道。自动模式有解码反馈时显示「自动 · 当前 1080p」，仅档名时显示「画质档位：超清」。切档复用同一会话，点播同集仅在可定位时维持已确认位置；切媒体重新枚举轨道，无法保留时给可用默认。 |
| 字幕和弹幕 | Android `SubtitleSpec` 与引擎字幕、UI `IrisDanmakuOverlay`；Windows `MpvTrackHelper`、`PlayerDanmakuOverlay`。点播弹幕以媒体时钟显示，WIP 直播弹幕走房间事件。 | 字幕、弹幕、信息行各自开关。字幕保留可用语言与关闭项，弹幕遇换集/seek 清除旧队列并从对应时间重建；换房清理上一房数据，保留用户样式偏好，控件避免遮挡字幕。 |
| HUD | 点播已有三端 HUD、缓冲及错误提示。WIP 有房间 HUD 和速率信息显示的基础。 | 默认自动收起，操作、缓冲和面板打开期间按交互需要保留。可独立开启「播放信息常显」，有指标时显示实际尺寸、当前线路和速度。解析时显示解析状态，连接/缓冲/等待首帧分开显示；本地文件显示「本地播放」，嵌入或远端无统计能力时隐藏相关数字并在详情说明。可用时增加视频/音频编码、帧率、音轨、硬解和媒体码率。 |

测速用单调时钟，每秒用过去约 3 秒的有效媒体字节数除以实际采样时长。Media3 从 `TransferListener` 取得当前媒体的网络有效载荷，排除目录/解析请求、字幕、播放列表和读盘命中；经过本机代理时优先取代理的上游媒体字节，避免重复计数或把回环传输当作外网速度。原生 mpv `cache-speed` 先验证采样定义与有效性，能取得可归属的字节时做同口径统计，只有引擎估计值时由详情注明估计来源。切集、线、台、房、seek 或重新装载时清空速度采样；编解码信息在新流确认时填写。WIP `apps/android/player/src/main/kotlin/app/irisoptic/player/exo/LoopbackHttpDataSource.kt` 和修改后的 `ExoMediaTransferTracker` 可验证分段读取及丢弃旧 seek 采样，仍需补跨引擎口径、缓冲秒数和来源标识。 [Media3](../../apps/android/player/src/main/kotlin/app/irisoptic/player/exo/ExoPlayerEngine.kt) · [mpv 属性](../../apps/desktop/cpp/MpvVideoItem.h) · [Windows 选轨](../../apps/desktop/cpp/MpvTrackHelper.cpp) · [线路探测](../../shared/crates/iris-core/src/line_probe.rs) · [Android 弹幕](../../apps/android/player/src/main/kotlin/app/irisoptic/player/danmaku/IrisDanmakuOverlay.kt) · [Windows 弹幕](../../apps/desktop/qml/components/PlayerDanmakuOverlay.qml)

### 设备控制与全屏

| 端 | 基线控件 | 建议增量和交互断言 |
|---|---|---|
| Android 手机／平板 | `MobilePlayerGestures.mobilePlayerGestures` 处理点击、滑动和亮度还原，`MobileTestPlayerScreen` 管理 HUD、选线、设置和全屏控件。 | 单击显隐 HUD。全屏左、右纵滑分别调应用亮度、系统允许的音量，并配反馈和可点控件；点播可定位时横滑预览、松手提交，左右双击 ±10 秒，长按临时 2 倍速、结束或取消时还原。锁屏后留解锁入口。平台直播、IPTV 显式换房、换台，限制点播手势。全屏调整方向、系统栏与 Surface，保留同一请求，退出恢复亮度、系统栏、方向和之前的位置。 [手势](../../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/MobilePlayerGestures.kt) · [手机播放器](../../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/MobileTestPlayerScreen.kt) |
| Android TV | `tvPlayerKeyHandler`、`TvPlayerRuntimeEffects`、`TvPlayerHudBars` 与点播线路抽屉已有 D-pad 处理，电视目录已有数字选台。 | 首次确认唤 HUD，点播聚焦播放/暂停，IPTV 聚焦频道入口。只有点播时间条获焦才接受左右步进，面板打开时方向键只移动焦点。IPTV 隐藏控件时上下换台，有可靠编号时数字直选；全屏常有可唤出的「频道」「换源」，带备线才显示选线。换源或频道面板滚到当前频道，返回按面板 → 全屏 → 页面顺序退出并恢复焦点。直播房间方向键导航房间候选，确认换房。 [按键](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvPlayerKeyHandler.kt) · [HUD](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvPlayerHudBars.kt) · [点播抽屉](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvPlayerLineEpisodeDrawer.kt) |
| Windows | `PlayerPage.toggleFullscreen`、`PlayerStageInput`、`PlayerTimeline` 提供鼠标、键盘和定位；`PlayerSessionLogic.handleSmtcAction` 接 Windows 媒体控制。 | 鼠标移动唤 HUD，空格播放/暂停，双击画面或 F 进退全屏，Esc 先关面板再退全屏与页面。进度条悬停预览，点击或拖动提交，所有换集/换房/换台按钮可聚焦。音量、亮度按宿主能力，嵌入控件内快捷键由官方控件先处理。全屏保留播放器，专用 HDR 窗口交接时停用原视频输出与声音，退回时恢复窗口位置及焦点。 [Windows 播放页](../../apps/desktop/qml/pages/PlayerPage.qml) · [指针输入](../../apps/desktop/qml/components/player/PlayerStageInput.qml) · [时间轴](../../apps/desktop/qml/components/player/PlayerTimeline.qml) |

点播 HUD 主区显示播放/暂停、季集进度、前后集、选线和连播，次区显示倍速、比例、轨道、字幕、弹幕和投屏。直播间显示平台、房间、主播、状态和可得的人气，主操作为换房、音量与全屏。IPTV 显示源、分组、频道号及频道名、当前线路、可用节目单的当前与下一档。无节目单时频道和播放控件仍可用。全屏切换只转换布局所有权；Surface 必须重挂时关联原会话并保存状态，页面真正退出才停止本机播放。

## DLNA 发现、媒体转接与播放交接

### 现有链路和各端缺口

- **共享 Rust。** `discover_dlna_renderers` 发送 SSDP `M-SEARCH` 到 `239.255.255.250:1900`，从应答 `LOCATION` 读取描述，用 `inspect_dlna_renderer` 选含 `AVTransport:1` 的设备，得到友好名、`location`、UDN、服务 ID。`cast_to_dlna_renderer` 对 HTTP(S) URI 发 `SetAVTransportURI(InstanceID=0)` 再 `Play(Speed=1)`。基线没有发起端 Seek、Pause、Stop 或状态查询。`LanServer::bind` 暴露 `/dlna/device.xml`、`/dlna/avtransport.xml`、`/dlna/control/avtransport`，接收 `SetAVTransportURI`、`Play`、`Pause`、`Stop` 并广播 `LanEvent`。SOAP 成功只表示命令被接受；路由没有接收端播放器状态、Seek、进度查询、SSDP 应答/公告或有效的事件订阅。 [共享 DLNA](../../shared/crates/iris-lan/src/dlna.rs) · [接收路由](../../shared/crates/iris-lan/src/server.rs) · [核心封装](../../shared/crates/iris-core/src/cast_ops.rs)
- **Android 手机发起，TV 接收。** 基线 `IrisLiveCastOps.discoverCastDevices` / `castCurrent` 经 UniFFI 扫描、推送当前 URL；本地文件被拒，头和当前进度未传。手机播放器和 TV 端均有发送 UI。首版在手机点播、IPTV 播放器提供同一设备列表，在 TV 设置提供接收开关，运行接收服务、加入对应网卡发现并把 `LanServerHandle.subscribe_events` 的当前接收会话事件交给 `UnifiedIrisPlayerController`。`SetUri` 暂存，`Play` 装载或恢复、`Pause` 暂停、`Stop` 停止并清理。TV 端当前的发送入口不能代表接收已接通。 [Android 投屏](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisLiveCastOps.kt) · [TV 设备面板](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvCastDrawer.kt)
- **Windows 双向。** 已可经 `PlayerCastPanel.sendToDevice` → `CoreBridge::castToDlnaRendererAsync` → `iris_desktop_cast_to_dlna_renderer` 发送。基线 `disconnect` 只清显示状态；WIP 在同路径加 `stopDlnaRendererAsync` → `iris_desktop_stop_dlna_renderer` → `stop_dlna_renderer`，但 `onDlnaStopFinished` 即使失败也清活动设备。应由窗口级会话存 UDN/地址、保持重试上下文。Windows 连接页可经 `CoreBridge::startLanServer` → `iris_bridge_start_lan_server_json` 开 HTTP 服务，接收功能仍需 SSDP 广告/应答、事件订阅到 Qt 线程、绑定 mpv 和读取反馈状态。用独立的接收开关和接收路由生命周期，关闭后撤销公告、停止接收播放。 [发送面板](../../apps/desktop/qml/components/player/PlayerCastPanel.qml) · [Windows 投屏桥](../../apps/desktop/cpp/CoreBridgeCast.cpp) · [Windows 投屏 ABI](../../apps/desktop/rust/src/cast_abi.rs) · [Windows 连接页](../../apps/desktop/qml/pages/ConnectPage.qml) · [LAN 桥](../../apps/desktop/cpp/CoreBridgeUserAndSystem.cpp) · [LAN ABI](../../apps/desktop/rust/src/store_abi.rs)

### 信令和可达媒体

1. 接收开关启用时为选定局域网接口提供设备说明及能到达的 `LOCATION`，处理 SSDP 搜索及生命周期公告。列表按 UDN 去重，缺失 UDN 时用规范化地址，友好名只用于显示。读取服务描述及设备支持的 `protocolInfo`（设备提供时），播放后用 `GetCurrentTransportActions` 或 Irisoptic 自有接收适配器的确认能力更新按钮。内置接收端应提供有效的 `GetTransportInfo`、`GetPositionInfo`、`Seek` 和能力查询；先用带超时的轮询打通反馈，宣告 GENA 支持时再实现订阅、续订、退订和有效通知。
2. 上游媒体对接收器直接可达、且无需额外请求头、符合其格式能力时，传原始播放 URI。签名 URL 要保持完整；SOAP XML 只转义语法字符。需要 `Referer`、`User-Agent` 或用户已授权的请求头，或 URL 指向本机代理/仅本机可见文件时，发起端先创建只给该播放会话用的 LAN 媒体地址。基线 `StreamProxyServer::register_stream` 绑定 `127.0.0.1:0` 供本机使用，直接换 host 给电视会失败。建议复用转发、HLS 重写和 Range 逻辑，单开受限的 LAN 媒体端点，仅发放带期限的会话路径。回环 URL 优先从可信的原始解析描述注册上游，避免再次代理回环地址。媒体协议、容器或编解码超出接收器能力时，提供同源兼容线路或继续本机播放。 [本机流代理](../../shared/crates/iris-net/src/stream_proxy.rs) · [HLS 重写](../../shared/crates/iris-net/src/stream_proxy_hls.rs) · [Range](../../shared/crates/iris-net/src/stream_proxy_range.rs) · [重定向头](../../shared/crates/iris-net/src/stream_proxy_http.rs)
3. 转接只公开已注册的媒体或受控子资源，禁止接收端用任意 URL 通过代理。上游请求头限定原授权域和资源，跨源重定向按现有规则过滤敏感头。保留 MIME、有效 `HEAD`、`Range`、`206`、`Content-Range`，清单的相对分片、子清单和允许访问的资源继续通过会话地址。持续播放时保活，停止后回收映射。Windows 防火墙、局域网隔离和 Android 权限影响发现与 HTTP 可达性，两项分别反馈；首次连接和已有设备使用同一选择流程。

```text
SOAPAction: "urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI"
<InstanceID>0</InstanceID>
<CurrentURI>http://192.168.50.10:8091/media/demo-token/movie.mp4?part=1&amp;v=2</CurrentURI>
<CurrentURIMetaData>[XML 转义后的 DIDL-Lite，含标题、MIME 与 protocolInfo]</CurrentURIMetaData>

Play: <InstanceID>0</InstanceID><Speed>1</Speed>
Seek: <InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>00:12:34</Target>
```

样例是 SOAP envelope 中的参数。`CurrentURIMetaData` 使用标准字段供需要描述的接收器读取，媒体 URL、标题和元数据均正确转义。上游请求头留在发起端内存中的代理凭据配置，不放入 DIDL 或设备状态。

### 发起端状态、进度与退出

```text
Local → Discovering → PreparingMedia → Sending → WaitingRemotePlayback
      → RemotePlaying / RemotePaused / RemoteUnconfirmed
      → Stopping → LocalPlayback / Ended
```

- **交接。** 记录本机确认位置、会话与设备身份。发 `SetURI` 前暂停本机，避免接收器自动出声。开始投送后查询远端。若确认失败且可能已起播，先尝试停止，再按确认结果复原本机。收到远端反馈后把遥控与记录权移交远端。响应无法确认时显示「已发送，设备未回报」，保留当前设备和停止入口。接收器明确支持 Seek 且该媒体能定位才尝试 `REL_TIME` 续播，等待对应位置回读；只有 SetURI/Play 的设备从头开始并提示。起播或重新选台时 IPTV 始终走直播边缘。切换到其他投屏设备前停止旧接收器，换台/选集也要停止旧流及其音频后再激活新媒体。
- **回报。** 遥控暂停/播放、按能力定位、点播选集及 IPTV 选源、换台由发起端发命令。轮询 `GetTransportInfo`、`GetPositionInfo`，读取状态、`RelTime`、`TrackDuration` 和可用的 `TrackURI`；Irisoptic 接收端可额外报告 `sessionId`、当前媒体请求 ID、首帧状态、实际画质和分别标注的统计。只接受当前目标的确认值，超时或缺值保留最后确认位置。获得远端实际位置前，发起端保留本机最后确认进度。只在当前 URI 的位置得到确认后更新；没有首帧字段的接收器可用当前媒体匹配且位置推进作为反馈，不能从 `Play` 应答推断画质和出画。远端确认新集后才提交新的本地历史身份；首版点播投屏中的换线行为待定。远端进度只更新发起端对应站点的本机记录，通用 DLNA URI 不具备站点历史身份时，接收端不创建点播历史。
- **返回。** 手机返回浏览页保持接收端播放，由应用级投屏会话继续收取回报，并保留返回遥控入口。「转回本机」先采最后确认进度，再停止远端，确认旧声停止后在手机按支持的能力续播；「结束播放」停止远端、保存、回到作品。IPTV 结束返回频道页。失联或 Stop 失败时保留设备、最后确认进度、错误和重试入口，明确远端可能还在播放；恢复连接后再确认停止。Windows 作为发起端采用相同规则。接收端本地退出、关闭接收或被另一接收会话替换时停止引擎、解绑事件、发布对应的停止状态，转接流和状态查询按会话结束回收。

## 骨干增量与验收

建议依次落地请求代次与首帧、能力及统计、各端目标和控件、DLNA 接收与状态、最后媒体转接与交接。最小可复现用例先用本地 HTTP 和模拟接收器跑，随后用手机、TV、Windows 核对声音、输入和实际画面。

| 样例 | 操作及必须观察的结果 |
|---|---|
| 点播站点历史与同集切线 | 同站作品第 3 集 A 线在 `754000 ms` 切到可寻址 B 线。人工注入 A 的迟到首帧和 B 的失败；历史仍是 A/第 3 集/最后确认位置。B 成功时只定位一次且画面对应第 3 集，再写 B。用不支持 Seek、无法匹配、其他站点或第 4 集分别重跑，应显示从头/选集，或写入正确的独立记录。A/B 同位置旧存档不能产生新集提交。连播打开时自然结束只触发一次，关闭、最后一集、错误或手动停止均不触发。 |
| 统计、控件和全屏 | 令本地 HTTP 测试流的三秒内媒体有效载荷为 `3000000` 字节，另有字幕下载和读盘。期望约 `1 MB/s`，切线瞬间旧值清空。测自适应 720p → 1080p，实际尺寸跟随当前解码画面；已缓冲位置比当前位置多 `4200 ms` 时显示 `4.2 s`。用触摸、TV D-pad、Windows 键鼠各进退全屏一次，视频不重复解析，声音单路，返回正确焦点。锁屏、手势取消和弹幕开关也走对应状态。 |
| IPTV 恢复和节目单 | 用 [IPTV fixture](../rebuild/fixtures/sample_iptv.m3u) 制作两个源、两个频道和两种音调的流。A 成功，B 在 `READY` 后首帧前失败，重启恢复 A。B 后续成功才改记录。覆盖源刷新 503、节目单缺失、换台旧应答迟到、无时移时间条，以及全屏「频道」「换源」与数字选台。刷新失败继续播放，切到已确认的新频道时旧声停止。 |
| 三平台换房与档位 | 用各平台解析 fixture 加播放器替身。A → B → C，倒序回放 A、B 的解析、弹幕和首帧，最终只显示 C 的身份和反馈，旧声停止。选 C 的受限档维持可播档并提供登录，取消后留 C；平台离线给原位重试或换房，直播房间始终没有投屏动作。 |
| DLNA 信令和可达 URI | 模拟接收器录 `GET device.xml`、`SetAVTransportURI`、`Play`、Seek、状态查询、Stop；设备列表重复应答按 UDN 合并。验证签名 URI 的 `&` 正确转义，模拟接收器能请求中继的 `HEAD`、`Range: bytes=0-1023` 并得到正确 `206`/长度，HLS 清单内资源可达。上游只收到授权头，第三方重定向及 DIDL 无敏感头。过期映射、阻塞的转接和格式不支持有明确降级。 |
| DLNA 接收、交接和降级 | 手机 → Irisoptic TV，Windows → TV，手机 → Windows，各用当前片 `00:12:34` 检查远端确认 Seek 及写入进度。替换为只支持 SetURI/Play 的接收器，从头播放、隐藏定位、保留最后确认位置。再注入有 Seek 无 Position、Stop 超时、设备离线、旧会话位置乱序；UI 不承诺已停止或已续播，重试成功后确认转回本机只有单路音频。退浏览页远端继续，结束播放后双方状态及代理资源清理。 |

现有本地测试入口。以下在仓库根目录运行，Android 用 `apps/android` 目录和预先配置好的本机 JDK/SDK。WIP 命令只在当前已能构建的 WIP 工作副本中执行。

```bash
cargo test --offline --locked -p iris-lan server_dlna_dmr_xml_and_avtransport_soap_roundtrip
cargo test --offline --locked -p iris-net stream_proxy_forwards_range_206_and_head
cargo test --offline --locked -p iris-net stream_proxy_rewrites_hls_relative_segments_and_forwards_auth_headers
cargo test --offline --locked -p iris-core --no-default-features live_ops::tests::
cargo test --offline --locked -p iris-store watch_history_isolation_and_resume_update
```

```bash
cd apps/android
./gradlew --offline :player:testDebugUnitTest --tests app.irisoptic.player.PlayerCoreUnitTest
./gradlew --offline :feature-state:testDebugUnitTest --tests app.irisoptic.featurestate.IrisPlaybackQualityAndRefreshTest
```

WIP Rust 可分别以 `cargo test --offline -p iris-live <测试名>` 跑 `play_qualities_and_urls_enforce_login_and_attach_headers`、`room_detail_qualities_and_play_urls_from_profile_room`、`play_qualities_and_multi_cdn_play_urls`，验证三平台的档位、流候选与正常授权语义。WIP `cargo test --offline -p iris-core live_platform_danmaku_single_active_cancels_old_and_filters_shields` 验证旧房弹幕被取消。基线 SOAP 回环测试断言描述 XML 和命令广播，代理测试断言 Range/HEAD 或清单重写，均应补上表中新的跨端行为断言。 [DLNA 测试](../../shared/crates/iris-lan/src/tests.rs) · [代理测试](../../shared/crates/iris-net/src/stream_proxy_tests.rs) · [Android 核心测试](../../apps/android/player/src/test/kotlin/app/irisoptic/player/PlayerCoreUnitTest.kt) · [点播恢复测试](../../apps/android/feature-state/src/test/kotlin/app/irisoptic/featurestate/IrisPlaybackQualityAndRefreshTest.kt)

### 本次核对结果

- `cargo test --offline --locked -p iris-lan --lib dlna` 实际通过 2 项，0 失败。覆盖 SSDP 辅助逻辑与零超时、接收描述 XML、SOAP 命令和本地事件。较早的 `-p iris-lan -p iris-core dlna` 和单个 SOAP 用例命令在构建阶段超过单次预算，最终以较窄过滤器取得上述结果。
- `cargo test --offline --locked -p iris-net --lib stream_proxy_ -- --skip stream_proxy_concurrent_multi_range_and_lru_cache_on_large_file --skip stream_proxy_retries_truncated_chunk_without_premature_eof` 实际通过 5 项，0 失败。覆盖本机代理的 Range/HEAD、重定向头过滤、HLS URI 重写与请求头、过期／未知路径和容量淘汰。LAN 媒体转接仍待实现。先前单个 Range 用例命令在依赖编译阶段超时。
- 用 Node.js `fs` 和 `vm.runInNewContext` 提取基线实际 QML 函数，替换 Qt 桥与播放器回调。3 项断言通过。`PlayerCastPanel.sendToDevice` 完整传递带查询参数的 URI，`disconnect` 只清本地状态，`LivePage.launchChannel` 将越界线路下标收敛至最后一条备线并保留 `isLive` 与分组。
- Node.js 静态检查确认文中 63 个不同相对链接均可定位到 Git 跟踪文件，15 个列出的 WIP 路径均存在，7 个交付章节齐全，并验证行尾空白与末尾换行。
- Android 单测、WIP 测试与设备验收本次未运行。未连接真机、平台账号或真实云盘。
