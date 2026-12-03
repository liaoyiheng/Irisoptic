export type PanProviderId =
  | 'quark'
  | 'uc'
  | 'aliyun'
  | 'baidu'
  | 'pan115'
  | 'pan189'
  | 'pan123'
  | 'pan139'
  | 'xunlei';

export type TmdbShelfKey =
  | 'trending'
  | 'now_playing'
  | 'on_the_air'
  | 'top_rated'
  | 'upcoming';

export interface TmdbCastMember {
  name: string;
  character: string;
  role?: string;
  artKey?: string;
  tone?: string;
}

export interface TmdbCrewMember {
  name: string;
  job: string;
  department?: string;
  artKey?: string;
  tone?: string;
}

export interface TmdbSeasonInfo {
  seasonNumber: number;
  name: string;
  episodeCount: number;
  airYear: string;
  overview: string;
}

export interface TitleItem {
  id: string;
  t: string;
  py: string;
  type: '剧集' | '电影' | '纪录片' | '动漫' | '音乐' | '综艺';
  region: string;
  year: string;
  genre: string;
  score: string;
  q: string;
  hdr: string;
  eps: number;
  ep?: number;
  left?: string;
  pct?: number;
  site: string;
  bd: string;
  po: string;
  w: string;
  skip?: string;
  desc: string;
  durationSec: number;
  introEndSec: number;
  outroStartSec: number;
  ambientHue: string;
  // 1:1 TMDB dossier metadata
  tmdbId?: number;
  mediaType?: 'movie' | 'tv';
  originalTitle?: string;
  tagline?: string;
  voteCount?: number;
  certification?: string;
  runtimeMinutes?: number;
  status?: string;
  releaseDate?: string;
  language?: string;
  country?: string;
  studios?: string[];
  networks?: string[];
  watchProviders?: { flatrate?: string[]; free?: string[] };
  directors?: string[];
  writers?: string[];
  cast?: TmdbCastMember[];
  crew?: TmdbCrewMember[];
  seasons?: TmdbSeasonInfo[];
  collectionName?: string;
  collectionOverview?: string;
  collectionIds?: string[];
  budget?: string;
  revenue?: string;
  imdbId?: string;
  shelves?: TmdbShelfKey[];
  stills?: string[];
  trailerTitle?: string;
}

export interface SiteItem {
  id: string;
  name: string;
  ms: number;
  sig: number;
  st: 'ok' | 'warn';
  on: boolean;
  enabled?: boolean;
  protocol?: 'JS' | 'CSP' | 'JSON' | 'Emby';
  searchable?: boolean;
  filterable?: boolean;
  changeable?: boolean;
  panRequired?: PanProviderId;
  supportReason?: string;
}

export interface PlayerLine {
  id: string;
  name: string;
  q: string;
  codec: string;
  bitrate: string;
  ms: number;
  sig: number;
  stages: string[];
}

export interface ChapterMark {
  label: string;
  sec: number;
}

export interface CatalogFilterState {
  category: string;
  region: string;
  year: string;
  hdr: string;
  sortBy: 'default' | 'score' | 'year';
}

export interface CatalogFilterOptions {
  regions: string[];
  years: string[];
  hdrs: string[];
}

export interface TmdbDiscoverFilter {
  category: '全部' | '电影' | '剧集' | '动漫' | '纪录片' | '综艺';
  genre: string;
  region: string;
  year: string;
  sortBy: 'popular' | 'rating' | 'newest';
}

export interface SubSiteResultItem {
  id: string;
  siteId: string;
  siteName: string;
  title: TitleItem;
  displayTitle: string;
  edition: string;
  quality: string;
  codec: string;
  bitrate: string;
  latencyMs: number;
  note: string;
  episodes: number;
  matchType: 'exact' | 'fuzzy';
  recommended?: boolean;
}

export interface SubSiteFetchPlan {
  siteId: string;
  siteName: string;
  latencyMs: number;
  delayMs: number;
  status: 'ok' | 'empty' | 'warn';
  results: SubSiteResultItem[];
}

export interface WatchRecordItem {
  id: string;
  titleId: string;
  title: string;
  po: string;
  bd: string;
  episode: number;
  totalEpisodes: number;
  progressPct: number;
  remainingText: string;
  siteName: string;
  watchedAtIso: string;
  dayBucket: string;
}

export interface WatchRecordDateGroup {
  label: string;
  items: WatchRecordItem[];
}

export interface PanAccountField {
  key: string;
  label: string;
  placeholder: string;
  secret?: boolean;
}

export interface PanAccountState {
  id: PanProviderId;
  name: string;
  subtitle: string;
  supportsQr: boolean;
  fields: PanAccountField[];
  values: Record<string, string>;
  configured: boolean;
  status: 'unconfigured' | 'ok' | 'expired' | 'quota_full' | 'verifying';
  accountLabel?: string;
  quotaText?: string;
  lastVerified?: string;
}

export type PanNoticeCode =
  | null
  | 'PAN_AUTH_REQUIRED'
  | 'PAN_AUTH_EXPIRED'
  | 'PAN_QUOTA_FULL';

export type RouteProbeStatus = 'idle' | 'probing' | 'fast' | 'slow' | 'unavailable';

export interface TitleRouteItem {
  id: string;
  siteId: string;
  siteName: string;
  name: string;
  provider: string;
  quality: string;
  codec: string;
  bitrate: string;
  latencyMs: number;
  episodeCount: number;
  status: 'ok' | 'warn';
  probeStatus?: RouteProbeStatus;
  recommended?: boolean;
  note: string;
}

export interface EpisodeRangeChunk {
  id: string;
  label: string;
  start: number;
  end: number;
  episodes: number[];
}

export interface BackupPayload {
  schemaVersion: number;
  exportedAt: string;
  appVersion: string;
  favorites: string[];
  activeRepoId: string;
  homeRecommendMode: 'tmdb' | 'off';
  tmdbRegion: string;
  watchRecordCount: number;
  incognitoMode: boolean;
}

/**
 * Filter titles by search query (supports Chinese title, pinyin initials, original title, genre, region, type, or site)
 * and optional category filter ('全部' returns all categories).
 */
export function filterTitles(
  titles: TitleItem[],
  query: string,
  category: string = '全部'
): TitleItem[] {
  const q = query.trim().toLowerCase();
  return titles.filter((item) => {
    const matchesCat = category === '全部' || item.type === category;
    if (!matchesCat) return false;
    if (!q) return true;
    return (
      item.t.toLowerCase().includes(q) ||
      (item.originalTitle ?? '').toLowerCase().includes(q) ||
      item.py.toLowerCase().includes(q) ||
      item.genre.toLowerCase().includes(q) ||
      item.region.toLowerCase().includes(q) ||
      item.type.toLowerCase().includes(q) ||
      item.year.toLowerCase().includes(q) ||
      item.site.toLowerCase().includes(q)
    );
  });
}

/**
 * Extract available region, year, and HDR filter options for the active library category.
 */
