/**
 * Irisoptic v2 — Live Platforms (In-App Playback Evidence) & IPTV Multi-Source Data
 * Grounded in:
 *  - docs/live-platform-feasibility.md & shared/fixtures/sample_live_platform_directory.json
 *  - docs/tv-source-data-research.md, docs/tv-playback-research.md, sample_iptv.m3u, sample_epg.xml, sample_tvbox_lives.txt
 */

import { MEDIA_BASE } from './catalog.js';

export const LIVE_PLATFORMS = [
  {
    id: 'bilibili',
    name: '哔哩哔哩直播',
    defaultFeedLabel: '热门直播',
    categoryStyle: 'two-level-image', // 两级带图分区
    categoryStyleLabel: '两级带图分区',
    inAppSupported: true,
    embedHasSpeedMetric: true,
    note: '支持两级父子带图分区，按在线热度浏览',
    parentCategories: [
      {
        id: 'bili-game',
        name: '网游',
        children: [
          { id: 'bili-lol', name: '英雄联盟', abbr: 'LOL', bg: '#1D4E89', fg: '#F5C66D', count: 418 },
          { id: 'bili-val', name: '无畏契约', abbr: 'VAL', bg: '#B91C3C', fg: '#FFFFFF', count: 294 },
          { id: 'bili-cs2', name: 'CS2', abbr: 'CS2', bg: '#C97B18', fg: '#FFFFFF', count: 215 },
          { id: 'bili-apex', name: 'APEX英雄', abbr: 'APEX', bg: '#991B1B', fg: '#FCA5A5', count: 186 },
          { id: 'bili-ow', name: '守望先锋', abbr: 'OW2', bg: '#D97706', fg: '#FFFFFF', count: 142 },
          { id: 'bili-dota2', name: 'DOTA2', abbr: 'D2', bg: '#7F1D1D', fg: '#F87171', count: 164 },
          { id: 'bili-naraka', name: '永劫无间', abbr: '永劫', bg: '#881337', fg: '#FDE68A', count: 129 },
          { id: 'bili-wow', name: '魔兽世界', abbr: 'WOW', bg: '#1E3A5F', fg: '#93C5FD', count: 118 },
        ],
      },
      {
        id: 'bili-mobile',
        name: '手游',
        children: [
          { id: 'bili-hok', name: '王者荣耀', abbr: '王者', bg: '#9A6300', fg: '#FEF08A', count: 510 },
          { id: 'bili-ys', name: '原神', abbr: '原神', bg: '#312E81', fg: '#C7D2FE', count: 288 },
          { id: 'bili-sr', name: '崩坏：星穹', abbr: '星铁', bg: '#4C1D95', fg: '#DDD6FE', count: 245 },
          { id: 'bili-zzz', name: '绝区零', abbr: 'ZZZ', bg: '#18181B', fg: '#A3E635', count: 176 },
          { id: 'bili-ak', name: '明日方舟', abbr: '方舟', bg: '#27272A', fg: '#38BDF8', count: 154 },
          { id: 'bili-pubgm', name: '和平精英', abbr: '和平', bg: '#3F6212', fg: '#ECFCCB', count: 210 },
        ],
      },
      {
        id: 'bili-ent',
        name: '电台、单机与户外',
        children: [
          { id: 'bili-synth', name: '深夜音乐台', abbr: 'FM', bg: '#9D174D', fg: '#FBCFE8', count: 162 },
          { id: 'bili-outdoor', name: '户外漫步', abbr: '户外', bg: '#065F46', fg: '#6EE7B7', count: 95 },
          { id: 'bili-console', name: '主机游戏', abbr: '主机', bg: '#3730A3', fg: '#E0E7FF', count: 234 },
          { id: 'bili-indie', name: '独立游戏', abbr: '独立', bg: '#0F766E', fg: '#CCFBF1', count: 148 },
          { id: 'bili-mc', name: '我的世界', abbr: 'MC', bg: '#15803D', fg: '#DCFCE7', count: 184 },
        ],
      },
    ],
  },
  {
    id: 'douyu',
    name: '斗鱼直播',
    defaultFeedLabel: '推荐直播',
    categoryStyle: 'two-level-image', // 两级带图分区（10父区/521子区证据）
    categoryStyleLabel: '两级带图分区',
    inAppSupported: true,
    embedHasSpeedMetric: true,
    note: '两级带图分区，支持严格子区筛选',
    parentCategories: [
      {
        id: 'dy-esports',
        name: '网游竞技',
        children: [
          { id: 'dy-cs2', name: 'CS2', abbr: 'CS2', bg: '#C97B18', fg: '#FFFFFF', count: 312 },
          { id: 'dy-lol', name: '英雄联盟', abbr: 'LOL', bg: '#1D4E89', fg: '#F5C66D', count: 520 },
          { id: 'dy-dota2', name: 'DOTA2', abbr: 'D2', bg: '#7F1D1D', fg: '#FCA5A5', count: 248 },
          { id: 'dy-val', name: '无畏契约', abbr: 'VAL', bg: '#B91C3C', fg: '#FFFFFF', count: 286 },
          { id: 'dy-cf', name: '穿越火线', abbr: 'CF', bg: '#92400E', fg: '#FDE68A', count: 192 },
          { id: 'dy-dnf', name: 'DNF', abbr: 'DNF', bg: '#7C2D12', fg: '#FED7AA', count: 175 },
          { id: 'dy-hs', name: '炉石传说', abbr: '炉石', bg: '#1E3A8A', fg: '#FDE047', count: 144 },
          { id: 'dy-tft', name: '云顶之弈', abbr: '云顶', bg: '#3B0764', fg: '#F5D0FE', count: 208 },
        ],
      },
      {
        id: 'dy-life',
        name: '娱乐天地与户外',
        children: [
          { id: 'dy-ride', name: '海岸骑行', abbr: '户外', bg: '#065F46', fg: '#6EE7B7', count: 84 },
          { id: 'dy-music', name: '独立音乐现场', abbr: '音乐', bg: '#9D174D', fg: '#FBCFE8', count: 136 },
          { id: 'dy-watch', name: '一起看', abbr: '影厅', bg: '#B45309', fg: '#FEF3C7', count: 318 },
          { id: 'dy-food', name: '深夜美食', abbr: '美食', bg: '#C2410C', fg: '#FFEDD5', count: 112 },
          { id: 'dy-acg', name: '二次元', abbr: 'ACG', bg: '#86198F', fg: '#F5D0FE', count: 164 },
        ],
      },
      {
        id: 'dy-mobile',
        name: '手游休闲',
        children: [
          { id: 'dy-hok', name: '王者荣耀', abbr: '王者', bg: '#9A6300', fg: '#FEF08A', count: 446 },
          { id: 'dy-lolm', name: 'LOL手游', abbr: 'LOLM', bg: '#1E40AF', fg: '#BFDBFE', count: 215 },
          { id: 'dy-pubgm', name: '和平精英', abbr: '和平', bg: '#3F6212', fg: '#ECFCCB', count: 294 },
          { id: 'dy-jk', name: '金铲铲之战', abbr: '铲铲', bg: '#7E22CE', fg: '#F3E8FF', count: 238 },
        ],
      },
    ],
  },
  {
    id: 'huya',
    name: '虎牙直播',
    defaultFeedLabel: '正在直播',
    categoryStyle: 'two-level-image',
    categoryStyleLabel: '一级类目 + 封面子区',
    inAppSupported: true,
    embedHasSpeedMetric: true,
    note: '网游 / 单机 / 手游 / 娱乐四类目结构',
    parentCategories: [
      {
        id: 'hy-online',
        name: '网游竞技',
        children: [
          { id: 'hy-cs2', name: 'CS2', abbr: 'CS2', bg: '#C97B18', fg: '#FFFFFF', count: 245 },
          { id: 'hy-lol', name: '英雄联盟', abbr: 'LOL', bg: '#1D4E89', fg: '#F5C66D', count: 492 },
          { id: 'hy-val', name: '无畏契约', abbr: 'VAL', bg: '#B91C3C', fg: '#FFFFFF', count: 268 },
          { id: 'hy-pubg', name: '绝地求生', abbr: 'PUBG', bg: '#78350F', fg: '#FDE68A', count: 214 },
          { id: 'hy-cf', name: '穿越火线', abbr: 'CF', bg: '#92400E', fg: '#FEF3C7', count: 185 },
        ],
      },
      {
        id: 'hy-ent',
        name: '娱乐与音乐',
        children: [
          { id: 'hy-music', name: '音乐现场', abbr: '音乐', bg: '#9D174D', fg: '#FBCFE8', count: 188 },
          { id: 'hy-outdoor', name: '户外探秘', abbr: '户外', bg: '#065F46', fg: '#6EE7B7', count: 126 },
          { id: 'hy-watch', name: '一起看', abbr: '影厅', bg: '#B45309', fg: '#FEF3C7', count: 294 },
        ],
      },
    ],
  },
  {
    id: 'twitch',
    name: 'Twitch',
    defaultFeedLabel: '热门正在直播',
    categoryStyle: 'flat-cover', // 平级封面分类 (games/top)
    categoryStyleLabel: '平级封面分类',
    inAppSupported: true,
    embedHasSpeedMetric: false, // Official iframe hides raw download speed!
    note: '官方内嵌播放器（受限于官方接口不公开实时下载速度，移动端需手势触发播放）',
    flatCategories: [
      { id: 'tw-esports', name: 'Counter-Strike 2', pic: `${MEDIA_BASE}/live-esports.jpg`, viewers: '14.2 万' },
      { id: 'tw-music', name: 'Music & Synth', pic: `${MEDIA_BASE}/live-music.jpg`, viewers: '3.8 万' },
      { id: 'tw-irl', name: 'Travel & Outdoors', pic: `${MEDIA_BASE}/live-outdoor.jpg`, viewers: '5.1 万' },
    ],
  },
  {
    id: 'kick',
    name: 'Kick',
    defaultFeedLabel: '最新开播',
    categoryStyle: 'flat-cover',
    categoryStyleLabel: '平级类目封面',
    inAppSupported: true,
    embedHasSpeedMetric: false,
    note: 'Public v2 分类封面，官方内嵌播放',
    flatCategories: [
      { id: 'kk-irl', name: 'IRL Coastal Ride', pic: `${MEDIA_BASE}/live-outdoor.jpg`, viewers: '1.9 万' },
      { id: 'kk-music', name: 'Late Night Vinyl', pic: `${MEDIA_BASE}/live-music.jpg`, viewers: '0.8 万' },
    ],
  },
  {
    id: 'twitcasting',
    name: 'TwitCasting',
    defaultFeedLabel: '正在直播',
    categoryStyle: 'text-only', // 无图文字分类
    categoryStyleLabel: '无图文字分类',
    inAppSupported: true,
    embedHasSpeedMetric: false,
    note: '纯文字父子分类与在线场数统计，支持静音自动内播',
    textCategories: [
      { id: 'tc-music', name: '音楽 / 弹唱直播', count: 142 },
      { id: 'tc-talk', name: '雑談 / 深夜电台', count: 389 },
      { id: 'tc-travel', name: '外配信 / 街景漫游', count: 67 },
    ],
  },
];

