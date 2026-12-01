# TVBox 实现方法调研

范围：配置、点播目录及播放、直播及节目单、跨端导航所需数据。以下「源码」为公开分支的静态考证，「建议」为 Irisoptic 的重写方案，不代表上游行为，也不承诺兼容任意 TVBox 配置。Android 手机/平板/TV 用 Kotlin，Windows 用 Rust；不移植 Java 源码或上游 UI，不选择播放内核或窗口框架。

## 1. 先拆清楚「源」是什么意思

| 概念 | 上游例子 | 应该在哪切换 | 切换影响 |
|---|---|---|---|
| 配置订阅 | 整份 JSON 或多配置索引 `urls` | 设置 → 配置管理 | 更换一批站点、直播源和解析器 |
| 点播站点 | `sites[]` 中一个 `key/name/api/type` | 点播页「站点」；详情「其他站点」 | 目录、分类、影片 ID 和接口可能全变 |
| 影片播放线路 | 详情中的 `vod_play_from`、`vod_play_url` | 详情或播放器「线路」 | 同站同片，剧集集合及播放令牌可能变 |
| 解析器 | `parses[]`，按分支规则使用 | 播放器故障处理/高级菜单 | 同一集的解析方法变，不是换片 |
| 直播列表 | `lives[]` 子项或独立 M3U/TXT | 直播频道面板「直播源」 | 更换整套分组和频道 |
| 频道线路 | 单个频道的 `urls` | 播放器「线路」 | 同一频道另一个地址 |

**配置不是片库，分类也不是应用一级菜单。** 导入只获得访问策略和地址；影片、剧集及流地址分阶段获取。一份配置可以同时声明点播和直播。不要把配置 URL、站点 `api`、影片播放令牌、最终流地址放进同一种 `SourceUrl`。

## 2. 配置导入

### 源码实现

- [TVBoxOS ApiConfig][boxcfg] 与 [FongMi VodConfig][vodcfg]：识别多配置 `urls` 或实际配置；点播 `sites` 提供站点，`spider` 是默认插件入口包，站点可以有独立 `jar`，`parses` 定义解析器，`flags` 参与播放处理。不是每个字段每个站点都用。
- 站点 `api` 对 HTTP 类型是接口地址，对 Spider 可以是 `csp_` 标识或脚本入口；`ext` 是站点/插件私有参数，可能是字符串、路径或对象，不能强行解释成 URL。`categories` 用来约束/排序站点的展示分类；不是完整目录。`searchable`、`quickSearch`、`changeable`、`filterable` 等字段需按分支认，不能都泛化为同一布尔值。[FongMi Site][site]、[TVBoxOS ApiConfig][boxcfg]
- [FongMi LiveConfig][livecfg] 区分独立直播配置与从点播配置同步的直播部分；独立地址可以直接给播放列表文本。`headers`、代理、规则、DNS/host 等属于连接和处理策略，不是菜单资源。

### 重写建议

导入先预览：显示识别出的站点和直播列表、当前平台支持情况、未知格式及失败项；确认后启用。保留配置原始字段、原配置出处及适配器版本，在对应方言内处理相对引用和扩展字段。点播配置与独立直播订阅可并存，更新失败保留上一次可用版本。不要因一项插件不支持就丢掉同一配置里的普通 HTTP 站点。远程配置不得凭导入自动执行插件、变更系统网络设置或读取本地文件；请求头和临时播放地址不落明文日志，跨域重定向不自动转发凭据。

## 3. 点播：调用方法与能拿到的数据

依据：[TVBoxOS SourceViewModel][boxvod]、[FongMi SiteApi][siteapi]、[FongMi Result][result]、[FongMi Vod][vod]。

