import { useEffect, useMemo, useState } from 'react';
import { motion } from 'motion/react';
import {
  Moon,
  Search,
  Settings,
  Sparkles,
  Sun,
} from 'lucide-react';
import { ART_URL } from '../../data/catalog';
import type { SharedIrisState } from '../../lib/appContext';
import {
  buildCrossChannelHeroSlides,
  shouldUseFullBleedHomeHero,
  type HomeHeroSlide,
} from '../../lib/homeLogic';
import { BangumiHubView } from '../shared/BangumiHubView';
import { CrossfadeBackdrop } from '../shared/CrossfadeStage';
import { DramaHubView, type DramaIndexPreset } from '../shared/DramaHubView';
import { EmptyLivePlaceholder } from '../shared/EmptyLivePlaceholder';
import { HomeAggregationHub } from '../shared/HomeAggregationHub';
import { OpticalBrandBackdrop } from '../shared/OpticalBrandBackdrop';
import {
  TvConnectTab,
  TvLibraryTab,
  TvRecordsTab,
  TvSearchScreen,
  TvSettingsTab,
  type TvSettingsGroupId,
} from './TvWorkspaceTabs';

type TvTab = 'home' | 'drama' | 'anime' | 'tv_live' | 'net_live' | 'mine' | 'settings';
type TvMineSubTab = 'library' | 'records' | 'connect';

interface TVAppProps {
  state: SharedIrisState;
  requestedSettingsGroup?: TvSettingsGroupId | null;
  onClearRequestedSettingsGroup?: () => void;
  requestedBangumiTag?: string | null;
  onClearRequestedBangumiTag?: () => void;
}

const TV_TABS: Array<{ id: TvTab; label: string }> = [
  { id: 'home', label: '放映室' },
  { id: 'drama', label: '追剧' },
  { id: 'anime', label: '追番' },
  { id: 'tv_live', label: '电视' },
  { id: 'net_live', label: '直播' },
  { id: 'mine', label: '我的' },
  { id: 'settings', label: '设置' },
];

