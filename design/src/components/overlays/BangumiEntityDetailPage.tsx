import { useMemo, useRef, useState } from 'react';
import { motion } from 'motion/react';
import {
  Briefcase,
  ChevronLeft,
  Info,
  Mic2,
  Minus,
  Sparkles,
  Square,
  Star,
  UserRound,
  X,
} from 'lucide-react';
import { ART_URL } from '../../data/catalog';
import {
  resolveBangumiCharacterProfile,
  resolveBangumiPersonProfile,
  type BangumiCharacter,
  type BangumiSubject,
} from '../../lib/bangumiLogic';
import type { PlatformId, ThemeMode } from '../StageBar';

export type BangumiEntityTarget =
  | { kind: 'person'; name: string }
  | { kind: 'character'; character: BangumiCharacter; subject: BangumiSubject };

interface BangumiEntityDetailPageProps {
  target: BangumiEntityTarget;
  allSubjects: BangumiSubject[];
  platform: PlatformId;
  theme?: ThemeMode;
  onBack: () => void;
  onCloseAll: () => void;
  onOpenSubject: (subject: BangumiSubject) => void;
  onOpenEntity: (next: BangumiEntityTarget) => void;
}

/**
 * Bangumi Person (CV / Staff) & Character Detail Page:
 * Mirrors real Bangumi API v0 endpoints:
 * - Person: GET /v0/persons/{person_id} + /characters + /subjects
 * - Character: GET /v0/characters/{character_id} + /persons + /subjects
 * Fully theme-aware across Desktop, TV, and Mobile (Light Porcelain & Dark Obsidian).
 */
