import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  AlertTriangle, ArrowLeft, ChevronDown, Cpu, EyeOff, FastForward,
  Layers, ListVideo, Lock, Maximize2, MessageSquareText, Monitor,
  Pause, PictureInPicture2, Play, QrCode, RefreshCw, Rewind,
  SlidersHorizontal, Sparkles, Sun, Unlock, Volume2, VolumeX, X,
} from 'lucide-react';
import type { IrisStore } from '../../state/useIrisStore';
import type { AspectMode, PlayerSession, TitleItem } from '../../types/iris';
import { DanmakuLayer } from './DanmakuLayer';
import { PlayerSettingsOverlay } from './PlayerSettingsOverlay';

export interface CinemaPlayerViewProps { store: IrisStore; mode: 'tv' | 'desktop' | 'tablet' | 'phone'; }

const PIP_LABELS: Record<PlayerSession['pipStyle'], string> = { compact: '精简条', cover: '大画面', danmaku: '弹幕预览', queue: '选集队列' };
const CHAPTERS = ['序幕 · 信号唤醒', '第一幕 · 夜色线索', '第二幕 · 轨道交汇', '终章 · 黎明余韵'];
const SUBTITLE_LINES = [
  { zh: '城市边缘的霓虹倒影在雨幕里渐渐拉长。', en: 'Neon reflections at the edge of the city stretch across the rain.' },
  { zh: '如果信号穿透平流层，我们还能听见彼此的回声。', en: 'If the signal pierces the stratosphere, we can still hear each other.' },
  { zh: '别急着关掉接收器，真正的频率刚刚开始对齐。', en: 'Do not shut down the receiver yet; the true frequency is just aligning.' },
  { zh: '所有的等待，都会在这一帧光影落定后得到答案。', en: 'Every moment of waiting finds its answer once this frame settles.' },
];

function formatTime(sec: number): string {
  const s = Math.max(0, Math.floor(sec));
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60);
  const pad = (n: number) => String(n).padStart(2, '0');
  return h > 0 ? `${h}:${pad(m)}:${pad(s % 60)}` : `${pad(m)}:${pad(s % 60)}`;
}

function getAspectClass(aspect: AspectMode): string {
  if (aspect === 'fill') return 'w-full h-full object-cover';
  if (aspect === '16:9') return 'aspect-video max-h-full max-w-full w-full object-cover';
  if (aspect === '4:3') return 'aspect-[4/3] max-h-full max-w-full h-full object-cover';
  return 'w-full h-full object-contain';
}

