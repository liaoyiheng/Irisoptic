# Irisoptic Liquid Glass 设计规范手册 (v2)

本手册为 Irisoptic 跨端影院产品（TV 10-foot、Desktop、Tablet、Phone）的统一视觉与交互落地规范，融合 iOS 27 / macOS 27 Golden Gate Liquid Glass 材质语言、客厅大屏 10-foot 专项准则与 `gemini-frontend-design` 克制排版纪律。

核心令牌与样式文件：
- 令牌 CSS：[irisoptic-liquid-glass.css](../tokens/irisoptic-liquid-glass.css)
- 令牌 JSON：[irisoptic-liquid-glass.json](../tokens/irisoptic-liquid-glass.json)
- 核心样式表：[liquid-glass.css](../src/styles/liquid-glass.css)

---

## 1. 视觉与液态玻璃材质体系

### 1.1 根容器挂载规范

所有平台预览、主题、玻璃模式、强调色与动效缩放类统一挂载在 `.iris-stage-root` 上（`:root` 同步提供默认深色回退）：

- 主题类：默认深色，`.theme-light` 切换浅色，`.dark-forced` 在浅色模式下为全出血详情页与全屏播放器强制回切深色表面。
- 玻璃模式类：默认 Clear，`.glass-tinted` 启用高饱和加厚玻璃，`.glass-tv-perf` 启用 TV 端性能降级玻璃。
- 强调色类：默认 Crimson，`.accent-prism`（极光蓝），`.accent-aurora`（青碧）。
- 比例与动效类：`.tv-scale`（TV 字号升阶），`.slow-motion`（4 倍慢放演示），`.reduced-motion`（与系统 `prefers-reduced-motion: reduce` 等效）。

### 1.2 五类液态玻璃容器层级

所有玻璃容器统一包含 `backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-sat))`（含 `-webkit-` 前缀）、`1px solid var(--glass-rim)` 外框、`inset 0 1px 0 var(--glass-inset)` 顶部高光内边线及分层投影。

| 类名 | 用途 | 背景变量 | 典型圆角与阴影定位 |
|---|---|---|---|
| `.lg-surface` | 常规浮层、控制面板、设备卡片 | `var(--glass-bg)` | `14px` 至 `18px`，基础层次投影 `var(--glass-shadow)` |
| `.lg-capsule` | 底部悬浮播放胶囊、分段切换条、搜索胶囊 | `var(--capsule-bg)` | `9999px`（`--radius-pill`），中等悬浮投影 |
| `.lg-popover` | 右键上下文菜单、画质/音轨弹出层、对话框 | `var(--popover-bg)` | `14px` 至 `16px`，最强景深投影（`24px 60px`） |
| `.lg-sidebar` | Desktop 与 Tablet 横屏侧边导航栏 | `var(--sidebar-bg)` | 全高贴边或 `16px` 悬浮侧栏，轻量投影 |
| `.lg-crystalline` | 详情页主海报前景按钮、高对比度玻璃徽章控件 | `var(--glass-crystalline-bg)` | 高通透高光边线 `var(--glass-crystalline-rim)` |

### 1.3 玻璃模式与 TV 10-foot 性能降级策略

大面积实时高斯模糊在电视端嵌入式 GPU 与低功耗盒子上易引发掉帧。规范要求 TV 模式（`platform === 'tv'`）强制叠加 `.glass-tv-perf`：

| 模式类名 | `--glass-blur` | `--glass-sat` | 深色 `--glass-bg` | 浅色 `--glass-bg` | 适用场景 |
|---|---|---|---|---|---|
| 默认 Clear | `28px` | `180%` | `rgba(34, 34, 40, 0.62)` | `rgba(255, 255, 255, 0.74)` | Desktop / Tablet / Phone 常规视图 |
| `.glass-tinted` | `36px` | `210%` | `rgba(24, 24, 30, 0.84)` | `rgba(244, 244, 248, 0.94)` | 强背景干扰下的高可读性模式 |
| `.glass-tv-perf` | `16px` | `160%` | `rgba(24, 24, 30, 0.86)` | `rgba(246, 246, 250, 0.92)` | TV 10-foot 模式（降模糊半径，提不透明度与高光边线至 `0.28`） |

### 1.4 三层全出血详情画布 (`.fb-canvas`)

影片详情页与沉浸态舞台禁止使用生硬色块截断剧照，统一采用三层复合结构：

