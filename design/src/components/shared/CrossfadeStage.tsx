import { useEffect, useRef, useState } from 'react';

interface CrossfadeBackdropProps {
  src: string;
  alt: string;
  ambientHue: string;
  dimmed?: boolean;
  blurStage?: boolean;
  className?: string;
}

/**
 * Zero-flicker persistent Cinema Screening-Room cross-dissolve backdrop.
 * Renders the active frame synchronously on top with pure CSS opacity reveal
 * and keeps workspace views completely clean and architectural when blurStage is active.
 */
export function CrossfadeBackdrop({
  src,
  alt,
  dimmed = false,
  blurStage = false,
  className = '',
}: CrossfadeBackdropProps) {
  const lastSrcRef = useRef<string>(src);
  const [prevSrc, setPrevSrc] = useState<string | null>(null);

  useEffect(() => {
    if (src === lastSrcRef.current) return;
    const outgoing = lastSrcRef.current;
    lastSrcRef.current = src;
    setPrevSrc(outgoing);

    const timer = window.setTimeout(() => {
      setPrevSrc(null);
    }, 460);
    return () => window.clearTimeout(timer);
  }, [src]);

  const filterClass = blurStage
    ? 'scale-105 blur-3xl opacity-0 dark:opacity-12'
    : dimmed
      ? 'opacity-45 scale-100'
      : 'opacity-100 scale-100';

  return (
    <div
      aria-hidden="true"
      className={`pointer-events-none absolute inset-0 overflow-hidden bg-[var(--app-bg)] ${className}`}
    >
      {prevSrc && prevSrc !== src && (
        <img
          src={prevSrc}
          alt=""
          referrerPolicy="no-referrer"
          className={`absolute inset-0 h-full w-full object-cover transition-[filter,transform,opacity] duration-400 ${filterClass}`}
        />
      )}

      <div key={src} className="animate-backdrop-reveal absolute inset-0">
        <img
          src={src}
          alt={alt}
          referrerPolicy="no-referrer"
          className={`h-full w-full object-cover transition-[filter,transform,opacity] duration-450 ease-[cubic-bezier(0.16,1,0.3,1)] ${filterClass}`}
        />
      </div>
    </div>
  );
}

export function CrossfadeText({
  k,
  keyId,
  children,
}: {
  k?: string;
  keyId?: string;
  children: React.ReactNode;
}) {
  return (
    <div key={k ?? keyId} className="animate-backdrop-reveal">
      {children}
    </div>
  );
}

