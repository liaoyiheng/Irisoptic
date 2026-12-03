import { useEffect, useRef, useState } from 'react';
import { motion } from 'motion/react';
import {
  Globe,
  Minus,
  Moon,
  Search,
  Settings,
  Sparkles,
  Square,
  Sun,
  X,
} from 'lucide-react';
import { ART_URL } from '../../data/catalog';
import type { SharedIrisState } from '../../lib/appContext';
import { shouldUseFullBleedHomeHero } from '../../lib/homeLogic';
import { BangumiHubView } from '../shared/BangumiHubView';
import { DramaHubView, type DramaIndexPreset } from '../shared/DramaHubView';
import { EmptyLivePlaceholder } from '../shared/EmptyLivePlaceholder';
import { HomeAggregationHub } from '../shared/HomeAggregationHub';
import { OpticalBrandBackdrop } from '../shared/OpticalBrandBackdrop';
import {
  DesktopConnectTab,
  DesktopLibraryTab,
  DesktopRecordsTab,
  DesktopSettingsTab,
} from './DesktopWorkspaceTabs';

type DeskTab = 'home' | 'drama' | 'anime' | 'tv_live' | 'net_live' | 'mine' | 'settings';
type DeskMineSubTab = 'library' | 'records' | 'connect';

interface DesktopAppProps {
  state: SharedIrisState;
  requestedSettingsSubTab?: 'general' | 'accounts' | 'runtime' | null;
  onClearRequestedSettingsSubTab?: () => void;
  requestedBangumiTag?: string | null;
  onClearRequestedBangumiTag?: () => void;
}

const DESK_TABS: Array<{ id: DeskTab; label: string }> = [
  { id: 'home', label: '放映室' },
  { id: 'drama', label: '追剧' },
  { id: 'anime', label: '追番' },
  { id: 'tv_live', label: '电视' },
  { id: 'net_live', label: '直播' },
  { id: 'mine', label: '我的' },
  { id: 'settings', label: '设置' },
];

