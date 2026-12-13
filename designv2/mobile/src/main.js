/**
 * Irisoptic Mobile & Tablet — Native Touch Controller
 * Coordinates:
 *  - Phone Portrait (Bottom Floating Liquid Glass Tab Island + Detached Search Orb)
 *  - Phone Landscape (Immersive Fullscreen Touch Player + Right Glass Sheets)
 *  - Tablet Wide (Left Liquid Glass Nav Rail + 2-Pane Split Reading/Watching)
 *  - Authentic Touch Video Gestures (Long-Press 2x release restore, L-Brightness, R-Volume, H-Scrub)
 *  - Complete Cast Sender + Persistent Mini Floating Remote + State-Preserving Orientation Switch
 */

import { IrisStore } from '../../shared/core/store.js';
import { PlaybackSession } from '../../shared/core/player_engine.js';
import { initLiquidGlassFilters } from '../../shared/core/liquid_glass.js';
import { MultiSiteSearchController, searchTmdb, searchBangumi } from '../../shared/core/search_engine.js';
import { icon, brandIconSrc, formatTime } from '../../shared/core/icons.js';
import { DRAMA_ITEMS, ANIME_ITEMS, TODAY_WEEKDAY, findWorkById } from '../../shared/data/catalog.js';
import { findSourceEntryById } from '../../shared/data/sources.js';
import { LIVE_ROOMS, findLiveRoomById, flattenSourceChannels } from '../../shared/data/live_tv.js';
import {
  renderDramaMobile,
  renderDiscoverMobile,
  renderAnimeMobile,
  renderAnimeDiscoverMobile,
  renderWorkDetailMobile,
  renderPersonMobile,
  renderLiveMobile,
  renderLiveRoomMobile,
  renderLivePlatformMobile,
  renderTvMobile,
  renderSearchMobile,
  renderLibraryMobile,
  renderSettingsMobile,
  renderPanManagerMobile,
  formatTelemetry,
  esc,
} from './views_mobile.js';
import {
  renderVodWatchMobile,
  renderFullscreenTouchPlayer,
  renderCastMiniBar,
  renderMobileSheet,
} from './player_cast_mobile.js';

const store = new IrisStore('mobile');
initLiquidGlassFilters();
const searchCtrl = new MultiSiteSearchController();

let activeAmbient = 0;
let lastBackdrop = '';
let backdropTimer = null;
let liveChatTimer = null;
let gestureHudTimer = null;
let sheetCloseTimer = null;
let fullCloseTimer = null;

const LIVE_CHAT_SEED = [
  { badge: '房管', user: '星澜观测站', text: '手机竖屏一边看比赛一边刷弹幕太顺手了' },
  { badge: 'Lv.18', user: '夜航船长', text: '666666 这波残局太顶了' },
  { badge: '粉丝牌', user: '光圈旅人', text: '横屏过去进度一点没断，直接丝滑全屏' },
  { badge: 'VIP', user: '黑胶电台', text: '蓝光 8M 码率好稳，画质绝了' },
];

const ui = {
  form: 'phone', // 'phone' | 'landscape' | 'tablet' | 'fluid'
  route: 'drama',
  section: 'drama',
  routeStack: [],
  routeParams: {},
  discover: { mediaType: 'tv', genre: 'all', originRegion: 'all', year: '全部年份', sort: 'popularity.desc' },
  animeDiscover: { season: '全部季度', tag: '全部题材', sort: 'rank.asc' },
  animeWeekday: TODAY_WEEKDAY,
  animeCalMode: 'day',
  liveRoomId: LIVE_ROOMS[0].id,
  liveLineId: LIVE_ROOMS[0].cdnLines[0].id,
  livePlatformId: 'douyu',
  liveSelectedCatId: '',
  liveSubTab: 'chat',
  liveChatMessages: [...LIVE_CHAT_SEED],
  tvSourceId: store.state.lastSuccessTv?.sourceId || store.state.tvSources[0]?.id || '',
  tvPlayingSourceId: store.state.lastSuccessTv?.sourceId || store.state.tvSources[0]?.id || '',
  tvGroupId: store.state.lastSuccessTv?.groupId || store.state.tvSources[0]?.groups?.[0]?.id || '',
  tvChannelId: store.state.lastSuccessTv?.channelId || store.state.tvSources[0]?.groups?.[0]?.channels?.[0]?.id || '',
  tvLineId: store.state.lastSuccessTv?.lineId || '',
  vodContext: null,
  epChunkIdx: null,
  epReverse: false,
  fullPlayerOpen: false,
  inlineOsdHidden: false,
  fullOsdHidden: false,
  touchLocked: false,
  searchQuery: '',
  searchState: null,
  searchMetaTmdb: [],
  searchMetaBgm: [],
  searchSiteFilter: '',
  libraryTab: 'works',
  sheet: null,
  pendingAuthCont: null,
  simImeOpen: false,
};

const player = new PlaybackSession((pState) => {
  patchLiveDom(pState);
});

const app = { store, player, ui };

// ==================== AMBIENT & FORM-FACTOR SYNC ====================
function setAmbient(url) {
  if (!url || url === lastBackdrop) return;
  clearTimeout(backdropTimer);
  backdropTimer = setTimeout(() => {
    lastBackdrop = url;
    const a = document.getElementById('m-ambient-a');
    const b = document.getElementById('m-ambient-b');
    if (!a || !b) return;
    const next = activeAmbient === 0 ? b : a;
    const prev = activeAmbient === 0 ? a : b;
    next.style.backgroundImage = `url("${url}")`;
    next.classList.add('is-active');
    prev.classList.remove('is-active');
    activeAmbient = activeAmbient === 0 ? 1 : 0;
  }, 60);
}

function resolveEffectiveForm() {
  if (ui.form === 'fluid') {
    return window.innerWidth >= 880 ? 'tablet' : window.innerWidth > window.innerHeight ? 'landscape' : 'phone';
  }
  return ui.form;
}

function syncFormShell() {
  const host = document.getElementById('m-device-host');
  const eff = resolveEffectiveForm();
  document.documentElement.setAttribute('data-form', eff);
  document.documentElement.setAttribute('data-section', ui.section);
  if (host) {
    host.className = `m-device-host is-${ui.form}`;
  }
  document.querySelectorAll('.m-pt-btn[data-form-mode]').forEach((b) => {
    b.classList.toggle('is-active', b.dataset.formMode === ui.form);
  });
  const themeBtn = document.getElementById('m-pt-theme');
  if (themeBtn) themeBtn.textContent = store.state.theme === 'dark' ? '深色' : '浅色';
  const ptLogo = document.getElementById('m-pt-logo');
  if (ptLogo) ptLogo.src = brandIconSrc(store.state.theme, 'transparent');
}

