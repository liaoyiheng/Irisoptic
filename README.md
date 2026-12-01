# Irisoptic

面向 Android 手机、平板、TV（Kotlin）与 Windows（Rust）的播放器项目。当前只初始化了 Git 和调研文档；参考 TVBox 的实现方法，不导入上游源码、界面、插件或节目源。

- [功能清单：交给设计出图](docs/feature-list-for-design.md)
- [TVBox 实现调研：接口、数据、菜单与播放链路](docs/tvbox-implementation-research.md)
- [跨端实现手册：从导入配置到播放](docs/implementation-walkthrough.md)
- [真实配置样本：饭太硬、王二小、直播与节目单](docs/source-sample-survey.md)
- [独立采集与鉴活：数据源、增量更新与播放探测](docs/independent-acquisition-and-probing.md)
- [平台直播：房间、扫码授权、清晰度与换线](docs/platform-live-research.md)

## 当前范围

当前继续调研点播，重点是普通影视与网盘的聚合搜索、按需登录和播放。一级导航保留「直播」入口，直播功能后续单独设计与开发，不作为点播的前置依赖。已有直播调研保留，届时可参考 [Simple Live](https://github.com/xiaoyaocz/dart_simple_live) 和 [Streamlink](https://streamlink.github.io/)。入口预留不代表直播功能已经可用。

### 账号与登录状态

在「设置 → 账号与授权」集中管理各平台和网盘的会话。同一平台、同一账号在授权范围内跨来源复用；不同账号和平台独立。页面显示账号、状态（未登录、有效、待确认、已失效）、上次检查时间，并提供「立即检查」「重新登录」「退出」。以后直播需要登录也复用此页面。

优先用平台支持的刷新机制续期；不能续期时，只在平台允许的范围内定期做低频、轻量的登录检查，同时在使用前按需验证。不靠频繁请求强行保活；断网、超时和限流标为「待确认」，不要求用户重新扫码。确认失效后在管理页提示；用户选择重新登录后，支持扫码的平台显示二维码，其他平台走官方授权。播放时遇到失效，登录成功后继续原来的条目，不让用户重新搜索。凭据仅存本机安全存储，不进入仓配置、日志或导出文件。
