import { useEffect, useRef, useState } from 'react';
import { motion } from 'motion/react';
import { ART_URL } from '../../data/catalog';
import { computeSplashCompletionState } from '../../lib/tvboxLogic';
import type { PlatformId, ThemeMode } from '../StageBar';

interface SplashScreenProps {
  platform: PlatformId;
  theme?: ThemeMode;
  assetUrls: string[];
  minDisplayMs?: number;
  maxDurationMs?: number;
  onComplete: () => void;
}

export function SplashScreen({
  platform,
  assetUrls,
  minDisplayMs = 920,
  maxDurationMs = 3000,
  onComplete,
}: SplashScreenProps) {
  const isPhone = platform === 'phone';
  const totalCount = Math.max(1, assetUrls.length);
  const [loadedCount, setLoadedCount] = useState(0);
  const [elapsedMs, setElapsedMs] = useState(0);
  const finishedRef = useRef(false);
  const onCompleteRef = useRef(onComplete);
  onCompleteRef.current = onComplete;

  // Real preloading of home-page visual assets (backdrops, posters, crystal emblems)
  useEffect(() => {
    let cancelled = false;
    finishedRef.current = false;
    setLoadedCount(0);
    setElapsedMs(0);

    const startedAt = performance.now();
    let settled = 0;

    const markSettled = () => {
      if (cancelled) return;
      settled += 1;
      setLoadedCount(settled);
    };

    const images: HTMLImageElement[] = assetUrls.map((url) => {
      const img = new Image();
      img.decoding = 'async';
      img.referrerPolicy = 'no-referrer';
      const finishImg = () => {
        if (typeof img.decode === 'function') {
          img.decode().catch(() => undefined).finally(markSettled);
        } else {
          markSettled();
        }
      };
      img.onload = finishImg;
      img.onerror = markSettled;
      img.src = url;
      if (img.complete) {
        queueMicrotask(finishImg);
      }
      return img;
    });

    const tick = window.setInterval(() => {
      if (cancelled) return;
      const nowElapsed = Math.round(performance.now() - startedAt);
      setElapsedMs(nowElapsed);
    }, 50);

    // Strict hard ceiling guarantee (<= 3000ms)
    const hardCapTimer = window.setTimeout(() => {
      if (cancelled || finishedRef.current) return;
      finishedRef.current = true;
      setElapsedMs(maxDurationMs);
      onCompleteRef.current();
    }, maxDurationMs);

    return () => {
      cancelled = true;
      window.clearInterval(tick);
      window.clearTimeout(hardCapTimer);
      images.forEach((img) => {
        img.onload = null;
        img.onerror = null;
      });
    };
  }, [assetUrls, maxDurationMs]);

  const status = computeSplashCompletionState(
    loadedCount,
    totalCount,
    elapsedMs,
    minDisplayMs,
    maxDurationMs
  );

  useEffect(() => {
    if (!status.shouldFinish || finishedRef.current) return;
    finishedRef.current = true;
    const exitDelay = window.setTimeout(() => {
      onCompleteRef.current();
    }, 120);
    return () => window.clearTimeout(exitDelay);
  }, [status.shouldFinish]);

  const splashSrc = isPhone ? ART_URL.splash_phone : ART_URL.splash_wide;

  return (
    <motion.div
      key="irisoptic-splash-screen"
      initial={{ opacity: 1 }}
      animate={{ opacity: 1 }}
      exit={{ opacity: 0 }}
      transition={{ duration: 0.35, ease: [0.16, 1, 0.3, 1] }}
      role="status"
      aria-label="Irisoptic 启动与资源预载"
      data-preload-progress={`${Math.min(loadedCount, totalCount)}/${totalCount}`}
      className="absolute inset-0 z-[70] overflow-hidden bg-[#f6f8fc] select-none"
    >
      {/* Pure Light-Mode Optical Prism Splash Artwork (Static, No Scale, No Text/Bars/Rings) */}
      <img
        src={splashSrc}
        alt=""
        aria-hidden="true"
        referrerPolicy="no-referrer"
        className="pointer-events-none absolute inset-0 h-full w-full object-cover object-center"
      />
    </motion.div>
  );
}
