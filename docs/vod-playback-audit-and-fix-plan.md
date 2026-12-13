# 点播播放全链路深度排查与修复方案

> 排查范围：Windows 桌面端（Qt/QML + C++ + libmpv）、Android 端（Kotlin + ExoPlayer/libmpv）、共享 Rust 核心（`iris-core` / `iris-pan` / `iris-net` / `iris-source` / `iris-probe` / `iris-parse`）与 TVBox / FongMi 原版生态实现对照。  
> 文档目标：定位“网盘一直转圈”、“网盘频繁空间已满”、“嗅探全部失败”、“m3u8 播放异常”四大问题的真实根因，明确与 TVBox 原版的差距，并给出分阶段可落地的工程修复方案。

---

## 0. 执行摘要（TL;DR）

本次排查共定位 **28 项源码级实锤缺陷**，四大现象均非单一 Bug，而是多处机制叠加所致：

| 用户反馈现象 | 头号直接元凶（源码实锤） | 叠加放大因素 |
|---|---|---|
| **网盘播放一直转圈** | `StreamProxyServer` 对 ≥512 MiB 文件并发开 **12 路 2 MiB 分块** 且对**整块下载施加 12s 硬超时**；非 VIP/限速网盘达不到 175 KiB/s/连接 → 整块丢弃重拉 → 代理提前断 TCP → `libmpv` 配了 `reconnect=1,reconnect_streamed=1` 无限重连死循环。 | ① 后台预读占满 FIFO 信号量，阻塞播放器读取 MP4 `moov`/MKV `Cues`；② Android `ExoPlayerEngine` 只认 `.m3u8` 后缀导致代理后的网盘转码 HLS 100% 失败；③ 解析链路无总超时 + Desktop 切集取消竞态。 |
| **网盘经常空间已满** | ① **假满容误判**：`quark.rs:424` 把夸克 `41008`（实际多为 `stoken` 失效）误判为 `QuotaFull`，而 `resolve_token_target` 复用详情页缓存的过期 `stoken` 不刷新，导致直接弹窗“空间不足”；② **软删进回收站仍占 100% 配额**：`cleanup.rs:69` 切集只做软删（`permanent=false`），播完也不删当前文件；③ `aliyun`/`115` 未优先走免转存直链/预览。 | ① 真实满容错误码 `32003` 未显式纳入 `quark.rs`；② `baidu`/`xunlei` 未实现回收站清理；③ UI「一键清理临时目录」对应的 `pan_creds_ops.rs:129` 是空壳桩函数（返回 `deleted_count: 0`）。 |
| **嗅探播放地址都失败** | ① **解析链断裂**：配置里的 `parses`（`type: 0` 网页解析）在 Rust 层仅用纯 HTTP 抓静态 HTML（不跑 JS），失败后**不把 `type: 0` 接口传给客户端浏览器**，端侧只能裸开官网页（如 `v.qq.com`）必败，`type: 2/3` 完全未实现；② Android `WebViewSniffer` 的 `Content-Type` 分支是死代码，且 `hasMediaQueryToken` 会把 `?url=...m3u8` 的解析页本身误拦成视频；③ Desktop `HeadlessSniffer` 拿不到 Cookie Jar 里的 Cookie，且路径检查早于 MIME 检查。 | ① `parse`/`jx`/`playUrl` 三者语义被合并成单一 `NeedsParser`，导致 `jx=0` 站内嗅探页被解析器二次套娃；② Android 播放页切线完全跳过嗅探；③ `site.click` 自动点击零实现。 |
| **m3u8 播放有问题** | ① `StreamProxyServer` 显式 `.no_gzip().no_brotli().no_deflate()` 且丢弃 `Content-Encoding`，上游返回压缩 m3u8 直接损坏；② 无 `.m3u8` 后缀或带外挂字幕的 HLS 在 ExoPlayer / 代理 / `MpvStreamFilter` 全线识别失效；③ 伪装 `.png`/`.jpg` 图头 TS 分片零清洗，且 `libmpv` 未配 `extension_picky=0` / `allowed_extensions=ALL`。 | ① 桌面 `MpvStreamFilter` 预拉 m3u8 消耗一次性 token、阻止 `https -> http` 重定向；② Android 超过 2 MiB 静默截断清单；③ 去广告 `different_prefix` 在多 CDN 源误删正片；④ `line_probe` 强带 `Range` 且不验 `#EXTM3U` 导致误切线。 |

---

## 一、网盘播放排查：为什么一直转圈？

### 1.1 当前完整调用链

```text
详情页打开
  → IrisCore::site_detail_rich (vod_ops.rs:126)
  → expand_pan_detail (pan_resolve_ops.rs:39) → PanEngine::expand_share (iris-pan/src/lib.rs:111)
  → 生成 iris-pan:<base64url> (PanEpisodeToken，内含 fid / fid_token / extra["stoken"])

点播 / 切集
  → Desktop: TitleDetailPage.qml:269 / PlayerResolveController.qml:158
             → CoreBridgeVod.cpp:436 (QThreadPool) → vod_abi.rs:314 (runtime.block_on)
  → Android: IrisPlaybackOps.kt:108 / 349 → iris-ffi/src/core_ops.rs:178
  → IrisCore::resolve_episode_rich (vod_resolve.rs:49)
     ├─ try_resolve_pan_episode (pan_resolve_ops.rs:258)
     └─ 或 spider play() 返回分享链 → try_post_play_pan_handoff (vod_resolve.rs:178)
  → PanEngine::resolve_play_with_proxy (iris-pan/src/lib.rs:152)
     ├─ driver.resolve_play(): 转存(部分盘) → 取原画直链 + 转码 HLS
     └─ StreamProxyServer::register_stream() → http://127.0.0.1:<port>/proxy/stream/<token>
        (同时调用 warm_stream；vod_resolve.rs:302 再次重复调用 warm_stream)
  → 播放器起播
     ├─ Desktop: MpvVideoItem.cpp:208 识别 /proxy/stream/ → 去 ffmpeg:// 与 header → mpv loadfile
     └─ Android: ExoPlayerEngine.kt:165 (按 URL 是否含 .m3u8 选 HlsMediaSource 或 Progressive)
```

### 1.2 导致“一直转圈”的 7 大源码缺陷

#### 缺陷 P-1（头号元凶）：代理 12 路并发 + 12s 整块硬超时 + `libmpv` 无限重连形成死循环
- **位置**：
  - `shared/crates/iris-net/src/stream_proxy_scheduler.rs:20-37, 275, 624-653`
  - `shared/crates/iris-net/src/stream_proxy_range.rs:243-251, 328-413, 527-538`
  - `apps/desktop/cpp/MpvVideoItem.cpp:48`
  - `apps/desktop/qml/components/player/PlayerSessionLogic.qml:98-102`
