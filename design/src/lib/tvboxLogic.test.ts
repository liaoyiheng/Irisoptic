import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildChapterMarks,
  buildConcurrentSitePlans,
  buildEpisodeRanges,
  buildSiteRoutesForTitle,
  computeProgressPct,
  computeSplashCompletionState,
  computeStageScale,
  extractCatalogFilterOptions,
  filterCatalogTitles,
  filterEpisodesByQuery,
  filterSitesForModal,
  filterTitles,
  filterTmdbDiscover,
  formatTimecode,
  getBufferingDescriptor,
  groupWatchRecordsByDate,
  parseBackupPayload,
  probeRoutesWithAutoSelect,
  resolvePanNoticeForSite,
  resolvePhonePlayerMode,
  runSiteLatencyBenchmark,
  seekPosition,
  serializeBackupPayload,
  shouldShowNextEpisode,
  shouldShowSkipIntro,
  sortSearchQueueGroups,
  type PanAccountState,
  type SiteItem,
  type TitleItem,
  type WatchRecordItem,
} from './tvboxLogic';

const sampleTitles: TitleItem[] = [
  {
    id: 'autumn',
    t: '漫长的季节',
    originalTitle: 'The Long Season',
    py: 'MCJJ',
    type: '剧集',
    region: '中国大陆',
    year: '2023',
    genre: '悬疑 · 剧情',
    score: '9.4',
    voteCount: 4820,
    releaseDate: '2023-04-22',
    q: '4K',
    hdr: 'HDR10',
    eps: 12,
    ep: 8,
    site: '玩偶 4K',
    bd: 'bd_autumn',
    po: 'p_autumn',
    w: 'bd_autumn',
    desc: '北方小城往事',
    durationSec: 3600,
    introEndSec: 90,
    outroStartSec: 3465,
    ambientHue: '#d97706',
  },
  {
    id: 'orbital',
    t: '轨道之外',
    originalTitle: 'Beyond the Orbit',
    py: 'GDZW',
    type: '电影',
    region: '欧美',
    year: '2025',
    genre: '科幻 · 冒险',
    score: '8.8',
    voteCount: 6410,
    releaseDate: '2025-07-18',
    q: '4K',
    hdr: 'Dolby Vision',
    eps: 1,
    site: '星光原盘',
    bd: 'w_orbital',
    po: 'p_orbital',
    w: 'w_orbital',
    desc: '近地轨道自救',
    durationSec: 7200,
    introEndSec: 0,
    outroStartSec: 6900,
    ambientHue: '#2563eb',
  },
  {
    id: 'anime',
    t: '星尘巡游记',
    originalTitle: 'Stardust Odyssey',
    py: 'XCXYJ',
    type: '动漫',
    region: '日本',
    year: '2025',
    genre: '动画 · 奇幻',
    score: '9.1',
    voteCount: 5120,
    releaseDate: '2025-04-06',
    q: '4K',
    hdr: 'SDR',
    eps: 24,
    site: '番剧聚合',
    bd: 'w_anime',
    po: 'p_anime',
    w: 'w_anime',
    desc: '星云旅途',
    durationSec: 1480,
    introEndSec: 90,
    outroStartSec: 1380,
    ambientHue: '#6d4cd6',
  },
];

const sampleSites: SiteItem[] = [
  { id: 'wo', name: '玩偶 4K', ms: 24, sig: 4, st: 'ok', on: true, enabled: true, protocol: 'JS', panRequired: 'quark' },
  { id: 'nas', name: '家庭 NAS · Emby', ms: 6, sig: 4, st: 'ok', on: false, enabled: true, protocol: 'Emby' },
  { id: 'dm', name: '番剧聚合', ms: 64, sig: 4, st: 'ok', on: false, enabled: true, protocol: 'CSP' },
  { id: 'xg', name: '星光原盘', ms: 112, sig: 3, st: 'warn', on: false, enabled: true, protocol: 'JSON', panRequired: 'aliyun' },
];

test('filterTitles matches Chinese title, original title, pinyin initials, region, and category', () => {
  assert.equal(filterTitles(sampleTitles, '漫长').length, 1);
  assert.equal(filterTitles(sampleTitles, 'long season')[0].id, 'autumn');
  assert.equal(filterTitles(sampleTitles, 'mcjj')[0].id, 'autumn');
  assert.equal(filterTitles(sampleTitles, '科幻')[0].id, 'orbital');
  assert.equal(filterTitles(sampleTitles, '日本')[0].id, 'anime');
  assert.equal(filterTitles(sampleTitles, '', '电影').length, 1);
  assert.equal(filterTitles(sampleTitles, '', '全部').length, 3);
});

