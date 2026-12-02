import { useEffect, useMemo, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  Airplay,
  Bookmark,
  ChevronRight,
  HardDrive,
  Info,
  Moon,
  Play,
  Radio,
  Search,
  Server,
  Sun,
  Wifi,
} from 'lucide-react';
import {
  ART_URL,
  INITIAL_DEVICES,
  INITIAL_MOUNTS,
  LIVE_CHANNELS,
  LIVE_GROUPS,
  type LiveChannel,
  type SettingGroup,
} from '../../data/catalog';
import {
  extractCatalogFilterOptions,
  filterCatalogTitles,
  type CatalogFilterState,
  type SiteItem,
  type TitleItem,
} from '../../lib/tvboxLogic';
import type { ThemeMode } from '../StageBar';
import { CrossfadeBackdrop } from '../shared/CrossfadeStage';
import { LibraryFilterBar } from '../shared/LibraryFilterBar';
import { OpticalBrandBackdrop } from '../shared/OpticalBrandBackdrop';

type DesktopTab = 'home' | 'catalog' | 'live' | 'library' | 'records' | 'connect' | 'settings';

interface ContextMenuState {
  x: number;
  y: number;
  title: TitleItem;
}

interface DesktopAppProps {
  titles: TitleItem[];
  theme: ThemeMode;
  onToggleTheme: () => void;
  onSetTheme: (mode: ThemeMode) => void;
  activeRepoName: string;
  activeSite: SiteItem;
  favorites: Set<string>;
  settings: SettingGroup[];
  onToggleFavorite: (id: string) => void;
  onPlayTitle: (title: TitleItem, ep?: number) => void;
  onPlayChannel: (channel: LiveChannel) => void;
  onInspectTitle: (title: TitleItem) => void;
  onOpenRepoModal: () => void;
  onOpenSpotlight: () => void;
  onCycleSetting: (groupKey: string, itemId: string) => void;
  onToggleSetting: (groupKey: string, itemId: string) => void;
  onAmbientHueChange?: (hue: string) => void;
  onNotify: (msg: string) => void;
}

const NAV_ITEMS: Array<{ id: DesktopTab; label: string }> = [
  { id: 'home', label: '放映室' },
  { id: 'catalog', label: '片库' },
  { id: 'live', label: '直播' },
  { id: 'library', label: '片单' },
  { id: 'records', label: '记录' },
  { id: 'connect', label: '互联' },
  { id: 'settings', label: '设置' },
];

const CATEGORIES = ['全部', '剧集', '电影', '纪录片', '动漫', '音乐'] as const;

