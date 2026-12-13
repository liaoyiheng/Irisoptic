/**
 * Irisoptic TV — Open-Canvas Apple TV + Liquid Glass Cinema Views:
 *  - 追剧 (Pure TMDB Home -> Independent Full-Screen Discover Filter Page)
 *  - 追番 (Full 7-Day Bangumi Broadcast Calendar w/ Daily & Weekly Views -> Independent Browse Page)
 *  - 作品详情 (Authentic TMDB & Bangumi Dossiers: Real Cast Portraits, Stills/Trailers, 1-10 Histogram, EP/SP)
 *    * ZERO fake direct source links: finding sources ALWAYS carries the work title into Search!
 *  - 人物 / 声优详情 (Portrait + Bio + Known-For Works -> Exact Back Restoration)
 */

import {
  DRAMA_ITEMS,
  ANIME_ITEMS,
  ANIME_WEEKDAYS,
  ANIME_DISCOVER_FILTERS,
  TMDB_DISCOVER_FILTERS,
  TODAY_WEEKDAY,
  PEOPLE,
  findWorkById,
} from '../../shared/data/catalog.js';
import { icon, formatTime } from '../../shared/core/icons.js';

export function escapeHtml(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function fmtCount(n) {
  if (!n && n !== 0) return '';
  if (n >= 10000) return `${(n / 10000).toFixed(1)}万`;
  return n.toLocaleString();
}

function renderContinueCard(item, idx, prefix) {
  const pct = Math.min(100, Math.max(4, Math.round((item.positionSec / Math.max(1, item.durationSec)) * 100)));
  const artHtml = item.cover
    ? `<img src="${escapeHtml(item.cover)}" alt="" loading="lazy" /><div class="cw-vignette"></div>`
    : `<div class="cw-editorial-art">
         <span class="cw-editorial-site">${escapeHtml(item.siteName)}</span>
         <span class="cw-editorial-monogram">${escapeHtml((item.title || '').slice(0, 6))}</span>
       </div>`;

  return `
    <button class="cw-card"
      data-focusable="true"
      data-focus-id="${prefix}-cw-${idx}"
      data-backdrop="${escapeHtml(item.cover || '')}"
      data-action="resume-history"
      data-history-key="${escapeHtml(item.key)}">
      <div class="cw-art">
        ${artHtml}
        <div class="cw-progress-track"><div class="cw-progress-fill" style="width:${pct}%"></div></div>
      </div>
      <div class="cw-meta">
        <div class="cw-title">${escapeHtml(item.title)}</div>
        <div class="cw-sub tabular">${escapeHtml(item.epLabel)} · ${formatTime(item.positionSec)} / ${formatTime(item.durationSec)} · ${escapeHtml(item.siteName)}</div>
      </div>
    </button>
  `;
}

export function renderPosterCard(work, focusId, subText, rankNum = null) {
  const artHtml = work.poster
    ? `<img src="${escapeHtml(work.poster)}" alt="" loading="lazy" />`
    : `<div class="poster-fallback">
         <span style="font-size:12px;letter-spacing:0.14em;opacity:0.58">${work.source === 'bangumi' ? 'BANGUMI' : 'TMDB'}</span>
         <div class="poster-fallback-name">${escapeHtml(work.title)}</div>
       </div>`;
  const rankHtml = rankNum
    ? `<span class="rank-badge tabular ${rankNum <= 3 ? `is-top${rankNum}` : ''}">#${String(rankNum).padStart(2, '0')}</span>`
    : '';

  return `
    <button class="poster-card"
      data-focusable="true"
      data-focus-id="${escapeHtml(focusId)}"
      data-backdrop="${escapeHtml(work.backdrop || work.poster || '')}"
      data-action="open-work"
      data-work-id="${escapeHtml(work.id)}">
      <div class="poster-art">${rankHtml}${artHtml}</div>
      <div class="poster-meta">
        <div class="poster-title">${escapeHtml(work.title)}</div>
        <div class="poster-sub tabular">${escapeHtml(subText)}</div>
      </div>
    </button>
  `;
}

function renderWideTmdbCard(work, focusId) {
  const imgSrc = work.backdrop || work.poster;
  const artHtml = imgSrc
    ? `<img src="${escapeHtml(imgSrc)}" alt="" loading="lazy" /><div class="cw-vignette"></div>`
    : `<div class="cw-editorial-art">
         <span class="cw-editorial-site">TMDB</span>
         <span class="cw-editorial-monogram">${escapeHtml(work.title.slice(0, 6))}</span>
       </div>`;
  const badgeLeft = work.certification || work.category;
  const badgeRight = work.rating ? `★ ${work.rating.toFixed(1)}` : 'TMDB';
  const overlaySub = work.networks?.length ? `${work.networks[0]} · ${work.statusLabel}` : work.statusLabel;

  return `
    <button class="strip-card"
      data-focusable="true"
      data-focus-id="${escapeHtml(focusId)}"
      data-backdrop="${escapeHtml(imgSrc || '')}"
      data-action="open-work"
      data-work-id="${escapeHtml(work.id)}">
      <div class="strip-art">
        ${artHtml}
        <span class="strip-badge-tl">${escapeHtml(badgeLeft)}</span>
        <span class="strip-badge-tr tabular">${escapeHtml(badgeRight)}</span>
        <div class="strip-overlay-bl">${escapeHtml(overlaySub)}</div>
      </div>
      <div class="cw-meta">
        <div class="cw-title">${escapeHtml(work.title)}</div>
        <div class="cw-sub tabular">${escapeHtml(work.year)} · ${escapeHtml((work.genreLabels || []).join(' / '))}${work.voteCount ? ` · ${fmtCount(work.voteCount)}人评` : ''}</div>
      </div>
    </button>
  `;
}

function renderBangumiAirCard(anime, focusId) {
  const imgSrc = anime.backdrop || anime.poster;
  const artHtml = imgSrc
    ? `<img src="${escapeHtml(imgSrc)}" alt="" loading="lazy" /><div class="cw-vignette"></div>`
    : `<div class="cw-editorial-art">
         <span class="cw-editorial-site">BANGUMI</span>
         <span class="cw-editorial-monogram">${escapeHtml(anime.title.slice(0, 6))}</span>
       </div>`;
  const epPct = anime.totalEpisodes
    ? Math.min(100, Math.round(((anime.airedEpisodes || 1) / anime.totalEpisodes) * 100))
    : 40;

  return `
    <button class="strip-card"
      data-focusable="true"
      data-focus-id="${escapeHtml(focusId)}"
      data-backdrop="${escapeHtml(imgSrc || '')}"
      data-action="open-work"
      data-work-id="${escapeHtml(anime.id)}">
      <div class="strip-art">
        ${artHtml}
        <span class="strip-badge-tl tabular">${escapeHtml((anime.airTime || '').replace(/\s*JST/i, ''))}</span>
        ${anime.rank ? `<span class="strip-badge-tr tabular">Rank #${anime.rank}</span>` : ''}
        <div class="strip-overlay-bl tabular" style="bottom:20px">
          ${anime.airedEpisodes ? `更新至 第 ${anime.airedEpisodes} / ${anime.totalEpisodes} 话` : escapeHtml(anime.statusLabel)}
          ${anime.collection?.doing ? ` · ${fmtCount(anime.collection.doing)}人在看` : ''}
        </div>
        <div class="cw-progress-track"><div class="cw-progress-fill" style="width:${epPct}%;background:var(--accent-solid)"></div></div>
      </div>
      <div class="cw-meta">
        <div class="cw-title">${escapeHtml(anime.title)}</div>
        <div class="cw-sub tabular">${anime.rating ? `★ ${anime.rating.toFixed(1)}` : '暂无评分'}${anime.studio ? ` · ${escapeHtml(anime.studio)}` : ''} · ${escapeHtml((anime.tags || []).slice(0, 2).join(' / '))}</div>
      </div>
    </button>
  `;
}

export function filterDramaItems(discover) {
  let list = DRAMA_ITEMS.filter((item) => {
    if (discover.mediaType === 'movie' && item.mediaType !== 'movie') return false;
    if (discover.mediaType === 'tv' && item.mediaType !== 'tv') return false;
    if (discover.genre !== 'all' && !(item.genres || []).includes(discover.genre)) return false;
    if (discover.originRegion !== 'all' && item.originRegion !== discover.originRegion) return false;
    if (discover.year !== '全部年份' && item.year !== discover.year) return false;
    if (discover.mediaType === 'tv' && discover.status !== 'all' && item.status !== discover.status) return false;
    return true;
  });
  if (discover.sort === 'vote_average.desc') {
    list = [...list].sort((a, b) => (b.rating || 0) - (a.rating || 0));
  } else if (discover.sort.includes('date')) {
    list = [...list].sort((a, b) => Number(b.year) - Number(a.year));
  } else {
    list = [...list].sort((a, b) => (b.popularity || 0) - (a.popularity || 0));
  }
  return list;
}

export function filterAnimeItems(criteria) {
  let list = ANIME_ITEMS.filter((item) => {
    if (criteria.season !== '全部季度' && (item.season || '2026 秋季新番') !== criteria.season) return false;
    if (criteria.tag !== '全部题材' && !(item.tags || []).includes(criteria.tag)) return false;
    return true;
  });
  if (criteria.sort === 'score.desc') {
    list = [...list].sort((a, b) => (b.rating || 0) - (a.rating || 0));
  } else if (criteria.sort === 'doing.desc') {
    list = [...list].sort((a, b) => (b.collection?.doing || 0) - (a.collection?.doing || 0));
  } else {
    list = [...list].sort((a, b) => (a.rank || 9999) - (b.rank || 9999));
  }
  return list;
}

// ==================== 1. 追剧 (PURE CURATED TMDB HOME) ====================
export function renderDramaView(app) {
  const { store, ui } = app;
  if (!store.state.tmdb.apiKey) {
    return `
      <div class="onboarding-stage stage-enter">
        <div class="onboarding-glass lg-slab">
          <h1 style="margin:0;font-size:34px;font-weight:500;letter-spacing:0.01em">配置 TMDB 资料库</h1>
          <p style="margin:14px 0 0;font-size:16px;line-height:1.68;color:var(--text-secondary)">
            追剧片单、演职人员与分类筛选需使用你自备的 TMDB API Key（支持独立配置 API 与图片加速地址）。配置完成后将自动回到追剧页加载；你也可以按上键随时切去追番、直播或电视。
          </p>
          <div class="cinema-hero-actions" style="margin-top:28px">
            <button class="tv-btn is-primary" data-focusable="true" data-focus-id="onboard-tmdb" data-action="open-tmdb-setup">
              ${icon('settings', 19)} 前往配置 TMDB Key
            </button>
            <button class="tv-btn" data-focusable="true" data-focus-id="onboard-search" data-action="nav-route" data-route="search">
              ${icon('search', 19)} 直接通用片源搜索
            </button>
          </div>
        </div>
      </div>
    `;
  }

  const heroPool = ['tmdb-beacon', 'tmdb-silent-train', 'tmdb-sunlit']
    .map((id) => DRAMA_ITEMS.find((x) => x.id === id))
    .filter(Boolean);
  const heroIdx = Math.max(0, Math.min(heroPool.length - 1, ui.dramaHeroIdx || 0));
  const hero = heroPool[heroIdx] || DRAMA_ITEMS[0];
  const cwList = store.getContinueWatching('drama');
  const heroHistory = cwList.find((h) => h.workId === hero.id);
  const heroFav = store.isWorkFavorite(hero.id);
  const trending = [...DRAMA_ITEMS].sort((a, b) => (b.popularity || 0) - (a.popularity || 0));
  const onAirItems = DRAMA_ITEMS.filter((w) => ['tmdb-beacon', 'tmdb-glacier', 'tmdb-kitchen', 'tmdb-silent-train', 'tmdb-sunlit'].includes(w.id));

  return `
    <div class="stage-enter">
      <!-- 76% Full-Bleed Apple TV+ Cinema Hero (Swipeable on Tablet!) -->
      <section class="cinema-hero" data-swipe-hero="drama">
        <div class="cinema-hero-inner">
          <div class="cinema-hero-copy">
            <div class="hero-lockup-sub">${escapeHtml(hero.originalTitle || 'TMDB FEATURED')}</div>
            <h1 class="cinema-hero-title">${escapeHtml(hero.title)}</h1>
            <div class="cinema-hero-meta tabular">
              ${hero.rating ? `<span class="score">★ ${hero.rating.toFixed(1)}</span>` : ''}
              ${hero.voteCount ? `<span>(${fmtCount(hero.voteCount)})</span>` : ''}
              ${hero.certification ? `<span class="meta-badge">${escapeHtml(hero.certification)}</span>` : ''}
              <span class="dot"></span>
              <span>${hero.year}</span>
              ${hero.networks?.length ? `<span class="dot"></span><span>${escapeHtml(hero.networks[0])}</span>` : ''}
              <span class="dot"></span>
              <span>${escapeHtml(hero.genreLabels.join(' / '))}</span>
              <span class="dot"></span>
              <span>${escapeHtml(hero.statusLabel)}</span>
            </div>
            ${hero.tagline ? `<p class="hero-tagline">「${escapeHtml(hero.tagline)}」</p>` : ''}
            <p class="cinema-hero-synopsis">${escapeHtml(hero.synopsis)}</p>
            <div class="cinema-hero-actions">
              <button class="tv-btn is-primary"
                data-focusable="true"
                data-focus-id="drama-hero-play"
                data-backdrop="${escapeHtml(hero.backdrop)}"
                data-action="${heroHistory ? 'resume-history' : 'search-for-work'}"
                data-history-key="${escapeHtml(heroHistory?.key || '')}"
                data-query="${escapeHtml(hero.title)}"
                data-work-id="${hero.id}">
                ${icon(heroHistory ? 'play' : 'search', 18)}
                <span>${heroHistory ? `继续观看 · ${heroHistory.epLabel}` : '全站搜索片源'}</span>
              </button>
              <button class="tv-btn"
                data-focusable="true"
                data-focus-id="drama-hero-detail"
                data-backdrop="${escapeHtml(hero.backdrop)}"
                data-action="open-work"
                data-work-id="${hero.id}">
                影片档案
              </button>
              <button class="tv-btn is-icon-only ${heroFav ? 'is-selected' : ''}"
                data-focusable="true"
                data-focus-id="drama-hero-fav"
                data-backdrop="${escapeHtml(hero.backdrop)}"
                data-action="toggle-work-fav"
                data-work-id="${hero.id}"
                aria-label="${heroFav ? '取消收藏' : '收藏作品'}"
                title="${heroFav ? '取消收藏' : '收藏作品'}">
                ${icon(heroFav ? 'heartFilled' : 'heart', 19)}
              </button>
              <button class="tv-btn"
                data-focusable="true"
                data-focus-id="drama-hero-discover"
                data-backdrop="${escapeHtml(hero.backdrop)}"
                data-action="open-discover-page"
                data-media-type="tv">
                ${icon('filter', 17)}
                <span>分类筛选</span>
              </button>
            </div>
          </div>
          <div class="hero-dots" aria-label="精选轮播切换">
            ${heroPool
              .map(
                (item, idx) => `
                <button class="hero-dot ${idx === heroIdx ? 'is-active' : ''}"
                  type="button"
                  data-focusable="true"
                  data-focus-id="drama-hero-dot-${idx}"
                  data-backdrop="${escapeHtml(item.backdrop)}"
                  data-action="switch-drama-hero"
                  data-hero-idx="${idx}"
                  aria-label="切换精选：${escapeHtml(item.title)}"
                  title="${escapeHtml(item.title)}"></button>`
              )
              .join('')}
          </div>
        </div>
      </section>

      ${cwList.length ? `
        <section class="shelf">
          <div class="shelf-head">
            <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">继续观看</h2></div>
            <span class="shelf-sub">按片源站点独立记录进度</span>
          </div>
          <div class="shelf-rail" data-rail-id="drama-cw">
            ${cwList.map((item, i) => renderContinueCard(item, i, 'drama')).join('')}
          </div>
        </section>
      ` : ''}

      <section class="shelf">
        <div class="shelf-head">
          <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">本周热门 TOP 榜</h2></div>
          <div class="pill-strip">
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="drama-q-tv" data-action="open-discover-page" data-media-type="tv">剧集片库</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="drama-q-movie" data-action="open-discover-page" data-media-type="movie">电影片库</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="drama-q-doc" data-action="open-discover-page" data-media-type="tv" data-genre="documentary">纪录片</button>
            <button class="tv-btn is-compact" data-focusable="true" data-focus-id="drama-q-var" data-action="open-discover-page" data-media-type="tv" data-genre="variety">综艺</button>
          </div>
        </div>
        <div class="shelf-rail" data-rail-id="drama-main">
          ${trending
            .map((w, i) =>
              renderPosterCard(
                w,
                `drama-poster-${i}`,
                `${w.year} · ${w.category}${w.rating ? ` · ★ ${w.rating.toFixed(1)}` : ''}${w.certification ? ` · ${w.certification}` : ''}`,
                i < 6 ? i + 1 : null
              )
            )
            .join('')}
        </div>
      </section>

      <section class="shelf">
        <div class="shelf-head">
          <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">正在热播与院线新片</h2></div>
          <span class="shelf-sub">TMDB On The Air · Now Playing（16:9 剧照流）</span>
        </div>
        <div class="shelf-rail" data-rail-id="drama-onair">
          ${onAirItems.map((w, i) => renderWideTmdbCard(w, `drama-wide-${i}`)).join('')}
        </div>
      </section>

      <section class="shelf">
        <div class="shelf-head">
          <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">高分口碑与边界样例</h2></div>
          <span class="shelf-sub">含高亮画面、超长标题与缺元数据校验</span>
        </div>
        <div class="shelf-rail" data-rail-id="drama-special">
          ${DRAMA_ITEMS.filter((w) => ['tmdb-glacier', 'tmdb-kitchen', 'tmdb-sunlit', 'tmdb-longtitle', 'tmdb-missing-meta'].includes(w.id))
            .map((w, i) =>
              renderPosterCard(
                w,
                `drama-spec-${i}`,
                `${w.year} · ${w.category}${w.rating ? ` · ★ ${w.rating.toFixed(1)}` : ' · 缺资料仍可找源'}`
              )
            )
            .join('')}
        </div>
      </section>
    </div>
  `;
}

// ==================== 2. 独立二级页：TMDB 分类筛选（DISCOVER） ====================
export function renderDiscoverView(app) {
  const { store, ui } = app;
  const d = ui.discover;
  const isMovie = d.mediaType === 'movie';
  const spec = isMovie ? TMDB_DISCOVER_FILTERS.movie : TMDB_DISCOVER_FILTERS.tv;
  const results = filterDramaItems(d);
  const activeLabels = [];
  if (d.genre !== 'all') activeLabels.push(spec.genres.find((g) => g.id === d.genre)?.label);
  if (d.originRegion !== 'all') activeLabels.push(spec.originRegions.find((r) => r.id === d.originRegion)?.label);
  if (!isMovie && d.status !== 'all') activeLabels.push(spec.statuses?.find((st) => st.id === d.status)?.label);
  if (d.year !== '全部年份') activeLabels.push(d.year);

  return `
    <div class="discover-page stage-enter">
      <div class="discover-header">
        <div>
          <div class="hero-lockup-sub">TMDB ${isMovie ? 'MOVIE' : 'TV'} DISCOVER · 独立分类索引</div>
          <h1 class="discover-title">共 ${results.length} 部${isMovie ? '电影' : '剧集 / 纪录 / 综艺'}${activeLabels.filter(Boolean).length ? `<span class="discover-summary-pill">${escapeHtml(activeLabels.filter(Boolean).join(' · '))}</span>` : ''}</h1>
        </div>
        <div class="pill-strip">
          <button class="tv-btn is-compact ${d.mediaType === 'tv' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-m-tv" data-action="discover-set" data-field="mediaType" data-value="tv">剧集 / 纪录 / 综艺</button>
          <button class="tv-btn is-compact ${d.mediaType === 'movie' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-m-movie" data-action="discover-set" data-field="mediaType" data-value="movie">电影</button>
          <button class="tv-btn is-compact" data-focusable="true" data-focus-id="disc-reset" data-action="discover-reset">重置条件</button>
          <button class="tv-btn is-compact" data-focusable="true" data-focus-id="disc-back" data-action="go-back">${icon('back', 16)} 返回追剧</button>
        </div>
      </div>

      <div class="filter-panel lg-slab">
        <div class="filter-row">
          <span class="filter-row-label">类型</span>
          <div class="pill-strip">
            ${spec.genres.map((g, i) => `
              <button class="tv-btn is-compact ${d.genre === g.id ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-g-${i}" data-action="discover-set" data-field="genre" data-value="${g.id}">${escapeHtml(g.label)}</button>
            `).join('')}
          </div>
        </div>
        <div class="filter-row">
          <span class="filter-row-label">出品地区</span>
          <div class="pill-strip">
            ${spec.originRegions.map((r, i) => `
              <button class="tv-btn is-compact ${d.originRegion === r.id ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-r-${i}" data-action="discover-set" data-field="originRegion" data-value="${r.id}">${escapeHtml(r.label)}</button>
            `).join('')}
            <span style="font-size:12px;color:var(--text-muted);margin-left:6px">仅作用于本次查询（独立于默认地区 ${store.state.tmdb.defaultRegion}）</span>
          </div>
        </div>
        ${!isMovie && spec.statuses ? `
          <div class="filter-row">
            <span class="filter-row-label">连载状态</span>
            <div class="pill-strip">
              ${spec.statuses.map((st, i) => `
                <button class="tv-btn is-compact ${d.status === st.id ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-st-${i}" data-action="discover-set" data-field="status" data-value="${st.id}">${escapeHtml(st.label)}</button>
              `).join('')}
            </div>
          </div>
        ` : ''}
        <div class="filter-row">
          <span class="filter-row-label">年份</span>
          <div class="pill-strip">
            ${spec.years.map((y, i) => `
              <button class="tv-btn is-compact ${d.year === y ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-y-${i}" data-action="discover-set" data-field="year" data-value="${y}">${y}</button>
            `).join('')}
          </div>
        </div>
        <div class="filter-row">
          <span class="filter-row-label">排序</span>
          <div class="pill-strip">
            ${spec.sorts.map((s, i) => `
              <button class="tv-btn is-compact ${d.sort === s.id ? 'is-selected' : ''}" data-focusable="true" data-focus-id="disc-s-${i}" data-action="discover-set" data-field="sort" data-value="${s.id}">${escapeHtml(s.label)}</button>
            `).join('')}
          </div>
        </div>
      </div>

      ${results.length ? `
        <div class="poster-grid-5">
          ${results
            .map((w, i) =>
              renderPosterCard(
                w,
                `disc-res-${i}`,
                `${w.year} · ${w.category}${w.rating ? ` · ★ ${w.rating.toFixed(1)}` : ''}${w.originLabel ? ` · ${w.originLabel}` : ''}`
              )
            )
            .join('')}
        </div>
      ` : `
        <div class="glass-panel lg-slab" style="padding:36px;text-align:center">
          <div style="font-size:18px;font-weight:550">当前组合条件下暂无匹配作品</div>
          <p style="margin:8px 0 18px;font-size:14px;color:var(--text-muted)">可按上方「重置条件」恢复全部片库</p>
          <button class="tv-btn is-primary is-compact" data-focusable="true" data-focus-id="disc-empty-reset" data-action="discover-reset">重置筛选条件</button>
        </div>
      `}
    </div>
  `;
}

// ==================== 3. 追番 (FULL 7-DAY BANGUMI BROADCAST CALENDAR) ====================
export function renderAnimeView(app) {
  const { store, ui } = app;
  const activeDay = ui.animeWeekday || TODAY_WEEKDAY;
  const calMode = ui.animeCalMode || 'day';
  const dayItems = ANIME_ITEMS
    .filter((a) => a.weekday === activeDay)
    .sort((a, b) => String(a.airTime || '99:99').localeCompare(String(b.airTime || '99:99')));
  const lead = dayItems[0] || ANIME_ITEMS[0];
  const cwList = store.getContinueWatching('anime');
  const leadFav = store.isWorkFavorite(lead.id);

  // Ordered Mon..Sun for weekly scan
  const weekOrder = ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'];

  return `
    <div class="stage-enter">
      <section class="cinema-hero is-anime-hero">
        <div class="cinema-hero-inner">
          <div class="cinema-hero-copy">
            <div class="hero-lockup-sub">${escapeHtml(lead.originalTitle || 'BANGUMI ON AIR')}</div>
            <h1 class="cinema-hero-title">${escapeHtml(lead.title)}</h1>
            <div class="cinema-hero-meta tabular">
              ${lead.rating ? `<span class="score">★ ${lead.rating.toFixed(1)}</span>` : ''}
              ${lead.rank ? `<span class="meta-badge">Rank #${lead.rank}</span>` : ''}
              ${lead.collection?.doing ? `<span class="dot"></span><span>${fmtCount(lead.collection.doing)} 人在看</span>` : ''}
              ${lead.studio ? `<span class="dot"></span><span>${escapeHtml(lead.studio)}</span>` : ''}
              <span class="dot"></span>
              <span>${escapeHtml(lead.airTime)}</span>
              <span class="dot"></span>
              <span>${escapeHtml(lead.statusLabel)}</span>
            </div>
            <div class="cinema-hero-actions" style="margin-top:16px">
              <button class="tv-btn is-primary is-compact"
                data-focusable="true"
                data-focus-id="anime-hero-detail"
                data-backdrop="${escapeHtml(lead.backdrop || '')}"
                data-action="open-work"
                data-work-id="${lead.id}">
                番剧档案
              </button>
              <button class="tv-btn is-compact"
                data-focusable="true"
                data-focus-id="anime-hero-search"
                data-backdrop="${escapeHtml(lead.backdrop || '')}"
                data-action="search-for-work"
                data-query="${escapeHtml(lead.title)}">
                ${icon('search', 16)} 全站找片源
              </button>
              <button class="tv-btn is-icon-only is-compact ${leadFav ? 'is-selected' : ''}"
                data-focusable="true"
                data-focus-id="anime-hero-fav"
                data-backdrop="${escapeHtml(lead.backdrop || '')}"
                data-action="toggle-work-fav"
                data-work-id="${lead.id}"
                aria-label="${leadFav ? '取消收藏' : '收藏番剧'}">
                ${icon(leadFav ? 'heartFilled' : 'heart', 18)}
              </button>
            </div>
          </div>
        </div>
      </section>

      <!-- Calendar Bar: 7-Day Instant-Focus Capsule + Daily/Weekly View Toggle + Independent Browse -->
      <div class="cal-bar-row">
        <div class="weekday-capsule lg-glass" data-rail-id="anime-weekdays">
          ${weekOrder.map((dayId) => {
            const d = ANIME_WEEKDAYS.find((x) => x.id === dayId);
            const isToday = d.id === TODAY_WEEKDAY;
            const isSelected = d.id === activeDay && calMode === 'day';
            const cnt = ANIME_ITEMS.filter((a) => a.weekday === d.id).length;
            return `
              <button class="tv-btn is-compact ${isSelected ? 'is-selected' : ''}"
                data-focusable="true"
                data-focus-id="anime-day-${d.id}"
                data-focus-activate="anime-day"
                data-action="set-anime-day"
                data-day="${d.id}">
                ${isToday ? `${d.label}·今日` : d.label} <span class="tabular" style="opacity:0.65;font-size:12px">${cnt}</span>
              </button>
            `;
          }).join('')}
        </div>

        <div class="pill-strip">
          <button class="tv-btn is-compact ${calMode === 'day' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="anime-mode-day" data-action="set-anime-cal-mode" data-mode="day">按日时刻表</button>
          <button class="tv-btn is-compact ${calMode === 'week' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="anime-mode-week" data-action="set-anime-cal-mode" data-mode="week">一周总览</button>
          <button class="tv-btn is-compact" data-focusable="true" data-focus-id="anime-open-browse" data-action="open-anime-discover">${icon('filter', 15)} 全部番剧筛选</button>
        </div>
      </div>

      ${calMode === 'day' ? `
        <section class="shelf" style="margin-top:6px">
          <div class="shelf-head">
            <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">${ANIME_WEEKDAYS.find((x) => x.id === activeDay)?.label || '今日'}放送时刻表</h2></div>
            <span class="shelf-sub">Bangumi /calendar · 共 ${dayItems.length} 部动画更新（左右移动星期即时切换）</span>
          </div>
          <div class="shelf-rail" data-rail-id="anime-day-rail">
            ${dayItems.map((a, i) => renderBangumiAirCard(a, `anime-day-card-${i}`)).join('')}
          </div>
        </section>
      ` : `
        <div class="week-grid">
          ${weekOrder.map((dayId) => {
            const d = ANIME_WEEKDAYS.find((x) => x.id === dayId);
            const items = ANIME_ITEMS.filter((a) => a.weekday === dayId);
            const isToday = dayId === TODAY_WEEKDAY;
            return `
              <div class="week-row lg-glass ${isToday ? 'is-today' : ''}">
                <div class="week-day-col">
                  <span class="week-day-name">${d.label}${isToday ? ' · 今日' : ''}</span>
                  <span class="week-day-count tabular">${items.length} 部放送</span>
                </div>
                <div class="week-cards-strip">
                  ${items.map((a, idx) => `
                    <button class="week-mini-card"
                      data-focusable="true"
                      data-focus-id="wk-${dayId}-${idx}"
                      data-backdrop="${escapeHtml(a.backdrop || a.poster || '')}"
                      data-action="open-work"
                      data-work-id="${a.id}">
                      ${a.poster ? `<img src="${escapeHtml(a.poster)}" alt="" />` : `<div style="width:72px;height:52px;border-radius:10px;background:var(--bg-elevated);display:flex;align-items:center;justify-content:center;font-size:11px;color:var(--text-muted)">BGM</div>`}
                      <div style="min-width:0;flex:1">
                        <div class="row-title">${escapeHtml(a.title)}</div>
                        <div class="row-sub tabular">${escapeHtml(a.airTime)}${a.rating ? ` · ★ ${a.rating.toFixed(1)}` : ''}</div>
                      </div>
                    </button>
                  `).join('')}
                </div>
              </div>
            `;
          }).join('')}
        </div>
      `}

      ${cwList.length ? `
        <section class="shelf">
          <div class="shelf-head">
            <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">追番继续观看</h2></div>
            <span class="shelf-sub">本地观看进度</span>
          </div>
          <div class="shelf-rail" data-rail-id="anime-cw">
            ${cwList.map((item, i) => renderContinueCard(item, i, 'anime')).join('')}
          </div>
        </section>
      ` : ''}

      <section class="shelf">
        <div class="shelf-head">
          <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">Bangumi 当季高分榜 TOP</h2></div>
          <span class="shelf-sub">按站内 Rank 与评分排序 · 含边界缺资料样例</span>
        </div>
        <div class="shelf-rail" data-rail-id="anime-all">
          ${[...ANIME_ITEMS]
            .sort((a, b) => (a.rank || 9999) - (b.rank || 9999))
            .map((a, i) =>
              renderPosterCard(
                a,
                `anime-all-${i}`,
                `${a.rank ? `#${a.rank} · ` : ''}${a.rating ? `★ ${a.rating.toFixed(1)}` : '暂无评分'}${a.studio ? ` · ${a.studio}` : ''}`,
                i < 6 ? i + 1 : null
              )
            ).join('')}
        </div>
      </section>
    </div>
  `;
}

// ==================== 4. 独立二级页：Bangumi 全部番剧筛选 ====================
export function renderAnimeDiscoverView(app) {
  const { ui } = app;
  const f = ui.animeDiscover;
  const results = filterAnimeItems(f);

  return `
    <div class="discover-page stage-enter">
      <div class="discover-header">
        <div>
          <div class="hero-lockup-sub">BANGUMI SUBJECT INDEX · 独立番剧筛选</div>
          <h1 class="discover-title">共 ${results.length} 部动画</h1>
        </div>
        <div class="pill-strip">
          <button class="tv-btn is-compact" data-focusable="true" data-focus-id="adisc-reset" data-action="anime-discover-reset">重置条件</button>
          <button class="tv-btn is-compact" data-focusable="true" data-focus-id="adisc-back" data-action="go-back">${icon('back', 16)} 返回放送日历</button>
        </div>
      </div>

      <div class="filter-panel lg-slab">
        <div class="filter-row">
          <span class="filter-row-label">季度</span>
          <div class="pill-strip">
            ${ANIME_DISCOVER_FILTERS.seasons.map((s, i) => `
              <button class="tv-btn is-compact ${f.season === s ? 'is-selected' : ''}" data-focusable="true" data-focus-id="adisc-s-${i}" data-action="anime-discover-set" data-field="season" data-value="${s}">${s}</button>
            `).join('')}
          </div>
        </div>
        <div class="filter-row">
          <span class="filter-row-label">题材标签</span>
          <div class="pill-strip">
            ${ANIME_DISCOVER_FILTERS.tags.map((t, i) => `
              <button class="tv-btn is-compact ${f.tag === t ? 'is-selected' : ''}" data-focusable="true" data-focus-id="adisc-t-${i}" data-action="anime-discover-set" data-field="tag" data-value="${t}">${t}</button>
            `).join('')}
          </div>
        </div>
        <div class="filter-row">
          <span class="filter-row-label">排序</span>
          <div class="pill-strip">
            ${ANIME_DISCOVER_FILTERS.sorts.map((so, i) => `
              <button class="tv-btn is-compact ${f.sort === so.id ? 'is-selected' : ''}" data-focusable="true" data-focus-id="adisc-o-${i}" data-action="anime-discover-set" data-field="sort" data-value="${so.id}">${so.label}</button>
            `).join('')}
          </div>
        </div>
      </div>

      <div class="poster-grid-5">
        ${results
          .map((a, i) =>
            renderPosterCard(
              a,
              `adisc-res-${i}`,
              `${a.rank ? `Rank #${a.rank} · ` : ''}${a.rating ? `★ ${a.rating.toFixed(1)}` : '暂无评分'}${a.collection?.doing ? ` · ${fmtCount(a.collection.doing)}在看` : ''}`
            )
          )
          .join('')}
      </div>
    </div>
  `;
}

// ==================== 5. 作品二级档案页（TMDB / BANGUMI 真实元数据 · 全站搜片源） ====================
export function renderWorkDetailView(app, workId) {
  const { store, ui } = app;
  const work = findWorkById(workId) || DRAMA_ITEMS[0];
  const isFav = store.isWorkFavorite(work.id);
  const isBangumi = work.source === 'bangumi';
  const related = (work.relatedIds || []).map((id) => findWorkById(id)).filter(Boolean);

  const posterHtml = work.poster
    ? `<img src="${escapeHtml(work.poster)}" alt="" />`
    : `<div class="poster-fallback">
         <span style="font-size:12px;letter-spacing:0.14em;opacity:0.58">${isBangumi ? 'BANGUMI' : 'TMDB'}</span>
         <div class="poster-fallback-name">${escapeHtml(work.title)}</div>
       </div>`;

  const epTab = ui.detailEpTab || 'main';
  const allChapters = work.chapters || [];
  const hasSp = allChapters.some((c) => c.type === 1);
  const visibleChapters = allChapters.filter((c) => (epTab === 'sp' ? c.type === 1 : c.type !== 1));

  // Bangumi 1..10 rating histogram + collection + infobox
  let bangumiStatsHtml = '';
  if (isBangumi && work.ratingCounts) {
    const scores = [10, 9, 8, 7, 6, 5, 4, 3, 2, 1];
    const maxCnt = Math.max(1, ...scores.map((k) => work.ratingCounts[k] || 0));
    bangumiStatsHtml = `
      <div class="dossier-grid">
        <div class="dossier-slab lg-slab">
          <h3 class="dossier-slab-title"><i class="realm-pip"></i><span>Bangumi 评分分布（${fmtCount(work.ratingTotal)} 人）</span></h3>
          <div class="bgm-hist tabular">
            ${scores
              .map((s) => {
                const cnt = work.ratingCounts[s] || 0;
                const wPct = Math.round((cnt / maxCnt) * 100);
                return `
                  <div class="bgm-hist-row">
                    <span>${s}</span>
                    <div class="bgm-hist-track"><div class="bgm-hist-fill" style="width:${wPct}%"></div></div>
                    <span style="text-align:right">${cnt}</span>
                  </div>`;
              })
              .join('')}
          </div>
        </div>
        <div class="dossier-slab lg-slab">
          <h3 class="dossier-slab-title"><i class="realm-pip"></i><span>收藏统计与制作档案（Infobox）</span></h3>
          ${work.collection ? `
            <div class="info-kv-row"><span class="info-kv-label">在看 / 看过 / 想看</span><span class="info-kv-val tabular">${work.collection.doing.toLocaleString()} / ${work.collection.collect.toLocaleString()} / ${work.collection.wish.toLocaleString()}</span></div>
            <div class="info-kv-row"><span class="info-kv-label">搁置 / 抛弃</span><span class="info-kv-val tabular">${work.collection.on_hold.toLocaleString()} / ${work.collection.dropped.toLocaleString()}</span></div>
          ` : ''}
          ${(work.infobox || [])
            .slice(0, 6)
            .map((row) => `<div class="info-kv-row"><span class="info-kv-label">${escapeHtml(row.key)}</span><span class="info-kv-val">${escapeHtml(row.value)}</span></div>`)
            .join('')}
        </div>
      </div>
    `;
  }

  // TMDB Dossier metadata slab (authentic /tv/{id} & /movie/{id} fields)
  let tmdbDossierHtml = '';
  if (!isBangumi && (work.directors?.length || work.networks?.length || work.imdbId)) {
    tmdbDossierHtml = `
      <div class="dossier-grid">
        <div class="dossier-slab lg-slab">
          <h3 class="dossier-slab-title"><i class="realm-pip"></i><span>TMDB 演职与发行</span></h3>
          <div class="info-kv-row"><span class="info-kv-label">导演</span><span class="info-kv-val">${escapeHtml((work.directors || []).join(' / ') || '—')}</span></div>
          <div class="info-kv-row"><span class="info-kv-label">编剧</span><span class="info-kv-val">${escapeHtml((work.writers || []).join(' / ') || '—')}</span></div>
          <div class="info-kv-row"><span class="info-kv-label">播出网络 / 出品</span><span class="info-kv-val">${escapeHtml((work.networks || []).join(' / ') || '—')}</span></div>
          <div class="info-kv-row"><span class="info-kv-label">原始语言</span><span class="info-kv-val">${escapeHtml(work.language || '—')}</span></div>
        </div>
        <div class="dossier-slab lg-slab">
          <h3 class="dossier-slab-title"><i class="realm-pip"></i><span>TMDB 影片档案</span></h3>
          <div class="info-kv-row"><span class="info-kv-label">首播 / 上映日期</span><span class="info-kv-val tabular">${escapeHtml(work.releaseDate || work.year)}</span></div>
          <div class="info-kv-row"><span class="info-kv-label">分级</span><span class="info-kv-val">${escapeHtml(work.certification || '未分级')}</span></div>
          <div class="info-kv-row"><span class="info-kv-label">${work.seasons?.length ? '分季规模' : '片长'}</span><span class="info-kv-val tabular">${work.seasons?.length ? `${work.seasons[0].name} · 共 ${work.seasons[0].episodeCount} 集` : work.runtimeMinutes ? `${work.runtimeMinutes} 分钟` : escapeHtml(work.durationLabel || '—')}</span></div>
          ${work.budget ? `<div class="info-kv-row"><span class="info-kv-label">制作预算 / 票房</span><span class="info-kv-val tabular">${escapeHtml(work.budget)} / ${escapeHtml(work.revenue || '—')}</span></div>` : `<div class="info-kv-row"><span class="info-kv-label">IMDb ID</span><span class="info-kv-val tabular">${escapeHtml(work.imdbId || '—')}</span></div>`}
        </div>
      </div>
    `;
  }

  return `
    <div class="detail-wrap stage-enter">
      <div class="detail-hero">
        <div class="detail-poster">${posterHtml}</div>
        <div class="detail-info">
          <div class="hero-lockup-sub">${isBangumi ? 'BANGUMI 元数据档案 · 不含播放源' : 'TMDB 元数据档案 · 不含播放源'}</div>
          <h1>${escapeHtml(work.title)}</h1>
          ${work.originalTitle ? `<div class="detail-orig">${escapeHtml(work.originalTitle)}</div>` : ''}
          <div class="cinema-hero-meta tabular" style="margin-top:12px">
            ${work.rating ? `<span class="score">★ ${work.rating.toFixed(1)}</span>` : ''}
            ${work.voteCount ? `<span>(${fmtCount(work.voteCount)}人评)</span>` : ''}
            ${work.rank ? `<span class="meta-badge">Rank #${work.rank}</span>` : ''}
            ${work.certification ? `<span class="meta-badge">${escapeHtml(work.certification)}</span>` : ''}
            <span class="dot"></span>
            <span>${escapeHtml(work.year)}</span>
            <span class="dot"></span>
            <span>${escapeHtml(work.platform || work.category)}</span>
            ${work.originLabel ? `<span class="dot"></span><span>${escapeHtml(work.originLabel)}</span>` : ''}
            <span class="dot"></span>
            <span>${escapeHtml(work.statusLabel)}</span>
          </div>
          ${work.tagline ? `<p class="hero-tagline">「${escapeHtml(work.tagline)}」</p>` : ''}
          <p class="detail-synopsis">${escapeHtml(work.synopsis || '该作品暂无官方中文简介，仍可收藏作品或带作品名称前往全站搜索片源观看。')}</p>
          ${work.weightedTags?.length ? `
            <div class="tag-cloud">
              ${work.weightedTags.map((t) => `<span class="weighted-tag">${escapeHtml(t.name)} <small class="tabular">${t.count}</small></span>`).join('')}
            </div>
          ` : ''}
          <div class="cinema-hero-actions">
            <!-- ALWAYS carries work title into Search Page (NO fake direct source ID!) -->
            <button class="tv-btn is-primary"
              data-focusable="true"
              data-focus-id="detail-find-source"
              data-action="search-for-work"
              data-query="${escapeHtml(work.title)}">
              ${icon('search', 18)}
              <span>全站搜索片源</span>
            </button>
            ${work.originalTitle && work.originalTitle !== work.title ? `
              <button class="tv-btn"
                data-focusable="true"
                data-focus-id="detail-search-orig"
                data-action="search-for-work"
                data-query="${escapeHtml(work.originalTitle)}">
                按原名搜源
              </button>
            ` : ''}
            <button class="tv-btn ${isFav ? 'is-selected' : ''}"
              data-focusable="true"
              data-focus-id="detail-fav"
              data-action="toggle-work-fav"
              data-work-id="${work.id}">
              ${icon(isFav ? 'heartFilled' : 'heart', 18)}
              <span>${isFav ? '已收藏作品' : '收藏作品'}</span>
            </button>
            <button class="tv-btn"
              data-focusable="true"
              data-focus-id="detail-back"
              data-action="go-back">
              ${icon('back', 18)} 返回
            </button>
          </div>
        </div>
      </div>

      ${tmdbDossierHtml}
      ${bangumiStatsHtml}

      ${work.stills?.length ? `
        <section class="shelf" style="margin-top:28px;margin-left:-56px;margin-right:-56px">
          <div class="shelf-head">
            <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">剧照与预告片（TMDB Images / Videos）</h2></div>
            <span class="shelf-sub">官方剧照与先导预告元数据</span>
          </div>
          <div class="shelf-rail" data-rail-id="detail-stills">
            ${work.stills
              .map(
                (st, idx) => `
                <button class="still-card"
                  type="button"
                  data-focusable="true"
                  data-focus-id="detail-still-${idx}"
                  data-backdrop="${escapeHtml(st.img)}"
                  data-action="open-still-preview"
                  data-work-id="${escapeHtml(work.id)}"
                  data-still-idx="${idx}">
                  <img src="${escapeHtml(st.img)}" alt="" loading="lazy" />
                  <div class="cw-vignette"></div>
                  ${st.isTrailer ? `<span class="strip-badge-tl" style="background:var(--accent-solid);color:#0B0B0E">▶ 预告片</span>` : `<span class="strip-badge-tl">剧照</span>`}
                  <span class="strip-badge-tr">按确认放大</span>
                  <div class="strip-overlay-bl">${escapeHtml(st.caption)}</div>
                </button>`
              )
              .join('')}
          </div>
        </section>
      ` : ''}

      ${allChapters.length ? `
        <section class="shelf" style="margin-top:28px;margin-left:-56px;margin-right:-56px">
          <div class="shelf-head">
            <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">放送章节（Bangumi Episodes）</h2></div>
            ${hasSp ? `
              <div class="pill-strip">
                <button class="tv-btn is-compact ${epTab === 'main' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="detail-eptab-main" data-action="detail-set-eptab" data-tab="main">本篇 EP</button>
                <button class="tv-btn is-compact ${epTab === 'sp' ? 'is-selected' : ''}" data-focusable="true" data-focus-id="detail-eptab-sp" data-action="detail-set-eptab" data-tab="sp">特别篇 SP</button>
              </div>
            ` : `<span class="shelf-sub">点击章节将带作品名进入片源搜索页</span>`}
          </div>
          <div class="shelf-rail" data-rail-id="detail-chapters">
            ${visibleChapters
              .map(
                (ch, idx) => `
                <button class="chapter-pill lg-glass"
                  data-focusable="true"
                  data-focus-id="detail-ch-${idx}"
                  data-action="search-for-work"
                  data-query="${escapeHtml(work.title)}">
                  <div class="ch-num tabular">${ch.type === 1 ? 'SP' : `EP ${String(ch.ep).padStart(2, '0')}`} · ${ch.aired ? (ch.airdate ? ch.airdate.slice(5) : '已放送') : '未放送'}${ch.duration ? ` · ${ch.duration}` : ''}</div>
                  <div class="ch-title">${escapeHtml(ch.title)}</div>
                </button>`
              )
              .join('')}
          </div>
        </section>
      ` : ''}

      ${work.cast?.length ? `
        <section class="shelf" style="margin-top:26px;margin-left:-56px;margin-right:-56px">
          <div class="shelf-head"><div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">演职人员（TMDB Credits）</h2></div><span class="shelf-sub">点击肖像进入人物详情与全部参演作品</span></div>
          <div class="shelf-rail" data-rail-id="detail-cast">
            ${work.cast
              .map((c, idx) => {
                const person = PEOPLE[c.personId];
                if (!person) return '';
                return `
                  <button class="person-card"
                    data-focusable="true"
                    data-focus-id="detail-person-${idx}"
                    data-action="open-person"
                    data-person-id="${person.id}">
                    <img src="${escapeHtml(person.avatar)}" alt="${escapeHtml(person.name)}" />
                    <div class="p-name">${escapeHtml(person.name)}</div>
                    <div class="p-role">${escapeHtml(c.character)}</div>
                  </button>`;
              })
              .join('')}
          </div>
        </section>
      ` : ''}

      ${work.characters?.length ? `
        <section class="shelf" style="margin-top:26px;margin-left:-56px;margin-right:-56px">
          <div class="shelf-head"><div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">角色与声优（Bangumi Characters）</h2></div><span class="shelf-sub">点击进入声优详情与参演作品</span></div>
          <div class="shelf-rail" data-rail-id="detail-chars">
            ${work.characters
              .map((ch, idx) => {
                const cv = PEOPLE[ch.cvId];
                return `
                  <button class="person-card"
                    style="flex:0 0 184px"
                    data-focusable="true"
                    data-focus-id="detail-char-${idx}"
                    data-action="open-person"
                    data-person-id="${escapeHtml(ch.cvId)}">
                    <img src="${escapeHtml(cv?.avatar || '')}" alt="${escapeHtml(cv?.name || ch.name)}" />
                    <div class="p-name">${escapeHtml(ch.name)}</div>
                    <div class="p-role">CV：${escapeHtml(cv?.name || '')} · ${escapeHtml(ch.role)}</div>
                  </button>`;
              })
              .join('')}
          </div>
        </section>
      ` : ''}

      ${related.length ? `
        <section class="shelf" style="margin-top:24px;margin-left:-56px;margin-right:-56px">
          <div class="shelf-head"><div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">相似与关联推荐</h2></div></div>
          <div class="shelf-rail" data-rail-id="detail-related">
            ${related
              .map((r, i) =>
                renderPosterCard(
                  r,
                  `detail-rel-${i}`,
                  `${r.year} · ${r.category}${r.rating ? ` · ★ ${r.rating.toFixed(1)}` : ''}`
                )
              )
              .join('')}
          </div>
        </section>
      ` : ''}
    </div>
  `;
}

export function renderPersonView(app, personId) {
  const person = PEOPLE[personId] || PEOPLE['p-lin'];
  const works = (person.knownForIds || []).map((id) => findWorkById(id)).filter(Boolean);

  return `
    <div class="detail-wrap stage-enter">
      <div class="detail-hero" style="grid-template-columns:164px minmax(0,1fr)">
        <div class="detail-avatar">
          <img src="${escapeHtml(person.avatar)}" alt="${escapeHtml(person.name)}" />
        </div>
        <div class="detail-info">
          <div class="hero-lockup-sub">${person.source === 'bangumi' ? 'BANGUMI PERSON / CV' : 'TMDB PERSON PROFILE'}</div>
          <h1>${escapeHtml(person.name)}</h1>
          <div class="detail-orig">${escapeHtml(person.originalName)} · ${escapeHtml(person.role)} · ${escapeHtml(person.birthPlace)}</div>
          <p class="detail-synopsis">${escapeHtml(person.bio)}</p>
          <div class="cinema-hero-actions">
            <button class="tv-btn" data-focusable="true" data-focus-id="person-back" data-action="go-back">
              ${icon('back', 18)} 返回原作品
            </button>
          </div>
        </div>
      </div>

      <section class="shelf" style="margin-left:-56px;margin-right:-56px">
        <div class="shelf-head">
          <div class="shelf-title-wrap"><i class="realm-pip"></i><h2 class="shelf-title">参演与关联作品</h2></div>
          <span class="shelf-sub">${works.length} 部</span>
        </div>
        <div class="shelf-rail" data-rail-id="person-works">
          ${works
            .map((w, i) =>
              renderPosterCard(
                w,
                `person-work-${i}`,
                `${w.year} · ${w.category}${w.rating ? ` · ★ ${w.rating.toFixed(1)}` : ''}`
              )
            )
            .join('')}
        </div>
      </section>
    </div>
  `;
}
