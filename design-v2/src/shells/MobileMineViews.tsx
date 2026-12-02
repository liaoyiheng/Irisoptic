import { useCallback, useMemo, useRef, useState, type MouseEvent, type PointerEvent } from 'react';
import { Info, Play, Shield, Trash2 } from 'lucide-react';
import {
  AppleSwitch, EmptyErrorState, PosterCard, SegmentedControl, SkeletonMediaGrid, WideContinueCard,
} from '../components/glass/GlassPrimitives';
import { SettingsHub } from '../components/settings/SettingsHub';
import { ConnectView } from '../components/shared/ConnectView';
import { MountsLocalView } from '../components/shared/MountsLocalView';
import type { IrisStore } from '../state/useIrisStore';
import type { CatalogSort, RecommendSource, TitleItem } from '../types/iris';

export type MineSegment = 'fav' | 'history' | 'mounts' | 'connect' | 'settings';
export type TabletRecordSegment = 'fav' | 'history' | 'mounts';

const RECOMMEND_OPTIONS: Array<{ value: RecommendSource; label: string }> = [
  { value: 'douban', label: '豆瓣默认' },
  { value: 'site', label: '当前站点' },
  { value: 'off', label: '关闭' },
];

const CATEGORIES: Array<'全部' | TitleItem['category']> = ['全部', '剧集', '电影', '纪录片', '动漫', '音乐'];

const SORT_OPTIONS: Array<{ value: CatalogSort; label: string }> = [
  { value: 'default', label: '综合' },
  { value: 'latest', label: '最新' },
  { value: 'rating', label: '评分' },
  { value: 'title', label: '片名' },
];

const MINE_SEGMENTS: Array<{ value: MineSegment; label: string }> = [
  { value: 'fav', label: '收藏' },
  { value: 'history', label: '历史' },
  { value: 'mounts', label: '挂载与本地' },
  { value: 'connect', label: '互联' },
  { value: 'settings', label: '设置' },
];

const TABLET_RECORD_SEGMENTS: Array<{ value: TabletRecordSegment; label: string }> = [
  { value: 'fav', label: '我的收藏' },
  { value: 'history', label: '观看历史' },
  { value: 'mounts', label: '挂载与本地' },
];

const ENGINEERING_COPY = {
  empty: { kind: 'empty' as const, title: '当前源暂无可展示影片', desc: '可尝试切换顶部推荐源或启用多仓里的其他影视站点。', action: '恢复默认视图' },
  error: { kind: 'error' as const, title: '数据源连接异常', desc: '当前站点接口返回超时，请切换备用站点或检查网络状态。', action: '重试加载' },
  'pan-expired': { kind: 'pan-expired' as const, title: '网盘授权已失效', desc: '原盘 4K 索引需要重新扫码授权后方可续播与刷新片库。', action: '立即扫码授权' },
};

function getGridCols(isPhone: boolean, isPhoneLand: boolean, isTabletPort: boolean): string {
  if (isPhone) return isPhoneLand ? 'grid-cols-4 gap-3.5' : 'grid-cols-2 gap-3.5';
  return isTabletPort ? 'grid-cols-4 gap-4' : 'grid-cols-5 gap-4';
}

function getPadX(isPhone: boolean, isPhoneLand: boolean): string {
  if (isPhoneLand) return 'pl-[56px] pr-5';
  return isPhone ? 'px-4' : 'px-7';
}

function useLongPressMenu(store: IrisStore) {
  const timerRef = useRef<number | null>(null);
  const startRef = useRef<{ x: number; y: number } | null>(null);
  const longPressedRef = useRef(false);

  const clearTimer = useCallback(() => {
    if (timerRef.current !== null) {
      window.clearTimeout(timerRef.current);
      timerRef.current = null;
    }
  }, []);

  const getHandlers = useCallback((title: TitleItem) => ({
    onPointerDown: (e: PointerEvent<HTMLDivElement>) => {
      if (e.pointerType === 'mouse' && e.button === 2) return;
      clearTimer();
      longPressedRef.current = false;
      const { clientX: x, clientY: y } = e;
      startRef.current = { x, y };
      timerRef.current = window.setTimeout(() => {
        longPressedRef.current = true;
        store.setContextMenu({ x, y, title });
      }, 400);
    },
    onPointerMove: (e: PointerEvent<HTMLDivElement>) => {
      if (!startRef.current) return;
      if (Math.abs(e.clientX - startRef.current.x) > 10 || Math.abs(e.clientY - startRef.current.y) > 10) clearTimer();
    },
    onPointerUp: clearTimer,
    onPointerCancel: clearTimer,
    onPointerLeave: clearTimer,
    onContextMenu: (e: MouseEvent<HTMLDivElement>) => {
      e.preventDefault();
      clearTimer();
      store.setContextMenu({ x: e.clientX, y: e.clientY, title });
    },
  }), [clearTimer, store]);

  const consumeLongPress = useCallback(() => {
    if (!longPressedRef.current) return false;
    longPressedRef.current = false;
    return true;
  }, []);

  return { getHandlers, consumeLongPress };
}

