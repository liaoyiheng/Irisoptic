interface AppleSwitchProps {
  checked: boolean;
  onChange: (next: boolean) => void;
  ariaLabel: string;
  size?: 'sm' | 'md';
  disabled?: boolean;
}

export function AppleSwitch({
  checked,
  onChange,
  ariaLabel,
  size = 'md',
  disabled = false,
}: AppleSwitchProps) {
  const isSm = size === 'sm';
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={ariaLabel}
      disabled={disabled}
      onClick={(e) => {
        e.stopPropagation();
        if (!disabled) onChange(!checked);
      }}
      className={`relative inline-flex shrink-0 items-center rounded-full transition-colors duration-200 focus-visible:outline-2 focus-visible:outline-[var(--accent)] disabled:opacity-45 ${
        isSm ? 'h-5 w-9' : 'h-6 w-11'
      } ${checked ? 'bg-[var(--accent)]' : 'bg-[var(--hairline-strong)]'}`}
    >
      <span
        className={`inline-block rounded-full bg-white shadow-sm transition-transform duration-200 ${
          isSm
            ? `h-4 w-4 ${checked ? 'translate-x-4.5' : 'translate-x-0.5'}`
            : `h-5 w-5 ${checked ? 'translate-x-5.5' : 'translate-x-0.5'}`
        }`}
      />
    </button>
  );
}

interface QrMatrixProps {
  seedText: string;
  size?: number;
  className?: string;
}

/**
 * Deterministic crisp vector QR code matrix for LAN pairing and cloud drive QR login.
 */
export function QrMatrix({ seedText, size = 148, className = '' }: QrMatrixProps) {
  const cells = 21;
  let hash = 2166136261;
  for (let i = 0; i < seedText.length; i += 1) {
    hash ^= seedText.charCodeAt(i);
    hash = Math.imul(hash, 16777619);
  }

  const isFinder = (r: number, c: number) => {
    const inBox = (br: number, bc: number) => r >= br && r < br + 7 && c >= bc && c < bc + 7;
    if (!inBox(0, 0) && !inBox(0, cells - 7) && !inBox(cells - 7, 0)) return null;
    const lr = r < 7 ? r : r - (cells - 7);
    const lc = c < 7 ? c : c - (cells - 7);
    if (lr === 0 || lr === 6 || lc === 0 || lc === 6) return true;
    if (lr >= 2 && lr <= 4 && lc >= 2 && lc <= 4) return true;
    return false;
  };

  const pathParts: string[] = [];
  for (let r = 0; r < cells; r += 1) {
    for (let c = 0; c < cells; c += 1) {
      const finder = isFinder(r, c);
      let on = false;
      if (finder !== null) {
        on = finder;
      } else if (r === 6 || c === 6) {
        on = (r + c) % 2 === 0;
      } else {
        const bit = ((hash ^ (r * 73856093) ^ (c * 19349663)) >>> 0) % 11;
        on = bit < 5;
      }
      if (on) pathParts.push(`M${c} ${r}h1v1h-1z`);
    }
  }

  return (
    <div
      className={`inline-flex items-center justify-center rounded-[14px] bg-white p-2.5 shadow-inner ring-1 ring-black/10 ${className}`}
      style={{ width: size, height: size }}
    >
      <svg
        viewBox={`0 0 ${cells} ${cells}`}
        width={size - 20}
        height={size - 20}
        shapeRendering="crispEdges"
        aria-label={`二维码：${seedText}`}
      >
        <rect width={cells} height={cells} fill="#ffffff" />
        <path d={pathParts.join('')} fill="#11131a" />
      </svg>
    </div>
  );
}
