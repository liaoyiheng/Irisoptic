/**
 * Irisoptic Windows Desktop — Windowed Theater VOD Player, Detached Liquid Glass Fullscreen Player,
 * Cast Sender + Desktop Cast Receiver Takeover, and Desktop Modals / Fullscreen Drawers.
 */

import { findWorkById } from '../../shared/data/catalog.js';
import { VOD_SOURCE_ENTRIES, findSourceEntryById, paginateEpisodes } from '../../shared/data/sources.js';
import { DEFERRED_LIVE_PLATFORMS, findLiveRoomById, flattenSourceChannels } from '../../shared/data/live_tv.js';
import { PAN_PROVIDERS, CAST_DEVICES } from '../../shared/data/pan_cast.js';
import { icon, formatTime, renderDemoQrSvg } from '../../shared/core/icons.js';
import { esc, formatTelemetry } from './views_desktop.js';

// ==================== 1. WINDOWED DESKTOP THEATER VOD WATCH ====================
export function renderVodWatchDesktop(app) {
  const { store, player, ui } = app;
  const ctx = ui.vodContext;
  const entry = ctx ? findSourceEntryById(ctx.entryId) : VOD_SOURCE_ENTRIES[0];
  const line = entry?.lines.find((l) => l.id === ctx?.lineId) || entry?.lines[0];
  const p = player.state;
  const pct = p.durationSec > 0 ? Math.min(100, (p.positionSec / p.durationSec) * 100) : 0;
  const tel = formatTelemetry(p);
  const isSrcFav = entry ? store.isSourceFavorite(entry.entryId) : false;

  return `
    <div class="d-vod-watch">
      <div style="min-width:0">
        <div class="d-video-stage" id="d-stage-video" data-dbl-full="1">
          <canvas id="d-inline-canvas" width="960" height="540"></canvas>
          <div class="d-vid-hud">
            <div class="d-vid-row">
              <div style="display:flex;align-items:center;gap:8px;min-width:0">
                <span class="d-vid-chip is-title" style="pointer-events:none">${esc(entry?.cleanTitle || entry?.title || p.title || '正在播放')} ${p.subtitle ? `· ${esc(p.subtitle)}` : ''}</span>
                ${store.state.statsAlwaysOn && tel ? `<span class="d-vid-chip tabular" id="d-inline-telemetry">${esc(tel)}</span>` : ''}
              </div>
              <div style="display:flex;gap:6px">
                <button class="d-vid-chip" data-action="open-cast-picker" data-cast-mode="vod">${icon('cast', 14)} 投屏电视</button>
                <button class="d-vid-chip" data-action="open-modal" data-modal="stats">${icon('stats', 14)} 指标</button>
                <button class="d-vid-chip" data-action="enter-fullscreen" title="进入全屏 (F)">${icon('fullscreen', 14)} 全屏 (F)</button>
              </div>
            </div>

            ${p.phase === 'error' ? `
              <div style="text-align:center;padding:10px 18px;border-radius:16px;background:rgba(10,12,18,0.78);backdrop-filter:blur(14px);max-width:440px;margin:0 auto">
                <div style="font-size:13px;color:#FCA5A5;margin-bottom:10px">${esc(p.errorMsg || '流解析失败')}</div>
                <div style="display:flex;gap:8px;justify-content:center;flex-wrap:wrap">
                  <button class="d-btn is-sm is-accent" data-action="vod-retry">重新起播</button>
                  ${entry ? `<button class="d-btn is-sm" style="background:rgba(255,255,255,0.18);color:#FFF" data-action="open-modal" data-modal="vod-lines">切换其他线路</button>` : ''}
                </div>
              </div>
            ` : p.phase === 'buffering' || p.phase === 'resolving' || p.phase === 'connecting' ? `
              <div style="text-align:center;padding:8px 18px;border-radius:999px;background:rgba(10,12,18,0.74);font-size:13px;font-weight:600;margin:0 auto">${p.phase === 'buffering' ? '网络缓冲中…' : '正在解析首帧…'}</div>
            ` : '<div></div>'}

            <div>
              <div class="d-scrub-zone" id="d-inline-scrub" data-action="scrub-click">
                <div class="d-scrub-preview tabular" id="d-inline-preview">00:00</div>
                <div class="d-scrub-track">
                  <div class="d-scrub-fill" id="d-vod-fill" style="width:${pct}%"></div>
                  <div class="d-scrub-thumb" id="d-vod-dot" style="left:${pct}%"></div>
                </div>
              </div>
              <div class="d-vid-row" style="margin-top:4px">
                <div style="display:flex;align-items:center;gap:6px">
                  <button class="d-vid-chip" data-action="vod-toggle-play" title="播放/暂停 (Space)">${icon(p.isPlaying ? 'pause' : 'play', 14)} ${p.isPlaying ? '暂停' : '播放'}</button>
                  <button class="d-vid-chip" data-action="vod-next-ep">${icon('next', 14)} 下一集</button>
                  <span class="tabular" id="d-vod-time" style="font-size:12px;margin-left:6px">${formatTime(p.positionSec)} / ${formatTime(p.durationSec)}</span>
                </div>
                <div style="display:flex;align-items:center;gap:6px">
                  <button class="d-vid-chip" data-action="player-toggle-mute" title="静音 (M)">${icon(p.muted ? 'mute' : 'volume', 14)} ${p.muted ? '静音' : `${p.volume}%`}</button>
                  <button class="d-vid-chip tabular" data-action="vod-cycle-speed">${p.speedRate}×</button>
                  <button class="d-vid-chip" data-action="enter-fullscreen">${icon('fullscreen', 14)}</button>
                </div>
              </div>
            </div>
          </div>
        </div>

        <div style="display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;margin-top:14px">
          <div>
            <h2 style="margin:0;font-size:20px">${esc(entry?.cleanTitle || entry?.title || p.title || '')} ${p.subtitle ? `· ${esc(p.subtitle)}` : ''}</h2>
            <div style="margin-top:4px;font-size:12.5px;color:var(--accent-fg);font-weight:600" class="tabular" id="d-vod-sub-tel">${esc(tel || '连接中…')} · ${esc(entry?.siteName || '本地文件')}</div>
          </div>
          <div style="display:flex;gap:8px;flex-wrap:wrap">
            <button class="d-btn is-sm is-accent" data-action="open-cast-picker" data-cast-mode="vod">${icon('cast', 14)} 投屏电视</button>
            <button class="d-btn is-sm" data-action="open-modal" data-modal="tracks">音轨/字幕</button>
            <button class="d-btn is-sm" data-action="open-modal" data-modal="danmaku">弹幕设置</button>
            <button class="d-btn is-sm" data-action="open-modal" data-modal="aspect">比例 · ${esc(p.aspect)}</button>
            <button class="d-btn is-sm" data-action="sim-buffer">模拟缓冲</button>
            <button class="d-btn is-sm" data-action="sim-end">模拟播完</button>
            ${entry ? `<button class="d-btn is-sm ${isSrcFav ? 'is-selected' : ''}" data-action="toggle-source-fav" data-entry-id="${entry.entryId}">${icon(isSrcFav ? 'heartFilled' : 'heart', 14)} ${isSrcFav ? '已存源' : '收藏片源'}</button>` : ''}
          </div>
        </div>

        ${(() => {
          if (!entry) return '';
          const work = entry.workId ? findWorkById(entry.workId) : null;
          const rawAlt = VOD_SOURCE_ENTRIES.filter((e) =>
            (entry.workId && e.workId === entry.workId) ||
            (e.cleanTitle && entry.cleanTitle && e.cleanTitle === entry.cleanTitle)
          );
          const bySite = new Map();
          bySite.set(entry.siteId, entry);
          for (const ae of rawAlt) {
            if (!bySite.has(ae.siteId)) bySite.set(ae.siteId, ae);
          }
          const altEntries = [...bySite.values()];
          if (!work && altEntries.length <= 1) return '';
          return `
            <div class="d-alt-sources-strip lg-slab">
              <div style="display:flex;align-items:center;justify-content:space-between;gap:10px;flex-wrap:wrap">
                <div style="display:flex;align-items:center;gap:8px;min-width:0">
                  <strong style="font-size:13px">同片跨站片源比对（${altEntries.length} 站）</strong>
                  ${work ? `<span style="font-size:12px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(work.tagline || (work.genreLabels || work.tags || []).join(' / '))}</span>` : ''}
                </div>
                ${work ? `<button class="d-sec-link" data-action="open-work" data-work-id="${work.id}">查看完整演职档案 ${icon('chevronRight', 13)}</button>` : ''}
              </div>
              <div class="d-alt-source-grid">
                ${altEntries.map((ae) => {
                  const isCur = ae.entryId === entry.entryId;
                  const topTier = ae.lines.map((l) => l.qualityTier || l.name).slice(0, 2).join(' · ');
                  return `
                    <button class="d-alt-source-pill ${isCur ? 'is-active' : ''}" data-action="vp-play" data-entry-id="${ae.entryId}" data-line-id="${ae.lines[0]?.id || ''}" data-ep="${ctx?.ep || 1}">
                      <div style="min-width:0;flex:1">
                        <div style="font-size:12.5px;font-weight:700;color:${isCur ? 'var(--accent-fg)' : 'var(--text-primary)'}">${esc(ae.siteName)}${isCur ? ' · 当前站' : ''}</div>
                        <div style="margin-top:2px;font-size:11px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(topTier)}</div>
                      </div>
                      <span class="d-status-tag ${isCur ? 'is-ok' : 'is-info'}">${isCur ? '在播' : '切站'}</span>
                    </button>
                  `;
                }).join('')}
              </div>
            </div>
          `;
        })()}
      </div>

      <!-- Right Desktop Episode & Line Matrix -->
      <aside class="d-panel lg-slab">
        ${entry ? `
          <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:10px">
            <strong style="font-size:14px">切换线路 · ${esc(entry.siteName)}</strong>
          </div>
          <div style="display:flex;flex-direction:column;gap:6px;margin-bottom:16px">
            ${entry.lines.map((l) => `
              <button class="d-btn is-sm ${l.id === line?.id ? 'is-selected' : ''}" style="justify-content:space-between;width:100%" data-action="vod-switch-line" data-entry-id="${entry.entryId}" data-line-id="${l.id}">
                <span>${esc(l.name)}</span>
                <span style="font-size:11px;opacity:0.78">${l.panId ? '网盘' : l.exactEpisodeMap === false ? '异编排' : esc(l.qualityTier || '')}</span>
              </button>
            `).join('')}
          </div>

          ${(() => {
            const needsSeasonAuth = Boolean(line?.wholeSeasonPlaceholder && store.state.panCreds[line.panId]?.status !== 'valid');
            if (needsSeasonAuth) {
              return `
                <div class="d-season-gate">
                  <div style="font-size:13px;font-weight:700;color:var(--accent-fg)">整季共享包 · 授权前仅显示占位</div>
                  <div style="font-size:12px;color:var(--text-secondary)">点击下方按钮扫码授权阿里云盘后展开全部真实选集。</div>
                  <button class="d-btn is-sm is-accent" data-action="vod-switch-ep" data-ep="1">${icon('cloud', 14)} 扫码授权阿里云盘展开选集</button>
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
              <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:8px;gap:6px">
                <strong style="font-size:14px">选集（共 ${paged.total} 集）</strong>
                <div style="display:flex;gap:5px">
                  ${paged.total > 4 ? `<button class="d-btn is-sm ${ui.epReverse ? 'is-selected' : ''}" style="height:26px;padding:0 8px;font-size:11px" data-action="ep-toggle-reverse">${ui.epReverse ? '倒序 ↓' : '正序 ↑'}</button>` : ''}
                  <button class="d-btn is-sm ${store.state.autoNextEpisode ? 'is-selected' : ''}" style="height:26px;padding:0 8px;font-size:11px" data-action="toggle-auto-next">连播:${store.state.autoNextEpisode ? '开' : '关'}</button>
                </div>
              </div>
              ${paged.paged ? `
                <div style="display:flex;gap:5px;flex-wrap:wrap;margin-bottom:8px">
                  ${paged.groups.map((g) => `<button class="d-btn is-sm ${g.idx === paged.activeChunk ? 'is-selected' : ''}" style="height:25px;padding:0 9px;font-size:11px" data-action="ep-chunk" data-chunk-idx="${g.idx}">${g.label}</button>`).join('')}
                </div>
              ` : ''}
              <div class="d-ep-grid">
                ${paged.items.map((ep) => `
                  <button class="d-ep-btn ${ep.ep === ctx?.ep ? 'is-active' : ''}" data-action="vod-switch-ep" data-ep="${ep.ep}">${esc(ep.label)}</button>
                `).join('')}
              </div>
            `;
          })()}
        ` : `<div style="font-size:13px;color:var(--text-muted)">正在播放本地视频文件，无远程选集列表。</div>`}
      </aside>
    </div>
  `;
}

// ==================== 2. TRUE FULLSCREEN DETACHED APPLE LIQUID GLASS PLAYER ====================
export function renderFullscreenDesktop(app) {
  const { store, player, ui } = app;
  const p = player.state;
  const pct = p.durationSec > 0 ? Math.min(100, (p.positionSec / p.durationSec) * 100) : 0;
  const tel = formatTelemetry(p);
  const incoming = store.state.cast.incomingTakeover;
  const isVod = p.mode === 'vod';
  const isLive = p.mode === 'live';
  const isTv = p.mode === 'tv';

  return `
    <canvas id="d-full-canvas" width="1280" height="720"></canvas>

    <div class="d-full-hud ${ui.fullHudIdle && !ui.fullDrawer ? 'is-idle' : ''}" id="d-full-hud">
      <!-- Top Floating Bar -->
      <div class="d-vid-row">
        <div style="display:flex;align-items:center;gap:12px">
          <button class="d-full-orb lg-orb" style="width:44px;height:44px" data-action="${incoming ? 'stop-incoming-cast' : 'exit-fullscreen'}" title="${incoming ? '结束投屏接收' : '退出全屏 (Esc)'}">${icon('back', 18)}</button>
          <div>
            ${incoming ? `<span class="d-status-tag is-ok" style="margin-bottom:4px">正在接收来自 ${esc(incoming.senderName)} 的桌面投屏</span>` : ''}
            <div style="font-size:17px;font-weight:700;text-shadow:0 2px 10px rgba(0,0,0,0.65)">${esc(p.title)} ${p.subtitle ? `· ${esc(p.subtitle)}` : ''}</div>
            <div id="d-full-telemetry" class="tabular" style="font-size:12px;color:var(--accent-solid);font-weight:600;margin-top:2px">${esc(tel || '信号连接中…')}</div>
          </div>
        </div>

        <div class="d-full-island lg-glass">
          ${incoming ? `<button data-action="stop-incoming-cast">结束接收并返回</button>` : ''}
          ${!isLive && !incoming ? `<button data-action="open-cast-picker" data-cast-mode="${isTv ? 'tv' : 'vod'}">${icon('cast', 14)} 投屏</button>` : ''}
          <button data-action="full-drawer" data-drawer="stats">${icon('stats', 14)} 指标</button>
          <button data-action="exit-fullscreen" title="退出全屏 (Esc / F)">${icon('exitFullscreen', 15)} 退出全屏</button>
        </div>
      </div>

      <!-- Center Detached Spherical Liquid Glass Orbs (Or Phase Error/Buffering Recovery!) -->
      ${p.phase === 'error' ? `
        <div style="margin:auto;text-align:center;padding:18px 26px;border-radius:20px;background:rgba(10,12,18,0.82);backdrop-filter:blur(16px);max-width:460px">
          <div style="font-size:15px;font-weight:700;color:#FCA5A5;margin-bottom:12px">${esc(p.errorMsg || '流解析失败')}</div>
          <div style="display:flex;gap:8px;justify-content:center;flex-wrap:wrap">
            <button class="d-btn is-sm is-accent" data-action="${isLive ? 'live-refresh' : isTv ? 'tv-retry' : 'vod-retry'}">重试当前线路</button>
            ${isVod ? `<button class="d-btn is-sm" style="background:rgba(255,255,255,0.18);color:#FFF" data-action="full-drawer" data-drawer="lines">切换其他线路</button>` : ''}
            ${isTv ? `<button class="d-btn is-sm" style="background:rgba(255,255,255,0.18);color:#FFF" data-action="full-drawer" data-drawer="tv-channels">换频道</button>` : ''}
          </div>
        </div>
      ` : p.phase === 'buffering' || p.phase === 'resolving' || p.phase === 'connecting' ? `
        <div style="margin:auto;padding:12px 22px;border-radius:999px;background:rgba(10,12,18,0.76);font-size:14px;font-weight:650">${p.phase === 'buffering' ? '网络缓冲中…' : '正在连接媒体并等待首帧…'}</div>
      ` : `
        <div class="d-full-center-orbs">
          ${isVod ? `<button class="d-full-orb lg-orb" data-action="vod-seek-delta" data-delta="-10" title="后退 10 秒 (←)">${icon('prev', 22)}</button>` : ''}
          <button class="d-full-orb is-play lg-orb" data-action="vod-toggle-play" title="播放/暂停 (Space)">${icon(p.isPlaying ? 'pause' : 'play', 28)}</button>
          ${isVod ? `<button class="d-full-orb lg-orb" data-action="vod-seek-delta" data-delta="10" title="前进 10 秒 (→)">${icon('next', 22)}</button>` : ''}
        </div>
      `}

      <!-- Bottom Detached Liquid Glass Timeline + Split Left/Right Islands -->
      <div>
        ${isVod ? `
          <div style="display:flex;justify-content:space-between;font-size:12px;margin-bottom:4px;text-shadow:0 1px 6px rgba(0,0,0,0.7)" class="tabular">
            <span id="d-full-time">${formatTime(p.positionSec)} / ${formatTime(p.durationSec)}</span>
            <span style="opacity:0.8">Space 暂停 · ←/→ 10s · ↑/↓ 音量 · M 静音 · F 全屏 · Esc 逐层退出</span>
          </div>
          <div class="d-scrub-zone" id="d-full-scrub" data-action="scrub-click">
            <div class="d-scrub-preview tabular" id="d-full-preview">00:00</div>
            <div class="d-scrub-track">
              <div class="d-scrub-fill" id="d-full-fill" style="width:${pct}%"></div>
              <div class="d-scrub-thumb" id="d-full-dot" style="left:${pct}%"></div>
            </div>
          </div>
        ` : ''}

        <div class="d-vid-row" style="margin-top:8px">
          <div class="d-full-island lg-glass">
            ${isVod ? `
              <button data-action="full-drawer" data-drawer="episodes">选集</button>
              <button data-action="full-drawer" data-drawer="lines">换线</button>
            ` : isLive ? `
              <button data-action="full-drawer" data-drawer="live-lines">清晰度 / 节点</button>
              <button data-action="live-refresh">刷新流</button>
            ` : `
              <button data-action="full-drawer" data-drawer="tv-channels">频道列表</button>
              <button data-action="full-drawer" data-drawer="tv-lines">线路</button>
            `}
          </div>

          <div class="d-full-island lg-glass">
            ${isVod ? `<button data-action="full-drawer" data-drawer="tracks">音轨/字幕</button>` : ''}
            ${!isTv ? `<button data-action="full-drawer" data-drawer="danmaku">弹幕${p.danmakuOn ? '·开' : '·关'}</button>` : ''}
            ${isVod ? `<button class="tabular" data-action="vod-cycle-speed">${p.speedRate}×</button>` : ''}
            <button data-action="full-drawer" data-drawer="aspect">${esc(p.aspect)}</button>
            <button data-action="player-toggle-mute">${icon(p.muted ? 'mute' : 'volume', 14)} <span class="tabular">${p.muted ? '0%' : `${p.volume}%`}</span></button>
          </div>
        </div>
      </div>
    </div>

    ${ui.fullDrawer ? renderFullscreenDrawer(app) : ''}
  `;
}

function renderFullscreenDrawer(app) {
  const { ui, player, store } = app;
  const d = ui.fullDrawer;
  const p = player.state;
  let title = '';
  let content = '';

  if (d === 'episodes' || d === 'lines') {
    const entry = ui.vodContext ? findSourceEntryById(ui.vodContext.entryId) : null;
    const line = entry?.lines.find((l) => l.id === ui.vodContext?.lineId) || entry?.lines[0];
    if (d === 'episodes') {
      const needsSeasonAuth = Boolean(line?.wholeSeasonPlaceholder && store.state.panCreds[line.panId]?.status !== 'valid');
      const paged = paginateEpisodes(line?.episodes || [], {
        chunkIdx: ui.epChunkIdx ?? null,
        reverse: Boolean(ui.epReverse),
        pageSize: 24,
        activeEp: ui.vodContext?.ep ?? null,
      });
      title = `选集 · ${entry?.title || ''}`;
      content = !entry
        ? '<p style="color:var(--text-muted)">本地文件无选集</p>'
        : needsSeasonAuth
          ? `<div class="d-season-gate"><div style="font-size:13px;font-weight:700;color:var(--accent-fg)">整季共享包 · 授权前仅显示占位</div><button class="d-btn is-sm is-accent" data-action="vod-switch-ep" data-ep="1">${icon('cloud', 14)} 扫码授权阿里云盘</button></div>`
          : `
            ${(paged.paged || paged.total > 4) ? `
              <div class="d-ep-range-bar">
                <div style="display:flex;gap:5px;flex-wrap:wrap">
                  ${paged.paged ? paged.groups.map((g) => `<button class="d-btn is-sm ${g.idx === paged.activeChunk ? 'is-selected' : ''}" style="height:25px;padding:0 8px;font-size:11px" data-action="ep-chunk" data-chunk-idx="${g.idx}">${g.label}</button>`).join('') : ''}
                </div>
                <button class="d-btn is-sm ${ui.epReverse ? 'is-selected' : ''}" style="height:25px;padding:0 8px;font-size:11px" data-action="ep-toggle-reverse">${ui.epReverse ? '倒序 ↓' : '正序 ↑'}</button>
              </div>
            ` : ''}
            <div class="d-ep-grid">
              ${paged.items.map((ep) => `<button class="d-ep-btn ${ep.ep === ui.vodContext?.ep ? 'is-active' : ''}" data-action="vod-switch-ep" data-ep="${ep.ep}">${esc(ep.label)}</button>`).join('')}
            </div>
          `;
    } else {
      title = `线路切换 · ${entry?.siteName || ''}`;
      content = entry ? entry.lines.map((l) => `
        <button class="d-sheet-row" data-action="vod-switch-line" data-entry-id="${entry.entryId}" data-line-id="${l.id}">
          <div><div style="font-size:13.5px;font-weight:650">${esc(l.name)}${l.panId ? ' · 网盘' : ''}</div><div style="font-size:11.5px;color:var(--text-muted)">${esc(l.qualityTier || '')}</div></div>
          ${l.id === line?.id ? `<span class="d-status-tag is-ok">当前</span>` : ''}
        </button>
      `).join('') : '';
    }
  } else if (d === 'tracks') {
    title = '音轨与字幕';
    const audios = ['国语 · Dolby Atmos', '原声 · AAC 5.1', '粤语 · Stereo'];
    const subs = ['简中 / 双语', '繁中字幕', 'English CC', '关闭'];
    content = `
      <div class="d-filter-label">音轨</div>
      ${audios.map((a) => `<button class="d-sheet-row" data-action="set-audio" data-val="${esc(a)}"><span>${esc(a)}</span>${p.audioTrack === a ? '<span class="d-status-tag is-ok">当前</span>' : ''}</button>`).join('')}
      <div class="d-filter-label" style="margin-top:12px">字幕</div>
      ${subs.map((s) => `<button class="d-sheet-row" data-action="set-sub" data-val="${esc(s)}"><span>${esc(s)}</span>${p.subtitleTrack === s ? '<span class="d-status-tag is-ok">当前</span>' : ''}</button>`).join('')}
    `;
  } else if (d === 'danmaku') {
    title = '弹幕设置';
    content = `
      <button class="d-sheet-row" data-action="player-toggle-danmaku"><span>弹幕显示</span><span class="d-switch ${p.danmakuOn ? 'is-on' : ''}"></span></button>
      <div class="d-filter-label" style="margin-top:10px">字号</div>
      <div style="display:flex;gap:6px;margin-bottom:12px">${[16, 19, 24].map((sz) => `<button class="d-btn is-sm ${p.danmakuFontSize === sz ? 'is-selected' : ''}" data-action="set-dm-opt" data-key="danmakuFontSize" data-val="${sz}">${sz}px</button>`).join('')}</div>
      <div class="d-filter-label">透明度</div>
      <div style="display:flex;gap:6px">${[0.55, 0.85, 1].map((op) => `<button class="d-btn is-sm ${p.danmakuOpacity === op ? 'is-selected' : ''}" data-action="set-dm-opt" data-key="danmakuOpacity" data-val="${op}">${Math.round(op * 100)}%</button>`).join('')}</div>
    `;
  } else if (d === 'aspect') {
    title = '画面比例';
    content = ['自适应', '16:9 铺满', '4:3 经典', '原始尺寸'].map((a) => `
      <button class="d-sheet-row" data-action="set-aspect" data-val="${a}"><span>${a}</span>${p.aspect === a ? '<span class="d-status-tag is-ok">当前</span>' : ''}</button>
    `).join('');
  } else if (d === 'live-lines') {
    const room = findLiveRoomById(ui.liveRoomId);
    title = '直播清晰度与节点';
    content = (room?.cdnLines || []).map((l) => `
      <button class="d-sheet-row" data-action="live-pick-line" data-line-id="${l.id}">
        <div><div style="font-size:13.5px;font-weight:650">${esc(l.name)}</div><div style="font-size:11.5px;color:var(--text-muted)">${esc(l.decodedRes || l.qualityTier)}</div></div>
        ${l.id === ui.liveLineId ? '<span class="d-status-tag is-ok">当前</span>' : ''}
      </button>
    `).join('');
  } else if (d === 'tv-channels') {
    const src = store.state.tvSources.find((s) => s.id === ui.tvPlayingSourceId) || store.state.tvSources[0];
    const all = src ? flattenSourceChannels(src) : [];
    title = `切换频道 · ${src?.name || ''}`;
    content = all.map((ch) => `
      <button class="d-ch-row ${ch.id === ui.tvChannelId ? 'is-active' : ''}" data-action="tv-select-channel" data-source-id="${src.id}" data-group-id="${ch.groupId}" data-channel-id="${ch.id}">
        <span class="d-ch-num tabular">${esc(ch.number)}</span>
        <div style="min-width:0;flex:1"><div style="font-size:13px;font-weight:650">${esc(ch.name)}</div><div style="font-size:11px;color:var(--text-muted)">${ch.epg?.current ? esc(ch.epg.current.title) : '暂无节目单'}</div></div>
      </button>
    `).join('');
  } else if (d === 'tv-lines') {
    const src = store.state.tvSources.find((s) => s.id === ui.tvPlayingSourceId) || store.state.tvSources[0];
    const ch = src ? flattenSourceChannels(src).find((c) => c.id === ui.tvChannelId) : null;
    title = `频道线路 · ${ch?.name || ''}`;
    content = (ch?.lines || []).map((l) => `
      <button class="d-sheet-row" data-action="tv-pick-line" data-line-id="${l.id}">
        <span>${esc(l.name)}</span>
        ${l.id === ui.tvLineId ? '<span class="d-status-tag is-ok">当前</span>' : ''}
      </button>
    `).join('');
  } else if (d === 'stats') {
    const st = p.stats;
    title = '实时播放技术指标';
    content = st ? `
      <div class="d-kv-grid" style="grid-template-columns:1fr">
        <div class="d-kv-item"><span>解码分辨率</span><span class="tabular">${esc(st.decodedRes || '采样中…')}</span></div>
        <div class="d-kv-item"><span>画质档位</span><span>${esc(st.qualityTier || '—')}</span></div>
        <div class="d-kv-item"><span>视频编码</span><span>${esc(st.codec || '—')}</span></div>
        <div class="d-kv-item"><span>硬解通道</span><span>${esc(st.hwDecode || 'D3D11')}</span></div>
        <div class="d-kv-item"><span>3s 滚动下载速度</span><span class="tabular">${esc(st.downloadSpeedLabel || '测速中…')}</span></div>
        <div class="d-kv-item"><span>流媒体码率</span><span class="tabular">${esc(st.bitrateLabel || '—')}</span></div>
      </div>
    ` : '<p style="color:var(--text-muted)">首帧解码后开始采集真实指标（绝不伪造 0 或写死 1080p）。</p>';
  }

  return `
    <aside class="d-full-drawer lg-slab">
      <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:14px">
        <strong style="font-size:15px">${esc(title)}</strong>
        <button class="d-icon-btn" style="width:30px;height:30px" data-action="close-full-drawer">${icon('close', 15)}</button>
      </div>
      ${content}
    </aside>
  `;
}

// ==================== 3. FLOATING CAST DOCK (BOTTOM-RIGHT) ====================
export function renderCastDockDesktop(app) {
  const s = app.store.state.cast.activeSession;
  if (!s) return '';
  return `
    <div class="d-cast-pill lg-slab">
      <div style="width:36px;height:36px;border-radius:12px;background:var(--accent-tint);color:var(--accent-fg);display:flex;align-items:center;justify-content:center;flex-shrink:0">${icon('cast', 18)}</div>
      <div style="min-width:0;flex:1">
        <div style="font-size:13px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">正在投屏至 ${esc(s.deviceName)}</div>
        <div style="font-size:11.5px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(s.title)}${s.epLabel ? ` · ${esc(s.epLabel)}` : ''}</div>
      </div>
      <button class="d-btn is-sm is-accent" data-action="open-modal" data-modal="cast-remote">遥控</button>
    </div>
  `;
}

// ==================== 4. DESKTOP MODALS ====================
export function renderDesktopModal(app) {
  const { store, player, ui } = app;
  const m = ui.modal;
  if (!m) return '';
  const p = player.state;
  let title = '';
  let body = '';

  if (m.type === 'vod-picker') {
    const entry = findSourceEntryById(m.entryId) || VOD_SOURCE_ENTRIES[0];
    const selLine = entry.lines.find((l) => l.id === m.lineId) || entry.lines[0];
    const needsSeasonAuth = Boolean(selLine?.wholeSeasonPlaceholder && store.state.panCreds[selLine.panId]?.status !== 'valid');
    const paged = paginateEpisodes(selLine.episodes || [], { chunkIdx: m.epChunkIdx ?? null, reverse: Boolean(m.epReverse), pageSize: 24 });
    title = `${entry.title} · ${entry.siteName}`;
    body = `
      <div style="display:flex;gap:6px;flex-wrap:wrap;margin-bottom:14px">
        ${entry.lines.map((l) => `<button class="d-btn is-sm ${l.id === selLine.id ? 'is-selected' : ''}" data-action="vp-pick-line" data-line-id="${l.id}">${esc(l.name)}${l.panId ? ' · 网盘' : ''}</button>`).join('')}
      </div>
      ${needsSeasonAuth ? `
        <div class="d-season-gate">
          <div style="font-size:13px;font-weight:700;color:var(--accent-fg)">整季共享包 · 授权前仅显示占位</div>
          <div style="font-size:12px;color:var(--text-secondary)">点击下方按钮完成阿里云盘扫码授权后，将在本窗原位展开全部选集。</div>
          <button class="d-btn is-sm is-accent" data-action="vp-play" data-entry-id="${entry.entryId}" data-line-id="${selLine.id}" data-ep="1">${icon('cloud', 14)} 扫码授权阿里云盘展开选集</button>
        </div>
      ` : `
        ${(paged.paged || paged.total > 4) ? `
          <div class="d-ep-range-bar">
            <div style="display:flex;gap:5px;flex-wrap:wrap">
              ${paged.paged ? paged.groups.map((g) => `<button class="d-btn is-sm ${g.idx === paged.activeChunk ? 'is-selected' : ''}" style="height:26px;padding:0 9px;font-size:11.5px" data-action="modal-ep-chunk" data-chunk-idx="${g.idx}">${g.label}</button>`).join('') : ''}
            </div>
            <button class="d-btn is-sm ${m.epReverse ? 'is-selected' : ''}" style="height:26px;padding:0 9px;font-size:11.5px" data-action="modal-ep-toggle-reverse">${m.epReverse ? '倒序 ↓' : '正序 ↑'}</button>
          </div>
        ` : ''}
        <div class="d-ep-grid">
          ${paged.items.map((ep) => `<button class="d-ep-btn" data-action="vp-play" data-entry-id="${entry.entryId}" data-line-id="${selLine.id}" data-ep="${ep.ep}">${esc(ep.label)}</button>`).join('')}
        </div>
      `}
    `;
  } else if (m.type === 'vod-lines') {
    const entry = ui.vodContext ? findSourceEntryById(ui.vodContext.entryId) : null;
    const line = entry?.lines.find((l) => l.id === ui.vodContext?.lineId) || entry?.lines[0];
    title = `切换点播线路 · ${entry?.siteName || ''}`;
    body = entry ? entry.lines.map((l) => `
      <button class="d-sheet-row" data-action="vod-switch-line" data-entry-id="${entry.entryId}" data-line-id="${l.id}">
        <div><div style="font-size:13.5px;font-weight:650">${esc(l.name)}${l.panId ? ' · 网盘' : ''}</div><div style="font-size:11.5px;color:var(--text-muted)">${esc(l.qualityTier || '')}${l.exactEpisodeMap === false ? ' · 需手动确认集数' : ''}</div></div>
        ${l.id === line?.id ? `<span class="d-status-tag is-ok">当前</span>` : ''}
      </button>
    `).join('') : '';
  } else if (m.type === 'still-preview') {
    const w = findWorkById(m.workId);
    const stills = w?.stills || [];
    const idx = Math.max(0, Math.min(stills.length - 1, Number(m.stillIdx) || 0));
    const st = stills[idx];
    if (!w || !st) return '';
    return `
      <div class="d-modal-card d-still-lightbox lg-slab">
        <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:12px">
          <div>
            <div style="font-size:11px;font-weight:700;color:var(--accent-fg)">${st.isTrailer ? '▶ 官方先导预告片帧' : '官方高清剧照'} · ${idx + 1} / ${stills.length}（键盘 ← / → 切换）</div>
            <h3 style="margin:2px 0 0;font-size:17px">${esc(w.title)} — ${esc(st.caption)}</h3>
          </div>
          <button class="d-icon-btn" style="width:30px;height:30px" data-action="close-modal" title="关闭 (Esc)">${icon('close', 15)}</button>
        </div>
        <div class="d-still-frame"><img src="${esc(st.img)}" alt="" /></div>
        <div style="display:flex;align-items:center;justify-content:space-between;gap:10px">
          <div style="display:flex;gap:8px">
            <button class="d-btn is-sm" data-action="still-step" data-delta="-1">${icon('prev', 13)} 上一张</button>
            <button class="d-btn is-sm" data-action="still-step" data-delta="1">下一张 ${icon('next', 13)}</button>
          </div>
          <button class="d-btn is-sm is-accent" data-action="still-go-search" data-query="${esc(w.title)}">${icon('search', 13)} 全站搜索正片片源</button>
        </div>
      </div>
    `;
  } else if (m.type === 'cast-picker') {
    const mode = m.castMode || 'vod';
    title = '投屏到局域网接收设备';
    body = `
      <p style="margin:0 0 12px;font-size:12.5px;color:var(--text-muted)">${mode === 'tv' ? '电视频道从当前直播时刻起播（直播平台房间不提供投屏）。' : '点播将携带当前播放进度投出，投出后可继续浏览桌面片库。'}</p>
      ${CAST_DEVICES.filter((d) => d.id !== 'dev-win').map((d) => `
        <button class="d-sheet-row" data-action="cast-start" data-device-id="${d.id}" data-cast-mode="${mode}">
          <div>
            <div style="font-size:13.5px;font-weight:650">${esc(d.name)}</div>
            <div style="font-size:11.5px;color:var(--text-muted)">${esc(d.kindLabel)} · ${esc(d.ip)}${!d.reportsProgress ? ' · 不回传进度' : ''}</div>
          </div>
          <span class="d-status-tag ${d.status === 'unreachable' ? 'is-err' : 'is-ok'}">${d.status === 'unreachable' ? '离线' : '投出'}</span>
        </button>
      `).join('')}
    `;
  } else if (m.type === 'cast-remote') {
    const s = store.state.cast.activeSession;
    if (!s) return '';
    title = `投屏遥控 · ${s.deviceName}`;
    body = `
      <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:12px">
        <span style="font-size:13px;color:var(--text-secondary)">${esc(s.title)}${s.epLabel ? ` · ${esc(s.epLabel)}` : ''}</span>
        <span class="d-status-tag ${s.status === 'failed' ? 'is-err' : s.status === 'no-progress' ? 'is-warn' : 'is-ok'}">${s.status === 'connecting' ? '连接中' : s.status === 'failed' ? '失败' : s.status === 'no-progress' ? '无进度回报' : s.isPlaying ? '播放中' : '已暂停'}</span>
      </div>
      ${s.status === 'failed'
        ? `<div style="padding:12px;border-radius:14px;background:var(--status-error-bg);color:var(--status-error-fg);font-size:13px;margin-bottom:12px">${esc(s.error)}</div>`
        : s.mode === 'tv'
          ? `
            <div style="display:grid;grid-template-columns:1fr 1fr 1fr;gap:8px;margin-bottom:14px">
              <button class="d-btn is-sm" data-action="cast-tv-step" data-delta="-1">远端上一台</button>
              <button class="d-btn is-sm" data-action="cast-tv-step" data-delta="1">远端下一台</button>
              <button class="d-btn is-sm" data-action="cast-vol" data-delta="10">音量+</button>
            </div>
          `
          : `
            <div style="display:flex;justify-content:space-between;font-size:12px;color:var(--text-muted);margin-bottom:8px" class="tabular">
              <span>${s.reportsProgress ? formatTime(s.positionSec || 0) : `上次确认 ${formatTime(s.lastConfirmedPosSec || 0)}`}</span>
              <span>${s.reportsProgress ? formatTime(s.durationSec || 2880) : '该接收端不回传实时进度，转回本机将使用最后确认进度'}</span>
            </div>
            <div style="display:grid;grid-template-columns:repeat(4,1fr);gap:8px;margin-bottom:14px">
              <button class="d-btn is-sm" data-action="cast-seek" data-delta="-15">-15s</button>
              <button class="d-btn is-sm is-accent" data-action="cast-toggle-play">${s.isPlaying ? '暂停' : '播放'}</button>
              <button class="d-btn is-sm" data-action="cast-seek" data-delta="15">+15s</button>
              <button class="d-btn is-sm" data-action="cast-vol" data-delta="10">音量+</button>
            </div>
          `}
      <div style="display:grid;grid-template-columns:1fr 1fr;gap:10px">
        <button class="d-btn is-primary" data-action="cast-return-local">转回本机续播</button>
        <button class="d-btn" data-action="cast-stop">结束远端播放</button>
      </div>
    `;
  } else if (m.type === 'pan-auth') {
    const pan = PAN_PROVIDERS.find((x) => x.id === m.panId) || PAN_PROVIDERS[0];
    const expired = Boolean(m.qrExpired);
    const seed = m.qrSeed || 1;
    title = `授权 ${pan.name}`;
    body = `
      <div class="d-qr-auth-grid">
        <div class="d-qr-stage-box">
          <div class="d-qr-frame">
            <div style="${expired ? 'opacity:0.20;filter:blur(2px)' : ''}">${renderDemoQrSvg(`desk-${pan.id}-${seed}`, { size: 164, badge: pan.name.slice(0, 2), accent: '#E5A93C' })}</div>
            ${expired ? `
              <div class="d-qr-expired-mask">
                <span>二维码已过期</span>
                <button class="d-btn is-sm is-accent" data-action="pan-auth-refresh">点击刷新</button>
              </div>
            ` : ''}
          </div>
          <span class="d-status-tag ${expired ? 'is-warn' : 'is-ok'}">${expired ? '已过期 · 请刷新' : '扫码有效 · 01:58'}</span>
        </div>

        <div style="min-width:0;display:flex;flex-direction:column;gap:10px">
          <div style="font-size:13px;font-weight:650;color:var(--text-primary)">支持方式：${esc((pan.methodLabels || []).join(' / '))}</div>
          <p style="margin:0;font-size:12.5px;line-height:1.6;color:var(--text-secondary)">${esc(pan.evidenceNote || '凭据仅保存在本机 Windows 安全仓，取消授权将原样保留当前选集与进度。')}</p>
          ${pan.manualFieldLabel ? `
            <div>
              <div class="d-filter-label" style="margin-bottom:5px">或手动凭证登录</div>
              <input class="d-input" style="width:100%" type="text" placeholder="手填 ${esc(pan.manualFieldLabel)}（演示可留空）" />
            </div>
          ` : ''}
          ${m.notice ? `<div style="padding:8px 11px;border-radius:11px;background:var(--status-warning-bg);color:var(--status-warning-fg);font-size:12px">${esc(m.notice)}</div>` : ''}
          <div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:2px">
            ${!expired ? `
              <button class="d-btn is-sm is-accent" data-action="pan-auth-confirm" data-pan-id="${pan.id}">模拟扫码 / App 授权成功</button>
              <button class="d-btn is-sm" data-action="pan-auth-expire" data-pan-id="${pan.id}">模拟二维码过期</button>
            ` : `
              <button class="d-btn is-sm is-accent" data-action="pan-auth-refresh">刷新二维码</button>
            `}
            <button class="d-btn is-sm" data-action="pan-auth-neterr">网络超时</button>
          </div>
        </div>
      </div>
    `;
  } else if (m.type === 'bgm-config') {
    title = 'Bangumi 番剧资料加速地址';
    body = `
      <form data-form-action="save-bgm" style="display:flex;flex-direction:column;gap:10px">
        <input class="d-input" name="accelBase" value="${esc(store.state.bangumi.accelBase)}" placeholder="https://api.bgm.tv/v0" />
        <button type="submit" class="d-btn is-accent">保存加速地址</button>
      </form>
    `;
  } else if (m.type === 'confirm-clear-history') {
    title = '确认清空全部播放历史？';
    body = `
      <p style="margin:0 0 16px;font-size:13px;color:var(--text-secondary)">仅清空各站点的观看进度记录，您的「作品收藏」与「片源收藏」将完全保留。</p>
      <div style="display:grid;grid-template-columns:1fr 1fr;gap:10px">
        <button class="d-btn" data-action="close-modal">取消</button>
        <button class="d-btn is-accent" data-action="confirm-clear-history">确认清空历史</button>
      </div>
    `;
  } else if (m.type === 'tmdb-config') {
    title = 'TMDB API 与图片加速地址';
    body = `
      <form data-form-action="save-tmdb" style="display:flex;flex-direction:column;gap:10px">
        <input class="d-input" name="apiKey" value="${esc(store.state.tmdb.apiKey)}" placeholder="TMDB API Key" />
        <input class="d-input" name="apiBase" value="${esc(store.state.tmdb.apiBase)}" placeholder="API Base URL" />
        <input class="d-input" name="imageBase" value="${esc(store.state.tmdb.imageBase)}" placeholder="Image Base URL" />
        <button type="submit" class="d-btn is-accent">保存配置</button>
      </form>
    `;
  } else if (m.type === 'pack-config') {
    title = '单活动点播源包';
    body = `
      <form data-form-action="save-pack" style="display:flex;flex-direction:column;gap:10px">
        <input class="d-input" name="url" value="${esc(store.state.sourcePack?.url || 'https://demo.irisoptic.local/source-pack/v1/manifest.json')}" />
        <button type="submit" class="d-btn is-accent">安装 / 替换活动源包</button>
      </form>
    `;
  } else if (m.type === 'tv-sources') {
    title = '管理电视订阅源';
    body = `
      ${store.state.tvSources.map((s) => `
        <div class="d-sheet-row" style="cursor:default">
          <div style="min-width:0;flex:1">
            <div style="font-size:13.5px;font-weight:650">${esc(s.name)}</div>
            <div style="font-size:11.5px;color:${s.refreshing ? 'var(--accent-fg)' : 'var(--text-muted)'}">${s.refreshing ? '正在拉取最新频道目录…' : s.refreshError ? esc(s.refreshError) : `${esc(s.url)} · ${esc(s.lastRefreshed || '刚刚')}`}</div>
          </div>
          <div style="display:flex;gap:6px;flex-shrink:0">
            <button class="d-btn is-sm" data-action="tv-refresh-source" data-source-id="${s.id}">${s.refreshing ? '刷新中…' : '手动刷新'}</button>
            <button class="d-btn is-sm" data-action="tv-sim-fail" data-source-id="${s.id}">模拟坏源</button>
          </div>
        </div>
      `).join('')}
      <form data-form-action="add-tv-source" style="display:flex;flex-direction:column;gap:8px;margin-top:12px">
        <input class="d-input" name="name" placeholder="订阅源名称（可留空使用默认名）" />
        <input class="d-input" name="url" value="https://demo.irisoptic.local/iptv/extra.m3u" placeholder="M3U 或 TVBox lives.txt 地址（HTTP/HTTPS）" />
        <button type="submit" class="d-btn is-accent">添加订阅源</button>
      </form>
    `;
  } else if (m.type === 'local-file') {
    title = '打开本地视频演示';
    const demos = [
      { title: '潮汐之镜_4K_HDR10_Remux.mkv', res: '3840×2160', dur: 3120 },
      { title: 'Tokyo_Jazz_Vinyl_Session_60fps.mp4', res: '1920×1080', dur: 2450 },
    ];
    body = demos.map((f) => `
      <button class="d-sheet-row" data-action="play-local-file" data-title="${esc(f.title)}" data-res="${f.res}" data-dur="${f.dur}">
        <div><div style="font-size:13.5px;font-weight:650">${esc(f.title)}</div><div style="font-size:11.5px;color:var(--text-muted)">本地直读 · ${f.res}</div></div>
        <span class="d-status-tag is-ok">播放</span>
      </button>
    `).join('');
  } else if (m.type === 'deferred-live') {
    title = '暂缓接入直播平台说明';
    body = DEFERRED_LIVE_PLATFORMS.map((d) => `
      <div class="d-sheet-row" style="cursor:default">
        <div><div style="font-size:13.5px;font-weight:650">${esc(d.name)}</div><div style="font-size:12px;color:var(--text-muted)">${esc(d.reason)}</div></div>
      </div>
    `).join('');
  } else if (m.type === 'shortcuts') {
    title = 'Windows 桌面键盘快捷键';
    const rows = [
      ['Ctrl + K / /', '聚焦顶部全局搜索框（输入时不触发播放热键）'],
      ['Space', '播放 / 暂停（仅播放视图生效）'],
      ['← / →', '点播后退 / 前进 10 秒'],
      ['↑ / ↓ / M', '调节音量 / 一键静音'],
      ['F / 双击画面', '切换窗口影院 ↔ 真实全屏播放'],
      ['0 – 9', '电视页面数字键快速直选频道'],
      ['Escape', '严格逐层退回：失焦输入 → 关浮层/抽屉 → 退全屏 → 返回上一页并恢复滚动位置'],
    ];
    body = rows.map(([k, desc]) => `
      <div class="d-sheet-row" style="cursor:default">
        <span style="font-size:13px;color:var(--text-secondary)">${desc}</span>
        <span class="d-kbd">${k}</span>
      </div>
    `).join('');
  } else if (m.type === 'tracks' || m.type === 'danmaku' || m.type === 'aspect' || m.type === 'stats' || m.type === 'live-lines' || m.type === 'tv-lines') {
    // Reuse drawer views cleanly inside modal when triggered in windowed mode
    const fakeApp = { ...app, ui: { ...ui, fullDrawer: m.type } };
    return renderFullscreenDrawer(fakeApp).replace('class="d-full-drawer lg-slab"', 'class="d-modal-card lg-slab"').replace('data-action="close-full-drawer"', 'data-action="close-modal"');
  } else if (m.type === 'ambiguous-ep') {
    const entry = findSourceEntryById(m.entryId);
    const line = entry?.lines.find((l) => l.id === m.lineId);
    title = `请确认新线路剧集 · ${line?.name || ''}`;
    body = `
      <p style="margin:0 0 12px;font-size:13px;color:var(--text-secondary)">目标线路分集编排与当前线路不一致，为避免错集，请选择对应集数起播：</p>
      <div class="d-ep-grid">
        ${(line?.episodes || []).map((ep) => `<button class="d-ep-btn" data-action="vp-play" data-entry-id="${entry.entryId}" data-line-id="${line.id}" data-ep="${ep.ep}">${esc(ep.label)}</button>`).join('')}
      </div>
    `;
  }

  return `
    <div class="d-modal-card lg-slab">
      <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:14px">
        <h3 style="margin:0;font-size:17px">${esc(title)}</h3>
        <button class="d-icon-btn" style="width:30px;height:30px" data-action="close-modal" title="关闭 (Esc)">${icon('close', 15)}</button>
      </div>
      ${body}
    </div>
  `;
}
