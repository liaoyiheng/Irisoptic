import type { TitleItem } from './tvboxLogic';

export type BangumiWeekday = 1 | 2 | 3 | 4 | 5 | 6 | 7;
export type BangumiPlatform = 'TV' | '剧场版' | 'WEB' | 'OVA';
export type BangumiHubMode = '全部动画' | 'TV' | '剧场版' | 'WEB' | 'OVA' | '国创' | '高分榜';
export type BangumiHubViewTab = 'timeline' | 'calendar' | 'index';
export type BangumiSortKey = 'heat' | 'rank' | 'score' | 'newest';
export type BangumiTimeZone = 'CST' | 'JST';

export interface BangumiRatingCount {
  '1': number;
  '2': number;
  '3': number;
  '4': number;
  '5': number;
  '6': number;
  '7': number;
  '8': number;
  '9': number;
  '10': number;
}

export interface BangumiRating {
  score: number;
  rank: number;
  total: number;
  count: BangumiRatingCount;
}

export interface BangumiCollectionStats {
  wish: number;
  collect: number;
  doing: number;
  on_hold: number;
  dropped: number;
}

export interface BangumiTag {
  name: string;
  count: number;
}

export interface BangumiEpisode {
  id: number;
  type: 0 | 1; // 0 = 本篇, 1 = SP 特别篇
  sort: number;
  ep: number;
  name: string;
  name_cn: string;
  airdate: string;
  duration: string;
  comment: number;
  aired: boolean;
}

export interface BangumiCharacter {
  id: number;
  name: string;
  name_cn: string;
  relation: '主角' | '配角' | '客串';
  avatar: string;
  cvName: string;
  cvOriginal: string;
  cvAvatar: string;
}

export interface BangumiPerson {
  id: number;
  name: string;
  relation: string;
  avatar: string;
}

export interface BangumiRelation {
  id: number;
  subjectId?: number;
  relation: '前传' | '续集' | '番外篇' | '剧场版' | '原作' | '原声集' | '衍生';
  name_cn: string;
  name: string;
  platform: string;
  year: string;
  cover: string;
  isAnime: boolean;
}

export interface BangumiInfoboxItem {
  key: string;
  value: string;
}

export interface BangumiSubject {
  id: number;
  name: string;
  name_cn: string;
  summary: string;
  date: string; // YYYY-MM-DD
  year: string;
  seasonLabel: string; // e.g. '2026年4月', '2026年7月', '2026年1月', '2025年10月', '2024年', '经典'
  platform: BangumiPlatform;
  /** Origin country tag (maps to Bangumi meta_tags '日本' / '中国'). Defaults to '日本'. */
  origin?: '日本' | '中国';
  airWeekday?: BangumiWeekday;
  /** Japanese broadcast time string, e.g. '22:00', '23:30', '24:00', '24:30' (JST). */
  airTimeJst?: string;
  isAiring: boolean;
  /** True when air_date is in a future season (maps to POST /v0/search/subjects air_date > today). */
  isUpcoming?: boolean;
  airedEpisodes: number;
  totalEpisodes: number;
  studio: string;
  director: string;
  seriesComposition: string;
  cover: string; // ART_URL key
  ambientHue: string;
  rating: BangumiRating;
  collection: BangumiCollectionStats;
  tags: BangumiTag[];
  infobox: BangumiInfoboxItem[];
  episodes: BangumiEpisode[];
  characters: BangumiCharacter[];
  persons: BangumiPerson[];
  relations: BangumiRelation[];
}

export interface BangumiWeekdayMeta {
  id: BangumiWeekday;
  short: string;
  label: string;
  kanji: string;
}

export interface BangumiWeekDaySlot extends BangumiWeekdayMeta {
  dateLabel: string; // MM/DD
  isToday: boolean;
}

export interface ConvertedBroadcastSlot {
  weekday: BangumiWeekday;
  time: string;
  minutesOfDay: number;
}

export interface TimelineEntry {
  subject: BangumiSubject;
  displayTime: string;
  minutesOfDay: number;
  latestEpisode?: BangumiEpisode;
  nextEpisode?: BangumiEpisode;
  statusText: string;
  isToday: boolean;
}

export interface TimelineTimeSlotGroup {
  time: string;
  minutesOfDay: number;
  entries: TimelineEntry[];
}

export interface WeeklyCalendarColumn {
  day: BangumiWeekDaySlot;
  entries: TimelineEntry[];
  trackedCount: number;
}

