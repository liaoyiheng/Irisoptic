export type LivePlatformId =
  | 'bilibili'
  | 'huya'
  | 'douyu'
  | 'douyin'
  | 'twitch'
  | 'youtube';

export interface LiveStreamRoom {
  id: string;
  platform: LivePlatformId;
  platformLabel: string;
  region: 'domestic' | 'global';
  roomId: string;
  title: string;
  streamerName: string;
  category: string;
  /** Key from ART_URL for deterministic high-res 16:9 prototype thumbnails */
  cover: string;
  viewerCount: number;
  isLive: boolean;
}

/**
 * Platform-agnostic network live stream rooms prepared for future domestic
 * (B站 / 虎牙 / 斗鱼 / 抖音) and international (Twitch / YouTube Live) adapters.
 * Home renders a restrained single-row highlight without platform tab clutter.
 */
export const FEATURED_LIVE_STREAMS: LiveStreamRoom[] = [
  {
    id: 'live-bili-90421',
    platform: 'bilibili',
    platformLabel: 'B站直播',
    region: 'domestic',
    roomId: '90421',
    title: '春季新番 OST 现场钢琴改编与弹幕点歌',
    streamerName: '白昼琴室',
    category: '音乐现场',
    cover: 'w_concert',
    viewerCount: 128400,
    isLive: true,
  },
  {
    id: 'live-twitch-orbit',
    platform: 'twitch',
    platformLabel: 'Twitch',
    region: 'global',
    roomId: 'orbital_speedrun',
    title: 'Deep Space Exploration · 4K HDR 无伤速通挑战',
    streamerName: 'NovaPilot',
    category: '主机游戏',
    cover: 'w_orbital',
    viewerCount: 64200,
    isLive: true,
  },
  {
    id: 'live-huya-7782',
    platform: 'huya',
    platformLabel: '虎牙',
    region: 'domestic',
    roomId: '778201',
    title: '峡谷大师赛 BO5 决赛复盘与视角解说',
    streamerName: '星海战术室',
    category: '赛事解说',
    cover: 'w_noir',
    viewerCount: 215000,
    isLive: true,
  },
  {
    id: 'live-yt-arctic',
    platform: 'youtube',
    platformLabel: 'YouTube Live',
    region: 'global',
    roomId: 'yt-aurora-cam',
    title: 'Nordic Aurora 4K Real-Time Observatory Stream',
    streamerName: 'PolarSky Lab',
    category: '自然纪实',
    cover: 'w_arctic',
    viewerCount: 38900,
    isLive: true,
  },
  {
    id: 'live-douyu-3310',
    platform: 'douyu',
    platformLabel: '斗鱼',
    region: 'domestic',
    roomId: '331088',
    title: '深夜蓝光电影拉片与声音设计拆解',
    streamerName: '胶片放映员',
    category: '影音杂谈',
    cover: 'w_ocean',
    viewerCount: 47600,
    isLive: true,
  },
  {
    id: 'live-douyin-5120',
    platform: 'douyin',
    platformLabel: '抖音直播',
    region: 'domestic',
    roomId: '512044',
    title: '二次元原画厚涂直播：赛博雨夜分镜示范',
    streamerName: '绯樱画稿',
    category: '二次元绘画',
    cover: 'w_anime',
    viewerCount: 83100,
    isLive: true,
  },
];
