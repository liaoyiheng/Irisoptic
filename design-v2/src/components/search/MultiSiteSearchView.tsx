import { useEffect, useMemo, useState } from 'react';
import { motion } from 'motion/react';
import { AlertCircle, Delete, Flame, History, QrCode, RefreshCw, Search, Smartphone, Trash2, X } from 'lucide-react';
import type { IrisStore } from '../../state/useIrisStore';
import type { SiteSearchStatus, TitleItem } from '../../types/iris';

export interface MultiSiteSearchViewProps {
  store: IrisStore;
  mode: 'tv' | 'desktop' | 'tablet' | 'phone';
}

const HOT_KEYWORDS = ['外滩旧事', '近地轨道', '北境极昼', '4K HDR', '纪录片', '杜比视界'];
const TV_KEY_CHARS = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789'.split('');
const LAN_REMOTE_URL = 'http://192.168.31.108:9978/remote';

function getTaskStatusMeta(status: SiteSearchStatus, count: number, latencyMs?: number) {
  if (status === 'loading') return { text: '检索中', color: 'var(--info)' };
  if (status === 'done') return { text: latencyMs ? `命中 ${count} 条 · ${latencyMs} ms` : `命中 ${count} 条`, color: 'var(--ok)' };
  if (status === 'error') return { text: '超时失败', color: 'var(--err)' };
  if (status === 'empty') return { text: '无结果', color: 'var(--fg-3)' };
  return { text: '待命', color: 'var(--fg-3)' };
}

