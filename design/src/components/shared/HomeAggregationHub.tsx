import { useEffect, useMemo, useState, type ReactNode } from 'react';
import {
  Bookmark,
  ChevronRight,
  Heart,
  Info,
  Play,
  Radio,
  RefreshCw,
  Search,
} from 'lucide-react';
import { ART_URL } from '../../data/catalog';
import { FEATURED_LIVE_STREAMS, type LiveStreamRoom } from '../../data/liveStreamCatalog';
import type { BangumiSubject } from '../../lib/bangumiLogic';
import {
  buildCrossChannelHeroSlides,
  formatBangumiWeekdayShort,
  formatViewerCount,
  resolveUnifiedWatchlist,
  selectAnimeHighlights,
  selectDramaHighlights,
  selectFeaturedLiveStreams,
  type HomeHeroSlide,
} from '../../lib/homeLogic';
import type { TitleItem, WatchRecordItem } from '../../lib/tvboxLogic';
import type { PlatformId, ThemeMode } from '../StageBar';
import { CrossfadeBackdrop, CrossfadeText } from './CrossfadeStage';

interface HomeAggregationHubProps {
  platform: PlatformId;
  theme: ThemeMode;
  titles: TitleItem[];
  bangumiSubjects: BangumiSubject[];
  favorites: Set<string>;
  watchRecords: WatchRecordItem[];
  onToggleFavorite: (id: string) => void;
  onOpenTmdbDetail: (title: TitleItem) => void;
  onOpenBangumiDetail: (subject: BangumiSubject) => void;
  onOpenSearch: (query: string, anchorTitle?: TitleItem | null) => void;
  onPlayTitle: (title: TitleItem, episode?: number, routeLabel?: string) => void;
  onNavigateDrama: () => void;
  onNavigateAnime: () => void;
  onNavigateNetLive: () => void;
  onNavigateRecords: () => void;
  onNavigateWatchlist: () => void;
  onSelectLiveRoom: (room: LiveStreamRoom) => void;
  onNotify: (msg: string) => void;
  /** Used by TV Dark mode so window-level full-bleed backdrop tracks the active cross-channel Hero slide */
  onActiveHeroChange?: (slide: HomeHeroSlide) => void;
  /** Used by Phone Dark mode to overlay Phone's translucent top brand/utility bar inside the full-bleed Hero */
  phoneDarkHeroHeader?: ReactNode;
}

function formatTmdbPosterMeta(item: TitleItem): string {
  const genres = item.genre
    .split('·')
    .map((g) => g.trim())
    .filter(Boolean)
    .slice(0, 2)
    .join('/');
  return `${item.year} · ${genres} · TMDB ${item.score}`;
}

