import { useEffect, useMemo, useRef, useState, type PointerEvent, type UIEvent } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  BatteryCharging, Bookmark, Cast, ChevronRight, Compass, FolderGit2,
  Home, Pause, Play, Radio, Search, Settings, Shield, Signal, User, Wifi,
} from 'lucide-react';
import { CinemaPlayerView } from '../components/player/CinemaPlayerView';
import { TitleDetailView } from '../components/detail/TitleDetailView';
import { MultiSiteSearchView } from '../components/search/MultiSiteSearchView';
import { SettingsHub } from '../components/settings/SettingsHub';
import { ConnectView } from '../components/shared/ConnectView';
import { LiveTheaterView } from '../components/shared/LiveTheaterView';
import type { IrisStore } from '../state/useIrisStore';
import type { NavTab, TitleItem } from '../types/iris';
import {
  MobileCatalogView, MobileHomeView, MobileMineView, TabletLibraryRecordsView,
  type MineSegment, type TabletRecordSegment,
} from './MobileMineViews';

type PhoneTabKey = 'home' | 'catalog' | 'live' | 'search' | 'mine';

const PHONE_TABS: Array<{ key: PhoneTabKey; tab: NavTab; label: string; icon: typeof Home }> = [
  { key: 'home', tab: 'home', label: '首页', icon: Home },
  { key: 'catalog', tab: 'catalog', label: '片库', icon: Compass },
  { key: 'live', tab: 'live', label: '直播', icon: Radio },
  { key: 'search', tab: 'search', label: '检索', icon: Search },
  { key: 'mine', tab: 'records', label: '我的', icon: User },
];

const TABLET_RAIL_ITEMS: Array<{ tab: NavTab; label: string; shortLabel: string; icon: typeof Home }> = [
  { tab: 'home', label: '首页', shortLabel: '首页', icon: Home },
  { tab: 'catalog', label: '片库', shortLabel: '片库', icon: Compass },
  { tab: 'live', label: '直播', shortLabel: '直播', icon: Radio },
  { tab: 'search', label: '检索', shortLabel: '检索', icon: Search },
  { tab: 'records', label: '片单与记录', shortLabel: '片单', icon: Bookmark },
  { tab: 'connect', label: '多端互联', shortLabel: '互联', icon: Cast },
  { tab: 'settings', label: '设置', shortLabel: '设置', icon: Settings },
];

const SPRING_TRANSITION = { type: 'spring' as const, stiffness: 420, damping: 32, mass: 0.85 };

function resolvePhoneTab(tab: NavTab): PhoneTabKey {
  if (tab === 'home' || tab === 'catalog' || tab === 'live' || tab === 'search') return tab;
  return 'mine';
}

function PhoneStatusBar({ overlayHero, scrolled }: { overlayHero: boolean; scrolled: boolean }) {
  const showGlassBar = scrolled || !overlayHero;
  return (
    <div
      className={`absolute top-0 inset-x-0 z-30 h-[36px] px-5 flex items-center justify-between pointer-events-none select-none transition-[background-color,border-color,color] duration-200 ${
        showGlassBar
          ? 'bg-[var(--capsule-bg)] backdrop-blur-xl border-b border-[var(--hairline)] text-[var(--fg-1)]'
          : 'bg-transparent border-b border-transparent text-white drop-shadow-[0_1px_2px_rgba(0,0,0,0.65)]'
      }`}
    >
      <span className="text-[var(--text-sm)] font-semibold tabular-nums tracking-tight">20:42</span>
      <div className="flex items-center gap-2">
        <Signal className="w-3.5 h-3.5" />
        <Wifi className="w-3.5 h-3.5" />
        <div className="flex items-center gap-1">
          <BatteryCharging className="w-4 h-4" />
          <span className="text-[var(--text-sm)] font-medium tabular-nums">88%</span>
        </div>
      </div>
    </div>
  );
}

