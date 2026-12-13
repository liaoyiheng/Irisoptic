# 国内四平台直播验收矩阵

2026-12-05 本机 Windows／Orca Chromium 独立匿名配置。目录用 `curl -LsS --compressed --max-time 12 '<URL>'`，只提取业务码和卡片字段。播放用 `orca goto --page <独立页> --url <官方房间>` 后，以 `orca eval` 在两个时点读取可见视频尺寸、`currentTime`、`getVideoPlaybackQuality().totalVideoFrames`、暂停状态及站点状态，未点击播放。没有采集媒体地址、Cookie、账号或签名。历史样本来自项目 `docs/live-platform-feasibility.md` 和 `docs/platform-live-research.md`。

## 哔哩哔哩直播

| 验收 | 获取、实测与产品落点 |
|---|---|
| ① 推荐与人气 | 官网首页「推荐直播」混合虚拟、团播、单机、游戏，显示 17、854、303、965 等值，样本顺序并非按显示值降序。用官方推荐顺序，数值统计口径待定，候选 31057885 和 1918663802。社区用 `second/getListByArea` 的 `sort=online`；本轮匿名 API 业务 `-352`，不能作为上线排序证据。 |
| ② 层级与图 | `area/getList` 实测 HTTP 200/业务 0、12 父区；网游 2 → 英雄联盟 86，官方子区 PNG 实测 HTTP 200、20,368 字节。保留中文原名、父子键和父上下文内「全部」ID 0。官网首页的较粗导航与 API 树是两套呈现。 |
| ③ 按区与房态 | `second/getListByArea` 与 `second/getList` 均按父 2、子 86、页 1、`sort=online` 试取，HTTP 200／业务 `-352`，未取得分页、封面和严格筛选证据。首页有主播、分区和房间链接；`room_init` 对双候选返回业务 0、`live_status=1`、正式 `room_id`。目录权限通过后用两页验证真实区 ID、封面、主播、重房和结束条件。 |
| ④ 权限 | 官网双样本匿名可看、游客弹幕要求登录。官方直播开放平台明列「直播内容嵌套」，展示了完美世界电竞 APP 获取列表和视频流的合作案例。开放平台另外列账号授权、应用审核与一键开播。需要合作方确认聚合推荐、展示及图片使用、可播放内容和端范围，并确认配额；用户会话由客户端保管，应用共享 secret 不下发。 |
| ⑤ 首帧 | 官网 31057885 为 1600×1280、1120→1186 帧，另一间 1918663802 为 720×1280、385→433 帧，双方 `live_status=1`、时间推进且无限时长。官方直播 WEB 文档确有房间页脚本和 H5 iframe，H5 文档注明桌面调试仅 Safari 或用手机。本轮将官方 H5 地址在 Windows Chromium 顶层打开，仅有播放器壳、0 个视频／canvas，无首帧。最小前置为有效获批宿主、许可房间和文档支持的宿主设备，测试真正跨域嵌入。 |
| ⑥ 切换与控制 | 同一独立官网标签从 31057885 导航至 1918663802，后一房独立出帧；这是官网完整导航。Irisoptic 原位切换、旧播放器销毁／停止出声、静音、全屏、实际画质与线路仍需获批组件验证。历史社区账户/换挡逻辑只作能力线索。 |
| ⑦ 失败与端 | 目录 `-352` 时仅保留经授权来源或手工配置的官网入口，H5 壳无首帧时给官网跳转。Windows 浏览器已验官网；Windows 客户端、Android 手机／平板和 TV 未验。后续用获批宿主验证离线、明确权限拒绝、断网、有界恢复、返回列表与焦点。 |

