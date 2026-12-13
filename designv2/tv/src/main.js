/**
 * Irisoptic TV — Main 10-Foot Cinema Controller
 * Coordinates:
 *  - Floating Liquid-Glass Top Dock & Hardware-Accelerated Gliding Pill (#dock-glider)
 *  - Dual-Layer Living Ambient Backdrop Cross-Fader (#ambient-a / #ambient-b)
 *  - 100% D-Pad / OK / Back / 0-9 Spatial Navigation (TvFocusEngine)
 *  - Interruptible PlaybackSession, MultiSiteSearchController, and TV Digit Channel Jump
 *  - Discreet F2 / Hover-Only Remote & Acceptance Drawer
 */

import { IrisStore } from '../../shared/core/store.js';
import { PlaybackSession } from '../../shared/core/player_engine.js';
import { initLiquidGlassFilters } from '../../shared/core/liquid_glass.js';
import { MultiSiteSearchController, searchTmdb, searchBangumi } from '../../shared/core/search_engine.js';
import { icon, brandIconSrc, formatTime } from '../../shared/core/icons.js';
import { DRAMA_ITEMS, ANIME_ITEMS, TODAY_WEEKDAY, findWorkById } from '../../shared/data/catalog.js';
import { VOD_SOURCE_ENTRIES, findSourceEntryById } from '../../shared/data/sources.js';
import { LIVE_ROOMS, findLiveRoomById, flattenSourceChannels } from '../../shared/data/live_tv.js';
import {
  renderDramaView,
  renderDiscoverView,
  renderAnimeView,
  renderAnimeDiscoverView,
  renderWorkDetailView,
  renderPersonView,
} from './views_home.js';
import { renderLiveView, renderLivePlatformView, renderTvView, renderSearchView, renderLibraryView, renderSettingsView, formatInlineTelemetry } from './views_media.js';
import { renderFullscreenPlayer, renderOverlay, renderCastTakeover } from './player_overlays.js';
import { TvFocusEngine } from './focus_engine.js';

const store = new IrisStore('tv');
initLiquidGlassFilters();
const searchCtrl = new MultiSiteSearchController();
let activeAmbientIdx = 0;
let lastBackdropUrl = '';
let backdropDebounceTimer = null;
let osdAutoHideTimer = null;
let surfBannerTimer = null;
let digitCommitTimer = null;
let focusActivateTimer = null;
let liveChatTimer = null;

const LIVE_CHAT_POOL = [
  { badge: '房管', user: '星澜观测站', text: '蓝光 8M 这帧率丝滑得离谱，电视大屏看太舒服了' },
  { badge: 'Lv.18', user: '夜航船长', text: '666666 这波拉枪直接看傻了' },
  { badge: '粉丝牌', user: '光圈旅人', text: '弹幕透明度调 75% 刚刚好，完全不挡画面' },
  { badge: 'VIP', user: '风林火山', text: '主播这波残局思路真清晰，全场屏息' },
  { badge: 'Lv.12', user: '黑胶电台', text: '声卡低频好稳，客厅音响听着像在现场' },
  { badge: '粉丝牌', user: '暮色巡航', text: '原画直出居然只要 1.1 MB/s，CDN 稳' },
  { badge: '', user: '客厅观影官', text: '直接进直播间看太爽了，没有乱七八糟的礼物遮挡' },
  { badge: 'Lv.24', user: '极光信号', text: '来了来了！准时蹲点守候这一场' },
  { badge: '粉丝牌', user: '潮汐回响', text: '画质拉满，大屏看赛事细节清清楚楚' },
  { badge: '', user: '像素行者', text: '这波操作值一个满屏弹幕，太精彩了！' },
];

function seedLiveChatForRoom(room) {
  const host = room?.host || '主播';
  const plat = room?.platformName || '直播间';
  return [
    { badge: '系统', user: 'Irisoptic', text: `已连入 ${plat} · ${host} 实时弹幕通道` },
    ...LIVE_CHAT_POOL.slice(0, 6),
  ];
}

function stopLiveChatTicker() {
  clearInterval(liveChatTimer);
  liveChatTimer = null;
}

function startLiveChatTicker() {
  stopLiveChatTicker();
  if (!ui.playerOpen || player.state.mode !== 'live' || !ui.liveChatOpen) return;
  let cursor = Math.floor(Math.random() * LIVE_CHAT_POOL.length);
  liveChatTimer = setInterval(() => {
    if (!ui.playerOpen || player.state.mode !== 'live' || !ui.liveChatOpen) {
      stopLiveChatTicker();
      return;
    }
    const msg = LIVE_CHAT_POOL[cursor % LIVE_CHAT_POOL.length];
    cursor += 1;
    ui.liveChatMessages.push(msg);
    if (ui.liveChatMessages.length > 28) ui.liveChatMessages.shift();
    const feed = document.getElementById('live-chat-feed');
    if (feed) {
      const div = document.createElement('div');
      div.className = 'chat-msg';
      const badge = msg.badge ? `<span class="chat-badge">${msg.badge}</span>` : '';
      div.innerHTML = `${badge}<span class="chat-user">${msg.user}:</span><span>${msg.text}</span>`;
      feed.appendChild(div);
      while (feed.children.length > 28) feed.removeChild(feed.firstChild);
      feed.scrollTop = feed.scrollHeight;
    }
  }, 2200);
}

const ui = {
  route: 'drama', // 'drama' | 'anime' | 'live' | 'tv' | 'search' | 'library' | 'settings' | 'work' | 'person'
  section: 'drama',
  routeStack: [], // [{ route, params, focusId, scrollTop }]
  routeParams: {},
  discover: { mediaType: 'tv', genre: 'all', sort: 'popularity.desc', originRegion: 'all', year: '全部年份', status: 'all' },
  animeDiscover: { season: '全部季度', tag: '全部题材', sort: 'rank.asc' },
  dramaHeroIdx: 0,
  detailEpTab: 'main',
  animeWeekday: TODAY_WEEKDAY,
  animeCalMode: 'day',
  searchShowKeyboard: true,
  liveRoomId: LIVE_ROOMS[0].id,
  liveLineId: LIVE_ROOMS[0].cdnLines[0].id,
  livePlatformId: 'douyu',
  liveParentCatId: 'dy-esports',
  liveSelectedCatId: '',
  liveChatOpen: true,
  liveChatMessages: seedLiveChatForRoom(LIVE_ROOMS[0]),
  tvSourceId: store.state.lastSuccessTv?.sourceId || store.state.tvSources[0]?.id || '',
  tvPlayingSourceId: store.state.lastSuccessTv?.sourceId || store.state.tvSources[0]?.id || '',
  tvGroupId: store.state.lastSuccessTv?.groupId || store.state.tvSources[0]?.groups?.[0]?.id || '',
  tvChannelId: store.state.lastSuccessTv?.channelId || store.state.tvSources[0]?.groups?.[0]?.channels?.[0]?.id || '',
  tvLineId: store.state.lastSuccessTv?.lineId || '',
  searchQuery: '',
  searchKbMode: '26',
  searchMetaTmdb: [],
  searchMetaBgm: [],
  searchState: null,
  searchSiteFilter: '',
  libraryTab: 'works',
  settingsSection: 'appearance',
  playerOpen: false,
  playerOsdVisible: false,
  vodContext: null, // { entryId, lineId, ep, workId }
  tvSurfBanner: null,
  tvDigitBuffer: '',
  overlay: null,
  pendingAuthContinuation: null,
  labOpen: false,
};

const player = new PlaybackSession((pState) => {
  patchPlayerLiveDom(pState);
});

const focus = new TvFocusEngine({
  onFocusChange: (el) => {
    if (!el) return;
    if (el.dataset.backdrop) {
      setAmbientBackdrop(el.dataset.backdrop);
    }

    // 1. Real Apple tvOS Instant Focus-Follows-Tab on Top 4-Realm Capsule (NO OK press required!)
    if (el.dataset.focusZone === 'dock' && el.dataset.realm) {
      positionDockGlider(el);
      const targetRoute = el.dataset.route;
      if (targetRoute && targetRoute !== ui.route) {
        clearTimeout(focusActivateTimer);
        focusActivateTimer = setTimeout(() => {
          if (focus.currentId === el.dataset.focusId && targetRoute !== ui.route) {
            navigateTo(targetRoute, {}, { pushStack: false, keepDockFocusId: el.dataset.focusId });
          }
        }, 85);
      }
      return;
    }

    // 2. Instant Weekday Broadcast Calendar switch on focus (追番)
    if (el.dataset.focusActivate === 'anime-day' && el.dataset.day && (el.dataset.day !== ui.animeWeekday || ui.animeCalMode !== 'day')) {
      clearTimeout(focusActivateTimer);
      const dayId = el.dataset.day;
      focusActivateTimer = setTimeout(() => {
        if (focus.currentId === el.dataset.focusId && (dayId !== ui.animeWeekday || ui.animeCalMode !== 'day')) {
          ui.animeWeekday = dayId;
          ui.animeCalMode = 'day';
          renderStage({ preserveFocus: true });
        }
      }, 80);
      return;
    }
  },
});

const app = { store, player, focus, ui };

// ==================== AMBIENT BACKDROP & LIQUID DOCK GLIDER ====================
function setAmbientBackdrop(url) {
  if (!url || url === lastBackdropUrl) return;
  clearTimeout(backdropDebounceTimer);
  backdropDebounceTimer = setTimeout(() => {
    if (url === lastBackdropUrl) return;
    lastBackdropUrl = url;
    const a = document.getElementById('ambient-a');
    const b = document.getElementById('ambient-b');
    if (!a || !b) return;
    const next = activeAmbientIdx === 0 ? b : a;
    const prev = activeAmbientIdx === 0 ? a : b;
    next.style.backgroundImage = `url("${url}")`;
    next.classList.add('is-active');
    prev.classList.remove('is-active');
    activeAmbientIdx = activeAmbientIdx === 0 ? 1 : 0;
  }, 60);
}

function positionDockGlider(targetTab = null) {
  const glider = document.getElementById('dock-glider');
  const capsule = document.querySelector('.dock-capsule');
  if (!glider || !capsule) return;
  const isUtilityRoute = ['search', 'library', 'settings'].includes(ui.route);
  if (!targetTab && isUtilityRoute) {
    glider.style.opacity = '0';
    return;
  }
  const activeTab = targetTab || capsule.querySelector(`.dock-tab[data-realm="${ui.section}"]`);
  if (!activeTab) {
    glider.style.opacity = '0';
    return;
  }
  const cRect = capsule.getBoundingClientRect();
  const tRect = activeTab.getBoundingClientRect();
  const nextX = tRect.left - cRect.left;
  const reduced = document.documentElement.getAttribute('data-reduced-motion') === 'true';

  glider.style.opacity = '1';
  glider.style.width = `${tRect.width}px`;
  if (!reduced && positionDockGlider._prevX !== undefined && Math.abs(positionDockGlider._prevX - nextX) > 4) {
    // Fluid Apple Liquid Glass droplet stretch on travel, then spring settle
    glider.style.transform = `translate3d(${nextX}px, 0, 0) scaleX(1.16) scaleY(0.92)`;
    clearTimeout(positionDockGlider._settleTimer);
    positionDockGlider._settleTimer = setTimeout(() => {
      glider.style.transform = `translate3d(${nextX}px, 0, 0) scaleX(1) scaleY(1)`;
    }, 150);
  } else {
    glider.style.transform = `translate3d(${nextX}px, 0, 0) scaleX(1) scaleY(1)`;
  }
  positionDockGlider._prevX = nextX;
}

