import { useEffect, useMemo, useState } from 'react';
import { motion } from 'motion/react';
import {
  Activity, AlertTriangle, ArrowDownUp, ArrowLeft, Cast, Check,
  Heart, Laptop, Play, QrCode, RefreshCw, Search, Smartphone, Speaker, Tv, X,
} from 'lucide-react';
import type { IrisStore } from '../../state/useIrisStore';
import type { DlnaDevice, LineHealthStatus, PanAuthStatus, PlayLine } from '../../types/iris';

export interface TitleDetailViewProps {
  store: IrisStore;
  mode: 'tv' | 'desktop' | 'tablet' | 'phone';
}

const HEALTH_META: Record<LineHealthStatus, { label: string; color: string; bg: string }> = {
  ok: { label: '极速', color: 'var(--ok)', bg: 'var(--ok-soft)' },
  slow: { label: '较慢', color: 'var(--warn)', bg: 'var(--warn-soft)' },
  failed: { label: '不可用', color: 'var(--err)', bg: 'var(--err-soft)' },
};

const PAN_STATUS_LABEL: Record<PanAuthStatus, string> = {
  valid: '授权有效', pending: '待确认', expired: '已失效', unlinked: '未登录', checking: '校验中',
};

const EP_PAGE_SIZE = 12;

function renderDeviceIcon(kind: DlnaDevice['kind']) {
  if (kind === 'tv') return <Tv className="w-4 h-4 shrink-0" />;
  if (kind === 'speaker') return <Speaker className="w-4 h-4 shrink-0" />;
  if (kind === 'phone') return <Smartphone className="w-4 h-4 shrink-0" />;
  return <Laptop className="w-4 h-4 shrink-0" />;
}