test('filterTmdbDiscover filters by category, genre, region, year and sorts by popular, rating, newest', () => {
  const byPopular = filterTmdbDiscover(sampleTitles, {
    category: '全部',
    genre: '全部',
    region: '全部',
    year: '全部',
    sortBy: 'popular',
  });
  assert.deepEqual(byPopular.map((t) => t.id), ['orbital', 'anime', 'autumn']);

  const byRating = filterTmdbDiscover(sampleTitles, {
    category: '全部',
    genre: '全部',
    region: '全部',
    year: '全部',
    sortBy: 'rating',
  });
  assert.deepEqual(byRating.map((t) => t.id), ['autumn', 'anime', 'orbital']);

  const byNewest = filterTmdbDiscover(sampleTitles, {
    category: '全部',
    genre: '全部',
    region: '全部',
    year: '全部',
    sortBy: 'newest',
  });
  assert.equal(byNewest[0].id, 'orbital');

  const sciFi = filterTmdbDiscover(sampleTitles, {
    category: '电影',
    genre: '科幻',
    region: '欧美',
    year: '2025',
    sortBy: 'popular',
  });
  assert.equal(sciFi.length, 1);
  assert.equal(sciFi[0].id, 'orbital');
});

test('sortSearchQueueGroups orders resolved hits first, then pending, then empty', () => {
  const plans = [
    { siteId: 'empty1', siteName: '空站', latencyMs: 12, delayMs: 120, status: 'empty' as const, results: [] },
    { siteId: 'pending1', siteName: '加载中', latencyMs: 15, delayMs: 220, status: 'ok' as const, results: [] },
    {
      siteId: 'hit1',
      siteName: '命中站',
      latencyMs: 30,
      delayMs: 250,
      status: 'ok' as const,
      results: [
        {
          id: 'r1',
          siteId: 'hit1',
          siteName: '命中站',
          title: sampleTitles[0],
          displayTitle: '漫长的季节',
          edition: '4K',
          quality: '4K',
          codec: 'HEVC',
          bitrate: '30Mbps',
          latencyMs: 30,
          note: '',
          episodes: 12,
          matchType: 'exact' as const,
        },
      ],
    },
  ];
  const resolved = new Set(['hit1', 'empty1']);
  const ordered = sortSearchQueueGroups(plans, resolved);
  assert.deepEqual(
    ordered.map((p) => p.siteId),
    ['hit1', 'pending1', 'empty1']
  );
});

test('groupWatchRecordsByDate groups records into 今天, 昨天, and descending dates', () => {
  const records: WatchRecordItem[] = [
    { id: '1', titleId: 'a', title: 'A', po: 'p', bd: 'b', episode: 1, totalEpisodes: 10, progressPct: 50, remainingText: '10m', siteName: 'S', watchedAtIso: '2026-11-28T10:00:00Z', dayBucket: '2026-11-28' },
    { id: '2', titleId: 'b', title: 'B', po: 'p', bd: 'b', episode: 2, totalEpisodes: 10, progressPct: 50, remainingText: '10m', siteName: 'S', watchedAtIso: '2026-12-02T14:00:00Z', dayBucket: '今天' },
    { id: '3', titleId: 'c', title: 'C', po: 'p', bd: 'b', episode: 3, totalEpisodes: 10, progressPct: 50, remainingText: '10m', siteName: 'S', watchedAtIso: '2026-12-01T21:00:00Z', dayBucket: '昨天' },
    { id: '4', titleId: 'd', title: 'D', po: 'p', bd: 'b', episode: 4, totalEpisodes: 10, progressPct: 50, remainingText: '10m', siteName: 'S', watchedAtIso: '2026-12-02T09:00:00Z', dayBucket: '今天' },
  ];
  const groups = groupWatchRecordsByDate(records);
  assert.deepEqual(groups.map((g) => g.label), ['今天', '昨天', '2026-11-28']);
  assert.equal(groups[0].items.length, 2);
  assert.equal(groups[0].items[0].id, '2');
});

test('resolvePanNoticeForSite detects missing, expired, quota_full, and valid pan credentials', () => {
  const accounts: PanAccountState[] = [
    { id: 'quark', name: '夸克', subtitle: '', supportsQr: true, fields: [], values: {}, configured: true, status: 'ok' },
    { id: 'aliyun', name: '阿里', subtitle: '', supportsQr: true, fields: [], values: {}, configured: true, status: 'expired' },
    { id: 'pan115', name: '115', subtitle: '', supportsQr: true, fields: [], values: {}, configured: false, status: 'unconfigured' },
  ];
  assert.equal(resolvePanNoticeForSite(sampleSites[0], accounts), null);
  assert.equal(resolvePanNoticeForSite(sampleSites[1], accounts), null);
  assert.equal(resolvePanNoticeForSite(sampleSites[3], accounts), 'PAN_AUTH_EXPIRED');
  assert.equal(
    resolvePanNoticeForSite({ ...sampleSites[3], panRequired: 'pan115' }, accounts),
    'PAN_AUTH_REQUIRED'
  );
});

