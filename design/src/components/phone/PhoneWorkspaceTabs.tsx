import { useEffect, useMemo, useState } from 'react';
import {
  Bookmark,
  ChevronRight,
  EyeOff,
  FolderOpen,
  HardDrive,
  Layers,
  Loader2,
  Moon,
  Play,
  Plus,
  QrCode,
  Radio,
  RefreshCw,
  Search,
  Server,
  Sun,
  Trash2,
  Tv,
  Wifi,
  X,
} from 'lucide-react';
import { ART_URL, LIVE_GROUPS } from '../../data/catalog';
import type { SharedIrisState } from '../../lib/appContext';
import {
  buildConcurrentSitePlans,
  sortSearchQueueGroups,
  type SubSiteResultItem,
} from '../../lib/tvboxLogic';
import { AppleSwitch, QrMatrix } from '../shared/AppleSwitch';
import {
  AppUpdateSection,
  BackupRestoreSection,
  CredentialsMountsSection,
  PanAccountsSection,
  SourcePackSection,
  TmdbConfigSection,
} from '../shared/SettingsModules';

/* ============================================================================
   MOBILE LIVE TAB (Header + Sources + Group Tabs + Rows + Custom Channel Modal)
   ============================================================================ */
export function PhoneLiveTab({ state }: { state: SharedIrisState }) {
  const {
    liveSources,
    activeLiveSourceId,
    onSelectLiveSource,
    liveChannels,
    onAddCustomChannel,
    onRemoveCustomChannel,
    onPlayChannel,
    onNotify,
  } = state;

  const [groupIdx, setGroupIdx] = useState(0);
  const [modalOpen, setModalOpen] = useState(false);
  const [name, setName] = useState('');
  const [url, setUrl] = useState('');
  const [protocol, setProtocol] = useState<'HLS' | 'FLV' | 'RTMP'>('HLS');

  const customChannels = useMemo(
    () => liveChannels.filter((c) => c.isCustom || c.g === 4),
    [liveChannels]
  );

  const visibleChannels = useMemo(() => {
    if (groupIdx === 4) return customChannels;
    return liveChannels.filter((c) => c.g === groupIdx && !c.isCustom);
  }, [liveChannels, customChannels, groupIdx]);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim() || !url.trim()) return;
    onAddCustomChannel(name.trim(), '自建直连', url.trim(), protocol);
    setName('');
    setUrl('');
    setModalOpen(false);
    setGroupIdx(4);
  };

  return (
    <div className="relative flex h-full flex-col overflow-hidden pt-11">
      {/* Header */}
      <div className="flex items-center justify-between px-4 pb-3">
        <div>
          <h1 className="text-[20px] font-bold tracking-[-0.02em]">电视直播</h1>
          <p className="font-tech text-[11px] text-[var(--ink-3)]">
            实时 EPG · 支持 M3U / IPv6 组播与直连频道
          </p>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => onNotify('已刷新手机端直播 EPG 与低延迟节点')}
            aria-label="刷新直播列表"
            className="btn-ui-subtle flex h-9 w-9 items-center justify-center rounded-full"
          >
            <RefreshCw className="h-4 w-4" />
          </button>
          <button
            type="button"
            onClick={() => setModalOpen(true)}
            aria-label="添加自定义直播频道"
            className="btn-primary-ui flex h-9 w-9 items-center justify-center rounded-full"
          >
            <Plus className="h-4.5 w-4.5" />
          </button>
        </div>
      </div>

      {/* Live Source Chips */}
      <div className="no-scrollbar flex shrink-0 items-center gap-2 overflow-x-auto px-4 pb-2.5">
        {liveSources.map((src) => {
          const active = src.id === activeLiveSourceId;
          return (
            <button
              key={src.id}
              type="button"
              onClick={() => onSelectLiveSource(src.id)}
              className={`flex h-8 shrink-0 items-center gap-1.5 rounded-full px-3 text-[12px] font-semibold whitespace-nowrap transition-colors ${
                active ? 'btn-primary-ui' : 'btn-ui-subtle text-[var(--ink-2)]'
              }`}
            >
              <Radio className="h-3 w-3" />
              <span>{src.name}</span>
            </button>
          );
        })}
      </div>

      {/* Underline Group Tabs */}
      <div className="no-scrollbar flex shrink-0 items-center gap-4 overflow-x-auto border-b border-[var(--hairline)] px-4">
        {[...LIVE_GROUPS, '自建直连'].map((grp, idx) => {
          const active = groupIdx === idx;
          return (
            <button
              key={grp}
              type="button"
              onClick={() => setGroupIdx(idx)}
              className={`relative shrink-0 py-2.5 text-[13px] font-semibold whitespace-nowrap transition-colors ${
                active ? 'text-[var(--ink-1)]' : 'text-[var(--ink-3)]'
              }`}
            >
              {grp}
              {idx === 4 && customChannels.length > 0 ? ` (${customChannels.length})` : ''}
              {active && <span className="prism-underline absolute right-0 bottom-0 left-0 h-[2.5px] rounded-full" />}
            </button>
          );
        })}
      </div>

      {/* Channel Rows */}
      <div className="no-scrollbar flex-1 space-y-2.5 overflow-y-auto px-4 pt-3 pb-24">
        {visibleChannels.length === 0 ? (
          <div className="surface-glass flex flex-col items-center justify-center rounded-[18px] py-14 text-center">
            <Tv className="h-9 w-9 text-[var(--ink-3)] opacity-60" />
            <div className="mt-2.5 text-[14px] font-bold">暂无自建直连频道</div>
            <button
              type="button"
              onClick={() => setModalOpen(true)}
              className="btn-primary-ui mt-3 h-9 rounded-full px-4 text-[12.5px] font-semibold"
            >
              + 添加自定义频道
            </button>
          </div>
        ) : (
          visibleChannels.map((ch) => (
            <div
              key={ch.id}
              className="surface-glass flex items-center justify-between gap-3 rounded-[16px] p-3"
            >
              <button
                type="button"
                onClick={() => onPlayChannel(ch)}
                className="min-w-0 flex-1 text-left"
              >
                <div className="flex items-center gap-2">
                  <span className="font-tech text-[11.5px] font-bold text-[var(--accent)]">
                    {ch.no}
                  </span>
                  <span className="truncate text-[14px] font-bold">{ch.name}</span>
                  <span className="font-tech rounded bg-[var(--surface-subtle)] px-1.5 py-0.5 text-[9.5px] font-semibold text-[var(--ink-2)]">
                    {ch.q}
                  </span>
                </div>
                <div className="mt-1 truncate text-[12px] text-[var(--ink-2)]">
                  正在播：{ch.now}
                </div>
                <div className="mt-1.5 flex items-center gap-2">
                  <div className="h-1 flex-1 overflow-hidden rounded-full bg-[var(--hairline)]">
                    <div
                      className="prism-progress h-full"
                      style={{ width: `${Math.round(ch.pct * 100)}%` }}
                    />
                  </div>
                  <span className="font-tech shrink-0 text-[10.5px] text-[var(--ink-3)]">
                    {ch.protocol ?? 'HLS'}
                  </span>
                </div>
              </button>

              <div className="flex shrink-0 items-center gap-1.5">
                {ch.isCustom && (
                  <button
                    type="button"
                    onClick={() => onRemoveCustomChannel(ch.id)}
                    aria-label={`删除 ${ch.name}`}
                    className="btn-ui-subtle flex h-8.5 w-8.5 items-center justify-center rounded-full text-[var(--danger)]"
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                )}
                <button
                  type="button"
                  onClick={() => onPlayChannel(ch)}
                  aria-label={`播放 ${ch.name}`}
                  className="btn-primary-ui flex h-9 w-9 items-center justify-center rounded-full"
                >
                  <Play className="ml-0.5 h-4 w-4 fill-current" />
                </button>
              </div>
            </div>
          ))
        )}
      </div>

      {/* Add Custom Channel Dialog */}
      {modalOpen && (
        <div
          onClick={() => setModalOpen(false)}
          className="animate-overlay-in absolute inset-0 z-50 flex items-end justify-center bg-black/58 backdrop-blur-xs"
        >
          <form
            onSubmit={handleSubmit}
            onClick={(e) => e.stopPropagation()}
            className="animate-sheet-in surface-sheet w-full space-y-3 rounded-t-[24px] px-4 pt-4 pb-7 text-[var(--ink-1)]"
          >
            <div className="mx-auto h-1 w-10 rounded-full bg-[var(--hairline-strong)]" />
            <div className="flex items-center justify-between">
              <h3 className="text-[16px] font-bold">添加自定义直播频道</h3>
              <button
                type="button"
                onClick={() => setModalOpen(false)}
                className="btn-ui-subtle flex h-8 w-8 items-center justify-center rounded-full"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <input
              type="text"
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="频道名称（如：CCTV-5+ 体育）"
              className="h-10 w-full rounded-[12px] border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-3.5 text-[13px] focus:border-[var(--accent)] focus:outline-none"
            />
            <input
              type="text"
              value={url}
              onChange={(e) => setUrl(e.target.value)}
              placeholder="直连地址 http://... 或 rtmp://..."
              className="font-tech h-10 w-full rounded-[12px] border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-3.5 text-[12px] focus:border-[var(--accent)] focus:outline-none"
            />
            <div className="flex items-center gap-2">
              {(['HLS', 'FLV', 'RTMP'] as const).map((p) => (
                <button
                  key={p}
                  type="button"
                  onClick={() => setProtocol(p)}
                  className={`font-tech h-8 flex-1 rounded-full text-[12px] font-semibold ${
                    protocol === p ? 'btn-primary-ui' : 'btn-ui-subtle text-[var(--ink-2)]'
                  }`}
                >
                  {p}
                </button>
              ))}
            </div>
            <button
              type="submit"
              className="btn-primary-ui h-11 w-full rounded-full text-[13.5px] font-semibold"
            >
              保存并加入自建直连
            </button>
          </form>
        </div>
      )}
    </div>
  );
}

