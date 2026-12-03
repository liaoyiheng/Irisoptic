import { useEffect, useMemo, useRef, useState } from 'react';
import { motion } from 'motion/react';
import {
  BarChart3,
  ChevronLeft,
  Compass,
  Heart,
  Info,
  Layers,
  Minus,
  Search,
  Square,
  Star,
  Users,
  X,
} from 'lucide-react';
import { ART_URL } from '../../data/catalog';
import {
  bangumiToTitleItem,
  buildRatingDistribution,
  formatBangumiCount,
  getWeekdayShort,
  type BangumiSubject,
} from '../../lib/bangumiLogic';
import type { TitleItem } from '../../lib/tvboxLogic';
import type { PlatformId, ThemeMode } from '../StageBar';
import type { BangumiEntityTarget } from './BangumiEntityDetailPage';

interface BangumiDetailPageProps {
  subject: BangumiSubject;
  allSubjects: BangumiSubject[];
  platform: PlatformId;
  theme?: ThemeMode;
  favorite: boolean;
  canGoPrevInStack: boolean;
  onBackStack: () => void;
  onClose: () => void;
  onToggleFavorite: (id: string) => void;
  onSearchSources: (query: string, anchorTitle?: TitleItem | null) => void;
  onOpenRelatedSubject: (next: BangumiSubject) => void;
  onOpenEntity?: (target: BangumiEntityTarget) => void;
  onSelectTagFilter: (tag: string) => void;
}

/**
 * Dedicated Bangumi Anime Detail Dossier (追番二级页面):
 * - Mirrors TmdbDetailPage's floating scroll-aware header & Optical Prism craft
 * - Uses soft optical blurred vertical cover Hero (solves Bangumi's lack of 16:9 backdrop natively)
 * - Features Bangumi's signature modules: 10-to-1 rating histogram + 5-state collection stats,
 *   read-only bilingual episode directory (本篇 / SP), clickable Character / CV / Staff links,
 *   Relations, and Infobox.
 */
