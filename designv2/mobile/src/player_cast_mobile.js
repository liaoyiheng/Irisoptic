/**
 * Irisoptic Mobile & Tablet — Touch VOD Watch, Landscape Fullscreen Player,
 * Complete Cast Sender + Floating Mini Remote, and Liquid Glass Bottom/Side Sheets.
 */

import { findWorkById } from '../../shared/data/catalog.js';
import { VOD_SOURCE_ENTRIES, findSourceEntryById, paginateEpisodes } from '../../shared/data/sources.js';
import { LIVE_ROOMS, DEFERRED_LIVE_PLATFORMS, findLiveRoomById, flattenSourceChannels } from '../../shared/data/live_tv.js';
import { PAN_PROVIDERS, CAST_DEVICES, LAN_MOBILE_INPUT_PRESETS } from '../../shared/data/pan_cast.js';
import { icon, formatTime, renderDemoQrSvg } from '../../shared/core/icons.js';
import { esc, formatTelemetry } from './views_mobile.js';

// ==================== 1. EMBEDDED PORTRAIT / TABLET 2-PANE VOD WATCH ====================
export function renderVodWatchMobile(app) {
  const { store, player, ui } = app;
  const ctx = ui.vodContext;
  const entry = ctx ? findSourceEntryById(ctx.entryId) : VOD_SOURCE_ENTRIES[0];
  const line = entry?.lines.find((l) => l.id === ctx?.lineId) || entry?.lines[0];
  const p = player.state;
  const pct = p.durationSec > 0 ? Math.min(100, (p.positionSec / p.durationSec) * 100) : 0;
  const tel = formatTelemetry(p);
  const isSrcFav = entry ? store.isSourceFavorite(entry.entryId) : false;

  const stageHtml = `
    <div class="m-video-stage" id="m-gesture-stage" data-gesture-mode="vod">
      <canvas id="m-inline-canvas" width="960" height="540"></canvas>
      <div id="m-speed-hud" class="m-speed-pill">⚡ 2.0× 快进中 · 松手恢复</div>
      <div id="m-gesture-hud" class="m-gesture-pill"></div>

      <div class="m-vid-overlay ${ui.inlineOsdHidden ? 'is-hidden' : ''}">
        <div class="m-vid-top">
          <button class="m-vid-btn is-round" data-action="go-back" title="返回">${icon('back', 16)}</button>
          <div style="display:flex;gap:6px">
            <button class="m-vid-btn" data-action="open-cast-picker" data-cast-mode="vod">${icon('cast', 13)} 投屏</button>
            <button class="m-vid-btn" data-action="open-sheet" data-sheet="stats">${icon('stats', 13)}</button>
            <button class="m-vid-btn is-round" data-action="enter-full-player" title="横屏全屏">${icon('fullscreen', 14)}</button>
          </div>
        </div>

        ${p.phase === 'error' ? `
          <div style="text-align:center;padding:8px 12px">
            <div style="font-size:13px;color:#FCA5A5;margin-bottom:8px">${esc(p.errorMsg)}</div>
            <div style="display:flex;gap:8px;justify-content:center;flex-wrap:wrap">
              <button class="m-btn is-accent is-sm" data-action="vod-retry">重试</button>
              <button class="m-btn is-sm" style="background:rgba(255,255,255,0.20);color:#FFF" data-action="open-sheet" data-sheet="vod-lines">切换线路</button>
            </div>
          </div>
        ` : p.phase === 'buffering' || p.phase === 'resolving' || p.phase === 'connecting' ? `
          <div style="text-align:center;font-size:13px;font-weight:600">${p.phase === 'buffering' ? '网络缓冲中…' : '正在解析与首帧连接…'}</div>
        ` : ''}

        <div>
          <div style="display:flex;align-items:center;justify-content:space-between;font-size:11px;margin-bottom:4px" class="tabular">
            <span id="m-vod-time">${formatTime(p.positionSec)} / ${formatTime(p.durationSec)}</span>
            <span style="opacity:0.74">${ui.form === 'phone' ? '长按 2× · 滑动调光/音量' : '长按画面 2× 加速 · 左滑亮度 / 右滑音量'}</span>
          </div>
          <div class="m-scrub-bar" data-action="scrub-click">
            <div class="m-scrub-track">
              <div id="m-vod-fill" class="m-scrub-fill" style="width:${pct}%"></div>
              <div id="m-vod-dot" class="m-scrub-dot" style="left:${pct}%"></div>
            </div>
          </div>
          <div style="display:flex;align-items:center;justify-content:space-between;margin-top:4px">
            <div style="display:flex;gap:6px">
              <button class="m-vid-btn" data-action="vod-toggle-play">${icon(p.isPlaying ? 'pause' : 'play', 13)} ${p.isPlaying ? '暂停' : '播放'}</button>
              <button class="m-vid-btn" data-action="vod-next-ep">${icon('next', 13)} 下一集</button>
            </div>
            <div style="display:flex;gap:6px">
              <button class="m-vid-btn tabular" data-action="vod-cycle-speed">${p.speedRate}×</button>
              <button class="m-vid-btn" data-action="enter-full-player">${icon('rotate', 13)} 横屏</button>
            </div>
          </div>
        </div>
      </div>
    </div>
  `;

  const controlsPanel = `
    <div style="display:flex;align-items:flex-start;justify-content:space-between;gap:10px;margin-bottom:10px">
      <div style="min-width:0;flex:1">
        <h2 style="margin:0;font-size:18px;line-height:1.25">${esc(p.title)} · ${esc(p.subtitle)}</h2>
        <div id="m-inline-telemetry" class="tabular" style="margin-top:4px;font-size:12px;color:var(--accent-fg);font-weight:600">${esc(tel || '正在采样…')}</div>
      </div>
      ${entry ? `
        <button class="m-btn is-sm ${isSrcFav ? 'is-selected' : ''}" data-action="toggle-src-fav" data-entry-id="${entry.entryId}">
          ${icon(isSrcFav ? 'heartFilled' : 'heart', 14)} ${isSrcFav ? '已存源' : '收藏片源'}
        </button>
      ` : ''}
    </div>

    <div class="m-action-grid">
      <button class="m-action-tile is-accent" data-action="open-cast-picker" data-cast-mode="vod">${icon('cast', 17)}<span>投屏电视</span></button>
      <button class="m-action-tile" data-action="open-sheet" data-sheet="tracks">${icon('subtitles', 17)}<span>音轨字幕</span></button>
      <button class="m-action-tile ${p.danmakuOn ? 'is-accent' : ''}" data-action="open-sheet" data-sheet="danmaku">${icon('danmaku', 17)}<span>弹幕${p.danmakuOn ? '·开' : ''}</span></button>
      <button class="m-action-tile" data-action="open-sheet" data-sheet="video-cfg">${icon('layers', 17)}<span>画质比例</span></button>
    </div>

    ${entry ? `
      <div style="font-size:12px;font-weight:700;color:var(--text-muted);margin-bottom:8px">片源线路（${esc(entry.siteName)}）</div>
      <div style="display:flex;flex-wrap:wrap;gap:7px;margin-bottom:16px">
        ${entry.lines.map((l) => `
          <button class="m-btn is-sm ${l.id === line?.id ? 'is-selected' : ''}" data-action="vod-switch-line" data-line-id="${l.id}">
            ${esc(l.name)}${l.panId ? ' · 网盘' : ''}
          </button>
        `).join('')}
      </div>

      ${(() => {
        const needsSeasonAuth = Boolean(line?.wholeSeasonPlaceholder && store.state.panCreds[line.panId]?.status !== 'valid');
        if (needsSeasonAuth) {
          return `
            <div class="m-season-gate-card">
              <div style="font-size:13.5px;font-weight:700;color:var(--accent-fg)">整季共享包 · 授权前仅显示占位</div>
              <div style="font-size:12px;color:var(--text-secondary)">扫码授权阿里云盘后自动展开全部真实剧集供选集起播。</div>
              <button class="m-btn is-accent is-sm" data-action="vod-pick-ep" data-ep="1">${icon('cloud', 14)} 扫码授权阿里云盘展开选集</button>
            </div>
          `;
        }
        const paged = paginateEpisodes(line?.episodes || [], {
          chunkIdx: ui.epChunkIdx ?? null,
          reverse: Boolean(ui.epReverse),
          pageSize: 24,
          activeEp: ctx?.ep ?? null,
        });
        return `
          <div style="display:flex;align-items:center;justify-content:space-between;gap:8px">
            <span style="font-size:13px;font-weight:700">选集（共 ${paged.total} 集）</span>
            <div style="display:flex;gap:6px">
              ${paged.total > 4 ? `<button class="m-btn is-sm ${ui.epReverse ? 'is-selected' : ''}" data-action="ep-toggle-reverse">${ui.epReverse ? '倒序 ↓' : '正序 ↑'}</button>` : ''}
              <button class="m-btn is-sm ${store.state.autoNextEpisode ? 'is-selected' : ''}" data-action="toggle-auto-next">连播:${store.state.autoNextEpisode ? '开' : '关'}</button>
            </div>
          </div>
          ${paged.paged ? `
            <div class="m-pill-row m-ep-range-bar">
              ${paged.groups.map((g) => `<button class="m-btn is-sm ${g.idx === paged.activeChunk ? 'is-selected' : ''}" data-action="ep-chunk" data-chunk-idx="${g.idx}">${g.label}</button>`).join('')}
            </div>
          ` : ''}
          <div class="m-ep-grid">
            ${paged.items.map((ep) => `
              <button class="m-ep-btn ${ep.ep === ctx?.ep ? 'is-active' : ''}" data-action="vod-pick-ep" data-ep="${ep.ep}">
                ${esc(ep.label)}
              </button>
            `).join('')}
          </div>
        `;
      })()}
      <div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:14px;padding-top:12px;border-top:1px solid rgba(128,128,140,0.14)">
        <button class="m-btn is-sm" data-action="open-sheet" data-sheet="stats">${icon('stats', 13)} 技术指标</button>
        <button class="m-btn is-sm" data-action="sim-buffer">模拟缓冲</button>
        <button class="m-btn is-sm" data-action="sim-end">模拟播完</button>
      </div>
    ` : `<div class="m-info-card lg-slab" style="margin-top:8px;font-size:13px;color:var(--text-secondary)">本地文件直接播放模式（无站源选集列表）。</div>`}
  `;

  if (ui.form === 'tablet') {
    return `
      <div class="m-watch-layout">
        <div style="min-width:0">${stageHtml}</div>
        <aside class="m-watch-panel lg-slab">${controlsPanel}</aside>
      </div>
    `;
  }

  return `
    <div class="m-watch-layout">
      ${stageHtml}
      <div class="m-watch-panel">${controlsPanel}</div>
    </div>
  `;
}

