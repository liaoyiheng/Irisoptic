import type { PlayerLine, SiteItem, TitleItem } from '../lib/tvboxLogic';

export const ART_URL: Record<string, string> = {
  bd_autumn: '/assets/art/bd_autumn.webp',
  bd_polar: '/assets/art/bd_polar.webp',
  bd_shanghai: '/assets/art/bd_shanghai.webp',
  bd_bamboo: '/assets/art/bd_bamboo.webp',
  p_autumn: '/assets/art/p_autumn.webp',
  p_arctic: '/assets/art/p_arctic.webp',
  p_shanghai: '/assets/art/p_shanghai.webp',
  p_bamboo: '/assets/art/p_bamboo.webp',
  p_bamboo2: '/assets/art/p_bamboo2.webp',
  p_desert: '/assets/art/p_desert.webp',
  p_palace: '/assets/art/p_palace.webp',
  p_ocean: '/assets/art/p_ocean.webp',
  p_orbital: '/assets/art/p_orbital.webp',
  p_noir: '/assets/art/p_noir.webp',
  p_anime: '/assets/art/p_anime.webp',
  p_concert: '/assets/art/p_concert.webp',
  p_glacier: '/assets/art/p_glacier.webp',
  w_arctic: '/assets/art/w_arctic.webp',
  w_desert: '/assets/art/w_desert.webp',
  w_palace: '/assets/art/w_palace.webp',
  w_ocean: '/assets/art/w_ocean.webp',
  w_orbital: '/assets/art/w_orbital.webp',
  w_anime: '/assets/art/w_anime.webp',
  w_noir: '/assets/art/w_noir.webp',
  w_concert: '/assets/art/w_concert.webp',
  w_glacier: '/assets/art/w_glacier.webp',
  brand_dark: '/assets/art/brand_dark.webp',
  brand_light: '/assets/art/brand_light.webp',
  icon_dark: '/assets/art/icon_dark.webp',
  icon_light: '/assets/art/icon_light.webp',
  splash_wide: '/assets/art/splash_wide.jpg',
  splash_phone: '/assets/art/splash_phone.jpg',
};

export interface RepoItem {
  id: string;
  name: string;
  line: string;
  sites: number;
  live: string;
  ms: number;
}

export interface LiveChannel {
  id: string;
  g: number;
  no: string;
  name: string;
  q: string;
  now: string;
  next: string;
  pct: number;
  bd: string;
  lines: string[];
  ambientHue: string;
}

export interface MountItem {
  id: string;
  name: string;
  path: string;
  count: string;
  st: string;
  ok: boolean;
}

export interface DeviceItem {
  id: string;
  name: string;
  kind: 'tv' | 'phone' | 'monitor' | 'cast';
  st: string;
}

export interface SettingItem {
  id: string;
  t: string;
  kind: 'val' | 'tgl';
  v?: string;
  opts?: string[];
  on?: boolean;
}

export interface SettingGroup {
  k: string;
  name: string;
  items: SettingItem[];
}

export const INITIAL_REPOS: RepoItem[] = [
  { id: 'xinghe', name: '星河多仓', line: '主线', sites: 7, live: '128 台', ms: 24 },
  { id: 'jiguang', name: '极光家庭仓', line: 'NAS 局域网', sites: 4, live: '64 台', ms: 8 },
  { id: 'iris', name: 'Irisoptic 自有合规源', line: '内置', sites: 3, live: '无直播源', ms: 19 },
];

export const INITIAL_SITES: SiteItem[] = [
  { id: 'wo', name: '玩偶 4K', ms: 24, sig: 4, st: 'ok', on: true },
  { id: 'nas', name: '家庭 NAS · Emby', ms: 6, sig: 4, st: 'ok', on: false },
  { id: 'muou', name: '木偶云盘', ms: 38, sig: 4, st: 'ok', on: false },
  { id: 'ld', name: '低端影视', ms: 48, sig: 4, st: 'ok', on: false },
  { id: 'dm', name: '番剧聚合', ms: 64, sig: 4, st: 'ok', on: false },
  { id: 'xg', name: '星光原盘', ms: 112, sig: 3, st: 'warn', on: false },
];

