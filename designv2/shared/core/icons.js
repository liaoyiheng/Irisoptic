/**
 * Irisoptic v2 — Inline SVG Icon Set & Brand Mark Helper
 * Clean 1.75px rounded optical strokes; brand marks strictly use the 5 permitted product assets.
 */
import { BRAND_BASE } from '../data/catalog.js';

const SVG_PATHS = {
  drama: '<rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="M7 5v14M17 5v14M3 9.5h4M17 9.5h4M3 14.5h4M17 14.5h4"/>',
  anime: '<path d="M12 3l2.1 5.4L20 10.5l-5.9 2.1L12 18l-2.1-5.4L4 10.5l5.9-2.1L12 3z"/><circle cx="18.5" cy="5.5" r="1.2" fill="currentColor" stroke="none"/>',
  live: '<circle cx="12" cy="12" r="2.2" fill="currentColor" stroke="none"/><path d="M8.5 8.5a5 5 0 0 0 0 7M15.5 8.5a5 5 0 0 1 0 7M5.6 5.6a9 9 0 0 0 0 12.8M18.4 5.6a9 9 0 0 1 0 12.8"/>',
  tv: '<rect x="3" y="6.5" width="18" height="12" rx="2.5"/><path d="M8.5 3.5L12 6.5l3.5-3M8 21h8"/>',
  search: '<circle cx="11" cy="11" r="6.5"/><path d="M16 16l4.5 4.5"/>',
  heart: '<path d="M12 20s-7-4.4-8.8-8.6C1.8 8.2 3.8 5 7.2 5c2 0 3.6 1 4.8 2.6C13.2 6 14.8 5 16.8 5c3.4 0 5.4 3.2 4 6.4C19 15.6 12 20 12 20z"/>',
  heartFilled: '<path fill="currentColor" d="M12 20s-7-4.4-8.8-8.6C1.8 8.2 3.8 5 7.2 5c2 0 3.6 1 4.8 2.6C13.2 6 14.8 5 16.8 5c3.4 0 5.4 3.2 4 6.4C19 15.6 12 20 12 20z"/>',
  history: '<path d="M4 12a8 8 0 1 0 2.3-5.6L4 8.8"/><path d="M4 4v4.8h4.8M12 7.5v4.7l3.2 1.9"/>',
  settings: '<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.6 1.6 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.6 1.6 0 0 0-1.8-.3 1.6 1.6 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.6 1.6 0 0 0-1-1.5 1.6 1.6 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.6 1.6 0 0 0 .3-1.8 1.6 1.6 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.6 1.6 0 0 0 1.5-1 1.6 1.6 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.6 1.6 0 0 0 1.8.3h.1a1.6 1.6 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.6 1.6 0 0 0 1 1.5 1.6 1.6 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.6 1.6 0 0 0-.3 1.8v.1a1.6 1.6 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.6 1.6 0 0 0-1.5 1z"/>',
  play: '<path fill="currentColor" stroke="none" d="M7 5.6c0-1 1.1-1.6 1.9-1.1l10.2 6.4c.8.5.8 1.7 0 2.2L8.9 19.5c-.8.5-1.9-.1-1.9-1.1V5.6z"/>',
  pause: '<rect x="6.5" y="5" width="4" height="14" rx="1.2" fill="currentColor" stroke="none"/><rect x="13.5" y="5" width="4" height="14" rx="1.2" fill="currentColor" stroke="none"/>',
  prev: '<path d="M6 5.5v13"/><path fill="currentColor" stroke="none" d="M18 6.4c0-.9-1-1.4-1.8-.9L8.6 11.1c-.7.5-.7 1.4 0 1.9l7.6 5.6c.8.5 1.8 0 1.8-.9V6.4z"/>',
  next: '<path d="M18 5.5v13"/><path fill="currentColor" stroke="none" d="M6 6.4c0-.9 1-1.4 1.8-.9l7.6 5.6c.7.5.7 1.4 0 1.9l-7.6 5.6c-.8.5-1.8 0-1.8-.9V6.4z"/>',
  volume: '<path d="M5 9.5h3.5L13 5.5v13l-4.5-4H5a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1z"/><path d="M16.5 9a4.2 4.2 0 0 1 0 6M19 6.5a7.8 7.8 0 0 1 0 11"/>',
  mute: '<path d="M5 9.5h3.5L13 5.5v13l-4.5-4H5a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1z"/><path d="M16.5 9.5l4.5 4.5M21 9.5l-4.5 4.5"/>',
  fullscreen: '<path d="M4 9V5.5A1.5 1.5 0 0 1 5.5 4H9M15 4h3.5A1.5 1.5 0 0 1 20 5.5V9M20 15v3.5a1.5 1.5 0 0 1-1.5 1.5H15M9 20H5.5A1.5 1.5 0 0 1 4 18.5V15"/>',
  exitFullscreen: '<path d="M9 4v3.5A1.5 1.5 0 0 1 7.5 9H4M20 9h-3.5A1.5 1.5 0 0 1 15 7.5V4M15 20v-3.5a1.5 1.5 0 0 1 1.5-1.5H20M4 15h3.5A1.5 1.5 0 0 1 9 16.5V20"/>',
  cast: '<path d="M3 16.5a4.5 4.5 0 0 1 4.5 4.5M3 12.5A8.5 8.5 0 0 1 11.5 21M3 20.5h.01"/><path d="M3 8.5V6.5A2.5 2.5 0 0 1 5.5 4h13A2.5 2.5 0 0 1 21 6.5v11a2.5 2.5 0 0 1-2.5 2.5H15"/>',
  back: '<path d="M15 5l-7 7 7 7"/>',
  close: '<path d="M6 6l12 12M18 6L6 18"/>',
  refresh: '<path d="M20 12a8 8 0 1 1-2.3-5.6L20 8.5"/><path d="M20 4v4.5h-4.5"/>',
  lock: '<rect x="5" y="10.5" width="14" height="10" rx="2.5"/><path d="M8.5 10.5V7.5a3.5 3.5 0 0 1 7 0v3"/>',
  unlock: '<rect x="5" y="10.5" width="14" height="10" rx="2.5"/><path d="M8.5 10.5V7.5a3.5 3.5 0 0 1 6.4-2"/>',
  sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2.5v2M12 19.5v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2.5 12h2M19.5 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>',
  moon: '<path d="M19.5 14.5A7.5 7.5 0 0 1 9.5 4.5a7.5 7.5 0 1 0 10 10z"/>',
  qr: '<rect x="4" y="4" width="6" height="6" rx="1"/><rect x="14" y="4" width="6" height="6" rx="1"/><rect x="4" y="14" width="6" height="6" rx="1"/><path d="M14 14h2.5v2.5M19 14h1v6h-6v-1M16.5 19h.5"/>',
  cloud: '<path d="M7 18h10.5a4 4 0 0 0 .8-7.9A5.5 5.5 0 0 0 7.7 8.4 4.2 4.2 0 0 0 7 18z"/>',
  trash: '<path d="M4 7h16M9 7V5a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v2M6.5 7l1 12.5A1.5 1.5 0 0 0 9 21h6a1.5 1.5 0 0 0 1.5-1.5L17.5 7"/>',
  check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
  alert: '<path d="M12 4L3.2 19.2A1 1 0 0 0 4.1 20.7h15.8a1 1 0 0 0 .9-1.5L12 4z"/><path d="M12 10v4.2M12 17.2h.01"/>',
  stats: '<path d="M4 18V12M9.5 18V8M15 18v-5M20 18V6"/>',
  chevronRight: '<path d="M9 6l6 6-6 6"/>',
  filter: '<path d="M4 6h16M7 12h10M10 18h4"/>',
  layers: '<path d="M12 4l8 4.5-8 4.5-8-4.5L12 4zM4 13l8 4.5 8-4.5M4 17l8 4.5 8-4.5"/>',
  bookmark: '<path d="M6.5 4h11A1.5 1.5 0 0 1 19 5.5V20l-7-4-7 4V5.5A1.5 1.5 0 0 1 6.5 4z"/>',
  rotate: '<rect x="5" y="4" width="14" height="16" rx="2.5"/><path d="M10 17h4"/>',
  subtitles: '<rect x="3" y="5.5" width="18" height="13" rx="2"/><path d="M7 13h4M13 13h4M7 16h6"/>',
  grid: '<rect x="4" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="4" y="13.5" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.5"/>',
  sidebar: '<rect x="3.5" y="4.5" width="17" height="15" rx="2.5"/><path d="M9 4.5v15"/>',
  send: '<path d="M21 3L10 14"/><path d="M21 3l-7 18-4-7-7-4 18-7z"/>',
  folder: '<path d="M3.5 6.5A2 2 0 0 1 5.5 4.5h4l2 2h7a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-11z"/>',
  phone: '<rect x="7" y="2.5" width="10" height="19" rx="2.5"/><path d="M10.5 18h3"/>',
  tablet: '<rect x="3" y="4.5" width="18" height="15" rx="2.5"/><path d="M18 11v2"/>',
  monitor: '<rect x="3" y="4" width="18" height="13" rx="2.2"/><path d="M8 20.5h8M12 17v3.5"/>',
  forward: '<path d="M9 5l7 7-7 7"/>',
  danmaku: '<rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="M6.5 9.5h7M15.5 9.5h2M6.5 14h4M12.5 14h5"/>',
};

