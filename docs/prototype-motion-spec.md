# 历史原型动效记录

本文只记录旧原型。新原型遵循独立设计任务书；外部数据与状态以[开发手册](integrations/README.md)为准。

来源：`design/src`（index.css、CrossfadeStage.tsx、AvantGardePlayer.tsx、TVApp/PhoneApp/DesktopApp、GlassOverlays、MultiSiteSearchPage、LibraryFilterBar）。
所有页面还原必须同时还原：样式、交互、状态展示、反馈、动画、动效。不能只改位置。

## 1. 曲线与时长
| 名称 | 原型值 | 用途 |
|---|---|---|
| easeApple | cubic-bezier(0.22, 1, 0.36, 1) | 全部非弹簧过渡默认曲线 |
| springPill | stiffness 420, damping 34（mass 1） | 选中胶囊滑动（导航、分段、筛选、倍速/比例/字幕） |
| springPanel | stiffness 360–380, damping 32–34 | 播放器侧滑面板、控制条展开容器 |
| springBars | stiffness 320, damping 34 | 播放器影院遮幅黑边 |
| press | 150ms，按下 scale 0.94–0.96，悬停/焦点 scale 1.02–1.05 | 所有按钮、胶囊 |
| fast | 140–200ms | 弹出菜单、提示、列表项入场 |
| sheet | 240ms，translateY 12→0 + scale 0.97→1 + opacity 0→1 | 详情面板、弹窗、底部面板 |
| overlay | 200ms opacity | 遮罩淡入 |
| backdrop | 420–500ms 交叉溶解；旧图保留 460ms 后移除 | 首页全幅背景切换 |
| kenBurns | 28s ease-in-out 循环：scale 1.03→1.09(translate -1.2%,-0.7%)→1.03 | 首页舞台背景；暂停/播放器打开时暂停 |
| reducedMotion | 系统“减少动画”时所有时长≈0、循环一次 | 必须遵守 |

## 2. 材质
- glass-surface：填充 glassFill，背景模糊 24px + 饱和 190%，1px 边 glassBorder，内上高光 rimTop、内下高光 rimBottom，外阴影。
- glass-strong：同上，填充更浓，模糊 28px、饱和 195%。
- cinema-glass（播放器与首页舞台浮层）：145° 渐变 rgba(255,255,255,.16)→rgba(18,18,24,.5)@46%→rgba(255,255,255,.08)；模糊 28px 饱和 195%；边 rgba(255,255,255,.22)；内高光上 .36 下 .07；阴影 0 28 72 -18 rgba(0,0,0,.72)。
- 平台实现：
  - Windows QML：Qt 6.8 `QtQuick.Effects` 的 `MultiEffect`（blurEnabled、blur、saturation）对背后内容做真模糊（ShaderEffectSource 抓取背景区域）；不可只用半透明色代替。
  - Android：API 31+ 用 `Modifier.graphicsLayer { renderEffect = BlurEffect }` / `RenderEffect.createBlurEffect` 作用于背后图层副本；API 23–30 回退为更浓的半透明渐变 + 高光边（仅此情况允许近似）。
- 进度条 cinema-range：轨道高 4，圆角满，rgba(255,255,255,.26)；拇指 13×13 白色阴影 0 1 8 rgba(0,0,0,.5)，悬停/拖动 scale 1.2（160ms easeApple）。

## 3. 交互与反馈清单（逐页必须具备）
- 导航：选中胶囊用 springPill 在项之间滑动（共享位置动画，不是瞬间切换）；悬停/焦点 scale 1.02、按下 0.96。
- 海报/卡片：悬停或 TV 焦点 y -4~-6、scale 1.02–1.03、阴影加深；内部图片 scale 1.05（500ms）；按下 0.97；TV 焦点加 2px 白环 + 0 24 60 -14 rgba(0,0,0,.85) 阴影。
- 首页舞台：焦点/悬停缩略图 → 背景 CrossfadeBackdrop 交叉溶解 + 环境色径向渐变（ambientHue，700ms 过渡）；标题/简介区淡入上移；kenBurns 持续。
- 弹出菜单/下拉：opacity 0→1、y 6→0、scale 0.94/0.96→1，140–160ms；退出 y 4、scale 0.96–0.97。
- 面板/弹窗：sheet 入场；遮罩 overlay 淡入；退出反向。
- 列表项入场：opacity 0、y 8 → 1、0，200ms；多站搜索结果逐站到达时逐卡入场。
- 搜索管线：进行中显示 pipelinePulse（2.4s 光带从 -100% 扫到 320%，30%–70% 不透明）；每站状态（等待/请求中/成功/空/失败/取消）有颜色与图标变化。
- 开关：滑块 200ms 平移、底色 200ms 渐变。
- 播放器：
  - 控制层显隐：顶部 y -14→0、底部 y 12/20→0，220–240ms easeApple；空闲自动隐藏。
  - 播放/暂停中心反馈：opacity 0、scale 0.88 → 1，退出 scale 1.06，200ms。
  - 快退/快进提示：左侧 x -12→0、右侧 x 12→0。
  - 控制条展开为线路/选集/设置面板：容器高度 0→auto（220ms easeApple）+ springPanel；面板内分段选中用 springPill。
  - 侧滑面板：x 20→0，springPanel。
  - 影院遮幅：上下黑边高度 0↔11.5%（手机 14%），springBars。
  - 进度条悬停时间气泡：opacity/y 6/scale 0.94 → 1，140ms。
  - 弹幕：danmakuFlow 从 105% 线性移到 -130%。

## 4. 数据与范围约束
- 只用真实业务数据；无数据隐藏或空状态；不加演示数据。
- 杜比/HDR 模式切换不做。
- 动效参数统一走设计令牌（见 tokens.json motion 段），不在页面里散写魔法数（原型值可直接用令牌名引用）。
