import type React from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { EyeOff, Info, Play, Trash2 } from 'lucide-react';
import type { IrisStore } from '../state/useIrisStore';
import type { EngineeringState, TitleItem } from '../types/iris';
import {
  EmptyErrorState,
  PosterCard,
  SegmentedControl,
  SkeletonMediaGrid,
  WideContinueCard,
  type SegmentedOption,
} from '../components/glass/GlassPrimitives';
import { MountsLocalView } from '../components/shared/MountsLocalView';

export type TvFocusZone = 'nav' | 'hero' | 'content';
export type HomeRailTab = 'continue' | 'featured' | 'all';
export type LibrarySubTab = 'favorites' | 'mounts';
export const CATALOG_CATEGORIES = ['全部', '剧集', '电影', '纪录片', '动漫', '音乐'] as const;
export type CatalogCategory = (typeof CATALOG_CATEGORIES)[number];

const HOME_RAIL_OPTIONS: SegmentedOption<HomeRailTab>[] = [
  { value: 'continue', label: '继续观看' },
  { value: 'featured', label: '精选推荐' },
  { value: 'all', label: '全部片库' },
];

const FALLBACK_META: Record<
  Exclude<EngineeringState, 'normal' | 'loading'>,
  { title: string; description: string; actionLabel: string }
> = {
  empty: {
    title: '当前片库暂无可展示影片',
    description: '可尝试切换顶部站点或恢复正常预览状态查看完整片库。',
    actionLabel: '恢复片库视图',
  },
  error: {
    title: '主站源接口握手超时',
    description: '当前数据源响应异常，可切换多仓站源或重试加载。',
    actionLabel: '重试连接',
  },
  'pan-expired': {
    title: '网盘播放授权已失效',
    description: '请使用手机端扫码完成网盘重新授权，授权后即可恢复原画播放。',
    actionLabel: '立即扫码授权',
  },
  buffering: {
    title: '正在缓冲高清片源数据',
    description: '弱网环境自适应码率调度中，可随时恢复正常视图。',
    actionLabel: '返回正常状态',
  },
};

function renderEngineeringFallback(
  state: EngineeringState,
  variant: 'wide' | 'poster',
  store: IrisStore
): React.ReactNode | null {
  if (state === 'normal') return null;
  if (state === 'loading') {
    return (
      <div className="w-full pt-4">
        <SkeletonMediaGrid
          variant={variant}
          count={variant === 'wide' ? 4 : 10}
          columns={variant === 'wide' ? 'grid-cols-4' : 'grid-cols-5'}
        />
      </div>
    );
  }
  const meta = FALLBACK_META[state];
  return (
    <div className="py-16 flex items-center justify-center">
      <EmptyErrorState
        kind={state}
        title={meta.title}
        description={meta.description}
        actionLabel={meta.actionLabel}
        onAction={() => {
          store.setEngineeringState('normal');
          if (state === 'pan-expired') store.startPanQrLogin('quark');
        }}
      />
    </div>
  );
}

function TvPosterGrid({
  items,
  zone,
  idx,
  store,
  onCardFocus,
}: {
  items: TitleItem[];
  zone: TvFocusZone;
  idx: number;
  store: IrisStore;
  onCardFocus: (cardIdx: number) => void;
}) {
  return (
    <div className="grid grid-cols-5 gap-6 py-2">
      {items.map((item, cardIdx) => (
        <div key={item.id} onMouseEnter={() => onCardFocus(cardIdx)}>
          <PosterCard
            title={item}
            tvMode
            focused={zone === 'content' && idx === cardIdx}
            onOpen={(t) => store.openDetail(t.id)}
            onContextMenu={(e, t) => {
              e.preventDefault();
              store.setContextMenu({ x: e.clientX, y: e.clientY, title: t });
            }}
          />
        </div>
      ))}
    </div>
  );
}