来源：[官网](https://live.bilibili.com/) · [分区树](https://api.live.bilibili.com/room/v1/Area/getList?parent_id=0&need_entrance=1) · [房态](https://api.live.bilibili.com/room/v1/Room/room_init?id=31057885) · [失败的按区请求](https://api.live.bilibili.com/xlive/web-interface/v1/second/getListByArea?platform=web&sort=online&page=1&page_size=20&parent_area_id=2&area_id=86) · [PNG](https://i0.hdslb.com/bfs/vc/0e808167886ad2299971ea49aade69b3663db9b9.png) · [内容合作](https://open-live.bilibili.com/) · [直播 WEB 播放器](https://live.bilibili.com/p/html/bilibili-live-player/docs/) · [直播 H5 iframe](https://live.bilibili.com/p/html/bilibili-live-player/docs/new-player-h5.html) · [一键开播](https://open.bilibili.com/doc/4/ddf67fb6-daad-6023-b67a-cc06a28caa4c)。

## 虎牙

| 验收 | 获取、实测与产品落点 |
|---|---|
| ① 推荐与人气 | 官网首页有「网游竞技／单机热游／娱乐天地／手游休闲」混合板块，也列预告和标题含「重播」的内容。直播候选 586937、988。历史全站 `tagAll=0` 一页 120，`totalCount` 为字符串。游戏 1 当轮页头 `2710768→2310023→1942582`，第 2 页 109348→109202→109166；局部样本支持沿用热度式原序，指标含义、全量单调性与个性化均待确认。 |
| ② 层级与图 | 官网中文大类与细类可见，`/g` 有目录分类图，游戏 1 的官方 PNG HTTP 200，42,392 字节。社区的 `bussLive&bussType=1` 本轮 HTTP 200 返回 HTML 片段，未证明稳定完整树。采用已知父区和游戏 ID，只展示平台真实图。 |
| ③ 按区与房态 | `getLiveListByPage&gameId=1&page=1/2` 两页各 120，`totalPage=6`，两页观测 `gid` 均为字符串 `1`，有 `profileRoom`、主播 nick、screenshot、热度。游戏 8 页 1 有 54 项、页 2 空，观测 gid=8。两候选官网 `TT_ROOM_DATA` 均 `state=ON,isOn=true,isOff=false,isReplay=false`。按 `gid` 筛选，按 `profileRoom` 去重并复查房态。 |
| ④ 权限 | 样本匿名官网无登录可播，高档权益未测。官方 `hyExt.player.playVideo` 在当前虎牙直播间播放给定 m3u8，且虎牙 PC 客户端观众侧标为未实现。目录生产配额、聚合展示、图片和任意房间外站播放须取得支持范围。 |
| ⑤ 首帧 | 官网 586937 为 1280×720、990→1057 帧，988 为 800×450、585→623 帧，当前时间推进，`duration=Infinity`，且各自有明确非回放房态。988 的「视频回放」是另一个 `/video/u/.../video.html` 链接。未获可用于 Irisoptic 任意房间的公开嵌入契约。 |
| ⑥ 切换与控制 | 同一官网标签从 586937 导航到 988，双房出帧，再 Back 到 586937 确认仍在线。官网见超清、音量、全屏，以及 988 的「线路5／线路14」DOM；后台标签尝试点击音量返回 `browser_error`、音量仍 0.5，未验证静音效果。全屏、实际换档、换线、旧音频和 Irisoptic 原位切换未验。 |
| ⑦ 失败与端 | 官网返回路径已经验证。Windows 客户端、Android 手机／平板、TV 应分别以获批宿主验证落地、回退与按键焦点。仅公开官网入口时，不把付费、加密、下播或回放放入首页自动播放候选。网络失败、限制房实测待授权夹具。 |

来源：[官网](https://www.huya.com/) · [分类及图](https://www.huya.com/g) · [PNG](https://huyaimg.msstatic.com/cdnimage/game/1-MS.png) · [第 2 页](https://www.huya.com/cache.php?m=LiveList&do=getLiveListByPage&gameId=1&page=2) · [房 A](https://www.huya.com/586937) · [房 B](https://www.huya.com/988) · [官方小程序播放器](https://dev.huya.com/docs/miniapp/dev/sdk/hy-ext-player-play-video/)。

## 斗鱼

| 验收 | 获取、实测与产品落点 |
|---|---|
| ① 推荐与人气 | 官网「为你推荐」可换一换，整组展示和平精英、主机、无畏契约、英雄联盟等，所见热值 303.5 万、50.8 万、62 万等并非降序。独立的全站历史列表是 40 个 `type=1`；`ol` 统计口径未知，勿当实时观众数。候选 999、5681268。 |
| ② 层级与图 | 匿名 `m.douyu.com/api/cate/list` 当轮 HTTP 200、业务 0，`cate1Info` 和 `cate2Info` 可联两级。历史复测 10 父区、521 子区，英雄联盟 `cate2Id=1` 官方图 HTTP 200、208×208、20,822 字节。保留平台＋层级键，父子 ID 可重叠。 |
| ③ 按区与房态 | 历史 `mixList/2_1/1` 120 项仅 105 是 `cid2=1`。本轮 `/2_1/2` HTTP 200、业务 0，有 `ct/rl/pgcnt`，120 项里 118 为 1，另有 3775 和 1554；首项 `rid=8765564`、主播及封面字段存在。按 `cid2` 严格筛选，缺页继续平台分页，保留 `rid/rn/nn/rs16/ol`，呈现前在获准房态来源复核。两个播放样本官网均标「直播中」。 |
| ④ 权限 | 样本匿名可看。官方开发流程列开发者认证、Aid/Secret、IP 白名单、项目权限审核；公开网页取样均无应用凭据。第三方推荐目录、图片、缓存、调用配额、观看分发和嵌入仍需明确开通。 |
| ⑤ 首帧 | 官网 999 为 1920×1080、923→995 帧；5681268 为 1920×1080、1411→1506 帧，主视频时间推进、无限时长且标「直播中」。第二个视频只有约 4.096 秒，暂停，排除。999 证实赛事直播房有直播流，不证明比赛发生时刻与观看时刻同步。 |
| ⑥ 切换与控制 | 同标签官网导航 999→5681268，两场都出帧。999 显示「蓝光4M」及多个赛事视角，视角与 CDN 线路分别管理。静音、全屏、清晰度生效、停止旧音频和产品原位切换未验。 |
| ⑦ 失败与端 | Windows 官网可做候选入口；Windows 客户端、Android 手机／平板、TV 要凭批准环境分别验下播、限制、网络中断、打开官网/返回及遥控焦点。列表失效时只能使用已获准缓存或房间入口。 |

来源：[官网](https://www.douyu.com/) · [分区](https://m.douyu.com/api/cate/list) · [混合第 2 页](https://www.douyu.com/gapi/rkc/directory/mixList/2_1/2) · [房 A](https://www.douyu.com/999) · [房 B](https://www.douyu.com/5681268) · [官方申请流程](https://open.douyu.com/source)。

## 抖音直播

| 验收 | 获取、实测与产品落点 |
|---|---|
| ① 推荐与人气 | 官网直播首页匿名显示默认候选与「更多直播」，横跨聊／音乐／游戏等，有 2125、2431、151 等展示值。左侧全站「推荐」不是直播热门契约。默认沿用平台获准 Feed 顺序，只用经过确认的数值标签。两公开房间候选 29882266756、978863205583。 |
| ② 层级与图 | 官网「游戏」路径 `/categorynew/4_103`，下有英雄联盟 `/categorynew/4_103_1_1010014`、王者荣耀等。抽样 8 个父类与 8 个实际子类链接为中文文字，没有子节点 img/svg；「更多」有 SVG。优先文字，保存完整复合类目路径，等正式契约确认图标字段。 |
| ③ 按区与房态 | 游戏父页见 17 个数字房间链接；英雄联盟子页见 30 个，抽样卡片有图片、数字房间路由、主播、标题和展示值，其中第 7 个无类目文本，不能判为真正匹配或串区。标准 `orca scroll --direction down --amount 1500` 后仍 30 个链接，未验下一页、游标和正式在线看播状态。与社区按区方法分开，以获批列表做真实区校验、缺值处理和分页，再区分公开 `web_rid` 与正式场次标识。 |
| ④ 权限 | 官方有真正的抖音直播 SDK，提供直播广场、卡片、预览和下滑切房，数据限于 SDK 合作用途；官方说明首次看播手机验证／已有抖音安装则账号授权，Android 接入路径公开。需确认聚合产品用途、展示范围、配额、应用审核、设备范围及 TV/Windows 能力。社区默认 Cookie 和点播 API 均无授权效力。 |
| ⑤ 首帧 | 两个匿名官方候选都显示「验证码中间页」、0 视频元素，未继续操作验证步骤。官网卡片可作为候选，当前场次首帧尚未证实。最小前置是能正常打开房间的官方匿名环境，或合作 SDK 的正式测试应用和许可房间；首页播放器嵌入仍需要许可和端验证。 |
| ⑥ 切换与控制 | 官方 SDK 文档声明房间间下滑切换，匿名浏览未跑通双房。需在获批宿主验证两场真实播出、旧画面和音频停止，以及静音、全屏、清晰度、线路是否有 API 或平台控件。 |
| ⑦ 失败与端 | Windows 桌面网页从验证码页可回到官方目录，未将其视为登录或离线。Android 手机／平板在 SDK 授权流程后验首帧、控制和返回，TV 与 Windows 若没有批准的同类方案，使用经验证的官方观看跳转或二维码交接。测试会分别覆盖下播、权限拒绝与间歇断网。 |

来源：[官网](https://live.douyin.com/) · [游戏父区](https://live.douyin.com/categorynew/4_103) · [英雄联盟](https://live.douyin.com/categorynew/4_103_1_1010014) · [SDK 接口与用途限制](https://open.douyin.com/platform/resource/docs/develop/guide/douyin-live-sdk/interface-and-function/) · [SDK 看播授权](https://open.douyin.com/platform/resource/docs/ability/douyin-live-sdk/introduction/)。

## 实施验收缺口

- Windows 客户端须在获准宿主内保留列表、选择两场确认为在线的房间，记录首帧时间和是否点击；切房后旧实例销毁或停帧并停止旧声，再验证静音、全屏和 Esc、开放的画质／线路实际生效。确认离线、被拒与断网的三个独立结果，返回恢复选中和滚动位置。
- Android 手机与平板分别使用获准 SDK 或支持的 WebView 宿主验证同一流程，增加触屏、旋转、外部跳转回栈和暂停／恢复。TV 先确认官方允许在 TV 运行，验遥控焦点、确认／返回、全屏退出及受支持的授权或手机交接。
- 四家都未在真实 Irisoptic 宿主验证上述步骤，三家的同标签切房来自官网导航。仅验证公开房间可出帧的结论可计入官方跳转候选。平台授权、允许嵌入、设备首帧共同决定首页自动播放资格。项目文件未修改。
