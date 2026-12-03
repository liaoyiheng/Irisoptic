import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  Activity,
  Airplay,
  Bookmark,
  Captions,
  Check,
  ChevronLeft,
  ChevronRight,
  Eye,
  EyeOff,
  FastForward,
  Gauge,
  Layers,
  ListVideo,
  Lock,
  Maximize2,
  MessageSquare,
  Minimize2,
  Pause,
  Play,
  Radio,
  RefreshCw,
  RotateCcw,
  RotateCw,
  Sliders,
  Smartphone,
  Sun,
  Unlock,
  Volume2,
  VolumeX,
  X,
  Zap,
} from 'lucide-react';
import {
  ART_URL,
  DANMAKU_POOL,
  INITIAL_DEVICES,
  PLAYER_LINES,
  type LiveChannel,
} from '../../data/catalog';
import {
  buildChapterMarks,
  computeProgressPct,
  formatTimecode,
  getBufferingDescriptor,
  resolvePhonePlayerMode,
  seekPosition,
  shouldShowNextEpisode,
  shouldShowSkipIntro,
  type BufferingTrigger,
  type TitleItem,
  type VideoOrientation,
} from '../../lib/tvboxLogic';
import type { PlatformId } from '../StageBar';
import {
  PlayerCenterOverlays,
  type BufferingStatus,
  type FlashNotice,
} from './PlayerCenterOverlays';

export interface PlayerTarget {
  mode: 'vod' | 'live';
  title?: TitleItem;
  channel?: LiveChannel;
  episode?: number;
  videoOrientation?: VideoOrientation;
}

type MorphTab = null | 'lines' | 'episodes' | 'cinema' | 'cast';
type AspectMode = 'fit' | 'cinema' | 'fill';

interface AvantGardePlayerProps {
  target: PlayerTarget;
  platform: PlatformId;
  favorite?: boolean;
  incognitoMode?: boolean;
  nativeHdrOutput?: boolean;
  onToggleNativeHdr?: () => void;
  onToggleFavorite?: (id: string) => void;
  onPhoneOrientationChange?: (orientation: VideoOrientation) => void;
  onClose: () => void;
  onEpisodeChange: (ep: number) => void;
  onNotify: (msg: string) => void;
}

const SPEEDS = [0.75, 1.0, 1.25, 1.5, 2.0];
const QUALITIES = ['原画', '4K', '1080P'] as const;
const SUB_TRACKS = ['简体 ASS', '中英双语', '关闭字幕'];
const AUDIO_TRACKS = ['Dolby Atmos 7.1.4', 'DTS-HD MA 5.1', 'AAC 2.0'];
const HDR_MODES = ['Dolby Vision 影院', 'HDR10 导演', 'SDR 自然'];
const PIPELINE_STEPS = ['目录', '解析', '分片', '硬解'];