export function HomeAggregationHub({
  platform,
  theme,
  titles,
  bangumiSubjects,
  favorites,
  watchRecords,
  onToggleFavorite,
  onOpenTmdbDetail,
  onOpenBangumiDetail,
  onOpenSearch,
  onPlayTitle,
  onNavigateDrama,
  onNavigateAnime,
  onNavigateNetLive,
  onNavigateRecords,
  onNavigateWatchlist,
  onSelectLiveRoom,
  onNotify,
  onActiveHeroChange,
  phoneDarkHeroHeader,
}: HomeAggregationHubProps) {
  const isDark = theme === 'dark';
  const isTv = platform === 'tv';
  const isPhone = platform === 'phone';
  const isDesktop = platform === 'desktop';

  const heroSlides = useMemo(
    () => buildCrossChannelHeroSlides(titles, bangumiSubjects, 5),
    [titles, bangumiSubjects]
  );
  const [heroIdx, setHeroIdx] = useState(0);
  const [heroPaused, setHeroPaused] = useState(false);

  const safeIdx = heroSlides.length > 0 ? heroIdx % heroSlides.length : 0;
  const activeSlide = heroSlides[safeIdx];

  useEffect(() => {
    if (activeSlide && onActiveHeroChange) {
      onActiveHeroChange(activeSlide);
    }
  }, [activeSlide, onActiveHeroChange]);

  useEffect(() => {
    if (heroSlides.length <= 1 || heroPaused) return;
    const timer = window.setInterval(() => {
      setHeroIdx((prev) => (prev + 1) % heroSlides.length);
    }, 7500);
    return () => window.clearInterval(timer);
  }, [heroSlides.length, heroPaused]);

  const continueItems = useMemo(
    () =>
      watchRecords.slice(0, isPhone ? 5 : 4).map((rec) => ({
        rec,
        title: titles.find((t) => t.id === rec.titleId) ?? titles[0],
      })),
    [watchRecords, titles, isPhone]
  );

  const watchlistEntries = useMemo(
    () => resolveUnifiedWatchlist(favorites, titles, bangumiSubjects, isPhone ? 8 : 6),
    [favorites, titles, bangumiSubjects, isPhone]
  );

  const totalWatchlistCount = useMemo(
    () => resolveUnifiedWatchlist(favorites, titles, bangumiSubjects, 999).length,
    [favorites, titles, bangumiSubjects]
  );

  const dramaHighlights = useMemo(() => selectDramaHighlights(titles, 6), [titles]);
  const animeHighlights = useMemo(
    () => selectAnimeHighlights(bangumiSubjects, 6),
    [bangumiSubjects]
  );
  const liveRooms = useMemo(
    () => selectFeaturedLiveStreams(FEATURED_LIVE_STREAMS, 4),
    []
  );

  const openHeroDetail = (slide: HomeHeroSlide) => {
    if (slide.kind === 'bangumi' && slide.bangumiSubject) {
      onOpenBangumiDetail(slide.bangumiSubject);
    } else if (slide.tmdbTitle) {
      onOpenTmdbDetail(slide.tmdbTitle);
    }
  };

  const searchHeroSources = (slide: HomeHeroSlide) => {
    if (slide.kind === 'tmdb' && slide.tmdbTitle) {
      onOpenSearch(slide.tmdbTitle.t, slide.tmdbTitle);
    } else {
      onOpenSearch(slide.title, null);
    }
  };

  const heroFav = activeSlide ? favorites.has(activeSlide.favoriteId) : false;
  const isAnimeSlide = activeSlide?.kind === 'bangumi';

  const padX = isTv ? 'px-14' : isDesktop ? 'px-10' : 'px-4';
  const headingClass = isTv
    ? `text-[22px] font-bold tracking-[-0.015em] ${isDark ? 'text-white' : 'text-[var(--ink-1)]'}`
    : isDesktop
      ? 'text-[18px] font-bold tracking-[-0.015em] text-[var(--ink-1)]'
      : 'text-[15.5px] font-bold tracking-[-0.01em] text-[var(--ink-1)]';

  const ctaLinkClass = isTv
    ? `flex items-center gap-0.5 text-[13.5px] font-medium transition-colors ${
        isDark ? 'text-white/62 hover:text-[#6ccff6]' : 'text-[var(--ink-3)] hover:text-[var(--accent)]'
      }`
    : isDesktop
      ? 'flex items-center gap-0.5 text-[12.5px] font-medium text-[var(--ink-3)] transition-colors hover:text-[var(--accent)]'
      : 'flex min-h-[36px] items-center gap-0.5 pl-2 text-[12px] font-medium text-[var(--ink-3)] active:text-[var(--accent)]';

  if (!activeSlide) return null;

  const activeBackdropUrl = ART_URL[activeSlide.backdropKey] ?? ART_URL.bd_autumn;

  return (
    <div className={isTv ? 'pb-16' : isDesktop ? 'pb-16' : 'pb-24'}>
      {/* =====================================================================
          1. CROSS-CHANNEL HERO SPOTLIGHT
          Unified rule across ALL 3 platforms:
          - Dark Mode  -> Edge-to-edge full-bleed Hero behind floating header
          - Light Mode -> Framed dark-cinema rounded-card Hero below light header
         ===================================================================== */}
      {isDesktop && (
        <div className={isDark ? '' : 'px-10 pt-[74px]'}>
          <section
            data-testid="home-hero-stage"
            data-hero-posture={isDark ? 'full-bleed' : 'rounded-card'}
            onMouseEnter={() => setHeroPaused(true)}
            onMouseLeave={() => setHeroPaused(false)}
            className={
              isDark
                ? 'relative h-[504px] w-full overflow-hidden bg-[#080a0f]'
                : 'relative h-[428px] w-full overflow-hidden rounded-[24px] bg-[#080a0f] shadow-[0_24px_54px_-24px_rgba(15,23,42,0.38)] ring-1 ring-black/10'
            }
          >
            <CrossfadeBackdrop
              src={activeBackdropUrl}
              alt={activeSlide.title}
              ambientHue={activeSlide.ambientHue}
            />
            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-0 z-10"
              style={{
                background: isDark
                  ? 'var(--veil-hero-desktop)'
                  : 'linear-gradient(96deg, rgba(8,10,16,0.92) 0%, rgba(8,10,16,0.64) 52%, rgba(8,10,16,0.20) 100%)',
              }}
            />

            <div className="relative z-20 flex h-full flex-col justify-end px-10 pb-10">
              <div className="max-w-2xl text-white">
                <CrossfadeText keyId={activeSlide.id}>
                  <div className="mb-2.5 flex items-center gap-2 text-[12px] font-semibold tracking-[0.04em] text-white/88">
                    <span
                      className="h-1.5 w-1.5 rounded-full"
                      style={{ backgroundColor: isAnimeSlide ? '#ff4d8d' : '#6ccff6' }}
                    />
                    <span>{activeSlide.channelLabel}</span>
                  </div>

                  <h1 className="font-cinema-title text-[44px] leading-[1.08] font-bold tracking-[-0.03em] text-white drop-shadow-[0_4px_20px_rgba(0,0,0,0.65)]">
                    {activeSlide.title}
                  </h1>

                  <div className="mt-3 flex flex-wrap items-center gap-2 text-[13.5px] font-medium text-white/88 drop-shadow-[0_1px_6px_rgba(0,0,0,0.6)]">
                    <span
                      className="font-editorial-num text-[16px] font-bold tabular-nums"
                      style={{ color: isAnimeSlide ? '#ff7ab0' : '#6ccff6' }}
                    >
                      {activeSlide.scoreLabel}
                    </span>
                    <span className="text-white/40">·</span>
                    <span className="tabular-nums">{activeSlide.yearLabel}</span>
                    <span className="text-white/40">·</span>
                    <span className="truncate text-white/82">{activeSlide.metaSummary}</span>
                  </div>

                  <p className="mt-2.5 line-clamp-2 max-w-xl text-[13.5px] leading-relaxed text-white/80 drop-shadow-[0_1px_8px_rgba(0,0,0,0.6)]">
                    {activeSlide.description}
                  </p>
                </CrossfadeText>

                <div className="mt-5 flex flex-wrap items-center gap-3">
                  <button
                    type="button"
                    onClick={() => openHeroDetail(activeSlide)}
                    className="btn-primary-cinema flex h-10.5 items-center gap-2 rounded-full px-6 text-[13.5px] font-bold"
                  >
                    <Info className="h-4 w-4" />
                    <span>{isAnimeSlide ? '查看番剧详情' : '查看作品详情'}</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => searchHeroSources(activeSlide)}
                    className="btn-cinema-frosted flex h-10.5 items-center gap-2 rounded-full px-5 text-[13.5px] font-semibold"
                  >
                    <Search className="h-4 w-4" />
                    <span>全站检索片源</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => onToggleFavorite(activeSlide.favoriteId)}
                    aria-label={heroFav ? `取消收藏 ${activeSlide.title}` : `加入片单 ${activeSlide.title}`}
                    className={`btn-cinema-frosted flex h-10.5 w-10.5 items-center justify-center rounded-full ${
                      heroFav ? (isAnimeSlide ? 'text-[#ff7ab0]' : 'text-[#6ccff6]') : 'text-white'
                    }`}
                  >
                    <Heart className={`h-4 w-4 ${heroFav ? 'fill-current' : ''}`} />
                  </button>
                </div>
              </div>

              {/* Clean Slide Switcher Dots */}
              <div className="absolute right-10 bottom-10 flex items-center gap-2">
                {heroSlides.map((item, idx) => (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => setHeroIdx(idx)}
                    aria-label={`切换焦点 ${item.title}`}
                    className={`h-1.5 rounded-full transition-all duration-200 ${
                      idx === safeIdx
                        ? item.kind === 'bangumi'
                          ? 'w-7 bg-[#ff7ab0]'
                          : 'w-7 bg-white'
                        : 'w-2 bg-white/35 hover:bg-white/65'
                    }`}
                  />
                ))}
              </div>
            </div>
          </section>
        </div>
      )}

      {isTv && (
        <section
          data-testid="home-hero-stage"
          data-hero-posture={isDark ? 'full-bleed' : 'rounded-card'}
          onMouseEnter={() => setHeroPaused(true)}
          onMouseLeave={() => setHeroPaused(false)}
          className={
            isDark
              ? 'px-14 pt-8 pb-6'
              : 'relative mx-14 mt-5 overflow-hidden rounded-[26px] bg-[#080a0f] px-10 py-9 text-white shadow-[0_22px_50px_-24px_rgba(15,23,42,0.42)] ring-1 ring-black/10'
          }
        >
          {!isDark && (
            <>
              <CrossfadeBackdrop
                src={activeBackdropUrl}
                alt={activeSlide.title}
                ambientHue={activeSlide.ambientHue}
              />
              <div
                aria-hidden="true"
                className="pointer-events-none absolute inset-0 z-10"
                style={{
                  background:
                    'linear-gradient(95deg, rgba(8,10,16,0.92) 0%, rgba(8,10,16,0.68) 54%, rgba(8,10,16,0.24) 100%)',
                }}
              />
            </>
          )}

          <div className="relative z-20">
            <div className="max-w-3xl">
              <CrossfadeText keyId={activeSlide.id}>
                <div className="mb-2.5 flex items-center gap-2 text-[13.5px] font-semibold tracking-[0.04em] text-white/88">
                  <span
                    className="h-2 w-2 rounded-full"
                    style={{ backgroundColor: isAnimeSlide ? '#ff4d8d' : '#6ccff6' }}
                  />
                  <span>{activeSlide.channelLabel}</span>
                </div>

                <h1 className="font-cinema-title text-[52px] leading-[1.08] font-bold tracking-[-0.03em] text-white drop-shadow-[0_4px_22px_rgba(0,0,0,0.72)]">
                  {activeSlide.title}
                </h1>

                <div className="mt-3 flex flex-wrap items-center gap-2.5 text-[16px] font-semibold">
                  <span
                    className="font-editorial-num text-[20px] leading-none tabular-nums"
                    style={{ color: isAnimeSlide ? '#ff7ab0' : '#6ccff6' }}
                  >
                    {activeSlide.scoreLabel}
                  </span>
                  <span className="text-white/35">·</span>
                  <span className="tabular-nums text-white/90">{activeSlide.yearLabel}</span>
                  <span className="text-white/35">·</span>
                  <span className="text-white/88">{activeSlide.metaSummary}</span>
                </div>

                <p className="mt-3 line-clamp-2 max-w-2xl text-[16px] leading-relaxed text-white/80 drop-shadow-[0_1px_10px_rgba(0,0,0,0.65)]">
                  {activeSlide.description}
                </p>
              </CrossfadeText>

              <div className="mt-6 flex items-center gap-3.5">
                <button
                  type="button"
                  onClick={() => openHeroDetail(activeSlide)}
                  className="prism-focus-cta flex h-13 items-center gap-2 rounded-full px-8 text-[16px] font-bold"
                >
                  <Info className="h-4.5 w-4.5" />
                  <span>{isAnimeSlide ? '查看番剧详情' : '查看作品详情'}</span>
                </button>
                <button
                  type="button"
                  onClick={() => searchHeroSources(activeSlide)}
                  className="btn-cinema-frosted flex h-13 items-center gap-2 rounded-full px-7 text-[15.5px] font-semibold text-white"
                >
                  <Search className="h-4.5 w-4.5" />
                  <span>全站检索</span>
                </button>
                <button
                  type="button"
                  onClick={() => onToggleFavorite(activeSlide.favoriteId)}
                  aria-label={heroFav ? `取消收藏 ${activeSlide.title}` : `加入片单 ${activeSlide.title}`}
                  className={`btn-cinema-frosted flex h-13 w-13 items-center justify-center rounded-full ${
                    heroFav ? (isAnimeSlide ? 'text-[#ff7ab0]' : 'text-[#6ccff6]') : 'text-white'
                  }`}
                >
                  <Heart className={`h-5 w-5 ${heroFav ? 'fill-current' : ''}`} />
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setHeroIdx((i) => (i + 1) % heroSlides.length);
                    onNotify('已切换放映室焦点推荐');
                  }}
                  aria-label="切换推荐焦点"
                  className="btn-cinema-frosted flex h-13 w-13 items-center justify-center rounded-full text-white"
                >
                  <RefreshCw className="h-4.5 w-4.5" />
                </button>
              </div>
            </div>

            {/* TV 10-foot Focus Switcher Strip */}
            <div className="mt-6 flex flex-wrap items-center gap-2.5">
              {heroSlides.map((item, idx) => {
                const active = idx === safeIdx;
                return (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => setHeroIdx(idx)}
                    className={`flex h-10 items-center gap-2 rounded-full px-4 text-[14px] font-semibold transition-all ${
                      active
                        ? 'bg-white text-[#090a0e] shadow-lg'
                        : 'bg-white/10 text-white/78 ring-1 ring-white/15 hover:bg-white/18 hover:text-white'
                    }`}
                  >
                    <span
                      className="h-1.5 w-1.5 shrink-0 rounded-full"
                      style={{
                        backgroundColor:
                          item.kind === 'bangumi' ? '#ff4d8d' : active ? '#2563eb' : '#6ccff6',
                      }}
                    />
                    <span className="max-w-[160px] truncate">{item.title}</span>
                  </button>
                );
              })}
            </div>
          </div>
        </section>
      )}

      {isPhone && (
        <div className={isDark ? '' : 'px-4 pt-2'}>
          <section
            data-testid="home-hero-stage"
            data-hero-posture={isDark ? 'full-bleed' : 'rounded-card'}
            className={
              isDark
                ? 'relative h-[380px] w-full overflow-hidden bg-[#080a0f] text-white'
                : 'relative h-[272px] w-full overflow-hidden rounded-[22px] bg-[#080a0f] text-white shadow-[0_18px_38px_-18px_rgba(15,23,42,0.34)] ring-1 ring-black/10'
            }
          >
            <CrossfadeBackdrop
              src={activeBackdropUrl}
              alt={activeSlide.title}
              ambientHue={activeSlide.ambientHue}
            />
            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-0 z-10"
              style={{
                background: isDark
                  ? 'var(--veil-hero-phone)'
                  : 'linear-gradient(180deg, rgba(8,10,16,0.22) 0%, rgba(8,10,16,0.48) 46%, rgba(8,10,16,0.92) 100%)',
              }}
            />

            <div
              className={`relative z-20 flex h-full flex-col justify-between px-4 ${
                isDark ? 'pt-11 pb-4' : 'pt-4 pb-4'
              }`}
            >
              {/* Dark Mode overlays Phone's top brand & action bar inside full-bleed Hero; Light Mode shows clean top channel kicker */}
              {isDark ? (
                <div>{phoneDarkHeroHeader}</div>
              ) : (
                <div className="flex items-center gap-1.5 text-[11px] font-semibold tracking-[0.04em] text-white/90">
                  <span
                    className="h-1.5 w-1.5 rounded-full"
                    style={{ backgroundColor: isAnimeSlide ? '#ff4d8d' : '#6ccff6' }}
                  />
                  <span>{activeSlide.channelLabel}</span>
                </div>
              )}

              <div>
                <div className="flex items-end justify-between gap-2.5">
                  <div className="min-w-0 flex-1">
                    <CrossfadeText keyId={activeSlide.id}>
                      {isDark && (
                        <div className="mb-1 flex items-center gap-1.5 text-[11px] font-semibold text-white/88">
                          <span
                            className="h-1.5 w-1.5 rounded-full"
                            style={{ backgroundColor: isAnimeSlide ? '#ff4d8d' : '#6ccff6' }}
                          />
                          <span>{activeSlide.channelLabel}</span>
                        </div>
                      )}
                      <h1 className="font-cinema-title truncate text-[23px] leading-tight font-bold text-white drop-shadow-[0_2px_10px_rgba(0,0,0,0.65)]">
                        {activeSlide.title}
                      </h1>
                      <div className="mt-1 flex items-center gap-1.5 text-[11.5px] font-medium text-white/88">
                        <span
                          className="font-editorial-num shrink-0 whitespace-nowrap font-bold tabular-nums"
                          style={{ color: isAnimeSlide ? '#ff7ab0' : '#6ccff6' }}
                        >
                          {activeSlide.scoreLabel}
                        </span>
                        <span className="shrink-0 text-white/40">·</span>
                        <span className="shrink-0 whitespace-nowrap tabular-nums">{activeSlide.yearLabel}</span>
                        <span className="shrink-0 text-white/40">·</span>
                        <span className="min-w-0 truncate">{activeSlide.metaSummary}</span>
                      </div>
                    </CrossfadeText>
                  </div>

                  <button
                    type="button"
                    onClick={() => openHeroDetail(activeSlide)}
                    className="btn-primary-cinema flex h-9.5 shrink-0 items-center gap-1.5 rounded-full px-3.5 text-[12px] font-bold"
                  >
                    <Info className="h-3.5 w-3.5" />
                    <span>查看详情</span>
                  </button>
                </div>

                {/* Utility Row: Slide Dots Left + 全站检索 & Favorite Right */}
                <div className="mt-3 flex items-center justify-between gap-2">
                  <div className="flex items-center gap-1.5">
                    {heroSlides.map((item, idx) => (
                      <button
                        key={item.id}
                        type="button"
                        onClick={() => setHeroIdx(idx)}
                        aria-label={`切换焦点 ${item.title}`}
                        className={`h-1.5 rounded-full transition-all ${
                          idx === safeIdx
                            ? item.kind === 'bangumi'
                              ? 'w-5 bg-[#ff7ab0]'
                              : 'w-5 bg-white'
                            : 'w-1.5 bg-white/40'
                        }`}
                      />
                    ))}
                  </div>

                  <div className="flex items-center gap-1.5">
                    <button
                      type="button"
                      onClick={() => searchHeroSources(activeSlide)}
                      className="btn-cinema-frosted flex h-8 items-center gap-1 rounded-full px-3 text-[11.5px] font-semibold"
                    >
                      <Search className="h-3 w-3" />
                      <span>全站检索</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => onToggleFavorite(activeSlide.favoriteId)}
                      aria-label={heroFav ? `取消收藏 ${activeSlide.title}` : `收藏 ${activeSlide.title}`}
                      className={`btn-cinema-frosted flex h-8 w-8 items-center justify-center rounded-full ${
                        heroFav ? (isAnimeSlide ? 'text-[#ff7ab0]' : 'text-[#6ccff6]') : 'text-white'
                      }`}
                    >
                      <Heart className={`h-3.5 w-3.5 ${heroFav ? 'fill-current' : ''}`} />
                    </button>
                  </div>
                </div>
              </div>
            </div>
          </section>
        </div>
      )}

      {/* =====================================================================
          AGGREGATED SHELVES STACK
          2. 继续观看 · 3. 我的片单 · 4. 追剧精选 · 5. 追番精选 · 6. 热门网络直播
          (Explicitly NO TV Live & NO per-episode search)
         ===================================================================== */}
      <div className={isTv ? 'mt-7 space-y-10' : isDesktop ? 'mt-7 space-y-9' : 'mt-5 space-y-6'}>
        {/* 2. CONTINUE WATCHING */}
        {continueItems.length > 0 && (
          <section className={padX} aria-label="继续观看">
            <div className={isPhone ? 'mb-2.5 flex items-center justify-between' : 'mb-3.5 flex items-center justify-between'}>
              <div className="flex items-baseline gap-2.5">
                <h2 className={headingClass}>继续观看</h2>
                {isTv && (
                  <span className={`text-[13px] ${isDark ? 'text-white/50' : 'text-[var(--ink-3)]'}`}>
                    确认键一键续播上次进度
                  </span>
                )}
              </div>
              <button type="button" onClick={onNavigateRecords} className={ctaLinkClass}>
                <span>全部记录</span>
                <ChevronRight className="h-3.5 w-3.5" />
              </button>
            </div>

            <div
              className={
                isPhone
                  ? 'no-scrollbar flex gap-2.5 overflow-x-auto pb-1'
                  : isTv
                    ? 'grid grid-cols-4 gap-5'
                    : 'grid grid-cols-4 gap-4'
              }
            >
              {continueItems.map(({ rec, title }) => (
                <button
                  key={rec.id}
                  type="button"
                  onClick={() => onPlayTitle(title, rec.episode, rec.siteName)}
                  className={isPhone ? 'w-[168px] shrink-0 text-left' : 'group text-left'}
                >
                  <div
                    className={`relative aspect-video overflow-hidden border bg-black transition-all duration-200 ${
                      isTv
                        ? `rounded-[14px] group-hover:scale-[1.03] ${
                            isDark
                              ? 'border-white/14 group-hover:border-[#6ccff6]'
                              : 'border-[var(--hairline)] shadow-xs group-hover:border-[var(--accent)]'
                          }`
                        : isDesktop
                          ? 'rounded-[12px] border-[var(--hairline)] shadow-[0_6px_16px_-8px_rgba(17,19,26,0.22)] group-hover:-translate-y-0.5'
                          : 'rounded-[11px] border-[var(--hairline)]'
                    }`}
                  >
                    <img
                      src={ART_URL[rec.bd]}
                      alt={rec.title}
                      referrerPolicy="no-referrer"
                      className="h-full w-full object-cover transition-transform duration-400 group-hover:scale-[1.04]"
                    />
                    <span
                      className={`absolute flex items-center justify-center rounded-full bg-black/70 text-white backdrop-blur-xs ${
                        isTv
                          ? 'right-2.5 bottom-3 h-8 w-8'
                          : isPhone
                            ? 'right-1.5 bottom-2 h-6 w-6'
                            : 'right-2 bottom-2.5 h-7 w-7 opacity-0 transition-opacity group-hover:opacity-100'
                      }`}
                    >
                      <Play className="ml-0.5 h-3 w-3 fill-current" />
                    </span>
                    <div
                      className={`absolute right-0 bottom-0 left-0 bg-white/25 ${
                        isTv ? 'h-1' : 'h-[3px]'
                      }`}
                    >
                      <div
                        className="prism-progress h-full"
                        style={{ width: `${rec.progressPct}%` }}
                      />
                    </div>
                  </div>
                  <div
                    className={`truncate font-bold transition-colors ${
                      isTv
                        ? `mt-2.5 text-[15px] ${isDark ? 'text-white group-hover:text-[#6ccff6]' : 'text-[var(--ink-1)] group-hover:text-[var(--accent)]'}`
                        : isDesktop
                          ? 'mt-2 text-[13.5px] text-[var(--ink-1)] group-hover:text-[var(--accent)]'
                          : 'mt-1.5 text-[12.5px] text-[var(--ink-1)]'
                    }`}
                  >
                    {rec.title}
                  </div>
                  <div
                    className={`font-tech mt-0.5 truncate tabular-nums ${
                      isTv
                        ? `text-[12.5px] ${isDark ? 'text-white/58' : 'text-[var(--ink-3)]'}`
                        : isDesktop
                          ? 'text-[11.5px] text-[var(--ink-3)]'
                          : 'text-[10.5px] text-[var(--ink-3)]'
                    }`}
                  >
                    {rec.totalEpisodes > 1 ? `第 ${rec.episode} 集` : '正片'} · {rec.remainingText}
                  </div>
                </button>
              ))}
            </div>
          </section>
        )}

        {/* 3. UNIFIED WATCHLIST / FAVORITES QUICK STRIP (TMDB + Bangumi) */}
        <section className={padX} aria-label="我的片单">
          <div className={isPhone ? 'mb-2.5 flex items-center justify-between' : 'mb-3.5 flex items-center justify-between'}>
            <div className="flex items-baseline gap-2.5">
              <h2 className={headingClass}>我的片单</h2>
              <span
                className={`font-tech tabular-nums ${
                  isTv
                    ? `text-[13px] ${isDark ? 'text-white/52' : 'text-[var(--ink-3)]'}`
                    : isDesktop
                      ? 'text-[12px] text-[var(--ink-3)]'
                      : 'text-[11px] text-[var(--ink-3)]'
                }`}
              >
                {isPhone
                  ? `${totalWatchlistCount} 部已藏`
                  : `${totalWatchlistCount} 部已藏 · 追剧与追番同步`}
              </span>
            </div>
            <button type="button" onClick={onNavigateWatchlist} className={ctaLinkClass}>
              <span>全部片单</span>
              <ChevronRight className="h-3.5 w-3.5" />
            </button>
          </div>

          {watchlistEntries.length === 0 ? (
            <div
              className={`flex flex-wrap items-center justify-between gap-4 rounded-[16px] border px-5 py-4 ${
                isTv && isDark
                  ? 'border-white/12 bg-white/[0.04]'
                  : 'border-[var(--hairline)] bg-[var(--surface-elevated)]'
              }`}
            >
              <div className="flex items-center gap-3">
                <Bookmark className="h-5 w-5 shrink-0 text-[var(--accent)]" />
                <div>
                  <div className={`text-[14px] font-semibold ${isTv && isDark ? 'text-white' : 'text-[var(--ink-1)]'}`}>
                    片单暂未收藏作品
                  </div>
                  <div className={`text-[12px] ${isTv && isDark ? 'text-white/58' : 'text-[var(--ink-3)]'}`}>
                    在追剧或追番中点亮红心，将在此处实时聚合直达。
                  </div>
                </div>
              </div>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={onNavigateDrama}
                  className="btn-ui-subtle h-8.5 rounded-full px-4 text-[12px] font-semibold"
                >
                  去追剧看看
                </button>
                <button
                  type="button"
                  onClick={onNavigateAnime}
                  className="btn-ui-subtle h-8.5 rounded-full px-4 text-[12px] font-semibold"
                >
                  去追番看看
                </button>
              </div>
            </div>
          ) : (
            <div
              className={
                isPhone
                  ? 'no-scrollbar flex gap-2.5 overflow-x-auto pb-1'
                  : isTv
                    ? 'grid grid-cols-6 gap-5'
                    : 'grid grid-cols-6 gap-4'
              }
            >
              {watchlistEntries.map((entry) => {
                const isBgm = entry.kind === 'bangumi';
                return (
                  <button
                    key={entry.id}
                    type="button"
                    onClick={() => {
                      if (isBgm && entry.bangumiSubject) {
                        onOpenBangumiDetail(entry.bangumiSubject);
                      } else if (entry.tmdbTitle) {
                        onOpenTmdbDetail(entry.tmdbTitle);
                      }
                    }}
                    className={isPhone ? 'w-[112px] shrink-0 text-left' : 'group text-left'}
                  >
                    <div
                      className={`relative aspect-[2/3] overflow-hidden border transition-all duration-200 ${
                        isTv
                          ? `rounded-[14px] group-hover:scale-[1.03] ${
                              isDark
                                ? `border-white/14 bg-white/5 ${isBgm ? 'group-hover:border-[#ff7ab0]' : 'group-hover:border-[#6ccff6]'}`
                                : `border-[var(--hairline)] bg-[var(--surface-subtle)] shadow-xs ${isBgm ? 'group-hover:border-[#ff4d8d]' : 'group-hover:border-[var(--accent)]'}`
                            }`
                          : isDesktop
                            ? 'rounded-[12px] border-[var(--hairline)] bg-[var(--surface-subtle)] shadow-[0_6px_18px_-8px_rgba(17,19,26,0.18)] group-hover:-translate-y-1 group-hover:shadow-[0_14px_28px_-10px_rgba(17,19,26,0.28)]'
                            : 'rounded-[10px] border-[var(--hairline)] bg-[var(--surface-subtle)] shadow-xs'
                      }`}
                    >
                      <img
                        src={ART_URL[entry.posterKey] ?? ART_URL.p_autumn}
                        alt={entry.title}
                        referrerPolicy="no-referrer"
                        className="h-full w-full object-cover transition-transform duration-400 group-hover:scale-[1.04]"
                      />
                    </div>
                    <div
                      className={`truncate font-bold transition-colors ${
                        isTv
                          ? `mt-2.5 text-[15px] ${isDark ? 'text-white group-hover:text-[#6ccff6]' : 'text-[var(--ink-1)] group-hover:text-[var(--accent)]'}`
                          : isDesktop
                            ? 'mt-2 text-[13.5px] text-[var(--ink-1)] group-hover:text-[var(--accent)]'
                            : 'mt-1.5 text-[12.5px] text-[var(--ink-1)]'
                      }`}
                    >
                      {entry.title}
                    </div>
                    <div
                      className={`mt-0.5 truncate tabular-nums ${
                        isTv
                          ? `text-[12px] ${isDark ? 'text-white/55' : 'text-[var(--ink-3)]'}`
                          : isDesktop
                            ? 'text-[11.5px] text-[var(--ink-3)]'
                            : 'text-[10.5px] text-[var(--ink-3)]'
                      }`}
                    >
                      <span
                        className="font-semibold"
                        style={{
                          color: isBgm
                            ? isDark
                              ? '#ff7ab0'
                              : '#e11d74'
                            : isDark
                              ? '#6ccff6'
                              : 'var(--accent)',
                        }}
                      >
                        {entry.channelLabel}
                      </span>
                      <span className="mx-1 opacity-45">·</span>
                      <span>{entry.metaText}</span>
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </section>

        {/* 4. DRAMA & FILM HIGHLIGHTS (TMDB) */}
        <section className={padX} aria-label="追剧精选">
          <div className={isPhone ? 'mb-2.5 flex items-center justify-between' : 'mb-3.5 flex items-center justify-between'}>
            <div className="flex items-baseline gap-2.5">
              <h2 className={headingClass}>追剧精选</h2>
              {!isPhone && (
                <span className={`text-[12.5px] ${isTv && isDark ? 'text-white/50' : 'text-[var(--ink-3)]'}`}>
                  TMDB 院线电影与口碑热播剧集
                </span>
              )}
            </div>
            <button type="button" onClick={onNavigateDrama} className={ctaLinkClass}>
              <span>进入追剧</span>
              <ChevronRight className="h-3.5 w-3.5" />
            </button>
          </div>

          <div
            className={
              isPhone
                ? 'no-scrollbar flex gap-2.5 overflow-x-auto pb-1'
                : isTv
                  ? 'grid grid-cols-6 gap-5'
                  : 'grid grid-cols-6 gap-4'
            }
          >
            {dramaHighlights.map((item) => (
              <button
                key={`home-drama-${item.id}`}
                type="button"
                onClick={() => onOpenTmdbDetail(item)}
                className={isPhone ? 'w-[112px] shrink-0 text-left' : 'group text-left'}
              >
                <div
                  className={`relative aspect-[2/3] overflow-hidden border transition-all duration-200 ${
                    isTv
                      ? `rounded-[14px] group-hover:scale-[1.03] ${
                          isDark
                            ? 'border-white/14 bg-white/5 group-hover:border-[#6ccff6]'
                            : 'border-[var(--hairline)] bg-[var(--surface-subtle)] shadow-xs group-hover:border-[var(--accent)]'
                        }`
                      : isDesktop
                        ? 'rounded-[12px] border-[var(--hairline)] bg-[var(--surface-subtle)] shadow-[0_6px_18px_-8px_rgba(17,19,26,0.18)] group-hover:-translate-y-1 group-hover:shadow-[0_14px_28px_-10px_rgba(17,19,26,0.28)]'
                        : 'rounded-[10px] border-[var(--hairline)] bg-[var(--surface-subtle)] shadow-xs'
                  }`}
                >
                  <img
                    src={ART_URL[item.po]}
                    alt={item.t}
                    referrerPolicy="no-referrer"
                    className="h-full w-full object-cover transition-transform duration-400 group-hover:scale-[1.04]"
                  />
                </div>
                <div
                  className={`truncate font-bold transition-colors ${
                    isTv
                      ? `mt-2.5 text-[15px] ${isDark ? 'text-white group-hover:text-[#6ccff6]' : 'text-[var(--ink-1)] group-hover:text-[var(--accent)]'}`
                      : isDesktop
                        ? 'mt-2 text-[13.5px] text-[var(--ink-1)] group-hover:text-[var(--accent)]'
                        : 'mt-1.5 text-[12.5px] text-[var(--ink-1)]'
                  }`}
                >
                  {item.t}
                </div>
                <div
                  className={`mt-0.5 truncate tabular-nums ${
                    isTv
                      ? `text-[12px] ${isDark ? 'text-white/55' : 'text-[var(--ink-3)]'}`
                      : isDesktop
                        ? 'text-[11.5px] text-[var(--ink-3)]'
                        : 'text-[10.5px] text-[var(--ink-3)]'
                  }`}
                >
                  {isPhone ? `${item.year} · TMDB ${item.score}` : formatTmdbPosterMeta(item)}
                </div>
              </button>
            ))}
          </div>
        </section>

        {/* 5. ANIME SEASONAL HIGHLIGHTS (Bangumi) */}
        <section className={padX} aria-label="追番精选">
          <div className={isPhone ? 'mb-2.5 flex items-center justify-between' : 'mb-3.5 flex items-center justify-between'}>
            <div className="flex items-center gap-2">
              <span className="h-3.5 w-[3px] rounded-full bg-[#ff4d8d]" aria-hidden="true" />
              <h2 className={headingClass}>追番精选</h2>
              {!isPhone && (
                <span className={`ml-0.5 text-[12.5px] ${isTv && isDark ? 'text-white/50' : 'text-[var(--ink-3)]'}`}>
                  Bangumi 当季热播与高口碑新番
                </span>
              )}
            </div>
            <button
              type="button"
              onClick={onNavigateAnime}
              className={`${ctaLinkClass} ${isDark ? 'hover:!text-[#ff7ab0]' : 'hover:!text-[#e11d74]'}`}
            >
              <span>进入追番</span>
              <ChevronRight className="h-3.5 w-3.5" />
            </button>
          </div>

          <div
            className={
              isPhone
                ? 'no-scrollbar flex gap-2.5 overflow-x-auto pb-1'
                : isTv
                  ? 'grid grid-cols-6 gap-5'
                  : 'grid grid-cols-6 gap-4'
            }
          >
            {animeHighlights.map((subj) => {
              const titleText = subj.name_cn || subj.name;
              const weekday = formatBangumiWeekdayShort(subj.airWeekday, subj.seasonLabel);
              return (
                <button
                  key={`home-bgm-${subj.id}`}
                  type="button"
                  onClick={() => onOpenBangumiDetail(subj)}
                  className={isPhone ? 'w-[112px] shrink-0 text-left' : 'group text-left'}
                >
                  <div
                    className={`relative aspect-[2/3] overflow-hidden border transition-all duration-200 ${
                      isTv
                        ? `rounded-[14px] group-hover:scale-[1.03] ${
                            isDark
                              ? 'border-white/14 bg-white/5 group-hover:border-[#ff7ab0]'
                              : 'border-[var(--hairline)] bg-[var(--surface-subtle)] shadow-xs group-hover:border-[#ff4d8d]'
                          }`
                        : isDesktop
                          ? 'rounded-[12px] border-[var(--hairline)] bg-[var(--surface-subtle)] shadow-[0_6px_18px_-8px_rgba(17,19,26,0.18)] group-hover:-translate-y-1 group-hover:border-[#ff4d8d]/45 group-hover:shadow-[0_14px_28px_-10px_rgba(255,77,141,0.22)]'
                          : 'rounded-[10px] border-[var(--hairline)] bg-[var(--surface-subtle)] shadow-xs'
                    }`}
                  >
                    <img
                      src={ART_URL[subj.cover] ?? ART_URL.p_anime}
                      alt={titleText}
                      referrerPolicy="no-referrer"
                      className="h-full w-full object-cover transition-transform duration-400 group-hover:scale-[1.04]"
                    />
                  </div>
                  <div
                    className={`truncate font-bold transition-colors ${
                      isTv
                        ? `mt-2.5 text-[15px] ${isDark ? 'text-white group-hover:text-[#ff7ab0]' : 'text-[var(--ink-1)] group-hover:text-[#e11d74]'}`
                        : isDesktop
                          ? `mt-2 text-[13.5px] text-[var(--ink-1)] ${isDark ? 'group-hover:text-[#ff7ab0]' : 'group-hover:text-[#e11d74]'}`
                          : 'mt-1.5 text-[12.5px] text-[var(--ink-1)]'
                    }`}
                  >
                    {titleText}
                  </div>
                  <div
                    className={`mt-0.5 truncate tabular-nums ${
                      isTv
                        ? `text-[12px] ${isDark ? 'text-white/55' : 'text-[var(--ink-3)]'}`
                        : isDesktop
                          ? 'text-[11.5px] text-[var(--ink-3)]'
                          : 'text-[10.5px] text-[var(--ink-3)]'
                    }`}
                  >
                    {weekday} · BGM {subj.rating.score.toFixed(1)}
                  </div>
                </button>
              );
            })}
          </div>
        </section>

        {/* 6. ONLINE LIVE STREAMS PREVIEW (Single restrained row — NO platform tab sprawl, NO TV Live) */}
        <section className={padX} aria-label="热门网络直播">
          <div className={isPhone ? 'mb-2.5 flex items-center justify-between' : 'mb-3.5 flex items-center justify-between'}>
            <div className="flex items-center gap-2">
              <Radio className="h-4 w-4 text-[#ef4444]" aria-hidden="true" />
              <h2 className={headingClass}>热门网络直播</h2>
              {!isPhone && (
                <span className={`ml-0.5 text-[12.5px] ${isTv && isDark ? 'text-white/50' : 'text-[var(--ink-3)]'}`}>
                  跨平台精选开播间
                </span>
              )}
            </div>
            <button type="button" onClick={onNavigateNetLive} className={ctaLinkClass}>
              <span>全部直播</span>
              <ChevronRight className="h-3.5 w-3.5" />
            </button>
          </div>

          <div
            className={
              isPhone
                ? 'no-scrollbar flex gap-2.5 overflow-x-auto pb-1'
                : isTv
                  ? 'grid grid-cols-4 gap-5'
                  : 'grid grid-cols-4 gap-4'
            }
          >
            {liveRooms.map((room) => (
              <button
                key={room.id}
                type="button"
                onClick={() => onSelectLiveRoom(room)}
                className={isPhone ? 'w-[208px] shrink-0 text-left' : 'group text-left'}
              >
                <div
                  className={`relative aspect-video overflow-hidden border bg-[#0c0e14] transition-all duration-200 ${
                    isTv
                      ? `rounded-[14px] group-hover:scale-[1.03] ${
                          isDark
                            ? 'border-white/14 group-hover:border-[#6ccff6]'
                            : 'border-[var(--hairline)] shadow-xs group-hover:border-[var(--accent)]'
                        }`
                      : isDesktop
                        ? 'rounded-[12px] border-[var(--hairline)] shadow-[0_6px_16px_-8px_rgba(17,19,26,0.22)] group-hover:-translate-y-0.5'
                        : 'rounded-[11px] border-[var(--hairline)]'
                  }`}
                >
                  <img
                    src={ART_URL[room.cover] ?? ART_URL.w_concert}
                    alt={room.title}
                    referrerPolicy="no-referrer"
                    className="h-full w-full object-cover transition-transform duration-400 group-hover:scale-[1.04]"
                  />
                  {/* Subtle top & bottom gradient scrims for crisp legibility */}
                  <div
                    aria-hidden="true"
                    className="pointer-events-none absolute inset-0 bg-gradient-to-t from-black/72 via-transparent to-black/38"
                  />
                  {/* Minimal Top-Left LIVE Status + Viewer Count */}
                  <div className="absolute top-2 left-2.5 flex items-center gap-1.5 text-[11px] font-semibold text-white drop-shadow-[0_1px_4px_rgba(0,0,0,0.85)]">
                    <span className="h-1.5 w-1.5 rounded-full bg-[#ef4444]" />
                    <span className="font-tech tracking-[0.04em]">LIVE</span>
                    <span className="text-white/50">·</span>
                    <span className="font-tech tabular-nums">{formatViewerCount(room.viewerCount)}</span>
                  </div>
                  {/* Unboxed Bottom-Right Platform Origin Text */}
                  <div className="absolute right-2.5 bottom-2 text-[11px] font-semibold text-white/92 drop-shadow-[0_1px_4px_rgba(0,0,0,0.9)]">
                    {room.platformLabel}
                  </div>
                </div>

                <div
                  className={`truncate font-bold transition-colors ${
                    isTv
                      ? `mt-2.5 text-[15px] ${isDark ? 'text-white group-hover:text-[#6ccff6]' : 'text-[var(--ink-1)] group-hover:text-[var(--accent)]'}`
                      : isDesktop
                        ? 'mt-2 text-[13.5px] text-[var(--ink-1)] group-hover:text-[var(--accent)]'
                        : 'mt-1.5 text-[12.5px] text-[var(--ink-1)]'
                  }`}
                >
                  {room.title}
                </div>
                <div
                  className={`mt-0.5 truncate ${
                    isTv
                      ? `text-[12.5px] ${isDark ? 'text-white/58' : 'text-[var(--ink-3)]'}`
                      : isDesktop
                        ? 'text-[11.5px] text-[var(--ink-3)]'
                        : 'text-[10.5px] text-[var(--ink-3)]'
                  }`}
                >
                  {room.streamerName} · {room.category}
                </div>
              </button>
            ))}
          </div>
        </section>
      </div>
    </div>
  );
}
