import type { LiveStreamRoom } from '../data/liveStreamCatalog';
import type { BangumiSubject } from './bangumiLogic';
import type { TitleItem } from './tvboxLogic';

export type HomeChannelKind = 'tmdb' | 'bangumi';

export interface HomeHeroSlide {
  id: string;
  kind: HomeChannelKind;
  favoriteId: string;
  title: string;
  channelLabel: string;
  scoreLabel: string;
  yearLabel: string;
  metaSummary: string;
  description: string;
  backdropKey: string;
  ambientHue: string;
  tmdbTitle?: TitleItem;
  bangumiSubject?: BangumiSubject;
}

export interface WatchlistEntry {
  id: string;
  kind: HomeChannelKind;
  favoriteId: string;
  title: string;
  posterKey: string;
  channelLabel: string;
  metaText: string;
  scoreText: string;
  tmdbTitle?: TitleItem;
  bangumiSubject?: BangumiSubject;
}

const BANGUMI_WEEKDAY_SHORT: Record<number, string> = {
  1: '周一更新',
  2: '周二更新',
  3: '周三更新',
  4: '周四更新',
  5: '周五更新',
  6: '周六更新',
  7: '周日更新',
};

const BANGUMI_COVER_TO_WIDE: Record<string, string> = {
  p_anime: 'w_anime',
  p_orbital: 'w_orbital',
  p_arctic: 'w_arctic',
  p_ocean: 'w_ocean',
  p_noir: 'w_noir',
  p_concert: 'w_concert',
  p_glacier: 'w_glacier',
  p_desert: 'w_desert',
  p_palace: 'w_palace',
  p_autumn: 'bd_autumn',
  p_shanghai: 'bd_shanghai',
  p_bamboo: 'bd_bamboo',
  p_bamboo2: 'bd_bamboo',
};

/**
 * Single source of truth for the unified dual-theme Hero rule across Desktop, TV, and Phone:
 * Dark mode uses an edge-to-edge full-bleed Hero; Light mode uses a framed rounded-card Hero.
 */
export function shouldUseFullBleedHomeHero(
  theme: 'light' | 'dark',
  homeRecommendMode: 'tmdb' | 'off',
  tmdbStatus: string
): boolean {
  return theme === 'dark' && homeRecommendMode === 'tmdb' && tmdbStatus !== 'missing';
}

function toTmdbHeroSlide(item: TitleItem): HomeHeroSlide {
  const isMovie = item.type === '电影' || item.eps <= 1;
  return {
    id: `hero-tmdb-${item.id}`,
    kind: 'tmdb',
    favoriteId: item.id,
    title: item.t,
    channelLabel: isMovie ? '追剧 · 院线电影' : '追剧 · 口碑剧集',
    scoreLabel: `TMDB ${item.score}`,
    yearLabel: item.year,
    metaSummary: `${item.genre} · ${item.q} ${item.hdr}`.trim(),
    description: item.desc,
    backdropKey: item.bd,
    ambientHue: item.ambientHue,
    tmdbTitle: item,
  };
}

function toBangumiHeroSlide(subject: BangumiSubject): HomeHeroSlide {
  const weekday = subject.airWeekday ? BANGUMI_WEEKDAY_SHORT[subject.airWeekday] : subject.seasonLabel;
  const topTags = subject.tags
    .slice(0, 2)
    .map((t) => t.name)
    .join(' / ');
  const backdropKey = BANGUMI_COVER_TO_WIDE[subject.cover] ?? subject.cover;

  return {
    id: `hero-bgm-${subject.id}`,
    kind: 'bangumi',
    favoriteId: `bgm-${subject.id}`,
    title: subject.name_cn || subject.name,
    channelLabel: subject.isAiring ? '追番 · 当季热番' : '追番 · 高分佳作',
    scoreLabel: `BGM ${subject.rating.score.toFixed(1)}`,
    yearLabel: subject.year,
    metaSummary: [weekday, topTags || subject.studio].filter(Boolean).join(' · '),
    description: subject.summary,
    backdropKey,
    ambientHue: subject.ambientHue,
    bangumiSubject: subject,
  };
}

