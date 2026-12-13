# 平台直播历史调研：从房间、登录到清晰度和实际播放

此文保留上游调查依据。当前产品仅接应用内播放与换房，接入流程与验收见[平台直播开发手册](integrations/platform-live.md)。

> **完整开发方案**：对应 `dart_simple_live` 100% 能力覆盖、统一凭据接入、协议蓝图、FFI/C-ABI 清单与分阶段执行手册，见 **[platform-live-implementation-plan.md](platform-live-implementation-plan.md)**；三端交互原型见 `/design`。

研究的是实现，不是收集直播地址。TVBox 的配置只是把站点注册进来；直播聚合客户端需要自己处理房间、账号、播放授权、清晰度、线路及频道下播。本文区分 **源码能证实、官方文档能证实、实际网络取样能证实**，三者不能相互替代。

## 1. TVBox 和直播聚合客户端各怎么做

- **TVBox 通用壳**：将直播规则作为 `sites[]` 中的 Spider，与普通影视站共用首页、分类、搜索、详情、播放等入口。平台分类可以伪装成点播分类，房间可以伪装成影片条目，清晰度/线路也可以借用选集或播放线路。具体映射由站点适配器决定，不是每个配置都一样。另有 `lives[] → 分组 → 频道 → 线路`，适合 IPTV；它和平台房间不是同一种数据。饭太硬系镜像里的虎牙和斗鱼在 `sites` 内，使用 JS 规则；**未运行其私有规则**，不能确认该版本如何处理登录或画质。早期样本与历史方案见[样本](archive/source-sample-survey.md)、[FongMi SiteApi](https://github.com/FongMi/TV/blob/e296b5905ddb2ba34914f55c205b8cfb92279bc6/app/src/main/java/com/fongmi/android/tv/api/SiteApi.java#L83-L167)。
- **专门的聚合客户端**：[Simple Live 的 `LiveSite` 接口][slsite] 把分类/推荐、房间搜索、房间详情、查清晰度、按清晰度取播放地址拆成独立方法。客户端可以统一显示房间和档位，同时让各平台适配器处理结构差异。Irisoptic 可参考这种分工，不必把房间和画质假装成影片和剧集。
- **直播网址解析工具**：[Streamlink][slplugins] 证明「先确认房间是否在线，再取可用媒体候选」和「按来源档位/CDN 组织候选」是不同步骤。社区代码是行为证据，不等于稳定公开接口；不照搬私有签名、内置凭据或降低 TLS 安全性的做法。

## 2. 逐平台核对

| 平台 | 已看到的独立实现方式 | 登录、合法播放与可选档位的结论 |
|---|---|---|
| **虎牙** | [Streamlink 虎牙实现][huya]从房间数据拿 CDN 列表和码率列表，组合成「某 CDN + 某码率」的 HTTP-FLV 候选。 | [官方小程序 SDK][huyaofficial]公开了当前直播间上下文、主播和用户等能力；[小程序播放方法][huyaplay]是给当前房间播放已有 URL，不证明给第三方提供任意房间的观看地址。是否可用官方播放/授权方案需按开放合作范围核对；未验证扫码或登录后档位。 |
| **斗鱼** | [Streamlink 斗鱼实现][douyu]先判在线，拿默认播放结果；有 `multirates` 时逐档取对应地址，没有列表则只提供当前源。说明有些平台需要**换档重新取地址**。 | [斗鱼开放平台][douyuofficial]有直播服务入口，但未确认应用资格、观看流 API、扫码和档位权限。没有可核实的授权取流契约时，跳转官方房间或标为不支持内播。 |
| **哔哩哔哩直播** | [Simple Live 扫码页][biliqr]出码、轮询、成功后收会话并交账号服务；[账号服务][biliaccount]持久化后注入直播适配器，[直播适配器][biliquality]独立获取档位、按所选档位取地址。该客户端有独立账户入口，不证明 TVBox 会在点高画质时弹码。另一个 [Streamlink B 站实现][bilistream]可区分下播及不同媒体候选。 | **社区源码已证实扫码会话与直播适配器能够关联**，没有真实扫码测试，不能承诺「登录后必给某档」。[B 站开放平台][biliofficial]有账号授权和直播能力，但开播/消息权限不等于观众播放权限。参考实现日志甚至包含会话，不能照搬其存储与日志路径。 |
| **抖音直播** | [Simple Live 抖音适配器][dy]有房间列表、详情与会话输入；[账户服务][dyaccount]给适配器设置会话，说明仓目录和账号可以独立管理。 | 这不是官方授权契约。社区代码中的默认或客户端标识 Cookie 不等于真实用户登录，也不证明任何当前档位。尚未核实适合 Irisoptic 的官方观看授权，不能硬编码社区会话。 |
| **Twitch** | [Helix 目录][twitchapi]需应用或用户令牌；[设备授权][twitchauth]支持输入受限设备；[官方嵌入播放器][twitchembed]与目录 API 分离，交互组件提供 `getQualities` / `setQuality` 能力。 | 应用令牌可读目录，不等于用户已登录或拥有观看资格。播放器只按当前会话返回的档位做选择，受嵌入宿主、平台和账户条件影响；未验证实际客户端可嵌入。 |
| **YouTube Live** | [视频资源][ytdata]可给直播预定/实际开播信息；[官方 IFrame API 修订][ytref]明确不再支持查询/设置播放画质。 | 即使能列房间或嵌入播放，也不可承诺 Irisoptic 自定义清晰度菜单。应由官方播放器管理画质，或跳转；不从目录 API 推断直接媒体地址。 |

用官方房间、官方嵌入、授权 SDK 或合作接口都有可能，但是否可用要分别核对 Android 手机/平板/TV 与 Windows 的宿主约束（应用/域名注册、平台规定、输入与全屏）。**没有开放观看授权时，不把私有取流、网页登录的会话提取或访问限制规避当成必有后备方案。**

## 3. 自己的完整实现链

```text
打开直播 → 选平台／搜索房间 → 获取房间状态
  → 未开播：展示离线或预告；可单独提供回放入口（若平台允许）
  → 已开播：查当前账号下的播放能力
       → 匿名可看：直接播放允许的档位
       → 必须登录或用户选择了需要账号的功能：启动该平台的授权
          → 成功后重新查房间和档位，恢复刚才的操作
       → 播放权益不足／地区限制／无授权内播：提示原因或打开官方房间
  → 进入播放后：自动档／手动档、线路、音轨、弹幕独立控制
```

### 登录不只是弹一个码

- 分开看 **目录授权、观看会话、具体房间或档位的权益、互动权限**。免费房间可能匿名可看；登录提高哪些能力要实测。直播目录不因用户未登录而一律不可用，也不因为持有 Token 就声称所有房间可播。
- TV 有官方设备授权时，用电视显示官方验证地址/短码（可将官方 URL 画成二维码），手机确认，设备按给定间隔检查结果；区分待授权、拒绝、过期、限速和取消，遵从 [`RFC 8628`](https://www.rfc-editor.org/rfc/rfc8628.html) 与平台约定。手机/平板/Windows 优先平台 SDK 或系统浏览器授权（见 [RFC 8252](https://www.rfc-editor.org/rfc/rfc8252.html)；如平台支持，使用授权码 + PKCE）。只有平台授权支持相应会话时才用 Cookie，不能造一个自己的二维码把浏览器会话导出来。
- 会话按 **平台、账户、作用域** 分开，网盘与直播不共享 Cookie；客户端不记录、导出或跨站转发凭据。Kotlin 用 [Android Keystore](https://developer.android.com/privacy-and-security/keystore) 中的密钥保护会话，Rust/Windows 用 [Credential Manager 或 DPAPI](https://learn.microsoft.com/en-us/windows/win32/secbp/handling-passwords)；前台退出时清理本地状态并按平台支持撤销。关闭页面或换房后，迟到的登录结果不能自动跳回旧房；会话能刷新则合并并发刷新，确认失效才提示重新登录。

### 清晰度的四种实现，不混成「换线路」

| 类型 | UI 和播放器怎么做 |
|---|---|
| **自适应 HLS/DASH** | 从主清单和播放器轨道发现候选，过滤不可解码轨道。默认「自动」，可选已识别的分辨率/帧率；只有实测轨道允许的情况下才标手动锁定。Android Kotlin 可参考 [Media3 轨道选择][media3]；Rust/Windows 按实际播放器的轨道 API 验证，不提前锁内核。 |
| **每档一个地址或档位 ID** | 适配器给出允许的档位；点一个档位，重新解析同一房间的播放请求，有新地址后切换。旧流尽量保留到新流可用，失败时退回原档位或明确提示；不要为填菜单提前请求所有档位。 |
| **官方播放器代管** | 只有官方 API 暴露可用档位才做自定义菜单；否则保留平台播放器自己的选项，不在壳里显示假的「1080p」。 |
| **单档 / 权限不足 / 不支持** | 单档不做无意义的菜单；平台明确声明需登录的档位才显示「登录可尝试」。平台会员/付费、地域或设备限制不通过重试和降级绕过。 |

建议分别存 `QualityOption`（平台标识、显示名、可选分辨率/帧率/码率、权限要求）、`StreamCandidate`（线路/CDN/协议/有效期），以及当前播放器回报的**实际生效档位**。同档换 CDN 是换线路；选 720p 是换画质；从 HLS 换 HTTP-FLV 是换媒体交付方式。跨跳转只记偏好（自动、画质优先、流畅优先），不把某平台的「蓝光」枚举映射为固定像素。弹幕是独立实时数据流，能拉视频不代表能发弹幕；回放、时移也不能由「直播在线」推出。

## 4. 鉴活与体验验收

- 同一房间候选的健康值按协议、网络和账户条件分开；确认房间下播直接结束，不继续重试；401/明确授权失效刷新会话，403 不自动认成「未登录」；429 退避。切换清晰度与手动换线均取消旧请求，失败有界回退，仅对平台允许且身份明确的相同房间候选操作。
- 已实际 `curl` 读取 [Mux 公共 HLS 测试主清单][mux]，看到 **5 条变体**，含 1920×1080、1280×720、848×480、512×288、320×184 及码率/编码字段。这个样本是**点播**，证实标准清单如何描述多档，不证实直播换档。另一公共直播样本主清单能读，但子清单返回 **404**；不能标为可播，没观察到连续直播序号。
- 待实测：每个获准平台的匿名/已登录档位对比，扫码确认/取消/过期/复用，账号变更，离线与限制状态；对可持续更新的授权直播样本测实际首帧、自动降档、手动升档、旧档恢复、同档换线、断网重连、房间下播。TV 需验证遥控焦点和手机扫码，Windows 需验证系统浏览器回跳及播放器轨道 API。没有在本轮登录平台账号、运行远程规则、播放或解码国内平台媒体；不把社区源码、官方文档或两个 HTTP 样本写成生产可用承诺。

[slsite]: https://github.com/xiaoyaocz/dart_simple_live/blob/master/simple_live_core/lib/src/interface/live_site.dart#L30-L80
[slplugins]: https://streamlink.github.io/plugins.html
[huya]: https://github.com/streamlink/streamlink/blob/f7be2514407ccda542f0d113066827d48414f09b/src/streamlink/plugins/huya.py#L78-L146
[douyu]: https://github.com/streamlink/streamlink/blob/f7be2514407ccda542f0d113066827d48414f09b/src/streamlink/plugins/douyu.py#L166-L224
[bilistream]: https://github.com/streamlink/streamlink/blob/f7be2514407ccda542f0d113066827d48414f09b/src/streamlink/plugins/bilibili.py#L197-L221
[huyaofficial]: https://dev.huya.com/docs/miniapp/dev/sdk/
[huyaplay]: https://dev.huya.com/docs/miniapp/dev/sdk/hy-ext-player-play-video/
[douyuofficial]: https://open.douyu.com/functional/
[biliqr]: https://github.com/xiaoyaocz/dart_simple_live/blob/master/simple_live_app/lib/modules/mine/account/bilibili/qr_login_controller.dart#L37-L98
[biliaccount]: https://github.com/xiaoyaocz/dart_simple_live/blob/master/simple_live_app/lib/services/bilibili_account_service.dart#L19-L80
[biliquality]: https://github.com/xiaoyaocz/dart_simple_live/blob/master/simple_live_core/lib/src/bilibili_site.dart#L125-L202
[biliofficial]: https://open.bilibili.com/doc
[dy]: https://github.com/xiaoyaocz/dart_simple_live/blob/master/simple_live_core/lib/src/douyin_site.dart
[dyaccount]: https://github.com/xiaoyaocz/dart_simple_live/blob/master/simple_live_app/lib/services/douyin_account_service.dart
[twitchapi]: https://dev.twitch.tv/docs/api/reference/streams/
[twitchauth]: https://dev.twitch.tv/docs/authentication/getting-tokens-oauth/#device-code-grant-flow
[twitchembed]: https://dev.twitch.tv/docs/embed/video-and-clips/#interactive-frames-for-live-streams-and-vods
[ytdata]: https://developers.google.com/youtube/data/reference/rest/v3/videos
[ytref]: https://developers.google.com/youtube/iframe_api_revision_history
[media3]: https://developer.android.com/media/media3/exoplayer/track-selection
[mux]: https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8