// ==================== CHROME RENDERERS ====================
function renderTopBar() {
  const el = document.getElementById('m-topbar');
  if (!el) return;
  const primaryTitles = { drama: '追剧', anime: '追番', live: '直播', tv: '电视' };
  const subTitles = {
    discover: '分类筛选',
    'anime-discover': '番剧筛选',
    work: '作品档案',
    person: '人物档案',
    'live-room': findLiveRoomById(ui.liveRoomId)?.host || '直播间',
    'live-platform': '平台与分区目录',
    'vod-watch': player.state.title || '正在播放',
    search: '搜索片源',
    library: '收藏与历史',
    settings: '设置',
    'pan-manager': '九大网盘管理',
  };
  const isPrimary = ui.route in primaryTitles;
  const hideBar = ['vod-watch', 'live-room'].includes(ui.route) && resolveEffectiveForm() !== 'tablet';
  el.style.display = hideBar ? 'none' : 'flex';
  if (hideBar) return;

  el.innerHTML = `
    <div class="m-top-left">
      ${isPrimary
        ? `<img class="m-top-logo" src="${brandIconSrc(store.state.theme, 'transparent')}" alt="Irisoptic" />`
        : `<button class="m-icon-orb" data-action="go-back" aria-label="返回">${icon('back', 18)}</button>`}
      <h1 class="m-top-title">${esc(primaryTitles[ui.route] || subTitles[ui.route] || 'Irisoptic')}</h1>
    </div>
    <div class="m-top-actions">
      ${resolveEffectiveForm() !== 'tablet' ? `
        <button class="m-icon-orb ${ui.route === 'library' ? 'is-active' : ''}" data-action="open-route" data-route="library" title="收藏与历史">${icon('bookmark', 17)}</button>
        <button class="m-icon-orb ${ui.route === 'settings' ? 'is-active' : ''}" data-action="open-route" data-route="settings" title="设置">${icon('settings', 17)}</button>
      ` : `
        <button class="m-tablet-search-pill" data-action="open-route" data-route="search">${icon('search', 14)}<span>搜电影、番剧或全站片源…</span></button>
        <button class="m-icon-orb" data-action="open-sheet" data-sheet="local-file" title="播放本机视频">${icon('folder', 17)}</button>
        <button class="m-icon-orb" data-action="toggle-theme" title="切换深浅主题">${icon(store.state.theme === 'dark' ? 'sun' : 'moon', 17)}</button>
      `}
    </div>
  `;
}

function renderTabletRail() {
  const el = document.getElementById('m-tablet-rail');
  if (!el) return;
  const tabs = [
    { id: 'drama', label: '追剧', ic: 'drama' },
    { id: 'anime', label: '追番', ic: 'anime' },
    { id: 'live', label: '直播', ic: 'live' },
    { id: 'tv', label: '电视', ic: 'tv' },
    { id: 'search', label: '搜索', ic: 'search' },
    { id: 'library', label: '收藏', ic: 'bookmark' },
  ];
  // Build rail ONCE so CSS transitions & active feedback are NEVER destroyed by innerHTML!
  if (!el.dataset.mounted) {
    el.dataset.mounted = '1';
    el.innerHTML = `
      <img class="m-rail-logo" id="m-rail-logo" src="${brandIconSrc(store.state.theme, 'transparent')}" alt="Irisoptic" />
      <div class="m-rail-nav">
        ${tabs.map((t) => `
          <button class="m-rail-btn" data-action="nav-tab" data-route="${t.id}">
            ${icon(t.ic, 20)}
            <span>${t.label}</span>
          </button>
        `).join('')}
      </div>
      <button class="m-rail-btn" data-action="open-route" data-route="settings">
        ${icon('settings', 20)}
        <span>设置</span>
      </button>
    `;
  }
  const logo = document.getElementById('m-rail-logo');
  if (logo) logo.src = brandIconSrc(store.state.theme, 'transparent');
  const isUtil = ['search', 'library', 'settings', 'pan-manager'].includes(ui.route);
  el.querySelectorAll('.m-rail-btn').forEach((btn) => {
    const r = btn.dataset.route;
    const on = r === 'settings'
      ? ['settings', 'pan-manager'].includes(ui.route)
      : ui.route === r || (!isUtil && r === ui.section);
    btn.classList.toggle('is-active', on);
  });
}

function renderBottomDock() {
  const el = document.getElementById('m-bottom-dock');
  if (!el) return;
  const hideDock = ['vod-watch', 'live-room'].includes(ui.route) || ui.fullPlayerOpen || ui.simImeOpen;
  el.classList.toggle('is-hidden', hideDock);
  const tabs = [
    { id: 'drama', label: '追剧', ic: 'drama' },
    { id: 'anime', label: '追番', ic: 'anime' },
    { id: 'live', label: '直播', ic: 'live' },
    { id: 'tv', label: '电视', ic: 'tv' },
  ];
  // Build bottom Liquid Glass dock ONCE so the sliding glass pill ACTUALLY glides smoothly!
  if (!el.dataset.mounted) {
    el.dataset.mounted = '1';
    el.innerHTML = `
      <div class="m-tab-capsule lg-glass lg-frosted-nav">
        <div class="m-tab-slider" id="m-tab-slider"></div>
        ${tabs.map((t) => `
          <button class="m-tab-btn" data-action="nav-tab" data-route="${t.id}">
            ${icon(t.ic, 19)}
            <span>${t.label}</span>
          </button>
        `).join('')}
      </div>
      <button class="m-search-orb lg-orb lg-frosted-nav" id="m-search-orb-btn" data-action="open-route" data-route="search" aria-label="搜索片源">
        ${icon('search', 22)}
      </button>
    `;
  }
  const isUtil = ['search', 'library', 'settings', 'pan-manager'].includes(ui.route);
  const activeIdx = isUtil ? -1 : tabs.findIndex((t) => ui.route === t.id || ui.section === t.id);
  const slider = document.getElementById('m-tab-slider');
  if (slider) {
    slider.classList.toggle('is-hidden', activeIdx < 0);
    if (activeIdx >= 0) slider.style.transform = `translateX(${activeIdx * 100}%)`;
  }
  el.querySelectorAll('.m-tab-btn').forEach((btn, i) => {
    btn.classList.toggle('is-active', i === activeIdx);
  });
  const orb = document.getElementById('m-search-orb-btn');
  if (orb) orb.classList.toggle('is-active', ui.route === 'search');
}

function renderCastMini() {
  const wrap = document.getElementById('m-cast-mini');
  const stage = document.getElementById('m-stage');
  if (!wrap) return;
  const active = Boolean(store.state.cast.activeSession) && !ui.fullPlayerOpen && ui.sheet?.type !== 'cast-remote';
  wrap.classList.toggle('is-open', active);
  wrap.setAttribute('aria-hidden', active ? 'false' : 'true');
  wrap.innerHTML = active ? renderCastMiniBar(app) : '';
  if (stage) stage.classList.toggle('has-cast-mini', active && resolveEffectiveForm() === 'phone');
}

function renderSimIme() {
  const el = document.getElementById('m-sim-ime');
  const btn = document.getElementById('m-pt-ime');
  if (!el) return;
  el.classList.toggle('is-open', ui.simImeOpen);
  el.setAttribute('aria-hidden', ui.simImeOpen ? 'false' : 'true');
  if (btn) btn.classList.toggle('is-active', ui.simImeOpen);
  if (!ui.simImeOpen) { el.innerHTML = ''; return; }
  const rows = [
    ['Q', 'W', 'E', 'R', 'T', 'Y', 'U', 'I', 'O', 'P'],
    ['A', 'S', 'D', 'F', 'G', 'H', 'J', 'K', 'L'],
    ['潮汐', '星穹', 'Frieren', '⌫', '收起'],
  ];
  el.innerHTML = rows.map((r) => `
    <div class="m-ime-row">
      ${r.map((k) => `<button type="button" class="m-ime-key" style="${k.length > 1 ? 'max-width:74px;font-size:12px' : ''}" data-ime-key="${esc(k)}">${esc(k)}</button>`).join('')}
    </div>
  `).join('');
}

