/**
 * Irisoptic Windows Desktop — Main Window Controller
 * Implements:
 *  - Persistent Collapsible Liquid Glass Sidebar w/ Real Spring Sliding Active Capsule (#d-side-indicator)
 *  - Native Desktop Breadcrumb Titlebar + Centered Spotlight Command Palette (Ctrl+K) + Bottom Status Bar
 *  - Directional Cinema Route Choreography (Tab / Push / Pop + Staggered Card Cascade + Pointer Specular Glint)
 *  - True In-Place Spring Switches, Live Theme Sync, Cancelable Modal/Fullscreen Close Timers
 *  - Real Desktop Right-Click Context Menu (#d-ctx-menu) for Works, Live Rooms & History
 *  - Live Inline TV Channel Filter (preserves focus/caret) & Draggable Mouse Volume Slider
 *  - Context-Aware Keyboard Engine (Ctrl+K, Space, Arrows, M, F, 0-9 TV Dial, Strictly Layered Escape)
 *  - Complete Cast Sender + Windows Desktop Cast Receiver Takeover Flow + Visual QR Auth
 */

import { IrisStore } from '../../shared/core/store.js';
import { PlaybackSession } from '../../shared/core/player_engine.js';
import { initLiquidGlassFilters } from '../../shared/core/liquid_glass.js';
import { MultiSiteSearchController, searchTmdb, searchBangumi } from '../../shared/core/search_engine.js';
import { icon, brandIconSrc, formatTime } from '../../shared/core/icons.js';
import { DRAMA_ITEMS, ANIME_ITEMS, PEOPLE, TODAY_WEEKDAY, findWorkById, matchSuggestions } from '../../shared/data/catalog.js';
import { findSourceEntryById } from '../../shared/data/sources.js';
import { LIVE_ROOMS, findLiveRoomById, flattenSourceChannels } from '../../shared/data/live_tv.js';
import {
  renderDramaDesktop,
  renderDiscoverDesktop,
  renderAnimeDesktop,
  renderAnimeDiscoverDesktop,
  renderWorkDetailDesktop,
  renderPersonDesktop,
  renderLiveHomeDesktop,
  renderLiveRoomDesktop,
  renderLivePlatformDesktop,
  renderTvDesktop,
  renderSearchDesktop,
  renderLibraryDesktop,
  renderSettingsDesktop,
  formatTelemetry,
  esc,
} from './views_desktop.js';
import {
  renderVodWatchDesktop,
  renderFullscreenDesktop,
  renderCastDockDesktop,
  renderDesktopModal,
} from './player_cast_desktop.js';

const store = new IrisStore('desktop');
initLiquidGlassFilters();
const searchCtrl = new MultiSiteSearchController();

let activeAmbient = 0;
let lastBackdrop = '';
let backdropTimer = null;
let fullIdleTimer = null;
let modalCloseTimer = null;
let fullCloseTimer = null;
let digitBuffer = '';
let digitTimer = null;
let glintRaf = 0;

const ui = {
  sidebarCollapsed: false,
  route: 'drama',
  section: 'drama',
  routeParams: {},
  backStack: [],
  forwardStack: [],
  discover: { mediaType: 'tv', genre: 'all', originRegion: 'all', year: '全部年份', sort: 'popularity.desc' },
  discoverViewMode: 'grid',
  dramaHeroIdx: 0,
  animeBoardMode: 'week', // Defaults to flagship 7-Day Horizontal Visual Calendar Matrix!
  animeWeekday: TODAY_WEEKDAY,
  animeInspectorId: ANIME_ITEMS.find((a) => a.weekday === TODAY_WEEKDAY)?.id || ANIME_ITEMS[0].id,
  animeDiscover: { season: '全部季度', tag: '全部题材', sort: 'rank.asc' },
  animeDiscoverViewMode: 'grid',
  liveHomeFilter: 'all',
  liveHomeCat: '',
  liveRoomId: LIVE_ROOMS[0].id,
  liveLineId: LIVE_ROOMS[0].cdnLines[0].id,
  livePlatformId: 'douyu',
  liveSelectedCatId: '',
  liveChatOpen: true,
  settingsTab: 'general',
  liveChatMessages: [
    { badge: '房管', user: '星澜观测站', text: '桌面宽屏一边看比赛一边在右边敲键盘发弹幕太爽了' },
    { badge: 'Lv.21', user: '夜航船长', text: '按 F 秒切全屏，Esc 一键退回桌面进度一点不丢' },
    { badge: 'VIP', user: '黑胶电台', text: '蓝光 8M 码率拉满，无卡顿！' },
  ],
  tvSourceId: store.state.lastSuccessTv?.sourceId || store.state.tvSources[0]?.id || '',
  tvPlayingSourceId: store.state.lastSuccessTv?.sourceId || store.state.tvSources[0]?.id || '',
  tvGroupId: store.state.lastSuccessTv?.groupId || store.state.tvSources[0]?.groups?.[0]?.id || '',
  tvChannelId: store.state.lastSuccessTv?.channelId || store.state.tvSources[0]?.groups?.[0]?.channels?.[0]?.id || '',
  tvLineId: store.state.lastSuccessTv?.lineId || '',
  tvFilterQuery: '',
  vodContext: null,
  epChunkIdx: null,
  epReverse: false,
  searchEpChunkIdx: null,
  searchEpReverse: false,
  fullOpen: false,
  fullHudIdle: false,
  fullDrawer: null,
  modal: null,
  ctxOpen: false,
  cmdOpen: false,
  cmdQuery: '',
  cmdIdx: 0,
  searchQuery: '',
  searchState: null,
  searchMetaTmdb: [],
  searchMetaBgm: [],
  searchSiteFilter: '',
  searchSelectedEntryId: '',
  searchSelectedLineId: '',
  omniOpen: false,
  libraryTab: 'works',
  pendingAuthCont: null,
};

const player = new PlaybackSession((pState) => {
  patchPlaybackDom(pState);
});

const app = { store, player, ui };

function setAmbient(url) {
  if (!url || url === lastBackdrop) return;
  clearTimeout(backdropTimer);
  backdropTimer = setTimeout(() => {
    lastBackdrop = url;
    const a = document.getElementById('d-ambient-a');
    const b = document.getElementById('d-ambient-b');
    if (!a || !b) return;
    const next = activeAmbient === 0 ? b : a;
    const prev = activeAmbient === 0 ? a : b;
    next.style.backgroundImage = `url("${url}")`;
    next.classList.add('is-active');
    prev.classList.remove('is-active');
    activeAmbient = activeAmbient === 0 ? 1 : 0;
  }, 60);
}

// ==================== PERSISTENT SIDEBAR w/ REAL SPRING SLIDING CAPSULE ====================
let sidebarIndBooted = false;
function updateSidebarIndicator(instant = false) {
  const sidebar = document.getElementById('d-sidebar');
  const ind = document.getElementById('d-side-indicator');
  if (!sidebar || !ind) return;
  const activeBtn = sidebar.querySelector('.d-nav-item.is-active');
  if (!activeBtn) {
    ind.classList.remove('is-visible');
    return;
  }
  const sbRect = sidebar.getBoundingClientRect();
  const btnRect = activeBtn.getBoundingClientRect();
  const y = Math.round(btnRect.top - sbRect.top);
  const h = Math.round(btnRect.height);
  if (instant || !sidebarIndBooted) {
    ind.style.transition = 'none';
    ind.style.transform = `translateY(${y}px)`;
    ind.style.height = `${h}px`;
    ind.classList.add('is-visible');
    void ind.offsetWidth;
    ind.style.transition = '';
    sidebarIndBooted = true;
    return;
  }
  ind.style.transform = `translateY(${y}px)`;
  ind.style.height = `${h}px`;
  ind.classList.add('is-visible');
}

function renderSidebar() {
  const el = document.getElementById('d-sidebar');
  if (!el) return;
  document.documentElement.setAttribute('data-sidebar', ui.sidebarCollapsed ? 'collapsed' : 'expanded');
  document.documentElement.setAttribute('data-section', ui.route === 'settings' ? 'drama' : ui.section);
  document.documentElement.setAttribute('data-route', ui.route);

  const recvOn = store.state.cast.receiverEnabled;
  const isUtil = ['search', 'library', 'settings'].includes(ui.route);

  if (el.dataset.mounted !== '1') {
    const primary = [
      { id: 'drama', label: '追剧', ic: 'drama' },
      { id: 'anime', label: '追番', ic: 'anime' },
      { id: 'live', label: '直播', ic: 'live' },
      { id: 'tv', label: '电视', ic: 'tv' },
    ];
    const util = [
      { id: 'search', label: '全站搜源', ic: 'search' },
      { id: 'library', label: '收藏与历史', ic: 'bookmark' },
    ];

    el.innerHTML = `
      <div class="d-side-indicator" id="d-side-indicator" aria-hidden="true"></div>
      <div class="d-side-brand">
        <div class="d-brand-lockup">
          <img class="d-brand-logo" id="d-side-logo" src="${brandIconSrc(store.state.theme, 'transparent')}" alt="Irisoptic" />
          <span class="d-brand-name">Irisoptic</span>
        </div>
        <button class="d-icon-btn" id="d-side-toggle-btn" style="width:30px;height:30px" data-action="toggle-sidebar" title="收起侧栏">${icon('sidebar', 15)}</button>
      </div>

      <div class="d-side-sec-title">内容分区</div>
      <nav class="d-side-nav">
        ${primary.map((t) => `
          <button class="d-nav-item" data-side-primary="${t.id}" data-action="nav-tab" data-route="${t.id}" title="${t.label}">
            ${icon(t.ic, 18)}
            <span class="d-side-label">${t.label}</span>
          </button>
        `).join('')}
      </nav>

      <div class="d-side-sec-title">媒体库</div>
      <nav class="d-side-nav">
        ${util.map((t) => `
          <button class="d-nav-item" data-side-util="${t.id}" data-action="nav-tab" data-route="${t.id}" title="${t.label}">
            ${icon(t.ic, 18)}
            <span class="d-side-label">${t.label}</span>
          </button>
        `).join('')}
        <button class="d-nav-item" data-action="open-modal" data-modal="local-file" title="本地视频">
          ${icon('folder', 18)}
          <span class="d-side-label">本地视频</span>
        </button>
      </nav>

      <div class="d-side-spacer"></div>

      <div class="d-side-footer">
        <button class="d-nav-item" data-action="toggle-receiver" title="桌面投屏接收端开关">
          ${icon('cast', 17)}
          <span class="d-side-label">桌面接收</span>
          <span class="d-side-badge" id="d-side-recv-badge">关</span>
        </button>
        <button class="d-nav-item" data-action="toggle-theme" title="切换深浅主题">
          <span id="d-side-theme-ico" style="display:inline-flex;align-items:center;justify-content:center;flex-shrink:0"></span>
          <span class="d-side-label" id="d-side-theme-lbl"></span>
        </button>
        <button class="d-nav-item" data-side-util="settings" data-action="nav-tab" data-route="settings" title="设置">
          ${icon('settings', 17)}
          <span class="d-side-label">设置</span>
        </button>
        <div class="d-side-portal">
          <a class="d-portal-link" href="../tv/">TV 端</a>
          <a class="d-portal-link" href="../mobile/">移动端</a>
        </div>
      </div>
    `;
    el.dataset.mounted = '1';
  }

  const logo = document.getElementById('d-side-logo');
  if (logo) logo.src = brandIconSrc(store.state.theme, 'transparent');

  const togBtn = document.getElementById('d-side-toggle-btn');
  if (togBtn) togBtn.title = ui.sidebarCollapsed ? '展开侧栏' : '收起侧栏';

  el.querySelectorAll('[data-side-primary]').forEach((btn) => {
    const id = btn.dataset.sidePrimary;
    btn.classList.toggle('is-active', !isUtil && (ui.route === id || ui.section === id));
  });
  el.querySelectorAll('[data-side-util]').forEach((btn) => {
    btn.classList.toggle('is-active', ui.route === btn.dataset.sideUtil);
  });

  const recvBadge = document.getElementById('d-side-recv-badge');
  if (recvBadge) {
    recvBadge.classList.toggle('is-on', recvOn);
    recvBadge.textContent = recvOn ? '开' : '关';
  }

  const thIco = document.getElementById('d-side-theme-ico');
  if (thIco) thIco.innerHTML = icon(store.state.theme === 'dark' ? 'sun' : 'moon', 17);

  const thLbl = document.getElementById('d-side-theme-lbl');
  if (thLbl) thLbl.textContent = store.state.theme === 'dark' ? '浅色主题' : '深色主题';

  requestAnimationFrame(() => updateSidebarIndicator(false));
}

