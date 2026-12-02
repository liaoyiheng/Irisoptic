export type PlatformId =
  | 'tv'
  | 'desktop'
  | 'tablet-land'
  | 'tablet-port'
  | 'phone-port'
  | 'phone-land';

export type ThemeMode = 'dark' | 'light';
export type GlassMode = 'clear' | 'tinted';
export type AccentId = 'crimson' | 'prism' | 'aurora';
export type MotionSpeed = 'normal' | 'slow' | 'reduced';
export type EngineeringState =
  | 'normal'
  | 'loading'
  | 'buffering'
  | 'empty'
  | 'error'
  | 'pan-expired';

export type NavTab =
  | 'home'
  | 'catalog'
  | 'live'
  | 'search'
  | 'library'
  | 'records'
  | 'connect'
  | 'settings';

export type RecommendSource = 'douban' | 'site' | 'off';
export type CatalogSort = 'default' | 'latest' | 'rating' | 'title';
export type PlayerEngine = 'exoplayer' | 'libmpv';
export type AspectMode = 'original' | 'cinema239' | 'fill' | '16:9' | '4:3';
export type PanAuthStatus = 'unlinked' | 'valid' | 'checking' | 'pending' | 'expired';
export type PanProviderId =
  | 'quark'
  | 'uc'
  | 'aliyun'
  | 'baidu'
  | 'p115'
  | 'p189'
  | 'p123'
  | 'p139'
  | 'xunlei';

export type SiteSearchStatus = 'idle' | 'loading' | 'done' | 'empty' | 'error';
export type LineHealthStatus = 'ok' | 'slow' | 'failed';

export interface EpisodeItem {
  index: number;
  label: string;
  durationSec: number;
  title?: string;
}

export interface PlayLine {
  id: string;
  name: string;
  sourceTag: string;
  quality: string;
  latencyMs: number;
  health: LineHealthStatus;
  requiresPan?: PanProviderId;
  episodes: EpisodeItem[];
}

export interface SearchSiteMatch {
  siteId: string;
  siteName: string;
  titleId: string;
  note: string;
  latencyMs: number;
  quality: string;
  hasPan?: PanProviderId;
}

export interface TitleItem {
  id: string;
  title: string;
  originalTitle?: string;
  category: '剧集' | '电影' | '纪录片' | '动漫' | '音乐';
  year: number;
  region: string;
  rating?: string;
  quality: string;
  durationLabel: string;
  synopsis?: string;
  director?: string;
  cast?: string[];
  updateNote: string;
  poster: string;
  wide: string;
  backdrop: string;
  ambientColor: string;
  siteId: string;
  siteName: string;
  lines: PlayLine[];
  crossSiteMatches: SearchSiteMatch[];
  progressPct?: number;
  currentEpisode?: number;
  isPanSource?: PanProviderId;
}

export interface RepoItem {
  id: string;
  name: string;
  url: string;
  line: string;
  siteCount: number;
  liveCount: number;
  latencyMs: number;
  updatedAt: string;
  builtin?: boolean;
}

export interface RepoImportPreview {
  url: string;
  name: string;
  line: string;
  siteCount: number;
  liveCount: number;
  latencyMs: number;
  protocolSummary: string;
  valid: boolean;
  error?: string;
}

export interface SiteItem {
  id: string;
  name: string;
  protocol: 'CMS JSON' | 'Spider JS' | 'Type4 HTTP' | 'IrisNative' | '网盘索引';
  latencyMs: number;
  status: 'ok' | 'slow' | 'error';
  enabled: boolean;
  searchable: boolean;
  active: boolean;
}

export interface LiveChannel {
  id: string;
  no: string;
  group: string;
  name: string;
  quality: string;
  nowProgram: string;
  nowTime: string;
  nextProgram: string;
  nextTime: string;
  progressPct: number;
  preview: string;
  lines: string[];
  custom?: boolean;
  url?: string;
}

export interface PanAccount {
  id: PanProviderId;
  name: string;
  supportsQr: boolean;
  status: PanAuthStatus;
  accountLabel?: string;
  lastChecked: string;
  tempCacheMb: number;
  note?: string;
}

