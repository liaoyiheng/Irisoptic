import { useMemo, useRef, useState } from 'react';
import { motion } from 'motion/react';
import {
  Award,
  Briefcase,
  ChevronLeft,
  Clapperboard,
  Film,
  Info,
  Minus,
  Search,
  Square,
  Star,
  User,
  X,
} from 'lucide-react';
import { ART_URL } from '../../data/catalog';
import { resolveTmdbPersonProfile, type TitleItem } from '../../lib/tvboxLogic';
import type { PlatformId, ThemeMode } from '../StageBar';

interface TmdbPersonDetailPageProps {
  personName: string;
  allTitles: TitleItem[];
  platform: PlatformId;
  theme?: ThemeMode;
  onBack: () => void;
  onCloseAll: () => void;
  onOpenTitle: (title: TitleItem) => void;
  onSearchSources: (query: string) => void;
}

function getInitials(name: string): string {
  const clean = name.trim();
  if (!clean) return '?';
  if (/[\u4e00-\u9fa5]/.test(clean)) return clean.slice(0, 2);
  const parts = clean.split(/[\s·.]+/).filter(Boolean);
  return parts.length >= 2 ? `${parts[0][0]}${parts[1][0]}`.toUpperCase() : clean.slice(0, 2).toUpperCase();
}

/**
 * TMDB Person Detail Dossier (影人档案):
 * Mirrors real TMDB v3 GET /person/{person_id} + GET /person/{person_id}/combined_credits.
 * Theme-aware across Desktop, TV, and Mobile (Light Porcelain & Dark Cinema).
 */