export function DesktopApp({
  titles,
  theme,
  onToggleTheme,
  onSetTheme,
  activeRepoName,
  activeSite,
  favorites,
  settings,
  onToggleFavorite,
  onPlayTitle,
  onPlayChannel,
  onInspectTitle,
  onOpenRepoModal,
  onOpenSpotlight,
  onCycleSetting,
  onToggleSetting,
  onAmbientHueChange,
  onNotify,
}: DesktopAppProps) {
  const [tab, setTab] = useState<DesktopTab>('home');
  const [focusedId, setFocusedId] = useState<string>(titles[0].id);
  const [catalogFilters, setCatalogFilters] = useState<CatalogFilterState>({
    category: '全部',
    region: '全部',
    year: '全部',
    hdr: '全部',
    sortBy: 'default',
  });
  const [liveGroup, setLiveGroup] = useState(0);
  const [activeChannelId, setActiveChannelId] = useState(LIVE_CHANNELS[1].id);
  const [ctxMenu, setCtxMenu] = useState<ContextMenuState | null>(null);

  const heroPool = useMemo(() => titles.slice(0, 4), [titles]);
  const hero = useMemo(
    () => titles.find((t) => t.id === focusedId) ?? titles[0],
    [titles, focusedId]
  );
  const continueList = useMemo(() => titles.filter((t) => t.pct && t.pct > 0), [titles]);
  const filterOptions = useMemo(
    () => extractCatalogFilterOptions(titles, catalogFilters.category),
    [titles, catalogFilters.category]
  );
  const catalogList = useMemo(
    () => filterCatalogTitles(titles, catalogFilters),
    [titles, catalogFilters]
  );
  const favList = useMemo(() => titles.filter((t) => favorites.has(t.id)), [titles, favorites]);
  const activeChannel =
    LIVE_CHANNELS.find((c) => c.id === activeChannelId) ?? LIVE_CHANNELS[0];
  const groupChannels = useMemo(
    () => LIVE_CHANNELS.filter((c) => c.g === liveGroup),
    [liveGroup]
  );

  const handleContextMenu = (e: React.MouseEvent, title: TitleItem) => {
    e.preventDefault();
    const container = e.currentTarget.closest('[data-desktop-root]') as HTMLElement | null;
    if (!container) return;
    const rect = container.getBoundingClientRect();
    const scaleX = rect.width / 1440;
    const scaleY = rect.height / 900;
    const x = Math.min(1220, Math.max(16, (e.clientX - rect.left) / (scaleX || 1)));
    const y = Math.min(680, Math.max(16, (e.clientY - rect.top) / (scaleY || 1)));
    setCtxMenu({ x, y, title });
  };

  const isHome = tab === 'home';
  const stageHue = tab === 'live' ? activeChannel.ambientHue : hero.ambientHue;

  useEffect(() => {
    onAmbientHueChange?.(stageHue);
  }, [stageHue, onAmbientHueChange]);

  const iconUrl = isHome
    ? ART_URL.icon_dark
    : theme === 'dark'
      ? ART_URL.icon_dark
      : ART_URL.icon_light;

  return (
    <div
      data-desktop-root
      onClick={() => ctxMenu && setCtxMenu(null)}
      className="relative flex h-full w-full flex-col overflow-hidden bg-[var(--app-bg)] text-[var(--ink-1)] transition-colors duration-300"
    >
      {/* Subtle Signature Irisoptic Crystal Prism Ring Backdrop */}
      <OpticalBrandBackdrop variant={isHome ? 'hero' : 'workspace'} />

      {/* TRANSPARENT FLOATING macOS TITLE & NAVIGATION BAR (56px) */}
      <header
        className={`z-30 flex h-14 shrink-0 items-center justify-between gap-6 px-6 ${
          isHome
            ? 'absolute inset-x-0 top-0 text-white'
            : 'relative border-b border-[var(--hairline)] bg-[var(--app-bg)]/92 text-[var(--ink-1)] backdrop-blur-2xl'
        }`}
      >
        {/* Zone 1: Authentic macOS Traffic Lights + Real Irisoptic Crystal Icon */}
        <div className="flex shrink-0 items-center gap-4">
          <div
            className="group/lights flex items-center gap-2"
            role="group"
            aria-label="macOS 窗口操作按钮"
          >
            <button
              type="button"
              onClick={() => onNotify('窗口关闭按钮 · 原型预览中保持开启')}
              aria-label="关闭窗口"
              className="flex h-3 w-3 items-center justify-center rounded-full bg-[#FF5F57] text-[8px] font-bold text-[#4d0000]/0 shadow-[inset_0_0_0_0.5px_rgba(0,0,0,0.18)] transition-colors group-hover/lights:text-[#4d0000]/80"
            >
              ×
            </button>
            <button
              type="button"
              onClick={() => onNotify('已最小化至 macOS 程序坞（演示反馈）')}
              aria-label="最小化窗口"
              className="flex h-3 w-3 items-center justify-center rounded-full bg-[#FEBC2E] text-[9px] font-bold text-[#613b00]/0 shadow-[inset_0_0_0_0.5px_rgba(0,0,0,0.16)] transition-colors group-hover/lights:text-[#613b00]/85"
            >
              −
            </button>
            <button
              type="button"
              onClick={() => onNotify('已切换 macOS 沉浸全屏视窗')}
              aria-label="全屏缩放窗口"
              className="flex h-3 w-3 items-center justify-center rounded-full bg-[#28C840] text-[8px] font-bold text-[#004a0b]/0 shadow-[inset_0_0_0_0.5px_rgba(0,0,0,0.16)] transition-colors group-hover/lights:text-[#004a0b]/85"
            >
              +
            </button>
          </div>

          <button
            type="button"
            onClick={() => setTab('home')}
            className="flex shrink-0 items-center gap-2 transition-opacity hover:opacity-85"
          >
            <img
              src={iconUrl}
              alt="Irisoptic"
              referrerPolicy="no-referrer"
              className="h-7 w-7 shrink-0 rounded-[7px] object-contain shadow-sm"
            />
            <span className="font-brand whitespace-nowrap text-[17px] leading-none">
              Irisoptic
            </span>
          </button>
        </div>

        {/* Zone 2: Clean Centered 7-Tab Navigation with Spring Prism Underline */}
        <nav aria-label="macOS 桌面主导航" className="flex h-full items-center gap-6">
          {NAV_ITEMS.map((item) => {
            const active = tab === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setTab(item.id)}
                className={`relative flex h-full shrink-0 items-center whitespace-nowrap px-0.5 text-[13.5px] font-medium transition-colors duration-150 ${
                  isHome
                    ? active
                      ? 'font-semibold text-white'
                      : 'text-white/70 hover:text-white'
                    : active
                      ? 'font-semibold text-[var(--ink-1)]'
                      : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
                }`}
              >
                <span>{item.label}</span>
                {active && (
                  <motion.span
                    layoutId="dk-nav-prism"
                    transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                    className="prism-underline absolute right-0 bottom-0 left-0 h-[2.5px]"
                  />
                )}
              </button>
            );
          })}
        </nav>

        {/* Zone 3: Theme Toggle + Integrated Translucent Spotlight Search & Active Site Switcher */}
        <div className="flex shrink-0 items-center gap-2.5">
          <button
            type="button"
            onClick={onToggleTheme}
            aria-label={theme === 'dark' ? '切换为浅色主题' : '切换为深色主题'}
            title={theme === 'dark' ? '切换为浅色主题' : '切换为深色主题'}
            className={`flex h-9 w-9 shrink-0 items-center justify-center rounded-full ${
              isHome
                ? 'border border-white/20 bg-black/32 text-white/85 backdrop-blur-xl hover:bg-white/18 hover:text-white'
                : 'border border-[var(--hairline-strong)] bg-[var(--surface-elevated)]/95 text-[var(--ink-2)] hover:bg-[var(--soft-fill)] hover:text-[var(--ink-1)]'
            }`}
          >
            <motion.span
              key={theme}
              initial={{ rotate: -24, scale: 0.8, opacity: 0.6 }}
              animate={{ rotate: 0, scale: 1, opacity: 1 }}
              transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
              className="flex items-center justify-center"
            >
              {theme === 'dark' ? (
                <Sun className="h-4 w-4" />
              ) : (
                <Moon className="h-4 w-4" />
              )}
            </motion.span>
          </button>

          <div
            className={`flex h-9 shrink-0 items-center rounded-full p-1 ${
              isHome
                ? 'border border-white/20 bg-black/32 backdrop-blur-xl'
                : 'border border-[var(--hairline-strong)] bg-[var(--surface-elevated)]/95'
            }`}
          >
            <button
              type="button"
              onClick={onOpenSpotlight}
              className={`flex h-7 w-[176px] items-center justify-between gap-2 rounded-full px-2.5 text-[12px] transition-colors ${
                isHome
                  ? 'text-white/78 hover:text-white'
                  : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
              }`}
            >
              <span className="flex min-w-0 items-center gap-1.5">
                <Search className="h-3.5 w-3.5 shrink-0" />
                <span className="truncate">搜索剧集、电影…</span>
              </span>
              <kbd
                className={`shrink-0 rounded px-1 py-0.5 text-[10px] leading-none ${
                  isHome ? 'metal-kbd-cinema' : 'metal-kbd'
                }`}
              >
                ⌘K
              </kbd>
            </button>

            <button
              type="button"
              onClick={onOpenRepoModal}
              aria-label="切换多仓与站源"
              className={`flex h-7 shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full px-3 text-[12px] font-semibold transition-all ${
                isHome
                  ? 'bg-white/16 text-white hover:bg-white/26'
                  : 'bg-[var(--thumb-bg)] text-[var(--thumb-ink)] hover:opacity-90'
              }`}
            >
              <span className="h-1.5 w-1.5 shrink-0 rounded-full bg-[var(--ok)]" />
              <span>{activeSite.name}</span>
            </button>
          </div>
        </div>
      </header>

      {/* MAIN SCROLLABLE VIEWPORT */}
      <main className="thin-scrollbar relative z-20 flex-1 overflow-y-auto">
        {/* 1. HOME — EDGE-TO-EDGE FULL-BLEED CINEMA HERO + DECLUTTERED SHELVES */}
        {tab === 'home' && (
          <motion.div
            key="dk-home"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            transition={{ duration: 0.22 }}
            className="pb-12"
          >
            {/* Full-Bleed Edge-to-Edge Cinema Hero (Bleeds cleanly under 56px macOS Bar) */}
            <section className="relative h-[472px] w-full overflow-hidden">
              <CrossfadeBackdrop
                src={ART_URL[hero.bd]}
                alt={hero.t}
                ambientHue={hero.ambientHue}
              />
              {/* Seamless Full-Bleed Dissolve Veil into App Canvas */}
              <div
                aria-hidden="true"
                className="pointer-events-none absolute inset-0 z-10"
                style={{ background: 'var(--veil-hero-desktop)' }}
              />

              {/* Hero Foreground Grid */}
              <div className="relative z-20 flex h-full items-end justify-between gap-8 px-10 pt-20 pb-10">
                {/* Lower-Left: Title, Metadata, Primary Prism CTA & Subtle Switcher */}
                <div className="max-w-[600px] text-white">
                  <motion.div
                    key={hero.id}
                    initial={{ opacity: 0.3, y: 10 }}
                    animate={{ opacity: 1, y: 0 }}
                    transition={{ duration: 0.28, ease: [0.16, 1, 0.3, 1] }}
                  >
                    <h1 className="font-cinema-title text-[46px] leading-[1.06] font-bold tracking-[-0.03em] text-white drop-shadow-[0_4px_20px_rgba(0,0,0,0.45)]">
                      {hero.t}
                    </h1>
                    <div className="mt-2.5 flex flex-wrap items-center gap-2 text-[13.5px] font-medium text-white/86">
                      <span className="font-editorial-num text-[15px] text-white">
                        {hero.score}分
                      </span>
                      <span className="text-white/40">·</span>
                      <span className="font-tech">{hero.q} {hero.hdr}</span>
                      <span className="text-white/40">·</span>
                      <span>{hero.eps > 1 ? `共${hero.eps}集` : `${hero.year} 电影`}</span>
                      <span className="text-white/40">·</span>
                      <span>{hero.genre}</span>
                    </div>
                    <p className="mt-2.5 line-clamp-2 max-w-[500px] text-[13.5px] leading-relaxed text-white/78">
                      {hero.desc}
                    </p>
                  </motion.div>

                  <div className="mt-5 flex items-center gap-2.5">
                    <button
                      type="button"
                      onClick={() => onPlayTitle(hero, hero.ep ?? 1)}
                      className="btn-primary-cinema flex h-10 shrink-0 items-center gap-2 whitespace-nowrap rounded-full px-6 text-[13.5px] font-semibold"
                    >
                      <Play className="h-3.5 w-3.5 shrink-0 fill-current" />
                      <span>{hero.ep ? `继续播放 第${hero.ep}集` : '立即播放'}</span>
                    </button>

                    <button
                      type="button"
                      onClick={() => onInspectTitle(hero)}
                      className="btn-cinema-frosted flex h-10 shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full px-5 text-[13px] font-medium"
                    >
                      <Info className="h-3.5 w-3.5 shrink-0 text-[var(--cinema-accent)]" />
                      <span>多站比源</span>
                    </button>

                    <button
                      type="button"
                      onClick={() => onToggleFavorite(hero.id)}
                      aria-label={favorites.has(hero.id) ? '移出片单' : '加入片单'}
                      className="btn-cinema-frosted flex h-10 w-10 shrink-0 items-center justify-center rounded-full"
                    >
                      <Bookmark
                        className={`h-4 w-4 ${
                          favorites.has(hero.id)
                            ? 'fill-[var(--cinema-accent)] text-[var(--cinema-accent)]'
                            : ''
                        }`}
                      />
                    </button>

                    {/* Minimal Hero Switcher Dots */}
                    <div className="ml-3 flex items-center gap-1.5">
                      {heroPool.map((item) => {
                        const active = item.id === hero.id;
                        return (
                          <button
                            key={item.id}
                            type="button"
                            onMouseEnter={() => setFocusedId(item.id)}
                            onClick={() => setFocusedId(item.id)}
                            aria-label={`切换封面 ${item.t}`}
                            className={`h-1.5 rounded-full transition-all duration-300 ${
                              active
                                ? 'prism-underline w-7'
                                : 'w-2 bg-black/28 hover:bg-black/55 dark:bg-white/40 dark:hover:bg-white/75'
                            }`}
                          />
                        );
                      })}
                    </div>
                  </div>
                </div>

                {/* Lower-Right: Single Decluttered Frosted Glass "继续观看" Panel (Zero Nested Boxes) */}
                <aside
                  aria-label="继续观看快速接续"
                  className={`w-[324px] shrink-0 rounded-[18px] p-4 transition-colors ${
                    theme === 'dark'
                      ? 'surface-cinema-glass text-white'
                      : 'surface-glass text-[var(--ink-1)]'
                  }`}
                >
                  <div className="mb-2.5 flex items-center justify-between px-1">
                    <h2 className="text-[14px] font-bold tracking-[-0.01em]">继续观看</h2>
                    <button
                      type="button"
                      onClick={() => setTab('records')}
                      className={`text-[11.5px] font-medium transition-colors ${
                        theme === 'dark'
                          ? 'text-white/60 hover:text-white'
                          : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
                      }`}
                    >
                      全部记录
                    </button>
                  </div>

                  <div
                    className={`divide-y ${
                      theme === 'dark' ? 'divide-white/10' : 'divide-[var(--hairline)]'
                    }`}
                  >
                    {continueList.slice(0, 3).map((item) => {
                      const pct = Math.round((item.pct ?? 0.4) * 100);
                      return (
                        <button
                          key={item.id}
                          type="button"
                          onMouseEnter={() => setFocusedId(item.id)}
                          onClick={() => onPlayTitle(item, item.ep ?? 1)}
                          onContextMenu={(e) => handleContextMenu(e, item)}
                          className={`group flex w-full items-center gap-3 py-2.5 text-left transition-colors first:pt-1 last:pb-1 ${
                            theme === 'dark'
                              ? 'hover:bg-white/[0.06]'
                              : 'hover:bg-black/[0.03]'
                          } rounded-[10px] px-1.5`}
                        >
                          <div className="relative h-11 w-[74px] shrink-0 overflow-hidden rounded-[8px] bg-black/20">
                            <img
                              src={ART_URL[item.w]}
                              alt={item.t}
                              referrerPolicy="no-referrer"
                              className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                            />
                          </div>
                          <div className="min-w-0 flex-1">
                            <div className="flex items-baseline justify-between gap-2">
                              <span className="truncate text-[13px] font-semibold">
                                {item.t}
                              </span>
                              <span
                                className={`font-tech shrink-0 text-[11px] ${
                                  theme === 'dark' ? 'text-white/60' : 'text-[var(--ink-3)]'
                                }`}
                              >
                                第{item.ep ?? 1}集
                              </span>
                            </div>
                            <div
                              className={`mt-2 h-[3px] w-full overflow-hidden rounded-full ${
                                theme === 'dark' ? 'bg-white/16' : 'bg-black/10'
                              }`}
                            >
                              <div
                                className="prism-progress h-full"
                                style={{ width: `${pct}%` }}
                              />
                            </div>
                          </div>
                        </button>
                      );
                    })}
                  </div>
                </aside>
              </div>
            </section>

            {/* Below Seamless Full-Bleed Fade: Spacious 6-Column Poster Shelves */}
            <div className="relative z-20 space-y-9 px-10 pt-2">
              <section>
                <div className="mb-4 flex items-baseline justify-between">
                  <h2 className="text-[18px] font-bold tracking-[-0.02em] text-[var(--ink-1)]">
                    热门精选
                  </h2>
                  <span className="text-[12px] text-[var(--ink-3)]">
                    右键任意海报可快速投屏或加入片单 · {activeRepoName}
                  </span>
                </div>
                <div className="grid grid-cols-6 gap-5">
                  {titles.slice(0, 6).map((item) => (
                    <motion.button
                      key={item.id}
                      type="button"
                      whileHover={{ y: -5 }}
                      whileTap={{ scale: 0.98 }}
                      transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
                      onMouseEnter={() => setFocusedId(item.id)}
                      onClick={() => onInspectTitle(item)}
                      onContextMenu={(e) => handleContextMenu(e, item)}
                      className="group text-left"
                    >
                      <div className="relative aspect-[2/3] overflow-hidden rounded-[12px] bg-[var(--surface-subtle)] shadow-[0_10px_28px_-10px_rgba(15,23,42,0.22)] ring-1 ring-[var(--hairline)] transition-shadow duration-200 group-hover:shadow-[0_18px_36px_-10px_rgba(79,94,240,0.28)] group-hover:ring-[var(--accent)]/50">
                        <img
                          src={ART_URL[item.po]}
                          alt={item.t}
                          referrerPolicy="no-referrer"
                          className="h-full w-full object-cover transition-transform duration-500 group-hover:scale-104"
                        />
                        <div className="pointer-events-none absolute inset-x-0 bottom-0 h-16 bg-gradient-to-t from-black/75 to-transparent" />
                        <span className="font-tech absolute top-2 right-2 rounded-[6px] bg-black/58 px-1.5 py-0.5 text-[10px] font-semibold text-white backdrop-blur-md">
                          {item.q}
                        </span>
                        <span className="font-tech absolute right-2.5 bottom-2 text-[11px] font-semibold text-white/95">
                          {item.score}分
                        </span>
                      </div>
                      <div className="mt-2.5 truncate text-[13.5px] font-semibold text-[var(--ink-1)] transition-colors group-hover:text-[var(--accent)]">
                        {item.t}
                      </div>
                      <div className="font-tech mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">
                        {item.year} · {item.genre}
                      </div>
                    </motion.button>
                  ))}
                </div>
              </section>

              <section>
                <div className="mb-4 flex items-baseline justify-between">
                  <h2 className="text-[18px] font-bold tracking-[-0.02em] text-[var(--ink-1)]">
                    近期上新 · 高码原盘
                  </h2>
                  <button
                    type="button"
                    onClick={() => setTab('catalog')}
                    className="text-[12.5px] font-semibold text-[var(--accent)] hover:underline"
                  >
                    浏览完整片库
                  </button>
                </div>
                <div className="grid grid-cols-6 gap-5">
                  {titles.slice(6, 12).map((item) => (
                    <motion.button
                      key={item.id}
                      type="button"
                      whileHover={{ y: -5 }}
                      whileTap={{ scale: 0.98 }}
                      transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
                      onMouseEnter={() => setFocusedId(item.id)}
                      onClick={() => onInspectTitle(item)}
                      onContextMenu={(e) => handleContextMenu(e, item)}
                      className="group text-left"
                    >
                      <div className="relative aspect-[2/3] overflow-hidden rounded-[12px] bg-[var(--surface-subtle)] shadow-[0_10px_28px_-10px_rgba(15,23,42,0.22)] ring-1 ring-[var(--hairline)] transition-shadow duration-200 group-hover:shadow-[0_18px_36px_-10px_rgba(79,94,240,0.28)] group-hover:ring-[var(--accent)]/50">
                        <img
                          src={ART_URL[item.po]}
                          alt={item.t}
                          referrerPolicy="no-referrer"
                          className="h-full w-full object-cover transition-transform duration-500 group-hover:scale-104"
                        />
                        <div className="pointer-events-none absolute inset-x-0 bottom-0 h-16 bg-gradient-to-t from-black/75 to-transparent" />
                        <span className="font-tech absolute top-2 right-2 rounded-[6px] bg-black/55 px-1.5 py-0.5 text-[10px] font-semibold text-white backdrop-blur-md">
                          {item.hdr}
                        </span>
                        <span className="font-tech absolute right-2.5 bottom-2 text-[11px] font-semibold text-white/95">
                          {item.score}分
                        </span>
                      </div>
                      <div className="mt-2.5 truncate text-[13.5px] font-semibold text-[var(--ink-1)] transition-colors group-hover:text-[var(--accent)]">
                        {item.t}
                      </div>
                      <div className="font-tech mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">
                        {item.site} · {item.year}
                      </div>
                    </motion.button>
                  ))}
                </div>
              </section>
            </div>
          </motion.div>
        )}

        {/* 2. CATALOG */}
        {tab === 'catalog' && (
          <motion.div
            key="dk-catalog"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.2 }}
            className="px-10 py-7 pb-14"
          >
            <div className="mb-6">
              <LibraryFilterBar
                platform="desktop"
                categories={[...CATEGORIES]}
                options={filterOptions}
                filters={catalogFilters}
                totalCount={catalogList.length}
                layoutPrefix="dk"
                onChange={setCatalogFilters}
              />
            </div>

            {catalogList.length === 0 ? (
              <div className="flex flex-col items-center justify-center py-24 text-center">
                <p className="text-[15px] font-medium text-[var(--ink-2)]">
                  当前筛选条件下暂无匹配片源
                </p>
                <button
                  type="button"
                  onClick={() =>
                    setCatalogFilters({
                      category: catalogFilters.category,
                      region: '全部',
                      year: '全部',
                      hdr: '全部',
                      sortBy: 'default',
                    })
                  }
                  className="btn-primary-ui mt-4 rounded-full px-5 py-2 text-[13px] font-semibold"
                >
                  重置筛选
                </button>
              </div>
            ) : (
              <div className="grid grid-cols-6 gap-5">
                {catalogList.map((item) => (
                  <motion.button
                    key={item.id}
                    type="button"
                    whileHover={{ y: -4 }}
                    whileTap={{ scale: 0.98 }}
                    onMouseEnter={() => setFocusedId(item.id)}
                    onClick={() => onInspectTitle(item)}
                    onContextMenu={(e) => handleContextMenu(e, item)}
                    className="group text-left"
                  >
                    <div className="relative aspect-[2/3] overflow-hidden rounded-[12px] bg-[var(--surface-subtle)] shadow-sm ring-1 ring-[var(--hairline)] transition-all duration-200 group-hover:ring-[var(--accent)]/60">
                      <img
                        src={ART_URL[item.po]}
                        alt={item.t}
                        referrerPolicy="no-referrer"
                        className="h-full w-full object-cover transition-transform duration-500 group-hover:scale-104"
                      />
                      <span className="font-tech absolute top-2 right-2 rounded-[6px] bg-black/55 px-1.5 py-0.5 text-[10px] font-semibold text-white backdrop-blur-md">
                        {item.q === '2160P' ? '4K' : 'HD'}
                      </span>
                    </div>
                    <div className="mt-2 truncate text-[13.5px] font-semibold group-hover:text-[var(--accent)]">
                      {item.t}
                    </div>
                    <div className="font-tech mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">
                      {item.score}分 · {item.year} · {item.region}
                    </div>
                  </motion.button>
                ))}
              </div>
            )}
          </motion.div>
        )}

        {/* 3. LIVE TV */}
        {tab === 'live' && (
          <motion.div
            key="dk-live"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.2 }}
            className="grid grid-cols-12 gap-8 px-10 py-7 pb-14"
          >
            <div className="col-span-7">
              <div className="relative aspect-[16/9] overflow-hidden rounded-[18px] bg-[#090a0e] text-white shadow-xl ring-1 ring-[var(--hairline)]">
                <img
                  src={ART_URL[activeChannel.bd]}
                  alt={activeChannel.name}
                  referrerPolicy="no-referrer"
                  className="h-full w-full object-cover"
                />
                <div className="absolute inset-0 bg-gradient-to-t from-black/90 via-black/18 to-transparent" />
                <div className="absolute right-6 bottom-6 left-6 flex items-end justify-between gap-4">
                  <div className="min-w-0 flex-1">
                    <div className="font-tech mb-1 flex items-center gap-1.5 text-[12px] text-[var(--cinema-accent)]">
                      <Radio className="h-3.5 w-3.5" />
                      <span>
                        CH {activeChannel.no} · {activeChannel.q}
                      </span>
                    </div>
                    <h2 className="truncate text-[28px] font-bold tracking-[-0.02em]">
                      {activeChannel.name}
                    </h2>
                    <p className="mt-1 truncate text-[13.5px] text-white/85">
                      正在播出：{activeChannel.now} · 下档：{activeChannel.next}
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={() => onPlayChannel(activeChannel)}
                    className="btn-primary-cinema flex h-10 shrink-0 items-center gap-2 whitespace-nowrap rounded-full px-5 text-[13.5px] font-semibold"
                  >
                    <Play className="h-3.5 w-3.5 shrink-0 fill-current" />
                    <span>沉浸播放</span>
                  </button>
                </div>
              </div>
            </div>

            <div className="surface-glass col-span-5 flex flex-col overflow-hidden rounded-[18px] p-5">
              <div className="mb-3 flex items-center gap-6 border-b border-[var(--hairline)]">
                {LIVE_GROUPS.map((g, idx) => (
                  <button
                    key={g}
                    type="button"
                    onClick={() => setLiveGroup(idx)}
                    className={`relative shrink-0 whitespace-nowrap pb-2.5 text-[13.5px] font-semibold transition-colors duration-150 ${
                      liveGroup === idx
                        ? 'text-[var(--ink-1)]'
                        : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
                    }`}
                  >
                    <span>{g}</span>
                    {liveGroup === idx && (
                      <motion.span
                        layoutId="dk-live-group-line"
                        transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                        className="prism-underline absolute right-0 bottom-0 left-0 h-[2.5px]"
                      />
                    )}
                  </button>
                ))}
              </div>
              <div className="divide-y divide-[var(--hairline)]">
                {groupChannels.map((ch) => {
                  const active = ch.id === activeChannel.id;
                  return (
                    <button
                      key={ch.id}
                      type="button"
                      onClick={() => setActiveChannelId(ch.id)}
                      onDoubleClick={() => onPlayChannel(ch)}
                      className={`flex w-full items-center justify-between gap-3 rounded-[10px] px-2.5 py-3 text-left transition-colors ${
                        active ? 'bg-[var(--active-fill)]' : 'hover:bg-[var(--soft-fill)]'
                      }`}
                    >
                      <div className="min-w-0 flex-1">
                        <div className="flex items-center gap-2 text-[14px] font-bold">
                          <span className="font-tech shrink-0 text-[12px] text-[var(--ink-3)]">
                            {ch.no}
                          </span>
                          <span className="truncate">{ch.name}</span>
                          {active && (
                            <span className="prism-underline h-1.5 w-1.5 shrink-0 rounded-full" />
                          )}
                        </div>
                        <div className="mt-0.5 truncate text-[12px] text-[var(--ink-3)]">
                          {ch.now}
                        </div>
                      </div>
                      <span className="font-tech shrink-0 whitespace-nowrap text-[11.5px] text-[var(--ink-3)]">
                        {ch.q}
                      </span>
                    </button>
                  );
                })}
              </div>
            </div>
          </motion.div>
        )}

        {/* 4. LIBRARY (FAVORITES + NAS/CLOUD MOUNTS) */}
        {tab === 'library' && (
          <motion.div
            key="dk-library"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.2 }}
            className="grid grid-cols-12 gap-10 px-10 py-7 pb-14"
          >
            <div className="col-span-7">
              <h2 className="mb-4 text-[19px] font-bold">
                我的追剧片单 · <span className="font-tech text-[var(--ink-3)]">{favList.length}</span>
              </h2>
              {favList.length === 0 ? (
                <p className="py-12 text-[14px] text-[var(--ink-3)]">
                  暂无收藏剧集，可在放映室或影片详情中点击书签加入。
                </p>
              ) : (
                <div className="grid grid-cols-4 gap-5">
                  {favList.map((item) => (
                    <motion.button
                      key={item.id}
                      type="button"
                      whileHover={{ y: -4 }}
                      onMouseEnter={() => setFocusedId(item.id)}
                      onClick={() => onInspectTitle(item)}
                      className="group text-left"
                    >
                      <div className="aspect-[2/3] overflow-hidden rounded-[12px] bg-[var(--surface-subtle)] ring-1 ring-[var(--hairline)] transition-all group-hover:ring-[var(--accent)]">
                        <img
                          src={ART_URL[item.po]}
                          alt={item.t}
                          referrerPolicy="no-referrer"
                          className="h-full w-full object-cover"
                        />
                      </div>
                      <div className="mt-2 truncate text-[13.5px] font-semibold group-hover:text-[var(--accent)]">
                        {item.t}
                      </div>
                    </motion.button>
                  ))}
                </div>
              )}
            </div>

            <div className="col-span-5">
              <div className="surface-glass rounded-[18px] p-5">
                <h2 className="mb-3 flex items-center gap-2 text-[17px] font-bold">
                  <HardDrive className="h-4 w-4 text-[var(--accent)]" />
                  <span>NAS 与网盘挂载</span>
                </h2>
                <div className="divide-y divide-[var(--hairline)]">
                  {INITIAL_MOUNTS.map((m) => (
                    <button
                      key={m.id}
                      type="button"
                      onClick={() =>
                        onNotify(m.ok ? `已刷新 ${m.name} 索引` : `请扫码续签 ${m.name}`)
                      }
                      className="flex w-full items-center justify-between gap-4 py-3.5 text-left transition-colors hover:opacity-80"
                    >
                      <div className="min-w-0 flex-1">
                        <div className="truncate text-[14px] font-semibold">{m.name}</div>
                        <div className="font-tech truncate text-[11.5px] text-[var(--ink-3)]">
                          {m.path} · {m.count}
                        </div>
                      </div>
                      <span
                        className={`shrink-0 whitespace-nowrap text-[12px] font-semibold ${
                          m.ok ? 'text-[var(--ok)]' : 'text-[var(--warn)]'
                        }`}
                      >
                        {m.st}
                      </span>
                    </button>
                  ))}
                </div>
              </div>
            </div>
          </motion.div>
        )}

        {/* 5. RECORDS */}
        {tab === 'records' && (
          <motion.div
            key="dk-records"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.2 }}
            className="max-w-4xl px-10 py-7 pb-14"
          >
            <h2 className="mb-4 text-[20px] font-bold">观看记录</h2>
            <div className="surface-glass divide-y divide-[var(--hairline)] rounded-[18px] px-5 py-2">
              {continueList.map((item) => (
                <button
                  key={item.id}
                  type="button"
                  onMouseEnter={() => setFocusedId(item.id)}
                  onClick={() => onPlayTitle(item, item.ep ?? 1)}
                  className="group flex w-full items-center justify-between gap-4 py-4 text-left transition-colors"
                >
                  <div className="flex min-w-0 flex-1 items-center gap-4">
                    <div className="relative h-15 w-26 shrink-0 overflow-hidden rounded-[10px] ring-1 ring-[var(--hairline)]">
                      <img
                        src={ART_URL[item.w]}
                        alt={item.t}
                        referrerPolicy="no-referrer"
                        className="h-full w-full object-cover"
                      />
                    </div>
                    <div className="min-w-0 flex-1">
                      <div className="truncate text-[15px] font-bold group-hover:text-[var(--accent)]">
                        {item.t}
                      </div>
                      <div className="font-tech mt-0.5 truncate text-[12px] text-[var(--ink-3)]">
                        第 {item.ep} 集 · {item.left} · {item.site}
                      </div>
                      <div className="mt-2 h-[3px] w-48 overflow-hidden rounded-full bg-[var(--hairline)]">
                        <div
                          className="prism-progress h-full"
                          style={{ width: `${Math.round((item.pct ?? 0.4) * 100)}%` }}
                        />
                      </div>
                    </div>
                  </div>
                  <span className="btn-ui-subtle shrink-0 whitespace-nowrap rounded-full px-4 py-1.5 text-[12.5px] font-semibold group-hover:border-[var(--accent)] group-hover:text-[var(--accent)]">
                    继续播放
                  </span>
                </button>
              ))}
            </div>
          </motion.div>
        )}

        {/* 6. CONNECT */}
        {tab === 'connect' && (
          <motion.div
            key="dk-connect"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.2 }}
            className="max-w-3xl px-10 py-7 pb-14"
          >
            <h2 className="mb-4 text-[20px] font-bold">局域网互联设备</h2>
            <div className="surface-glass divide-y divide-[var(--hairline)] rounded-[18px] px-5 py-2">
              {INITIAL_DEVICES.map((dev) => (
                <div key={dev.id} className="flex items-center justify-between gap-4 py-4">
                  <div className="flex min-w-0 flex-1 items-center gap-3.5">
                    <Wifi className="h-4 w-4 shrink-0 text-[var(--ok)]" />
                    <div className="min-w-0 flex-1">
                      <div className="truncate text-[15px] font-semibold">{dev.name}</div>
                      <div className="truncate text-[12.5px] text-[var(--ink-3)]">{dev.st}</div>
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => onNotify(`已向 ${dev.name} 推送当前订阅与进度`)}
                    className="btn-ui-subtle shrink-0 whitespace-nowrap rounded-full px-4 py-1.5 text-[12.5px] font-medium"
                  >
                    推送配置
                  </button>
                </div>
              ))}
            </div>
          </motion.div>
        )}

        {/* 7. SETTINGS */}
        {tab === 'settings' && (
          <motion.div
            key="dk-settings"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.2 }}
            className="max-w-3xl space-y-6 px-10 py-7 pb-14"
          >
            <div className="flex items-center justify-between gap-4">
              <h2 className="text-[20px] font-bold">偏好设置</h2>
              <button
                type="button"
                onClick={onOpenRepoModal}
                className="btn-ui-subtle flex shrink-0 items-center gap-2 whitespace-nowrap rounded-full px-4 py-1.5 text-[12.5px] font-semibold text-[var(--accent)]"
              >
                <Server className="h-3.5 w-3.5 shrink-0" />
                <span>管理多仓与站源</span>
              </button>
            </div>

            {/* Appearance Theme Switcher */}
            <div className="surface-glass flex items-center justify-between gap-4 rounded-[18px] px-5 py-4">
              <div className="min-w-0">
                <h3 className="text-[14px] font-bold text-[var(--ink-1)]">外观主题</h3>
                <p className="mt-0.5 text-[12px] text-[var(--ink-3)]">
                  在深色光学影院与浅色陶瓷工作台之间即时切换
                </p>
              </div>
              <div
                role="radiogroup"
                aria-label="桌面端外观主题"
                className="flex shrink-0 items-center gap-1 rounded-full bg-[var(--surface-well)] p-1 ring-1 ring-[var(--hairline)]"
              >
                {(
                  [
                    { id: 'dark', label: '深色影院', Icon: Moon },
                    { id: 'light', label: '浅色陶瓷', Icon: Sun },
                  ] as const
                ).map(({ id, label, Icon }) => {
                  const active = theme === id;
                  return (
                    <button
                      key={id}
                      type="button"
                      role="radio"
                      aria-checked={active}
                      onClick={() => onSetTheme(id)}
                      className={`relative flex items-center gap-1.5 whitespace-nowrap rounded-full px-3.5 py-1.5 text-[12.5px] font-semibold transition-colors ${
                        active
                          ? 'text-[var(--thumb-ink)]'
                          : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
                      }`}
                    >
                      {active && (
                        <motion.span
                          layoutId="dk-theme-seg"
                          transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                          className="metal-thumb absolute inset-0 rounded-full"
                        />
                      )}
                      <Icon className="relative z-10 h-3.5 w-3.5 shrink-0" />
                      <span className="relative z-10">{label}</span>
                    </button>
                  );
                })}
              </div>
            </div>

            {settings.map((group) => (
              <div key={group.k} className="surface-glass rounded-[18px] px-5 py-4">
                <h3 className="mb-2 text-[13.5px] font-bold text-[var(--ink-2)]">{group.name}</h3>
                <div className="divide-y divide-[var(--hairline)]">
                  {group.items.map((item) => (
                    <div key={item.id} className="flex items-center justify-between gap-4 py-3.5">
                      <span className="min-w-0 flex-1 truncate text-[14px] font-medium">
                        {item.t}
                      </span>
                      {item.kind === 'val' ? (
                        <button
                          type="button"
                          onClick={() => onCycleSetting(group.k, item.id)}
                          className="font-tech flex shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full bg-[var(--soft-fill)] px-3 py-1 text-[12.5px] text-[var(--ink-2)] transition-colors hover:text-[var(--accent)]"
                        >
                          <span>{item.v}</span>
                          <ChevronRight className="h-3.5 w-3.5 shrink-0 opacity-50" />
                        </button>
                      ) : (
                        <button
                          type="button"
                          role="switch"
                          aria-checked={Boolean(item.on)}
                          aria-label={item.t}
                          onClick={() => onToggleSetting(group.k, item.id)}
                          className={`relative h-6 w-11 shrink-0 rounded-full transition-colors duration-200 ${
                            item.on ? 'bg-[var(--accent)]' : 'bg-[var(--surface-well)] ring-1 ring-[var(--hairline-strong)]'
                          }`}
                        >
                          <span
                            className={`absolute top-0.5 left-0.5 h-5 w-5 rounded-full bg-white shadow-xs transition-transform duration-200 ${
                              item.on ? 'translate-x-5' : 'translate-x-0'
                            }`}
                          />
                        </button>
                      )}
                    </div>
                  ))}
                </div>
              </div>
            ))}
          </motion.div>
        )}
      </main>

      {/* CRISP OPTICAL GLASS CONTEXT MENU */}
      <AnimatePresence>
        {ctxMenu && (
          <motion.div
            initial={{ opacity: 0, scale: 0.95 }}
            animate={{ opacity: 1, scale: 1 }}
            exit={{ opacity: 0, scale: 0.95 }}
            transition={{ duration: 0.14 }}
            style={{ left: ctxMenu.x, top: ctxMenu.y }}
            onClick={(e) => e.stopPropagation()}
            className="surface-sheet absolute z-50 w-48 divide-y divide-[var(--hairline)] overflow-hidden rounded-[12px] p-1.5 text-[13px] text-[var(--ink-1)]"
          >
            <button
              type="button"
              onClick={() => {
                onPlayTitle(ctxMenu.title, ctxMenu.title.ep ?? 1);
                setCtxMenu(null);
              }}
              className="flex w-full items-center gap-2.5 whitespace-nowrap rounded-[8px] px-3 py-2 text-left transition-colors hover:bg-[var(--soft-fill)]"
            >
              <Play className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
              <span>立即播放</span>
            </button>
            <button
              type="button"
              onClick={() => {
                onInspectTitle(ctxMenu.title);
                setCtxMenu(null);
              }}
              className="flex w-full items-center gap-2.5 whitespace-nowrap rounded-[8px] px-3 py-2 text-left transition-colors hover:bg-[var(--soft-fill)]"
            >
              <Info className="h-3.5 w-3.5 shrink-0" />
              <span>多站比源与详情</span>
            </button>
            <button
              type="button"
              onClick={() => {
                onToggleFavorite(ctxMenu.title.id);
                setCtxMenu(null);
              }}
              className="flex w-full items-center gap-2.5 whitespace-nowrap rounded-[8px] px-3 py-2 text-left transition-colors hover:bg-[var(--soft-fill)]"
            >
              <Bookmark className="h-3.5 w-3.5 shrink-0" />
              <span>{favorites.has(ctxMenu.title.id) ? '移出片单' : '加入片单'}</span>
            </button>
            <button
              type="button"
              onClick={() => {
                onNotify(`已将《${ctxMenu.title.t}》推送至客厅 Apple TV`);
                setCtxMenu(null);
              }}
              className="flex w-full items-center gap-2.5 whitespace-nowrap rounded-[8px] px-3 py-2 text-left transition-colors hover:bg-[var(--soft-fill)]"
            >
              <Airplay className="h-3.5 w-3.5 shrink-0" />
              <span>推送至客厅 TV</span>
            </button>
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
}
