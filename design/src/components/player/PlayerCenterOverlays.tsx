import { AnimatePresence, motion } from 'motion/react';
import { FastForward, Lock, Play, Rewind, Volume2, VolumeX } from 'lucide-react';

export interface BufferingStatus {
  phase: 'connecting' | 'buffering';
  label: string;
  sublabel?: string;
}

export interface FlashNotice {
  id: number;
  label: string;
  kind?: 'seek-fwd' | 'seek-back' | 'mute' | 'unmute' | 'lock' | 'info';
}

interface PlayerCenterOverlaysProps {
  playing: boolean;
  buffering: BufferingStatus | null;
  flash: FlashNotice | null;
  pausedCaption: string;
  compact?: boolean;
  suppressPauseBadge?: boolean;
  onResume: () => void;
}

export function OpticalSpinner({ size = 40 }: { size?: number }) {
  return (
    <div
      className="relative flex shrink-0 items-center justify-center"
      style={{ width: size, height: size }}
      aria-hidden="true"
    >
      {/* Outer Irisoptic Spectral Prism Aperture Arc */}
      <svg
        viewBox="0 0 48 48"
        className="animate-optical-spin absolute inset-0 h-full w-full"
        fill="none"
      >
        <defs>
          <linearGradient id="iris-prism-spinner" x1="0%" y1="0%" x2="100%" y2="100%">
            <stop offset="0%" stopColor="#9b7bff" stopOpacity="1" />
            <stop offset="48%" stopColor="#f5b36d" stopOpacity="0.96" />
            <stop offset="88%" stopColor="#5ee0ea" stopOpacity="0.92" />
            <stop offset="100%" stopColor="#5ee0ea" stopOpacity="0" />
          </linearGradient>
        </defs>
        <circle
          cx="24"
          cy="24"
          r="19.5"
          stroke="rgba(245, 247, 252, 0.16)"
          strokeWidth="2"
        />
        <path
          d="M 24 4.5 A 19.5 19.5 0 0 1 43.5 24 A 19.5 19.5 0 0 1 28.5 42.9"
          stroke="url(#iris-prism-spinner)"
          strokeWidth="2.8"
          strokeLinecap="round"
        />
      </svg>

      {/* Inner Counter-Rotating Optical Reticle */}
      <svg
        viewBox="0 0 48 48"
        className="animate-optical-spin-slow absolute inset-0 h-full w-full"
        fill="none"
      >
        <circle
          cx="24"
          cy="24"
          r="12"
          stroke="rgba(245, 247, 252, 0.34)"
          strokeWidth="1.2"
          strokeDasharray="3 5"
        />
      </svg>

      {/* Spectral Cyan Core Index */}
      <span className="h-1.5 w-1.5 rounded-full bg-[#7ae2ec] shadow-[0_0_8px_#7ae2ec]" />
    </div>
  );
}

