# Irisoptic 电视直播恢复与全屏选台调研

基线为 `43077fb`。Android 手机、平板、TV 和 Windows 当前都先打开频道目录，点台后再进入独立播放器。没有一端把「成功观看的源与频道」接入电视页恢复，也没有一端在全屏播放器里提供直播源和频道选择。共享 Rust 已有按源保存频道的能力，可以复用设置存储。全屏选台要同时补上播放会话归属、首帧确认和返回后的焦点。

## 当前入口与完整链路

| 平台 | 复现入口与切源 | 进全屏、切台与首帧 | 返回与再次进入 |
| --- | --- | --- | --- |
| Android 手机 | 底部「直播」进入「电视直播」。选择现有配置中的直播源，再横向选择分组，点频道行或播放按钮。无源时可用右上「+」添加自定义频道。首次没有目录时才加载默认源。切源成功后选第一个分组，显示该源频道，等用户点台。 | 点频道直接在根层弹出占满窗口的 `MobileTestPlayerScreen`。播放器点击画面只切换 HUD，横竖屏通过 HUD 按钮处理。播放器无直播源或频道面板，直播请求只带频道主线路及其请求头。 | 返回先处理投屏面板或展开的控制区，随后关闭播放器并在销毁时释放控制器。原电视页可继续显示已有目录，重启时无上次成功频道可恢复。 |
| Android 平板 | 窗口宽度达到 `600.dp` 时从侧栏「直播」进入。列表及播放逻辑与手机共用；窄窗改走底部导航。 | 与手机共用完整窗口播放器，没有平板专用的页内预览或全屏选台面板。 | 与手机相同。横竖屏、分屏后的视频 Surface 连续性尚未实测。 |
| Android TV | 顶部胶囊栏「直播」。方向键焦点移到频道会更新左侧标题和节目单。用确认键选频道，或选「全屏沉浸观看」。多源时可在直播页切源；直播页数字选台支持最多四位，约 1.2 秒后提交，支持回车键立即提交。 | 选择频道后 `IrisTvRoot` 用 `TvRootPlayback` 替换浏览区。播放器方向键控制 HUD、音量与点播时间轴，确认键可切暂停。现有面板为线路、剧集、清晰度、设置、投屏，没有直播源／分组／频道。直播页数字选台逻辑不在播放器中。 | 返回先关现有面板，再处理纯净模式或退播放器，关闭时释放控制器。面板关闭后常规焦点落到播放键或画面。`SaveableStateProvider("tv-browse")` 可以保留浏览选择／索引，现有显式焦点恢复只针对详情页，没有按当前直播频道定位的逻辑。 |
| Windows | 顶部「直播」进入「直播频道」。用源按钮切订阅，再点分组与频道卡片，可在卡片上选择同台多条线路。也可通过「添加」导入 M3U/TXT 或添加直连。冷启动默认取首个有地址的配置源；无配置源时才尝试已保存的自定义订阅。 | 点频道页面导航到 `PlayerPage`。播放器画面中心双击、F/F11 或全屏按钮可进入窗口全屏，单击通常暂停或播放。现有播放器无直播源／频道面板。电视页传入的 `urls` 不是播放器消费的 `watchMeta.lines`，选中的线路 URL 仅用于这次播放。 | Esc 先关闭帮助、弹出菜单或现有面板，其后退出播放器、还原窗口并调用 `stop`。返回可见 Loader 保留的电视页，进程重启则重新走默认源。电视页没有按当前频道恢复焦点的逻辑。 |

