import { useEffect, useMemo, useState } from 'react';
import { ChevronRight, Heart, Play, ShieldCheck, Trash2 } from 'lucide-react';
import type { IrisStore } from '../state/useIrisStore';
import type { CatalogSort, EngineeringState, RecommendSource, TitleItem } from '../types/iris';
import {
  AppleSwitch,
  EmptyErrorState,
  PosterCard,
  SegmentedControl,
  SkeletonMediaGrid,
  WideContinueCard,
  type EmptyErrorStateProps,
  type SegmentedOption,
} from '../components/glass/GlassPrimitives';
import { MountsLocalView } from '../components/shared/MountsLocalView';

const RECOMMEND_OPTIONS: SegmentedOption<RecommendSource>[] = [
  { value: 'douban', label: '豆瓣默认' },
  { value: 'site', label: '当前站点' },
  { value: 'off', label: '关闭' },
];

type CategoryFilter = '全部' | TitleItem['category'];
const CATEGORY_OPTIONS: SegmentedOption<CategoryFilter>[] = [
  { value: '全部', label: '全部' },
  { value: '剧集', label: '剧集' },
  { value: '电影', label: '电影' },
  { value: '纪录片', label: '纪录片' },
  { value: '动漫', label: '动漫' },
  { value: '音乐', label: '音乐' },
];

const SORT_OPTIONS: Array<{ value: CatalogSort; label: string }> = [
  { value: 'default', label: '默认排序' },
  { value: 'latest', label: '最新年份' },
  { value: 'rating', label: '评分优先' },
  { value: 'title', label: '片名排序' },
];

const REGION_FILTERS = ['全部', '中国大陆', '中国香港', '美国', '日本', '北欧'] as const;
const YEAR_FILTERS = ['全部', '2025', '2024', '2023', '更早'] as const;
const QUALITY_FILTERS = ['全部', '4K', 'HDR', '1080P'] as const;

const STATE_FALLBACK_META: Partial<Record<EngineeringState, Omit<EmptyErrorStateProps, 'onAction'>>> = {
  empty: {
    kind: 'empty',
    title: '当前视图暂无可展示内容',
    description: '请切换其他片源站点，或重置筛选条件后重新检索。',
    actionLabel: '恢复正常数据',
  },
  error: {
    kind: 'error',
    title: '站源列表加载超时',
    description: '上游站点握手未在预期时间内返回数据，建议切换备用站源或重试。',
    actionLabel: '重新加载',
  },
  'pan-expired': {
    kind: 'pan-expired',
    title: '网盘授权已失效',
    description: '当前片源依赖夸克网盘直连凭证，请扫码重新授权后继续浏览与播放。',
    actionLabel: '立即扫码授权',
  },
};

function renderEngineeringFallback(store: IrisStore) {
  if (store.engineeringState === 'loading') {
    return (
      <div className="space-y-8">
        <SkeletonMediaGrid variant="wide" count={3} columns="grid-cols-3" />
        <SkeletonMediaGrid variant="poster" count={12} columns="grid-cols-6" />
      </div>
    );
  }
  const meta = STATE_FALLBACK_META[store.engineeringState];
  if (!meta) return null;
  const onAction = store.engineeringState === 'pan-expired' ? () => store.startPanQrLogin('quark') : () => store.setEngineeringState('normal');
  return <div className="py-12"><EmptyErrorState {...meta} onAction={onAction} /></div>;
}