// ==================== ZERO-FLICKER STAGE & PLAYER RENDERERS ====================
function renderStage({ keepScroll = false, anim = 'none' } = {}) {
  syncFormShell();
  renderTopBar();
  renderTabletRail();
  renderBottomDock();
  renderCastMini();

  const stage = document.getElementById('m-stage');
  if (!stage) return;

  const prevScroll = keepScroll ? stage.scrollTop : 0;
  const prevCanvas = !ui.fullPlayerOpen && ['vod-watch', 'live-room', 'tv'].includes(ui.route) ? document.getElementById('m-inline-canvas') : null;
  const fullBleed = ['vod-watch', 'live-room', 'tv'].includes(ui.route) && resolveEffectiveForm() !== 'tablet';
  stage.classList.toggle('is-no-pad', fullBleed);
  stage.classList.remove('is-anim-push', 'is-anim-pop', 'is-anim-tab', 'is-in-place-update');
  if (anim !== 'none') {
    void stage.offsetWidth;
    stage.classList.add(anim === 'push' ? 'is-anim-push' : anim === 'pop' ? 'is-anim-pop' : 'is-anim-tab');
  } else {
    stage.classList.add('is-in-place-update');
  }

  let html = '';
  if (ui.route === 'drama') html = renderDramaMobile(app);
  else if (ui.route === 'discover') html = renderDiscoverMobile(app);
  else if (ui.route === 'anime') html = renderAnimeMobile(app);
  else if (ui.route === 'anime-discover') html = renderAnimeDiscoverMobile(app);
  else if (ui.route === 'work') html = renderWorkDetailMobile(app, ui.routeParams.workId);
  else if (ui.route === 'person') html = renderPersonMobile(app, ui.routeParams.personId);
  else if (ui.route === 'live') html = renderLiveMobile(app);
  else if (ui.route === 'live-room') html = renderLiveRoomMobile(app);
  else if (ui.route === 'live-platform') html = renderLivePlatformMobile(app);
  else if (ui.route === 'tv') html = renderTvMobile(app);
  else if (ui.route === 'vod-watch') html = renderVodWatchMobile(app);
  else if (ui.route === 'search') html = renderSearchMobile(app);
  else if (ui.route === 'library') html = renderLibraryMobile(app);
  else if (ui.route === 'settings') html = renderSettingsMobile(app);
  else if (ui.route === 'pan-manager') html = renderPanManagerMobile(app);

  stage.innerHTML = html;
  if (keepScroll) stage.scrollTop = prevScroll;

  if (!ui.fullPlayerOpen && ['vod-watch', 'live-room', 'tv'].includes(ui.route)) {
    player.setOsdVisible(!ui.inlineOsdHidden);
    const freshCanvas = document.getElementById('m-inline-canvas');
    if (freshCanvas) {
      if (prevCanvas) {
        freshCanvas.replaceWith(prevCanvas);
        player.attachCanvas(prevCanvas);
      } else {
        player.attachCanvas(freshCanvas);
      }
    }
    bindTouchGestures(document.getElementById('m-gesture-stage'));
  }

  // Update ambient artwork cleanly
  const bgUrl = ui.route === 'anime' ? ANIME_ITEMS[0].backdrop : ['live', 'live-room'].includes(ui.route) ? findLiveRoomById(ui.liveRoomId)?.cover : DRAMA_ITEMS[ui.dramaHeroIdx || 0]?.backdrop;
  setAmbient(bgUrl);
}

function renderFullPlayer({ inPlace = false } = {}) {
  const layer = document.getElementById('m-full-player');
  if (!layer) return;
  clearTimeout(fullCloseTimer);
  if (!ui.fullPlayerOpen) {
    layer.classList.remove('is-open');
    layer.setAttribute('aria-hidden', 'true');
    fullCloseTimer = setTimeout(() => { if (!ui.fullPlayerOpen) layer.innerHTML = ''; }, 280);
    renderBottomDock();
    renderCastMini();
    return;
  }
  const prevCanvas = inPlace ? document.getElementById('m-full-canvas') : null;
  player.setOsdVisible(!ui.fullOsdHidden);
  layer.innerHTML = renderFullscreenTouchPlayer(app);
  const freshCanvas = document.getElementById('m-full-canvas');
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
  bindTouchGestures(document.getElementById('m-full-gesture-stage'));
  renderBottomDock();
  renderCastMini();
}

function renderSheet() {
  const layer = document.getElementById('m-sheet-layer');
  if (!layer) return;
  clearTimeout(sheetCloseTimer);
  if (!ui.sheet) {
    layer.classList.remove('is-open', 'is-in-place-update');
    layer.setAttribute('aria-hidden', 'true');
    renderSheet._lastType = null;
    sheetCloseTimer = setTimeout(() => { if (!ui.sheet) layer.innerHTML = ''; }, 280);
    renderCastMini();
    return;
  }
  const same = renderSheet._lastType === ui.sheet.type;
  renderSheet._lastType = ui.sheet.type;
  layer.classList.toggle('is-in-place-update', same);
  layer.innerHTML = renderMobileSheet(app);
  if (!same) void layer.offsetWidth;
  layer.classList.add('is-open');
  layer.setAttribute('aria-hidden', 'false');
  renderCastMini();
}

function renderToasts() {
  const el = document.getElementById('m-toast-layer');
  if (!el) return;
  el.innerHTML = store.state.toasts
    .map((t) => `<div class="m-toast lg-glass"><span>${esc(t.message)}</span>${t.undoAction ? `<button class="m-btn is-sm is-accent" style="height:26px;padding:0 10px" data-action="toast-undo" data-toast-id="${t.id}">撤销</button>` : ''}</div>`)
    .join('');
}

function patchLiveDom(pState) {
  const tel = formatTelemetry(pState);
  const t1 = document.getElementById('m-inline-telemetry');
  if (t1) t1.textContent = tel;
  const t2 = document.getElementById('m-full-telemetry');
  if (t2) t2.textContent = tel;

  if (pState.mode === 'vod' && pState.durationSec > 0) {
    const pct = Math.min(100, (pState.positionSec / pState.durationSec) * 100);
    const timeStr = `${formatTime(pState.positionSec)} / ${formatTime(pState.durationSec)}`;
    const vt = document.getElementById('m-vod-time');
    if (vt) vt.textContent = timeStr;
    const ft = document.getElementById('m-full-time');
    if (ft) ft.textContent = timeStr;
    const vf = document.getElementById('m-vod-fill');
    if (vf) vf.style.width = `${pct}%`;
    const vd = document.getElementById('m-vod-dot');
    if (vd) vd.style.left = `${pct}%`;
    const ff = document.getElementById('m-full-fill');
    if (ff) ff.style.width = `${pct}%`;
    const fd = document.getElementById('m-full-dot');
    if (fd) fd.style.left = `${pct}%`;
  }

  if (patchLiveDom._lastPhase !== pState.phase) {
    patchLiveDom._lastPhase = pState.phase;
    if (ui.fullPlayerOpen) renderFullPlayer({ inPlace: true });
    else if (['vod-watch', 'live-room', 'tv'].includes(ui.route)) renderStage({ keepScroll: true });
  }
}

// ==================== AUTHENTIC MOBILE TOUCH GESTURE ENGINE ====================
function showGestureHud(text) {
  const hud = document.getElementById('m-gesture-hud');
  if (!hud) return;
  hud.style.display = 'inline-flex';
  hud.textContent = text;
  clearTimeout(gestureHudTimer);
  gestureHudTimer = setTimeout(() => {
    const h = document.getElementById('m-gesture-hud');
    if (h) h.style.display = 'none';
  }, 900);
}