- **事实机理**：
  1. 对 ≥512 MiB 的影片（几乎涵盖所有 1080P/4K 网盘资源），调度器选择 `LARGE_BLOCK_SIZE = 2 MiB`，启动 **`MAX_WORKERS_LARGE = 12`** 个并发 HTTP/1.1 连接，并对**整个 2 MiB 块的完整读取**设置硬超时 **`CHUNK_BODY_TIMEOUT = 12s`**（`tokio::time::timeout(CHUNK_BODY_TIMEOUT, resp.bytes())`）。
  2. 单个连接必须持续保持 **> 175 KiB/s** 才不会在 12s 被强行掐断；12 个并发连接同时抢带宽时，即便用户总下载带宽有 1.5 MiB/s（或非 VIP 夸克/百度/阿里被限速在 200~500 KiB/s，或单 IP 并发连接数 >4 被网盘 CDN 降速），每个连接速度都会低于 175 KiB/s。
  3. 一旦 12s 到期，**已下载的 1.5 MiB 数据被整块丢弃**，进入 4 次重试（最坏 `4 × 12s = 48s`），且 `AdaptiveThrottle` 仅对 `429/503/403` 降并发，**对超时完全不降并发**（且 `MIN_WORKERS = 4` 对限速盘仍过高）。
  4. 代理在拉取分块之前就已经向播放器发出了 `HTTP/1.1 200/206` 与完整 `Content-Length`；分块失败后 `stream_range_via_scheduler` 返回 `Ok(false)` **直接关闭 TCP 连接**。
  5. 桌面端 `MpvVideoItem.cpp:48` 配置了 `stream-lavf-o = "reconnect=1,reconnect_streamed=1,reconnect_delay_max=5"`，FFmpeg 收到提前 EOF 后不报播放错误，而是立即向 `127.0.0.1/proxy/stream/...` 发起重连，再次落入同一超时风暴，`mpvVideo.stateText` 持续停留在 `"Loading..."`/`"Buffering"`，`PlayerSessionLogic.qml:98` 的 `isBuffering` 永远为 `true`——界面无限转圈。

#### 缺陷 P-2：后台顺序预读与播放器关键 Seek 争抢同一 FIFO 信号量 + 双重 `warm_stream`
- **位置**：
  - `shared/crates/iris-net/src/stream_proxy_scheduler.rs:360-377, 427-441`
  - `shared/crates/iris-net/src/stream_proxy_range.rs:427-436`
  - `shared/crates/iris-pan/src/lib.rs:192` 与 `shared/crates/iris-core/src/vod_resolve.rs:302`
- **事实机理**：
  1. `warm_stream` 在 `iris-pan` 与 `vod_resolve` 中连续触发两次，而 `warm_range_stream` 在网络请求前就释放了 `probe_cell` 锁，产生重复首块探测。
  2. 一旦探测返回，`schedule_readahead` 立刻把块 `1..12`（前 24 MiB）塞满该流的 12 个信号量许可。
  3. 播放器打开 MP4/MKV 时，读完文件头会立即 **Seek 到文件尾部**读取 `moov` 索引或 `Cues` 索引。此时 `fetch_block_for_reader` 必须调用 `spawn_or_attach` 排在同一个 **FIFO 信号量**末尾，被前面 12 个缓慢的顺序预读任务死死挡住，首帧长时间黑屏转圈。

#### 缺陷 P-3：Android `ExoPlayerEngine` 无法识别本地代理的网盘转码 HLS 流
- **位置**：
  - `apps/android/player/src/main/kotlin/app/irisoptic/player/exo/ExoPlayerEngine.kt:165, 456-459`
  - `apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisPlaybackOps.kt:549-572`
  - `apps/android/player/.../PlayerContracts.kt:32-38`
- **事实机理**：
  - 所有网盘转码流（夸克 `v2/play`、阿里 `live_transcoding`、百度 `M3U8_AUTO_*` 等，驱动层已标明 `format: Some("hls")`）经过代理后 URL 均变成 `http://127.0.0.1:<port>/proxy/stream/<token>`，不含 `.m3u8`。
  - `IrisPlaybackOps` 未把 `formatHint` 传入 `PlaybackMediaSpec`，`ExoPlayerEngine.kt:165` 只靠 `looksLikeHlsUrl(spec.url)` 判定是否走 `HlsMediaSource`，导致 100% 落入普通 `Progressive` 解析 `#EXTM3U` 文本而失败并循环触发恢复切流。

#### 缺陷 P-4：剧集解析全程无总超时 + Desktop 切集取消竞态丢弃新结果 + Android 吞掉 `CancellationException`
- **位置**：
  - Desktop：`TitleDetailPage.qml:231, 269, 345-346`、`PlayerResolveController.qml:158, 270-281`、`PlayerSessionLogic.qml:327-339`
  - Android：`IrisPlaybackOps.kt:107-167, 348-409`、`IrisPlaybackRecoveryOps.kt:131-164`
- **事实机理**：
  1. 端侧调用 `resolveEpisodeAsync` / `resolveEpisodeRich` 没有任何总超时兜底；若驱动内多次 HTTP 请求（`ensure_temp_dir` + `list` + `delete` + `save` + `poll_task` × 20 + `download`）耗时过长或挂起，UI 一直停在转圈态。
  2. Desktop 播放页连按切集时，新请求取消旧请求，旧请求返回 `Cancelled`；`PlayerResolveController.qml:270` 未校验请求代际 ID，把旧取消误判为当前请求失败并置 `pendingLineResolve = false`，随后新请求成功回来时第 271 行直接 `return` 丢弃。
  3. Android `IrisPlaybackOps` 与 `IrisPlaybackRecoveryOps` 用 `runCatching` 吞掉了协程 `CancellationException`，关闭播放或切线后恢复循环仍可能继续空转。

#### 缺陷 P-5：302 跳转一刀切透传敏感头 + 百度转码 HLS 误走 Range 通道
- **位置**：
  - `shared/crates/iris-pan/src/lib.rs:187` 与 `shared/crates/iris-net/src/stream_proxy_http.rs:277-281, 330`
  - `shared/crates/iris-pan/src/drivers/baidu.rs:422` 与 `shared/crates/iris-net/src/stream_proxy_hls.rs:10-34`
- **事实机理**：
  1. `iris-pan` 对所有 9 个驱动硬编码 `preserve_headers_on_redirect: true`，导致阿里/189/123/139 等 302 跳转到签名 OSS/COS CDN 时继续携带原始 `Authorization` / `Cookie`，部分严格对象存储会直接返回 `400/403`（而夸克/UC 确实需要跨域保留 `Cookie`，应按驱动区分策略）。
  2. 百度转码流 URL（`.../xpan/file?method=streaming&...&type=M3U8_AUTO_1080`）无 `.m3u8` 后缀，`url_looks_like_hls` 返回 `false`，代理将其错误送入 `handle_initial_probe_get` 发 `Range: 0-524287`；若响应无 `mpegurl` Content-Type 则不重写 m3u8，分片全部 404。