test('probeRoutesWithAutoSelect assigns probe statuses and selects fastest available route', () => {
  const routes = buildSiteRoutesForTitle(sampleTitles[0], sampleSites[0]);
  const res = probeRoutesWithAutoSelect(routes, 3);
  assert.equal(res.routes.length, routes.length);
  assert.ok(res.fastestRouteId !== null);
  assert.ok(res.routes.every((r) => r.probeStatus !== 'idle'));
  const picked = res.routes.find((r) => r.id === res.fastestRouteId)!;
  const minMs = Math.min(...res.routes.filter((r) => r.probeStatus !== 'unavailable').map((r) => r.latencyMs));
  assert.equal(picked.latencyMs, minMs);
});

test('filterSitesForModal filters by keyword and enabled-only state', () => {
  const mixed = [
    ...sampleSites,
    { id: 'off', name: '停用测试站', ms: 88, sig: 3, st: 'ok' as const, on: false, enabled: false, protocol: 'JS' as const },
  ];
  assert.equal(filterSitesForModal(mixed, '', true).length, 4);
  assert.equal(filterSitesForModal(mixed, '', false).length, 5);
  assert.equal(filterSitesForModal(mixed, 'CSP', true).length, 1);
  assert.equal(filterSitesForModal(mixed, 'JS', true).length, 2);
  assert.equal(filterSitesForModal(mixed, '停用', false).length, 1);
});

test('serializeBackupPayload and parseBackupPayload roundtrip and reject malformed JSON', () => {
  const json = serializeBackupPayload({
    schemaVersion: 2,
    exportedAt: '2026-12-02T12:00:00Z',
    appVersion: '0.9.4',
    favorites: ['autumn', 'polar'],
    activeRepoId: 'xinghe',
    homeRecommendMode: 'tmdb',
    tmdbRegion: 'CN',
    watchRecordCount: 4,
    incognitoMode: false,
  });
  const parsed = parseBackupPayload(json);
  assert.equal(parsed.ok, true);
  if (parsed.ok) {
    assert.deepEqual(parsed.data.favorites, ['autumn', 'polar']);
    assert.equal(parsed.data.tmdbRegion, 'CN');
  }
  const bad = parseBackupPayload('{not-json');
  assert.equal(bad.ok, false);
});

test('extractCatalogFilterOptions returns scoped regions, years, and HDR formats', () => {
  const allOpts = extractCatalogFilterOptions(sampleTitles, '全部');
  assert.deepEqual(allOpts.regions, ['全部', '中国大陆', '欧美', '日本']);
  assert.deepEqual(allOpts.years, ['全部', '2025', '2023']);

  const movieOpts = extractCatalogFilterOptions(sampleTitles, '电影');
  assert.deepEqual(movieOpts.regions, ['全部', '欧美']);
  assert.deepEqual(movieOpts.years, ['全部', '2025']);
});

test('filterCatalogTitles filters across category, region, year, HDR and sorts accurately', () => {
  const filtered = filterCatalogTitles(sampleTitles, {
    category: '电影',
    region: '欧美',
    year: '2025',
    hdr: 'Dolby Vision',
    sortBy: 'default',
  });
  assert.equal(filtered.length, 1);
  assert.equal(filtered[0].id, 'orbital');

  const byScore = filterCatalogTitles(sampleTitles, {
    category: '全部',
    region: '全部',
    year: '全部',
    hdr: '全部',
    sortBy: 'score',
  });
  assert.deepEqual(byScore.map((t) => t.id), ['autumn', 'anime', 'orbital']);
});

test('buildConcurrentSitePlans creates staggered multi-site responses with exact and fuzzy hits', () => {
  const plans = buildConcurrentSitePlans('漫长的季节', sampleTitles[0], sampleTitles, sampleSites);
  assert.equal(plans.length, 4);
  const nasPlan = plans.find((p) => p.siteId === 'nas')!;
  const woPlan = plans.find((p) => p.siteId === 'wo')!;
  const dmPlan = plans.find((p) => p.siteId === 'dm')!;
  const xgPlan = plans.find((p) => p.siteId === 'xg')!;
  assert.ok(nasPlan.delayMs < xgPlan.delayMs);
  assert.ok(woPlan.results.some((r) => r.matchType === 'exact'));
  assert.equal(nasPlan.results[0].recommended, true);
  assert.equal(dmPlan.results.filter((r) => r.matchType === 'exact').length, 0);
  assert.equal(xgPlan.status, 'warn');
});

