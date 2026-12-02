export interface TitleItem {
  id: string;
  t: string;
  py: string;
  type: '剧集' | '电影' | '纪录片' | '动漫' | '音乐';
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
}

export interface SiteItem {
  id: string;
  name: string;
  ms: number;
  sig: number;
  st: 'ok' | 'warn';
  on: boolean;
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

/**
 * Filter titles by search query (supports Chinese title, pinyin initials, genre, region, type, or site)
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

  const regionOrder = ['中国大陆', '欧美', '日本', '欧洲', '全球'];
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
      const hay = `${t.t} ${t.genre} ${t.type} ${t.region} ${t.desc}`.toLowerCase();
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
 * Each sub-site responds asynchronously with staggered network latency and returns
 * a realistic mix of exact and fuzzy/related works (mirroring real TVBox multi-site search).
 */
export function buildConcurrentSitePlans(
  query: string,
  anchorTitle: TitleItem | null,
  titles: TitleItem[],
  sites: SiteItem[]
): SubSiteFetchPlan[] {
  const trimmed = query.trim();
  const exactTitles = anchorTitle
    ? [anchorTitle]
    : trimmed
      ? filterTitles(titles, trimmed, '全部')
      : titles.slice(0, 4);

  const fuzzyTitles = trimmed
    ? findFuzzyRelatedTitles(trimmed, exactTitles, titles)
    : [];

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

  return sites.map((site, idx) => {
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
export function shouldShowSkipIntro(
  currentSec: number,
  introEndSec: number
): boolean {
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

/**
 * Resolve the Android phone player layout mode based on the video's native aspect orientation
 * and any explicit user rotation override:
 * - Landscape video (16:9 / 21:9) auto-enters landscape fullscreen; user can collapse to portrait half-screen.
 * - Portrait video (9:16) auto-plays in upright portrait fullscreen.
 */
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

/**
 * Build realistic Chinese streaming handshake & buffering telemetry copy for the optical loader.
 */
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

/**
 * Generate a realistic multi-route list belonging to a single TVBox site for a given title.
 * Mirrors real TVBox sites where one site can expose 6-8+ cloud drive, Remux, and CDN routes.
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
      recommended: tpl.recommended,
      note: tpl.note,
    };
  });
}

/**
 * Split any total episode count into clean navigable range chunks (ascending or descending)
 * so high-episode-count series (30, 50, 100+ eps) remain effortless to scan and pick.
 */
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

/**
 * Filter an episode number array by a quick-jump query (e.g. "14", "08", "第8集").
 */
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

/**
 * Pure deterministic splash screen readiness & hard timeout cap calculator.
 * Ensures home assets have time to load cleanly while guaranteeing completion <= maxDurationMs (3000ms).
 */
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

  // Smoothly blend real asset progress with time floor so progress bar feels responsive and honest
  const blended = Math.max(assetRatio * 0.88 + timeRatio * 0.12, timeRatio * 0.65);
  const progressPct = Math.min(allLoaded ? 98 : 95, Math.max(8, Math.round(blended * 100)));

  return {
    progressPct,
    shouldFinish: false,
    reason: 'loading',
  };
}