export function icon(name, size = 18, cls = '') {
  const path = SVG_PATHS[name] || '';
  return `<svg class="ico ${cls}" width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${path}</svg>`;
}

/**
 * Returns the exact permitted Irisoptic brand mark matched to light/dark theme.
 */
export function brandIconSrc(theme = 'dark', variant = 'app') {
  if (variant === 'mono') return `${BRAND_BASE}/brand_mark_mono.svg`;
  if (variant === 'transparent') {
    return theme === 'light'
      ? `${BRAND_BASE}/brand_mark_transparent_light.png`
      : `${BRAND_BASE}/brand_mark_transparent_dark.png`;
  }
  return theme === 'light'
    ? `${BRAND_BASE}/brand_icon_light_512.png`
    : `${BRAND_BASE}/brand_icon_dark_512.png`;
}

export function formatTime(sec) {
  if (!Number.isFinite(sec) || sec < 0) return '00:00';
  const s = Math.floor(sec);
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const rem = s % 60;
  if (h > 0) {
    return `${h}:${String(m).padStart(2, '0')}:${String(rem).padStart(2, '0')}`;
  }
  return `${String(m).padStart(2, '0')}:${String(rem).padStart(2, '0')}`;
}

/**
 * Generates an authentic, high-contrast 21x21 QR-style SVG (Version 1 layout)
 * with 3 rounded finder patterns, timing tracks, deterministic data modules,
 * quiet zone, and centered provider badge.
 */
