import { useMemo, useState } from 'react';
import {
  Check,
  Gauge,
  Play,
  RefreshCw,
  Search,
  Server,
  X,
} from 'lucide-react';
import { ART_URL, type RepoItem } from '../../data/catalog';
import { filterTitles, type SiteItem, type TitleItem } from '../../lib/tvboxLogic';
import type { PlatformId } from '../StageBar';

interface RepoSiteOverlayProps {
  open: boolean;
  platform: PlatformId;
  repos: RepoItem[];
  activeRepoId: string;
  sites: SiteItem[];
  onSelectRepo: (id: string) => void;
  onSelectSite: (id: string) => void;
  onBenchmark: () => void;
  benchmarking: boolean;
  onClose: () => void;
}

export function RepoSiteOverlay({
  open,
  platform,
  repos,
  activeRepoId,
  sites,
  onSelectRepo,
  onSelectSite,
  onBenchmark,
  benchmarking,
  onClose,
}: RepoSiteOverlayProps) {
  const isPhone = platform === 'phone';
  if (!open) return null;
  return (
    <div
      onClick={onClose}
      className="animate-overlay-in absolute inset-0 z-[55] flex items-center justify-center bg-black/55 backdrop-blur-xs"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-label="多仓与站源切换"
        className={`animate-sheet-in surface-sheet flex flex-col overflow-hidden text-[var(--ink-1)] ${
          isPhone
            ? 'mt-auto max-h-[82%] w-full rounded-t-[24px]'
            : 'max-h-[82%] w-[640px] rounded-[20px]'
        }`}
      >
        {isPhone && (
          <div className="mx-auto mt-2.5 h-1 w-10 rounded-full bg-[var(--hairline-strong)]" />
        )}

        <div
          className={`flex items-center justify-between gap-3 border-b border-[var(--hairline)] ${
            isPhone ? 'px-5 py-3.5' : 'px-6 py-4'
          }`}
        >
          <div className="min-w-0 flex-1">
            <h3 className="truncate text-[16px] font-bold tracking-[-0.015em]">多仓与站源调度</h3>
            <p className="mt-0.5 truncate text-[12px] text-[var(--ink-3)]">
              {isPhone ? 'TVBoxOSC 多仓 · 实时测速与切换' : 'TVBoxOSC 多仓订阅 · 实时站源测速与智能切换'}
            </p>
          </div>
          <div className="flex shrink-0 items-center gap-2">
            <button
              type="button"
              onClick={onBenchmark}
              disabled={benchmarking}
              className="btn-ui-subtle flex h-8 shrink-0 items-center gap-1.5 rounded-full px-3.5 text-[12px] font-medium whitespace-nowrap disabled:opacity-50"
            >
              <RefreshCw className={`h-3.5 w-3.5 shrink-0 ${benchmarking ? 'animate-spin' : ''}`} />
              <span>{benchmarking ? '测速中…' : '全站测速'}</span>
            </button>
            <button
              type="button"
              onClick={onClose}
              aria-label="关闭多仓面板"
              className="btn-ui-subtle flex h-8 w-8 shrink-0 items-center justify-center rounded-full text-[var(--ink-2)] hover:text-[var(--ink-1)]"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        </div>

        <div className={`thin-scrollbar flex-1 overflow-y-auto ${isPhone ? 'px-5 py-4' : 'px-6 py-5'}`}>
          {/* Repos Section — Architectural Hairline Index */}
          <div className="mb-6">
            <div className="mb-2 flex items-center gap-2 text-[12px] font-semibold tracking-[0.02em] text-[var(--ink-3)]">
              <Server className="h-3.5 w-3.5 shrink-0" />
              <span>01. 多仓配置源</span>
            </div>
            <div className="divide-y divide-[var(--hairline)] border-y border-[var(--hairline)]">
              {repos.map((r) => {
                const active = r.id === activeRepoId;
                return (
                  <button
                    key={r.id}
                    type="button"
                    onClick={() => onSelectRepo(r.id)}
                    className={`flex w-full items-center justify-between gap-3 py-3 text-left transition-colors ${
                      active ? 'bg-[var(--soft-fill)] px-2.5' : 'px-1 hover:bg-[var(--soft-fill)]'
                    }`}
                  >
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center gap-2 text-[14px] font-semibold">
                        <span className="truncate">{r.name}</span>
                        <span className="shrink-0 whitespace-nowrap text-[12px] font-normal text-[var(--ink-3)]">
                          · {r.line}
                        </span>
                      </div>
                      <div className="font-tech mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">
                        {r.sites} 个点播站 · 直播 {r.live}
                      </div>
                    </div>
                    <div className="flex shrink-0 items-center gap-3 whitespace-nowrap">
                      <span className="font-tech text-[12px] font-medium text-[var(--ok)]">
                        {r.ms} ms
                      </span>
                      {active && <Check className="h-4 w-4 shrink-0 text-[var(--accent)]" />}
                    </div>
                  </button>
                );
              })}
            </div>
          </div>

          {/* Sites Section */}
          <div>
            <div className="mb-2 flex items-center gap-2 text-[12px] font-semibold tracking-[0.02em] text-[var(--ink-3)]">
              <Gauge className="h-3.5 w-3.5 shrink-0" />
              <span>02. 活跃点播站源</span>
            </div>
            <div className="divide-y divide-[var(--hairline)] border-y border-[var(--hairline)]">
              {sites.map((s) => (
                <button
                  key={s.id}
                  type="button"
                  onClick={() => onSelectSite(s.id)}
                  className={`flex w-full items-center justify-between gap-3 py-3 text-left transition-colors ${
                    s.on ? 'bg-[var(--soft-fill)] px-2.5' : 'px-1 hover:bg-[var(--soft-fill)]'
                  }`}
                >
                  <div className="flex min-w-0 flex-1 items-center gap-2.5">
                    <span
                      className={`h-2 w-2 shrink-0 rounded-full ${
                        s.st === 'ok' ? 'bg-[var(--ok)]' : 'bg-[var(--warn)]'
                      }`}
                    />
                    <span className="truncate text-[14px] font-medium">{s.name}</span>
                  </div>
                  <div className="flex shrink-0 items-center gap-3 whitespace-nowrap">
                    <span
                      className={`font-tech text-[12px] font-medium ${
                        s.st === 'ok' ? 'text-[var(--ok)]' : 'text-[var(--warn)]'
                      }`}
                    >
                      {s.ms} ms
                    </span>
                    {s.on ? (
                      <Check className="h-4 w-4 shrink-0 text-[var(--accent)]" />
                    ) : (
                      <span className="text-[12px] text-[var(--ink-3)]">切换</span>
                    )}
                  </div>
                </button>
              ))}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}

interface SpotlightOverlayProps {
  open: boolean;
  titles: TitleItem[];
  onPlay: (title: TitleItem) => void;
  onInspect: (title: TitleItem) => void;
  onSubmitKeyword?: (query: string) => void;
  onClose: () => void;
}

export function SpotlightOverlay({
  open,
  titles,
  onPlay,
  onInspect,
  onSubmitKeyword,
  onClose,
}: SpotlightOverlayProps) {
  const [query, setQuery] = useState('');
  const results = useMemo(() => filterTitles(titles, query).slice(0, 6), [titles, query]);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!query.trim()) return;
    if (onSubmitKeyword) {
      onSubmitKeyword(query.trim());
      onClose();
    } else if (results[0]) {
      onInspect(results[0]);
      onClose();
    }
  };

  if (!open) return null;
  return (
    <div
      onClick={onClose}
      className="animate-overlay-in absolute inset-0 z-[55] flex items-start justify-center bg-black/55 pt-20 backdrop-blur-xs"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-label="Spotlight 聚合检索"
        className="animate-sheet-in surface-sheet w-[620px] max-w-[92%] overflow-hidden rounded-[20px] text-[var(--ink-1)]"
      >
        <form
          onSubmit={handleSubmit}
          className="flex items-center gap-3 border-b border-[var(--hairline)] px-5 py-3.5"
        >
          <Search className="h-4.5 w-4.5 shrink-0 text-[var(--ink-3)]" />
          <input
            type="text"
            autoFocus
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="输入片名、首字母（如 MCJJ / GDZW），回车并发检索多子站"
            aria-label="全局搜索片源"
            className="min-w-0 flex-1 bg-transparent text-[14.5px] text-[var(--ink-1)] placeholder:text-[var(--ink-3)] focus:outline-none"
          />
          {query && (
            <button
              type="button"
              onClick={() => setQuery('')}
              aria-label="清空搜索"
              className="shrink-0 whitespace-nowrap text-[12px] text-[var(--ink-3)] hover:text-[var(--ink-1)]"
            >
              清空
            </button>
          )}
          <kbd className="metal-kbd shrink-0 whitespace-nowrap rounded-[6px] px-2 py-0.5 text-[10.5px] font-medium leading-none">
            ESC
          </kbd>
        </form>

        <div className="divide-y divide-[var(--hairline)] px-3 py-1.5">
          {query.trim() && onSubmitKeyword && (
            <button
              type="button"
              onClick={() => {
                onSubmitKeyword(query.trim());
                onClose();
              }}
              className="flex w-full items-center justify-between gap-3 rounded-[10px] px-3 py-2.5 text-left text-[13px] font-semibold text-[var(--accent)] transition-colors hover:bg-[var(--soft-fill)]"
            >
              <span className="min-w-0 truncate">在全部 6 个子站并发搜索 “{query.trim()}”</span>
              <span className="shrink-0 whitespace-nowrap text-[12px] opacity-80">回车直达</span>
            </button>
          )}
          {results.length === 0 ? (
            <div className="py-10 text-center text-[13.5px] text-[var(--ink-3)]">
              未找到本地缓存匹配，按回车仍可向全部子站发起实时并发检索
            </div>
          ) : (
            results.map((item) => (
              <div
                key={item.id}
                className="flex items-center justify-between gap-3 px-2.5 py-2.5 transition-colors hover:bg-[var(--soft-fill)]"
              >
                <button
                  type="button"
                  onClick={() => {
                    onInspect(item);
                    onClose();
                  }}
                  className="flex min-w-0 flex-1 items-center gap-3.5 text-left"
                >
                  <img
                    src={ART_URL[item.po]}
                    alt={item.t}
                    referrerPolicy="no-referrer"
                    className="h-12 w-8 shrink-0 rounded-[6px] object-cover"
                  />
                  <div className="min-w-0">
                    <div className="truncate text-[14px] font-semibold">{item.t}</div>
                    <div className="font-tech mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">
                      {item.type} · {item.year} · {item.q} {item.hdr} · {item.site}
                    </div>
                  </div>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    onPlay(item);
                    onClose();
                  }}
                  aria-label={`播放 ${item.t}`}
                  className="btn-primary-ui flex h-8.5 w-8.5 shrink-0 items-center justify-center rounded-full"
                >
                  <Play className="ml-0.5 h-3.5 w-3.5 fill-current" />
                </button>
              </div>
            ))
          )}
        </div>
      </div>
    </div>
  );
}

