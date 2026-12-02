import React, { useEffect, useId, useRef } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { AlertCircle, Film, Heart, Info, KeyRound, Loader2, Play, Search } from 'lucide-react';
import type { ContextMenuState, TitleItem } from '../../types/iris';

export interface SegmentedOption<T extends string> {
  value: T;
  label: string;
}

export interface SegmentedControlProps<T extends string> {
  options: SegmentedOption<T>[];
  value: T;
  onChange: (v: T) => void;
  compact?: boolean;
  className?: string;
}

export function SegmentedControl<T extends string>({
  options,
  value,
  onChange,
  compact = false,
  className = '',
}: SegmentedControlProps<T>) {
  const pillId = useId();
  return (
    <div
      role="tablist"
      className={`inline-flex items-center rounded-full p-[3px] bg-[var(--subtle)] border border-[var(--hairline)] select-none ${className}`}
    >
      {options.map((opt) => {
        const active = opt.value === value;
        return (
          <button
            key={opt.value}
            type="button"
            role="tab"
            aria-selected={active}
            onClick={() => onChange(opt.value)}
            className={`relative z-[1] whitespace-nowrap rounded-full font-medium cursor-pointer lg-press-sm transition-[color,opacity] duration-150 ${
              compact ? 'px-2.5 py-0.5 text-[var(--text-sm)] leading-[20px]' : 'px-3.5 py-1.5 text-[var(--text-sm)] leading-[20px]'
            } ${active ? 'text-[var(--fg-1)]' : 'text-[var(--fg-2)] hover:text-[var(--fg-1)]'}`}
          >
            {active && (
              <motion.span
                layoutId={`iris-seg-${pillId}`}
                transition={{ type: 'spring', stiffness: 460, damping: 36, mass: 0.8 }}
                className="absolute inset-0 -z-[1] rounded-full bg-[var(--sel-pill)] border border-[var(--glass-rim)] shadow-[0_2px_8px_rgba(0,0,0,0.18),inset_0_1px_0_var(--glass-inset)] pointer-events-none"
              />
            )}
            {opt.label}
          </button>
        );
      })}
    </div>
  );
}

export interface AppleSwitchProps {
  checked: boolean;
  onChange: (v: boolean) => void;
  label?: string;
  disabled?: boolean;
}

export function AppleSwitch({ checked, onChange, label, disabled = false }: AppleSwitchProps) {
  const control = (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      disabled={disabled}
      onClick={() => { if (!disabled) onChange(!checked); }}
      className={`relative inline-flex items-center w-[46px] h-[27px] rounded-full p-[2px] shrink-0 transition-[background-color,border-color,opacity] duration-200 ${
        disabled ? 'opacity-45 cursor-not-allowed' : 'cursor-pointer'
      } ${checked ? 'bg-[var(--ok)] border border-transparent' : 'bg-[var(--subtle)] border border-[var(--hairline)]'}`}
    >
      <motion.span
        animate={{ x: checked ? 19 : 0 }}
        transition={{ type: 'spring', stiffness: 520, damping: 34, mass: 0.75 }}
        className="block w-[23px] h-[23px] rounded-full bg-white shadow-[0_2px_6px_rgba(0,0,0,0.28),0_1px_2px_rgba(0,0,0,0.16)] pointer-events-none"
      />
    </button>
  );

  if (!label) return control;
  return (
    <div className="inline-flex items-center gap-2.5">
      {control}
      <span
        onClick={() => { if (!disabled) onChange(!checked); }}
        className={`text-[var(--text-sm)] text-[var(--fg-1)] select-none ${disabled ? 'opacity-45 cursor-not-allowed' : 'cursor-pointer'}`}
      >
        {label}
      </span>
    </div>
  );
}

export type StatusTone = 'ok' | 'warn' | 'err' | 'info' | 'muted';

export interface StatusPillProps {
  tone: StatusTone;
  label: string;
}

