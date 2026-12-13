# Irisoptic 平台网络直播功能完整开发方案（对标 `dart_simple_live`）

> **文档定位**：本文档是 Irisoptic 接入多平台网络直播（哔哩哔哩、斗鱼、虎牙、抖音）及统一直播账号凭据管理的**傻瓜式工程实施蓝图**。任意新会话或工程师只需按本文档的 **架构边界 -> 数据模型 -> 协议清单 -> FFI/C-ABI 接口 -> 三端 UI 映射 -> Phase 1~6 分步任务** 顺序执行，即可零猜测完成全栈落地。
>
> **交互原型基准**：三端（Windows Desktop / Android Phone / Android TV）完整交互原型已落地在 `/design` 目录：
> - 网络直播大厅：`/design/src/components/shared/NetLiveHubView.tsx`
> - 直播间播放器（弹幕 / SC / 屏蔽 / 画质与线路 / 定时关闭 / 纯音频 / 小窗 / 换台）：`/design/src/components/player/LiveRoomPlayer.tsx`
> - 统一账号凭据模块（接入 Irisoptic 凭据设置页）：`/design/src/components/shared/SettingsModules.tsx`（`LiveAccountsSection`）
> - 直播平台扫码 / 网页 / Cookie 授权弹窗：`/design/src/components/overlays/LiveAccountLoginModal.tsx`
> - 直播数据结构与纯逻辑单元测试：`/design/src/data/liveStreamCatalog.ts`、`/design/src/lib/liveLogic.ts`、`/design/src/lib/liveLogic.test.ts`

---

## 1. 对标目标与完整功能矩阵（100% 覆盖 `xiaoyaocz/dart_simple_live`）

对照 `https://github.com/xiaoyaocz/dart_simple_live`（涵盖 `simple_live_core`、`simple_live_app`、`simple_live_tv_app`），本方案要求实现以下全部功能，且账号管理完全收敛进 Irisoptic 自有的统一凭据体系：

| 模块 | `dart_simple_live` 能力项 | Irisoptic 落地方案与模块位置 | 端侧覆盖 |
| :--- | :--- | :--- | :--- |
| **平台覆盖** | 哔哩哔哩、斗鱼、虎牙、抖音四大平台 | 新增共享 Crate `shared/crates/iris-live`，统一 `LiveSite` Trait，支持后续扩展 Twitch/YouTube | Rust 共享核心，三端复用 |
| **首页与发现** | 平台热门/推荐直播间列表（分页）、全平台聚合热门 | `LiveSite::recommend_rooms(page)` + 首页“热门网络直播”卡片点击直进直播间 | Desktop / Phone / TV |
| **两级分类** | 平台一级分类 -> 二级分区网格 -> 分区房间列表（分页） | `LiveSite::categories()` + `LiveSite::category_rooms(sub_id, page)` | Desktop / Phone / TV |
| **聚合搜索** | 跨平台搜直播间 / 搜主播（双 Tab + 平台筛选 + 分页） | `LiveSite::search_rooms` / `LiveSite::search_anchors` + `IrisCore` 并发聚合 | Desktop / Phone / TV |
| **链接直达** | 粘贴任意平台直播间 URL / 分享文本 / 房间号直接打开直播间 | `iris_live::url_parser::parse_live_url`（支持 B站/斗鱼/虎牙/抖音 URL 及 `b23.tv` 短链 302 展开） | Desktop / Phone / TV |
| **直播间播放** | 房间状态（开播/未开播/预约）、标题/主播/头像/人气/公告、清晰度切换、同画质 CDN 线路切换、刷新流、自定义 Header 注入 | `LiveSite::room_detail` + `LiveSite::play_qualities` + `LiveSite::play_urls`；复用并升级 `iris-core/src/live_ops.rs` | ExoPlayer + libmpv |
| **实时弹幕与 SC** | 四平台 WebSocket 实时弹幕、醒目留言 (SuperChat)、礼物/进场提示可选、弹幕开关、字号/透明度/区域(25-100%)/速度/描边/加粗 | `LiveDanmakuClient` Trait（Rust 异步流）-> `FfiLiveDanmakuListener` / Qt Signal -> `IrisDanmakuOverlay` & `PlayerDanmakuOverlay.qml` | Desktop / Phone / TV |
| **弹幕屏蔽** | 关键词屏蔽 + 正则表达式屏蔽（`re:` 前缀），直播间内快捷增删与持久化 | `iris-store` `live_danmaku_shields` 表 + `iris_live::shield::DanmakuShieldFilter` | Desktop / Phone / TV |
| **播放器增强** | 全屏、画面比例（适应/填充/16:9/4:3）、锁屏、屏幕常亮、纯音频播放、小窗/PiP、定时关闭（15/30/60/90分）、下播自动退出、复制流地址、外部播放器/官方页打开、DLNA 投屏、直播间内快切已关注开播主播 | 原生播放器层 + `IrisLiveCastOps` 投屏复用 + TV 端 D-Pad 侧滑换台抽屉 | Desktop / Phone / TV |
| **关注与自定义分组** | 跨平台关注/取消关注、状态筛选（全部/直播中/未开播）、自定义分组标签（增删改、多标签绑定）、开播状态手动/定时并发刷新、开播置顶排序、导入/导出兼容 Simple Live 的 JSON | `iris-store` Migration v2 (`live_follows`, `live_follow_tags`, `live_follow_tag_links`) + `IrisCore` 限流并发刷新 | Desktop / Phone / TV |
| **直播观看历史** | 独立直播观看记录、单条删除、清空、严格遵守 Irisoptic 无痕播放开关 (`incognitoMode`) | `iris-store` `live_watch_history` 表 | Desktop / Phone / TV |
| **跨端同步** | 局域网设备同步（扫码/配对）+ WebDAV 云同步 + 本地 JSON 导入导出（**严禁同步凭据**） | 复用 `iris-lan` (9978 端口新增 `/api/live/*` 路由) + 复用现有 WebDAV 挂载引擎 | Desktop / Phone / TV |
| **账号与凭据管理** | B站扫码/网页/Cookie登录（解锁原画/完整弹幕/同步官方关注）、抖音 Cookie/网页登录（`ttwid`/`msToken`）、斗鱼/虎牙可选 Cookie | **统一放进 Irisoptic 自有凭据管理**（`iris-account` + `SecureStore`），设置页“安全凭据与账号”与 9 大网盘并列，平台间严格隔离 | Desktop / Phone / TV |

---

## 2. 总体架构与模块边界

### 2.1 分层架构图

