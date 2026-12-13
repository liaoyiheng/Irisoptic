# Irisoptic 电视源数据链调研

2026-12-05 至 12-06（本机 UTC+08），Windows 11，仓库 `43077fb`。使用公开发布的目录、节目单和发行方的公开直播做低频、只读采样。产品工作区未写入。建议第一版以订阅源为浏览与更新边界，维持 `源 → 分组 → 频道 → 线路` 的原始顺序。节目单按源关联，并允许缺省。

## 实测样本

| 来源 | 从获取到选择频道 | 播放证据和限制 |
|---|---|---|
| [范明明 IPv6 M3U][cn]、[XMLTV][epg] | 目录 GET 200、25,215 B。现有 Rust 解析出 4 组、82 频道和 82 条线路。组名是「央视频道」「卫视频道」「浙江频道」「内蒙频道」。`CCTV-1综合` 属于「央视频道」，`tvg-name="CCTV1"`、台标 `CCTV1.png`，缺 `tvg-id`。目录首行声明 `x-tvg-url` 和回看模板。 | 选中了源内登记的中国移动 IPv6 HLS 引用。该项目允许目录测试研究，运营商播放权限未确认，媒体请求及首帧未测。台标 URL 单次请求连接超时 `curl: (28)`，频道元数据可独立展示。 [来源说明][fnreadme] |
| [iptv-org 美国目录][us] → BATV Government Channel | GET 200、339,571 B。74 个原始组、1,514 个频道及线路。选择 `Legislative / BATV Government Channel (1080p)`，`tvg-id=BATVGovernmentChannel.us@SD`、台标为外部图片。电视台官方直播页嵌入的 TelVue 播放器声明了与目录完全一致的 HLS URL。 | 官方直播页、嵌入、master、variant、TS 均为 HTTP 200。master 376 B，列 1920×1080、640×360 和 416×234 三个 variant。选第三项，媒体清单 454 B，`TARGETDURATION=7`，相对 TS 地址。取清单最后一段（304,748 B、`video/m2ts`），MPEG-TS，libmpv 实际输出一帧 416×234 PNG。目录里的 1080p 与 ID 后缀 `@SD` 是来源命名，二者都无法单独决定选中码率。 [BATV 官方页][batv] [TelVue 公开播放器][batvplayer] |
| [iptv-org 香港目录][hk] → 香港电台 RTHK TV 31 | GET 200、3,785 B。7 组、18 频道及线路。选择 `Undefined / RTHK TV 31 (1080p) [Geo-blocked]`，`tvg-id=RTHKTV31.hk@SD`。官方站有该频道的繁中直播入口、官方台标与节目表，目录提供公开 CDN 清单。 | 当前网络直取 master、variant、TS 均为 HTTP 200。master 644 B，列出 5 个 variant。选 `stream01`，媒体清单 446 B，`TARGETDURATION=10`，`KEY:METHOD=NONE`。取最后一段（1,579,764 B、`video/MP2T`），MPEG-TS，libmpv 实际输出一帧 432×243 PNG，master 声明该 variant 为 426×240，PNG 数值是输出画面尺寸。官方页面提示部分节目仅限香港，目录也带地区限制提示。这里只记录这次网络结果。 [RTHK 频道][rthk] |
| [Guovin 分组 TXT][txt] | GET 200、144,692 B。本机 Rust 解析出 40 组、610 频道、1,634 条候选，365 个频道有多线路。可见 `📺央视频道,#genre#`、`CCTV-1,<URL>`，同名多次出现。`🕘️更新时间,#genre#` 下面的 `2026-08-27 14:06:22,<URL>` 被当前解析器当成频道，说明有真实的目录元数据误判。 | 仅做目录解析，条目可包含带访问参数、不同网络环境的媒体。生成文件自报日期早于采集日，提示应分别保存采集时间与源提供的时间。 [来源声明][guovin] |
| [qist TVBox 配置镜像][tvbox] | GET 200、12,110 B，`parse_config_document` 识别为 `TvboxConfig`，读出 4 条 `lives`。有带 `epg` 的 `V4聚合…`，也有无 `epg` 的 `V6范明明`，其 URL 指向已单独验证的 `ipv6.m3u`。另外两项的路径为 `proxy`、`Live`，扩展名无法判别响应类型。 | 仅解析公开配置和单独核验已知 M3U，镜像里的其它播放、代理、Spider 代码及接口未运行。 |

