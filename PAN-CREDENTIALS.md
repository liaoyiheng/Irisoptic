# 网盘登录与凭据技术说明（客户端 ↔ 源包）

> 适用：Irisoptic 客户端（管登录与保存凭据）+ 源包（管使用、按需刷新、回写）。
> 源包侧代码：`src/engine/sites/_bases/pan/install.ts`（读/写/映射）与 `drivers/*.ts`。

## 0. 契约总则

1. **读写接口**（客户端实现，挂在 `irisHost` 上）：
   - `getPanCreds(panId) → Record<string, string> | null`：读该盘的全部凭据字段
   - `savePanCreds(panId, fields) → boolean`：**合并写入**（只更新传入的字段，不是整包替换）
2. **panId**：`quark`、`uc`、`baidu`、`p123`、`p115`、`p139`、`p189`、`guangya`、`thunder`。
3. **值全是字符串**：需要 JSON 的字段（`p139.session`、`thunder.thunderCfg`、`p139.device`）存成 **JSON 文本字符串**。
   空串 / 缺字段 = 未配置。
4. **读取顺序**（源包 `install.ts` 的 `readCreds`）：本次请求注入的 `ctx.creds`（`setActiveCreds`）→ 宿主 `getPanCreds(panId)`。
5. **刷新回写**：源包调用 `persistPanCreds(panId, fields)` → 宿主的 `savePanCreds`。
   规则：**只写非空字段**；刷新接口一返回新值立刻写，不等后续步骤成功；宿主若同步回显，下次 `getPanCreds` 立即读到新值；
   宿主不回显时驱动闭包内也保留新值。并发刷新用 single-flight 合并（如 `pan139:refresh`、`thunder:refresh`）。
6. **源包不负责登录**：只做「用 + 刷」。登录（扫码/验证码/账号密码/Cookie）由客户端完成并写入对应字段。
   缺凭据或凭据失效时，驱动抛 `PanError`（`code=5` 未配置 / `code=6` 失效），文案可直接展示。

## 1. 字段总表

| panId | 字段 | 登录/来源 | 源包刷新 | 回写字段 |
| --- | --- | --- | --- | --- |
| `quark` | `cookie` | 客户端登录夸克网盘（WebView/扫码）拿 Cookie | `auth/pc/flush` 合并 set-cookie | `cookie` |
| `uc` | `cookie`（`access_token`、`device_id` 仅兼容旧设置，驱动目前不用） | 客户端登录 UC 网盘拿 Cookie | `auth/pc/flush` 合并 set-cookie | `cookie` |
| `baidu` | `cookie`；可选 `ukWhitelist` | 客户端登录百度网盘拿 Cookie（需含 BDUSS） | 无 | — |
| `p123` | `cookie`（token 文本 / JSON / 账号密码 JSON 均可） | 客户端登录 123 拿 token；或源包用账号密码换 token | 无 | — |
| `p115` | `cookie` | 客户端登录 115 网页版拿 Cookie（UID/CID/SEID/KID） | 无 | — |
| `p139` | `device`、`session`、`cookie`、`user` | 客户端登录移动云盘得到 `session`（会话 JSON）；`device` 由源包自动生成 | `refreshToken` | `session`、`cookie`、`user`、`device` |
| `p189` | `access_token`、`session_key`、`session_secret`、`family_session_key`、`family_session_secret`、可选 `refresh_token`、`cookie` | 客户端天翼云盘登录拿会话 | `refresh_token` 或 `sessionKey → accessToken` 链路 | 新 token / 会话密钥各字段 |
| `guangya` | `access_token`、`refresh_token`、`token_type`、`sub`、`kaiser_folder` | 客户端扫码登录光鸭拿 Bearer Token | `account.guangyapan.com/v1/auth/token` | 同上各字段 |
| `thunder` | `thunderCfg`（JSON 文本，内含设备与令牌）；兼容扁平 `accessToken/refreshToken/tokenType` | 客户端完成迅雷账号登录 + 设备信息 | `xluser-ssl.xunlei.com/v1/auth/token` | 整段 `thunderCfg` |
| `direct` | 无 | — | — | — |

旧设置键（Wex 风格，仅作兼容，读时经 `KEY_MAP` 映射到上述字段）：

```
Wex_baidu_cookie     → baidu.cookie
Wexfnw_baiduuk       → baidu.ukWhitelist
Wex_quark_cookie     → quark.cookie
Wex_pan115_cookie    → p115.cookie
Wex_ucpan_cookie     → uc.cookie
Wex_ucpan_token      → uc.access_token
Wex_ucpan_device_id  → uc.device_id
Wex_123_Login        → p123.cookie
Wex_new139_device    → p139.device
Wex_new139_session   → p139.session
Wex_139_cookie       → p139.cookie
Wex_139_user         → p139.user
thunderCfg           → thunder.thunderCfg
```