const TONE_STYLES: Record<StatusTone, { bg: string; fg: string; dot: string }> = {
  ok: { bg: 'bg-[var(--ok-soft)]', fg: 'text-[var(--ok)]', dot: 'bg-[var(--ok)]' },
  warn: { bg: 'bg-[var(--warn-soft)]', fg: 'text-[var(--warn)]', dot: 'bg-[var(--warn)]' },
  err: { bg: 'bg-[var(--err-soft)]', fg: 'text-[var(--err)]', dot: 'bg-[var(--err)]' },
  info: { bg: 'bg-[var(--info-soft)]', fg: 'text-[var(--info)]', dot: 'bg-[var(--info)]' },
  muted: { bg: 'bg-[var(--subtle)]', fg: 'text-[var(--fg-3)]', dot: 'bg-[var(--fg-3)]' },
};

export function StatusPill({ tone, label }: StatusPillProps) {
  const style = TONE_STYLES[tone];
  return (
    <span className={`inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-[var(--text-sm)] font-medium tabular-nums whitespace-nowrap ${style.bg} ${style.fg}`}>
      <span className={`w-1.5 h-1.5 rounded-full shrink-0 ${style.dot}`} />
      <span>{label}</span>
    </span>
  );
}

export interface PosterCardProps {
  title: TitleItem;
  onOpen: (t: TitleItem) => void;
  onContextMenu?: (e: React.MouseEvent, t: TitleItem) => void;
  tvMode?: boolean;
  focused?: boolean;
  focusId?: string;
}

export function PosterCard({ title, onOpen, onContextMenu, tvMode = false, focused = false, focusId }: PosterCardProps) {
  const metaText = `${title.year} · ${title.region} · ${title.quality}`;
  return (
    <button
      type="button"
      onClick={() => onOpen(title)}
      onContextMenu={onContextMenu ? (e) => onContextMenu(e, title) : undefined}
      data-tv-focused={tvMode ? focused : undefined}
      data-tv-focus-id={focusId}
      className={`group text-left w-full cursor-pointer select-none rounded-[14px] ${tvMode ? 'lg-tv-focusable p-1' : 'lg-lift lg-press'}`}
    >
      <div className="relative aspect-[2/3] w-full overflow-hidden rounded-[14px] bg-[var(--bg-card)] border border-[var(--hairline)]">
        <img src={title.poster} alt={title.title} loading="lazy" className="w-full h-full object-cover transition-transform duration-300 ease-[var(--spring)] group-hover:scale-[1.03]" />
      </div>
      <div className="mt-2.5 space-y-0.5 px-0.5">
        <div className="text-[var(--text-body)] font-semibold text-[var(--fg-1)] truncate leading-snug">{title.title}</div>
        <div className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums truncate leading-snug">{metaText || title.updateNote}</div>
      </div>
    </button>
  );
}

export interface WideContinueCardProps {
  title: TitleItem;
  progressPct: number;
  episodeLabel: string;
  onPlay: () => void;
  onDetail: () => void;
  onContextMenu?: (e: React.MouseEvent) => void;
  tvMode?: boolean;
  focused?: boolean;
  focusId?: string;
}

export function WideContinueCard({
  title,
  progressPct,
  episodeLabel,
  onPlay,
  onDetail,
  onContextMenu,
  tvMode = false,
  focused = false,
  focusId,
}: WideContinueCardProps) {
  const clampedPct = Math.max(0, Math.min(100, Math.round(progressPct)));
  return (
    <div
      role="button"
      tabIndex={0}
      onClick={onPlay}
      onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); onPlay(); } }}
      onContextMenu={onContextMenu}
      data-tv-focused={tvMode ? focused : undefined}
      data-tv-focus-id={focusId}
      className={`group text-left w-full cursor-pointer select-none rounded-[14px] ${tvMode ? 'lg-tv-focusable p-1' : 'lg-lift lg-press'}`}
    >
      <div className="relative aspect-video w-full overflow-hidden rounded-[14px] bg-[var(--bg-card)] border border-[var(--hairline)]">
        <img src={title.wide} alt={title.title} loading="lazy" className="w-full h-full object-cover transition-transform duration-300 ease-[var(--spring)] group-hover:scale-[1.03]" />
        <div className="absolute inset-x-0 bottom-0 h-[3px] bg-black/45">
          <div className="h-full bg-[var(--accent)] transition-[width] duration-300 ease-[var(--spring)]" style={{ width: `${clampedPct}%` }} />
        </div>
      </div>
      <div className="mt-2 px-0.5 space-y-0.5">
        <div className="flex items-center justify-between gap-2">
          <div className="text-[var(--text-body)] font-semibold text-[var(--fg-1)] truncate leading-snug">{title.title}</div>
          <button
            type="button"
            onClick={(e) => { e.stopPropagation(); onDetail(); }}
            className="shrink-0 text-[var(--text-sm)] text-[var(--fg-2)] hover:text-[var(--fg-1)] cursor-pointer transition-[color] duration-150"
          >
            详情
          </button>
        </div>
        <div className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums truncate leading-snug">{episodeLabel} · {clampedPct}%</div>
      </div>
    </div>
  );
}

