import test from 'node:test';
import assert from 'node:assert/strict';
import { TITLES } from '../data/catalog';
import { BANGUMI_SUBJECTS } from '../data/bangumiCatalog';
import { FEATURED_LIVE_STREAMS } from '../data/liveStreamCatalog';
import {
  buildCrossChannelHeroSlides,
  formatViewerCount,
  resolveUnifiedWatchlist,
  selectAnimeHighlights,
  selectDramaHighlights,
  selectFeaturedLiveStreams,
  shouldUseFullBleedHomeHero,
} from './homeLogic';

test('shouldUseFullBleedHomeHero enforces Dark=FullBleed and Light=RoundedCard across platforms', () => {
  assert.equal(shouldUseFullBleedHomeHero('dark', 'tmdb', 'ok'), true);
  assert.equal(shouldUseFullBleedHomeHero('light', 'tmdb', 'ok'), false);
  assert.equal(shouldUseFullBleedHomeHero('dark', 'off', 'ok'), false);
  assert.equal(shouldUseFullBleedHomeHero('dark', 'tmdb', 'missing'), false);
});

test('buildCrossChannelHeroSlides mixes TMDB movies/series and Bangumi seasonal anime without duplicates', () => {
  const slides = buildCrossChannelHeroSlides(TITLES, BANGUMI_SUBJECTS, 5);
  assert.equal(slides.length, 5);

  const tmdbSlides = slides.filter((s) => s.kind === 'tmdb');
  const bgmSlides = slides.filter((s) => s.kind === 'bangumi');
  assert.ok(tmdbSlides.length >= 2, 'should contain at least 2 TMDB slides');
  assert.ok(bgmSlides.length >= 2, 'should contain at least 2 Bangumi slides');

  // Verify interleaving starts with TMDB then Bangumi
  assert.equal(slides[0].kind, 'tmdb');
  assert.equal(slides[1].kind, 'bangumi');

  // Verify unique IDs and valid detail references
  const uniqueIds = new Set(slides.map((s) => s.id));
  assert.equal(uniqueIds.size, 5);
  for (const s of tmdbSlides) {
    assert.ok(s.tmdbTitle, 'tmdb slide must attach tmdbTitle');
  }
  for (const s of bgmSlides) {
    assert.ok(s.bangumiSubject, 'bangumi slide must attach bangumiSubject');
    assert.ok(s.favoriteId.startsWith('bgm-'));
  }
});

test('resolveUnifiedWatchlist resolves both TMDB titles and Bangumi subjects seamlessly', () => {
  const firstTitle = TITLES[0];
  const firstBgm = BANGUMI_SUBJECTS[0];
  const favs = new Set([firstTitle.id, `bgm-${firstBgm.id}`, 'nonexistent-id']);

  const entries = resolveUnifiedWatchlist(favs, TITLES, BANGUMI_SUBJECTS, 8);
  assert.equal(entries.length, 2);
  assert.equal(entries[0].kind, 'tmdb');
  assert.equal(entries[0].tmdbTitle?.id, firstTitle.id);
  assert.equal(entries[1].kind, 'bangumi');
  assert.equal(entries[1].bangumiSubject?.id, firstBgm.id);

  // Empty favorites returns empty array
  assert.deepEqual(resolveUnifiedWatchlist(new Set(), TITLES, BANGUMI_SUBJECTS), []);
});

test('selectDramaHighlights excludes anime and returns unique TMDB highlights', () => {
  const highlights = selectDramaHighlights(TITLES, 6);
  assert.equal(highlights.length, 6);
  assert.equal(
    highlights.every((item) => item.type !== '动漫'),
    true
  );
  assert.equal(new Set(highlights.map((i) => i.id)).size, 6);
});

test('selectAnimeHighlights prioritizes airing seasonal Bangumi subjects with diverse covers', () => {
  const highlights = selectAnimeHighlights(BANGUMI_SUBJECTS, 6);
  assert.equal(highlights.length, 6);
  assert.equal(highlights[0].isAiring, true);
  assert.equal(new Set(highlights.map((s) => s.id)).size, 6);
  assert.equal(new Set(highlights.map((s) => s.cover)).size, 6);
});

test('selectFeaturedLiveStreams caps Home display and sorts by live viewer count', () => {
  const featured = selectFeaturedLiveStreams(FEATURED_LIVE_STREAMS, 4);
  assert.equal(featured.length, 4);
  assert.ok(featured[0].viewerCount >= featured[1].viewerCount);
  assert.ok(featured[1].viewerCount >= featured[2].viewerCount);
  assert.ok(featured.every((r) => r.isLive));
});

test('formatViewerCount formats Chinese wan and K counts cleanly', () => {
  assert.equal(formatViewerCount(215000), '21.5万');
  assert.equal(formatViewerCount(128400), '12.8万');
  assert.equal(formatViewerCount(8400), '8.4K');
  assert.equal(formatViewerCount(960), '960');
  assert.equal(formatViewerCount(0), '0');
});