export function BangumiDetailPage({
  subject,
  allSubjects,
  platform,
  theme = 'dark',
  favorite,
  canGoPrevInStack,
  onBackStack,
  onClose,
  onToggleFavorite,
  onSearchSources,
  onOpenRelatedSubject,
  onOpenEntity,
  onSelectTagFilter,
}: BangumiDetailPageProps) {
  const isTV = platform === 'tv';
  const isPhone = platform === 'phone';
  const isDesktop = platform === 'desktop';
  const isDarkTV = isTV && theme === 'dark';

  const [epTab, setEpTab] = useState<'main' | 'sp'>('main');
  const [castTab, setCastTab] = useState<'characters' | 'staff'>('characters');
  const [scrollTop, setScrollTop] = useState(0);
  const scrollRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    setEpTab('main');
    setCastTab('characters');
    setScrollTop(0);
    if (scrollRef.current) scrollRef.current.scrollTop = 0;
  }, [subject.id]);

  const bridgedTitle = useMemo(() => bangumiToTitleItem(subject), [subject]);
  const histogram = useMemo(() => buildRatingDistribution(subject.rating), [subject.rating]);

  const mainEpisodes = useMemo(
    () => subject.episodes.filter((e) => e.type === 0),
    [subject.episodes]
  );
  const spEpisodes = useMemo(
    () => subject.episodes.filter((e) => e.type === 1),
    [subject.episodes]
  );
  const activeEpisodes = epTab === 'main' ? mainEpisodes : spEpisodes;

  const scrolledBar = scrollTop > (isPhone ? 120 : 170);
  const favId = `bgm-${subject.id}`;

  const statusText = subject.isUpcoming
    ? `${subject.seasonLabel}开播`
    : subject.isAiring
      ? subject.airWeekday
        ? `每${getWeekdayShort(subject.airWeekday)}更新`
        : '连载中'
      : '已完结';

  const collectionItems = useMemo(
    () => [
      { label: '在看', count: subject.collection.doing, highlight: !subject.isUpcoming },
      { label: '看过', count: subject.collection.collect, highlight: false },
      { label: '想看', count: subject.collection.wish, highlight: Boolean(subject.isUpcoming) },
      { label: '搁置', count: subject.collection.on_hold, highlight: false },
      { label: '抛弃', count: subject.collection.dropped, highlight: false },
    ],
    [subject.collection, subject.isUpcoming]
  );

  const cardSurface = isDarkTV
    ? 'border border-white/12 bg-white/[0.06] backdrop-blur-xl'
    : 'border border-[var(--hairline)] bg-[var(--surface-elevated)] shadow-[0_1px_4px_rgba(17,19,26,0.04)]';

  const mutedText = isDarkTV ? 'text-white/58' : 'text-[var(--ink-3)]';
  const bodyText = isDarkTV ? 'text-white/82' : 'text-[var(--ink-2)]';
  const sectionIconColor = isDarkTV ? 'text-[#ff7aa8]' : 'text-[var(--acg-pink)]';

  return (
    <motion.div
      key={`bgm-detail-${platform}-${subject.id}`}
      initial={{ opacity: 0, y: isPhone ? 14 : 6 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: 8 }}
      transition={{ duration: 0.22, ease: [0.16, 1, 0.3, 1] }}
      role="region"
      aria-label={`${subject.name_cn} Bangumi 番剧档案`}
      className={`absolute inset-0 z-[48] flex flex-col overflow-hidden ${
        isDarkTV ? 'bg-[#07080d] text-white' : 'bg-[var(--app-bg)] text-[var(--ink-1)]'
      }`}
    >
      {/* TV Persistent Optical Blurred Cover Stage (Dark mode only; Light mode uses dissolving Hero) */}
      {isDarkTV && (
        <div aria-hidden="true" className="pointer-events-none absolute inset-0 z-0 overflow-hidden">
          <img
            src={ART_URL[subject.cover]}
            alt=""
            referrerPolicy="no-referrer"
            className="h-full w-full scale-115 object-cover opacity-35 blur-3xl"
          />
          <div
            className="absolute inset-0"
            style={{
              background:
                'linear-gradient(180deg, rgba(7,8,13,0.52) 0%, rgba(7,8,13,0.72) 48%, #07080d 90%)',
            }}
          />
        </div>
      )}

      {/* =====================================================================
          FLOATING / STICKY TOP BAR
          ===================================================================== */}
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
            aria-label={canGoPrevInStack ? '返回上一部番剧' : '返回'}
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
              {subject.name_cn}
            </span>
          )}
        </div>

        {isPhone ? (
          <button
            type="button"
            onClick={() => onToggleFavorite(favId)}
            aria-label={favorite ? '取消收藏' : '收藏追番'}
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
              aria-label="关闭番剧档案"
              className="flex h-7 w-7 items-center justify-center rounded-[6px] hover:bg-[var(--danger)] hover:text-white"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
        ) : null}
      </header>

      {/* =====================================================================
          SCROLLABLE BANGUMI DOSSIER BODY
          ===================================================================== */}
      <div
        ref={scrollRef}
        onScroll={(e) => setScrollTop(e.currentTarget.scrollTop)}
        className={`thin-scrollbar relative z-20 flex-1 overflow-y-auto ${
          isDarkTV ? 'px-14 pb-16' : 'pb-14'
        }`}
      >
        {/* HERO SECTION — DESKTOP & TV LIGHT */}
        {(isDesktop || (isTV && !isDarkTV)) && (
          <section className={`relative w-full overflow-hidden ${isTV ? 'min-h-[436px]' : 'min-h-[404px]'}`}>
            {/* Soft Blurred Cover Atmospheric Backdrop (No 16:9 backdrop distortion!) */}
            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-x-0 top-0 bottom-0.5 overflow-hidden bg-[#0b101b]"
            >
              <img
                src={ART_URL[subject.cover]}
                alt=""
                referrerPolicy="no-referrer"
                className="h-full w-full scale-125 object-cover opacity-52 blur-2xl saturate-125"
              />
              <div
                className="absolute inset-0"
                style={{
                  background: `radial-gradient(circle at 22% 38%, ${subject.ambientHue}55 0%, transparent 58%), linear-gradient(90deg, rgba(8,10,16,0.72) 0%, rgba(8,10,16,0.44) 55%, rgba(8,10,16,0.28) 100%)`,
                }}
              />
            </div>

            {/* Seamless Bottom Dissolve into var(--app-bg) */}
            <div
              aria-hidden="true"
              className="pointer-events-none absolute -inset-x-px -bottom-px top-0"
              style={{
                background:
                  'linear-gradient(180deg, rgba(8,10,16,0.30) 0%, rgba(8,10,16,0.08) 38%, rgba(8,10,16,0.16) 66%, color-mix(in srgb, var(--app-bg) 56%, transparent) 82%, color-mix(in srgb, var(--app-bg) 94%, transparent) 93%, var(--app-bg) 98%, var(--app-bg) 100%)',
              }}
            />

            <div className="relative z-10 flex items-end gap-7 px-10 pt-22 pb-10">
              {/* Crisp Vertical Bangumi Cover */}
              <img
                src={ART_URL[subject.cover]}
                alt={subject.name_cn}
                referrerPolicy="no-referrer"
                className="h-[234px] w-[156px] shrink-0 rounded-[14px] object-cover shadow-[0_18px_40px_rgba(0,0,0,0.48)] ring-1 ring-white/24"
              />

              <div className="min-w-0 flex-1 pb-1 text-white">
                <h1 className="font-cinema-title text-[36px] leading-[1.12] font-bold tracking-[-0.025em] text-white drop-shadow-[0_3px_16px_rgba(0,0,0,0.6)]">
                  {subject.name_cn}
                </h1>
                <div className="mt-1.5 flex flex-wrap items-center gap-2 text-[13.5px] text-white/74">
                  <span>{subject.name}</span>
                  <span className="text-white/35">·</span>
                  <span>{subject.studio}</span>
                </div>

                {/* Rating + Bangumi Global Rank + Platform / Episodes + Status */}
                <div className="mt-3.5 flex flex-wrap items-center gap-2.5 text-[13px] font-medium text-white/92 tabular-nums">
                  {subject.isUpcoming ? (
                    <span className="font-editorial-num inline-flex items-center gap-1.5 text-[20px] leading-none font-bold text-[#ff85b3]">
                      {formatBangumiCount(subject.collection.wish)} 人想看
                    </span>
                  ) : (
                    <>
                      <span className="font-editorial-num inline-flex items-center gap-1.5 text-[22px] leading-none font-bold text-[#ff85b3]">
                        <Star className="h-4.5 w-4.5 fill-current" />
                        {subject.rating.score.toFixed(1)}
                      </span>
                      <span className="font-tech text-[12px] text-white/70">
                        ({subject.rating.total.toLocaleString()}人评分)
                      </span>
                      <span className="font-tech font-bold text-[#7dd3fc]">
                        Bangumi #{subject.rating.rank}
                      </span>
                    </>
                  )}
                  <span className="text-white/35" aria-hidden="true">·</span>
                  <span className="text-white/86">
                    {subject.platform} · 共 {subject.totalEpisodes} 话 · {subject.date.slice(0, 7)}
                  </span>
                  <span className="text-white/35" aria-hidden="true">·</span>
                  <span className="font-semibold text-[#7dd3fc]">
                    {statusText}
                  </span>
                </div>

                {/* Clickable Community Tags */}
                <div className="mt-3 flex flex-wrap items-center gap-1.5">
                  {subject.tags.slice(0, 7).map((t) => (
                    <button
                      key={t.name}
                      type="button"
                      onClick={() => onSelectTagFilter(t.name)}
                      className="inline-flex items-center gap-1 rounded-full border border-white/18 bg-black/32 px-2.5 py-0.5 text-[11.5px] font-medium text-white/90 backdrop-blur-sm transition-colors hover:border-[#ff7aa8]/70 hover:bg-black/52"
                    >
                      <span>#{t.name}</span>
                      <span className="font-tech text-[10px] text-white/55">{t.count}</span>
                    </button>
                  ))}
                </div>

                {/* Primary Actions */}
                <div className="mt-5 flex flex-wrap items-center gap-2.5">
                  <button
                    type="button"
                    onClick={() => onSearchSources(subject.name_cn, bridgedTitle)}
                    className="acg-btn-primary flex h-10.5 items-center gap-2 rounded-full px-6 text-[13.5px] font-bold"
                  >
                    <Search className="h-4 w-4" />
                    <span>全站搜索片源</span>
                  </button>

                  {subject.name !== subject.name_cn && (
                    <button
                      type="button"
                      onClick={() => onSearchSources(subject.name, bridgedTitle)}
                      className="btn-cinema-frosted flex h-10.5 items-center gap-1.5 rounded-full px-4.5 text-[13.5px] font-semibold"
                    >
                      <span>搜原名</span>
                    </button>
                  )}

                  <button
                    type="button"
                    onClick={() => onToggleFavorite(favId)}
                    className={`btn-cinema-frosted flex h-10.5 items-center gap-1.5 rounded-full px-4.5 text-[13.5px] font-semibold ${
                      favorite ? 'border-[#ff7aa8]/70 text-[#ff85b3]' : 'text-white'
                    }`}
                  >
                    <Heart className={`h-4 w-4 ${favorite ? 'fill-current' : ''}`} />
                    <span>{favorite ? '已收藏' : '收藏'}</span>
                  </button>
                </div>
              </div>
            </div>
          </section>
        )}

        {/* HERO SECTION — TV DARK */}
        {isDarkTV && (
          <section className="flex items-end gap-8 pt-24 pb-8">
            <img
              src={ART_URL[subject.cover]}
              alt={subject.name_cn}
              referrerPolicy="no-referrer"
              className="h-[294px] w-[196px] shrink-0 rounded-[16px] object-cover shadow-2xl ring-1 ring-white/22"
            />
            <div className="min-w-0 flex-1">
              <h1 className="font-cinema-title text-[46px] leading-[1.08] font-bold tracking-[-0.03em] text-white">
                {subject.name_cn}
              </h1>
              <div className="mt-2 flex flex-wrap items-center gap-2.5 text-[15px] text-white/70">
                <span>{subject.name}</span>
                <span className="text-white/30">·</span>
                <span>{subject.studio}</span>
              </div>
              <div className="mt-3.5 flex flex-wrap items-center gap-3 text-[15px] font-medium text-white/88 tabular-nums">
                {subject.isUpcoming ? (
                  <span className="font-editorial-num text-[22px] leading-none font-bold text-[#ff85b3]">
                    {formatBangumiCount(subject.collection.wish)} 人想看
                  </span>
                ) : (
                  <>
                    <span className="font-editorial-num inline-flex items-center gap-1.5 text-[24px] leading-none text-[#ff85b3]">
                      <Star className="h-5 w-5 fill-current" />
                      {subject.rating.score.toFixed(1)}
                    </span>
                    <span className="font-tech text-[13.5px] text-white/62">
                      ({subject.rating.total.toLocaleString()}人评分)
                    </span>
                    <span className="font-tech font-bold text-[#7dd3fc]">
                      Bangumi #{subject.rating.rank}
                    </span>
                  </>
                )}
                <span className="text-white/30" aria-hidden="true">·</span>
                <span>
                  {subject.platform} · 共 {subject.totalEpisodes} 话 · {statusText}
                </span>
              </div>
              <div className="mt-5 flex flex-wrap items-center gap-3">
                <button
                  type="button"
                  onClick={() => onSearchSources(subject.name_cn, bridgedTitle)}
                  className="acg-btn-primary flex h-12.5 items-center gap-2 rounded-full px-7 text-[15.5px] font-bold"
                >
                  <Search className="h-4.5 w-4.5" />
                  <span>全站搜索片源</span>
                </button>
                {subject.name !== subject.name_cn && (
                  <button
                    type="button"
                    onClick={() => onSearchSources(subject.name, bridgedTitle)}
                    className="btn-cinema-frosted flex h-12.5 items-center rounded-full px-6 text-[15px] font-semibold"
                  >
                    搜原名
                  </button>
                )}
                <button
                  type="button"
                  onClick={() => onToggleFavorite(favId)}
                  className={`btn-cinema-frosted flex h-12.5 items-center gap-2 rounded-full px-6 text-[15px] font-semibold ${
                    favorite ? 'border-[#ff7aa8]/70 text-[#ff85b3]' : 'text-white'
                  }`}
                >
                  <Heart className={`h-4.5 w-4.5 ${favorite ? 'fill-current' : ''}`} />
                  <span>{favorite ? '已收藏' : '收藏'}</span>
                </button>
              </div>
            </div>
          </section>
        )}

        {/* HERO SECTION — PHONE */}
        {isPhone && (
          <section>
            <div className="relative h-[228px] w-full overflow-hidden bg-[#0b101b]">
              <img
                src={ART_URL[subject.cover]}
                alt=""
                referrerPolicy="no-referrer"
                className="h-full w-full scale-125 object-cover opacity-55 blur-2xl"
              />
              <div
                aria-hidden="true"
                className="pointer-events-none absolute -inset-x-px -bottom-px top-0"
                style={{
                  background:
                    'linear-gradient(180deg, rgba(8,10,16,0.45) 0%, rgba(8,10,16,0.18) 45%, color-mix(in srgb, var(--app-bg) 92%, transparent) 88%, var(--app-bg) 100%)',
                }}
              />
            </div>

            <div className="-mt-18 relative z-10 px-4">
              <div className="flex items-end gap-3.5">
                <img
                  src={ART_URL[subject.cover]}
                  alt={subject.name_cn}
                  referrerPolicy="no-referrer"
                  className="h-[150px] w-[100px] shrink-0 rounded-[12px] object-cover shadow-lg ring-1 ring-white/20"
                />
                <div className="min-w-0 flex-1 pb-0.5">
                  <h1 className="font-cinema-title line-clamp-2 text-[20px] leading-tight font-bold">
                    {subject.name_cn}
                  </h1>
                  <div className="mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">
                    {subject.name}
                  </div>
                  <div className="mt-1.5 flex flex-wrap items-center gap-1.5 text-[11.5px] tabular-nums">
                    {subject.isUpcoming ? (
                      <span className="font-editorial-num text-[14px] font-bold text-[var(--acg-pink)]">
                        {formatBangumiCount(subject.collection.wish)}人想看
                      </span>
                    ) : (
                      <>
                        <span className="font-editorial-num inline-flex items-center gap-1 text-[15px] font-bold text-[var(--acg-pink)]">
                          <Star className="h-3.5 w-3.5 fill-current" />
                          {subject.rating.score.toFixed(1)}
                        </span>
                        <span className="font-tech font-bold text-[var(--acg-sky)]">
                          #{subject.rating.rank}
                        </span>
                      </>
                    )}
                    <span className="text-[var(--ink-3)]" aria-hidden="true">·</span>
                    <span className="text-[var(--ink-2)]">
                      {subject.platform} · {subject.totalEpisodes}话 · {statusText}
                    </span>
                  </div>
                </div>
              </div>

              <div className="mt-3 flex flex-wrap gap-2">
                {subject.tags.slice(0, 5).map((t) => (
                  <button
                    key={t.name}
                    type="button"
                    onClick={() => onSelectTagFilter(t.name)}
                    className="text-[11.5px] font-semibold text-[var(--ink-2)] hover:text-[var(--acg-pink)]"
                  >
                    #{t.name}
                  </button>
                ))}
              </div>

              <div className="mt-3.5 flex flex-col gap-2">
                <button
                  type="button"
                  onClick={() => onSearchSources(subject.name_cn, bridgedTitle)}
                  className="acg-btn-primary flex h-10.5 w-full items-center justify-center gap-2 rounded-full text-[13.5px] font-bold"
                >
                  <Search className="h-4 w-4" />
                  <span>全站搜索片源</span>
                </button>
                {subject.name !== subject.name_cn && (
                  <button
                    type="button"
                    onClick={() => onSearchSources(subject.name, bridgedTitle)}
                    className="btn-ui-subtle flex h-9 w-full items-center justify-center rounded-full text-[12.5px] font-semibold"
                  >
                    搜原名 ({subject.name})
                  </button>
                )}
              </div>
            </div>
          </section>
        )}

        {/* =====================================================================
            MAIN BODY SECTIONS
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
          {/* 1. SYNOPSIS + BANGUMI 10-TO-1 RATING HISTOGRAM & 5-STATE STATS */}
          <section
            className={
              isPhone
                ? 'space-y-3.5'
                : 'grid grid-cols-12 gap-4'
            }
          >
            {/* Left: Synopsis Card with Clickable Director / Writer / Studio Links */}
            <div
              className={`${cardSurface} flex flex-col justify-between rounded-[14px] ${
                isPhone ? 'p-4' : 'col-span-8 p-5'
              }`}
            >
              <div>
                <h2 className={`font-bold ${isPhone ? 'text-[14.5px]' : 'text-[15px]'}`}>
                  剧情简介
                </h2>
                <p
                  className={`mt-2.5 leading-[1.78] ${bodyText} ${
                    isPhone ? 'text-[12.5px]' : isTV ? 'text-[15px]' : 'text-[13.5px]'
                  }`}
                >
                  {subject.summary}
                </p>
              </div>
              <div
                className={`mt-4 flex flex-wrap items-center gap-x-4 gap-y-1 border-t pt-3 text-[12px] ${
                  isDarkTV ? 'border-white/10' : 'border-[var(--hairline)]'
                } ${mutedText}`}
              >
                <span className="inline-flex items-center gap-1">
                  <span>导演：</span>
                  <button
                    type="button"
                    onClick={() => onOpenEntity?.({ kind: 'person', name: subject.director })}
                    className={`font-semibold underline-offset-4 hover:underline ${sectionIconColor}`}
                  >
                    {subject.director}
                  </button>
                </span>
                <span>·</span>
                <span className="inline-flex items-center gap-1">
                  <span>系列构成：</span>
                  <button
                    type="button"
                    onClick={() => onOpenEntity?.({ kind: 'person', name: subject.seriesComposition })}
                    className={`font-semibold underline-offset-4 hover:underline ${sectionIconColor}`}
                  >
                    {subject.seriesComposition}
                  </button>
                </span>
                <span>·</span>
                <span className="inline-flex items-center gap-1">
                  <span>动画制作：</span>
                  <button
                    type="button"
                    onClick={() => onOpenEntity?.({ kind: 'person', name: subject.studio })}
                    className={`font-semibold underline-offset-4 hover:underline ${sectionIconColor}`}
                  >
                    {subject.studio}
                  </button>
                </span>
              </div>
            </div>

            {/* Right: Bangumi 10-to-1 Rating Histogram & Community 5-State Stats */}
            <div
              className={`${cardSurface} rounded-[14px] ${
                isPhone ? 'p-4' : 'col-span-4 p-5'
              }`}
            >
              <div className="flex items-center justify-between gap-2">
                <div className="flex items-center gap-1.5">
                  <BarChart3 className={`h-4 w-4 ${sectionIconColor}`} />
                  <h2 className="text-[14.5px] font-bold">
                    {subject.isUpcoming ? '开播前想看热度' : '评分分布'}
                  </h2>
                </div>
                <span className={`font-tech text-[11.5px] tabular-nums ${mutedText}`}>
                  {subject.isUpcoming
                    ? `${formatBangumiCount(subject.collection.wish)} 人想看`
                    : `${subject.rating.total.toLocaleString()} 人`}
                </span>
              </div>

              {subject.isUpcoming ? (
                <div
                  className={`mt-3 rounded-[12px] p-3.5 text-[12.5px] leading-relaxed ${
                    isDarkTV ? 'bg-white/[0.05] text-white/74' : 'bg-[var(--acg-pink-soft)] text-[var(--ink-2)]'
                  }`}
                >
                  <div className="font-bold text-[var(--acg-pink)]">
                    预计 {subject.date} 首播 · 尚未开启正式评分
                  </div>
                  <p className="mt-1">
                    当前全站已有 {subject.collection.wish.toLocaleString()} 位 Bangumi 用户标记想看，开播后将同步开放 10 分制评分直方图。
                  </p>
                </div>
              ) : (
                <div className="mt-3 space-y-1">
                  {histogram.map((bar) => {
                    const isPeak = bar.pctOfMax === 100;
                    return (
                      <div key={bar.score} className="flex items-center gap-2 text-[11px]">
                        <span
                          className={`font-tech w-4 text-right font-semibold tabular-nums ${
                            isPeak ? sectionIconColor : mutedText
                          }`}
                        >
                          {bar.score}
                        </span>
                        <div
                          className={`h-[6px] flex-1 overflow-hidden rounded-full ${
                            isDarkTV ? 'bg-white/10' : 'bg-[var(--soft-fill)]'
                          }`}
                        >
                          <div
                            className={`h-full rounded-full ${
                              isPeak
                                ? ''
                                : isDarkTV
                                  ? 'bg-white/35'
                                  : 'bg-[var(--ink-3)]/35'
                            }`}
                            style={{
                              width: `${Math.max(2, bar.pctOfMax)}%`,
                              background: isPeak ? 'var(--acg-gradient)' : undefined,
                            }}
                          />
                        </div>
                        <span className={`font-tech w-9 text-right text-[10px] tabular-nums ${mutedText}`}>
                          {bar.pctOfTotal}%
                        </span>
                      </div>
                    );
                  })}
                </div>
              )}

              {/* 5-State Bangumi Collection Row */}
              <div
                className={`mt-3.5 grid grid-cols-5 gap-1 border-t pt-3 text-center ${
                  isDarkTV ? 'border-white/10' : 'border-[var(--hairline)]'
                }`}
              >
                {collectionItems.map((c) => (
                  <div key={c.label}>
                    <div
                      className={`font-tech text-[11.5px] font-bold ${
                        c.highlight ? sectionIconColor : ''
                      }`}
                    >
                      {formatBangumiCount(c.count)}
                    </div>
                    <div className={`text-[10px] ${mutedText}`}>{c.label}</div>
                  </div>
                ))}
              </div>
            </div>
          </section>

          {/* 2. READ-ONLY BILINGUAL EPISODE DIRECTORY (GET /v0/episodes — No Episode Search) */}
          <section>
            <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2.5">
                <Layers className={`h-4.5 w-4.5 ${sectionIconColor}`} />
                <h2 className={`font-bold ${isPhone ? 'text-[16px]' : 'text-[18px]'}`}>
                  分集目录
                </h2>
                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    onClick={() => setEpTab('main')}
                    className={`h-7 rounded-full px-3 text-[12px] font-semibold transition-colors ${
                      epTab === 'main'
                        ? 'bg-[var(--thumb-bg)] text-[var(--thumb-ink)]'
                        : isDarkTV
                          ? 'border border-white/14 bg-white/8 text-white/75'
                          : 'border border-[var(--hairline)] bg-[var(--surface-elevated)] text-[var(--ink-2)]'
                    }`}
                  >
                    本篇 ({mainEpisodes.length})
                  </button>
                  {spEpisodes.length > 0 && (
                    <button
                      type="button"
                      onClick={() => setEpTab('sp')}
                      className={`h-7 rounded-full px-3 text-[12px] font-semibold transition-colors ${
                        epTab === 'sp'
                          ? 'bg-[var(--thumb-bg)] text-[var(--thumb-ink)]'
                          : isDarkTV
                            ? 'border border-white/14 bg-white/8 text-white/75'
                            : 'border border-[var(--hairline)] bg-[var(--surface-elevated)] text-[var(--ink-2)]'
                      }`}
                    >
                      SP 特别篇 ({spEpisodes.length})
                    </button>
                  )}
                </div>
              </div>
              <span className={`text-[12px] ${mutedText}`}>
                Bangumi 章节目录（仅展示信息）
              </span>
            </div>

            <div
              className={`grid gap-2.5 ${
                isPhone ? 'grid-cols-1' : isTV ? 'grid-cols-4' : 'grid-cols-3'
              }`}
            >
              {activeEpisodes.map((ep) => (
                <div
                  key={ep.id}
                  className={`flex items-start justify-between gap-2.5 rounded-[11px] px-3.5 py-2.5 text-left ${
                    !ep.aired
                      ? isDarkTV
                        ? 'border border-white/8 bg-white/[0.025] opacity-55'
                        : 'border border-[var(--hairline)] bg-[var(--surface-subtle)]/65 opacity-60'
                      : isDarkTV
                        ? 'border border-white/12 bg-white/[0.05]'
                        : 'border border-[var(--hairline)] bg-[var(--surface-elevated)]'
                  }`}
                >
                  <div className="min-w-0 flex-1">
                    <div className="flex items-center gap-2">
                      <span
                        className={`font-tech text-[11.5px] font-bold ${
                          ep.aired ? sectionIconColor : mutedText
                        }`}
                      >
                        {ep.type === 1
                          ? `SP ${String(ep.ep).padStart(2, '0')}`
                          : `EP ${String(ep.ep).padStart(2, '0')}`}
                      </span>
                      <span className="truncate text-[13px] font-semibold">
                        {ep.name_cn}
                      </span>
                    </div>
                    <div className={`mt-0.5 truncate text-[11px] ${mutedText}`}>
                      {ep.name}
                    </div>
                  </div>
                  <div className="shrink-0 text-right tabular-nums">
                    <div className={`font-tech text-[10.5px] ${mutedText}`}>
                      {ep.aired ? ep.airdate.slice(5) : '待放送'}
                    </div>
                    <div className={`font-tech text-[10px] ${mutedText}`}>
                      {ep.duration.slice(0, 5)}
                    </div>
                  </div>
                </div>
              ))}
            </div>
          </section>

          {/* 3. CLICKABLE CHARACTERS + SEIYUU (CV) / STAFF DUAL TAB */}
          <section>
            <div className="mb-3.5 flex flex-wrap items-center gap-3">
              <div className="flex items-center gap-2">
                <Users className={`h-4.5 w-4.5 ${sectionIconColor}`} />
                <h2 className={`font-bold ${isPhone ? 'text-[16px]' : 'text-[18px]'}`}>
                  角色与制作阵容
                </h2>
                <span className={`text-[12px] ${mutedText}`}>· 点击角色 / CV / Staff 查看详情</span>
              </div>
              <div className="flex items-center gap-1.5">
                <button
                  type="button"
                  onClick={() => setCastTab('characters')}
                  className={`h-7.5 rounded-full px-3.5 text-[12px] font-semibold transition-colors ${
                    castTab === 'characters'
                      ? 'bg-[var(--thumb-bg)] text-[var(--thumb-ink)]'
                      : isDarkTV
                        ? 'border border-white/14 bg-white/8 text-white/75'
                        : 'border border-[var(--hairline)] bg-[var(--surface-elevated)] text-[var(--ink-2)]'
                  }`}
                >
                  角色与声优 ({subject.characters.length})
                </button>
                <button
                  type="button"
                  onClick={() => setCastTab('staff')}
                  className={`h-7.5 rounded-full px-3.5 text-[12px] font-semibold transition-colors ${
                    castTab === 'staff'
                      ? 'bg-[var(--thumb-bg)] text-[var(--thumb-ink)]'
                      : isDarkTV
                        ? 'border border-white/14 bg-white/8 text-white/75'
                        : 'border border-[var(--hairline)] bg-[var(--surface-elevated)] text-[var(--ink-2)]'
                  }`}
                >
                  制作 Staff ({subject.persons.length})
                </button>
              </div>
            </div>

            {castTab === 'characters' ? (
              <div className="no-scrollbar flex gap-3.5 overflow-x-auto pb-1">
                {subject.characters.map((ch) => (
                  <div
                    key={ch.id}
                    className={`${cardSurface} shrink-0 overflow-hidden rounded-[12px] transition-all hover:border-[var(--acg-pink)]/50 ${
                      isPhone ? 'w-[126px]' : isTV ? 'w-[162px]' : 'w-[152px]'
                    }`}
                  >
                    {/* Clickable Character Area */}
                    <button
                      type="button"
                      onClick={() =>
                        onOpenEntity?.({ kind: 'character', character: ch, subject })
                      }
                      aria-label={`查看角色 ${ch.name_cn} 档案`}
                      className="group block w-full text-left"
                    >
                      <div
                        className={`relative w-full overflow-hidden ${
                          isPhone ? 'h-[126px]' : isTV ? 'h-[168px]' : 'h-[154px]'
                        }`}
                      >
                        <img
                          src={ART_URL[ch.avatar]}
                          alt={ch.name_cn}
                          referrerPolicy="no-referrer"
                          className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                        />
                      </div>
                      <div className="px-2.5 pt-2.5 pb-2">
                        <div className="flex items-center justify-between gap-1">
                          <span className="truncate text-[13px] font-bold transition-colors group-hover:text-[var(--acg-pink)]">
                            {ch.name_cn}
                          </span>
                          <span
                            className={`shrink-0 rounded px-1.5 py-0.5 text-[10px] font-semibold ${
                              ch.relation === '主角'
                                ? 'bg-[var(--acg-pink-soft)] text-[var(--acg-pink)]'
                                : isDarkTV
                                  ? 'bg-white/10 text-white/60'
                                  : 'bg-[var(--soft-fill)] text-[var(--ink-3)]'
                            }`}
                          >
                            {ch.relation}
                          </span>
                        </div>
                      </div>
                    </button>

                    {/* Clickable Paired Voice Actor (CV) Strip */}
                    <button
                      type="button"
                      onClick={() => onOpenEntity?.({ kind: 'person', name: ch.cvName })}
                      aria-label={`查看声优 ${ch.cvName} 档案`}
                      className={`group flex w-full items-center gap-2 border-t px-2.5 py-2 text-left transition-colors ${
                        isDarkTV
                          ? 'border-white/10 hover:bg-white/[0.08]'
                          : 'border-[var(--hairline)] hover:bg-[var(--acg-pink-soft)]'
                      }`}
                    >
                      <img
                        src={ART_URL[ch.cvAvatar]}
                        alt={ch.cvName}
                        referrerPolicy="no-referrer"
                        className="h-6 w-6 shrink-0 rounded-full object-cover ring-1 ring-[var(--hairline-strong)]"
                      />
                      <div className="min-w-0 flex-1">
                        <div className="truncate text-[11.5px] font-semibold transition-colors group-hover:text-[var(--acg-pink)]">
                          {ch.cvName}
                        </div>
                        <div className={`truncate text-[10px] ${mutedText}`}>CV · 点击看档案</div>
                      </div>
                    </button>
                  </div>
                ))}
              </div>
            ) : (
              <div className="no-scrollbar flex gap-3.5 overflow-x-auto pb-1">
                {subject.persons.map((p) => (
                  <button
                    key={p.id}
                    type="button"
                    onClick={() => onOpenEntity?.({ kind: 'person', name: p.name })}
                    aria-label={`查看 Staff ${p.name} 档案`}
                    className={`group shrink-0 text-left ${
                      isPhone ? 'w-[104px]' : isTV ? 'w-[138px]' : 'w-[126px]'
                    }`}
                  >
                    <div
                      className={`relative overflow-hidden rounded-[12px] border transition-all duration-200 group-hover:-translate-y-1 ${
                        isPhone ? 'h-[136px]' : isTV ? 'h-[180px]' : 'h-[164px]'
                      } ${
                        isDarkTV
                          ? 'border-white/14 bg-white/8 group-hover:border-[#ff7aa8]'
                          : 'border-[var(--hairline)] bg-[var(--surface-subtle)] group-hover:border-[var(--acg-pink)]'
                      }`}
                    >
                      <img
                        src={ART_URL[p.avatar]}
                        alt={p.name}
                        referrerPolicy="no-referrer"
                        className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                      />
                    </div>
                    <div className="mt-2 truncate text-[13px] font-bold transition-colors group-hover:text-[var(--acg-pink)]">
                      {p.name}
                    </div>
                    <div className={`truncate text-[11.5px] ${mutedText}`}>{p.relation}</div>
                  </button>
                ))}
              </div>
            )}
          </section>

          {/* 4. RELATED SUBJECTS (前传 / 续集 / 剧场版 / 原作 / 原声集) */}
          {subject.relations.length > 0 && (
            <section>
              <div className="mb-3 flex items-center gap-2">
                <Compass className={`h-4.5 w-4.5 ${sectionIconColor}`} />
                <h2 className={`font-bold ${isPhone ? 'text-[16px]' : 'text-[18px]'}`}>
                  关联作品
                </h2>
              </div>

              <div className="no-scrollbar flex gap-4 overflow-x-auto pb-1">
                {subject.relations.map((rel) => {
                  const target = rel.subjectId
                    ? allSubjects.find((s) => s.id === rel.subjectId)
                    : undefined;
                  return (
                    <button
                      key={`${subject.id}-rel-${rel.id}`}
                      type="button"
                      disabled={!target}
                      onClick={() => target && onOpenRelatedSubject(target)}
                      className={`group shrink-0 text-left ${
                        isPhone ? 'w-[112px]' : isTV ? 'w-[160px]' : 'w-[144px]'
                      } ${target ? 'cursor-pointer' : 'cursor-default opacity-88'}`}
                    >
                      <div
                        className={`relative aspect-[2/3] overflow-hidden rounded-[12px] border transition-transform duration-200 ${
                          target ? 'group-hover:-translate-y-1' : ''
                        } ${isDarkTV ? 'border-white/14 bg-white/5' : 'border-[var(--hairline)] bg-[var(--surface-subtle)]'}`}
                      >
                        <img
                          src={ART_URL[rel.cover]}
                          alt={rel.name_cn}
                          referrerPolicy="no-referrer"
                          className="h-full w-full object-cover"
                        />
                      </div>
                      <div className={`font-tech mt-2 text-[11px] font-semibold ${sectionIconColor}`}>
                        {rel.relation} · {rel.platform}
                      </div>
                      <div className="mt-0.5 truncate text-[13px] font-bold group-hover:text-[var(--acg-pink)]">
                        {rel.name_cn}
                      </div>
                      <div className={`font-tech text-[11px] ${mutedText}`}>{rel.year}</div>
                    </button>
                  );
                })}
              </div>
            </section>
          )}

          {/* 5. BANGUMI INFOBOX ARCHIVE (4-COL BORDERED CARDS) */}
          <section>
            <div className="mb-3 flex items-center gap-2">
              <Info className={`h-4.5 w-4.5 ${sectionIconColor}`} />
              <h2 className={`font-bold ${isPhone ? 'text-[16px]' : 'text-[18px]'}`}>
                番剧档案
              </h2>
            </div>
            <div
              className={`grid gap-3 ${
                isPhone ? 'grid-cols-2' : 'grid-cols-4'
              }`}
            >
              {subject.infobox.map((row) => (
                <div
                  key={row.key}
                  className={`${cardSurface} rounded-[12px] px-4 py-3`}
                >
                  <div className={`text-[11.5px] font-medium ${mutedText}`}>{row.key}</div>
                  <div className="mt-1 truncate text-[13.5px] font-semibold">{row.value}</div>
                </div>
              ))}
            </div>
          </section>
        </div>
      </div>
    </motion.div>
  );
}
