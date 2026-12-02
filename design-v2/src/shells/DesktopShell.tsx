import { useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  Bookmark, Cast, Clock, Command, Film, Home, Layers, ListVideo, Maximize2,
  Moon, Pause, PictureInPicture2, Play, Radio, Search, Settings, SkipBack, SkipForward, Sun, X,
} from 'lucide-react';
import type { IrisStore } from '../state/useIrisStore';
import type { NavTab } from '../types/iris';
import { SegmentedControl, type SegmentedOption } from '../components/glass/GlassPrimitives';
import { TitleDetailView } from '../components/detail/TitleDetailView';
import { CinemaPlayerView } from '../components/player/CinemaPlayerView';
import { LiveTheaterView } from '../components/shared/LiveTheaterView';
import { MultiSiteSearchView } from '../components/search/MultiSiteSearchView';
import { ConnectView } from '../components/shared/ConnectView';
import { SettingsHub } from '../components/settings/SettingsHub';
import { DesktopCatalogView, DesktopHomeView, DesktopLibraryView, DesktopRecordsView } from './DesktopBrowseViews';

type TopMenuKey = 'file' | 'playback' | 'source' | 'window';
type InspectorTab = 'queue' | 'media';

const NAV_GROUPS: Array<{ label: string; items: Array<{ tab: NavTab; label: string; icon: typeof Home }> }> = [
  {
    label: '发现',
    items: [
      { tab: 'home', label: '放映室', icon: Home },
      { tab: 'catalog', label: '片库', icon: Film },
      { tab: 'live', label: '直播', icon: Radio },
      { tab: 'search', label: '检索', icon: Search },
    ],
  },
  {
    label: '片单与终端',
    items: [
      { tab: 'library', label: '片单与本地', icon: Bookmark },
      { tab: 'records', label: '观看记录', icon: Clock },
      { tab: 'connect', label: '多端互联', icon: Cast },
    ],
  },
  {
    label: '系统',
    items: [{ tab: 'settings', label: '设置中心', icon: Settings }],
  },
];

const TOP_MENU_BUTTONS: Array<{ key: TopMenuKey; label: string }> = [
  { key: 'file', label: '文件' },
  { key: 'playback', label: '播放' },
  { key: 'source', label: '片源' },
  { key: 'window', label: '窗口' },
];

const INSPECTOR_OPTIONS: SegmentedOption<InspectorTab>[] = [
  { value: 'queue', label: '选集队列' },
  { value: 'media', label: '媒体与解码' },
];

function formatSec(sec: number): string {
  const s = Math.max(0, Math.floor(sec));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const pad = (n: number) => String(n).padStart(2, '0');
  return h > 0 ? `${h}:${pad(m)}:${pad(s % 60)}` : `${pad(m)}:${pad(s % 60)}`;
}

function formatClock(): string {
  const d = new Date();
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}

