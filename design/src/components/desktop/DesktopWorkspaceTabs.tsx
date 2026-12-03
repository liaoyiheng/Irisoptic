import { useMemo, useState } from 'react';
import {
  Bookmark,
  Check,
  Copy,
  EyeOff,
  FileVideo,
  FolderOpen,
  HardDrive,
  Monitor,
  Play,
  Plus,
  QrCode,
  RefreshCw,
  Search,
  Server,
  Shield,
  Smartphone,
  Trash2,
  Tv,
  Wifi,
  X,
} from 'lucide-react';
import { ART_URL } from '../../data/catalog';
import type { SharedIrisState } from '../../lib/appContext';
import { groupWatchRecordsByDate } from '../../lib/tvboxLogic';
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
   DESKTOP LIBRARY PAGE (1:1 LibraryPage.qml — 7:5 Two-Column Layout)
   ============================================================================ */
export function DesktopLibraryTab({
  state,
  onJumpSettingsAccounts,
}: {
  state: SharedIrisState;
  onJumpSettingsAccounts: () => void;
}) {
  const {
    titles,
    favorites,
    onToggleFavorite,
    onOpenVodDetail,
    mounts,
    onAddMount,
    localMedia,
    onAddLocalMedia,
    onClearLocalMedia,
    onPlayTitle,
    onNotify,
  } = state;

  const [siteFilterIdx, setSiteFilterIdx] = useState(0);
  const [sortBy, setSortBy] = useState<'recent' | 'name'>('recent');
  const [favQuery, setFavQuery] = useState('');
  const [mountFormOpen, setMountFormOpen] = useState(false);
  const [mountName, setMountName] = useState('');
  const [mountPath, setMountPath] = useState('');

  const favTitles = useMemo(
    () => titles.filter((t) => favorites.has(t.id)),
    [titles, favorites]
  );

  const siteFilterOptions = useMemo(() => {
    const unique = Array.from(new Set(favTitles.map((t) => t.site)));
    return ['全部站源', ...unique];
  }, [favTitles]);

  const activeSiteFilter = siteFilterOptions[siteFilterIdx % siteFilterOptions.length] ?? '全部站源';

  const visibleFavs = useMemo(() => {
    const q = favQuery.trim().toLowerCase();
    const list = favTitles.filter((t) => {
      if (activeSiteFilter !== '全部站源' && t.site !== activeSiteFilter) return false;
      if (q && !t.t.toLowerCase().includes(q) && !t.py.toLowerCase().includes(q)) return false;
      return true;
    });
    if (sortBy === 'name') {
      return [...list].sort((a, b) => a.t.localeCompare(b.t, 'zh-CN'));
    }
    return list;
  }, [favTitles, activeSiteFilter, favQuery, sortBy]);

  return (
    <div className="px-10 pt-20 pb-12">
      <div className="grid grid-cols-12 items-start gap-7">
        {/* LEFT 7 COLS: Favorites Collection */}
        <section className="col-span-7">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-2.5">
            <div className="flex items-center gap-2">
              <Bookmark className="h-4.5 w-4.5 text-[var(--accent)]" />
              <h1 className="text-[20px] font-bold tracking-[-0.02em]">
                收藏片单 · {visibleFavs.length}
              </h1>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                onClick={() => setSiteFilterIdx((i) => i + 1)}
                className="btn-ui-subtle h-8 rounded-full px-3 text-[12px] font-semibold"
              >
                {activeSiteFilter}
              </button>
              <button
                type="button"
                onClick={() => setSortBy((s) => (s === 'recent' ? 'name' : 'recent'))}
                className="btn-ui-subtle h-8 rounded-full px-3 text-[12px] font-semibold"
              >
                {sortBy === 'recent' ? '最近收藏' : '按名称'}
              </button>
              <div className="relative">
                <Search className="pointer-events-none absolute top-1/2 left-2.5 h-3.5 w-3.5 -translate-y-1/2 text-[var(--ink-3)]" />
                <input
                  type="text"
                  value={favQuery}
                  onChange={(e) => setFavQuery(e.target.value)}
                  placeholder="筛选片单…"
                  className="h-8 w-32 rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] pr-2.5 pl-8 text-[12px] focus:border-[var(--accent)] focus:outline-none"
                />
              </div>
            </div>
          </div>

          {visibleFavs.length === 0 ? (
            <div className="surface-glass rounded-[18px] py-16 text-center text-[13.5px] text-[var(--ink-3)]">
              暂无符合条件的收藏影片，前往放映室或片库点击收藏即可加入片单
            </div>
          ) : (
            <div className="grid grid-cols-4 gap-4">
              {visibleFavs.map((item) => (
                <div key={item.id} className="group relative">
                  <button
                    type="button"
                    onClick={() => onOpenVodDetail(item)}
                    className="block w-full text-left"
                  >
                    <div className="relative aspect-[2/3] overflow-hidden rounded-[13px] border border-[var(--hairline)] bg-[var(--surface-subtle)] transition-all group-hover:border-[var(--accent)]">
                      <img
                        src={ART_URL[item.po]}
                        alt={item.t}
                        referrerPolicy="no-referrer"
                        className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-104"
                      />
                      <span className="font-tech absolute top-2 left-2 rounded-full bg-black/70 px-2 py-0.5 text-[10px] font-semibold text-white">
                        {item.site}
                      </span>
                    </div>
                    <div className="mt-2 truncate text-[13.5px] font-bold group-hover:text-[var(--accent)]">
                      {item.t}
                    </div>
                    <div className="font-tech text-[11px] text-[var(--ink-3)]">
                      {item.year} · {item.score}分 · {item.eps > 1 ? `共${item.eps}集` : '电影'}
                    </div>
                  </button>
                  <button
                    type="button"
                    onClick={() => onToggleFavorite(item.id)}
                    aria-label={`移出片单 ${item.t}`}
                    className="absolute top-2 right-2 flex h-6.5 w-6.5 items-center justify-center rounded-full bg-black/72 text-white opacity-0 transition-opacity group-hover:opacity-100 hover:bg-[var(--danger)]"
                  >
                    <X className="h-3.5 w-3.5" />
                  </button>
                </div>
              ))}
            </div>
          )}
        </section>

        {/* RIGHT 5 COLS: Card 1 NAS & Cloud Mounts + Card 2 Local Media */}
        <aside className="col-span-5 space-y-5">
          {/* Card 1: NAS & Cloud Drive Mounts */}
          <div className="surface-glass rounded-[18px] p-5">
            <div className="mb-3 flex items-center justify-between gap-2">
              <div className="flex items-center gap-2 text-[15px] font-bold">
                <HardDrive className="h-4 w-4 text-[var(--accent)]" />
                <span>NAS 与网盘挂载</span>
              </div>
              <div className="flex items-center gap-1.5">
                <button
                  type="button"
                  onClick={() => setMountFormOpen((v) => !v)}
                  className="btn-ui-subtle flex h-7.5 items-center gap-1 rounded-full px-2.5 text-[11.5px] font-semibold"
                >
                  <Plus className="h-3 w-3" />
                  <span>添加挂载</span>
                </button>
                <button
                  type="button"
                  onClick={onJumpSettingsAccounts}
                  className="btn-primary-ui h-7.5 rounded-full px-3 text-[11.5px] font-semibold"
                >
                  凭据管理
                </button>
              </div>
            </div>

            {mountFormOpen && (
              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  if (!mountName.trim() || !mountPath.trim()) return;
                  onAddMount({
                    name: mountName.trim(),
                    kind: 'alist',
                    path: mountPath.trim(),
                    count: '远程目录已挂载',
                  });
                  setMountName('');
                  setMountPath('');
                  setMountFormOpen(false);
                }}
                className="mb-3 space-y-2 rounded-[12px] bg-[var(--surface-subtle)] p-3"
              >
                <input
                  type="text"
                  value={mountName}
                  onChange={(e) => setMountName(e.target.value)}
                  placeholder="名称（如 AList 影音库）"
                  className="h-8.5 w-full rounded-[9px] border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-2.5 text-[12px] focus:border-[var(--accent)] focus:outline-none"
                />
                <input
                  type="text"
                  value={mountPath}
                  onChange={(e) => setMountPath(e.target.value)}
                  placeholder="https://alist.home.lan/dav"
                  className="font-tech h-8.5 w-full rounded-[9px] border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-2.5 text-[12px] focus:border-[var(--accent)] focus:outline-none"
                />
                <button
                  type="submit"
                  className="btn-primary-ui h-8 rounded-full px-4 text-[11.5px] font-semibold"
                >
                  确认挂载
                </button>
              </form>
            )}

            <div className="divide-y divide-[var(--hairline)]">
              {mounts.map((m) => (
                <div key={m.id} className="flex items-center justify-between gap-2 py-2.5 first:pt-0 last:pb-0">
                  <div className="min-w-0 flex-1">
                    <div className="flex items-center gap-2">
                      <span className="truncate text-[13px] font-semibold">{m.name}</span>
                      <span
                        className={`font-tech rounded-full px-1.5 py-0.5 text-[10px] font-semibold ${
                          m.ok ? 'bg-[var(--ok)]/16 text-[var(--ok)]' : 'bg-[var(--warn)]/16 text-[var(--warn)]'
                        }`}
                      >
                        {m.st}
                      </span>
                    </div>
                    <div className="font-tech mt-0.5 truncate text-[11px] text-[var(--ink-3)]">
                      {m.path}
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => onNotify(`正在浏览挂载目录：${m.name}`)}
                    className="btn-ui-subtle h-7.5 shrink-0 rounded-full px-3 text-[11.5px] font-semibold"
                  >
                    打开
                  </button>
                </div>
              ))}
            </div>
          </div>

          {/* Card 2: Local Media */}
          <div className="surface-glass rounded-[18px] p-5">
            <div className="mb-3 flex items-center justify-between gap-2">
              <div className="flex items-center gap-2 text-[15px] font-bold">
                <FolderOpen className="h-4 w-4 text-[var(--accent)]" />
                <span>本地媒体</span>
              </div>
              <div className="flex items-center gap-1.5">
                <button
                  type="button"
                  onClick={() => {
                    onAddLocalMedia('Dune.Part.Two.2024.2160p.UHD.BluRay.mkv');
                    onPlayTitle(titles[6] ?? titles[0], 1, '本地文件 · libmpv 直出');
                  }}
                  className="btn-primary-ui h-7.5 rounded-full px-3 text-[11.5px] font-semibold"
                >
                  选择本地视频
                </button>
                {localMedia.length > 0 && (
                  <button
                    type="button"
                    onClick={onClearLocalMedia}
                    className="btn-ui-subtle h-7.5 rounded-full px-2.5 text-[11.5px] text-[var(--ink-3)] hover:text-[var(--danger)]"
                  >
                    清空
                  </button>
                )}
              </div>
            </div>

            {localMedia.length === 0 ? (
              <div className="py-6 text-center text-[12px] text-[var(--ink-3)]">
                暂无最近播放的本地文件
              </div>
            ) : (
              <div className="divide-y divide-[var(--hairline)]">
                {localMedia.map((f) => (
                  <button
                    key={f.id}
                    type="button"
                    onClick={() => onPlayTitle(titles[6] ?? titles[0], 1, `本地直出 · ${f.name}`)}
                    className="flex w-full items-center justify-between gap-3 py-2.5 text-left transition-colors hover:bg-[var(--soft-fill)]"
                  >
                    <div className="flex min-w-0 flex-1 items-center gap-2.5">
                      <FileVideo className="h-4 w-4 shrink-0 text-[var(--accent)]" />
                      <div className="min-w-0">
                        <div className="truncate text-[12.5px] font-semibold">{f.name}</div>
                        <div className="font-tech truncate text-[10.5px] text-[var(--ink-3)]">
                          {f.size} · {f.codec} · {f.playedAt}
                        </div>
                      </div>
                    </div>
                    <Play className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                  </button>
                ))}
              </div>
            )}
          </div>
        </aside>
      </div>
    </div>
  );
}