export const TITLES: TitleItem[] = [
  {
    id: 'autumn',
    t: '漫长的季节',
    py: 'MCJJ',
    type: '剧集',
    region: '中国大陆',
    year: '2023',
    genre: '悬疑 · 剧情',
    score: '9.4',
    q: '4K',
    hdr: 'HDR10',
    eps: 12,
    ep: 8,
    left: '剩余 26 分钟',
    pct: 0.58,
    site: '玩偶 4K',
    bd: 'bd_autumn',
    po: 'p_autumn',
    w: 'bd_autumn',
    skip: '片头 01:30 · 片尾 02:15',
    desc: '出租车司机王响在北方工业小城桦林与妹夫龚彪联手追查套牌车，一段尘封十八年的秋日往事再度浮出水面',
    durationSec: 3600,
    introEndSec: 90,
    outroStartSec: 3465,
    ambientHue: '#c27829',
  },
  {
    id: 'polar',
    t: '极昼观测站',
    py: 'JZGCZ',
    type: '剧集',
    region: '欧美',
    year: '2025',
    genre: '科幻 · 悬疑',
    score: '8.9',
    q: '4K',
    hdr: 'Dolby Vision',
    eps: 16,
    ep: 14,
    left: '剩余 19 分钟',
    pct: 0.72,
    site: '玩偶 4K',
    bd: 'bd_polar',
    po: 'p_arctic',
    w: 'bd_polar',
    skip: '片头 01:15 · 片尾 02:00',
    desc: '北极圈极昼研究站突发通信中断，留守团队在无尽白昼中发现冰层深处被刻意抹除的观测日志',
    durationSec: 3240,
    introEndSec: 75,
    outroStartSec: 3120,
    ambientHue: '#1d7aa8',
  },
  {
    id: 'shanghai',
    t: '繁花 · 沪上夜曲',
    py: 'FHHSYQ',
    type: '剧集',
    region: '中国大陆',
    year: '2024',
    genre: '年代 · 剧情',
    score: '8.7',
    q: '4K',
    hdr: 'HDR10',
    eps: 30,
    ep: 5,
    left: '剩余 34 分钟',
    pct: 0.36,
    site: '低端影视',
    bd: 'bd_shanghai',
    po: 'p_shanghai',
    w: 'bd_shanghai',
    skip: '片头 01:45 · 片尾 02:30',
    desc: '九十年代初黄河路霓虹初上，商海浮沉与时代浪潮交织出一段炙热的沪上往事',
    durationSec: 3180,
    introEndSec: 105,
    outroStartSec: 3030,
    ambientHue: '#b84a39',
  },
  {
    id: 'ocean',
    t: '蔚蓝深渊',
    py: 'WLSY',
    type: '纪录片',
    region: '全球',
    year: '2024',
    genre: '自然 · 海洋',
    score: '9.2',
    q: '4K',
    hdr: 'Dolby Atmos',
    eps: 6,
    ep: 3,
    left: '剩余 11 分钟',
    pct: 0.81,
    site: '家庭 NAS',
    bd: 'w_ocean',
    po: 'p_ocean',
    w: 'w_ocean',
    skip: '片头 00:45 · 片尾 01:20',
    desc: '深入马里亚纳海沟六千米以下，以原盘 HDR 镜头首次记录深海热泉与发光生物群落',
    durationSec: 2940,
    introEndSec: 45,
    outroStartSec: 2860,
    ambientHue: '#0f6ca3',
  },
  {
    id: 'bamboo',
    t: '青冥剑影',
    py: 'QMJY',
    type: '电影',
    region: '中国大陆',
    year: '2025',
    genre: '武侠 · 动作',
    score: '8.4',
    q: '4K',
    hdr: 'HDR10',
    eps: 1,
    site: '玩偶 4K',
    bd: 'bd_bamboo',
    po: 'p_bamboo',
    w: 'bd_bamboo',
    desc: '蜀南竹海深处，隐退剑客为护送一卷失传残谱重出江湖',
    durationSec: 6960,
    introEndSec: 60,
    outroStartSec: 6680,
    ambientHue: '#2d7a5e',
  },
  {
    id: 'palace',
    t: '雪落紫禁',
    py: 'XLZJ',
    type: '剧集',
    region: '中国大陆',
    year: '2024',
    genre: '历史 · 人文',
    score: '9.0',
    q: '4K',
    hdr: 'HLG',
    eps: 48,
    ep: 24,
    site: '玩偶 4K',
    bd: 'w_palace',
    po: 'p_palace',
    w: 'w_palace',
    desc: '六百年紫禁城四季流转，从冬雪清晨到朱墙晚照的建筑美学与匠人故事',
    durationSec: 3000,
    introEndSec: 80,
    outroStartSec: 2880,
    ambientHue: '#9d2b2b',
  },
  {
    id: 'orbital',
    t: '轨道之外',
    py: 'GDZW',
    type: '电影',
    region: '欧美',
    year: '2025',
    genre: '科幻 · 冒险',
    score: '8.8',
    q: '4K',
    hdr: 'Dolby Vision',
    eps: 1,
    site: '星光原盘',
    bd: 'w_orbital',
    po: 'p_orbital',
    w: 'w_orbital',
    desc: '空间站脱离近地轨道后的七十二小时极限自救',
    durationSec: 7420,
    introEndSec: 50,
    outroStartSec: 7100,
    ambientHue: '#2b55a8',
  },
  {
    id: 'noir',
    t: '雨夜证人',
    py: 'YYZR',
    type: '电影',
    region: '中国大陆',
    year: '2024',
    genre: '犯罪 · 惊悚',
    score: '8.5',
    q: '4K',
    hdr: 'HDR10',
    eps: 1,
    site: '低端影视',
    bd: 'w_noir',
    po: 'p_noir',
    w: 'w_noir',
    desc: '一场暴雨夜的意外目击，把退休法医卷入十年前悬案的最后拼图',
    durationSec: 6480,
    introEndSec: 45,
    outroStartSec: 6200,
    ambientHue: '#4a5568',
  },
  {
    id: 'anime',
    t: '星尘巡游记',
    py: 'XCXYJ',
    type: '动漫',
    region: '日本',
    year: '2025',
    genre: '动画 · 奇幻',
    score: '9.1',
    q: '4K',
    hdr: 'SDR',
    eps: 52,
    ep: 31,
    site: '番剧聚合',
    bd: 'w_anime',
    po: 'p_anime',
    w: 'w_anime',
    desc: '少年驾驶修复的旧星舰穿越尘埃星云，寻找失落的歌谣频段',
    durationSec: 1480,
    introEndSec: 90,
    outroStartSec: 1380,
    ambientHue: '#6d4cd6',
  },
  {
    id: 'concert',
    t: '维也纳金色夜现场',
    py: 'WYNJS',
    type: '音乐',
    region: '欧洲',
    year: '2025',
    genre: '交响 · 现场',
    score: '9.3',
    q: '4K',
    hdr: 'Dolby Atmos',
    eps: 1,
    site: '家庭 NAS',
    bd: 'w_concert',
    po: 'p_concert',
    w: 'w_concert',
    desc: '全景声母带收录的新年音乐会完整实况',
    durationSec: 5820,
    introEndSec: 0,
    outroStartSec: 5640,
    ambientHue: '#b4822c',
  },
  {
    id: 'glacier',
    t: '冰川纪行',
    py: 'BCJH',
    type: '纪录片',
    region: '全球',
    year: '2024',
    genre: '自然 · 摄影',
    score: '9.0',
    q: '4K',
    hdr: 'HDR10',
    eps: 4,
    site: '家庭 NAS',
    bd: 'w_glacier',
    po: 'p_glacier',
    w: 'w_glacier',
    desc: '历时三年横跨南北极冰盖，记录消融边缘的静谧奇观',
    durationSec: 3120,
    introEndSec: 40,
    outroStartSec: 3000,
    ambientHue: '#3b82b8',
  },
  {
    id: 'desert',
    t: '大漠孤烟',
    py: 'DMGY',
    type: '电影',
    region: '中国大陆',
    year: '2023',
    genre: '剧情 · 冒险',
    score: '8.6',
    q: '4K',
    hdr: 'HDR10',
    eps: 1,
    site: '玩偶 4K',
    bd: 'w_desert',
    po: 'p_desert',
    w: 'w_desert',
    desc: '丝路古道上的最后一支驼队与穿越罗布泊的勘探日记',
    durationSec: 6720,
    introEndSec: 55,
    outroStartSec: 6440,
    ambientHue: '#b96a35',
  },
];