#### 缺陷 P-6：夸克/UC 非 VIP 策略缺失 + UA 陈旧 + 非标准分享前缀漏识别
- **位置**：
  - `shared/crates/iris-pan/src/drivers/quark.rs:19, 354-379`
  - `shared/crates/iris-pan/src/detect.rs:102-109`
- **事实机理**：
  1. `collect_streams` 固定将 `original`（原画下载直链）排在首位；对非 VIP 夸克/UC 账号，原画限速极严（或遇风控 403/412），而 `/file/v2/play` 转码流通常更快更稳，但目前未按 VIP 状态或起播失败状态优先/降级使用转码流；且 `QUARK_UA` 仍停留在较老的 `quark-cloud-drive/2.5.20`。
  2. `detect.rs:105` 仅匹配 `https://`、`http://`、`pan://`，若外部 spider 返回 `push://pan.quark.cn/s/xxx`（省略协议头）或 `ali://`/`quark://`，无法路由给 `iris-pan`。

#### 缺陷 P-7：Desktop 详情展开不可取消占满线程池 + 播放页不展示 `PanNoticeBanner`
- **位置**：
  - `apps/desktop/cpp/CoreBridge.cpp:164`、`shared/crates/iris-core/src/vod_ops.rs:142`
  - `apps/desktop/qml/components/player/PlayerSessionLogic.qml:131-162`
- **事实机理**：
  - `site_detail_rich` 内部新建了外部无法取消的 `CancellationToken::new()`，快速切换多个网盘详情页时，`QThreadPool` 线程被旧展开任务占满，排队拖慢后续 `resolveEpisodeAsync`；同时 `PlayerSessionLogic` 未连接 `resolver.panNoticeReceived`，播放页遇到网盘鉴权/空间报错无法弹出操作条。

---

## 二、网盘“空间已满”深度剖析：TVBox 原版为什么看起来“不占空间”？

### 2.1 先说结论：TVBox 并没有“黑科技绕过网盘配额”

经查阅 TVBox 生态（FongMi/TV、CatVodSpider、drpy-node、AList/OpenList）的公开实现与网盘机制，**没有任何客户端能绕过网盘服务端的逻辑配额校验**（哪怕服务端命中秒传，逻辑容量依然按文件大小全额扣减）。

TVBox 之所以在日常使用中“看起来不占空间、很少报满”，依靠的是 **四条组合拳**：

1. **能免转存的盘绝不转存**：
   - **阿里云盘**：分享转码预览直接调 `/v2/file/get_share_link_video_preview_play_info`（带 `x-share-token`），**0 字节转存**即可播放 1080P/720P；只有看原画才临时 `copy` 到个人盘并随即删除。
   - **115 网盘**：生态支持用 `proapi.115.com/app/share/downurl` 直接取分享直链，无需每次转存。
   - **天翼(189) / 123 / 移动(139)**：分享外链直接换取下载直链，不占个人空间。
2. **必须转存的盘（夸克 / UC / 百度 / 迅雷）采用“单文件转存 → 取签发直链 → 立即彻底删除 / 彻底清回收站”**：
   - 夸克/UC/百度/迅雷下载直链签发完成后，带临时有效期的 CDN URL 在有效期内**不会因为删除云盘里的文件记录而立刻失效**（通常几分钟到十余分钟内可正常下载，更长视频在 403 续期时再按单文件静默重转存一次即可）。
   - **关键点**：夸克、百度、115 等网盘的**回收站 100% 占用个人空间**！如果只调用普通删除（移入回收站），看 3 集 4 GB 的剧就会把 10 GB 免费盘塞爆；必须彻底删除或只针对自己临时目录的记录清理回收站。
3. **单集按需转存，绝不转存整个文件夹**（这点 Irisoptic 已做到）。
4. **账号容量与池化现实**：免费夸克账号仅 10 GB，**无论 TVBox 还是自研，都不可能把一部 25 GB 的 4K Remux 单文件转存进 10 GB 免费盘**。许多用户感知 TVBox “不占空间”，实际上是：① 看的是阿里云盘/123/189 免转存源；② 夸克看的是单集 1~4 GB 的剧且删得干净；③ 挂载了小雅/OpenList 共享池或 88VIP 6 TB 账号。

### 2.2 逐盘对比：TVBox 原版 vs Irisoptic 当前实现

| 网盘 | TVBox 生态常见做法 | Irisoptic 当前实现 | 关键差距 |
|---|---|---|---|
| **夸克 / UC** | 单文件 `save` → 取直链 → **及时删除并彻底清临时记录**；本地代理过期 403 时静默重转存 | `prepare_temp_and_save` → 播完**不删当前文件** → 下次播放只做**软删（进回收站）** → 仅报 `QuotaFull` 时才清空**整个个人回收站** | ① 软删导致回收站不断堆积占满配额；② **`41008`（stoken 失效）被误判为空间已满**；③ 真实满容码 `32003` 漏判；④ 满容时清空全盘回收站有误删风险 |
| **阿里云盘** | **优先免转存** `/v2/file/get_share_link_video_preview_play_info` 播转码；原画才 `copy` + 立即 `/v3/file/delete` 永久删 | **先强制 `prepare_temp_and_save` 转存**，失败后回退到基本废弃的 `/v2/file/get_share_link_download_url` | 顺序做反了，白白消耗空间；未接入分享免转存预览接口 |
| **115 网盘** | 优先 `app/share/downurl` 免转存直链；需转存时及时删 + 清回收站 | 强制 `share/receive` 转存 → 切集只调 `rb/delete`（进回收站），满容才调 `rb/clean`（无密清空） | 强制转存且依赖满容才清回收站；密码保护的回收站 `rb/clean` 会失败 |
| **百度网盘** | 单文件 `share/transfer` → 拿 `streaming` M3U8 / `dlink` → 删除并清回收站 | 切集调 `opera=delete`（**进回收站**），**完全未实现 `purge_recycle_bin`** | 回收站永远不清理，越看越满且无法自动恢复 |
| **迅雷云盘** | 转存 → 取链 → 永久删除/清回收站 | 切集 `files:batchDelete`（视接口行为可能进回收站），未实现 `purge_recycle_bin` | 缺少回收站清理兜底 |
| **123 / 189 / 139** | 分享直链免转存 | 已实现分享直链免转存（`p123.rs`/`p189.rs`/`p139.rs`） | 正常，主要受代理层 P-1 / P-5 影响 |

### 2.3 Irisoptic 频繁报“空间已满”的 6 个直接代码缺陷

