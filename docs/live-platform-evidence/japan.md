# 日本三家平台直播核验

本机 2026-12-05 23:36–23:45 CST，Windows Orca Chromium 独立标签和匿名低频 GET。项目文件未改。首帧证据采用连续帧和时间戳，截图辅助辨认画面。房间为时点样本。共享目录的 `jp-live-scout.cjs` 是本机回环 iframe 夹具，只依赖 Node 标准库，`node jp-live-scout.cjs` 后访问 `http://127.0.0.1:47643/`，需替换为当时在线的公开视频房。

## TwitCasting（ツイキャス）

| 步骤 | 获取方式、实测与产品处理 |
|---|---|
| ① 推荐及人气 | **官方契约** `GET https://apiv2.twitcasting.tv/search/lives?type=recommend&lang=ja&limit=1`。保持推荐原序，算法和热榜等价关系未公布。`current_view_count` 为当前同时观看，`total_view_count` 为累计观看，`max_view_count` 为最高并发且直播中为 0。**本轮**官网繁中页区分「推薦」「人氣」，游戏栏目发现 `roronishitagae/843730971`、`shar_poke/843749203`。首页另外有 `el6_take/843741854` 等候选，名称来自官网卡片。API 匿名带 `X-Api-Version: 2.0` 返回 401/code 1000 `Invalid token`，未把官网样本等同 API 推荐原序。 |
| ② 一级/二级、图标、中文 | **官方契约** `GET /categories?lang=ja` 只列有在线直播的类别，父 `id/name/sub_categories`，子 `id/name/count`，`lang=ja/en`，无图标字段。产品用「TwitCasting（ツイキャス）」和有依据的中文别名，保留日文；未获许可类目图时用文字。**本轮**官网出现繁中「遊戲」「Twitcast遊戲」「人氣」，游戏链接参数 `_system_channel_12` 属于官网入口，API 二级 ID 单独保存。匿名请求分类也为 401/code 1000。 |
| ③ 按区分页和卡片 | **官方契约** `GET /search/lives?type=category&context=<子区ID>&lang=ja&limit=100`；默认 10、上限 100，文档没有 offset、cursor 或 next，按有限候选显示，不承诺真实下一页。`movie.id/user_id/category/title/link/is_live/large_thumbnail/small_thumbnail`，配对 `broadcaster.id/screen_id/name`；客户端精确核对 `movie.category` 和 `is_live`，脱敏验证需用应用身份取一页并比对。**本轮**官网游戏页列出节目号和主播地址；单个已知频道无需鉴权的官方封面 `GET /users/roronishitagae/live/thumbnail?size=small&position=latest` 跟随跳转得 HTTP 200 `image/jpeg` 22536 bytes，不能据此枚举频道。 |
| ④ 身份、限流与授权 | **官方契约**注册应用，Read 目录支持 `Authorization: Basic base64(ClientID:ClientSecret)` 的应用级调用，或者 OAuth 用户 Bearer。应用级 Basic 直接用于资源请求，匿名观众无需为目录登录；示例推荐/分类用 Bearer，Basic 目录的实际 200 仍须授权测试应用复验。若用共享应用机密，存于获准的鉴权设施，不能装进安装包；观众账号凭据只在客户端。每项文档列 60/60 秒，限流按应用或用户，读取 `X-RateLimit-Limit/Remaining/Reset`。公共封面接口例外、文档列不限。需核定商业聚合、外嵌宿主、图片缓存与署名范围。`hls_url` 可空，不据此承诺原生播放权限；过滤 `is_protected/is_membership/is_premier` 等受限候选。 |
| ⑤ 官网、外嵌和首帧 | **仓库历史** `illmaill` 官网帧 233→1334，回环跨站 960×540 外嵌无点击出现连续比赛画面。**本轮**夹具首次直接挂 `https://twitcasting.tv/roronishitagae/embeddedplayer/live?auto_play=true`，`allow="autoplay; fullscreen"`，无点击见游戏 HUD 和主播画面。切到 `shar_poke` 原位出现另一房画面；该房在另一个独立顶层官方播放器中，背景插画本身接近静态，但 1280×720、416→2193 解码帧、播放时间 6.99→36.61 秒，音频解码字节 150453→776762。社区文档佐证 URL 格式，应用内分发许可仍待核。 |
| ⑥ 切房、音频和控件 | **本轮 Windows** A→B→A，点击 B 后 `active=1`、`oldConnected=false`；由 B 返回 A 前保存 B 的 `contentWindow`，切后 `closed=true`，宿主仍是 `/`、仅一个 iframe；再 Clear，A 窗口 `closed=true` 且帧数为 0。已实证旧播放上下文销毁，尚未用独立音频回环测残音或延迟，也未把音频解码字节当扬声器输出。播放器静音操作显示「取消靜音」、音量 50→0；全屏进入/退出均验证宿主 `fullscreenElement` 布尔值；画质菜单列高/中/低，未核实切档后的分辨率或平台线路切换。产品应独占一帧，先拆旧再创建新，保留官方控件。 |
| ⑦ 失败、返回和三端 | **本轮 Windows**历史房 `illmaill` 再开返回「下一場直播開始時將自動播放」，视频 0×0、0 帧；目录匿名 401、清除宿主播放器已实测。中途下播、权限、断网、应用 Back 按钮仍待复现。产品区分离线/权限/网络，候选失败显示手动播放或去官方房，返回拆播放器，保留列表位置。Windows 须在实际宿主复核，以两条有可区分音轨的获准在线房测 A→B 和 Clear 时旧音频归零。Android 手机/平板需真机验证用户手势、静音首帧、横竖屏和返回；TV 需真机验证遥控焦点、全屏、退出和两房声音，各端通过前保持官方跳转，TV 无可用官方承接时提供仅含公开房间 URL 的二维码。 |