export const PLAYER_LINES: PlayerLine[] = [
  {
    id: 'quark-4k',
    name: '4K 原盘主线 · 夸克直连',
    q: '2160P HDR10',
    codec: 'HEVC Main10',
    bitrate: '38.4 Mbps',
    ms: 24,
    sig: 4,
    stages: ['目录 ✓', '解析 ✓', '分片 ✓', '本机硬解 ✓'],
  },
  {
    id: 'ali-4k',
    name: '高码备用线 · 阿里直连',
    q: '2160P SDR',
    codec: 'HEVC 8-bit',
    bitrate: '24.6 Mbps',
    ms: 46,
    sig: 4,
    stages: ['目录 ✓', '解析 ✓', '分片 ✓', '本机硬解 ✓'],
  },
  {
    id: 'dd-1080',
    name: '低端高清直连',
    q: '1080P',
    codec: 'H.264 High',
    bitrate: '11.2 Mbps',
    ms: 68,
    sig: 3,
    stages: ['目录 ✓', '解析 ✓', '分片 ✓', '硬解回退'],
  },
  {
    id: 'cdn-global',
    name: '海外 CDN 线路',
    q: '1080P',
    codec: 'H.264',
    bitrate: '7.8 Mbps',
    ms: 192,
    sig: 2,
    stages: ['目录 ✓', '解析慢', '分片 ✓', '可用'],
  },
];