export const BANGUMI_WEEKDAYS: BangumiWeekdayMeta[] = [
  { id: 1, short: '周一', label: '星期一', kanji: '月' },
  { id: 2, short: '周二', label: '星期二', kanji: '火' },
  { id: 3, short: '周三', label: '星期三', kanji: '水' },
  { id: 4, short: '周四', label: '星期四', kanji: '木' },
  { id: 5, short: '周五', label: '星期五', kanji: '金' },
  { id: 6, short: '周六', label: '星期六', kanji: '土' },
  { id: 7, short: '周日', label: '星期日', kanji: '日' },
];

export interface BangumiFilterCriteria {
  mode: BangumiHubMode;
  season: string;
  tag: string;
  sort: BangumiSortKey;
}

export interface RatingHistogramBar {
  score: number;
  count: number;
  pctOfMax: number;
  pctOfTotal: number;
}

/** Convert JS Date.getDay() (0=Sun..6=Sat) into Bangumi weekday (1=Mon..7=Sun). */
export function getTodayBangumiWeekday(date: Date = new Date()): BangumiWeekday {
  const day = date.getDay();
  return (day === 0 ? 7 : day) as BangumiWeekday;
}

/** Return weekday short text ('周一'..'周日'). */
export function getWeekdayShort(weekday?: BangumiWeekday): string {
  if (!weekday) return '';
  return BANGUMI_WEEKDAYS.find((w) => w.id === weekday)?.short ?? '';
}

/** Extract JST broadcast time ('HH:MM') from subject.airTimeJst or infobox '放送星期'. */
export function resolveSubjectAirTimeJst(subject: BangumiSubject): string {
  if (subject.airTimeJst) return subject.airTimeJst;
  const info = subject.infobox.find((i) => i.key === '放送星期')?.value ?? '';
  const match = info.match(/(\d{1,2}:\d{2})/);
  return match ? match[1].padStart(5, '0') : '23:00';
}

/**
 * Convert Japanese late-night broadcast notation (e.g. '24:00', '24:30', '25:00' JST)
 * into CST (Beijing time, -1h) or keep JST, preserving anime broadcast-day semantics.
 */
export function convertBroadcastTime(
  weekday: BangumiWeekday,
  airTimeJst: string,
  tz: BangumiTimeZone
): ConvertedBroadcastSlot {
  const [hRaw, mRaw] = airTimeJst.split(':').map((n) => Number.parseInt(n, 10));
  const jstHour = Number.isFinite(hRaw) ? hRaw : 23;
  const minute = Number.isFinite(mRaw) ? mRaw : 0;

  let hour = tz === 'CST' ? jstHour - 1 : jstHour;
  let shiftedWeekday = weekday;
  if (hour < 0) {
    hour += 24;
    shiftedWeekday = (weekday === 1 ? 7 : weekday - 1) as BangumiWeekday;
  }

  const time = `${String(hour).padStart(2, '0')}:${String(minute).padStart(2, '0')}`;
  return {
    weekday: shiftedWeekday,
    time,
    minutesOfDay: hour * 60 + minute,
  };
}

/** Build Mon..Sun week strip slots with MM/DD date labels anchored to referenceDate. */
export function getCurrentWeekDates(referenceDate: Date = new Date()): BangumiWeekDaySlot[] {
  const todayId = getTodayBangumiWeekday(referenceDate);
  const monday = new Date(referenceDate);
  monday.setHours(12, 0, 0, 0);
  monday.setDate(referenceDate.getDate() - (todayId - 1));

  return BANGUMI_WEEKDAYS.map((meta, idx) => {
    const d = new Date(monday);
    d.setDate(monday.getDate() + idx);
    const mm = String(d.getMonth() + 1).padStart(2, '0');
    const dd = String(d.getDate()).padStart(2, '0');
    return {
      ...meta,
      dateLabel: `${mm}/${dd}`,
      isToday: meta.id === todayId,
    };
  });
}

/** Compute human-readable countdown / update status relative to today's weekday. */
export function buildBroadcastStatusText(
  subject: BangumiSubject,
  slotWeekday: BangumiWeekday,
  displayTime: string,
  todayWeekday: BangumiWeekday
): string {
  const diff = (slotWeekday - todayWeekday + 7) % 7;
  const nextEp = Math.min(subject.totalEpisodes, subject.airedEpisodes + 1);
  if (diff === 0) {
    return `今日 ${displayTime} 更新 · 第 ${subject.airedEpisodes} 话已播`;
  }
  if (diff === 1) {
    return `明日 ${displayTime} 更新第 ${nextEp} 话`;
  }
  return `${diff} 天后更新第 ${nextEp} 话`;
}

/** Return airing Bangumi subjects for a given weekday, ordered by active watchers then score. */
export function getCalendarByWeekday(
  subjects: BangumiSubject[],
  weekday: BangumiWeekday
): BangumiSubject[] {
  return subjects
    .filter((s) => s.isAiring && s.airWeekday === weekday)
    .sort((a, b) => {
      if (b.collection.doing !== a.collection.doing) {
        return b.collection.doing - a.collection.doing;
      }
      return b.rating.score - a.rating.score;
    });
}