export function extractCatalogFilterOptions(
  titles: TitleItem[],
  activeCategory: string = '全部'
): CatalogFilterOptions {
  const scoped =
    activeCategory === '全部' ? titles : titles.filter((item) => item.type === activeCategory);
  const source = scoped.length > 0 ? scoped : titles;

  const regionOrder = ['中国大陆', '中国香港', '中国台湾', '欧美', '日本', '韩国', '欧洲', '全球'];
  const regionSet = new Set(source.map((t) => t.region));
  const regions = ['全部', ...regionOrder.filter((r) => regionSet.has(r))];

  const years = [
    '全部',
    ...Array.from(new Set(source.map((t) => t.year))).sort((a, b) => Number(b) - Number(a)),
  ];

  const hdrOrder = ['Dolby Vision', 'HDR10', 'Dolby Atmos', 'HLG', 'SDR'];
  const hdrSet = new Set(source.map((t) => t.hdr));
  const hdrs = ['全部', ...hdrOrder.filter((h) => hdrSet.has(h))];

  return { regions, years, hdrs };
}

/**
 * Multi-dimensional TVBox library filtering & sorting (category, region, year, HDR format, sort).
 */
export function filterCatalogTitles(
  titles: TitleItem[],
  filters: CatalogFilterState
): TitleItem[] {
  const matched = titles.filter((item) => {
    if (filters.category !== '全部' && item.type !== filters.category) return false;
    if (filters.region !== '全部' && item.region !== filters.region) return false;
    if (filters.year !== '全部' && item.year !== filters.year) return false;
    if (filters.hdr !== '全部' && item.hdr !== filters.hdr) return false;
    return true;
  });

  if (filters.sortBy === 'score') {
    return [...matched].sort((a, b) => Number(b.score) - Number(a.score));
  }
  if (filters.sortBy === 'year') {
    return [...matched].sort(
      (a, b) => Number(b.year) - Number(a.year) || Number(b.score) - Number(a.score)
    );
  }
  return matched;
}

/**
 * TMDB Discover filtering & sorting matching Desktop/TV/Mobile CatalogPage.
 */
export function filterTmdbDiscover(
  titles: TitleItem[],
  filter: TmdbDiscoverFilter
): TitleItem[] {
  const matched = titles.filter((item) => {
    if (filter.category !== '全部') {
      if (filter.category === '综艺') {
        if (item.type !== '综艺' && item.type !== '音乐') return false;
      } else if (item.type !== filter.category) {
        return false;
      }
    }
    if (filter.genre !== '全部' && !item.genre.includes(filter.genre)) return false;
    if (filter.region !== '全部' && item.region !== filter.region) return false;
    if (filter.year !== '全部') {
      if (filter.year === '2022及更早') {
        if (Number(item.year) > 2022) return false;
      } else if (item.year !== filter.year) {
        return false;
      }
    }
    return true;
  });

  if (filter.sortBy === 'rating') {
    return [...matched].sort(
      (a, b) => Number(b.score) - Number(a.score) || (b.voteCount ?? 0) - (a.voteCount ?? 0)
    );
  }
  if (filter.sortBy === 'newest') {
    return [...matched].sort(
      (a, b) =>
        (b.releaseDate ?? b.year).localeCompare(a.releaseDate ?? a.year) ||
        Number(b.score) - Number(a.score)
    );
  }
  return [...matched].sort(
    (a, b) => (b.voteCount ?? 0) - (a.voteCount ?? 0) || Number(b.score) - Number(a.score)
  );
}

/**
 * Find fuzzy/related titles for TVBox concurrent multi-site search so sub-sites return
 * both exact matches and realistic fuzzy/related results (same genre, type, or partial character overlap).
 */
function findFuzzyRelatedTitles(
  query: string,
  primaryMatches: TitleItem[],
  allTitles: TitleItem[]
): TitleItem[] {
  const primaryIds = new Set(primaryMatches.map((t) => t.id));
  const qChars = Array.from(query.trim().toLowerCase()).filter((ch) => ch.trim().length > 0);
  const seed = primaryMatches[0];

  const scored = allTitles
    .filter((t) => !primaryIds.has(t.id))
    .map((t) => {
      let score = 0;
      const hay = `${t.t} ${t.originalTitle ?? ''} ${t.genre} ${t.type} ${t.region} ${t.desc}`.toLowerCase();
      qChars.forEach((ch) => {
        if (hay.includes(ch)) score += 2;
      });
      if (seed) {
        if (t.type === seed.type) score += 3;
        const seedGenres = seed.genre.split('·').map((g) => g.trim());
        if (seedGenres.some((g) => g && t.genre.includes(g))) score += 5;
        if (t.region === seed.region) score += 1;
      }
      return { title: t, score };
    })
    .filter((entry) => entry.score > 0)
    .sort((a, b) => b.score - a.score || Number(b.title.score) - Number(a.title.score));

  return scored.slice(0, 4).map((e) => e.title);
}

/**
 * Build realistic concurrent multi-site aggregation plans for TVBox sub-site queries.
 */
export function buildConcurrentSitePlans(
  query: string,
  anchorTitle: TitleItem | null,
  titles: TitleItem[],
  sites: SiteItem[]
): SubSiteFetchPlan[] {
  const trimmed = query.trim();
  const enabledSites = sites.filter((s) => s.enabled !== false);
  const activeSites = enabledSites.length > 0 ? enabledSites : sites;

  const exactTitles = anchorTitle
    ? [anchorTitle]
    : trimmed
      ? filterTitles(titles, trimmed, '全部')
      : titles.slice(0, 4);

  const fuzzyTitles = trimmed ? findFuzzyRelatedTitles(trimmed, exactTitles, titles) : [];

  const SITE_SPEFILES: Record<
    string,
    {
      edition: string;
      altEdition?: string;
      quality: string;
      codec: string;
      bitrate: string;
      note: string;
      animeOnly?: boolean;
      includeFuzzyCount: number;
    }
  > = {
    nas: {
      edition: '局域网原盘直通',
      quality: '2160P 蓝光原盘',
      codec: 'HEVC Main10',
      bitrate: '52.4 Mbps',
      note: 'Emby 内网无损',
      includeFuzzyCount: 1,
    },
    wo: {
      edition: '夸克 4K 臻彩版',
      altEdition: '阿里 4K 收藏版',
      quality: '2160P HDR10',
      codec: 'HEVC Main10',
      bitrate: '38.4 Mbps',
      note: '国语原声 · 双字',
      includeFuzzyCount: 2,
    },
    muou: {
      edition: 'UC 4K 杜比版',
      quality: '2160P Dolby Vision',
      codec: 'HEVC Profile 8',
      bitrate: '34.2 Mbps',
      note: '网盘高速直出',
      includeFuzzyCount: 2,
    },
    ld: {
      edition: '高清直链无广告',
      quality: '1080P 高码',
      codec: 'H.264 High',
      bitrate: '14.6 Mbps',
      note: '秒开免登录',
      includeFuzzyCount: 1,
    },
    dm: {
      animeOnly: true,
      edition: 'BDRip 60fps 精校',
      quality: '2160P 60fps',
      codec: 'HEVC Main10',
      bitrate: '22.0 Mbps',
      note: 'ASS 特效字幕',
      includeFuzzyCount: 1,
    },
    xg: {
      edition: '原盘 Remux 镜像',
      quality: '2160P Dolby Vision',
      codec: 'HEVC Main10',
      bitrate: '44.2 Mbps',
      note: '高码原盘节点',
      includeFuzzyCount: 1,
    },
  };

  return activeSites.map((site, idx) => {
    const profile = SITE_SPEFILES[site.id] ?? {
      edition: '站源默认直连',
      quality: '1080P',
      codec: 'H.264',
      bitrate: '12.0 Mbps',
      note: '常规线路',
      includeFuzzyCount: 1,
    };

    const delayMs = Math.min(740, Math.max(110, Math.round(site.ms * 4.2 + 100 + idx * 35)));

    const scopedExact = profile.animeOnly
      ? exactTitles.filter((t) => t.type === '动漫')
      : exactTitles;

    const scopedFuzzy = profile.animeOnly
      ? fuzzyTitles.filter((t) => t.type === '动漫')
      : fuzzyTitles.slice(0, profile.includeFuzzyCount);

    if (scopedExact.length === 0 && scopedFuzzy.length === 0) {
      return {
        siteId: site.id,
        siteName: site.name,
        latencyMs: site.ms,
        delayMs,
        status: 'empty',
        results: [],
      };
    }

    const results: SubSiteResultItem[] = [];

    scopedExact.forEach((t, tIdx) => {
      results.push({
        id: `${site.id}-exact-${t.id}-0`,
        siteId: site.id,
        siteName: site.name,
        title: t,
        displayTitle: t.t,
        edition: profile.edition,
        quality: profile.quality,
        codec: profile.codec,
        bitrate: profile.bitrate,
        latencyMs: site.ms,
        note: profile.note,
        episodes: t.eps,
        matchType: 'exact',
        recommended: tIdx === 0 && (site.on || site.id === 'nas'),
      });

      if (profile.altEdition && tIdx === 0) {
        results.push({
          id: `${site.id}-exact-${t.id}-1`,
          siteId: site.id,
          siteName: site.name,
          title: t,
          displayTitle: `${t.t}（导演剪辑 / 备用盘）`,
          edition: profile.altEdition,
          quality: '2160P SDR',
          codec: 'HEVC 8-bit',
          bitrate: '24.6 Mbps',
          latencyMs: site.ms + 8,
          note: '极速起播备用源',
          episodes: t.eps,
          matchType: 'exact',
        });
      }
    });

    scopedFuzzy.forEach((t, fIdx) => {
      results.push({
        id: `${site.id}-fuzzy-${t.id}`,
        siteId: site.id,
        siteName: site.name,
        title: t,
        displayTitle: t.t,
        edition: `相关推荐 · ${profile.edition}`,
        quality: t.q + ' ' + t.hdr,
        codec: profile.codec,
        bitrate: profile.bitrate,
        latencyMs: site.ms + 6 + fIdx * 4,
        note: `${t.year} · ${t.region}`,
        episodes: t.eps,
        matchType: 'fuzzy',
      });
    });

    return {
      siteId: site.id,
      siteName: site.name,
      latencyMs: site.ms,
      delayMs,
      status: site.st === 'warn' ? 'warn' : 'ok',
      results,
    };
  });
}

