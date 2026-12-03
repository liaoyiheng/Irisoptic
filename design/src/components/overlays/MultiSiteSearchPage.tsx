import { useEffect, useMemo, useState } from 'react';
import { motion } from 'motion/react';
import {
  ArrowLeft,
  Layers,
  Loader2,
  RefreshCw,
  Search,
  Server,
  X,
} from 'lucide-react';
import { ART_URL } from '../../data/catalog';
import {
  buildConcurrentSitePlans,
  sortSearchQueueGroups,
  type SiteItem,
  type SubSiteFetchPlan,
  type SubSiteResultItem,
  type TitleItem,
} from '../../lib/tvboxLogic';
import type { PlatformId } from '../StageBar';
import { OpticalBrandBackdrop } from '../shared/OpticalBrandBackdrop';

export interface AggregationTarget {
  query: string;
  anchorTitle: TitleItem | null;
}

interface MultiSiteSearchPageProps {
  target: AggregationTarget | null;
  platform: PlatformId;
  titles: TitleItem[];
  sites: SiteItem[];
  searchHistory?: string[];
  onAddHistory?: (q: string) => void;
  onRemoveHistory?: (q: string) => void;
  onClearHistory?: () => void;
  onSelectResult: (result: SubSiteResultItem) => void;
  onClose: () => void;
}