export function TitleDetailView({ store, mode }: TitleDetailViewProps) {
  const title = useMemo(
    () => store.catalog.find((t) => t.id === store.detailTitleId) ?? null,
    [store.catalog, store.detailTitleId],
  );
  const [descending, setDescending] = useState(false);
  const [epRangeIndex, setEpRangeIndex] = useState(0);
  const [dlnaOpen, setDlnaOpen] = useState(false);
  const [probing, setProbing] = useState(false);

  useEffect(() => {
    setEpRangeIndex(0);
    setDescending(false);
    setDlnaOpen(false);
  }, [title?.id]);

  if (!title) return null;

  const isTv = mode === 'tv';
  const isPhone = mode === 'phone';
  const tvCls = isTv ? 'lg-tv-focusable' : '';
  const isFavorite = store.favorites.includes(title.id);
  const activeLine: PlayLine | null = title.lines.find((l) => l.id === store.detailLineId) ?? title.lines[0] ?? null;

  const historyEntry = store.history.find((h) => h.titleId === title.id);
  const resumeEpIndex = historyEntry?.episodeIndex ?? title.currentEpisode ?? null;
  const targetEpIndex = resumeEpIndex ?? activeLine?.episodes[0]?.index ?? 1;

  const requiredPanId = activeLine?.requiresPan ?? (store.engineeringState === 'pan-expired' ? title.isPanSource ?? 'quark' : undefined);
  const panAccount = requiredPanId ? store.panAccounts.find((p) => p.id === requiredPanId) ?? null : null;
  const panBlocked = Boolean((panAccount && panAccount.status !== 'valid') || store.engineeringState === 'pan-expired');

  const metadataLine = [
    title.year ? String(title.year) : '',
    title.region,
    title.category,
    title.quality,
    title.rating ? `${title.rating} 分` : '',
    title.updateNote,
  ].filter(Boolean).join(' · ');

  const rawEpisodes = activeLine?.episodes ?? [];
  const orderedEpisodes = descending ? [...rawEpisodes].reverse() : rawEpisodes;
  const totalPages = Math.max(1, Math.ceil(orderedEpisodes.length / EP_PAGE_SIZE));
  const safePage = Math.min(epRangeIndex, totalPages - 1);
  const visibleEpisodes = orderedEpisodes.length > EP_PAGE_SIZE
    ? orderedEpisodes.slice(safePage * EP_PAGE_SIZE, (safePage + 1) * EP_PAGE_SIZE)
    : orderedEpisodes;

  const handleQuickSearch = (keyword: string) => {
    store.runMultiSiteSearch(keyword);
    store.closeDetail();
    store.setActiveTab('search');
  };

  const handleProbe = () => {
    setProbing(true);
    store.probeTitleLines(title.id);
    window.setTimeout(() => setProbing(false), 520);
  };

  const handlePanQrResume = () => {
    store.startPanQrLogin(panAccount?.id ?? requiredPanId ?? 'quark', {
      kind: 'play', titleId: title.id, lineId: activeLine?.id, episodeIndex: targetEpIndex,
    });
  };

  return (
    <div className="dark-forced fb-canvas relative w-full h-full overflow-y-auto iris-scroll" style={{ color: 'var(--fg-1)' }}>
      <img className="fb-img-blur" src={title.backdrop || title.poster} alt="" aria-hidden="true" />
      <img className="fb-img-sharp" src={title.backdrop || title.wide || title.poster} alt="" aria-hidden="true" />
      <div className="fb-wash" aria-hidden="true" />

      <div className={`relative z-10 max-w-6xl mx-auto ${isTv ? 'px-12' : isPhone ? 'px-5' : 'px-8'} pt-6 pb-16`}>
        {/* Top Floating Glass Toolbar */}
        <div className="flex items-center justify-between gap-4 mb-8">
          <button
            type="button"
            onClick={store.closeDetail}
            aria-label="返回"
            className={`lg-capsule lg-press-sm ${tvCls} inline-flex items-center gap-2 px-4 py-2.5 cursor-pointer`}
            style={{ color: 'var(--fg-1)', fontSize: 'var(--text-sm)' }}
          >
            <ArrowLeft className="w-4 h-4" />
            <span>返回</span>
          </button>

          <div className="relative flex items-center gap-2.5">
            <button type="button" onClick={() => handleQuickSearch(title.title)} aria-label="同名多站搜索" title="同名多站搜索" className={`lg-capsule lg-press-sm ${tvCls} w-10 h-10 inline-flex items-center justify-center cursor-pointer`}>
              <Search className="w-4 h-4" />
            </button>
            <button
              type="button"
              onClick={() => setDlnaOpen((v) => !v)}
              aria-label="DLNA 投屏"
              title="DLNA 投屏"
              className={`lg-capsule lg-press-sm ${tvCls} w-10 h-10 inline-flex items-center justify-center cursor-pointer`}
              style={{ color: dlnaOpen ? 'var(--accent)' : 'var(--fg-1)', borderColor: dlnaOpen ? 'var(--accent)' : undefined }}
            >
              <Cast className="w-4 h-4" />
            </button>
            <button
              type="button"
              onClick={() => store.toggleFavorite(title.id)}
              aria-label={isFavorite ? '取消收藏' : '加入收藏'}
              title={isFavorite ? '取消收藏' : '加入收藏'}
              className={`lg-capsule lg-press-sm ${tvCls} w-10 h-10 inline-flex items-center justify-center cursor-pointer`}
              style={{ color: isFavorite ? 'var(--accent)' : 'var(--fg-1)' }}
            >
              <Heart className="w-4 h-4" fill={isFavorite ? 'currentColor' : 'none'} />
            </button>

            {dlnaOpen && (
              <motion.div
                initial={{ opacity: 0, y: -8, scale: 0.96 }}
                animate={{ opacity: 1, y: 0, scale: 1 }}
                transition={{ duration: 0.22, ease: [0.22, 1, 0.36, 1] }}
                className="lg-popover absolute right-0 top-12 w-80 p-4 z-30"
                style={{ borderRadius: 'var(--radius-win)' }}
              >
                <div className="flex items-center justify-between mb-3">
                  <span className="font-medium" style={{ fontSize: 'var(--text-body)' }}>局域网 DLNA 投屏</span>
                  <button type="button" onClick={() => setDlnaOpen(false)} className="lg-press-sm p-1 rounded-full cursor-pointer" style={{ color: 'var(--fg-2)' }} aria-label="关闭投屏面板">
                    <X className="w-4 h-4" />
                  </button>
                </div>
                <div className="space-y-2">
                  {store.dlnaDevices.map((dev) => {
                    const isCasting = dev.status === 'casting';
                    const isOffline = dev.status === 'offline';
                    return (
                      <button
                        key={dev.id}
                        type="button"
                        onClick={() => store.castToDevice(dev.id)}
                        className={`lg-surface lg-press ${tvCls} w-full flex items-center justify-between gap-3 px-3 py-2.5 text-left cursor-pointer`}
                        style={{ borderRadius: 'var(--radius-control)', opacity: isOffline ? 0.52 : 1, borderColor: isCasting ? 'var(--accent)' : undefined }}
                      >
                        <div className="flex items-center gap-2.5 min-w-0">
                          {renderDeviceIcon(dev.kind)}
                          <div className="min-w-0">
                            <div className="truncate font-medium" style={{ fontSize: 'var(--text-sm)' }}>{dev.name}</div>
                            <div className="tabular-nums truncate" style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>{dev.ip}</div>
                          </div>
                        </div>
                        <span className="shrink-0 font-medium" style={{ fontSize: 'var(--text-sm)', color: isCasting ? 'var(--ok)' : isOffline ? 'var(--fg-3)' : 'var(--fg-2)' }}>
                          {isCasting ? '投屏中' : isOffline ? '离线' : '可连接'}
                        </span>
                      </button>
                    );
                  })}
                </div>
              </motion.div>
            )}
          </div>
        </div>

        {/* Hero Section: Clean Poster + Pure Typographic Core */}
        <motion.section
          initial={{ opacity: 0, y: 12 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.34, ease: [0.22, 1, 0.36, 1] }}
          className={`flex ${isPhone ? 'flex-col gap-6' : 'flex-row items-end gap-8'} mb-8`}
        >
          <div
            className={`shrink-0 overflow-hidden ${isPhone ? 'w-36' : isTv ? 'w-52' : 'w-44'}`}
            style={{ aspectRatio: '2 / 3', borderRadius: 'var(--radius-card)', border: '1px solid var(--hairline)', boxShadow: 'var(--glass-shadow)', backgroundColor: 'var(--bg-card)' }}
          >
            <img src={title.poster} alt={title.title} className="w-full h-full object-cover" />
          </div>

          <div className="flex-1 min-w-0 space-y-3.5">
            <div>
              <h1 className="font-semibold tracking-tight leading-tight" style={{ fontSize: isTv ? '2.5rem' : isPhone ? '1.625rem' : '2.125rem' }}>
                {title.title}
              </h1>
              {title.originalTitle && (
                <p className="mt-1" style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>{title.originalTitle}</p>
              )}
            </div>

            {metadataLine && (
              <p className="tabular-nums leading-relaxed" style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-2)' }}>{metadataLine}</p>
            )}

            {title.synopsis && (
              <p className="max-w-3xl leading-relaxed" style={{ fontSize: 'var(--text-body)', color: 'var(--fg-2)' }}>{title.synopsis}</p>
            )}

            {(title.director || (title.cast && title.cast.length > 0)) && (
              <div className="flex flex-wrap items-center gap-x-2 gap-y-1.5" style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>
                {title.director && (
                  <button type="button" onClick={() => handleQuickSearch(title.director!)} className={`lg-press-sm ${tvCls} hover:underline cursor-pointer`} style={{ color: 'var(--fg-2)' }}>
                    导演 {title.director}
                  </button>
                )}
                {title.director && title.cast && title.cast.length > 0 && <span>·</span>}
                {title.cast?.map((actor, idx) => (
                  <span key={actor} className="inline-flex items-center gap-2">
                    <button type="button" onClick={() => handleQuickSearch(actor)} className={`lg-press-sm ${tvCls} hover:underline cursor-pointer`} style={{ color: 'var(--fg-2)' }}>
                      {actor}
                    </button>
                    {idx < (title.cast?.length ?? 0) - 1 && <span>/</span>}
                  </span>
                ))}
              </div>
            )}

            <div className="flex flex-wrap items-center gap-3 pt-2">
              <button type="button" disabled={!activeLine} onClick={() => activeLine && store.startVodPlayback(title.id, activeLine.id, targetEpIndex)} className={`lg-press ${tvCls} inline-flex items-center gap-2.5 px-6 py-3 font-medium cursor-pointer disabled:opacity-45 disabled:cursor-not-allowed`} style={{ backgroundColor: 'var(--accent)', color: '#ffffff', borderRadius: 'var(--radius-pill)', fontSize: 'var(--text-body)', boxShadow: '0 10px 28px rgba(0, 0, 0, 0.36)' }}>
                <Play className="w-4 h-4" fill="currentColor" />
                <span className="tabular-nums">{resumeEpIndex && rawEpisodes.length > 1 ? `继续播放 第 ${targetEpIndex} 集` : '立即播放'}</span>
              </button>
              <button type="button" onClick={() => store.toggleFavorite(title.id)} className={`lg-capsule lg-press-sm ${tvCls} inline-flex items-center gap-2 px-4 py-2.5 cursor-pointer`} style={{ fontSize: 'var(--text-sm)', color: isFavorite ? 'var(--accent)' : 'var(--fg-1)' }}>
                <Heart className="w-4 h-4" fill={isFavorite ? 'currentColor' : 'none'} />
                <span>{isFavorite ? '已收藏' : '收藏'}</span>
              </button>
              <button type="button" onClick={() => setDlnaOpen((v) => !v)} className={`lg-capsule lg-press-sm ${tvCls} inline-flex items-center gap-2 px-4 py-2.5 cursor-pointer`} style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-1)' }}>
                <Cast className="w-4 h-4" />
                <span>投屏</span>
              </button>
              <button type="button" onClick={handleProbe} className={`lg-capsule lg-press-sm ${tvCls} inline-flex items-center gap-2 px-4 py-2.5 cursor-pointer`} style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-1)' }}>
                <RefreshCw className={`w-4 h-4 ${probing ? 'animate-spin' : ''}`} />
                <span>重测线路</span>
              </button>
            </div>
          </div>
        </motion.section>

        {/* Pan Authorization Interruption Banner */}
        {panBlocked && (
          <div className="lg-surface mb-6 px-5 py-4 flex flex-wrap items-center justify-between gap-4" style={{ borderRadius: 'var(--radius-card)', borderColor: 'var(--warn)', background: 'var(--warn-soft)' }}>
            <div className="flex items-center gap-3 min-w-0">
              <AlertTriangle className="w-5 h-5 shrink-0" style={{ color: 'var(--warn)' }} />
              <div className="min-w-0">
                <div className="font-medium" style={{ fontSize: 'var(--text-body)' }}>
                  {panAccount ? `${panAccount.name}会话${PAN_STATUS_LABEL[panAccount.status]}` : '网盘授权会话已失效'}
                </div>
                <div style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-2)' }}>当前所选网盘线路需要重新确认登录凭证，扫码授权完成后将自动续播</div>
              </div>
            </div>
            <button type="button" onClick={handlePanQrResume} className={`lg-press ${tvCls} inline-flex items-center gap-2 px-4 py-2 font-medium cursor-pointer shrink-0`} style={{ borderRadius: 'var(--radius-pill)', backgroundColor: 'var(--warn)', color: '#111111', fontSize: 'var(--text-sm)' }}>
              <QrCode className="w-4 h-4" />
              <span>立即扫码授权</span>
            </button>
          </div>
        )}

        {/* Cross-Site Match Switcher */}
        {title.crossSiteMatches.length > 0 && (
          <section className="mb-7">
            <div className="flex items-center justify-between mb-3">
              <h2 className="font-semibold" style={{ fontSize: 'var(--text-heading)' }}>同名跨站数据源</h2>
              <span style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>当前站点：{title.siteName}</span>
            </div>
            <div className="flex items-center gap-2.5 overflow-x-auto iris-scroll pb-1">
              {title.crossSiteMatches.map((match) => {
                const isCurrent = match.siteId === title.siteId;
                return (
                  <button
                    key={`${match.siteId}-${match.titleId}`}
                    type="button"
                    onClick={() => store.switchDetailSite(title.id, match.siteId)}
                    className={`lg-press-sm ${tvCls} ${isCurrent ? 'lg-crystalline' : 'lg-surface'} shrink-0 inline-flex items-center gap-2.5 px-4 py-2.5 cursor-pointer`}
                    style={{ borderRadius: 'var(--radius-pill)', borderColor: isCurrent ? 'var(--accent)' : undefined, fontSize: 'var(--text-sm)' }}
                  >
                    {isCurrent && <Check className="w-3.5 h-3.5" style={{ color: 'var(--accent)' }} />}
                    <span className="font-medium">{match.siteName}</span>
                    <span style={{ color: 'var(--fg-2)' }}>{match.quality}</span>
                    <span className="tabular-nums" style={{ color: 'var(--fg-3)' }}>{match.latencyMs} ms</span>
                  </button>
                );
              })}
            </div>
          </section>
        )}

        {/* Multi-Line Health Probe & Selector */}
        <section className="mb-7">
          <div className="flex items-center justify-between gap-3 mb-3">
            <div className="flex items-center gap-2">
              <Activity className="w-4 h-4" style={{ color: 'var(--fg-2)' }} />
              <h2 className="font-semibold" style={{ fontSize: 'var(--text-heading)' }}>播放线路</h2>
            </div>
            <button
              type="button"
              onClick={handleProbe}
              className={`lg-surface lg-press-sm ${tvCls} inline-flex items-center gap-1.5 px-3 py-1.5 cursor-pointer`}
              style={{ borderRadius: 'var(--radius-pill)', fontSize: 'var(--text-sm)', color: 'var(--fg-2)' }}
            >
              <RefreshCw className={`w-3.5 h-3.5 ${probing ? 'animate-spin' : ''}`} />
              <span>重测线路</span>
            </button>
          </div>

          {title.lines.length > 0 ? (
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
              {title.lines.map((line) => {
                const selected = activeLine?.id === line.id;
                const hm = HEALTH_META[line.health];
                return (
                  <button
                    key={line.id}
                    type="button"
                    onClick={() => store.setDetailLineId(line.id)}
                    className={`lg-press-sm ${tvCls} ${selected ? 'lg-crystalline' : 'lg-surface'} text-left px-4 py-3 cursor-pointer`}
                    style={{ borderRadius: 'var(--radius-card)', borderColor: selected ? 'var(--accent)' : undefined }}
                  >
                    <div className="flex items-center justify-between gap-2 mb-1.5">
                      <span className="font-medium truncate" style={{ fontSize: 'var(--text-body)' }}>{line.name}</span>
                      <span className="shrink-0 px-2 py-0.5 font-medium" style={{ borderRadius: 'var(--radius-pill)', fontSize: 'var(--text-sm)', color: hm.color, backgroundColor: hm.bg }}>
                        {hm.label}
                      </span>
                    </div>
                    <div className="flex items-center justify-between gap-2 tabular-nums" style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>
                      <span className="truncate">{line.sourceTag} · {line.quality}</span>
                      <span>{line.latencyMs > 0 ? `${line.latencyMs} ms` : '超时'}</span>
                    </div>
                  </button>
                );
              })}
            </div>
          ) : (
            <div className="lg-surface px-5 py-6 flex flex-wrap items-center justify-between gap-4" style={{ borderRadius: 'var(--radius-card)' }}>
              <div>
                <div className="font-medium" style={{ fontSize: 'var(--text-body)' }}>当前站点暂未返回可用播放线路</div>
                <div style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>可切换上方同名跨站数据源，或发起全站聚合检索</div>
              </div>
              <button
                type="button"
                onClick={() => handleQuickSearch(title.title)}
                className={`lg-capsule lg-press-sm ${tvCls} px-4 py-2 cursor-pointer`}
                style={{ fontSize: 'var(--text-sm)' }}
              >
                多站换源搜索
              </button>
            </div>
          )}
        </section>

        {/* Episode Matrix */}
        {activeLine && rawEpisodes.length > 0 && (
          <section>
            <div className="flex flex-wrap items-center justify-between gap-3 mb-3.5">
              <div className="flex items-center gap-3">
                <h2 className="font-semibold" style={{ fontSize: 'var(--text-heading)' }}>选集列表</h2>
                <span className="tabular-nums" style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>共 {rawEpisodes.length} 集</span>
              </div>

              <div className="flex flex-wrap items-center gap-2">
                {totalPages > 1 && Array.from({ length: totalPages }, (_, idx) => {
                  const start = idx * EP_PAGE_SIZE + 1;
                  const end = Math.min((idx + 1) * EP_PAGE_SIZE, rawEpisodes.length);
                  const active = safePage === idx;
                  return (
                    <button
                      key={idx}
                      type="button"
                      onClick={() => setEpRangeIndex(idx)}
                      className={`lg-press-sm ${tvCls} ${active ? 'lg-crystalline' : 'lg-surface'} tabular-nums px-3 py-1.5 cursor-pointer`}
                      style={{ borderRadius: 'var(--radius-pill)', fontSize: 'var(--text-sm)', borderColor: active ? 'var(--accent)' : undefined }}
                    >
                      {start}-{end}
                    </button>
                  );
                })}

                <button
                  type="button"
                  onClick={() => setDescending((v) => !v)}
                  className={`lg-surface lg-press-sm ${tvCls} inline-flex items-center gap-1.5 px-3 py-1.5 cursor-pointer`}
                  style={{ borderRadius: 'var(--radius-pill)', fontSize: 'var(--text-sm)', color: 'var(--fg-2)' }}
                >
                  <ArrowDownUp className="w-3.5 h-3.5" />
                  <span>{descending ? '倒序' : '正序'}</span>
                </button>
              </div>
            </div>

            <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-6 gap-2.5">
              {visibleEpisodes.map((ep) => {
                const isCurrent = resumeEpIndex === ep.index;
                return (
                  <button
                    key={ep.index}
                    type="button"
                    onClick={() => store.startVodPlayback(title.id, activeLine.id, ep.index)}
                    className={`lg-press-sm ${tvCls} ${isCurrent ? 'lg-crystalline' : 'lg-surface'} px-3.5 py-2.5 text-left cursor-pointer`}
                    style={{ borderRadius: 'var(--radius-control)', borderColor: isCurrent ? 'var(--accent)' : undefined }}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-medium tabular-nums truncate" style={{ fontSize: 'var(--text-sm)', color: isCurrent ? 'var(--accent)' : 'var(--fg-1)' }}>
                        {ep.label}
                      </span>
                      {isCurrent && <Play className="w-3 h-3 shrink-0" style={{ color: 'var(--accent)' }} fill="currentColor" />}
                    </div>
                    {ep.title && (
                      <div className="truncate mt-0.5" style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>{ep.title}</div>
                    )}
                  </button>
                );
              })}
            </div>
          </section>
        )}
      </div>
    </div>
  );
}

export default TitleDetailView;