export function AvantGardePlayer({
  target,
  platform,
  favorite = false,
  incognitoMode = false,
  nativeHdrOutput = true,
  onToggleNativeHdr,
  onToggleFavorite,
  onPhoneOrientationChange,
  onClose,
  onEpisodeChange,
  onNotify,
}: AvantGardePlayerProps) {
  const isLive = target.mode === 'live';
  const title = target.title;
  const channel = target.channel;
  const isPhone = platform === 'phone';

  const durationSec = isLive ? 3600 : title?.durationSec ?? 3600;
  const initialSec = useMemo(() => {
    if (isLive) return Math.round(durationSec * (channel?.pct ?? 0.55));
    if (title?.introEndSec && title.introEndSec > 20) {
      return title.pct ? Math.min(Math.round(durationSec * title.pct), durationSec - 120) : 18;
    }
    return Math.round(durationSec * (title?.pct ?? 0.24));
  }, [isLive, channel?.pct, durationSec, title?.introEndSec, title?.pct]);

  const [videoOrientation, setVideoOrientation] = useState<VideoOrientation>(
    target.videoOrientation ?? 'landscape'
  );
  const [userOrientationOverride, setUserOrientationOverride] = useState<VideoOrientation | null>(
    null
  );

  const phoneLayoutMode = isPhone
    ? resolvePhonePlayerMode(videoOrientation, userOrientationOverride)
    : null;
  const isPhoneLandscape = phoneLayoutMode === 'landscape-fullscreen';
  const isPhonePortraitHalf = phoneLayoutMode === 'portrait-half';
  const isPhonePortraitFull = phoneLayoutMode === 'portrait-fullscreen';

  useEffect(() => {
    if (!isPhone || !onPhoneOrientationChange) return;
    onPhoneOrientationChange(isPhoneLandscape ? 'landscape' : 'portrait');
  }, [isPhone, isPhoneLandscape, onPhoneOrientationChange]);

  const [playing, setPlaying] = useState(true);
  const [currentSec, setCurrentSec] = useState(initialSec);
  const [speed, setSpeed] = useState(1.0);
  const [muted, setMuted] = useState(false);
  const [volume, setVolume] = useState(82);
  const [brightness, setBrightness] = useState(96);
  const [lineIdx, setLineIdx] = useState(0);
  const [subIdx, setSubIdx] = useState(0);
  const [audioIdx, setAudioIdx] = useState(0);
  const [hdrIdx, setHdrIdx] = useState(0);
  const [aspect, setAspect] = useState<AspectMode>('fit');
  const [danmakuOn, setDanmakuOn] = useState(true);
  const [hudVisible, setHudVisible] = useState(true);
  const [zenMode, setZenMode] = useState(false);
  const [screenLocked, setScreenLocked] = useState(false);
  const [morphTab, setMorphTab] = useState<MorphTab>(null);
  const [castTarget, setCastTarget] = useState<string | null>(null);
  const [testingLines, setTestingLines] = useState(false);
  const [lineLatencies, setLineLatencies] = useState<number[]>(() => PLAYER_LINES.map((l) => l.ms));
  const [hoverTime, setHoverTime] = useState<{ pct: number; sec: number } | null>(null);
  const [flash, setFlash] = useState<FlashNotice | null>(null);
  const [activePillar, setActivePillar] = useState<'brightness' | 'volume' | null>(null);
  const [buffering, setBuffering] = useState<BufferingStatus | null>(null);
  const [qualityIdx, setQualityIdx] = useState(0);
  const [shortcutsOpen, setShortcutsOpen] = useState(false);

  const scrubRef = useRef<HTMLDivElement | null>(null);
  const flashTimeoutRef = useRef<number | null>(null);
  const flashIdRef = useRef(0);
  const pillarTimeoutRef = useRef<number | null>(null);
  const bufferConnectTimerRef = useRef<number | null>(null);
  const bufferDoneTimerRef = useRef<number | null>(null);
  const dragGestureRef = useRef<{
    side: 'brightness' | 'volume';
    startY: number;
    startVal: number;
  } | null>(null);

  const currentEp = target.episode ?? title?.ep ?? 1;
  const totalEps = title?.eps ?? 1;
  const activeLine = PLAYER_LINES[lineIdx] ?? PLAYER_LINES[0];
  const activeMs = lineLatencies[lineIdx] ?? activeLine.ms;

  const landscapeArtUrl = ART_URL[isLive ? channel?.bd ?? 'bd_polar' : title?.bd ?? 'bd_autumn'];
  const portraitArtUrl = ART_URL[title?.po ?? 'p_autumn'] ?? landscapeArtUrl;
  const activeFrameUrl = isPhonePortraitFull && !isLive ? portraitArtUrl : landscapeArtUrl;
  const chapters = useMemo(() => (title ? buildChapterMarks(title) : []), [title]);

  const clearBufferTimers = useCallback(() => {
    if (bufferConnectTimerRef.current) {
      window.clearTimeout(bufferConnectTimerRef.current);
      bufferConnectTimerRef.current = null;
    }
    if (bufferDoneTimerRef.current) {
      window.clearTimeout(bufferDoneTimerRef.current);
      bufferDoneTimerRef.current = null;
    }
  }, []);

  const triggerBuffering = useCallback(
    (
      trigger: BufferingTrigger,
      opts?: { lineOverrideIdx?: number; episodeOverride?: number; resumeAfter?: boolean }
    ) => {
      clearBufferTimers();
      const targetLine = PLAYER_LINES[opts?.lineOverrideIdx ?? lineIdx] ?? activeLine;
      const targetMs = lineLatencies[opts?.lineOverrideIdx ?? lineIdx] ?? activeMs;
      const qualityStr = isLive ? channel?.q ?? '4K 50fps' : targetLine.q;
      const desc = getBufferingDescriptor(
        trigger,
        isLive ? channel?.lines[0] ?? '直播主线' : targetLine.name,
        qualityStr,
        targetMs,
        opts?.episodeOverride ?? currentEp
      );

      setBuffering({
        phase: 'connecting',
        label: desc.connectingLabel,
        sublabel: isLive ? `${qualityStr} · ${targetMs} ms` : `${targetLine.codec} · ${targetMs} ms`,
      });

      bufferConnectTimerRef.current = window.setTimeout(() => {
        setBuffering({
          phase: 'buffering',
          label: desc.bufferingLabel,
          sublabel: isLive ? channel?.now : `${targetLine.name} · ${targetLine.bitrate}`,
        });
      }, desc.connectMs);

      bufferDoneTimerRef.current = window.setTimeout(() => {
        setBuffering(null);
        if (opts?.resumeAfter) setPlaying(true);
      }, desc.totalMs);
    },
    [activeLine, activeMs, channel?.lines, channel?.now, channel?.q, clearBufferTimers, currentEp, isLive, lineIdx, lineLatencies]
  );

  useEffect(() => {
    return () => {
      clearBufferTimers();
      if (flashTimeoutRef.current) window.clearTimeout(flashTimeoutRef.current);
      if (pillarTimeoutRef.current) window.clearTimeout(pillarTimeoutRef.current);
    };
  }, [clearBufferTimers]);

  const triggerFlash = useCallback(
    (label: string, kind: FlashNotice['kind'] = 'info') => {
      flashIdRef.current += 1;
      setFlash({ id: flashIdRef.current, label, kind });
      if (flashTimeoutRef.current) window.clearTimeout(flashTimeoutRef.current);
      flashTimeoutRef.current = window.setTimeout(() => setFlash(null), 820);
    },
    []
  );

  const flashPillar = useCallback((kind: 'brightness' | 'volume') => {
    setActivePillar(kind);
    if (pillarTimeoutRef.current) window.clearTimeout(pillarTimeoutRef.current);
    pillarTimeoutRef.current = window.setTimeout(() => setActivePillar(null), 1300);
  }, []);

  const prevTargetKeyRef = useRef<string | null>(null);
  useEffect(() => {
    const key = `${target.mode}:${title?.id ?? channel?.id ?? 'default'}:${currentEp}`;
    const isInitial = prevTargetKeyRef.current === null;
    const prevBase = prevTargetKeyRef.current?.split(':').slice(0, 2).join(':');
    const curBase = `${target.mode}:${title?.id ?? channel?.id ?? 'default'}`;
    prevTargetKeyRef.current = key;

    setCurrentSec(initialSec);
    setPlaying(true);
    setScreenLocked(false);

    if (isInitial || prevBase !== curBase) {
      setVideoOrientation(target.videoOrientation ?? 'landscape');
      setUserOrientationOverride(null);
      triggerBuffering('initial', { episodeOverride: currentEp, resumeAfter: true });
    } else {
      triggerBuffering('episode', { episodeOverride: currentEp, resumeAfter: true });
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [initialSec, currentEp, title?.id, channel?.id, target.mode]);

  useEffect(() => {
    if (!playing || buffering) return;
    const stepMs = Math.max(250, Math.round(1000 / speed));
    const timer = window.setInterval(() => {
      setCurrentSec((prev) => {
        if (prev + 1 >= durationSec) {
          if (!isLive && currentEp < totalEps) {
            onEpisodeChange(currentEp + 1);
            return 0;
          }
          return prev;
        }
        return prev + 1;
      });
    }, stepMs);
    return () => window.clearInterval(timer);
  }, [playing, buffering, speed, durationSec, isLive, currentEp, totalEps, onEpisodeChange]);

  const togglePlayPause = useCallback(() => {
    setPlaying((p) => !p);
  }, []);

  const performSeek = useCallback(
    (delta: number) => {
      if (isLive) return;
      setCurrentSec((s) => seekPosition(s, delta, durationSec));
      triggerFlash(delta > 0 ? `+${delta}s` : `${delta}s`, delta > 0 ? 'seek-fwd' : 'seek-back');
      triggerBuffering('seek');
    },
    [durationSec, isLive, triggerBuffering, triggerFlash]
  );

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.target instanceof HTMLInputElement || e.target instanceof HTMLTextAreaElement) return;
      if (e.key === 'Escape') {
        e.preventDefault();
        if (morphTab) setMorphTab(null);
        else onClose();
      } else if (e.key === ' ') {
        e.preventDefault();
        togglePlayPause();
      } else if (e.key === 'ArrowRight' && !isLive) {
        e.preventDefault();
        performSeek(10);
      } else if (e.key === 'ArrowLeft' && !isLive) {
        e.preventDefault();
        performSeek(-10);
      } else if (e.key === 'ArrowUp') {
        e.preventDefault();
        setMuted(false);
        setVolume((v) => Math.min(100, v + 8));
        flashPillar('volume');
      } else if (e.key === 'ArrowDown') {
        e.preventDefault();
        setVolume((v) => Math.max(0, v - 8));
        flashPillar('volume');
      } else if (e.key === '?' && platform === 'desktop') {
        e.preventDefault();
        setShortcutsOpen((v) => !v);
      } else if (e.key.toLowerCase() === 'm') {
        setMuted((m) => {
          triggerFlash(!m ? '已静音' : '恢复音量', !m ? 'mute' : 'unmute');
          return !m;
        });
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [morphTab, onClose, isLive, performSeek, togglePlayPause, triggerFlash, flashPillar, platform]);

  const progressPct = computeProgressPct(currentSec, durationSec);
  const showSkipIntro =
    !isLive && title ? shouldShowSkipIntro(currentSec, title.introEndSec) : false;
  const showNextEp =
    !isLive && title
      ? shouldShowNextEpisode(currentSec, title.outroStartSec, currentEp, totalEps)
      : false;

  const handleScrubPointer = (clientX: number) => {
    if (isLive || !scrubRef.current) return;
    const rect = scrubRef.current.getBoundingClientRect();
    const ratio = Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
    setCurrentSec(Math.round(ratio * durationSec));
    triggerBuffering('seek');
  };

  const handleScrubHover = (clientX: number) => {
    if (isLive || !scrubRef.current) return;
    const rect = scrubRef.current.getBoundingClientRect();
    const ratio = Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
    setHoverTime({ pct: ratio * 100, sec: Math.round(ratio * durationSec) });
  };

  const handleSelectLine = (idx: number) => {
    setLineIdx(idx);
    const chosen = PLAYER_LINES[idx];
    if (chosen) {
      triggerBuffering('line', { lineOverrideIdx: idx, resumeAfter: true });
      onNotify(`已切换线路：${chosen.name}`);
    }
  };

  const handleSmartLineTest = () => {
    setTestingLines(true);
    window.setTimeout(() => {
      const next = PLAYER_LINES.map((l, idx) => Math.max(8, l.ms + ((idx * 5 - 3) % 9)));
      setLineLatencies(next);
      const bestIdx = next.indexOf(Math.min(...next));
      setLineIdx(bestIdx);
      setTestingLines(false);
      triggerBuffering('line', { lineOverrideIdx: bestIdx, resumeAfter: true });
      onNotify(`已自动择优：${PLAYER_LINES[bestIdx].name}（${next[bestIdx]} ms）`);
    }, 420);
  };

  const handleTogglePhoneOrientation = () => {
    if (isPhoneLandscape) {
      setUserOrientationOverride('portrait');
      setMorphTab(null);
      setScreenLocked(false);
      onNotify(videoOrientation === 'portrait' ? '已切回竖屏全屏播放' : '已切换竖屏半屏模式');
    } else {
      setUserOrientationOverride('landscape');
      setMorphTab(null);
      onNotify('已切换横屏全屏播放');
    }
  };

  const handleSwitchVideoRatioDemo = (nextOrientation: VideoOrientation) => {
    setVideoOrientation(nextOrientation);
    setUserOrientationOverride(null);
    setMorphTab(null);
    setScreenLocked(false);
    triggerBuffering('manual', { resumeAfter: true });
    onNotify(
      nextOrientation === 'portrait'
        ? '已切换 9:16 竖屏片源 · 自动竖屏播放'
        : '已切换 16:9 横屏片源 · 自动横屏全屏'
    );
  };

  const handleStagePointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (screenLocked) return;
    const rect = e.currentTarget.getBoundingClientRect();
    const xRatio = (e.clientX - rect.left) / rect.width;
    if (xRatio < 0.16) {
      dragGestureRef.current = { side: 'brightness', startY: e.clientY, startVal: brightness };
    } else if (xRatio > 0.84) {
      dragGestureRef.current = { side: 'volume', startY: e.clientY, startVal: volume };
    }
  };

  const handleStagePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (screenLocked) return;
    if (!hudVisible && !zenMode) setHudVisible(true);
    const drag = dragGestureRef.current;
    if (!drag) return;
    const delta = Math.round((drag.startY - e.clientY) * 0.45);
    const nextVal = Math.max(0, Math.min(100, drag.startVal + delta));
    if (drag.side === 'brightness') {
      setBrightness(Math.max(40, nextVal));
      flashPillar('brightness');
    } else {
      setVolume(nextVal);
      if (nextVal > 0 && muted) setMuted(false);
      flashPillar('volume');
    }
  };

  const handleStagePointerUp = () => {
    dragGestureRef.current = null;
  };

  const handleStageTap = () => {
    if (screenLocked) {
      triggerFlash('屏幕已锁定，点击左侧解锁', 'lock');
      return;
    }
    if (morphTab) {
      setMorphTab(null);
      return;
    }
    if (zenMode) {
      setZenMode(false);
      setHudVisible(true);
      return;
    }
    togglePlayPause();
  };

  const showControls = hudVisible && !zenMode && !screenLocked;
  const activeStageOkCount = activeLine.stages.filter((s) => s.includes('✓')).length;
  const pausedCaption = isLive
    ? `${channel?.name ?? '直播'} · PAUSED`
    : `PAUSED · ${formatTimecode(currentSec)} / ${formatTimecode(durationSec)}`;

  // Reusable Reference Monitor Parameter Panel
  const renderPanelContent = (tab: Exclude<MorphTab, null>, compactPanel: boolean) => (
    <div className={compactPanel ? 'px-4 py-4' : 'px-6 py-5'}>
      <div className="mb-4 flex items-center justify-between gap-2">
        <div className="min-w-0">
          <h3 className="truncate text-[14.5px] font-bold tracking-[-0.015em] text-[#f4f3ee]">
            {tab === 'lines' && (compactPanel ? '线路调度' : '线路调度与链路诊断')}
            {tab === 'episodes' && `分集选择 · 共 ${totalEps} 集`}
            {tab === 'cinema' && '音画引擎与画幅比例'}
            {tab === 'cast' && 'AirPlay / DLNA 投屏'}
          </h3>
          <p className="font-tech mt-0.5 truncate text-[11.5px] text-[#f4f3ee]/55">
            {tab === 'lines' && `${activeLine.name} · ${activeMs} ms`}
            {tab === 'episodes' && `${title?.t} · 自动续播并同步进度`}
            {tab === 'cinema' &&
              (isPhone
                ? 'Android ExoPlayer 硬件解码管线'
                : 'Android ExoPlayer / Windows libmpv 硬件管线')}
            {tab === 'cast' && '局域网零转码直推当前 4K 原盘流'}
          </p>
        </div>

        <div className="flex shrink-0 items-center gap-1.5">
          {tab === 'lines' && (
            <>
              <button
                type="button"
                onClick={() => triggerBuffering('manual', { resumeAfter: true })}
                title="重新缓冲加载"
                className="flex h-7.5 shrink-0 items-center gap-1 whitespace-nowrap rounded-full border border-white/16 bg-white/8 px-3 text-[11.5px] font-medium text-white/88 transition-colors hover:border-white/35 hover:text-white"
              >
                <RefreshCw className="h-3 w-3 shrink-0" />
                <span>重连</span>
              </button>
              <button
                type="button"
                onClick={handleSmartLineTest}
                disabled={testingLines}
                className="btn-primary-cinema flex h-7.5 shrink-0 items-center gap-1 whitespace-nowrap rounded-full px-3 text-[11.5px] font-semibold disabled:opacity-50"
              >
                <Zap className="h-3 w-3 shrink-0" />
                <span>{testingLines ? '探测中…' : '测速择优'}</span>
              </button>
            </>
          )}
          <button
            type="button"
            onClick={() => setMorphTab(null)}
            aria-label="收起面板"
            className="flex h-7.5 w-7.5 shrink-0 items-center justify-center rounded-full border border-white/16 bg-white/8 text-white/82 transition-colors hover:border-white/35 hover:text-white"
          >
            <X className="h-3.5 w-3.5" />
          </button>
        </div>
      </div>

      {/* 1. LINES & 4-STAGE PIPELINE */}
      {tab === 'lines' && (
        <div>
          <div className="mb-3.5 grid grid-cols-4 items-center gap-1.5 border-y border-white/12 py-2.5">
            {PIPELINE_STEPS.map((step, i) => {
              const rawStage = activeLine.stages[i] ?? step;
              const ok = rawStage.includes('✓');
              const cleanStage = rawStage.replace(/[✓!]/g, '').trim();
              const stageLabel = compactPanel ? step : cleanStage || step;
              return (
                <div key={step} className="relative flex items-center gap-1.5">
                  <span
                    className={`font-tech flex h-5 w-5 shrink-0 items-center justify-center rounded-[3px] text-[10.5px] font-bold ${
                      ok ? 'bg-[#3cc878]/20 text-[#3cc878]' : 'bg-[#eab308]/20 text-[#eab308]'
                    }`}
                  >
                    {ok ? '✓' : '!'}
                  </span>
                  <div className="min-w-0 truncate whitespace-nowrap text-[12px] font-semibold text-[#f4f3ee]">
                    {stageLabel}
                  </div>
                  {i < 3 && !compactPanel && (
                    <div className="relative ml-auto h-[2px] w-7 overflow-hidden bg-white/15">
                      <div
                        className="animate-pipeline-flow h-full w-4"
                        style={{
                          background: activeStageOkCount >= 4 ? '#3cc878' : '#eab308',
                        }}
                      />
                    </div>
                  )}
                </div>
              );
            })}
          </div>

          <div
            className={`grid ${
              compactPanel ? 'grid-cols-1 divide-y divide-white/10' : 'grid-cols-2 gap-x-8'
            }`}
          >
            {PLAYER_LINES.map((line, idx) => {
              const active = idx === lineIdx;
              const ms = lineLatencies[idx];
              return (
                <button
                  key={line.id}
                  type="button"
                  onClick={() => handleSelectLine(idx)}
                  className="flex w-full items-center justify-between border-b border-white/10 py-2.5 text-left transition-colors hover:bg-white/[0.04]"
                >
                  <div className="min-w-0 pr-3">
                    <div className="flex items-center gap-1.5 text-[13px] font-semibold text-white">
                      {active && <Check className="h-3.5 w-3.5 shrink-0 text-[#7ae2ec]" />}
                      <span className="truncate">{line.name}</span>
                    </div>
                    <div className="font-tech mt-0.5 truncate text-[11px] text-white/55">
                      {line.q} · {line.bitrate}
                    </div>
                  </div>
                  <span
                    className={`font-tech shrink-0 text-[12px] font-semibold ${
                      ms < 60
                        ? 'text-[#34d399]'
                        : ms < 120
                          ? 'text-[#fbbf24]'
                          : 'text-white/55'
                    }`}
                  >
                    {ms} ms
                  </span>
                </button>
              );
            })}
          </div>
        </div>
      )}

      {/* 2. EPISODES GRID */}
      {tab === 'episodes' && (
        <div className={`grid gap-2 ${compactPanel ? 'grid-cols-4' : 'grid-cols-8'}`}>
          {Array.from({ length: totalEps }, (_, i) => i + 1).map((ep) => {
            const active = ep === currentEp;
            return (
              <button
                key={ep}
                type="button"
                onClick={() => {
                  onEpisodeChange(ep);
                  setMorphTab(null);
                  onNotify(`正在播放第 ${ep} 集`);
                }}
                className={`font-tech flex h-9.5 items-center justify-center rounded-[10px] text-[12.5px] font-medium ${
                  active
                    ? 'metal-thumb-cinema font-semibold'
                    : 'btn-cinema-frosted'
                }`}
              >
                {String(ep).padStart(2, '0')}
              </button>
            );
          })}
        </div>
      )}

      {/* 3. CINEMA & DECODER STUDIO */}
      {tab === 'cinema' && (
        <div className={`grid gap-4 ${compactPanel ? 'grid-cols-1' : 'grid-cols-2 gap-6'}`}>
          <div className="space-y-3.5">
            {isPhone && !isLive && (
              <div>
                <div className="mb-1.5 flex items-center gap-2 text-[12px] text-white/74">
                  <Smartphone className="h-3.5 w-3.5 text-[#7ae2ec]" />
                  <span>视频片源方向（自动适配横竖屏）</span>
                </div>
                <div className="metal-well-cinema grid grid-cols-2 rounded-full p-1">
                  <button
                    type="button"
                    onClick={() => handleSwitchVideoRatioDemo('landscape')}
                    className={`whitespace-nowrap rounded-full py-1.5 text-[12px] font-medium transition-colors ${
                      videoOrientation === 'landscape'
                        ? 'metal-thumb-cinema font-semibold'
                        : 'text-white/68 hover:text-white'
                    }`}
                  >
                    16:9 横屏片源
                  </button>
                  <button
                    type="button"
                    onClick={() => handleSwitchVideoRatioDemo('portrait')}
                    className={`whitespace-nowrap rounded-full py-1.5 text-[12px] font-medium transition-colors ${
                      videoOrientation === 'portrait'
                        ? 'metal-thumb-cinema font-semibold'
                        : 'text-white/68 hover:text-white'
                    }`}
                  >
                    9:16 竖屏片源
                  </button>
                </div>
              </div>
            )}

            <div>
              <div className="mb-1.5 flex items-center gap-2 text-[12px] text-white/74">
                <Layers className="h-3.5 w-3.5 shrink-0 text-[#7ae2ec]" />
                <span>银幕画幅比例</span>
              </div>
              <div className="metal-well-cinema grid grid-cols-3 rounded-full p-1">
                {(
                  [
                    { id: 'fit', label: '原始比例' },
                    { id: 'cinema', label: '2.39:1 影院' },
                    { id: 'fill', label: '铺满银幕' },
                  ] as const
                ).map((m) => (
                  <button
                    key={m.id}
                    type="button"
                    onClick={() => setAspect(m.id)}
                    className={`relative whitespace-nowrap rounded-full py-1.5 text-[12px] font-medium transition-colors duration-150 ${
                      aspect === m.id
                        ? 'font-semibold text-[#090a0e]'
                        : 'text-white/68 hover:text-white'
                    }`}
                  >
                    {aspect === m.id && (
                      <motion.span
                        layoutId="morph-aspect-block"
                        transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                        className="metal-thumb-cinema absolute inset-0 rounded-full"
                      />
                    )}
                    <span className="relative z-10">{m.label}</span>
                  </button>
                ))}
              </div>
            </div>

            <div>
              <div className="mb-1.5 flex items-center gap-2 text-[12px] text-white/74">
                <Gauge className="h-3.5 w-3.5 shrink-0 text-[#7ae2ec]" />
                <span>播放倍速</span>
              </div>
              <div className="metal-well-cinema grid grid-cols-5 rounded-full p-1">
                {SPEEDS.map((s) => (
                  <button
                    key={s}
                    type="button"
                    onClick={() => {
                      setSpeed(s);
                      triggerFlash(`${s}× 倍速`, 'info');
                    }}
                    className={`font-tech relative whitespace-nowrap rounded-full py-1.5 text-[11.5px] font-medium transition-colors duration-150 ${
                      speed === s
                        ? 'font-semibold text-[#090a0e]'
                        : 'text-white/68 hover:text-white'
                    }`}
                  >
                    {speed === s && (
                      <motion.span
                        layoutId="morph-speed-block"
                        transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                        className="metal-thumb-cinema absolute inset-0 rounded-full"
                      />
                    )}
                    <span className="relative z-10">{s}×</span>
                  </button>
                ))}
              </div>
            </div>
          </div>

          <div className="space-y-3.5">
            <div>
              <div className="mb-1.5 flex items-center gap-2 text-[12px] text-white/74">
                <Captions className="h-3.5 w-3.5 shrink-0 text-[#7ae2ec]" />
                <span>字幕轨道</span>
              </div>
              <div className="metal-well-cinema grid grid-cols-3 rounded-full p-1">
                {SUB_TRACKS.map((label, i) => (
                  <button
                    key={label}
                    type="button"
                    onClick={() => setSubIdx(i)}
                    className={`relative whitespace-nowrap rounded-full py-1.5 text-[12px] font-medium transition-colors duration-150 ${
                      subIdx === i
                        ? 'font-semibold text-[#090a0e]'
                        : 'text-white/68 hover:text-white'
                    }`}
                  >
                    {subIdx === i && (
                      <motion.span
                        layoutId="morph-sub-block"
                        transition={{ type: 'spring', stiffness: 460, damping: 36 }}
                        className="metal-thumb-cinema absolute inset-0 rounded-full"
                      />
                    )}
                    <span className="relative z-10">{label}</span>
                  </button>
                ))}
              </div>
            </div>

            <div className="flex flex-wrap items-center justify-between gap-2 border-t border-white/12 pt-3">
              <div className="flex shrink-0 items-center gap-1.5 whitespace-nowrap text-[12px] text-white/70">
                <Radio className="h-3.5 w-3.5 shrink-0 text-[#7ae2ec]" />
                <span>音轨与色彩</span>
              </div>
              <div className="flex flex-wrap items-center gap-2.5">
                <button
                  type="button"
                  onClick={() => setHdrIdx((i) => (i + 1) % HDR_MODES.length)}
                  className="whitespace-nowrap text-[12px] font-medium text-white hover:text-[#7ae2ec]"
                >
                  {HDR_MODES[hdrIdx]}
                </button>
                <span className="text-white/25">·</span>
                <button
                  type="button"
                  onClick={() => setAudioIdx((i) => (i + 1) % AUDIO_TRACKS.length)}
                  className="whitespace-nowrap text-[12px] font-medium text-white hover:text-[#7ae2ec]"
                >
                  {AUDIO_TRACKS[audioIdx]}
                </button>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* 4. AIRPLAY / DLNA CAST */}
      {tab === 'cast' && (
        <div className={`grid gap-x-8 ${compactPanel ? 'grid-cols-1' : 'grid-cols-2'}`}>
          {INITIAL_DEVICES.map((dev) => {
            const selected = castTarget === dev.name;
            return (
              <button
                key={dev.id}
                type="button"
                onClick={() => {
                  setCastTarget(dev.name);
                  setMorphTab(null);
                  onNotify(`已推送当前片源至 ${dev.name}`);
                }}
                className="flex w-full items-center justify-between gap-3 border-b border-white/10 py-3 text-left transition-colors hover:bg-white/[0.04]"
              >
                <div className="min-w-0 flex-1">
                  <div className="truncate text-[13.5px] font-semibold text-white">{dev.name}</div>
                  <div className="mt-0.5 truncate text-[12px] text-white/55">{dev.st}</div>
                </div>
                <span className="shrink-0 whitespace-nowrap text-[12.5px] font-semibold text-[#7ae2ec]">
                  {selected ? '播放中' : '推送'}
                </span>
              </button>
            );
          })}
        </div>
      )}
    </div>
  );

  // =========================================================================
  // MODE A: ANDROID PHONE PORTRAIT HALF-SCREEN (16:9 Video Top + Architectural Sheet Below)
  // =========================================================================
  if (isPhonePortraitHalf) {
    return (
      <motion.div
        initial={{ opacity: 0 }}
        animate={{ opacity: 1 }}
        exit={{ opacity: 0 }}
        transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
        data-testid="avant-garde-player"
        data-player-layout="phone-portrait-half"
        className="absolute inset-0 z-50 flex flex-col overflow-hidden bg-[#10100f] text-[#f4f3ee] select-none"
      >
        {/* Status Safe Top Strip */}
        <div className="flex h-10 shrink-0 items-center justify-between bg-black px-5 text-[11px] font-medium text-[#f4f3ee]/70">
          <span className="font-tech">9:41</span>
          <div className="h-4 w-20 rounded-full bg-[#161614] ring-1 ring-white/10" />
          <span className="font-tech">5G · 96%</span>
        </div>

        {/* Exact 16:9 Widescreen Video Monitor */}
        <div
          className="relative aspect-video w-full shrink-0 overflow-hidden border-b border-white/12 bg-black"
          onClick={togglePlayPause}
          onDoubleClick={(e) => {
            if (isLive) return;
            e.stopPropagation();
            const rect = e.currentTarget.getBoundingClientRect();
            performSeek(e.clientX - rect.left > rect.width / 2 ? 10 : -10);
          }}
        >
          <img
            src={landscapeArtUrl}
            alt={isLive ? channel?.name : title?.t}
            referrerPolicy="no-referrer"
            style={{ filter: `brightness(${brightness / 100})` }}
            className={`absolute inset-0 h-full w-full object-cover ${
              playing && !buffering ? 'animate-ken-burns' : 'animate-ken-burns-paused'
            }`}
          />

          <div
            aria-hidden="true"
            className="pointer-events-none absolute inset-0 z-10"
            style={{
              background:
                'linear-gradient(180deg, rgba(10,10,9,0.68) 0%, transparent 32%, transparent 62%, rgba(10,10,9,0.84) 100%)',
            }}
          />

          {/* Mini Top Bar inside 16:9 Monitor */}
          <div
            className="absolute top-0 right-0 left-0 z-30 flex items-center justify-between px-3 pt-2.5"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex min-w-0 items-center gap-2">
              <button
                type="button"
                onClick={onClose}
                aria-label="退出播放器"
                className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full border border-white/18 bg-[#0b0d14]/75 text-white backdrop-blur-md hover:bg-[#0b0d14]"
              >
                <ChevronLeft className="h-4 w-4" />
              </button>
              <span className="truncate text-[13px] font-semibold text-white">
                {isLive ? channel?.name : `${title?.t}${totalEps > 1 ? ` · 第 ${currentEp} 集` : ''}`}
              </span>
            </div>

            <button
              type="button"
              onClick={() => triggerBuffering('manual', { resumeAfter: true })}
              aria-label="重新缓冲"
              className="flex h-8 items-center gap-1 rounded-full border border-white/18 bg-[#0b0d14]/75 px-3 text-[11px] font-medium text-white/88 backdrop-blur-md hover:bg-[#0b0d14]"
            >
              <RefreshCw className="h-3 w-3" />
              <span className="font-tech">{activeMs}ms</span>
            </button>
          </div>

          <PlayerCenterOverlays
            playing={playing}
            buffering={buffering}
            flash={flash}
            pausedCaption={pausedCaption}
            compact
            onResume={() => setPlaying(true)}
          />

          {/* Mini Bottom Scrub & Fullscreen Expand Bar */}
          <div
            className="absolute right-0 bottom-0 left-0 z-30 flex items-center gap-2.5 px-3 pb-2.5"
            onClick={(e) => e.stopPropagation()}
          >
            <button
              type="button"
              onClick={togglePlayPause}
              aria-label={playing ? '暂停播放' : '开始播放'}
              className="btn-primary-cinema flex h-7.5 w-7.5 shrink-0 items-center justify-center rounded-full"
            >
              {playing ? (
                <Pause className="h-3.5 w-3.5 fill-current" />
              ) : (
                <Play className="ml-0.5 h-3.5 w-3.5 fill-current" />
              )}
            </button>

            <span className="font-tech shrink-0 text-[11px] text-white/85">
              {isLive ? 'LIVE' : formatTimecode(currentSec)}
            </span>

            <div
              ref={scrubRef}
              role="slider"
              tabIndex={0}
              aria-label="播放进度条"
              aria-valuemin={0}
              aria-valuemax={durationSec}
              aria-valuenow={currentSec}
              onClick={(e) => handleScrubPointer(e.clientX)}
              className="relative flex h-5 flex-1 cursor-pointer items-center"
            >
              <div className="relative h-[3px] w-full overflow-hidden rounded-full bg-white/24">
                <div
                  className="absolute inset-y-0 left-0 bg-white/32"
                  style={{ width: `${Math.min(100, progressPct + 14)}%` }}
                />
                {buffering && (
                  <div className="animate-buffer-shimmer absolute inset-y-0 left-0 w-1/3 bg-gradient-to-r from-transparent via-[#7ae2ec] to-transparent" />
                )}
                <div
                  className="prism-progress absolute inset-y-0 left-0"
                  style={{ width: `${progressPct}%` }}
                />
              </div>
              <div
                style={{ left: `${progressPct}%` }}
                className="pointer-events-none absolute top-1/2 h-2.5 w-2.5 -translate-x-1/2 -translate-y-1/2 rounded-full bg-white shadow-[0_0_8px_rgba(155,123,255,0.85)]"
              />
            </div>

            <span className="font-tech shrink-0 text-[11px] text-white/65">
              {isLive ? channel?.q : formatTimecode(durationSec)}
            </span>

            <button
              type="button"
              onClick={handleTogglePhoneOrientation}
              aria-label="切换横屏全屏播放"
              title="横屏全屏"
              className="flex h-7.5 w-7.5 shrink-0 items-center justify-center rounded-full border border-white/20 bg-[#0b0d14]/80 text-white hover:border-[#7ae2ec]"
            >
              <Maximize2 className="h-3.5 w-3.5" />
            </button>
          </div>
        </div>

        {/* Optical Dark Companion Control Sheet */}
        <div className="thin-scrollbar flex-1 space-y-5 overflow-y-auto px-4 pt-4 pb-8">
          <div className="flex items-start justify-between gap-3 border-b border-white/10 pb-4">
            <div className="min-w-0">
              <h2 className="truncate text-[18px] font-bold tracking-[-0.02em] text-white">
                {isLive ? `${channel?.no} · ${channel?.name}` : title?.t}
              </h2>
              <p className="font-tech mt-1 text-[11.5px] text-white/62">
                {isLive
                  ? `${channel?.now} · ${channel?.q}`
                  : `${title?.score} 分 · ${activeLine.q} · ${activeLine.codec} · ${activeMs} ms`}
              </p>
            </div>
            <button
              type="button"
              onClick={handleTogglePhoneOrientation}
              className="btn-primary-cinema flex h-8.5 shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full px-3.5 text-[12px] font-semibold"
            >
              <Maximize2 className="h-3.5 w-3.5 shrink-0" />
              <span>横屏全屏</span>
            </button>
          </div>

          {/* Quick Utility Row */}
          <div className="grid grid-cols-4 gap-2">
            {!isLive && title && onToggleFavorite && (
              <button
                type="button"
                onClick={() => onToggleFavorite(title.id)}
                className={`flex flex-col items-center justify-center gap-1 rounded-[12px] border py-2.5 text-[11px] font-medium transition-colors ${
                  favorite
                    ? 'border-[#7ae2ec]/60 bg-[#7ae2ec]/14 text-white'
                    : 'border-white/12 bg-white/[0.04] text-white/80 hover:bg-white/[0.08]'
                }`}
              >
                <Bookmark className={`h-4 w-4 ${favorite ? 'fill-[#7ae2ec] text-[#7ae2ec]' : ''}`} />
                <span>{favorite ? '已收藏' : '加入片单'}</span>
              </button>
            )}

            <button
              type="button"
              onClick={() => {
                setDanmakuOn((v) => !v);
                onNotify(!danmakuOn ? '已开启弹幕' : '已关闭弹幕');
              }}
              className={`flex flex-col items-center justify-center gap-1 rounded-[12px] border py-2.5 text-[11px] font-medium transition-colors ${
                danmakuOn
                  ? 'border-[#7ae2ec]/60 bg-[#7ae2ec]/14 text-white'
                  : 'border-white/12 bg-white/[0.04] text-white/80 hover:bg-white/[0.08]'
              }`}
            >
              <MessageSquare className={`h-4 w-4 ${danmakuOn ? 'text-[#7ae2ec]' : ''}`} />
              <span>{danmakuOn ? '弹幕开' : '弹幕关'}</span>
            </button>

            <button
              type="button"
              onClick={() => {
                setSpeed((s) => SPEEDS[(SPEEDS.indexOf(s) + 1) % SPEEDS.length]);
              }}
              className="flex flex-col items-center justify-center gap-1 rounded-[12px] border border-white/12 bg-white/[0.04] py-2.5 text-[11px] font-medium text-white/80 hover:bg-white/[0.08]"
            >
              <Gauge className="h-4 w-4 text-[#7ae2ec]" />
              <span className="font-tech">{speed}× 倍速</span>
            </button>

            {!isLive ? (
              <button
                type="button"
                onClick={() => handleSwitchVideoRatioDemo('portrait')}
                className="flex flex-col items-center justify-center gap-1 rounded-[12px] border border-white/12 bg-white/[0.04] py-2.5 text-[11px] font-medium text-white/80 hover:bg-white/[0.08]"
              >
                <Smartphone className="h-4 w-4 text-[#7ae2ec]" />
                <span>9:16 竖屏</span>
              </button>
            ) : (
              <button
                type="button"
                onClick={() => setMorphTab('cast')}
                className="flex flex-col items-center justify-center gap-1 rounded-[12px] border border-white/12 bg-white/[0.04] py-2.5 text-[11px] font-medium text-white/80 hover:bg-white/[0.08]"
              >
                <Airplay className="h-4 w-4 text-[#7ae2ec]" />
                <span>投屏</span>
              </button>
            )}
          </div>

          {/* Playback Lines Selector */}
          <div>
            <div className="mb-2.5 flex items-center justify-between">
              <span className="text-[13px] font-bold text-white">01. 播放线路调度</span>
              <button
                type="button"
                onClick={handleSmartLineTest}
                disabled={testingLines}
                className="shrink-0 whitespace-nowrap text-[12px] font-semibold text-[#7ae2ec] hover:underline disabled:opacity-50"
              >
                {testingLines ? '探测中…' : '智能测速择优'}
              </button>
            </div>
            <div className="grid grid-cols-2 gap-2">
              {PLAYER_LINES.map((line, idx) => {
                const active = idx === lineIdx;
                const ms = lineLatencies[idx];
                return (
                  <button
                    key={line.id}
                    type="button"
                    onClick={() => handleSelectLine(idx)}
                    className={`flex flex-col rounded-[12px] border px-3 py-2.5 text-left transition-colors ${
                      active
                        ? 'border-[#7ae2ec]/70 bg-[#7ae2ec]/14'
                        : 'border-white/12 bg-white/[0.04] hover:bg-white/[0.08]'
                    }`}
                  >
                    <div className="flex items-center justify-between gap-1">
                      <span className="truncate text-[12.5px] font-semibold text-white">
                        {line.name}
                      </span>
                      <span
                        className={`font-tech shrink-0 text-[11px] font-semibold ${
                          ms < 60 ? 'text-[#34d399]' : 'text-[#fbbf24]'
                        }`}
                      >
                        {ms}ms
                      </span>
                    </div>
                    <span className="font-tech mt-0.5 truncate text-[10.5px] text-white/55">
                      {line.q} · {line.bitrate}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>

          {/* Episode Grid */}
          {!isLive && totalEps > 1 && (
            <div>
              <div className="mb-2.5 flex items-center justify-between">
                <span className="text-[13px] font-bold text-white">
                  02. 选集 · 共 {totalEps} 集
                </span>
                <span className="font-tech text-[11px] text-white/50">
                  EP {String(currentEp).padStart(2, '0')}
                </span>
              </div>
              <div className="grid grid-cols-6 gap-2">
                {Array.from({ length: totalEps }, (_, i) => i + 1).map((ep) => {
                  const active = ep === currentEp;
                  return (
                    <button
                      key={ep}
                      type="button"
                      onClick={() => {
                        onEpisodeChange(ep);
                        onNotify(`正在播放第 ${ep} 集`);
                      }}
                      className={`font-tech flex h-9.5 items-center justify-center rounded-[10px] border text-[12.5px] font-medium transition-colors ${
                        active
                          ? 'border-white bg-white font-semibold text-[#090a0e]'
                          : 'border-white/12 bg-white/[0.04] text-white/80 hover:bg-white/[0.10]'
                      }`}
                    >
                      {String(ep).padStart(2, '0')}
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          {/* Synopsis */}
          {!isLive && title?.desc && (
            <div className="border-t border-white/10 pt-3.5">
              <div className="mb-1 text-[12.5px] font-bold text-[#f4f3ee]/85">剧情简介</div>
              <p className="text-[12.5px] leading-relaxed text-[#f4f3ee]/60">{title.desc}</p>
            </div>
          )}
        </div>
      </motion.div>
    );
  }

  // =========================================================================
  // MODE B: FULL-BLEED REFERENCE MONITOR CINEMA STAGE
  // Covers: TV (1920x1080), Desktop (1440x900), Phone Landscape (852x393), & Phone Vertical 9:16 (393x852)
  // =========================================================================
  return (
    <motion.div
      initial={{ opacity: 0 }}
      animate={{ opacity: 1 }}
      exit={{ opacity: 0 }}
      transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
      data-testid="avant-garde-player"
      data-player-layout={phoneLayoutMode ?? platform}
      className="absolute inset-0 z-50 flex flex-col overflow-hidden bg-[#050504] text-[#f4f3ee] select-none"
      onPointerMove={handleStagePointerMove}
      onPointerUp={handleStagePointerUp}
    >
      {/* Subtle Horizontal Camera Cutout for Android Phone Landscape (852x393) */}
      {isPhoneLandscape && (
        <div
          aria-hidden="true"
          className="pointer-events-none absolute top-1/2 left-2.5 z-40 h-14 w-2 -translate-y-1/2 rounded-full bg-black/85 ring-1 ring-white/12"
        />
      )}

      {/* Full-Bleed Borderless Video Frame (Strictly absolute inset-0 — Never Shifts!) */}
      <div
        className="relative flex-1 overflow-hidden"
        onPointerDown={handleStagePointerDown}
        onClick={handleStageTap}
        onDoubleClick={(e) => {
          if (isLive || screenLocked) return;
          e.stopPropagation();
          const rect = e.currentTarget.getBoundingClientRect();
          performSeek(e.clientX - rect.left > rect.width / 2 ? 10 : -10);
        }}
      >
        <img
          src={activeFrameUrl}
          alt={isLive ? channel?.name : title?.t}
          referrerPolicy="no-referrer"
          style={{ filter: `brightness(${brightness / 100})` }}
          className={`absolute inset-0 h-full w-full object-cover transition-transform duration-700 ${
            aspect === 'fill' ? 'scale-106' : ''
          } ${playing && !buffering ? 'animate-ken-burns' : 'animate-ken-burns-paused'}`}
        />

        {/* Cinema 2.39:1 Anamorphic Letterbox */}
        {!isPhonePortraitFull && (
          <>
            <motion.div
              animate={{ height: aspect === 'cinema' ? (isPhoneLandscape ? '10%' : '11.5%') : '0%' }}
              transition={{ type: 'spring', stiffness: 320, damping: 34 }}
              className="pointer-events-none absolute top-0 right-0 left-0 z-10 bg-black"
            />
            <motion.div
              animate={{ height: aspect === 'cinema' ? (isPhoneLandscape ? '10%' : '11.5%') : '0%' }}
              transition={{ type: 'spring', stiffness: 320, damping: 34 }}
              className="pointer-events-none absolute right-0 bottom-0 left-0 z-10 bg-black"
            />
          </>
        )}

        {/* Measured Reference Vignette */}
        <div
          aria-hidden="true"
          className={`pointer-events-none absolute inset-0 z-10 transition-opacity duration-250 ${
            showControls ? 'opacity-100' : 'opacity-20'
          }`}
          style={{
            background:
              'linear-gradient(180deg, rgba(10,10,9,0.68) 0%, transparent 24%, transparent 64%, rgba(10,10,9,0.86) 100%)',
          }}
        />

        {/* Brightness & Volume Optical Meter Bars */}
        <AnimatePresence>
          {activePillar === 'brightness' && (
            <motion.div
              initial={{ opacity: 0, x: -10 }}
              animate={{ opacity: 1, x: 0 }}
              exit={{ opacity: 0, x: -10 }}
              className="surface-player-dock pointer-events-none absolute top-1/2 left-8 z-30 flex -translate-y-1/2 flex-col items-center gap-2.5 rounded-full px-2.5 py-3.5"
            >
              <Sun className="h-4 w-4 text-[#7ae2ec]" />
              <div className="relative h-24 w-1 overflow-hidden rounded-full bg-white/20">
                <div
                  className="prism-progress absolute right-0 bottom-0 left-0 transition-[height] duration-100"
                  style={{ height: `${brightness}%` }}
                />
              </div>
              <span className="font-tech text-[11px] text-white/85">{brightness}</span>
            </motion.div>
          )}
          {activePillar === 'volume' && (
            <motion.div
              initial={{ opacity: 0, x: 10 }}
              animate={{ opacity: 1, x: 0 }}
              exit={{ opacity: 0, x: 10 }}
              className="surface-player-dock pointer-events-none absolute top-1/2 right-8 z-30 flex -translate-y-1/2 flex-col items-center gap-2.5 rounded-full px-2.5 py-3.5"
            >
              {muted || volume === 0 ? (
                <VolumeX className="h-4 w-4 text-white" />
              ) : (
                <Volume2 className="h-4 w-4 text-[#7ae2ec]" />
              )}
              <div className="relative h-24 w-1 overflow-hidden rounded-full bg-white/20">
                <div
                  className="prism-progress absolute right-0 bottom-0 left-0 transition-[height] duration-100"
                  style={{ height: `${muted ? 0 : volume}%` }}
                />
              </div>
              <span className="font-tech text-[11px] text-white/85">
                {muted ? 0 : volume}
              </span>
            </motion.div>
          )}
        </AnimatePresence>

        {/* Real-Time Danmaku Stream */}
        {danmakuOn && !isLive && (
          <div
            aria-hidden="true"
            className="pointer-events-none absolute inset-x-0 top-[15%] z-20 h-[28%] overflow-hidden"
          >
            {DANMAKU_POOL.slice(0, isPhone ? 3 : 6).map((text, idx) => (
              <div
                key={text}
                className="animate-danmaku absolute whitespace-nowrap font-medium text-[#f4f3ee]/86 drop-shadow-[0_1px_4px_rgba(0,0,0,0.88)]"
                style={{
                  top: `${idx * (isPhone ? 28 : 16)}%`,
                  fontSize: isPhone ? '12.5px' : '15px',
                  animationDuration: `${16 + (idx % 3) * 3}s`,
                  animationDelay: `-${(idx * 3.7 + 2.5) % 15}s`,
                  animationPlayState: playing && !buffering ? 'running' : 'paused',
                }}
              >
                {text}
              </div>
            ))}
          </div>
        )}

        {/* Crisp Cinema Subtitles */}
        {subIdx < 2 && !isLive && (
          <div
            className={`pointer-events-none absolute inset-x-6 z-20 flex flex-col items-center text-center transition-[bottom,opacity] duration-250 ${
              morphTab && !isPhoneLandscape
                ? 'bottom-[360px] opacity-25'
                : showControls
                  ? isPhoneLandscape
                    ? 'bottom-[94px]'
                    : isPhonePortraitFull
                      ? 'bottom-[130px]'
                      : 'bottom-[144px]'
                  : isPhoneLandscape
                    ? 'bottom-6'
                    : 'bottom-12'
            }`}
          >
            <p
              className={`max-w-2xl font-medium tracking-wide text-[#f4f3ee] drop-shadow-[0_2px_10px_rgba(0,0,0,0.95)] ${
                isPhone ? 'text-[13.5px]' : 'text-[21px]'
              }`}
            >
              “别回头，往前看，秋天的风吹过去，新的一季就开始了。”
            </p>
            {subIdx === 1 && (
              <p
                className={`mt-1 font-normal text-[#f4f3ee]/80 drop-shadow-[0_1px_6px_rgba(0,0,0,0.9)] ${
                  isPhone ? 'text-[11px]' : 'text-[13.5px]'
                }`}
              >
                Don&apos;t look back, once the autumn wind passes a new season begins.
              </p>
            )}
          </div>
        )}

        {/* Centered Reference Monitor Buffering / Paused / Flash Overlays */}
        <PlayerCenterOverlays
          playing={playing}
          buffering={buffering}
          flash={flash}
          pausedCaption={pausedCaption}
          compact={isPhone}
          suppressPauseBadge={Boolean(morphTab)}
          onResume={() => setPlaying(true)}
        />

        {/* Active Cast Readout */}
        <AnimatePresence>
          {castTarget && (
            <motion.div
              initial={{ opacity: 0, y: -10 }}
              animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0, y: -10 }}
              className={`surface-player-dock absolute left-1/2 z-30 flex -translate-x-1/2 items-center gap-3 rounded-full px-4 py-1.5 text-[12px] whitespace-nowrap text-white ${
                isPhoneLandscape ? 'top-14' : 'top-22'
              }`}
              onClick={(e) => e.stopPropagation()}
            >
              <Airplay className="h-3.5 w-3.5 text-[#34d399]" />
              <span>正在推送至 {castTarget}</span>
              <button
                type="button"
                onClick={() => {
                  setCastTarget(null);
                  onNotify('已断开投屏，恢复本机播放');
                }}
                className="font-semibold text-[#7ae2ec] hover:underline"
              >
                断开
              </button>
            </motion.div>
          )}
        </AnimatePresence>
      </div>

      {/* SCREEN LOCK UNLOCK BUTTON */}
      <AnimatePresence>
        {screenLocked && (
          <motion.button
            type="button"
            initial={{ opacity: 0, x: -10 }}
            animate={{ opacity: 1, x: 0 }}
            exit={{ opacity: 0, x: -10 }}
            onClick={(e) => {
              e.stopPropagation();
              setScreenLocked(false);
              setHudVisible(true);
              triggerFlash('已解锁屏幕', 'lock');
            }}
            aria-label="解锁播放控制"
            className="btn-cinema-frosted absolute top-1/2 left-7 z-40 flex h-11 w-11 -translate-y-1/2 items-center justify-center rounded-full text-[#7ae2ec]"
          >
            <Unlock className="h-4.5 w-4.5" />
          </motion.button>
        )}
      </AnimatePresence>

      {/* TOP BROADCAST MONITOR HEADER */}
      <AnimatePresence>
        {showControls && (
          <motion.div
            initial={{ opacity: 0, y: -10 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: -10 }}
            transition={{ duration: 0.18, ease: [0.16, 1, 0.3, 1] }}
            className={`absolute top-0 right-0 left-0 z-30 flex items-center justify-between gap-3 ${
              isPhoneLandscape
                ? 'px-8 pt-3.5 pb-2'
                : isPhonePortraitFull
                  ? 'px-4 pt-12 pb-3'
                  : 'px-8 pt-6 pb-4'
            }`}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex min-w-0 items-center gap-3">
              <button
                type="button"
                onClick={onClose}
                aria-label="退出播放器"
                className={`btn-cinema-frosted flex shrink-0 items-center justify-center rounded-full text-white ${
                  isPhone ? 'h-9 w-9' : 'h-10 w-10'
                }`}
              >
                <ChevronLeft className={isPhone ? 'h-4.5 w-4.5' : 'h-5 w-5'} />
              </button>

              <div className="min-w-0">
                <div className="flex items-center gap-2">
                  <h2
                    className={`font-cinema-title truncate font-bold tracking-[-0.025em] text-white ${
                      isPhone ? 'text-[16px]' : 'text-[22px]'
                    }`}
                  >
                    {isLive ? `${channel?.no} · ${channel?.name}` : title?.t}
                  </h2>
                  {!isLive && totalEps > 1 && (
                    <span className="font-tech shrink-0 text-[12px] font-medium text-[#7ae2ec]">
                      EP {String(currentEp).padStart(2, '0')}
                    </span>
                  )}
                  {isLive && (
                    <span className="font-tech shrink-0 text-[11.5px] font-semibold text-[#7ae2ec]">
                      LIVE
                    </span>
                  )}
                </div>
                <p className="font-tech mt-0.5 truncate text-[11px] text-white/66">
                  {isLive
                    ? `${channel?.now} · ${channel?.q} · 18 ms`
                    : `${activeLine.q} · ${activeLine.codec} · ${activeMs} ms`}
                </p>
              </div>
            </div>

            <div className="metal-well-cinema flex shrink-0 items-center gap-0.5 rounded-full p-1">
              {isPhone && (
                <button
                  type="button"
                  onClick={
                    isPhonePortraitFull
                      ? () => handleSwitchVideoRatioDemo('landscape')
                      : handleTogglePhoneOrientation
                  }
                  aria-label={isPhoneLandscape ? '切换竖屏模式' : '切换横屏播放'}
                  title={isPhoneLandscape ? '切换竖屏小窗' : '切回 16:9 横屏'}
                  className="flex h-8 shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full px-3 text-[12px] font-medium text-white/88 transition-colors hover:bg-white/10 hover:text-white"
                >
                  {isPhoneLandscape ? (
                    <>
                      <Minimize2 className="h-3.5 w-3.5 shrink-0 text-[#7ae2ec]" />
                      <span>竖屏</span>
                    </>
                  ) : (
                    <>
                      <Maximize2 className="h-3.5 w-3.5 shrink-0 text-[#7ae2ec]" />
                      <span>16:9 横屏</span>
                    </>
                  )}
                </button>
              )}

              {isPhoneLandscape && (
                <button
                  type="button"
                  onClick={() => {
                    setMorphTab(null);
                    setScreenLocked(true);
                    triggerFlash('已锁定屏幕', 'lock');
                  }}
                  aria-label="锁定屏幕"
                  title="锁屏防误触"
                  className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full text-white/80 transition-colors hover:bg-white/10 hover:text-white"
                >
                  <Lock className="h-3.5 w-3.5" />
                </button>
              )}

              {!isLive && !isPhonePortraitFull && (
                <button
                  type="button"
                  onClick={() => {
                    setDanmakuOn((v) => !v);
                    onNotify(!danmakuOn ? '已开启实时弹幕' : '已关闭实时弹幕');
                  }}
                  aria-label="切换实时弹幕"
                  aria-pressed={danmakuOn}
                  className={`flex shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full text-[12px] font-medium transition-colors duration-150 ${
                    isPhoneLandscape ? 'h-8 px-3' : 'h-8.5 px-3.5'
                  } ${
                    danmakuOn
                      ? 'metal-thumb-cinema font-semibold'
                      : 'text-white/75 hover:bg-white/10 hover:text-white'
                  }`}
                >
                  <MessageSquare className="h-3.5 w-3.5 shrink-0" />
                  <span>弹幕</span>
                </button>
              )}

              {!isPhonePortraitFull && (
                <button
                  type="button"
                  onClick={() => setMorphTab((cur) => (cur === 'cast' ? null : 'cast'))}
                  aria-label="投屏推送"
                  className={`flex shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full text-[12px] font-medium transition-colors duration-150 ${
                    isPhoneLandscape ? 'h-8 px-3' : 'h-8.5 px-3.5'
                  } ${
                    morphTab === 'cast' || castTarget
                      ? 'metal-thumb-cinema font-semibold'
                      : 'text-white/75 hover:bg-white/10 hover:text-white'
                  }`}
                >
                  <Airplay className="h-3.5 w-3.5 shrink-0" />
                  {!isPhoneLandscape && <span>投屏</span>}
                </button>
              )}

              <button
                type="button"
                onClick={() => {
                  setMorphTab(null);
                  setZenMode(true);
                }}
                aria-label="进入纯净观影模式"
                title="纯净观影"
                className={`flex items-center justify-center rounded-full text-white/75 transition-colors duration-150 hover:bg-white/10 hover:text-white ${
                  isPhone ? 'h-8 w-8' : 'h-8.5 w-8.5'
                }`}
              >
                <EyeOff className="h-4 w-4" />
              </button>
            </div>
          </motion.div>
        )}
      </AnimatePresence>

      {/* VERTICAL 9:16 PHONE RIGHT-SIDE ERGONOMIC ACTION RAIL */}
      <AnimatePresence>
        {showControls && isPhonePortraitFull && !morphTab && (
          <motion.div
            initial={{ opacity: 0, x: 12 }}
            animate={{ opacity: 1, x: 0 }}
            exit={{ opacity: 0, x: 12 }}
            className="absolute right-3.5 bottom-[198px] z-30 flex flex-col items-center gap-2.5"
            onClick={(e) => e.stopPropagation()}
          >
            {title && onToggleFavorite && (
              <button
                type="button"
                onClick={() => onToggleFavorite(title.id)}
                aria-label="加入或移出片单"
                className="flex flex-col items-center gap-1 text-[11px] font-medium text-white/90"
              >
                <span
                  className={`flex h-10 w-10 items-center justify-center rounded-full ${
                    favorite ? 'metal-thumb-cinema' : 'btn-cinema-frosted'
                  }`}
                >
                  <Bookmark className={`h-4 w-4 ${favorite ? 'fill-current' : ''}`} />
                </span>
                <span>{favorite ? '已藏' : '片单'}</span>
              </button>
            )}

            <button
              type="button"
              onClick={() => {
                setDanmakuOn((v) => !v);
                onNotify(!danmakuOn ? '已开启实时弹幕' : '已关闭实时弹幕');
              }}
              aria-label="切换实时弹幕"
              className="flex flex-col items-center gap-1 text-[11px] font-medium text-white/90"
            >
              <span
                className={`flex h-10 w-10 items-center justify-center rounded-full ${
                  danmakuOn ? 'metal-thumb-cinema' : 'btn-cinema-frosted'
                }`}
              >
                <MessageSquare className="h-4 w-4" />
              </span>
              <span>弹幕</span>
            </button>

            <button
              type="button"
              onClick={() => setMorphTab('lines')}
              aria-label="切换线路"
              className="flex flex-col items-center gap-1 text-[11px] font-medium text-white/90"
            >
              <span className="btn-cinema-frosted flex h-10 w-10 items-center justify-center rounded-full">
                <Activity className="h-4 w-4 text-[#7ae2ec]" />
              </span>
              <span className="font-tech">{activeMs}ms</span>
            </button>

            <button
              type="button"
              onClick={() => setMorphTab('cinema')}
              aria-label="音画与方向设置"
              className="flex flex-col items-center gap-1 text-[11px] font-medium text-white/90"
            >
              <span className="btn-cinema-frosted flex h-10 w-10 items-center justify-center rounded-full">
                <Sliders className="h-4 w-4" />
              </span>
              <span>音画</span>
            </button>
          </motion.div>
        )}
      </AnimatePresence>

      {/* Restore HUD Button in Pure Cinema Mode */}
      <AnimatePresence>
        {zenMode && !screenLocked && (
          <motion.button
            type="button"
            initial={{ opacity: 0, y: 10 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: 10 }}
            onClick={(e) => {
              e.stopPropagation();
              setZenMode(false);
              setHudVisible(true);
            }}
            aria-label="显示播放控制栏"
            className="btn-cinema-frosted absolute right-6 bottom-6 z-30 flex items-center gap-2 whitespace-nowrap rounded-full px-4 py-2 text-[12.5px] font-medium text-white/88 hover:text-white"
          >
            <Eye className="h-3.5 w-3.5 shrink-0" />
            <span>恢复控台</span>
          </motion.button>
        )}
      </AnimatePresence>

      {/* SMART SKIP INTRO / NEXT EPISODE */}
      <AnimatePresence>
        {showControls && !morphTab && (showSkipIntro || showNextEp) && (
          <motion.div
            initial={{ opacity: 0, x: 14 }}
            animate={{ opacity: 1, x: 0 }}
            exit={{ opacity: 0, x: 14 }}
            transition={{ duration: 0.18 }}
            className={`absolute z-30 ${
              isPhoneLandscape
                ? 'right-8 bottom-24'
                : isPhonePortraitFull
                  ? 'right-4 bottom-36'
                  : 'right-10 bottom-36'
            }`}
            onClick={(e) => e.stopPropagation()}
          >
            {showSkipIntro && title && (
              <button
                type="button"
                onClick={() => {
                  setCurrentSec(title.introEndSec);
                  triggerFlash('已跳过片头', 'seek-fwd');
                  triggerBuffering('seek');
                  onNotify(`已定位至正片 ${formatTimecode(title.introEndSec)}`);
                }}
                className="btn-cinema-frosted flex items-center gap-2 whitespace-nowrap rounded-full px-4 py-2 text-[12px] font-semibold text-white"
              >
                <FastForward className="h-3.5 w-3.5 shrink-0 text-[#7ae2ec]" />
                <span>跳过片头 · {formatTimecode(title.introEndSec)}</span>
              </button>
            )}
            {showNextEp && (
              <button
                type="button"
                onClick={() => {
                  onEpisodeChange(currentEp + 1);
                  onNotify(`切换至第 ${currentEp + 1} 集`);
                }}
                className="btn-cinema-frosted flex items-center gap-2 whitespace-nowrap rounded-full px-4 py-2 text-[12px] font-semibold text-white"
              >
                <span>下一集 · 第 {currentEp + 1} 集</span>
                <ChevronRight className="h-4 w-4 shrink-0 text-[#7ae2ec]" />
              </button>
            )}
          </motion.div>
        )}
      </AnimatePresence>

      {/* RIGHT-SIDE SLIDE-OVER MONITOR DRAWER FOR PHONE LANDSCAPE (852x393) */}
      <AnimatePresence>
        {isPhoneLandscape && morphTab && (
          <motion.aside
            key={`phone-land-drawer-${morphTab}`}
            initial={{ x: 360, opacity: 0 }}
            animate={{ x: 0, opacity: 1 }}
            exit={{ x: 360, opacity: 0 }}
            transition={{ type: 'spring', stiffness: 440, damping: 38 }}
            aria-label="播放器参数面板"
            className="surface-player-dock thin-scrollbar absolute inset-y-0 right-0 z-50 w-[376px] max-w-[85%] overflow-y-auto border-l border-white/15"
            onClick={(e) => e.stopPropagation()}
          >
            {renderPanelContent(morphTab, true)}
          </motion.aside>
        )}
      </AnimatePresence>

      {/* BOTTOM REFERENCE MONITOR SCRUB + DIRECTOR TRANSPORT DECK */}
      <AnimatePresence>
        {showControls && !(isPhoneLandscape && morphTab) && (
          <motion.div
            initial={{ opacity: 0, y: 14 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: 14 }}
            transition={{ duration: 0.18, ease: [0.16, 1, 0.3, 1] }}
            className={`absolute right-0 bottom-0 left-0 z-40 flex flex-col items-center ${
              isPhoneLandscape
                ? 'px-8 pb-3.5'
                : isPhonePortraitFull
                  ? 'px-4 pb-6'
                  : 'px-10 pb-6'
            }`}
            onClick={(e) => e.stopPropagation()}
          >
            {/* PRECISION VERMILION TIMECODE SCRUBBER */}
            {(!morphTab || isPhoneLandscape) && (
              <div
                className={`relative w-full ${
                  isPhoneLandscape ? 'mb-2.5' : isPhonePortraitFull ? 'mb-3' : 'mb-3 max-w-[960px]'
                }`}
              >
                {/* Chapter Hover Preview Plate (TV / Desktop) */}
                <AnimatePresence>
                  {hoverTime && !isLive && !isPhone && (
                    <motion.div
                      initial={{ opacity: 0, y: 6 }}
                      animate={{ opacity: 1, y: 0 }}
                      exit={{ opacity: 0, y: 4 }}
                      transition={{ duration: 0.12 }}
                      style={{ left: `clamp(84px, ${hoverTime.pct}%, calc(100% - 84px))` }}
                      className="surface-player-dock pointer-events-none absolute -top-28 -translate-x-1/2 overflow-hidden rounded-[4px] p-1"
                    >
                      <div className="relative h-[68px] w-36 overflow-hidden rounded-[2px]">
                        <img
                          src={landscapeArtUrl}
                          alt=""
                          referrerPolicy="no-referrer"
                          className="h-full w-full object-cover brightness-95"
                        />
                        <div className="absolute inset-x-0 bottom-0 bg-gradient-to-t from-black/92 to-transparent px-2 py-1 text-center text-[#f4f3ee]">
                          <div className="font-tech text-[12px] font-semibold leading-tight">
                            {formatTimecode(hoverTime.sec)}
                          </div>
                          {chapters.length > 0 && (
                            <div className="truncate text-[10.5px] text-white/75">
                              {[...chapters].reverse().find((c) => hoverTime.sec >= c.sec)?.label ??
                                '片头'}
                            </div>
                          )}
                        </div>
                      </div>
                    </motion.div>
                  )}
                </AnimatePresence>

                <div className="flex items-center gap-3">
                  <span className="font-tech w-12 shrink-0 text-right text-[11.5px] font-medium text-[#f4f3ee]/85">
                    {isLive ? 'LIVE' : formatTimecode(currentSec)}
                  </span>

                  <div
                    ref={scrubRef}
                    role="slider"
                    tabIndex={0}
                    aria-label="播放进度条"
                    aria-valuemin={0}
                    aria-valuemax={durationSec}
                    aria-valuenow={currentSec}
                    onClick={(e) => handleScrubPointer(e.clientX)}
                    onMouseMove={(e) => handleScrubHover(e.clientX)}
                    onMouseLeave={() => setHoverTime(null)}
                    className="group relative flex h-6 flex-1 cursor-pointer items-center"
                  >
                    <div className="relative h-[3px] w-full overflow-hidden rounded-full bg-white/22 transition-[height] duration-150 group-hover:h-[5px]">
                      <div
                        className="absolute inset-y-0 left-0 bg-white/30"
                        style={{ width: `${Math.min(100, progressPct + 14)}%` }}
                      />
                      {buffering && (
                        <div className="animate-buffer-shimmer absolute inset-y-0 left-0 w-1/3 bg-gradient-to-r from-transparent via-[#7ae2ec] to-transparent" />
                      )}
                      <div
                        className="prism-progress absolute inset-y-0 left-0 transition-[width] duration-150"
                        style={{ width: `${progressPct}%` }}
                      />
                    </div>

                    {!isLive &&
                      chapters.map((ch) => {
                        const pct = computeProgressPct(ch.sec, durationSec);
                        return (
                          <span
                            key={ch.label}
                            title={`${ch.label} (${formatTimecode(ch.sec)})`}
                            style={{ left: `${pct}%` }}
                            className="pointer-events-none absolute top-1/2 h-2.5 w-[1.5px] -translate-x-1/2 -translate-y-1/2 bg-black/80"
                          />
                        );
                      })}

                    {/* Calibrated Optical Playhead Dot */}
                    <div
                      style={{ left: `${progressPct}%` }}
                      className="pointer-events-none absolute top-1/2 h-3.5 w-3.5 -translate-x-1/2 -translate-y-1/2 rounded-full bg-white shadow-[0_0_12px_rgba(155,123,255,0.9)] transition-transform duration-150 group-hover:scale-125"
                    />
                  </div>

                  <span className="font-tech w-14 shrink-0 text-[11.5px] font-medium text-white/65">
                    {isLive ? channel?.q : `-${formatTimecode(durationSec - currentSec)}`}
                  </span>
                </div>
              </div>
            )}

            {/* OPTICAL LIQUID-GLASS TRANSPORT DECK */}
            <div
              className={`surface-player-dock flex flex-col overflow-hidden rounded-[18px] ${
                morphTab && !isPhoneLandscape
                  ? isPhonePortraitFull
                    ? 'w-full'
                    : 'w-[820px] max-w-full'
                  : isPhoneLandscape || isPhonePortraitFull
                    ? 'w-full'
                    : 'w-auto min-w-[660px]'
              }`}
            >
              {/* Expanded Parameter Deck (TV / Desktop / Phone Portrait Fullscreen) */}
              {morphTab && !isPhoneLandscape && (
                <div
                  key={morphTab}
                  aria-label="播放器参数面板"
                  className="animate-sheet-in border-b border-white/12"
                >
                  <div className="thin-scrollbar max-h-[300px] overflow-y-auto">
                    {renderPanelContent(morphTab, isPhonePortraitFull)}
                  </div>
                </div>
              )}

              {/* TRANSPORT CONTROL BAR */}
              <div
                className={`flex items-center justify-between gap-2 ${
                  isPhoneLandscape ? 'px-3 py-2' : isPhonePortraitFull ? 'px-3 py-2' : 'px-4 py-2.5'
                }`}
              >
                {/* Left Playback & Audio Cluster */}
                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    onClick={togglePlayPause}
                    aria-label={playing ? '暂停播放' : '开始播放'}
                    className={`btn-primary-cinema flex items-center justify-center rounded-full ${
                      isPhoneLandscape ? 'h-8.5 w-8.5' : 'h-9.5 w-9.5'
                    }`}
                  >
                    {playing ? (
                      <Pause className="h-4 w-4 fill-current" />
                    ) : (
                      <Play className="ml-0.5 h-4 w-4 fill-current" />
                    )}
                  </button>

                  {!isLive && (
                    <>
                      <button
                        type="button"
                        onClick={() => performSeek(-10)}
                        aria-label="快退 10 秒"
                        className="flex h-8.5 w-8.5 items-center justify-center rounded-full text-white/82 transition-colors hover:bg-white/12 hover:text-white"
                      >
                        <RotateCcw className="h-4 w-4" />
                      </button>
                      <button
                        type="button"
                        onClick={() => performSeek(10)}
                        aria-label="快进 10 秒"
                        className="flex h-8.5 w-8.5 items-center justify-center rounded-full text-white/82 transition-colors hover:bg-white/12 hover:text-white"
                      >
                        <RotateCw className="h-4 w-4" />
                      </button>
                    </>
                  )}

                  {isPhoneLandscape && !isLive && (
                    <button
                      type="button"
                      onClick={() => {
                        const next = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.length];
                        setSpeed(next);
                        triggerFlash(`${next}× 倍速`, 'info');
                      }}
                      aria-label="切换播放倍速"
                      className="font-tech ml-0.5 flex h-8 items-center rounded-full px-2.5 text-[11.5px] font-medium text-white/85 hover:bg-white/12 hover:text-white"
                    >
                      {speed}×
                    </button>
                  )}

                  {!isPhone && (
                    <div className="ml-1.5 flex items-center gap-2 border-l border-white/14 pl-2.5">
                      <button
                        type="button"
                        onClick={() => {
                          setMuted((m) => !m);
                          flashPillar('volume');
                        }}
                        aria-label={muted ? '取消静音' : '静音'}
                        className="flex h-8 w-8 items-center justify-center rounded-full text-white/82 transition-colors hover:bg-white/12 hover:text-white"
                      >
                        {muted || volume === 0 ? (
                          <VolumeX className="h-4 w-4" />
                        ) : (
                          <Volume2 className="h-4 w-4" />
                        )}
                      </button>
                      <input
                        type="range"
                        min={0}
                        max={100}
                        value={muted ? 0 : volume}
                        aria-label="音量调节"
                        onChange={(e) => {
                          const v = Number(e.target.value);
                          setVolume(v);
                          if (v > 0 && muted) setMuted(false);
                          flashPillar('volume');
                        }}
                        className="cinema-range w-20 cursor-pointer"
                      />
                    </div>
                  )}
                </div>

                {/* Right Parameter Triggers */}
                <div className="flex shrink-0 items-center gap-1">
                  {isPhoneLandscape && !isLive && (
                    <button
                      type="button"
                      onClick={() => handleSwitchVideoRatioDemo('portrait')}
                      aria-label="预览 9:16 竖屏片源"
                      title="切换 9:16 竖屏片源"
                      className="flex h-8 shrink-0 items-center gap-1 whitespace-nowrap rounded-full px-2.5 text-[11.5px] font-medium text-[#7ae2ec] transition-colors hover:bg-white/12"
                    >
                      <Smartphone className="h-3.5 w-3.5 shrink-0" />
                      <span className="font-tech">9:16</span>
                    </button>
                  )}

                  <button
                    type="button"
                    onClick={() => setMorphTab((cur) => (cur === 'lines' ? null : 'lines'))}
                    aria-label="线路与四段诊断"
                    className={`flex shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full text-[12px] font-medium transition-colors duration-150 ${
                      isPhoneLandscape ? 'h-8 px-3' : 'h-8.5 px-3.5'
                    } ${
                      morphTab === 'lines'
                        ? 'metal-thumb-cinema font-semibold'
                        : 'text-white/85 hover:bg-white/12 hover:text-white'
                    }`}
                  >
                    <Activity className="h-3.5 w-3.5 shrink-0" />
                    <span className="font-tech text-[11.5px]">
                      {isPhone ? `${activeMs}ms` : `线路 · ${activeMs}ms`}
                    </span>
                  </button>

                  {!isLive && totalEps > 1 && (
                    <button
                      type="button"
                      onClick={() => setMorphTab((cur) => (cur === 'episodes' ? null : 'episodes'))}
                      aria-label="选集列表"
                      className={`flex shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full text-[12px] font-medium transition-colors duration-150 ${
                        isPhoneLandscape ? 'h-8 px-3' : 'h-8.5 px-3.5'
                      } ${
                        morphTab === 'episodes'
                          ? 'metal-thumb-cinema font-semibold'
                          : 'text-white/85 hover:bg-white/12 hover:text-white'
                      }`}
                    >
                      <ListVideo className="h-3.5 w-3.5 shrink-0" />
                      <span className="font-tech text-[11.5px]">
                        {isPhone ? `${currentEp}/${totalEps}` : `选集 · ${currentEp}/${totalEps}`}
                      </span>
                    </button>
                  )}

                  {!isPhone && (
                    <button
                      type="button"
                      onClick={() => {
                        const next = (qualityIdx + 1) % QUALITIES.length;
                        setQualityIdx(next);
                        triggerFlash(`画质：${QUALITIES[next]}`, 'info');
                      }}
                      className="font-tech flex h-8.5 shrink-0 items-center rounded-full px-3 text-[11.5px] font-semibold text-white/85 transition-colors hover:bg-white/12 hover:text-white"
                    >
                      {QUALITIES[qualityIdx]}
                    </button>
                  )}

                  {platform === 'desktop' && (
                    <>
                      <button
                        type="button"
                        onClick={() => {
                          onToggleNativeHdr?.();
                          triggerFlash(nativeHdrOutput ? '关闭原生 HDR' : '开启原生 HDR10', 'info');
                        }}
                        className={`font-tech flex h-8.5 shrink-0 items-center rounded-full px-2.5 text-[11px] font-semibold transition-colors ${
                          nativeHdrOutput
                            ? 'bg-[#7ae2ec]/20 text-[#7ae2ec]'
                            : 'text-white/65 hover:bg-white/12 hover:text-white'
                        }`}
                      >
                        HDR
                      </button>
                      <button
                        type="button"
                        onClick={() => setShortcutsOpen((v) => !v)}
                        aria-label="快捷键一览"
                        title="快捷键一览 (?)"
                        className="font-tech flex h-8.5 w-8.5 shrink-0 items-center justify-center rounded-full text-[12px] font-bold text-white/75 hover:bg-white/12 hover:text-white"
                      >
                        ?
                      </button>
                    </>
                  )}

                  {incognitoMode && (
                    <span className="font-tech shrink-0 rounded-full bg-white/12 px-2.5 py-1 text-[10.5px] font-semibold text-[#7ae2ec]">
                      无痕
                    </span>
                  )}

                  <button
                    type="button"
                    onClick={() => setMorphTab((cur) => (cur === 'cinema' ? null : 'cinema'))}
                    aria-label="音画与解码设置"
                    className={`flex shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full text-[12px] font-medium transition-colors duration-150 ${
                      isPhoneLandscape ? 'h-8 px-3' : 'h-8.5 px-3.5'
                    } ${
                      morphTab === 'cinema'
                        ? 'metal-thumb-cinema font-semibold'
                        : 'text-white/85 hover:bg-white/12 hover:text-white'
                    }`}
                  >
                    <Sliders className="h-3.5 w-3.5 shrink-0" />
                    {!isPhonePortraitFull && (
                      <span>{isPhoneLandscape ? '音画' : '音画与解码'}</span>
                    )}
                  </button>
                </div>
              </div>
            </div>
          </motion.div>
        )}
      </AnimatePresence>

      {/* DESKTOP KEYBOARD SHORTCUTS CHEAT SHEET (?) */}
      <AnimatePresence>
        {shortcutsOpen && (
          <motion.div
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            onClick={(e) => {
              e.stopPropagation();
              setShortcutsOpen(false);
            }}
            className="absolute inset-0 z-50 flex items-center justify-center bg-black/65 backdrop-blur-sm"
          >
            <div
              onClick={(e) => e.stopPropagation()}
              className="surface-player-dock w-[460px] max-w-[92%] rounded-[20px] p-6 text-white"
            >
              <div className="mb-4 flex items-center justify-between">
                <h3 className="text-[16px] font-bold">桌面端播放器快捷键 (libmpv)</h3>
                <button
                  type="button"
                  onClick={() => setShortcutsOpen(false)}
                  className="btn-cinema-frosted flex h-8 w-8 items-center justify-center rounded-full"
                >
                  <X className="h-4 w-4" />
                </button>
              </div>
              <div className="grid grid-cols-2 gap-2.5 text-[12.5px]">
                {[
                  ['Space', '播放 / 暂停'],
                  ['← / →', '快退 / 快进 10 秒'],
                  ['↑ / ↓', '调节音量 ±8%'],
                  ['M', '静音切换'],
                  ['?', '打开 / 关闭快捷键表'],
                  ['Esc', '收起抽屉 / 退出播放'],
                ].map(([k, v]) => (
                  <div
                    key={k}
                    className="flex items-center justify-between rounded-[10px] bg-white/[0.06] px-3 py-2"
                  >
                    <kbd className="font-tech rounded bg-white/14 px-2 py-0.5 text-[11px] font-semibold text-[#7ae2ec]">
                      {k}
                    </kbd>
                    <span className="text-white/80">{v}</span>
                  </div>
                ))}
              </div>
            </div>
          </motion.div>
        )}
      </AnimatePresence>
    </motion.div>
  );
}