/**
 * Sort concurrent search sub-site queue matching native sortSearchQueueGroups:
 * 1) Resolved with results (fastest first)
 * 2) Still pending
 * 3) Resolved empty
 * 4) Warn / slow empty
 */
export function sortSearchQueueGroups(
  plans: SubSiteFetchPlan[],
  resolvedIds: Set<string>
): SubSiteFetchPlan[] {
  const rank = (p: SubSiteFetchPlan): number => {
    const done = resolvedIds.has(p.siteId);
    if (done && p.results.length > 0) return 0;
    if (!done) return 1;
    if (p.status === 'empty') return 2;
    return 3;
  };
  return [...plans].sort((a, b) => {
    const ra = rank(a);
    const rb = rank(b);
    if (ra !== rb) return ra - rb;
    return a.latencyMs - b.latencyMs;
  });
}

/**
 * Group watch history records by date bucket (今天 -> 昨天 -> descending dates).
 */
export function groupWatchRecordsByDate(records: WatchRecordItem[]): WatchRecordDateGroup[] {
  const buckets = new Map<string, WatchRecordItem[]>();
  const sorted = [...records].sort((a, b) => b.watchedAtIso.localeCompare(a.watchedAtIso));

  for (const rec of sorted) {
    const key = rec.dayBucket || rec.watchedAtIso.slice(0, 10);
    const list = buckets.get(key) ?? [];
    list.push(rec);
    buckets.set(key, list);
  }

  const orderWeight = (label: string) => (label === '今天' ? 0 : label === '昨天' ? 1 : 2);
  return Array.from(buckets.entries())
    .sort(([a], [b]) => {
      const wa = orderWeight(a);
      const wb = orderWeight(b);
      if (wa !== wb) return wa - wb;
      return b.localeCompare(a);
    })
    .map(([label, items]) => ({ label, items }));
}

/**
 * Determine if a site triggers a cloud drive PanNoticeBanner based on user's PanAccountState.
 */
export function resolvePanNoticeForSite(
  site: SiteItem | undefined,
  panAccounts: PanAccountState[]
): PanNoticeCode {
  if (!site?.panRequired) return null;
  const account = panAccounts.find((a) => a.id === site.panRequired);
  if (!account || !account.configured || account.status === 'unconfigured') {
    return 'PAN_AUTH_REQUIRED';
  }
  if (account.status === 'expired') return 'PAN_AUTH_EXPIRED';
  if (account.status === 'quota_full') return 'PAN_QUOTA_FULL';
  return null;
}

/**
 * Probe all routes for a title and auto-select the fastest available route.
 */
export function probeRoutesWithAutoSelect(
  routes: TitleRouteItem[],
  seed: number = 1
): { routes: TitleRouteItem[]; fastestRouteId: string | null } {
  if (routes.length === 0) return { routes: [], fastestRouteId: null };

  const probed: TitleRouteItem[] = routes.map((route, idx) => {
    const jitter = ((idx * 11 + seed * 7) % 19) - 9;
    const nextMs = Math.max(4, route.latencyMs + jitter);
    const isUnavailable = route.status === 'warn' && nextMs > 165;
    const probeStatus: RouteProbeStatus = isUnavailable
      ? 'unavailable'
      : nextMs < 65
        ? 'fast'
        : 'slow';
    return {
      ...route,
      latencyMs: nextMs,
      status: probeStatus === 'fast' ? 'ok' : 'warn',
      probeStatus,
    };
  });

  const available = probed.filter((r) => r.probeStatus !== 'unavailable');
  const fastest = (available.length > 0 ? available : probed).reduce((best, cur) =>
    cur.latencyMs < best.latencyMs ? cur : best
  );

  return { routes: probed, fastestRouteId: fastest?.id ?? null };
}

/**
 * Filter sites in Desktop SourceModal by search keyword and enabled-only toggle.
 */
export function filterSitesForModal(
  sites: SiteItem[],
  query: string,
  onlyEnabled: boolean
): SiteItem[] {
  const q = query.trim().toLowerCase();
  return sites.filter((s) => {
    if (onlyEnabled && s.enabled === false) return false;
    if (!q) return true;
    return (
      s.name.toLowerCase().includes(q) ||
      s.id.toLowerCase().includes(q) ||
      (s.protocol ?? '').toLowerCase().includes(q)
    );
  });
}

/**
 * Serialize & parse local JSON backup payload for Settings Backup/Restore.
 */
export function serializeBackupPayload(payload: BackupPayload): string {
  return JSON.stringify(payload, null, 2);
}

