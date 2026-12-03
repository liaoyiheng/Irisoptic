import path from 'node:path';

export const STATIC_FILES = {
  '/': { rel: 'tools/public/index.html', contentType: 'text/html; charset=utf-8' },
  '/index.html': { rel: 'tools/public/index.html', contentType: 'text/html; charset=utf-8' },
  '/styles.css': { rel: 'tools/public/styles.css', contentType: 'text/css; charset=utf-8' },
  '/app.js': { rel: 'tools/public/app.js', contentType: 'application/javascript; charset=utf-8' },
  '/assets/icon-dark.png': {
    rel: 'apps/desktop/resources/icons/brand_icon_dark_256.png',
    contentType: 'image/png',
  },
  '/assets/icon-light.png': {
    rel: 'apps/desktop/resources/icons/brand_icon_light_256.png',
    contentType: 'image/png',
  },
  '/assets/optic-bg-dark.webp': {
    rel: 'apps/desktop/resources/icons/optic_bg_dark.webp',
    contentType: 'image/webp',
  },
  '/assets/optic-bg-light.webp': {
    rel: 'apps/desktop/resources/icons/optic_bg_light.webp',
    contentType: 'image/webp',
  },
  '/assets/splash-wide.jpg': {
    rel: 'apps/desktop/resources/icons/splash_wide.jpg',
    contentType: 'image/jpeg',
  },
  '/assets/fonts/PlusJakartaSans-Regular.ttf': {
    rel: 'shared/assets/fonts/plus-jakarta-sans/PlusJakartaSans-Regular.ttf',
    contentType: 'font/ttf',
  },
  '/assets/fonts/PlusJakartaSans-Medium.ttf': {
    rel: 'shared/assets/fonts/plus-jakarta-sans/PlusJakartaSans-Medium.ttf',
    contentType: 'font/ttf',
  },
  '/assets/fonts/PlusJakartaSans-SemiBold.ttf': {
    rel: 'shared/assets/fonts/plus-jakarta-sans/PlusJakartaSans-SemiBold.ttf',
    contentType: 'font/ttf',
  },
  '/assets/fonts/PlusJakartaSans-Bold.ttf': {
    rel: 'shared/assets/fonts/plus-jakarta-sans/PlusJakartaSans-Bold.ttf',
    contentType: 'font/ttf',
  },
  '/assets/fonts/PlusJakartaSans-ExtraBold.ttf': {
    rel: 'shared/assets/fonts/plus-jakarta-sans/PlusJakartaSans-ExtraBold.ttf',
    contentType: 'font/ttf',
  },
};

export const FAVICON_SVG = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">
  <rect width="64" height="64" rx="16" fill="#090A0E"/>
  <circle cx="32" cy="32" r="21" fill="none" stroke="url(#g)" stroke-width="3.5"/>
  <polygon points="27,22 45,32 27,42" fill="#F5F7FC"/>
  <defs>
    <linearGradient id="g" x1="10" y1="10" x2="54" y2="54" gradientUnits="userSpaceOnUse">
      <stop offset="0%" stop-color="#E2E8F0"/>
      <stop offset="50%" stop-color="#9ADBF6"/>
      <stop offset="100%" stop-color="#6CCFF6"/>
    </linearGradient>
  </defs>