export const LIVE_GROUPS = ['央视高清', '卫视频道', '4K 超清', '港澳台'] as const;

export const LIVE_CHANNELS: LiveChannel[] = [
  {
    id: 'c1',
    g: 0,
    no: '001',
    name: 'CCTV-1 综合',
    q: '1080P',
    now: '新闻联播',
    next: '焦点访谈 · 19:38',
    pct: 0.62,
    bd: 'bd_shanghai',
    lines: ['IPv6 组播 · 18 ms', '备用 CDN · 42 ms'],
    ambientHue: '#b84a39',
  },
  {
    id: 'c4k',
    g: 2,
    no: '016',
    name: 'CCTV-4K 超高清',
    q: '4K HDR',
    now: '航拍中国 · 特别篇',
    next: '自然传奇 4K · 22:15',
    pct: 0.45,
    bd: 'bd_polar',
    lines: ['IPv6 4K 组播 · 22 ms', '电信单播 · 38 ms'],
    ambientHue: '#1d7aa8',
  },
  {
    id: 'c6',
    g: 0,
    no: '006',
    name: 'CCTV-6 电影',
    q: '1080P',
    now: '流浪地球 2',
    next: '影人 1+1 · 23:00',
    pct: 0.71,
    bd: 'bd_autumn',
    lines: ['IPv6 组播 · 19 ms', '联通备用 · 35 ms'],
    ambientHue: '#c27829',
  },
  {
    id: 'hn',
    g: 1,
    no: '101',
    name: '湖南卫视',
    q: '1080P',
    now: '歌手 2026 直播夜',
    next: '晚间新闻 · 22:40',
    pct: 0.54,
    bd: 'bd_shanghai',
    lines: ['芒果直连 · 28 ms', '备份线路 · 61 ms'],
    ambientHue: '#b84a39',
  },
  {
    id: 'zj',
    g: 1,
    no: '102',
    name: '浙江卫视',
    q: '1080P',
    now: '奔跑吧 · 特别季',
    next: '新闻深一度 · 22:50',
    pct: 0.29,
    bd: 'bd_autumn',
    lines: ['华数直连 · 26 ms', '备份线路 · 58 ms'],
    ambientHue: '#c27829',
  },
  {
    id: 'bj4k',
    g: 2,
    no: '401',
    name: '北京纪实 4K',
    q: '4K HLG',
    now: '紫禁城四季光影',
    next: '城市记忆 · 22:30',
    pct: 0.8,
    bd: 'bd_bamboo',
    lines: ['IPv6 4K · 24 ms', '备用源 · 49 ms'],
    ambientHue: '#2d7a5e',
  },
  {
    id: 'fh',
    g: 3,
    no: '801',
    name: '凤凰中文',
    q: '1080P',
    now: '军情观察室',
    next: '时事直通车 · 22:00',
    pct: 0.48,
    bd: 'bd_polar',
    lines: ['香港主线 · 46 ms', '新加坡备用 · 82 ms'],
    ambientHue: '#1d7aa8',
  },
];

export const INITIAL_MOUNTS: MountItem[] = [
  { id: 'nas', name: '家庭 NAS · SMB / Emby', path: 'smb://192.168.1.20/Movies', count: '428 部影片 · 蓝光原盘', st: '在线', ok: true },
  { id: 'quark', name: '夸克网盘 · Sky_138****21', path: '自动续期有效', count: '3 个关联点播站', st: '已授权', ok: true },
  { id: 'ali', name: '阿里云盘 · iris@***.com', path: '令牌已过期 · 需扫码续签', count: '2 个关联点播站', st: '已失效', ok: false },
  { id: 'alist', name: 'WebDAV / AList 聚合', path: 'https://alist.home.lan/dav', count: '本地挂载就绪', st: '在线', ok: true },
];