```text
┌─────────────────────────────────────────────────────────────────────────────┐
│ 三端原生 UI（1:1 对照 /design 原型）                                        │
│  ├─ Android Mobile: ui-mobile (NetLiveScreen, LiveRoomPlayer, Settings)     │
│  ├─ Android TV:     ui-tv (TvNetLiveScreen, TvLivePlayer + 10ft 抽屉)        │
│  └─ Windows Qt/QML: qml/pages/NetLivePage.qml + LiveRoomOverlay.qml         │
├─────────────────────────────────────────────────────────────────────────────┤
│ 桥接层                                                                      │
│  ├─ Android: shared/crates/iris-ffi (UniFFI async + FfiLiveDanmakuListener) │
│  └─ Desktop: apps/desktop/rust/src/live_abi.rs -> CoreBridge.{h,cpp}        │
├─────────────────────────────────────────────────────────────────────────────┤
│ 业务编排层：shared/crates/iris-core                                         │
│  ├─ live_platform_ops.rs (推荐/分类/搜索/链接直达/房间解析/关注并发刷新/弹幕)│
│  ├─ live_account_ops.rs  (统一接入 iris-account + SecureStore，凭据校验/扫码)│
│  └─ live_ops.rs          (清晰度与线路分离策略，保留并扩展现有模型)          │
├───────────────────────────┬──────────────────────────┬──────────────────────┤
│ shared/crates/iris-live   │ shared/crates/iris-account│ shared/crates/iris-  │
│  ├─ trait LiveSite        │  ├─ AccountManager       │  store (SQLite v2)   │
│  ├─ sites/{bili,douyu,    │  ├─ SecretVault          │  ├─ live_follows     │
│  │         huya,douyin}   │  ├─ QrAuthSession        │  ├─ live_follow_tags │
│  ├─ danmaku/{ws protocols}│  ├─ PendingContinuation  │  ├─ live_history     │
│  ├─ url_parser.rs         │  └─ redact_sensitive_text│  └─ live_shields     │
│  └─ shield.rs             │                          │                      │
└───────────────────────────┴──────────────────────────┴──────────────────────┘
```

### 2.2 必须严守的 4 条架构与安全红线

1. **IPTV 与平台网络直播严格隔离**：现有的 IPTV（`lives[]`、M3U/TXT 歌单、`xmltv` 节目单、`LivePage.qml`、`IrisLiveCastOps.loadLiveChannels`）归属「电视」频道；本文档实现的平台直播归属「直播 / 网络直播」频道，绝不混用数据表、解析器与 UI 状态。
2. **凭据零泄漏红线**：
   - 所有直播平台 Cookie / `SESSDATA` / `ttwid` / Token 只能存入系统安全存储（Android `EncryptedSharedPreferences`/Keystore、Windows `Credential Manager`/DPAPI），由 `IrisCore.secure_store` 统一读写。
   - SQLite（`app_settings`、`live_*` 表）、日志文件、JSON 备份导出、局域网同步、WebDAV 同步中**严禁出现任何明文凭据**。所有日志必须经过 `iris_account::redact_sensitive_text`。
3. **凭据命名空间严格隔离**：网盘凭据前缀为 `pan_creds:<pan_id>`；直播平台凭据前缀统一为 `live_creds:<platform>`，对应 `iris_account::AccountKey::new("live_<platform>", "default")`，二者绝不共享 `CookieJar` 或凭证字段。
4. **清晰度与 CDN 线路分离**：必须先选择清晰度档位（如 `原画 4K`、`蓝光 1080P`），再在该档位下选择 CDN 线路（如主线 FLV / 备用线 HLS），不可将二者扁平混排；遇到需要登录的高画质档位，返回明确 `auth_required` 状态而非静默报错。

---

## 3. 统一凭据与账号管理设计（融入 Irisoptic 凭据中心）

### 3.1 复用现有 `iris-account` 与 `pan_creds_ops` 模式

Irisoptic 已有成熟的账号生命周期基础设施：
- `shared/crates/iris-account/src/lib.rs`：`AccountKey`、`AccountManager`、`SecretVault`、`SessionStatus`、`SessionVerifier`、`QrAuthSession`、`PendingContinuation`、`redact_sensitive_text`
- `shared/crates/iris-core/src/pan_creds_ops.rs`：`save_pan_creds` / `delete_pan_creds` / `list_pan_account_summaries` / `verify_pan_creds` / `build_masked_hint`
- `shared/crates/iris-core/src/pan_qr_ops.rs`：`start_pan_qr_login` / `poll_pan_qr_login` / `cancel_pan_qr_login`

直播平台账号管理采用**完全一致的存储与状态机规范**：

| 维度 | 规范定义 |
| :--- | :--- |
| `SecureStore` Key | `live_creds:bilibili`、`live_creds:douyin`、`live_creds:douyu`、`live_creds:huya` |
| `iris-account` `AccountKey` | `platform = "live_bilibili" \| "live_douyin" \| "live_douyu" \| "live_huya"`, `account_id = "default"` |
| `app_settings` 仅存非敏感元信息 | Key: `live_account_meta:<platform>` -> JSON `{ "configured": true, "display_name": "...", "uid": "...", "masked_hint": "SE****8e", "status": "valid", "last_checked_ms": 174... }` |
| 会话状态枚举 | 复用 `iris_account::SessionStatus`: `Unauthenticated \| Valid \| Checking \| PendingConfirm \| Expired` |
| 断点续作（Continuation） | 复用 `iris_account::PendingContinuation`：例如未登录点击 B站 `原画 4K` 或点击「同步 B站关注」时，保存 `PendingContinuation { action: "switch_live_quality" \| "sync_bili_follows", ... }`，扫码登录成功后自动恢复执行 |

### 3.2 四大平台鉴权实现细节

#### 1) 哔哩哔哩（`bilibili`）— 支持 扫码登录 + 网页登录 + Cookie 粘贴
- **二维码生成**：
  - `GET https://passport.bilibili.com/x/passport-login/web/qrcode/generate`
  - 返回 `data.url`（用 workspace 已有的 `qrcode` crate 生成二维码矩阵 `Vec<bool>`，与 `PanQrSessionInfo` 结构完全一致）及 `data.qrcode_key`。
- **二维码轮询**（每 2 秒，最长 180 秒，支持取消）：
  - `GET https://passport.bilibili.com/x/passport-login/web/qrcode/poll?qrcode_key={key}`
  - 状态码映射：
    - `86101` -> `WaitingScan`（未扫码）
    - `86090` -> `PendingConfirm`（已扫码待确认）
    - `86038` -> `Expired`（二维码已失效）
    - `0` -> `Confirmed`：从响应 `Set-Cookie` 及 `data.url` query 提取 `SESSDATA`、`DedeUserID`、`bili_jct`、`refresh_token`，再请求 `GET https://api.bilibili.com/x/frontend/finger/spi` 补齐 `buvid3` / `buvid4`，合并序列化写入 `SecureStore("live_creds:bilibili")`。
- **会话有效性校验**：
  - `GET https://api.bilibili.com/x/web-interface/nav`（携带存储的 Cookie）
  - `data.isLogin == true` -> `SessionStatus::Valid`，更新 `uname`、`mid`、`vipType` 及 WBI `img_url`/`sub_url` 缓存。
  - `data.isLogin == false` 或 HTTP 401 -> `SessionStatus::Expired`，保留提示并引导重新扫码。
- **同步官方关注列表**：
  - `GET https://api.live.bilibili.com/xlive/web-ucenter/user/following?page={p}&page_size=29`（需已登录态），分页拉取后合并写入本地 `live_follows` 表。

