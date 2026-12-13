# Bangumi 接入手册

追番默认打开今天的放送日历，可切换星期、浏览推荐与分类、按片名搜索。作品详情可进入分集、角色、配音人员、职员和关联作品。Bangumi 提供资料和放送安排。找片源把片名交给现有多站搜索，资源、线路和实际更新进度由源包返回。作品收藏保存在本机，按资料源、作品类型和 ID 打开原资料页。手机和 TV 共用 Android 状态层，桌面通过 Rust C ABI 和 Qt 桥调用同一套共享逻辑。[产品行为](../product-behavior.md)

本手册使用官方发布的 OpenAPI `2026-07-24`。本地规范副本与官方 `dist.json` 解析后的全部 47 个路径及内容一致。下文的 JSON 响应片段是缩略示例。仓内已有 Bangumi 自动测试夹具位于尚未合并的主工作树，已读断言，未重跑。当前提交没有独立的 Bangumi 在线实测报告。[官方 API 文档](https://bangumi.github.io/api/) · [官方 OpenAPI JSON](https://bangumi.github.io/api/dist.json)

## 主机、认证与版权

- 公共资料从 `https://api.bgm.tv` 请求，默认图片来自响应中给出的 CDN URL，官方旧版示例使用 `https://lain.bgm.tv`。`https://bgm.tv/subject/<id>`、`/character/<id>`、`/person/<id>`、`/ep/<id>` 是网站跳转目标。设置保存独立的 API 与图片基址，两者均留空可使用官方服务。代理基址可带路径前缀，拼接前去尾斜杠，后接 `/calendar` 或 `/v0/...`。HTTP 正向代理属于传输层配置，API 加速基址属于目标主机配置。[官方 OpenAPI](https://bangumi.github.io/api/dist.json)
- 非浏览器请求统一发带开发者 ID、应用名、分发版本及项目主页的 `User-Agent`。例如 `liaoyiheng/Irisoptic/0.1.0 (https://github.com/liaoyiheng/Irisoptic)`，版本用实际构建值。官方说明通用库默认 UA 和含混的 Bangumi UA 可能被禁用。GET 发 `Accept: application/json`，搜索 POST 再发 `Content-Type: application/json`。由代理转发时保留方法、路径、查询、请求体和真实应用 UA。[官方 User-Agent 说明](https://github.com/bangumi/api/blob/master/docs-raw/user%20agent.md)
- 公开链路默认匿名。规范以 `OptionalHTTPBearer` 标记部分 v0 读接口，认证头形式为 `Authorization: Bearer <token>`。用户主动授权场景另行接入，`GET /v0/me` 需 Bearer，可用于确认会话，有效用户响应含邮箱等个人字段。公开追番不依赖该调用。Token 仅发送给官方 API 或用户明确选择并信任的 API 代理。图片请求及跨源跳转使用独立的无凭据请求。缓存、普通设置导出、日志和错误文本不包含 Token。[官方 OpenAPI 的 securitySchemes](https://bangumi.github.io/api/dist.json)
- 界面保留 Bangumi 来源及可点回原条目的链接，展示所需的资料与封面，尊重原图、简介和维基内容的权利。已核对的 API 和 Archive 文档没有给出覆盖所有这些素材的统一再分发许可。随安装包分发索引、镜像公开发布或长期托管图片前，应确认所涉资料的许可、署名及撤回方式。社区项目 `bangumi-data` 单独声明其**仓库数据**按 CC BY 4.0 发布并要求标注来源。它是动画及放送、资讯站集合，授权和覆盖范围限于该项目声明。[官方 API 仓库](https://github.com/bangumi/api) · [官方 Archive](https://github.com/bangumi/Archive) · [社区 bangumi-data 许可](https://github.com/bangumi-data/bangumi-data#license)

设置保存前解析并校验基址，允许 HTTPS，拒绝带用户名、密码、查询或片段的 URL。按需分别测试日历 JSON、一个 v0 公开作品详情及一张图片。当前未合并的 `test_bangumi_connection` 只请求 `GET /calendar`，返回 `{ "ok": true, "latency_ms": 123, "message": "…" }`，毫秒是日历请求往返与解码耗时。`ok=true` 对应日历响应解码成功，v0、Token 和图片连通性需要各自验证。设置变更后取消旧查询、递增配置世代、清空旧主机缓存并重载当前页。WIP `shared/crates/iris-core/src/bangumi_ops.rs` 的 `test_bangumi_connection_json` 调用 `shared/crates/iris-source/src/bangumi.rs` 的 `test_bangumi_connection`。

## 端点与版本

接口路径以所配置的 API 基址为前缀。表中「可选」对应 OpenAPI 的 `OptionalHTTPBearer`，「未声明」表示该操作未列安全方案。这里用匿名访问公开数据。`{sid}`、`{eid}`、`{cid}`、`{pid}`、`{iid}` 分别为作品、章节、角色、人员和目录的正整数 ID。关系子路由返回数组，没有分页参数。官方端点与 WIP 调用覆盖见表。[官方 OpenAPI JSON](https://bangumi.github.io/api/dist.json)

| 版本及方法 | 端点和请求 | 成功响应 | Bearer / 未合并调用 |
|---|---|---|---|
| 旧版 GET | `/calendar`，无分页或星期参数 | `200`，`[{weekday,items: Legacy_SubjectSmall[]}]` | 未声明 / `fetch_bangumi_calendar`、`fetch_bangumi_hub_feed`、连接测试 |
| v0 GET | `/v0/subjects?type=2`，可加 `cat`、`year`、`month`、`sort`、分页 | `200`，`Paged_Subject` | 可选 / 待接浏览 |
| v0 POST | `/v0/search/subjects?limit=20&offset=0`，JSON `keyword`、`sort?`、`filter?` | `200`，`Paged_Subject` | 未声明 / `fetch_bangumi_search`、推荐聚合 |
| v0 POST | `/v0/search/characters`、`/v0/search/persons`，`limit`/`offset` 在 URL，JSON `keyword`，分别支持 `filter.nsfw` 或 `filter.career[]` | `200`，分别 `Paged_Character`、`Paged_Person` | 未声明 / 待接，作品详情内的实体跳转已有 |
| v0 GET | `/v0/subjects/{sid}` | `200`，`Subject` | 可选 / `fetch_bangumi_subject_detail` 主请求 |
| v0 GET | `/v0/episodes?subject_id={sid}`，`type` 可选，`limit` 默认 100、最多 200，`offset` 默认 0 | `200`，`Paged_Episode` | 可选 / 作品详情只取首批 200 条 |
| v0 GET | `/v0/episodes/{eid}` | `200`，`EpisodeDetail`，含 `subject_id` | 可选 / 待接章节详情 |
| v0 GET | `/v0/subjects/{sid}/characters` | `200`，`RelatedCharacter[]`，每项含 `actors` | 可选 / 作品详情的角色和配音 |
| v0 GET | `/v0/subjects/{sid}/persons` | `200`，`RelatedPerson[]` | 可选 / 作品详情的职员 |
| v0 GET | `/v0/subjects/{sid}/subjects` | `200`，`SubjectRelation[]` | 可选 / 作品详情的关联作品 |
| v0 GET | `/v0/characters/{cid}`、`/v0/persons/{pid}` | `200`，分别 `Character`、`PersonDetail` | 未声明 / `fetch_bangumi_character`、`fetch_bangumi_person` 主请求 |
| v0 GET | `/v0/characters/{cid}/subjects`、`/v0/persons/{pid}/subjects` | `200`，`RelatedSubject[]`，各项的 `id` 是作品 ID | 未声明 / 实体详情的关联作品或履历 |
| v0 GET | `/v0/characters/{cid}/persons` | `200`，`CharacterPerson[]`，各项的 `id` 是人员 ID | 未声明 / 角色详情配音人员及对应作品 |
| v0 GET | `/v0/persons/{pid}/characters` | `200`，`PersonCharacter[]`，各项的 `id` 是角色 ID | 未声明 / 人员详情配音角色及对应作品 |
| v0 GET | `/v0/subjects/{sid}/image?type=medium`、`/v0/characters/{cid}/image?type=medium`、`/v0/persons/{pid}/image?type=medium` | `302 Location`。共有 `small/grid/large/medium`，作品另有 `common` | 可选 / WIP 直接用资料中的图片 URL |
| v0 GET | `/v0/indices/{iid}`、`/v0/indices/{iid}/subjects?type=2&limit=20&offset=0` | `200`，目录资料与 `Paged_IndexSubject`；后者含目录作者附注 `comment` 和 `added_at` | 可选 / 已知目录 ID 时可单独接入 |
| v0 GET | `/v0/revisions/subjects?subject_id={sid}` 及 `/v0/revisions/subjects/{revision_id}` | `200`，作品的分页修订记录及单版本资料；角色、人员、章节亦有对应路由 | 未声明 / 未接，适合已知实体的修订查看 |

官方旧版 Wiki 另记载 `GET /subject/:id?responseGroup=large` 和 `GET /search/subject/:keywords?type=2&start=0&max_results=20`。旧搜索关键词在 URL 路径里编码，`max_results` 上限 20，旧详情 `large` 的 `eps` 可为章节数组，旧章节 `status` 有 `Air`、`Today`、`NA`。Irisoptic 的只读链路采用 `/calendar` 及上表 v0，其章节状态用 v0 日期与可用资料推断，禁止混用两版的字段和分页参数。[旧版条目契约](https://github.com/bangumi/api/wiki/Subject-API) · [旧版搜索契约](https://github.com/bangumi/api/wiki/Search-API)

## 字段字典

示例 ID 仅用于说明。空串、字段省略及文档明确允许的 `null` 需分别容忍。把无资料投影成可空字段，保留数组的空结果，结构错误返回解析失败。ID 为独立命名空间内的正整数，跨桥至少保留 64 位精度。列表以条目 ID 去重，角色和人员路由持有 `{kind,id}`，数字相同的角色、人员、章节和作品可以同时存在。

| 来源 | 字段与例值 | 类型、单位及映射 |
|---|---|---|
| `/calendar` | `weekday: {"id":1,"cn":"星期一","en":"Mon","ja":"月曜日"}`，`items: []` | 星期整数 `1` 周一至 `7` 周日，`items` 是该星期的旧版作品数组。按 `weekday.id` 组织周视图，空日补 `[]`，同一天按作品 ID 去重，同一作品可以保留在多个放送日 |
| 旧版作品与 v0 `Subject` | `id: 101`，`type: 2`，`name: "原題"`，`name_cn: "示例动画"`，`summary: "简介"` | `type` 整数 `1` 书籍、`2` 动画、`3` 音乐、`4` 游戏、`6` 三次元。显示名取非空 `name_cn`，回退 `name`；原名始终保留供匹配。旧版另有网站 `url`；v0 用 `id` 构造网站地址 |
| 旧版作品与 v0 `Subject` | 旧 `air_date: "2026-10-05"`、`air_weekday: 1`；v0 `date: "2026-10-05"`、`platform: "TV"` | v0 `date` 可省略，规范格式为 `YYYY-MM-DD`，旧 `air_date` 是首播日期。`platform` 为文本，v0 分类查询 `cat` 为整数。日历分组用外层 `weekday.id`，日期和周几都是资料口径。空值或信息不足只展示已知精度，保留未知日期 |
| 旧版作品与 v0 `Subject` | 旧 `rank: 573`；v0 `rating: {"rank":573,"score":7.6,"total":2289,"count":{"8":885}}` | 旧版排名在顶层，v0 在 `rating.rank`。`score` 为小数，评分桶 `"1"` 至 `"10"` 的值和 `total` 都是人数。无排名或零票应保留未知状态。排名数字越小越靠前 |
| 旧版作品与 v0 `Subject` | `collection: {"wish":20,"collect":80,"doing":10,"on_hold":2,"dropped":1}` | 各状态的社区人数，分别是想看、看过、在看、搁置、抛弃。用于资料显示和本地热度，应用收藏另记 |
| 旧版作品与 v0 `Subject` | 旧 `eps: 12`、`eps_count: 14`；v0 `eps: 12`、`total_episodes: 14` | 旧版两个字段均描述为话数。v0 `eps` 是从 wiki 解析的整数，`total_episodes` 是数据库章节计数，可能含 SP、PV 等，`volumes` 是书籍册数。按已解析的正篇分页单独计算已放送估计，避免把条目总话数或数据库计数显示为「更新至」 |
| v0 `Subject` | `tags: [{"name":"科幻","count":12,"total_count":300}]`，`meta_tags: ["原创"]` | `count` 为本条目使用该标签的用户数，`total_count` 为全库同标签使用次数；`meta_tags` 是维基公共标签字符串，保留各自来源 |
| v0 `Subject`、`Character`、`PersonDetail` | `infobox: [{"key":"别名","value":[{"v":"别称"},{"k":"英文名","v":"Alias"}]}]` | 作品 `WikiV0` 的 `value` 可为字符串或 `[{k?,v}]`。角色/人员资料声明解析失败可返回 `null`，姓名可从 `简体中文名`、`中文名` 补充。展示可格式化，索引应保留每个别名及原始键 |
| v0 状态字段 | `nsfw: false`、`locked: true`、`series: false` | 布尔值，依次是内容权限相关标记、条目锁定、书籍系列主条目。锁定字段可影响编辑语义，资料及片源是否可访问仍由各自请求结果决定 |
| 封面与头像 | `images: {"medium":"https://lain.bgm.tv/pic/cover/m/example.jpg"}`，反向作品关系可给单一 `image` | 作品尺寸 `large/common/medium/small/grid`，人员/角色无 `common`。实体 `images` 可空；旧版可能缺字段。列表优先中小图，详情可取大图。已识别的官方图床 HTTP URL 可升级为 HTTPS，自定义图片基址只替换受认可的官方图床 origin，保留路径和查询；无图或加载失败用占位图。图片缓存按实际 URL 分开 |
| v0 `Episode` / `EpisodeDetail` | `id: 9001`、`type: 0`、`sort: 1.5`、`ep: 2`、`airdate: "2026-10-12"`、`duration: "00:24:00"`、`duration_seconds: 1440` | `sort` 和 `ep` 为数值，可有小数；`sort` 是同类序号，`ep` 是可省略的正篇集数，从 `1` 开始。`type` 为 `0` 正篇、`1` SP、`2` OP、`3` ED、`4` PV/宣传、`5` MAD、`6` 其他。列表 schema 可给解析后的秒数，`0` 表示无法解析；详情 schema 列有 `subject_id`，未列 `duration_seconds`。原时长及日期可留空，`disc` 为碟片序号、`comment` 为整数评论数，`desc` 是简介 |
| v0 实体资料 | `id: 55`、`name: "角色甲"`、`stat: {"comments":3,"collects":8}`；人员 `type: 1`、`career: ["seiyu"]` | 角色 `type` 依次为 `1` 角色、`2` 机体、`3` 舰船、`4` 组织；人员 `type` 为 `1` 个人、`2` 公司、`3` 组合。`career` 是职业字符串数组。生日年月日、性别、血型由维基解析且可空；`PersonDetail.last_modified` 当前为最新评论时间，不能用作档案同步水位 |
| v0 关系数组 | `relation: "主角"`、`actors: [{"id":77,"name":"配音员乙"}]`、`eps: "1,3"`、`staff: "配音"` | `relation` 和 `staff` 随路径表示角色地位、任职或作品关系。`actors[].id` 为人员 ID。职员和反向作品的 `eps` 是参与章节/曲目文本，保留原值。配对响应中的 `subject_id`、`subject_type`、`subject_name`、`subject_name_cn` 是配对所属作品上下文 |
| v0 分页与错误 | `{"total":42,"limit":20,"offset":0,"data":[…]}`，`{"title":"…","description":"…","details":{"error":"…","path":"…"}}` | v0 页的三项元数据是整数，`data` 是数组。部分 schema 为字段给出零值或空数组默认值，需识别代理的伪成功、畸形类型和不前进的游标。`ErrorDetail.details` 可为字符串或对象，HTTP 状态仍用于决定恢复动作 |

`Paged_Subject.data` 在此版规范里引用 `Subject`，独立定义的 `SlimSubject` 有 `short_summary`、顶层 `score/rank/collection_total` 等。若实测发现某个代理给出短卡片，记录该样本并为对应变体做兼容。旧版日历仍按日期、顶层排名和 `Legacy_SubjectSmall` 字段归一化。[官方模型](https://bangumi.github.io/api/dist.json)

## 放送日历、分类和查询

首次打开追番，先发一个 `GET /calendar`。客户端由当前显示时区计算今天的星期映射到 `1..7`，切换星期只读该周快照。本项目待合并的日期辅助函数采用 UTC+8；保持日历原始星期并明确会话内的时区口径。旧接口没有精确的放送时刻。详情 `infobox` 中的 `放送时间`、`放送开始` 等是编辑填写的文字，只有来源及原时区明确才换算。例如确认是 JST 的周一 `00:30`，按 UTC+8 为周日 `23:30`；周一 `25:30` 表示周二 `01:30 JST`，按 UTC+8 为周二 `00:30`。缺时间显示星期或日期。日历与推荐同作品可以按 ID 合并补全缺字段，日历的周分组仍来自旧接口。避免为首屏每张卡各请求一份完整详情。WIP `shared/crates/iris-source/src/bangumi_rules.rs` 提供 `current_cst_date`、`extract_air_time_jst` 和 `convert_broadcast_time`。[官方日历契约](https://bangumi.github.io/api/dist.json)

| 用户意图 | 接口参数 | 行为差异 |
|---|---|---|
| 按分类、年月浏览 | `GET /v0/subjects?type=2&cat=1&year=2026&month=10&sort=date&limit=20&offset=0` | `type` 必填且单值。动画 `cat` 为 `0` 其他、`1` TV、`2` OVA、`3` Movie、`5` WEB。`year`、`month` 是整数，`sort` 只有 `date/rank`。`series` 仅书籍、`platform` 仅游戏。官方注释首屏缓存 24 小时，其余页 1 小时 |
| 按片名、标签、日期段、评分与排名搜索 | `POST /v0/search/subjects`，按下方 JSON 示例构造 | `filter.type` 数组内为或；`meta_tags`、`tag`、`air_date`、`rating`、`rating_count`、`rank` 各自数组内为且，各字段之间为且。`meta_tags` 支持 `-科幻` 排除公共标签。日期用 `YYYY-MM-DD`，数值条件为比较表达式字符串。`sort` 是 `match` 匹配度、`heat` 收藏人数、`rank` 排名、`score` 评分；默认 `match` |
| 浏览当季或精选榜单 | 分类榜用 `GET /v0/subjects?...&sort=rank`，基于收藏热度或评分的有条件榜用搜索 POST | 一季度用半开区间，例如 `>=2026-10-01` 与 `<2027-01-01`。评分和参与人数分别设下限可避免少量高分主导。空串 `keyword` 是 WIP 用于榜单的请求方式，搜索为实验接口，空词行为需验收。空词不可用时由浏览提供可用的分类排名或日期列表 |
| 查看目录精选 | `GET /v0/indices/{iid}/subjects?type=2` | 结果属于已知用户目录，保留目录上下文。全站排名由 `sort=rank` 提供。官方规范未列一个直接返回 Irisoptic 推荐栏目或全站热门目录发现的读接口 |

搜索请求示例可复用到测试夹具。切换第 2 页时只改 `offset=20`，经 URL 和 JSON 编码发送；配置、关键字、过滤及排序需保持一致。

```http
POST /v0/search/subjects?limit=20&offset=0
Accept: application/json
Content-Type: application/json
User-Agent: liaoyiheng/Irisoptic/0.1.0 (https://github.com/liaoyiheng/Irisoptic)

{
  "keyword": "星空",
  "sort": "rank",
  "filter": {
    "type": [2],
    "meta_tags": ["原创", "-恐怖"],
    "tag": ["科幻"],
    "air_date": [">=2026-10-01", "<2027-01-01"],
    "rating": [">=7"],
    "rating_count": [">=200"],
    "rank": [">0"],
    "nsfw": false
  }
}
```

分页用服务端有效 `offset + limit` 推进。例如回 `offset=0, limit=20, total=42`，后续为 `20`、`40`。章节按 `subject_id`、`type`、`limit`、`offset` 使用同一策略，`type=0` 时只翻正篇页。全量章节可省略 `type` 并按 `(type, sort, id)` 组织。到达 `total`、收到真实空页或遇到游标不前进时停止；后一种记协议错误。用原始页的游标推进，与过滤或去重后的卡片数量独立。搜索规范只列整数型分页参数，Irisoptic 采用 `20` 初始、`1..50` 本地夹取；浏览/目录的官方上限 50、默认 30。WIP 搜索返回给桥接的 JSON 为 `{ "total": 42, "items": […] }`，当前按发出的页大小推进。要处理代理或上游调整 `limit` 的情况，需把返回的有效页参数透传。失败重试同一页，成功后再提交游标，合并时按稳定键保留首次出现的原序。

WIP 的 `BangumiSearchFilter` 是项目私有 JSON。例如 `{"keyword":"星空","mode":"movie","season":"2026-10","tag":"科幻","sort":"rank"}` 转为仅 `type:[2]`、`tag:["剧场版","科幻"]`、季度日期段和 `sort:"rank"`。`tv/movie/web/ova/chinese` 转社区标签，`top` 默认 `rank` 并加 `rank:[">0"]`。季首月给三个月，其他月份给一个月，四位年份给全年。`upcoming` 是 `>今天`，`classic` 当前硬编码在 `2024-01-01` 之前。`newest` 先以 `match`（有词）或 `heat`（空词）获取，再逐页按日期排序，不能提供全局最新顺序；全局日期分类使用官方浏览 `sort=date`。浏览的 `cat=3` 是动画分类，搜索 `tag=["剧场版"]` 是社区标签检索，产品筛选项需按各端点实际语义实现。转换入口为 WIP `shared/crates/iris-source/src/bangumi_rules.rs` 的 `build_search_request`。 · [官方搜索和浏览规范](https://bangumi.github.io/api/dist.json)

未合并的 `fetch_bangumi_hub_feed` 并发请求日历和六个分页搜索首批，统一以动画 `type:[2]` 生成栏目。`spotlight` 与 `season_hot` 取日历加当季候选，前者按 `score × log10(max(10, doing))`，后者按 `doing × 2 + collect + wish` 降序。`acclaimed` 合并分数与排名候选，选分数至少 `8.4`、票数至少 `5000`。`movies` 从「剧场版」标签候选再以 `platform` 确认。`chinese` 以「中国」标签获取候选，再用国创/中国标签、公共标签或地区维基字段判定。`top_ranked` 按正排名升序。`upcoming` 取未来日期，按想看人数及日期排序。各栏目先按自己的规则排序、再按 ID 去重，精选上限 5、普通栏目上限 18。以上公式、阈值和覆盖范围属于 Irisoptic 的候选池，服务器 `heat` 及整站榜单具有各自语义。对应 WIP `shared/crates/iris-source/src/bangumi.rs` 的 `fetch_bangumi_hub_feed` 和 `shared/crates/iris-source/src/bangumi_rules.rs` 的 `select_*` 栏目选择函数。

## 详情、配音与反向导航

1. 点击卡片用 `subject_id` 读 `GET /v0/subjects/{sid}`，并行获取分集、角色、职员和关联作品。主详情可先展示，子区块独立加载和重试。分集按稳定章节 ID 键控，正篇和 SP 按 `type` 分开，保留 `sort=1.5` 这类编号。若要提供放送估算，只统计日期有效、已到当日且去重后的正篇；未知、部分分页及无具体时间的当天须保留不确定性。点分集资料用 `episode_id`，由详情 `subject_id` 返回作品。找片源按显示名回退原名，线路和集数由用户在通用搜索里选择。
2. 作品角色用 `characters[].id → /v0/characters/{cid}`，配音用 `characters[].actors[].id → /v0/persons/{pid}`；导演、制作公司等从 `persons[].id` 走人员详情，职位来自关系 `relation`。角色与演员按当前作品呈现，避免把其他季的配音合到同一条关系。
3. 角色页并行请求 `/characters/{cid}/subjects` 和 `/characters/{cid}/persons`；人员页对称请求 `/persons/{pid}/subjects` 和 `/persons/{pid}/characters`，路径均带 `/v0` 前缀。作品列表中的 `id` 直接跳作品。配对项 `id` 跳对端实体，`subject_id` 可单独跳到该次参与的作品。可以用作品 ID 连接配对卡与作品列表补封面，连接失败时沿用配对项自带作品名称。对 `/characters/{cid}/persons` 用路径判断返回项是人员，规范 `CharacterPerson.type` 当前引用了 `CharacterType`，具体类型以人员详情确认。
4. 关联作品用 `/subjects/{sid}/subjects` 项的 `id/type/relation` 导航，保留续集、前传、改编等各自条目类型和方向；关系数组缺少某一边时按实际数据展示。作品实体可按 ID 缓存，关系行用「起点、目标、关系」，人员履历加职位，配音行用「作品、角色、人员」及适用的职位去重。两端以 `{kind,id}` 保存返回栈，并在列表保留查询、分页和滚动位置。打开和返回时按 ID 取缓存，无需递归预取整张关系网。

缩略例子中，作品 `101` 的角色 `55` 可点到人员 `77`，对同一个人员的作品页可链接回作品 `101` 和角色 `55`。配音三元组关系不随视图切换改变。

```json
{
  "subject_id": 101,
  "characters": [{"id":55,"name":"角色甲","relation":"主角","images":null,"actors":[{"id":77,"name":"配音员乙"}]}],
  "persons": [{"id":88,"name":"制作组","type":2,"career":["producer"],"relation":"动画制作","eps":""}],
  "related_subjects": [{"id":102,"type":2,"name":"続編","name_cn":"续篇","relation":"续集"}]
}
```

此例把三份独立数组并列；每个关系请求各自以数组为根。人物与作品关系有时给单独的 `image`，作品对作品关系常用 `images`。当前 WIP 把关联作品卡片和搜索卡统一输出 `media_type: "anime"`，并已解析但未透传部分 `subject_type`。跨动画、书籍和游戏的改编导航应保留 upstream `type`，可打开通用 Bangumi 详情或原站条目；收藏时保存真实类型。WIP `shared/crates/iris-source/src/bangumi.rs` 中的 `related_subject_to_card` 负责关联卡片映射。[官方关系及模型](https://bangumi.github.io/api/dist.json)

## 加载、权限、限流和缓存

| 状态或事件 | 两端处理 |
|---|---|
| 首次加载、切换查询或导航 | 区分首屏 `loading`、加载更多与子区块加载。搜索输入短暂防抖；新请求取消旧请求，同键只跑一个在途任务。页关闭、换关键词、切换代理时核对请求世代、路由 ID、查询及页游标，再允许更新状态 |
| 有资料、空结果及部分失败 | `ready` 保留成功数据，真实 `200 []` 或空页进入 `empty`；子请求失败进入有资料的 `partial`，可单独重试。已显示列表追加失败时保留旧内容。日历和推荐独立显示失败状态，恢复后保持当前星期或筛选条件 |
| `400`、`401`、`403`、`404` | `400` 提示调整参数或代理兼容问题；`401` 校验已配置的会话，公开请求可由用户清掉无效 Token 后重试；`403` 显示权限或接入失败，可查 UA 和代理配置；`404` 表示资源缺失或不可访问，官方说明未授权访问受限制的内容也可能得到 `404`。保留收藏引用和返回路径，给用户可理解的不可用状态 |
| `filter.nsfw` 和内容可见性 | 搜索操作描述中的旧文字提到 `include`，同版 body schema 明确为布尔值，`false` 查询非 R18，`true` 只查询 R18，省略或 `null` 时在有权限情形可含 R18。无权限用户会忽略选项且看不到 R18。公开追番请求明确用 `false`；离线索引也按公开范围排除 `nsfw=true` 或范围未知的记录。带权限数据需按权限隔离缓存 |
| `429`、暂时性 `5xx`、超时 | 遵守上游或代理返回的 `Retry-After`（秒或 HTTP 日期），无该头则有限次指数退避加抖动。读接口和只读搜索可以按同一参数重试，暂停对应主机的批量请求及加载更多。规范未给出可依赖的统一 QPS 或日配额，退避值属于客户端策略。并发有上限且同键共享请求 |
| 图片失败、无效 JSON、取消 | 图片失败单独降级占位。代理 HTML 错误页、登录引导、异形 JSON 或空分页壳进入协议错误；取消停止接收结果且不显示网络报错。状态分类保留在桥接 DTO 中，便于端侧选择重试、修配置或继续浏览 |

官方文档给作品详情 `300s`、人物和角色详情 `60s` 的缓存说明，浏览为首屏 `24h`、后续 `1h`。WIP Core 的进程内 TTL 是日历和推荐各 `30min`、搜索 `10min`、作品与实体详情 `6h`，搜索、详情、实体各容量 `64`，保存配置清空缓存并用缓存世代拒绝旧结果回填。日历和推荐各自缓存，各有日历调用。生产默认代理、官方基址和用户配置切换时，应给请求和缓存绑定有效配置世代；搜索键纳入完整查询和分页，详情键分实体类型和 ID。刷新失败可保留同配置上一次成功的数据并标记过期。聚合回退空区块的响应不宜按整份成功缓存到完整 TTL。本地实现见 WIP `shared/crates/iris-core/src/bangumi_ops.rs` 的 `BangumiCache`、`cached_bangumi_fetch`。[官方缓存备注](https://bangumi.github.io/api/dist.json)

## Archive 与 TV 片名首字母

官方 Archive 每周三约 05:00（UTC+8）发布 wiki 导出。`aux/latest.json` 提供 `id`、`name`、`size`（字节）、`updated_at`（时间戳）、`browser_download_url`，观测的清单也有 `digest: "sha256:…"`。单个已查看清单的 ZIP 大约 464 MB，压缩包大小会变化。导出包括条目、章节、角色、人员及关系。条目字段有 `id/type/name/name_cn/infobox/platform/summary/nsfw/date` 等，原始 `infobox` 是 wiki **字符串**，v0 同字段才是已解析数组。最新清单指向全量档案；公开说明未提供全库变更流、删除事件或逐周官方增量补丁。`/v0/revisions/...` 需要已知实体 ID 来查单实体历史版本。[Archive 字段和周期](https://github.com/bangumi/Archive) · [latest.json](https://github.com/bangumi/Archive/blob/master/aux/latest.json) · [官方 wiki 语法](https://github.com/bangumi/wiki-syntax-spec) · [官方关系常量](https://github.com/bangumi/common)

Irisoptic 建议在许可明确后由发布流程从完整快照构建裁剪索引，手机客户端和 TV 下载较小的索引而非每周拉原档。日常运行可先使用内置或最近一次成功的索引。离线方案按以下契约实现和验收，当前工作树无 Bangumi 索引实现。[片名联想产品方案](../product-behavior.md)

1. 每天首次使用搜索时后台检查索引版本。构建端根据 `id`、`updated_at`、摘要或 HTTP 协商结果判断 Archive 版本，下载到临时位置，校验大小及可用摘要，验证 ZIP 展开与条目 schema 后再处理。由 `type == 2` 且确认公开的条目投影 `subject_id, type, name_cn, name, aliases[], year`。使用社区 wiki 解析器处理别名、键值数组和转义，保持仅类型/标题等必要字段的最小索引。[官方 Archive 索引](https://github.com/bangumi/Archive) · [官方 wiki 解析器](https://github.com/bangumi/wiki-parser)
2. 按 `subject_id` 将本轮与上轮**派生索引**比较，生成 Irisoptic 自有全量和可选增量。清单记录上游档案版本、本地 schema 版本、大小、哈希，增量记录 `from_version`、`to_version`、新增/更新及删除 ID。完整新快照缺失、变更为非动画或从公开范围移出的旧记录，要从候选中删除。缺少连续增量、版本不符、采用新 schema 或校验失败时用最新全量。新索引在事务内完成后原子切换，失败或离线继续用旧版，已有输入不受更新影响。
3. 每个原名、中文名、别名建立规范化搜索词，统一大小写、全半角和可忽略标点，中文使用无声调拼音及逐音节首字母，有词组或多音字读音表时保留候选。例如「星空旅行」→ `xingkonglvxing` 和 `xklx`，原文和中文名仍用于前缀匹配、展示和在线提交。字母名保留自身大小写无关前缀，日文等原文直接匹配；日文罗马字若启用需单列转换与覆盖测试。按作品 ID 去重，按精确标题、标题前缀、别名或拼音前缀、首字母前缀排序，同等级用稳定 ID 保证一致。输入 `xklx` 可联想标题，用户也可原样提交 `xklx`；点候选以作品 ID 打开资料。扫码输入任意语言标题仍走现有搜索入口。首包大小、增量成本和长尾召回率需用带版本的样本验收。[TV 输入产品约定](../product-behavior.md)

## 仓内复用与双端接入

**已提交基线 `5f9f602`。** `shared/crates/iris-source`、`iris-core` 与 `iris-ffi` 没有已提交的 Bangumi 专用入口。已有 VOD 与收藏机制可直接承接资料页动作。Android 用 `IrisSearchDetailOps.search` 与 `IrisAppViewModel.search` 承接片名或原搜索词；桌面用 `CoreBridge::searchActiveSitesAsync`，已有 `searchSiteUpdated`、`searchCompleted` 处理站点增量与收口。作品收藏沿用 `MediaKey`、`FavoriteRecord` 和 `upsert_favorite` 等共享接口；桌面已有 `toggleFavorite` 与 `listFavorites`。区分资料作品键和源包站点条目键。[Android 搜索](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisSearchDetailOps.kt) · [桌面桥头文件](../../apps/desktop/cpp/CoreBridge.h) · [点播搜索核心](../../shared/crates/iris-core/src/vod_search.rs) · [通用数据模型](../../shared/crates/iris-model/src/lib.rs) · [FFI 收藏接口](../../shared/crates/iris-ffi/src/lib.rs)

**主工作树未合并实现。** 仅主工作树存在的新增文件以代码格式标出仓内路径和符号。相对链接指向基线已有文件，同名文件中的 Bangumi 新增符号仍以主工作树为准。现有入口应先核对并接续，跨端复用同一份 HTTP、解析及缓存实现。

| 层 | 可复用文件与符号 |
|---|---|
| 模型 | WIP `shared/crates/iris-model/src/bangumi.rs` 的 `BangumiConfig`、`BangumiCalendarDay`、`BangumiHubFeed`、`BangumiSearchFilter/Result`、`BangumiSubjectDetail`、`BangumiEntityDetail` 及配音配对等对象。WIP `shared/crates/iris-model/src/hub.rs` 的 `HubCard::bangumi_key` 为 `bgm:<id>`，`source="bangumi"`，可空字段用 `Option`。桥接 JSON 用 `snake_case`。 |
| Source | WIP `shared/crates/iris-source/src/bangumi.rs` 提供 `test_bangumi_connection` 和 `fetch_bangumi_{calendar,hub_feed,search,subject_detail,character,person}`，复用 `HttpFetcher` 与 `CancellationToken`。WIP `shared/crates/iris-source/src/bangumi_schema.rs` 的 `RawSubject` 用别名合并 `air_date/date`、`eps_count/total_episodes`。WIP `shared/crates/iris-source/src/bangumi_rules.rs` 提供 `normalize_bangumi_config`、`normalize_bangumi_image_url_with_base`、`build_search_request`、`raw_subject_to_hub_card`、时区与栏目选择规则。 |
| Core | WIP `shared/crates/iris-core/src/bangumi_ops.rs` 的 `IrisCore::{get_bangumi_config_json,set_bangumi_config_json,test_bangumi_connection_json,bangumi_calendar_json,bangumi_hub_feed_json,bangumi_search_json,bangumi_subject_detail_json,bangumi_character_json,bangumi_person_json}`。通过 `app_settings` 的 `bangumi_config_json` 保存配置，`cached_bangumi_fetch` 统一 TTL。WIP `shared/crates/iris-core/src/home_hub_ops.rs` 的 `home_hub_feed` 也调用 `bangumi_hub_feed()`，可取共用数据，产品启动路由以追剧约定为准。 |
| Android | `shared/crates/iris-ffi/src/lib.rs` 的 `FfiIrisCore` 同名 `_json` 方法及 `core-bridge` 的 UniFFI 生成绑定。`IrisAppViewModel` 委派给 WIP `apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisHubOps.kt` 的 `loadBangumiConfig`、`saveBangumiConfig`、`testBangumiConnection`、`refreshBangumiCalendar`、`refreshBangumiHubFeed`、`searchBangumi`、`loadMoreBangumiSearch`、`openBangumiDetail`、`openBangumiEntity`，由该类保存返回历史。WIP `apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/HubJsonParsers.kt` 的 `parseBangumi*`、`encodeBangumi*` 编解码，WIP `apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/HubUiModels.kt` 的 `Bangumi*Ui` 与 `IrisUiState` 持有状态。`toggleHubFavorite` 用 `builtin-bangumi / bangumi / <id>`，`searchFromHubCard` 交回通用搜索。[FFI](../../shared/crates/iris-ffi/src/lib.rs) · [Kotlin 绑定](../../apps/android/core-bridge/src/main/kotlin/uniffi/iris_ffi/iris_ffi.kt) · [ViewModel](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisAppViewModel.kt) · [状态](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisUiState.kt) |
| 桌面 | WIP `apps/desktop/rust/src/hub_abi.rs` 的 `iris_desktop_{get_bangumi_config,set_bangumi_config,test_bangumi_connection,bangumi_calendar,bangumi_hub_feed,bangumi_search,bangumi_subject_detail,bangumi_character,bangumi_person}`。成功封套 `{"ok":true,"data":…}`，失败 `{"ok":false,"error":"…"}`。WIP `apps/desktop/cpp/CoreBridgeHub.cpp` 对应 `getBangumiConfig`、`setBangumiConfig`、`testBangumiConnectionAsync`、`loadBangumiCalendarAsync`、`loadBangumiHubFeedAsync`、`searchBangumiAsync`、`loadBangumiSubjectDetailAsync`、`loadBangumiCharacterAsync`、`loadBangumiPersonAsync`，异步结果由 `bangumi…Loaded` 或 `bangumiConnectionTested` 信号交付。连接测试需读封套里的 `data.ok`。注册入口在 `rust/src/lib.rs`、`CoreBridge.h` 和 `CMakeLists.txt`。[ABI 注册](../../apps/desktop/rust/src/lib.rs) · [Qt 声明](../../apps/desktop/cpp/CoreBridge.h) · [CMake](../../apps/desktop/CMakeLists.txt) |

合入前需核对以下现有行为，避免客户端依赖尚缺的状态和字段。

- **配置和访问范围。** Source 默认官方基址；Core 未配置时非测试构建带第三方默认 `https://bgm.novelver.xyz`，也可由编译时 `IRIS_DEFAULT_BANGUMI_API_BASE_URL`、`IRIS_DEFAULT_BANGUMI_IMAGE_BASE_URL` 覆盖。保存空串经 Source 归一后可落官方地址，测试构建也默认官方。当前仅去空白与斜杠，配置 JSON 含明文 Token，HTTP helper 将 Bearer 发往所选基址的所有 Bangumi 请求，搜索模型未发 `filter.nsfw` 且卡片未保留限制标志。生产默认主机、基址验证、凭据保存与信任范围需按本章确认。对应 WIP `shared/crates/iris-core/src/bangumi_ops.rs` 的 `bundled_default_bangumi_config`，以及 Source 的 `normalize_bangumi_config` 和 `bangumi_headers`。
- **分页与字段。** 补 `GET /v0/subjects` 分类浏览、章节后续页和按需章节详情；补 v0 页参数、真实关联条目类型、职员 `eps`、配音关系职位字段和有用的章节 `ep`、`duration_seconds`。WIP `HubCard` 无可靠章节数时会用 `eps` 产生「更新至」估计，`convert_broadcast_time` 可减一小时但保留大于 `23` 的晚间书写，展示需按实际语义处理。图片 helper 当前选图顺序 `large → common → medium → small → grid` 再回退单 `image`；列表尺寸策略在桥接映射处按需求调整。对应 WIP Source 的 `RawEpisodePage`、`fetch_bangumi_subject_detail`、`raw_subject_to_hub_card` 和 `pick_bangumi_image`。
- **取消和失败。** Source 有 `CancellationToken`，当前 Core 每次自建 token，跨端尚无显式传入的取消句柄。Android 用 `Job` 替换旧任务，搜索有活跃检查和追加失败保留结果；桌面 C ABI 当前把错误转字符串，Qt 信号没有请求 ID 或查询参数。两端应按请求世代拒绝晚到结果，Core 可用现有 `iris-net` 取消与超时能力。当前聚合的次要请求失败回退空数组，详情与推荐缓存可能保存部分结果；需要透传分区失败和限流状态，连接测试成功也须以日历范围标注。对应 WIP Core 的 `cached_bangumi_fetch`、Android 的 `launchCoreJob` 和桌面的 `searchBangumiAsync`。[网络层](../../shared/crates/iris-net/src/lib.rs)

## 验证与待验收

整合复测中，匿名 `/calendar` 返回 HTTP 200 的数据库错误 HTML，两个 v0 GET 在本次网络环境超时。实现时需同时验证状态码、响应类型和根节点形状，并保留旧缓存；这组请求未取得成功业务数据。[命令与实际结果](README.md#本轮可复现验证2026-12-06windows-开发环境)

- **本次已核对** 官方 OpenAPI 版本、路径和 schema，复查 User-Agent、旧版 Wiki 和 Archive 的字段与发布清单，对照两份工作树的 `5f9f602` 和主工作树未合并的 Rust、UniFFI、Kotlin、C ABI 与 Qt 桥。本章无真实账号、设备、在线视频或加速源性能结果。
- **可复现的本地验证** 在包含 WIP 实现的工作树执行 `cargo test --offline -p iris-source bangumi` 与 `cargo test --offline -p iris-core bangumi`，依赖已在本机缓存时可用。Source 夹具覆盖旧日历字段、搜索请求、UA 与 Bearer、图片基址重写、半集编号、实体反向关系和子请求失败降级。Core 夹具覆盖七天日历 JSON、详情、搜索、实体与配置清缓存。Android `IrisSharedStateUpgradeTest.bangumiPaginationRetriesFailuresAndDeduplicatesAcrossPages` 用替身检查追加失败、重试同一偏移及按 ID 去重。WIP 测试文件为 `shared/crates/iris-source/src/bangumi_tests.rs`、`shared/crates/iris-core/src/bangumi_ops_tests.rs` 和 `apps/android/feature-state/src/test/kotlin/app/irisoptic/featurestate/IrisSharedStateUpgradeTest.kt`。
- **待验收的接口行为** 在获准的匿名环境以少量请求验证官方和自定义基址。依次对 `/calendar`、`/v0/subjects/12`、一页分类浏览、一页带词搜索和一页空词榜单确认状态码、根节点形状与分页元数据；切到第二页验证游标；用关联响应中实际返回的 ID 验证「作品 → 角色 → 配音人员 → 相关作品」。分别测 API 基址与图片基址。`401/404/429/503`、重定向、伪 `200` HTML、数组字段为空及取消可用 HTTP 替身注入，避免人为触发上游限额。两个端的完整导航、恢复分页、首屏缓存、跨午夜日历和离线首字母更新仍待验收。[官方请求契约](https://bangumi.github.io/api/dist.json)
