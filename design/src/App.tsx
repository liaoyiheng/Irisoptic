import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  ART_URL,
  INITIAL_APP_UPDATE,
  INITIAL_DEVICES,
  INITIAL_LOCAL_MEDIA,
  INITIAL_MOUNTS,
  INITIAL_PAN_ACCOUNTS,
  INITIAL_PARSERS,
  INITIAL_PLAYBACK_PREFS,
  INITIAL_REPOS,
  INITIAL_SITES,
  INITIAL_SOURCE_PACK,
  INITIAL_TMDB_CONFIG,
  INITIAL_WATCH_RECORDS,
  LIVE_CHANNELS,
  LIVE_SOURCES,
  TITLES,
  type AppUpdateState,
  type DeviceItem,
  type LiveChannel,
  type LiveSourceItem,
  type LocalMediaItem,
  type MountItem,
  type PlaybackPrefs,
  type RepoItem,
  type SourcePackState,
  type TmdbConfigState,
} from './data/catalog';
import {
  computeStageScale,
  parseBackupPayload,
  runSiteLatencyBenchmark,
  serializeBackupPayload,
  type PanAccountState,
  type PanProviderId,
  type SiteItem,
  type TitleItem,
  type WatchRecordItem,
} from './lib/tvboxLogic';
import type { SharedIrisState } from './lib/appContext';
import { StageBar, type PlatformId, type ThemeMode } from './components/StageBar';
import { TVApp } from './components/tv/TVApp';
import type { TvSettingsGroupId } from './components/tv/TvWorkspaceTabs';
import { PhoneApp } from './components/phone/PhoneApp';
import type { PhoneMineSubTab } from './components/phone/PhoneWorkspaceTabs';
import { DesktopApp } from './components/desktop/DesktopApp';
import { AvantGardePlayer, type PlayerTarget } from './components/player/AvantGardePlayer';
import { RepoSiteOverlay, SpotlightOverlay } from './components/overlays/GlassOverlays';
import {
  MultiSiteSearchPage,
  type AggregationTarget,
} from './components/overlays/MultiSiteSearchPage';
import { TitleDetailPage, type DossierTarget } from './components/overlays/TitleDetailPage';
import { BANGUMI_SUBJECTS } from './data/bangumiCatalog';
import type { BangumiSubject } from './lib/bangumiLogic';
import { TmdbDetailPage } from './components/overlays/TmdbDetailPage';
import { TmdbPersonDetailPage } from './components/overlays/TmdbPersonDetailPage';
import { BangumiDetailPage } from './components/overlays/BangumiDetailPage';
import {
  BangumiEntityDetailPage,
  type BangumiEntityTarget,
} from './components/overlays/BangumiEntityDetailPage';
import { PanQrLoginModal } from './components/overlays/PanQrLoginModal';
import { SplashScreen } from './components/shared/SplashScreen';

const HOME_PRELOAD_ASSETS: string[] = [
  ART_URL.icon_dark,
  ART_URL.icon_light,
  ART_URL.brand_dark,
  ART_URL.brand_light,
  ART_URL.bd_autumn,
  ART_URL.bd_polar,
  ART_URL.bd_shanghai,
  ART_URL.w_ocean,
  ART_URL.p_autumn,
  ART_URL.p_arctic,
  ART_URL.p_shanghai,
  ART_URL.p_ocean,
  ART_URL.p_bamboo,
  ART_URL.p_palace,
];

const FRAME_SPECS: Record<PlatformId, { w: number; h: number; radius: string }> = {
  tv: { w: 1920, h: 1080, radius: '14px' },
  phone: { w: 393, h: 852, radius: '42px' },
  desktop: { w: 1440, h: 900, radius: '16px' },
};

function readInitialQueryParams(): {
  platform: PlatformId;
  theme: ThemeMode;
  autostart: boolean;
} {
  if (typeof window === 'undefined') {
    return { platform: 'desktop', theme: 'dark', autostart: false };
  }
  const sp = new URLSearchParams(window.location.search);
  const p = sp.get('platform');
  const t = sp.get('theme');
  const autostart = sp.get('autostart') === '1';
  const platform: PlatformId =
    p === 'tv' || p === 'phone' || p === 'desktop' ? p : 'desktop';
  const theme: ThemeMode = t === 'light' || t === 'dark' ? t : 'dark';
  return { platform, theme, autostart };
}

