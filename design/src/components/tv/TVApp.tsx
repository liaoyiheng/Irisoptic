import { useEffect, useMemo, useState } from 'react';
import { motion } from 'motion/react';
import {
  Bookmark,
  ChevronRight,
  Delete,
  HardDrive,
  Info,
  Moon,
  Play,
  QrCode,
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
  TV_SEARCH_KEYS,
  type LiveChannel,
  type SettingGroup,
} from '../../data/catalog';
import {
  extractCatalogFilterOptions,
  filterCatalogTitles,
  filterTitles,
  type CatalogFilterState,
  type SiteItem,
  type TitleItem,
} from '../../lib/tvboxLogic';
import type { ThemeMode } from '../StageBar';
import { CrossfadeBackdrop } from '../shared/CrossfadeStage';
import { LibraryFilterBar } from '../shared/LibraryFilterBar';
import { OpticalBrandBackdrop } from '../shared/OpticalBrandBackdrop';

type TVTab = 'home' | 'catalog' | 'live' | 'search' | 'library' | 'records' | 'connect' | 'settings';
type RailMode = 'continue' | 'curated' | 'all';

interface TVAppProps {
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
  onCycleSetting: (groupKey: string, itemId: string) => void;
  onToggleSetting: (groupKey: string, itemId: string) => void;
  onAmbientHueChange?: (hue: string) => void;
  onNotify: (msg: string) => void;
}

const TV_TABS: Array<{ id: TVTab; label: string }> = [
  { id: 'home', label: '放映室' },
  { id: 'catalog', label: '片库' },
  { id: 'live', label: '直播' },
  { id: 'library', label: '片单' },
  { id: 'records', label: '记录' },
  { id: 'connect', label: '连接' },
  { id: 'settings', label: '设置' },
];

const CATEGORIES = ['全部', '剧集', '电影', '纪录片', '动漫', '音乐'] as const;

