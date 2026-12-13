/**
 * Irisoptic TV — Living-Room Media & Utility Views:
 *  - 直播 (Clean Unobstructed 16:9 Live Video Window + Matching-Height Floating Glass Room Rail + Platform Discovery)
 *  - 电视 (Clean Unobstructed 16:9 Live Broadcast Window + Calm EPG Strip + Floating Glass Channel/Source Guide; ZERO top admin toolbar!)
 *  - 搜索 (Full-Width Source Aggregation Arena OR Sleek 2-Pane Keyboard + Visual Poster/Source Cards, NEVER steals focus!)
 *  - 收藏与历史 (Work Favorites / Source Favorites / Full History with safe Clear All)
 *  - 设置 (Apple tvOS 27 Visual Settings: Brand Hero, Icon Squircle Nav, Visual Theme Previews, Sliding Switches, 3-Col Cloud Drives)
 */

import { matchSuggestions, findWorkById } from '../../shared/data/catalog.js';
import {
  LIVE_PLATFORMS,
  DEFERRED_LIVE_PLATFORMS,
  LIVE_ROOMS,
  findLiveRoomById,
  flattenSourceChannels,
} from '../../shared/data/live_tv.js';
import { PAN_PROVIDERS } from '../../shared/data/pan_cast.js';
import { icon, brandIconSrc, formatTime } from '../../shared/core/icons.js';
import { escapeHtml, renderPosterCard } from './views_home.js';

export function formatInlineTelemetry(pState) {
  if (!pState || !pState.active) return '';
  if (pState.phase === 'resolving') return '正在解析媒体地址…';
  if (pState.phase === 'connecting') return '正在建立连接与等待首帧…';
  if (pState.phase === 'buffering') return `正在缓冲 · 已缓冲 ${(pState.bufferSec || 0).toFixed(1)}s`;
  if (pState.phase === 'gesture_required') return '官方内嵌播放器需手动确认起播';
  if (pState.phase === 'error') return '播放异常';
  const st = pState.stats;
  if (!st) return '正在采样流指标…';
  const parts = [];
  if (st.decodedRes) parts.push(st.decodedRes);
  else if (st.qualityTier) parts.push(st.qualityTier);
  if (st.lineName) parts.push(st.lineName);
  if (st.downloadSpeedLabel) parts.push(st.downloadSpeedLabel);
  return parts.join(' · ');
}

const PLAT_COLORS = {
  bilibili: '#FB7299',
  douyu: '#FF7849',
  huya: '#F5A623',
  twitch: '#A970FF',
  kick: '#53FC18',
  twitcasting: '#38BDF8',
};

const PLAT_BADGES = {
  bilibili: { color: '#FB7299', mark: 'B' },
  douyu: { color: '#FF7849', mark: '斗' },
  huya: { color: '#F5A623', mark: '虎' },
  twitch: { color: '#A970FF', mark: 'Tw' },
  kick: { color: '#22C55E', mark: 'K' },
  twitcasting: { color: '#38BDF8', mark: 'TC' },
};

