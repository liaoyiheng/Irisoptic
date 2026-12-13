/**
 * Irisoptic TV — 10-Foot Apple tvOS Spatial Focus & Motion Engine
 *
 * Design principles:
 *  - Deterministic 2D spatial navigation with horizontal rail lock & vertical stage glide
 *  - Seamless transition between top floating liquid-glass dock (#tv-dock) and main stage (#tv-stage)
 *  - Strict focus trap stack for glass drawers/modals/player with exact returnFocusId restoration
 *  - Non-stealing dynamic DOM updates: preserveFocus() anchors by data-focus-id even when async
 *    search results prepend above the current item
 *  - Subtle Web Audio tactile focus ticks (optional, zero audio files)
 */

class TactileAudio {
  constructor() {
    this.enabled = true;
    this.ctx = null;
  }

  _ensure() {
    if (!this.enabled || typeof window === 'undefined') return null;
    if (!this.ctx) {
      const Ctor = window.AudioContext || window.webkitAudioContext;
      if (!Ctor) return null;
      try {
        this.ctx = new Ctor();
      } catch (_) {
        return null;
      }
    }
    if (this.ctx.state === 'suspended') {
      this.ctx.resume().catch(() => {});
    }
    return this.ctx;
  }

  play(kind = 'move') {
    const ctx = this._ensure();
    if (!ctx) return;
    try {
      const now = ctx.currentTime;
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = 'sine';
      if (kind === 'move') {
        osc.frequency.setValueAtTime(520, now);
        osc.frequency.exponentialRampToValueAtTime(340, now + 0.018);
        gain.gain.setValueAtTime(0.03, now);
        gain.gain.exponentialRampToValueAtTime(0.0001, now + 0.02);
      } else if (kind === 'ok') {
        osc.frequency.setValueAtTime(640, now);
        osc.frequency.exponentialRampToValueAtTime(860, now + 0.036);
        gain.gain.setValueAtTime(0.045, now);
        gain.gain.exponentialRampToValueAtTime(0.0001, now + 0.045);
      } else if (kind === 'back') {
        osc.frequency.setValueAtTime(420, now);
        osc.frequency.exponentialRampToValueAtTime(260, now + 0.04);
        gain.gain.setValueAtTime(0.038, now);
        gain.gain.exponentialRampToValueAtTime(0.0001, now + 0.045);
      } else if (kind === 'bump') {
        osc.frequency.setValueAtTime(160, now);
        gain.gain.setValueAtTime(0.032, now);
        gain.gain.exponentialRampToValueAtTime(0.0001, now + 0.03);
      }
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(now);
      osc.stop(now + 0.055);
    } catch (_) {
      // Ignore audio errors
    }
  }
}

export class TvFocusEngine {
  constructor({ onFocusChange }) {
    this.onFocusChange = onFocusChange;
    this.currentEl = null;
    this.currentId = null;
    this.stageMemoryId = null;
    this.railMemory = new Map();
    this.trapStack = []; // [{ container, returnFocusId }]
    this.lastRepeatTs = 0;
    this.audio = new TactileAudio();
  }

  getActiveTrap() {
    return this.trapStack.length ? this.trapStack[this.trapStack.length - 1] : null;
  }

  pushTrap(container, returnFocusId = null) {
    this.trapStack.push({
      container,
      returnFocusId: returnFocusId || this.currentId,
    });
  }

  popTrap({ restoreFocus = true } = {}) {
    const popped = this.trapStack.pop();
    if (!popped) return null;
    if (restoreFocus && popped.returnFocusId) {
      requestAnimationFrame(() => {
        if (!this.focusById(popped.returnFocusId, { silent: true })) {
          this.focusFirstInActiveScope({ silent: true });
        }
      });
    }
    return popped;
  }

  clearTraps() {
    this.trapStack = [];
  }

  _isVisible(el) {
    if (!el || !el.isConnected || el.disabled) return false;
    const rect = el.getBoundingClientRect();
    return rect.width > 1 && rect.height > 1;
  }

  _getScopeRoot() {
    const trap = this.getActiveTrap();
    return trap ? trap.container : document.getElementById('tv-app');
  }

  _getAllFocusables(root = this._getScopeRoot()) {
    if (!root) return [];
    return Array.from(root.querySelectorAll('[data-focusable="true"]')).filter((el) =>
      this._isVisible(el)
    );
  }

  focusById(focusId, opts = {}) {
    if (!focusId) return false;
    const root = this._getScopeRoot();
    if (!root) return false;
    const el = root.querySelector(`[data-focus-id="${CSS.escape(focusId)}"]`);
    if (el && this._isVisible(el)) {
      return this.focusElement(el, opts);
    }
    return false;
  }