export function parseBackupPayload(
  rawJson: string
): { ok: true; data: BackupPayload } | { ok: false; error: string } {
  try {
    const parsed = JSON.parse(rawJson);
    if (!parsed || typeof parsed !== 'object') {
      return { ok: false, error: 'JSON 根节点必须是对象' };
    }
    if (!Array.isArray(parsed.favorites)) {
      return { ok: false, error: '缺少 favorites 收藏列表字段' };
    }
    const mode = parsed.homeRecommendMode === 'off' ? 'off' : 'tmdb';
    return {
      ok: true,
      data: {
        schemaVersion: Number(parsed.schemaVersion) || 2,
        exportedAt: typeof parsed.exportedAt === 'string' ? parsed.exportedAt : new Date().toISOString(),
        appVersion: typeof parsed.appVersion === 'string' ? parsed.appVersion : '0.9.4',
        favorites: parsed.favorites.filter((x: unknown): x is string => typeof x === 'string'),
        activeRepoId: typeof parsed.activeRepoId === 'string' ? parsed.activeRepoId : 'xinghe',
        homeRecommendMode: mode,
        tmdbRegion: typeof parsed.tmdbRegion === 'string' ? parsed.tmdbRegion : 'CN',
        watchRecordCount: Number(parsed.watchRecordCount) || 0,
        incognitoMode: Boolean(parsed.incognitoMode),
      },
    };
  } catch {
    return { ok: false, error: '无效的 JSON 格式，请检查粘贴内容' };
  }
}

/**
 * Format seconds into clean MM:SS or HH:MM:SS timecode.
 */
export function formatTimecode(totalSeconds: number): string {
  const safe = Math.max(0, Math.floor(Number.isFinite(totalSeconds) ? totalSeconds : 0));
  const hrs = Math.floor(safe / 3600);
  const mins = Math.floor((safe % 3600) / 60);
  const secs = safe % 60;
  const pad = (n: number) => String(n).padStart(2, '0');
  if (hrs > 0) {
    return `${pad(hrs)}:${pad(mins)}:${pad(secs)}`;
  }
  return `${pad(mins)}:${pad(secs)}`;
}

/**
 * Clamp and compute seek position in seconds given a delta.
 */
export function seekPosition(currentSec: number, deltaSec: number, durationSec: number): number {
  const max = Math.max(1, durationSec);
  return Math.max(0, Math.min(max, Math.round(currentSec + deltaSec)));
}

/**
 * Compute progress percentage [0, 100] cleanly.
 */
export function computeProgressPct(currentSec: number, durationSec: number): number {
  if (durationSec <= 0) return 0;
  const ratio = Math.max(0, Math.min(1, currentSec / durationSec));
  return Math.round(ratio * 1000) / 10;
}

/**
 * Determine if the "Skip Intro" floating prompt should appear.
 */
export function shouldShowSkipIntro(currentSec: number, introEndSec: number): boolean {
  return introEndSec > 15 && currentSec >= 4 && currentSec < introEndSec;
}

/**
 * Determine if the "Next Episode" prompt should appear near outro.
 */
export function shouldShowNextEpisode(
  currentSec: number,
  outroStartSec: number,
  currentEp: number,
  totalEps: number
): boolean {
  return totalEps > 1 && currentEp < totalEps && outroStartSec > 0 && currentSec >= outroStartSec;
}

/**
 * Compute deterministic or jittered site latency benchmark results and sort best latency indicator.
 */
export function runSiteLatencyBenchmark(
  sites: SiteItem[],
  seedOffset: number = 0
): SiteItem[] {
  return sites.map((site, idx) => {
    const wave = ((idx * 7 + seedOffset * 13) % 15) - 7;
    const base =
      site.id === 'nas'
        ? 6
        : site.id === 'wo'
          ? 22
          : site.id === 'muou'
            ? 36
            : site.id === 'ld'
              ? 44
              : site.id === 'dm'
                ? 58
                : 108;
    const nextMs = Math.max(4, base + wave);
    const nextSig = nextMs < 40 ? 4 : nextMs < 85 ? 3 : 2;
    const nextSt: 'ok' | 'warn' = nextMs < 95 ? 'ok' : 'warn';
    return {
      ...site,
      ms: nextMs,
      sig: nextSig,
      st: nextSt,
    };
  });
}

/**
 * Compute responsive frame scale factor so the 3-platform device canvas fits comfortably
 * inside the available stage viewport without clipping.
 */
export function computeStageScale(
  viewportW: number,
  viewportH: number,
  frameW: number,
  frameH: number,
  fillMode: boolean,
  paddingX: number = 48,
  paddingY: number = 28
): number {
  const availW = Math.max(240, viewportW - paddingX);
  const availH = Math.max(240, viewportH - paddingY);
  const scaleX = availW / frameW;
  const scaleY = availH / frameH;
  if (fillMode) {
    return Math.min(1.15, Math.max(scaleX, scaleY));
  }
  return Math.min(1, scaleX, scaleY);
}

/**
 * Generate chapter timeline markers for a title.
 */
export function buildChapterMarks(title: TitleItem): ChapterMark[] {
  const d = title.durationSec;
  const marks: ChapterMark[] = [];
  if (title.introEndSec > 0) {
    marks.push({ label: '正片开始', sec: title.introEndSec });
  }
  marks.push({ label: '第一幕 · 入局', sec: Math.round(d * 0.28) });
  marks.push({ label: '第二幕 · 转折', sec: Math.round(d * 0.56) });
  marks.push({ label: '高潮段落', sec: Math.round(d * 0.78) });
  if (title.outroStartSec > 0 && title.outroStartSec < d) {
    marks.push({ label: '片尾字幕', sec: title.outroStartSec });
  }
  return marks;
}

export type VideoOrientation = 'landscape' | 'portrait';
export type PhonePlayerLayoutMode =
  | 'landscape-fullscreen'
  | 'portrait-half'
  | 'portrait-fullscreen';

export type BufferingTrigger = 'initial' | 'line' | 'episode' | 'seek' | 'manual';

export interface BufferingDescriptor {
  connectingLabel: string;
  bufferingLabel: string;
  speedMbps: string;
  connectMs: number;
  totalMs: number;
}

export function resolvePhonePlayerMode(
  videoOrientation: VideoOrientation,
  userPreferredOrientation: VideoOrientation | null = null
): PhonePlayerLayoutMode {
  if (videoOrientation === 'portrait') {
    return userPreferredOrientation === 'landscape'
      ? 'landscape-fullscreen'
      : 'portrait-fullscreen';
  }
  return userPreferredOrientation === 'portrait'
    ? 'portrait-half'
    : 'landscape-fullscreen';
}

export function getBufferingDescriptor(
  trigger: BufferingTrigger,
  lineName: string,
  qualityLabel: string,
  latencyMs: number,
  episodeNumber?: number
): BufferingDescriptor {
  const speed = Math.max(8.4, Math.round((46 - Math.min(latencyMs, 140) * 0.22) * 10) / 10);
  const speedMbps = `${speed.toFixed(1)} MB/s`;

  if (trigger === 'line') {
    return {
      connectingLabel: `正在切换至 ${lineName}…`,
      bufferingLabel: `缓冲 ${qualityLabel} · ${speedMbps}`,
      speedMbps,
      connectMs: 360,
      totalMs: 920,
    };
  }
  if (trigger === 'episode') {
    return {
      connectingLabel: episodeNumber ? `正在加载第 ${String(episodeNumber).padStart(2, '0')} 集…` : '正在加载剧集…',
      bufferingLabel: `缓冲首帧 · ${speedMbps}`,
      speedMbps,
      connectMs: 340,
      totalMs: 860,
    };
  }
  if (trigger === 'seek') {
    return {
      connectingLabel: '正在定位关键帧…',
      bufferingLabel: `缓冲中 · ${speedMbps}`,
      speedMbps,
      connectMs: 180,
      totalMs: 520,
    };
  }
  if (trigger === 'manual') {
    return {
      connectingLabel: `重新握手 ${lineName}…`,
      bufferingLabel: `预载缓冲帧 · ${speedMbps}`,
      speedMbps,
      connectMs: 420,
      totalMs: 1150,
    };
  }
  return {
    connectingLabel: `正在解析 ${lineName}…`,
    bufferingLabel: `缓冲 ${qualityLabel} · ${speedMbps}`,
    speedMbps,
    connectMs: 440,
    totalMs: 1080,
  };
}