function bindTouchGestures(stageEl) {
  if (!stageEl || stageEl._gesturesBound) return;
  stageEl._gesturesBound = true;

  let start = null;
  let longPressTimer = null;
  let longPressActive = false;
  let prevRate = 1;

  const endLongPress = () => {
    clearTimeout(longPressTimer);
    if (longPressActive) {
      longPressActive = false;
      player.setSpeed(prevRate);
      const sp = document.getElementById('m-speed-hud');
      if (sp) sp.style.display = 'none';
      showGestureHud(`已恢复 ${prevRate}× 播放`);
    }
  };

  stageEl.addEventListener('pointerdown', (e) => {
    if (e.target.closest('button') || e.target.closest('.m-scrub-bar')) return;
    if (ui.fullPlayerOpen && ui.touchLocked) return;
    const rect = stageEl.getBoundingClientRect();
    start = { x: e.clientX, y: e.clientY, rect, mode: null, basePos: player.state.positionSec, baseVol: player.state.volume, baseBri: player.state.brightness };
    if (player.state.mode === 'vod' && player.state.phase === 'playing') {
      longPressTimer = setTimeout(() => {
        if (!start || start.mode) return;
        longPressActive = true;
        prevRate = player.state.speedRate;
        player.setSpeed(2.0);
        const sp = document.getElementById('m-speed-hud');
        if (sp) sp.style.display = 'inline-flex';
      }, 360);
    }
  });

  stageEl.addEventListener('pointermove', (e) => {
    if (!start || longPressActive) return;
    const dx = e.clientX - start.x;
    const dy = e.clientY - start.y;
    if (!start.mode) {
      if (Math.hypot(dx, dy) < 12) return;
      clearTimeout(longPressTimer);
      if (Math.abs(dx) > Math.abs(dy) && player.state.mode === 'vod') start.mode = 'seek';
      else start.mode = start.x - start.rect.left < start.rect.width / 2 ? 'bri' : 'vol';
    }
    if (start.mode === 'seek') {
      const target = Math.max(0, Math.min(player.state.durationSec, start.basePos + (dx / start.rect.width) * 180));
      if (player.seek(target)) {
        showGestureHud(`进度 ${formatTime(target)} / ${formatTime(player.state.durationSec)}`);
      } else {
        showGestureHud('当前线路不支持拖动进度');
      }
    } else if (start.mode === 'bri') {
      const b = Math.round(Math.max(25, Math.min(130, start.baseBri - dy * 0.45)));
      player.setBrightness(b);
      showGestureHud(`屏幕亮度 ${b}%`);
    } else if (start.mode === 'vol') {
      const v = Math.round(Math.max(0, Math.min(100, start.baseVol - dy * 0.45)));
      player.setVolume(v);
      showGestureHud(`音量 ${v}%`);
    }
  });

  const finish = (e) => {
    const wasLong = longPressActive;
    endLongPress();
    if (!start) return;
    const moved = Boolean(start.mode);
    start = null;
    if (!wasLong && !moved && !e.target.closest('button') && !e.target.closest('.m-scrub-bar')) {
      if (ui.fullPlayerOpen) {
        ui.fullOsdHidden = !ui.fullOsdHidden;
        player.setOsdVisible(!ui.fullOsdHidden);
        const osd = document.querySelector('#m-full-player .m-full-osd');
        if (osd) osd.classList.toggle('is-hidden', ui.fullOsdHidden);
        else renderFullPlayer({ inPlace: true });
      } else {
        ui.inlineOsdHidden = !ui.inlineOsdHidden;
        player.setOsdVisible(!ui.inlineOsdHidden);
        const osd = document.querySelector('#m-gesture-stage .m-vid-overlay');
        if (osd) osd.classList.toggle('is-hidden', ui.inlineOsdHidden);
        else renderStage({ keepScroll: true });
      }
    }
  };

  stageEl.addEventListener('pointerup', finish);
  stageEl.addEventListener('pointercancel', finish);
}

// ==================== PLAYBACK & ROUTE LOGIC ====================
function navigateTo(route, params = {}, { push = true } = {}) {
  if (push && (ui.route !== route || JSON.stringify(ui.routeParams) !== JSON.stringify(params))) {
    const st = document.getElementById('m-stage');
    ui.routeStack.push({ route: ui.route, section: ui.section, params: { ...ui.routeParams }, scrollTop: st ? st.scrollTop : 0 });
  }
  ui.route = route;
  ui.routeParams = params;
  if (['drama', 'anime', 'live', 'tv'].includes(route)) {
    ui.section = route;
    ui.routeStack = [];
  }
  if (!['live-room', 'tv', 'vod-watch'].includes(route) && !ui.fullPlayerOpen) {
    player.stop();
    stopLiveChat();
  }
  renderStage({ anim: ['drama', 'anime', 'live', 'tv'].includes(route) ? 'tab' : 'push' });
  if (route === 'live-room') {
    startLive(ui.liveRoomId, ui.liveLineId);
    startLiveChat();
  } else if (route === 'tv' && store.state.tvSources.length) {
    startTv(ui.tvSourceId, ui.tvGroupId, ui.tvChannelId);
  }
}

function goBack() {
  if (ui.sheet) {
    ui.sheet = null;
    renderSheet();
    return;
  }
  if (ui.fullPlayerOpen) {
    exitFullPlayer();
    return;
  }
  if (ui.route === 'vod-watch') saveVodProgress();
  if (!ui.routeStack.length) {
    if (!['drama', 'anime', 'live', 'tv'].includes(ui.route)) navigateTo('drama', {}, { push: false });
    return;
  }
  const prev = ui.routeStack.pop();
  ui.route = prev.route;
  ui.section = prev.section;
  ui.routeParams = prev.params;
  if (!['live-room', 'tv', 'vod-watch'].includes(ui.route)) {
    player.stop();
    stopLiveChat();
  }
  renderStage({ anim: 'pop' });
  const st = document.getElementById('m-stage');
  if (st) st.scrollTop = prev.scrollTop || 0;
  if (ui.route === 'live-room') {
    startLive(ui.liveRoomId, ui.liveLineId);
    startLiveChat();
  } else if (ui.route === 'tv' && store.state.tvSources.length) {
    startTv(ui.tvSourceId, ui.tvGroupId, ui.tvChannelId);
  }
}

function saveVodProgress() {
  const ctx = ui.vodContext;
  if (!ctx || !player.state.active || player.state.mode !== 'vod') return;
  const entry = findSourceEntryById(ctx.entryId);
  const line = entry?.lines.find((l) => l.id === ctx.lineId);
  const epObj = line?.episodes.find((e) => e.ep === ctx.ep);
  if (!entry || !line || !epObj) return;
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
    positionSec: player.state.positionSec,
    durationSec: epObj.durationSec,
    cover: entry.backdrop || entry.cover,
  });
}

function startVod({ entryId, lineId, ep = 1, startPosSec = 0 }) {
  const entry = findSourceEntryById(entryId);
  if (!entry) return;
  const line = entry.lines.find((l) => l.id === lineId) || entry.lines[0];
  if (!line) return;

  if (line.panRequiresAuth && store.state.panCreds[line.panId]?.status !== 'valid') {
    ui.pendingAuthCont = { entryId: entry.entryId, lineId: line.id, ep, startPosSec, wholeSeason: Boolean(line.wholeSeasonPlaceholder) };
    ui.sheet = { type: 'pan-auth', panId: line.panId };
    renderSheet();
    return;
  }

  const epObj = line.episodes.find((e) => e.ep === ep) || line.episodes[0];
  ui.vodContext = { entryId: entry.entryId, lineId: line.id, ep: epObj.ep, workId: entry.workId };
  ui.epChunkIdx = null;
  if (ui.route !== 'vod-watch') navigateTo('vod-watch', {}, { push: true });

  player.load(
    {
      mode: 'vod',
      title: entry.cleanTitle || entry.title,
      subtitle: epObj.label,
      sourceLabel: entry.siteName,
      lineName: line.name,
      cover: entry.backdrop || entry.cover,
      startPosSec,
      durationSec: epObj.durationSec,
      failMode: line.failMode || null,
      streamSpec: line,
    },
    {
      onFirstFrame: () => saveVodProgress(),
      onNaturalEnd: () => {
        if (store.state.autoNextEpisode) {
          const nextEp = line.episodes.find((e) => e.ep === epObj.ep + 1);
          if (nextEp) {
            store.toast(`自动连播下一集：${nextEp.label}`, 'info');
            startVod({ entryId: entry.entryId, lineId: line.id, ep: nextEp.ep, startPosSec: 0 });
            return;
          }
        }
        store.toast('本集已播放完毕', 'info');
      },
    }
  );
  if (ui.fullPlayerOpen) renderFullPlayer({ inPlace: true });
  else renderStage({ keepScroll: true });
}

