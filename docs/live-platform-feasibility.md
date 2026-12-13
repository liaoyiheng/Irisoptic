# 历史调查：十三家平台的接口和实测记录

**当前执行范围**仅为哔哩哔哩、虎牙、斗鱼的免申请应用内播放路径。下文是改变准入条件之前的证据快照；其中对申请凭据、合作、外站播放器以及其他十家平台的建议均已退出开发计划。实际实现、凭据边界和测试用例见[三平台接入开发手册](integrations/platform-live.md)。

核对日期为 2026-12-05。范围包括 Irisoptic 已讨论的 13 家平台。这里关心用户从直播首页看到房间、进入平台和分区、选中房间、看到首帧的完整路径。[登录、清晰度、播放与设备验证](platform-live-research.md)另有专项记录。

## 七步核验原始记录

每家记录均覆盖首页推荐、分区、按区找房、鉴权、首帧、切房和故障返回。各组标注了实际设备、样本和取得下一步证据所需的条件。[中国大陆](live-platform-evidence/mainland.md) · [韩国与中国台湾](live-platform-evidence/korea-taiwan.md) · [日本](live-platform-evidence/japan.md) · [全球平台](live-platform-evidence/global.md)

## 已取得的公开样本

下表是本轮从本机匿名 GET 取得的结果，可用 `curl -L --compressed '<地址>'` 复取。房间、数量和排序会随时间和访问地区变化。[四条真实目录样本](../shared/fixtures/sample_live_platform_directory.json)保留接口原始字段名、类型和图片地址，涵盖 B 站与斗鱼的英雄联盟分区，以及斗鱼与虎牙的房间卡片。