// ==================== NATIVE BREADCRUMB TITLEBAR + STATUS BAR ====================
function buildBreadcrumbs() {
  const secLabels = { drama: '追剧', anime: '追番', live: '直播广场', tv: '电视' };
  const r = ui.route;
  if (r === 'drama') return [{ label: '追剧' }];
  if (r === 'discover') return [{ label: '追剧', route: 'drama' }, { label: '独立多维筛选' }];
  if (r === 'anime') return [{ label: '追番' }];
  if (r === 'anime-discover') return [{ label: '追番', route: 'anime' }, { label: '独立番剧筛选' }];
  if (r === 'work') {
    const w = findWorkById(ui.routeParams.workId);
    const parentRoute = w?.source === 'bangumi' ? 'anime' : 'drama';
    return [{ label: secLabels[parentRoute], route: parentRoute }, { label: w?.title || '作品档案' }];
  }
  if (r === 'person') {
    const p = PEOPLE[ui.routeParams.personId];
    return [{ label: secLabels[ui.section] || '追剧', route: ui.section }, { label: p?.name || '人物档案' }];
  }
  if (r === 'live') return [{ label: '直播广场' }];
  if (r === 'live-room') return [{ label: '直播广场', route: 'live' }, { label: findLiveRoomById(ui.liveRoomId)?.host || '独立直播间' }];
  if (r === 'live-platform') return [{ label: '直播广场', route: 'live' }, { label: '平台与分区目录' }];
  if (r === 'tv') return [{ label: '电视 · IPTV 控制台' }];
  if (r === 'vod-watch') return [{ label: secLabels[ui.section] || '追剧', route: ui.section }, { label: player.state.title || '影院播放' }];
  if (r === 'search') return [{ label: '全站片源检索' }];
  if (r === 'library') return [{ label: '收藏与播放历史' }];
  if (r === 'settings') return [{ label: '桌面设置' }];
  return [{ label: 'Irisoptic' }];
}

function renderTitlebar() {
  const el = document.getElementById('d-titlebar');
  if (!el) return;
  const recvOn = store.state.cast.receiverEnabled;
  const sugs = matchSuggestions(ui.searchQuery);

  if (el.dataset.mounted !== '1') {
    el.innerHTML = `
      <div class="d-tb-left">
        <div class="d-tb-nav-group">
          <button class="d-icon-btn" id="d-tb-back" data-action="nav-back" title="返回上一页 (Esc)">${icon('back', 16)}</button>
          <button class="d-icon-btn" id="d-tb-fwd" data-action="nav-forward" title="前进">${icon('forward', 16)}</button>
        </div>
        <nav class="d-breadcrumbs" id="d-tb-title" aria-label="页面路径"></nav>
      </div>

      <div class="d-omnibox-wrap">
        <form class="d-omnibox" data-form-action="omni-search">
          ${icon('search', 15)}
          <input id="d-omni-input" type="search" value="${esc(ui.searchQuery)}" placeholder="搜电影、剧集、番剧或按 Ctrl+K 唤起命令面板…" autocomplete="off" />
          <button type="button" class="d-kbd" data-action="open-cmd-palette" title="打开命令面板 (Ctrl+K)" style="cursor:pointer">Ctrl K</button>
        </form>
        <div class="d-omni-dropdown" id="d-omni-dropdown"></div>
      </div>

      <div class="d-tb-right">
        <span id="d-tb-recv-slot"></span>
        <button class="d-icon-btn" data-action="open-modal" data-modal="shortcuts" title="快捷键帮助 (?)">?</button>
        <div class="d-win-controls" aria-label="窗口控制">
          <button class="d-win-btn" data-action="toggle-sidebar" title="折叠 / 展开左侧栏">—</button>
          <button class="d-win-btn" data-action="win-max" title="全屏 / 还原">□</button>
          <button class="d-win-btn is-close" data-action="win-close-hint" title="原型窗口">✕</button>
        </div>
      </div>
    `;
    el.dataset.mounted = '1';
  }

  const backBtn = document.getElementById('d-tb-back');
  const fwdBtn = document.getElementById('d-tb-fwd');
  if (backBtn) backBtn.disabled = !ui.backStack.length;
  if (fwdBtn) fwdBtn.disabled = !ui.forwardStack.length;

  const titleEl = document.getElementById('d-tb-title');
  if (titleEl) {
    const crumbs = buildBreadcrumbs();
    titleEl.innerHTML = crumbs.map((c, idx) => {
      const sep = idx > 0 ? `<span class="d-crumb-sep">›</span>` : '';
      return c.route
        ? `${sep}<button class="d-crumb is-link" data-action="nav-tab" data-route="${c.route}">${esc(c.label)}</button>`
        : `${sep}<span class="d-crumb">${esc(c.label)}</span>`;
    }).join('');
  }

  const inp = document.getElementById('d-omni-input');
  if (inp && document.activeElement !== inp && inp.value !== ui.searchQuery) {
    inp.value = ui.searchQuery;
  }

  const dd = document.getElementById('d-omni-dropdown');
  if (dd) {
    dd.classList.toggle('is-open', ui.omniOpen);
    dd.innerHTML = sugs.slice(0, 6).map((s) => `
      <button class="d-omni-item" data-action="quick-search" data-q="${esc(s.title)}">
        <span>${esc(s.title)}</span>
        <span style="font-size:11px;color:var(--text-muted)">${esc(s.subtitle)}</span>
      </button>
    `).join('');
  }

  const recvSlot = document.getElementById('d-tb-recv-slot');
  if (recvSlot) {
    recvSlot.innerHTML = recvOn
      ? `<button class="d-btn is-sm is-selected" data-action="sim-incoming-cast" title="模拟局域网手机投屏到当前 Windows 桌面">${icon('cast', 14)} 模拟手机投入</button>`
      : `<button class="d-btn is-sm" data-action="toggle-receiver" title="开启后允许手机投屏到本机">${icon('cast', 14)} 开启桌面接收</button>`;
  }
}

function renderStatusBar() {
  const bar = document.getElementById('d-statusbar');
  if (!bar) return;
  const tmdbOk = Boolean(store.state.tmdb.apiKey);
  const pack = store.state.sourcePack;
  const tvCount = store.state.tvSources.length;
  const chTotal = store.state.tvSources.reduce((acc, s) => acc + flattenSourceChannels(s).length, 0);
  const recvOn = store.state.cast.receiverEnabled;

  bar.innerHTML = `
    <div class="d-sb-group tabular">
      <span class="d-sb-item"><i class="d-sb-dot ${tmdbOk ? '' : 'is-warn'}"></i>TMDB ${tmdbOk ? '已连接' : '待配置'}</span>
      <span class="d-sb-item"><i class="d-sb-dot ${pack ? '' : 'is-warn'}"></i>${pack ? `源包 ${pack.sites?.length || 5} 站就绪` : '未安装点播源包'}</span>
      <span class="d-sb-item"><i class="d-sb-dot ${tvCount ? '' : 'is-off'}"></i>IPTV ${tvCount} 源 · ${chTotal} 频道</span>
      <span class="d-sb-item"><i class="d-sb-dot ${recvOn ? '' : 'is-off'}"></i>桌面投屏接收：${recvOn ? '已开启' : '关闭'}</span>
    </div>
    <div class="d-sb-group" style="gap:6px">
      <button class="d-sb-link" data-action="open-cmd-palette">Ctrl+K 命令面板</button>
      <button class="d-sb-link" data-action="open-modal" data-modal="shortcuts">? 快捷键</button>
      <button class="d-sb-link" data-action="toggle-theme">${store.state.theme === 'dark' ? '曜石深色' : '暖瓷浅色'}</button>
    </div>
  `;
}

// ==================== CENTERED SPOTLIGHT COMMAND PALETTE (Ctrl+K) ====================
function getCommandPaletteItems(rawQ) {
  const q = (rawQ || '').trim().toLowerCase();
  const items = [];

  if (q) {
    items.push({
      sec: '全站检索',
      ic: 'search',
      title: `全站搜索「${rawQ.trim()}」（资料库 + 多站点播源）`,
      sub: 'Enter',
      kind: 'search',
      val: rawQ.trim(),
    });
  }

  const quickCmds = [
    { title: '进入追剧独立多维筛选页', sub: '追剧 › 筛选', ic: 'filter', kind: 'route', val: 'discover', kw: '筛选 discover 追剧 电影 剧集' },
    { title: '进入追番 Bangumi 独立筛选页', sub: '追番 › 筛选', ic: 'anime', kind: 'route', val: 'anime-discover', kw: '番剧 筛选 anime bangumi' },
    { title: '切换深色 / 浅色外观主题', sub: '外观', ic: 'sun', kind: 'action', val: 'toggle-theme', kw: '主题 深色 浅色 theme dark light' },
    { title: '打开本地视频文件播放', sub: '本地直读', ic: 'folder', kind: 'modal', val: 'local-file', kw: '本地 视频 local mkv mp4' },
    { title: '前往电视 IPTV 控制台', sub: '0-9 选台', ic: 'tv', kind: 'route', val: 'tv', kw: '电视 tv iptv 频道' },
    { title: '前往直播广场目录', sub: '6 大平台', ic: 'live', kind: 'route', val: 'live', kw: '直播 live 斗鱼 虎牙 哔哩' },
    { title: '打开九大网盘凭据管理', sub: '设置 › 网盘', ic: 'cloud', kind: 'settings-tab', val: 'pan', kw: '网盘 夸克 阿里 115 二维码 pan' },
  ];
  quickCmds
    .filter((c) => !q || c.title.toLowerCase().includes(q) || c.kw.toLowerCase().includes(q))
    .slice(0, q ? 4 : 5)
    .forEach((c) => items.push({ sec: '快捷命令', ...c }));

  const works = [...DRAMA_ITEMS, ...ANIME_ITEMS].filter(
    (w) => !q || w.title.toLowerCase().includes(q) || (w.originalTitle || '').toLowerCase().includes(q) || (w.pinyin || '').includes(q) || (w.initials || '').includes(q)
  );
  works.slice(0, 4).forEach((w) => {
    items.push({
      sec: '资料库直达',
      ic: w.source === 'bangumi' ? 'anime' : 'drama',
      title: w.title,
      sub: `${w.source === 'bangumi' ? 'Bangumi' : 'TMDB'} · ${w.year || ''}${w.rating != null ? ` · ★ ${w.rating.toFixed(1)}` : ''}`,
      kind: 'work',
      val: w.id,
    });
  });

  if (q) {
    LIVE_ROOMS.filter((r) => r.title.toLowerCase().includes(q) || r.host.toLowerCase().includes(q) || r.platformName.toLowerCase().includes(q))
      .slice(0, 3)
      .forEach((r) => {
        items.push({
          sec: '直播间直达',
          ic: 'live',
          title: r.title,
          sub: `${r.platformName} · ${r.host}`,
          kind: 'live',
          val: r.id,
        });
      });
  }

  return items;
}