BATV 与 RTHK 为两个独立发行方。此次通过公共目录定位对应频道，逐级 GET HLS master、variant、TS，再用本机 libmpv 写出首个解码画面。BATV 片段带 `2026-12-05T16:01:55.114Z`，RTHK 清单该轮从 `2026-12-05T16:01:31.051Z` 起。首帧验证使用已下载片段、软件解码、无 UI、无音频输出。完整 HLS 会话、直播窗口滑动、持续稳定性、应用首次渲染、换台延迟及 Android/TV 真机未测。两份 iptv-org 目录均声明 `https://epg.kanya.io/us/guide.xml.gz`，地址与目录地区、频道的对应关系尚未验证，也未取该 XMLTV。iptv-org 的 CC0 适用于其链接目录，媒体和台标的使用条件由各自发行方决定。 [iptv-org 法律说明][legal]

## 内容与字段契约

| 层 | 首版处理 |
|---|---|
| M3U/M3U8 频道目录 | 用正文识别。`#EXTM3U` 下由 `#EXTINF` 频道元数据及紧随的线路 URI 构成。保留 `group-title` 原值和顺序，缺组显示默认组。美国目录有 `Business;Documentary` 等复合值，先保留原串，多分类检索可另作选配。下载的 `cn.m3u` 按原字节另存本地 `cn-local.m3u8` 后，解析仍给出 4 组和 82 频道。 |
| HLS master / media 与媒体字节 | master 的 `#EXT-X-STREAM-INF` 指向 variant。media 由 `#EXT-X-TARGETDURATION`、`#EXTINF` 时长、分片 URI 等组成。两类 HLS 均交给播放器，订阅导入界面可提示转用单频道直连。四份真实 HLS 样本在 IPTV 判别中均被拒收。以最终响应 URL 解析相对 URI，播放器负责匹配分片、音轨、容器和编解码。URL 后缀和目录标签可作提示。 [HLS RFC 8216][hls] |
| 分组 TXT 和 TVBox `lives` | TXT 最低支持 `组名,#genre#`、`频道,URL`、同一频道重复行及已知方言的 `#` 多线路。精确识别更新说明等已知元数据，单独保存，允许未知元数据告警。`#` 也可作 URI 片段，`$` 在某些生成器中分隔线路标签，按已知方言处理，原始 URL 的参数与顺序保留。JSON `lives` 的 URL 条目各成独立源，子 URL 相对配置基址解析，识别内联 `channels/urls` 时保留原父组与线路集合。 |
| 频道和线路身份 | 每条可播放频道至少需要稳定的源 ID、源内组/频道键、显示名和 ≥1 条可用格式线路。稳定键与节目单 ID、当前 URL 和列表行号解耦。不同源及不同组的同名台各自保留。在同一源同一组内，可靠上游 ID 一致或明确声明是同一台的备线才合并，ID 冲突保留两条。按原顺序保留线路，同 URL 和同请求头可去重。HLS 码率 variant 是单线路上的播放器选档。 |
| 可空字段 | `tvg-id`、`tvg-name`、台标、频道号、语言、地区、EPG 地址、源更新时间、线路标签和必要请求头都可空。该三份 M3U 样本的 `tvg-language/tvg-country` 均为零。地区目录表示编目地域，实际可用地区与音轨语种分别表达。语言、地区、时间根据源声明或媒体探测补齐，显示名、`@SD` 后缀、语言外观只作提示。台标缺失、超时或格式不支持时显示文字/默认标记。 |

### XMLTV 关联

