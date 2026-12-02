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
  filterTitles,
  formatTimecode,
  getBufferingDescriptor,
  resolvePhonePlayerMode,
  runSiteLatencyBenchmark,
  seekPosition,
  shouldShowNextEpisode,
  shouldShowSkipIntro,
  type SiteItem,
  type TitleItem,
} from './tvboxLogic';

const sampleTitles: TitleItem[] = [
  {
    id: 'autumn',
    t: '漫长的季节',
    py: 'MCJJ',
    type: '剧集',
    region: '中国大陆',
    year: '2023',
    genre: '悬疑 · 剧情',
    score: '9.4',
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
    py: 'GDZW',
    type: '电影',
    region: '欧美',
    year: '2025',
    genre: '科幻 · 冒险',
    score: '8.8',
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
    py: 'XCXYJ',
    type: '动漫',
    region: '日本',
    year: '2025',
    genre: '动画 · 奇幻',
    score: '9.1',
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
  { id: 'wo', name: '玩偶 4K', ms: 24, sig: 4, st: 'ok', on: true },
  { id: 'nas', name: '家庭 NAS · Emby', ms: 6, sig: 4, st: 'ok', on: false },
  { id: 'dm', name: '番剧聚合', ms: 64, sig: 4, st: 'ok', on: false },
  { id: 'xg', name: '星光原盘', ms: 112, sig: 3, st: 'warn', on: false },
];

test('filterTitles matches Chinese title, pinyin initials, region, and category', () => {
  assert.equal(filterTitles(sampleTitles, '漫长').length, 1);
  assert.equal(filterTitles(sampleTitles, 'mcjj')[0].id, 'autumn');
  assert.equal(filterTitles(sampleTitles, '科幻')[0].id, 'orbital');
  assert.equal(filterTitles(sampleTitles, '日本')[0].id, 'anime');
  assert.equal(filterTitles(sampleTitles, '', '电影').length, 1);
  assert.equal(filterTitles(sampleTitles, '', '全部').length, 3);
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
  assert.deepEqual(
    byScore.map((t) => t.id),
    ['autumn', 'anime', 'orbital']
  );

  const byYear = filterCatalogTitles(sampleTitles, {
    category: '全部',
    region: '全部',
    year: '全部',
    hdr: '全部',
    sortBy: 'year',
  });
  assert.equal(byYear[0].year, '2025');
  assert.equal(byYear[2].year, '2023');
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
  // Anime-only sub-site returns 0 exact matches for a drama title
  assert.equal(dmPlan.results.filter((r) => r.matchType === 'exact').length, 0);
  assert.equal(xgPlan.status, 'warn');

  // Fuzzy keyword search ("2025") returns multiple works across sub-sites
  const fuzzyPlans = buildConcurrentSitePlans('2025', null, sampleTitles, sampleSites);
  const woFuzzy = fuzzyPlans.find((p) => p.siteId === 'wo')!;
  assert.ok(woFuzzy.results.length >= 2);
});

test('formatTimecode formats under and over one hour accurately', () => {
  assert.equal(formatTimecode(0), '00:00');
  assert.equal(formatTimecode(90), '01:30');
  assert.equal(formatTimecode(3665), '01:01:05');
  assert.equal(formatTimecode(-12), '00:00');
});

test('seekPosition clamps cleanly within [0, duration]', () => {
  assert.equal(seekPosition(50, 15, 3600), 65);
  assert.equal(seekPosition(5, -20, 3600), 0);
  assert.equal(seekPosition(3595, 30, 3600), 3600);
});

test('computeProgressPct returns bounded percentage', () => {
  assert.equal(computeProgressPct(1800, 3600), 50);
  assert.equal(computeProgressPct(4000, 3600), 100);
  assert.equal(computeProgressPct(10, 0), 0);
});

test('skip intro and next episode triggers fire only in valid ranges', () => {
  assert.equal(shouldShowSkipIntro(2, 90), false);
  assert.equal(shouldShowSkipIntro(25, 90), true);
  assert.equal(shouldShowSkipIntro(95, 90), false);
  assert.equal(shouldShowSkipIntro(20, 0), false);

  assert.equal(shouldShowNextEpisode(3470, 3465, 8, 12), true);
  assert.equal(shouldShowNextEpisode(3470, 3465, 12, 12), false);
  assert.equal(shouldShowNextEpisode(3000, 3465, 8, 12), false);
});

test('runSiteLatencyBenchmark computes positive latencies and health states', () => {
  const res = runSiteLatencyBenchmark(sampleSites, 2);
  assert.equal(res.length, 4);
  assert.ok(res.every((s) => s.ms >= 4));
  assert.equal(res[1].st, 'ok');
});

test('computeStageScale fits inside viewport without clipping', () => {
  const fit = computeStageScale(1440, 820, 1920, 1080, false);
  assert.ok(fit > 0 && fit <= 1);
  assert.ok(1920 * fit <= 1440);
  assert.ok(1080 * fit <= 820);
});

test('buildChapterMarks includes intro and outro markers when present', () => {
  const marks = buildChapterMarks(sampleTitles[0]);
  assert.equal(marks[0].label, '正片开始');
  assert.equal(marks[marks.length - 1].label, '片尾字幕');
});

test('resolvePhonePlayerMode auto-rotates landscape videos and respects portrait videos and overrides', () => {
  assert.equal(resolvePhonePlayerMode('landscape', null), 'landscape-fullscreen');
  assert.equal(resolvePhonePlayerMode('landscape', 'portrait'), 'portrait-half');
  assert.equal(resolvePhonePlayerMode('portrait', null), 'portrait-fullscreen');
  assert.equal(resolvePhonePlayerMode('portrait', 'landscape'), 'landscape-fullscreen');
});

test('getBufferingDescriptor produces realistic staged telemetry for load, switch, and seek', () => {
  const init = getBufferingDescriptor('initial', '夸克网盘直连', '2160P HDR10', 24);
  assert.ok(init.connectingLabel.includes('夸克网盘直连'));
  assert.ok(init.bufferingLabel.includes('MB/s'));
  assert.ok(init.totalMs > init.connectMs);

  const ep = getBufferingDescriptor('episode', '夸克网盘直连', '2160P HDR10', 24, 9);
  assert.ok(ep.connectingLabel.includes('09'));

  const seek = getBufferingDescriptor('seek', '夸克网盘直连', '2160P HDR10', 24);
  assert.ok(seek.totalMs < init.totalMs);
});

test('buildSiteRoutesForTitle generates rich multi-route lines per site with valid latency and episodes', () => {
  const woRoutes = buildSiteRoutesForTitle(sampleTitles[0], sampleSites[0]);
  assert.ok(woRoutes.length >= 6);
  assert.equal(woRoutes[0].siteId, 'wo');
  assert.equal(woRoutes[0].recommended, true);
  assert.ok(woRoutes.every((r) => r.latencyMs >= 4 && r.episodeCount >= 1));

  const nasRoutes = buildSiteRoutesForTitle(sampleTitles[2], sampleSites[1]);
  assert.ok(nasRoutes.length >= 6);
  assert.equal(nasRoutes[0].siteId, 'nas');
  assert.ok(nasRoutes[0].latencyMs < woRoutes[0].latencyMs);
});

test('buildEpisodeRanges splits high episode counts cleanly in ascending and descending order', () => {
  const asc = buildEpisodeRanges(52, 20, false);
  assert.equal(asc.length, 3);
  assert.equal(asc[0].label, '01–20');
  assert.equal(asc[1].label, '21–40');
  assert.equal(asc[2].label, '41–52');
  assert.equal(asc[2].episodes.length, 12);

  const desc = buildEpisodeRanges(52, 20, true);
  assert.equal(desc.length, 3);
  assert.equal(desc[0].label, '52–33');
  assert.equal(desc[0].episodes[0], 52);
  assert.equal(desc[2].episodes[desc[2].episodes.length - 1], 1);
});

test('filterEpisodesByQuery locates episodes by digits or Chinese episode text', () => {
  const eps = Array.from({ length: 50 }, (_, i) => i + 1);
  assert.deepEqual(filterEpisodesByQuery(eps, '第14集'), [14]);
  assert.deepEqual(filterEpisodesByQuery(eps, '08'), [8]);
  assert.equal(filterEpisodesByQuery(eps, '').length, 50);
});

test('computeSplashCompletionState completes when assets ready after minDisplayMs and enforces 3000ms hard cap', () => {
  const early = computeSplashCompletionState(12, 12, 300, 900, 3000);
  assert.equal(early.shouldFinish, false);
  assert.equal(early.reason, 'loading');

  const ready = computeSplashCompletionState(12, 12, 950, 900, 3000);
  assert.equal(ready.shouldFinish, true);
  assert.equal(ready.reason, 'assets-ready');
  assert.equal(ready.progressPct, 100);

  const capped = computeSplashCompletionState(4, 12, 3000, 900, 3000);
  assert.equal(capped.shouldFinish, true);
  assert.equal(capped.reason, 'timeout-cap');
  assert.equal(capped.progressPct, 100);
});