export function DesktopApp({
  state,
  requestedSettingsSubTab,
  onClearRequestedSettingsSubTab,
  requestedBangumiTag,
  onClearRequestedBangumiTag,
}: DesktopAppProps) {
  const {
    titles,
    bangumiSubjects,
    theme,
    onToggleTheme,
    activeSite,
    favorites,
    watchRecords,
    homeRecommendMode,
    onSetHomeRecommendMode,
    tmdbConfig,
    onToggleFavorite,
    onOpenTmdbDetail,
    onOpenBangumiDetail,
    onOpenSearch,
    onPlayTitle,
    onOpenRepoModal,
    onOpenSpotlight,
    onNotify,
  } = state;

  const [tab, setTab] = useState<DeskTab>('home');
  const [mineSubTab, setMineSubTab] = useState<DeskMineSubTab>('library');
  const [settingsSubTab, setSettingsSubTab] = useState<'general' | 'accounts' | 'runtime'>('general');
  const [activeBangumiTag, setActiveBangumiTag] = useState<string | null>(null);
  const [scrollTop, setScrollTop] = useState(0);
  const mainScrollRef = useRef<HTMLElement | null>(null);

  // External navigation to Settings -> Accounts (e.g., from PanNoticeBanner)
  useEffect(() => {
    if (requestedSettingsSubTab) {
      setSettingsSubTab(requestedSettingsSubTab);
      setTab('settings');
      onClearRequestedSettingsSubTab?.();
    }
  }, [requestedSettingsSubTab, onClearRequestedSettingsSubTab]);

  // External tag filter jump from Bangumi Detail -> 追番
  useEffect(() => {
    if (requestedBangumiTag) {
      setActiveBangumiTag(requestedBangumiTag);
      setTab('anime');
      onClearRequestedBangumiTag?.();
    }
  }, [requestedBangumiTag, onClearRequestedBangumiTag]);

  // Reset scrollTop when switching tabs
  useEffect(() => {
    if (mainScrollRef.current) {
      mainScrollRef.current.scrollTop = 0;
    }
    setScrollTop(0);
  }, [tab]);

  // Drama aggregation hub preset state
  const [dramaPreset, setDramaPreset] = useState<DramaIndexPreset | null>(null);

  // Unified dual-theme Hero rule: Dark mode uses full-bleed Hero with translucent overlay header;
  // Light mode uses a clean light porcelain header + framed rounded-card Hero below.
  const isHeroOverlay =
    tab === 'home' &&
    shouldUseFullBleedHomeHero(theme, homeRecommendMode, tmdbConfig.status) &&
    scrollTop <= 40;

  return (
    <div className="relative flex h-full w-full flex-col overflow-hidden bg-[var(--app-bg)] text-[var(--ink-1)] select-none">
      <OpticalBrandBackdrop variant="workspace" />

      {/* 1:1 WINDOWS FRAMELESS DESKTOP HEADER (DesktopHeader.qml + User Screenshot 1) */}
      <header
        className={`absolute top-0 right-0 left-0 z-30 flex h-14 items-center justify-between gap-4 px-5 transition-colors duration-200 ${
          isHeroOverlay
            ? 'bg-gradient-to-b from-black/58 via-black/22 to-transparent text-white'
            : 'border-b border-[var(--hairline)] bg-[var(--app-bg)]/92 text-[var(--ink-1)] backdrop-blur-2xl'
        }`}
      >
        {/* Left: Crystal Icon + Irisoptic Wordmark */}
        <button
          type="button"
          onClick={() => setTab('home')}
          className="flex shrink-0 items-center gap-2.5 text-left"
        >
          <img
            src={isHeroOverlay || theme === 'dark' ? ART_URL.icon_dark : ART_URL.icon_light}
            alt="Irisoptic"
            referrerPolicy="no-referrer"
            className="h-6.5 w-6.5 shrink-0 rounded-[6px] object-contain"
          />
          <span className="font-brand text-[16px] tracking-[-0.025em]">Irisoptic</span>
        </button>

        {/* Center: 7 Flat Tabs with PrismBar Bottom Underline (NO pill background) */}
        <nav aria-label="桌面端导航" className="flex h-full items-center gap-6">
          {DESK_TABS.map((item) => {
            const active = tab === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setTab(item.id)}
                className={`relative flex h-full items-center whitespace-nowrap px-0.5 text-[13.5px] transition-colors ${
                  active
                    ? isHeroOverlay
                      ? 'font-bold text-white'
                      : 'font-bold text-[var(--ink-1)]'
                    : isHeroOverlay
                      ? 'font-medium text-white/74 hover:text-white'
                      : 'font-medium text-[var(--ink-3)] hover:text-[var(--ink-1)]'
                }`}
              >
                <span>{item.label}</span>
                {active && (
                  <motion.span
                    layoutId="desk-nav-rule"
                    transition={{ type: 'spring', stiffness: 480, damping: 36 }}
                    className="prism-underline absolute right-0 bottom-0 left-0 h-[2.5px]"
                  />
                )}
              </button>
            );
          })}
        </nav>

        {/* Right: [Theme Circle] [Integrated Search + Ctrl+K + Globe Site Capsule] [− □ ×] */}
        <div className="flex shrink-0 items-center gap-2.5">
          <button
            type="button"
            onClick={onToggleTheme}
            aria-label="切换深浅色主题"
            className={`flex h-9 w-9 items-center justify-center rounded-full transition-colors ${
              isHeroOverlay
                ? 'border border-white/22 bg-black/38 text-white backdrop-blur-md hover:bg-black/55'
                : 'border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] text-[var(--ink-2)] shadow-[0_1px_3px_rgba(17,19,26,0.04)] hover:bg-[var(--surface-subtle)] hover:text-[var(--ink-1)]'
            }`}
          >
            {theme === 'dark' ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
          </button>

          {/* Integrated 36px Search + Active Site Capsule (1:1 DesktopHeader.qml & Screenshot 1) */}
          <div
            className={`flex h-9 items-center rounded-full p-1 pl-3 transition-colors ${
              isHeroOverlay
                ? 'border border-white/22 bg-black/38 text-white backdrop-blur-md'
                : 'border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] text-[var(--ink-2)] shadow-[0_1px_3px_rgba(17,19,26,0.04)]'
            }`}
          >
            <button
              type="button"
              onClick={onOpenSpotlight}
              className="flex items-center gap-2 pr-2.5 text-[12px] font-medium"
            >
              <Search className="h-3.5 w-3.5 shrink-0 opacity-75" />
              <span
                className={`max-w-[92px] truncate ${
                  isHeroOverlay ? 'text-white/75' : 'text-[var(--ink-3)]'
                }`}
              >
                搜索剧集、电影…
              </span>
              <kbd
                className={`rounded-[5px] px-1.5 py-0.5 text-[10px] font-semibold ${
                  isHeroOverlay ? 'metal-kbd-cinema' : 'metal-kbd'
                }`}
              >
                Ctrl+K
              </kbd>
            </button>

            <button
              type="button"
              onClick={onOpenRepoModal}
              aria-label={`当前片源站 ${activeSite.name}`}
              className={`flex h-7 max-w-[110px] items-center gap-1.5 rounded-full px-2.5 text-[12px] font-semibold transition-colors ${
                isHeroOverlay
                  ? 'bg-white/14 text-white hover:bg-white/22'
                  : 'bg-[var(--soft-fill)] text-[var(--ink-1)] hover:bg-[var(--soft-fill-hover)]'
              }`}
            >
              <Globe className="h-3.5 w-3.5 shrink-0 opacity-75" />
              <span className="truncate">{activeSite.name.replace(/\s+/g, '')}</span>
            </button>
          </div>

          {/* Windows 11 Frameless Caption Controls (No heavy divider) */}
          <div
            aria-label="Windows 窗口控制"
            className={`ml-0.5 flex items-center gap-0.5 ${
              isHeroOverlay ? 'text-white/80' : 'text-[var(--ink-2)]'
            }`}
          >
            <button
              type="button"
              onClick={() => onNotify('窗口最小化（原型演示）')}
              aria-label="最小化"
              className="flex h-7 w-7 items-center justify-center rounded-[6px] hover:bg-black/8 dark:hover:bg-white/12"
            >
              <Minus className="h-3.5 w-3.5" />
            </button>
            <button
              type="button"
              onClick={() => onNotify('窗口最大化 / 还原（原型演示）')}
              aria-label="最大化"
              className="flex h-7 w-7 items-center justify-center rounded-[6px] hover:bg-black/8 dark:hover:bg-white/12"
            >
              <Square className="h-3 w-3" />
            </button>
            <button
              type="button"
              onClick={() => onNotify('关闭桌面窗口（原型演示）')}
              aria-label="关闭窗口"
              className="flex h-7 w-7 items-center justify-center rounded-[6px] hover:bg-[var(--danger)] hover:text-white"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
        </div>
      </header>

      {/* MAIN SCROLLABLE WORKSPACE */}
      <main
        ref={mainScrollRef}
        onScroll={(e) => setScrollTop(e.currentTarget.scrollTop)}
        className="thin-scrollbar relative z-10 flex-1 overflow-y-auto"
      >
        {/* =====================================================================
            TAB 1: HOME (放映室 — 1:1 HomePage.qml + HomeHeroBanner.qml)
            ===================================================================== */}
        {tab === 'home' && (
          <div className="pb-14">
            {homeRecommendMode === 'off' ? (
              <div className="px-10 pt-24">
                <div className="surface-glass mx-auto max-w-xl rounded-[22px] p-10 text-center">
                  <Sparkles className="mx-auto h-10 w-10 text-[var(--accent)]" />
                  <h2 className="mt-4 text-[20px] font-bold">已关闭首页推荐</h2>
                  <p className="mt-2 text-[13.5px] text-[var(--ink-3)]">
                    您当前已关闭 TMDB 放映室推荐流，可直接通过片库、多站聚合检索或收藏片单点播影片。
                  </p>
                  <div className="mt-6 flex items-center justify-center gap-3">
                    <button
                      type="button"
                      onClick={() => onSetHomeRecommendMode('tmdb')}
                      className="btn-primary-ui h-10 rounded-full px-5 text-[13px] font-semibold"
                    >
                      开启 TMDB 放映室
                    </button>
                    <button
                      type="button"
                      onClick={() => setTab('drama')}
                      className="btn-ui-subtle h-10 rounded-full px-5 text-[13px] font-semibold"
                    >
                      前往追剧
                    </button>
                  </div>
                </div>
              </div>
            ) : tmdbConfig.status === 'missing' ? (
              <div className="px-10 pt-24">
                <div className="surface-glass mx-auto max-w-xl rounded-[22px] p-10 text-center">
                  <Settings className="mx-auto h-10 w-10 text-[var(--warn)]" />
                  <h2 className="mt-4 text-[20px] font-bold">配置 TMDB 影库数据源</h2>
                  <p className="mt-2 text-[13.5px] text-[var(--ink-3)]">
                    请先填写 TMDB API Key 或 Read Access Token，以加载趋势榜、院线热映与完整影片档案。
                  </p>
                  <button
                    type="button"
                    onClick={() => {
                      setSettingsSubTab('general');
                      setTab('settings');
                    }}
                    className="btn-primary-ui mt-6 h-10 rounded-full px-6 text-[13px] font-semibold"
                  >
                    前往设置配置 TMDB
                  </button>
                </div>
              </div>
            ) : (
              <HomeAggregationHub
                platform="desktop"
                theme={theme}
                titles={titles}
                bangumiSubjects={bangumiSubjects}
                favorites={favorites}
                watchRecords={watchRecords}
                onToggleFavorite={onToggleFavorite}
                onOpenTmdbDetail={onOpenTmdbDetail}
                onOpenBangumiDetail={onOpenBangumiDetail}
                onOpenSearch={onOpenSearch}
                onPlayTitle={onPlayTitle}
                onNavigateDrama={() => setTab('drama')}
                onNavigateAnime={() => setTab('anime')}
                onNavigateNetLive={() => setTab('net_live')}
                onNavigateRecords={() => {
                  setMineSubTab('records');
                  setTab('mine');
                }}
                onNavigateWatchlist={() => {
                  setMineSubTab('library');
                  setTab('mine');
                }}
                onSelectLiveRoom={(room) => {
                  onNotify(`「${room.platformLabel} · ${room.streamerName}」直播流待接入，已进入直播频道`);
                  setTab('net_live');
                }}
                onNotify={onNotify}
              />
            )}
          </div>
        )}

        {/* =====================================================================
            TAB 2: DRAMA (追剧 — TMDB 聚合发现频道 + 全量索引)
            ===================================================================== */}
        {tab === 'drama' && (
          <DramaHubView
            titles={titles}
            platform="desktop"
            theme={theme}
            favorites={favorites}
            onToggleFavorite={onToggleFavorite}
            onSearchSources={onOpenSearch}
            onSelectTitle={onOpenTmdbDetail}
            requestedPreset={dramaPreset}
            onClearRequestedPreset={() => setDramaPreset(null)}
          />
        )}

        {/* =====================================================================
            TAB 3: ANIME (追番 — Bangumi 每日放送 + 番剧索引一体化视图)
            ===================================================================== */}
        {tab === 'anime' && (
          <BangumiHubView
            subjects={bangumiSubjects}
            platform="desktop"
            theme={theme}
            favorites={favorites}
            onToggleFavorite={onToggleFavorite}
            onSearchSources={onOpenSearch}
            onNotify={onNotify}
            requestedTag={activeBangumiTag}
            onClearRequestedTag={() => setActiveBangumiTag(null)}
            onSelectSubject={onOpenBangumiDetail}
          />
        )}

        {/* =====================================================================
            TAB 4 & 5: 电视 (电视直播) & 直播 (网络直播) — 预留空态占位
            ===================================================================== */}
        {tab === 'tv_live' && <EmptyLivePlaceholder kind="tv" platform="desktop" theme={theme} />}
        {tab === 'net_live' && <EmptyLivePlaceholder kind="net" platform="desktop" theme={theme} />}

        {/* =====================================================================
            TAB 6: MINE (我的 — 收藏片单 / 观看记录 / 多端互联)
            ===================================================================== */}
        {tab === 'mine' && (
          <div>
            <div className="px-10 pt-[72px]">
              <div className="inline-flex items-center gap-0.5 rounded-full border border-[var(--hairline)] bg-[var(--surface-elevated)] p-0.5 shadow-xs dark:bg-[var(--surface-subtle)]">
                {(
                  [
                    { id: 'library', label: '收藏片单' },
                    { id: 'records', label: '观看记录' },
                    { id: 'connect', label: '多端互联' },
                  ] as const
                ).map((sub) => (
                  <button
                    key={sub.id}
                    type="button"
                    onClick={() => setMineSubTab(sub.id)}
                    className={`h-8 rounded-full px-4 text-[13px] font-medium transition-colors ${
                      mineSubTab === sub.id
                        ? 'bg-[var(--thumb-bg)] font-semibold text-[var(--thumb-ink)] shadow-xs'
                        : 'text-[var(--ink-2)] hover:bg-[var(--soft-fill)] hover:text-[var(--ink-1)]'
                    }`}
                  >
                    {sub.label}
                  </button>
                ))}
              </div>
            </div>

            <div className="-mt-14">
              {mineSubTab === 'library' && (
                <DesktopLibraryTab
                  state={state}
                  onJumpSettingsAccounts={() => {
                    setSettingsSubTab('accounts');
                    setTab('settings');
                  }}
                />
              )}
              {mineSubTab === 'records' && <DesktopRecordsTab state={state} />}
              {mineSubTab === 'connect' && <DesktopConnectTab state={state} />}
            </div>
          </div>
        )}

        {/* TAB 7: SETTINGS */}
        {tab === 'settings' && (
          <DesktopSettingsTab
            key={settingsSubTab}
            state={state}
            initialSubTab={settingsSubTab}
          />
        )}
      </main>
    </div>
  );
}
