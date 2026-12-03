import { useMemo, useState } from 'react';
import {
  Check,
  Gauge,
  Package,
  Play,
  Plus,
  RefreshCw,
  Search,
  Server,
  Sliders,
  X,
} from 'lucide-react';
import { ART_URL, type ParserItem, type RepoItem, type SourcePackState } from '../../data/catalog';
import {
  filterSitesForModal,
  filterTitles,
  type SiteItem,
  type TitleItem,
} from '../../lib/tvboxLogic';
import type { PlatformId } from '../StageBar';
import { AppleSwitch, QrMatrix } from '../shared/AppleSwitch';

interface RepoSiteOverlayProps {
  open: boolean;
  platform: PlatformId;
  repos: RepoItem[];
  activeRepoId: string;
  sites: SiteItem[];
  parsers: ParserItem[];
  activeParserId: string;
  sourcePack: SourcePackState;
  lanUrl: string;
  onSelectRepo: (id: string) => void;
  onImportRepo: (name: string, url: string) => void;
  onSelectSite: (id: string) => void;
  onToggleSiteEnabled: (id: string) => void;
  onSelectParser: (id: string) => void;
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
  parsers,
  activeParserId,
  sourcePack,
  lanUrl,
  onSelectRepo,
  onImportRepo,
  onSelectSite,
  onToggleSiteEnabled,
  onSelectParser,
  onBenchmark,
  benchmarking,
  onClose,
}: RepoSiteOverlayProps) {
  const isPhone = platform === 'phone';
  const isTV = platform === 'tv';
  const [desktopTab, setDesktopTab] = useState<'sites' | 'import' | 'parsers'>('sites');
  const [siteQuery, setSiteQuery] = useState('');
  const [onlyEnabled, setOnlyEnabled] = useState(false);

  // Import state shared across Desktop Tab 1, Mobile toggle, and TV inline input
  const [mobileImportOpen, setMobileImportOpen] = useState(false);
  const [importName, setImportName] = useState('');
  const [importUrl, setImportUrl] = useState('');
  const [previewInfo, setPreviewInfo] = useState<string | null>(null);

  const enabledCount = useMemo(
    () => sites.filter((s) => s.enabled !== false).length,
    [sites]
  );

  const visibleSites = useMemo(
    () => filterSitesForModal(sites, siteQuery, onlyEnabled),
    [sites, siteQuery, onlyEnabled]
  );

  if (!open) return null;

  const handlePreview = () => {
    const clean = importUrl.trim();
    if (!clean) {
      setPreviewInfo('请输入有效的 TVBox 订阅 URL 或 JSON 内容');
      return;
    }
    setPreviewInfo(`解析成功：检测到 12 个点播站源（JS v2 / CSP）· 2 组直播订阅`);
  };

  const handleImportSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!importUrl.trim()) return;
    onImportRepo(importName.trim() || '自定义多仓订阅', importUrl.trim());
    setImportName('');
    setImportUrl('');
    setPreviewInfo(null);
    setMobileImportOpen(false);
    setDesktopTab('sites');
  };

  /* =========================================================================
     TV: RIGHT 560PX SLIDE-OVER DRAWER (1:1 TvSourceDrawer.kt)
     ========================================================================= */
  if (isTV) {
    return (
      <div
        onClick={onClose}
        className="animate-overlay-in absolute inset-0 z-[55] flex justify-end bg-black/58 backdrop-blur-xs"
      >
        <div
          onClick={(e) => e.stopPropagation()}
          role="dialog"
          aria-label="电视端多仓与站源调度抽屉"
          className="animate-sheet-in surface-player-dock flex h-full w-[560px] flex-col border-l border-white/14 text-white"
        >
          <div className="flex items-center justify-between gap-3 border-b border-white/12 px-6 py-5">
            <div>
              <h3 className="text-[19px] font-bold">多仓与站源调度</h3>
              <p className="mt-0.5 text-[12.5px] text-white/60">
                已启用 {enabledCount} / {sites.length} 个点播站源 · 遥控器一键切换
              </p>
            </div>
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={onBenchmark}
                disabled={benchmarking}
                className="btn-cinema-frosted flex h-9 items-center gap-1.5 rounded-full px-3.5 text-[12.5px] font-semibold"
              >
                <RefreshCw className={`h-3.5 w-3.5 ${benchmarking ? 'animate-spin' : ''}`} />
                <span>{benchmarking ? '测速中…' : '全站测速'}</span>
              </button>
              <button
                type="button"
                onClick={onClose}
                className="btn-cinema-frosted flex h-9 items-center gap-1 rounded-full px-3.5 text-[12.5px] font-semibold"
              >
                <X className="h-4 w-4" />
                <span>关闭</span>
              </button>
            </div>
          </div>

          <div className="thin-scrollbar flex-1 space-y-6 overflow-y-auto px-6 py-5">
            {/* Multi-repo */}
            <div>
              <div className="mb-2 flex items-center gap-2 text-[12.5px] font-semibold text-white/60">
                <Server className="h-3.5 w-3.5 text-[#7ae2ec]" />
                <span>01. 多仓配置源</span>
              </div>
              <div className="space-y-2">
                {repos.map((r) => {
                  const active = r.id === activeRepoId;
                  return (
                    <button
                      key={r.id}
                      type="button"
                      onClick={() => onSelectRepo(r.id)}
                      className={`flex w-full items-center justify-between rounded-[14px] px-4 py-3 text-left transition-colors ${
                        active ? 'bg-white/16 ring-1 ring-[#7ae2ec]/60' : 'bg-white/[0.05] hover:bg-white/10'
                      }`}
                    >
                      <div className="min-w-0">
                        <div className="truncate text-[14.5px] font-bold">
                          {r.name} <span className="text-[12px] font-normal text-white/60">· {r.line}</span>
                        </div>
                        <div className="font-tech mt-0.5 text-[11.5px] text-white/55">
                          {r.sites} 点播站 · 直播 {r.live}
                        </div>
                      </div>
                      <div className="flex shrink-0 items-center gap-2.5">
                        <span className="font-tech text-[12.5px] text-[#34d399]">{r.ms} ms</span>
                        {active && <Check className="h-4 w-4 text-[#7ae2ec]" />}
                      </div>
                    </button>
                  );
                })}
              </div>
            </div>

            {/* Active Sites */}
            <div>
              <div className="mb-2 flex items-center justify-between text-[12.5px] font-semibold text-white/60">
                <span className="flex items-center gap-2">
                  <Gauge className="h-3.5 w-3.5 text-[#7ae2ec]" />
                  <span>02. 活跃点播站源</span>
                </span>
                <span className="font-tech">{enabledCount}/{sites.length} 已启用</span>
              </div>
              <div className="space-y-2">
                {sites.map((s) => (
                  <div
                    key={s.id}
                    className={`flex items-center justify-between gap-3 rounded-[14px] px-4 py-3 ${
                      s.on ? 'bg-white/14 ring-1 ring-[#7ae2ec]/50' : 'bg-white/[0.04]'
                    }`}
                  >
                    <button
                      type="button"
                      onClick={() => onSelectSite(s.id)}
                      className="min-w-0 flex-1 text-left"
                    >
                      <div className="flex items-center gap-2">
                        <span
                          className={`h-2 w-2 rounded-full ${
                            s.st === 'ok' ? 'bg-[#34d399]' : 'bg-[#fbbf24]'
                          }`}
                        />
                        <span className="truncate text-[14.5px] font-semibold">{s.name}</span>
                        {s.protocol && (
                          <span className="font-tech rounded bg-white/10 px-1.5 py-0.5 text-[10px] text-white/75">
                            {s.protocol}
                          </span>
                        )}
                      </div>
                      <div className="font-tech mt-0.5 truncate pl-4 text-[11.5px] text-white/55">
                        {s.ms} ms · {s.supportReason ?? '可搜索 · 可筛选'}
                      </div>
                    </button>
                    <AppleSwitch
                      checked={s.enabled !== false}
                      onChange={() => onToggleSiteEnabled(s.id)}
                      ariaLabel={`启用 ${s.name}`}
                      size="sm"
                    />
                  </div>
                ))}
              </div>
            </div>

            {/* Inline URL import */}
            <form onSubmit={handleImportSubmit} className="rounded-[14px] bg-white/[0.05] p-3.5">
              <div className="mb-2 text-[12.5px] font-semibold text-white/75">
                03. 快速导入远程多仓 URL / JSON
              </div>
              <div className="flex gap-2">
                <input
                  type="text"
                  value={importUrl}
                  onChange={(e) => setImportUrl(e.target.value)}
                  placeholder="https://example.com/tvbox.json"
                  className="font-tech h-9 flex-1 rounded-[10px] border border-white/16 bg-black/40 px-3 text-[12px] text-white placeholder:text-white/40 focus:border-[#7ae2ec] focus:outline-none"
                />
                <button
                  type="submit"
                  className="btn-primary-cinema h-9 shrink-0 rounded-full px-4 text-[12px] font-bold"
                >
                  导入启用
                </button>
              </div>
            </form>
          </div>

          {/* Bottom LAN Push QR Strip */}
          <div className="flex items-center gap-4 border-t border-white/12 bg-black/35 px-6 py-4">
            <QrMatrix seedText={lanUrl} size={74} />
            <div className="min-w-0 flex-1">
              <div className="text-[13.5px] font-bold">手机局域网推送配置</div>
              <div className="mt-0.5 text-[12px] text-white/65">
                扫码或浏览器访问以下地址，直接推送多仓与网盘 Cookie
              </div>
              <div className="font-tech mt-1 truncate text-[12px] text-[#7ae2ec]">{lanUrl}</div>
            </div>
          </div>
        </div>
      </div>
    );
  }

  /* =========================================================================
     DESKTOP (3-Tab SourceModal) & MOBILE (Bottom SourceSheet)
     ========================================================================= */
  return (
    <div
      onClick={onClose}
      className="animate-overlay-in absolute inset-0 z-[55] flex items-center justify-center bg-black/55 backdrop-blur-xs"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-label="多仓与站源调度"
        className={`animate-sheet-in surface-sheet flex flex-col overflow-hidden text-[var(--ink-1)] ${
          isPhone
            ? 'mt-auto max-h-[86%] w-full rounded-t-[24px]'
            : 'max-h-[86%] w-[720px] rounded-[22px]'
        }`}
      >
        {isPhone && (
          <div className="mx-auto mt-2.5 h-1 w-10 rounded-full bg-[var(--hairline-strong)]" />
        )}

        {/* Header */}
        <div
          className={`flex items-center justify-between gap-3 border-b border-[var(--hairline)] ${
            isPhone ? 'px-4 py-3.5' : 'px-6 py-4'
          }`}
        >
          <div className="min-w-0 flex-1">
            <h3 className="truncate text-[16px] font-bold tracking-[-0.015em]">多仓与站源调度</h3>
            <p className="mt-0.5 truncate text-[12px] text-[var(--ink-3)]">
              已启用 {enabledCount} / {sites.length} 个点播站 · 支持多仓热切换与解析器调度
            </p>
          </div>
          <div className="flex shrink-0 items-center gap-2">
            {isPhone && (
              <button
                type="button"
                onClick={() => setMobileImportOpen((v) => !v)}
                className="btn-ui-subtle flex h-8 items-center gap-1 rounded-full px-3 text-[11.5px] font-semibold"
              >
                <Plus className="h-3.5 w-3.5" />
                <span>导入配置</span>
              </button>
            )}
            <button
              type="button"
              onClick={onBenchmark}
              disabled={benchmarking}
              className="btn-ui-subtle flex h-8 shrink-0 items-center gap-1.5 rounded-full px-3 text-[12px] font-medium whitespace-nowrap disabled:opacity-50"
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

        {/* Desktop 3 Segmented Tabs */}
        {!isPhone && (
          <div className="border-b border-[var(--hairline)] px-6 py-3">
            <div className="metal-well inline-grid grid-cols-3 rounded-full p-1">
              {(
                [
                  { id: 'sites', label: `当前仓站点 (${enabledCount}/${sites.length})` },
                  { id: 'import', label: '导入配置' },
                  { id: 'parsers', label: `解析器 (${parsers.length})` },
                ] as const
              ).map((tab) => (
                <button
                  key={tab.id}
                  type="button"
                  onClick={() => setDesktopTab(tab.id)}
                  className={`rounded-full px-4 py-1.5 text-[12.5px] font-semibold transition-colors ${
                    desktopTab === tab.id ? 'metal-thumb' : 'text-[var(--ink-2)] hover:text-[var(--ink-1)]'
                  }`}
                >
                  {tab.label}
                </button>
              ))}
            </div>
          </div>
        )}

        {/* Body */}
        <div className={`thin-scrollbar flex-1 overflow-y-auto ${isPhone ? 'px-4 py-4' : 'px-6 py-5'}`}>
          {/* Mobile collapsible Import Panel */}
          {isPhone && mobileImportOpen && (
            <form
              onSubmit={handleImportSubmit}
              className="mb-5 space-y-2.5 rounded-[16px] border border-[var(--hairline)] bg-[var(--surface-subtle)] p-3.5"
            >
              <div className="text-[13px] font-bold">导入 TVBox 多仓 / 单仓 URL</div>
              <input
                type="text"
                value={importName}
                onChange={(e) => setImportName(e.target.value)}
                placeholder="订阅名称（可选）"
                className="h-9 w-full rounded-[10px] border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-3 text-[12.5px] focus:border-[var(--accent)] focus:outline-none"
              />
              <input
                type="text"
                value={importUrl}
                onChange={(e) => setImportUrl(e.target.value)}
                placeholder="https://example.com/tvbox.json"
                className="font-tech h-9 w-full rounded-[10px] border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-3 text-[12px] focus:border-[var(--accent)] focus:outline-none"
              />
              {previewInfo && (
                <div className="text-[11.5px] text-[var(--ok)]">{previewInfo}</div>
              )}
              <div className="flex gap-2">
                <button
                  type="button"
                  onClick={handlePreview}
                  className="btn-ui-subtle h-8.5 flex-1 rounded-full text-[12px] font-semibold"
                >
                  解析预览
                </button>
                <button
                  type="submit"
                  className="btn-primary-ui h-8.5 flex-1 rounded-full text-[12px] font-semibold"
                >
                  导入并启用
                </button>
              </div>
            </form>
          )}

          {/* TAB 0 (Desktop) or MAIN (Mobile): Repos & Sites */}
          {(isPhone || desktopTab === 'sites') && (
            <div className="space-y-5">
              {/* Pure JS Source Pack Active Banner */}
              {sourcePack.installed && (
                <div className="flex items-center justify-between gap-3 rounded-[14px] border border-[var(--accent)]/30 bg-[var(--accent-soft)] px-4 py-2.5">
                  <div className="flex min-w-0 items-center gap-2.5">
                    <Package className="h-4 w-4 shrink-0 text-[var(--accent)]" />
                    <div className="min-w-0">
                      <div className="truncate text-[12.5px] font-bold">
                        {sourcePack.name} · v{sourcePack.version}
                      </div>
                      <div className="font-tech truncate text-[11px] text-[var(--ink-3)]">
                        纯 JS 源包已接管并发检索 · 共 {sourcePack.siteCount} 个规则节点
                      </div>
                    </div>
                  </div>
                  <span className="font-tech shrink-0 rounded-full bg-[var(--ok)]/16 px-2 py-0.5 text-[10.5px] font-semibold text-[var(--ok)]">
                    运行中
                  </span>
                </div>
              )}

              {/* 01. Multi-Repo Section */}
              <div>
                <div className="mb-2 flex items-center justify-between">
                  <div className="flex items-center gap-2 text-[12px] font-semibold text-[var(--ink-3)]">
                    <Server className="h-3.5 w-3.5" />
                    <span>01. 多仓配置源</span>
                  </div>
                  {!isPhone && (
                    <button
                      type="button"
                      onClick={() => setDesktopTab('import')}
                      className="text-[12px] font-semibold text-[var(--accent)] hover:underline"
                    >
                      + 导入新配置
                    </button>
                  )}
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
                            <span className="shrink-0 text-[12px] font-normal text-[var(--ink-3)]">
                              · {r.line}
                            </span>
                          </div>
                          <div className="font-tech mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">
                            {r.sites} 个点播站 · 直播 {r.live}
                          </div>
                        </div>
                        <div className="flex shrink-0 items-center gap-3">
                          <span className="font-tech text-[12px] font-medium text-[var(--ok)]">
                            {r.ms} ms
                          </span>
                          {active && <Check className="h-4 w-4 text-[var(--accent)]" />}
                        </div>
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* 02. Active VOD Sites with Search + Filter + AppleSwitch */}
              <div>
                <div className="mb-2.5 flex flex-wrap items-center justify-between gap-2">
                  <div className="flex items-center gap-2 text-[12px] font-semibold text-[var(--ink-3)]">
                    <Gauge className="h-3.5 w-3.5" />
                    <span>
                      02. 活跃点播站源 ({enabledCount}/{sites.length})
                    </span>
                  </div>
                  <div className="flex items-center gap-2">
                    <div className="relative">
                      <Search className="pointer-events-none absolute top-1/2 left-2.5 h-3.5 w-3.5 -translate-y-1/2 text-[var(--ink-3)]" />
                      <input
                        type="text"
                        value={siteQuery}
                        onChange={(e) => setSiteQuery(e.target.value)}
                        placeholder="筛选站源/协议"
                        className="h-8 w-[140px] rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] pr-2.5 pl-8 text-[12px] focus:border-[var(--accent)] focus:outline-none"
                      />
                    </div>
                    <div className="metal-well inline-flex rounded-full p-0.5 text-[11px]">
                      <button
                        type="button"
                        onClick={() => setOnlyEnabled(false)}
                        className={`rounded-full px-2.5 py-1 font-semibold ${
                          !onlyEnabled ? 'metal-thumb' : 'text-[var(--ink-3)]'
                        }`}
                      >
                        全部
                      </button>
                      <button
                        type="button"
                        onClick={() => setOnlyEnabled(true)}
                        className={`rounded-full px-2.5 py-1 font-semibold ${
                          onlyEnabled ? 'metal-thumb' : 'text-[var(--ink-3)]'
                        }`}
                      >
                        仅已启用
                      </button>
                    </div>
                  </div>
                </div>

                <div className="divide-y divide-[var(--hairline)] border-y border-[var(--hairline)]">
                  {visibleSites.map((s) => (
                    <div
                      key={s.id}
                      className={`flex items-center justify-between gap-3 py-3 transition-colors ${
                        s.on ? 'bg-[var(--soft-fill)] px-2.5' : 'px-1 hover:bg-[var(--soft-fill)]'
                      }`}
                    >
                      <button
                        type="button"
                        onClick={() => onSelectSite(s.id)}
                        className="min-w-0 flex-1 text-left"
                      >
                        <div className="flex flex-wrap items-center gap-2">
                          <span
                            className={`h-2 w-2 shrink-0 rounded-full ${
                              s.st === 'ok' ? 'bg-[var(--ok)]' : 'bg-[var(--warn)]'
                            }`}
                          />
                          <span className="truncate text-[13.5px] font-semibold">{s.name}</span>
                          {s.protocol && (
                            <span className="font-tech rounded bg-[var(--surface-subtle)] px-1.5 py-0.5 text-[10px] font-semibold text-[var(--ink-2)]">
                              {s.protocol}
                            </span>
                          )}
                          {s.on && (
                            <span className="text-[11px] font-semibold text-[var(--accent)]">默认主站</span>
                          )}
                        </div>
                        {s.supportReason && (
                          <div className="mt-0.5 truncate pl-4 text-[11.5px] text-[var(--ink-3)]">
                            {s.supportReason}
                          </div>
                        )}
                      </button>

                      <div className="flex shrink-0 items-center gap-3">
                        <span
                          className={`font-tech text-[12px] font-medium ${
                            s.st === 'ok' ? 'text-[var(--ok)]' : 'text-[var(--warn)]'
                          }`}
                        >
                          {s.ms} ms
                        </span>
                        {!s.on && (
                          <button
                            type="button"
                            onClick={() => onSelectSite(s.id)}
                            className="text-[12px] font-semibold text-[var(--accent)] hover:underline"
                          >
                            切换
                          </button>
                        )}
                        <AppleSwitch
                          checked={s.enabled !== false}
                          onChange={() => onToggleSiteEnabled(s.id)}
                          ariaLabel={`启用站源 ${s.name}`}
                          size="sm"
                        />
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            </div>
          )}

          {/* TAB 1 (Desktop): Import Config */}
          {!isPhone && desktopTab === 'import' && (
            <form onSubmit={handleImportSubmit} className="space-y-4">
              <div>
                <label className="mb-1 block text-[12px] font-semibold text-[var(--ink-2)]">
                  配置名称
                </label>
                <input
                  type="text"
                  value={importName}
                  onChange={(e) => setImportName(e.target.value)}
                  placeholder="例如：家庭自建多仓 / 4K 精品单仓"
                  className="h-10 w-full rounded-[12px] border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-3.5 text-[13px] focus:border-[var(--accent)] focus:outline-none"
                />
              </div>
              <div>
                <label className="mb-1 block text-[12px] font-semibold text-[var(--ink-2)]">
                  订阅 URL 或完整 JSON 配置
                </label>
                <textarea
                  rows={5}
                  value={importUrl}
                  onChange={(e) => setImportUrl(e.target.value)}
                  placeholder="输入 https://... 多仓/单仓订阅链接，或直接粘贴 TVBoxOSC JSON 配置文本"
                  className="font-tech w-full rounded-[12px] border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] p-3.5 text-[12px] focus:border-[var(--accent)] focus:outline-none"
                />
              </div>
              {previewInfo && (
                <div className="rounded-[12px] border border-[var(--ok)]/35 bg-[var(--ok)]/10 px-3.5 py-2.5 text-[12.5px] text-[var(--ok)]">
                  {previewInfo}
                </div>
              )}
              <div className="flex items-center gap-3">
                <button
                  type="button"
                  onClick={handlePreview}
                  className="btn-ui-subtle h-10 rounded-full px-5 text-[13px] font-semibold"
                >
                  解析预览
                </button>
                <button
                  type="submit"
                  className="btn-primary-ui h-10 rounded-full px-6 text-[13px] font-semibold"
                >
                  导入并立即启用
                </button>
              </div>
            </form>
          )}

          {/* TAB 2 (Desktop): Parsers */}
          {!isPhone && desktopTab === 'parsers' && (
            <div className="space-y-2.5">
              <div className="mb-2 flex items-center gap-2 text-[12px] font-semibold text-[var(--ink-3)]">
                <Sliders className="h-3.5 w-3.5" />
                <span>视频解析器策略（Type 0 Web 嗅探 / Type 1 JSON 直出）</span>
              </div>
              {parsers.map((p) => {
                const active = p.id === activeParserId;
                return (
                  <button
                    key={p.id}
                    type="button"
                    onClick={() => onSelectParser(p.id)}
                    className={`flex w-full items-center justify-between gap-3 rounded-[14px] border p-3.5 text-left transition-colors ${
                      active
                        ? 'border-[var(--accent)] bg-[var(--accent-soft)]'
                        : 'border-[var(--hairline)] bg-[var(--surface-elevated)] hover:bg-[var(--soft-fill)]'
                    }`}
                  >
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center gap-2">
                        <span className="truncate text-[13.5px] font-bold">{p.name}</span>
                        <span className="font-tech rounded bg-[var(--surface-subtle)] px-1.5 py-0.5 text-[10.5px] font-semibold text-[var(--ink-2)]">
                          Type {p.type}
                        </span>
                      </div>
                      <div className="mt-0.5 truncate text-[11.5px] text-[var(--ink-3)]">{p.note}</div>
                      <div className="font-tech mt-0.5 truncate text-[11px] opacity-60">{p.url}</div>
                    </div>
                    <div className="flex shrink-0 items-center gap-2.5">
                      <span className="font-tech text-[12px] font-semibold text-[var(--ok)]">
                        {p.ms} ms
                      </span>
                      {active && <Check className="h-4 w-4 text-[var(--accent)]" />}
                    </div>
                  </button>
                );
              })}
            </div>
          )}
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
        aria-label="全局快捷聚合检索"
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
            placeholder="输入片名、原名或首字母（如 MCJJ / GDZW），回车并发检索多子站"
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
              <span className="min-w-0 truncate">在全部已启用子站并发搜索 “{query.trim()}”</span>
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
                      {item.type} · {item.year} · TMDB {item.score} · {item.site}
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