- XMLTV GET 200、6,270,621 B。Rust 解析得到 117 个频道和 35,341 个节目。整个节目单的 UTC 起止边界为 `2026-11-28T16:00:00Z` 至 `2026-12-07T10:20:00Z`，单台覆盖可能更短。`<channel id="CCTV1"><display-name lang="zh">CCTV1</display-name>` 对应 `<programme channel="CCTV1" start="20261129000000 +0800" stop="20261129005600 +0800">`。在 `20261129001000 +0800` 回放节目单查询，得到「宗师列传·先秦诸子传：孔子(上)」和下一档「生活圈」。同一时刻的 `Z`、`-0500` 与无时区输入在探针中归一到同一 UTC 毫秒。无时区按 XMLTV 规范取 UTC，显示时按本机时区，源有缺陷时才使用明确的源配置覆盖。节目区间用 `[start, stop)`；下一档可在上一档结束时刻开始。 [XMLTV DTD][dtd]
- 对范明明实测，现有 Rust 按显示名匹配 35/82。额外检查原始 `tvg-name` 对 XMLTV ID，有 52/82 条命中，覆盖率可增加，数值来自字段点查。`CCTV-5体育` 与 `CCTV-5+体育赛事` 都声明 `tvg-name=CCTV5`，直接映射会误配。按当前源采用用户显式映射、精确 `tvg-id`、唯一且无冲突的 `tvg-name` 或显示名依次匹配。冲突和缺项保持空白，保留源内外部 ID 原值。
- EPG URL 优先显式配置，再使用该源头字段。XMLTV、`.xml.gz` 和按 `{name}/{date}` 查询返回的 JSON 需要分别识别。目前实测覆盖纯文本 XMLTV。节目语言、XMLTV 台标与描述可独立选配。节目单为空、过期或下载失败时仍允许播放。回看依赖单独的源能力、有效模板、许可和时窗。

## 当前实现与缺口

| 路径 | 已有逻辑和实际缺口 |
|---|---|
| `shared/crates/iris-parse/src/live.rs`、`config.rs`、`epg.rs` | M3U/TXT 正文分流和 HLS 识别。按组及组内显示名合并线路，保留 `tvg-id`、台标和 VLC 形式的 `User-Agent`/`Referer`。M3U 头部 EPG 和回看字段、`tvg-name` 关联键、`#EXTGRP`、频道号、语言、地区暂未保留。组内同名但 ID 冲突会被并入同一频道。M3U/TXT 纯文本 API 缺基址，相对 URL 保持未解析。检测与解析的标签大小写处理也有差异。`lives[].url` 能带相对 `epg`，内联 `channels[].urls` 被扁平化成多个源入口，随后可能把实际 HLS 当目录请求。XMLTV 已有流式事件解析、UTC 时间、唯一名称匹配和半开区间查询，要求节目有可解析的 `start/stop`，不保留多语言/台标。本次直接运行了这些 Rust 解析入口。 |
| `shared/crates/iris-core/src/live_ops.rs`、`shared/crates/iris-ffi/src/live_types.rs` | 现有组/频道/线路和 EPG DTO 能复用，另有按源记忆 `(group, channel, line_index)` 与回看判断。选中线路 URL 或节目单匹配 ID 尚无独立稳定身份。配置预览对 M3U/TXT 主要返回文档类型，频道仍需走电视目录解析。应把导入后目录快照、来源与 EPG 一并传给客户端。 |
| `apps/desktop/rust/src/desktop_extra_abi.rs`、`apps/desktop/cpp/CoreBridgeExtras.cpp`、`apps/desktop/qml/pages/LivePage.qml`、`components/live/LiveChannelUtils.js` | 配置源可切换，另支持 URL/粘贴目录与自建媒体，台标渲染及手动线路已有入口。直播 ABI 仅把线路 URL 列表交给 QML，丢线路请求头。Windows 当前只有一个持久化的自定义目录位置，输入文件路径会当作正文。切源清 EPG，但异步回包无源标识，可能把旧目录/EPG 写到新源下；失败时旧频道仍可显示在刚选的新源下。QML 单独做模糊 EPG 多 ID 关联并遍历节目，可能误配。 |
| `apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisLiveCastOps.kt`、手机 `LiveTabScreen.kt`、TV `TvLiveTabScreen.kt` / `TvLiveEpgPanel.kt` | 配置来源和分组可浏览，HTTP 或直接文本可进入 Rust，单频道请求含请求头。手机和 TV 主路径取第一条线路，当前自建入口以直连为主。没有电视目录专用文件选择入口。源不存在时可能借用其它 `epg`，新源无导引或请求失败时仍保留上一个 `guide`。手机与 TV 各自用含右边界的节目区间，TV 的 `next` 用严格大于当前 `end`，会跳过无缝相邻节目。 |