/** Build chronologically grouped timeline slots for a single weekday. */
export function buildDayTimelineGroups(
  subjects: BangumiSubject[],
  weekday: BangumiWeekday,
  tz: BangumiTimeZone,
  options?: {
    trackedIds?: Set<string>;
    onlyTracked?: boolean;
    todayWeekday?: BangumiWeekday;
  }
): TimelineTimeSlotGroup[] {
  const todayWeekday = options?.todayWeekday ?? getTodayBangumiWeekday();
  const entries: TimelineEntry[] = [];

  for (const subject of subjects) {
    if (!subject.isAiring || !subject.airWeekday) continue;
    if (options?.onlyTracked && options.trackedIds && !options.trackedIds.has(`bgm-${subject.id}`)) {
      continue;
    }
    const slot = convertBroadcastTime(subject.airWeekday, resolveSubjectAirTimeJst(subject), tz);
    if (slot.weekday !== weekday) continue;

    const mainEps = subject.episodes.filter((ep) => ep.type === 0);
    const latestEpisode =
      mainEps.find((ep) => ep.ep === subject.airedEpisodes) ?? mainEps[mainEps.length - 1];
    const nextEpisode = mainEps.find((ep) => ep.ep === subject.airedEpisodes + 1);

    entries.push({
      subject,
      displayTime: slot.time,
      minutesOfDay: slot.minutesOfDay,
      latestEpisode,
      nextEpisode,
      statusText: buildBroadcastStatusText(subject, slot.weekday, slot.time, todayWeekday),
      isToday: slot.weekday === todayWeekday,
    });
  }

  entries.sort(
    (a, b) =>
      a.minutesOfDay - b.minutesOfDay ||
      b.subject.collection.doing - a.subject.collection.doing ||
      b.subject.rating.score - a.subject.rating.score
  );

  const grouped = new Map<string, TimelineTimeSlotGroup>();
  for (const entry of entries) {
    const existing = grouped.get(entry.displayTime);
    if (existing) {
      existing.entries.push(entry);
    } else {
      grouped.set(entry.displayTime, {
        time: entry.displayTime,
        minutesOfDay: entry.minutesOfDay,
        entries: [entry],
      });
    }
  }

  return Array.from(grouped.values()).sort((a, b) => a.minutesOfDay - b.minutesOfDay);
}

/** Build 7-column Mon..Sun weekly broadcast matrix sorted chronologically within each day. */
export function buildWeeklyCalendarColumns(
  subjects: BangumiSubject[],
  tz: BangumiTimeZone,
  options?: {
    trackedIds?: Set<string>;
    onlyTracked?: boolean;
    referenceDate?: Date;
  }
): WeeklyCalendarColumn[] {
  const weekDays = getCurrentWeekDates(options?.referenceDate);
  const todayWeekday = weekDays.find((d) => d.isToday)?.id ?? getTodayBangumiWeekday();

  return weekDays.map((day) => {
    const groups = buildDayTimelineGroups(subjects, day.id, tz, {
      trackedIds: options?.trackedIds,
      onlyTracked: options?.onlyTracked,
      todayWeekday,
    });
    const entries = groups.flatMap((g) => g.entries);
    const trackedCount = options?.trackedIds
      ? entries.filter((e) => options.trackedIds!.has(`bgm-${e.subject.id}`)).length
      : 0;
    return {
      day,
      entries,
      trackedCount,
    };
  });
}

/** Helper: detect whether a Bangumi subject belongs to Chinese Donghua (meta_tags: ['中国'] / '国创'). */
export function isChineseAnimeSubject(subject: BangumiSubject): boolean {
  return (
    subject.origin === '中国' ||
    subject.tags.some((t) => t.name === '国创' || t.name === '中国')
  );
}

/** Helper: community heat score mirroring Bangumi's sort='heat'. */
export function computeBangumiHeat(subject: BangumiSubject): number {
  return subject.collection.doing * 2 + subject.collection.collect + subject.collection.wish;
}

/** 1. Seasonal Spotlight Top N (auto-picked from airing calendar by score × log10(doing)). */
export function getSpotlightAnime(subjects: BangumiSubject[], limit = 5): BangumiSubject[] {
  return subjects
    .filter((s) => s.isAiring && !s.isUpcoming)
    .sort((a, b) => {
      const scoreA = a.rating.score * Math.log10(Math.max(10, a.collection.doing));
      const scoreB = b.rating.score * Math.log10(Math.max(10, b.collection.doing));
      return scoreB - scoreA || a.rating.rank - b.rating.rank;
    })
    .slice(0, limit);
}