export interface TvHomeStageProps {
  store: IrisStore;
  zone: TvFocusZone;
  idx: number;
  railTab: HomeRailTab;
  onRailTabChange: (tab: HomeRailTab) => void;
  railItems: TitleItem[];
  heroTitle: TitleItem;
  onCardFocus: (cardIdx: number, item: TitleItem) => void;
  onHeroFocus: (heroIdx: number) => void;
}

export function TvHomeStage({
  store,
  zone,
  idx,
  railTab,
  onRailTabChange,
  railItems,
  heroTitle,
  onCardFocus,
  onHeroFocus,
}: TvHomeStageProps) {
  const reducedMotion = store.motionSpeed === 'reduced';
  const heroHistory = store.history.find((h) => h.titleId === heroTitle.id);
  const hasProgress = Boolean(heroHistory || (heroTitle.progressPct && heroTitle.progressPct > 0));
  const metaParts = [
    String(heroTitle.year),
    heroTitle.region,
    heroTitle.quality,
    heroTitle.rating ? `${heroTitle.rating} 分` : '',
    heroTitle.updateNote,
  ].filter(Boolean);
  const fallback = renderEngineeringFallback(store.engineeringState, 'wide', store);

  return (
    <div className="relative w-full h-full overflow-hidden">
      {/* Full-bleed crossfade cinema backdrop & dynamic ambient glow */}
      <div className="absolute inset-0 z-0 pointer-events-none bg-black">
        <AnimatePresence mode="sync">
          <motion.img
            key={heroTitle.id}
            src={heroTitle.backdrop || heroTitle.wide || heroTitle.poster}
            alt={heroTitle.title}
            initial={{ opacity: 0, scale: reducedMotion ? 1 : 1.045 }}
            animate={{ opacity: 1, scale: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: reducedMotion ? 0.01 : 0.45, ease: [0.22, 1, 0.36, 1] }}
            className="absolute inset-0 w-full h-full object-cover object-center"
          />
        </AnimatePresence>
        <div
          className="absolute inset-0 transition-[background] duration-500"
          style={{ background: `radial-gradient(ellipse 68% 58% at 72% 30%, ${heroTitle.ambientColor}44 0%, transparent 72%)` }}
        />
        <div
          className="absolute inset-0"
          style={{ background: 'linear-gradient(90deg, rgba(0,0,0,0.86) 0%, rgba(0,0,0,0.56) 44%, rgba(0,0,0,0.16) 100%)' }}
        />
        <div
          className="absolute inset-0"
          style={{ background: 'linear-gradient(180deg, rgba(0,0,0,0.42) 0%, rgba(0,0,0,0.06) 26%, rgba(0,0,0,0.72) 68%, rgba(0,0,0,0.94) 100%)' }}
        />
      </div>

      {/* Safe-area content layer (48px overscan inset) */}
      <div className="relative z-10 w-full h-full px-[48px] pt-[148px] pb-[48px] flex flex-col justify-end gap-7">
        {fallback ? (
          <div className="flex-1 flex items-center justify-center">{fallback}</div>
        ) : (
          <>
            <div className="max-w-[780px] space-y-4">
              <AnimatePresence mode="wait">
                <motion.div
                  key={heroTitle.id}
                  initial={{ opacity: 0, y: reducedMotion ? 0 : 10 }}
                  animate={{ opacity: 1, y: 0 }}
                  exit={{ opacity: 0, y: reducedMotion ? 0 : -6 }}
                  transition={{ duration: reducedMotion ? 0.01 : 0.24, ease: [0.22, 1, 0.36, 1] }}
                  className="space-y-3"
                >
                  <h1 className="text-[48px] font-bold tracking-tight leading-[1.08] text-white drop-shadow-[0_4px_18px_rgba(0,0,0,0.45)]">
                    {heroTitle.title}
                  </h1>
                  <div className="text-[var(--text-sm)] font-medium text-white/80 tabular-nums truncate">
                    {metaParts.join(' · ')}
                  </div>
                  {heroTitle.synopsis && (
                    <p className="text-[var(--text-body)] text-white/78 line-clamp-2 leading-relaxed max-w-[700px]">
                      {heroTitle.synopsis}
                    </p>
                  )}
                </motion.div>
              </AnimatePresence>

              <div className="flex items-center gap-4 pt-1">
                <button
                  type="button"
                  onMouseEnter={() => onHeroFocus(0)}
                  onClick={() => store.startVodPlayback(heroTitle.id)}
                  data-tv-focused={zone === 'hero' && idx === 0 ? 'true' : undefined}
                  className="lg-tv-focusable inline-flex items-center gap-2.5 px-7 py-3.5 rounded-full bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white text-[var(--text-body)] font-semibold cursor-pointer border border-white/25"
                >
                  <Play className="w-5 h-5 fill-current shrink-0" />
                  <span>{hasProgress ? '继续播放' : '立即播放'}</span>
                </button>
                <button
                  type="button"
                  onMouseEnter={() => onHeroFocus(1)}
                  onClick={() => store.openDetail(heroTitle.id)}
                  data-tv-focused={zone === 'hero' && idx === 1 ? 'true' : undefined}
                  className="lg-tv-focusable lg-capsule inline-flex items-center gap-2 px-6 py-3.5 text-white text-[var(--text-body)] font-medium cursor-pointer"
                >
                  <Info className="w-5 h-5 shrink-0" />
                  <span>查看详情</span>
                </button>
              </div>
            </div>

            <div className="space-y-3.5">
              <div className="flex items-center justify-between gap-4">
                <SegmentedControl
                  options={HOME_RAIL_OPTIONS}
                  value={railTab}
                  onChange={onRailTabChange}
                  className="bg-black/45 border-white/15"
                />
                <span className="text-[var(--text-sm)] text-white/70 tabular-nums">
                  当前片源 {heroTitle.siteName}
                </span>
              </div>

              {railItems.length === 0 ? (
                <div className="lg-surface rounded-[var(--radius-card)] px-6 py-5 text-[var(--text-body)] text-white/75">
                  暂无观看进度记录，可切换精选推荐或全部片库开始播放
                </div>
              ) : (
                <div className="flex items-stretch gap-5 overflow-x-auto iris-scroll py-2.5 px-1 pr-[320px]">
                  {railItems.map((item, cardIdx) => {
                    const focused = zone === 'content' && idx === cardIdx;
                    const entry = store.history.find((h) => h.titleId === item.id);
                    const pct = entry
                      ? Math.round((entry.positionSec / Math.max(1, entry.durationSec)) * 100)
                      : item.progressPct ?? 0;
                    const subLine =
                      railTab === 'continue' && entry
                        ? `第 ${entry.episodeIndex} 集 · ${pct}%`
                        : `${item.year} · ${item.region} · ${item.quality}`;
                    return (
                      <button
                        key={item.id}
                        type="button"
                        onMouseEnter={() => onCardFocus(cardIdx, item)}
                        onFocus={() => onCardFocus(cardIdx, item)}
                        onClick={() => {
                          onCardFocus(cardIdx, item);
                          if (railTab === 'continue') store.startVodPlayback(item.id);
                          else store.openDetail(item.id);
                        }}
                        onContextMenu={(e) => {
                          e.preventDefault();
                          store.setContextMenu({ x: e.clientX, y: e.clientY, title: item });
                        }}
                        data-tv-focused={focused ? 'true' : undefined}
                        className="lg-tv-focusable shrink-0 w-[304px] text-left rounded-[16px] p-1.5 bg-black/30 border border-white/15 cursor-pointer"
                      >
                        <div className="relative aspect-video w-full overflow-hidden rounded-[12px] bg-[var(--bg-card)]">
                          <img src={item.wide || item.backdrop || item.poster} alt={item.title} loading="lazy" className="w-full h-full object-cover" />
                          {railTab === 'continue' && pct > 0 && (
                            <div className="absolute inset-x-0 bottom-0 h-[4px] bg-black/50">
                              <div className="h-full bg-[var(--accent)]" style={{ width: `${Math.min(100, Math.max(4, pct))}%` }} />
                            </div>
                          )}
                        </div>
                        <div className="mt-2.5 px-1 space-y-0.5">
                          <div className="text-[var(--text-body)] font-semibold text-white truncate leading-snug">{item.title}</div>
                          <div className="text-[var(--text-sm)] text-white/70 tabular-nums truncate leading-snug">{subLine}</div>
                        </div>
                      </button>
                    );
                  })}
                </div>
              )}
            </div>
          </>
        )}
      </div>
    </div>
  );
}