export interface SkeletonMediaGridProps {
  count?: number;
  variant?: 'poster' | 'wide';
  columns?: string;
}

export function SkeletonMediaGrid({ count, variant = 'poster', columns }: SkeletonMediaGridProps) {
  const itemCount = count ?? (variant === 'wide' ? 6 : 12);
  const gridCols =
    columns ??
    (variant === 'wide'
      ? 'grid-cols-1 sm:grid-cols-2 lg:grid-cols-3'
      : 'grid-cols-2 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-6');

  return (
    <div className={`grid gap-4 ${gridCols}`}>
      {Array.from({ length: itemCount }, (_, idx) => (
        <div key={idx} className="space-y-2.5">
          <div className={`iris-skeleton w-full rounded-[14px] ${variant === 'wide' ? 'aspect-video' : 'aspect-[2/3]'}`} />
          <div className="space-y-1.5 px-0.5">
            <div className="iris-skeleton h-4 w-3/4 rounded-md" />
            <div className="iris-skeleton h-3.5 w-1/2 rounded-md" />
          </div>
        </div>
      ))}
    </div>
  );
}

export interface EmptyErrorStateProps {
  kind: 'empty' | 'error' | 'buffering' | 'pan-expired';
  title: string;
  description: string;
  actionLabel?: string;
  onAction?: () => void;
}

const EMPTY_STATE_BADGES = {
  error: { wrap: 'bg-[var(--err-soft)] text-[var(--err)]', Icon: AlertCircle, spin: false },
  buffering: { wrap: 'bg-[var(--info-soft)] text-[var(--info)]', Icon: Loader2, spin: true },
  'pan-expired': { wrap: 'bg-[var(--warn-soft)] text-[var(--warn)]', Icon: KeyRound, spin: false },
  empty: { wrap: 'bg-[var(--subtle)] text-[var(--fg-2)]', Icon: Film, spin: false },
} as const;

export function EmptyErrorState({ kind, title, description, actionLabel, onAction }: EmptyErrorStateProps) {
  const { wrap, Icon, spin } = EMPTY_STATE_BADGES[kind];
  return (
    <div className="lg-surface rounded-[var(--radius-win)] p-7 sm:p-8 max-w-md w-full mx-auto text-center flex flex-col items-center gap-3">
      <div className={`w-11 h-11 rounded-full flex items-center justify-center ${wrap}`}>
        <Icon className={`w-5 h-5 ${spin ? 'animate-spin' : ''}`} />
      </div>
      <div className="space-y-1.5">
        <h3 className="text-[var(--text-heading)] font-semibold text-[var(--fg-1)] leading-snug">{title}</h3>
        <p className="text-[var(--text-sm)] text-[var(--fg-2)] leading-relaxed">{description}</p>
      </div>
      {actionLabel && onAction && (
        <button
          type="button"
          onClick={onAction}
          className="mt-1 px-5 py-2 rounded-full bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white text-[var(--text-sm)] font-medium cursor-pointer lg-press transition-[background-color,transform] duration-150"
        >
          {actionLabel}
        </button>
      )}
    </div>
  );
}