| `site.type` | 上游调用方法 | 可以得到什么 / 不保证什么 |
|---|---|---|
| `0` CMS XML | 请求 `api` 取首页；分类请求 `ac=videolist&t=<分类ID>&pg=<页>`；详情用 `ac=videolist&ids=<ID>`；`wd=<关键词>` 搜索 | RSS XML 的分类、分页视频列表、详情、XML 线路；字段随接口，列表可能无海报；不能默认有结构化筛选。TVBoxOS 对筛选另传查询值及 `f`，已核查的 FongMi 不对 type 0 发 `f` |
| `1` CMS JSON | 首页请求 `api`；分类/详情用 `ac=detail`，加 `t/pg` 或 `ids`；搜索用 `wd`；按方言发送筛选 | JSON `class/list/filters/pagecount` 等；常见 `vod_*` 元数据和线路。TVBoxOS 搜索附 `ac=detail`，该 FongMi 分支搜索未附，且带 `quick`；不能写死一套参数 |
| `3` Spider | `homeContent(true)`、可选 `homeVideoContent()`、`categoryContent(tid,page,filter,extend)`、`detailContent(ids)`、`searchContent(keyword,quick[,page])`、`playerContent(flag,id,vipFlags)` | 这些是插件方法，不是 HTTP 路径。输出与 JSON 数据结构相近，但推荐、筛选、搜索分页、文件夹、播放和字幕取决于插件；同为 type 3 也可能是不同运行时 |
| `4` HTTP 代理式 JSON | 首页 `filter=true`；分类 `ac=detail&t=…&pg=…&ext=…`；详情 `ac=detail&ids=…`；搜索 `wd`；播放 `play=<令牌>&flag=<线路>` | 不需要本地加载 Spider 就可以调用该 API；`extend` 是站点配置附加值，`ext` 是分类筛选 JSON 的 Base64。TVBoxOS 分类用常规 Base64 并带 `filter=true`，该 FongMi 用 URL-safe Base64；长参数 GET/POST 策略也有差异 |
| 其他值/私有类型 | 不归入上面四类；基于实际源码和样本另外建适配器 | 不用猜数字含义，也不承诺任何 `type:2`、自定义协议或本地推送格式跨端可用 |

### 目录请求顺序

1. **站点首页**：取 `class`（分类 ID/名称）、可选的 `filters`（以分类 ID 对应多个筛选组）和 `list`（首页条目）；Spider 可以单独返回推荐并替换首页列表。没有推荐就显示分类入口或空态，不制造「热门」；没有分类但能搜索，仍能进入站点。
2. **分类分页**：请求键是配置/站点、分类 ID、筛选条件、页码。年份、地区、语言、排序只是潜在筛选组，必须按源返回；展示名称和提交值分开。切站、切分类、改筛选后重置第一页并取消旧请求；没有有效总页数时以空页/重复页等信号防止无限加载。
3. **列表与搜索**：常用 `vod_id`、`vod_name`、`vod_pic`、`vod_remarks`、`type_name`，可缺海报和备注，少数条目是文件夹而非影片。如列表没有海报，上游部分分支会按 ID 补查；重写不应逐格发请求。搜索默认只查启用且支持搜索的站点；跨站限并发、逐站出结果、允许单站失败。影片 ID 只在站点内有效；同名不等于同一内容，不自动合并。
4. **详情**：可获得 `vod_year/area/director/actor/content` 及播放线路，具体有无由站点决定。评分、预告、演职员头像、统一热度和统一作品 ID 不是这些接口的通用契约。没有线路时应显示「暂无可播放线路」，详情仍可用。

### 线路、选集与解析

上游 JSON 常用 `vod_play_from = A$$$B` 与 `vod_play_url = 第1集$token1#第2集$token2$$$正片$token3`。两边按 `$$$` 分组、按位置配对；组内以 `#` 分集，集名/令牌按第一个 `$` 分隔。XML 能以 `<dl><dd flag="…">…</dd></dl>` 给线路。见 [FongMi Vod][vod]、[Flag][flag]。`token` 不是必然可播的 URL，可以是 ID 或网页。