| 平台与请求 | 观测结果 | 开发含义 |
|---|---|---|
| [B 站分区树](https://api.live.bilibili.com/room/v1/Area/getList?parent_id=0&need_entrance=1) | HTTP 200，业务码 0，12 个父分区。「网游」ID 2 下有「全部网游」ID 0、「英雄联盟」ID 86、「无畏契约」ID 329，三项均有 `pic` 字段值 | 父区可用文字导航，子区可以图标导航。「全部网游」的 0 是有效 ID，需保留父区上下文 |
| [斗鱼分区树](https://m.douyu.com/api/cate/list) | HTTP 200，10 个父区、518 个子区。`cate1Info` 与 `cate2Info` 通过 `cate1Id` 关联。「网游竞技 → 英雄联盟」子区 `cate2Id=1` 的 `icon` 实际返回 HTTP 200、`image/png`、20822 字节 | 有直接支持两级图标选择器的样本。父类和子类可使用相同数字 ID，存储时保留层级 |
| [斗鱼全站列表](https://www.douyu.com/japi/weblist/apinc/allpage/6/1) | HTTP 200，`data.rl` 有 40 个 `type=1` 房间，字段含数字 `rid`、`cid2`、`ol` 和字符串 `rn`、`nn`、`rs16` | 可生成带名称、主播和封面的列表。`ol` 的平台统计口径待确认 |
| [斗鱼英雄联盟分区第一页](https://www.douyu.com/gapi/rkc/directory/mixList/2_1/1) | HTTP 200，120 个房间中 105 个 `cid2=1`，整页有 11 种 `cid2` | 这是混合列表。页面承诺严格筛选时应按返回的 `cid2` 匹配并处理不足一页的情况。若按平台原序展示，保留每个房间真实分区 |
| [虎牙全站列表](https://www.huya.com/cache.php?m=LiveList&do=getLiveListByPage&tagAll=0&page=1) | HTTP 200，解压 gzip 后 `data.datas` 有 120 项。首项游戏为 CS2，`profileRoom`、`introduction`、`nick`、`gameFullName`、`screenshot`、`totalCount` 都是有值的字符串 | 可取得房间号、标题、主播、游戏和静态截图。人气值需按平台口径解释，客户端需支持响应解压 |

这三个平台的 Web 接口都需要另行确认第三方展示、图片使用和稳定性。其余平台以下注明官方契约、官网或社区资料，仍需应用身份或实际设备的部分列在对应条目中。

## 中国大陆平台

| 平台 | 目录怎么取、能拿什么 | 播放和接入判断 |
|---|---|---|
| 哔哩哔哩直播 | 上表匿名分区树已取样。社区适配器用 `second/getListByArea` 按 `online` 排序，用 `second/getList` 按父子区查房间，映射房间号、主播、标题、封面和平台热度。房间列表依赖平台 Web 请求条件 | 分区可进入产品原型。榜单与公开嵌入待核。公开外链播放器文档按视频 ID 配置。要将直播间放进首页播放器，需核实直播观看授权和移动端支持。[固定版本适配器](https://github.com/xiaoyaocz/dart_simple_live/blob/ba828e6783b176ea5709fcd09f0eb01dfaceeb51/simple_live_core/lib/src/bilibili_site.dart#L61-L234) · [播放器](https://player.bilibili.com/) · [开放平台](https://open.bilibili.com/doc) |
| 虎牙 | 全站列表已取样。社区适配器固定网游、单机、手游、娱乐四个一级类，用 `bussLive?bussType=` 取子类，再按游戏 ID 取房间、定位子类封面。一级类是否完整待核 | 房间目录、图片和二级选择可验证。官方小程序 `playVideo` 用于虎牙房间内部播放传入的地址。第三方客户端播放任意房间需要另取证。[固定版本适配器](https://github.com/xiaoyaocz/dart_simple_live/blob/ba828e6783b176ea5709fcd09f0eb01dfaceeb51/simple_live_core/lib/src/huya_site.dart) · [官方 SDK](https://dev.huya.com/docs/miniapp/dev/sdk/hy-ext-player-play-video/) |
| 斗鱼 | 分区树、图标、全站房间和按区混合列表四项均有实测。`rn` 为标题、`nn` 为主播、`rs16` 为房间图，可由 `rid` 定位房间 | 优先作为两级图墙与严格分区筛选的验收样本。开放平台的第三方推荐分发、房间观看与嵌入权限待核。[固定版本适配器](https://github.com/xiaoyaocz/dart_simple_live/blob/ba828e6783b176ea5709fcd09f0eb01dfaceeb51/simple_live_core/lib/src/douyu_site.dart#L32-L196) · [开放平台](https://open.douyu.com/functional/) |
| 抖音直播 | 社区适配器从首页读取父子分区，按分区取房，房间有 `cover.url_list`、主播和观看指标。分区图片字段留空，其默认列表读取固定分区 720/type 1 | 首页推荐语义、稳定目录授权和外部播放均待核。当前可以规划文字分区，有条件再接图和内播。[固定版本适配器](https://github.com/xiaoyaocz/dart_simple_live/blob/ba828e6783b176ea5709fcd09f0eb01dfaceeb51/simple_live_core/lib/src/douyin_site.dart#L68-L241) · [开放平台](https://open.douyin.com/) |

## 韩国、日本与中国台湾地区

| 平台 | 目录怎么取、能拿什么 | 播放和接入判断 |
|---|---|---|
| SOOP（原 AfreecaTV） | 统一站 `broad/list` 使用 Client ID，支持全站、按父子分区、按观看人数或最新排序，每页最多 60。房间有缩略图。分类接口给 `cate_no`、`cate_name`、`child`，分区图来源待核。`lang` 表示直播语言。分类接口的认证表与请求示例分别使用 access token 和 client ID，需凭应用实测 | 优先做「热门房间 → 分区 → 官方房间」的目录验证。观看页按主播 ID 与场次号定位。官方文档给出 `/{user_id}/{broad_no}/embed` 嵌入路径，受支持宿主、可展示场次和 WebView 首帧待核。旧海外独立站已整合，按统一站对接。[列表](https://developers.sooplive.com/docs/api/broad-watch) · [分类](https://developers.sooplive.com/docs/api/broad-stream) · [应用注册](https://developers.sooplive.com/docs/api/getting-started) · [迁移公告](https://sooplive.helpshift.com/hc/en/3-soop/faq/104-notice-soop-service-integration-data-migration/) · [社区嵌入例](https://github.com/umsungjun/soop-moa) |
| NAVER CHZZK | 注册应用以 Client 身份查 `GET /open/v1/lives`，按实时观众数降序，`size` 最大 20，`next` 翻页。含 `liveId`、`channelId`、标题、封面、`concurrentUserCount` 和分类。`GET /open/v1/categories/search` 必须给关键词，返回 `categoryId`、`categoryType`、`posterImageUrl`。已查的直播列表参数只有 `size`、`next` | 可做热门房间与已知类目海报。全量分区树、按区全量列房仍需补数据。官方帮助明确提到 Clip 的嵌入，直播间外嵌待核。先验证应用内房间播放和切换。[直播](https://chzzk.gitbook.io/chzzk/chzzk-api/live) · [分类](https://chzzk.gitbook.io/chzzk/chzzk-api/category) · [Clip 说明](https://help.naver.com/service/30044/contents/23258?lang=ko) |
| TwitCasting | 官方 `GET /search/lives?type=recommend&lang=ja` 有明确推荐语义。`GET /categories` 返回有直播的父／子分类与场数，按区取房使用 `type=category&context=<子区ID>`。房间有 ID、主播、标题、两档缩图、当前人数和官方链接。文档列 Read 权限、60 次/60 秒，支持应用级认证或用户 Bearer | 适合优先验证日本平台页。子类可做文字选择。官方 Movie 对象还列有可空 `hls_url`、`is_protected`、`is_membership`，值得用获准的公开房间核对返回条件、使用条款和设备首帧。社区有 iframe 使用记录。[官方 API 与示例](https://apiv2-doc.twitcasting.tv/) · [嵌入记录](https://qiita.com/g0zarre/items/0b5c321cc0bf6bb47e0c) |
| Niconico Live | 官网展示推荐、排行、标签和节目缩图。面向第三方的推荐／分类接口、分区图、鉴权和配额待核 | 官方节目链接仅用于调研取样。旧社区资料提到特定频道的外嵌，需核对当前节目资格和授权范围后评估首页播放。[官网](https://live.nicovideo.jp/) · [社区嵌入记录](https://cly7796.net/blog/other/embed-a-niconico-video-live-player-to-page/) |
| OPENREC | 旧站和社区记录包含热门、游戏、直播缩图。2026 年改版后原游戏入口跳向 mellow-fan，旧 API 样本的适用范围已改变 | 暂缓旧站适配。恢复调研的条件是新站能提供公开直播目录、观看条款及可定位的房间入口。[改版公告](https://openrecnext.amebaownd.com/posts/58813825/) · [原游戏入口](https://www.openrec.tv/game/OTTuPY3LOiX) · [历史接口记录](https://qiita.com/pasta04/items/c22933066154b33ae7e0) |
| 17LIVE | 台湾地区官网有热门、应用推荐和主题分类，官方支持逐场设置直播缩图。第三方发现 API、认证、分区父子关系和类目图待核 | 暂缓对用户开放。平台页与内播取决于能否取得目录和观众侧播放契约。[台湾热门](https://17.live/en/suggested/TW) · [使用指南](https://hk.17.live/userguide/) · [缩图说明](https://17mediahelp.zendesk.com/hc/en-us/articles/31063708190745) |

## 全球平台

| 平台 | 目录怎么取、能拿什么 | 播放和接入判断 |
|---|---|---|
| Twitch | Helix `GET /streams` 返回频道、标题、类目、缩略图和 `viewer_count`，默认按观看人数降序，支持 `game_id` 筛选、游标分页。`GET /games/top` 返回热门平级类目及 `box_art_url`。请求带 Client-ID 和 app/user token | 适合一起验证热门、分类图墙和嵌入播放。官方嵌入有 HTTPS、`parent`、最低 400×300 和可见性要求，移动端需要交互。确立应用身份与宿主页面后分别验三端。[房间](https://dev.twitch.tv/docs/api/reference/streams/) · [类目](https://dev.twitch.tv/docs/api/reference/games/) · [鉴权](https://dev.twitch.tv/docs/authentication/getting-tokens-oauth/) · [播放器](https://dev.twitch.tv/docs/embed/video-and-clips/) |
| Kick | Public v2 `GET /public/v2/livestreams` 支持 `category_id`、`language_code`、游标与页大小，返回标题、频道 slug、封面、观看数，按开播时间从早到晚。v2 categories 返回 `id/name/tags/thumbnail`。使用 app/user token。v1 的 `sort=viewer_count` 已弃用 | 能做「正在直播」、平级类目图和按区查房。候选集里的观看数只适合在该集合内排序。官方 iframe 支持 autoplay/muted 参数，默认关闭，两端 WebView 和 TV 仍需验证。[直播间](https://docs.kick.com/apis/livestreams) · [分类](https://docs.kick.com/apis/categories) · [变更](https://docs.kick.com/changelog) · [官方播放器](https://help.kick.com/en/articles/8010826-how-to-embed-your-kick-livestream) |
| YouTube Live | 公开检索用应用 API key。`search.list` 组合 `type=video`、`eventType=live`、`order=viewCount`，可加 `videoCategoryId`、`videoEmbeddable=true`。`videos.list` 批取 `liveStreamingDetails.concurrentViewers`，该值可能缺失。`videoCategories.list` 支持本地化类名，类目图另需来源。默认 `search.list` 配额为每项目每日 100 次，后续分页也消耗调用 | 优先评估指定频道的公开直播，聚合全站发现要先算配额。IFrame 有最小尺寸、可见性、WebView 客户端标识和单屏自动播放限制。每个节目还受嵌入、年龄及地区条件影响。[检索](https://developers.google.com/youtube/v3/docs/search/list) · [额度](https://developers.google.com/youtube/data/determine_quota_cost) · [视频字段](https://developers.google.com/youtube/v3/docs/videos) · [嵌入要求](https://developers.google.com/youtube/terms/required-minimum-functionality) |

## 目录与实际播放复测（2026-12-05）

使用本机 `curl -L --compressed` 取公开目录，未传应用令牌。房间播放使用 Windows 上 Orca 的 Chromium 浏览器。在新测试页中打开官网，并单独用本机 HTTP 页面装载跨域 iframe。数字为单次观测。

| 平台 | 实际请求或操作 | 结果 |
|---|---|---|
| B 站、斗鱼 | 复取上表分区树、斗鱼子区图标和英雄联盟第一页 | B 站仍有 12 个父区。斗鱼有 10 个父区、521 个子区，英雄联盟图标为 208×208 PNG（20822 字节）。120 个房间中 105 个 `cid2=1`，全页有 12 种 `cid2` |
| 虎牙 | 取上表全站列表，打开首项房间 `https://www.huya.com/10188` | 目录返回 120 项。官网页显示主播和「视频回放」字样，两个 video 元素分别记录到 237、272 帧。直播状态与外部嵌入仍待核 |
| SOOP | 查看统一站首页，打开首页给出的 `/loltw` 官方房间，再匿名 GET `https://openapi.sooplive.com/broad/list` | 官网显示热门频道、中文游戏名、观看数及可点击的 `play.sooplive.com` 链接。房间页本次观测为空白。目录请求 HTTP 200，业务码 `-1100`，提示参数无效，待用已注册应用复测 |
| TwitCasting | 匿名 GET `/search/lives?type=recommend&lang=ja&limit=1`，设置 `X-Api-Version: 2.0`。另从公开首页打开实际房间 `illmaill` | API 返回 401、业务码 1000。官网房间视频 1920×1080，连续两次读取 `totalVideoFrames` 为 233 和 1334。独立的本机页面以 960×540 iframe 加载 `https://twitcasting.tv/illmaill/embeddedplayer/live?auto_play=true`，设置 `allow="autoplay; fullscreen"`，无点击出现直播画面。两次截图的比赛计时从 +0:12 推进至 +0:21 |
| Twitch、Kick、CHZZK、YouTube | 匿名 GET Helix `/streams?first=1`、Kick `/public/v2/livestreams?limit=1`、CHZZK `/open/v1/lives?size=1`、YouTube `/youtube/v3/search`（`eventType=live`） | 前三项返回 401，YouTube 返回 403。取得房间字段需要应用身份 |
| 抖音、Niconico、OPENREC、17LIVE | 匿名 GET 各自官网／地区入口 | 抖音首页返回 HTML。Niconico 首页返回多个 `watch/lv…` 节目链接。OPENREC 跳转 `www.mellow-fan.com`。17LIVE 台湾热门页对本次请求返回 403 |

复现外嵌测试时，从 TwitCasting 首页选此刻正在直播的视频房间，替换 iframe 中的频道名。在宿主页面保持前台可见，记录是否需要点击，并在两个时间点检查实际画面。频道下播或轮换后须重新选房。Irisoptic Windows 客户端、Android 手机／平板及 TV 的自动播放和原位切房仍待设备验证。

### 国内平台逐步复验

| 平台 | 目录和分区 | Windows 官网房间实测 | 客户端接入条件 |
|---|---|---|---|
| 哔哩哔哩 | 分区树成功返回，英雄联盟子区 PNG 可取。两个按区接口匿名请求均返回业务码 `-352` | 两场 `live_status=1` 的房间分别以 1600×1280 和 720×1280 持续解码。单独打开 H5 播放器页面仅见播放器外壳 | 通过直播内容合作确认目录与播放权限，在支持的宿主设备复验 H5 iframe。[内容合作](https://open-live.bilibili.com/) · [H5 播放器](https://live.bilibili.com/p/html/bilibili-live-player/docs/new-player-h5.html) |
| 虎牙 | 游戏 1 的前两页各 120 个房间，样本 `gid` 均为 `1`。游戏 8 首批 54 项、第二页为空。游戏图标 PNG 可取 | 586937、988 均为 `ON` 且 `isReplay=false`，两个官网房间均持续解码。返回首房后房态仍在线 | 平台侧确认聚合展示与外嵌范围，实际客户端验证切房、停止旧声音、换线和返回。[分页样本](https://www.huya.com/cache.php?m=LiveList&do=getLiveListByPage&gameId=1&page=2) |
| 斗鱼 | 英雄联盟第二页 120 项中 118 项匹配 `cid2=1`，其余两项需在严格筛选时剔除 | 999、5681268 均标记直播中，官网主视频以 1920×1080 持续解码 | 开发者认证及项目权限审核后，确认目录、外嵌权限和配额，复测真实宿主。[申请流程](https://open.douyu.com/source) |
| 抖音直播 | 官网游戏父区和英雄联盟子区分别见 17、30 个房间链接，已观察到标题、主播、缩图和展示值 | 两个房间都进入验证码页，视频元素为零 | 合作 Android 直播 SDK 提供广场、房间预览和切房，需获批应用验证看播授权与首帧。TV 和 Windows 的支持范围待确认。[SDK 能力](https://open.douyin.com/platform/resource/docs/develop/guide/douyin-live-sdk/interface-and-function/) · [看播授权](https://open.douyin.com/platform/resource/docs/ability/douyin-live-sdk/introduction/) |

### SOOP、CHZZK 与 17LIVE 逐步复验

| 平台 | 平台页与分区选择 | 公开房间和播放实测 | 接入断点 |
|---|---|---|---|
| SOOP | 官网热门页列出两条带场次号的房间链接。官方分类接口提供 `locale=zh_CN`，父子类 ID 要保留前导零。列表支持 `select_key=cate`、分区 ID、页码及按观看数排序 | Windows 浏览器打开两个官方场次时视频元素数均为 0。第一场的官方 `/embed` 返回 HTTP 200，960×540 的外部测试页显示白框 | 注册应用验证中文分类、父子区分页及图片字段，再用官方支持的设备复验两场首帧。白框原因待查。[观看和嵌入](https://developers.sooplive.com/docs/api/broad-watch) · [分类](https://developers.sooplive.com/docs/api/broad-stream) |
| CHZZK | 官网有分类海报和按区房间页。公开 API 只支持按关键词查分类，全站直播每页最多 20 场，可按已加载房间的类目筛选。完整分类目录需补数据来源 | 官网第一房的主视频为 1920×1080，解码帧数 1888→2050。第二房只有广告帧增长，直播主视频为 0 帧 | 注册应用验证目录配额和分页。产品首页内播仍需取得直播嵌入契约并验证两场正片。[直播 API](https://chzzk.gitbook.io/chzzk/chzzk-api/live) · [分类 API](https://chzzk.gitbook.io/chzzk/chzzk-api/category) |
| 17LIVE 台湾 | 官方 App 提供推荐、精选和主题入口。Windows 浏览器访问台湾热门页时收到 `Access Denied` | 从独立公开链接进入一个房间也遭拒，当前房态与首帧均待验证 | 向平台核实支持的访问环境、目录和观看接入方式，再用两个当前节目验证。该响应尚不能定位拒绝原因。[台湾热门](https://17.live/en/suggested/TW) · [访客模式](https://17mediahelp.zendesk.com/hc/en-us/articles/31062816736409) |

### 日本平台逐步复验

| 平台 | 目录和分区 | 播放与切房实测 | 开发前待验 |
|---|---|---|---|
| TwitCasting | 推荐和分类均对匿名请求返回 401。官方分类房间接口支持子区 ID，`limit` 上限 100，文档未列翻页参数。已知频道的官方缩图匿名请求返回 JPEG（22536 字节） | Windows 浏览器在同一外部页面完成 A→B→A。两房均出画，切换后仅一个 iframe，上一房间窗口已关闭。静音和全屏操作有效。历史房间下播后播放器显示等待下次开播，视频帧为 0 | 用注册应用取得推荐、按区结果与限流头。实际客户端验证旧声音停止、切档后生效的画质、下播时退出与返回 |
| Niconico Live | 官网推荐混有直播和预告。排行依据为正在发表评论的观众数，卡片另列来场数和评论数。标签搜索可按直播状态筛选 | 两个官方房间在 Windows 浏览器连续解码，第一房为 1280×720，第二房为 800×450。首间观看页响应头含 `X-Frame-Options: SAMEORIGIN` | 平台侧第三方目录与当前节目外嵌契约、手机和 TV 跳转返回 |
| mellow-fan（原 OPENREC） | 当时 `popular/live` 列出一场正在直播的节目，Minecraft 分区的 Live 页为空，Home 页有历史剪辑 | 会员节目免费试看段在官网以 1920×1080 连续解码，播放时间由 14.32 秒增至 38.82 秒 | 新站的第三方目录、授权播放器和两个同期公开房间。卡片需保留试看或会员标记 |

### Twitch、Kick 与 YouTube Live 逐步复验

| 平台 | 目录、分区与身份 | Windows 浏览器外嵌实测 | 后续验收 |
|---|---|---|---|
| Twitch | 官网可见推荐房及分类图。Helix 热门列表的匿名请求返回 401，应用令牌到位后需用一个 `game_id` 取两页并核对房间所属类目 | localhost 测试页设置 `parent=localhost` 和静音自动播放，从 `mobilmobil` 切到 `blusewilly_retry`，两个房间都出现变化的画面。切换后只有一个 iframe，旧窗口已销毁 | 正式 HTTPS 宿主和 `parent` 配置、开启声音后切房、移动端手势及 TV 遥控返回 |
| Kick | 官网浏览页可按观看人数排列。v2 公共 API 默认按开播时间排列，匿名请求返回 401。应用令牌到位后需核对类目、游标和真实配额 | 官方播放器从 `gmhikaru` 静音自动出画，再原位切到 `paymoneywubby`。第二房的计时继续推进，旧窗口已销毁 | 聚合展示许可、正式客户端有声切房与返回、实际画质控件 |
| YouTube Live | 匿名 `search.list` 返回 403。项目 key 到位后按 `eventType=live`、`videoEmbeddable=true` 选当前节目，再批查场次状态和类目 | 两个样本分别显示录像不可播和登录验证，解码帧数为零 | 需取得两个当前在线且允许该宿主访客观看的节目，重测首帧、切房与下播 |

## 这些数据如何落在产品上

- 直播首页首屏同时提供「平台与分区」、一个活动播放器和候选房间封面。一个房间进入自动播放位的条件是该房间允许嵌入、该设备能内播并且当前宿主允许自动播放。仅因当前播放组件要求手势而暂停起播时，才在同一播放器内显示播放按钮。只能外跳观看的平台暂缓接入；官网房间样本用于核对房态和技术可行性。
- 平台默认页沿用平台能提供的顺序。TwitCasting 可用「平台推荐」，SOOP、CHZZK、Twitch 可用「热门直播」，Kick v2 可用「正在直播」。不同平台的热度值分别标识，跨平台候选可从各平台取若干场，不直接比较观看数、热度和累计人数。
- 分类按 `平台 + 父区ID + 子区ID` 导航，有原图时显示图片，缺图时展示文字。保持接口原有层级，平级类目直接展开。中文界面优先采用平台中文名或经校对的中文别名，保留原名用于定位。语言和地理地区分别处理。
- 房间卡片优先保留平台、可重访的频道或房间 ID、可区分场次的直播 ID、标题、主播、所属分区、封面、在线状态、观看指标及其含义、官方观看链接。来源缺少的字段按可选处理，例如隐藏观看数，房间下播后更新状态。访客观看会话与账号凭据由客户端保管，源包插件通过客户端调用获准能力。应用级机密应通过适合该平台的应用鉴权设施使用，分发客户端里不能内置共享 secret。

## 开发前还要拿到哪些证据

| 验证项 | 操作和验收记录 |
|---|---|
| 应用身份与可持续调用量 | Twitch、Kick、YouTube、SOOP、CHZZK、TwitCasting 各用对应平台注册的测试应用，取一页目录、取下一页、按一个真实类目查房，保存脱敏字段、分页值、限流头或公开配额说明。登记展示、缓存、图片复用和嵌入条款。无公开契约的平台记录合作入口及可确认范围 |
| 推荐与分类准确性 | 比对列表的排序依据和返回类目。斗鱼用上表的混合页验严格筛选。CHZZK 验证已知关键词以外的类目覆盖。SOOP 核实分类鉴权和图标。抽查空类目、空图、无房间、结束分页和重复房间 |
| 播放器与选房 | Android 手机／平板、Android TV、Windows 分别记录同一公开房间的首帧、手势要求、切换房间、关闭旧声音、下播与返回。以当前端在 Irisoptic 内取得直播正片首帧、持续播放及原位换房作为接入验收条件；首页默认播放位另验自动起播 |
| 当前验证进度 | 三家国内平台已取到目录样本。Windows 浏览器已验证 TwitCasting、Twitch 和 Kick 的公开样本可在同一外部页面出画并原位切房。其余平台的目录、房间与鉴权观测见上方复测表。注册应用取数、产品客户端内播、切房及分发资格仍待验证 |
