import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Maximize2, Play, Plus, Radio, Signal, Trash2, Tv, X } from 'lucide-react';
import type { IrisStore } from '../../state/useIrisStore';
import type { LiveChannel } from '../../types/iris';

interface LiveTheaterViewProps {
  store: IrisStore;
  mode: 'tv' | 'desktop' | 'tablet' | 'phone';
}

const TV_DIAL_DIGITS = ['1', '2', '3', '4', '5', '6', '7', '8', '9', '0'];
const INPUT_CLS =
  'w-full rounded-[var(--radius-control)] border border-[var(--hairline)] bg-[var(--bg-elev)] px-3 py-2 text-[13px] text-[var(--fg-1)] placeholder:text-[var(--fg-3)] outline-none focus:border-[var(--accent)]';

function findChannelByCode(channels: LiveChannel[], code: string): LiveChannel | undefined {
  const num = Number.parseInt(code, 10);
  return channels.find((c) => Number.parseInt(c.no, 10) === num || c.no === code);
}

export function LiveTheaterView({ store, mode }: LiveTheaterViewProps) {
  const {
    liveChannels, activeLiveId, setActiveLiveId, startLivePlayback,
    addCustomLiveChannel, deleteCustomLiveChannel, notify,
  } = store;

  const [selectedGroup, setSelectedGroup] = useState('全部');
  const [selectedLineIdx, setSelectedLineIdx] = useState(0);
  const [showCustomForm, setShowCustomForm] = useState(false);
  const [customName, setCustomName] = useState('');
  const [customUrl, setCustomUrl] = useState('');
  const [customGroup, setCustomGroup] = useState('自建直连');
  const [dialBuffer, setDialBuffer] = useState('');
  const dialBufferRef = useRef('');
  const dialTimerRef = useRef<number | null>(null);

  const groups = useMemo(() => {
    const seen = new Set<string>();
    const list: string[] = ['全部'];
    for (const ch of liveChannels) {
      if (!seen.has(ch.group)) {
        seen.add(ch.group);
        list.push(ch.group);
      }
    }
    return list;
  }, [liveChannels]);

  const filteredChannels = useMemo(
    () => (selectedGroup === '全部' ? liveChannels : liveChannels.filter((c) => c.group === selectedGroup)),
    [liveChannels, selectedGroup]
  );

  const activeChannel = useMemo(
    () => liveChannels.find((c) => c.id === activeLiveId) ?? liveChannels[0],
    [liveChannels, activeLiveId]
  );

  useEffect(() => {
    setSelectedLineIdx(0);
  }, [activeChannel?.id]);

  const clearDialTimer = useCallback(() => {
    if (dialTimerRef.current !== null) {
      window.clearTimeout(dialTimerRef.current);
      dialTimerRef.current = null;
    }
  }, []);

  const commitDialBuffer = useCallback(
    (code: string) => {
      const matched = findChannelByCode(liveChannels, code);
      if (matched) {
        setActiveLiveId(matched.id);
        notify(`已切换至 ${matched.no} 频道「${matched.name}」`);
      } else {
        notify(`未找到频道号 ${code}`);
      }
      dialBufferRef.current = '';
      setDialBuffer('');
    },
    [liveChannels, notify, setActiveLiveId]
  );

  const pushDialDigit = useCallback(
    (digit: string) => {
      clearDialTimer();
      const next = dialBufferRef.current.length >= 2 ? digit : `${dialBufferRef.current}${digit}`;
      dialBufferRef.current = next;
      setDialBuffer(next);
      dialTimerRef.current = window.setTimeout(() => commitDialBuffer(next), 1200);
    },
    [clearDialTimer, commitDialBuffer]
  );

  useEffect(() => {
    if (mode !== 'tv') {
      clearDialTimer();
      dialBufferRef.current = '';
      setDialBuffer('');
      return;
    }
    const handleKeyDown = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      const isEditable =
        target &&
        (target.tagName === 'INPUT' ||
          target.tagName === 'TEXTAREA' ||
          target.tagName === 'SELECT' ||
          target.isContentEditable);
      if (!isEditable && /^[0-9]$/.test(e.key)) {
        e.preventDefault();
        pushDialDigit(e.key);
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => {
      window.removeEventListener('keydown', handleKeyDown);
      clearDialTimer();
    };
  }, [mode, pushDialDigit, clearDialTimer]);

  const dialMatchedChannel = useMemo(
    () => (dialBuffer ? findChannelByCode(liveChannels, dialBuffer) : undefined),
    [dialBuffer, liveChannels]
  );

  const handleSelectChannel = (ch: LiveChannel) => {
    setActiveLiveId(ch.id);
    setSelectedLineIdx(0);
  };

  const handleDeleteCustom = (e: React.MouseEvent, ch: LiveChannel) => {
    e.stopPropagation();
    if (ch.id === activeChannel?.id) {
      const fallback = liveChannels.find((c) => c.id !== ch.id);
      if (fallback) setActiveLiveId(fallback.id);
    }
    deleteCustomLiveChannel(ch.id);
  };

  const handleAddCustomSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmedUrl = customUrl.trim();
    if (!trimmedUrl) {
      notify('请输入有效的 M3U8 / FLV / RTMP 流地址');
      return;
    }
    addCustomLiveChannel({
      name: customName.trim() || '自建直播频道',
      url: trimmedUrl,
      group: customGroup.trim() || '自建直连',
    });
    setCustomName('');
    setCustomUrl('');
    setCustomGroup('自建直连');
    setShowCustomForm(false);
  };

  const isPhone = mode === 'phone';
  const isTv = mode === 'tv';
  const tvFocusCls = isTv ? 'lg-tv-focusable' : '';
  const activeLines = activeChannel?.lines ?? ['主干直连源'];
  const safeLineIdx = Math.min(selectedLineIdx, Math.max(0, activeLines.length - 1));

  return (
    <section className={`w-full space-y-5 ${isTv ? 'pb-16' : ''}`}>
      <div className={isPhone ? 'grid grid-cols-1 gap-5' : 'grid grid-cols-[minmax(0,1.35fr)_minmax(0,1fr)] gap-6 items-start'}>
        {/* Left: 16:9 Preview Stage + EPG + Line Switcher + Primary CTA */}
        <div className="min-w-0 space-y-4">
          <div className="relative aspect-video w-full overflow-hidden rounded-[var(--radius-card)] border border-[var(--hairline)] bg-[var(--bg-elev)]">
            {activeChannel ? (
              <>
                <img src={activeChannel.preview} alt={activeChannel.name} className="h-full w-full object-cover" />
                <div className="pointer-events-none absolute inset-0 bg-gradient-to-t from-black/85 via-black/25 to-black/10" />
                <div className="absolute inset-x-0 bottom-0 p-4 sm:p-5 flex flex-col gap-2">
                  <div className="flex flex-wrap items-center gap-2.5 text-[13px] text-[rgba(245,245,247,0.82)]">
                    <span className="tabular-nums font-semibold px-2 py-0.5 rounded-[var(--radius-control)] bg-white/15 text-[#f5f5f7]">
                      {activeChannel.no}
                    </span>
                    <span>{activeChannel.group}</span>
                    <span>·</span>
                    <span>{activeChannel.quality}</span>
                    <span>·</span>
                    <span>{activeLines[safeLineIdx]}</span>
                  </div>
                  <div className="flex flex-wrap items-end justify-between gap-3">
                    <div className="min-w-0">
                      <h2 className="text-[20px] font-semibold tracking-tight text-[#f5f5f7] truncate">{activeChannel.name}</h2>
                      <p className="text-[15px] text-[rgba(245,245,247,0.78)] truncate">正在播出：{activeChannel.nowProgram}</p>
                    </div>
                    <button
                      type="button"
                      onClick={() => startLivePlayback(activeChannel.id, safeLineIdx)}
                      className={`lg-press ${tvFocusCls} inline-flex items-center gap-2 rounded-[var(--radius-pill)] bg-[var(--accent)] hover:bg-[var(--accent-hover)] px-4 py-2 text-[15px] font-medium text-white shrink-0 cursor-pointer`}
                    >
                      <Maximize2 className="h-4 w-4" />
                      <span>全屏播放</span>
                    </button>
                  </div>
                </div>
              </>
            ) : (
              <div className="flex h-full items-center justify-center text-[15px] text-[var(--fg-3)]">暂无可用频道</div>
            )}

            <AnimatePresence>
              {isTv && dialBuffer && (
                <motion.div
                  initial={{ opacity: 0, scale: 0.92, y: -6 }}
                  animate={{ opacity: 1, scale: 1, y: 0 }}
                  exit={{ opacity: 0, scale: 0.94, y: -6 }}
                  transition={{ duration: 0.18 }}
                  className="lg-crystalline absolute top-4 right-4 rounded-[var(--radius-card)] px-4 py-3 text-right min-w-[132px]"
                >
                  <div className="text-[13px] text-[rgba(245,245,247,0.78)]">数字键选台</div>
                  <div className="tabular-nums text-[28px] leading-tight font-semibold tracking-wider text-[#f5f5f7]">
                    {dialBuffer.padStart(2, '0')}
                  </div>
                  <div className="text-[13px] text-[rgba(245,245,247,0.88)] truncate max-w-[180px]">
                    {dialMatchedChannel ? dialMatchedChannel.name : '未匹配频道'}
                  </div>
                </motion.div>
              )}
            </AnimatePresence>
          </div>

          {activeChannel && (
            <div className="lg-surface rounded-[var(--radius-card)] divide-y divide-[var(--hairline)]">
              <div className="p-4 space-y-3">
                <div className="flex items-center justify-between gap-3">
                  <div className="flex items-center gap-2 min-w-0">
                    <Radio className="h-4 w-4 text-[var(--accent)] shrink-0" />
                    <span className="text-[15px] font-medium text-[var(--fg-1)] truncate">{activeChannel.nowProgram}</span>
                  </div>
                  <span className="tabular-nums text-[13px] text-[var(--fg-2)] shrink-0">
                    {activeChannel.nowTime} / {activeChannel.progressPct}%
                  </span>
                </div>
                <div className="h-1.5 w-full overflow-hidden rounded-[var(--radius-pill)] bg-[var(--subtle)]">
                  <div
                    className="h-full rounded-[var(--radius-pill)] bg-[var(--accent)] transition-[width] duration-300"
                    style={{ width: `${Math.max(4, Math.min(100, activeChannel.progressPct))}%` }}
                  />
                </div>
                <div className="flex items-center justify-between gap-3 text-[13px] text-[var(--fg-2)]">
                  <span className="truncate">即将播出：{activeChannel.nextProgram}</span>
                  <span className="tabular-nums shrink-0">{activeChannel.nextTime}</span>
                </div>
              </div>
              <div className="p-4 flex flex-wrap items-center justify-between gap-3">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="inline-flex items-center gap-1.5 text-[13px] text-[var(--fg-3)] mr-1">
                    <Signal className="h-3.5 w-3.5" /><span>信号线路</span>
                  </span>
                  {activeLines.map((lineName, idx) => (
                    <button key={`${activeChannel.id}-${lineName}`} type="button" onClick={() => setSelectedLineIdx(idx)}
                      className={`lg-press-sm ${tvFocusCls} rounded-[var(--radius-pill)] px-3 py-1.5 text-[13px] border cursor-pointer transition-colors ${
                        idx === safeLineIdx ? 'border-[var(--accent)] bg-[var(--accent-soft)] text-[var(--fg-1)] font-medium' : 'border-[var(--hairline)] bg-[var(--subtle)] text-[var(--fg-2)] hover:bg-[var(--hover)]'
                      }`}>{lineName}</button>
                  ))}
                </div>
                <button type="button" onClick={() => startLivePlayback(activeChannel.id, safeLineIdx)}
                  className={`lg-press ${tvFocusCls} inline-flex items-center gap-2 rounded-[var(--radius-control)] border border-[var(--hairline)] bg-[var(--sel-pill)] hover:bg-[var(--hover)] px-3.5 py-1.5 text-[13px] font-medium text-[var(--fg-1)] cursor-pointer transition-colors`}>
                  <Play className="h-3.5 w-3.5 fill-current" /><span>以此线路全屏观看</span>
                </button>
              </div>

              {isTv && (
                <div className="px-4 py-3 flex flex-wrap items-center justify-between gap-2">
                  <span className="inline-flex items-center gap-1.5 text-[13px] text-[var(--fg-2)]">
                    <Tv className="h-4 w-4 text-[var(--fg-3)]" />
                    <span>遥控器 0–9 数字键直达（1.2s 自动换台）</span>
                  </span>
                  <div className="flex flex-wrap items-center gap-1.5">
                    {TV_DIAL_DIGITS.map((digit) => (
                      <button
                        key={digit}
                        type="button"
                        onClick={() => pushDialDigit(digit)}
                        className="lg-press-sm lg-tv-focusable tabular-nums h-7 min-w-[28px] px-2 rounded-[var(--radius-control)] border border-[var(--hairline)] bg-[var(--subtle)] hover:bg-[var(--hover)] text-[13px] font-medium text-[var(--fg-1)] cursor-pointer transition-colors"
                      >
                        {digit}
                      </button>
                    ))}
                  </div>
                </div>
              )}
            </div>
          )}
        </div>

        {/* Right: Group Tabs + Custom Stream Form + Channel List */}
        <div className="min-w-0 lg-surface rounded-[var(--radius-card)] overflow-hidden divide-y divide-[var(--hairline)]">
          <div className="p-4 space-y-3">
            <div className="flex items-center justify-between gap-3">
              <div>
                <h3 className="text-[15px] font-semibold text-[var(--fg-1)]">电视频道与直连源</h3>
                <p className="text-[13px] text-[var(--fg-3)] tabular-nums">共 {filteredChannels.length} 个频道 · 支持 XMLTV 节目单</p>
              </div>
              <button
                type="button"
                onClick={() => setShowCustomForm((v) => !v)}
                className={`lg-press-sm ${tvFocusCls} inline-flex items-center gap-1.5 rounded-[var(--radius-pill)] border border-[var(--hairline)] bg-[var(--subtle)] hover:bg-[var(--hover)] px-3 py-1.5 text-[13px] font-medium text-[var(--fg-1)] cursor-pointer transition-colors`}
              >
                {showCustomForm ? <X className="h-3.5 w-3.5" /> : <Plus className="h-3.5 w-3.5" />}
                <span>{showCustomForm ? '收起' : '添加自建直连'}</span>
              </button>
            </div>
            <div className="flex items-center gap-1.5 overflow-x-auto iris-scroll pb-0.5">
              {groups.map((grp) => (
                <button
                  key={grp}
                  type="button"
                  onClick={() => setSelectedGroup(grp)}
                  className={`lg-press-sm shrink-0 rounded-[var(--radius-pill)] px-3 py-1 text-[13px] cursor-pointer transition-colors ${
                    grp === selectedGroup
                      ? 'bg-[var(--sel-pill)] text-[var(--fg-1)] font-medium'
                      : 'text-[var(--fg-3)] hover:text-[var(--fg-1)] hover:bg-[var(--subtle)]'
                  }`}
                >
                  {grp}
                </button>
              ))}
            </div>
          </div>

          <AnimatePresence initial={false}>
            {showCustomForm && (
              <motion.form
                initial={{ opacity: 0, height: 0 }}
                animate={{ opacity: 1, height: 'auto' }}
                exit={{ opacity: 0, height: 0 }}
                transition={{ duration: 0.2 }}
                onSubmit={handleAddCustomSubmit}
                className="overflow-hidden bg-[var(--subtle)]"
              >
                <div className="p-4 space-y-2.5">
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                    <input type="text" value={customName} onChange={(e) => setCustomName(e.target.value)} placeholder="频道名称（如 客厅推流）" className={INPUT_CLS} />
                    <input type="text" value={customGroup} onChange={(e) => setCustomGroup(e.target.value)} placeholder="所属分组（默认 自建直连）" className={INPUT_CLS} />
                  </div>
                  <input type="text" value={customUrl} onChange={(e) => setCustomUrl(e.target.value)} placeholder="M3U8 / FLV / RTMP 流地址（如 http://192.168.10.22:8080/live.m3u8）" className={INPUT_CLS} />
                  <div className="flex justify-end gap-2 pt-1">
                    <button type="button" onClick={() => setShowCustomForm(false)} className="lg-press-sm rounded-[var(--radius-control)] px-3 py-1.5 text-[13px] text-[var(--fg-2)] hover:bg-[var(--hover)] cursor-pointer transition-colors">
                      取消
                    </button>
                    <button type="submit" className="lg-press-sm rounded-[var(--radius-control)] bg-[var(--accent)] hover:bg-[var(--accent-hover)] px-3.5 py-1.5 text-[13px] font-medium text-white cursor-pointer transition-colors">
                      保存并切换
                    </button>
                  </div>
                </div>
              </motion.form>
            )}
          </AnimatePresence>

          <div className="max-h-[460px] overflow-y-auto iris-scroll divide-y divide-[var(--hairline)]">
            {filteredChannels.map((ch) => {
              const isSelected = ch.id === activeChannel?.id;
              return (
                <div
                  key={ch.id}
                  role="button"
                  tabIndex={0}
                  data-tv-focused={isTv && isSelected ? 'true' : undefined}
                  onClick={() => handleSelectChannel(ch)}
                  onDoubleClick={() => startLivePlayback(ch.id, 0)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      handleSelectChannel(ch);
                    }
                  }}
                  className={`flex items-center justify-between gap-3 px-4 py-3 cursor-pointer border-l-2 transition-[background-color,border-color] duration-150 ${
                    isSelected
                      ? 'bg-[var(--sel-pill)] border-[var(--accent)]'
                      : 'border-transparent hover:bg-[var(--hover)]'
                  }`}
                >
                  <div className="flex items-center gap-3 min-w-0">
                    <span className={`tabular-nums w-8 text-center text-[15px] font-semibold shrink-0 ${isSelected ? 'text-[var(--accent)]' : 'text-[var(--fg-2)]'}`}>
                      {ch.no}
                    </span>
                    <div className="min-w-0">
                      <div className="flex items-center gap-2">
                        <span className="text-[15px] font-medium text-[var(--fg-1)] truncate">{ch.name}</span>
                        {ch.custom && (
                          <span className="rounded-[var(--radius-control)] bg-[var(--info-soft)] px-1.5 py-0.5 text-[13px] text-[var(--info)] shrink-0">自建</span>
                        )}
                      </div>
                      <div className="text-[13px] text-[var(--fg-3)] truncate">{ch.nowProgram}</div>
                    </div>
                  </div>
                  <div className="flex items-center gap-2 shrink-0">
                    <span className="tabular-nums text-[13px] text-[var(--fg-2)]">{ch.quality}</span>
                    {ch.custom && (
                      <button
                        type="button"
                        aria-label={`删除自建频道 ${ch.name}`}
                        onClick={(e) => handleDeleteCustom(e, ch)}
                        className="lg-press-sm rounded-[var(--radius-control)] p-1.5 text-[var(--fg-3)] hover:text-[var(--err)] hover:bg-[var(--err-soft)] cursor-pointer transition-colors"
                      >
                        <Trash2 className="h-4 w-4" />
                      </button>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        </div>
      </div>
    </section>
  );
}