/* ============================================================================
   DESKTOP RECORDS PAGE (1:1 RecordsPage.qml — Date-Grouped + Incognito Switch)
   ============================================================================ */
export function DesktopRecordsTab({ state }: { state: SharedIrisState }) {
  const {
    titles,
    watchRecords,
    playbackPrefs,
    onUpdatePlaybackPrefs,
    onDeleteWatchRecord,
    onClearWatchRecords,
    onOpenVodDetail,
    onPlayTitle,
    onNotify,
  } = state;

  const [query, setQuery] = useState('');
  const [confirmClear, setConfirmClear] = useState(false);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return watchRecords;
    return watchRecords.filter(
      (r) => r.title.toLowerCase().includes(q) || r.siteName.toLowerCase().includes(q)
    );
  }, [watchRecords, query]);

  const groups = useMemo(() => groupWatchRecordsByDate(filtered), [filtered]);

  return (
    <div className="px-10 pt-20 pb-12">
      <div className="mb-5 flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-[22px] font-bold tracking-[-0.02em]">
            观看记录 · {filtered.length}
          </h1>
          <p className="mt-0.5 text-[12.5px] text-[var(--ink-3)]">
            按日期自动归档，支持跨端进度断点续播与无痕播放模式
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          <div className="relative">
            <Search className="pointer-events-none absolute top-1/2 left-3 h-3.5 w-3.5 -translate-y-1/2 text-[var(--ink-3)]" />
            <input
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="筛选观看记录…"
              className="h-9 w-48 rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] pr-3 pl-9 text-[12.5px] focus:border-[var(--accent)] focus:outline-none"
            />
          </div>

          <div className="flex items-center gap-2 rounded-full border border-[var(--hairline)] bg-[var(--surface-elevated)] px-3.5 py-1.5 text-[12.5px] font-semibold">
            <EyeOff className="h-3.5 w-3.5 text-[var(--accent)]" />
            <span>无痕播放</span>
            <AppleSwitch
              checked={playbackPrefs.incognitoMode}
              onChange={(checked) => {
                onUpdatePlaybackPrefs({ incognitoMode: checked });
                onNotify(checked ? '已开启无痕播放：新播放记录不会写入历史' : '已关闭无痕播放');
              }}
              ariaLabel="无痕播放开关"
              size="sm"
            />
          </div>

          <button
            type="button"
            onClick={() => onNotify('已刷新本地观看记录')}
            className="btn-ui-subtle flex h-9 items-center gap-1.5 rounded-full px-3.5 text-[12.5px] font-semibold"
          >
            <RefreshCw className="h-3.5 w-3.5" />
            <span>刷新</span>
          </button>

          {watchRecords.length > 0 && (
            <button
              type="button"
              onClick={() => setConfirmClear(true)}
              className="h-9 rounded-full border border-[var(--danger)]/35 px-3.5 text-[12.5px] font-semibold text-[var(--danger)] hover:bg-[var(--danger)]/10"
            >
              清空记录
            </button>
          )}
        </div>
      </div>

      {playbackPrefs.incognitoMode && (
        <div className="mb-5 flex items-center gap-2.5 rounded-[14px] border border-[var(--accent)]/35 bg-[var(--accent-soft)] px-4 py-3 text-[13px]">
          <EyeOff className="h-4 w-4 shrink-0 text-[var(--accent)]" />
          <span>当前已开启无痕播放模式：本次会话内的新播放进度不会保存到本地观看历史。</span>
        </div>
      )}

      {groups.length === 0 ? (
        <div className="surface-glass rounded-[18px] py-20 text-center text-[14px] text-[var(--ink-3)]">
          暂无观看记录
        </div>
      ) : (
        <div className="space-y-6">
          {groups.map((grp) => (
            <section key={grp.label}>
              <div className="font-tech mb-2.5 text-[12.5px] font-bold tracking-[0.02em] text-[var(--ink-3)]">
                {grp.label} · {grp.items.length} 条
              </div>
              <div className="surface-glass divide-y divide-[var(--hairline)] overflow-hidden rounded-[18px]">
                {grp.items.map((rec) => {
                  const foundTitle = titles.find((t) => t.id === rec.titleId) ?? titles[0];
                  return (
                    <div
                      key={rec.id}
                      className="flex items-center justify-between gap-4 px-5 py-3.5 transition-colors hover:bg-[var(--soft-fill)]"
                    >
                      <div className="flex min-w-0 flex-1 items-center gap-4">
                        <div className="relative h-[60px] w-[104px] shrink-0 overflow-hidden rounded-[9px] bg-black">
                          <img
                            src={ART_URL[rec.bd]}
                            alt={rec.title}
                            referrerPolicy="no-referrer"
                            className="h-full w-full object-cover"
                          />
                          <div className="absolute right-1.5 bottom-1.5 left-1.5 h-[3px] overflow-hidden rounded-full bg-white/25">
                            <div
                              className="prism-progress h-full"
                              style={{ width: `${rec.progressPct}%` }}
                            />
                          </div>
                        </div>

                        <div className="min-w-0 flex-1">
                          <div className="truncate text-[14.5px] font-bold">{rec.title}</div>
                          <div className="font-tech mt-1 flex flex-wrap items-center gap-2 text-[12px] text-[var(--ink-3)]">
                            <span>
                              {rec.totalEpisodes > 1
                                ? `第 ${String(rec.episode).padStart(2, '0')} 集`
                                : '正片'}
                            </span>
                            <span>·</span>
                            <span>{rec.remainingText}</span>
                            <span>·</span>
                            <span>{rec.siteName}</span>
                            <span>·</span>
                            <span className="text-[var(--accent)]">{rec.progressPct}%</span>
                          </div>
                        </div>
                      </div>

                      <div className="flex shrink-0 items-center gap-2">
                        <button
                          type="button"
                          onClick={() => onOpenVodDetail(foundTitle)}
                          className="btn-ui-subtle h-8.5 rounded-full px-3.5 text-[12px] font-semibold"
                        >
                          详情
                        </button>
                        <button
                          type="button"
                          onClick={() => onPlayTitle(foundTitle, rec.episode)}
                          className="btn-primary-ui flex h-8.5 items-center gap-1.5 rounded-full px-4 text-[12px] font-semibold"
                        >
                          <Play className="h-3.5 w-3.5 fill-current" />
                          <span>继续播放</span>
                        </button>
                        <button
                          type="button"
                          onClick={() => onDeleteWatchRecord(rec.id)}
                          aria-label={`删除 ${rec.title} 记录`}
                          className="btn-ui-subtle flex h-8.5 w-8.5 items-center justify-center rounded-full text-[var(--ink-3)] hover:text-[var(--danger)]"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      </div>
                    </div>
                  );
                })}
              </div>
            </section>
          ))}
        </div>
      )}

      {/* Clear Confirmation Modal */}
      {confirmClear && (
        <div
          onClick={() => setConfirmClear(false)}
          className="animate-overlay-in absolute inset-0 z-50 flex items-center justify-center bg-black/55 backdrop-blur-xs"
        >
          <div
            onClick={(e) => e.stopPropagation()}
            className="surface-sheet w-[380px] rounded-[20px] p-6"
          >
            <h3 className="text-[16px] font-bold">确认清空全部观看记录？</h3>
            <p className="mt-1.5 text-[13px] text-[var(--ink-3)]">
              此操作将移除本地全部 {watchRecords.length} 条续播进度记录，且无法撤销。
            </p>
            <div className="mt-5 flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setConfirmClear(false)}
                className="btn-ui-subtle h-9 rounded-full px-4 text-[12.5px] font-semibold"
              >
                取消
              </button>
              <button
                type="button"
                onClick={() => {
                  onClearWatchRecords();
                  setConfirmClear(false);
                }}
                className="h-9 rounded-full bg-[var(--danger)] px-4 text-[12.5px] font-semibold text-white"
              >
                确认清空
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

/* ============================================================================
   DESKTOP CONNECT PAGE (1:1 ConnectPage.qml — DLNA + LAN Push QR)
   ============================================================================ */
export function DesktopConnectTab({ state }: { state: SharedIrisState }) {
  const { devices, lanOnline, lanUrl, onToggleLanServer, onRefreshDevices, onNotify } = state;
  const [showQr, setShowQr] = useState(true);

  const copyText = (txt: string, label: string) => {
    if (navigator.clipboard?.writeText) navigator.clipboard.writeText(txt).catch(() => {});
    onNotify(`已复制${label}：${txt}`);
  };

  return (
    <div className="px-10 pt-20 pb-12">
      <div className="mb-5 flex items-center justify-between gap-4">
        <div>
          <h1 className="text-[22px] font-bold tracking-[-0.02em]">局域网互联与投屏</h1>
          <p className="mt-0.5 text-[12.5px] text-[var(--ink-3)]">
            发现同一局域网内的 Irisoptic 终端与 DLNA 投屏设备，支持扫码双向推送配置
          </p>
        </div>
        <button
          type="button"
          onClick={onRefreshDevices}
          className="btn-ui-subtle flex h-9 items-center gap-1.5 rounded-full px-4 text-[12.5px] font-semibold"
        >
          <RefreshCw className="h-3.5 w-3.5" />
          <span>刷新设备</span>
        </button>
      </div>

      <div className="grid grid-cols-12 items-start gap-7">
        {/* LEFT 7 COLS: LAN Discovery & DLNA */}
        <section className="surface-glass col-span-7 rounded-[20px] p-6">
          <div className="mb-4 flex items-center justify-between">
            <div className="flex items-center gap-2 text-[15px] font-bold">
              <Wifi className="h-4 w-4 text-[var(--accent)]" />
              <span>局域网设备发现与 DLNA 投屏</span>
            </div>
            <span className="font-tech rounded-full bg-[var(--ok)]/16 px-2.5 py-0.5 text-[11px] font-semibold text-[var(--ok)]">
              已发现 {devices.length} 台
            </span>
          </div>

          <div className="divide-y divide-[var(--hairline)]">
            {devices.map((dev) => {
              const Icon =
                dev.kind === 'tv' ? Tv : dev.kind === 'phone' ? Smartphone : Monitor;
              return (
                <div
                  key={dev.id}
                  className="flex items-center justify-between gap-3 py-3.5 first:pt-1 last:pb-1"
                >
                  <div className="flex min-w-0 items-center gap-3">
                    <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-[12px] bg-[var(--soft-fill)] text-[var(--accent)]">
                      <Icon className="h-5 w-5" />
                    </div>
                    <div className="min-w-0">
                      <div className="flex items-center gap-2">
                        <span className="truncate text-[14px] font-bold">{dev.name}</span>
                        <span className="h-2 w-2 rounded-full bg-[var(--ok)]" />
                        <span className="text-[11px] font-semibold text-[var(--ok)]">在线</span>
                      </div>
                      <div className="font-tech mt-0.5 text-[11.5px] text-[var(--ink-3)]">
                        {dev.ip} · {dev.st}
                      </div>
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => copyText(`http://${dev.ip}`, dev.name)}
                    className="btn-ui-subtle flex h-8.5 shrink-0 items-center gap-1.5 rounded-full px-3.5 text-[12px] font-semibold"
                  >
                    <Copy className="h-3.5 w-3.5" />
                    <span>复制地址</span>
                  </button>
                </div>
              );
            })}
          </div>
        </section>

        {/* RIGHT 5 COLS: Local LAN Push Server */}
        <section className="surface-glass col-span-5 rounded-[20px] p-6">
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-2 text-[15px] font-bold">
              <Server className="h-4 w-4 text-[var(--accent)]" />
              <span>本机局域网推送服务</span>
            </div>
            <span
              className={`font-tech rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${
                lanOnline
                  ? 'bg-[var(--ok)]/16 text-[var(--ok)]'
                  : 'bg-[var(--soft-fill)] text-[var(--ink-3)]'
              }`}
            >
              {lanOnline ? 'LAN 在线' : '未启动'}
            </span>
          </div>

          <p className="mt-2 text-[12.5px] text-[var(--ink-3)]">
            开启后，同一 Wi-Fi 下的手机或电视扫码即可向本机推送多仓订阅、单集直链或网盘 Cookie。
          </p>

          <div className="mt-4 rounded-[12px] border border-[var(--hairline)] bg-[var(--surface-subtle)] px-3.5 py-2.5">
            <div className="text-[11px] text-[var(--ink-3)]">推送服务地址</div>
            <div className="font-tech mt-0.5 truncate text-[13px] font-semibold text-[var(--accent)]">
              {lanOnline ? lanUrl : '服务已暂停'}
            </div>
          </div>

          <div className="mt-4 flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={onToggleLanServer}
              className={
                lanOnline
                  ? 'btn-ui-subtle h-9 rounded-full px-4 text-[12.5px] font-semibold'
                  : 'btn-primary-ui h-9 rounded-full px-4 text-[12.5px] font-semibold'
              }
            >
              {lanOnline ? '停止服务' : '开启 LAN 服务'}
            </button>
            {lanOnline && (
              <>
                <button
                  type="button"
                  onClick={() => setShowQr((v) => !v)}
                  className="btn-ui-subtle flex h-9 items-center gap-1.5 rounded-full px-3.5 text-[12.5px] font-semibold"
                >
                  <QrCode className="h-3.5 w-3.5" />
                  <span>{showQr ? '收起二维码' : '扫码配对'}</span>
                </button>
                <button
                  type="button"
                  onClick={() => copyText(lanUrl, '本机推送地址')}
                  className="btn-ui-subtle flex h-9 items-center gap-1.5 rounded-full px-3.5 text-[12.5px] font-semibold"
                >
                  <Copy className="h-3.5 w-3.5" />
                  <span>复制地址</span>
                </button>
              </>
            )}
          </div>

          {lanOnline && showQr && (
            <div className="mt-5 flex flex-col items-center rounded-[16px] border border-[var(--hairline)] bg-[var(--surface-subtle)] p-4">
              <QrMatrix seedText={lanUrl} size={156} />
              <div className="mt-2.5 text-[12px] text-[var(--ink-2)]">
                使用手机 Irisoptic 或浏览器扫码配对
              </div>
            </div>
          )}
        </section>
      </div>
    </div>
  );
}

/* ============================================================================
   DESKTOP SETTINGS PAGE (1:1 SettingsPage.qml — 3 Underline Tabs)
   ============================================================================ */
export function DesktopSettingsTab({
  state,
  initialSubTab = 'general',
}: {
  state: SharedIrisState;
  initialSubTab?: 'general' | 'accounts' | 'runtime';
}) {
  const {
    theme,
    onSetTheme,
    homeRecommendMode,
    onSetHomeRecommendMode,
    playbackPrefs,
    onUpdatePlaybackPrefs,
    onOpenRepoModal,
  } = state;

  const [subTab, setSubTab] = useState<'general' | 'accounts' | 'runtime'>(initialSubTab);

  return (
    <div className="px-10 pt-20 pb-14">
      <div className="mb-4 flex items-center justify-between gap-4">
        <div>
          <h1 className="text-[22px] font-bold tracking-[-0.02em]">偏好设置</h1>
          <p className="mt-0.5 text-[12.5px] text-[var(--ink-3)]">
            统一管理桌面端外观、TMDB 影库、纯 JS 源包、9 大网盘凭证与 libmpv 硬件管线
          </p>
        </div>
        <button
          type="button"
          onClick={onOpenRepoModal}
          className="btn-primary-ui h-9.5 rounded-full px-4.5 text-[12.5px] font-semibold"
        >
          管理多仓与站源
        </button>
      </div>

      {/* 3 Underline Tabs (1:1 SettingsPage.qml) */}
      <div className="mb-6 flex items-center gap-7 border-b border-[var(--hairline)]">
        {(
          [
            { id: 'general', label: '常规与播放' },
            { id: 'accounts', label: '安全凭据与网盘' },
            { id: 'runtime', label: '运行环境' },
          ] as const
        ).map((t) => {
          const active = subTab === t.id;
          return (
            <button
              key={t.id}
              type="button"
              onClick={() => setSubTab(t.id)}
              className={`relative pb-3 text-[14px] font-semibold transition-colors ${
                active ? 'text-[var(--ink-1)]' : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
              }`}
            >
              {t.label}
              {active && (
                <span className="prism-underline absolute right-0 bottom-0 left-0 h-[2.5px]" />
              )}
            </button>
          );
        })}
      </div>

      {/* SUB-TAB 1: 常规与播放 */}
      {subTab === 'general' && (
        <div className="space-y-5">
          {/* Appearance + Home Recommend Source */}
          <div className="surface-glass grid grid-cols-2 gap-6 rounded-[18px] p-5">
            <div>
              <div className="text-[14px] font-bold">外观主题</div>
              <p className="mt-0.5 text-[12px] text-[var(--ink-3)]">
                深色影院沉浸黑或光学陶瓷浅色工作区
              </p>
              <div className="metal-well mt-3 inline-grid grid-cols-2 rounded-full p-1">
                <button
                  type="button"
                  onClick={() => onSetTheme('dark')}
                  className={`rounded-full px-4 py-1.5 text-[12.5px] font-semibold ${
                    theme === 'dark' ? 'metal-thumb' : 'text-[var(--ink-2)]'
                  }`}
                >
                  深色影院
                </button>
                <button
                  type="button"
                  onClick={() => onSetTheme('light')}
                  className={`rounded-full px-4 py-1.5 text-[12.5px] font-semibold ${
                    theme === 'light' ? 'metal-thumb' : 'text-[var(--ink-2)]'
                  }`}
                >
                  浅色陶瓷
                </button>
              </div>
            </div>

            <div>
              <div className="text-[14px] font-bold">默认推荐源（首页放映室）</div>
              <p className="mt-0.5 text-[12px] text-[var(--ink-3)]">
                控制首页是否拉取 TMDB 趋势、院线热映与高分典藏片单
              </p>
              <div className="metal-well mt-3 inline-grid grid-cols-2 rounded-full p-1">
                <button
                  type="button"
                  onClick={() => onSetHomeRecommendMode('tmdb')}
                  className={`rounded-full px-4 py-1.5 text-[12.5px] font-semibold ${
                    homeRecommendMode === 'tmdb' ? 'metal-thumb' : 'text-[var(--ink-2)]'
                  }`}
                >
                  TMDB 放映室
                </button>
                <button
                  type="button"
                  onClick={() => onSetHomeRecommendMode('off')}
                  className={`rounded-full px-4 py-1.5 text-[12.5px] font-semibold ${
                    homeRecommendMode === 'off' ? 'metal-thumb' : 'text-[var(--ink-2)]'
                  }`}
                >
                  关闭首页推荐
                </button>
              </div>
            </div>
          </div>

          <TmdbConfigSection state={state} />

          {/* Playback & Decode */}
          <div className="surface-glass rounded-[18px] p-5">
            <div className="mb-3 text-[14.5px] font-bold">播放与解码</div>
            <div className="divide-y divide-[var(--hairline)]">
              {[
                {
                  key: 'hwdec' as const,
                  title: '硬件解码加速 (D3D11VA / Vulkan)',
                  desc: '自动硬解 HEVC Main10 / AV1 4K 60fps 高码原盘流',
                },
                {
                  key: 'skipIntroOutro' as const,
                  title: '自动跳过片头片尾',
                  desc: '根据剧集标记与智能章节自动跳过片头与片尾字幕',
                },
                {
                  key: 'autoPlayNext' as const,
                  title: '播完自动连播下一集',
                  desc: '当前剧集结束前 15 秒预缓冲下一集首帧并无缝衔接',
                },
                {
                  key: 'autoFallbackLine' as const,
                  title: '线路卡顿自动测速回退',
                  desc: '播放持续缓冲超过阈值时自动切换至低延迟备用线路',
                },
                {
                  key: 'danmakuEnabled' as const,
                  title: '默认开启弹幕',
                  desc: '自动匹配弹弹play 剧集弹幕轨并叠加渲染',
                },
                {
                  key: 'incognitoMode' as const,
                  title: '无痕播放（不写入观看记录）',
                  desc: '开启后本次会话的新播放进度不会保存到本地观看历史',
                },
                {
                  key: 'nativeHdrOutput' as const,
                  title: 'Windows 原生 HDR10 输出',
                  desc: '通过 libmpv gpu-next 直接透传 HDR10 / PQ 色域至显示器',
                },
              ].map((row) => (
                <div key={row.key} className="flex items-center justify-between gap-4 py-3 first:pt-1 last:pb-1">
                  <div>
                    <div className="text-[13.5px] font-semibold">{row.title}</div>
                    <div className="text-[11.5px] text-[var(--ink-3)]">{row.desc}</div>
                  </div>
                  <AppleSwitch
                    checked={playbackPrefs[row.key]}
                    onChange={(next) => onUpdatePlaybackPrefs({ [row.key]: next })}
                    ariaLabel={row.title}
                  />
                </div>
              ))}
            </div>
          </div>

          <BackupRestoreSection state={state} />
        </div>
      )}

      {/* SUB-TAB 2: 安全凭据与网盘 */}
      {subTab === 'accounts' && (
        <div className="space-y-5">
          <SourcePackSection state={state} />
          <PanAccountsSection state={state} />
          <CredentialsMountsSection state={state} />
        </div>
      )}

      {/* SUB-TAB 3: 运行环境 */}
      {subTab === 'runtime' && (
        <div className="space-y-5">
          <AppUpdateSection state={state} />

          <div className="surface-glass rounded-[18px] p-5">
            <div className="mb-3 flex items-center gap-2 text-[14.5px] font-bold">
              <Shield className="h-4 w-4 text-[var(--accent)]" />
              <span>解码与运行环境</span>
            </div>
            <div className="divide-y divide-[var(--hairline)] text-[13px]">
              {[
                ['Rust 共享核心', 'iris-core v0.9.4 (UniFFI / C-ABI · Tokio 异步引擎)'],
                ['桌面渲染与播放内核', 'Qt 6.8 Quick / QML + libmpv 0.39 (gpu-next)'],
                ['平台运行时', 'Windows 11 x86_64 · Direct3D 11 硬件解码就绪'],
                ['原生 HDR 输出', playbackPrefs.nativeHdrOutput ? '已启用 (PQ / BT.2020 透传)' : '已关闭 (SDR 色调映射)'],
                ['Windows SMTC 集成', '已注册系统媒体传输控制与锁屏封面同步'],
              ].map(([k, v]) => (
                <div key={k} className="flex items-center justify-between gap-4 py-3 first:pt-1 last:pb-1">
                  <span className="font-semibold">{k}</span>
                  <span className="font-tech flex items-center gap-1.5 text-[12px] text-[var(--ink-2)]">
                    <Check className="h-3.5 w-3.5 text-[var(--ok)]" />
                    {v}
                  </span>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
