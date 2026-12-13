/**
 * Irisoptic Windows Desktop — Genuine Native Mouse & Keyboard Workbench Views
 * Designed EXCLUSIVELY for 1440px+ desktop monitors + mouse hover + right-click + wheel + keyboard:
 *  - 追剧: Asymmetric Top Deck (Spotlight + Docked Resume Queue) + macOS Segmented Filter + Grid/Table Toggle + Right-Click Menu
 *  - 追番: 2-Pane Split Broadcast Workbench + Live Hover/Click Bangumi Inspector w/ 10-Star Rating Histogram
 *  - 直播: 2-Pane Live Directory Workbench (Left Sticky Platform/Sub-Cat Tree | Right Dense 16:9 Grid, ZERO chatbox on Home!)
 *  - 独立直播间: 2-Pane Live Theater w/ Collapsible Interactive Chat (ONLY entered when clicking a room!)
 *  - 电视: 3-Pane IPTV Pro Workbench w/ Live Inline Channel Filter & Mouse Volume Slider
 *  - 搜源: 2-Pane Multi-Site Comparison Workbench w/ Inline Line & Episode Drawer
 *  - 设置: Authentic macOS 27 System Settings (Brand Card, Mini Window Theme Previews, Flush Inset Hairline Rows, Inline Forms)
 */

import {
  DRAMA_ITEMS,
  ANIME_ITEMS,
  PEOPLE,
  ANIME_WEEKDAYS,
  TODAY_WEEKDAY,
  TMDB_DISCOVER_FILTERS,
  ANIME_DISCOVER_FILTERS,
  findWorkById,
} from '../../shared/data/catalog.js';
import {
  LIVE_PLATFORMS,
  DEFERRED_LIVE_PLATFORMS,
  LIVE_ROOMS,
  findLiveRoomById,
  flattenSourceChannels,
} from '../../shared/data/live_tv.js';
import { findSourceEntryById, paginateEpisodes } from '../../shared/data/sources.js';
import { PAN_PROVIDERS } from '../../shared/data/pan_cast.js';
import { icon, brandIconSrc, formatTime } from '../../shared/core/icons.js';