function executeCmdItem(item) {
  if (!item) return;
  closeCommandPalette();
  if (item.kind === 'search') runSearch(item.val);
  else if (item.kind === 'route') pushRoute(item.val, {});
  else if (item.kind === 'work') pushRoute('work', { workId: item.val });
  else if (item.kind === 'live') {
    ui.liveRoomId = item.val;
    ui.liveLineId = findLiveRoomById(ui.liveRoomId)?.cdnLines[0]?.id || '';
    ui.section = 'live';
    pushRoute('live-room', { roomId: ui.liveRoomId });
  } else if (item.kind === 'modal') {
    ui.modal = { type: item.val };
    renderModal();
  } else if (item.kind === 'settings-tab') {
    ui.settingsTab = item.val;
    switchTab('settings');
  } else if (item.kind === 'action' && item.val === 'toggle-theme') {
    store.toggleTheme();
    renderSidebar();
    renderStatusBar();
    syncSettingsThemeDom();
  }
}

function openCommandPalette(initialQ = '') {
  closeContextMenu();
  if (ui.fullOpen) exitFullscreen();
  if (ui.modal) { ui.modal = null; renderModal(); }
  ui.cmdOpen = true;
  ui.cmdQuery = initialQ;
  ui.cmdIdx = 0;
  renderCommandPalette({ focusInput: true });
}

function closeCommandPalette() {
  if (!ui.cmdOpen) return;
  ui.cmdOpen = false;
  const layer = document.getElementById('d-cmd-layer');
  if (layer) {
    layer.classList.remove('is-open');
    layer.setAttribute('aria-hidden', 'true');
  }
}

function renderCommandPalette({ focusInput = false } = {}) {
  const layer = document.getElementById('d-cmd-layer');
  if (!layer) return;
  if (!ui.cmdOpen) {
    layer.classList.remove('is-open');
    layer.setAttribute('aria-hidden', 'true');
    return;
  }
  const items = getCommandPaletteItems(ui.cmdQuery);
  if (ui.cmdIdx >= items.length) ui.cmdIdx = 0;

  if (!layer.querySelector('#d-cmd-input')) {
    layer.innerHTML = `
      <div class="d-cmd-box lg-slab">
        <div class="d-cmd-head">
          ${icon('search', 18)}
          <input id="d-cmd-input" class="d-cmd-input" type="search" placeholder="输入片名、番剧、直播主播或桌面命令…" autocomplete="off" />
          <span class="d-kbd">Esc</span>
        </div>
        <div class="d-cmd-list" id="d-cmd-list"></div>
        <div class="d-cmd-foot">
          <span>↑↓ 选择 · Enter 执行 / 全站搜源</span>
          <span>Irisoptic Desktop Command Palette</span>
        </div>
      </div>
    `;
  }

  const inp = document.getElementById('d-cmd-input');
  if (inp && document.activeElement !== inp) inp.value = ui.cmdQuery;

  const listEl = document.getElementById('d-cmd-list');
  if (listEl) {
    let lastSec = '';
    listEl.innerHTML = items.map((it, idx) => {
      const hdr = it.sec !== lastSec ? `<div class="d-cmd-sec">${esc(it.sec)}</div>` : '';
      lastSec = it.sec;
      return `${hdr}
        <button class="d-cmd-row ${idx === ui.cmdIdx ? 'is-active' : ''}" data-action="cmd-run" data-cmd-idx="${idx}">
          ${icon(it.ic, 16)}
          <span style="flex:1;min-width:0;font-size:13.5px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(it.title)}</span>
          <span style="font-size:11.5px;color:var(--text-muted);flex-shrink:0">${esc(it.sub)}</span>
        </button>`;
    }).join('');
  }

  void layer.offsetWidth;
  layer.classList.add('is-open');
  layer.setAttribute('aria-hidden', 'false');
  if (focusInput && inp) {
    inp.focus();
    inp.select();
  }
}

function syncSettingsThemeDom() {
  if (ui.route !== 'settings') return;
  const theme = store.state.theme;
  const brandImg = document.querySelector('#d-stage .d-set-brand img');
  if (brandImg) brandImg.src = brandIconSrc(theme, 'transparent');
  document.querySelectorAll('#d-stage .d-theme-card[data-action="set-theme"]').forEach((card) => {
    const active = card.dataset.val === theme;
    card.classList.toggle('is-selected', active);
    const tag = card.querySelector('.d-status-tag');
    if (tag) {
      tag.classList.toggle('is-ok', active);
      tag.classList.toggle('is-info', !active);
      tag.textContent = active ? '使用中' : '切换';
    }
  });
}

function renderCastDock() {
  const wrap = document.getElementById('d-cast-dock');
  if (!wrap) return;
  const open = Boolean(store.state.cast.activeSession) && !ui.fullOpen && ui.modal?.type !== 'cast-remote';
  wrap.classList.toggle('is-open', open);
  wrap.setAttribute('aria-hidden', open ? 'false' : 'true');
  wrap.innerHTML = open ? renderCastDockDesktop(app) : '';
}

function renderStage({ keepScroll = false, restoreScroll = null, anim = 'none' } = {}) {
  const stage = document.getElementById('d-stage');
  if (!stage) return;
  const prevScroll = stage.scrollTop;
  const prevCanvas = ['vod-watch', 'live-room', 'tv'].includes(ui.route) && !ui.fullOpen ? document.getElementById('d-inline-canvas') : null;

  stage.classList.remove('is-route-enter', 'is-anim-tab', 'is-anim-push', 'is-anim-pop', 'is-in-place-update');
  if (anim !== 'none') {
    void stage.offsetWidth;
    stage.classList.add(`is-anim-${anim}`);
  } else {
    stage.classList.add('is-in-place-update');
  }

  let html = '';
  if (ui.route === 'drama') html = renderDramaDesktop(app);
  else if (ui.route === 'discover') html = renderDiscoverDesktop(app);
  else if (ui.route === 'anime') html = renderAnimeDesktop(app);
  else if (ui.route === 'anime-discover') html = renderAnimeDiscoverDesktop(app);
  else if (ui.route === 'work') html = renderWorkDetailDesktop(app, ui.routeParams.workId);
  else if (ui.route === 'person') html = renderPersonDesktop(app, ui.routeParams.personId);
  else if (ui.route === 'live') html = renderLiveHomeDesktop(app);
  else if (ui.route === 'live-room') html = renderLiveRoomDesktop(app);
  else if (ui.route === 'live-platform') html = renderLivePlatformDesktop(app);
  else if (ui.route === 'tv') html = renderTvDesktop(app);
  else if (ui.route === 'vod-watch') html = renderVodWatchDesktop(app);
  else if (ui.route === 'search') html = renderSearchDesktop(app);
  else if (ui.route === 'library') html = renderLibraryDesktop(app);
  else if (ui.route === 'settings') html = renderSettingsDesktop(app);

  stage.innerHTML = html;
  if (restoreScroll !== null) stage.scrollTop = restoreScroll;
  else if (keepScroll) stage.scrollTop = prevScroll;
  else stage.scrollTop = 0;

  if (!ui.fullOpen && ['vod-watch', 'live-room', 'tv'].includes(ui.route)) {
    player.setOsdVisible(true);
    const freshCanvas = document.getElementById('d-inline-canvas');
    if (freshCanvas) {
      if (prevCanvas) {
        freshCanvas.replaceWith(prevCanvas);
        player.attachCanvas(prevCanvas);
      } else {
        player.attachCanvas(freshCanvas);
      }
    }
    bindScrubHover('d-inline-scrub', 'd-inline-preview');
  }

  const bg =
    ui.route === 'anime'
      ? (ANIME_ITEMS.find((a) => a.id === ui.animeInspectorId)?.backdrop || ANIME_ITEMS[0].backdrop)
      : ['live', 'live-room'].includes(ui.route)
        ? findLiveRoomById(ui.liveRoomId)?.cover
        : DRAMA_ITEMS[ui.dramaHeroIdx || 0]?.backdrop;
  setAmbient(bg);
}

// ==================== CANCELABLE FULLSCREEN & MODAL OVERLAYS ====================
function renderFullscreen({ inPlace = false } = {}) {
  const layer = document.getElementById('d-full-player');
  if (!layer) return;
  clearTimeout(fullCloseTimer);
  if (!ui.fullOpen) {
    layer.classList.remove('is-open');
    layer.setAttribute('aria-hidden', 'true');
    fullCloseTimer = setTimeout(() => {
      if (!ui.fullOpen) layer.innerHTML = '';
    }, 280);
    renderCastDock();
    return;
  }
  const prevCanvas = inPlace ? document.getElementById('d-full-canvas') : null;
  player.setOsdVisible(!ui.fullHudIdle);
  layer.innerHTML = renderFullscreenDesktop(app);
  const freshCanvas = document.getElementById('d-full-canvas');
  if (freshCanvas) {
    if (prevCanvas) {
      freshCanvas.replaceWith(prevCanvas);
      player.attachCanvas(prevCanvas);
    } else {
      player.attachCanvas(freshCanvas);
    }
  }
  if (!inPlace) void layer.offsetWidth;
  layer.classList.add('is-open');
  layer.setAttribute('aria-hidden', 'false');
  bindScrubHover('d-full-scrub', 'd-full-preview');
  renderCastDock();
}

function renderModal() {
  const layer = document.getElementById('d-modal-layer');
  if (!layer) return;
  clearTimeout(modalCloseTimer);
  if (!ui.modal) {
    layer.classList.remove('is-open');
    layer.setAttribute('aria-hidden', 'true');
    modalCloseTimer = setTimeout(() => {
      if (!ui.modal) layer.innerHTML = '';
    }, 240);
    renderCastDock();
    return;
  }
  layer.innerHTML = renderDesktopModal(app);
  void layer.offsetWidth;
  layer.classList.add('is-open');
  layer.setAttribute('aria-hidden', 'false');
  renderCastDock();
}

// ==================== REAL DESKTOP RIGHT-CLICK CONTEXT MENU ====================
function closeContextMenu() {
  if (!ui.ctxOpen) return;
  ui.ctxOpen = false;
  const menu = document.getElementById('d-ctx-menu');
  if (menu) {
    menu.classList.remove('is-open');
    menu.setAttribute('aria-hidden', 'true');
  }
}

function openContextMenu(e, target) {
  const menu = document.getElementById('d-ctx-menu');
  if (!menu) return;
  const type = target.dataset.ctxType;
  const id = target.dataset.ctxId;
  const title = target.dataset.ctxTitle || '';
  let items = '';

  if (type === 'work') {
    const isFav = store.isWorkFavorite(id);
    items = `
      <button class="d-ctx-item" data-action="search-for-work" data-query="${esc(title)}">${icon('search', 14)} 全站搜源「${esc(title.slice(0, 10))}」</button>
      <button class="d-ctx-item" data-action="open-work" data-work-id="${esc(id)}">${icon('layers', 14)} 打开作品档案</button>
      <div class="d-ctx-sep"></div>
      <button class="d-ctx-item" data-action="toggle-work-fav" data-work-id="${esc(id)}">${icon(isFav ? 'heartFilled' : 'heart', 14)} ${isFav ? '取消作品收藏' : '加入作品收藏'}</button>
    `;
  } else if (type === 'live') {
    const room = findLiveRoomById(id);
    items = `
      <button class="d-ctx-item" data-action="enter-live-room" data-room-id="${esc(id)}">${icon('play', 14)} 进入独立直播间</button>
      ${room ? `<button class="d-ctx-item" data-action="open-live-platform" data-platform-id="${esc(room.platformId)}">${icon('filter', 14)} 查看 ${esc(room.platformName)} 分区</button>` : ''}
    `;
  } else if (type === 'history') {
    items = `
      <button class="d-ctx-item" data-action="resume-history" data-history-key="${esc(id)}">${icon('play', 14)} 继续观看「${esc(title.slice(0, 10))}」</button>
      <div class="d-ctx-sep"></div>
      <button class="d-ctx-item" data-action="del-history" data-history-key="${esc(id)}">${icon('trash', 14)} 删除此条观看记录</button>
    `;
  } else if (type === 'source') {
    const isSrcFav = store.isSourceFavorite(id);
    items = `
      <button class="d-ctx-item" data-action="open-vod-picker" data-entry-id="${esc(id)}">${icon('play', 14)} 打开选集与线路弹窗</button>
      <div class="d-ctx-sep"></div>
      <button class="d-ctx-item" data-action="toggle-source-fav" data-entry-id="${esc(id)}">${icon(isSrcFav ? 'heartFilled' : 'heart', 14)} ${isSrcFav ? '取消收藏该片源' : '收藏该站点片源'}</button>
    `;
  }

  if (!items) return;
  menu.innerHTML = items;
  const maxX = Math.max(12, window.innerWidth - 224);
  const maxY = Math.max(12, window.innerHeight - 170);
  menu.style.left = `${Math.min(e.clientX, maxX)}px`;
  menu.style.top = `${Math.min(e.clientY, maxY)}px`;
  ui.ctxOpen = true;
  menu.setAttribute('aria-hidden', 'false');
  void menu.offsetWidth;
  menu.classList.add('is-open');
}