export function MultiSiteSearchView({ store, mode }: MultiSiteSearchViewProps) {
  const [draft, setDraft] = useState(store.searchQuery);
  const [selectedSiteId, setSelectedSiteId] = useState<string>('all');

  useEffect(() => {
    setDraft(store.searchQuery);
    setSelectedSiteId('all');
  }, [store.searchQuery]);

  const isTv = mode === 'tv';
  const isPhone = mode === 'phone';
  const tvCls = isTv ? 'lg-tv-focusable' : '';
  const activeTasks = store.searchTasks;
  const isSearching = store.engineeringState === 'loading' || activeTasks.some((t) => t.status === 'loading');

  const aggregatedResults = useMemo(() => {
    if (selectedSiteId !== 'all') {
      const targetTask = activeTasks.find((t) => t.siteId === selectedSiteId);
      return (targetTask?.results ?? []).map((item) => ({
        item,
        matchedSites: [targetTask?.siteName ?? item.siteName],
      }));
    }

    const map = new Map<string, { item: TitleItem; matchedSites: string[] }>();
    for (const task of activeTasks) {
      for (const item of task.results) {
        const existing = map.get(item.id);
        if (existing) {
          if (!existing.matchedSites.includes(task.siteName)) existing.matchedSites.push(task.siteName);
        } else {
          map.set(item.id, { item, matchedSites: [task.siteName] });
        }
      }
    }
    return Array.from(map.values());
  }, [activeTasks, selectedSiteId]);

  const submitSearch = (keyword: string) => {
    setDraft(keyword);
    setSelectedSiteId('all');
    store.runMultiSiteSearch(keyword);
  };

  const handleClearInput = () => {
    setDraft('');
    setSelectedSiteId('all');
    store.runMultiSiteSearch('');
  };

  const hasQueryOrTasks = Boolean(store.searchQuery.trim() || activeTasks.length > 0);
  const showEmpty =
    store.engineeringState === 'empty' ||
    (hasQueryOrTasks && !isSearching && store.engineeringState !== 'error' && aggregatedResults.length === 0);

  return (
    <div className="w-full h-full overflow-y-auto iris-scroll px-5 sm:px-8 py-6">
      <div className="max-w-7xl mx-auto space-y-6">
        {/* Top Liquid Glass Search Input Capsule */}
        <section className="space-y-4">
          <form
            onSubmit={(e) => { e.preventDefault(); submitSearch(draft); }}
            className="lg-capsule flex items-center gap-3 px-4 py-2.5"
          >
            <Search className="w-5 h-5 shrink-0" style={{ color: 'var(--fg-2)' }} />
            <input
              type="text"
              value={draft}
              onChange={(e) => setDraft(e.target.value)}
              placeholder="输入片名、导演、演员或画质关键词，并发检索全部启用站点"
              className="flex-1 min-w-0 bg-transparent outline-none"
              style={{ fontSize: 'var(--text-body)', color: 'var(--fg-1)' }}
            />
            {draft && (
              <button
                type="button"
                onClick={handleClearInput}
                aria-label="清空输入"
                className={`lg-press-sm ${tvCls} p-1.5 rounded-full cursor-pointer`}
                style={{ color: 'var(--fg-3)' }}
              >
                <X className="w-4 h-4" />
              </button>
            )}
            <button
              type="submit"
              className={`lg-press ${tvCls} px-4 py-1.5 font-medium cursor-pointer shrink-0`}
              style={{ borderRadius: 'var(--radius-pill)', backgroundColor: 'var(--accent)', color: '#ffffff', fontSize: 'var(--text-sm)' }}
            >
              检索
            </button>
          </form>

          {/* Search History & Hot Keywords */}
          <div className="flex flex-col gap-3">
            {store.searchHistory.length > 0 && (
              <div className="flex flex-wrap items-center gap-2">
                <span className="inline-flex items-center gap-1.5 mr-1" style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>
                  <History className="w-3.5 h-3.5" />
                  <span>搜索历史</span>
                </span>
                {store.searchHistory.map((item) => (
                  <button
                    key={item}
                    type="button"
                    onClick={() => submitSearch(item)}
                    className={`lg-surface lg-press-sm ${tvCls} px-3 py-1 cursor-pointer`}
                    style={{ borderRadius: 'var(--radius-pill)', fontSize: 'var(--text-sm)', color: 'var(--fg-2)' }}
                  >
                    {item}
                  </button>
                ))}
                <button
                  type="button"
                  onClick={store.clearSearchHistory}
                  className={`lg-press-sm ${tvCls} inline-flex items-center gap-1 px-2.5 py-1 cursor-pointer`}
                  style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}
                >
                  <Trash2 className="w-3.5 h-3.5" />
                  <span>清空历史</span>
                </button>
              </div>
            )}

            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-flex items-center gap-1.5 mr-1" style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>
                <Flame className="w-3.5 h-3.5" style={{ color: 'var(--accent)' }} />
                <span>热门词</span>
              </span>
              {HOT_KEYWORDS.map((kw) => (
                <button
                  key={kw}
                  type="button"
                  onClick={() => submitSearch(kw)}
                  className={`lg-surface lg-press-sm ${tvCls} px-3 py-1 cursor-pointer`}
                  style={{ borderRadius: 'var(--radius-pill)', fontSize: 'var(--text-sm)', color: 'var(--fg-1)' }}
                >
                  {kw}
                </button>
              ))}
            </div>
          </div>
        </section>

        {/* Main Workspace: TV Split (36-key On-Screen Keyboard + Results) vs Standard */}
        <div className={isTv ? 'grid grid-cols-12 gap-7 items-start' : 'space-y-6'}>
          {isTv && (
            <aside className="col-span-4 space-y-4">
              <div className="lg-surface p-4 space-y-3" style={{ borderRadius: 'var(--radius-win)' }}>
                <div className="flex items-center justify-between">
                  <span className="font-semibold" style={{ fontSize: 'var(--text-body)' }}>遥控器首字母键盘</span>
                  <span className="tabular-nums" style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>36 键</span>
                </div>

                <div className="grid grid-cols-6 gap-2">
                  {TV_KEY_CHARS.map((ch) => (
                    <button
                      key={ch}
                      type="button"
                      onClick={() => setDraft((prev) => prev + ch)}
                      className="lg-surface lg-press-sm lg-tv-focusable h-10 font-medium tabular-nums cursor-pointer flex items-center justify-center"
                      style={{ borderRadius: 'var(--radius-control)', fontSize: 'var(--text-sm)' }}
                    >
                      {ch}
                    </button>
                  ))}
                </div>

                <div className="grid grid-cols-3 gap-2 pt-1">
                  <button
                    type="button"
                    onClick={() => setDraft((prev) => prev.slice(0, -1))}
                    className="lg-surface lg-press-sm lg-tv-focusable h-10 inline-flex items-center justify-center gap-1.5 cursor-pointer"
                    style={{ borderRadius: 'var(--radius-control)', fontSize: 'var(--text-sm)' }}
                  >
                    <Delete className="w-4 h-4" />
                    <span>退格</span>
                  </button>
                  <button
                    type="button"
                    onClick={handleClearInput}
                    className="lg-surface lg-press-sm lg-tv-focusable h-10 inline-flex items-center justify-center gap-1.5 cursor-pointer"
                    style={{ borderRadius: 'var(--radius-control)', fontSize: 'var(--text-sm)' }}
                  >
                    <X className="w-4 h-4" />
                    <span>清空</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => submitSearch(draft)}
                    className="lg-press-sm lg-tv-focusable h-10 inline-flex items-center justify-center gap-1.5 font-medium cursor-pointer"
                    style={{ borderRadius: 'var(--radius-control)', backgroundColor: 'var(--accent)', color: '#ffffff', fontSize: 'var(--text-sm)' }}
                  >
                    <Search className="w-4 h-4" />
                    <span>检索</span>
                  </button>
                </div>
              </div>

              <div className="lg-surface p-4 flex items-center gap-3.5" style={{ borderRadius: 'var(--radius-card)' }}>
                <div className="w-11 h-11 shrink-0 flex items-center justify-center" style={{ borderRadius: 'var(--radius-control)', backgroundColor: 'var(--subtle)' }}>
                  <QrCode className="w-6 h-6" style={{ color: 'var(--fg-1)' }} />
                </div>
                <div className="min-w-0 space-y-0.5">
                  <div className="flex items-center gap-1.5 font-medium" style={{ fontSize: 'var(--text-sm)' }}>
                    <Smartphone className="w-3.5 h-3.5 shrink-0" />
                    <span>手机扫码远程输入</span>
                  </div>
                  <div className="tabular-nums truncate" style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-2)' }}>{LAN_REMOTE_URL}</div>
                </div>
              </div>
            </aside>
          )}

          <div className={isTv ? 'col-span-8 space-y-5' : 'space-y-5'}>
            {/* Concurrent Streaming Status Ribbon & Site Filter Capsules */}
            {(activeTasks.length > 0 || isSearching) && (
              <section className="space-y-3">
                {isSearching && <div className="iris-pipeline-bar" aria-label="多站并发检索进行中" />}

                <div className="flex flex-wrap items-center justify-between gap-2.5">
                  <div className="flex flex-wrap items-center gap-2">
                    <button
                      type="button"
                      onClick={() => setSelectedSiteId('all')}
                      className={`lg-press-sm ${tvCls} ${selectedSiteId === 'all' ? 'lg-crystalline' : 'lg-surface'} tabular-nums px-3.5 py-1.5 cursor-pointer`}
                      style={{ borderRadius: 'var(--radius-pill)', fontSize: 'var(--text-sm)', borderColor: selectedSiteId === 'all' ? 'var(--accent)' : undefined }}
                    >
                      全部站点 ({activeTasks.reduce((acc, t) => acc + t.results.length, 0)})
                    </button>

                    {activeTasks.map((task) => {
                      const active = selectedSiteId === task.siteId;
                      const meta = getTaskStatusMeta(task.status, task.results.length, task.latencyMs);
                      return (
                        <button
                          key={task.siteId}
                          type="button"
                          onClick={() => setSelectedSiteId(task.siteId)}
                          className={`lg-press-sm ${tvCls} ${active ? 'lg-crystalline' : 'lg-surface'} inline-flex items-center gap-2 px-3.5 py-1.5 cursor-pointer`}
                          style={{ borderRadius: 'var(--radius-pill)', fontSize: 'var(--text-sm)', borderColor: active ? 'var(--accent)' : undefined }}
                        >
                          <span className="font-medium">{task.siteName}</span>
                          <span className="tabular-nums" style={{ color: meta.color }}>{meta.text}</span>
                        </button>
                      );
                    })}
                  </div>

                  {store.searchQuery.trim() && (
                    <button
                      type="button"
                      onClick={() => submitSearch(store.searchQuery)}
                      className={`lg-surface lg-press-sm ${tvCls} inline-flex items-center gap-1.5 px-3 py-1.5 cursor-pointer`}
                      style={{ borderRadius: 'var(--radius-pill)', fontSize: 'var(--text-sm)', color: 'var(--fg-2)' }}
                    >
                      <RefreshCw className={`w-3.5 h-3.5 ${isSearching ? 'animate-spin' : ''}`} />
                      <span>重搜</span>
                    </button>
                  )}
                </div>
              </section>
            )}

            {/* Engineering Error State */}
            {store.engineeringState === 'error' && (
              <div className="lg-surface p-6 flex flex-wrap items-center justify-between gap-4" style={{ borderRadius: 'var(--radius-card)', borderColor: 'var(--err)' }}>
                <div className="flex items-center gap-3">
                  <AlertCircle className="w-5 h-5 shrink-0" style={{ color: 'var(--err)' }} />
                  <div>
                    <div className="font-medium" style={{ fontSize: 'var(--text-body)' }}>多站并发检索管线异常</div>
                    <div style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>部分站点连接握手中断，请检查网络或重试并发查询</div>
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => submitSearch(draft || store.searchQuery || '外滩旧事')}
                  className={`lg-capsule lg-press-sm ${tvCls} px-4 py-2 cursor-pointer`}
                  style={{ fontSize: 'var(--text-sm)' }}
                >
                  重新并发检索
                </button>
              </div>
            )}

            {/* Engineering Loading Skeletons */}
            {store.engineeringState === 'loading' && (
              <div className={isPhone ? 'grid grid-cols-1 gap-3' : isTv ? 'grid grid-cols-3 gap-4' : 'grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-5 gap-4'}>
                {Array.from({ length: isTv ? 6 : 5 }, (_, idx) => (
                  <div key={idx} className="space-y-2">
                    <div className="iris-skeleton w-full" style={{ aspectRatio: isPhone ? '16 / 9' : '2 / 3', borderRadius: 'var(--radius-card)' }} />
                    <div className="iris-skeleton h-4 w-3/4 rounded" />
                    <div className="iris-skeleton h-3.5 w-1/2 rounded" />
                  </div>
                ))}
              </div>
            )}

            {/* Empty Search Result State */}
            {showEmpty && store.engineeringState !== 'loading' && (
              <div className="lg-surface px-6 py-12 text-center space-y-3" style={{ borderRadius: 'var(--radius-card)' }}>
                <div className="font-medium" style={{ fontSize: 'var(--text-heading)' }}>未找到匹配的影视资源</div>
                <p style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>
                  可尝试切换「全部站点」筛选，或更换片名、导演与演员关键词重新检索
                </p>
                {selectedSiteId !== 'all' && (
                  <button
                    type="button"
                    onClick={() => setSelectedSiteId('all')}
                    className={`lg-capsule lg-press-sm ${tvCls} px-4 py-2 cursor-pointer`}
                    style={{ fontSize: 'var(--text-sm)' }}
                  >
                    查看全部站点结果
                  </button>
                )}
              </div>
            )}

            {/* Idle Prompt Before First Search */}
            {!hasQueryOrTasks && store.engineeringState === 'normal' && (
              <div className="lg-surface px-6 py-10 text-center space-y-2" style={{ borderRadius: 'var(--radius-card)' }}>
                <div className="font-medium" style={{ fontSize: 'var(--text-body)' }}>
                  已就绪 {store.sites.filter((s) => s.enabled && s.searchable).length} 个可检索数据源
                </div>
                <p style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>
                  点击上方历史词、热门词或输入片名，将在各站点间并发流式聚合结果
                </p>
              </div>
            )}

            {/* Results Grid (Clean Posters, Zero Overlay Stickers) */}
            {store.engineeringState !== 'loading' && store.engineeringState !== 'error' && aggregatedResults.length > 0 && (
              <div className={isPhone ? 'grid grid-cols-1 gap-3' : isTv ? 'grid grid-cols-3 gap-5' : 'grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 gap-4'}>
                {aggregatedResults.map(({ item, matchedSites }) => {
                  const crossCount = Math.max(matchedSites.length, item.crossSiteMatches.length);
                  return (
                    <motion.button
                      key={item.id}
                      type="button"
                      initial={{ opacity: 0, y: 8 }}
                      animate={{ opacity: 1, y: 0 }}
                      transition={{ duration: 0.22 }}
                      onClick={() => store.openDetail(item.id)}
                      className={
                        isPhone
                          ? `lg-surface lg-press-sm ${tvCls} flex items-center gap-3.5 p-2.5 text-left cursor-pointer`
                          : `lg-press ${tvCls} group text-left cursor-pointer space-y-2.5`
                      }
                      style={isPhone ? { borderRadius: 'var(--radius-card)' } : undefined}
                    >
                      <div
                        className={isPhone ? 'w-20 shrink-0 overflow-hidden' : 'w-full overflow-hidden'}
                        style={{
                          aspectRatio: '2 / 3',
                          borderRadius: isPhone ? 'var(--radius-control)' : 'var(--radius-card)',
                          border: isPhone ? undefined : '1px solid var(--hairline)',
                          backgroundColor: 'var(--bg-card)',
                        }}
                      >
                        <img
                          src={item.poster}
                          alt={item.title}
                          className={isPhone ? 'w-full h-full object-cover' : 'w-full h-full object-cover transition-transform duration-300 group-hover:scale-[1.03]'}
                        />
                      </div>
                      <div className={isPhone ? 'min-w-0 flex-1 space-y-1' : 'space-y-0.5 px-0.5'}>
                        <div className="font-medium truncate" style={{ fontSize: 'var(--text-body)' }}>{item.title}</div>
                        <div className="truncate" style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-2)' }}>
                          {item.siteName} · {item.quality}
                        </div>
                        <div className="tabular-nums truncate" style={{ fontSize: 'var(--text-sm)', color: 'var(--fg-3)' }}>
                          {item.updateNote} · {crossCount} 站命中
                        </div>
                      </div>
                    </motion.button>
                  );
                })}
              </div>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}

export default MultiSiteSearchView;
