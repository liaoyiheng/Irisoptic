import { useCallback, useState } from 'react';
import * as sys from '../data/mockSystem';
import type {
  AccentId, AppUpdateState, DlnaDevice, GlassMode, HistoryEntry,
  LiveChannel, LocalMediaItem, MountItem, PanAccount, PlayerPreferences,
  RecommendSource, RepoItem, SourcePackItem, ThemeMode,
} from '../types/iris';
import { buildSanitizedBackupJson, parseBackupPayload } from './storeHelpers';

interface SystemOpsDeps {
  notify: (msg: string) => void;
  scheduleTimer: (fn: () => void, ms: number) => number;
  theme: ThemeMode;
  glassMode: GlassMode;
  accent: AccentId;
  recommendSource: RecommendSource;
  playerPrefs: PlayerPreferences;
  repos: RepoItem[];
  favorites: string[];
  history: HistoryEntry[];
  liveChannels: LiveChannel[];
  panAccounts: PanAccount[];
  applyRestoredState: (data: NonNullable<ReturnType<typeof parseBackupPayload>['data']>) => void;
  openUpdateModal: () => void;
}

export function useSystemOps(deps: SystemOpsDeps) {
  const { notify, scheduleTimer } = deps;
  const [mounts, setMounts] = useState<MountItem[]>(sys.MOCK_MOUNTS);
  const [localMedia] = useState<LocalMediaItem[]>(sys.MOCK_LOCAL_MEDIA);
  const [sourcePacks, setSourcePacks] = useState<SourcePackItem[]>(sys.MOCK_SOURCE_PACKS);
  const [lanRunning, setLanRunning] = useState<boolean>(true);
  const [dlnaDevices, setDlnaDevices] = useState<DlnaDevice[]>(sys.MOCK_DLNA_DEVICES);
  const [updateState, setUpdateState] = useState<AppUpdateState>(sys.INITIAL_APP_UPDATE);

  const addMount = useCallback((input: { name: string; protocol: MountItem['protocol']; endpoint: string }) => {
    const next: MountItem = {
      id: `mount-${Date.now()}`,
      name: input.name.trim() || '新建挂载',
      protocol: input.protocol,
      endpoint: input.endpoint.trim(),
      itemCount: 0,
      status: 'checking',
    };
    setMounts((prev) => [next, ...prev]);
    scheduleTimer(() => {
      setMounts((prev) => prev.map((m) => (m.id === next.id ? { ...m, status: 'ok', itemCount: 128, latencyMs: 18 } : m)));
      notify(`挂载点「${next.name}」连通成功`);
    }, 500);
  }, [notify, scheduleTimer]);

  const deleteMount = useCallback((id: string) => {
    setMounts((prev) => prev.filter((m) => m.id !== id));
    notify('已移除网络挂载点');
  }, [notify]);

  const probeMount = useCallback((id: string) => {
    setMounts((prev) => prev.map((m) => (m.id === id ? { ...m, status: 'checking' } : m)));
    scheduleTimer(() => {
      setMounts((prev) => prev.map((m) => (m.id === id ? { ...m, status: 'ok', latencyMs: 14, itemCount: m.itemCount || 96 } : m)));
      notify('挂载点探测正常');
    }, 450);
  }, [notify, scheduleTimer]);

  const installSourcePack = useCallback((name = '社区扩展解析包') => {
    setSourcePacks((prev) => [
      { id: `pack-${Date.now()}`, name, version: '1.0.0', latestVersion: '1.0.0', status: 'installed', sitesCount: 4, updatedAt: '刚刚安装' },
      ...prev,
    ]);
    notify(`已安装源包「${name}」`);
  }, [notify]);

  const updateSourcePack = useCallback((id: string) => {
    setSourcePacks((prev) => prev.map((p) => (p.id === id ? { ...p, status: 'updating' } : p)));
    scheduleTimer(() => {
      setSourcePacks((prev) => prev.map((p) => (p.id === id ? { ...p, version: p.latestVersion, status: 'installed', updatedAt: '刚刚热更新' } : p)));
      notify('源包热更新完成，无需重启客户端');
    }, 600);
  }, [notify, scheduleTimer]);

  const uninstallSourcePack = useCallback((id: string) => {
    setSourcePacks((prev) => prev.filter((p) => p.id !== id));
    notify('已卸载指定源包');
  }, [notify]);

  const toggleLanServer = useCallback(() => {
    setLanRunning((prev) => {
      const next = !prev;
      notify(next ? '局域网服务已启动 · 192.168.10.14:9978' : '局域网遥控与推送服务已停止');
      return next;
    });
  }, [notify]);

  const castToDevice = useCallback((deviceId: string) => {
    const target = dlnaDevices.find((d) => d.id === deviceId);
    if (!target || target.status === 'offline') {
      notify('该设备当前离线，无法建立投屏连接');
      return;
    }
    setDlnaDevices((prev) => prev.map((d) => (
      d.id === deviceId ? { ...d, status: d.status === 'casting' ? 'ready' : 'casting' } : d.status === 'casting' ? { ...d, status: 'ready' } : d
    )));
    notify(target.status === 'casting' ? `已断开与「${target.name}」的投屏` : `正在投屏至「${target.name}」`);
  }, [dlnaDevices, notify]);

  const exportSanitizedBackup = useCallback(() => buildSanitizedBackupJson({
    theme: deps.theme,
    glassMode: deps.glassMode,
    accent: deps.accent,
    recommendSource: deps.recommendSource,
    playerPrefs: deps.playerPrefs,
    repos: deps.repos,
    favorites: deps.favorites,
    history: deps.history,
    mounts,
    liveChannels: deps.liveChannels,
    panAccounts: deps.panAccounts,
  }), [deps, mounts]);

  const restoreBackupJson = useCallback((jsonText: string): { ok: boolean; message: string } => {
    const res = parseBackupPayload(jsonText);
    if (!res.ok || !res.data) return { ok: false, message: res.message };
    deps.applyRestoredState(res.data);
    notify('已从脱敏备份恢复配置与片单');
    return { ok: true, message: res.message };
  }, [deps, notify]);

  const checkAppUpdate = useCallback(() => {
    setUpdateState((p) => ({ ...p, status: 'checking', progressPct: 0 }));
    scheduleTimer(() => {
      setUpdateState((p) => ({ ...p, status: 'available', progressPct: 0 }));
      notify('发现新版本 v2.5.2');
    }, 550);
  }, [notify, scheduleTimer]);

  const downloadAppUpdate = useCallback(() => {
    setUpdateState((p) => ({ ...p, status: 'downloading', progressPct: 24 }));
    scheduleTimer(() => setUpdateState((p) => ({ ...p, status: 'downloading', progressPct: 68 })), 400);
    scheduleTimer(() => {
      setUpdateState((p) => ({ ...p, status: 'ready', progressPct: 100 }));
      notify('安装包已就绪，可立即重启安装');
    }, 850);
  }, [notify, scheduleTimer]);

  const triggerMandatoryUpdatePreview = useCallback(() => {
    setUpdateState((p) => ({ ...p, mandatory: !p.mandatory, status: 'available' }));
    deps.openUpdateModal();
  }, [deps]);

  return {
    mounts, addMount, deleteMount, probeMount,
    localMedia, sourcePacks, installSourcePack, updateSourcePack, uninstallSourcePack,
    lanRunning, toggleLanServer, dlnaDevices, castToDevice,
    exportSanitizedBackup, restoreBackupJson,
    updateState, checkAppUpdate, downloadAppUpdate, triggerMandatoryUpdatePreview,
  };
}
