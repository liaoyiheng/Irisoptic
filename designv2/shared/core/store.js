/**
 * Irisoptic v2 — Shared Reactive Product State Store
 * Enforces every invariant from docs/product-behavior.md & designv2/DESIGN-PROMPT.md:
 *  - Starts in 追剧 (drama) on every launch
 *  - TMDB Key + independent API/Image URLs + defaultRegion ('CN') separate from temporary Discover origin filter
 *  - Bangumi independent acceleration source
 *  - Single active VOD Source Pack with multiple sites; missing pack carries keyword to config and resumes search
 *  - Multiple independent IPTV sources; manual refresh only; failing refresh preserves last snapshot;
 *    only confirmed playback updates lastSuccessTv
 *  - Separate Work Favorites (TMDB/Bangumi) and Source Favorites (per-site independent; survives history clear)
 *  - Local history shared by Continue Watching and Full History; unclassified VOD falls into Drama;
 *    single delete removes only that site's record; clear all preserves favorites
 *  - Auto-next-episode defaults to true, persisted locally; updates history only after next ep starts
 *  - Cloud drive credentials stored per-drive; clear creds vs clean IrisopticTemp temp copies separated
 *  - Cast session: VOD & TV only (no Live), role-aware per platform
 */

import { DEMO_SOURCE_PACK, findSourceEntryById } from '../data/sources.js';
import { DEMO_TV_SOURCES, findLiveRoomById } from '../data/live_tv.js';
import { PAN_PROVIDERS, CAST_DEVICES } from '../data/pan_cast.js';
import { findWorkById } from '../data/catalog.js';

const STORAGE_PREFIX = 'irisoptic_v2_3_state_';

function deepClone(obj) {
  return JSON.parse(JSON.stringify(obj));
}

function buildDefaultPanCreds(mode) {
  const map = {};
  for (const p of PAN_PROVIDERS) {
    map[p.id] = {
      status: 'none', // 'none' | 'valid' | 'expired'
      accountLabel: '',
      method: '',
      updatedAt: '',
      tempFilesCount: 0,
    };
  }
  if (mode === 'demo') {
    map.uc = {
      status: 'valid',
      accountLabel: '演示账号 · UC_8821',
      method: '扫码登录',
      updatedAt: '2026-12-05 18:20',
      tempFilesCount: 2,
    };
    map.p115 = {
      status: 'valid',
      accountLabel: '演示账号 · 115_VIP',
      method: '115 扫码',
      updatedAt: '2026-12-04 21:00',
      tempFilesCount: 3,
    };
    // Quark intentionally starts as 'none' or 'expired' so users can test in-flow auth & cancel!
    map.quark = {
      status: 'none',
      accountLabel: '',
      method: '',
      updatedAt: '',
      tempFilesCount: 1,
    };
  }
  return map;
}