1. **【严重误报】`quark.rs:424` 把 `stoken` 失效码 `41008` 当成了“空间已满”**
   - `quark.rs:244, 254-270` 把详情页拉取到的 `stoken` 塞进 `PanEpisodeToken.extra["stoken"]`，播放时直接复用而不刷新。一旦 `stoken` 过期/失效，`/share/sharepage/save` 返回 `41008`（社区实测为 `stoken` 无效，而非空间满）。
   - `quark.rs:424` 写了 `matches!(code, Some(31008 | 41008))` → 误判为 `PanError::QuotaFull` → `cleanup.rs:74` 清空回收站后拿着**同一个过期 `stoken`** 重试 → 再次失败 → 弹出「**网盘空间不足（已自动清理临时目录与回收站，剩余容量仍小于当前视频体积）**」！用户网盘明明还有空间却天天报空间已满。
2. **【真实满容漏判】未覆盖夸克常见满容错误码 `32003` 及 `/task` 异步失败字段**
   - 社区实测夸克满容常见 `code: 32003`（或返回在 `/task` `status == 3` 的 `data.message` / `data.task_resp` 中）；当前 `check_api_error` 未包含 `32003`，若文案不含中文“容量/空间”则无法触发清理重试。
3. **【配额持续累积】`cleanup.rs:69` 正常切换只软删除，且取链后不释放、回收站永不主动清**
   - `ops.delete_entries(&existing_fids, false)` 每次切集把旧视频扔进回收站，在夸克/UC/百度/115 下**100% 继续扣配额**；而 `baidu.rs` 与 `xunlei.rs` 连 `purge_recycle_bin()` 都没实现（继承默认空实现 `Ok(())`）。
4. **【阿里云盘/115 策略颠倒】未优先使用免转存预览/直链**
   - `aliyun.rs:90` 先 `copy` 再降级，且降级接口用错了 `/v2/file/get_share_link_download_url` 而非 `/v2/file/get_share_link_video_preview_play_info`。
5. **【高危误删 + 异步延迟】夸克满容清理误删用户私人回收站，且 `350ms` 重试过短**
   - `quark.rs:196` `purge_recycle_entries(self.session, None)` 传入 `filter_fids = None`，会把用户个人回收站里最多 500 个私人文件全部永久删除；同时夸克删除回收站后配额异步扣减释放有时需要 1~2 秒，`QUOTA_RETRY_DELAY = 350ms` 往往来不及生效。
6. **【UI 清理按钮是空壳】`pan_creds_ops.rs:129-137`**
   - Android `MobilePanNoticeBanner.kt:73` 在报 `PAN_QUOTA_FULL` 时提供「一键清理临时目录」按钮，但 Rust 端 `cleanup_pan_temp` 仅返回 `deleted_count: 0` 与占位文案，未调用任何网盘删除接口。

---

## 三、嗅探播放地址排查：为什么全部失败？

### 3.1 当前完整链路

```text
Spider playerContent() 返回 { parse, jx, url, header, playUrl }
  → iris-source/src/resolve.rs:320-385 (parse_tvbox_player_content)
     问题：parse==1 / jx==1 / playUrl 非直链 全部合并为单一 ResolveOutcome::NeedsParser { raw_url, headers }
           （原始 parse / jx / playUrl 意图全部丢失！）
  → iris-core/src/vod_resolve.rs:212-274 → play_parser::resolve_needs_parser (play_parser.rs:44-356)
     ├─ Step 1: 后缀直接判直链
     ├─ Step 2: 并发最多 5 个 raw_type==1 (JSON) 解析器（忽略 raw_type==2/3）
     └─ Step 3&4: 纯 HTTP get_text（无 JS 引擎！）竞速 raw_url 与最多 3 个 raw_type==0 解析器（1层 iframe）
     └─ 全部失败 → 返回裸 NeedsParser { raw_url, headers }（不附带任何 type:0 解析接口列表！）
  → 客户端嗅探
     ├─ Desktop: TitleDetailPage.qml:358 / PlayerResolveController.qml:305
     │           → HeadlessSniffer.cpp (懒启 msedge --headless=new + 手写 CDP WebSocket) → WebSniffer.cpp
     └─ Android: IrisPlaybackOps.kt:220 (首次起播) → WebViewSniffer.kt (shouldInterceptRequest)
                 IrisPlaybackOps.kt:383 (播放页切线) → 直接报错，不嗅探！
```

### 3.2 TVBox / FongMi 原版 vs Irisoptic 核心差距

| 维度 | TVBox / FongMi 原版 | Irisoptic 当前实现 |
|---|---|---|
| **`parse` / `jx` / `playUrl` 分流** | `parse=0` 直播；`parse=1, jx=0` 直接用浏览器嗅探目标页；`parse=1, jx=1` 或命中 `flags` 才把 `url` 依次喂给 `parses` 接口。 | 三者合并成单一 `NeedsParser`，`jx=0` 页也被强行送进 `type=1/0` 解析器拼接套娃；站点配置 `sites[].playUrl` 在 JS/JAR 源未生效。 |
| **`parses` 类型与轮询** | 支持 `type=0`（**WebView 真实浏览器嗅探**，失败自动换下一个 `type=0`）、`type=1`（JSON）、`type=2`（并发 JSON）、`type=3`（聚合/轮询）。 | `type=2/3` 被完全忽略；`type=0` 只在 Rust 里用 `get_text` 抓静态 HTML，**从未交给客户端浏览器加载**，端侧只能裸开官网页（如 `v.qq.com`）必败。 |
| **嗅探判定规则** | 结合 URL 正则（不限后缀位置）、拦截广告/静态资源、必要时检查响应特征/MIME，避免把解析页本身误判为视频。 | Android `responseContentType` 是死代码且 `hasMediaQueryToken` 会误拦解析页；Desktop 路径后缀过滤早于 MIME 检查且漏判常见 MIME。 |
| **Cookie 与 Header 捕获** | WebView/代理完整捕获并传递 `Cookie`/`User-Agent`/`Referer`/`Origin` 及自定义头。 | Desktop CDP `Network.requestWillBeSent` **拿不到浏览器 Cookie Jar 里的 `Cookie`**；Android 只留 3 个头，Desktop 只留 5 个头。 |
| **交互点击（`click`）** | 页面加载后执行站点配置的 `click` JS 脚本触发播放按钮。 | `iris-parse/src/config.rs:233` 解析了 `click`，但全端 **0 消费**。 |

### 3.3 导致“嗅探全部失败”的 7 大源码缺陷

1. **缺陷 S-1（最致命）：`type: 0` 网页解析接口未交给客户端浏览器，且 `type: 2/3` 完全未实现**
   - **位置**：`shared/crates/iris-core/src/play_parser.rs:114-117, 236-356`、`vod_resolve.rs:241-273`、`TitleDetailPage.qml:358`、`IrisPlaybackOps.kt:220`
   - **后果**：现代官链解析站（`type: 0`）几乎全部依赖 JS 解密/动态 iframe/MSE，Rust 纯 HTTP 抓取 100% 失败；失败后退回客户端，客户端却只拿到原始官链 `raw_url`（如 `https://v.qq.com/...`）而没有 `parses` 里的 `type: 0` 解析 URL 列表，直接打开官链要么触发登录/会员拦截、要么根本不输出标准 m3u8/mp4，必败。