#### 2) 抖音（`douyin`）— 支持 网页登录 + Cookie 粘贴 + 匿名 `ttwid` 兜底
- **游客默认态**：请求 `GET https://live.douyin.com/` 读取响应头 `Set-Cookie` 中的 `ttwid` 和 `__ac_nonce` 缓存于内存（不写入已登录状态），保证未登录也能浏览与观看基础流。
- **用户主动登录 / Cookie 导入**：
  - 桌面端可拉起隔离 WebView2、Android 端可拉起独立 `WebView`（独立 `CookieManager` 清理后加载 `https://live.douyin.com/`），登录成功后捕获 `ttwid`、`msToken`、`sessionid` 等写入 `SecureStore("live_creds:douyin")`。
  - 同时支持手动粘贴整段 Cookie（解析 `key=value;` 键值对并去除多余空白）。
- **校验接口**：请求 `https://live.douyin.com/webcast/room/web/enter/?aid=6383&app_name=douyin_web&live_id=1&device_platform=web&web_rid=...` 验证能否正常返回房间 JSON 而非触发验证码拦截。

#### 3) 斗鱼（`douyu`）与虎牙（`huya`）— 游客优先 + 可选 Cookie 托管
- 二者绝大多数房间支持无 Cookie 观看与弹幕连接；在统一凭据页提供「网页登录 / Cookie 粘贴」入口，保存至 `live_creds:douyu` / `live_creds:huya`，在 HTTP 请求头按需附带并支持一键“立即检查”和“退出登录”（彻底删除 `SecureStore` 记录并清空内存缓存）。

---

## 4. 新增核心 Crate：`shared/crates/iris-live` 详细代码蓝图

### 4.1 工作区注册与目录结构

1. 在根目录 `/Cargo.toml` 的 `[workspace.members]` 新增 `"shared/crates/iris-live"`，并在 `[workspace.dependencies]` 中添加：
   ```toml
   iris-live = { path = "shared/crates/iris-live" }
   tokio-tungstenite = { version = "0.26", features = ["rustls-tls-webpki-roots"] }
   flate2 = "1.1"
   brotli = "7.0"
   regex = "1.11"
   ```
   > 复用 workspace 已有的 `tokio`、`reqwest`、`serde`、`serde_json`、`md-5`、`sha2`、`hmac`、`base64`、`url`、`qrcode`、`tracing`、`rquickjs`。

2. Crate 文件目录树（严格按此结构创建）：
   ```text
   shared/crates/iris-live/
   ├── Cargo.toml
   └── src/
       ├── lib.rs                 # 模块导出、LiveHubRegistry（4 平台聚合调度器）
       ├── model.rs               # 全部统一领域模型（平台/分类/房间/清晰度/线路/弹幕/SC）
       ├── error.rs               # LiveError（Offline / AuthRequired / RiskControl / Network / Parse）
       ├── traits.rs              # LiveSite & LiveDanmakuStream Trait 定义
       ├── url_parser.rs          # 4 平台分享链接与房间号解析 + 短链展开
       ├── shield.rs              # 弹幕关键词 + re: 正则屏蔽过滤器
       ├── sync_json.rs           # Simple Live JSON 关注列表导入/导出序列化器（零凭据）
       ├── sites/
       │   ├── mod.rs
       │   ├── bilibili.rs        # B站 API + WBI 签名 + 清晰度/线路 + 官方关注拉取
       │   ├── douyu.rs           # 斗鱼 API + ub98484234 签名（rquickjs）+ 清晰度/线路
       │   ├── huya.rs            # 虎牙页面/API + antiCode 防盗链签名 + 清晰度/线路
       │   └── douyin.rs          # 抖音 webcast API + ttwid/msToken 管理 + 清晰度/线路
       └── danmaku/
           ├── mod.rs
           ├── bilibili_ws.rs     # B站 16 字节帧头 + zlib/brotli 解压 + 30s 心跳
           ├── douyu_ws.rs        # 斗鱼 12 字节帧头 + STT 编解码 + 45s 心跳
           ├── huya_ws.rs         # 虎牙 Tars/JCE 二进制编解码 + WUP 订阅 + 60s 心跳
           └── douyin_ws.rs       # 抖音 Protobuf PushFrame + gzip 解压 + ACK + 10s 心跳
   ```

### 4.2 核心 Rust 数据模型与 Trait（`model.rs` & `traits.rs`）

```rust
// shared/crates/iris-live/src/model.rs
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum LivePlatform {
    Bilibili,
    Douyu,
    Huya,
    Douyin,
}

impl LivePlatform {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Bilibili => "bilibili",
            Self::Douyu => "douyu",
            Self::Huya => "huya",
            Self::Douyin => "douyin",
        }
    }
    pub fn account_platform_key(&self) -> String {
        format!("live_{}", self.as_str())
    }
    pub fn secure_store_key(&self) -> String {
        format!("live_creds:{}", self.as_str())
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LiveCategory {
    pub id: String,
    pub name: String,
    pub children: Vec<LiveSubCategory>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LiveSubCategory {
    pub id: String,
    pub parent_id: String,
    pub name: String,
    pub icon_url: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum LiveRoomState {
    Online,
    Offline,
    Scheduled,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LiveRoomItem {
    pub platform: LivePlatform,
    pub room_id: String,
    pub title: String,
    pub anchor_name: String,
    pub cover_url: String,
    pub avatar_url: Option<String>,
    pub category_name: String,
    pub online_count: u64,
    pub state: LiveRoomState,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LiveRoomDetail {
    pub platform: LivePlatform,
    pub room_id: String,
    pub real_room_id: String,
    pub title: String,
    pub anchor_name: String,
    pub anchor_avatar: String,
    pub cover_url: String,
    pub introduction: String,
    pub notice: String,
    pub online_count: u64,
    pub state: LiveRoomState,
    pub official_url: String,
    pub danmaku_bootstrap_json: String, // 平台私有弹幕建连参数（如 uid/cid/ttwid/lSid 等）
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LiveQuality {
    pub quality_id: String,       // 平台 qn / rate / ratio
    pub label: String,            // 如 "原画 4K" / "蓝光 1080P"
    pub requires_login: bool,
    pub sort_weight: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LivePlayUrl {
    pub quality_id: String,
    pub label: String,            // 如 "主线 CDN-1 (FLV)"
    pub url: String,
    pub protocol: String,         // "FLV" | "HLS"
    pub headers: BTreeMap<String, String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum LiveDanmakuEvent {
    Chat {
        user_name: String,
        content: String,
        color_rgb: u32,
        badge: Option<String>,
    },
    SuperChat {
        user_name: String,
        content: String,
        price_cny: u32,
        bg_color_hex: String,
        duration_sec: u32,
    },
    Gift {
        user_name: String,
        gift_name: String,
        count: u32,
    },
    OnlineCount {
        count: u64,
    },
    RoomOffline {
        reason: String,
    },
    SystemNotice {
        message: String,
    },
}
```