function renderToasts() {
  const wrap = document.getElementById('d-toast-layer');
  if (!wrap) return;
  wrap.innerHTML = (store.state.toasts || []).map((t) => `
    <div class="d-toast lg-slab">
      <span>${esc(t.message)}</span>
      ${t.undoAction ? `<button class="d-btn is-sm is-accent" data-action="toast-undo" data-toast-id="${esc(t.id)}">撤销</button>` : ''}
    </div>
  `).join('');
}

function patchPlaybackDom(p) {
  const tel = formatTelemetry(p);
  const pct = p.durationSec > 0 ? Math.min(100, (p.positionSec / p.durationSec) * 100) : 0;
  ['d-inline-telemetry', 'd-full-telemetry'].forEach((id) => {
    const el = document.getElementById(id);
    if (el) el.textContent = tel || '连接中…';
  });
  const subTel = document.getElementById('d-vod-sub-tel');
  if (subTel && tel) subTel.textContent = `${tel} · ${p.sourceLabel || ''}`;
  const t1 = document.getElementById('d-vod-time');
  const t2 = document.getElementById('d-full-time');
  if (t1) t1.textContent = `${formatTime(p.positionSec)} / ${formatTime(p.durationSec)}`;
  if (t2) t2.textContent = `${formatTime(p.positionSec)} / ${formatTime(p.durationSec)}`;
  ['d-vod-fill', 'd-full-fill'].forEach((id) => { const el = document.getElementById(id); if (el) el.style.width = `${pct}%`; });
  ['d-vod-dot', 'd-full-dot'].forEach((id) => { const el = document.getElementById(id); if (el) el.style.left = `${pct}%`; });

  // CRITICAL: React immediately to phase changes (buffering / error / gesture_required / playing) so overlays ALWAYS show!
  if (patchPlaybackDom._lastPhase !== p.phase) {
    patchPlaybackDom._lastPhase = p.phase;
    if (ui.fullOpen) {
      renderFullscreen({ inPlace: true });
    } else if (['vod-watch', 'live-room', 'tv'].includes(ui.route)) {
      renderStage({ keepScroll: true });
    }
  }
}

function bindScrubHover(zoneId, previewId) {
  const zone = document.getElementById(zoneId);
  const prev = document.getElementById(previewId);
  if (!zone || !prev) return;
  zone.onmousemove = (e) => {
    if (!player.state.durationSec) return;
    const rect = zone.getBoundingClientRect();
    const ratio = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
    prev.style.left = `${ratio * 100}%`;
    prev.textContent = formatTime(ratio * player.state.durationSec);
    prev.classList.add('is-visible');
  };
  zone.onmouseleave = () => prev.classList.remove('is-visible');
}

// ==================== DIRECTIONAL NAVIGATION WITH EXACT SCROLL RESTORATION ====================
function pushRoute(route, params = {}) {
  closeContextMenu();
  const stage = document.getElementById('d-stage');
  ui.backStack.push({
    route: ui.route,
    section: ui.section,
    params: { ...ui.routeParams },
    scrollTop: stage ? stage.scrollTop : 0,
  });
  if (ui.backStack.length > 30) ui.backStack.shift();
  ui.forwardStack = [];
  if (['drama', 'anime', 'live', 'tv'].includes(route)) ui.section = route;
  ui.route = route;
  ui.routeParams = params;
  syncAfterRouteChange(null, 'push');
}

function switchTab(route) {
  closeContextMenu();
  if (ui.route === route && !Object.keys(ui.routeParams).length) return;
  const stage = document.getElementById('d-stage');
  ui.backStack.push({
    route: ui.route,
    section: ui.section,
    params: { ...ui.routeParams },
    scrollTop: stage ? stage.scrollTop : 0,
  });
  ui.forwardStack = [];
  if (['drama', 'anime', 'live', 'tv'].includes(route)) ui.section = route;
  ui.route = route;
  ui.routeParams = {};
  syncAfterRouteChange(null, 'tab');
}

function goBack() {
  closeContextMenu();
  if (!ui.backStack.length) return;
  const stage = document.getElementById('d-stage');
  ui.forwardStack.push({
    route: ui.route,
    section: ui.section,
    params: { ...ui.routeParams },
    scrollTop: stage ? stage.scrollTop : 0,
  });
  const prev = ui.backStack.pop();
  if (ui.route === 'vod-watch' && prev.route !== 'vod-watch') player.stop();
  ui.route = prev.route;
  ui.section = prev.section;
  ui.routeParams = prev.params;
  syncAfterRouteChange(prev.scrollTop, 'pop');
}

function goForward() {
  closeContextMenu();
  if (!ui.forwardStack.length) return;
  const stage = document.getElementById('d-stage');
  ui.backStack.push({
    route: ui.route,
    section: ui.section,
    params: { ...ui.routeParams },
    scrollTop: stage ? stage.scrollTop : 0,
  });
  const next = ui.forwardStack.pop();
  ui.route = next.route;
  ui.section = next.section;
  ui.routeParams = next.params;
  syncAfterRouteChange(next.scrollTop, 'push');
}

function syncAfterRouteChange(restoreScroll = null, anim = 'tab') {
  if (!['vod-watch', 'live-room', 'tv'].includes(ui.route) && !store.state.cast.incomingTakeover) {
    player.stop();
  }
  renderSidebar();
  renderTitlebar();
  renderStage({ restoreScroll, anim });
  renderStatusBar();
  if (ui.route === 'live-room') startLivePlayback();
  if (ui.route === 'tv') startTvPlayback();
}

// ==================== PLAYBACK FLOWS ====================
function startVod({ entryId, lineId, ep = 1, startPosSec = 0 }) {
  const entry = findSourceEntryById(entryId);
  if (!entry) return;
  const line = entry.lines.find((l) => l.id === lineId) || entry.lines[0];
  if (line.panId && line.panRequiresAuth !== false) {
    const cred = store.state.panCreds[line.panId];
    if (!cred || cred.status !== 'valid') {
      ui.pendingAuthCont = { entryId, lineId: line.id, ep, startPosSec, wholeSeason: Boolean(line.wholeSeasonPlaceholder) };
      ui.modal = { type: 'pan-auth', panId: line.panId, qrSeed: 1, qrExpired: false };
      renderModal();
      return;
    }
  }
  const epObj = line.episodes.find((e) => e.ep === ep) || line.episodes[0];
  ui.vodContext = { entryId, lineId: line.id, ep: epObj.ep };
  ui.epChunkIdx = null;
  ui.section = entry.sectionHint === 'anime' ? 'anime' : 'drama';

  const saveProgress = (sec) => {
    store.recordVodProgress({
      siteId: entry.siteId,
      siteName: entry.siteName,
      entryId: entry.entryId,
      workId: entry.workId,
      sectionHint: entry.sectionHint,
      title: entry.cleanTitle || entry.title,
      ep: epObj.ep,
      epLabel: epObj.label,
      lineId: line.id,
      lineName: line.name,
      positionSec: sec,
      durationSec: epObj.durationSec,
      cover: entry.backdrop || entry.cover,
    });
  };

  player.load(
    {
      mode: 'vod',
      title: entry.cleanTitle || entry.title,
      subtitle: epObj.label,
      sourceLabel: entry.siteName,
      lineName: line.name,
      cover: entry.backdrop || entry.cover,
      brightScene: Boolean(entry.brightScene),
      durationSec: epObj.durationSec,
      startPosSec: line.seekable === false ? 0 : startPosSec,
      seekable: line.seekable !== false,
      failMode: line.failMode || null,
      errorReason: line.errorReason || '',
      streamSpec: {
        decodedRes: line.decodedRes,
        qualityTier: line.qualityTier,
        codec: line.codec,
        audioCodec: line.audioCodec,
        hwDecode: line.hwDecode,
        bitrateMbps: line.bitrateMbps,
        speedRangeKB: line.speedRangeKB,
      },
      danmakuOn: false,
    },
    {
      onFirstFrame: () => {
        saveProgress(startPosSec);
        if (ui.fullOpen) renderFullscreen({ inPlace: true });
        else if (ui.route === 'vod-watch') renderStage({ keepScroll: true });
      },
      onTick: (st) => {
        const sec = typeof st === 'number' ? st : st?.positionSec || 0;
        if (Math.floor(sec) % 10 === 0) saveProgress(sec);
      },
      onNaturalEnd: () => {
        if (store.state.autoNextEpisode) {
          const idx = line.episodes.findIndex((e) => e.ep === epObj.ep);
          if (idx >= 0 && idx + 1 < line.episodes.length) {
            store.toast(`自动连播 ${line.episodes[idx + 1].label}`);
            startVod({ entryId, lineId: line.id, ep: line.episodes[idx + 1].ep, startPosSec: 0 });
          }
        }
      },
    }
  );

  if (ui.route !== 'vod-watch') {
    pushRoute('vod-watch', {});
  } else {
    renderTitlebar();
    renderStage({ keepScroll: true });
  }
}

function startLivePlayback() {
  const room = findLiveRoomById(ui.liveRoomId);
  if (!room) return;
  const line = room.cdnLines.find((l) => l.id === ui.liveLineId) || room.cdnLines[0];
  ui.liveLineId = line.id;
  const isOffline = room.status === 'offline';
  player.load(
    {
      mode: 'live',
      title: room.title,
      subtitle: room.host,
      sourceLabel: room.platformName,
      lineName: line.name,
      cover: room.cover,
      requiresGesture: Boolean(room.requiresGesture),
      officialEmbedNoSpeed: Boolean(room.officialEmbedNoSpeed),
      failMode: isOffline ? 'live_offline' : null,
      errorReason: isOffline ? '主播当前未开播或接口限流 (-352)' : null,
      streamSpec: {
        decodedRes: line.decodedRes,
        qualityTier: line.qualityTier,
        bitrateMbps: line.bitrateMbps,
        speedRangeKB: line.speedRangeKB,
      },
      danmakuOn: true,
    },
    {
      onFirstFrame: () => {
        if (ui.fullOpen) renderFullscreen({ inPlace: true });
        else if (ui.route === 'live-room') renderStage({ keepScroll: true });
      },
    }
  );
}

function startTvPlayback() {
  const src = store.state.tvSources.find((s) => s.id === ui.tvPlayingSourceId) || store.state.tvSources[0];
  if (!src) return;
  const ch = flattenSourceChannels(src).find((c) => c.id === ui.tvChannelId) || src.groups[0]?.channels[0];
  if (!ch) return;
  const line = ch.lines.find((l) => l.id === ui.tvLineId) || ch.lines[0];
  ui.tvLineId = line.id;

  player.load(
    {
      mode: 'tv',
      title: ch.name,
      subtitle: src.name,
      sourceLabel: src.name,
      lineName: line.name,
      cover: ch.cover || ch.poster || null,
      failMode: ch.simulateFail ? 'channel_error' : null,
      errorReason: ch.simulateFail ? '频道测试源超时（不会覆盖上次成功记录）' : null,
      streamSpec: {
        decodedRes: line.decodedRes || '1920×1080',
        qualityTier: line.qualityTier || '1080p50',
        bitrateMbps: line.bitrateMbps || 7.2,
        speedRangeKB: line.speedRangeKB || [900, 1400],
      },
      danmakuOn: false,
    },
    {
      onFirstFrame: () => {
        store.recordLastSuccessTv({
          sourceId: src.id,
          sourceName: src.name,
          groupId: ui.tvGroupId,
          channelId: ch.id,
          channelName: ch.name,
          lineId: line.id,
        });
        if (ui.fullOpen) renderFullscreen({ inPlace: true });
        else if (ui.route === 'tv') renderStage({ keepScroll: true });
      },
    }
  );
}

