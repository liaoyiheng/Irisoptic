import { useEffect, useMemo, useState } from 'react';
import {
  CalendarClock,
  ChevronLeft,
  ChevronRight,
  Clapperboard,
  Compass,
  Film,
  Flame,
  Globe2,
  Heart,
  Search,
  Sparkles,
  Star,
  Trophy,
  Tv,
} from 'lucide-react';
import { ART_URL } from '../../data/catalog';
import {
  filterTmdbDiscover,
  getTmdbDocumentaries,
  getTmdbDramaTitles,
  getTmdbNowPlayingMovies,
  getTmdbOnTheAirSeries,
  getTmdbSpotlight,
  getTmdbTopRatedDrama,
  getTmdbUpcomingDrama,
  getTmdbVarietyShows,
  type TitleItem,
} from '../../lib/tvboxLogic';
import type { PlatformId, ThemeMode } from '../StageBar';
import {
  LibraryFilterBar,
  type CategoryTabDef,
  type FilterGroupDef,
} from './LibraryFilterBar';

export type DramaCategory = '全部' | '电影' | '剧集' | '综艺' | '纪录片';

export interface DramaIndexPreset {
  label?: string;
  category?: DramaCategory;
  genre?: string;
  region?: string;
  year?: string;
  sortBy?: 'popular' | 'rating' | 'newest';
}

interface DramaHubViewProps {
  titles: TitleItem[];
  platform: PlatformId;
  theme?: ThemeMode;
  favorites?: Set<string>;
  onToggleFavorite?: (id: string) => void;
  onSearchSources?: (query: string, anchorTitle?: TitleItem | null) => void;
  onSelectTitle: (title: TitleItem) => void;
  requestedPreset?: DramaIndexPreset | null;
  onClearRequestedPreset?: () => void;
}

const DRAMA_CATEGORY_TABS: CategoryTabDef[] = [
  { id: '全部', name: '全部影视' },
  { id: '电影', name: '电影' },
  { id: '剧集', name: '剧集' },
  { id: '综艺', name: '综艺' },
  { id: '纪录片', name: '纪录片' },
];

const DRAMA_FILTER_GROUPS: FilterGroupDef[] = [
  {
    key: 'genre',
    name: '类型',
    defaultValue: '全部',
    options: [
      { value: '全部', label: '全部类型' },
      { value: '剧情', label: '剧情' },
      { value: '科幻', label: '科幻' },
      { value: '悬疑', label: '悬疑' },
      { value: '动作', label: '动作' },
      { value: '犯罪', label: '犯罪' },
      { value: '历史', label: '历史' },
      { value: '冒险', label: '冒险' },
      { value: '自然', label: '自然' },
      { value: '音乐', label: '音乐' },
      { value: '真人秀', label: '真人秀' },
    ],
  },
  {
    key: 'region',
    name: '地区',
    defaultValue: '全部',
    options: [
      { value: '全部', label: '全部地区' },
      { value: '中国大陆', label: '中国大陆' },
      { value: '中国香港', label: '中国香港' },
      { value: '欧美', label: '欧美' },
      { value: '欧洲', label: '欧洲' },
      { value: '日本', label: '日本' },
      { value: '全球', label: '全球' },
    ],
  },
  {
    key: 'year',
    name: '年代',
    defaultValue: '全部',
    options: [
      { value: '全部', label: '全部年代' },
      { value: '2027', label: '2027 即将上映' },
      { value: '2026', label: '2026' },
      { value: '2025', label: '2025' },
      { value: '2024', label: '2024' },
      { value: '2023', label: '2023' },
      { value: '2022及更早', label: '2022及更早' },
    ],
  },
  {
    key: 'sortBy',
    name: '排序',
    defaultValue: 'popular',
    options: [
      { value: 'popular', label: '热门人气' },
      { value: 'rating', label: 'TMDB 高分' },
      { value: 'newest', label: '最新上映' },
    ],
  },
];

