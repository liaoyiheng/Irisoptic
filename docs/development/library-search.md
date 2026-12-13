# 资料、片源搜索与观看记录开发说明

行为以[产品约定](../product-behavior.md)和[播放器约定](../player-behavior-proposal.md)为准。下文的「基线」指 `5f9f602`，「WIP」指主工作树中尚未合入的实现。接口和 SQL 示例描述待实现的契约。[TMDB 接口](../integrations/tmdb.md) · [Bangumi 接口及 Archive](../integrations/bangumi.md)

## 身份和导航

| 对象 | 决定身份的字段 | 例子与兼容规则 |
| --- | --- | --- |
| 资料作品 | `provider, kind, id` | `(tmdb,movie,42)`、`(tmdb,tv,42)`、`(bangumi,subject,42)` 独立。资料 ID 用正整数的规范十进制字符串传过桥，避免 JS 数字精度丢失。人物、季、合集有独立路由类型，作品收藏仅接电影、TV 和动画条目。 |
| 站点条目 | `MediaKey(config_id, site_key, item_id)` | 一条站点条目即一条片源收藏、一条最新观看记录。`site_key`、`item_id` 是源包定义的区分大小写的不透明字符串，由插件结果原样携带，禁止把标题、列表下标、播放地址或资料 ID 当作条目身份。 |
| 源包命名空间 | 源包安装谱系的永久 UUID，`config_id = pack:<uuid>` | 注册表按 `(pack_id, subscription_fingerprint)` 唯一分配。指纹由本地密钥 HMAC 规范订阅 URL 得到，保留 path 和 query 的语义，忽略 fragment，只统一 scheme/host 大小写和默认端口。对原订阅的版本更新、回退、卸载重装复用 UUID，更换订阅或声明的 `packId` 分配新 UUID。由同一订阅发布的包须维持 `site_key` 和 `item_id` 的含义，改变含义时要换 key 或声明显式映射。镜像或 URL 改名的历史归并需要可信的谱系映射或用户明确重绑定。 |
| 旧导入源与未归属源包 | 保留旧 `(config_id, site_key, item_id)` | 已有 legacy `config_id` 继续按原配置路由，给新 `pack:` 命名空间留保留前缀。旧 `source-pack` 是所有包共用的常量，当前或前一包都无法证明旧记录出自哪一包。保留记录、展示原数据并提供重新找源，用户选中目标后才允许明确关联。 |
| 线路、集数 | `MediaKey` 内的 `line_key`、`episode_key` | 用最新详情的同线路顺序确定下一集。跨线路定位优先使用提供方明确的同集映射，其次使用双方唯一的明确季集号或唯一可信标准化集名。遇到重复集名、缺季信息、特别篇等歧义时展示选集；`EpisodeItem.token` 留在解析输入中。 |

基线 TMDB 卡片用 `builtin-tmdb / tmdb / <movie|tv>:<id>`。WIP 的 `HubCard` 使用 `tmdb:<type>:<id>` 或 `bgm:<id>`，WIP `IrisHubOps.buildHubFavoriteKey` 将 Bangumi 收藏编码为 `builtin-bangumi / bangumi / <id>`。这些都是桥接或迁移格式，入口处转换为带类型的详情键。源包基线的 `SOURCE_PACK_CONFIG_ID = "source-pack"` 同时用于适配器结果和 override，`resolve_active_site` 只收 `site_key`；WIP 的源包精简同样需要迁移这一点。另有适配器输出、活动站点索引、详情和解析缓存、选中项与相册散列、override、收藏查找、播放记录、删除和导入/导出均须贯穿完整键。受信任的 Core 在解析适配器输出时盖上快照里的来源键，避免插件自报身份。详情和解析调用按完整键校验活动谱系与站点能力，缓存另外纳入运行时版本。保留单活动包的规则，点旧包记录时提示恢复对应订阅或重新搜索。站点显示名和源包显示名保留为快照。[MediaKey 与播放模型](../../shared/crates/iris-model/src/lib.rs) · [包清单及站点能力](../../shared/crates/iris-model/src/source_pack.rs) · [包指针](../../shared/crates/iris-core/src/source_pack_storage.rs) · [适配器](../../shared/crates/iris-core/src/source_pack_adapter.rs) · [VOD 操作](../../shared/crates/iris-core/src/vod_ops.rs) · [TMDB 卡片](../../shared/crates/iris-source/src/tmdb.rs)

## 三种搜索和详情

以 `SearchMode = Tmdb | Bangumi | Sources`、`routeId`、`requestId`、`rawQuery`、`cursor` 描述一次用户意图。清理首尾空白得到用于提交的 `query`，保存原文供编辑、重试、切入口和无结果找片源。全半角、大小写、拼音及标点归一用于本地匹配。提交保留非拉丁文本及内部空白，由 URL/query builder 或 JSON 序列化器处理转义。空白停止请求、清空当前结果。共用当前搜索页的输入框和候选列表，各入口保留自身查询、列表滚动、焦点和分页游标。

| 入口 | 当前接点 | 实现与成功路径 |
| --- | --- | --- |
| 追剧 | 基线 `IrisCore::tmdb_*_json` 有首页和详情，分类走 `site_list("tmdb", ...)`。WIP `shared/crates/iris-core/src/tmdb_hub_ops.rs` 提供追剧首页和人物详情相应操作。 | `iris-source` 复用 `build_tmdb_request` 和 `tmdb_send_get_json`，增加按文本搜索，并由 Core/FFI/C ABI 提供分页接口 `search_tmdb(query,page,request_id)`。可用 `/search/multi` 过滤 `movie/tv`，按服务端原序去掉同 `(kind,id)` 重复项，保留真实 `page/total_pages`，单页只有人物也允许续页。类型分栏可走 `/search/movie` 和 `/search/tv`，各自分页。未配用户 Key 跳 TMDB 设置，成功后原路加载。作品点击 `tmdb_detail_json(kind,id)`，人物、季集、合集按有类型的详情入口导航，返回恢复原列表。 [TMDB 源](../../shared/crates/iris-source/src/tmdb.rs) · [Core](../../shared/crates/iris-core/src/tmdb_ops.rs) · [Android 详情](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisTmdbOps.kt) · [Windows 详情](../../apps/desktop/qml/components/detail/TmdbDetailPage.qml) |
| 追番 | 基线无 Bangumi 搜索。WIP `shared/crates/iris-source/src/bangumi.rs` 的 `fetch_bangumi_search`、WIP `shared/crates/iris-core/src/bangumi_ops.rs` 的 `bangumi_search_json` 和 `bangumi_subject_detail_json` 已贯通分页、详情和缓存。 | 接续 `POST /v0/search/subjects` 与 `GET /v0/subjects/{id}`，按动画限定、关键词、`offset/limit` 与服务端 `total` 翻页。去重使用资料键。Android 在 WIP `apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisHubOps.kt` 接 `searchBangumi`、`loadMoreBangumiSearch`、`openBangumiDetail`，详情复用 WIP `apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/MobileBangumiDetailScreen.kt` 和 WIP `apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvBangumiDetailScreen.kt`；Windows 在 WIP `apps/desktop/rust/src/hub_abi.rs` 与 `apps/desktop/cpp/CoreBridgeHub.cpp` 接 `iris_desktop_bangumi_search`、`searchBangumiAsync`、`loadBangumiSubjectDetailAsync`，详情到 WIP `apps/desktop/qml/components/detail/BangumiDetailPage.qml`。补明确的 `nsfw=false`、错误类别和取消世代。 [Bangumi 请求和 WIP 接点](../integrations/bangumi.md) |
| 通用片源 | Rust `search_active_sites_streaming_timed` 并发；Windows 已接流式 C ABI；Android `IrisSearchDetailOps.runSearch` 逐站 `searchSite` 并靠协程过滤旧状态。 | 将两端接到同一个按请求隔离的 Core 聚合入口。结果点开 `site_detail_rich`，保留 `MediaDetail.lines` 和结构化网盘提示，再由用户选路线、集数并调 `resolve_episode_rich`。详情为空、项 404、站点禁用、谱系不符应区分；保留返回结果与重新找片源入口。解析错误、网页解析、登录以及选文件按原结果模型进入对应 UI，授权成功重试同一有效操作一次，取消保留选择。 [Rust VOD](../../shared/crates/iris-core/src/vod_ops.rs) · [Android 搜索详情](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisSearchDetailOps.kt) · [Windows 详情](../../apps/desktop/qml/components/detail/TitleDetailPage.qml) |

