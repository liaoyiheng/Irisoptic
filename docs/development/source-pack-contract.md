# 源包与客户端对接契约

本页是重新开发时两个团队共同实现的发布契约。**一个订阅地址、一套 JS 接口、一条播放链路。** 用户提供 manifest URL；源包决定站点目录、选集与所选内容的媒体结果；宿主负责安装、账户、受控媒体转接和播放器。Android 和 Windows 使用相同包与相同业务字段。下方代码是对接目标，仓内旧实现用来复用已有解析器和测试。

## 发布、安装、更新

发布目录内有 `manifest.json`、UTF-8 `bundle.js` 与 `sites.json`。先上传该版本的两份资源，最后更新稳定订阅地址上的清单。清单 `version` 表示**包发行版本**，`sitesConfig.version` 表示站点配置内容版本。宿主用 `requires` 检查必需能力；双方不按协议代际或播放模式选择不同执行流程。

```json
{
  "packId": "community.example",
  "name": "联调样本",
  "version": "2026.12.1",
  "requires": [],
  "bundle": {"url": "./2026.12.1/bundle.js", "sha256": "<发行时替换为64位十六进制摘要>", "size": 1234},
  "sitesConfig": {"url": "./2026.12.1/sites.json", "sha256": "<发行时替换为64位十六进制摘要>", "version": "7"}
}
```

`packId`、`version` 是非空安全路径段；`requires` 缺省为空，列出必需的可选宿主能力，如 `pan.resolveShare`。`bundle.size` 为最终资源字节数，`sha256` 计算最终文件原始字节；示例占位在发布前必须替换。资源相对订阅 URL 解析。客户端下载并校验两份资源，暂存、加载脚本、执行 `init` 和 `getSites` 成功后才切换当前包。更新同一 URL 时可带 `If-None-Match`；304 沿用有效缓存。任一下载、完整性或试启动失败，保留之前能启动的包并返回具体原因。未知必需能力在运行脚本前拒绝。两个团队通过固定样本、能力名和测试锁定契约。

## 脚本入口与站点表

`globalThis.__IRIS_SOURCES__` 导出下列方法。方法可异步，正常返回可序列化的 JS 值。`sites.json` 文件外层是 `{"sites":[…]}`，`init` 接受其原始文本，`getSites()` 直接返回数组。下面是供离线联调的完整最小脚本，媒体地址为不可联网的占位值，媒体验收时替换为双方有权使用的测试文件。

```javascript
let sites = [];
const card = { vod_id: 'series-7', vod_name: '样本剧' };
const page = (pg, items) => ({ page: pg, pagecount: 1, list: items });
globalThis.__IRIS_SOURCES__ = {
  init(raw) { sites = JSON.parse(raw).sites; },
  getSites() { return sites; },
  home(siteKey, filter) { return { class: [{ type_id: 'tv', type_name: '剧集' }], list: [card] }; },
  category(siteKey, tid, pg, filter, ext) { return page(pg, pg === 1 && tid === 'tv' ? [card] : []); },
  search(siteKey, wd, pg, quick) { return page(pg, pg === 1 && wd === card.vod_name ? [card] : []); },
  detail(siteKey, ids) {
    if (ids[0] !== card.vod_id) return { error_code: 'SITE_UNAVAILABLE', message: '条目不存在' };
    return { list: [{ ...card, vod_play_from: '主线$$$备用',
      vod_play_url: '第1集$ep1#第2集$ep2$$$第1集$b1#第2集$b2' }] };
  },
  play(siteKey, flag, episodeToken) {
    return { parse: 0, url: `https://media.example.invalid/${episodeToken}.m3u8`, format: 'hls' };
  }
};
```

| 方法 | 数据契约与调用方断言 |
|---|---|
| `init(raw)`、`getSites()` | 例如输入 `{"sites":[{"key":"sample","name":"样本站","searchable":true}]}`。站点键在同包内唯一，更新后保持稳定。`quickSearch/filterable` 为布尔，`irisMeta` 可声明分组、启用状态和所依赖网盘；`capabilities` 可报告搜索、详情和播放能力。已关闭的站点由宿主管理其可见性 |
| `home(siteKey, filter)`、`category(siteKey, tid, pg, filter, ext)` | `filter` 是布尔，`ext` 是筛选键→字符串值。`pg` 从 1 起，页返回 `page/pagecount/list`。站点首页与资料服务的影视/番剧首页各自独立 |
| `search(siteKey, wd, pg, quick)` | `wd` 原样保留多语种；合法无结果返回空列表。卡片给 `vod_id/vod_name`，可选 `vod_pic/vod_remarks/vod_year`。各站独立返回，宿主跨站排序；相同标题不合并来源身份 |
| `detail(siteKey, ids)` | 用户选定条目后传站点原 ID 数组，宿主取 `list[0]`。`vod_play_from` 的线路与 `vod_play_url` 按 `$$$` 组序配对。组内 `#` 分集，第一个 `$` 分集名和 token。令牌须能从这些分隔符中无歧义地恢复；站点重排后不能只靠数组下标恢复旧集 |
| `play(siteKey, flag, episodeToken)` | `flag` 是所选线路键。上述样本应调用 `play('sample','主线','ep2')`。成功必须给非空 `url`。直连 `parse:0`；需要宿主解析的页面 `parse:1`。`header` 可带限于本次媒体的请求头；`format` 为已知协议提示；`streams[]` 可描述 `quality/label/url/format/adaptive`，最多 8 档，按包的默认项优先。宿主保留按源、按集的历史归属 |