function startLive(roomId, lineId = null) {
  const room = findLiveRoomById(roomId);
  if (!room) return;
  ui.liveRoomId = room.id;
  const line = room.cdnLines.find((l) => l.id === lineId) || room.cdnLines[0] || null;
  ui.liveLineId = line?.id || '';
  player.load({
    mode: 'live',
    title: room.title,
    subtitle: `${room.platformName} · ${room.host}`,
    sourceLabel: room.categoryName,
    lineName: line?.name || '无可用线路',
    cover: room.cover,
    requiresGesture: Boolean(room.requiresGesture),
    officialEmbedNoSpeed: Boolean(room.officialEmbedNoSpeed),
    failMode: room.status === 'offline' ? 'offline' : null,
    errorReason: room.errorReason || '',
    streamSpec: line || {},
  });
}

function startTv(sourceId, groupId, channelId, lineId = null) {
  const src = store.state.tvSources.find((s) => s.id === sourceId) || store.state.tvSources[0];
  if (!src) return;
  const all = flattenSourceChannels(src);
  const ch = all.find((c) => c.id === channelId) || all[0];
  if (!ch) return;
  const line = ch.lines.find((l) => l.id === lineId) || ch.lines[0];
  ui.tvSourceId = src.id;
  ui.tvPlayingSourceId = src.id;
  ui.tvGroupId = groupId || ch.groupId;
  ui.tvChannelId = ch.id;
  ui.tvLineId = line?.id || '';

  player.load(
    {
      mode: 'tv',
      title: `${String(ch.number).padStart(2, '0')} · ${ch.name}`,
      subtitle: ch.epg?.current ? `正在播出：${ch.epg.current.title}` : '暂无节目单',
      sourceLabel: src.name,
      lineName: line?.name || '默认线路',
      cover: ch.cover,
      failMode: line?.failMode || null,
      streamSpec: line || {},
    },
    {
      onFirstFrame: () => {
        store.recordLastSuccessTv({ sourceId: src.id, sourceName: src.name, groupId: ui.tvGroupId, channelId: ch.id, channelName: ch.name, lineId: ui.tvLineId });
      },
    }
  );
}

function stepTv(delta) {
  const src = store.state.tvSources.find((s) => s.id === ui.tvPlayingSourceId) || store.state.tvSources[0];
  if (!src) return;
  const all = flattenSourceChannels(src);
  const idx = all.findIndex((c) => c.id === ui.tvChannelId);
  const next = all[(idx + delta + all.length) % all.length];
  if (next) {
    startTv(src.id, next.groupId, next.id);
    if (ui.fullPlayerOpen) renderFullPlayer({ inPlace: true });
    else renderStage({ keepScroll: true });
  }
}

function enterFullPlayer() {
  ui.fullPlayerOpen = true;
  ui.fullOsdHidden = false;
  ui.touchLocked = false;
  if (ui.form === 'phone') ui.form = 'landscape';
  syncFormShell();
  renderFullPlayer();
}

function exitFullPlayer() {
  ui.fullPlayerOpen = false;
  ui.touchLocked = false;
  if (ui.form === 'landscape') ui.form = 'phone';
  renderFullPlayer();
  renderStage({ keepScroll: true });
}

function startLiveChat() {
  stopLiveChat();
  const pool = ['这清晰度在手机上看真细腻', '刚刚长按还能直接换清晰度', '原画不卡，弹幕透明度舒服', '666666 这波拉枪绝了'];
  let i = 0;
  liveChatTimer = setInterval(() => {
    if (ui.route !== 'live-room') { stopLiveChat(); return; }
    const msg = { badge: '粉丝牌', user: '观众_' + (100 + (i * 17) % 800), text: pool[i % pool.length] };
    i++;
    ui.liveChatMessages.push(msg);
    if (ui.liveChatMessages.length > 24) ui.liveChatMessages.shift();
    const feed = document.getElementById('m-live-chat-feed');
    if (feed) {
      const div = document.createElement('div');
      div.className = 'm-chat-item';
      div.innerHTML = `<span class="m-chat-badge">${msg.badge}</span><strong style="opacity:0.74;margin-right:6px">${msg.user}:</strong><span>${msg.text}</span>`;
      feed.appendChild(div);
      while (feed.children.length > 24) feed.removeChild(feed.firstChild);
    }
  }, 3000);
}

function stopLiveChat() {
  clearInterval(liveChatTimer);
  liveChatTimer = null;
}

function runSearch(query) {
  ui.searchQuery = query;
  ui.searchSiteFilter = '';
  const trimmed = query.trim();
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
    if (ui.route === 'search') renderStage({ keepScroll: true });
  });
}