const DRAMA_TOPIC_DECK: Array<{
  id: string;
  label: string;
  sub: string;
  preset: DramaIndexPreset;
  toneClass: string;
  accentClass: string;
}> = [
  {
    id: 'cn-prestige',
    label: '华语高分佳作',
    sub: '国产精品剧集与电影',
    preset: { label: '华语高分佳作', category: '全部', region: '中国大陆', sortBy: 'rating' },
    toneClass: 'bg-[var(--surface-elevated)] border-[var(--hairline)] hover:border-[var(--accent)]/50',
    accentClass: 'text-[#0284c7] dark:text-[#6ccff6]',
  },
  {
    id: 'scifi',
    label: '欧美硬核科幻',
    sub: '深空史诗与高码杜比',
    preset: { label: '欧美硬核科幻', category: '全部', genre: '科幻', region: '欧美', sortBy: 'popular' },
    toneClass: 'bg-[var(--surface-elevated)] border-[var(--hairline)] hover:border-[var(--accent)]/50',
    accentClass: 'text-[#2563eb] dark:text-[#60a5fa]',
  },
  {
    id: 'mystery',
    label: '悬疑犯罪剧场',
    sub: '高能反转与迷雾追踪',
    preset: { label: '悬疑犯罪剧场', category: '全部', genre: '悬疑', sortBy: 'rating' },
    toneClass: 'bg-[var(--surface-elevated)] border-[var(--hairline)] hover:border-[var(--accent)]/50',
    accentClass: 'text-[#475569] dark:text-[#cbd5e1]',
  },
  {
    id: 'action',
    label: '院线动作武侠',
    sub: '大银幕视听动作大片',
    preset: { label: '院线动作武侠', category: '电影', genre: '动作', sortBy: 'popular' },
    toneClass: 'bg-[var(--surface-elevated)] border-[var(--hairline)] hover:border-[var(--accent)]/50',
    accentClass: 'text-[#b45309] dark:text-[#fbbf24]',
  },
  {
    id: 'history',
    label: '历史年代画卷',
    sub: '古都风物与时代风云',
    preset: { label: '历史年代画卷', category: '全部', genre: '历史', sortBy: 'rating' },
    toneClass: 'bg-[var(--surface-elevated)] border-[var(--hairline)] hover:border-[var(--accent)]/50',
    accentClass: 'text-[#b91c1c] dark:text-[#f87171]',
  },
  {
    id: 'variety',
    label: '热门音乐与慢综',
    sub: '全景声现场与真人秀',
    preset: { label: '热门综艺精选', category: '综艺', sortBy: 'popular' },
    toneClass: 'bg-[var(--surface-elevated)] border-[var(--hairline)] hover:border-[var(--accent)]/50',
    accentClass: 'text-[#0f766e] dark:text-[#2dd4bf]',
  },
  {
    id: 'docs',
    label: '4K 自然与人文纪录',
    sub: 'BBC Earth 与历史考据',
    preset: { label: '高分纪录片', category: '纪录片', sortBy: 'rating' },
    toneClass: 'bg-[var(--surface-elevated)] border-[var(--hairline)] hover:border-[var(--accent)]/50',
    accentClass: 'text-[#0369a1] dark:text-[#38bdf8]',
  },
  {
    id: 'top-rated',
    label: 'TMDB 9分殿堂',
    sub: '全站最高口碑典藏',
    preset: { label: 'TMDB 口碑高分榜', category: '全部', sortBy: 'rating' },
    toneClass: 'bg-[var(--surface-elevated)] border-[var(--hairline)] hover:border-[var(--accent)]/50',
    accentClass: 'text-[#ca8a04] dark:text-[#facc15]',
  },
];

function formatDramaMeta(item: TitleItem): string {
  const genres = item.genre
    .split('·')
    .map((g) => g.trim())
    .filter(Boolean)
    .slice(0, 2)
    .join('/');
  return `${item.year} · ${genres} · ${item.score}`;
}

/**
 * TMDB 「追剧」 Aggregation Hub (电影 · 剧集 · 综艺 · 纪录片):
 * Grounded 100% in real TMDB v3 public endpoints:
 * - /trending/all/week
 * - /tv/on_the_air
 * - /movie/now_playing
 * - /movie/top_rated + /tv/top_rated
 * - /discover/tv?with_genres=10764|10767 (综艺)
 * - /discover/tv|movie?with_genres=99 (纪录片)
 * - /movie/upcoming
 * Styled with Irisoptic's Cinema Optical-Prism identity (Porcelain Light / Obsidian Dark)
 * and fully theme-aware across Desktop, TV, and Mobile.
 */
