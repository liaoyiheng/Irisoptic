import { Radio, Tv } from 'lucide-react';
import type { PlatformId, ThemeMode } from '../StageBar';

interface EmptyLivePlaceholderProps {
  kind: 'tv' | 'net';
  platform: PlatformId;
  theme?: ThemeMode;
}

/**
 * Clean, restrained empty placeholder for「电视」(电视直播) and「直播」(网络平台直播),
 * reserved for upcoming development per user specification.
 */
export function EmptyLivePlaceholder({
  kind,
  platform,
  theme = 'dark',
}: EmptyLivePlaceholderProps) {
  const isTV = platform === 'tv';
  const isDarkTV = isTV && theme === 'dark';
  const isPhone = platform === 'phone';
  const isTvBroadcast = kind === 'tv';
  const Icon = isTvBroadcast ? Tv : Radio;

  const title = isTvBroadcast ? '电视直播' : '网络直播';
  const subtitle = isTvBroadcast
    ? '央视、卫视、地方台及自定义 M3U / IPTV 电视直播频道模块，待后续接入开发。'
    : 'B站、斗鱼、虎牙、抖音等网络平台聚合直播与开播追踪模块，待后续接入开发。';

  return (
    <div
      className={`flex h-full w-full items-center justify-center ${
        isPhone ? 'px-5 pt-6 pb-24' : isTV ? 'px-14 pb-12' : 'px-10 pt-14 pb-10'
      }`}
    >
      <div
        className={`w-full text-center ${
          isPhone ? 'max-w-[320px] rounded-[20px] px-6 py-10' : 'max-w-md rounded-[22px] px-10 py-12'
        } ${
          isDarkTV
            ? 'border border-white/12 bg-white/[0.05] backdrop-blur-xl'
            : 'border border-[var(--hairline)] bg-[var(--surface-elevated)] shadow-[0_6px_24px_-12px_rgba(17,24,39,0.10)]'
        }`}
      >
        <div
          className={`mx-auto flex items-center justify-center rounded-2xl ${
            isPhone ? 'h-12 w-12' : 'h-14 w-14'
          } ${
            isDarkTV
              ? 'border border-white/14 bg-white/8 text-[#6ccff6]'
              : 'bg-[var(--accent-soft)] text-[var(--accent)]'
          }`}
        >
          <Icon className={isPhone ? 'h-5.5 w-5.5' : 'h-6.5 w-6.5'} />
        </div>

        <h1
          className={`mt-4 font-bold tracking-[-0.02em] ${
            isPhone
              ? 'text-[17px] text-[var(--ink-1)]'
              : isTV
                ? `text-[22px] ${isDarkTV ? 'text-white' : 'text-[var(--ink-1)]'}`
                : 'text-[19px] text-[var(--ink-1)]'
          }`}
        >
          {title}
        </h1>

        <p
          className={`mt-2 leading-relaxed ${
            isPhone
              ? 'text-[12.5px] text-[var(--ink-3)]'
              : isTV
                ? `text-[14.5px] ${isDarkTV ? 'text-white/58' : 'text-[var(--ink-3)]'}`
                : 'text-[13px] text-[var(--ink-3)]'
          }`}
        >
          {subtitle}
        </p>

        <div
          className={`font-tech mt-5 inline-flex items-center rounded-full px-3.5 py-1 text-[11.5px] font-medium ${
            isDarkTV
              ? 'border border-white/14 bg-white/8 text-white/65'
              : 'border border-[var(--hairline)] bg-[var(--surface-subtle)] text-[var(--ink-3)]'
          }`}
        >
          页面预留 · 后续开发
        </div>
      </div>
    </div>
  );
}