// ==================== 2. LANDSCAPE / IMMERSIVE FULLSCREEN TOUCH PLAYER ====================
export function renderFullscreenTouchPlayer(app) {
  const { player, ui } = app;
  const p = player.state;
  const mode = p.mode;
  const tel = formatTelemetry(p);
  const pct = p.durationSec > 0 ? Math.min(100, (p.positionSec / p.durationSec) * 100) : 0;
  const locked = Boolean(ui.touchLocked);

  return `
    <div class="m-video-stage" id="m-full-gesture-stage" data-gesture-mode="${mode}" style="width:100%;height:100%;aspect-ratio:auto;border-radius:0">
      <canvas id="m-full-canvas" width="1280" height="720"></canvas>
      <div id="m-speed-hud" class="m-speed-pill">⚡ 2.0× 快进中 · 松手恢复</div>
      <div id="m-gesture-hud" class="m-gesture-pill"></div>

      ${locked ? `
        <button class="m-full-orb lg-orb" style="position:absolute;left:18px;top:50%;transform:translateY(-50%);z-index:10;width:44px;height:44px" data-action="toggle-touch-lock" title="解除触控锁">
          ${icon('lock', 18)}
        </button>
      ` : `
        <div class="m-full-osd ${ui.fullOsdHidden ? 'is-hidden' : ''}">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:12px">
            <div style="display:flex;align-items:center;gap:10px;min-width:0">
              <button class="m-full-orb lg-orb" style="width:40px;height:40px" data-action="exit-full-player">${icon('back', 18)}</button>
              <div style="min-width:0">
                <div style="font-size:16px;font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(p.title)} ${mode === 'vod' ? esc(p.subtitle) : ''}</div>
                <div id="m-full-telemetry" class="tabular" style="font-size:12px;color:var(--accent-fg);font-weight:600">${esc(tel || '连接中…')}</div>
              </div>
            </div>
            <div style="display:flex;align-items:center;gap:8px">
              ${mode !== 'live' ? `<button class="m-vid-btn" data-action="open-cast-picker" data-cast-mode="${mode}">${icon('cast', 14)} 投屏</button>` : ''}
              <button class="m-vid-btn is-round" data-action="toggle-touch-lock" title="锁定误触">${icon('unlock', 14)}</button>
              <button class="m-vid-btn is-round" data-action="open-sheet" data-sheet="stats" title="统计">${icon('stats', 14)}</button>
            </div>
          </div>

          ${p.phase === 'error' ? `
            <div style="margin:auto;text-align:center;padding:16px 22px;border-radius:18px;background:rgba(12,13,18,0.78);backdrop-filter:blur(16px);max-width:420px">
              <div style="font-size:14px;font-weight:700;color:#FCA5A5;margin-bottom:10px">${esc(p.errorMsg)}</div>
              <div style="display:flex;gap:8px;justify-content:center;flex-wrap:wrap">
                <button class="m-btn is-accent is-sm" data-action="${mode === 'live' ? 'live-retry' : mode === 'tv' ? 'tv-retry' : 'vod-retry'}">重试</button>
                ${mode === 'vod' ? `<button class="m-btn is-sm" style="background:rgba(255,255,255,0.20);color:#FFF" data-action="open-sheet" data-sheet="vod-lines">切换线路</button>` : ''}
                ${mode === 'live' ? `<button class="m-btn is-sm" style="background:rgba(255,255,255,0.20);color:#FFF" data-action="open-sheet" data-sheet="live-rooms">原位换房</button>` : ''}
                ${mode === 'tv' ? `<button class="m-btn is-sm" style="background:rgba(255,255,255,0.20);color:#FFF" data-action="open-sheet" data-sheet="tv-channels">换频道</button>` : ''}
              </div>
            </div>
          ` : p.phase === 'buffering' || p.phase === 'resolving' || p.phase === 'connecting' ? `
            <div style="margin:auto;padding:12px 20px;border-radius:999px;background:rgba(12,13,18,0.74);font-size:13px;font-weight:650">${p.phase === 'buffering' ? '网络缓冲中…' : '正在连接并等待首帧…'}</div>
          ` : mode === 'vod' ? `
            <div class="m-full-center">
              <button class="m-full-orb lg-orb" data-action="vod-prev-ep">${icon('prev', 20)}</button>
              <button class="m-full-orb is-main lg-orb" data-action="vod-toggle-play">${icon(p.isPlaying ? 'pause' : 'play', 26)}</button>
              <button class="m-full-orb lg-orb" data-action="vod-next-ep">${icon('next', 20)}</button>
            </div>
          ` : ''}

          <div>
            ${mode === 'vod' ? `
              <div style="display:flex;justify-content:space-between;font-size:12px;margin-bottom:4px" class="tabular">
                <span id="m-full-time">${formatTime(p.positionSec)} / ${formatTime(p.durationSec)}</span>
                <span style="opacity:0.74">长按 2× · 横滑进退 · 左右滑亮度/音量</span>
              </div>
              <div class="m-scrub-bar" data-action="scrub-click">
                <div class="m-scrub-track">
                  <div id="m-full-fill" class="m-scrub-fill" style="width:${pct}%"></div>
                  <div id="m-full-dot" class="m-scrub-dot" style="left:${pct}%"></div>
                </div>
              </div>
            ` : ''}

            <div class="m-full-dock-row">
              <div class="m-full-island lg-glass">
                ${mode === 'vod' ? `
                  <button class="m-full-pill" data-action="open-sheet" data-sheet="vod-eps">选集</button>
                  <button class="m-full-pill" data-action="open-sheet" data-sheet="vod-lines">换线</button>
                ` : mode === 'live' ? `
                  <button class="m-full-pill" data-action="open-sheet" data-sheet="live-rooms">原位换房</button>
                  <button class="m-full-pill" data-action="open-sheet" data-sheet="live-lines">清晰度</button>
                  <button class="m-full-pill" data-action="live-retry">刷新</button>
                ` : `
                  <button class="m-full-pill" data-action="open-sheet" data-sheet="tv-channels">频道与换源</button>
                  <button class="m-full-pill" data-action="tv-step" data-delta="-1">上一台</button>
                  <button class="m-full-pill" data-action="tv-step" data-delta="1">下一台</button>
                  <button class="m-full-pill" data-action="open-sheet" data-sheet="tv-lines">线路</button>
                `}
              </div>

              <div class="m-full-island lg-glass">
                ${mode === 'vod' ? `<button class="m-full-pill" data-action="open-sheet" data-sheet="tracks">音轨/字幕</button>` : ''}
                ${mode !== 'tv' ? `<button class="m-full-pill ${p.danmakuOn ? 'is-on' : ''}" data-action="open-sheet" data-sheet="danmaku">弹幕</button>` : ''}
                ${mode === 'vod' ? `<button class="m-full-pill tabular" data-action="vod-cycle-speed">${p.speedRate}×</button>` : ''}
                <button class="m-full-pill" data-action="open-sheet" data-sheet="video-cfg">${esc(p.aspect)}</button>
                <button class="m-full-pill" data-action="exit-full-player">${icon('exitFullscreen', 14)}</button>
              </div>
            </div>
          </div>
        </div>
      `}
    </div>
  `;
}