```rust
// shared/crates/iris-live/src/traits.rs
use async_trait::async_trait;
use tokio::sync::mpsc;
use tokio_util::sync::CancellationToken;

#[async_trait]
pub trait LiveSite: Send + Sync {
    fn platform(&self) -> LivePlatform;
    async fn categories(&self, cookie: Option<&str>) -> Result<Vec<LiveCategory>, LiveError>;
    async fn recommend_rooms(&self, page: u32, cookie: Option<&str>) -> Result<LiveRoomPage, LiveError>;
    async fn category_rooms(&self, sub_id: &str, parent_id: &str, page: u32, cookie: Option<&str>) -> Result<LiveRoomPage, LiveError>;
    async fn search_rooms(&self, keyword: &str, page: u32, cookie: Option<&str>) -> Result<LiveRoomPage, LiveError>;
    async fn search_anchors(&self, keyword: &str, page: u32, cookie: Option<&str>) -> Result<Vec<LiveAnchorItem>, LiveError>;
    async fn room_detail(&self, room_id: &str, cookie: Option<&str>) -> Result<LiveRoomDetail, LiveError>;
    async fn play_qualities(&self, detail: &LiveRoomDetail, cookie: Option<&str>) -> Result<Vec<LiveQuality>, LiveError>;
    async fn play_urls(&self, detail: &LiveRoomDetail, quality: &LiveQuality, cookie: Option<&str>) -> Result<Vec<LivePlayUrl>, LiveError>;
    async fn room_live_status(&self, room_id: &str, cookie: Option<&str>) -> Result<LiveRoomStatusSnapshot, LiveError>;
    async fn connect_danmaku(
        &self,
        detail: &LiveRoomDetail,
        cookie: Option<&str>,
        tx: mpsc::Sender<LiveDanmakuEvent>,
        cancel: CancellationToken,
    ) -> Result<(), LiveError>;
}
```

### 4.3 四大平台接口与实时弹幕协议速查表（直接照抄实现）

#### A. 哔哩哔哩 (`sites/bilibili.rs` & `danmaku/bilibili_ws.rs`)
- **HTTP 端点**：
  - 分类：`GET https://api.live.bilibili.com/room/v1/Area/getList?need_entrance=1&parent_id=0`
  - 推荐：`GET https://api.live.bilibili.com/xlive/web-interface/v1/second/getListByArea?platform=web&sort=online&page_size=30&page={page}`
  - 分区：`GET https://api.live.bilibili.com/xlive/web-interface/v1/second/getList?platform=web&parent_area_id={pid}&area_id={sid}&page={page}`
  - 搜房间/主播：`GET https://api.bilibili.com/x/web-interface/search/type?search_type=live_room|live_user&keyword={kw}&page={page}`（需 WBI 签名与 `buvid3` Cookie）
  - 房间详情：`GET https://api.live.bilibili.com/xlive/web-room/v1/index/getInfoByRoom?room_id={id}`（`room_info.live_status`: `1`=Online, `2`=轮播/Scheduled, `0`=Offline）
  - 播放流与画质：`GET https://api.live.bilibili.com/xlive/web-room/v2/index/getRoomPlayInfo?room_id={real_id}&protocol=0,1&format=0,1,2&codec=0,1&qn={qn}&platform=web&ptype=8&dolby=5`
    - 清晰度表：`accept_qn`（如 `10000`=原画, `400`=蓝光, `250`=超清, `150`=高清；未登录时若用户请求 `qn >= 10000` 或 `qn >= 400` 被截断，标记 `requires_login: true`）。
    - 同档多线路：遍历 `playurl_info.playurl.stream[].format[].codec[].url_info[]`，拼接 `{host}{base_url}{extra}`，播放头必带 `Referer: https://live.bilibili.com` 与桌面 `User-Agent`。
- **WebSocket 弹幕协议**：
  1. 先调用 `GET https://api.live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo?id={real_room_id}&type=0`（WBI 签名）获取 `host_list[0]` 和 `token`。
  2. 连接 `wss://{host}:{wss_port}/sub`。
  3. 帧头固定 **16 字节 Big-Endian**：`[packet_len: u32][header_len: u16 = 16][proto_ver: u16][op: u32][seq: u32]`。
  4. 建连后立刻发送认证包（`op=7, proto_ver=1`），Body JSON：`{"uid": uid_or_0, "roomid": real_room_id, "protover": 3, "buvid": buvid3, "platform": "web", "type": 2, "key": token}`。
  5. 每 30 秒发送心跳包（`op=2`，空 body）。
  6. 接收 `op=5` 业务包：
     - `proto_ver == 2`：使用 `flate2::read::ZlibDecoder` 解压后循环按 16 字节帧头拆子包；
     - `proto_ver == 3`：使用 `brotli::Decompressor` 解压后循环拆子包；
     - 解析子包 JSON `cmd`：`DANMU_MSG`（`info[1]` 文本、`info[2][1]` 用户名、`info[0][3]` 颜色）、`SUPER_CHAT_MESSAGE`、`SEND_GIFT`、`PREPARING`（触发 `RoomOffline`）。

#### B. 斗鱼 (`sites/douyu.rs` & `danmaku/douyu_ws.rs`)
- **HTTP 端点**：
  - 分类：`GET https://m.douyu.com/api/cate/list`
  - 推荐：`GET https://www.douyu.com/japi/weblist/apinc/allpage/6/{page}`
  - 分区：`GET https://www.douyu.com/gapi/rkc/directory/mixList/2_{sub_id}/{page}`
  - 搜索：`GET https://www.douyu.com/japi/search/api/searchShow?kw={kw}&page={page}&pageSize=20`
  - 房间详情：`GET https://www.douyu.com/betard/{room_id}`（`room.show_status == 1 && room.videoLoop == 0` 为 Online）
  - 播放流签名与画质：
    - `GET https://www.douyu.com/swf_api/homeH5Enc?rids={real_id}` 获取签名 JS 函数 `ub98484234`；
    - 使用 workspace 已有 `rquickjs` 在沙箱中执行 `ub98484234(rid, did, ts)` 得到 `v` 与 `sign` 参数；
    - `POST https://www.douyu.com/lapi/live/getH5Play/{real_id}` 表单提交 `v`, `did`, `tt`, `sign`, `cdn`, `rate`，返回 `data.multirates`（画质档位）、`data.cdnsWithName`（CDN 线路）以及 `data.rtmp_url + "/" + data.rtmp_live`。
- **WebSocket 弹幕协议**：
  1. 连接 `wss://danmuproxy.douyu.com:8506/`（失败回退 `8505` / `8504`）。
  2. 帧头固定 **12 字节 Little-Endian**：`[len: u32][len: u32][msg_type: u16 = 689(发)/690(收)][encrypt: u8 = 0][reserved: u8 = 0]`，Payload 末尾以 `\0` 结尾。
  3. STT 编码格式：`key@=val/key2@=val2/`（值内 `@` 转 `@A`，`/` 转 `@S`）。
  4. 建连发送 `type@=loginreq/roomid@={real_id}/` -> 收到登录响应后发送 `type@=joingroup/rid@={real_id}/gid@=-9999/`。
  5. 每 45 秒发送心跳：`type@=mrkl/`。
  6. 接收解析 `type@=chatmsg`（`nn` 用户名、`txt` 弹幕、`col` 颜色代码映射）与 `type@=rss`（`ss@=0` 触发 `RoomOffline`）。

