# TMDB v3 开发手册

适用于 Irisoptic 的 Android 手机、Android TV 和 Windows 桌面端。共享 Rust 层负责 TMDB 请求、字段映射和缓存，客户端负责输入、页面状态和导航。追剧使用 TMDB 作品资料，默认显示简体中文，支持地区参数的栏目默认使用中国大陆。用户选定作品后，以标题进入独立的源包搜索，播放进度和线路沿用源包侧标识。建议使用作品键 `tmdb:{media_type}:{id}` 保存资料收藏，保留源、类型和 ID。基线 `5f9f602` 的 `MediaKey` 已使用 `config_id=builtin-tmdb`、`site_key=tmdb`、`item_id=movie:550` 或 `tv:1399`，桥接时沿用各自现有格式。本文请求字段根据官方 OpenAPI 及参考页核对，示例里的 ID 仅用于演示。末节列出实现接点和验收范围。[产品行为](../product-behavior.md) · [官方 OpenAPI](https://developer.themoviedb.org/openapi/tmdb-api.json) · [已提交的 ID 与请求实现](../../shared/crates/iris-source/src/tmdb.rs)

## 1. 接入、凭据和主机

1. 用户登录 TMDB，在账号设置的 API 页申请，复制 **API Key** 或 **API Read Access Token**。本文所有 API 路径均相对于 v3 API 基地址，使用 `GET` 和 `Accept: application/json`。Key 使用查询参数 `api_key`，Read Access Token 使用请求头 `Authorization: Bearer <token>`，每次选择一种。读取公开资料只需应用级凭据。本地收藏沿用 Irisoptic 本机存储。
2. 独立保存 `api_base_url` 与 `image_base_url`。API 基地址默认 `https://api.themoviedb.org/3`，图片基地址默认 `https://image.tmdb.org/t/p`。自定义值保留服务约定的路径前缀，例如 `https://api-proxy.example/tmdb/3` 和 `https://images-proxy.example/t/p`。去除尾斜杠后拼接，确保 `/3` 和 `/t/p` 各出现一次。清空字段恢复默认。只有 API 主机接收凭据，图片主机仅接收图片尺寸和路径。
3. 首次进入追剧且缺 Key 时保留入口和输入，引导配置。先使用待保存配置请求 `GET /configuration`，检查 HTTP 结果及 JSON `images.secure_base_url`、`images.*_sizes` 形状。现有测试连接返回 `ok`、`message`、`latency_ms`（整数毫秒），只验证 API。图片连通性可拿一个合法文件路径单独加载。保存后刷新进入设置前的栏目或搜索。更换主机、凭据、语言或地区时切换配置版本并使相关缓存失效。
4. Key 放在客户端安全存储，主机和偏好放普通设置。检查用户填入的地址为合法 HTTPS 基地址，保留用户指定的路径前缀，拒绝 URL 内的用户信息、查询串和片段。自定义 API 服务能看到凭据，配置时显示实际目标主机。跨主机跳转应中止含凭据的请求。日志、错误、导出和诊断 JSON 脱敏，尤其是 GET URL 中的 `api_key`、`Authorization` 请求头及代理回显的原始响应。示例可在 mock fetcher 中使用 `example.invalid` 和占位凭据。[应用认证](https://developer.themoviedb.org/docs/authentication-application) · [申请 API Key](https://www.themoviedb.org/settings/api) · [配置接口](https://developer.themoviedb.org/reference/configuration-details) · [共享核心配置](../../shared/crates/iris-core/src/tmdb_ops.rs)

## 2. 语言、地区与端点支持矩阵

`language=zh-CN` 选择资料翻译，允许字段为空、回退到原名或保持上游原文。人物名和角色名的本地化覆盖有限。`region=CN` 是电影发行地区语境，`watch_region=CN` 是供应商数据地区，`with_origin_country=CN` 是作品原产地筛选，`with_original_language=zh` 是作品原始语言筛选。语言短码用 ISO 639-1，国家/地区用 ISO 3166-1 alpha-2。`timezone=Asia%2FShanghai` 使用 IANA 时区标识，用于有该参数的 TV 端点。筛选器只发当前请求显式支持的参数。现有 `ALL` 表示省略通用地区参数，仅作为应用设置值。[语言](https://developer.themoviedb.org/docs/languages) · [地区](https://developer.themoviedb.org/docs/region-support)

| v3 GET 端点 | `language` | `region` | 其他地区、语言或时间维度 |
| --- | --- | --- | --- |
| `/discover/movie` | 支持 | 支持，配合地区发行日期、发行方式及分级筛选 | `certification_country`、`watch_region`、`with_origin_country`、`with_original_language` 各自独立 |
| `/discover/tv` | 支持 | 省略 | `watch_region`、`with_origin_country`、`with_original_language`、`timezone`。官方参考页说明沿用了电影的发行示例，TV 参数以 OpenAPI 列表为准 |
| `/movie/{now_playing,upcoming,popular,top_rated}` | 支持 | 支持 | 地区发行语境 |
| `/tv/{airing_today,on_the_air}` | 支持 | 省略 | `timezone`，可用 `Asia/Shanghai` |
| `/tv/{popular,top_rated}` 与 `/trending/{all,movie,tv,person}/{day,week}` | 支持 | 省略 | 趋势按路径选窗口，时间窗口之外的范围筛选用 Discover |
| `/search/{movie,collection}` | 支持 | 支持 | 电影搜索优先呈现匹配地区的发行日期，缺失时可回退主发行日期 |
| `/search/{tv,multi,person}` | 支持 | 省略 | TV 可按年份筛选，混合搜索按 `media_type` 分流 |
| `/search/{company,keyword}` | 省略 | 省略 | 发 `query` 和 `page` |
| `/genre/{movie,tv}/list`、作品/季/集/人物/合集详情 | 支持 | 省略 | `language` 影响可翻译字段，合集和剧集保留各自的标识 |
| 作品 `/credits`、TV `/aggregate_credits`、人物 `/combined_credits`、作品 `/recommendations` 与 `/similar` | 支持 | 省略 | 明细字段本地化可缺失 |
| 作品、季、集、合集的 `/images` | 支持，会筛图 | 省略 | `include_image_language=zh,en,null` 扩展图片语言集合，`null` 表示无语言标签。人物 `/person/{id}/images` 两个语言参数都省略 |
| 电影 `/release_dates`、TV `/content_ratings` | 省略 | 省略 | 返回按 `iso_3166_1` 标注的数组，本地选择 `CN` |
| 电影 `/alternative_titles`、TV `/alternative_titles`、两者 `/translations` | 省略 | 省略 | 电影别名支持 `country=CN`，TV 别名及翻译在本地按返回的国家/语言字段筛选 |
| `/watch/providers/regions` 与 `/watch/providers/{movie,tv}` | 支持 | 省略 | 后两者使用 `watch_region`，可选地区先看 `/regions` 的 `results[].iso_3166_1` |
| 作品 `/watch/providers` | 省略 | 省略 | 从 `results[地区码]` 读取。官方示例中的地区集合不含 `CN`，当前可用范围以实时地区目录为准 |
| `/configuration/countries` 与 `/configuration/{languages,primary_translations,timezones}` | 仅 `/countries` 支持 | 省略 | 分别返回国家/地区、短语言码、翻译 locale、时区表 |

电影 Discover 传 `region` 时会寻找该地区匹配的发行记录。联合 `with_release_type` 时，发行方式的次序影响显示的发行日期，例如 `2|3` 优先有限院线，`3|2` 优先普通院线。主发行日期筛选使用 `primary_release_date.*`，地区发行窗口使用 `region` 和 `release_date.*`。作品详情的顶层日期与地区上映日期分别存储，按地区显示时从 `release_dates` 子响应取值。普通分类预设若表示全球作品范围，应保持无地区限定。启用 `CN` 默认市场时，栏目名称应反映这个发行范围。出品地、原语言和显式筛选留在当前查询。[电影 Discover](https://developer.themoviedb.org/reference/discover-movie) · [TV Discover](https://developer.themoviedb.org/reference/discover-tv) · [地区说明](https://developer.themoviedb.org/docs/region-support)

## 3. 分类与 Discover

先请求 `/genre/movie/list?language=zh-CN` 和 `/genre/tv/list?language=zh-CN`，以 `genres[].id` 生成各自的筛选选项，`name` 只用于显示。国家、语言、时区、电影分级和供应商可分别来自 `/configuration/countries?language=zh-CN`、`/configuration/languages`、`/configuration/timezones`、`/certification/movie/list` 和 `/watch/providers/{movie,tv}`。分级字典读取 `certifications[地区][]` 的 `certification`、`meaning`、`order`，使用 `order` 展示上下限。人物、制作公司、关键词分别通过 `/search/person`、`/search/company`、`/search/keyword` 取得 ID。电视网可从 TV 详情 `networks[].id` 获取并用 `/network/{id}` 查信息。电视网的候选 ID 来自已有作品或本地列表。供应商列表以 `provider_id` 为值，以 `provider_name` 为标签，按地区优先值或 `display_priority` 展示。[电影类型](https://developer.themoviedb.org/reference/genre-movie-list) · [TV 类型](https://developer.themoviedb.org/reference/genre-tv-list) · [分级字典](https://developer.themoviedb.org/reference/certification-movie-list) · [官方 OpenAPI](https://developer.themoviedb.org/openapi/tmdb-api.json)

### 电影 `GET /discover/movie`

| 分组 | 官方 query 字段 | 类型与语义 |
| --- | --- | --- |
| 通用 | `language` | locale，例如 `zh-CN`，上游默认 `en-US` |
| 通用 | `page` | 整数 1–500，默认 1 |
| 通用 | `include_adult` | 布尔值，默认 `false` |
| 通用 | `include_video` | 布尔值，默认 `false`，加入被标记为 video 的条目 |
| 排序 | `sort_by` | 见下方完整枚举，默认 `popularity.desc` |
| 主发行 | `primary_release_year` | 整数年份，限制主发行年 |
| 主发行 | `primary_release_date.gte` | `YYYY-MM-DD`，主发行日下限，含边界 |
| 主发行 | `primary_release_date.lte` | `YYYY-MM-DD`，主发行日上限，含边界 |
| 发行 | `year` | 整数年份，发行年份筛选，保留为独立字段 |
| 发行 | `region` | 地区码，例如 `CN`，为发行日期和分级提供地区语境 |
| 发行 | `release_date.gte` | `YYYY-MM-DD`，发行日下限 |
| 发行 | `release_date.lte` | `YYYY-MM-DD`，发行日上限 |
| 发行 | `with_release_type` | 发行类型 1 首映、2 有限院线、3 普通院线、4 数字发行、5 实体介质、6 电视。OpenAPI 类型标成整数，说明明确允许有序逗号或管道组合 |
| 分级 | `certification_country` | 提供分级字典的地区码，跟随选定的 `certification*` |
| 分级 | `certification` | 指定地区分级，例如 `PG-13`，与 `region` 配合 |
| 分级 | `certification.gte` | 字典序位下限，使用分级代码，配合 `region` |
| 分级 | `certification.lte` | 字典序位上限，使用分级代码，配合 `region` |
| 评分 | `vote_average.gte` | 浮点数，均分下限，0–10 |
| 评分 | `vote_average.lte` | 浮点数，均分上限，0–10 |
| 评分 | `vote_count.gte` | 票数下限，业务使用非负整数，OpenAPI query 标为 number |
| 评分 | `vote_count.lte` | 票数上限，业务使用非负整数，OpenAPI query 标为 number |
| 时长 | `with_runtime.gte` | 整数分钟，片长下限 |
| 时长 | `with_runtime.lte` | 整数分钟，片长上限 |
| 作品属性 | `with_origin_country` | 地区码字符串，例如 `KR` |
| 作品属性 | `with_original_language` | 语言短码字符串，例如 `ko` |
| 类型 | `with_genres` | 类型 ID，支持逗号和管道 |
| 类型 | `without_genres` | 排除类型 ID，参数表类型为字符串 |
| 关键词 | `with_keywords` | 关键词 ID，支持逗号和管道 |
| 关键词 | `without_keywords` | 排除关键词 ID，参数表类型为字符串 |
| 制作公司 | `with_companies` | 公司 ID，支持逗号和管道 |
| 制作公司 | `without_companies` | 排除公司 ID，参数表类型为字符串 |
| 人员 | `with_cast` | 演员的人员 ID，支持逗号和管道 |
| 人员 | `with_crew` | 幕后的人员 ID，支持逗号和管道 |
| 人员 | `with_people` | 演员或幕后关联的人员 ID，支持逗号和管道 |
| 供应商 | `watch_region` | 供应商覆盖的地区码，配合供应商或计费类型 |
| 供应商 | `with_watch_providers` | 供应商 ID，须带 `watch_region`。多值操作符待实测 |
| 供应商 | `without_watch_providers` | 排除供应商 ID 字符串，关联查询保留对应 `watch_region` |
| 供应商 | `with_watch_monetization_types` | `flatrate` 订阅、`free` 免费、`ads` 含广告、`rent` 租赁、`buy` 购买。须带 `watch_region`，支持逗号和管道 |

电影 `sort_by` 的 14 个值为 `original_title.asc`、`original_title.desc`、`popularity.asc`、`popularity.desc`、`revenue.asc`、`revenue.desc`、`primary_release_date.asc`、`primary_release_date.desc`、`title.asc`、`title.desc`、`vote_average.asc`、`vote_average.desc`、`vote_count.asc`、`vote_count.desc`。上映日期排序的 wire 值是 `primary_release_date.*`。[电影 Discover](https://developer.themoviedb.org/reference/discover-movie) · [发行方式](https://developer.themoviedb.org/reference/movie-release-dates)

### TV `GET /discover/tv`

| 分组 | 官方 query 字段 | 类型与语义 |
| --- | --- | --- |
| 通用 | `language` | locale，例如 `zh-CN`，上游默认 `en-US` |
| 通用 | `page` | 整数 1–500，默认 1 |
| 通用 | `include_adult` | 布尔值，默认 `false` |
| 排序 | `sort_by` | 见下方完整枚举，默认 `popularity.desc` |
| 首播 | `first_air_date_year` | 整数首播年份 |
| 首播 | `first_air_date.gte` | `YYYY-MM-DD`，剧集首播日下限 |
| 首播 | `first_air_date.lte` | `YYYY-MM-DD`，剧集首播日上限 |
| 播出 | `air_date.gte` | `YYYY-MM-DD`，播出日期下限，可选到该窗口播出过的旧剧 |
| 播出 | `air_date.lte` | `YYYY-MM-DD`，播出日期上限 |
| 播出 | `timezone` | IANA 时区，例如 `Asia/Shanghai` |
| 首播 | `include_null_first_air_dates` | 布尔值，默认 `false`，允许无首播日期的条目 |
| 发行 | `screened_theatrically` | 布尔值，按是否曾院线放映筛选 |
| 评分 | `vote_average.gte` | 浮点数，均分下限，0–10 |
| 评分 | `vote_average.lte` | 浮点数，均分上限，0–10 |
| 评分 | `vote_count.gte` | 票数下限，业务使用非负整数，OpenAPI query 标为 number |
| 评分 | `vote_count.lte` | 票数上限，业务使用非负整数，OpenAPI query 标为 number |
| 时长 | `with_runtime.gte` | 整数分钟，TV 时长下限，按上游索引筛选 |
| 时长 | `with_runtime.lte` | 整数分钟，TV 时长上限，按上游索引筛选 |
| 作品属性 | `with_origin_country` | 地区码字符串，例如 `JP` |
| 作品属性 | `with_original_language` | 语言短码字符串，例如 `ja` |
| 类型 | `with_genres` | TV 类型标签 ID，支持逗号和管道 |
| 类型 | `without_genres` | 排除 TV 类型标签 ID，参数表类型为字符串 |
| 关键词 | `with_keywords` | 关键词 ID，支持逗号和管道 |
| 关键词 | `without_keywords` | 排除关键词 ID，参数表类型为字符串 |
| 制作公司 | `with_companies` | 公司 ID，支持逗号和管道 |
| 制作公司 | `without_companies` | 排除公司 ID，参数表类型为字符串 |
| 电视网 | `with_networks` | 电视网 ID，OpenAPI 标为整数，使用单个 ID |
| 剧集状态 | `with_status` | `0`–`5`，支持逗号和管道，例如 `with_status=0%7C3` |
| 剧集形式 | `with_type` | `0`–`6`，支持逗号和管道，例如 `with_type=2%7C4`。与 `with_genres` 独立 |
| 供应商 | `watch_region` | 供应商覆盖的地区码，配合供应商或计费类型 |
| 供应商 | `with_watch_providers` | 供应商 ID，须带 `watch_region`。多值操作符待实测 |
| 供应商 | `without_watch_providers` | 排除供应商 ID 字符串，关联查询保留对应 `watch_region` |
| 供应商 | `with_watch_monetization_types` | `flatrate`、`free`、`ads`、`rent`、`buy`。须带 `watch_region`，支持逗号和管道 |

TV `sort_by` 的 12 个值为 `first_air_date.asc`、`first_air_date.desc`、`name.asc`、`name.desc`、`original_name.asc`、`original_name.desc`、`popularity.asc`、`popularity.desc`、`vote_average.asc`、`vote_average.desc`、`vote_count.asc`、`vote_count.desc`。首播排序与播出窗口可以同时使用。[TV Discover](https://developer.themoviedb.org/reference/discover-tv)

官方参数表列出状态和形式的数字范围。可按社区标签顺序设置候选映射，`with_status` 的 `0`–`5` 对应 Returning Series、Planned、In Production、Ended、Canceled、Pilot，`with_type` 的 `0`–`6` 对应 Documentary、News、Miniseries、Reality、Scripted、Talk Show、Video。上线前用代表性剧集详情的字符串 `status`、`type` 核对数字和标签的对应关系。纪录片栏目按两套类型字典的 `with_genres=99` 取片，以覆盖电影和 TV。[官方 TV 字段及枚举范围](https://developer.themoviedb.org/reference/discover-tv) · [社区状态和形式标签顺序](https://github.com/Kometa-Team/Kometa/blob/master/modules/tmdb.py)

### 编码、组合与预设

- 在 Rust 为电影和 TV 分别建参数白名单和排序枚举。范围字段校验下限 ≤ 上限，日期用 `YYYY-MM-DD`，页码限制为 1–500。缺值省略，显式布尔 `false` 仍可发送。筛选、语言或排序改变时回到第 1 页。将 `with_origin_country` 等作品属性作为原样意图提交，避免被栏目默认 `region` 覆盖。
- 对官方逐字段注明支持的参数，同字段 `A,B` 为 AND，`A|B` 为 OR。把未编码字符串交给 URL query builder 编码一次，`,` 和 `|` 在线上分别可见为 `%2C` 和 `%7C`。不同维度作为不同 query 字段。管道、逗号混用的优先级以及排除字段、供应商 ID 多值含义缺少逐字段契约。发布复杂组合前用单值和并集样本核对。需要 `(Reality OR Talk) AND Comedy` 时，可并行查询 `10764,35` 与 `10767,35` 并去重。两个列表各自分页，合并排序由客户端定义。对 `with_release_type` 保留用户的顺序。
- 电影直接用 `/discover/movie`，剧集用 `/discover/tv`。纪录片在两套端点各用 `with_genres=99`，优先支持电影/TV 两个子筛选。混排时分别翻页，按 `(media_type,id)` 去重，热度或评分合并属于客户端排序策略。综艺用 TV 的 `10764|10767`（Reality 或 Talk，产品预设）。动画如需展示，两个字典均有 `16`。如按 `with_type` 构建剧集形式筛选，仍保留 Genre 标签作为独立选项。[Discover 组合规则](https://developer.themoviedb.org/reference/discover-tv) · [电影类型](https://developer.themoviedb.org/reference/genre-movie-list) · [TV 类型](https://developer.themoviedb.org/reference/genre-tv-list)

```http
GET /discover/movie?language=zh-CN&include_adult=false&page=1&region=CN&release_date.gte=2025-01-01&release_date.lte=2025-12-31&with_release_type=3%7C2&with_genres=99%2C36&vote_average.gte=7&vote_count.gte=30&sort_by=vote_average.desc
GET /discover/movie?language=zh-CN&page=1&region=US&certification_country=US&certification.lte=PG-13&primary_release_year=2024&with_origin_country=KR&with_original_language=ko&with_runtime.gte=80&sort_by=primary_release_date.desc
GET /discover/movie?language=zh-CN&page=1&watch_region=US&with_watch_providers=8&with_watch_monetization_types=flatrate%7Cfree&sort_by=popularity.desc
GET /discover/movie?language=zh-CN&page=1&with_cast=287%7C819&with_crew=7467&with_companies=33&without_genres=27&vote_count.gte=50&sort_by=vote_count.desc
GET /discover/tv?language=zh-CN&page=1&timezone=Asia%2FShanghai&air_date.gte=2025-01-01&air_date.lte=2025-01-31&with_genres=10764%7C10767&with_origin_country=KR&sort_by=popularity.desc
GET /discover/tv?language=zh-CN&page=1&first_air_date_year=2024&with_genres=99&with_status=0%7C3&with_runtime.lte=65&vote_count.gte=10&sort_by=first_air_date.desc
GET /discover/tv?language=zh-CN&page=1&with_networks=49&with_type=2%7C4&first_air_date.gte=2020-01-01&sort_by=first_air_date.desc
```

上例展示请求形状，匹配数量随上游及筛选组合变化。日历型栏目按当前日期滚动构造区间，单次筛选的年份、地区和语言不写回全局设置。[电影 Discover](https://developer.themoviedb.org/reference/discover-movie) · [TV Discover](https://developer.themoviedb.org/reference/discover-tv)

## 4. 趋势、首页推荐与列表映射

| 用途 | 请求 | 消费方式 |
| --- | --- | --- |
| 日/周趋势 | `GET /trending/all/week?language=zh-CN`，或 `/trending/movie/day`、`/trending/tv/week` 加语言 | 混合趋势含 `person`，作品栏目只接 `movie`、`tv`。人物趋势独立使用 `/trending/person/{day,week}`。官方 OpenAPI 暂只声明 `language`，虽然响应包含页字段，翻页能力留待实测 |
| 院线、待映 | `GET /movie/now_playing?language=zh-CN&region=CN&page=1`、同参 `/movie/upcoming` | 电影页型响应可能附 `dates.minimum`、`dates.maximum`，两者为上游窗口日期 |
| TV 正在播出 | `GET /tv/on_the_air?language=zh-CN&timezone=Asia%2FShanghai&page=1` | 需要当天播出时用同参 `/tv/airing_today` |
| 热门、高分 | `/movie/popular`、`/movie/top_rated` 带 `language=zh-CN&region=CN&page=1`，相应 TV 榜单带 `language=zh-CN&page=1` | 榜单按上游顺序。若需要地区、类型或票数复合筛选，请调用 Discover 并显式设排序 |
| 单作品推荐或相似作品 | `GET /movie/550/recommendations?language=zh-CN&page=1` 或 `/tv/1399/recommendations`，同路径把 `recommendations` 换为 `similar` | 以当前作品为种子加载。推荐为空时可选择相似作品作同页补充，剔除当前作品并以作品键去重 |

进入追剧后同时展示本地可用的继续观看记录，然后按有界并发请求各个 TMDB 栏目。列表保持服务端原序，单栏目出错时保留同栏旧内容及重试入口，其他栏目独立加载。采用首页混排时，先明确各源排序的合并规则，再限制条数。上述趋势及榜单适合作为全局候选。作品推荐在具有种子作品时请求。热度 `popularity` 是 TMDB 排序指标，评分显示读 `vote_average`。[趋势](https://developer.themoviedb.org/reference/trending-all) · [现在上映](https://developer.themoviedb.org/reference/movie-now-playing-list) · [正在播出的剧集](https://developer.themoviedb.org/reference/tv-series-on-the-air-list) · [电影推荐](https://developer.themoviedb.org/reference/movie-recommendations)

同一分页模型可接 Discover、搜索、推荐与榜单。根字段 `page`、`total_pages`、`total_results` 为整数，`results` 为数组。页长读取实际返回。下一页以当前查询快照和上游页码推进，达到 `min(total_pages,500)` 或上游空页时终止。中途失败保留已成功页面和待重试页号，只按唯一键过滤重复条目，跨页顺序保持上游原序。结果在翻页期间会变动。单端点已知作品类型，遇到缺少 `media_type` 时用该端点类型。混合流依赖 `media_type`。[页码约束](https://developer.themoviedb.org/docs/errors) · [共享列表映射](../../shared/crates/iris-source/src/tmdb.rs)

| 卡片字段 | 电影来源 | TV 来源 | 共同处理 |
| --- | --- | --- | --- |
| 作品键 | `movie` + `id` | `tv` + `id` | `id` 为正整数。保持类型命名空间，FFI 采用 64 位整数或结构化键 |
| 显示名、原名 | `title`、`original_title` | `name`、`original_name` | 空白显示名回退到原名，字幕式占位由客户端处理 |
| 日期、年份 | `release_date` | `first_air_date` | 日期字符串可为空，解析成功再取年份，格式 `YYYY-MM-DD` |
| 摘要、类型 | `overview`、`genre_ids[]` | 同左 | 允许空简介和未知类型 ID，类型名称按对应字典映射 |
| 评分、票数、热度 | `vote_average`、`vote_count`、`popularity` | 同左 | 均分 0–10，票数整数，热度浮点数。票数为 0 或缺失时支持显示暂无评分 |
| 图片 | `poster_path`、`backdrop_path` | 同左 | 可空的图片路径，见图片一节 |
| 原语与原产地 | `original_language`、有时 `origin_country[]` | `original_language`、`origin_country[]` | 短语言码与地区码分别保留，以详情补齐缺失，不靠语言推断出品地 |

## 5. 资料搜索、片名联想与每日导出

提交完整片名时把原始输入保存在搜索状态，清理首尾空白后交 URL 构造器。搜索文本涵盖原名、译名与别名，响应语言另由 `language` 决定。统一搜索执行 `/search/multi` 后按 `media_type` 分电影、TV、人物，三种类型的同号 ID 各自保留。若过滤掉非作品项仍需翻下一页，使用服务端分页信息。电影、TV 分栏查询可提供年份条件，保留各自页码。人物结果含 `id`、`name`、`profile_path`、`known_for_department`、`known_for[]`，人物的代表作数组按自身 `media_type` 分流。上游原序优先，如双请求混排须定义类别优先级或按组呈现。[查找数据](https://developer.themoviedb.org/docs/finding-data) · [混合搜索](https://developer.themoviedb.org/reference/search-multi) · [电影搜索](https://developer.themoviedb.org/reference/search-movie) · [TV 搜索](https://developer.themoviedb.org/reference/search-tv)

```http
GET /search/multi?query=%E5%91%BD%E8%BF%90&language=zh-CN&include_adult=false&page=1
GET /search/movie?query=Whiplash&language=zh-CN&region=CN&primary_release_year=2014&include_adult=false&page=1
GET /search/tv?query=Dark&language=zh-CN&first_air_date_year=2017&include_adult=false&page=1
GET /search/person?query=Bryan%20Cranston&language=zh-CN&include_adult=false&page=1
GET /search/collection?query=Batman&language=zh-CN&region=CN&include_adult=false&page=1
GET /find/tt0137523?external_source=imdb_id&language=zh-CN
```

`/search/movie` 的 `primary_release_year` 和 `year` 在 OpenAPI 中是字符串，使用四位年份。`/search/tv` 的 `first_air_date_year` 和 `year` 声明为整数。`/find` 用明确的外部 ID，读取 `movie_results`、`tv_results`、`person_results`，以及可出现的 `tv_episode_results`、`tv_season_results`，用类型和 ID 跳转。资料无结果时，可带原词进入通用片源搜索。打开作品资料后可用显示标题找片源，保留原名作为可选搜索词。源包缺失时继续保留该关键词，完成源包配置后续查。[官方外部 ID 查找](https://developer.themoviedb.org/reference/find-by-id) · [产品契约](../product-behavior.md)

### 拼音与冷启动

v3 公开搜索参数只有文本与端点明确列出的筛选项。已知上游契约没有拼音首字母、前缀联想或离线词库端点。首字母候选可来自设备缓存的片名索引，记录 `media_type`、`id`、显示名、原名、别名、年份、规范化文本、拼音及首字母。中文别名按作品获取 `/movie/{id}/alternative_titles?country=CN` 的 `titles[]`、`/tv/{id}/alternative_titles` 的 `results[]`，以及两类 `/translations` 的 `translations[].iso_639_1`、`iso_3166_1` 和 `data` 中的电影 `title` 或 TV `name`。别名条目的 `iso_3166_1`、用途 `type` 与原始文本都保留，必要时扩展其他地区的中文译名。候选排序可用标题全匹配、前缀、全拼、首字母，再按年份或热度打破并列。拼音多音字和繁简转换由应用处理，保留原名、原始输入和直接提交入口。TV 上使用遥控输入或手机扫码传入任意语言全文时复用提交逻辑。[查找数据](https://developer.themoviedb.org/docs/finding-data) · [电影别名](https://developer.themoviedb.org/reference/movie-alternative-titles) · [TV 别名](https://developer.themoviedb.org/reference/tv-series-alternative-titles) · [产品约定](../product-behavior.md)

- 每日 ID 导出地址为 `https://files.tmdb.org/p/exports/{文件名}`。官方当前无需认证，通常从 07:00 UTC 生成，到 08:00 UTC 可用，只保留 3 个月。文件 gzip 解压后逐行 JSON。作品文件名为 `movie_ids_MM_DD_YYYY.json.gz`、`tv_series_ids_MM_DD_YYYY.json.gz`，其他还包括 `person_ids`、`collection_ids`、`tv_network_ids`、`keyword_ids`、`production_company_ids`，采用相同后缀。电影、TV、人物另有独立的 `adult_*` 文件。
- 日文件提供有效 ID 及部分高层属性，例如热度和成人/视频标记。可用原名等字段以实际文件为准，不能据此承诺 `zh-CN` 译名、中文别名、全量详情或拼音覆盖。两个快照可比对 ID 集合，但已有 ID 的改名或补充译名需另外刷新。官方 `/movie/changes`、`/tv/changes` 可按 `start_date`、`end_date`、`page` 返回改动 ID，默认近 24 小时，一次查询最长 14 天，每页最多 100 条。按需读取 `/movie/{id}/changes` 或 `/tv/{id}/changes` 和详情。每日导出和变更接口的条款、供应节奏、覆盖面及保留期各有边界。[每日 ID 导出](https://developer.themoviedb.org/docs/daily-id-exports) · [电影变更](https://developer.themoviedb.org/reference/changes-movie-list) · [TV 变更](https://developer.themoviedb.org/reference/changes-tv-list)
- 候选实现从已加载资料、最近搜索或获许可的词库开始。每天首次进入搜索时后台检查索引版本，当前查询继续用旧索引，完整校验新版本后原子替换。下载失败时保留旧版本。冷启动无词库时仍可直接查询完整片名。共享或随包分发索引前核实数据许可、允许的获取方式与缓存范围。用无历史、冷门中文别名、同名不同作品、多音字、繁体和海外译名测覆盖率，并量化首次包大小及增量成本。[产品待定事项](../product-behavior.md) · [TMDB API 使用条件](https://developer.themoviedb.org/docs/faq) · [TMDB API 条款](https://www.themoviedb.org/api-terms-of-use)

## 6. 作品详情、人物、季集、图片与合集

1. 以作品键发电影或 TV 详情，先用标题、简介、海报和基础状态呈现。可用 `append_to_response` 在一次请求附带同资源子端点，最多 20 个，也可按需分别请求。附加结果分别出现在同名 JSON 键，`watch/providers` 是字面键。任一附属块缺失或为空时按可选区块处理，必要时直接调用该子端点独立重试，推荐后续页调用独立 `/recommendations?page=N`。
2. TV 从 `seasons[]` 读取已有季号，选季后加载相应季，再按需加载单集详情和剧照。电影有 `belongs_to_collection.id` 时可打开合集。点击演员或幕后人员时使用该人物的 ID。点击推荐或出演作品时从已有的 `media_type,id` 导航，保留来源作品或人物的返回栈。
3. 详情资料、收藏、找片源分别操作。打开资料时无需配置源包，点击找片源后才交给源包搜索。季号和集号可以辅助比对片源，实际线路和集数由用户选择，播放历史仍由源包条目标识关联。[附加响应](https://developer.themoviedb.org/docs/append-to-response) · [电影详情](https://developer.themoviedb.org/reference/movie-details) · [TV 详情](https://developer.themoviedb.org/reference/tv-series-details) · [产品契约](../product-behavior.md)

```http
GET /movie/550?language=zh-CN&append_to_response=credits,images,videos,recommendations,similar,release_dates,external_ids,watch%2Fproviders&include_image_language=zh,en,null
GET /tv/1399?language=zh-CN&append_to_response=aggregate_credits,images,videos,recommendations,similar,content_ratings,external_ids,watch%2Fproviders&include_image_language=zh,en,null
GET /tv/1399/season/1?language=zh-CN
GET /tv/1399/season/1/episode/1?language=zh-CN&append_to_response=credits,images,external_ids&include_image_language=zh,null
GET /tv/1399/season/1/episode/1/images?language=zh-CN&include_image_language=zh,null
GET /person/17419?language=zh-CN&append_to_response=combined_credits,external_ids
GET /collection/10?language=zh-CN
```

| 资源 | 响应字段与映射 |
| --- | --- |
| 电影详情 | `id`、`title`、`original_title`、`overview`、`tagline`、`release_date`、`status`、`runtime`、`genres[].id/name`、`production_countries[].iso_3166_1/name`、`production_companies[].id/name/logo_path`、`spoken_languages[]`、`imdb_id`、`budget`、`revenue`、`belongs_to_collection`，附加常见图片与评分字段。`runtime` 为整数分钟，可缺失或为 0。预算和票房是上游金额数值，没有随字段返回逐项币种，当前客户端把 0 作为未知/未填处理时应避免显示精确金额 |
| TV 详情 | `id`、`name`、`original_name`、`overview`、`status`、`type`、`in_production`、`first_air_date`、`last_air_date`、`origin_country[]`、`episode_run_time[]`（分钟）、`networks[]`、`created_by[]`、`number_of_seasons`、`number_of_episodes`、`seasons[]`、`last_episode_to_air`、`next_episode_to_air`。下集可为 `null`，有值时读 `air_date`、`season_number`、`episode_number`。`status` 是文本状态，`in_production` 是布尔标记 |
| 分级和发行 | 电影 `release_dates.results[].iso_3166_1` 下有 `release_dates[]`，条目包含 `certification`、`release_date`（ISO 时间戳）、`type`、`note`。TV `content_ratings.results[]` 含 `iso_3166_1`、`rating`。地区数据缺失时支持显示暂无。显示替代地区的分级时标出实际地区 |
| 观看服务 | `watch/providers.results[地区]` 含 `link` 及 `flatrate/free/ads/rent/buy` 中出现的数组，每项 `provider_id`、`provider_name`、`logo_path`、`display_priority`。按 `(provider_id,计费类型)` 去重并保留地区归属。`link` 指向 TMDB 观看信息页，用于查看供应商信息。没有该地区条目时隐藏相应数据或注明缺失 |
| 电影演员与幕后 | `credits.cast[]` 读 `id`（人物 ID）、`credit_id`（字符串，关系 ID）、`name`、`character`、`order`、`profile_path`。`crew[]` 读 `id`、`credit_id`、`department`、`job`，导演可从 `job=Director` 识别。演员排序优先 `order` |
| TV 演员与幕后 | TV `/aggregate_credits` 按人员聚合，演员 `roles[]` 有 `character`、`credit_id`、`episode_count`，幕后 `jobs[]` 有 `job`、`credit_id`、`episode_count`。每人还可有 `total_episode_count`。季级可用 `/season/{n}/aggregate_credits`，单集用 `/episode/{e}/credits` 区分本集演员、客串和幕后 |
| 人物详情及出演作品 | `id`、`name`、`also_known_as[]`、`profile_path`、`biography`、`birthday`、`deathday`、`place_of_birth`、`known_for_department`、`popularity`，日期和人物资料可能缺失。`external_ids.imdb_id` 可为空。`combined_credits.cast[]/crew[]` 以 `media_type`、作品 `id`、`credit_id` 映射，分别保留 `character`、`job`、`department` 和适用时的 `episode_count`。代表作按作品键归并，保留同一作品多角色、多职位。独立 `/movie_credits`、`/tv_credits` 可取得单类作品关系。`GET /credit/{credit_id}?language=zh-CN` 可按关系标识查详情 |
| 季和集 | `seasons[]` 的 `id`、`season_number`、`name`、`overview`、`air_date`、`episode_count`、`poster_path`、`vote_average`。季详情用 `(series_id,season_number)`，`season_number=0` 表示特别篇（若有）。季的 `episodes[]` 和单集详情含 `id`、`season_number`、`episode_number`、`name`、`air_date`、`runtime`（可空分钟）、`still_path`、`overview`、`vote_average`、`vote_count`、`crew[]` 和 `guest_stars[]`。请求路径用真实季号、集号，不使用数组位置。按集号排序，单集 ID 可作补充关联。可按需查 `/tv/{id}/episode_groups` 与 `/tv/episode_group/{group_id}` 处理上游明确提供的替代分组 |
| 合集 | 电影详情 `belongs_to_collection` 可为空，有值时含 `id`、`name`、`poster_path`、`backdrop_path`。`GET /collection/{id}?language=zh-CN` 返回 `id`、`name`、`overview`、图像路径和 `parts[]`。分部按作品卡片映射，`title/name` 与 `original_title/original_name` 可做兼容，优先保留给出的 `media_type`，电影合集电影条目可用 `movie` 兜底。以作品键去重，按产品需要选择上游顺序或发行日期排序，缺日期放最后 |
| 预告片 | 作品 `/videos` 的 `results[]` 含 `id`、`site`、`key`、`type`、`name`、`official`、`published_at`，有时含 `iso_639_1`、`iso_3166_1`。按受支持的视频站点识别 `key`，优先官方 `Trailer`，交给明确支持的外部视频入口。作品播放继续走源包 |

[TV 聚合演职员](https://developer.themoviedb.org/reference/tv-series-aggregate-credits) · [人物作品](https://developer.themoviedb.org/reference/person-combined-credits) · [季详情](https://developer.themoviedb.org/reference/tv-season-details) · [集详情](https://developer.themoviedb.org/reference/tv-episode-details) · [合集详情](https://developer.themoviedb.org/reference/collection-details) · [观看供应商](https://developer.themoviedb.org/reference/movie-watch-providers)

### 海报、剧照和标志

- 请求 `/configuration`，缓存 `images.secure_base_url` 及 `poster_sizes`、`backdrop_sizes`、`profile_sizes`、`still_sizes`、`logo_sizes`。图片 URL 拼接为 `imageBase.rstrip('/') + '/' + size + file_path`。例如默认 `https://image.tmdb.org/t/p/w500/example.jpg`，配置镜像后为 `https://images-proxy.example/t/p/w500/example.jpg`。尺寸从对应类型表选择，例如海报 `w500`、背景 `w780`、人物 `w185`、剧照 `w300`、标志 `w185`。宽度是像素，部分预设尺寸按高度，`original` 请求原图。原始 SVG 标志使用 `original`，公司和电视网详情的 `logo_path` 通常提供 PNG 路径。
- 作品返回 `poster_path`、`backdrop_path`，季含 `poster_path`，集含 `still_path`，人物含 `profile_path`。作品 `/images` 返回 `posters[]`、`backdrops[]`、`logos[]`，季或合集 `/images` 返回其可用图型，集 `/images` 返回 `stills[]`，人物 `/images` 返回 `profiles[]`。图片项读 `file_path`、`width`、`height`、`aspect_ratio`、`vote_average`、`vote_count`，`iso_639_1` 可为 `null`。选图时海报优先用户语言、背景优先无字图，标志可按中文、英语、无标签降级。`GET /movie/550/images?language=zh-CN&include_image_language=zh,en,null` 补齐英语和无语言标签。过滤仍为空时，可在需要时用不带语言的图片请求查看其他资产。
- 空路径、加载失败或损坏时显示相应类别占位，避免对空路径发请求。详情可先显示缩略图，原图在打开剧照时加载。缓存用图片基址、类型所选尺寸、文件路径作为键，图像失败不清空已经加载的资料。TMDB 的正常文件路径是相对图片基址的路径，自定义代理响应中出现绝对图片 URL 时，要单独制定允许的主机处理规则。[图片 URL](https://developer.themoviedb.org/docs/image-basics) · [图片语言](https://developer.themoviedb.org/docs/image-languages) · [电影图片](https://developer.themoviedb.org/reference/movie-images) · [单集剧照](https://developer.themoviedb.org/reference/tv-episode-images)

## 7. 状态、缓存、频控与署名

- 页面状态至少区分缺 Key、加载中、有数据、空结果与失败。已有数据刷新时保留数据并显示刷新状态。对搜索、切筛选、翻页、详情、季、人物分别维护查询快照和请求 ID，切换时取消旧任务，桥接无法立刻中止时拒绝旧响应回写。仅对应快照的响应可推进页号。配置保存成功后失效旧代缓存和在途响应，同一快照的并发请求可合并。
- 当前共享核心对首页、详情、季、合集使用 30 分钟内存 TTL，容量分别为 `1/64/64/32`，保存配置清除 TMDB 与 VOD 缓存。新增查询的建议缓存键包含配置版本、端点、类型/ID、语言、当前地区参数、确切筛选、排序及页号，缓存键中省略明文 Key。短时缓存热点榜单和搜索，配置及类型字典可以用更长时间，按使用条款管理落盘。错误和取消不做成功缓存。缓存新鲜度、期限和持久化是应用策略。[共享核心缓存](../../shared/crates/iris-core/src/tmdb_ops.rs) · [官方无 SLA 的说明](https://developer.themoviedb.org/docs/faq)
- 官方已停用旧版 40 次/10 秒限制，现说明防爬上限约在每秒 40 次量级且可能变更。客户端使用共享的低并发队列、输入防抖和结果缓存。收到 `429` 时暂停同凭据队列，按 `Retry-After`（若有）等待。缺头时做带抖动的有限指数退避，可取消并合并重试。DNS、超时、`502/503/504` 可少量重试幂等 GET，耗尽后保留已有页面。`401/403` 引导核对凭据及 API 主机，`400/422` 检查筛选输入，`404` 区分资源失效、基础地址错误和不可用的附属资源。TMDB 错误常包含 `status_code` 和 `status_message`，代理可能返回别的格式。按 HTTP 状态与端点解码，并保留可展示的脱敏错误类别。[频率限制](https://developer.themoviedb.org/docs/rate-limiting) · [错误码](https://developer.themoviedb.org/docs/errors)
- 非商业用途按 TMDB 条款署名可免费使用。商业用途向 TMDB 获取相应许可。About/Credits 使用官方批准的 TMDB 标志，标志弱于应用主标识，保持获准的颜色和比例，链接到 `https://www.themoviedb.org`，醒目展示原文 **“This product uses the TMDB API but is not endorsed or certified by TMDB.”**。如果展示观看供应商数据，同时署名 **JustWatch**，保留上游分地区的观看信息链接。[TMDB FAQ](https://developer.themoviedb.org/docs/faq) · [标志和署名](https://www.themoviedb.org/about/logos-attribution) · [JustWatch 署名要求](https://developer.themoviedb.org/reference/movie-watch-providers)

## 8. 已提交接点、并行实现和验收

| 状态 | 接点和可复用行为 |
| --- | --- |
| 已提交，共享 Rust | `build_tmdb_request`、`tmdb_image_url`、`fetch_tmdb_home_feed` 已有鉴权、图片拼接及五组首页榜单。`test_tmdb_connection` 请求 `/configuration`，当前以成功解码 JSON 判定成功。`fetch_tmdb_detail` 已拼附加详情，`fetch_tmdb_season_detail`、`fetch_tmdb_collection_detail` 负责季和合集。当前分级回退地区次序为配置地区 → US → 任一地区，供应商回退 US 且按名称去重，未映射 `ads`、`link`、`provider_id`，若要宣称指定地区可用须先补齐地区标识。构造器仍以点号及长度识别 Read Access Token，图片绝对 URL 直接透传，网络允许重定向。第 1 节的主机校验和本节错误分类需另验。现有首页对趋势发送 `page=1`，官方趋势参数表仅声明 `language`。[请求与列表](../../shared/crates/iris-source/src/tmdb.rs) · [详情实现](../../shared/crates/iris-source/src/tmdb_detail.rs) · [核心配置与缓存](../../shared/crates/iris-core/src/tmdb_ops.rs) |
| 已提交，分类 | `site_home("tmdb")`、`site_list("tmdb", category_id, filters, page)` 进入 `tmdb_catalog_home`、`fetch_tmdb_catalog`。目前只接类型、出品地、年份区间和排序四组。纪录片只走电影，TV 预设默认排除 `16,99,10764,10767`，高分和发行日期排序有客户端最低票数。按第 3 节扩展前需要保留已有偏好的兼容映射。通用 `search_site` 仍走活动源包，资料搜索应有独立接点。[分类实现](../../shared/crates/iris-source/src/tmdb_catalog.rs) · [核心接点](../../shared/crates/iris-core/src/vod_ops.rs) |
| 已提交，Android 与桌面 | Android 的 `IrisTmdbOps` 负责保存/测试、首页、作品、季、合集及来源跳转，`IrisCatalogOps` 负责分类。沿用 UniFFI `tmdb_home_feed_json`、`tmdb_detail_json`、`tmdb_season_detail_json`、`tmdb_collection_detail_json`。桌面使用 `iris_desktop_tmdb_*` 的 `{ok,data,error}` 封装和 `CoreBridge::loadTmdb*Async` 回调，通过请求身份关联当前页面。Android 现有切换可取消 Job，TV 与桌面仍需各验过期回写及返回路径。[Android 状态](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisTmdbOps.kt) · [Android 分类](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisCatalogOps.kt) · [UniFFI](../../shared/crates/iris-ffi/src/lib.rs) · [桌面 ABI](../../apps/desktop/rust/src/desktop_abi.rs) · [桌面桥](../../apps/desktop/cpp/CoreBridgeVod.cpp) |
| 未合并，`D:/Projects/app/Irisoptic` 的追剧聚合 | `shared/crates/iris-source/src/tmdb_hub.rs::fetch_tmdb_drama_hub_feed` 已并发组合周趋势、在播、院线、电影和 TV 高分、综艺、电影和 TV 纪录片、待映。同文件的 `merge_top_rated_cards`、`merge_by_popularity_cards` 可复用。`shared/crates/iris-core/src/tmdb_hub_ops.rs::tmdb_drama_hub_feed` 和 `tmdb_drama_hub_feed_json` 已接缓存和桥层。`shared/crates/iris-model/src/hub.rs::HubCard` 提供合并键和扩展元数据。 |
| 未合并，同工作树的人物详情 | `shared/crates/iris-source/src/tmdb_person.rs::fetch_tmdb_person_detail` 使用 `combined_credits,external_ids`，代表作去重后依票数排序，出演和幕后按日期降序。`shared/crates/iris-core/src/tmdb_hub_ops.rs::{tmdb_person_detail,tmdb_person_detail_json}` 已接缓存。两条未合并链均有 `shared/crates/iris-ffi/src/lib.rs` 的相应 JSON 方法，Android `apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisHubOps.kt::{refreshDramaHubFeed,openTmdbPersonDetail}`，以及桌面 `apps/desktop/rust/src/hub_abi.rs` 的 `iris_desktop_tmdb_drama_hub_feed`、`iris_desktop_tmdb_person_detail` 和 `apps/desktop/cpp/CoreBridgeHub.cpp` 的对应异步方法。 |

基线已有本地 mock 检查覆盖请求构造、缺 Key、Discover URL 和页数、首页部分失败、电影详情附加块、TV 聚合演职员、季和合集。Android 状态有缺 Key 后保存刷新以及详情/合集/季回退和找片源测试，桌面 ABI 有配置回读与缺 Key 检查。未合并目录另有 `shared/crates/iris-core/src/tmdb_hub_ops_tests.rs` 的人物缓存与聚合降级样本。此处的本地样本用于验证代码和字段映射，仓库基线未找到专项实机报告。[源层测试](../../shared/crates/iris-source/src/tmdb_detail_tests.rs) · [分类测试](../../shared/crates/iris-source/src/tmdb_catalog.rs) · [核心测试](../../shared/crates/iris-core/src/tmdb_ops.rs) · [UniFFI 测试](../../shared/crates/iris-ffi/src/tests.rs) · [Android 状态测试](../../apps/android/feature-state/src/test/kotlin/app/irisoptic/featurestate/IrisFeatureStateTest.kt) · [桌面 ABI 测试](../../apps/desktop/rust/src/desktop_abi.rs)

```bash
cargo test -p iris-source --offline tmdb
```

扩展开发用 mock 接入同一共享层，逐项比较发出的 path、解码后的 query、头部和归一化模型。验收应包含 `CN` 发行市场与 `KR` 作品原产地共存、TV 只发自己的字段、两个数字同号的电影和 TV 同时存在、`2|3` 序列编码、分级和供应商缺失、字幕图/剧照缺图、特别篇季号 `0`、附加块缺失、连续切筛选响应乱序、分页重复、`429` 和跳转前后凭据隔离。发版前仍需持用户批准的测试配置核对当前中国大陆覆盖、多值排除和数字 TV 状态映射、各端取消与恢复、片名词库冷启动和权限范围。
