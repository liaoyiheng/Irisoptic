/**
 * Irisoptic TV — Fullscreen Cinema Player (VOD / Live / TV) + Frosted Glass Drawers & Modals
 * Strict rules:
 *  - ZERO cast initiate button anywhere on TV!
 *  - VOD: Left/Right seeks ONLY when timeline seek bar (#vod-seek-bar) is focused.
 *  - TV: Controls hidden -> Up/Down channel surf + 0-9 4-digit OSD; Enter opens OSD focusing 频道与换源.
 *  - Telemetry: Inline actual decoded resolution (or tier name) + line + download speed (no fake 0/1080p!).
 *  - Auth cancel restores exact previous episode, line, and focus.
 */

import { TMDB_DISCOVER_FILTERS, findWorkById } from '../../shared/data/catalog.js';
import { VOD_SOURCE_ENTRIES, findSourceEntryById, paginateEpisodes } from '../../shared/data/sources.js';
import { LIVE_ROOMS, DEFERRED_LIVE_PLATFORMS, findLiveRoomById } from '../../shared/data/live_tv.js';
import { PAN_PROVIDERS, LAN_MOBILE_INPUT_PRESETS } from '../../shared/data/pan_cast.js';
import { icon, formatTime, renderDemoQrSvg } from '../../shared/core/icons.js';
import { escapeHtml } from './views_home.js';
import { formatInlineTelemetry } from './views_media.js';

