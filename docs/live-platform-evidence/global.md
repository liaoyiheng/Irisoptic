# Twitch、Kick、YouTube Live 七步验收

2026-12-05 23:40–23:49 UTC+8，Windows，Orca 内嵌 Chromium。已读项目 `docs/live-platform-feasibility.md` 和 `docs/platform-live-research.md`。下文「官方」指契约，「历史」指项目既有取样，「本轮」指实测。项目文件零改动。临时探针 `scout-embed.cjs` 与本报告在同一目录。

## Twitch

| 步骤 | 获取、实现与证据 |
|---|---|
| ① 推荐和热门 | 官方 Helix `GET /streams?first=N` 按 `viewer_count` 降序。卡片标「观看人数」，页面标「热门直播」，中文偏好可用 `language`，跨平台分别取候选。本轮访问 `/directory` 看见官网「为您推荐」和独立「直播频道」栏。公开候选 `mobilmobil` 5,174、`blusewilly_retry` 2,895，来自官网侧栏，侧栏顺序与数字并非降序。 |
| ② 平台和分类 | 官方 `GET /games/top` 提供平级 `id/name/box_art_url`，图占位符替换为需要的尺寸。中文优先已校对别名且保留原名。本轮 `/directory` 看见「游戏 / IRL / 音乐与 DJ / Creative / 电竞」网页入口和「谈天说地」封面。「官网导航组」与 Helix 平级目录分别建模，暂无官方公共 API 可填完整父子映射。 |
| ③ 分页和房间 | 官方 `GET /streams?game_id=<id>&first=20&after=<cursor>`，`first` 最大 100。保存 stream `id`、`user_id`/`user_login`、`user_name`、`title`、`thumbnail_url`、`type`、`game_id`、`started_at`、`language`；对照所选 `game_id`，按场次去重。活榜在翻页时浮动。缺失不能仅凭单页判定下播，按已知频道再查。本轮匿名 `curl -LsS 'https://api.twitch.tv/helix/streams?first=1'` 为 401 `OAuth token is missing`，与历史一致。以获准 app 令牌验两页和实际 `game_id`，再开放完整目录。 |
| ④ 身份、配额与授权 | Client-ID 与同应用 app/user Bearer。目录可走应用身份，公开观看可访客态。Client Credentials 的 secret 不能装进发行客户端，使用获准应用鉴权设施，用户凭据留客户端。官方限流为 token bucket，多数 1 点，读取 `Ratelimit-Limit/Remaining/Reset`，429 等待窗口，不把 800 等旧值当所有身份定额。核对 Developer Services Agreement、品牌与媒体展示条款，保留官方播放器与广告。 |
| ⑤ 官网和首帧 | 本轮 `https://www.twitch.tv/mobilmobil` 无用户登录出画，1280×720、1459 帧、播放时间 26.25 秒。隔离浏览器以 `player.twitch.tv/?channel=mobilmobil&parent=localhost&autoplay=true&muted=true` 匿名无点击出画，连续画面从行车变为游戏菜单。正式 HTTPS、正确 `parent`（含所有宿主祖先）、至少 400×300 且保持可见。localhost 开发例外本轮可用，手机通常需要用户手势，窄屏达不到 400px 时可进适配的横屏播放器或官方跳转。 |
| ⑥ 原位换房 | 本轮点击 Room B 将 `mobilmobil` 换成 `blusewilly_retry`，Rubinite 两个画面不同，播放器有 LIVE 标识、静音、齿轮和全屏图标。iframe 仅 1 个，旧 `isConnected=false` / `contentWindow=null`。确认旧浏览上下文销毁，实测始终静音，旧音轨无重叠仍需在可监听环境以有声 A→B 验证。官方 JS 可 `setChannel`、`setMuted`、`getQualities`/`setQuality`，本轮用重建 iframe，实际画质切换、全屏及自定义 CDN 线路未验。 |
| ⑦ 失败和返回 | 官方事件处理 `ONLINE`/`OFFLINE`、`PLAYBACK_BLOCKED`，宿主分别呈现离线、点击播放、受限、连接中断。网络有界重试，正式宿主配置出错或权限不足进官网候选，返回恢复列表焦点与滚动。测试 Stop 后 `frameCount=0`。真实下播与断网未注入，最小复测为可控测试房和独立网络环境。 |