1. `.fb-img-blur`：底层扩展 `20px`（`inset: -20px`）的模糊剧照（`blur(42px) saturate(155%) brightness(0.54)`），提供环境色漫反射底色。
2. `.fb-img-sharp`：中层高清剧照（`object-position: center 22%`），通过 `mask-image: linear-gradient(to bottom, #000 0%, #000 44%, transparent 100%)` 在底部自然羽化消隐。
3. `.fb-wash`：顶层暗角洗色遮罩（从 `rgba(0, 0, 0, 0.14)` 过渡至 `var(--bg) 96%`），确保前景白色文字与操作胶囊始终具备稳定可读性。

---

## 2. 色彩与主题令牌矩阵

### 2.1 表面、文字与结构线

| 令牌 | Default Dark / `.dark-forced` | `.theme-light` | 用途 |
|---|---|---|---|
| `--bg` | `#000000` | `#f5f5f7` | 舞台底层画布底色 |
| `--bg-win` | `#1c1c1e` | `#ffffff` | 桌面主窗口背景 |
| `--bg-elev` | `#141416` | `#ffffff` | 一级抬升容器 |
| `--bg-card` | `#1c1c1f` | `#ffffff` | 卡片与表格表面 |
| `--fg-1` | `#f5f5f7` | `#1d1d1f` | 主标题、核心正文、激活文字 |
| `--fg-2` | `rgba(245, 245, 247, 0.72)` | `#515154` | 副标题、元数据行、次级说明 |
| `--fg-3` | `rgba(245, 245, 247, 0.50)` | `#6e6e73` | 弱化辅助提示、占位说明（AA 对比度 >= 4.5:1） |
| `--hairline` | `rgba(255, 255, 255, 0.10)` | `rgba(0, 0, 0, 0.08)` | 1px 分割线与行间隔 |
| `--subtle` | `rgba(255, 255, 255, 0.065)` | `rgba(0, 0, 0, 0.045)` | 极浅底衬、骨架屏底色 |
| `--hover` | `rgba(255, 255, 255, 0.10)` | `rgba(0, 0, 0, 0.065)` | 悬停底色 |
| `--sel-pill` | `rgba(255, 255, 255, 0.14)` | `rgba(0, 0, 0, 0.08)` | 侧边栏与分段控件选中态填充 |

### 2.2 强调色与语义状态色

| 类别 | 类名 / 令牌 | 深色值 | 浅色值（AA 校准） | 用途 |
|---|---|---|---|---|
| Crimson（默认） | `--accent` / `--accent-hover` | `#fa233b` / `#e31930` | `#fa233b` / `#e31930` | 主 CTA、播放进度高亮、选中态 |
| Prism | `.accent-prism` | `#0a84ff` / `#0071e3` | `#0a84ff` / `#0071e3` | 极光蓝主题强调色 |
| Aurora | `.accent-aurora` | `#00b8a9` / `#009c90` | `#00b8a9` / `#009c90` | 青碧主题强调色 |
| 成功 (`--ok`) | `--ok` | `#30d158` | `#157a32` | 线路极速、网盘授权有效 |
| 警告 (`--warn`) | `--warn` | `#ff9f0a` | `#a34e00` | 线路较慢、待确认状态 |
| 错误 (`--err`) | `--err` | `#ff453a` | `#d70015` | 线路不可用、授权已失效、异常态 |
| 信息 (`--info`) | `--info` | `#0a84ff` | `#0066cc` | 检查中、并发检索进行态 |

---

## 3. 排版 3 阶纪律与数字对齐

1. **单一字体栈**：全局仅使用 `--font-sans: -apple-system, BlinkMacSystemFont, "SF Pro Display", "SF Pro Text", "PingFang SC", "Inter", sans-serif`。**严禁使用任何等宽字体（monospace）**。
2. **表格数字等宽**：所有时间码（`01:24:18`）、延迟（`42 ms`）、数量统计与直播频道号必须添加 `.tabular-nums`（`font-variant-numeric: tabular-nums`），防止数字跳动。
3. **3 阶正文字号尺**：除全出血 Hero `<h1>` 与品牌字标外，全站正文与控件严格收敛在 3 个字号阶梯内，且非 TV 端首屏禁止出现小于 `13px`（`0.8125rem`）的文本。

| 令牌 | 桌面 / 平板 / 手机 | TV 10-foot (`.tv-scale`) | 适用范围 |
|---|---|---|---|
| `--text-heading` | `1.25rem` (20px) | `1.75rem` (28px) | 栏目 `<h2>` 标题、弹窗标题、分组标题 |
| `--text-body` | `0.9375rem` (15px) | `1.25rem` (20px) | 正文、卡片主标题、按钮与列表主文案 |
| `--text-sm` | `0.8125rem` (13px) | `1.0625rem` (17px) | 元数据（年份 · 地区 · 评分）、状态标签、辅助说明 |

---