2. **缺陷 S-2：Android `WebViewSniffer` 的 `Content-Type` 匹配是死代码，且 `hasMediaQueryToken` 误拦解析页本身**
   - **位置**：`apps/android/platform/src/main/kotlin/app/irisoptic/platform/WebViewSniffer.kt:105-124, 160-166, 275-279`
   - **后果**：① `shouldInterceptRequest` 从未传入第 3 参数 `responseContentType`，所有无后缀视频流全部漏抓；② 若加载动态解析页如 `https://jx.example.com/?url=https://.../a.m3u8`（非 `.html` 结尾），页面主文档请求立刻命中 `hasMediaQueryToken` 被拦截返回空响应，并把解析页 URL 当视频交给播放器导致播放报错。
3. **缺陷 S-3：Desktop `WebSniffer` + `HeadlessSniffer` 丢失 Cookie、过滤顺序反了、且污染跨域请求头**
   - **位置**：`apps/desktop/cpp/WebSniffer.cpp:47-49, 246-255, 304-317`、`HeadlessSniffer.cpp:358-360, 378-397`
   - **后果**：
     - `Network.requestWillBeSent` 在 CDP 协议中**不包含**浏览器自动附加的 Cookie（必须监听 `Network.requestWillBeSentExtraInfo` 或在命中后调 `Network.getCookies`），导致带鉴权 Cookie 的流播放必 403；
     - `WebSniffer.cpp:305` 在检查 `Content-Type` 之前先拒绝空路径或伪装为 `.html/.js/.png` 的路径，且 `formatFromContentType` 漏掉 `video/mp2t`、`video/webm`、`audio/mpegurl`、`application/octet-stream`；
     - `Network.setExtraHTTPHeaders` 把初始 `Referer`/`Origin` 全局注入所有后续跨域请求，破坏 iframe/CDN 校验；
     - 10s 超时包含了 Edge 进程冷启动 + `/json/list` 轮询（最多吃掉 3s）。
4. **缺陷 S-4：`parse`/`jx`/`playUrl` 语义丢失引发解析套娃与 JSON 假阳性直链**
   - **位置**：`shared/crates/iris-source/src/resolve.rs:350-385`、`shared/crates/iris-core/src/play_parser.rs:540-548`
   - **后果**：① `parse=1, jx=0` 或已带 `playUrl` 的网页链接被送入 `type=1/0` 解析器二次包裹；② `is_playable_parser_url` 只要 URL 非 `.html/.htm` 就视为直链，把 JSON 解析器返回的 `.php`/报错跳转页直接当视频交给播放器；③ 站点配置级 `SiteDescriptor.play_url` 在 JS/JAR/SourcePack 适配器中未生效。
5. **缺陷 S-5：Android 播放页内切线（`switchPlayerLineAndEpisode`）完全跳过嗅探**
   - **位置**：`apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisPlaybackOps.kt:383-394`
   - **后果**：在播放页切换到任何需要嗅探的线路，直接提示「需解析器处理，请切换其他线路」，完全不调用 `WebViewSniffer`。
6. **缺陷 S-6：无 `click` JS 执行能力，强屏蔽 CSS/图片破坏部分播放器加载**
   - **位置**：`shared/crates/iris-parse/src/config.rs:233`、`HeadlessSniffer.cpp:340`、`WebViewSniffer.kt:280, 364`
   - **后果**：依赖点击播放按钮或依赖布局尺寸/图片回调挂载 `<video>` 的页面永远发不出媒体请求，直至超时。
7. **缺陷 S-7：Header 白名单过窄且单次嗅探失败后不自动轮询下一候选**
   - **位置**：`WebSniffer.cpp:47-49`、`WebViewSniffer.kt:126-129`、`TitleDetailPage.qml:377-383`
   - **后果**：自定义鉴权头（如 `X-Token`、Android 侧连 `Origin`/`Authorization`）被过滤；嗅探失败后不会自动切换下一个 `type: 0` 解析器或下一条 `NeedsParser` 线路。

---

## 四、m3u8 / HLS 播放排查：存在哪些问题？

### 4.1 当前链路概览与 TVBox 原版差距

| 维度 | TVBox / FongMi 原版 | Irisoptic 当前实现 |
|---|---|---|
| **压缩传输（gzip/br）** | OkHttp 自动解压，文本解码容错高 | `StreamProxyServer` 显式禁用自动解压且剥离 `Content-Encoding`，**压缩 m3u8 直接损坏** |
| **HLS 格式判定** | 结合 `formatHint` / MIME 显式设置 `MimeTypes.APPLICATION_M3U8` | Android ExoPlayer / `StreamProxyServer` / 桌面 `MpvStreamFilter` 强依赖 URL 含 `.m3u8` |
| **伪装图头 TS 分片** | 本地代理/解复用器扫描 `0x47` 同步字节（连续 188B 对齐）剥离 PNG/JPG 头，开全后缀兼容 | **全端 0 处理**，两端 `libmpv` 未配 `extension_picky=0` / `allowed_extensions=ALL` |
| **去广告方式** | 基于配置 `rules`（`hosts` + `regex`）与 `ads` 域名表在代理层清洗，避免误杀 | 固定启发式（`different_prefix`），在多 CDN 调度源误删正片；且配置 `rules`/`ads` 未接入 |
| **清单拉取次数** | 代理拉取一次直接返回内存流 | 桌面 `MpvStreamFilter` 先用 QNAM 拉一次，无广告就丢弃让 mpv 重拉，消耗一次性 token |

### 4.2 导致 m3u8 播放失败 / 卡顿的 8 大源码缺陷

1. **缺陷 M-1（高）：`StreamProxyServer` 禁用 gzip/br/deflate 且剥离 `Content-Encoding`，压缩 m3u8 损坏**
   - **位置**：`shared/crates/iris-net/src/stream_proxy.rs:98-100`、`stream_proxy_http.rs:21-28, 166-190`
   - **触发与后果**：经代理的 HLS 源（网盘/JS SourcePack）若 CDN 返回压缩清单，`reqwest` 不解压导致 `from_utf8` 失败，又丢弃 `Content-Encoding` 且把 `Content-Type` 改写为 `application/octet-stream`，播放器直接报错。
2. **缺陷 M-2（高）：无 `.m3u8` 后缀或带字幕的 HLS 全线识别失败**
   - **位置**：`ExoPlayerEngine.kt:165, 333-341, 456-459`、`IrisM3u8FilterDataSource.kt:47`、`stream_proxy_hls.rs:10-34`、`MpvVideoItem.cpp:208-216`
   - **触发与后果**：带外挂字幕的 HLS 在 ExoPlayer 走 `DefaultMediaSourceFactory` 但未设 `MimeTypes.APPLICATION_M3U8`；动态 URL（如 `/play?id=1`、`/proxy?do=ali&type=m3u8`、百度 `method=streaming`）无 `.m3u8` 后缀，代理/过滤/播放器均识别失效。