/**
 * Generate a realistic multi-route list belonging to a single TVBox site for a given title.
 */
export function buildSiteRoutesForTitle(
  title: TitleItem,
  site: SiteItem
): TitleRouteItem[] {
  const baseEps = Math.max(1, title.eps);
  const altEps = baseEps > 4 ? baseEps - 1 : baseEps;
  const baseMs = Math.max(4, site.ms);

  const templatesBySite: Record<
    string,
    Array<Omit<TitleRouteItem, 'id' | 'siteId' | 'siteName' | 'latencyMs' | 'episodeCount' | 'status'> & {
      msDelta: number;
      useAltEps?: boolean;
      forceWarn?: boolean;
    }>
  > = {
    nas: [
      { name: 'SMB 局域网原盘直通', provider: '本地 NAS', quality: '2160P 蓝光原盘', codec: 'HEVC Main10', bitrate: '58.6 Mbps', note: '无损音轨 · 杜比全景声', msDelta: 0, recommended: true },
      { name: 'Emby Direct Play', provider: 'Emby 媒体库', quality: '2160P HDR10', codec: 'HEVC Main10', bitrate: '46.2 Mbps', note: '内网直出 · 极速寻道', msDelta: 2 },
      { name: 'WebDAV 挂载线路', provider: 'AList 内网', quality: '2160P Dolby Vision', codec: 'HEVC Profile 8', bitrate: '41.8 Mbps', note: '双层杜比 · ASS 外挂', msDelta: 5 },
      { name: 'NFS 高并发通道', provider: '群晖存储池', quality: '2160P Remux', codec: 'HEVC Main10', bitrate: '52.4 Mbps', note: '千兆局域网稳定吞吐', msDelta: 3 },
      { name: 'Emby 硬件转码 1080P', provider: '远程回流', quality: '1080P 高码', codec: 'H.264 High', bitrate: '16.0 Mbps', note: '移动网络省流推荐', msDelta: 18 },
      { name: 'CloudDrive2 缓存盘', provider: '混合网盘', quality: '2160P SDR', codec: 'HEVC 8-bit', bitrate: '28.4 Mbps', note: '冷数据自动预热', msDelta: 24 },
    ],
    wo: [
      { name: '夸克网盘 · 4K 蓝光原盘', provider: '夸克 SVIP', quality: '2160P HDR10', codec: 'HEVC Main10', bitrate: '42.8 Mbps', note: '国粤双语 · 内封简繁字幕', msDelta: 0, recommended: true },
      { name: '夸克网盘 · 4K 杜比视界', provider: '夸克直连', quality: '2160P Dolby Vision', codec: 'HEVC Profile 8', bitrate: '38.4 Mbps', note: '杜比全景声 · 臻彩母带', msDelta: 4 },
      { name: '阿里云盘 · 4K 收藏高码', provider: '阿里直连', quality: '2160P HDR10', codec: 'HEVC Main10', bitrate: '34.6 Mbps', note: '原画直出 · 不限速节点', msDelta: 12 },
      { name: 'UC 网盘 · 4K 极速线', provider: 'UC 专线', quality: '2160P SDR', codec: 'HEVC 8-bit', bitrate: '26.2 Mbps', note: '秒开起播 · 适合大屏拖动', msDelta: 8 },
      { name: '115 网盘 · 原盘 Remux', provider: '115 专线', quality: '2160P Remux', codec: 'HEVC Main10', bitrate: '54.0 Mbps', note: '发烧级原盘 · 完整章节', msDelta: 16 },
      { name: '夸克网盘 · 1080P 流畅版', provider: '夸克轻量', quality: '1080P 高码', codec: 'H.264 High', bitrate: '12.4 Mbps', note: '低带宽稳态缓冲', msDelta: 6 },
      { name: '天翼云盘 · 电信骨干线', provider: '天翼直连', quality: '1080P 蓝光', codec: 'HEVC Main10', bitrate: '15.8 Mbps', note: '晚高峰低抖动备份', msDelta: 22, useAltEps: true },
      { name: '海外 CDN · 备用解析', provider: '多节点回退', quality: '1080P', codec: 'H.264', bitrate: '8.6 Mbps', note: '防失效兜底节点', msDelta: 88, useAltEps: true, forceWarn: true },
    ],
    muou: [
      { name: 'UC 网盘 · 4K 杜比主线', provider: 'UC 极速', quality: '2160P Dolby Vision', codec: 'HEVC Profile 8', bitrate: '36.8 Mbps', note: '网盘原画直出 · 秒播', msDelta: 0, recommended: true },
      { name: '夸克网盘 · 4K 臻彩版', provider: '夸克直连', quality: '2160P HDR10', codec: 'HEVC Main10', bitrate: '33.2 Mbps', note: '双语精校字幕', msDelta: 5 },
      { name: '迅雷云盘 · 高码原画', provider: '迅雷加速', quality: '2160P SDR', codec: 'HEVC 8-bit', bitrate: '24.5 Mbps', note: '多源并行加速', msDelta: 14 },
      { name: '阿里云盘 · 备用合集', provider: '阿里直连', quality: '2160P HDR10', codec: 'HEVC Main10', bitrate: '31.0 Mbps', note: '完整收录无删减', msDelta: 11 },
      { name: '移动云盘 · 免流直连', provider: '移动专线', quality: '1080P 高码', codec: 'H.264 High', bitrate: '13.5 Mbps', note: '5G 移动网络优选', msDelta: 19 },
      { name: '木偶自建 · HLS 切片线', provider: '站内直连', quality: '1080P', codec: 'H.264', bitrate: '10.2 Mbps', note: '免登录直连播放', msDelta: 28, useAltEps: true },
      { name: '备用解析 · 极速线 B', provider: '智能解析', quality: '1080P', codec: 'H.264', bitrate: '8.8 Mbps', note: '去广告切片清洗', msDelta: 74, forceWarn: true },
    ],
  };

  const defaultTemplates: Array<
    Omit<TitleRouteItem, 'id' | 'siteId' | 'siteName' | 'latencyMs' | 'episodeCount' | 'status'> & {
      msDelta: number;
      useAltEps?: boolean;
      forceWarn?: boolean;
    }
  > = [
    { name: `${site.name} · 4K 旗舰主线`, provider: '主站直连', quality: '2160P HDR10', codec: 'HEVC Main10', bitrate: '36.4 Mbps', note: '高码率无广告直出', msDelta: 0, recommended: true },
    { name: `${site.name} · 4K 杜比专线`, provider: '杜比节点', quality: '2160P Dolby Vision', codec: 'HEVC Profile 8', bitrate: '32.8 Mbps', note: '支持动态元数据与全景声', msDelta: 8 },
    { name: '夸克聚合 · 4K 备份盘', provider: '夸克云盘', quality: '2160P SDR', codec: 'HEVC 8-bit', bitrate: '25.2 Mbps', note: '网盘高并发分片', msDelta: 14 },
    { name: '蓝光 1080P · 极速直链', provider: '国内 BGP', quality: '1080P 高码', codec: 'H.264 High', bitrate: '14.6 Mbps', note: '秒开免等待 · 稳定不卡', msDelta: 6 },
    { name: '官方解析 · 无损原声', provider: '官采通道', quality: '1080P 60fps', codec: 'HEVC Main10', bitrate: '18.2 Mbps', note: '高帧率顺滑解码', msDelta: 19 },
    { name: '移动/联通 · 多线加速', provider: '三网融合', quality: '1080P', codec: 'H.264', bitrate: '11.4 Mbps', note: '晚高峰专用分流', msDelta: 26, useAltEps: true },
    { name: '海外高速 CDN · 兜底线', provider: '跨境节点', quality: '1080P', codec: 'H.264', bitrate: '8.4 Mbps', note: '多地区容灾备用', msDelta: 72, useAltEps: true, forceWarn: true },
  ];

  const chosen = templatesBySite[site.id] ?? defaultTemplates;

  return chosen.map((tpl, idx) => {
    const latencyMs = Math.max(4, baseMs + tpl.msDelta);
    const status: 'ok' | 'warn' = tpl.forceWarn || latencyMs >= 95 ? 'warn' : 'ok';
    return {
      id: `${site.id}-route-${idx}`,
      siteId: site.id,
      siteName: site.name,
      name: tpl.name,
      provider: tpl.provider,
      quality: tpl.quality,
      codec: tpl.codec,
      bitrate: tpl.bitrate,
      latencyMs,
      episodeCount: tpl.useAltEps ? altEps : baseEps,
      status,
      probeStatus: 'idle',
      recommended: tpl.recommended,
      note: tpl.note,
    };
  });
}

