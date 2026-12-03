import { useEffect, useMemo, useRef, useState } from 'react';
import { motion } from 'motion/react';
import {
  ChevronLeft,
  ChevronRight,
  Disc,
  Film,
  Heart,
  Info,
  Layers,
  LayoutGrid,
  Minus,
  Play,
  Search,
  Square,
  Star,
  User,
  X,
} from 'lucide-react';
import { ART_URL } from '../../data/catalog';
import type { TitleItem, TmdbCrewMember } from '../../lib/tvboxLogic';
import type { PlatformId, ThemeMode } from '../StageBar';
import { CrossfadeBackdrop } from '../shared/CrossfadeStage';

interface TmdbDetailPageProps {
  title: TitleItem;
  allTitles: TitleItem[];
  platform: PlatformId;
  theme?: ThemeMode;
  favorite: boolean;
  canGoPrevInStack: boolean;
  onBackStack: () => void;
  onClose: () => void;
  onToggleFavorite: (id: string) => void;
  onSearchSources: (query: string, anchorTitle: TitleItem) => void;
  onOpenRecommendation: (nextTitle: TitleItem) => void;
  onOpenPerson?: (personName: string) => void;
  onPlayTrailer: (title: TitleItem) => void;
}

const PORTRAIT_BACKDROPS = [
  'linear-gradient(160deg, #3b4a5e 0%, #1d2532 55%, #111620 100%)',
  'linear-gradient(160deg, #5c4033 0%, #2d1f1a 55%, #16100e 100%)',
  'linear-gradient(160deg, #2b4c5e 0%, #182b37 55%, #0e1920 100%)',
  'linear-gradient(160deg, #543845 0%, #2a1c24 55%, #150e13 100%)',
  'linear-gradient(160deg, #3e5245 0%, #1e2a23 55%, #101613 100%)',
  'linear-gradient(160deg, #4b475e 0%, #242232 55%, #13121b 100%)',
];

const PORTRAIT_ART_CYCLE = [
  'p_autumn',
  'p_shanghai',
  'p_noir',
  'p_orbital',
  'p_bamboo',
  'p_desert',
  'p_arctic',
  'p_palace',
];

function getInitials(name: string): string {
  const clean = name.trim();
  if (!clean) return '?';
  if (/[\u4e00-\u9fa5]/.test(clean)) {
    return clean.slice(0, 2);
  }
  const parts = clean.split(/[\s·.]+/).filter(Boolean);
  if (parts.length >= 2) {
    return `${parts[0][0]}${parts[1][0]}`.toUpperCase();
  }
  return clean.slice(0, 2).toUpperCase();
}

function formatPosterSubtitle(item: TitleItem): string {
  const genres = item.genre
    .split('·')
    .map((g) => g.trim())
    .filter(Boolean)
    .slice(0, 2)
    .join('/');
  return `${item.year} · ${genres} · TMDB ${item.score}`;
}

