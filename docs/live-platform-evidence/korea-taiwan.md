# SOOP、CHZZK、17LIVE 台湾接入核验

项目内既有样本见 `docs/live-platform-feasibility.md` 与 `docs/platform-live-research.md`。本轮使用 Windows Orca Chromium 的独立测试标签、匿名低频访问，只记录公开房间标识、可见内容与无敏感字段的播放计数。Android 实体设备与 Irisoptic 客户端未参与。下表中「文档」是官方契约，「历史」是仓库既有样本，「本轮」是实际操作。项目文件未修改。

## SOOP（统一站）

| 步骤 | 获取与产品实现 | 结果及待验 |
|---|---|---|
| ① 热门与候选 | `GET https://openapi.sooplive.com/broad/list?client_id=…&order_type=view_cnt&page_no=1`。`view_cnt` 默认按观看数，`broad_start` 为最新开播。用「热门直播」及平台口径「观看人数」，保留原序。`total_view_cnt` 文档仅说 total number of viewers，统计窗口、是否独立观众与并发口径待确认。 | 本轮打开统一站首页，导航「热门」前五显示 loltw 2,531、NBSC 8、其余 7/6/6。同页另有官方活动和轮播，属于不同展示位。候选可取首页实际带场次号的两房，只有验证内播后才进入自动播放位。获准应用验第一页数值与顺序，验证 `broad_start` 时间倒序。 |
| ② 分类与中文 | `GET /broad/category/list`，`locale=zh_CN` 或 `zh_TW`，省略默认韩语。`broad_category[]` 的 `cate_no`、`cate_name`、`child[]`，带前导零的字符串原样保留。官方示例游戏 `00040000` → LOL `00040019`。 | 文档认证表字段 `access_token` 的描述却是 Client ID，curl 示例用 `client_id`。先用注册应用按示例验两个 locale 的 ID 和名称，失败则向官方核对是否要 Consent。文档未列分区图字段，先以文字展示，`profile_img` 属主播。首页本轮可见简中「英雄联盟」「星际争霸:重制版」等，即使部分类仍是英语。 |
| ③ 按区、分页及房卡 | `select_key=cate&select_value=<cate_no>&page_no=1`，空值全量，父区会包含子区。`select_key=lang` 是直播语言维度，独立于分区 locale。`callback` 可省略，主要用于 JSONP。分页 `total_cnt/page_no/page_block`，每页最多 60，实时变动时按 `user_id+broad_no` 去重。`broad_title/user_nick/broad_thumb` 对应标题/主播/封面，缩略图文档为 480×270 JPG。`broad_cate_no` 校验子类精确匹配，父类接受其孩子及父类自身；在线列表仅代表取样时间。 | 本轮首页 DOM 取到 `/loltw/299102901` 与 `/kanewesley/299102331` 等真正含场次号的链接。授权后验父、子、空类及首尾分页，留脱敏状态、图 HTTP 类型和不匹配数量。官方另有主播状态 API，为 Consent、用主播 access token，不能用于任意主播通用鉴活。 |
| ④ 认证、配额、权利 | 目录要求注册应用 Client ID。开发者平台把 Public 和需审核的 Consent 区别处理，目录成功与观众观看权益分别管理。`visit_broad_type=1` 为拒绝未经授权转播的意向、`is_password=1`、`broad_grade=19` 需排除匿名自动位，保留平台推送的广告标记。暂不承诺展示或缓存第三方图片的范围。 | 历史匿名 `/broad/list` HTTP 200、业务 `-1100`，本轮沿注册授权路径核文档，无已授权应用所以未重打。开发者条款提及运营政策的日/月/MAU 限值，未取得这两个 API 的具体配额；登记授权确认、速率头、客户端发行和展示/图片许可。 |
| ⑤ 官方观看与外嵌 | 官方 `broad-watch` 明确列出 `play.sooplive.com/{user_id}/{broad_no}` 和 `/{user_id}/{broad_no}/embed`，明确用于应用中嵌入 SOOP player。产品使用 HTTPS，官方播放器负责广告、限制及播放器功能，逐场验证。 | 本轮分别 `orca goto` 两个房间，随后 `orca eval` 实测正文空、`video` 数为 0；第一房 `curl -L` HTTP 200、180191 字节。第一房官方 HTTPS `/embed` HTTP 200、173248 字节；本机 HTTP 宿主页 `960×540` iframe、`allow="autoplay; fullscreen" allowfullscreen`，`orca snapshot` 只见 iframe，截图白框。无首帧或可点击播放器，原因和是否需点击未知。 |
| ⑥ 切房、控件 | 获准设备首帧跑通后，用两个新鲜公开房在同一位 A→B→A；切换前销毁旧 iframe 或用官方控制接口停止，验旧音轨和帧停止、B 首帧与身份、静音及还原、全屏进退、播放器实际档位。`broad_bps/broad_resolution` 是广播描述。 | 本轮同标签先后打开两房均未出画。原位切换、旧播放、静音、全屏、画质和线路未证实；清晰度先由官方播放器代管，线路入口隐藏。 |
| ⑦ 失败与端 | Windows 先用正常受支持浏览器打开新鲜场次两房，比较官网与受支持宿主上的 iframe，分别记录自动/点击及实画。Android 手机和横屏平板验手势、全屏返回及已安装官方应用入口。TV 先确认官方支持宿主，验证遥控焦点；无法打开时显示官方房间二维码。 | 本轮唯一失败样本是空白。下播、密码/年龄/地区、断网分别按平台提示分类；无明确错误且超时提供官方链接，返回恢复分区和选中房。最小前置是平台确认支持的设备/地区与两个可访问的公开房，Windows 官网及内嵌都暂未证明首帧。 |

