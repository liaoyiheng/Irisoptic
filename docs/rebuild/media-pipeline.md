# 媒体代理与内核的实现边界

Irisoptic 的点播链包括本地媒体代理。**代理负责取字节；Media3/mpv 负责解封装、解码、音视频同步与渲染。** 根据媒体来源，最后交给内核的可能是注册后的本机 HTTP 地址、已注册的源包代理任务，或允许直接读取的媒体 URL。媒体进入本地代理与 TMDB/Bangumi 的 API 加速地址是相互独立的选择。

## 从实际实现得到的约束

| 环节 | 现有实现及实测边界 | 重建时应保留的行为 |
|---|---|---|
| 原生网盘解析 | `PanEngine::resolve_play_with_proxy` 取得多档 `streams`。`needs_proxy=true` 时为各档注册 `ProxyStreamSpec {url,headers,ttl_seconds,preserve_headers_on_redirect}`，得到 `/proxy/stream/<token>`，清空发给内核的上游头；直接可取的流保留 URL 和必要头 | 记录任务属于哪个账号、文件、档位和 `requestGeneration`。相同档位的重试与跨集、跨账号的任务更新区别处理。已授权且有稳定文件 ID 的分享才能确定选中的集 |
| 宿主内置代理 | `StreamProxyServer` 按需监听 `127.0.0.1:0`。注册表保存上游地址、头、有效期；`warm_stream` 对已注册 URL 做 Range 或 HLS 预热，普通 URL 并不会因此被重写。历史实现有注册上限 128、默认 TTL 1800 秒、范围 30–7200 秒 | 宿主注册函数可作为进程内 API，不需要对外暴露通用网页代理。任务过期/被释放后撤销其子资源和缓存。失效时宿主可为**同一目标**重新解析并创建新任务 |
| 可选的源包代理 | 并行实现存在原生代理模块，监听回环，控制路径 `/health`、`/task`、`/task/{id}`，媒体路径 `/stream?id=…&t=…`。已有代码会把该地址交给内核。已提交的宿主代理采用另一种本地 URL 形态 | 重构只对包提供[统一源包/分享契约](../development/source-pack-contract.md)。内部以 `ProxyHandle` 适配上述来源，避免代理套代理。任务标记来源、监听端口和所有者，禁止仅靠 URL 含有某个子串判断是否可信本机代理 |
| 内核 | Android 默认 Media3，可切 mpv；工作实现为回环渐进流增加了可取消读取的数据源。Windows libmpv 对已识别的本机代理清旧头，直接装入 HTTP URL；正常远端流可带自己的 UA/Referer。实际代码对回环路径识别不完全一致 | 向 Kotlin/C++ 显式传 `delivery=direct/loopback`、`formatHint`、`requestId`、`startMs`、内核可见头、字幕。无后缀的代理 URL 可能返回 HLS；按已知格式/MIME 选 HLS，渐进文件才走 Range 读取。回环数据源仅对当前主媒体生效，外挂字幕走各自的源 |

已有代码有两种底层代理形态，两者是媒体任务的实现细节。新应用的源包、历史和播放器界面只依赖可播放媒体及其能力。普通 IPTV 直链、平台的官方播放器或本地文件也可绕开回环转接，首帧与统计统一从实际输出的引擎采集。

## 建议的宿主数据面

```text
selected item/room/channel + generation
  → resolve -> {upstream, headers/credentialRef, format, quality, ttl, needsProxy}
  → 已注册任务: validateOwner + reuse
    需要代理: register(spec) -> {taskId, engineUri, expiresAt, release}
    可直接取: engineUri = source URI
  → engine.load(engineUri, engineVisibleHeaders, format, startMs, generation)
  → 当前目标出画 → 确认进度和实际档位
换集/换台/退出 → 取消旧解析 + 停止旧输出 + 释放引用 + 清旧测量
```

进程间实现时，`POST /task` 接收 `{url,headers,kind,format,ttlSeconds}`，`kind` 取 `direct/hls/pan`；返回 `{id,url}`，`DELETE /task/{id}` 释放。控制端仅绑定回环，使用本次启动生成的控制票据；媒体端校验独立短期播放票据与任务 ID。控制凭据不发给内核。无外置模块时通过 Rust 函数 `register(spec) -> handle` / `release(handle)` 得到相同能力。`release` 应幂等，检查活动读者；多个消费者时最后一个释放才取消上游。不要把持久化账号凭据整体复制进新代理；按任务所需网盘、授权域和用户操作在宿主生成最小上游请求。