// ==================== 1. 直播首页 (2 STRICT 16:9 | CENTER 16:9 PREVIEW | 2 STRICT 16:9 + PER-PLATFORM RECOMMENDED SHELVES) ====================
export function renderLiveView(app) {
  const { ui, player } = app;
  const activeRoom = findLiveRoomById(ui.liveRoomId);
  const pState = player.state;
  const telemetry = formatInlineTelemetry(pState);

  // Strict 16:9 symmetrical center theater: 2 borderless 16:9 rooms on left | Center 16:9 preview | 2 borderless 16:9 rooms on right!
  const otherRooms = LIVE_ROOMS.filter((r) => r.id !== activeRoom.id);
  const leftRooms = otherRooms.slice(0, 2);
  const rightRooms = otherRooms.slice(2, 4);

  const renderSideRoom = (room, focusId) => `
    <button class="live-side-card"
      data-focusable="true"
      data-focus-id="${focusId}"
      data-action="live-switch-room"
      data-room-id="${room.id}">
      <div class="live-side-thumb">
        <img src="${escapeHtml(room.cover)}" alt="" />
        <span class="strip-badge-tl" style="top:7px;left:7px;font-size:10px;padding:2px 8px">${escapeHtml(room.platformName.replace('直播', ''))}</span>
        <span class="strip-badge-tr tabular" style="top:7px;right:7px;font-size:10px;padding:2px 8px">${room.status === 'offline' ? '限流' : escapeHtml(room.popularityLabel)}</span>
      </div>
      <div class="live-side-meta">
        <div class="live-side-title">${escapeHtml(room.title)}</div>
        <div class="live-side-sub">${escapeHtml(room.host)} · ${escapeHtml(room.categoryName)}${room.requiresGesture ? ' · 需手势' : ''}</div>
      </div>
    </button>
  `;

  // Per-platform recommended strict 16:9 room shelves as you scroll down!
  const platformShelves = [
    {
      platId: 'douyu',
      title: '斗鱼直播 · 推荐直播',
      rooms: LIVE_ROOMS.filter((r) => r.platformId === 'douyu'),
    },
    {
      platId: 'bilibili',
      title: '哔哩哔哩直播 · 热门直播',
      rooms: LIVE_ROOMS.filter((r) => r.platformId === 'bilibili'),
    },
    {
      platId: 'huya',
      title: '虎牙直播 · 正在直播',
      rooms: LIVE_ROOMS.filter((r) => r.platformId === 'huya'),
    },
    {
      platId: 'twitch',
      title: '海外热门平台 · Twitch / Kick / TwitCasting',
      rooms: LIVE_ROOMS.filter((r) => ['twitch', 'kick', 'twitcasting'].includes(r.platformId)),
    },
  ].filter((s) => s.rooms.length > 0);

  return `
    <div class="live-center-shell stage-enter">
      <!-- Symmetrical 16:9 Live Center Stage: Left 2 Strict 16:9 | Center Strict 16:9 Preview | Right 2 Strict 16:9 (100% Top & Bottom Flush!) -->
      <div class="live-center-grid">
        <div class="live-side-col">
          ${leftRooms.map((r, i) => renderSideRoom(r, `live-left-${i}`)).join('')}
        </div>

        <!-- Center Focal Strict 16:9 Live Preview Window (Unobstructed + Live Danmaku + Zero Cast Button!) -->
        <div class="video-window"
          data-focusable="true"
          data-focus-id="live-stage-box"
          data-action="${pState.phase === 'gesture_required' ? 'player-gesture-play' : 'enter-live-fullscreen'}">
          <canvas id="inline-player-canvas" width="960" height="540"></canvas>

          <div class="vw-top-hud">
            <span class="vw-micro-pill">
              <i class="live-pulse-dot" style="background:${activeRoom.status === 'offline' ? '#F87171' : '#F04A36'}"></i>
              <span>${escapeHtml(activeRoom.platformName)} · ${escapeHtml(activeRoom.categoryName)}</span>
            </span>
            <span class="vw-micro-pill tabular">${activeRoom.status === 'offline' ? '下播 / 限流' : escapeHtml(activeRoom.popularityLabel)}</span>
          </div>

          ${pState.phase === 'gesture_required' ? `
            <div class="player-center-card lg-slab" style="padding:18px 24px">
              <div style="font-size:17px;font-weight:600">官方内嵌组件需手动起播</div>
              <p style="margin:6px 0 0;font-size:13px;color:rgba(255,255,255,0.74)">点击画面或按确认键即刻在应用内播放</p>
            </div>
          ` : ''}

          ${pState.phase === 'error' ? `
            <div class="player-center-card lg-slab" style="padding:18px 24px">
              <div style="font-size:17px;font-weight:600;color:var(--status-error-fg)">房间播放中断</div>
              <p style="margin:6px 0 0;font-size:13px;color:rgba(255,255,255,0.74)">${escapeHtml(pState.errorMsg)}</p>
            </div>
          ` : ''}

          <div class="vw-bottom-hud">
            <div style="min-width:0;flex:1">
              <div class="vw-caption-title">${escapeHtml(activeRoom.title)}</div>
              <div class="vw-caption-sub">主播：${escapeHtml(activeRoom.host)} · 实时弹幕已连入</div>
            </div>
            <span style="font-size:12px;color:rgba(255,255,255,0.74);white-space:nowrap">按确认进入直播间</span>
          </div>
        </div>

        <div class="live-side-col">
          ${rightRooms.map((r, i) => renderSideRoom(r, `live-right-${i}`)).join('')}
        </div>
      </div>

      <!-- Clean 2-Layer Single-Row Live Controls & Platform Portal (Zero Awkward Wrapping!) -->
      <div class="live-stage-status-bar">
        <div style="display:flex;align-items:center;gap:12px;min-width:0">
          <span class="status-pill is-info">${escapeHtml(activeRoom.platformName)} · ${escapeHtml(activeRoom.categoryName)}</span>
          <span id="inline-telemetry" class="tabular" style="font-size:13.5px;color:var(--accent-fg);font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${escapeHtml(telemetry || '正在连接直播流…')}</span>
        </div>
        <div class="pill-strip">
          <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="live-enter-room" data-action="enter-live-fullscreen">
            ${icon('fullscreen', 15)} 进入直播间
          </button>
          ${pState.phase === 'error' ? `
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="live-retry-btn" data-action="live-retry">${icon('refresh', 15)} 重试</button>
          ` : ''}
          <button class="tv-btn is-compact" data-focusable="true" data-focus-id="live-line-btn" data-action="open-live-lines">${icon('layers', 15)} 清晰度</button>
        </div>
      </div>

      <div class="live-platform-bar lg-slab">
        <div class="live-platform-bar-list">
          <button class="tv-btn is-compact" style="height:36px;padding:0 13px;font-size:13px;flex-shrink:0" data-focusable="true" data-focus-id="live-all-plats" data-action="open-live-platform" data-platform-id="${ui.livePlatformId || 'douyu'}">
            ${icon('filter', 14)} 分区筛选
          </button>
          <i class="live-cmd-sep"></i>
          ${LIVE_PLATFORMS.map((plat, idx) => {
            const b = PLAT_BADGES[plat.id] || { color: 'var(--accent-solid)', mark: '直' };
            return `
              <button class="tv-btn is-compact"
                style="height:36px;padding:0 13px;font-size:13px;flex-shrink:0"
                data-focusable="true"
                data-focus-id="live-plat-jump-${idx}"
                data-action="open-live-platform"
                data-platform-id="${plat.id}">
                <span class="plat-emblem-dot" style="background:${b.color}">${b.mark}</span>
                ${escapeHtml(plat.name.replace('直播', ''))}
              </button>`;
          }).join('')}
        </div>
        <button class="tv-btn is-compact" style="height:36px;padding:0 13px;font-size:13px;flex-shrink:0" data-focusable="true" data-focus-id="live-deferred-btn" data-action="open-deferred-platforms">
          ${icon('alert', 14)} 暂缓接入说明 (${DEFERRED_LIVE_PLATFORMS.length})
        </button>
      </div>

      <!-- Scrollable Per-Platform Recommended Strict 16:9 Live Room Shelves -->
      ${platformShelves.map((shelf, sIdx) => `
        <section class="live-plat-shelf">
          <div class="live-plat-shelf-head">
            <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">${escapeHtml(shelf.title)}</h2></div>
            <button class="tv-btn is-compact"
              data-focusable="true"
              data-focus-id="live-shelf-more-${sIdx}"
              data-action="open-live-platform"
              data-platform-id="${shelf.platId}">
              ${icon('filter', 14)} 进入分区筛选
            </button>
          </div>
          <div class="shelf-rail" style="padding:10px 4px 12px" data-rail-id="live-plat-shelf-${sIdx}">
            ${shelf.rooms.map((room, rIdx) => `
              <button class="strip-card"
                data-focusable="true"
                data-focus-id="live-sh-${sIdx}-${rIdx}"
                data-action="live-room-open"
                data-room-id="${room.id}">
                <div class="strip-art">
                  <img src="${escapeHtml(room.cover)}" alt="" loading="lazy" />
                  <div class="cw-vignette"></div>
                  <span class="strip-badge-tl">${escapeHtml(room.categoryName)}</span>
                  <span class="strip-badge-tr tabular">${room.status === 'offline' ? '限流' : escapeHtml(room.popularityLabel)}</span>
                  <div class="strip-overlay-bl">主播：${escapeHtml(room.host)}${room.requiresGesture ? ' · 需手势' : ''}</div>
                </div>
                <div class="cw-meta">
                  <div class="cw-title">${escapeHtml(room.title)}</div>
                  <div class="cw-sub">${room.cdnLines?.length ? `${escapeHtml(room.platformName)} · ${room.cdnLines.length} 条清晰度` : '状态异常 · 支持换房'}</div>
                </div>
              </button>
            `).join('')}
          </div>
        </section>
      `).join('')}
    </div>
  `;
}