来源：[官方 API](https://apiv2-doc.twitcasting.tv/) · [服务条款](https://twitcasting.tv/indexlicense.php?hl=ja) · [官网游戏栏目](https://twitcasting.tv/?genre=_system_channel_12) · [社区外嵌记录](https://qiita.com/g0zarre/items/0b5c321cc0bf6bb47e0c)。归档截图文件名 `6f305ae5-a2b6-48e2-a262-5f2cbce80f08-screenshot.png`（A）及 `8d5d902b-ca79-42d2-88dc-24c916d3f6f9-screenshot.png`（B）在本机 Temp/orca-browser-screenshots。

## Niconico Live（Niconico 生放送／ニコニコ生放送）

| 步骤 | 获取方式、实测与产品处理 |
|---|---|
| ① 推荐及人气 | **本轮官网** `/` 的「おすすめの番組はこちら」明示编辑推荐，混有 `LIVE` 和 `放送予定`；`/ranking` 明示排行依据是当前正在发表评论的观众较多。卡片字段标 `来場者数` 和 `コメント数`，保留原口径，禁止映射为当前同时观看。可见公开候选 `lv351826982` 平等寺、`lv351777603` 马房定点。官方/用户、未来/过往为可见栏目。 |
| ② 一级/二级、图标、中文 | 官网有官方节目/用户节目、游戏导航与房间标签，如平等寺页「一般(その他)」「一般」「リモート参拝」。节目缩图已见。一级/二级父子映射、类目图标和官方中文表述未证实，产品只用中文平台名并保留日文标签，官方跳转入口可先开。 |
| ③ 按区分页和卡片 | **本轮**从首页打开 `/search?keyword=ルーキー&isTagSearch=true`，页面显示 30 项、`放送中/放送予定/放送終了`、排序和过滤，结果如 `lv351955208` 带标题、主播、状态与图。标签查询不等于严格类别；正式目录/稳定身份与分页契约未证实，先保留公开 `/watch/lv…` URL。恢复目录需平台提供程序化读取范围，验证一个类目两页、去重和状态。 |
| ④ 身份、配额与授权 | **本轮**两间官方房匿名播放，评论区要求登录，官网提示 Premium 可提供更高画质。未发现面向第三方的直播推荐/分类、可分发目录或配额；官方 Snapshot 搜索的路由是 `/api/v2/snapshot/video/contents/search`，属于点播。合作方需书面确认发现接口、使用范围及外播/节目资格。 |
| ⑤ 官网、外嵌和首帧 | **本轮 Windows**由首页进入 `/watch/lv351826982`，没点播放即 1280×720、161→779 解码帧、24.23→44.81 秒；`curl -sSI` 对该页见 `X-Frame-Options: SAMEORIGIN`。点平等寺「共有」只见「URLを取得」。**历史社区**2016 年有获发布者允许的特定频道官方外嵌案例，不能套用当前 watch 页。当前外嵌验收前置是由一个当前节目提供官方嵌入代码，在获准宿主实际解码。 |
| ⑥ 切房和控件 | **本轮**同一独立标签从平等寺经排行导航到 `/watch/lv351777603`，第二房没点播放即 800×450、430→980 帧、37.23→55.57 秒。官网两房导航已证，原位外嵌和旧声音测量待上述前置。第二房见静音、全屏，设置菜单见「画質」「低遅延重視」；未测生效档位/线路。产品采用系统浏览器/官方入口，按设备和节目保持官方控制。 |
| ⑦ 失败和三端 | Windows 匿名官网两间在线实测；实际下播、受限房阻断、断网和按返回未测，接入后复测一间已结束、一间公开标示部分免费/会员限制以及用户返回。手机/平板优先官方跳转，官方 Android App 商店描述支持用户无需自行注册，首次启动自动发放账号，不推导 WebView 内播。TV 需确认设备可打开的官方承接方式、遥控和返回，否则保留公开链接二维码。 |

来源：[官方首页](https://live.nicovideo.jp/) · [官方排行](https://live.nicovideo.jp/ranking) · [平等寺](https://live.nicovideo.jp/watch/lv351826982) · [马房定点](https://live.nicovideo.jp/watch/lv351777603) · [官方点播搜索](https://site.nicovideo.jp/search-api-docs/snapshot) · [官方 Android 应用](https://play.google.com/store/apps/details?hl=ja&id=jp.co.dwango.nicocas) · [历史外嵌](https://cly7796.net/blog/other/embed-a-niconico-video-live-player-to-page/)。

## OPENREC → mellow-fan（メローファン）

| 步骤 | 获取方式、实测与产品处理 |
|---|---|
| ① 推荐及人气 | **本轮官网**首页把主题 PPV、`ライブ配信中` 和 `過去の人気ライブ` 分开。公开 `/popular/live` 只有一个不同节目 `/live/nvg6y2iahmb`，标题 `Auribus oculi fideliores sunt.`、主播 `ダークネス碧`，`LIVE` 与 `一部無料`，有封面；首页没有提供其人气计算口径。只能提供官网入口或经授权的当前公开活动，过去热门、预告和 PPV 各呈现自身状态。 |
| ② 一级/二级、图标、中文 | **本轮**旧 Minecraft 链接 HTTP 301 到新站 `/game/OTTuPY3LOiX`，保留游戏名及独立的 Home/Live/Clip/预定/视频标签，游戏页带概要；当前直播的房间页还显示 `Dead by Daylight` 与「雑談」。没证实存在活的公开通用两级分类 API、类目图标契约。官网支持「中文(簡体)」选项；产品可标 mellow-fan（原 OPENREC），源游戏名保留。 |
| ③ 分区分页和卡片 | **本轮** `/game/OTTuPY3LOiX/live` 明示「動画がありません」，0 个节目链接，而同游戏 Home 有历史剪辑；没有把历史剪辑计入。`/popular/live` 本次一个 slug、无下一页控件，主播 `/user/darkness-ao` 和房间 slug 分开。待官方提供现代目录或两个真实分类样本后，验证第二页、严格筛选、公开权益、缩图复用。 |
| ④ 身份、配额与授权 | **官方**2026-07-01 转为创作者/粉丝社区。10/21 维护公告说明观看仍可用、10/30 开停播管理恢复、Android TV/Fire TV 部分能力 10/22–23 恢复。一般配信者调整另见官方帮助链接，短链本机出现 Cloudflare 验证，第三方新闻补充一般账号免费开播结束、公认频道继续。**本轮**房间显示为订阅会员场的免费试播，官网另有免费、会员和 PPV 标签。无新站公开第三方目录/认证配额/授权外嵌证据；旧 API 社区样本仅历史，应用目录要先取得合作身份和条款。 |
| ⑤ 官网、外嵌和首帧 | **本轮 Windows**从公开直播列表进入 `/live/nvg6y2iahmb`，无点击、匿名 1920×1080、113→1583 解码帧、14.32→38.82 秒，页面明示「サブスクメンバー限定配信の無料お試し公開中です」。分享弹窗只见复制节目 URL 和起始时间；普通链接 HEAD 200 无 XFO/CSP 记录不代表许可或可嵌入，未强行加载普通观看页。 |
| ⑥ 两房、旧声、静音全屏画质线路 | **本轮断点**公开列表只有一个正在直播节目，当前页面分享无外嵌入口。两间同期可匿名或获准的直播加官方播放器或授权嵌入说明，是原位切换与声音验收最小前置。官网自带控制项优先，静音、全屏、清晰度和线路切换未确认，对第三方客户端不承诺。 |
| ⑦ 失败和三端 | Windows 已证一段官网免费试看及空游戏直播目录，未跨越试看片段或测付费状态、网络失败和下播切换。Irisoptic 可只导航到官方观看；有限试看标示、保留返回路径，网络与访问权限采用各自状态；Android 手机/平板验证官方浏览器或已装官方 App 的返回，TV 官方维护公告证实存在 Android TV/Fire TV 应用，当前房间深链/遥控/回退须真机确认，无接收端时显示公开链接二维码。 |

来源：[改版公告](https://openrec.co.jp/news/8667979283) · [一般配信者说明](https://openrec.zendesk.com/hc/ja/articles/57503565150617) · [维护公告](https://openrec.zendesk.com/hc/ja/articles/63464697331481) · [第三方改版报道](https://kai-you.net/article/95835) · [直播列表](https://www.mellow-fan.com/popular/live) · [直播样本](https://www.mellow-fan.com/live/nvg6y2iahmb) · [分区直播](https://www.mellow-fan.com/game/OTTuPY3LOiX/live) · [当前条款](https://www.mellow-fan.com/about/policy) · [历史接口](https://qiita.com/pasta04/items/c22933066154b33ae7e0)。