export function createInitialState(mode = 'demo', platform = 'desktop') {
  const isDemo = mode === 'demo';
  return {
    presetMode: mode,
    platform,
    theme: 'dark',
    reducedMotion: false,
    tmdb: {
      apiKey: isDemo ? 'demo_tmdb_key_irisoptic_2026' : '',
      apiBase: 'https://api.themoviedb.org/3',
      imageBase: 'https://image.tmdb.org/t/p',
      defaultRegion: 'CN',
    },
    bangumi: {
      accelBase: isDemo ? 'https://mirror.bgm.demo.local/v0' : 'https://api.bgm.tv/v0',
    },
    sourcePack: isDemo ? deepClone(DEMO_SOURCE_PACK) : null,
    tvSources: isDemo ? deepClone(DEMO_TV_SOURCES) : [],
    lastSuccessTv: isDemo
      ? {
          sourceId: 'tvsrc-public',
          sourceName: '公网高清源 A（主订阅）',
          groupId: 'grp-cctv',
          channelId: 'pub-cctv1',
          channelName: 'CCTV-1 综合',
          lineId: 'pub-c1-a',
        }
      : null,
    workFavorites: isDemo
      ? [
          {
            workId: 'tmdb-beacon',
            source: 'tmdb',
            mediaType: 'tv',
            title: '潮汐之镜',
            poster: '../shared/assets/media/drama-beacon.jpg',
            addedAt: '2026-12-05 21:10',
          },
          {
            workId: 'bgm-starlight',
            source: 'bangumi',
            mediaType: 'anime',
            title: '星穹观测部的午后',
            poster: '../shared/assets/media/anime-starlight.jpg',
            addedAt: '2026-12-05 22:05',
          },
        ]
      : [],
    sourceFavorites: isDemo
      ? [
          {
            entryId: 'src-xinghai-beacon',
            siteId: 'site-xinghai',
            siteName: '星海影视站',
            workId: 'tmdb-beacon',
            title: '潮汐之镜（全 16 集更新中）',
            cover: '../shared/assets/media/drama-beacon.jpg',
            broken: false,
            addedAt: '2026-12-05 21:12',
          },
          {
            entryId: 'src-yuncang-beacon',
            siteId: 'site-yuncang',
            siteName: '云仓网盘站',
            workId: 'tmdb-beacon',
            title: '潮汐之镜 [夸克/阿里高码原盘]',
            cover: '../shared/assets/media/drama-harbor.jpg',
            broken: false,
            addedAt: '2026-12-05 21:14',
          },
          {
            entryId: 'src-broken-demo',
            siteId: 'site-jiguang',
            siteName: '极光直连站',
            workId: null,
            title: '旧版已失效站内片源（保留收藏可重搜）',
            cover: null,
            broken: true,
            addedAt: '2026-12-01 19:00',
          },
        ]
      : [],
    history: isDemo
      ? [
          {
            key: 'site-xinghai::src-xinghai-beacon',
            siteId: 'site-xinghai',
            siteName: '星海影视站',
            entryId: 'src-xinghai-beacon',
            workId: 'tmdb-beacon',
            section: 'drama',
            title: '潮汐之镜',
            ep: 4,
            epLabel: '第04集',
            lineId: 'line-xh-4k',
            lineName: '主线 · 光学 CDN 4K',
            positionSec: 1245,
            durationSec: 2880,
            cover: '../shared/assets/media/drama-harbor.jpg',
            frameSnap: true,
            updatedAt: Date.now() - 1000 * 60 * 18,
          },
          {
            key: 'site-jiguang::src-jiguang-starlight',
            siteId: 'site-jiguang',
            siteName: '极光直连站',
            entryId: 'src-jiguang-starlight',
            workId: 'bgm-starlight',
            section: 'anime',
            title: '星穹观测部的午后',
            ep: 8,
            epLabel: '第08话',
            lineId: 'line-jg-star',
            lineName: '极光高速线',
            positionSec: 890,
            durationSec: 1440,
            cover: '../shared/assets/media/anime-starlight.jpg',
            frameSnap: false,
            updatedAt: Date.now() - 1000 * 60 * 65,
          },
          {
            key: 'site-xinghai::src-xinghai-shortdrama',
            siteId: 'site-xinghai',
            siteName: '星海影视站',
            entryId: 'src-xinghai-shortdrama',
            workId: null,
            section: 'drama', // Unclassified VOD always groups under Drama
            title: '城南旧事·七日回响（竖屏短剧）',
            ep: 12,
            epLabel: '第12集',
            lineId: 'line-xh-short',
            lineName: '短剧直连线',
            positionSec: 94,
            durationSec: 180,
            cover: null, // Demonstrates designed placeholder cover
            frameSnap: false,
            updatedAt: Date.now() - 1000 * 60 * 180,
          },
        ]
      : [],
    autoNextEpisode: true,
    statsAlwaysOn: false,
    panCreds: buildDefaultPanCreds(mode),
    cast: {
      receiverEnabled: platform === 'tv' ? true : false,
      activeSession: null,
      incomingTakeover: null, // Used by TV & Desktop receiver demos
    },
    toasts: [],
  };
}

export class IrisStore {
  constructor(platform = 'desktop') {
    this.platform = platform;
    this.storageKey = `${STORAGE_PREFIX}${platform}`;
    this.listeners = new Set();
    this.tvRefreshSeq = 0;
    this.state = this._load();
    this._applyDomFlags();
  }