export function buildEpisodeRanges(
  totalEps: number,
  chunkSize: number = 20,
  reverse: boolean = false
): EpisodeRangeChunk[] {
  const safeTotal = Math.max(1, Math.floor(totalEps));
  const safeSize = Math.max(1, Math.floor(chunkSize));
  const pad = (n: number) => String(n).padStart(2, '0');
  const chunks: EpisodeRangeChunk[] = [];

  if (!reverse) {
    for (let start = 1; start <= safeTotal; start += safeSize) {
      const end = Math.min(safeTotal, start + safeSize - 1);
      const episodes: number[] = [];
      for (let e = start; e <= end; e += 1) episodes.push(e);
      chunks.push({
        id: `asc-${start}-${end}`,
        label: start === end ? pad(start) : `${pad(start)}–${pad(end)}`,
        start,
        end,
        episodes,
      });
    }
    return chunks;
  }

  for (let start = safeTotal; start >= 1; start -= safeSize) {
    const end = Math.max(1, start - safeSize + 1);
    const episodes: number[] = [];
    for (let e = start; e >= end; e -= 1) episodes.push(e);
    chunks.push({
      id: `desc-${start}-${end}`,
      label: start === end ? pad(start) : `${pad(start)}–${pad(end)}`,
      start,
      end,
      episodes,
    });
  }
  return chunks;
}

export function filterEpisodesByQuery(episodes: number[], query: string): number[] {
  const digits = query.replace(/[^\d]/g, '');
  if (!digits) return episodes;
  const numericExact = Number(digits);
  return episodes.filter((ep) => {
    const raw = String(ep);
    const padded = raw.padStart(2, '0');
    return ep === numericExact || raw.includes(digits) || padded.includes(digits);
  });
}

export interface SplashCompletionState {
  progressPct: number;
  shouldFinish: boolean;
  reason: 'loading' | 'assets-ready' | 'timeout-cap';
}

export function computeSplashCompletionState(
  loadedCount: number,
  totalCount: number,
  elapsedMs: number,
  minDisplayMs: number = 900,
  maxDurationMs: number = 3000
): SplashCompletionState {
  const safeTotal = Math.max(1, totalCount);
  const clampedLoaded = Math.max(0, Math.min(safeTotal, loadedCount));
  const assetRatio = clampedLoaded / safeTotal;
  const timeRatio = Math.max(0, Math.min(1, elapsedMs / Math.max(1, maxDurationMs)));

  if (elapsedMs >= maxDurationMs) {
    return {
      progressPct: 100,
      shouldFinish: true,
      reason: 'timeout-cap',
    };
  }

  const allLoaded = clampedLoaded >= safeTotal;
  if (allLoaded && elapsedMs >= minDisplayMs) {
    return {
      progressPct: 100,
      shouldFinish: true,
      reason: 'assets-ready',
    };
  }

  const blended = Math.max(assetRatio * 0.88 + timeRatio * 0.12, timeRatio * 0.65);
  const progressPct = Math.min(allLoaded ? 98 : 95, Math.max(8, Math.round(blended * 100)));

  return {
    progressPct,
    shouldFinish: false,
    reason: 'loading',
  };
}

/* ==========================================================================
   TMDB v3 Drama Hub Aggregation Selectors (追剧聚合页，排除动漫)
   ========================================================================== */

export interface TmdbPersonCastCredit {
  title: TitleItem;
  character: string;
}

export interface TmdbPersonCrewCredit {
  title: TitleItem;
  job: string;
  department: string;
}

/** Mirrors TMDB v3 GET /person/{person_id} + GET /person/{person_id}/combined_credits */
export interface TmdbPersonProfile {
  id: number;
  name: string;
  originalName: string;
  knownForDepartment: string;
  gender: '男' | '女' | '未公开';
  birthday: string;
  placeOfBirth: string;
  alsoKnownAs: string[];
  popularity: number;
  biography: string;
  artKey: string;
  castCredits: TmdbPersonCastCredit[];
  crewCredits: TmdbPersonCrewCredit[];
  knownFor: TitleItem[];
}

/** Exclude anime from TMDB 「追剧」 hub (anime is served by Bangumi 「追番」). */
export function getTmdbDramaTitles(titles: TitleItem[]): TitleItem[] {
  return titles.filter((t) => t.type !== '动漫');
}

/** GET /trending/all/week (non-anime spotlight) */
export function getTmdbSpotlight(titles: TitleItem[], limit = 5): TitleItem[] {
  const drama = getTmdbDramaTitles(titles).filter((t) => t.status !== '即将上映');
  const trending = drama.filter((t) => t.shelves?.includes('trending'));
  const pool = trending.length >= limit ? trending : drama;
  return [...pool]
    .sort((a, b) => (b.voteCount ?? 0) - (a.voteCount ?? 0) || Number(b.score) - Number(a.score))
    .slice(0, limit);
}

/** GET /tv/on_the_air (剧集热播) */
export function getTmdbOnTheAirSeries(titles: TitleItem[], limit = 8): TitleItem[] {
  return getTmdbDramaTitles(titles)
    .filter((t) => t.type === '剧集' && t.status !== '即将上映')
    .sort((a, b) => (b.voteCount ?? 0) - (a.voteCount ?? 0) || Number(b.score) - Number(a.score))
    .slice(0, limit);
}