来源：[Helix streams](https://dev.twitch.tv/docs/api/reference/#get-streams) · [games](https://dev.twitch.tv/docs/api/reference/#get-top-games) · [鉴权](https://dev.twitch.tv/docs/authentication/getting-tokens-oauth/) · [限流](https://dev.twitch.tv/docs/api/guide/#twitch-rate-limits) · [嵌入要求](https://dev.twitch.tv/docs/embed/) · [视频播放器](https://dev.twitch.tv/docs/embed/video-and-clips/) · [localhost 说明](https://discuss.dev.twitch.com/t/twitch-embedded-player-updates-in-2020/23956)。

## Kick

| 步骤 | 获取、实现与证据 |
|---|---|
| ① 推荐和热门 | 官方 v2 按开播时间从早到晚，可展示「正在直播」并在当前候选集合内按当前 `viewer_count` 排序。本轮 `kick.com/categories` 重定向 `/browse`，官网直播显示「观众（由多至少）」及 8.4 万、7.6 万等，公开候选 `gmhikaru` 6,973、`paymoneywubby` 8,153 在侧栏。官网可以有全站视图，公开 v2 没有同等热榜排序契约。v1 已弃用。 |
| ② 平台和分类 | 官方 `GET /public/v2/categories` 以 `cursor/limit/name/tag/id` 查询，默认 25、最大 1000，返回 ID、名称、标签、缩略图。平级图墙，主题标签不建父子关系。网站的「类别」与中文「聊天互动」「国际象棋」本轮可见，一部分名称为原文，客户端提供校对别名。 |
| ③ 分页和房间 | 官方 Swagger `GET /public/v2/livestreams?limit=20&category_id=<id>&cursor=<next_cursor>`。默认 100、最大 1000，类目/BCP47 语言最多各 25 项。保存直播 UUID、频道 slug、broadcaster、分类、标题、缩图、观看数、开播时间、成熟内容标志。active 返回代表查询时在线，严格类目按 `category.id` 比对并去重。本轮匿名该端点 `limit=1` 为 401 `Unauthorized`，与历史一致。最小授权测两页、一个类目、核对直播 UUID 与 slug，并确认用官方房间路径打开。 |
| ④ 身份、配额与授权 | v2 支持应用 Client Credentials / 用户 OAuth 授权码+PKCE，与观看访客态分开，secret 不进发行客户端。官方 Swagger 对上述列表未公布稳定速率数值，最大 1000 是页容量，实际配额需应用侧确认；观察响应限流头与 429，遵守退避。官方帮助描述「把自己的直播嵌入网站」，本轮任意公开样本技术可播，第三方聚合展示许可与图像复用仍应核对平台条款；保留官方播放器。 |
| ⑤ 官网和首帧 | 本轮匿名 `kick.com/gmhikaru` 主视频 852×480、2712 帧、播放到 66.08 秒。官嵌 `https://player.kick.com/gmhikaru?autoplay=true&muted=true` 在本机外站 960×540 匿名、不点击即出画，棋子位置与时钟变化。官方参数 autoplay/muted 默认 false，允许 fullscreen；其他 WebView/TV 不沿用默认自动播放承诺。 |
| ⑥ 原位换房 | 本轮 `gmhikaru`→`paymoneywubby` 同位置换到另一持续直播，计时 89:15:29→89:16:30；旧 frame 断开且 `contentWindow=null`，始终仅一个 iframe。静音由 URL 请求，Kick iframe 音态与实际已开启声音后的旧音轨未计量。全屏、档位功能需目标设备用官方控件验，公开帮助未给自定义换档/线路 API。 |
| ⑦ 失败和返回 | 区分目录授权错误、已确认下播、宿主加载超时、平台受限，超时允许有界重试或打开 `kick.com/<slug>`。Stop 后 `frameCount=0`。最小复测需要可控测试房下播、受限公开样本和独立网络切断，确认返回后焦点与候选仍在。 |

来源：[Kick Swagger](https://api.kick.com/swagger/doc.yaml) · [直播目录](https://docs.kick.com/apis/livestreams) · [分类](https://docs.kick.com/apis/categories) · [变更记录](https://docs.kick.com/changelog) · [官方嵌入](https://help.kick.com/en/articles/8010826-how-to-embed-your-kick-livestream)。

## YouTube Live

| 步骤 | 获取、实现与证据 |
|---|---|
| ① 推荐和热门 | 官方 `search.list?part=snippet&type=video&eventType=live&order=viewCount&videoEmbeddable=true` 扫小范围候选，限定 `channelId` 比全站发现更节省。以 `order=viewCount` 取得候选，批取 `videos.list` 的 `liveStreamingDetails.concurrentViewers` 验当前值，字段可能缺失或在结束后停止跟踪。公开候选只有历史或待核的 ID，本轮无成功鉴活的候选，不分配自动播放位。 |
| ② 平台和分类 | 官方 `videoCategories.list?part=snippet&regionCode=<地区>&hl=zh-CN` 获取可本地化的平级类目 ID/title，无官方类目图或两级树。地区和直播语言分别筛。文字导航或应用自有图标，保留官方名。本轮没有 app key，待取一页记录真实本地化、空类及 assignable 状态。 |
| ③ 分页和房间 | 官方 `search.list` 有 `videoCategoryId/pageToken/maxResults`（最大 50），沿 `nextPageToken`。`videos.list` 批补 `id`、`snippet.channelId/channelTitle/thumbnails/categoryId/liveBroadcastContent`、`status.embeddable`、`contentDetails.regionRestriction`、`liveStreamingDetails.actualStartTime/actualEndTime`。实际类别严格按结果验证。以 video ID 定位场次，channelId 保存返回位置。本轮匿名 `curl -LsS 'https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&eventType=live&maxResults=1'` 返回 403 `PERMISSION_DENIED`/`ACCESS_DENIED`，和历史 HTTP 一致。需要正式启用 Data API 的受限项目 key 做两页、类目、详情与状态对照。 |
| ④ 身份、配额与授权 | 公开查询使用项目 key，私有数据和用户操作才需要 OAuth。当前配额页给每项目每日 100 次 `search.list`、100 次 `videos.insert`、其它端点合计 10,000 units，PT 午夜重置，分页另计。共享额度是横向成本，宜限定频道与使用允许的缓存，超量走审计。公开可嵌入节目可以访客播放，具体年龄/地区/嵌入/登录检查由 YouTube 控制。本轮反机器人提示实证遇到登录门槛。 |
| ⑤ 官网和首帧 | 隔离 Orca 标签打开 `youtube.com/@lofigirl/live`，播放器 `LOGIN_REQUIRED`，视频维度和帧数均 0；另一个 `watch?v=4xDzrJKXOOY` 导向 Google `/sorry/`，未继续验证挑战。`www.youtube.com/embed/<videoId>` 可装入真实 localhost 宿主并提供 HTTP Referer、JS `origin`、`allow=autoplay; fullscreen`；本轮 `jfKfPfyJRdk` 显示「此直播录像无法播放」，`4xDzrJKXOOY` 显示登录验证。未见首帧、无法判定点击要求。官方最小 200×200，推荐 480×270，自动播须至少半可见且单屏一个，Android WebView 按应用标识、Referer 与 Media Integrity 契约做。 |
| ⑥ 原位换房 | localhost 两次渲染均为错误，旧 `contentWindow=null` 仅验证卸载。最小前置为两个当前在线、可嵌入且当前宿主访客可看的 video ID，再测 `loadVideoById` 或 `stopVideo`→`destroy`→重建、静音后自动播、手势解除静音、全屏和两时点画面。画质由官方控件处理，IFrame API 查询/设定画质已撤，未提供 CDN 线路选项。 |
| ⑦ 失败和返回 | 本轮实见失效录像与登录检查的官方提示，Stop 后 `frameCount=0`。用 `onError`（如 100 不可用、101/150 禁止嵌入、153 缺客户端标识或 Referer）、`onAutoplayBlocked`、结束状态与有界超时分流。保留官方观看入口，返回本页原候选，地区/年龄/登录门槛由平台判断。真实下播、断网恢复未测。 |

来源：[搜索](https://developers.google.com/youtube/v3/docs/search/list) · [视频字段](https://developers.google.com/youtube/v3/docs/videos) · [分类](https://developers.google.com/youtube/v3/docs/videoCategories/list) · [当前配额](https://developers.google.com/youtube/data/determine_quota_cost) · [IFrame API](https://developers.google.com/youtube/iframe_api_reference) · [最小功能要求](https://developers.google.com/youtube/terms/required-minimum-functionality) · [Android](https://developers.google.com/youtube/android) · [API 修订](https://developers.google.com/youtube/iframe_api_revision_history)。

## 三端最小验收和实测操作

- Windows 本轮覆盖 Orca Chromium 的 localhost 测试外壳。用 `node scout-embed.cjs` 启动，仅监听 loopback。`orca tab create --profile <临时隔离 profile> --url http://localhost:49381/{twitch,kick,youtube}` 分平台打开，先无点击取两帧画面，再 `orca click --page <id> --selector '#b'`、取两个时间点并检查 `oldFrame.isConnected` 与 `oldFrame.contentWindow`，点击 Stop 验 iframe 为 0。匿名官网视频使用 `orca eval --page <id>` 读取 `videoWidth`、`getVideoPlaybackQuality().totalVideoFrames` 与 `currentTime`。为避免扩散公开直播 chat 中的用户名，报告只保留已观察到的画面变化和公开房间 ID。没有记录账号、媒体签名或 Cookie。Twitch 官网初看用独立标签且页面显示「登录」，三家嵌入及 Kick、YouTube 官网用新隔离 profile。已关闭本组标签、停止 server 并删临时 profile。
- 产品 Windows WebView 和正式 HTTPS 宿主仍需做同一序列，另测有声 A→B、播放器全屏/Escape、网络失败和系统浏览器回跳。Twitch 的 `parent` 与 400×300 和 YouTube 客户端身份必须实测，Kick 的正式域嵌入许可需确认。此轮仅 Twitch/Kick 达到 Windows 浏览器内播和原位切房证据。
- Android 手机、平板需获准的隔离测试环境和两个在线样本。记设备及 WebView 版本，按平台手势策略测试竖屏/横屏、触摸播放、全屏与 Back、旧音轨、视图销毁、返回列表、网络回退和外部 Intent。未通过时保留「点击播放」或「去平台观看」。
- Android TV 同样需专用 QA 环境或获准模拟器，测试遥控器焦点、确认键播放/静音、退出全屏与 Back、音频焦点以及能否以官方应用或浏览器打开；终端缺官方接收能力时可显示官方短链/二维码并让手机承接。不动共享物理设备。真实下播需受控公开房间或约定节目结束时间，网络故障用隔离环境模拟，授权错误使用合规的受限样本。未实测 Android 或 TV。
