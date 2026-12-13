# 电视 IPTV 工程开发手册

用户在「电视」中添加一个或多个订阅。首次添加加载目录，后续进入、切源和冷启动使用各自已保存的目录，只有手动刷新才重新下载该源目录。频道成功出画后记录其源和频道，离开再进入时恢复。页内与全屏共用同一个电视播放会话，全屏也能选源、分组、频道和线路。节目单和台标可缺，电视观看记录仅保存在本机。 [产品行为](../product-behavior.md)

## 实测依据与交付基线

| 样本 | 已验证 | 用于验收的反例 |
| --- | --- | --- |
| 范明明 IPv6 M3U + XMLTV | M3U GET 200，25,215 B，解析出 4 组、82 台、82 条线路。`CCTV-1综合` 有 `tvg-name=CCTV1` 与台标，缺 `tvg-id`。XMLTV GET 200，约 6.27 MB，有 117 台和 35,341 个节目。 | XMLTV 用当前名称规则命中 35/82。按 `tvg-name` 点查 ID 可命中 52/82，但 `CCTV-5体育` 与 `CCTV-5+体育赛事` 共用 `CCTV5`。一次台标请求超时。目录声明了回看模板，运营商媒体与回看未请求。 |
| iptv-org 美国目录 / BATV | 74 组、1,514 台。BATV 官方页面指向相同的 master，GET master、variant、TS 均 200，下载片段后用本机 libmpv 解出一帧 416×234 PNG。 | 源中 `1080p` 与频道 ID 后缀 `@SD` 均保留为来源数据。实际档位由播放器从 master 选择。 |
| iptv-org 香港目录 / RTHK TV 31 | 7 组、18 台。该次网络下 master、variant、TS 均 200，下载片段解出一帧 432×243 PNG，选中的 variant 声明 426×240。 | 保留发行方的地区限制。探针 PNG 尺寸只代表该次输出。两份 iptv-org 目录声明了同一个美国 `.xml.gz` 节目单，区域及频道匹配待验证。 |
| Guovin TXT / qist TVBox | TXT GET 200，现有解析器给出 40 组、610 台、1,634 条候选，365 台有多线路。qist 配置 GET 200，识别 4 个 `lives`，其中 `proxy`、`Live` 路径无扩展名。 | TXT 更新说明中的时间戳和 URL 被旧解析器计为频道。另有返回 200 的 HTML 页面恰好包含 `,#genre#`，以及 404 的目录地址。TVBox 样本只读取配置及单独核验的 M3U。 |