// ==================== FLAGSHIP APPLE TV (tvOS 26/27) DETACHED LIQUID GLASS PLAYER ====================
export function renderFullscreenPlayer(app) {
  const { store, player, ui } = app;
  const p = player.state;
  const mode = p.mode;
  const osdVisible = ui.playerOsdVisible;
  const telemetry = formatInlineTelemetry(p);
  const pct = p.durationSec > 0 ? Math.min(100, (p.positionSec / p.durationSec) * 100) : 0;
  const bufPct = p.durationSec > 0 ? Math.min(100, ((p.positionSec + p.bufferSec) / p.durationSec) * 100) : 0;
  const remainSec = Math.max(0, (p.durationSec || 0) - (p.positionSec || 0));
  const now = new Date();
  const clockStr = `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`;

  // Active VOD episode count / line label for sleek dock badges
  let vodEpBadge = '';
  let vodLineShort = '';
  if (mode === 'vod' && ui.vodContext) {
    const entry = findSourceEntryById(ui.vodContext.entryId);
    const line = entry?.lines.find((l) => l.id === ui.vodContext.lineId);
    if (line?.episodes?.length) vodEpBadge = `${String(ui.vodContext.ep).padStart(2, '0')}/${line.episodes.length}`;
    if (line?.qualityTier) vodLineShort = line.qualityTier;
  }

  // Active TV channel for EPG timeline
  let activeTvCh = null;
  if (mode === 'tv') {
    const src = store.state.tvSources.find((s) => s.id === ui.tvPlayingSourceId) || store.state.tvSources[0];
    for (const g of src?.groups || []) {
      const hit = g.channels.find((c) => c.id === ui.tvChannelId);
      if (hit) activeTvCh = hit;
    }
  }

  let centerOrbsHtml = '';
  let bottomOsdHtml = '';

  if (mode === 'vod') {
    const scrubLeft = Math.max(10, Math.min(90, pct));
    centerOrbsHtml = `
      <div class="player-center-orbs">
        <button class="player-orb-btn lg-orb" data-focusable="true" data-focus-id="pl-prev" data-action="vod-prev-ep" title="上一集" aria-label="上一集">
          ${icon('prev', 22)}
        </button>
        <button class="player-orb-btn is-hero-orb lg-orb" data-focusable="true" data-focus-id="pl-play" data-action="player-toggle-play" title="${p.isPlaying ? '暂停' : '播放'}" aria-label="${p.isPlaying ? '暂停' : '播放'}">
          ${icon(p.isPlaying ? 'pause' : 'play', 30)}
        </button>
        <button class="player-orb-btn lg-orb" data-focusable="true" data-focus-id="pl-next" data-action="vod-next-ep" title="下一集" aria-label="下一集">
          ${icon('next', 22)}
        </button>
      </div>
    `;

    bottomOsdHtml = `
      <div id="vod-seek-bar" class="player-timeline-float" data-focusable="true" data-focus-id="vod-seek-bar" data-action="player-toggle-play">
        <div id="vod-scrub-card" class="vod-scrub-preview lg-slab" style="left:${scrubLeft}%">
          ${p.cover ? `<img src="${escapeHtml(p.cover)}" alt="" />` : ''}
          <div class="vod-scrub-caption tabular">
            <span id="vod-scrub-time">${formatTime(p.positionSec)}</span>
            <span style="opacity:0.65;font-weight:500">${escapeHtml(p.subtitle || '当前章节')}</span>
          </div>
        </div>
        <div class="player-seek-meta tabular">
          <span id="vod-time-label">${formatTime(p.positionSec)} <span style="opacity:0.60;font-weight:500;margin-left:8px">剩余 -${formatTime(remainSec)}</span></span>
          <span style="opacity:0.64;font-size:12px;font-weight:500">聚焦进度条时 ←/→ 步进 ±15s · 平板横拖快进</span>
          <span>${formatTime(p.durationSec)}</span>
        </div>
        <div class="player-seek-track">
          <div id="vod-buf-fill" class="player-seek-buf" style="width:${bufPct}%"></div>
          <div id="vod-pos-fill" class="player-seek-fill" style="width:${pct}%"></div>
          <div id="vod-pos-thumb" class="player-seek-thumb" style="left:${pct}%"></div>
        </div>
      </div>

      <div class="player-dock-bar">
        <div class="player-dock-island lg-glass">
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-eps" data-action="open-vod-episodes">
            ${icon('grid', 15)} <span>选集</span> ${vodEpBadge ? `<span class="pill-sub tabular">${vodEpBadge}</span>` : ''}
          </button>
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-lines" data-action="open-vod-lines">
            ${icon('layers', 15)} <span>换线</span> ${vodLineShort ? `<span class="pill-sub">${escapeHtml(vodLineShort)}</span>` : ''}
          </button>
        </div>

        <div class="player-dock-island lg-glass">
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-tracks" data-action="open-vod-tracks">
            ${icon('subtitles', 15)} <span>音轨 · 字幕</span>
          </button>
          <button class="player-pill-item ${p.danmakuOn ? 'is-active-toggle' : ''}" data-focusable="true" data-focus-id="pl-dm-cfg" data-action="open-danmaku-settings">
            ${p.danmakuOn ? '<i class="player-active-dot"></i>' : ''}<span>弹幕</span>
          </button>
          <button class="player-pill-item tabular" data-focusable="true" data-focus-id="pl-speed" data-action="vod-cycle-speed">
            <span>${p.speedRate}×</span>
          </button>
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-vid-cfg" data-action="open-video-settings">
            <span>画质 · 比例</span>
          </button>
          <button class="player-pill-item ${store.state.autoNextEpisode ? 'is-active-toggle' : ''}" data-focusable="true" data-focus-id="pl-auto" data-action="toggle-auto-next">
            <span>连播:${store.state.autoNextEpisode ? '开' : '关'}</span>
          </button>
        </div>
      </div>
    `;
  } else if (mode === 'live') {
    const room = findLiveRoomById(ui.liveRoomId);
    bottomOsdHtml = `
      <div style="display:flex;align-items:center;justify-content:space-between;font-size:13px;color:rgba(255,255,255,0.82);padding:0 4px;text-shadow:0 1px 10px rgba(0,0,0,0.7)">
        <div style="display:flex;align-items:center;gap:10px">
          <span class="live-pulse-pill" style="padding:3px 10px;font-size:11px"><i class="live-pulse-dot"></i>LIVE</span>
          <span>${escapeHtml(room.platformName)} · ${escapeHtml(room.categoryName)} · 主播 ${escapeHtml(room.host)}</span>
          ${room.status !== 'offline' ? `<span class="tabular" style="color:var(--video-accent);font-weight:600">${escapeHtml(room.popularityLabel)}</span>` : ''}
        </div>
        <span style="opacity:0.72">弹幕 ${p.danmakuOn ? `${p.danmakuFontSize}px · ${Math.round(p.danmakuOpacity * 100)}%` : '关'}</span>
      </div>

      <div class="player-dock-bar">
        <div class="player-dock-island lg-glass">
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-live-rooms" data-action="open-live-rooms-drawer">原位换房</button>
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-live-lines" data-action="open-live-lines">${icon('layers', 14)} 清晰度</button>
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-live-refresh" data-action="live-retry">${icon('refresh', 14)} 刷新</button>
          ${room?.supportsTimeshift ? `<button class="player-pill-item" data-focusable="true" data-focus-id="pl-backlive" data-action="live-back-live">最新时刻</button>` : ''}
        </div>

        <div class="player-dock-island lg-glass">
          <button class="player-pill-item ${p.danmakuOn ? 'is-active-toggle' : ''}" data-focusable="true" data-focus-id="pl-dm-cfg" data-action="open-danmaku-settings">${p.danmakuOn ? '<i class="player-active-dot"></i>' : ''}弹幕</button>
          <button class="player-pill-item ${ui.liveChatOpen ? 'is-active-toggle' : ''}" data-focusable="true" data-focus-id="pl-live-chat" data-action="toggle-live-chat">聊天:${ui.liveChatOpen ? '开' : '关'}</button>
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-vid-cfg" data-action="open-video-settings">${escapeHtml(p.aspect)}</button>
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-mute" data-action="player-toggle-mute">${icon(p.muted ? 'mute' : 'volume', 14)} ${p.muted ? '静音' : `${p.volume}%`}</button>
        </div>
      </div>
    `;
  } else {
    const epgNow = activeTvCh?.epg?.current;
    const epgNext = activeTvCh?.epg?.next;
    const epgPct = epgNow ? Math.round(epgNow.progress * 100) : 0;
    bottomOsdHtml = `
      <div style="display:flex;flex-direction:column;gap:9px">
        <div style="display:flex;align-items:center;justify-content:space-between;font-size:13px;text-shadow:0 1px 10px rgba(0,0,0,0.72)">
          <span style="color:#FFFFFF;font-weight:600">
            ${epgNow ? `正在播出：${escapeHtml(epgNow.title)}` : '当前频道暂无节目单（实时直播中）'}
          </span>
          <span class="tabular" style="color:rgba(255,255,255,0.78)">
            ${epgNow ? `${epgNow.start} – ${epgNow.end}` : '直播不可拖动'}
            ${epgNext ? ` · 下档：${escapeHtml(epgNext.title)}` : ''}
          </span>
        </div>
        <div class="player-seek-track" style="height:4px">
          <div class="player-seek-fill" style="width:${epgNow ? epgPct : 100}%"></div>
        </div>
      </div>

      <div class="player-dock-bar">
        <div class="player-dock-island lg-glass">
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-tv-channels" data-action="open-tv-channel-drawer">${icon('tv', 15)} 频道与换源</button>
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-tv-prev" data-action="tv-step-channel" data-delta="-1">上一台</button>
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-tv-next" data-action="tv-step-channel" data-delta="1">下一台</button>
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-tv-lines" data-action="open-tv-lines-drawer">${icon('layers', 14)} 切换线路</button>
        </div>

        <div class="player-dock-island lg-glass">
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-vid-cfg" data-action="open-video-settings">画面:${escapeHtml(p.aspect)}</button>
          <button class="player-pill-item" data-focusable="true" data-focus-id="pl-mute" data-action="player-toggle-mute">${icon(p.muted ? 'mute' : 'volume', 14)} ${p.muted ? '静音' : `${p.volume}%`}</button>
        </div>
      </div>
    `;
  }

  const chatMsgs = ui.liveChatMessages || [];
  const showLiveChat = mode === 'live' && ui.liveChatOpen;

  return `
    <div class="player-stage-wrap">
      <div class="player-video-pane">
        <canvas id="full-player-canvas" class="player-canvas-full" width="1280" height="720"></canvas>

        ${store.state.statsAlwaysOn && !osdVisible && p.phase === 'playing' ? `
          <div id="always-stats-bar" class="player-always-stats lg-glass tabular">${escapeHtml(telemetry)}</div>
        ` : ''}

        ${ui.tvDigitBuffer ? `
          <div class="tv-digit-osd lg-slab">
            <div style="font-size:13px;color:rgba(255,255,255,0.72)">频道直选（1.2秒或确认提交）</div>
            <div class="tv-digit-code tabular">${escapeHtml(ui.tvDigitBuffer)}</div>
          </div>
        ` : ''}

        ${mode === 'tv' && !osdVisible && ui.tvSurfBanner ? `
          <div class="tv-surf-banner lg-slab">
            <div>
              <div class="tabular" style="font-size:26px;font-weight:600">${escapeHtml(ui.tvSurfBanner.num)} · ${escapeHtml(ui.tvSurfBanner.name)}</div>
              <div style="margin-top:4px;font-size:15px;color:rgba(255,255,255,0.72)">${escapeHtml(ui.tvSurfBanner.sourceName)} · ${escapeHtml(ui.tvSurfBanner.lineName)}</div>
            </div>
            <div style="text-align:right">
              <div style="font-size:16px;font-weight:550">${escapeHtml(ui.tvSurfBanner.epgNow || '暂无节目单')}</div>
              <div style="margin-top:4px;font-size:14px;color:rgba(255,255,255,0.70)">↑↓ 换台 · 0-9 选台 · 确认键打开频道与换源</div>
            </div>
          </div>
        ` : ''}

        ${p.phase === 'resolving' || p.phase === 'connecting' || p.phase === 'buffering' ? `
          <div class="player-center-card lg-slab">
            <div style="font-size:20px;font-weight:600">${p.phase === 'resolving' ? '正在解析播放地址…' : p.phase === 'connecting' ? '正在连接媒体并等待首帧…' : '网络缓冲中…'}</div>
            <div style="margin-top:8px;font-size:15px;color:rgba(255,255,255,0.72)">${escapeHtml(p.lineName)}</div>
          </div>
        ` : ''}

        ${p.phase === 'gesture_required' ? `
          <div class="player-center-card lg-slab">
            <div style="font-size:22px;font-weight:600">官方播放器需要确认起播</div>
            <p style="margin:10px 0 20px;font-size:16px;color:rgba(255,255,255,0.74)">${escapeHtml(p.title)}</p>
            <button class="tv-btn is-primary" data-focusable="true" data-focus-id="pl-gesture-go" data-action="player-gesture-play">${icon('play', 18)} 立即播放</button>
          </div>
        ` : ''}

        ${p.phase === 'error' ? `
          <div class="player-center-card lg-slab">
            <div style="font-size:22px;font-weight:600;color:var(--status-error-fg)">播放失败</div>
            <p style="margin:10px 0 20px;font-size:16px;line-height:1.6;color:rgba(255,255,255,0.76)">${escapeHtml(p.errorMsg)}</p>
            <div class="pill-strip" style="justify-content:center">
              <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="pl-err-retry" data-action="player-retry">重试</button>
              ${mode === 'vod' ? `<button class="tv-btn is-compact" data-focusable="true" data-focus-id="pl-err-alt" data-action="open-vod-lines">切换线路</button>` : ''}
              ${mode === 'live' ? `<button class="tv-btn is-compact" data-focusable="true" data-focus-id="pl-err-alt" data-action="open-live-rooms-drawer">原位换房</button>` : ''}
              ${mode === 'tv' ? `<button class="tv-btn is-compact" data-focusable="true" data-focus-id="pl-err-alt" data-action="open-tv-channel-drawer">选其他频道</button>` : ''}
              <button class="tv-btn is-compact" data-focusable="true" data-focus-id="pl-err-exit" data-action="exit-fullscreen-player">返回</button>
            </div>
          </div>
        ` : ''}

        <div id="player-gesture-hud" class="gesture-hud lg-slab" style="display:none"></div>

        <div class="player-osd ${osdVisible ? 'is-visible' : ''}">
          <div class="player-osd-top">
            <div class="player-top-identity">
              <button class="player-back-orb lg-orb" data-focusable="true" data-focus-id="pl-exit" data-action="exit-fullscreen-player" title="返回退出播放" aria-label="退出播放">
                ${icon('back', 20)}
              </button>
              <div style="min-width:0;flex:1">
                <div class="player-osd-title-row">
                  <h2 class="player-osd-title">${escapeHtml(p.title)}</h2>
                  ${mode === 'vod' && p.subtitle ? `<span class="player-ep-badge">${escapeHtml(p.subtitle)}</span>` : ''}
                </div>
                <div class="player-osd-sub">
                  ${mode === 'vod'
                    ? `${escapeHtml(p.sourceLabel)} · ${escapeHtml(p.lineName)} · 音轨：${escapeHtml(p.audioTrack)}`
                    : `${escapeHtml(p.subtitle)} · ${escapeHtml(p.sourceLabel)}`}
                </div>
              </div>
            </div>

            <div class="player-top-right">
              <button class="player-telemetry-pill lg-glass tabular" data-focusable="true" data-focus-id="pl-stats" data-action="open-stats-modal" title="查看详细流统计">
                <span id="full-osd-telemetry" class="video-realm-label">${escapeHtml(telemetry || '正在采样…')}</span>
                ${p.bufferSec > 0 ? `<span style="opacity:0.65">缓冲 ${p.bufferSec.toFixed(1)}s</span>` : ''}
                <span style="opacity:0.42">|</span>
                <span style="opacity:0.90">${clockStr}</span>
              </button>
            </div>
          </div>

          ${p.phase === 'playing' || p.phase === 'paused' || p.phase === 'ended' ? centerOrbsHtml : ''}

          <div class="player-osd-bottom">${bottomOsdHtml}</div>
        </div>
      </div>

      ${showLiveChat ? `
        <aside class="live-chat-panel lg-slab">
          <div class="live-chat-head">
            <span style="display:inline-flex;align-items:center;gap:8px"><i class="live-pulse-dot" style="background:#F04A36"></i> 实时互动弹幕</span>
            <span class="tabular" style="font-size:12px;color:rgba(255,255,255,0.56)">已连入 WebSocket</span>
          </div>
          <div id="live-chat-feed" class="live-chat-feed">
            ${chatMsgs.map((m) => `
              <div class="chat-msg">
                ${m.badge ? `<span class="chat-badge">${escapeHtml(m.badge)}</span>` : ''}
                <span class="chat-user">${escapeHtml(m.user)}:</span>
                <span>${escapeHtml(m.text)}</span>
              </div>
            `).join('')}
          </div>
          <div class="live-chat-foot">
            <span>屏蔽词：${escapeHtml((p.danmakuBlockKeywords || []).join(' / '))}</span>
            <span>TV 纯净观看模式</span>
          </div>
        </aside>
      ` : ''}
    </div>
  `;
}