// ==================== 3. FLOATING PERSISTENT MINI CAST REMOTE CAPSULE ====================
export function renderCastMiniBar(app) {
  const s = app.store.state.cast.activeSession;
  if (!s) return '';
  return `
    <div class="m-cast-mini lg-slab" data-action="open-sheet" data-sheet="cast-remote">
      <div style="width:36px;height:36px;border-radius:12px;background:var(--accent-tint);color:var(--accent-fg);display:flex;align-items:center;justify-content:center;flex-shrink:0">
        ${icon('cast', 18)}
      </div>
      <div style="min-width:0;flex:1">
        <div style="font-size:13px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">
          ${s.status === 'connecting' ? '正在投屏连接…' : s.status === 'failed' ? '投屏连接失败' : `正在投屏至 ${esc(s.deviceName)}`}
        </div>
        <div style="font-size:11px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">
          ${esc(s.title)}${s.epLabel ? ` · ${esc(s.epLabel)}` : ''}${s.status === 'no-progress' ? ' · 无进度回报' : ''}
        </div>
      </div>
      <button class="m-btn is-sm is-accent" data-action="open-sheet" data-sheet="cast-remote">遥控</button>
    </div>
  `;
}

// ==================== 4. TOUCH LIQUID GLASS BOTTOM / SIDE SHEETS ====================
export function renderMobileSheet(app) {
  const { store, player, ui } = app;
  const sh = ui.sheet;
  if (!sh) return '';
  const p = player.state;

  let body = '';

  if (sh.type === 'vod-picker') {
    const entry = findSourceEntryById(sh.entryId) || VOD_SOURCE_ENTRIES[0];
    const selLine = entry.lines.find((l) => l.id === sh.lineId) || entry.lines[0];
    const needsSeasonAuth = Boolean(selLine?.wholeSeasonPlaceholder && store.state.panCreds[selLine.panId]?.status !== 'valid');
    const paged = paginateEpisodes(selLine.episodes || [], {
      chunkIdx: sh.epChunkIdx ?? null,
      reverse: Boolean(sh.epReverse),
      pageSize: 24,
    });
    body = `
      <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:4px">
        <h3 style="margin:0;font-size:18px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(entry.title)}</h3>
        <button class="m-btn is-sm ${store.isSourceFavorite(entry.entryId) ? 'is-selected' : ''}" data-action="toggle-src-fav" data-entry-id="${entry.entryId}">${icon(store.isSourceFavorite(entry.entryId) ? 'heartFilled' : 'heart', 13)} ${store.isSourceFavorite(entry.entryId) ? '已藏' : '收藏'}</button>
      </div>
      <div style="font-size:12px;color:var(--text-muted);margin-bottom:12px">${esc(entry.siteName)} · 共 ${paged.total} 集 · 选择线路与剧集起播</div>
      <div class="m-pill-row" style="margin-bottom:12px">
        ${entry.lines.map((l) => `<button class="m-btn is-sm ${l.id === selLine.id ? 'is-selected' : ''}" data-action="vp-pick-line" data-line-id="${l.id}">${esc(l.name)}${l.panId ? ' · 网盘' : ''}</button>`).join('')}
      </div>
      ${needsSeasonAuth ? `
        <div class="m-season-gate-card">
          <div style="font-size:13.5px;font-weight:700;color:var(--accent-fg)">整季共享包 · 授权前仅显示占位</div>
          <div style="font-size:12px;color:var(--text-secondary)">点击下方按钮完成阿里云盘扫码授权后，将在本面板原位展开真实选集。</div>
          <button class="m-btn is-accent" data-action="vp-play" data-entry-id="${entry.entryId}" data-line-id="${selLine.id}" data-ep="1">${icon('cloud', 15)} 扫码授权阿里云盘展开选集</button>
        </div>
      ` : `
        ${(paged.paged || paged.total > 4) ? `
          <div class="m-ep-range-bar" style="margin:0 0 10px">
            <div class="m-pill-row" style="flex:1">
              ${paged.paged ? paged.groups.map((g) => `<button class="m-btn is-sm ${g.idx === paged.activeChunk ? 'is-selected' : ''}" data-action="sh-ep-chunk" data-chunk-idx="${g.idx}">${g.label}</button>`).join('') : ''}
            </div>
            <button class="m-btn is-sm ${sh.epReverse ? 'is-selected' : ''}" data-action="sh-ep-toggle-reverse">${sh.epReverse ? '倒序 ↓' : '正序 ↑'}</button>
          </div>
        ` : ''}
        <div class="m-ep-grid">
          ${paged.items.map((ep) => `<button class="m-ep-btn" data-action="vp-play" data-entry-id="${entry.entryId}" data-line-id="${selLine.id}" data-ep="${ep.ep}">${esc(ep.label)}</button>`).join('')}
        </div>
      `}
    `;
  } else if (sh.type === 'ambiguous-ep') {
    const entry = findSourceEntryById(sh.entryId);
    const line = entry?.lines.find((l) => l.id === sh.lineId);
    body = `
      <h3 style="margin:0 0 6px;font-size:18px">确认目标线路剧集</h3>
      <p style="margin:0 0 12px;font-size:12.5px;color:var(--text-secondary)">「${esc(line?.name || '')}」分集编排与当前线路不一致（${line?.seekable === false ? '且不支持拖动定位' : '请确认集数'}），请选择对应集数起播：</p>
      <div class="m-ep-grid">
        ${(line?.episodes || []).map((ep) => `<button class="m-ep-btn" data-action="vp-play" data-entry-id="${entry?.entryId || ''}" data-line-id="${line?.id || ''}" data-ep="${ep.ep}">${esc(ep.label)}</button>`).join('')}
      </div>
    `;
  } else if (sh.type === 'still-preview') {
    const w = findWorkById(sh.workId);
    const stills = w?.stills || [];
    const idx = Math.max(0, Math.min(stills.length - 1, Number(sh.stillIdx) || 0));
    const st = stills[idx];
    if (!w || !st) return '';
    body = `
      <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:8px">
        <div style="min-width:0">
          <div style="font-size:11px;font-weight:700;color:var(--accent-fg)">${st.isTrailer ? '▶ 先导预告片帧' : '官方高清剧照'} · ${idx + 1} / ${stills.length}</div>
          <h3 style="margin:2px 0 0;font-size:16px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(st.caption)}</h3>
        </div>
        <button class="m-btn is-sm" data-action="close-sheet">关闭</button>
      </div>
      <div style="width:100%;aspect-ratio:16/9;border-radius:16px;overflow:hidden;background:#08080C;margin-bottom:12px">
        <img src="${esc(st.img)}" alt="" style="width:100%;height:100%;object-fit:cover;display:block" />
      </div>
      <div style="display:flex;gap:8px;align-items:center;justify-content:space-between">
        <div style="display:flex;gap:8px">
          <button class="m-btn is-sm" data-action="still-step" data-delta="-1">上一张</button>
          <button class="m-btn is-sm" data-action="still-step" data-delta="1">下一张</button>
        </div>
        <button class="m-btn is-sm is-accent" data-action="still-go-search" data-query="${esc(w.title)}">${icon('search', 13)} 搜正片</button>
      </div>
    `;
  } else if (sh.type === 'cast-picker') {
    const mode = sh.castMode || 'vod';
    const noDevs = Boolean(sh.simEmpty);
    body = `
      <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:6px">
        <h3 style="margin:0;font-size:18px">投屏到局域网设备</h3>
        <button class="m-btn is-sm" data-action="cast-toggle-empty">${noDevs ? '恢复设备列表' : '模拟无设备'}</button>
      </div>
      <p style="margin:0 0 12px;font-size:12px;color:var(--text-muted)">
        ${mode === 'tv' ? '电视频道将从当前直播时刻起播（不支持直播平台房间投屏）。' : '点播将从当前播放进度起播，投出后可返回继续浏览。'}
      </p>
      ${noDevs
        ? `<div style="padding:26px;text-align:center;color:var(--text-muted);font-size:13px">未发现局域网接收设备，请确认电视或 Windows 端与手机在同一 Wi-Fi 并已开启接收。</div>`
        : CAST_DEVICES.map((d) => `
            <button class="m-sheet-row" data-action="cast-start" data-device-id="${d.id}" data-cast-mode="${mode}">
              <div>
                <div style="font-size:14px;font-weight:650">${esc(d.name)}</div>
                <div style="font-size:12px;color:var(--text-muted)">${esc(d.kindLabel)} · ${esc(d.ip)}${!d.reportsProgress ? ' · 不回传进度' : ''}${d.status === 'unreachable' ? ' · 模拟超时失败' : ''}</div>
              </div>
              <span class="m-status-tag ${d.status === 'unreachable' ? 'is-err' : 'is-ok'}">${d.status === 'unreachable' ? '离线' : '投出'}</span>
            </button>
          `).join('')}
    `;
  } else if (sh.type === 'cast-remote') {
    const s = store.state.cast.activeSession;
    if (!s) return '';
    body = `
      <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:6px">
        <h3 style="margin:0;font-size:18px">投屏遥控 · ${esc(s.deviceName)}</h3>
        <span class="m-status-tag ${s.status === 'failed' ? 'is-err' : s.status === 'no-progress' ? 'is-warn' : 'is-ok'}">
          ${s.status === 'connecting' ? '连接中' : s.status === 'failed' ? '连接失败' : s.status === 'no-progress' ? '无进度回报' : s.isPlaying ? '播放中' : '已暂停'}
        </span>
      </div>
      <div style="font-size:13px;color:var(--text-secondary);margin-bottom:14px">
        ${esc(s.title)}${s.epLabel ? ` · ${esc(s.epLabel)}` : ''} · ${esc(s.kindLabel)}
      </div>
      ${s.status === 'failed'
        ? `<div style="padding:12px;border-radius:14px;background:var(--status-error-bg);color:var(--status-error-fg);font-size:13px;margin-bottom:14px">${esc(s.error)}</div>`
        : `
          ${s.mode === 'vod' ? `
            <div style="display:flex;justify-content:space-between;font-size:12px;margin-bottom:8px" class="tabular">
              <span>${s.reportsProgress ? formatTime(s.positionSec) : `上次确认 ${formatTime(s.lastConfirmedPosSec)}`}</span>
              <span>${s.reportsProgress ? formatTime(s.durationSec) : '接收端不回报实时进度'}</span>
            </div>
            <div style="display:grid;grid-template-columns:repeat(4,1fr);gap:8px;margin-bottom:12px">
              <button class="m-btn is-sm" data-action="cast-seek" data-delta="-15">-15s</button>
              <button class="m-btn is-sm is-accent" data-action="cast-toggle-play">${s.isPlaying ? '暂停' : '播放'}</button>
              <button class="m-btn is-sm" data-action="cast-seek" data-delta="15">+15s</button>
              <button class="m-btn is-sm" data-action="cast-next-ep">下一集</button>
            </div>
          ` : `
            <div style="display:grid;grid-template-columns:1fr 1fr;gap:8px;margin-bottom:12px">
              <button class="m-btn is-sm" data-action="cast-tv-step" data-delta="-1">远端上一台</button>
              <button class="m-btn is-sm" data-action="cast-tv-step" data-delta="1">远端下一台</button>
            </div>
          `}
        `}
      <div style="display:grid;grid-template-columns:1fr 1fr;gap:10px;margin-top:8px">
        <button class="m-btn is-primary" data-action="cast-return-local">转回本机续播</button>
        <button class="m-btn" data-action="cast-stop">结束远端播放</button>
      </div>
    `;
  } else if (sh.type === 'tracks') {
    const audios = ['国语 · Dolby Atmos', '原声 · 5.1 环绕', '导演评论音轨'];
    const subs = ['简中 / 双语', '简体中文', '繁体中文', '关闭'];
    body = `
      <h3 style="margin:0 0 12px;font-size:18px">音轨与字幕</h3>
      <div style="font-size:12px;color:var(--text-muted);margin-bottom:6px">音轨</div>
      ${audios.map((a) => `<button class="m-sheet-row ${p.audioTrack === a ? 'is-selected' : ''}" data-action="set-audio" data-val="${esc(a)}"><span>${esc(a)}</span>${p.audioTrack === a ? '<span>当前</span>' : ''}</button>`).join('')}
      <div style="font-size:12px;color:var(--text-muted);margin:10px 0 6px">字幕</div>
      ${subs.map((s) => `<button class="m-sheet-row ${p.subtitleTrack === s ? 'is-selected' : ''}" data-action="set-sub" data-val="${esc(s)}"><span>${esc(s)}</span>${p.subtitleTrack === s ? '<span>当前</span>' : ''}</button>`).join('')}
    `;
  } else if (sh.type === 'danmaku') {
    body = `
      <h3 style="margin:0 0 12px;font-size:18px">弹幕设置</h3>
      <button class="m-sheet-row" data-action="toggle-danmaku">
        <span style="font-weight:600">弹幕总开关</span>
        <span class="m-switch ${p.danmakuOn ? 'is-on' : ''}"></span>
      </button>
      <div style="font-size:12px;color:var(--text-muted);margin:10px 0 6px">字号</div>
      <div class="m-pill-row" style="margin-bottom:10px">
        ${[16, 19, 23].map((v) => `<button class="m-btn is-sm ${p.danmakuFontSize === v ? 'is-selected' : ''}" data-action="set-dm" data-key="danmakuFontSize" data-val="${v}">${v}px</button>`).join('')}
      </div>
      <div style="font-size:12px;color:var(--text-muted);margin:8px 0 6px">透明度</div>
      <div class="m-pill-row" style="margin-bottom:10px">
        ${[0.5, 0.75, 0.88, 1.0].map((v) => `<button class="m-btn is-sm ${Math.abs(p.danmakuOpacity - v) < 0.05 ? 'is-selected' : ''}" data-action="set-dm" data-key="danmakuOpacity" data-val="${v}">${Math.round(v * 100)}%</button>`).join('')}
      </div>
      <div style="font-size:12px;color:var(--text-muted);margin:8px 0 6px">显示区域</div>
      <div class="m-pill-row">
        ${[{ l: '顶部 1/4', v: 0.25 }, { l: '半屏', v: 0.45 }, { l: '全屏', v: 0.85 }].map((a) => `<button class="m-btn is-sm ${Math.abs(p.danmakuArea - a.v) < 0.05 ? 'is-selected' : ''}" data-action="set-dm" data-key="danmakuArea" data-val="${a.v}">${a.l}</button>`).join('')}
      </div>
    `;
  } else if (sh.type === 'video-cfg') {
    body = `
      <h3 style="margin:0 0 12px;font-size:18px">画质、比例与演示状态</h3>
      <div style="font-size:12px;color:var(--text-muted);margin-bottom:6px">画面比例</div>
      <div class="m-pill-row" style="margin-bottom:12px">
        ${['自适应', '铺满', '16:9', '4:3'].map((a) => `<button class="m-btn is-sm ${p.aspect === a ? 'is-selected' : ''}" data-action="set-aspect" data-val="${a}">${a}</button>`).join('')}
      </div>
      ${p.mode === 'vod' ? `
        <div style="font-size:12px;color:var(--text-muted);margin-bottom:6px">播放倍速</div>
        <div class="m-pill-row" style="margin-bottom:12px">
          ${[0.75, 1, 1.25, 1.5, 2].map((r) => `<button class="m-btn is-sm tabular ${p.speedRate === r ? 'is-selected' : ''}" data-action="set-speed" data-val="${r}">${r}×</button>`).join('')}
        </div>
      ` : ''}
      <button class="m-sheet-row" data-action="sim-buffer"><span>模拟网络缓冲状态</span><span class="m-status-tag is-info">演示</span></button>
      ${p.mode === 'vod' ? `<button class="m-sheet-row" data-action="sim-end"><span>模拟本集自然播完（触发连播）</span><span class="m-status-tag is-info">演示</span></button>` : ''}
    `;
  } else if (sh.type === 'stats') {
    const st = p.stats;
    body = `
      <h3 style="margin:0 0 12px;font-size:18px">播放技术统计</h3>
      <div class="m-kv"><span>解码分辨率</span><span class="tabular">${esc(st?.decodedRes || '未上报（不伪造 1080p）')}</span></div>
      <div class="m-kv"><span>画质档位</span><span>${esc(st?.qualityTier || '—')}</span></div>
      <div class="m-kv"><span>当前线路</span><span>${esc(st?.lineName || p.lineName || '—')}</span></div>
      <div class="m-kv"><span>实时下载速度</span><span class="tabular">${esc(st?.downloadSpeedLabel || (p.officialEmbedNoSpeed ? '官方组件不公开网速' : '采样中…'))}</span></div>
      <div class="m-kv"><span>实时码率</span><span class="tabular">${esc(st?.bitrateLabel || '—')}</span></div>
      <div class="m-kv"><span>当前缓冲</span><span class="tabular">${(p.bufferSec || 0).toFixed(1)} s</span></div>
    `;
  } else if (sh.type === 'vod-eps' || sh.type === 'vod-lines') {
    const entry = findSourceEntryById(ui.vodContext?.entryId);
    const line = entry?.lines.find((l) => l.id === ui.vodContext?.lineId) || entry?.lines[0];
    if (sh.type === 'vod-eps') {
      const needsSeasonAuth = Boolean(line?.wholeSeasonPlaceholder && store.state.panCreds[line.panId]?.status !== 'valid');
      const paged = paginateEpisodes(line?.episodes || [], {
        chunkIdx: sh.epChunkIdx ?? null,
        reverse: Boolean(sh.epReverse),
        pageSize: 24,
        activeEp: ui.vodContext?.ep ?? null,
      });
      body = `
        <h3 style="margin:0 0 10px;font-size:18px">选择剧集（共 ${paged.total} 集）</h3>
        ${needsSeasonAuth ? `
          <div class="m-season-gate-card">
            <div style="font-size:13px;font-weight:700;color:var(--accent-fg)">整季共享包 · 授权阿里云盘后展开选集</div>
            <button class="m-btn is-accent" data-action="vod-pick-ep" data-ep="1">${icon('cloud', 14)} 立即扫码授权</button>
          </div>
        ` : `
          ${(paged.paged || paged.total > 4) ? `
            <div class="m-ep-range-bar" style="margin:0 0 10px">
              <div class="m-pill-row" style="flex:1">
                ${paged.paged ? paged.groups.map((g) => `<button class="m-btn is-sm ${g.idx === paged.activeChunk ? 'is-selected' : ''}" data-action="sh-ep-chunk" data-chunk-idx="${g.idx}">${g.label}</button>`).join('') : ''}
              </div>
              <button class="m-btn is-sm ${sh.epReverse ? 'is-selected' : ''}" data-action="sh-ep-toggle-reverse">${sh.epReverse ? '倒序 ↓' : '正序 ↑'}</button>
            </div>
          ` : ''}
          <div class="m-ep-grid">
            ${paged.items.map((ep) => `<button class="m-ep-btn ${ep.ep === ui.vodContext?.ep ? 'is-active' : ''}" data-action="vod-pick-ep" data-ep="${ep.ep}">${esc(ep.label)}</button>`).join('')}
          </div>
        `}
      `;
    } else {
      body = `
        <h3 style="margin:0 0 10px;font-size:18px">切换点播线路</h3>
        ${(entry?.lines || []).map((l) => `<button class="m-sheet-row ${l.id === line?.id ? 'is-selected' : ''}" data-action="vod-switch-line" data-line-id="${l.id}"><span>${esc(l.name)}${l.panId ? ' · 网盘' : ''}</span><span style="font-size:12px;opacity:0.7">${esc(l.qualityTier || '')}</span></button>`).join('')}
      `;
    }
  } else if (sh.type === 'live-lines') {
    const room = findLiveRoomById(ui.liveRoomId);
    body = `
      <h3 style="margin:0 0 10px;font-size:18px">切换清晰度 / CDN</h3>
      ${room.cdnLines.length
        ? room.cdnLines.map((l) => `<button class="m-sheet-row ${l.id === ui.liveLineId ? 'is-selected' : ''}" data-action="live-pick-line" data-line-id="${l.id}"><span>${esc(l.name)}</span><span class="tabular">${esc(l.qualityTier || '')}</span></button>`).join('')
        : `<div style="padding:18px;color:var(--text-muted);font-size:13px">当前房间暂无可用线路，请切换其他房间。</div>`}
    `;
  } else if (sh.type === 'live-rooms') {
    body = `
      <h3 style="margin:0 0 10px;font-size:18px">原位切换直播间</h3>
      ${LIVE_ROOMS.map((r) => `
        <button class="m-sheet-row ${r.id === ui.liveRoomId ? 'is-selected' : ''}" data-action="live-switch-room" data-room-id="${r.id}">
          <div style="min-width:0;flex:1"><div style="font-size:14px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(r.title)}</div><div style="font-size:12px;color:var(--text-muted)">${esc(r.platformName)} · ${esc(r.host)}</div></div>
          <span class="tabular" style="font-size:11px">${esc(r.popularityLabel)}</span>
        </button>
      `).join('')}
    `;
  } else if (sh.type === 'deferred-live') {
    body = `
      <h3 style="margin:0 0 10px;font-size:18px">暂缓接入平台说明</h3>
      ${DEFERRED_LIVE_PLATFORMS.map((d) => `<div class="m-sheet-row" style="cursor:default"><div><div style="font-weight:650">${esc(d.name)}</div><div style="font-size:12px;color:var(--text-muted)">${esc(d.reason)}</div></div></div>`).join('')}
    `;
  } else if (sh.type === 'tv-lines' || sh.type === 'tv-channels') {
    const src = store.state.tvSources.find((s) => s.id === ui.tvPlayingSourceId) || store.state.tvSources[0];
    const ch = src ? flattenSourceChannels(src).find((c) => c.id === ui.tvChannelId) : null;
    body = sh.type === 'tv-lines'
      ? `
        <h3 style="margin:0 0 10px;font-size:18px">切换频道线路</h3>
        ${(ch?.lines || []).map((l) => `<button class="m-sheet-row ${l.id === ui.tvLineId ? 'is-selected' : ''}" data-action="tv-pick-line" data-line-id="${l.id}"><span>${esc(l.name)}</span><span>${esc(l.qualityTier || '')}</span></button>`).join('')}
      `
      : `
        <h3 style="margin:0 0 10px;font-size:18px">全屏频道与换源</h3>
        <div class="m-pill-row" style="margin-bottom:10px">
          ${store.state.tvSources.map((s) => `<button class="m-btn is-sm ${s.id === (sh.sourceId || ui.tvSourceId) ? 'is-selected' : ''}" data-action="sh-tv-src" data-source-id="${s.id}">${esc(s.name.replace(/（.*）/, ''))}</button>`).join('')}
        </div>
        ${flattenSourceChannels(store.state.tvSources.find((s) => s.id === (sh.sourceId || ui.tvSourceId)) || src).map((c) => `
          <button class="m-sheet-row ${c.id === ui.tvChannelId ? 'is-selected' : ''}" data-action="tv-play-channel" data-source-id="${sh.sourceId || ui.tvSourceId}" data-group-id="${c.groupId}" data-channel-id="${c.id}" data-close="1">
            <span><strong class="tabular">${String(c.number).padStart(2, '0')}</strong> · ${esc(c.name)}</span>
            <span style="font-size:11px;opacity:0.7">${c.lines.length}线</span>
          </button>
        `).join('')}
      `;
  } else if (sh.type === 'tv-sources') {
    body = `
      <h3 style="margin:0 0 10px;font-size:18px">电视订阅源管理（手动刷新）</h3>
      ${store.state.tvSources.map((s) => `
        <div class="m-sheet-row" style="flex-direction:column;align-items:stretch;cursor:default">
          <div style="display:flex;justify-content:space-between;align-items:center">
            <strong style="font-size:14px">${esc(s.name)}</strong>
            <span style="font-size:11px;color:${s.refreshing ? 'var(--accent-fg)' : 'var(--text-muted)'};font-weight:${s.refreshing ? 650 : 400}">${s.refreshing ? '刷新中…' : esc(s.lastRefreshed)}</span>
          </div>
          ${s.refreshError ? `<div style="font-size:12px;color:var(--status-warning-fg)">${esc(s.refreshError)}</div>` : ''}
          <div style="display:flex;gap:8px;margin-top:4px">
            <button class="m-btn is-sm is-accent" data-action="tv-refresh" data-source-id="${s.id}">手动刷新</button>
            <button class="m-btn is-sm" data-action="tv-refresh-fail" data-source-id="${s.id}">模拟坏源刷新</button>
          </div>
        </div>
      `).join('')}
      <form data-form-action="add-tv-source" style="margin-top:12px;display:flex;flex-direction:column;gap:8px">
        <input id="m-tv-name" class="m-input" placeholder="新订阅源名称（如：运营商高清源）" value="新订阅测试源" />
        <input id="m-tv-url" class="m-input" placeholder="M3U 或 TVBox 订阅地址" value="https://demo.irisoptic.local/iptv/extra.m3u" />
        <button type="submit" class="m-btn is-primary">添加订阅源</button>
      </form>
    `;
  } else if (sh.type === 'pan-auth') {
    const prov = PAN_PROVIDERS.find((x) => x.id === sh.panId) || PAN_PROVIDERS[0];
    const expired = Boolean(sh.qrExpired);
    const seed = sh.qrSeed || 1;
    body = `
      <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:6px">
        <h3 style="margin:0;font-size:18px">${esc(prov.name)} 授权登录</h3>
        <span class="m-status-tag ${expired ? 'is-warn' : 'is-ok'}">${expired ? '二维码已过期' : '有效期 01:58'}</span>
      </div>
      <p style="margin:0 0 12px;font-size:12px;line-height:1.55;color:var(--text-secondary)">${esc(prov.evidenceNote || `可用方式：${(prov.methodLabels || []).join(' / ')}。`)}</p>
      <div class="m-qr-card">
        <div class="m-qr-frame">
          <div style="${expired ? 'opacity:0.22;filter:blur(2px)' : ''}">${renderDemoQrSvg(`mob-${prov.id}-${seed}`, { size: 152, badge: prov.name.slice(0, 2), accent: '#E5A93C' })}</div>
          ${expired ? `
            <div class="m-qr-expired">
              <span>二维码已过期</span>
              <button class="m-btn is-sm is-accent" data-action="pan-auth-refresh">点击刷新二维码</button>
            </div>
          ` : ''}
        </div>
        <div style="font-size:12px;color:var(--text-secondary);text-align:center">
          使用 <strong>${esc(prov.name)}</strong> App 扫一扫或一键模拟授权 · 凭据仅存本机
        </div>
      </div>
      ${prov.manualFieldLabel ? `
        <input class="m-input" style="width:100%;display:block;margin-bottom:12px" type="text" placeholder="或手填 ${esc(prov.manualFieldLabel)}（演示可留空）" />
      ` : ''}
      ${sh.notice ? `<div style="padding:10px 12px;border-radius:12px;background:var(--status-warning-bg);color:var(--status-warning-fg);font-size:12px;margin-bottom:10px">${esc(sh.notice)}</div>` : ''}
      <div style="display:flex;gap:8px;flex-wrap:wrap;margin-bottom:4px">
        ${!expired ? `
          <button class="m-btn is-accent" style="flex:1" data-action="pan-auth-ok" data-pan-id="${prov.id}">模拟扫码 / App 授权成功</button>
          <button class="m-btn" data-action="pan-auth-expire" data-pan-id="${prov.id}">模拟过期</button>
        ` : `
          <button class="m-btn is-accent" style="flex:1" data-action="pan-auth-refresh">刷新二维码</button>
        `}
        <button class="m-btn" data-action="pan-auth-err">网络超时</button>
        <button class="m-btn" data-action="close-sheet">取消（保留原选集）</button>
      </div>
    `;
  } else if (sh.type === 'bgm-config') {
    body = `
      <h3 style="margin:0 0 10px;font-size:18px">Bangumi 番剧资料加速地址</h3>
      <form data-form-action="save-bgm" style="display:flex;flex-direction:column;gap:8px">
        <input id="m-bgm-base" class="m-input" value="${esc(store.state.bangumi.accelBase)}" placeholder="https://api.bgm.tv/v0" />
        <button type="submit" class="m-btn is-accent">保存加速地址</button>
      </form>
    `;
  } else if (sh.type === 'confirm-clear-history') {
    body = `
      <h3 style="margin:0 0 8px;font-size:18px">确认清空全部播放历史？</h3>
      <p style="margin:0 0 16px;font-size:13px;color:var(--text-secondary)">仅清空各站点的观看进度记录，您的「作品收藏」与「片源收藏」将完全保留。</p>
      <div style="display:grid;grid-template-columns:1fr 1fr;gap:10px">
        <button class="m-btn" data-action="close-sheet">取消</button>
        <button class="m-btn is-accent" data-action="confirm-clear-history">确认清空历史</button>
      </div>
    `;
  } else if (sh.type === 'tmdb-config') {
    const t = store.state.tmdb;
    body = `
      <h3 style="margin:0 0 10px;font-size:18px">TMDB 资料源配置</h3>
      <form data-form-action="save-tmdb" style="display:flex;flex-direction:column;gap:8px">
        <input id="m-tmdb-key" class="m-input" value="${esc(t.apiKey)}" placeholder="TMDB API Key" />
        <input id="m-tmdb-api" class="m-input" value="${esc(t.apiBase)}" placeholder="API 地址（独立配置）" />
        <input id="m-tmdb-img" class="m-input" value="${esc(t.imageBase)}" placeholder="图片地址（独立配置）" />
        <div style="display:flex;gap:8px;margin-top:4px">
          <button type="submit" class="m-btn is-accent" style="flex:1">保存配置</button>
          <button type="button" class="m-btn" data-action="save-tmdb-demo">载入演示 Key</button>
        </div>
      </form>
    `;
  } else if (sh.type === 'pack-config') {
    body = `
      <h3 style="margin:0 0 10px;font-size:18px">安装点播源包（单活动包）</h3>
      <form data-form-action="save-pack" style="display:flex;flex-direction:column;gap:8px">
        <input id="m-pack-url" class="m-input" value="https://demo.irisoptic.local/source-pack/v1/manifest.json" />
        <button type="submit" class="m-btn is-accent">安装演示源包并自动续搜</button>
      </form>
    `;
  } else if (sh.type === 'lan-send-tv') {
    body = `
      <h3 style="margin:0 0 6px;font-size:18px">局域网发词给客厅 TV</h3>
      <p style="margin:0 0 12px;font-size:12px;color:var(--text-secondary)">在手机输入冷门外语或长片名，一键推送到同局域网 Irisoptic TV 搜索框。</p>
      <form data-form-action="lan-send-custom" style="display:flex;gap:8px;margin-bottom:10px">
        <input id="m-lan-input" class="m-input" placeholder="输入片名（支持日/英/中文）" value="Frieren 葬送的芙莉莲" />
        <button type="submit" class="m-btn is-accent">发送</button>
      </form>
      <div class="m-pill-row">
        ${LAN_MOBILE_INPUT_PRESETS.map((pr) => `<button class="m-btn is-sm" data-action="lan-send-preset" data-text="${esc(pr.text)}">${esc(pr.label)}</button>`).join('')}
      </div>
    `;
  } else if (sh.type === 'local-file') {
    body = `
      <h3 style="margin:0 0 8px;font-size:18px">播放本机视频文件</h3>
      <p style="margin:0 0 12px;font-size:12px;color:var(--text-secondary)">本地文件不显示虚假下载速度，支持全部触摸手势与横竖屏切换。</p>
      <button class="m-sheet-row" data-action="play-local-demo">
        <div><div style="font-weight:650">潮汐之镜_S01E04_4K_HDR_Remux.mkv</div><div style="font-size:12px;color:var(--text-muted)">本地存储 · 4.82 GB · HEVC 10bit</div></div>
        <span class="m-status-tag is-ok">播放</span>
      </button>
    `;
  }

  return `
    <div class="m-sheet lg-slab" data-sheet-box="true">
      <div class="m-sheet-handle"></div>
      ${body}
    </div>
  `;
}