#### C. 虎牙 (`sites/huya.rs` & `danmaku/huya_ws.rs`)
- **HTTP 端点**：
  - 分类：`GET https://live.cdn.huya.com/liveconfig/game/bussLive?bussType={1|2|3|8}`
  - 推荐/分区：`GET https://www.huya.com/cache.php?m=LiveList&do=getLiveListByPage&gameId={gid}&tagAll=0&page={page}`
  - 搜索：`GET https://search.cdn.huya.com/?m=Search&do=getSearchContent&q={kw}&uid=0&v=4&typ=-5&livestate=0&rows=20&start={offset}`
  - 房间详情与流地址：
    - `GET https://mp.huya.com/cache.php?m=Live&do=profileRoom&roomid={room_id}` 或解析 `https://m.huya.com/{room_id}` 内嵌 `HNF_GLOBAL_INIT`；
    - 提取 `stream.baseSteamInfoList`（各 CDN 节点的 `sFlvUrl`/`sHlsUrl`、`sStreamName`、`sFlvAntiCode`）与 `stream.vMultiStreamInfo`（画质 `iBitRate`）；
    - 防盗链签名计算：`wsTime`（16 进制过期时间戳）、`seqid = uid + ts_ms`、按 `fm` base64 解码模板计算 `wsSecret = md5(...)`，拼装完整 FLV/HLS URL。
- **WebSocket 弹幕协议**：
  1. 连接 `wss://cdnws.api.huya.com/`。
  2. 实现精简 Tars/JCE 二进制读写器（约 180 行纯 Rust，无额外重依赖），封装 `WebSocketCommand { iCmdType, vData }`。
  3. 建连发送 `iCmdType = 16`（`WSRegisterGroupReq`），订阅分组 `["live:{lYyid}", "chat:{lYyid}"]`。
  4. 每 60 秒发送心跳字节 `0x00, 0x03, 0x1d, 0x00, 0x00, 0x69, 0x00, 0x00, 0x00, 0x69, 0x10, 0x03, 0x2c, 0x3c, 0x4c, 0x56, 0x08, 0x6f, 0x6e, 0x6c, 0x69, 0x6e, 0x65, 0x75, 0x69, 0x66, 0x0f, 0x4f, 0x6e, 0x43, 0x6c, 0x69, 0x65, 0x6e, 0x74, 0x52, 0x65, 0x61, 0x64, 0x79, 0x00`。
  5. 接收 `iCmdType = 7`（`WSPushMessage`）：`lUri == 1400` 解码 `MessageNotice`（昵称、弹幕文本、颜色），`lUri == 8006` 解码 `AttendeeCountNotice`（实时人气）。

#### D. 抖音 (`sites/douyin.rs` & `danmaku/douyin_ws.rs`)
- **HTTP 端点**：
  - Cookie 预热：`GET https://live.douyin.com/` 获取 `ttwid`（若用户已在统一凭据库配置抖音 Cookie，优先使用用户凭据）。
  - 分类与推荐：`GET https://live.douyin.com/webcast/web/partition/detail/room/v2/?aid=6383&app_name=douyin_web&live_id=1&device_platform=web&count=15&offset={offset}&partition={pid}&partition_type={ptype}`
  - 房间详情与流：`GET https://live.douyin.com/webcast/room/web/enter/?aid=6383&app_name=douyin_web&live_id=1&device_platform=web&enter_from=web_live&cookie_enabled=true&web_rid={web_rid}`
    - 解析 `data.data[0]`：`status == 2` 为 Online，`stream_url.live_core_sdk_data.pull_data.stream_data`（JSON 字符串）包含 `origin`/`uhd`/`hd`/`sd` 各清晰度及 FLV/HLS 多线路。
  - 搜索：`GET https://www.douyin.com/aweme/v1/web/live/search/?keyword={kw}&offset={offset}&count=15&search_channel=aweme_live`（若遇到风控返回空/403，返回 `LiveError::RiskControl`，UI 提示在统一凭据中更新抖音 Cookie）。
- **WebSocket 弹幕协议**：
  1. 连接 `wss://webcast5-ws-web-lf.douyin.com/webcast/im/push/v2/?app_name=douyin_web&version_code=180800&webcast_sdk_version=1.0.14&room_id={real_room_id}&user_unique_id={uid}&signature={sig}`（携带 `Cookie: ttwid=...`）。
  2. 使用轻量 Protobuf 解码器（手工 varint/length-delimited 或 `prost`）解析外层 `PushFrame`：
     - `payload_type == "msg"` -> 若 header 含 `compress_type=gzip`，使用 `flate2::read::GzDecoder` 解压为 `Response`；
     - 若 `Response.need_ack == true`，立即回发 `PushFrame { log_id, payload_type: "ack", payload: internal_ext }`；
     - 遍历 `Response.messages`：`WebcastChatMessage`（弹幕）、`WebcastGiftMessage`（礼物）、`WebcastRoomUserSeqMessage`（在线人数）、`WebcastControlMessage`（`status == 3` 触发 `RoomOffline`）。
  3. 每 10 秒发送 `PushFrame { payload_type: "hb" }` 心跳。

### 4.4 URL 链接解析器正则表（`url_parser.rs`）

| 平台 | 支持输入样例 | 提取规则 |
| :--- | :--- | :--- |
| 哔哩哔哩 | `https://live.bilibili.com/90421`、`https://b23.tv/xxxxx`、`bilibili:90421` | 正则 `live\.bilibili\.com/(?:h5/)?(\d+)`；`b23.tv` 先做一次 HEAD/GET 禁止自动跟随读取 `Location` 后再匹配 |
| 斗鱼 | `https://www.douyu.com/331088`、`https://m.douyu.com/331088`、`douyu.com/topic/xxx?rid=331088` | 正则 `(?:www\.\|m\.)?douyu\.com/(?:topic/[^?]+\?rid=\|)(\d+)` |
| 虎牙 | `https://www.huya.com/778201`、`https://m.huya.com/lpl` | 正则 `(?:www\.\|m\.)?huya\.com/([a-zA-Z0-9_-]{2,32})` |
| 抖音 | `https://live.douyin.com/512044`、`https://v.douyin.com/xxxxx` | 正则 `live\.douyin\.com/([a-zA-Z0-9_-]{2,32})`；`v.douyin.com` 短链 302 展开后匹配 |

---

## 5. SQLite 持久化与跨端同步（`iris-store` Migration v2）

### 5.1 数据库迁移 DDL（编辑 `shared/crates/iris-store/src/migrations.rs`）

当前 `iris-store` 处于 `version: 1`，新增 `version: 2` 迁移如下（**严格不含任何凭据列**）：

```sql
-- Migration v2: Platform Network Live Persistence (No credentials stored here)
CREATE TABLE IF NOT EXISTS live_follows (
    id TEXT PRIMARY KEY,                  -- "{platform}:{room_id}"
    platform TEXT NOT NULL,               -- "bilibili" | "douyu" | "huya" | "douyin"
    room_id TEXT NOT NULL,
    anchor_name TEXT NOT NULL,
    avatar_url TEXT NOT NULL DEFAULT '',
    cover_url TEXT NOT NULL DEFAULT '',
    title_snapshot TEXT NOT NULL DEFAULT '',
    last_live_status TEXT NOT NULL DEFAULT 'offline', -- "online" | "offline" | "scheduled"
    last_viewer_count INTEGER NOT NULL DEFAULT 0,
    followed_at_ms INTEGER NOT NULL,
    updated_at_ms INTEGER NOT NULL,
    UNIQUE(platform, room_id)
);

CREATE TABLE IF NOT EXISTS live_follow_tags (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL UNIQUE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at_ms INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS live_follow_tag_links (
    follow_id TEXT NOT NULL,
    tag_id TEXT NOT NULL,
    PRIMARY KEY (follow_id, tag_id),
    FOREIGN KEY (follow_id) REFERENCES live_follows(id) ON DELETE CASCADE,
    FOREIGN KEY (tag_id) REFERENCES live_follow_tags(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS live_watch_history (
    id TEXT PRIMARY KEY,                  -- "{platform}:{room_id}"
    platform TEXT NOT NULL,
    room_id TEXT NOT NULL,
    anchor_name TEXT NOT NULL,
    title TEXT NOT NULL,
    cover_url TEXT NOT NULL DEFAULT '',
    watched_at_ms INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS live_danmaku_shields (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    pattern TEXT NOT NULL UNIQUE,         -- 纯关键词或 "re:<regex>"
    created_at_ms INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_live_follows_status ON live_follows(last_live_status, last_viewer_count DESC);
CREATE INDEX IF NOT EXISTS idx_live_history_time ON live_watch_history(watched_at_ms DESC);
```

