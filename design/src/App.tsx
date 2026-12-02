import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  ART_URL,
  INITIAL_REPOS,
  INITIAL_SETTINGS,
  INITIAL_SITES,
  TITLES,
  type LiveChannel,
  type SettingGroup,
} from './data/catalog';
import {
  computeStageScale,
  runSiteLatencyBenchmark,
  type SiteItem,
  type TitleItem,
} from './lib/tvboxLogic';
import { StageBar, type PlatformId, type ThemeMode } from './components/StageBar';
import { TVApp } from './components/tv/TVApp';
import { PhoneApp } from './components/phone/PhoneApp';
import { DesktopApp } from './components/desktop/DesktopApp';
import { AvantGardePlayer, type PlayerTarget } from './components/player/AvantGardePlayer';
import { RepoSiteOverlay, SpotlightOverlay } from './components/overlays/GlassOverlays';
import {
  MultiSiteSearchPage,
  type AggregationTarget,
} from './components/overlays/MultiSiteSearchPage';
import { TitleDetailPage, type DossierTarget } from './components/overlays/TitleDetailPage';
import { SplashScreen } from './components/shared/SplashScreen';

const HOME_PRELOAD_ASSETS: string[] = [
  ART_URL.icon_dark,
  ART_URL.icon_light,
  ART_URL.brand_dark,
  ART_URL.brand_light,
  ART_URL.bd_autumn,
  ART_URL.bd_polar,
  ART_URL.bd_shanghai,
  ART_URL.w_ocean,
  ART_URL.p_autumn,
  ART_URL.p_arctic,
  ART_URL.p_shanghai,
  ART_URL.p_ocean,
  ART_URL.p_bamboo,
  ART_URL.p_palace,
];

const FRAME_SPECS: Record<PlatformId, { w: number; h: number; radius: string }> = {
  tv: { w: 1920, h: 1080, radius: '14px' },
  phone: { w: 393, h: 852, radius: '42px' },
  desktop: { w: 1440, h: 900, radius: '16px' },
};