3. **缺陷 M-3（高）：伪装 `.png`/`.jpg` 的 TS 切片零清洗 + FFmpeg 后缀严格校验未关闭**
   - **位置**：`MpvVideoItem.cpp:49-52`、`IrisMpvView.kt:31-34`、`stream_proxy_http.rs`
   - **触发与后果**：切片站常见的 PNG/JPG 伪装 TS 在两端均无法解复用，表现为黑屏转圈或立即报错。
4. **缺陷 M-4（高）：桌面 `MpvStreamFilter` 消耗一次性 token、`https -> http` 重定向被拒、多音轨/多层 Master 丢失**
   - **位置**：`apps/desktop/cpp/MpvStreamFilter.cpp:185, 198, 256-285`、`shared/crates/iris-probe/src/m3u8_filter.rs:186-212`
   - **触发与后果**：① `removedSegments == 0` 时丢弃已拉取的清单回退原 URL，若为一次性签名 token 则第二次请求必 403；② `NoLessSafeRedirectPolicy` 拦截 `https -> http` 跳转；③ `remainingHops = 1` 不支持 2 层 Master，且 `select_best_variant_url` 丢弃 `#EXT-X-MEDIA` 分离音轨。
5. **缺陷 M-5（高）：Android `IrisM3u8FilterDataSource` 超过 2 MiB 静默截断清单**
   - **位置**：`apps/android/player/src/main/kotlin/app/irisoptic/player/exo/IrisM3u8FilterDataSource.kt:59, 102-116`
   - **触发与后果**：长片或长签名 m3u8 超过 2 MiB 时直接把截断后的半份清单交回 ExoPlayer，播到一半突然结束或出错（应改为超限直接透传原流）。
6. **缺陷 M-6（中高）：`HlsPrefetcher` 12s 单分片硬超时 + 5 工人队头阻塞**
   - **位置**：`shared/crates/iris-net/src/stream_proxy_hls_prefetch.rs:23-27, 236-249, 363-398`
   - **触发与后果**：大码率分片下载超过 12s 被掐断重试 3 次（耗时 36s+），且后台预取 5 个任务占满全部 5 个信号量许可，导致 Seek 请求新分片排队卡顿。
7. **缺陷 M-7（中）：去广告启发式误删多 CDN 正片 + 非 UTF-8 清单降级损坏**
   - **位置**：`shared/crates/iris-probe/src/m3u8_filter.rs:260-285`、`stream_proxy_http.rs:166-190`
   - **触发与后果**：不同边缘节点域名的正常片段满足 ≤45s 即被 `different_prefix` 整块误删；删片头时未递增 `#EXT-X-MEDIA-SEQUENCE`；含 GBK 注释的 m3u8 在代理层因 `from_utf8` 失败退化为 `application/octet-stream` 且未改写分片路径。
8. **缺陷 M-8（中）：`line_probe` 强发 `Range: 0-1023` 且不验 `#EXTM3U` 引发误切线**
   - **位置**：`shared/crates/iris-core/src/line_probe.rs:86-120`、`TitleDetailPage.qml:331-343`
   - **触发与后果**：不支持 `Range` 的 m3u8 源被误判失败而切走；返回 200 HTML/JSON 错误页的坏线被误判 `"ok"`；自动探测还会提前消耗一次性防盗链 token。

---

## 五、系统修复方案与落地路线图

### 5.1 统一架构原则与核心契约变更

在动手修改代码前，先锁定 4 条跨端契约，确保 Rust / Desktop / Android 一次对齐：

1. **契约 A：细分 `ResolveOutcome` 播放解析意图（取代一刀切的 `NeedsParser`）**
   - 保留 `Direct(PlayRequest)`；
   - 扩展 `NeedsParser`（或拆分为携带元数据的结构），明确透传：
     - `raw_url: String`、`headers: Vec<HeaderEntry>`
     - `sniff_candidates: Vec<SniffCandidate>`：**有序候选列表**（当 `jx=1` 或命中 `flags` 时，包含筛选排序后的 `type: 0` 网页解析接口拼接 URL 及其各自 `ext.header`；最后兜底原始 `raw_url`；当 `parse=1, jx=0` 时仅含 `raw_url` 本身，不再套娃！）
     - `click_js: Option<String>`（站点 `click` 自动点击脚本）
     - `ad_hosts: Vec<String>`（配置 `ads` 过滤域名）
2. **契约 B：全端透传 `format_hint` / `mime_type` 与代理流元信息**
   - `ProxyStreamSpec` 增加 `format_hint: Option<String>`（如 `"hls"`）与 `preserve_headers_on_redirect: RedirectHeaderPolicy`（按驱动决定：夸克/UC 同根域保留 Cookie，阿里/189/123/139 跨域剥离 `Authorization`/`Cookie`）。
   - Android `PlaybackMediaSpec` 增加 `formatHint: String?`；`ExoPlayerEngine` 在 `formatHint == "hls"` 或 `looksLikeHlsUrl` 时始终通过 `MediaItem.Builder().setMimeType(MimeTypes.APPLICATION_M3U8)`（即便是带外挂字幕的流也生效）。
3. **契约 C：网盘播放统一采用“免转存优先 + 单集按需转存 + 精准彻底清理”策略**
   - `PanDriver` 增加 `cleanup_temp_dir(&ctx) -> Result<PanCleanupResult, PanError>`（真正实现 `cleanup_pan_temp`）；
   - 能免转存的盘（阿里分享转码预览、115 分享直链、123/189/139）优先免转存；
   - 必须转存的盘（夸克/UC/百度/迅雷/阿里原画）记录本次转存的 `saved_fid` 与 `file_name`：
     - 每次转存前先清空 `IrisopticTemp` 并**仅永久清除属于 `IrisopticTemp` 刚删除的文件**（绝不清空用户个人回收站里其他文件！）；
     - 可选支持“取直链成功且缓冲首帧后（或离开播放/切集时）自动永久删除本次临时文件”，同时保留 `PanEpisodeToken` 供直链过期 403 时静默重转存续期。
4. **契约 D：代理与播放器超时/重试解耦**
   - Range / HLS 代理改用**“流式读超时（idle/stall timeout，如 8s 无新字节）”替代“整块总耗时硬超时”**；
   - 读者请求（含 Seek）在信号量上享有**高优先级**（独立于后台预读通道，永不被后台预读阻塞）；
   - 桌面与 Android 均设置明确的**剧集解析总超时（如 25s）**与**起播首帧超时（如 20s）**，超时显式退出转圈并提示错误或触发自动切线/切清晰度。

---

### 5.2 分阶段实施计划（P0 → P1 → P2）

#### 阶段 P0：立即止血（解决网盘转圈 + 假空间满 + 嗅探全挂 + m3u8 损坏）