function syncDockChrome() {
  document.documentElement.setAttribute('data-section', ui.section);
  const stage = document.getElementById('tv-stage');
  const tvApp = document.getElementById('tv-app');
  tvApp?.classList.remove('is-video-hero');
  tvApp?.classList.toggle('is-studio-view', !['drama', 'anime', 'work'].includes(ui.route));
  tvApp?.classList.toggle('is-deep-scroll', (stage?.scrollTop || 0) > 120);
  const brandImg = document.getElementById('dock-brand-img');
  if (brandImg) {
    brandImg.src = brandIconSrc(store.state.theme, 'transparent');
  }
  const isUtilityRoute = ['search', 'library', 'settings'].includes(ui.route);
  document.querySelectorAll('#tv-dock .dock-tab').forEach((btn) => {
    btn.classList.toggle(
      'is-active',
      !isUtilityRoute &&
        (btn.dataset.route === ui.route ||
          (btn.dataset.realm === ui.section && ['drama', 'discover', 'anime', 'anime-discover', 'live', 'live-platform', 'tv', 'work', 'person'].includes(ui.route)))
    );
  });
  const sBtn = document.querySelector('[data-focus-id="dock-search"]');
  const lBtn = document.querySelector('[data-focus-id="dock-library"]');
  const gBtn = document.querySelector('[data-focus-id="dock-settings"]');
  if (sBtn) { sBtn.innerHTML = icon('search', 19); sBtn.classList.toggle('is-active', ui.route === 'search'); }
  if (lBtn) { lBtn.innerHTML = icon('bookmark', 19); lBtn.classList.toggle('is-active', ui.route === 'library'); }
  if (gBtn) { gBtn.innerHTML = icon('settings', 19); gBtn.classList.toggle('is-active', ui.route === 'settings'); }

  requestAnimationFrame(() => positionDockGlider());
}