/** GET /movie/now_playing (院线正在热映) */
export function getTmdbNowPlayingMovies(titles: TitleItem[], limit = 6): TitleItem[] {
  return getTmdbDramaTitles(titles)
    .filter((t) => t.type === '电影' && t.status !== '即将上映')
    .sort((a, b) => {
      const aNow = a.shelves?.includes('now_playing') ? 1 : 0;
      const bNow = b.shelves?.includes('now_playing') ? 1 : 0;
      if (aNow !== bNow) return bNow - aNow;
      return (b.voteCount ?? 0) - (a.voteCount ?? 0) || Number(b.score) - Number(a.score);
    })
    .slice(0, limit);
}

/** GET /movie/top_rated + GET /tv/top_rated */
export function getTmdbTopRatedDrama(titles: TitleItem[], limit = 9): TitleItem[] {
  return getTmdbDramaTitles(titles)
    .filter((t) => t.status !== '即将上映')
    .sort((a, b) => Number(b.score) - Number(a.score) || (b.voteCount ?? 0) - (a.voteCount ?? 0))
    .slice(0, limit);
}

/** GET /discover/tv?with_genres=10764|10767 (综艺) */
export function getTmdbVarietyShows(titles: TitleItem[], limit = 4): TitleItem[] {
  return getTmdbDramaTitles(titles)
    .filter((t) => t.type === '综艺' || t.type === '音乐')
    .sort((a, b) => (b.voteCount ?? 0) - (a.voteCount ?? 0) || Number(b.score) - Number(a.score))
    .slice(0, limit);
}

/** GET /discover/tv|movie?with_genres=99 (纪录片) */
export function getTmdbDocumentaries(titles: TitleItem[], limit = 4): TitleItem[] {
  return getTmdbDramaTitles(titles)
    .filter((t) => t.type === '纪录片')
    .sort((a, b) => Number(b.score) - Number(a.score) || (b.voteCount ?? 0) - (a.voteCount ?? 0))
    .slice(0, limit);
}

/** GET /movie/upcoming (即将上映 · 院线/新剧前瞻) */
export function getTmdbUpcomingDrama(titles: TitleItem[], limit = 4): TitleItem[] {
  const explicit = getTmdbDramaTitles(titles).filter((t) => t.status === '即将上映');
  const shelf = getTmdbDramaTitles(titles).filter(
    (t) => t.status !== '即将上映' && t.shelves?.includes('upcoming')
  );
  const merged = [...explicit, ...shelf];
  const seen = new Set<string>();
  const deduped: TitleItem[] = [];
  for (const item of merged) {
    if (!seen.has(item.id)) {
      seen.add(item.id);
      deduped.push(item);
    }
  }
  return deduped
    .sort((a, b) => (b.releaseDate ?? b.year).localeCompare(a.releaseDate ?? a.year))
    .slice(0, limit);
}

const KNOWN_TMDB_PERSON_META: Record<
  string,
  Partial<Omit<TmdbPersonProfile, 'castCredits' | 'crewCredits' | 'knownFor'>>
> = {
  范伟: {
    id: 141782,
    originalName: 'Fan Wei',
    knownForDepartment: '表演',
    gender: '男',
    birthday: '1962-09-02',
    placeOfBirth: '中国辽宁省沈阳市',
    alsoKnownAs: ['Fan Wei', '范伟'],
    popularity: 42.6,
    artKey: 'p_autumn',
    biography:
      '中国内地著名男演员、国家一级演员。凭借细腻克制的现实主义表演风格广受赞誉，代表作包括《漫长的季节》《白桦林来信》《不成问题的问题》等，多次斩获国内外重要影展最佳男主角奖。',
  },
  秦昊: {
    id: 118546,
    originalName: 'Qin Hao',
    knownForDepartment: '表演',
    gender: '男',
    birthday: '1978-05-19',
    placeOfBirth: '中国辽宁省沈阳市',
    alsoKnownAs: ['Qin Hao', '秦昊'],
    popularity: 38.4,
    artKey: 'p_noir',
    biography:
      '毕业于中央戏剧学院表演系。早期多次随娄烨等导演作品入围戛纳国际电影节主竞赛单元，近年在《漫长的季节》《隐秘的角落》等悬疑剧集中展现出极具张力的角色塑造力。',
  },
  辛爽: {
    id: 2641092,
    originalName: 'Xin Shuang',
    knownForDepartment: '导演',
    gender: '男',
    birthday: '1981-04-12',
    placeOfBirth: '中国吉林省吉林市',
    alsoKnownAs: ['Xin Shuang', '辛爽'],
    popularity: 31.8,
    artKey: 'p_autumn',
    biography:
      '中国内地导演、编剧、音乐人。擅长将类型片叙事、东方生活质感与强烈的配乐美学结合，执导的《漫长的季节》《隐秘的角落》成为华语精品短剧标杆之作。',
  },
  胡歌: {
    id: 109432,
    originalName: 'Hu Ge',
    knownForDepartment: '表演',
    gender: '男',
    birthday: '1982-09-20',
    placeOfBirth: '中国上海市',
    alsoKnownAs: ['Hu Ge', 'Hugh Hu'],
    popularity: 49.2,
    artKey: 'p_shanghai',
    biography:
      '毕业于上海戏剧学院表演系，中国内地知名男演员。凭《繁花 · 沪上夜曲》《琅琊榜》等作品多次获得白玉兰奖最佳男主角，擅长以松弛而富有分寸感的演绎刻画时代人物。',
  },
  王家卫: {
    id: 12453,
    originalName: 'Wong Kar-wai',
    knownForDepartment: '导演',
    gender: '男',
    birthday: '1958-07-17',
    placeOfBirth: '中国上海市',
    alsoKnownAs: ['Wong Kar-wai', '王家衛'],
    popularity: 54.1,
    artKey: 'p_shanghai',
    biography:
      '国际著名电影导演、编剧及监制，首位获得戛纳电影节最佳导演奖的华人导演。以独树一帜的抽帧光影、色彩构图与都市疏离美学著称，近年执导首部剧集《繁花 · 沪上夜曲》。',
  },
  辛芷蕾: {
    id: 1621408,
    originalName: 'Xin Zhilei',
    knownForDepartment: '表演',
    gender: '女',
    birthday: '1986-04-08',
    placeOfBirth: '中国黑龙江省鹤岗市',
    alsoKnownAs: ['Xin Zhilei'],
    popularity: 40.5,
    artKey: 'p_bamboo2',
    biography:
      '中国内地女演员，凭借锋利沉稳的气场与层次分明的银幕表现力活跃于电影与剧集领域，代表作涵盖《繁花 · 沪上夜曲》《青冥剑影 II：雪夜残谱》《绣春刀 II》等。',
  },
  张震: {
    id: 1621,
    originalName: 'Chang Chen',
    knownForDepartment: '表演',
    gender: '男',
    birthday: '1976-10-14',
    placeOfBirth: '中国台湾台北市',
    alsoKnownAs: ['Chang Chen', '张震'],
    popularity: 44.7,
    artKey: 'p_bamboo',
    biography:
      '华语影坛实力派男演员，少年时期因《牯岭街少年杀人事件》步入影坛，长期与多位华语及国际名导合作，在《青冥剑影》系列与多部武侠、科幻大片中均有亮眼表现。',
  },
  程墨: {
    id: 3102845,
    originalName: 'Cheng Mo',
    knownForDepartment: '导演',
    gender: '男',
    birthday: '1980-11-03',
    placeOfBirth: '中国四川省成都市',
    alsoKnownAs: ['Cheng Mo'],
    popularity: 28.9,
    artKey: 'p_bamboo',
    biography:
      '新生代东方动作美学导演，专注于实景武侠影像与杜比视界高动态摄影，执导《青冥剑影》与《青冥剑影 II：雪夜残谱》，重塑当代华语武侠银幕视觉语言。',
  },
  马库斯·维伦: {
    id: 1842901,
    originalName: 'Marcus Velen',
    knownForDepartment: '导演',
    gender: '男',
    birthday: '1975-06-14',
    placeOfBirth: '英国伦敦',
    alsoKnownAs: ['Marcus Velen'],
    popularity: 46.3,
    artKey: 'p_orbital',
    biography:
      '英国科幻与硬核实拍导演，偏好胶片大画幅摄影与极简电子交响配乐，执导的《轨道之外》《零号轨道：黎明前哨》以极高的太空工业质感获得全球口碑与票房双丰收。',
  },
  拉尔夫·费因斯: {
    id: 5469,
    originalName: 'Ralph Fiennes',
    knownForDepartment: '表演',
    gender: '男',
    birthday: '1962-12-22',
    placeOfBirth: '英国萨福克郡伊普斯威奇',
    alsoKnownAs: ['Ralph Nathaniel Twisleton-Wykeham-Fiennes'],
    popularity: 56.8,
    artKey: 'p_orbital',
    biography:
      '英国著名演员、导演，皇家莎士比亚剧团出身，曾获奥斯卡金像奖多次提名与英国电影学院奖，擅长诠释内敛复杂且极具压迫感的银幕角色。',
  },
  艾丽·范宁: {
    id: 18050,
    originalName: 'Elle Fanning',
    knownForDepartment: '表演',
    gender: '女',
    birthday: '1998-04-09',
    placeOfBirth: '美国佐治亚州科尼尔斯',
    alsoKnownAs: ['Mary Elle Fanning'],
    popularity: 51.4,
    artKey: 'p_arctic',
    biography:
      '美国女演员，童星出道并迅速成长为兼具艺术片灵气与商业大片驾驭力的青年演员，在《轨道之外》《零号轨道：黎明前哨》中表现出色。',
  },
  杰西·普莱蒙: {
    id: 88124,
    originalName: 'Jesse Plemons',
    knownForDepartment: '表演',
    gender: '男',
    birthday: '1988-04-02',
    placeOfBirth: '美国德克萨斯州达拉斯',
    alsoKnownAs: ['Jesse Lon Plemons'],
    popularity: 47.9,
    artKey: 'p_arctic',
    biography:
      '美国实力派男演员，曾获奥斯卡最佳男配角提名及戛纳电影节最佳男演员奖，以沉静精准的台词节奏和极具反差感的角色跨度著称。',
  },
  大卫·阿滕伯勒: {
    id: 10912,
    originalName: 'David Attenborough',
    knownForDepartment: '表演',
    gender: '男',
    birthday: '1926-05-08',
    placeOfBirth: '英国伦敦',
    alsoKnownAs: ['Sir David Attenborough'],
    popularity: 45.2,
    artKey: 'p_ocean',
    biography:
      '英国自然历史纪录片先驱、广播员与博物学家，逾七十年来为 BBC Earth 等机构制作并献声多部殿堂级自然纪录片，是全球自然影像的标志性声音。',
  },
};

