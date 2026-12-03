import { motion } from 'motion/react';
import {
  Laptop,
  Maximize2,
  Minimize2,
  Moon,
  Play,
  RotateCcw,
  Smartphone,
  Sun,
  Timer,
  Tv,
} from 'lucide-react';
import { ART_URL } from '../data/catalog';

export type PlatformId = 'tv' | 'phone' | 'desktop';
export type ThemeMode = 'dark' | 'light';

interface StageBarProps {
  platform: PlatformId;
  onPlatformChange: (p: PlatformId) => void;
  theme: ThemeMode;
  onToggleTheme: () => void;
  slowMotion: boolean;
  onToggleSlowMotion: () => void;
  fillMode: boolean;
  onToggleFillMode: () => void;
  onReplaySplash: () => void;
  onQuickPlay: () => void;
  playerOpen: boolean;
}

const PLATFORMS: Array<{ id: PlatformId; label: string; spec: string; icon: typeof Tv }> = [
  { id: 'tv', label: 'Android TV', spec: '1920×1080', icon: Tv },
  { id: 'phone', label: 'Android 手机', spec: '393×852', icon: Smartphone },
  { id: 'desktop', label: 'Windows 桌面', spec: '1440×900', icon: Laptop },
];

export function StageBar({
  platform,
  onPlatformChange,
  theme,
  onToggleTheme,
  slowMotion,
  onToggleSlowMotion,
  fillMode,
  onToggleFillMode,
  onReplaySplash,
  onQuickPlay,
  playerOpen,
}: StageBarProps) {
  return (
    <header className="relative z-40 flex h-12 shrink-0 items-center justify-between gap-4 border-b border-[var(--hairline)] bg-[var(--app-bg)]/92 px-5 backdrop-blur-xl md:px-6">
      {/* Zone 1: Brand Lockup — Original Crystal Icon Strictly Preserved */}
      <div className="flex shrink-0 items-center gap-2.5">
        <img
          src={theme === 'dark' ? ART_URL.icon_dark : ART_URL.icon_light}
          alt="Irisoptic"
          referrerPolicy="no-referrer"
          className="h-7 w-7 shrink-0 rounded-[7px] object-contain"
        />
        <span className="font-brand whitespace-nowrap text-[17.5px] leading-none text-[var(--ink-1)]">
          Irisoptic
        </span>
      </div>

      {/* Zone 2: Clean Platform Index Tabs with Irisoptic Prism Underline */}
      <nav aria-label="切换预览终端" className="flex h-full shrink-0 items-center gap-6">
        {PLATFORMS.map((item) => {
          const Icon = item.icon;
          const active = platform === item.id;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => onPlatformChange(item.id)}
              aria-pressed={active}
              className={`relative flex h-full shrink-0 items-center gap-1.5 whitespace-nowrap px-1 text-[13px] font-medium transition-colors duration-150 ${
                active
                  ? 'font-semibold text-[var(--ink-1)]'
                  : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
              }`}
            >
              <Icon className={`h-3.5 w-3.5 shrink-0 ${active ? 'text-[var(--accent)]' : ''}`} />
              <span>{item.label}</span>
              <span className="font-tech hidden text-[11px] opacity-55 lg:inline">
                {item.spec}
              </span>
              {active && (
                <motion.span
                  layoutId="stagebar-platform-rule"
                  transition={{ type: 'spring', stiffness: 480, damping: 36 }}
                  className="prism-underline absolute right-0 bottom-0 left-0 h-[2.5px]"
                />
              )}
            </button>
          );
        })}
      </nav>

      {/* Zone 3: Refined Utility Controls */}
      <div className="flex shrink-0 items-center gap-2">
        <button
          type="button"
          onClick={onQuickPlay}
          aria-label="直接预览播放器"
          className={`flex h-8 shrink-0 items-center gap-1.5 whitespace-nowrap rounded-full px-3.5 text-[12.5px] font-semibold ${
            playerOpen ? 'btn-primary-ui' : 'btn-ui-subtle'
          }`}
        >
          <Play
            className={`h-3 w-3 shrink-0 fill-current ${playerOpen ? '' : 'text-[var(--accent)]'}`}
          />
          <span className="hidden sm:inline">播放器</span>
        </button>

        <div className="flex shrink-0 items-center overflow-hidden rounded-full border border-[var(--hairline-strong)] bg-[var(--surface-elevated)]">
          <button
            type="button"
            onClick={onReplaySplash}
            aria-label="预览开屏启动页"
            title="预览开屏启动页"
            className="flex h-8 w-8 items-center justify-center text-[var(--ink-2)] transition-colors duration-150 hover:bg-[var(--soft-fill)] hover:text-[var(--ink-1)]"
          >
            <RotateCcw className="h-3.5 w-3.5" />
          </button>

          <button
            type="button"
            onClick={onToggleTheme}
            aria-label={theme === 'dark' ? '切换浅色外观' : '切换深色外观'}
            title={theme === 'dark' ? '光学瓷白（浅色）' : '深邃暗夜（深色）'}
            className="flex h-8 w-8 items-center justify-center border-l border-[var(--hairline)] text-[var(--ink-2)] transition-colors duration-150 hover:bg-[var(--soft-fill)] hover:text-[var(--ink-1)]"
          >
            {theme === 'dark' ? <Sun className="h-3.5 w-3.5" /> : <Moon className="h-3.5 w-3.5" />}
          </button>

          <button
            type="button"
            onClick={onToggleSlowMotion}
            aria-label="切换慢动作动效检视"
            aria-pressed={slowMotion}
            title="慢动作动效检视"
            className={`flex h-8 w-8 items-center justify-center border-l border-[var(--hairline)] transition-colors duration-150 ${
              slowMotion
                ? 'bg-[var(--accent)] text-white'
                : 'text-[var(--ink-2)] hover:bg-[var(--soft-fill)] hover:text-[var(--ink-1)]'
            }`}
          >
            <Timer className="h-3.5 w-3.5" />
          </button>

          <button
            type="button"
            onClick={onToggleFillMode}
            aria-label={fillMode ? '自适应完整画布' : '铺满舞台'}
            aria-pressed={fillMode}
            title={fillMode ? '自适应完整画布' : '铺满舞台'}
            className={`flex h-8 w-8 items-center justify-center border-l border-[var(--hairline)] transition-colors duration-150 ${
              fillMode
                ? 'bg-[var(--accent)] text-white'
                : 'text-[var(--ink-2)] hover:bg-[var(--soft-fill)] hover:text-[var(--ink-1)]'
            }`}
          >
            {fillMode ? <Minimize2 className="h-3.5 w-3.5" /> : <Maximize2 className="h-3.5 w-3.5" />}
          </button>
        </div>
      </div>
    </header>
  );
}
