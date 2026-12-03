import { useEffect, useMemo, useState } from 'react';
import {
  Airplay,
  ArrowLeft,
  Bookmark,
  Check,
  Copy,
  Delete,
  EyeOff,
  FolderOpen,
  Keyboard,
  Layers,
  Loader2,
  Play,
  Plus,
  Radio,
  RefreshCw,
  Search,
  Server,
  Trash2,
  Tv,
  Wifi,
  X,
} from 'lucide-react';
import { ART_URL, LIVE_GROUPS, TV_SEARCH_KEYS } from '../../data/catalog';
import type { SharedIrisState } from '../../lib/appContext';
import {
  buildConcurrentSitePlans,
  sortSearchQueueGroups,
  type SubSiteResultItem,
} from '../../lib/tvboxLogic';
import { AppleSwitch, QrMatrix } from '../shared/AppleSwitch';
import { CrossfadeBackdrop } from '../shared/CrossfadeStage';
import {
  AppUpdateSection,
  BackupRestoreSection,
  CredentialsMountsSection,
  PanAccountsSection,
  SourcePackSection,
  TmdbConfigSection,
} from '../shared/SettingsModules';

/* ============================================================================
   TV LIVE TAB (7:5 Split + Digit-Zap + Custom Channel Modal)
   ============================================================================ */