function PipFloatingView({ store, session, activeTitle, filterStyle }: {
  store: IrisStore; session: PlayerSession; activeTitle?: TitleItem; filterStyle: string;
}) {
  const prefs = store.playerPrefs;
  const progressPct = session.durationSec > 0 ? Math.min(100, (session.currentSec / session.durationSec) * 100) : 0;
  const episodes = activeTitle?.lines.find((l) => l.id === session.lineId)?.episodes ?? activeTitle?.lines[0]?.episodes ?? [];
  const isCompact = session.pipStyle === 'compact';

  return (
    <motion.div
      initial={{ opacity: 0, y: 20, scale: 0.96 }}
      animate={{ opacity: 1, y: 0, scale: 1 }}
      className={`fixed bottom-5 right-5 z-[60] dark-forced lg-popover overflow-hidden border border-white/20 ${isCompact ? 'w-[388px] max-w-[92vw] rounded-[18px] p-3' : 'w-[420px] max-w-[94vw] rounded-[20px]'}`}
    >
      {isCompact ? (
        <>
          <div className="flex items-center gap-3">
            <img src={session.poster} alt={session.title} className="w-12 h-12 rounded-[10px] object-cover shrink-0 border border-white/15" style={{ filter: filterStyle }} />
            <div className="min-w-0 flex-1">
              <div className="text-[14px] font-semibold text-white truncate">{session.title}</div>
              <div className="text-[13px] text-[var(--fg-3)] tabular-nums truncate">{formatTime(session.currentSec)} / {formatTime(session.durationSec)} · {PIP_LABELS[session.pipStyle]}</div>
            </div>
            <div className="flex items-center gap-1 shrink-0">
              <button type="button" onClick={store.togglePlay} aria-label="播放暂停" className="p-2 rounded-full bg-white/15 text-white hover:bg-white/25 lg-press-sm">{session.playing ? <Pause className="w-4 h-4" /> : <Play className="w-4 h-4" />}</button>
              <button type="button" onClick={store.cyclePipStyle} title="切换画中画形态" className="p-2 rounded-full bg-white/10 text-[var(--fg-2)] hover:text-white lg-press-sm"><Layers className="w-4 h-4" /></button>
              <button type="button" onClick={() => store.setPipMode(false)} title="恢复全屏" className="p-2 rounded-full bg-white/10 text-[var(--fg-2)] hover:text-white lg-press-sm"><Maximize2 className="w-4 h-4" /></button>
              <button type="button" onClick={store.closePlayer} title="关闭播放器" className="p-2 rounded-full bg-white/10 text-[var(--fg-2)] hover:text-white lg-press-sm"><X className="w-4 h-4" /></button>
            </div>
          </div>
          <div className="absolute bottom-0 left-0 right-0 h-[3px] bg-white/10"><div className="h-full bg-[var(--accent)] transition-[width] duration-200" style={{ width: `${progressPct}%` }} /></div>
        </>
      ) : (
        <>
          <div className="relative aspect-video bg-black overflow-hidden">
            <img src={session.backdrop} alt={session.title} className="w-full h-full object-cover" style={{ filter: filterStyle }} />
            <div className="absolute inset-0 bg-gradient-to-t from-black/75 via-transparent to-black/45 pointer-events-none" />
            <DanmakuLayer enabled={session.pipStyle === 'danmaku' || prefs.danmakuDefaultOn} playing={session.playing} opacity={prefs.danmakuOpacity} density={Math.min(70, prefs.danmakuDensity)} speed={prefs.danmakuSpeed} reducedMotion={store.motionSpeed === 'reduced'} />
            <div className="absolute top-2.5 left-3 right-3 flex items-center justify-between gap-2 z-20">
              <button type="button" onClick={store.cyclePipStyle} className="lg-capsule px-2.5 py-1 text-[13px] font-medium text-white flex items-center gap-1.5 lg-press-sm"><Layers className="w-3.5 h-3.5 text-[var(--accent)]" /> {PIP_LABELS[session.pipStyle]}</button>
              <div className="flex items-center gap-1.5">
                <button type="button" onClick={() => store.setPipMode(false)} title="恢复全屏" className="p-1.5 rounded-full bg-black/55 border border-white/20 text-white lg-press-sm"><Maximize2 className="w-4 h-4" /></button>
                <button type="button" onClick={store.closePlayer} title="关闭" className="p-1.5 rounded-full bg-black/55 border border-white/20 text-white lg-press-sm"><X className="w-4 h-4" /></button>
              </div>
            </div>
            <div className="absolute bottom-2.5 left-3 right-3 flex items-center justify-between gap-3 z-20">
              <div className="min-w-0">
                <div className="text-[14px] font-semibold text-white truncate">{session.title}</div>
                <div className="text-[13px] text-white/75 tabular-nums">{formatTime(session.currentSec)} / {formatTime(session.durationSec)}</div>
              </div>
              <button type="button" onClick={store.togglePlay} className="p-2 rounded-full bg-[var(--accent)] text-white shadow-md lg-press-sm shrink-0">{session.playing ? <Pause className="w-4 h-4" /> : <Play className="w-4 h-4" />}</button>
            </div>
            <div className="absolute bottom-0 left-0 right-0 h-[3px] bg-white/15 z-20"><div className="h-full bg-[var(--accent)]" style={{ width: `${progressPct}%` }} /></div>
          </div>
          {session.pipStyle === 'queue' && (
            <div className="p-3 max-h-[164px] overflow-y-auto iris-scroll space-y-1.5 bg-black/35 border-t border-white/10">
              <div className="text-[13px] text-[var(--fg-3)] px-1">快捷选集队列</div>
              {episodes.length > 0 ? episodes.map((ep) => (
                <button key={ep.index} type="button" onClick={() => store.switchPlayerEpisode(ep.index)} className={`w-full flex items-center justify-between px-3 py-1.5 rounded-[10px] text-[13px] transition-colors ${ep.index === session.episodeIndex ? 'bg-[var(--accent-soft)] text-white border border-[var(--accent)]/50' : 'bg-white/[0.05] text-[var(--fg-2)] hover:bg-white/[0.1]'}`}>
                  <span className="truncate">{ep.label}{ep.title ? ` · ${ep.title}` : ''}</span>
                  <span className="tabular-nums text-[var(--fg-3)] ml-2">{formatTime(ep.durationSec)}</span>
                </button>
              )) : <div className="text-[13px] text-[var(--fg-2)] px-2 py-1">{session.subtitle}</div>}
            </div>
          )}
        </>
      )}
    </motion.div>
  );
}