export function DesktopHomeView({ store }: { store: IrisStore }) {
  const heroTitle = useMemo(() => {
    const recentId = store.history[0]?.titleId;
    return store.catalog.find((t) => t.id === recentId) ?? store.catalog[0];
  }, [store.catalog, store.history]);
  const heroHistory = useMemo(() => (heroTitle ? store.history.find((h) => h.titleId === heroTitle.id) : undefined), [heroTitle, store.history]);

  const continueItems = useMemo(() => {
    return store.history
      .map((entry) => {
        const title = store.catalog.find((t) => t.id === entry.titleId);
        if (!title) return null;
        const pct = entry.durationSec > 0 ? (entry.positionSec / entry.durationSec) * 100 : (title.progressPct ?? 0);
        const epLabel = title.category === '电影' || title.category === '纪录片' ? '正片' : `第 ${entry.episodeIndex} 集`;
        return { entry, title, pct, epLabel };
      })
      .filter((x): x is NonNullable<typeof x> => x !== null);
  }, [store.history, store.catalog]);

  const activeSite = useMemo(() => store.sites.find((s) => s.active) ?? store.sites[0], [store.sites]);
  const recommendedTitles = useMemo(() => {
    if (store.recommendSource === 'off') return [];
    const list = [...store.catalog];
    if (store.recommendSource === 'site' && activeSite) {
      return list.sort((a, b) => (a.siteId === activeSite.id ? 0 : 1) - (b.siteId === activeSite.id ? 0 : 1));
    }
    return list.sort((a, b) => Number(b.rating ?? 0) - Number(a.rating ?? 0));
  }, [store.catalog, store.recommendSource, activeSite]);

  const openMenu = (e: React.MouseEvent, title: TitleItem) => {
    e.preventDefault();
    store.setContextMenu({ x: e.clientX, y: e.clientY, title });
  };
  const fallbackNode = renderEngineeringFallback(store);

  return (
    <div className="pb-[96px]">
      {heroTitle && (
        <section className="relative w-full h-[380px] overflow-hidden bg-black">
          <img src={heroTitle.backdrop || heroTitle.wide} alt={heroTitle.title} className="w-full h-full object-cover object-[center_24%]" />
          <div
            className="absolute inset-0 pointer-events-none"
            style={{ background: 'linear-gradient(90deg, rgba(10,10,14,0.84) 0%, rgba(10,10,14,0.42) 50%, rgba(10,10,14,0.06) 100%), linear-gradient(180deg, rgba(10,10,14,0.08) 0%, rgba(10,10,14,0.22) 55%, rgba(10,10,14,0.82) 100%)' }}
          />
          <div className="absolute bottom-8 left-8 right-8 max-w-2xl space-y-3">
            <h1 className="text-[38px] font-bold tracking-tight text-white leading-[1.12]">{heroTitle.title}</h1>
            <p className="text-[var(--text-body)] text-white/85 leading-relaxed line-clamp-1">{heroTitle.synopsis || heroTitle.updateNote}</p>
            <div className="flex items-center gap-3 pt-1">
              <button
                type="button"
                onClick={() => store.startVodPlayback(heroTitle.id, heroHistory?.lineId, heroHistory?.episodeIndex)}
                className="lg-press inline-flex items-center gap-2 px-5 py-2.5 rounded-full bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white text-[var(--text-body)] font-semibold cursor-pointer transition-[background-color,transform] duration-150 shadow-[0_10px_28px_rgba(0,0,0,0.34)]"
              >
                <Play className="w-4 h-4 fill-current" />
                <span>{heroHistory || heroTitle.progressPct ? '继续播放' : '立即播放'}</span>
              </button>
              <button
                type="button"
                onClick={() => store.openDetail(heroTitle.id)}
                className="lg-press inline-flex items-center gap-1.5 px-4 py-2.5 rounded-full bg-white/15 hover:bg-white/25 backdrop-blur-md text-white text-[var(--text-sm)] font-medium border border-white/20 cursor-pointer transition-[background-color,transform] duration-150"
              >
                <span>查看详情</span>
                <ChevronRight className="w-4 h-4" />
              </button>
            </div>
          </div>
        </section>
      )}

      <div className="px-7 pt-7 space-y-8">
        {fallbackNode ?? (
          <>
            {continueItems.length > 0 && (
              <section className="space-y-3.5">
                <div className="flex items-center justify-between">
                  <h2 className="text-[var(--text-heading)] font-semibold text-[var(--fg-1)]">继续观看</h2>
                  <button type="button" onClick={() => store.setActiveTab('records')} className="text-[var(--text-sm)] text-[var(--fg-2)] hover:text-[var(--fg-1)] cursor-pointer transition-[color] duration-150">
                    全部记录
                  </button>
                </div>
                <div className="grid grid-cols-3 gap-4">
                  {continueItems.slice(0, 3).map(({ entry, title, pct, epLabel }) => (
                    <WideContinueCard
                      key={title.id}
                      title={title}
                      progressPct={pct}
                      episodeLabel={epLabel}
                      onPlay={() => store.startVodPlayback(title.id, entry.lineId, entry.episodeIndex)}
                      onDetail={() => store.openDetail(title.id, entry.lineId)}
                      onContextMenu={(e) => openMenu(e, title)}
                    />
                  ))}
                </div>
              </section>
            )}

            <section className="space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <h2 className="text-[var(--text-heading)] font-semibold text-[var(--fg-1)]">
                  {store.recommendSource === 'site' && activeSite ? `${activeSite.name}精选` : '精选推荐'}
                </h2>
                <SegmentedControl compact options={RECOMMEND_OPTIONS} value={store.recommendSource} onChange={store.setRecommendSource} />
              </div>

              {store.recommendSource === 'off' ? (
                <div className="lg-surface rounded-[var(--radius-win)] px-6 py-8 flex items-center justify-between gap-4">
                  <div className="space-y-1">
                    <div className="text-[var(--text-body)] font-semibold text-[var(--fg-1)]">推荐流已关闭</div>
                    <div className="text-[var(--text-sm)] text-[var(--fg-2)]">可随时恢复豆瓣默认或当前站点片单推荐，或直接前往片库按条件筛选。</div>
                  </div>
                  <button type="button" onClick={() => store.setActiveTab('catalog')} className="lg-press px-4 py-2 rounded-full bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white text-[var(--text-sm)] font-medium cursor-pointer transition-[background-color,transform] duration-150 shrink-0">
                    浏览片库
                  </button>
                </div>
              ) : (
                <div className="grid grid-cols-3 md:grid-cols-4 lg:grid-cols-6 gap-4">
                  {recommendedTitles.map((item) => (
                    <PosterCard key={item.id} title={item} onOpen={(t) => store.openDetail(t.id)} onContextMenu={openMenu} />
                  ))}
                </div>
              )}
            </section>
          </>
        )}
      </div>
    </div>
  );
}

