/**
 * Irisoptic Mobile & Tablet — Native Touch Views (Phone Portrait + Tablet Split-View)
 * Zero responsive TV clones: every view is crafted for thumb ergonomics, vertical scroll,
 * touch sheets, soft keyboard safety, and tablet 2-pane reading/watching density.
 */

import {
  DRAMA_ITEMS,
  ANIME_ITEMS,
  PEOPLE,
  ANIME_WEEKDAYS,
  TMDB_DISCOVER_FILTERS,
  ANIME_DISCOVER_FILTERS,
  findWorkById,
  matchSuggestions,
} from '../../shared/data/catalog.js';
import { LIVE_PLATFORMS, DEFERRED_LIVE_PLATFORMS, LIVE_ROOMS, findLiveRoomById, flattenSourceChannels } from '../../shared/data/live_tv.js';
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
  const out = [];
  if (st.decodedRes) out.push(st.decodedRes);
  else if (st.qualityTier) out.push(st.qualityTier);
  if (st.lineName) out.push(st.lineName);
  if (st.downloadSpeedLabel) out.push(st.downloadSpeedLabel);
  return out.join(' · ');
}

const PLAT_BADGES = {
  bilibili: { color: '#FB7299', mark: 'B' },
  douyu: { color: '#FF7849', mark: '斗' },
  huya: { color: '#F5A623', mark: '虎' },
  twitch: { color: '#A970FF', mark: 'Tw' },
  kick: { color: '#22C55E', mark: 'K' },
  twitcasting: { color: '#38BDF8', mark: 'TC' },
};