选集后按 `站点 + 线路标识 + 令牌` 请求 `playerContent` 或 HTTP `play`，CMS 分支也可能无需再请求站点、直接判断令牌或应用站点 `playUrl`。结果可能给 `url`（一个地址或多档）、`header`、`parse/jx`、`playUrl`，某些分支还能给 `format/subs/skips/danmaku/drm/timeshift` 等。`parse/jx` 是分支的解析控制值，**不表示不同清晰度**；不要直接交给播放器或全局硬编码。建议归一成「可直放」「需解析」「需当前平台不支持的能力」「失败」；解析完再把媒体地址、作用域内的请求头及可选字幕交播放器。地址可能有时效，续播时按令牌重新解析，不把过期 URL 当历史主键。

**换线路不是换站。** 同片换线路优先匹配明确的剧集编号/标题，无法确定就让用户选；不要假设两条线路第 N 项相同。换站则用标题及年份等搜索候选，由用户确认，不无条件沿用进度。清晰度、音轨、字幕是另一组播放选项；有数据才显示。

## 4. 直播：从列表到频道和节目单

依据：[FongMi LiveConfig][livecfg]、[LiveParser][liveparser]、[Channel][channel]、[EpgParser][epg]、[TVBoxOS ApiConfig][boxcfg]。

| 输入 | 上游怎么做 | 归一化数据 |
|---|---|---|
| 配置内 `lives[]` 或独立配置 | 选择一个直播列表，读其 `url` 或分支支持的内联分组/API | 列表名、分组、频道、候选地址、源级头和 EPG/台标设置 |
| IPTV 扩展 M3U | 识别 `#EXTM3U`；`#EXTINF` 带频道名、`group-title`、`tvg-id/name/logo/chno` 等，随后是地址；源头可能声明 `tvg-url` / `url-tvg` | 分组、频道名称/编号、台标、EPG 匹配键、线路，及部分扩展头和回看参数 |
| TVBox TXT | `组名,#genre#` 建组；`频道名,地址` 加频道；指定分支用 `#` 拆备用地址 | 基本的分组、名称与线路；通常没有丰富节目数据 |
| 结构化 JSON/直播 Spider | TVBoxOS 有 `group → channels → urls` 读取；FongMi 也可解析分组数组，并在源带 `api` 时调用 `liveContent` | 分支私有能力，字段名称/支持版本不能混为一谈 |
| XMLTV / gzip XMLTV | 独立下载和解析；按 `tvg-id` 优先，按频道名别名匹配为辅，按时区换算节目时间 | 频道节目起止时间、标题；用于「正在播/接下来」和节目单。无 EPG 不影响电视流播放 |

IPTV M3U（频道列表）与 HLS m3u8（单流清单）不是同一个导入入口，不能把 HLS 分片当一批频道。台标、时移和回看都可缺；EPG 只能告诉你播过什么，回看还需可用的地址模板/授权及时间窗，时移则要播放链支持。电视换台和线路试播要取消前一个播放请求；只在明确同一频道且线路候选有限时建议尝试回退，不无限轮询。

## 5. 菜单与交互：固定一级，动态二级

| 固定入口 | 数据驱动的下级 | 何时不显示或降级 |
|---|---|---|
| 点播（默认起始页） | 继续观看 → 可选推荐 → 站点选择 → 站点分类 → 分类筛选 → 列表 | 无推荐跳过；无分类保留搜索；无海报用文字卡片；后来可加独立首页，但不依赖订阅有统一推荐 |
| 直播 | 直播源 → 分组 → 频道 → 当前/下个节目；播放器叠层提供线路与节目单 | 无 EPG 显示「暂无节目单」；只有一条线不出现切换；回看不支持时不显示点击播放 |
| 搜索 | 点播关键词 → 当前站/全部支持站点 → 带站点标记的结果；直播按需本地搜频道 | 不把频道名搜索和远程点播搜索混成一个后台请求 |
| 我的 | 继续观看、播放历史、影片收藏、频道收藏 | 这些是应用自己维护的数据，不假设接口能提供账户或历史 |
| 设置 | 配置管理、站点管理、独立直播订阅、播放与诊断 | 只有实际支持时提供高级解析配置；不把 `parses` 暴露成普通频道 |

