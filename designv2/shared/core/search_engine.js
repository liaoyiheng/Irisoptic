/**
 * Irisoptic v2 — Concurrent Multi-Site VOD Search & Staggered Arrival Engine
 * Implements docs/product-behavior.md sorting & cancellation rules:
 *  - TMDB searches Drama/Movie/Doc/Variety; Bangumi searches Anime; VOD searches active Source Pack sites
 *  - Sites with relevant hits rank ahead; within same relevance class, sites order by actual arrival order
 *  - Aggregated entries sort by: (1) Title match level (exact > contains > loose), (2) Site arrival order, (3) Original site order
 *  - Simulates staggered return, timeout site, empty site, and slow exact-match site arriving late
 *  - Monotonic searchId cancels pending timers cleanly when user edits query or navigates back
 */

import { DRAMA_ITEMS, ANIME_ITEMS } from '../data/catalog.js';
import { VOD_SOURCE_ENTRIES, computeTitleMatchScore } from '../data/sources.js';

export function searchTmdb(query) {
  const q = (query || '').trim().toLowerCase();
  if (!q) return [];
  return DRAMA_ITEMS.filter(
    (d) =>
      d.title.toLowerCase().includes(q) ||
      (d.originalTitle || '').toLowerCase().includes(q) ||
      d.pinyin.includes(q) ||
      d.initials.includes(q)
  );
}

export function searchBangumi(query) {
  const q = (query || '').trim().toLowerCase();
  if (!q) return [];
  return ANIME_ITEMS.filter(
    (a) =>
      a.title.toLowerCase().includes(q) ||
      (a.originalTitle || '').toLowerCase().includes(q) ||
      a.pinyin.includes(q) ||
      a.initials.includes(q)
  );
}

export class MultiSiteSearchController {
  constructor() {
    this.searchSeq = 0;
    this.timers = [];
  }

  cancel() {
    this.searchSeq++;
    for (const t of this.timers) clearTimeout(t);
    this.timers = [];
  }

  /**
   * Starts a staggered concurrent multi-site search over the active Source Pack.
   * Calls `onUpdate(snapshot)` every time a site arrives or times out.
   */
  run(query, sourcePack, onUpdate) {
    this.cancel();
    const seq = ++this.searchSeq;
    const q = (query || '').trim();
    if (!sourcePack || !q) {
      onUpdate({
        query: q,
        done: true,
        siteStates: [],
        orderedSites: [],
        aggregated: [],
      });
      return seq;
    }

    const arrivalOrder = new Map();
    let arrivalCounter = 0;
    const siteStates = sourcePack.sites.map((s) => ({
      siteId: s.id,
      siteName: s.name,
      status: 'loading', // 'loading' | 'ok' | 'empty' | 'timeout'
      arrivalIndex: 999,
      entries: [],
      latencyMs: s.latencyMs,
    }));

    const emitSnapshot = () => {
      if (seq !== this.searchSeq) return;
      const done = siteStates.every((s) => s.status !== 'loading');

      // Sites with relevant hits come first, ordered by actual arrival order;
      // then empty/timeout/loading sites.
      const orderedSites = [...siteStates].sort((a, b) => {
        const rank = (s) => (s.entries.length > 0 ? 0 : s.status === 'loading' ? 1 : s.status === 'empty' ? 2 : 3);
        const ra = rank(a);
        const rb = rank(b);
        if (ra !== rb) return ra - rb;
        return a.arrivalIndex - b.arrivalIndex;
      });

      // Aggregated items: title match score DESC -> site arrival order ASC -> site original index ASC
      const aggregated = [];
      for (const st of siteStates) {
        if (st.entries.length === 0) continue;
        st.entries.forEach((entry, idxInSite) => {
          aggregated.push({
            entry,
            matchScore: computeTitleMatchScore(entry, q),
            arrivalIndex: st.arrivalIndex,
            idxInSite,
          });
        });
      }
      aggregated.sort((a, b) => {
        if (b.matchScore !== a.matchScore) return b.matchScore - a.matchScore;
        if (a.arrivalIndex !== b.arrivalIndex) return a.arrivalIndex - b.arrivalIndex;
        return a.idxInSite - b.idxInSite;
      });

      onUpdate({
        query: q,
        done,
        siteStates: [...siteStates],
        orderedSites,
        aggregated,
      });
    };

    emitSnapshot();

    for (const site of sourcePack.sites) {
      const t = setTimeout(() => {
        if (seq !== this.searchSeq) return;
        const st = siteStates.find((x) => x.siteId === site.id);
        if (!st) return;
        arrivalCounter++;
        st.arrivalIndex = arrivalCounter;
        arrivalOrder.set(site.id, arrivalCounter);

        if (site.reliability === 'timeout') {
          st.status = 'timeout';
          st.entries = [];
        } else {
          const hits = VOD_SOURCE_ENTRIES.filter(
            (e) => e.siteId === site.id && computeTitleMatchScore(e, q) > 0
          );
          st.entries = hits;
          st.status = hits.length > 0 ? 'ok' : 'empty';
        }
        emitSnapshot();
      }, site.latencyMs);
      this.timers.push(t);
    }

    return seq;
  }
}