function renderPosterCard(item, rankNum = null) {
  const rankCls = rankNum === 1 ? 'is-top1' : rankNum === 2 ? 'is-top2' : rankNum === 3 ? 'is-top3' : '';
  return `
    <button class="m-poster-card" data-action="open-work" data-work-id="${item.id}">
      <div class="m-poster-art">
        ${item.poster
          ? `<img src="${esc(item.poster)}" alt="" loading="lazy" />`
          : `<div style="width:100%;height:100%;background:linear-gradient(155deg,rgba(229,169,60,0.16),rgba(24,26,34,0.92));display:flex;flex-direction:column;align-items:center;justify-content:center;gap:6px;padding:10px;text-align:center;font-size:11.5px;font-weight:650;color:rgba(255,255,255,0.82)">${icon('drama', 20)}<span>${esc(item.title)}</span></div>`}
        ${rankNum ? `<span class="m-rank-badge ${rankCls} tabular">#${rankNum}</span>` : ''}
        ${item.rating ? `<span class="m-badge-tr tabular">★ ${item.rating.toFixed(1)}</span>` : ''}
      </div>
      <div class="m-card-title">${esc(item.title)}</div>
      <div class="m-card-sub">${esc(item.year || '')} · ${esc((item.genreLabels || item.tags || item.genres || []).slice(0, 2).join('/'))}</div>
    </button>
  `;
}

// ==================== 1. 追剧 (MOBILE VERTICAL CINEMA + TABLET WIDE) ====================
export function renderDramaMobile(app) {
  const { store } = app;
  if (!store.state.tmdb.apiKey) {
    return `
      <div class="m-info-card lg-slab" style="margin-top:20px;padding:24px">
        <h2 style="margin:0 0 8px;font-size:20px">配置 TMDB 资料源</h2>
        <p style="margin:0 0 18px;font-size:14px;line-height:1.6;color:var(--text-secondary)">
          追剧首页需要你自备的 TMDB API Key（支持分别配置 API 与图片加速地址）。未配置时仍可切换至追番、直播、电视或全站片源搜索。
        </p>
        <div style="display:flex;gap:10px;flex-wrap:wrap">
          <button class="m-btn is-accent" data-action="save-tmdb-demo">一键载入演示 Key</button>
          <button class="m-btn" data-action="open-sheet" data-sheet="tmdb-config">手动配置地址</button>
        </div>
      </div>
    `;
  }

  const heroPool = DRAMA_ITEMS.slice(0, 4);
  const heroIdx = (app.ui.dramaHeroIdx || 0) % heroPool.length;
  const hero = heroPool[heroIdx];
  const history = store.getContinueWatching('drama');
  const latestRec = history.find((h) => h.workId === hero.id);
  const series = DRAMA_ITEMS.filter((d) => d.category === '剧集');
  const movies = DRAMA_ITEMS.filter((d) => d.category === '电影');
  const docs = DRAMA_ITEMS.filter((d) => d.category === '纪录片' || d.category === '综艺');

  return `
    <div class="m-hero-card" data-swipe-hero="drama">
      <img class="m-hero-img" src="${esc(app.ui.form === 'phone' ? hero.poster : hero.backdrop)}" alt="" />
      <div class="m-hero-scrim"></div>
      <div class="m-hero-body">
        <div class="m-hero-kicker">${esc(hero.originalTitle || 'FEATURED')}</div>
        <h2 class="m-hero-title">${esc(hero.title)}</h2>
        <div class="m-hero-meta tabular">★ ${hero.rating.toFixed(1)} · ${hero.year} · ${esc((hero.genreLabels || hero.genres || []).join(' / '))} · ${esc(hero.statusLabel || '')}</div>
        <div style="display:flex;gap:8px;flex-wrap:wrap">
          ${latestRec
            ? `<button class="m-btn is-primary" data-action="resume-history" data-history-key="${esc(latestRec.key)}">${icon('play', 15)} 继续观看 · ${esc(latestRec.epLabel)}</button>`
            : `<button class="m-btn is-primary" data-action="search-for-work" data-query="${esc(hero.title)}">${icon('search', 15)} 全站搜片源</button>`}
          <button class="m-btn" style="background:rgba(255,255,255,0.20);color:#FFFFFF" data-action="open-work" data-work-id="${hero.id}">影片档案</button>
          <button class="m-btn" style="background:rgba(255,255,255,0.16);color:#FFFFFF" data-action="open-route" data-route="discover">${icon('filter', 14)} 筛选</button>
        </div>
      </div>
    </div>
    <div class="m-hero-dots" aria-label="切换推荐焦点">
      ${heroPool.map((it, idx) => `<button class="m-hero-dot ${idx === heroIdx ? 'is-active' : ''}" data-action="drama-hero-dot" data-idx="${idx}" title="${esc(it.title)}"></button>`).join('')}
    </div>

    <div class="m-pill-row" style="margin-top:14px">
      <button class="m-btn is-sm" data-action="open-discover-preset" data-media="tv">剧集片库</button>
      <button class="m-btn is-sm" data-action="open-discover-preset" data-media="movie">电影片库</button>
      <button class="m-btn is-sm" data-action="open-discover-preset" data-media="tv" data-genre="documentary">纪录片</button>
      <button class="m-btn is-sm" data-action="open-discover-preset" data-media="tv" data-genre="variety">综艺</button>
      <button class="m-btn is-sm" data-action="open-sheet" data-sheet="local-file">${icon('folder', 13)} 本地视频</button>
    </div>

    ${history.length ? `
      <div class="m-sec-head">
        <h3 class="m-sec-title"><i class="m-pip"></i>继续观看</h3>
        <button class="m-sec-link" data-action="open-route" data-route="library">全部历史 ${icon('chevronRight', 14)}</button>
      </div>
      <div class="m-rail">
        ${history.map((h) => {
          const pct = h.durationSec > 0 ? Math.min(100, Math.round((h.positionSec / h.durationSec) * 100)) : 20;
          return `
            <button class="m-wide-card" data-action="resume-history" data-history-key="${esc(h.key)}">
              <div class="m-wide-art">
                ${h.cover
                  ? `<img src="${esc(h.cover)}" alt="" loading="lazy" />`
                  : `<div class="m-cw-fallback"><div class="m-cw-fallback-title">${esc(h.title)}</div></div>`}
                <span class="m-badge-tl">${esc(h.siteName)}</span>
                <div class="m-prog-track"><div class="m-prog-fill" style="width:${pct}%"></div></div>
              </div>
              <div class="m-card-title">${esc(h.title)}</div>
              <div class="m-card-sub tabular">${esc(h.epLabel)} · ${formatTime(h.positionSec)} / ${formatTime(h.durationSec)}</div>
            </button>
          `;
        }).join('')}
      </div>
    ` : ''}

    <div class="m-sec-head">
      <h3 class="m-sec-title"><i class="m-pip"></i>本周热播 TOP 榜</h3>
      <button class="m-sec-link" data-action="open-route" data-route="discover">全部筛选 ${icon('chevronRight', 14)}</button>
    </div>
    <div class="m-rail">${[...DRAMA_ITEMS].sort((a, b) => (b.popularity || 0) - (a.popularity || 0)).slice(0, 5).map((item, idx) => renderPosterCard(item, idx + 1)).join('')}</div>

    <div class="m-sec-head">
      <h3 class="m-sec-title"><i class="m-pip"></i>院线高分电影榜</h3>
      <button class="m-sec-link" data-action="open-discover-preset" data-media="movie">筛选电影 ${icon('chevronRight', 14)}</button>
    </div>
    <div class="m-rail">${movies.map((m, idx) => renderPosterCard(m, idx + 1)).join('')}</div>

    ${docs.length ? `
      <div class="m-sec-head">
        <h3 class="m-sec-title"><i class="m-pip"></i>口碑纪录片与综艺</h3>
        <button class="m-sec-link" data-action="open-discover-preset" data-media="tv" data-genre="documentary">更多 ${icon('chevronRight', 14)}</button>
      </div>
      <div class="m-rail">${docs.map((item) => renderPosterCard(item)).join('')}</div>
    ` : ''}
  `;
}

// ==================== 1b. 独立追剧分类筛选页 ====================
export function renderDiscoverMobile(app) {
  const d = app.ui.discover;
  const spec = d.mediaType === 'movie' ? TMDB_DISCOVER_FILTERS.movie : TMDB_DISCOVER_FILTERS.tv;
  const filtered = DRAMA_ITEMS.filter((it) => {
    if (d.mediaType === 'movie' && it.mediaType !== 'movie') return false;
    if (d.mediaType === 'tv' && it.mediaType !== 'tv') return false;
    if (d.genre !== 'all' && !(it.genres || []).includes(d.genre)) return false;
    if (d.originRegion !== 'all' && it.originRegion !== d.originRegion) return false;
    if (d.year !== '全部年份' && String(it.year) !== String(d.year)) return false;
    return true;
  }).sort((a, b) => (d.sort === 'vote_average.desc' ? (b.rating || 0) - (a.rating || 0) : d.sort?.includes('date') ? Number(b.year || 0) - Number(a.year || 0) : (b.popularity || 0) - (a.popularity || 0)));

  return `
    <div class="m-info-card lg-slab" style="margin-bottom:14px">
      <div class="m-pill-row" style="margin-bottom:10px">
        <button class="m-btn is-sm ${d.mediaType === 'tv' ? 'is-selected' : ''}" data-action="disc-set" data-field="mediaType" data-val="tv">剧集 / 纪录 / 综艺</button>
        <button class="m-btn is-sm ${d.mediaType === 'movie' ? 'is-selected' : ''}" data-action="disc-set" data-field="mediaType" data-val="movie">电影</button>
        <button class="m-btn is-sm" data-action="disc-reset">重置</button>
      </div>
      <div class="m-pill-row" style="margin-bottom:8px">
        ${spec.genres.map((g) => `<button class="m-btn is-sm ${String(d.genre) === String(g.id) ? 'is-selected' : ''}" data-action="disc-set" data-field="genre" data-val="${g.id}">${esc(g.label)}</button>`).join('')}
      </div>
      <div class="m-pill-row" style="margin-bottom:8px">
        ${(spec.originRegions || []).map((r) => `<button class="m-btn is-sm ${d.originRegion === r.id ? 'is-selected' : ''}" data-action="disc-set" data-field="originRegion" data-val="${r.id}">${esc(r.label)}</button>`).join('')}
      </div>
      <div class="m-pill-row" style="margin-bottom:8px">
        ${(spec.years || []).map((y) => `<button class="m-btn is-sm ${d.year === y ? 'is-selected' : ''}" data-action="disc-set" data-field="year" data-val="${y}">${esc(y)}</button>`).join('')}
      </div>
      <div class="m-pill-row">
        ${(spec.sorts || []).map((s) => `<button class="m-btn is-sm ${(d.sort || 'popularity.desc') === s.id ? 'is-selected' : ''}" data-action="disc-set" data-field="sort" data-val="${s.id}">${esc(s.label)}</button>`).join('')}
      </div>
    </div>

    <div class="m-sec-head" style="margin-top:4px">
      <h3 class="m-sec-title"><i class="m-pip"></i>筛选结果（${filtered.length}）</h3>
      <span style="font-size:12px;color:var(--text-muted)">默认地区 ${esc(app.store.state.tmdb.defaultRegion)} 独立保留</span>
    </div>

    ${filtered.length
      ? `<div class="m-poster-grid">${filtered.map((item) => renderPosterCard(item)).join('')}</div>`
      : `<div class="m-info-card lg-slab" style="text-align:center;padding:30px;color:var(--text-secondary)">当前组合暂无匹配作品，点击上方「重置」查看全部。</div>`}
  `;
}

// ==================== 2. 追番 (APPLE CALENDAR STRIP + OPTICAL VERTICAL TIMELINE + BANGUMI TOP RANKINGS!) ====================
export function renderAnimeMobile(app) {
  const { ui, store } = app;
  const activeDay = ui.animeWeekday;
  const weekOrder = ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'];
  const dayDates = { mon: '30', tue: '01', wed: '02', thu: '03', fri: '04', sat: '05', sun: '06' };
  const dayItems = ANIME_ITEMS.filter((a) => a.weekday === activeDay).sort((a, b) => (a.airTime || '').localeCompare(b.airTime || ''));
  const animeHist = store.getContinueWatching('anime');
  const topRanked = [...ANIME_ITEMS].filter((a) => a.rating != null).sort((a, b) => (a.rank || 999) - (b.rank || 999));

  return `
    <!-- Header Bar: Broadcast Calendar Mode + Dedicated Anime Discover Entry -->
    <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:10px">
      <div style="display:flex;gap:6px">
        <button class="m-btn is-sm ${ui.animeCalMode === 'day' ? 'is-selected' : ''}" data-action="set-anime-mode" data-mode="day">时刻表</button>
        <button class="m-btn is-sm ${ui.animeCalMode === 'week' ? 'is-selected' : ''}" data-action="set-anime-mode" data-mode="week">周历总览</button>
      </div>
      <button class="m-btn is-sm is-accent" data-action="open-route" data-route="anime-discover">${icon('filter', 13)} 番剧筛选页</button>
    </div>

    <!-- Apple Calendar-Style 7-Day Date Pill Strip w/ Luminous Sakura Count Dots -->
    <div class="m-cal-strip lg-slab" role="tablist" aria-label="每周放送日历">
      ${weekOrder.map((id) => {
        const d = ANIME_WEEKDAYS.find((x) => x.id === id);
        const cnt = ANIME_ITEMS.filter((a) => a.weekday === id).length;
        const isToday = id === 'sun';
        const isActive = id === activeDay && ui.animeCalMode === 'day';
        return `
          <button class="m-cal-day ${isToday ? 'is-today' : ''} ${isActive ? 'is-active' : ''}" data-action="set-anime-day" data-day="${id}">
            <span class="m-cal-day-lbl">${isToday ? '今日' : d.short}</span>
            <span class="m-cal-day-num tabular">${dayDates[id]}</span>
            <span class="m-cal-dots">${Array.from({ length: Math.min(3, cnt) }).map(() => '<i class="m-cal-dot"></i>').join('')}</span>
          </button>
        `;
      }).join('')}
    </div>

    ${ui.animeCalMode === 'day'
      ? `
        <div class="m-sec-head" style="margin:2px 0 10px">
          <h3 class="m-sec-title" style="font-size:15px"><i class="m-pip"></i>${ANIME_WEEKDAYS.find((x) => x.id === activeDay)?.label || '今日'}${activeDay === 'sun' ? ' · 今日更新' : ''}（${dayItems.length} 部）</h3>
          <span style="font-size:11.5px;color:var(--text-muted)">按放送时刻排序</span>
        </div>
        <div class="m-timeline">
          ${dayItems.map((a, idx) => `
            <div class="m-tl-item" style="animation-delay:${idx * 45}ms">
              <span class="m-tl-time tabular">${esc((a.airTime || '23:00').replace(' JST', ''))}</span>
              <span class="m-tl-node"></span>
              <div class="m-tl-card lg-slab" role="button" tabindex="0" data-action="open-work" data-work-id="${a.id}">
                <div class="m-anime-thumb" style="width:104px">
                  ${(a.backdrop || a.poster)
                    ? `<img src="${esc(a.backdrop || a.poster)}" alt="" loading="lazy" />`
                    : `<div style="width:100%;height:100%;background:linear-gradient(135deg,#2C1F2B,#121319);display:flex;align-items:center;justify-content:center;font-size:11px;font-weight:700;color:rgba(255,255,255,0.75);padding:6px;text-align:center">${esc(a.title.slice(0, 4))}</div>`}
                  ${a.airedEpisodes ? `<span class="m-badge-tl tabular">EP ${String(a.airedEpisodes).padStart(2, '0')}</span>` : ''}
                </div>
                <div style="min-width:0;flex:1">
                  <div style="font-size:14px;font-weight:700;color:var(--text-primary);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(a.title)}</div>
                  <div class="m-tl-meta-line tabular">${a.rating != null ? `★ ${a.rating.toFixed(1)}` : '暂无评分'}${a.rank ? ` · #${a.rank}` : ''}${a.studio ? ` · ${esc(a.studio)}` : ''}</div>
                  <div style="margin-top:3px;font-size:11.5px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(a.statusLabel || '')}</div>
                </div>
                <button class="m-btn is-sm is-accent" style="padding:0 10px;height:28px;font-size:11px;flex-shrink:0" data-action="search-for-work" data-query="${esc(a.title)}">搜源</button>
              </div>
            </div>
          `).join('')}
        </div>
      `
      : `
        <div>
          ${weekOrder.map((id) => {
            const d = ANIME_WEEKDAYS.find((x) => x.id === id);
            const list = ANIME_ITEMS.filter((a) => a.weekday === id);
            return `
              <div class="m-sec-head" style="margin:12px 0 8px">
                <h3 class="m-sec-title" style="font-size:14.5px"><i class="m-pip"></i>${d.label}${id === 'sun' ? ' · 今日更新' : ''}</h3>
                <span style="font-size:11.5px;color:var(--text-muted)">${list.length} 部放送</span>
              </div>
              <div class="m-rail">${list.map((item) => renderPosterCard(item)).join('')}</div>
            `;
          }).join('')}
        </div>
      `}

    ${animeHist.length ? `
      <div class="m-sec-head"><h3 class="m-sec-title"><i class="m-pip"></i>追番继续观看</h3></div>
      <div class="m-rail">
        ${animeHist.map((h) => `
          <button class="m-wide-card" data-action="resume-history" data-history-key="${esc(h.key)}">
            <div class="m-wide-art">
              <img src="${esc(h.cover || ANIME_ITEMS[0].backdrop)}" alt="" />
              <span class="m-badge-tl">${esc(h.siteName)}</span>
              <div class="m-prog-track"><div class="m-prog-fill" style="width:${Math.round((h.positionSec / Math.max(1, h.durationSec)) * 100)}%"></div></div>
            </div>
            <div class="m-card-title">${esc(h.title)}</div>
            <div class="m-card-sub tabular">${esc(h.epLabel)} · ${formatTime(h.positionSec)}</div>
          </button>
        `).join('')}
      </div>
    ` : ''}

    <div class="m-sec-head">
      <h3 class="m-sec-title"><i class="m-pip"></i>Bangumi 当季高分榜 TOP</h3>
      <button class="m-sec-link" data-action="open-route" data-route="anime-discover">全部筛选 ${icon('chevronRight', 14)}</button>
    </div>
    <div class="m-rail">${topRanked.map((item, idx) => renderPosterCard(item, idx + 1)).join('')}</div>
  `;
}

export function renderAnimeDiscoverMobile(app) {
  const ad = app.ui.animeDiscover;
  const list = ANIME_ITEMS.filter((a) => {
    if (ad.season && ad.season !== '全部季度' && (a.season || '2026 秋季新番') !== ad.season) return false;
    if (ad.tag !== '全部题材' && !(a.tags || []).includes(ad.tag)) return false;
    return true;
  }).sort((a, b) => (ad.sort === 'score.desc' ? (b.rating || 0) - (a.rating || 0) : ad.sort === 'doing.desc' ? (b.collection?.doing || 0) - (a.collection?.doing || 0) : (a.rank || 9999) - (b.rank || 9999)));

  return `
    <div class="m-info-card lg-slab" style="margin-bottom:14px">
      <div class="m-pill-row" style="margin-bottom:8px">
        ${ANIME_DISCOVER_FILTERS.seasons.map((s) => `<button class="m-btn is-sm ${ad.season === s ? 'is-selected' : ''}" data-action="adisc-set" data-field="season" data-val="${s}">${esc(s)}</button>`).join('')}
        <button class="m-btn is-sm" data-action="adisc-reset">重置</button>
      </div>
      <div class="m-pill-row" style="margin-bottom:8px">
        ${ANIME_DISCOVER_FILTERS.tags.map((t) => `<button class="m-btn is-sm ${ad.tag === t ? 'is-selected' : ''}" data-action="adisc-set" data-field="tag" data-val="${t}">${esc(t)}</button>`).join('')}
      </div>
      <div class="m-pill-row">
        ${ANIME_DISCOVER_FILTERS.sorts.map((so) => `<button class="m-btn is-sm ${(ad.sort || 'rank.asc') === so.id ? 'is-selected' : ''}" data-action="adisc-set" data-field="sort" data-val="${so.id}">${esc(so.label)}</button>`).join('')}
      </div>
    </div>
    <div class="m-sec-head" style="margin-top:4px"><h3 class="m-sec-title"><i class="m-pip"></i>匹配番剧（${list.length}）</h3></div>
    ${list.length
      ? `<div class="m-poster-grid">${list.map((item) => renderPosterCard(item)).join('')}</div>`
      : `<div class="m-info-card lg-slab" style="text-align:center;padding:28px;color:var(--text-muted)">当前组合暂无匹配番剧，点击「重置」查看全部。</div>`}
  `;
}

// ==================== 3. 作品详情与人物页 ====================
export function renderWorkDetailMobile(app, workId) {
  const w = findWorkById(workId) || DRAMA_ITEMS[0];
  const isFav = app.store.isWorkFavorite(w.id);
  const isBgm = w.source === 'bangumi';
  const peopleList = isBgm
    ? (w.characters || []).map((ch) => ({
        personId: ch.cvId,
        name: ch.name,
        role: `${ch.role}${PEOPLE[ch.cvId] ? ` · CV ${PEOPLE[ch.cvId].name}` : ''}`,
      }))
    : (w.cast || []).map((c) => ({
        personId: c.personId,
        name: PEOPLE[c.personId]?.name || c.personId,
        role: c.character || PEOPLE[c.personId]?.role || '',
      }));

  return `
    <div class="m-detail-grid">
      <div>
        <div class="m-detail-top">
          <img class="m-detail-poster" src="${esc(w.poster)}" alt="" />
          <div style="min-width:0;flex:1">
            <div style="font-size:11px;font-weight:700;color:var(--accent-fg)">${isBgm ? 'BANGUMI 番剧档案 · 不含片源' : 'TMDB 影视档案 · 不含片源'}</div>
            <h2 style="margin:4px 0 4px;font-size:21px;line-height:1.2">${esc(w.title)}</h2>
            <div style="font-size:12px;color:var(--text-muted)">${esc(w.originalTitle || '')}</div>
            <div style="margin-top:8px;font-size:13px;font-weight:600;color:var(--accent-fg)" class="tabular">
              ★ ${(w.rating || 0).toFixed(1)} ${w.rank ? `· Rank #${w.rank}` : w.certification ? `· ${esc(w.certification)}` : ''} · ${esc(w.year || '')}
            </div>
            <div style="margin-top:4px;font-size:12px;color:var(--text-secondary)">${esc((w.genreLabels || w.tags || []).join(' / '))} · ${esc(w.statusLabel || '')}</div>
          </div>
        </div>

        <div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:14px">
          <button class="m-btn is-accent" style="flex:1" data-action="search-for-work" data-query="${esc(w.title)}">${icon('search', 15)} 全站搜索片源</button>
          ${w.originalTitle ? `<button class="m-btn" data-action="search-for-work" data-query="${esc(w.originalTitle)}">原名搜源</button>` : ''}
          <button class="m-btn ${isFav ? 'is-selected' : ''}" data-action="toggle-work-fav" data-work-id="${w.id}">${icon(isFav ? 'heartFilled' : 'heart', 16)} ${isFav ? '已收藏' : '收藏'}</button>
        </div>

        <div class="m-info-card lg-slab" style="margin-top:14px">
          ${w.tagline ? `<div style="font-size:13px;font-weight:600;color:var(--accent-fg);margin-bottom:6px">「${esc(w.tagline)}」</div>` : ''}
          <p style="margin:0;font-size:13px;line-height:1.65;color:var(--text-secondary)">${esc(w.synopsis || '该条资料暂无中文简介，仍可点击上方全站搜片源观看。')}</p>
        </div>
      </div>

      <div>
        <div class="m-info-card lg-slab">
          <div style="font-size:14px;font-weight:700;margin-bottom:6px">${isBgm ? '制作与放送信息' : 'TMDB 演职与发行'}</div>
          ${isBgm
            ? `
              <div class="m-kv"><span>制作公司</span><span>${esc(w.studio || '—')}</span></div>
              <div class="m-kv"><span>放送时间</span><span>${esc(w.airTime || '—')}</span></div>
              <div class="m-kv"><span>Bangumi 排名</span><span class="tabular">#${w.rank || '—'}</span></div>
              <div class="m-kv"><span>在看人数</span><span class="tabular">${w.collection?.doing ? `${w.collection.doing.toLocaleString()} 人` : '—'}</span></div>
              ${w.scoreHistogram ? (() => {
                const entries = Object.entries(w.scoreHistogram).sort((a, b) => Number(b[0]) - Number(a[0])).slice(0, 5);
                const maxV = Math.max(1, ...entries.map(([, v]) => Number(v) || 0));
                return `
                  <div class="m-bgm-mini-bars">
                    ${entries.map(([star, cnt]) => `
                      <div class="m-bgm-bar-row tabular">
                        <span>${star}星</span>
                        <div class="m-bgm-bar-track"><div class="m-bgm-bar-fill" style="width:${Math.round(((Number(cnt) || 0) / maxV) * 100)}%"></div></div>
                        <span style="text-align:right">${cnt}</span>
                      </div>
                    `).join('')}
                  </div>
                `;
              })() : ''}
            `
            : `
              <div class="m-kv"><span>导演</span><span>${esc((w.directors || []).join(' / ') || '—')}</span></div>
              <div class="m-kv"><span>出品网络</span><span>${esc((w.networks || []).join(' / ') || '—')}</span></div>
              <div class="m-kv"><span>地区 / 语言</span><span>${esc(w.originLabel || w.language || '—')}</span></div>
              <div class="m-kv"><span>IMDb</span><span class="tabular">${esc(w.imdbId || '—')}</span></div>
            `}
        </div>

        ${(w.stills || []).length ? `
          <div class="m-sec-head"><h3 class="m-sec-title"><i class="m-pip"></i>剧照与预告片（点击放大）</h3></div>
          <div class="m-rail">
            ${w.stills.map((st, idx) => `
              <button class="m-still-card" data-action="open-still-sheet" data-work-id="${w.id}" data-still-idx="${idx}">
                <img src="${esc(st.img)}" alt="" loading="lazy" />
                <span class="m-badge-tl" style="${st.isTrailer ? 'background:var(--accent-solid);color:#0B0B0E' : ''}">${st.isTrailer ? '▶ 预告' : '剧照'}</span>
                <span style="position:absolute;left:8px;right:8px;bottom:6px;font-size:11px;font-weight:600;color:#FFF;text-shadow:0 1px 6px rgba(0,0,0,0.85);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(st.caption)}</span>
              </button>
            `).join('')}
          </div>
        ` : ''}

        ${peopleList.length ? `
          <div class="m-sec-head"><h3 class="m-sec-title"><i class="m-pip"></i>${isBgm ? '角色与声优' : '主要演职人员'}</h3></div>
          <div class="m-rail">
            ${peopleList.map((c) => {
              const pObj = PEOPLE[c.personId];
              return `
                <button class="m-person-chip" data-action="open-person" data-person-id="${c.personId}">
                  <img src="${esc(pObj?.avatar || '../shared/assets/media/person-actor.svg')}" alt="" />
                  <div style="font-size:12px;font-weight:600;color:var(--text-primary);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(c.name)}</div>
                  <div style="font-size:11px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(c.role)}</div>
                </button>
              `;
            }).join('')}
          </div>
        ` : ''}

        ${(w.chapters || []).length ? `
          <div class="m-sec-head"><h3 class="m-sec-title"><i class="m-pip"></i>章节目录（点击携名搜源）</h3></div>
          <div class="m-rail">
            ${w.chapters.slice(0, 8).map((ch) => `
              <button class="m-btn is-sm" data-action="search-for-work" data-query="${esc(w.title)}">${esc(ch.title)}</button>
            `).join('')}
          </div>
        ` : ''}

        ${(w.relatedIds || []).length ? (() => {
          const rels = w.relatedIds.map(findWorkById).filter(Boolean);
          return rels.length ? `
            <div class="m-sec-head"><h3 class="m-sec-title"><i class="m-pip"></i>关联推荐</h3></div>
            <div class="m-rail">${rels.map((item) => renderPosterCard(item)).join('')}</div>
          ` : '';
        })() : ''}
      </div>
    </div>
  `;
}

export function renderPersonMobile(app, personId) {
  const p = PEOPLE[personId] || Object.values(PEOPLE)[0];
  const works = (p.knownForIds || []).map(findWorkById).filter(Boolean);
  return `
    <div class="m-info-card lg-slab" style="display:flex;gap:14px;align-items:center">
      <img src="${esc(p.avatar)}" alt="" style="width:76px;height:76px;border-radius:50%;object-fit:cover;flex-shrink:0" />
      <div style="min-width:0;flex:1">
        <div style="font-size:11px;font-weight:700;color:var(--accent-fg)">${esc(p.role || '')}</div>
        <h2 style="margin:4px 0;font-size:20px">${esc(p.name)}</h2>
        <div style="font-size:12px;color:var(--text-muted)">${esc(p.originalName || '')} · ${esc(p.birthPlace || '')}</div>
      </div>
    </div>
    <p style="font-size:13px;line-height:1.65;color:var(--text-secondary);margin:14px 2px">${esc(p.bio)}</p>
    <div class="m-sec-head"><h3 class="m-sec-title"><i class="m-pip"></i>关联作品（${works.length}）</h3></div>
    <div class="m-poster-grid">${works.map(renderPosterCard).join('')}</div>
  `;
}

// ==================== 4a. 直播广场首页 (PURE 16:9 LIVE DISCOVERY FEED — ZERO CHATBOX ON HOME!) ====================
export function renderLiveMobile(app) {
  const { ui } = app;
  const activeFilter = ui.liveHomeFilter || 'all';
  const spotlight = LIVE_ROOMS[0];
  const filteredRooms = activeFilter === 'all'
    ? LIVE_ROOMS
    : LIVE_ROOMS.filter((r) => r.platformId === activeFilter);

  const platformShelves = [
    { id: 'douyu', title: '斗鱼直播 · 推荐直播', rooms: LIVE_ROOMS.filter((r) => r.platformId === 'douyu') },
    { id: 'bilibili', title: '哔哩哔哩 · 热门直播', rooms: LIVE_ROOMS.filter((r) => r.platformId === 'bilibili') },
    { id: 'huya', title: '虎牙直播 · 正在直播', rooms: LIVE_ROOMS.filter((r) => r.platformId === 'huya') },
    { id: 'overseas', title: '海外内嵌平台 · Twitch / Kick / TwitCasting', rooms: LIVE_ROOMS.filter((r) => ['twitch', 'kick', 'twitcasting'].includes(r.platformId)) },
  ];

  const renderRoomCard = (r, omitPlat = false) => `
    <button class="m-wide-card" data-action="live-open-room" data-room-id="${r.id}">
      <div class="m-wide-art">
        <img src="${esc(r.cover)}" alt="" loading="lazy" />
        <span class="m-badge-tl">${omitPlat ? esc(r.categoryName) : esc(r.platformName.replace('直播', ''))}</span>
        <span class="m-badge-tr tabular">${r.status === 'offline' ? '限流' : esc(r.popularityLabel)}</span>
      </div>
      <div class="m-card-title">${esc(r.title)}</div>
      <div class="m-card-sub">${esc(r.host)}${omitPlat ? '' : ` · ${esc(r.categoryName)}`}${r.requiresGesture ? ' · 需点击起播' : ''}</div>
    </button>
  `;

  return `
    <!-- Top Platform Quick Filter + Independent Platform Directory Portal -->
    <div style="display:flex;align-items:center;gap:8px;margin-bottom:12px">
      <div class="m-pill-row" style="flex:1">
        <button class="m-btn is-sm ${activeFilter === 'all' ? 'is-selected' : ''}" data-action="live-home-filter" data-plat="all">全部推荐</button>
        ${LIVE_PLATFORMS.map((p) => {
          const b = PLAT_BADGES[p.id] || { color: 'var(--accent-solid)', mark: '直' };
          return `<button class="m-btn is-sm ${activeFilter === p.id ? 'is-selected' : ''}" data-action="live-home-filter" data-plat="${p.id}"><span style="width:15px;height:15px;border-radius:50%;background:${b.color};color:#FFF;font-size:9px;font-weight:800;display:inline-flex;align-items:center;justify-content:center">${b.mark}</span> ${esc(p.name.replace('直播', ''))}</button>`;
        }).join('')}
      </div>
      <button class="m-btn is-sm is-accent" data-action="open-route" data-route="live-platform" style="flex-shrink:0">${icon('filter', 13)} 分区</button>
    </div>

    ${activeFilter === 'all' ? `
      <!-- Featured 16:9 Live Spotlight (Compact 2-Col Editorial Split on Tablet, Full 16:9 Banner on Phone!) -->
      <div class="m-live-hero-wrap">
        <button class="m-live-banner" data-action="live-open-room" data-room-id="${spotlight.id}">
          <img src="${esc(spotlight.cover)}" alt="" />
          <div class="m-live-banner-scrim">
            <div style="display:flex;align-items:center;justify-content:space-between;gap:8px">
              <span class="m-vid-btn" style="pointer-events:none"><i style="width:6px;height:6px;border-radius:50%;background:#F04A36;display:inline-block"></i> 正在热播 · ${esc(spotlight.platformName)} · ${esc(spotlight.categoryName)}</span>
              <span class="m-vid-btn tabular" style="pointer-events:none">${esc(spotlight.popularityLabel)}</span>
            </div>
            <div>
              <div style="font-size:17px;font-weight:750;line-height:1.25">${esc(spotlight.title)}</div>
              <div style="margin-top:4px;font-size:12px;opacity:0.86;display:flex;align-items:center;justify-content:space-between">
                <span>主播：${esc(spotlight.host)}</span>
                <span style="font-weight:650;color:#FF927E">点击进入直播间 →</span>
              </div>
            </div>
          </div>
        </button>
        ${ui.form === 'tablet' ? `
          <div style="display:flex;flex-direction:column;gap:8px;justify-content:space-between">
            ${LIVE_ROOMS.slice(1, 4).map((r) => `
              <button class="m-anime-row" style="margin:0;padding:8px 10px" data-action="live-open-room" data-room-id="${r.id}">
                <div class="m-anime-thumb" style="width:116px">
                  <img src="${esc(r.cover)}" alt="" />
                  <span class="m-badge-tl" style="font-size:9px;padding:1px 6px">${esc(r.platformName.replace('直播', ''))}</span>
                </div>
                <div style="min-width:0;flex:1">
                  <div style="font-size:13px;font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(r.title)}</div>
                  <div style="font-size:11px;color:var(--text-muted);margin-top:3px">${esc(r.host)} · ${esc(r.popularityLabel)}</div>
                </div>
              </button>
            `).join('')}
          </div>
        ` : ''}
      </div>

      ${platformShelves.map((sh) => `
        <div class="m-sec-head">
          <h3 class="m-sec-title"><i class="m-pip"></i>${esc(sh.title)}</h3>
          ${sh.id !== 'overseas'
            ? `<button class="m-sec-link" data-action="lp-jump-plat" data-plat-id="${sh.id}">分区目录 ${icon('chevronRight', 14)}</button>`
            : `<button class="m-sec-link" data-action="open-sheet" data-sheet="deferred-live">暂缓说明 (${DEFERRED_LIVE_PLATFORMS.length})</button>`}
        </div>
        <div class="m-room-grid">${sh.rooms.map((r) => renderRoomCard(r, sh.id !== 'overseas')).join('')}</div>
      `).join('')}
    ` : `
      <div class="m-sec-head" style="margin-top:6px">
        <h3 class="m-sec-title"><i class="m-pip"></i>${esc((LIVE_PLATFORMS.find((x) => x.id === activeFilter)?.name) || '直播')} · 全部推荐 (${filteredRooms.length})</h3>
        <button class="m-sec-link" data-action="lp-jump-plat" data-plat-id="${activeFilter}">按子分区筛选 ${icon('chevronRight', 14)}</button>
      </div>
      <div class="m-room-grid">${filteredRooms.map(renderRoomCard).join('')}</div>
    `}
  `;
}

// ==================== 4b. 独立直播间页面 (ONLY ENTERED WHEN TAPPING A LIVE ROOM!) ====================
export function renderLiveRoomMobile(app) {
  const { ui, player } = app;
  const room = findLiveRoomById(ui.liveRoomId);
  const pState = player.state;
  const tel = formatTelemetry(pState);
  const subTab = ui.liveSubTab || 'chat';
  const otherRooms = LIVE_ROOMS.filter((r) => r.id !== room.id);

  const chatHtml = `
    <div class="m-chat-box" id="m-live-chat-feed">
      ${(ui.liveChatMessages || []).map((m) => `
        <div class="m-chat-item">
          ${m.badge ? `<span class="m-chat-badge">${esc(m.badge)}</span>` : ''}
          <strong style="opacity:0.74;margin-right:6px">${esc(m.user)}:</strong>
          <span>${esc(m.text)}</span>
        </div>
      `).join('')}
    </div>
    <form class="m-chat-input-bar" data-form-action="send-live-chat">
      <input id="m-chat-input" class="m-input" type="text" placeholder="发一条实时弹幕试试…" autocomplete="off" />
      <button type="submit" class="m-btn is-accent" style="padding:0 14px">${icon('send', 15)}</button>
    </form>
  `;

  const videoStage = `
    <div class="m-video-stage" id="m-gesture-stage" data-gesture-mode="live">
      <canvas id="m-inline-canvas" width="960" height="540"></canvas>
      <div id="m-gesture-hud" class="m-gesture-pill"></div>
      <div class="m-vid-overlay ${ui.inlineOsdHidden ? 'is-hidden' : ''}">
        <div class="m-vid-top">
          <div style="display:flex;align-items:center;gap:6px">
            <button class="m-vid-btn is-round" data-action="go-back" title="返回直播广场">${icon('back', 15)}</button>
            <span class="m-vid-btn" style="pointer-events:none"><i style="width:6px;height:6px;border-radius:50%;background:#F04A36;display:inline-block"></i> ${esc(room.platformName.replace('直播', ''))} · ${esc(room.categoryName)}</span>
          </div>
          <div style="display:flex;gap:6px">
            <button class="m-vid-btn" data-action="open-sheet" data-sheet="danmaku">${icon('danmaku', 13)} 弹幕</button>
            <button class="m-vid-btn" data-action="open-sheet" data-sheet="live-lines">${icon('layers', 13)} 清晰度</button>
            <button class="m-vid-btn is-round" data-action="enter-full-player" title="横屏全屏">${icon('fullscreen', 14)}</button>
          </div>
        </div>
        ${pState.phase === 'gesture_required' ? `
          <div style="text-align:center">
            <button class="m-btn is-accent" data-action="player-gesture-play">${icon('play', 15)} 点击起播官方内嵌流</button>
          </div>
        ` : pState.phase === 'error' ? `
          <div style="text-align:center">
            <div style="font-size:13px;font-weight:600;color:#FCA5A5;margin-bottom:8px">${esc(pState.errorMsg)}</div>
            <button class="m-btn is-accent is-sm" data-action="live-retry">重试</button>
          </div>
        ` : ''}
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;font-size:12px">
          <span style="font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(room.title)}</span>
          <span class="tabular" style="opacity:0.85;white-space:nowrap">${esc(room.popularityLabel)}</span>
        </div>
      </div>
    </div>
  `;

  if (ui.form === 'tablet') {
    return `
      <div class="m-watch-layout">
        <div style="min-width:0">
          ${videoStage}
          <div style="display:flex;align-items:center;justify-content:space-between;gap:10px;margin-top:12px;flex-wrap:wrap">
            <div>
              <div style="font-size:17px;font-weight:700">${esc(room.title)}</div>
              <div id="m-inline-telemetry" class="tabular" style="margin-top:3px;font-size:12px;color:var(--accent-fg);font-weight:600">主播 ${esc(room.host)} · ${esc(tel || '连接中…')}</div>
            </div>
            <div style="display:flex;gap:8px">
              <button class="m-btn is-sm" data-action="live-retry">${icon('refresh', 13)} 刷新流</button>
              <button class="m-btn is-sm is-accent" data-action="enter-full-player">${icon('fullscreen', 13)} 全屏</button>
            </div>
          </div>
          <div class="m-sec-head"><h3 class="m-sec-title"><i class="m-pip"></i>同区切换房间</h3></div>
          <div class="m-room-grid">
            ${otherRooms.slice(0, 6).map((r) => `
              <button class="m-wide-card" data-action="live-switch-room" data-room-id="${r.id}">
                <div class="m-wide-art">
                  <img src="${esc(r.cover)}" alt="" loading="lazy" />
                  <span class="m-badge-tl">${esc(r.platformName.replace('直播', ''))}</span>
                  <span class="m-badge-tr tabular">${esc(r.popularityLabel)}</span>
                </div>
                <div class="m-card-title">${esc(r.title)}</div>
                <div class="m-card-sub">${esc(r.host)}</div>
              </button>
            `).join('')}
          </div>
        </div>
        <aside class="m-watch-panel lg-slab">
          <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:8px">
            <strong style="font-size:14px">实时弹幕互动</strong>
            <span class="m-status-tag is-ok">直播中 · 不投屏</span>
          </div>
          ${chatHtml}
        </aside>
      </div>
    `;
  }

  return `
    <div class="m-watch-layout">
      ${videoStage}
      <div class="m-watch-panel">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:10px">
          <div style="min-width:0;flex:1">
            <div style="font-size:15px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(room.host)} · ${esc(room.platformName)}</div>
            <div id="m-inline-telemetry" class="tabular" style="font-size:12px;color:var(--accent-fg);font-weight:600">${esc(tel || '连接中…')}</div>
          </div>
          <span class="m-status-tag is-ok">不投屏</span>
        </div>

        <div class="m-pill-row" style="margin-bottom:10px">
          <button class="m-btn is-sm ${subTab === 'chat' ? 'is-selected' : ''}" data-action="live-set-subtab" data-tab="chat">实时弹幕</button>
          <button class="m-btn is-sm ${subTab === 'rooms' ? 'is-selected' : ''}" data-action="live-set-subtab" data-tab="rooms">原位换房 (${otherRooms.length})</button>
          <button class="m-btn is-sm" data-action="live-retry">${icon('refresh', 12)} 刷新</button>
        </div>

        ${subTab === 'chat'
          ? chatHtml
          : `
            <div class="m-room-grid">
              ${otherRooms.map((r) => `
                <button class="m-wide-card" data-action="live-switch-room" data-room-id="${r.id}">
                  <div class="m-wide-art">
                    <img src="${esc(r.cover)}" alt="" loading="lazy" />
                    <span class="m-badge-tl">${esc(r.platformName.replace('直播', ''))}</span>
                    <span class="m-badge-tr tabular">${r.status === 'offline' ? '限流' : esc(r.popularityLabel)}</span>
                  </div>
                  <div class="m-card-title">${esc(r.title)}</div>
                  <div class="m-card-sub">${esc(r.host)} · ${esc(r.categoryName)}</div>
                </button>
              `).join('')}
            </div>
          `}
      </div>
    </div>
  `;
}

// ==================== 4b. 独立直播平台与分区目录页 ====================
export function renderLivePlatformMobile(app) {
  const { ui } = app;
  const plat = LIVE_PLATFORMS.find((p) => p.id === ui.livePlatformId) || LIVE_PLATFORMS[0];
  const selCat = ui.liveSelectedCatId || '';
  const platRooms = LIVE_ROOMS.filter((r) => r.platformId === plat.id);

  // Resolve selected category display name across all 3 platform catalog styles
  let selCatName = '';
  if (selCat) {
    for (const par of plat.parentCategories || []) {
      const f = (par.children || []).find((c) => c.id === selCat);
      if (f) selCatName = f.name;
    }
    if (!selCatName) selCatName = (plat.flatCategories || []).find((c) => c.id === selCat)?.name || '';
    if (!selCatName) selCatName = (plat.textCategories || []).find((c) => c.id === selCat)?.name || '';
  }
  const filteredRooms = selCat
    ? platRooms.filter((r) => r.categoryId === selCat || (selCatName && r.categoryName === selCatName))
    : platRooms;
  const fallbackNotice = Boolean(selCat && filteredRooms.length === 0);
  const displayRooms = filteredRooms.length ? filteredRooms : (platRooms.length ? platRooms : LIVE_ROOMS.slice(0, 4));

  let catHtml = '';
  if (plat.categoryStyle === 'two-level-image') {
    catHtml = (plat.parentCategories || []).map((par) => `
      <div class="m-sec-head" style="margin:14px 0 8px"><h3 class="m-sec-title" style="font-size:15px"><i class="m-pip"></i>${esc(par.name)}</h3></div>
      <div class="m-cat-grid">
        ${(par.children || []).map((ch) => `
          <button class="m-cat-tile ${selCat === ch.id ? 'is-selected' : ''}" data-action="lp-pick-cat" data-cat-id="${ch.id}">
            <span class="m-cat-emblem" style="background:${ch.bg || '#27272A'};color:${ch.fg || '#FFF'}">${esc(ch.abbr || ch.name.slice(0, 2))}</span>
            <span style="font-size:11px;font-weight:600;color:var(--text-primary);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;max-width:100%">${esc(ch.name)}</span>
          </button>
        `).join('')}
      </div>
    `).join('');
  } else if (plat.categoryStyle === 'flat-cover' || plat.categoryStyle === 'flat-image') {
    catHtml = `
      <div class="m-room-grid" style="margin-bottom:16px">
        ${(plat.flatCategories || []).map((ch) => `
          <button class="m-wide-card ${selCat === ch.id ? 'is-selected' : ''}" data-action="lp-pick-cat" data-cat-id="${ch.id}">
            <div class="m-wide-art" style="${selCat === ch.id ? 'box-shadow:0 0 0 2px var(--accent-solid)' : ''}">
              <img src="${esc(ch.cover || ch.pic)}" alt="" loading="lazy" />
              <span class="m-badge-tr tabular">${esc(ch.viewers || ch.viewersLabel || '')}</span>
            </div>
            <div class="m-card-title">${esc(ch.name)}</div>
            <div class="m-card-sub">${esc(ch.tag || `${ch.viewers || ''} 观看`)}</div>
          </button>
        `).join('')}
      </div>
    `;
  } else {
    catHtml = `
      <div class="m-pill-row" style="margin-bottom:16px;flex-wrap:wrap">
        ${(plat.textCategories || []).map((ch) => `<button class="m-btn is-sm ${selCat === ch.id ? 'is-selected' : ''}" data-action="lp-pick-cat" data-cat-id="${ch.id}">${esc(ch.name)}${ch.count ? ` · ${ch.count}` : ''}</button>`).join('')}
      </div>
    `;
  }

  return `
    <div class="m-pill-row" style="margin-bottom:12px">
      ${LIVE_PLATFORMS.map((p) => {
        const b = PLAT_BADGES[p.id] || { color: 'var(--accent-solid)', mark: '直' };
        return `<button class="m-btn is-sm ${p.id === plat.id ? 'is-selected' : ''}" data-action="lp-pick-plat" data-plat-id="${p.id}"><span style="width:16px;height:16px;border-radius:50%;background:${b.color};color:#FFF;font-size:9px;font-weight:800;display:inline-flex;align-items:center;justify-content:center">${b.mark}</span> ${esc(p.name.replace('直播', ''))}</button>`;
      }).join('')}
    </div>
    ${catHtml}
    <div class="m-sec-head">
      <h3 class="m-sec-title"><i class="m-pip"></i>${esc(plat.name)}${selCatName ? ` · ${esc(selCatName)}` : ' 推荐房间'}（${displayRooms.length}）</h3>
      ${selCat ? `<button class="m-btn is-sm" data-action="lp-clear-cat">清除子分区</button>` : ''}
    </div>
    ${fallbackNotice ? `
      <div class="m-info-card lg-slab" style="margin-bottom:12px;padding:10px 14px;display:flex;align-items:center;justify-content:space-between;gap:10px">
        <span style="font-size:12px;color:var(--text-secondary)">「${esc(selCatName)}」当前暂无演示样本，以下为您展示 ${esc(plat.name)} 热门房间。</span>
        <button class="m-btn is-sm is-accent" data-action="lp-clear-cat">显示全部</button>
      </div>
    ` : ''}
    <div class="m-room-grid">
      ${displayRooms.map((r) => `
        <button class="m-wide-card" data-action="live-open-room" data-room-id="${r.id}">
          <div class="m-wide-art">
            <img src="${esc(r.cover)}" alt="" loading="lazy" />
            <span class="m-badge-tl">${esc(r.categoryName)}</span>
            <span class="m-badge-tr tabular">${esc(r.popularityLabel)}</span>
          </div>
          <div class="m-card-title">${esc(r.title)}</div>
          <div class="m-card-sub">${esc(r.host)}</div>
        </button>
      `).join('')}
    </div>
  `;
}

// ==================== 5. 电视 (IPTV 网络源 — PHONE VERTICAL / TABLET 2-PANE) ====================
export function renderTvMobile(app) {
  const { store, ui, player } = app;
  const sources = store.state.tvSources;
  if (!sources.length) {
    return `
      <div class="m-info-card lg-slab" style="margin-top:20px;padding:24px">
        <h2 style="margin:0 0 8px;font-size:20px">添加电视订阅源</h2>
        <p style="margin:0 0 16px;font-size:14px;line-height:1.6;color:var(--text-secondary)">
          支持添加多个 M3U / TVBox 网络电视源，目录仅在你手动刷新时更新；支持直接投屏到客厅电视。
        </p>
        <button class="m-btn is-accent" data-action="open-sheet" data-sheet="tv-sources">添加电视订阅源</button>
      </div>
    `;
  }

  const activeSrc = sources.find((s) => s.id === ui.tvSourceId) || sources[0];
  const groups = activeSrc.groups || [];
  const activeGrp = groups.find((g) => g.id === ui.tvGroupId) || groups[0];
  const allCh = flattenSourceChannels(activeSrc);
  const curCh = allCh.find((c) => c.id === ui.tvChannelId) || allCh[0];
  const pState = player.state;
  const tel = formatTelemetry(pState);

  const stageHtml = `
    <div class="m-video-stage" id="m-gesture-stage" data-gesture-mode="tv">
      <canvas id="m-inline-canvas" width="960" height="540"></canvas>
      <div id="m-gesture-hud" class="m-gesture-pill"></div>
      <div class="m-vid-overlay ${ui.inlineOsdHidden ? 'is-hidden' : ''}">
        <div class="m-vid-top">
          <span class="m-vid-btn tabular" style="pointer-events:none">CH ${String(curCh?.number || 1).padStart(2, '0')} · ${esc(activeSrc.name.replace(/（.*）/, ''))}</span>
          <div style="display:flex;gap:6px">
            <button class="m-vid-btn" data-action="open-cast-picker" data-cast-mode="tv">${icon('cast', 13)} 投屏</button>
            <button class="m-vid-btn" data-action="open-sheet" data-sheet="tv-lines">${icon('layers', 13)} 线路</button>
            <button class="m-vid-btn is-round" data-action="enter-full-player" title="全屏看台">${icon('fullscreen', 14)}</button>
          </div>
        </div>
        ${pState.phase === 'error' ? `<div style="text-align:center"><div style="font-size:13px;color:#FCA5A5;margin-bottom:6px">${esc(pState.errorMsg)}</div><button class="m-btn is-accent is-sm" data-action="tv-retry">重试</button></div>` : ''}
        <div style="display:flex;align-items:center;justify-content:space-between;font-size:12px">
          <span style="font-weight:650">${esc(curCh?.name || '')}</span>
          <span style="opacity:0.8">${curCh?.epg?.current ? esc(curCh.epg.current.title) : '暂无节目单'}</span>
        </div>
      </div>
    </div>
  `;

  const listHtml = `
    <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:10px">
      <div class="m-pill-row" style="flex:1">
        ${sources.map((s) => `<button class="m-btn is-sm ${s.id === activeSrc.id ? 'is-selected' : ''}" data-action="tv-select-source" data-source-id="${s.id}">${esc(s.name.replace(/（.*）/, ''))}</button>`).join('')}
      </div>
      <button class="m-icon-orb" style="width:34px;height:34px" data-action="open-sheet" data-sheet="tv-sources" title="源管理与刷新">${icon('settings', 16)}</button>
    </div>

    <div class="m-pill-row" style="margin-bottom:10px">
      ${groups.map((g) => `<button class="m-btn is-sm ${g.id === activeGrp?.id ? 'is-selected' : ''}" data-action="tv-select-group" data-group-id="${g.id}">${esc(g.name)} (${g.channels.length})</button>`).join('')}
    </div>

    <div>
      ${(activeGrp?.channels || []).map((ch) => {
        const isCur = ch.id === curCh?.id && activeSrc.id === ui.tvPlayingSourceId;
        return `
          <button class="m-ch-row ${isCur ? 'is-active' : ''}" data-action="tv-play-channel" data-source-id="${activeSrc.id}" data-group-id="${activeGrp.id}" data-channel-id="${ch.id}">
            <span class="m-ch-num tabular">${String(ch.number).padStart(2, '0')}</span>
            <div class="m-ch-logo">${esc(ch.hasLogo && ch.logoText ? ch.logoText : ch.name.slice(0, 2))}</div>
            <div style="min-width:0;flex:1">
              <div style="font-size:14px;font-weight:600;color:var(--text-primary);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(ch.name)}</div>
              <div style="font-size:12px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${ch.epg?.current ? esc(ch.epg.current.title) : '暂无节目单 · ' + esc(activeSrc.name.replace(/（.*）/, ''))}</div>
            </div>
            <span class="m-status-tag is-info tabular">${ch.lines.length}线</span>
          </button>
        `;
      }).join('')}
    </div>
  `;

  const epgPanelHtml = `
    <div class="m-tv-epg-card lg-slab">
      <div style="display:flex;align-items:flex-start;justify-content:space-between;gap:12px">
        <div style="min-width:0;flex:1">
          <div style="font-size:11px;font-weight:700;color:var(--accent-fg);letter-spacing:0.04em">当前频道节目单 · CH ${String(curCh?.number || 1).padStart(2, '0')}</div>
          <div style="margin-top:3px;font-size:16px;font-weight:720;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${curCh?.epg?.current ? esc(curCh.epg.current.title) : esc(curCh?.name || '')}</div>
          <div id="m-inline-telemetry" class="tabular" style="margin-top:4px;font-size:12px;color:var(--text-secondary)">${esc(tel || '连接中…')}${curCh?.epg?.current ? ` · ${curCh.epg.current.start}–${curCh.epg.current.end}` : ''}</div>
        </div>
        <div style="display:flex;gap:6px;flex-shrink:0">
          <button class="m-btn is-sm" data-action="tv-step" data-delta="-1">上一台</button>
          <button class="m-btn is-sm" data-action="tv-step" data-delta="1">下一台</button>
        </div>
      </div>
      ${curCh?.epg?.current ? `
        <div>
          <div style="display:flex;justify-content:space-between;font-size:11.5px;color:var(--text-muted)" class="tabular">
            <span>正在播出：${esc(curCh.epg.current.title)}</span>
            <span>${curCh.epg.next ? `下档 ${curCh.epg.next.start} ${esc(curCh.epg.next.title)}` : '实时流'}</span>
          </div>
          <div class="m-epg-progress-track"><div class="m-epg-progress-fill" style="width:62%"></div></div>
        </div>
      ` : ''}
      <div style="display:flex;align-items:center;justify-content:space-between;gap:10px;flex-wrap:wrap">
        <div style="display:flex;gap:6px;flex-wrap:wrap;align-items:center">
          <span style="font-size:11.5px;color:var(--text-muted);font-weight:600">主备线路</span>
          ${(curCh?.lines || []).map((l) => `
            <button class="m-btn is-sm ${l.id === ui.tvLineId ? 'is-selected' : ''}" data-action="tv-pick-line" data-line-id="${l.id}">${esc(l.name)}</button>
          `).join('')}
        </div>
        <div style="display:flex;gap:6px">
          <button class="m-btn is-sm" data-action="open-cast-picker" data-cast-mode="tv">${icon('cast', 13)} 投屏电视</button>
          <button class="m-btn is-sm is-accent" data-action="enter-full-player">${icon('fullscreen', 13)} 全屏看台</button>
        </div>
      </div>
    </div>
  `;

  if (ui.form === 'tablet') {
    return `
      <div class="m-watch-layout">
        <div style="min-width:0">
          ${stageHtml}
          ${epgPanelHtml}
        </div>
        <aside class="m-watch-panel lg-slab">${listHtml}</aside>
      </div>
    `;
  }

  return `
    <div class="m-watch-layout">
      ${stageHtml}
      <div class="m-watch-panel">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:10px">
          <div id="m-inline-telemetry" class="tabular" style="font-size:12px;color:var(--accent-fg);font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(tel || '正在连接频道…')}</div>
          <div style="display:flex;gap:6px">
            <button class="m-btn is-sm" data-action="open-sheet" data-sheet="tv-lines">线路</button>
            <button class="m-btn is-sm" data-action="open-cast-picker" data-cast-mode="tv">${icon('cast', 13)} 投屏</button>
          </div>
        </div>
        ${listHtml}
      </div>
    </div>
  `;
}

// ==================== 6. 搜索 (SOFT KEYBOARD SAFE + CONCURRENT MULTI-SITE + LAN SEND TO TV!) ====================
export function renderSearchMobile(app) {
  const { ui, store } = app;
  const q = ui.searchQuery || '';
  const st = ui.searchState;
  const sugs = matchSuggestions(q);

  return `
    <form style="display:flex;gap:8px;margin-bottom:10px" data-form-action="run-search">
      <input id="m-search-input" class="m-input" type="search" value="${esc(q)}" placeholder="搜电影、剧集、番剧或冷门片名…" autocomplete="off" />
      <button type="submit" class="m-btn is-accent" style="padding:0 16px">搜源</button>
    </form>

    <div class="m-pill-row" style="margin-bottom:12px">
      <button class="m-btn is-sm" data-action="open-sheet" data-sheet="lan-send-tv">${icon('qr', 13)} 局域网发词给 TV</button>
      <button class="m-btn is-sm" data-action="quick-search" data-q="潮汐之镜">潮汐之镜</button>
      <button class="m-btn is-sm" data-action="quick-search" data-q="星穹观测部">星穹观测部</button>
      <button class="m-btn is-sm" data-action="quick-search" data-q="城南旧事">竖屏短剧</button>
      <button class="m-btn is-sm" data-action="quick-search" data-q="Frieren">冷门原名</button>
    </div>

    ${sugs.length && !st ? `
      <div class="m-pill-row" style="margin-bottom:12px">
        ${sugs.slice(0, 6).map((s) => `<button class="m-btn is-sm" data-action="quick-search" data-q="${esc(s.title)}">${esc(s.title)}</button>`).join('')}
      </div>
    ` : ''}

    <!-- 1. COMPACT HORIZONTAL METADATA DOSSIER FIRST (Zero 68% Right Empty Void; Shows VOD Sources Immediately!) -->
    ${(q.trim() && (ui.searchMetaTmdb.length || ui.searchMetaBgm.length)) ? (() => {
      const metaList = [
        ...ui.searchMetaTmdb.map((w) => ({ w, tag: 'TMDB' })),
        ...ui.searchMetaBgm.map((w) => ({ w, tag: 'Bangumi' })),
      ];
      const single = metaList.length === 1;
      return `
        <div class="m-sec-head" style="margin-top:4px">
          <h3 class="m-sec-title"><i class="m-pip"></i>资料库条目（TMDB ${ui.searchMetaTmdb.length} · Bangumi ${ui.searchMetaBgm.length}）</h3>
        </div>
        <div class="m-search-dossier-rail">
          ${metaList.map(({ w, tag }) => `
            <button class="m-search-dossier lg-slab ${single ? 'is-single' : ''}" data-action="open-work" data-work-id="${w.id}">
              <div class="m-search-dossier-poster">
                ${w.poster ? `<img src="${esc(w.poster)}" alt="" loading="lazy" />` : `<div style="width:100%;height:100%;display:flex;align-items:center;justify-content:center;font-size:10px;color:var(--text-muted)">${tag}</div>`}
              </div>
              <div style="min-width:0;flex:1">
                <div style="font-size:14.5px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(w.title)}</div>
                <div style="margin-top:2px;font-size:11.5px;font-weight:650;color:var(--accent-fg)" class="tabular">${tag} · ${esc(w.year || '')}${w.rating ? ` · ★ ${w.rating.toFixed(1)}` : ''}${w.category ? ` · ${esc(w.category)}` : ''}</div>
                <div class="m-search-dossier-overview">${esc(w.synopsis || w.overview || '点击进入演职与发行资料档案。')}</div>
              </div>
              <span class="m-status-tag is-info" style="flex-shrink:0">档案 ›</span>
            </button>
          `).join('')}
        </div>
      `;
    })() : ''}

    ${!store.state.sourcePack ? `
      <div class="m-info-card lg-slab" style="margin-bottom:14px">
        <div style="font-size:15px;font-weight:700">尚未配置点播源包</div>
        <p style="margin:6px 0 12px;font-size:13px;color:var(--text-secondary)">安装单活动源包后将自动以当前关键词「${esc(q || '潮汐之镜')}」继续多站并发检索。</p>
        <button class="m-btn is-accent is-sm" data-action="open-sheet" data-sheet="pack-config">安装演示源包并续搜</button>
      </div>
    ` : ''}

    <!-- 2. MULTI-SITE VOD SOURCES BELOW METADATA -->
    ${st ? `
      <div class="m-sec-head" style="margin-top:4px">
        <h3 class="m-sec-title"><i class="m-pip"></i>全站片源结果（${st.aggregated.length}）</h3>
        <span style="font-size:11.5px;color:var(--accent-fg);font-weight:600">${st.done ? `${st.orderedSites.length} 站已返回` : '并发检索中…'}</span>
      </div>
      <div class="m-pill-row" style="margin-bottom:12px">
        <button class="m-btn is-sm ${!ui.searchSiteFilter ? 'is-selected' : ''}" data-action="search-filter-site" data-site="">全部 (${st.aggregated.length})</button>
        ${st.orderedSites.map((s) => `<button class="m-btn is-sm ${ui.searchSiteFilter === s.siteId ? 'is-selected' : ''}" data-action="search-filter-site" data-site="${s.siteId}">${esc(s.siteName)} · ${s.status === 'loading' ? '搜中…' : s.status === 'timeout' ? '超时' : s.entries.length}</button>`).join('')}
      </div>

      ${st.aggregated
        .filter((row) => !ui.searchSiteFilter || row.entry.siteId === ui.searchSiteFilter)
        .map((row) => {
          const it = row.entry;
          return `
            <button class="m-anime-row" data-action="open-vod-picker" data-entry-id="${it.entryId}">
              <div class="m-anime-thumb" style="width:108px">
                ${it.cover
                  ? `<img src="${esc(it.cover)}" alt="" />`
                  : `<div style="width:100%;height:100%;background:linear-gradient(135deg,#27221E,#111216);display:flex;align-items:center;justify-content:center;font-size:11px;color:#FFF;padding:6px;text-align:center">${esc(it.siteName)}</div>`}
              </div>
              <div style="min-width:0;flex:1">
                <div style="display:flex;align-items:center;gap:6px">
                  <span style="font-size:11px;font-weight:700;color:var(--accent-fg)">${esc(it.siteName)}</span>
                  ${row.matchScore >= 3 ? `<span class="m-status-tag is-ok">精准匹配</span>` : ''}
                </div>
                <div style="margin-top:3px;font-size:14px;font-weight:650;color:var(--text-primary);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(it.title)}</div>
                <div style="margin-top:3px;font-size:12px;color:var(--text-muted)">${esc((it.lines || []).map((l) => l.qualityTier || l.name).slice(0, 3).join(' · '))}</div>
              </div>
              ${icon('chevronRight', 16)}
            </button>
          `;
        }).join('')}
    ` : !q.trim() ? `<div style="padding:28px 8px;text-align:center;color:var(--text-muted);font-size:13px">输入关键词即可同时检索 TMDB、Bangumi 与全部点播站点；点击上方「局域网发词给 TV」可将任意文字推送到电视端。</div>` : ''}
  `;
}

// ==================== 7. 收藏与历史 ====================
export function renderLibraryMobile(app) {
  const { store, ui } = app;
  const tab = ui.libraryTab || 'works';
  const workFavs = store.state.workFavorites.map((f) => findWorkById(f.workId || f)).filter(Boolean);
  const srcFavs = store.state.sourceFavorites;
  const hist = store.state.history;

  return `
    <div class="m-pill-row" style="margin-bottom:14px">
      <button class="m-btn is-sm ${tab === 'works' ? 'is-selected' : ''}" data-action="lib-tab" data-tab="works">作品收藏 (${workFavs.length})</button>
      <button class="m-btn is-sm ${tab === 'sources' ? 'is-selected' : ''}" data-action="lib-tab" data-tab="sources">片源收藏 (${srcFavs.length})</button>
      <button class="m-btn is-sm ${tab === 'history' ? 'is-selected' : ''}" data-action="lib-tab" data-tab="history">全部历史 (${hist.length})</button>
    </div>

    ${tab === 'works'
      ? workFavs.length
        ? `<div class="m-poster-grid">${workFavs.map(renderPosterCard).join('')}</div>`
        : `<div class="m-info-card lg-slab" style="padding:26px;text-align:center;color:var(--text-muted)">暂无作品收藏</div>`
      : tab === 'sources'
        ? srcFavs.length
          ? srcFavs.map((s) => `
              <div class="m-sheet-row" style="cursor:default">
                <div style="min-width:0;flex:1;cursor:pointer" data-action="${s.broken ? 'search-for-work' : 'open-vod-picker'}" data-entry-id="${s.entryId}" data-query="${esc((s.title || '').replace(/（.*）/, ''))}">
                  <div style="font-size:14px;font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(s.title)}</div>
                  <div style="font-size:12px;color:var(--text-muted)">${esc(s.siteName)} · ${s.broken ? '原站条目已失效，点击重新全站搜源' : esc(s.subtitle || '独立站点片源')}</div>
                </div>
                <div style="display:flex;gap:6px;flex-shrink:0">
                  <button class="m-btn is-sm ${s.broken ? '' : 'is-accent'}" data-action="${s.broken ? 'search-for-work' : 'open-vod-picker'}" data-entry-id="${s.entryId}" data-query="${esc((s.title || '').replace(/（.*）/, ''))}">${s.broken ? '重搜' : '选集'}</button>
                  <button class="m-btn is-sm" data-action="remove-source-fav" data-entry-id="${s.entryId}" title="取消收藏">${icon('trash', 13)}</button>
                </div>
              </div>
            `).join('')
          : `<div class="m-info-card lg-slab" style="padding:26px;text-align:center;color:var(--text-muted)">暂无片源收藏</div>`
        : `
          ${hist.length ? `<div style="display:flex;justify-content:flex-end;margin-bottom:10px"><button class="m-btn is-sm" data-action="open-sheet" data-sheet="confirm-clear-history">${icon('trash', 13)} 清空全部历史（保留收藏）</button></div>` : ''}
          ${hist.length
            ? hist.map((h) => `
                <div class="m-sheet-row" style="cursor:default">
                  <div style="min-width:0;flex:1;cursor:pointer" data-action="resume-history" data-history-key="${esc(h.key)}">
                    <div style="font-size:14px;font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(h.title)}</div>
                    <div style="font-size:12px;color:var(--text-muted)" class="tabular">${esc(h.siteName)} · ${esc(h.epLabel)} · ${formatTime(h.positionSec)} / ${formatTime(h.durationSec)}</div>
                  </div>
                  <button class="m-icon-orb" style="width:34px;height:34px" data-action="del-history" data-history-key="${esc(h.key)}" title="删除此条">${icon('trash', 15)}</button>
                </div>
              `).join('')
            : `<div class="m-info-card lg-slab" style="padding:26px;text-align:center;color:var(--text-muted)">暂无播放历史</div>`}
        `}
  `;
}

// ==================== 8. 设置 (TRUE iOS 26 / ANDROID GROUPED INSET SETTINGS — ZERO BOX-IN-BOX!) ====================
export function renderSettingsMobile(app) {
  const { store, ui } = app;
  const theme = store.state.theme;
  const validPans = PAN_PROVIDERS.filter((p) => store.state.panCreds[p.id]?.status === 'valid').length;
  const tempTotal = PAN_PROVIDERS.reduce((sum, p) => sum + (store.state.panCreds[p.id]?.tempFilesCount || 0), 0);

  return `
    <div class="m-set-brand lg-slab">
      <img src="${brandIconSrc(theme, 'transparent')}" alt="Irisoptic" />
      <div style="min-width:0;flex:1">
        <div style="font-size:17px;font-weight:750;letter-spacing:-0.015em">Irisoptic Mobile</div>
        <div style="margin-top:2px;font-size:12px;color:var(--text-muted)">${ui.form === 'tablet' ? '平板分栏模式' : '触控液态玻璃'} · TMDB ${store.state.tmdb.apiKey ? '已就绪' : '待配置'} · ${store.state.tvSources.length} 个电视源</div>
      </div>
    </div>

    <div class="m-theme-grid">
      <button class="m-theme-card ${theme === 'dark' ? 'is-selected' : ''}" data-action="set-theme" data-val="dark">
        <div class="m-theme-mini is-dark">
          <div class="m-theme-mini-bar"></div>
          <div class="m-theme-mini-dock"></div>
        </div>
        <div style="display:flex;align-items:center;justify-content:space-between;padding:0 2px">
          <span style="font-size:13px;font-weight:650">影院深色</span>
          <span class="m-status-tag ${theme === 'dark' ? 'is-ok' : 'is-info'}">${theme === 'dark' ? '使用中' : '切换'}</span>
        </div>
      </button>
      <button class="m-theme-card ${theme === 'light' ? 'is-selected' : ''}" data-action="set-theme" data-val="light">
        <div class="m-theme-mini is-light">
          <div class="m-theme-mini-bar"></div>
          <div class="m-theme-mini-dock"></div>
        </div>
        <div style="display:flex;align-items:center;justify-content:space-between;padding:0 2px">
          <span style="font-size:13px;font-weight:650">暖瓷浅色</span>
          <span class="m-status-tag ${theme === 'light' ? 'is-ok' : 'is-info'}">${theme === 'light' ? '使用中' : '切换'}</span>
        </div>
      </button>
    </div>

    <div class="m-set-label">播放与动效</div>
    <div class="m-set-group lg-slab">
      <button class="m-set-row" data-action="toggle-reduced-motion">
        <span class="m-set-ic" style="background:#6366F1">${icon('sun', 15)}</span>
        <div style="min-width:0;flex:1"><div style="font-size:14px;font-weight:600">减少动态效果</div><div style="font-size:12px;color:var(--text-muted)">减弱页面弹性与缩放过渡</div></div>
        <span class="m-switch ${store.state.reducedMotion ? 'is-on' : ''}"></span>
      </button>
      <button class="m-set-row" data-action="toggle-auto-next">
        <span class="m-set-ic" style="background:#E5A93C">${icon('next', 15)}</span>
        <div style="min-width:0;flex:1"><div style="font-size:14px;font-weight:600">点播自动连播下一集</div><div style="font-size:12px;color:var(--text-muted)">下集起播后自动刷新历史进度</div></div>
        <span class="m-switch ${store.state.autoNextEpisode ? 'is-on' : ''}"></span>
      </button>
      <button class="m-set-row" data-action="toggle-stats-always">
        <span class="m-set-ic" style="background:#1DB99C">${icon('stats', 15)}</span>
        <div style="min-width:0;flex:1"><div style="font-size:14px;font-weight:600">播放器指标常显</div><div style="font-size:12px;color:var(--text-muted)">单行展示真实分辨率与网速</div></div>
        <span class="m-switch ${store.state.statsAlwaysOn ? 'is-on' : ''}"></span>
      </button>
    </div>

    <div class="m-set-label">资料源、源包与电视订阅</div>
    <div class="m-set-group lg-slab">
      <button class="m-set-row" data-action="open-sheet" data-sheet="tmdb-config">
        <span class="m-set-ic" style="background:#0EA5E9">${icon('drama', 15)}</span>
        <div style="min-width:0;flex:1"><div style="font-size:14px;font-weight:600">TMDB API 与图片地址</div><div style="font-size:12px;color:var(--text-muted)">${store.state.tmdb.apiKey ? `默认地区 ${store.state.tmdb.defaultRegion} · 已配置` : '尚未配置 Key'}</div></div>
        <span class="m-status-tag ${store.state.tmdb.apiKey ? 'is-ok' : 'is-warn'}">${store.state.tmdb.apiKey ? '已就绪' : '待配置'}</span>
      </button>
      <button class="m-set-row" data-action="open-sheet" data-sheet="bgm-config">
        <span class="m-set-ic" style="background:#F25590">${icon('anime', 15)}</span>
        <div style="min-width:0;flex:1"><div style="font-size:14px;font-weight:600">Bangumi 番剧加速地址</div><div style="font-size:12px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(store.state.bangumi.accelBase)}</div></div>
        ${icon('chevronRight', 16)}
      </button>
      <button class="m-set-row" data-action="open-sheet" data-sheet="pack-config">
        <span class="m-set-ic" style="background:#8B5CF6">${icon('layers', 15)}</span>
        <div style="min-width:0;flex:1"><div style="font-size:14px;font-weight:600">点播源包（单活动包）</div><div style="font-size:12px;color:var(--text-muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${store.state.sourcePack ? esc(store.state.sourcePack.name) : '未安装点播源包'}</div></div>
        <span class="m-status-tag ${store.state.sourcePack ? 'is-ok' : 'is-warn'}">${store.state.sourcePack ? '已激活' : '未安装'}</span>
      </button>
      <button class="m-set-row" data-action="open-sheet" data-sheet="tv-sources">
        <span class="m-set-ic" style="background:#10B981">${icon('tv', 15)}</span>
        <div style="min-width:0;flex:1"><div style="font-size:14px;font-weight:600">电视订阅源（${store.state.tvSources.length} 个）</div><div style="font-size:12px;color:var(--text-muted)">手动刷新与坏源快照保护</div></div>
        ${icon('chevronRight', 16)}
      </button>
    </div>

    <div class="m-set-label">九大网盘与局域网协同</div>
    <div class="m-set-group lg-slab">
      <button class="m-set-row" data-action="open-route" data-route="pan-manager">
        <span class="m-set-ic" style="background:#D97706">${icon('folder', 15)}</span>
        <div style="min-width:0;flex:1"><div style="font-size:14px;font-weight:600">九大网盘凭据与 IrisopticTemp 清理</div><div style="font-size:12px;color:var(--text-muted)">已授权 ${validPans} / ${PAN_PROVIDERS.length} 家 · 待清理副本 ${tempTotal} 个</div></div>
        ${icon('chevronRight', 16)}
      </button>
      <button class="m-set-row" data-action="open-sheet" data-sheet="lan-send-tv">
        <span class="m-set-ic" style="background:#F04A36">${icon('qr', 15)}</span>
        <div style="min-width:0;flex:1"><div style="font-size:14px;font-weight:600">局域网发词给客厅 TV</div><div style="font-size:12px;color:var(--text-muted)">手机输入冷门外语片名一键推给电视</div></div>
        ${icon('chevronRight', 16)}
      </button>
    </div>

    <div class="m-set-label">演示数据状态</div>
    <div class="m-set-group lg-slab">
      <button class="m-set-row" data-action="preset-fresh">
        <span class="m-set-ic" style="background:#64748B">${icon('refresh', 15)}</span>
        <div style="min-width:0;flex:1"><div style="font-size:14px;font-weight:600">空状态复位</div><div style="font-size:12px;color:var(--text-muted)">验证无 Key / 无源包 / 无历史引导</div></div>
        ${icon('chevronRight', 16)}
      </button>
      <button class="m-set-row" data-action="preset-demo">
        <span class="m-set-ic" style="background:#E5A93C">${icon('check', 15)}</span>
        <div style="min-width:0;flex:1"><div style="font-size:14px;font-weight:600">恢复完整演示数据</div><div style="font-size:12px;color:var(--text-muted)">重新载入全部演示片库、源包与历史</div></div>
        ${icon('chevronRight', 16)}
      </button>
    </div>
  `;
}

// ==================== 8b. 独立九大网盘管理子页 (CLEAN GROUPED LIST — ZERO CRAMPED CARDS!) ====================
export function renderPanManagerMobile(app) {
  const { store } = app;
  return `
    <p style="margin:0 0 12px;font-size:12.5px;line-height:1.6;color:var(--text-secondary)">
      凭据仅保存在本机。「清凭据」不会触碰网盘文件，「清副本」仅定向清理 IrisopticTemp 下的已用完播放副本。
    </p>
    <div class="m-set-group lg-slab">
      ${PAN_PROVIDERS.map((p) => {
        const c = store.state.panCreds[p.id] || { status: 'none', tempFilesCount: 0 };
        return `
          <div class="m-set-row" style="cursor:default;flex-wrap:wrap;gap:10px">
            <div style="min-width:0;flex:1">
              <div style="display:flex;align-items:center;gap:8px">
                <strong style="font-size:14px">${esc(p.name)}</strong>
                <span class="m-status-tag ${c.status === 'valid' ? 'is-ok' : 'is-info'}">${c.status === 'valid' ? '已授权' : '未登录'}</span>
              </div>
              <div style="margin-top:2px;font-size:11.5px;color:var(--text-muted)">${esc(c.accountLabel || (p.methodLabels || []).join(' / '))}</div>
            </div>
            <div style="display:flex;gap:6px;flex-wrap:wrap">
              <button class="m-btn is-sm is-accent" data-action="open-pan-auth" data-pan-id="${p.id}">${c.status === 'valid' ? '重登' : '授权'}</button>
              ${c.status === 'valid' ? `<button class="m-btn is-sm" data-action="pan-clear" data-pan-id="${p.id}">清凭据</button>` : ''}
              ${c.tempFilesCount > 0 ? `<button class="m-btn is-sm" data-action="pan-clean-temp" data-pan-id="${p.id}">清副本(${c.tempFilesCount})</button>` : ''}
            </div>
          </div>
        `;
      }).join('')}
    </div>
  `;
}