/** 2. Current Season Hot Anime (POST /v0/search/subjects air_date=current season, sort='heat'). */
export function getSeasonalHotAnime(subjects: BangumiSubject[], limit = 8): BangumiSubject[] {
  return subjects
    .filter((s) => s.isAiring && !s.isUpcoming)
    .sort((a, b) => computeBangumiHeat(b) - computeBangumiHeat(a) || a.rating.rank - b.rating.rank)
    .slice(0, limit);
}

/** 3. High-Reputation Recommendations (rating >= 8.4, rating_count >= 5000, non-upcoming, sort='score'). */
export function getRecommendedAnime(subjects: BangumiSubject[], limit = 6): BangumiSubject[] {
  return subjects
    .filter((s) => !s.isUpcoming && s.rating.score >= 8.4 && s.rating.total >= 5000)
    .sort((a, b) => b.rating.score - a.rating.score || b.rating.total - a.rating.total)
    .slice(0, limit);
}

/** 4. Hot Anime Movies (meta_tags: ['剧场版'], sort='heat'). */
export function getAnimeMovies(subjects: BangumiSubject[], limit = 4): BangumiSubject[] {
  return subjects
    .filter((s) => s.platform === '剧场版')
    .sort((a, b) => computeBangumiHeat(b) - computeBangumiHeat(a) || b.rating.score - a.rating.score)
    .slice(0, limit);
}

/** 5. Chinese Donghua Spotlight (meta_tags: ['中国'], sort='heat'). */
export function getChineseAnime(subjects: BangumiSubject[], limit = 6): BangumiSubject[] {
  return subjects
    .filter((s) => isChineseAnimeSubject(s) && !s.isUpcoming)
    .sort((a, b) => computeBangumiHeat(b) - computeBangumiHeat(a) || b.rating.score - a.rating.score)
    .slice(0, limit);
}

/** 6. Bangumi Top Rank Hall of Fame (rank >= 1, sort='rank'). */
export function getTopRankedAnime(subjects: BangumiSubject[], limit = 9): BangumiSubject[] {
  return subjects
    .filter((s) => !s.isUpcoming && s.rating.rank > 0)
    .sort((a, b) => a.rating.rank - b.rating.rank || b.rating.score - a.rating.score)
    .slice(0, limit);
}

/** 7. Next Season / Upcoming Preview (air_date > today, sort='heat' / wish count). */
export function getUpcomingAnime(subjects: BangumiSubject[], limit = 4): BangumiSubject[] {
  return subjects
    .filter((s) => Boolean(s.isUpcoming))
    .sort((a, b) => b.collection.wish - a.collection.wish || a.date.localeCompare(b.date))
    .slice(0, limit);
}

/** Filter and sort Bangumi anime index subjects (mirrors POST /v0/search/subjects & GET /v0/subjects). */
export function filterBangumiSubjects(
  subjects: BangumiSubject[],
  criteria: BangumiFilterCriteria
): BangumiSubject[] {
  const { mode, season, tag, sort } = criteria;

  const filtered = subjects.filter((s) => {
    if (mode === '国创') {
      if (!isChineseAnimeSubject(s)) return false;
    } else if (mode !== '全部动画' && mode !== '高分榜' && s.platform !== mode) {
      return false;
    }
    if (mode === '高分榜' && s.isUpcoming) {
      return false;
    }
    if (season && season !== '全部') {
      if (season === '即将开播') {
        if (!s.isUpcoming) return false;
      } else if (season === '2025年') {
        if (s.year !== '2025') return false;
      } else if (season === '2024年') {
        if (s.year !== '2024') return false;
      } else if (season === '经典') {
        if (Number(s.year) > 2023) return false;
      } else if (s.seasonLabel !== season) {
        return false;
      }
    }
    if (tag && tag !== '全部') {
      const hasTag =
        (tag === '国创' && isChineseAnimeSubject(s)) ||
        s.tags.some((t) => t.name === tag || t.name.includes(tag)) ||
        s.studio.includes(tag);
      if (!hasTag) return false;
    }
    return true;
  });

  const effectiveSort: BangumiSortKey = mode === '高分榜' && sort === 'heat' ? 'rank' : sort;

  return [...filtered].sort((a, b) => {
    if (effectiveSort === 'rank') {
      const rankA = a.rating.rank > 0 ? a.rating.rank : 999999;
      const rankB = b.rating.rank > 0 ? b.rating.rank : 999999;
      return rankA - rankB;
    }
    if (effectiveSort === 'score') {
      return b.rating.score - a.rating.score || a.rating.rank - b.rating.rank;
    }
    if (effectiveSort === 'newest') {
      return b.date.localeCompare(a.date) || b.rating.score - a.rating.score;
    }
    const heatA = computeBangumiHeat(a);
    const heatB = computeBangumiHeat(b);
    return heatB - heatA || a.rating.rank - b.rating.rank;
  });
}