// ==================== GLOBAL CLICK / FORM / KEYBOARD EVENTS ====================
document.addEventListener('click', (e) => {
  // Form-factor preview switcher (preserves 100% live playback & scroll state!)
  const formBtn = e.target.closest('[data-form-mode]');
  if (formBtn) {
    const prevScroll = document.getElementById('m-stage')?.scrollTop || 0;
    ui.form = formBtn.dataset.formMode;
    syncFormShell();
    if (ui.fullPlayerOpen) renderFullPlayer({ inPlace: true });
    else renderStage();
    const st = document.getElementById('m-stage');
    if (st) st.scrollTop = prevScroll;
    if (ui.sheet) renderSheet();
    return;
  }

  // Simulated soft keyboard keys
  const imeKey = e.target.closest('[data-ime-key]');
  if (imeKey) {
    const k = imeKey.dataset.imeKey;
    if (k === '收起') {
      ui.simImeOpen = false;
      renderSimIme();
      renderBottomDock();
      return;
    }
    const targetInput = document.querySelector('#m-search-input, #m-chat-input, #m-lan-input');
    if (targetInput) {
      targetInput.focus();
      targetInput.value = k === '⌫' ? targetInput.value.slice(0, -1) : targetInput.value + k;
      if (targetInput.id === 'm-search-input') ui.searchQuery = targetInput.value;
    }
    return;
  }

  // Tap dimmed backdrop outside sheet to dismiss
  if (e.target.id === 'm-sheet-layer') {
    ui.sheet = null;
    renderSheet();
    return;
  }

  const el = e.target.closest('[data-action]');
  if (!el) return;
  const act = el.dataset.action;

  switch (act) {
    case 'nav-tab':
      navigateTo(el.dataset.route, {}, { push: false });
      break;
    case 'open-route':
      navigateTo(el.dataset.route, {}, { push: true });
      break;
    case 'go-back':
      goBack();
      break;
    case 'open-work':
      navigateTo('work', { workId: el.dataset.workId });
      break;
    case 'open-person':
      navigateTo('person', { personId: el.dataset.personId });
      break;
    case 'open-discover-preset':
      ui.discover = { mediaType: el.dataset.media || 'tv', genre: el.dataset.genre || 'all', originRegion: 'all', year: '全部年份', sort: 'popularity.desc' };
      navigateTo('discover');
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
    case 'set-anime-day':
      ui.animeWeekday = el.dataset.day;
      ui.animeCalMode = 'day';
      renderStage({ keepScroll: true });
      break;
    case 'set-anime-mode':
      ui.animeCalMode = el.dataset.mode;
      renderStage({ keepScroll: true });
      break;
    case 'adisc-set':
      ui.animeDiscover[el.dataset.field] = el.dataset.val;
      renderStage({ keepScroll: true });
      break;
    case 'adisc-reset':
      ui.animeDiscover = { season: '全部季度', tag: '全部题材', sort: 'rank.asc' };
      renderStage({ keepScroll: true });
      break;
    case 'toggle-work-fav':
      store.toggleWorkFavorite(el.dataset.workId);
      renderStage({ keepScroll: true });
      document.querySelector('[data-action="toggle-work-fav"]')?.classList.add('m-heart-pop');
      break;
    case 'toggle-src-fav':
      store.toggleSourceFavorite(el.dataset.entryId);
      if (ui.sheet?.type === 'vod-picker') renderSheet();
      else renderStage({ keepScroll: true });
      requestAnimationFrame(() => {
        document.querySelector(`[data-action="toggle-src-fav"][data-entry-id="${CSS.escape(el.dataset.entryId)}"]`)?.classList.add('m-heart-pop');
      });
      break;
    case 'remove-source-fav':
      store.toggleSourceFavorite(el.dataset.entryId);
      renderStage({ keepScroll: true });
      break;
    case 'open-still-sheet':
      ui.sheet = { type: 'still-preview', workId: el.dataset.workId, stillIdx: Number(el.dataset.stillIdx) || 0 };
      renderSheet();
      break;
    case 'still-step':
      if (ui.sheet?.type === 'still-preview') {
        const w = findWorkById(ui.sheet.workId);
        const len = w?.stills?.length || 1;
        ui.sheet.stillIdx = (Number(ui.sheet.stillIdx || 0) + (Number(el.dataset.delta) || 1) + len) % len;
        renderSheet();
      }
      break;
    case 'still-go-search':
      ui.sheet = null;
      renderSheet();
      navigateTo('search');
      runSearch(el.dataset.query || '');
      break;
    case 'ep-chunk':
      ui.epChunkIdx = Number(el.dataset.chunkIdx) || 0;
      renderStage({ keepScroll: true });
      break;
    case 'ep-toggle-reverse':
      ui.epReverse = !ui.epReverse;
      renderStage({ keepScroll: true });
      break;
    case 'sh-ep-chunk':
      if (ui.sheet) {
        ui.sheet.epChunkIdx = Number(el.dataset.chunkIdx) || 0;
        renderSheet();
      }
      break;
    case 'sh-ep-toggle-reverse':
      if (ui.sheet) {
        ui.sheet.epReverse = !ui.sheet.epReverse;
        renderSheet();
      }
      break;
    case 'search-for-work':
      navigateTo('search');
      runSearch(el.dataset.query || '');
      break;
    case 'quick-search':
      runSearch(el.dataset.q || '');
      break;
    case 'search-filter-site':
      ui.searchSiteFilter = el.dataset.site || '';
      renderStage({ keepScroll: true });
      break;
    case 'open-vod-picker':
      ui.sheet = { type: 'vod-picker', entryId: el.dataset.entryId };
      renderSheet();
      break;
    case 'vp-pick-line':
      if (ui.sheet?.type === 'vod-picker') {
        ui.sheet.lineId = el.dataset.lineId;
        ui.sheet.epChunkIdx = null;
        renderSheet();
      }
      break;
    case 'vp-play':
      ui.sheet = null;
      renderSheet();
      startVod({ entryId: el.dataset.entryId, lineId: el.dataset.lineId, ep: Number(el.dataset.ep) || 1, startPosSec: 0 });
      break;
    case 'resume-history': {
      const rec = store.state.history.find((h) => h.key === el.dataset.historyKey);
      if (rec) startVod({ entryId: rec.entryId, lineId: rec.lineId, ep: rec.ep, startPosSec: rec.positionSec });
      break;
    }
    case 'del-history':
      store.deleteHistoryItem(el.dataset.historyKey);
      renderStage({ keepScroll: true });
      break;
    case 'clear-all-history':
      store.clearAllHistory();
      renderStage({ keepScroll: true });
      break;
    case 'lib-tab':
      ui.libraryTab = el.dataset.tab;
      renderStage();
      break;

    // VOD Controls
    case 'vod-toggle-play':
      player.togglePlay();
      if (ui.fullPlayerOpen) renderFullPlayer({ inPlace: true });
      else renderStage({ keepScroll: true });
      break;
    case 'vod-prev-ep':
    case 'vod-next-ep': {
      const entry = findSourceEntryById(ui.vodContext?.entryId);
      const line = entry?.lines.find((l) => l.id === ui.vodContext?.lineId);
      const target = (ui.vodContext?.ep || 1) + (act === 'vod-next-ep' ? 1 : -1);
      if (line?.episodes.some((ep) => ep.ep === target)) {
        startVod({ entryId: entry.entryId, lineId: line.id, ep: target, startPosSec: 0 });
      } else {
        store.toast(act === 'vod-next-ep' ? '已是最后一集' : '已是第一集', 'info');
      }
      break;
    }
    case 'vod-pick-ep':
      ui.sheet = null;
      renderSheet();
      if (ui.vodContext) startVod({ entryId: ui.vodContext.entryId, lineId: ui.vodContext.lineId, ep: Number(el.dataset.ep) || 1, startPosSec: 0 });
      break;
    case 'vod-switch-line': {
      const entry = findSourceEntryById(ui.vodContext?.entryId);
      const nextLine = entry?.lines.find((l) => l.id === el.dataset.lineId);
      ui.sheet = null;
      renderSheet();
      if (!entry || !nextLine) break;
      if (nextLine.exactEpisodeMap === false && !nextLine.wholeSeasonPlaceholder) {
        ui.sheet = { type: 'ambiguous-ep', entryId: entry.entryId, lineId: nextLine.id };
        renderSheet();
      } else {
        startVod({
          entryId: entry.entryId,
          lineId: nextLine.id,
          ep: ui.vodContext.ep,
          startPosSec: nextLine.seekable === false ? 0 : player.state.positionSec,
        });
      }
      break;
    }
    case 'vod-retry':
      if (ui.vodContext) startVod(ui.vodContext);
      break;
    case 'vod-cycle-speed': {
      const rates = [1, 1.25, 1.5, 2, 0.75];
      player.setSpeed(rates[(rates.indexOf(player.state.speedRate) + 1) % rates.length]);
      if (ui.fullPlayerOpen) renderFullPlayer({ inPlace: true });
      else renderStage({ keepScroll: true });
      break;
    }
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
    case 'enter-full-player':
      enterFullPlayer();
      break;
    case 'exit-full-player':
      exitFullPlayer();
      break;
    case 'toggle-touch-lock':
      ui.touchLocked = !ui.touchLocked;
      renderFullPlayer({ inPlace: true });
      break;

    // Live Home & Dedicated Live Room
    case 'drama-hero-dot': {
      ui.dramaHeroIdx = Number(el.dataset.idx) || 0;
      renderStage({ keepScroll: true });
      const hc = document.querySelector('.m-hero-card');
      if (hc) { void hc.offsetWidth; hc.classList.add('is-hero-crossfade'); }
      break;
    }
    case 'live-home-filter':
      ui.liveHomeFilter = el.dataset.plat || 'all';
      renderStage({ keepScroll: true });
      break;
    case 'lp-jump-plat':
      ui.livePlatformId = el.dataset.platId || 'douyu';
      ui.liveSelectedCatId = '';
      navigateTo('live-platform');
      break;
    case 'live-set-subtab':
      ui.liveSubTab = el.dataset.tab;
      renderStage({ keepScroll: true });
      break;
    case 'live-switch-room':
      ui.sheet = null;
      renderSheet();
      startLive(el.dataset.roomId);
      if (ui.fullPlayerOpen) renderFullPlayer({ inPlace: true });
      else renderStage({ keepScroll: true });
      break;
    case 'live-open-room':
      ui.liveRoomId = el.dataset.roomId;
      ui.liveLineId = findLiveRoomById(ui.liveRoomId)?.cdnLines?.[0]?.id || '';
      navigateTo('live-room');
      break;
    case 'confirm-clear-history':
      store.clearAllHistory();
      ui.sheet = null;
      renderSheet();
      renderStage({ keepScroll: true });
      break;
    case 'pan-auth-expire':
      if (ui.sheet) {
        ui.sheet.qrExpired = true;
        ui.sheet.notice = '原授权二维码已过期，请点击「刷新二维码」获取新码';
        renderSheet();
      }
      break;
    case 'pan-auth-refresh':
      if (ui.sheet) {
        ui.sheet.qrExpired = false;
        ui.sheet.qrSeed = (ui.sheet.qrSeed || 1) + 1;
        ui.sheet.notice = '已生成全新授权二维码（有效期 02:00）';
        renderSheet();
      }
      break;
    case 'toast-undo': {
      const t = (store.state.toasts || []).find((x) => String(x.id) === el.dataset.toastId);
      if (t?.undoAction?.run) t.undoAction.run();
      store.dismissToast(el.dataset.toastId);
      renderStage({ keepScroll: true });
      break;
    }
    case 'live-pick-line':
      ui.sheet = null;
      renderSheet();
      startLive(ui.liveRoomId, el.dataset.lineId);
      if (ui.fullPlayerOpen) renderFullPlayer({ inPlace: true });
      else renderStage({ keepScroll: true });
      break;
    case 'live-retry':
      startLive(ui.liveRoomId, ui.liveLineId);
      break;
    case 'player-gesture-play':
      player.triggerGesturePlay();
      break;
    case 'lp-pick-plat':
      ui.livePlatformId = el.dataset.platId;
      ui.liveSelectedCatId = '';
      renderStage({ keepScroll: true });
      break;
    case 'lp-pick-cat':
      ui.liveSelectedCatId = ui.liveSelectedCatId === el.dataset.catId ? '' : el.dataset.catId;
      renderStage({ keepScroll: true });
      break;
    case 'lp-clear-cat':
      ui.liveSelectedCatId = '';
      renderStage({ keepScroll: true });
      break;

    // TV
    case 'tv-select-source': {
      ui.tvSourceId = el.dataset.sourceId;
      const src = store.state.tvSources.find((s) => s.id === ui.tvSourceId);
      ui.tvGroupId = src?.groups?.[0]?.id || '';
      renderStage({ keepScroll: true });
      break;
    }
    case 'tv-select-group':
      ui.tvGroupId = el.dataset.groupId;
      renderStage({ keepScroll: true });
      break;
    case 'tv-play-channel':
      if (el.dataset.close) { ui.sheet = null; renderSheet(); }
      startTv(el.dataset.sourceId, el.dataset.groupId, el.dataset.channelId);
      if (ui.fullPlayerOpen) renderFullPlayer({ inPlace: true });
      else renderStage({ keepScroll: true });
      break;
    case 'tv-pick-line':
      ui.sheet = null;
      renderSheet();
      startTv(ui.tvPlayingSourceId, ui.tvGroupId, ui.tvChannelId, el.dataset.lineId);
      break;
    case 'tv-retry':
      startTv(ui.tvPlayingSourceId, ui.tvGroupId, ui.tvChannelId, ui.tvLineId);
      break;
    case 'tv-step':
      stepTv(Number(el.dataset.delta) || 1);
      break;
    case 'sh-tv-src':
      if (ui.sheet) { ui.sheet.sourceId = el.dataset.sourceId; renderSheet(); }
      break;
    case 'tv-refresh':
      store.refreshTvSource(el.dataset.sourceId, { simulateFail: false }, () => { renderSheet(); if (ui.route === 'tv') renderStage({ keepScroll: true }); });
      renderSheet();
      break;
    case 'tv-refresh-fail':
      store.refreshTvSource(el.dataset.sourceId, { simulateFail: true }, () => { renderSheet(); });
      renderSheet();
      break;

    // Cast Sender & Remote
    case 'open-cast-picker':
      ui.sheet = { type: 'cast-picker', castMode: el.dataset.castMode || 'vod' };
      renderSheet();
      break;
    case 'cast-toggle-empty':
      if (ui.sheet) { ui.sheet.simEmpty = !ui.sheet.simEmpty; renderSheet(); }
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
            title: player.state.title || '潮汐之镜',
            ep: ui.vodContext?.ep || 1,
            epLabel: epObj?.label || '第04集',
            lineId: line?.id,
            lineName: line?.name,
            positionSec: player.state.positionSec || 1245,
            durationSec: player.state.durationSec || 2880,
            cover: player.state.cover,
          }
        : {
            title: player.state.title || '01 · CCTV-1 综合',
            sourceId: ui.tvPlayingSourceId,
            channelId: ui.tvChannelId,
          };
      store.startCastSession({ mode, deviceId: el.dataset.deviceId, payload });
      ui.sheet = { type: 'cast-remote' };
      renderSheet();
      break;
    }
    case 'cast-toggle-play': {
      const s = store.state.cast.activeSession;
      if (s) store.updateCastSession({ isPlaying: !s.isPlaying });
      renderSheet();
      break;
    }
    case 'cast-seek': {
      const s = store.state.cast.activeSession;
      if (s) store.updateCastSession({ positionSec: Math.max(0, Math.min(s.durationSec || 2880, (s.positionSec || 0) + Number(el.dataset.delta))) });
      renderSheet();
      break;
    }
    case 'cast-next-ep': {
      const s = store.state.cast.activeSession;
      if (s) store.updateCastSession({ ep: (s.ep || 1) + 1, epLabel: `第${String((s.ep || 1) + 1).padStart(2, '0')}集`, positionSec: 0 });
      renderSheet();
      break;
    }
    case 'cast-tv-step':
      stepTv(Number(el.dataset.delta) || 1);
      store.updateCastSession({ title: player.state.title });
      renderSheet();
      break;
    case 'cast-return-local': {
      const saved = store.stopCastSession({ returnToLocal: true });
      ui.sheet = null;
      renderSheet();
      if (saved?.mode === 'vod' && saved.entryId) {
        startVod({ entryId: saved.entryId, lineId: saved.lineId, ep: saved.ep, startPosSec: saved.reportsProgress ? (saved.positionSec || 0) : (saved.lastConfirmedPosSec || 0) });
      } else if (saved?.mode === 'tv') {
        navigateTo('tv', {}, { push: false });
        if (saved.sourceId && saved.channelId) startTv(saved.sourceId, ui.tvGroupId, saved.channelId);
      }
      break;
    }
    case 'cast-stop':
      store.stopCastSession({ returnToLocal: false });
      ui.sheet = null;
      renderSheet();
      break;

    // Sheets & Preferences
    case 'open-sheet':
      ui.sheet = { type: el.dataset.sheet };
      renderSheet();
      break;
    case 'close-sheet':
      ui.sheet = null;
      renderSheet();
      break;
    case 'set-audio':
      player.setAudioTrack(el.dataset.val);
      renderSheet();
      break;
    case 'set-sub':
      player.setSubtitleTrack(el.dataset.val);
      renderSheet();
      break;
    case 'toggle-danmaku': {
      player.toggleDanmaku();
      const sw = el.querySelector('.m-switch');
      if (sw) sw.classList.toggle('is-on', player.state.danmakuOn);
      else renderSheet();
      if (ui.fullPlayerOpen) {
        const pill = document.querySelector('#m-full-player [data-sheet="danmaku"]');
        if (pill) pill.classList.toggle('is-on', player.state.danmakuOn);
      }
      break;
    }
    case 'set-dm':
      player.setDanmakuOption(el.dataset.key, Number(el.dataset.val));
      renderSheet();
      break;
    case 'set-aspect':
      player.setAspect(el.dataset.val);
      renderSheet();
      if (ui.fullPlayerOpen) renderFullPlayer({ inPlace: true });
      break;
    case 'set-speed':
      player.setSpeed(Number(el.dataset.val));
      renderSheet();
      if (ui.fullPlayerOpen) renderFullPlayer({ inPlace: true });
      else renderStage({ keepScroll: true });
      break;
    case 'sim-buffer':
      ui.sheet = null;
      renderSheet();
      player.simulateBuffering(2200);
      break;
    case 'sim-end':
      ui.sheet = null;
      renderSheet();
      player.simulateEndNow();
      break;
    case 'open-pan-auth':
      ui.pendingAuthCont = null;
      ui.sheet = { type: 'pan-auth', panId: el.dataset.panId };
      renderSheet();
      break;
    case 'pan-auth-ok': {
      store.setPanCreds(el.dataset.panId, { status: 'valid', accountLabel: `Mobile_${el.dataset.panId.toUpperCase()}`, method: 'App / 扫码授权' });
      const cont = ui.pendingAuthCont;
      ui.pendingAuthCont = null;
      ui.sheet = null;
      renderSheet();
      if (cont) {
        if (cont.wholeSeason) {
          ui.sheet = { type: 'vod-picker', entryId: cont.entryId, lineId: cont.lineId };
          renderSheet();
          if (ui.route === 'vod-watch') renderStage({ keepScroll: true });
        } else {
          startVod(cont);
        }
      } else {
        renderStage({ keepScroll: true });
      }
      break;
    }
    case 'pan-auth-err':
      store.toast('网络连接超时，未修改原凭据与选集，请重试', 'error');
      break;
    case 'pan-clear':
      store.clearPanCreds(el.dataset.panId);
      renderStage({ keepScroll: true });
      break;
    case 'pan-clean-temp':
      store.cleanupPanTemp(el.dataset.panId);
      renderStage({ keepScroll: true });
      break;
    case 'toggle-theme':
      store.toggleTheme();
      syncFormShell();
      renderStage({ keepScroll: true });
      break;
    case 'set-theme':
      store.setTheme(el.dataset.val);
      syncFormShell();
      renderStage({ keepScroll: true });
      break;
    case 'toggle-reduced-motion': {
      const next = !store.state.reducedMotion;
      store.setReducedMotion(next);
      // TRUE IN-PLACE SWITCH ANIMATION (NEVER nuke DOM!)
      const sw = el.querySelector('.m-switch');
      if (sw) sw.classList.toggle('is-on', next);
      else renderStage({ keepScroll: true });
      break;
    }
    case 'toggle-auto-next': {
      const next = !store.state.autoNextEpisode;
      store.setAutoNextEpisode(next);
      const sw = el.querySelector('.m-switch');
      if (sw) sw.classList.toggle('is-on', next);
      else renderStage({ keepScroll: true });
      break;
    }
    case 'toggle-stats-always': {
      const next = !store.state.statsAlwaysOn;
      store.setStatsAlwaysOn(next);
      const sw = el.querySelector('.m-switch');
      if (sw) sw.classList.toggle('is-on', next);
      else renderStage({ keepScroll: true });
      break;
    }
    case 'toggle-sim-ime':
      ui.simImeOpen = !ui.simImeOpen;
      renderSimIme();
      renderBottomDock();
      break;
    case 'save-tmdb-demo':
      store.updateTmdbConfig({ apiKey: 'demo_tmdb_key_irisoptic_2026' });
      store.toast('已载入演示 TMDB Key', 'success');
      ui.sheet = null;
      renderSheet();
      renderStage();
      break;
    case 'lan-send-preset':
      store.toast(`已推送「${el.dataset.text}」到同局域网 Irisoptic TV 搜索框`, 'success');
      ui.sheet = null;
      renderSheet();
      break;
    case 'play-local-demo':
      ui.sheet = null;
      renderSheet();
      ui.vodContext = null;
      navigateTo('vod-watch');
      player.load({
        mode: 'vod',
        title: '潮汐之镜_S01E04_4K_HDR_Remux.mkv',
        subtitle: '本地文件',
        sourceLabel: '本机存储',
        lineName: '本地直解 · HEVC 10bit',
        cover: DRAMA_ITEMS[0].backdrop,
        durationSec: 2880,
        startPosSec: 320,
        isLocalFile: true,
        streamSpec: { decodedRes: '3840×2160', qualityTier: '4K HDR', bitrateMbps: 22.4, speedRangeKB: null },
      });
      renderStage();
      break;
    case 'preset-fresh':
      store.resetPreset('fresh');
      navigateTo('drama', {}, { push: false });
      break;
    case 'preset-demo':
      store.resetPreset('demo');
      navigateTo('drama', {}, { push: false });
      break;
  }
});