// External-only platforms deferred per product contract (shown transparently in platform info, never outbound-linked)
export const DEFERRED_LIVE_PLATFORMS = [
  { name: '抖音直播', reason: '网页房间触发验证码且无公开稳定内播契约，暂缓接入' },
  { name: 'Niconico Live', reason: '受 X-Frame-Options: SAMEORIGIN 限制，暂缓接入' },
  { name: '17LIVE / OPENREC', reason: '公开目录受限或旧接口已下线，暂缓接入' },
  { name: 'YouTube Live', reason: '公开配额与外嵌限制严格，暂缓全站聚合' },
];

export const LIVE_ROOMS = [
  {
    id: 'room-dy-6979222',
    platformId: 'douyu',
    platformName: '斗鱼直播',
    categoryId: 'dy-cs2',
    categoryName: 'CS2',
    title: '小众宝藏结晶直播间 6657 · 国际大赛实时解说',
    host: '玩机器丶Machine',
    popularityLabel: '热度 803.2 万',
    cover: `${MEDIA_BASE}/live-esports.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: true,
    cdnLines: [
      { id: 'cdn-主', name: '蓝光 8M · 华东节点', decodedRes: '1920×1080', qualityTier: '蓝光 8M', bitrateMbps: 8.1, speedRangeKB: [950, 1450] },
      { id: 'cdn-备', name: '超清 · 华南备用', decodedRes: '1280×720', qualityTier: '超清', bitrateMbps: 4.0, speedRangeKB: [480, 780] },
    ],
  },
  {
    id: 'room-bili-synth',
    platformId: 'bilibili',
    platformName: '哔哩哔哩直播',
    categoryId: 'bili-synth',
    categoryName: '深夜音乐台',
    title: '午夜模拟合成器与原声吉他 · 无损声卡直出',
    host: '声波工坊_Nora',
    popularityLabel: '看过 12.6 万',
    cover: `${MEDIA_BASE}/live-music.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: false,
    cdnLines: [
      { id: 'bili-raw', name: '原画 PRO · B站直连', decodedRes: '1920×1080', qualityTier: '原画 PRO', bitrateMbps: 6.4, speedRangeKB: [780, 1180] },
      { id: 'bili-hd', name: '高清 · 省流节点', decodedRes: '1280×720', qualityTier: '高清', bitrateMbps: 2.8, speedRangeKB: [340, 560] },
    ],
  },
  {
    id: 'room-hy-10188',
    platformId: 'huya',
    platformName: '虎牙直播',
    categoryId: 'hy-cs2',
    categoryName: 'CS2',
    title: '够爷们 · 职业狙击手第一视角排位',
    host: 'DANK1NG',
    popularityLabel: '人气 905.2 万',
    cover: `${MEDIA_BASE}/live-esports.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: false,
    cdnLines: [
      { id: 'hy-10m', name: '蓝光 10M · 虎牙专线', decodedRes: '1920×1080', qualityTier: '蓝光 10M', bitrateMbps: 9.5, speedRangeKB: [1100, 1680] },
    ],
  },
  {
    id: 'room-tw-outdoor',
    platformId: 'twitch',
    platformName: 'Twitch',
    categoryId: 'tw-irl',
    categoryName: 'Travel & Outdoors',
    title: 'Pacific Coast Sunrise Cycling · 60fps Live POV',
    host: 'SoraRides',
    popularityLabel: '1.8 万观众',
    cover: `${MEDIA_BASE}/live-outdoor.jpg`,
    autoplayAllowed: false,
    requiresGesture: true, // Demonstrates in-place play button when embed requires explicit user gesture!
    status: 'live',
    supportsTimeshift: false,
    officialEmbedNoSpeed: true, // Demonstrates hiding speed stat when official embed does not expose download rate
    cdnLines: [
      { id: 'tw-auto', name: 'Twitch Official Embed · Auto', decodedRes: null, qualityTier: '自动 · 官方播放器', bitrateMbps: null, speedRangeKB: null },
    ],
  },
  {
    id: 'room-kk-music',
    platformId: 'kick',
    platformName: 'Kick',
    categoryId: 'kk-music',
    categoryName: 'Late Night Vinyl',
    title: 'Tokyo City Pop & Ambient Vinyl Session',
    host: 'KuroVinyl',
    popularityLabel: '3,420 观众',
    cover: `${MEDIA_BASE}/live-music.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: false,
    officialEmbedNoSpeed: true,
    cdnLines: [
      { id: 'kk-1080', name: 'Kick Embed · 1080p60', decodedRes: '1920×1080', qualityTier: '1080p60', bitrateMbps: null, speedRangeKB: null },
    ],
  },
  {
    id: 'room-tc-radio',
    platformId: 'twitcasting',
    platformName: 'TwitCasting',
    categoryId: 'tc-music',
    categoryName: '音楽 / 弹唱直播',
    title: '深夜雨声与木吉他翻唱 · 第 42 回',
    host: 'Haru_Acoustic',
    popularityLabel: '892 在线',
    cover: `${MEDIA_BASE}/live-music.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: false,
    officialEmbedNoSpeed: true,
    cdnLines: [
      { id: 'tc-std', name: 'TwitCasting 内嵌流', decodedRes: '1280×720', qualityTier: '画质档位：高清', bitrateMbps: null, speedRangeKB: null },
    ],
  },
  {
    id: 'room-bili-offline',
    platformId: 'bilibili',
    platformName: '哔哩哔哩直播',
    categoryId: 'bili-lol',
    categoryName: '英雄联盟',
    title: '限流 / 刚下播测试房间（异常与换房验收）',
    host: '战术复盘室_Test',
    popularityLabel: '已下播 / 限流 -352',
    cover: `${MEDIA_BASE}/live-esports.jpg`,
    autoplayAllowed: false,
    requiresGesture: false,
    status: 'offline', // Demonstrates in-place retry & switch-room recovery!
    errorReason: '接口触发频率限制（-352）或主播已下播，可原位重试或直接切换其他房间。',
    supportsTimeshift: false,
    cdnLines: [],
  },
  {
    id: 'room-dy-lol',
    platformId: 'douyu',
    platformName: '斗鱼直播',
    categoryId: 'dy-lol',
    categoryName: '英雄联盟',
    title: '峡谷之巅高分局第一视角 · 实时复盘',
    host: '大司马战术室',
    popularityLabel: '热度 412.8 万',
    cover: `${MEDIA_BASE}/live-esports.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: true,
    cdnLines: [
      { id: 'dy-lol-8m', name: '蓝光 8M · 华中主线', decodedRes: '1920×1080', qualityTier: '蓝光 8M', bitrateMbps: 7.8, speedRangeKB: [920, 1340] },
      { id: 'dy-lol-hd', name: '超清 · 华东备用', decodedRes: '1280×720', qualityTier: '超清', bitrateMbps: 3.6, speedRangeKB: [450, 720] },
    ],
  },
  {
    id: 'room-dy-ride',
    platformId: 'douyu',
    platformName: '斗鱼直播',
    categoryId: 'dy-ride',
    categoryName: '海岸骑行',
    title: '环岛公路日落骑行 · 4K 运动相机直推',
    host: '追风行者_Ken',
    popularityLabel: '热度 168.4 万',
    cover: `${MEDIA_BASE}/live-outdoor.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: false,
    cdnLines: [
      { id: 'dy-ride-raw', name: '原画 60帧 · 沿海节点', decodedRes: '1920×1080', qualityTier: '原画 60帧', bitrateMbps: 6.9, speedRangeKB: [820, 1210] },
    ],
  },
  {
    id: 'room-bili-val',
    platformId: 'bilibili',
    platformName: '哔哩哔哩直播',
    categoryId: 'bili-val',
    categoryName: '无畏契约',
    title: '赋能战魂冲分夜 · 狙击与道具配合讲解',
    host: '星尘瞄准镜',
    popularityLabel: '看过 28.4 万',
    cover: `${MEDIA_BASE}/live-esports.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: false,
    cdnLines: [
      { id: 'bili-val-pro', name: '原画 PRO · B站华北', decodedRes: '1920×1080', qualityTier: '原画 PRO', bitrateMbps: 7.2, speedRangeKB: [860, 1290] },
    ],
  },
  {
    id: 'room-hy-music',
    platformId: 'huya',
    platformName: '虎牙直播',
    categoryId: 'hy-music',
    categoryName: '音乐现场',
    title: '深夜蓝调吉他与黑胶点歌台 · 无损人声',
    host: '蓝调拾光_Mia',
    popularityLabel: '人气 326.5 万',
    cover: `${MEDIA_BASE}/live-music.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: false,
    cdnLines: [
      { id: 'hy-m-8m', name: '蓝光 8M · 虎牙音乐专线', decodedRes: '1920×1080', qualityTier: '蓝光 8M', bitrateMbps: 8.0, speedRangeKB: [940, 1380] },
    ],
  },
  {
    id: 'room-hy-lol',
    platformId: 'huya',
    platformName: '虎牙直播',
    categoryId: 'hy-lol',
    categoryName: '英雄联盟',
    title: 'LPL 季后赛二路解说台 · 实时数据大屏分析',
    host: '姿态战术茶馆',
    popularityLabel: '人气 618.9 万',
    cover: `${MEDIA_BASE}/live-esports.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: true,
    cdnLines: [
      { id: 'hy-lol-10m', name: '蓝光 10M · 虎牙超低延迟', decodedRes: '1920×1080', qualityTier: '蓝光 10M', bitrateMbps: 9.2, speedRangeKB: [1080, 1590] },
    ],
  },
  {
    id: 'room-dy-dota2',
    platformId: 'douyu',
    platformName: '斗鱼直播',
    categoryId: 'dy-dota2',
    categoryName: 'DOTA2',
    title: '国际邀请赛预选赛解说 · 实时BP复盘室',
    host: 'OB海洋解说团',
    popularityLabel: '热度 386.1 万',
    cover: `${MEDIA_BASE}/live-esports.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: true,
    cdnLines: [
      { id: 'dy-d2-8m', name: '蓝光 8M · 华东主线', decodedRes: '1920×1080', qualityTier: '蓝光 8M', bitrateMbps: 8.0, speedRangeKB: [930, 1390] },
    ],
  },
  {
    id: 'room-dy-music',
    platformId: 'douyu',
    platformName: '斗鱼直播',
    categoryId: 'dy-music',
    categoryName: '独立音乐现场',
    title: '午夜不插电民谣与钢琴即兴点歌',
    host: '林夕夜弹唱',
    popularityLabel: '热度 142.6 万',
    cover: `${MEDIA_BASE}/live-music.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: false,
    cdnLines: [
      { id: 'dy-m-raw', name: '原画无损声道', decodedRes: '1920×1080', qualityTier: '原画', bitrateMbps: 6.4, speedRangeKB: [780, 1140] },
    ],
  },
  {
    id: 'room-bili-outdoor',
    platformId: 'bilibili',
    platformName: '哔哩哔哩直播',
    categoryId: 'bili-outdoor',
    categoryName: '户外漫步',
    title: '北海道雪原铁道慢直播 · 4K 风景实景',
    host: '旅途取景器',
    popularityLabel: '看过 19.2 万',
    cover: `${MEDIA_BASE}/drama-glacier.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: false,
    cdnLines: [
      { id: 'bili-out-4k', name: '原画 PRO · 60fps', decodedRes: '1920×1080', qualityTier: '原画 PRO', bitrateMbps: 7.5, speedRangeKB: [890, 1320] },
    ],
  },
  {
    id: 'room-bili-console',
    platformId: 'bilibili',
    platformName: '哔哩哔哩直播',
    categoryId: 'bili-console',
    categoryName: '主机游戏',
    title: '新作魂系主机首日无伤挑战 · 高帧实况',
    host: '手柄猎人_Kai',
    popularityLabel: '看过 34.8 万',
    cover: `${MEDIA_BASE}/drama-harbor.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: false,
    cdnLines: [
      { id: 'bili-con-8m', name: '原画 8M · 华东', decodedRes: '1920×1080', qualityTier: '原画 8M', bitrateMbps: 8.2, speedRangeKB: [960, 1410] },
    ],
  },
  {
    id: 'room-hy-outdoor',
    platformId: 'huya',
    platformName: '虎牙直播',
    categoryId: 'hy-outdoor',
    categoryName: '户外探秘',
    title: '海崖公路日出航拍与露营咖啡实况',
    host: '山海旅人_Leo',
    popularityLabel: '人气 248.0 万',
    cover: `${MEDIA_BASE}/live-outdoor.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: false,
    cdnLines: [
      { id: 'hy-out-8m', name: '蓝光 8M · 户外主线', decodedRes: '1920×1080', qualityTier: '蓝光 8M', bitrateMbps: 7.6, speedRangeKB: [890, 1310] },
    ],
  },
  {
    id: 'room-hy-watch',
    platformId: 'huya',
    platformName: '虎牙直播',
    categoryId: 'hy-watch',
    categoryName: '一起看',
    title: '深夜科幻经典电影解说轮播影厅',
    host: '胶片放映室',
    popularityLabel: '人气 512.3 万',
    cover: `${MEDIA_BASE}/drama-beacon.jpg`,
    autoplayAllowed: true,
    requiresGesture: false,
    status: 'live',
    supportsTimeshift: false,
    cdnLines: [
      { id: 'hy-w-1080', name: '蓝光 1080p', decodedRes: '1920×1080', qualityTier: '蓝光', bitrateMbps: 6.0, speedRangeKB: [710, 1060] },
    ],
  },
];

// ======================== IPTV MULTI-SOURCE DATA ========================
export const DEMO_TV_SOURCES = [
  {
    id: 'tvsrc-public',
    name: '公网高清源 A（主订阅）',
    url: 'https://demo.irisoptic.local/iptv/public-hd.m3u',
    epgUrl: 'https://demo.irisoptic.local/iptv/epg.xml',
    lastRefreshed: '2026-12-06 00:45',
    refreshError: null,
    hasReliableNumbers: true,
    groups: [
      {
        id: 'grp-cctv',
        name: '央视频道',
        channels: [
          {
            id: 'pub-cctv1',
            number: 1,
            name: 'CCTV-1 综合',
            logoText: 'C1',
            hasLogo: true,
            cover: `${MEDIA_BASE}/tv-news-studio.svg`,
            supportsCatchup: true,
            epg: {
              current: { title: '晚间新闻联播回顾与焦点访谈', start: '01:00', end: '02:00', progress: 0.66 },
              next: { title: '自然纪录片 · 山河岁时', start: '02:00', end: '03:00' },
            },
            lines: [
              { id: 'pub-c1-a', name: '主线 · IPv6 1080p50', decodedRes: '1920×1080', qualityTier: '1080p50', bitrateMbps: 8.4, speedRangeKB: [980, 1420] },
              { id: 'pub-c1-b', name: '备线 · 组播转码 1080p', decodedRes: '1920×1080', qualityTier: '1080p', bitrateMbps: 5.6, speedRangeKB: [660, 980] },
              { id: 'pub-c1-c', name: '备线 3 · 故障模拟线路', failMode: 'stream_error', qualityTier: '720p' },
            ],
          },
          {
            id: 'pub-cctv2',
            number: 2,
            name: 'CCTV-2 财经',
            logoText: 'C2',
            hasLogo: true,
            cover: `${MEDIA_BASE}/tv-news-studio.svg`,
            supportsCatchup: true,
            epg: {
              current: { title: '经济信息联播 · 全球市场观察', start: '01:00', end: '02:00', progress: 0.54 },
              next: { title: '对话 · 产业新趋势', start: '02:00', end: '03:00' },
            },
            lines: [
              { id: 'pub-c2-a', name: '财经主线 · IPv6 1080p', decodedRes: '1920×1080', qualityTier: '1080p', bitrateMbps: 6.2, speedRangeKB: [740, 1080] },
              { id: 'pub-c2-b', name: '财经备线 · 组播源', decodedRes: '1920×1080', qualityTier: '1080p', bitrateMbps: 5.0, speedRangeKB: [590, 860] },
            ],
          },
          {
            id: 'pub-cctv5',
            number: 5,
            name: 'CCTV-5 体育',
            logoText: 'C5',
            hasLogo: true,
            cover: `${MEDIA_BASE}/live-esports.jpg`,
            supportsCatchup: true,
            epg: {
              current: { title: '世界田径室内巡回赛实况录像', start: '01:15', end: '02:30', progress: 0.34 },
              next: { title: '体育晨报', start: '02:30', end: '03:30' },
            },
            lines: [
              { id: 'pub-c5-a', name: '体育高帧线 · 50fps', decodedRes: '1920×1080', qualityTier: '1080p50', bitrateMbps: 9.2, speedRangeKB: [1100, 1620] },
            ],
          },
          {
            id: 'pub-cctv6',
            number: 6,
            name: 'CCTV-6 电影',
            logoText: 'C6',
            hasLogo: true,
            cover: `${MEDIA_BASE}/drama-beacon.jpg`,
            supportsCatchup: false,
            epg: {
              current: { title: '佳片有约 · 深夜影院经典重映', start: '00:30', end: '02:40', progress: 0.48 },
              next: { title: '世界电影之旅', start: '02:40', end: '03:20' },
            },
            lines: [
              { id: 'pub-c6-a', name: '电影蓝光主线 · 1080p', decodedRes: '1920×1080', qualityTier: '1080p', bitrateMbps: 7.4, speedRangeKB: [860, 1280] },
              { id: 'pub-c6-b', name: '电影备线 · CDN', decodedRes: '1280×720', qualityTier: '720p', bitrateMbps: 3.8, speedRangeKB: [460, 710] },
            ],
          },
          {
            id: 'pub-cctv8',
            number: 8,
            name: 'CCTV-8 电视剧',
            logoText: 'C8',
            hasLogo: true,
            cover: `${MEDIA_BASE}/drama-harbor.jpg`,
            supportsCatchup: false,
            epg: {
              current: { title: '经典剧场 · 海港往事 第 14 集', start: '01:10', end: '02:00', progress: 0.42 },
              next: { title: '经典剧场 · 海港往事 第 15 集', start: '02:00', end: '02:50' },
            },
            lines: [
              { id: 'pub-c8-a', name: '剧场高清主线', decodedRes: '1920×1080', qualityTier: '1080p', bitrateMbps: 6.4, speedRangeKB: [760, 1120] },
            ],
          },
          {
            id: 'pub-cctv9',
            number: 9,
            name: 'CCTV-9 纪录',
            logoText: 'C9',
            hasLogo: true,
            cover: `${MEDIA_BASE}/drama-glacier.jpg`,
            supportsCatchup: false,
            epg: {
              current: { title: '冰川与极地科考纪实', start: '01:00', end: '02:00', progress: 0.66 },
              next: { title: '航拍海岸线', start: '02:00', end: '02:50' },
            },
            lines: [
              { id: 'pub-c9-a', name: '纪录片 4K 测试流', decodedRes: '3840×2160', qualityTier: '4K', bitrateMbps: 15.2, speedRangeKB: [1850, 2600] },
            ],
          },
          {
            id: 'pub-cctv13',
            number: 13,
            name: 'CCTV-13 新闻',
            logoText: 'C13',
            hasLogo: true,
            cover: `${MEDIA_BASE}/tv-news-studio.svg`,
            supportsCatchup: true,
            epg: {
              current: { title: '24 小时实时新闻直播', start: '01:00', end: '02:00', progress: 0.62 },
              next: { title: '午夜新闻', start: '02:00', end: '03:00' },
            },
            lines: [
              { id: 'pub-c13-a', name: '新闻主线 · 低延迟', decodedRes: '1920×1080', qualityTier: '1080p', bitrateMbps: 6.0, speedRangeKB: [710, 1020] },
              { id: 'pub-c13-b', name: '新闻备线 · IPv6', decodedRes: '1920×1080', qualityTier: '1080p', bitrateMbps: 5.5, speedRangeKB: [650, 940] },
            ],
          },
        ],
      },
      {
        id: 'grp-local-a',
        name: '地方与无台标样例',
        channels: [
          {
            id: 'pub-weishi-a',
            number: 12,
            name: '东方卫视频道（无 EPG 样例）',
            logoText: null,
            hasLogo: false, // Demonstrates text fallback when logo missing!
            cover: `${MEDIA_BASE}/tv-news-studio.svg`,
            supportsCatchup: false,
            epg: null, // Demonstrates empty EPG allowed cleanly!
            lines: [
              { id: 'pub-wsa-1', name: '卫视主线', decodedRes: '1920×1080', qualityTier: '1080p', bitrateMbps: 5.1, speedRangeKB: [620, 910] },
            ],
          },
          {
            id: 'pub-gone',
            number: 99,
            name: '临时测试台（模拟播放失败不覆写记录）',
            logoText: null,
            hasLogo: false,
            cover: `${MEDIA_BASE}/tv-news-studio.svg`,
            supportsCatchup: false,
            epg: null,
            lines: [
              { id: 'pub-gone-1', name: '失效测试源', failMode: 'channel_error', qualityTier: '未知' },
            ],
          },
        ],
      },
    ],
  },
  {
    id: 'tvsrc-local-b',
    name: '自建内网组播源 B（TVBox 格式）',
    url: 'https://demo.irisoptic.local/iptv/lan-tvbox-lives.txt',
    epgUrl: '',
    lastRefreshed: '2026-12-05 22:10',
    refreshError: null,
    hasReliableNumbers: true,
    groups: [
      {
        id: 'grp-b-cctv',
        name: '央视频道',
        channels: [
          {
            id: 'loc-cctv1',
            number: 1,
            name: 'CCTV-1 综合', // Same channel name in Source B! UI must clearly distinguish Source A vs Source B
            logoText: 'B1',
            hasLogo: true,
            cover: `${MEDIA_BASE}/tv-news-studio.svg`,
            supportsCatchup: false,
            epg: {
              current: { title: '晚间新闻（内网组播源 B）', start: '01:00', end: '02:00', progress: 0.66 },
              next: { title: '夜间剧场', start: '02:00', end: '03:15' },
            },
            lines: [
              { id: 'loc-c1-udp', name: '内网 UDPxy 组播原画', decodedRes: '1920×1080', qualityTier: '原画组播', bitrateMbps: 11.8, speedRangeKB: [1420, 1960] },
              { id: 'loc-c1-bak', name: '内网备线 HLS', decodedRes: '1280×720', qualityTier: '高清', bitrateMbps: 4.2, speedRangeKB: [520, 740] },
            ],
          },
          {
            id: 'loc-cctv6',
            number: 6,
            name: 'CCTV-6 电影',
            logoText: 'C6',
            hasLogo: true,
            cover: `${MEDIA_BASE}/drama-silent-train.jpg`,
            supportsCatchup: false,
            epg: {
              current: { title: '佳片有约 · 夜行列车修复版', start: '00:40', end: '02:45', progress: 0.48 },
              next: { title: '世界电影之旅', start: '02:45', end: '03:30' },
            },
            lines: [
              { id: 'loc-c6-1', name: '内网电影专线', decodedRes: '1920×1080', qualityTier: '1080p', bitrateMbps: 7.9, speedRangeKB: [960, 1340] },
            ],
          },
        ],
      },
      {
        id: 'grp-b-4k',
        name: '4K 实验与无节目单频道',
        channels: [
          {
            id: 'loc-4k-demo',
            number: 40,
            name: 'CCTV-4K 超高清',
            logoText: '4K',
            hasLogo: true,
            cover: `${MEDIA_BASE}/drama-harbor.jpg`,
            supportsCatchup: false,
            epg: null,
            lines: [
              { id: 'loc-4k-1', name: '内网 4K HEVC 50fps', decodedRes: '3840×2160', qualityTier: '4K HDR', bitrateMbps: 24.5, speedRangeKB: [2980, 3850] },
            ],
          },
        ],
      },
    ],
  },
];

export function findLiveRoomById(id) {
  return LIVE_ROOMS.find((r) => r.id === id) || LIVE_ROOMS[0];
}

export function flattenSourceChannels(source) {
  if (!source) return [];
  const out = [];
  for (const g of source.groups || []) {
    for (const ch of g.channels || []) {
      out.push({ ...ch, groupId: g.id, groupName: g.name, sourceId: source.id, sourceName: source.name });
    }
  }
  return out;
}