export function TVApp({
  state,
  requestedSettingsGroup,
  onClearRequestedSettingsGroup,
  requestedBangumiTag,
  onClearRequestedBangumiTag,
}: TVAppProps) {
  const {
    titles,
    bangumiSubjects,
    theme,
    onToggleTheme,
    activeSite,
    favorites,
    onToggleFavorite,
    watchRecords,
    homeRecommendMode,
    onSetHomeRecommendMode,
    tmdbConfig,
    onOpenTmdbDetail,
    onOpenBangumiDetail,
    onOpenSearch,
    onPlayTitle,
    onOpenRepoModal,
    onNotify,
  } = state;

  const isDark = theme === 'dark';

  const [tab, setTab] = useState<TvTab>('home');
  const [mineSubTab, setMineSubTab] = useState<TvMineSubTab>('library');
  const [searchOpen, setSearchOpen] = useState(false);
  const [settingsGroup, setSettingsGroup] = useState<TvSettingsGroupId>('01');
  const [activeBangumiTag, setActiveBangumiTag] = useState<string | null>(null);
  const [dramaPreset, setDramaPreset] = useState<DramaIndexPreset | null>(null);

  useEffect(() => {
    if (requestedSettingsGroup) {
      setSettingsGroup(requestedSettingsGroup);
      setSearchOpen(false);
      setTab('settings');
      onClearRequestedSettingsGroup?.();
    }
  }, [requestedSettingsGroup, onClearRequestedSettingsGroup]);

  useEffect(() => {
    if (requestedBangumiTag) {
      setActiveBangumiTag(requestedBangumiTag);
      setSearchOpen(false);
      setTab('anime');
      onClearRequestedBangumiTag?.();
    }
  }, [requestedBangumiTag, onClearRequestedBangumiTag]);

  const initialHeroSlide = useMemo(
    () => buildCrossChannelHeroSlides(titles, bangumiSubjects, 1)[0] ?? null,
    [titles, bangumiSubjects]
  );
  const [activeHomeHero, setActiveHomeHero] = useState<HomeHeroSlide | null>(null);
  const backdropSlide = activeHomeHero ?? initialHeroSlide;

  const openTmdbSettings = () => {
    setSettingsGroup('01');
    setSearchOpen(false);
    setTab('settings');
  };

  const showDarkCinemaStage =
    !searchOpen &&
    tab === 'home' &&
    shouldUseFullBleedHomeHero(theme, homeRecommendMode, tmdbConfig.status);

  return (
    <div
      className={`relative flex h-full w-full flex-col overflow-hidden select-none transition-colors duration-300 ${
        isDark ? 'bg-[#07080d] text-white' : 'bg-[var(--app-bg)] text-[var(--ink-1)]'
      }`}
    >
      {/* Window-Level Full-Bleed Crossfade Cinema Backdrop (Dark Home) or Optical Brand Ring */}
      {showDarkCinemaStage && backdropSlide ? (
        <>
          <CrossfadeBackdrop
            src={ART_URL[backdropSlide.backdropKey] ?? ART_URL.bd_autumn}
            alt={backdropSlide.title}
            ambientHue={backdropSlide.ambientHue}
          />
          <div
            aria-hidden="true"
            className="pointer-events-none absolute inset-0 z-10"
            style={{ background: 'var(--veil-cinema-tv)' }}
          />
        </>
      ) : (
        <OpticalBrandBackdrop variant="workspace" forceDark={isDark} />
      )}

      {/* ANDROID TV 86px TOP CAPSULE DOCK (Theme-aware Light Porcelain / Dark Cinema) */}
      <header
        className={`relative z-30 flex h-[86px] shrink-0 items-center justify-between gap-6 px-14 pt-3 transition-colors ${
          !isDark ? 'border-b border-[var(--hairline)] bg-[var(--app-bg)]/88 backdrop-blur-xl' : ''
        }`}
      >
        {/* Left: 40×40 Crystal Icon + Irisoptic Wordmark */}
        <button
          type="button"
          onClick={() => {
            setSearchOpen(false);
            setTab('home');
          }}
          className="flex shrink-0 items-center gap-3 text-left"
        >
          <img
            src={isDark ? ART_URL.icon_dark : ART_URL.icon_light}
            alt="Irisoptic"
            referrerPolicy="no-referrer"
            className={`h-10 w-10 rounded-[10px] object-cover ring-1 ${
              isDark ? 'ring-white/18' : 'ring-black/10'
            }`}
          />
          <span
            className={`font-brand text-[24px] leading-none font-extrabold tracking-[-0.025em] ${
              isDark ? 'text-white' : 'text-[var(--ink-1)]'
            }`}
          >
            Irisoptic
          </span>
        </button>

        {/* Center: 48px Capsule with 7 Tabs & 3px Glowing PrismBar Underline */}
        <nav
          aria-label="电视端主导航"
          className={`flex h-12 items-center gap-6 rounded-full px-6 ${
            isDark
              ? 'surface-cinema-glass'
              : 'border border-[var(--hairline)] bg-[var(--surface-elevated)] shadow-[0_2px_10px_-4px_rgba(17,24,39,0.08)]'
          }`}
        >
          {TV_TABS.map((t) => {
            const active = !searchOpen && tab === t.id;
            return (
              <button
                key={t.id}
                type="button"
                onClick={() => {
                  setSearchOpen(false);
                  setTab(t.id);
                }}
                className={`relative flex h-full items-center whitespace-nowrap px-0.5 text-[15.5px] transition-colors ${
                  active
                    ? isDark
                      ? 'font-bold text-white'
                      : 'font-bold text-[var(--ink-1)]'
                    : isDark
                      ? 'font-medium text-white/68 hover:text-white'
                      : 'font-medium text-[var(--ink-3)] hover:text-[var(--ink-1)]'
                }`}
              >
                <span>{t.label}</span>
                {active && (
                  <motion.span
                    layoutId="tv-dock-prism-rule"
                    transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                    className="prism-underline absolute right-0 bottom-[6px] left-0 h-[3px]"
                  />
                )}
              </button>
            );
          })}
        </nav>

        {/* Right: 44×44 Theme Toggle + 44×44 Circular Search + 44px Active Site Latency Pill */}
        <div className="flex shrink-0 items-center gap-3">
          <button
            type="button"
            onClick={onToggleTheme}
            aria-label={isDark ? '切换至浅色陶瓷主题' : '切换至深色影院主题'}
            className={`flex h-11 w-11 items-center justify-center rounded-full transition-colors ${
              isDark
                ? 'btn-cinema-frosted text-white'
                : 'border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] text-[var(--ink-2)] hover:bg-[var(--surface-subtle)] hover:text-[var(--ink-1)]'
            }`}
          >
            {isDark ? <Sun className="h-5 w-5" /> : <Moon className="h-5 w-5" />}
          </button>

          <button
            type="button"
            onClick={() => setSearchOpen((v) => !v)}
            aria-label="打开电视端全站检索"
            className={`flex h-11 w-11 items-center justify-center rounded-full transition-colors ${
              searchOpen
                ? isDark
                  ? 'bg-white text-[#090a0e]'
                  : 'bg-[var(--ink-1)] text-white'
                : isDark
                  ? 'btn-cinema-frosted text-white'
                  : 'border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] text-[var(--ink-2)] hover:bg-[var(--surface-subtle)] hover:text-[var(--ink-1)]'
            }`}
          >
            <Search className="h-5 w-5" />
          </button>

          <button
            type="button"
            onClick={onOpenRepoModal}
            className={`flex h-11 items-center gap-2.5 rounded-full px-4 text-[14px] font-semibold transition-colors ${
              isDark
                ? 'btn-cinema-frosted text-white'
                : 'border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] text-[var(--ink-1)] hover:bg-[var(--surface-subtle)]'
            }`}
          >
            <span
              className={`h-2 w-2 rounded-full ${
                activeSite.st === 'ok' ? 'bg-[#34d399]' : 'bg-[#fbbf24]'
              }`}
            />
            <span className="max-w-[140px] truncate">{activeSite.name}</span>
            <span
              className={`font-tech text-[12.5px] ${
                isDark ? 'text-[#6ccff6]' : 'text-[var(--accent)]'
              }`}
            >
              {activeSite.ms}ms
            </span>
          </button>
        </div>
      </header>

      {/* Main Content Stage */}
      <main className="relative z-20 min-h-0 flex-1 overflow-hidden">
        {searchOpen ? (
          <TvSearchScreen state={state} onBack={() => setSearchOpen(false)} />
        ) : tab === 'home' ? (
          <div className="thin-scrollbar h-full overflow-y-auto pb-16">
            {homeRecommendMode === 'off' ? (
              <div className="flex h-full items-center justify-center px-14">
                <div
                  className={`max-w-2xl rounded-[26px] p-10 text-center ${
                    isDark ? 'surface-cinema-glass' : 'surface-glass'
                  }`}
                >
                  <Sparkles
                    className={`mx-auto h-11 w-11 ${
                      isDark ? 'text-[#6ccff6]' : 'text-[var(--accent)]'
                    }`}
                  />
                  <h1 className="mt-4 text-[28px] font-bold">首页推荐已关闭</h1>
                  <p className={`mt-2 text-[15px] ${isDark ? 'text-white/65' : 'text-[var(--ink-3)]'}`}>
                    您已选择关闭 TMDB 放映室首页推荐。可使用右上角全站检索、前往追剧/追番频道或随时重新开启。
                  </p>
                  <div className="mt-6 flex justify-center gap-3">
                    <button
                      type="button"
                      onClick={() => onSetHomeRecommendMode('tmdb')}
                      className={`h-12 rounded-full px-7 text-[15.5px] font-bold ${
                        isDark ? 'prism-focus-cta' : 'btn-primary-ui'
                      }`}
                    >
                      重新开启 TMDB 放映室
                    </button>
                    <button
                      type="button"
                      onClick={() => setSearchOpen(true)}
                      className={`h-12 rounded-full px-6 text-[15px] font-semibold ${
                        isDark ? 'btn-cinema-frosted' : 'btn-ui-subtle'
                      }`}
                    >
                      前往全站检索
                    </button>
                  </div>
                </div>
              </div>
            ) : tmdbConfig.status === 'missing' ? (
              <div className="flex h-full items-center justify-center px-14">
                <div
                  className={`max-w-2xl rounded-[26px] p-10 text-center ${
                    isDark ? 'surface-cinema-glass' : 'surface-glass'
                  }`}
                >
                  <Settings className="mx-auto h-11 w-11 text-[#fbbf24]" />
                  <h1 className="mt-4 text-[28px] font-bold">尚未配置 TMDB API Key</h1>
                  <p className={`mt-2 text-[15px] ${isDark ? 'text-white/65' : 'text-[var(--ink-3)]'}`}>
                    在「设置 → 01 多仓与站源」中填写 TMDB Key 后即可激活放映室海报墙、热门趋势与完整影片档案。
                  </p>
                  <div className="mt-6 flex justify-center gap-3">
                    <button
                      type="button"
                      onClick={openTmdbSettings}
                      className={`h-12 rounded-full px-7 text-[15.5px] font-bold ${
                        isDark ? 'prism-focus-cta' : 'btn-primary-ui'
                      }`}
                    >
                      前往配置 TMDB Key
                    </button>
                    <button
                      type="button"
                      onClick={() => setSearchOpen(true)}
                      className={`h-12 rounded-full px-6 text-[15px] font-semibold ${
                        isDark ? 'btn-cinema-frosted' : 'btn-ui-subtle'
                      }`}
                    >
                      直接搜全站片源
                    </button>
                  </div>
                </div>
              </div>
            ) : (
              <HomeAggregationHub
                platform="tv"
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
                onActiveHeroChange={setActiveHomeHero}
              />
            )}
          </div>
        ) : tab === 'drama' ? (
          /* TV TMDB 追剧 — 聚合发现频道 + 全量索引 */
          <div className="thin-scrollbar h-full overflow-y-auto">
            <DramaHubView
              titles={titles}
              platform="tv"
              theme={theme}
              favorites={favorites}
              onToggleFavorite={onToggleFavorite}
              onSearchSources={onOpenSearch}
              onSelectTitle={onOpenTmdbDetail}
              requestedPreset={dramaPreset}
              onClearRequestedPreset={() => setDramaPreset(null)}
            />
          </div>
        ) : tab === 'anime' ? (
          <div className="thin-scrollbar h-full overflow-y-auto">
            <BangumiHubView
              subjects={bangumiSubjects}
              platform="tv"
              theme={theme}
              favorites={favorites}
              onToggleFavorite={onToggleFavorite}
              onSearchSources={onOpenSearch}
              onNotify={onNotify}
              requestedTag={activeBangumiTag}
              onClearRequestedTag={() => setActiveBangumiTag(null)}
              onSelectSubject={onOpenBangumiDetail}
            />
          </div>
        ) : tab === 'tv_live' ? (
          <EmptyLivePlaceholder kind="tv" platform="tv" theme={theme} />
        ) : tab === 'net_live' ? (
          <EmptyLivePlaceholder kind="net" platform="tv" theme={theme} />
        ) : tab === 'mine' ? (
          <div className="flex h-full flex-col overflow-hidden">
            <div className="shrink-0 px-14 pt-3 pb-1">
              <div
                className={`inline-flex items-center gap-1 rounded-full border p-1 backdrop-blur-md ${
                  isDark
                    ? 'border-white/14 bg-white/[0.06]'
                    : 'border-[var(--hairline)] bg-[var(--surface-elevated)] shadow-xs'
                }`}
              >
                {(
                  [
                    { id: 'library', label: '收藏片单' },
                    { id: 'records', label: '观看记录' },
                    { id: 'connect', label: '多端连接' },
                  ] as const
                ).map((sub) => (
                  <button
                    key={sub.id}
                    type="button"
                    onClick={() => setMineSubTab(sub.id)}
                    className={`h-9 rounded-full px-5 text-[14px] font-semibold transition-colors ${
                      mineSubTab === sub.id
                        ? isDark
                          ? 'bg-white text-[#090a0e] shadow-xs'
                          : 'bg-[var(--thumb-bg)] text-[var(--thumb-ink)] shadow-xs'
                        : isDark
                          ? 'text-white/70 hover:bg-white/10 hover:text-white'
                          : 'text-[var(--ink-2)] hover:bg-[var(--soft-fill)] hover:text-[var(--ink-1)]'
                    }`}
                  >
                    {sub.label}
                  </button>
                ))}
              </div>
            </div>
            <div className="min-h-0 flex-1 overflow-hidden">
              {mineSubTab === 'library' ? (
                <TvLibraryTab state={state} />
              ) : mineSubTab === 'records' ? (
                <TvRecordsTab state={state} />
              ) : (
                <TvConnectTab state={state} />
              )}
            </div>
          </div>
        ) : (
          <TvSettingsTab
            state={state}
            activeGroup={settingsGroup}
            onSelectGroup={setSettingsGroup}
          />
        )}
      </main>
    </div>
  );
}