  _load() {
    try {
      const raw = localStorage.getItem(this.storageKey);
      if (raw) {
        const parsed = JSON.parse(raw);
        if (parsed && parsed.tmdb && parsed.panCreds) {
          parsed.toasts = [];
          return parsed;
        }
      }
    } catch (_) {
      // Fallback to demo preset
    }
    const fresh = createInitialState('demo', this.platform);
    try {
      const pt = localStorage.getItem('irisoptic_v2_portal_theme');
      if (pt === 'light' || pt === 'dark') fresh.theme = pt;
    } catch (_) {}
    return fresh;
  }

  _save() {
    try {
      const toStore = { ...this.state, toasts: [] };
      localStorage.setItem(this.storageKey, JSON.stringify(toStore));
    } catch (_) {
      // Ignore storage quota errors in private mode
    }
  }

  _applyDomFlags() {
    if (typeof document !== 'undefined') {
      document.documentElement.setAttribute('data-theme', this.state.theme);
      document.documentElement.setAttribute(
        'data-reduced-motion',
        this.state.reducedMotion ? 'true' : 'false'
      );
    }
  }

  subscribe(fn) {
    this.listeners.add(fn);
    return () => this.listeners.delete(fn);
  }

  emit() {
    this._applyDomFlags();
    this._save();
    for (const fn of this.listeners) fn(this.state);
  }

  toast(message, tone = 'info', undoAction = null) {
    const id = `t-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`;
    this.state.toasts = [...this.state.toasts.slice(-2), { id, message, tone, undoAction }];
    this.emit();
    setTimeout(() => {
      this.dismissToast(id);
    }, undoAction ? 4600 : 2800);
    return id;
  }

  dismissToast(id) {
    const next = this.state.toasts.filter((t) => t.id !== id);
    if (next.length !== this.state.toasts.length) {
      this.state.toasts = next;
      this.emit();
    }
  }

  resetPreset(mode = 'demo') {
    const prevTheme = this.state.theme;
    const prevReduced = this.state.reducedMotion;
    this.state = createInitialState(mode, this.platform);
    this.state.theme = prevTheme;
    this.state.reducedMotion = prevReduced;
    this.toast(
      mode === 'fresh'
        ? '已重置为空状态（无 TMDB Key、无源包、无电视源、无记录）'
        : '已恢复完整演示数据状态',
      'info'
    );
  }

  setTheme(theme) {
    this.state.theme = theme === 'light' ? 'light' : 'dark';
    this.emit();
  }

  toggleTheme() {
    this.setTheme(this.state.theme === 'dark' ? 'light' : 'dark');
  }

  setReducedMotion(val) {
    this.state.reducedMotion = Boolean(val);
    this.emit();
  }

  // ---- Config: TMDB / Bangumi / Source Pack ----
  updateTmdbConfig({ apiKey, apiBase, imageBase, defaultRegion }) {
    if (apiKey !== undefined) this.state.tmdb.apiKey = apiKey.trim();
    if (apiBase !== undefined) this.state.tmdb.apiBase = apiBase.trim() || 'https://api.themoviedb.org/3';
    if (imageBase !== undefined) this.state.tmdb.imageBase = imageBase.trim() || 'https://image.tmdb.org/t/p';
    if (defaultRegion !== undefined) this.state.tmdb.defaultRegion = defaultRegion;
    this.emit();
  }

  updateBangumiConfig({ accelBase }) {
    this.state.bangumi.accelBase = (accelBase || '').trim() || 'https://api.bgm.tv/v0';
    this.emit();
  }

  installSourcePack(url) {
    const trimmed = (url || '').trim();
    if (!trimmed || !/^https?:\/\//i.test(trimmed)) {
      return { ok: false, error: '请输入有效的 HTTP(S) 源包订阅地址。' };
    }
    if (trimmed.includes('bad') || trimmed.includes('error') || trimmed.includes('404')) {
      return { ok: false, error: '源包清单不可达或格式校验失败（HTTP 404），请检查地址后重试。' };
    }
    this.state.sourcePack = {
      ...deepClone(DEMO_SOURCE_PACK),
      url: trimmed,
      updatedAt: '刚刚激活',
    };
    this.emit();
    return { ok: true, pack: this.state.sourcePack };
  }

  clearSourcePack() {
    this.state.sourcePack = null;
    this.emit();
  }