/** Build ordered 10..1 rating histogram bars from Bangumi rating.count. */
export function buildRatingDistribution(rating: BangumiRating): RatingHistogramBar[] {
  const scores = [10, 9, 8, 7, 6, 5, 4, 3, 2, 1] as const;
  const counts = scores.map((sc) => rating.count[String(sc) as keyof BangumiRatingCount] ?? 0);
  const maxCount = Math.max(1, ...counts);
  const sum = Math.max(1, rating.total || counts.reduce((acc, v) => acc + v, 0));

  return scores.map((sc, idx) => ({
    score: sc,
    count: counts[idx],
    pctOfMax: Math.round((counts[idx] / maxCount) * 100),
    pctOfTotal: Number(((counts[idx] / sum) * 100).toFixed(1)),
  }));
}

/** Format large community numbers cleanly in Chinese (e.g. 14820 -> '1.5万'). */
export function formatBangumiCount(value: number): string {
  if (value >= 10000) {
    return `${(value / 10000).toFixed(1)}万`;
  }
  return value.toLocaleString('zh-CN');
}

/** Bridge a BangumiSubject into a TitleItem so MultiSiteSearchPage and AvantGardePlayer work seamlessly. */
export function bangumiToTitleItem(subject: BangumiSubject): TitleItem {
  const topGenres = subject.tags
    .slice(0, 2)
    .map((t) => t.name)
    .join(' · ');

  const durationSec = subject.platform === '剧场版' ? 6840 : 1440;

  return {
    id: `bgm-${subject.id}`,
    t: subject.name_cn,
    originalTitle: subject.name,
    py: subject.name_cn,
    type: '动漫',
    mediaType: subject.platform === '剧场版' ? 'movie' : 'tv',
    year: subject.year,
    region: '日本',
    score: subject.rating.score.toFixed(1),
    voteCount: subject.rating.total,
    q: '4K',
    hdr: 'HDR10',
    eps: subject.totalEpisodes,
    ep: Math.max(1, subject.airedEpisodes),
    durationSec,
    introEndSec: subject.platform === '剧场版' ? 0 : 90,
    outroStartSec: subject.platform === '剧场版' ? durationSec - 240 : durationSec - 90,
    runtimeMinutes: subject.platform === '剧场版' ? 114 : 24,
    site: '玩偶 4K',
    genre: topGenres || '动画',
    desc: subject.summary,
    status: subject.isAiring
      ? `连载中 · 更新至第 ${subject.airedEpisodes} 话`
      : `已完结 · 共 ${subject.totalEpisodes} 话`,
    releaseDate: subject.date,
    studios: [subject.studio],
    directors: [subject.director],
    writers: [subject.seriesComposition],
    po: subject.cover,
    w: subject.cover,
    bd: subject.cover,
    ambientHue: subject.ambientHue,
  };
}

/* ==========================================================================
   Bangumi API v0 Person & Character Detail Resolvers
   - GET /v0/persons/{person_id} + /characters + /subjects
   - GET /v0/characters/{character_id} + /persons + /subjects
   ========================================================================== */

export interface BangumiPersonVoicedRole {
  character: BangumiCharacter;
  subject: BangumiSubject;
}

export interface BangumiPersonSubjectCredit {
  subject: BangumiSubject;
  relation: string;
}

/** Mirrors Bangumi v0 GET /v0/persons/{person_id} + /characters + /subjects */
export interface BangumiPersonProfile {
  id: number;
  name: string;
  nativeName: string;
  career: string[];
  summary: string;
  avatar: string;
  infobox: BangumiInfoboxItem[];
  voicedCharacters: BangumiPersonVoicedRole[];
  relatedSubjects: BangumiPersonSubjectCredit[];
}

export interface BangumiCharacterVoiceActor {
  name: string;
  nativeName: string;
  avatar: string;
  subject: BangumiSubject;
}

export interface BangumiCharacterAppearance {
  subject: BangumiSubject;
  relation: BangumiCharacter['relation'];
}

/** Mirrors Bangumi v0 GET /v0/characters/{character_id} + /persons + /subjects */
export interface BangumiCharacterProfile {
  id: number;
  name: string;
  name_cn: string;
  relation: BangumiCharacter['relation'];
  summary: string;
  avatar: string;
  infobox: BangumiInfoboxItem[];
  voiceActors: BangumiCharacterVoiceActor[];
  appearances: BangumiCharacterAppearance[];
}

const KNOWN_BANGUMI_PERSON_META: Record<
  string,
  {
    id: number;
    nativeName: string;
    career: string[];
    summary: string;
    avatar: string;
    infobox: BangumiInfoboxItem[];
  }