  focusFirstInActiveScope(opts = {}) {
    const all = this._getAllFocusables();
    if (!all.length) return false;
    // Prefer first item in stage if no trap is active
    const trap = this.getActiveTrap();
    if (!trap) {
      const stageFirst = all.find((el) => el.dataset.focusZone !== 'dock');
      if (stageFirst) return this.focusElement(stageFirst, opts);
    }
    return this.focusElement(all[0], opts);
  }

  focusElement(el, { silent = false, scroll = true } = {}) {
    if (!this._isVisible(el)) return false;
    if (this.currentEl && this.currentEl !== el) {
      this.currentEl.classList.remove('is-focused');
    }
    this.currentEl = el;
    this.currentId = el.dataset.focusId || null;
    el.classList.add('is-focused');

    if (el.dataset.focusZone !== 'dock' && !this.getActiveTrap() && this.currentId) {
      this.stageMemoryId = this.currentId;
      const rail = el.closest('.shelf-rail');
      if (rail && rail.dataset.railId) {
        this.railMemory.set(rail.dataset.railId, this.currentId);
      }
    }

    if (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA') {
      try {
        el.focus({ preventScroll: true });
      } catch (_) {}
    } else if (document.activeElement && (document.activeElement.tagName === 'INPUT' || document.activeElement.tagName === 'TEXTAREA')) {
      document.activeElement.blur();
    }

    if (scroll) {
      this._scrollIntoCinemaCorridor(el);
    }
    if (!silent) {
      this.audio.play('move');
    }
    if (this.onFocusChange) {
      this.onFocusChange(el, this.currentId);
    }
    return true;
  }

  /**
   * Preserves exact data-focus-id + scroll offsets across async DOM re-renders
   * (critical for non-stealing dynamic search results!).
   */
  preserveFocus(renderFn) {
    const prevId = this.currentId;
    const stage = document.getElementById('tv-stage');
    const prevScrollTop = stage ? stage.scrollTop : 0;
    const activeRailScrolls = new Map();
    document.querySelectorAll('.shelf-rail').forEach((r, idx) => {
      activeRailScrolls.set(r.dataset.railId || String(idx), r.scrollLeft);
    });

    renderFn();

    if (stage) stage.scrollTop = prevScrollTop;
    document.querySelectorAll('.shelf-rail').forEach((r, idx) => {
      const key = r.dataset.railId || String(idx);
      if (activeRailScrolls.has(key)) r.scrollLeft = activeRailScrolls.get(key);
    });

    if (prevId && this.focusById(prevId, { silent: true, scroll: false })) {
      return;
    }
    this.focusFirstInActiveScope({ silent: true, scroll: false });
  }

  _scrollIntoCinemaCorridor(el) {
    const reduced = document.documentElement.getAttribute('data-reduced-motion') === 'true';
    const behavior = reduced ? 'auto' : 'smooth';

    // 1. Horizontal rail smooth centering (tvOS cinema feel!)
    const rail = el.closest('.shelf-rail');
    if (rail) {
      const targetLeft = el.offsetLeft - (rail.clientWidth - el.offsetWidth) / 2;
      rail.scrollTo({
        left: Math.max(0, targetLeft),
        behavior,
      });
    }

    // 2. Vertical container (stage, list-stack, glass-drawer, glass-modal)
    const vScroll =
      el.closest('.list-stack') ||
      el.closest('.glass-drawer') ||
      el.closest('.glass-modal') ||
      el.closest('#tv-stage');

    if (vScroll && el.dataset.focusZone !== 'dock') {
      const cRect = vScroll.getBoundingClientRect();
      const eRect = el.getBoundingClientRect();
      const topSafe = vScroll.id === 'tv-stage' ? 112 : 24;
      const botSafe = vScroll.id === 'tv-stage' ? 76 : 28;
      if (eRect.top < cRect.top + topSafe) {
        vScroll.scrollTo({
          top: Math.max(0, vScroll.scrollTop - (cRect.top + topSafe - eRect.top)),
          behavior,
        });
      } else if (eRect.bottom > cRect.bottom - botSafe) {
        vScroll.scrollTo({
          top: vScroll.scrollTop + (eRect.bottom - (cRect.bottom - botSafe)),
          behavior,
        });
      }
    }
  }

  _bump(dir) {
    if (!this.currentEl) return;
    const cls = `tv-bump-${dir}`;
    this.currentEl.classList.remove('tv-bump-left', 'tv-bump-right', 'tv-bump-up', 'tv-bump-down');
    void this.currentEl.offsetWidth;
    this.currentEl.classList.add(cls);
    this.audio.play('bump');
    setTimeout(() => this.currentEl?.classList.remove(cls), 180);
  }