  // ---- Work Favorites & Source Favorites ----
  isWorkFavorite(workId) {
    return this.state.workFavorites.some((f) => f.workId === workId);
  }

  toggleWorkFavorite(workId) {
    const work = findWorkById(workId);
    if (!work) return false;
    const exists = this.state.workFavorites.find((f) => f.workId === workId);
    if (exists) {
      this.state.workFavorites = this.state.workFavorites.filter((f) => f.workId !== workId);
      this.toast(`已取消收藏《${work.title}》`, 'info', {
        label: '撤销',
        run: () => {
          this.state.workFavorites = [exists, ...this.state.workFavorites];
          this.emit();
        },
      });
      return false;
    }
    const item = {
      workId: work.id,
      source: work.source,
      mediaType: work.mediaType,
      title: work.title,
      poster: work.poster,
      addedAt: '刚刚',
    };
    this.state.workFavorites = [item, ...this.state.workFavorites];
    this.toast(`已收藏作品《${work.title}》`, 'success', {
      label: '撤销',
      run: () => {
        this.state.workFavorites = this.state.workFavorites.filter((f) => f.workId !== workId);
        this.emit();
      },
    });
    return true;
  }

  isSourceFavorite(entryId) {
    return this.state.sourceFavorites.some((f) => f.entryId === entryId);
  }

  toggleSourceFavorite(entryOrId) {
    const id = typeof entryOrId === 'string' ? entryOrId : entryOrId?.entryId;
    const exists = id ? this.state.sourceFavorites.find((f) => f.entryId === id) : null;
    if (exists) {
      this.state.sourceFavorites = this.state.sourceFavorites.filter((f) => f.entryId !== id);
      this.toast(`已移除片源收藏（${exists.siteName}）`, 'info', {
        label: '撤销',
        run: () => {
          this.state.sourceFavorites = [exists, ...this.state.sourceFavorites];
          this.emit();
        },
      });
      return false;
    }
    const entry = typeof entryOrId === 'string' ? findSourceEntryById(entryOrId) : entryOrId;
    if (!entry) return false;
    const item = {
      entryId: entry.entryId,
      siteId: entry.siteId,
      siteName: entry.siteName,
      workId: entry.workId || null,
      title: entry.title,
      cover: entry.cover || null,
      broken: false,
      addedAt: '刚刚',
    };
    this.state.sourceFavorites = [item, ...this.state.sourceFavorites];
    this.toast(`已收藏片源：${entry.siteName} · ${entry.cleanTitle || entry.title}`, 'success', {
      label: '撤销',
      run: () => {
        this.state.sourceFavorites = this.state.sourceFavorites.filter((f) => f.entryId !== entry.entryId);
        this.emit();
      },
    });
    return true;
  }

  // ---- Local VOD History & Continue Watching ----
  recordVodProgress({ siteId, siteName, entryId, workId, sectionHint, title, ep, epLabel, lineId, lineName, positionSec, durationSec, cover }) {
    const key = `${siteId}::${entryId}`;
    const section = sectionHint === 'anime' ? 'anime' : 'drama'; // Unclassified -> drama
    const existing = this.state.history.find((h) => h.key === key);
    const updated = {
      key,
      siteId,
      siteName,
      entryId,
      workId: workId || null,
      section,
      title,
      ep,
      epLabel,
      lineId,
      lineName,
      positionSec: Math.max(0, Math.floor(positionSec)),
      durationSec: Math.max(1, Math.floor(durationSec)),
      cover: cover || (existing ? existing.cover : null),
      frameSnap: Boolean(cover),
      updatedAt: Date.now(),
    };
    this.state.history = [updated, ...this.state.history.filter((h) => h.key !== key)];
    this.emit();
  }

  deleteHistoryItem(key) {
    const removed = this.state.history.find((h) => h.key === key);
    if (!removed) return;
    this.state.history = this.state.history.filter((h) => h.key !== key);
    this.toast(`已删除「${removed.siteName} · ${removed.title}」的播放记录（收藏已保留）`, 'info', {
      label: '撤销',
      run: () => {
        this.state.history = [removed, ...this.state.history];
        this.emit();
      },
    });
  }

  clearAllHistory() {
    this.state.history = [];
    this.toast('已清空本机全部点播历史，作品收藏与片源收藏已保留', 'success');
  }