> = {
  花泽香菜: {
    id: 4765,
    nativeName: '花澤 香菜',
    career: ['声优', '歌手', '演员'],
    avatar: 'p_glacier',
    summary:
      '日本知名女性声优、歌手、演员，隶属大泽事务所。声线清澈通透且极具治愈辨识度，横跨温柔少女、元气主角到冷峻反派等多种类型，长期稳居 Bangumi 声优收藏榜前列。',
    infobox: [
      { key: '简体中文名', value: '花泽香菜' },
      { key: '日文名', value: '花澤 香菜' },
      { key: '性别', value: '女' },
      { key: '生日', value: '1989年2月25日' },
      { key: '出生地', value: '日本东京都' },
      { key: '所属事务所', value: '大泽事务所' },
    ],
  },
  内山昂辉: {
    id: 5768,
    nativeName: '内山 昂輝',
    career: ['声优', '演员'],
    avatar: 'p_noir',
    summary:
      '日本男性声优、演员，剧团向日葵所属。以低沉冷静又不失少年感的独特声线闻名，擅长诠释外冷内热、背负秘密的青年角色，曾获声优奖新人男优赏。',
    infobox: [
      { key: '简体中文名', value: '内山昂辉' },
      { key: '日文名', value: '内山 昂輝' },
      { key: '性别', value: '男' },
      { key: '生日', value: '1990年8月16日' },
      { key: '出生地', value: '日本埼玉县' },
      { key: '所属事务所', value: '剧团向日葵' },
    ],
  },
  早见沙织: {
    id: 4895,
    nativeName: '早見 沙織',
    career: ['声优', '歌手'],
    avatar: 'p_shanghai',
    summary:
      '日本女性声优、创作歌手，I’m Enterprise 所属。拥有极高的声音透明感与爆发力跨度，既能细腻呈现静谧知性角色，也能精准驾驭情感极具张力的戏剧瞬间。',
    infobox: [
      { key: '简体中文名', value: '早见沙织' },
      { key: '日文名', value: '早見 沙織' },
      { key: '性别', value: '女' },
      { key: '生日', value: '1991年5月29日' },
      { key: '出生地', value: '日本东京都' },
      { key: '所属事务所', value: 'I’m Enterprise' },
    ],
  },
  中村悠一: {
    id: 4724,
    nativeName: '中村 悠一',
    career: ['声优'],
    avatar: 'p_autumn',
    summary:
      '日本男性声优，INTENTION 所属。音色沉稳磁性，台词节奏极具说服力，在多部人气动画中担纲核心主角与导师型角色。',
    infobox: [
      { key: '简体中文名', value: '中村悠一' },
      { key: '日文名', value: '中村 悠一' },
      { key: '性别', value: '男' },
      { key: '生日', value: '1980年2月20日' },
      { key: '出生地', value: '日本香川县' },
      { key: '所属事务所', value: 'INTENTION' },
    ],
  },
  种崎敦美: {
    id: 7575,
    nativeName: '種﨑 敦美',
    career: ['声优'],
    avatar: 'p_palace',
    summary:
      '日本女性声优，东京俳优生活协同组合所属。声线变化幅度惊人，从清冷长生精灵到童真少女皆能无缝切换，曾同届斩获声优奖主演声优赏与助演声优赏。',
    infobox: [
      { key: '简体中文名', value: '种崎敦美' },
      { key: '日文名', value: '種﨑 敦美' },
      { key: '性别', value: '女' },
      { key: '生日', value: '9月27日' },
      { key: '出生地', value: '日本大分县' },
      { key: '所属事务所', value: '俳协' },
    ],
  },
  津田健次郎: {
    id: 3977,
    nativeName: '津田 健次郎',
    career: ['声优', '演员', '导演'],
    avatar: 'p_desert',
    summary:
      '日本男性声优、演员、电影导演。极具颗粒感的低沉磁性嗓音在动画与影视剧领域辨识度极高，常为深沉成熟的反派与关键引路人献声。',
    infobox: [
      { key: '简体中文名', value: '津田健次郎' },
      { key: '日文名', value: '津田 健次郎' },
      { key: '性别', value: '男' },
      { key: '生日', value: '1971年6月11日' },
      { key: '出生地', value: '日本大阪府' },
      { key: '所属事务所', value: 'ANDSTIR' },
    ],
  },
  斋藤圭一郎: {
    id: 34210,
    nativeName: '斎藤 圭一郎',
    career: ['导演', '演出', '原画'],
    avatar: 'p_anime',
    summary:
      '日本新生代实力派动画导演、分镜演出家。擅长通过轻盈克制的日常镜头调度与瞬间爆发的作画张力塑造情绪曲线，深受二次元观众推崇。',
    infobox: [
      { key: '简体中文名', value: '斋藤圭一郎' },
      { key: '日文名', value: '斎藤 圭一郎' },
      { key: '职业', value: '动画导演 / 分镜 / 演出' },
      { key: '活跃年代', value: '2016年至今' },
    ],
  },
  吉田玲子: {
    id: 508,
    nativeName: '吉田 玲子',
    career: ['编剧', '系列构成'],
    avatar: 'p_ocean',
    summary:
      '日本资深动画脚本家与系列构成，以细腻克制的青春群像描写和高度留白的情感笔触闻名，多次荣获东京动画奖最佳编剧。',
    infobox: [
      { key: '简体中文名', value: '吉田玲子' },
      { key: '日文名', value: '吉田 玲子' },
      { key: '职业', value: '系列构成 / 脚本' },
      { key: '出生地', value: '日本广岛县' },
    ],
  },
  渡边信一郎: {
    id: 100,
    nativeName: '渡辺 信一郎',
    career: ['导演', '音响监督', '脚本'],
    avatar: 'p_orbital',
    summary:
      '国际著名日本动画导演，以融合爵士/电子音乐美学与风格化科幻叙事享誉全球。',
    infobox: [
      { key: '简体中文名', value: '渡边信一郎' },
      { key: '日文名', value: '渡辺 信一郎' },
      { key: '职业', value: '导演 / 脚本 / 音乐制作' },
      { key: '出生地', value: '日本京都府' },
    ],
  },
  牛尾宪辅: {
    id: 14186,
    nativeName: '牛尾 憲輔',
    career: ['音乐', '作曲'],
    avatar: 'p_concert',
    summary:
      '日本电子音乐人、动画配乐作曲家（agraph）。擅长将环境采样、极简钢琴与模拟合成器融合，为动画注入极具空气感与透明度的听觉氛围。',
    infobox: [
      { key: '简体中文名', value: '牛尾宪辅' },
      { key: '日文名', value: '牛尾 憲輔' },
      { key: '职业', value: '音乐制作 / 配乐' },
      { key: '出生地', value: '日本东京都' },
    ],
  },
};