document.addEventListener('submit', (e) => {
  const form = e.target.closest('[data-form-action]');
  if (!form) return;
  e.preventDefault();
  const act = form.dataset.formAction;
  if (act === 'run-search') {
    const inp = document.getElementById('m-search-input');
    runSearch(inp?.value || '');
  } else if (act === 'send-live-chat') {
    const inp = document.getElementById('m-chat-input');
    const txt = inp?.value.trim();
    if (!txt) return;
    ui.liveChatMessages.push({ badge: '我', user: '本机观众', text: txt });
    inp.value = '';
    renderStage({ keepScroll: true });
  } else if (act === 'save-tmdb') {
    store.updateTmdbConfig({
      apiKey: document.getElementById('m-tmdb-key')?.value || '',
      apiBase: document.getElementById('m-tmdb-api')?.value || '',
      imageBase: document.getElementById('m-tmdb-img')?.value || '',
    });
    store.toast('已保存 TMDB 配置', 'success');
    ui.sheet = null;
    renderSheet();
    renderStage();
  } else if (act === 'save-bgm') {
    store.updateBangumiConfig({ accelBase: document.getElementById('m-bgm-base')?.value || '' });
    store.toast('已保存 Bangumi 加速镜像地址', 'success');
    ui.sheet = null;
    renderSheet();
    renderStage({ keepScroll: true });
  } else if (act === 'save-pack') {
    const res = store.installSourcePack(document.getElementById('m-pack-url')?.value || '');
    if (res.ok) {
      store.toast('已安装点播源包并自动续搜', 'success');
      ui.sheet = null;
      renderSheet();
      if (ui.searchQuery) runSearch(ui.searchQuery);
      else renderStage();
    } else {
      store.toast(res.error, 'error');
    }
  } else if (act === 'add-tv-source') {
    const res = store.addTvSource({ name: document.getElementById('m-tv-name')?.value, url: document.getElementById('m-tv-url')?.value });
    if (res.ok) {
      renderSheet();
      if (ui.route === 'tv') renderStage({ keepScroll: true });
    } else {
      store.toast(res.error, 'error');
    }
  } else if (act === 'lan-send-custom') {
    const txt = document.getElementById('m-lan-input')?.value.trim();
    if (txt) {
      store.toast(`已通过局域网将「${txt}」推送到客厅 TV`, 'success');
      ui.sheet = null;
      renderSheet();
    }
  }
});

