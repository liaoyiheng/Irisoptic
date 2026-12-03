import { useEffect, useMemo, useState } from 'react';
import {
  CalendarDays,
  ChevronLeft,
  ChevronRight,
  Clock,
  Compass,
  Film,
  Flame,
  Heart,
  Search,
  Sparkles,
  Star,
  Trophy,
} from 'lucide-react';
import { ART_URL } from '../../data/catalog';
import {
  bangumiToTitleItem,
  buildWeeklyCalendarColumns,
  filterBangumiSubjects,
  formatBangumiCount,
  getAnimeMovies,
  getChineseAnime,
  getCurrentWeekDates,
  getRecommendedAnime,
  getSeasonalHotAnime,
  getSpotlightAnime,
  getTodayBangumiWeekday,
  getTopRankedAnime,
  getUpcomingAnime,
  type BangumiHubMode,
  type BangumiSortKey,
  type BangumiSubject,
  type BangumiWeekday,
} from '../../lib/bangumiLogic';
import type { TitleItem } from '../../lib/tvboxLogic';
import type { PlatformId, ThemeMode } from '../StageBar';
import {
  LibraryFilterBar,
  type CategoryTabDef,
  type FilterGroupDef,
} from './LibraryFilterBar';

interface BangumiHubViewProps {
  subjects: BangumiSubject[];
  platform: PlatformId;
  theme?: ThemeMode;
  favorites?: Set<string>;
  onToggleFavorite?: (id: string) => void;
  onSearchSources?: (query: string, anchorTitle?: TitleItem | null) => void;
  onNotify?: (msg: string) => void;
  requestedTag?: string | null;
  onClearRequestedTag?: () => void;
  onSelectSubject: (subject: BangumiSubject) => void;
}

const INDEX_MODE_TABS: CategoryTabDef[] = [
  { id: '全部动画', name: '全部动画' },
  { id: 'TV', name: 'TV' },
  { id: '剧场版', name: '剧场版' },
  { id: 'WEB', name: 'WEB' },
  { id: 'OVA', name: 'OVA' },
  { id: '国创', name: '国创' },
  { id: '高分榜', name: '高分榜' },
];

const BANGUMI_FILTER_GROUPS: FilterGroupDef[] = [
  {
    key: 'season',
    name: '季度',
    defaultValue: '全部',
    options: [
      { value: '全部', label: '全部季度' },
      { value: '2026年4月', label: '2026 年 4 月春番' },
      { value: '即将开播', label: '下季前瞻 · 即将开播' },
      { value: '2026年1月', label: '2026 年 1 月冬番' },
      { value: '2025年10月', label: '2025 年 10 月秋番' },
      { value: '2025年', label: '2025 年' },
      { value: '2024年', label: '2024 年' },
      { value: '经典', label: '经典殿堂' },
    ],
  },
  {
    key: 'tag',
    name: '标签',
    defaultValue: '全部',
    options: [
      { value: '全部', label: '全部标签' },
      { value: '原创', label: '原创' },
      { value: '漫改', label: '漫改' },
      { value: '轻改', label: '轻改' },
      { value: '科幻', label: '科幻' },
      { value: '奇幻', label: '奇幻' },
      { value: '悬疑', label: '悬疑' },
      { value: '日常', label: '日常' },
      { value: '治愈', label: '治愈' },
      { value: '热血', label: '热血' },
      { value: '恋爱', label: '恋爱' },
      { value: '音乐', label: '音乐' },
      { value: '国创', label: '国创' },
    ],
  },
  {
    key: 'sort',
    name: '排序',
    defaultValue: 'heat',
    options: [
      { value: 'heat', label: '热度优先' },
      { value: 'rank', label: 'Bangumi 排名' },
      { value: 'score', label: '高分优先' },
      { value: 'newest', label: '最新开播' },
    ],
  },
];

const TOPIC_DECK: Array<{
  tag: string;
  label: string;
  sub: string;
  cardClass: string;
  accentText: string;
}> = [
  { tag: '原创', label: '原创神回', sub: '脑洞与作画拉满', cardClass: 'bg-[#fff2f6] dark:bg-[#f43f7d]/14 border-[#f43f7d]/18', accentText: 'text-[#e11d64] dark:text-[#ff7aa8]' },
  { tag: '热血', label: '高燃热血', sub: '战斗作画名场面', cardClass: 'bg-[#fff7ed] dark:bg-[#f97316]/14 border-[#f97316]/18', accentText: 'text-[#ea580c] dark:text-[#fb923c]' },
  { tag: '奇幻', label: '奇幻冒险', sub: '异世界与宏大设定', cardClass: 'bg-[#f0f9ff] dark:bg-[#0ea5e9]/14 border-[#0ea5e9]/18', accentText: 'text-[#0284c7] dark:text-[#38bdf8]' },
  { tag: '科幻', label: '科幻未来', sub: '星际、机甲与赛博', cardClass: 'bg-[#eef2ff] dark:bg-[#6366f1]/14 border-[#6366f1]/18', accentText: 'text-[#4f46e5] dark:text-[#818cf8]' },
  { tag: '治愈', label: '治愈日常', sub: '下班放学轻松看', cardClass: 'bg-[#ecfdf5] dark:bg-[#10b981]/14 border-[#10b981]/18', accentText: 'text-[#059669] dark:text-[#34d399]' },
  { tag: '悬疑', label: '悬疑推理', sub: '高能反转不断', cardClass: 'bg-[#faf5ff] dark:bg-[#a855f7]/14 border-[#a855f7]/18', accentText: 'text-[#9333ea] dark:text-[#c084fc]' },
  { tag: '恋爱', label: '青春恋爱', sub: '心动与夏日告白', cardClass: 'bg-[#fdf2f8] dark:bg-[#ec4899]/14 border-[#ec4899]/18', accentText: 'text-[#db2777] dark:text-[#f472b6]' },
  { tag: '音乐', label: '少女乐队', sub: 'Live 与灵魂原声', cardClass: 'bg-[#fefce8] dark:bg-[#eab308]/14 border-[#eab308]/22', accentText: 'text-[#ca8a04] dark:text-[#facc15]' },
  { tag: '漫改', label: '漫改大作', sub: '人气原作动画化', cardClass: 'bg-[#f0fdfa] dark:bg-[#14b8a6]/14 border-[#14b8a6]/18', accentText: 'text-[#0d9488] dark:text-[#2dd4bf]' },
  { tag: '国创', label: '国创精选', sub: '东方美学与国风', cardClass: 'bg-[#fff1f2] dark:bg-[#e11d48]/14 border-[#e11d48]/18', accentText: 'text-[#e11d48] dark:text-[#fb7185]' },
];

/**
 * Bangumi Anime Aggregation Hub (追番频道):
 * Pure public Bangumi API discovery hub — zero fake personal progress/watchlist data.
 * Styled with Irisoptic's youthful ACG Pop-Prism aesthetic (Sakura-Coral + Sky-Cyan + Japanese halftone editorial rhythm)
 * so it feels distinctly vibrant, young, and anime-native compared to the serious Drama catalog.
 */