export interface MountItem {
  id: string;
  name: string;
  protocol: 'WebDAV' | 'AList' | 'SMB';
  endpoint: string;
  itemCount: number;
  status: 'ok' | 'checking' | 'error';
  latencyMs?: number;
}

export interface LocalMediaItem {
  id: string;
  name: string;
  folder: string;
  sizeLabel: string;
  durationLabel: string;
  codec: string;
  hasSub: boolean;
  preview: string;
}

export interface SourcePackItem {
  id: string;
  name: string;
  version: string;
  latestVersion: string;
  status: 'installed' | 'update-available' | 'updating';
  sitesCount: number;
  updatedAt: string;
}

export interface HistoryEntry {
  titleId: string;
  episodeIndex: number;
  positionSec: number;
  durationSec: number;
  lineId: string;
  siteName: string;
  watchedAt: string;
}

export interface DlnaDevice {
  id: string;
  name: string;
  kind: 'tv' | 'speaker' | 'desktop' | 'phone';
  ip: string;
  status: 'ready' | 'casting' | 'offline';
}

export interface PlayerPreferences {
  engine: PlayerEngine;
  preferSoftwareDecode: boolean;
  autoSkipIntroOutro: boolean;
  autoFailover: boolean;
  autoPipBackground: boolean;
  danmakuDefaultOn: boolean;
  danmakuOpacity: number;
  danmakuDensity: number;
  danmakuSpeed: number;
  subtitleDelaySec: number;
  aspect: AspectMode;
  speed: number;
  resolution: string;
  audioTrack: string;
  subtitleTrack: string;
  externalSubName?: string;
  brightness: number;
  contrast: number;
  saturation: number;
  introSec: number;
  outroSec: number;
  nativeHdrDesktop: boolean;
}

export type PlayerSettings = PlayerPreferences;

export interface PlayerSession {
  kind: 'vod' | 'live' | 'local';
  titleId?: string;
  liveId?: string;
  localId?: string;
  title: string;
  subtitle: string;
  poster: string;
  backdrop: string;
  lineId: string;
  lineName: string;
  siteName: string;
  episodeIndex: number;
  currentSec: number;
  durationSec: number;
  playing: boolean;
  bufferedPct: number;
  errorState?: string | null;
  requiresPan?: PanProviderId | null;
  pipMode: boolean;
  pipStyle: 'compact' | 'cover' | 'danmaku' | 'queue';
}

export interface PendingPanResume {
  kind: 'play' | 'detail';
  titleId: string;
  lineId?: string;
  episodeIndex?: number;
}

export interface QrLoginSession {
  providerId: PanProviderId;
  providerName: string;
  stage: 'waiting' | 'scanned' | 'success' | 'expired';
  codeToken: string;
  resumeAction?: PendingPanResume;
}

export interface AppUpdateState {
  currentVersion: string;
  latestVersion: string;
  status: 'idle' | 'checking' | 'available' | 'downloading' | 'ready';
  progressPct: number;
  mandatory: boolean;
  notes: string[];
}

export type UpdateState = AppUpdateState;

export interface SearchSiteTask {
  siteId: string;
  siteName: string;
  status: SiteSearchStatus;
  latencyMs?: number;
  results: TitleItem[];
  errorMsg?: string;
}

export type ContextMenuState = {
  x: number;
  y: number;
  title: TitleItem;
} | null;

export interface SanitizedBackupPayload {
  schemaVersion: number;
  exportedAt: string;
  sanitizedNote: string;
  preferences: {
    theme: ThemeMode;
    glassMode: GlassMode;
    accent: AccentId;
    recommendSource: RecommendSource;
    playerPrefs: PlayerPreferences;
  };
  repos: RepoItem[];
  favorites: string[];
  history: HistoryEntry[];
  mounts: Array<Omit<MountItem, 'status'>>;
  customLiveChannels: LiveChannel[];
  panAccountLabels: Array<{ id: PanProviderId; name: string; accountLabel?: string }>;
}