export function TvLiveTab({ state }: { state: SharedIrisState }) {
  const {
    liveSources,
    activeLiveSourceId,
    onSelectLiveSource,
    liveChannels,
    onAddCustomChannel,
    onRemoveCustomChannel,
    onPlayChannel,
    onNotify,
  } = state;

  const [groupIdx, setGroupIdx] = useState<number>(0); // 0..3 standard, 4 = 自建直连
  const [selectedId, setSelectedId] = useState<string>(liveChannels[0]?.id ?? 'c1');
  const [zapDigits, setZapDigits] = useState('');
  const [customModalOpen, setCustomModalOpen] = useState(false);
  const [customName, setCustomName] = useState('');
  const [customUrl, setCustomUrl] = useState('');
  const [customProtocol, setCustomProtocol] = useState<'HLS' | 'FLV' | 'RTMP'>('HLS');

  const customChannels = useMemo(
    () => liveChannels.filter((c) => c.isCustom || c.g === 4),
    [liveChannels]
  );

  const visibleChannels = useMemo(() => {
    if (groupIdx === 4) return customChannels;
    return liveChannels.filter((c) => c.g === groupIdx && !c.isCustom);
  }, [liveChannels, customChannels, groupIdx]);

  const activeChannel = useMemo(
    () => liveChannels.find((c) => c.id === selectedId) ?? visibleChannels[0] ?? liveChannels[0],
    [liveChannels, visibleChannels, selectedId]
  );

  // Number-key zapping support for 10ft remote UX
  useEffect(() => {
    if (!zapDigits) return;
    const t = window.setTimeout(() => {
      const match = liveChannels.find((c) => c.no.endsWith(zapDigits) || c.no === zapDigits.padStart(3, '0'));
      if (match) {
        setSelectedId(match.id);
        setGroupIdx(match.isCustom ? 4 : match.g);
        onNotify(`数字切台：CH ${match.no} · ${match.name}`);
      }
      setZapDigits('');
    }, 900);
    return () => window.clearTimeout(t);
  }, [zapDigits, liveChannels, onNotify]);

  const handleCreateCustom = (e: React.FormEvent) => {
    e.preventDefault();
    if (!customName.trim() || !customUrl.trim()) return;
    onAddCustomChannel(customName.trim(), '自建直连', customUrl.trim(), customProtocol);
    setCustomName('');
    setCustomUrl('');
    setCustomModalOpen(false);
    setGroupIdx(4);
  };

  return (
    <div className="relative flex h-full w-full overflow-hidden">
      {activeChannel && (
        <CrossfadeBackdrop
          src={ART_URL[activeChannel.bd]}
          alt={activeChannel.name}
          ambientHue={activeChannel.ambientHue}
        />
      )}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 z-10"
        style={{
          background:
            'linear-gradient(90deg, rgba(8,9,14,0.88) 0%, rgba(8,9,14,0.52) 52%, rgba(8,9,14,0.94) 100%)',
        }}
      />

      <div className="relative z-20 grid h-full w-full grid-cols-12 gap-8 px-14 pt-6 pb-10">
        {/* Left 7 Cols: Live Cinema Hero */}
        <div className="col-span-7 flex flex-col justify-between py-2">
          {/* Top Live Source Switcher + Digit Zap */}
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap items-center gap-2">
              {liveSources.map((src) => {
                const active = src.id === activeLiveSourceId;
                return (
                  <button
                    key={src.id}
                    type="button"
                    onClick={() => onSelectLiveSource(src.id)}
                    className={`flex h-10 items-center gap-2 rounded-full px-4 text-[14px] font-semibold transition-colors ${
                      active ? 'bg-white text-[#090a0e]' : 'btn-cinema-frosted text-white/80 hover:text-white'
                    }`}
                  >
                    <Radio className="h-3.5 w-3.5" />
                    <span>{src.name}</span>
                    <span className="font-tech text-[11.5px] opacity-65">{src.channelCount}台</span>
                  </button>
                );
              })}
            </div>

            <div className="flex items-center gap-2">
              {zapDigits && (
                <div className="font-tech rounded-full border border-[#7ae2ec]/60 bg-black/75 px-4 py-1.5 text-[18px] font-bold text-[#7ae2ec]">
                  CH {zapDigits}
                </div>
              )}
              <button
                type="button"
                onClick={() => setZapDigits('016')}
                className="btn-cinema-frosted font-tech h-9 rounded-full px-3.5 text-[12.5px] text-white/75"
              >
                数字切台 016
              </button>
            </div>
          </div>

          {/* Center-Bottom Channel Telemetry & Actions */}
          {activeChannel && (
            <div className="pb-4">
              <div className="flex items-center gap-3 text-[15px] font-semibold">
                <span className="inline-flex items-center gap-2 rounded-full bg-[#34d399]/18 px-3.5 py-1 text-[#34d399]">
                  <span className="h-2 w-2 animate-pulse rounded-full bg-[#34d399]" />
                  CH {activeChannel.no} · 正在直播
                </span>
                <span className="font-tech rounded-full border border-white/22 bg-white/10 px-3 py-1 text-[13px] text-white/90">
                  {activeChannel.q} · {activeChannel.protocol ?? 'HLS'}
                </span>
              </div>

              <h1 className="font-cinema-title mt-4 text-[54px] leading-[1.08] font-bold tracking-[-0.03em] text-white">
                {activeChannel.name}
              </h1>

              <div className="mt-4 max-w-2xl space-y-2 rounded-[18px] border border-white/14 bg-black/45 p-5 backdrop-blur-xl">
                <div className="flex items-center justify-between text-[16px]">
                  <span className="text-white/60">正在播出</span>
                  <span className="font-bold text-white">{activeChannel.now}</span>
                </div>
                <div className="h-1.5 w-full overflow-hidden rounded-full bg-white/15">
                  <div
                    className="prism-progress h-full"
                    style={{ width: `${Math.round(activeChannel.pct * 100)}%` }}
                  />
                </div>
                <div className="flex items-center justify-between text-[14px] text-white/65">
                  <span>下档预告：{activeChannel.next}</span>
                  <span className="font-tech">{activeChannel.lines[0]}</span>
                </div>
              </div>

              <div className="mt-6 flex flex-wrap items-center gap-3.5">
                <button
                  type="button"
                  onClick={() => onPlayChannel(activeChannel)}
                  className="prism-focus-cta flex h-13 items-center gap-2.5 rounded-full px-8 text-[17px] font-bold"
                >
                  <Play className="h-5 w-5 fill-current" />
                  <span>全屏沉浸观看</span>
                </button>
                <button
                  type="button"
                  onClick={() => onNotify('已刷新直播 EPG 节目单与测速线路')}
                  className="btn-cinema-frosted flex h-13 items-center gap-2 rounded-full px-6 text-[15.5px] font-semibold"
                >
                  <RefreshCw className="h-4.5 w-4.5" />
                  <span>刷新频道</span>
                </button>
                <button
                  type="button"
                  onClick={() => setCustomModalOpen(true)}
                  className="btn-cinema-frosted flex h-13 items-center gap-2 rounded-full px-6 text-[15.5px] font-semibold"
                >
                  <Plus className="h-4.5 w-4.5" />
                  <span>自定义频道</span>
                </button>
              </div>
            </div>
          )}
        </div>

        {/* Right 5 Cols: Smoked Glass EPG Channel Panel */}
        <div className="surface-cinema-glass col-span-5 flex flex-col overflow-hidden rounded-[22px] p-5">
          <div className="mb-4 flex flex-wrap items-center gap-1.5">
            {[...LIVE_GROUPS, '自建直连'].map((grp, idx) => {
              const active = groupIdx === idx;
              return (
                <button
                  key={grp}
                  type="button"
                  onClick={() => setGroupIdx(idx)}
                  className={`h-9.5 rounded-full px-4 text-[13.5px] font-semibold transition-colors ${
                    active ? 'bg-white text-[#090a0e]' : 'bg-white/8 text-white/75 hover:bg-white/14'
                  }`}
                >
                  {grp}
                  {idx === 4 && customChannels.length > 0 ? ` (${customChannels.length})` : ''}
                </button>
              );
            })}
          </div>

          <div className="thin-scrollbar flex-1 space-y-2 overflow-y-auto pr-1">
            {visibleChannels.length === 0 ? (
              <div className="flex h-full flex-col items-center justify-center py-12 text-center text-white/55">
                <Tv className="h-10 w-10 opacity-50" />
                <div className="mt-3 text-[15px] font-semibold">暂无自建直连频道</div>
                <button
                  type="button"
                  onClick={() => setCustomModalOpen(true)}
                  className="btn-cinema-frosted mt-4 h-10 rounded-full px-5 text-[13.5px] font-semibold text-white"
                >
                  + 添加直连频道
                </button>
              </div>
            ) : (
              visibleChannels.map((ch) => {
                const active = ch.id === activeChannel?.id;
                return (
                  <div
                    key={ch.id}
                    className={`flex items-center justify-between gap-3 rounded-[16px] px-4 py-3.5 transition-all ${
                      active
                        ? 'prism-focus-card bg-white/18 text-white'
                        : 'bg-white/[0.04] text-white/82 hover:bg-white/10'
                    }`}
                  >
                    <button
                      type="button"
                      onClick={() => setSelectedId(ch.id)}
                      onDoubleClick={() => onPlayChannel(ch)}
                      className="flex min-w-0 flex-1 items-center gap-3.5 text-left"
                    >
                      <span className="font-tech w-10 shrink-0 text-[15px] font-bold text-[#7ae2ec]">
                        {ch.no}
                      </span>
                      <div className="min-w-0 flex-1">
                        <div className="flex items-center gap-2">
                          <span className="truncate text-[16px] font-bold">{ch.name}</span>
                          <span className="font-tech rounded bg-white/12 px-1.5 py-0.5 text-[10.5px]">
                            {ch.q}
                          </span>
                        </div>
                        <div className="mt-0.5 truncate text-[13px] text-white/60">
                          {ch.now} · {ch.next}
                        </div>
                      </div>
                    </button>

                    <div className="flex shrink-0 items-center gap-2">
                      {ch.isCustom && (
                        <button
                          type="button"
                          onClick={() => onRemoveCustomChannel(ch.id)}
                          aria-label={`删除 ${ch.name}`}
                          className="flex h-9 w-9 items-center justify-center rounded-full bg-white/10 text-white/75 hover:bg-red-500/30 hover:text-white"
                        >
                          <Trash2 className="h-4 w-4" />
                        </button>
                      )}
                      <button
                        type="button"
                        onClick={() => onPlayChannel(ch)}
                        aria-label={`播放 ${ch.name}`}
                        className="flex h-9 w-9 items-center justify-center rounded-full bg-white text-[#090a0e]"
                      >
                        <Play className="ml-0.5 h-4 w-4 fill-current" />
                      </button>
                    </div>
                  </div>
                );
              })
            )}
          </div>
        </div>
      </div>

      {/* Add Custom Channel Modal */}
      {customModalOpen && (
        <div
          onClick={() => setCustomModalOpen(false)}
          className="animate-overlay-in absolute inset-0 z-50 flex items-center justify-center bg-black/68 backdrop-blur-sm"
        >
          <form
            onSubmit={handleCreateCustom}
            onClick={(e) => e.stopPropagation()}
            className="surface-player-dock w-[540px] space-y-4 rounded-[22px] border border-white/16 p-6 text-white"
          >
            <div className="flex items-center justify-between">
              <h3 className="text-[20px] font-bold">添加自定义直播频道</h3>
              <button
                type="button"
                onClick={() => setCustomModalOpen(false)}
                className="btn-cinema-frosted flex h-9 w-9 items-center justify-center rounded-full"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <div>
              <label className="mb-1 block text-[13px] text-white/65">频道名称</label>
              <input
                type="text"
                value={customName}
                onChange={(e) => setCustomName(e.target.value)}
                placeholder="例如：家庭书房组播 4K"
                className="h-11 w-full rounded-[12px] border border-white/18 bg-black/45 px-4 text-[14.5px] text-white focus:border-[#7ae2ec] focus:outline-none"
              />
            </div>
            <div>
              <label className="mb-1 block text-[13px] text-white/65">直连流地址（HLS / FLV / RTMP）</label>
              <input
                type="text"
                value={customUrl}
                onChange={(e) => setCustomUrl(e.target.value)}
                placeholder="http://192.168.1.1:4022/rtp/239.0.0.1:5140"
                className="font-tech h-11 w-full rounded-[12px] border border-white/18 bg-black/45 px-4 text-[13.5px] text-white focus:border-[#7ae2ec] focus:outline-none"
              />
            </div>
            <div className="flex items-center gap-2">
              {(['HLS', 'FLV', 'RTMP'] as const).map((proto) => (
                <button
                  key={proto}
                  type="button"
                  onClick={() => setCustomProtocol(proto)}
                  className={`font-tech h-9 rounded-full px-4 text-[13px] font-semibold ${
                    customProtocol === proto ? 'bg-white text-[#090a0e]' : 'btn-cinema-frosted'
                  }`}
                >
                  {proto}
                </button>
              ))}
            </div>
            <div className="flex justify-end gap-3 pt-2">
              <button
                type="button"
                onClick={() => setCustomModalOpen(false)}
                className="btn-cinema-frosted h-11 rounded-full px-6 text-[14.5px] font-semibold"
              >
                取消
              </button>
              <button
                type="submit"
                className="prism-focus-cta h-11 rounded-full px-7 text-[14.5px] font-bold"
              >
                保存并加入自建分组
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}

/* ============================================================================
   TV LIBRARY TAB (6-Col Grid + 管理移出 Toggle + Local Video)
   ============================================================================ */
export function TvLibraryTab({ state }: { state: SharedIrisState }) {
  const {
    theme,
    titles,
    favorites,
    onToggleFavorite,
    onOpenTmdbDetail,
    onAddLocalMedia,
    onPlayTitle,
    onNotify,
  } = state;
  const isDark = theme === 'dark';
  const [manageMode, setManageMode] = useState(false);

  const favTitles = useMemo(
    () => titles.filter((t) => favorites.has(t.id)),
    [titles, favorites]
  );

  return (
    <div className="thin-scrollbar h-full overflow-y-auto px-14 pt-6 pb-14">
      <div className="mb-6 flex items-center justify-between gap-4">
        <div>
          <h1 className={`text-[30px] font-bold tracking-[-0.025em] ${isDark ? 'text-white' : 'text-[var(--ink-1)]'}`}>
            收藏片单{' '}
            <span className={`font-tech text-[18px] font-normal ${isDark ? 'text-white/55' : 'text-[var(--ink-3)]'}`}>
              · {favTitles.length} 部
            </span>
          </h1>
          <p className={`mt-1 text-[14.5px] ${isDark ? 'text-white/60' : 'text-[var(--ink-3)]'}`}>
            跨设备同步的个人片单，点击海报进入完整 TMDB 影片档案或并发检索片源
          </p>
        </div>

        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={() => {
              onAddLocalMedia('USB_Drive_4K_Sample.mkv');
              onPlayTitle(titles[0], 1, '本地存储 · ExoPlayer 硬解');
            }}
            className={`flex h-11 items-center gap-2 rounded-full px-5 text-[14.5px] font-semibold ${
              isDark ? 'btn-cinema-frosted text-white' : 'btn-ui-subtle text-[var(--ink-1)]'
            }`}
          >
            <FolderOpen className={`h-4.5 w-4.5 ${isDark ? 'text-[#7ae2ec]' : 'text-[var(--accent)]'}`} />
            <span>打开本地视频</span>
          </button>
          <button
            type="button"
            onClick={() => {
              setManageMode((v) => !v);
              onNotify(manageMode ? '已退出片单管理模式' : '已开启片单移出管理模式');
            }}
            className={`flex h-11 items-center gap-2 rounded-full px-5 text-[14.5px] font-semibold transition-colors ${
              manageMode
                ? 'bg-red-500 text-white'
                : isDark
                  ? 'btn-cinema-frosted text-white'
                  : 'btn-ui-subtle text-[var(--ink-1)]'
            }`}
          >
            <Bookmark className="h-4 w-4" />
            <span>{manageMode ? '完成管理' : '管理移出'}</span>
          </button>
        </div>
      </div>

      {favTitles.length === 0 ? (
        <div
          className={`flex flex-col items-center justify-center rounded-[22px] py-20 text-center ${
            isDark ? 'surface-cinema-glass' : 'surface-glass'
          }`}
        >
          <Bookmark className={`h-12 w-12 ${isDark ? 'text-white/35' : 'text-[var(--ink-3)]'}`} />
          <div className={`mt-4 text-[18px] font-bold ${isDark ? 'text-white' : 'text-[var(--ink-1)]'}`}>
            片单空空如也
          </div>
          <p className={`mt-1 text-[14px] ${isDark ? 'text-white/60' : 'text-[var(--ink-3)]'}`}>
            在放映室或追剧频道收藏喜爱的影片即可在此展示
          </p>
        </div>
      ) : (
        <div className="grid grid-cols-6 gap-5">
          {favTitles.map((item) => (
            <div key={item.id} className="group relative">
              <button
                type="button"
                onClick={() => (manageMode ? onToggleFavorite(item.id) : onOpenTmdbDetail(item))}
                className="w-full text-left"
              >
                <div
                  className={`relative aspect-[2/3] overflow-hidden rounded-[16px] border transition-all group-hover:scale-[1.03] ${
                    isDark
                      ? 'border-white/14 bg-white/5 group-hover:border-[#7ae2ec]'
                      : 'border-[var(--hairline)] bg-[var(--surface-subtle)] shadow-xs group-hover:border-[var(--accent)]'
                  }`}
                >
                  <img
                    src={ART_URL[item.po]}
                    alt={item.t}
                    referrerPolicy="no-referrer"
                    className="h-full w-full object-cover"
                  />
                  <span className="font-tech absolute top-2.5 right-2.5 rounded-full bg-black/75 px-2 py-0.5 text-[12px] font-bold text-[#7ae2ec]">
                    {item.score}
                  </span>
                  {manageMode && (
                    <span className="absolute top-2.5 left-2.5 flex h-8 w-8 items-center justify-center rounded-full bg-red-500 text-white shadow-lg">
                      <X className="h-4.5 w-4.5" />
                    </span>
                  )}
                </div>
                <div className={`mt-2.5 truncate text-[15.5px] font-bold ${isDark ? 'text-white' : 'text-[var(--ink-1)]'}`}>
                  {item.t}
                </div>
                <div className={`font-tech mt-0.5 truncate text-[12.5px] ${isDark ? 'text-white/55' : 'text-[var(--ink-3)]'}`}>
                  {item.year} · {item.type} · {item.q}
                </div>
              </button>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

/* ============================================================================
   TV RECORDS TAB (Header + 清空全部 + 144×80 Glass Rows + 续播/删除)
   ============================================================================ */
export function TvRecordsTab({ state }: { state: SharedIrisState }) {
  const {
    theme,
    titles,
    watchRecords,
    playbackPrefs,
    onDeleteWatchRecord,
    onClearWatchRecords,
    onPlayTitle,
  } = state;
  const isDark = theme === 'dark';

  return (
    <div className="thin-scrollbar h-full overflow-y-auto px-14 pt-6 pb-14">
      <div className="mb-6 flex items-center justify-between gap-4">
        <div>
          <div className="flex items-center gap-3">
            <h1 className={`text-[30px] font-bold tracking-[-0.025em] ${isDark ? 'text-white' : 'text-[var(--ink-1)]'}`}>
              观看记录{' '}
              <span className={`font-tech text-[18px] font-normal ${isDark ? 'text-white/55' : 'text-[var(--ink-3)]'}`}>
                · {watchRecords.length} 条
              </span>
            </h1>
            {playbackPrefs.incognitoMode && (
              <span className="inline-flex items-center gap-1.5 rounded-full bg-[#fbbf24]/20 px-3 py-1 text-[13px] font-semibold text-[#d97706] dark:text-[#fbbf24]">
                <EyeOff className="h-3.5 w-3.5" />
                无痕播放已开启
              </span>
            )}
          </div>
          <p className={`mt-1 text-[14.5px] ${isDark ? 'text-white/60' : 'text-[var(--ink-3)]'}`}>
            自动记录精确断点与站源线路，一键无缝续播
          </p>
        </div>

        {watchRecords.length > 0 && (
          <button
            type="button"
            onClick={onClearWatchRecords}
            className={`flex h-11 items-center gap-2 rounded-full px-5 text-[14.5px] font-semibold ${
              isDark
                ? 'btn-cinema-frosted text-white hover:bg-red-500/30'
                : 'border border-[var(--danger)]/35 bg-[var(--surface-elevated)] text-[var(--danger)] hover:bg-[var(--danger)]/10'
            }`}
          >
            <Trash2 className="h-4 w-4" />
            <span>清空全部</span>
          </button>
        )}
      </div>

      {watchRecords.length === 0 ? (
        <div
          className={`flex flex-col items-center justify-center rounded-[22px] py-20 text-center ${
            isDark ? 'surface-cinema-glass' : 'surface-glass'
          }`}
        >
          <div className={`text-[18px] font-bold ${isDark ? 'text-white' : 'text-[var(--ink-1)]'}`}>
            暂无观看记录
          </div>
          <p className={`mt-1 text-[14px] ${isDark ? 'text-white/60' : 'text-[var(--ink-3)]'}`}>
            播放任意点播影片后将自动生成续播断点
          </p>
        </div>
      ) : (
        <div className="space-y-3">
          {watchRecords.map((rec) => {
            const title = titles.find((t) => t.id === rec.titleId) ?? titles[0];
            return (
              <div
                key={rec.id}
                className={`flex items-center justify-between gap-6 rounded-[18px] p-4 transition-colors ${
                  isDark
                    ? 'surface-cinema-glass hover:bg-white/10'
                    : 'surface-glass hover:bg-[var(--surface-subtle)]'
                }`}
              >
                <div className="flex min-w-0 flex-1 items-center gap-5">
                  <div
                    className={`relative h-[80px] w-[144px] shrink-0 overflow-hidden rounded-[12px] border bg-black ${
                      isDark ? 'border-white/14' : 'border-[var(--hairline)]'
                    }`}
                  >
                    <img
                      src={ART_URL[rec.bd]}
                      alt={rec.title}
                      referrerPolicy="no-referrer"
                      className="h-full w-full object-cover"
                    />
                    <div className="absolute right-0 bottom-0 left-0 h-1 bg-white/20">
                      <div
                        className="prism-progress h-full"
                        style={{ width: `${Math.round(rec.progressPct * 100)}%` }}
                      />
                    </div>
                  </div>

                  <div className="min-w-0 flex-1">
                    <div className="flex items-center gap-3">
                      <span className={`truncate text-[18px] font-bold ${isDark ? 'text-white' : 'text-[var(--ink-1)]'}`}>
                        {rec.title}
                      </span>
                      <span
                        className={`font-tech rounded-full px-2.5 py-0.5 text-[12px] ${
                          isDark
                            ? 'bg-white/12 text-[#7ae2ec]'
                            : 'bg-[var(--accent-soft)] text-[var(--accent)]'
                        }`}
                      >
                        {rec.totalEpisodes > 1 ? `第 ${String(rec.episode).padStart(2, '0')} 集` : '院线正片'}
                      </span>
                    </div>
                    <div className={`mt-1 flex flex-wrap items-center gap-3 text-[13.5px] ${isDark ? 'text-white/62' : 'text-[var(--ink-3)]'}`}>
                      <span>{rec.siteName}</span>
                      <span>·</span>
                      <span>{rec.remainingText}</span>
                      <span>·</span>
                      <span className="font-tech">{rec.dayBucket}</span>
                    </div>
                  </div>
                </div>

                <div className="flex shrink-0 items-center gap-2.5">
                  <button
                    type="button"
                    onClick={() => onPlayTitle(title, rec.episode, rec.siteName)}
                    className={`flex h-11 items-center gap-2 rounded-full px-6 text-[14.5px] font-bold ${
                      isDark ? 'prism-focus-cta' : 'btn-primary-ui'
                    }`}
                  >
                    <Play className="h-4 w-4 fill-current" />
                    <span>续播</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => onDeleteWatchRecord(rec.id)}
                    className={`flex h-11 items-center gap-1.5 rounded-full px-4 text-[14px] font-semibold ${
                      isDark
                        ? 'btn-cinema-frosted text-white/80 hover:text-white'
                        : 'btn-ui-subtle text-[var(--ink-2)] hover:text-[var(--danger)]'
                    }`}
                  >
                    <Trash2 className="h-4 w-4" />
                    <span>删除</span>
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}

/* ============================================================================
   TV CONNECT TAB (5:7 Split — Left QR + URL, Right Online DLNA Devices)
   ============================================================================ */
export function TvConnectTab({ state }: { state: SharedIrisState }) {
  const { theme, devices, lanOnline, lanUrl, onToggleLanServer, onRefreshDevices, onNotify } = state;
  const isDark = theme === 'dark';
  const [copied, setCopied] = useState(false);

  const handleCopy = () => {
    setCopied(true);
    onNotify(`已复制推送地址：${lanUrl}`);
    window.setTimeout(() => setCopied(false), 1800);
  };

  return (
    <div className="grid h-full grid-cols-12 gap-8 px-14 pt-6 pb-12">
      {/* Left 5 Cols: Vector QR & LAN Config Push */}
      <div
        className={`col-span-5 flex flex-col items-center justify-center rounded-[24px] p-8 text-center ${
          isDark ? 'surface-cinema-glass' : 'surface-glass'
        }`}
      >
        <div
          className={`mb-4 flex items-center gap-2 rounded-full px-4 py-1.5 text-[13.5px] font-semibold ${
            isDark ? 'bg-white/10 text-white' : 'bg-[var(--surface-subtle)] text-[var(--ink-1)]'
          }`}
        >
          <span className={`h-2.5 w-2.5 rounded-full ${lanOnline ? 'bg-[#34d399]' : 'bg-[var(--ink-3)]/40'}`} />
          <span>{lanOnline ? '局域网推送服务运行中' : '局域网服务已暂停'}</span>
        </div>

        <QrMatrix seedText={lanUrl} size={220} />

        <h2 className={`mt-6 text-[22px] font-bold ${isDark ? 'text-white' : 'text-[var(--ink-1)]'}`}>
          手机扫码推送配置与片源
        </h2>
        <p className={`mt-1.5 max-w-sm text-[14px] ${isDark ? 'text-white/65' : 'text-[var(--ink-3)]'}`}>
          确保手机与电视处于同一 Wi-Fi，扫码即可向电视推送多仓 JSON、搜索关键词及网盘 Cookie
        </p>

        <div
          className={`font-tech mt-4 rounded-full border px-5 py-2 text-[15px] font-semibold ${
            isDark
              ? 'border-white/16 bg-black/45 text-[#7ae2ec]'
              : 'border-[var(--hairline)] bg-[var(--surface-subtle)] text-[var(--accent)]'
          }`}
        >
          {lanUrl}
        </div>

        <div className="mt-6 flex items-center gap-3">
          <button
            type="button"
            onClick={onToggleLanServer}
            className={`flex h-11 items-center gap-2 rounded-full px-5 text-[14.5px] font-semibold ${
              isDark ? 'btn-cinema-frosted text-white' : 'btn-ui-subtle text-[var(--ink-1)]'
            }`}
          >
            <RefreshCw className="h-4 w-4" />
            <span>{lanOnline ? '刷新地址' : '开启服务'}</span>
          </button>
          <button
            type="button"
            onClick={handleCopy}
            className={`flex h-11 items-center gap-2 rounded-full px-6 text-[14.5px] font-bold ${
              isDark ? 'prism-focus-cta' : 'btn-primary-ui'
            }`}
          >
            {copied ? <Check className="h-4 w-4" /> : <Copy className="h-4 w-4" />}
            <span>{copied ? '已复制' : '复制地址'}</span>
          </button>
        </div>
      </div>

      {/* Right 7 Cols: LAN Online Terminals & DLNA */}
      <div
        className={`col-span-7 flex flex-col overflow-hidden rounded-[24px] p-7 ${
          isDark ? 'surface-cinema-glass' : 'surface-glass'
        }`}
      >
        <div className="mb-5 flex items-center justify-between">
          <div>
            <h2 className={`text-[22px] font-bold ${isDark ? 'text-white' : 'text-[var(--ink-1)]'}`}>
              局域网在线终端{' '}
              <span className={`font-tech text-[16px] font-normal ${isDark ? 'text-[#7ae2ec]' : 'text-[var(--accent)]'}`}>
                · {devices.length}
              </span>
            </h2>
            <p className={`mt-1 text-[13.5px] ${isDark ? 'text-white/60' : 'text-[var(--ink-3)]'}`}>
              自动发现同一网段内的 Irisoptic 桌面/手机端及 DLNA 播放设备
            </p>
          </div>
          <button
            type="button"
            onClick={onRefreshDevices}
            className={`flex h-11 items-center gap-2 rounded-full px-5 text-[14.5px] font-semibold ${
              isDark ? 'btn-cinema-frosted text-white' : 'btn-ui-subtle text-[var(--ink-1)]'
            }`}
          >
            <RefreshCw className="h-4 w-4" />
            <span>刷新设备</span>
          </button>
        </div>

        <div className="thin-scrollbar flex-1 space-y-3 overflow-y-auto pr-1">
          {devices.map((dev) => (
            <div
              key={dev.id}
              className={`flex items-center justify-between gap-4 rounded-[18px] border px-5 py-4 ${
                isDark
                  ? 'border-white/12 bg-white/[0.04]'
                  : 'border-[var(--hairline)] bg-[var(--surface-subtle)]/75'
              }`}
            >
              <div className="flex min-w-0 items-center gap-4">
                <div
                  className={`flex h-12 w-12 shrink-0 items-center justify-center rounded-full ${
                    isDark
                      ? 'bg-white/10 text-[#7ae2ec]'
                      : 'bg-[var(--accent-soft)] text-[var(--accent)]'
                  }`}
                >
                  {dev.kind === 'cast' ? <Airplay className="h-5 w-5" /> : <Wifi className="h-5 w-5" />}
                </div>
                <div className="min-w-0">
                  <div className={`truncate text-[16.5px] font-bold ${isDark ? 'text-white' : 'text-[var(--ink-1)]'}`}>
                    {dev.name}
                  </div>
                  <div className={`font-tech mt-0.5 text-[13px] ${isDark ? 'text-white/60' : 'text-[var(--ink-3)]'}`}>
                    {dev.ip} · {dev.st}
                  </div>
                </div>
              </div>
              <button
                type="button"
                onClick={() => onNotify(`已与 ${dev.name} 建立局域网投屏与配置同步通道`)}
                className={`h-10 shrink-0 rounded-full px-5 text-[13.5px] font-semibold ${
                  isDark ? 'btn-cinema-frosted text-white' : 'btn-ui-subtle text-[var(--ink-1)]'
                }`}
              >
                配对推送
              </button>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}

/* ============================================================================
   TV SEARCH SCREEN (36-key OSK <-> Sorted Sub-Site Queue + 5-col Results)
   ============================================================================ */
export function TvSearchScreen({
  state,
  initialQuery = '',
  onBack,
}: {
  state: SharedIrisState;
  initialQuery?: string;
  onBack: () => void;
}) {
  const {
    theme,
    titles,
    sites,
    searchHistory,
    onAddSearchHistory,
    onRemoveSearchHistory,
    onClearSearchHistory,
    onOpenVodDetail,
    lanUrl,
  } = state;
  const isDark = theme === 'dark';

  const [inputQuery, setInputQuery] = useState(initialQuery);
  const [activeQuery, setActiveQuery] = useState(initialQuery);
  const [leftMode, setLeftMode] = useState<'osk' | 'queue'>(initialQuery ? 'queue' : 'osk');
  const [selectedSiteId, setSelectedSiteId] = useState<string>('all');
  const [resolvedIds, setResolvedIds] = useState<Set<string>>(() => new Set());
  const [runSeed, setRunSeed] = useState(0);

  const plans = useMemo(
    () => (activeQuery.trim() ? buildConcurrentSitePlans(activeQuery, null, titles, sites) : []),
    [activeQuery, titles, sites]
  );

  useEffect(() => {
    if (!activeQuery.trim()) {
      setResolvedIds(new Set());
      return;
    }
    setResolvedIds(new Set());
    const timers: number[] = [];
    plans.forEach((p) => {
      const id = window.setTimeout(() => {
        setResolvedIds((prev) => {
          const next = new Set(prev);
          next.add(p.siteId);
          return next;
        });
      }, p.delayMs);
      timers.push(id);
    });
    return () => timers.forEach((t) => window.clearTimeout(t));
  }, [activeQuery, plans, runSeed]);

  const sortedPlans = useMemo(
    () => sortSearchQueueGroups(plans, resolvedIds),
    [plans, resolvedIds]
  );

  const visibleResults: SubSiteResultItem[] = useMemo(() => {
    const out: SubSiteResultItem[] = [];
    for (const p of sortedPlans) {
      if (!resolvedIds.has(p.siteId)) continue;
      if (selectedSiteId !== 'all' && p.siteId !== selectedSiteId) continue;
      out.push(...p.results);
    }
    return out;
  }, [sortedPlans, resolvedIds, selectedSiteId]);

  const progressPct = plans.length > 0 ? Math.round((resolvedIds.size / plans.length) * 100) : 0;

  const triggerSearch = (q: string) => {
    const trimmed = q.trim();
    if (!trimmed) return;
    setInputQuery(trimmed);
    setActiveQuery(trimmed);
    setSelectedSiteId('all');
    setLeftMode('queue');
    setRunSeed((n) => n + 1);
    onAddSearchHistory(trimmed);
  };

  const panelClass = isDark ? 'surface-cinema-glass' : 'surface-glass';
  const btnSubtle = isDark ? 'btn-cinema-frosted text-white' : 'btn-ui-subtle text-[var(--ink-1)]';
  const btnPrimary = isDark ? 'prism-focus-cta' : 'btn-primary-ui';

  return (
    <div
      className={`flex h-full flex-col overflow-hidden px-14 pt-4 pb-10 ${
        isDark ? 'text-white' : 'text-[var(--ink-1)]'
      }`}
    >
      {/* Top Glass Query Bar */}
      <div className="flex items-center gap-3">
        <button
          type="button"
          onClick={onBack}
          className={`${btnSubtle} flex h-12 shrink-0 items-center gap-2 rounded-full px-5 text-[15px] font-semibold`}
        >
          <ArrowLeft className="h-4.5 w-4.5" />
          <span>返回</span>
        </button>

        <form
          onSubmit={(e) => {
            e.preventDefault();
            triggerSearch(inputQuery);
          }}
          className={`${panelClass} flex h-12 flex-1 items-center gap-3 rounded-full px-5`}
        >
          <Search className={`h-4.5 w-4.5 ${isDark ? 'text-[#7ae2ec]' : 'text-[var(--accent)]'}`} />
          <input
            type="text"
            value={inputQuery}
            onChange={(e) => setInputQuery(e.target.value)}
            placeholder="输入片名或拼音首字母（如 MCJJ / JZGCZ / 繁花）并发检索多子站"
            className={`min-w-0 flex-1 bg-transparent text-[15.5px] focus:outline-none ${
              isDark ? 'text-white placeholder:text-white/45' : 'text-[var(--ink-1)] placeholder:text-[var(--ink-3)]'
            }`}
          />
          {inputQuery && (
            <button
              type="button"
              onClick={() => {
                setInputQuery('');
                setActiveQuery('');
              }}
              className={`text-[13px] ${isDark ? 'text-white/60 hover:text-white' : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'}`}
            >
              清空
            </button>
          )}
        </form>

        <button
          type="button"
          onClick={() => setLeftMode((m) => (m === 'osk' ? 'queue' : 'osk'))}
          className={`${btnSubtle} flex h-12 shrink-0 items-center gap-2 rounded-full px-5 text-[14.5px] font-semibold`}
        >
          {leftMode === 'osk' ? (
            <Layers className={`h-4 w-4 ${isDark ? 'text-[#7ae2ec]' : 'text-[var(--accent)]'}`} />
          ) : (
            <Keyboard className={`h-4 w-4 ${isDark ? 'text-[#7ae2ec]' : 'text-[var(--accent)]'}`} />
          )}
          <span>{leftMode === 'osk' ? '子站队列' : '屏幕键盘'}</span>
        </button>

        <button
          type="button"
          onClick={() => triggerSearch(inputQuery || '漫长的季节')}
          className={`${btnPrimary} flex h-12 shrink-0 items-center gap-2 rounded-full px-6 text-[15px] font-bold`}
        >
          <Search className="h-4 w-4" />
          <span>搜索</span>
        </button>

        {activeQuery && (
          <button
            type="button"
            onClick={() => setRunSeed((n) => n + 1)}
            className={`${btnSubtle} flex h-12 shrink-0 items-center gap-2 rounded-full px-5 text-[14.5px] font-semibold`}
          >
            <RefreshCw className="h-4 w-4" />
            <span>重新并发</span>
          </button>
        )}
      </div>

      {/* Prism Progress Bar */}
      <div className={`mt-3 h-[3px] w-full overflow-hidden rounded-full ${isDark ? 'bg-white/10' : 'bg-[var(--hairline)]'}`}>
        {activeQuery && (
          <div className="prism-progress h-full transition-all duration-300" style={{ width: `${progressPct}%` }} />
        )}
      </div>

      {/* Horizontal Search History */}
      {searchHistory.length > 0 && (
        <div className="mt-3 flex items-center justify-between gap-3">
          <div className="flex flex-wrap items-center gap-2">
            <span className={`text-[13px] ${isDark ? 'text-white/50' : 'text-[var(--ink-3)]'}`}>搜索历史：</span>
            {searchHistory.map((q) => (
              <div
                key={q}
                className={`flex items-center gap-1 rounded-full border pl-3.5 pr-1.5 py-1 text-[13px] ${
                  isDark
                    ? 'border-white/14 bg-white/[0.06]'
                    : 'border-[var(--hairline)] bg-[var(--surface-elevated)]'
                }`}
              >
                <button
                  type="button"
                  onClick={() => triggerSearch(q)}
                  className={`font-medium ${
                    isDark ? 'text-white/88 hover:text-[#7ae2ec]' : 'text-[var(--ink-1)] hover:text-[var(--accent)]'
                  }`}
                >
                  {q}
                </button>
                <button
                  type="button"
                  onClick={() => onRemoveSearchHistory(q)}
                  aria-label={`移除搜索历史 ${q}`}
                  className={`rounded-full p-0.5 ${isDark ? 'text-white/45 hover:text-white' : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'}`}
                >
                  <X className="h-3 w-3" />
                </button>
              </div>
            ))}
          </div>
          <button
            type="button"
            onClick={onClearSearchHistory}
            className={`shrink-0 text-[13px] ${isDark ? 'text-white/55 hover:text-white' : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'}`}
          >
            清空历史
          </button>
        </div>
      )}

      {/* Main Split: Left 4 cols (36-Key OSK or Sorted Sub-Site Queue), Right 8 cols (Results / Popular) */}
      <div className="mt-4 grid min-h-0 flex-1 grid-cols-12 gap-6">
        <div className={`${panelClass} col-span-4 flex flex-col overflow-hidden rounded-[22px] p-5`}>
          {leftMode === 'osk' ? (
            <>
              <div className="mb-3 flex items-center justify-between">
                <span className="text-[15px] font-bold">遥控器首字母键盘</span>
                <span className={`font-tech text-[12px] ${isDark ? 'text-white/55' : 'text-[var(--ink-3)]'}`}>
                  A–Z · 0–9
                </span>
              </div>
              <div className="grid grid-cols-6 gap-2">
                {TV_SEARCH_KEYS.map((k) => (
                  <button
                    key={k}
                    type="button"
                    onClick={() => setInputQuery((prev) => prev + k)}
                    className={`font-tech flex h-11 items-center justify-center rounded-[11px] text-[16px] font-bold transition-colors ${
                      isDark
                        ? 'bg-white/10 text-white hover:bg-white hover:text-[#090a0e]'
                        : 'bg-[var(--surface-subtle)] text-[var(--ink-1)] hover:bg-[var(--ink-1)] hover:text-white'
                    }`}
                  >
                    {k}
                  </button>
                ))}
              </div>

              <div className="mt-3 grid grid-cols-3 gap-2">
                <button
                  type="button"
                  onClick={() => setInputQuery((prev) => prev + ' ')}
                  className={`${btnSubtle} h-10 rounded-[11px] text-[13.5px] font-semibold`}
                >
                  空格
                </button>
                <button
                  type="button"
                  onClick={() => setInputQuery((prev) => prev.slice(0, -1))}
                  className={`${btnSubtle} flex h-10 items-center justify-center gap-1 rounded-[11px] text-[13.5px] font-semibold`}
                >
                  <Delete className="h-4 w-4" />
                  <span>退格</span>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setInputQuery('');
                    setActiveQuery('');
                  }}
                  className={`${btnSubtle} h-10 rounded-[11px] text-[13.5px] font-semibold`}
                >
                  清空
                </button>
              </div>

              <div className="mt-4 flex flex-wrap gap-1.5">
                {['MCJJ', 'JZGCZ', '繁花', '蔚蓝深渊', '星际'].map((term) => (
                  <button
                    key={term}
                    type="button"
                    onClick={() => triggerSearch(term)}
                    className={`rounded-full px-3 py-1 text-[12.5px] font-semibold transition-colors ${
                      isDark
                        ? 'bg-white/10 text-white/85 hover:bg-[#7ae2ec]/25 hover:text-[#7ae2ec]'
                        : 'bg-[var(--surface-subtle)] text-[var(--ink-2)] hover:bg-[var(--accent-soft)] hover:text-[var(--accent)]'
                    }`}
                  >
                    {term}
                  </button>
                ))}
              </div>

              <div className="mt-auto pt-4">
                <button
                  type="button"
                  onClick={() => triggerSearch(inputQuery || '漫长的季节')}
                  className={`${btnPrimary} h-11 w-full rounded-full text-[15px] font-bold`}
                >
                  立即并发检索全站
                </button>
                <div className={`font-tech mt-2.5 truncate text-center text-[11.5px] ${isDark ? 'text-white/50' : 'text-[var(--ink-3)]'}`}>
                  也可用手机访问 {lanUrl} 远程推送片名
                </div>
              </div>
            </>
          ) : (
            <>
              <div className="mb-3 flex items-center justify-between">
                <span className="flex items-center gap-2 text-[15px] font-bold">
                  <Server className={`h-4 w-4 ${isDark ? 'text-[#7ae2ec]' : 'text-[var(--accent)]'}`} />
                  <span>并发子站队列</span>
                </span>
                <span className={`font-tech text-[12.5px] ${isDark ? 'text-[#7ae2ec]' : 'text-[var(--accent)]'}`}>
                  {resolvedIds.size}/{plans.length} 完成
                </span>
              </div>

              <div className="thin-scrollbar flex-1 space-y-2 overflow-y-auto pr-1">
                <button
                  type="button"
                  onClick={() => setSelectedSiteId('all')}
                  className={`flex w-full items-center justify-between rounded-[14px] px-4 py-3 text-left transition-colors ${
                    selectedSiteId === 'all'
                      ? isDark
                        ? 'bg-white text-[#090a0e]'
                        : 'bg-[var(--ink-1)] text-white'
                      : isDark
                        ? 'bg-white/[0.06] text-white hover:bg-white/12'
                        : 'bg-[var(--surface-subtle)] text-[var(--ink-1)] hover:bg-[var(--soft-fill-hover)]'
                  }`}
                >
                  <span className="text-[14.5px] font-bold">全部命中站源</span>
                  <span className="font-tech text-[13px] font-semibold">{visibleResults.length} 条</span>
                </button>

                {sortedPlans.map((p) => {
                  const done = resolvedIds.has(p.siteId);
                  const active = selectedSiteId === p.siteId;
                  return (
                    <button
                      key={p.siteId}
                      type="button"
                      onClick={() => setSelectedSiteId(p.siteId)}
                      className={`flex w-full items-center justify-between rounded-[14px] px-4 py-3 text-left transition-colors ${
                        active
                          ? isDark
                            ? 'bg-white/20 ring-1 ring-[#7ae2ec]'
                            : 'bg-[var(--accent-soft)] ring-1 ring-[var(--accent)]'
                          : isDark
                            ? 'bg-white/[0.05] hover:bg-white/10'
                            : 'bg-[var(--surface-subtle)]/75 hover:bg-[var(--surface-subtle)]'
                      }`}
                    >
                      <div className="min-w-0">
                        <div className={`truncate text-[14.5px] font-semibold ${isDark ? 'text-white' : 'text-[var(--ink-1)]'}`}>
                          {p.siteName}
                        </div>
                        <div className={`font-tech mt-0.5 text-[11.5px] ${isDark ? 'text-white/55' : 'text-[var(--ink-3)]'}`}>
                          {p.latencyMs} ms
                        </div>
                      </div>
                      <div className="shrink-0">
                        {!done ? (
                          <Loader2 className={`h-4 w-4 animate-spin ${isDark ? 'text-[#7ae2ec]' : 'text-[var(--accent)]'}`} />
                        ) : p.results.length > 0 ? (
                          <span className="font-tech rounded-full bg-[#34d399]/20 px-2.5 py-0.5 text-[12px] font-bold text-[#059669] dark:text-[#34d399]">
                            {p.results.length} 条
                          </span>
                        ) : (
                          <span className={`text-[12px] ${isDark ? 'text-white/40' : 'text-[var(--ink-3)]'}`}>无结果</span>
                        )}
                      </div>
                    </button>
                  );
                })}
              </div>
            </>
          )}
        </div>

        {/* Right 8 Cols: 5-Col Results or 3-Col Popular Discovery */}
        <div className="thin-scrollbar col-span-8 overflow-y-auto pr-1">
          {!activeQuery.trim() ? (
            <div>
              <div className={`mb-4 text-[18px] font-bold ${isDark ? 'text-white' : 'text-[var(--ink-1)]'}`}>
                大家都在搜 · 热门点播
              </div>
              <div className="grid grid-cols-3 gap-4">
                {titles.slice(0, 6).map((t) => (
                  <button
                    key={t.id}
                    type="button"
                    onClick={() => triggerSearch(t.t)}
                    className={`${panelClass} group flex items-center gap-4 rounded-[18px] p-3.5 text-left transition-all ${
                      isDark ? 'hover:bg-white/12' : 'hover:border-[var(--accent)]/40'
                    }`}
                  >
                    <img
                      src={ART_URL[t.po]}
                      alt={t.t}
                      referrerPolicy="no-referrer"
                      className="h-24 w-16 shrink-0 rounded-[10px] object-cover"
                    />
                    <div className="min-w-0">
                      <div
                        className={`truncate text-[16px] font-bold ${
                          isDark
                            ? 'text-white group-hover:text-[#7ae2ec]'
                            : 'text-[var(--ink-1)] group-hover:text-[var(--accent)]'
                        }`}
                      >
                        {t.t}
                      </div>
                      <div className={`font-tech mt-1 text-[12.5px] ${isDark ? 'text-white/60' : 'text-[var(--ink-3)]'}`}>
                        {t.score}分 · {t.year} · {t.q}
                      </div>
                      <div className={`mt-1 truncate text-[12px] ${isDark ? 'text-white/50' : 'text-[var(--ink-3)]'}`}>
                        {t.genre}
                      </div>
                    </div>
                  </button>
                ))}
              </div>
            </div>
          ) : (
            <div>
              <div className="mb-3 flex items-center justify-between">
                <div className="text-[17px] font-bold">
                  “{activeQuery}” 全站并发结果 · {visibleResults.length} 条片源
                </div>
                <div className={`font-tech text-[13px] ${isDark ? 'text-white/55' : 'text-[var(--ink-3)]'}`}>
                  点击卡片进入站源多线路详情与选集
                </div>
              </div>
              <div className="grid grid-cols-7 gap-3.5">
                {visibleResults.map((res) => (
                  <button
                    key={res.id}
                    type="button"
                    onClick={() => onOpenVodDetail(res.title, res.siteId, true)}
                    className="group text-left"
                  >
                    <div
                      className={`relative aspect-[2/3] overflow-hidden rounded-[10px] border transition-all group-hover:scale-[1.03] ${
                        isDark
                          ? 'border-white/14 bg-white/5 group-hover:border-[#7ae2ec]'
                          : 'border-[var(--hairline)] bg-[var(--surface-subtle)] shadow-xs group-hover:border-[var(--accent)]'
                      }`}
                    >
                      <img
                        src={ART_URL[res.title.po]}
                        alt={res.title.t}
                        referrerPolicy="no-referrer"
                        className="h-full w-full object-cover"
                      />
                      <span className="absolute top-1.5 left-1.5 rounded-full bg-black/75 px-1.5 py-0.5 text-[9.5px] font-semibold text-[#7ae2ec]">
                        {res.siteName}
                      </span>
                      <span className="font-tech absolute right-1.5 bottom-1.5 rounded bg-black/75 px-1 py-0.5 text-[9.5px] text-white">
                        {res.quality}
                      </span>
                    </div>
                    <div
                      className={`mt-1.5 truncate text-[13px] font-bold ${
                        isDark
                          ? 'text-white group-hover:text-[#7ae2ec]'
                          : 'text-[var(--ink-1)] group-hover:text-[var(--accent)]'
                      }`}
                    >
                      {res.title.t}
                    </div>
                    <div className={`font-tech truncate text-[11px] ${isDark ? 'text-white/55' : 'text-[var(--ink-3)]'}`}>
                      {res.note} · {res.latencyMs}ms
                    </div>
                  </button>
                ))}
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}

/* ============================================================================
   TV SETTINGS TAB (2-Col 1:2 — 7 Numbered Groups matching TvSettingsScreen.kt)
   ============================================================================ */
export type TvSettingsGroupId =
  | '01'
  | '02'
  | '03'
  | '04'
  | '05'
  | '06'
  | '07';

const TV_SETTINGS_GROUPS: Array<{ id: TvSettingsGroupId; num: string; title: string; sub: string }> = [
  { id: '01', num: '01', title: '外观与源站', sub: '深浅主题 · 多仓切换 · TMDB 放映室' },
  { id: '02', num: '02', title: '播放与解码', sub: 'ExoPlayer / libmpv · 硬解与跳过片头' },
  { id: '03', num: '03', title: '弹幕与隐私', sub: 'AkDanmaku 弹幕 · 无痕播放模式' },
  { id: '04', num: '04', title: '本地备份与恢复', sub: 'JSON 导出导入 · 保留现有或覆盖' },
  { id: '05', num: '05', title: '推送与同步', sub: '局域网扫码推送 · 端口 9978' },
  { id: '06', num: '06', title: '挂载与凭据', sub: '纯 JS 源包 · 9 大网盘 · WebDAV' },
  { id: '07', num: '07', title: '核心状态', sub: '版本检查更新 · Rust 核心引擎' },
];

export function TvSettingsTab({
  state,
  activeGroup,
  onSelectGroup,
}: {
  state: SharedIrisState;
  activeGroup: TvSettingsGroupId;
  onSelectGroup: (g: TvSettingsGroupId) => void;
}) {
  const {
    theme,
    onSetTheme,
    activeRepo,
    activeSite,
    homeRecommendMode,
    onSetHomeRecommendMode,
    onOpenRepoModal,
    playbackPrefs,
    onUpdatePlaybackPrefs,
    lanOnline,
    lanUrl,
    onToggleLanServer,
    onNotify,
  } = state;

  const isDark = theme === 'dark';
  const cardClass = isDark ? 'surface-cinema-glass' : 'surface-glass';
  const borderClass = isDark ? 'border-white/10' : 'border-[var(--hairline)]';
  const divideClass = isDark ? 'divide-white/10' : 'divide-[var(--hairline)]';
  const mutedText = isDark ? 'text-white/60' : 'text-[var(--ink-3)]';

  return (
    <div
      className={`grid h-full grid-cols-12 gap-8 px-14 pt-6 pb-12 ${
        isDark ? 'text-white' : 'text-[var(--ink-1)]'
      }`}
    >
      {/* Left 4 Cols: 7 Numbered Groups */}
      <div className="col-span-4 space-y-2.5">
        {TV_SETTINGS_GROUPS.map((g) => {
          const active = activeGroup === g.id;
          return (
            <button
              key={g.id}
              type="button"
              onClick={() => onSelectGroup(g.id)}
              className={`flex w-full items-center gap-4 rounded-[18px] px-5 py-4 text-left transition-all ${
                active
                  ? isDark
                    ? 'prism-focus-card bg-white/18 text-white'
                    : 'border border-[var(--accent)]/45 bg-[var(--surface-elevated)] text-[var(--ink-1)] shadow-sm'
                  : isDark
                    ? 'surface-cinema-glass text-white/75 hover:bg-white/10 hover:text-white'
                    : 'border border-[var(--hairline)] bg-[var(--surface-elevated)]/70 text-[var(--ink-2)] hover:bg-[var(--surface-elevated)] hover:text-[var(--ink-1)]'
              }`}
            >
              <span
                className={`font-editorial-num text-[24px] leading-none ${
                  active
                    ? isDark
                      ? 'text-[#7ae2ec]'
                      : 'text-[var(--accent)]'
                    : isDark
                      ? 'text-white/40'
                      : 'text-[var(--ink-3)]/55'
                }`}
              >
                {g.num}
              </span>
              <div className="min-w-0">
                <div className="text-[16.5px] font-bold">{g.title}</div>
                <div className={`mt-0.5 truncate text-[12.5px] ${mutedText}`}>{g.sub}</div>
              </div>
            </button>
          );
        })}
      </div>

      {/* Right 8 Cols: Active Settings Group Detail */}
      <div className="thin-scrollbar col-span-8 space-y-5 overflow-y-auto pr-2">
        {activeGroup === '01' && (
          <>
            <div className={`${cardClass} rounded-[18px] p-5`}>
              {/* Appearance Theme Switcher (Unified across Desktop / TV / Mobile) */}
              <div className="flex items-center justify-between gap-4 pb-4">
                <div>
                  <div className="text-[15.5px] font-bold">外观主题</div>
                  <div className={`mt-0.5 text-[12.5px] ${mutedText}`}>
                    自由切换深色影院沉浸黑或浅色光学陶瓷主题，三端外观一致
                  </div>
                </div>
                <div
                  className={`inline-flex rounded-full p-1 ${
                    isDark ? 'bg-white/10' : 'bg-[var(--surface-subtle)]'
                  }`}
                >
                  <button
                    type="button"
                    onClick={() => onSetTheme('dark')}
                    className={`rounded-full px-4 py-1.5 text-[13px] font-semibold transition-colors ${
                      isDark
                        ? 'bg-white text-[#090a0e]'
                        : 'text-[var(--ink-2)] hover:text-[var(--ink-1)]'
                    }`}
                  >
                    深色影院
                  </button>
                  <button
                    type="button"
                    onClick={() => onSetTheme('light')}
                    className={`rounded-full px-4 py-1.5 text-[13px] font-semibold transition-colors ${
                      !isDark
                        ? 'bg-[var(--ink-1)] text-white shadow-xs'
                        : 'text-white/75 hover:text-white'
                    }`}
                  >
                    浅色陶瓷
                  </button>
                </div>
              </div>

              <div className={`flex items-center justify-between gap-4 border-t ${borderClass} pt-4`}>
                <div>
                  <div className="text-[15.5px] font-bold">当前多仓与点播站源</div>
                  <div className={`mt-1 text-[13px] ${mutedText}`}>
                    {activeRepo.name} · {activeRepo.line} · 主站 {activeSite.name} ({activeSite.ms}ms)
                  </div>
                </div>
                <button
                  type="button"
                  onClick={onOpenRepoModal}
                  className={`h-10 rounded-full px-5 text-[13.5px] font-bold ${
                    isDark ? 'prism-focus-cta' : 'btn-primary-ui'
                  }`}
                >
                  打开站源调度抽屉
                </button>
              </div>

              <div className={`mt-4 flex items-center justify-between border-t ${borderClass} pt-4`}>
                <div>
                  <div className="text-[14.5px] font-semibold">首页放映室推荐模式</div>
                  <div className={`mt-0.5 text-[12.5px] ${mutedText}`}>
                    关闭后首页将显示极简引导，可直接从搜索或追剧/追番找片
                  </div>
                </div>
                <div
                  className={`inline-flex rounded-full p-1 ${
                    isDark ? 'bg-white/10' : 'bg-[var(--surface-subtle)]'
                  }`}
                >
                  <button
                    type="button"
                    onClick={() => onSetHomeRecommendMode('tmdb')}
                    className={`rounded-full px-4 py-1.5 text-[13px] font-semibold ${
                      homeRecommendMode === 'tmdb'
                        ? isDark
                          ? 'bg-white text-[#090a0e]'
                          : 'bg-[var(--ink-1)] text-white'
                        : isDark
                          ? 'text-white/75'
                          : 'text-[var(--ink-2)]'
                    }`}
                  >
                    TMDB 放映室
                  </button>
                  <button
                    type="button"
                    onClick={() => onSetHomeRecommendMode('off')}
                    className={`rounded-full px-4 py-1.5 text-[13px] font-semibold ${
                      homeRecommendMode === 'off'
                        ? isDark
                          ? 'bg-white text-[#090a0e]'
                          : 'bg-[var(--ink-1)] text-white'
                        : isDark
                          ? 'text-white/75'
                          : 'text-[var(--ink-2)]'
                    }`}
                  >
                    关闭推荐
                  </button>
                </div>
              </div>
            </div>

            <TmdbConfigSection state={state} darkSurface={isDark} />
          </>
        )}

        {activeGroup === '02' && (
          <div className={`${cardClass} space-y-5 rounded-[18px] p-6`}>
            <div>
              <div className="text-[17px] font-bold">播放内核选择</div>
              <p className={`mt-1 text-[13px] ${mutedText}`}>
                ExoPlayer 兼容性最佳且支持 MediaCodec 硬件直通；libmpv 适合高码率 ASS 特效字幕与原盘
              </p>
              <div className="mt-3 flex gap-3">
                {(['ExoPlayer + FFmpeg', 'libmpv'] as const).map((engine) => (
                  <button
                    key={engine}
                    type="button"
                    onClick={() => onUpdatePlaybackPrefs({ engineName: engine })}
                    className={`h-11 rounded-full px-5 text-[14px] font-bold transition-colors ${
                      playbackPrefs.engineName === engine
                        ? isDark
                          ? 'bg-white text-[#090a0e]'
                          : 'bg-[var(--ink-1)] text-white'
                        : isDark
                          ? 'btn-cinema-frosted text-white/80'
                          : 'btn-ui-subtle text-[var(--ink-2)]'
                    }`}
                  >
                    {engine}
                  </button>
                ))}
              </div>
            </div>

            <div className={`divide-y ${divideClass} border-t ${borderClass}`}>
              {[
                {
                  key: 'hwdec' as const,
                  title: '硬件解码加速（MediaCodec / HEVC 10bit）',
                  desc: '4K HDR / 杜比视界优先启用 GPU 硬解，降低机身发热',
                },
                {
                  key: 'skipIntroOutro' as const,
                  title: '自动跳过片头片尾',
                  desc: '识别剧集章节标记后自动跳过片头与片尾曲',
                },
                {
                  key: 'autoPlayNext' as const,
                  title: '播完自动连播下一集',
                  desc: '临近片尾 20 秒浮现下一集预备提示并自动衔接',
                },
                {
                  key: 'autoFallbackLine' as const,
                  title: '线路卡顿自动测速回退',
                  desc: '持续缓冲超过阈值时自动切换至低延迟备用线路',
                },
              ].map((row) => (
                <div key={row.key} className="flex items-center justify-between gap-4 py-4">
                  <div>
                    <div className="text-[15px] font-semibold">{row.title}</div>
                    <div className={`mt-0.5 text-[12.5px] ${mutedText}`}>{row.desc}</div>
                  </div>
                  <AppleSwitch
                    checked={playbackPrefs[row.key]}
                    onChange={(v) => onUpdatePlaybackPrefs({ [row.key]: v })}
                    ariaLabel={row.title}
                  />
                </div>
              ))}
            </div>
          </div>
        )}

        {activeGroup === '03' && (
          <div className={`${cardClass} divide-y ${divideClass} rounded-[18px] p-6`}>
            <div className="flex items-center justify-between gap-4 pb-4">
              <div>
                <div className="text-[15.5px] font-bold">默认开启弹幕（AkDanmaku / 弹弹play）</div>
                <div className={`mt-0.5 text-[13px] ${mutedText}`}>
                  播放剧集与动漫时自动匹配并挂载实时弹幕流
                </div>
              </div>
              <AppleSwitch
                checked={playbackPrefs.danmakuEnabled}
                onChange={(v) => onUpdatePlaybackPrefs({ danmakuEnabled: v })}
                ariaLabel="默认开启弹幕"
              />
            </div>
            <div className="flex items-center justify-between gap-4 pt-4">
              <div>
                <div className="text-[15.5px] font-bold">无痕播放（不写入观看记录）</div>
                <div className={`mt-0.5 text-[13px] ${mutedText}`}>
                  开启后播放器顶部显示“无痕”角标，退出播放时不记录断点与片名
                </div>
              </div>
              <AppleSwitch
                checked={playbackPrefs.incognitoMode}
                onChange={(v) => onUpdatePlaybackPrefs({ incognitoMode: v })}
                ariaLabel="无痕播放"
              />
            </div>
          </div>
        )}

        {activeGroup === '04' && <BackupRestoreSection state={state} darkSurface={isDark} />}

        {activeGroup === '05' && (
          <div className={`${cardClass} flex items-center gap-6 rounded-[18px] p-6`}>
            <QrMatrix seedText={lanUrl} size={146} />
            <div className="min-w-0 flex-1 space-y-3">
              <div className="flex items-center justify-between">
                <div className="text-[17px] font-bold">局域网扫码推送服务</div>
                <AppleSwitch
                  checked={lanOnline}
                  onChange={onToggleLanServer}
                  ariaLabel="开关局域网推送服务"
                />
              </div>
              <p className={`text-[13.5px] ${mutedText}`}>
                在手机浏览器打开以下地址，可远程向本台电视输入多仓订阅链接、网盘 Cookie 或直接搜索片名。
              </p>
              <div
                className={`font-tech inline-block rounded-full border px-4 py-1.5 text-[14px] ${
                  isDark
                    ? 'border-white/16 bg-black/45 text-[#7ae2ec]'
                    : 'border-[var(--hairline)] bg-[var(--surface-subtle)] text-[var(--accent)]'
                }`}
              >
                {lanUrl}
              </div>
            </div>
          </div>
        )}

        {activeGroup === '06' && (
          <div className="space-y-5">
            <SourcePackSection state={state} darkSurface={isDark} />
            <PanAccountsSection state={state} darkSurface={isDark} />
            <CredentialsMountsSection state={state} darkSurface={isDark} />
          </div>
        )}

        {activeGroup === '07' && (
          <div className="space-y-5">
            <AppUpdateSection state={state} darkSurface={isDark} />
            <div className={`${cardClass} rounded-[18px] p-6`}>
              <div className="text-[16px] font-bold">Android TV 运行环境</div>
              <div className={`mt-3 divide-y ${divideClass} text-[13.5px]`}>
                {[
                  { k: '核心引擎', v: 'Irisoptic Rust Core (UniFFI 0.28 · arm64-v8a)' },
                  { k: '解码架构', v: `${playbackPrefs.engineName} · MediaCodec 4K 10bit` },
                  { k: 'JS / JAR 桥接', v: 'QuickJS 沙箱 + AndroidJarSpiderHostBridge' },
                  { k: '本机版本', v: 'v0.9.4-tv · Optical Prism Cinema UI' },
                ].map((r) => (
                  <div key={r.k} className="flex items-center justify-between py-2.5">
                    <span className={mutedText}>{r.k}</span>
                    <span className={`font-tech font-semibold ${isDark ? 'text-white/92' : 'text-[var(--ink-1)]'}`}>
                      {r.v}
                    </span>
                  </div>
                ))}
              </div>
              <button
                type="button"
                onClick={() => onNotify('已重新握手 Irisoptic Rust Core，全部子站状态正常')}
                className={`mt-4 h-10 rounded-full px-5 text-[13.5px] font-semibold ${
                  isDark ? 'btn-cinema-frosted' : 'btn-ui-subtle'
                }`}
              >
                重新连接核心
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