export function DesktopCatalogView({ store }: { store: IrisStore }) {
  const [category, setCategory] = useState<CategoryFilter>('全部');
  const [region, setRegion] = useState<string>('全部');
  const [year, setYear] = useState<string>('全部');
  const [quality, setQuality] = useState<string>('全部');
  const [sort, setSort] = useState<CatalogSort>('default');
  const [visibleCount, setVisibleCount] = useState(12);

  useEffect(() => { setVisibleCount(12); }, [category, region, year, quality, sort]);

  const enabledSites = useMemo(() => store.sites.filter((s) => s.enabled), [store.sites]);
  const activeSite = enabledSites.find((s) => s.active) ?? enabledSites[0];

  const filtered = useMemo(() => {
    const items = store.catalog.filter((item) => {
      if (category !== '全部' && item.category !== category) return false;
      if (region !== '全部' && !item.region.includes(region)) return false;
      if (year === '更早' && item.year >= 2023) return false;
      if (year !== '全部' && year !== '更早' && String(item.year) !== year) return false;
      if (quality !== '全部' && !item.quality.toUpperCase().includes(quality)) return false;
      return true;
    });
    if (sort === 'latest') return [...items].sort((a, b) => b.year - a.year);
    if (sort === 'rating') return [...items].sort((a, b) => Number(b.rating ?? 0) - Number(a.rating ?? 0));
    if (sort === 'title') return [...items].sort((a, b) => a.title.localeCompare(b.title, 'zh-CN'));
    return items;
  }, [store.catalog, category, region, year, quality, sort]);

  const visibleItems = filtered.slice(0, visibleCount);
  const remaining = Math.max(0, filtered.length - visibleItems.length);
  const fallbackNode = renderEngineeringFallback(store);
  const selectCls = 'rounded-[var(--radius-control)] bg-[var(--bg-elev)] border border-[var(--hairline)] px-3 py-1.5 text-[var(--text-sm)] text-[var(--fg-1)] tabular-nums outline-none cursor-pointer';

  return (
    <div className="p-7 pb-[96px] space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div className="space-y-0.5">
          <h1 className="text-[var(--text-heading)] font-semibold text-[var(--fg-1)]">片库</h1>
          <div className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums">
            {activeSite ? `${activeSite.name} · ` : ''}共 {filtered.length} 部影视条目
          </div>
        </div>
        <SegmentedControl options={CATEGORY_OPTIONS} value={category} onChange={setCategory} />
      </div>

      <div className="flex flex-wrap items-center gap-2">
        {enabledSites.map((site) => (
          <button
            key={site.id}
            type="button"
            onClick={() => store.selectActiveSite(site.id)}
            className={`lg-press-sm px-3 py-1 rounded-full text-[var(--text-sm)] tabular-nums cursor-pointer transition-[background-color,color,border-color] duration-150 border ${
              site.active
                ? 'bg-[var(--sel-pill)] text-[var(--accent)] border-[var(--glass-rim)] font-semibold'
                : 'bg-[var(--subtle)] text-[var(--fg-2)] border-[var(--hairline)] hover:text-[var(--fg-1)]'
            }`}
          >
            {site.name}
          </button>
        ))}
      </div>

      <div className="lg-surface rounded-[var(--radius-card)] p-3.5 flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2">
          {[
            { label: '地区筛选', prefix: '地区', value: region, setter: setRegion, options: REGION_FILTERS },
            { label: '年份筛选', prefix: '年份', value: year, setter: setYear, options: YEAR_FILTERS },
            { label: '画质筛选', prefix: '画质', value: quality, setter: setQuality, options: QUALITY_FILTERS },
          ].map((f) => (
            <select key={f.label} aria-label={f.label} value={f.value} onChange={(e) => f.setter(e.target.value)} className={selectCls}>
              {f.options.map((opt) => <option key={opt} value={opt}>{opt === '全部' ? `${f.prefix}：全部` : opt}</option>)}
            </select>
          ))}
        </div>

        <div className="flex items-center gap-1.5">
          {SORT_OPTIONS.map((opt) => (
            <button
              key={opt.value}
              type="button"
              onClick={() => setSort(opt.value)}
              className={`px-3 py-1 rounded-full text-[var(--text-sm)] cursor-pointer transition-[background-color,color] duration-150 ${sort === opt.value ? 'bg-[var(--accent)] text-white font-medium' : 'bg-[var(--subtle)] text-[var(--fg-2)] hover:text-[var(--fg-1)]'}`}
            >
              {opt.label}
            </button>
          ))}
        </div>
      </div>

      {fallbackNode ?? (filtered.length === 0 ? (
        <div className="py-10">
          <EmptyErrorState
            kind="empty"
            title="没有匹配的影视条目"
            description="尝试放宽地区、年份或画质条件，或切换到其他站点索引。"
            actionLabel="重置筛选"
            onAction={() => { setCategory('全部'); setRegion('全部'); setYear('全部'); setQuality('全部'); setSort('default'); }}
          />
        </div>
      ) : (
        <div className="space-y-6">
          <div className="grid grid-cols-3 md:grid-cols-4 lg:grid-cols-6 gap-4">
            {visibleItems.map((item) => (
              <PosterCard key={item.id} title={item} onOpen={(t) => store.openDetail(t.id)} onContextMenu={(e, t) => { e.preventDefault(); store.setContextMenu({ x: e.clientX, y: e.clientY, title: t }); }} />
            ))}
          </div>
          <div className="flex justify-center pt-1">
            {remaining > 0 ? (
              <button type="button" onClick={() => setVisibleCount((c) => c + 6)} className="lg-press px-5 py-2 rounded-full bg-[var(--subtle)] hover:bg-[var(--hover)] border border-[var(--hairline)] text-[var(--text-sm)] font-medium text-[var(--fg-1)] tabular-nums cursor-pointer transition-[background-color,transform] duration-150">
                加载更多（还有 {remaining} 部）
              </button>
            ) : (
              <span className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums">已显示全部 {filtered.length} 部作品</span>
            )}
          </div>
        </div>
      ))}
    </div>
  );
}