export function renderDemoQrSvg(seedInput = 'irisoptic-1', { size = 160, badge = '云', accent = '#111216' } = {}) {
  const N = 21;
  const seedStr = String(seedInput || '1');
  let h = 2166136261;
  for (let i = 0; i < seedStr.length; i++) {
    h ^= seedStr.charCodeAt(i);
    h = Math.imul(h, 16777619) >>> 0;
  }

  const isFinderArea = (r, c) =>
    (r < 8 && c < 8) || (r < 8 && c >= N - 8) || (r >= N - 8 && c < 8);
  const isCenterBadge = (r, c) => r >= 8 && r <= 12 && c >= 8 && c <= 12;

  const rects = [];
  for (let r = 0; r < N; r++) {
    for (let c = 0; c < N; c++) {
      if (isFinderArea(r, c) || isCenterBadge(r, c)) continue;
      // Timing tracks on row 6 / col 6
      let on = false;
      if (r === 6 || c === 6) {
        on = (r + c) % 2 === 0;
      } else {
        const mix = ((h ^ Math.imul(r + 11, 374761393) ^ Math.imul(c + 23, 668265263)) >>> 0);
        on = ((mix >>> ((r + c) % 7)) & 3) !== 0;
      }
      if (on) {
        rects.push(`<rect x="${c + 2}" y="${r + 2}" width="0.92" height="0.92" rx="0.22" fill="#111318"/>`);
      }
    }
  }

  const finder = (x, y) => `
    <rect x="${x + 2}" y="${y + 2}" width="7" height="7" rx="1.4" fill="#111318"/>
    <rect x="${x + 3}" y="${y + 3}" width="5" height="5" rx="0.8" fill="#FFFFFF"/>
    <rect x="${x + 4}" y="${y + 4}" width="3" height="3" rx="0.55" fill="#111318"/>
  `;

  const safeBadge = String(badge || 'QR').slice(0, 3)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');

  return `
    <svg width="${size}" height="${size}" viewBox="0 0 25 25" xmlns="http://www.w3.org/2000/svg" style="display:block;border-radius:14px;background:#FFFFFF;box-shadow:0 8px 24px rgba(0,0,0,0.22)" role="img" aria-label="扫码授权示意图">
      <rect x="0" y="0" width="25" height="25" rx="2.2" fill="#FFFFFF"/>
      ${finder(0, 0)}
      ${finder(14, 0)}
      ${finder(0, 14)}
      ${rects.join('')}
      <rect x="9.6" y="9.6" width="5.8" height="5.8" rx="1.35" fill="#FFFFFF"/>
      <rect x="10.2" y="10.2" width="4.6" height="4.6" rx="1.0" fill="${accent}"/>
      <text x="12.5" y="13.2" text-anchor="middle" fill="#FFFFFF" font-size="1.95" font-weight="800" font-family="system-ui,sans-serif">${safeBadge}</text>
    </svg>
  `;
}