export function DramaHubView({
  titles,
  platform,
  favorites,
  onToggleFavorite,
  onSearchSources,
  onSelectTitle,
  requestedPreset,
  onClearRequestedPreset,
}: DramaHubViewProps) {
  const isTV = platform === 'tv';
  const isPhone = platform === 'phone';

  const dramaCatalog = useMemo(() => getTmdbDramaTitles(titles), [titles]);

  const [pageView, setPageView] = useState<'discover' | 'index'>('discover');
  const [indexContextLabel, setIndexContextLabel] = useState<string>('全部影视索引');
  const [spotlightIdx, setSpotlightIdx] = useState(0);

  // Full TMDB Discover Index state
  const [category, setCategory] = useState<DramaCategory>('全部');
  const [genre, setGenre] = useState<string>('全部');
  const [region, setRegion] = useState<string>('全部');
  const [year, setYear] = useState<string>('全部');
  const [sortBy, setSortBy] = useState<'popular' | 'rating' | 'newest'>('popular');

  const openIndexWith = (preset: DramaIndexPreset) => {
    setCategory(preset.category ?? '全部');
    setGenre(preset.genre ?? '全部');
    setRegion(preset.region ?? '全部');
    setYear(preset.year ?? '全部');
    setSortBy(preset.sortBy ?? 'popular');
    setIndexContextLabel(preset.label ?? '全部影视索引');
    setPageView('index');
  };

  useEffect(() => {
    if (requestedPreset) {
      openIndexWith(requestedPreset);
      onClearRequestedPreset?.();
    }
  }, [requestedPreset, onClearRequestedPreset]);

  // Real TMDB v3 aggregation shelves
  const spotlightList = useMemo(() => getTmdbSpotlight(dramaCatalog, 5), [dramaCatalog]);
  const activeSpotlight =
    spotlightList[spotlightIdx % Math.max(1, spotlightList.length)] ?? dramaCatalog[0];
  const onTheAirSeries = useMemo(() => getTmdbOnTheAirSeries(dramaCatalog, 8), [dramaCatalog]);
  const nowPlayingMovies = useMemo(() => getTmdbNowPlayingMovies(dramaCatalog, 6), [dramaCatalog]);
  const topRated = useMemo(() => getTmdbTopRatedDrama(dramaCatalog, 9), [dramaCatalog]);
  const varietyShows = useMemo(() => getTmdbVarietyShows(dramaCatalog, 4), [dramaCatalog]);
  const documentaries = useMemo(() => getTmdbDocumentaries(dramaCatalog, 4), [dramaCatalog]);
  const upcomingDrama = useMemo(() => getTmdbUpcomingDrama(dramaCatalog, 4), [dramaCatalog]);

  const filteredIndex = useMemo(
    () =>
      filterTmdbDiscover(dramaCatalog, {
        category,
        genre,
        region,
        year,
        sortBy,
      }),
    [dramaCatalog, category, genre, region, year, sortBy]
  );

  const handleQuickSearch = (item: TitleItem) => {
    if (onSearchSources) {
      onSearchSources(item.t, item);
    } else {
      onSelectTitle(item);
    }
  };

  const isFav = (item: TitleItem) => Boolean(favorites?.has(item.id));

  // =========================================================================
  // SUB-VIEW: 全部片库索引 (Full TMDB Multi-Filter Discover Index)
  // =========================================================================
  if (pageView === 'index') {
    const wrapperClass = isTV
      ? 'px-14 pt-5 pb-16'
      : isPhone
        ? 'px-4 pt-12 pb-28'
        : 'px-9 pt-20 pb-14';

    const gridClass = isPhone
      ? 'grid grid-cols-3 gap-x-2.5 gap-y-5'
      : 'grid grid-cols-6 gap-x-4 gap-y-6';

    return (
      <div className={wrapperClass}>
        <div className="mb-4 flex items-center justify-between gap-3">
          <div className="flex min-w-0 items-center gap-3">
            <button
              type="button"
              onClick={() => setPageView('discover')}
              className={`inline-flex shrink-0 items-center gap-1 rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] font-semibold text-[var(--ink-1)] whitespace-nowrap transition-colors hover:border-[var(--accent)] hover:text-[var(--accent)] ${
                isTV ? 'px-4 py-2 text-[13.5px]' : 'px-3.5 py-1.5 text-[12.5px]'
              }`}
            >
              <ChevronLeft className="h-4 w-4" />
              <span>返回追剧</span>
            </button>
            <h1
              className={`truncate font-bold tracking-[-0.02em] text-[var(--ink-1)] ${
                isTV ? 'text-[22px]' : isPhone ? 'text-[16px]' : 'text-[19px]'
              }`}
            >
              {indexContextLabel}
            </h1>
          </div>
          <span className="shrink-0 text-[12px] text-[var(--ink-3)] tabular-nums whitespace-nowrap">
            TMDB 影视库
          </span>
        </div>

        <LibraryFilterBar
          categories={DRAMA_CATEGORY_TABS}
          selectedCategory={category}
          onSelectCategory={(id) => setCategory(id as DramaCategory)}
          filterGroups={DRAMA_FILTER_GROUPS}
          selectedFilters={{ genre, region, year, sortBy }}
          onSelectFilter={(key, value) => {
            if (key === 'genre') setGenre(value);
            if (key === 'region') setRegion(value);
            if (key === 'year') setYear(value);
            if (key === 'sortBy') setSortBy(value as 'popular' | 'rating' | 'newest');
          }}
          onResetFilters={() => {
            setCategory('全部');
            setGenre('全部');
            setRegion('全部');
            setYear('全部');
            setSortBy('popular');
            setIndexContextLabel('全部影视索引');
          }}
          totalCount={filteredIndex.length}
          compact={isPhone}
        />

        {filteredIndex.length === 0 ? (
          <div className="mt-10 rounded-[20px] border border-[var(--hairline)] bg-[var(--surface-elevated)] p-10 text-center text-[var(--ink-2)]">
            <p className="text-[14px] font-semibold">当前筛选条件下暂无匹配影视</p>
            <button
              type="button"
              onClick={() => {
                setCategory('全部');
                setGenre('全部');
                setRegion('全部');
                setYear('全部');
                setSortBy('popular');
              }}
              className="btn-primary-ui mt-4 rounded-full px-5 py-2 text-[12.5px] font-semibold"
            >
              重置全部筛选
            </button>
          </div>
        ) : (
          <div className={`mt-5 ${gridClass}`}>
            {filteredIndex.map((item, idx) => (
              <DramaPosterTile
                key={item.id}
                title={item}
                isPhone={isPhone}
                rankPrefix={sortBy === 'rating' && indexContextLabel.includes('高分') ? idx + 1 : undefined}
                onSelect={() => onSelectTitle(item)}
              />
            ))}
          </div>
        )}
      </div>
    );
  }

  // =========================================================================
  // MAIN VIEW: 「追剧」 TMDB 影视聚合发现频道 (Cinema Optical-Prism)
  // =========================================================================
  const containerPad = isTV
    ? 'px-14 pt-5 pb-16 space-y-11'
    : isPhone
      ? 'px-4 pt-11 pb-28 space-y-7'
      : 'px-9 pt-[72px] pb-14 space-y-10';

  const topSeriesWide = onTheAirSeries.slice(0, 2);
  const moreSeries = onTheAirSeries.slice(2, 8);
  const podiumTop3 = topRated.slice(0, 3);
  const podiumRest = topRated.slice(3, 9);

  return (
    <div className={containerPad}>
      {/* =====================================================================
          SECTION 1: 本周焦点主推 SPOTLIGHT STAGE (GET /trending/all/week)
          ===================================================================== */}
      {activeSpotlight && (
        <section
          aria-label="本周焦点主推"
          className="relative overflow-hidden rounded-[26px] border border-[var(--hairline)] bg-[#0b101a] text-white shadow-[0_18px_42px_-18px_rgba(11,16,26,0.34)]"
        >
          {/* Full-Bleed Cinema Widescreen Backdrop */}
          <div aria-hidden="true" className="pointer-events-none absolute inset-0 overflow-hidden">
            <img
              src={ART_URL[activeSpotlight.bd]}
              alt=""
              referrerPolicy="no-referrer"
              className="h-full w-full object-cover object-center transition-all duration-500"
            />
            <div
              className="absolute inset-0"
              style={{
                background:
                  'linear-gradient(104deg, rgba(8,11,18,0.92) 0%, rgba(10,14,24,0.74) 48%, rgba(10,14,24,0.30) 100%), linear-gradient(180deg, rgba(8,11,18,0.42) 0%, rgba(8,11,18,0.12) 40%, rgba(8,11,18,0.82) 100%)',
              }}
            />
          </div>

          <div className={`relative z-10 ${isPhone ? 'p-4' : isTV ? 'px-9 py-7' : 'px-8 py-6'}`}>
            {/* Top Utility Strip: Kicker + 全部片库索引 › */}
            <div className="mb-4 flex items-center justify-between gap-3">
              <div className="flex min-w-0 items-center gap-2">
                <Clapperboard className="h-4 w-4 shrink-0 text-[#6ccff6]" />
                <span className="truncate text-[12.5px] font-bold tracking-[0.02em] text-[#6ccff6] whitespace-nowrap">
                  {isPhone ? 'TMDB 本周焦点' : 'TMDB 本周热门趋势 · 电影 / 剧集 / 综艺 / 纪录片'}
                </span>
              </div>

              <button
                type="button"
                onClick={() =>
                  openIndexWith({ label: '全部影视索引', category: '全部', sortBy: 'popular' })
                }
                className="inline-flex shrink-0 items-center gap-1 rounded-full border border-white/22 bg-black/38 px-3.5 py-1.5 text-[12.5px] font-semibold text-white backdrop-blur-md transition-colors hover:border-[#6ccff6] hover:bg-black/58 whitespace-nowrap"
              >
                <Compass className="h-3.5 w-3.5 text-[#6ccff6]" />
                <span>全部片库索引</span>
                <ChevronRight className="h-3.5 w-3.5" />
              </button>
            </div>

            {isPhone ? (
              <div className="space-y-3.5">
                <div className="flex items-start gap-3.5">
                  <button
                    type="button"
                    onClick={() => onSelectTitle(activeSpotlight)}
                    className="relative h-[138px] w-[96px] shrink-0 overflow-hidden rounded-[13px] shadow-lg ring-1 ring-white/22"
                  >
                    <img
                      src={ART_URL[activeSpotlight.po]}
                      alt={activeSpotlight.t}
                      referrerPolicy="no-referrer"
                      className="h-full w-full object-cover"
                    />
                  </button>
                  <div className="min-w-0 flex-1 pt-0.5">
                    <div className="text-[11px] font-semibold text-[#6ccff6]">
                      {activeSpotlight.type} · {activeSpotlight.region} · {activeSpotlight.year}
                    </div>
                    <button
                      type="button"
                      onClick={() => onSelectTitle(activeSpotlight)}
                      className="mt-0.5 block text-left"
                    >
                      <h1 className="line-clamp-2 text-[20px] leading-[1.2] font-extrabold tracking-[-0.02em] text-white">
                        {activeSpotlight.t}
                      </h1>
                    </button>
                    <div className="mt-1.5 flex flex-wrap items-center gap-x-2 text-[12px] font-semibold tabular-nums">
                      <span className="inline-flex items-center gap-1 text-[#6ccff6]">
                        <Star className="h-3.5 w-3.5 fill-current" />
                        {activeSpotlight.score}
                      </span>
                      <span className="text-white/40">·</span>
                      <span className="text-white/82">{activeSpotlight.genre}</span>
                    </div>
                    <p className="mt-1.5 line-clamp-2 text-[12px] leading-[1.55] text-white/78">
                      {activeSpotlight.desc}
                    </p>
                  </div>
                </div>

                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => handleQuickSearch(activeSpotlight)}
                    className="btn-primary-cinema flex h-10 flex-1 items-center justify-center gap-1.5 rounded-full text-[13px] font-bold whitespace-nowrap"
                  >
                    <Search className="h-3.5 w-3.5" />
                    <span>全站搜索片源</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => onSelectTitle(activeSpotlight)}
                    className="btn-cinema-frosted flex h-10 items-center justify-center rounded-full px-4 text-[12.5px] font-semibold whitespace-nowrap"
                  >
                    影片档案
                  </button>
                  {onToggleFavorite && (
                    <button
                      type="button"
                      onClick={() => onToggleFavorite(activeSpotlight.id)}
                      aria-label={isFav(activeSpotlight) ? '取消收藏' : '收藏'}
                      className={`btn-cinema-frosted flex h-10 w-10 shrink-0 items-center justify-center rounded-full ${
                        isFav(activeSpotlight) ? 'text-[#6ccff6]' : 'text-white'
                      }`}
                    >
                      <Heart className={`h-4 w-4 ${isFav(activeSpotlight) ? 'fill-current' : ''}`} />
                    </button>
                  )}
                </div>

                <div className="flex items-center justify-between pt-0.5">
                  <div className="flex items-center gap-1.5">
                    {spotlightList.map((item, idx) => {
                      const active = idx === spotlightIdx;
                      return (
                        <button
                          key={item.id}
                          type="button"
                          onClick={() => setSpotlightIdx(idx)}
                          aria-label={`切换到 ${item.t}`}
                          className={`h-2 rounded-full transition-all ${
                            active ? 'w-7 bg-[#6ccff6]' : 'w-2 bg-white/35 hover:bg-white/60'
                          }`}
                        />
                      );
                    })}
                  </div>
                  <span className="text-[11px] font-medium text-white/62 tabular-nums">
                    0{spotlightIdx + 1} / 0{spotlightList.length}
                  </span>
                </div>
              </div>
            ) : (
              /* Desktop & TV Cinema Split Stage */
              <div className="flex items-center justify-between gap-8">
                <div className="min-w-0 flex-1">
                  <div className="flex items-baseline gap-3">
                    <span className="font-editorial-num text-[14px] font-extrabold text-[#6ccff6] tabular-nums">
                      0{spotlightIdx + 1}
                    </span>
                    <span className="text-[12.5px] font-medium text-white/74">
                      {activeSpotlight.type} · {activeSpotlight.region} · {activeSpotlight.year} ·{' '}
                      {activeSpotlight.status ?? '热映中'}
                    </span>
                  </div>

                  <button
                    type="button"
                    onClick={() => onSelectTitle(activeSpotlight)}
                    className="group mt-1.5 block text-left"
                  >
                    <h1
                      className={`font-cinema-title max-w-2xl text-balance font-extrabold tracking-[-0.03em] text-white transition-colors group-hover:text-[#6ccff6] ${
                        isTV ? 'text-[40px] leading-[1.12]' : 'text-[34px] leading-[1.14]'
                      }`}
                    >
                      {activeSpotlight.t}
                    </h1>
                  </button>

                  {(activeSpotlight.originalTitle || activeSpotlight.tagline) && (
                    <p className="mt-1 truncate text-[13.5px] text-white/70">
                      {activeSpotlight.originalTitle}
                      {activeSpotlight.tagline ? ` · “${activeSpotlight.tagline}”` : ''}
                    </p>
                  )}

                  {/* Unboxed TMDB Metrics Row */}
                  <div className="mt-3 flex flex-wrap items-center gap-x-3 gap-y-1 text-[13.5px] font-semibold tabular-nums">
                    <span className="inline-flex items-center gap-1.5 text-[18px] font-extrabold text-[#6ccff6]">
                      <Star className="h-4 w-4 fill-current" />
                      {activeSpotlight.score}
                    </span>
                    {activeSpotlight.voteCount && (
                      <span className="text-white/68">
                        ({activeSpotlight.voteCount.toLocaleString()}人评分)
                      </span>
                    )}
                    <span className="text-white/35" aria-hidden="true">·</span>
                    <span className="text-white/90">{activeSpotlight.genre}</span>
                    {activeSpotlight.certification && (
                      <>
                        <span className="text-white/35" aria-hidden="true">·</span>
                        <span className="font-tech text-[12px] text-white/75">
                          {activeSpotlight.certification}
                        </span>
                      </>
                    )}
                  </div>

                  <p className="mt-3 line-clamp-2 max-w-[60ch] text-[14px] leading-[1.65] text-white/82">
                    {activeSpotlight.desc}
                  </p>

                  {/* Primary Action Row (Work-level Search Only) */}
                  <div className="mt-5 flex flex-wrap items-center gap-2.5">
                    <button
                      type="button"
                      onClick={() => handleQuickSearch(activeSpotlight)}
                      className="btn-primary-cinema inline-flex h-10.5 items-center gap-2 rounded-full px-6 text-[13.5px] font-bold whitespace-nowrap"
                    >
                      <Search className="h-4 w-4" />
                      <span>全站搜索片源</span>
                    </button>

                    <button
                      type="button"
                      onClick={() => onSelectTitle(activeSpotlight)}
                      className="btn-cinema-frosted inline-flex h-10.5 items-center gap-1.5 rounded-full px-5 text-[13.5px] font-semibold whitespace-nowrap"
                    >
                      <span>查看影片档案</span>
                    </button>

                    {onToggleFavorite && (
                      <button
                        type="button"
                        onClick={() => onToggleFavorite(activeSpotlight.id)}
                        aria-label={isFav(activeSpotlight) ? '取消收藏' : '收藏到片单'}
                        className={`btn-cinema-frosted inline-flex h-10.5 w-10.5 items-center justify-center rounded-full ${
                          isFav(activeSpotlight) ? 'border-[#6ccff6]/70 text-[#6ccff6]' : 'text-white/85'
                        }`}
                      >
                        <Heart className={`h-4 w-4 ${isFav(activeSpotlight) ? 'fill-current' : ''}`} />
                      </button>
                    )}
                  </div>
                </div>

                {/* Right Column: Poster Key Visual + 5-Item Cinema Deck */}
                <div className="flex shrink-0 items-center gap-4">
                  <button
                    type="button"
                    onClick={() => onSelectTitle(activeSpotlight)}
                    className={`group relative overflow-hidden rounded-[16px] shadow-[0_20px_42px_-12px_rgba(0,0,0,0.6)] ring-1 ring-white/25 transition-transform duration-300 hover:-translate-y-1 ${
                      isTV ? 'h-[246px] w-[172px]' : 'h-[222px] w-[156px]'
                    }`}
                  >
                    <img
                      src={ART_URL[activeSpotlight.po]}
                      alt={activeSpotlight.t}
                      referrerPolicy="no-referrer"
                      className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                    />
                  </button>

                  <div className="flex flex-col gap-2" role="tablist" aria-label="切换本周焦点主推">
                    {spotlightList.map((item, idx) => {
                      const active = idx === spotlightIdx;
                      return (
                        <button
                          key={item.id}
                          type="button"
                          role="tab"
                          aria-selected={active}
                          onClick={() => setSpotlightIdx(idx)}
                          className={`group flex w-[188px] items-center gap-2.5 rounded-[12px] p-1.5 text-left transition-all ${
                            active
                              ? 'bg-white/18 ring-1 ring-[#6ccff6]/70 backdrop-blur-md'
                              : 'bg-black/28 hover:bg-white/12'
                          }`}
                        >
                          <img
                            src={ART_URL[item.po]}
                            alt={item.t}
                            referrerPolicy="no-referrer"
                            className="h-9 w-7 shrink-0 rounded-[6px] object-cover"
                          />
                          <div className="min-w-0 flex-1">
                            <div
                              className={`truncate text-[12px] font-bold ${
                                active ? 'text-[#6ccff6]' : 'text-white/90'
                              }`}
                            >
                              {item.t}
                            </div>
                            <div className="truncate text-[10.5px] text-white/62 tabular-nums">
                              ★ {item.score} · {item.type} · {item.year}
                            </div>
                          </div>
                        </button>
                      );
                    })}
                  </div>
                </div>
              </div>
            )}
          </div>
        </section>
      )}

      {/* =====================================================================
          SECTION 2: 本周热播剧集 (GET /tv/on_the_air)
          ===================================================================== */}
      <section aria-label="本周热播剧集">
        <DramaSectionHeader
          icon={<Tv className="h-4.5 w-4.5 text-[var(--accent)]" />}
          title="本周热播剧集"
          subtitle="TMDB On The Air · 热播连载与高口碑国产 / 欧美剧"
          isPhone={isPhone}
          actionLabel="查看全部剧集"
          onAction={() =>
            openIndexWith({ label: '热播剧集索引', category: '剧集', sortBy: 'popular' })
          }
        />

        {/* Top 2 Widescreen Editorial Cards */}
        <div className={`mb-4 grid gap-3.5 ${isPhone ? 'grid-cols-1' : 'grid-cols-2'}`}>
          {topSeriesWide.map((item) => (
            <button
              key={item.id}
              type="button"
              onClick={() => onSelectTitle(item)}
              className="group relative flex items-center gap-4 overflow-hidden rounded-[20px] border border-[var(--hairline)] bg-[var(--surface-elevated)] p-3.5 text-left transition-all hover:-translate-y-0.5 hover:border-[var(--accent)]/45 hover:shadow-[0_14px_30px_-14px_rgba(17,19,26,0.2)]"
            >
              <div className="relative h-[120px] w-[196px] shrink-0 overflow-hidden rounded-[13px] bg-[var(--surface-subtle)]">
                <img
                  src={ART_URL[item.bd]}
                  alt={item.t}
                  referrerPolicy="no-referrer"
                  className="h-full w-full object-cover transition-transform duration-400 group-hover:scale-105"
                />
                <div className="absolute right-2 bottom-2 rounded-md bg-black/72 px-2 py-0.5 text-[11px] font-bold text-[#6ccff6] tabular-nums backdrop-blur-xs">
                  ★ {item.score}
                </div>
              </div>
              <div className="min-w-0 flex-1">
                <div className="text-[11.5px] font-semibold text-[var(--accent)]">
                  {item.networks?.[0] ?? item.region} · {item.status ?? '连载中'}
                </div>
                <h3 className="mt-1 truncate text-[16px] font-bold text-[var(--ink-1)] transition-colors group-hover:text-[var(--accent)]">
                  {item.t}
                </h3>
                <p className="mt-1 line-clamp-2 text-[12.5px] leading-[1.55] text-[var(--ink-2)]">
                  {item.desc}
                </p>
                <div className="mt-2 truncate text-[11.5px] text-[var(--ink-3)] tabular-nums">
                  {item.year} · 共 {item.eps} 集 · {item.genre}
                </div>
              </div>
            </button>
          ))}
        </div>

        {/* 6-Col Remaining Series Poster Row */}
        {moreSeries.length > 0 && (
          <div className={`grid ${isPhone ? 'grid-cols-3 gap-x-2.5 gap-y-4' : 'grid-cols-6 gap-4'}`}>
            {moreSeries.map((item) => (
              <DramaPosterTile
                key={item.id}
                title={item}
                isPhone={isPhone}
                onSelect={() => onSelectTitle(item)}
              />
            ))}
          </div>
        )}
      </section>

      {/* =====================================================================
          SECTION 3: 院线正在热映 (GET /movie/now_playing)
          ===================================================================== */}
      <section aria-label="院线正在热映">
        <DramaSectionHeader
          icon={<Film className="h-4.5 w-4.5 text-[var(--accent)]" />}
          title="院线正在热映"
          subtitle="TMDB Now Playing · 全球大银幕热映新片"
          isPhone={isPhone}
          actionLabel="查看全部电影"
          onAction={() =>
            openIndexWith({ label: '全部院线电影', category: '电影', sortBy: 'popular' })
          }
        />
        <div className={`grid ${isPhone ? 'grid-cols-3 gap-x-2.5 gap-y-4' : 'grid-cols-6 gap-4'}`}>
          {nowPlayingMovies.map((item) => (
            <DramaPosterTile
              key={item.id}
              title={item}
              isPhone={isPhone}
              onSelect={() => onSelectTitle(item)}
            />
          ))}
        </div>
      </section>

      {/* =====================================================================
          SECTION 4: 片型与地区速览 (TMDB Discover Topic Deck)
          ===================================================================== */}
      <section aria-label="片型与地区速览">
        <DramaSectionHeader
          icon={<Globe2 className="h-4.5 w-4.5 text-[var(--accent)]" />}
          title="片型与地区速览"
          subtitle="按 TMDB 类型与制片地区一键直达筛选片库"
          isPhone={isPhone}
          actionLabel="自定义多维筛选"
          onAction={() => openIndexWith({ label: '全部影视索引', category: '全部', sortBy: 'popular' })}
        />
        <div className={`grid gap-3 ${isPhone ? 'grid-cols-2' : 'grid-cols-4'}`}>
          {DRAMA_TOPIC_DECK.map((topic) => (
            <button
              key={topic.id}
              type="button"
              onClick={() => openIndexWith(topic.preset)}
              className={`group flex items-center justify-between gap-2 rounded-[16px] border px-4 py-3.5 text-left transition-all hover:-translate-y-0.5 ${topic.toneClass}`}
            >
              <div className="min-w-0">
                <div className={`truncate text-[14px] font-bold ${topic.accentClass}`}>
                  {topic.label}
                </div>
                <div className="mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">
                  {topic.sub}
                </div>
              </div>
              <ChevronRight className="h-4 w-4 shrink-0 text-[var(--ink-3)] transition-transform group-hover:translate-x-0.5 group-hover:text-[var(--accent)]" />
            </button>
          ))}
        </div>
      </section>

      {/* =====================================================================
          SECTION 5: 口碑高分典藏 (GET /movie/top_rated + /tv/top_rated)
          ===================================================================== */}
      <section aria-label="口碑高分典藏">
        <DramaSectionHeader
          icon={<Trophy className="h-4.5 w-4.5 text-[#d97706] dark:text-[#fbbf24]" />}
          title="口碑高分典藏"
          subtitle="TMDB Top Rated · 影史与年度最高评分榜单"
          isPhone={isPhone}
          actionLabel="完整高分榜"
          onAction={() =>
            openIndexWith({ label: 'TMDB 口碑高分榜', category: '全部', sortBy: 'rating' })
          }
        />

        {/* Top 3 Editorial Podium */}
        <div className={`mb-4 grid gap-3.5 ${isPhone ? 'grid-cols-1' : 'grid-cols-3'}`}>
          {podiumTop3.map((item, idx) => (
            <button
              key={item.id}
              type="button"
              onClick={() => onSelectTitle(item)}
              className="group flex items-center gap-3.5 rounded-[18px] border border-[var(--hairline)] bg-[var(--surface-elevated)] p-3 text-left transition-all hover:-translate-y-0.5 hover:border-[var(--accent)]/45 hover:shadow-md"
            >
              <div className="relative h-[108px] w-[76px] shrink-0 overflow-hidden rounded-[11px] bg-[var(--surface-subtle)]">
                <img
                  src={ART_URL[item.po]}
                  alt={item.t}
                  referrerPolicy="no-referrer"
                  className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                />
              </div>
              <div className="min-w-0 flex-1">
                <div className="flex items-baseline gap-2">
                  <span className="font-editorial-num text-[22px] leading-none font-extrabold text-[var(--accent)] tabular-nums">
                    0{idx + 1}
                  </span>
                  <span className="inline-flex items-center gap-1 text-[13px] font-bold text-[#d97706] dark:text-[#fbbf24] tabular-nums">
                    <Star className="h-3.5 w-3.5 fill-current" />
                    {item.score}
                  </span>
                </div>
                <h3 className="mt-1 truncate text-[15px] font-bold text-[var(--ink-1)] group-hover:text-[var(--accent)]">
                  {item.t}
                </h3>
                <div className="mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">
                  {item.type} · {item.year} · {item.region}
                </div>
                <p className="mt-1.5 line-clamp-2 text-[11.5px] leading-[1.45] text-[var(--ink-2)]">
                  {item.tagline || item.desc}
                </p>
              </div>
            </button>
          ))}
        </div>

        {/* #04 - #09 Poster Strip */}
        <div className={`grid ${isPhone ? 'grid-cols-3 gap-x-2.5 gap-y-4' : 'grid-cols-6 gap-4'}`}>
          {podiumRest.map((item, idx) => (
            <DramaPosterTile
              key={item.id}
              title={item}
              isPhone={isPhone}
              rankPrefix={idx + 4}
              onSelect={() => onSelectTitle(item)}
            />
          ))}
        </div>
      </section>

      {/* =====================================================================
          SECTION 6: 热门综艺精选 & 高分纪录片 (Discover Genre 10764 / 99)
          ===================================================================== */}
      <div className={`grid gap-8 ${isPhone ? 'grid-cols-1' : 'grid-cols-2'}`}>
        <section aria-label="热门综艺精选">
          <DramaSectionHeader
            icon={<Flame className="h-4.5 w-4.5 text-[var(--accent)]" />}
            title="热门综艺精选"
            subtitle="音乐现场 · 慢旅真人秀 · 喜剧舞台"
            isPhone={isPhone}
            actionLabel="全部综艺"
            onAction={() =>
              openIndexWith({ label: '热门综艺索引', category: '综艺', sortBy: 'popular' })
            }
          />
          <div className="grid grid-cols-2 gap-3.5">
            {varietyShows.map((item) => (
              <DramaWideCard key={item.id} title={item} onSelect={() => onSelectTitle(item)} />
            ))}
          </div>
        </section>

        <section aria-label="高分纪录片">
          <DramaSectionHeader
            icon={<Sparkles className="h-4.5 w-4.5 text-[var(--accent)]" />}
            title="高分纪录片"
            subtitle="4K 自然生态 · 深海极境 · 历史人文"
            isPhone={isPhone}
            actionLabel="全部纪录片"
            onAction={() =>
              openIndexWith({ label: '高分纪录片索引', category: '纪录片', sortBy: 'rating' })
            }
          />
          <div className="grid grid-cols-2 gap-3.5">
            {documentaries.map((item) => (
              <DramaWideCard key={item.id} title={item} onSelect={() => onSelectTitle(item)} />
            ))}
          </div>
        </section>
      </div>

      {/* =====================================================================
          SECTION 7: 即将上映 · 院线前瞻 (GET /movie/upcoming)
          ===================================================================== */}
      <section aria-label="即将上映">
        <DramaSectionHeader
          icon={<CalendarClock className="h-4.5 w-4.5 text-[var(--accent)]" />}
          title="即将上映 · 院线前瞻"
          subtitle="TMDB Upcoming · 近期定档与最受期待大片"
          isPhone={isPhone}
          actionLabel="按最新浏览"
          onAction={() =>
            openIndexWith({ label: '最新与即将上映', category: '电影', sortBy: 'newest' })
          }
        />
        <div className={`grid gap-3.5 ${isPhone ? 'grid-cols-2' : 'grid-cols-4'}`}>
          {upcomingDrama.map((item) => (
            <button
              key={item.id}
              type="button"
              onClick={() => onSelectTitle(item)}
              className="group overflow-hidden rounded-[18px] border border-[var(--hairline)] bg-[var(--surface-elevated)] text-left transition-all hover:-translate-y-0.5 hover:border-[var(--accent)]/45 hover:shadow-md"
            >
              <div className="relative aspect-[16/9] w-full overflow-hidden bg-[var(--surface-subtle)]">
                <img
                  src={ART_URL[item.bd]}
                  alt={item.t}
                  referrerPolicy="no-referrer"
                  className="h-full w-full object-cover transition-transform duration-400 group-hover:scale-105"
                />
                <div className="absolute inset-0 bg-gradient-to-t from-black/75 via-transparent to-transparent" />
                <div className="absolute right-2.5 bottom-2 left-2.5 flex items-center justify-between text-[11px] font-semibold text-white tabular-nums">
                  <span className="text-[#6ccff6]">{item.releaseDate ?? item.year}</span>
                  <span>{item.status ?? '即将上映'}</span>
                </div>
              </div>
              <div className="p-3">
                <h3 className="truncate text-[14px] font-bold text-[var(--ink-1)] group-hover:text-[var(--accent)]">
                  {item.t}
                </h3>
                <div className="mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">
                  {item.region} · {item.genre}
                </div>
              </div>
            </button>
          ))}
        </div>
      </section>
    </div>
  );
}