// ==================== 1b. 独立二级页：直播平台与分区筛选页 (SimpleLive 真实分区结构) ====================
export function renderLivePlatformView(app) {
  const { ui } = app;
  const activePlat = LIVE_PLATFORMS.find((p) => p.id === ui.livePlatformId) || LIVE_PLATFORMS[0];
  const selectedCatId = ui.liveSelectedCatId || '';

  let catSectionsHtml = '';
  if (activePlat.categoryStyle === 'two-level-image') {
    const parents = activePlat.parentCategories || [];
    catSectionsHtml = parents
      .map(
        (par, pIdx) => `
        <section class="cat-parent-section">
          <h2 class="cat-parent-title"><i class="realm-pip"></i>${escapeHtml(par.name)}</h2>
          <div class="cat-icon-grid">
            <button class="cat-icon-tile ${selectedCatId === `parent:${par.id}` ? 'is-selected' : ''}"
              data-focusable="true"
              data-focus-id="lp-all-${pIdx}"
              data-action="live-platform-filter-cat"
              data-cat-id="parent:${par.id}">
              <span class="cat-emblem" style="background:linear-gradient(135deg,var(--accent-solid),rgba(255,255,255,0.2));color:#FFFFFF">全部</span>
              <span class="cat-icon-name">全部${escapeHtml(par.name.slice(0, 4))}</span>
            </button>
            ${(par.children || [])
              .map(
                (ch, cIdx) => `
                <button class="cat-icon-tile ${selectedCatId === ch.id ? 'is-selected' : ''}"
                  data-focusable="true"
                  data-focus-id="lp-tile-${pIdx}-${cIdx}"
                  data-action="live-platform-filter-cat"
                  data-cat-id="${ch.id}">
                  <span class="cat-emblem" style="background:${ch.bg || '#27272A'};color:${ch.fg || '#FFFFFF'}">${escapeHtml(ch.abbr || ch.name.slice(0, 2))}</span>
                  <span class="cat-icon-name">${escapeHtml(ch.name)}</span>
                </button>`
              )
              .join('')}
          </div>
        </section>`
      )
      .join('');
  } else if (activePlat.categoryStyle === 'flat-cover') {
    catSectionsHtml = `
      <section class="cat-parent-section">
        <h2 class="cat-parent-title"><i class="realm-pip"></i>${escapeHtml(activePlat.name)} 热门分类</h2>
        <div class="cat-grid-5">
          ${(activePlat.flatCategories || [])
            .map(
              (ch, idx) => `
              <button class="cat-cover-card ${selectedCatId === ch.id ? 'is-selected' : ''}"
                data-focusable="true"
                data-focus-id="lp-fcat-${idx}"
                data-action="live-platform-filter-cat"
                data-cat-id="${ch.id}">
                <img src="${escapeHtml(ch.pic)}" alt="" />
                <div class="cat-cover-body">
                  <div class="cat-cover-title">${escapeHtml(ch.name)}</div>
                  <div class="cat-cover-sub">${escapeHtml(ch.viewers)} 观看</div>
                </div>
              </button>`
            )
            .join('')}
        </div>
      </section>
    `;
  } else {
    catSectionsHtml = `
      <section class="cat-parent-section">
        <h2 class="cat-parent-title"><i class="realm-pip"></i>文本分类目录</h2>
        <div class="pill-strip">
          ${(activePlat.textCategories || [])
            .map(
              (ch, idx) => `
              <button class="tv-btn is-compact ${selectedCatId === ch.id ? 'is-selected' : ''}"
                data-focusable="true"
                data-focus-id="lp-tcat-${idx}"
                data-action="live-platform-filter-cat"
                data-cat-id="${ch.id}">
                ${escapeHtml(ch.name)} · ${ch.count} 场
              </button>`
            )
            .join('')}
        </div>
      </section>
    `;
  }

  const platRooms = LIVE_ROOMS.filter((r) => r.platformId === activePlat.id);
  const exactCatRooms = selectedCatId && !selectedCatId.startsWith('parent:')
    ? LIVE_ROOMS.filter((r) => r.categoryId === selectedCatId)
    : [];
  const displayRooms = selectedCatId && !selectedCatId.startsWith('parent:')
    ? exactCatRooms.length
      ? exactCatRooms
      : platRooms.length
        ? platRooms
        : LIVE_ROOMS
    : platRooms.length
      ? platRooms
      : LIVE_ROOMS;

  return `
    <div class="discover-page stage-enter">
      <div class="discover-header" style="margin-bottom:18px">
        <div>
          <div class="hero-lockup-sub">PLATFORM & CATEGORY DIRECTORY · 独立选平台与分区</div>
          <h1 class="discover-title">${escapeHtml(activePlat.name)} · 全部频道分区</h1>
        </div>
        <div class="pill-strip">
          ${selectedCatId ? `<button class="tv-btn is-compact" data-focusable="true" data-focus-id="lp-clear-cat" data-action="live-platform-filter-cat" data-cat-id="">清除分区筛选</button>` : ''}
          <button class="tv-btn is-compact" data-focusable="true" data-focus-id="lp-back" data-action="go-back">${icon('back', 16)} 返回直播首页</button>
        </div>
      </div>

      <!-- Centered Liquid Glass Platform Switcher Tabs -->
      <div style="display:flex;justify-content:center">
        <div class="plat-tab-bar lg-glass">
          ${LIVE_PLATFORMS.map((plat, idx) => {
            const b = PLAT_BADGES[plat.id] || { color: 'var(--accent-solid)', mark: '直' };
            return `
              <button class="plat-tab-btn ${plat.id === activePlat.id ? 'is-selected' : ''}"
                data-focusable="true"
                data-focus-id="lp-plat-${idx}"
                data-action="live-select-platform"
                data-platform-id="${plat.id}">
                <span class="plat-emblem-dot" style="background:${b.color}">${b.mark}</span>
                <span>${escapeHtml(plat.name)}</span>
              </button>`;
          }).join('')}
        </div>
      </div>

      ${catSectionsHtml}

      <div style="display:flex;align-items:baseline;justify-content:space-between;margin:24px 0 14px">
        <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">${escapeHtml(activePlat.name)} 推荐与筛选房间（16:9 实况）</h2></div>
        <span class="shelf-sub">点击任意房间直接进入全屏直播间与实时弹幕</span>
      </div>

      <div class="room-grid-3">
        ${displayRooms.map((room, idx) => `
          <button class="strip-card"
            data-focusable="true"
            data-focus-id="lp-room-${idx}"
            data-action="live-room-open"
            data-room-id="${room.id}">
            <div class="strip-art">
              <img src="${escapeHtml(room.cover)}" alt="" loading="lazy" />
              <div class="cw-vignette"></div>
              <span class="strip-badge-tl">${escapeHtml(room.platformName)} · ${escapeHtml(room.categoryName)}</span>
              <span class="strip-badge-tr tabular">${room.status === 'offline' ? '限流' : escapeHtml(room.popularityLabel)}</span>
              <div class="strip-overlay-bl">主播：${escapeHtml(room.host)}${room.requiresGesture ? ' · 需手势起播' : ''}</div>
            </div>
            <div class="cw-meta">
              <div class="cw-title">${escapeHtml(room.title)}</div>
              <div class="cw-sub">${room.cdnLines?.length ? `${room.cdnLines.length} 条清晰度线路 · 支持弹幕` : '官方源状态受限'}</div>
            </div>
          </button>
        `).join('')}
      </div>
    </div>
  `;
}