### 5.2 Simple Live JSON 兼容导入/导出格式

在 `iris-live/src/sync_json.rs` 实现双向兼容：
- 支持直接导入 `dart_simple_live` 原版导出的 JSON 数组（元素含 `siteId`、`roomId`、`userName`、`face`、`tag`）。
- 导出使用 `schema: "irisoptic-simple-live-v1"` 包装对象（含 `tags`、`follows`、`shields`），与原版字段对齐，且**单元测试必须断言导出 JSON 字符串不包含 `SESSDATA` / `cookie` / `ttwid` / `token`**。

### 5.3 局域网同步（`iris-lan`）与 WebDAV 同步

- **局域网同步（复用 9978 端口）**：在 `shared/crates/iris-lan` 新增 2 个只读/合并端点：
  - `GET /api/live/sync-bundle` -> 返回关注列表、分组标签、弹幕屏蔽词、最近直播观看历史（支持按需勾选，默认脱敏无凭据）。
  - `POST /api/live/sync-bundle` -> 与本机 `live_follows` / `live_follow_tags` / `live_danmaku_shields` 做幂等合并（按 `(platform, room_id)` 去重，保留更新时间戳较新者）。
- **WebDAV 同步**：复用现有 WebDAV 挂载配置，将同一份 `SyncBundle` JSON 上传/下载至 `/Irisoptic/live_sync_v1.json`。

---

## 6. `iris-core` 编排、`iris-ffi` (UniFFI) 与 Desktop C-ABI 完整接口清单

### 6.1 `IrisCore` 新增方法（`shared/crates/iris-core/src/live_platform_ops.rs` & `live_account_ops.rs`）

```rust
// 1. 统一直播账号凭据（严格复用 SecureStore + iris-account）
pub fn list_live_account_summaries(&self) -> Result<Vec<LiveAccountSummary>, IrisError>;
pub async fn save_live_account_cookie(&self, platform: &str, raw_cookie: &str) -> Result<LiveAccountVerifyResult, IrisError>;
pub async fn verify_live_account(&self, platform: &str) -> Result<LiveAccountVerifyResult, IrisError>;
pub fn logout_live_account(&self, platform: &str) -> Result<(), IrisError>;
pub async fn start_live_qr_login(&self, platform: &str) -> Result<LiveQrSessionInfo, IrisError>; // B站扫码
pub async fn poll_live_qr_login(&self, session_id: &str) -> Result<LiveQrPollResult, IrisError>;
pub fn cancel_live_qr_login(&self, session_id: &str) -> bool;

// 2. 直播发现、分类、搜索、链接直达与播放解析
pub async fn live_categories(&self, platform: &str) -> Result<Vec<LiveCategory>, IrisError>;
pub async fn live_recommend_rooms(&self, platform: &str, page: u32) -> Result<LiveRoomPage, IrisError>;
pub async fn live_category_rooms(&self, platform: &str, sub_id: &str, parent_id: &str, page: u32) -> Result<LiveRoomPage, IrisError>;
pub async fn live_search(&self, platform: Option<&str>, keyword: &str, mode: LiveSearchMode, page: u32) -> Result<LiveSearchResult, IrisError>;
pub async fn live_parse_share_url(&self, input: &str) -> Result<ParsedLiveRoomRef, IrisError>;
pub async fn live_enter_room(&self, platform: &str, room_id: &str) -> Result<LiveRoomSessionBundle, IrisError>;
pub async fn live_resolve_play_urls(&self, platform: &str, room_id: &str, quality_id: &str) -> Result<LivePlayUrlBundle, IrisError>;

// 3. 实时弹幕连接管理（单房间单活，切房自动取消旧 Token）
pub async fn live_start_danmaku(&self, platform: &str, room_id: &str, listener: Arc<dyn LiveDanmakuSink>) -> Result<String, IrisError>; // returns session_id
pub fn live_stop_danmaku(&self, session_id: &str);

// 4. 关注、自定义标签、历史、屏蔽词与 JSON 导入导出
pub fn live_list_follows(&self) -> Result<Vec<LiveFollowRecord>, IrisError>;
pub fn live_toggle_follow(&self, record: LiveFollowUpsert) -> Result<bool, IrisError>;
pub async fn live_refresh_follows_status(&self) -> Result<Vec<LiveFollowRecord>, IrisError>; // 内部 Semaphore(6) 并发限流
pub async fn live_sync_bilibili_follows(&self) -> Result<u32, IrisError>; // 未登录返回 IrisError::AuthRequired
pub fn live_list_follow_tags(&self) -> Result<Vec<LiveFollowTag>, IrisError>;
pub fn live_create_follow_tag(&self, name: &str) -> Result<LiveFollowTag, IrisError>;
pub fn live_delete_follow_tag(&self, tag_id: &str) -> Result<(), IrisError>;
pub fn live_assign_follow_tags(&self, follow_id: &str, tag_ids: Vec<String>) -> Result<(), IrisError>;
pub fn live_list_history(&self, limit: u32) -> Result<Vec<LiveWatchHistoryRecord>, IrisError>;
pub fn live_record_history(&self, entry: LiveWatchHistoryRecord) -> Result<(), IrisError>; // 内部检查 incognito_mode
pub fn live_clear_history(&self) -> Result<(), IrisError>;
pub fn live_list_danmaku_shields(&self) -> Result<Vec<String>, IrisError>;
pub fn live_add_danmaku_shield(&self, pattern: &str) -> Result<(), IrisError>;
pub fn live_remove_danmaku_shield(&self, pattern: &str) -> Result<(), IrisError>;
pub fn live_export_follows_json(&self) -> Result<String, IrisError>;
pub fn live_import_follows_json(&self, raw_json: &str) -> Result<LiveImportReport, IrisError>;
```

### 6.2 Android UniFFI 扩展（`shared/crates/iris-ffi/src/live_types.rs`）

- 在现有 `live_types.rs` 中追加 `FfiLiveCategory`、`FfiLiveRoomItem`、`FfiLiveRoomDetail`、`FfiLiveQuality`、`FfiLivePlayUrl`、`FfiLiveAccountSummary`、`FfiLiveFollowRecord`、`FfiLiveDanmakuEvent`。
- 新增 UniFFI Callback Interface：
  ```rust
  #[uniffi::export(callback_interface)]
  pub trait FfiLiveDanmakuListener: Send + Sync {
      fn on_event(&self, session_id: String, event: FfiLiveDanmakuEvent);
      fn on_connection_state(&self, session_id: String, state: String, message: Option<String>);
  }
  ```
