import { useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  AlertTriangle, Check, Cpu, FileText, Film, Monitor,
  RotateCcw, Sliders, Sparkles, Subtitles, Tv, Volume2, X,
} from 'lucide-react';
import type { IrisStore } from '../../state/useIrisStore';
import type { AspectMode, PlayerEngine } from '../../types/iris';

export interface PlayerSettingsOverlayProps {
  store: IrisStore;
  mode: 'tv' | 'desktop' | 'tablet' | 'phone';
  open: boolean;
  onClose: () => void;
}

const ASPECTS: Array<{ value: AspectMode; label: string }> = [
  { value: 'original', label: '原始比例' },
  { value: 'cinema239', label: '2.39:1 影院' },
  { value: 'fill', label: '全屏铺满' },
  { value: '16:9', label: '16:9' },
  { value: '4:3', label: '4:3' },
];
const SPEEDS = [0.75, 1.0, 1.25, 1.5, 2.0];
const RESOLUTIONS = ['4K HDR', '1080P 高码', '720P 流畅', '原画直出'];
const AUDIO_TRACKS = ['国语杜比全景声', '原声 DTS-HD', '立体声 2.0'];
const SUB_TRACKS = ['简中特效字幕', '双语对照字幕', '仅英文字幕', '关闭字幕'];
const ENGINES: Array<{ value: PlayerEngine; label: string; desc: string }> = [
  { value: 'libmpv', label: 'libmpv', desc: 'gpu-next 渲染 · 色彩精校' },
  { value: 'exoplayer', label: 'ExoPlayer', desc: 'Media3 硬件直通 · 低功耗' },
];
const DESKTOP_TABS = ['播放', '轨道与字幕', '弹幕与色彩', '内核与片源'] as const;
const PHONE_TABS = ['播放', '轨道', '弹幕', '片源'] as const;

function ChipBtn({ active, label, onClick, tv = false }: { active: boolean; label: string; onClick: () => void; tv?: boolean }) {
  return (
    <button
      type="button"
      onClick={onClick}
      className={`px-3 py-1.5 rounded-[10px] text-[13px] font-medium border transition-colors ${tv ? 'lg-tv-focusable' : 'lg-press-sm'} ${
        active ? 'bg-[var(--accent)] border-white/25 text-white shadow-sm' : 'bg-white/[0.06] border-white/10 text-[var(--fg-2)] hover:bg-white/[0.12] hover:text-white'
      }`}
    >
      {label}
    </button>
  );
}

function ToggleItem({ label, hint, checked, onToggle, tv = false }: { label: string; hint?: string; checked: boolean; onToggle: () => void; tv?: boolean }) {
  return (
    <button
      type="button"
      onClick={onToggle}
      className={`w-full flex items-center justify-between gap-3 px-3.5 py-2.5 rounded-[12px] bg-white/[0.05] border border-white/10 text-left transition-colors hover:bg-white/[0.09] ${tv ? 'lg-tv-focusable' : 'lg-press'}`}
    >
      <div className="min-w-0">
        <div className="text-[14px] font-medium text-[var(--fg-1)]">{label}</div>
        {hint && <div className="text-[13px] text-[var(--fg-3)] mt-0.5">{hint}</div>}
      </div>
      <span className={`shrink-0 w-10 h-6 rounded-full p-0.5 transition-colors flex items-center ${checked ? 'bg-[var(--accent)] justify-end' : 'bg-white/20 justify-start'}`}>
        <span className="w-5 h-5 rounded-full bg-white shadow-sm" />
      </span>
    </button>
  );
}

function SliderRow({ label, value, min, max, step = 1, unit = '%', onChange }: { label: string; value: number; min: number; max: number; step?: number; unit?: string; onChange: (val: number) => void }) {
  return (
    <label className="block space-y-1.5">
      <div className="flex items-center justify-between text-[13px]">
        <span className="text-[var(--fg-2)]">{label}</span>
        <span className="tabular-nums font-medium text-[var(--fg-1)]">{step < 1 ? value.toFixed(1) : value}{unit}</span>
      </div>
      <input type="range" min={min} max={max} step={step} value={value} onChange={(e) => onChange(Number(e.target.value))} className="w-full accent-[var(--accent)] cursor-pointer h-1.5 bg-white/15 rounded-full" />
    </label>
  );
}