function DramaSectionHeader({
  icon,
  title,
  subtitle,
  isPhone,
  actionLabel,
  onAction,
}: {
  icon: React.ReactNode;
  title: string;
  subtitle: string;
  isPhone: boolean;
  actionLabel?: string;
  onAction?: () => void;
}) {
  return (
    <div className="mb-3.5 flex items-baseline justify-between gap-3">
      <div className="flex min-w-0 items-baseline gap-2">
        <span className="shrink-0 translate-y-0.5">{icon}</span>
        <h2
          className={`truncate font-extrabold tracking-[-0.02em] text-[var(--ink-1)] ${
            isPhone ? 'text-[17px]' : 'text-[20px]'
          }`}
        >
          {title}
        </h2>
        {!isPhone && (
          <span className="truncate text-[12.5px] text-[var(--ink-3)]">{subtitle}</span>
        )}
      </div>
      {actionLabel && onAction && (
        <button
          type="button"
          onClick={onAction}
          className="inline-flex shrink-0 items-center gap-0.5 text-[12.5px] font-semibold text-[var(--accent)] hover:underline whitespace-nowrap"
        >
          <span>{actionLabel}</span>
          <ChevronRight className="h-3.5 w-3.5" />
        </button>
      )}
    </div>
  );
}

function DramaPosterTile({
  title,
  isPhone,
  rankPrefix,
  onSelect,
}: {
  title: TitleItem;
  isPhone: boolean;
  rankPrefix?: number;
  onSelect: () => void;
}) {
  return (
    <button type="button" onClick={onSelect} className="group text-left">
      <div className="relative aspect-[2/3] overflow-hidden rounded-[13px] border border-[var(--hairline)] bg-[var(--surface-subtle)] shadow-[0_6px_18px_-8px_rgba(17,19,26,0.16)] transition-transform duration-200 group-hover:-translate-y-1">
        <img
          src={ART_URL[title.po]}
          alt={title.t}
          referrerPolicy="no-referrer"
          className="h-full w-full object-cover transition-transform duration-400 group-hover:scale-[1.04]"
        />
        {rankPrefix !== undefined && (
          <span className="font-editorial-num absolute top-2 left-2 rounded-md bg-black/72 px-1.5 py-0.5 text-[11px] font-extrabold text-[#6ccff6] tabular-nums backdrop-blur-xs">
            #{String(rankPrefix).padStart(2, '0')}
          </span>
        )}
      </div>
      <div
        className={`mt-2 truncate font-bold text-[var(--ink-1)] transition-colors group-hover:text-[var(--accent)] ${
          isPhone ? 'text-[12.5px]' : 'text-[13.5px]'
        }`}
      >
        {title.t}
      </div>
      <div
        className={`mt-0.5 truncate text-[var(--ink-3)] tabular-nums ${
          isPhone ? 'text-[10.5px]' : 'text-[11.5px]'
        }`}
      >
        {formatDramaMeta(title)}
      </div>
    </button>
  );
}

