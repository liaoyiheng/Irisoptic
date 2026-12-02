import { useEffect, useMemo, useState } from 'react';
import { motion } from 'motion/react';
import {
  Bookmark,
  ChevronRight,
  Compass,
  Film,
  HardDrive,
  Info,
  Moon,
  Play,
  Radio,
  Search,
  Server,
  Sun,
  User,
  Wifi,
} from 'lucide-react';
import {
  ART_URL,
  INITIAL_MOUNTS,
  LIVE_CHANNELS,
  LIVE_GROUPS,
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

type PhoneTab = 'home' | 'catalog' | 'live' | 'search' | 'me';

interface PhoneAppProps {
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
  onToggleSetting: (groupKey: string, itemId: string) => void;
  onAmbientHueChange?: (hue: string) => void;
  onNotify: (msg: string) => void;
}

const PHONE_TABS: Array<{ id: PhoneTab; label: string; icon: typeof Compass }> = [
  { id: 'home', label: '首页', icon: Compass },
  { id: 'catalog', label: '片库', icon: Film },
  { id: 'live', label: '直播', icon: Radio },
  { id: 'search', label: '检索', icon: Search },
  { id: 'me', label: '我的', icon: User },
];

const HOME_CATS = ['推荐', '剧集', '电影', '纪录片', '动漫', '音乐'] as const;
const CATEGORIES = ['全部', '剧集', '电影', '纪录片', '动漫', '音乐'] as const;

export function PhoneApp({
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
  onToggleSetting,
  onAmbientHueChange,
  onNotify,
}: PhoneAppProps) {
  const [tab, setTab] = useState<PhoneTab>('home');
  const [homeCat, setHomeCat] = useState<(typeof HOME_CATS)[number]>('推荐');
  const [focusedId, setFocusedId] = useState<string>(titles[0].id);
  const [catalogFilters, setCatalogFilters] = useState<CatalogFilterState>({
    category: '全部',
    region: '全部',
    year: '全部',
    hdr: '全部',
    sortBy: 'default',
  });
  const [liveGroup, setLiveGroup] = useState(0);
  const [query, setQuery] = useState('');

  const heroPool = useMemo(() => titles.slice(0, 4), [titles]);
  const hero = useMemo(
    () => titles.find((t) => t.id === focusedId) ?? titles[0],
    [titles, focusedId]
  );
  const continueList = useMemo(() => titles.filter((t) => t.pct && t.pct > 0), [titles]);
  const homeGridTitles = useMemo(() => {
    if (homeCat === '推荐') return titles.slice(0, 9);
    return titles.filter((t) => t.type === homeCat);
  }, [titles, homeCat]);
  const filterOptions = useMemo(
    () => extractCatalogFilterOptions(titles, catalogFilters.category),
    [titles, catalogFilters.category]
  );
  const catalogList = useMemo(
    () => filterCatalogTitles(titles, catalogFilters),
    [titles, catalogFilters]
  );
  const searchResults = useMemo(() => filterTitles(titles, query), [titles, query]);
  const groupChannels = useMemo(
    () => LIVE_CHANNELS.filter((c) => c.g === liveGroup),
    [liveGroup]
  );

  const isHome = tab === 'home';

  useEffect(() => {
    onAmbientHueChange?.(hero.ambientHue);
  }, [hero.ambientHue, onAmbientHueChange]);

  return (
    <div className="relative flex h-full w-full flex-col overflow-hidden bg-[var(--app-bg)] text-[var(--ink-1)] transition-colors duration-300">
      {/* Subtle Signature Irisoptic Crystal Prism Ring Accent */}
      <OpticalBrandBackdrop variant={isHome ? 'hero' : 'workspace'} />

      {/* Minimal Status Bar */}
      <div
        className={`pointer-events-none absolute top-0 right-0 left-0 z-30 flex h-10 items-center justify-between px-6 text-[11.5px] font-semibold transition-colors duration-200 ${
          isHome ? 'text-white' : 'text-[var(--ink-1)]'
        }`}
      >
        <span className="font-tech">9:41</span>
        <div className="h-[20px] w-[88px] rounded-full bg-black" />
        <div className="flex items-center gap-1.5">
          <Wifi className="h-3 w-3" />
          <span className="font-tech">5G</span>
        </div>
      </div>

      {/* Main Scrollable Content (Posters glide cleanly behind the floating glass bottom dock) */}
      <main className="no-scrollbar relative z-20 flex-1 overflow-y-auto pb-24">
        {/* 1. HOME — EDGE-TO-EDGE FULL-BLEED HERO + COMPACT CONTINUE WATCHING + 3-COL GRID */}
        {tab === 'home' && (
          <motion.div
            key="ph-home"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            transition={{ duration: 0.2 }}
          >
            {/* Full-Bleed Top Cinema Hero (~42% of 852pt screen, melts into canvas) */}
            <section className="relative h-[366px] w-full overflow-hidden text-white">
              <CrossfadeBackdrop
                src={ART_URL[hero.bd]}
                alt={hero.t}
                ambientHue={hero.ambientHue}
              />
              <div
                aria-hidden="true"
                className="pointer-events-none absolute inset-0 z-10"
                style={{ background: 'var(--veil-hero-phone)' }}
              />

              <div className="relative z-20 flex h-full flex-col justify-between px-4 pt-11 pb-5">
                {/* Floating Header + Translucent Category Capsule */}
                <div>
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex shrink-0 items-center gap-2">
                      <img
                        src={ART_URL.icon_dark}
                        alt="Irisoptic"
                        referrerPolicy="no-referrer"
                        className="h-7 w-7 shrink-0 rounded-[7px] object-contain shadow-sm"
                      />
                      <span className="font-brand text-[18px] leading-none text-white">
                        Irisoptic
                      </span>
                    </div>

                    <div className="flex shrink-0 items-center gap-1.5">
                      <button
                        type="button"
                        onClick={onToggleTheme}
                        aria-label={theme === 'dark' ? '切换为浅色主题' : '切换为深色主题'}
                        className="btn-cinema-frosted flex h-8 w-8 items-center justify-center rounded-full"
                      >
                        <motion.span
                          key={theme}
                          initial={{ rotate: -24, scale: 0.8, opacity: 0.6 }}
                          animate={{ rotate: 0, scale: 1, opacity: 1 }}
                          transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
                          className="flex items-center justify-center"
                        >
                          {theme === 'dark' ? (
                            <Sun className="h-3.5 w-3.5" />
                          ) : (
                            <Moon className="h-3.5 w-3.5" />
                          )}
                        </motion.span>
                      </button>
                      <button
                        type="button"
                        onClick={() => setTab('search')}
                        aria-label="搜索片源"
                        className="btn-cinema-frosted flex h-8 w-8 items-center justify-center rounded-full"
                      >
                        <Search className="h-3.5 w-3.5" />
                      </button>
                      <button
                        type="button"
                        onClick={onOpenRepoModal}
                        aria-label="切换多仓与站源"
                        className="btn-cinema-frosted flex h-8 shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full px-2.5 text-[11.5px] font-semibold"
                      >
                        <span className="h-1.5 w-1.5 shrink-0 rounded-full bg-[var(--ok)]" />
                        <span className="max-w-[64px] truncate">{activeSite.name}</span>
                      </button>
                    </div>
                  </div>

                  {/* Floating Frosted Category Capsule Strip */}
                  <div className="no-scrollbar surface-cinema-glass mt-2.5 flex h-9 items-center gap-4 overflow-x-auto rounded-full px-4">
                    {HOME_CATS.map((cat) => {
                      const active = homeCat === cat;
                      return (
                        <button
                          key={cat}
                          type="button"
                          onClick={() => setHomeCat(cat)}
                          className={`relative flex h-full shrink-0 items-center whitespace-nowrap text-[12.5px] font-medium transition-colors ${
                            active ? 'font-semibold text-white' : 'text-white/70 hover:text-white'
                          }`}
                        >
                          <span>{cat}</span>
                          {active && (
                            <motion.span
                              layoutId="ph-home-cat-prism"
                              transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                              className="prism-underline absolute right-0 bottom-0 left-0 h-[2.5px]"
                            />
                          )}
                        </button>
                      );
                    })}
                  </div>
                </div>

                {/* Lower Full-Bleed Hero Info & Compact Prism CTA */}
                <div>
                  <div className="flex items-end justify-between gap-3">
                    <motion.div
                      key={hero.id}
                      initial={{ opacity: 0.35, y: 6 }}
                      animate={{ opacity: 1, y: 0 }}
                      transition={{ duration: 0.24 }}
                      className="min-w-0 flex-1"
                    >
                      <h1 className="font-cinema-title truncate text-[26px] leading-tight font-bold tracking-[-0.025em] text-white drop-shadow-[0_3px_14px_rgba(0,0,0,0.45)]">
                        {hero.t}
                      </h1>
                      <div className="font-tech mt-0.5 flex items-center gap-1.5 text-[11.5px] text-white/85">
                        <span className="font-semibold text-white">{hero.score}分</span>
                        <span className="opacity-45">·</span>
                        <span>
                          {hero.q} {hero.hdr}
                        </span>
                      </div>
                    </motion.div>

                    <button
                      type="button"
                      onClick={() => onPlayTitle(hero, hero.ep ?? 1)}
                      className="btn-primary-cinema flex h-9 shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full px-4 text-[12.5px] font-semibold"
                    >
                      <Play className="h-3.5 w-3.5 shrink-0 fill-current" />
                      <span>{hero.ep ? `继续播放 第${hero.ep}集` : '立即播放'}</span>
                    </button>
                  </div>

                  {/* Compact Utility Row + Hero Switcher Dots */}
                  <div className="mt-3 flex items-center justify-between">
                    <div className="flex items-center gap-1.5">
                      {heroPool.map((item) => {
                        const active = item.id === hero.id;
                        return (
                          <button
                            key={item.id}
                            type="button"
                            onClick={() => setFocusedId(item.id)}
                            aria-label={`切换到 ${item.t}`}
                            className={`h-1.5 rounded-full transition-all duration-300 ${
                              active ? 'prism-underline w-5' : 'w-1.5 bg-black/26 dark:bg-white/42'
                            }`}
                          />
                        );
                      })}
                    </div>

                    <div className="flex items-center gap-1.5">
                      <button
                        type="button"
                        onClick={() => onInspectTitle(hero)}
                        aria-label="多站比源与详情"
                        className="btn-cinema-frosted flex h-7 items-center gap-1 rounded-full px-2.5 text-[11px] font-medium"
                      >
                        <Info className="h-3 w-3 text-[var(--cinema-accent)]" />
                        <span>比源</span>
                      </button>
                      <button
                        type="button"
                        onClick={() => onToggleFavorite(hero.id)}
                        aria-label={favorites.has(hero.id) ? '移出片单' : '加入片单'}
                        className="btn-cinema-frosted flex h-7 w-7 items-center justify-center rounded-full"
                      >
                        <Bookmark
                          className={`h-3.5 w-3.5 ${
                            favorites.has(hero.id)
                              ? 'fill-[var(--cinema-accent)] text-[var(--cinema-accent)]'
                              : ''
                          }`}
                        />
                      </button>
                    </div>
                  </div>
                </div>
              </div>
            </section>

            {/* Compact Continue Watching Strip (2.2 cards peek naturally) */}
            <section className="mt-1">
              <div className="mb-2.5 flex items-baseline justify-between px-4">
                <h2 className="text-[15px] font-bold tracking-[-0.015em] text-[var(--ink-1)]">
                  继续观看
                </h2>
                <span className="font-tech text-[11px] text-[var(--ink-3)]">{activeRepoName}</span>
              </div>
              <div className="no-scrollbar flex gap-3 overflow-x-auto px-4">
                {continueList.map((item) => (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => onPlayTitle(item, item.ep ?? 1)}
                    className="w-[162px] shrink-0 text-left transition-transform duration-150 active:scale-[0.97]"
                  >
                    <div className="relative aspect-[16/9] overflow-hidden rounded-[10px] bg-[var(--surface-subtle)] shadow-sm ring-1 ring-[var(--hairline)]">
                      <img
                        src={ART_URL[item.w]}
                        alt={item.t}
                        referrerPolicy="no-referrer"
                        className="h-full w-full object-cover"
                      />
                      <div className="absolute inset-x-0 bottom-0 bg-gradient-to-t from-black/88 via-black/35 to-transparent p-2">
                        <div className="mb-1.5 flex items-baseline justify-between gap-1 text-[11px] font-medium text-white">
                          <span className="truncate">{item.t}</span>
                          <span className="font-tech shrink-0 text-[10px] text-white/78">
                            第{item.ep ?? 1}集
                          </span>
                        </div>
                        <div className="h-[2.5px] w-full overflow-hidden rounded-full bg-white/25">
                          <div
                            className="prism-progress h-full"
                            style={{ width: `${Math.round((item.pct ?? 0.4) * 100)}%` }}
                          />
                        </div>
                      </div>
                    </div>
                  </button>
                ))}
              </div>
            </section>

            {/* Spacious 3-Column Poster Grid (Glides softly behind floating Liquid-Glass Dock) */}
            <section className="mt-5 px-4">
              <div className="mb-2.5 flex items-baseline justify-between">
                <h2 className="text-[15px] font-bold tracking-[-0.015em] text-[var(--ink-1)]">
                  {homeCat === '推荐' ? '热门精选' : `${homeCat}精选`}
                </h2>
                <button
                  type="button"
                  onClick={() => setTab('catalog')}
                  className="text-[12px] font-semibold text-[var(--accent)]"
                >
                  全部片库
                </button>
              </div>
              <div className="grid grid-cols-3 gap-3">
                {homeGridTitles.map((item) => (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => onInspectTitle(item)}
                    className="group text-left transition-transform duration-150 active:scale-[0.97]"
                  >
                    <div className="relative aspect-[2/3] overflow-hidden rounded-[10px] bg-[var(--surface-subtle)] shadow-sm ring-1 ring-[var(--hairline)]">
                      <img
                        src={ART_URL[item.po]}
                        alt={item.t}
                        referrerPolicy="no-referrer"
                        className="h-full w-full object-cover"
                      />
                      <div className="pointer-events-none absolute inset-x-0 bottom-0 h-10 bg-gradient-to-t from-black/75 to-transparent" />
                      <span className="font-tech absolute top-1.5 right-1.5 rounded-[5px] bg-black/58 px-1.5 py-0.5 text-[9.5px] font-semibold text-white backdrop-blur-md">
                        {item.q}
                      </span>
                      <span className="font-tech absolute right-1.5 bottom-1 text-[10px] font-semibold text-white/95">
                        {item.score}分
                      </span>
                    </div>
                    <div className="mt-1.5 truncate text-[12.5px] font-semibold text-[var(--ink-1)]">
                      {item.t}
                    </div>
                    <div className="font-tech truncate text-[10.5px] text-[var(--ink-3)]">
                      {item.score}分 · {item.year}
                    </div>
                  </button>
                ))}
              </div>
            </section>
          </motion.div>
        )}

        {/* 2. CATALOG */}
        {tab === 'catalog' && (
          <motion.div
            key="ph-catalog"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.18 }}
            className="px-4 pt-13"
          >
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <img
                  src={theme === 'dark' ? ART_URL.icon_dark : ART_URL.icon_light}
                  alt="Irisoptic"
                  referrerPolicy="no-referrer"
                  className="h-6 w-6 rounded-[6px] object-contain"
                />
                <h1 className="text-[22px] font-bold tracking-[-0.025em]">片库</h1>
              </div>
              <button
                type="button"
                onClick={onOpenRepoModal}
                className="btn-ui-subtle flex h-7.5 items-center gap-1.5 rounded-full px-3 text-[11.5px] font-medium"
              >
                <span className="h-1.5 w-1.5 rounded-full bg-[var(--ok)]" />
                <span>{activeSite.name}</span>
              </button>
            </div>
            <LibraryFilterBar
              platform="phone"
              categories={[...CATEGORIES]}
              options={filterOptions}
              filters={catalogFilters}
              totalCount={catalogList.length}
              layoutPrefix="ph"
              onChange={setCatalogFilters}
            />
            {catalogList.length === 0 ? (
              <div className="py-14 text-center">
                <p className="text-[14px] text-[var(--ink-2)]">暂无符合条件的片源</p>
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
                  className="btn-primary-ui mt-3 whitespace-nowrap rounded-full px-4 py-1.5 text-[12.5px] font-semibold"
                >
                  重置筛选
                </button>
              </div>
            ) : (
              <div className="mt-4 grid grid-cols-3 gap-3">
                {catalogList.map((item) => (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => onInspectTitle(item)}
                    className="text-left transition-transform duration-150 active:scale-[0.97]"
                  >
                    <div className="relative aspect-[2/3] overflow-hidden rounded-[10px] bg-[var(--surface-subtle)] ring-1 ring-[var(--hairline)]">
                      <img
                        src={ART_URL[item.po]}
                        alt={item.t}
                        referrerPolicy="no-referrer"
                        className="h-full w-full object-cover"
                      />
                      <span className="font-tech absolute top-1.5 right-1.5 rounded-[5px] bg-black/55 px-1.5 py-0.5 text-[9.5px] font-semibold text-white">
                        {item.q === '2160P' ? '4K' : 'HD'}
                      </span>
                    </div>
                    <div className="mt-1.5 truncate text-[12.5px] font-semibold">{item.t}</div>
                    <div className="font-tech truncate text-[10.5px] text-[var(--ink-3)]">
                      {item.year} · {item.region}
                    </div>
                  </button>
                ))}
              </div>
            )}
          </motion.div>
        )}

        {/* 3. LIVE TV */}
        {tab === 'live' && (
          <motion.div
            key="ph-live"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.18 }}
            className="px-4 pt-13"
          >
            <h1 className="text-[22px] font-bold tracking-[-0.025em]">电视直播</h1>
            <div className="no-scrollbar mt-3 flex items-center gap-5 overflow-x-auto border-b border-[var(--hairline)]">
              {LIVE_GROUPS.map((g, idx) => (
                <button
                  key={g}
                  type="button"
                  onClick={() => setLiveGroup(idx)}
                  className={`relative shrink-0 whitespace-nowrap pb-2.5 text-[13px] font-semibold transition-colors duration-150 ${
                    liveGroup === idx ? 'text-[var(--ink-1)]' : 'text-[var(--ink-3)]'
                  }`}
                >
                  <span>{g}</span>
                  {liveGroup === idx && (
                    <motion.span
                      layoutId="ph-live-prism"
                      transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                      className="prism-underline absolute right-0 bottom-0 left-0 h-[2.5px]"
                    />
                  )}
                </button>
              ))}
            </div>

            <div className="surface-glass mt-3 divide-y divide-[var(--hairline)] rounded-[16px] px-4 py-1">
              {groupChannels.map((ch) => (
                <button
                  key={ch.id}
                  type="button"
                  onClick={() => onPlayChannel(ch)}
                  className="flex min-h-[62px] w-full items-center justify-between gap-3 py-3 text-left transition-opacity active:opacity-75"
                >
                  <div className="min-w-0">
                    <div className="flex items-center gap-2 text-[14.5px] font-bold">
                      <span className="font-tech text-[11.5px] text-[var(--ink-3)]">{ch.no}</span>
                      <span className="truncate">{ch.name}</span>
                    </div>
                    <div className="font-tech mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">
                      {ch.now} · {ch.q}
                    </div>
                  </div>
                  <div className="btn-ui-subtle flex h-9 w-9 shrink-0 items-center justify-center rounded-full text-[var(--accent)]">
                    <Play className="ml-0.5 h-3.5 w-3.5 fill-current" />
                  </div>
                </button>
              ))}
            </div>
          </motion.div>
        )}

        {/* 4. SEARCH */}
        {tab === 'search' && (
          <motion.div
            key="ph-search"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.18 }}
            className="px-4 pt-13"
          >
            <h1 className="text-[22px] font-bold tracking-[-0.025em]">聚合检索</h1>
            <div className="mt-3 flex h-10 items-center gap-2.5 rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-4 focus-within:border-[var(--accent)]">
              <Search className="h-4 w-4 shrink-0 text-[var(--ink-3)]" />
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="片名或首字母（如 MCJJ）"
                aria-label="手机端搜索"
                className="flex-1 bg-transparent text-[13.5px] text-[var(--ink-1)] placeholder:text-[var(--ink-3)] focus:outline-none"
              />
            </div>

            <div className="surface-glass mt-4 divide-y divide-[var(--hairline)] rounded-[16px] px-4 py-1">
              {searchResults.map((item) => (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => onInspectTitle(item)}
                  className="flex min-h-[62px] w-full items-center gap-3 py-3 text-left"
                >
                  <img
                    src={ART_URL[item.po]}
                    alt={item.t}
                    referrerPolicy="no-referrer"
                    className="h-13 w-9 shrink-0 rounded-[7px] object-cover ring-1 ring-[var(--hairline)]"
                  />
                  <div className="min-w-0 flex-1">
                    <div className="truncate text-[13.5px] font-bold">{item.t}</div>
                    <div className="font-tech mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">
                      {item.type} · {item.year} · {item.site}
                    </div>
                  </div>
                  <ChevronRight className="h-4 w-4 shrink-0 text-[var(--ink-3)]" />
                </button>
              ))}
            </div>
          </motion.div>
        )}

        {/* 5. ME & SETTINGS */}
        {tab === 'me' && (
          <motion.div
            key="ph-me"
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.18 }}
            className="px-4 pt-13"
          >
            <h1 className="text-[22px] font-bold tracking-[-0.025em]">我的与设置</h1>

            {/* Appearance Theme Switcher */}
            <div className="surface-glass mt-4 flex items-center justify-between gap-3 rounded-[16px] px-4 py-3">
              <div className="min-w-0">
                <div className="text-[13.5px] font-semibold">外观主题</div>
                <div className="text-[11px] text-[var(--ink-3)]">
                  {theme === 'dark' ? '深色影院模式' : '浅色陶瓷模式'}
                </div>
              </div>
              <div
                role="radiogroup"
                aria-label="手机端外观主题"
                className="flex shrink-0 items-center gap-1 rounded-full bg-[var(--surface-well)] p-1 ring-1 ring-[var(--hairline)]"
              >
                {(
                  [
                    { id: 'dark', label: '深色', Icon: Moon },
                    { id: 'light', label: '浅色', Icon: Sun },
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
                      className={`relative flex items-center gap-1 whitespace-nowrap rounded-full px-3 py-1 text-[12px] font-semibold transition-colors ${
                        active
                          ? 'text-[var(--thumb-ink)]'
                          : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
                      }`}
                    >
                      {active && (
                        <motion.span
                          layoutId="ph-theme-seg"
                          transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                          className="metal-thumb absolute inset-0 rounded-full"
                        />
                      )}
                      <Icon className="relative z-10 h-3 w-3 shrink-0" />
                      <span className="relative z-10">{label}</span>
                    </button>
                  );
                })}
              </div>
            </div>

            <div className="surface-glass mt-3.5 divide-y divide-[var(--hairline)] rounded-[16px] px-4 py-1">
              <button
                type="button"
                onClick={onOpenRepoModal}
                className="flex min-h-[56px] w-full items-center justify-between gap-3 py-3 text-left"
              >
                <div className="flex min-w-0 flex-1 items-center gap-3">
                  <Server className="h-4 w-4 shrink-0 text-[var(--accent)]" />
                  <div className="min-w-0 flex-1">
                    <div className="truncate text-[13.5px] font-semibold">多仓与站源</div>
                    <div className="font-tech truncate text-[11.5px] text-[var(--ink-3)]">
                      {activeRepoName} · {activeSite.name} ({activeSite.ms}ms)
                    </div>
                  </div>
                </div>
                <ChevronRight className="h-4 w-4 shrink-0 text-[var(--ink-3)]" />
              </button>

              {INITIAL_MOUNTS.slice(0, 3).map((m) => (
                <button
                  key={m.id}
                  type="button"
                  onClick={() => onNotify(`${m.name}：${m.st}`)}
                  className="flex min-h-[56px] w-full items-center justify-between gap-3 py-3 text-left"
                >
                  <div className="flex min-w-0 flex-1 items-center gap-3">
                    <HardDrive className="h-4 w-4 shrink-0 text-[var(--ink-3)]" />
                    <div className="min-w-0 flex-1">
                      <div className="truncate text-[13.5px] font-semibold">{m.name}</div>
                      <div className="font-tech truncate text-[11.5px] text-[var(--ink-3)]">
                        {m.count}
                      </div>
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

            <div className="mt-5">
              <h2 className="mb-2 px-1 text-[12.5px] font-bold text-[var(--ink-3)]">播放与同步</h2>
              <div className="surface-glass divide-y divide-[var(--hairline)] rounded-[16px] px-4 py-1">
                {settings
                  .flatMap((g) => g.items.filter((i) => i.kind === 'tgl').map((i) => ({ g: g.k, i })))
                  .slice(0, 4)
                  .map(({ g, i }) => (
                    <div
                      key={i.id}
                      className="flex min-h-[50px] items-center justify-between gap-3 py-2.5"
                    >
                      <span className="min-w-0 flex-1 truncate text-[13.5px] font-medium">
                        {i.t}
                      </span>
                      <button
                        type="button"
                        role="switch"
                        aria-checked={Boolean(i.on)}
                        aria-label={i.t}
                        onClick={() => onToggleSetting(g, i.id)}
                        className={`relative h-6 w-11 shrink-0 rounded-full transition-colors duration-200 ${
                          i.on
                            ? 'bg-[var(--accent)]'
                            : 'bg-[var(--surface-well)] ring-1 ring-[var(--hairline-strong)]'
                        }`}
                      >
                        <span
                          className={`absolute top-0.5 left-0.5 h-5 w-5 rounded-full bg-white shadow-xs transition-transform duration-200 ${
                            i.on ? 'translate-x-5' : 'translate-x-0'
                          }`}
                        />
                      </button>
                    </div>
                  ))}
              </div>
            </div>
          </motion.div>
        )}
      </main>

      {/* SIGNATURE FLOATING LIQUID-GLASS BOTTOM NAVIGATION DOCK (Posters softly blur behind!) */}
      <nav
        aria-label="手机端底部导航"
        className="phone-liquid-dock absolute right-3.5 bottom-3.5 left-3.5 z-30 grid h-[60px] grid-cols-5 items-center rounded-full p-1.5"
      >
        {PHONE_TABS.map((item) => {
          const Icon = item.icon;
          const active = tab === item.id;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => setTab(item.id)}
              className={`relative flex h-full flex-col items-center justify-center rounded-full transition-colors duration-150 ${
                active
                  ? 'font-semibold text-[var(--ink-1)]'
                  : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
              }`}
            >
              {active && (
                <motion.span
                  layoutId="phone-glass-pill"
                  transition={{ type: 'spring', stiffness: 460, damping: 34 }}
                  className="phone-dock-active-pill absolute inset-0 rounded-full"
                />
              )}
              <Icon
                className={`relative z-10 h-[18px] w-[18px] shrink-0 ${
                  active ? 'text-[var(--ink-1)]' : ''
                }`}
              />
              <span className="relative z-10 mt-0.5 whitespace-nowrap text-[10px] leading-none">
                {item.label}
              </span>
            </button>
          );
        })}
      </nav>
    </div>
  );
}
