import { useMemo } from 'react';

export interface DanmakuLayerProps {
  enabled: boolean;
  playing: boolean;
  opacity: number;
  density: number;
  speed: number;
  reducedMotion: boolean;
}

interface DanmakuItem {
  id: string;
  text: string;
  lane: number;
  delaySec: number;
  durationSec: number;
  tone: 'default' | 'warm' | 'cyan' | 'highlight';
}

const DANMAKU_POOL: DanmakuItem[] = [
  { id: 'd1', text: '这组长镜头的霓虹光影质感太细腻了', lane: 0, delaySec: 0.2, durationSec: 12.5, tone: 'default' },
  { id: 'd2', text: '4K HDR 高光部分压得很克制，暗部细节还在', lane: 1, delaySec: 1.6, durationSec: 13.8, tone: 'cyan' },
  { id: 'd3', text: '环境音与弦乐切入的那两秒起鸡皮疙瘩', lane: 2, delaySec: 0.9, durationSec: 11.8, tone: 'default' },
  { id: 'd4', text: '杜比全景声在雨夜戏里的空间方位感绝佳', lane: 3, delaySec: 2.8, durationSec: 13.2, tone: 'warm' },
  { id: 'd5', text: '构图对称得像一幅胶片画报', lane: 0, delaySec: 5.4, durationSec: 12.2, tone: 'default' },
  { id: 'd6', text: '字幕留白和画面冷暖对比配合得很舒服', lane: 4, delaySec: 1.4, durationSec: 14.0, tone: 'default' },
  { id: 'd7', text: '前面伏笔到这一幕终于闭环了', lane: 1, delaySec: 6.8, durationSec: 12.6, tone: 'highlight' },
  { id: 'd8', text: '2.39:1 宽银幕视野下压迫感直接拉满', lane: 2, delaySec: 6.1, durationSec: 13.4, tone: 'cyan' },
  { id: 'd9', text: '色调从青灰过渡到琥珀暖光，情绪一下到位', lane: 5, delaySec: 3.4, durationSec: 13.9, tone: 'default' },
  { id: 'd10', text: '这一段零台词，全靠呼吸声与眼神撑住节奏', lane: 3, delaySec: 7.5, durationSec: 12.4, tone: 'default' },
  { id: 'd11', text: '二刷依然会被结尾这帧慢门镜头打动', lane: 4, delaySec: 7.9, durationSec: 13.0, tone: 'warm' },
  { id: 'd12', text: 'libmpv 渲染原盘码率稳得像本地直读', lane: 5, delaySec: 8.6, durationSec: 12.8, tone: 'default' },
];

const TONE_CLASS: Record<DanmakuItem['tone'], string> = {
  default: 'text-white/95',
  warm: 'text-[#ffd89c]',
  cyan: 'text-[#a8e4ff]',
  highlight: 'text-white bg-black/35 border border-white/20 px-2.5 py-0.5 rounded-full backdrop-blur-md',
};

export function DanmakuLayer({
  enabled,
  playing,
  opacity,
  density,
  speed,
  reducedMotion,
}: DanmakuLayerProps) {
  const safeOpacity = Math.max(0.1, Math.min(1, opacity / 100));
  const safeSpeed = Math.max(0.5, Math.min(2.2, speed));

  const visibleItems = useMemo(() => {
    const ratio = Math.max(0.15, Math.min(1, density / 100));
    const maxLanes = ratio < 0.35 ? 2 : ratio < 0.65 ? 4 : 6;
    const targetCount = Math.max(2, Math.round(DANMAKU_POOL.length * ratio));
    return DANMAKU_POOL.filter((item) => item.lane < maxLanes).slice(0, targetCount);
  }, [density]);

  if (!enabled) return null;

  if (reducedMotion) {
    const staticItems = visibleItems.slice(0, 4);
    return (
      <div
        aria-hidden="true"
        className="pointer-events-none select-none absolute top-4 left-6 right-6 h-[42%] z-10 flex flex-col gap-2.5 overflow-hidden"
        style={{ opacity: safeOpacity }}
      >
        {staticItems.map((item, idx) => (
          <div
            key={item.id}
            className={`flex ${idx % 2 === 0 ? 'justify-start' : 'justify-end'}`}
          >
            <span
              className={`text-[14px] font-medium tracking-wide rounded-full px-3 py-1 bg-black/45 border border-white/15 backdrop-blur-md ${TONE_CLASS[item.tone]}`}
              style={{ textShadow: '0 1px 4px rgba(0,0,0,0.75)' }}
            >
              {item.text}
            </span>
          </div>
        ))}
      </div>
    );
  }

  return (
    <div
      aria-hidden="true"
      className="pointer-events-none select-none absolute top-3 left-0 right-0 h-[45%] z-10 overflow-hidden"
      style={{ opacity: safeOpacity, containerType: 'inline-size' }}
    >
      <style>{`
        @keyframes irisDanmakuGlide {
          0% { transform: translate3d(100cqw, 0, 0); }
          100% { transform: translate3d(-110%, 0, 0); }
        }
      `}</style>
      {visibleItems.map((item) => {
        const duration = (item.durationSec / safeSpeed).toFixed(2);
        const delay = (item.delaySec / safeSpeed).toFixed(2);
        const topPct = 4 + item.lane * 15.5;
        return (
          <span
            key={item.id}
            className={`absolute left-0 whitespace-nowrap text-[15px] font-medium tracking-[0.01em] will-change-transform ${TONE_CLASS[item.tone]}`}
            style={{
              top: `${topPct}%`,
              textShadow: '0 1px 4px rgba(0, 0, 0, 0.85), 0 0 12px rgba(0, 0, 0, 0.45)',
              animation: `irisDanmakuGlide ${duration}s linear -${delay}s infinite`,
              animationPlayState: playing ? 'running' : 'paused',
            }}
          >
            {item.text}
          </span>
        );
      })}
    </div>
  );
}