## 4. 四端导航壳层与影视画幅矩阵

### 4.1 四端平台壳层规范

| 平台 (`PlatformId`) | 导航壳层形态 | 字号与玻璃模式 | 交互主导方式 | 安全区与布局密度 |
|---|---|---|---|---|
| `tv` | 顶部悬浮胶囊栏（`lg-capsule`），隐藏系统窗口边框 | `.tv-scale` + `.glass-tv-perf` | 方向键空间导航 + 确认键 | 四周安全边距 `>= 40px`，焦点放大 `scale(1.055)` 不被裁剪 |
| `desktop` | 左侧 Edge-to-Edge `.lg-sidebar`（`214px`）+ 顶部状态/工具栏 + 底部悬浮播放胶囊 | 默认 3 阶 + Clear/Tinted | 键鼠悬停 + 右键菜单 | 窗口圆角 `18px`，多栏网格 4 至 6 列 |
| `tablet-land` | 左侧可折叠 `.lg-sidebar`（`200px`）+ 底部紧凑悬浮胶囊 | 默认 3 阶 + Clear/Tinted | 触控轻点 + 键盘快捷键 | 网格 3 至 5 列，触控热区 `>= 44px` |
| `tablet-port` | 底部液态玻璃导航胶囊（`.lg-capsule`）+ 顶部精简标题栏 | 默认 3 阶 + Clear/Tinted | 单双指触控 | 网格 3 列，底部预留导航与迷你播放条间距 |
| `phone-port` | 底部 4 至 5 项液态玻璃导航栏 + 贴底迷你播放条 | 默认 3 阶 + Clear/Tinted | 单手拇指触控 | 左右边距 `16px`，海报 2 至 3 列，横滑轨道 |
| `phone-land` | 左侧精简竖条图标导航（`64px`）+ 右侧内容/全屏播放区 | 默认 3 阶 + Clear/Tinted | 双手横屏握持 | 优先服务播放器与剧集选集抽屉 |

### 4.2 影视画幅与资源路径契约

- **竖版海报 (`2:3`)**：用于首页推荐、分类片库、检索匹配与媒体库卡片，对应 `/assets/art/p_*.webp`。卡片圆角 `14px`（`--radius-card`），严禁在海报四角叠放装饰性标签或角标；年份、分辨率与集数统一排布在海报下方元数据行，以 ` · ` 分隔。
- **宽银幕剧照 (`16:9`)**：用于继续观看横卡、直播频道预览与播放器画面容器，对应 `/assets/art/w_*.webp`。
- **全出血背景 (`16:9+`)**：用于首页 Hero 与详情页 `.fb-canvas`，对应 `/assets/art/bd_*.webp`。
- **播放器画幅模式 (`AspectMode`)**：支持 `original`（原始比例）、`cinema239`（2.39:1 宽银幕裁切）、`fill`（铺满屏幕）、`16:9` 与 `4:3`。

---

## 5. 双弹簧动效阶梯与四端交互反馈矩阵

### 5.1 曲线、时长阶梯与动效卫生

- **双弹簧曲线**：
  - `--spring: cubic-bezier(0.22, 1, 0.36, 1)`：稳态阻尼，用于视图展开、侧栏、悬停浮起与页面转场。
  - `--spring-bouncy: cubic-bezier(0.34, 1.56, 0.64, 1)`：微回弹曲线，用于按压回弹、TV 焦点落定与进度条增粗。
- **5 级时长阶梯**（统一乘以 `--motion-scale`，默认 `1`，`.slow-motion` 为 `4`，`.reduced-motion` 为 `0.0001`）：
  - `--dur-instant` (`120ms`)：背景色、边框色、透明度瞬时反馈。
  - `--dur-fast` (`180ms`)：微按回弹（`.lg-press`）、进度条切换（`.iris-scrubber`）。
  - `--dur-base` (`240ms`)：卡片悬停（`.lg-lift`）、TV 焦点切换（`.lg-tv-focusable`）。
  - `--dur-slow` (`380ms`)：浮层弹出、抽屉滑入。
  - `--dur-stage` (`480ms`)：全屏播放器进入与退出舞台转场。
- **动效卫生红线**：全项目严禁使用 `transition: all` 或 Tailwind `transition-all`，必须显式列出过渡属性（如 `transform`、`opacity`、`background-color`、`border-color`、`box-shadow`）。
- **无障碍降级**：`.reduced-motion` 与 `@media (prefers-reduced-motion: reduce)` 强制将过渡与动画压至 `0.01ms`，并关闭 `.iris-skeleton` 与 `.iris-pipeline-bar` 的无限循环位移。

### 5.2 四端交互反馈矩阵

