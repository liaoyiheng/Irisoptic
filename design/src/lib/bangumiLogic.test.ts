import assert from 'node:assert/strict';
import test from 'node:test';
import { BANGUMI_SUBJECTS } from '../data/bangumiCatalog';
import {
  BANGUMI_WEEKDAYS,
  bangumiToTitleItem,
  buildDayTimelineGroups,
  buildRatingDistribution,
  buildWeeklyCalendarColumns,
  convertBroadcastTime,
  filterBangumiSubjects,
  formatBangumiCount,
  getAnimeMovies,
  getCalendarByWeekday,
  getChineseAnime,
  getCurrentWeekDates,
  getRecommendedAnime,
  getSeasonalHotAnime,
  getSpotlightAnime,
  getTodayBangumiWeekday,
  getTopRankedAnime,
  getUpcomingAnime,
} from './bangumiLogic';

test('getCalendarByWeekday returns airing anime for every weekday 1..7 sorted by active watchers', () => {
  for (const w of BANGUMI_WEEKDAYS) {
    const items = getCalendarByWeekday(BANGUMI_SUBJECTS, w.id);
    assert.ok(items.length >= 2, `Expected >=2 airing anime on ${w.short}, got ${items.length}`);
    for (const item of items) {
      assert.equal(item.isAiring, true);
      assert.equal(item.airWeekday, w.id);
    }
    for (let i = 1; i < items.length; i++) {
      assert.ok(items[i - 1].collection.doing >= items[i].collection.doing);
    }
  }
});

test('convertBroadcastTime converts JST late-night schedule cleanly to CST and keeps JST unchanged', () => {
  const cstMidnight = convertBroadcastTime(3, '24:00', 'CST');
  assert.equal(cstMidnight.weekday, 3);
  assert.equal(cstMidnight.time, '23:00');

  const cstEvening = convertBroadcastTime(6, '23:30', 'CST');
  assert.equal(cstEvening.weekday, 6);
  assert.equal(cstEvening.time, '22:30');

  const jstMidnight = convertBroadcastTime(3, '24:00', 'JST');
  assert.equal(jstMidnight.weekday, 3);
  assert.equal(jstMidnight.time, '24:00');
});

test('getCurrentWeekDates returns 7 consecutive days with kanji and exactly one today flag', () => {
  const days = getCurrentWeekDates(new Date('2026-12-02T12:00:00Z')); // Wednesday
  assert.equal(days.length, 7);
  assert.equal(days[0].id, 1);
  assert.equal(days[0].kanji, '月');
  assert.equal(days[6].id, 7);
  assert.equal(days[6].kanji, '日');
  const todaySlots = days.filter((d) => d.isToday);
  assert.equal(todaySlots.length, 1);
  assert.equal(todaySlots[0].id, 3);
  assert.equal(todaySlots[0].dateLabel, '12/02');
});

test('buildDayTimelineGroups and buildWeeklyCalendarColumns group chronologically', () => {
  const columns = buildWeeklyCalendarColumns(BANGUMI_SUBJECTS, 'CST', {
    referenceDate: new Date('2026-12-02T12:00:00Z'),
  });
  assert.equal(columns.length, 7);
  for (const col of columns) {
    assert.ok(col.entries.length >= 2, `Expected >=2 shows on ${col.day.short}`);
    for (let i = 1; i < col.entries.length; i++) {
      assert.ok(col.entries[i - 1].minutesOfDay <= col.entries[i].minutesOfDay);
    }
  }

  const satGroups = buildDayTimelineGroups(BANGUMI_SUBJECTS, 6, 'CST', { todayWeekday: 6 });
  assert.ok(satGroups.length >= 2);
  assert.ok(satGroups[0].minutesOfDay < satGroups[1].minutesOfDay);
  assert.ok(satGroups[0].entries[0].latestEpisode);
  assert.ok(satGroups[0].entries[0].statusText.includes('今日'));
});

test('aggregation selectors return complete, properly sorted shelves for the Bangumi hub', () => {
  const spotlight = getSpotlightAnime(BANGUMI_SUBJECTS, 5);
  assert.equal(spotlight.length, 5);
  assert.ok(spotlight.every((s) => s.isAiring && !s.isUpcoming));

  const seasonalHot = getSeasonalHotAnime(BANGUMI_SUBJECTS, 6);
  assert.equal(seasonalHot.length, 6);
  assert.ok(seasonalHot.every((s) => s.isAiring && !s.isUpcoming));

  const recommended = getRecommendedAnime(BANGUMI_SUBJECTS, 6);
  assert.equal(recommended.length, 6);
  assert.ok(recommended.every((s) => !s.isUpcoming && s.rating.score >= 8.4));
  for (let i = 1; i < recommended.length; i++) {
    assert.ok(recommended[i - 1].rating.score >= recommended[i].rating.score);
  }

  const movies = getAnimeMovies(BANGUMI_SUBJECTS, 4);
  assert.equal(movies.length, 4);
  assert.ok(movies.every((m) => m.platform === '剧场版'));

  const donghua = getChineseAnime(BANGUMI_SUBJECTS, 6);
  assert.equal(donghua.length, 6);
  assert.ok(donghua.every((d) => d.origin === '中国' || d.tags.some((t) => t.name === '国创')));

  const topRanked = getTopRankedAnime(BANGUMI_SUBJECTS, 9);
  assert.equal(topRanked.length, 9);
  for (let i = 1; i < topRanked.length; i++) {
    assert.ok(topRanked[i - 1].rating.rank <= topRanked[i].rating.rank);
  }

  const upcoming = getUpcomingAnime(BANGUMI_SUBJECTS, 4);
  assert.equal(upcoming.length, 4);
  assert.ok(upcoming.every((u) => u.isUpcoming === true));
  for (let i = 1; i < upcoming.length; i++) {
    assert.ok(upcoming[i - 1].collection.wish >= upcoming[i].collection.wish);
  }
});