export function DesktopShell({ store }: { store: IrisStore }) {
  const [openMenu, setOpenMenu] = useState<TopMenuKey | null>(null);
  const [menuLeft, setMenuLeft] = useState(88);
  const [inspectorTab, setInspectorTab] = useState<InspectorTab>('queue');
  const [windowExpanded, setWindowExpanded] = useState(false);
  const [clockText, setClockText] = useState<string>(() => formatClock());
  const menuPopoverRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const id = window.setInterval(() => setClockText(formatClock()), 30000);
    return () => window.clearInterval(id);
  }, []);

  useEffect(() => {
    if (!openMenu) return;
    const onDown = (e: PointerEvent) => {
      if (menuPopoverRef.current && !menuPopoverRef.current.contains(e.target as Node)) setOpenMenu(null);
    };
    window.addEventListener('pointerdown', onDown);
    return () => window.removeEventListener('pointerdown', onDown);
  }, [openMenu]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const mod = e.metaKey || e.ctrlKey;
      if (mod && e.key.toLowerCase() === 'k') { e.preventDefault(); store.setCommandPaletteOpen(!store.commandPaletteOpen); return; }
      if (mod && e.key === ',') { e.preventDefault(); store.setActiveTab('settings'); return; }
      if (mod && e.key.toLowerCase() === 'l') { e.preventDefault(); store.setInspectorOpen(!store.inspectorOpen); return; }
      if (mod && e.shiftKey && e.key.toLowerCase() === 'm') {
        if (store.playerSession) { e.preventDefault(); store.setPipMode(!store.playerSession.pipMode); }
        return;
      }
      if (e.key !== 'Escape') return;
      if (openMenu) setOpenMenu(null);
      else if (store.contextMenu) store.setContextMenu(null);
      else if (store.commandPaletteOpen) store.setCommandPaletteOpen(false);
      else if (store.repoModalOpen) store.setRepoModalOpen(false);
      else if (store.backupModalOpen) store.setBackupModalOpen(false);
      else if (store.qrSession) store.closePanQrLogin();
      else if (store.playerSession && !store.playerSession.pipMode) return;
      else if (store.detailTitleId) store.closeDetail();
      else if (store.inspectorOpen) store.setInspectorOpen(false);
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [openMenu, store]);

  const activeRepo = useMemo(() => store.repos.find((r) => r.id === store.activeRepoId) ?? store.repos[0], [store.repos, store.activeRepoId]);
  const activeSite = useMemo(() => store.sites.find((s) => s.active) ?? store.sites[0], [store.sites]);
  const fallbackHistory = store.history[0];
  const activeTitle = useMemo(() => {
    const id = store.playerSession?.titleId ?? fallbackHistory?.titleId ?? store.catalog[0]?.id;
    return store.catalog.find((t) => t.id === id) ?? store.catalog[0];
  }, [store.playerSession?.titleId, fallbackHistory?.titleId, store.catalog]);

  const activeLine = useMemo(() => {
    if (!activeTitle) return null;
    const lineId = store.playerSession?.lineId ?? fallbackHistory?.lineId;
    return activeTitle.lines.find((l) => l.id === lineId) ?? activeTitle.lines[0] ?? null;
  }, [activeTitle, store.playerSession?.lineId, fallbackHistory?.lineId]);

  const currentEpIndex = store.playerSession?.episodeIndex ?? fallbackHistory?.episodeIndex ?? activeTitle?.currentEpisode ?? 1;
  const episodes = activeLine?.episodes ?? [];
  const currentEpPos = episodes.findIndex((e) => e.index === currentEpIndex);

  const handleTogglePlayOrResume = () => {
    if (store.playerSession) store.togglePlay();
    else if (activeTitle) store.startVodPlayback(activeTitle.id, activeLine?.id, currentEpIndex);
  };

  const handleStepEpisode = (delta: -1 | 1) => {
    if (!activeTitle || episodes.length === 0) return;
    const baseIdx = currentEpPos >= 0 ? currentEpPos : 0;
    const targetEp = episodes[Math.max(0, Math.min(episodes.length - 1, baseIdx + delta))];
    if (!targetEp) return;
    if (store.playerSession?.titleId === activeTitle.id) store.switchPlayerEpisode(targetEp.index);
    else store.startVodPlayback(activeTitle.id, activeLine?.id, targetEp.index);
  };

  const handleOpenFullscreen = () => {
    if (store.playerSession) store.setPipMode(false);
    else if (activeTitle) store.startVodPlayback(activeTitle.id, activeLine?.id, currentEpIndex);
  };

  const handleTogglePip = () => {
    if (store.playerSession) store.setPipMode(!store.playerSession.pipMode);
    else if (activeTitle) {
      store.startVodPlayback(activeTitle.id, activeLine?.id, currentEpIndex);
      store.setPipMode(true);
    }
  };

  const menuDefs: Record<TopMenuKey, Array<{ label: string; shortcut?: string; action: () => void }>> = {
    file: [
      { label: '全局搜索与命令', shortcut: '⌘K', action: () => store.setCommandPaletteOpen(true) },
      { label: '多仓与站源配置', action: () => store.setRepoModalOpen(true) },
      { label: '脱敏备份与恢复', action: () => store.setBackupModalOpen(true) },
      { label: '系统设置', shortcut: '⌘,', action: () => store.setActiveTab('settings') },
    ],
    playback: [
      { label: store.playerSession?.playing ? '暂停播放' : '开始播放', action: handleTogglePlayOrResume },
      { label: '切换无边框画中画', shortcut: '⇧⌘M', action: handleTogglePip },
      { label: store.inspectorOpen ? '收起检视器' : '展开检视器', shortcut: '⌘L', action: () => store.setInspectorOpen(!store.inspectorOpen) },
      { label: store.incognitoMode ? '关闭无痕播放' : '开启无痕播放', action: store.toggleIncognitoMode },
    ],
    source: [
      { label: '站源并发测速', action: store.runSiteBenchmark },
      { label: '切换仓库与路线', action: () => store.setRepoModalOpen(true) },
      { label: '前往多站聚合搜索', action: () => store.setActiveTab('search') },
    ],
    window: [
      { label: windowExpanded ? '恢复默认窗口尺寸' : '铺满桌面工作区', action: () => setWindowExpanded((v) => !v) },
      { label: store.theme === 'dark' ? '切换浅色通透模式' : '切换深色影院模式', action: () => store.setTheme(store.theme === 'dark' ? 'light' : 'dark') },
      { label: store.glassMode === 'clear' ? '切换 Tinted 玻璃' : '切换 Clear 玻璃', action: () => store.setGlassMode(store.glassMode === 'clear' ? 'tinted' : 'clear') },
      { label: '检查应用更新', action: () => store.setUpdateModalOpen(true) },
    ],
  };

  const capsuleTitle = store.playerSession?.title ?? activeTitle?.title ?? '未在播放';
  const capsuleSub = store.playerSession
    ? `${store.playerSession.subtitle} · ${formatSec(store.playerSession.currentSec)} / ${formatSec(store.playerSession.durationSec)}`
    : `${activeTitle?.category === '电影' ? '正片' : `第 ${currentEpIndex} 集`} · ${activeSite?.name ?? '就绪'}`;
  const capsuleThumb = store.playerSession?.poster ?? activeTitle?.poster ?? '/assets/art/p_shanghai.webp';
  const menuPillCls = 'inline-flex items-center gap-1.5 px-2 py-0.5 rounded-full bg-white/15 hover:bg-white/25 leading-[20px] cursor-pointer transition-[background-color] duration-150';

  return (
    <div className="relative w-full h-full overflow-hidden select-none">
      <div
        className="absolute inset-0 bg-cover bg-center transition-[filter] duration-500 ease-[var(--spring)]"
        style={{
          backgroundImage: 'url("/assets/art/desktop_wallpaper.jpg")',
          filter: store.theme === 'dark' ? 'brightness(0.56) saturate(1.1)' : 'brightness(1) saturate(1.04)',
        }}
      />

      <header className="absolute top-0 inset-x-0 h-[28px] px-3 z-50 flex items-center justify-between text-white text-[var(--text-sm)] bg-[rgba(18,20,28,0.26)] backdrop-blur-[28px] saturate-[180%] border-b-[0.5px] border-white/15">
        <div className="flex items-center gap-1">
          <span className="font-bold tracking-tight px-2">Irisoptic</span>
          {TOP_MENU_BUTTONS.map((item) => (
            <button
              key={item.key}
              type="button"
              onClick={(e) => {
                setMenuLeft(Math.max(12, e.currentTarget.getBoundingClientRect().left));
                setOpenMenu((prev) => (prev === item.key ? null : item.key));
              }}
              className={`px-2 py-0.5 rounded-[5px] leading-[20px] cursor-pointer transition-[background-color] duration-150 ${openMenu === item.key ? 'bg-white/25' : 'hover:bg-white/20'}`}
            >
              {item.label}
            </button>
          ))}
        </div>

        <div className="flex items-center gap-2.5">
          {activeSite && (
            <button type="button" onClick={() => store.runSiteBenchmark()} className={`${menuPillCls} tabular-nums`}>
              <span className="w-1.5 h-1.5 rounded-full bg-[var(--ok)]" />
              <span>{activeSite.name}</span>
              <span>{activeSite.latencyMs}ms</span>
            </button>
          )}
          <button type="button" onClick={() => store.setCommandPaletteOpen(true)} className={`${menuPillCls} tabular-nums`}>
            <Command className="w-3.5 h-3.5" />
            <span>K</span>
          </button>
          <button type="button" onClick={() => store.setTheme(store.theme === 'dark' ? 'light' : 'dark')} aria-label="切换深浅色主题" className={menuPillCls}>
            {store.theme === 'dark' ? <Moon className="w-3.5 h-3.5" /> : <Sun className="w-3.5 h-3.5" />}
            <span>{store.theme === 'dark' ? '深色' : '浅色'}</span>
          </button>
          <span className="font-medium tabular-nums px-1 leading-[20px]">{clockText}</span>
        </div>
      </header>

      {openMenu && (
        <div ref={menuPopoverRef} style={{ left: menuLeft }} className="fixed top-[31px] z-[70] lg-popover rounded-[12px] p-1.5 min-w-[224px]">
          {menuDefs[openMenu].map((entry) => (
            <button
              key={entry.label}
              type="button"
              onClick={() => { entry.action(); setOpenMenu(null); }}
              className="w-full flex items-center justify-between gap-4 px-2.5 py-1.5 rounded-[7px] text-[var(--text-sm)] text-[var(--fg-1)] hover:bg-[var(--accent)] hover:text-white cursor-pointer transition-[background-color,color] duration-100 text-left"
            >
              <span>{entry.label}</span>
              {entry.shortcut && <span className="opacity-70 tabular-nums">{entry.shortcut}</span>}
            </button>
          ))}
        </div>
      )}

      <main
        className={`absolute left-1/2 -translate-x-1/2 rounded-[var(--radius-win)] bg-[var(--bg-win)] border-[0.5px] border-[var(--glass-rim)] shadow-[0_28px_80px_rgba(0,0,0,0.34),0_4px_16px_rgba(0,0,0,0.12)] flex overflow-hidden z-20 transition-[top,width,height] duration-300 ease-[var(--spring)] ${
          windowExpanded ? 'top-[34px] w-[calc(100%-16px)] h-[calc(100%-44px)]' : 'top-[36px] w-[min(1340px,calc(100%-24px))] h-[calc(100%-50px)]'
        }`}
      >
        <aside className="w-[214px] shrink-0 lg-sidebar border-0 border-r border-[var(--hairline)] shadow-none flex flex-col px-2.5 pt-3 pb-2.5 z-20">
          <div className="group flex items-center gap-[7px] px-2 pb-3">
            <button type="button" aria-label="回到首页" onClick={() => { store.closeDetail(); store.setActiveTab('home'); }} className="w-3 h-3 rounded-full bg-[#ff5f57] border-[0.5px] border-black/15 cursor-pointer" />
            <button type="button" aria-label="最小化到画中画" onClick={handleTogglePip} className="w-3 h-3 rounded-full bg-[#febc2e] border-[0.5px] border-black/15 cursor-pointer" />
            <button type="button" aria-label="切换窗口尺寸" onClick={() => setWindowExpanded((v) => !v)} className="w-3 h-3 rounded-full bg-[#28c840] border-[0.5px] border-black/15 cursor-pointer" />
          </div>

          <button type="button" onClick={() => store.setCommandPaletteOpen(true)} className="lg-press-sm w-full flex items-center justify-between gap-2 px-2.5 py-1.5 mb-3 rounded-[9px] bg-[var(--subtle)] hover:bg-[var(--hover)] border border-[var(--hairline)] text-[var(--text-sm)] text-[var(--fg-2)] cursor-pointer transition-[background-color,color] duration-150">
            <span className="inline-flex items-center gap-2 truncate"><Search className="w-4 h-4 shrink-0 text-[var(--fg-3)]" /><span>全局搜索</span></span>
            <span className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums">⌘K</span>
          </button>

          <nav className="flex-1 overflow-y-auto iris-scroll space-y-4">
            {NAV_GROUPS.map((group) => (
              <div key={group.label} className="space-y-1">
                <div className="px-2.5 text-[var(--text-sm)] font-semibold text-[var(--fg-3)]">{group.label}</div>
                {group.items.map((item) => {
                  const Icon = item.icon;
                  const active = store.activeTab === item.tab;
                  return (
                    <button key={item.tab} type="button" onClick={() => store.setActiveTab(item.tab)} className={`w-full flex items-center gap-2.5 px-2.5 py-1.5 rounded-[8px] text-[var(--text-sm)] cursor-pointer transition-[background-color,color] duration-150 ${active ? 'bg-[var(--sel-pill)] text-[var(--accent)] font-semibold' : 'text-[var(--fg-1)] hover:bg-[var(--hover)] font-medium'}`}>
                      <Icon className={`w-4 h-4 shrink-0 ${active ? 'text-[var(--accent)]' : 'text-[var(--accent)] opacity-85'}`} />
                      <span className="truncate">{item.label}</span>
                    </button>
                  );
                })}
              </div>
            ))}
          </nav>

          <button type="button" onClick={() => store.setRepoModalOpen(true)} className="lg-press-sm mt-2 w-full rounded-[10px] p-2.5 bg-[var(--subtle)] hover:bg-[var(--hover)] border border-[var(--hairline)] text-left cursor-pointer transition-[background-color] duration-150">
            <div className="flex items-center justify-between gap-2">
              <span className="inline-flex items-center gap-1.5 text-[var(--text-sm)] font-semibold text-[var(--fg-1)] truncate"><Layers className="w-3.5 h-3.5 text-[var(--accent)] shrink-0" /><span className="truncate">{activeRepo?.name ?? '默认多仓'}</span></span>
              <span className="w-2 h-2 rounded-full bg-[var(--ok)] shrink-0" />
            </div>
            <div className="mt-0.5 text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums truncate">{activeSite?.name ?? '站源就绪'} · {activeRepo?.siteCount ?? store.sites.length} 站</div>
          </button>
        </aside>

        <div className="relative flex-1 min-w-0 h-full overflow-hidden bg-[var(--bg-win)]">
          <div className="w-full h-full overflow-y-auto iris-scroll">
            {store.activeTab === 'home' && <DesktopHomeView store={store} />}
            {store.activeTab === 'catalog' && <DesktopCatalogView store={store} />}
            {store.activeTab === 'live' && <div className="p-7 pb-[120px]"><LiveTheaterView store={store} mode="desktop" /></div>}
            {store.activeTab === 'search' && <div className="p-7 pb-[120px]"><MultiSiteSearchView store={store} mode="desktop" /></div>}
            {store.activeTab === 'library' && <DesktopLibraryView store={store} />}
            {store.activeTab === 'records' && <DesktopRecordsView store={store} />}
            {store.activeTab === 'connect' && <div className="p-7 pb-[96px]"><ConnectView store={store} mode="desktop" /></div>}
            {store.activeTab === 'settings' && <div className="p-7 pb-[96px]"><SettingsHub store={store} mode="desktop" /></div>}
          </div>

          <div className="absolute bottom-3.5 left-1/2 -translate-x-1/2 w-[min(740px,calc(100%-32px))] h-[54px] lg-capsule px-3.5 flex items-center justify-between gap-3 z-30">
            <button type="button" onClick={handleOpenFullscreen} className="flex items-center gap-2.5 min-w-0 flex-1 text-left cursor-pointer">
              <img src={capsuleThumb} alt={capsuleTitle} className="w-9 h-9 rounded-[8px] object-cover border border-[var(--hairline)] shrink-0" />
              <div className="min-w-0">
                <div className="text-[var(--text-sm)] font-semibold text-[var(--fg-1)] truncate leading-snug">{capsuleTitle}</div>
                <div className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums truncate leading-snug">{capsuleSub}</div>
              </div>
            </button>

            <div className="flex items-center gap-1 shrink-0">
              <button type="button" aria-label="上一集" onClick={() => handleStepEpisode(-1)} className="lg-press-sm p-2 rounded-full text-[var(--fg-2)] hover:text-[var(--fg-1)] hover:bg-[var(--hover)] cursor-pointer transition-[background-color,color] duration-150"><SkipBack className="w-4 h-4" /></button>
              <button type="button" aria-label={store.playerSession?.playing ? '暂停' : '播放'} onClick={handleTogglePlayOrResume} className="lg-press-sm w-9 h-9 rounded-full bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white flex items-center justify-center cursor-pointer transition-[background-color,transform] duration-150">
                {store.playerSession?.playing ? <Pause className="w-4 h-4 fill-current" /> : <Play className="w-4 h-4 fill-current translate-x-[0.5px]" />}
              </button>
              <button type="button" aria-label="下一集" onClick={() => handleStepEpisode(1)} className="lg-press-sm p-2 rounded-full text-[var(--fg-2)] hover:text-[var(--fg-1)] hover:bg-[var(--hover)] cursor-pointer transition-[background-color,color] duration-150"><SkipForward className="w-4 h-4" /></button>
            </div>

            <div className="flex items-center gap-1 shrink-0 border-l border-[var(--hairline)] pl-2.5">
              <button type="button" title="进入全屏影院播放" aria-label="进入全屏影院播放" onClick={handleOpenFullscreen} className="lg-press-sm p-2 rounded-full text-[var(--fg-2)] hover:text-[var(--fg-1)] hover:bg-[var(--hover)] cursor-pointer transition-[background-color,color] duration-150"><Maximize2 className="w-4 h-4" /></button>
              <button type="button" title="无边框画中画 (⇧⌘M)" aria-label="无边框画中画" onClick={handleTogglePip} className={`lg-press-sm p-2 rounded-full cursor-pointer transition-[background-color,color] duration-150 ${store.playerSession?.pipMode ? 'bg-[var(--sel-pill)] text-[var(--accent)]' : 'text-[var(--fg-2)] hover:text-[var(--fg-1)] hover:bg-[var(--hover)]'}`}><PictureInPicture2 className="w-4 h-4" /></button>
              <button type="button" title="检视器抽屉 (⌘L)" aria-label="检视器抽屉" onClick={() => store.setInspectorOpen(!store.inspectorOpen)} className={`lg-press-sm p-2 rounded-full cursor-pointer transition-[background-color,color] duration-150 ${store.inspectorOpen ? 'bg-[var(--sel-pill)] text-[var(--accent)]' : 'text-[var(--fg-2)] hover:text-[var(--fg-1)] hover:bg-[var(--hover)]'}`}><ListVideo className="w-4 h-4" /></button>
            </div>
          </div>
        </div>

        <aside
          aria-hidden={!store.inspectorOpen}
          className={`lg-sidebar border-0 border-l border-[var(--hairline)] shadow-none shrink-0 flex flex-col overflow-hidden transition-[width,opacity] duration-300 ease-[var(--spring)] ${store.inspectorOpen ? 'w-[308px] opacity-100' : 'w-0 opacity-0 pointer-events-none border-l-0'}`}
        >
          <div className="w-[308px] h-full flex flex-col">
            <div className="px-3.5 py-3 border-b border-[var(--hairline)] flex items-center justify-between gap-2">
              <SegmentedControl compact options={INSPECTOR_OPTIONS} value={inspectorTab} onChange={setInspectorTab} />
              <button type="button" aria-label="关闭检视器" onClick={() => store.setInspectorOpen(false)} className="lg-press-sm p-1.5 rounded-full text-[var(--fg-2)] hover:text-[var(--fg-1)] hover:bg-[var(--hover)] cursor-pointer transition-[background-color,color] duration-150"><X className="w-4 h-4" /></button>
            </div>

            {inspectorTab === 'queue' ? (
              <div className="flex-1 overflow-y-auto iris-scroll p-3.5 space-y-3">
                {activeTitle && (
                  <div className="flex items-center gap-3 pb-3 border-b border-[var(--hairline)]">
                    <img src={activeTitle.poster} alt={activeTitle.title} className="w-12 h-16 rounded-[8px] object-cover border border-[var(--hairline)] shrink-0" />
                    <div className="min-w-0 space-y-0.5">
                      <div className="text-[var(--text-body)] font-semibold text-[var(--fg-1)] truncate">{activeTitle.title}</div>
                      <div className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums truncate">{activeLine?.name ?? '默认线路'} · {activeLine?.quality ?? activeTitle.quality}</div>
                    </div>
                  </div>
                )}
                <div className="space-y-1.5">
                  {episodes.map((ep) => {
                    const isCurrent = ep.index === currentEpIndex;
                    return (
                      <button
                        key={ep.index}
                        type="button"
                        onClick={() => { if (activeTitle) store.startVodPlayback(activeTitle.id, activeLine?.id, ep.index); }}
                        className={`w-full flex items-center justify-between gap-2 px-3 py-2 rounded-[10px] text-[var(--text-sm)] text-left cursor-pointer transition-[background-color,color,border-color] duration-150 border ${isCurrent ? 'bg-[var(--sel-pill)] text-[var(--accent)] border-[var(--glass-rim)] font-semibold' : 'bg-[var(--subtle)] text-[var(--fg-1)] border-transparent hover:bg-[var(--hover)]'}`}
                      >
                        <span className="truncate">{ep.label}{ep.title ? ` · ${ep.title}` : ''}</span>
                        <span className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums shrink-0">{formatSec(ep.durationSec)}</span>
                      </button>
                    );
                  })}
                </div>
              </div>
            ) : (
              <div className="flex-1 overflow-y-auto iris-scroll p-4 space-y-4">
                <div className="rounded-[12px] bg-[var(--subtle)] border border-[var(--hairline)] divide-y divide-[var(--hairline)]">
                  {[
                    { label: '播放引擎', value: store.playerPrefs.engine === 'libmpv' ? 'libmpv 桌面内核' : 'ExoPlayer' },
                    { label: '解码模式', value: store.playerPrefs.preferSoftwareDecode ? '多核软件解码' : 'GPU 硬件加速' },
                    { label: '桌面 HDR', value: store.playerPrefs.nativeHdrDesktop ? 'D3D11 原生直通' : 'SDR 色域映射' },
                    { label: '画质与比例', value: `${store.playerPrefs.resolution} · ${store.playerPrefs.aspect}` },
                    { label: '播放倍速', value: `${store.playerPrefs.speed}×` },
                  ].map((row) => (
                    <div key={row.label} className="flex items-center justify-between gap-2 px-3 py-2.5 text-[var(--text-sm)]">
                      <span className="text-[var(--fg-3)]">{row.label}</span>
                      <span className="text-[var(--fg-1)] font-medium tabular-nums">{row.value}</span>
                    </div>
                  ))}
                </div>

                <div className="rounded-[12px] bg-[var(--subtle)] border border-[var(--hairline)] p-3 space-y-2.5">
                  <div className="flex items-center justify-between text-[var(--text-sm)]">
                    <span className="text-[var(--fg-2)]">字幕时间偏移</span>
                    <span className="font-semibold text-[var(--fg-1)] tabular-nums">{store.playerPrefs.subtitleDelaySec >= 0 ? `+${store.playerPrefs.subtitleDelaySec.toFixed(1)}` : store.playerPrefs.subtitleDelaySec.toFixed(1)} s</span>
                  </div>
                  <div className="flex items-center gap-2">
                    <button type="button" onClick={() => store.updatePlayerPrefs({ subtitleDelaySec: Number((store.playerPrefs.subtitleDelaySec - 0.5).toFixed(1)) })} className="flex-1 py-1.5 rounded-[8px] bg-[var(--bg-elev)] border border-[var(--hairline)] text-[var(--text-sm)] text-[var(--fg-1)] tabular-nums cursor-pointer hover:bg-[var(--hover)] transition-[background-color] duration-150">-0.5s</button>
                    <button type="button" onClick={() => store.updatePlayerPrefs({ subtitleDelaySec: 0 })} className="px-3 py-1.5 rounded-[8px] bg-[var(--bg-elev)] border border-[var(--hairline)] text-[var(--text-sm)] text-[var(--fg-2)] cursor-pointer hover:bg-[var(--hover)] transition-[background-color] duration-150">归零</button>
                    <button type="button" onClick={() => store.updatePlayerPrefs({ subtitleDelaySec: Number((store.playerPrefs.subtitleDelaySec + 0.5).toFixed(1)) })} className="flex-1 py-1.5 rounded-[8px] bg-[var(--bg-elev)] border border-[var(--hairline)] text-[var(--text-sm)] text-[var(--fg-1)] tabular-nums cursor-pointer hover:bg-[var(--hover)] transition-[background-color] duration-150">+0.5s</button>
                  </div>
                </div>

                <button type="button" onClick={() => store.setActiveTab('settings')} className="lg-press w-full py-2.5 rounded-full bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white text-[var(--text-sm)] font-medium cursor-pointer transition-[background-color,transform] duration-150">
                  打开完整播放与解码设置
                </button>
              </div>
            )}
          </div>
        </aside>

        <AnimatePresence>
          {store.detailTitleId && (
            <motion.div
              key={store.detailTitleId}
              initial={{ opacity: 0, y: 14, scale: 0.99 }}
              animate={{ opacity: 1, y: 0, scale: 1 }}
              exit={{ opacity: 0, y: 10, scale: 0.99 }}
              transition={{ duration: 0.24, ease: [0.22, 1, 0.36, 1] }}
              className="absolute inset-0 z-40 rounded-[var(--radius-win)] overflow-hidden"
            >
              <TitleDetailView store={store} mode="desktop" />
            </motion.div>
          )}
        </AnimatePresence>
      </main>

      <CinemaPlayerView store={store} mode="desktop" />
    </div>
  );
}