export function DesktopLibraryView({ store }: { store: IrisStore }) {
  const favoriteTitles = useMemo(
    () => store.favorites.map((id) => store.catalog.find((t) => t.id === id)).filter((t): t is TitleItem => Boolean(t)),
    [store.favorites, store.catalog],
  );

  return (
    <div className="p-7 pb-[96px] space-y-8">
      <section className="space-y-4">
        <div className="flex items-center justify-between">
          <h1 className="text-[var(--text-heading)] font-semibold text-[var(--fg-1)]">我的收藏</h1>
          <span className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums">共 {favoriteTitles.length} 部</span>
        </div>
        {favoriteTitles.length === 0 ? (
          <EmptyErrorState kind="empty" title="收藏片单为空" description="在首页或片库右键任意海报，或在详情页点击收藏即可加入这里。" actionLabel="去片库看看" onAction={() => store.setActiveTab('catalog')} />
        ) : (
          <div className="grid grid-cols-3 md:grid-cols-4 lg:grid-cols-6 gap-4">
            {favoriteTitles.map((item) => (
              <div key={item.id} className="space-y-2">
                <PosterCard title={item} onOpen={(t) => store.openDetail(t.id)} onContextMenu={(e, t) => { e.preventDefault(); store.setContextMenu({ x: e.clientX, y: e.clientY, title: t }); }} />
                <button type="button" onClick={() => store.toggleFavorite(item.id)} className="inline-flex items-center gap-1.5 text-[var(--text-sm)] text-[var(--fg-2)] hover:text-[var(--accent)] cursor-pointer transition-[color] duration-150 px-0.5">
                  <Heart className="w-3.5 h-3.5 fill-current text-[var(--accent)]" />
                  <span>取消收藏</span>
                </button>
              </div>
            ))}
          </div>
        )}
      </section>
      <div className="border-t border-[var(--hairline)] pt-7">
        <MountsLocalView store={store} mode="desktop" />
      </div>
    </div>
  );
}

