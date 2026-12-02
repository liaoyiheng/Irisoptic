import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowDown, ArrowLeft, ArrowRight, ArrowUp, ChevronRight, CornerDownLeft,
  Gamepad2, Maximize2, Moon, Search, Server, Sun, Undo2, X,
} from 'lucide-react';
import type { IrisStore } from '../state/useIrisStore';
import type { NavTab, TitleItem } from '../types/iris';
import { TitleDetailView } from '../components/detail/TitleDetailView';
import { CinemaPlayerView } from '../components/player/CinemaPlayerView';
import { MultiSiteSearchView } from '../components/search/MultiSiteSearchView';
import { SettingsHub } from '../components/settings/SettingsHub';
import { ConnectView } from '../components/shared/ConnectView';
import { LiveTheaterView } from '../components/shared/LiveTheaterView';
import {
  CATALOG_CATEGORIES, TvCatalogStage, TvHomeStage, TvLibraryStage, TvRecordsStage,
  type CatalogCategory, type HomeRailTab, type LibrarySubTab, type TvFocusZone,
} from './TvBrowseStages';

const TV_NAV_ITEMS: Array<{ id: NavTab; label: string }> = [
  { id: 'home', label: '放映室' },
  { id: 'catalog', label: '片库' },
  { id: 'live', label: '直播' },
  { id: 'library', label: '片单' },
  { id: 'records', label: '记录' },
  { id: 'connect', label: '连接' },
  { id: 'settings', label: '设置' },
];

const NAV_TOTAL_COUNT = 10;
type DpadAction = 'up' | 'down' | 'left' | 'right' | 'ok' | 'back';