function enterFullscreen() {
  if (!player.state.active) return;
  closeContextMenu();
  closeCommandPalette();
  ui.fullOpen = true;
  ui.fullHudIdle = false;
  ui.fullDrawer = null;
  renderFullscreen();
  resetFullIdleTimer();
}

function exitFullscreen() {
  if (!ui.fullOpen) return;
  ui.fullOpen = false;
  ui.fullDrawer = null;
  clearTimeout(fullIdleTimer);
  renderFullscreen();
  renderStage({ keepScroll: true });
}

function resetFullIdleTimer() {
  clearTimeout(fullIdleTimer);
  if (ui.fullHudIdle) {
    ui.fullHudIdle = false;
    const hud = document.getElementById('d-full-hud');
    if (hud) hud.classList.remove('is-idle');
    player.setOsdVisible(true);
  }
  fullIdleTimer = setTimeout(() => {
    if (ui.fullOpen && !ui.fullDrawer && player.state.isPlaying) {
      ui.fullHudIdle = true;
      const hud = document.getElementById('d-full-hud');
      if (hud) hud.classList.add('is-idle');
      player.setOsdVisible(false);
    }
  }, 3400);
}

function runSearch(q) {
  ui.searchQuery = q;
  ui.searchSiteFilter = '';
  ui.searchSelectedEntryId = '';
  ui.searchSelectedLineId = '';
  ui.omniOpen = false;
  if (ui.route !== 'search') pushRoute('search', {});
  else renderTitlebar();

  const trimmed = q.trim();
  if (!trimmed) {
    ui.searchState = null;
    ui.searchMetaTmdb = [];
    ui.searchMetaBgm = [];
    renderStage({ keepScroll: true });
    return;
  }
  ui.searchMetaTmdb = store.state.tmdb.apiKey ? searchTmdb(trimmed) : [];
  ui.searchMetaBgm = searchBangumi(trimmed);
  if (!store.state.sourcePack) {
    ui.searchState = null;
    renderStage({ keepScroll: true });
    return;
  }
  searchCtrl.run(trimmed, store.state.sourcePack, (snap) => {
    ui.searchState = snap;
    if (!ui.searchSelectedEntryId && snap.aggregated?.length) {
      ui.searchSelectedEntryId = snap.aggregated[0].entry.entryId;
      ui.searchSelectedLineId = snap.aggregated[0].entry.lines?.[0]?.id || '';
    }
    if (ui.route === 'search') renderStage({ keepScroll: true });
  });
}

// ==================== SURGICAL IN-PLACE TV CHANNEL FILTER ====================
function patchTvChannelListDom() {
  const listEl = document.getElementById('d-tv-ch-list');
  const titleEl = document.getElementById('d-tv-filter-title');
  if (!listEl) return;
  const sources = store.state.tvSources;
  const selSource = sources.find((s) => s.id === ui.tvSourceId) || sources[0];
  if (!selSource) return;
  const selGroup = selSource.groups.find((g) => g.id === ui.tvGroupId) || selSource.groups[0];
  const filterQ = (ui.tvFilterQuery || '').trim().toLowerCase();
  const visibleChannels = filterQ
    ? flattenSourceChannels(selSource).filter((c) => c.name.toLowerCase().includes(filterQ) || String(c.number).includes(filterQ))
    : selGroup.channels;

  if (titleEl) {
    titleEl.textContent = filterQ ? `过滤结果 (${visibleChannels.length})` : `${selGroup.name} (${selGroup.channels.length})`;
  }
  listEl.innerHTML = visibleChannels.length
    ? visibleChannels.map((ch) => `
        <button class="d-ch-row ${ch.id === ui.tvChannelId ? 'is-active' : ''}" data-action="tv-select-channel" data-source-id="${selSource.id}" data-group-id="${ch.groupId || selGroup.id}" data-channel-id="${ch.id}">
          <span class="d-ch-num tabular">${esc(ch.number)}</span>
          <span class="d-ch-logo">${esc(ch.logoText || 'TV')}</span>
          <div style="min-width:0;flex:1">
            <div style="font-size:13px;font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(ch.name)}</div>
            <div style="font-size:11px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${ch.epg?.current ? esc(ch.epg.current.title) : '暂无节目单'}</div>
          </div>
          <span class="tabular" style="font-size:11px;color:var(--text-muted)">${ch.lines.length}线</span>
        </button>
      `).join('')
    : `<div style="padding:20px 10px;text-align:center;font-size:12px;color:var(--text-muted)">未找到匹配频道</div>`;
}

// ==================== CONTEXT-AWARE DESKTOP KEYBOARD & LAYERED ESCAPE ====================
function isTypingTarget(el) {
  if (!el) return false;
  const tag = el.tagName;
  return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || el.isContentEditable;
}

window.addEventListener('keydown', (e) => {
  // Ctrl+K / Cmd+K opens Centered Spotlight Command Palette!
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault();
    if (ui.cmdOpen) closeCommandPalette();
    else openCommandPalette('');
    return;
  }

  // Command Palette Keyboard Navigation
  if (ui.cmdOpen) {
    if (e.key === 'Escape') {
      e.preventDefault();
      closeCommandPalette();
      return;
    }
    const items = getCommandPaletteItems(ui.cmdQuery);
    if (e.key === 'ArrowDown' && items.length) {
      e.preventDefault();
      ui.cmdIdx = (ui.cmdIdx + 1) % items.length;
      renderCommandPalette();
      return;
    }
    if (e.key === 'ArrowUp' && items.length) {
      e.preventDefault();
      ui.cmdIdx = (ui.cmdIdx - 1 + items.length) % items.length;
      renderCommandPalette();
      return;
    }
    if (e.key === 'Enter' && items.length) {
      e.preventDefault();
      executeCmdItem(items[ui.cmdIdx] || items[0]);
      return;
    }
    return;
  }

  // STRICT INPUT FOCUS ISOLATION: inside text inputs, ONLY Escape blurs the input!
  if (isTypingTarget(document.activeElement)) {
    if (e.key === 'Escape') {
      e.preventDefault();
      document.activeElement.blur();
      ui.omniOpen = false;
      document.getElementById('d-omni-dropdown')?.classList.remove('is-open');
    }
    return;
  }

  // STRICTLY LAYERED ESCAPE UNWINDING
  if (e.key === 'Escape') {
    e.preventDefault();
    if (ui.ctxOpen) { closeContextMenu(); return; }
    if (ui.modal) { ui.modal = null; renderModal(); return; }
    if (ui.fullDrawer) { ui.fullDrawer = null; renderFullscreen({ inPlace: true }); return; }
    if (ui.fullOpen) {
      if (store.state.cast.incomingTakeover) {
        store.stopIncomingCast();
        player.stop();
      }
      exitFullscreen();
      return;
    }
    if (ui.backStack.length) { goBack(); return; }
    return;
  }

  if (e.key === '/' && !ui.fullOpen && !ui.modal) {
    e.preventDefault();
    openCommandPalette('');
    return;
  }

  if (e.key === '?' && !ui.modal) {
    e.preventDefault();
    ui.modal = { type: 'shortcuts' };
    renderModal();
    return;
  }

  // Playback context shortcuts (active only when modal is closed & player is active!)
  if (!ui.modal && player.state.active) {
    if (e.key === ' ') {
      e.preventDefault();
      player.togglePlay();
      if (ui.fullOpen) renderFullscreen({ inPlace: true });
      else renderStage({ keepScroll: true });
      return;
    }
    if (e.key.toLowerCase() === 'f') {
      e.preventDefault();
      if (ui.fullOpen) exitFullscreen();
      else enterFullscreen();
      return;
    }
    if (e.key.toLowerCase() === 'm') {
      e.preventDefault();
      player.toggleMute();
      if (ui.fullOpen) renderFullscreen({ inPlace: true });
      else renderStage({ keepScroll: true });
      return;
    }
    if (e.key === 'ArrowRight' && ui.modal?.type === 'still-preview') {
      e.preventDefault();
      const w = findWorkById(ui.modal.workId);
      const len = w?.stills?.length || 1;
      ui.modal.stillIdx = (Number(ui.modal.stillIdx || 0) + 1) % len;
      renderModal();
      return;
    }
    if (e.key === 'ArrowLeft' && ui.modal?.type === 'still-preview') {
      e.preventDefault();
      const w = findWorkById(ui.modal.workId);
      const len = w?.stills?.length || 1;
      ui.modal.stillIdx = (Number(ui.modal.stillIdx || 0) - 1 + len) % len;
      renderModal();
      return;
    }
    if (e.key === 'ArrowRight' && player.state.mode === 'vod') {
      e.preventDefault();
      if (!player.seekDelta(10)) store.toast('当前线路不支持拖动进度', 'warning');
      return;
    }
    if (e.key === 'ArrowLeft' && player.state.mode === 'vod') {
      e.preventDefault();
      if (!player.seekDelta(-10)) store.toast('当前线路不支持拖动进度', 'warning');
      return;
    }
    if (e.key === 'ArrowUp') {
      e.preventDefault();
      player.setVolume(Math.min(100, player.state.volume + 10));
      store.toast(`音量 ${player.state.volume}%`);
      return;
    }
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      player.setVolume(Math.max(0, player.state.volume - 10));
      store.toast(`音量 ${player.state.volume}%`);
      return;
    }
  }

  // TV 0-9 quick digit channel jump
  if (ui.route === 'tv' && !ui.modal && /^[0-9]$/.test(e.key)) {
    digitBuffer = (digitBuffer + e.key).slice(-2);
    clearTimeout(digitTimer);
    store.toast(`数字换台：${digitBuffer}`);
    digitTimer = setTimeout(() => {
      const src = store.state.tvSources.find((s) => s.id === ui.tvSourceId) || store.state.tvSources[0];
      const match = src ? flattenSourceChannels(src).find((c) => Number(c.number) === Number(digitBuffer)) : null;
      digitBuffer = '';
      if (match) {
        ui.tvPlayingSourceId = src.id;
        ui.tvGroupId = match.groupId;
        ui.tvChannelId = match.id;
        renderStage({ keepScroll: true });
        startTvPlayback();
      }
    }, 650);
  }
});

// ==================== POINTER-TRACKED SPECULAR GLINT + MOUSE & INPUT EVENTS ====================
document.addEventListener('pointermove', (e) => {
  const glintEl = e.target.closest?.('.d-glint');
  if (!glintEl || glintRaf) return;
  const cx = e.clientX;
  const cy = e.clientY;
  glintRaf = requestAnimationFrame(() => {
    glintRaf = 0;
    const rect = glintEl.getBoundingClientRect();
    glintEl.style.setProperty('--mx', `${Math.round(cx - rect.left)}px`);
    glintEl.style.setProperty('--my', `${Math.round(cy - rect.top)}px`);
  });
}, { passive: true });

document.addEventListener('contextmenu', (e) => {
  const target = e.target.closest('[data-ctx-type]');
  if (target) {
    e.preventDefault();
    openContextMenu(e, target);
  } else {
    closeContextMenu();
  }
});

document.addEventListener('dblclick', (e) => {
  const dblWork = e.target.closest('[data-dbl-work-id]');
  if (dblWork && !e.target.closest('button')) {
    pushRoute('work', { workId: dblWork.dataset.dblWorkId });
    return;
  }
  if (e.target.closest('#d-stage-video') && !e.target.closest('button, input')) {
    enterFullscreen();
  } else if (e.target.closest('#d-full-player') && !e.target.closest('button, aside, .d-scrub-zone')) {
    exitFullscreen();
  }
});