function EngineeringFeedback({ store }: { store: IrisStore }) {
  const cfg = store.engineeringState === 'empty' || store.engineeringState === 'error' || store.engineeringState === 'pan-expired'
    ? ENGINEERING_COPY[store.engineeringState]
    : null;
  if (!cfg) return null;
  return (
    <EmptyErrorState
      kind={cfg.kind}
      title={cfg.title}
      description={cfg.desc}
      actionLabel={cfg.action}
      onAction={() => {
        const isPan = store.engineeringState === 'pan-expired';
        store.setEngineeringState('normal');
        if (isPan) store.startPanQrLogin('quark');
      }}
    />
  );
}

export function MobileHomeView({
  store, isPhone, isPhoneLand, isTabletPort,
}: {
  store: IrisStore; isPhone: boolean; isPhoneLand: boolean; isTabletPort: boolean;
}) {
  const { getHandlers, consumeLongPress } = useLongPressMenu(store);
  const activeSite = store.sites.find((s) => s.active) ?? store.sites[0];

  const continueList = useMemo(() => store.history
    .map((entry) => {
      const title = store.catalog.find((t) => t.id === entry.titleId);
      if (!title) return null;
      const pct = entry.durationSec > 0 ? Math.round((entry.positionSec / entry.durationSec) * 100) : 45;
      return { entry, title, pct };
    })
    .filter((x): x is NonNullable<typeof x> => x !== null), [store.history, store.catalog]);

  const heroTitle = continueList[0]?.title ?? store.catalog[0];
  const heroHistory = heroTitle ? store.history.find((h) => h.titleId === heroTitle.id) : undefined;

  const feedTitles = useMemo(() => {
    if (store.recommendSource === 'off') return [];
    if (store.recommendSource === 'site' && activeSite) {
      const matched = store.catalog.filter(
        (t) => t.siteId === activeSite.id || t.crossSiteMatches.some((m) => m.siteId === activeSite.id),
      );
      return matched.length > 0 ? matched : store.catalog;
    }
    return store.catalog;
  }, [store.catalog, store.recommendSource, activeSite]);

  const padX = getPadX(isPhone, isPhoneLand);
  const gridCols = getGridCols(isPhone, isPhoneLand, isTabletPort);

  return (
    <div className={isPhone ? 'pb-32' : 'pb-24'}>
      {heroTitle && (
        <section className={`relative w-full overflow-hidden dark-forced flex flex-col justify-end ${isPhoneLand ? 'min-h-[246px]' : isPhone ? 'min-h-[388px]' : 'min-h-[360px]'}`}>
          <img src={heroTitle.backdrop} alt={heroTitle.title} className="absolute inset-0 w-full h-full object-cover object-[center_22%]" />
          <div className="absolute inset-0 pointer-events-none" style={{ background: 'linear-gradient(180deg, rgba(0,0,0,0.28) 0%, rgba(0,0,0,0.44) 48%, var(--bg) 98%)' }} />
          <div className={`relative z-10 ${padX} ${isPhoneLand ? 'pt-6 pb-5' : 'pt-14 pb-6'} max-w-3xl space-y-2.5`}>
            <h1 className={`font-bold tracking-tight text-white leading-tight ${isPhoneLand ? 'text-[26px]' : isPhone ? 'text-[28px]' : 'text-[34px]'}`}>{heroTitle.title}</h1>
            <div className="text-[var(--text-sm)] text-white/80 tabular-nums">
              {[String(heroTitle.year), heroTitle.region, heroTitle.category, heroTitle.quality, heroTitle.rating ? `${heroTitle.rating} 分` : ''].filter(Boolean).join(' · ')}
            </div>
            {heroTitle.synopsis && <p className="text-[var(--text-sm)] text-white/75 line-clamp-2 max-w-xl leading-relaxed">{heroTitle.synopsis}</p>}
            <div className="flex items-center gap-3 pt-1">
              <button
                type="button"
                onClick={() => store.startVodPlayback(heroTitle.id, heroHistory?.lineId, heroHistory?.episodeIndex)}
                className="inline-flex items-center gap-2 rounded-full bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white px-5 py-2.5 text-[var(--text-body)] font-semibold cursor-pointer lg-press transition-[background-color,transform] duration-150"
              >
                <Play className="w-4 h-4 fill-current" />
                <span>{heroHistory ? '继续播放' : '立即播放'}</span>
              </button>
              <button
                type="button"
                onClick={() => store.openDetail(heroTitle.id)}
                className="lg-crystalline inline-flex items-center gap-1.5 rounded-full text-white px-4 py-2.5 text-[var(--text-body)] font-medium cursor-pointer lg-press"
              >
                <Info className="w-4 h-4" />
                <span>详情</span>
              </button>
            </div>
          </div>
        </section>
      )}

      <div className={`${padX} space-y-7 mt-2`}>
        {continueList.length > 0 && store.engineeringState === 'normal' && (
          <section className="space-y-3">
            <h2 className="text-[var(--text-heading)] font-bold text-[var(--fg-1)] tracking-tight">继续观看</h2>
            <div className="flex gap-3.5 overflow-x-auto iris-scroll pb-1 snap-x">
              {continueList.map(({ entry, title, pct }) => (
                <div key={title.id} {...getHandlers(title)} className={`${isPhone ? 'w-[244px]' : 'w-[286px]'} shrink-0 snap-start`}>
                  <WideContinueCard
                    title={title}
                    progressPct={pct}
                    episodeLabel={`第 ${entry.episodeIndex} 集`}
                    onPlay={() => { if (!consumeLongPress()) store.startVodPlayback(title.id, entry.lineId, entry.episodeIndex); }}
                    onDetail={() => store.openDetail(title.id, entry.lineId)}
                  />
                </div>
              ))}
            </div>
          </section>
        )}

        <section className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <h2 className="text-[var(--text-heading)] font-bold text-[var(--fg-1)] tracking-tight">
              {store.recommendSource === 'site' && activeSite ? `${activeSite.name}精选` : '精选片单'}
            </h2>
            <SegmentedControl compact options={RECOMMEND_OPTIONS} value={store.recommendSource} onChange={store.setRecommendSource} />
          </div>

          {store.engineeringState === 'loading' ? (
            <SkeletonMediaGrid variant="poster" count={isPhone ? 6 : 10} columns={gridCols} />
          ) : store.engineeringState !== 'normal' ? (
            <div className="py-4"><EngineeringFeedback store={store} /></div>
          ) : store.recommendSource === 'off' ? (
            <EmptyErrorState kind="empty" title="已关闭首页推荐流" description="当前仅保留继续观看轨道，可随时切换回豆瓣或站点推荐。" actionLabel="开启豆瓣推荐" onAction={() => store.setRecommendSource('douban')} />
          ) : (
            <div className={`grid ${gridCols}`}>
              {feedTitles.map((item) => (
                <div key={item.id} {...getHandlers(item)}>
                  <PosterCard title={item} onOpen={(t) => { if (!consumeLongPress()) store.openDetail(t.id); }} />
                </div>
              ))}
            </div>
          )}
        </section>
      </div>
    </div>
  );
}