function MiniWatchingBar({
  store, compact = false, className = '',
}: {
  store: IrisStore; compact?: boolean; className?: string;
}) {
  const [miniIndex, setMiniIndex] = useState(0);
  const [dragOffsetX, setDragOffsetX] = useState(0);
  const swipeStartRef = useRef<{ x: number; y: number } | null>(null);
  const swipedRef = useRef(false);

  const queue = useMemo(() => {
    const seen = new Set<string>();
    const list: TitleItem[] = [];
    for (const h of store.history) {
      const t = store.catalog.find((item) => item.id === h.titleId);
      if (t && !seen.has(t.id)) {
        seen.add(t.id);
        list.push(t);
      }
    }
    for (const item of store.catalog) {
      if (!seen.has(item.id)) {
        seen.add(item.id);
        list.push(item);
      }
    }
    return list;
  }, [store.history, store.catalog]);

  const safeIdx = queue.length > 0 ? miniIndex % queue.length : 0;
  const activeItem = queue[safeIdx] ?? store.catalog[0];
  const itemHistory = activeItem ? store.history.find((h) => h.titleId === activeItem.id) : undefined;
  const session = store.playerSession;

  const displayPoster = session?.poster ?? activeItem?.poster ?? '';
  const displayTitle = session?.title ?? activeItem?.title ?? 'Irisoptic 影院';
  const displaySub = session
    ? `${session.subtitle} · ${session.lineName}`
    : itemHistory
      ? `第 ${itemHistory.episodeIndex} 集 · ${Math.round((itemHistory.positionSec / Math.max(1, itemHistory.durationSec)) * 100)}%`
      : activeItem
        ? `${activeItem.year} · ${activeItem.quality}`
        : '轻点开始播放';

  const progressPct = session && session.durationSec > 0
    ? Math.min(100, Math.round((session.currentSec / session.durationSec) * 100))
    : itemHistory && itemHistory.durationSec > 0
      ? Math.min(100, Math.round((itemHistory.positionSec / itemHistory.durationSec) * 100))
      : 0;

  const isPlaying = Boolean(session?.playing);

  const handlePointerDown = (e: PointerEvent<HTMLDivElement>) => {
    swipeStartRef.current = { x: e.clientX, y: e.clientY };
    swipedRef.current = false;
  };

  const handlePointerMove = (e: PointerEvent<HTMLDivElement>) => {
    const start = swipeStartRef.current;
    if (!start) return;
    const dx = e.clientX - start.x;
    const dy = e.clientY - start.y;
    if (Math.abs(dx) > 12 && Math.abs(dx) > Math.abs(dy)) {
      swipedRef.current = true;
      setDragOffsetX(Math.max(-34, Math.min(34, dx * 0.45)));
    }
  };

  const handlePointerEnd = (e: PointerEvent<HTMLDivElement>) => {
    const start = swipeStartRef.current;
    swipeStartRef.current = null;
    setDragOffsetX(0);
    if (!start || queue.length <= 1) return;
    const dx = e.clientX - start.x;
    const dy = e.clientY - start.y;
    if (Math.abs(dx) > 48 && Math.abs(dx) > Math.abs(dy)) {
      swipedRef.current = true;
      const step = dx < 0 ? 1 : -1;
      const nextIdx = (safeIdx + step + queue.length) % queue.length;
      const nextItem = queue[nextIdx];
      setMiniIndex(nextIdx);
      if (nextItem) {
        if (store.playerSession) {
          const hist = store.history.find((h) => h.titleId === nextItem.id);
          store.startVodPlayback(nextItem.id, hist?.lineId, hist?.episodeIndex);
        }
        store.notify(`已切换最近观看：${nextItem.title}`);
      }
    }
  };

  const handleMainClick = () => {
    if (swipedRef.current) { swipedRef.current = false; return; }
    if (session) store.setPipMode(false);
    else if (activeItem) store.startVodPlayback(activeItem.id, itemHistory?.lineId, itemHistory?.episodeIndex);
  };

  return (
    <div
      role="button"
      tabIndex={0}
      onPointerDown={handlePointerDown}
      onPointerMove={handlePointerMove}
      onPointerUp={handlePointerEnd}
      onPointerCancel={() => { swipeStartRef.current = null; setDragOffsetX(0); }}
      onClick={handleMainClick}
      onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); handleMainClick(); } }}
      style={{ transform: dragOffsetX !== 0 ? `translateX(${dragOffsetX}px)` : undefined }}
      className={`lg-capsule relative overflow-hidden flex items-center gap-2.5 cursor-pointer select-none touch-pan-y transition-[transform,opacity] duration-150 ${
        compact ? 'h-[50px] px-2' : 'h-[50px] pl-2 pr-2.5'
      } ${className}`}
      aria-label="迷你播放控制条，左右滑动切换影片"
    >
      {displayPoster && <img src={displayPoster} alt={displayTitle} className="w-9 h-9 rounded-[10px] object-cover shrink-0 border border-[var(--glass-rim)]" />}
      <div className="min-w-0 flex-1">
        <div className="text-[var(--text-sm)] font-semibold text-[var(--fg-1)] truncate leading-tight">{displayTitle}</div>
        <div className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums truncate leading-tight">{displaySub}</div>
      </div>
      <button
        type="button"
        aria-label={isPlaying ? '暂停' : '播放'}
        onClick={(e) => {
          e.stopPropagation();
          if (session) store.togglePlay();
          else if (activeItem) store.startVodPlayback(activeItem.id, itemHistory?.lineId, itemHistory?.episodeIndex);
        }}
        className="w-9 h-9 rounded-full bg-[var(--subtle)] hover:bg-[var(--hover)] text-[var(--fg-1)] inline-flex items-center justify-center shrink-0 cursor-pointer lg-press-sm"
      >
        {isPlaying ? <Pause className="w-4 h-4 fill-current" /> : <Play className="w-4 h-4 fill-current ml-0.5" />}
      </button>
      {progressPct > 0 && (
        <div className="absolute inset-x-4 bottom-0 h-[2px] rounded-full bg-white/15 overflow-hidden pointer-events-none">
          <div className="h-full bg-[var(--accent)] transition-[width] duration-200" style={{ width: `${progressPct}%` }} />
        </div>
      )}
    </div>
  );
}