  getContinueWatching(section) {
    return this.state.history
      .filter((h) => h.section === section)
      .sort((a, b) => b.updatedAt - a.updatedAt)
      .slice(0, 6);
  }

  setAutoNextEpisode(val) {
    this.state.autoNextEpisode = Boolean(val);
    this.emit();
  }

  setStatsAlwaysOn(val) {
    this.state.statsAlwaysOn = Boolean(val);
    this.emit();
  }

  // ---- IPTV Multi-Source Management (Manual Refresh + Snapshot Protection + Last Success Only) ----
  addTvSource({ name, url, epgUrl }) {
    const trimmed = (url || '').trim();
    if (!trimmed || !/^https?:\/\//i.test(trimmed)) {
      return { ok: false, error: '请输入有效的 M3U 或 TVBox 订阅地址（HTTP/HTTPS）。' };
    }
    if (trimmed.includes('bad') || trimmed.includes('fail')) {
      return { ok: false, error: '订阅地址无法连接或解析失败，请核对地址后重试。' };
    }
    // If empty, add the rich demo public source A; if 1 exists, add source B; else custom clone
    const id = `tvsrc-custom-${Date.now()}`;
    const existingIds = new Set(this.state.tvSources.map((s) => s.id));
    let nextSrc;
    if (!existingIds.has('tvsrc-public')) {
      nextSrc = deepClone(DEMO_TV_SOURCES[0]);
      nextSrc.name = (name || '').trim() || nextSrc.name;
      nextSrc.url = trimmed;
      if (epgUrl !== undefined) nextSrc.epgUrl = epgUrl.trim();
    } else if (!existingIds.has('tvsrc-local-b')) {
      nextSrc = deepClone(DEMO_TV_SOURCES[1]);
      nextSrc.name = (name || '').trim() || nextSrc.name;
      nextSrc.url = trimmed;
    } else {
      nextSrc = deepClone(DEMO_TV_SOURCES[1]);
      nextSrc.id = id;
      nextSrc.name = (name || '').trim() || `自定义电视源 ${this.state.tvSources.length + 1}`;
      nextSrc.url = trimmed;
      nextSrc.epgUrl = (epgUrl || '').trim();
    }
    nextSrc.lastRefreshed = '刚刚导入';
    nextSrc.refreshError = null;
    this.state.tvSources = [...this.state.tvSources, nextSrc];
    this.emit();
    return { ok: true, source: nextSrc };
  }

  /**
   * Manual refresh of a single IPTV source with request_id protection & bad-source snapshot preservation.
   */
  refreshTvSource(sourceId, { simulateFail = false, delayMs = 650 } = {}, onDone) {
    const reqId = ++this.tvRefreshSeq;
    const src = this.state.tvSources.find((s) => s.id === sourceId);
    if (!src) return reqId;
    src.refreshing = true;
    this.emit();
    setTimeout(() => {
      // Drop stale/late response if another refresh superseded it
      if (reqId !== this.tvRefreshSeq) return;
      const target = this.state.tvSources.find((s) => s.id === sourceId);
      if (!target) return;
      target.refreshing = false;
      if (simulateFail) {
        // Bad source NEVER overwrites existing snapshot!
        target.refreshError = '手动刷新失败（上游超时 504），已保留上次成功频道快照。';
        this.toast(`${target.name}：刷新失败，保留原目录与当前播放`, 'warning');
      } else {
        target.refreshError = null;
        target.lastRefreshed = new Date().toTimeString().slice(0, 5) + ' 已刷新';
        this.toast(`${target.name} 目录已手动刷新`, 'success');
      }
      this.emit();
      if (onDone) onDone({ ok: !simulateFail, source: target });
    }, delayMs);
    return reqId;
  }

  recordLastSuccessTv({ sourceId, sourceName, groupId, channelId, channelName, lineId }) {
    this.state.lastSuccessTv = { sourceId, sourceName, groupId, channelId, channelName, lineId };
    this.emit();
  }