两种资料搜索确认所有适用页返回空后，给「用原词找片源」动作。资料详情的「找片源」传显示片名及可信的资料键，原名作为可切换的搜索词。键作为本次路径的分类来源，不单凭标题相似度建立跨库关联；遇到用户选择另一部作品并显式换词时清掉关联。通用入口在源包缺失时保存 `PendingSourceSearch(rawQuery, routeId, origin?)`，Android 接 `IrisSourcePackOps.installOrUpdateSourcePack` 的成功状态，Windows 接 `SourcePackAndPanSection.qml` 的安装更新完成和已刷新站点快照。还在该路由且包已激活时消费一次并提交同一关键词。安装取消、失败、返回离开或编辑为新词时不自动启动旧意图。已装包且零合格站点提示启用可搜可播站点。 [Android 源包操作](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisSourcePackOps.kt) · [Windows 源包设置](../../apps/desktop/qml/components/SourcePackAndPanSection.qml)

```http
GET /3/search/movie?query=Whiplash&language=zh-CN&region=CN&include_adult=false&page=1
GET /3/search/tv?query=Dark&language=zh-CN&include_adult=false&page=1
POST /v0/search/subjects?limit=20&offset=0
Content-Type: application/json

{"keyword":"葬送のフリーレン","sort":"match","filter":{"type":[2],"nsfw":false}}
```

资料搜索按 `loading / ready / empty / partial / error / cancelled` 建模。HTTP 或解析错误不能映射为空页，已经成功的页继续显示，重试失败的游标。新词、清空、返回、切入口或切基址时取消旧请求，详情也校验 `routeId + typedKey + requestId`。启动核心请求前注册令牌，替换请求时同时取消旧令牌并丢弃迟到事件。`429` 尊重 `Retry-After`，暂时性网络错误做有上限的退避，参数、凭据和已下架错误等待用户处理。分页以服务端游标推进，禁止因本地过滤或去重后条数小于 `limit` 提前结束。 [TMDB 搜索细节](../integrations/tmdb.md) · [Bangumi 错误与状态](../integrations/bangumi.md)

## 片名联想索引

基线 `TvSearchScreen` 有输入栏、历史和热门卡片，`TvSearchKeyboardPane` 有遥控键盘。增设共享 Core 的 `suggest_titles(mode, prefix, limit, request_id)`。TV 在 150 ms 防抖后查询本地，手机和 Windows 可接同一 DTO。候选带资料键、中文显示名、原名、年份和命中标题。上下键保持按资料键选中的项，确认候选进入相应资料详情，在「通用片源」入口点候选可采用候选片名并提交找源。独立的「搜索原词」始终可提交，联想服务不参与实际搜索词变换。〔基线〕Android 当前的 `TvSearchHit.key`、部分推荐去重仍只用站点和条目 ID，切到完整键。 [TV 搜索](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvSearchScreen.kt) · [TV 键盘](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvSearchKeyboardPane.kt) · [桌面输入](../../apps/desktop/qml/components/search/SearchHeaderBar.qml)