export default function App() {
  const initialParams = useMemo(() => readInitialQueryParams(), []);

  const [platform, setPlatform] = useState<PlatformId>(initialParams.platform);
  const [theme, setTheme] = useState<ThemeMode>(initialParams.theme);
  const [slowMotion, setSlowMotion] = useState(false);
  const [fillMode, setFillMode] = useState(false);

  // Multi-repo, sites & parsers
  const [repos, setRepos] = useState<RepoItem[]>(INITIAL_REPOS);
  const [activeRepoId, setActiveRepoId] = useState(INITIAL_REPOS[0].id);
  const [sites, setSites] = useState<SiteItem[]>(INITIAL_SITES);
  const [parsers] = useState(INITIAL_PARSERS);
  const [activeParserId, setActiveParserId] = useState(INITIAL_PARSERS[0].id);
  const [benchmarkSeed, setBenchmarkSeed] = useState(0);
  const [benchmarking, setBenchmarking] = useState(false);

  // TMDB Home & Config
  const [homeRecommendMode, setHomeRecommendMode] = useState<'tmdb' | 'off'>('tmdb');
  const [tmdbConfig, setTmdbConfig] = useState<TmdbConfigState>(INITIAL_TMDB_CONFIG);

  // Pure JS Source Pack & 9 Cloud Pan Accounts & Mounts & Local Media
  const [sourcePack, setSourcePack] = useState<SourcePackState>(INITIAL_SOURCE_PACK);
  const [panAccounts, setPanAccounts] = useState<PanAccountState[]>(INITIAL_PAN_ACCOUNTS);
  const [panQrProviderId, setPanQrProviderId] = useState<PanProviderId | null>(null);
  const [mounts, setMounts] = useState<MountItem[]>(INITIAL_MOUNTS);
  const [localMedia, setLocalMedia] = useState<LocalMediaItem[]>(INITIAL_LOCAL_MEDIA);

  // Favorites, Watch Records & Search History
  const [favorites, setFavorites] = useState<Set<string>>(
    () =>
      new Set([
        'autumn',
        'polar',
        'ocean',
        'shanghai',
        'bgm-482910',
        'bgm-490335',
        'bgm-493108',
        'bgm-488502',
        'bgm-486104',
      ])
  );
  const [watchRecords, setWatchRecords] = useState<WatchRecordItem[]>(INITIAL_WATCH_RECORDS);
  const [searchHistory, setSearchHistory] = useState<string[]>([
    '漫长的季节',
    '极昼观测站',
    '繁花',
    '蔚蓝深渊',
  ]);

  // Live TV
  const [liveSources, setLiveSources] = useState<LiveSourceItem[]>(LIVE_SOURCES);
  const [activeLiveSourceId, setActiveLiveSourceId] = useState(LIVE_SOURCES[0].id);
  const [liveChannels, setLiveChannels] = useState<LiveChannel[]>(LIVE_CHANNELS);

  // Devices & LAN Server
  const [devices, setDevices] = useState<DeviceItem[]>(INITIAL_DEVICES);
  const [lanOnline, setLanOnline] = useState(true);
  const lanUrl = 'http://192.168.1.31:9978';

  // Playback prefs & App Update
  const [playbackPrefs, setPlaybackPrefs] = useState<PlaybackPrefs>(INITIAL_PLAYBACK_PREFS);
  const [appUpdate, setAppUpdate] = useState<AppUpdateState>(INITIAL_APP_UPDATE);

  // Overlays & Navigation stacks
  const [tmdbStack, setTmdbStack] = useState<TitleItem[]>([]);
  const [tmdbPersonStack, setTmdbPersonStack] = useState<string[]>([]);
  const [bangumiStack, setBangumiStack] = useState<BangumiSubject[]>([]);
  const [bangumiEntityStack, setBangumiEntityStack] = useState<BangumiEntityTarget[]>([]);
  const [requestedBangumiTag, setRequestedBangumiTag] = useState<string | null>(null);
  const [aggregationTarget, setAggregationTarget] = useState<AggregationTarget | null>(null);
  const [dossierTarget, setDossierTarget] = useState<DossierTarget | null>(null);
  const [playerTarget, setPlayerTarget] = useState<PlayerTarget | null>(null);
  const [phonePlayerOrientation, setPhonePlayerOrientation] = useState<'landscape' | 'portrait'>('landscape');
  const [repoModalOpen, setRepoModalOpen] = useState(false);
  const [spotlightOpen, setSpotlightOpen] = useState(false);
  const [splashVisible, setSplashVisible] = useState(!initialParams.autostart);
  const [splashKey, setSplashKey] = useState(0);
  const [toast, setToast] = useState<string | null>(null);

  // Deep-link triggers into Settings -> Pan Accounts per platform
  const [reqDeskSettingsTab, setReqDeskSettingsTab] = useState<'general' | 'accounts' | 'runtime' | null>(null);
  const [reqTvSettingsGroup, setReqTvSettingsGroup] = useState<TvSettingsGroupId | null>(null);
  const [reqPhoneMineTab, setReqPhoneMineTab] = useState<PhoneMineSubTab | null>(null);

  const stageRef = useRef<HTMLDivElement | null>(null);
  const [stageSize, setStageSize] = useState({ w: 1400, h: 800 });
  const toastTimerRef = useRef<number | null>(null);

  // Sync Tailwind dark class on <html>
  useEffect(() => {
    const root = document.documentElement;
    if (theme === 'dark') root.classList.add('dark');
    else root.classList.remove('dark');
  }, [theme]);

  // Measure available stage area for seamless scaling
  useEffect(() => {
    const updateSize = () => {
      if (stageRef.current) {
        setStageSize({
          w: stageRef.current.clientWidth,
          h: stageRef.current.clientHeight,
        });
      }
    };
    updateSize();
    window.addEventListener('resize', updateSize);
    return () => window.removeEventListener('resize', updateSize);
  }, []);

  // Global keyboard shortcuts (Ctrl+K for Spotlight, Esc for overlays)
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setSpotlightOpen((v) => !v);
      } else if (e.key === 'Escape' && !playerTarget) {
        if (panQrProviderId) setPanQrProviderId(null);
        else if (spotlightOpen) setSpotlightOpen(false);
        else if (repoModalOpen) setRepoModalOpen(false);
        else if (dossierTarget) setDossierTarget(null);
        else if (aggregationTarget) setAggregationTarget(null);
        else if (bangumiEntityStack.length > 0) setBangumiEntityStack((prev) => prev.slice(0, -1));
        else if (tmdbPersonStack.length > 0) setTmdbPersonStack((prev) => prev.slice(0, -1));
        else if (bangumiStack.length > 0) setBangumiStack((prev) => prev.slice(0, -1));
        else if (tmdbStack.length > 0) setTmdbStack((prev) => prev.slice(0, -1));
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [
    playerTarget,
    panQrProviderId,
    spotlightOpen,
    repoModalOpen,
    dossierTarget,
    aggregationTarget,
    bangumiEntityStack.length,
    tmdbPersonStack.length,
    bangumiStack.length,
    tmdbStack.length,
  ]);

  const notify = useCallback((msg: string) => {
    setToast(msg);
    if (toastTimerRef.current) window.clearTimeout(toastTimerRef.current);
    toastTimerRef.current = window.setTimeout(() => setToast(null), 2600);
  }, []);

  const activeRepo = useMemo(
    () => repos.find((r) => r.id === activeRepoId) ?? repos[0],
    [repos, activeRepoId]
  );

  const activeSite = useMemo(
    () => sites.find((s) => s.on) ?? sites[0],
    [sites]
  );

  const handleSetTheme = useCallback(
    (next: ThemeMode) => {
      setTheme((prev) => {
        if (prev === next) return prev;
        notify(next === 'light' ? '已切换至浅色陶瓷主题' : '已切换至深色影院主题');
        return next;
      });
    },
    [notify]
  );

  const handleToggleTheme = useCallback(() => {
    setTheme((prev) => {
      const next: ThemeMode = prev === 'dark' ? 'light' : 'dark';
      notify(next === 'light' ? '已切换至浅色陶瓷主题' : '已切换至深色影院主题');
      return next;
    });
  }, [notify]);

  // Multi-repo & site handlers
  const handleSelectRepo = useCallback(
    (id: string) => {
      setActiveRepoId(id);
      const found = repos.find((r) => r.id === id);
      if (found) notify(`已切换多仓：${found.name} · ${found.line}`);
    },
    [repos, notify]
  );

  const handleImportRepo = useCallback(
    (name: string, url: string) => {
      const id = `repo-${Date.now().toString(36)}`;
      const nextRepo: RepoItem = {
        id,
        name,
        line: '自定义导入',
        url,
        sites: 12,
        live: '含直播订阅',
        ms: 34,
      };
      setRepos((prev) => [nextRepo, ...prev]);
      setActiveRepoId(id);
      notify(`已导入并启用多仓配置：${name}`);
    },
    [notify]
  );

  const handleSelectSite = useCallback(
    (id: string) => {
      setSites((prev) => prev.map((s) => ({ ...s, on: s.id === id })));
      const found = sites.find((s) => s.id === id);
      if (found) notify(`默认点播站源已切换为 ${found.name}`);
    },
    [sites, notify]
  );

  const handleToggleSiteEnabled = useCallback(
    (id: string) => {
      setSites((prev) =>
        prev.map((s) => (s.id === id ? { ...s, enabled: s.enabled === false ? true : false } : s))
      );
    },
    []
  );

  const handleSelectParser = useCallback(
    (id: string) => {
      setActiveParserId(id);
      const found = parsers.find((p) => p.id === id);
      if (found) notify(`已切换解析器：${found.name}`);
    },
    [parsers, notify]
  );

  const handleBenchmark = useCallback(() => {
    setBenchmarking(true);
    window.setTimeout(() => {
      const nextSeed = benchmarkSeed + 1;
      setBenchmarkSeed(nextSeed);
      setSites((prev) => runSiteLatencyBenchmark(prev, nextSeed));
      setBenchmarking(false);
      notify('全站测速完成，已更新实时延迟');
    }, 420);
  }, [benchmarkSeed, notify]);

  // TMDB Config handlers
  const handleUpdateTmdbConfig = useCallback(
    (patch: Partial<TmdbConfigState>) => {
      setTmdbConfig((prev) => {
        const merged = { ...prev, ...patch };
        const hasKey = merged.apiKey.trim().length > 0;
        return {
          ...merged,
          status: hasKey ? 'ok' : 'missing',
        };
      });
      notify('已保存 TMDB 影库数据源配置');
    },
    [notify]
  );

  const handleTestTmdbConnection = useCallback(() => {
    setTmdbConfig((prev) => ({ ...prev, status: 'testing' }));
    window.setTimeout(() => {
      setTmdbConfig((prev) => {
        if (!prev.apiKey.trim()) {
          notify('TMDB API Key 为空，请先填写密钥');
          return { ...prev, status: 'missing' };
        }
        const latency = 86 + (Date.now() % 45);
        notify(`TMDB 接口连通正常（${latency}ms）`);
        return { ...prev, status: 'ok', latencyMs: latency };
      });
    }, 450);
  }, [notify]);

  // Source Pack handlers
  const handleCheckSourcePackUpdate = useCallback(() => {
    setSourcePack((prev) => ({ ...prev, checking: true }));
    window.setTimeout(() => {
      setSourcePack((prev) => ({
        ...prev,
        checking: false,
        version: '2.4.1',
        updatedAt: '刚刚检查',
      }));
      notify('纯 JS 源包已是最新版本 v2.4.1');
    }, 450);
  }, [notify]);

  const handleInstallSourcePack = useCallback(
    (manifestUrl: string) => {
      setSourcePack({
        installed: true,
        name: 'Irisoptic Pure-JS 影院源包',
        version: '2.4.8',
        manifestUrl,
        siteCount: 18,
        updatedAt: '刚刚安装',
        checking: false,
        updateAvailable: null,
      });
      notify('已安装并接管纯 JS 源包（18 个规则节点）');
    },
    [notify]
  );

  const handleUninstallSourcePack = useCallback(() => {
    setSourcePack((prev) => ({ ...prev, installed: false }));
    notify('已卸载纯 JS 源包，回退至多仓配置站源');
  }, [notify]);

  // 9 Cloud Pan Account handlers
  const handleSavePanAccount = useCallback(
    (id: PanProviderId, values: Record<string, string>) => {
      setPanAccounts((prev) =>
        prev.map((acc) => {
          if (acc.id !== id) return acc;
          const mergedValues = { ...acc.values, ...values };
          const hasAny = Object.values(mergedValues).some((v) => v.trim().length > 0);
          return {
            ...acc,
            configured: hasAny,
            status: hasAny ? 'ok' : 'unconfigured',
            accountLabel: hasAny ? acc.accountLabel ?? `已配置 (${acc.name})` : undefined,
            lastVerified: '刚刚更新',
            values: mergedValues,
          };
        })
      );
      notify('网盘账号凭证已安全保存至本机密钥库');
    },
    [notify]
  );

  const handleVerifyPanAccount = useCallback(
    (id: PanProviderId) => {
      const target = panAccounts.find((a) => a.id === id);
      if (!target) return;
      if (!target.configured) {
        notify(`${target.name} 尚未配置凭证，请扫码或填写 Cookie`);
        return;
      }
      setPanAccounts((prev) =>
        prev.map((acc) =>
          acc.id === id ? { ...acc, status: 'ok', lastVerified: '刚刚验证通过' } : acc
        )
      );
      notify(`${target.name} 凭证验证有效，支持原画直链播放`);
    },
    [panAccounts, notify]
  );

  const handleRemovePanAccount = useCallback(
    (id: PanProviderId) => {
      setPanAccounts((prev) =>
        prev.map((acc) =>
          acc.id === id
            ? {
                ...acc,
                configured: false,
                status: 'unconfigured',
                accountLabel: undefined,
                lastVerified: undefined,
                values: {},
              }
            : acc
        )
      );
      notify('已清除该网盘账号凭证');
    },
    [notify]
  );

  const handlePanQrSuccess = useCallback(
    (id: PanProviderId, accountLabel: string, tokenValue: string) => {
      setPanAccounts((prev) =>
        prev.map((acc) => {
          if (acc.id !== id) return acc;
          const firstKey = acc.fields[0]?.key ?? 'cookie';
          return {
            ...acc,
            configured: true,
            status: 'ok',
            accountLabel,
            lastVerified: '扫码授权成功',
            values: { ...acc.values, [firstKey]: tokenValue },
          };
        })
      );
      notify(`已完成扫码授权：${accountLabel}`);
    },
    [notify]
  );

  // Mounts & Local Media
  const handleAddMount = useCallback(
    (mount: Omit<MountItem, 'id' | 'ok' | 'st'>) => {
      setMounts((prev) => [
        {
          ...mount,
          id: `mnt-${Date.now().toString(36)}`,
          ok: true,
          st: '在线',
        },
        ...prev,
      ]);
      notify(`已新增远程挂载：${mount.name}`);
    },
    [notify]
  );

  const handleTestMount = useCallback(
    (id: string) => {
      const found = mounts.find((m) => m.id === id);
      if (found) notify(`挂载连接测试通过：${found.name} (14ms)`);
    },
    [mounts, notify]
  );

  const handleRemoveMount = useCallback(
    (id: string) => {
      setMounts((prev) => prev.filter((m) => m.id !== id));
      notify('已移除远程挂载');
    },
    [notify]
  );

  const handleAddLocalMedia = useCallback(
    (name: string) => {
      setLocalMedia((prev) => [
        {
          id: `loc-${Date.now().toString(36)}`,
          name,
          path: `Local://Videos/${name}`,
          size: '12.4 GB',
          codec: 'HEVC Main10 · 4K HDR',
          playedAt: '刚刚打开',
        },
        ...prev,
      ]);
    },
    []
  );

  // Favorites, Watch Records & Search History
  const handleToggleFavorite = useCallback(
    (id: string) => {
      const title = TITLES.find((t) => t.id === id);
      const bgm = id.startsWith('bgm-')
        ? BANGUMI_SUBJECTS.find((s) => `bgm-${s.id}` === id)
        : undefined;
      setFavorites((prev) => {
        const next = new Set(prev);
        if (next.has(id)) {
          next.delete(id);
          if (title) notify(`已将《${title.t}》移出片单`);
          else if (bgm) notify(`已取消《${bgm.name_cn}》追番收藏`);
        } else {
          next.add(id);
          if (title) notify(`已将《${title.t}》加入片单`);
          else if (bgm) notify(`已将《${bgm.name_cn}》加入追番收藏`);
        }
        return next;
      });
    },
    [notify]
  );

  const handleDeleteWatchRecord = useCallback(
    (id: string) => {
      setWatchRecords((prev) => prev.filter((r) => r.id !== id));
      notify('已删除观看记录');
    },
    [notify]
  );

  const handleClearWatchRecords = useCallback(() => {
    setWatchRecords([]);
    notify('已清空全部观看记录');
  }, [notify]);

  const handleAddSearchHistory = useCallback((q: string) => {
    const clean = q.trim();
    if (!clean) return;
    setSearchHistory((prev) => [clean, ...prev.filter((x) => x !== clean)].slice(0, 12));
  }, []);

  const handleRemoveSearchHistory = useCallback((q: string) => {
    setSearchHistory((prev) => prev.filter((x) => x !== q));
  }, []);

  const handleClearSearchHistory = useCallback(() => {
    setSearchHistory([]);
    notify('已清空搜索历史');
  }, [notify]);

  // Live TV handlers
  const handleSelectLiveSource = useCallback(
    (id: string) => {
      setActiveLiveSourceId(id);
      const found = liveSources.find((s) => s.id === id);
      if (found) notify(`已切换直播订阅源：${found.name}`);
    },
    [liveSources, notify]
  );

  const handleAddCustomChannel = useCallback(
    (name: string, groupName: string, url: string, protocol: 'HLS' | 'FLV' | 'RTMP') => {
      const num = String(900 + liveChannels.filter((c) => c.isCustom).length + 1);
      const next: LiveChannel = {
        id: `custom-${Date.now().toString(36)}`,
        g: 4,
        groupName,
        no: num,
        name,
        q: '4K',
        protocol,
        now: '自定义直连直播流',
        next: '全天实时信号',
        pct: 0.5,
        bd: 'bd_polar',
        lines: [`直连 ${protocol} · 16 ms`],
        ambientHue: '#1d7aa8',
        isCustom: true,
        streamUrl: url,
      };
      setLiveChannels((prev) => [...prev, next]);
      notify(`已添加自定义直播频道：${name}`);
    },
    [liveChannels, notify]
  );

  const handleImportM3u = useCallback(
    (name: string, url: string) => {
      const id = `live-${Date.now().toString(36)}`;
      setLiveSources((prev) => [
        { id, name, url, channelCount: 64 },
        ...prev,
      ]);
      setActiveLiveSourceId(id);
      notify(`已导入 M3U/TXT 直播订阅：${name}`);
    },
    [notify]
  );

  const handleRemoveCustomChannel = useCallback(
    (id: string) => {
      setLiveChannels((prev) => prev.filter((c) => c.id !== id));
      notify('已删除自建直播频道');
    },
    [notify]
  );

  // Playback prefs & Backup & App Update
  const handleUpdatePlaybackPrefs = useCallback(
    (patch: Partial<PlaybackPrefs>) => {
      setPlaybackPrefs((prev) => ({ ...prev, ...patch }));
      if ('incognitoMode' in patch) {
        notify(patch.incognitoMode ? '已开启无痕播放（不记录观看历史）' : '已关闭无痕播放');
      } else if ('engineName' in patch && patch.engineName) {
        notify(`播放内核已切换为 ${patch.engineName}`);
      } else if ('nativeHdrOutput' in patch) {
        notify(patch.nativeHdrOutput ? '已启用原生 HDR10 直通输出' : '已切换为 SDR 色调映射');
      }
    },
    [notify]
  );

  const handleExportBackupJson = useCallback(() => {
    return serializeBackupPayload({
      schemaVersion: 1,
      exportedAt: new Date().toISOString(),
      appVersion: '0.9.4',
      favorites: Array.from(favorites),
      activeRepoId,
      homeRecommendMode,
      tmdbRegion: tmdbConfig.region,
      watchRecordCount: watchRecords.length,
      incognitoMode: playbackPrefs.incognitoMode,
    });
  }, [favorites, activeRepoId, homeRecommendMode, tmdbConfig.region, watchRecords.length, playbackPrefs.incognitoMode]);

  const handleRestoreBackupJson = useCallback(
    (json: string, overwrite: boolean) => {
      const parsed = parseBackupPayload(json);
      if (!parsed.ok) {
        return { ok: false, message: parsed.error };
      }
      const data = parsed.data;
      setFavorites((prev) =>
        overwrite ? new Set(data.favorites) : new Set([...prev, ...data.favorites])
      );
      if (data.tmdbRegion) {
        setTmdbConfig((prev) => ({ ...prev, region: data.tmdbRegion }));
      }
      setHomeRecommendMode(data.homeRecommendMode);
      setPlaybackPrefs((prev) => ({ ...prev, incognitoMode: data.incognitoMode }));
      notify(overwrite ? '已覆盖恢复本地备份数据' : '已合并恢复本地备份数据');
      return {
        ok: true,
        message: `恢复成功：${data.favorites.length} 部片单、TMDB 区域 ${data.tmdbRegion} (${overwrite ? '覆盖模式' : '保留现有合并'})`,
      };
    },
    [notify]
  );

  const handleCheckAppUpdate = useCallback(() => {
    setAppUpdate((prev) => ({ ...prev, status: 'checking' }));
    window.setTimeout(() => {
      setAppUpdate((prev) => ({
        ...prev,
        status: 'available',
        latestVersion: '0.9.5-beta.2',
        progressPct: 0,
      }));
      notify('发现新版本 v0.9.5-beta.2，支持一键下载并 SHA-256 校验');
    }, 480);
  }, [notify]);

  const handleStartAppDownload = useCallback(() => {
    setAppUpdate((prev) => ({ ...prev, status: 'downloading', progressPct: 18 }));
    window.setTimeout(() => {
      setAppUpdate((prev) => ({ ...prev, progressPct: 64 }));
    }, 380);
    window.setTimeout(() => {
      setAppUpdate((prev) => ({ ...prev, status: 'verifying', progressPct: 100 }));
    }, 760);
    window.setTimeout(() => {
      setAppUpdate((prev) => ({ ...prev, status: 'ready', progressPct: 100 }));
      notify('安装包 SHA-256 校验通过，随时可启动安装');
    }, 1250);
  }, [notify]);

  // Navigation / Overlays / Player
  const handleOpenTmdbDetail = useCallback((title: TitleItem) => {
    setBangumiStack([]);
    setBangumiEntityStack([]);
    setTmdbPersonStack([]);
    setTmdbStack([title]);
  }, []);

  const handleOpenBangumiDetail = useCallback((subject: BangumiSubject) => {
    setTmdbStack([]);
    setTmdbPersonStack([]);
    setBangumiEntityStack([]);
    setBangumiStack([subject]);
  }, []);

  const handleOpenVodDetail = useCallback(
    (title: TitleItem, siteId?: string, fromSearch?: boolean) => {
      setDossierTarget({
        title,
        initialSiteId: siteId,
        fromSearch,
      });
    },
    []
  );

  const handleOpenSearch = useCallback(
    (query: string, anchorTitle?: TitleItem | null) => {
      if (query.trim()) handleAddSearchHistory(query.trim());
      setAggregationTarget({ query, anchorTitle: anchorTitle ?? null });
    },
    [handleAddSearchHistory]
  );

  const handlePlayTitle = useCallback(
    (title: TitleItem, episode?: number, routeLabel?: string) => {
      const ep = episode ?? title.ep ?? 1;
      setDossierTarget(null);
      setAggregationTarget(null);
      setTmdbStack([]);
      setTmdbPersonStack([]);
      setBangumiStack([]);
      setBangumiEntityStack([]);
      setPhonePlayerOrientation('landscape');
      setPlayerTarget({
        mode: 'vod',
        title,
        episode: ep,
        videoOrientation: 'landscape',
      });

      // Record watch history unless incognito mode is active
      if (!playbackPrefs.incognitoMode) {
        const newRec: WatchRecordItem = {
          id: `wr-${title.id}`,
          titleId: title.id,
          title: title.t,
          po: title.po,
          bd: title.w,
          episode: ep,
          totalEpisodes: title.eps,
          progressPct: title.pct ?? 0.35,
          remainingText: title.left ?? '刚刚开始播放',
          siteName: routeLabel ?? title.site,
          watchedAtIso: new Date().toISOString(),
          dayBucket: '今天',
        };
        setWatchRecords((prev) => [newRec, ...prev.filter((r) => r.titleId !== title.id)]);
      }

      if (routeLabel) {
        notify(`已连接 ${routeLabel}`);
      }
    },
    [playbackPrefs.incognitoMode, notify]
  );

  const handlePlayChannel = useCallback((channel: LiveChannel) => {
    setDossierTarget(null);
    setAggregationTarget(null);
    setTmdbStack([]);
    setTmdbPersonStack([]);
    setBangumiStack([]);
    setBangumiEntityStack([]);
    setPhonePlayerOrientation('landscape');
    setPlayerTarget({
      mode: 'live',
      channel,
      videoOrientation: 'landscape',
    });
  }, []);

  const handleNavigateSettingsAccounts = useCallback(() => {
    setDossierTarget(null);
    setAggregationTarget(null);
    setTmdbStack([]);
    setTmdbPersonStack([]);
    setBangumiStack([]);
    setBangumiEntityStack([]);
    if (platform === 'desktop') setReqDeskSettingsTab('accounts');
    else if (platform === 'tv') setReqTvSettingsGroup('06');
    else setReqPhoneMineTab('settings');
  }, [platform]);

  const handleReplaySplash = useCallback(() => {
    setPlayerTarget(null);
    setDossierTarget(null);
    setAggregationTarget(null);
    setTmdbStack([]);
    setTmdbPersonStack([]);
    setBangumiStack([]);
    setBangumiEntityStack([]);
    setRepoModalOpen(false);
    setSpotlightOpen(false);
    setSplashKey((k) => k + 1);
    setSplashVisible(true);
  }, []);

  const sharedState: SharedIrisState = useMemo(
    () => ({
      titles: TITLES,
      bangumiSubjects: BANGUMI_SUBJECTS,
      theme,
      onToggleTheme: handleToggleTheme,
      onSetTheme: handleSetTheme,

      repos,
      activeRepo,
      sites,
      activeSite,
      parsers,
      activeParserId,
      onSelectRepo: handleSelectRepo,
      onImportRepo: handleImportRepo,
      onSelectSite: handleSelectSite,
      onToggleSiteEnabled: handleToggleSiteEnabled,
      onSelectParser: handleSelectParser,
      onBenchmark: handleBenchmark,
      benchmarking,
      onOpenRepoModal: () => setRepoModalOpen(true),

      homeRecommendMode,
      onSetHomeRecommendMode: (mode) => {
        setHomeRecommendMode(mode);
        notify(mode === 'tmdb' ? '已启用 TMDB 放映室首页推荐' : '已关闭首页推荐流');
      },
      tmdbConfig,
      onUpdateTmdbConfig: handleUpdateTmdbConfig,
      onTestTmdbConnection: handleTestTmdbConnection,

      sourcePack,
      onCheckSourcePackUpdate: handleCheckSourcePackUpdate,
      onInstallSourcePack: handleInstallSourcePack,
      onUninstallSourcePack: handleUninstallSourcePack,

      panAccounts,
      onSavePanAccount: handleSavePanAccount,
      onVerifyPanAccount: handleVerifyPanAccount,
      onRemovePanAccount: handleRemovePanAccount,
      onOpenPanQrLogin: (id) => setPanQrProviderId(id),

      mounts,
      onAddMount: handleAddMount,
      onTestMount: handleTestMount,
      onRemoveMount: handleRemoveMount,

      localMedia,
      onAddLocalMedia: handleAddLocalMedia,
      onClearLocalMedia: () => {
        setLocalMedia([]);
        notify('已清空最近本地媒体记录');
      },

      favorites,
      onToggleFavorite: handleToggleFavorite,
      watchRecords,
      onDeleteWatchRecord: handleDeleteWatchRecord,
      onClearWatchRecords: handleClearWatchRecords,
      searchHistory,
      onAddSearchHistory: handleAddSearchHistory,
      onRemoveSearchHistory: handleRemoveSearchHistory,
      onClearSearchHistory: handleClearSearchHistory,

      liveSources,
      activeLiveSourceId,
      onSelectLiveSource: handleSelectLiveSource,
      liveChannels,
      onAddCustomChannel: handleAddCustomChannel,
      onImportM3u: handleImportM3u,
      onRemoveCustomChannel: handleRemoveCustomChannel,

      devices,
      lanOnline,
      lanUrl,
      onToggleLanServer: () => {
        setLanOnline((v) => {
          notify(!v ? '已启动局域网扫码推送服务 (9978)' : '已暂停局域网推送服务');
          return !v;
        });
      },
      onRefreshDevices: () => {
        setDevices((prev) => [...prev]);
        notify(`已扫描局域网，发现 ${devices.length} 台在线终端`);
      },

      playbackPrefs,
      onUpdatePlaybackPrefs: handleUpdatePlaybackPrefs,
      onExportBackupJson: handleExportBackupJson,
      onRestoreBackupJson: handleRestoreBackupJson,

      appUpdate,
      onCheckAppUpdate: handleCheckAppUpdate,
      onStartAppDownload: handleStartAppDownload,
      onUpdateAppChannelUrl: (url) => {
        setAppUpdate((prev) => ({ ...prev, updateUrl: url }));
        notify('已更新检查更新通道地址');
      },

      onOpenTmdbDetail: handleOpenTmdbDetail,
      onOpenBangumiDetail: handleOpenBangumiDetail,
      onOpenVodDetail: handleOpenVodDetail,
      onOpenSearch: handleOpenSearch,
      onPlayTitle: handlePlayTitle,
      onPlayChannel: handlePlayChannel,
      onOpenSpotlight: () => setSpotlightOpen(true),
      onNavigateSettingsAccounts: handleNavigateSettingsAccounts,
      onNotify: notify,
    }),
    [
      theme,
      handleToggleTheme,
      handleSetTheme,
      repos,
      activeRepo,
      sites,
      activeSite,
      parsers,
      activeParserId,
      handleSelectRepo,
      handleImportRepo,
      handleSelectSite,
      handleToggleSiteEnabled,
      handleSelectParser,
      handleBenchmark,
      benchmarking,
      homeRecommendMode,
      tmdbConfig,
      handleUpdateTmdbConfig,
      handleTestTmdbConnection,
      sourcePack,
      handleCheckSourcePackUpdate,
      handleInstallSourcePack,
      handleUninstallSourcePack,
      panAccounts,
      handleSavePanAccount,
      handleVerifyPanAccount,
      handleRemovePanAccount,
      mounts,
      handleAddMount,
      handleTestMount,
      handleRemoveMount,
      localMedia,
      handleAddLocalMedia,
      favorites,
      handleToggleFavorite,
      watchRecords,
      handleDeleteWatchRecord,
      handleClearWatchRecords,
      searchHistory,
      handleAddSearchHistory,
      handleRemoveSearchHistory,
      handleClearSearchHistory,
      liveSources,
      activeLiveSourceId,
      handleSelectLiveSource,
      liveChannels,
      handleAddCustomChannel,
      handleImportM3u,
      handleRemoveCustomChannel,
      devices,
      lanOnline,
      lanUrl,
      playbackPrefs,
      handleUpdatePlaybackPrefs,
      handleExportBackupJson,
      handleRestoreBackupJson,
      appUpdate,
      handleCheckAppUpdate,
      handleStartAppDownload,
      handleOpenTmdbDetail,
      handleOpenBangumiDetail,
      handleOpenVodDetail,
      handleOpenSearch,
      handlePlayTitle,
      handlePlayChannel,
      handleNavigateSettingsAccounts,
      notify,
    ]
  );

  const activeTmdbTitle = tmdbStack[tmdbStack.length - 1] ?? null;
  const activeTmdbPerson = tmdbPersonStack[tmdbPersonStack.length - 1] ?? null;
  const activeBangumiSubject = bangumiStack[bangumiStack.length - 1] ?? null;
  const activeBangumiEntity = bangumiEntityStack[bangumiEntityStack.length - 1] ?? null;
  const activePanQrProvider = useMemo(
    () => (panQrProviderId ? panAccounts.find((a) => a.id === panQrProviderId) ?? null : null),
    [panQrProviderId, panAccounts]
  );

  const isPhoneLandscapePlayer =
    platform === 'phone' && Boolean(playerTarget) && phonePlayerOrientation === 'landscape';
  const spec = isPhoneLandscapePlayer
    ? { w: 852, h: 393, radius: '34px' }
    : FRAME_SPECS[platform];
  const scale = computeStageScale(
    stageSize.w,
    stageSize.h,
    spec.w,
    spec.h,
    fillMode,
    platform === 'phone' && !isPhoneLandscapePlayer ? 32 : 44,
    24
  );

  return (
    <div
      className={`relative flex h-screen w-screen flex-col overflow-hidden bg-[var(--canvas-bg)] text-[var(--ink-1)] transition-colors duration-300 ${
        slowMotion ? 'slow-motion' : ''
      }`}
    >
      {/* Clean Architectural Studio Drafting Grid Stage */}
      <div
        aria-hidden="true"
        className="studio-drafting-grid pointer-events-none absolute inset-0 opacity-55 dark:opacity-35"
      />

      {/* Top Architectural Prototype Switcher Bar */}
      <StageBar
        platform={platform}
        onPlatformChange={(p) => {
          setPlatform(p);
          setDossierTarget(null);
          setAggregationTarget(null);
          setTmdbStack([]);
          setTmdbPersonStack([]);
          setBangumiStack([]);
          setBangumiEntityStack([]);
          setRepoModalOpen(false);
        }}
        theme={theme}
        onToggleTheme={handleToggleTheme}
        slowMotion={slowMotion}
        onToggleSlowMotion={() => setSlowMotion((v) => !v)}
        fillMode={fillMode}
        onToggleFillMode={() => setFillMode((v) => !v)}
        onReplaySplash={handleReplaySplash}
        playerOpen={Boolean(playerTarget)}
        onQuickPlay={() => {
          if (playerTarget) {
            setPlayerTarget(null);
          } else {
            handlePlayTitle(TITLES[0], TITLES[0].ep ?? 8);
          }
        }}
      />

      {/* Scaled Precision Device Frame Stage */}
      <div
        ref={stageRef}
        className="relative flex flex-1 items-center justify-center overflow-hidden p-3"
      >
        <div
          style={{
            width: spec.w * scale,
            height: spec.h * scale,
          }}
          className="relative flex items-center justify-center transition-[width,height] duration-300"
        >
          <div
            style={{
              width: spec.w,
              height: spec.h,
              borderRadius: spec.radius,
              transform: `scale(${scale}) translateZ(0)`,
              transformOrigin: 'center center',
              boxShadow:
                theme === 'dark'
                  ? '0 40px 104px -20px rgba(0,0,0,0.92), 0 0 0 1px rgba(244,243,238,0.14)'
                  : '0 32px 84px -22px rgba(18,18,16,0.20), 0 0 0 1px rgba(18,18,16,0.14)',
            }}
            className="relative shrink-0 overflow-hidden bg-[var(--app-bg)] transition-[width,height,border-radius,transform,box-shadow] duration-500 ease-[cubic-bezier(0.16,1,0.3,1)]"
          >
            <motion.div
              key={platform}
              initial={{ opacity: 0.01 }}
              animate={{ opacity: 1 }}
              transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
              className="h-full w-full"
            >
              {platform === 'tv' && (
                <TVApp
                  state={sharedState}
                  requestedSettingsGroup={reqTvSettingsGroup}
                  onClearRequestedSettingsGroup={() => setReqTvSettingsGroup(null)}
                  requestedBangumiTag={requestedBangumiTag}
                  onClearRequestedBangumiTag={() => setRequestedBangumiTag(null)}
                />
              )}

              {platform === 'phone' && (
                <PhoneApp
                  state={sharedState}
                  requestedMineTab={reqPhoneMineTab}
                  onClearRequestedMineTab={() => setReqPhoneMineTab(null)}
                  requestedBangumiTag={requestedBangumiTag}
                  onClearRequestedBangumiTag={() => setRequestedBangumiTag(null)}
                />
              )}

              {platform === 'desktop' && (
                <DesktopApp
                  state={sharedState}
                  requestedSettingsSubTab={reqDeskSettingsTab}
                  onClearRequestedSettingsSubTab={() => setReqDeskSettingsTab(null)}
                  requestedBangumiTag={requestedBangumiTag}
                  onClearRequestedBangumiTag={() => setRequestedBangumiTag(null)}
                />
              )}
            </motion.div>

            {/* Full 1:1 TMDB Dossier Page with Navigation Stack */}
            <AnimatePresence>
              {activeTmdbTitle && (
                <TmdbDetailPage
                  title={activeTmdbTitle}
                  allTitles={TITLES}
                  platform={platform}
                  theme={theme}
                  favorite={favorites.has(activeTmdbTitle.id)}
                  canGoPrevInStack={tmdbStack.length > 1}
                  onBackStack={() => setTmdbStack((prev) => prev.slice(0, -1))}
                  onClose={() => {
                    setTmdbPersonStack([]);
                    setTmdbStack([]);
                  }}
                  onToggleFavorite={handleToggleFavorite}
                  onSearchSources={(query, anchorTitle) => {
                    handleOpenSearch(query, anchorTitle);
                  }}
                  onOpenRecommendation={(next) => setTmdbStack((prev) => [...prev, next])}
                  onOpenPerson={(personName) =>
                    setTmdbPersonStack((prev) => [...prev, personName])
                  }
                  onPlayTrailer={(t) => handlePlayTitle(t, 1, 'TMDB 官方预告片')}
                />
              )}
            </AnimatePresence>

            {/* TMDB Person (Actor / Director / Crew) Detail Page */}
            <AnimatePresence>
              {activeTmdbPerson && (
                <TmdbPersonDetailPage
                  personName={activeTmdbPerson}
                  allTitles={TITLES}
                  platform={platform}
                  theme={theme}
                  onBack={() => setTmdbPersonStack((prev) => prev.slice(0, -1))}
                  onCloseAll={() => {
                    setTmdbPersonStack([]);
                    setTmdbStack([]);
                  }}
                  onOpenTitle={(nextTitle) => {
                    setTmdbPersonStack([]);
                    setTmdbStack((prev) => [...prev, nextTitle]);
                  }}
                  onSearchSources={(query) => handleOpenSearch(query, null)}
                />
              )}
            </AnimatePresence>

            {/* Full Bangumi Anime Detail Dossier with Navigation Stack */}
            <AnimatePresence>
              {activeBangumiSubject && (
                <BangumiDetailPage
                  subject={activeBangumiSubject}
                  allSubjects={BANGUMI_SUBJECTS}
                  platform={platform}
                  theme={theme}
                  favorite={favorites.has(`bgm-${activeBangumiSubject.id}`)}
                  canGoPrevInStack={bangumiStack.length > 1}
                  onBackStack={() => setBangumiStack((prev) => prev.slice(0, -1))}
                  onClose={() => {
                    setBangumiEntityStack([]);
                    setBangumiStack([]);
                  }}
                  onToggleFavorite={handleToggleFavorite}
                  onSearchSources={(query, anchorTitle) => {
                    handleOpenSearch(query, anchorTitle);
                  }}
                  onOpenRelatedSubject={(next) => setBangumiStack((prev) => [...prev, next])}
                  onOpenEntity={(entity) =>
                    setBangumiEntityStack((prev) => [...prev, entity])
                  }
                  onSelectTagFilter={(tag) => {
                    setBangumiEntityStack([]);
                    setBangumiStack([]);
                    setRequestedBangumiTag(tag);
                    notify(`已筛选 Bangumi 标签：${tag}`);
                  }}
                />
              )}
            </AnimatePresence>

            {/* Bangumi Entity (CV / Staff / Character) Detail Page */}
            <AnimatePresence>
              {activeBangumiEntity && (
                <BangumiEntityDetailPage
                  target={activeBangumiEntity}
                  allSubjects={BANGUMI_SUBJECTS}
                  platform={platform}
                  theme={theme}
                  onBack={() => setBangumiEntityStack((prev) => prev.slice(0, -1))}
                  onCloseAll={() => {
                    setBangumiEntityStack([]);
                    setBangumiStack([]);
                  }}
                  onOpenSubject={(nextSubj) => {
                    setBangumiEntityStack([]);
                    setBangumiStack((prev) => [...prev, nextSubj]);
                  }}
                  onOpenEntity={(nextEntity) =>
                    setBangumiEntityStack((prev) => [...prev, nextEntity])
                  }
                />
              )}
            </AnimatePresence>

            {/* Full-Bleed Multi-Site Concurrent Aggregation Search Results Page */}
            <MultiSiteSearchPage
              target={aggregationTarget}
              platform={platform}
              titles={TITLES}
              sites={sites}
              searchHistory={searchHistory}
              onAddHistory={handleAddSearchHistory}
              onRemoveHistory={handleRemoveSearchHistory}
              onClearHistory={handleClearSearchHistory}
              onSelectResult={(result) =>
                setDossierTarget({
                  title: result.title,
                  initialSiteId: result.siteId,
                  initialSiteName: result.siteName,
                  fromSearch: true,
                })
              }
              onClose={() => setAggregationTarget(null)}
            />

            {/* Dedicated Full-Page VOD Title Detail, Pan Notice Banner, Route Probe & Episode Selector */}
            <AnimatePresence>
              {dossierTarget && (
                <TitleDetailPage
                  target={dossierTarget}
                  platform={platform}
                  sites={sites}
                  panAccounts={panAccounts}
                  favorite={favorites.has(dossierTarget.title.id)}
                  onToggleFavorite={handleToggleFavorite}
                  onPlay={handlePlayTitle}
                  onCast={(title, devName) => notify(`已将《${title.t}》推送至 ${devName}`)}
                  onOpenMultiSite={(t) => handleOpenSearch(t.t, t)}
                  onOpenPanSettings={handleNavigateSettingsAccounts}
                  onNotify={notify}
                  onClose={() => setDossierTarget(null)}
                />
              )}
            </AnimatePresence>

            {/* Irisoptic Optical-Prism Boot / Resource Preload Splash Screen (<= 3s) */}
            <AnimatePresence>
              {splashVisible && (
                <SplashScreen
                  key={`splash-${splashKey}`}
                  platform={platform}
                  theme={theme}
                  assetUrls={HOME_PRELOAD_ASSETS}
                  onComplete={() => setSplashVisible(false)}
                />
              )}
            </AnimatePresence>

            {/* Platform-Specific Source Modal / TV Drawer / Mobile Sheet */}
            <RepoSiteOverlay
              open={repoModalOpen}
              platform={platform}
              repos={repos}
              activeRepoId={activeRepoId}
              sites={sites}
              parsers={parsers}
              activeParserId={activeParserId}
              sourcePack={sourcePack}
              lanUrl={lanUrl}
              onSelectRepo={handleSelectRepo}
              onImportRepo={handleImportRepo}
              onSelectSite={handleSelectSite}
              onToggleSiteEnabled={handleToggleSiteEnabled}
              onSelectParser={handleSelectParser}
              onBenchmark={handleBenchmark}
              benchmarking={benchmarking}
              onClose={() => setRepoModalOpen(false)}
            />

            {/* Desktop Spotlight (Ctrl+K) */}
            <SpotlightOverlay
              open={spotlightOpen}
              titles={TITLES}
              onPlay={(title) => handlePlayTitle(title, title.ep ?? 1)}
              onInspect={(title) => handleOpenTmdbDetail(title)}
              onSubmitKeyword={(q) => handleOpenSearch(q, null)}
              onClose={() => setSpotlightOpen(false)}
            />

            {/* Cloud Pan Account QR Scan Login Modal */}
            <PanQrLoginModal
              provider={activePanQrProvider}
              onSuccess={handlePanQrSuccess}
              onClose={() => setPanQrProviderId(null)}
            />

            {/* Reference Monitor Cinema Player */}
            <AnimatePresence>
              {playerTarget && (
                <AvantGardePlayer
                  target={playerTarget}
                  platform={platform}
                  favorite={playerTarget.title ? favorites.has(playerTarget.title.id) : false}
                  incognitoMode={playbackPrefs.incognitoMode}
                  nativeHdrOutput={playbackPrefs.nativeHdrOutput}
                  onToggleNativeHdr={() =>
                    handleUpdatePlaybackPrefs({ nativeHdrOutput: !playbackPrefs.nativeHdrOutput })
                  }
                  onToggleFavorite={handleToggleFavorite}
                  onPhoneOrientationChange={setPhonePlayerOrientation}
                  onClose={() => {
                    setPlayerTarget(null);
                    setPhonePlayerOrientation('landscape');
                  }}
                  onEpisodeChange={(ep) =>
                    setPlayerTarget((prev) => (prev ? { ...prev, episode: ep } : prev))
                  }
                  onNotify={notify}
                />
              )}
            </AnimatePresence>

            {/* Optical Glass Toast inside Device */}
            <AnimatePresence>
              {toast && (
                <motion.div
                  key={toast}
                  initial={{ opacity: 0, y: 10, scale: 0.96 }}
                  animate={{ opacity: 1, y: 0, scale: 1 }}
                  exit={{ opacity: 0, y: 6, scale: 0.96 }}
                  transition={{ duration: 0.18, ease: [0.16, 1, 0.3, 1] }}
                  role="status"
                  className={`surface-player-dock pointer-events-none absolute left-1/2 z-[70] flex -translate-x-1/2 items-center gap-2.5 whitespace-nowrap rounded-full px-4 py-2 text-[12px] font-medium text-[#f5f7fc] ${
                    playerTarget
                      ? isPhoneLandscapePlayer
                        ? 'top-14'
                        : 'bottom-24'
                      : platform === 'phone'
                        ? 'bottom-22'
                        : 'bottom-6'
                  }`}
                >
                  <span className="prism-underline h-2 w-2 shrink-0 rounded-full" />
                  <span>{toast}</span>
                </motion.div>
              )}
            </AnimatePresence>
          </div>
        </div>
      </div>
    </div>
  );
}