function updateClock() {
  const el = document.getElementById('dock-clock');
  if (!el) return;
  const d = new Date();
  el.textContent = `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}

// ==================== STAGE & LAYER RENDERING ====================
function defaultBackdropForRoute() {
  if (ui.route === 'drama') {
    const heroIds = ['tmdb-beacon', 'tmdb-silent-train', 'tmdb-sunlit'];
    const hero = DRAMA_ITEMS.find((x) => x.id === heroIds[ui.dramaHeroIdx || 0]) || DRAMA_ITEMS[0];
    return hero.backdrop;
  }
  if (ui.route === 'anime') {
    const first = ANIME_ITEMS.find((a) => a.weekday === ui.animeWeekday) || ANIME_ITEMS[0];
    return first.backdrop || first.poster;
  }
  if (ui.route === 'work') {
    const w = findWorkById(ui.routeParams.workId);
    return w?.backdrop || w?.poster || DRAMA_ITEMS[0].backdrop;
  }
  if (ui.route === 'live' || ui.route === 'live-platform') return findLiveRoomById(ui.liveRoomId)?.cover;
  if (ui.route === 'tv') return '../shared/assets/media/tv-news-studio.svg';
  return DRAMA_ITEMS[0].backdrop;
}

function renderStage({ focusId = null, preserveFocus = false } = {}) {
  syncDockChrome();
  const stage = document.getElementById('tv-stage');
  if (!stage) return;

  const isRouteChange = renderStage._lastRoute !== ui.route;
  renderStage._lastRoute = ui.route;
  stage.classList.toggle('is-in-place-update', !isRouteChange || Boolean(preserveFocus));

  const paint = () => {
    const prevScroll = !isRouteChange ? stage.scrollTop : 0;
    // Preserve live/TV video canvas DOM node synchronously across in-place re-renders (ZERO black frame flash!)
    const prevCanvas = !isRouteChange && !ui.playerOpen ? document.getElementById('inline-player-canvas') : null;

    let html = '';
    if (ui.route === 'drama') html = renderDramaView(app);
    else if (ui.route === 'discover') html = renderDiscoverView(app);
    else if (ui.route === 'anime') html = renderAnimeView(app);
    else if (ui.route === 'anime-discover') html = renderAnimeDiscoverView(app);
    else if (ui.route === 'work') html = renderWorkDetailView(app, ui.routeParams.workId);
    else if (ui.route === 'person') html = renderPersonView(app, ui.routeParams.personId);
    else if (ui.route === 'live') html = renderLiveView(app);
    else if (ui.route === 'live-platform') html = renderLivePlatformView(app);
    else if (ui.route === 'tv') html = renderTvView(app);
    else if (ui.route === 'search') html = renderSearchView(app);
    else if (ui.route === 'library') html = renderLibraryView(app);
    else if (ui.route === 'settings') html = renderSettingsView(app);
    stage.innerHTML = html;

    if (!isRouteChange && prevScroll > 0) {
      stage.scrollTop = prevScroll;
    }

    // Bind or synchronously swap preserved inline canvas if Live or TV is active and not in fullscreen
    if (!ui.playerOpen && (ui.route === 'live' || ui.route === 'tv')) {
      const freshCanvas = document.getElementById('inline-player-canvas');
      if (freshCanvas) {
        if (prevCanvas) {
          freshCanvas.replaceWith(prevCanvas);
          player.attachCanvas(prevCanvas);
        } else {
          player.attachCanvas(freshCanvas);
        }
      }
    }
  };

  setAmbientBackdrop(defaultBackdropForRoute());

  if (preserveFocus) {
    focus.preserveFocus(paint);
  } else {
    paint();
    if (!ui.playerOpen && !ui.overlay && !store.state.cast.incomingTakeover) {
      requestAnimationFrame(() => {
        if (focusId && focus.focusById(focusId, { silent: true })) return;
        focus.focusFirstInActiveScope({ silent: true });
      });
    }
  }
}

let tvPlayerCloseTimer = null;
let tvOverlayCloseTimer = null;
let tvCastCloseTimer = null;

function setPlayerOsdVisible(visible, { focusId = null } = {}) {
  ui.playerOsdVisible = Boolean(visible);
  player.setOsdVisible(ui.playerOsdVisible);
  const layer = document.getElementById('tv-player-layer');
  const osd = layer?.querySelector('.player-osd');
  if (osd) {
    osd.classList.toggle('is-visible', ui.playerOsdVisible);
    const alwaysBar = document.getElementById('always-stats-bar');
    if (alwaysBar) alwaysBar.style.display = ui.playerOsdVisible ? 'none' : '';
    if (ui.playerOsdVisible && !ui.overlay) {
      requestAnimationFrame(() => {
        if (focusId && focus.focusById(focusId, { silent: true })) return;
        const primary = player.state.mode === 'tv' ? 'pl-tv-channels' : player.state.mode === 'live' ? 'pl-live-rooms' : 'pl-play';
        focus.focusById(primary, { silent: true });
      });
    }
    return;
  }
  renderPlayerLayer({ focusId });
}

function renderPlayerLayer({ focusId = null } = {}) {
  const layer = document.getElementById('tv-player-layer');
  if (!layer) return;
  clearTimeout(tvPlayerCloseTimer);
  if (!ui.playerOpen) {
    layer.classList.remove('is-open', 'is-in-place-update');
    layer.setAttribute('aria-hidden', 'true');
    renderPlayerLayer._wasOpen = false;
    tvPlayerCloseTimer = setTimeout(() => {
      if (!ui.playerOpen) layer.innerHTML = '';
    }, 260);
    return;
  }
  const alreadyOpen = Boolean(renderPlayerLayer._wasOpen);
  const prevCanvas = alreadyOpen ? document.getElementById('full-player-canvas') : null;
  const prevFeed = alreadyOpen ? document.getElementById('live-chat-feed') : null;
  const prevFeedScroll = prevFeed ? prevFeed.scrollTop : null;

  layer.classList.toggle('is-in-place-update', alreadyOpen);
  player.setOsdVisible(ui.playerOsdVisible);
  layer.innerHTML = renderFullscreenPlayer(app);
  if (!alreadyOpen) void layer.offsetWidth;
  layer.classList.add('is-open');
  layer.setAttribute('aria-hidden', 'false');
  renderPlayerLayer._wasOpen = true;

  const fullCanvas = document.getElementById('full-player-canvas');
  if (fullCanvas) {
    if (prevCanvas) {
      fullCanvas.replaceWith(prevCanvas);
      player.attachCanvas(prevCanvas);
    } else {
      player.attachCanvas(fullCanvas);
    }
  }
  if (prevFeedScroll !== null) {
    const newFeed = document.getElementById('live-chat-feed');
    if (newFeed) newFeed.scrollTop = prevFeedScroll;
  }

  if (!ui.overlay) {
    requestAnimationFrame(() => {
      if (focusId && focus.focusById(focusId, { silent: true })) return;
      if (player.state.phase === 'error') focus.focusById('pl-err-retry', { silent: true });
      else if (player.state.phase === 'gesture_required') focus.focusById('pl-gesture-go', { silent: true });
      else if (ui.playerOsdVisible) {
        const primary = player.state.mode === 'tv' ? 'pl-tv-channels' : player.state.mode === 'live' ? 'pl-live-rooms' : 'pl-play';
        focus.focusById(primary, { silent: true });
      }
    });
  }
}

function patchPlayerLiveDom(pState) {
  const tel = formatInlineTelemetry(pState);
  const inlineEl = document.getElementById('inline-telemetry');
  if (inlineEl) inlineEl.textContent = tel;
  const fullTel = document.getElementById('full-osd-telemetry');
  if (fullTel) fullTel.textContent = tel;
  const alwaysBar = document.getElementById('always-stats-bar');
  if (alwaysBar) alwaysBar.textContent = tel;

  if (pState.mode === 'vod' && ui.playerOpen) {
    const tLabel = document.getElementById('vod-time-label');
    if (tLabel) {
      const rem = Math.max(0, (pState.durationSec || 0) - (pState.positionSec || 0));
      tLabel.innerHTML = `${formatTime(pState.positionSec)} <span style="opacity:0.55;margin-left:8px">剩余 -${formatTime(rem)}</span>`;
    }
    const posFill = document.getElementById('vod-pos-fill');
    const posThumb = document.getElementById('vod-pos-thumb');
    const bufFill = document.getElementById('vod-buf-fill');
    const scrubCard = document.getElementById('vod-scrub-card');
    const scrubTime = document.getElementById('vod-scrub-time');
    if (pState.durationSec > 0) {
      const pct = Math.min(100, (pState.positionSec / pState.durationSec) * 100);
      if (posFill) posFill.style.width = `${pct}%`;
      if (posThumb) posThumb.style.left = `${pct}%`;
      if (bufFill) bufFill.style.width = `${Math.min(100, ((pState.positionSec + pState.bufferSec) / pState.durationSec) * 100)}%`;
      if (scrubCard) scrubCard.style.left = `${Math.max(10, Math.min(90, pct))}%`;
      if (scrubTime) scrubTime.textContent = formatTime(pState.positionSec);
    }
  }

  // Re-render center card / phase changes cleanly without flickering inline canvas during normal load
  const prevPhase = patchPlayerLiveDom._lastPhase;
  if (pState.phase !== prevPhase) {
    patchPlayerLiveDom._lastPhase = pState.phase;
    if (ui.playerOpen) {
      const prevId = focus.currentId;
      renderPlayerLayer({ focusId: prevId });
    } else if (ui.route === 'live' || ui.route === 'tv') {
      const needsOverlayToggle =
        prevPhase === 'error' ||
        prevPhase === 'gesture_required' ||
        pState.phase === 'error' ||
        pState.phase === 'gesture_required';
      if (needsOverlayToggle) {
        renderStage({ preserveFocus: true });
      }
    }
  }
}

function renderOverlayLayer({ focusId = null } = {}) {
  const el = document.getElementById('tv-overlay-layer');
  if (!el) return;
  clearTimeout(tvOverlayCloseTimer);
  if (!ui.overlay) {
    el.classList.remove('is-open', 'is-in-place-update');
    el.setAttribute('aria-hidden', 'true');
    renderOverlayLayer._lastType = null;
    tvOverlayCloseTimer = setTimeout(() => {
      if (!ui.overlay) {
        el.classList.remove('is-drawer-right', 'is-over-player');
        el.innerHTML = '';
      }
    }, 240);
    return;
  }
  const sameType = renderOverlayLayer._lastType === ui.overlay.type;
  renderOverlayLayer._lastType = ui.overlay.type;
  const { html, isDrawer } = renderOverlay(app);
  el.classList.toggle('is-in-place-update', sameType);
  el.classList.toggle('is-drawer-right', Boolean(isDrawer));
  el.classList.toggle('is-over-player', Boolean(ui.playerOpen));
  el.innerHTML = html;
  if (!sameType) void el.offsetWidth;
  el.classList.add('is-open');
  el.setAttribute('aria-hidden', 'false');
  requestAnimationFrame(() => {
    if (focusId && focus.focusById(focusId, { silent: true })) return;
    focus.focusFirstInActiveScope({ silent: true });
  });
}

function renderCastTakeoverLayer() {
  const el = document.getElementById('tv-cast-takeover');
  if (!el) return;
  clearTimeout(tvCastCloseTimer);
  const inc = store.state.cast.incomingTakeover;
  if (!inc) {
    el.classList.remove('is-open');
    el.setAttribute('aria-hidden', 'true');
    tvCastCloseTimer = setTimeout(() => {
      if (!store.state.cast.incomingTakeover) el.innerHTML = '';
    }, 240);
    return;
  }
  el.innerHTML = renderCastTakeover(app);
  void el.offsetWidth;
  el.classList.add('is-open');
  el.setAttribute('aria-hidden', 'false');
  focus.pushTrap(el);
  requestAnimationFrame(() => focus.focusById('cast-stop-recv', { silent: true }));
}

function renderToasts() {
  const el = document.getElementById('tv-toast-layer');
  if (!el) return;
  el.innerHTML = store.state.toasts
    .map(
      (t, idx) => `
      <div class="tv-toast lg-glass">
        <span>${t.message}</span>
        ${t.undoAction ? `<button class="tv-btn is-compact" data-focusable="true" data-focus-id="toast-undo-${idx}" data-action="toast-undo" data-toast-id="${t.id}">${t.undoAction.label} (U)</button>` : ''}
      </div>`
    )
    .join('');
}

function renderLabDrawer() {
  const el = document.getElementById('tv-lab-drawer');
  if (!el) return;
  el.classList.toggle('is-open', ui.labOpen);
  el.setAttribute('aria-hidden', ui.labOpen ? 'false' : 'true');
  if (!ui.labOpen) return;
  el.innerHTML = `
    <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:12px">
      <strong style="font-size:15px">TV 遥控器与演示工具（F2）</strong>
      <button class="remote-btn" style="padding:0 10px;height:28px" data-action="toggle-lab">收起</button>
    </div>
    <div style="display:grid;grid-template-columns:1fr 1fr;gap:8px">
      <button class="remote-btn" data-action="toggle-theme">主题：${store.state.theme === 'dark' ? '深色' : '浅色'}</button>
      <button class="remote-btn" data-action="toggle-reduced-motion">减弱动效：${store.state.reducedMotion ? '开' : '关'}</button>
      <button class="remote-btn" data-action="preset-fresh">空状态复位</button>
      <button class="remote-btn" data-action="preset-demo">恢复演示数据</button>
      <button class="remote-btn" data-action="lab-lan-push">手机扫码发词</button>
      <button class="remote-btn" data-action="sim-receive-vod">模拟接收投屏</button>
    </div>
    <div class="remote-dpad">
      <div></div><button class="remote-btn" data-remote-key="ArrowUp">▲</button><div></div>
      <button class="remote-btn" data-remote-key="ArrowLeft">◀</button>
      <button class="remote-btn is-ok" data-remote-key="Enter">OK</button>
      <button class="remote-btn" data-remote-key="ArrowRight">▶</button>
      <button class="remote-btn" data-remote-key="Escape">返回</button>
      <button class="remote-btn" data-remote-key="ArrowDown">▼</button>
      <button class="remote-btn" data-remote-key="5">数字 5</button>
    </div>
  `;
}

// ==================== NAVIGATION & OVERLAY HELPERS ====================
function navigateTo(route, params = {}, { pushStack = true, focusId = null, keepDockFocusId = null } = {}) {
  if (pushStack && (ui.route !== route || JSON.stringify(ui.routeParams) !== JSON.stringify(params))) {
    const stage = document.getElementById('tv-stage');
    ui.routeStack.push({
      route: ui.route,
      section: ui.section,
      params: { ...ui.routeParams },
      focusId: focus.currentId,
      scrollTop: stage ? stage.scrollTop : 0,
    });
  }
  ui.route = route;
  ui.routeParams = params;
  if (route === 'work') ui.detailEpTab = 'main';
  if (['drama', 'anime', 'live', 'tv'].includes(route)) {
    ui.section = route;
    ui.routeStack = []; // Switching top realm resets drill-down stack
    focus.stageMemoryId = null; // Pressing ArrowDown enters new realm's primary hero action cleanly
  }
  const stage = document.getElementById('tv-stage');
  if (stage) stage.scrollTop = 0;

  if (route !== 'live' && route !== 'tv' && !ui.playerOpen) {
    player.stop();
  }

  renderStage({ focusId: keepDockFocusId || focusId });

  if (route === 'live') {
    startLivePlayback(ui.liveRoomId, ui.liveLineId);
  } else if (route === 'tv' && store.state.tvSources.length) {
    restoreLastSuccessOrFirstTv();
  }
}

function goBackRoute() {
  if (!ui.routeStack.length) {
    if (!['drama', 'anime', 'live', 'tv'].includes(ui.route)) {
      navigateTo('drama', {}, { pushStack: false });
    }
    return;
  }
  const prev = ui.routeStack.pop();
  ui.route = prev.route;
  ui.section = prev.section;
  ui.routeParams = prev.params;
  renderStage({ focusId: prev.focusId });
  if (ui.route === 'live' && (!player.state.active || player.state.mode !== 'live')) {
    startLivePlayback(ui.liveRoomId, ui.liveLineId);
  } else if (ui.route === 'tv' && (!player.state.active || player.state.mode !== 'tv') && store.state.tvSources.length) {
    restoreLastSuccessOrFirstTv();
  }
  requestAnimationFrame(() => {
    const stage = document.getElementById('tv-stage');
    if (stage) stage.scrollTop = prev.scrollTop || 0;
  });
}

function openOverlay(overlayObj, { focusId = null } = {}) {
  const layer = document.getElementById('tv-overlay-layer');
  const alreadyTrapped = focus.getActiveTrap()?.container === layer;
  ui.overlay = overlayObj;
  if (!alreadyTrapped) {
    focus.pushTrap(layer);
  }
  renderOverlayLayer({ focusId });
}

function closeOverlay() {
  if (!ui.overlay) return;
  ui.overlay = null;
  renderOverlayLayer();
  focus.popTrap({ restoreFocus: true });
}

// ==================== PLAYBACK FLOWS (VOD / LIVE / TV) ====================
function openFullscreenPlayer(mode, primaryFocusId) {
  const layer = document.getElementById('tv-player-layer');
  if (!ui.playerOpen) {
    ui.playerOpen = true;
    focus.pushTrap(layer);
  }
  ui.playerOsdVisible = mode === 'vod' || mode === 'live';
  if (mode === 'live') {
    const room = findLiveRoomById(ui.liveRoomId);
    if (!ui.liveChatMessages.length) ui.liveChatMessages = seedLiveChatForRoom(room);
  }
  renderPlayerLayer({ focusId: primaryFocusId });
  if (mode === 'live') startLiveChatTicker();
  else stopLiveChatTicker();
  scheduleOsdAutoHide();
}

function exitFullscreenPlayer() {
  if (!ui.playerOpen) return;
  clearTimeout(osdAutoHideTimer);
  stopLiveChatTicker();
  ui.playerOpen = false;
  ui.playerOsdVisible = false;
  if (player.state.mode === 'vod') {
    saveCurrentVodProgress();
    player.stop();
  }
  renderPlayerLayer();
  focus.popTrap({ restoreFocus: true });
  renderStage({ preserveFocus: true });
}

function scheduleOsdAutoHide() {
  clearTimeout(osdAutoHideTimer);
  if (!ui.playerOpen || !ui.playerOsdVisible) return;
  osdAutoHideTimer = setTimeout(() => {
    if (ui.playerOpen && ui.playerOsdVisible && !ui.overlay && player.state.phase === 'playing') {
      setPlayerOsdVisible(false);
    }
  }, 5500);
}

function saveCurrentVodProgress() {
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

function startVodPlayback({ entryId, lineId, ep = 1, startPosSec = 0 }) {
  const entry = findSourceEntryById(entryId);
  if (!entry) return;
  const line = entry.lines.find((l) => l.id === lineId) || entry.lines[0];
  if (!line) return;

  // Cloud Drive Auth Gate: show ONLY when selected line requires login or creds expired!
  if (line.panRequiresAuth && store.state.panCreds[line.panId]?.status !== 'valid') {
    ui.pendingAuthContinuation = { entryId: entry.entryId, lineId: line.id, ep, startPosSec, wholeSeason: Boolean(line.wholeSeasonPlaceholder) };
    openOverlay({ type: 'pan-auth', panId: line.panId, qrSeed: 1, qrExpired: false });
    return;
  }

  const epObj = line.episodes.find((e) => e.ep === ep) || line.episodes[0];
  const prevCtx = ui.vodContext ? { ...ui.vodContext } : null;
  ui.vodContext = { entryId: entry.entryId, lineId: line.id, ep: epObj.ep, workId: entry.workId };

  openFullscreenPlayer('vod', 'pl-play');
  player.load(
    {
      mode: 'vod',
      title: entry.cleanTitle || entry.title,
      subtitle: `${epObj.label}`,
      sourceLabel: entry.siteName,
      lineName: line.name,
      cover: entry.backdrop || entry.cover,
      brightScene: Boolean(entry.brightScene),
      startPosSec,
      durationSec: epObj.durationSec,
      failMode: line.failMode || null,
      streamSpec: line,
    },
    {
      onFirstFrame: () => {
        // Record history ONLY after confirmed playback start!
        saveCurrentVodProgress();
      },
      onNaturalEnd: () => {
        if (store.state.autoNextEpisode) {
          const nextEp = line.episodes.find((e) => e.ep === epObj.ep + 1);
          if (nextEp) {
            store.toast(`自动连播下一集：${nextEp.label}`, 'info');
            startVodPlayback({ entryId: entry.entryId, lineId: line.id, ep: nextEp.ep, startPosSec: 0 });
            return;
          }
        }
        store.toast('本集已播放完毕', 'info');
      },
    }
  );
  if (line.failMode && prevCtx) {
    // Failure keeps previous successful progress intact in store!
    store.toast('线路加载失败，已保留上次成功播放进度', 'warning');
  }
}

function startLivePlayback(roomId, lineId = null) {
  const room = findLiveRoomById(roomId);
  if (!room) return;
  if (room.id !== ui.liveRoomId) {
    ui.liveChatMessages = seedLiveChatForRoom(room);
  }
  ui.liveRoomId = room.id;
  const line = room.cdnLines.find((l) => l.id === lineId) || room.cdnLines[0] || null;
  ui.liveLineId = line?.id || '';

  player.load({
    mode: 'live',
    title: room.title,
    subtitle: `${room.platformName} · 主播 ${room.host}`,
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

function restoreLastSuccessOrFirstTv() {
  const last = store.state.lastSuccessTv;
  const sources = store.state.tvSources;
  if (!sources.length) return;
  if (last) {
    const src = sources.find((s) => s.id === last.sourceId);
    const ch = flattenSourceChannels(src).find((c) => c.id === last.channelId);
    if (src && ch) {
      ui.tvSourceId = src.id;
      ui.tvGroupId = ch.groupId;
      playTvChannel(src.id, ch.groupId, ch.id, last.lineId);
      return;
    }
  }
  const firstSrc = sources[0];
  const firstCh = flattenSourceChannels(firstSrc)[0];
  if (firstCh) {
    ui.tvSourceId = firstSrc.id;
    ui.tvGroupId = firstCh.groupId;
    playTvChannel(firstSrc.id, firstCh.groupId, firstCh.id);
  }
}

function playTvChannel(sourceId, groupId, channelId, lineId = null, { showBanner = false } = {}) {
  const src = store.state.tvSources.find((s) => s.id === sourceId);
  if (!src) return;
  const grp = src.groups.find((g) => g.id === groupId) || src.groups[0];
  const ch = grp?.channels.find((c) => c.id === channelId) || flattenSourceChannels(src).find((c) => c.id === channelId);
  if (!ch) return;
  const line = ch.lines.find((l) => l.id === lineId) || ch.lines[0];

  ui.tvPlayingSourceId = src.id;
  ui.tvSourceId = src.id;
  ui.tvGroupId = grp?.id || src.groups[0]?.id;
  ui.tvChannelId = ch.id;
  ui.tvLineId = line?.id || '';

  if (showBanner && ui.playerOpen) {
    ui.tvSurfBanner = {
      num: String(ch.number).padStart(2, '0'),
      name: ch.name,
      sourceName: src.name,
      lineName: line?.name || '',
      epgNow: ch.epg?.current ? `正在播出：${ch.epg.current.title} (${ch.epg.current.start}–${ch.epg.current.end})` : null,
    };
    clearTimeout(surfBannerTimer);
    surfBannerTimer = setTimeout(() => {
      ui.tvSurfBanner = null;
      if (ui.playerOpen) renderPlayerLayer();
    }, 3400);
    renderPlayerLayer();
  }

  player.load(
    {
      mode: 'tv',
      title: `${String(ch.number).padStart(2, '0')} · ${ch.name}`,
      subtitle: ch.epg?.current ? `正在播出：${ch.epg.current.title}` : '暂无节目单',
      sourceLabel: `${src.name} · ${grp?.name || ''}`,
      lineName: line?.name || '',
      cover: ch.cover,
      failMode: line?.failMode || null,
      streamSpec: line || {},
    },
    {
      onFirstFrame: () => {
        // ONLY confirmed first frame updates lastSuccessTv! Failed channel never overwrites it.
        store.recordLastSuccessTv({
          sourceId: src.id,
          sourceName: src.name,
          groupId: grp?.id || '',
          channelId: ch.id,
          channelName: ch.name,
          lineId: line?.id || '',
        });
      },
    }
  );
}

function stepTvChannel(delta) {
  const src = store.state.tvSources.find((s) => s.id === ui.tvPlayingSourceId) || store.state.tvSources[0];
  const all = flattenSourceChannels(src);
  if (!all.length) return;
  const idx = Math.max(0, all.findIndex((c) => c.id === ui.tvChannelId));
  const next = all[(idx + delta + all.length) % all.length];
  playTvChannel(src.id, next.groupId, next.id, null, { showBanner: true });
}

function commitTvDigitJump() {
  clearTimeout(digitCommitTimer);
  const num = Number(ui.tvDigitBuffer);
  ui.tvDigitBuffer = '';
  if (!num) {
    renderPlayerLayer();
    return;
  }
  // Search current playing source first, then all sources
  const curSrc = store.state.tvSources.find((s) => s.id === ui.tvPlayingSourceId);
  const candidates = [
    ...(curSrc ? flattenSourceChannels(curSrc) : []),
    ...store.state.tvSources.flatMap((s) => flattenSourceChannels(s)),
  ];
  const hit = candidates.find((c) => c.number === num);
  if (hit) {
    playTvChannel(hit.sourceId, hit.groupId, hit.id, null, { showBanner: ui.playerOpen });
    if (!ui.playerOpen && ui.route === 'tv') renderStage({ preserveFocus: true });
  } else {
    store.toast(`当前订阅源中未找到 ${num} 号频道`, 'warning');
    if (ui.playerOpen) renderPlayerLayer();
    else if (ui.route === 'tv') renderStage({ preserveFocus: true });
  }
}

// ==================== SEARCH EXECUTION (NON-STEALING DYNAMIC UPDATES) ====================
function triggerSearch(query) {
  ui.searchQuery = query;
  ui.searchSiteFilter = '';
  ui.searchMetaTmdb = searchTmdb(query);
  ui.searchMetaBgm = searchBangumi(query);

  if (store.state.sourcePack && query.trim()) {
    searchCtrl.run(query, store.state.sourcePack, (snap) => {
      ui.searchState = snap;
      if (ui.route === 'search') {
        renderStage({ preserveFocus: true }); // NEVER steals user focus when slow site arrives!
      }
    });
  } else {
    searchCtrl.cancel();
    ui.searchState = null;
    if (ui.route === 'search') renderStage({ preserveFocus: true });
  }
}

// ==================== ACTION DISPATCHER ====================
function handleAction(el) {
  const action = el.dataset.action;
  if (!action) return;
  focus.audio.play('ok');

  switch (action) {
    case 'nav-route':
      if (el.dataset.route === 'search') ui.searchShowKeyboard = true;
      navigateTo(el.dataset.route, {}, { pushStack: false });
      break;
    case 'search-for-work': {
      const q = el.dataset.query || '';
      ui.searchShowKeyboard = false;
      if (!store.state.sourcePack) {
        openOverlay({ type: 'pack-setup', pendingQuery: q });
        return;
      }
      navigateTo('search', {}, { pushStack: ui.route !== 'search' });
      triggerSearch(q);
      break;
    }
    case 'search-toggle-show-kb':
      ui.searchShowKeyboard = !ui.searchShowKeyboard;
      renderStage({ focusId: 'srch-toggle-kb' });
      break;
    case 'open-discover-page':
      ui.discover = {
        mediaType: el.dataset.mediaType === 'movie' ? 'movie' : 'tv',
        genre: el.dataset.genre || 'all',
        sort: 'popularity.desc',
        originRegion: 'all',
        year: '全部年份',
        status: 'all',
      };
      navigateTo('discover', {}, { pushStack: true });
      break;
    case 'open-anime-discover':
      navigateTo('anime-discover', {}, { pushStack: true });
      break;
    case 'set-anime-cal-mode':
      ui.animeCalMode = el.dataset.mode === 'week' ? 'week' : 'day';
      renderStage({ preserveFocus: true });
      break;
    case 'anime-discover-set':
      ui.animeDiscover[el.dataset.field] = el.dataset.value;
      renderStage({ preserveFocus: true });
      break;
    case 'anime-discover-reset':
      ui.animeDiscover = { season: '全部季度', tag: '全部题材', sort: 'rank.asc' };
      renderStage({ focusId: 'adisc-s-0' });
      break;
    case 'go-back':
      goBackRoute();
      break;
    case 'open-work':
      navigateTo('work', { workId: el.dataset.workId });
      break;
    case 'open-person':
      navigateTo('person', { personId: el.dataset.personId });
      break;
    case 'toggle-work-fav': {
      const fid = focus.currentId;
      store.toggleWorkFavorite(el.dataset.workId);
      renderStage({ preserveFocus: true });
      requestAnimationFrame(() => {
        const btn = fid ? document.querySelector(`[data-focus-id="${CSS.escape(fid)}"]`) : null;
        if (btn) btn.classList.add('tv-heart-pop');
      });
      break;
    }
    case 'toggle-source-fav': {
      const fid = focus.currentId;
      store.toggleSourceFavorite(el.dataset.entryId);
      renderOverlayLayer({ focusId: fid });
      requestAnimationFrame(() => {
        const btn = fid ? document.querySelector(`[data-focus-id="${CSS.escape(fid)}"]`) : null;
        if (btn) btn.classList.add('tv-heart-pop');
      });
      break;
    }
    case 'remove-source-fav':
      store.toggleSourceFavorite(el.dataset.entryId);
      renderStage({ preserveFocus: true });
      break;
    case 'open-still-preview':
      openOverlay({ type: 'still-preview', workId: el.dataset.workId, stillIdx: Number(el.dataset.stillIdx) || 0 }, { focusId: 'still-next' });
      break;
    case 'still-step':
      if (ui.overlay?.type === 'still-preview') {
        const work = findWorkById(ui.overlay.workId);
        const len = work?.stills?.length || 1;
        ui.overlay.stillIdx = (Number(ui.overlay.stillIdx || 0) + (Number(el.dataset.delta) || 1) + len) % len;
        renderOverlayLayer({ focusId: focus.currentId });
      }
      break;
    case 'still-go-search': {
      const q = el.dataset.query || '';
      closeOverlay();
      navigateTo('search', {}, { pushStack: true, focusId: 'kb-0' });
      triggerSearch(q);
      break;
    }
    case 'ep-chunk':
      if (ui.overlay && (ui.overlay.type === 'vod-picker' || ui.overlay.type === 'vod-episodes')) {
        ui.overlay.epChunkIdx = Number(el.dataset.chunkIdx) || 0;
        renderOverlayLayer({ focusId: el.dataset.focusId });
      }
      break;
    case 'ep-toggle-reverse':
      if (ui.overlay && (ui.overlay.type === 'vod-picker' || ui.overlay.type === 'vod-episodes')) {
        ui.overlay.epReverse = !ui.overlay.epReverse;
        renderOverlayLayer({ focusId: el.dataset.focusId });
      }
      break;
    case 'resume-history': {
      const rec = store.state.history.find((h) => h.key === el.dataset.historyKey);
      if (rec) startVodPlayback({ entryId: rec.entryId, lineId: rec.lineId, ep: rec.ep, startPosSec: rec.positionSec });
      break;
    }
    case 'set-anime-day':
      ui.animeWeekday = el.dataset.day;
      ui.animeCalMode = 'day';
      renderStage({ preserveFocus: true });
      break;
    case 'switch-drama-hero': {
      ui.dramaHeroIdx = Number(el.dataset.heroIdx) || 0;
      renderStage({ preserveFocus: true });
      const copyEl = document.querySelector('.cinema-hero-copy');
      if (copyEl) {
        copyEl.classList.remove('is-hero-crossfade');
        void copyEl.offsetWidth;
        copyEl.classList.add('is-hero-crossfade');
      }
      break;
    }
    case 'detail-set-eptab':
      ui.detailEpTab = el.dataset.tab || 'main';
      renderStage({ preserveFocus: true });
      break;
    case 'discover-set':
      ui.discover[el.dataset.field] = el.dataset.value;
      if (el.dataset.field === 'mediaType') {
        ui.discover.genre = 'all';
        ui.discover.status = 'all';
      }
      renderStage({ preserveFocus: true });
      break;
    case 'discover-reset':
      ui.discover = { mediaType: ui.discover.mediaType === 'movie' ? 'movie' : 'tv', genre: 'all', sort: 'popularity.desc', originRegion: 'all', year: '全部年份', status: 'all' };
      renderStage({ focusId: 'disc-g-0' });
      break;
    case 'open-source-picker': {
      const w = findWorkById(el.dataset.workId);
      if (!store.state.sourcePack) {
        openOverlay({ type: 'pack-setup', pendingQuery: w?.title || '' });
        return;
      }
      openOverlay({ type: 'vod-picker', workId: el.dataset.workId, workTitle: w?.title || '', highlightEp: Number(el.dataset.ep) || 1 });
      break;
    }
    case 'open-entry-lines':
      openOverlay({ type: 'vod-picker', entryId: el.dataset.entryId, selectedEntryId: el.dataset.entryId });
      break;
    case 'vp-select-entry':
      if (ui.overlay?.type === 'vod-picker') {
        ui.overlay.selectedEntryId = el.dataset.entryId;
        ui.overlay.selectedLineId = null;
        ui.overlay.epChunkIdx = null;
        renderOverlayLayer({ focusId: el.dataset.focusId });
      }
      break;
    case 'vp-select-line':
      if (ui.overlay?.type === 'vod-picker') {
        ui.overlay.selectedLineId = el.dataset.lineId;
        ui.overlay.epChunkIdx = null;
        renderOverlayLayer({ focusId: el.dataset.focusId });
      }
      break;
    case 'vp-play-episode': {
      const ov = ui.overlay;
      const entries = ov.entryId ? [findSourceEntryById(ov.entryId)] : VOD_SOURCE_ENTRIES.filter((e) => e.workId === ov.workId);
      const entry = entries.find((e) => e.entryId === ov.selectedEntryId) || entries[0];
      const line = entry?.lines.find((l) => l.id === ov.selectedLineId) || entry?.lines[0];
      const ep = Number(el.dataset.ep) || 1;
      closeOverlay();
      if (entry && line) startVodPlayback({ entryId: entry.entryId, lineId: line.id, ep, startPosSec: 0 });
      break;
    }

    // ---- LIVE ----
    case 'live-switch-room':
      startLivePlayback(el.dataset.roomId);
      if (el.dataset.closeAfter === 'true') closeOverlay();
      if (ui.playerOpen) renderPlayerLayer({ focusId: focus.currentId });
      else renderStage({ preserveFocus: true });
      break;
    case 'live-room-open':
      if (el.dataset.roomId !== ui.liveRoomId || !player.state.active || player.state.mode !== 'live') {
        startLivePlayback(el.dataset.roomId);
      }
      openFullscreenPlayer('live', 'pl-live-rooms');
      break;
    case 'open-live-platform':
      ui.section = 'live';
      ui.livePlatformId = el.dataset.platformId || ui.livePlatformId || 'douyu';
      ui.liveParentCatId = '';
      ui.liveSelectedCatId = '';
      navigateTo('live-platform', {}, { pushStack: true });
      break;
    case 'live-platform-filter-cat':
      ui.liveSelectedCatId = el.dataset.catId || '';
      renderStage({ preserveFocus: true });
      break;
    case 'live-select-platform':
      ui.livePlatformId = el.dataset.platformId;
      ui.liveParentCatId = '';
      ui.liveSelectedCatId = '';
      renderStage({ preserveFocus: true });
      break;
    case 'live-select-parent':
      ui.liveParentCatId = el.dataset.parentId;
      ui.liveSelectedCatId = '';
      renderStage({ preserveFocus: true });
      break;
    case 'live-filter-cat': {
      const hit = LIVE_ROOMS.find((r) => r.categoryId === el.dataset.catId);
      if (hit) {
        startLivePlayback(hit.id);
        renderStage({ preserveFocus: true });
      } else {
        store.toast('已切换到该分区（当前演示房列表均支持原位切播）', 'info');
      }
      break;
    }
    case 'enter-live-fullscreen':
      if (!player.state.active || player.state.mode !== 'live') {
        startLivePlayback(ui.liveRoomId, ui.liveLineId);
      }
      openFullscreenPlayer('live', 'pl-live-rooms');
      break;
    case 'open-live-lines':
      openOverlay({ type: 'live-lines' });
      break;
    case 'open-live-rooms-drawer':
      openOverlay({ type: 'live-rooms' });
      break;
    case 'live-switch-line':
      startLivePlayback(ui.liveRoomId, el.dataset.lineId);
      closeOverlay();
      if (ui.playerOpen) renderPlayerLayer();
      break;
    case 'live-retry':
      startLivePlayback(ui.liveRoomId, ui.liveLineId);
      break;
    case 'live-back-live':
      store.toast('已同步回到最新直播时刻', 'info');
      break;
    case 'open-deferred-platforms':
      openOverlay({ type: 'deferred-live' });
      break;

    // ---- TV (IPTV) ----
    case 'tv-select-source': {
      ui.tvSourceId = el.dataset.sourceId;
      const src = store.state.tvSources.find((s) => s.id === ui.tvSourceId);
      ui.tvGroupId = src?.groups?.[0]?.id || '';
      renderStage({ preserveFocus: true });
      break;
    }
    case 'tv-select-group':
      ui.tvGroupId = el.dataset.groupId;
      renderStage({ preserveFocus: true });
      break;
    case 'tv-play-channel':
      playTvChannel(el.dataset.sourceId, el.dataset.groupId, el.dataset.channelId, null, { showBanner: ui.playerOpen });
      if (el.dataset.closeAfter === 'true') closeOverlay();
      if (!ui.playerOpen) renderStage({ preserveFocus: true });
      else renderPlayerLayer();
      break;
    case 'tv-channel-open':
      if (el.dataset.channelId !== ui.tvChannelId || el.dataset.sourceId !== ui.tvPlayingSourceId) {
        playTvChannel(el.dataset.sourceId, el.dataset.groupId, el.dataset.channelId);
      }
      openFullscreenPlayer('tv', 'pl-tv-channels');
      ui.playerOsdVisible = false;
      renderPlayerLayer();
      break;
    case 'open-tv-source-manager':
      openOverlay({ type: 'tv-source-manager' });
      break;
    case 'enter-tv-fullscreen':
      openFullscreenPlayer('tv', 'pl-tv-channels');
      ui.playerOsdVisible = false; // Clean fullscreen view immediately!
      renderPlayerLayer();
      break;
    case 'open-tv-channel-drawer':
      openOverlay({ type: 'tv-channels', sourceId: ui.tvPlayingSourceId, groupId: ui.tvGroupId }, { focusId: `tvd-ch-${ui.tvChannelId}` });
      break;
    case 'tvd-select-source': {
      const src = store.state.tvSources.find((s) => s.id === el.dataset.sourceId);
      ui.overlay.sourceId = el.dataset.sourceId;
      ui.overlay.groupId = src?.groups?.[0]?.id || '';
      renderOverlayLayer({ focusId: el.dataset.focusId });
      break;
    }
    case 'tvd-select-group':
      ui.overlay.groupId = el.dataset.groupId;
      renderOverlayLayer({ focusId: el.dataset.focusId });
      break;
    case 'open-tv-lines-drawer':
      openOverlay({ type: 'tv-lines' });
      break;
    case 'tv-switch-line':
      playTvChannel(ui.tvPlayingSourceId, ui.tvGroupId, ui.tvChannelId, el.dataset.lineId);
      closeOverlay();
      break;
    case 'tv-step-channel':
      stepTvChannel(Number(el.dataset.delta) || 1);
      break;
    case 'tv-refresh-source':
      store.refreshTvSource(el.dataset.sourceId, { simulateFail: false }, () => {
        if (ui.overlay?.type === 'tv-source-manager') renderOverlayLayer({ focusId: focus.currentId });
        renderStage({ preserveFocus: !ui.overlay });
      });
      if (ui.overlay?.type === 'tv-source-manager') renderOverlayLayer({ focusId: focus.currentId });
      break;
    case 'tv-refresh-fail':
      store.refreshTvSource(el.dataset.sourceId, { simulateFail: true }, () => {
        if (ui.overlay?.type === 'tv-source-manager') closeOverlay();
        renderStage({ preserveFocus: true });
      });
      if (ui.overlay?.type === 'tv-source-manager') renderOverlayLayer({ focusId: focus.currentId });
      break;
    case 'open-add-tv-source':
      openOverlay({ type: 'add-tv-source' });
      break;
    case 'submit-tv-source': {
      const name = document.getElementById('inp-tv-name')?.value || '';
      const url = document.getElementById('inp-tv-url')?.value || '';
      const res = store.addTvSource({ name, url });
      if (!res.ok) {
        ui.overlay.error = res.error;
        renderOverlayLayer({ focusId: 'cfg-tv-add' });
      } else {
        closeOverlay();
        ui.tvSourceId = res.source.id;
        ui.tvGroupId = res.source.groups[0]?.id || '';
        renderStage();
        if (ui.route === 'tv') restoreLastSuccessOrFirstTv();
      }
      break;
    }
    case 'submit-tv-source-bad': {
      const res = store.addTvSource({ name: '坏源测试', url: 'https://bad.invalid/fail.m3u' });
      ui.overlay.error = res.error;
      renderOverlayLayer({ focusId: 'cfg-tv-add' });
      break;
    }

    // ---- FULLSCREEN PLAYER ACTIONS ----
    case 'player-toggle-play':
      player.togglePlay();
      renderPlayerLayer({ focusId: focus.currentId });
      scheduleOsdAutoHide();
      break;
    case 'player-gesture-play':
      player.triggerGesturePlay();
      break;
    case 'player-retry':
      if (player.state.mode === 'vod' && ui.vodContext) startVodPlayback(ui.vodContext);
      else if (player.state.mode === 'live') startLivePlayback(ui.liveRoomId, ui.liveLineId);
      else if (player.state.mode === 'tv') playTvChannel(ui.tvPlayingSourceId, ui.tvGroupId, ui.tvChannelId, ui.tvLineId);
      break;
    case 'vod-prev-ep':
    case 'vod-next-ep': {
      const entry = findSourceEntryById(ui.vodContext?.entryId);
      const line = entry?.lines.find((l) => l.id === ui.vodContext?.lineId);
      if (!line) return;
      const targetEp = ui.vodContext.ep + (action === 'vod-next-ep' ? 1 : -1);
      if (line.episodes.some((e) => e.ep === targetEp)) {
        if (ui.overlay) closeOverlay();
        startVodPlayback({ entryId: entry.entryId, lineId: line.id, ep: targetEp, startPosSec: 0 });
      } else {
        store.toast(action === 'vod-next-ep' ? '已是最后一集' : '已是第一集', 'info');
      }
      break;
    }
    case 'open-vod-episodes':
      openOverlay({ type: 'vod-episodes' });
      break;
    case 'open-vod-lines':
      openOverlay({ type: 'vod-lines' });
      break;
    case 'open-vod-tracks':
      openOverlay({ type: 'vod-tracks' });
      break;
    case 'open-danmaku-settings':
      openOverlay({ type: 'danmaku-settings' });
      break;
    case 'open-video-settings':
      openOverlay({ type: 'video-settings' });
      break;
    case 'set-audio-track':
      player.setAudioTrack(el.dataset.val);
      renderOverlayLayer({ focusId: el.dataset.focusId });
      renderPlayerLayer();
      break;
    case 'set-sub-track':
      player.setSubtitleTrack(el.dataset.val);
      renderOverlayLayer({ focusId: el.dataset.focusId });
      renderPlayerLayer();
      break;
    case 'set-danmaku-opt':
      player.setDanmakuOption(el.dataset.key, Number(el.dataset.val));
      renderOverlayLayer({ focusId: el.dataset.focusId });
      renderPlayerLayer();
      break;
    case 'set-aspect':
      player.setAspect(el.dataset.val);
      renderOverlayLayer({ focusId: el.dataset.focusId });
      renderPlayerLayer();
      break;
    case 'set-quality':
      player.setQualityPref(el.dataset.val);
      renderOverlayLayer({ focusId: el.dataset.focusId });
      renderPlayerLayer();
      break;
    case 'set-speed-exact':
      player.setSpeed(Number(el.dataset.val));
      renderOverlayLayer({ focusId: el.dataset.focusId });
      renderPlayerLayer();
      break;
    case 'toggle-live-chat':
      ui.liveChatOpen = !ui.liveChatOpen;
      if (ui.liveChatOpen) startLiveChatTicker();
      else stopLiveChatTicker();
      renderPlayerLayer({ focusId: 'pl-live-chat' });
      scheduleOsdAutoHide();
      break;
    case 'open-vod-more':
      openOverlay({ type: 'video-settings' });
      break;
    case 'vod-switch-line': {
      const entry = findSourceEntryById(ui.vodContext?.entryId);
      const nextLine = entry?.lines.find((l) => l.id === el.dataset.lineId);
      if (!entry || !nextLine) return;
      const curPos = player.state.positionSec;
      closeOverlay();
      if (nextLine.exactEpisodeMap === false && !nextLine.wholeSeasonPlaceholder) {
        // Ambiguous episode mapping -> user chooses episode!
        openOverlay({ type: 'vod-episodes', lineId: nextLine.id, promptReason: '该线路集数编排不同，请手动选择对应集数' });
      } else {
        startVodPlayback({ entryId: entry.entryId, lineId: nextLine.id, ep: ui.vodContext.ep, startPosSec: nextLine.seekable ? curPos : 0 });
      }
      break;
    }
    case 'vod-pick-ep-play': {
      const entryId = ui.vodContext?.entryId;
      const lineId = el.dataset.lineId || ui.vodContext?.lineId;
      const ep = Number(el.dataset.ep) || 1;
      closeOverlay();
      startVodPlayback({ entryId, lineId, ep, startPosSec: 0 });
      break;
    }
    case 'vod-cycle-speed': {
      const rates = [1, 1.25, 1.5, 2, 0.75];
      const next = rates[(rates.indexOf(player.state.speedRate) + 1) % rates.length];
      player.setSpeed(next);
      if (ui.overlay?.type === 'video-settings') {
        renderOverlayLayer({ focusId: focus.currentId });
        renderPlayerLayer();
      } else {
        renderPlayerLayer({ focusId: 'pl-speed' });
        scheduleOsdAutoHide();
      }
      break;
    }
    case 'player-toggle-sub':
      player.toggleSubtitles();
      if (ui.overlay?.type === 'vod-tracks') renderOverlayLayer({ focusId: focus.currentId });
      else renderPlayerLayer({ focusId: focus.currentId });
      break;
    case 'player-toggle-danmaku':
      player.toggleDanmaku();
      if (ui.overlay?.type === 'danmaku-settings') {
        renderOverlayLayer({ focusId: 'dm-toggle' });
        renderPlayerLayer();
      } else {
        renderPlayerLayer({ focusId: 'pl-dm-cfg' });
        scheduleOsdAutoHide();
      }
      break;
    case 'player-toggle-mute':
      player.toggleMute();
      renderPlayerLayer({ focusId: 'pl-mute' });
      break;
    case 'player-sim-end':
      if (ui.overlay) closeOverlay();
      player.simulateEndNow();
      break;
    case 'player-sim-buffer':
      closeOverlay();
      player.simulateBuffering(2400);
      break;
    case 'open-stats-modal':
      openOverlay({ type: 'stats' });
      break;
    case 'exit-fullscreen-player':
      exitFullscreenPlayer();
      break;

    // ---- SEARCH ----
    case 'search-toggle-kb':
      ui.searchKbMode = ui.searchKbMode === '26' ? 't9' : '26';
      renderStage({ focusId: 'kb-mode' });
      break;
    case 'search-key':
      triggerSearch((ui.searchQuery || '') + el.dataset.key);
      break;
    case 'search-backspace':
      triggerSearch((ui.searchQuery || '').slice(0, -1));
      break;
    case 'search-clear':
      triggerSearch('');
      break;
    case 'search-pick-suggestion':
      if (ui.overlay) closeOverlay();
      if (ui.route !== 'search') navigateTo('search', {}, { pushStack: false });
      triggerSearch(el.dataset.query || '');
      break;
    case 'search-run-vod':
      triggerSearch(ui.searchQuery || '潮汐之镜');
      break;
    case 'search-filter-site':
      ui.searchSiteFilter = el.dataset.siteId || '';
      renderStage({ preserveFocus: true });
      break;
    case 'open-lan-qr':
      openOverlay({ type: 'lan-qr' });
      break;
    case 'lan-push-text': {
      const txt = el.dataset.text || '';
      closeOverlay();
      if (ui.route !== 'search') navigateTo('search', {}, { pushStack: false });
      store.toast(`已收到局域网手机发送的片名：「${txt}」`, 'success');
      triggerSearch(txt);
      break;
    }

    // ---- LIBRARY ----
    case 'lib-set-tab':
      ui.libraryTab = el.dataset.tab;
      renderStage({ focusId: `lib-tab-${ui.libraryTab}` });
      break;
    case 'delete-history-item':
      store.deleteHistoryItem(el.dataset.historyKey);
      renderStage({ preserveFocus: true });
      break;
    case 'open-confirm-clear-history':
      openOverlay({ type: 'confirm-clear-history' });
      break;
    case 'confirm-clear-history':
      store.clearAllHistory();
      closeOverlay();
      renderStage({ focusId: 'lib-tab-history' });
      break;

    // ---- SETTINGS & AUTH & CAST RECEIVER ----
    case 'settings-select-section':
      ui.settingsSection = el.dataset.section;
      renderStage({ focusId: el.dataset.focusId });
      break;
    case 'toggle-theme':
      store.toggleTheme();
      syncDockChrome();
      renderLabDrawer();
      renderStage({ preserveFocus: true });
      break;
    case 'set-theme-explicit':
      store.setTheme(el.dataset.themeVal === 'light' ? 'light' : 'dark');
      syncDockChrome();
      renderLabDrawer();
      renderStage({ preserveFocus: true });
      break;
    case 'toggle-reduced-motion': {
      const next = !store.state.reducedMotion;
      store.setReducedMotion(next);
      renderLabDrawer();
      const sw = el.querySelector('.tv-switch');
      if (sw) sw.classList.toggle('is-on', next);
      else renderStage({ preserveFocus: true });
      break;
    }
    case 'toggle-sound-fx': {
      focus.audio.enabled = !focus.audio.enabled;
      const sw = el.querySelector('.tv-switch');
      if (sw) sw.classList.toggle('is-on', focus.audio.enabled);
      else renderStage({ preserveFocus: true });
      break;
    }
    case 'toggle-auto-next': {
      const next = !store.state.autoNextEpisode;
      store.setAutoNextEpisode(next);
      if (ui.overlay?.type === 'video-settings') {
        const sw = el.querySelector('.tv-switch');
        if (sw) sw.classList.toggle('is-on', next);
        else renderOverlayLayer({ focusId: focus.currentId });
      } else if (ui.playerOpen) {
        renderPlayerLayer({ focusId: 'pl-auto' });
        scheduleOsdAutoHide();
      } else {
        const sw = el.querySelector('.tv-switch');
        if (sw) sw.classList.toggle('is-on', next);
        else renderStage({ preserveFocus: true });
      }
      break;
    }
    case 'toggle-stats-always': {
      const next = !store.state.statsAlwaysOn;
      store.setStatsAlwaysOn(next);
      if (ui.overlay?.type === 'stats' || ui.overlay?.type === 'video-settings') {
        const sw = el.querySelector('.tv-switch');
        if (sw) sw.classList.toggle('is-on', next);
        else renderOverlayLayer({ focusId: focus.currentId });
        renderPlayerLayer();
      } else {
        const sw = el.querySelector('.tv-switch');
        if (sw) sw.classList.toggle('is-on', next);
        else renderStage({ preserveFocus: true });
      }
      break;
    }
    case 'open-tmdb-setup':
      openOverlay({ type: 'tmdb-setup' });
      break;
    case 'save-tmdb-demo':
      store.updateTmdbConfig({ apiKey: 'demo_tmdb_key_irisoptic_2026' });
      store.toast('已配置演示 TMDB Key，自动加载追剧片单', 'success');
      closeOverlay();
      navigateTo('drama', {}, { pushStack: false });
      break;
    case 'save-tmdb-custom': {
      const k = document.getElementById('inp-tmdb-key')?.value || '';
      const a = document.getElementById('inp-tmdb-api')?.value || '';
      const i = document.getElementById('inp-tmdb-img')?.value || '';
      store.updateTmdbConfig({ apiKey: k, apiBase: a, imageBase: i });
      store.toast('已保存 TMDB 配置', 'success');
      closeOverlay();
      renderStage();
      break;
    }
    case 'open-bgm-setup':
      openOverlay({ type: 'bgm-setup' });
      break;
    case 'save-bgm-config': {
      const u = document.getElementById('inp-bgm-url')?.value || '';
      store.updateBangumiConfig({ accelBase: u });
      store.toast('已保存 Bangumi 独立加速源', 'success');
      closeOverlay();
      renderStage({ preserveFocus: true });
      break;
    }
    case 'open-pack-setup':
      openOverlay({ type: 'pack-setup', pendingQuery: el.dataset.pendingQuery || '' });
      break;
    case 'install-pack-submit': {
      const url = document.getElementById('inp-pack-url')?.value || 'https://demo.irisoptic.local/source-pack/v1/manifest.json';
      const pendingQ = ui.overlay?.pendingQuery || '';
      const res = store.installSourcePack(url);
      if (!res.ok) {
        ui.overlay.error = res.error;
        renderOverlayLayer({ focusId: 'cfg-pack-ok' });
      } else {
        store.toast('点播源包已激活', 'success');
        closeOverlay();
        if (pendingQ) {
          navigateTo('search', {}, { pushStack: false });
          triggerSearch(pendingQ);
        } else {
          renderStage({ preserveFocus: true });
        }
      }
      break;
    }
    case 'install-pack-bad': {
      const res = store.installSourcePack('https://bad.invalid/404.json');
      ui.overlay.error = res.error;
      renderOverlayLayer({ focusId: 'cfg-pack-ok' });
      break;
    }
    case 'open-pan-auth':
      ui.pendingAuthContinuation = null;
      openOverlay({ type: 'pan-auth', panId: el.dataset.panId, qrSeed: 1, qrExpired: false });
      break;
    case 'pan-auth-expire':
      if (ui.overlay?.type === 'pan-auth') {
        ui.overlay.qrExpired = true;
        renderOverlayLayer({ focusId: 'pan-refresh' });
      }
      break;
    case 'pan-auth-refresh':
      if (ui.overlay?.type === 'pan-auth') {
        ui.overlay.qrExpired = false;
        ui.overlay.qrSeed = (ui.overlay.qrSeed || 1) + 1;
        renderOverlayLayer({ focusId: 'pan-confirm' });
      }
      break;
    case 'pan-auth-neterr':
      store.toast('网络连接超时，未修改原凭据与选集，请重试', 'error');
      break;
    case 'pan-auth-succeed': {
      const panId = el.dataset.panId;
      store.setPanCreds(panId, { status: 'valid', accountLabel: `演示账号 · ${panId.toUpperCase()}_TV`, method: 'TV 扫码授权' });
      store.toast('网盘授权成功', 'success');
      const cont = ui.pendingAuthContinuation;
      ui.pendingAuthContinuation = null;
      closeOverlay();
      if (cont) {
        if (cont.wholeSeason) {
          // Whole-season placeholder -> expand episodes for user selection!
          openOverlay({ type: 'vod-picker', entryId: cont.entryId, selectedEntryId: cont.entryId, selectedLineId: cont.lineId });
        } else {
          startVodPlayback(cont);
        }
      } else {
        renderStage({ preserveFocus: true });
      }
      break;
    }
    case 'pan-clear-creds':
      store.clearPanCreds(el.dataset.panId);
      renderStage({ preserveFocus: true });
      break;
    case 'pan-cleanup-temp':
      store.cleanupPanTemp(el.dataset.panId);
      renderStage({ preserveFocus: true });
      break;
    case 'toggle-receiver': {
      const next = !store.state.cast.receiverEnabled;
      store.setReceiverEnabled(next);
      store.toast(next ? '已开启 TV 投屏接收' : '已关闭 TV 投屏接收', 'info');
      const sw = el.querySelector('.tv-switch');
      if (sw) sw.classList.toggle('is-on', next);
      else renderStage({ preserveFocus: true });
      break;
    }
    case 'sim-receive-vod':
      if (!store.state.cast.receiverEnabled) {
        store.toast('请先在设置中开启 TV 投屏接收', 'warning');
        return;
      }
      ui.labOpen = false;
      renderLabDrawer();
      store.simulateIncomingCast({ senderName: 'Android 手机', title: '潮汐之镜 · 第04集', subtitle: '点播投屏接管 · 进度 20:45 · 4K HDR' });
      break;
    case 'sim-receive-tv':
      if (!store.state.cast.receiverEnabled) {
        store.toast('请先在设置中开启 TV 投屏接收', 'warning');
        return;
      }
      ui.labOpen = false;
      renderLabDrawer();
      store.simulateIncomingCast({ senderName: 'Android 手机', title: '01 · CCTV-1 综合', subtitle: '电视频道直播时刻起播 · 公网高清源 A' });
      break;
    case 'stop-incoming-cast':
      store.stopIncomingCast();
      focus.popTrap({ restoreFocus: true });
      store.toast('已停止投屏接收', 'info');
      break;
    case 'preset-fresh':
      store.resetPreset('fresh');
      ui.labOpen = false;
      renderLabDrawer();
      navigateTo('drama', {}, { pushStack: false });
      break;
    case 'preset-demo':
      store.resetPreset('demo');
      ui.labOpen = false;
      renderLabDrawer();
      navigateTo('drama', {}, { pushStack: false });
      break;
    case 'lab-lan-push':
      ui.labOpen = false;
      renderLabDrawer();
      navigateTo('search', {}, { pushStack: false });
      store.toast('已模拟手机扫码发送冷门词：「Frieren 葬送的芙莉莲」', 'success');
      triggerSearch('Frieren 葬送的芙莉莲');
      break;
    case 'toggle-lab':
      ui.labOpen = !ui.labOpen;
      renderLabDrawer();
      break;
    case 'close-overlay':
      closeOverlay();
      break;
    case 'toast-undo': {
      const t = store.state.toasts.find((x) => x.id === el.dataset.toastId);
      if (t?.undoAction?.run) {
        t.undoAction.run();
        store.dismissToast(t.id);
        renderStage({ preserveFocus: true });
      }
      break;
    }
  }
}

// ==================== GLOBAL REMOTE KEYBOARD & POINTER WIRING ====================
function dispatchKey(key, isRepeat = false) {
  if (key === 'F2') {
    ui.labOpen = !ui.labOpen;
    renderLabDrawer();
    return;
  }

  // Incoming cast takeover trap
  if (store.state.cast.incomingTakeover) {
    if (key === 'Escape' || key === 'Backspace' || key === 'Enter') {
      store.stopIncomingCast();
      focus.popTrap({ restoreFocus: true });
    }
    return;
  }

  // Allow typing inside modal text inputs unless pressing Escape/ArrowUp/ArrowDown
  const activeTag = document.activeElement?.tagName;
  if ((activeTag === 'INPUT' || activeTag === 'TEXTAREA') && !['ArrowUp', 'ArrowDown', 'Escape', 'Enter'].includes(key)) {
    return;
  }

  // Fullscreen Player Remote Rules (strictly per docs/player-behavior-proposal.md)
  if (ui.playerOpen && !ui.overlay) {
    if (key === 'Escape' || key === 'Backspace') {
      focus.audio.play('back');
      if (ui.playerOsdVisible) {
        setPlayerOsdVisible(false);
      } else {
        exitFullscreenPlayer();
      }
      return;
    }

    // TV Mode: digits 0-9 jump channels when reliable numbers exist!
    if (player.state.mode === 'tv' && /^[0-9]$/.test(key)) {
      if (ui.tvDigitBuffer.length < 4) {
        ui.tvDigitBuffer += key;
        renderPlayerLayer();
        clearTimeout(digitCommitTimer);
        digitCommitTimer = setTimeout(commitTvDigitJump, 1200);
      }
      return;
    }

    if (player.state.mode === 'tv' && ui.tvDigitBuffer && key === 'Enter') {
      commitTvDigitJump();
      return;
    }

    // Controls hidden -> OK opens OSD focusing primary action; TV Up/Down surfs channels!
    if (!ui.playerOsdVisible) {
      if (key === 'Enter') {
        if (player.state.phase === 'gesture_required') {
          player.triggerGesturePlay();
          return;
        }
        if (player.state.phase === 'error') {
          const btn = focus.currentEl;
          if (btn) handleAction(btn);
          return;
        }
        const primary = player.state.mode === 'tv' ? 'pl-tv-channels' : player.state.mode === 'live' ? 'pl-live-rooms' : 'pl-play';
        setPlayerOsdVisible(true, { focusId: primary });
        scheduleOsdAutoHide();
        return;
      }
      if (player.state.mode === 'tv' && (key === 'ArrowUp' || key === 'ArrowDown')) {
        stepTvChannel(key === 'ArrowUp' ? -1 : 1);
        return;
      }
      return;
    }

    // Controls visible: VOD Left/Right seeks ONLY when timeline seek bar itself is focused!
    scheduleOsdAutoHide();
    if (player.state.mode === 'vod' && focus.currentId === 'vod-seek-bar' && (key === 'ArrowLeft' || key === 'ArrowRight')) {
      const ok = player.seekDelta(key === 'ArrowRight' ? 15 : -15);
      if (!ok) store.toast('当前线路不支持拖动进度', 'warning');
      return;
    }
  }

  // TV home stage numeric 0-9 channel jump (instant living-room channel zapping!)
  if (!ui.playerOpen && !ui.overlay && ui.route === 'tv' && store.state.tvSources.length) {
    if (/^[0-9]$/.test(key)) {
      if (ui.tvDigitBuffer.length < 4) {
        ui.tvDigitBuffer += key;
        renderStage({ preserveFocus: true });
        clearTimeout(digitCommitTimer);
        digitCommitTimer = setTimeout(commitTvDigitJump, 1200);
      }
      return;
    }
    if (ui.tvDigitBuffer && key === 'Enter') {
      commitTvDigitJump();
      return;
    }
  }

  // Standard 4-way D-Pad / OK / Back across stage, top dock, overlays, and OSD
  if (key === 'ArrowUp') focus.move('up', isRepeat);
  else if (key === 'ArrowDown') focus.move('down', isRepeat);
  else if (key === 'ArrowLeft') focus.move('left', isRepeat);
  else if (key === 'ArrowRight') focus.move('right', isRepeat);
  else if (key === 'Enter') {
    if (focus.currentEl) {
      if (focus.currentEl.tagName === 'INPUT' || focus.currentEl.tagName === 'TEXTAREA') {
        focus.currentEl.classList.add('is-editing');
        focus.currentEl.focus();
        focus.currentEl.addEventListener('blur', () => focus.currentEl?.classList.remove('is-editing'), { once: true });
      } else {
        handleAction(focus.currentEl);
      }
    }
  } else if (key === 'Escape' || key === 'Backspace') {
    focus.audio.play('back');
    if (ui.overlay) {
      closeOverlay();
    } else if (ui.route === 'search' && ui.searchQuery && key === 'Backspace') {
      triggerSearch(ui.searchQuery.slice(0, -1));
    } else {
      goBackRoute();
    }
  }
}

document.addEventListener('keydown', (e) => {
  const activeEl = document.activeElement;
  const activeTag = activeEl?.tagName;
  if (activeTag === 'INPUT' || activeTag === 'TEXTAREA') {
    if (e.key === 'ArrowUp' || e.key === 'ArrowDown' || e.key === 'Escape') {
      activeEl.classList.remove('is-editing');
      activeEl.blur();
      e.preventDefault();
      if (e.key !== 'Escape') dispatchKey(e.key, e.repeat);
    }
    return;
  }
  if ((e.key === 'u' || e.key === 'U') && store.state.toasts.some((t) => t.undoAction)) {
    const undoBtn = document.querySelector('#tv-toast-layer [data-action="toast-undo"]');
    if (undoBtn) {
      e.preventDefault();
      handleAction(undoBtn);
      return;
    }
  }
  const tracked = ['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight', 'Enter', 'Escape', 'Backspace', 'F2'];
  const isDigitInTv =
    !ui.overlay &&
    ((ui.playerOpen && player.state.mode === 'tv') || (!ui.playerOpen && ui.route === 'tv')) &&
    /^[0-9]$/.test(e.key);
  if (tracked.includes(e.key) || isDigitInTv) {
    e.preventDefault();
    dispatchKey(e.key, e.repeat);
  }
});

// Subtle pointer-hover focus sync on desktop review (only fires after real mouse movement!)
let lastPointerPos = { x: -1, y: -1 };
document.addEventListener('pointermove', (e) => {
  if (Math.hypot(e.clientX - lastPointerPos.x, e.clientY - lastPointerPos.y) < 4) return;
  lastPointerPos = { x: e.clientX, y: e.clientY };
  const el = e.target.closest('[data-focusable="true"]');
  if (!el || el === focus.currentEl) return;
  const trap = focus.getActiveTrap();
  if (trap && !trap.container.contains(el)) return;
  if (!trap && (ui.playerOpen || ui.overlay)) return;
  focus.focusElement(el, { silent: true, scroll: false });
});

// Mouse click support (for convenient review alongside pure D-pad)
document.addEventListener('click', (e) => {
  const remoteBtn = e.target.closest('[data-remote-key]');
  if (remoteBtn) {
    dispatchKey(remoteBtn.dataset.remoteKey, false);
    return;
  }
  const trigger = e.target.closest('#tv-lab-trigger');
  if (trigger) {
    ui.labOpen = !ui.labOpen;
    renderLabDrawer();
    return;
  }
  const act = e.target.closest('[data-action]');
  if (act) {
    if (act.dataset.focusable === 'true') {
      focus.focusElement(act, { silent: true, scroll: false });
    }
    handleAction(act);
    return;
  }
  // Clicking the video surface inside fullscreen player toggles OSD cleanly (for desktop/tablet!)
  if (
    ui.playerOpen &&
    !ui.overlay &&
    e.target.closest('.player-video-pane') &&
    !e.target.closest('.player-dock-island') &&
    !e.target.closest('.player-timeline-float') &&
    !e.target.closest('.player-center-orbs') &&
    !e.target.closest('.player-osd-top') &&
    !e.target.closest('.player-center-card')
  ) {
    const primary = player.state.mode === 'tv' ? 'pl-tv-channels' : player.state.mode === 'live' ? 'pl-live-rooms' : 'pl-play';
    setPlayerOsdVisible(!ui.playerOsdVisible, { focusId: !ui.playerOsdVisible ? primary : null });
    scheduleOsdAutoHide();
  }
});

// Scroll depth fades backdrop gently & adds crisp dock separation
document.getElementById('tv-stage')?.addEventListener('scroll', (e) => {
  const deep = e.target.scrollTop > 120;
  document.getElementById('tv-app')?.classList.toggle('is-deep-scroll', deep);
});

// ==================== TABLET TOUCH & GESTURE SUPPORT (COEXISTS WITH TV D-PAD!) ====================
let gestureHudTimer = null;
function showGestureHud(label, pct = null) {
  const el = document.getElementById('player-gesture-hud');
  if (!el) return;
  el.style.display = 'flex';
  el.innerHTML = `
    <span class="tabular">${label}</span>
    ${pct !== null ? `<div class="gesture-bar-track"><div class="gesture-bar-fill" style="width:${Math.max(0, Math.min(100, pct))}%"></div></div>` : ''}
  `;
  clearTimeout(gestureHudTimer);
  gestureHudTimer = setTimeout(() => {
    const hud = document.getElementById('player-gesture-hud');
    if (hud) hud.style.display = 'none';
  }, 1100);
}

(function initTabletGestures() {
  let touchStart = null;
  let lastTap = { ts: 0, x: 0 };

  document.addEventListener('touchstart', (e) => {
    if (e.touches.length !== 1) return;
    const t = e.touches[0];
    touchStart = {
      x: t.clientX,
      y: t.clientY,
      ts: Date.now(),
      target: e.target,
      inPlayer: Boolean(ui.playerOpen && !ui.overlay && !e.target.closest('.player-osd-bottom, .player-center-card')),
      inHero: Boolean(e.target.closest('[data-swipe-hero="drama"]')),
      initVol: player.state.volume,
      initBri: player.state.brightness,
      initPos: player.state.positionSec,
      dragMode: null,
    };
  }, { passive: true });

  document.addEventListener('touchmove', (e) => {
    if (!touchStart || e.touches.length !== 1) return;
    const t = e.touches[0];
    const dx = t.clientX - touchStart.x;
    const dy = t.clientY - touchStart.y;

    if (touchStart.inPlayer) {
      if (!touchStart.dragMode && (Math.abs(dx) > 18 || Math.abs(dy) > 18)) {
        touchStart.dragMode = Math.abs(dx) > Math.abs(dy) ? 'seek' : (touchStart.x < window.innerWidth * 0.5 ? 'brightness' : 'volume');
      }
      if (touchStart.dragMode === 'seek' && player.state.mode === 'vod' && player.state.durationSec > 0) {
        const deltaSec = Math.round((dx / window.innerWidth) * 180);
        const nextPos = Math.max(0, Math.min(player.state.durationSec, touchStart.initPos + deltaSec));
        player.seek(nextPos);
        showGestureHud(`${formatTime(nextPos)} / ${formatTime(player.state.durationSec)}`, (nextPos / player.state.durationSec) * 100);
      } else if (touchStart.dragMode === 'brightness') {
        const nextB = Math.max(15, Math.min(100, Math.round(touchStart.initBri - (dy / 260) * 100)));
        player.setBrightness(nextB);
        showGestureHud(`亮度 ${nextB}%`, nextB);
      } else if (touchStart.dragMode === 'volume') {
        const nextV = Math.max(0, Math.min(100, Math.round(touchStart.initVol - (dy / 260) * 100)));
        player.setVolume(nextV);
        showGestureHud(`音量 ${nextV}%`, nextV);
      }
    }
  }, { passive: true });

  document.addEventListener('touchend', (e) => {
    if (!touchStart) return;
    const t = e.changedTouches[0];
    const dx = t.clientX - touchStart.x;
    const dy = t.clientY - touchStart.y;
    const dt = Date.now() - touchStart.ts;

    if (touchStart.x < 28 && dx > 72 && Math.abs(dy) < 60 && !touchStart.dragMode) {
      dispatchKey('Escape');
      touchStart = null;
      return;
    }

    if (touchStart.inHero && Math.abs(dx) > 48 && Math.abs(dy) < 55) {
      ui.dramaHeroIdx = (ui.dramaHeroIdx + (dx < 0 ? 1 : -1) + 3) % 3;
      renderStage({ preserveFocus: true });
      touchStart = null;
      return;
    }

    if (touchStart.inPlayer) {
      if (player.state.mode === 'tv' && Math.abs(dy) > 56 && Math.abs(dx) < 55) {
        stepTvChannel(dy < 0 ? 1 : -1);
      } else if (!touchStart.dragMode && Math.abs(dx) < 16 && Math.abs(dy) < 16 && dt < 320) {
        const now = Date.now();
        if (player.state.mode === 'vod' && now - lastTap.ts < 300 && Math.abs(t.clientX - lastTap.x) < 120) {
          const forward = t.clientX >= window.innerWidth * 0.5;
          player.seekDelta(forward ? 15 : -15);
          showGestureHud(forward ? '快进 +15 秒' : '快退 -15 秒');
          lastTap = { ts: 0, x: 0 };
        } else {
          lastTap = { ts: now, x: t.clientX };
          setPlayerOsdVisible(!ui.playerOsdVisible);
          if (ui.playerOsdVisible) scheduleOsdAutoHide();
        }
      }
    }
    touchStart = null;
  }, { passive: true });
})();

window.addEventListener('resize', () => positionDockGlider());

store.subscribe(() => {
  renderToasts();
  renderCastTakeoverLayer();
});

// Boot directly into 追剧 (Drama) per product contract!
updateClock();
setInterval(updateClock, 15000);
renderStage({ focusId: 'drama-hero-play' });
renderToasts();
renderLabDrawer();