function hashStringToId(input: string, base: number): number {
  let h = 0;
  for (let i = 0; i < input.length; i += 1) {
    h = (h * 31 + input.charCodeAt(i)) >>> 0;
  }
  return base + (h % 890000);
}

/**
 * Resolve TMDB Person profile + combined_credits from real catalog relationships.
 * Mirrors TMDB v3: GET /person/{person_id} + GET /person/{person_id}/combined_credits.
 */
export function resolveTmdbPersonProfile(
  personName: string,
  allTitles: TitleItem[]
): TmdbPersonProfile {
  const clean = personName.trim();
  const castCredits: TmdbPersonCastCredit[] = [];
  const crewCredits: TmdbPersonCrewCredit[] = [];
  const castSeen = new Set<string>();
  const crewSeen = new Set<string>();

  for (const title of allTitles) {
    const castHit = title.cast?.find((c) => c.name === clean);
    if (castHit && !castSeen.has(title.id)) {
      castSeen.add(title.id);
      castCredits.push({ title, character: castHit.character });
    }

    if (title.directors?.includes(clean)) {
      const k = `${title.id}-导演`;
      if (!crewSeen.has(k)) {
        crewSeen.add(k);
        crewCredits.push({ title, job: '导演', department: 'Directing' });
      }
    }
    if (title.writers?.includes(clean)) {
      const k = `${title.id}-编剧`;
      if (!crewSeen.has(k)) {
        crewSeen.add(k);
        crewCredits.push({ title, job: '编剧', department: 'Writing' });
      }
    }
    for (const c of title.crew ?? []) {
      if (c.name === clean) {
        const k = `${title.id}-${c.job}`;
        if (!crewSeen.has(k)) {
          crewSeen.add(k);
          crewCredits.push({ title, job: c.job, department: c.department ?? 'Production' });
        }
      }
    }
  }

  castCredits.sort(
    (a, b) => Number(b.title.year) - Number(a.title.year) || Number(b.title.score) - Number(a.title.score)
  );
  crewCredits.sort(
    (a, b) => Number(b.title.year) - Number(a.title.year) || Number(b.title.score) - Number(a.title.score)
  );

  const combinedMap = new Map<string, TitleItem>();
  for (const item of [...castCredits.map((c) => c.title), ...crewCredits.map((c) => c.title)]) {
    if (!combinedMap.has(item.id)) combinedMap.set(item.id, item);
  }
  const knownFor = Array.from(combinedMap.values())
    .sort((a, b) => Number(b.score) - Number(a.score) || (b.voteCount ?? 0) - (a.voteCount ?? 0))
    .slice(0, 6);

  const meta = KNOWN_TMDB_PERSON_META[clean];
  const primaryTitle = knownFor[0];
  const inferredDept =
    meta?.knownForDepartment ??
    (crewCredits.length > castCredits.length
      ? crewCredits[0]?.job === '导演'
        ? '导演'
        : crewCredits[0]?.job === '编剧'
          ? '编剧'
          : crewCredits[0]?.job ?? '制作'
      : '表演');

  const artKey =
    meta?.artKey ??
    primaryTitle?.po ??
    'p_autumn';

  const worksLabel = knownFor
    .slice(0, 3)
    .map((t) => `《${t.t}》`)
    .join('、');

  return {
    id: meta?.id ?? hashStringToId(clean, 100000),
    name: clean,
    originalName: meta?.originalName ?? clean,
    knownForDepartment: inferredDept,
    gender: meta?.gender ?? '未公开',
    birthday: meta?.birthday ?? '1984-08-15',
    placeOfBirth: meta?.placeOfBirth ?? (primaryTitle?.country ?? primaryTitle?.region ?? '中国大陆'),
    alsoKnownAs: meta?.alsoKnownAs ?? [clean],
    popularity: meta?.popularity ?? Number((22 + knownFor.length * 6.4).toFixed(1)),
    biography:
      meta?.biography ??
      `${clean}，活跃于${primaryTitle?.region ?? '华语及国际'}影视领域的${inferredDept}创作者。在 TMDB 演职员档案中收录有${worksLabel || '多部高分影视作品'}，以鲜明的风格与稳定的作品口碑受到观众喜爱。`,
    artKey,
    castCredits,
    crewCredits,
    knownFor,
  };
}