export function TvShell({ store }: { store: IrisStore }) {
  const rootRef = useRef<HTMLDivElement>(null);
  const [zone, setZone] = useState<TvFocusZone>('nav');
  const [idx, setIdx] = useState<number>(0);
  const [railTab, setRailTab] = useState<HomeRailTab>('continue');
  const [heroSelectedId, setHeroSelectedId] = useState<string>(store.catalog[0]?.id ?? '');
  const [catalogCategory, setCatalogCategory] = useState<CatalogCategory>('全部');
  const [librarySubTab, setLibrarySubTab] = useState<LibrarySubTab>('favorites');
  const [remoteExpanded, setRemoteExpanded] = useState<boolean>(true);

  const activeSite = useMemo(() => store.sites.find((s) => s.active) ?? store.sites[0], [store.sites]);
  const activeRepo = useMemo(
    () => store.repos.find((r) => r.id === store.activeRepoId) ?? store.repos[0],
    [store.repos, store.activeRepoId]
  );

  const railItems = useMemo<TitleItem[]>(() => {
    if (railTab === 'continue') {
      const fromHistory = store.history
        .map((h) => store.catalog.find((t) => t.id === h.titleId))
        .filter((t): t is TitleItem => Boolean(t));
      return fromHistory.length > 0 ? fromHistory : store.catalog.filter((t) => (t.progressPct ?? 0) > 0);
    }
    return railTab === 'featured' ? store.catalog.slice(0, 6) : store.catalog;
  }, [railTab, store.history, store.catalog]);

  const catalogItems = useMemo(
    () => (catalogCategory === '全部' ? store.catalog : store.catalog.filter((t) => t.category === catalogCategory)),
    [catalogCategory, store.catalog]
  );
  const favoriteItems = useMemo(
    () => store.catalog.filter((t) => store.favorites.includes(t.id)),
    [store.catalog, store.favorites]
  );
  const historyItems = useMemo(
    () =>
      store.history
        .map((entry) => {
          const title = store.catalog.find((t) => t.id === entry.titleId);
          if (!title) return null;
          const pct = Math.round((entry.positionSec / Math.max(1, entry.durationSec)) * 100);
          return { title, pct, episodeLabel: `第 ${entry.episodeIndex} 集`, watchedAt: entry.watchedAt };
        })
        .filter((row): row is NonNullable<typeof row> => Boolean(row)),
    [store.history, store.catalog]
  );

  const heroTitle = useMemo<TitleItem>(() => {
    if (zone === 'content' && store.activeTab === 'home' && railItems[idx]) return railItems[idx];
    return (
      railItems.find((t) => t.id === heroSelectedId) ??
      store.catalog.find((t) => t.id === heroSelectedId) ??
      railItems[0] ??
      store.catalog[0]
    );
  }, [zone, store.activeTab, railItems, idx, heroSelectedId, store.catalog]);

  const activeNavIdx = useMemo(() => {
    if (store.activeTab === 'search') return 7;
    const found = TV_NAV_ITEMS.findIndex((item) => item.id === store.activeTab);
    return found >= 0 ? found : 0;
  }, [store.activeTab]);

  const getHeroCount = useCallback((): number => {
    if (store.activeTab === 'catalog') return CATALOG_CATEGORIES.length;
    if (store.activeTab === 'home' || store.activeTab === 'library' || store.activeTab === 'records') return 2;
    return 0;
  }, [store.activeTab]);

  const getContentMeta = useCallback((): { count: number; cols: number } => {
    if (store.activeTab === 'home') return { count: railItems.length, cols: railItems.length || 1 };
    if (store.activeTab === 'catalog') return { count: catalogItems.length, cols: 5 };
    if (store.activeTab === 'library') return { count: librarySubTab === 'favorites' ? favoriteItems.length : 0, cols: 5 };
    if (store.activeTab === 'records') return { count: historyItems.length, cols: 4 };
    return { count: 0, cols: 1 };
  }, [store.activeTab, railItems.length, catalogItems.length, librarySubTab, favoriteItems.length, historyItems.length]);

  const activateNavItem = useCallback((navIdx: number) => {
    if (navIdx < TV_NAV_ITEMS.length) store.setActiveTab(TV_NAV_ITEMS[navIdx].id);
    else if (navIdx === 7) store.setActiveTab('search');
    else if (navIdx === 8) store.setTheme(store.theme === 'dark' ? 'light' : 'dark');
    else if (navIdx === 9) store.setRepoModalOpen(true);
  }, [store]);

  const handleDpadAction = useCallback((action: DpadAction) => {
    const heroCount = getHeroCount();
    const { count: contentCount, cols } = getContentMeta();

    if (action === 'back') {
      if (zone !== 'nav') {
        setZone('nav');
        setIdx(activeNavIdx);
      } else if (store.activeTab !== 'home') {
        store.setActiveTab('home');
        setIdx(0);
      }
      return;
    }

    if (zone === 'nav') {
      if (action === 'left') setIdx((p) => Math.max(0, p - 1));
      else if (action === 'right') setIdx((p) => Math.min(NAV_TOTAL_COUNT - 1, p + 1));
      else if (action === 'down') {
        if (heroCount > 0) { setZone('hero'); setIdx(0); }
        else if (contentCount > 0) { setZone('content'); setIdx(0); }
      } else if (action === 'ok') activateNavItem(idx);
      return;
    }

    if (zone === 'hero') {
      if (action === 'left') setIdx((p) => Math.max(0, p - 1));
      else if (action === 'right') setIdx((p) => Math.min(Math.max(0, heroCount - 1), p + 1));
      else if (action === 'up') { setZone('nav'); setIdx(activeNavIdx); }
      else if (action === 'down' && contentCount > 0) {
        const targetIdx = store.activeTab === 'home' ? Math.max(0, railItems.findIndex((t) => t.id === heroTitle.id)) : 0;
        setZone('content');
        setIdx(targetIdx);
      } else if (action === 'ok') {
        if (store.activeTab === 'home' && heroTitle) {
          if (idx === 0) store.startVodPlayback(heroTitle.id);
          else store.openDetail(heroTitle.id);
        } else if (store.activeTab === 'catalog' && CATALOG_CATEGORIES[idx]) {
          setCatalogCategory(CATALOG_CATEGORIES[idx]);
        } else if (store.activeTab === 'library') {
          setLibrarySubTab(idx === 0 ? 'favorites' : 'mounts');
        } else if (store.activeTab === 'records') {
          if (idx === 0) store.toggleIncognitoMode();
          else store.clearHistory();
        }
      }
      return;
    }

    if (contentCount === 0) {
      if (action === 'up') {
        setZone(heroCount > 0 ? 'hero' : 'nav');
        setIdx(heroCount > 0 ? 0 : activeNavIdx);
      }
      return;
    }

    if (store.activeTab === 'home') {
      if (action === 'left' || action === 'right') {
        const next = action === 'left' ? Math.max(0, idx - 1) : Math.min(contentCount - 1, idx + 1);
        setIdx(next);
        if (railItems[next]) setHeroSelectedId(railItems[next].id);
      } else if (action === 'up') {
        if (railItems[idx]) setHeroSelectedId(railItems[idx].id);
        setZone('hero');
        setIdx(0);
      } else if (action === 'ok' && railItems[idx]) {
        if (railTab === 'continue') store.startVodPlayback(railItems[idx].id);
        else store.openDetail(railItems[idx].id);
      }
      return;
    }

    if (action === 'left') setIdx((p) => Math.max(0, p - 1));
    else if (action === 'right') setIdx((p) => Math.min(contentCount - 1, p + 1));
    else if (action === 'down') setIdx((p) => (p + cols < contentCount ? p + cols : p));
    else if (action === 'up') {
      if (idx < cols) {
        setZone(heroCount > 0 ? 'hero' : 'nav');
        setIdx(heroCount > 0 ? 0 : activeNavIdx);
      } else {
        setIdx((p) => Math.max(0, p - cols));
      }
    } else if (action === 'ok') {
      if (store.activeTab === 'catalog' && catalogItems[idx]) store.openDetail(catalogItems[idx].id);
      else if (store.activeTab === 'library' && favoriteItems[idx]) store.openDetail(favoriteItems[idx].id);
      else if (store.activeTab === 'records' && historyItems[idx]) store.startVodPlayback(historyItems[idx].title.id);
    }
  }, [
    zone, idx, store, activeNavIdx, getHeroCount, getContentMeta, activateNavItem,
    railItems, heroTitle, railTab, catalogItems, favoriteItems, historyItems,
  ]);

  const handleRailTabChange = useCallback((nextTab: HomeRailTab) => {
    setRailTab(nextTab);
    if (zone === 'content') setIdx(0);
    const list = nextTab === 'continue'
      ? store.history.map((h) => store.catalog.find((t) => t.id === h.titleId)).filter((t): t is TitleItem => Boolean(t))
      : store.catalog;
    if (list[0]) setHeroSelectedId(list[0].id);
  }, [zone, store.history, store.catalog]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (store.platform !== 'tv') return;
      const blocked =
        (store.playerSession && !store.playerSession.pipMode) ||
        Boolean(store.detailTitleId) ||
        store.repoModalOpen || store.commandPaletteOpen ||
        store.backupModalOpen || store.updateModalOpen ||
        Boolean(store.qrSession) || Boolean(store.contextMenu);
      if (blocked) return;

      const active = document.activeElement as HTMLElement | null;
      if (active && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA' || active.tagName === 'SELECT' || active.isContentEditable)) {
        return;
      }

      const keyMap: Record<string, DpadAction | undefined> = {
        ArrowUp: 'up', ArrowDown: 'down', ArrowLeft: 'left', ArrowRight: 'right', Enter: 'ok', Backspace: 'back',
      };
      const action = keyMap[e.key];
      if (!action) return;
      e.preventDefault();
      handleDpadAction(action);
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [
    store.platform, store.playerSession, store.detailTitleId, store.repoModalOpen,
    store.commandPaletteOpen, store.backupModalOpen, store.updateModalOpen,
    store.qrSession, store.contextMenu, handleDpadAction,
  ]);

  useEffect(() => {
    const el = rootRef.current?.querySelector<HTMLElement>('[data-tv-focused="true"]');
    if (!el) return;
    const scroller = el.closest<HTMLElement>('.iris-scroll');
    if (!scroller) return;
    const elRect = el.getBoundingClientRect();
    const scRect = scroller.getBoundingClientRect();
    if (scroller.scrollWidth > scroller.clientWidth) {
      const targetLeft = scroller.scrollLeft + (elRect.left - scRect.left) - (scRect.width - elRect.width) / 2;
      scroller.scrollTo({
        left: Math.max(0, targetLeft),
        behavior: store.motionSpeed === 'reduced' ? 'auto' : 'smooth',
      });
    }
  }, [zone, idx, store.activeTab, railTab, catalogCategory, librarySubTab, store.motionSpeed]);

  const latencyMs = activeSite?.latencyMs ?? activeRepo?.latencyMs ?? 42;
  const stationLabel = activeSite?.name ?? activeRepo?.name ?? '主站源';

  return (
    <div ref={rootRef} className="tv-scale glass-tv-perf relative w-full h-full overflow-hidden select-none bg-[var(--bg)] text-[var(--fg-1)]">
      {/* 10-foot Top Floating Liquid Glass Capsule Bar (48px overscan safe zone) */}
      <header className="absolute top-[48px] inset-x-[48px] z-30 pointer-events-none flex justify-center">
        <nav aria-label="TV 主导航" className="lg-capsule pointer-events-auto w-full h-[68px] px-5 flex items-center justify-between gap-4">
          <div className="flex items-center gap-3 shrink-0">
            <svg width="24" height="24" viewBox="0 0 24 24" fill="none" aria-hidden="true">
              <rect x="2" y="2" width="20" height="20" rx="6" stroke="var(--accent)" strokeWidth="2.2" />
              <circle cx="12" cy="12" r="4.4" fill="var(--accent)" />
            </svg>
            <span className="text-[var(--text-body)] font-bold tracking-tight text-[var(--fg-1)]">Irisoptic</span>
          </div>

          <div className="flex items-center gap-1.5">
            {TV_NAV_ITEMS.map((item, navIdx) => {
              const active = store.activeTab === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  onMouseEnter={() => { setZone('nav'); setIdx(navIdx); }}
                  onClick={() => { setZone('nav'); setIdx(navIdx); store.setActiveTab(item.id); }}
                  data-tv-focused={zone === 'nav' && idx === navIdx ? 'true' : undefined}
                  className={`lg-tv-focusable px-4 py-2 rounded-full text-[var(--text-sm)] font-medium whitespace-nowrap cursor-pointer border ${
                    active ? 'bg-[var(--accent)] text-white border-transparent font-semibold' : 'bg-transparent text-[var(--fg-2)] border-transparent hover:text-[var(--fg-1)]'
                  }`}
                >
                  {item.label}
                </button>
              );
            })}
          </div>

          <div className="flex items-center gap-2.5 shrink-0">
            <button
              type="button"
              aria-label="全网聚合搜索"
              onMouseEnter={() => { setZone('nav'); setIdx(7); }}
              onClick={() => { setZone('nav'); setIdx(7); store.setActiveTab('search'); }}
              data-tv-focused={zone === 'nav' && idx === 7 ? 'true' : undefined}
              className={`lg-tv-focusable w-11 h-11 rounded-full inline-flex items-center justify-center cursor-pointer border ${
                store.activeTab === 'search' ? 'bg-[var(--accent)] text-white border-transparent' : 'bg-[var(--subtle)] text-[var(--fg-1)] border-[var(--hairline)]'
              }`}
            >
              <Search className="w-5 h-5" />
            </button>
            <button
              type="button"
              aria-label="切换深浅色主题"
              onMouseEnter={() => { setZone('nav'); setIdx(8); }}
              onClick={() => { setZone('nav'); setIdx(8); store.setTheme(store.theme === 'dark' ? 'light' : 'dark'); }}
              data-tv-focused={zone === 'nav' && idx === 8 ? 'true' : undefined}
              className="lg-tv-focusable w-11 h-11 rounded-full inline-flex items-center justify-center bg-[var(--subtle)] text-[var(--fg-1)] border border-[var(--hairline)] cursor-pointer"
            >
              {store.theme === 'dark' ? <Sun className="w-5 h-5" /> : <Moon className="w-5 h-5" />}
            </button>
            <button
              type="button"
              onMouseEnter={() => { setZone('nav'); setIdx(9); }}
              onClick={() => { setZone('nav'); setIdx(9); store.setRepoModalOpen(true); }}
              data-tv-focused={zone === 'nav' && idx === 9 ? 'true' : undefined}
              className="lg-tv-focusable px-4 py-2 rounded-full bg-[var(--subtle)] border border-[var(--hairline)] inline-flex items-center gap-2 text-[var(--text-sm)] font-medium text-[var(--fg-1)] tabular-nums cursor-pointer whitespace-nowrap"
            >
              <Server className="w-4 h-4 text-[var(--ok)] shrink-0" />
              <span>{stationLabel}</span>
              <span className="text-[var(--fg-3)]">·</span>
              <span className="text-[var(--ok)]">{latencyMs} ms</span>
            </button>
          </div>
        </nav>
      </header>

      {/* Main Page Stage (8 TV Pages) */}
      <main className="w-full h-full">
        {store.activeTab === 'home' && heroTitle && (
          <TvHomeStage
            store={store} zone={zone} idx={idx} railTab={railTab} onRailTabChange={handleRailTabChange}
            railItems={railItems} heroTitle={heroTitle}
            onCardFocus={(cardIdx, item) => { setZone('content'); setIdx(cardIdx); setHeroSelectedId(item.id); }}
            onHeroFocus={(heroIdx) => { setZone('hero'); setIdx(heroIdx); }}
          />
        )}
        {store.activeTab === 'catalog' && (
          <TvCatalogStage
            store={store} zone={zone} idx={idx} category={catalogCategory} items={catalogItems}
            onCategoryChange={(cat, catIdx) => { setCatalogCategory(cat); setZone('hero'); setIdx(catIdx); }}
            onCardFocus={(cardIdx) => { setZone('content'); setIdx(cardIdx); }}
          />
        )}
        {store.activeTab === 'library' && (
          <TvLibraryStage
            store={store} zone={zone} idx={idx} subTab={librarySubTab} favoriteItems={favoriteItems}
            onSubTabChange={(tab) => { setLibrarySubTab(tab); setZone('hero'); setIdx(tab === 'favorites' ? 0 : 1); }}
            onCardFocus={(cardIdx) => { setZone('content'); setIdx(cardIdx); }}
          />
        )}
        {store.activeTab === 'records' && (
          <TvRecordsStage
            store={store} zone={zone} idx={idx} historyItems={historyItems}
            onCardFocus={(cardIdx) => { setZone('content'); setIdx(cardIdx); }}
          />
        )}
        {(store.activeTab === 'live' || store.activeTab === 'search' || store.activeTab === 'connect' || store.activeTab === 'settings') && (
          <div className="h-full overflow-y-auto iris-scroll px-[48px] pt-[140px] pb-[112px]">
            {store.activeTab === 'live' && <LiveTheaterView store={store} mode="tv" />}
            {store.activeTab === 'search' && <MultiSiteSearchView store={store} mode="tv" />}
            {store.activeTab === 'connect' && <ConnectView store={store} mode="tv" />}
            {store.activeTab === 'settings' && <SettingsHub store={store} mode="tv" />}
          </div>
        )}
      </main>

      {/* PiP Mini Dock inside 48px safe zone */}
      {store.playerSession?.pipMode && (
        <div className="absolute left-[48px] bottom-[48px] z-30 lg-capsule px-4 py-2.5 flex items-center gap-3">
          <span className="text-[var(--text-sm)] font-medium text-[var(--fg-1)] truncate max-w-[260px]">
            小窗播放 · {store.playerSession.title}
          </span>
          <button
            type="button"
            onClick={() => store.setPipMode(false)}
            className="lg-press-sm px-3 py-1 rounded-full bg-[var(--accent)] text-white text-[var(--text-sm)] font-medium inline-flex items-center gap-1.5 cursor-pointer"
          >
            <Maximize2 className="w-4 h-4" />
            <span>恢复全屏</span>
          </button>
          <button type="button" aria-label="关闭小窗" onClick={store.closePlayer} className="lg-press-sm p-1.5 rounded-full bg-[var(--subtle)] text-[var(--fg-2)] cursor-pointer">
            <X className="w-4 h-4" />
          </button>
        </div>
      )}

      {/* Bottom-Right Collapsible Remote Simulator Micro-Control Bar */}
      <div className="absolute right-[48px] bottom-[48px] z-30">
        {remoteExpanded ? (
          <div className="lg-capsule px-3 py-2 flex items-center gap-1.5">
            <span className="text-[var(--text-sm)] text-[var(--fg-3)] px-1.5 font-medium">遥控器</span>
            {([
              ['left', '左移焦点', ArrowLeft], ['up', '上移焦点', ArrowUp],
              ['down', '下移焦点', ArrowDown], ['right', '右移焦点', ArrowRight],
            ] as const).map(([act, label, Icon]) => (
              <button key={act} type="button" aria-label={label} onClick={() => handleDpadAction(act)} className="lg-press-sm w-9 h-9 rounded-full bg-[var(--subtle)] hover:bg-[var(--hover)] text-[var(--fg-1)] inline-flex items-center justify-center cursor-pointer">
                <Icon className="w-4 h-4" />
              </button>
            ))}
            <button type="button" onClick={() => handleDpadAction('ok')} className="lg-press-sm px-3 h-9 rounded-full bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white text-[var(--text-sm)] font-semibold inline-flex items-center gap-1 cursor-pointer">
              <CornerDownLeft className="w-4 h-4" /><span>OK</span>
            </button>
            <button type="button" onClick={() => handleDpadAction('back')} className="lg-press-sm px-3 h-9 rounded-full bg-[var(--subtle)] hover:bg-[var(--hover)] text-[var(--fg-1)] text-[var(--text-sm)] font-medium inline-flex items-center gap-1 cursor-pointer">
              <Undo2 className="w-4 h-4" /><span>返回</span>
            </button>
            <button type="button" aria-label="收起遥控器控制条" onClick={() => setRemoteExpanded(false)} className="lg-press-sm w-8 h-9 rounded-full text-[var(--fg-3)] hover:text-[var(--fg-1)] inline-flex items-center justify-center cursor-pointer">
              <ChevronRight className="w-4 h-4" />
            </button>
          </div>
        ) : (
          <button type="button" onClick={() => setRemoteExpanded(true)} className="lg-capsule lg-press-sm px-4 py-2.5 inline-flex items-center gap-2 text-[var(--text-sm)] font-medium text-[var(--fg-1)] cursor-pointer">
            <Gamepad2 className="w-4 h-4 text-[var(--accent)]" /><span>遥控器</span>
          </button>
        )}
      </div>

      {store.detailTitleId && <div className="absolute inset-0 z-40"><TitleDetailView store={store} mode="tv" /></div>}
      {store.playerSession && !store.playerSession.pipMode && <div className="absolute inset-0 z-50"><CinemaPlayerView store={store} mode="tv" /></div>}
    </div>
  );
}
