/**
 * Irisoptic v2 — High-Performance Authentic Apple Liquid Glass Optical Refraction Engine
 * Uses single-pass mathematically smooth Snell's-law bevel & spherical displacement maps
 * so Chromium `backdrop-filter: url(#...)` physically bends background light around curved rims
 * at 60fps with zero multi-pass shader stutter.
 */

function clamp(v, lo, hi) {
  return v < lo ? lo : v > hi ? hi : v;
}

function sdfRoundedRect(px, py, bx, by, r) {
  const qx = Math.abs(px) - bx + r;
  const qy = Math.abs(py) - by + r;
  return Math.hypot(Math.max(qx, 0), Math.max(qy, 0)) + Math.min(Math.max(qx, qy), 0) - r;
}

function buildBevelDisplacementPng({ width, height, radius, bevelPx, strength = 1.0, spherical = false }) {
  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  const ctx = canvas.getContext('2d');
  const img = ctx.createImageData(width, height);
  const data = img.data;
  const hx = width / 2;
  const hy = height / 2;
  const eps = 1.0;

  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const px = x + 0.5 - hx;
      const py = y + 0.5 - hy;
      const idx = (y * width + x) * 4;
      let dx = 0;
      let dy = 0;

      if (spherical) {
        const nx = px / hx;
        const ny = py / hy;
        const r2 = nx * nx + ny * ny;
        if (r2 < 1.0) {
          const r = Math.sqrt(r2);
          const bend = Math.pow(r, 2.0) * strength;
          dx = -nx * bend;
          dy = -ny * bend;
        }
      } else {
        const d = sdfRoundedRect(px, py, hx, hy, radius);
        if (d <= 0) {
          const distFromEdge = -d;
          if (distFromEdge < bevelPx) {
            const t = clamp(distFromEdge / bevelPx, 0, 1);
            const profile = Math.pow(1 - t, 2.2) * strength;
            const gx = sdfRoundedRect(px + eps, py, hx, hy, radius) - sdfRoundedRect(px - eps, py, hx, hy, radius);
            const gy = sdfRoundedRect(px, py + eps, hx, hy, radius) - sdfRoundedRect(px, py - eps, hx, hy, radius);
            const glen = Math.hypot(gx, gy) || 1;
            dx = -(gx / glen) * profile;
            dy = -(gy / glen) * profile;
          }
        }
      }

      data[idx] = Math.round(clamp(128 + dx * 127, 0, 255));
      data[idx + 1] = Math.round(clamp(128 + dy * 127, 0, 255));
      data[idx + 2] = 128;
      data[idx + 3] = 255;
    }
  }

  ctx.putImageData(img, 0, 0);
  return canvas.toDataURL('image/png');
}

function makeFastRefractFilter(id, mapUrl, scale) {
  return `
    <filter id="${id}" x="0%" y="0%" width="100%" height="100%" color-interpolation-filters="sRGB">
      <feImage href="${mapUrl}" x="0%" y="0%" width="100%" height="100%" preserveAspectRatio="none" result="bevelMap" />
      <feDisplacementMap in="SourceGraphic" in2="bevelMap" scale="${scale}" xChannelSelector="R" yChannelSelector="G" />
    </filter>
  `;
}

let initialized = false;

export function initLiquidGlassFilters() {
  if (initialized || typeof document === 'undefined') return;
  initialized = true;

  try {
    const pillPng = buildBevelDisplacementPng({ width: 256, height: 64, radius: 32, bevelPx: 22, strength: 1.0 });
    const orbPng = buildBevelDisplacementPng({ width: 128, height: 128, radius: 64, bevelPx: 64, strength: 1.0, spherical: true });

    const svgWrap = document.createElement('div');
    svgWrap.setAttribute('aria-hidden', 'true');
    svgWrap.style.cssText = 'position:fixed;width:0;height:0;overflow:hidden;pointer-events:none;';
    svgWrap.innerHTML = `
      <svg width="0" height="0" xmlns="http://www.w3.org/2000/svg">
        <defs>
          ${makeFastRefractFilter('lg-refract-pill', pillPng, 26)}
          ${makeFastRefractFilter('lg-refract-orb', orbPng, 34)}
        </defs>
      </svg>
    `;
    document.body.prepend(svgWrap);

    // Document-scoped inline style so url(#...) resolves natively in Chromium!
    // Applied ONLY to small floating optical glass capsules (.lg-glass) & spherical orbs (.lg-orb) for locked 60fps!
    const styleEl = document.createElement('style');
    styleEl.id = 'lg-optical-style';
    styleEl.textContent = `
      @supports (backdrop-filter: blur(1px)) {
        .lg-glass:not(.lg-frosted-nav) {
          backdrop-filter: url(#lg-refract-pill) blur(2px) saturate(215%) brightness(1.08) contrast(1.04) !important;
          -webkit-backdrop-filter: url(#lg-refract-pill) blur(2px) saturate(215%) brightness(1.08) contrast(1.04) !important;
        }
        .lg-orb:not(.lg-frosted-nav) {
          backdrop-filter: url(#lg-refract-orb) blur(1.5px) saturate(230%) brightness(1.12) contrast(1.05) !important;
          -webkit-backdrop-filter: url(#lg-refract-orb) blur(1.5px) saturate(230%) brightness(1.12) contrast(1.05) !important;
        }
        [data-theme="light"] .lg-glass:not(.lg-frosted-nav) {
          backdrop-filter: url(#lg-refract-pill) blur(2px) saturate(195%) brightness(1.06) contrast(1.03) !important;
          -webkit-backdrop-filter: url(#lg-refract-pill) blur(2px) saturate(195%) brightness(1.06) contrast(1.03) !important;
        }
      }
    `;
    document.head.appendChild(styleEl);
  } catch (err) {
    console.warn('Liquid glass filter init skipped:', err);
  }
}