// ==================== 2. 电视 (UNOBSTRUCTED 16:9 TV WINDOW + FLOATING EPG GUIDE, ZERO TOP TOOLBAR!) ====================
export function renderTvView(app) {
  const { store, ui, player } = app;
  const sources = store.state.tvSources;

  if (!sources.length) {
    return `
      <div class="onboarding-stage stage-enter">
        <div class="onboarding-glass lg-slab">
          <h1 style="margin:0;font-size:34px;font-weight:500;letter-spacing:0.01em">添加电视订阅源</h1>
          <p style="margin:14px 0 0;font-size:16px;line-height:1.68;color:var(--text-secondary)">
            支持添加多个 M3U 或 TVBox 电视源，各源独立保留原分组、频道与备用线路，仅在你手动刷新时更新目录。添加成功后即可选台并记住上次成功观看的频道。
          </p>
          <div class="cinema-hero-actions" style="margin-top:28px">
            <button class="tv-btn is-primary" data-focusable="true" data-focus-id="tv-empty-add" data-action="open-add-tv-source">
              ${icon('tv', 19)} 添加电视源订阅
            </button>
          </div>
        </div>
      </div>
    `;
  }

  const activeSource = sources.find((s) => s.id === ui.tvSourceId) || sources[0];
  const groups = activeSource.groups || [];
  const activeGroup = groups.find((g) => g.id === ui.tvGroupId) || groups[0];
  const channels = activeGroup ? activeGroup.channels : [];
  const allChannels = flattenSourceChannels(activeSource);
  const currentCh = allChannels.find((c) => c.id === ui.tvChannelId) || allChannels[0];
  const pState = player.state;
  const telemetry = formatInlineTelemetry(pState);
  const epgPct = currentCh?.epg?.current ? Math.round(currentCh.epg.current.progress * 100) : 0;

  return `
    <div class="theater-shell stage-enter">
      ${activeSource.refreshError ? `
        <div class="tv-warning-banner">${icon('alert', 16)} <span>${escapeHtml(activeSource.refreshError)}</span></div>
      ` : ''}

      <div class="theater-hero-grid">
        <!-- Left: PURE, UNOBSTRUCTED 16:9 LIVE TELEVISION WINDOW -->
        <div class="video-window-col">
          <div class="video-window"
            data-focusable="true"
            data-focus-id="tv-stage-box"
            data-action="enter-tv-fullscreen">
            <canvas id="inline-player-canvas" width="960" height="540"></canvas>

            <div class="vw-top-hud">
              <span class="vw-micro-pill tabular">
                <span style="color:#4DE0C5;font-weight:700">CH ${String(currentCh?.number || 1).padStart(2, '0')}</span>
                <span>${escapeHtml(activeSource.name)}</span>
              </span>
              <span class="vw-micro-pill">数字键 0-9 直选频道</span>
            </div>

            ${ui.tvDigitBuffer ? `
              <div class="tv-digit-osd lg-slab" style="top:54px;right:18px;padding:12px 22px">
                <div style="font-size:12px;color:rgba(255,255,255,0.72)">频道直选</div>
                <div class="tv-digit-code tabular" style="font-size:38px">${escapeHtml(ui.tvDigitBuffer)}</div>
              </div>
            ` : ''}

            ${pState.phase === 'error' ? `
              <div class="player-center-card lg-slab" style="padding:20px 26px">
                <div style="font-size:18px;font-weight:600;color:var(--status-error-fg)">频道播放失败</div>
                <p style="margin:6px 0 0;font-size:14px;color:rgba(255,255,255,0.74)">${escapeHtml(pState.errorMsg)}</p>
              </div>
            ` : ''}

            <div class="vw-bottom-hud">
              <div style="min-width:0;flex:1">
                <div class="vw-caption-title">${escapeHtml(currentCh?.name || '')}</div>
                <div class="vw-caption-sub">${currentCh?.epg?.current ? `正在播出：${escapeHtml(currentCh.epg.current.title)}` : '暂无节目单（仍可正常观看）'}</div>
              </div>
              <span style="font-size:12px;color:rgba(255,255,255,0.72);white-space:nowrap">按确认或点击全屏</span>
            </div>
          </div>

          <!-- Calm Borderless EPG Info Strip right below the TV window -->
          <div class="vw-below-bar">
            <div class="vw-epg-info">
              <div class="vw-epg-now">
                ${currentCh?.epg?.current
                  ? `${escapeHtml(currentCh.epg.current.title)} <span class="tabular" style="font-weight:400;color:var(--text-muted);font-size:13px;margin-left:6px">${currentCh.epg.current.start}–${currentCh.epg.current.end}</span>`
                  : `${escapeHtml(currentCh?.name || '')} · 暂无节目单`}
              </div>
              ${currentCh?.epg?.current ? `<div class="epg-bar" style="max-width:340px;margin-top:6px"><div class="epg-bar-fill" style="width:${epgPct}%"></div></div>` : ''}
              <div class="vw-epg-meta tabular">
                <span id="inline-telemetry" style="color:var(--accent-fg);font-weight:550">${escapeHtml(telemetry || '正在连接频道…')}</span>
                ${currentCh?.epg?.next ? `<span>· 下档：${escapeHtml(currentCh.epg.next.title)}</span>` : ''}
              </div>
            </div>
            <div class="pill-strip">
              <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="tv-go-full" data-action="enter-tv-fullscreen">${icon('fullscreen', 15)} 全屏看台</button>
              <button class="tv-btn is-compact" data-focusable="true" data-focus-id="tv-lines-btn" data-action="open-tv-lines-drawer">${icon('layers', 15)} 线路</button>
            </div>
          </div>
        </div>

        <!-- Right: Matching-Height Floating Liquid Glass Broadcast Channel & Source Guide -->
        <aside class="theater-side-slab lg-slab">
          <div class="theater-side-head" style="padding-bottom:8px">
            <div class="pill-strip" style="gap:6px;flex:1;min-width:0">
              ${sources
                .map(
                  (src, idx) => `
                  <button class="tv-btn is-compact ${src.id === activeSource.id ? 'is-selected' : ''}"
                    style="height:32px;padding:0 12px;font-size:13px"
                    data-focusable="true"
                    data-focus-id="tv-src-${idx}"
                    data-action="tv-select-source"
                    data-source-id="${src.id}">
                    ${escapeHtml(src.name.replace(/（.*）/, ''))}
                  </button>`
                )
                .join('')}
            </div>
            <button class="tv-btn is-icon-only is-compact"
              style="width:34px;height:34px"
              data-focusable="true"
              data-focus-id="tv-source-mgr"
              data-action="open-tv-source-manager"
              title="订阅源管理与手动刷新"
              aria-label="订阅源管理与手动刷新">
              ${icon('settings', 16)}
            </button>
          </div>

          <div class="pill-strip" style="padding:0 6px 10px;gap:6px;flex-shrink:0">
            ${groups
              .map(
                (g, idx) => `
                <button class="tv-btn is-compact ${g.id === activeGroup?.id ? 'is-selected' : ''}"
                  style="height:30px;padding:0 12px;font-size:12px"
                  data-focusable="true"
                  data-focus-id="tv-grp-${idx}"
                  data-action="tv-select-group"
                  data-group-id="${g.id}">
                  ${escapeHtml(g.name)} (${g.channels.length})
                </button>`
              )
              .join('')}
          </div>

          <div class="theater-side-list">
            ${channels
              .map((ch, idx) => {
                const isCur = ch.id === currentCh?.id && activeSource.id === ui.tvPlayingSourceId;
                return `
                  <button class="tv-row-item ${isCur ? 'is-selected' : ''}"
                    data-focusable="true"
                    data-focus-id="tv-ch-${idx}"
                    data-action="tv-play-channel"
                    data-source-id="${activeSource.id}"
                    data-group-id="${activeGroup.id}"
                    data-channel-id="${ch.id}">
                    <span class="ch-num-badge tabular">${String(ch.number).padStart(2, '0')}</span>
                    <div class="ch-logo-box">${escapeHtml(ch.hasLogo && ch.logoText ? ch.logoText : ch.name.slice(0, 2))}</div>
                    <div style="min-width:0;flex:1">
                      <div class="row-title">${escapeHtml(ch.name)}</div>
                      <div class="row-sub">${ch.epg?.current ? escapeHtml(ch.epg.current.title) : '暂无节目单 · ' + escapeHtml(activeSource.name)}</div>
                      ${ch.epg?.current ? `<div class="epg-bar"><div class="epg-bar-fill" style="width:${Math.round(ch.epg.current.progress * 100)}%"></div></div>` : ''}
                    </div>
                    <span class="status-pill is-info tabular">${ch.lines.length}线</span>
                  </button>
                `;
              })
              .join('')}
          </div>
          <div class="theater-side-foot tabular">
            <span>共 ${allChannels.length} 个网络源频道 · 更新 ${escapeHtml(activeSource.lastRefreshed)}</span>
            <span>0-9 直选台</span>
          </div>
        </aside>
      </div>
    </div>
  `;
}

// ==================== 3. 搜索与通用片源聚合页 (FLAGSHIP REBUILD!) ====================
const KEYS_26 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789'.split('');
const KEYS_T9 = [
  { k: '2', sub: 'ABC', emit: 'a' },
  { k: '3', sub: 'DEF', emit: 'd' },
  { k: '4', sub: 'GHI', emit: 'g' },
  { k: '5', sub: 'JKL', emit: 'j' },
  { k: '6', sub: 'MNO', emit: 'm' },
  { k: '7', sub: 'PQRS', emit: 'c' },
  { k: '8', sub: 'TUV', emit: 't' },
  { k: '9', sub: 'WXYZ', emit: 'x' },
  { k: '0', sub: '空', emit: ' ' },
];