document.addEventListener('mousemove', (e) => {
  if (ui.fullOpen && e.target.closest('#d-full-player')) resetFullIdleTimer();
});

window.addEventListener('resize', () => {
  closeContextMenu();
  updateSidebarIndicator(true);
});
document.getElementById('d-stage')?.addEventListener('scroll', closeContextMenu, { passive: true });

document.addEventListener('focusin', (e) => {
  if (e.target?.id === 'd-omni-input') {
    ui.omniOpen = true;
    document.getElementById('d-omni-dropdown')?.classList.add('is-open');
  }
});

document.addEventListener('input', (e) => {
  if (e.target?.id === 'd-cmd-input') {
    ui.cmdQuery = e.target.value;
    ui.cmdIdx = 0;
    renderCommandPalette();
    return;
  }

  if (e.target?.id === 'd-omni-input') {
    ui.searchQuery = e.target.value;
    const dd = document.getElementById('d-omni-dropdown');
    if (dd) {
      const sugs = matchSuggestions(ui.searchQuery);
      dd.innerHTML = sugs.slice(0, 6).map((s) => `
        <button class="d-omni-item" data-action="quick-search" data-q="${esc(s.title)}">
          <span>${esc(s.title)}</span>
          <span style="font-size:11px;color:var(--text-muted)">${esc(s.subtitle)}</span>
        </button>
      `).join('');
      dd.classList.add('is-open');
    }
    return;
  }

  if (e.target?.id === 'd-tv-filter') {
    ui.tvFilterQuery = e.target.value;
    patchTvChannelListDom();
    return;
  }

  if (e.target?.dataset?.rangeAction === 'set-volume') {
    const val = Number(e.target.value) || 0;
    player.setVolume(val);
    if (val === 0 && !player.state.muted) player.toggleMute();
    const muteBtn = e.target.previousElementSibling;
    if (muteBtn && muteBtn.dataset?.action === 'player-toggle-mute') {
      muteBtn.innerHTML = icon(player.state.muted || val === 0 ? 'mute' : 'volume', 14);
    }
  }
});