export default function App() {
  const [platform, setPlatform] = useState<PlatformId>('tv');
  const [theme, setTheme] = useState<ThemeMode>('dark');
  const [slowMotion, setSlowMotion] = useState(false);
  const [fillMode, setFillMode] = useState(false);

  const [activeRepoId, setActiveRepoId] = useState(INITIAL_REPOS[0].id);
  const [sites, setSites] = useState<SiteItem[]>(INITIAL_SITES);
  const [benchmarkSeed, setBenchmarkSeed] = useState(0);
  const [benchmarking, setBenchmarking] = useState(false);

  const [favorites, setFavorites] = useState<Set<string>>(
    () => new Set(['autumn', 'polar', 'ocean'])
  );
  const [settings, setSettings] = useState<SettingGroup[]>(INITIAL_SETTINGS);

  const [aggregationTarget, setAggregationTarget] = useState<AggregationTarget | null>(null);
  const [dossierTarget, setDossierTarget] = useState<DossierTarget | null>(null);
  const [playerTarget, setPlayerTarget] = useState<PlayerTarget | null>(null);
  const [phonePlayerOrientation, setPhonePlayerOrientation] = useState<'landscape' | 'portrait'>('landscape');
  const [repoModalOpen, setRepoModalOpen] = useState(false);
  const [spotlightOpen, setSpotlightOpen] = useState(false);
  const [splashVisible, setSplashVisible] = useState(true);
  const [splashKey, setSplashKey] = useState(0);
  const [toast, setToast] = useState<string | null>(null);

  const stageRef = useRef<HTMLDivElement | null>(null);
  const [stageSize, setStageSize] = useState({ w: 1400, h: 800 });
  const toastTimerRef = useRef<number | null>(null);

  // Sync Tailwind dark class on <html>
  useEffect(() => {
    const root = document.documentElement;
    if (theme === 'dark') {
      root.classList.add('dark');
    } else {
      root.classList.remove('dark');
    }
  }, [theme]);

  // Measure available stage area for seamless scaling
  useEffect(() => {
    const updateSize = () => {
      if (stageRef.current) {
        setStageSize({
          w: stageRef.current.clientWidth,
          h: stageRef.current.clientHeight,
        });
      }
    };
    updateSize();
    window.addEventListener('resize', updateSize);
    return () => window.removeEventListener('resize', updateSize);
  }, []);

  // Global keyboard shortcuts (Ctrl+K for Spotlight, Esc for overlays)
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setSpotlightOpen((v) => !v);
      } else if (e.key === 'Escape' && !playerTarget) {
        if (spotlightOpen) setSpotlightOpen(false);
        else if (repoModalOpen) setRepoModalOpen(false);
        else if (dossierTarget) setDossierTarget(null);
        else if (aggregationTarget) setAggregationTarget(null);
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [playerTarget, spotlightOpen, repoModalOpen, dossierTarget, aggregationTarget]);

  const notify = useCallback((msg: string) => {
    setToast(msg);
    if (toastTimerRef.current) window.clearTimeout(toastTimerRef.current);
    toastTimerRef.current = window.setTimeout(() => setToast(null), 2600);
  }, []);

  const activeRepo = useMemo(
    () => INITIAL_REPOS.find((r) => r.id === activeRepoId) ?? INITIAL_REPOS[0],
    [activeRepoId]
  );

  const activeSite = useMemo(
    () => sites.find((s) => s.on) ?? sites[0],
    [sites]
  );

  const handleSelectRepo = useCallback(
    (id: string) => {
      setActiveRepoId(id);
      const found = INITIAL_REPOS.find((r) => r.id === id);
      if (found) notify(`已切换多仓：${found.name} · ${found.line}`);
    },
    [notify]
  );

  const handleSelectSite = useCallback(
    (id: string) => {
      setSites((prev) => prev.map((s) => ({ ...s, on: s.id === id })));
      const found = sites.find((s) => s.id === id);
      if (found) notify(`默认点播站源已切换为 ${found.name}`);
    },
    [sites, notify]
  );

  const handleBenchmark = useCallback(() => {
    setBenchmarking(true);
    window.setTimeout(() => {
      const nextSeed = benchmarkSeed + 1;
      setBenchmarkSeed(nextSeed);
      setSites((prev) => runSiteLatencyBenchmark(prev, nextSeed));
      setBenchmarking(false);
      notify('全站测速完成，已更新实时延迟');
    }, 420);
  }, [benchmarkSeed, notify]);

  const handleToggleFavorite = useCallback(
    (id: string) => {
      const title = TITLES.find((t) => t.id === id);
      setFavorites((prev) => {
        const next = new Set(prev);
        if (next.has(id)) {
          next.delete(id);
          if (title) notify(`已将《${title.t}》移出片单`);
        } else {
          next.add(id);
          if (title) notify(`已将《${title.t}》加入片单`);
        }
        return next;
      });
    },
    [notify]
  );

  const handleOpenTitleSearch = useCallback((title: TitleItem) => {
    setAggregationTarget({ query: title.t, anchorTitle: title });
  }, []);

  const handleOpenKeywordSearch = useCallback((query: string) => {
    setAggregationTarget({ query, anchorTitle: null });
  }, []);

  const handlePlayTitle = useCallback(
    (title: TitleItem, episode?: number, routeLabel?: string) => {
      setDossierTarget(null);
      setAggregationTarget(null);
      setPhonePlayerOrientation('landscape');
      setPlayerTarget({
        mode: 'vod',
        title,
        episode: episode ?? title.ep ?? 1,
        videoOrientation: 'landscape',
      });
      if (routeLabel) {
        notify(`已连接 ${routeLabel}`);
      }
    },
    [notify]
  );

  const handlePlayChannel = useCallback((channel: LiveChannel) => {
    setDossierTarget(null);
    setAggregationTarget(null);
    setPhonePlayerOrientation('landscape');
    setPlayerTarget({
      mode: 'live',
      channel,
      videoOrientation: 'landscape',
    });
  }, []);

  const handleReplaySplash = useCallback(() => {
    setPlayerTarget(null);
    setDossierTarget(null);
    setAggregationTarget(null);
    setRepoModalOpen(false);
    setSpotlightOpen(false);
    setSplashKey((k) => k + 1);
    setSplashVisible(true);
  }, []);

  const handleCycleSetting = useCallback(
    (groupKey: string, itemId: string) => {
      setSettings((prev) =>
        prev.map((g) => {
          if (g.k !== groupKey) return g;
          return {
            ...g,
            items: g.items.map((item) => {
              if (item.id !== itemId || !item.opts || item.opts.length < 2) return item;
              const idx = item.opts.indexOf(item.v ?? '');
              const nextVal = item.opts[(idx + 1) % item.opts.length];
              notify(`${item.t}：${nextVal}`);
              return { ...item, v: nextVal };
            }),
          };
        })
      );
    },
    [notify]
  );

  const handleToggleSetting = useCallback(
    (groupKey: string, itemId: string) => {
      setSettings((prev) =>
        prev.map((g) => {
          if (g.k !== groupKey) return g;
          return {
            ...g,
            items: g.items.map((item) => {
              if (item.id !== itemId) return item;
              const nextOn = !item.on;
              notify(`${item.t}：${nextOn ? '已开启' : '已关闭'}`);
              return { ...item, on: nextOn };
            }),
          };
        })
      );
    },
    [notify]
  );

  const handleSetTheme = useCallback(
    (next: ThemeMode) => {
      setTheme((prev) => {
        if (prev === next) return prev;
        notify(next === 'light' ? '已切换至浅色陶瓷主题' : '已切换至深色影院主题');
        return next;
      });
    },
    [notify]
  );

  const handleToggleTheme = useCallback(() => {
    setTheme((prev) => {
      const next: ThemeMode = prev === 'dark' ? 'light' : 'dark';
      notify(next === 'light' ? '已切换至浅色陶瓷主题' : '已切换至深色影院主题');
      return next;
    });
  }, [notify]);

  const isPhoneLandscapePlayer =
    platform === 'phone' && Boolean(playerTarget) && phonePlayerOrientation === 'landscape';
  const spec = isPhoneLandscapePlayer
    ? { w: 852, h: 393, radius: '34px' }
    : FRAME_SPECS[platform];
  const scale = computeStageScale(
    stageSize.w,
    stageSize.h,
    spec.w,
    spec.h,
    fillMode,
    platform === 'phone' && !isPhoneLandscapePlayer ? 32 : 44,
    24
  );

  return (
    <div
      className={`relative flex h-screen w-screen flex-col overflow-hidden bg-[var(--canvas-bg)] text-[var(--ink-1)] transition-colors duration-300 ${
        slowMotion ? 'slow-motion' : ''
      }`}
    >
      {/* Clean Architectural Studio Drafting Grid Stage */}
      <div
        aria-hidden="true"
        className="studio-drafting-grid pointer-events-none absolute inset-0 opacity-55 dark:opacity-35"
      />

      {/* Top Architectural Prototype Switcher Bar */}
      <StageBar
        platform={platform}
        onPlatformChange={(p) => {
          setPlatform(p);
          setDossierTarget(null);
          setAggregationTarget(null);
        }}
        theme={theme}
        onToggleTheme={handleToggleTheme}
        slowMotion={slowMotion}
        onToggleSlowMotion={() => setSlowMotion((v) => !v)}
        fillMode={fillMode}
        onToggleFillMode={() => setFillMode((v) => !v)}
        onReplaySplash={handleReplaySplash}
        playerOpen={Boolean(playerTarget)}
        onQuickPlay={() => {
          if (playerTarget) {
            setPlayerTarget(null);
          } else {
            handlePlayTitle(TITLES[0], TITLES[0].ep ?? 8);
          }
        }}
      />

      {/* Scaled Precision Device Frame Stage */}
      <div
        ref={stageRef}
        className="relative flex flex-1 items-center justify-center overflow-hidden p-3"
      >
        <div
          style={{
            width: spec.w * scale,
            height: spec.h * scale,
          }}
          className="relative flex items-center justify-center transition-[width,height] duration-300"
        >
          <div
            style={{
              width: spec.w,
              height: spec.h,
              borderRadius: spec.radius,
              transform: `scale(${scale}) translateZ(0)`,
              transformOrigin: 'center center',
              boxShadow:
                theme === 'dark'
                  ? '0 40px 104px -20px rgba(0,0,0,0.92), 0 0 0 1px rgba(244,243,238,0.14)'
                  : '0 32px 84px -22px rgba(18,18,16,0.20), 0 0 0 1px rgba(18,18,16,0.14)',
            }}
            className="relative shrink-0 overflow-hidden bg-[var(--app-bg)] transition-[width,height,border-radius,transform,box-shadow] duration-500 ease-[cubic-bezier(0.16,1,0.3,1)]"
          >
            <motion.div
              key={platform}
              initial={{ opacity: 0.01 }}
              animate={{ opacity: 1 }}
              transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
              className="h-full w-full"
            >
              {platform === 'tv' && (
                <TVApp
                  titles={TITLES}
                  theme={theme}
                  onToggleTheme={handleToggleTheme}
                  onSetTheme={handleSetTheme}
                  activeRepoName={`${activeRepo.name} · ${activeRepo.line}`}
                  activeSite={activeSite}
                  favorites={favorites}
                  settings={settings}
                  onToggleFavorite={handleToggleFavorite}
                  onPlayTitle={handlePlayTitle}
                  onPlayChannel={handlePlayChannel}
                  onInspectTitle={handleOpenTitleSearch}
                  onOpenRepoModal={() => setRepoModalOpen(true)}
                  onCycleSetting={handleCycleSetting}
                  onToggleSetting={handleToggleSetting}
                  onNotify={notify}
                />
              )}

              {platform === 'phone' && (
                <PhoneApp
                  titles={TITLES}
                  theme={theme}
                  onToggleTheme={handleToggleTheme}
                  onSetTheme={handleSetTheme}
                  activeRepoName={activeRepo.name}
                  activeSite={activeSite}
                  favorites={favorites}
                  settings={settings}
                  onToggleFavorite={handleToggleFavorite}
                  onPlayTitle={handlePlayTitle}
                  onPlayChannel={handlePlayChannel}
                  onInspectTitle={handleOpenTitleSearch}
                  onOpenRepoModal={() => setRepoModalOpen(true)}
                  onToggleSetting={handleToggleSetting}
                  onNotify={notify}
                />
              )}

              {platform === 'desktop' && (
                <DesktopApp
                  titles={TITLES}
                  theme={theme}
                  onToggleTheme={handleToggleTheme}
                  onSetTheme={handleSetTheme}
                  activeRepoName={`${activeRepo.name} · ${activeRepo.line}`}
                  activeSite={activeSite}
                  favorites={favorites}
                  settings={settings}
                  onToggleFavorite={handleToggleFavorite}
                  onPlayTitle={handlePlayTitle}
                  onPlayChannel={handlePlayChannel}
                  onInspectTitle={handleOpenTitleSearch}
                  onOpenRepoModal={() => setRepoModalOpen(true)}
                  onOpenSpotlight={() => setSpotlightOpen(true)}
                  onCycleSetting={handleCycleSetting}
                  onToggleSetting={handleToggleSetting}
                  onNotify={notify}
                />
              )}
            </motion.div>

            {/* Full-Bleed Multi-Site Concurrent Aggregation Search Results Page */}
            <MultiSiteSearchPage
              target={aggregationTarget}
              platform={platform}
              titles={TITLES}
              sites={sites}
              onSelectResult={(result) =>
                setDossierTarget({
                  title: result.title,
                  initialSiteId: result.siteId,
                  initialSiteName: result.siteName,
                  fromSearch: true,
                })
              }
              onClose={() => setAggregationTarget(null)}
            />

            {/* Dedicated Full-Page Title Detail, Multi-Route & Multi-Episode Selector */}
            <AnimatePresence>
              {dossierTarget && (
                <TitleDetailPage
                  target={dossierTarget}
                  platform={platform}
                  sites={sites}
                  favorite={favorites.has(dossierTarget.title.id)}
                  onToggleFavorite={handleToggleFavorite}
                  onPlay={handlePlayTitle}
                  onCast={(title, devName) => notify(`已将《${title.t}》推送至 ${devName}`)}
                  onOpenMultiSite={handleOpenTitleSearch}
                  onClose={() => setDossierTarget(null)}
                />
              )}
            </AnimatePresence>

            {/* Irisoptic Optical-Prism Boot / Resource Preload Splash Screen (<= 3s) */}
            <AnimatePresence>
              {splashVisible && (
                <SplashScreen
                  key={`splash-${splashKey}`}
                  platform={platform}
                  theme={theme}
                  assetUrls={HOME_PRELOAD_ASSETS}
                  onComplete={() => setSplashVisible(false)}
                />
              )}
            </AnimatePresence>

            <RepoSiteOverlay
              open={repoModalOpen}
              platform={platform}
              repos={INITIAL_REPOS}
              activeRepoId={activeRepoId}
              sites={sites}
              onSelectRepo={handleSelectRepo}
              onSelectSite={handleSelectSite}
              onBenchmark={handleBenchmark}
              benchmarking={benchmarking}
              onClose={() => setRepoModalOpen(false)}
            />

            <SpotlightOverlay
              open={spotlightOpen}
              titles={TITLES}
              onPlay={(title) => handlePlayTitle(title, title.ep ?? 1)}
              onInspect={handleOpenTitleSearch}
              onSubmitKeyword={handleOpenKeywordSearch}
              onClose={() => setSpotlightOpen(false)}
            />

            {/* Reference Monitor Cinema Player */}
            <AnimatePresence>
              {playerTarget && (
                <AvantGardePlayer
                  target={playerTarget}
                  platform={platform}
                  favorite={playerTarget.title ? favorites.has(playerTarget.title.id) : false}
                  onToggleFavorite={handleToggleFavorite}
                  onPhoneOrientationChange={setPhonePlayerOrientation}
                  onClose={() => {
                    setPlayerTarget(null);
                    setPhonePlayerOrientation('landscape');
                  }}
                  onEpisodeChange={(ep) =>
                    setPlayerTarget((prev) => (prev ? { ...prev, episode: ep } : prev))
                  }
                  onNotify={notify}
                />
              )}
            </AnimatePresence>

            {/* Optical Glass Toast inside Device */}
            <AnimatePresence>
              {toast && (
                <motion.div
                  key={toast}
                  initial={{ opacity: 0, y: 10, scale: 0.96 }}
                  animate={{ opacity: 1, y: 0, scale: 1 }}
                  exit={{ opacity: 0, y: 6, scale: 0.96 }}
                  transition={{ duration: 0.18, ease: [0.16, 1, 0.3, 1] }}
                  role="status"
                  className={`surface-player-dock pointer-events-none absolute left-1/2 z-[60] flex -translate-x-1/2 items-center gap-2.5 whitespace-nowrap rounded-full px-4 py-2 text-[12px] font-medium text-[#f5f7fc] ${
                    playerTarget
                      ? isPhoneLandscapePlayer
                        ? 'top-14'
                        : 'bottom-24'
                      : platform === 'phone'
                        ? 'bottom-22'
                        : 'bottom-6'
                  }`}
                >
                  <span className="prism-underline h-2 w-2 shrink-0 rounded-full" />
                  <span>{toast}</span>
                </motion.div>
              )}
            </AnimatePresence>
          </div>
        </div>
      </div>
    </div>
  );
}