export function esc(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

export function formatTelemetry(pState) {
  if (!pState || !pState.active) return '';
  if (pState.phase === 'resolving') return '正在解析地址…';
  if (pState.phase === 'connecting') return '等待首帧…';
  if (pState.phase === 'buffering') return `缓冲中 ${(pState.bufferSec || 0).toFixed(1)}s`;
  if (pState.phase === 'gesture_required') return '需点击画面起播';
  if (pState.phase === 'error') return '播放异常';
  const st = pState.stats;
  if (!st) return '采样中…';
  const parts = [];
  if (st.decodedRes) parts.push(st.decodedRes);
  else if (st.qualityTier) parts.push(st.qualityTier);
  if (st.lineName) parts.push(st.lineName);
  if (st.downloadSpeedLabel) parts.push(st.downloadSpeedLabel);
  return parts.join(' · ');
}

const PLAT_COLORS = {
  bilibili: { color: '#FB7299', mark: 'B' },
  douyu: { color: '#FF7849', mark: '斗' },
  huya: { color: '#F5A623', mark: '虎' },
  twitch: { color: '#A970FF', mark: 'Tw' },
  kick: { color: '#22C55E', mark: 'K' },
  twitcasting: { color: '#38BDF8', mark: 'TC' },
};

function renderPosterCard(item, store) {
  const isFav = store.isWorkFavorite(item.id);
  const subLabels = (item.genreLabels || item.tags || []).slice(0, 2).join(' / ');
  return `
    <div class="d-poster-card" data-ctx-type="work" data-ctx-id="${item.id}" data-ctx-title="${esc(item.title)}">
      <div class="d-poster-art" role="button" tabindex="0" data-action="open-work" data-work-id="${item.id}">
        ${item.poster
          ? `<img src="${esc(item.poster)}" alt="" loading="lazy" />`
          : `<div class="d-poster-placeholder">${icon('drama', 24)}<div style="font-size:12.5px;font-weight:650;line-height:1.45">${esc(item.title)}</div><div style="font-size:10.5px;opacity:0.62">暂无海报资料</div></div>`}
        ${item.rating != null ? `<span class="d-badge-tr tabular">★ ${item.rating.toFixed(1)}</span>` : ''}
        <div class="d-hover-bar">
          <button class="d-hover-pill" data-action="search-for-work" data-query="${esc(item.title)}" title="携名全站搜源">${icon('search', 12)} 搜源</button>
          <button class="d-hover-pill is-icon ${isFav ? 'is-fav' : ''}" data-action="toggle-work-fav" data-work-id="${item.id}" title="${isFav ? '取消收藏' : '收藏作品'}">${icon(isFav ? 'heartFilled' : 'heart', 13)}</button>
        </div>
      </div>
      <div class="d-card-title" data-action="open-work" data-work-id="${item.id}" style="cursor:pointer">${esc(item.title)}</div>
      <div class="d-card-sub">${esc(item.year || '')}${subLabels ? ` · ${esc(subLabels)}` : ''}</div>
    </div>
  `;
}

// ==================== 1. 追剧 L1 (EDITORIAL SPOTLIGHT + DOCKED RESUME + RANKED TOP LISTS + WIDESCREEN CURATION) ====================
export function renderDramaDesktop(app) {
  const { store, ui } = app;
  if (!store.state.tmdb.apiKey) {
    return `
      <div class="d-panel lg-slab" style="max-width:640px;margin:28px auto;padding:28px">
        <h2 style="margin:0 0 8px;font-size:22px">配置 TMDB 资料源</h2>
        <p style="margin:0 0 18px;font-size:14px;line-height:1.65;color:var(--text-secondary)">
          追剧片库基于自备 TMDB API Key 加载（API 与图片加速地址可独立配置）。未配置时仍可直接前往追番、直播、电视或全站搜源。
        </p>
        <div style="display:flex;gap:10px;flex-wrap:wrap">
          <button class="d-btn is-accent" data-action="save-tmdb-demo">一键载入演示 Key</button>
          <button class="d-btn" data-action="open-route" data-route="settings">前往设置配置</button>
        </div>
      </div>
    `;
  }

  const heroPool = DRAMA_ITEMS.slice(0, 4);
  const heroIdx = (ui.dramaHeroIdx || 0) % heroPool.length;
  const hero = heroPool[heroIdx];
  const history = store.getContinueWatching('drama');
  const latestRec = history.find((h) => h.workId === hero.id);
  const topTrending = [...DRAMA_ITEMS].sort((a, b) => (b.popularity || 0) - (a.popularity || 0)).slice(0, 4);
  const wideShowcase = DRAMA_ITEMS.filter((w) => ['tmdb-beacon', 'tmdb-glacier', 'tmdb-silent-train', 'tmdb-sunlit'].includes(w.id));
  const curatedArchive = [...DRAMA_ITEMS].sort((a, b) => (b.rating || 0) - (a.rating || 0));

  return `
    <!-- Asymmetric Desktop Command Deck: Compact Spotlight + Right Docked Continue-Watching Queue -->
    <div class="d-drama-deck">
      <div class="d-hero">
        <img class="d-hero-img" src="${esc(hero.backdrop)}" alt="" />
        <div class="d-hero-scrim"></div>
        <div class="d-hero-content" style="padding:22px 26px">
          <div class="d-hero-kicker">${esc(hero.originalTitle || 'FEATURED')}</div>
          <h2 class="d-hero-title" style="font-size:28px;margin:4px 0 6px">${esc(hero.title)}</h2>
          <div class="d-hero-meta tabular">★ ${hero.rating.toFixed(1)} · ${hero.year} · ${esc((hero.genreLabels || []).join(' / '))} · ${esc(hero.statusLabel || '')}</div>
          <p class="d-hero-desc" style="margin-bottom:14px">${esc(hero.synopsis)}</p>
          <div class="d-hero-actions">
            ${latestRec
              ? `<button class="d-btn is-sm is-primary" data-action="resume-history" data-history-key="${esc(latestRec.key)}">${icon('play', 14)} 继续观看 · ${esc(latestRec.epLabel)}</button>`
              : `<button class="d-btn is-sm is-primary" data-action="search-for-work" data-query="${esc(hero.title)}">${icon('search', 14)} 全站搜源</button>`}
            <button class="d-btn is-sm" style="background:rgba(255,255,255,0.20);color:#FFFFFF;border-color:rgba(255,255,255,0.24)" data-action="open-work" data-work-id="${hero.id}">作品档案</button>
            <button class="d-btn is-sm" style="background:rgba(255,255,255,0.14);color:#FFFFFF;border-color:rgba(255,255,255,0.20)" data-action="open-route" data-route="discover">${icon('filter', 13)} 多维筛选</button>
          </div>
        </div>
        <div class="d-hero-switcher" style="right:18px;bottom:18px">
          ${heroPool.map((it, idx) => `
            <button class="d-hero-thumb ${idx === heroIdx ? 'is-active' : ''}" style="width:54px" data-action="drama-hero-pick" data-idx="${idx}" title="${esc(it.title)}">
              <img src="${esc(it.backdrop)}" alt="" />
            </button>
          `).join('')}
        </div>
      </div>

      <aside class="d-resume-dock lg-slab d-glint">
        <div style="display:flex;align-items:center;justify-content:space-between">
          <strong style="font-size:13.5px;display:flex;align-items:center;gap:7px"><i class="d-pip" style="height:13px"></i>继续观看队列</strong>
          <button class="d-sec-link" data-action="open-route" data-route="library">全部历史 ${icon('chevronRight', 13)}</button>
        </div>
        <div class="d-resume-list">
          ${history.length
            ? history.map((h) => {
                const pct = h.durationSec > 0 ? Math.min(100, Math.round((h.positionSec / h.durationSec) * 100)) : 20;
                return `
                  <button class="d-resume-row" data-action="resume-history" data-history-key="${esc(h.key)}" data-ctx-type="history" data-ctx-id="${esc(h.key)}" data-ctx-title="${esc(h.title)}">
                    <div class="d-resume-thumb">
                      ${h.cover
                        ? `<img src="${esc(h.cover)}" alt="" />`
                        : `<div style="width:100%;height:100%;background:linear-gradient(135deg,#27221E,#111216);display:flex;align-items:center;justify-content:center;font-size:10px;font-weight:700;color:#FFF">${esc(h.title.slice(0, 4))}</div>`}
                      <div class="d-prog-track" style="bottom:4px;left:4px;right:4px"><div class="d-prog-fill" style="width:${pct}%"></div></div>
                    </div>
                    <div style="min-width:0;flex:1">
                      <div style="font-size:13px;font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(h.title)}</div>
                      <div style="margin-top:2px;font-size:11.5px;color:var(--accent-fg);font-weight:600" class="tabular">${esc(h.epLabel)} · ${formatTime(h.positionSec)}</div>
                      <div style="font-size:11px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(h.siteName)}</div>
                    </div>
                  </button>
                `;
              }).join('')
            : `<div style="padding:24px 10px;text-align:center;font-size:12.5px;color:var(--text-muted)">暂无续播记录，右键任意海报可直接全站搜源。</div>`}
        </div>
        <div class="d-resume-foot">
          <button class="d-btn is-sm" style="flex:1" data-action="open-modal" data-modal="local-file">${icon('folder', 13)} 本地原盘直读</button>
          <button class="d-btn is-sm" style="flex:1" data-action="open-route" data-route="library">${icon('bookmark', 13)} 收藏夹速开</button>
        </div>
      </aside>
    </div>

    <!-- Section 1: 本周全网热播 TOP 榜 (Curated Desktop Magazine Rankings) -->
    <div class="d-sec-head" style="margin-top:6px">
      <h3 class="d-sec-title"><i class="d-pip"></i>本周热播 TOP 榜</h3>
      <div style="display:flex;align-items:center;gap:8px">
        <button class="d-btn is-sm" data-action="open-discover-preset" data-media="tv">剧集片库</button>
        <button class="d-btn is-sm" data-action="open-discover-preset" data-media="movie">电影片库</button>
        <button class="d-btn is-sm" data-action="open-discover-preset" data-media="tv" data-genre="documentary">纪录片</button>
        <button class="d-btn is-sm is-accent" data-action="open-route" data-route="discover">${icon('filter', 13)} 独立多维筛选页</button>
      </div>
    </div>
    <div class="d-rank-strip">
      ${topTrending.map((d, idx) => {
        const topCls = idx === 0 ? 'is-top1' : idx === 1 ? 'is-top2' : idx === 2 ? 'is-top3' : '';
        return `
          <div class="d-rank-card lg-slab d-glint ${topCls}" role="button" tabindex="0" data-action="open-work" data-work-id="${d.id}" data-ctx-type="work" data-ctx-id="${d.id}" data-ctx-title="${esc(d.title)}">
            <span class="d-rank-num tabular">${String(idx + 1).padStart(2, '0')}</span>
            <div class="d-rank-thumb">
              ${d.poster ? `<img src="${esc(d.poster)}" alt="" loading="lazy" />` : `<div class="d-poster-placeholder" style="padding:4px;font-size:10px">无图</div>`}
            </div>
            <div style="min-width:0;flex:1">
              <div style="font-size:14px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(d.title)}</div>
              <div style="margin-top:3px;font-size:12px;color:var(--accent-fg);font-weight:650" class="tabular">${d.rating != null ? `★ ${d.rating.toFixed(1)}` : '—'} · ${esc(d.category)}</div>
              <div style="margin-top:3px;font-size:11px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc((d.genreLabels || []).slice(0, 2).join(' / '))} · ${esc(d.year)}</div>
              <div style="margin-top:7px;display:flex;gap:5px">
                <button class="d-btn is-sm is-accent" style="height:24px;padding:0 9px;font-size:11px" data-action="search-for-work" data-query="${esc(d.title)}">搜源</button>
                <button class="d-btn is-sm" style="height:24px;padding:0 8px;font-size:11px" data-action="open-work" data-work-id="${d.id}">档案</button>
              </div>
            </div>
          </div>
        `;
      }).join('')}
    </div>

    <!-- Section 2: 正在热播与院线新片 (16:9 Widescreen Editorial Cinema Stills) -->
    <div class="d-sec-head">
      <h3 class="d-sec-title"><i class="d-pip"></i>正在热播与院线精选</h3>
      <span style="font-size:12px;color:var(--text-muted)">TMDB On The Air · Now Playing（右键卡片可快捷搜源或收藏）</span>
    </div>
    <div class="d-wide-grid is-cols-4">
      ${wideShowcase.map((w) => `
        <button class="d-wide-card" data-action="open-work" data-work-id="${w.id}" data-ctx-type="work" data-ctx-id="${w.id}" data-ctx-title="${esc(w.title)}">
          <div class="d-wide-art d-glint">
            <img src="${esc(w.backdrop || w.poster)}" alt="" loading="lazy" />
            <span class="d-badge-tl">${esc(w.category)} · ${esc(w.statusLabel || '')}</span>
            ${w.rating != null ? `<span class="d-badge-tr tabular">★ ${w.rating.toFixed(1)}</span>` : ''}
          </div>
          <div class="d-card-title">${esc(w.title)}</div>
          <div class="d-card-sub">${esc(w.tagline || (w.genreLabels || []).join(' / '))}</div>
        </button>
      `).join('')}
    </div>

    <!-- Section 3: 高分口碑与专题推荐 -->
    <div class="d-sec-head">
      <h3 class="d-sec-title"><i class="d-pip"></i>口碑高分推荐</h3>
      <button class="d-sec-link" data-action="open-route" data-route="discover">按地区 / 年份 / 题材进入独立筛选页 ${icon('chevronRight', 13)}</button>
    </div>
    <div class="d-poster-grid">${curatedArchive.map((d) => renderPosterCard(d, store)).join('')}</div>
  `;
}

// ==================== 1b. 独立二级页：TMDB 多维筛选工作台 (GRID / COMPACT METADATA TABLE + ACTIVE CHIPS!) ====================
export function renderDiscoverDesktop(app) {
  const { ui, store } = app;
  const d = ui.discover;
  const spec = d.mediaType === 'movie' ? TMDB_DISCOVER_FILTERS.movie : TMDB_DISCOVER_FILTERS.tv;
  const viewMode = ui.discoverViewMode || 'grid';

  const filtered = DRAMA_ITEMS.filter((it) => {
    if (d.mediaType === 'movie' && it.mediaType !== 'movie') return false;
    if (d.mediaType === 'tv' && it.mediaType !== 'tv') return false;
    if (d.genre !== 'all' && !(it.genres || []).includes(d.genre)) return false;
    if (d.originRegion !== 'all' && it.originRegion !== d.originRegion) return false;
    if (d.year !== '全部年份' && String(it.year) !== String(d.year)) return false;
    return true;
  }).sort((a, b) => (d.sort === 'vote_average.desc' ? (b.rating || 0) - (a.rating || 0) : d.sort?.includes('date') ? Number(b.year || 0) - Number(a.year || 0) : (b.popularity || 0) - (a.popularity || 0)));

  const chips = [];
  if (d.genre !== 'all') chips.push({ field: 'genre', reset: 'all', label: `类型：${spec.genres.find((g) => g.id === d.genre)?.label || d.genre}` });
  if (d.originRegion !== 'all') chips.push({ field: 'originRegion', reset: 'all', label: `地区：${spec.originRegions.find((r) => r.id === d.originRegion)?.label || d.originRegion}` });
  if (d.year !== '全部年份') chips.push({ field: 'year', reset: '全部年份', label: `年份：${d.year}` });

  return `
    <div class="d-discover-layout">
      <aside class="d-filter-sidebar lg-slab">
        <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:14px">
          <strong style="font-size:14px">TMDB 多维筛选</strong>
          <button class="d-sec-link" data-action="disc-reset">重置全部</button>
        </div>

        <div class="d-filter-group">
          <div class="d-filter-label">内容形态</div>
          <div class="d-chip-wrap">
            <button class="d-btn is-sm ${d.mediaType === 'tv' ? 'is-selected' : ''}" data-action="disc-set" data-field="mediaType" data-val="tv">剧集 / 纪录 / 综艺</button>
            <button class="d-btn is-sm ${d.mediaType === 'movie' ? 'is-selected' : ''}" data-action="disc-set" data-field="mediaType" data-val="movie">电影</button>
          </div>
        </div>

        <div class="d-filter-group">
          <div class="d-filter-label">题材类型</div>
          <div class="d-chip-wrap">
            ${spec.genres.map((g) => `<button class="d-btn is-sm ${d.genre === g.id ? 'is-selected' : ''}" data-action="disc-set" data-field="genre" data-val="${g.id}">${esc(g.label)}</button>`).join('')}
          </div>
        </div>

        <div class="d-filter-group">
          <div class="d-filter-label">出品地区（独立于默认地区 ${esc(store.state.tmdb.defaultRegion)}）</div>
          <div class="d-chip-wrap">
            ${spec.originRegions.map((r) => `<button class="d-btn is-sm ${d.originRegion === r.id ? 'is-selected' : ''}" data-action="disc-set" data-field="originRegion" data-val="${r.id}">${esc(r.label)}</button>`).join('')}
          </div>
        </div>

        <div class="d-filter-group">
          <div class="d-filter-label">发行年份</div>
          <div class="d-chip-wrap">
            ${spec.years.map((y) => `<button class="d-btn is-sm ${d.year === y ? 'is-selected' : ''}" data-action="disc-set" data-field="year" data-val="${y}">${esc(y)}</button>`).join('')}
          </div>
        </div>

        <div class="d-filter-group" style="margin-bottom:0">
          <div class="d-filter-label">排序方式</div>
          <div class="d-chip-wrap">
            ${spec.sorts.map((s) => `<button class="d-btn is-sm ${d.sort === s.id ? 'is-selected' : ''}" data-action="disc-set" data-field="sort" data-val="${s.id}">${esc(s.label)}</button>`).join('')}
          </div>
        </div>
      </aside>

      <div class="d-pane-enter" style="min-width:0">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;margin-bottom:14px">
          <div style="display:flex;align-items:center;gap:10px;flex-wrap:wrap">
            <h3 class="d-sec-title"><i class="d-pip"></i>筛选结果（${filtered.length} 部）</h3>
            <div class="d-active-chips">
              ${chips.map((c) => `<button class="d-filter-chip" data-action="disc-set" data-field="${c.field}" data-val="${c.reset}">${esc(c.label)} ×</button>`).join('')}
            </div>
          </div>
          <div class="d-seg">
            <button class="d-seg-btn ${viewMode === 'grid' ? 'is-active' : ''}" data-action="disc-view-mode" data-mode="grid">海报墙</button>
            <button class="d-seg-btn ${viewMode === 'table' ? 'is-active' : ''}" data-action="disc-view-mode" data-mode="table">紧凑列表</button>
          </div>
        </div>

        ${filtered.length
          ? viewMode === 'grid'
            ? `<div class="d-poster-grid">${filtered.map((item) => renderPosterCard(item, store)).join('')}</div>`
            : `
              <div class="d-table-wrap lg-slab">
                <div class="d-table-head">
                  <span>封面</span><span>片名</span><span>类型</span><span>年份</span><span>评分</span><span>发行状态</span><span style="text-align:right">快捷操作</span>
                </div>
                ${filtered.map((it) => {
                  const isFav = store.isWorkFavorite(it.id);
                  return `
                    <div class="d-table-row" data-action="open-work" data-work-id="${it.id}" data-ctx-type="work" data-ctx-id="${it.id}" data-ctx-title="${esc(it.title)}">
                      ${it.poster
                        ? `<img src="${esc(it.poster)}" alt="" style="width:34px;height:48px;border-radius:6px;object-fit:cover" />`
                        : `<div style="width:34px;height:48px;border-radius:6px;background:var(--accent-tint);color:var(--accent-fg);display:flex;align-items:center;justify-content:center;font-size:10px;font-weight:700">无图</div>`}
                      <div style="min-width:0">
                        <div style="font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(it.title)}</div>
                        <div style="font-size:11.5px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(it.originalTitle || '')}</div>
                      </div>
                      <span style="font-size:12px;color:var(--text-secondary)">${esc((it.genreLabels || []).slice(0, 2).join(' / '))}</span>
                      <span class="tabular" style="font-size:12px;color:var(--text-muted)">${esc(it.year || '—')}</span>
                      <span class="tabular" style="font-weight:700;color:var(--accent-fg)">${it.rating != null ? `★ ${it.rating.toFixed(1)}` : '—'}</span>
                      <span style="font-size:12px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(it.statusLabel || '')}</span>
                      <div style="display:flex;gap:6px;justify-content:flex-end">
                        <button class="d-btn is-sm is-accent" data-action="search-for-work" data-query="${esc(it.title)}">搜源</button>
                        <button class="d-icon-btn" style="width:30px;height:30px" data-action="toggle-work-fav" data-work-id="${it.id}" title="收藏">${icon(isFav ? 'heartFilled' : 'heart', 13)}</button>
                      </div>
                    </div>
                  `;
                }).join('')}
              </div>
            `
          : `<div class="d-panel lg-slab" style="padding:36px;text-align:center;color:var(--text-secondary)">当前筛选条件下暂无作品，点击左侧「重置全部」查看全部片库。</div>`}
      </div>
    </div>
  `;
}

// ==================== 2. 追番 L1 (FLAGSHIP 7-DAY VISUAL CALENDAR MATRIX + LIVE HORIZONTAL INSPECTOR + BANGUMI TOP RANKINGS!) ====================
export function renderAnimeDesktop(app) {
  const { ui, store } = app;
  const calMode = ui.animeBoardMode || 'week';
  const activeDay = ui.animeWeekday || TODAY_WEEKDAY;
  const weekOrder = ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'];
  const dayDates = { mon: '11/30', tue: '12/01', wed: '12/02', thu: '12/03', fri: '12/04', sat: '12/05', sun: '12/06' };
  const dayItems = ANIME_ITEMS.filter((a) => a.weekday === activeDay).sort((a, b) => (a.airTime || '').localeCompare(b.airTime || ''));
  const insp = ANIME_ITEMS.find((a) => a.id === ui.animeInspectorId) || dayItems[0] || ANIME_ITEMS[0];
  const isFav = store.isWorkFavorite(insp.id);
  const topRanked = [...ANIME_ITEMS].filter((a) => a.rating != null).sort((a, b) => (a.rank || 999) - (b.rank || 999));
  const animeHist = store.getContinueWatching('anime');

  // Authentic 10-star Bangumi rating histogram
  const counts = insp.ratingCounts || {};
  const maxC = Math.max(1, ...Object.values(counts));
  const histBars = Array.from({ length: 10 }, (_, idx) => {
    const star = 10 - idx;
    const val = counts[star] || 0;
    const hPct = Math.round((val / maxC) * 100);
    return `<div class="d-hist-col" title="${star} 星：${val} 人"><div class="d-hist-fill" style="height:${Math.max(8, hPct)}%"></div><span class="d-hist-lbl tabular">${star}</span></div>`;
  }).join('');

  return `
    <!-- Top Calendar Mode Bar + Dedicated Anime Discover Entry -->
    <div style="display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;margin-bottom:14px">
      <div style="display:flex;align-items:center;gap:12px;flex-wrap:wrap">
        <div class="d-seg">
          <button class="d-seg-btn ${calMode === 'week' ? 'is-active' : ''}" data-action="anime-board-mode" data-mode="week">7日全景放送日历</button>
          <button class="d-seg-btn ${calMode === 'day' ? 'is-active' : ''}" data-action="anime-board-mode" data-mode="day">按日时刻表</button>
        </div>
        <span style="font-size:12px;color:var(--text-muted)">点击日历中任意番剧，在下方实时展开 Bangumi 评分分布与简介</span>
      </div>
      <button class="d-btn is-sm is-accent" data-action="open-route" data-route="anime-discover">${icon('filter', 13)} 独立番剧筛选页</button>
    </div>

    ${calMode === 'week'
      ? `
        <!-- Zero-Void Swiss 7-Day Desktop Broadcast Desk: Left Today Timeline + Right 6-Day Strip + Docked Live Inspector! -->
        <div class="d-cal-desk">
          <aside class="d-cal-today-col lg-slab">
            <div class="d-cal-head" style="padding-bottom:9px">
              <div>
                <div style="font-size:14px;font-weight:780;color:var(--accent-fg)">周日 · 今日更新</div>
                <div style="font-size:11px;color:var(--text-muted)" class="tabular">2026-12-06 · 今日时刻表</div>
              </div>
              <span class="d-status-tag is-ok tabular">${ANIME_ITEMS.filter((a) => a.weekday === TODAY_WEEKDAY).length} 部</span>
            </div>
            ${ANIME_ITEMS.filter((a) => a.weekday === TODAY_WEEKDAY).sort((a, b) => (a.airTime || '').localeCompare(b.airTime || '')).map((a) => {
              const sel = a.id === insp.id;
              return `
                <div class="d-cal-card ${sel ? 'is-inspected' : ''}" style="display:flex;align-items:center;gap:10px;padding:8px" role="button" tabindex="0" data-action="anime-inspect" data-work-id="${a.id}" data-ctx-type="work" data-ctx-id="${a.id}" data-ctx-title="${esc(a.title)}">
                  <div class="d-cal-art" style="width:94px;flex-shrink:0;margin-bottom:0">
                    <img src="${esc(a.backdrop || a.poster)}" alt="" loading="lazy" />
                    <span class="d-badge-tl tabular" style="font-size:9.5px;padding:1px 6px">${esc((a.airTime || '').replace(' JST', ''))}</span>
                  </div>
                  <div style="min-width:0;flex:1">
                    <div style="font-size:12.5px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(a.title)}</div>
                    <div style="margin-top:3px;font-size:11px;color:var(--accent-fg);font-weight:650" class="tabular">EP ${String(a.airedEpisodes || 1).padStart(2, '0')} · ★ ${(a.rating || 0).toFixed(1)}</div>
                    <div style="margin-top:2px;font-size:10.5px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(a.studio || '')}</div>
                  </div>
                </div>
              `;
            }).join('')}
          </aside>

          <div class="d-cal-right-stack">
            <div class="d-cal-matrix-6">
              ${weekOrder.filter((id) => id !== TODAY_WEEKDAY).map((dayId) => {
                const d = ANIME_WEEKDAYS.find((x) => x.id === dayId);
                const list = ANIME_ITEMS.filter((a) => a.weekday === dayId).sort((a, b) => (a.airTime || '').localeCompare(b.airTime || ''));
                return `
                  <div class="d-cal-col lg-slab">
                    <div class="d-cal-head">
                      <div>
                        <div style="font-size:12.5px;font-weight:740">${d.label}</div>
                        <div style="font-size:10px;color:var(--text-muted)" class="tabular">${dayDates[dayId]}</div>
                      </div>
                      <span class="d-status-tag is-info tabular" style="font-size:10px;padding:1px 6px">${list.length}部</span>
                    </div>
                    ${list.map((a) => {
                      const sel = a.id === insp.id;
                      return `
                        <div class="d-cal-card ${sel ? 'is-inspected' : ''}" role="button" tabindex="0" data-action="anime-inspect" data-work-id="${a.id}" data-dbl-work-id="${a.id}" data-ctx-type="work" data-ctx-id="${a.id}" data-ctx-title="${esc(a.title)}">
                          <div class="d-cal-time-row tabular">
                            <span class="d-cal-time">${esc((a.airTime || '23:00').replace(' JST', ''))}</span>
                            ${a.airedEpisodes ? `<span class="d-cal-ep">EP${String(a.airedEpisodes).padStart(2, '0')}</span>` : `<span class="d-cal-ep">短篇</span>`}
                          </div>
                          <div class="d-cal-art">
                            ${(a.backdrop || a.poster)
                              ? `<img src="${esc(a.backdrop || a.poster)}" alt="" loading="lazy" />`
                              : `<div style="width:100%;height:100%;background:linear-gradient(135deg,#2A2030,#14141A);display:flex;align-items:center;justify-content:center;font-size:10px;color:rgba(255,255,255,0.68);padding:4px;text-align:center">${esc(a.title.slice(0, 4))}</div>`}
                          </div>
                          <div style="font-size:11.5px;font-weight:660;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;color:var(--text-primary)">${esc(a.title)}</div>
                          <div style="margin-top:2px;font-size:10px;color:var(--text-muted);display:flex;justify-content:space-between" class="tabular">
                            <span style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap">${esc(a.studio || '独立')}</span>
                            <span style="color:var(--accent-fg);font-weight:700">${a.rating != null ? `★${a.rating.toFixed(1)}` : '—'}</span>
                          </div>
                        </div>
                      `;
                    }).join('')}
                  </div>
                `;
              }).join('')}
            </div>

            <!-- Live Horizontal Bangumi Inspector Docked Directly Beneath Mon–Sat (ZERO EMPTY VOID!) -->
            <section class="d-cal-inspector lg-slab d-glint d-pane-enter" id="d-anime-inspector-ribbon">
              <div style="position:relative;width:100%;aspect-ratio:16/9;border-radius:13px;overflow:hidden;background:#14161D">
                ${(insp.backdrop || insp.poster)
                  ? `<img src="${esc(insp.backdrop || insp.poster)}" alt="" style="width:100%;height:100%;object-fit:cover;display:block" />`
                  : `<div class="d-poster-placeholder">${icon('anime', 20)}<span style="font-size:11.5px">${esc(insp.title)}</span></div>`}
                <span class="d-badge-tl">单击检视 · 双击进档案</span>
                ${insp.rating != null ? `<span class="d-badge-tr tabular">★ ${insp.rating.toFixed(1)}</span>` : ''}
              </div>

              <div style="min-width:0">
                <div style="display:flex;align-items:center;gap:7px;flex-wrap:wrap">
                  <h3 style="margin:0;font-size:17px;letter-spacing:-0.015em">${esc(insp.title)}</h3>
                  ${insp.rank ? `<span class="d-status-tag is-ok tabular">Rank #${insp.rank}</span>` : ''}
                  <span style="font-size:11.5px;color:var(--accent-fg);font-weight:650">${esc(insp.studio || '独立制作')}</span>
                </div>
                <p style="margin:6px 0 9px;font-size:12px;line-height:1.55;color:var(--text-secondary);display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden">${esc(insp.synopsis || '该词条暂无中文简介，仍可直接点击下方按钮携名全站搜源。')}</p>
                <div style="display:flex;gap:7px;align-items:center;flex-wrap:wrap">
                  <button class="d-btn is-sm is-accent" data-action="search-for-work" data-query="${esc(insp.title)}">${icon('search', 13)} 全站搜源</button>
                  <button class="d-btn is-sm" data-action="open-work" data-work-id="${insp.id}">完整档案</button>
                  <button class="d-btn is-sm ${isFav ? 'is-selected' : ''}" data-action="toggle-work-fav" data-work-id="${insp.id}">${icon(isFav ? 'heartFilled' : 'heart', 13)} ${isFav ? '已收藏' : '收藏'}</button>
                </div>
              </div>

              <div style="min-width:0">
                ${Object.keys(counts).length ? `
                  <div style="font-size:10.5px;font-weight:700;color:var(--text-muted);margin-bottom:5px">Bangumi 10 星分布 (${(insp.ratingTotal || 0).toLocaleString()} 人)</div>
                  <div class="d-hist-bars" style="height:46px;margin-bottom:7px">${histBars}</div>
                ` : `<div style="font-size:12px;color:var(--text-muted);margin-bottom:8px">暂无评分分布样本</div>`}
                ${(insp.weightedTags || []).length ? `
                  <div style="display:flex;gap:5px;flex-wrap:wrap">
                    ${insp.weightedTags.slice(0, 3).map((t) => `<span class="d-status-tag is-info" style="font-size:10.5px">${esc(t.name)} <span class="tabular" style="opacity:0.7">${t.count}</span></span>`).join('')}
                  </div>
                ` : ''}
              </div>
            </section>
          </div>
        </div>
      `
      : `
        <!-- Daily Focused Timeline View -->
        <div style="display:flex;gap:8px;flex-wrap:wrap;margin-bottom:14px">
          ${weekOrder.map((id) => {
            const d = ANIME_WEEKDAYS.find((x) => x.id === id);
            const cnt = ANIME_ITEMS.filter((a) => a.weekday === id).length;
            return `<button class="d-btn is-sm ${activeDay === id ? 'is-selected' : ''}" data-action="anime-set-day" data-day="${id}">${d.label}${id === TODAY_WEEKDAY ? '·今日' : ''} (${cnt})</button>`;
          }).join('')}
        </div>
        <div class="d-anime-workbench">
          <div style="display:flex;flex-direction:column;gap:10px;min-width:0">
            ${dayItems.map((a) => `
              <div class="d-anime-rich-card lg-slab d-glint" style="cursor:pointer;${a.id === insp.id ? 'box-shadow:inset 0 0 0 1.5px var(--accent-solid), var(--shadow-slab)' : ''}" data-action="anime-inspect" data-work-id="${a.id}" data-ctx-type="work" data-ctx-id="${a.id}" data-ctx-title="${esc(a.title)}">
                <div class="d-anime-rich-thumb">
                  ${(a.backdrop || a.poster)
                    ? `<img src="${esc(a.backdrop || a.poster)}" alt="" />`
                    : `<div style="width:100%;height:100%;background:linear-gradient(135deg,#2B2230,#14141A);display:flex;align-items:center;justify-content:center;padding:8px;text-align:center;font-size:12px;font-weight:700;color:rgba(255,255,255,0.72)">${esc(a.title.slice(0, 6))}</div>`}
                  <span class="d-badge-tl tabular">${esc((a.airTime || '23:00').replace(' JST', ''))}</span>
                  <span class="d-badge-tr tabular">${a.rating != null ? `★ ${a.rating.toFixed(1)}` : '暂无评分'}</span>
                </div>
                <div style="min-width:0;flex:1">
                  <div style="font-size:15px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(a.title)}</div>
                  <div style="margin-top:4px;font-size:12px;color:var(--accent-fg);font-weight:650" class="tabular">
                    ${a.rank ? `Rank #${a.rank}` : 'Bangumi 词条'}${a.studio ? ` · ${esc(a.studio)}` : ''}${a.airedEpisodes ? ` · 更新至第 ${a.airedEpisodes} 话` : ''}
                  </div>
                  <div style="margin-top:4px;font-size:12px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">
                    ${esc((a.tags || []).join(' / ') || '无标签样例')}${a.collection?.doing ? ` · ${(a.collection.doing / 10000).toFixed(1)}万人在看` : ''}
                  </div>
                </div>
                <div style="display:flex;gap:6px;flex-shrink:0">
                  <button class="d-btn is-sm is-accent" data-action="search-for-work" data-query="${esc(a.title)}">搜源</button>
                  <button class="d-btn is-sm" data-action="open-work" data-work-id="${a.id}">档案</button>
                </div>
              </div>
            `).join('')}
          </div>
          <aside class="d-inspector lg-slab">
            <h3 style="margin:0 0 6px;font-size:17px">${esc(insp.title)}</h3>
            <p style="margin:0 0 12px;font-size:12.5px;line-height:1.6;color:var(--text-secondary)">${esc(insp.synopsis || '暂无简介')}</p>
            ${Object.keys(counts).length ? `<div class="d-hist-bars" style="margin-bottom:12px">${histBars}</div>` : ''}
            <button class="d-btn is-sm is-accent" style="width:100%" data-action="search-for-work" data-query="${esc(insp.title)}">${icon('search', 13)} 全站搜源</button>
          </aside>
        </div>
      `}

    <!-- Section 2: Bangumi 当季高分排行榜 TOP (Symmetrical 3x2 Desktop Grid!) -->
    <div class="d-sec-head">
      <h3 class="d-sec-title"><i class="d-pip"></i>Bangumi 当季高分排行榜 TOP</h3>
      <button class="d-sec-link" data-action="open-route" data-route="anime-discover">按季度 / 题材 / 排名进入独立筛选页 ${icon('chevronRight', 13)}</button>
    </div>
    <div class="d-rank-strip is-cols-3">
      ${topRanked.slice(0, 6).map((a, idx) => {
        const topCls = idx === 0 ? 'is-top1' : idx === 1 ? 'is-top2' : idx === 2 ? 'is-top3' : '';
        return `
          <div class="d-rank-card lg-slab d-glint ${topCls}" role="button" tabindex="0" data-action="open-work" data-work-id="${a.id}" data-ctx-type="work" data-ctx-id="${a.id}" data-ctx-title="${esc(a.title)}">
            <span class="d-rank-num tabular">${String(idx + 1).padStart(2, '0')}</span>
            <div class="d-rank-thumb"><img src="${esc(a.poster || a.backdrop)}" alt="" loading="lazy" /></div>
            <div style="min-width:0;flex:1">
              <div style="font-size:13.5px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(a.title)}</div>
              <div style="margin-top:3px;font-size:12px;color:var(--accent-fg);font-weight:650" class="tabular">★ ${a.rating.toFixed(1)} · Rank #${a.rank || '—'}</div>
              <div style="margin-top:3px;font-size:11px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(a.studio || '')}${a.collection?.doing ? ` · ${(a.collection.doing / 10000).toFixed(1)}万在看` : ''}</div>
              <div style="margin-top:7px;display:flex;gap:5px">
                <button class="d-btn is-sm is-accent" style="height:24px;padding:0 9px;font-size:11px" data-action="search-for-work" data-query="${esc(a.title)}">搜源</button>
                <button class="d-btn is-sm" style="height:24px;padding:0 8px;font-size:11px" data-action="anime-inspect" data-work-id="${a.id}">检视</button>
              </div>
            </div>
          </div>
        `;
      }).join('')}
    </div>

    ${animeHist.length ? `
      <div class="d-sec-head"><h3 class="d-sec-title"><i class="d-pip"></i>追番继续观看</h3></div>
      <div class="d-wide-grid">
        ${animeHist.map((h) => `
          <button class="d-wide-card" data-action="resume-history" data-history-key="${esc(h.key)}" data-ctx-type="history" data-ctx-id="${esc(h.key)}" data-ctx-title="${esc(h.title)}">
            <div class="d-wide-art">
              <img src="${esc(h.cover || ANIME_ITEMS[0].backdrop)}" alt="" />
              <span class="d-badge-tl">${esc(h.siteName)}</span>
              <div class="d-prog-track"><div class="d-prog-fill" style="width:${Math.round((h.positionSec / Math.max(1, h.durationSec)) * 100)}%"></div></div>
            </div>
            <div class="d-card-title">${esc(h.title)}</div>
            <div class="d-card-sub tabular">${esc(h.epLabel)} · ${formatTime(h.positionSec)}</div>
          </button>
        `).join('')}
      </div>
    ` : ''}
  `;
}

// ==================== 2b. 独立二级页：Bangumi 番剧多维筛选工作台 (GRID / TABLE + SORT + ACTIVE CHIPS!) ====================
export function renderAnimeDiscoverDesktop(app) {
  const { ui, store } = app;
  const ad = ui.animeDiscover;
  const viewMode = ui.animeDiscoverViewMode || 'grid';
  const list = ANIME_ITEMS.filter((a) => {
    if (ad.season && ad.season !== '全部季度' && (a.season || '2026 秋季新番') !== ad.season) return false;
    if (ad.tag !== '全部题材' && !(a.tags || []).includes(ad.tag)) return false;
    return true;
  }).sort((a, b) => (ad.sort === 'score.desc' ? (b.rating || 0) - (a.rating || 0) : ad.sort === 'doing.desc' ? (b.collection?.doing || 0) - (a.collection?.doing || 0) : (a.rank || 9999) - (b.rank || 9999)));

  const chips = [];
  if (ad.season !== '全部季度') chips.push({ field: 'season', reset: '全部季度', label: `季度：${ad.season}` });
  if (ad.tag !== '全部题材') chips.push({ field: 'tag', reset: '全部题材', label: `题材：${ad.tag}` });

  return `
    <div class="d-discover-layout">
      <aside class="d-filter-sidebar lg-slab">
        <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:14px">
          <strong style="font-size:14px">Bangumi 番剧筛选</strong>
          <button class="d-sec-link" data-action="adisc-reset">重置全部</button>
        </div>
        <div class="d-filter-group">
          <div class="d-filter-label">放送季度</div>
          <div class="d-chip-wrap">
            ${ANIME_DISCOVER_FILTERS.seasons.map((s) => `<button class="d-btn is-sm ${ad.season === s ? 'is-selected' : ''}" data-action="adisc-set" data-field="season" data-val="${s}">${esc(s)}</button>`).join('')}
          </div>
        </div>
        <div class="d-filter-group">
          <div class="d-filter-label">题材标签</div>
          <div class="d-chip-wrap">
            ${ANIME_DISCOVER_FILTERS.tags.map((t) => `<button class="d-btn is-sm ${ad.tag === t ? 'is-selected' : ''}" data-action="adisc-set" data-field="tag" data-val="${t}">${esc(t)}</button>`).join('')}
          </div>
        </div>
        <div class="d-filter-group" style="margin-bottom:0">
          <div class="d-filter-label">排序方式</div>
          <div class="d-chip-wrap">
            ${ANIME_DISCOVER_FILTERS.sorts.map((so) => `<button class="d-btn is-sm ${(ad.sort || 'rank.asc') === so.id ? 'is-selected' : ''}" data-action="adisc-set" data-field="sort" data-val="${so.id}">${esc(so.label)}</button>`).join('')}
          </div>
        </div>
      </aside>
      <div class="d-pane-enter" style="min-width:0">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;margin-bottom:14px">
          <div style="display:flex;align-items:center;gap:10px;flex-wrap:wrap">
            <h3 class="d-sec-title"><i class="d-pip"></i>番剧筛选结果（${list.length} 部）</h3>
            <div class="d-active-chips">
              ${chips.map((c) => `<button class="d-filter-chip" data-action="adisc-set" data-field="${c.field}" data-val="${c.reset}">${esc(c.label)} ×</button>`).join('')}
            </div>
          </div>
          <div class="d-seg">
            <button class="d-seg-btn ${viewMode === 'grid' ? 'is-active' : ''}" data-action="adisc-view-mode" data-mode="grid">海报墙</button>
            <button class="d-seg-btn ${viewMode === 'table' ? 'is-active' : ''}" data-action="adisc-view-mode" data-mode="table">紧凑列表</button>
          </div>
        </div>

        ${list.length
          ? viewMode === 'grid'
            ? `<div class="d-poster-grid">${list.map((a) => renderPosterCard(a, store)).join('')}</div>`
            : `
              <div class="d-table-wrap lg-slab">
                <div class="d-table-head">
                  <span>封面</span><span>番剧名</span><span>制作公司</span><span>Rank</span><span>评分</span><span>放送时段</span><span style="text-align:right">快捷操作</span>
                </div>
                ${list.map((a) => {
                  const isFav = store.isWorkFavorite(a.id);
                  return `
                    <div class="d-table-row" data-action="open-work" data-work-id="${a.id}" data-ctx-type="work" data-ctx-id="${a.id}" data-ctx-title="${esc(a.title)}">
                      ${a.poster
                        ? `<img src="${esc(a.poster)}" alt="" style="width:34px;height:48px;border-radius:6px;object-fit:cover" />`
                        : `<div style="width:34px;height:48px;border-radius:6px;background:var(--accent-tint);color:var(--accent-fg);display:flex;align-items:center;justify-content:center;font-size:10px;font-weight:700">无图</div>`}
                      <div style="min-width:0">
                        <div style="font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(a.title)}</div>
                        <div style="font-size:11.5px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc((a.tags || []).slice(0, 3).join(' / '))}</div>
                      </div>
                      <span style="font-size:12px;color:var(--text-secondary)">${esc(a.studio || '独立制作')}</span>
                      <span class="tabular" style="font-size:12px;color:var(--text-muted)">${a.rank ? `#${a.rank}` : '—'}</span>
                      <span class="tabular" style="font-weight:700;color:var(--accent-fg)">${a.rating != null ? `★ ${a.rating.toFixed(1)}` : '—'}</span>
                      <span style="font-size:12px;color:var(--text-muted)">${esc(a.airTime || '—')}</span>
                      <div style="display:flex;gap:6px;justify-content:flex-end">
                        <button class="d-btn is-sm is-accent" data-action="search-for-work" data-query="${esc(a.title)}">搜源</button>
                        <button class="d-icon-btn" style="width:30px;height:30px" data-action="toggle-work-fav" data-work-id="${a.id}" title="收藏">${icon(isFav ? 'heartFilled' : 'heart', 13)}</button>
                      </div>
                    </div>
                  `;
                }).join('')}
              </div>
            `
          : `<div class="d-panel lg-slab" style="padding:36px;text-align:center;color:var(--text-muted)">当前组合暂无匹配番剧，点击左侧「重置全部」查看全部。</div>`}
      </div>
    </div>
  `;
}

// ==================== 3. 作品档案与人物档案 (RICH FULL-HEIGHT EDITORIAL DOSSIER) ====================
export function renderWorkDetailDesktop(app, workId) {
  const { store } = app;
  const w = findWorkById(workId) || DRAMA_ITEMS[0];
  const isFav = store.isWorkFavorite(w.id);
  const isBgm = w.source === 'bangumi';
  const related = (w.relatedIds || []).map(findWorkById).filter(Boolean);

  const peopleList = isBgm
    ? (w.characters || []).map((c) => ({
        personId: c.cvId,
        name: c.name,
        role: `${c.role}${PEOPLE[c.cvId] ? ` · CV ${PEOPLE[c.cvId].name}` : ''}`,
      }))
    : (w.cast || []).map((c) => ({
        personId: c.personId,
        name: PEOPLE[c.personId]?.name || c.personId,
        role: c.character || PEOPLE[c.personId]?.role || '',
      }));

  return `
    <div class="d-detail-shell">
      <div>
        <img class="d-detail-poster" src="${esc(w.poster || '../shared/assets/media/drama-beacon.jpg')}" alt="" />
        <div style="display:flex;flex-direction:column;gap:8px;margin-top:14px">
          <button class="d-btn is-accent" style="width:100%;height:40px" data-action="search-for-work" data-query="${esc(w.title)}">${icon('search', 15)} 全站搜索片源</button>
          ${w.originalTitle ? `<button class="d-btn" style="width:100%" data-action="search-for-work" data-query="${esc(w.originalTitle)}">使用原名搜源</button>` : ''}
          <button class="d-btn ${isFav ? 'is-selected' : ''}" style="width:100%" data-action="toggle-work-fav" data-work-id="${w.id}">${icon(isFav ? 'heartFilled' : 'heart', 15)} ${isFav ? '已收藏作品' : '收藏作品档案'}</button>
        </div>
      </div>

      <div style="min-width:0;display:flex;flex-direction:column;gap:16px">
        <div>
          <span class="d-status-tag is-info">${isBgm ? 'Bangumi 番剧资料 · 仅元数据，点击左侧搜源起播' : 'TMDB 影视资料 · 仅元数据，点击左侧搜源起播'}</span>
          <h2 style="margin:8px 0 4px;font-size:30px;letter-spacing:-0.025em">${esc(w.title)}</h2>
          <div style="font-size:13px;color:var(--text-muted)">${esc(w.originalTitle || '')}</div>
          <div style="margin-top:10px;display:flex;gap:12px;flex-wrap:wrap;align-items:center;font-size:13.5px" class="tabular">
            <strong style="color:var(--accent-fg)">${w.rating != null ? `★ ${w.rating.toFixed(1)}` : '暂无评分'}</strong>
            ${w.rank ? `<span>Bangumi Rank #${w.rank}</span>` : w.certification ? `<span>${esc(w.certification)}</span>` : ''}
            <span>${esc(w.year || '')}</span>
            <span>${esc((w.genreLabels || w.tags || []).join(' / '))}</span>
            <span style="color:var(--text-muted)">${esc(w.statusLabel || '')}</span>
          </div>
        </div>

        <div class="d-panel lg-slab">
          ${w.tagline ? `<div style="font-size:13.5px;font-weight:650;color:var(--accent-fg);margin-bottom:8px">「${esc(w.tagline)}」</div>` : ''}
          <p style="margin:0 0 16px;font-size:14px;line-height:1.72;color:var(--text-secondary)">${esc(w.synopsis || '该作品暂无中文剧情简介，点击左侧仍可携名全站搜源。')}</p>
          <div class="d-kv-grid">
            ${isBgm
              ? `
                <div class="d-kv-item"><span>动画制作</span><span>${esc(w.studio || '—')}</span></div>
                <div class="d-kv-item"><span>导演</span><span>${esc(w.director || '—')}</span></div>
                <div class="d-kv-item"><span>放送时段</span><span>${esc(w.airTime || '—')}</span></div>
                <div class="d-kv-item"><span>在看人数</span><span class="tabular">${w.collection?.doing ? `${w.collection.doing.toLocaleString()} 人` : '—'}</span></div>
              `
              : `
                <div class="d-kv-item"><span>导演</span><span>${esc((w.directors || []).join(' / ') || '—')}</span></div>
                <div class="d-kv-item"><span>编剧</span><span>${esc((w.writers || []).join(' / ') || '—')}</span></div>
                <div class="d-kv-item"><span>出品网络</span><span>${esc((w.networks || []).join(' / ') || '—')}</span></div>
                <div class="d-kv-item"><span>地区 / 语言</span><span>${esc(w.originLabel || w.language || '—')}</span></div>
                <div class="d-kv-item"><span>IMDb</span><span class="tabular">${esc(w.imdbId || '—')}</span></div>
                <div class="d-kv-item"><span>片长 / 进度</span><span>${esc(w.durationLabel || w.statusLabel || '—')}</span></div>
              `}
          </div>
        </div>

        ${(w.stills || []).length ? `
          <div>
            <div class="d-sec-head" style="margin:4px 0 10px">
              <h3 class="d-sec-title"><i class="d-pip"></i>剧照与先导预告</h3>
              <span style="font-size:12px;color:var(--text-muted)">点击任意剧照放大灯箱浏览（支持 ←/→ 切图）</span>
            </div>
            <div class="d-wide-grid">
              ${w.stills.map((st, idx) => `
                <button class="d-wide-card is-clickable" data-action="open-still-modal" data-work-id="${w.id}" data-still-idx="${idx}">
                  <div class="d-wide-art d-glint">
                    <img src="${esc(st.img)}" alt="" loading="lazy" />
                    ${st.isTrailer ? `<span class="d-badge-tl">▶ 预告片</span>` : `<span class="d-badge-tl">剧照</span>`}
                    <span class="d-badge-tr">点击放大</span>
                  </div>
                  <div class="d-card-sub" style="margin-top:6px">${esc(st.caption)}</div>
                </button>
              `).join('')}
            </div>
          </div>
        ` : ''}

        ${peopleList.length ? `
          <div>
            <div class="d-sec-head" style="margin:4px 0 10px"><h3 class="d-sec-title"><i class="d-pip"></i>${isBgm ? '角色与声优' : '主要演职人员'}</h3></div>
            <div class="d-cast-strip">
              ${peopleList.map((c) => {
                const p = PEOPLE[c.personId];
                return `
                  <button class="d-person-chip" data-action="open-person" data-person-id="${c.personId}">
                    <img src="${esc(p?.avatar || '../shared/assets/media/person-actor.svg')}" alt="" />
                    <div style="font-size:12.5px;font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(c.name)}</div>
                    <div style="font-size:11px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(c.role)}</div>
                  </button>
                `;
              }).join('')}
            </div>
          </div>
        ` : ''}

        ${(w.chapters || []).length ? `
          <div>
            <div class="d-sec-head" style="margin:4px 0 10px"><h3 class="d-sec-title"><i class="d-pip"></i>章节列表（点击携作品名搜源）</h3></div>
            <div style="display:flex;gap:8px;flex-wrap:wrap">
              ${w.chapters.map((ch) => `<button class="d-btn is-sm" data-action="search-for-work" data-query="${esc(w.title)}">${esc(ch.title)}</button>`).join('')}
            </div>
          </div>
        ` : ''}

        ${related.length ? `
          <div>
            <div class="d-sec-head" style="margin:4px 0 10px"><h3 class="d-sec-title"><i class="d-pip"></i>相似与关联推荐</h3></div>
            <div class="d-poster-grid">${related.map((rw) => renderPosterCard(rw, store)).join('')}</div>
          </div>
        ` : ''}
      </div>
    </div>
  `;
}

export function renderPersonDesktop(app, personId) {
  const p = PEOPLE[personId] || Object.values(PEOPLE)[0];
  const works = (p.knownForIds || []).map(findWorkById).filter(Boolean);
  return `
    <div class="d-panel lg-slab" style="display:flex;gap:20px;align-items:center;margin-bottom:18px">
      <img src="${esc(p.avatar)}" alt="" style="width:92px;height:92px;border-radius:50%;object-fit:cover;flex-shrink:0" />
      <div style="min-width:0;flex:1">
        <span class="d-status-tag is-info">${esc(p.role || '')}</span>
        <h2 style="margin:6px 0 4px;font-size:24px">${esc(p.name)} <span style="font-size:14px;font-weight:500;color:var(--text-muted)">${esc(p.originalName || '')}</span></h2>
        <div style="font-size:12.5px;color:var(--text-muted);margin-bottom:8px">${esc(p.birthPlace || '')}</div>
        <p style="margin:0;font-size:13.5px;line-height:1.65;color:var(--text-secondary)">${esc(p.bio)}</p>
      </div>
    </div>
    <div class="d-sec-head"><h3 class="d-sec-title"><i class="d-pip"></i>参演与关联作品（${works.length}）</h3></div>
    <div class="d-poster-grid">${works.map((w) => renderPosterCard(w, app.store)).join('')}</div>
  `;
}

// ==================== 4a. 直播广场 (TRUE DESKTOP 2-PANE DIRECTORY WORKBENCH — ZERO CHATBOX ON HOME!) ====================
export function renderLiveHomeDesktop(app) {
  const { ui } = app;
  const activePlat = ui.liveHomeFilter || 'all';
  const activeCat = ui.liveHomeCat || '';

  const filteredRooms = LIVE_ROOMS.filter((r) => {
    if (activePlat !== 'all' && r.platformId !== activePlat) return false;
    if (activeCat && r.categoryId !== activeCat) return false;
    return true;
  });

  const renderCard = (r, omitPlat = false) => `
    <button class="d-wide-card" data-action="enter-live-room" data-room-id="${r.id}" data-ctx-type="live" data-ctx-id="${r.id}" data-ctx-title="${esc(r.title)}">
      <div class="d-wide-art">
        <img src="${esc(r.cover)}" alt="" loading="lazy" />
        <span class="d-badge-tl">${omitPlat ? esc(r.categoryName) : esc(r.platformName.replace('直播', ''))}</span>
        <span class="d-badge-tr tabular">${r.status === 'offline' ? '下播/限流' : esc(r.popularityLabel)}</span>
      </div>
      <div class="d-card-title">${esc(r.title)}</div>
      <div class="d-card-sub">${esc(r.host)}${omitPlat ? '' : ` · ${esc(r.categoryName)}`}${r.requiresGesture ? ' · 需点击起播' : ''}</div>
    </button>
  `;

  return `
    <div class="d-live-workbench">
      <!-- Left Sticky Desktop Platform & Sub-Category Filter Tree -->
      <aside class="d-live-tree lg-slab">
        <div style="font-size:11px;font-weight:700;color:var(--text-muted);padding:4px 8px">平台与分区树</div>
        <button class="d-nav-item ${activePlat === 'all' ? 'is-active' : ''}" data-action="live-home-filter" data-plat="all" data-cat="">
          ${icon('grid', 15)} <span>全部热门广场</span>
          <span class="d-side-badge tabular">${LIVE_ROOMS.length}</span>
        </button>

        ${LIVE_PLATFORMS.map((pl) => {
          const b = PLAT_COLORS[pl.id] || { color: '#888', mark: 'L' };
          const isOpen = activePlat === pl.id;
          const cnt = LIVE_ROOMS.filter((r) => r.platformId === pl.id).length;
          const quickCats = pl.parentCategories
            ? pl.parentCategories.flatMap((g) => g.children).slice(0, 5)
            : pl.flatCategories || pl.textCategories || [];
          return `
            <button class="d-nav-item ${isOpen && !activeCat ? 'is-active' : ''}" data-action="live-home-filter" data-plat="${pl.id}" data-cat="">
              <span style="width:18px;height:18px;border-radius:50%;background:${b.color};color:#FFF;font-size:10px;font-weight:800;display:inline-flex;align-items:center;justify-content:center;flex-shrink:0">${b.mark}</span>
              <span>${esc(pl.name.replace('直播', ''))}</span>
              <span class="d-side-badge tabular">${cnt}</span>
            </button>
            ${isOpen ? quickCats.map((c) => `
              <button class="d-nav-item d-tree-sub ${activeCat === c.id ? 'is-active' : ''}" data-action="live-home-filter" data-plat="${pl.id}" data-cat="${c.id}">
                <span style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis">└ ${esc(c.name)}</span>
              </button>
            `).join('') : ''}
          `;
        }).join('')}

        <div style="margin-top:8px;padding-top:8px;border-top:1px solid var(--border-subtle);display:flex;flex-direction:column;gap:6px">
          <button class="d-btn is-sm is-accent" style="width:100%" data-action="open-live-platform" data-platform-id="${activePlat === 'all' ? 'douyu' : activePlat}">${icon('filter', 13)} 完整分类图标墙</button>
          <button class="d-btn is-sm" style="width:100%" data-action="open-modal" data-modal="deferred-live">暂缓接入说明 (${DEFERRED_LIVE_PLATFORMS.length})</button>
        </div>
      </aside>

      <!-- Right Dense 16:9 Live Plaza Grid -->
      <div style="min-width:0">
        <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:12px;gap:10px">
          <div>
            <h2 style="margin:0;font-size:18px;display:flex;align-items:center;gap:8px"><i class="d-pip"></i>${activePlat === 'all' ? '全平台正在热播' : esc(LIVE_PLATFORMS.find((p) => p.id === activePlat)?.name || '直播')} (${filteredRooms.length})</h2>
            <div style="margin-top:2px;font-size:12px;color:var(--text-muted)">点击任意 16:9 卡片进入独立直播间，右键支持快速操作</div>
          </div>
          ${activeCat ? `<button class="d-btn is-sm" data-action="live-home-filter" data-plat="${activePlat}" data-cat="">清除子分区筛选</button>` : ''}
        </div>

        ${filteredRooms.length
          ? `<div class="d-wide-grid">${filteredRooms.map((r) => renderCard(r, activePlat !== 'all')).join('')}</div>`
          : `<div class="d-panel lg-slab" style="padding:36px;text-align:center;color:var(--text-muted)">该子分区演示样本暂空，点击右侧「清除子分区筛选」查看该平台全部房间。</div>`}
      </div>
    </div>
  `;
}

// ==================== 4b. 独立桌面直播间 (ONLY ENTERED WHEN CLICKING A LIVE ROOM!) ====================
export function renderLiveRoomDesktop(app) {
  const { ui, player } = app;
  const room = findLiveRoomById(ui.liveRoomId);
  const p = player.state;
  const tel = formatTelemetry(p);
  const related = LIVE_ROOMS.filter((r) => r.id !== room.id).slice(0, 8);

  return `
    <div class="d-live-bench ${ui.liveChatOpen ? '' : 'is-chat-closed'}">
      <div style="min-width:0">
        <div class="d-video-stage" id="d-stage-video" data-dbl-full="1">
          <canvas id="d-inline-canvas" width="960" height="540"></canvas>
          <div class="d-vid-hud">
            <div class="d-vid-row">
              <span class="d-vid-chip" style="pointer-events:none"><i style="width:7px;height:7px;border-radius:50%;background:#F04A36;display:inline-block"></i> ${esc(room.platformName)} · ${esc(room.categoryName)}</span>
              <div style="display:flex;gap:6px">
                <button class="d-vid-chip" data-action="player-toggle-danmaku">${icon('danmaku', 14)} ${p.danmakuOn ? '弹幕开' : '弹幕关'}</button>
                <button class="d-vid-chip" data-action="open-modal" data-modal="live-lines">${icon('layers', 14)} 清晰度</button>
                <button class="d-vid-chip" data-action="toggle-live-chat">${icon('sidebar', 14)} ${ui.liveChatOpen ? '收起聊天' : '展开聊天'}</button>
                <button class="d-vid-chip" data-action="enter-fullscreen" title="全屏 (F)">${icon('fullscreen', 14)} 全屏</button>
              </div>
            </div>

            ${p.phase === 'gesture_required' ? `
              <div style="text-align:center"><button class="d-btn is-accent" data-action="player-gesture-play">${icon('play', 15)} 点击起播官方内嵌直播流</button></div>
            ` : p.phase === 'error' ? `
              <div style="text-align:center">
                <div style="font-size:13px;margin-bottom:8px">${esc(p.errorMsg || '主播未开播或当前节点受限')}</div>
                <button class="d-btn is-sm is-accent" data-action="live-refresh">重新获取流</button>
              </div>
            ` : '<div></div>'}

            <div class="d-vid-row">
              <div style="min-width:0">
                <div style="font-size:15px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(room.title)}</div>
                <div style="font-size:12px;opacity:0.84">${esc(room.host)} · ${esc(room.popularityLabel)}</div>
              </div>
              <span class="d-vid-chip tabular" id="d-inline-telemetry">${esc(tel || '连接中…')}</span>
            </div>
          </div>
        </div>

        <div style="display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;margin-top:12px">
          <div>
            <div style="font-size:18px;font-weight:720">${esc(room.title)}</div>
            <div style="font-size:12.5px;color:var(--text-muted);margin-top:3px">主播：${esc(room.host)} · ${esc(room.platformName)} · ${esc(room.popularityLabel)}</div>
          </div>
          <div style="display:flex;gap:8px;align-items:center">
            <button class="d-btn is-sm" data-action="live-refresh">${icon('refresh', 13)} 刷新流</button>
            <button class="d-btn is-sm" data-action="open-modal" data-modal="danmaku">弹幕设置</button>
            <button class="d-btn is-sm" data-action="open-live-platform" data-platform-id="${room.platformId}">${icon('filter', 13)} 同平台分区</button>
          </div>
        </div>
      </div>

      ${ui.liveChatOpen ? `
        <aside class="d-chat-pane lg-slab">
          <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:10px">
            <strong style="font-size:13.5px">实时互动聊天室</strong>
            <span class="d-status-tag is-ok">直播不投屏</span>
          </div>
          <div class="d-chat-feed" id="d-live-chat-feed">
            ${ui.liveChatMessages.map((m) => `
              <div class="d-chat-msg">
                ${m.badge ? `<span class="d-chat-badge">${esc(m.badge)}</span>` : ''}
                <strong style="opacity:0.76;margin-right:6px">${esc(m.user)}:</strong>
                <span>${esc(m.text)}</span>
              </div>
            `).join('')}
          </div>
          <form class="d-chat-form" data-form-action="send-live-chat">
            <input id="d-chat-input" class="d-input" type="text" placeholder="发条弹幕（输入时隔离空格/F热键）…" autocomplete="off" />
            <button type="submit" class="d-btn is-accent" style="padding:0 12px" title="发送">${icon('send', 14)}</button>
          </form>
        </aside>
      ` : ''}
    </div>

    <div class="d-sec-head"><h3 class="d-sec-title"><i class="d-pip"></i>同区快速换房</h3></div>
    <div class="d-wide-grid">
      ${related.map((r) => `
        <button class="d-wide-card" data-action="select-live-room" data-room-id="${r.id}">
          <div class="d-wide-art">
            <img src="${esc(r.cover)}" alt="" loading="lazy" />
            <span class="d-badge-tl">${esc(r.platformName.replace('直播', ''))}</span>
            <span class="d-badge-tr tabular">${esc(r.popularityLabel)}</span>
          </div>
          <div class="d-card-title">${esc(r.title)}</div>
          <div class="d-card-sub">${esc(r.host)} · ${esc(r.categoryName)}</div>
        </button>
      `).join('')}
    </div>
  `;
}

// ==================== 4c. 完整平台与分区图标墙 ====================
export function renderLivePlatformDesktop(app) {
  const { ui } = app;
  const plat = LIVE_PLATFORMS.find((p) => p.id === ui.livePlatformId) || LIVE_PLATFORMS[0];
  const rooms = LIVE_ROOMS.filter((r) => r.platformId === plat.id && (!ui.liveSelectedCatId || r.categoryId === ui.liveSelectedCatId));

  return `
    <div style="display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;margin-bottom:16px">
      <div style="display:flex;gap:8px;flex-wrap:wrap">
        ${LIVE_PLATFORMS.map((pl) => {
          const b = PLAT_COLORS[pl.id] || { color: '#888', mark: 'L' };
          return `
            <button class="d-btn is-sm ${pl.id === plat.id ? 'is-selected' : ''}" data-action="live-plat-switch" data-platform-id="${pl.id}">
              <span style="width:18px;height:18px;border-radius:50%;background:${b.color};color:#FFF;font-size:10px;font-weight:800;display:inline-flex;align-items:center;justify-content:center">${b.mark}</span>
              ${esc(pl.name.replace('直播', ''))}
            </button>
          `;
        }).join('')}
      </div>
      <span class="d-status-tag is-info">${esc(plat.categoryStyleLabel)} · ${esc(plat.note)}</span>
    </div>

    ${plat.categoryStyle === 'two-level-image'
      ? (plat.parentCategories || []).map((grp) => `
          <div class="d-sec-head" style="margin:18px 0 10px">
            <h3 class="d-sec-title"><i class="d-pip"></i>${esc(grp.name)}</h3>
            <span style="font-size:12px;color:var(--text-muted)">${grp.children.length} 个分区</span>
          </div>
          <div class="d-cat-grid">
            ${grp.children.map((ch) => `
              <button class="d-cat-tile ${ui.liveSelectedCatId === ch.id ? 'is-selected' : ''}" data-action="live-cat-pick" data-cat-id="${ch.id}">
                <div class="d-cat-squircle" style="background:${ch.bg};color:${ch.fg}">${esc(ch.abbr)}</div>
                <div style="font-size:12.5px;font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;max-width:100%">${esc(ch.name)}</div>
                <div style="font-size:11px;color:var(--text-muted)" class="tabular">${ch.count} 场</div>
              </button>
            `).join('')}
          </div>
        `).join('')
      : (plat.categoryStyle === 'flat-cover' || plat.categoryStyle === 'flat-image')
        ? `
          <div class="d-wide-grid" style="margin-bottom:20px">
            ${(plat.flatCategories || []).map((c) => `
              <button class="d-wide-card" data-action="live-cat-pick" data-cat-id="${c.id}">
                <div class="d-wide-art d-glint" style="${ui.liveSelectedCatId === c.id ? 'box-shadow:0 0 0 2.5px var(--accent-solid)' : ''}">
                  <img src="${esc(c.cover || c.pic)}" alt="" loading="lazy" />
                  <span class="d-badge-tr tabular">${esc(c.viewers || c.viewersLabel || '')}</span>
                </div>
                <div class="d-card-title">${esc(c.name)}</div>
                ${c.tag ? `<div class="d-card-sub">${esc(c.tag)}</div>` : ''}
              </button>
            `).join('')}
          </div>
        `
        : `
          <div style="display:flex;gap:8px;flex-wrap:wrap;margin-bottom:20px">
            ${(plat.textCategories || []).map((c) => `<button class="d-btn ${ui.liveSelectedCatId === c.id ? 'is-selected' : ''}" data-action="live-cat-pick" data-cat-id="${c.id}">${esc(c.name)} · <span class="tabular" style="opacity:0.74">${c.count}</span></button>`).join('')}
          </div>
        `}

    <div class="d-sec-head">
      <h3 class="d-sec-title"><i class="d-pip"></i>${esc(plat.name)} · 匹配直播间（${rooms.length}）</h3>
      ${ui.liveSelectedCatId ? `<button class="d-sec-link" data-action="live-cat-pick" data-cat-id="">显示全部子分区</button>` : ''}
    </div>
    ${rooms.length
      ? `<div class="d-wide-grid">${rooms.map((r) => `
          <button class="d-wide-card" data-action="enter-live-room" data-room-id="${r.id}">
            <div class="d-wide-art">
              <img src="${esc(r.cover)}" alt="" />
              <span class="d-badge-tl">${esc(r.categoryName)}</span>
              <span class="d-badge-tr tabular">${esc(r.popularityLabel)}</span>
            </div>
            <div class="d-card-title">${esc(r.title)}</div>
            <div class="d-card-sub">${esc(r.host)}</div>
          </button>
        `).join('')}</div>`
      : `<div class="d-panel lg-slab" style="padding:28px;text-align:center;color:var(--text-muted)">该子分区演示样本暂空，点击上方「显示全部子分区」查看该平台全部房间。</div>`}
  `;
}

// ==================== 5. 电视 (WINDOWS IPTV PRO WORKBENCH + INLINE CHANNEL SEARCH + VOLUME SLIDER!) ====================
export function renderTvDesktop(app) {
  const { store, ui, player } = app;
  const sources = store.state.tvSources;
  if (!sources.length) {
    return `
      <div class="d-panel lg-slab" style="max-width:580px;margin:32px auto;padding:28px">
        <h2 style="margin:0 0 8px">尚未添加电视直播源</h2>
        <p style="margin:0 0 18px;font-size:14px;color:var(--text-secondary)">支持 M3U / TVBox lives.txt 网络订阅与 XMLTV EPG，采用手动刷新与坏源保留上次成功快照机制。</p>
        <button class="d-btn is-accent" data-action="open-modal" data-modal="tv-sources">管理并添加电视源</button>
      </div>
    `;
  }

  const selSource = sources.find((s) => s.id === ui.tvSourceId) || sources[0];
  const selGroup = selSource.groups.find((g) => g.id === ui.tvGroupId) || selSource.groups[0];
  const playSource = sources.find((s) => s.id === ui.tvPlayingSourceId) || selSource;
  const allPlayCh = flattenSourceChannels(playSource);
  const curCh = allPlayCh.find((c) => c.id === ui.tvChannelId) || selGroup.channels[0];
  const p = player.state;
  const tel = formatTelemetry(p);
  const filterQ = (ui.tvFilterQuery || '').trim().toLowerCase();
  const visibleChannels = filterQ
    ? flattenSourceChannels(selSource).filter((c) => c.name.toLowerCase().includes(filterQ) || String(c.number).includes(filterQ))
    : selGroup.channels;

  return `
    <div class="d-tv-console">
      <aside class="d-tv-pane lg-slab">
        <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:10px">
          <strong style="font-size:13px">订阅源与分组</strong>
          <button class="d-icon-btn" style="width:28px;height:28px" data-action="open-modal" data-modal="tv-sources" title="管理订阅源">${icon('settings', 14)}</button>
        </div>
        <div class="d-tv-scroll">
          <div style="font-size:11px;font-weight:700;color:var(--text-muted);padding:4px 4px 2px">网络订阅源</div>
          ${sources.map((s) => `
            <button class="d-ch-row ${s.id === selSource.id ? 'is-active' : ''}" data-action="tv-select-source" data-source-id="${s.id}">
              <div style="min-width:0;flex:1">
                <div style="font-size:13px;font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(s.name)}</div>
                <div style="font-size:11px;color:var(--text-muted)">${s.refreshing ? '刷新中…' : s.refreshError ? '刷新失败 · 已保留旧表' : `更新 ${esc(s.lastRefreshed || '刚刚')}`}</div>
              </div>
            </button>
          `).join('')}

          <div style="display:flex;gap:6px;margin:6px 0 10px">
            <button class="d-btn is-sm" style="flex:1" data-action="tv-refresh-source" data-source-id="${selSource.id}">${icon('refresh', 12)} 刷新</button>
            <button class="d-btn is-sm" data-action="tv-sim-fail" data-source-id="${selSource.id}">坏源测试</button>
          </div>

          <div style="font-size:11px;font-weight:700;color:var(--text-muted);padding:8px 4px 4px;border-top:1px solid var(--border-subtle)">频道分组</div>
          ${selSource.groups.map((g) => `
            <button class="d-ch-row ${g.id === selGroup.id && !filterQ ? 'is-active' : ''}" data-action="tv-select-group" data-group-id="${g.id}">
              <span style="font-size:13px;font-weight:600;flex:1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(g.name)}</span>
              <span class="tabular" style="font-size:11px;color:var(--text-muted)">${g.channels.length}</span>
            </button>
          `).join('')}
        </div>
        <div class="d-tv-pane-foot">
          <div style="font-size:11px;color:var(--text-muted);display:flex;justify-content:space-between" class="tabular">
            <span>共 ${sources.length} 个订阅源</span>
            <span>${flattenSourceChannels(selSource).length} 个频道</span>
          </div>
          <button class="d-btn is-sm" style="width:100%" data-action="open-modal" data-modal="tv-sources">+ 管理 / 添加订阅源</button>
        </div>
      </aside>

      <div class="d-tv-center">
        <div class="d-video-stage" id="d-stage-video" data-dbl-full="1">
          <canvas id="d-inline-canvas" width="960" height="540"></canvas>
          <div class="d-vid-hud">
            <div class="d-vid-row">
              <span class="d-vid-chip is-title tabular">CH ${esc(curCh?.number || '01')} · ${esc(playSource.name)}</span>
              <div style="display:flex;gap:6px;flex-shrink:0">
                <button class="d-vid-chip" data-action="open-cast-picker" data-cast-mode="tv">${icon('cast', 13)} 投屏</button>
                <button class="d-vid-chip" data-action="open-modal" data-modal="tv-lines">${icon('layers', 13)} 线路</button>
                <button class="d-vid-chip" data-action="enter-fullscreen" title="全屏看台 (F)">${icon('fullscreen', 13)} 全屏</button>
              </div>
            </div>
            ${p.phase === 'error' ? `
              <div style="text-align:center">
                <div style="font-size:13px;margin-bottom:8px">${esc(p.errorMsg || '频道信号暂时中断（不会覆盖上次成功记录）')}</div>
                <button class="d-btn is-sm is-accent" data-action="tv-retry">重连信号</button>
              </div>
            ` : '<div></div>'}
            <div class="d-vid-row">
              <div>
                <div style="font-size:16px;font-weight:700">${esc(curCh?.name || '')}</div>
                <div style="font-size:12px;opacity:0.86">${curCh?.epg?.current ? `正在播出：${esc(curCh.epg.current.title)} (${curCh.epg.current.start}–${curCh.epg.current.end})` : '暂无 EPG 节目单（不影响正常看台）'}</div>
              </div>
              <span class="d-vid-chip tabular" id="d-inline-telemetry">${esc(tel || '连接中…')}</span>
            </div>
          </div>
        </div>

        <div class="d-panel lg-slab" style="display:flex;flex-direction:column;gap:12px;padding:15px 18px;flex:1">
          <div style="min-width:0">
            <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap">
              <div style="display:flex;align-items:center;gap:8px;min-width:0">
                <span class="d-status-tag is-ok">正在播出</span>
                <strong style="font-size:15px;line-height:1.35;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${curCh?.epg?.current ? esc(curCh.epg.current.title) : esc(curCh?.name || '')}</strong>
              </div>
              <span class="tabular" style="font-size:11.5px;color:var(--text-muted)">${curCh?.epg?.current ? `${curCh.epg.current.start} – ${curCh.epg.current.end}` : '实时信号'}</span>
            </div>
            ${curCh?.epg?.current ? `<div class="d-tv-epg-bar"><div class="d-tv-epg-bar-fill" style="width:62%"></div></div>` : ''}
            <div class="d-epg-schedule">
              ${curCh?.epg?.current ? `
                <div class="d-epg-slot is-now">
                  <span style="font-weight:650;color:var(--accent-fg)">当前 · ${esc(curCh.epg.current.title)}</span>
                  <span class="tabular" style="color:var(--text-muted)">${curCh.epg.current.start}–${curCh.epg.current.end}</span>
                </div>
              ` : `
                <div class="d-epg-slot is-now">
                  <span style="font-weight:650;color:var(--accent-fg)">${esc(curCh?.name || '实时频道')} · 暂无 XMLTV 节目单（不影响观看）</span>
                  <span style="color:var(--text-muted)">实时流</span>
                </div>
              `}
              ${curCh?.epg?.next ? `
                <div class="d-epg-slot">
                  <span style="color:var(--text-secondary)">下档 · ${esc(curCh.epg.next.title)}</span>
                  <span class="tabular" style="color:var(--text-muted)">${curCh.epg.next.start}–${curCh.epg.next.end}</span>
                </div>
              ` : ''}
              <div class="d-epg-slot">
                <span style="color:var(--text-muted);min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap">当前信号源：${esc(playSource.name.replace(/（.*）/, ''))} · 电视模式无弹幕 · 0–9 直选台</span>
                <span class="tabular" style="color:var(--accent-fg);font-weight:600;white-space:nowrap;flex-shrink:0">${curCh?.lines?.length || 1} 条备线</span>
              </div>
            </div>
          </div>

          <div style="display:flex;align-items:center;justify-content:space-between;gap:10px;flex-wrap:wrap;padding-top:10px;border-top:1px solid var(--border-subtle)">
            <div style="display:flex;align-items:center;gap:8px">
              <button class="d-icon-btn" style="width:30px;height:30px" data-action="player-toggle-mute" title="静音 (M)">${icon(p.muted ? 'mute' : 'volume', 14)}</button>
              <input class="d-vol-slider" type="range" min="0" max="100" value="${p.muted ? 0 : p.volume}" data-range-action="set-volume" aria-label="音量" />
            </div>
            <div style="display:flex;gap:7px;align-items:center;flex-wrap:wrap">
              <button class="d-btn is-sm" data-action="tv-step" data-delta="-1">${icon('prev', 13)} 上一台</button>
              <button class="d-btn is-sm" data-action="tv-step" data-delta="1">下一台 ${icon('next', 13)}</button>
              <button class="d-btn is-sm is-accent" data-action="enter-fullscreen">${icon('fullscreen', 13)} 全屏 (F)</button>
            </div>
          </div>

          ${curCh?.lines?.length ? `
            <div style="display:flex;align-items:center;gap:7px;flex-wrap:wrap;padding-top:10px;border-top:1px solid var(--border-subtle)">
              <span style="font-size:11.5px;font-weight:700;color:var(--text-muted)">信号线：</span>
              ${curCh.lines.map((l) => `<button class="d-btn is-sm ${l.id === ui.tvLineId ? 'is-selected' : ''}" data-action="tv-pick-line" data-line-id="${l.id}">${esc(l.name)}</button>`).join('')}
            </div>
          ` : ''}
        </div>
      </div>

      <aside class="d-tv-pane lg-slab">
        <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:8px">
          <strong id="d-tv-filter-title" style="font-size:13px">${filterQ ? `过滤结果 (${visibleChannels.length})` : `${esc(selGroup.name)} (${selGroup.channels.length})`}</strong>
          <span class="d-kbd">0–9</span>
        </div>
        <input id="d-tv-filter" class="d-input" style="height:32px;margin-bottom:8px;font-size:12px" type="search" value="${esc(ui.tvFilterQuery || '')}" placeholder="输入台名或频道号筛选…" autocomplete="off" />
        <div class="d-tv-scroll" id="d-tv-ch-list">
          ${visibleChannels.map((ch) => `
            <button class="d-ch-row ${ch.id === ui.tvChannelId ? 'is-active' : ''}" data-action="tv-select-channel" data-source-id="${selSource.id}" data-group-id="${ch.groupId || selGroup.id}" data-channel-id="${ch.id}">
              <span class="d-ch-num tabular">${esc(ch.number)}</span>
              <span class="d-ch-logo">${esc(ch.logoText || 'TV')}</span>
              <div style="min-width:0;flex:1">
                <div style="font-size:13px;font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(ch.name)}</div>
                <div style="font-size:11px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${ch.epg?.current ? esc(ch.epg.current.title) : '暂无节目单'}</div>
              </div>
              <span class="tabular" style="font-size:11px;color:var(--text-muted)">${ch.lines.length}线</span>
            </button>
          `).join('')}
        </div>
      </aside>
    </div>
  `;
}

// ==================== 6. 全站搜源 (资料库在上，多站点播片源比对工作台在下!) ====================
export function renderSearchDesktop(app) {
  const { ui, store } = app;
  const q = ui.searchQuery || '';
  const st = ui.searchState;
  const selEntry = ui.searchSelectedEntryId ? findSourceEntryById(ui.searchSelectedEntryId) : null;
  const selLine = selEntry ? (selEntry.lines.find((l) => l.id === ui.searchSelectedLineId) || selEntry.lines[0]) : null;
  const metaHits = [...(ui.searchMetaTmdb || []), ...(ui.searchMetaBgm || [])];

  return `
    <div style="display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;margin-bottom:14px">
      <div style="display:flex;gap:8px;flex-wrap:wrap">
        <span style="font-size:12px;color:var(--text-muted);align-self:center">快捷演示词：</span>
        <button class="d-btn is-sm" data-action="quick-search" data-q="潮汐之镜">潮汐之镜（多站+慢站后到）</button>
        <button class="d-btn is-sm" data-action="quick-search" data-q="星穹观测部">星穹观测部</button>
        <button class="d-btn is-sm" data-action="quick-search" data-q="城南旧事">竖屏短剧（无资料库）</button>
        <button class="d-btn is-sm" data-action="quick-search" data-q="Frieren">冷门原名（Frieren）</button>
      </div>
      ${!store.state.sourcePack ? `<button class="d-btn is-sm is-accent" data-action="open-modal" data-modal="pack-config">安装演示源包并续搜</button>` : ''}
    </div>

    <!-- 1. METADATA LIBRARY FIRST (Adaptive Full-Width Banner on Single Hit -> Zero 72% Void!) -->
    ${q.trim() && metaHits.length ? (() => {
      const single = metaHits.length === 1;
      return `
        <div class="d-sec-head" style="margin:2px 0 10px">
          <h3 class="d-sec-title"><i class="d-pip"></i>TMDB &amp; Bangumi 资料档案（${metaHits.length}）</h3>
          <span style="font-size:12px;color:var(--text-muted)">点击查看演职人员与完整档案，下方三栏工作台实时比对各站点片源</span>
        </div>
        <div class="d-meta-strip ${single ? 'is-single' : ''}">
          ${metaHits.map((w) => {
            const isFav = store.isWorkFavorite(w.id);
            return `
              <div class="d-meta-card lg-slab d-glint ${single ? 'is-banner' : ''}" role="button" tabindex="0" data-action="open-work" data-work-id="${w.id}" data-ctx-type="work" data-ctx-id="${w.id}" data-ctx-title="${esc(w.title)}">
                <div class="d-meta-poster">
                  ${w.poster
                    ? `<img src="${esc(w.poster)}" alt="" loading="lazy" />`
                    : `<div style="width:100%;height:100%;display:flex;align-items:center;justify-content:center;font-size:10px;color:var(--text-muted)">无图</div>`}
                </div>
                <div style="min-width:0;flex:1">
                  <div style="display:flex;align-items:center;gap:6px;flex-wrap:wrap">
                    <span class="d-status-tag is-info" style="font-size:10px;padding:1px 6px">${w.source === 'bangumi' ? 'Bangumi' : 'TMDB'}</span>
                    ${w.rating != null ? `<span class="tabular" style="font-size:12px;font-weight:700;color:var(--accent-fg)">★ ${w.rating.toFixed(1)}</span>` : ''}
                    <span class="tabular" style="font-size:11.5px;color:var(--text-muted)">${esc(w.year || '')}${w.category ? ` · ${esc(w.category)}` : ''}${w.originLabel ? ` · ${esc(w.originLabel)}` : ''}</span>
                  </div>
                  <div style="margin-top:3px;font-size:${single ? '16px' : '13.5px'};font-weight:720;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(w.title)}${single && w.originalTitle ? `<span style="margin-left:8px;font-size:12px;font-weight:500;color:var(--text-muted)">${esc(w.originalTitle)}</span>` : ''}</div>
                  ${single
                    ? `<div class="d-meta-overview">${esc(w.synopsis || w.overview || '点击进入演职员与完整发行资料档案。')}</div>`
                    : `<div style="margin-top:2px;font-size:11px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc((w.genreLabels || w.tags || []).slice(0, 3).join(' / '))}</div>`}
                </div>
                ${single ? `
                  <div style="display:flex;gap:8px;flex-shrink:0">
                    <button class="d-btn is-sm is-accent" data-action="open-work" data-work-id="${w.id}">查看演职档案</button>
                    <button class="d-btn is-sm ${isFav ? 'is-selected' : ''}" data-action="toggle-work-fav" data-work-id="${w.id}">${icon(isFav ? 'heartFilled' : 'heart', 13)} ${isFav ? '已收藏' : '收藏'}</button>
                  </div>
                ` : ''}
              </div>
            `;
          }).join('')}
        </div>
      `;
    })() : ''}

    <!-- 2. 3-COLUMN MASTER-LIST-STICKY-INSPECTOR VOD COMPARISON WORKBENCH BELOW METADATA -->
    ${st ? (() => {
      const visibleRows = st.aggregated.filter((row) => !ui.searchSiteFilter || row.entry.siteId === ui.searchSiteFilter);
      const activeEntry = selEntry || visibleRows[0]?.entry || null;
      const activeLine = activeEntry ? (activeEntry.lines.find((l) => l.id === ui.searchSelectedLineId) || activeEntry.lines[0]) : null;
      const needsSeasonAuth = Boolean(activeLine?.wholeSeasonPlaceholder && store.state.panCreds[activeLine.panId]?.status !== 'valid');
      const paged = activeLine ? paginateEpisodes(activeLine.episodes || [], { chunkIdx: ui.searchEpChunkIdx ?? null, reverse: Boolean(ui.searchEpReverse), pageSize: 24 }) : null;
      const isActiveFav = activeEntry ? store.isSourceFavorite(activeEntry.entryId) : false;

      return `
        <div class="d-sec-head" style="margin:6px 0 10px">
          <h3 class="d-sec-title"><i class="d-pip"></i>全站片源三栏主从比对工作台（${st.aggregated.length} 条）</h3>
          <span style="font-size:12px;color:var(--accent-fg);font-weight:600">${st.done ? `全部 ${st.orderedSites.length} 个站点已返回 · 右侧粘性检视器随时选集` : '多站并发检索中…'}</span>
        </div>
        <div class="d-search-workbench">
          <!-- Col 1: Left Sticky Site Arrival Status Tree -->
          <aside class="d-live-tree lg-slab">
            <div style="display:flex;align-items:center;justify-content:space-between;padding:4px 8px 8px">
              <strong style="font-size:12.5px">站点并发到达</strong>
              <span class="d-status-tag ${st.done ? 'is-ok' : 'is-info'}">${st.done ? '完成' : '并发中'}</span>
            </div>
            <button class="d-nav-item ${!ui.searchSiteFilter ? 'is-active' : ''}" data-action="search-filter-site" data-site="">
              <span>全部命中站点</span>
              <span class="d-side-badge tabular">${st.aggregated.length}</span>
            </button>
            ${st.orderedSites.map((s) => `
              <button class="d-nav-item ${ui.searchSiteFilter === s.siteId ? 'is-active' : ''}" data-action="search-filter-site" data-site="${s.siteId}">
                <span style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(s.siteName)}</span>
                <span class="d-side-badge ${s.entries.length ? 'is-on' : ''} tabular">${s.status === 'loading' ? '…' : s.status === 'timeout' ? '超时' : `${s.entries.length}`}</span>
              </button>
            `).join('')}
          </aside>

          <!-- Col 2: Middle Multi-Site Source Cards -->
          <div style="min-width:0;display:flex;flex-direction:column;gap:8px">
            ${visibleRows.map((row) => {
              const it = row.entry;
              const active = activeEntry?.entryId === it.entryId;
              return `
                <button class="d-sheet-row" style="margin:0;padding:11px;${active ? 'border-color:var(--accent-solid);background:var(--accent-tint)' : ''}" data-action="search-pick-entry" data-entry-id="${it.entryId}" data-ctx-type="source" data-ctx-id="${it.entryId}" data-ctx-title="${esc(it.title)}">
                  <div style="width:104px;aspect-ratio:16/9;border-radius:10px;overflow:hidden;flex-shrink:0;background:#14161D">
                    ${it.cover
                      ? `<img src="${esc(it.cover)}" alt="" style="width:100%;height:100%;object-fit:cover;display:block" />`
                      : `<div style="width:100%;height:100%;display:flex;align-items:center;justify-content:center;font-size:11px;color:#FFF;padding:6px;text-align:center">${esc(it.siteName)}</div>`}
                  </div>
                  <div style="min-width:0;flex:1">
                    <div style="display:flex;align-items:center;gap:6px">
                      <span style="font-size:11px;font-weight:700;color:var(--accent-fg)">${esc(it.siteName)}</span>
                      ${row.matchScore >= 3 ? `<span class="d-status-tag is-ok">精准匹配</span>` : ''}
                      ${it.remarks ? `<span style="font-size:11px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(it.remarks)}</span>` : ''}
                    </div>
                    <div style="margin-top:3px;font-size:13.5px;font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(it.title)}</div>
                    <div style="margin-top:3px;font-size:11.5px;color:var(--text-muted)">${esc((it.lines || []).map((l) => (l.qualityTier || l.name) + (l.panId ? '·网盘' : '')).slice(0, 3).join(' · '))}</div>
                  </div>
                  ${icon('chevronRight', 15)}
                </button>
              `;
            }).join('')}
          </div>

          <!-- Col 3: Right Sticky Live Line & Paginated Episode Inspector (ZERO Vertical Hunting!) -->
          <aside class="d-search-inspector lg-slab" id="d-search-inspector-pane">
            ${activeEntry && activeLine ? `
              <div style="display:flex;align-items:flex-start;justify-content:space-between;gap:8px">
                <div style="min-width:0;flex:1">
                  <div style="font-size:11px;font-weight:700;color:var(--accent-fg)">${esc(activeEntry.siteName)} · 实时线路检视器</div>
                  <strong style="font-size:15px;display:block;margin-top:2px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(activeEntry.cleanTitle || activeEntry.title)}</strong>
                </div>
                <button class="d-btn is-sm ${isActiveFav ? 'is-selected' : ''}" data-action="toggle-source-fav" data-entry-id="${activeEntry.entryId}">
                  ${icon(isActiveFav ? 'heartFilled' : 'heart', 13)} ${isActiveFav ? '已藏' : '藏源'}
                </button>
              </div>

              <div>
                <div class="d-filter-label" style="margin-bottom:6px">片源线路（${activeEntry.lines.length} 条）</div>
                <div style="display:flex;flex-wrap:wrap;gap:6px">
                  ${activeEntry.lines.map((l) => `<button class="d-btn is-sm ${l.id === activeLine.id ? 'is-selected' : ''}" data-action="search-pick-line" data-line-id="${l.id}">${esc(l.name)}${l.panId ? ' · 网盘' : ''}</button>`).join('')}
                </div>
              </div>

              ${needsSeasonAuth ? `
                <div class="d-season-gate">
                  <div style="font-size:13px;font-weight:700;color:var(--accent-fg)">整季共享包 · 授权前仅显示占位</div>
                  <div style="font-size:12px;color:var(--text-secondary)">点击下方按钮扫码授权阿里云盘后，本检视器将原位展开全部真实集数。</div>
                  <button class="d-btn is-sm is-accent" data-action="vp-play" data-entry-id="${activeEntry.entryId}" data-line-id="${activeLine.id}" data-ep="1">${icon('cloud', 14)} 扫码授权阿里云盘展开选集</button>
                </div>
              ` : `
                <div>
                  <div class="d-ep-range-bar">
                    <span class="d-filter-label" style="margin:0">选集直播（共 ${paged.total} 集）</span>
                    ${paged.total > 4 ? `<button class="d-btn is-sm ${ui.searchEpReverse ? 'is-selected' : ''}" style="height:24px;padding:0 8px;font-size:11px" data-action="search-ep-toggle-reverse">${ui.searchEpReverse ? '倒序 ↓' : '正序 ↑'}</button>` : ''}
                  </div>
                  ${paged.paged ? `
                    <div style="display:flex;gap:5px;flex-wrap:wrap;margin-bottom:8px">
                      ${paged.groups.map((g) => `<button class="d-btn is-sm ${g.idx === paged.activeChunk ? 'is-selected' : ''}" style="height:25px;padding:0 9px;font-size:11px" data-action="search-ep-chunk" data-chunk-idx="${g.idx}">${g.label}</button>`).join('')}
                    </div>
                  ` : ''}
                  <div class="d-ep-grid">
                    ${paged.items.map((ep) => `<button class="d-ep-btn" data-action="vp-play" data-entry-id="${activeEntry.entryId}" data-line-id="${activeLine.id}" data-ep="${ep.ep}">${esc(ep.label)}</button>`).join('')}
                  </div>
                </div>
              `}
            ` : `<div style="padding:28px 10px;text-align:center;font-size:12.5px;color:var(--text-muted)">点击左侧任意片源条目，在此处实时检视线路并一键分段选集起播。</div>`}
          </aside>
        </div>
      `;
    })() : !q.trim() ? `<div class="d-panel lg-slab" style="padding:40px;text-align:center;color:var(--text-muted)">按 <span class="d-kbd">Ctrl+K</span> 唤起居中命令面板，或点击上方演示词体验「资料库置顶 + 三栏粘性主从比对工作台」。</div>` : ''}
  `;
}

// ==================== 7. 收藏与历史 ====================
export function renderLibraryDesktop(app) {
  const { store, ui } = app;
  const tab = ui.libraryTab || 'works';
  const workFavs = store.state.workFavorites.map((f) => findWorkById(f.workId || f)).filter(Boolean);
  const srcFavs = store.state.sourceFavorites;
  const hist = store.state.history;

  return `
    <div style="display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:16px">
      <div class="d-seg">
        <button class="d-seg-btn ${tab === 'works' ? 'is-active' : ''}" data-action="lib-tab" data-tab="works">作品收藏 (${workFavs.length})</button>
        <button class="d-seg-btn ${tab === 'sources' ? 'is-active' : ''}" data-action="lib-tab" data-tab="sources">片源收藏 (${srcFavs.length})</button>
        <button class="d-seg-btn ${tab === 'history' ? 'is-active' : ''}" data-action="lib-tab" data-tab="history">播放历史 (${hist.length})</button>
      </div>
      ${tab === 'history' && hist.length ? `<button class="d-btn is-sm" data-action="open-modal" data-modal="confirm-clear-history">${icon('trash', 13)} 清空全部历史（保留收藏）</button>` : ''}
    </div>

    ${tab === 'works'
      ? workFavs.length
        ? `<div class="d-poster-grid">${workFavs.map((w) => renderPosterCard(w, store)).join('')}</div>`
        : `<div class="d-panel lg-slab" style="padding:36px;text-align:center;color:var(--text-muted)">暂无作品收藏</div>`
      : tab === 'sources'
        ? srcFavs.length
          ? `<div class="d-inset-group lg-slab">${srcFavs.map((s) => `
              <div class="d-inset-row" style="cursor:default">
                <div style="min-width:0;flex:1;cursor:pointer" data-action="${s.broken ? 'search-for-work' : 'open-vod-picker'}" data-entry-id="${s.entryId}" data-query="${esc((s.title || '').replace(/（.*）/, ''))}">
                  <div style="font-size:14px;font-weight:650">${esc(s.title)}</div>
                  <div style="font-size:12px;color:var(--text-muted)">${esc(s.siteName)} · ${s.broken ? '原站条目已失效，点击重新全站搜索' : '站点独立片源收藏'}</div>
                </div>
                <div style="display:flex;gap:6px;align-items:center">
                  <button class="d-btn is-sm ${s.broken ? '' : 'is-accent'}" data-action="${s.broken ? 'search-for-work' : 'open-vod-picker'}" data-entry-id="${s.entryId}" data-query="${esc((s.title || '').replace(/（.*）/, ''))}">${s.broken ? '重搜片源' : '选集播放'}</button>
                  <button class="d-icon-btn" data-action="remove-source-fav" data-entry-id="${s.entryId}" title="取消收藏">${icon('trash', 14)}</button>
                </div>
              </div>
            `).join('')}</div>`
          : `<div class="d-panel lg-slab" style="padding:36px;text-align:center;color:var(--text-muted)">暂无片源收藏</div>`
        : hist.length
          ? `<div class="d-inset-group lg-slab">${hist.map((h) => `
              <div class="d-inset-row" style="cursor:default" data-ctx-type="history" data-ctx-id="${esc(h.key)}" data-ctx-title="${esc(h.title)}">
                <div style="min-width:0;flex:1;cursor:pointer" data-action="resume-history" data-history-key="${esc(h.key)}">
                  <div style="font-size:14px;font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(h.title)}</div>
                  <div style="font-size:12px;color:var(--text-muted)" class="tabular">${esc(h.siteName)} · ${esc(h.epLabel)} · ${formatTime(h.positionSec)} / ${formatTime(h.durationSec)}</div>
                </div>
                <button class="d-icon-btn" data-action="del-history" data-history-key="${esc(h.key)}" title="删除此条">${icon('trash', 14)}</button>
              </div>
            `).join('')}</div>`
          : `<div class="d-panel lg-slab" style="padding:36px;text-align:center;color:var(--text-muted)">暂无播放历史</div>`}
  `;
}

// ==================== 8. 设置 (TRUE MACOS 27 SYSTEM SETTINGS — ZERO BOX-IN-BOX, INLINE EDITORS, REAL SWITCH MOTION!) ====================
export function renderSettingsDesktop(app) {
  const { store, ui } = app;
  const tab = ui.settingsTab || 'general';
  const theme = store.state.theme;
  const recvOn = store.state.cast.receiverEnabled;

  const navItems = [
    { id: 'general', label: '外观与播放', ic: 'sun', color: '#E5A93C' },
    { id: 'sources', label: '资料源与源包', ic: 'layers', color: '#F25590' },
    { id: 'iptv', label: '电视订阅源', ic: 'tv', color: '#1DB99C' },
    { id: 'pan', label: '九大网盘管理', ic: 'folder', color: '#D97706' },
    { id: 'cast', label: '投屏与桌面接收', ic: 'cast', color: '#F04A36' },
    { id: 'reset', label: '快捷键与演示', ic: 'settings', color: '#64748B' },
  ];

  let pane = '';
  if (tab === 'general') {
    pane = `
      <div class="d-set-brand lg-slab">
        <img src="${brandIconSrc(theme, 'transparent')}" alt="Irisoptic" />
        <div style="min-width:0;flex:1">
          <div style="font-size:17px;font-weight:750">Irisoptic for Windows</div>
          <div style="margin-top:2px;font-size:12px;color:var(--text-muted)">Apple Liquid Glass 桌面影院 · TMDB ${store.state.tmdb.apiKey ? '已就绪' : '待配置'} · ${store.state.tvSources.length} 个电视订阅源</div>
        </div>
        <span class="d-status-tag is-ok">桌面工作台</span>
      </div>

      <div class="d-inset-label" style="margin-top:0">主题外观</div>
      <div class="d-theme-previews">
        <button class="d-theme-card ${theme === 'dark' ? 'is-selected' : ''}" data-action="set-theme" data-val="dark">
          <div class="d-theme-win is-dark"><div class="d-theme-win-side"></div><div class="d-theme-win-main"></div></div>
          <div style="display:flex;align-items:center;justify-content:space-between;padding:0 2px">
            <strong style="font-size:13px">影院曜石深色</strong>
            <span class="d-status-tag ${theme === 'dark' ? 'is-ok' : 'is-info'}">${theme === 'dark' ? '使用中' : '切换'}</span>
          </div>
        </button>
        <button class="d-theme-card ${theme === 'light' ? 'is-selected' : ''}" data-action="set-theme" data-val="light">
          <div class="d-theme-win is-light"><div class="d-theme-win-side"></div><div class="d-theme-win-main"></div></div>
          <div style="display:flex;align-items:center;justify-content:space-between;padding:0 2px">
            <strong style="font-size:13px">暖瓷光学浅色</strong>
            <span class="d-status-tag ${theme === 'light' ? 'is-ok' : 'is-info'}">${theme === 'light' ? '使用中' : '切换'}</span>
          </div>
        </button>
      </div>

      <div class="d-inset-label">播放与交互行为</div>
      <div class="d-inset-group lg-slab">
        <button class="d-inset-row" data-action="toggle-reduced-motion">
          <span class="d-set-ic" style="background:#6366F1">${icon('sun', 14)}</span>
          <div style="flex:1"><div style="font-size:13.5px;font-weight:600">减少动态效果</div><div style="font-size:12px;color:var(--text-muted)">减弱窗口、抽屉与卡片弹性过渡</div></div>
          <span class="d-switch ${store.state.reducedMotion ? 'is-on' : ''}"></span>
        </button>
        <button class="d-inset-row" data-action="toggle-auto-next">
          <span class="d-set-ic" style="background:#E5A93C">${icon('next', 14)}</span>
          <div style="flex:1"><div style="font-size:13.5px;font-weight:600">点播自动连播下一集</div><div style="font-size:12px;color:var(--text-muted)">本机持久化设置，下集起播后更新历史</div></div>
          <span class="d-switch ${store.state.autoNextEpisode ? 'is-on' : ''}"></span>
        </button>
        <button class="d-inset-row" data-action="toggle-stats-always">
          <span class="d-set-ic" style="background:#1DB99C">${icon('stats', 14)}</span>
          <div style="flex:1"><div style="font-size:13.5px;font-weight:600">播放器指标常显</div><div style="font-size:12px;color:var(--text-muted)">单行展示真实解码分辨率与 3s 滚动网速</div></div>
          <span class="d-switch ${store.state.statsAlwaysOn ? 'is-on' : ''}"></span>
        </button>
      </div>
    `;
  } else if (tab === 'sources') {
    pane = `
      <div class="d-inset-label" style="margin-top:0">TMDB 资料源（API 与图片地址独立配置）</div>
      <form class="d-panel lg-slab" style="margin-bottom:16px" data-form-action="save-tmdb">
        <div style="display:grid;grid-template-columns:1fr 1fr;gap:10px;margin-bottom:10px">
          <div><div class="d-filter-label">TMDB API Key</div><input class="d-input" style="width:100%" name="apiKey" value="${esc(store.state.tmdb.apiKey)}" placeholder="输入你的 API Key" /></div>
          <div><div class="d-filter-label">默认发行地区</div><input class="d-input" style="width:100%" name="defaultRegion" value="${esc(store.state.tmdb.defaultRegion)}" placeholder="CN / JP / US" /></div>
          <div><div class="d-filter-label">API 加速地址</div><input class="d-input" style="width:100%" name="apiBase" value="${esc(store.state.tmdb.apiBase)}" /></div>
          <div><div class="d-filter-label">图片加速地址</div><input class="d-input" style="width:100%" name="imageBase" value="${esc(store.state.tmdb.imageBase)}" /></div>
        </div>
        <div style="display:flex;gap:8px;justify-content:flex-end">
          <button type="button" class="d-btn is-sm" data-action="save-tmdb-demo">载入演示 Key</button>
          <button type="submit" class="d-btn is-sm is-accent">保存 TMDB 配置</button>
        </div>
      </form>

      <div class="d-inset-label">Bangumi 番剧加速源 &amp; 单活动点播源包</div>
      <div style="display:grid;grid-template-columns:1fr 1fr;gap:12px">
        <form class="d-panel lg-slab" data-form-action="save-bgm">
          <div style="font-size:13.5px;font-weight:700;margin-bottom:8px">Bangumi 加速镜像</div>
          <input class="d-input" style="width:100%;margin-bottom:10px" name="accelBase" value="${esc(store.state.bangumi.accelBase)}" />
          <button type="submit" class="d-btn is-sm is-accent">保存镜像地址</button>
        </form>
        <form class="d-panel lg-slab" data-form-action="save-pack">
          <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px">
            <strong style="font-size:13.5px">单活动点播源包</strong>
            <span class="d-status-tag ${store.state.sourcePack ? 'is-ok' : 'is-warn'}">${store.state.sourcePack ? '已激活' : '未安装'}</span>
          </div>
          <input class="d-input" style="width:100%;margin-bottom:10px" name="url" value="${esc(store.state.sourcePack?.url || 'https://demo.irisoptic.local/source-pack/v1/manifest.json')}" />
          <button type="submit" class="d-btn is-sm is-accent">安装 / 替换源包</button>
        </form>
      </div>
    `;
  } else if (tab === 'iptv') {
    pane = `
      <div class="d-inset-label" style="margin-top:0">已订阅电视源（${store.state.tvSources.length} 个 · 手动刷新与坏源保护）</div>
      <div class="d-inset-group lg-slab" style="margin-bottom:16px">
        ${store.state.tvSources.map((s) => `
          <div class="d-inset-row" style="cursor:default">
            <span class="d-set-ic" style="background:#1DB99C">${icon('tv', 14)}</span>
            <div style="min-width:0;flex:1">
              <div style="font-size:13.5px;font-weight:650">${esc(s.name)}</div>
              <div style="font-size:11.5px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(s.url)} · 更新 ${esc(s.lastRefreshed || '刚刚')}</div>
            </div>
            <button class="d-btn is-sm" data-action="tv-refresh-source" data-source-id="${s.id}">手动刷新</button>
            <button class="d-btn is-sm" data-action="tv-sim-fail" data-source-id="${s.id}">模拟坏源</button>
          </div>
        `).join('')}
      </div>
      <form class="d-panel lg-slab" data-form-action="add-tv-source">
        <div style="font-size:13.5px;font-weight:700;margin-bottom:10px">添加新 M3U / TVBox 订阅源</div>
        <div style="display:grid;grid-template-columns:1fr 1.6fr auto;gap:8px">
          <input class="d-input" name="name" placeholder="订阅源名称（如：客厅组播源）" />
          <input class="d-input" name="url" placeholder="https://example.com/iptv.m3u" />
          <button type="submit" class="d-btn is-accent">添加</button>
        </div>
      </form>
    `;
  } else if (tab === 'pan') {
    pane = `
      <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:12px;flex-wrap:wrap;gap:8px">
        <div class="d-inset-label" style="margin:0">九大网盘本机凭据与 IrisopticTemp 副本清理</div>
        <span style="font-size:12px;color:var(--text-muted)">「清凭据」与「清 IrisopticTemp 副本」严格分离</span>
      </div>
      <div class="d-inset-group lg-slab">
        ${PAN_PROVIDERS.map((p) => {
          const c = store.state.panCreds[p.id] || { status: 'none', tempFilesCount: 0 };
          return `
            <div class="d-inset-row" style="cursor:default">
              <span class="d-set-ic" style="background:${c.status === 'valid' ? '#15803D' : '#475569'}">${icon('folder', 14)}</span>
              <div style="min-width:0;flex:1">
                <div style="display:flex;align-items:center;gap:8px">
                  <strong style="font-size:13.5px">${esc(p.name)}</strong>
                  <span class="d-status-tag ${c.status === 'valid' ? 'is-ok' : 'is-info'}">${c.status === 'valid' ? '已授权' : '未登录'}</span>
                </div>
                <div style="margin-top:2px;font-size:11.5px;color:var(--text-muted)">${esc(c.accountLabel || (p.methodLabels || []).join(' / '))}</div>
              </div>
              <div style="display:flex;gap:6px;flex-shrink:0">
                <button class="d-btn is-sm is-accent" data-action="open-pan-auth" data-pan-id="${p.id}">${c.status === 'valid' ? '重登' : '授权'}</button>
                ${c.status === 'valid' ? `<button class="d-btn is-sm" data-action="pan-clear" data-pan-id="${p.id}">清凭据</button>` : ''}
                ${c.tempFilesCount > 0 ? `<button class="d-btn is-sm" data-action="pan-clean-temp" data-pan-id="${p.id}">清副本(${c.tempFilesCount})</button>` : ''}
              </div>
            </div>
          `;
        }).join('')}
      </div>
    `;
  } else if (tab === 'cast') {
    pane = `
      <div class="d-inset-label" style="margin-top:0">Windows 桌面投屏接收端</div>
      <div class="d-inset-group lg-slab" style="margin-bottom:14px">
        <button class="d-inset-row" data-action="toggle-receiver">
          <span class="d-set-ic" style="background:#F04A36">${icon('cast', 14)}</span>
          <div style="flex:1">
            <div style="font-size:13.5px;font-weight:650">允许局域网手机投屏到本机 Windows</div>
            <div style="font-size:12px;color:var(--text-muted)">开启后本机将作为 Irisoptic Desktop 接收端出现在局域网设备列表中</div>
          </div>
          <span class="d-switch ${recvOn ? 'is-on' : ''}"></span>
        </button>
      </div>
      <div class="d-panel lg-slab">
        <div style="font-size:13.5px;font-weight:700;margin-bottom:10px">桌面接收接管联调演示</div>
        <div style="display:flex;gap:10px;flex-wrap:wrap">
          <button class="d-btn is-accent" data-action="sim-incoming-cast">${icon('cast', 14)} 模拟手机点播投屏接管本机</button>
          <button class="d-btn" data-action="sim-incoming-tv">${icon('tv', 14)} 模拟手机电视频道投屏接管</button>
        </div>
      </div>
    `;
  } else {
    pane = `
      <div class="d-inset-label" style="margin-top:0">桌面快捷键与状态复位</div>
      <div class="d-panel lg-slab">
        <div style="display:flex;gap:10px;flex-wrap:wrap;margin-bottom:14px">
          <button class="d-btn" data-action="open-modal" data-modal="shortcuts">查看全部桌面快捷键 (?)</button>
          <button class="d-btn" data-action="preset-fresh">重置为空白初次状态</button>
          <button class="d-btn is-accent" data-action="preset-demo">恢复完整演示数据</button>
        </div>
        <p style="margin:0;font-size:12.5px;line-height:1.65;color:var(--text-muted)">空白初次状态会清空 TMDB Key、点播源包、电视订阅源与历史，用于验证冷启动引导与安装源包后自动续搜逻辑。</p>
      </div>
    `;
  }

  return `
    <div class="d-settings-layout">
      <nav class="d-settings-nav lg-slab">
        ${navItems.map((it) => `
          <button class="d-nav-item ${tab === it.id ? 'is-active' : ''}" data-action="settings-tab" data-tab="${it.id}">
            <span class="d-set-ic" style="width:24px;height:24px;border-radius:7px;background:${it.color}">${icon(it.ic, 13)}</span>
            <span>${it.label}</span>
          </button>
        `).join('')}
      </nav>
      <div class="d-pane-enter" style="min-width:0">${pane}</div>
    </div>
  `;
}
