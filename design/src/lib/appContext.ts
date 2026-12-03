import type {
  AppUpdateState,
  DeviceItem,
  LiveChannel,
  LiveSourceItem,
  LocalMediaItem,
  MountItem,
  ParserItem,
  PlaybackPrefs,
  RepoItem,
  SourcePackState,
  TmdbConfigState,
} from '../data/catalog';
import type {
  PanAccountState,
  PanProviderId,
  SiteItem,
  TitleItem,
  WatchRecordItem,
} from './tvboxLogic';
import type { BangumiSubject } from './bangumiLogic';
import type { ThemeMode } from '../components/StageBar';

export interface SharedIrisState {
  titles: TitleItem[];
  bangumiSubjects: BangumiSubject[];
  theme: ThemeMode;
  onToggleTheme: () => void;
  onSetTheme: (next: ThemeMode) => void;

  // Multi-repo, sites & parsers
  repos: RepoItem[];
  activeRepo: RepoItem;
  sites: SiteItem[];
  activeSite: SiteItem;
  parsers: ParserItem[];
  activeParserId: string;
  onSelectRepo: (id: string) => void;
  onImportRepo: (name: string, url: string) => void;
  onSelectSite: (id: string) => void;
  onToggleSiteEnabled: (id: string) => void;
  onSelectParser: (id: string) => void;
  onBenchmark: () => void;
  benchmarking: boolean;
  onOpenRepoModal: () => void;

  // TMDB Home & Config
  homeRecommendMode: 'tmdb' | 'off';
  onSetHomeRecommendMode: (mode: 'tmdb' | 'off') => void;
  tmdbConfig: TmdbConfigState;
  onUpdateTmdbConfig: (next: Partial<TmdbConfigState>) => void;
  onTestTmdbConnection: () => void;

  // Source Pack & 9 Pan Accounts & Credentials
  sourcePack: SourcePackState;
  onCheckSourcePackUpdate: () => void;
  onInstallSourcePack: (manifestUrl: string) => void;
  onUninstallSourcePack: () => void;

  panAccounts: PanAccountState[];
  onSavePanAccount: (id: PanProviderId, values: Record<string, string>) => void;
  onVerifyPanAccount: (id: PanProviderId) => void;
  onRemovePanAccount: (id: PanProviderId) => void;
  onOpenPanQrLogin: (id: PanProviderId) => void;

  mounts: MountItem[];
  onAddMount: (mount: Omit<MountItem, 'id' | 'ok' | 'st'>) => void;
  onTestMount: (id: string) => void;
  onRemoveMount: (id: string) => void;

  localMedia: LocalMediaItem[];
  onAddLocalMedia: (name: string) => void;
  onClearLocalMedia: () => void;

  // Favorites, Watch Records & Search History
  favorites: Set<string>;
  onToggleFavorite: (id: string) => void;
  watchRecords: WatchRecordItem[];
  onDeleteWatchRecord: (id: string) => void;
  onClearWatchRecords: () => void;
  searchHistory: string[];
  onAddSearchHistory: (q: string) => void;
  onRemoveSearchHistory: (q: string) => void;
  onClearSearchHistory: () => void;

  // Live TV
  liveSources: LiveSourceItem[];
  activeLiveSourceId: string;
  onSelectLiveSource: (id: string) => void;
  liveChannels: LiveChannel[];
  onAddCustomChannel: (name: string, groupName: string, url: string, protocol: 'HLS' | 'FLV' | 'RTMP') => void;
  onImportM3u: (name: string, url: string) => void;
  onRemoveCustomChannel: (id: string) => void;

  // Devices & LAN Server
  devices: DeviceItem[];
  lanOnline: boolean;
  lanUrl: string;
  onToggleLanServer: () => void;
  onRefreshDevices: () => void;

  // Playback prefs & Backup & App Update
  playbackPrefs: PlaybackPrefs;
  onUpdatePlaybackPrefs: (patch: Partial<PlaybackPrefs>) => void;
  onExportBackupJson: () => string;
  onRestoreBackupJson: (json: string, overwrite: boolean) => { ok: boolean; message: string };

  appUpdate: AppUpdateState;
  onCheckAppUpdate: () => void;
  onStartAppDownload: () => void;
  onUpdateAppChannelUrl: (url: string) => void;

  // Navigation / Overlays / Player
  onOpenTmdbDetail: (title: TitleItem) => void;
  onOpenBangumiDetail: (subject: BangumiSubject) => void;
  onOpenVodDetail: (title: TitleItem, siteId?: string, fromSearch?: boolean) => void;
  onOpenSearch: (query: string, anchorTitle?: TitleItem | null) => void;
  onPlayTitle: (title: TitleItem, episode?: number, routeLabel?: string) => void;
  onPlayChannel: (channel: LiveChannel) => void;
  onOpenSpotlight: () => void;
  onNavigateSettingsAccounts?: () => void;
  onNotify: (msg: string) => void;
}