export function TVApp({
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
  onCycleSetting,
  onToggleSetting,
  onAmbientHueChange,
  onNotify,
}: TVAppProps) {
  const [tab, setTab] = useState<TVTab>('home');
  const [railMode, setRailMode] = useState<RailMode>('continue');
  const [focusedId, setFocusedId] = useState<string>(titles[0].id);
  const [catalogFilters, setCatalogFilters] = useState<CatalogFilterState>({
    category: '全部',
    region: '全部',
    year: '全部',
    hdr: '全部',
    sortBy: 'default',
  });
  const [liveGroup, setLiveGroup] = useState<number>(0);
  const [liveChannelId, setLiveChannelId] = useState<string>(LIVE_CHANNELS[1].id);
  const [searchQuery, setSearchQuery] = useState('');
  const [settingsGroup, setSettingsGroup] = useState<string>(settings[0].k);

  const continueList = useMemo(() => titles.filter((t) => t.pct && t.pct > 0), [titles]);
  const railTitles = useMemo(() => {
    if (railMode === 'continue') return continueList;
    if (railMode === 'curated') return titles.slice(4, 10);
    return titles;
  }, [railMode, continueList, titles]);

  const focusedTitle = useMemo(
    () => titles.find((t) => t.id === focusedId) ?? titles[0],
    [titles, focusedId]
  );

  const filterOptions = useMemo(
    () => extractCatalogFilterOptions(titles, catalogFilters.category),
    [titles, catalogFilters.category]
  );
  const catalogList = useMemo(
    () => filterCatalogTitles(titles, catalogFilters),
    [titles, catalogFilters]
  );
  const searchResults = useMemo(() => filterTitles(titles, searchQuery), [titles, searchQuery]);
  const favList = useMemo(() => titles.filter((t) => favorites.has(t.id)), [titles, favorites]);
  const activeChannel =
    LIVE_CHANNELS.find((c) => c.id === liveChannelId) ?? LIVE_CHANNELS[0];
  const groupChannels = useMemo(
    () => LIVE_CHANNELS.filter((c) => c.g === liveGroup),
    [liveGroup]
  );

  const isCinemaScene = tab === 'home' || tab === 'live';
  const stageBackdropUrl =
    tab === 'live' ? ART_URL[activeChannel.bd] : ART_URL[focusedTitle.bd];
  const stageHue =
    tab === 'live' ? activeChannel.ambientHue : focusedTitle.ambientHue;

  useEffect(() => {
    onAmbientHueChange?.(stageHue);
  }, [stageHue, onAmbientHueChange]);

  const iconUrl = isCinemaScene
    ? ART_URL.icon_dark
    : theme === 'dark'
      ? ART_URL.icon_dark
      : ART_URL.icon_light;

  return (
    <div className="relative flex h-full w-full flex-col overflow-hidden bg-[var(--app-bg)] text-[var(--ink-1)] transition-colors duration-300">
      {/* Persistent Full-Bleed Cinema Crossfade Backdrop */}
      <CrossfadeBackdrop
        src={stageBackdropUrl}
        alt={tab === 'live' ? activeChannel.name : focusedTitle.t}
        ambientHue={stageHue}
        blurStage={!isCinemaScene}
      />

      {/* Seamless Full-Bleed Atmospheric Scrim */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 z-10 transition-opacity duration-400"
        style={{
          background: isCinemaScene ? 'var(--veil-cinema-tv)' : 'var(--veil-workspace)',
        }}
      />

      {/* Signature Irisoptic Crystal Prism Ring Accent (Upper Right) */}
      <OpticalBrandBackdrop
        variant={isCinemaScene ? 'hero' : 'workspace'}
        forceDark={isCinemaScene}
      />

      {/* FLOATING TRANSPARENT TV TOP NAVIGATION BAR (48px Safe Margin) */}
      <header
        className={`relative z-30 flex h-[86px] shrink-0 items-center justify-between gap-8 px-12 pt-3 ${
          isCinemaScene ? 'text-white' : 'text-[var(--ink-1)]'
        }`}
      >
        {/* Zone 1: Original Irisoptic Crystal Icon + Wordmark */}
        <button
          type="button"
          onClick={() => setTab('home')}
          className="flex shrink-0 items-center gap-3 transition-opacity hover:opacity-85"
        >
          <img
            src={iconUrl}
            alt="Irisoptic"
            referrerPolicy="no-referrer"
            className="h-10 w-10 shrink-0 rounded-[10px] object-contain shadow-md"
          />
          <span className="font-brand whitespace-nowrap text-[24px] leading-none">
            Irisoptic
          </span>
        </button>

        {/* Zone 2: Floating Frosted Glass 7-Tab Pill Bar with Glowing Prism Underline */}
        <nav
          aria-label="Android TV 主导航"
          className={`flex h-12 items-center gap-8 rounded-full px-8 ${
            isCinemaScene ? 'surface-cinema-glass' : 'surface-glass'
          }`}
        >
          {TV_TABS.map((item) => {
            const active = tab === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setTab(item.id)}
                className={`relative flex h-full shrink-0 items-center whitespace-nowrap text-[17px] font-medium transition-colors duration-150 ${
                  isCinemaScene
                    ? active
                      ? 'font-semibold text-white'
                      : 'text-white/68 hover:text-white'
                    : active
                      ? 'font-semibold text-[var(--ink-1)]'
                      : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
                }`}
              >
                <span>{item.label}</span>
                {active && (
                  <motion.span
                    layoutId="tv-nav-prism"
                    transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                    className="prism-underline absolute right-0 bottom-0 left-0 h-[3px]"
                  />
                )}
              </button>
            );
          })}
        </nav>

        {/* Zone 3: Theme Switcher, Minimal Icon-Only Search & Frosted Site Switcher */}
        <div className="flex shrink-0 items-center gap-3">
          <button
            type="button"
            onClick={onToggleTheme}
            aria-label={theme === 'dark' ? '切换为浅色主题' : '切换为深色主题'}
            title={theme === 'dark' ? '切换为浅色主题' : '切换为深色主题'}
            className={`flex h-11 w-11 items-center justify-center rounded-full transition-all ${
              isCinemaScene ? 'btn-cinema-frosted' : 'btn-ui-subtle'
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
                <Sun className="h-4.5 w-4.5" />
              ) : (
                <Moon className="h-4.5 w-4.5" />
              )}
            </motion.span>
          </button>

          <button
            type="button"
            onClick={() => setTab('search')}
            aria-label="打开 TV 检索"
            className={`flex h-11 w-11 items-center justify-center rounded-full transition-all ${
              tab === 'search'
                ? 'prism-focus-cta'
                : isCinemaScene
                  ? 'btn-cinema-frosted'
                  : 'btn-ui-subtle'
            }`}
          >
            <Search className="h-4.5 w-4.5" />
          </button>

          <button
            type="button"
            onClick={onOpenRepoModal}
            aria-label="切换多仓与站源"
            className={`flex h-11 shrink-0 items-center gap-2.5 whitespace-nowrap rounded-full px-5 text-[14.5px] font-semibold ${
              isCinemaScene ? 'btn-cinema-frosted' : 'btn-ui-subtle'
            }`}
          >
            <span className="h-2 w-2 shrink-0 rounded-full bg-[var(--ok)]" />
            <span>{activeSite.name}</span>
            <span
              className={`font-tech text-[12.5px] ${
                isCinemaScene ? 'text-white/70' : 'text-[var(--ink-3)]'
              }`}
            >
              {activeSite.ms}ms
            </span>
          </button>
        </div>
      </header>

      {/* MAIN VIEWPORT */}
      <main className="relative z-20 flex flex-1 flex-col overflow-hidden">
        {/* 1. HOME — FULL-BLEED 10FT CINEMA HERO + SINGLE SPACIOUS PRISM-FOCUS ROW */}
        {tab === 'home' && (
          <motion.div
            key="tv-home"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.22, ease: [0.16, 1, 0.3, 1] }}
            className="flex flex-1 flex-col justify-between px-12 pt-10 pb-8 text-white"
          >
            {/* Full-Bleed Hero Stage (Zero Side Clutter) */}
            <div className="max-w-[780px] pt-4">
              <motion.div
                key={focusedTitle.id}
                initial={{ opacity: 0.3, y: 10 }}
                animate={{ opacity: 1, y: 0 }}
                transition={{ duration: 0.26, ease: [0.16, 1, 0.3, 1] }}
              >
                <h1 className="font-cinema-title text-[72px] leading-[1.03] font-bold tracking-[-0.03em] text-white drop-shadow-[0_6px_24px_rgba(0,0,0,0.5)]">
                  {focusedTitle.t}
                </h1>

                <div className="mt-4 flex flex-wrap items-center gap-3 text-[16px] font-medium text-white/84">
                  <span className="font-editorial-num text-[18px] text-white">
                    {focusedTitle.score}分
                  </span>
                  <span className="text-white/35">·</span>
                  <span className="font-tech">
                    {focusedTitle.q} {focusedTitle.hdr}
                  </span>
                  <span className="text-white/35">·</span>
                  <span>
                    {focusedTitle.eps > 1 ? `全${focusedTitle.eps}集` : `${focusedTitle.year}`}
                  </span>
                  <span className="text-white/35">·</span>
                  <span>{focusedTitle.genre}</span>
                  <span className="text-white/35">·</span>
                  <span className="text-white/70">{focusedTitle.site}</span>
                </div>

                <p className="mt-4 line-clamp-2 max-w-[620px] text-[17.5px] leading-relaxed text-white/78">
                  {focusedTitle.desc}
                </p>
              </motion.div>

              <div className="mt-8 flex items-center gap-4">
                <button
                  type="button"
                  onClick={() => onPlayTitle(focusedTitle, focusedTitle.ep ?? 1)}
                  className="prism-focus-cta flex h-13 shrink-0 items-center gap-2.5 whitespace-nowrap rounded-full px-8 text-[17px] font-bold"
                >
                  <Play className="h-4.5 w-4.5 shrink-0 fill-current" />
                  <span>
                    {focusedTitle.ep ? `继续播放 第${focusedTitle.ep}集` : '立即播放'}
                  </span>
                </button>

                <button
                  type="button"
                  onClick={() => onInspectTitle(focusedTitle)}
                  aria-label={`查看 ${focusedTitle.t} 详情`}
                  className="btn-cinema-frosted flex h-13 shrink-0 items-center gap-2.5 whitespace-nowrap rounded-full px-7 text-[16px] font-semibold"
                >
                  <Info className="h-4.5 w-4.5 shrink-0 text-[var(--cinema-accent)]" />
                  <span>选集换源</span>
                </button>

                <button
                  type="button"
                  onClick={() => onToggleFavorite(focusedTitle.id)}
                  aria-label={favorites.has(focusedTitle.id) ? '移出片单' : '加入片单'}
                  className="btn-cinema-frosted flex h-13 w-13 shrink-0 items-center justify-center rounded-full"
                >
                  <Bookmark
                    className={`h-5 w-5 ${
                      favorites.has(focusedTitle.id)
                        ? 'fill-[var(--cinema-accent)] text-[var(--cinema-accent)]'
                        : ''
                    }`}
                  />
                </button>
              </div>
            </div>

            {/* Bottom Single Spacious Row with Irisoptic Prism Focus Halo */}
            <section aria-label="继续观看与热播" className="mt-auto">
              <div className="mb-4 flex items-center justify-between">
                <div className="flex items-center gap-8">
                  {(
                    [
                      { id: 'continue', label: '继续观看与热播' },
                      { id: 'curated', label: '4K 杜比精选' },
                      { id: 'all', label: '全部片源' },
                    ] as const
                  ).map((m) => (
                    <button
                      key={m.id}
                      type="button"
                      onClick={() => {
                        setRailMode(m.id);
                        const first =
                          m.id === 'continue'
                            ? continueList[0]
                            : m.id === 'curated'
                              ? titles[4]
                              : titles[0];
                        if (first) setFocusedId(first.id);
                      }}
                      className={`relative shrink-0 whitespace-nowrap pb-2 text-[19px] font-semibold transition-colors duration-150 ${
                        railMode === m.id ? 'text-white' : 'text-white/52 hover:text-white'
                      }`}
                    >
                      <span>{m.label}</span>
                      {railMode === m.id && (
                        <motion.span
                          layoutId="tv-rail-mode-prism"
                          transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                          className="prism-underline absolute right-0 bottom-0 left-0 h-[2.5px]"
                        />
                      )}
                    </button>
                  ))}
                </div>

                <button
                  type="button"
                  onClick={() => setTab('catalog')}
                  className="flex items-center gap-1.5 text-[14.5px] font-medium text-white/65 transition-colors hover:text-white"
                >
                  <span>4K 原盘片库</span>
                  <ChevronRight className="h-4 w-4" />
                </button>
              </div>

              <div
                className={
                  railTitles.length <= 4
                    ? 'grid grid-cols-4 gap-7 px-1 pt-2 pb-2'
                    : 'no-scrollbar flex gap-7 overflow-x-auto px-1 pt-2 pb-2'
                }
              >
                {railTitles.map((item) => {
                  const focused = item.id === focusedTitle.id;
                  return (
                    <button
                      key={item.id}
                      type="button"
                      onMouseEnter={() => setFocusedId(item.id)}
                      onFocus={() => setFocusedId(item.id)}
                      onClick={() => {
                        if (focused) {
                          onPlayTitle(item, item.ep ?? 1);
                        } else {
                          setFocusedId(item.id);
                        }
                      }}
                      className={`group relative text-left transition-[transform,opacity] duration-200 ${
                        railTitles.length <= 4 ? 'w-full' : 'w-[424px] shrink-0'
                      } ${
                        focused ? '-translate-y-1.5 opacity-100' : 'opacity-72 hover:opacity-95'
                      }`}
                    >
                      <div
                        className={`relative aspect-[16/9] overflow-hidden rounded-[14px] bg-[#141620] transition-shadow duration-200 ${
                          focused ? 'prism-focus-card' : 'ring-1 ring-white/14'
                        }`}
                      >
                        <img
                          src={ART_URL[item.w]}
                          alt={item.t}
                          referrerPolicy="no-referrer"
                          className="h-full w-full object-cover"
                        />
                        <div className="absolute inset-x-0 bottom-0 h-20 bg-gradient-to-t from-black/88 to-transparent" />
                        {item.pct && (
                          <div className="absolute right-3.5 bottom-3 left-3.5 h-[3.5px] overflow-hidden rounded-full bg-white/24">
                            <div
                              className="prism-progress h-full"
                              style={{ width: `${Math.round(item.pct * 100)}%` }}
                            />
                          </div>
                        )}
                      </div>
                      <div className="mt-2.5 flex items-baseline justify-between gap-3 px-0.5">
                        <span
                          className={`truncate text-[16px] font-semibold ${
                            focused ? 'text-white' : 'text-white/75'
                          }`}
                        >
                          {item.t}
                        </span>
                        <span className="font-tech shrink-0 text-[13px] text-white/55">
                          {item.ep ? `第${item.ep}集` : `${item.score}分`}
                        </span>
                      </div>
                    </button>
                  );
                })}
              </div>
            </section>
          </motion.div>
        )}

        {/* 2. CATALOG */}
        {tab === 'catalog' && (
          <motion.div
            key="tv-catalog"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.2 }}
            className="thin-scrollbar flex-1 overflow-y-auto px-12 pt-6 pb-16"
          >
            <div className="mb-6">
              <div className="mb-5 flex items-end justify-between gap-6">
                <div>
                  <h1 className="text-[38px] font-bold tracking-[-0.03em]">4K 原盘片库</h1>
                  <p className="mt-1 text-[15px] text-[var(--ink-3)]">
                    当前站源 {activeSite.name} · 支持多维筛选与跨站并发聚查
                  </p>
                </div>
                <span className="font-tech text-[13px] text-[var(--ink-3)]">{activeRepoName}</span>
              </div>
              <LibraryFilterBar
                platform="tv"
                categories={[...CATEGORIES]}
                options={filterOptions}
                filters={catalogFilters}
                totalCount={catalogList.length}
                layoutPrefix="tv"
                onChange={setCatalogFilters}
              />
            </div>

            {catalogList.length === 0 ? (
              <div className="flex flex-col items-center justify-center py-24 text-center">
                <p className="text-[18px] font-medium text-[var(--ink-2)]">当前筛选条件下暂无片源</p>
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
                  className="btn-primary-ui mt-4 rounded-full px-6 py-2.5 text-[15px] font-semibold"
                >
                  重置筛选条件
                </button>
              </div>
            ) : (
              <div className="mt-7 grid grid-cols-6 gap-7">
                {catalogList.map((item) => (
                  <motion.button
                    key={item.id}
                    type="button"
                    whileHover={{ y: -5 }}
                    whileTap={{ scale: 0.98 }}
                    onMouseEnter={() => setFocusedId(item.id)}
                    onClick={() => onInspectTitle(item)}
                    className="group text-left"
                  >
                    <div className="relative aspect-[2/3] overflow-hidden rounded-[14px] bg-[var(--surface-subtle)] ring-1 ring-[var(--hairline)] transition-all duration-200 group-hover:ring-2 group-hover:ring-[var(--accent)]">
                      <img
                        src={ART_URL[item.po]}
                        alt={item.t}
                        referrerPolicy="no-referrer"
                        className="h-full w-full object-cover transition-transform duration-500 group-hover:scale-104"
                      />
                      <span className="font-tech absolute top-2.5 right-2.5 rounded-[6px] bg-black/60 px-2 py-0.5 text-[11px] font-semibold text-white backdrop-blur-md">
                        {item.q === '2160P' ? '4K' : '1080P'}
                      </span>
                    </div>
                    <div className="mt-3 truncate text-[16.5px] font-bold group-hover:text-[var(--accent)]">
                      {item.t}
                    </div>
                    <div className="font-tech mt-0.5 truncate text-[12.5px] text-[var(--ink-3)]">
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
            key="tv-live"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.2 }}
            className="grid flex-1 grid-cols-12 gap-10 px-12 pt-8 pb-12"
          >
            <div className="col-span-7 flex flex-col justify-end pb-4 text-white">
              <div className="font-tech mb-2 flex items-center gap-2 text-[14.5px] text-[var(--cinema-accent)]">
                <Radio className="h-4 w-4" />
                <span>CH {activeChannel.no} · 正在直播</span>
              </div>
              <h1 className="text-[62px] leading-[1.03] font-bold tracking-[-0.03em]">
                {activeChannel.name}
              </h1>
              <p className="mt-3 text-[21px] text-white/90">正在播出：{activeChannel.now}</p>
              <p className="font-tech mt-2 text-[14.5px] text-white/68">
                {activeChannel.q} · {activeChannel.lines[0]} · 下档 {activeChannel.next}
              </p>

              <div className="mt-8">
                <button
                  type="button"
                  onClick={() => onPlayChannel(activeChannel)}
                  className="prism-focus-cta flex h-13 shrink-0 items-center gap-2.5 whitespace-nowrap rounded-full px-8 text-[17px] font-bold"
                >
                  <Play className="h-4.5 w-4.5 shrink-0 fill-current" />
                  <span>全屏沉浸观看</span>
                </button>
              </div>
            </div>

            <div className="surface-cinema-glass col-span-5 flex flex-col overflow-hidden rounded-[20px] text-white">
              <div className="flex items-center gap-6 border-b border-white/12 px-6 pt-4 pb-3">
                {LIVE_GROUPS.map((g, idx) => (
                  <button
                    key={g}
                    type="button"
                    onClick={() => setLiveGroup(idx)}
                    className={`relative shrink-0 whitespace-nowrap pb-1 text-[15.5px] font-semibold transition-colors duration-150 ${
                      liveGroup === idx ? 'text-white' : 'text-white/55 hover:text-white/90'
                    }`}
                  >
                    <span>{g}</span>
                    {liveGroup === idx && (
                      <motion.span
                        layoutId="tv-live-group-prism"
                        transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                        className="prism-underline absolute right-0 -bottom-[13px] left-0 h-[2.5px]"
                      />
                    )}
                  </button>
                ))}
              </div>
              <div className="thin-scrollbar flex-1 divide-y divide-white/10 overflow-y-auto px-6">
                {groupChannels.map((ch) => {
                  const active = ch.id === activeChannel.id;
                  return (
                    <button
                      key={ch.id}
                      type="button"
                      onClick={() => setLiveChannelId(ch.id)}
                      onDoubleClick={() => onPlayChannel(ch)}
                      className={`flex w-full items-center justify-between py-4 text-left transition-colors duration-150 ${
                        active ? 'text-white' : 'text-white/68 hover:text-white'
                      }`}
                    >
                      <div className="min-w-0 pr-3">
                        <div className="flex items-center gap-3 text-[17.5px] font-semibold">
                          <span className="font-tech text-[13.5px] text-white/48">{ch.no}</span>
                          <span className="truncate">{ch.name}</span>
                          {active && (
                            <span className="prism-underline h-2 w-2 shrink-0 rounded-full" />
                          )}
                        </div>
                        <div className="mt-1 truncate text-[13.5px] text-white/55">
                          {ch.now} · {ch.next}
                        </div>
                      </div>
                      <span className="font-tech shrink-0 text-[12.5px] text-white/55">{ch.q}</span>
                    </button>
                  );
                })}
              </div>
            </div>
          </motion.div>
        )}

        {/* 4. TV SEARCH (FULL 36-KEY REMOTE KEYBOARD) */}
        {tab === 'search' && (
          <motion.div
            key="tv-search"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.2 }}
            className="thin-scrollbar grid flex-1 grid-cols-12 gap-12 overflow-y-auto px-12 pt-6 pb-16"
          >
            <div className="col-span-5">
              <h1 className="text-[38px] font-bold tracking-[-0.03em]">聚合检索</h1>
              <p className="mt-1.5 text-[15px] text-[var(--ink-3)]">
                支持遥控器输入拼音首字母（如 MCJJ、GDZW）跨站并发搜索
              </p>

              <div className="mt-6 flex items-center gap-3 rounded-[14px] border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-4 py-3 focus-within:border-[var(--accent)]">
                <Search className="h-5 w-5 text-[var(--ink-3)]" />
                <input
                  type="text"
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                  placeholder="输入首字母或片名…"
                  aria-label="TV 搜索输入框"
                  className="font-tech flex-1 bg-transparent text-[20px] font-semibold tracking-wide text-[var(--ink-1)] placeholder:font-sans placeholder:text-[var(--ink-3)] focus:outline-none"
                />
                {searchQuery && (
                  <button
                    type="button"
                    onClick={() => setSearchQuery((q) => q.slice(0, -1))}
                    aria-label="退格"
                    className="rounded-full p-2 text-[var(--ink-2)] hover:bg-[var(--soft-fill)]"
                  >
                    <Delete className="h-5 w-5" />
                  </button>
                )}
              </div>

              <div className="mt-5 grid grid-cols-6 gap-2">
                {TV_SEARCH_KEYS.map((k) => (
                  <button
                    key={k}
                    type="button"
                    onClick={() => setSearchQuery((q) => q + k)}
                    className="btn-ui-subtle font-tech flex h-12 items-center justify-center rounded-[10px] text-[15.5px] font-semibold"
                  >
                    {k}
                  </button>
                ))}
              </div>

              <div className="mt-5 flex items-center gap-4">
                {['MCJJ', 'GDZW', 'WLSY'].map((sample) => (
                  <button
                    key={sample}
                    type="button"
                    onClick={() => setSearchQuery(sample)}
                    className="font-tech text-[14.5px] font-semibold text-[var(--accent)] hover:underline"
                  >
                    试搜 {sample}
                  </button>
                ))}
                {searchQuery && (
                  <button
                    type="button"
                    onClick={() => setSearchQuery('')}
                    className="ml-auto text-[14.5px] text-[var(--ink-3)] hover:text-[var(--ink-1)]"
                  >
                    清空全部
                  </button>
                )}
              </div>
            </div>

            <div className="col-span-7">
              <div className="mb-5 flex items-baseline justify-between border-b border-[var(--hairline)] pb-3">
                <h2 className="text-[22px] font-bold">
                  {searchQuery ? `“${searchQuery}” 的匹配结果` : '热门点播片源'}
                </h2>
                <span className="font-tech text-[14px] text-[var(--ink-3)]">
                  {String(searchResults.length).padStart(2, '0')} 部
                </span>
              </div>
              <div className="grid grid-cols-3 gap-6">
                {searchResults.slice(0, 6).map((item) => (
                  <motion.button
                    key={item.id}
                    type="button"
                    whileHover={{ y: -4 }}
                    onMouseEnter={() => setFocusedId(item.id)}
                    onClick={() => onInspectTitle(item)}
                    className="group text-left"
                  >
                    <div className="aspect-[16/10] overflow-hidden rounded-[12px] bg-[var(--surface-subtle)] ring-1 ring-[var(--hairline)] transition-all group-hover:ring-2 group-hover:ring-[var(--accent)]">
                      <img
                        src={ART_URL[item.w]}
                        alt={item.t}
                        referrerPolicy="no-referrer"
                        className="h-full w-full object-cover"
                      />
                    </div>
                    <div className="mt-2.5 truncate text-[16px] font-bold group-hover:text-[var(--accent)]">
                      {item.t}
                    </div>
                    <div className="font-tech text-[12.5px] text-[var(--ink-3)]">
                      {item.py} · {item.site} · {item.hdr}
                    </div>
                  </motion.button>
                ))}
              </div>
            </div>
          </motion.div>
        )}

        {/* 5. LIBRARY */}
        {tab === 'library' && (
          <motion.div
            key="tv-library"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.2 }}
            className="thin-scrollbar flex-1 overflow-y-auto px-12 pt-6 pb-16"
          >
            <h1 className="text-[38px] font-bold tracking-[-0.03em]">我的片单与挂载</h1>
            <div className="mt-8 grid grid-cols-12 gap-12">
              <div className="col-span-7">
                <h2 className="mb-4 text-[20px] font-bold">
                  收藏片单 · <span className="font-tech text-[var(--ink-3)]">{favList.length}</span>
                </h2>
                {favList.length === 0 ? (
                  <p className="py-12 text-[16px] text-[var(--ink-3)]">
                    暂无收藏影片，可在放映室或详情点击书签加入片单。
                  </p>
                ) : (
                  <div className="grid grid-cols-3 gap-6">
                    {favList.map((item) => (
                      <motion.button
                        key={item.id}
                        type="button"
                        whileHover={{ y: -4 }}
                        onMouseEnter={() => setFocusedId(item.id)}
                        onClick={() => onInspectTitle(item)}
                        className="group text-left"
                      >
                        <div className="aspect-[2/3] overflow-hidden rounded-[14px] bg-[var(--surface-subtle)] ring-1 ring-[var(--hairline)] transition-all group-hover:ring-2 group-hover:ring-[var(--accent)]">
                          <img
                            src={ART_URL[item.po]}
                            alt={item.t}
                            referrerPolicy="no-referrer"
                            className="h-full w-full object-cover transition-transform duration-500 group-hover:scale-104"
                          />
                        </div>
                        <div className="mt-2.5 truncate text-[16px] font-bold group-hover:text-[var(--accent)]">
                          {item.t}
                        </div>
                        <div className="font-tech text-[13px] text-[var(--ink-3)]">{item.site}</div>
                      </motion.button>
                    ))}
                  </div>
                )}
              </div>

              <div className="col-span-5">
                <div className="surface-glass rounded-[20px] p-6">
                  <h2 className="mb-4 flex items-center gap-2 text-[19px] font-bold">
                    <HardDrive className="h-4.5 w-4.5 text-[var(--accent)]" />
                    <span>NAS 与网盘存储</span>
                  </h2>
                  <div className="divide-y divide-[var(--hairline)]">
                    {INITIAL_MOUNTS.map((m) => (
                      <div key={m.id} className="flex items-center justify-between gap-4 py-4">
                        <div className="min-w-0 flex-1">
                          <div className="truncate text-[16px] font-semibold">{m.name}</div>
                          <div className="font-tech mt-0.5 truncate text-[13px] text-[var(--ink-3)]">
                            {m.path} · {m.count}
                          </div>
                        </div>
                        <button
                          type="button"
                          onClick={() =>
                            onNotify(m.ok ? `已刷新 ${m.name} 索引` : `请扫码续签 ${m.name}`)
                          }
                          className={`shrink-0 whitespace-nowrap text-[14.5px] font-semibold ${
                            m.ok ? 'text-[var(--ok)]' : 'text-[var(--warn)]'
                          }`}
                        >
                          {m.st}
                        </button>
                      </div>
                    ))}
                  </div>
                </div>
              </div>
            </div>
          </motion.div>
        )}

        {/* 6. RECORDS */}
        {tab === 'records' && (
          <motion.div
            key="tv-records"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.2 }}
            className="thin-scrollbar flex-1 overflow-y-auto px-12 pt-6 pb-16"
          >
            <h1 className="text-[38px] font-bold tracking-[-0.03em]">观看记录</h1>
            <div className="surface-glass mt-6 divide-y divide-[var(--hairline)] rounded-[20px] px-6 py-2">
              {continueList.map((item) => (
                <button
                  key={item.id}
                  type="button"
                  onMouseEnter={() => setFocusedId(item.id)}
                  onClick={() => onPlayTitle(item, item.ep ?? 1)}
                  className="group flex w-full items-center justify-between gap-4 py-5 text-left transition-colors"
                >
                  <div className="flex min-w-0 flex-1 items-center gap-6">
                    <img
                      src={ART_URL[item.w]}
                      alt={item.t}
                      referrerPolicy="no-referrer"
                      className="h-20 w-36 shrink-0 rounded-[10px] object-cover ring-1 ring-[var(--hairline)]"
                    />
                    <div className="min-w-0 flex-1">
                      <div className="truncate text-[20px] font-bold group-hover:text-[var(--accent)]">
                        {item.t}
                      </div>
                      <div className="font-tech mt-1 truncate text-[13.5px] text-[var(--ink-3)]">
                        第 {item.ep} 集 · {item.left} · {item.site} · {item.q} {item.hdr}
                      </div>
                      <div className="mt-2.5 h-[3px] w-64 overflow-hidden rounded-full bg-[var(--hairline)]">
                        <div
                          className="prism-progress h-full"
                          style={{ width: `${Math.round((item.pct ?? 0.4) * 100)}%` }}
                        />
                      </div>
                    </div>
                  </div>
                  <span className="btn-ui-subtle flex shrink-0 items-center gap-2 whitespace-nowrap rounded-full px-5 py-2 text-[15px] font-semibold group-hover:border-[var(--accent)] group-hover:text-[var(--accent)]">
                    <Play className="h-4 w-4 shrink-0 fill-current" />
                    <span>续播</span>
                  </span>
                </button>
              ))}
            </div>
          </motion.div>
        )}

        {/* 7. CONNECT */}
        {tab === 'connect' && (
          <motion.div
            key="tv-connect"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.2 }}
            className="thin-scrollbar grid flex-1 grid-cols-12 gap-12 overflow-y-auto px-12 pt-6 pb-16"
          >
            <div className="col-span-5">
              <h1 className="text-[38px] font-bold tracking-[-0.03em]">多端互联与推送</h1>
              <p className="mt-2.5 text-[15.5px] leading-relaxed text-[var(--ink-2)]">
                手机或电脑浏览器访问局域网地址即可推送多仓订阅链接、网盘令牌或影片直链。
              </p>

              <div className="surface-glass mt-8 inline-flex items-center gap-6 rounded-[20px] p-6">
                <div className="flex h-36 w-36 shrink-0 items-center justify-center rounded-[12px] bg-white text-[#11131a] shadow-sm">
                  <QrCode className="h-24 w-24 stroke-[1.5]" />
                </div>
                <div>
                  <div className="text-[13px] font-medium text-[var(--ink-3)]">局域网推送服务</div>
                  <div className="font-tech mt-1 text-[20px] font-semibold">192.168.1.31:9978</div>
                  <button
                    type="button"
                    onClick={() => onNotify('已复制局域网推送地址 http://192.168.1.31:9978')}
                    className="btn-primary-ui mt-3.5 whitespace-nowrap rounded-full px-5 py-2 text-[13.5px] font-semibold"
                  >
                    复制地址
                  </button>
                </div>
              </div>
            </div>

            <div className="col-span-7">
              <div className="surface-glass rounded-[20px] p-6">
                <h2 className="mb-3 text-[20px] font-bold">局域网在线终端</h2>
                <div className="divide-y divide-[var(--hairline)]">
                  {INITIAL_DEVICES.map((dev) => (
                    <div key={dev.id} className="flex items-center justify-between gap-4 py-5">
                      <div className="flex min-w-0 flex-1 items-center gap-4">
                        <Wifi className="h-4.5 w-4.5 shrink-0 text-[var(--ok)]" />
                        <div className="min-w-0">
                          <div className="truncate text-[17.5px] font-semibold">{dev.name}</div>
                          <div className="truncate text-[14px] text-[var(--ink-3)]">{dev.st}</div>
                        </div>
                      </div>
                      <button
                        type="button"
                        onClick={() => onNotify(`已同步多仓与进度至 ${dev.name}`)}
                        className="btn-ui-subtle shrink-0 whitespace-nowrap rounded-full px-5 py-2 text-[14.5px] font-medium"
                      >
                        同步配置
                      </button>
                    </div>
                  ))}
                </div>
              </div>
            </div>
          </motion.div>
        )}

        {/* 8. SETTINGS */}
        {tab === 'settings' && (
          <motion.div
            key="tv-settings"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.2 }}
            className="thin-scrollbar grid flex-1 grid-cols-12 gap-12 overflow-y-auto px-12 pt-6 pb-16"
          >
            <div className="col-span-4">
              <h1 className="text-[38px] font-bold tracking-[-0.03em]">偏好设置</h1>
              <div className="surface-glass mt-6 flex flex-col gap-1 rounded-[18px] p-2">
                {settings.map((g, idx) => (
                  <button
                    key={g.k}
                    type="button"
                    onClick={() => setSettingsGroup(g.k)}
                    className={`flex items-center justify-between gap-2 whitespace-nowrap rounded-[12px] px-4 py-3.5 text-left text-[16px] font-medium transition-colors duration-150 ${
                      settingsGroup === g.k
                        ? 'metal-thumb font-semibold'
                        : 'text-[var(--ink-2)] hover:bg-[var(--soft-fill)] hover:text-[var(--ink-1)]'
                    }`}
                  >
                    <span className="truncate">
                      <span className="font-tech mr-2.5 text-[12.5px] opacity-60">
                        {String(idx + 1).padStart(2, '0')}
                      </span>
                      {g.name}
                    </span>
                    <ChevronRight className="h-4 w-4 shrink-0 opacity-60" />
                  </button>
                ))}
              </div>
              <button
                type="button"
                onClick={onOpenRepoModal}
                className="mt-5 flex items-center gap-2 whitespace-nowrap px-2 text-[14.5px] font-semibold text-[var(--accent)] hover:underline"
              >
                <Server className="h-4 w-4 shrink-0" />
                <span>打开多仓与站源调度</span>
              </button>
            </div>

            <div className="col-span-8 space-y-5">
              {/* Appearance Theme Switcher */}
              <div className="surface-glass flex items-center justify-between gap-6 rounded-[20px] px-6 py-5">
                <div className="min-w-0">
                  <h2 className="text-[19px] font-bold">外观主题</h2>
                  <p className="mt-1 text-[13.5px] text-[var(--ink-3)]">
                    放映室与直播保持暗场影院光学对比，片库与设置跟随所选主题
                  </p>
                </div>
                <div
                  role="radiogroup"
                  aria-label="TV 端外观主题"
                  className="flex shrink-0 items-center gap-1.5 rounded-full bg-[var(--surface-well)] p-1.5 ring-1 ring-[var(--hairline)]"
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
                        className={`relative flex items-center gap-2 whitespace-nowrap rounded-full px-4 py-2 text-[14.5px] font-semibold transition-colors ${
                          active
                            ? 'text-[var(--thumb-ink)]'
                            : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
                        }`}
                      >
                        {active && (
                          <motion.span
                            layoutId="tv-theme-seg"
                            transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                            className="metal-thumb absolute inset-0 rounded-full"
                          />
                        )}
                        <Icon className="relative z-10 h-4 w-4 shrink-0" />
                        <span className="relative z-10">{label}</span>
                      </button>
                    );
                  })}
                </div>
              </div>

              {settings
                .filter((g) => g.k === settingsGroup)
                .map((group) => (
                  <div key={group.k} className="surface-glass rounded-[20px] p-6">
                    <h2 className="mb-3 text-[22px] font-bold">{group.name}</h2>
                    <div className="divide-y divide-[var(--hairline)]">
                      {group.items.map((item) => (
                        <div key={item.id} className="flex items-center justify-between gap-4 py-5">
                          <span className="min-w-0 flex-1 truncate text-[16.5px] font-medium">
                            {item.t}
                          </span>
                          {item.kind === 'val' ? (
                            <button
                              type="button"
                              onClick={() => onCycleSetting(group.k, item.id)}
                              className="font-tech flex shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full bg-[var(--soft-fill)] px-4 py-1.5 text-[15px] text-[var(--ink-2)] transition-colors hover:text-[var(--accent)]"
                            >
                              <span>{item.v}</span>
                              <ChevronRight className="h-4 w-4 shrink-0 opacity-50" />
                            </button>
                          ) : (
                            <button
                              type="button"
                              role="switch"
                              aria-checked={Boolean(item.on)}
                              aria-label={item.t}
                              onClick={() => onToggleSetting(group.k, item.id)}
                              className={`relative h-7 w-13 shrink-0 rounded-full transition-colors duration-200 ${
                                item.on
                                  ? 'bg-[var(--accent)]'
                                  : 'bg-[var(--surface-well)] ring-1 ring-[var(--hairline-strong)]'
                              }`}
                            >
                              <span
                                className={`absolute top-0.5 left-0.5 h-6 w-6 rounded-full bg-white shadow-xs transition-transform duration-200 ${
                                  item.on ? 'translate-x-6' : 'translate-x-0'
                                }`}
                              />
                            </button>
                          )}
                        </div>
                      ))}
                    </div>
                  </div>
                ))}
            </div>
          </motion.div>
        )}
      </main>
    </div>
  );
}