// System Back via Escape
document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') {
    e.preventDefault();
    goBack();
  }
});

store.subscribe(() => {
  renderToasts();
  renderCastMini();
  if (ui.sheet?.type === 'cast-remote') renderSheet();
});

// Horizontal swipe on Drama Hero Card switches featured items smoothly
let heroSwipeStart = null;
document.addEventListener('pointerdown', (e) => {
  if (e.target.closest('[data-swipe-hero="drama"]') && !e.target.closest('button')) {
    heroSwipeStart = { x: e.clientX, y: e.clientY };
  }
});
document.addEventListener('pointerup', (e) => {
  if (!heroSwipeStart) return;
  const dx = e.clientX - heroSwipeStart.x;
  const dy = e.clientY - heroSwipeStart.y;
  heroSwipeStart = null;
  if (Math.abs(dx) > 42 && Math.abs(dx) > Math.abs(dy) * 1.4) {
    ui.dramaHeroIdx = ((ui.dramaHeroIdx || 0) + (dx < 0 ? 1 : -1) + 4) % 4;
    renderStage({ keepScroll: true });
    requestAnimationFrame(() => document.querySelector('.m-hero-card')?.classList.add('is-hero-crossfade'));
  }
});

// Boot strictly on 追剧!
syncFormShell();
renderStage();
renderToasts();
