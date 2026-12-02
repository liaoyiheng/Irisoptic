import {
  AccentId,
  GlassMode,
  HistoryEntry,
  LiveChannel,
  LocalMediaItem,
  MountItem,
  PanAccount,
  PanProviderId,
  PlayerPreferences,
  PlayerSession,
  PlayLine,
  RecommendSource,
  RepoImportPreview,
  RepoItem,
  SanitizedBackupPayload,
  ThemeMode,
  TitleItem,
} from '../types/iris';

export function makeQrToken(providerId: PanProviderId): string {
  return `IRIS-${providerId.toUpperCase()}-${Math.floor(1000 + Math.random() * 9000)}`;
}

export function buildRepoPreview(url: string): RepoImportPreview {
  const trimmed = url.trim();
  if (!trimmed || (!trimmed.startsWith('http://') && !trimmed.startsWith('https://'))) {
    return {
      url: trimmed,
      name: '无法解析仓库地址',
      line: '未连接',
      siteCount: 0,
      liveCount: 0,
      latencyMs: 0,
      protocolSummary: '需以 http:// 或 https:// 开头',
      valid: false,
      error: '请输入有效的 HTTP 或 HTTPS 多仓订阅地址',
    };
  }
  const slug = trimmed.split('/').pop()?.replace(/\.json$/i, '') || '自定义扩展仓';
  return {
    url: trimmed,
    name: `订阅仓 · ${slug}`,
    line: '自动优选节点',
    siteCount: 6,
    liveCount: 4,
    latencyMs: 48,
    protocolSummary: 'CMS JSON 3 · Spider JS 2 · 网盘索引 1',
    valid: true,
  };
}

export function matchSiteTitles(catalog: TitleItem[], siteId: string, qLower: string): TitleItem[] {
  return catalog.filter((item) => {
    const belongs = item.siteId === siteId || item.crossSiteMatches.some((m) => m.siteId === siteId);
    if (!belongs) return false;
    return (
      item.title.toLowerCase().includes(qLower) ||
      (item.originalTitle?.toLowerCase().includes(qLower) ?? false) ||
      item.category.toLowerCase().includes(qLower) ||
      (item.director?.toLowerCase().includes(qLower) ?? false) ||
      (item.cast?.some((c) => c.toLowerCase().includes(qLower)) ?? false) ||
      item.quality.toLowerCase().includes(qLower)
    );
  });
}

export function isLineUsable(line: PlayLine, panAccounts: PanAccount[]): boolean {
  if (line.health === 'failed') return false;
  if (!line.requiresPan) return true;
  return panAccounts.find((p) => p.id === line.requiresPan)?.status === 'valid';
}

export function buildVodSession(
  title: TitleItem,
  line: PlayLine,
  episodeIndex: number,
  history: HistoryEntry[],
  errorState: string | null = null,
): PlayerSession {
  const ep = line.episodes.find((e) => e.index === episodeIndex) ?? line.episodes[0];
  const epIdx = ep?.index ?? 1;
  const durationSec = ep?.durationSec ?? 2700;
  const existing = history.find((h) => h.titleId === title.id && h.episodeIndex === epIdx);
  return {
    kind: 'vod',
    titleId: title.id,
    title: title.title,
    subtitle: `${ep?.label ?? '正片'}${ep?.title ? ` · ${ep.title}` : ''} · ${line.quality}`,
    poster: title.poster,
    backdrop: title.backdrop,
    lineId: line.id,
    lineName: line.name,
    siteName: title.siteName,
    episodeIndex: epIdx,
    currentSec: errorState ? 0 : (existing?.positionSec ?? 0),
    durationSec,
    playing: !errorState,
    bufferedPct: errorState ? 0 : 36,
    errorState,
    requiresPan: null,
    pipMode: false,
    pipStyle: 'compact',
  };
}

export function buildLiveSession(channel: LiveChannel, lineIndex: number): PlayerSession {
  const lineName = channel.lines[lineIndex] ?? channel.lines[0] ?? '默认直播源';
  return {
    kind: 'live',
    liveId: channel.id,
    title: `${channel.no} · ${channel.name}`,
    subtitle: `正在播出：${channel.nowProgram}`,
    poster: channel.preview,
    backdrop: channel.preview,
    lineId: `live-line-${lineIndex}`,
    lineName,
    siteName: channel.group,
    episodeIndex: 1,
    currentSec: 0,
    durationSec: 3600,
    playing: true,
    bufferedPct: 100,
    errorState: null,
    requiresPan: null,
    pipMode: false,
    pipStyle: 'compact',
  };
}

export function buildLocalSession(file: LocalMediaItem): PlayerSession {
  return {
    kind: 'local',
    localId: file.id,
    title: file.name,
    subtitle: `${file.codec} · ${file.sizeLabel}`,
    poster: file.preview,
    backdrop: file.preview,
    lineId: 'local-direct',
    lineName: '本地直读',
    siteName: '本地文件',
    episodeIndex: 1,
    currentSec: 0,
    durationSec: 5400,
    playing: true,
    bufferedPct: 100,
    errorState: null,
    requiresPan: null,
    pipMode: false,
    pipStyle: 'compact',
  };
}

export function buildSanitizedBackupJson(args: {
  theme: ThemeMode;
  glassMode: GlassMode;
  accent: AccentId;
  recommendSource: RecommendSource;
  playerPrefs: PlayerPreferences;
  repos: RepoItem[];
  favorites: string[];
  history: HistoryEntry[];
  mounts: MountItem[];
  liveChannels: LiveChannel[];
  panAccounts: PanAccount[];
}): string {
  const payload: SanitizedBackupPayload = {
    schemaVersion: 2,
    exportedAt: new Date().toISOString(),
    sanitizedNote: '已自动剥离网盘 Cookie、Token、WebDAV 密码等敏感凭据',
    preferences: {
      theme: args.theme,
      glassMode: args.glassMode,
      accent: args.accent,
      recommendSource: args.recommendSource,
      playerPrefs: args.playerPrefs,
    },
    repos: args.repos,
    favorites: args.favorites,
    history: args.history,
    mounts: args.mounts.map(({ status: _s, ...rest }) => rest),
    customLiveChannels: args.liveChannels.filter((c) => c.custom),
    panAccountLabels: args.panAccounts.map((p) => ({
      id: p.id,
      name: p.name,
      accountLabel: p.accountLabel,
    })),
  };
  return JSON.stringify(payload, null, 2);
}

export function parseBackupPayload(jsonText: string): {
  ok: boolean;
  message: string;
  data?: Partial<SanitizedBackupPayload>;
} {
  try {
    const parsed = JSON.parse(jsonText) as Partial<SanitizedBackupPayload>;
    if (!parsed || typeof parsed.schemaVersion !== 'number') {
      return { ok: false, message: '备份格式不正确，缺少 schemaVersion' };
    }
    return {
      ok: true,
      message: '备份恢复成功（网盘授权需重新扫码校验）',
      data: parsed,
    };
  } catch {
    return { ok: false, message: 'JSON 解析失败，请检查文件内容' };
  }
}