  move(dir, isRepeat = false) {
    const now = performance.now();
    if (isRepeat && now - this.lastRepeatTs < 78) return false;
    this.lastRepeatTs = now;

    if (!this.currentEl || !this._isVisible(this.currentEl)) {
      return this.focusFirstInActiveScope();
    }

    const trap = this.getActiveTrap();
    const cur = this.currentEl;
    const zone = cur.dataset.focusZone || 'stage';

    // Special silky transitions between Top Floating Dock and Stage
    if (!trap && zone === 'dock') {
      if (dir === 'down') {
        if (this.stageMemoryId && this.focusById(this.stageMemoryId)) return true;
        const stageItems = this._getAllFocusables().filter((x) => x.dataset.focusZone !== 'dock');
        if (stageItems.length) return this.focusElement(stageItems[0]);
        this._bump('down');
        return false;
      }
      if (dir === 'left' || dir === 'right') {
        const dockItems = this._getAllFocusables(document.getElementById('tv-dock'));
        const idx = dockItems.indexOf(cur);
        const nextIdx = dir === 'right' ? idx + 1 : idx - 1;
        if (nextIdx >= 0 && nextIdx < dockItems.length) {
          return this.focusElement(dockItems[nextIdx]);
        }
        this._bump(dir);
        return false;
      }
      this._bump(dir);
      return false;
    }

    // Horizontal rail lock: left/right strictly traverses sibling items inside the rail
    const curRail = cur.closest('.shelf-rail');
    if (curRail && (dir === 'left' || dir === 'right')) {
      const siblings = Array.from(curRail.querySelectorAll('[data-focusable="true"]')).filter((x) =>
        this._isVisible(x)
      );
      const idx = siblings.indexOf(cur);
      const nextIdx = dir === 'right' ? idx + 1 : idx - 1;
      if (nextIdx >= 0 && nextIdx < siblings.length) {
        return this.focusElement(siblings[nextIdx]);
      }
      this._bump(dir);
      return false;
    }

    // Spatial 2D geometric search inside active scope
    const pool = this._getAllFocusables().filter((el) => {
      if (el === cur) return false;
      if (!trap && el.dataset.focusZone === 'dock') return false;
      return true;
    });

    const candidate = this._pickSpatial(cur, pool, dir);
    if (candidate) {
      // Remembered card inside target horizontal rail when moving vertically
      if (dir === 'up' || dir === 'down') {
        const targetRail = candidate.closest('.shelf-rail');
        const curRailNow = cur.closest('.shelf-rail');
        if (targetRail && targetRail !== curRailNow && targetRail.dataset.railId) {
          const memId = this.railMemory.get(targetRail.dataset.railId);
          if (memId) {
            const memEl = targetRail.querySelector(`[data-focus-id="${CSS.escape(memId)}"]`);
            if (memEl && this._isVisible(memEl)) {
              return this.focusElement(memEl);
            }
          }
        }
      }
      return this.focusElement(candidate);
    }

    // Upward escape from top of stage into Top Floating Dock (focus active tab!)
    if (!trap && dir === 'up') {
      const activeDock =
        document.querySelector('#tv-dock .dock-tab.is-active') ||
        document.querySelector('#tv-dock .dock-icon-btn.is-active') ||
        document.querySelector('#tv-dock [data-focusable="true"]');
      if (activeDock) {
        const stage = document.getElementById('tv-stage');
        if (stage) stage.scrollTo({ top: 0, behavior: document.documentElement.getAttribute('data-reduced-motion') === 'true' ? 'auto' : 'smooth' });
        return this.focusElement(activeDock);
      }
    }

    this._bump(dir);
    return false;
  }

  _pickSpatial(cur, pool, dir) {
    const a = cur.getBoundingClientRect();
    const acx = a.left + a.width / 2;
    const acy = a.top + a.height / 2;

    let best = null;
    let bestScore = Infinity;

    for (const el of pool) {
      const b = el.getBoundingClientRect();
      const bcx = b.left + b.width / 2;
      const bcy = b.top + b.height / 2;
      const dx = bcx - acx;
      const dy = bcy - acy;

      if (dir === 'left' || dir === 'right') {
        if (dir === 'left' && dx >= -8) continue;
        if (dir === 'right' && dx <= 8) continue;
        // Require vertical overlap or close row alignment so left/right never jumps across unrelated rows
        const overlapY = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
        if (overlapY < -28) continue;
        const score = Math.abs(dx) + Math.abs(dy) * 3.4;
        if (score < bestScore) {
          bestScore = score;
          best = el;
        }
      } else {
        if (dir === 'up' && b.bottom > a.top + 18) continue;
        if (dir === 'down' && b.top < a.bottom - 18) continue;
        // Prefer aligned column items; strongly penalize huge horizontal jumps
        const score = Math.abs(dy) * 1.15 + Math.abs(dx) * 1.85;
        if (score < bestScore) {
          bestScore = score;
          best = el;
        }
      }
    }
    return best;
  }
}