export interface LiquidToastProps {
  message: string | null;
}

export function LiquidToast({ message }: LiquidToastProps) {
  return (
    <div className="fixed top-[58px] inset-x-0 z-[80] flex justify-center pointer-events-none px-4">
      <AnimatePresence>
        {message && (
          <motion.div
            key={message}
            initial={{ opacity: 0, y: -14, scale: 0.94 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, y: -10, scale: 0.96 }}
            transition={{ type: 'spring', stiffness: 460, damping: 32, mass: 0.8 }}
            className="lg-capsule px-4 py-2 text-[var(--text-sm)] font-medium text-[var(--fg-1)] max-w-md text-center pointer-events-auto"
          >
            {message}
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
}

export interface ContextMenuPopoverProps {
  menu: ContextMenuState;
  onClose: () => void;
  onPlay: (t: TitleItem) => void;
  onDetail: (t: TitleItem) => void;
  onFavorite: (t: TitleItem) => void;
  onSearchSame: (t: TitleItem) => void;
  isFavorite: boolean;
}

export function ContextMenuPopover({
  menu,
  onClose,
  onPlay,
  onDetail,
  onFavorite,
  onSearchSame,
  isFavorite,
}: ContextMenuPopoverProps) {
  const menuRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!menu) return;
    const onDown = (e: PointerEvent) => {
      if (menuRef.current && !menuRef.current.contains(e.target as Node)) onClose();
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('pointerdown', onDown);
    window.addEventListener('keydown', onKey);
    return () => {
      window.removeEventListener('pointerdown', onDown);
      window.removeEventListener('keydown', onKey);
    };
  }, [menu, onClose]);

  const left = menu && typeof window !== 'undefined' ? Math.max(12, Math.min(menu.x, window.innerWidth - 228)) : (menu?.x ?? 0);
  const top = menu && typeof window !== 'undefined' ? Math.max(54, Math.min(menu.y, window.innerHeight - 230)) : (menu?.y ?? 0);

  return (
    <AnimatePresence>
      {menu && (
        <motion.div
          ref={menuRef}
          role="menu"
          initial={{ opacity: 0, scale: 0.94, y: -4 }}
          animate={{ opacity: 1, scale: 1, y: 0 }}
          exit={{ opacity: 0, scale: 0.96, y: -2 }}
          transition={{ type: 'spring', stiffness: 500, damping: 34, mass: 0.75 }}
          style={{ left, top }}
          className="fixed z-[90] lg-popover rounded-[14px] p-1.5 min-w-[212px] select-none"
        >
          <div className="px-2.5 py-1.5 text-[var(--text-sm)] font-medium text-[var(--fg-3)] truncate border-b border-[var(--hairline)] mb-1">
            {menu.title.title}
          </div>
          {[
            { key: 'play', label: '立即播放', icon: <Play className="w-4 h-4 shrink-0" />, action: () => onPlay(menu.title) },
            { key: 'detail', label: '查看详情', icon: <Info className="w-4 h-4 shrink-0" />, action: () => onDetail(menu.title) },
            {
              key: 'fav',
              label: isFavorite ? '取消收藏' : '加入收藏',
              icon: <Heart className="w-4 h-4 shrink-0" fill={isFavorite ? 'currentColor' : 'none'} />,
              action: () => onFavorite(menu.title),
            },
            { key: 'search', label: '全网同片聚合搜索', icon: <Search className="w-4 h-4 shrink-0" />, action: () => onSearchSame(menu.title) },
          ].map((item) => (
            <button
              key={item.key}
              type="button"
              role="menuitem"
              onClick={() => {
                item.action();
                onClose();
              }}
              className="w-full flex items-center gap-2.5 px-2.5 py-1.5 rounded-[8px] text-[var(--text-sm)] text-[var(--fg-1)] hover:bg-[var(--accent)] hover:text-white cursor-pointer transition-[background-color,color] duration-100 text-left"
            >
              {item.icon}
              <span>{item.label}</span>
            </button>
          ))}
        </motion.div>
      )}
    </AnimatePresence>
  );
}