| 交互场景 | CSS 类 / 状态 | 触发端 | 视觉与物理反馈 |
|---|---|---|---|
| 主按钮 / 卡片点击 | `.lg-press` | 全部平台 | `:active` 缩放至 `scale(0.96)`，使用 `--spring-bouncy` 回弹 |
| 小型图标按钮 / 胶囊控制键 | `.lg-press-sm` | 全部平台 | `:active` 缩放至 `scale(0.90)`，提供紧凑物理阻尼感 |
| 桌面卡片悬停 | `.lg-lift` | `desktop` / `tablet-land` | `:hover` 上浮 `translateY(-3px) scale(1.015)` |
| TV 遥控器焦点 | `.lg-tv-focusable` (`:focus-visible` / `[data-tv-focused="true"]`) | `tv` | `scale(1.055)` 抬升 + `2px` 高对比亮白边框 + 柔和强调色外晕 |
| 播放器进度条拖拽 | `.iris-scrubber` / `.scrubbing` | 全部平台 | 常态 `6px` 高，拖拽时弹簧增粗至 `11px` |
| 并发多站搜索进行态 | `.iris-pipeline-bar` | 全部平台 | `3px` 细长轨道内流光推进，传达并发探测进度 |
| 媒体骨架占位 | `.iris-skeleton` | 全部平台 | 柔和微光扫过（dark 白光 / light 暗影），服从 reduced-motion |
| 精细滚动区域 | `.iris-scroll` | `desktop` / `tablet` | `5px` 极细半透明圆角滚动条，不抢占视觉面积 |

---

## 6. 六大工程态规范 (`EngineeringState`)

原型与生产代码共用以下 6 种工程态契约，禁止静默失败或裸露空白区域：

| 状态值 | 触发条件 | 界面表现规范 | 主恢复操作 |
|---|---|---|---|
| `normal` | 数据与链路正常 | 展示完整片库、剧集列表或正常播放画面 | 正常浏览与起播 |
| `loading` | 首次拉取片库 / 搜索站点并发查询 | 海报位显示对应比例 `.iris-skeleton`，搜索页顶部显示 `.iris-pipeline-bar` | 可切换标签或取消检索 |
| `buffering` | 播放器缓冲 / 线路切换探测 | 画面中央展示半透明胶囊缓冲指示，进度条保持可见与 `.tabular-nums` 时长 | 支持直接切换备用线路 |
| `empty` | 筛选无结果 / 媒体库或记录为空 | 居中单色线性图标 + 一句明确原因 + 唯一主操作按钮（如重置筛选） | 一键重置筛选或前往片库 |
| `error` | 站点接口超时 / 线路全挂 / 解析异常 | `.err` 语义提示 + 简洁错误摘要（禁止堆砌堆栈），保留已缓存内容不闪白 | 重试当前站点或换源播放 |
| `pan-expired` | 网盘 Token 失效（`PanAuthStatus === 'expired'`） | 顶部或弹窗内醒目 `.err` 提示失效网盘名称，保留待恢复播放上下文 (`PendingPanResume`) | 一键跳转扫码/授权并自动续播 |

---

## 7. `gemini-frontend-design` 交付检查清单

开发与走查人员提交代码前逐项核对：

- [ ] **零 `transition: all`**：全文检索 CSS 与 TSX，确认无 `transition: all` 与 Tailwind `transition-all`。
- [ ] **字体与数字**：全局唯一无衬线栈，无 `monospace`；时间码、延迟、计数与频道号全部附加 `.tabular-nums`。
- [ ] **3 阶字号与首屏底线**：非 TV 端正文与控件无 `< 13px`（`0.8125rem`）文字，严格使用 `--text-heading` / `--text-body` / `--text-sm`。
- [ ] **零装饰噪音**：无 eyebrow/kicker 小字眉题，无 `01`/`02`/罗马数字前缀，无伪脉冲 `"LIVE"` 圆点或 `"SCROLL"` 提示，无海报悬浮装饰徽章。
- [ ] **胶囊与按钮克制**：圆角胶囊仅用于可交互控件（Tabs、分段器、筛选器、按钮）与表格语义状态单元；每个内容区块至多 1 个主 CTA 按钮；优先使用 `1px` `--hairline` 分组而非卡片套卡片。
- [ ] **文案卫生**：全部界面中文文案直接清晰，零破折号（禁用长破折号与双连字符作为中文分隔，改用 ` · ` 或逗号）。
- [ ] **TV 性能与焦点校验**：TV 模式下 `.iris-stage-root` 同步挂载 `.tv-scale` 与 `.glass-tv-perf`，所有可聚焦元素挂载 `.lg-tv-focusable`。