// ==================== GLASS OVERLAYS & DRAWERS ====================
export function renderOverlay(app) {
  const { store, ui, player } = app;
  const ov = ui.overlay;
  if (!ov) return { html: '', isDrawer: false };

  // 1. TMDB Discover Drawer (Movie vs TV Discover cleanly separated!)
  if (ov.type === 'discover') {
    const d = ui.discover;
    const isMovie = d.mediaType === 'movie';
    const spec = isMovie ? TMDB_DISCOVER_FILTERS.movie : TMDB_DISCOVER_FILTERS.tv;
    return {
      isDrawer: true,
      html: `
        <div class="glass-drawer lg-slab">
          <h2 style="margin:0 0 8px;font-size:26px">分类筛选（TMDB Discover）</h2>
          <p style="margin:0 0 20px;font-size:14px;color:var(--text-muted)">出品地区筛选仅作用于本次查询，独立于默认地区（${store.state.tmdb.defaultRegion}）。</p>

          <div style="margin-bottom:18px">
            <div style="font-size:14px;color:var(--text-muted);margin-bottom:8px">媒体类型</div>
            <div class="pill-strip">
              <button class="tv-btn is-compact ${d.mediaType === 'all' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-m-all" data-action="discover-set" data-field="mediaType" data-value="all">全部</button>
              <button class="tv-btn is-compact ${d.mediaType === 'tv' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-m-tv" data-action="discover-set" data-field="mediaType" data-value="tv">剧集 / 纪录 / 综艺</button>
              <button class="tv-btn is-compact ${d.mediaType === 'movie' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-m-movie" data-action="discover-set" data-field="mediaType" data-value="movie">电影</button>
            </div>
          </div>

          <div style="margin-bottom:18px">
            <div style="font-size:14px;color:var(--text-muted);margin-bottom:8px">类型</div>
            <div class="pill-strip">
              ${spec.genres.map((g, i) => `
                <button class="tv-btn is-compact ${d.genre === g.id ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-g-${i}" data-action="discover-set" data-field="genre" data-value="${g.id}">${escapeHtml(g.label)}</button>
              `).join('')}
            </div>
          </div>

          <div style="margin-bottom:18px">
            <div style="font-size:14px;color:var(--text-muted);margin-bottom:8px">排序方式</div>
            <div class="pill-strip">
              ${spec.sorts.map((s, i) => `
                <button class="tv-btn is-compact ${d.sort === s.id ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-s-${i}" data-action="discover-set" data-field="sort" data-value="${s.id}">${escapeHtml(s.label)}</button>
              `).join('')}
            </div>
          </div>

          <div style="margin-bottom:18px">
            <div style="font-size:14px;color:var(--text-muted);margin-bottom:8px">本次出品地区（独立于默认地区）</div>
            <div class="pill-strip">
              ${spec.originRegions.map((r, i) => `
                <button class="tv-btn is-compact ${d.originRegion === r.id ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-r-${i}" data-action="discover-set" data-field="originRegion" data-value="${r.id}">${escapeHtml(r.label)}</button>
              `).join('')}
            </div>
          </div>

          <div style="margin-bottom:24px">
            <div style="font-size:14px;color:var(--text-muted);margin-bottom:8px">年份</div>
            <div class="pill-strip">
              ${spec.years.map((y, i) => `
                <button class="tv-btn is-compact ${d.year === y ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-y-${i}" data-action="discover-set" data-field="year" data-value="${y}">${y}</button>
              `).join('')}
            </div>
          </div>

          <div class="pill-strip">
            <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="disc-done" data-action="close-overlay">完成筛选</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="disc-reset" data-action="discover-reset">重置条件</button>
          </div>
        </div>
      `,
    };
  }

  // 2. VOD Source / Line / Episode Picker Drawer
  if (ov.type === 'vod-picker') {
    const entries = ov.entryId
      ? [findSourceEntryById(ov.entryId)].filter(Boolean)
      : VOD_SOURCE_ENTRIES.filter((e) => e.workId === ov.workId);
    const activeEntry = entries.find((e) => e.entryId === ov.selectedEntryId) || entries[0];
    if (!activeEntry) {
      return {
        isDrawer: true,
        html: `
          <div class="glass-drawer lg-slab">
            <h2 style="margin:0 0 12px;font-size:24px">暂无直达片源</h2>
            <p style="font-size:16px;color:var(--text-secondary)">当前活动源包下未命中该作品，可带原词前往跨站搜索。</p>
            <div class="pill-strip" style="margin-top:20px">
              <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="vp-go-search" data-action="search-pick-suggestion" data-query="${escapeHtml(ov.workTitle || '')}">带原词去搜索</button>
              <button class="tv-btn is-compact" data-focusable="true" data-focus-id="vp-close" data-action="close-overlay">返回</button>
            </div>
          </div>
        `,
      };
    }
    const activeLine = activeEntry.lines.find((l) => l.id === ov.selectedLineId) || activeEntry.lines[0];
    const isSrcFav = store.isSourceFavorite(activeEntry.entryId);
    const needsSeasonAuth =
      activeLine.wholeSeasonPlaceholder &&
      store.state.panCreds[activeLine.panId]?.status !== 'valid';

    return {
      isDrawer: true,
      html: `
        <div class="glass-drawer lg-slab">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:14px">
            <h2 style="margin:0;font-size:22px">${escapeHtml(activeEntry.cleanTitle || activeEntry.title)}</h2>
            <button class="tv-btn is-compact ${isSrcFav ? 'is-selected' : ''}" data-focusable="true" data-focus-id="vp-fav-src" data-action="toggle-source-fav" data-entry-id="${activeEntry.entryId}">
              ${icon(isSrcFav ? 'heartFilled' : 'heart', 15)} ${isSrcFav ? '已藏片源' : '收藏片源'}
            </button>
          </div>

          ${entries.length > 1 ? `
            <div style="margin-bottom:14px">
              <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px">选择站点（各站独立记录）</div>
              <div class="pill-strip">
                ${entries.map((e, i) => `
                  <button class="tv-btn is-compact ${e.entryId === activeEntry.entryId ? 'is-selected' : ''}" data-focusable="true" data-focus-id="vp-site-${i}" data-action="vp-select-entry" data-entry-id="${e.entryId}">
                    ${escapeHtml(e.siteName)}
                  </button>
                `).join('')}
              </div>
            </div>
          ` : ''}

          <div style="margin-bottom:16px">
            <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px">选择线路</div>
            <div class="list-stack" style="max-height:210px">
              ${activeEntry.lines.map((l, i) => `
                <button class="tv-row-item ${l.id === activeLine.id ? 'is-selected' : ''}" data-focusable="true" data-focus-id="vp-line-${i}" data-action="vp-select-line" data-line-id="${l.id}">
                  <div style="flex:1;min-width:0">
                    <div class="row-title">${escapeHtml(l.name)}</div>
                    <div class="row-sub">${escapeHtml(l.qualityTier || '默认')}${l.panId ? ' · 网盘线路' : ''}${l.exactEpisodeMap === false ? ' · 集数编排不同' : ''}</div>
                  </div>
                </button>
              `).join('')}
            </div>
          </div>

          <div>
            ${(() => {
              if (needsSeasonAuth) {
                return `
                  <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px">授权前仅显示整季占位</div>
                  <button class="tv-btn is-primary" style="width:100%" data-focusable="true" data-focus-id="vp-season-auth" data-action="vp-play-episode" data-ep="1">
                    ${icon('cloud', 18)} 整季共享包 · 授权阿里云盘后展开选集
                  </button>
                `;
              }
              const paged = paginateEpisodes(activeLine.episodes, {
                chunkIdx: ov.epChunkIdx ?? null,
                reverse: Boolean(ov.epReverse),
                pageSize: 24,
                activeEp: ov.highlightEp || null,
              });
              return `
                <div class="ep-range-bar">
                  <div style="font-size:13px;color:var(--text-muted)">选择集数（共 ${paged.total} 集）</div>
                  <div class="pill-strip" style="gap:6px">
                    ${paged.paged ? paged.groups.map((g) => `
                      <button class="tv-btn is-compact ${g.idx === paged.activeChunk ? 'is-selected' : ''}" style="height:30px;padding:0 10px;font-size:12px" data-focusable="true" data-focus-id="vp-chunk-${g.idx}" data-action="ep-chunk" data-chunk-idx="${g.idx}">${g.label}</button>
                    `).join('') : ''}
                    ${paged.total > 4 ? `
                      <button class="tv-btn is-compact ${ov.epReverse ? 'is-selected' : ''}" style="height:30px;padding:0 10px;font-size:12px" data-focusable="true" data-focus-id="vp-ep-rev" data-action="ep-toggle-reverse">${ov.epReverse ? '倒序 ↓' : '正序 ↑'}</button>
                    ` : ''}
                  </div>
                </div>
                <div class="ep-grid-4">
                  ${paged.items.map((ep, i) => `
                    <button class="tv-btn is-compact ${ov.highlightEp === ep.ep ? 'is-selected' : ''}" data-focusable="true" data-focus-id="vp-ep-${i}" data-action="vp-play-episode" data-ep="${ep.ep}">
                      ${escapeHtml(ep.label)}
                    </button>
                  `).join('')}
                </div>
              `;
            })()}
          </div>
        </div>
      `,
    };
  }

  // 3. In-Player VOD Line Switcher Drawer
  if (ov.type === 'vod-lines') {
    const entry = findSourceEntryById(ui.vodContext?.entryId);
    if (!entry) return { html: '', isDrawer: true };
    return {
      isDrawer: true,
      html: `
        <div class="glass-drawer lg-slab">
          <h2 style="margin:0 0 8px;font-size:24px">切换播放线路</h2>
          <p style="margin:0 0 18px;font-size:14px;color:var(--text-muted)">同集可定位线路将从当前进度无缝续播；集数编排不同时交由你选集；故障线保留上次进度。</p>
          <div class="list-stack" style="max-height:none">
            ${entry.lines.map((l, i) => `
              <button class="tv-row-item ${l.id === ui.vodContext?.lineId ? 'is-selected' : ''}" data-focusable="true" data-focus-id="swline-${i}" data-action="vod-switch-line" data-line-id="${l.id}">
                <div style="flex:1">
                  <div class="row-title">${escapeHtml(l.name)}</div>
                  <div class="row-sub">${escapeHtml(l.qualityTier || '')}${l.exactEpisodeMap === false ? ' · 需手动选集' : ' · 同集无缝续播'}</div>
                </div>
              </button>
            `).join('')}
          </div>
        </div>
      `,
    };
  }

  // 4. In-Player VOD Episode Switcher Drawer
  if (ov.type === 'vod-episodes') {
    const entry = findSourceEntryById(ui.vodContext?.entryId);
    const line = entry?.lines.find((l) => l.id === (ov.lineId || ui.vodContext?.lineId)) || entry?.lines[0];
    if (!line) return { html: '', isDrawer: true };
    const paged = paginateEpisodes(line.episodes, {
      chunkIdx: ov.epChunkIdx ?? null,
      reverse: Boolean(ov.epReverse),
      pageSize: 24,
      activeEp: !ov.lineId ? ui.vodContext?.ep : null,
    });
    return {
      isDrawer: true,
      html: `
        <div class="glass-drawer lg-slab">
          <h2 style="margin:0 0 8px;font-size:24px">${ov.promptReason ? escapeHtml(ov.promptReason) : '选择剧集'}</h2>
          <p style="margin:0 0 14px;font-size:14px;color:var(--text-muted)">${escapeHtml(entry.siteName)} · ${escapeHtml(line.name)} · 共 ${paged.total} 集</p>
          ${!ov.lineId ? `
            <div class="pill-strip" style="margin-bottom:14px">
              <button class="tv-btn is-compact" data-focusable="true" data-focus-id="pl-ep-prev" data-action="vod-prev-ep">${icon('prev', 15)} 上一集</button>
              <button class="tv-btn is-compact" data-focusable="true" data-focus-id="pl-ep-next" data-action="vod-next-ep">${icon('next', 15)} 下一集</button>
            </div>
          ` : ''}
          ${(paged.paged || paged.total > 4) ? `
            <div class="ep-range-bar">
              <div class="pill-strip" style="gap:6px">
                ${paged.paged ? paged.groups.map((g) => `
                  <button class="tv-btn is-compact ${g.idx === paged.activeChunk ? 'is-selected' : ''}" style="height:30px;padding:0 10px;font-size:12px" data-focusable="true" data-focus-id="pl-chunk-${g.idx}" data-action="ep-chunk" data-chunk-idx="${g.idx}">${g.label}</button>
                `).join('') : ''}
              </div>
              <button class="tv-btn is-compact ${ov.epReverse ? 'is-selected' : ''}" style="height:30px;padding:0 10px;font-size:12px" data-focusable="true" data-focus-id="pl-ep-rev" data-action="ep-toggle-reverse">${ov.epReverse ? '倒序 ↓' : '正序 ↑'}</button>
            </div>
          ` : ''}
          <div class="ep-grid-4">
            ${paged.items.map((ep, i) => `
              <button class="tv-btn is-compact ${ep.ep === ui.vodContext?.ep && !ov.lineId ? 'is-selected' : ''}" data-focusable="true" data-focus-id="pl-ep-${i}" data-action="vod-pick-ep-play" data-line-id="${line.id}" data-ep="${ep.ep}">
                ${escapeHtml(ep.label)}
              </button>
            `).join('')}
          </div>
        </div>
      `,
    };
  }

  // 4b. Audio & Subtitle Track Selector Drawer
  if (ov.type === 'vod-tracks') {
    const p = player.state;
    const audios = ['国语 · Dolby Atmos', '原声 · 5.1 环绕', '导演评论音轨'];
    const subs = ['简中 / 双语', '简体中文', '繁体中文', '关闭'];
    return {
      isDrawer: true,
      html: `
        <div class="glass-drawer lg-slab">
          <h2 style="margin:0 0 8px;font-size:24px">音轨与字幕</h2>
          <p style="margin:0 0 18px;font-size:14px;color:var(--text-muted)">实时切换内封音轨与高对比字幕轨</p>

          <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px">音轨选择</div>
          <div class="list-stack" style="max-height:none;margin-bottom:18px">
            ${audios.map((a, i) => `
              <button class="tv-row-item ${p.audioTrack === a ? 'is-selected' : ''}" data-focusable="true" data-focus-id="trk-aud-${i}" data-action="set-audio-track" data-val="${escapeHtml(a)}">
                <div style="flex:1"><div class="row-title">${escapeHtml(a)}</div></div>
                ${p.audioTrack === a ? `<span class="status-pill is-success">当前</span>` : ''}
              </button>
            `).join('')}
          </div>

          <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px">字幕轨</div>
          <div class="list-stack" style="max-height:none">
            ${subs.map((s, i) => `
              <button class="tv-row-item ${p.subtitleTrack === s ? 'is-selected' : ''}" data-focusable="true" data-focus-id="trk-sub-${i}" data-action="set-sub-track" data-val="${escapeHtml(s)}">
                <div style="flex:1"><div class="row-title">${escapeHtml(s)}</div></div>
                ${p.subtitleTrack === s ? `<span class="status-pill is-success">当前</span>` : ''}
              </button>
            `).join('')}
          </div>
        </div>
      `,
    };
  }

  // 4c. SimpleLive-Grade Danmaku Settings Drawer
  if (ov.type === 'danmaku-settings') {
    const p = player.state;
    const sizes = [{ l: '小 (16px)', v: 16 }, { l: '中 (19px)', v: 19 }, { l: '大 (23px)', v: 23 }];
    const ops = [{ l: '50%', v: 0.5 }, { l: '75%', v: 0.75 }, { l: '88%', v: 0.88 }, { l: '100%', v: 1.0 }];
    const areas = [{ l: '顶部 1/4', v: 0.25 }, { l: '半屏', v: 0.45 }, { l: '全屏', v: 0.85 }];
    const speeds = [{ l: '慢速', v: 0.75 }, { l: '标准', v: 1.0 }, { l: '快速', v: 1.35 }];
    return {
      isDrawer: true,
      html: `
        <div class="glass-drawer lg-slab">
          <h2 style="margin:0 0 8px;font-size:24px">弹幕设置</h2>
          <p style="margin:0 0 18px;font-size:14px;color:var(--text-muted)">独立控制弹幕字号、透明度、显示区域、速度与关键词屏蔽</p>

          <button class="tv-row-item" style="margin-bottom:16px" data-focusable="true" data-focus-id="dm-toggle" data-action="player-toggle-danmaku">
            <div style="flex:1"><div class="row-title">弹幕显示总开关</div><div class="row-sub">直播间与点播实时弹幕轨道</div></div>
            <span class="status-pill ${p.danmakuOn ? 'is-success' : 'is-info'}">${p.danmakuOn ? '已开启' : '已关闭'}</span>
          </button>

          <div style="margin-bottom:14px">
            <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px">弹幕字号</div>
            <div class="pill-strip">
              ${sizes.map((s, i) => `<button class="tv-btn is-compact ${p.danmakuFontSize === s.v ? 'is-selected' : ''}" data-focusable="true" data-focus-id="dm-sz-${i}" data-action="set-danmaku-opt" data-key="danmakuFontSize" data-val="${s.v}">${s.l}</button>`).join('')}
            </div>
          </div>

          <div style="margin-bottom:14px">
            <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px">不透明度</div>
            <div class="pill-strip">
              ${ops.map((o, i) => `<button class="tv-btn is-compact ${Math.abs(p.danmakuOpacity - o.v) < 0.05 ? 'is-selected' : ''}" data-focusable="true" data-focus-id="dm-op-${i}" data-action="set-danmaku-opt" data-key="danmakuOpacity" data-val="${o.v}">${o.l}</button>`).join('')}
            </div>
          </div>

          <div style="margin-bottom:14px">
            <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px">显示区域（避开字幕区）</div>
            <div class="pill-strip">
              ${areas.map((a, i) => `<button class="tv-btn is-compact ${Math.abs(p.danmakuArea - a.v) < 0.05 ? 'is-selected' : ''}" data-focusable="true" data-focus-id="dm-ar-${i}" data-action="set-danmaku-opt" data-key="danmakuArea" data-val="${a.v}">${a.l}</button>`).join('')}
            </div>
          </div>

          <div style="margin-bottom:16px">
            <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px">滚动速度</div>
            <div class="pill-strip">
              ${speeds.map((sp, i) => `<button class="tv-btn is-compact ${Math.abs(p.danmakuSpeed - sp.v) < 0.05 ? 'is-selected' : ''}" data-focusable="true" data-focus-id="dm-sp-${i}" data-action="set-danmaku-opt" data-key="danmakuSpeed" data-val="${sp.v}">${sp.l}</button>`).join('')}
            </div>
          </div>

          <div style="padding:12px 14px;border-radius:14px;background:var(--status-info-bg);font-size:13px;color:var(--text-secondary)">
            关键词屏蔽已开启：${escapeHtml((p.danmakuBlockKeywords || []).join(' · '))}
          </div>
        </div>
      `,
    };
  }

  // 4d. Video Quality, Aspect Ratio, Speed & Demo Controls Drawer
  if (ov.type === 'video-settings') {
    const p = player.state;
    const aspects = ['自适应', '铺满', '16:9', '4:3'];
    const qualities = ['自动 · 4K HDR', '1080p 高码', '720p 流畅'];
    const speeds = [0.75, 1, 1.25, 1.5, 2];
    return {
      isDrawer: true,
      html: `
        <div class="glass-drawer lg-slab">
          <h2 style="margin:0 0 8px;font-size:24px">画质、比例与播放设置</h2>
          <p style="margin:0 0 18px;font-size:14px;color:var(--text-muted)">画面缩放、倍速与播放器行为控制</p>

          <div style="margin-bottom:16px">
            <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px">画面比例</div>
            <div class="pill-strip">
              ${aspects.map((a, i) => `<button class="tv-btn is-compact ${p.aspect === a ? 'is-selected' : ''}" data-focusable="true" data-focus-id="vs-asp-${i}" data-action="set-aspect" data-val="${a}">${a}</button>`).join('')}
            </div>
          </div>

          ${p.mode === 'vod' ? `
            <div style="margin-bottom:16px">
              <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px">画质档位偏好</div>
              <div class="pill-strip">
                ${qualities.map((q, i) => `<button class="tv-btn is-compact ${p.qualityPref === q ? 'is-selected' : ''}" data-focusable="true" data-focus-id="vs-q-${i}" data-action="set-quality" data-val="${escapeHtml(q)}">${escapeHtml(q)}</button>`).join('')}
              </div>
            </div>

            <div style="margin-bottom:16px">
              <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px">播放倍速</div>
              <div class="pill-strip">
                ${speeds.map((s, i) => `<button class="tv-btn is-compact tabular ${p.speedRate === s ? 'is-selected' : ''}" data-focusable="true" data-focus-id="vs-sp-${i}" data-action="set-speed-exact" data-val="${s}">${s}×</button>`).join('')}
              </div>
            </div>
          ` : ''}

          <div class="list-stack" style="max-height:none">
            <button class="tv-row-item" data-focusable="true" data-focus-id="vs-always" data-action="toggle-stats-always">
              <div style="flex:1"><div class="row-title">播放信息常显</div><div class="row-sub">收起播控时左上角单行显示分辨率、线路与实时网速</div></div>
              <span class="status-pill ${store.state.statsAlwaysOn ? 'is-success' : 'is-info'}">${store.state.statsAlwaysOn ? '常显' : '关闭'}</span>
            </button>
            <button class="tv-row-item" data-focusable="true" data-focus-id="vs-buf" data-action="player-sim-buffer">
              <div style="flex:1"><div class="row-title">模拟网络缓冲状态</div><div class="row-sub">展示加载与缓冲恢复提示</div></div>
              <span class="status-pill is-info">演示</span>
            </button>
            ${p.mode === 'vod' ? `
              <button class="tv-row-item" data-focusable="true" data-focus-id="vs-end" data-action="player-sim-end">
                <div style="flex:1"><div class="row-title">模拟本集播完</div><div class="row-sub">触发自动连播下一集或自然停在片尾</div></div>
                <span class="status-pill is-info">演示</span>
              </button>
            ` : ''}
          </div>
        </div>
      `,
    };
  }

  // 5. Fullscreen IPTV Channel & Source Switcher Drawer (Always positioned on current channel!)
  if (ov.type === 'tv-channels') {
    const sources = store.state.tvSources;
    const activeSrc = sources.find((s) => s.id === (ov.sourceId || ui.tvSourceId)) || sources[0];
    const groups = activeSrc?.groups || [];
    const activeGrp = groups.find((g) => g.id === (ov.groupId || ui.tvGroupId)) || groups[0];
    return {
      isDrawer: true,
      html: `
        <div class="glass-drawer lg-slab">
          <h2 style="margin:0 0 14px;font-size:24px">全屏频道与换源</h2>
          <div style="font-size:13px;color:var(--text-muted);margin-bottom:8px">切换订阅源（同名频道清晰标识来源）</div>
          <div class="pill-strip" style="margin-bottom:14px">
            ${sources.map((s, i) => `
              <button class="tv-btn is-compact ${s.id === activeSrc.id ? 'is-selected' : ''}" data-focusable="true" data-focus-id="tvd-src-${i}" data-action="tvd-select-source" data-source-id="${s.id}">
                ${escapeHtml(s.name)}
              </button>
            `).join('')}
          </div>
          <div class="pill-strip" style="margin-bottom:14px">
            ${groups.map((g, i) => `
              <button class="tv-btn is-compact ${g.id === activeGrp?.id ? 'is-selected' : ''}" data-focusable="true" data-focus-id="tvd-grp-${i}" data-action="tvd-select-group" data-group-id="${g.id}">
                ${escapeHtml(g.name)}
              </button>
            `).join('')}
          </div>
          <div class="list-stack" style="max-height:calc(100vh - 280px)">
            ${(activeGrp?.channels || []).map((ch) => {
              const isCur = ch.id === ui.tvChannelId && activeSrc.id === ui.tvPlayingSourceId;
              return `
                <button class="tv-row-item ${isCur ? 'is-selected' : ''}"
                  data-focusable="true"
                  data-focus-id="tvd-ch-${ch.id}"
                  data-action="tv-play-channel"
                  data-source-id="${activeSrc.id}"
                  data-group-id="${activeGrp.id}"
                  data-channel-id="${ch.id}"
                  data-close-after="true">
                  <span class="ch-num-badge tabular">${String(ch.number).padStart(2, '0')}</span>
                  <div style="flex:1;min-width:0">
                    <div class="row-title">${escapeHtml(ch.name)}</div>
                    <div class="row-sub">${ch.epg?.current ? escapeHtml(ch.epg.current.title) : `暂无节目单 · ${escapeHtml(activeSrc.name)}`}</div>
                  </div>
                </button>
              `;
            }).join('')}
          </div>
        </div>
      `,
    };
  }

  // 6. IPTV Lines / Live Lines / Live Rooms Drawers
  if (ov.type === 'tv-lines') {
    const src = store.state.tvSources.find((s) => s.id === ui.tvPlayingSourceId) || store.state.tvSources[0];
    let ch = null;
    for (const g of src?.groups || []) {
      const f = g.channels.find((c) => c.id === ui.tvChannelId);
      if (f) ch = f;
    }
    return {
      isDrawer: true,
      html: `
        <div class="glass-drawer lg-slab">
          <h2 style="margin:0 0 14px;font-size:24px">切换频道线路 · ${escapeHtml(ch?.name || '')}</h2>
          <div class="list-stack" style="max-height:none">
            ${(ch?.lines || []).map((l, i) => `
              <button class="tv-row-item ${l.id === ui.tvLineId ? 'is-selected' : ''}" data-focusable="true" data-focus-id="tvl-${i}" data-action="tv-switch-line" data-line-id="${l.id}">
                <div style="flex:1"><div class="row-title">${escapeHtml(l.name)}</div><div class="row-sub">${escapeHtml(l.qualityTier || '')}</div></div>
              </button>
            `).join('')}
          </div>
        </div>
      `,
    };
  }

  if (ov.type === 'tv-source-manager') {
    const sources = store.state.tvSources;
    const activeSrc = sources.find((s) => s.id === ui.tvSourceId) || sources[0];
    return {
      isDrawer: true,
      html: `
        <div class="glass-drawer lg-slab">
          <h2 style="margin:0 0 8px;font-size:24px">电视订阅源管理</h2>
          <p style="margin:0 0 18px;font-size:14px;color:var(--text-muted)">支持多套 M3U / TVBox 源并存，仅在手动刷新时更新；坏源刷新失败时保留原有效频道目录。</p>
          <div class="pill-strip" style="margin-bottom:18px">
            <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="tsm-add" data-action="open-add-tv-source">+ 添加电视源</button>
            ${activeSrc ? `<button class="tv-btn is-compact" data-focusable="true" data-focus-id="tsm-fail" data-action="tv-refresh-fail" data-source-id="${activeSrc.id}">模拟坏源刷新</button>` : ''}
          </div>
          <div class="list-stack" style="max-height:calc(100vh - 240px)">
            ${sources.map((src, idx) => `
              <button class="tv-row-item ${src.id === activeSrc?.id ? 'is-selected' : ''}"
                data-focusable="true"
                data-focus-id="tsm-ref-${idx}"
                data-action="tv-refresh-source"
                data-source-id="${src.id}">
                <div style="flex:1;min-width:0">
                  <div class="row-title">${escapeHtml(src.name)}</div>
                  <div class="row-sub tabular">${src.refreshing ? '正在拉取订阅源目录…' : `上次刷新：${escapeHtml(src.lastRefreshed)} · 点击手动刷新`}</div>
                </div>
                <span class="status-pill ${src.refreshing ? 'is-warning' : 'is-info'}">${src.refreshing ? '刷新中…' : '刷新'}</span>
              </button>
            `).join('')}
          </div>
        </div>
      `,
    };
  }

  if (ov.type === 'live-lines') {
    const room = findLiveRoomById(ui.liveRoomId);
    return {
      isDrawer: true,
      html: `
        <div class="glass-drawer lg-slab">
          <h2 style="margin:0 0 14px;font-size:24px">清晰度与 CDN 线路</h2>
          <div class="list-stack" style="max-height:none">
            ${(room.cdnLines || []).map((l, i) => `
              <button class="tv-row-item ${l.id === ui.liveLineId ? 'is-selected' : ''}" data-focusable="true" data-focus-id="liveline-${i}" data-action="live-switch-line" data-line-id="${l.id}">
                <div style="flex:1"><div class="row-title">${escapeHtml(l.name)}</div><div class="row-sub">${escapeHtml(l.qualityTier)}</div></div>
              </button>
            `).join('') || `<div style="color:var(--text-secondary)">当前房间暂无可用线路</div>`}
          </div>
        </div>
      `,
    };
  }

  if (ov.type === 'live-rooms') {
    return {
      isDrawer: true,
      html: `
        <div class="glass-drawer lg-slab">
          <h2 style="margin:0 0 14px;font-size:24px">全屏原位换房</h2>
          <div class="list-stack" style="max-height:calc(100vh - 130px)">
            ${LIVE_ROOMS.map((room, i) => `
              <button class="tv-row-item ${room.id === ui.liveRoomId ? 'is-selected' : ''}" data-focusable="true" data-focus-id="fsroom-${i}" data-action="live-switch-room" data-room-id="${room.id}" data-close-after="true">
                <img class="row-thumb" src="${escapeHtml(room.cover)}" alt="" />
                <div style="flex:1;min-width:0">
                  <div class="row-title">${escapeHtml(room.title)}</div>
                  <div class="row-sub">${escapeHtml(room.platformName)} · ${escapeHtml(room.host)}</div>
                </div>
              </button>
            `).join('')}
          </div>
        </div>
      `,
    };
  }

  // 7. Cloud Drive Auth Modal (Verified methods + QR expire/refresh + Cancel preserves episode & focus!)
  if (ov.type === 'pan-auth') {
    const prov = PAN_PROVIDERS.find((p) => p.id === ov.panId) || PAN_PROVIDERS[0];
    const expired = Boolean(ov.qrExpired);
    return {
      isDrawer: false,
      html: `
        <div class="glass-modal lg-slab">
          <h2 style="margin:0 0 8px;font-size:26px">${escapeHtml(prov.name)} 授权登录</h2>
          <p style="margin:0 0 18px;font-size:15px;color:var(--text-secondary)">${escapeHtml(prov.evidenceNote)}</p>
          <div style="display:flex;gap:26px;align-items:center;margin-bottom:22px">
            <div style="position:relative;flex-shrink:0">
              <div style="${expired ? 'opacity:0.22;filter:blur(2px)' : ''}">${renderDemoQrSvg(`tv-${prov.id}-${ov.qrSeed || 1}`, { size: 172, badge: prov.name.slice(0, 2), accent: '#E5A93C' })}</div>
              ${expired ? `<div style="position:absolute;inset:0;display:flex;align-items:center;justify-content:center;font-size:13px;font-weight:700;color:#FFF;background:rgba(10,12,18,0.56);border-radius:14px">已过期</div>` : ''}
            </div>
            <div style="flex:1">
              <div style="font-size:16px;font-weight:600;margin-bottom:8px">支持方式：${escapeHtml(prov.methodLabels.join(' / '))}</div>
              <div style="font-size:15px;color:${expired ? 'var(--status-warning-fg)' : 'var(--text-secondary)'};margin-bottom:14px">
                ${expired ? '二维码已过期，请刷新二维码后再扫码。' : '请使用手机对应网盘客户端扫描左侧二维码，或下方模拟授权。'}
              </div>
              ${prov.manualFieldLabel ? `
                <input id="pan-manual-input" class="glass-input" type="text" placeholder="或手填 ${escapeHtml(prov.manualFieldLabel)}（演示可留空）" data-focusable="true" data-focus-id="pan-input" />
              ` : ''}
            </div>
          </div>
          <div class="pill-strip">
            ${!expired ? `
              <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="pan-confirm" data-action="pan-auth-succeed" data-pan-id="${prov.id}">模拟扫码授权成功</button>
              <button class="tv-btn is-compact" data-focusable="true" data-focus-id="pan-expire" data-action="pan-auth-expire">模拟二维码过期</button>
            ` : `
              <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="pan-refresh" data-action="pan-auth-refresh">刷新二维码</button>
            `}
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="pan-neterr" data-action="pan-auth-neterr">模拟网络错误</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="pan-cancel" data-action="close-overlay">取消（保留原选集与焦点）</button>
          </div>
        </div>
      `,
    };
  }

  // 8. LAN Mobile QR Search Input Modal
  if (ov.type === 'lan-qr') {
    return {
      isDrawer: false,
      html: `
        <div class="glass-modal lg-slab">
          <h2 style="margin:0 0 8px;font-size:26px">局域网手机扫码传词</h2>
          <p style="margin:0 0 20px;font-size:15px;color:var(--text-secondary)">同一局域网下手机扫码访问 <span class="tabular" style="color:var(--text-primary)">http://192.168.1.42:8765/input</span>，即可输入或粘贴任意语言完整片名直接发送到电视搜索框。</p>
          <div style="display:flex;gap:26px;align-items:center;margin-bottom:22px">
            <div style="flex-shrink:0">${renderDemoQrSvg('tv-lan-input-7', { size: 172, badge: 'LAN', accent: '#1DB99C' })}</div>
            <div style="flex:1">
              <div style="font-size:15px;font-weight:600;margin-bottom:10px">一键模拟手机端发送片名：</div>
              <div class="list-stack" style="max-height:210px">
                ${LAN_MOBILE_INPUT_PRESETS.map((pr, i) => `
                  <button class="tv-row-item" data-focusable="true" data-focus-id="lan-preset-${i}" data-action="lan-push-text" data-text="${escapeHtml(pr.text)}">
                    <div style="flex:1"><div class="row-title">${escapeHtml(pr.text)}</div><div class="row-sub">${escapeHtml(pr.label)}</div></div>
                  </button>
                `).join('')}
              </div>
            </div>
          </div>
          <button class="tv-btn is-compact" data-focusable="true" data-focus-id="lan-close" data-action="close-overlay">关闭</button>
        </div>
      `,
    };
  }

  // 9. Detailed Player Telemetry Modal
  if (ov.type === 'stats') {
    const st = player.state.stats;
    return {
      isDrawer: false,
      html: `
        <div class="glass-modal lg-slab">
          <h2 style="margin:0 0 14px;font-size:24px">详细播放技术指标</h2>
          ${st ? `
            <div class="settings-card-grid" style="margin-bottom:20px">
              <div class="pan-tile"><span style="color:var(--text-muted);font-size:13px">实际解码分辨率 / 档位</span><strong class="tabular" style="font-size:18px">${escapeHtml(st.decodedRes || st.qualityTier || '未上报')}</strong></div>
              <div class="pan-tile"><span style="color:var(--text-muted);font-size:13px">当前媒体线路</span><strong style="font-size:17px">${escapeHtml(st.lineName)}</strong></div>
              <div class="pan-tile"><span style="color:var(--text-muted);font-size:13px">3 秒实时下载速度</span><strong class="tabular" style="font-size:18px">${escapeHtml(st.downloadSpeedLabel || '官方内嵌播放器未公开测速')}</strong></div>
              <div class="pan-tile"><span style="color:var(--text-muted);font-size:13px">媒体码率与缓冲</span><strong class="tabular" style="font-size:18px">${escapeHtml(st.bitrateLabel || '未上报')} · 缓冲 ${(st.bufferSec || 0).toFixed(1)}s</strong></div>
              <div class="pan-tile"><span style="color:var(--text-muted);font-size:13px">视频编码 / 解码方式</span><strong style="font-size:16px">${escapeHtml(st.codec)} · ${escapeHtml(st.hwDecode)}</strong></div>
              <div class="pan-tile"><span style="color:var(--text-muted);font-size:13px">音轨编码</span><strong style="font-size:16px">${escapeHtml(st.audioCodec)}</strong></div>
            </div>
          ` : `<p style="font-size:16px;color:var(--text-secondary)">当前媒体尚在解析/连接阶段，收到首帧媒体采样后显示真实指标（不填充虚假 0 或固定 1080p）。</p>`}
          <div class="pill-strip">
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="st-always" data-action="toggle-stats-always">信息常显：${store.state.statsAlwaysOn ? '开' : '关'}</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="st-buf" data-action="player-sim-buffer">模拟网络缓冲</button>
            <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="st-close" data-action="close-overlay">关闭</button>
          </div>
        </div>
      `,
    };
  }

  // 10. Config Modals: TMDB / Bangumi / Source Pack / Add IPTV Source / Confirm Clear / Deferred Live
  if (ov.type === 'tmdb-setup') {
    const t = store.state.tmdb;
    return {
      isDrawer: false,
      html: `
        <div class="glass-modal lg-slab">
          <h2 style="margin:0 0 14px;font-size:24px">TMDB 资料库配置</h2>
          <div style="display:flex;flex-direction:column;gap:12px;margin-bottom:20px">
            <label style="font-size:14px;color:var(--text-muted)">API Key<input id="inp-tmdb-key" class="glass-input" value="${escapeHtml(t.apiKey)}" placeholder="输入自备 TMDB API Key" data-focusable="true" data-focus-id="cfg-tmdb-key" /></label>
            <label style="font-size:14px;color:var(--text-muted)">API 加速地址<input id="inp-tmdb-api" class="glass-input" value="${escapeHtml(t.apiBase)}" data-focusable="true" data-focus-id="cfg-tmdb-api" /></label>
            <label style="font-size:14px;color:var(--text-muted)">图片独立加速地址<input id="inp-tmdb-img" class="glass-input" value="${escapeHtml(t.imageBase)}" data-focusable="true" data-focus-id="cfg-tmdb-img" /></label>
          </div>
          <div class="pill-strip">
            <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="cfg-tmdb-demo" data-action="save-tmdb-demo">填入演示 Key 并加载追剧</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="cfg-tmdb-save" data-action="save-tmdb-custom">保存当前填写</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="cfg-cancel" data-action="close-overlay">取消</button>
          </div>
        </div>
      `,
    };
  }

  if (ov.type === 'bgm-setup') {
    return {
      isDrawer: false,
      html: `
        <div class="glass-modal lg-slab">
          <h2 style="margin:0 0 14px;font-size:24px">Bangumi 独立加速源</h2>
          <input id="inp-bgm-url" class="glass-input" style="margin-bottom:20px" value="${escapeHtml(store.state.bangumi.accelBase)}" data-focusable="true" data-focus-id="cfg-bgm-url" />
          <div class="pill-strip">
            <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="cfg-bgm-save" data-action="save-bgm-config">保存加速源</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="cfg-bgm-cancel" data-action="close-overlay">取消</button>
          </div>
        </div>
      `,
    };
  }

  if (ov.type === 'pack-setup') {
    return {
      isDrawer: false,
      html: `
        <div class="glass-modal lg-slab">
          <h2 style="margin:0 0 8px;font-size:24px">配置点播源包（Source Pack v1）</h2>
          <p style="margin:0 0 16px;font-size:15px;color:var(--text-secondary)">
            ${ov.pendingQuery ? `配置激活后将自动使用「${escapeHtml(ov.pendingQuery)}」继续跨站搜索。` : '同时仅激活一个源包，内含多个聚合站点。'}
          </p>
          <input id="inp-pack-url" class="glass-input" style="margin-bottom:14px" value="${escapeHtml(store.state.sourcePack?.url || 'https://demo.irisoptic.local/source-pack/v1/manifest.json')}" data-focusable="true" data-focus-id="cfg-pack-url" />
          ${ov.error ? `<div style="margin-bottom:14px;color:var(--status-error-fg);font-size:15px">${escapeHtml(ov.error)}</div>` : ''}
          <div class="pill-strip">
            <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="cfg-pack-ok" data-action="install-pack-submit">激活演示源包并续搜</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="cfg-pack-bad" data-action="install-pack-bad">测试不可达地址</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="cfg-pack-cancel" data-action="close-overlay">取消</button>
          </div>
        </div>
      `,
    };
  }

  if (ov.type === 'add-tv-source') {
    return {
      isDrawer: false,
      html: `
        <div class="glass-modal lg-slab">
          <h2 style="margin:0 0 12px;font-size:24px">添加电视订阅源（M3U / TVBox）</h2>
          <div style="display:flex;flex-direction:column;gap:12px;margin-bottom:16px">
            <input id="inp-tv-name" class="glass-input" placeholder="源名称（留空使用默认名）" data-focusable="true" data-focus-id="cfg-tv-name" />
            <input id="inp-tv-url" class="glass-input" value="https://demo.irisoptic.local/iptv/public-hd.m3u" data-focusable="true" data-focus-id="cfg-tv-url" />
          </div>
          ${ov.error ? `<div style="margin-bottom:14px;color:var(--status-error-fg);font-size:15px">${escapeHtml(ov.error)}</div>` : ''}
          <div class="pill-strip">
            <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="cfg-tv-add" data-action="submit-tv-source">导入订阅源</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="cfg-tv-bad" data-action="submit-tv-source-bad">测试无效地址</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="cfg-tv-cancel" data-action="close-overlay">取消</button>
          </div>
        </div>
      `,
    };
  }

  if (ov.type === 'confirm-clear-history') {
    return {
      isDrawer: false,
      html: `
        <div class="glass-modal lg-slab">
          <h2 style="margin:0 0 10px;font-size:24px">确认清空全部播放历史？</h2>
          <p style="margin:0 0 22px;font-size:16px;color:var(--text-secondary)">将清空本机全部点播历史与首页「继续观看」，但完整保留你的全部作品收藏与片源收藏。</p>
          <div class="pill-strip">
            <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="clr-yes" data-action="confirm-clear-history">确认清空历史</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="clr-no" data-action="close-overlay">取消</button>
          </div>
        </div>
      `,
    };
  }

  if (ov.type === 'deferred-live') {
    return {
      isDrawer: false,
      html: `
        <div class="glass-modal lg-slab">
          <h2 style="margin:0 0 12px;font-size:24px">暂缓接入平台说明</h2>
          <p style="margin:0 0 18px;font-size:15px;color:var(--text-secondary)">Irisoptic 直播坚持全程应用内观看与原位换房，以下仅支持外跳或受接口鉴权阻断的平台暂缓接入：</p>
          <div class="list-stack" style="margin-bottom:20px">
            ${DEFERRED_LIVE_PLATFORMS.map((d) => `
              <div class="pan-tile"><strong style="font-size:16px">${escapeHtml(d.name)}</strong><span style="font-size:14px;color:var(--text-secondary)">${escapeHtml(d.reason)}</span></div>
            `).join('')}
          </div>
          <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="def-close" data-action="close-overlay">我知道了</button>
        </div>
      `,
    };
  }

  if (ov.type === 'still-preview') {
    const work = findWorkById(ov.workId);
    const stills = work?.stills || [];
    const idx = Math.max(0, Math.min(stills.length - 1, Number(ov.stillIdx) || 0));
    const st = stills[idx];
    if (!work || !st) return { html: '', isDrawer: false };
    return {
      isDrawer: false,
      html: `
        <div class="glass-modal still-lightbox-modal lg-slab">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:16px;margin-bottom:14px">
            <div style="min-width:0">
              <div style="font-size:12px;letter-spacing:0.08em;color:var(--accent-fg);font-weight:650">${st.isTrailer ? '▶ 官方先导预告片预览' : '官方高清剧照'} · ${idx + 1} / ${stills.length}</div>
              <h2 style="margin:4px 0 0;font-size:22px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${escapeHtml(work.title)} — ${escapeHtml(st.caption)}</h2>
            </div>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="still-close" data-action="close-overlay">返回</button>
          </div>
          <div class="still-lightbox-stage">
            <img src="${escapeHtml(st.img)}" alt="${escapeHtml(st.caption)}" />
            ${st.isTrailer ? `<span class="strip-badge-tl" style="background:var(--accent-solid);color:#0B0B0E">▶ 先导预告帧</span>` : ''}
          </div>
          <div style="display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap">
            <div class="pill-strip">
              <button class="tv-btn is-compact" data-focusable="true" data-focus-id="still-prev" data-action="still-step" data-delta="-1">${icon('prev', 15)} 上一张</button>
              <button class="tv-btn is-compact" data-focusable="true" data-focus-id="still-next" data-action="still-step" data-delta="1">下一张 ${icon('next', 15)}</button>
            </div>
            <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="still-search" data-action="still-go-search" data-query="${escapeHtml(work.title)}">
              ${icon('search', 15)} 全站搜索正片片源
            </button>
          </div>
        </div>
      `,
    };
  }

  return { html: '', isDrawer: false };
}

export function renderCastTakeover(app) {
  const inc = app.store.state.cast.incomingTakeover;
  if (!inc) return '';
  return `
    <div style="position:relative;width:100%;height:100%;display:flex;align-items:center;justify-content:center;background:radial-gradient(circle at 50% 30%, var(--accent-tint), #05070C 72%)">
      <div class="glass-modal lg-slab" style="text-align:center;max-width:620px">
        <span class="status-pill is-success" style="margin-bottom:14px">正在接收来自 ${escapeHtml(inc.senderName)} 的投屏</span>
        <h2 style="margin:0 0 8px;font-size:34px">${escapeHtml(inc.title)}</h2>
        <p style="margin:0 0 22px;font-size:17px;color:var(--text-secondary)">${escapeHtml(inc.subtitle)} · TV 端已接管画面并实时回报播放状态</p>
        <div class="pill-strip" style="justify-content:center">
          <button class="tv-btn is-primary" data-focusable="true" data-focus-id="cast-stop-recv" data-action="stop-incoming-cast">停止接收并返回 TV 界面</button>
        </div>
      </div>
    </div>
  `;
}