## 最小接入方案

1. **共享导入契约。** 现有纯解析入口接收正文及已知基址，返回源描述、源内组/频道/线路、可空 EPG 声明、告警。显式区分 `IPTV M3U`、`分组 TXT`、`TVBox lives`、`单流 HLS`、`未知`。HTTP(S) 使用最终响应 URL 作基址。Windows 文件选择器和 Android 文档选择器把用户选中的字节交给同一解析流程。远程目录中的 URL 支持相对链接。文件导入优先支持流与台标使用绝对地址的目录，Android 单文件选择时无法从 `content://` 推导同目录访问权，相对路径无法读取应明确提示。UTF‑8、BOM、CRLF 为首版，GB18030 兼容作为用户选择或已确认源设置。导入时预览源名、组数、频道数及告警。
2. **按源存快照与更新状态。** 以 `source_id` 区分相同 URL 标签、配置内子源、自建源。单次加载携带 `source_id + request_id`，切源取消请求且仅接收对应结果。手动刷新和条件 GET 使用 `ETag`、`Last-Modified`（服务提供时）。成功解析后才整体替换该源快照，失败可显示该源的上次结果、采集时间与错误。没有该源的成功快照时显示该源为空或不可用。区分无变化、空目录、断网/超时、权限或地区限制、坏格式、仅线路不可用与 EPG 缺失。过期节目单和台标失败独立记录。用户选择本地文件后持久化有效访问或已导入快照，重新导入替换时不覆盖其它源。
3. **小步串联节目与播放。** Rust 做源内唯一关联并按频道索引节目时间，两个客户端消费统一 `now/next`。Windows ABI、手机和 TV 一起传输线路候选及所需头字段，并将选择连到播放器。用户选中的线路触发媒体加载，失败后可有限尝试同台备线，错误状态保留当前源与频道。恢复记录在视频首次渲染或明确的纯音频播放就绪后写入。HLS master 读取、分片读取、首帧、长时间播放可分别观察。限额、超时及取消放在下载/播放器边界，无需按订阅对全部频道启动探测。
4. **验收夹具。** `shared/fixtures/sample_iptv.m3u`、`sample_tvbox_lives.txt`、`sample_epg.xml`、`sample_tvbox_config.json` 可沿用。按 `shared/fixtures/README.md` 用脱敏占位地址加入真实方言的代表字段，覆盖同名跨源/组、组内不同 ID、重复线路、内联组、相对路径、UTF‑8 BOM、两类 HLS 拒作目录、ID/名称冲突、节目时区和相邻边界、过期 EPG、刷新后频道消失和旧请求迟到。可用权属明确的 TS 或合成素材验收 Windows、Android 手机/平板和 Android TV 应用里的实际首帧。

## 命令与原始结果

在报告同级 `tv-evidence/` 运行。该目录的日志与探针供本机复核。远程分片 URI 会随播出周期轮换，重复运行时重新读 media playlist。