function TabletNavigationRail({ store, expanded }: { store: IrisStore; expanded: boolean }) {
  const activeRepo = store.repos.find((r) => r.id === store.activeRepoId) ?? store.repos[0];
  const activeTabNormalized: NavTab = store.activeTab === 'library' ? 'records' : store.activeTab;

  return (
    <aside
      aria-label="平板悬浮导航栏"
      className={`my-3.5 ml-3.5 rounded-[24px] lg-sidebar flex flex-col shrink-0 z-30 transition-[width] duration-300 ease-[var(--spring)] ${
        expanded ? 'w-[224px] p-3' : 'w-[84px] p-2 items-center'
      }`}
    >
      <div className={`flex items-center ${expanded ? 'gap-2.5 px-2 pt-1 pb-3' : 'justify-center py-2 mb-1'}`}>
        <svg width="24" height="24" viewBox="0 0 24 24" fill="none" aria-hidden="true" className="shrink-0">
          <rect x="2" y="2" width="20" height="20" rx="6" stroke="var(--accent)" strokeWidth="2" />
          <circle cx="12" cy="12" r="4.2" fill="var(--accent)" />
        </svg>
        {expanded && <span className="text-[var(--text-heading)] font-bold tracking-tight text-[var(--fg-1)]">Irisoptic</span>}
      </div>

      {expanded ? (
        <button
          type="button"
          onClick={() => store.setRepoModalOpen(true)}
          className="mb-3 w-full rounded-[14px] bg-[var(--subtle)] hover:bg-[var(--hover)] border border-[var(--hairline)] px-3 py-2 flex items-center justify-between gap-2 text-left cursor-pointer lg-press-sm transition-[background-color] duration-150"
        >
          <div className="min-w-0">
            <div className="text-[var(--text-sm)] font-semibold text-[var(--fg-1)] truncate">{activeRepo?.name ?? '默认仓库'}</div>
            <div className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums truncate">
              {activeRepo ? `${activeRepo.siteCount} 站 · ${activeRepo.latencyMs} ms` : '管理多仓'}
            </div>
          </div>
          <ChevronRight className="w-4 h-4 text-[var(--fg-3)] shrink-0" />
        </button>
      ) : (
        <button
          type="button"
          onClick={() => store.setRepoModalOpen(true)}
          title={activeRepo?.name ?? '切换仓库'}
          aria-label="切换多仓配置"
          className="mb-2.5 w-12 h-11 rounded-[14px] bg-[var(--subtle)] hover:bg-[var(--hover)] border border-[var(--hairline)] inline-flex items-center justify-center text-[var(--fg-2)] cursor-pointer lg-press-sm"
        >
          <FolderGit2 className="w-5 h-5" />
        </button>
      )}

      <nav className={`flex-1 flex flex-col gap-1 overflow-y-auto iris-scroll w-full ${expanded ? '' : 'items-center'}`}>
        {TABLET_RAIL_ITEMS.map((item) => {
          const Icon = item.icon;
          const active = activeTabNormalized === item.tab;
          return (
            <button
              key={item.tab}
              type="button"
              onClick={() => store.setActiveTab(item.tab)}
              className={`cursor-pointer lg-press-sm transition-[background-color,color,border-color] duration-150 ${
                expanded
                  ? 'w-full flex items-center gap-3 px-3 py-2.5 rounded-[14px] text-[var(--text-body)]'
                  : 'w-[68px] py-2 rounded-[14px] flex flex-col items-center justify-center gap-1 text-[var(--text-sm)]'
              } ${active ? 'bg-[var(--sel-pill)] text-[var(--accent)] font-semibold border border-[var(--glass-rim)]' : 'text-[var(--fg-2)] hover:bg-[var(--hover)] hover:text-[var(--fg-1)] border border-transparent'}`}
            >
              <Icon className="w-[18px] h-[18px] shrink-0" />
              <span className="truncate">{expanded ? item.label : item.shortLabel}</span>
            </button>
          );
        })}
      </nav>

      <div className={`pt-2 border-t border-[var(--hairline)] w-full ${expanded ? '' : 'flex justify-center'}`}>
        <button
          type="button"
          onClick={store.toggleIncognitoMode}
          aria-label="切换无痕模式"
          className={`cursor-pointer lg-press-sm transition-[background-color,color] duration-150 ${
            expanded ? 'w-full flex items-center justify-between px-3 py-2 rounded-[12px] text-[var(--text-sm)]' : 'w-12 h-11 rounded-[14px] inline-flex items-center justify-center'
          } ${store.incognitoMode ? 'bg-[var(--accent-soft)] text-[var(--accent)] font-medium' : 'text-[var(--fg-2)] hover:bg-[var(--hover)]'}`}
        >
          <span className="inline-flex items-center gap-2"><Shield className="w-4 h-4 shrink-0" />{expanded && <span>无痕模式</span>}</span>
          {expanded && <span className="tabular-nums">{store.incognitoMode ? '开启' : '关闭'}</span>}
        </button>
      </div>
    </aside>
  );
}