来源：[官方观看及嵌入](https://developers.sooplive.com/docs/api/broad-watch) · [官方分类](https://developers.sooplive.com/docs/api/broad-stream) · [应用注册](https://developers.sooplive.com/docs/api/getting-started) · [开发者条款](https://developers.sooplive.com/terms) · [统一站](https://www.sooplive.com/) · [迁移公告](https://sooplive.helpshift.com/hc/en/3-soop/faq/104-notice-soop-service-integration-data-migration/)。

## NAVER CHZZK

| 步骤 | 获取与产品实现 | 结果及待验 |
|---|---|---|
| ① 热门与候选 | `GET https://openapi.chzzk.naver.com/open/v1/lives?size=20`，按 `concurrentUserCount` 降序，指标是当前观众人数。首页可留两名候选，标「热门直播」。公开官网也有全站直播页 `/lives`，只作官方跳转或人工核对。 | 历史匿名 OpenAPI HTTP 401，保留该证据。本轮官网 talk 分区房卡实际见 2,021、842、658、634 等当前展示人数。两条房间入口见⑤⑥。获准应用验原序及跨页重复/跳项。 |
| ② 全量分类与中文 | `GET /open/v1/categories/search?query=<名称>&size=50`（默认 20）必填名称子串，未列游标。给 `categoryType`（GAME/SPORTS/ETC）、`categoryId/categoryValue/posterImageUrl`。稳定键用 type+ID，原韩文加人工校对中文名，海报权限确认后用图。 | 本轮 Orca `goto /category` 后跳到 `/category/ALL`，见 전체/게임/스포츠/엔터/기타 五个 UI 筛选标签，`talk` 有海报及 587 场标示，Lethal Company 有 6 场。UI 五 tab 与 OpenAPI 三枚举不能视为同一棵树。公开契约无法全量枚举含零开播类目，关键词猜测也无法保证覆盖。可选常用分类，或以获准的直播遍历建立「当前直播分类」索引，完整目录需要官方全集/合作契约。 |
| ③ 按区、分页及房卡 | `lives` 只有 `size`（1–20）和 `next=page.next`。按 `(categoryType,liveCategory)` 客户端筛选，`liveId` 场次去重，`channelId` 用于官方观看路径，列表投影 `liveThumbnailImageUrl/channelName/liveTitle/adult/openDate`。未完的已取样结果标「已加载」。 | 本轮 `goto /category/ETC/talk/lives` 见 LIVE、观众数、房卡标题/主播、成人标识和 `/live/{channelId}` 链接，官网分区页面可作为跳转。完整扫描量约为 `ceil(在线房量/20)` 请求，单 talk 587 场已给出至少 30 页的全站下界，但游标跨实时排序未承诺快照一致性。用注册应用先验 2 页、结束游标、类别精确性与重复；若预算允许才测试完整扫描。按区分页和完整性目前不承诺。 |
| ④ 认证、配额、权利 | 两个 API 都需 `Client-Id`/`Client-Secret`，端侧观众的登录态与应用鉴权分开，共享 secret 不能随发行包分发。官网访客能观看部分内容。 | 既有 401 未绕过。文档列 429 `TOO_MANY_REQUESTS`，未取得具体配额。用注册测试应用及官方条款/后台核配额和是否允许受控缓存、图片展示及分发。若无法安全保管应用 secret，降为官网入口。 |
| ⑤ 官方观看与外嵌 | 官方 `/live/{channelId}`。已核实官方 Clip 帮助涉及嵌入，未找到直播嵌入契约；产品先给「去平台观看」。 | 本轮 Windows Orca 无点击匿名进入 `/live/b33c957eac9335d38e4043c3dca97675`。可见 LIVE 场次标题，活动主 video 1920×1080，2.6 秒实测 `totalVideoFrames` 1888→2050，`currentTime` 60.48→63.09，另一个 video 0 帧。未计从导航到首帧的秒数。 |
| ⑥ 原位切房及控件 | 官方观看可在同一浏览器页导航到另一个频道。获准内嵌后再验同一产品播放器位、旧声音停止与取消、静音、全屏、有效档位，线路能力无契约。 | 本轮同标签转到 `/live/458f6ec20b034f49e0fc6d03921646d2`。观察到活动帧，但页面有 `광고 재생`，后续活动 video 位于广告容器（1080p，3715→3839），主 video 持续 0 帧。B 直播首帧、旧音轨、静音、全屏、档位及原位切房未验收。 |
| ⑦ 失败与端 | Windows 支持系统浏览器跳转，关闭外页返回原选择。Android 手机/平板先验官方 app 或系统浏览器接住链接，返回恢复焦点。官方已有 Android TV 应用，先核是否支持把频道链接交给它，验证遥控焦点及场次可看范围，必要时给手机扫码。 | 官网已实测 A 正常、B 广告尚无正片。官网帮助说明 TV 按房间有不同权限。最小前置是新鲜的两个可播房、预期下播样本、明确权限样本和可控断网设备。分别验证节目结束、权限/地区、暂时卡顿、退避及返回，无内嵌合同不纳入首页播放器。 |

来源：[直播 API](https://chzzk.gitbook.io/chzzk/chzzk-api/live) · [分类 API](https://chzzk.gitbook.io/chzzk/chzzk-api/category) · [认证与错误](https://chzzk.gitbook.io/chzzk/chzzk-api/tips) · [开发者中心](https://developers.chzzk.naver.com/) · [官网分类](https://chzzk.naver.com/category) · [Clip 帮助](https://help.naver.com/service/30044/contents/23258?lang=ko) · [官方 TV 应用](https://help.naver.com/service/30044/contents/24647?osType=COMMONOS)。

## 17LIVE 台湾

| 步骤 | 获取与产品实现 | 结果及待验 |
|---|---|---|
| ① 热门与候选 | 官网台湾热门 `https://17.live/en/suggested/TW`，官方 App 说明有「為你推薦」个性化和「精選」官方推荐，热门标签是正在开播内容。网页可见数字无可靠语义，禁止标实时人数。 | 历史 curl HTTP 403，本轮 Windows Orca 直接导航同页为 Access Denied。索引样本含台湾热门卡但缺当前确认；本轮没有两个可用在线候选。产品仅保留官方入口候选，验证平台许可的台湾访问环境后，确认两场活房及指标口径。 |
| ② 分类与中文 | 官方 App 有主题标签、区域、探索入口，繁中官网 `/zh-Hant/live`，`TW` 地区与语言分开。可保留台湾地区入口，等授权后按提供的分类 ID/层级/图做真分类。 | 文档未见全量两级树、类目图或映射；本轮未绕过地区入口阻断。需要官方列表/合作目录，核主题父子、图和访问条件，否则不承诺平台分区图墙。 |
| ③ 分区分页与房间 | 官方帮助说明可分享直播间、可设直播缩图。公开索引可见 `/zh-Hant/live/29713011` 等数字房号。等待目录契约以确定数字房号与频道/场次关系，直播状态、类目精确性、封面、主播、页尾规则。 | 本轮独立于目录打开公开索引房 `/zh-Hant/live/29713011`，Windows Orca 同样 Access Denied。索引可证明路径形状，不能证实时在线或分页。获准后取两页与一个真实主题并对照图、主播、状态和身份。 |
| ④ 认证与授权 | 官方 `17Guest` 指南说明网页未登录访客可观看并以 `17Guest` 出现在列表，帐号流程涉及独立互动权限。未得取得台湾第三方目录/配额/展示或播放授权。 | 本轮访问拒绝，无法判定为登录要求或地区政策，不重试拒绝路径。必要时向台湾官方企业渠道询问批准的目录 API、配额、字段和缓存许可、观众侧平台与 SDK。2020 BaaS 相关文章只作历史合作线索。 |
| ⑤ 官方观看及第三方播放 | 获准环境直接开官方分享房间，区分访客开播权限、播放前广告、登录、静态图，实测帧与手势。公开分享引导到官方平台；未找到台湾直播的官方公开 iframe/观众 SDK 条款。 | 本轮公开房间 Access Denied，无首帧，外嵌未试。官网帮助建议 Windows ≥8、Android ≥9 等观看规格，有些 Android 不支持高画质。三端未验证，禁止纳入内播。 |
| ⑥ 切房与控件 | 官方 App 帮助记载从「為你推薦」进入可上下切房，Android App v2.240.0 起，预览需要 Wi‑Fi；旧播放停止及是否自动未获实测。获准内嵌才做原位 A→B，验 B 正片、旧声音停止、静音、全屏、实际档与线路能力；主播侧开播画质说明不提供观众档位。 | 本轮目录及房间均被拒，切换和控件未测。官网、App 功能与第三方能力分别验收。 |
| ⑦ 失败与端 | Windows 以允许访问的系统浏览器验证两房和返回。Android 手机/平板用现有官方 App/系统浏览器验证链接交接、保留选房状态；电视官方支持未核实，若打不开采用手机扫码官方链接。 | 已验证 Access Denied 这一失败表现，保留明确「无法打开官方页面」和返回。短暂网络失败可有限重试，明确权限拒绝按官方提示。最小前置为平台许可环境、新鲜两房、正常/下播/权限/断网样本；返回验恢复滚动与焦点。 |

来源：[台湾热门](https://17.live/en/suggested/TW) · [繁中官网](https://17.live/zh-Hant/live) · [官方房间样本](https://17.live/zh-Hant/live/29713011) · [直播页指南](https://17mediahelp.zendesk.com/hc/en-us/articles/31062631004697) · [访客模式](https://17mediahelp.zendesk.com/hc/en-us/articles/31062816736409) · [分享](https://17mediahelp.zendesk.com/hc/en-us/articles/31061556233113) · [缩图](https://17mediahelp.zendesk.com/hc/en-us/articles/31063708190745) · [播放设备](https://17mediahelp.zendesk.com/hc/en-us/articles/48526305137945) · [台湾企业联系](https://tw.17.live/cn/contact-us.html)。