test('formatTimecode, seekPosition, computeProgressPct, skip intro, and next episode work accurately', () => {
  assert.equal(formatTimecode(0), '00:00');
  assert.equal(formatTimecode(90), '01:30');
  assert.equal(formatTimecode(3665), '01:01:05');
  assert.equal(seekPosition(50, 15, 3600), 65);
  assert.equal(seekPosition(5, -20, 3600), 0);
  assert.equal(computeProgressPct(1800, 3600), 50);
  assert.equal(shouldShowSkipIntro(25, 90), true);
  assert.equal(shouldShowNextEpisode(3470, 3465, 8, 12), true);
});

test('runSiteLatencyBenchmark, computeStageScale, buildChapterMarks, resolvePhonePlayerMode, buffering, routes, ranges, splash', () => {
  const res = runSiteLatencyBenchmark(sampleSites, 2);
  assert.ok(res.every((s) => s.ms >= 4));
  const fit = computeStageScale(1440, 820, 1920, 1080, false);
  assert.ok(fit > 0 && fit <= 1);
  const marks = buildChapterMarks(sampleTitles[0]);
  assert.equal(marks[0].label, '正片开始');
  assert.equal(resolvePhonePlayerMode('landscape', null), 'landscape-fullscreen');
  assert.equal(resolvePhonePlayerMode('landscape', 'portrait'), 'portrait-half');
  const init = getBufferingDescriptor('initial', '夸克网盘直连', '2160P HDR10', 24);
  assert.ok(init.totalMs > init.connectMs);
  const asc = buildEpisodeRanges(52, 20, false);
  assert.equal(asc.length, 3);
  assert.deepEqual(filterEpisodesByQuery([1, 8, 14, 24], '第14集'), [14]);
  const ready = computeSplashCompletionState(12, 12, 950, 900, 3000);
  assert.equal(ready.shouldFinish, true);
});

import { TITLES } from '../data/catalog';
import {
  getTmdbDocumentaries,
  getTmdbDramaTitles,
  getTmdbNowPlayingMovies,
  getTmdbOnTheAirSeries,
  getTmdbSpotlight,
  getTmdbTopRatedDrama,
  getTmdbUpcomingDrama,
  getTmdbVarietyShows,
  resolveTmdbPersonProfile,
} from './tvboxLogic';

test('TMDB Drama Hub selectors exclude anime and return complete non-empty shelves', () => {
  const dramaOnly = getTmdbDramaTitles(TITLES);
  assert.ok(dramaOnly.every((t) => t.type !== '动漫'));
  assert.ok(dramaOnly.length >= 20);

  const spotlight = getTmdbSpotlight(TITLES, 5);
  assert.equal(spotlight.length, 5);
  assert.ok(spotlight.every((t) => t.type !== '动漫' && t.status !== '即将上映'));

  const series = getTmdbOnTheAirSeries(TITLES, 6);
  assert.equal(series.length, 6);
  assert.ok(series.every((t) => t.type === '剧集'));

  const movies = getTmdbNowPlayingMovies(TITLES, 6);
  assert.equal(movies.length, 6);
  assert.ok(movies.every((t) => t.type === '电影' && t.status !== '即将上映'));

  const topRated = getTmdbTopRatedDrama(TITLES, 9);
  assert.equal(topRated.length, 9);
  for (let i = 1; i < topRated.length; i += 1) {
    assert.ok(Number(topRated[i - 1].score) >= Number(topRated[i].score));
  }

  const variety = getTmdbVarietyShows(TITLES, 4);
  assert.equal(variety.length, 4);
  assert.ok(variety.every((t) => t.type === '综艺' || t.type === '音乐'));

  const docs = getTmdbDocumentaries(TITLES, 4);
  assert.equal(docs.length, 4);
  assert.ok(docs.every((t) => t.type === '纪录片'));

  const upcoming = getTmdbUpcomingDrama(TITLES, 4);
  assert.equal(upcoming.length, 4);
  assert.ok(upcoming.some((t) => t.status === '即将上映'));
});

test('resolveTmdbPersonProfile aggregates cast & crew credits cleanly across catalog', () => {
  const fanWei = resolveTmdbPersonProfile('范伟', TITLES);
  assert.equal(fanWei.name, '范伟');
  assert.equal(fanWei.knownForDepartment, '表演');
  assert.ok(fanWei.castCredits.length >= 3);
  assert.ok(fanWei.castCredits.some((c) => c.title.id === 'autumn' && c.character === '王响'));

  const marcus = resolveTmdbPersonProfile('马库斯·维伦', TITLES);
  assert.equal(marcus.knownForDepartment, '导演');
  assert.ok(marcus.crewCredits.length >= 3);
  assert.ok(marcus.crewCredits.some((c) => c.job === '导演'));
});

