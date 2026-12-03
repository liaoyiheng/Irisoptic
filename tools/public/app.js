const MODULES = [
  {
    id: 'iris-core',
    category: 'crates',
    path: 'shared/crates/iris-core',
    summary: '统一业务编排层：聚合搜索、线路解析、网盘会话、直播、TMDB 与更新管理',
    tech: 'Rust 2024',
  },
  {
    id: 'iris-ffi',
    category: 'crates',
    path: 'shared/crates/iris-ffi',
    summary: 'UniFFI 跨端绑定生成，向 Android Kotlin 与桌面端暴露异步内核接口',
    tech: 'Rust / UniFFI',
  },
  {
    id: 'iris-script',
    category: 'crates',
    path: 'shared/crates/iris-script',
    summary: '基于 rquickjs 的纯 JS 源包与 DRPy 脚本沙箱运行时及 HTML 选择器引擎',
    tech: 'Rust / QuickJS',
  },
  {
    id: 'iris-pan',
    category: 'crates',
    path: 'shared/crates/iris-pan',
    summary: '主流网盘驱动（阿里云盘、夸克、UC、115、123、139、天翼、百度、迅雷）解析',
    tech: 'Rust / Crypto',
  },
  {
    id: 'iris-probe',
    category: 'crates',
    path: 'shared/crates/iris-probe',
    summary: 'HLS / M3U8 广告切片过滤、线路测速与多源可用性排序引擎',
    tech: 'Rust / HLS',
  },
  {
    id: 'iris-net',
    category: 'crates',
    path: 'shared/crates/iris-net',
    summary: '本地流媒体代理、Range 分片预取调度与高并发 HTTP 客户端封装',
    tech: 'Rust / Tokio',
  },
  {
    id: 'iris-lan',
    category: 'crates',
    path: 'shared/crates/iris-lan',
    summary: 'DLNA 投屏发现、局域网 Web 推送与跨设备配置同步服务',
    tech: 'Rust / Axum',
  },
  {
    id: 'android-app',
    category: 'clients',
    path: 'apps/android',
    summary: 'Android 手机与 Android TV 双风味客户端，内置 Media3 ExoPlayer、libmpv 与隔离 Spider Host',
    tech: 'Kotlin / Compose',
  },
  {
    id: 'desktop-app',
    category: 'clients',
    path: 'apps/desktop',
    summary: 'Windows 桌面端，集成 Qt/QML 无边框界面、libmpv / HDR 渲染与 JAR / Python 爬虫宿主',
    tech: 'C++ / Qt QML',
  },
  {
    id: 'design-proto',
    category: 'clients',
    path: 'design',
    summary: '独立存放的三端光学影院交互原型与设计验证工程（与原生主仓解耦）',
    tech: 'React / Vite',
  },
  {
    id: 'docs-arch',
    category: 'docs',
    path: 'docs/implementation-walkthrough.md',
    summary: '跨端实现手册：从源配置导入、解析链路到播放器调度的完整工程文档',
    tech: 'Markdown',
  },
  {
    id: 'docs-protocol',
    category: 'docs',
    path: 'docs/iris-native-protocol-v1.md',
    summary: 'Irisoptic 原生源协议 v1、独立采集鉴活与 TVBox 兼容性调研文档集合',
    tech: 'Protocol Spec',
  },
];

const BUILD_GUIDES = {
  rust: {
    title: 'Rust Workspace 单元测试',
    note: '验证 shared/crates 下所有核心解析、脚本沙箱、网盘与探测逻辑。',
    command: 'cargo test --workspace',
  },
  android: {
    title: 'Android Mobile / TV 调试包构建',
    note: '需要 JDK 17 与 Android SDK 35，支持 mobile 与 tv 两种风味。',
    command: 'cd apps/android && ./gradlew :app:assembleMobileDebug :app:assembleTvDebug',
  },
  desktop: {
    title: 'Windows Qt/QML 桌面端构建',
    note: '在 Windows PowerShell 环境下编译 Rust C-ABI、Qt/QML 与 JAR 宿主。',
    command: 'powershell -ExecutionPolicy Bypass -File apps/desktop/build-desktop.ps1',
  },
  design: {
    title: '运行独立三端设计原型（可选）',
    note: '如需单独查看设计稿交互原型，可进入 design 目录独立启动。',
    command: 'cd design && npm install && npm run dev',
  },
};

