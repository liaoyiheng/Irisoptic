import { useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  Airplay,
  AlertTriangle,
  ArrowLeft,
  ArrowUpDown,
  Bookmark,
  Check,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  ChevronUp,
  Film,
  Gauge,
  Grid2X2,
  Layers,
  List,
  Play,
  RefreshCw,
  Search,
  Server,
  Wifi,
  X,
} from 'lucide-react';
import { ART_URL, INITIAL_DEVICES } from '../../data/catalog';
import {
  buildChapterMarks,
  buildEpisodeRanges,
  buildSiteRoutesForTitle,
  filterEpisodesByQuery,
  formatTimecode,
  probeRoutesWithAutoSelect,
  resolvePanNoticeForSite,
  type PanAccountState,
  type SiteItem,
  type TitleItem,
  type TitleRouteItem,
} from '../../lib/tvboxLogic';
import type { PlatformId } from '../StageBar';
import { CrossfadeBackdrop } from '../shared/CrossfadeStage';
import { OpticalBrandBackdrop } from '../shared/OpticalBrandBackdrop';

export interface DossierTarget {
  title: TitleItem;
  initialSiteId?: string;
  initialSiteName?: string;
  fromSearch?: boolean;
}

interface TitleDetailPageProps {
  target: DossierTarget | null;
  platform: PlatformId;
  sites: SiteItem[];
  panAccounts?: PanAccountState[];
  favorite: boolean;
  onToggleFavorite: (id: string) => void;
  onPlay: (title: TitleItem, episode?: number, routeLabel?: string) => void;
  onCast: (title: TitleItem, deviceName: string) => void;
  onOpenMultiSite?: (title: TitleItem) => void;
  onOpenPanSettings?: () => void;
  onNotify?: (msg: string) => void;
  onClose: () => void;
}

type RouteFilter = 'all' | '4k' | 'fast';