export function MobileTabletShell({ store }: { store: IrisStore }) {
  const platform = store.platform;
  const isPhone = platform === 'phone-port' || platform === 'phone-land';
  const isPhonePort = platform === 'phone-port';
  const isPhoneLand = platform === 'phone-land';
  const isTabletLand = platform === 'tablet-land';
  const isTabletPort = platform === 'tablet-port';

  const scrollRef = useRef<HTMLDivElement>(null);
  const [dockCollapsed, setDockCollapsed] = useState(false);
  const [headerScrolled, setHeaderScrolled] = useState(false);
  const [mineSegment, setMineSegment] = useState<MineSegment>('fav');
  const [tabletRecordSegment, setTabletRecordSegment] = useState<TabletRecordSegment>('fav');

  useEffect(() => {
    if (store.activeTab === 'library') { setMineSegment('mounts'); setTabletRecordSegment('mounts'); }
    else if (store.activeTab === 'connect' && isPhone) setMineSegment('connect');
    else if (store.activeTab === 'settings' && isPhone) setMineSegment('settings');
  }, [store.activeTab, isPhone]);

  useEffect(() => {
    if (scrollRef.current) scrollRef.current.scrollTop = 0;
    setDockCollapsed(false);
    setHeaderScrolled(false);
  }, [store.activeTab, platform]);

  const handleScroll = (e: UIEvent<HTMLDivElement>) => {
    if (!isPhonePort) return;
    const top = e.currentTarget.scrollTop;
    const nextCollapse = top > 65;
    const nextHeader = top > 18;
    if (nextCollapse !== dockCollapsed) setDockCollapsed(nextCollapse);
    if (nextHeader !== headerScrolled) setHeaderScrolled(nextHeader);
  };

  const activePhoneTab = resolvePhoneTab(store.activeTab);
  const ActivePhoneIcon = (PHONE_TABS.find((t) => t.key === activePhoneTab) ?? PHONE_TABS[0]).icon;
  const subPad = isPhoneLand ? 'pl-[56px] pr-5 pt-4 pb-32' : isPhone ? 'px-4 pt-11 pb-32' : 'px-7 pt-6 pb-24';

  const renderMainContent = () => {
    if (store.activeTab === 'home') return <MobileHomeView store={store} isPhone={isPhone} isPhoneLand={isPhoneLand} isTabletPort={isTabletPort} />;
    if (store.activeTab === 'catalog') return <MobileCatalogView store={store} isPhone={isPhone} isPhoneLand={isPhoneLand} isTabletPort={isTabletPort} />;
    if (store.activeTab === 'live') return <div className={subPad}><LiveTheaterView store={store} mode={isPhone ? 'phone' : 'tablet'} /></div>;
    if (store.activeTab === 'search') return <div className={subPad}><MultiSiteSearchView store={store} mode={isPhone ? 'phone' : 'tablet'} /></div>;
    if (isPhone) return <MobileMineView store={store} segment={mineSegment} onSegmentChange={setMineSegment} isPhoneLand={isPhoneLand} />;
    if (store.activeTab === 'connect') return <div className="px-7 pt-6 pb-24"><ConnectView store={store} mode="tablet" /></div>;
    if (store.activeTab === 'settings') return <div className="px-7 pt-6 pb-24"><SettingsHub store={store} mode="tablet" /></div>;
    return <TabletLibraryRecordsView store={store} segment={tabletRecordSegment} onSegmentChange={setTabletRecordSegment} isTabletPort={isTabletPort} />;
  };

  return (
    <div className="relative w-full h-full flex overflow-hidden bg-[var(--bg)] text-[var(--fg-1)] select-none">
      {!isPhone && <TabletNavigationRail store={store} expanded={isTabletLand} />}

      <div className="relative flex-1 min-w-0 h-full overflow-hidden">
        {isPhonePort && <PhoneStatusBar overlayHero={store.activeTab === 'home'} scrolled={headerScrolled} />}
        {isPhoneLand && <div aria-hidden="true" className="absolute left-2.5 top-1/2 -translate-y-1/2 w-[10px] h-[54px] rounded-full bg-black/80 border border-white/15 z-30 pointer-events-none" />}

        <div ref={scrollRef} onScroll={handleScroll} className="w-full h-full overflow-y-auto overflow-x-hidden iris-scroll">
          {renderMainContent()}
        </div>

        {isPhonePort && (
          <div className="absolute bottom-3 left-3 right-3 z-30 pointer-events-none">
            <AnimatePresence mode="wait" initial={false}>
              {!dockCollapsed ? (
                <motion.div
                  key="expanded-dock"
                  initial={{ opacity: 0, y: 14, scale: 0.96 }}
                  animate={{ opacity: 1, y: 0, scale: 1 }}
                  exit={{ opacity: 0, y: 12, scale: 0.96 }}
                  transition={SPRING_TRANSITION}
                  className="flex flex-col gap-2"
                >
                  <MiniWatchingBar store={store} className="pointer-events-auto" />
                  <nav aria-label="底部主导航" className="lg-capsule pointer-events-auto h-[56px] px-1.5 grid grid-cols-5 items-center">
                    {PHONE_TABS.map((item) => {
                      const Icon = item.icon;
                      const active = activePhoneTab === item.key;
                      return (
                        <button
                          key={item.key}
                          type="button"
                          onClick={() => store.setActiveTab(item.tab)}
                          className={`h-[44px] rounded-full flex flex-col items-center justify-center gap-0.5 cursor-pointer lg-press-sm transition-[background-color,color] duration-150 ${
                            active ? 'bg-[var(--sel-pill)] text-[var(--accent)] font-semibold' : 'text-[var(--fg-2)] hover:text-[var(--fg-1)]'
                          }`}
                        >
                          <Icon className="w-[18px] h-[18px]" />
                          <span className="text-[var(--text-sm)] leading-none">{item.label}</span>
                        </button>
                      );
                    })}
                  </nav>
                </motion.div>
              ) : (
                <motion.div
                  key="collapsed-dock"
                  initial={{ opacity: 0, y: 12, scale: 0.96 }}
                  animate={{ opacity: 1, y: 0, scale: 1 }}
                  exit={{ opacity: 0, y: 12, scale: 0.96 }}
                  transition={SPRING_TRANSITION}
                  className="flex items-center gap-2 pointer-events-auto"
                >
                  <button
                    type="button"
                    aria-label="展开底部导航栏"
                    onClick={() => setDockCollapsed(false)}
                    className="lg-capsule w-[50px] h-[50px] rounded-full shrink-0 inline-flex items-center justify-center text-[var(--accent)] cursor-pointer lg-press-sm"
                  >
                    <ActivePhoneIcon className="w-5 h-5" />
                  </button>
                  <MiniWatchingBar store={store} compact className="flex-1 min-w-0" />
                  <button
                    type="button"
                    aria-label="前往全站检索"
                    onClick={() => { setDockCollapsed(false); store.setActiveTab('search'); }}
                    className="lg-capsule w-[50px] h-[50px] rounded-full shrink-0 inline-flex items-center justify-center text-[var(--fg-1)] cursor-pointer lg-press-sm"
                  >
                    <Search className="w-5 h-5" />
                  </button>
                </motion.div>
              )}
            </AnimatePresence>
          </div>
        )}

        {isPhoneLand && (
          <div className="absolute bottom-3 left-[52px] right-4 z-30 flex items-center justify-center gap-2.5 pointer-events-none">
            <nav aria-label="横屏主导航" className="lg-capsule pointer-events-auto h-[50px] flex-1 max-w-[400px] px-1.5 grid grid-cols-5 items-center">
              {PHONE_TABS.map((item) => {
                const Icon = item.icon;
                const active = activePhoneTab === item.key;
                return (
                  <button
                    key={item.key}
                    type="button"
                    onClick={() => store.setActiveTab(item.tab)}
                    className={`h-[38px] rounded-full flex items-center justify-center gap-1.5 cursor-pointer lg-press-sm transition-[background-color,color] duration-150 ${
                      active ? 'bg-[var(--sel-pill)] text-[var(--accent)] font-semibold' : 'text-[var(--fg-2)] hover:text-[var(--fg-1)]'
                    }`}
                  >
                    <Icon className="w-4 h-4 shrink-0" />
                    <span className="text-[var(--text-sm)]">{item.label}</span>
                  </button>
                );
              })}
            </nav>
            <MiniWatchingBar store={store} compact className="pointer-events-auto flex-1 max-w-[330px]" />
          </div>
        )}

        {!isPhone && (
          <div className="absolute bottom-4 inset-x-0 z-30 flex justify-center px-4 pointer-events-none">
            <MiniWatchingBar store={store} className="pointer-events-auto w-[460px] max-w-full" />
          </div>
        )}
      </div>

      <TitleDetailView store={store} mode={isPhone ? 'phone' : 'tablet'} />
      <CinemaPlayerView store={store} mode={isPhone ? 'phone' : 'tablet'} />
    </div>
  );
}