- **手机**：底部保留点播/直播/搜索/我的，设置从个人页进入；站点用选择面板，分类用横向标签，筛选用底部面板。详情将「换站」与「线路 / 选集」分开。
- **平板**：用导航侧栏，利用两栏做分组/频道、节目单或影片详情；状态与手机一致。
- **TV**：左侧一级导航、主区域分类和卡片；确定进入、返回逐级收起播放器叠层；回到目录恢复站点/分类/滚动与遥控焦点。直播叠层可快速换组、台和线路；当前/下一节目不过度占用屏幕。
- **Windows**：左侧一级导航与站点/频道侧栏，主区域目录或播放器，详情/节目单可并排。支持鼠标和键盘，焦点、返回及菜单语义与 Android 一致。

## 6. Kotlin / Rust 重写边界与验收设计

**共享数据契约，不预设共享运行时代码。** 用脱敏真实响应和可复现的 JSON/XML/TXT/M3U/XMLTV 夹具核对 Kotlin 与 Rust 的行为；本机、服务端或混合采集的取舍另行调研。

| 层 | 公共契约建议 | 平台边界 |
|---|---|---|
| 导入与识别 | `Config → Site[] / LiveSource[] / Resolver[]`；配置项与能力有各自稳定 ID；记录方言和不支持原因 | Kotlin/Rust 各自实现导入和持久化，不让 UI 直接认私有原始字段 |
| 点播适配 | `home / list(category,filters,page) / search / detail / resolve`；`MediaKey=(configId,siteKey,itemId)`；`Detail → Line[] → Episode[]` | CMS XML/JSON 及受测的 type 4 HTTP 先做成双端适配；使用一致的字段缺省和错误语义 |
| 直播适配 | `LiveSource → Group[] → Channel[] → StreamCandidate[]`，节目单单独关联；默认不按频道名跨订阅合并 | 先约定 M3U/TXT/内联 JSON 和 XMLTV 的测试范围；`ChannelId` 与 EPG 匹配键分离 |
| 播放解析 | `Playable` 带媒体地址、作用域内的头、协议提示和可选字幕；区分解析超时、鉴权、不可播、格式不支持 | 客户端原生播放能力独立验证；协议被识别不代表能解码、能加头或能回看 |
| 插件 | 订阅能导入、Spider 能识别，与「插件可以执行」是三件事 | [FongMi BaseLoader][loader] 分派 JAR、QuickJS、Python、Node；[JarLoader][jar] 使用 Android `DexClassLoader`，Rust/Windows 不能原样加载。Android 若需要兼容需另评估桥接和隔离；Windows 若要支持部分脚本，先逐项验证宿主 API、代理及运行时依赖。未证实运行能力的平台须明确标为不支持，不把配置识别当成 APK/DEX 或第三方运行时兼容 |

**调研验证顺序，不是开发排期**：先查原始数据来源和授权，再采样目录、详情、解析、实播，最后按证据决定菜单和播放器要求。覆盖筛选、跨站搜索、文件层级、直播房间、XMLTV、线路、回看、插件与多平台差异。选内核前用有权使用的测试流验证协议、请求头、字幕、切台及错误回退。见[独立采集与鉴活调研](independent-acquisition-and-probing.md)。

**夹具验收重点**：多配置索引、独立直播+组合配置、`type:0/1/4` 请求差异、缺海报/缺分类/无筛选、返回空页与重复页、同名不同站点、线路剧集不对齐、剧集令牌非 URL、分组同名频道、频道多线路、XMLTV ID 命中/同名歧义/时区及无回看、Windows 导入 type 3 后保留可用 HTTP 站点。各端断言归一化输出与可见行为，不照搬上游缓存和 UI 结构。

## 7. 证据与未验证项