export function renderSearchView(app) {
  const { store, ui } = app;
  const q = ui.searchQuery || '';
  const suggestions = matchSuggestions(q).slice(0, 6);
  const res = ui.searchState;
  const hasPack = Boolean(store.state.sourcePack);
  const slowSiteArrived = res?.siteStates?.find((s) => s.siteId === 'site-manbo' && s.status === 'ok');
  const showKb = ui.searchShowKeyboard !== false;
  const visibleEntries = (res?.aggregated || []).filter(
    (item) => !ui.searchSiteFilter || item.entry.siteId === ui.searchSiteFilter
  );

  const resultsPaneHtml = `
    <div>
      <!-- Instant Pinyin Suggestions -->
      ${showKb ? `
        <div class="pill-strip" style="margin-bottom:16px">
          <span style="font-size:13px;color:var(--text-muted);margin-right:4px">联想候选：</span>
          ${suggestions
            .map(
              (s, i) => `
              <button class="tv-btn is-compact"
                data-focusable="true"
                data-focus-id="sug-${i}"
                data-action="search-pick-suggestion"
                data-query="${escapeHtml(s.title)}">
                ${escapeHtml(s.title)}
              </button>`
            )
            .join('')}
        </div>
      ` : ''}

      ${q ? `
        <!-- 1. Compact Horizontal Metadata Dossier Cards FIRST (Zero 75% Void; Keeps VOD Sources Visible Above Fold!) -->
        ${(ui.searchMetaTmdb.length || ui.searchMetaBgm.length) ? (() => {
          const metaAll = [
            ...ui.searchMetaTmdb.map((w, i) => ({ w, fid: `meta-tmdb-${i}`, tag: 'TMDB' })),
            ...ui.searchMetaBgm.map((w, i) => ({ w, fid: `meta-bgm-${i}`, tag: 'Bangumi' })),
          ];
          return `
            <section style="margin-bottom:20px">
              <div style="display:flex;align-items:baseline;justify-content:space-between;margin-bottom:10px">
                <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">资料库条目（TMDB ${ui.searchMetaTmdb.length} · Bangumi ${ui.searchMetaBgm.length}）</h2></div>
                <span class="shelf-sub">按确认查看演职人员、评分分布与完整档案</span>
              </div>
              <div class="search-meta-grid ${metaAll.length === 1 ? 'is-single' : ''}">
                ${metaAll.map(({ w, fid, tag }) => `
                  <button class="search-dossier-card lg-slab"
                    data-focusable="true"
                    data-focus-id="${fid}"
                    data-backdrop="${escapeHtml(w.backdrop || w.poster || '')}"
                    data-action="open-work"
                    data-work-id="${escapeHtml(w.id)}">
                    <div class="search-dossier-poster">
                      ${w.poster ? `<img src="${escapeHtml(w.poster)}" alt="" loading="lazy" />` : `<div style="width:100%;height:100%;display:flex;align-items:center;justify-content:center;font-size:11px;color:var(--text-muted)">${tag}</div>`}
                    </div>
                    <div class="search-dossier-body">
                      <div class="search-dossier-title">${escapeHtml(w.title)}</div>
                      <div class="search-dossier-meta tabular">${tag} · ${escapeHtml(w.year || '')}${w.category ? ` · ${escapeHtml(w.category)}` : ''}${w.rating ? ` · ★ ${w.rating.toFixed(1)}` : ''}${w.studio ? ` · ${escapeHtml(w.studio)}` : ''}</div>
                      <div class="search-dossier-overview">${escapeHtml(w.synopsis || w.overview || '暂缺中文简介，点击进入档案查看发行与演职元数据。')}</div>
                    </div>
                    <span class="status-pill is-info" style="flex-shrink:0">查看档案 ›</span>
                  </button>
                `).join('')}
              </div>
            </section>
          `;
        })() : ''}

        ${slowSiteArrived ? `
          <div class="search-banner">
            <span>慢波典藏站已返回精准匹配，已按标题匹配等级自动置顶（当前焦点未被抢占）</span>
            <span class="status-pill is-success">精准匹配置顶</span>
          </div>
        ` : ''}

        <!-- 2. Multi-Site Aggregated VOD Source Results BELOW Metadata -->
        <section style="margin-bottom:28px">
          <div style="display:flex;align-items:baseline;justify-content:space-between;margin-bottom:12px">
            <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">通用片源并发检索</h2></div>
            <span class="shelf-sub">
              ${!hasPack ? '尚未配置点播源包' : res?.done ? `共命中 ${res.aggregated.length} 条片源条目（点击选线路与集数）` : '正在并发检索各站点…'}
            </span>
          </div>

          ${!hasPack ? `
            <div class="glass-panel lg-slab" style="padding:26px">
              <p style="margin:0 0 16px;font-size:16px;color:var(--text-secondary)">当前未激活点播源包。前往配置后将自动保留「${escapeHtml(q)}」继续跨站检索。</p>
              <button class="tv-btn is-primary" data-focusable="true" data-focus-id="search-config-pack" data-action="open-pack-setup" data-pending-query="${escapeHtml(q)}">
                前往配置点播源包
              </button>
            </div>
          ` : `
            ${res?.orderedSites?.length ? `
              <div class="pill-strip" style="margin-bottom:16px">
                <button class="tv-btn is-compact ${!ui.searchSiteFilter ? 'is-selected' : ''}"
                  data-focusable="true"
                  data-focus-id="site-filter-all"
                  data-action="search-filter-site"
                  data-site-id="">
                  全部站点 (${res.aggregated.length})
                </button>
                ${res.orderedSites
                  .map(
                    (s) => `
                    <button class="tv-btn is-compact ${ui.searchSiteFilter === s.siteId ? 'is-selected' : ''}"
                      data-focusable="true"
                      data-focus-id="site-filter-${s.siteId}"
                      data-action="search-filter-site"
                      data-site-id="${s.siteId}">
                      ${escapeHtml(s.siteName)} · ${s.status === 'loading' ? '检索中…' : s.status === 'timeout' ? '超时' : `${s.entries.length}`}
                    </button>`
                  )
                  .join('')}
              </div>
            ` : ''}

            ${visibleEntries.length ? `
              <div class="source-card-grid">
                ${visibleEntries
                  .map(({ entry, matchScore }) => {
                    const isSrcFav = store.isSourceFavorite(entry.entryId);
                    const thumbHtml = entry.backdrop || entry.cover
                      ? `<img src="${escapeHtml(entry.backdrop || entry.cover)}" alt="" loading="lazy" />`
                      : `<div class="cw-editorial-art" style="padding:10px 12px"><span class="cw-editorial-site" style="font-size:10px">${escapeHtml(entry.siteName)}</span><span class="cw-editorial-monogram" style="font-size:14px">${escapeHtml(entry.title.slice(0, 4))}</span></div>`;
                    return `
                      <button class="source-card lg-slab"
                        data-focusable="true"
                        data-focus-id="vod-hit-${entry.entryId}"
                        data-action="open-entry-lines"
                        data-entry-id="${entry.entryId}">
                        <div class="source-card-thumb">${thumbHtml}</div>
                        <div class="source-card-body">
                          <div style="display:flex;align-items:center;gap:8px;margin-bottom:4px">
                            <span style="font-size:12px;font-weight:600;color:var(--accent-fg)">${escapeHtml(entry.siteName)}</span>
                            ${matchScore === 3 ? `<span class="status-pill is-success" style="padding:2px 8px;font-size:11px">精准匹配</span>` : ''}
                            ${isSrcFav ? `<span class="status-pill is-info" style="padding:2px 8px;font-size:11px">已收藏</span>` : ''}
                          </div>
                          <div class="source-card-title">${escapeHtml(entry.title)}</div>
                          <div class="source-card-sub">${escapeHtml(entry.remarks)} · 共 ${entry.lines.length} 条线路</div>
                          <div class="source-line-chips">
                            ${entry.lines.slice(0, 3).map((l) => `<span class="source-line-chip">${escapeHtml(l.name.replace(/（.*）/, ''))}</span>`).join('')}
                          </div>
                        </div>
                      </button>
                    `;
                  })
                  .join('')}
              </div>
            ` : `
              <div class="glass-panel lg-slab" style="padding:24px;color:var(--text-muted);font-size:15px">
                ${res?.done ? '当前筛选下暂无匹配片源，可切回「全部站点」或尝试扫码输入其他语种片名。' : '各站点并发检索中，命中条目将按到达顺序实时呈现…'}
              </div>
            `}
          `}
        </section>
      ` : `
        <div class="glass-panel lg-slab" style="padding:28px">
          <h3 style="margin:0 0 10px;font-size:20px;font-weight:550">支持拼音首字母、局域网手机扫码传词与无资料短剧直搜</h3>
          <p style="margin:0 0 18px;font-size:15px;line-height:1.6;color:var(--text-secondary)">
            左侧遥控器键盘输入首字母（如 <strong style="color:var(--text-primary)">cxzj</strong> / <strong style="color:var(--text-primary)">cnjs</strong>）或扫码发送日英混合冷门片名，体验多站并发返回且绝不抢焦点的丝滑检索。
          </p>
          <div class="pill-strip">
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="quick-q-1" data-action="search-pick-suggestion" data-query="潮汐之镜">潮汐之镜（全站并发）</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="quick-q-2" data-action="search-pick-suggestion" data-query="城南旧事·七日回响">城南旧事·七日回响（无资料短剧）</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="quick-q-3" data-action="search-pick-suggestion" data-query="Frieren 葬送的芙莉莲">Frieren 葬送的芙莉莲（冷门混语）</button>
          </div>
        </div>
      `}
    </div>
  `;

  return `
    <div class="search-page stage-enter">
      <!-- Sleek Floating Liquid Glass Search Bar -->
      <div class="search-top-bar lg-slab">
        <div class="search-query-text ${q ? '' : 'is-empty'}">
          ${icon('search', 22)}
          <span>${q ? escapeHtml(q) : '输入片名首字母、或用手机扫码发送任意语言片名'}</span>
        </div>
        <div class="pill-strip">
          ${ui.routeStack.length ? `
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="srch-back" data-action="go-back">${icon('back', 15)} 返回</button>
          ` : ''}
          <button class="tv-btn is-compact ${showKb ? 'is-selected' : ''}" data-focusable="true" data-focus-id="srch-toggle-kb" data-action="search-toggle-show-kb">
            ${showKb ? '收起键盘看全屏结果' : '展开拼音键盘'}
          </button>
          <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="kb-qr" data-action="open-lan-qr">
            ${icon('qr', 15)} 手机扫码传词
          </button>
          ${q ? `<button class="tv-btn is-compact" data-focusable="true" data-focus-id="kb-clear" data-action="search-clear">清空</button>` : ''}
        </div>
      </div>

      ${showKb ? `
        <div class="search-split-grid">
          <div class="glass-panel lg-slab" style="padding:18px">
            <div class="pill-strip" style="margin-bottom:10px">
              <button class="tv-btn is-compact" data-focusable="true" data-focus-id="kb-mode" data-action="search-toggle-kb">
                ${ui.searchKbMode === 't9' ? '切回 26 键' : '切换九宫格'}
              </button>
              <button class="tv-btn is-compact" data-focusable="true" data-focus-id="kb-back" data-action="search-backspace">退格</button>
              <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="kb-submit" data-action="search-run-vod">搜片源</button>
            </div>
            <div class="kb-grid ${ui.searchKbMode === 't9' ? 'is-t9' : ''}">
              ${ui.searchKbMode === 't9'
                ? KEYS_T9.map(
                    (item, i) => `
                    <button class="kb-key" data-focusable="true" data-focus-id="kb-k-${i}" data-action="search-key" data-key="${item.emit}">
                      <span>${item.k}</span><small>${item.sub}</small>
                    </button>`
                  ).join('')
                : KEYS_26.map(
                    (ch, i) => `
                    <button class="kb-key" data-focusable="true" data-focus-id="kb-k-${i}" data-action="search-key" data-key="${ch.toLowerCase()}">
                      ${ch}
                    </button>`
                  ).join('')}
            </div>
          </div>
          ${resultsPaneHtml}
        </div>
      ` : resultsPaneHtml}
    </div>
  `;
}