function hashBgmId(seed: string, base: number): number {
  let h = 0;
  for (let i = 0; i < seed.length; i += 1) {
    h = (h * 33 + seed.charCodeAt(i)) >>> 0;
  }
  return base + (h % 80000);
}

/**
 * Resolve Bangumi Person (CV / Staff / Studio) profile with voiced characters & credited subjects.
 * Mirrors Bangumi v0: GET /v0/persons/{id} + /characters + /subjects.
 */
export function resolveBangumiPersonProfile(
  personName: string,
  allSubjects: BangumiSubject[]
): BangumiPersonProfile {
  const clean = personName.trim();
  const voicedCharacters: BangumiPersonVoicedRole[] = [];
  const relatedSubjects: BangumiPersonSubjectCredit[] = [];
  const voiceKeySet = new Set<string>();
  const subjectRelSet = new Set<string>();
  let fallbackAvatar = 'p_anime';
  let detectedNative = clean;

  for (const subject of allSubjects) {
    for (const ch of subject.characters) {
      if (ch.cvName === clean || ch.cvOriginal === clean) {
        const key = `${subject.id}-${ch.id}`;
        if (!voiceKeySet.has(key)) {
          voiceKeySet.add(key);
          voicedCharacters.push({ character: ch, subject });
          fallbackAvatar = ch.cvAvatar || fallbackAvatar;
          detectedNative = ch.cvOriginal || detectedNative;
        }
      }
    }

    if (subject.director === clean) {
      const k = `${subject.id}-导演`;
      if (!subjectRelSet.has(k)) {
        subjectRelSet.add(k);
        relatedSubjects.push({ subject, relation: '导演' });
      }
    }
    if (subject.seriesComposition === clean) {
      const k = `${subject.id}-系列构成`;
      if (!subjectRelSet.has(k)) {
        subjectRelSet.add(k);
        relatedSubjects.push({ subject, relation: '系列构成' });
      }
    }
    if (subject.studio === clean) {
      const k = `${subject.id}-动画制作`;
      if (!subjectRelSet.has(k)) {
        subjectRelSet.add(k);
        relatedSubjects.push({ subject, relation: '动画制作' });
      }
    }
    for (const p of subject.persons) {
      if (p.name === clean) {
        fallbackAvatar = p.avatar || fallbackAvatar;
        const k = `${subject.id}-${p.relation}`;
        if (!subjectRelSet.has(k)) {
          subjectRelSet.add(k);
          relatedSubjects.push({ subject, relation: p.relation });
        }
      }
    }
  }

  voicedCharacters.sort((a, b) => b.subject.rating.score - a.subject.rating.score);
  relatedSubjects.sort((a, b) => b.subject.rating.score - a.subject.rating.score);

  const meta = KNOWN_BANGUMI_PERSON_META[clean];
  const inferredCareer: string[] = [];
  if (voicedCharacters.length > 0) inferredCareer.push('声优');
  for (const r of relatedSubjects) {
    if (r.relation.includes('导演') && !inferredCareer.includes('导演')) inferredCareer.push('导演');
    else if (r.relation.includes('系列构成') && !inferredCareer.includes('脚本')) inferredCareer.push('脚本');
    else if (r.relation.includes('音乐') && !inferredCareer.includes('音乐')) inferredCareer.push('音乐');
    else if (r.relation.includes('动画制作') && !inferredCareer.includes('制作公司')) inferredCareer.push('制作公司');
    else if (r.relation.includes('人物设定') && !inferredCareer.includes('作画')) inferredCareer.push('作画');
    else if (r.relation.includes('美术') && !inferredCareer.includes('美术')) inferredCareer.push('美术');
  }
  if (inferredCareer.length === 0) inferredCareer.push('动画创作者');

  const workNames = [
    ...relatedSubjects.map((r) => `《${r.subject.name_cn}》`),
    ...voicedCharacters.map((v) => `《${v.subject.name_cn}》`),
  ]
    .filter((v, idx, arr) => arr.indexOf(v) === idx)
    .slice(0, 3)
    .join('、');

  return {
    id: meta?.id ?? hashBgmId(clean, 12000),
    name: clean,
    nativeName: meta?.nativeName ?? detectedNative,
    career: meta?.career ?? inferredCareer,
    avatar: meta?.avatar ?? fallbackAvatar,
    summary:
      meta?.summary ??
      `${clean}，Bangumi 收录的${inferredCareer.join(' / ')}。参与${workNames || '多部高分动画企划'}的演出或制作，在二次元社区中拥有稳定的作品口碑。`,
    infobox: meta?.infobox ?? [
      { key: '简体中文名', value: clean },
      { key: '原名', value: detectedNative },
      { key: '职业', value: inferredCareer.join(' / ') },
      { key: '收录条目', value: `${Math.max(voicedCharacters.length, relatedSubjects.length)} 部关联作品` },
    ],
    voicedCharacters,
    relatedSubjects,
  };
}