/**
 * Builds a cross-channel Hero spotlight interleaving TMDB movies/series and
 * Bangumi seasonal hot anime (Drama -> Anime -> Movie -> Anime -> Drama).
 */
export function buildCrossChannelHeroSlides(
  titles: TitleItem[],
  bangumiSubjects: BangumiSubject[],
  limit = 5
): HomeHeroSlide[] {
  const safeLimit = Math.max(1, limit);
  const nonAnimeTitles = titles.filter((t) => t.type !== '动漫');
  const tmdbSeries = nonAnimeTitles.filter((t) => t.type === '剧集');
  const tmdbMovies = nonAnimeTitles.filter((t) => t.type === '电影');
  const tmdbFallback = nonAnimeTitles;

  const airingAnime = [...bangumiSubjects]
    .filter((s) => s.isAiring && !s.isUpcoming)
    .sort((a, b) => {
      // Prioritize vibrant anime hero visuals first, then active doing count & score
      const aVibrant = a.cover === 'p_anime' || a.cover === 'p_desert' || a.cover === 'p_orbital' ? 1 : 0;
      const bVibrant = b.cover === 'p_anime' || b.cover === 'p_desert' || b.cover === 'p_orbital' ? 1 : 0;
      return bVibrant - aVibrant || b.collection.doing - a.collection.doing || b.rating.score - a.rating.score;
    });
  const animePool =
    airingAnime.length > 0
      ? airingAnime
      : [...bangumiSubjects].sort((a, b) => b.rating.score - a.rating.score);

  const usedIds = new Set<string>();
  const slides: HomeHeroSlide[] = [];

  const pushTmdb = (pool: TitleItem[]) => {
    const pick = pool.find((t) => !usedIds.has(`tmdb:${t.id}`));
    if (!pick) return false;
    usedIds.add(`tmdb:${pick.id}`);
    slides.push(toTmdbHeroSlide(pick));
    return true;
  };

  const pushAnime = (pool: BangumiSubject[]) => {
    const pick = pool.find((s) => !usedIds.has(`bgm:${s.id}`));
    if (!pick) return false;
    usedIds.add(`bgm:${pick.id}`);
    slides.push(toBangumiHeroSlide(pick));
    return true;
  };

  const pattern: Array<() => boolean> = [
    () => pushTmdb(tmdbSeries) || pushTmdb(tmdbFallback),
    () => pushAnime(animePool),
    () => pushTmdb(tmdbMovies) || pushTmdb(tmdbFallback),
    () => pushAnime(animePool),
    () => pushTmdb(tmdbFallback),
  ];

  for (const step of pattern) {
    if (slides.length >= safeLimit) break;
    step();
  }

  // Fill any remaining slots if limit > pattern length
  let guard = 0;
  while (slides.length < safeLimit && guard < 20) {
    guard += 1;
    const added =
      slides.length % 2 === 1
        ? pushAnime(animePool) || pushTmdb(tmdbFallback)
        : pushTmdb(tmdbFallback) || pushAnime(animePool);
    if (!added) break;
  }

  return slides;
}

/**
 * Resolves the user's unified Watchlist / Favorites strip across both TMDB titles
 * and Bangumi subjects (IDs prefixed with 'bgm-').
 */
export function resolveUnifiedWatchlist(
  favorites: ReadonlySet<string>,
  titles: TitleItem[],
  bangumiSubjects: BangumiSubject[],
  limit = 8
): WatchlistEntry[] {
  const titleMap = new Map(titles.map((t) => [t.id, t]));
  const bgmMap = new Map(bangumiSubjects.map((s) => [`bgm-${s.id}`, s]));
  const result: WatchlistEntry[] = [];

  for (const favId of favorites) {
    if (result.length >= limit) break;
    if (favId.startsWith('bgm-')) {
      const subj = bgmMap.get(favId);
      if (subj) {
        const weekday = subj.airWeekday ? BANGUMI_WEEKDAY_SHORT[subj.airWeekday] : subj.year;
        result.push({
          id: `wl-${favId}`,
          kind: 'bangumi',
          favoriteId: favId,
          title: subj.name_cn || subj.name,
          posterKey: subj.cover,
          channelLabel: '追番',
          metaText: `${weekday} · BGM ${subj.rating.score.toFixed(1)}`,
          scoreText: subj.rating.score.toFixed(1),
          bangumiSubject: subj,
        });
      }
      continue;
    }
    const t = titleMap.get(favId);
    if (t) {
      result.push({
        id: `wl-${favId}`,
        kind: 'tmdb',
        favoriteId: favId,
        title: t.t,
        posterKey: t.po,
        channelLabel: t.type === '电影' ? '电影' : '追剧',
        metaText: `${t.year} · TMDB ${t.score}`,
        scoreText: t.score,
        tmdbTitle: t,
      });
    }
  }

  return result;
}