export function MultiSiteSearchPage({
  target,
  platform,
  titles,
  sites,
  searchHistory = [],
  onAddHistory,
  onRemoveHistory,
  onClearHistory,
  onSelectResult,
  onClose,
}: MultiSiteSearchPageProps) {
  const isPhone = platform === 'phone';
  const isTV = platform === 'tv';

  const [inputQuery, setInputQuery] = useState(target?.query ?? '');
  const [activeQuery, setActiveQuery] = useState(target?.query ?? '');
  const [activeAnchor, setActiveAnchor] = useState<TitleItem | null>(target?.anchorTitle ?? null);
  const [runSeed, setRunSeed] = useState(0);

  const [selectedSiteId, setSelectedSiteId] = useState<string>('all');
  const [resolvedIds, setResolvedIds] = useState<Set<string>>(() => new Set());

  useEffect(() => {
    if (!target) return;
    setInputQuery(target.query);
    setActiveQuery(target.query);
    setActiveAnchor(target.anchorTitle);
    setSelectedSiteId('all');
    setRunSeed((n) => n + 1);
  }, [target]);

  const plans: SubSiteFetchPlan[] = useMemo(
    () => buildConcurrentSitePlans(activeQuery, activeAnchor, titles, sites),
    [activeQuery, activeAnchor, titles, sites]
  );

  useEffect(() => {
    if (!target) return;
    setResolvedIds(new Set());
    const timers: number[] = [];

    plans.forEach((plan) => {
      const id = window.setTimeout(() => {
        setResolvedIds((prev) => {
          const next = new Set(prev);
          next.add(plan.siteId);
          return next;
        });
      }, plan.delayMs);
      timers.push(id);
    });

    return () => {
      timers.forEach((t) => window.clearTimeout(t));
    };
  }, [target, plans, runSeed]);

  const resolvedCount = resolvedIds.size;
  const totalSites = plans.length;
  const allResolved = resolvedCount >= totalSites;
  const progressPct = totalSites > 0 ? Math.round((resolvedCount / totalSites) * 100) : 100;

  const arrivedResults: SubSiteResultItem[] = useMemo(() => {
    const rows: SubSiteResultItem[] = [];
    plans.forEach((plan) => {
      if (!resolvedIds.has(plan.siteId)) return;
      if (selectedSiteId !== 'all' && plan.siteId !== selectedSiteId) return;
      rows.push(...plan.results);
    });
    return rows.sort((a, b) => {
      if (a.matchType !== b.matchType) return a.matchType === 'exact' ? -1 : 1;
      return a.latencyMs - b.latencyMs;
    });
  }, [plans, resolvedIds, selectedSiteId]);

  const totalArrivedCount = useMemo(() => {
    let count = 0;
    plans.forEach((plan) => {
      if (resolvedIds.has(plan.siteId)) count += plan.results.length;
    });
    return count;
  }, [plans, resolvedIds]);

  const sortedPlans = useMemo(
    () => sortSearchQueueGroups(plans, resolvedIds),
    [plans, resolvedIds]
  );

  const runNewQuery = (raw: string) => {
    const cleaned = raw.trim();
    if (!cleaned) return;
    const exactMatch =
      titles.find((t) => t.t === cleaned || t.py.toLowerCase() === cleaned.toLowerCase()) ?? null;
    setInputQuery(cleaned);
    setActiveQuery(cleaned);
    setActiveAnchor(exactMatch);
    setSelectedSiteId('all');
    onAddHistory?.(cleaned);
    setRunSeed((n) => n + 1);
  };

  const handleSubmitSearch = (e: React.FormEvent) => {
    e.preventDefault();
    runNewQuery(inputQuery);
  };

  if (!target) return null;

  return (
    <motion.div
      key="multi-site-search-page"
      initial={{ opacity: 0 }}
      animate={{ opacity: 1 }}
      transition={{ duration: 0.18, ease: [0.16, 1, 0.3, 1] }}
      role="dialog"
      aria-label="多站并发聚合搜索结果"
      className="absolute inset-0 z-40 flex flex-col overflow-hidden bg-[var(--app-bg)] text-[var(--ink-1)]"
    >
      <OpticalBrandBackdrop variant="workspace" />

      {/* Top Optical Search Console Header */}
      <header
        className={`relative z-20 shrink-0 border-b border-[var(--hairline)] bg-[var(--app-bg)]/92 backdrop-blur-xl ${
          isPhone ? 'px-4 pt-12 pb-3' : isTV ? 'px-14 pt-8 pb-5' : 'px-8 pt-6 pb-4'
        }`}
      >
        <div className="flex items-center gap-2.5">
          <button
            type="button"
            onClick={onClose}
            aria-label="返回上一页"
            className={`btn-ui-subtle flex shrink-0 items-center justify-center gap-1.5 rounded-full whitespace-nowrap text-[var(--ink-1)] ${
              isPhone ? 'h-10 w-10' : 'h-10 px-4 text-[13.5px] font-semibold'
            }`}
          >
            <ArrowLeft className="h-4 w-4 shrink-0" />
            {!isPhone && <span>返回</span>}
          </button>

          <form onSubmit={handleSubmitSearch} className="relative min-w-0 flex-1">
            <Search className="pointer-events-none absolute top-1/2 left-4 z-10 h-4 w-4 -translate-y-1/2 text-[var(--ink-3)]" />
            <input
              type="text"
              value={inputQuery}
              onChange={(e) => setInputQuery(e.target.value)}
              placeholder="输入片名、关键词或首字母并发模糊搜索全部子站"
              aria-label="多站并发检索关键词"
              className="h-10 w-full rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] pr-9 pl-10 text-[14px] text-[var(--ink-1)] placeholder:text-[var(--ink-3)] transition-colors duration-150 focus:border-[var(--accent)] focus:outline-none"
            />
            {inputQuery && (
              <button
                type="button"
                onClick={() => setInputQuery('')}
                aria-label="清空关键词"
                className="absolute top-1/2 right-3.5 z-10 -translate-y-1/2 text-[var(--ink-3)] hover:text-[var(--ink-1)]"
              >
                <X className="h-4 w-4" />
              </button>
            )}
          </form>

          <button
            type="button"
            onClick={() => setRunSeed((n) => n + 1)}
            aria-label="重新并发请求全部子站"
            className={`btn-ui-subtle flex shrink-0 items-center justify-center gap-1.5 rounded-full whitespace-nowrap text-[var(--ink-1)] ${
              isPhone ? 'h-10 w-10' : 'h-10 px-4 text-[13.5px] font-semibold'
            }`}
          >
            <RefreshCw className={`h-4 w-4 shrink-0 ${!allResolved ? 'animate-spin' : ''}`} />
            {!isPhone && <span>重新并发</span>}
          </button>
        </div>

        {/* Monospace Concurrent Telemetry Strip */}
        <div className="mt-3 flex items-center justify-between gap-3 text-[12.5px] text-[var(--ink-2)] tabular-nums">
          <div className="flex min-w-0 flex-1 items-center gap-2">
            {!allResolved ? (
              <Loader2 className="h-3.5 w-3.5 shrink-0 animate-spin text-[var(--accent)]" />
            ) : (
              <Layers className="h-3.5 w-3.5 shrink-0 text-[var(--ok)]" />
            )}
            <span className="truncate">
              {allResolved
                ? `已完成 ${totalSites} 个子站并发检索 · 聚合 ${totalArrivedCount} 个结果`
                : `并发请求子站中 (${resolvedCount} / ${totalSites}) · 已返回 ${totalArrivedCount} 个结果`}
            </span>
          </div>
          {!isPhone && (
            <span className="shrink-0 whitespace-nowrap text-[var(--ink-3)]">
              按匹配精度与延迟排序 · 点击封面进入选集与比源
            </span>
          )}
        </div>

        {/* Irisoptic Spectral Prism Progress Rule */}
        <div className="mt-2.5 h-[3px] w-full overflow-hidden rounded-full bg-[var(--hairline)]">
          <div
            className="prism-progress h-full transition-[width] duration-250 ease-out"
            style={{ width: `${progressPct}%` }}
          />
        </div>

        {/* Search History Chips */}
        {searchHistory.length > 0 && (
          <div className="mt-2.5 flex flex-wrap items-center gap-1.5">
            <span className="mr-1 text-[11.5px] font-medium text-[var(--ink-3)]">搜索历史:</span>
            {searchHistory.slice(0, 8).map((term) => (
              <span
                key={term}
                className="inline-flex items-center gap-1 rounded-full border border-[var(--hairline)] bg-[var(--surface-elevated)] px-2.5 py-0.5 text-[11.5px] text-[var(--ink-2)]"
              >
                <button
                  type="button"
                  onClick={() => runNewQuery(term)}
                  className="hover:text-[var(--accent)]"
                >
                  {term}
                </button>
                {onRemoveHistory && (
                  <button
                    type="button"
                    onClick={() => onRemoveHistory(term)}
                    aria-label={`删除历史 ${term}`}
                    className="text-[var(--ink-3)] hover:text-[var(--ink-1)]"
                  >
                    <X className="h-3 w-3" />
                  </button>
                )}
              </span>
            ))}
            {onClearHistory && (
              <button
                type="button"
                onClick={onClearHistory}
                className="ml-1 text-[11.5px] font-medium text-[var(--ink-3)] hover:text-[var(--danger)]"
              >
                清空
              </button>
            )}
          </div>
        )}
      </header>

      {/* Main Split Workspace: Left Sub-Site Index + Right Compact Contact-Sheet Poster Grid */}
      <div
        className={`relative z-20 flex min-h-0 flex-1 ${
          isPhone ? 'flex-col' : isTV ? 'flex-row gap-8 px-14 py-6' : 'flex-row gap-6 px-8 py-5'
        }`}
      >
        {isPhone ? (
          <div className="no-scrollbar flex shrink-0 items-center gap-1.5 overflow-x-auto border-b border-[var(--hairline)] px-4 py-2.5">
            <button
              type="button"
              onClick={() => setSelectedSiteId('all')}
              className={`shrink-0 whitespace-nowrap rounded-full px-3.5 py-1.5 text-[12.5px] font-medium tabular-nums transition-colors duration-150 ${
                selectedSiteId === 'all'
                  ? 'btn-primary-ui font-semibold'
                  : 'btn-ui-subtle text-[var(--ink-2)]'
              }`}
            >
              全部 ({totalArrivedCount})
            </button>
            {sortedPlans.map((plan) => {
              const done = resolvedIds.has(plan.siteId);
              const active = selectedSiteId === plan.siteId;
              return (
                <button
                  key={plan.siteId}
                  type="button"
                  onClick={() => setSelectedSiteId(plan.siteId)}
                  className={`flex shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full px-3.5 py-1.5 text-[12.5px] font-medium tabular-nums transition-colors duration-150 ${
                    active
                      ? 'btn-primary-ui font-semibold'
                      : 'btn-ui-subtle text-[var(--ink-2)]'
                  }`}
                >
                  {!done ? (
                    <Loader2 className="h-3 w-3 shrink-0 animate-spin" />
                  ) : (
                    <span
                      className={`h-1.5 w-1.5 shrink-0 rounded-full ${
                        plan.results.length === 0
                          ? 'bg-[var(--ink-3)] opacity-45'
                          : plan.status === 'ok'
                            ? 'bg-[var(--ok)]'
                            : 'bg-[var(--warn)]'
                      }`}
                    />
                  )}
                  <span>{plan.siteName}</span>
                  <span className="font-tech opacity-80">{done ? plan.results.length : '…'}</span>
                </button>
              );
            })}
          </div>
        ) : (
          <aside
            aria-label="子站响应列表"
            className={`thin-scrollbar shrink-0 overflow-y-auto border-r border-[var(--hairline)] pr-4 ${
              isTV ? 'w-[264px]' : 'w-[224px]'
            }`}
          >
            <div className="mb-3 flex items-center gap-2 text-[12px] font-semibold tracking-[0.02em] text-[var(--ink-3)]">
              <Server className="h-3.5 w-3.5" />
              <span>并发子站队列</span>
            </div>

            <div className="space-y-1">
              <button
                type="button"
                onClick={() => setSelectedSiteId('all')}
                className={`flex w-full items-center justify-between rounded-[11px] px-3.5 py-2.5 text-left transition-colors duration-150 ${
                  selectedSiteId === 'all'
                    ? 'metal-thumb font-semibold'
                    : 'text-[var(--ink-2)] hover:bg-[var(--soft-fill)] hover:text-[var(--ink-1)]'
                }`}
              >
                <span className="text-[13.5px]">全部子站聚合</span>
                <span className="font-tech text-[12px] font-medium opacity-80">
                  {totalArrivedCount}
                </span>
              </button>

              {sortedPlans.map((plan) => {
                const done = resolvedIds.has(plan.siteId);
                const active = selectedSiteId === plan.siteId;
                return (
                  <button
                    key={plan.siteId}
                    type="button"
                    onClick={() => setSelectedSiteId(plan.siteId)}
                    className={`flex w-full items-center justify-between rounded-[11px] px-3.5 py-2.5 text-left transition-colors duration-150 ${
                      active
                        ? 'metal-thumb font-semibold'
                        : 'text-[var(--ink-2)] hover:bg-[var(--soft-fill)] hover:text-[var(--ink-1)]'
                    }`}
                  >
                    <div className="min-w-0 pr-2">
                      <div className="flex items-center gap-2">
                        {!done ? (
                          <Loader2
                            className={`h-3.5 w-3.5 shrink-0 animate-spin ${
                              active ? '' : 'text-[var(--accent)]'
                            }`}
                          />
                        ) : (
                          <span
                            className={`h-2 w-2 shrink-0 rounded-full ${
                              plan.results.length === 0
                                ? 'bg-[var(--ink-3)] opacity-45'
                                : plan.status === 'ok'
                                  ? 'bg-[var(--ok)]'
                                  : 'bg-[var(--warn)]'
                            }`}
                          />
                        )}
                        <span className="truncate text-[13.5px] font-medium">
                          {plan.siteName}
                        </span>
                      </div>
                      <div className="font-tech mt-0.5 pl-4 text-[11px] opacity-65">
                        {!done
                          ? '并发请求中'
                          : plan.results.length === 0
                            ? `无匹配 · ${plan.latencyMs} ms`
                            : `${plan.latencyMs} ms`}
                      </div>
                    </div>
                    <span className="font-tech shrink-0 text-[12px] font-semibold opacity-80">
                      {done ? `${plan.results.length}` : '…'}
                    </span>
                  </button>
                );
              })}
            </div>
          </aside>
        )}

        {/* Right / Main Canvas: Criterion-Style Contact-Sheet Poster Grid (Zero Pill Overlays!) */}
        <div
          className={`thin-scrollbar min-w-0 flex-1 overflow-y-auto ${
            isPhone ? 'px-4 py-4 pb-10' : 'pr-2 pb-12'
          }`}
        >
          {arrivedResults.length === 0 ? (
            <div className="flex flex-col items-center justify-center py-20 text-center">
              {!allResolved ? (
                <>
                  <Loader2 className="h-7 w-7 animate-spin text-[var(--accent)]" />
                  <p className="mt-3 text-[15px] font-semibold text-[var(--ink-1)]">
                    正在并发拉取各子站搜索结果
                  </p>
                  <p className="mt-1 text-[13px] text-[var(--ink-3)]">
                    最快响应的子站封面将优先呈现
                  </p>
                </>
              ) : (
                <>
                  <p className="text-[15px] font-semibold text-[var(--ink-1)]">
                    {selectedSiteId === 'all'
                      ? `未在已启用子站中检索到 “${activeQuery}”`
                      : '该子站暂未返回相关作品'}
                  </p>
                  {selectedSiteId !== 'all' && (
                    <button
                      type="button"
                      onClick={() => setSelectedSiteId('all')}
                      className="btn-primary-ui mt-3 whitespace-nowrap rounded-full px-5 py-2 text-[13px] font-semibold"
                    >
                      查看全部子站结果
                    </button>
                  )}
                </>
              )}
            </div>
          ) : (
            <div
              className={`grid ${
                isPhone
                  ? 'grid-cols-3 gap-2.5'
                  : isTV
                    ? 'grid-cols-7 gap-4'
                    : 'grid-cols-7 gap-3.5'
              }`}
            >
              {arrivedResults.map((item) => (
                <motion.button
                  key={item.id}
                  type="button"
                  initial={{ opacity: 0, y: 6 }}
                  animate={{ opacity: 1, y: 0 }}
                  transition={{ duration: 0.18 }}
                  whileHover={isPhone ? undefined : { y: -2 }}
                  whileTap={{ scale: 0.98 }}
                  onClick={() => onSelectResult(item)}
                  className="group text-left"
                >
                  {/* Compact Crisp Optical 2:3 Poster Frame */}
                  <div className="relative aspect-[2/3] overflow-hidden rounded-[10px] border border-[var(--hairline)] bg-[var(--surface-subtle)] shadow-[0_6px_16px_-10px_rgba(15,23,42,0.26)] transition-all duration-200 group-hover:border-[var(--accent)]">
                    <img
                      src={ART_URL[item.title.po]}
                      alt={item.displayTitle}
                      referrerPolicy="no-referrer"
                      className="h-full w-full object-cover transition-transform duration-400 group-hover:scale-104"
                    />
                    <div
                      className="pointer-events-none absolute inset-x-0 bottom-0 h-12"
                      style={{
                        background:
                          'linear-gradient(180deg, transparent 0%, rgba(10,10,9,0.86) 100%)',
                      }}
                    />
                    <div className="font-tech absolute right-2 bottom-1.5 left-2 flex items-center justify-between gap-1.5 text-[10px] font-medium text-[#f4f3ee]">
                      <span className="truncate">{item.quality}</span>
                      {item.episodes > 1 && (
                        <span className="shrink-0 opacity-80">{item.episodes}集</span>
                      )}
                    </div>
                  </div>

                  {/* Compact Unboxed Typographic Metadata Below Poster */}
                  <div
                    className={`mt-1.5 truncate font-bold text-[var(--ink-1)] group-hover:text-[var(--accent)] ${
                      isTV ? 'text-[13.5px]' : isPhone ? 'text-[12px]' : 'text-[13px]'
                    }`}
                  >
                    {item.displayTitle}
                  </div>
                  <div
                    className={`font-tech mt-0.5 flex items-center justify-between gap-1.5 text-[var(--ink-3)] tabular-nums ${
                      isTV ? 'text-[11px]' : isPhone ? 'text-[10px]' : 'text-[10.5px]'
                    }`}
                  >
                    <span className="truncate">
                      {item.siteName} · {item.title.year}
                    </span>
                    <span
                      className={`shrink-0 font-medium ${
                        item.latencyMs < 90 ? 'text-[var(--ok)]' : 'text-[var(--warn)]'
                      }`}
                    >
                      {item.latencyMs}ms
                    </span>
                  </div>
                </motion.button>
              ))}
            </div>
          )}
        </div>
      </div>
    </motion.div>
  );
}