/**
 * Resolve Bangumi Character profile with voice actors (CVs) & appearing anime subjects.
 * Mirrors Bangumi v0: GET /v0/characters/{id} + /persons + /subjects.
 */
export function resolveBangumiCharacterProfile(
  character: BangumiCharacter,
  anchorSubject: BangumiSubject,
  allSubjects: BangumiSubject[]
): BangumiCharacterProfile {
  const appearances: BangumiCharacterAppearance[] = [];
  const voiceActors: BangumiCharacterVoiceActor[] = [];
  const appSeen = new Set<number>();
  const cvSeen = new Set<string>();

  const pushMatch = (sub: BangumiSubject, ch: BangumiCharacter) => {
    if (!appSeen.has(sub.id)) {
      appSeen.add(sub.id);
      appearances.push({ subject: sub, relation: ch.relation });
    }
    if (ch.cvName && !cvSeen.has(ch.cvName)) {
      cvSeen.add(ch.cvName);
      voiceActors.push({
        name: ch.cvName,
        nativeName: ch.cvOriginal || ch.cvName,
        avatar: ch.cvAvatar,
        subject: sub,
      });
    }
  };

  pushMatch(anchorSubject, character);

  for (const sub of allSubjects) {
    for (const ch of sub.characters) {
      if (ch.id === character.id || ch.name_cn === character.name_cn) {
        pushMatch(sub, ch);
      }
    }
  }

  appearances.sort((a, b) => b.subject.rating.score - a.subject.rating.score);

  return {
    id: character.id,
    name: character.name,
    name_cn: character.name_cn,
    relation: character.relation,
    avatar: character.avatar,
    summary: `${character.name_cn}（${character.name}）是《${anchorSubject.name_cn}》中的${character.relation}，由声优 ${character.cvName}（${character.cvOriginal}）献声演绎。在故事主线中承担关键情感推进与世界观联结，深受 Bangumi 观众喜爱。`,
    infobox: [
      { key: '简体中文名', value: character.name_cn },
      { key: '原名 / 罗马音', value: character.name },
      { key: '角色定位', value: character.relation },
      { key: '担当声优 (CV)', value: `${character.cvName}（${character.cvOriginal}）` },
      { key: '初次登场', value: `《${anchorSubject.name_cn}》（${anchorSubject.year}）` },
      { key: '关联条目数', value: `${appearances.length} 部动画` },
    ],
    voiceActors,
    appearances,
  };
}