| 数据源与起点 | 构建与增量 |
| --- | --- |
| Bangumi Archive 有全量快照 | 获取官方 `aux/latest.json`，以 `id/updated_at` 等字段认版本。下载临时 ZIP，检查大小、可用 SHA-256、条目路径、展开上限和必需字段。流读归档中的条目 JSON Lines 文件，仅取 `type=2` 且确认公开的条目。取 `name_cn/name/date`、用 wiki 解析器提取 `infobox` 的别名，`name_cn` 缺失时按原名可搜。范围未知或 `nsfw=true` 排除。以 subject ID 比较上期和本期的裁剪索引生成自有 upsert/delete，移出公开范围也生成删除。官方每周发全档，当前没有全库逐条增量。需在确认 Archive 使用和派生数据分发条款后才随应用发布全量或增量。 [Archive](https://github.com/bangumi/Archive) · [Wiki parser](https://github.com/bangumi/wiki-parser) · [已核对的归档字段](../integrations/bangumi.md#archive-与-tv-片名首字母) |
| Bangumi 冷启动 | 已获分发许可时内置小索引或后台从签名清单拉公开动画精简版，后台更新期间本地历史仍可用。暂无种子、离线或分发条件未落实时，用设备已有的已确认公开的作品缓存，联网从公开日历、推荐、详情和完整词搜索渐进补入。纯首字母对未缓存条目允许零候选，TV 扫码和原词仍能提交。 |
| TMDB 本机已有数据 | 从使用者自己的 `zh-CN` 首页、分类、搜索与详情累积实际返回的标题、原名、年份和类型；详情访问再按限流预算补 `alternative_titles` 的电影 `titles[]`、TV `results[]`，及 `translations[]` 中语言/地区与 `data.title/name`。区分 `zh-CN` 实际译名、返回的原名回退和地区性别名。未收到的中文名为空，别用 ID 或原名伪造中文译名。记录抓取批次、来源、可见范围与更新时间。 [电影别名](https://developer.themoviedb.org/reference/movie-alternative-titles) · [TV 别名](https://developer.themoviedb.org/reference/tv-series-alternative-titles) · [电影翻译](https://developer.themoviedb.org/reference/movie-translations) |
| TMDB 冷启动 | Daily ID Exports 是有效 ID 及少量字段清单，不能导出中文全称或完整别名。使用用户已配置的 Key，优先现有 `zh-CN` 推荐与发现首屏；打开搜索时可给少量已加载的热门候选。实际输入的非首字母原词通过显式提交查询联网补充，详情按需丰富。若持有可分发中文种子和授权，由构建端用授权的 ID 范围、有界预算的本地化 API 请求构建种子并记录覆盖率。没有此数据时，空本地库的长尾首字母无可保证的结果，无 Key 时继续允许找通用片源。不以用户 Key 后台扫描 ID 全库。 [TMDB Daily ID Exports](https://developer.themoviedb.org/docs/daily-id-exports) · [TMDB 使用条款](https://www.themoviedb.org/api-terms-of-use) · [当前资料接口](../integrations/tmdb.md) |

将索引放在独立的可重建 SQLite 数据库或不可变版本文件中。作品表主键 `(provider,kind,provider_id)`，词项表主键 `(provider,kind,provider_id,form,normalized)`，索引 `(provider,form,normalized COLLATE BINARY,kind,provider_id)`。类型包含 `title / alias / pinyin / initials`。按 Unicode NFKC、case fold 和统一标点生成检索键，原文保留；汉字用固定版本词组读音表生成无调全拼和首字母，支持有限个多音字扩展，保留繁简分支和日文、韩文等原文前缀。用二进制前缀范围查询（`lower <= normalized < nextPrefix`，无上界时只有下界），无需依赖默认 SQLite `NOCASE` 或 FTS 扩展。按标题全等、标题前缀、别名前缀、全拼前缀、首字母前缀排序，先限制各层扫描，再按资料键聚合取最佳命中，同等级用资料键稳定排序。追剧、追番只查对应资料库，通用入口可查两者并标明来源。

每天首次打开任一搜索入口触发单个后台版本检查，共用读取中的旧快照。同一次启动的数据提交不因索引刷新重置输入。发布清单建议带 `schemaVersion`、`normalizerVersion`、`provider`、`sourceVersion`、`full{url,bytes,sha256}` 与 `delta{from,to,url,bytes,sha256}`，客户端验证受信发布签名、大小、摘要及 schema，再将全量或增量应用到暂存版本。版本链中断、归一算法变化、校验失败则回退全量；下载失败保留旧快照，遵守退避后再试。通过 SQLite 事务写入新增、更新及删除词项并切换指针，读者支持正在使用的版本直到释放。Windows 上用新文件名和事务中的指针切换，避免覆盖被打开的 DB。TMDB 本机增量从成功响应队列切小批量事务，`404`/确认不可见可淘汰词项，临时失败保留旧词，按更新优先级和容量裁剪。许可、精简包体积、长尾覆盖率仍是发布前要实测的数据。

## TV 手机扫码输入

TV 连接页已能显示 `http://<局域网地址>:9978` 并生成 QR，Rust `iris-lan` 的 `build_router` 有媒体推送、遥控、备份同步和 DLNA 路由，Android 已提交 UniFFI 无搜索输入服务或事件。共享 LAN 层新增仅供输入的一组路由及临时 listener，复用现有 Axum 与绑定能力。该 listener 只挂手机输入表单和提交端点，避免给搜索输入入口附带投屏、同步等权限，也避开本机 9978 占用。Android TV 搜索会话开始扫码后以 UniFFI `start_search_input(routeId, mode)` 绑定当前 LAN 地址和临时端口，返回 `url,expiresAt`，监听 `SearchInputAccepted` 或提供可取消的挂起读取；Kotlin 交给当前搜索 reducer，使用 `TvQrEncoder` 展示返回 URL。接收端处理 `routeId/mode` 仍在原入口的事件，填入原文并统一提交一次。地址不可用时显示原因，遥控键盘与本机 IME 可继续使用。 [LAN 路由与监听](../../shared/crates/iris-lan/src/server.rs) · [LAN 事件](../../shared/crates/iris-lan/src/events.rs) · [TV 连接页](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvConnectScreen.kt) · [QR 编码](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvQrEncoder.kt) · [TV 页面入口](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/IrisTvRoot.kt)

```text
GET  http://192.168.1.25:49152/search-input#<随机会话令牌>
POST http://192.168.1.25:49152/api/search-input
Content-Type: application/json; charset=utf-8

{"token":"<随机会话令牌>","submissionId":"<随机请求 ID>","text":"葬送のフリーレン / 다크 / 雨季"}
```

手机页用浏览器原生 IME 和粘贴，UTF-8 全文进 textarea，显式点击发送。静态 HTML 含本地脚本，无对外资源和持久化，令牌放 URL fragment，由脚本放入请求体。会话用 CSPRNG 至少 128 位随机量，限时 3 分钟，绑定 TV 的搜索页和搜索模式，出页、切入口、网络切换、回收应用或重新开码时作废。POST 要求预期同源、JSON、限流及小请求体（例如 4 KiB、文本 256 个 Unicode 标量），拒绝非法 UTF-8、空白、嵌入 NUL 等不可传输控制字符，允许世界各语系和常规标点。避免反射输入或在日志中写文本/令牌。绑定可用的局域网接口，热更新或失效时关闭 listener。消费令牌和记下 `submissionId` 需串行，在 TV reducer 接受输入后才应答成功。相同请求 ID 在短期内重试回同一结果且不再提交，其他请求 ID 返回已消费。非法请求为 `400/413`、令牌无效 `403`、过期或页面退出 `410`，限流 `429`。若 TV 在入 reducer 前已离开，客户端收到会话失效；发送者可重新扫码。LAN 使用无共享密钥的本地 HTTP，输入页仅供片名，手机端不要求账号、安装应用或使用外网中继。对更换网段、访客隔离、IPv6 URL 方括号和实际手机浏览器访问另行验收。

## 流式聚合、取消和重试

基线 Rust 用 `JoinSet + Semaphore`，所有合格站点并发启动且硬上限 256，拿到 permit 后 30 秒包含适配器初始化与首站搜索，回调按 `join_next` 完成顺序，最终向量按初始站点下标返回。Android 的逐站协程有 `Job` 替换保护，Windows `CoreBridge::searchActiveSitesAsync` 有 `m_searchGen` 保护回调与最终回包。当前 Android/Windows 将失败站点放入会话失败集合，Windows 的 UI 排除集合与 Rust 实际发起的站点集合也可能不同。两端的 Kotlin/JS 已实现五档匹配，可用同一夹具锁住排序并迁到 Core。 [Rust 搜索](../../shared/crates/iris-core/src/vod_search.rs) · [Android 排序](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/SearchRankingUtils.kt) · [Windows 排序](../../apps/desktop/qml/pages/SearchRanking.js) · [Windows Qt 包装](../../apps/desktop/cpp/CoreBridgeVod.cpp) · [Windows C ABI](../../apps/desktop/rust/src/desktop_abi.rs)

两端迁到共享比较器时，按 Unicode 标量计算字符覆盖，用同一组夹具锁定现有中文口径和其他文字行为。

1. 提交时冻结 `requestId`、关键词、源包谱系、runtime/version 和站点集。筛 `enabled && searchable && 可播放能力`，参考现有能力排序用于调度。将同一 runtime 快照交给每个站点适配器，切包取消旧搜索，即使站点键相同也不混用。UI 列表初始显示 `Pending/Searching`。
2. 扩展流事件为 `SiteFinished(requestId, siteRef, arrivalSeq, status, elapsedMs, items, pageCount?)` 和 `SearchFinished(requestId, outcome)`。在 Rust 消费 `join_next` 时分配完成序号，非 elapsed 或列表原序。超时取消子令牌并发 `TimedOut`，轮候取消无耗时。同步记录终态，panic/adapter 初始化失败也生成该站终态。单站空、失败、超时或不支持保留其它结果。请求级取消只收口当前世代的状态。
3. 左栏将有相关命中站点置顶，其后是有条目仅不相关、待返回、无结果、失败/超时、取消。同类已返回按 `arrivalSeq`，待返回按调度列表原序。右栏每条记录以 `(titleTier,arrivalSeq,itemIndex)` 升序，即归一后完整相等、前缀、包含（或多词全中）、部分（词部分或至少两个字符且独特字符覆盖 ≥60%）、无关。保留原站内索引，站内页间去重按完整 `MediaKey` 取首次。同名跨站独立，结果重排保持焦点按稳定键。最终回包仅补缺或确认同一事件，保持流中已分配的序号。
4. UniFFI 新增异步操作与轻量回调/事件句柄，取代 Android 单站扇出。Windows C ABI 现有 `iris_desktop_search_active_sites_stream` 回调的 JSON 指针仅在本次调用有效，由 Qt 同步拷贝后异步发 signal，扩展 `requestId` 并在队列派发时再次校验。`SearchPage.qml` 在清空、换入口与退页立即触发 Core `cancel_search(request_id)` 并更新 UI 世代。避免旧请求的最终向量写回新词。取消令牌在入队前注册，即使新词无有效站点也会取消旧请求。
5. 站点级重试限同请求范围内的失败/超时站点，始终可重新发整次请求。站点成功重试用本次有结果的到达序号替换其先前失败状态，成功站点不被重排或清空。暂时性错误不永久剔除站点，可在同一次尝试内限速并识别 `429`，用户重新提交按当前有效配置重算。站点更多页独立延续该站点序号，保留已返回页，地址变更或用户中止取消子请求。

Android 入口在手机 `MobileSearchScreen`、TV `TvSearchScreen` 和对应 Root。Windows 的 `SearchPage.submitSearch`、`onSearchSiteUpdated`、`onSearchCompleted` 承接统一事件。用 Core 的 `search_history(keyword, updated_at_ms)` 存显式提交的关键词，Android 基线单站调用额外保存 `SETTING_SEARCH_HISTORY`。接统一入口时一次迁入旧词并去重，然后只用同一条查询历史接口；跨模式原词回退及缺包续查不重复插入。 [手机搜索](../../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/MobileSearchScreen.kt) · [TV 搜索](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvSearchScreen.kt) · [Windows 搜索页](../../apps/desktop/qml/pages/SearchPage.qml) · [搜索历史存储](../../shared/crates/iris-store/src/media.rs)

## 收藏与 SQLite 迁移

基线 `IrisStore::open` 在 WAL 与外键设置后调用 `run_migrations`，用 `schema_migrations(version, applied_at_ms)` 追踪 SQL。V1 含 `configs`、`site_overrides`、`favorites`、`watch_history`、`search_history` 和 `app_settings`。`favorites`、`watch_history` 都用三列 `MediaKey` 主键，`media.rs` 有 UPSERT、查询及单项删除。已有 Android TMDB 收藏与 Windows TMDB 详情收藏共用了 `favorites`，Android「我的」部分点击直接用 `siteKey/itemId` 进源详情，Windows 的收藏缓存 `favoriteLookupKey` 也丢了 `configId`。WIP 的 Bangumi 收藏同表。增加资料收藏表与 typed route 后，收藏入口不依赖片源是否已查到，两个收藏夹也能各自显示检索失败或下架的快照。片源收藏刷新详情并回到所选站点条目，站点失效时仍可移除或重新搜索。直播房间跟随模型和 IPTV 沿用各自契约。 [基线迁移](../../shared/crates/iris-store/src/migrations.rs) · [Store](../../shared/crates/iris-store/src/lib.rs) · [持久化 API](../../shared/crates/iris-core/src/store_ops.rs) · [Android 资料收藏](../../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/IrisMobileRoot.kt) · [TV 收藏](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvMineScreen.kt) · [Windows 收藏](../../apps/desktop/cpp/CoreBridgeUserAndSystem.cpp) · [Windows 片单](../../apps/desktop/qml/pages/LibraryPage.qml)

- 资料收藏新增 `set_catalog_favorite(ref, desired, snapshot)` 和 `list_catalog_favorites(provider, cursor, limit)`。点击按 `provider/kind/id` 回资料页，按资料来源分组。片源收藏保留 `favorites` 的主键和 `upsert/remove/is/list`，增加设定最终状态的接口，将全键和标题、封面、备注、站点及包显示名持久化。相同状态重试保持原收藏时间，重复插入可刷新展示快照。UI 用提交后的数据库状态更新两个收藏夹，远程详情错误和 UI 乐观状态在保存失败时恢复到已提交状态。
- 库升级追加 V3，先集成 WIP `shared/crates/iris-store/src/migrations.rs` 的 V2（直播相关表）。保持已发布 V1/V2 的定义与编号。旧 V1 会顺序应用 V2、V3，WIP V2 只执行 V3。把版本存在检查放到 `BEGIN IMMEDIATE` 事务内，再执行 DDL、校验并回填旧条目、写 `schema_migrations` 和提交。在备份或导入旧数据时走同一个解码器。运行期碰到 DB 锁使用 existing busy timeout，失败回滚整次操作，界面保留旧数据；下次打开能安全再试。禁用跨旧版写入，避免旧二进制忽略新表、产生无法识别的 `pack:` 行或绕过写入租约。发布回退使用升级前的一致性数据库快照（SQLite backup API 或关库后拷贝），应用升级前后均需验证包含 WAL 中写入的版本。
- 回填只识别完整的内置保留三元组。`(builtin-tmdb,tmdb,movie:<id>|tv:<id>)` 和 `(builtin-bangumi,bangumi,<id>)` 由 Rust 解析为规范正整数、类型明确、范围内的资料键。逐条以 `ON CONFLICT .. DO UPDATE ... WHERE excluded.added_at_ms > catalog_favorites.added_at_ms` 写新表，成功后在同一事务删除该条旧表记录；错误或旧格式未知留存，给兼容列表可见。旧 `source-pack` 收藏、记录和 override 不用活动包猜测归属；首次明确重绑定在单事务内移动选中的完整旧键，有目标行则按更新时间保留新记录并呈现冲突。保留旧导入配置行、站点覆盖和观看数据。回填新列的 V1 缺省范围为 `drama`，页内可按可信的资料来源逐步校正，旧缩略图只有站点和条目 ID，无法验证对应集与采样点时用封面。现有墙钟时间、集名和位置保留。
- 基线 `LocalBackupPayload` v1 含收藏、观看和搜索历史，无凭据，恢复时分多笔清除/批写。若继续支持本地备份，升级独立的备份 schema、读取 v1 并复用回填，v2 保留资料键、片源稳定键及新进度字段；省略租约、本机缩略图路径、订阅凭据或指纹密钥。跨安装恢复的未知源包引用先显示离线，由可信同谱系映射或用户操作重绑定。导入先校验、去重，合并、覆盖及历史失效一起提交。现有 `iris-lan` 同步数据模型需与本机两种收藏/历史的保留范围一致，普通扫码输入或局域网同步不包含这批本机作品收藏和观看记录。 [备份](../../shared/crates/iris-core/src/maintenance_ops.rs) · [现有 LAN 同步接点](../../shared/crates/iris-lan/src/server.rs)

下面是 V3 结构示例。迁移 runner 执行 DDL 并通过 Rust 完成回填和写版本号，可用 SQLite 临时库直接验证 DDL。

```sql
CREATE TABLE catalog_favorites (
    provider TEXT NOT NULL,
    kind TEXT NOT NULL,
    provider_id TEXT NOT NULL,
    title TEXT NOT NULL,
    poster_url TEXT,
    added_at_ms INTEGER NOT NULL,
    PRIMARY KEY (provider, kind, provider_id),
    CHECK ((provider = 'tmdb' AND kind IN ('movie','tv')) OR
           (provider = 'bangumi' AND kind = 'subject'))
);
CREATE INDEX idx_catalog_favorites_list
    ON catalog_favorites(provider, added_at_ms DESC, kind, provider_id);
CREATE TABLE vod_pack_identity (
    config_id TEXT NOT NULL PRIMARY KEY,
    pack_id TEXT NOT NULL,
    subscription_fingerprint BLOB NOT NULL,
    pack_name TEXT NOT NULL,
    UNIQUE (pack_id, subscription_fingerprint)
);
ALTER TABLE favorites ADD COLUMN site_name TEXT;
ALTER TABLE favorites ADD COLUMN pack_name TEXT;
ALTER TABLE watch_history ADD COLUMN site_name TEXT;
ALTER TABLE watch_history ADD COLUMN pack_name TEXT;
ALTER TABLE watch_history ADD COLUMN history_scope TEXT NOT NULL DEFAULT 'drama'
    CHECK (history_scope IN ('drama','anime'));
ALTER TABLE watch_history ADD COLUMN thumb_ref TEXT;
ALTER TABLE watch_history ADD COLUMN thumb_position_ms INTEGER;
ALTER TABLE watch_history ADD COLUMN checkpoint_id TEXT;
CREATE INDEX idx_watch_history_cursor
    ON watch_history(updated_at_ms DESC, config_id, site_key, item_id);
CREATE INDEX idx_watch_history_scope_cursor
    ON watch_history(history_scope, updated_at_ms DESC, config_id, site_key, item_id);
CREATE TABLE vod_history_writer (
    config_id TEXT NOT NULL,
    site_key TEXT NOT NULL,
    item_id TEXT NOT NULL,
    load_token TEXT NOT NULL,
    last_seq INTEGER NOT NULL DEFAULT -1,
    started INTEGER NOT NULL DEFAULT 0 CHECK (started IN (0,1)),
    PRIMARY KEY (config_id, site_key, item_id)
);
```

## 最近观看、全部历史与清理

用 `watch_history` 一行表达同一站点同一作品的最近实际播放集。最近观看按 `history_scope` 查 `limit` 条，全部历史以 `(updated_at_ms DESC, config_id ASC, site_key ASC, item_id ASC)` 做键集分页。后页条件为 `updated_at_ms < :ts OR (updated_at_ms = :ts AND (config_id,site_key,item_id) > (:config,:site,:item))`，客户端重新打开或变更通知后刷新第一页。条目移动可能与读分页重叠，按 `MediaKey` 去重并在重新加载时恢复可见锚点。分类可用可信 Bangumi 上下文或明确 anime 元数据，普通未知内容进 `drama`，已知分类的记录从后续无来源的一般进度写入保持原分类。跨站看同名作品各留独立行。源不可用时，仍展示站点名、标题、最近集名以及进度，用户可删除。重看从最新详情中确认线路和集，失败保留旧进度并让用户选集。最近和完整列表共用 commit 后的通知及查询。

当前 Android bootstrap 和更新只装近 50 条，`IrisWatchHistoryOps.deleteWatchHistoryItem` 取最多 100 条再清表写回，存在丢数据和半写。Rust `remove_watch_history(&MediaKey)` 已是精确 DELETE；应通过 UniFFI 暴露并用完整键，移除清表式删一条。Windows `RecordsPage` 查近 100 条，`HomePage` 查近 6 条，`iris_desktop_delete_watch_history` 会扫描所有历史并删除相同 `site_key + item_id` 的其它谱系记录。新增完整键 ABI 和 QML 事件并迁移页面调用，旧 ABI 若必须保留只允许匹配结果唯一才删。两个端的清空都显示二次确认，单删和清空只删所选/全部历史行及相应写入租约和图引用，重复删除幂等。清空是一次事务，提交后发布历史变更和刷新最近观看，数据库失败时图和界面保持原样。通过当前加载令牌注销防止已删除记录被周期刷新、关闭播放器或迟到截图重建，新的一次实际起播才允许创建。 [Android 观看操作](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisWatchHistoryOps.kt) · [Android 历史上限](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisViewModelHelpers.kt) · [Windows 单删 ABI](../../apps/desktop/rust/src/desktop_extra_abi.rs) · [Windows 历史](../../apps/desktop/qml/pages/RecordsPage.qml) · [Windows 首页](../../apps/desktop/qml/pages/HomePage.qml) · [Windows Store ABI](../../apps/desktop/rust/src/store_abi.rs)

## 播放确认、进度快照与连播

Android 的 `IrisPlaybackOps.launchResolvedPlayback` 解析成功就 upsert 初始记录，`IrisWatchHistoryOps.reportPlaybackProgress` 接时间没有传入请求 ID。Windows 的 `TitleDetailPage.qml` 也在打开播放器时写初始记录，`PlayerSessionLogic.saveWatchProgress` 根据当前 UI 元数据保存。两端可能用新一集候选状态覆盖旧一集进度。复用引擎回调与已有生命周期信号，删除预写入口，将成功提交集中到共享 Core 的小状态机。 [Android 播放](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisPlaybackOps.kt) · [手机播放宿主](../../apps/android/ui-mobile/src/main/kotlin/app/irisoptic/uimobile/MobilePlayerControllerHost.kt) · [TV 播放宿主](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvTestPlayerScreen.kt) · [Windows 预写入口](../../apps/desktop/qml/components/detail/TitleDetailPage.qml) · [Windows 播放会话](../../apps/desktop/qml/components/player/PlayerSessionLogic.qml)

| 事件 | 世界状态与入库顺序 |
| --- | --- |
| 选择集、线路或自动下一集 | 旧流仍确认可播时，先采样并刷旧进度。创建新的加载尝试，冻结全键、线路、集、密钥无关的元数据、类型来源和新 `loadToken`，更新 `vod_history_writer` 租约。解析、鉴权、缓冲和 seek 初始化只改内存的候选。 `watch_history` 行保留上次成功快照。 |
| 可确认的当前媒体开始呈现 | 使用携带加载令牌、active media/playlist ID 和输出身份的播放事件。Media3 用带 `EventTime` 的渲染事件与媒体项校验。现有 Android `STATE_READY` 或 mpv `FILE_LOADED/VIDEO_RECONFIG` 能提前置位 `hasRenderedFirstFrame`，不可直接作为确认。Android mpv 补宿主的实际呈现确认；Windows 在 `MpvRenderer` 结合 `MPV_RENDER_UPDATE_FRAME`、当前 load/playlist identity、成功渲染及帧交付确认，原生 HDR 路径接同一语义。收到来自实际当前源、受支持的接收端状态也可确认投屏。某路径无法报告可靠确认时先保留旧记录。 [Media3](../../apps/android/player/src/main/kotlin/app/irisoptic/player/exo/ExoPlayerEngine.kt) · [Android mpv](../../apps/android/player/src/main/kotlin/app/irisoptic/player/mpv/MpvPlayerEngine.kt) · [Windows 播放事件](../../apps/desktop/cpp/MpvVideoItem.cpp) · [Windows 渲染](../../apps/desktop/cpp/MpvRenderer.cpp) |
| 确认并写入成功 | 在同一 Store 事务检查当前租约的 `loadToken` 和事件 `seq`，将 `started=1` 和 `last_seq`、线路、集名、确认的 `position_ms`、`duration_ms`、`checkpoint_id`、时间及缩略图指针一起提交。确认需在续播定位完成或取得该流的实际可确认位置后，避免开头的暂时 `0` 覆盖正常进度。新集从实际位置记录，旧集/旧线路画面引用同时清掉。缺时长用空，位置限定在可知时长范围。 |
| 已确认流周期、暂停、停止、成功定位或自然结束 | 后续 `save_progress(fullKey,loadToken,seq,position,duration)` 只接受 `started=1` 且更大 `seq`，旧回调为幂等 no-op。建议保留目前按时间和位置差节流，暂停、离开、真正 EOF 前做有界 flush。主动回拖允许位置降低，单调的是事件序号。接收端状态不精确时保留最后一次已确认位置；隐身、电视、直播、本地临时直链无可靠站点身份时不创建这类记录。 |
| 候选解析/权限/播放失败，或加载取消 | 用旧已提交快照恢复卡片与续播入口。租约只在 token 匹配时失效，已保存的线路、集数、进度和截图不需要补写。已确认流中断时保留最近成功提交的快照。重试或明确回到旧线路发新的令牌，按最近确认位置解析。失败前无法定位的目标设为选集或显示从头播放的实际状态。 |

Core 接口可做 `begin_vod_attempt(ref,target) -> loadToken`、`commit_vod_started(event)`、`save_vod_checkpoint(event)`、`cancel_vod_attempt(loadToken)` 和全键 `delete/clear`。Rust 内在事务中用精确键和 token 对 `vod_history_writer` 执行 `UPDATE ... WHERE load_token=? AND last_seq<?`，普通 progress 附加 `started=1` 条件。受影响行数为 `1` 时才执行 `watch_history` UPSERT。首次成功事件重复到达时因 `last_seq` 和开始状态被短路。DB 写失败回滚事件的租约进度，允许重试同一事件，若期间输入换集或记录已删除，旧事件按 no-op 处理。刷新 UI 和缓存只在 commit 成功后。单删/清空与 checkpoint 用同一连接互斥和事务边界，SQLite 保证进程退出时保存旧快照或完整新快照。若相同 `MediaKey` 的下一次加载后又取消，只注销该候选租约，播放旧流仍需登记新的当前输出令牌才能继续保存。

### 继续观看卡片图像回退

Android `IrisHistoryThumbStore` 与 Windows `HistoryThumbStore` 已有帧捕获和命名缓存，基线键都基于 `siteKey|itemId`，未关联集数、保存位置和已确认媒体。改用由完整媒体键、线路、集、`checkpointId` 的带长度编码元组派生的文件名或安全随机 ID，持久化 `thumb_ref` 与 `thumb_position_ms`。在出图时绑定当前帧采样位置，绑定该次已确认 checkpoint。异步截图先写私有目录临时文件并完成校验，发布为新文件名，再用 SQL 条件更新行 `checkpoint_id = ? AND line_key = ? AND episode_key = ?` 且租约仍生效，图晚到则清理孤儿文件。事务失败或进程退出可在启动时清掉无 DB 引用的旧临时文件。删除/清空先提交 DB 和租约变更，再删已无引用的文件。拒绝从备份或网络来的路径跨出该目录。最近和全部历史按「同集同保存快照的可用帧 → 源封面 → 占位图」取图，解码失败、截图未出、黑帧、位置已更新或文件丢失都执行后备顺序。保存进度可先提交并清空旧指针，随后按同 checkpoint CAS 绑定图，画面缺失不会妨碍续播。 [Android 截图缓存](../../apps/android/designsystem/src/main/kotlin/app/irisoptic/designsystem/IrisHistoryThumbStore.kt) · [Android 帧捕获](../../apps/android/player/src/main/kotlin/app/irisoptic/player/engine/PlayerFrameCapture.kt) · [Windows 截图缓存](../../apps/desktop/cpp/HistoryThumbStore.cpp)

### 自动连播与手动换线

基线手机 `rememberMobilePlayerSession` 和 TV `TvPlayerKeyHandler` 已按 ENDED 调下一集，Windows `PlayerSessionLogic.handleStateTextChanged` 能按 `desktop_auto_play_next`（兼容 `desktop_auto_next_episode`）判断，另有片尾跳过自动化。增设共享的本机 `app_settings['vod_auto_next_enabled']`，仅未设置时默认开启，Windows 首次读取迁移已有布尔偏好，显式关闭跨作品和重启保留。Android 两端在点播播放器设置接同一偏好，加载或显示开关失败时保留上次确认值。Windows 增量接同一键并将「片尾跳过」与自然结束的连播触发隔开，手动下一集和指定片尾跳转用各自的入口。

收到符合当前令牌的自然 EOF，先持久化当前集已确认的片尾快照，同一 EOF 令牌消费一次。开启且当前线路有下一集时，用当前线路的下一条 `EpisodeItem` 发新候选，待其真正起播才替换旧行。关闭、末集、播放器错误、用户停止和被换入的新媒体的旧 EOF 均停留当前记录。失败时留在原集，展示重试或选集；同一次 EOF 不循环重试。手动切换目标线路先确认同一集映射和可定位性，留原位置并等新输出/seek 确认才提交线路。目标不支持定位时允许用户从头或取消，实际从头已确认后才写零进度。连播、换线、手动选集和投屏控制共用相同令牌。 [Android 下一集路径](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisPlaybackOps.kt) · [TV ENDED](../../apps/android/ui-tv/src/main/kotlin/app/irisoptic/uitv/TvPlayerKeyHandler.kt) · [Windows EOF 与偏好](../../apps/desktop/qml/components/player/PlayerSessionLogic.qml)

## 验收数据和步骤

用 `FakeIrisCore`、替换 `HttpFetcher`、本地 LAN HTTP 监听及可注入播放器事件的假引擎验收，不需要真实平台账号。下表的 ID 和中文片名用作脱网夹具。

| 用例 | 输入与操作 | 必须断言 |
| --- | --- | --- |
| 资料键冲突与入详情 | TMDB `movie:42`、`tv:42`、Bangumi `subject:42`、两个 pack UUID 的相同 `site_key=zz / item_id=42`，另加 `(site_key=a\|b,item_id=c)` 与 `(site_key=a,item_id=b\|c)` | 收藏五个主要条目，TMDB/Bangumi 各开正确 provider 的详情，片源根据谱系打开对应站点。相同标题和同号 ID 独立显示，分隔符样例在桥接缓存键、列表键和相册文件身份上互不覆盖。包 A 更新，原键仍可读。安装同 `packId` 的包 B 后，旧 A 收藏呈「当前源不可用」，不会打开 B 的同号条目。 |
| 联想和冷启动 | `星空旅行` 中文、`星旅` 别名、`Star Journey` 原名、`xklx` 和全角字母输入；另一条 `重庆间奏曲` 测词组读音；纯日文 `葬送のフリーレン`；TMDB 日导出一条只有 `id=42` | 基于 Bangumi/TMDB 已有标题，候选按精确、前缀及首字母返回，同一作品只一项。冷启动时裸 TMDB ID 不产生中文候选。补入 TMDB 本地化详情后返回新候选，验证码式的首字母不误改成请求参数。模拟丢弃 Archive 一条公开标题、损坏增量、重启，断言删除、旧版保留、可回退全量，更新中仍可继续查旧快照。 |
| QR 任意语种 | 手机端分别粘贴 `葬送のフリーレン`、`다크`、`Été 🌧`、`الحلم`，TV 当前入口依次为追番、追剧和片源。短剧 `雨季之后：微短剧` 只存在于一个源站 | UI 收到原 Unicode 字符、搜索仅一次、发到扫码会话所属入口；短剧无联想时仍通过通用入口搜到。重复提交 ID 成功返回原结果，新的 ID 拒绝。过期、刷新码、TV 后退、切换入口、超长、错 origin/token、双手机同时提交均不能写入旧入口，手动输入依旧可用。 |
| 三种搜索和缺包续查 | 对 TMDB 注入只有人物的第 1 页，第 2 页返回 `movie:42,tv:42`；Bangumi 第 1 页空、第 2 页重试失败夹具各用独立查询；两种资料真实空结果后用原词 `雨季之后：微短剧` 找源。注入 Key 缺失和源包未装各一次 | TMDB 页 1 仍可前进且类型不混；Bangumi 区分空、失败、取消并保持第二页游标，`filter.type=[2]`、`nsfw=false`。切资料后慢响应不串页。源包安装完成只重放一次原词，离开页面或改输入时旧词不启动。点片源进详情，断言解析只在选择正确线路与集后触发。 |
| 流式排序和重试 | 词 `星空旅行`，mock 站 A 5 ms 返回 `[极地日记, 星空旅行第二季]`、B 15 ms 返回 `[重看星空旅行特辑, 星空旅行（2024）, 星空之旅]`、C 10 ms 返回仅 `[雨夜日记]`、D 超时、E 空、F 禁用、G `searchable=false`、H 明示不可播。另让 A 第 2 页重复条目 | A 先展示，C 先于 B 完成仍排在有命中的 A、B 之后；右栏顺序为 `星空旅行（2024） → 星空旅行第二季 → 重看星空旅行特辑 → 星空之旅 → 极地日记 → 雨夜日记`。F/G/H 请求数为 0。失败重试只打 D 并保留 A/B/C/E，旧请求回调、超时和最终数组不能重排新请求。去重只影响同全键的重复项，聚合焦点留在被选的完整键。 |
| 迁移与兼容 | 临时库用 V1 DDL 插入 120 条历史、三类资料收藏、两条不同 `config_id` 的同站点同条目、一个不明 `source-pack` 记录与一项站点 override；另从含直播 V2 的库启动。迁移在回填和版本登记之间抛错，然后重开 | 原库与 schema 版本保持一致，无半迁移。重试完成后 V1→V2→V3 与 V2→V3 均保留 VOD、配置和应有的直播数据；已知资料行恰迁一次，未识别记录可见，旧来源不误绑定当前包。以 SQLite `PRAGMA integrity_check`、`PRAGMA foreign_key_check`、两次重开及旧备份导入核对。 |
| 记录、截图与切集 | 先确认 A/线路 1/第 3 集在 120000 ms，B 的同一站点条目另有历史。让 A 自动连播第 4 集在首帧前失败，重试成功时用实际位置 1000 ms。再切同集可定位线路、另做一次失败换线，最后回拖到 500 ms | 第 4 集在首帧确认前不覆盖第 3 集。失败换线保留旧线路和快照，成功换线保持相同集与实测定位。旧请求定时器、迟到的首帧与截图不改新集/新线。回拖后接受更小位置。最近和全部历史的集/进度一致，失图按封面/占位图降级。关闭连播重启仍关闭，重复 EOF 只解析一次，末集没有新写入，播放器错误、取消、用户停止和投屏无确认时保留已确认数据。 |
| 删除/清空与并发 | 历史中有超过 100 条，包括两个谱系同站同 ID，在删除时注入旧 token 的 checkpoint 队列和截图；点取消清空后再确认清空，故障注入磁盘写失败 | 单删独立一键，历史总数少 1，未误删其它谱系、收藏或分页外数据。清空取消后数据库和 UI 均不改，确认后两视图都清空，收藏仍可打开。旧 token 不能复活历史，重新起播可新建。写失败时两个视图、缩略图引用和 DB 均保持上次提交状态，重试成功后共同刷新。 |

### 现有测试与验证命令

| 命令或夹具 | 覆盖与实测 |
| --- | --- |
| `cargo test --offline -p iris-store --lib` | 本轮在 `5f9f602` 的开发工作树运行，**9 passed, 0 failed**。包括 `idempotent_migrations_and_wal_reopen`、`favorites_crud_ordering_and_clear`、`watch_history_isolation_and_resume_update`、`search_history_dedup_ordering_and_clear` 和事务批写测试。 [Store 测试](../../shared/crates/iris-store/src/tests.rs) · [批写测试](../../shared/crates/iris-store/src/media.rs) |
| `cargo test --offline -p iris-core streaming_search_does_not_block_fast_site_behind_slow_adapter_init` | 既有 fake fetcher 检查慢适配器初始化不挡快速站、站点超时和实时返回。 [Core VOD 测试](../../shared/crates/iris-core/src/vod_ops_tests.rs) |
| `cargo test --offline -p iris-desktop-bridge desktop_abi_streaming_search_callbacks_history_and_site_descriptor_fields` 与 `cargo test --offline -p iris-desktop-bridge extra_abi_configs_meta_settings_skip_backup_and_history_delete` | 现有 C ABI 测试覆盖站点回调、描述字段、搜索历史和基线单删。另可用 `cargo test --offline -p iris-desktop-bridge clear_watch_history_leaves_list_empty` 检查基线清空。扩展夹具到双谱系与大于 100 条历史后才覆盖本文清理契约。 [流回调测试](../../apps/desktop/rust/src/desktop_abi.rs) · [单删测试](../../apps/desktop/rust/src/desktop_extra_abi_tests.rs) · [清空测试](../../apps/desktop/rust/src/store_abi.rs) |
| Android 在 `apps/android` 运行 `./gradlew :feature-state:testDebugUnitTest --offline --tests '*SearchRankingUtilsTest' --tests '*IrisSearchDetailViewModelTest'` | `SearchRankingUtilsTest` 有五档与到达顺序，`IrisSearchDetailViewModelTest` 有快站先于慢站、历史跨重启、详情探测和进度/隐身/续播/删除测试；旧用例中的时间点和假的删除接口需迁到新的提交契约。 [排序测试](../../apps/android/feature-state/src/test/kotlin/app/irisoptic/featurestate/SearchRankingUtilsTest.kt) · [ViewModel 测试](../../apps/android/feature-state/src/test/kotlin/app/irisoptic/featurestate/IrisSearchDetailViewModelTest.kt) |
| `cargo test --offline -p iris-lan server_remote_html_push_and_remote_control_events` | 既有本地 HTTP 夹具覆盖服务、推送与遥控，可沿用 `send_http` 测扫码新路由和回执。 [LAN 测试](../../shared/crates/iris-lan/src/tests.rs) |
| 在 WIP 工作树运行 `cargo test --offline -p iris-core bangumi_hub_search_and_entities_work_and_cache` | WIP `shared/crates/iris-core/src/bangumi_ops_tests.rs` 核对分页搜索 JSON、`bgm:424883` 卡片及详情缓存；WIP `apps/android/feature-state/src/test/kotlin/app/irisoptic/featurestate/IrisSharedStateUpgradeTest.kt` 的 `bangumiPaginationRetriesFailuresAndDeduplicatesAcrossPages` 检查追加失败重试和按 ID 去重。 |

可在仓库根目录复现 Windows 五档排序的本地脚本检查。

```sh
node -e 'const fs = require("node:fs"), vm = require("node:vm"), assert = require("node:assert/strict");
const ctx = vm.createContext({});
vm.runInContext(fs.readFileSync("apps/desktop/qml/pages/SearchRanking.js", "utf8").replace(/^\.pragma[^\n]*\n/gm, ""), ctx);
const query = "星空旅行";
const titles = ["星空旅行（2024）", "星空旅行第二季", "重看星空旅行特辑", "星空之旅", "极地日记"];
const tiers = titles.map(title => ctx.titleRelevanceTier(title, query));
assert.deepEqual(tiers, [0, 1, 2, 3, 4]);
const items = [
  { title: "极地日记", arrivalSeq: 1, itemIndex: 0 },
  { title: "星空旅行第二季", arrivalSeq: 1, itemIndex: 1 },
  { title: "雨夜日记", arrivalSeq: 2, itemIndex: 0 },
  { title: "重看星空旅行特辑", arrivalSeq: 3, itemIndex: 0 },
  { title: "星空旅行（2024）", arrivalSeq: 3, itemIndex: 1 },
  { title: "星空之旅", arrivalSeq: 3, itemIndex: 2 }
];
assert.deepEqual(Array.from(ctx.sortSearchResults(items, query), item => item.title), [...titles, "雨夜日记"]);
const queue = [
  { key: "a", status: "results", count: 2, hasRelevantMatch: true, arrivalSeq: 1 },
  { key: "c", status: "results", count: 1, hasRelevantMatch: false, arrivalSeq: 2 },
  { key: "b", status: "results", count: 3, hasRelevantMatch: true, arrivalSeq: 3 }
];
assert.deepEqual(Array.from(ctx.sortSiteQueue(queue), site => site.key), ["a", "b", "c"]);
console.log("QML JS ranking tiers:", tiers.join(","), "aggregate and queue order passed");'
```

本轮用 `sqlite3 -batch -bail :memory:` 将基线 V1 与 WIP V2 的 SQL 分别作为起点，保存一条旧 `source-pack` 进度后执行本文 V3 DDL，两个起点均得到 `source-pack|drama|e3|120000`，`PRAGMA integrity_check` 为 `ok`，`PRAGMA foreign_key_check` 无记录。另在 V2 上执行 V3 DDL 后回滚，资料收藏表数量为 0，旧历史仍有 1 条。这覆盖了 DDL 兼容与事务回滚，Rust 回填、仓内新迁移及播放状态机仍待实现。上方 Windows 排序命令实测五档和两种排序通过，文档的相对链接目标均可解析。

表中其余测试为可复现的已有夹具与今后验收入口。资料 API 实际覆盖、Archive/TMDB 种子许可与包体积、手机到 TV 对传、两个端的实际渲染确认和完整 UI 流程仍待验收。