export function MobileCatalogView({
  store, isPhone, isPhoneLand, isTabletPort,
}: {
  store: IrisStore; isPhone: boolean; isPhoneLand: boolean; isTabletPort: boolean;
}) {
  const [category, setCategory] = useState<'全部' | TitleItem['category']>('全部');
  const [sort, setSort] = useState<CatalogSort>('default');
  const { getHandlers, consumeLongPress } = useLongPressMenu(store);

  const filtered = useMemo(() => {
    const base = category === '全部' ? store.catalog : store.catalog.filter((t) => t.category === category);
    const copy = [...base];
    if (sort === 'latest') copy.sort((a, b) => b.year - a.year);
    else if (sort === 'rating') copy.sort((a, b) => Number(b.rating ?? 0) - Number(a.rating ?? 0));
    else if (sort === 'title') copy.sort((a, b) => a.title.localeCompare(b.title, 'zh-CN'));
    return copy;
  }, [store.catalog, category, sort]);

  const padTop = isPhoneLand ? 'pt-4' : isPhone ? 'pt-11' : 'pt-6';
  const gridCols = getGridCols(isPhone, isPhoneLand, isTabletPort);

  return (
    <div className={`${getPadX(isPhone, isPhoneLand)} ${padTop} ${isPhone ? 'pb-32' : 'pb-24'} space-y-5`}>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-[var(--text-heading)] font-bold text-[var(--fg-1)] tracking-tight">分类片库</h1>
        <SegmentedControl compact options={SORT_OPTIONS} value={sort} onChange={setSort} />
      </div>

      <div className="flex items-center gap-2 overflow-x-auto iris-scroll pb-1">
        {CATEGORIES.map((cat) => (
          <button
            key={cat}
            type="button"
            onClick={() => setCategory(cat)}
            className={`px-3.5 py-1.5 rounded-full text-[var(--text-sm)] font-medium whitespace-nowrap cursor-pointer lg-press-sm transition-[background-color,color,border-color] duration-150 ${
              cat === category ? 'bg-[var(--accent)] text-white border border-transparent' : 'bg-[var(--subtle)] text-[var(--fg-2)] border border-[var(--hairline)] hover:text-[var(--fg-1)]'
            }`}
          >
            {cat}
          </button>
        ))}
      </div>

      {store.engineeringState === 'loading' ? (
        <SkeletonMediaGrid variant="poster" count={isPhone ? 6 : 10} columns={gridCols} />
      ) : store.engineeringState !== 'normal' ? (
        <EngineeringFeedback store={store} />
      ) : filtered.length === 0 ? (
        <EmptyErrorState kind="empty" title="该分类暂无影片" description="请切换其他影视分类或检查启用站点配置。" actionLabel="查看全部" onAction={() => setCategory('全部')} />
      ) : (
        <div className={`grid ${gridCols}`}>
          {filtered.map((item) => (
            <div key={item.id} {...getHandlers(item)}>
              <PosterCard title={item} onOpen={(t) => { if (!consumeLongPress()) store.openDetail(t.id); }} />
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

function FavoritesAndHistoryPanel({
  store, subTab, isPhone, isPhoneLand, isTabletPort,
}: {
  store: IrisStore; subTab: 'fav' | 'history'; isPhone: boolean; isPhoneLand: boolean; isTabletPort: boolean;
}) {
  const { getHandlers, consumeLongPress } = useLongPressMenu(store);
  const favTitles = useMemo(
    () => store.favorites.map((id) => store.catalog.find((t) => t.id === id)).filter((t): t is TitleItem => Boolean(t)),
    [store.favorites, store.catalog],
  );
  const historyRows = useMemo(() => store.history
    .map((entry) => {
      const title = store.catalog.find((t) => t.id === entry.titleId);
      if (!title) return null;
      const pct = entry.durationSec > 0 ? Math.min(100, Math.round((entry.positionSec / entry.durationSec) * 100)) : 0;
      return { entry, title, pct };
    })
    .filter((x): x is NonNullable<typeof x> => x !== null), [store.history, store.catalog]);

  if (subTab === 'fav') {
    if (favTitles.length === 0) {
      return <EmptyErrorState kind="empty" title="暂无收藏影片" description="在片库长按海报或进入影片详情点击收藏，即可在此快速追更。" actionLabel="浏览片库" onAction={() => store.setActiveTab('catalog')} />;
    }
    return (
      <div className={`grid ${getGridCols(isPhone, isPhoneLand, isTabletPort)}`}>
        {favTitles.map((item) => (
          <div key={item.id} {...getHandlers(item)}>
            <PosterCard title={item} onOpen={(t) => { if (!consumeLongPress()) store.openDetail(t.id); }} />
          </div>
        ))}
      </div>
    );
  }

  return (
    <div className="space-y-3">
      <div className="flex items-center justify-between gap-3">
        <span className="text-[var(--text-sm)] text-[var(--fg-2)] tabular-nums">共 {historyRows.length} 条记录</span>
        {historyRows.length > 0 && (
          <button type="button" onClick={store.clearHistory} className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-full bg-[var(--subtle)] border border-[var(--hairline)] text-[var(--text-sm)] text-[var(--fg-2)] hover:text-[var(--err)] cursor-pointer lg-press-sm">
            <Trash2 className="w-3.5 h-3.5" />
            <span>清空历史</span>
          </button>
        )}
      </div>
      {historyRows.length === 0 ? (
        <EmptyErrorState kind="empty" title="暂无观看记录" description={store.incognitoMode ? '当前处于无痕模式，播放记录不会落盘保存。' : '开始播放任意影片后将自动记录断点进度。'} />
      ) : (
        <div className="space-y-2.5">
          {historyRows.map(({ entry, title, pct }) => (
            <div key={title.id} className="lg-surface rounded-[14px] p-3 flex items-center gap-3.5">
              <button type="button" onClick={() => store.startVodPlayback(title.id, entry.lineId, entry.episodeIndex)} className="relative w-[108px] aspect-video rounded-[10px] overflow-hidden shrink-0 bg-[var(--bg-card)] border border-[var(--hairline)] cursor-pointer">
                <img src={title.wide} alt={title.title} className="w-full h-full object-cover" />
                <div className="absolute inset-x-0 bottom-0 h-[3px] bg-black/50"><div className="h-full bg-[var(--accent)]" style={{ width: `${pct}%` }} /></div>
              </button>
              <div className="min-w-0 flex-1 space-y-1">
                <button type="button" onClick={() => store.openDetail(title.id, entry.lineId)} className="text-left text-[var(--text-body)] font-semibold text-[var(--fg-1)] truncate block w-full cursor-pointer hover:text-[var(--accent)]">{title.title}</button>
                <div className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums truncate">第 {entry.episodeIndex} 集 · {pct}% · {entry.siteName} · {entry.watchedAt}</div>
              </div>
              <div className="flex items-center gap-1.5 shrink-0">
                <button type="button" onClick={() => store.startVodPlayback(title.id, entry.lineId, entry.episodeIndex)} aria-label="续播" className="w-9 h-9 rounded-full bg-[var(--accent)] text-white inline-flex items-center justify-center cursor-pointer lg-press-sm"><Play className="w-4 h-4 fill-current" /></button>
                <button type="button" onClick={() => store.deleteHistoryItem(title.id)} aria-label="删除记录" className="w-9 h-9 rounded-full bg-[var(--subtle)] text-[var(--fg-2)] hover:text-[var(--err)] inline-flex items-center justify-center cursor-pointer lg-press-sm"><Trash2 className="w-4 h-4" /></button>
              </div>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

export function MobileMineView({
  store, segment, onSegmentChange, isPhoneLand,
}: {
  store: IrisStore; segment: MineSegment; onSegmentChange: (next: MineSegment) => void; isPhoneLand: boolean;
}) {
  return (
    <div className={`${isPhoneLand ? 'pl-[56px] pr-5 pt-4' : 'px-4 pt-11'} pb-32 space-y-4`}>
      <div className="flex items-center justify-between gap-3">
        <h1 className="text-[var(--text-heading)] font-bold text-[var(--fg-1)] tracking-tight">我的空间</h1>
        <div className="lg-surface rounded-full px-3 py-1.5 flex items-center gap-2">
          <Shield className={`w-4 h-4 ${store.incognitoMode ? 'text-[var(--accent)]' : 'text-[var(--fg-3)]'}`} />
          <AppleSwitch checked={store.incognitoMode} onChange={store.toggleIncognitoMode} label="无痕" />
        </div>
      </div>
      <div className="overflow-x-auto iris-scroll pb-1">
        <SegmentedControl compact options={MINE_SEGMENTS} value={segment} onChange={onSegmentChange} />
      </div>
      {segment === 'fav' && <FavoritesAndHistoryPanel store={store} subTab="fav" isPhone isPhoneLand={isPhoneLand} isTabletPort={false} />}
      {segment === 'history' && <FavoritesAndHistoryPanel store={store} subTab="history" isPhone isPhoneLand={isPhoneLand} isTabletPort={false} />}
      {segment === 'mounts' && <MountsLocalView store={store} mode="phone" />}
      {segment === 'connect' && <ConnectView store={store} mode="phone" />}
      {segment === 'settings' && <SettingsHub store={store} mode="phone" />}
    </div>
  );
}

export function TabletLibraryRecordsView({
  store, segment, onSegmentChange, isTabletPort,
}: {
  store: IrisStore; segment: TabletRecordSegment; onSegmentChange: (next: TabletRecordSegment) => void; isTabletPort: boolean;
}) {
  return (
    <div className="px-7 pt-6 pb-24 space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-4">
          <h1 className="text-[var(--text-heading)] font-bold text-[var(--fg-1)] tracking-tight">片单与记录</h1>
          <SegmentedControl options={TABLET_RECORD_SEGMENTS} value={segment} onChange={onSegmentChange} />
        </div>
        <div className="lg-surface rounded-full px-3.5 py-1.5 flex items-center gap-2.5">
          <Shield className={`w-4 h-4 ${store.incognitoMode ? 'text-[var(--accent)]' : 'text-[var(--fg-3)]'}`} />
          <AppleSwitch checked={store.incognitoMode} onChange={store.toggleIncognitoMode} label="无痕播放" />
        </div>
      </div>
      {segment === 'fav' && <FavoritesAndHistoryPanel store={store} subTab="fav" isPhone={false} isPhoneLand={false} isTabletPort={isTabletPort} />}
      {segment === 'history' && <FavoritesAndHistoryPanel store={store} subTab="history" isPhone={false} isPhoneLand={false} isTabletPort={isTabletPort} />}
      {segment === 'mounts' && <MountsLocalView store={store} mode="tablet" />}
    </div>
  );
}