export function TitleDetailPage({
  target,
  platform,
  sites,
  panAccounts = [],
  favorite,
  onToggleFavorite,
  onPlay,
  onCast,
  onOpenMultiSite,
  onOpenPanSettings,
  onNotify,
  onClose,
}: TitleDetailPageProps) {
  const isPhone = platform === 'phone';
  const isTV = platform === 'tv';
  const title = target?.title ?? null;

  const defaultSiteId = useMemo(() => {
    if (!target) return sites[0]?.id ?? 'wo';
    if (target.initialSiteId && sites.some((s) => s.id === target.initialSiteId)) {
      return target.initialSiteId;
    }
    const byName = sites.find((s) => s.name === target.title.site);
    if (byName) return byName.id;
    return sites.find((s) => s.on)?.id ?? sites[0]?.id ?? 'wo';
  }, [target, sites]);

  const [selectedSiteId, setSelectedSiteId] = useState<string>(defaultSiteId);
  const [selectedRouteId, setSelectedRouteId] = useState<string>('');
  const [routeFilter, setRouteFilter] = useState<RouteFilter>('all');
  const [activeEp, setActiveEp] = useState<number>(title?.ep ?? 1);
  const [reverseOrder, setReverseOrder] = useState(false);
  const [epQuery, setEpQuery] = useState('');
  const [manualRangeIdx, setManualRangeIdx] = useState<number | null>(null);
  const [epViewMode, setEpViewMode] = useState<'grid' | 'list'>('grid');
  const [phoneRoutesExpanded, setPhoneRoutesExpanded] = useState(false);
  const [castOpen, setCastOpen] = useState(false);
  const [probingRoutes, setProbingRoutes] = useState(false);
  const [probeSeed, setProbeSeed] = useState(0);

  const tvRouteRailRef = useRef<HTMLDivElement | null>(null);

  // Sync state whenever a new title/target is opened
  useEffect(() => {
    if (!target) return;
    setSelectedSiteId(defaultSiteId);
    setRouteFilter('all');
    setActiveEp(target.title.ep ?? 1);
    setReverseOrder(false);
    setEpQuery('');
    setManualRangeIdx(null);
    setEpViewMode('grid');
    setPhoneRoutesExpanded(false);
    setCastOpen(false);
    setProbeSeed(0);
  }, [target, defaultSiteId]);

  const activeSite = useMemo(
    () => sites.find((s) => s.id === selectedSiteId) ?? sites[0],
    [sites, selectedSiteId]
  );

  const panNotice = useMemo(
    () => resolvePanNoticeForSite(activeSite, panAccounts),
    [activeSite, panAccounts]
  );

  const baseRoutes: TitleRouteItem[] = useMemo(() => {
    if (!title || !activeSite) return [];
    return buildSiteRoutesForTitle(title, activeSite);
  }, [title, activeSite]);

  const allRoutes: TitleRouteItem[] = useMemo(() => {
    if (probeSeed === 0) return baseRoutes;
    return probeRoutesWithAutoSelect(baseRoutes, probeSeed).routes;
  }, [baseRoutes, probeSeed]);

  const handleProbeRoutes = () => {
    setProbingRoutes(true);
    window.setTimeout(() => {
      const nextSeed = probeSeed + 1;
      const result = probeRoutesWithAutoSelect(baseRoutes, nextSeed);
      setProbeSeed(nextSeed);
      if (result.fastestRouteId) {
        setSelectedRouteId(result.fastestRouteId);
      }
      setProbingRoutes(false);
      onNotify?.('线路测速完成，已自动切换至最快可用线路');
    }, 360);
  };

  const renderPanNoticeBanner = (darkSurface: boolean) => {
    if (!panNotice) return null;
    const copy =
      panNotice === 'PAN_AUTH_EXPIRED'
        ? { title: '网盘登录令牌已过期', desc: '当前站源依赖阿里云盘等凭证，请重新扫码续签后播放原画流。' }
        : panNotice === 'PAN_QUOTA_FULL'
          ? { title: '网盘转存临时空间不足', desc: '请清理网盘临时目录或切换免登录线路。' }
          : { title: '需要配置网盘账号凭证', desc: '该站源为网盘直连源，请先在设置中扫码登录对应网盘。' };
    return (
      <div
        className={`flex flex-wrap items-center justify-between gap-3 rounded-[14px] border px-4 py-3 ${
          darkSurface
            ? 'border-[#fbbf24]/45 bg-[#fbbf24]/14 text-white'
            : 'border-[var(--warn)]/40 bg-[var(--warn)]/10 text-[var(--ink-1)]'
        }`}
      >
        <div className="flex min-w-0 flex-1 items-start gap-2.5">
          <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-[var(--warn)]" />
          <div className="min-w-0">
            <div className="text-[13px] font-bold">{copy.title}</div>
            <div className={`mt-0.5 text-[11.5px] ${darkSurface ? 'text-white/75' : 'text-[var(--ink-2)]'}`}>
              {copy.desc}
            </div>
          </div>
        </div>
        <div className="flex shrink-0 items-center gap-2">
          {onOpenPanSettings && (
            <button
              type="button"
              onClick={() => {
                onClose();
                onOpenPanSettings();
              }}
              className={
                darkSurface
                  ? 'btn-primary-cinema h-8 rounded-full px-3.5 text-[12px] font-semibold'
                  : 'btn-primary-ui h-8 rounded-full px-3.5 text-[12px] font-semibold'
              }
            >
              前往网盘设置
            </button>
          )}
          <button
            type="button"
            onClick={handleProbeRoutes}
            className={`h-8 rounded-full px-3 text-[12px] font-semibold ${
              darkSurface ? 'btn-cinema-frosted' : 'btn-ui-subtle'
            }`}
          >
            重试
          </button>
        </div>
      </div>
    );
  };

  const renderProbeTag = (route: TitleRouteItem) => {
    if (!route.probeStatus || route.probeStatus === 'idle') return null;
    if (route.probeStatus === 'fast') {
      return <span className="font-tech rounded bg-[var(--ok)]/16 px-1.5 py-0.5 text-[10px] font-semibold text-[var(--ok)]">极速</span>;
    }
    if (route.probeStatus === 'slow') {
      return <span className="font-tech rounded bg-[var(--warn)]/16 px-1.5 py-0.5 text-[10px] font-semibold text-[var(--warn)]">较慢</span>;
    }
    if (route.probeStatus === 'unavailable') {
      return <span className="font-tech rounded bg-[var(--danger)]/16 px-1.5 py-0.5 text-[10px] font-semibold text-[var(--danger)]">不可用</span>;
    }
    return null;
  };

  const filteredRoutes = useMemo(() => {
    if (routeFilter === '4k') {
      const only4k = allRoutes.filter((r) => r.quality.includes('2160P') || r.quality.includes('4K'));
      return only4k.length > 0 ? only4k : allRoutes;
    }
    if (routeFilter === 'fast') {
      return [...allRoutes].sort((a, b) => a.latencyMs - b.latencyMs);
    }
    return allRoutes;
  }, [allRoutes, routeFilter]);

  const activeRoute = useMemo(() => {
    return (
      allRoutes.find((r) => r.id === selectedRouteId) ??
      filteredRoutes[0] ??
      allRoutes[0] ??
      null
    );
  }, [allRoutes, filteredRoutes, selectedRouteId]);

  // Reset selectedRouteId when site changes
  useEffect(() => {
    if (baseRoutes.length > 0) {
      setSelectedRouteId(baseRoutes[0].id);
      setProbeSeed(0);
    }
  }, [selectedSiteId, baseRoutes]);

  const totalEps = activeRoute?.episodeCount ?? title?.eps ?? 1;
  const clampedActiveEp = Math.min(Math.max(1, activeEp), totalEps);
  const chunkSize = isPhone ? 15 : 20;

  const ranges = useMemo(
    () => buildEpisodeRanges(totalEps, chunkSize, reverseOrder),
    [totalEps, chunkSize, reverseOrder]
  );

  const activeRangeIdx = useMemo(() => {
    if (manualRangeIdx !== null && manualRangeIdx >= 0 && manualRangeIdx < ranges.length) {
      return manualRangeIdx;
    }
    const foundIdx = ranges.findIndex((r) => r.episodes.includes(clampedActiveEp));
    return foundIdx >= 0 ? foundIdx : 0;
  }, [manualRangeIdx, ranges, clampedActiveEp]);

  const setActiveRangeIdx = (idx: number) => setManualRangeIdx(idx);

  const allOrderedEpisodes = useMemo(() => {
    const list = Array.from({ length: totalEps }, (_, i) => i + 1);
    return reverseOrder ? list.reverse() : list;
  }, [totalEps, reverseOrder]);

  const visibleEpisodes = useMemo(() => {
    if (epQuery.trim()) {
      return filterEpisodesByQuery(allOrderedEpisodes, epQuery);
    }
    return ranges[activeRangeIdx]?.episodes ?? allOrderedEpisodes;
  }, [epQuery, allOrderedEpisodes, ranges, activeRangeIdx]);

  const chapters = useMemo(() => (title ? buildChapterMarks(title) : []), [title]);

  if (!target || !title) return null;

  const launchPlay = (ep?: number, route?: TitleRouteItem | null) => {
    const useRoute = route ?? activeRoute;
    const epToPlay = totalEps > 1 ? (ep ?? clampedActiveEp) : 1;
    const label = useRoute ? `${useRoute.siteName} · ${useRoute.name}` : title.site;
    onPlay(title, epToPlay, label);
    onClose();
  };

  const scrollTvRoutes = (delta: number) => {
    tvRouteRailRef.current?.scrollBy({ left: delta, behavior: 'smooth' });
  };

  /* =========================================================================
     1. ANDROID PHONE (393x852) — DEDICATED FULL-SCREEN NATIVE DETAIL PAGE
     ========================================================================= */
  if (isPhone) {
    const visiblePhoneRoutes = phoneRoutesExpanded
      ? filteredRoutes
      : filteredRoutes.slice(0, 6);

    return (
      <motion.div
        key={`detail-phone-${title.id}`}
        initial={{ opacity: 0, x: 18 }}
        animate={{ opacity: 1, x: 0 }}
        exit={{ opacity: 0, x: 18 }}
        transition={{ duration: 0.22, ease: [0.16, 1, 0.3, 1] }}
        role="region"
        aria-label={`${title.t} 详情与选集页面`}
        className="absolute inset-0 z-50 flex flex-col overflow-hidden bg-[var(--app-bg)] text-[var(--ink-1)]"
      >
        <OpticalBrandBackdrop variant="workspace" />

        {/* Minimal Phone Status Bar */}
        <div className="pointer-events-none absolute top-0 right-0 left-0 z-30 flex h-10 items-center justify-between px-6 text-[11.5px] font-semibold text-white">
          <span className="font-tech">9:41</span>
          <div className="h-[20px] w-[88px] rounded-full bg-black" />
          <div className="flex items-center gap-1.5">
            <Wifi className="h-3 w-3" />
            <span className="font-tech">5G</span>
          </div>
        </div>

        {/* Minimal Status-Safe Top Floating Action Bar */}
        <div className="pointer-events-none absolute top-0 right-0 left-0 z-30 flex items-center justify-between px-4 pt-11">
          <button
            type="button"
            onClick={onClose}
            aria-label="返回上一页"
            className="btn-cinema-frosted pointer-events-auto flex h-10 w-10 items-center justify-center rounded-full text-white"
          >
            <ArrowLeft className="h-4.5 w-4.5" />
          </button>

          <div className="pointer-events-auto flex items-center gap-2">
            {onOpenMultiSite && !target.fromSearch && (
              <button
                type="button"
                onClick={() => {
                  onClose();
                  onOpenMultiSite(title);
                }}
                aria-label="全站聚合比源"
                className="btn-cinema-frosted flex h-10 items-center gap-1.5 rounded-full px-3 text-[12px] font-semibold text-white"
              >
                <Layers className="h-3.5 w-3.5" />
                <span>比源</span>
              </button>
            )}
            <button
              type="button"
              onClick={() => onToggleFavorite(title.id)}
              aria-label={favorite ? '移出片单' : '加入片单'}
              className={`btn-cinema-frosted flex h-10 w-10 items-center justify-center rounded-full ${
                favorite ? 'text-[#7ae2ec]' : 'text-white'
              }`}
            >
              <Bookmark className={`h-4 w-4 ${favorite ? 'fill-current' : ''}`} />
            </button>
          </div>
        </div>

        {/* Full-Screen Scrollable Detail Content */}
        <div className="no-scrollbar relative z-20 flex-1 overflow-y-auto pb-24">
          {/* Full-Bleed Top Hero */}
          <section className="relative h-[276px] w-full overflow-hidden bg-[#090a0e] text-white">
            <img
              src={ART_URL[title.bd]}
              alt={title.t}
              referrerPolicy="no-referrer"
              className="h-full w-full object-cover"
            />
            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-0"
              style={{
                background:
                  'linear-gradient(180deg, rgba(8, 10, 16, 0.56) 0%, rgba(8, 10, 16, 0.14) 34%, rgba(8, 10, 16, 0.68) 72%, rgba(8, 10, 16, 0.86) 100%)',
              }}
            />
            <div
              aria-hidden="true"
              className="pointer-events-none absolute right-0 bottom-0 left-0 h-6"
              style={{
                background: 'linear-gradient(180deg, transparent 0%, var(--app-bg) 100%)',
              }}
            />
            <div className="absolute inset-0 z-10 flex items-end px-4 pb-6">
              <div className="flex w-full items-end gap-3.5">
                <img
                  src={ART_URL[title.po]}
                  alt={title.t}
                  referrerPolicy="no-referrer"
                  className="h-[112px] w-[76px] shrink-0 rounded-[10px] object-cover shadow-2xl ring-1 ring-white/25"
                />
                <div className="min-w-0 flex-1 pb-0.5 drop-shadow-[0_1px_6px_rgba(0,0,0,0.65)]">
                  <h1 className="font-cinema-title truncate text-[22px] leading-tight font-bold tracking-[-0.025em] text-white">
                    {title.t}
                  </h1>
                  <div className="mt-1 flex flex-wrap items-center gap-x-1.5 gap-y-0.5 text-[11.5px] font-medium text-white/92">
                    <span className="font-editorial-num text-[14px] text-[#7ae2ec]">
                      {title.score}分
                    </span>
                    <span className="text-white/45">·</span>
                    <span>{title.year}</span>
                    <span className="text-white/45">·</span>
                    <span>{title.region}</span>
                    <span className="text-white/45">·</span>
                    <span>{totalEps > 1 ? `共${totalEps}集` : '电影'}</span>
                  </div>
                  <div className="font-tech mt-0.5 truncate text-[11px] font-medium text-white/88">
                    {title.genre} · {activeRoute?.quality ?? `${title.q} ${title.hdr}`}
                  </div>
                </div>
              </div>
            </div>
          </section>

          {/* Synopsis & Pan Notice */}
          <div className="space-y-3 px-4 pt-3.5">
            <p className="text-[13px] leading-relaxed text-[var(--ink-2)]">{title.desc}</p>
            {title.left && (
              <div className="font-tech inline-flex items-center gap-1.5 rounded-full bg-[var(--accent-soft)] px-3 py-1 text-[11px] font-semibold text-[var(--accent)]">
                上次看到 第 {String(title.ep ?? 1).padStart(2, '0')} 集 · {title.left}
              </div>
            )}
            {renderPanNoticeBanner(false)}
          </div>

          {/* Site Switcher Strip */}
          <section className="mt-5 px-4">
            <div className="mb-2 flex items-center justify-between">
              <h2 className="flex items-center gap-1.5 text-[13.5px] font-bold">
                <Server className="h-3.5 w-3.5 text-[var(--accent)]" />
                <span>切换站源</span>
              </h2>
              <span className="font-tech text-[11px] text-[var(--ink-3)]">
                {sites.length} 个可用站
              </span>
            </div>
            <div className="no-scrollbar flex items-center gap-2 overflow-x-auto pb-1">
              {sites.map((s) => {
                const active = s.id === activeSite?.id;
                return (
                  <button
                    key={s.id}
                    type="button"
                    onClick={() => setSelectedSiteId(s.id)}
                    className={`flex h-9 shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full px-3.5 text-[12px] font-semibold transition-colors ${
                      active ? 'btn-primary-ui' : 'btn-ui-subtle text-[var(--ink-2)]'
                    }`}
                  >
                    <span
                      className={`h-1.5 w-1.5 shrink-0 rounded-full ${
                        s.st === 'ok' ? 'bg-[var(--ok)]' : 'bg-[var(--warn)]'
                      }`}
                    />
                    <span>{s.name}</span>
                    <span className="font-tech text-[10.5px] opacity-70">{s.ms}ms</span>
                  </button>
                );
              })}
            </div>
          </section>

          {/* Multi-Route Line Selector (Horizontal Swipe + Full Vertical Expand) */}
          <section className="mt-5 px-4">
            <div className="mb-2.5 flex items-center justify-between gap-2">
              <h2 className="flex items-center gap-1.5 text-[13.5px] font-bold">
                <Gauge className="h-3.5 w-3.5 text-[var(--accent)]" />
                <span>播放线路</span>
                <span className="font-tech text-[11.5px] font-normal text-[var(--ink-3)]">
                  · {filteredRoutes.length} 条
                </span>
              </h2>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={handleProbeRoutes}
                  disabled={probingRoutes}
                  className="btn-ui-subtle flex h-7.5 items-center gap-1 rounded-full px-2.5 text-[11px] font-semibold"
                >
                  <RefreshCw className={`h-3 w-3 ${probingRoutes ? 'animate-spin' : ''}`} />
                  <span>{probingRoutes ? '测速中' : '测速'}</span>
                </button>
                <button
                  type="button"
                  onClick={() => setPhoneRoutesExpanded((v) => !v)}
                  className="flex h-8 items-center gap-1 text-[12px] font-semibold text-[var(--accent)]"
                >
                  <span>{phoneRoutesExpanded ? '收起' : `全部 (${filteredRoutes.length})`}</span>
                  {phoneRoutesExpanded ? (
                    <ChevronUp className="h-3.5 w-3.5" />
                  ) : (
                    <ChevronDown className="h-3.5 w-3.5" />
                  )}
                </button>
              </div>
            </div>

            {phoneRoutesExpanded ? (
              <div className="space-y-2">
                {filteredRoutes.map((route) => {
                  const active = route.id === activeRoute?.id;
                  return (
                    <button
                      key={route.id}
                      type="button"
                      onClick={() => setSelectedRouteId(route.id)}
                      className={`flex min-h-[60px] w-full items-center justify-between gap-3 rounded-[14px] px-3.5 py-2.5 text-left transition-all ${
                        active
                          ? 'border border-[var(--accent)] bg-[var(--accent-soft)]'
                          : 'surface-glass'
                      }`}
                    >
                      <div className="min-w-0 flex-1">
                        <div className="flex items-center gap-1.5">
                          <span className="truncate text-[13px] font-semibold">{route.name}</span>
                          {route.recommended && (
                            <span className="shrink-0 text-[10.5px] font-semibold text-[var(--accent)]">
                              推荐
                            </span>
                          )}
                        </div>
                        <div className="font-tech mt-0.5 truncate text-[11px] text-[var(--ink-3)]">
                          {route.quality} · {route.bitrate} · 共{route.episodeCount}集
                        </div>
                      </div>
                      <div className="flex shrink-0 items-center gap-2">
                        {renderProbeTag(route)}
                        <span
                          className={`font-tech text-[11.5px] font-semibold ${
                            route.status === 'ok' ? 'text-[var(--ok)]' : 'text-[var(--warn)]'
                          }`}
                        >
                          {route.latencyMs}ms
                        </span>
                        {active && <Check className="h-4 w-4 text-[var(--accent)]" />}
                      </div>
                    </button>
                  );
                })}
              </div>
            ) : (
              <div className="no-scrollbar flex gap-2.5 overflow-x-auto pb-1">
                {visiblePhoneRoutes.map((route) => {
                  const active = route.id === activeRoute?.id;
                  return (
                    <button
                      key={route.id}
                      type="button"
                      onClick={() => setSelectedRouteId(route.id)}
                      className={`flex w-[184px] shrink-0 flex-col justify-between rounded-[14px] p-3 text-left transition-all ${
                        active
                          ? 'border border-[var(--accent)] bg-[var(--accent-soft)]'
                          : 'surface-glass'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-1.5">
                        <span className="truncate text-[12.5px] font-semibold">{route.name}</span>
                        {renderProbeTag(route)}
                      </div>
                      <div className="font-tech mt-1.5 truncate text-[11px] text-[var(--ink-3)]">
                        {route.quality} · {route.bitrate}
                      </div>
                      <div className="font-tech mt-1.5 flex items-center justify-between text-[11px]">
                        <span
                          className={`font-semibold ${
                            route.status === 'ok' ? 'text-[var(--ok)]' : 'text-[var(--warn)]'
                          }`}
                        >
                          {route.latencyMs} ms
                        </span>
                        <span className="text-[var(--ink-3)]">
                          {route.episodeCount > 1 ? `共${route.episodeCount}集` : '正片'}
                        </span>
                      </div>
                    </button>
                  );
                })}
              </div>
            )}
          </section>

          {/* Scalable Episode Picker or Movie Chapters */}
          <section className="mt-5 px-4">
            {totalEps > 1 ? (
              <>
                <div className="mb-2.5 flex items-center justify-between gap-2">
                  <div className="flex items-center gap-1.5">
                    <h2 className="text-[14px] font-bold">选集</h2>
                    <span className="font-tech text-[11.5px] text-[var(--ink-3)]">
                      · 共 {totalEps} 集
                    </span>
                  </div>
                  <div className="flex items-center gap-2">
                    <div className="relative">
                      <input
                        type="text"
                        inputMode="numeric"
                        value={epQuery}
                        onChange={(e) => setEpQuery(e.target.value)}
                        placeholder="找集数"
                        aria-label="快速定位集数"
                        className="font-tech h-8 w-[76px] rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-2.5 text-[11.5px] text-[var(--ink-1)] placeholder:text-[var(--ink-3)] focus:border-[var(--accent)] focus:outline-none"
                      />
                      {epQuery && (
                        <button
                          type="button"
                          onClick={() => setEpQuery('')}
                          aria-label="清空集数搜索"
                          className="absolute top-1/2 right-2 -translate-y-1/2 text-[var(--ink-3)]"
                        >
                          <X className="h-3 w-3" />
                        </button>
                      )}
                    </div>
                    <button
                      type="button"
                      onClick={() => setReverseOrder((v) => !v)}
                      className="btn-ui-subtle flex h-8 items-center gap-1 rounded-full px-2.5 text-[11.5px] font-medium"
                    >
                      <ArrowUpDown className="h-3 w-3" />
                      <span>{reverseOrder ? '倒序' : '正序'}</span>
                    </button>
                  </div>
                </div>

                {/* Range Tabs for High Episode Counts */}
                {ranges.length > 1 && !epQuery.trim() && (
                  <div className="no-scrollbar mb-3 flex items-center gap-1.5 overflow-x-auto pb-0.5">
                    {ranges.map((chunk, idx) => {
                      const active = idx === activeRangeIdx;
                      return (
                        <button
                          key={chunk.id}
                          type="button"
                          onClick={() => setActiveRangeIdx(idx)}
                          className={`font-tech h-8 shrink-0 whitespace-nowrap rounded-full px-3 text-[11.5px] font-semibold transition-colors ${
                            active ? 'btn-primary-ui' : 'btn-ui-subtle text-[var(--ink-2)]'
                          }`}
                        >
                          {chunk.label}
                        </button>
                      );
                    })}
                  </div>
                )}

                {visibleEpisodes.length === 0 ? (
                  <div className="surface-glass rounded-[14px] py-8 text-center text-[12.5px] text-[var(--ink-3)]">
                    未找到第 {epQuery} 集
                  </div>
                ) : (
                  <div className="grid grid-cols-5 gap-2">
                    {visibleEpisodes.map((ep) => {
                      const isCurrent = ep === clampedActiveEp;
                      const isResumeEp = title.ep === ep && Boolean(title.pct);
                      return (
                        <button
                          key={ep}
                          type="button"
                          onClick={() => {
                            setActiveEp(ep);
                            launchPlay(ep);
                          }}
                          className={`font-tech relative flex h-11 items-center justify-center overflow-hidden rounded-[11px] text-[13px] font-semibold transition-all ${
                            isCurrent ? 'btn-primary-ui' : 'btn-ui-subtle text-[var(--ink-1)]'
                          }`}
                        >
                          <span>{String(ep).padStart(2, '0')}</span>
                          {isResumeEp && (
                            <span
                              className="prism-progress absolute right-1.5 bottom-1 left-1.5 h-[2.5px]"
                              style={{ width: `${Math.round((title.pct ?? 0.5) * 75)}%` }}
                            />
                          )}
                        </button>
                      );
                    })}
                  </div>
                )}
              </>
            ) : (
              <div>
                <h2 className="mb-2.5 flex items-center gap-1.5 text-[14px] font-bold">
                  <Film className="h-3.5 w-3.5 text-[var(--accent)]" />
                  <span>正片章节定位</span>
                </h2>
                <div className="grid grid-cols-2 gap-2">
                  {chapters.map((ch) => (
                    <button
                      key={ch.label}
                      type="button"
                      onClick={() => launchPlay(1)}
                      className="surface-glass flex min-h-[48px] items-center justify-between rounded-[12px] px-3 py-2 text-left"
                    >
                      <span className="truncate text-[12.5px] font-semibold">{ch.label}</span>
                      <span className="font-tech shrink-0 text-[11px] text-[var(--ink-3)]">
                        {formatTimecode(ch.sec)}
                      </span>
                    </button>
                  ))}
                </div>
              </div>
            )}
          </section>

          {/* Compact LAN Cast Targets */}
          <section className="mt-5 px-4 pb-4">
            <h2 className="mb-2 flex items-center gap-1.5 text-[13.5px] font-bold">
              <Airplay className="h-3.5 w-3.5 text-[var(--accent)]" />
              <span>局域网投屏推送</span>
            </h2>
            <div className="surface-glass divide-y divide-[var(--hairline)] rounded-[14px] px-3.5">
              {INITIAL_DEVICES.slice(0, 3).map((dev) => (
                <button
                  key={dev.id}
                  type="button"
                  onClick={() => onCast(title, dev.name)}
                  className="flex min-h-[48px] w-full items-center justify-between gap-2 py-2.5 text-left"
                >
                  <span className="flex min-w-0 items-center gap-2 text-[13px] font-medium">
                    <Wifi className="h-3.5 w-3.5 shrink-0 text-[var(--ink-3)]" />
                    <span className="truncate">{dev.name}</span>
                  </span>
                  <span className="shrink-0 text-[12px] font-semibold text-[var(--accent)]">
                    推送
                  </span>
                </button>
              ))}
            </div>
          </section>
        </div>

        {/* Sticky Thumb-Zone Bottom CTA Bar (~68px = 8% of 852pt viewport, under 15% cap) */}
        <div className="relative z-30 shrink-0 border-t border-[var(--hairline)] bg-[var(--app-bg)]/92 px-4 py-3 backdrop-blur-2xl">
          <button
            type="button"
            onClick={() => launchPlay(clampedActiveEp)}
            className="btn-primary-ui flex h-12 w-full items-center justify-center gap-2 rounded-full px-5 text-[14px] font-semibold shadow-lg"
          >
            <Play className="h-4 w-4 shrink-0 fill-current" />
            <span className="truncate">
              {totalEps > 1 ? `播放第 ${clampedActiveEp} 集` : '立即播放正片'}
              {activeRoute ? ` · ${activeRoute.name}` : ''}
            </span>
          </button>
        </div>
      </motion.div>
    );
  }

  /* =========================================================================
     2. ANDROID TV (1920x1080) — DEDICATED 10FT FULL-SCREEN DETAIL PAGE
     ========================================================================= */
  if (isTV) {
    return (
      <motion.div
        key={`detail-tv-${title.id}`}
        initial={{ opacity: 0, scale: 0.99 }}
        animate={{ opacity: 1, scale: 1 }}
        exit={{ opacity: 0, scale: 0.99 }}
        transition={{ duration: 0.22, ease: [0.16, 1, 0.3, 1] }}
        role="region"
        aria-label={`${title.t} 电视端详情与选集页面`}
        className="absolute inset-0 z-50 flex flex-col overflow-hidden bg-[#08090c] text-white"
      >
        {/* Full-Bleed 10ft Cinema Backdrop */}
        <CrossfadeBackdrop
          src={ART_URL[title.bd]}
          alt={title.t}
          ambientHue={title.ambientHue}
        />
        <div
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 z-10"
          style={{
            background:
              'linear-gradient(180deg, rgba(8,9,14,0.72) 0%, rgba(8,9,14,0.46) 28%, rgba(8,9,14,0.88) 64%, #08090c 100%)',
          }}
        />
        <OpticalBrandBackdrop variant="hero" forceDark />

        {/* Top TV Floating Navigation Bar */}
        <header className="relative z-30 flex h-[84px] shrink-0 items-center justify-between gap-6 px-14 pt-3">
          <div className="flex items-center gap-4">
            <button
              type="button"
              onClick={onClose}
              aria-label="返回上一页"
              className="btn-cinema-frosted flex h-11 items-center gap-2 rounded-full px-5 text-[15px] font-semibold text-white"
            >
              <ArrowLeft className="h-4.5 w-4.5" />
              <span>{target.fromSearch ? '返回搜索结果' : '返回'}</span>
            </button>
            <div className="flex items-center gap-2 text-[15px] text-white/70">
              <span className="font-semibold text-white">{title.t}</span>
              <span>·</span>
              <span>{activeSite?.name}</span>
              <span>·</span>
              <span className="font-tech">{allRoutes.length} 条线路</span>
            </div>
          </div>

          <div className="relative flex items-center gap-3">
            {onOpenMultiSite && !target.fromSearch && (
              <button
                type="button"
                onClick={() => {
                  onClose();
                  onOpenMultiSite(title);
                }}
                className="btn-cinema-frosted flex h-11 items-center gap-2 rounded-full px-5 text-[14.5px] font-semibold text-white"
              >
                <Layers className="h-4 w-4" />
                <span>全站聚合比源</span>
              </button>
            )}
            <button
              type="button"
              onClick={() => setCastOpen((v) => !v)}
              className="btn-cinema-frosted flex h-11 items-center gap-2 rounded-full px-5 text-[14.5px] font-semibold text-white"
            >
              <Airplay className="h-4 w-4" />
              <span>局域网推送</span>
            </button>

            <AnimatePresence>
              {castOpen && (
                <motion.div
                  initial={{ opacity: 0, y: 8, scale: 0.96 }}
                  animate={{ opacity: 1, y: 0, scale: 1 }}
                  exit={{ opacity: 0, y: 6, scale: 0.96 }}
                  transition={{ duration: 0.16 }}
                  className="surface-player-dock absolute top-14 right-0 z-50 w-72 rounded-[18px] p-3"
                >
                  <div className="mb-2 px-2 text-[12.5px] font-semibold text-white/60">
                    选择接收设备
                  </div>
                  <div className="space-y-1">
                    {INITIAL_DEVICES.map((dev) => (
                      <button
                        key={dev.id}
                        type="button"
                        onClick={() => {
                          onCast(title, dev.name);
                          setCastOpen(false);
                        }}
                        className="flex w-full items-center justify-between rounded-[12px] px-3 py-2.5 text-left text-[14px] text-white transition-colors hover:bg-white/12"
                      >
                        <span className="truncate">{dev.name}</span>
                        <span className="text-[12.5px] font-semibold text-[#7ae2ec]">推送</span>
                      </button>
                    ))}
                  </div>
                </motion.div>
              )}
            </AnimatePresence>
          </div>
        </header>

        {/* Main 10ft Scrollable Workspace */}
        <div className="thin-scrollbar relative z-20 flex-1 overflow-y-auto px-14 pt-3 pb-12">
          {/* Upper Hero Lockup */}
          <section className="flex items-end gap-8">
            <img
              src={ART_URL[title.po]}
              alt={title.t}
              referrerPolicy="no-referrer"
              className="h-[246px] w-[166px] shrink-0 rounded-[16px] object-cover shadow-2xl ring-1 ring-white/22"
            />
            <div className="min-w-0 flex-1 pb-1">
              <div className="flex items-center gap-3 text-[16px] font-medium text-white/84">
                <span className="font-editorial-num text-[26px] leading-none text-[#7ae2ec]">
                  {title.score}分
                </span>
                <span className="text-white/35">·</span>
                <span>{title.year}</span>
                <span className="text-white/35">·</span>
                <span>{title.region}</span>
                <span className="text-white/35">·</span>
                <span>{title.genre}</span>
                <span className="text-white/35">·</span>
                <span className="font-tech">{activeRoute?.quality ?? `${title.q} ${title.hdr}`}</span>
                <span className="text-white/35">·</span>
                <span>{totalEps > 1 ? `全 ${totalEps} 集` : '院线正片'}</span>
              </div>

              <h1 className="font-cinema-title mt-2 text-[48px] leading-[1.1] font-bold tracking-[-0.03em] text-white">
                {title.t}
              </h1>

              <p className="mt-3 max-w-4xl line-clamp-2 text-[17px] leading-relaxed text-white/78">
                {title.desc}
              </p>

              <div className="mt-5 flex flex-wrap items-center gap-4">
                <button
                  type="button"
                  onClick={() => launchPlay(clampedActiveEp)}
                  className="prism-focus-cta flex h-13 items-center gap-2.5 rounded-full px-8 text-[17px] font-bold"
                >
                  <Play className="h-5 w-5 fill-current" />
                  <span>
                    {totalEps > 1 ? `立即播放 第 ${clampedActiveEp} 集` : '立即播放正片'}
                  </span>
                </button>

                <button
                  type="button"
                  onClick={() => onToggleFavorite(title.id)}
                  className={`btn-cinema-frosted flex h-13 items-center gap-2 rounded-full px-6 text-[16px] font-semibold ${
                    favorite ? 'text-[#7ae2ec]' : 'text-white'
                  }`}
                >
                  <Bookmark className={`h-4.5 w-4.5 ${favorite ? 'fill-current' : ''}`} />
                  <span>{favorite ? '已在片单' : '加入片单'}</span>
                </button>

                {activeRoute && (
                  <div className="font-tech ml-2 text-[14px] text-white/62">
                    当前线路：{activeRoute.name} ({activeRoute.bitrate} · {activeRoute.latencyMs}ms)
                  </div>
                )}
              </div>
            </div>
          </section>

          {panNotice && <div className="mt-6">{renderPanNoticeBanner(true)}</div>}

          {/* Band 1: Site Tabs + Spacious Horizontal Route Rail */}
          <section className="mt-8">
            <div className="mb-3.5 flex items-center justify-between gap-4">
              <div className="flex items-center gap-3 overflow-x-auto">
                <span className="shrink-0 text-[18px] font-bold text-white">站源与线路</span>
                <div className="flex items-center gap-2">
                  {sites.map((s) => {
                    const active = s.id === activeSite?.id;
                    return (
                      <button
                        key={s.id}
                        type="button"
                        onClick={() => setSelectedSiteId(s.id)}
                        className={`flex h-10 shrink-0 items-center gap-2 whitespace-nowrap rounded-full px-4 text-[14.5px] font-semibold transition-all ${
                          active
                            ? 'bg-white text-[#090a0e]'
                            : 'btn-cinema-frosted text-white/80 hover:text-white'
                        }`}
                      >
                        <span
                          className={`h-2 w-2 rounded-full ${
                            s.st === 'ok' ? 'bg-[var(--ok)]' : 'bg-[var(--warn)]'
                          }`}
                        />
                        <span>{s.name}</span>
                        <span className="font-tech text-[12px] opacity-65">{s.ms}ms</span>
                      </button>
                    );
                  })}
                </div>
              </div>

              <div className="flex shrink-0 items-center gap-2">
                <button
                  type="button"
                  onClick={handleProbeRoutes}
                  disabled={probingRoutes}
                  className="btn-cinema-frosted flex h-9 items-center gap-1.5 rounded-full px-3.5 text-[13px] font-semibold text-white"
                >
                  <RefreshCw className={`h-3.5 w-3.5 ${probingRoutes ? 'animate-spin' : ''}`} />
                  <span>{probingRoutes ? '线路测速中…' : '全线路测速'}</span>
                </button>
                <span className="font-tech mr-1 text-[14px] text-white/55">
                  共 {filteredRoutes.length} 条
                </span>
                <button
                  type="button"
                  onClick={() => scrollTvRoutes(-420)}
                  aria-label="向左滚动线路"
                  className="btn-cinema-frosted flex h-9 w-9 items-center justify-center rounded-full"
                >
                  <ChevronLeft className="h-4.5 w-4.5" />
                </button>
                <button
                  type="button"
                  onClick={() => scrollTvRoutes(420)}
                  aria-label="向右滚动线路"
                  className="btn-cinema-frosted flex h-9 w-9 items-center justify-center rounded-full"
                >
                  <ChevronRight className="h-4.5 w-4.5" />
                </button>
              </div>
            </div>

            <div
              ref={tvRouteRailRef}
              className="no-scrollbar flex gap-4 overflow-x-auto py-1.5"
            >
              {filteredRoutes.map((route) => {
                const active = route.id === activeRoute?.id;
                return (
                  <button
                    key={route.id}
                    type="button"
                    onClick={() => setSelectedRouteId(route.id)}
                    onDoubleClick={() => launchPlay(clampedActiveEp, route)}
                    className={`flex w-[296px] shrink-0 flex-col justify-between rounded-[16px] p-4 text-left transition-all duration-150 ${
                      active
                        ? 'prism-focus-card bg-white/16 text-white'
                        : 'surface-cinema-glass text-white/84 hover:bg-white/12'
                    }`}
                  >
                    <div className="flex items-start justify-between gap-2">
                      <span className="truncate text-[16px] font-bold text-white">
                        {route.name}
                      </span>
                      <div className="flex shrink-0 items-center gap-1.5">
                        {renderProbeTag(route)}
                        {route.recommended && (
                          <span className="shrink-0 text-[12px] font-semibold text-[#7ae2ec]">
                            推荐
                          </span>
                        )}
                      </div>
                    </div>
                    <div className="font-tech mt-2 truncate text-[13px] text-white/70">
                      {route.quality} · {route.codec} · {route.bitrate}
                    </div>
                    <div className="mt-2.5 flex items-center justify-between text-[13px]">
                      <span className="truncate text-white/55">{route.note}</span>
                      <span
                        className={`font-tech ml-2 shrink-0 font-semibold ${
                          route.status === 'ok' ? 'text-[var(--ok)]' : 'text-[var(--warn)]'
                        }`}
                      >
                        {route.latencyMs} ms
                      </span>
                    </div>
                  </button>
                );
              })}
            </div>
          </section>

          {/* Band 2: Spacious 10ft Episode Grid with Range Chunks */}
          <section className="mt-8">
            {totalEps > 1 ? (
              <>
                <div className="mb-4 flex items-center justify-between gap-4">
                  <div className="flex items-center gap-4">
                    <h2 className="text-[20px] font-bold text-white">
                      选集 <span className="font-tech text-[15px] font-normal text-white/55">· 共 {totalEps} 集</span>
                    </h2>

                    {ranges.length > 1 && (
                      <div className="flex items-center gap-2">
                        {ranges.map((chunk, idx) => {
                          const active = idx === activeRangeIdx;
                          return (
                            <button
                              key={chunk.id}
                              type="button"
                              onClick={() => setActiveRangeIdx(idx)}
                              className={`font-tech h-9 rounded-full px-4 text-[14px] font-semibold transition-all ${
                                active
                                  ? 'bg-white text-[#090a0e]'
                                  : 'btn-cinema-frosted text-white/78 hover:text-white'
                              }`}
                            >
                              {chunk.label}
                            </button>
                          );
                        })}
                      </div>
                    )}
                  </div>

                  <button
                    type="button"
                    onClick={() => setReverseOrder((v) => !v)}
                    className="btn-cinema-frosted flex h-10 items-center gap-2 rounded-full px-4 text-[14px] font-semibold text-white"
                  >
                    <ArrowUpDown className="h-4 w-4" />
                    <span>{reverseOrder ? '倒序浏览' : '正序浏览'}</span>
                  </button>
                </div>

                <div className="grid grid-cols-10 gap-3.5">
                  {visibleEpisodes.map((ep) => {
                    const isCurrent = ep === clampedActiveEp;
                    const isResumeEp = title.ep === ep && Boolean(title.pct);
                    return (
                      <button
                        key={ep}
                        type="button"
                        onClick={() => {
                          setActiveEp(ep);
                          launchPlay(ep);
                        }}
                        className={`font-tech relative flex h-14 items-center justify-center overflow-hidden rounded-[14px] text-[17px] font-semibold transition-all duration-150 ${
                          isCurrent
                            ? 'prism-focus-cta'
                            : 'surface-cinema-glass text-white/88 hover:bg-white/16'
                        }`}
                      >
                        <span>第 {String(ep).padStart(2, '0')} 集</span>
                        {isResumeEp && (
                          <span
                            className="prism-progress absolute right-2 bottom-1.5 left-2 h-[3px]"
                            style={{ width: `${Math.round((title.pct ?? 0.5) * 78)}%` }}
                          />
                        )}
                      </button>
                    );
                  })}
                </div>
              </>
            ) : (
              <div>
                <h2 className="mb-3.5 text-[20px] font-bold text-white">章节与正片定位</h2>
                <div className="grid grid-cols-5 gap-4">
                  {chapters.map((ch) => (
                    <button
                      key={ch.label}
                      type="button"
                      onClick={() => launchPlay(1)}
                      className="surface-cinema-glass flex h-20 flex-col justify-between rounded-[16px] p-4 text-left transition-all hover:bg-white/14"
                    >
                      <span className="text-[16px] font-semibold text-white">{ch.label}</span>
                      <span className="font-tech text-[13.5px] text-[#7ae2ec]">
                        {formatTimecode(ch.sec)}
                      </span>
                    </button>
                  ))}
                </div>
              </div>
            )}
          </section>
        </div>
      </motion.div>
    );
  }

  /* =========================================================================
     3. macOS DESKTOP (1440x900) — DEDICATED FULL-BLEED CINEMA DETAIL PAGE
     ========================================================================= */
  return (
    <motion.div
      key={`detail-desktop-${title.id}`}
      initial={{ opacity: 0, y: 10 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: 10 }}
      transition={{ duration: 0.22, ease: [0.16, 1, 0.3, 1] }}
      role="region"
      aria-label={`${title.t} 影片详情与多线路选集页`}
      className="absolute inset-0 z-50 flex flex-col overflow-hidden bg-[var(--app-bg)] text-[var(--ink-1)]"
    >
      <OpticalBrandBackdrop variant="workspace" />

      {/* Translucent Floating Desktop Detail Header */}
      <header className="absolute top-0 right-0 left-0 z-30 flex h-14 items-center justify-between gap-6 px-8 text-white">
        <div className="flex min-w-0 items-center gap-3">
          <button
            type="button"
            onClick={onClose}
            aria-label="返回上一页"
            className="btn-cinema-frosted flex h-9 shrink-0 items-center gap-1.5 rounded-full px-4 text-[13px] font-semibold text-white"
          >
            <ArrowLeft className="h-4 w-4 shrink-0" />
            <span>{target.fromSearch ? '返回搜索结果' : '返回'}</span>
          </button>

          <div className="hidden min-w-0 items-center gap-2 text-[13px] text-white/75 md:flex">
            <span className="truncate font-semibold text-white">{title.t}</span>
            <span>·</span>
            <span className="truncate">{activeSite?.name}</span>
          </div>
        </div>

        <div className="relative flex shrink-0 items-center gap-2.5">
          {onOpenMultiSite && !target.fromSearch && (
            <button
              type="button"
              onClick={() => {
                onClose();
                onOpenMultiSite(title);
              }}
              className="btn-cinema-frosted flex h-9 items-center gap-1.5 rounded-full px-4 text-[12.5px] font-semibold text-white"
            >
              <Layers className="h-3.5 w-3.5" />
              <span>全站聚合比源</span>
            </button>
          )}

          <button
            type="button"
            onClick={() => setCastOpen((v) => !v)}
            className="btn-cinema-frosted flex h-9 items-center gap-1.5 rounded-full px-4 text-[12.5px] font-semibold text-white"
          >
            <Airplay className="h-3.5 w-3.5" />
            <span>投屏推送</span>
          </button>

          <AnimatePresence>
            {castOpen && (
              <motion.div
                initial={{ opacity: 0, y: 8, scale: 0.96 }}
                animate={{ opacity: 1, y: 0, scale: 1 }}
                exit={{ opacity: 0, y: 6, scale: 0.96 }}
                transition={{ duration: 0.16 }}
                className="surface-sheet absolute top-11 right-0 z-50 w-68 rounded-[16px] p-2.5 text-[var(--ink-1)]"
              >
                <div className="mb-1.5 px-2.5 text-[11.5px] font-semibold text-[var(--ink-3)]">
                  局域网流式推送设备
                </div>
                <div className="space-y-0.5">
                  {INITIAL_DEVICES.map((dev) => (
                    <button
                      key={dev.id}
                      type="button"
                      onClick={() => {
                        onCast(title, dev.name);
                        setCastOpen(false);
                      }}
                      className="flex w-full items-center justify-between gap-2 rounded-[10px] px-2.5 py-2 text-left text-[13px] transition-colors hover:bg-[var(--soft-fill)]"
                    >
                      <span className="flex min-w-0 items-center gap-2">
                        <Wifi className="h-3.5 w-3.5 shrink-0 text-[var(--ink-3)]" />
                        <span className="truncate font-medium">{dev.name}</span>
                      </span>
                      <span className="shrink-0 text-[12px] font-semibold text-[var(--accent)]">
                        推送
                      </span>
                    </button>
                  ))}
                </div>
              </motion.div>
            )}
          </AnimatePresence>
        </div>
      </header>

      {/* Main Scrollable Desktop Detail Viewport */}
      <div className="thin-scrollbar relative z-20 flex-1 overflow-y-auto pb-12">
        {/* Full-Bleed Cinema Hero Banner (Melts seamlessly into Dark or Light canvas) */}
        <section className="relative h-[328px] w-full overflow-hidden bg-[#090a0e]">
          <CrossfadeBackdrop
            src={ART_URL[title.bd]}
            alt={title.t}
            ambientHue={title.ambientHue}
          />
          <div
            aria-hidden="true"
            className="pointer-events-none absolute inset-0 z-10"
            style={{ background: 'var(--veil-hero-desktop)' }}
          />

          <div className="relative z-20 flex h-full items-end gap-7 px-10 pt-16 pb-7">
            <img
              src={ART_URL[title.po]}
              alt={title.t}
              referrerPolicy="no-referrer"
              className="h-[214px] w-[144px] shrink-0 rounded-[14px] object-cover shadow-2xl ring-1 ring-white/24"
            />

            <div className="min-w-0 flex-1 text-white">
              <div className="flex flex-wrap items-center gap-x-2.5 gap-y-1 text-[13.5px] font-medium text-white/86 drop-shadow-[0_1px_6px_rgba(0,0,0,0.6)]">
                <span className="font-editorial-num text-[22px] leading-none text-[#7ae2ec]">
                  {title.score}分
                </span>
                <span className="text-white/40">·</span>
                <span>{title.type}</span>
                <span className="text-white/40">·</span>
                <span>{title.year}</span>
                <span className="text-white/40">·</span>
                <span>{title.region}</span>
                <span className="text-white/40">·</span>
                <span>{title.genre}</span>
                <span className="text-white/40">·</span>
                <span className="font-tech">
                  {activeRoute?.quality ?? `${title.q} ${title.hdr}`}
                </span>
                <span className="text-white/40">·</span>
                <span>{totalEps > 1 ? `全 ${totalEps} 集` : '院线正片'}</span>
              </div>

              <h1 className="font-cinema-title mt-1.5 text-[38px] leading-[1.12] font-bold tracking-[-0.03em] text-white drop-shadow-[0_3px_16px_rgba(0,0,0,0.55)]">
                {title.t}
              </h1>

              <p className="mt-2 max-w-3xl line-clamp-2 text-[14.5px] leading-relaxed text-white/85 drop-shadow-[0_1px_8px_rgba(0,0,0,0.55)]">
                {title.desc}
              </p>

              <div className="mt-4 flex flex-wrap items-center gap-3">
                <button
                  type="button"
                  onClick={() => launchPlay(clampedActiveEp)}
                  className="btn-primary-cinema flex h-11 items-center gap-2 rounded-full px-6 text-[14px] font-bold"
                >
                  <Play className="h-4 w-4 fill-current" />
                  <span>
                    {totalEps > 1 ? `播放第 ${clampedActiveEp} 集` : '立即播放正片'}
                  </span>
                  {activeRoute && (
                    <span className="max-w-[200px] truncate font-normal opacity-75">
                      · {activeRoute.name}
                    </span>
                  )}
                </button>

                <button
                  type="button"
                  onClick={() => onToggleFavorite(title.id)}
                  className={`btn-cinema-frosted flex h-11 items-center gap-1.5 rounded-full px-5 text-[13.5px] font-semibold ${
                    favorite ? 'text-[#7ae2ec]' : 'text-white'
                  }`}
                >
                  <Bookmark className={`h-4 w-4 ${favorite ? 'fill-current' : ''}`} />
                  <span>{favorite ? '已在片单' : '加入片单'}</span>
                </button>

                {title.skip && (
                  <span className="font-tech ml-2 text-[12px] text-white/65 drop-shadow-[0_1px_6px_rgba(0,0,0,0.6)]">
                    {title.skip}
                  </span>
                )}
              </div>
            </div>
          </div>
        </section>

        {/* Full-Width Station Switcher + 12-Col Spacious Route & Episode Workspace */}
        <div className="px-10 pt-5">
          {/* Station Switcher Strip */}
          <div className="flex items-center justify-between gap-4 border-b border-[var(--hairline)] pb-4">
            <div className="flex min-w-0 items-center gap-2.5 overflow-x-auto">
              <span className="flex shrink-0 items-center gap-1.5 text-[13px] font-bold text-[var(--ink-2)]">
                <Server className="h-3.5 w-3.5 text-[var(--accent)]" />
                <span>切换站源</span>
              </span>
              <div className="flex items-center gap-2">
                {sites.map((s) => {
                  const active = s.id === activeSite?.id;
                  return (
                    <button
                      key={s.id}
                      type="button"
                      onClick={() => setSelectedSiteId(s.id)}
                      className={`relative flex h-8.5 shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full border px-3.5 text-[12.5px] font-semibold ${
                        active
                          ? 'border-transparent bg-[var(--thumb-bg)] text-[var(--thumb-ink)] shadow-sm'
                          : 'border-[var(--hairline-strong)] bg-[var(--surface-elevated)] text-[var(--ink-2)] hover:border-[var(--ink-3)] hover:text-[var(--ink-1)]'
                      }`}
                    >
                      <span
                        className={`h-1.5 w-1.5 shrink-0 rounded-full ${
                          s.st === 'ok' ? 'bg-[var(--ok)]' : 'bg-[var(--warn)]'
                        }`}
                      />
                      <span>{s.name}</span>
                      <span className="font-tech text-[11px] opacity-65">
                        {s.ms}ms
                      </span>
                    </button>
                  );
                })}
              </div>
            </div>

            {activeRoute && (
              <span className="font-tech shrink-0 whitespace-nowrap text-[12px] text-[var(--ink-3)]">
                {activeRoute.codec} · {activeRoute.bitrate} · {activeRoute.latencyMs} ms
              </span>
            )}
          </div>

          {panNotice && <div className="mt-4">{renderPanNoticeBanner(false)}</div>}

          {/* Spacious 12-Col Two-Column Workspace */}
          <div className="mt-6 grid grid-cols-12 items-start gap-8">
            {/* LEFT 4 COLS: Dedicated Multi-Route Selector (Scales cleanly to 10-20+ routes) */}
            <section className="col-span-4 flex flex-col">
              <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
                <h2 className="flex items-center gap-2 text-[15px] font-bold">
                  <Gauge className="h-4 w-4 text-[var(--accent)]" />
                  <span>播放线路</span>
                  <span className="font-tech text-[12px] font-normal text-[var(--ink-3)]">
                    · {filteredRoutes.length} 条
                  </span>
                </h2>

                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    onClick={handleProbeRoutes}
                    disabled={probingRoutes}
                    className="btn-ui-subtle flex h-7 items-center gap-1 rounded-full px-2.5 text-[11px] font-semibold"
                  >
                    <RefreshCw className={`h-3 w-3 ${probingRoutes ? 'animate-spin' : ''}`} />
                    <span>{probingRoutes ? '测速中' : '测速'}</span>
                  </button>
                  <div className="flex items-center gap-0.5 rounded-full bg-[var(--surface-well)] p-0.5 ring-1 ring-[var(--hairline)]">
                    {(
                      [
                        { id: 'all', label: '全部' },
                        { id: '4k', label: '4K' },
                        { id: 'fast', label: '低延迟' },
                      ] as const
                    ).map((opt) => (
                      <button
                        key={opt.id}
                        type="button"
                        onClick={() => setRouteFilter(opt.id)}
                        className={`rounded-full px-2 py-0.5 text-[11px] font-semibold transition-colors ${
                          routeFilter === opt.id
                            ? 'metal-thumb'
                            : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
                        }`}
                      >
                        {opt.label}
                      </button>
                    ))}
                  </div>
                </div>
              </div>

              <div className="thin-scrollbar max-h-[430px] space-y-2 overflow-y-auto pr-1">
                {filteredRoutes.map((route) => {
                  const active = route.id === activeRoute?.id;
                  return (
                    <div
                      key={route.id}
                      className={`group flex items-center justify-between gap-3 rounded-[14px] px-3.5 py-3 transition-all duration-150 ${
                        active
                          ? 'border border-[var(--accent)] bg-[var(--accent-soft)]'
                          : 'surface-glass hover:bg-[var(--soft-fill)]'
                      }`}
                    >
                      <button
                        type="button"
                        onClick={() => setSelectedRouteId(route.id)}
                        className="min-w-0 flex-1 text-left"
                      >
                        <div className="flex items-center gap-2">
                          <span
                            className={`h-2 w-2 shrink-0 rounded-full ${
                              route.status === 'ok' ? 'bg-[var(--ok)]' : 'bg-[var(--warn)]'
                            }`}
                          />
                          <span className="truncate text-[13.5px] font-semibold text-[var(--ink-1)]">
                            {route.name}
                          </span>
                          {route.recommended && (
                            <span className="shrink-0 text-[11px] font-semibold text-[var(--accent)]">
                              推荐
                            </span>
                          )}
                          {renderProbeTag(route)}
                        </div>
                        <div className="font-tech mt-1 truncate pl-4 text-[11.5px] text-[var(--ink-3)]">
                          {route.quality} · {route.bitrate} ·{' '}
                          {route.episodeCount > 1 ? `共${route.episodeCount}集` : '正片'}
                        </div>
                        <div className="mt-0.5 truncate pl-4 text-[11.5px] text-[var(--ink-3)]">
                          {route.note}
                        </div>
                      </button>

                      <div className="flex shrink-0 items-center gap-2.5">
                        <span
                          className={`font-tech text-[12px] font-semibold ${
                            route.status === 'ok' ? 'text-[var(--ok)]' : 'text-[var(--warn)]'
                          }`}
                        >
                          {route.latencyMs} ms
                        </span>
                        <button
                          type="button"
                          onClick={() => launchPlay(clampedActiveEp, route)}
                          aria-label={`使用 ${route.name} 播放`}
                          className={`flex h-8 w-8 items-center justify-center rounded-full transition-colors ${
                            active
                              ? 'btn-primary-ui'
                              : 'btn-ui-subtle text-[var(--ink-2)] group-hover:border-[var(--accent)] group-hover:text-[var(--accent)]'
                          }`}
                        >
                          <Play className="ml-0.5 h-3.5 w-3.5 fill-current" />
                        </button>
                      </div>
                    </div>
                  );
                })}
              </div>
            </section>

            {/* RIGHT 8 COLS: Scalable Multi-Episode Matrix (Handles 50-120+ eps effortlessly) */}
            <section className="col-span-8">
              {totalEps > 1 ? (
                <>
                  <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
                    <div className="flex items-center gap-2.5">
                      <h2 className="text-[15px] font-bold">选集列表</h2>
                      <span className="font-tech text-[12.5px] text-[var(--ink-3)]">
                        共 {totalEps} 集 · 当前定位第 {String(clampedActiveEp).padStart(2, '0')} 集
                      </span>
                    </div>

                    <div className="flex items-center gap-2">
                      {/* Quick Episode Jump Input */}
                      <div className="relative">
                        <Search className="pointer-events-none absolute top-1/2 left-2.5 h-3.5 w-3.5 -translate-y-1/2 text-[var(--ink-3)]" />
                        <input
                          type="text"
                          value={epQuery}
                          onChange={(e) => setEpQuery(e.target.value)}
                          placeholder="输入集数定位…"
                          aria-label="快速定位集数"
                          className="font-tech h-8.5 w-36 rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] pr-7 pl-8 text-[12px] text-[var(--ink-1)] placeholder:text-[var(--ink-3)] focus:border-[var(--accent)] focus:outline-none"
                        />
                        {epQuery && (
                          <button
                            type="button"
                            onClick={() => setEpQuery('')}
                            aria-label="清空集数筛选"
                            className="absolute top-1/2 right-2.5 -translate-y-1/2 text-[var(--ink-3)] hover:text-[var(--ink-1)]"
                          >
                            <X className="h-3.5 w-3.5" />
                          </button>
                        )}
                      </div>

                      {/* Ascending / Descending Sort Toggle */}
                      <button
                        type="button"
                        onClick={() => setReverseOrder((v) => !v)}
                        className="btn-ui-subtle flex h-8.5 items-center gap-1.5 rounded-full px-3 text-[12px] font-semibold"
                      >
                        <ArrowUpDown className="h-3.5 w-3.5" />
                        <span>{reverseOrder ? '倒序' : '正序'}</span>
                      </button>

                      {/* Grid / Detailed List View Mode Switch */}
                      <div className="flex items-center rounded-full bg-[var(--surface-well)] p-0.5 ring-1 ring-[var(--hairline)]">
                        <button
                          type="button"
                          onClick={() => setEpViewMode('grid')}
                          aria-label="网格视图"
                          className={`flex h-7 w-8 items-center justify-center rounded-full transition-colors ${
                            epViewMode === 'grid'
                              ? 'metal-thumb'
                              : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
                          }`}
                        >
                          <Grid2X2 className="h-3.5 w-3.5" />
                        </button>
                        <button
                          type="button"
                          onClick={() => setEpViewMode('list')}
                          aria-label="列表视图"
                          className={`flex h-7 w-8 items-center justify-center rounded-full transition-colors ${
                            epViewMode === 'list'
                              ? 'metal-thumb'
                              : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
                          }`}
                        >
                          <List className="h-3.5 w-3.5" />
                        </button>
                      </div>
                    </div>
                  </div>

                  {/* Episode Range Chunk Bar (01-20, 21-40, 41-52...) */}
                  {ranges.length > 1 && !epQuery.trim() && (
                    <div className="mb-4 flex flex-wrap items-center gap-2">
                      {ranges.map((chunk, idx) => {
                        const active = idx === activeRangeIdx;
                        return (
                          <button
                            key={chunk.id}
                            type="button"
                            onClick={() => setActiveRangeIdx(idx)}
                            className={`font-tech h-8.5 whitespace-nowrap rounded-full border px-4 text-[12.5px] font-semibold ${
                              active
                                ? 'border-transparent bg-[var(--thumb-bg)] text-[var(--thumb-ink)] shadow-sm'
                                : 'border-[var(--hairline-strong)] bg-[var(--surface-elevated)] text-[var(--ink-2)] hover:border-[var(--ink-3)] hover:text-[var(--ink-1)]'
                            }`}
                          >
                            第 {chunk.label} 集
                          </button>
                        );
                      })}
                    </div>
                  )}

                  {visibleEpisodes.length === 0 ? (
                    <div className="surface-glass rounded-[16px] py-14 text-center text-[13.5px] text-[var(--ink-3)]">
                      未找到匹配 “{epQuery}” 的剧集编号
                    </div>
                  ) : epViewMode === 'grid' ? (
                    <div className="grid grid-cols-10 gap-2.5">
                      {visibleEpisodes.map((ep) => {
                        const isCurrent = ep === clampedActiveEp;
                        const isResumeEp = title.ep === ep && Boolean(title.pct);
                        return (
                          <button
                            key={ep}
                            type="button"
                            onClick={() => {
                              setActiveEp(ep);
                              launchPlay(ep);
                            }}
                            className={`font-tech relative flex h-11 items-center justify-center overflow-hidden rounded-[11px] text-[13.5px] font-semibold transition-all duration-150 ${
                              isCurrent
                                ? 'btn-primary-ui shadow-md'
                                : 'btn-ui-subtle text-[var(--ink-1)] hover:border-[var(--accent)]'
                            }`}
                          >
                            <span>{String(ep).padStart(2, '0')}</span>
                            {isResumeEp && (
                              <span
                                className="prism-progress absolute right-1.5 bottom-1 left-1.5 h-[2.5px]"
                                style={{ width: `${Math.round((title.pct ?? 0.5) * 76)}%` }}
                              />
                            )}
                          </button>
                        );
                      })}
                    </div>
                  ) : (
                    <div className="thin-scrollbar max-h-[380px] divide-y divide-[var(--hairline)] overflow-y-auto rounded-[16px] border border-[var(--hairline)] bg-[var(--surface-elevated)]/65">
                      {visibleEpisodes.map((ep) => {
                        const isCurrent = ep === clampedActiveEp;
                        const isResumeEp = title.ep === ep && Boolean(title.pct);
                        return (
                          <button
                            key={ep}
                            type="button"
                            onClick={() => {
                              setActiveEp(ep);
                              launchPlay(ep);
                            }}
                            className={`flex w-full items-center justify-between gap-4 px-4 py-3 text-left transition-colors ${
                              isCurrent ? 'bg-[var(--accent-soft)]' : 'hover:bg-[var(--soft-fill)]'
                            }`}
                          >
                            <div className="flex min-w-0 items-center gap-3">
                              <span
                                className={`font-tech flex h-8 w-10 shrink-0 items-center justify-center rounded-[8px] text-[12.5px] font-bold ${
                                  isCurrent ? 'btn-primary-ui' : 'bg-[var(--soft-fill)] text-[var(--ink-2)]'
                                }`}
                              >
                                {String(ep).padStart(2, '0')}
                              </span>
                              <div className="min-w-0">
                                <div className="truncate text-[13.5px] font-semibold">
                                  {title.t} · 第 {ep} 集
                                </div>
                                <div className="font-tech mt-0.5 text-[11.5px] text-[var(--ink-3)]">
                                  {activeRoute?.quality ?? `${title.q} ${title.hdr}`} · 时长{' '}
                                  {formatTimecode(title.durationSec)}
                                  {isResumeEp && title.left ? ` · ${title.left}` : ''}
                                </div>
                              </div>
                            </div>
                            <span className="shrink-0 text-[12px] font-semibold text-[var(--accent)]">
                              {isCurrent ? '当前进度 · 播放' : '播放'}
                            </span>
                          </button>
                        );
                      })}
                    </div>
                  )}
                </>
              ) : (
                <div>
                  <h2 className="mb-3 flex items-center gap-2 text-[15px] font-bold">
                    <Film className="h-4 w-4 text-[var(--accent)]" />
                    <span>正片章节与画质规格</span>
                  </h2>
                  <div className="grid grid-cols-3 gap-3">
                    {chapters.map((ch) => (
                      <button
                        key={ch.label}
                        type="button"
                        onClick={() => launchPlay(1)}
                        className="surface-glass flex flex-col justify-between rounded-[14px] p-4 text-left transition-colors hover:bg-[var(--soft-fill)]"
                      >
                        <span className="text-[14px] font-semibold">{ch.label}</span>
                        <div className="font-tech mt-2 flex items-center justify-between text-[12px] text-[var(--ink-3)]">
                          <span>{formatTimecode(ch.sec)}</span>
                          <span className="font-semibold text-[var(--accent)]">直达播放</span>
                        </div>
                      </button>
                    ))}
                  </div>
                </div>
              )}
            </section>
          </div>
        </div>
      </div>
    </motion.div>
  );
}