export function TmdbPersonDetailPage({
  personName,
  allTitles,
  platform,
  onBack,
  onCloseAll,
  onOpenTitle,
  onSearchSources,
}: TmdbPersonDetailPageProps) {
  const isPhone = platform === 'phone';
  const isTV = platform === 'tv';
  const isDesktop = platform === 'desktop';

  const profile = useMemo(
    () => resolveTmdbPersonProfile(personName, allTitles),
    [personName, allTitles]
  );

  const [creditTab, setCreditTab] = useState<'all' | 'cast' | 'crew'>('all');
  const [scrollTop, setScrollTop] = useState(0);
  const scrollRef = useRef<HTMLDivElement | null>(null);

  const scrolledBar = scrollTop > (isPhone ? 90 : 120);

  const infoRows = useMemo(
    () => [
      { k: '主要职业', v: profile.knownForDepartment },
      { k: '外文名', v: profile.originalName },
      { k: '出生日期', v: profile.birthday },
      { k: '出生地', v: profile.placeOfBirth },
      { k: 'TMDB 热度', v: profile.popularity.toFixed(1) },
      { k: 'TMDB ID', v: `person/${profile.id}` },
    ],
    [profile]
  );

  const visibleCast = creditTab === 'crew' ? [] : profile.castCredits;
  const visibleCrew = creditTab === 'cast' ? [] : profile.crewCredits;

  return (
    <motion.div
      key={`tmdb-person-${platform}-${profile.name}`}
      initial={{ opacity: 0, y: isPhone ? 14 : 6 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: 8 }}
      transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
      role="region"
      aria-label={`${profile.name} TMDB 影人档案`}
      className="absolute inset-0 z-[52] flex flex-col overflow-hidden bg-[var(--app-bg)] text-[var(--ink-1)]"
    >
      {/* Floating / Sticky Header */}
      <header
        className={`absolute top-0 right-0 left-0 z-30 flex items-center justify-between gap-3 transition-all duration-200 ${
          isPhone
            ? `px-4 pt-10 pb-2.5 ${
                scrolledBar
                  ? 'border-b border-[var(--hairline)] bg-[var(--app-bg)]/94 backdrop-blur-xl'
                  : 'bg-transparent'
              }`
            : isTV
              ? `h-[76px] px-14 pt-2 ${
                  scrolledBar
                    ? 'border-b border-[var(--hairline)] bg-[var(--app-bg)]/92 backdrop-blur-xl'
                    : 'bg-transparent'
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
            onClick={onBack}
            className={`flex shrink-0 items-center justify-center gap-1 rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] font-semibold text-[var(--ink-1)] whitespace-nowrap shadow-xs transition-colors hover:border-[var(--accent)] hover:text-[var(--accent)] ${
              isPhone ? 'h-9 w-9' : isTV ? 'h-10.5 px-5 text-[14.5px]' : 'h-8.5 px-3.5 text-[13px]'
            }`}
          >
            <ChevronLeft className="h-4 w-4 shrink-0" />
            {!isPhone && <span>返回</span>}
          </button>

          {scrolledBar && (
            <span className="truncate text-[15px] font-bold text-[var(--ink-1)]">
              {profile.name} · 影人档案
            </span>
          )}
        </div>

        {isDesktop && (
          <div className="flex items-center gap-0.5 text-[var(--ink-2)]" aria-label="窗口控制">
            <button
              type="button"
              onClick={onCloseAll}
              aria-label="最小化"
              className="flex h-7 w-7 items-center justify-center rounded-[6px] hover:bg-black/8 dark:hover:bg-white/10"
            >
              <Minus className="h-3.5 w-3.5" />
            </button>
            <button
              type="button"
              onClick={onCloseAll}
              aria-label="最大化"
              className="flex h-7 w-7 items-center justify-center rounded-[6px] hover:bg-black/8 dark:hover:bg-white/10"
            >
              <Square className="h-3 w-3" />
            </button>
            <button
              type="button"
              onClick={onCloseAll}
              aria-label="关闭"
              className="flex h-7 w-7 items-center justify-center rounded-[6px] hover:bg-[var(--danger)] hover:text-white"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
        )}
      </header>

      {/* Scrollable Body */}
      <div
        ref={scrollRef}
        onScroll={(e) => setScrollTop(e.currentTarget.scrollTop)}
        className={`thin-scrollbar relative z-10 flex-1 overflow-y-auto ${
          isPhone ? 'px-4 pt-24 pb-16 space-y-6' : isTV ? 'px-14 pt-24 pb-16 space-y-9' : 'px-10 pt-20 pb-14 space-y-8'
        }`}
      >
        {/* Top Hero Dossier Card */}
        <section className="relative overflow-hidden rounded-[22px] border border-[var(--hairline)] bg-[var(--surface-elevated)] shadow-xs">
          <div aria-hidden="true" className="pointer-events-none absolute inset-0 overflow-hidden opacity-12 dark:opacity-20">
            <img
              src={ART_URL[profile.artKey]}
              alt=""
              referrerPolicy="no-referrer"
              className="h-full w-full scale-115 object-cover blur-3xl"
            />
          </div>

          <div
            className={`relative z-10 flex ${
              isPhone ? 'flex-col gap-4 p-4' : 'items-start gap-7 p-7'
            }`}
          >
            {/* Studio Portrait */}
            <div
              className={`relative shrink-0 overflow-hidden rounded-[16px] border border-[var(--hairline-strong)] shadow-md ${
                isPhone ? 'h-[164px] w-[116px]' : isTV ? 'h-[236px] w-[166px]' : 'h-[216px] w-[152px]'
              }`}
              style={{
                background: 'linear-gradient(155deg, #2c3e55 0%, #17212f 60%, #0d121b 100%)',
              }}
            >
              <img
                src={ART_URL[profile.artKey]}
                alt={profile.name}
                referrerPolicy="no-referrer"
                className="h-full w-full object-cover object-top opacity-40 mix-blend-luminosity"
              />
              <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
                <div className="flex h-16 w-16 items-center justify-center rounded-full border border-white/30 bg-white/14 text-[22px] font-extrabold text-white backdrop-blur-md">
                  {getInitials(profile.name)}
                </div>
              </div>
            </div>

            <div className="min-w-0 flex-1">
              <div className="flex flex-wrap items-center gap-2 text-[12px] font-semibold text-[var(--accent)]">
                <User className="h-3.5 w-3.5" />
                <span>TMDB 影人档案</span>
                <span className="text-[var(--ink-3)]">·</span>
                <span>{profile.knownForDepartment}</span>
              </div>

              <h1
                className={`font-cinema-title mt-1 font-extrabold tracking-[-0.025em] text-[var(--ink-1)] ${
                  isPhone ? 'text-[24px]' : isTV ? 'text-[38px]' : 'text-[32px]'
                }`}
              >
                {profile.name}
              </h1>

              {profile.originalName && profile.originalName !== profile.name && (
                <div className="mt-0.5 text-[13.5px] text-[var(--ink-3)]">{profile.originalName}</div>
              )}

              <p className="mt-3 max-w-[68ch] text-[13.5px] leading-[1.72] text-[var(--ink-2)]">
                {profile.biography}
              </p>

              <div className="mt-4 flex flex-wrap items-center gap-2.5">
                <button
                  type="button"
                  onClick={() => onSearchSources(profile.name)}
                  className="btn-primary-ui inline-flex h-9.5 items-center gap-1.5 rounded-full px-5 text-[13px] font-bold whitespace-nowrap"
                >
                  <Search className="h-3.5 w-3.5" />
                  <span>全站搜索 TA 的作品</span>
                </button>
                <span className="text-[12.5px] text-[var(--ink-3)] tabular-nums">
                  共收录 {profile.castCredits.length} 部参演 · {profile.crewCredits.length} 部主创作品
                </span>
              </div>
            </div>
          </div>
        </section>

        {/* Personal Metadata Grid */}
        <section>
          <div className="mb-3 flex items-center gap-2">
            <Info className="h-4.5 w-4.5 text-[var(--accent)]" />
            <h2 className="text-[17px] font-bold text-[var(--ink-1)]">个人资料</h2>
          </div>
          <div className={`grid gap-3 ${isPhone ? 'grid-cols-2' : 'grid-cols-3'}`}>
            {infoRows.map((row) => (
              <div
                key={row.k}
                className="rounded-[12px] border border-[var(--hairline)] bg-[var(--surface-elevated)] px-4 py-3"
              >
                <div className="text-[11.5px] text-[var(--ink-3)]">{row.k}</div>
                <div className="mt-1 truncate text-[13.5px] font-semibold text-[var(--ink-1)]">
                  {row.v}
                </div>
              </div>
            ))}
          </div>
        </section>

        {/* Representative Known-For Strip */}
        {profile.knownFor.length > 0 && (
          <section>
            <div className="mb-3.5 flex items-center gap-2">
              <Award className="h-4.5 w-4.5 text-[var(--accent)]" />
              <h2 className="text-[17px] font-bold text-[var(--ink-1)]">代表作品</h2>
            </div>
            <div className={`grid gap-4 ${isPhone ? 'grid-cols-3 gap-2.5' : 'grid-cols-6'}`}>
              {profile.knownFor.map((item) => (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => onOpenTitle(item)}
                  className="group text-left"
                >
                  <div className="relative aspect-[2/3] overflow-hidden rounded-[12px] border border-[var(--hairline)] bg-[var(--surface-subtle)] transition-transform duration-200 group-hover:-translate-y-1">
                    <img
                      src={ART_URL[item.po]}
                      alt={item.t}
                      referrerPolicy="no-referrer"
                      className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                    />
                  </div>
                  <div className="mt-2 truncate text-[13px] font-bold text-[var(--ink-1)] group-hover:text-[var(--accent)]">
                    {item.t}
                  </div>
                  <div className="mt-0.5 flex items-center gap-1.5 text-[11px] text-[var(--ink-3)] tabular-nums">
                    <span>{item.year}</span>
                    <span>·</span>
                    <span className="inline-flex items-center gap-0.5 font-semibold text-[var(--accent)]">
                      <Star className="h-3 w-3 fill-current" />
                      {item.score}
                    </span>
                  </div>
                </button>
              ))}
            </div>
          </section>
        )}

        {/* Combined Credits (参演 / 主创) */}
        <section>
          <div className="mb-3.5 flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-2">
              <Clapperboard className="h-4.5 w-4.5 text-[var(--accent)]" />
              <h2 className="text-[17px] font-bold text-[var(--ink-1)]">完整作品年表</h2>
            </div>
            <div className="flex items-center gap-1.5">
              {(
                [
                  { id: 'all', label: `全部 (${profile.castCredits.length + profile.crewCredits.length})` },
                  { id: 'cast', label: `参演 (${profile.castCredits.length})` },
                  { id: 'crew', label: `主创 (${profile.crewCredits.length})` },
                ] as const
              ).map((tab) => (
                <button
                  key={tab.id}
                  type="button"
                  onClick={() => setCreditTab(tab.id)}
                  className={`h-8 rounded-full px-3.5 text-[12px] font-semibold transition-colors ${
                    creditTab === tab.id
                      ? 'bg-[var(--thumb-bg)] text-[var(--thumb-ink)]'
                      : 'border border-[var(--hairline)] bg-[var(--surface-elevated)] text-[var(--ink-2)] hover:text-[var(--ink-1)]'
                  }`}
                >
                  {tab.label}
                </button>
              ))}
            </div>
          </div>

          <div className="space-y-2.5">
            {visibleCast.map((credit) => (
              <button
                key={`cast-${credit.title.id}`}
                type="button"
                onClick={() => onOpenTitle(credit.title)}
                className="group flex w-full items-center gap-3.5 rounded-[14px] border border-[var(--hairline)] bg-[var(--surface-elevated)] p-3 text-left transition-all hover:border-[var(--accent)]/50"
              >
                <img
                  src={ART_URL[credit.title.po]}
                  alt={credit.title.t}
                  referrerPolicy="no-referrer"
                  className="h-14 w-10 shrink-0 rounded-[8px] object-cover"
                />
                <div className="min-w-0 flex-1">
                  <div className="flex items-center gap-2">
                    <span className="font-tech text-[12px] font-semibold text-[var(--ink-3)] tabular-nums">
                      {credit.title.year}
                    </span>
                    <span className="truncate text-[14px] font-bold text-[var(--ink-1)] group-hover:text-[var(--accent)]">
                      {credit.title.t}
                    </span>
                  </div>
                  <div className="mt-0.5 flex items-center gap-2 text-[12px] text-[var(--ink-2)]">
                    <Film className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                    <span className="truncate">饰演：{credit.character}</span>
                  </div>
                </div>
                <div className="shrink-0 text-right tabular-nums">
                  <div className="text-[13px] font-bold text-[var(--accent)]">★ {credit.title.score}</div>
                  <div className="text-[11px] text-[var(--ink-3)]">{credit.title.type}</div>
                </div>
              </button>
            ))}

            {visibleCrew.map((credit, idx) => (
              <button
                key={`crew-${credit.title.id}-${credit.job}-${idx}`}
                type="button"
                onClick={() => onOpenTitle(credit.title)}
                className="group flex w-full items-center gap-3.5 rounded-[14px] border border-[var(--hairline)] bg-[var(--surface-elevated)] p-3 text-left transition-all hover:border-[var(--accent)]/50"
              >
                <img
                  src={ART_URL[credit.title.po]}
                  alt={credit.title.t}
                  referrerPolicy="no-referrer"
                  className="h-14 w-10 shrink-0 rounded-[8px] object-cover"
                />
                <div className="min-w-0 flex-1">
                  <div className="flex items-center gap-2">
                    <span className="font-tech text-[12px] font-semibold text-[var(--ink-3)] tabular-nums">
                      {credit.title.year}
                    </span>
                    <span className="truncate text-[14px] font-bold text-[var(--ink-1)] group-hover:text-[var(--accent)]">
                      {credit.title.t}
                    </span>
                  </div>
                  <div className="mt-0.5 flex items-center gap-2 text-[12px] text-[var(--ink-2)]">
                    <Briefcase className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                    <span className="truncate">担任：{credit.job}</span>
                  </div>
                </div>
                <div className="shrink-0 text-right tabular-nums">
                  <div className="text-[13px] font-bold text-[var(--accent)]">★ {credit.title.score}</div>
                  <div className="text-[11px] text-[var(--ink-3)]">{credit.title.type}</div>
                </div>
              </button>
            ))}

            {visibleCast.length === 0 && visibleCrew.length === 0 && (
              <div className="rounded-[14px] border border-[var(--hairline)] bg-[var(--surface-elevated)] p-6 text-center text-[13px] text-[var(--ink-3)]">
                暂无该分类下的作品记录
              </div>
            )}
          </div>
        </section>
      </div>
    </motion.div>
  );
}