// ==================== 4. 收藏与播放历史 ====================
export function renderLibraryView(app) {
  const { store, ui } = app;
  const tab = ui.libraryTab || 'works';

  return `
    <div class="library-page stage-enter">
      <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:22px">
        <div class="pill-strip">
          <button class="tv-btn is-compact ${tab === 'works' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="lib-tab-works" data-action="lib-set-tab" data-tab="works">
            作品收藏 (${store.state.workFavorites.length})
          </button>
          <button class="tv-btn is-compact ${tab === 'sources' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="lib-tab-sources" data-action="lib-set-tab" data-tab="sources">
            片源收藏 (${store.state.sourceFavorites.length})
          </button>
          <button class="tv-btn is-compact ${tab === 'history' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="lib-tab-history" data-action="lib-set-tab" data-tab="history">
            全部播放历史 (${store.state.history.length})
          </button>
        </div>
        ${tab === 'history' && store.state.history.length ? `
          <button class="tv-btn is-compact" data-focusable="true" data-focus-id="lib-clear-history" data-action="open-confirm-clear-history">
            ${icon('trash', 16)} 清空全部历史
          </button>
        ` : ''}
      </div>

      ${tab === 'works' ? `
        <div class="poster-grid-5">
          ${store.state.workFavorites.length
            ? store.state.workFavorites
                .map((f, i) => {
                  const w = findWorkById(f.workId) || { id: f.workId, title: f.title, poster: f.poster, source: f.source };
                  return renderPosterCard(w, `lib-work-${i}`, `${f.source === 'bangumi' ? 'Bangumi' : 'TMDB'}${w.year ? ` · ${w.year}` : ''}`);
                })
                .join('')
            : `<div class="glass-panel lg-slab" style="grid-column:1/-1;font-size:16px;color:var(--text-secondary)">暂无作品收藏。在追剧或追番档案页点击收藏即可保存。</div>`}
        </div>
      ` : ''}

      ${tab === 'sources' ? `
        <div class="glass-panel lg-slab">
          <div class="list-stack" style="max-height:460px">
            ${store.state.sourceFavorites.length
              ? store.state.sourceFavorites
                  .map(
                    (f, i) => `
                    <div style="display:flex;align-items:center;gap:12px">
                      <button class="tv-row-item" style="flex:1"
                        data-focusable="true"
                        data-focus-id="lib-src-${i}"
                        data-action="${f.broken ? 'search-for-work' : 'open-entry-lines'}"
                        data-entry-id="${escapeHtml(f.entryId)}"
                        data-query="${escapeHtml(f.title.replace(/（.*）/, ''))}">
                        <div style="min-width:0;flex:1">
                          <div class="row-title">${escapeHtml(f.title)}</div>
                          <div class="row-sub">${escapeHtml(f.siteName)} · 收藏于 ${escapeHtml(f.addedAt)}${f.broken ? ' · 站内条目已失效，点击重新全站搜索' : ''}</div>
                        </div>
                        <span class="status-pill ${f.broken ? 'is-warning' : 'is-success'}">${f.broken ? '重新搜索' : '选集与线路'}</span>
                      </button>
                      <button class="tv-btn is-compact"
                        data-focusable="true"
                        data-focus-id="lib-src-del-${i}"
                        data-action="remove-source-fav"
                        data-entry-id="${escapeHtml(f.entryId)}">
                        ${icon('trash', 15)} 取消收藏
                      </button>
                    </div>`
                  )
                  .join('')
              : `<div style="padding:18px;font-size:16px;color:var(--text-secondary)">暂无片源收藏。在搜索页进入任意站点条目即可收藏。</div>`}
          </div>
        </div>
      ` : ''}

      ${tab === 'history' ? `
        <div class="glass-panel lg-slab">
          <div class="list-stack" style="max-height:460px">
            ${store.state.history.length
              ? store.state.history
                  .map(
                    (h, i) => `
                    <div style="display:flex;align-items:center;gap:12px">
                      <button class="tv-row-item" style="flex:1"
                        data-focusable="true"
                        data-focus-id="lib-hist-play-${i}"
                        data-action="resume-history"
                        data-history-key="${escapeHtml(h.key)}">
                        <div style="min-width:0;flex:1">
                          <div class="row-title">${escapeHtml(h.title)} · ${escapeHtml(h.epLabel)}</div>
                          <div class="row-sub tabular">${escapeHtml(h.siteName)} · ${escapeHtml(h.lineName)} · ${formatTime(h.positionSec)} / ${formatTime(h.durationSec)}</div>
                        </div>
                        <span class="status-pill is-info">${h.section === 'anime' ? '追番' : '追剧'}</span>
                      </button>
                      <button class="tv-btn is-compact"
                        data-focusable="true"
                        data-focus-id="lib-hist-del-${i}"
                        data-action="delete-history-item"
                        data-history-key="${escapeHtml(h.key)}">
                        ${icon('trash', 15)} 删除
                      </button>
                    </div>`
                  )
                  .join('')
              : `<div style="padding:18px;font-size:16px;color:var(--text-secondary)">本机播放历史已清空（作品收藏与片源收藏均完整保留）。</div>`}
          </div>
        </div>
      ` : ''}
    </div>
  `;
}