### 网盘与媒体输出

客户端安全仓统一保存、校验和清除原始网盘凭据。源包自行解析分享时，可用同步的 `irisHost.getPanCreds(pan)` 按服务商读取当前凭据。无可用凭据时返回 `null`。刷新凭据时可调用 `irisHost.savePanCreds(pan, fields)` 将非空字段合并到已登录账号。宿主有可用凭据时，也会向 `detail(site, ids, creds)` 和 `play(site, flag, episodeToken, creds)` 附加按服务商组织的凭据对象。源包不得将凭据写入站点配置或日志。

源包可用 `irisHost.registerProxyStream({url, headers, ttlSeconds?, preserveHeadersOnRedirect?})` 将带鉴权头的上游流注册到客户端本地 `StreamProxyServer`，再把返回的本地 URL 交给播放器。源包也可返回 `{parse:0,url,header}`，由客户端注册代理。播放器只从本地代理读取需要鉴权头的源包媒体，已注册的本地 URL 直接播放。代理在同服务商的 HTTPS 跳转中保留必要请求头，HTTP 降级剥离敏感头，跳转时始终剥离 `Host`。

源包也可以在 `detail/play` 交付原分享 URL 或带稳定文件 ID 的宿主分享令牌，或调用 `irisHost.pan.resolveShare({pan, shareUrl, fileId?})`。三个入口共用客户端原生网盘解析器，显式调用限于当前请求的分享和文件，一次选集只执行一次转存。

| 返回情形 | 双方约定 |
|---|---|
| 只知道分享，需选文件 | 宿主能力返回 `{kind:"files",items:[{fileId,name}],nextCursor:null}`；分页时传回供应方的不透明游标，并允许下一次请求携带 `cursor`。用文件 ID 生成可精确恢复的选集。登录后展开整季时由用户选文件 |
| 已知文件可播放 | 返回 `{kind:"media",play:{parse:0,url,format,header?}}`，其中 `url` 可是本次会话的受控媒体 URL。脚本直接返回 `play` 对象；传输所需的网盘会话留在宿主。源包不能推定任意带凭据链接都能交给局域网接收器 |
| 未登录、已失效或其他失败 | 能力返回 `{kind:"error",error_code,pan,message}`；脚本向宿主透传顶层错误。`PAN_AUTH_REQUIRED`、`PAN_AUTH_EXPIRED` 触发相应盘的本地授权；`PAN_QUOTA_FULL` 提示空间问题；`SITE_UNAVAILABLE` 留站点错误。一个详情可同时保留可用线路和某条分享的提示，只有用户当前选择需要登录时才弹窗 |
| 媒体需受控转接 | 宿主创建单次媒体任务，处理上游媒体所需请求头、HEAD/Range、HLS 清单与相对路径，换流或退出时释放。代理可由宿主内部实现或由匹配平台的原生模块提供；对源包暴露相同媒体结果。任务身份、实现模块的 ABI 与包发行版本分别管理 |