BATV 和 RTHK 的验证在 Windows 11 使用已下载单片段、软件解码、无 UI 和无音频输出。四份 HLS 清单样本均被 IPTV 目录解析拒收。完整实时 HLS 会话、应用呈现首帧、换台延迟与手机／TV 真机仍待验收。目录里的链接及台标有各自的发行条件。 [数据实测与数据指纹](../tv-source-data-research.md) [播放状态调研](../tv-playback-research.md) [iptv-org 许可说明](https://github.com/iptv-org/iptv#legal)

下文以已提交 `5f9f602` 为实现基线。「拟补」指本文给出的内部数据契约和验收目标。TVBox、TXT 及 `tvg-*`、回看标签属于社区方言。HLS 采用 RFC 8216 的清单语义，XMLTV 的字段和时间格式以 XMLTV DTD 为准。格式识别无统一 IPTV 服务版本，`#EXT-X-VERSION` 是 HLS 协议版本。 [HLS RFC 8216](https://www.rfc-editor.org/rfc/rfc8216) [XMLTV DTD](https://github.com/XMLTV/xmltv/blob/master/xmltv.dtd) [TVBox 实现调研](../archive/tvbox-implementation-research.md) [Kodi IPTV Simple 方言](https://github.com/kodi-pvr/pvr.iptvsimple/blob/Omega/README.md)

## 多订阅导入与数据契约

入口接收用户提供的 HTTP(S) 地址，可扩展到粘贴文本、显式选择本地文件及手动添加单频道。URL 导入先 `GET` 取字节，用最终响应 URL 做基址，按正文判型，预览源名、组成、频道数和可定位的告警，再提交有效源与首份目录快照。已有目录从设置迁移为独立订阅，恢复记录从首帧成功后开始生成。TVBox 父订阅可带多个子源，每个 `lives[].url` 有独立刷新状态。批量导入允许逐子源提交，失败项可单独重试。直接媒体使用显式单频道入口。目录、台标和节目单通常通过各源地址使用 GET，源要求权限时带该用户授权的凭据。401/403 保留状态并显示原因。用户可自选可达的公网或局域网主机。

| 拟补记录 | 字段和语义 |
| --- | --- |
| 订阅与快照 | `source_id` 为客户端分配并跨刷新持久化的不透明字符串，`parent_source_id?` 标识 TVBox 父配置。`display_name` 为字符串，`input_ref` 为 URL、导入文件引用或直连配置，`format` 为枚举。`final_base_url?`、`etag?`、`last_modified?` 为可空字符串。`fetched_at_ms` 与 `declared_updated_at_ms?` 分别记录客户端采集和可解析的源自报时间。`revision` 标识该源的快照版本。 |
| 分组和频道 | `group_key` 与 `channel_key` 是源内稳定键。频道至少含非空 `display_name` 和一个通过格式校验的线路。`tvg_id?`、`tvg_name?`、`logo_uri?`、`channel_number?`、`language?`、`region?` 是独立可空字符串。频道号保留前导零或子频道号，组缺省使用「默认分组」。 |
| 线路 | `line_key` 为频道内键，`uri` 为字符串，`headers` 为 `{name,value}` 列表，缺省 `[]`。`label?`、`format_hint?` 可空。播放提交键至少含 `(source_id, channel_key, line_key)` 和播放请求代次。 |
| EPG 引用 | `epg_ref?` 内含地址和已识别的格式标记，显式配置优先于订阅声明。节目 ID 属于该源所用节目单，匹配以后存 `{source_id, channel_key, guide_revision, epg_channel_id}`。 |
| 回看 | `catchup?` 为源或频道的可空能力声明，详情见回看小节。字段里的 `?` 表示缺失可空，空字符串规范化为缺失。时间统一用 `i64` Unix 毫秒，数量、序号和媒体时长分别用对应类型。 |

目录用数组保持源内顺序，协议层没有分页。客户端按 `(source_id, group_key)` 建索引并虚拟化频道列表。默认保留各源、各组、频道与候选的首次出现顺序。查询和分组切换只生成视图。缺字段可显示默认文案，地区编目信息、实际可播地域、音轨语言以及实际分辨率独立记录。 `Business;Documentary` 首版保留原样，数字选台采用唯一明确的频道号，冲突时让用户选择。

### 按正文分流

| 输入 | 处理方式与反例 | 基线情况 |
| --- | --- | --- |
| IPTV M3U | UTF-8，兼容 BOM 与 CRLF。`#EXTM3U` 头解析 `x-tvg-url`，兼容已确认的 `url-tvg`／`tvg-url` 别名。以引号外第一个逗号切分 `#EXTINF` 的属性和显示名，后续 URI 为线路。组名优先取 `group-title`，也接受 `#EXTGRP`。频道名保留逗号，空 `tvg-id` 与空台标转 `null`。源头回看及各条目的扩展字段独立解析。 | `live.rs` 保留 `group-title`、`tvg-id`、`tvg-logo` 和两种 VLC 头，`tvg-name` 仅用于标题后备。遗漏频道号、`#EXTGRP`、EPG/回看声明等，判型与解析标签的大小写处理不一致，URI 保留原文。 |
| TVBox 分组 TXT | `组名,#genre#` 建组，`频道,地址` 按首个逗号切。只在已识别方言按约定解释 `#` 备线、`$` 线路标签，保留 URI 片段、转义和查询串。识别已知更新时间行并保存其时间，未知行可告警。使用行结构及合法 URI 校验，拒绝正文含 `,#genre#` 的 HTML。来源确认编码之后可选 GB18030。 | `is_tvbox_txt` 目前只查标记子串，解析无条件按 `#` 拆线路，以组和名字拼接重复行。 |
| TVBox JSON `lives` | 只解析 `lives[]` 数据。各 `name/url/epg` 字符串按父配置最终 URL 解相对地址。有 `channels[].urls` 的内联条目直接映射组和频道，多条 `urls` 留在其频道内。子列表无扩展名也按正文判断。处理 `lives` 数据时跳过 `sites`、`spider`、`parse` 及 `proxy://` 等执行入口。 | `parse_config_document` 可预览 `lives[].url` 和相对 `epg`。内联 `channels[].urls` 被扁平化为单独入口，子项可能把实际媒体当目录。 |
| HLS master／media | 优先识别 `#EXT-X-STREAM-INF`、`#EXT-X-I-FRAME-STREAM-INF` 等 master 标记，或 `#EXT-X-TARGETDURATION`、`#EXT-X-MEDIA-SEQUENCE` 等 media 标记。HLS 的 `#EXTINF` 是分片时长（秒），清单与最终分片交给播放器，master 的 variant 是同一线路的码率档位。把 master 或 media 粘到订阅入口时引导直连。 | 基线识别 `#EXT-X-TARGETDURATION`、`#EXT-X-STREAM-INF`，已能拒绝本次实测的 master 和 media。 |
| 本地文件／未知正文 | Windows 文件对话框和 Android 文档选择器传字节给共享解析。文件优先支持绝对媒体和台标 URI。Windows 有授权的目录可做相对基址，Android 单个 `content://` 授权无法推导兄弟文件访问权。空目录、HTML、未知格式和无一条合法线路给明确结果。 | Android 和 Windows 的电视解析桥接当前接受 HTTP(S) 或直接文本。Windows 路径字符串会当正文，Android 电视状态没有专用文件导入入口。 |

兼容解析需用同一组判型与消费规则，`#EXTINF` 后遇到新条目或 EOF 时丢弃无 URI 的 pending 项并给行号。分流保持正文、基址、告警和目录元数据一起返回。HLS 解析交给播放引擎，内含相对 variant、分片、密钥、初始化分片与音轨均以各自所在清单基址解析。 [现有 M3U/TXT 解析](../../shared/crates/iris-parse/src/live.rs) [TVBox 基线入口](../../shared/crates/iris-parse/src/config.rs) [HLS 文本规则](https://www.rfc-editor.org/rfc/rfc8216#section-4.1)

### 源内身份与线路去重

1. 在单一源内分配稳定键，优先用源自身稳定分组 ID 和频道 ID，缺少时采用持久化匹配表。频道可按组内唯一且可靠的外部 ID，或方言明确的备线关系进行同一性匹配。`tvg-id` 原值继续给 EPG 使用，只有在源内唯一且可信时才作为频道身份的匹配线索。组移动时仅在较强身份明确、且只对应一条记录时迁移旧键。
2. 不同源或不同组的同名台保留。同一组有不同 `tvg-id` 的同名条目生成两条频道。无 ID 的普通重复显示名缺少足够依据时保留两条，只有 TXT 方言明确把组内重复行定义为同台备线时才合并。刷新按稳定 ID 或唯一的组、名称与辅助线索复用旧键。遇到冲突时保留用户以前的观看键，显示该频道无法恢复并允许重选。行号、线路下标和带签名的播放 URL 只适合作为当前快照的定位信息。
3. 保持候选原序，仅当解析后的媒体 URI 及规范化请求头等价时删除重复线路，保留首条。头字段名按 ASCII 不区分大小写，值与多值顺序遵循头语义。URI 查询串、参数顺序、大小写与原始转义按上游要求保留。同 URL 不同请求头仍可能是两条有效线路。若无稳定线路标识且地址变化，允许同台从默认线路重试。旧解析按组和显示名合并所有同名台，也会累积相同候选。 [源模型](../../shared/crates/iris-model/src/lib.rs) [基线合并逻辑](../../shared/crates/iris-parse/src/live.rs)

### 媒体 URI、请求头和台标

- HTTP(S) 用于获取目录和节目单。媒体线路可以是 HLS、直接媒体等由播放引擎支持的 URI。按目标设备和引擎实际支持的 scheme、容器与编解码宣告能力。`udp://`、`rtp://`、`rtsp://`、IPv6 组播等依赖设备网络和播放器配置，逐端验收。URL 无后缀时可结合响应类型和引擎识别。共享 `iris-source::is_direct_media_url` 是点播常见后缀速判，会漏掉无后缀 HLS、`.ts` 和非 HTTP 媒体，IPTV 判型使用自己的规则。 [共享媒体识别](../../shared/crates/iris-source/src/resolve.rs)
- 现有 `#EXTVLCOPT:http-user-agent=` 和 `http-referrer=` 分别进入线路 `User-Agent`、`Referer`。TVBox 的 `@Referer=` 等内联头、管道符后缀、配置中的 `header`／`ua` 按明确方言适配。共用解析之前要检查分隔符在查询值中的字面出现。建议头合并顺序为本次媒体请求的线路覆盖订阅的媒体默认值，最后补播放器默认值。校验头名和值，拒绝换行，按源和地址作用域发送敏感头。分开保存目录、媒体、EPG、台标请求头。新媒体清除上一线路的头，跨源跳转和 HLS 子请求都按显式授权的目标范围决定头传递。需要完整权限的流遇到 401/403 时显示失败。 [现有解析](../../shared/crates/iris-parse/src/live.rs) [TVBox 内联头实现](../../shared/crates/iris-source/src/resolve.rs)
- 台标优先用已配置的频道台标，再用 M3U `tvg-logo`，可选用唯一匹配的 XMLTV `<icon src>`。图标 URI 按其声明所在文档基址解析。TXT 无台标可直接显示文字或默认图标。图片单独限大小、按 URI 和访问上下文缓存，可在短期失败后重试。404、超时或损坏图片不阻塞目录、节目单和播放。日志保留源 ID、失败阶段、状态码，URL 中的凭据和请求头值不写入日志。 [XMLTV 台标定义](https://github.com/XMLTV/xmltv/blob/master/xmltv.dtd) [台标超时样本](../tv-source-data-research.md)

## XMLTV 获取、匹配和回看

1. EPG 下载与目录更新分开，地址优先「用户为此源显式指定」→「`lives[].epg`」→「M3U 头的 EPG 地址」。列表宣告多个地址时保留原序和警告，由该源选择一个可用的节目单，无法确认归属时显示无节目单。地址可替换为用户自选主机。先由 HTTP 层解开 `Content-Encoding: gzip`，再按响应字节的 gzip magic `1f 8b` 判断是否有 gzip 文件载荷。限制传输和解压后的字节，截断、CRC 错误、膨胀超限分别报错。`.xml.gz` 后缀下收到纯 XML 仍可按正文解析，200 HTML 应拒收。带 `{name}`／`{date}` 的 JSON EPG 属于独立社区协议，未适配时不给 XMLTV 解析器。 [gzip RFC 1952](https://www.rfc-editor.org/rfc/rfc1952) [HTTP Content-Encoding](https://www.rfc-editor.org/rfc/rfc9110.html#name-content-encoding)
2. 流式读取 `<tv>`、`<channel id>` 与 `<programme channel>`。保留 `display-name` 列表，`title` 必填用于展示、`desc` 可空。`start` 映射 `start_ms`，`stop` 映射 `end_ms`。DTD 允许缺 `stop`，基线跳过缺失、无法解析或 `stop <= start` 的节目。拟补首版沿用这条可查询区间规则，统计跳过数。DTD 允许多种时间精度及缩写。基线支持 12/14 位、`±HHMM`、`Z`／`UTC` 与省略时区（UTC）。无时区只有在用户明确为缺陷源设置固定偏移时才覆盖。有显式偏移者按输入解析。内部一律用 UTC 毫秒，展示时转本机时区。XML 解析仅使用本地数据，禁止加载外部实体。 [XMLTV DTD](https://github.com/XMLTV/xmltv/blob/master/xmltv.dtd) [基线时间解析](../../shared/crates/iris-parse/src/epg.rs)
3. 在本源及本次节目单内，依次尝试显式映射到存在的 ID、精确 `tvg-id`、唯一且无冲突的 `tvg-name`（可匹配 XMLTV ID 或名称）、唯一规范化显示名。名称只做大小写和空白归一，保留 `+`、频道数字及地区等区分符号。不同频道争用相同的弱匹配结果或同一名称指向多个 XMLTV ID 时留空并给冲突信息。确认是同台分组副本才复用。强键重复并且上游身份无法确认时交由显式映射。参考真实 `CCTV5` 冲突。基线 `match_epg_channel` 支持精确 `tvg-id` 和唯一显示名，未检查整个源内的弱匹配争用。 [XMLTV 匹配实测](../tv-source-data-research.md#xmltv-关联) [基线匹配函数](../../shared/crates/iris-parse/src/epg.rs)
4. 按 EPG ID 建索引，以 `(start_ms,end_ms)` 排序，去掉完全重复节目信息。`now` 使用 `[start,end)`。无缝下一档在前一档 `end` 即进入当前。重叠记录可沿用基线的最早开始项，开始时间相同可取较早结束项并统计冲突。`next` 取当前时刻之后最早的节目。节目单可单独缓存，记录采集时间与该频道覆盖末端，过期时原节目历史仍可用，当前栏按有效时间查询。刷新失败时仅复用同源、同 EPG 端点配置的上次成功结果。更换节目单地址后旧映射失效。Android 与 Windows 统一消费共享查询结果。 [基线查询与测试](../../shared/crates/iris-parse/src/epg.rs) [客户端区间差异](../tv-source-data-research.md#当前实现与缺口)

### 回看能力

`CatchupCapability { template: Option<String>, window_hours: u32, authorized: bool }` 及 `can_catchup_program` 已在共享 core 实现。已结束（`end_ms <= now_ms`）、已授权、模板非空、窗口大于零且 `0 <= now_ms - end_ms <= window_hours × 3_600_000` 时才通过。正常直播、HLS 滑动窗口时移、按节目归档回看为独立能力。基线没有从订阅映射回看字段，也没有已接通的回看播放入口。 [现有能力与边界测试](../../shared/crates/iris-core/src/live_ops.rs)

拟补字段可保留 `mode?`、`template?`、`window_hours?`、`authorized`（默认 `false`）与字段来源。对识别的 Kodi 方言，将 `catchup`、`catchup-source`、`catchup-days` 映射到模式、模板与窗口，天数乘 24 小时并验证范围。显式频道声明可覆盖源默认值。提供方模板明确时间单位、时区、占位符和使用权限后再启用。按该方言安全替换白名单占位符，校验最终 URI，沿用已授权的线路头。只有头里有模板但缺有效窗口或授权、只存在历史 EPG、节目仍在播、窗口过期、遇到 `401/403` 或模板未知时保持回看不可用。测试表覆盖刚结束和刚越界，实际模板渲染单独验收。 [Kodi 回看及格式化字段](https://github.com/kodi-pvr/pvr.iptvsimple/blob/Omega/README.md#catchup-format-specifiers)

## 手动刷新、缓存与失败恢复

| 事件 | 约定 |
| --- | --- |
| 第一次导入 | 按源取字节、解析、校验、预览，验证后原子保存订阅和首份有效快照。首次失败保留编辑／重试输入，当前已配置源和播放均可继续使用。 |
| 进入、切源、前后台切换 | 从持久化快照读该 `source_id` 的分组与 EPG，分别维护 `browsing_source`、`playing_request` 与本机上次成功记录。切换浏览源时继续原频道，用户确认换台才换媒体。 |
| 手动刷新 | 请求携带 `source_id + generation + config_revision`，每源仅最新代次可提交。可以取消旧网络与解析任务，已经返回的旧回调也要检查三元组。服务支持时用 `If-None-Match`（优先）与 `If-Modified-Since`，304 继续使用同源快照并更新验证时间。 |
| 200 有有效新目录 | 临时构建快照、身份映射、字节数/频道数及告警。事务内检查源仍存在且代次有效，整体写入目录、条件请求验证器和版本，提交后再发布内存状态。EPG 跟随自己的请求代次、地址与目录 revision 提交，避免慢 EPG 阻塞目录。 |
| 坏源 / 空目录 / 超时 / 存储错误 | 保留该源的最后成功快照、验证器和观看记录。状态区显示最后成功时间及本次错误，为从未成功的源显示空目录和重试。把 401/403、404/503、超时、大小超限、未知格式和无有效频道区分。当前播放在目录刷新期间继续。分组和频道消失时清除失效的浏览位置，引导重新选台。 |
| 旧响应迟到 | A 的结果仅能提交给仍有效的 A 代次。用户切到 B 时 A 的有效后台提交可以更新 A 的持久化快照，但只在 `browsing_source == A` 时发布到当前视图。取消、编辑、移除或更新代次后丢弃对应旧响应，含失败和 EPG 回包。 |

超时参数单位使用毫秒，初始值可沿用现有 Android `8_000`、桌面远程文本 `10_000`，目录和 EPG 分别配置连接、总耗时和读取字节上限，压缩文件另限解压字节。实测 XMLTV 约 6.27 MB，复用网络层之前应检查实际文本或字节上限。缓存目录和 EPG 可跨重启复用，刷新状态保留同源，按需加载台标。订阅地址带用户凭据时使用客户端凭据存储及逻辑引用。条件请求验证器只用于同一地址及授权作用域。目录保存线路描述，开始新播放时按源约定解析实际 URI。到期的播放链接提示用户手动刷新相应目录。无需为导入预探测全部线路。 [HTTP 条件请求](https://www.rfc-editor.org/rfc/rfc9110.html#name-conditional-requests) [Android I/O 边界](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisLiveCastOps.kt) [Windows I/O 边界](../../apps/desktop/rust/src/desktop_extra_abi.rs)

## 页内、全屏与首帧提交

- **进入电视页。** 无源时走新增流程。已有成功记录时按 `(source_id, channel_key)` 查本机快照，恢复到直播时刻，优先尝试可识别的上次成功线路。源缺失、频道消失、缓存地址失效或播放器报错时保留上次成功记录，允许原位重试或换台、换源。已有安装的旧订阅照常列出。遇到旧版 Rust 记录的分组名、频道名和线路下标时，只在匹配唯一的场景作为候选，待再次出画后生成新记录。
- **确认换台。** 页内和全屏共享频道目录和播放器所有者。改变布局、显示/关闭面板时复用播放会话及输出，保持音频唯一。确认选择时生成 `play_request_id` 和本次线路 `attempt_id`，立刻停旧声、取消旧准备，加载该频道选中的线路与头。换台期间保持全屏及当前尝试。按候选列表有限尝试同台备线，授权错误直接反馈用户。定时器、I/O、状态事件都带代次。
- **状态与落库。** `Idle → Loading → FirstFrameConfirmed`，也可从 `Loading` 到 `Failed/Cancelled`。仅当前请求和线路的首次真实视频呈现事件可确认，且用同一串行状态更新处理错误、取消和首帧竞态。事务保存 `source_id`、`channel_key`、`group_key`、`line_key?`、`confirmed_at_ms`，使全局最后成功源和按源记录共享这一次提交。落库失败保留旧记录并标注保存状态，允许针对当前已确认请求重试。请求发出、超时、目录默认项、旧帧报告、HLS HTTP 200 和回看节目浏览均不得写入成功记录。明确支持纯音频频道后才使用独立的音频输出启动确认。直播记录跳过点播历史。
- **焦点及退出。** TV 遥控器可访问画面全屏动作、源、组、台和线路。进入面板定位播放中的稳定频道键，方向键移动焦点并浏览，确认才提交。失败时保留目标行供重试，成功后可关闭面板。返回先关面板，再退全屏并把焦点恢复至当前频道，离开电视页才停止播放。手机／平板覆盖横竖屏与分屏，Windows 覆盖键盘、鼠标和 Esc，均复用同一会话。 [恢复、失败及全屏现状](../tv-playback-research.md)

### 客户端与渲染接点

| 层 | 已提交与接点 | 拟补及判断依据 |
| --- | --- | --- |
| 共享 core / UniFFI | `IrisCore::parse_live_playlist(&str)` 返回 `Vec<LiveGroup>`，`parse_xmltv_guide(&str)` 返回 `EpgGuide`。`FfiLiveStreamCandidate` 含 `url` 与 `headers`，`FfiEpgProgram` 含 `i64 start_ms/end_ms`。`remember_last_live_channel`／`get_last_live_channel` 仅共享 Rust 可调用，设置键 `live.last_channel.<source_id>` 保存 `{source_id,group,channel,line_index}`。 | 实现字节和基址导入、持久化按源快照、带稳定键的 DTO、EPG 查询和原子记忆入口。Windows C ABI、Android UniFFI 消费同一共享契约。 [core](../../shared/crates/iris-core/src/live_ops.rs) [UniFFI 方法](../../shared/crates/iris-ffi/src/lib.rs) [UniFFI 类型](../../shared/crates/iris-ffi/src/live_types.rs) |
| Android 手机／平板与 TV | `IrisLiveCastOps.loadLiveChannels` 取消前一个 `liveJob`，用阻塞 HTTP 取文本后调用 UniFFI。当前选择和回包缺少源归属，EPG 失败可能沿用旧 guide。`playLiveChannel` 生成带头的 `PlaybackLaunchSpec.requestId`，现有主路径取第一条线路。 | 在 `IrisAppViewModel` 与 `IrisLiveCastOps` 维护同一个电视会话，向页内和全屏暴露源快照、选台和确认输出事件。应用数据库位于 `filesDir/irisoptic.db`，已有配置直播源和自定义直连设置可迁移。 [状态接点](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisLiveCastOps.kt) [ViewModel](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisAppViewModel.kt) [数据库初始化](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisCoreProvider.kt) |
| Android Media3 / mpv | Media3 有 `onRenderedFirstFrame`，现有快照的 `hasRenderedFirstFrame` 在 `STATE_READY` 也会置位，mpv 的 `FILE_LOADED`、`VIDEO_RECONFIG` 等也能置位。 | Media3 用 `AnalyticsListener.onRenderedFirstFrame` 的 `EventTime`、媒体项/period 身份和 active output 核对当前请求，重新绑定 Surface 产生的重复帧只确认一次。Android mpv 为实际 Surface 输出增加关联信号并验证库版本支持。缺少可靠信号时只展示播放状态，延后该引擎的成功记录提交。 [Media3 AnalyticsListener](https://developer.android.com/reference/androidx/media3/exoplayer/analytics/AnalyticsListener) [Media3 引擎](../../apps/android/player/src/main/kotlin/app/irisoptic/player/exo/ExoPlayerEngine.kt) [mpv 引擎](../../apps/android/player/src/main/kotlin/app/irisoptic/player/mpv/MpvPlayerEngine.kt) [共享控制器](../../apps/android/player/src/main/kotlin/app/irisoptic/player/engine/UnifiedIrisPlayerController.kt) |
| Windows Qt / C ABI | `iris_desktop_parse_live_playlist` 返回 `{ok,data:[{name,channels:[{name,url,group,logo,epg_id,urls}]}]}`，线路头未带出。`iris_desktop_parse_xmltv_guide` 返回 `{ok,data:{channels,programs}}`。Qt 的 `loadLivePlaylistAsync`、`loadXmltvGuideAsync` 信号缺源和请求号。 | C ABI 在迁移期保留 `url`／`urls`，并输出结构化 `streams`、源与版本。Qt 回调携带请求令牌，播放统一走 `MpvVideoItem` 结构化头入口。自定义目录从 `desktop_custom_live_playlist_v1` 迁移。 [Rust ABI](../../apps/desktop/rust/src/desktop_extra_abi.rs) [Qt 桥接](../../apps/desktop/cpp/CoreBridgeExtras.cpp) [头与加载逻辑](../../apps/desktop/cpp/MpvVideoItem.cpp) |
| Windows libmpv 渲染 | `loadfile replace` 重用 mpv。`MpvRenderer` 用 `MPV_RENDER_UPDATE_FRAME` 调度渲染，`MpvVideoItem` 可在 file-loaded 路径告知 `playing`。 | 用媒体代次关联 load 和渲染，确认新媒体输出已实际渲染至可见目标。清除旧队列，过滤仅 redraw、尺寸变化、黑底和无视频帧。库支持时核对 `NEXT_FRAME_INFO` 的 `PRESENT`／`REDRAW`，再验证 Qt 帧呈现的时序，只有关联后的渲染与媒体事件才可确认这次请求。HDR 独立窗口如参与交接，也需产生同一协议的首帧和停止旧输出的事件。 [Qt 渲染](../../apps/desktop/cpp/MpvRenderer.cpp) [libmpv 渲染 API](https://github.com/mpv-player/mpv/blob/master/include/mpv/render.h) [HDR 接点](../../apps/desktop/cpp/NativeHdrPlayer.cpp) |

### 并行工作树核对

`D:/Projects/app/Irisoptic` 的提交仍是 `5f9f602`。其中未合并的 Android `IrisLiveCastOps.kt::loadLiveChannels` 已移除回退到旧配置的 `previewConfigUrl` 探测，读 `liveSources`，其余改动包含投屏断开。共享 `iris-parse/src/live.rs`、`iris-parse/src/epg.rs` 和 `iris-core/src/live_ops.rs` 的 IPTV 实现沿用基线。原 `iris-parse/src/config.rs` 与 `iris-core/src/config_ops.rs` 在 WIP 已移除，TVBox `lives` 静态导入需要接到新的电视订阅入口。`iris-ffi/src/lib.rs` 仍导出 `parse_live_playlist` 和 `parse_xmltv_guide`。桌面 WIP 的 `desktop_extra_abi.rs::iris_desktop_parse_live_playlist` 仍只导出 URL 数组，`CoreBridgeExtras.cpp::loadLivePlaylistAsync/loadXmltvGuideAsync` 的回包仍缺请求归属。WIP 的 Android `ExoPlayerEngine.kt::onRenderedFirstFrame` 和 `MpvPlayerEngine.kt` 的宽松首帧状态仍需按上表补严格确认。新出现的 `net_live_ops.rs` 与桌面 `live_abi.rs` 面向平台直播，可继续从现有 IPTV 方法扩展。 [同路径基线的共享入口](../../shared/crates/iris-core/src/live_ops.rs) [Android 基线](../../apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisLiveCastOps.kt) [Windows ABI 基线](../../apps/desktop/rust/src/desktop_extra_abi.rs)

## 脱敏输入示例

以下输入分别给独立配置入口，`example.invalid` 表示示例主机。本地回归使用自建测试服务替换这些地址。M3U 引用 `/tv/line/main` 没有扩展名，可以返回 HLS master，`/assets/guide.xml.gz` 作为独立 EPG。线路标签、`tvg-name`、相对基址和回看字段对应拟补解析行为。

```m3u
#EXTM3U x-tvg-url="/assets/guide.xml.gz"
#EXTINF:-1 group-title="新闻,本地" tvg-id="demo.news" tvg-name="Demo News" tvg-logo="/assets/news.png" tvg-chno="07" catchup="default" catchup-source="https://stream.example.invalid/archive?epoch={utc}&seconds={duration}" catchup-days="1",城市新闻
#EXTVLCOPT:http-user-agent=Irisoptic-Fixture/1
#EXTVLCOPT:http-referrer=https://stream.example.invalid/
/tv/line/main?order=b&order=a
#EXTINF:-1 group-title="新闻,本地" tvg-id="demo.news",城市新闻
/tv/line/backup.m3u8
#EXTINF:-1 group-title="新闻,本地" tvg-id="demo.other",城市新闻
/tv/line/other.m3u8
```

```text
新闻,#genre#
城市新闻,https://stream.example.invalid/live/main.m3u8
城市新闻,https://stream.example.invalid/live/backup.m3u8
本地,#genre#
城市新闻,https://stream.example.invalid/live/regional.m3u8
🕘️更新时间,#genre#
2026-11-30 19:00:00,https://stream.example.invalid/status
```

```json
{"lives":[
  {"name":"甲","url":"lists/main","epg":"epg/guide.xml.gz"},
  {"name":"乙","channels":[{"name":"城市新闻","urls":["https://stream.example.invalid/live/main.m3u8","https://stream.example.invalid/live/backup.m3u8"]}]}
]}
```

```xml
<tv>
  <channel id="demo.news"><display-name lang="zh">城市新闻</display-name><icon src="/assets/news.png"/></channel>
  <programme channel="demo.news" start="20261130190000 +0800" stop="20261130113000 Z"><title>新闻</title></programme>
  <programme channel="demo.news" start="20261130063000 -0500" stop="20261130120000"><title>天气</title></programme>
</tv>
```

此例在 `11:29:59.999Z` 为「新闻」，在 `11:30:00Z` 为「天气」。第二档的无时区 `stop` 是 `12:00:00Z`。M3U 前两条按明确同台 ID 合并，第三条同名不同 ID 保留。第一条线路保留原始 query 顺序与两个头。 [脱敏夹具](../rebuild/fixtures/)

## 验收与验证命令

| 检查 | 本地测试输入及断言 |
| --- | --- |
| 导入和识别 | 同时导入 A 与 B，用 `sample_iptv.m3u`、`sample_tvbox_lives.txt`、`sample_tvbox_config.json` 扩充上例。覆盖 BOM、CRLF、重定向后相对路径、无扩展名目录、TVBox 两子源、内联备线、HTML 200 与两个类别 HLS 拒作目录。文件导入选择绝对地址目录成功，手机相对路径缺访问权获得提示。 |
| 频道、线路和图片 | 同名跨源、跨组与同组不同 ID 保持独立。同台精确重复线路去重，同 URI 不同请求头保留。线路重排后按 key 找回原线。列表头与媒体头互相隔离。测试服务分别记录 master、variant、分片收到的头，切到无头频道时清理旧头。无法取得台标时仍能选台。 |
| XMLTV 和回看 | 用相同 XML 的纯文本、gzip 内容编码、gzip 载荷三种版本断言同一节目。测试截断 gzip、错误 HTML、节目过期、`stop` 缺失、正负时区/UTC 等价、无缝边界及 `CCTV5` 冲突。旧 EPG 迟到时不得显示在新源。只有授权、有效模板、已结束且窗口内才允许回看。验证边界后多 `1 ms` 时不可用。 |
| 手动刷新 | A 已成功，B 首次 503 后只显示 B 的错误，A 播放继续。A 304 复用 A 快照，A 200 新目录原子生效，A 200 空白/HTML、503、超限和写入失败保留旧快照。让旧 A 请求晚于新 A 或 B 返回，断言各自版本和界面归属。统计 GET 确认再次进入、浏览切源与全屏切换不重新下载目录。 |
| 实际出画与保存 | 两条合成 HLS 以不同画面与音调区分。出画前强制报错、使首帧或失败事件乱序、做同 URI 的连续两请求，验证只有当前请求和当前线路的首帧写入。旧声在提交换台时停止，进出全屏持续使用原媒体。同台备线若成功，只保存成功线路。用隔离测试数据库验证离开/重启恢复、移除频道后的提示、无旧记录时可选台。TV 额外验收遥控焦点与逐层返回，Windows 验收 Esc，手机／平板验收横竖屏。 |

以下基线命令可从仓库根目录运行，Rust 使用锁定依赖和离线模式，桌面桥接测试只向本机临时端口发请求。Android 命令需要本地已有 JDK 21 和 Gradle 缓存。各命令验证原有契约，新增验收项需在实现后补定向用例。

```bash
cargo test --offline --locked -p iris-parse --lib live::tests::
cargo test --offline --locked -p iris-parse --lib epg::tests::
cargo test --offline --locked -p iris-parse --lib config::tests::
cargo test --offline --locked -p iris-core --no-default-features --lib live_ops::tests::
cargo test --offline --locked -p iris-desktop-bridge --no-default-features --lib extra_abi_live_xmltv_and_site_benchmark_work_with_local_http
(cd apps/android && ./gradlew --offline --console=plain :feature-state:testDebugUnitTest \
  --tests 'app.irisoptic.featurestate.IrisLivePrefsBackupViewModelTest.liveChannelsCustomChannelsEpgAndLivePlaybackSkipHistory')
```

调研已记录共享核心 4 项通过、Windows 本地 HTTP 桥接 1 项通过及 Android 定向用例 1 项通过。Windows 测试里的 503 属于站点探测，不能当作目录刷新事务通过的证据。基线客户端状态替身验证了坏源混用旧目录或 EPG、旧回包覆盖以及切台尚未保存成功的现象。 [测试证据与环境参数](../tv-playback-research.md#本地验证) [桥接测试](../../apps/desktop/rust/src/desktop_extra_abi_tests.rs) [Android 状态测试](../../apps/android/feature-state/src/test/kotlin/app/irisoptic/featurestate/IrisLivePrefsBackupViewModelTest.kt)

在隔离的临时测试目录生成首帧与换台夹具，使用本机已有 FFmpeg。将 `a.m3u8`、`b.m3u8` 连同分片通过本地 HTTP 服务输出，动态目录/EPG 测试端点按上表注入 304、503、延迟和移除频道。下列清单为可重复的有限素材，用于验证加载和首帧。持续直播、滑动窗口和网络变化另用本地滑窗清单测试。用 `ffprobe` 检查视频与音轨，再以应用测试日志对齐提交时间、旧声停止和当前画面出现时间。

```bash
ffmpeg -v error -f lavfi -i color=c=red:s=320x180:r=25 -f lavfi -i sine=frequency=440 \
  -t 12 -c:v libx264 -pix_fmt yuv420p -g 50 -sc_threshold 0 -c:a aac -f hls \
  -hls_time 2 -hls_list_size 0 -hls_segment_filename 'a-%02d.ts' a.m3u8
ffmpeg -v error -f lavfi -i color=c=blue:s=320x180:r=25 -f lavfi -i sine=frequency=880 \
  -t 12 -c:v libx264 -pix_fmt yuv420p -g 50 -sc_threshold 0 -c:a aac -f hls \
  -hls_time 2 -hls_list_size 0 -hls_segment_filename 'b-%02d.ts' b.m3u8
ffprobe -v error -show_entries stream=codec_type,width,height -of json a.m3u8
ffmpeg -v error -i a.m3u8 -map 0:v:0 -frames:v 1 a-first.png
```

离线取出 PNG 证明样本可解码。应用验收还需核对当前请求的帧真正出现在页内或全屏。监测日志区分 `目录 GET/解析`、`媒体打开`、`首个分片`、`首帧确认`、`记录提交`，只记录稳定键、请求代次、状态和相对耗时。 [端到端复验步骤](../tv-playback-research.md#后续端到端复验步骤)