- 固定版本：q215613905/TVBoxOS `89ec1b7504426b3ff5e9d0996c3bbf50c9d2eff0`；FongMi/TV `e296b5905ddb2ba34914f55c205b8cfb92279bc6`；[CatVodSpider 示例][demo] `ab5b0057ed041058ea815954b7e682fd7e07179e`。TVBoxOSC 发行仓库可用于追溯分支，不用它的发布说明代替源码。
- 静态核对配置解析、请求分派和数据模型。未访问真实节目源、运行插件或验证 Android/Windows 播放；未指定要兼容的实际 fork、配置与样本。`type:4` 方言、私有 `type`、自定义 URL scheme、远程解析和 DRM 仍需以授权或脱敏样本核对，不据此承诺兼容。
- 参考行为不等于拷贝代码。若后续决定引入上游源码或第三方组件，另行核查许可证、分发要求及内容授权。

[boxcfg]: https://github.com/q215613905/TVBoxOS/blob/89ec1b7504426b3ff5e9d0996c3bbf50c9d2eff0/app/src/main/java/com/github/tvbox/osc/api/ApiConfig.java
[boxvod]: https://github.com/q215613905/TVBoxOS/blob/89ec1b7504426b3ff5e9d0996c3bbf50c9d2eff0/app/src/main/java/com/github/tvbox/osc/viewmodel/SourceViewModel.java
[vodcfg]: https://github.com/FongMi/TV/blob/e296b5905ddb2ba34914f55c205b8cfb92279bc6/app/src/main/java/com/fongmi/android/tv/api/config/VodConfig.java#L129-L229
[livecfg]: https://github.com/FongMi/TV/blob/e296b5905ddb2ba34914f55c205b8cfb92279bc6/app/src/main/java/com/fongmi/android/tv/api/config/LiveConfig.java#L117-L194
[siteapi]: https://github.com/FongMi/TV/blob/e296b5905ddb2ba34914f55c205b8cfb92279bc6/app/src/main/java/com/fongmi/android/tv/api/SiteApi.java#L54-L355
[site]: https://github.com/FongMi/TV/blob/e296b5905ddb2ba34914f55c205b8cfb92279bc6/app/src/main/java/com/fongmi/android/tv/bean/Site.java
[result]: https://github.com/FongMi/TV/blob/e296b5905ddb2ba34914f55c205b8cfb92279bc6/app/src/main/java/com/fongmi/android/tv/bean/Result.java#L39-L146
[vod]: https://github.com/FongMi/TV/blob/e296b5905ddb2ba34914f55c205b8cfb92279bc6/app/src/main/java/com/fongmi/android/tv/bean/Vod.java
[flag]: https://github.com/FongMi/TV/blob/e296b5905ddb2ba34914f55c205b8cfb92279bc6/app/src/main/java/com/fongmi/android/tv/bean/Flag.java#L87-L99
[liveparser]: https://github.com/FongMi/TV/blob/e296b5905ddb2ba34914f55c205b8cfb92279bc6/app/src/main/java/com/fongmi/android/tv/api/parser/LiveParser.java#L54-L205
[channel]: https://github.com/FongMi/TV/blob/e296b5905ddb2ba34914f55c205b8cfb92279bc6/app/src/main/java/com/fongmi/android/tv/bean/Channel.java
[epg]: https://github.com/FongMi/TV/blob/e296b5905ddb2ba34914f55c205b8cfb92279bc6/app/src/main/java/com/fongmi/android/tv/api/parser/EpgParser.java#L71-L237
[loader]: https://github.com/FongMi/TV/blob/e296b5905ddb2ba34914f55c205b8cfb92279bc6/app/src/main/java/com/fongmi/android/tv/api/loader/BaseLoader.java#L129-L143
[jar]: https://github.com/FongMi/TV/blob/e296b5905ddb2ba34914f55c205b8cfb92279bc6/app/src/main/java/com/fongmi/android/tv/api/loader/JarLoader.java#L60-L79
[demo]: https://github.com/FongMi/CatVodSpider/blob/ab5b0057ed041058ea815954b7e682fd7e07179e/README.md