  // ---- Cloud Drive Credentials vs Temp Playback Cache Cleanup ----
  setPanCreds(panId, { status, accountLabel, method }) {
    const cur = this.state.panCreds[panId] || { tempFilesCount: 0 };
    this.state.panCreds[panId] = {
      ...cur,
      status,
      accountLabel: accountLabel || cur.accountLabel,
      method: method || cur.method,
      updatedAt: status === 'valid' ? '刚刚校验通过' : cur.updatedAt,
    };
    this.emit();
  }

  clearPanCreds(panId) {
    const prov = PAN_PROVIDERS.find((p) => p.id === panId);
    const cur = this.state.panCreds[panId] || { tempFilesCount: 0 };
    this.state.panCreds[panId] = {
      ...cur,
      status: 'none',
      accountLabel: '',
      method: '',
      updatedAt: '',
    };
    this.toast(`已清除「${prov?.name || panId}」本机凭据（远端授权请于官方端管理）`, 'info');
  }

  cleanupPanTemp(panId) {
    const prov = PAN_PROVIDERS.find((p) => p.id === panId);
    const cur = this.state.panCreds[panId];
    if (!cur) return;
    const count = cur.tempFilesCount || 0;
    cur.tempFilesCount = 0;
    this.toast(
      count > 0
        ? `已定向清理 ${prov?.name} IrisopticTemp 下 ${count} 个已用完播放副本（保留本机凭据与用户自有文件）`
        : `${prov?.name} 暂无可清理的播放临时副本`,
      'success'
    );
  }

  // ---- Casting State ----
  setReceiverEnabled(enabled) {
    this.state.cast.receiverEnabled = Boolean(enabled);
    this.emit();
  }

  startCastSession({ mode, deviceId, payload }) {
    const dev = CAST_DEVICES.find((d) => d.id === deviceId);
    if (!dev) return { ok: false };
    this.state.cast.activeSession = {
      mode, // 'vod' | 'tv'
      deviceId: dev.id,
      deviceName: dev.name,
      kind: dev.kind,
      kindLabel: dev.kindLabel,
      reportsProgress: dev.reportsProgress,
      supportsTvSwitch: dev.supportsTvSwitch,
      status: 'connecting',
      isPlaying: true,
      ...payload,
      lastConfirmedPosSec: payload.positionSec || 0,
    };
    this.emit();
    setTimeout(() => {
      const s = this.state.cast.activeSession;
      if (!s || s.deviceId !== dev.id) return;
      if (dev.status === 'unreachable') {
        s.status = 'failed';
        s.error = `无法连接到 ${dev.name}（${dev.ip} 超时），请检查局域网或改选其他设备。`;
      } else {
        s.status = dev.reportsProgress ? 'playing' : 'no-progress';
      }
      this.emit();
    }, 650);
    return { ok: true };
  }

  updateCastSession(patch) {
    if (!this.state.cast.activeSession) return;
    Object.assign(this.state.cast.activeSession, patch);
    if (this.state.cast.activeSession.reportsProgress && patch.positionSec !== undefined) {
      this.state.cast.activeSession.lastConfirmedPosSec = patch.positionSec;
    }
    this.emit();
  }

  stopCastSession({ returnToLocal = false } = {}) {
    const s = this.state.cast.activeSession;
    if (!s) return null;
    const saved = { ...s };
    if (s.mode === 'vod' && s.siteId && s.entryId) {
      this.recordVodProgress({
        siteId: s.siteId,
        siteName: s.siteName,
        entryId: s.entryId,
        workId: s.workId,
        sectionHint: s.sectionHint,
        title: s.title,
        ep: s.ep,
        epLabel: s.epLabel,
        lineId: s.lineId,
        lineName: s.lineName,
        positionSec: s.reportsProgress ? s.positionSec : s.lastConfirmedPosSec,
        durationSec: s.durationSec,
        cover: s.cover,
      });
    }
    this.state.cast.activeSession = null;
    this.toast(
      returnToLocal
        ? `已停止 ${saved.deviceName} 远端播放并转回本机续播`
        : `已结束 ${saved.deviceName} 投屏并保存最后确认进度`,
      'info'
    );
    return saved;
  }

  simulateIncomingCast(payload) {
    this.state.cast.incomingTakeover = payload;
    this.emit();
  }

  stopIncomingCast() {
    this.state.cast.incomingTakeover = null;
    this.emit();
  }
}

export { findLiveRoomById };