function DramaWideCard({
  title,
  onSelect,
}: {
  title: TitleItem;
  onSelect: () => void;
}) {
  return (
    <button
      type="button"
      onClick={onSelect}
      className="group overflow-hidden rounded-[16px] border border-[var(--hairline)] bg-[var(--surface-elevated)] text-left transition-all hover:-translate-y-0.5 hover:border-[var(--accent)]/45 hover:shadow-md"
    >
      <div className="relative aspect-[16/10] w-full overflow-hidden bg-[var(--surface-subtle)]">
        <img
          src={ART_URL[title.bd]}
          alt={title.t}
          referrerPolicy="no-referrer"
          className="h-full w-full object-cover transition-transform duration-400 group-hover:scale-105"
        />
        <div className="absolute right-2 bottom-2 rounded-md bg-black/72 px-2 py-0.5 text-[11px] font-bold text-[#6ccff6] tabular-nums backdrop-blur-xs">
          ★ {title.score}
        </div>
      </div>
      <div className="p-3">
        <div className="truncate text-[13.5px] font-bold text-[var(--ink-1)] group-hover:text-[var(--accent)]">
          {title.t}
        </div>
        <div className="mt-0.5 truncate text-[11.5px] text-[var(--ink-3)] tabular-nums">
          {title.year} · {title.genre}
        </div>
      </div>
    </button>
  );
}