export function PlayerSettingsOverlay({ store, mode, open, onClose }: PlayerSettingsOverlayProps) {
  const [tabIdx, setTabIdx] = useState(0);
  const prefs = store.playerPrefs;
  const session = store.playerSession;
  const reducedMotion = store.motionSpeed === 'reduced';
  const tv = mode === 'tv';
  const isWideDesktop = mode === 'desktop' || mode === 'tablet';

  const activeTitle = session?.titleId ? store.catalog.find((t) => t.id === session.titleId) : undefined;
  const activeChannel = session?.liveId ? store.liveChannels.find((c) => c.id === session.liveId) : undefined;

  const adjustSubDelay = (delta: number) => {
    const next = Math.round((prefs.subtitleDelaySec + delta) * 10) / 10;
    store.updatePlayerPrefs({ subtitleDelaySec: Math.max(-5, Math.min(5, next)) });
  };

  const toggleExternalSub = () => {
    if (prefs.externalSubName) {
      store.updatePlayerPrefs({ externalSubName: undefined });
      store.notify('已卸载外挂字幕文件');
    } else {
      const fileName = `${session?.title ?? 'Irisoptic'}.ass`;
      store.updatePlayerPrefs({ externalSubName: fileName, subtitleTrack: '简中特效字幕' });
      store.notify(`已挂载外挂字幕「${fileName}」`);
    }
  };

  const resetColor = () => {
    store.updatePlayerPrefs({ brightness: 100, contrast: 100, saturation: 100 });
    store.notify('已恢复标准影视色彩参数');
  };

  const playbackSection = (
    <div className="space-y-4">
      <div>
        <div className="text-[13px] text-[var(--fg-3)] mb-2">播放倍速</div>
        <div className="flex flex-wrap gap-2">
          {SPEEDS.map((sp) => (
            <ChipBtn key={sp} tv={tv} active={prefs.speed === sp} label={`${sp.toFixed(sp % 1 === 0 ? 1 : 2)}x`} onClick={() => store.updatePlayerPrefs({ speed: sp })} />
          ))}
        </div>
      </div>
      <div>
        <div className="text-[13px] text-[var(--fg-3)] mb-2">画幅比例</div>
        <div className="flex flex-wrap gap-2">
          {ASPECTS.map((opt) => (
            <ChipBtn key={opt.value} tv={tv} active={prefs.aspect === opt.value} label={opt.label} onClick={() => store.updatePlayerPrefs({ aspect: opt.value })} />
          ))}
        </div>
      </div>
      <div>
        <div className="text-[13px] text-[var(--fg-3)] mb-2">清晰度档位</div>
        <div className="flex flex-wrap gap-2">
          {RESOLUTIONS.map((res) => (
            <ChipBtn key={res} tv={tv} active={prefs.resolution === res} label={res} onClick={() => store.updatePlayerPrefs({ resolution: res })} />
          ))}
        </div>
      </div>
      <div className="p-3 rounded-[12px] bg-white/[0.05] border border-white/10 space-y-2.5">
        <div className="flex items-center justify-between text-[13px]">
          <span className="text-[var(--fg-2)]">片头 / 片尾区间</span>
          <span className="tabular-nums text-[var(--fg-1)]">片头 {prefs.introSec}s · 片尾 {prefs.outroSec}s</span>
        </div>
        <div className="flex flex-wrap gap-2">
          <ChipBtn tv={tv} active={false} label="标记片头" onClick={() => store.markIntroOutro('intro')} />
          <ChipBtn tv={tv} active={false} label="标记片尾" onClick={() => store.markIntroOutro('outro')} />
          <ChipBtn tv={tv} active={false} label="重置" onClick={() => store.resetIntroOutro()} />
        </div>
      </div>
      <ToggleItem tv={tv} label="自动跳过片头片尾" hint="依据剧集时间点智能衔接正片" checked={prefs.autoSkipIntroOutro} onToggle={() => store.updatePlayerPrefs({ autoSkipIntroOutro: !prefs.autoSkipIntroOutro })} />
      {mode === 'desktop' && (
        <ToggleItem label="切后台自动进入画中画" hint="窗口失焦时保持无边框悬浮播放" checked={prefs.autoPipBackground} onToggle={() => store.updatePlayerPrefs({ autoPipBackground: !prefs.autoPipBackground })} />
      )}
    </div>
  );

  const tracksSection = (
    <div className="space-y-4">
      <div>
        <div className="text-[13px] text-[var(--fg-3)] mb-2 flex items-center gap-1.5"><Volume2 className="w-4 h-4" /> 音频轨道</div>
        <div className="flex flex-wrap gap-2">
          {AUDIO_TRACKS.map((track) => (
            <ChipBtn key={track} tv={tv} active={prefs.audioTrack === track} label={track} onClick={() => store.updatePlayerPrefs({ audioTrack: track })} />
          ))}
        </div>
      </div>
      <div>
        <div className="text-[13px] text-[var(--fg-3)] mb-2 flex items-center gap-1.5"><Subtitles className="w-4 h-4" /> 内置字幕</div>
        <div className="flex flex-wrap gap-2">
          {SUB_TRACKS.map((sub) => (
            <ChipBtn key={sub} tv={tv} active={prefs.subtitleTrack === sub} label={sub} onClick={() => store.updatePlayerPrefs({ subtitleTrack: sub })} />
          ))}
        </div>
      </div>
      <div className="p-3 rounded-[12px] bg-white/[0.05] border border-white/10 space-y-2.5">
        <div className="flex items-center justify-between text-[13px]">
          <span className="text-[var(--fg-2)]">字幕时差同步</span>
          <span className="tabular-nums font-medium text-[var(--fg-1)]">{prefs.subtitleDelaySec > 0 ? `+${prefs.subtitleDelaySec.toFixed(1)}` : prefs.subtitleDelaySec.toFixed(1)}s</span>
        </div>
        <div className="flex gap-2">
          <ChipBtn tv={tv} active={false} label="-0.5s" onClick={() => adjustSubDelay(-0.5)} />
          <ChipBtn tv={tv} active={prefs.subtitleDelaySec === 0} label="归零" onClick={() => store.updatePlayerPrefs({ subtitleDelaySec: 0 })} />
          <ChipBtn tv={tv} active={false} label="+0.5s" onClick={() => adjustSubDelay(0.5)} />
        </div>
      </div>
      <button
        type="button"
        onClick={toggleExternalSub}
        className={`w-full flex items-center justify-between px-3.5 py-2.5 rounded-[12px] border text-[13px] lg-press transition-colors ${
          prefs.externalSubName ? 'bg-[var(--ok-soft)] border-[var(--ok)]/40 text-white' : 'bg-white/[0.05] border-white/10 text-[var(--fg-2)] hover:bg-white/[0.1]'
        }`}
      >
        <span className="flex items-center gap-2 truncate">
          <FileText className="w-4 h-4 shrink-0" />
          <span className="truncate">{prefs.externalSubName ? `已挂载: ${prefs.externalSubName}` : '挂载外挂 ASS / SRT 字幕'}</span>
        </span>
        <span className="shrink-0 ml-2 text-[var(--fg-1)] font-medium">{prefs.externalSubName ? '卸载' : '选择'}</span>
      </button>
    </div>
  );

  const danmakuColorSection = (
    <div className="space-y-4">
      <ToggleItem tv={tv} label="开启影评弹幕" hint="仅显示于画面上方 45% 区域，不遮挡字幕" checked={prefs.danmakuDefaultOn} onToggle={() => store.updatePlayerPrefs({ danmakuDefaultOn: !prefs.danmakuDefaultOn })} />
      <div className="p-3.5 rounded-[12px] bg-white/[0.05] border border-white/10 space-y-3">
        <SliderRow label="弹幕不透明度" value={prefs.danmakuOpacity} min={20} max={100} onChange={(v) => store.updatePlayerPrefs({ danmakuOpacity: v })} />
        <SliderRow label="弹幕密度" value={prefs.danmakuDensity} min={20} max={100} onChange={(v) => store.updatePlayerPrefs({ danmakuDensity: v })} />
        <SliderRow label="滚动速度" value={prefs.danmakuSpeed} min={0.6} max={1.8} step={0.1} unit="x" onChange={(v) => store.updatePlayerPrefs({ danmakuSpeed: v })} />
      </div>
      {isWideDesktop && (
        <div className="p-3.5 rounded-[12px] bg-white/[0.05] border border-white/10 space-y-3">
          <div className="flex items-center justify-between">
            <span className="text-[14px] font-medium text-[var(--fg-1)] flex items-center gap-1.5">
              <Sparkles className="w-4 h-4 text-[var(--accent)]" /> 桌面画面色彩精校
            </span>
            <button type="button" onClick={resetColor} className="flex items-center gap-1 text-[13px] text-[var(--fg-2)] hover:text-white lg-press-sm">
              <RotateCcw className="w-3.5 h-3.5" /> 重置
            </button>
          </div>
          <SliderRow label="亮度" value={prefs.brightness} min={60} max={140} onChange={(v) => store.updatePlayerPrefs({ brightness: v })} />
          <SliderRow label="对比度" value={prefs.contrast} min={60} max={140} onChange={(v) => store.updatePlayerPrefs({ contrast: v })} />
          <SliderRow label="饱和度" value={prefs.saturation} min={50} max={150} onChange={(v) => store.updatePlayerPrefs({ saturation: v })} />
        </div>
      )}
    </div>
  );

  const linesNodes = activeTitle
    ? activeTitle.lines.map((line) => (
        <button
          key={line.id}
          type="button"
          onClick={() => store.switchPlayerLine(line.id)}
          className={`w-full flex items-center justify-between px-3 py-2 rounded-[10px] border text-[13px] transition-colors ${tv ? 'lg-tv-focusable' : 'lg-press-sm'} ${
            session?.lineId === line.id ? 'bg-[var(--accent-soft)] border-[var(--accent)] text-white' : 'bg-white/[0.05] border-white/10 text-[var(--fg-2)] hover:bg-white/[0.1]'
          }`}
        >
          <span className="truncate">{line.name} · {line.quality}</span>
          <span className="tabular-nums shrink-0 ml-2 text-[var(--fg-3)]">{line.health === 'failed' ? '异常' : `${line.latencyMs} ms`}</span>
        </button>
      ))
    : activeChannel
    ? activeChannel.lines.map((lineName, idx) => {
        const lid = `live-line-${idx}`;
        const current = session?.lineId === lid;
        return (
          <button
            key={lid}
            type="button"
            onClick={() => store.switchPlayerLine(lid)}
            className={`w-full flex items-center justify-between px-3 py-2 rounded-[10px] border text-[13px] transition-colors ${
              current ? 'bg-[var(--accent-soft)] border-[var(--accent)] text-white' : 'bg-white/[0.05] border-white/10 text-[var(--fg-2)] hover:bg-white/[0.1]'
            }`}
          >
            <span>{lineName}</span>
            {current && <Check className="w-4 h-4 text-[var(--accent)]" />}
          </button>
        );
      })
    : <div className="text-[13px] text-[var(--fg-3)] px-3 py-2 rounded-[10px] bg-white/[0.04]">本地直读媒体源 · 零网络转发延迟</div>;

  const engineSourceSection = (
    <div className="space-y-4">
      <div>
        <div className="text-[13px] text-[var(--fg-3)] mb-2 flex items-center gap-1.5"><Cpu className="w-4 h-4" /> 双内核渲染引擎</div>
        <div className="grid grid-cols-2 gap-2">
          {ENGINES.map((eng) => (
            <button
              key={eng.value}
              type="button"
              onClick={() => store.updatePlayerPrefs({ engine: eng.value })}
              className={`p-3 rounded-[12px] border text-left transition-colors ${tv ? 'lg-tv-focusable' : 'lg-press-sm'} ${
                prefs.engine === eng.value ? 'bg-[var(--accent-soft)] border-[var(--accent)] text-white' : 'bg-white/[0.05] border-white/10 text-[var(--fg-2)] hover:bg-white/[0.1]'
              }`}
            >
              <div className="text-[14px] font-semibold">{eng.label}</div>
              <div className="text-[13px] text-[var(--fg-3)] mt-0.5">{eng.desc}</div>
            </button>
          ))}
        </div>
      </div>
      <ToggleItem tv={tv} label="强制软件解码 (兼容模式)" hint="高码率 HEVC 花屏时可切换软解" checked={prefs.preferSoftwareDecode} onToggle={() => store.updatePlayerPrefs({ preferSoftwareDecode: !prefs.preferSoftwareDecode })} />
      {isWideDesktop && (
        <ToggleItem label="原生 HDR (gpu-next D3D11) 独立窗口" hint="开启桌面端 10-bit PQ 直通与广色域映射" checked={prefs.nativeHdrDesktop} onToggle={() => store.updatePlayerPrefs({ nativeHdrDesktop: !prefs.nativeHdrDesktop })} />
      )}
      <div>
        <div className="text-[13px] text-[var(--fg-3)] mb-2">当前片源线路</div>
        <div className="space-y-2">{linesNodes}</div>
      </div>
      <ToggleItem tv={tv} label="异常自动切换备用线路" checked={prefs.autoFailover} onToggle={() => store.updatePlayerPrefs({ autoFailover: !prefs.autoFailover })} />
      <button
        type="button"
        onClick={() => { store.triggerPlayerError('模拟节点分片响应超时 (HTTP 504)'); onClose(); }}
        className={`w-full flex items-center justify-center gap-2 px-3.5 py-2.5 rounded-[12px] bg-[var(--warn-soft)] border border-[var(--warn)]/35 text-[13px] font-medium text-[var(--warn)] hover:bg-[var(--warn)]/25 transition-colors ${tv ? 'lg-tv-focusable' : 'lg-press'}`}
      >
        <AlertTriangle className="w-4 h-4" /> 模拟线路故障演练
      </button>
    </div>
  );

  const tabs = mode === 'phone' ? PHONE_TABS : DESKTOP_TABS;
  const tabBody = tabIdx === 0 ? playbackSection : tabIdx === 1 ? tracksSection : tabIdx === 2 ? danmakuColorSection : engineSourceSection;

  return (
    <AnimatePresence>
      {open && (
        <div className="fixed inset-0 z-[70] dark-forced flex justify-end items-end md:items-stretch">
          <motion.div
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: reducedMotion ? 0.01 : 0.18 }}
            onClick={onClose}
            className="absolute inset-0 bg-black/55 backdrop-blur-[4px]"
          />

          {mode === 'tv' ? (
            <motion.aside
              initial={{ opacity: 0, x: 40 }}
              animate={{ opacity: 1, x: 0 }}
              exit={{ opacity: 0, x: 40 }}
              transition={{ duration: reducedMotion ? 0.01 : 0.24 }}
              className="relative z-10 w-[700px] max-w-[92vw] h-full lg-popover p-6 flex flex-col border-l border-white/15"
            >
              <div className="flex items-center justify-between pb-4 border-b border-white/10">
                <div className="flex items-center gap-2.5"><Tv className="w-5 h-5 text-[var(--accent)]" /><span className="text-[18px] font-semibold text-white">TV 影院遥控设置</span></div>
                <button type="button" onClick={onClose} className="lg-tv-focusable px-3 py-1.5 rounded-full bg-white/10 text-[13px] text-white flex items-center gap-1"><X className="w-4 h-4" /> 返回</button>
              </div>
              <div className="grid grid-cols-2 gap-6 mt-5 overflow-y-auto iris-scroll pr-1 flex-1">
                <div className="space-y-4">{playbackSection}</div>
                <div className="space-y-4">
                  {tracksSection}
                  <ToggleItem tv label="影评弹幕" checked={prefs.danmakuDefaultOn} onToggle={() => store.updatePlayerPrefs({ danmakuDefaultOn: !prefs.danmakuDefaultOn })} />
                  {engineSourceSection}
                </div>
              </div>
            </motion.aside>
          ) : (
            <motion.aside
              initial={{ opacity: 0, ...(mode === 'phone' ? { y: 48 } : { x: 36 }) }}
              animate={{ opacity: 1, x: 0, y: 0 }}
              exit={{ opacity: 0, ...(mode === 'phone' ? { y: 48 } : { x: 36 }) }}
              transition={{ duration: reducedMotion ? 0.01 : 0.22 }}
              className={
                mode === 'phone'
                  ? 'relative z-10 w-full max-h-[82vh] lg-popover rounded-t-[24px] p-4 pb-6 flex flex-col border-t border-white/15'
                  : 'relative z-10 w-[340px] max-w-[92vw] h-full lg-popover p-4 flex flex-col border-l border-white/15'
              }
            >
              {mode === 'phone' && <div className="w-10 h-1 rounded-full bg-white/30 mx-auto mb-3" />}
              <div className="flex items-center justify-between pb-3 border-b border-white/10">
                <div className="flex items-center gap-2 text-[15px] font-semibold text-white">
                  {mode === 'phone' ? <Sliders className="w-4 h-4 text-[var(--accent)]" /> : mode === 'desktop' ? <Monitor className="w-4 h-4 text-[var(--accent)]" /> : <Film className="w-4 h-4 text-[var(--accent)]" />}
                  <span>{mode === 'phone' ? '播放控制' : '影院调节'}</span>
                </div>
                <button type="button" onClick={onClose} className="p-1.5 rounded-full bg-white/10 text-[var(--fg-2)] hover:text-white lg-press-sm"><X className="w-4 h-4" /></button>
              </div>
              <div className="grid grid-cols-4 gap-1 p-1 rounded-[12px] bg-white/[0.06] my-3">
                {tabs.map((label, idx) => (
                  <button key={label} type="button" onClick={() => setTabIdx(idx)} className={`py-1.5 rounded-[9px] text-[13px] font-medium transition-colors truncate px-1 ${tabIdx === idx ? 'bg-white/20 text-white' : 'text-[var(--fg-3)] hover:text-white'}`}>
                    {label}
                  </button>
                ))}
              </div>
              <div className="overflow-y-auto iris-scroll flex-1 pr-1">{tabBody}</div>
            </motion.aside>
          )}
        </div>
      )}
    </AnimatePresence>
  );
}