export function BangumiEntityDetailPage({
  target,
  allSubjects,
  platform,
  onBack,
  onCloseAll,
  onOpenSubject,
  onOpenEntity,
}: BangumiEntityDetailPageProps) {
  const isPhone = platform === 'phone';
  const isTV = platform === 'tv';
  const isDesktop = platform === 'desktop';

  const personProfile = useMemo(
    () => (target.kind === 'person' ? resolveBangumiPersonProfile(target.name, allSubjects) : null),
    [target, allSubjects]
  );

  const characterProfile = useMemo(
    () =>
      target.kind === 'character'
        ? resolveBangumiCharacterProfile(target.character, target.subject, allSubjects)
        : null,
    [target, allSubjects]
  );

  const [scrollTop, setScrollTop] = useState(0);
  const scrollRef = useRef<HTMLDivElement | null>(null);
  const scrolledBar = scrollTop > (isPhone ? 90 : 120);

  const displayName = personProfile ? personProfile.name : characterProfile!.name_cn;
  const nativeName = personProfile ? personProfile.nativeName : characterProfile!.name;
  const avatarKey = personProfile ? personProfile.avatar : characterProfile!.avatar;
  const summary = personProfile ? personProfile.summary : characterProfile!.summary;
  const infobox = personProfile ? personProfile.infobox : characterProfile!.infobox;
  const badgeText = personProfile
    ? `Bangumi 人物档案 · ${personProfile.career.join(' / ')}`
    : `Bangumi 角色档案 · ${characterProfile!.relation}`;

  return (
    <motion.div
      key={`bgm-entity-${platform}-${target.kind}-${displayName}`}
      initial={{ opacity: 0, y: isPhone ? 14 : 6 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: 8 }}
      transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
      role="region"
      aria-label={`${displayName} Bangumi 档案`}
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
            className={`flex shrink-0 items-center justify-center gap-1 rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] font-semibold text-[var(--ink-1)] whitespace-nowrap shadow-xs transition-colors hover:border-[var(--acg-pink)] hover:text-[var(--acg-pink)] ${
              isPhone ? 'h-9 w-9' : isTV ? 'h-10.5 px-5 text-[14.5px]' : 'h-8.5 px-3.5 text-[13px]'
            }`}
          >
            <ChevronLeft className="h-4 w-4 shrink-0" />
            {!isPhone && <span>返回</span>}
          </button>

          {scrolledBar && (
            <span className="truncate text-[15px] font-bold text-[var(--ink-1)]">{displayName}</span>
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
        {/* ACG Hero Card */}
        <section className="relative overflow-hidden rounded-[22px] border border-[var(--acg-border)] bg-[var(--acg-surface)] shadow-xs">
          <div aria-hidden="true" className="pointer-events-none absolute inset-0 overflow-hidden">
            <img
              src={ART_URL[avatarKey]}
              alt=""
              referrerPolicy="no-referrer"
              className="h-full w-full scale-125 object-cover opacity-18 blur-3xl dark:opacity-28"
            />
            <div className="acg-halftone absolute inset-0 text-[#f43f7d]/[0.045] dark:text-white/[0.04]" />
          </div>

          <div
            className={`relative z-10 flex ${
              isPhone ? 'flex-col gap-4 p-4' : 'items-start gap-7 p-7'
            }`}
          >
            <div
              className={`shrink-0 overflow-hidden rounded-[16px] border border-[var(--hairline-strong)] bg-[var(--surface-subtle)] shadow-md ${
                isPhone ? 'h-[156px] w-[112px]' : isTV ? 'h-[232px] w-[166px]' : 'h-[212px] w-[152px]'
              }`}
            >
              <img
                src={ART_URL[avatarKey]}
                alt={displayName}
                referrerPolicy="no-referrer"
                className="h-full w-full object-cover"
              />
            </div>

            <div className="min-w-0 flex-1">
              <div className="flex flex-wrap items-center gap-2 text-[12px] font-bold text-[var(--acg-pink)]">
                {target.kind === 'person' ? (
                  <Mic2 className="h-3.5 w-3.5" />
                ) : (
                  <UserRound className="h-3.5 w-3.5" />
                )}
                <span>{badgeText}</span>
              </div>

              <h1
                className={`font-cinema-title mt-1 font-extrabold tracking-[-0.025em] text-[var(--ink-1)] ${
                  isPhone ? 'text-[24px]' : isTV ? 'text-[38px]' : 'text-[32px]'
                }`}
              >
                {displayName}
              </h1>

              {nativeName && nativeName !== displayName && (
                <div className="mt-0.5 text-[13.5px] text-[var(--ink-3)]">{nativeName}</div>
              )}

              <p className="mt-3 max-w-[68ch] text-[13.5px] leading-[1.72] text-[var(--ink-2)]">
                {summary}
              </p>

              <div className="mt-3.5 text-[12px] font-medium text-[var(--ink-3)] tabular-nums">
                {personProfile
                  ? `Bangumi Person #${personProfile.id} · 收录 ${personProfile.voicedCharacters.length} 项配音角色 / ${personProfile.relatedSubjects.length} 项参与条目`
                  : `Bangumi Character #${characterProfile!.id} · 登场于 ${characterProfile!.appearances.length} 部动画`}
              </div>
            </div>
          </div>
        </section>

        {/* Bangumi Infobox Grid */}
        <section>
          <div className="mb-3 flex items-center gap-2">
            <Info className="h-4.5 w-4.5 text-[var(--acg-pink)]" />
            <h2 className="text-[17px] font-bold text-[var(--ink-1)]">
              {target.kind === 'person' ? '人物资料' : '角色资料'}
            </h2>
          </div>
          <div className={`grid gap-3 ${isPhone ? 'grid-cols-2' : 'grid-cols-3'}`}>
            {infobox.map((row) => (
              <div
                key={row.key}
                className="rounded-[12px] border border-[var(--hairline)] bg-[var(--surface-elevated)] px-4 py-3"
              >
                <div className="text-[11.5px] text-[var(--ink-3)]">{row.key}</div>
                <div className="mt-1 truncate text-[13.5px] font-semibold text-[var(--ink-1)]">
                  {row.value}
                </div>
              </div>
            ))}
          </div>
        </section>

        {/* PERSON MODE: Voiced Characters (/v0/persons/{id}/characters) */}
        {personProfile && personProfile.voicedCharacters.length > 0 && (
          <section>
            <div className="mb-3.5 flex items-center gap-2">
              <Mic2 className="h-4.5 w-4.5 text-[var(--acg-pink)]" />
              <h2 className="text-[17px] font-bold text-[var(--ink-1)]">
                配音角色 ({personProfile.voicedCharacters.length})
              </h2>
            </div>

            <div className={`grid gap-3 ${isPhone ? 'grid-cols-1' : 'grid-cols-2'}`}>
              {personProfile.voicedCharacters.map((role) => (
                <div
                  key={`${role.subject.id}-${role.character.id}`}
                  className="flex items-center justify-between gap-3 rounded-[14px] border border-[var(--hairline)] bg-[var(--surface-elevated)] p-3"
                >
                  {/* Clickable Character Side */}
                  <button
                    type="button"
                    onClick={() =>
                      onOpenEntity({
                        kind: 'character',
                        character: role.character,
                        subject: role.subject,
                      })
                    }
                    className="group flex min-w-0 flex-1 items-center gap-3 text-left"
                  >
                    <img
                      src={ART_URL[role.character.avatar]}
                      alt={role.character.name_cn}
                      referrerPolicy="no-referrer"
                      className="h-14 w-11 shrink-0 rounded-[9px] object-cover ring-1 ring-[var(--hairline)]"
                    />
                    <div className="min-w-0">
                      <div className="truncate text-[14px] font-bold text-[var(--ink-1)] group-hover:text-[var(--acg-pink)]">
                        {role.character.name_cn}
                      </div>
                      <div className="truncate text-[11.5px] text-[var(--ink-3)]">
                        {role.character.relation} · {role.character.name}
                      </div>
                    </div>
                  </button>

                  {/* Clickable Anime Side */}
                  <button
                    type="button"
                    onClick={() => onOpenSubject(role.subject)}
                    className="group flex min-w-0 flex-1 items-center justify-end gap-2.5 text-right"
                  >
                    <div className="min-w-0">
                      <div className="truncate text-[13px] font-semibold text-[var(--ink-1)] group-hover:text-[var(--acg-sky)]">
                        {role.subject.name_cn}
                      </div>
                      <div className="truncate text-[11px] text-[var(--ink-3)] tabular-nums">
                        {role.subject.rating.score > 0
                          ? `★ ${role.subject.rating.score.toFixed(1)}`
                          : '待播'}{' '}
                        · {role.subject.year}
                      </div>
                    </div>
                    <img
                      src={ART_URL[role.subject.cover]}
                      alt={role.subject.name_cn}
                      referrerPolicy="no-referrer"
                      className="h-14 w-10 shrink-0 rounded-[8px] object-cover ring-1 ring-[var(--hairline)]"
                    />
                  </button>
                </div>
              ))}
            </div>
          </section>
        )}

        {/* PERSON MODE: Credited Staff Subjects (/v0/persons/{id}/subjects) */}
        {personProfile && personProfile.relatedSubjects.length > 0 && (
          <section>
            <div className="mb-3.5 flex items-center gap-2">
              <Briefcase className="h-4.5 w-4.5 text-[var(--acg-pink)]" />
              <h2 className="text-[17px] font-bold text-[var(--ink-1)]">
                参与制作作品 ({personProfile.relatedSubjects.length})
              </h2>
            </div>

            <div className={`grid gap-4 ${isPhone ? 'grid-cols-3 gap-2.5' : 'grid-cols-6'}`}>
              {personProfile.relatedSubjects.map((credit, idx) => (
                <button
                  key={`${credit.subject.id}-${credit.relation}-${idx}`}
                  type="button"
                  onClick={() => onOpenSubject(credit.subject)}
                  className="group text-left"
                >
                  <div className="relative aspect-[2/3] overflow-hidden rounded-[12px] border border-[var(--hairline)] bg-[var(--surface-subtle)] transition-transform duration-200 group-hover:-translate-y-1">
                    <img
                      src={ART_URL[credit.subject.cover]}
                      alt={credit.subject.name_cn}
                      referrerPolicy="no-referrer"
                      className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                    />
                  </div>
                  <div className="mt-2 truncate text-[11px] font-semibold text-[var(--acg-pink)]">
                    {credit.relation}
                  </div>
                  <div className="truncate text-[13px] font-bold text-[var(--ink-1)] group-hover:text-[var(--acg-pink)]">
                    {credit.subject.name_cn}
                  </div>
                  <div className="mt-0.5 flex items-center gap-1 text-[11px] text-[var(--ink-3)] tabular-nums">
                    {credit.subject.rating.score > 0 ? (
                      <>
                        <Star className="h-3 w-3 fill-current text-[var(--acg-gold)]" />
                        <span>{credit.subject.rating.score.toFixed(1)}</span>
                      </>
                    ) : (
                      <span>待播</span>
                    )}
                    <span>· {credit.subject.year}</span>
                  </div>
                </button>
              ))}
            </div>
          </section>
        )}

        {/* CHARACTER MODE: Voice Actors (/v0/characters/{id}/persons) */}
        {characterProfile && characterProfile.voiceActors.length > 0 && (
          <section>
            <div className="mb-3.5 flex items-center gap-2">
              <Mic2 className="h-4.5 w-4.5 text-[var(--acg-pink)]" />
              <h2 className="text-[17px] font-bold text-[var(--ink-1)]">担当声优 (CV)</h2>
            </div>
            <div className={`grid gap-3 ${isPhone ? 'grid-cols-1' : 'grid-cols-3'}`}>
              {characterProfile.voiceActors.map((cv) => (
                <button
                  key={cv.name}
                  type="button"
                  onClick={() => onOpenEntity({ kind: 'person', name: cv.name })}
                  className="group flex items-center gap-3.5 rounded-[14px] border border-[var(--hairline)] bg-[var(--surface-elevated)] p-3.5 text-left transition-all hover:border-[var(--acg-pink)]/55"
                >
                  <img
                    src={ART_URL[cv.avatar]}
                    alt={cv.name}
                    referrerPolicy="no-referrer"
                    className="h-14 w-14 shrink-0 rounded-full object-cover ring-2 ring-[var(--acg-border)]"
                  />
                  <div className="min-w-0 flex-1">
                    <div className="truncate text-[15px] font-bold text-[var(--ink-1)] group-hover:text-[var(--acg-pink)]">
                      {cv.name}
                    </div>
                    <div className="truncate text-[12px] text-[var(--ink-3)]">{cv.nativeName}</div>
                    <div className="mt-1 text-[11.5px] font-semibold text-[var(--acg-pink)]">
                      查看声优档案与全部角色 ›
                    </div>
                  </div>
                </button>
              ))}
            </div>
          </section>
        )}

        {/* CHARACTER MODE: Appearing Subjects (/v0/characters/{id}/subjects) */}
        {characterProfile && characterProfile.appearances.length > 0 && (
          <section>
            <div className="mb-3.5 flex items-center gap-2">
              <Sparkles className="h-4.5 w-4.5 text-[var(--acg-pink)]" />
              <h2 className="text-[17px] font-bold text-[var(--ink-1)]">
                登场动画 ({characterProfile.appearances.length})
              </h2>
            </div>
            <div className={`grid gap-4 ${isPhone ? 'grid-cols-3 gap-2.5' : 'grid-cols-6'}`}>
              {characterProfile.appearances.map((app) => (
                <button
                  key={app.subject.id}
                  type="button"
                  onClick={() => onOpenSubject(app.subject)}
                  className="group text-left"
                >
                  <div className="relative aspect-[2/3] overflow-hidden rounded-[12px] border border-[var(--hairline)] bg-[var(--surface-subtle)] transition-transform duration-200 group-hover:-translate-y-1">
                    <img
                      src={ART_URL[app.subject.cover]}
                      alt={app.subject.name_cn}
                      referrerPolicy="no-referrer"
                      className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                    />
                  </div>
                  <div className="mt-2 truncate text-[11px] font-semibold text-[var(--acg-pink)]">
                    {app.relation}
                  </div>
                  <div className="truncate text-[13px] font-bold text-[var(--ink-1)] group-hover:text-[var(--acg-pink)]">
                    {app.subject.name_cn}
                  </div>
                  <div className="mt-0.5 text-[11px] text-[var(--ink-3)] tabular-nums">
                    {app.subject.rating.score > 0
                      ? `★ ${app.subject.rating.score.toFixed(1)}`
                      : '待播'}{' '}
                    · {app.subject.year}
                  </div>
                </button>
              ))}
            </div>
          </section>
        )}
      </div>
    </motion.div>
  );
}