Android 手机／平板入口见 [IrisMobileRoot.kt](../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/IrisMobileRoot.kt#L172)、[LiveTabScreen.kt](../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/LiveTabScreen.kt#L40)、[MobileTestPlayerScreen.kt](../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/MobileTestPlayerScreen.kt#L214) 和 [MobilePlayerControllerHost.kt](../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/MobilePlayerControllerHost.kt#L360)。

Android TV 入口及焦点见 [TvRootOverlays.kt](../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvRootOverlays.kt#L89)、[TvLiveTabScreen.kt](../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvLiveTabScreen.kt#L61)、[TvLiveEpgPanel.kt](../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvLiveEpgPanel.kt#L151)、[IrisTvRoot.kt](../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/IrisTvRoot.kt#L208)、[TvTestPlayerScreen.kt](../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvTestPlayerScreen.kt#L246) 和 [TvPlayerKeyHandler.kt](../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvPlayerKeyHandler.kt#L299)。

Windows 入口见 [LivePage.qml](../apps/desktop/qml/pages/LivePage.qml#L133)、[LiveChannelGrid.qml](../apps/desktop/qml/components/live/LiveChannelGrid.qml#L105)、[MainPageStack.qml](../apps/desktop/qml/shell/MainPageStack.qml#L130)、[Main.qml](../apps/desktop/qml/Main.qml#L271)、[PlayerPage.qml](../apps/desktop/qml/pages/PlayerPage.qml#L143) 和 [PlayerSessionLogic.qml](../apps/desktop/qml/components/player/PlayerSessionLogic.qml#L404)。

## 首帧与本地留存

- 共享 Rust `remember_last_live_channel` 和 `get_last_live_channel` 读写 `app_settings` 中的 `live.last_channel.<source_id>`，记录含 `source_id`、分组名、频道名、线路下标。没有全局最后成功源、稳定频道 ID 或首帧绑定。调用只出现在 Rust 测试，Android UniFFI 与 Windows C ABI 均未暴露这对方法。两端已有通用 `get_setting` / `set_setting` 通道。见 [live_ops.rs](../shared/crates/iris-core/src/live_ops.rs#L159)、[store_ops.rs](../shared/crates/iris-core/src/store_ops.rs#L61) 和 [iris-store/media.rs](../shared/crates/iris-store/src/media.rs#L347)。
- Android 数据库位于应用私有 `filesDir/irisoptic.db`。`iris_config_lives_v1::<config-id>` 缓存配置里的直播源，`iris_custom_lives_v1` 保存自建直连。`playLiveChannel` 只建带 `requestId` 的内存播放请求、清空通用线路。点播验证使用候选 ID，普通直播请求没有它。直播进度明确跳过点播历史。见 [IrisCoreProvider.kt](../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisCoreProvider.kt#L48)、[IrisLiveCastOps.kt](../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisLiveCastOps.kt#L203)、[IrisPlaybackOps.kt](../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisPlaybackOps.kt#L32) 和 [IrisWatchHistoryOps.kt](../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisWatchHistoryOps.kt#L48)。
- Android Media3 有 `onRenderedFirstFrame`，现有 `hasRenderedFirstFrame` 也会被 `STATE_READY` 提前置位。Android mpv 在 `FILE_LOADED` 和 `VIDEO_RECONFIG` 路径也会置位。需要给直播成功记忆使用独立且关联当前媒体请求的首帧信号。现有 `controller.release()` 负责离场；跨引擎切换会停用另一引擎。见 [ExoPlayerEngine.kt](../apps/android/player/src/main/kotlin/app/irisoptic/player/exo/ExoPlayerEngine.kt#L77)、[MpvPlayerEngine.kt](../apps/android/player/src/main/kotlin/app/irisoptic/player/mpv/MpvPlayerEngine.kt#L142) 和 [UnifiedIrisPlayerController.kt](../apps/android/player/src/main/kotlin/app/irisoptic/player/engine/UnifiedIrisPlayerController.kt#L138)。
- Windows 日常数据库位于 Qt `AppDataLocation/irisoptic.db`。`desktop_custom_live_playlist_v1` 在提交订阅时写入，`desktop_custom_lives_v1` 保存直连。`playing` 在 file-loaded 等状态路径即可成立，渲染端另有 `MPV_RENDER_UPDATE_FRAME`。当前播放错误由 `MpvVideoItem` 报出，QML 显示错误与重试，直播不写点播历史。mpv `loadfile replace` 负责更换媒体，离开播放器调用 `stop`；异步流预处理也要跟随新请求失效。Windows ABI 当前把带请求头的流压扁为 URL 数组，合并选台链路时应保留每条线路的数据。见 [main.cpp](../apps/desktop/cpp/main.cpp#L365)、[CoreBridgeExtras.cpp](../apps/desktop/cpp/CoreBridgeExtras.cpp#L156)、[desktop_extra_abi.rs](../apps/desktop/rust/src/desktop_extra_abi.rs#L164)、[MpvVideoItem.cpp](../apps/desktop/cpp/MpvVideoItem.cpp#L247) 和 [MpvRenderer.cpp](../apps/desktop/cpp/MpvRenderer.cpp#L201)。

## 失败后的当前行为

| 场景 | Android 手机／平板／TV | Windows |
| --- | --- | --- |
| A 可用，切到 B 加载失败 | 源按钮的局部状态已指向 B，`IrisLiveCastOps` 的异常分支仍保留 A 的分组、分组索引、频道及 EPG。加载状态结束并填入错误。TV 已有频道时状态区以频道信息为优先，故不能假定所有失败都可见。 | 源按钮已指向 B，旧 `playlistGroups` / `selectedChannelData` 仍可用，状态区显示错误与重试。自定义订阅在请求发出前已落库，在没有配置源的冷启动仍重试这个坏源。 |
| 刷新后原频道消失 | 新目录替换旧目录并重置分组到 0。空解析结果清空直播分组并携带错误。TV 的预览是下标，列表改动后可能对应另一个频道。不会自动播放新位置的频道。 | 成功回包直接替换目录、切到「全部」并选首项，线路下标重置。没有频道时为空，自建频道存在时它们仍会出现在「全部」。没有自动播放。 |
| 频道网址播放失败 | 点击阶段更新 `activePlayback`，新请求没有写入成功记录。引擎错误路径显示播放器错误，保留当前尝试供重试或返回。此次探针实测到发出请求及无写入，播放器错误来自源码核对。 | 真实 QML 错误处理函数以替身播放器验证，错误可见且没有设置写入。返回后页内的点击选择仍在内存，重建电视页时仍按默认源规则加载。 |
| 快速选 B 再选 A，响应乱序 | 会取消上一个 `liveJob`，但当前源归属未放进目录状态；HTTP 下载使用阻塞的 `HttpURLConnection`，取消不会立刻中止阻塞调用。需要请求标识防迟到更新，同时防旧 EPG 沿用。 | `livePlaylistLoaded` / `xmltvGuideLoaded` 回调无请求 ID 或源 ID。探针把旧 A 回包放在 B 回包之后，A 列表覆盖 B，源按钮仍指向 B。 |

没有可比较的「上次成功观看」应用记录，现阶段可观察的是目录与请求状态、订阅设置和点播历史。Android 加载逻辑见 [IrisLiveCastOps.kt](../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisLiveCastOps.kt#L63)，Windows 回包逻辑见 [LivePage.qml](../apps/desktop/qml/pages/LivePage.qml#L239)。

## 建议实现顺序

1. **恢复与选源。** Android 把当前加载的源／分组／目录与待播放请求交给现有共享 ViewModel。Windows 把 `LivePage`、全屏面板和播放桥接到同一个直播状态。目录请求包含源和请求 ID，仅最新且匹配的目录与 EPG 可以提交。选源时展示该源加载态，成功后只列该源分组与频道；错误时展示这次请求的错误与重试，隐藏旧源目录。浏览新源时原频道可以继续播到用户确认换台。
2. **页内与全屏。** 电视页拥有一个播放会话和视频区域。点击画面或全屏按钮只改变布局，Android TV 提供方向键可达的「全屏」动作。全屏 HUD 提供「频道」以及源切换入口，共用电视页的目录状态。Android 尽量复用同一个 `IrisVideoSurface`／控制器，Windows 复用同一个 `MpvVideoItem` 或明确移交并停掉原播放器。进、出全屏不重新请求原频道；Windows 原生 HDR 独立窗口也要遵守单一音频输出。
3. **选台、停旧声、确认首帧。** 确认选台时生成播放请求 ID，立即停止旧媒体与音频，取消旧流准备，再载入目标频道，维持全屏。Media3 以真实首帧事件确认。mpv 需验证所选渲染回调是否确实归属于新媒体，提交时关联当前播放请求与媒体身份，拒绝旧流或旧画面的迟到事件。避免使用 `READY`、`FILE_LOADED`、缓冲完成或一个未归属的渲染帧来写记录。错误和首帧的竞争由同一会话处理。
4. **保存及失败策略。** 在同一次设置写入保存配置范围内最近成功的源、分组、频道以及可选的成功线路。用稳定源标识、自定义频道命名空间和来源内的频道身份。优先匹配唯一 `tvg-id`，缺失或重复时用分组、名称与线路身份消歧，线路下标仅作备选。已有版只有订阅／目录设置的用户从空观看记录启动，只有当前请求成功出首帧才更新。恢复时若源失效、频道消失或起播失败，保留记录，提示故障并允许重试或手动选台；首个可用目录可供浏览。不要把目录默认首项或点击失败写成成功。切换到另一配置后只在该配置范围内解析恢复记录。
5. **全屏面板与键盘焦点。** 打开后以稳定频道 key 滚动并聚焦当前频道，方向键在源、分组和频道间移动，确认键提交。选台期间保留面板，成功后可自动收起，失败时保留失败行供重试。返回先关闭面板并把焦点交到代表当前频道的 HUD 入口，第二次返回退回页内。退全屏后滚动并聚焦当前频道行。TV 通过 `LazyListState` 滚动和 `FocusRequester` 请求焦点。真实离开电视页要停止播放；冷启动和再次进入则读成功记录并页内恢复。

## 本地验证

从仓库根目录运行以下命令。探针、构建输出与日志均在任务说明的临时目录。设备发现只运行了 `adb devices -l`，列出两个连接设备，没有可确认的测试身份。未向它们发送命令，也未使用现有 Windows 用户窗口。

| 平台 | 执行命令／覆盖 | 真实结果 |
| --- | --- | --- |
| Android 手机／平板／TV 共享状态 | `bash /tmp/tmp.nOdmGuDUCW/tv-playback-android-probe.sh`。用本机已有 JDK 和 Kotlin 编译器编译原始 `IrisLiveCastOps.kt`，HTTP、解析输入和设置存储为内存替身。 | 五个检查通过。坏源保留旧分组及 EPG，刷新移除消失频道，有效空目录清空分组，切台生成新请求但无成功记录，重建取首源且不自动起播。见 Android 探针（当次临时文件 `TvPlaybackProbe.kt`）。 |
| Windows 电视页与播放器逻辑 | `node /tmp/tmp.nOdmGuDUCW/tv-playback-desktop-probe.cjs`。从当前 QML 和 JS 提取原函数，模拟 Qt 状态属性、桥接和播放器。 | 六个检查通过。覆盖默认源、B 坏源留 A、旧响应覆盖、错误不写设置、现有 Esc 两段行为、清空刷新和自定义坏源持久化。见 Windows 探针（当次临时文件 `tv-playback-desktop-probe.cjs`）。 |
| Windows Rust 桥接 | `cargo test --offline --locked -p iris-desktop-bridge --no-default-features --lib extra_abi_live_xmltv_and_site_benchmark_work_with_local_http`。仅用本地 HTTP fixture，不打开界面。 | 1 个测试通过，解析了 M3U 和 XMLTV，验证了站点 503。该现有测试里的 503 属于站点探测，直播源失败由前述 QML 探针覆盖。见 桥接日志（当次临时文件 `desktop-abi.log`）。 |
| 共享核心 | `cargo test --offline --locked -p iris-core --no-default-features --lib live_ops::tests::`。Rust 输出目录通过 `CARGO_TARGET_DIR` 指向临时目录。 | 4 个测试通过，含 M3U/TXT 和按源保存／读取频道。该测试直接调用 Rust 接口，不覆盖两端应用恢复。见 核心日志（当次临时文件 `core-tests.log`）。 |

Android 现有定向用例验证自建频道设置、加载与分组、直播请求跳过历史。Android Studio 自带 JBR 25 返回 `25.0.4`，首次改用 JDK 21 时原构建目录出现 Kotlin `lookups.tab` 已注册及输出目录锁。以下隔离命令从仓库根目录运行，35 个任务执行或命中缓存，`BUILD SUCCESSFUL in 1m 32s`，JUnit 结果为 1 通过、0 失败、0 跳过。见 Gradle 日志（当次临时文件 `android-gradle-isolated.log`）。

```bash
export JAVA_HOME='D:\Dev\Caches\toolchain\jdk-21.0.13+9'
export GRADLE_USER_HOME='D:\Dev\Caches\Gradle'
cd apps/android
bash ./gradlew --offline --console=plain --no-watch-fs --max-workers=2 \
  --project-cache-dir C:/Users/DEV-WS01/AppData/Local/Temp/tmp.nOdmGuDUCW/android-project-cache \
  -I C:/Users/DEV-WS01/AppData/Local/Temp/tmp.nOdmGuDUCW/tv-playback-gradle-isolated.gradle \
  -Pkotlin.incremental=false -Pkotlin.compiler.execution.strategy=in-process \
  :feature-state:testDebugUnitTest \
  --tests app.irisoptic.featurestate.IrisLivePrefsBackupViewModelTest.liveChannelsCustomChannelsEpgAndLivePlaybackSkipHistory
```

真实全屏、遥控器焦点、首帧、声轨停止时机和带应用冷启持久化待实机复验。

## 后续端到端复验步骤

1. 在明确的测试实例导入两份本地 IPTV 订阅。A 包含 `A-1`、`A-2`，B 有两个分组及 `B-1`、`B-2`。两个有效频道使用不同画面和音调的短测试视频循环作为流。测试 HTTP 服务可以把同一订阅切换为 503、从目录移除 `B-2`、仅将 `B-2` 播放路径改为 404、延迟响应。Windows 使用隔离账户或 VM 的空白应用数据库，Android 使用测试设备或测试模拟器，地址选择测试实例可访问的本地服务。
2. 按平台表进入「直播」，先播 A-2，等画面实际出现。退出电视页并重进，然后重新启动应用，检查恢复 A-2 并在页内继续播放。手机和平板分别用底栏与侧栏，覆盖一次横竖屏；TV 全程用方向键与确认键；Windows 用鼠标及键盘各完成一次。
3. 从画面进入全屏后打开选台面板，从 A 切到 B，进入 B 的第二个分组并确认 B-2。检查 B 的目录和频道归属、全屏不退出、旧声在新请求提交时停止、收到 B-2 首帧后才更新成功记录。TV 记录打开面板的焦点、切台后的焦点、返回时是否先关面板、退全屏后是否聚焦 B-2 行。Windows 用 Esc 验证同样的返回层级。
4. 每次用 B-2 已成功播放作为起点，单独注入坏源、频道消失、流 404。确认没有错误目录串台，也没有把失败请求或默认行写为成功。恢复服务后重进检查 B-2 仍可从旧记录恢复。再做一次 B → A 快切并让旧响应或首帧最后到达，确认目录与保存项仍对应最后有效的新请求。允许读取测试数据库中的记录；声音和首帧以测试录像／音轨与日志对照。