export function BangumiHubView({
  subjects,
  platform,
  theme = 'dark',
  favorites,
  onToggleFavorite,
  onSearchSources,
  onNotify,
  requestedTag,
  onClearRequestedTag,
  onSelectSubject,
}: BangumiHubViewProps) {
  const isTV = platform === 'tv';
  const isDarkTV = isTV && theme === 'dark';
  const isPhone = platform === 'phone';
  const isDesktop = platform === 'desktop';
  void isDesktop;

  const weekDays = useMemo(() => getCurrentWeekDates(), []);
  const todayWeekday = useMemo(
    () => weekDays.find((d) => d.isToday)?.id ?? getTodayBangumiWeekday(),
    [weekDays]
  );

  // Page view: 'discover' (default aggregation hub) or 'index' (full filterable catalog)
  const [pageView, setPageView] = useState<'discover' | 'index'>('discover');
  const [indexContextLabel, setIndexContextLabel] = useState<string>('全部番剧索引');

  // Spotlight carousel index (0..4)
  const [spotlightIdx, setSpotlightIdx] = useState(0);

  // Broadcast calendar state (pure GET /calendar, default today + toggle full week)
  const [selectedWeekday, setSelectedWeekday] = useState<BangumiWeekday>(todayWeekday);
  const [calendarExpanded, setCalendarExpanded] = useState(false);

  // Full Index filter state
  const [mode, setMode] = useState<BangumiHubMode>('全部动画');
  const [season, setSeason] = useState<string>('全部');
  const [tag, setTag] = useState<string>('全部');
  const [sort, setSort] = useState<BangumiSortKey>('heat');

  const openIndexWith = (opts: {
    label?: string;
    mode?: BangumiHubMode;
    season?: string;
    tag?: string;
    sort?: BangumiSortKey;
  }) => {
    setMode(opts.mode ?? '全部动画');
    setSeason(opts.season ?? '全部');
    setTag(opts.tag ?? '全部');
    setSort(opts.sort ?? 'heat');
    setIndexContextLabel(opts.label ?? '全部番剧索引');
    setPageView('index');
  };

  useEffect(() => {
    if (requestedTag) {
      openIndexWith({
        label: `标签 · ${requestedTag}`,
        mode: requestedTag === '国创' ? '国创' : '全部动画',
        tag: requestedTag,
        sort: 'heat',
      });
      onClearRequestedTag?.();
    }
  }, [requestedTag, onClearRequestedTag]);

  // Aggregation shelves (100% derived from public Bangumi fields)
  const spotlightList = useMemo(() => getSpotlightAnime(subjects, 5), [subjects]);
  const activeSpotlight = spotlightList[spotlightIdx % Math.max(1, spotlightList.length)] ?? subjects[0];

  const weeklyColumns = useMemo(
    () => buildWeeklyCalendarColumns(subjects, 'CST'),
    [subjects]
  );
  const selectedDayColumn = useMemo(
    () => weeklyColumns.find((c) => c.day.id === selectedWeekday) ?? weeklyColumns[0],
    [weeklyColumns, selectedWeekday]
  );

  const seasonalHot = useMemo(() => getSeasonalHotAnime(subjects, 8), [subjects]);
  const recommended = useMemo(() => getRecommendedAnime(subjects, 6), [subjects]);
  const animeMovies = useMemo(() => getAnimeMovies(subjects, 4), [subjects]);
  const chineseAnime = useMemo(() => getChineseAnime(subjects, 6), [subjects]);
  const topRanked = useMemo(() => getTopRankedAnime(subjects, 9), [subjects]);
  const upcomingAnime = useMemo(() => getUpcomingAnime(subjects, 4), [subjects]);

  const filteredIndex = useMemo(
    () => filterBangumiSubjects(subjects, { mode, season, tag, sort }),
    [subjects, mode, season, tag, sort]
  );

  const handleQuickSearch = (subject: BangumiSubject) => {
    if (onSearchSources) {
      onSearchSources(subject.name_cn, bangumiToTitleItem(subject));
    } else {
      onSelectSubject(subject);
    }
  };

  const handleFavorite = (subject: BangumiSubject) => {
    const key = `bgm-${subject.id}`;
    onToggleFavorite?.(key);
    if (!onToggleFavorite) {
      onNotify?.(`已收藏《${subject.name_cn}》到片单`);
    }
  };

  const isFav = (subject: BangumiSubject) => Boolean(favorites?.has(`bgm-${subject.id}`));

  // =========================================================================
  // SUB-VIEW: 全部番剧索引 (Full Bangumi Multi-Filter Index — Decision 3.A)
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
              className={`inline-flex shrink-0 items-center gap-1 rounded-full font-semibold whitespace-nowrap transition-colors ${
                isDarkTV
                  ? 'border border-white/18 bg-white/10 px-4 py-2 text-[13.5px] text-white hover:bg-white/16'
                  : 'border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-3.5 py-1.5 text-[12.5px] text-[var(--ink-1)] hover:border-[var(--acg-pink)] hover:text-[var(--acg-pink)]'
              }`}
            >
              <ChevronLeft className="h-4 w-4" />
              <span>返回追番</span>
            </button>
            <h1
              className={`truncate font-bold tracking-[-0.02em] ${
                isTV
                  ? `text-[22px] ${isDarkTV ? 'text-white' : 'text-[var(--ink-1)]'}`
                  : isPhone
                    ? 'text-[16px] text-[var(--ink-1)]'
                    : 'text-[19px] text-[var(--ink-1)]'
              }`}
            >
              {indexContextLabel}
            </h1>
          </div>
          <span
            className={`shrink-0 text-[12px] tabular-nums whitespace-nowrap ${
              isDarkTV ? 'text-white/55' : 'text-[var(--ink-3)]'
            }`}
          >
            Bangumi 番剧库
          </span>
        </div>

        <LibraryFilterBar
          categories={INDEX_MODE_TABS}
          selectedCategory={mode}
          onSelectCategory={(id) => setMode(id as BangumiHubMode)}
          filterGroups={BANGUMI_FILTER_GROUPS}
          selectedFilters={{ season, tag, sort }}
          onSelectFilter={(key, value) => {
            if (key === 'season') setSeason(value);
            if (key === 'tag') setTag(value);
            if (key === 'sort') setSort(value as BangumiSortKey);
          }}
          onResetFilters={() => {
            setMode('全部动画');
            setSeason('全部');
            setTag('全部');
            setSort('heat');
            setIndexContextLabel('全部番剧索引');
          }}
          totalCount={filteredIndex.length}
          compact={isPhone}
        />

        {filteredIndex.length === 0 ? (
          <div
            className={`mt-10 rounded-[20px] border p-10 text-center ${
              isDarkTV
                ? 'border-white/10 bg-white/[0.04] text-white/70'
                : 'border-[var(--hairline)] bg-[var(--surface-elevated)] text-[var(--ink-2)]'
            }`}
          >
            <p className="text-[14px] font-semibold">当前筛选条件下暂无匹配番剧</p>
            <button
              type="button"
              onClick={() => {
                setMode('全部动画');
                setSeason('全部');
                setTag('全部');
                setSort('heat');
              }}
              className="acg-btn-primary mt-4 rounded-full px-5 py-2 text-[12.5px] font-semibold"
            >
              重置全部筛选
            </button>
          </div>
        ) : (
          <div className={`mt-5 ${gridClass}`}>
            {filteredIndex.map((item, idx) => (
              <AnimePosterTile
                key={item.id}
                subject={item}
                isDarkTV={isDarkTV}
                isPhone={isPhone}
                rankPrefix={mode === '高分榜' ? idx + 1 : undefined}
                onSelect={() => onSelectSubject(item)}
              />
            ))}
          </div>
        )}
      </div>
    );
  }

  // =========================================================================
  // MAIN VIEW: 「追番」年轻二次元聚合发现频道 (Aggregation Hub)
  // =========================================================================
  const containerPad = isTV
    ? 'px-14 pt-5 pb-16 space-y-11'
    : isPhone
      ? 'px-4 pt-11 pb-28 space-y-7'
      : 'px-9 pt-[72px] pb-14 space-y-10';

  const headingText = isDarkTV ? 'text-white' : 'text-[var(--ink-1)]';
  const subText = isDarkTV ? 'text-white/58' : 'text-[var(--ink-3)]';

  return (
    <div className={containerPad}>
      {/* =====================================================================
          SECTION 1: 当季精选主推 SPOTLIGHT STAGE (Decision 1.A + 3.A)
          ===================================================================== */}
      {activeSpotlight && (
        <section
          aria-label="当季精选主推"
          className={`relative overflow-hidden rounded-[26px] border ${
            isDarkTV
              ? 'border-white/14 bg-[#121521]'
              : 'border-[var(--acg-border)] bg-[var(--acg-surface)] shadow-[0_14px_38px_-18px_rgba(244,63,125,0.18)]'
          }`}
        >
          {/* Ambient Blurred Cover Aura + Subtle Halftone Magazine Texture */}
          <div aria-hidden="true" className="pointer-events-none absolute inset-0 overflow-hidden">
            <img
              src={ART_URL[activeSpotlight.cover]}
              alt=""
              referrerPolicy="no-referrer"
              className={`h-full w-full scale-125 object-cover blur-3xl transition-all duration-500 ${
                isDarkTV ? 'opacity-36' : 'opacity-22 dark:opacity-34'
              }`}
            />
            <div
              className="absolute inset-0"
              style={{
                background: isDarkTV
                  ? 'linear-gradient(110deg, rgba(11,14,24,0.92) 0%, rgba(16,20,34,0.74) 55%, rgba(244,63,125,0.16) 100%)'
                  : 'linear-gradient(115deg, color-mix(in srgb, var(--acg-surface) 94%, transparent) 0%, color-mix(in srgb, var(--acg-surface) 80%, transparent) 52%, color-mix(in srgb, var(--acg-pink) 11%, transparent) 100%)',
              }}
            />
            <div
              className={`acg-halftone absolute inset-0 ${
                isDarkTV ? 'text-white/[0.04]' : 'text-[#f43f7d]/[0.055] dark:text-white/[0.045]'
              }`}
            />
          </div>

          <div
            className={`relative z-10 ${
              isPhone ? 'p-4' : isTV ? 'px-9 py-7' : 'px-8 py-6'
            }`}
          >
            {/* Top Utility Strip: Kicker on Left + 全部番剧索引 › on Right (Decision 3.A) */}
            <div className="mb-4 flex items-center justify-between gap-3">
              <div className="flex min-w-0 items-center gap-2">
                <Sparkles className="h-4 w-4 shrink-0 text-[var(--acg-pink)]" />
                <span
                  className={`truncate text-[12.5px] font-bold tracking-[0.02em] whitespace-nowrap ${
                    isDarkTV ? 'text-[#ff85b3]' : 'text-[var(--acg-pink)]'
                  }`}
                >
                  {isPhone ? '2026 春番主推' : '2026 春季新番 · 本周人气主推'}
                </span>
                {!isPhone && (
                  <span className={`text-[12px] ${subText}`}>
                    · 基于 Bangumi 全站热度与口碑自动甄选
                  </span>
                )}
              </div>

              <button
                type="button"
                onClick={() => openIndexWith({ label: '全部番剧索引', mode: '全部动画', sort: 'heat' })}
                className={`inline-flex shrink-0 items-center gap-1 rounded-full font-semibold whitespace-nowrap transition-all ${
                  isDarkTV
                    ? 'border border-white/18 bg-white/10 px-4 py-1.5 text-[13px] text-white hover:bg-white/18'
                    : 'border border-[var(--hairline-strong)] bg-[var(--surface-elevated)]/85 px-3.5 py-1.5 text-[12.5px] text-[var(--ink-1)] backdrop-blur-md hover:border-[var(--acg-pink)] hover:text-[var(--acg-pink)]'
                }`}
              >
                <Compass className="h-3.5 w-3.5 text-[var(--acg-pink)]" />
                <span>全部番剧索引</span>
                <ChevronRight className="h-3.5 w-3.5" />
              </button>
            </div>

            {/* Asymmetric Anime Magazine Hero Content */}
            {isPhone ? (
              <div className="space-y-3.5">
                <div className="flex items-start gap-3.5">
                  <button
                    type="button"
                    onClick={() => onSelectSubject(activeSpotlight)}
                    className="relative h-[138px] w-[96px] shrink-0 overflow-hidden rounded-[14px] shadow-lg ring-1 ring-black/10 dark:ring-white/15"
                  >
                    <img
                      src={ART_URL[activeSpotlight.cover]}
                      alt={activeSpotlight.name_cn}
                      referrerPolicy="no-referrer"
                      className="h-full w-full object-cover"
                    />
                  </button>
                  <div className="min-w-0 flex-1 pt-0.5">
                    <button
                      type="button"
                      onClick={() => onSelectSubject(activeSpotlight)}
                      className="block text-left"
                    >
                      <h1 className="line-clamp-2 text-[20px] leading-[1.2] font-extrabold tracking-[-0.02em] text-[var(--ink-1)]">
                        {activeSpotlight.name_cn}
                      </h1>
                    </button>
                    <div className="mt-1 truncate text-[11.5px] text-[var(--ink-3)]">
                      {activeSpotlight.name}
                    </div>
                    <div className="mt-2 flex flex-wrap items-center gap-x-2 gap-y-1 text-[12px] font-semibold tabular-nums">
                      <span className="inline-flex items-center gap-1 text-[var(--acg-pink)]">
                        <Star className="h-3.5 w-3.5 fill-current" />
                        {activeSpotlight.rating.score.toFixed(1)}
                      </span>
                      <span className="text-[var(--ink-3)]">·</span>
                      <span className="text-[var(--acg-sky)]">#{activeSpotlight.rating.rank}</span>
                      <span className="text-[var(--ink-3)]">·</span>
                      <span className="text-[var(--ink-2)]">
                        {formatBangumiCount(activeSpotlight.collection.doing)}人在看
                      </span>
                    </div>
                    <p className="mt-2 line-clamp-2 text-[12px] leading-[1.55] text-[var(--ink-2)]">
                      {activeSpotlight.summary}
                    </p>
                  </div>
                </div>

                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => handleQuickSearch(activeSpotlight)}
                    className="acg-btn-primary flex h-10 flex-1 items-center justify-center gap-1.5 rounded-full text-[13px] font-bold whitespace-nowrap"
                  >
                    <Search className="h-3.5 w-3.5" />
                    <span>全站搜片源</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => onSelectSubject(activeSpotlight)}
                    className="flex h-10 items-center justify-center rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-4 text-[12.5px] font-semibold text-[var(--ink-1)] whitespace-nowrap"
                  >
                    番剧档案
                  </button>
                  <button
                    type="button"
                    onClick={() => handleFavorite(activeSpotlight)}
                    aria-label={isFav(activeSpotlight) ? '取消收藏' : '收藏'}
                    className={`flex h-10 w-10 shrink-0 items-center justify-center rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] ${
                      isFav(activeSpotlight) ? 'text-[var(--acg-pink)]' : 'text-[var(--ink-2)]'
                    }`}
                  >
                    <Heart className={`h-4 w-4 ${isFav(activeSpotlight) ? 'fill-current' : ''}`} />
                  </button>
                </div>

                {/* Mobile 5-item quick switcher */}
                <div className="flex items-center justify-between pt-0.5">
                  <div className="flex items-center gap-1.5">
                    {spotlightList.map((s, idx) => {
                      const active = idx === spotlightIdx;
                      return (
                        <button
                          key={s.id}
                          type="button"
                          onClick={() => setSpotlightIdx(idx)}
                          aria-label={`切换到 ${s.name_cn}`}
                          className={`h-2 rounded-full transition-all ${
                            active
                              ? 'w-7 bg-[var(--acg-pink)]'
                              : 'w-2 bg-[var(--ink-3)]/35 hover:bg-[var(--ink-3)]/60'
                          }`}
                        />
                      );
                    })}
                  </div>
                  <span className="text-[11px] font-medium text-[var(--ink-3)] tabular-nums">
                    0{spotlightIdx + 1} / 0{spotlightList.length}
                  </span>
                </div>
              </div>
            ) : (
              /* Desktop & TV Editorial Split Stage */
              <div className="flex items-center justify-between gap-8">
                {/* Left Column: Typography, Unboxed Metadata & Kinetic CTAs */}
                <div className="min-w-0 flex-1">
                  <div className="flex items-baseline gap-3">
                    <span className="font-editorial-num text-[14px] font-extrabold tracking-tight text-[var(--acg-pink)] tabular-nums">
                      0{spotlightIdx + 1}
                    </span>
                    <span className={`text-[12.5px] font-medium ${subText}`}>
                      {activeSpotlight.studio} · {activeSpotlight.platform} · 更新至第 {activeSpotlight.airedEpisodes} 话
                    </span>
                  </div>

                  <button
                    type="button"
                    onClick={() => onSelectSubject(activeSpotlight)}
                    className="group mt-1.5 block text-left"
                  >
                    <h1
                      className={`font-cinema-title max-w-2xl text-balance font-extrabold tracking-[-0.03em] transition-colors group-hover:text-[var(--acg-pink)] ${
                        isTV
                          ? `text-[40px] leading-[1.12] ${isDarkTV ? 'text-white' : 'text-[var(--ink-1)]'}`
                          : 'text-[34px] leading-[1.14] text-[var(--ink-1)]'
                      }`}
                    >
                      {activeSpotlight.name_cn}
                    </h1>
                  </button>

                  <p className={`mt-1 truncate text-[13.5px] ${subText}`}>{activeSpotlight.name}</p>

                  {/* Unboxed High-Contrast Metrics Row (Zero-Pill Discipline) */}
                  <div className="mt-3 flex flex-wrap items-center gap-x-3 gap-y-1 text-[13.5px] font-semibold tabular-nums">
                    <span className="inline-flex items-center gap-1.5 text-[18px] font-extrabold text-[var(--acg-pink)]">
                      <Star className="h-4 w-4 fill-current" />
                      {activeSpotlight.rating.score.toFixed(1)}
                    </span>
                    <span className={subText}>({formatBangumiCount(activeSpotlight.rating.total)}人评分)</span>
                    <span className={subText} aria-hidden="true">·</span>
                    <span className="font-bold text-[var(--acg-sky)]">
                      Bangumi #{activeSpotlight.rating.rank}
                    </span>
                    <span className={subText} aria-hidden="true">·</span>
                    <span className={isDarkTV ? 'text-white/85' : 'text-[var(--ink-2)]'}>
                      全站 {formatBangumiCount(activeSpotlight.collection.doing)} 人在看
                    </span>
                  </div>

                  <p
                    className={`mt-3 line-clamp-2 max-w-[60ch] text-[14px] leading-[1.65] ${
                      isDarkTV ? 'text-white/78' : 'text-[var(--ink-2)]'
                    }`}
                  >
                    {activeSpotlight.summary}
                  </p>

                  {/* Interactive Clickable Community Topic Links */}
                  <div className="mt-3 flex flex-wrap items-center gap-x-3 gap-y-1 text-[12.5px]">
                    {activeSpotlight.tags.slice(0, 5).map((t) => (
                      <button
                        key={t.name}
                        type="button"
                        onClick={() =>
                          openIndexWith({
                            label: `标签 · ${t.name}`,
                            tag: t.name,
                            sort: 'heat',
                          })
                        }
                        className={`font-medium transition-colors whitespace-nowrap ${
                          isDarkTV
                            ? 'text-white/68 hover:text-[#ff85b3]'
                            : 'text-[var(--ink-3)] hover:text-[var(--acg-pink)]'
                        }`}
                      >
                        #{t.name}
                      </button>
                    ))}
                  </div>

                  {/* Primary Action Row */}
                  <div className="mt-5 flex flex-wrap items-center gap-2.5">
                    <button
                      type="button"
                      onClick={() => handleQuickSearch(activeSpotlight)}
                      className="acg-btn-primary inline-flex h-10.5 items-center gap-2 rounded-full px-6 text-[13.5px] font-bold whitespace-nowrap"
                    >
                      <Search className="h-4 w-4" />
                      <span>立即搜源播放</span>
                    </button>

                    <button
                      type="button"
                      onClick={() => onSelectSubject(activeSpotlight)}
                      className={`inline-flex h-10.5 items-center gap-1.5 rounded-full px-5 text-[13.5px] font-semibold whitespace-nowrap transition-colors ${
                        isDarkTV
                          ? 'border border-white/20 bg-white/10 text-white hover:bg-white/18'
                          : 'border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] text-[var(--ink-1)] hover:border-[var(--acg-pink)] hover:text-[var(--acg-pink)]'
                      }`}
                    >
                      <span>查看番剧档案</span>
                    </button>

                    <button
                      type="button"
                      onClick={() => handleFavorite(activeSpotlight)}
                      aria-label={isFav(activeSpotlight) ? '取消收藏' : '收藏到片单'}
                      className={`inline-flex h-10.5 w-10.5 items-center justify-center rounded-full border transition-colors ${
                        isDarkTV
                          ? 'border-white/20 bg-white/10 hover:bg-white/18'
                          : 'border-[var(--hairline-strong)] bg-[var(--surface-elevated)] hover:border-[var(--acg-pink)]'
                      } ${isFav(activeSpotlight) ? 'text-[var(--acg-pink)]' : isDarkTV ? 'text-white/80' : 'text-[var(--ink-2)]'}`}
                    >
                      <Heart className={`h-4 w-4 ${isFav(activeSpotlight) ? 'fill-current' : ''}`} />
                    </button>
                  </div>
                </div>

                {/* Right Column: Crisp Framed Key Visual + 5-Thumb Switcher Deck */}
                <div className="flex shrink-0 items-center gap-4">
                  <button
                    type="button"
                    onClick={() => onSelectSubject(activeSpotlight)}
                    className={`acg-poster-lift group relative overflow-hidden rounded-[18px] shadow-[0_20px_42px_-12px_rgba(17,19,26,0.34)] ring-2 ring-white/80 dark:ring-white/20 ${
                      isTV ? 'h-[246px] w-[172px]' : 'h-[222px] w-[156px]'
                    }`}
                  >
                    <img
                      src={ART_URL[activeSpotlight.cover]}
                      alt={activeSpotlight.name_cn}
                      referrerPolicy="no-referrer"
                      className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                    />
                  </button>

                  {/* Vertical 5-Poster Quick Selector Deck */}
                  <div className="flex flex-col gap-2" role="tablist" aria-label="切换当季主推番剧">
                    {spotlightList.map((item, idx) => {
                      const active = idx === spotlightIdx;
                      return (
                        <button
                          key={item.id}
                          type="button"
                          role="tab"
                          aria-selected={active}
                          onClick={() => setSpotlightIdx(idx)}
                          className={`group flex w-[186px] items-center gap-2.5 rounded-[12px] p-1.5 text-left transition-all ${
                            active
                              ? isDarkTV
                                ? 'bg-white/16 ring-1 ring-[#ff6b9e]/70'
                                : 'bg-[var(--surface-elevated)] shadow-sm ring-1 ring-[var(--acg-pink)]/55'
                              : isDarkTV
                                ? 'bg-white/[0.04] hover:bg-white/[0.10]'
                                : 'bg-[var(--surface-elevated)]/55 hover:bg-[var(--surface-elevated)]'
                          }`}
                        >
                          <img
                            src={ART_URL[item.cover]}
                            alt={item.name_cn}
                            referrerPolicy="no-referrer"
                            className="h-9 w-7 shrink-0 rounded-[6px] object-cover"
                          />
                          <div className="min-w-0 flex-1">
                            <div
                              className={`truncate text-[12px] font-bold ${
                                active
                                  ? 'text-[var(--acg-pink)]'
                                  : isDarkTV
                                    ? 'text-white/88'
                                    : 'text-[var(--ink-1)]'
                              }`}
                            >
                              {item.name_cn}
                            </div>
                            <div className={`truncate text-[10.5px] tabular-nums ${subText}`}>
                              ★ {item.rating.score.toFixed(1)} · {formatBangumiCount(item.collection.doing)}在看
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
          SECTION 2: 每日放送日历 (GET /calendar — Today-First + 7-Day Matrix)
          ===================================================================== */}
      <section aria-label="每日放送日历">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-baseline gap-2.5">
            <CalendarDays className="h-4.5 w-4.5 shrink-0 translate-y-0.5 text-[var(--acg-pink)]" />
            <h2 className={`text-[20px] font-extrabold tracking-[-0.02em] ${headingText}`}>
              每日放送日历
            </h2>
            {!isPhone && (
              <span className={`text-[12.5px] ${subText}`}>
                Bangumi 当季连载周表 · 按星期同步更新
              </span>
            )}
          </div>

          <div
            className={`inline-flex items-center rounded-full p-1 ${
              isDarkTV ? 'bg-white/10' : 'bg-[var(--surface-subtle)]'
            }`}
          >
            <button
              type="button"
              onClick={() => setCalendarExpanded(false)}
              className={`rounded-full px-3.5 py-1 text-[12px] font-semibold whitespace-nowrap transition-all ${
                !calendarExpanded
                  ? 'bg-[var(--acg-pink)] text-white shadow-xs'
                  : isDarkTV
                    ? 'text-white/70 hover:text-white'
                    : 'text-[var(--ink-2)] hover:text-[var(--ink-1)]'
              }`}
            >
              按日精选
            </button>
            <button
              type="button"
              onClick={() => setCalendarExpanded(true)}
              className={`rounded-full px-3.5 py-1 text-[12px] font-semibold whitespace-nowrap transition-all ${
                calendarExpanded
                  ? 'bg-[var(--acg-pink)] text-white shadow-xs'
                  : isDarkTV
                    ? 'text-white/70 hover:text-white'
                    : 'text-[var(--ink-2)] hover:text-[var(--ink-1)]'
              }`}
            >
              一周总览
            </button>
          </div>
        </div>

        {/* Kinetic Mon–Sun Japanese曜日 Selector Strip */}
        {!calendarExpanded && (
          <>
            <div
              className={`mb-4 grid gap-2 ${
                isPhone ? 'grid-cols-7 gap-1.5' : 'grid-cols-7'
              }`}
              role="tablist"
              aria-label="选择放送星期"
            >
              {weeklyColumns.map((col) => {
                const active = col.day.id === selectedWeekday;
                return (
                  <button
                    key={col.day.id}
                    type="button"
                    role="tab"
                    aria-selected={active}
                    onClick={() => setSelectedWeekday(col.day.id)}
                    className={`flex flex-col items-center justify-center rounded-[16px] border transition-all ${
                      isPhone ? 'py-2 px-1' : 'py-2.5 px-3'
                    } ${
                      active
                        ? 'border-transparent bg-[var(--acg-pink)] text-white shadow-[0_10px_24px_-10px_rgba(244,63,125,0.65)]'
                        : isDarkTV
                          ? 'border-white/10 bg-white/[0.05] text-white/80 hover:bg-white/[0.10]'
                          : 'border-[var(--hairline)] bg-[var(--surface-elevated)] text-[var(--ink-1)] hover:border-[var(--acg-pink)]/45'
                    }`}
                  >
                    <div className="flex items-baseline gap-1">
                      <span
                        className={`font-extrabold ${
                          isPhone ? 'text-[14px]' : 'text-[16px]'
                        }`}
                      >
                        {col.day.kanji}
                      </span>
                      {!isPhone && (
                        <span
                          className={`text-[12px] font-semibold ${
                            active ? 'text-white/90' : subText
                          }`}
                        >
                          {col.day.short}
                        </span>
                      )}
                    </div>
                    <div
                      className={`mt-0.5 text-[10.5px] font-medium tabular-nums ${
                        active
                          ? 'text-white/88'
                          : col.day.isToday
                            ? 'font-bold text-[var(--acg-pink)]'
                            : subText
                      }`}
                    >
                      {col.day.isToday
                        ? isPhone
                          ? '今日'
                          : `今日 · ${col.entries.length}部`
                        : isPhone
                          ? `${col.entries.length}部`
                          : `${col.day.dateLabel} · ${col.entries.length}部`}
                    </div>
                  </button>
                );
              })}
            </div>

            {/* Selected Day's Broadcast Cards (Energetic Horizontal Cards) */}
            <div
              className={
                isPhone
                  ? 'grid grid-cols-1 gap-2.5'
                  : 'grid grid-cols-3 gap-4'
              }
            >
              {(selectedDayColumn?.entries ?? []).map((entry) => {
                const s = entry.subject;
                return (
                  <div
                    key={s.id}
                    className={`group flex items-center gap-3.5 rounded-[18px] border p-3 transition-all ${
                      isDarkTV
                        ? 'border-white/10 bg-white/[0.05] hover:border-[#ff6b9e]/50 hover:bg-white/[0.09]'
                        : 'border-[var(--hairline)] bg-[var(--surface-elevated)] hover:border-[var(--acg-pink)]/45 hover:shadow-[0_10px_28px_-14px_rgba(244,63,125,0.22)]'
                    }`}
                  >
                    <button
                      type="button"
                      onClick={() => onSelectSubject(s)}
                      className="relative h-[104px] w-[74px] shrink-0 overflow-hidden rounded-[12px] shadow-xs"
                    >
                      <img
                        src={ART_URL[s.cover]}
                        alt={s.name_cn}
                        referrerPolicy="no-referrer"
                        className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                      />
                    </button>

                    <div className="min-w-0 flex-1">
                      <div className="flex items-center gap-2 text-[11.5px] font-semibold tabular-nums">
                        <span className="inline-flex items-center gap-1 text-[var(--acg-pink)]">
                          <Clock className="h-3 w-3" />
                          {entry.displayTime}
                        </span>
                        <span className={subText} aria-hidden="true">·</span>
                        <span className="text-[var(--acg-sky)]">
                          更新至第 {s.airedEpisodes} 话
                        </span>
                      </div>

                      <button
                        type="button"
                        onClick={() => onSelectSubject(s)}
                        className="mt-1 block w-full text-left"
                      >
                        <h3
                          className={`truncate text-[14.5px] font-bold transition-colors group-hover:text-[var(--acg-pink)] ${headingText}`}
                        >
                          {s.name_cn}
                        </h3>
                      </button>

                      <div className={`mt-0.5 truncate text-[11.5px] ${subText}`}>
                        {s.studio} · {s.tags.slice(0, 2).map((t) => t.name).join(' / ')}
                      </div>

                      <div className="mt-2.5 flex items-center justify-between gap-2">
                        <div className="flex items-center gap-2 text-[12px] font-semibold tabular-nums">
                          <span className="inline-flex items-center gap-1 text-[var(--acg-gold)]">
                            <Star className="h-3.5 w-3.5 fill-current" />
                            {s.rating.score.toFixed(1)}
                          </span>
                          <span className={subText} aria-hidden="true">·</span>
                          <span className={subText}>{formatBangumiCount(s.collection.doing)}人在看</span>
                        </div>

                        <button
                          type="button"
                          onClick={() => handleQuickSearch(s)}
                          className={`inline-flex shrink-0 items-center gap-1 rounded-full px-2.5 py-1 text-[11px] font-semibold whitespace-nowrap transition-colors ${
                            isDarkTV
                              ? 'bg-white/10 text-white hover:bg-[#ff4d8d]'
                              : 'bg-[var(--acg-pink-soft)] text-[var(--acg-pink)] hover:bg-[var(--acg-pink)] hover:text-white'
                          }`}
                        >
                          <Search className="h-3 w-3" />
                          <span>搜源</span>
                        </button>
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          </>
        )}

        {/* Full 7-Day Weekly Schedule Matrix (When 一周总览 is active) */}
        {calendarExpanded && (
          <div
            className={
              isPhone
                ? 'space-y-4'
                : 'grid grid-cols-7 gap-2.5'
            }
          >
            {weeklyColumns.map((col) => (
              <div
                key={col.day.id}
                className={`rounded-[18px] border p-3 ${
                  col.day.isToday
                    ? isDarkTV
                      ? 'border-[#ff6b9e]/60 bg-[#ff4d8d]/[0.08]'
                      : 'border-[var(--acg-pink)]/45 bg-[var(--acg-pink-soft)]'
                    : isDarkTV
                      ? 'border-white/10 bg-white/[0.04]'
                      : 'border-[var(--hairline)] bg-[var(--surface-elevated)]'
                }`}
              >
                <div className="mb-2.5 flex items-baseline justify-between gap-1">
                  <div className="flex items-baseline gap-1.5">
                    <span
                      className={`text-[15px] font-extrabold ${
                        col.day.isToday ? 'text-[var(--acg-pink)]' : headingText
                      }`}
                    >
                      {col.day.kanji}
                    </span>
                    <span className={`text-[12px] font-semibold ${subText}`}>
                      {col.day.short}
                    </span>
                  </div>
                  <span className={`text-[10.5px] tabular-nums ${subText}`}>
                    {col.day.isToday ? '今天' : col.day.dateLabel}
                  </span>
                </div>

                <div className={isPhone ? 'grid grid-cols-2 gap-2' : 'space-y-2'}>
                  {col.entries.map((entry) => {
                    const s = entry.subject;
                    return (
                      <button
                        key={s.id}
                        type="button"
                        onClick={() => onSelectSubject(s)}
                        className={`group flex w-full items-center gap-2 rounded-[11px] p-1.5 text-left transition-colors ${
                          isDarkTV
                            ? 'bg-white/[0.05] hover:bg-white/[0.12]'
                            : 'bg-[var(--surface-elevated)]/90 hover:bg-[var(--surface-subtle)]'
                        }`}
                      >
                        <img
                          src={ART_URL[s.cover]}
                          alt={s.name_cn}
                          referrerPolicy="no-referrer"
                          className="h-11 w-8 shrink-0 rounded-[6px] object-cover"
                        />
                        <div className="min-w-0 flex-1">
                          <div
                            className={`truncate text-[11.5px] font-bold group-hover:text-[var(--acg-pink)] ${headingText}`}
                          >
                            {s.name_cn}
                          </div>
                          <div className={`mt-0.5 truncate text-[10px] tabular-nums ${subText}`}>
                            {entry.displayTime} · 第{s.airedEpisodes}话
                          </div>
                        </div>
                      </button>
                    );
                  })}
                </div>
              </div>
            ))}
          </div>
        )}
      </section>

      {/* =====================================================================
          SECTION 3: 当季热番 (2-Col Top Bento + 6-Col Poster Strip)
          ===================================================================== */}
      <section aria-label="当季热番">
        <ShelfHeader
          icon={<Flame className="h-4.5 w-4.5 text-[var(--acg-pink)]" />}
          title="当季热番"
          subtitle="2026 春季人气飙升榜"
          actionLabel="全部当季"
          isDarkTV={isDarkTV}
          isPhone={isPhone}
          onAction={() =>
            openIndexWith({
              label: '2026 春季当季热番',
              season: '2026年4月',
              sort: 'heat',
            })
          }
        />

        {/* Desktop & TV: Top 2 Editorial Feature Bento Row */}
        {!isPhone && seasonalHot.length >= 2 && (
          <div className="mb-4 grid grid-cols-2 gap-4">
            {seasonalHot.slice(0, 2).map((item, idx) => (
              <div
                key={item.id}
                className={`group relative flex items-center gap-4 overflow-hidden rounded-[20px] border p-4 transition-all ${
                  isDarkTV
                    ? 'border-white/12 bg-white/[0.05] hover:border-[#ff6b9e]/55'
                    : 'border-[var(--hairline)] bg-[var(--surface-elevated)] hover:border-[var(--acg-pink)]/45 hover:shadow-[0_14px_30px_-16px_rgba(244,63,125,0.22)]'
                }`}
              >
                <button
                  type="button"
                  onClick={() => onSelectSubject(item)}
                  className="relative h-[136px] w-[96px] shrink-0 overflow-hidden rounded-[13px] shadow-md"
                >
                  <img
                    src={ART_URL[item.cover]}
                    alt={item.name_cn}
                    referrerPolicy="no-referrer"
                    className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                  />
                </button>
                <div className="min-w-0 flex-1">
                  <div className="flex items-baseline gap-2">
                    <span
                      className={`font-editorial-num text-[22px] leading-none font-black tabular-nums ${
                        idx === 0 ? 'text-[var(--acg-pink)]' : 'text-[var(--acg-sky)]'
                      }`}
                    >
                      0{idx + 1}
                    </span>
                    <span className={`truncate text-[12px] font-medium ${subText}`}>
                      {item.studio} · 更新至第 {item.airedEpisodes} 话
                    </span>
                  </div>
                  <button
                    type="button"
                    onClick={() => onSelectSubject(item)}
                    className="mt-1 block w-full text-left"
                  >
                    <h3
                      className={`truncate text-[17px] font-extrabold transition-colors group-hover:text-[var(--acg-pink)] ${headingText}`}
                    >
                      {item.name_cn}
                    </h3>
                  </button>
                  <p className={`mt-1.5 line-clamp-2 text-[12.5px] leading-[1.55] ${isDarkTV ? 'text-white/70' : 'text-[var(--ink-2)]'}`}>
                    {item.summary}
                  </p>
                  <div className="mt-3 flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2 text-[12px] font-semibold tabular-nums">
                      <span className="inline-flex items-center gap-1 text-[var(--acg-gold)]">
                        <Star className="h-3.5 w-3.5 fill-current" />
                        {item.rating.score.toFixed(1)}
                      </span>
                      <span className={subText} aria-hidden="true">·</span>
                      <span className="text-[var(--acg-pink)]">
                        {formatBangumiCount(item.collection.doing)}人在看
                      </span>
                    </div>
                    <button
                      type="button"
                      onClick={() => handleQuickSearch(item)}
                      className={`inline-flex shrink-0 items-center gap-1 rounded-full px-3 py-1 text-[11.5px] font-semibold whitespace-nowrap transition-colors ${
                        isDarkTV
                          ? 'bg-white/12 text-white hover:bg-[#ff4d8d]'
                          : 'bg-[var(--surface-subtle)] text-[var(--ink-1)] hover:bg-[var(--acg-pink)] hover:text-white'
                      }`}
                    >
                      <Search className="h-3 w-3" />
                      <span>搜源</span>
                    </button>
                  </div>
                </div>
              </div>
            ))}
          </div>
        )}

        {/* Remaining Seasonal Hot Grid */}
        <div
          className={
            isPhone
              ? 'grid grid-cols-3 gap-x-2.5 gap-y-4'
              : 'grid grid-cols-6 gap-x-4 gap-y-5'
          }
        >
          {(isPhone ? seasonalHot.slice(0, 6) : seasonalHot.slice(2, 8)).map((item) => (
            <AnimePosterTile
              key={item.id}
              subject={item}
              isDarkTV={isDarkTV}
              isPhone={isPhone}
              metaOverride={`${item.platform} · ${formatBangumiCount(item.collection.doing)}在看`}
              onSelect={() => onSelectSubject(item)}
            />
          ))}
        </div>
      </section>

      {/* =====================================================================
          SECTION 4: 题材速览 (Interactive ACG Topic Deck)
          ===================================================================== */}
      <section aria-label="题材速览">
        <div className="mb-3 flex items-baseline justify-between gap-2">
          <div className="flex items-baseline gap-2.5">
            <h2 className={`text-[18px] font-extrabold tracking-[-0.02em] ${headingText}`}>
              题材速览
            </h2>
            {!isPhone && (
              <span className={`text-[12.5px] ${subText}`}>点选任意二次元标签直达全库筛选</span>
            )}
          </div>
        </div>

        <div
          className={
            isPhone
              ? 'no-scrollbar -mx-4 flex gap-2 overflow-x-auto px-4 pb-1'
              : 'grid grid-cols-5 gap-2.5'
          }
        >
          {TOPIC_DECK.map((topic) => (
            <button
              key={topic.tag}
              type="button"
              onClick={() =>
                openIndexWith({
                  label: `题材 · ${topic.label}`,
                  mode: topic.tag === '国创' ? '国创' : '全部动画',
                  tag: topic.tag,
                  sort: 'heat',
                })
              }
              className={`group flex shrink-0 flex-col justify-between rounded-[16px] border text-left transition-all ${
                isPhone ? 'w-[126px] px-3.5 py-2.5' : 'px-4 py-3'
              } ${
                isDarkTV
                  ? 'border-white/12 bg-white/[0.06] hover:border-[#ff6b9e]/65 hover:bg-white/[0.11]'
                  : `${topic.cardClass} hover:-translate-y-0.5 hover:shadow-sm`
              }`}
            >
              <div className="flex items-center justify-between gap-1">
                <span
                  className={`text-[13.5px] font-extrabold transition-colors ${
                    isDarkTV ? 'text-white group-hover:text-[#ff85b3]' : topic.accentText
                  }`}
                >
                  {topic.label}
                </span>
                <ChevronRight
                  className={`h-3.5 w-3.5 transition-transform group-hover:translate-x-0.5 ${
                    isDarkTV ? 'text-white/55' : `${topic.accentText} opacity-70`
                  }`}
                />
              </div>
              <span className={`mt-1 truncate text-[11px] ${subText}`}>{topic.sub}</span>
            </button>
          ))}
        </div>
      </section>

      {/* =====================================================================
          SECTION 5: 口碑推荐 (High-Score Community Picks)
          ===================================================================== */}
      <section aria-label="口碑推荐">
        <ShelfHeader
          icon={<Star className="h-4.5 w-4.5 fill-current text-[var(--acg-gold)]" />}
          title="口碑推荐"
          subtitle="评分 ≥ 8.4 · 万评验证必看佳作"
          actionLabel="按高分浏览"
          isDarkTV={isDarkTV}
          isPhone={isPhone}
          onAction={() =>
            openIndexWith({
              label: '口碑高分推荐',
              sort: 'score',
            })
          }
        />

        <div
          className={
            isPhone
              ? 'grid grid-cols-3 gap-x-2.5 gap-y-4'
              : 'grid grid-cols-6 gap-x-4 gap-y-5'
          }
        >
          {recommended.map((item) => (
            <AnimePosterTile
              key={item.id}
              subject={item}
              isDarkTV={isDarkTV}
              isPhone={isPhone}
              onSelect={() => onSelectSubject(item)}
            />
          ))}
        </div>
      </section>

      {/* =====================================================================
          SECTION 6: 热门剧场版 (Wide Film-Strip Feature Cards)
          ===================================================================== */}
      <section aria-label="热门剧场版">
        <ShelfHeader
          icon={<Film className="h-4.5 w-4.5 text-[var(--acg-sky)]" />}
          title="热门剧场版"
          subtitle="大银幕动画电影与剧场版精选"
          actionLabel="全部剧场版"
          isDarkTV={isDarkTV}
          isPhone={isPhone}
          onAction={() =>
            openIndexWith({
              label: '热门动画剧场版',
              mode: '剧场版',
              sort: 'heat',
            })
          }
        />

        <div
          className={
            isPhone
              ? 'grid grid-cols-2 gap-3'
              : 'grid grid-cols-4 gap-4'
          }
        >
          {animeMovies.map((movie) => (
            <button
              key={movie.id}
              type="button"
              onClick={() => onSelectSubject(movie)}
              className={`acg-poster-lift group overflow-hidden rounded-[18px] border text-left ${
                isDarkTV
                  ? 'border-white/12 bg-white/[0.05] hover:border-[#38bdf8]/55'
                  : 'border-[var(--hairline)] bg-[var(--surface-elevated)] hover:border-[var(--acg-sky)]/50 hover:shadow-[0_14px_30px_-16px_rgba(2,132,199,0.22)]'
              }`}
            >
              {/* Atmospheric Blurred-Cover Cinema Header + Crisp Inset Poster */}
              <div className="relative h-[132px] overflow-hidden">
                <img
                  src={ART_URL[movie.cover]}
                  alt=""
                  referrerPolicy="no-referrer"
                  className="h-full w-full scale-125 object-cover blur-xl opacity-65"
                />
                <div
                  className="absolute inset-0"
                  style={{
                    background:
                      'linear-gradient(180deg, rgba(10,12,20,0.24) 0%, rgba(10,12,20,0.72) 100%)',
                  }}
                />
                <div className="absolute inset-x-3.5 bottom-3 flex items-end gap-3">
                  <img
                    src={ART_URL[movie.cover]}
                    alt={movie.name_cn}
                    referrerPolicy="no-referrer"
                    className="h-[96px] w-[66px] shrink-0 rounded-[9px] object-cover shadow-lg ring-1 ring-white/40 transition-transform duration-300 group-hover:scale-105"
                  />
                  <div className="min-w-0 flex-1 pb-0.5 text-white">
                    <div className="text-[11px] font-semibold text-[#7dd3fc] tabular-nums">
                      ★ {movie.rating.score.toFixed(1)} · #{movie.rating.rank}
                    </div>
                    <div className="mt-0.5 line-clamp-2 text-[13.5px] leading-[1.28] font-bold">
                      {movie.name_cn}
                    </div>
                  </div>
                </div>
              </div>

              <div className="px-3.5 py-2.5">
                <div className={`truncate text-[11.5px] font-medium ${subText}`}>
                  {movie.year} · {movie.studio}
                </div>
                <p className={`mt-1 line-clamp-1 text-[11.5px] ${isDarkTV ? 'text-white/65' : 'text-[var(--ink-2)]'}`}>
                  {movie.summary}
                </p>
              </div>
            </button>
          ))}
        </div>
      </section>

      {/* =====================================================================
          SECTION 7: 国创热番 (meta_tags: ['中国'])
          ===================================================================== */}
      <section aria-label="国创热番">
        <ShelfHeader
          icon={<Sparkles className="h-4.5 w-4.5 text-[var(--acg-pink)]" />}
          title="国创热番"
          subtitle="东方奇幻、热血武侠与国风原创"
          actionLabel="全部国创"
          isDarkTV={isDarkTV}
          isPhone={isPhone}
          onAction={() =>
            openIndexWith({
              label: '国创动画精选',
              mode: '国创',
              sort: 'heat',
            })
          }
        />

        <div
          className={
            isPhone
              ? 'grid grid-cols-3 gap-x-2.5 gap-y-4'
              : 'grid grid-cols-6 gap-x-4 gap-y-5'
          }
        >
          {chineseAnime.map((item) => (
            <AnimePosterTile
              key={item.id}
              subject={item}
              isDarkTV={isDarkTV}
              isPhone={isPhone}
              metaOverride={`${item.year} · ${item.studio} · ★ ${item.rating.score.toFixed(1)}`}
              onSelect={() => onSelectSubject(item)}
            />
          ))}
        </div>
      </section>

      {/* =====================================================================
          SECTION 8: Bangumi 高分殿堂 (Top 3 Podium + #04..#09 Strip)
          ===================================================================== */}
      <section aria-label="Bangumi 高分殿堂">
        <ShelfHeader
          icon={<Trophy className="h-4.5 w-4.5 text-[var(--acg-gold)]" />}
          title="Bangumi 高分殿堂"
          subtitle="全站含金量最高的动画 Rank 榜单"
          actionLabel="完整高分榜"
          isDarkTV={isDarkTV}
          isPhone={isPhone}
          onAction={() =>
            openIndexWith({
              label: 'Bangumi 全站高分榜',
              mode: '高分榜',
              sort: 'rank',
            })
          }
        />

        {/* Top 3 Editorial Podium Row */}
        <div
          className={`mb-4 grid gap-3.5 ${
            isPhone ? 'grid-cols-1' : 'grid-cols-3'
          }`}
        >
          {topRanked.slice(0, 3).map((item, idx) => {
            const rankColor =
              idx === 0
                ? 'text-[var(--acg-gold)]'
                : idx === 1
                  ? 'text-[var(--acg-pink)]'
                  : 'text-[var(--acg-sky)]';
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => onSelectSubject(item)}
                className={`group flex items-center gap-3.5 rounded-[18px] border p-3.5 text-left transition-all ${
                  isDarkTV
                    ? 'border-white/12 bg-white/[0.05] hover:border-[#fbbf24]/55'
                    : 'border-[var(--hairline)] bg-[var(--surface-elevated)] hover:border-[var(--acg-gold)]/55 hover:shadow-sm'
                }`}
              >
                <div className="relative h-[108px] w-[76px] shrink-0 overflow-hidden rounded-[12px] shadow-xs">
                  <img
                    src={ART_URL[item.cover]}
                    alt={item.name_cn}
                    referrerPolicy="no-referrer"
                    className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                  />
                </div>
                <div className="min-w-0 flex-1">
                  <div className="flex items-baseline justify-between gap-2">
                    <span className={`font-editorial-num text-[24px] leading-none font-black tabular-nums ${rankColor}`}>
                      #{String(idx + 1).padStart(2, '0')}
                    </span>
                    <span className="inline-flex items-center gap-1 text-[13px] font-extrabold text-[var(--acg-gold)] tabular-nums">
                      <Star className="h-3.5 w-3.5 fill-current" />
                      {item.rating.score.toFixed(1)}
                    </span>
                  </div>
                  <div className={`mt-1 truncate text-[15px] font-bold group-hover:text-[var(--acg-pink)] ${headingText}`}>
                    {item.name_cn}
                  </div>
                  <div className={`mt-0.5 truncate text-[11.5px] ${subText}`}>
                    全站 Rank #{item.rating.rank} · {item.year} · {item.studio}
                  </div>
                  <p className={`mt-1.5 line-clamp-1 text-[11.5px] ${isDarkTV ? 'text-white/65' : 'text-[var(--ink-2)]'}`}>
                    {item.summary}
                  </p>
                </div>
              </button>
            );
          })}
        </div>

        {/* #04 ~ #09 Clean Poster Row */}
        <div
          className={
            isPhone
              ? 'grid grid-cols-3 gap-x-2.5 gap-y-4'
              : 'grid grid-cols-6 gap-x-4 gap-y-5'
          }
        >
          {topRanked.slice(3, 9).map((item, idx) => (
            <AnimePosterTile
              key={item.id}
              subject={item}
              isDarkTV={isDarkTV}
              isPhone={isPhone}
              rankPrefix={idx + 4}
              onSelect={() => onSelectSubject(item)}
            />
          ))}
        </div>
      </section>

      {/* =====================================================================
          SECTION 9: 下季前瞻 · 即将开播 (air_date > today, sort='heat')
          ===================================================================== */}
      {upcomingAnime.length > 0 && (
        <section aria-label="下季前瞻">
          <ShelfHeader
            icon={<Clock className="h-4.5 w-4.5 text-[var(--acg-sky)]" />}
            title="下季前瞻 · 即将开播"
            subtitle="按 Bangumi 全站想看热度排序"
            actionLabel="全部待播新作"
            isDarkTV={isDarkTV}
            isPhone={isPhone}
            onAction={() =>
              openIndexWith({
                label: '下季前瞻 · 即将开播',
                season: '即将开播',
                sort: 'heat',
              })
            }
          />

          <div
            className={
              isPhone
                ? 'grid grid-cols-2 gap-3'
                : 'grid grid-cols-4 gap-4'
            }
          >
            {upcomingAnime.map((item) => (
              <button
                key={item.id}
                type="button"
                onClick={() => onSelectSubject(item)}
                className={`acg-poster-lift group flex items-center gap-3.5 rounded-[18px] border p-3 text-left ${
                  isDarkTV
                    ? 'border-white/12 bg-white/[0.05] hover:border-[#38bdf8]/55'
                    : 'border-[var(--hairline)] bg-[var(--surface-elevated)] hover:border-[var(--acg-sky)]/50 hover:shadow-sm'
                }`}
              >
                <img
                  src={ART_URL[item.cover]}
                  alt={item.name_cn}
                  referrerPolicy="no-referrer"
                  className="h-[96px] w-[68px] shrink-0 rounded-[11px] object-cover shadow-xs transition-transform duration-300 group-hover:scale-105"
                />
                <div className="min-w-0 flex-1">
                  <div className="text-[11px] font-bold text-[var(--acg-sky)] tabular-nums">
                    {item.seasonLabel}开播
                  </div>
                  <div
                    className={`mt-0.5 line-clamp-2 text-[13.5px] leading-[1.3] font-bold group-hover:text-[var(--acg-pink)] ${headingText}`}
                  >
                    {item.name_cn}
                  </div>
                  <div className={`mt-1 truncate text-[11px] ${subText}`}>
                    {item.studio}
                  </div>
                  <div className="mt-2 text-[12px] font-extrabold text-[var(--acg-pink)] tabular-nums">
                    {formatBangumiCount(item.collection.wish)} 人想看
                  </div>
                </div>
              </button>
            ))}
          </div>
        </section>
      )}
    </div>
  );
}

// ===========================================================================
// SHARED SUBCOMPONENTS (Clean Unboxed Metadata, Zero Poster Clutter)
// ===========================================================================

function ShelfHeader({
  icon,
  title,
  subtitle,
  actionLabel,
  isDarkTV,
  isPhone,
  onAction,
}: {
  icon: React.ReactNode;
  title: string;
  subtitle: string;
  actionLabel: string;
  isDarkTV: boolean;
  isPhone: boolean;
  onAction: () => void;
}) {
  return (
    <div className="mb-4 flex items-baseline justify-between gap-3">
      <div className="flex min-w-0 items-baseline gap-2">
        <span className="shrink-0 translate-y-0.5">{icon}</span>
        <h2
          className={`truncate font-extrabold tracking-[-0.02em] ${
            isPhone ? 'text-[17px]' : 'text-[20px]'
          } ${isDarkTV ? 'text-white' : 'text-[var(--ink-1)]'}`}
        >
          {title}
        </h2>
        {!isPhone && (
          <span
            className={`truncate text-[12.5px] ${
              isDarkTV ? 'text-white/52' : 'text-[var(--ink-3)]'
            }`}
          >
            {subtitle}
          </span>
        )}
      </div>

      <button
        type="button"
        onClick={onAction}
        className={`inline-flex shrink-0 items-center gap-0.5 text-[12.5px] font-semibold whitespace-nowrap transition-colors ${
          isDarkTV
            ? 'text-white/70 hover:text-[#ff85b3]'
            : 'text-[var(--ink-3)] hover:text-[var(--acg-pink)]'
        }`}
      >
        <span>{actionLabel}</span>
        <ChevronRight className="h-3.5 w-3.5" />
      </button>
    </div>
  );
}

function AnimePosterTile({
  subject,
  isDarkTV,
  isPhone,
  rankPrefix,
  metaOverride,
  onSelect,
}: {
  subject: BangumiSubject;
  isDarkTV: boolean;
  isPhone: boolean;
  rankPrefix?: number;
  metaOverride?: string;
  onSelect: () => void;
}) {
  const topTag = subject.tags[0]?.name ?? subject.platform;
  const fallbackMeta = subject.isUpcoming
    ? `${subject.seasonLabel} · ${formatBangumiCount(subject.collection.wish)}想看`
    : `${subject.year} · ${topTag} · ★ ${subject.rating.score.toFixed(1)}`;

  return (
    <button
      type="button"
      onClick={onSelect}
      className="acg-poster-lift group flex flex-col text-left focus:outline-none"
    >
      <div
        className={`relative aspect-[2/3] w-full overflow-hidden rounded-[14px] ${
          isDarkTV
            ? 'ring-1 ring-white/14 group-hover:ring-2 group-hover:ring-[#ff6b9e]'
            : 'bg-[var(--surface-well)] ring-1 ring-black/6 group-hover:shadow-[0_14px_28px_-14px_rgba(244,63,125,0.32)] group-hover:ring-[var(--acg-pink)]/50 dark:ring-white/10'
        }`}
      >
        <img
          src={ART_URL[subject.cover]}
          alt={subject.name_cn}
          referrerPolicy="no-referrer"
          className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
        />
      </div>

      <div className="mt-2 flex items-baseline gap-1.5">
        {rankPrefix !== undefined && (
          <span className="font-editorial-num shrink-0 text-[12px] font-black text-[var(--acg-pink)] tabular-nums">
            #{String(rankPrefix).padStart(2, '0')}
          </span>
        )}
        <span
          className={`truncate font-bold transition-colors group-hover:text-[var(--acg-pink)] ${
            isPhone ? 'text-[12.5px]' : 'text-[13.5px]'
          } ${isDarkTV ? 'text-white' : 'text-[var(--ink-1)]'}`}
        >
          {subject.name_cn}
        </span>
      </div>

      <div
        className={`mt-0.5 truncate tabular-nums ${
          isPhone ? 'text-[10.5px]' : 'text-[11.5px]'
        } ${isDarkTV ? 'text-white/55' : 'text-[var(--ink-3)]'}`}
      >
        {metaOverride ?? fallbackMeta}
      </div>
    </button>
  );
}