</svg>`;

/**
 * Resolves a request pathname against the strict static allowlist.
 * Returns null for unknown routes or any path traversal attempt.
 */
export function resolveStaticRoute(rawPathname, workspaceRoot) {
  if (typeof rawPathname !== 'string' || !rawPathname.startsWith('/')) {
    return null;
  }

  let decoded;
  try {
    decoded = decodeURIComponent(rawPathname);
  } catch {
    return null;
  }

  if (decoded.includes('..') || decoded.includes('\\') || decoded.includes('\0')) {
    return null;
  }

  const normalized = decoded.length > 1 && decoded.endsWith('/')
    ? decoded.slice(0, -1)
    : decoded;

  const entry = STATIC_FILES[normalized];
  if (!entry) {
    return null;
  }

  const resolvedRoot = path.resolve(workspaceRoot);
  const fullPath = path.resolve(resolvedRoot, entry.rel);
  if (!fullPath.startsWith(resolvedRoot + path.sep)) {
    return null;
  }

  return {
    fullPath,
    contentType: entry.contentType,
    isImmutable: normalized.startsWith('/assets/'),
  };
}

export const WORKSPACE_MODULES = [
  {
    id: 'iris-core',
    category: 'crates',
    categoryLabel: '内核 Crates',
    path: 'shared/crates/iris-core',
    summary: '统一业务编排层：聚合搜索、线路解析、网盘会话、直播、TMDB 与更新管理',
    tech: 'Rust 2024',
  },
  {
    id: 'iris-ffi',
    category: 'crates',
    categoryLabel: '内核 Crates',
    path: 'shared/crates/iris-ffi',
    summary: 'UniFFI 跨端绑定生成，向 Android Kotlin 与桌面端暴露异步内核接口',
    tech: 'Rust / UniFFI',
  },
  {
    id: 'iris-script',
    category: 'crates',
    categoryLabel: '内核 Crates',
    path: 'shared/crates/iris-script',
    summary: '基于 rquickjs 的纯 JS 源包与 DRPy 脚本沙箱运行时及 HTML 选择器引擎',
    tech: 'Rust / QuickJS',
  },
  {
    id: 'iris-pan',
    category: 'crates',
    categoryLabel: '内核 Crates',
    path: 'shared/crates/iris-pan',
    summary: '主流网盘驱动（阿里云盘、夸克、UC、115、123、139、天翼、百度、迅雷）解析',
    tech: 'Rust / Crypto',
  },
  {
    id: 'iris-probe',
    category: 'crates',
    categoryLabel: '内核 Crates',
    path: 'shared/crates/iris-probe',
    summary: 'HLS / M3U8 广告切片过滤、线路测速与多源可用性排序引擎',
    tech: 'Rust / HLS',
  },
  {
    id: 'iris-net',
    category: 'crates',
    categoryLabel: '内核 Crates',
    path: 'shared/crates/iris-net',
    summary: '本地流媒体代理、Range 分片预取调度与高并发 HTTP 客户端封装',
    tech: 'Rust / Tokio',
  },
  {
    id: 'iris-lan',
    category: 'crates',
    categoryLabel: '内核 Crates',
    path: 'shared/crates/iris-lan',
    summary: 'DLNA 投屏发现、局域网 Web 推送与跨设备配置同步服务',
    tech: 'Rust / Axum',
  },
  {
    id: 'android-app',
    category: 'clients',
    categoryLabel: '客户端模块',
    path: 'apps/android',
    summary: 'Android 手机与 Android TV 双风味客户端，内置 Media3 ExoPlayer、libmpv 与隔离 Spider Host',
    tech: 'Kotlin / Compose',
  },
  {
    id: 'desktop-app',
    category: 'clients',
    categoryLabel: '客户端模块',
    path: 'apps/desktop',
    summary: 'Windows 桌面端，集成 Qt/QML 无边框界面、libmpv / HDR 渲染与 JAR / Python 爬虫宿主',
    tech: 'C++ / Qt QML',
  },
  {
    id: 'design-proto',
    category: 'clients',
    categoryLabel: '客户端模块',
    path: 'design',
    summary: '独立存放的三端光学影院交互原型与设计验证工程（与原生主仓解耦）',
    tech: 'React / Vite',
  },
  {
    id: 'docs-arch',
    category: 'docs',
    categoryLabel: '文档与规范',
    path: 'docs/implementation-walkthrough.md',
    summary: '跨端实现手册：从源配置导入、解析链路到播放器调度的完整工程文档',
    tech: 'Markdown',
  },
  {
    id: 'docs-protocol',
    category: 'docs',
    categoryLabel: '文档与规范',
    path: 'docs/iris-native-protocol-v1.md',
    summary: 'Irisoptic 原生源协议 v1、独立采集鉴活与 TVBox 兼容性调研文档集合',
    tech: 'Protocol Spec',
  },
];

export function filterWorkspaceModules(modules, category) {
  if (!category || category === 'all') {
    return modules;
  }
  return modules.filter((item) => item.category === category);
}