export const INITIAL_DEVICES: DeviceItem[] = [
  { id: 'tv', name: '客厅 · Android TV', kind: 'tv', st: '在线 · 局域网 9978' },
  { id: 'phone', name: 'Pixel 9 Pro', kind: 'phone', st: '在线 · 可推送配置' },
  { id: 'win', name: '书房 · Windows', kind: 'monitor', st: '在线 · libmpv 就绪' },
  { id: 'dlna', name: '卧室 · 小米盒子（DLNA）', kind: 'cast', st: '可接收投屏' },
];

export const INITIAL_SETTINGS: SettingGroup[] = [
  {
    k: 'source',
    name: '多仓与站源',
    items: [
      { id: 's-repo', t: '当前点播配置', v: '星河多仓 · 主线', opts: ['星河多仓 · 主线', '极光家庭仓 · NAS', 'Irisoptic 自有合规源'], kind: 'val' },
      { id: 's-site', t: '默认站源', v: '玩偶 4K（24 ms）', opts: ['玩偶 4K（24 ms）', '低端影视（48 ms）', '家庭 NAS · Emby（6 ms）'], kind: 'val' },
      { id: 's-parse', t: '解析器策略', v: '智能直连 · 失败自动回退', opts: ['智能直连 · 失败自动回退', '优先本地嗅探', '仅使用站源直链'], kind: 'val' },
      { id: 's-keep', t: '更新失败保留上次可用配置', kind: 'tgl', on: true },
    ],
  },
  {
    k: 'play',
    name: '播放与解码',
    items: [
      { id: 's-core', t: '播放内核', v: 'Android: ExoPlayer / Win: libmpv', opts: ['Android: ExoPlayer / Win: libmpv', 'Android: IJK / Win: PotPlayer', '系统原生播放器'], kind: 'val' },
      { id: 's-hw', t: '硬件解码', v: '自动（HEVC Main10 / HDR10）', opts: ['自动（HEVC Main10 / HDR10）', '强制硬解（MediaCodec / D3D11）', '软解回退（FFmpeg）'], kind: 'val' },
      { id: 's-skip', t: '跳过片头与片尾', v: '片头 01:30 · 片尾 02:15', opts: ['片头 01:30 · 片尾 02:15', '片头 01:00 · 片尾 01:30', '关闭自动跳过'], kind: 'val' },
      { id: 's-ad', t: 'M3U8 切片去广告与嗅探保护', kind: 'tgl', on: true },
      { id: 's-next', t: '自动连播下一集', kind: 'tgl', on: true },
      { id: 's-osd', t: '显示播放调试信息（OSD）', kind: 'tgl', on: false },
    ],
  },
  {
    k: 'sub',
    name: '字幕与弹幕',
    items: [
      { id: 's-sub', t: '默认字幕语言', v: '简体中文（优先内嵌 ASS）', opts: ['简体中文（优先内嵌 ASS）', '双语字幕（中英）', '跟随系统语言'], kind: 'val' },
      { id: 's-dm', t: '开启实时弹幕（弹弹play）', kind: 'tgl', on: true },
    ],
  },
  {
    k: 'connect',
    name: '推送与同步',
    items: [
      { id: 's-lan', t: '局域网扫码推送服务', v: 'http://192.168.1.31:9978', opts: ['http://192.168.1.31:9978'], kind: 'val' },
      { id: 's-dlna', t: '允许接收 DLNA 投屏', kind: 'tgl', on: true },
      { id: 's-sync', t: '多设备观看进度双向同步', kind: 'tgl', on: true },
    ],
  },
];

export const DANMAKU_POOL = [
  '4K HDR10 暗部细节通透得像原盘',
  '这配乐和转场封神了',
  '前方高能名场面预警',
  '夸克直连 24ms 一点不卡顿',
  '秋天的光线质感太绝了',
  'libmpv 渲染色准无敌',
  '这一段台词值得二刷',
  '毛玻璃 HUD 淡出后沉浸感拉满',
];

export const TV_SEARCH_KEYS = [
  'A', 'B', 'C', 'D', 'E', 'F',
  'G', 'H', 'I', 'J', 'K', 'L',
  'M', 'N', 'O', 'P', 'Q', 'R',
  'S', 'T', 'U', 'V', 'W', 'X',
  'Y', 'Z', '0', '1', '2', '3',
  '4', '5', '6', '7', '8', '9',
];