**供应双方分工**：源包负责正确的站点/文件、档位与解析结果；宿主负责持有用户凭据、创建或委托受控任务、注册代次和恢复选集；代理仅执行该授权任务的取流与字节转交；内核只消费最终媒体。HTTP 代理服务、原生代理制品和播放器动态库是三项不同的交付。若采用动态库，双方应随目标包交付 ABI、平台架构、校验值、启动参数、健康检查、过期和停止契约。缺少相应制品时关闭依赖它的线路，而不是把分享详情页交给解码器。

## 两种取流必须分别实现

| 请求 | 处理方式与失败行为 |
|---|---|
| 渐进 GET / HEAD | 保留 `Content-Type`、`Accept-Ranges`、可知的总长。HEAD 不返回正文。支持 `Range: bytes=start-end`、开放尾端和可确定长度的后缀区间。206 的长度和 `Content-Range` 必须与实际内容逐字节一致；越界返回 416。上游对 Range 返回 200 时按实际响应降级或受限重取，绝不能把整文件冒充请求区间 |
| Seek、慢源和截断 | Seek 优先于顺序预读，撤销或降低旧窗口预读；并发请求同一段可合并。以真实读进度判空闲超时，已取到的有效字节不因整块时间过长而全部丢弃。对声明了长度的响应，截断不能作为正常 EOF；只在上游支持范围读取且内容身份未变时从缺失偏移有界续取，否则报可重试错误。缓存按任务、上游实体版本及区间隔离 |
| HLS | 以最终响应地址为基址解析主清单、子清单、分片、`EXT-X-KEY`、`EXT-X-MAP` 与其他 URI 属性；为每个子请求沿用同一任务允许的上下文，输出本机子资源 URL。限制响应大小、递归、重定向、分片缓存和并发。避免接受客户端自选任意上游 URL。处理滑窗、媒体序号、字节范围与中止；改写文本后重算长度，正确解压或转发 `Content-Encoding` |
| 上游请求头和重定向 | 仅把该任务必要的头发给允许的目标；跨域重定向默认移除 Cookie、Authorization 等敏感值，按平台确证的域范围处理例外。对不再允许的资源直接停止。日志仅记错误类别、代次、状态码和耗时。本机任务地址及上游签名不可进历史或诊断 |
| 状态和统计 | 内置代理已有未知任务 404、过期任务 410；外置插件可能以 401/403 表达无票据或任务无效。统一映射为「本地任务失效」「上游拒绝」「上游不在线」「暂时网络问题」。本地代理 403 不能一概触发网盘重新登录。下载速度优先由代理统计**上游实际媒体字节**；回环吞吐、读缓存、请求清单和弹幕不计入。没有上游计数时保留未知 |
| 局域网投屏 | `127.0.0.1` 在接收器上指向接收器自己。投屏时另建仅当前投屏会话、目标接收器可访问的媒体出口，保持 Range/HLS 和任务撤销语义；局域网中不得暴露本机管理接口或上游账户头。失去手机连接后，当播放依赖手机中继时可明确报告中断，不能保证离线继续 |

## 不依赖旧工程的复验

在新根目录打开两个终端。只需要 Node 20+ 和被测代理：

1. `node docs/rebuild/media-smoke.mjs self-test` 验证合成源包、摘要、条件请求、第二集选择、无头得到 403，以及已授权源站的字节和 HLS 结构。
2. `node docs/rebuild/media-smoke.mjs serve` 打印本次的订阅、渐进视频和 HLS 源站地址。用你的注册函数分别注册 `video`、`hls`，附上输出中的合成 header。为两个任务提供足够的本地 TTL。保持源站和代理进程存活。
3. `node docs/rebuild/media-smoke.mjs check-proxy "<video 代理 URL>" "<hls 代理 URL>"`。命令不带上游专用头。断言 HEAD 总长、206 的字节范围、完整视频 SHA、master→variant→分片仍在代理 origin 上，最终分片字节相符。该小 HLS 样本用于传输验证；分片为合成哨兵，不用于声画验收。
4. 让 libmpv 打开 `video` 的代理 URL。在安装了 Python 3 和 libmpv 的机器执行 `python docs/rebuild/mpv-frame.py "<libmpv 动态库路径>" "<video 代理 URL>"`，保持任务有效；工具要求解码出一张 16×16 的 PNG。如已收到 410，重新注册同一媒体再试。上游为程序生成的 16×16、2 fps、4 帧 Y4M。检查渲染或解码后的图像、当前媒体代次和停止事件。Media3/HLS 与音频另用有权使用的可解码素材或本地 FFmpeg 生成样本，命令见[IPTV 验收](../integrations/iptv.md)。
5. 实际工程补测失效令牌、关闭后重放、跨域头隔离、慢源、过期重取、两路不同音调切换以及 LAN 接收器直取。`READY`、`playback-restart`、有下载流量或成功解析 M3U8 仅证明相应阶段；发布前仍需 Media3/mpv 在目标设备上的画面和音频证据。