| 工作包 | 核心目标 | 涉及文件 | 关键改动与验收标准 |
|---|---|---|---|
| **P0-1：修复 `StreamProxyServer` Range 调度与 Gzip/HLS 损坏** | 消除网盘播放无限转圈与压缩 m3u8 损坏 | `shared/crates/iris-net/src/stream_proxy.rs`<br>`stream_proxy_range.rs`<br>`stream_proxy_scheduler.rs`<br>`stream_proxy_http.rs`<br>`stream_proxy_hls.rs`<br>`stream_proxy_hls_prefetch.rs` | 1. 去掉 `.no_gzip().no_brotli().no_deflate()`（或在请求非 Range 文本/m3u8 时启用自动解压，Range 二进制请求显式发 `Accept-Encoding: identity` 防止压缩偏移错乱）；<br>2. `RangeScheduler`：将 `CHUNK_BODY_TIMEOUT` 改为**流式空闲超时**（每 chunk 8s 无数据才超时），降初始大文件块大小为 1 MiB、默认并发 4（按实测吞吐动态扩至 8，遇超时/403/429 立即降至 1~2，最坏退化为单连接透传）；<br>3. 为 `fetch_block_for_reader` 设独立优先通道，禁止被 `schedule_readahead` 阻塞；去重 `warm_stream`；<br>4. `ProxyStreamSpec` 增加 `format_hint`，`response_looks_like_hls` 增加正文前 64 字节嗅探 `#EXTM3U` 兜底（兼容无 `.m3u8` 的百度转码流与非 UTF-8 `from_utf8_lossy` 兜底）；<br>5. `HlsPrefetcher` 同样改空闲超时 + 读者优先通道。<br>**验收**：单测覆盖慢速（100 KiB/s）2 MiB 流不中断、gzip m3u8 正常改写、Seek 不被预读阻塞；真机/桌面播放夸克原画与转码流 30s 内稳定起播无死循环。 |
| **P0-2：修复网盘 `41008` 假空间满、精准彻底清理与 `cleanup_pan_temp`** | 消除假空间满误报、停止回收站膨胀、恢复清理按钮 | `shared/crates/iris-pan/src/drivers/quark.rs`<br>`shared/crates/iris-pan/src/cleanup.rs`<br>`shared/crates/iris-pan/src/drivers/baidu.rs`<br>`shared/crates/iris-pan/src/drivers/aliyun.rs`<br>`shared/crates/iris-pan/src/lib.rs`<br>`shared/crates/iris-core/src/pan_creds_ops.rs` | 1. `quark.rs`：将 `41008` 从 `QuotaFull` 移除，改为触发一次刷新 `stoken`（重调 `fetch_stoken` + `fetch_share_detail`）后重试 `save`；将真实满容码 `32003`（含 `/task` 异步失败内嵌码）纳入 `QuotaFull`；<br>2. `cleanup.rs`：切集清理 `IrisopticTemp` 旧文件时，传入 `permanent = true` 并**仅按 `existing_fids` 过滤清理回收站**（严禁 `filter_fids = None` 清空用户私人回收站）；满容重试等待延长至 1000ms（或轮询删除任务完成）；<br>3. `baidu.rs` 补齐百度回收站按记录彻底清理；`aliyun.rs` 调整顺序，优先走 `/v2/file/get_share_link_video_preview_play_info` 免转存预览（或在转存失败时正确降级到此接口）；<br>4. `iris-pan/src/lib.rs` 按驱动配置 `preserve_headers_on_redirect`（仅夸克/UC 为 `true`，阿里/189/123/139 为 `false`）；<br>5. 真正实现 `pan_creds_ops.rs::cleanup_pan_temp`，清理指定网盘的 `IrisopticTemp` 及对应回收站记录。<br>**验收**：夸克模拟过期 `stoken` 返回 `41008` 自动刷新并成功播放；连续播放 5 集后夸克云盘已用空间不累积增长；点击清理返回真实释放数量。 |
| **P0-3：打通 `type: 0/2/3` 解析与客户端浏览器轮询嗅探** | 解决嗅探大面积失败的架构断点 | `shared/crates/iris-source/src/resolve.rs`<br>`shared/crates/iris-core/src/play_parser.rs`<br>`shared/crates/iris-core/src/vod_resolve.rs`<br>`shared/crates/iris-model/src/lib.rs` | 1. 保留 `parse` / `jx` / `playUrl` 原始意图：`parse=1, jx=0` 不送入 `parses` 接口，直接生成单目标浏览器嗅探任务；JS/JAR 源补齐消费 `SiteDescriptor.play_url`；<br>2. `play_parser.rs` 补齐 `raw_type == 2`（并发 JSON）与 `raw_type == 3`（轮询 JSON），收紧 `is_playable_parser_url` 避免把报错页当直链；<br>3. `NeedsParser` 附带排序后的 `sniff_candidates`（先 `type: 0` 解析接口拼接 URL + `ext.header`，最后兜底原 `raw_url`）与 `click_js` / `ad_hosts`，交给桌面/Android 端按序轮询嗅探。<br>**验收**：含 `type: 0` 解析站的官链配置，在桌面端和 Android 端均能依次打开解析页并命中真实流。 |
| **P0-4：修复桌面与 Android 嗅探器核心 Bug** | 修复漏抓、误拦解析页、丢 Cookie 与切线跳过 | `apps/desktop/cpp/WebSniffer.cpp`<br>`apps/desktop/cpp/HeadlessSniffer.cpp`<br>`apps/android/platform/.../WebViewSniffer.kt`<br>`apps/android/feature-state/.../IrisPlaybackOps.kt` | 1. **Android `WebViewSniffer`**：主文档（`request.isForMainFrame`）禁止被 `hasMediaQueryToken` 误拦截；对疑似无后缀候选补充轻量 `HEAD`/响应嗅探以启用 `Content-Type` 匹配；Header 白名单补全 `Origin`/`Authorization` 及自定义头；<br>2. **Android `IrisPlaybackOps.kt:383`**：`switchPlayerLineAndEpisode` 遇到 `NeedsParser` 复用 `handleNeedsParserOutcome` 触发嗅探；<br>3. **Desktop `HeadlessSniffer` & `WebSniffer`**：监听 `Network.requestWillBeSentExtraInfo` 或命中后调 `Network.getCookies` 补全 `Cookie`；响应 MIME 检查优先于路径后缀黑名单，补全 `video/mp2t`/`video/webm`/`audio/mpegurl`；避免 `Network.setExtraHTTPHeaders` 污染跨域请求（改用 `Fetch` 或仅首跳注入）；超时计时从页面导航开始算起，不扣减 Edge 冷启动时间。<br>**验收**：带 `?url=...m3u8` 的解析页不再被 Android 误拦；无后缀 `video/mp4` 流与需 Cookie 鉴权流在双端均可嗅探并成功起播。 |
| **P0-5：修复播放器 HLS 识别、防死循环与解析超时/竞态** | 修复 Android 代理 HLS 失败、桌面无限转圈与切集丢结果 | `apps/android/player/.../ExoPlayerEngine.kt`<br>`apps/android/player/.../PlayerContracts.kt`<br>`apps/android/player/.../IrisM3u8FilterDataSource.kt`<br>`apps/desktop/cpp/MpvVideoItem.cpp`<br>`apps/desktop/qml/components/player/PlayerResolveController.qml`<br>`apps/desktop/qml/components/player/PlayerSessionLogic.qml`<br>`apps/desktop/qml/components/detail/TitleDetailPage.qml` | 1. **Android**：透传 `formatHint` 到 `ExoPlayerEngine`，`formatHint == "hls"` 时显式设置 `MimeTypes.APPLICATION_M3U8`（含带外挂字幕场景）；`IrisM3u8FilterDataSource` 超过 2 MiB 回退透传原流禁止静默截断；修复 `IrisPlaybackOps`/`RecoveryOps` 中 `runCatching` 吞 `CancellationException`；<br>2. **Desktop**：`MpvVideoItem.cpp` 增加 `demuxer-lavf-o` 的 `extension_picky=0,allowed_extensions=ALL`，并为本地代理限制/关闭无限 `reconnect` 叠加起播/缓冲超时（如 20s 触发 `playbackError` → 走自动降级转码或切线）；<br>3. **超时与代际防护**：双端给 `resolveEpisode` 加 25s 总超时；`PlayerResolveController` 与 `TitleDetailPage` 引入单调递增 `resolveRequestId` 过滤过期/已取消回调；`PlayerSessionLogic` 接入 `panNoticeReceived` 展示网盘提示条。<br>**验收**：Android ExoPlayer 正常播放网盘转码 HLS 与带字幕 HLS；Desktop 模拟代理断流 20s 内报错/自动切清晰度而非无限转圈；快速连切 5 集状态准确不丢流。 |