export function TvCatalogStage({
  store, zone, idx, category, items, onCategoryChange, onCardFocus,
}: {
  store: IrisStore; zone: TvFocusZone; idx: number; category: CatalogCategory; items: TitleItem[];
  onCategoryChange: (cat: CatalogCategory, catIdx: number) => void; onCardFocus: (cardIdx: number) => void;
}) {
  const fallback = renderEngineeringFallback(store.engineeringState, 'poster', store);
  return (
    <div className="h-full overflow-y-auto iris-scroll px-[48px] pt-[148px] pb-[112px] space-y-6">
      <div className="flex items-center justify-between gap-4 flex-wrap">
        <div className="flex items-center gap-3 flex-wrap">
          {CATALOG_CATEGORIES.map((cat, catIdx) => (
            <button
              key={cat}
              type="button"
              onClick={() => onCategoryChange(cat, catIdx)}
              data-tv-focused={zone === 'hero' && idx === catIdx ? 'true' : undefined}
              className={`lg-tv-focusable px-5 py-2 rounded-full text-[var(--text-sm)] font-medium cursor-pointer border ${
                category === cat ? 'bg-[var(--accent)] text-white border-transparent' : 'lg-surface text-[var(--fg-2)] border-[var(--hairline)]'
              }`}
            >
              {cat}
            </button>
          ))}
        </div>
        <div className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums">共 {items.length} 部影片</div>
      </div>

      {fallback ?? (items.length === 0 ? (
        <EmptyErrorState kind="empty" title="该分类暂无内容" description="可切换其他频道分类或使用顶部聚合搜索。" actionLabel="查看全部片库" onAction={() => onCategoryChange('全部', 0)} />
      ) : (
        <TvPosterGrid items={items} zone={zone} idx={idx} store={store} onCardFocus={onCardFocus} />
      ))}
    </div>
  );
}