---

## 2. 各盘详解

### 2.1 quark（夸克）— `quark.cookie`

- **字段**：`cookie`（字符串，浏览器 Cookie 形态）。
- **登录**：客户端打开夸克网盘登录页（扫码/手机号）后取 Cookie；旧实现要求串里含 `pus`（`__puus` 系列）。
- **源包**：
  - 分享列表（`request`）可用 Cookie 也可匿名；
  - `parse` 时先 `GET drive-pc.quark.cn/1/clouddrive/auth/pc/flush?...` 合并 `set-cookie` → `persistPanCreds("quark", { cookie })`，闭包 `liveCookie` 立即生效；
  - 播放地址走 `member_type`（SUPER_VIP 直接 `/file/download`；否则社交通道取 token 再 `/file/download`）。
- **失效**：接口返回 Cookie 类错误 → `PanError(6, "quark", …)`。

### 2.2 uc（UC 网盘）— `uc.cookie`

- **字段**：`cookie`（主用）；`access_token`、`device_id` 仅为旧设置键兼容，当前驱动不读。
- **登录**：客户端登录 `drive.uc.cn` 取 Cookie。
- **源包**：
  - `unlimited` 模式匿名走分享下载，不需要 Cookie；
  - 转存/播放：`GET pc-api.uc.cn/1/clouddrive/auth/pc/flush?pr=UCBrowser&fr=pc&uc_param_str=` 合并 `set-cookie`
    → `persistPanCreds("uc", { cookie })`，并立刻在本次实例生效（闭包 `liveCookie`）；
  - 取别名 `x-pan-token` 等见 `uc.ts`。
- **失效**：缺 Cookie → `PanError(5, …)`。

### 2.3 baidu（百度网盘）— `baidu.cookie`

- **字段**：`cookie`（需含 `BDUSS`）；可选 `ukWhitelist`（逗号/空白分隔的分享者 uk，旧设置 `Wexfnw_baiduuk`，用于临时目录清理，见清理文档）。
- **登录**：客户端登录 `pan.baidu.com` 取 Cookie。
- **源包不刷新 Cookie**，只做派生：
  - `bdstoken`：`GET /api/loginStatus`
  - `uid`：`mbd.baidu.com/userx/v1/info/get`
  - `BDCLND`（sekey）：分享 `pwd` 经 `/share/verify` 得到 `randsk`，拼进请求 Cookie（不回写宿主）
- **失效**：缺 Cookie → 5；`uid` 取不到 → 6（提示重新配置）。

### 2.4 p123（123 网盘）— `p123.cookie`

- **字段**：`cookie` 实际装的是「123 凭据」，驱动接受四种形态：
  1. 纯 token（可带 `Bearer ` 前缀）
  2. JSON `{"token":"..."}`
  3. Cookie 串里的 `token=...`
  4. 账号密码 JSON `{"passport":"...","password":"...","remember":true}`（源包调 `login.123pan.com/api/user/sign_in` 换 `data.token`，仅缓存在闭包，不落盘）
- **登录**：建议客户端登录后把 token 写入 `p123.cookie`（纯 token 或 JSON 均可）。
- **源包不刷新 token**。

### 2.5 p115（115 网盘）— `p115.cookie`

- **字段**：`cookie`（115 网页登录 Cookie，通常含 `UID`、`CID`、`SEID`、`KID`）。
- **登录**：客户端登录 `115.com` 网页版取 Cookie；可用 `GET https://my.115.com/?ct=ajax&ac=nav` 验证（`state:true` 才算登录）。
- **源包不刷新 Cookie**。
- **注意**：播放走 115 App 分享接口，依赖作者的 jx1/jx2 中转（LoadNiMa 加解密已在源包本地实现，密钥按本地日期变化）；详见 `docs/PAN-115-RELAY.md`。
- 账号额度（如“本月存储额度不足…”）属于账号状态，不是凭据失效；需要客户端提示用户。

### 2.6 p139（移动云盘 139）— `p139.{device,session,cookie,user}`

- **字段**：
  - `device`：设备指纹 JSON（`brand/model/os/screen/deviceId/deviceInfo/userAgent/createdAt`）。**缺失时源包自动生成**并 `persistPanCreds("p139", { device })`，客户端可不管。
  - `session`：登录态 JSON（`account/phone/userDomainId/token/authorization/时间戳`），由客户端登录移动云盘后写入。
  - `cookie`：`session.authorization` 的镜像；`user`：`session.account` 的镜像（驱动会同步回写）。
