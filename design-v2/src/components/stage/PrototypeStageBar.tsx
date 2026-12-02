import React from 'react';
import { Maximize2, Minimize2, RotateCcw } from 'lucide-react';
import type {
  AccentId,
  EngineeringState,
  GlassMode,
  MotionSpeed,
  PlatformId,
  ThemeMode,
} from '../../types/iris';
import type { IrisStore } from '../../state/useIrisStore';
import { SegmentedControl, type SegmentedOption } from '../glass/GlassPrimitives';

export interface PrototypeStageBarProps {
  store: IrisStore;
  fillStage: boolean;
  onToggleFill: () => void;
  onReplaySplash?: () => void;
}

const PLATFORM_OPTIONS: SegmentedOption<PlatformId>[] = [
  { value: 'tv', label: 'TV' },
  { value: 'desktop', label: '桌面' },
  { value: 'tablet-land', label: '平板横' },
  { value: 'tablet-port', label: '平板竖' },
  { value: 'phone-port', label: '手机竖' },
  { value: 'phone-land', label: '手机横' },
];

const THEME_OPTIONS: SegmentedOption<ThemeMode>[] = [
  { value: 'dark', label: '深' },
  { value: 'light', label: '浅' },
];

const GLASS_OPTIONS: SegmentedOption<GlassMode>[] = [
  { value: 'clear', label: '通透' },
  { value: 'tinted', label: '微雾' },
];

const MOTION_OPTIONS: SegmentedOption<MotionSpeed>[] = [
  { value: 'normal', label: '1×' },
  { value: 'slow', label: '慢放' },
  { value: 'reduced', label: '减弱' },
];

const ACCENT_OPTIONS: Array<{ id: AccentId; label: string; color: string }> = [
  { id: 'crimson', label: '红', color: '#fa233b' },
  { id: 'prism', label: '棱镜蓝', color: '#0a84ff' },
  { id: 'aurora', label: '极光青', color: '#00b8a9' },
];

const ENGINEERING_OPTIONS: Array<{ value: EngineeringState; label: string }> = [
  { value: 'normal', label: '正常' },
  { value: 'loading', label: '骨架加载' },
  { value: 'buffering', label: '弱网缓冲' },
  { value: 'empty', label: '空态' },
  { value: 'error', label: '播放故障' },
  { value: 'pan-expired', label: '网盘失效' },
];

export function PrototypeStageBar({
  store,
  fillStage,
  onToggleFill,
  onReplaySplash,
}: PrototypeStageBarProps) {
  return (
    <header className="h-[46px] w-full shrink-0 bg-[var(--sidebar-bg)] border-b border-[var(--hairline)] backdrop-blur-xl select-none z-40">
      <div className="h-full px-2.5 flex items-center justify-between gap-2 overflow-x-auto iris-scroll whitespace-nowrap">
        <div className="flex items-center gap-1.5 shrink-0">
          <div className="flex items-center gap-1.5 pr-0.5">
            <svg
              width="18"
              height="18"
              viewBox="0 0 24 24"
              fill="none"
              aria-hidden="true"
              className="shrink-0"
            >
              <rect
                x="2"
                y="2"
                width="20"
                height="20"
                rx="6"
                stroke="var(--accent)"
                strokeWidth="2"
              />
              <circle cx="12" cy="12" r="4.2" fill="var(--accent)" />
            </svg>
            <span className="text-[var(--text-sm)] font-semibold tracking-tight text-[var(--fg-1)]">
              Irisoptic
            </span>
          </div>

          {onReplaySplash && (
            <button
              type="button"
              onClick={onReplaySplash}
              title="重播启动动画"
              aria-label="重播启动动画"
              className="w-[28px] h-[28px] rounded-full bg-[var(--subtle)] hover:bg-[var(--hover)] border border-[var(--hairline)] text-[var(--fg-2)] hover:text-[var(--fg-1)] inline-flex items-center justify-center cursor-pointer lg-press-sm transition-[background-color,color] duration-150"
            >
              <RotateCcw className="w-3.5 h-3.5" />
            </button>
          )}

          <SegmentedControl
            compact
            options={PLATFORM_OPTIONS}
            value={store.platform}
            onChange={store.setPlatform}
          />
        </div>

        <div className="flex items-center gap-2 shrink-0">
          <SegmentedControl
            compact
            options={THEME_OPTIONS}
            value={store.theme}
            onChange={store.setTheme}
          />

          <SegmentedControl
            compact
            options={GLASS_OPTIONS}
            value={store.glassMode}
            onChange={store.setGlassMode}
          />

          <div
            role="radiogroup"
            aria-label="强调色"
            className="inline-flex items-center gap-1 rounded-full p-[3px] bg-[var(--subtle)] border border-[var(--hairline)]"
          >
            {ACCENT_OPTIONS.map((item) => {
              const active = store.accent === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  role="radio"
                  aria-checked={active}
                  aria-label={item.label}
                  title={item.label}
                  onClick={() => store.setAccent(item.id)}
                  className={`w-[24px] h-[24px] rounded-full flex items-center justify-center cursor-pointer lg-press-sm transition-[background-color,box-shadow] duration-150 ${
                    active
                      ? 'bg-[var(--sel-pill)] ring-1 ring-[var(--glass-rim)]'
                      : 'hover:bg-[var(--hover)]'
                  }`}
                >
                  <span
                    className="w-3.5 h-3.5 rounded-full block"
                    style={{ backgroundColor: item.color }}
                  />
                </button>
              );
            })}
          </div>

          <SegmentedControl
            compact
            options={MOTION_OPTIONS}
            value={store.motionSpeed}
            onChange={store.setMotionSpeed}
          />
        </div>

        <div className="flex items-center gap-2 shrink-0">
          <label className="sr-only" htmlFor="iris-eng-state">
            工程态
          </label>
          <select
            id="iris-eng-state"
            aria-label="工程态"
            value={store.engineeringState}
            onChange={(e) =>
              store.setEngineeringState(e.target.value as EngineeringState)
            }
            className="h-[30px] px-2.5 rounded-full bg-[var(--subtle)] hover:bg-[var(--hover)] border border-[var(--hairline)] text-[var(--text-sm)] text-[var(--fg-1)] cursor-pointer outline-none focus:border-[var(--glass-rim)] transition-[background-color,border-color] duration-150"
          >
            {ENGINEERING_OPTIONS.map((opt) => (
              <option
                key={opt.value}
                value={opt.value}
                className="bg-[var(--bg-win)] text-[var(--fg-1)]"
              >
                {opt.label}
              </option>
            ))}
          </select>

          <button
            type="button"
            onClick={onToggleFill}
            className="h-[30px] px-3 rounded-full bg-[var(--subtle)] hover:bg-[var(--hover)] border border-[var(--hairline)] text-[var(--text-sm)] font-medium text-[var(--fg-1)] inline-flex items-center gap-1.5 cursor-pointer lg-press-sm transition-[background-color,border-color] duration-150"
          >
            {fillStage ? (
              <>
                <Minimize2 className="w-3.5 h-3.5 shrink-0" />
                <span>适应</span>
              </>
            ) : (
              <>
                <Maximize2 className="w-3.5 h-3.5 shrink-0" />
                <span>铺满</span>
              </>
            )}
          </button>
        </div>
      </div>
    </header>
  );
}