- 修改后执行现有绑定生成脚本更新 `apps/android/core-bridge/src/main/kotlin/uniffi/iris_ffi/iris_ffi.kt`。

### 6.3 Windows Desktop C-ABI 扩展（`apps/desktop/rust/src/live_abi.rs` & `CoreBridge`）

- 遵循 `apps/desktop/rust/src/source_pack_abi.rs` 的 JSON 返回范式（所有函数以 `catch_ffi_string` 包裹，调用方用 `iris_desktop_free_string` 释放）：
  - `iris_desktop_live_list_accounts` / `iris_desktop_live_save_cookie` / `iris_desktop_live_verify_account` / `iris_desktop_live_logout_account` / `iris_desktop_live_start_qr` / `iris_desktop_live_poll_qr` / `iris_desktop_live_cancel_qr`
  - `iris_desktop_live_categories` / `iris_desktop_live_recommend` / `iris_desktop_live_category_rooms` / `iris_desktop_live_search` / `iris_desktop_live_parse_url` / `iris_desktop_live_enter_room` / `iris_desktop_live_resolve_urls`
  - `iris_desktop_live_follows_ops`（查询/切换关注/并发刷新/B站同步/标签 CRUD/JSON 导入导出）
  - `iris_desktop_live_danmaku_start(handle, platform, room_id, callback_fn, user_data)` & `iris_desktop_live_danmaku_stop(handle, session_id)`：C 回调由 `CoreBridge.cpp` 通过 `QMetaObject::invokeMethod(..., Qt::QueuedConnection)` 安全转发至 Qt 主线程 `liveDanmakuReceived(QVariantMap event)` 信号。

---

## 7. 三端原生 UI 与播放器接入清单（严格映射 `/design` 原型）

### 7.1 原型 -> 原生页面映射表

| `/design` 原型文件 | Android Mobile 原生落点 | Android TV 原生落点 | Windows Qt/QML 原生落点 |
| :--- | :--- | :--- | :--- |
| `SettingsModules.tsx` (`LiveAccountsSection`) | `ui-mobile/.../SettingsScreen.kt`「安全凭据与账号」区（紧邻网盘凭据） | `ui-tv/.../TvSettingsScreen.kt` 第 `06` 组（紧邻网盘凭据） | `qml/pages/SettingsPage.qml` `accounts` 子页（紧邻 `PanAccountsSection`） |
| `LiveAccountLoginModal.tsx` | `LiveAccountLoginSheet.kt`（扫码 + 内嵌 WebView + Cookie） | `TvLiveAccountLoginDialog.kt`（大屏二维码扫码 + 局域网手机辅助输入 Cookie） | `qml/components/LiveAccountLoginModal.qml`（扫码 + WebView2/Cookie） |
| `NetLiveHubView.tsx` | `ui-mobile/.../NetLiveScreen.kt`（直播 Tab 下「网络直播」分段，5 子视图：关注/推荐/分类/搜索/历史） | `ui-tv/.../TvNetLiveScreen.kt`（主导航「直播」Tab，10ft 焦点网格） | `qml/pages/NetLivePage.qml`（顶栏「直播」Tab，独立于 IPTV `LivePage.qml`） |
| `LiveRoomPlayer.tsx` | `ui-mobile/.../LiveRoomScreen.kt`（竖屏分栏 + 横屏全屏 + PiP + 纯音频前台服务） | `ui-tv/.../TvLivePlayerScreen.kt`（全屏画布 + 遥控器菜单键呼出侧栏：画质/线路/弹幕/屏蔽/定时/换台） | `qml/components/LiveRoomOverlay.qml`（左侧 `MpvVideoItem` + `PlayerDanmakuOverlay.qml` + 右侧可折叠弹幕/SC/换台栏） |

### 7.2 播放器与弹幕引擎接线要点

1. **HTTP Headers 透传（防 403 关键）**：
   - **Android ExoPlayer**：将 `LivePlayUrl.headers`（尤其是 B站 `Referer: https://live.bilibili.com`、`User-Agent`）写入 `DefaultHttpDataSource.Factory().setDefaultRequestProperties(headers)`；若流为 FLV（`.flv`），优先使用项目已集成的 `libmpv` 或 FFmpeg 扩展渲染。
   - **Windows libmpv**：在 `MpvVideoItem` 加载流前通过 `mpv_set_property_string(mpv, "http-header-fields", ...)` 注入 Header，并设置 `cache=yes`、`demuxer-lavf-o=reconnect=1,reconnect_streamed=1,reconnect_delay_max=3` 以提升弱网断流自恢复能力。
2. **实时弹幕喂入**：
   - 在 Rust `LiveDanmakuClient` 收到事件前先过一遍 `DanmakuShieldFilter`，未命中屏蔽词的事件才回调到 UI 层。
   - Android 复用 `apps/android/player/.../danmaku/IrisDanmakuOverlay.kt` 新增 `pushRealtimeDanmaku(text, colorArgb)` 方法；Windows 复用 `apps/desktop/qml/components/PlayerDanmakuOverlay.qml` 新增 `appendLiveDanmaku(msg)`。
   - SuperChat (SC) 独立渲染在侧栏/顶栏置顶卡片区，不挤占滚动弹幕轨道。
3. **纯音频 / 定时关闭 / 下播退出 / PiP**：
   - **纯音频模式**：libmpv 设置 `vid=no`；ExoPlayer 通过 `TrackSelectionParameters.Builder().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)` 停用视频轨，Android 端启动带媒体通知的 Foreground Service 支持息屏听直播。
   - **定时关闭**：在 `IrisAppViewModel` / `QTimer` 维护倒计时，归零时平滑停止播放与弹幕连接。
   - **下播自动退出**：当 `LiveDanmakuEvent::RoomOffline` 到达且用户开启 `autoExitOnOffline` 时，延迟 3 秒提示并自动返回大厅；若关闭该开关则切换为「主播已下播」静态状态卡。
   - **TV 遥控器键位**：`DPAD_UP/DOWN` 切已关注开播主播（可选开关）、`MENU`/`DPAD_RIGHT` 呼出画质/线路/弹幕/换台抽屉、`DPAD_CENTER` 显隐 HUD、`BACK` 关闭抽屉或退出直播间。

---

## 8. 傻瓜式分阶段开发手册（Phase 1 ~ Phase 6）

> **给执行会话的指令**：严格按 Phase 1 -> Phase 6 顺序实施。每个 Phase 结束后必须运行该阶段列出的测试命令，全部通过后再进入下一阶段。

### Phase 1：搭建 `iris-live` 基础框架、数据模型、链接解析、屏蔽词与 SQLite v2
- **新建/修改文件**：
  - `/Cargo.toml`（加入 `shared/crates/iris-live` 及 `tokio-tungstenite`/`flate2`/`brotli`/`regex`）
  - `/shared/crates/iris-live/Cargo.toml`
  - `/shared/crates/iris-live/src/{lib.rs,model.rs,error.rs,traits.rs,url_parser.rs,shield.rs,sync_json.rs}`
  - `/shared/crates/iris-store/src/migrations.rs`（追加 Migration `version: 2` DDL）
  - `/shared/crates/iris-store/src/live_repo.rs`（CRUD：关注、标签、标签关联、直播历史、弹幕屏蔽词）