- **刷新**：`POST https://user-njs.yun.139.com/user/auth/refreshToken`，body `{"clientType":"414"}`，请求头带设备指纹与 session 信息；
  当 token 已过期或 5 分钟内到期时触发；新的 `session/cookie/user` 立刻 `persistPanCreds("p139", …)`，闭包里同步生效；并发用 `withSingleFlight("pan139:refresh")`。
- **注意**：`session` 是完整 JSON 文本，客户端保存时不要拆开覆盖。

### 2.7 p189（天翼云盘 189）— `p189.*`

- **字段**：`access_token`、`session_key`、`session_secret`、`family_session_key`、`family_session_secret`，可选 `refresh_token`、`cookie`。
- **登录**：客户端完成天翼云盘登录后把上述会话字段写入 `p189`。
- **源包刷新**（按顺序尝试）：
  1. 有 `refresh_token`：`POST https://open.e.189.cn/api/oauth2/refreshToken.do?grantType=refresh_token&format=json`
  2. 否则用当前 `access_token`：`GET https://api.cloud.189.cn/getSessionForPC.action` 换一整套会话密钥
  3. 再用 `session_key`：`GET https://api.cloud.189.cn/open/oauth2/getAccessTokenBySsKey.action`（MD5 签名）
  - 新字段立刻 `persistPanCreds("p189", …)` 并缓存；请求遇 `InvalidAccessToken` 等会自动刷新并重试一次。
- 分享目录接口不需要登录态；只有取播放地址需要 `access_token`。

### 2.8 guangya（光鸭）— `guangya.*`

- **字段**：`access_token`、`refresh_token`、`token_type`、`sub`、`kaiser_folder`。
  也接受旧设置 `Wex_GuangYa_Cache`（或 `cache`/`token` 字段里的 JSON 同名字段）。
- **登录**：客户端扫码登录光鸭网盘后写入 Bearer Token 相关字段。
- **刷新**：`access_token` 是 JWT，`exp` 在 300 秒内时用 `refresh_token` 调 `account.guangyapan.com/v1/auth/token` 换新；
  新值立刻 `persistPanCreds("guangya", { access_token, refresh_token, token_type, sub, kaiser_folder })`。
- 分享目录接口匿名可用；转存、列自己网盘、取下载地址需要 Token。
- 会员：`api.guangyapan.com/assets/v1/get_assets`（`vipStatus !== 3` 视为会员）决定原画直连还是代理。

### 2.9 thunder（迅雷）— `thunder.thunderCfg`（JSON 文本）

- **字段**（整段存成 `thunderCfg` 字符串）：
  `deviceId`、`deviceSign`、`peerId`、`accessToken`、`refreshToken`、`tokenType`、`userId`、`expireTime`、
  `captchaToken`、`authVersion`、`authPackage`、`authClientId`；客户端登录用的 `mobile`、`sms*` 等字段源包原样保留。
  另兼容扁平字段 `accessToken` / `refreshToken` / `tokenType`（`thunderCfg` 缺字段时回退）。
- **登录**：客户端完成迅雷账号登录（手机 + 验证码等），把设备与令牌一起写成 `thunderCfg` JSON 写入 `thunder.thunderCfg`。
- **源包**：
  - 设备字段缺失时自动生成并回写；
  - `accessToken` 过期前 5 分钟用 `refreshToken` 调 `https://xluser-ssl.xunlei.com/v1/auth/token` 换新（`refresh_token` 会轮替）；
  - 新 `thunderCfg` 整段 `persistPanCreds("thunder", { thunderCfg })`，并发用 `withSingleFlight("thunder:refresh")`；
  - `captchaToken` 由驱动调 `xluser-ssl.xunlei.com/v1/shield/captcha/init` 重新获取并回写同一 JSON。
- 分享列表匿名可用；转存/列网盘/取 PLAY 地址需要登录。

### 2.10 direct（直链）

无凭据。`match` 只看 `http(s)` + 媒体后缀，排在注册表最后。

---

## 3. 客户端实现清单

1. `getPanCreds(panId)` / `savePanCreds(panId, fields)` 落到安全存储（`savePanCreds` 做合并更新，返回是否成功）。
2. 为每个盘提供登录入口，登录成功后写入上表对应字段（注意 JSON 字段以字符串存）。
3. 登录态展示/校验：可调各盘自身的校验接口（如 115 的 `my.115.com/?ct=ajax&ac=nav`、夸克/UC 的任意带 Cookie 接口）。
4. 处理 `PanError`：`code=5` 引导登录；`code=6` 引导重新登录（不要清掉已有字段，等新值覆盖）；其它错误直接展示 `message`。
5. 草稿级判断：`p139.session`、`thunder.thunderCfg` 是 JSON 字符串，更新时请整体替换为新 JSON（驱动会回写整段）。
6. 账号状态类错误（115 额度不足等）与凭据分开提示。