export function TmdbDetailPage({
  title,
  allTitles,
  platform,
  theme = 'dark',
  favorite,
  canGoPrevInStack,
  onBackStack,
  onClose,
  onToggleFavorite,
  onSearchSources,
  onOpenRecommendation,
  onOpenPerson,
  onPlayTrailer,
}: TmdbDetailPageProps) {
  const isPhone = platform === 'phone';
  const isTV = platform === 'tv';
  const isDesktop = platform === 'desktop';
  const isDarkTV = isTV && theme === 'dark';

  const [selectedSeasonIdx, setSelectedSeasonIdx] = useState(0);
  const [creditsTab, setCreditsTab] = useState<'cast' | 'crew'>('cast');
  const [lightboxIdx, setLightboxIdx] = useState<number | null>(null);
  const [scrollTop, setScrollTop] = useState(0);
  const scrollRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    setSelectedSeasonIdx(0);
    setCreditsTab('cast');
    setLightboxIdx(null);
    setScrollTop(0);
    if (scrollRef.current) {
      scrollRef.current.scrollTop = 0;
    }
  }, [title.id]);

  const seasons = title.seasons ?? [];
  const activeSeason = seasons[selectedSeasonIdx] ?? seasons[0];

  const castList = useMemo(() => {
    if (title.cast && title.cast.length > 0) return title.cast;
    return [
      { name: '主演阵容', character: '主要角色' },
    ];
  }, [title.cast]);

  const crewList = useMemo<TmdbCrewMember[]>(() => {
    if (title.crew && title.crew.length > 0) return title.crew;
    const derived: TmdbCrewMember[] = [];
    (title.directors ?? []).forEach((name) => {
      derived.push({ name, job: '导演', department: 'Directing' });
    });
    (title.writers ?? []).forEach((name) => {
      derived.push({ name, job: '编剧', department: 'Writing' });
    });
    if (derived.length < 4) {
      derived.push(
        { name: '林海', job: '摄影指导', department: 'Camera' },
        { name: '陈思语', job: '原创配乐', department: 'Sound' },
        { name: '周文博', job: '美术指导', department: 'Art' }
      );
    }
    return derived;
  }, [title.crew, title.directors, title.writers]);

  const collectionItems = useMemo(() => {
    if (!title.collectionIds?.length) return [];
    return title.collectionIds
      .map((id) => allTitles.find((t) => t.id === id))
      .filter((t): t is TitleItem => Boolean(t));
  }, [title.collectionIds, allTitles]);

  const similarItems = useMemo(() => {
    const genres = title.genre.split('·').map((g) => g.trim());
    return allTitles
      .filter((t) => t.id !== title.id)
      .sort((a, b) => {
        const aMatch = (a.type === title.type ? 2 : 0) + (genres.some((g) => a.genre.includes(g)) ? 3 : 0);
        const bMatch = (b.type === title.type ? 2 : 0) + (genres.some((g) => b.genre.includes(g)) ? 3 : 0);
        return bMatch - aMatch || Number(b.score) - Number(a.score);
      })
      .slice(0, 6);
  }, [allTitles, title]);

  const stills = useMemo(() => {
    const list = title.stills && title.stills.length > 0 ? title.stills : [title.bd, title.w];
    return Array.from(new Set(list));
  }, [title.stills, title.bd, title.w]);

  const genres = title.genre
    .split('·')
    .map((g) => g.trim())
    .filter(Boolean);

  const metaRuntime =
    title.mediaType === 'tv' || title.eps > 1
      ? `${seasons.length || 1} 季 · 共 ${title.eps} 集`
      : `${title.runtimeMinutes ?? Math.round(title.durationSec / 60)} 分钟`;

  const hasDifferentOriginal = Boolean(title.originalTitle && title.originalTitle !== title.t);
  const scrolledBar = scrollTop > (isPhone ? 130 : 180);

  const archiveRows = useMemo(
    () => [
      { k: '原名', v: title.originalTitle ?? title.t },
      { k: '语言', v: title.language ?? '汉语普通话' },
      { k: '出品国家/地区', v: title.country ?? title.region },
      { k: '制片公司', v: title.studios?.join(' / ') ?? '独立制片' },
      { k: '制作预算', v: title.budget ?? '未公开' },
      { k: '全球票房', v: title.revenue ?? (title.mediaType === 'tv' ? '流媒体独播' : '未公开') },
      { k: title.mediaType === 'tv' ? '首播日期' : '上映日期', v: title.releaseDate ?? title.year },
      { k: 'IMDb', v: title.imdbId ?? `tt${title.tmdbId ?? '000000'}` },
    ],
    [title]
  );

  const cardSurface = isDarkTV
    ? 'border border-white/12 bg-white/[0.06] backdrop-blur-xl'
    : 'border border-[var(--hairline)] bg-[var(--surface-elevated)] shadow-[0_1px_4px_rgba(17,19,26,0.04)]';

  const mutedText = isDarkTV ? 'text-white/58' : 'text-[var(--ink-3)]';
  const bodyText = isDarkTV ? 'text-white/82' : 'text-[var(--ink-2)]';
  const sectionIconColor = isDarkTV ? 'text-[#6ccff6]' : 'text-[var(--accent)]';

  return (
    <motion.div
      key={`tmdb-detail-${platform}-${title.id}`}
      initial={{ opacity: 0, y: isPhone ? 14 : 6 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: 8 }}
      transition={{ duration: 0.22, ease: [0.16, 1, 0.3, 1] }}
      role="region"
      aria-label={`${title.t} TMDB 影片档案`}
      className={`absolute inset-0 z-[48] flex flex-col overflow-hidden ${
        isDarkTV ? 'bg-[#07080d] text-white' : 'bg-[var(--app-bg)] text-[var(--ink-1)]'
      }`}
    >
      {/* TV Persistent Full-Bleed Cinema Backdrop (Dark mode only; Light mode uses dissolving cinema Hero) */}
      {isDarkTV && (
        <>
          <CrossfadeBackdrop src={ART_URL[title.bd]} alt={title.t} ambientHue={title.ambientHue} />
          <div
            aria-hidden="true"
            className="pointer-events-none absolute inset-0 z-10"
            style={{
              background:
                'linear-gradient(180deg, rgba(7,8,13,0.58) 0%, rgba(7,8,13,0.36) 28%, rgba(7,8,13,0.88) 60%, #07080d 92%), linear-gradient(90deg, rgba(7,8,13,0.84) 0%, rgba(7,8,13,0.45) 48%, rgba(7,8,13,0.12) 100%)',
            }}
          />
        </>
      )}

      {/* =======================================================================
          FLOATING / STICKY TOP BAR (1:1 TmdbDetailPage.qml + Screenshots 2 & 3)
          ======================================================================= */}
      <header
        className={`absolute top-0 right-0 left-0 z-30 flex items-center justify-between gap-3 transition-all duration-200 ${
          isPhone
            ? `px-4 pt-10 pb-2.5 ${
                scrolledBar
                  ? 'border-b border-[var(--hairline)] bg-[var(--app-bg)]/92 backdrop-blur-xl'
                  : 'bg-gradient-to-b from-black/55 to-transparent'
              }`
            : isTV
              ? `h-[78px] px-14 pt-2 ${
                  scrolledBar
                    ? isDarkTV
                      ? 'border-b border-white/10 bg-[#07080d]/88 backdrop-blur-xl'
                      : 'border-b border-[var(--hairline)] bg-[var(--app-bg)]/92 backdrop-blur-xl'
                    : ''
                }`
              : `h-14 px-5 ${
                  scrolledBar
                    ? 'border-b border-[var(--hairline)] bg-[var(--app-bg)]/92 backdrop-blur-2xl'
                    : 'bg-transparent'
                }`
        }`}
      >
        <div className="flex min-w-0 items-center gap-3">
          <button
            type="button"
            onClick={canGoPrevInStack ? onBackStack : onClose}
            aria-label={canGoPrevInStack ? '返回上一部' : '返回'}
            className={`flex shrink-0 items-center justify-center gap-1 rounded-full font-semibold whitespace-nowrap transition-colors ${
              isPhone
                ? scrolledBar
                  ? 'h-9 w-9 border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] text-[var(--ink-1)]'
                  : 'h-9 w-9 border border-white/22 bg-black/42 text-white backdrop-blur-md'
                : isTV
                  ? scrolledBar && !isDarkTV
                    ? 'h-10.5 border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-5 text-[14.5px] text-[var(--ink-1)] shadow-xs'
                    : 'btn-cinema-frosted h-10.5 px-5 text-[14.5px] text-white'
                  : scrolledBar
                    ? 'h-8.5 border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-3.5 text-[13px] text-[var(--ink-1)] shadow-xs hover:bg-[var(--surface-subtle)]'
                    : 'h-8.5 border border-white/22 bg-black/40 px-3.5 text-[13px] text-white backdrop-blur-md hover:bg-black/60'
            }`}
          >
            <ChevronLeft className="h-4 w-4 shrink-0" />
            {!isPhone && <span>{canGoPrevInStack ? '返回上一部' : '返回'}</span>}
          </button>

          {canGoPrevInStack && !isPhone && (
            <button
              type="button"
              onClick={onClose}
              className={`shrink-0 rounded-full text-[12.5px] font-medium whitespace-nowrap ${
                isTV
                  ? scrolledBar && !isDarkTV
                    ? 'btn-ui-subtle h-10.5 px-4 text-[var(--ink-2)]'
                    : 'btn-cinema-frosted h-10.5 px-4 text-white/80'
                  : scrolledBar
                    ? 'btn-ui-subtle h-8.5 px-3 text-[var(--ink-2)]'
                    : 'h-8.5 border border-white/20 bg-black/38 px-3 text-white/85 backdrop-blur-md hover:bg-black/58'
              }`}
            >
              关闭
            </button>
          )}

          {/* Title appears smoothly next to < 返回 when scrolled (Screenshot 3!) */}
          {scrolledBar && (
            <span
              className={`truncate font-bold ${
                isPhone
                  ? 'text-[14.5px] text-[var(--ink-1)]'
                  : isDarkTV
                    ? 'text-[16px] text-white'
                    : 'text-[15px] text-[var(--ink-1)]'
              }`}
            >
              {title.t}
            </span>
          )}
        </div>

        {/* Right Side: Mobile Favorite Circle OR Desktop Frameless Window Captions */}
        {isPhone ? (
          <button
            type="button"
            onClick={() => onToggleFavorite(title.id)}
            aria-label={favorite ? '取消收藏' : '收藏'}
            className={`flex h-9 w-9 shrink-0 items-center justify-center rounded-full transition-colors ${
              scrolledBar
                ? 'border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] text-[var(--ink-1)]'
                : 'border border-white/22 bg-black/42 text-white backdrop-blur-md'
            } ${favorite ? 'text-[#e11d48]' : ''}`}
          >
            <Heart className={`h-4 w-4 ${favorite ? 'fill-current' : ''}`} />
          </button>
        ) : isDesktop ? (
          <div
            aria-label="窗口控制"
            className={`flex items-center gap-0.5 ${
              scrolledBar ? 'text-[var(--ink-2)]' : 'text-white/80'
            }`}
          >
            <button
              type="button"
              onClick={onClose}
              aria-label="最小化"
              className="flex h-7 w-7 items-center justify-center rounded-[6px] hover:bg-black/10 dark:hover:bg-white/12"
            >
              <Minus className="h-3.5 w-3.5" />
            </button>
            <button
              type="button"
              onClick={onClose}
              aria-label="最大化"
              className="flex h-7 w-7 items-center justify-center rounded-[6px] hover:bg-black/10 dark:hover:bg-white/12"
            >
              <Square className="h-3 w-3" />
            </button>
            <button
              type="button"
              onClick={onClose}
              aria-label="关闭影片档案"
              className="flex h-7 w-7 items-center justify-center rounded-[6px] hover:bg-[var(--danger)] hover:text-white"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
        ) : null}
      </header>

      {/* =======================================================================
          SCROLLABLE TMDB DOSSIER BODY
          ======================================================================= */}
      <div
        ref={scrollRef}
        onScroll={(e) => setScrollTop(e.currentTarget.scrollTop)}
        className={`thin-scrollbar relative z-20 flex-1 overflow-y-auto ${
          isDarkTV ? 'px-14 pb-16' : 'pb-14'
        }`}
      >
        {/* HERO SECTION (Desktop & TV Light: Dissolves cleanly into var(--app-bg)) */}
        {(isDesktop || (isTV && !isDarkTV)) && (
          <section className={`relative w-full overflow-hidden ${isTV ? 'min-h-[456px]' : 'min-h-[422px]'}`}>
            <img
              src={ART_URL[title.bd]}
              alt={title.t}
              referrerPolicy="no-referrer"
              className="absolute inset-x-0 top-0 bottom-0.5 w-full object-cover object-center"
            />
            {/* Multi-stop legibility + bottom dissolve into var(--app-bg) */}
            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-0"
              style={{
                background:
                  'linear-gradient(90deg, rgba(8,10,16,0.78) 0%, rgba(8,10,16,0.44) 48%, rgba(8,10,16,0.16) 100%)',
              }}
            />
            <div
              aria-hidden="true"
              className="pointer-events-none absolute -inset-x-px -bottom-px top-0"
              style={{
                background:
                  'linear-gradient(180deg, rgba(8,10,16,0.34) 0%, rgba(8,10,16,0.08) 36%, rgba(8,10,16,0.18) 64%, color-mix(in srgb, var(--app-bg) 52%, transparent) 80%, color-mix(in srgb, var(--app-bg) 92%, transparent) 92%, var(--app-bg) 98%, var(--app-bg) 100%)',
              }}
            />

            <div className="relative z-10 flex items-end gap-7 px-10 pt-24 pb-10">
              <img
                src={ART_URL[title.po]}
                alt={title.t}
                referrerPolicy="no-referrer"
                className="h-[234px] w-[156px] shrink-0 rounded-[14px] object-cover shadow-[0_20px_48px_-12px_rgba(0,0,0,0.65)] ring-1 ring-white/25"
              />

              <div className="min-w-0 flex-1 pb-1 text-white">
                <h1 className="font-cinema-title text-[36px] leading-[1.12] font-bold tracking-[-0.025em] text-white drop-shadow-[0_4px_16px_rgba(0,0,0,0.65)]">
                  {title.t}
                </h1>

                {title.tagline && (
                  <div className="mt-1.5 text-[13.5px] italic text-white/82 drop-shadow-[0_1px_6px_rgba(0,0,0,0.6)]">
                    “{title.tagline}”
                  </div>
                )}

                {/* Rating + Vote Count + Cert + Year/Runtime + Cyan Status Pill */}
                <div className="mt-3 flex flex-wrap items-center gap-2.5 text-[13.5px] font-medium text-white/92 drop-shadow-[0_1px_6px_rgba(0,0,0,0.6)]">
                  <span className="font-editorial-num inline-flex items-center gap-1.5 text-[20px] leading-none font-bold text-[#6ccff6]">
                    <Star className="h-4.5 w-4.5 stroke-[2.2]" />
                    {title.score}
                  </span>
                  {title.voteCount && (
                    <span className="font-tech text-[12.5px] text-white/75">
                      ({title.voteCount.toLocaleString()}人评分)
                    </span>
                  )}
                  {title.certification && (
                    <span className="font-tech rounded-[6px] border border-white/35 bg-white/12 px-2 py-0.5 text-[11px] font-semibold text-white">
                      {title.certification}
                    </span>
                  )}
                  <span>
                    {title.year} · {metaRuntime}
                  </span>
                  <span className="rounded-[6px] border border-[#6ccff6]/45 bg-[#6ccff6]/18 px-2 py-0.5 text-[11px] font-semibold text-[#9ee8ff] backdrop-blur-xs">
                    {title.status ?? '已上映'}
                  </span>
                </div>

                {/* Genre Pills */}
                <div className="mt-2.5 flex flex-wrap items-center gap-2">
                  {genres.map((g) => (
                    <span
                      key={g}
                      className="rounded-full border border-white/22 bg-white/15 px-3 py-0.5 text-[12px] font-medium text-white/95 backdrop-blur-xs"
                    >
                      {g}
                    </span>
                  ))}
                </div>

                {/* Exact 4 Action Buttons (Screenshot 2: 全站搜索片源 + 搜原名 + 收藏 + 预告片) */}
                <div className="mt-4 flex flex-wrap items-center gap-2.5">
                  <button
                    type="button"
                    onClick={() => onSearchSources(title.t, title)}
                    className="btn-primary-cinema flex h-10.5 items-center gap-2 rounded-full px-5.5 text-[13.5px] font-bold"
                  >
                    <Search className="h-4 w-4 shrink-0" />
                    <span>全站搜索片源</span>
                  </button>

                  {hasDifferentOriginal && (
                    <button
                      type="button"
                      onClick={() => onSearchSources(title.originalTitle!, title)}
                      className="btn-cinema-frosted flex h-10.5 items-center justify-center rounded-full px-4.5 text-[13.5px] font-semibold"
                    >
                      搜原名
                    </button>
                  )}

                  <button
                    type="button"
                    onClick={() => onToggleFavorite(title.id)}
                    className={`btn-cinema-frosted flex h-10.5 items-center gap-1.5 rounded-full px-4.5 text-[13.5px] font-semibold ${
                      favorite ? 'border-[#6ccff6]/60 text-[#6ccff6]' : 'text-white'
                    }`}
                  >
                    <Heart className={`h-4 w-4 ${favorite ? 'fill-current' : ''}`} />
                    <span>{favorite ? '已收藏' : '收藏'}</span>
                  </button>

                  {title.trailerTitle && (
                    <button
                      type="button"
                      onClick={() => onPlayTrailer(title)}
                      className="btn-cinema-frosted flex h-10.5 items-center gap-1.5 rounded-full px-4.5 text-[13.5px] font-semibold"
                    >
                      <Play className="h-3.5 w-3.5 fill-current" />
                      <span>预告片</span>
                    </button>
                  )}
                </div>
              </div>
            </div>
          </section>
        )}

        {/* TV DARK HERO SECTION (1:1 TvTmdbDetailScreen.kt) */}
        {isDarkTV && (
          <section className="flex items-end gap-8 pt-24 pb-8">
            <img
              src={ART_URL[title.po]}
              alt={title.t}
              referrerPolicy="no-referrer"
              className="h-[294px] w-[196px] shrink-0 rounded-[16px] object-cover shadow-2xl ring-1 ring-white/22"
            />
            <div className="min-w-0 flex-1">
              <h1 className="font-cinema-title text-[46px] leading-[1.08] font-bold tracking-[-0.03em] text-white">
                {title.t}
              </h1>
              {(title.originalTitle || title.tagline) && (
                <div className="mt-2 flex flex-wrap items-center gap-2.5 text-[15px] text-white/72">
                  {title.originalTitle && <span>{title.originalTitle}</span>}
                  {title.originalTitle && title.tagline && <span className="text-white/30">·</span>}
                  {title.tagline && <span className="italic text-[#6ccff6]">“{title.tagline}”</span>}
                </div>
              )}
              <div className="mt-3.5 flex flex-wrap items-center gap-3 text-[15px] font-medium text-white/88">
                <span className="font-editorial-num inline-flex items-center gap-1.5 text-[24px] leading-none text-[#6ccff6]">
                  <Star className="h-5 w-5 stroke-[2.2]" />
                  {title.score}
                </span>
                {title.voteCount && (
                  <span className="font-tech text-[13.5px] text-white/62">
                    ({title.voteCount.toLocaleString()}人评分)
                  </span>
                )}
                {title.certification && (
                  <span className="font-tech rounded-[6px] border border-white/30 bg-white/10 px-2 py-0.5 text-[12px] font-semibold">
                    {title.certification}
                  </span>
                )}
                <span>
                  {title.year} · {metaRuntime}
                </span>
                <span className="rounded-[6px] border border-[#6ccff6]/45 bg-[#6ccff6]/16 px-2.5 py-0.5 text-[12px] font-semibold text-[#9ee8ff]">
                  {title.status ?? '已上映'}
                </span>
              </div>
              <div className="mt-3 flex flex-wrap gap-2">
                {genres.map((g) => (
                  <span
                    key={g}
                    className="rounded-full border border-white/20 bg-white/12 px-3.5 py-1 text-[13px] font-medium text-white/92"
                  >
                    {g}
                  </span>
                ))}
              </div>
              <div className="mt-6 flex flex-wrap items-center gap-3.5">
                <button
                  type="button"
                  onClick={() => onSearchSources(title.t, title)}
                  className="prism-focus-cta flex h-13 items-center gap-2 rounded-full px-8 text-[16.5px] font-bold"
                >
                  <Search className="h-4.5 w-4.5" />
                  <span>全站搜索片源</span>
                </button>
                {hasDifferentOriginal && (
                  <button
                    type="button"
                    onClick={() => onSearchSources(title.originalTitle!, title)}
                    className="btn-cinema-frosted flex h-13 items-center rounded-full px-6 text-[15.5px] font-semibold"
                  >
                    搜原名
                  </button>
                )}
                <button
                  type="button"
                  onClick={() => onToggleFavorite(title.id)}
                  className={`btn-cinema-frosted flex h-13 items-center gap-2 rounded-full px-6 text-[15.5px] font-semibold ${
                    favorite ? 'text-[#6ccff6]' : 'text-white'
                  }`}
                >
                  <Heart className={`h-4.5 w-4.5 ${favorite ? 'fill-current' : ''}`} />
                  <span>{favorite ? '已收藏' : '收藏'}</span>
                </button>
                {title.trailerTitle && (
                  <button
                    type="button"
                    onClick={() => onPlayTrailer(title)}
                    className="btn-cinema-frosted flex h-13 items-center gap-2 rounded-full px-6 text-[15.5px] font-semibold"
                  >
                    <Play className="h-4 w-4 fill-current" />
                    <span>预告片</span>
                  </button>
                )}
              </div>
            </div>
          </section>
        )}

        {/* MOBILE HERO SECTION (1:1 MobileTmdbDetailScreen.kt) */}
        {isPhone && (
          <section className="relative">
            <div className="relative h-[230px] w-full overflow-hidden bg-[#090a0e]">
              <img
                src={ART_URL[title.bd]}
                alt={title.t}
                referrerPolicy="no-referrer"
                className="h-full w-full object-cover"
              />
              <div
                aria-hidden="true"
                className="pointer-events-none absolute inset-0"
                style={{
                  background:
                    'linear-gradient(180deg, rgba(8,10,16,0.45) 0%, rgba(8,10,16,0.12) 42%, var(--app-bg) 100%)',
                }}
              />
            </div>

            <div className="-mt-16 relative z-10 px-4">
              <div className="flex items-end gap-3.5">
                <img
                  src={ART_URL[title.po]}
                  alt={title.t}
                  referrerPolicy="no-referrer"
                  className="h-[144px] w-[96px] shrink-0 rounded-[12px] object-cover shadow-xl ring-1 ring-black/10 dark:ring-white/20"
                />
                <div className="min-w-0 flex-1 pb-0.5">
                  <h1 className="text-[20px] leading-tight font-bold text-[var(--ink-1)]">
                    {title.t}
                  </h1>
                  {title.originalTitle && (
                    <div className="mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">
                      {title.originalTitle}
                    </div>
                  )}
                  <div className="mt-1.5 flex flex-wrap items-center gap-1.5 text-[11.5px]">
                    <span className="font-editorial-num inline-flex items-center gap-1 text-[14px] font-bold text-[var(--accent)]">
                      <Star className="h-3.5 w-3.5 stroke-[2.2]" />
                      {title.score}
                    </span>
                    {title.certification && (
                      <span className="font-tech rounded border border-[var(--hairline-strong)] px-1.5 py-0.2 text-[10px] font-semibold">
                        {title.certification}
                      </span>
                    )}
                    <span className="text-[var(--ink-2)]">
                      {title.year} · {metaRuntime}
                    </span>
                  </div>
                </div>
              </div>

              <div className="mt-3 flex flex-wrap gap-1.5">
                {genres.map((g) => (
                  <span
                    key={g}
                    className="rounded-full border border-[var(--hairline)] bg-[var(--surface-elevated)] px-2.5 py-0.5 text-[11px] font-medium text-[var(--ink-2)]"
                  >
                    {g}
                  </span>
                ))}
                <span className="rounded-full bg-[var(--accent-soft)] px-2.5 py-0.5 text-[11px] font-semibold text-[var(--accent)]">
                  {title.status ?? '已上映'}
                </span>
              </div>

              <div className="mt-3.5 flex flex-col gap-2">
                <button
                  type="button"
                  onClick={() => onSearchSources(title.t, title)}
                  className="btn-primary-ui flex h-10.5 w-full items-center justify-center gap-2 rounded-full text-[13.5px] font-bold"
                >
                  <Search className="h-4 w-4" />
                  <span>全站搜索片源</span>
                </button>
                <div className="flex items-center gap-2">
                  {hasDifferentOriginal && (
                    <button
                      type="button"
                      onClick={() => onSearchSources(title.originalTitle!, title)}
                      className="btn-ui-subtle flex h-9 flex-1 items-center justify-center rounded-full text-[12.5px] font-semibold"
                    >
                      搜原名
                    </button>
                  )}
                  <button
                    type="button"
                    onClick={() => onPlayTrailer(title)}
                    className="btn-ui-subtle flex h-9 flex-1 items-center justify-center gap-1.5 rounded-full text-[12.5px] font-semibold"
                  >
                    <Play className="h-3.5 w-3.5 fill-current" />
                    <span>预告片</span>
                  </button>
                </div>
              </div>
            </div>
          </section>
        )}

        {/* =====================================================================
            MAIN BODY SECTIONS (1:1 TmdbDetailPage.qml + Screenshots 2 & 3)
            ===================================================================== */}
        <div
          className={
            isPhone
              ? 'space-y-6 px-4 pt-5'
              : isTV
                ? isDarkTV
                  ? 'space-y-9 pt-2'
                  : 'space-y-9 px-14 pt-2'
                : 'space-y-8 px-10 pt-2'
          }
        >
          {/* 1. 剧情简介 Single Rounded Card (Clickable Director & Writer Links) */}
          <section className={`rounded-[16px] ${isPhone ? 'p-4' : 'px-6 py-5'} ${cardSurface}`}>
            <h2 className="text-[16px] font-bold">剧情简介</h2>
            <p className={`mt-2.5 text-[14px] leading-[1.72] ${bodyText}`}>{title.desc}</p>

            {(title.directors?.length || title.writers?.length || title.networks?.length) && (
              <div className={`mt-4 flex flex-wrap items-center gap-x-4 gap-y-1.5 text-[13px] ${mutedText}`}>
                {title.directors?.length ? (
                  <span className="inline-flex flex-wrap items-center gap-1">
                    <span>导演：</span>
                    {title.directors.map((name, idx) => (
                      <span key={name} className="inline-flex items-center gap-1">
                        {idx > 0 && <span>/</span>}
                        <button
                          type="button"
                          onClick={() => onOpenPerson?.(name)}
                          className={`font-semibold underline-offset-4 hover:underline ${sectionIconColor}`}
                        >
                          {name}
                        </button>
                      </span>
                    ))}
                  </span>
                ) : null}
                {title.directors?.length && title.writers?.length ? <span>·</span> : null}
                {title.writers?.length ? (
                  <span className="inline-flex flex-wrap items-center gap-1">
                    <span>编剧：</span>
                    {title.writers.map((name, idx) => (
                      <span key={name} className="inline-flex items-center gap-1">
                        {idx > 0 && <span>/</span>}
                        <button
                          type="button"
                          onClick={() => onOpenPerson?.(name)}
                          className={`font-semibold underline-offset-4 hover:underline ${sectionIconColor}`}
                        >
                          {name}
                        </button>
                      </span>
                    ))}
                  </span>
                ) : null}
                {title.networks?.length ? (
                  <>
                    <span>·</span>
                    <span>播出网络：{title.networks.join(' / ')}</span>
                  </>
                ) : null}
              </div>
            )}
          </section>

          {/* 2. 分季与剧集 (TV Shows Only — Read-Only TMDB Season Metadata, No Episode Search) */}
          {seasons.length > 0 && activeSeason && (
            <section>
              <div className="mb-3.5 flex flex-wrap items-center justify-between gap-3">
                <div className="flex items-center gap-2">
                  <Layers className={`h-5 w-5 ${sectionIconColor}`} />
                  <h2 className="text-[19px] font-bold">分季与剧集</h2>
                  <span className={`font-tech text-[13px] ${mutedText}`}>
                    共 {seasons.length} 季 · TMDB 分季信息
                  </span>
                </div>
                <div className="flex flex-wrap items-center gap-1.5">
                  {seasons.map((s, idx) => (
                    <button
                      key={s.seasonNumber}
                      type="button"
                      onClick={() => setSelectedSeasonIdx(idx)}
                      className={`h-8 rounded-full px-3.5 text-[12.5px] font-semibold transition-colors ${
                        idx === selectedSeasonIdx
                          ? isDarkTV
                            ? 'bg-white text-[#090a0e]'
                            : 'bg-[var(--thumb-bg)] text-[var(--thumb-ink)]'
                          : isDarkTV
                            ? 'border border-white/16 bg-white/8 text-white/80 hover:bg-white/14'
                            : 'border border-[var(--hairline)] bg-[var(--surface-elevated)] text-[var(--ink-2)] hover:bg-[var(--soft-fill)]'
                      }`}
                    >
                      {s.name}
                    </button>
                  ))}
                </div>
              </div>

              <div className={`rounded-[16px] ${isPhone ? 'p-4' : 'p-5'} ${cardSurface}`}>
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="text-[14.5px] font-bold">
                    {activeSeason.name} · 共 {activeSeason.episodeCount} 集 ({activeSeason.airYear})
                  </div>
                  <span className={`text-[12px] ${mutedText}`}>
                    分季剧集目录（仅展示信息）
                  </span>
                </div>
                <p className={`mt-1.5 text-[13px] leading-relaxed ${bodyText}`}>
                  {activeSeason.overview}
                </p>
                <div
                  className={`mt-4 grid gap-2 ${
                    isPhone ? 'grid-cols-4' : isTV ? 'grid-cols-10' : 'grid-cols-8'
                  }`}
                >
                  {Array.from(
                    { length: Math.min(activeSeason.episodeCount, isPhone ? 12 : 16) },
                    (_, i) => i + 1
                  ).map((ep) => (
                    <div
                      key={ep}
                      className={`font-tech flex h-9 items-center justify-center rounded-[9px] text-[12px] font-semibold tabular-nums ${
                        isDarkTV
                          ? 'border border-white/12 bg-white/[0.05] text-white/84'
                          : 'border border-[var(--hairline)] bg-[var(--surface-subtle)] text-[var(--ink-2)]'
                      }`}
                    >
                      E{String(ep).padStart(2, '0')}
                    </div>
                  ))}
                </div>
              </div>
            </section>
          )}

          {/* 3. 演职员阵容 — Clickable Cast / Crew Cards -> TMDB Person Detail */}
          <section>
            <div className="mb-4 flex flex-wrap items-center gap-3">
              <div className="flex items-center gap-2">
                <User className={`h-5 w-5 ${sectionIconColor}`} />
                <h2 className={isPhone ? 'text-[17px] font-bold' : 'text-[19px] font-bold'}>
                  演职员阵容
                </h2>
                <span className={`text-[12px] ${mutedText}`}>· 点击查看影人档案</span>
              </div>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => setCreditsTab('cast')}
                  className={`h-8 rounded-full px-3.5 text-[12.5px] font-semibold transition-colors ${
                    creditsTab === 'cast'
                      ? isDarkTV
                        ? 'bg-white text-[#090a0e]'
                        : 'bg-[var(--thumb-bg)] text-[var(--thumb-ink)]'
                      : isDarkTV
                        ? 'border border-white/16 bg-white/8 text-white/78 hover:bg-white/14'
                        : 'border border-[var(--hairline)] bg-[var(--surface-elevated)] text-[var(--ink-2)] hover:bg-[var(--soft-fill)]'
                  }`}
                >
                  主演 ({castList.length})
                </button>
                <button
                  type="button"
                  onClick={() => setCreditsTab('crew')}
                  className={`h-8 rounded-full px-3.5 text-[12.5px] font-semibold transition-colors ${
                    creditsTab === 'crew'
                      ? isDarkTV
                        ? 'bg-white text-[#090a0e]'
                        : 'bg-[var(--thumb-bg)] text-[var(--thumb-ink)]'
                      : isDarkTV
                        ? 'border border-white/16 bg-white/8 text-white/78 hover:bg-white/14'
                        : 'border border-[var(--hairline)] bg-[var(--surface-elevated)] text-[var(--ink-2)] hover:bg-[var(--soft-fill)]'
                  }`}
                >
                  主创 ({crewList.length})
                </button>
              </div>
            </div>

            <div className="no-scrollbar flex gap-3.5 overflow-x-auto pb-1">
              {(creditsTab === 'cast'
                ? castList.map((m) => ({
                    key: `cast-${m.name}`,
                    name: m.name,
                    sub: m.character,
                    artKey: m.artKey,
                  }))
                : crewList.map((m, idx) => ({
                    key: `crew-${m.name}-${idx}`,
                    name: m.name,
                    sub: m.job,
                    artKey: m.artKey,
                  }))
              ).map((person, idx) => {
                const bgGradient = PORTRAIT_BACKDROPS[idx % PORTRAIT_BACKDROPS.length];
                const artKey =
                  person.artKey ?? PORTRAIT_ART_CYCLE[(idx + title.id.length) % PORTRAIT_ART_CYCLE.length];
                const cardW = isPhone ? 'w-[100px]' : 'w-[122px]';
                const cardH = isPhone ? 'h-[144px] w-[100px]' : 'h-[176px] w-[122px]';

                return (
                  <button
                    key={person.key}
                    type="button"
                    onClick={() => onOpenPerson?.(person.name)}
                    aria-label={`查看影人 ${person.name} 档案`}
                    className={`group ${cardW} shrink-0 text-left`}
                  >
                    <div
                      className={`relative ${cardH} overflow-hidden rounded-[12px] border transition-all duration-200 group-hover:-translate-y-1 ${
                        isDarkTV
                          ? 'border-white/14 group-hover:border-[#6ccff6]'
                          : 'border-[var(--hairline)] group-hover:border-[var(--accent)]'
                      } shadow-[0_6px_16px_-8px_rgba(17,19,26,0.22)]`}
                      style={{ background: bgGradient }}
                    >
                      <img
                        src={ART_URL[artKey]}
                        alt={person.name}
                        referrerPolicy="no-referrer"
                        className="h-full w-full object-cover object-top opacity-35 mix-blend-luminosity transition-transform duration-300 group-hover:scale-105"
                      />
                      <div
                        aria-hidden="true"
                        className="pointer-events-none absolute inset-0"
                        style={{
                          background:
                            'radial-gradient(circle at 50% 34%, rgba(255,255,255,0.22) 0%, rgba(0,0,0,0.08) 54%, rgba(0,0,0,0.48) 100%)',
                        }}
                      />
                      <div className="pointer-events-none absolute inset-0 flex flex-col items-center justify-center">
                        <div className="flex h-14 w-14 items-center justify-center rounded-full border border-white/28 bg-white/14 text-[18px] font-bold tracking-tight text-white shadow-inner backdrop-blur-md transition-transform duration-200 group-hover:scale-105">
                          {getInitials(person.name)}
                        </div>
                      </div>
                    </div>
                    <div className="mt-2 truncate text-[13px] font-bold transition-colors group-hover:text-[var(--accent)]">
                      {person.name}
                    </div>
                    <div className={`mt-0.5 truncate text-[11.5px] ${mutedText}`}>{person.sub}</div>
                  </button>
                );
              })}
            </div>
          </section>

          {/* 4. 高清剧照画廊 · 点击查看大图 (N) (Screenshot 3!) */}
          <section>
            <div className="mb-3.5 flex items-center gap-2">
              <Film className={`h-5 w-5 ${sectionIconColor}`} />
              <h2 className={isPhone ? 'text-[17px] font-bold' : 'text-[19px] font-bold'}>
                高清剧照画廊
              </h2>
              <span className={`text-[13px] ${mutedText}`}>
                · 点击查看大图 ({stills.length})
              </span>
            </div>
            <div className="no-scrollbar flex gap-3.5 overflow-x-auto pb-1">
              {stills.map((key, idx) => (
                  <button
                    key={`${key}-${idx}`}
                    type="button"
                    onClick={() => setLightboxIdx(idx)}
                    aria-label={`查看 ${title.t} 剧照 ${idx + 1}`}
                    className={`group relative shrink-0 overflow-hidden rounded-[12px] border ${
                      isDarkTV ? 'border-white/14' : 'border-[var(--hairline)]'
                    } bg-black shadow-xs ${
                      isPhone ? 'h-[112px] w-[198px]' : 'h-[148px] w-[264px]'
                    }`}
                  >
                    <img
                      src={ART_URL[key]}
                      alt={`${title.t} 剧照 ${idx + 1}`}
                      referrerPolicy="no-referrer"
                      className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                    />
                  </button>
                ))}
              </div>
            </section>

            {/* 5. 同系列合集 */}
            {collectionItems.length > 1 && (
              <section>
                <div className="flex items-center gap-2">
                  <Disc className={`h-5 w-5 ${sectionIconColor}`} />
                  <h2 className={isPhone ? 'text-[17px] font-bold' : 'text-[19px] font-bold'}>
                    {title.collectionName ?? '同系列合集'}（系列）
                  </h2>
                </div>
                {title.collectionOverview && (
                  <p className={`mt-2.5 text-[13.5px] leading-relaxed ${bodyText}`}>
                    {title.collectionOverview}
                  </p>
                )}
                <div className="no-scrollbar mt-4 flex gap-4 overflow-x-auto pb-1">
                  {collectionItems.map((item, idx) => {
                    const isCurrent = item.id === title.id;
                    return (
                      <button
                        key={item.id}
                        type="button"
                        onClick={() => !isCurrent && onOpenRecommendation(item)}
                        className={`group ${isPhone ? 'w-[120px]' : 'w-[148px]'} shrink-0 text-left`}
                      >
                        <div
                          className={`relative aspect-[2/3] overflow-hidden rounded-[12px] border transition-all duration-200 ${
                            isCurrent
                              ? 'border-[var(--accent)] ring-1 ring-[var(--accent)]/40'
                              : isDarkTV
                                ? 'border-white/14 group-hover:-translate-y-1 group-hover:border-[#6ccff6]'
                                : 'border-[var(--hairline)] group-hover:-translate-y-1'
                          } shadow-[0_6px_18px_-8px_rgba(17,19,26,0.22)]`}
                        >
                          <img
                            src={ART_URL[item.po]}
                            alt={item.t}
                            referrerPolicy="no-referrer"
                            className="h-full w-full object-cover transition-transform duration-400 group-hover:scale-[1.04]"
                          />
                          <span className="absolute top-2 right-2 rounded-[6px] bg-black/72 px-2 py-0.5 text-[11px] font-semibold text-white backdrop-blur-xs">
                            {isCurrent ? '当前' : `第 ${idx + 1} 部`}
                          </span>
                        </div>
                        <div className="mt-2 truncate text-[13px] font-bold group-hover:text-[var(--accent)]">
                          {item.t}
                        </div>
                        <div className={`font-tech mt-0.5 text-[11.5px] ${mutedText}`}>
                          {item.year}
                        </div>
                      </button>
                    );
                  })}
                </div>
              </section>
            )}

            {/* 6. 影片档案 */}
            <section>
              <div className="mb-3.5 flex items-center gap-2">
                <Info className={`h-5 w-5 ${sectionIconColor}`} />
                <h2 className={isPhone ? 'text-[17px] font-bold' : 'text-[19px] font-bold'}>
                  影片档案
                </h2>
              </div>
              <div className={`grid gap-3 ${isPhone ? 'grid-cols-2' : 'grid-cols-4'}`}>
                {archiveRows.map((cell) => (
                  <div key={cell.k} className={`rounded-[12px] px-4 py-3 ${cardSurface}`}>
                    <div className={`text-[11.5px] ${mutedText}`}>{cell.k}</div>
                    <div className="mt-1 truncate text-[13.5px] font-semibold">{cell.v}</div>
                  </div>
                ))}
              </div>
            </section>

            {/* 7. 相似推荐 · 猜你喜欢 */}
            <section>
              <div className="mb-3.5 flex items-center gap-2">
                <LayoutGrid className={`h-5 w-5 ${sectionIconColor}`} />
                <h2 className={isPhone ? 'text-[17px] font-bold' : 'text-[19px] font-bold'}>
                  相似推荐 · 猜你喜欢
                </h2>
              </div>
              <div className={`grid gap-4 ${isPhone ? 'grid-cols-3 gap-3' : 'grid-cols-6'}`}>
                {similarItems.map((item) => (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => onOpenRecommendation(item)}
                    className="group text-left"
                  >
                    <div
                      className={`relative aspect-[2/3] overflow-hidden rounded-[12px] border transition-all duration-200 group-hover:-translate-y-1 ${
                        isDarkTV ? 'border-white/14 bg-white/5' : 'border-[var(--hairline)] bg-[var(--surface-subtle)]'
                      } shadow-[0_6px_18px_-8px_rgba(17,19,26,0.18)]`}
                    >
                    <img
                      src={ART_URL[item.po]}
                      alt={item.t}
                      referrerPolicy="no-referrer"
                      className="h-full w-full object-cover transition-transform duration-400 group-hover:scale-[1.04]"
                    />
                  </div>
                  <div className="mt-2 truncate text-[13px] font-bold group-hover:text-[var(--accent)]">
                    {item.t}
                  </div>
                  <div className={`mt-0.5 truncate text-[11px] ${mutedText}`}>
                    {formatPosterSubtitle(item)}
                  </div>
                </button>
              ))}
            </div>
          </section>
        </div>
      </div>

      {/* Fullscreen Stills Lightbox with Index Counter & Prev/Next (1:1 TmdbDetailPage.qml) */}
      {lightboxIdx !== null && stills[lightboxIdx] && (
        <div
          onClick={() => setLightboxIdx(null)}
          className="animate-overlay-in absolute inset-0 z-50 flex items-center justify-center bg-black/88 p-6 backdrop-blur-md"
        >
          <div className="absolute top-5 right-5 left-5 flex items-center justify-between">
            <span className="font-tech rounded-full bg-white/12 px-3.5 py-1 text-[12.5px] font-semibold text-white">
              {lightboxIdx + 1} / {stills.length}
            </span>
            <button
              type="button"
              onClick={() => setLightboxIdx(null)}
              aria-label="关闭剧照预览"
              className="btn-cinema-frosted flex h-10 w-10 items-center justify-center rounded-full"
            >
              <X className="h-5 w-5" />
            </button>
          </div>

          {stills.length > 1 && (
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                setLightboxIdx((i) => (i === null ? 0 : (i - 1 + stills.length) % stills.length));
              }}
              aria-label="上一张剧照"
              className="btn-cinema-frosted absolute left-5 flex h-11 w-11 items-center justify-center rounded-full"
            >
              <ChevronLeft className="h-5 w-5" />
            </button>
          )}

          <img
            src={ART_URL[stills[lightboxIdx]]}
            alt={`${title.t} 剧照 ${lightboxIdx + 1}`}
            referrerPolicy="no-referrer"
            onClick={(e) => e.stopPropagation()}
            className="max-h-[84%] max-w-[86%] rounded-[14px] object-contain shadow-2xl ring-1 ring-white/20"
          />

          {stills.length > 1 && (
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                setLightboxIdx((i) => (i === null ? 0 : (i + 1) % stills.length));
              }}
              aria-label="下一张剧照"
              className="btn-cinema-frosted absolute right-5 flex h-11 w-11 items-center justify-center rounded-full"
            >
              <ChevronRight className="h-5 w-5" />
            </button>
          )}
        </div>
      )}
    </motion.div>
  );
}