document.addEventListener('click', (e) => {
  if (!e.target.closest('#d-ctx-menu') && ui.ctxOpen) {
    closeContextMenu();
  }
  if (!e.target.closest('.d-omnibox-wrap') && ui.omniOpen) {
    ui.omniOpen = false;
    document.getElementById('d-omni-dropdown')?.classList.remove('is-open');
  }
  if (e.target?.id === 'd-cmd-layer') {
    closeCommandPalette();
    return;
  }
  if (e.target?.id === 'd-modal-layer') {
    ui.modal = null;
    renderModal();
    return;
  }

  const el = e.target.closest('[data-action]');
  if (!el) return;
  if (el.closest('#d-ctx-menu')) closeContextMenu();
  const act = el.dataset.action;

  switch (act) {
    case 'open-cmd-palette':
      openCommandPalette('');
      break;
    case 'close-cmd-palette':
      closeCommandPalette();
      break;
    case 'cmd-run': {
      const items = getCommandPaletteItems(ui.cmdQuery);
      executeCmdItem(items[Number(el.dataset.cmdIdx) || 0]);
      break;
    }
    case 'win-max':
      if (player.state.active) enterFullscreen();
      else store.toast('桌面窗口已贴合当前显示器视口');
      break;
    case 'win-close-hint':
      store.toast('Irisoptic Windows 桌面原型运行中');
      break;
    case 'toggle-sidebar':
      ui.sidebarCollapsed = !ui.sidebarCollapsed;
      renderSidebar();
      setTimeout(() => updateSidebarIndicator(true), 250);
      break;
    case 'nav-tab':
      switchTab(el.dataset.route);
      break;
    case 'open-route':
      pushRoute(el.dataset.route, {});
      break;
    case 'nav-back':
      goBack();
      break;
    case 'nav-forward':
      goForward();
      break;
    case 'open-work':
      pushRoute('work', { workId: el.dataset.workId });
      break;
    case 'open-person':
      pushRoute('person', { personId: el.dataset.personId });
      break;
    case 'open-discover-preset':
      ui.discover = { mediaType: el.dataset.media || 'tv', genre: el.dataset.genre || 'all', originRegion: 'all', year: '全部年份', sort: 'popularity.desc' };
      pushRoute('discover', {});
      break;
    case 'disc-set':
      ui.discover[el.dataset.field] = el.dataset.val;
      if (el.dataset.field === 'mediaType') ui.discover.genre = 'all';
      renderStage({ keepScroll: true });
      break;
    case 'disc-reset':
      ui.discover = { mediaType: 'tv', genre: 'all', originRegion: 'all', year: '全部年份', sort: 'popularity.desc' };
      renderStage({ keepScroll: true });
      break;
    case 'disc-view-mode':
      ui.discoverViewMode = el.dataset.mode || 'grid';
      renderStage({ keepScroll: true });
      break;
    case 'drama-hero-pick': {
      ui.dramaHeroIdx = Number(el.dataset.idx) || 0;
      renderStage({ keepScroll: true });
      const h = document.querySelector('.d-hero');
      if (h) { void h.offsetWidth; h.classList.add('is-hero-crossfade'); }
      break;
    }
    case 'anime-board-mode':
      ui.animeBoardMode = el.dataset.mode || 'week';
      renderStage({ keepScroll: true });
      break;
    case 'anime-set-day': {
      ui.animeBoardMode = 'day';
      ui.animeWeekday = el.dataset.day;
      const firstOfDay = ANIME_ITEMS.find((a) => a.weekday === ui.animeWeekday);
      if (firstOfDay) ui.animeInspectorId = firstOfDay.id;
      renderStage({ keepScroll: true });
      break;
    }
    case 'anime-inspect':
      ui.animeInspectorId = el.dataset.workId;
      renderStage({ keepScroll: true });
      requestAnimationFrame(() => document.getElementById('d-anime-inspector-ribbon')?.classList.add('is-inspect-fade'));
      break;
    case 'adisc-reset':
      ui.animeDiscover = { season: '全部季度', tag: '全部题材', sort: 'rank.asc' };
      renderStage({ keepScroll: true });
      break;
    case 'adisc-set':
      ui.animeDiscover[el.dataset.field] = el.dataset.val;
      renderStage({ keepScroll: true });
      break;
    case 'adisc-view-mode':
      ui.animeDiscoverViewMode = el.dataset.mode || 'grid';
      renderStage({ keepScroll: true });
      break;
    case 'search-for-work':
    case 'quick-search':
      runSearch(el.dataset.query || el.dataset.q || '');
      break;
    case 'search-filter-site':
      ui.searchSiteFilter = el.dataset.site || '';
      renderStage({ keepScroll: true });
      break;
    case 'search-pick-entry':
      ui.searchSelectedEntryId = el.dataset.entryId;
      ui.searchSelectedLineId = '';
      ui.searchEpChunkIdx = null;
      renderStage({ keepScroll: true });
      requestAnimationFrame(() => document.getElementById('d-search-inspector-pane')?.classList.add('is-inspect-fade'));
      break;
    case 'search-pick-line':
      ui.searchSelectedLineId = el.dataset.lineId;
      ui.searchEpChunkIdx = null;
      renderStage({ keepScroll: true });
      break;
    case 'search-ep-chunk':
      ui.searchEpChunkIdx = Number(el.dataset.chunkIdx) || 0;
      renderStage({ keepScroll: true });
      break;
    case 'search-ep-toggle-reverse':
      ui.searchEpReverse = !ui.searchEpReverse;
      renderStage({ keepScroll: true });
      break;
    case 'ep-chunk':
      ui.epChunkIdx = Number(el.dataset.chunkIdx) || 0;
      if (ui.fullOpen) renderFullscreen({ inPlace: true });
      else renderStage({ keepScroll: true });
      break;
    case 'ep-toggle-reverse':
      ui.epReverse = !ui.epReverse;
      if (ui.fullOpen) renderFullscreen({ inPlace: true });
      else renderStage({ keepScroll: true });
      break;
    case 'modal-ep-chunk':
      if (ui.modal) { ui.modal.epChunkIdx = Number(el.dataset.chunkIdx) || 0; renderModal(); }
      break;
    case 'modal-ep-toggle-reverse':
      if (ui.modal) { ui.modal.epReverse = !ui.modal.epReverse; renderModal(); }
      break;
    case 'open-still-modal':
      ui.modal = { type: 'still-preview', workId: el.dataset.workId, stillIdx: Number(el.dataset.stillIdx) || 0 };
      renderModal();
      break;
    case 'still-step':
      if (ui.modal?.type === 'still-preview') {
        const w = findWorkById(ui.modal.workId);
        const len = w?.stills?.length || 1;
        ui.modal.stillIdx = (Number(ui.modal.stillIdx || 0) + (Number(el.dataset.delta) || 1) + len) % len;
        renderModal();
      }
      break;
    case 'still-go-search':
      ui.modal = null;
      renderModal();
      runSearch(el.dataset.query || '');
      break;
    case 'open-vod-picker':
      ui.modal = { type: 'vod-picker', entryId: el.dataset.entryId };
      renderModal();
      break;
    case 'vp-pick-line':
      if (ui.modal) { ui.modal.lineId = el.dataset.lineId; ui.modal.epChunkIdx = null; renderModal(); }
      break;
    case 'vp-play':
      ui.modal = null;
      renderModal();
      startVod({ entryId: el.dataset.entryId, lineId: el.dataset.lineId, ep: Number(el.dataset.ep) || 1 });
      break;
    case 'resume-history': {
      const h = store.state.history.find((x) => x.key === el.dataset.historyKey);
      if (h) startVod({ entryId: h.entryId, lineId: h.lineId, ep: h.ep, startPosSec: h.positionSec });
      break;
    }
    case 'vod-switch-ep':
      if (ui.vodContext) {
        ui.fullDrawer = null;
        startVod({ entryId: ui.vodContext.entryId, lineId: ui.vodContext.lineId, ep: Number(el.dataset.ep) });
      }
      break;
    case 'vod-switch-line': {
      const entry = findSourceEntryById(el.dataset.entryId);
      const nextLine = entry?.lines.find((l) => l.id === el.dataset.lineId);
      if (!entry || !nextLine) break;
      if (ui.modal?.type === 'vod-lines') { ui.modal = null; renderModal(); }
      if (nextLine.exactEpisodeMap === false && !nextLine.wholeSeasonPlaceholder) {
        ui.fullDrawer = null;
        ui.modal = { type: 'ambiguous-ep', entryId: entry.entryId, lineId: nextLine.id };
        if (ui.fullOpen) exitFullscreen();
        renderModal();
        break;
      }
      const keepPos = nextLine.seekable !== false ? player.state.positionSec : 0;
      ui.fullDrawer = null;
      startVod({ entryId: entry.entryId, lineId: nextLine.id, ep: ui.vodContext?.ep || 1, startPosSec: keepPos });
      if (!ui.modal) store.toast(`已切换至 ${nextLine.name}${keepPos ? '（保留当前进度）' : ''}`);
      break;
    }
    case 'vod-toggle-play':
      player.togglePlay();
      if (ui.fullOpen) renderFullscreen({ inPlace: true });
      else renderStage({ keepScroll: true });
      break;
    case 'vod-next-ep':
      if (ui.vodContext) {
        const entry = findSourceEntryById(ui.vodContext.entryId);
        const line = entry?.lines.find((l) => l.id === ui.vodContext.lineId);
        const nextEp = line?.episodes.find((ep) => ep.ep === ui.vodContext.ep + 1);
        if (nextEp) startVod({ entryId: entry.entryId, lineId: line.id, ep: nextEp.ep });
        else store.toast('已是最后一集');
      }
      break;
    case 'vod-seek-delta':
      player.seekDelta(Number(el.dataset.delta) || 0);
      break;
    case 'vod-cycle-speed': {
      const rates = [1, 1.25, 1.5, 2, 0.75];
      player.setSpeed(rates[(rates.indexOf(player.state.speedRate) + 1) % rates.length]);
      if (ui.fullOpen) renderFullscreen({ inPlace: true });
      else renderStage({ keepScroll: true });
      break;
    }
    case 'vod-retry':
      if (ui.vodContext) startVod(ui.vodContext);
      break;
    case 'scrub-click': {
      const rect = el.getBoundingClientRect();
      const ratio = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
      if (player.state.durationSec > 0) {
        if (!player.seek(ratio * player.state.durationSec)) {
          store.toast('当前线路不支持拖动进度', 'warning');
        }
      }
      break;
    }
    case 'enter-fullscreen':
      enterFullscreen();
      break;
    case 'exit-fullscreen':
      exitFullscreen();
      break;
    case 'full-drawer':
      ui.fullDrawer = ui.fullDrawer === el.dataset.drawer ? null : el.dataset.drawer;
      renderFullscreen({ inPlace: true });
      break;
    case 'close-full-drawer': {
      const dr = document.querySelector('#d-full-player .d-full-drawer');
      if (dr) {
        dr.classList.add('is-closing');
        setTimeout(() => {
          ui.fullDrawer = null;
          if (ui.fullOpen) renderFullscreen({ inPlace: true });
        }, 185);
      } else {
        ui.fullDrawer = null;
        renderFullscreen({ inPlace: true });
      }
      break;
    }
    case 'player-toggle-mute':
      player.toggleMute();
      if (ui.fullOpen) {
        renderFullscreen({ inPlace: true });
      } else if (ui.route === 'tv') {
        el.innerHTML = icon(player.state.muted ? 'mute' : 'volume', 14);
        const range = el.nextElementSibling;
        if (range && range.dataset?.rangeAction === 'set-volume') {
          range.value = player.state.muted ? '0' : String(player.state.volume);
        }
      } else {
        renderStage({ keepScroll: true });
      }
      break;
    case 'player-toggle-danmaku': {
      player.toggleDanmaku();
      const sw = el.querySelector('.d-switch');
      if (sw) {
        sw.classList.toggle('is-on', player.state.danmakuOn);
      } else if (ui.fullOpen) {
        renderFullscreen({ inPlace: true });
      } else {
        renderStage({ keepScroll: true });
      }
      break;
    }
    case 'player-gesture-play':
      player.triggerGesturePlay();
      renderStage({ keepScroll: true });
      break;
    case 'set-audio':
      player.setAudioTrack(el.dataset.val);
      if (ui.fullOpen) renderFullscreen({ inPlace: true });
      else renderModal();
      break;
    case 'set-sub':
      player.setSubtitleTrack(el.dataset.val);
      if (ui.fullOpen) renderFullscreen({ inPlace: true });
      else renderModal();
      break;
    case 'set-dm-opt':
      player.setDanmakuOption(el.dataset.key, Number(el.dataset.val));
      if (ui.fullOpen) renderFullscreen({ inPlace: true });
      else renderModal();
      break;
    case 'set-aspect':
      player.setAspect(el.dataset.val);
      if (ui.fullOpen) renderFullscreen({ inPlace: true });
      else { renderStage({ keepScroll: true }); renderModal(); }
      break;
    case 'sim-buffer':
      player.simulateBuffering(2200);
      store.toast('模拟 2.2s 网络缓冲…');
      break;
    case 'sim-end':
      player.simulateEndNow();
      break;
    case 'live-home-filter':
      ui.liveHomeFilter = el.dataset.plat || 'all';
      ui.liveHomeCat = el.dataset.cat || '';
      renderStage({ keepScroll: true });
      break;
    case 'enter-live-room':
      ui.liveRoomId = el.dataset.roomId;
      ui.liveLineId = findLiveRoomById(ui.liveRoomId)?.cdnLines[0]?.id || '';
      ui.section = 'live';
      pushRoute('live-room', { roomId: ui.liveRoomId });
      break;
    case 'toggle-live-chat':
      ui.liveChatOpen = !ui.liveChatOpen;
      renderStage({ keepScroll: true });
      break;
    case 'select-live-room':
      ui.liveRoomId = el.dataset.roomId;
      ui.liveLineId = findLiveRoomById(ui.liveRoomId)?.cdnLines[0]?.id || '';
      renderTitlebar();
      renderStage({ keepScroll: true });
      startLivePlayback();
      break;
    case 'tv-step': {
      const src = store.state.tvSources.find((s) => s.id === ui.tvPlayingSourceId) || store.state.tvSources[0];
      const all = src ? flattenSourceChannels(src) : [];
      if (!all.length) break;
      const curIdx = Math.max(0, all.findIndex((c) => c.id === ui.tvChannelId));
      const next = all[(curIdx + (Number(el.dataset.delta) || 1) + all.length) % all.length];
      ui.tvGroupId = next.groupId;
      ui.tvChannelId = next.id;
      renderStage({ keepScroll: true });
      startTvPlayback();
      break;
    }
    case 'settings-tab':
      ui.settingsTab = el.dataset.tab || 'general';
      renderStage({ keepScroll: true });
      break;
    case 'confirm-clear-history':
      store.clearAllHistory();
      ui.modal = null;
      renderModal();
      renderStage({ keepScroll: true });
      break;
    case 'pan-auth-expire':
      if (ui.modal) {
        ui.modal.qrExpired = true;
        ui.modal.notice = '原授权二维码已过期，请点击「刷新二维码」获取新码';
        renderModal();
      }
      break;
    case 'pan-auth-refresh':
      if (ui.modal) {
        ui.modal.qrExpired = false;
        ui.modal.qrSeed = (ui.modal.qrSeed || 1) + 1;
        ui.modal.notice = '已生成全新授权二维码（有效期 02:00）';
        renderModal();
      }
      break;
    case 'pan-auth-neterr':
      store.toast('网盘授权服务连接超时，请检查网络后重试', 'error');
      break;
    case 'sim-incoming-tv': {
      if (!store.state.cast.receiverEnabled) { store.setReceiverEnabled(true); renderSidebar(); renderTitlebar(); renderStatusBar(); }
      store.simulateIncomingCast({ senderName: '客厅 · Android 手机', title: 'CCTV-1 综合（手机投屏接管）', epLabel: '' });
      player.load({
        mode: 'tv',
        title: 'CCTV-1 综合（手机投屏接管）',
        subtitle: '手机投送',
        sourceLabel: '局域网投屏接收',
        lineName: 'IPv6 1080p50 · 手机投送',
        cover: '../shared/assets/media/tv-news.svg',
        streamSpec: { decodedRes: '1920×1080', qualityTier: '1080p50', bitrateMbps: 7.4, speedRangeKB: [950, 1400] },
        danmakuOn: false,
      });
      enterFullscreen();
      break;
    }
    case 'open-live-platform':
      ui.livePlatformId = el.dataset.platformId;
      ui.liveSelectedCatId = '';
      pushRoute('live-platform', {});
      break;
    case 'live-plat-switch':
      ui.livePlatformId = el.dataset.platformId;
      ui.liveSelectedCatId = '';
      renderStage({ keepScroll: true });
      break;
    case 'live-cat-pick':
      ui.liveSelectedCatId = el.dataset.catId || '';
      renderStage({ keepScroll: true });
      break;
    case 'live-pick-line':
      ui.liveLineId = el.dataset.lineId;
      ui.modal = null; ui.fullDrawer = null;
      renderModal();
      startLivePlayback();
      break;
    case 'live-refresh':
      startLivePlayback();
      store.toast('正在刷新直播流…');
      break;
    case 'tv-select-source': {
      const s = store.state.tvSources.find((x) => x.id === el.dataset.sourceId);
      if (s) { ui.tvSourceId = s.id; ui.tvGroupId = s.groups[0]?.id || ''; ui.tvFilterQuery = ''; renderStage({ keepScroll: true }); }
      break;
    }
    case 'tv-select-group':
      ui.tvGroupId = el.dataset.groupId;
      ui.tvFilterQuery = '';
      renderStage({ keepScroll: true });
      break;
    case 'tv-select-channel':
      ui.tvPlayingSourceId = el.dataset.sourceId;
      ui.tvGroupId = el.dataset.groupId;
      ui.tvChannelId = el.dataset.channelId;
      ui.fullDrawer = null;
      if (ui.fullOpen) renderFullscreen({ inPlace: true });
      else renderStage({ keepScroll: true });
      startTvPlayback();
      break;
    case 'tv-pick-line':
      ui.tvLineId = el.dataset.lineId;
      ui.modal = null; ui.fullDrawer = null;
      renderModal();
      startTvPlayback();
      break;
    case 'tv-retry':
      startTvPlayback();
      break;
    case 'tv-refresh-source':
      store.refreshTvSource(el.dataset.sourceId, { simulateFail: false }, () => { renderStage({ keepScroll: true }); renderStatusBar(); if (ui.modal) renderModal(); });
      if (ui.modal) renderModal();
      renderStage({ keepScroll: true });
      break;
    case 'tv-sim-fail':
      store.refreshTvSource(el.dataset.sourceId, { simulateFail: true }, () => { renderStage({ keepScroll: true }); if (ui.modal) renderModal(); });
      if (ui.modal) renderModal();
      renderStage({ keepScroll: true });
      break;
    case 'toggle-work-fav':
      store.toggleWorkFavorite(el.dataset.workId);
      renderStage({ keepScroll: true });
      document.querySelector(`[data-action="toggle-work-fav"][data-work-id="${el.dataset.workId}"]`)?.classList.add('d-heart-pop');
      break;
    case 'toggle-source-fav': {
      store.toggleSourceFavorite(el.dataset.entryId);
      renderStage({ keepScroll: true });
      requestAnimationFrame(() => {
        document.querySelector(`[data-action="toggle-source-fav"][data-entry-id="${CSS.escape(el.dataset.entryId)}"]`)?.classList.add('d-heart-pop');
      });
      break;
    }
    case 'remove-source-fav':
      store.toggleSourceFavorite(el.dataset.entryId);
      renderStage({ keepScroll: true });
      break;
    case 'lib-tab':
      ui.libraryTab = el.dataset.tab;
      renderStage({ keepScroll: true });
      break;
    case 'del-history':
      store.deleteHistoryItem(el.dataset.historyKey);
      renderStage({ keepScroll: true });
      break;
    case 'clear-all-history':
      store.clearAllHistory();
      renderStage({ keepScroll: true });
      break;
    case 'open-cast-picker':
      if (ui.fullOpen) exitFullscreen();
      ui.modal = { type: 'cast-picker', castMode: el.dataset.castMode || 'vod' };
      renderModal();
      break;
    case 'cast-start': {
      const mode = el.dataset.castMode || 'vod';
      const entry = ui.vodContext ? findSourceEntryById(ui.vodContext.entryId) : null;
      const line = entry?.lines.find((l) => l.id === ui.vodContext?.lineId);
      const epObj = line?.episodes.find((ep) => ep.ep === ui.vodContext?.ep);
      const payload = mode === 'vod'
        ? {
            siteId: entry?.siteId,
            siteName: entry?.siteName,
            entryId: entry?.entryId,
            workId: entry?.workId,
            sectionHint: entry?.sectionHint,
            title: player.state.title || entry?.cleanTitle || '潮汐之镜',
            ep: ui.vodContext?.ep || 1,
            epLabel: epObj?.label || player.state.subtitle || '第01集',
            lineId: line?.id,
            lineName: line?.name,
            positionSec: player.state.positionSec || 0,
            durationSec: player.state.durationSec || epObj?.durationSec || 2880,
            cover: player.state.cover || entry?.backdrop || entry?.cover || null,
            vodContext: ui.vodContext ? { ...ui.vodContext } : null,
          }
        : {
            title: player.state.title || '01 · CCTV-1 综合',
            sourceId: ui.tvPlayingSourceId,
            groupId: ui.tvGroupId,
            channelId: ui.tvChannelId,
          };
      store.startCastSession({ mode, deviceId: el.dataset.deviceId, payload });
      ui.modal = { type: 'cast-remote' };
      renderModal();
      break;
    }
    case 'cast-tv-step': {
      const src = store.state.tvSources.find((s) => s.id === ui.tvPlayingSourceId) || store.state.tvSources[0];
      const all = src ? flattenSourceChannels(src) : [];
      if (all.length) {
        const curIdx = Math.max(0, all.findIndex((c) => c.id === ui.tvChannelId));
        const next = all[(curIdx + (Number(el.dataset.delta) || 1) + all.length) % all.length];
        ui.tvGroupId = next.groupId;
        ui.tvChannelId = next.id;
        store.updateCastSession({ title: `${String(next.number).padStart(2, '0')} · ${next.name}`, channelId: next.id, groupId: next.groupId });
        renderModal();
      }
      break;
    }
    case 'cast-toggle-play': {
      const s = store.state.cast.activeSession;
      if (s) store.updateCastSession({ isPlaying: !s.isPlaying });
      renderModal();
      break;
    }
    case 'cast-seek': {
      const s = store.state.cast.activeSession;
      if (s) store.updateCastSession({ positionSec: Math.max(0, (s.positionSec || 0) + Number(el.dataset.delta)) });
      renderModal();
      break;
    }
    case 'cast-vol': {
      const s = store.state.cast.activeSession;
      if (s) store.updateCastSession({ volume: Math.min(100, (s.volume || 60) + Number(el.dataset.delta)) });
      store.toast('已调节远端音量');
      break;
    }
    case 'cast-return-local': {
      const saved = store.stopCastSession({ returnToLocal: true });
      ui.modal = null;
      renderModal();
      if (saved?.mode === 'vod') {
        const ctx = saved.vodContext || (saved.entryId ? { entryId: saved.entryId, lineId: saved.lineId, ep: saved.ep || 1 } : null);
        const pos = saved.reportsProgress ? (saved.positionSec || 0) : (saved.lastConfirmedPosSec || 0);
        if (ctx) startVod({ ...ctx, startPosSec: pos });
      } else if (saved?.mode === 'tv') {
        if (saved.sourceId) ui.tvPlayingSourceId = saved.sourceId;
        if (saved.groupId) ui.tvGroupId = saved.groupId;
        if (saved.channelId) ui.tvChannelId = saved.channelId;
        switchTab('tv');
      }
      break;
    }
    case 'cast-stop':
      store.stopCastSession({ returnToLocal: false });
      ui.modal = null;
      renderModal();
      break;
    case 'toggle-receiver': {
      const nextVal = !store.state.cast.receiverEnabled;
      store.setReceiverEnabled(nextVal);
      renderSidebar();
      renderTitlebar();
      renderStatusBar();
      document.querySelectorAll('#d-stage [data-action="toggle-receiver"] .d-switch').forEach((sw) => {
        sw.classList.toggle('is-on', nextVal);
      });
      break;
    }
    case 'sim-incoming-cast': {
      if (!store.state.cast.receiverEnabled) {
        store.setReceiverEnabled(true);
        renderSidebar();
        renderTitlebar();
        renderStatusBar();
      }
      store.simulateIncomingCast({
        senderName: '客厅 · Android 手机',
        title: '潮汐之镜',
        epLabel: '第04集（手机投屏接管）',
        positionSec: 1248,
        durationSec: 2880,
      });
      player.load({
        mode: 'vod',
        title: '潮汐之镜',
        subtitle: '第04集（手机投屏接管）',
        sourceLabel: '局域网投屏接收',
        lineName: '4K HDR 原画 · 手机投送',
        cover: DRAMA_ITEMS[0].backdrop,
        durationSec: 2880,
        startPosSec: 1248,
        streamSpec: {
          decodedRes: '3840×2160',
          qualityTier: '4K HDR',
          hwDecode: 'D3D11 硬解',
          bitrateMbps: 14.2,
          speedRangeKB: [2400, 4600],
        },
      });
      enterFullscreen();
      break;
    }
    case 'stop-incoming-cast':
      store.stopIncomingCast();
      player.stop();
      exitFullscreen();
      break;
    case 'open-pan-auth':
      ui.modal = { type: 'pan-auth', panId: el.dataset.panId, qrSeed: 1, qrExpired: false };
      renderModal();
      break;
    case 'pan-auth-confirm':
      store.setPanCreds(el.dataset.panId, { status: 'valid', accountLabel: '桌面演示账号已授权', method: '扫码登录' });
      ui.modal = null;
      renderModal();
      if (ui.pendingAuthCont) {
        const next = ui.pendingAuthCont;
        ui.pendingAuthCont = null;
        if (next.wholeSeason) {
          if (ui.route === 'search') {
            ui.searchSelectedEntryId = next.entryId;
            ui.searchSelectedLineId = next.lineId;
            renderStage({ keepScroll: true });
          } else {
            ui.modal = { type: 'vod-picker', entryId: next.entryId, lineId: next.lineId };
            renderModal();
            if (ui.route === 'vod-watch') renderStage({ keepScroll: true });
          }
        } else {
          startVod(next);
        }
      } else {
        renderStage({ keepScroll: true });
      }
      break;
    case 'pan-clear':
      store.clearPanCreds(el.dataset.panId);
      renderStage({ keepScroll: true });
      break;
    case 'pan-clean-temp':
      store.cleanupPanTemp(el.dataset.panId);
      renderStage({ keepScroll: true });
      break;
    case 'play-local-file':
      ui.modal = null;
      renderModal();
      ui.vodContext = null;
      pushRoute('vod-watch', {});
      player.load(
        {
          mode: 'vod',
          title: el.dataset.title,
          subtitle: '本地原盘直读',
          sourceLabel: '本地视频文件',
          lineName: '直读零转码',
          cover: DRAMA_ITEMS[0].backdrop,
          durationSec: Number(el.dataset.dur) || 2400,
          startPosSec: 0,
          isLocalFile: true,
          streamSpec: {
            decodedRes: el.dataset.res || '3840×2160',
            qualityTier: '本地原盘',
            hwDecode: 'D3D11 硬解',
            bitrateMbps: 22.4,
          },
        },
        {
          onFirstFrame: () => {
            if (ui.fullOpen) renderFullscreen({ inPlace: true });
            else if (ui.route === 'vod-watch') renderStage({ keepScroll: true });
          },
        }
      );
      break;
    case 'toggle-theme':
      store.toggleTheme();
      renderSidebar();
      renderStatusBar();
      syncSettingsThemeDom();
      break;
    case 'set-theme':
      store.setTheme(el.dataset.val);
      renderSidebar();
      renderStatusBar();
      syncSettingsThemeDom();
      break;
    case 'toggle-reduced-motion': {
      const nextVal = !store.state.reducedMotion;
      store.setReducedMotion(nextVal);
      const sw = el.querySelector('.d-switch');
      if (sw) sw.classList.toggle('is-on', nextVal);
      else renderStage({ keepScroll: true });
      break;
    }
    case 'toggle-auto-next': {
      const nextVal = !store.state.autoNextEpisode;
      store.setAutoNextEpisode(nextVal);
      const sw = el.querySelector('.d-switch');
      if (sw) {
        sw.classList.toggle('is-on', nextVal);
      } else {
        el.classList.toggle('is-selected', nextVal);
        el.textContent = `连播:${nextVal ? '开' : '关'}`;
      }
      break;
    }
    case 'toggle-stats-always': {
      const nextVal = !store.state.statsAlwaysOn;
      store.setStatsAlwaysOn(nextVal);
      const sw = el.querySelector('.d-switch');
      if (sw) sw.classList.toggle('is-on', nextVal);
      else renderStage({ keepScroll: true });
      break;
    }
    case 'save-tmdb-demo':
      store.updateTmdbConfig({ apiKey: 'demo_tmdb_key_irisoptic_v2' });
      store.toast('已载入 TMDB 演示 Key', 'success');
      renderStatusBar();
      renderStage({ keepScroll: true });
      break;
    case 'preset-fresh':
      store.resetPreset('fresh');
      renderSidebar(); renderTitlebar(); renderStage(); renderStatusBar();
      break;
    case 'preset-demo':
      store.resetPreset('demo');
      renderSidebar(); renderTitlebar(); renderStage(); renderStatusBar();
      break;
    case 'open-modal':
      ui.modal = { type: el.dataset.modal };
      renderModal();
      break;
    case 'close-modal':
      ui.modal = null;
      renderModal();
      break;
    case 'toast-undo': {
      const t = (store.state.toasts || []).find((x) => String(x.id) === el.dataset.toastId);
      if (t?.undoAction?.run) t.undoAction.run();
      else if (typeof t?.undoAction === 'function') t.undoAction();
      store.dismissToast(el.dataset.toastId);
      renderStage({ keepScroll: true });
      break;
    }
  }
});