export function DesktopRecordsView({ store }: { store: IrisStore }) {
  const rows = useMemo(() => {
    return store.history
      .map((entry) => {
        const title = store.catalog.find((t) => t.id === entry.titleId);
        if (!title) return null;
        const pct = entry.durationSec > 0 ? Math.min(100, Math.round((entry.positionSec / entry.durationSec) * 100)) : 0;
        const epLabel = title.category === '电影' || title.category === '纪录片' ? '正片' : `第 ${entry.episodeIndex} 集`;
        return { entry, title, pct, epLabel };
      })
      .filter((x): x is NonNullable<typeof x> => x !== null);
  }, [store.history, store.catalog]);

  return (
    <div className="p-7 pb-[96px] space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div className="space-y-0.5">
          <h1 className="text-[var(--text-heading)] font-semibold text-[var(--fg-1)]">观看记录</h1>
          <div className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums">共 {rows.length} 条续播记录</div>
        </div>
        <div className="flex items-center gap-4">
          <div className="flex items-center gap-2">
            <ShieldCheck className="w-4 h-4 text-[var(--fg-2)]" />
            <AppleSwitch checked={store.incognitoMode} onChange={store.toggleIncognitoMode} label="无痕播放" />
          </div>
          <button
            type="button"
            disabled={rows.length === 0}
            onClick={store.clearHistory}
            className="lg-press-sm inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full bg-[var(--subtle)] hover:bg-[var(--hover)] border border-[var(--hairline)] text-[var(--text-sm)] text-[var(--fg-1)] disabled:opacity-40 cursor-pointer disabled:cursor-not-allowed transition-[background-color,opacity] duration-150"
          >
            <Trash2 className="w-3.5 h-3.5" />
            <span>清空全部</span>
          </button>
        </div>
      </div>

      {rows.length === 0 ? (
        <div className="py-10">
          <EmptyErrorState kind="empty" title="暂无观看历史" description="播放过的剧集与电影会自动保存在这里，方便跨端一键断点续播。" actionLabel="返回放映室" onAction={() => store.setActiveTab('home')} />
        </div>
      ) : (
        <div className="divide-y divide-[var(--hairline)] border-y border-[var(--hairline)]">
          {rows.map(({ entry, title, pct, epLabel }) => (
            <div key={entry.titleId} className="flex items-center justify-between gap-4 py-3.5">
              <div className="flex items-center gap-3.5 min-w-0 flex-1">
                <img src={title.wide} alt={title.title} className="w-28 aspect-video rounded-[10px] object-cover border border-[var(--hairline)] shrink-0" />
                <div className="min-w-0 space-y-1">
                  <div className="text-[var(--text-body)] font-semibold text-[var(--fg-1)] truncate">{title.title}</div>
                  <div className="text-[var(--text-sm)] text-[var(--fg-2)] tabular-nums truncate">{epLabel} · 进度 {pct}% · {entry.siteName}</div>
                  <div className="text-[var(--text-sm)] text-[var(--fg-3)] tabular-nums">{entry.watchedAt}</div>
                </div>
              </div>
              <div className="flex items-center gap-2 shrink-0">
                <button type="button" onClick={() => store.startVodPlayback(entry.titleId, entry.lineId, entry.episodeIndex)} className="lg-press inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white text-[var(--text-sm)] font-medium cursor-pointer transition-[background-color,transform] duration-150">
                  <Play className="w-3.5 h-3.5 fill-current" />
                  <span>续播</span>
                </button>
                <button type="button" onClick={() => store.deleteHistoryItem(entry.titleId)} aria-label={`删除 ${title.title} 记录`} className="lg-press-sm p-2 rounded-full bg-[var(--subtle)] hover:bg-[var(--hover)] text-[var(--fg-2)] hover:text-[var(--err)] cursor-pointer transition-[background-color,color] duration-150">
                  <Trash2 className="w-4 h-4" />
                </button>
              </div>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