export function PlayerCenterOverlays({
  playing,
  buffering,
  flash,
  pausedCaption,
  compact = false,
  suppressPauseBadge = false,
  onResume,
}: PlayerCenterOverlaysProps) {
  const showPausedOverlay = !playing && !buffering && !suppressPauseBadge;

  return (
    <>
      {/* Measured Screening-Room Dim While Paused or Buffering */}
      <AnimatePresence>
        {(showPausedOverlay || Boolean(buffering)) && (
          <motion.div
            aria-hidden="true"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.2 }}
            className="pointer-events-none absolute inset-0 z-20 bg-black/32"
          />
        )}
      </AnimatePresence>

      {/* 1. Optical Stream Handshake & Buffering HUD */}
      <AnimatePresence>
        {buffering && (
          <motion.div
            key="optical-buffering"
            data-testid="player-buffering-overlay"
            initial={{ opacity: 0, scale: 0.96 }}
            animate={{ opacity: 1, scale: 1 }}
            exit={{ opacity: 0, scale: 0.97 }}
            transition={{ duration: 0.18, ease: [0.16, 1, 0.3, 1] }}
            className="pointer-events-none absolute inset-0 z-30 flex items-center justify-center px-4"
          >
            <div
              className={`surface-player-dock flex items-center gap-3.5 rounded-[18px] ${
                compact ? 'px-4 py-2.5' : 'px-5 py-3.5'
              }`}
            >
              <OpticalSpinner size={compact ? 30 : 38} />
              <div className="min-w-0 pr-1 text-left">
                <div
                  className={`truncate font-semibold text-white ${
                    compact ? 'text-[12.5px]' : 'text-[14px]'
                  }`}
                >
                  {buffering.label}
                </div>
                {buffering.sublabel && (
                  <div
                    className={`font-tech mt-0.5 truncate text-white/64 ${
                      compact ? 'text-[10.5px]' : 'text-[11.5px]'
                    }`}
                  >
                    {buffering.sublabel}
                  </div>
                )}
              </div>
            </div>
          </motion.div>
        )}
      </AnimatePresence>

      {/* 2. Centered Optical Glass Play Trigger When Paused */}
      <AnimatePresence>
        {showPausedOverlay && (
          <motion.div
            key="paused-center-play"
            data-testid="player-paused-overlay"
            initial={{ opacity: 0, scale: 0.94 }}
            animate={{ opacity: 1, scale: 1 }}
            exit={{ opacity: 0, scale: 1.04 }}
            transition={{ duration: 0.18, ease: [0.16, 1, 0.3, 1] }}
            className="pointer-events-none absolute inset-0 z-30 flex flex-col items-center justify-center gap-3"
          >
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                onResume();
              }}
              aria-label="继续播放"
              className={`pointer-events-auto group flex items-center justify-center rounded-full border border-white/30 bg-[#0d0f18]/78 text-white shadow-[0_20px_50px_-8px_rgba(0,0,0,0.88),0_0_0_1.5px_rgba(155,123,255,0.4)] backdrop-blur-xl transition-[transform,background-color,border-color,color] duration-150 hover:scale-105 hover:border-white hover:bg-white hover:text-[#090a0e] active:scale-96 ${
                compact ? 'h-14 w-14' : 'h-[72px] w-[72px]'
              }`}
            >
              <Play
                className={`fill-current transition-transform duration-150 group-hover:scale-105 ${
                  compact ? 'ml-0.5 h-6 w-6' : 'ml-1 h-7 w-7'
                }`}
              />
            </button>
            <span
              className={`font-tech rounded-full border border-white/16 bg-[#0d0f18]/78 px-3.5 py-1 tracking-[0.02em] text-white/92 backdrop-blur-md ${
                compact ? 'text-[10.5px]' : 'text-[12px]'
              }`}
            >
              {pausedCaption}
            </span>
          </motion.div>
        )}
      </AnimatePresence>

      {/* 3. Transient Seek / Audio / Lock Feedback Readout */}
      <AnimatePresence>
        {flash && !buffering && (
          <motion.div
            key={flash.id}
            initial={{ opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: -4 }}
            transition={{ duration: 0.16 }}
            className={`pointer-events-none absolute inset-x-0 z-30 flex justify-center ${
              showPausedOverlay ? 'top-[26%]' : 'top-1/2 -translate-y-1/2'
            }`}
          >
            <div className="surface-player-dock flex items-center gap-2 rounded-full px-4 py-1.5 text-[12.5px] font-medium whitespace-nowrap text-white">
              {flash.kind === 'seek-fwd' && <FastForward className="h-3.5 w-3.5 text-[#7ae2ec]" />}
              {flash.kind === 'seek-back' && <Rewind className="h-3.5 w-3.5 text-[#7ae2ec]" />}
              {flash.kind === 'mute' && <VolumeX className="h-3.5 w-3.5 text-white" />}
              {flash.kind === 'unmute' && <Volume2 className="h-3.5 w-3.5 text-[#7ae2ec]" />}
              {flash.kind === 'lock' && <Lock className="h-3.5 w-3.5 text-[#7ae2ec]" />}
              <span className="font-tech">{flash.label}</span>
            </div>
          </motion.div>
        )}
      </AnimatePresence>
    </>
  );
}