export function CinemaPlayerView({ store, mode }: CinemaPlayerViewProps) {
  const session = store.playerSession;
  const prefs = store.playerPrefs;
  const reducedMotion = store.motionSpeed === 'reduced';
  const tv = mode === 'tv';
  const btnMotion = tv ? 'lg-tv-focusable' : 'lg-press-sm';

  const [hudVisible, setHudVisible] = useState(true);
  const [zenMode, setZenMode] = useState(false);
  const [screenLocked, setScreenLocked] = useState(false);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [episodesOpen, setEpisodesOpen] = useState(false);
  const [volume, setVolume] = useState(72);
  const [muted, setMuted] = useState(false);
  const [localBrightness, setLocalBrightness] = useState(100);
  const [scrubbing, setScrubbing] = useState(false);
  const [scrubSec, setScrubSec] = useState<number | null>(null);
  const [hoverScrub, setHoverScrub] = useState<{ pct: number; sec: number } | null>(null);
  const [gesturePill, setGesturePill] = useState<{ kind: 'vol' | 'bright' | 'seek'; text: string } | null>(null);
  const [tvVolumeBarOpen, setTvVolumeBarOpen] = useState(false);
  const [pullDownDy, setPullDownDy] = useState(0);

  const scrubberRef = useRef<HTMLDivElement | null>(null);
  const timersRef = useRef<{ hud?: number; pill?: number; tvVol?: number }>({});
  const tapMetaRef = useRef<{ time: number; x: number }>({ time: 0, x: 0 });
  const dragRef = useRef<{ active: boolean; kind: 'bright' | 'vol' | 'pull' | null; startY: number; startVal: number; moved: boolean }>({ active: false, kind: null, startY: 0, startVal: 0, moved: false });

  const flashPill = useCallback((kind: 'vol' | 'bright' | 'seek', text: string) => {
    setGesturePill({ kind, text }); window.clearTimeout(timersRef.current.pill);
    timersRef.current.pill = window.setTimeout(() => setGesturePill(null), 950);
  }, []);
  const flashTvVolume = useCallback((nextVol: number) => {
    setVolume(nextVol); setMuted(nextVol === 0); setTvVolumeBarOpen(true); window.clearTimeout(timersRef.current.tvVol);
    timersRef.current.tvVol = window.setTimeout(() => setTvVolumeBarOpen(false), 1800);
  }, []);
  const pokeHud = useCallback(() => {
    setHudVisible(true); window.clearTimeout(timersRef.current.hud);
    if (session?.playing && !settingsOpen && !episodesOpen) timersRef.current.hud = window.setTimeout(() => setHudVisible(false), 3600);
  }, [session?.playing, settingsOpen, episodesOpen]);
  useEffect(() => { pokeHud(); return () => { Object.values(timersRef.current).forEach((id) => window.clearTimeout(id)); }; }, [pokeHud]);
  useEffect(() => {
    if (!session || !session.playing || session.errorState || store.engineeringState === 'buffering' || store.engineeringState === 'error') return;
    const id = window.setInterval(() => store.seekPlayer(session.currentSec + prefs.speed >= session.durationSec ? 0 : session.currentSec + prefs.speed), 1000);
    return () => window.clearInterval(id);
  }, [session, prefs.speed, store]);

  useEffect(() => {
    if (!session || session.pipMode) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        if (settingsOpen) setSettingsOpen(false);
        else if (episodesOpen) setEpisodesOpen(false);
        else if (zenMode) setZenMode(false);
        else store.closePlayer();
        return;
      }
      if (screenLocked) return;
      if (e.key === ' ') { e.preventDefault(); store.togglePlay(); pokeHud(); }
      else if (e.key === 'ArrowLeft' || e.key === 'ArrowRight') {
        e.preventDefault();
        const delta = e.key === 'ArrowLeft' ? -10 : 10;
        store.seekPlayer(session.currentSec + delta);
        flashPill('seek', delta > 0 ? '+10s' : '-10s');
      } else if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
        e.preventDefault();
        const nextV = Math.max(0, Math.min(100, volume + (e.key === 'ArrowUp' ? 8 : -8)));
        if (tv) flashTvVolume(nextV);
        else { setVolume(nextV); setMuted(nextV === 0); flashPill('vol', `${nextV}%`); }
      } else if ((e.key === 'm' || e.key === 'M') && mode === 'desktop') {
        setMuted((p) => { flashPill('vol', !p ? '已静音' : `${volume}%`); return !p; });
      } else if ((e.key === 'f' || e.key === 'F') && mode === 'desktop') setZenMode((p) => !p);
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [session, settingsOpen, episodesOpen, zenMode, screenLocked, volume, tv, mode, store, pokeHud, flashPill, flashTvVolume]);

  const activeTitle = useMemo(() => (session?.titleId ? store.catalog.find((t) => t.id === session.titleId) : undefined), [session?.titleId, store.catalog]);
  const activeChannel = useMemo(() => (session?.liveId ? store.liveChannels.find((c) => c.id === session.liveId) : undefined), [session?.liveId, store.liveChannels]);

  if (!session) return null;

  const filterStyle = `brightness(${Math.round((prefs.brightness * localBrightness) / 100)}%) contrast(${prefs.contrast}%) saturate(${prefs.saturation}%)`;
  if (session.pipMode) return <PipFloatingView store={store} session={session} activeTitle={activeTitle} filterStyle={filterStyle} />;

  const displaySec = scrubSec ?? session.currentSec;
  const playedPct = session.durationSec > 0 ? Math.min(100, (displaySec / session.durationSec) * 100) : 0;
  const introPct = session.durationSec > 0 ? Math.min(25, (prefs.introSec / session.durationSec) * 100) : 0;
  const outroPct = session.durationSec > 0 ? Math.min(25, (prefs.outroSec / session.durationSec) * 100) : 0;
  const subItem = SUBTITLE_LINES[Math.floor(displaySec / 14) % SUBTITLE_LINES.length];
  const hasError = Boolean(session.errorState) || store.engineeringState === 'error';
  const isBuffering = store.engineeringState === 'buffering' && !hasError;
  const showHud = hudVisible && !zenMode && !screenLocked;
  const currentEpisodes = activeTitle?.lines.find((l) => l.id === session.lineId)?.episodes ?? activeTitle?.lines[0]?.episodes ?? [];

  const computeSec = (clientX: number) => {
    const rect = scrubberRef.current?.getBoundingClientRect();
    if (!rect || rect.width <= 0) return { pct: 0, sec: 0 };
    const pct = Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
    return { pct: pct * 100, sec: Math.round(pct * session.durationSec) };
  };

  const onStageDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (e.button !== 0 || (mode !== 'phone' && mode !== 'tablet')) return;
    if (screenLocked) { pokeHud(); return; }
    const rect = e.currentTarget.getBoundingClientRect();
    const kind = e.clientY - rect.top < 72 ? 'pull' : e.clientX - rect.left < rect.width * 0.45 ? 'bright' : e.clientX - rect.left > rect.width * 0.55 ? 'vol' : null;
    dragRef.current = { active: Boolean(kind), kind, startY: e.clientY, startVal: kind === 'bright' ? localBrightness : volume, moved: false };
  };

  const onStageMove = (e: React.PointerEvent<HTMLDivElement>) => {
    pokeHud();
    const d = dragRef.current;
    if (!d.active || !d.kind) return;
    const dy = e.clientY - d.startY;
    if (Math.abs(dy) < 12 && !d.moved) return;
    d.moved = true;
    if (d.kind === 'pull') setPullDownDy(Math.max(0, Math.min(140, dy)));
    else if (d.kind === 'bright') {
      const next = Math.max(40, Math.min(125, Math.round(d.startVal - dy * 0.35)));
      setLocalBrightness(next); flashPill('bright', `${next}%`);
    } else if (d.kind === 'vol') {
      const next = Math.max(0, Math.min(100, Math.round(d.startVal - dy * 0.4)));
      setVolume(next); setMuted(next === 0); flashPill('vol', `${next}%`);
    }
  };

  const onStageUp = (e: React.PointerEvent<HTMLDivElement>) => {
    const d = dragRef.current;
    if (d.moved && d.kind === 'pull' && pullDownDy > 90) { setPullDownDy(0); dragRef.current.active = false; store.closePlayer(); return; }
    setPullDownDy(0);
    if (d.moved) { dragRef.current.active = false; return; }
    dragRef.current.active = false;
    if (screenLocked) { pokeHud(); return; }
    const now = Date.now();
    const rect = e.currentTarget.getBoundingClientRect();
    if ((mode === 'phone' || mode === 'tablet') && now - tapMetaRef.current.time < 280 && Math.abs(e.clientX - tapMetaRef.current.x) < 60) {
      const fwd = e.clientX - rect.left > rect.width / 2;
      store.seekPlayer(session.currentSec + (fwd ? 10 : -10));
      flashPill('seek', fwd ? '+10s' : '-10s');
      tapMetaRef.current.time = 0;
      return;
    }
    tapMetaRef.current = { time: now, x: e.clientX };
    if (mode === 'desktop') store.togglePlay();
    else setHudVisible((v) => !v);
  };

  return (
    <div className={`fixed inset-0 z-50 bg-black dark-forced select-none overflow-hidden ${tv ? 'tv-scale' : ''} ${reducedMotion ? 'reduced-motion' : ''}`} style={{ transform: pullDownDy > 0 ? `translateY(${pullDownDy * 0.45}px)` : undefined }} onPointerMove={pokeHud}>
      {/* Layer 1: Cinema Video Stage */}
      <div className="absolute inset-0 flex items-center justify-center bg-black cursor-pointer" onPointerDown={onStageDown} onPointerMove={onStageMove} onPointerUp={onStageUp}>
        <img src={session.backdrop} alt={session.title} draggable={false} className={`${getAspectClass(prefs.aspect)} transition-[transform,filter] duration-700 ${session.playing && !reducedMotion ? 'scale-[1.03]' : 'scale-100'}`} style={{ filter: filterStyle }} />
        <div className="absolute inset-0 pointer-events-none" style={{ background: 'radial-gradient(circle at 50% 48%, transparent 38%, rgba(0, 0, 0, 0.56) 100%)' }} />
        {prefs.aspect === 'cinema239' && <><div className="pointer-events-none absolute top-0 left-0 right-0 h-[11%] bg-black z-[5]" /><div className="pointer-events-none absolute bottom-0 left-0 right-0 h-[11%] bg-black z-[5]" /></>}
        {!session.playing && !hasError && !isBuffering && !session.requiresPan && (
          <div className="pointer-events-none absolute inset-0 bg-black/28 flex items-center justify-center z-20">
            <div className="lg-crystalline w-20 h-20 rounded-full flex items-center justify-center text-white shadow-2xl"><Play className="w-8 h-8 ml-1 fill-white" /></div>
          </div>
        )}
      </div>

      {/* Layer 2: Danmaku */}
      <DanmakuLayer enabled={prefs.danmakuDefaultOn} playing={session.playing && !hasError && !isBuffering} opacity={prefs.danmakuOpacity} density={prefs.danmakuDensity} speed={prefs.danmakuSpeed} reducedMotion={reducedMotion} />

      {/* Layer 3: Simulated Subtitles */}
      {prefs.subtitleTrack !== '关闭字幕' && !hasError && (
        <div className={`pointer-events-none absolute left-6 right-6 z-20 flex flex-col items-center text-center transition-[bottom] duration-200 ${showHud ? 'bottom-28 md:bottom-32' : 'bottom-8 md:bottom-12'}`}>
          <div className="px-4 py-1.5 rounded-[12px] bg-black/48 backdrop-blur-md border border-white/10 max-w-[780px]" style={{ textShadow: '0 1px 3px rgba(0,0,0,0.9)' }}>
            <div className="text-[16px] md:text-[18px] font-medium text-white leading-snug">{subItem.zh}</div>
            {prefs.subtitleTrack === '双语对照字幕' && <div className="text-[13px] md:text-[14px] text-white/80 mt-0.5">{subItem.en}</div>}
            {(prefs.externalSubName || prefs.subtitleDelaySec !== 0) && (
              <div className="text-[13px] text-white/65 mt-0.5 tabular-nums">
                {prefs.externalSubName ? `外挂: ${prefs.externalSubName}` : ''}{prefs.externalSubName && prefs.subtitleDelaySec !== 0 ? ' · ' : ''}
                {prefs.subtitleDelaySec !== 0 ? `同步 ${prefs.subtitleDelaySec > 0 ? '+' : ''}${prefs.subtitleDelaySec.toFixed(1)}s` : ''}
              </div>
            )}
          </div>
        </div>
      )}

      {/* Layer 4A: Top HUD */}
      <div className={`absolute top-0 left-0 right-0 z-30 p-4 md:px-7 md:pt-5 bg-gradient-to-b from-black/80 via-black/38 to-transparent transition-opacity duration-200 ${showHud ? 'opacity-100 pointer-events-auto' : 'opacity-0 pointer-events-none'}`}>
        {(mode === 'phone' || mode === 'tablet') && (
          <div className="flex flex-col items-center mb-2 pointer-events-none">
            <div className="w-10 h-1 rounded-full bg-white/40" />
            {pullDownDy > 16 && <span className="text-[13px] text-white/90 mt-1 flex items-center gap-1"><ChevronDown className="w-3.5 h-3.5" /> {pullDownDy > 90 ? '松手退出播放' : '继续下拉退出'}</span>}
          </div>
        )}
        <div className="flex items-center justify-between gap-3">
          <div className="flex items-center gap-3 min-w-0">
            <button type="button" onClick={store.closePlayer} className={`lg-capsule px-3.5 py-2 text-[14px] font-medium text-white flex items-center gap-1.5 shrink-0 ${btnMotion}`}><ArrowLeft className="w-4 h-4" /> 返回</button>
            <div className="min-w-0">
              <div className="text-[16px] md:text-[18px] font-semibold text-white truncate">{session.title}</div>
              <div className="text-[13px] text-[var(--fg-2)] truncate">{session.subtitle} · {session.lineName} · {prefs.engine}</div>
            </div>
          </div>
          <div className="flex items-center gap-2 shrink-0">
            {mode === 'desktop' && prefs.nativeHdrDesktop && <span className="lg-capsule px-3 py-1.5 text-[13px] font-medium text-[#ffd89c] hidden md:inline-flex items-center gap-1.5"><Sparkles className="w-3.5 h-3.5" /> Native HDR (gpu-next D3D11)</span>}
            {tv && <button type="button" onClick={() => flashTvVolume(volume)} className="lg-tv-focusable lg-capsule px-3 py-1.5 text-[13px] text-white flex items-center gap-1.5"><Volume2 className="w-4 h-4" /> 固定音量条</button>}
            {!tv && <button type="button" onClick={() => { setScreenLocked(true); store.notify('已锁定屏幕触控'); }} title="锁屏防误触" className="lg-capsule p-2.5 text-white lg-press-sm"><Lock className="w-4 h-4" /></button>}
            <button type="button" onClick={() => setZenMode(true)} title="禅模式 (隐藏全部 HUD)" className={`lg-capsule px-3 py-2 text-[13px] text-white flex items-center gap-1.5 ${btnMotion}`}><EyeOff className="w-4 h-4" /> <span className="hidden sm:inline">禅模式</span></button>
            <button type="button" onClick={() => setSettingsOpen(true)} className={`lg-capsule px-3.5 py-2 text-[13px] font-medium text-white flex items-center gap-1.5 ${btnMotion}`}><SlidersHorizontal className="w-4 h-4" /> 设置</button>
          </div>
        </div>
      </div>

      {/* Layer 4B: Bottom HUD & Scrubber */}
      <div className={`absolute bottom-0 left-0 right-0 z-30 p-4 md:px-7 md:pb-6 bg-gradient-to-t from-black/88 via-black/48 to-transparent transition-opacity duration-200 ${showHud ? 'opacity-100 pointer-events-auto' : 'opacity-0 pointer-events-none'}`}>
        <div className="relative mb-4 pt-2">
          {hoverScrub && mode === 'desktop' && (
            <div className="pointer-events-none absolute -top-11 -translate-x-1/2 lg-popover px-3 py-1.5 rounded-[10px] text-[13px] text-white whitespace-nowrap tabular-nums z-20" style={{ left: `${Math.max(8, Math.min(92, hoverScrub.pct))}%` }}>
              <span className="font-semibold">{formatTime(hoverScrub.sec)}</span>
              <span className="text-[var(--fg-3)] ml-2">{CHAPTERS[Math.min(CHAPTERS.length - 1, Math.floor((hoverScrub.pct / 100) * CHAPTERS.length))]}</span>
            </div>
          )}
          <div
            ref={scrubberRef}
            className={`iris-scrubber ${scrubbing ? 'scrubbing' : ''}`}
            onPointerDown={(e) => { e.stopPropagation(); e.currentTarget.setPointerCapture(e.pointerId); setScrubbing(true); setScrubSec(computeSec(e.clientX).sec); }}
            onPointerMove={(e) => { const res = computeSec(e.clientX); setHoverScrub(res); if (scrubbing) setScrubSec(res.sec); }}
            onPointerLeave={() => setHoverScrub(null)}
            onPointerUp={(e) => { e.stopPropagation(); if (scrubbing) { store.seekPlayer(computeSec(e.clientX).sec); setScrubbing(false); setScrubSec(null); } }}
          >
            {prefs.introSec > 0 && <div title={`片头跳过区 (${prefs.introSec}s)`} className="absolute top-0 bottom-0 left-0 rounded-l-full bg-[var(--warn)]/45 pointer-events-none" style={{ width: `${introPct}%` }} />}
            {prefs.outroSec > 0 && <div title={`片尾跳过区 (${prefs.outroSec}s)`} className="absolute top-0 bottom-0 right-0 rounded-r-full bg-[var(--ok)]/45 pointer-events-none" style={{ width: `${outroPct}%` }} />}
            <div className="absolute top-0 bottom-0 left-0 rounded-full bg-white/30 pointer-events-none" style={{ width: `${Math.min(100, session.bufferedPct)}%` }} />
            <div className="absolute top-0 bottom-0 left-0 rounded-full bg-[var(--accent)] pointer-events-none" style={{ width: `${playedPct}%` }} />
            <div className="absolute top-1/2 -translate-y-1/2 -translate-x-1/2 w-3.5 h-3.5 rounded-full bg-white shadow-[0_0_10px_rgba(255,255,255,0.85)] pointer-events-none" style={{ left: `${playedPct}%` }} />
          </div>
        </div>
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2 md:gap-3">
            <button type="button" onClick={store.togglePlay} className={`w-10 h-10 rounded-full bg-white text-black flex items-center justify-center shadow-md ${btnMotion}`}>{session.playing ? <Pause className="w-5 h-5" /> : <Play className="w-5 h-5 ml-0.5" />}</button>
            <button type="button" onClick={() => { store.seekPlayer(session.currentSec - 10); flashPill('seek', '-10s'); }} className={`lg-capsule p-2 text-white ${btnMotion}`}><Rewind className="w-4 h-4" /></button>
            <button type="button" onClick={() => { store.seekPlayer(session.currentSec + 10); flashPill('seek', '+10s'); }} className={`lg-capsule p-2 text-white ${btnMotion}`}><FastForward className="w-4 h-4" /></button>
            <span className="text-[14px] font-medium text-white tabular-nums ml-1">{formatTime(displaySec)} <span className="text-white/50">/</span> {formatTime(session.durationSec)}</span>
            {mode !== 'phone' && (
              <button type="button" onClick={() => setMuted((m) => !m)} className={`lg-capsule px-3 py-1.5 text-[13px] text-white hidden sm:inline-flex items-center gap-1.5 tabular-nums ${btnMotion}`}>
                {muted || volume === 0 ? <VolumeX className="w-4 h-4" /> : <Volume2 className="w-4 h-4" />}{muted ? '静音' : `${volume}%`}
              </button>
            )}
          </div>
          <div className="flex items-center gap-2">
            <button type="button" onClick={() => store.updatePlayerPrefs({ danmakuDefaultOn: !prefs.danmakuDefaultOn })} className={`lg-capsule px-3 py-1.5 text-[13px] font-medium flex items-center gap-1.5 ${btnMotion} ${prefs.danmakuDefaultOn ? 'text-white border-[var(--accent)]' : 'text-[var(--fg-2)]'}`}><MessageSquareText className="w-4 h-4" /> 弹幕</button>
            <button type="button" onClick={() => setSettingsOpen(true)} className={`lg-capsule px-3 py-1.5 text-[13px] font-medium text-white tabular-nums ${btnMotion}`}>{prefs.speed.toFixed(prefs.speed % 1 === 0 ? 1 : 2)}x · {prefs.resolution}</button>
            <button type="button" onClick={() => setEpisodesOpen(true)} className={`lg-capsule px-3 py-1.5 text-[13px] font-medium text-white flex items-center gap-1.5 ${btnMotion}`}><ListVideo className="w-4 h-4" /> 选集</button>
            {mode === 'desktop' && <button type="button" onClick={() => store.setPipMode(true)} className="lg-capsule px-3 py-1.5 text-[13px] font-medium text-white flex items-center gap-1.5 lg-press-sm"><PictureInPicture2 className="w-4 h-4" /> 无边框画中画 PiP</button>}
          </div>
        </div>
        {tv && <div className="mt-3 pt-2.5 border-t border-white/10 text-[13px] text-[var(--fg-2)] flex flex-wrap items-center gap-4"><span>OK 播放/暂停</span><span>← / → 快进退 10 秒</span><span>↑ / ↓ 调节音量</span><span>菜单 打开双栏设置</span><span>返回 退出影院</span></div>}
      </div>

      {/* Screen Locked / Zen Restore Pill */}
      {(screenLocked || zenMode) && hudVisible && (
        <button type="button" onClick={() => { setScreenLocked(false); setZenMode(false); pokeHud(); }} className="fixed bottom-8 left-1/2 -translate-x-1/2 z-40 lg-capsule px-4 py-2 text-[14px] font-medium text-white flex items-center gap-2 lg-press">
          {screenLocked ? <Unlock className="w-4 h-4 text-[var(--accent)]" /> : <Monitor className="w-4 h-4 text-[var(--accent)]" />}
          {screenLocked ? '点击解锁屏幕控制' : '退出禅模式'}
        </button>
      )}

      {/* Center Gesture Capsule */}
      <AnimatePresence>
        {gesturePill && (
          <motion.div initial={{ opacity: 0, scale: 0.92 }} animate={{ opacity: 1, scale: 1 }} exit={{ opacity: 0, scale: 0.94 }} className="pointer-events-none fixed top-1/2 left-1/2 -translate-x-1/2 -translate-y-1/2 z-40 lg-capsule px-5 py-3 flex items-center gap-2.5 text-[16px] font-semibold text-white tabular-nums">
            {gesturePill.kind === 'bright' && <Sun className="w-5 h-5 text-[var(--warn)]" />}
            {gesturePill.kind === 'vol' && <Volume2 className="w-5 h-5 text-[var(--info)]" />}
            <span>{gesturePill.text}</span>
          </motion.div>
        )}
      </AnimatePresence>

      {/* TV Fixed Volume Toast Bar */}
      <AnimatePresence>
        {tv && tvVolumeBarOpen && (
          <motion.div initial={{ opacity: 0, y: -16 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -16 }} className="fixed top-20 left-1/2 -translate-x-1/2 z-40 lg-popover px-5 py-3 rounded-[16px] flex items-center gap-3.5 min-w-[280px] border border-white/20">
            <Volume2 className="w-5 h-5 text-[var(--accent)] shrink-0" />
            <div className="flex-1 h-2 rounded-full bg-white/15 overflow-hidden"><div className="h-full bg-[var(--accent)] rounded-full transition-[width] duration-150" style={{ width: `${volume}%` }} /></div>
            <span className="text-[14px] font-semibold text-white tabular-nums w-11 text-right">{volume}%</span>
          </motion.div>
        )}
      </AnimatePresence>

      {/* Buffering / Error / Pan Overlays */}
      {isBuffering && (
        <div className="pointer-events-none fixed inset-0 z-35 flex items-center justify-center">
          <div className="lg-popover px-5 py-3.5 rounded-[18px] flex items-center gap-3 border border-white/20">
            <div className="w-5 h-5 rounded-full border-2 border-white/25 border-t-[var(--accent)] animate-spin" />
            <div className="text-[14px] text-white tabular-nums">正在缓冲片源 · 28.4 Mbps · 预缓冲 {session.bufferedPct}%</div>
          </div>
        </div>
      )}
      {hasError && (
        <div className="fixed inset-0 z-45 flex items-center justify-center p-4 bg-black/55 backdrop-blur-sm">
          <div className="lg-popover rounded-[22px] p-6 max-w-[440px] w-full border border-white/20 space-y-4">
            <div className="flex items-start gap-3">
              <div className="p-2.5 rounded-[12px] bg-[var(--err-soft)] text-[var(--err)] shrink-0"><AlertTriangle className="w-5 h-5" /></div>
              <div><h3 className="text-[17px] font-semibold text-white">播放流中断</h3><p className="text-[14px] text-[var(--fg-2)] mt-1">{session.errorState ?? '当前节点分片拉取异常，建议自动切换备用线路'}</p></div>
            </div>
            <button type="button" onClick={() => { store.autoFailoverLine(); store.setEngineeringState('normal'); }} className="w-full py-2.5 px-4 rounded-[12px] bg-[var(--accent)] text-white text-[14px] font-semibold flex items-center justify-center gap-2 lg-press"><RefreshCw className="w-4 h-4" /> 自动换线保进度</button>
            <div className="grid grid-cols-2 gap-2">
              <button type="button" onClick={() => { const nextEng = prefs.engine === 'libmpv' ? 'exoplayer' : 'libmpv'; store.updatePlayerPrefs({ engine: nextEng }); store.switchPlayerLine(session.lineId); store.setEngineeringState('normal'); store.notify(`已切换至 ${nextEng} 并重试`); }} className="py-2 px-3 rounded-[12px] bg-white/10 text-white text-[13px] font-medium flex items-center justify-center gap-1.5 lg-press-sm"><Cpu className="w-4 h-4" /> 切换解码内核</button>
              <button type="button" onClick={() => { store.switchPlayerLine(session.lineId); store.setEngineeringState('normal'); }} className="py-2 px-3 rounded-[12px] bg-white/10 text-white text-[13px] font-medium lg-press-sm">重播当前线</button>
            </div>
          </div>
        </div>
      )}
      {session.requiresPan && (
        <div className="fixed inset-0 z-45 flex items-center justify-center p-4 bg-black/55 backdrop-blur-sm">
          <div className="lg-popover rounded-[22px] p-6 max-w-[400px] w-full border border-white/20 space-y-4 text-center">
            <QrCode className="w-10 h-10 text-[var(--accent)] mx-auto" />
            <div><h3 className="text-[17px] font-semibold text-white">网盘播放授权已过期</h3><p className="text-[14px] text-[var(--fg-2)] mt-1">完成扫码授权后将自动接续当前进度播放</p></div>
            <button type="button" onClick={() => store.startPanQrLogin(session.requiresPan!, session.titleId ? { kind: 'play', titleId: session.titleId, lineId: session.lineId, episodeIndex: session.episodeIndex } : undefined)} className="w-full py-2.5 px-4 rounded-[12px] bg-[var(--accent)] text-white text-[14px] font-semibold lg-press">扫码续接</button>
          </div>
        </div>
      )}

      {/* Episode & Channel Drawer */}
      <AnimatePresence>
        {episodesOpen && (
          <div className="fixed inset-0 z-[65] dark-forced flex justify-end">
            <div onClick={() => setEpisodesOpen(false)} className="absolute inset-0 bg-black/50" />
            <motion.aside initial={{ opacity: 0, x: 32 }} animate={{ opacity: 1, x: 0 }} exit={{ opacity: 0, x: 32 }} transition={{ duration: reducedMotion ? 0.01 : 0.2 }} className="relative z-10 w-[340px] max-w-[90vw] h-full lg-popover p-4 border-l border-white/15 flex flex-col">
              <div className="flex items-center justify-between pb-3 border-b border-white/10">
                <span className="text-[15px] font-semibold text-white">选集与频道</span>
                <button type="button" onClick={() => setEpisodesOpen(false)} className="p-1.5 rounded-full bg-white/10 text-white lg-press-sm"><X className="w-4 h-4" /></button>
              </div>
              <div className="overflow-y-auto iris-scroll flex-1 mt-3 space-y-2 pr-1">
                {currentEpisodes.length > 0 ? currentEpisodes.map((ep) => (
                  <button key={ep.index} type="button" onClick={() => { store.switchPlayerEpisode(ep.index); setEpisodesOpen(false); }} className={`w-full flex items-center justify-between px-3 py-2.5 rounded-[12px] border text-[13px] transition-colors ${btnMotion} ${ep.index === session.episodeIndex ? 'bg-[var(--accent-soft)] border-[var(--accent)] text-white' : 'bg-white/[0.05] border-white/10 text-[var(--fg-2)] hover:bg-white/[0.1]'}`}>
                    <span className="truncate">{ep.label}{ep.title ? ` · ${ep.title}` : ''}</span>
                    <span className="tabular-nums text-[var(--fg-3)] ml-2">{formatTime(ep.durationSec)}</span>
                  </button>
                )) : activeChannel ? store.liveChannels.map((ch) => (
                  <button key={ch.id} type="button" onClick={() => { store.startLivePlayback(ch.id); setEpisodesOpen(false); }} className={`w-full flex items-center justify-between px-3 py-2.5 rounded-[12px] border text-[13px] transition-colors ${ch.id === activeChannel.id ? 'bg-[var(--accent-soft)] border-[var(--accent)] text-white' : 'bg-white/[0.05] border-white/10 text-[var(--fg-2)] hover:bg-white/[0.1]'}`}>
                    <span className="truncate">{ch.no} · {ch.name}</span>
                    <span className="text-[var(--fg-3)] ml-2">{ch.quality}</span>
                  </button>
                )) : <div className="text-[13px] text-[var(--fg-3)] p-3">当前为单集本地媒体文件</div>}
              </div>
            </motion.aside>
          </div>
        )}
      </AnimatePresence>

      <PlayerSettingsOverlay store={store} mode={mode} open={settingsOpen} onClose={() => setSettingsOpen(false)} />
    </div>
  );
}