/**
 * Selects curated TMDB Drama & Film highlights (excluding anime) with a balanced mix
 * of trending series and movies.
 */
export function selectDramaHighlights(titles: TitleItem[], limit = 6): TitleItem[] {
  const dramaPool = titles.filter((t) => t.type !== '动漫');
  const trending = dramaPool.filter(
    (t) =>
      t.shelves?.includes('trending') ||
      t.shelves?.includes('now_playing') ||
      t.shelves?.includes('on_the_air')
  );
  const source = trending.length >= limit ? trending : dramaPool;

  const seen = new Set<string>();
  const picked: TitleItem[] = [];
  for (const item of [...source, ...dramaPool]) {
    if (picked.length >= limit) break;
    if (seen.has(item.id)) continue;
    seen.add(item.id);
    picked.push(item);
  }
  return picked;
}

/**
 * Selects Bangumi seasonal hot anime highlights sorted by active viewers & rating.
 */
export function selectAnimeHighlights(
  bangumiSubjects: BangumiSubject[],
  limit = 6
): BangumiSubject[] {
  const airing = bangumiSubjects
    .filter((s) => s.isAiring && !s.isUpcoming)
    .sort((a, b) => b.collection.doing - a.collection.doing || b.rating.score - a.rating.score);
  const others = bangumiSubjects
    .filter((s) => !s.isAiring && !s.isUpcoming)
    .sort((a, b) => b.rating.score - a.rating.score);

  const candidates = [...airing, ...others];
  const seenIds = new Set<number>();
  const seenCovers = new Set<string>();
  const picked: BangumiSubject[] = [];

  // Pass 1: maximize visual cover diversity so adjacent posters never repeat artwork
  for (const subj of candidates) {
    if (picked.length >= limit) break;
    if (seenIds.has(subj.id) || seenCovers.has(subj.cover)) continue;
    seenIds.add(subj.id);
    seenCovers.add(subj.cover);
    picked.push(subj);
  }

  // Pass 2: fill any remaining slots if unique covers < limit
  for (const subj of candidates) {
    if (picked.length >= limit) break;
    if (seenIds.has(subj.id)) continue;
    seenIds.add(subj.id);
    picked.push(subj);
  }

  return picked;
}

/**
 * Selects restrained featured live streams sorted by live viewer count.
 * Intentionally flat & concise (no multi-platform tab sprawl on Home).
 */
export function selectFeaturedLiveStreams(
  rooms: LiveStreamRoom[],
  limit = 4
): LiveStreamRoom[] {
  return [...rooms]
    .filter((r) => r.isLive)
    .sort((a, b) => b.viewerCount - a.viewerCount)
    .slice(0, Math.max(0, limit));
}

export function formatViewerCount(count: number): string {
  if (!Number.isFinite(count) || count <= 0) return '0';
  if (count >= 10000) {
    const wan = count / 10000;
    return `${wan >= 100 ? Math.round(wan) : wan.toFixed(1).replace(/\.0$/, '')}万`;
  }
  if (count >= 1000) {
    return `${(count / 1000).toFixed(1).replace(/\.0$/, '')}K`;
  }
  return String(Math.round(count));
}

export function formatBangumiWeekdayShort(weekday?: number, fallback?: string): string {
  if (weekday && BANGUMI_WEEKDAY_SHORT[weekday]) {
    return BANGUMI_WEEKDAY_SHORT[weekday];
  }
  return fallback || '当季连载';
}