document.addEventListener('submit', (e) => {
  const form = e.target.closest('[data-form-action]');
  if (!form) return;
  e.preventDefault();
  const act = form.dataset.formAction;

  if (act === 'omni-search') {
    const val = document.getElementById('d-omni-input')?.value || '';
    document.getElementById('d-omni-input')?.blur();
    runSearch(val);
  } else if (act === 'send-live-chat') {
    const inp = document.getElementById('d-chat-input');
    const txt = (inp?.value || '').trim();
    if (!txt) return;
    ui.liveChatMessages.push({ badge: '我', user: '本机桌面', text: txt });
    if (ui.liveChatMessages.length > 40) ui.liveChatMessages.shift();
    inp.value = '';
    const feed = document.getElementById('d-live-chat-feed');
    if (feed) {
      const row = document.createElement('div');
      row.className = 'd-chat-msg';
      row.innerHTML = `<span class="d-chat-badge">我</span><strong style="opacity:0.76;margin-right:6px">本机桌面:</strong><span>${esc(txt)}</span>`;
      feed.appendChild(row);
      feed.scrollTop = feed.scrollHeight;
    }
  } else if (act === 'save-tmdb') {
    const fd = new FormData(form);
    store.updateTmdbConfig({
      apiKey: fd.get('apiKey'),
      apiBase: fd.get('apiBase'),
      imageBase: fd.get('imageBase'),
      defaultRegion: fd.get('defaultRegion') || store.state.tmdb.defaultRegion,
    });
    store.toast('已保存 TMDB 资料源配置', 'success');
    ui.modal = null; renderModal(); renderStatusBar(); renderStage({ keepScroll: true });
  } else if (act === 'save-bgm') {
    const fd = new FormData(form);
    store.updateBangumiConfig({ accelBase: fd.get('accelBase') });
    store.toast('已保存 Bangumi 加速镜像地址', 'success');
    ui.modal = null; renderModal(); renderStage({ keepScroll: true });
  } else if (act === 'save-pack') {
    const fd = new FormData(form);
    const res = store.installSourcePack(fd.get('url'));
    if (res.ok) {
      store.toast('已安装点播源包并自动续搜', 'success');
      ui.modal = null; renderModal(); renderStatusBar();
      if (ui.route === 'search' && ui.searchQuery) runSearch(ui.searchQuery);
      else renderStage({ keepScroll: true });
    } else {
      store.toast(res.error || '源包地址校验失败，请检查地址', 'error');
    }
  } else if (act === 'add-tv-source') {
    const fd = new FormData(form);
    const name = String(fd.get('name') || '').trim();
    const url = String(fd.get('url') || '').trim();
    const res = store.addTvSource({ name, url });
    if (res.ok) {
      store.toast(`已添加电视订阅源：${res.source.name}`, 'success');
      if (ui.modal) renderModal();
      renderStatusBar();
      renderStage({ keepScroll: true });
    } else {
      store.toast(res.error || '请输入有效的 HTTP/HTTPS 订阅地址', 'error');
    }
  }
});

store.subscribe(() => {
  renderToasts();
  renderCastDock();
  if (ui.modal?.type === 'cast-remote') renderModal();
});

// ==================== BOOT ====================
renderSidebar();
renderTitlebar();
renderStage();
renderStatusBar();
renderCastDock();
renderToasts();
if (document.fonts?.ready) document.fonts.ready.then(() => updateSidebarIndicator(true));
setTimeout(() => updateSidebarIndicator(true), 120);
