import { useEffect, useState } from 'react';
import { motion } from 'motion/react';
import {
  ChevronLeft,
  Film,
  Home,
  Moon,
  Search,
  Settings,
  Sparkles,
  Sun,
  Tv,
  User,
  Wifi,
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
  PhoneMineTab,
  PhoneSearchTab,
  type PhoneMineSubTab,
} from './PhoneWorkspaceTabs';

type PhoneTab = 'home' | 'drama' | 'anime' | 'live' | 'mine';

interface PhoneAppProps {
  state: SharedIrisState;
  requestedMineTab?: PhoneMineSubTab | null;
  onClearRequestedMineTab?: () => void;
  requestedBangumiTag?: string | null;
  onClearRequestedBangumiTag?: () => void;
}

const PHONE_TABS: Array<{ id: PhoneTab; label: string; icon: typeof Home }> = [
  { id: 'home', label: '放映室', icon: Home },
  { id: 'drama', label: '追剧', icon: Film },
  { id: 'anime', label: '追番', icon: Sparkles },
  { id: 'live', label: '直播', icon: Tv },
  { id: 'mine', label: '我的', icon: User },
];

export function PhoneApp({
  state,
  requestedMineTab,
  onClearRequestedMineTab,
  requestedBangumiTag,
  onClearRequestedBangumiTag,
}: PhoneAppProps) {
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
    onNotify,
  } = state;

  const [tab, setTab] = useState<PhoneTab>('home');
  const [searchOpen, setSearchOpen] = useState(false);
  const [liveSubKind, setLiveSubKind] = useState<'tv' | 'net'>('tv');
  const [mineSubTab, setMineSubTab] = useState<PhoneMineSubTab>('fav');
  const [activeBangumiTag, setActiveBangumiTag] = useState<string | null>(null);
  const [dramaPreset, setDramaPreset] = useState<DramaIndexPreset | null>(null);

  useEffect(() => {
    if (requestedMineTab) {
      setMineSubTab(requestedMineTab);
      setSearchOpen(false);
      setTab('mine');
      onClearRequestedMineTab?.();
    }
  }, [requestedMineTab, onClearRequestedMineTab]);

  useEffect(() => {
    if (requestedBangumiTag) {
      setActiveBangumiTag(requestedBangumiTag);
      setSearchOpen(false);
      setTab('anime');
      onClearRequestedBangumiTag?.();
    }
  }, [requestedBangumiTag, onClearRequestedBangumiTag]);

  const isDarkFullBleedHome =
    !searchOpen &&
    tab === 'home' &&
    shouldUseFullBleedHomeHero(theme, homeRecommendMode, tmdbConfig.status);

  return (
    <div className="relative flex h-full w-full flex-col overflow-hidden bg-[var(--app-bg)] text-[var(--ink-1)] select-none">
      <OpticalBrandBackdrop variant="workspace" />

      {/* Native Phone Status Bar */}
      <div
        className={`pointer-events-none absolute top-0 right-0 left-0 z-40 flex h-10 items-center justify-between px-6 text-[11.5px] font-semibold ${
          isDarkFullBleedHome ? 'text-white' : 'text-[var(--ink-1)]'
        }`}
      >
        <span className="font-tech">9:41</span>
        <div className="h-[20px] w-[88px] rounded-full bg-black" />
        <div className="flex items-center gap-1.5">
          <Wifi className="h-3 w-3" />
          <span className="font-tech">5G</span>
        </div>
      </div>

      {/* Active Tab Content */}
      <main className="relative z-20 min-h-0 flex-1 overflow-hidden">
        {searchOpen ? (
          <div className="relative flex h-full flex-col overflow-hidden">
            <div className="flex items-center gap-2 px-4 pt-11 pb-1">
              <button
                type="button"
                onClick={() => setSearchOpen(false)}
                className="btn-ui-subtle flex h-8 items-center gap-1 rounded-full px-3 text-[12px] font-semibold"
              >
                <ChevronLeft className="h-3.5 w-3.5" />
                <span>返回</span>
              </button>
              <span className="text-[13px] font-bold">全站聚合搜索</span>
            </div>
            <div className="-mt-8 min-h-0 flex-1 overflow-hidden">
              <PhoneSearchTab state={state} />
            </div>
          </div>
        ) : tab === 'home' && (
          <div className="no-scrollbar h-full overflow-y-auto pb-24">
            {homeRecommendMode === 'off' ? (
              <div className="flex h-full flex-col items-center justify-center px-6 pt-12 text-center">
                <div className="surface-glass w-full rounded-[22px] p-6">
                  <Sparkles className="mx-auto h-9 w-9 text-[var(--accent)]" />
                  <h2 className="mt-3 text-[18px] font-bold">首页推荐已关闭</h2>
                  <p className="mt-1.5 text-[12.5px] text-[var(--ink-3)]">
                    您已选择极简模式，可打开搜索全站找片或重新启用 TMDB 放映室。
                  </p>
                  <div className="mt-5 flex flex-col gap-2">
                    <button
                      type="button"
                      onClick={() => onSetHomeRecommendMode('tmdb')}
                      className="btn-primary-ui h-10 rounded-full text-[13px] font-semibold"
                    >
                      开启 TMDB 放映室
                    </button>
                    <button
                      type="button"
                      onClick={() => setSearchOpen(true)}
                      className="btn-ui-subtle h-10 rounded-full text-[13px] font-semibold"
                    >
                      前往聚合搜索
                    </button>
                  </div>
                </div>
              </div>
            ) : tmdbConfig.status === 'missing' ? (
              <div className="flex h-full flex-col items-center justify-center px-6 pt-12 text-center">
                <div className="surface-glass w-full rounded-[22px] p-6">
                  <Settings className="mx-auto h-9 w-9 text-[var(--warn)]" />
                  <h2 className="mt-3 text-[18px] font-bold">尚未配置 TMDB API Key</h2>
                  <p className="mt-1.5 text-[12.5px] text-[var(--ink-3)]">
                    请在「我的 → 设置」中配置 TMDB API Key 后刷新放映室海报墙。
                  </p>
                  <button
                    type="button"
                    onClick={() => {
                      setMineSubTab('settings');
                      setTab('mine');
                    }}
                    className="btn-primary-ui mt-5 h-10 w-full rounded-full text-[13px] font-semibold"
                  >
                    前往配置 TMDB Key
                  </button>
                </div>
              </div>
            ) : (
              <>
                {/* Light Porcelain Top Bar above Framed Rounded-Card Hero */}
                {theme === 'light' && (
                  <header className="sticky top-0 z-30 flex items-center justify-between gap-2 border-b border-[var(--hairline)] bg-[var(--app-bg)]/94 px-4 pt-11 pb-2.5 backdrop-blur-xl">
                    <div className="flex items-center gap-2">
                      <img
                        src={ART_URL.icon_light}
                        alt="Irisoptic"
                        referrerPolicy="no-referrer"
                        className="h-7 w-7 rounded-[7px] object-cover ring-1 ring-black/10"
                      />
                      <span className="font-brand text-[16px] font-extrabold tracking-[-0.025em] text-[var(--ink-1)]">
                        Irisoptic
                      </span>
                    </div>

                    <div className="flex items-center gap-1.5">
                      <button
                        type="button"
                        onClick={onToggleTheme}
                        aria-label="切换浅色深色主题"
                        className="flex h-9 w-9 items-center justify-center rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] text-[var(--ink-2)]"
                      >
                        <Moon className="h-3.5 w-3.5" />
                      </button>
                      <button
                        type="button"
                        onClick={() => setSearchOpen(true)}
                        aria-label="打开搜索"
                        className="flex h-9 w-9 items-center justify-center rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] text-[var(--ink-2)]"
                      >
                        <Search className="h-3.5 w-3.5" />
                      </button>
                      <button
                        type="button"
                        onClick={onOpenRepoModal}
                        className="flex h-9 items-center gap-1.5 rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-2.5 text-[11px] font-semibold text-[var(--ink-1)]"
                      >
                        <span
                          className={`h-1.5 w-1.5 rounded-full ${
                            activeSite.st === 'ok' ? 'bg-[#10b981]' : 'bg-[#f59e0b]'
                          }`}
                        />
                        <span className="max-w-[68px] truncate">{activeSite.name}</span>
                      </button>
                    </div>
                  </header>
                )}

                <HomeAggregationHub
                  platform="phone"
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
                  onNavigateNetLive={() => {
                    setLiveSubKind('net');
                    setTab('live');
                  }}
                  onNavigateRecords={() => {
                    setMineSubTab('history');
                    setTab('mine');
                  }}
                  onNavigateWatchlist={() => {
                    setMineSubTab('fav');
                    setTab('mine');
                  }}
                  onSelectLiveRoom={(room) => {
                    onNotify(`「${room.platformLabel} · ${room.streamerName}」直播流待接入，已进入网络直播`);
                    setLiveSubKind('net');
                    setTab('live');
                  }}
                  onNotify={onNotify}
                  phoneDarkHeroHeader={
                    <div className="flex items-center justify-between gap-2">
                      <div className="flex items-center gap-2">
                        <img
                          src={ART_URL.icon_dark}
                          alt="Irisoptic"
                          referrerPolicy="no-referrer"
                          className="h-7 w-7 rounded-[7px] object-cover ring-1 ring-white/25"
                        />
                        <span className="font-brand text-[16px] font-extrabold tracking-[-0.025em] text-white">
                          Irisoptic
                        </span>
                      </div>

                      <div className="flex items-center gap-1.5">
                        <button
                          type="button"
                          onClick={onToggleTheme}
                          aria-label="切换浅色深色主题"
                          className="btn-cinema-frosted flex h-9 w-9 items-center justify-center rounded-full"
                        >
                          <Sun className="h-3.5 w-3.5" />
                        </button>
                        <button
                          type="button"
                          onClick={() => setSearchOpen(true)}
                          aria-label="打开搜索"
                          className="btn-cinema-frosted flex h-9 w-9 items-center justify-center rounded-full"
                        >
                          <Search className="h-3.5 w-3.5" />
                        </button>
                        <button
                          type="button"
                          onClick={onOpenRepoModal}
                          className="btn-cinema-frosted flex h-9 items-center gap-1.5 rounded-full px-2.5 text-[11px] font-semibold"
                        >
                          <span
                            className={`h-1.5 w-1.5 rounded-full ${
                              activeSite.st === 'ok' ? 'bg-[#34d399]' : 'bg-[#fbbf24]'
                            }`}
                          />
                          <span className="max-w-[68px] truncate">{activeSite.name}</span>
                        </button>
                      </div>
                    </div>
                  }
                />
              </>
            )}
          </div>
        )}

        {/* Drama Tab (追剧 — TMDB 聚合发现频道 + 全量索引) */}
        {!searchOpen && tab === 'drama' && (
          <div className="no-scrollbar h-full overflow-y-auto">
            <DramaHubView
              titles={titles}
              platform="phone"
              theme={theme}
              favorites={favorites}
              onToggleFavorite={onToggleFavorite}
              onSearchSources={onOpenSearch}
              onSelectTitle={onOpenTmdbDetail}
              requestedPreset={dramaPreset}
              onClearRequestedPreset={() => setDramaPreset(null)}
            />
          </div>
        )}

        {/* Anime Tab (追番 — Bangumi 每日放送 + 番剧索引) */}
        {!searchOpen && tab === 'anime' && (
          <div className="no-scrollbar h-full overflow-y-auto">
            <BangumiHubView
              subjects={bangumiSubjects}
              platform="phone"
              theme={theme}
              favorites={favorites}
              onToggleFavorite={onToggleFavorite}
              onSearchSources={onOpenSearch}
              onNotify={state.onNotify}
              requestedTag={activeBangumiTag}
              onClearRequestedTag={() => setActiveBangumiTag(null)}
              onSelectSubject={onOpenBangumiDetail}
            />
          </div>
        )}

        {/* Live Tab (电视 / 网络直播 双分段占位) */}
        {!searchOpen && tab === 'live' && (
          <div className="flex h-full flex-col overflow-hidden pt-11">
            <div className="flex justify-center px-4 pt-2">
              <div className="inline-flex items-center gap-0.5 rounded-full border border-[var(--hairline)] bg-[var(--surface-elevated)] p-0.5 shadow-xs dark:bg-[var(--surface-subtle)]">
                {(
                  [
                    { id: 'tv', label: '电视' },
                    { id: 'net', label: '网络直播' },
                  ] as const
                ).map((sub) => (
                  <button
                    key={sub.id}
                    type="button"
                    onClick={() => setLiveSubKind(sub.id)}
                    className={`h-8 rounded-full px-5 text-[12.5px] font-medium transition-colors ${
                      liveSubKind === sub.id
                        ? 'bg-[var(--thumb-bg)] font-semibold text-[var(--thumb-ink)] shadow-xs'
                        : 'text-[var(--ink-2)]'
                    }`}
                  >
                    {sub.label}
                  </button>
                ))}
              </div>
            </div>
            <div className="min-h-0 flex-1">
              <EmptyLivePlaceholder kind={liveSubKind} platform="phone" theme={theme} />
            </div>
          </div>
        )}

        {!searchOpen && tab === 'mine' && (
          <PhoneMineTab
            state={state}
            subTab={mineSubTab}
            onSelectSubTab={setMineSubTab}
          />
        )}
      </main>

      {/* 1:1 Floating Liquid-Glass 5-Tab Bottom Dock (放映室 · 追剧 · 追番 · 直播 · 我的) */}
      <nav
        aria-label="手机端底部导航"
        className="pointer-events-none absolute right-3 bottom-3.5 left-3 z-30 flex justify-center"
      >
        <div className="phone-liquid-dock pointer-events-auto grid w-full grid-cols-5 items-center rounded-full px-1.5 py-1.5">
          {PHONE_TABS.map((t) => {
            const Icon = t.icon;
            const active = !searchOpen && tab === t.id;
            return (
              <button
                key={t.id}
                type="button"
                onClick={() => {
                  setSearchOpen(false);
                  setTab(t.id);
                }}
                className={`relative flex flex-col items-center justify-center gap-0.5 rounded-full py-1.5 transition-colors ${
                  active ? 'text-[var(--accent)]' : 'text-[var(--ink-3)]'
                }`}
              >
                {active && (
                  <motion.span
                    layoutId="phone-dock-pill"
                    transition={{ type: 'spring', stiffness: 480, damping: 36 }}
                    className="phone-dock-active-pill absolute inset-0 rounded-full"
                  />
                )}
                <Icon className="relative z-10 h-4.5 w-4.5" />
                <span className="relative z-10 text-[10px] font-semibold">{t.label}</span>
              </button>
            );
          })}
        </div>
      </nav>
    </div>
  );
}