---

#### 阶段 P1：对齐 TVBox 体验（空间零残留 + 伪装图头 TS + 桌面 m3u8 代理化）

| 工作包 | 核心目标 | 涉及文件 | 关键改动 |
|---|---|---|---|
| **P1-1：统一桌面 m3u8 去广告至本地代理，淘汰双重拉取** | 消除一次性 token 消耗与 `https->http` 失败 | `apps/desktop/cpp/MpvStreamFilter.cpp`<br>`apps/desktop/cpp/MpvVideoItem.cpp`<br>`shared/crates/iris-net/src/stream_proxy_http.rs`<br>`shared/crates/iris-probe/src/m3u8_filter.rs` | 1. `MpvStreamFilter` 改为始终直接交由已缓存内存文本（哪怕 `removed_segments == 0` 也不丢弃重拉）或统一收口到 Rust `StreamProxyServer`（同时解决 `NoLessSafeRedirectPolicy`、多层 Master、分离音轨 `#EXT-X-MEDIA`）；<br>2. 在 `StreamProxyServer` 中接入 `m3u8_filter`（同步修复 `#EXT-X-MEDIA-SEQUENCE` 递增与配置 `rules`/`ads` 正则支持，收窄过激的 `different_prefix` 误杀规则）。 |
| **P1-2：伪装图片头 TS 分片剥离（`0x47` 同步字节清洗）** | 兼容盗链 `.png`/`.jpg` 切片源 | `shared/crates/iris-net/src/stream_proxy_http.rs`<br>`shared/crates/iris-net/src/stream_proxy_hls_prefetch.rs`<br>`apps/android/player/.../IrisM3u8FilterDataSource.kt`（或新 `TsHeaderStripDataSource`） | 对疑似伪装图片头的分片（如后缀为 `.png/.jpg/.gif/.webp` 或前 4 字节为 PNG/JPEG/GIF magic），在前 4 KiB 内扫描满足 `buf[i] == 0x47 && buf[i+188] == 0x47 && buf[i+376] == 0x47` 的偏移并剥离伪装头；同步在 Android `IrisMpvView.kt` 添加 `extension_picky=0,allowed_extensions=ALL`。 |
| **P1-3：网盘直链过期静默续期 + 播放后自动释放空间** | 真正做到“用完即清且长片不断流” | `shared/crates/iris-pan/src/lib.rs`<br>`shared/crates/iris-pan/src/drivers/quark.rs`<br>`shared/crates/iris-pan/src/drivers/p115.rs`<br>`shared/crates/iris-net/src/stream_proxy.rs` | 1. `115` 接入免转存分享直链优先尝试，失败再降级转存；<br>2. 夸克/UC 非 VIP 账号默认优先尝试高画质转码流（或将原画作为可选并在 10s 起播失败时自动降级转码流），同步更新 `QUARK_UA` 至新版客户端 UA；<br>3. 在代理层注册网盘流时支持绑定 `refresh_callback`（或利用已有的中段刷新机制），支持在“取链并起播成功后延迟/离开播放时自动永久删掉 `IrisopticTemp` 文件”，彻底杜绝空间残留。 |
| **P1-4：修正 `line_probe` 误判与详情页取消控制** | 停止错误自动切线与线程池阻塞 | `shared/crates/iris-core/src/line_probe.rs`<br>`shared/crates/iris-core/src/vod_ops.rs` | 1. `line_probe` 对 `.m3u8` 改用普通 GET（不强加 `Range`），检查响应前 64 字节是否含 `#EXTM3U` 并补默认 `Referer`；跳过带明显一次性防盗链特征的线路自动探测；<br>2. `site_detail_rich` 接入可取消的 `CancellationToken`，切换详情页时主动取消旧展开任务。 |

---

#### 阶段 P2：增强与可观测性

1. **站点 `click` JS 注入与防检测**：在桌面 `HeadlessSniffer`（`Runtime.evaluate`）与 Android `WebViewSniffer`（`evaluateJavascript`）支持页面 `DOMContentLoaded`/`load` 后执行 `site.click`，并放宽 CSS 拦截仅屏蔽广告域名与大体积字体/统计脚本。
2. **播放诊断面板与结构化日志**：在桌面/Android 播放失败详情中输出最近阶段耗时与错误码（如 `pan:save(32003)`、`proxy:range_timeout(block=4)`、`sniff:tried=3/3`、`hls:gzip_err`），方便用户与开发者一眼定位具体失败环节。
3. **夸克/百度等网盘实测校验清单（实施 P0-2 前建议先抓包/小号验证）**：
   - 用免费夸克小号触发真实空间满，抓取 `/share/sharepage/save` 与 `/task` 返回的精确 JSON（确认 `code` 与 `message` 字段路径）；
   - 验证夸克 `/file/recycle/remove` 传 `select_mode: 2` + 指定 `record_list` 仅删临时文件后，`/member` 返回的 `use_capacity` 实际释放延迟（确定 `QUOTA_RETRY_DELAY` 合理值）；
   - 验证夸克更新后的客户端 UA 与非 VIP 下载直链并发上限（确认默认并发数 `2` vs `4` 的最佳吞吐平衡）。