test('filterBangumiSubjects filters by platform, 国创, 即将开播, season, tag, and rank leaderboard mode', () => {
  const movies = filterBangumiSubjects(BANGUMI_SUBJECTS, {
    mode: '剧场版',
    season: '全部',
    tag: '全部',
    sort: 'heat',
  });
  assert.ok(movies.length >= 4);
  assert.ok(movies.every((m) => m.platform === '剧场版'));

  const donghua = filterBangumiSubjects(BANGUMI_SUBJECTS, {
    mode: '国创',
    season: '全部',
    tag: '全部',
    sort: 'heat',
  });
  assert.ok(donghua.length >= 6);

  const upcoming = filterBangumiSubjects(BANGUMI_SUBJECTS, {
    mode: '全部动画',
    season: '即将开播',
    tag: '全部',
    sort: 'heat',
  });
  assert.equal(upcoming.length, 4);
  assert.ok(upcoming.every((s) => s.isUpcoming === true));

  const springSciFi = filterBangumiSubjects(BANGUMI_SUBJECTS, {
    mode: '全部动画',
    season: '2026年4月',
    tag: '科幻',
    sort: 'score',
  });
  assert.ok(springSciFi.length >= 2);
  assert.ok(springSciFi.every((s) => s.seasonLabel === '2026年4月'));
  assert.ok(springSciFi[0].rating.score >= springSciFi[1].rating.score);

  const ranked = filterBangumiSubjects(BANGUMI_SUBJECTS, {
    mode: '高分榜',
    season: '全部',
    tag: '全部',
    sort: 'heat',
  });
  assert.ok(ranked.every((s) => !s.isUpcoming));
  for (let i = 1; i < ranked.length; i++) {
    assert.ok(ranked[i - 1].rating.rank <= ranked[i].rating.rank);
  }
});

test('buildRatingDistribution returns 10..1 histogram bars with normalized percentages', () => {
  const sample = BANGUMI_SUBJECTS[0];
  const bars = buildRatingDistribution(sample.rating);
  assert.equal(bars.length, 10);
  assert.equal(bars[0].score, 10);
  assert.equal(bars[9].score, 1);
  assert.ok(bars.some((b) => b.pctOfMax === 100));
  assert.ok(bars.every((b) => b.pctOfMax >= 0 && b.pctOfMax <= 100));
});

test('formatBangumiCount and getTodayBangumiWeekday and bangumiToTitleItem bridge cleanly', () => {
  assert.equal(formatBangumiCount(14820), '1.5万');
  assert.equal(formatBangumiCount(840), '840');
  assert.equal(getTodayBangumiWeekday(new Date('2026-12-06T12:00:00Z')), 7);
  assert.equal(getTodayBangumiWeekday(new Date('2026-12-07T12:00:00Z')), 1);

  const bridged = bangumiToTitleItem(BANGUMI_SUBJECTS[0]);
  assert.equal(bridged.id, `bgm-${BANGUMI_SUBJECTS[0].id}`);
  assert.equal(bridged.t, BANGUMI_SUBJECTS[0].name_cn);
  assert.equal(bridged.originalTitle, BANGUMI_SUBJECTS[0].name);
  assert.equal(bridged.type, '动漫');
});

import {
  resolveBangumiCharacterProfile,
  resolveBangumiPersonProfile,
} from './bangumiLogic';

test('resolveBangumiPersonProfile resolves CV voiced characters and staff subjects', () => {
  const kana = resolveBangumiPersonProfile('花泽香菜', BANGUMI_SUBJECTS);
  assert.equal(kana.name, '花泽香菜');
  assert.ok(kana.career.includes('声优'));
  assert.ok(kana.voicedCharacters.length >= 4);
  const uniqueCharNames = new Set(kana.voicedCharacters.map((v) => v.character.name_cn));
  assert.ok(uniqueCharNames.size >= 3, 'CV should voice distinct characters across series');
  assert.ok(kana.infobox.length >= 4);

  const director = resolveBangumiPersonProfile('斋藤圭一郎', BANGUMI_SUBJECTS);
  assert.equal(director.name, '斋藤圭一郎');
  assert.ok(director.relatedSubjects.length >= 2);
  assert.ok(director.relatedSubjects.some((r) => r.relation.includes('导演')));
});

test('resolveBangumiCharacterProfile resolves CVs and appearing anime subjects', () => {
  const firstSubject = BANGUMI_SUBJECTS[0];
  const firstChar = firstSubject.characters[0];
  const profile = resolveBangumiCharacterProfile(firstChar, firstSubject, BANGUMI_SUBJECTS);
  assert.equal(profile.id, firstChar.id);
  assert.equal(profile.name_cn, firstChar.name_cn);
  assert.ok(profile.voiceActors.length >= 1);
  assert.equal(profile.voiceActors[0].name, firstChar.cvName);
  assert.ok(profile.appearances.some((a) => a.subject.id === firstSubject.id));
  assert.ok(
    profile.appearances.length <= 4,
    'Character should only appear in its own franchise, not every catalog entry'
  );
});