/* ============================================================================
   MOBILE SEARCH TAB (1:1 MobileSearchScreen.kt)
   ============================================================================ */
export function PhoneSearchTab({
  state,
  initialQuery = '',
}: {
  state: SharedIrisState;
  initialQuery?: string;
}) {
  const {
    titles,
    sites,
    searchHistory,
    onAddSearchHistory,
    onRemoveSearchHistory,
    onClearSearchHistory,
    onOpenVodDetail,
  } = state;

  const [inputQuery, setInputQuery] = useState(initialQuery);
  const [activeQuery, setActiveQuery] = useState(initialQuery);
  const [selectedSiteId, setSelectedSiteId] = useState('all');
  const [resolvedIds, setResolvedIds] = useState<Set<string>>(() => new Set());
  const [runSeed, setRunSeed] = useState(0);

  useEffect(() => {
    if (initialQuery) {
      setInputQuery(initialQuery);
      setActiveQuery(initialQuery);
      setRunSeed((n) => n + 1);
    }
  }, [initialQuery]);

  const plans = useMemo(
    () => (activeQuery.trim() ? buildConcurrentSitePlans(activeQuery, null, titles, sites) : []),
    [activeQuery, titles, sites]
  );

  useEffect(() => {
    if (!activeQuery.trim()) {
      setResolvedIds(new Set());
      return;
    }
    setResolvedIds(new Set());
    const timers: number[] = [];
    plans.forEach((p) => {
      const id = window.setTimeout(() => {
        setResolvedIds((prev) => {
          const next = new Set(prev);
          next.add(p.siteId);
          return next;
        });
      }, p.delayMs);
      timers.push(id);
    });
    return () => timers.forEach((t) => window.clearTimeout(t));
  }, [activeQuery, plans, runSeed]);

  const sortedPlans = useMemo(
    () => sortSearchQueueGroups(plans, resolvedIds),
    [plans, resolvedIds]
  );

  const visibleResults: SubSiteResultItem[] = useMemo(() => {
    const out: SubSiteResultItem[] = [];
    for (const p of sortedPlans) {
      if (!resolvedIds.has(p.siteId)) continue;
      if (selectedSiteId !== 'all' && p.siteId !== selectedSiteId) continue;
      out.push(...p.results);
    }
    return out;
  }, [sortedPlans, resolvedIds, selectedSiteId]);

  const progressPct = plans.length > 0 ? Math.round((resolvedIds.size / plans.length) * 100) : 0;

  const submit = (q: string) => {
    const clean = q.trim();
    if (!clean) return;
    setInputQuery(clean);
    setActiveQuery(clean);
    setSelectedSiteId('all');
    setRunSeed((n) => n + 1);
    onAddSearchHistory(clean);
  };

  return (
    <div className="flex h-full flex-col overflow-hidden pt-11">
      {/* Header + Search Input */}
      <div className="px-4 pb-2.5">
        <div className="mb-2.5 flex items-center justify-between">
          <h1 className="text-[20px] font-bold tracking-[-0.02em]">聚合检索</h1>
          {activeQuery && (
            <button
              type="button"
              onClick={() => setRunSeed((n) => n + 1)}
              aria-label="重新并发搜索"
              className="btn-ui-subtle flex h-8 w-8 items-center justify-center rounded-full"
            >
              <RefreshCw className="h-3.5 w-3.5" />
            </button>
          )}
        </div>

        <form
          onSubmit={(e) => {
            e.preventDefault();
            submit(inputQuery);
          }}
          className="surface-glass flex h-11 items-center gap-2 rounded-full px-3.5"
        >
          <Search className="h-4 w-4 shrink-0 text-[var(--accent)]" />
          <input
            type="text"
            value={inputQuery}
            onChange={(e) => setInputQuery(e.target.value)}
            placeholder="搜片名、首字母（如 MCJJ / 繁花）"
            className="min-w-0 flex-1 bg-transparent text-[13.5px] text-[var(--ink-1)] placeholder:text-[var(--ink-3)] focus:outline-none"
          />
          {inputQuery && (
            <button
              type="button"
              onClick={() => {
                setInputQuery('');
                setActiveQuery('');
              }}
              aria-label="清空输入"
              className="text-[var(--ink-3)]"
            >
              <X className="h-4 w-4" />
            </button>
          )}
          <button
            type="submit"
            className="btn-primary-ui h-7.5 shrink-0 rounded-full px-3 text-[12px] font-semibold"
          >
            搜索
          </button>
        </form>
      </div>

      {/* 3px Prism Progress Bar */}
      <div className="h-[3px] w-full bg-[var(--hairline)]">
        {activeQuery && (
          <div className="prism-progress h-full transition-all duration-300" style={{ width: `${progressPct}%` }} />
        )}
      </div>

      {/* Sliding-Pill Horizontal Site Rail when searching */}
      {activeQuery && (
        <div className="no-scrollbar flex shrink-0 items-center gap-1.5 overflow-x-auto border-b border-[var(--hairline)] px-4 py-2.5">
          <button
            type="button"
            onClick={() => setSelectedSiteId('all')}
            className={`h-8 shrink-0 rounded-full px-3 text-[12px] font-semibold whitespace-nowrap ${
              selectedSiteId === 'all' ? 'btn-primary-ui' : 'btn-ui-subtle text-[var(--ink-2)]'
            }`}
          >
            全部站源 ({visibleResults.length})
          </button>
          {sortedPlans.map((p) => {
            const done = resolvedIds.has(p.siteId);
            const active = selectedSiteId === p.siteId;
            return (
              <button
                key={p.siteId}
                type="button"
                onClick={() => setSelectedSiteId(p.siteId)}
                className={`flex h-8 shrink-0 items-center gap-1.5 rounded-full px-3 text-[12px] font-semibold whitespace-nowrap ${
                  active ? 'btn-primary-ui' : 'btn-ui-subtle text-[var(--ink-2)]'
                }`}
              >
                {!done ? (
                  <Loader2 className="h-3 w-3 animate-spin" />
                ) : (
                  <span
                    className={`h-1.5 w-1.5 rounded-full ${
                      p.results.length > 0 ? 'bg-[var(--ok)]' : 'bg-[var(--ink-3)]/40'
                    }`}
                  />
                )}
                <span>{p.siteName}</span>
                {done && <span className="font-tech text-[10.5px] opacity-75">{p.results.length}</span>}
              </button>
            );
          })}
        </div>
      )}

      {/* Results or Idle History & Hot Terms */}
      <div className="no-scrollbar flex-1 overflow-y-auto px-4 pt-3 pb-24">
        {!activeQuery ? (
          <div className="space-y-5">
            {searchHistory.length > 0 && (
              <div>
                <div className="mb-2 flex items-center justify-between">
                  <span className="text-[13px] font-bold">搜索历史</span>
                  <button
                    type="button"
                    onClick={onClearSearchHistory}
                    className="text-[12px] text-[var(--ink-3)] hover:text-[var(--ink-1)]"
                  >
                    清空
                  </button>
                </div>
                <div className="flex flex-wrap gap-2">
                  {searchHistory.map((q) => (
                    <div
                      key={q}
                      className="btn-ui-subtle flex items-center gap-1 rounded-full pl-3 pr-1.5 py-1 text-[12px]"
                    >
                      <button type="button" onClick={() => submit(q)} className="font-medium">
                        {q}
                      </button>
                      <button
                        type="button"
                        onClick={() => onRemoveSearchHistory(q)}
                        aria-label={`移除 ${q}`}
                        className="text-[var(--ink-3)]"
                      >
                        <X className="h-3 w-3" />
                      </button>
                    </div>
                  ))}
                </div>
              </div>
            )}

            <div>
              <div className="mb-2.5 text-[13px] font-bold">全站热搜榜单</div>
              <div className="space-y-2">
                {titles.slice(0, 6).map((t, idx) => (
                  <button
                    key={t.id}
                    type="button"
                    onClick={() => submit(t.t)}
                    className="surface-glass flex w-full items-center gap-3 rounded-[14px] p-2.5 text-left"
                  >
                    <span className="font-editorial-num w-5 text-center text-[16px] text-[var(--accent)]">
                      {idx + 1}
                    </span>
                    <img
                      src={ART_URL[t.po]}
                      alt={t.t}
                      referrerPolicy="no-referrer"
                      className="h-12 w-8.5 shrink-0 rounded-[6px] object-cover"
                    />
                    <div className="min-w-0 flex-1">
                      <div className="truncate text-[13.5px] font-bold">{t.t}</div>
                      <div className="font-tech truncate text-[11px] text-[var(--ink-3)]">
                        {t.score}分 · {t.genre} · {t.site}
                      </div>
                    </div>
                    <Search className="h-3.5 w-3.5 shrink-0 text-[var(--ink-3)]" />
                  </button>
                ))}
              </div>
            </div>
          </div>
        ) : (
          <div className="grid grid-cols-3 gap-2.5">
            {visibleResults.map((res) => (
              <button
                key={res.id}
                type="button"
                onClick={() => onOpenVodDetail(res.title, res.siteId, true)}
                className="group text-left"
              >
                <div className="relative aspect-[2/3] overflow-hidden rounded-[10px] border border-[var(--hairline)] bg-black/10">
                  <img
                    src={ART_URL[res.title.po]}
                    alt={res.title.t}
                    referrerPolicy="no-referrer"
                    className="h-full w-full object-cover"
                  />
                  <span className="absolute top-1.5 left-1.5 rounded-full bg-black/75 px-1.5 py-0.5 text-[9px] font-semibold text-[#7ae2ec]">
                    {res.siteName}
                  </span>
                  <span className="font-tech absolute right-1.5 bottom-1.5 rounded bg-black/75 px-1 py-0.5 text-[9px] text-white">
                    {res.quality}
                  </span>
                </div>
                <div className="mt-1.5 truncate text-[12px] font-bold">{res.title.t}</div>
                <div className="font-tech truncate text-[10px] text-[var(--ink-3)]">
                  {res.note} · {res.latencyMs}ms
                </div>
              </button>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}

/* ============================================================================
   MOBILE MINE & SETTINGS TAB (收藏 | 历史 | 本地与连接 | 设置)
   ============================================================================ */
export type PhoneMineSubTab = 'fav' | 'history' | 'local' | 'settings';

export function PhoneMineTab({
  state,
  subTab,
  onSelectSubTab,
}: {
  state: SharedIrisState;
  subTab: PhoneMineSubTab;
  onSelectSubTab: (t: PhoneMineSubTab) => void;
}) {
  const {
    titles,
    theme,
    onSetTheme,
    activeRepo,
    activeSite,
    favorites,
    onToggleFavorite,
    watchRecords,
    onDeleteWatchRecord,
    onClearWatchRecords,
    mounts,
    lanOnline,
    lanUrl,
    onToggleLanServer,
    homeRecommendMode,
    onSetHomeRecommendMode,
    playbackPrefs,
    onUpdatePlaybackPrefs,
    onAddLocalMedia,
    onOpenTmdbDetail,
    onOpenRepoModal,
    onPlayTitle,
    onNotify,
  } = state;

  const [showQr, setShowQr] = useState(false);

  const favTitles = useMemo(
    () => titles.filter((t) => favorites.has(t.id)),
    [titles, favorites]
  );

  return (
    <div className="flex h-full flex-col overflow-hidden pt-11">
      <div className="px-4 pb-2.5">
        <h1 className="text-[20px] font-bold tracking-[-0.02em]">我的与设置</h1>
      </div>

      {/* 4 Underline Glass Capsule Tabs */}
      <div className="grid shrink-0 grid-cols-4 border-b border-[var(--hairline)] px-3">
        {(
          [
            { id: 'fav', label: '收藏' },
            { id: 'history', label: '历史' },
            { id: 'local', label: '本地与连接' },
            { id: 'settings', label: '设置' },
          ] as const
        ).map((t) => {
          const active = subTab === t.id;
          return (
            <button
              key={t.id}
              type="button"
              onClick={() => onSelectSubTab(t.id)}
              className={`relative py-2.5 text-[12.5px] font-semibold transition-colors ${
                active ? 'text-[var(--ink-1)]' : 'text-[var(--ink-3)]'
              }`}
            >
              {t.label}
              {active && (
                <span className="prism-underline absolute right-2 bottom-0 left-2 h-[2.5px] rounded-full" />
              )}
            </button>
          );
        })}
      </div>

      {/* Scrollable Body */}
      <div className="no-scrollbar flex-1 overflow-y-auto px-4 pt-3.5 pb-24">
        {/* 1. 收藏 */}
        {subTab === 'fav' && (
          <div className="space-y-3">
            <div className="flex items-center justify-between text-[13px] font-bold">
              <span>收藏片单 · {favTitles.length} 部</span>
            </div>
            {favTitles.length === 0 ? (
              <div className="surface-glass rounded-[16px] py-12 text-center text-[13px] text-[var(--ink-3)]">
                暂无收藏影片
              </div>
            ) : (
              favTitles.map((item) => (
                <div
                  key={item.id}
                  className="surface-glass flex items-center justify-between gap-3 rounded-[15px] p-2.5"
                >
                  <button
                    type="button"
                    onClick={() => onOpenTmdbDetail(item)}
                    className="flex min-w-0 flex-1 items-center gap-3 text-left"
                  >
                    <img
                      src={ART_URL[item.po]}
                      alt={item.t}
                      referrerPolicy="no-referrer"
                      className="h-16 w-11 shrink-0 rounded-[8px] object-cover"
                    />
                    <div className="min-w-0">
                      <div className="truncate text-[14px] font-bold">{item.t}</div>
                      <div className="font-tech mt-0.5 truncate text-[11px] text-[var(--ink-3)]">
                        {item.score}分 · {item.year} · {item.type}
                      </div>
                      <div className="mt-0.5 truncate text-[11px] text-[var(--accent)]">
                        {item.site}
                      </div>
                    </div>
                  </button>
                  <button
                    type="button"
                    onClick={() => onToggleFavorite(item.id)}
                    aria-label={`取消收藏 ${item.t}`}
                    className="btn-ui-subtle flex h-8.5 w-8.5 shrink-0 items-center justify-center rounded-full text-[var(--accent)]"
                  >
                    <Bookmark className="h-4 w-4 fill-current" />
                  </button>
                </div>
              ))
            )}
          </div>
        )}

        {/* 2. 历史 */}
        {subTab === 'history' && (
          <div className="space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2 text-[13px] font-bold">
                <span>观看记录 · {watchRecords.length} 条</span>
                {playbackPrefs.incognitoMode && (
                  <span className="inline-flex items-center gap-1 rounded-full bg-[var(--warn)]/16 px-2 py-0.5 text-[10.5px] text-[var(--warn)]">
                    <EyeOff className="h-3 w-3" />
                    无痕中
                  </span>
                )}
              </div>
              {watchRecords.length > 0 && (
                <button
                  type="button"
                  onClick={onClearWatchRecords}
                  className="text-[12px] font-semibold text-[var(--danger)]"
                >
                  清空记录
                </button>
              )}
            </div>

            {watchRecords.length === 0 ? (
              <div className="surface-glass rounded-[16px] py-12 text-center text-[13px] text-[var(--ink-3)]">
                暂无观看记录
              </div>
            ) : (
              watchRecords.map((rec) => {
                const title = titles.find((t) => t.id === rec.titleId) ?? titles[0];
                return (
                  <div
                    key={rec.id}
                    className="surface-glass flex items-center justify-between gap-2.5 rounded-[15px] p-2.5"
                  >
                    <button
                      type="button"
                      onClick={() => onPlayTitle(title, rec.episode, rec.siteName)}
                      className="flex min-w-0 flex-1 items-center gap-3 text-left"
                    >
                      <div className="relative h-[44px] w-[74px] shrink-0 overflow-hidden rounded-[8px] bg-black">
                        <img
                          src={ART_URL[rec.bd]}
                          alt={rec.title}
                          referrerPolicy="no-referrer"
                          className="h-full w-full object-cover"
                        />
                        <div className="absolute right-0 bottom-0 left-0 h-[2.5px] bg-white/25">
                          <div
                            className="prism-progress h-full"
                            style={{ width: `${Math.round(rec.progressPct * 100)}%` }}
                          />
                        </div>
                      </div>
                      <div className="min-w-0">
                        <div className="truncate text-[13.5px] font-bold">{rec.title}</div>
                        <div className="font-tech mt-0.5 truncate text-[11px] text-[var(--ink-3)]">
                          {rec.totalEpisodes > 1 ? `第 ${String(rec.episode).padStart(2, '0')} 集` : '院线正片'} · {rec.remainingText}
                        </div>
                        <div className="truncate text-[10.5px] text-[var(--ink-3)]">
                          {rec.siteName} · {rec.dayBucket}
                        </div>
                      </div>
                    </button>
                    <button
                      type="button"
                      onClick={() => onDeleteWatchRecord(rec.id)}
                      aria-label={`删除观看记录 ${rec.title}`}
                      className="btn-ui-subtle flex h-8 w-8 shrink-0 items-center justify-center rounded-full text-[var(--ink-3)]"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  </div>
                );
              })
            )}
          </div>
        )}

        {/* 3. 本地与连接 */}
        {subTab === 'local' && (
          <div className="space-y-3.5">
            <button
              type="button"
              onClick={() => {
                onAddLocalMedia('Camera_4K_HDR_Clip.mp4');
                onPlayTitle(titles[0], 1, '本地存储 · ExoPlayer');
              }}
              className="surface-glass flex w-full items-center justify-between rounded-[16px] p-4 text-left"
            >
              <div className="flex items-center gap-3">
                <div className="flex h-10 w-10 items-center justify-center rounded-full bg-[var(--accent-soft)] text-[var(--accent)]">
                  <FolderOpen className="h-5 w-5" />
                </div>
                <div>
                  <div className="text-[14px] font-bold">选择本地视频播放</div>
                  <div className="text-[11.5px] text-[var(--ink-3)]">支持 MKV / MP4 / 原盘外挂 ASS 字幕</div>
                </div>
              </div>
              <ChevronRight className="h-4 w-4 text-[var(--ink-3)]" />
            </button>

            <div className="surface-glass space-y-3 rounded-[16px] p-4">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2.5">
                  <Wifi className="h-4.5 w-4.5 text-[var(--accent)]" />
                  <div>
                    <div className="text-[14px] font-bold">本机核心状态</div>
                    <div className="font-tech text-[11px] text-[var(--ink-3)]">
                      局域网 192.168.1.31 · {lanOnline ? '已连接' : '已暂停'}
                    </div>
                  </div>
                </div>
                <AppleSwitch
                  checked={lanOnline}
                  onChange={onToggleLanServer}
                  ariaLabel="局域网服务"
                  size="sm"
                />
              </div>

              <button
                type="button"
                onClick={() => setShowQr((v) => !v)}
                className="btn-ui-subtle flex h-9 w-full items-center justify-center gap-1.5 rounded-full text-[12px] font-semibold"
              >
                <QrCode className="h-3.5 w-3.5" />
                <span>{showQr ? '收起局域网扫码推送' : '展开局域网扫码推送二维码'}</span>
              </button>

              {showQr && (
                <div className="flex flex-col items-center rounded-[14px] bg-[var(--surface-subtle)] py-4">
                  <QrMatrix seedText={lanUrl} size={136} />
                  <div className="font-tech mt-2 text-[11px] text-[var(--accent)]">{lanUrl}</div>
                </div>
              )}
            </div>

            <button
              type="button"
              onClick={() => onSelectSubTab('settings')}
              className="surface-glass flex w-full items-center justify-between rounded-[16px] p-4 text-left"
            >
              <div className="flex items-center gap-3">
                <div className="flex h-10 w-10 items-center justify-center rounded-full bg-[var(--surface-subtle)] text-[var(--accent)]">
                  <HardDrive className="h-5 w-5" />
                </div>
                <div>
                  <div className="text-[14px] font-bold">AList / WebDAV 远程挂载</div>
                  <div className="text-[11.5px] text-[var(--ink-3)]">
                    已挂载 {mounts.length} 个远程影音库 · 前往设置管理
                  </div>
                </div>
              </div>
              <ChevronRight className="h-4 w-4 text-[var(--ink-3)]" />
            </button>
          </div>
        )}

        {/* 4. 设置 (Full MobileSettingsScreen 1:1) */}
        {subTab === 'settings' && (
          <div className="space-y-4">
            {/* Appearance Theme Card */}
            <div className="surface-glass rounded-[16px] p-4">
              <div className="mb-2.5 text-[13.5px] font-bold">外观主题</div>
              <div className="grid grid-cols-2 gap-2">
                <button
                  type="button"
                  onClick={() => onSetTheme('dark')}
                  className={`flex h-10 items-center justify-center gap-2 rounded-[12px] text-[12.5px] font-semibold ${
                    theme === 'dark' ? 'btn-primary-ui' : 'btn-ui-subtle text-[var(--ink-2)]'
                  }`}
                >
                  <Moon className="h-4 w-4" />
                  <span>深色影院</span>
                </button>
                <button
                  type="button"
                  onClick={() => onSetTheme('light')}
                  className={`flex h-10 items-center justify-center gap-2 rounded-[12px] text-[12.5px] font-semibold ${
                    theme === 'light' ? 'btn-primary-ui' : 'btn-ui-subtle text-[var(--ink-2)]'
                  }`}
                >
                  <Sun className="h-4 w-4" />
                  <span>浅色陶瓷</span>
                </button>
              </div>
            </div>

            {/* Multi-Repo & Home Mode */}
            <div className="surface-glass space-y-3 rounded-[16px] p-4">
              <button
                type="button"
                onClick={onOpenRepoModal}
                className="flex w-full items-center justify-between text-left"
              >
                <div>
                  <div className="flex items-center gap-1.5 text-[13.5px] font-bold">
                    <Server className="h-3.5 w-3.5 text-[var(--accent)]" />
                    <span>多仓与站源管理</span>
                  </div>
                  <div className="mt-0.5 text-[11.5px] text-[var(--ink-3)]">
                    {activeRepo.name} · 主站 {activeSite.name} ({activeSite.ms}ms)
                  </div>
                </div>
                <ChevronRight className="h-4 w-4 text-[var(--ink-3)]" />
              </button>

              <div className="border-t border-[var(--hairline)] pt-3">
                <div className="mb-2 text-[12px] font-semibold text-[var(--ink-2)]">首页推荐来源</div>
                <div className="metal-well grid grid-cols-2 rounded-full p-1">
                  <button
                    type="button"
                    onClick={() => onSetHomeRecommendMode('tmdb')}
                    className={`rounded-full py-1.5 text-[12px] font-semibold ${
                      homeRecommendMode === 'tmdb' ? 'metal-thumb' : 'text-[var(--ink-3)]'
                    }`}
                  >
                    TMDB 放映室
                  </button>
                  <button
                    type="button"
                    onClick={() => onSetHomeRecommendMode('off')}
                    className={`rounded-full py-1.5 text-[12px] font-semibold ${
                      homeRecommendMode === 'off' ? 'metal-thumb' : 'text-[var(--ink-3)]'
                    }`}
                  >
                    关闭推荐
                  </button>
                </div>
              </div>
            </div>

            {/* TMDB Config */}
            <TmdbConfigSection state={state} compact />

            {/* Pure JS Source Pack */}
            <SourcePackSection state={state} compact />

            {/* 9 Cloud Drives */}
            <PanAccountsSection state={state} compact />

            {/* Playback & Decode */}
            <div className="surface-glass space-y-3 rounded-[16px] p-4">
              <div className="text-[13.5px] font-bold">播放与解码</div>
              <div className="grid grid-cols-2 gap-2">
                {(['ExoPlayer + FFmpeg', 'libmpv'] as const).map((eng) => (
                  <button
                    key={eng}
                    type="button"
                    onClick={() => onUpdatePlaybackPrefs({ engineName: eng })}
                    className={`h-9 rounded-[10px] px-2 text-[11.5px] font-semibold ${
                      playbackPrefs.engineName === eng ? 'btn-primary-ui' : 'btn-ui-subtle text-[var(--ink-2)]'
                    }`}
                  >
                    {eng}
                  </button>
                ))}
              </div>
              <div className="divide-y divide-[var(--hairline)] border-t border-[var(--hairline)]">
                {[
                  { key: 'hwdec' as const, label: '硬件解码加速' },
                  { key: 'skipIntroOutro' as const, label: '自动跳过片头片尾' },
                  { key: 'autoPlayNext' as const, label: '播完自动连播下一集' },
                  { key: 'autoFallbackLine' as const, label: '线路卡顿自动回退' },
                ].map((r) => (
                  <div key={r.key} className="flex items-center justify-between py-2.5">
                    <span className="text-[12.5px] font-medium">{r.label}</span>
                    <AppleSwitch
                      checked={playbackPrefs[r.key]}
                      onChange={(v) => onUpdatePlaybackPrefs({ [r.key]: v })}
                      ariaLabel={r.label}
                      size="sm"
                    />
                  </div>
                ))}
              </div>
            </div>

            {/* Danmaku & Privacy */}
            <div className="surface-glass divide-y divide-[var(--hairline)] rounded-[16px] px-4 py-1">
              <div className="flex items-center justify-between py-3">
                <div>
                  <div className="text-[13px] font-semibold">默认开启弹幕</div>
                  <div className="text-[11px] text-[var(--ink-3)]">AkDanmaku / 弹弹play 自动挂载</div>
                </div>
                <AppleSwitch
                  checked={playbackPrefs.danmakuEnabled}
                  onChange={(v) => onUpdatePlaybackPrefs({ danmakuEnabled: v })}
                  ariaLabel="默认开启弹幕"
                  size="sm"
                />
              </div>
              <div className="flex items-center justify-between py-3">
                <div>
                  <div className="text-[13px] font-semibold">无痕播放</div>
                  <div className="text-[11px] text-[var(--ink-3)]">播放时不写入观看历史记录</div>
                </div>
                <AppleSwitch
                  checked={playbackPrefs.incognitoMode}
                  onChange={(v) => onUpdatePlaybackPrefs({ incognitoMode: v })}
                  ariaLabel="无痕播放"
                  size="sm"
                />
              </div>
            </div>

            {/* Local Backup & Restore */}
            <BackupRestoreSection state={state} compact />

            {/* Credentials & Mounts */}
            <CredentialsMountsSection state={state} compact />

            {/* App Update */}
            <AppUpdateSection state={state} compact />

            {/* About & Runtime */}
            <div className="surface-glass space-y-2.5 rounded-[16px] p-4">
              <div className="flex items-center gap-1.5 text-[13.5px] font-bold">
                <Layers className="h-4 w-4 text-[var(--accent)]" />
                <span>关于与运行环境</span>
              </div>
              <div className="font-tech space-y-1 text-[11.5px] text-[var(--ink-3)]">
                <div>Irisoptic 核心：Rust Core (UniFFI · Android arm64)</div>
                <div>当前版本：v0.9.4-mobile · {playbackPrefs.engineName}</div>
              </div>
              <button
                type="button"
                onClick={() => onNotify('已重新连接 Irisoptic 核心服务，站源状态已刷新')}
                className="btn-ui-subtle h-9 w-full rounded-full text-[12px] font-semibold"
              >
                重新连接核心
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