- **必跑验证命令**：
  ```bash
  cargo test -p iris-live
  cargo test -p iris-store
  ```
- **验收标准**：4 平台 URL 解析（含短链正则）、关键词+正则弹幕屏蔽、Simple Live JSON 导入导出（且零凭据断言）、SQLite v1->v2 迁移及 CRUD 单测 100% 通过。

### Phase 2：统一直播账号凭据接入（`iris-account` + `iris-core/src/live_account_ops.rs`）
- **新建/修改文件**：
  - `/shared/crates/iris-core/src/live_account_ops.rs`（`list_live_account_summaries`、`save_live_account_cookie`、`verify_live_account`、`logout_live_account`、`start/poll/cancel_live_qr_login`）
  - `/shared/crates/iris-core/src/lib.rs`（挂载 `LiveHubRegistry` 与 `live_qr_sessions` Map）
  - `/shared/crates/iris-core/src/backup_ops.rs`（确认备份导出绝不包含 `live_creds:*`）
- **必跑验证命令**：
  ```bash
  cargo test -p iris-account
  cargo test -p iris-core live_account
  ```
- **验收标准**：使用 mock HTTP fetcher 验证 B站扫码状态机（Waiting -> PendingConfirm -> Confirmed 写入 `SecureStore` / Expired 清理）、Cookie 脱敏摘要、`logout` 彻底清除 `SecureStore`、日志输出不含任何 `SESSDATA`/`ttwid`。

### Phase 3：实现四大平台站点解析与实时弹幕协议（`sites/*` & `danmaku/*`）
- **新建/修改文件**：
  - `/shared/crates/iris-live/src/sites/{mod.rs,bilibili.rs,douyu.rs,huya.rs,douyin.rs}`
  - `/shared/crates/iris-live/src/danmaku/{mod.rs,bilibili_ws.rs,douyu_ws.rs,huya_ws.rs,douyin_ws.rs}`
  - `/shared/crates/iris-core/src/live_platform_ops.rs`（含关注状态 `Semaphore(6)` 并发限流刷新、B站官方关注同步、`incognitoMode` 历史拦截、单活弹幕会话管理）
- **必跑验证命令**：
  ```bash
  cargo test -p iris-live
  cargo test -p iris-core live_platform
  ```
- **验收标准**：
  - 每个平台均具备离线 fixture 单元测试：分类解析、推荐/搜索解析、房间详情（开播/未开播）、清晰度与多 CDN 线路分离、弹幕二进制帧解包（B站 zlib/brotli、斗鱼 STT、虎牙 Tars、抖音 Protobuf+gzip）。
  - 验证 B站未登录选择 `原画 4K` 返回 `auth_required`，登录后返回可用高码率流。

### Phase 4：打通双端桥接层（UniFFI & Desktop C-ABI）与局域网/WebDAV 同步
- **新建/修改文件**：
  - `/shared/crates/iris-ffi/src/live_types.rs` & `/shared/crates/iris-ffi/src/lib.rs`
  - `/shared/crates/iris-lan/src/lib.rs`（新增 `/api/live/sync-bundle` GET/POST）
  - `/apps/desktop/rust/src/live_abi.rs` & `/apps/desktop/rust/src/lib.rs`
  - `/apps/desktop/cpp/src/CoreBridge.{h,cpp}`（异步封装 + `liveDanmakuReceived` 信号）
  - 重新生成 `/apps/android/core-bridge/src/main/kotlin/uniffi/iris_ffi/iris_ffi.kt`
- **必跑验证命令**：
  ```bash
  cargo test -p iris-ffi
  cargo test -p iris-lan
  cargo check -p iris-desktop-bridge
  ```
- **验收标准**：Rust workspace 全量编译通过，Android Kotlin UniFFI 绑定与 Desktop C++ 头文件符号一一对齐。

### Phase 5：Android Mobile & Android TV 原生 UI 与播放器落地
- **新建/修改文件**：
  - `/apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisNetLiveOps.kt`（接入 `IrisAppViewModel` 与 `IrisUiState`）
  - `/apps/android/feature-state/src/main/kotlin/app/irisoptic/featurestate/IrisLiveAccountOps.kt`（接入统一凭据状态）
  - `/apps/android/player/src/main/kotlin/app/irisoptic/player/danmaku/IrisDanmakuOverlay.kt`（支持实时弹幕推送、字号/区域/透明度/速度调节）
  - Mobile：`NetLiveScreen.kt`、`LiveRoomScreen.kt`、`LiveAccountLoginSheet.kt`、在 `SettingsScreen.kt` 凭据区挂载 `LiveAccountsSection`
  - TV：`TvNetLiveScreen.kt`、`TvLivePlayerScreen.kt`（10ft D-Pad 抽屉与换台）、`TvLiveAccountLoginDialog.kt`、在 `TvSettingsScreen.kt` Group 06 挂载 `LiveAccountsSection`
- **必跑验证命令**：
  ```bash
  ./gradlew :feature-state:testDebugUnitTest :app:compileMobileDebugKotlin :app:compileTvDebugKotlin
  ```
- **验收标准**：对照 `/design` 原型检查全部 5 个子视图、统一凭据页、B站扫码登录自动续切原画 4K、弹幕与屏蔽词实时生效、定时关闭/纯音频/PiP/投屏可用。

### Phase 6：Windows Desktop Qt/QML 原生 UI 与播放器落地 + 端到端回归
- **新建/修改文件**：
  - `/apps/desktop/qml/pages/NetLivePage.qml`（顶栏“直播”页，5 子视图 + 链接直达栏）
  - `/apps/desktop/qml/components/LiveRoomOverlay.qml`（`MpvVideoItem` + `PlayerDanmakuOverlay.qml` + 弹幕/SC/画质/线路/定时/换台侧栏 + 置顶小窗）
  - `/apps/desktop/qml/components/settings/LiveAccountsSection.qml`（挂载至 `SettingsPage.qml` 的 `accounts` 子页）
  - `/apps/desktop/qml/components/LiveAccountLoginModal.qml`（扫码 / WebView2 / Cookie）
- **必跑验证命令**：
  ```bash
  cargo test --workspace
  cmake --build apps/desktop/build --config Release
  ```
- **防踩坑核对表（上线前必查）**：
  - [ ] 切换直播间或关闭播放器时，旧房间 WebSocket 弹幕任务已通过 `CancellationToken` 立即释放，无内存/连接泄漏。
  - [ ] 关注列表批量刷新开播状态限制并发数 `<= 6`，并带有 429 指数退避，防止触发平台风控封 IP。
  - [ ] B站 / 抖音播放流请求头完整透传 `Referer` 与 `User-Agent`，切换 CDN 线路不会导致画面卡死。
  - [ ] 开启无痕模式后进入任意直播间，确认 `live_watch_history` 无新增写入。
  - [ ] 导出配置备份、导出 Simple Live JSON、局域网同步与 WebDAV 同步抓包核查，确认零 Cookie / SESSDATA / Token 泄露。
