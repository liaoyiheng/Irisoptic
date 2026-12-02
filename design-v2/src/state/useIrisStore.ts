import { useCallback, useEffect, useRef, useState } from 'react';
import { MOCK_CATALOG } from '../data/mockCatalog';
import * as sys from '../data/mockSystem';
import type {
  AccentId, ContextMenuState, EngineeringState, GlassMode, HistoryEntry,
  LiveChannel, MotionSpeed, NavTab, PanAccount, PanProviderId, PendingPanResume,
  PlatformId, PlayerPreferences, PlayerSession, QrLoginSession, RecommendSource,
  RepoImportPreview, RepoItem, SearchSiteTask, SiteItem, ThemeMode, TitleItem,
} from '../types/iris';
import {
  buildLiveSession, buildLocalSession, buildRepoPreview, buildVodSession,
  isLineUsable, makeQrToken, matchSiteTitles, parseBackupPayload,
} from './storeHelpers';
import { useSystemOps } from './useSystemOps';

const PIP_STYLES: PlayerSession['pipStyle'][] = ['compact', 'cover', 'danmaku', 'queue'];

export function useIrisStore() {
  const [platform, setPlatform] = useState<PlatformId>('desktop');
  const [theme, setTheme] = useState<ThemeMode>('dark');
  const [glassMode, setGlassMode] = useState<GlassMode>('clear');
  const [accent, setAccent] = useState<AccentId>('crimson');
  const [motionSpeed, setMotionSpeed] = useState<MotionSpeed>('normal');
  const [engineeringState, setEngineeringState] = useState<EngineeringState>('normal');
  const [activeTab, setActiveTab] = useState<NavTab>('home');
  const [recommendSource, setRecommendSource] = useState<RecommendSource>('douban');
  const [incognitoMode, setIncognitoMode] = useState<boolean>(false);

  const [catalog, setCatalog] = useState<TitleItem[]>(MOCK_CATALOG);
  const [repos, setRepos] = useState<RepoItem[]>(sys.MOCK_REPOS);
  const [activeRepoId, setActiveRepoId] = useState<string>(sys.MOCK_REPOS[0].id);
  const [repoPreview, setRepoPreview] = useState<RepoImportPreview | null>(null);
  const [sites, setSites] = useState<SiteItem[]>(sys.MOCK_SITES);
  const [detailTitleId, setDetailTitleId] = useState<string | null>(null);
  const [detailLineId, setDetailLineId] = useState<string | null>(null);

  const [searchQuery, setSearchQuery] = useState<string>('');
  const [searchHistory, setSearchHistory] = useState<string[]>(['外滩旧事', '近地轨道', '北境极昼', '4K 纪录片']);
  const [searchTasks, setSearchTasks] = useState<SearchSiteTask[]>([]);

  const [playerSession, setPlayerSession] = useState<PlayerSession | null>(null);
  const [playerPrefs, setPlayerPrefs] = useState<PlayerPreferences>(sys.DEFAULT_PLAYER_PREFS);
  const [liveChannels, setLiveChannels] = useState<LiveChannel[]>(sys.MOCK_LIVE_CHANNELS);
  const [activeLiveId, setActiveLiveId] = useState<string>(sys.MOCK_LIVE_CHANNELS[0].id);
  const [panAccounts, setPanAccounts] = useState<PanAccount[]>(sys.MOCK_PAN_ACCOUNTS);
  const [qrSession, setQrSession] = useState<QrLoginSession | null>(null);
  const [favorites, setFavorites] = useState<string[]>(sys.INITIAL_FAVORITES);
  const [history, setHistory] = useState<HistoryEntry[]>(sys.INITIAL_HISTORY);

  const [repoModalOpen, setRepoModalOpen] = useState<boolean>(false);
  const [commandPaletteOpen, setCommandPaletteOpen] = useState<boolean>(false);
  const [backupModalOpen, setBackupModalOpen] = useState<boolean>(false);
  const [updateModalOpen, setUpdateModalOpen] = useState<boolean>(false);
  const [inspectorOpen, setInspectorOpen] = useState<boolean>(false);
  const [contextMenu, setContextMenu] = useState<ContextMenuState>(null);
  const [toastMessage, setToastMessage] = useState<string | null>(null);

  const timersRef = useRef<number[]>([]);
  const toastTimerRef = useRef<number | null>(null);
  const searchTimersRef = useRef<number[]>([]);

  const scheduleTimer = useCallback((fn: () => void, ms: number) => {
    const id = window.setTimeout(() => {
      timersRef.current = timersRef.current.filter((t) => t !== id);
      fn();
    }, ms);
    timersRef.current.push(id);
    return id;
  }, []);

  useEffect(() => () => {
    timersRef.current.forEach((id) => window.clearTimeout(id));
    searchTimersRef.current.forEach((id) => window.clearTimeout(id));
    if (toastTimerRef.current !== null) window.clearTimeout(toastTimerRef.current);
  }, []);

  const notify = useCallback((message: string) => {
    setToastMessage(message);
    if (toastTimerRef.current !== null) window.clearTimeout(toastTimerRef.current);
    toastTimerRef.current = window.setTimeout(() => {
      setToastMessage(null);
      toastTimerRef.current = null;
    }, 2800);
  }, []);

  const applyRestoredState = useCallback((data: NonNullable<ReturnType<typeof parseBackupPayload>['data']>) => {
    if (data.preferences?.theme) setTheme(data.preferences.theme);
    if (data.preferences?.glassMode) setGlassMode(data.preferences.glassMode);
    if (data.preferences?.accent) setAccent(data.preferences.accent);
    if (data.preferences?.recommendSource) setRecommendSource(data.preferences.recommendSource);
    if (data.preferences?.playerPrefs) setPlayerPrefs(data.preferences.playerPrefs);
    if (Array.isArray(data.repos) && data.repos.length > 0) setRepos(data.repos);
    if (Array.isArray(data.favorites)) setFavorites(data.favorites);
    if (Array.isArray(data.history)) setHistory(data.history);
  }, []);

  const sysOps = useSystemOps({
    notify, scheduleTimer, theme, glassMode, accent, recommendSource,
    playerPrefs, repos, favorites, history, liveChannels, panAccounts,
    applyRestoredState, openUpdateModal: () => setUpdateModalOpen(true),
  });

  useEffect(() => {
    if (!playerSession || !playerSession.playing || playerSession.errorState || playerSession.requiresPan || playerSession.kind === 'live') return;
    const id = window.setInterval(() => {
      setPlayerSession((prev) => {
        if (!prev || !prev.playing || prev.errorState || prev.requiresPan) return prev;
        const nextSec = Math.min(prev.durationSec, prev.currentSec + Math.max(1, Math.round(playerPrefs.speed)));
        const nextBuf = Math.min(100, Math.max(prev.bufferedPct, Math.round((nextSec / Math.max(1, prev.durationSec)) * 100) + 12));
        return { ...prev, currentSec: nextSec, bufferedPct: nextBuf };
      });
    }, 1000);
    return () => window.clearInterval(id);
  }, [playerSession?.playing, playerSession?.errorState, playerSession?.requiresPan, playerSession?.kind, playerPrefs.speed]);

  const toggleIncognitoMode = useCallback(() => {
    setIncognitoMode((prev) => {
      const next = !prev;
      notify(next ? '已开启无痕模式，本次播放不写入记录' : '已关闭无痕模式，恢复同步观看历史');
      return next;
    });
  }, [notify]);

  const selectRepo = useCallback((repoId: string) => {
    const target = repos.find((r) => r.id === repoId);
    if (!target) return;
    setActiveRepoId(repoId);
    notify(`已切换仓库「${target.name}」· ${target.line}`);
  }, [repos, notify]);

  const importRepoPreview = useCallback((url: string): RepoImportPreview => {
    const preview = buildRepoPreview(url);
    setRepoPreview(preview);
    return preview;
  }, []);

  const applyImportedRepo = useCallback((input?: RepoImportPreview) => {
    const draft = input ?? repoPreview;
    if (!draft || !draft.valid) {
      notify(draft?.error || '请先预览有效的仓库配置');
      return;
    }
    const newRepo: RepoItem = {
      id: `repo-custom-${Date.now()}`, name: draft.name, url: draft.url, line: draft.line,
      siteCount: draft.siteCount, liveCount: draft.liveCount, latencyMs: draft.latencyMs, updatedAt: '刚刚导入',
    };
    setRepos((prev) => [newRepo, ...prev]);
    setActiveRepoId(newRepo.id);
    setRepoPreview(null);
    setRepoModalOpen(false);
    notify(`已导入并启用「${newRepo.name}」`);
  }, [repoPreview, notify]);

  const toggleSiteEnabled = useCallback((siteId: string) => {
    setSites((prev) => prev.map((s) => (s.id === siteId ? { ...s, enabled: !s.enabled } : s)));
  }, []);

  const toggleSiteSearchable = useCallback((siteId: string) => {
    setSites((prev) => prev.map((s) => (s.id === siteId ? { ...s, searchable: !s.searchable } : s)));
  }, []);

  const selectActiveSite = useCallback((siteId: string) => {
    const target = sites.find((s) => s.id === siteId);
    if (!target) return;
    setSites((prev) => prev.map((s) => ({ ...s, active: s.id === siteId })));
    notify(`首页默认站点已切换为「${target.name}」`);
  }, [sites, notify]);

  const runSiteBenchmark = useCallback(() => {
    notify('正在并发测速全部启用站点');
    scheduleTimer(() => {
      setSites((prev) => prev.map((s, idx) => {
        if (!s.enabled) return s;
        const ms = s.status === 'error' ? 0 : 32 + idx * 19;
        return { ...s, latencyMs: ms, status: ms === 0 ? 'error' : ms > 160 ? 'slow' : 'ok' };
      }));
      notify('站点延迟探测完成');
    }, 550);
  }, [notify, scheduleTimer]);

  const openDetail = useCallback((titleId: string, lineId?: string) => {
    const item = catalog.find((t) => t.id === titleId);
    setDetailTitleId(titleId);
    setDetailLineId(lineId ?? item?.lines[0]?.id ?? null);
  }, [catalog]);

  const closeDetail = useCallback(() => {
    setDetailTitleId(null);
    setDetailLineId(null);
  }, []);

  const probeTitleLines = useCallback((titleId: string) => {
    notify('正在探测各播放线路连通性与延迟');
    scheduleTimer(() => {
      setCatalog((prev) => prev.map((item) => item.id !== titleId ? item : {
        ...item,
        lines: item.lines.map((line, i) => ({
          ...line,
          latencyMs: line.health === 'failed' ? 0 : Math.max(28, 36 + i * 22),
          health: line.health === 'failed' ? 'failed' : i > 1 ? 'slow' : 'ok',
        })),
      }));
      notify('线路测速结果已更新');
    }, 480);
  }, [notify, scheduleTimer]);

  const switchDetailSite = useCallback((titleId: string, siteId: string) => {
    const targetSite = sites.find((s) => s.id === siteId);
    setCatalog((prev) => prev.map((item) => {
      if (item.id !== titleId) return item;
      const match = item.crossSiteMatches.find((m) => m.siteId === siteId);
      return { ...item, siteId, siteName: targetSite?.name ?? match?.siteName ?? item.siteName };
    }));
    notify(`已切换数据源至「${targetSite?.name ?? siteId}」`);
  }, [sites, notify]);

  const runMultiSiteSearch = useCallback((query: string) => {
    const trimmed = query.trim();
    setSearchQuery(trimmed);
    searchTimersRef.current.forEach((id) => window.clearTimeout(id));
    searchTimersRef.current = [];
    if (!trimmed) {
      setSearchTasks([]);
      return;
    }
    setSearchHistory((prev) => [trimmed, ...prev.filter((q) => q !== trimmed)].slice(0, 8));
    const targets = sites.filter((s) => s.enabled && s.searchable);
    setSearchTasks(targets.map((s) => ({ siteId: s.id, siteName: s.name, status: 'loading', results: [] })));
    const qLower = trimmed.toLowerCase();
    targets.forEach((site, idx) => {
      const tid = window.setTimeout(() => {
        const matched = matchSiteTitles(catalog, site.id, qLower);
        setSearchTasks((prev) => prev.map((task) => {
          if (task.siteId !== site.id) return task;
          if (site.status === 'error') return { ...task, status: 'error', errorMsg: '站点握手超时' };
          return { ...task, status: matched.length > 0 ? 'done' : 'empty', latencyMs: site.latencyMs || 64, results: matched };
        }));
      }, 180 + idx * 210);
      searchTimersRef.current.push(tid);
    });
  }, [sites, catalog]);

  const clearSearchHistory = useCallback(() => {
    setSearchHistory([]);
    notify('已清空搜索历史');
  }, [notify]);

  const startPanQrLogin = useCallback((providerId: PanProviderId, resumeAction?: PendingPanResume) => {
    const account = panAccounts.find((p) => p.id === providerId);
    if (!account) return;
    if (!account.supportsQr) {
      notify(`${account.name}暂不支持扫码，请使用凭据录入`);
      return;
    }
    setQrSession({ providerId, providerName: account.name, stage: 'waiting', codeToken: makeQrToken(providerId), resumeAction });
  }, [panAccounts, notify]);

  const closePanQrLogin = useCallback(() => setQrSession(null), []);

  const checkPanSession = useCallback((providerId: PanProviderId) => {
    setPanAccounts((prev) => prev.map((p) => (p.id === providerId ? { ...p, status: 'checking' } : p)));
    scheduleTimer(() => {
      setPanAccounts((prev) => prev.map((p) => {
        if (p.id !== providerId) return p;
        const ok = p.id === 'quark' || p.id === 'uc' || p.id === 'p189' || p.id === 'p123';
        return { ...p, status: ok ? 'valid' : 'expired', lastChecked: '刚刚' };
      }));
      notify('网盘授权状态检查完成');
    }, 450);
  }, [notify, scheduleTimer]);

  const clearPanTempCache = useCallback((providerId?: PanProviderId) => {
    setPanAccounts((prev) => prev.map((p) => (!providerId || p.id === providerId ? { ...p, tempCacheMb: 0 } : p)));
    notify(providerId ? '已清理该网盘临时缓存' : '已清理全部网盘临时缓存');
  }, [notify]);

  const logoutPanAccount = useCallback((providerId: PanProviderId) => {
    setPanAccounts((prev) => prev.map((p) => (p.id === providerId ? { ...p, status: 'unlinked', accountLabel: undefined, lastChecked: '未登录' } : p)));
    notify('已退出该网盘账号');
  }, [notify]);

  const savePanCredential = useCallback((providerId: PanProviderId, accountLabel: string) => {
    const label = accountLabel.trim() || `${providerId}_user`;
    setPanAccounts((prev) => prev.map((p) => (p.id === providerId ? { ...p, status: 'valid', accountLabel: label, lastChecked: '刚刚' } : p)));
    notify('网盘凭据已保存并校验通过');
  }, [notify]);

  const writeHistory = useCallback((titleId: string, episodeIndex: number, positionSec: number, durationSec: number, lineId: string, siteName: string) => {
    if (incognitoMode) return;
    setHistory((prev) => [{ titleId, episodeIndex, positionSec, durationSec, lineId, siteName, watchedAt: '刚刚' }, ...prev.filter((h) => h.titleId !== titleId)]);
  }, [incognitoMode]);

  const startVodPlayback = useCallback((titleId: string, lineId?: string, episodeIndex?: number) => {
    const title = catalog.find((t) => t.id === titleId);
    if (!title || title.lines.length === 0) return;
    let chosenLine = title.lines.find((l) => l.id === lineId) ?? title.lines[0];
    const epIdx = episodeIndex ?? title.currentEpisode ?? 1;

    if (chosenLine.requiresPan) {
      const pan = panAccounts.find((p) => p.id === chosenLine.requiresPan);
      if (pan && pan.status !== 'valid') {
        if (pan.supportsQr) {
          startPanQrLogin(pan.id, { kind: 'play', titleId: title.id, lineId: chosenLine.id, episodeIndex: epIdx });
          notify(`${pan.name}授权已失效，扫码完成后自动续播`);
        } else {
          notify(`${pan.name}未登录，请在网盘中心录入凭据`);
        }
        return;
      }
    }

    if (chosenLine.health === 'failed') {
      const backup = title.lines.find((l) => isLineUsable(l, panAccounts));
      if (playerPrefs.autoFailover && backup) {
        chosenLine = backup;
        notify(`原线路不可用，已自动切换至「${backup.name}」`);
      } else {
        setPlayerSession(buildVodSession(title, chosenLine, epIdx, history, '当前线路握手失败，请切换备用线路'));
        return;
      }
    }

    const session = buildVodSession(title, chosenLine, epIdx, history);
    setPlayerSession(session);
    writeHistory(title.id, session.episodeIndex, session.currentSec, session.durationSec, chosenLine.id, title.siteName);
  }, [catalog, panAccounts, playerPrefs.autoFailover, history, startPanQrLogin, notify, writeHistory]);

  const advancePanQrStage = useCallback((nextStage?: QrLoginSession['stage']) => {
    if (!qrSession) return;
    const targetStage: QrLoginSession['stage'] = nextStage ?? (
      qrSession.stage === 'waiting' ? 'scanned' : qrSession.stage === 'scanned' ? 'success' : qrSession.stage === 'expired' ? 'waiting' : 'success'
    );
    if (targetStage === 'waiting') {
      setQrSession({ ...qrSession, stage: 'waiting', codeToken: makeQrToken(qrSession.providerId) });
      notify('已刷新二维码，请使用手机端扫码');
      return;
    }
    if (targetStage === 'success') {
      const { providerId, providerName, resumeAction } = qrSession;
      setPanAccounts((prev) => prev.map((p) => (p.id === providerId ? { ...p, status: 'valid', accountLabel: p.accountLabel || `${p.name}已授权`, lastChecked: '刚刚' } : p)));
      setQrSession(null);
      notify(`${providerName}登录成功`);
      if (resumeAction?.kind === 'play') scheduleTimer(() => startVodPlayback(resumeAction.titleId, resumeAction.lineId, resumeAction.episodeIndex), 80);
      else if (resumeAction?.kind === 'detail') openDetail(resumeAction.titleId, resumeAction.lineId);
      return;
    }
    setQrSession({ ...qrSession, stage: targetStage });
  }, [qrSession, notify, scheduleTimer, startVodPlayback, openDetail]);

  const startLivePlayback = useCallback((liveId: string, lineIndex = 0) => {
    const channel = liveChannels.find((c) => c.id === liveId);
    if (!channel) return;
    setActiveLiveId(channel.id);
    setPlayerSession(buildLiveSession(channel, lineIndex));
  }, [liveChannels]);

  const startLocalPlayback = useCallback((localId: string) => {
    const file = sysOps.localMedia.find((m) => m.id === localId);
    if (file) setPlayerSession(buildLocalSession(file));
  }, [sysOps.localMedia]);

  const closePlayer = useCallback(() => setPlayerSession(null), []);
  const togglePlay = useCallback(() => setPlayerSession((p) => (p ? { ...p, playing: !p.playing } : null)), []);
  const seekPlayer = useCallback((sec: number) => {
    setPlayerSession((p) => (p ? { ...p, currentSec: Math.max(0, Math.min(p.durationSec, Math.round(sec))) } : null));
  }, []);

  const switchPlayerEpisode = useCallback((episodeIndex: number) => {
    if (playerSession?.titleId) startVodPlayback(playerSession.titleId, playerSession.lineId, episodeIndex);
  }, [playerSession, startVodPlayback]);

  const switchPlayerLine = useCallback((lineId: string) => {
    if (!playerSession) return;
    if (playerSession.kind === 'vod' && playerSession.titleId) startVodPlayback(playerSession.titleId, lineId, playerSession.episodeIndex);
    else if (playerSession.kind === 'live' && playerSession.liveId) startLivePlayback(playerSession.liveId, Number(lineId.replace('live-line-', '')) || 0);
  }, [playerSession, startVodPlayback, startLivePlayback]);

  const autoFailoverLine = useCallback(() => {
    if (!playerSession) return;
    if (playerSession.kind === 'vod' && playerSession.titleId) {
      const title = catalog.find((t) => t.id === playerSession.titleId);
      const nextLine = title?.lines.find((l) => l.id !== playerSession.lineId && isLineUsable(l, panAccounts));
      if (nextLine) {
        startVodPlayback(playerSession.titleId, nextLine.id, playerSession.episodeIndex);
        notify(`已自动故障换线至「${nextLine.name}」`);
        return;
      }
    }
    setPlayerSession((p) => (p ? { ...p, playing: true, errorState: null, lineName: '应急备用通道' } : null));
    notify('已切换至应急备用通道恢复播放');
  }, [playerSession, catalog, panAccounts, startVodPlayback, notify]);

  const triggerPlayerError = useCallback((message = '当前视频流分片响应超时 (HTTP 504)') => {
    setPlayerSession((p) => (p ? { ...p, playing: false, errorState: message } : null));
    if (playerPrefs.autoFailover) {
      notify('检测到播放异常，准备自动切换备用线路');
      scheduleTimer(() => autoFailoverLine(), 1100);
    }
  }, [playerPrefs.autoFailover, notify, scheduleTimer, autoFailoverLine]);

  const updatePlayerPrefs = useCallback((patch: Partial<PlayerPreferences>) => setPlayerPrefs((prev) => ({ ...prev, ...patch })), []);

  const markIntroOutro = useCallback((type: 'intro' | 'outro', sec?: number) => {
    const val = sec ?? playerSession?.currentSec ?? (type === 'intro' ? 90 : 120);
    setPlayerPrefs((p) => (type === 'intro' ? { ...p, introSec: val } : { ...p, outroSec: val }));
    notify(type === 'intro' ? `已标记片头时长 ${val} 秒` : `已标记片尾时长 ${val} 秒`);
  }, [playerSession?.currentSec, notify]);

  const resetIntroOutro = useCallback(() => {
    setPlayerPrefs((p) => ({ ...p, introSec: 0, outroSec: 0 }));
    notify('已重置片头片尾跳过区间');
  }, [notify]);

  const setPipMode = useCallback((enabled: boolean) => setPlayerSession((p) => (p ? { ...p, pipMode: enabled } : null)), []);
  const cyclePipStyle = useCallback(() => {
    setPlayerSession((p) => (p ? { ...p, pipStyle: PIP_STYLES[(PIP_STYLES.indexOf(p.pipStyle) + 1) % PIP_STYLES.length] } : null));
  }, []);

  const addCustomLiveChannel = useCallback((input: { name: string; url: string; group?: string }) => {
    const ch: LiveChannel = {
      id: `live-custom-${Date.now()}`, no: String(liveChannels.length + 1).padStart(2, '0'),
      group: input.group?.trim() || '自建直连', name: input.name.trim() || '自建直播频道', quality: '1080P',
      nowProgram: '自定义直连流播放中', nowTime: '实时', nextProgram: '持续信号', nextTime: '24:00',
      progressPct: 100, preview: '/assets/art/bd_autumn.webp', lines: ['自定义直连'], custom: true, url: input.url.trim(),
    };
    setLiveChannels((prev) => [...prev, ch]);
    setActiveLiveId(ch.id);
    notify(`已添加自建频道「${ch.name}」`);
  }, [liveChannels.length, notify]);

  const deleteCustomLiveChannel = useCallback((id: string) => {
    setLiveChannels((prev) => prev.filter((c) => c.id !== id));
    notify('已删除自建频道');
  }, [notify]);

  const toggleFavorite = useCallback((titleId: string) => {
    setFavorites((prev) => {
      const exists = prev.includes(titleId);
      notify(exists ? '已移出我的收藏' : '已加入我的收藏');
      return exists ? prev.filter((id) => id !== titleId) : [titleId, ...prev];
    });
  }, [notify]);

  const deleteHistoryItem = useCallback((titleId: string) => setHistory((prev) => prev.filter((h) => h.titleId !== titleId)), []);
  const clearHistory = useCallback(() => {
    setHistory([]);
    notify('已清空全部观看历史');
  }, [notify]);

  return {
    platform, setPlatform, theme, setTheme, glassMode, setGlassMode,
    accent, setAccent, motionSpeed, setMotionSpeed, engineeringState, setEngineeringState,
    activeTab, setActiveTab, recommendSource, setRecommendSource,
    incognitoMode, setIncognitoMode, toggleIncognitoMode,
    catalog, repos, activeRepoId, repoPreview, sites,
    selectRepo, importRepoPreview, applyImportedRepo,
    toggleSiteEnabled, toggleSiteSearchable, selectActiveSite, runSiteBenchmark,
    detailTitleId, detailLineId, setDetailLineId, openDetail, closeDetail,
    probeTitleLines, switchDetailSite,
    searchQuery, searchHistory, searchTasks, runMultiSiteSearch, clearSearchHistory,
    playerSession, playerPrefs, startVodPlayback, startLivePlayback, startLocalPlayback,
    closePlayer, togglePlay, seekPlayer, switchPlayerEpisode, switchPlayerLine,
    triggerPlayerError, autoFailoverLine, updatePlayerPrefs, markIntroOutro, resetIntroOutro,
    setPipMode, cyclePipStyle,
    liveChannels, activeLiveId, setActiveLiveId, addCustomLiveChannel, deleteCustomLiveChannel,
    panAccounts, qrSession, startPanQrLogin, advancePanQrStage, closePanQrLogin,
    checkPanSession, clearPanTempCache, logoutPanAccount, savePanCredential,
    favorites, toggleFavorite, history, deleteHistoryItem, clearHistory,
    ...sysOps,
    repoModalOpen, setRepoModalOpen, commandPaletteOpen, setCommandPaletteOpen,
    backupModalOpen, setBackupModalOpen, updateModalOpen, setUpdateModalOpen,
    inspectorOpen, setInspectorOpen, contextMenu, setContextMenu,
    toastMessage, notify,
  };
}

export type IrisStore = ReturnType<typeof useIrisStore>;