const htmlRoot = document.documentElement;
const themeToggleBtn = document.getElementById('theme-toggle');
const brandIcon = document.getElementById('brand-icon');
const moduleListEl = document.getElementById('module-list');
const moduleCountEl = document.getElementById('module-count');
const filterBtns = Array.from(document.querySelectorAll('[data-filter]'));
const buildTabBtns = Array.from(document.querySelectorAll('[data-target]'));
const buildTitleEl = document.getElementById('build-title');
const buildNoteEl = document.getElementById('build-note');
const buildCommandEl = document.getElementById('build-command');
const copyCmdBtn = document.getElementById('copy-cmd-btn');

let activeTarget = 'rust';
let copyResetTimer = null;

function applyTheme(nextTheme) {
  htmlRoot.setAttribute('data-theme', nextTheme);
  if (brandIcon) {
    brandIcon.setAttribute(
      'src',
      nextTheme === 'dark' ? '/assets/icon-dark.png' : '/assets/icon-light.png'
    );
  }
  if (themeToggleBtn) {
    themeToggleBtn.textContent = nextTheme === 'dark' ? '切换浅色' : '切换深色';
    themeToggleBtn.setAttribute(
      'aria-label',
      nextTheme === 'dark' ? '切换浅色主题' : '切换深色主题'
    );
  }
}

function renderModules(category) {
  const filtered =
    category === 'all' ? MODULES : MODULES.filter((item) => item.category === category);

  if (moduleCountEl) {
    moduleCountEl.textContent = `当前显示 ${filtered.length} 个核心模块`;
  }

  if (!moduleListEl) return;
  moduleListEl.replaceChildren();

  filtered.forEach((item, index) => {
    const row = document.createElement('div');
    row.className = 'module-row';

    const idx = document.createElement('span');
    idx.className = 'module-idx';
    idx.textContent = String(index + 1).padStart(2, '0');

    const pathEl = document.createElement('span');
    pathEl.className = 'module-path';
    pathEl.textContent = item.path;

    const desc = document.createElement('p');
    desc.className = 'module-desc';
    desc.textContent = item.summary;

    const tech = document.createElement('span');
    tech.className = 'module-tech';
    tech.textContent = item.tech;

    row.append(idx, pathEl, desc, tech);
    moduleListEl.append(row);
  });
}

function renderBuildTarget(targetId) {
  const guide = BUILD_GUIDES[targetId];
  if (!guide) return;
  activeTarget = targetId;

  if (buildTitleEl) buildTitleEl.textContent = guide.title;
  if (buildNoteEl) buildNoteEl.textContent = guide.note;
  if (buildCommandEl) buildCommandEl.textContent = guide.command;
  if (copyCmdBtn) copyCmdBtn.textContent = '复制命令';

  buildTabBtns.forEach((btn) => {
    const isActive = btn.dataset.target === targetId;
    btn.classList.toggle('is-active', isActive);
    btn.setAttribute('aria-selected', String(isActive));
  });
}

if (themeToggleBtn) {
  themeToggleBtn.addEventListener('click', () => {
    const current = htmlRoot.getAttribute('data-theme') || 'dark';
    applyTheme(current === 'dark' ? 'light' : 'dark');
  });
}

filterBtns.forEach((btn) => {
  btn.addEventListener('click', () => {
    const filter = btn.dataset.filter || 'all';
    filterBtns.forEach((item) => {
      const active = item === btn;
      item.classList.toggle('is-active', active);
      item.setAttribute('aria-selected', String(active));
    });
    renderModules(filter);
  });
});

buildTabBtns.forEach((btn) => {
  btn.addEventListener('click', () => {
    renderBuildTarget(btn.dataset.target || 'rust');
  });
});

async function copyText(text) {
  if (navigator.clipboard && navigator.clipboard.writeText) {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch {
      // Fall through to textarea copy fallback for sandboxed iframes
    }
  }
  const temp = document.createElement('textarea');
  temp.value = text;
  temp.setAttribute('readonly', '');
  temp.style.position = 'fixed';
  temp.style.top = '-9999px';
  temp.style.opacity = '0';
  document.body.appendChild(temp);
  temp.select();
  const ok = document.execCommand('copy');
  document.body.removeChild(temp);
  return ok;
}

if (copyCmdBtn) {
  copyCmdBtn.addEventListener('click', async () => {
    const guide = BUILD_GUIDES[activeTarget];
    if (!guide) return;

    const copied = await copyText(guide.command);
    copyCmdBtn.textContent = copied ? '已复制' : '请手动复制';

    if (copyResetTimer) {
      window.clearTimeout(copyResetTimer);
    }
    copyResetTimer = window.setTimeout(() => {
      copyCmdBtn.textContent = '复制命令';
    }, 1800);
  });
}

// Initial hydration
applyTheme('dark');
renderModules('all');
renderBuildTarget('rust');