宿主在解析完成后补齐 `PlayRequest.media_key/episode_key/line_key/start_position_ms/request_generation`。当前请求的首帧、进度回报及能力由播放器决定；源包不替客户端选择 Media3/mpv、记录进度或宣称指定分辨率已生效。授权取消留在原集；当前目标未变且权限确认后只重试一次。短链、令牌和含密请求头不写入历史、诊断或导出。[账户和临时副本实现方案](app-flows.md) · [播放器交接](player-cast.md)

## 复用已有实现时的改动

| 可复用接点 | 重构落点 |
|---|---|
| [清单字段](../../shared/crates/iris-model/src/source_pack.rs)、[校验与激活](../../shared/crates/iris-core/src/source_pack_ops.rs) | 将 DTO 与校验调整为本页清单；旧代码要求的 `schemaVersion/hostApiVersion` 和另一工作树中的 `playMode` 不属于重构包发布字段。识别缺失必需能力时给确定错误，所有包走同一条安装与播放路径 |
| [脚本 RPC](../../shared/crates/iris-script/src/source_pack.rs)、[响应解析](../../shared/crates/iris-script/src/source_pack_parse.rs)、[线路解析](../../shared/crates/iris-parse/src/play_lines.rs) | 沿用调用次序及兼容的数据字段。存在可用凭据时为 `detail/play` 附加凭据对象，为宿主分享解析绑定当前调用的取消令牌和网盘作用域 |
| [播放串联](../../shared/crates/iris-core/src/vod_resolve.rs)、[媒体代理](../../shared/crates/iris-net/src/stream_proxy.rs) | 将 `play` 返回与原生分享交接统一映射为媒体、待解析、待选文件或结构化失败；在原生解析和脚本包装两处防止重复解析和转存。可借鉴工作树中 `source_pack_host_pack.rs` 的宿主能力注册，以及 `pack_proxy_plugin.rs` 的任务生命周期。账号凭据的读取与刷新统一由客户端安全仓处理 |

## 源包与代理的媒体交接

需要保留上游头、转接网盘媒体或改写 HLS 的结果由宿主注册为本地媒体任务；包已经提供归属明确的受控任务时复用。内核获得当前设备可访问的 URL。渐进媒体、HLS、投屏出口和任务生命周期按[媒体代理与内核](../rebuild/media-pipeline.md)验收。可携带本页和[离线源包工具](../rebuild/media-smoke.mjs)直接在新目录运行样例。

## 双团队验收

1. **发布方**提交订阅地址、可回滚的两个发行版本、一站两线路两集的固定样本和预期响应。测中文／外文、空页、错误码、单档／多档、同名不同站、包升级后 ID 稳定。
2. **客户端**用本地 HTTP 服务依次注入首装成功、同地址 304、错误 SHA、资源缺失、脚本启动失败、未知必需能力。只有已试启动的包成为活动包。取消、快速选集与旧回包不得触发串集或重复转存。
3. **共同联调**用可合法播放的固定媒体选择主线第 2 集，记录传入的 `flag/token`、实际起播和同集换线后的进度；另用网盘替身注入缺授权、确认、取消、容量不足及退出账号。Android 与 Windows 分别记录宿主提交、包版本、媒体类型、首帧与失败分类。

本轮离线复核三项既有测试各 1 项通过：`iris-core::manifest_validation_etag_304_and_bundle_reuse`、`iris-script::source_pack_a1_to_a12_and_host_capabilities` 以及并行工作树中的 `iris-core::play_mode_pack_delegates_detail_play_sniff_and_creds`。后者用于核对现状差异。上述真实代码测试与本页最小脚本可用于建立重构回归；新能力封装、发行包和目标设备仍需按本页契约完成联调。