// ==================== 5. APPLE TVOS 27 SETTINGS EXPERIENCE ====================
const SETTING_SECTIONS = [
  { id: 'appearance', label: '外观、动效与声音', sub: '主题 · 动效 · 触控与遥控', icon: 'sun', color: '#E5A93C' },
  { id: 'sources', label: '资料源与点播源包', sub: 'TMDB · Bangumi · Source Pack', icon: 'layers', color: '#F25590' },
  { id: 'iptv', label: '电视订阅源', sub: 'M3U / TVBox 多源管理', icon: 'tv', color: '#1DB99C' },
  { id: 'pan', label: '网盘凭据与临时副本', sub: '九大网盘本机授权管理', icon: 'cloud', color: '#D97706' },
  { id: 'cast', label: '投屏接收端', sub: '仅接收局域网投屏', icon: 'cast', color: '#F04A36' },
  { id: 'demo', label: '数据复位与演示', sub: '空状态与完整演示切换', icon: 'refresh', color: '#64748B' },
];

function renderSwitch(on) {
  return `<span class="tv-switch ${on ? 'is-on' : ''}"><span class="tv-switch-knob"></span></span>`;
}

export function renderSettingsView(app) {
  const { store, ui, focus } = app;
  const sec = ui.settingsSection || 'appearance';
  const s = store.state;

  let paneHtml = '';
  if (sec === 'appearance') {
    paneHtml = `
      <div class="hero-lockup-sub" style="margin-bottom:6px">APPEARANCE & INTERACTION</div>
      <h2 style="margin:0 0 18px;font-size:26px;font-weight:500">外观、动效与交互</h2>

      <div class="theme-preview-grid">
        <button class="theme-preview-card ${s.theme === 'dark' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="set-theme-dark" data-action="set-theme-explicit" data-theme-val="dark">
          <div class="theme-mini-screen is-dark-demo">
            <div class="theme-mini-pill"></div>
            <div style="font-size:13px;font-weight:600">影院深色 Obsidian</div>
          </div>
          <div style="display:flex;align-items:center;justify-content:space-between;padding:0 4px">
            <span style="font-size:14px;font-weight:550">影院深色玻璃</span>
            <span class="status-pill ${s.theme === 'dark' ? 'is-success' : 'is-info'}">${s.theme === 'dark' ? '使用中' : '切换'}</span>
          </div>
        </button>

        <button class="theme-preview-card ${s.theme === 'light' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="set-theme-light" data-action="set-theme-explicit" data-theme-val="light">
          <div class="theme-mini-screen is-light-demo">
            <div class="theme-mini-pill"></div>
            <div style="font-size:13px;font-weight:600">暖瓷浅色 Porcelain</div>
          </div>
          <div style="display:flex;align-items:center;justify-content:space-between;padding:0 4px">
            <span style="font-size:14px;font-weight:550">暖瓷日间晶雾</span>
            <span class="status-pill ${s.theme === 'light' ? 'is-success' : 'is-info'}">${s.theme === 'light' ? '使用中' : '切换'}</span>
          </div>
        </button>
      </div>

      <div class="list-stack" style="max-height:none">
        <button class="tv-row-item" data-focusable="true" data-focus-id="set-motion" data-action="toggle-reduced-motion">
          <div style="flex:1"><div class="row-title">减少动态效果</div><div class="row-sub">关闭缩放与弹性滑移，切为瞬时响应</div></div>
          ${renderSwitch(s.reducedMotion)}
        </button>
        <button class="tv-row-item" data-focusable="true" data-focus-id="set-sound" data-action="toggle-sound-fx">
          <div style="flex:1"><div class="row-title">遥控器轻触音效</div><div class="row-sub">方向键移动、确认与返回时的微声反馈</div></div>
          ${renderSwitch(focus.audio.enabled)}
        </button>
        <button class="tv-row-item" data-focusable="true" data-focus-id="set-autonext" data-action="toggle-auto-next">
          <div style="flex:1"><div class="row-title">点播自动连播下一集</div><div class="row-sub">首次默认开启，本机持久记住你的选择</div></div>
          ${renderSwitch(s.autoNextEpisode)}
        </button>
        <button class="tv-row-item" data-focusable="true" data-focus-id="set-stats" data-action="toggle-stats-always">
          <div style="flex:1"><div class="row-title">播放器指标常显</div><div class="row-sub">正常播放时在左上角常显分辨率、线路与实时网速</div></div>
          ${renderSwitch(s.statsAlwaysOn)}
        </button>
      </div>
    `;
  } else if (sec === 'sources') {
    paneHtml = `
      <div class="hero-lockup-sub" style="margin-bottom:6px">METADATA & SOURCE PACK</div>
      <h2 style="margin:0 0 18px;font-size:26px;font-weight:500">资料源与点播源包</h2>
      <div class="list-stack" style="max-height:none">
        <button class="tv-row-item" data-focusable="true" data-focus-id="set-tmdb-open" data-action="open-tmdb-setup">
          <div style="flex:1">
            <div class="row-title">TMDB 资料库配置（API 与图片加速地址独立）</div>
            <div class="row-sub">${s.tmdb.apiKey ? `默认地区 ${s.tmdb.defaultRegion} · API: ${s.tmdb.apiBase}` : '尚未配置 TMDB API Key'}</div>
          </div>
          <span class="status-pill ${s.tmdb.apiKey ? 'is-success' : 'is-warning'}">${s.tmdb.apiKey ? '已就绪' : '需配置'}</span>
        </button>
        <button class="tv-row-item" data-focusable="true" data-focus-id="set-bgm-open" data-action="open-bgm-setup">
          <div style="flex:1">
            <div class="row-title">Bangumi 追番独立加速源</div>
            <div class="row-sub">${escapeHtml(s.bangumi.accelBase)}</div>
          </div>
          <span class="status-pill is-info">修改地址</span>
        </button>
        <button class="tv-row-item" data-focusable="true" data-focus-id="set-pack-open" data-action="open-pack-setup">
          <div style="flex:1">
            <div class="row-title">点播源包（Source Pack v1 单活动多站点）</div>
            <div class="row-sub">${s.sourcePack ? `${s.sourcePack.name} · ${s.sourcePack.sites.length} 个聚合站点 · ${s.sourcePack.updatedAt}` : '当前无活动源包'}</div>
          </div>
          <span class="status-pill ${s.sourcePack ? 'is-success' : 'is-warning'}">${s.sourcePack ? '已激活' : '未配置'}</span>
        </button>
      </div>
    `;
  } else if (sec === 'iptv') {
    paneHtml = `
      <div style="display:flex;align-items:flex-end;justify-content:space-between;margin-bottom:18px">
        <div>
          <div class="hero-lockup-sub" style="margin-bottom:6px">IPTV SUBSCRIPTIONS</div>
          <h2 style="margin:0;font-size:26px;font-weight:500">电视订阅源 (${s.tvSources.length})</h2>
        </div>
        <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="set-tv-add" data-action="open-add-tv-source">+ 添加源</button>
      </div>
      <div class="list-stack" style="max-height:420px">
        ${s.tvSources.length
          ? s.tvSources
              .map(
                (src, idx) => `
                <div class="tv-row-item" style="justify-content:space-between">
                  <div style="min-width:0;flex:1">
                    <div class="row-title">${escapeHtml(src.name)}</div>
                    <div class="row-sub">${escapeHtml(src.url)} · 上次刷新 ${escapeHtml(src.lastRefreshed)}</div>
                  </div>
                  <button class="tv-btn is-compact" data-focusable="true" data-focus-id="set-tv-ref-${idx}" data-action="tv-refresh-source" data-source-id="${src.id}">手动刷新</button>
                </div>`
              )
              .join('')
          : `<div style="font-size:16px;color:var(--text-secondary)">尚未添加任何电视源，点击右上角添加。</div>`}
      </div>
    `;
  } else if (sec === 'pan') {
    paneHtml = `
      <div class="hero-lockup-sub" style="margin-bottom:6px">CLOUD DRIVE CREDENTIALS</div>
      <h2 style="margin:0 0 8px;font-size:26px;font-weight:500">九大网盘本机凭据与临时副本</h2>
      <p style="margin:0 0 18px;font-size:14px;color:var(--text-secondary)">「清除本机凭据」与「清理 IrisopticTemp 播放临时副本」严格分离，绝不误删用户自有文件。</p>
      <div class="pan-grid-3">
        ${PAN_PROVIDERS.map((p, idx) => {
          const st = s.panCreds[p.id] || { status: 'none', tempFilesCount: 0 };
          return `
            <div class="pan-tile">
              <div style="display:flex;align-items:center;justify-content:space-between;gap:8px">
                <strong style="font-size:15px">${escapeHtml(p.name)}</strong>
                <span class="status-pill ${st.status === 'valid' ? 'is-success' : st.status === 'expired' ? 'is-warning' : 'is-info'}" style="font-size:11px;padding:3px 9px">
                  ${st.status === 'valid' ? '已授权' : st.status === 'expired' ? '已失效' : '未登录'}
                </span>
              </div>
              <div style="font-size:12px;color:var(--text-muted)">${escapeHtml(p.methodLabels.join(' · '))}</div>
              <div class="pill-strip" style="margin-top:4px;gap:6px">
                <button class="tv-btn is-compact" style="height:32px;padding:0 12px;font-size:12px" data-focusable="true" data-focus-id="pan-login-${idx}" data-action="open-pan-auth" data-pan-id="${p.id}">
                  ${st.status === 'valid' ? '重登' : '授权'}
                </button>
                ${st.status !== 'none' ? `
                  <button class="tv-btn is-compact" style="height:32px;padding:0 12px;font-size:12px" data-focusable="true" data-focus-id="pan-clear-${idx}" data-action="pan-clear-creds" data-pan-id="${p.id}">清除凭据</button>
                ` : ''}
                ${st.tempFilesCount > 0 ? `
                  <button class="tv-btn is-compact" style="height:32px;padding:0 12px;font-size:12px" data-focusable="true" data-focus-id="pan-clean-${idx}" data-action="pan-cleanup-temp" data-pan-id="${p.id}">清副本(${st.tempFilesCount})</button>
                ` : ''}
              </div>
            </div>
          `;
        }).join('')}
      </div>
    `;
  } else if (sec === 'cast') {
    paneHtml = `
      <div class="hero-lockup-sub" style="margin-bottom:6px">LAN CAST RECEIVER</div>
      <h2 style="margin:0 0 10px;font-size:26px;font-weight:500">TV 投屏接收端</h2>
      <p style="margin:0 0 20px;font-size:15px;line-height:1.6;color:var(--text-secondary)">
        Android TV 仅作为局域网投屏接收端（不提供投屏发起入口）。开启接收后，手机或 Windows 选中本机即可直接开始点播或电视频道投屏。
      </p>
      <div class="list-stack" style="max-height:none">
        <button class="tv-row-item" data-focusable="true" data-focus-id="set-cast-toggle" data-action="toggle-receiver">
          <div style="flex:1"><div class="row-title">开启局域网投屏接收</div><div class="row-sub">设备名称：客厅 · Irisoptic TV（192.168.1.42）</div></div>
          ${renderSwitch(s.cast.receiverEnabled)}
        </button>
        <button class="tv-row-item" data-focusable="true" data-focus-id="set-cast-sim-vod" data-action="sim-receive-vod">
          <div style="flex:1"><div class="row-title">模拟接收：手机端投出点播《潮汐之镜》</div><div class="row-sub">演示 TV 端接管远端进度、状态回报与停止接收</div></div>
          <span class="status-pill is-info">演示</span>
        </button>
        <button class="tv-row-item" data-focusable="true" data-focus-id="set-cast-sim-tv" data-action="sim-receive-tv">
          <div style="flex:1"><div class="row-title">模拟接收：手机端投出电视《CCTV-1 综合》</div><div class="row-sub">演示直播时刻起播与远端换源换台接管</div></div>
          <span class="status-pill is-info">演示</span>
        </button>
      </div>
    `;
  } else {
    paneHtml = `
      <div class="hero-lockup-sub" style="margin-bottom:6px">DEMO PRESETS & RESET</div>
      <h2 style="margin:0 0 10px;font-size:26px;font-weight:500">数据复位与演示模拟</h2>
      <p style="margin:0 0 20px;font-size:15px;color:var(--text-secondary)">随时在「首次空状态」与「完整演示状态」之间切换，便于逐项复现全部验收路径。</p>
      <div class="list-stack" style="max-height:none">
        <button class="tv-row-item" data-focusable="true" data-focus-id="set-reset-fresh" data-action="preset-fresh">
          <div style="flex:1"><div class="row-title">重置为首次空状态</div><div class="row-sub">清空 TMDB Key、点播源包、电视源、收藏与历史</div></div>
          <span class="status-pill is-warning">空状态</span>
        </button>
        <button class="tv-row-item" data-focusable="true" data-focus-id="set-reset-demo" data-action="preset-demo">
          <div style="flex:1"><div class="row-title">恢复完整演示数据</div><div class="row-sub">恢复演示 Key、5 站点源包、双电视源、双收藏与续播记录</div></div>
          <span class="status-pill is-success">演示数据</span>
        </button>
      </div>
    `;
  }

  return `
    <div class="settings-shell stage-enter">
      <div>
        <div class="settings-brand-card lg-slab">
          <img src="${escapeHtml(brandIconSrc(s.theme, 'transparent'))}" alt="Irisoptic" />
          <div style="min-width:0;flex:1">
            <div style="font-size:18px;font-weight:600">Irisoptic TV</div>
            <div style="margin-top:2px;font-size:12px;color:var(--text-muted)">
              ${s.theme === 'dark' ? '影院深色' : '暖瓷浅色'} · ${s.sourcePack ? `${s.sourcePack.sites.length} 站源包` : '未配源包'}
            </div>
          </div>
        </div>

        <div class="glass-panel lg-slab" style="padding:14px 12px">
          <div class="list-stack" style="max-height:none">
            ${SETTING_SECTIONS.map(
              (item) => `
              <button class="tv-row-item ${item.id === sec ? 'is-selected' : ''}"
                data-focusable="true"
                data-focus-id="set-nav-${item.id}"
                data-action="settings-select-section"
                data-section="${item.id}">
                <span class="settings-icon-badge" style="background:${item.color}">${icon(item.icon, 17)}</span>
                <div style="min-width:0;flex:1">
                  <div class="row-title">${escapeHtml(item.label)}</div>
                  <div class="row-sub">${escapeHtml(item.sub)}</div>
                </div>
              </button>`
            ).join('')}
          </div>
        </div>
      </div>
      <div class="glass-panel lg-slab" style="padding:28px 32px">${paneHtml}</div>
    </div>
  `;
}