export function TvLibraryStage({
  store, zone, idx, subTab, favoriteItems, onSubTabChange, onCardFocus,
}: {
  store: IrisStore; zone: TvFocusZone; idx: number; subTab: LibrarySubTab; favoriteItems: TitleItem[];
  onSubTabChange: (tab: LibrarySubTab) => void; onCardFocus: (cardIdx: number) => void;
}) {
  const fallback = renderEngineeringFallback(store.engineeringState, 'poster', store);
  const tabs = [
    { id: 'favorites' as const, label: `我的收藏 (${favoriteItems.length})` },
    { id: 'mounts' as const, label: '挂载与本地媒体' },
  ];
  return (
    <div className="h-full overflow-y-auto iris-scroll px-[48px] pt-[148px] pb-[112px] space-y-6">
      <div className="flex items-center gap-3">
        {tabs.map((tab, tabIdx) => (
          <button
            key={tab.id}
            type="button"
            onClick={() => onSubTabChange(tab.id)}
            data-tv-focused={zone === 'hero' && idx === tabIdx ? 'true' : undefined}
            className={`lg-tv-focusable px-5 py-2.5 rounded-full text-[var(--text-sm)] font-medium cursor-pointer border ${
              subTab === tab.id ? 'bg-[var(--accent)] text-white border-transparent' : 'lg-surface text-[var(--fg-2)] border-[var(--hairline)]'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>

      {fallback ?? (subTab === 'mounts' ? (
        <MountsLocalView store={store} mode="tv" />
      ) : favoriteItems.length === 0 ? (
        <EmptyErrorState kind="empty" title="收藏片单为空" description="在任意影片详情页点击收藏按钮，即可同步到这里以便大屏续看。" actionLabel="前往片库浏览" onAction={() => store.setActiveTab('catalog')} />
      ) : (
        <TvPosterGrid items={favoriteItems} zone={zone} idx={idx} store={store} onCardFocus={onCardFocus} />
      ))}
    </div>
  );
}

export function TvRecordsStage({
  store, zone, idx, historyItems, onCardFocus,
}: {
  store: IrisStore; zone: TvFocusZone; idx: number;
  historyItems: Array<{ title: TitleItem; pct: number; episodeLabel: string; watchedAt: string }>;
  onCardFocus: (cardIdx: number) => void;
}) {
  const fallback = renderEngineeringFallback(store.engineeringState, 'wide', store);
  return (
    <div className="h-full overflow-y-auto iris-scroll px-[48px] pt-[148px] pb-[112px] space-y-6">
      <div className="flex items-center justify-between gap-4 flex-wrap">
        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={store.toggleIncognitoMode}
            data-tv-focused={zone === 'hero' && idx === 0 ? 'true' : undefined}
            className={`lg-tv-focusable inline-flex items-center gap-2.5 px-5 py-2.5 rounded-full text-[var(--text-sm)] font-medium cursor-pointer border ${
              store.incognitoMode ? 'bg-[var(--warn-soft)] text-[var(--warn)] border-[var(--warn)]' : 'lg-surface text-[var(--fg-1)] border-[var(--hairline)]'
            }`}
          >
            <EyeOff className="w-4 h-4 shrink-0" />
            <span>{store.incognitoMode ? '无痕模式已开启' : '开启无痕模式'}</span>
          </button>
          <button
            type="button"
            onClick={store.clearHistory}
            data-tv-focused={zone === 'hero' && idx === 1 ? 'true' : undefined}
            className="lg-tv-focusable lg-surface inline-flex items-center gap-2 px-5 py-2.5 rounded-full text-[var(--text-sm)] font-medium text-[var(--fg-1)] cursor-pointer border border-[var(--hairline)]"
          >
            <Trash2 className="w-4 h-4 shrink-0" />
            <span>清空记录</span>
          </button>
        </div>
        <div className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums">最近观看 {historyItems.length} 条</div>
      </div>

      {fallback ?? (historyItems.length === 0 ? (
        <EmptyErrorState kind="empty" title="暂无观看历史记录" description="播放任意影片或剧集后，进度将自动沉淀至此（开启无痕模式除外）。" actionLabel="回到放映室" onAction={() => store.setActiveTab('home')} />
      ) : (
        <div className="grid grid-cols-4 gap-6 py-2">
          {historyItems.map((row, cardIdx) => (
            <div key={row.title.id} onMouseEnter={() => onCardFocus(cardIdx)}>
              <WideContinueCard
                title={row.title}
                progressPct={row.pct}
                episodeLabel={`${row.episodeLabel} · ${row.watchedAt}`}
                tvMode
                focused={zone === 'content' && idx === cardIdx}
                onPlay={() => store.startVodPlayback(row.title.id)}
                onDetail={() => store.openDetail(row.title.id)}
                onContextMenu={(e) => {
                  e.preventDefault();
                  store.setContextMenu({ x: e.clientX, y: e.clientY, title: row.title });
                }}
              />
            </div>
          ))}
        </div>
      ))}
    </div>
  );
}