```bash
curl -fsSL --connect-timeout 6 --max-time 15 --max-filesize 1048576 \
  -w '%{http_code} %{size_download} %{content_type}\n' -o cn.m3u \
  https://raw.githubusercontent.com/fanmingming/live/main/tv/m3u/ipv6.m3u
curl -fsSL --connect-timeout 6 --max-time 15 --max-filesize 8388608 \
  -w '%{http_code} %{size_download} %{content_type}\n' -o cn.xml \
  https://raw.githubusercontent.com/fanmingming/live/main/e.xml
CARGO_TARGET_DIR="$(cygpath -w "$PWD/rust-target")" \
  cargo run --offline --manifest-path rust/Cargo.toml -- "$(cygpath -w "$PWD")"
/d/Dev/Envs/Python/cpython-3.13.18-windows-x86_64-none/python.exe \
  first_frame.py batv.ts rthk.ts
```

媒体请求通过 `curl` 对已选频道 master、variant 以及相对 URL 解析出的单个 TS 顺序执行，`--max-time 10`，清单上限 512 KiB，片段上限 4 MiB。`file` 对两个 TS 都给出 `MPEG transport stream data`。本机存在 `D:/Dev/Caches/tool-downloads/libmpv/20261111/libmpv-2.dll`，探针通过 ctypes 设置 `vo=image`、`frames=1`、`hwdec=no`，验证了完整 PNG 签名。输出和指纹如下。

```text
batv.ts end=(0, 0) decoded_png_count=1 dimensions=(416, 234) png_bytes=113696
rthk.ts end=(0, 0) decoded_png_count=1 dimensions=(432, 243) png_bytes=163122
935849a6e2f083884a450510c6c000ee4535fc139f0fca168f51dcfcbfce44f8  cn.m3u
f307e41914ea0f6150239333a565d8414de83ab33b691d3237670fd72c543ea8  us.m3u
516c1f06367e88fd3a3e4629607e1dcd894fe141a4134e1b3ac197fc2d20a3b9  hk.m3u
aa600712451b5c44f16a7490a8eee079872962a253053b851cdb1c92bc0997b2  cn.xml
b30ede40d528dcb8c8a4f49aa2166b2ebd4b9b6ce7e6e8cade5dad2e21292f75  cn-alt.txt
cc09f8e5ec8f35cc2615bf619dc8ef49c49a4bdc84e15da9a0bdfe40cc35b62f  tvbox.json
af4bfec9b0f349f83442759e9fddedfc284002155ea6594529de8a7a83a9089f  batv.ts
dc0dc7c55e54b53d6da402249dbe9611b594b637256269a6abad49029ca48670  rthk.ts
```

边界样本另有范明明 TXT 转换演示返回 HTTP 200 和 HTML（其中渲染了 `,#genre#` 文本），FongMi 试探的 `release/apk/live.txt` 为 404。两者未作成功目录计数。源码前期资料见 [配置取样记录](archive/source-sample-survey.md)与[TVBox 调研](archive/tvbox-implementation-research.md)。

[cn]: https://raw.githubusercontent.com/fanmingming/live/main/tv/m3u/ipv6.m3u
[epg]: https://raw.githubusercontent.com/fanmingming/live/main/e.xml
[fnreadme]: https://github.com/fanmingming/live#readme
[us]: https://iptv-org.github.io/iptv/countries/us.m3u
[hk]: https://iptv-org.github.io/iptv/countries/hk.m3u
[legal]: https://github.com/iptv-org/iptv#legal
[batv]: https://www.batvinc.org/governmentlivestream.html
[batvplayer]: https://videoplayer.telvue.com/player/sC8tLrxdhpB-glnrjAZCtQ9j-SiG_2lw/playlists/10211/stream/959?fullscreen=true
[rthk]: https://www.rthk.hk/tv/dtt31
[txt]: https://raw.githubusercontent.com/Guovin/iptv-api/gd/output/result.txt
[guovin]: https://github.com/Guovin/iptv-api#免责声明
[tvbox]: https://raw.githubusercontent.com/qist/tvbox/master/0826.json
[dtd]: https://github.com/XMLTV/xmltv/blob/master/xmltv.dtd
[hls]: https://www.rfc-editor.org/rfc/rfc8216
