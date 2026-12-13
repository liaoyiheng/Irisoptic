/**
 * Irisoptic v2 — VOD Source Pack v1 & Multi-Site Staggered Search Data
 * Demonstrates:
 *  - Single active Source Pack containing multiple sites
 *  - Staggered site return order, timeout, empty result, and slow exact-match site arriving late
 *  - Same title on Site A & Site B (independent source favorites & independent per-site history)
 *  - Same-episode seekable line switch vs ambiguous episode mapping (user picks episode)
 *  - Cloud drive protected lines (Quark / Aliyun / 115 / Baidu) + whole-season placeholder before auth
 *  - Short drama without TMDB/Bangumi metadata (classifies into Drama continue-watching)
 */

import { MEDIA_BASE } from './catalog.js';

export const DEMO_SOURCE_PACK = {
  id: 'pack-iris-community-v1',
  name: '社区影音聚合源包 v1.4（演示）',
  url: 'https://demo.irisoptic.local/source-pack/v1/manifest.json',
  version: '1.4.2',
  updatedAt: '2026-12-05 20:15',
  sites: [
    { id: 'site-xinghai', name: '星海影视站', type: 'direct', latencyMs: 260, reliability: 'fast' },
    { id: 'site-yuncang', name: '云仓网盘站', type: 'pan', latencyMs: 520, reliability: 'pan' },
    { id: 'site-jiguang', name: '极光直连站', type: 'direct', latencyMs: 420, reliability: 'fast' },
    { id: 'site-manbo', name: '慢波典藏站', type: 'direct', latencyMs: 1450, reliability: 'slow-exact' },
    { id: 'site-chaoshi', name: '边缘超时站', type: 'direct', latencyMs: 1800, reliability: 'timeout' },
  ],
};

function makeEpisodes(count, prefix = '第', suffix = '集', durationSec = 2880) {
  return Array.from({ length: count }, (_, idx) => ({
    ep: idx + 1,
    label: `${prefix}${String(idx + 1).padStart(2, '0')}${suffix}`,
    durationSec,
  }));
}

/**
 * Each VOD source entry belongs to a specific site (`siteId`).
 * `matchLevel`: 3 = exact title match, 2 = strong prefix/substring match, 1 = loose/related match.
 */
export const VOD_SOURCE_ENTRIES = [
  // ---- 《潮汐之镜》 across Site A (星海), Site B (云仓网盘), and Slow Exact Site (慢波典藏) ----
  {
    entryId: 'src-xinghai-beacon',
    siteId: 'site-xinghai',
    siteName: '星海影视站',
    workId: 'tmdb-beacon',
    sectionHint: 'drama',
    title: '潮汐之镜（全 16 集更新中）',
    cleanTitle: '潮汐之镜',
    matchKeywords: ['潮汐之镜', '潮汐', 'cxzj', 'mirror'],
    matchLevel: 2,
    year: '2025',
    remarks: '更新至 16 集 · 4K/1080p',
    cover: `${MEDIA_BASE}/drama-beacon.jpg`,
    backdrop: `${MEDIA_BASE}/drama-harbor.jpg`,
    brightScene: false,
    lines: [
      {
        id: 'line-xh-4k',
        name: '主线 · 光学 CDN 4K',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '4K 原画',
        decodedRes: '3840×2160',
        codec: 'HEVC / Main10 · 24fps',
        audioCodec: 'EAC3 5.1 · 国语',
        hwDecode: '硬解 (D3D11 / MediaCodec)',
        bitrateMbps: 14.8,
        speedRangeKB: [2400, 4800],
        episodes: makeEpisodes(16, '第', '集', 2880),
      },
      {
        id: 'line-xh-1080',
        name: '备线 · 极速 1080p',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '1080p 高码',
        decodedRes: '1920×1080',
        codec: 'H.264 High · 24fps',
        audioCodec: 'AAC Stereo · 国语',
        hwDecode: '硬解',
        bitrateMbps: 6.2,
        speedRangeKB: [1200, 2600],
        episodes: makeEpisodes(16, '第', '集', 2880),
      },
      {
        id: 'line-xh-split',
        name: '海外剪辑线（集数编排不同）',
        seekable: true,
        exactEpisodeMap: false, // Ambiguous episode mapping -> user must pick episode when switching here!
        qualityTier: '1080p',
        decodedRes: '1920×1080',
        codec: 'H.264 · 24fps',
        audioCodec: 'AAC · 国/英双语',
        hwDecode: '硬解',
        bitrateMbps: 5.4,
        speedRangeKB: [980, 1800],
        episodes: [
          { ep: 1, label: 'Vol.1 (合集 1-2)', durationSec: 5400 },
          { ep: 2, label: 'Vol.2 (合集 3-4)', durationSec: 5320 },
          { ep: 3, label: 'Vol.3 (合集 5-6)', durationSec: 5280 },
          { ep: 4, label: 'Vol.4 (合集 7-8)', durationSec: 5410 },
        ],
      },
      {
        id: 'line-xh-fail',
        name: '故障测试线（模拟解析失败）',
        seekable: true,
        exactEpisodeMap: true,
        failMode: 'stream_error',
        qualityTier: '1080p',
        decodedRes: null,
        episodes: makeEpisodes(16, '第', '集', 2880),
      },
    ],
  },
  {
    entryId: 'src-yuncang-beacon',
    siteId: 'site-yuncang',
    siteName: '云仓网盘站',
    workId: 'tmdb-beacon',
    sectionHint: 'drama',
    title: '潮汐之镜 [夸克/阿里高码原盘]',
    cleanTitle: '潮汐之镜',
    matchKeywords: ['潮汐之镜', '潮汐', 'cxzj'],
    matchLevel: 2,
    year: '2025',
    remarks: '夸克 4K HDR · 阿里云盘整季包',
    cover: `${MEDIA_BASE}/drama-harbor.jpg`,
    backdrop: `${MEDIA_BASE}/drama-harbor.jpg`,
    brightScene: false,
    lines: [
      {
        id: 'line-yc-quark',
        name: '夸克网盘 · 4K HDR 精确单集',
        panId: 'quark',
        panRequiresAuth: true,
        wholeSeasonPlaceholder: false, // Exact episode retry after auth
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '4K HDR 原盘',
        decodedRes: '3840×2160',
        codec: 'HEVC Dolby Vision · 24fps',
        audioCodec: 'TrueHD Atmos · 国语',
        hwDecode: '硬解',
        bitrateMbps: 22.4,
        speedRangeKB: [4100, 7600],
        episodes: makeEpisodes(16, '第', '集', 2880),
      },
      {
        id: 'line-yc-aliyun-season',
        name: '阿里云盘 · 整季共享包（授权后展开选集）',
        panId: 'aliyun',
        panRequiresAuth: true,
        wholeSeasonPlaceholder: true, // Before auth only shows whole season placeholder; after auth expands episodes!
        seekable: true,
        exactEpisodeMap: false,
        qualityTier: '4K Remux',
        decodedRes: '3840×2160',
        codec: 'HEVC · 24fps',
        audioCodec: 'DTS-HD · 国语',
        hwDecode: '硬解',
        bitrateMbps: 18.9,
        speedRangeKB: [3200, 6200],
        episodes: makeEpisodes(16, 'S01E', '', 2880),
      },
      {
        id: 'line-yc-baidu-expired',
        name: '百度网盘 · 失效分享测试线',
        panId: 'baidu',
        panRequiresAuth: false,
        failMode: 'share_expired',
        qualityTier: '1080p',
        episodes: makeEpisodes(16, '第', '集', 2880),
      },
      {
        id: 'line-yc-115-quota',
        name: '115网盘 · 空间不足测试线',
        panId: 'p115',
        panRequiresAuth: true,
        failMode: 'quota_full',
        qualityTier: '4K 原盘',
        episodes: makeEpisodes(16, '第', '集', 2880),
      },
    ],
  },
  {
    entryId: 'src-manbo-beacon-exact',
    siteId: 'site-manbo',
    siteName: '慢波典藏站',
    workId: 'tmdb-beacon',
    sectionHint: 'drama',
    title: '潮汐之镜',
    cleanTitle: '潮汐之镜',
    matchKeywords: ['潮汐之镜', '潮汐', 'cxzj'],
    matchLevel: 3, // Exact title match arriving later -> rises above looser matches without stealing focus!
    year: '2025',
    remarks: '蓝光典藏 · 慢站精准匹配',
    cover: `${MEDIA_BASE}/drama-beacon.jpg`,
    backdrop: `${MEDIA_BASE}/drama-harbor.jpg`,
    brightScene: false,
    lines: [
      {
        id: 'line-mb-bd',
        name: '典藏蓝光线 · 杜比视界',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '蓝光原盘',
        decodedRes: '3840×2160',
        codec: 'HEVC 10bit · 24fps',
        audioCodec: 'FLAC 5.1 · 国语',
        hwDecode: '硬解',
        bitrateMbps: 19.6,
        speedRangeKB: [3100, 5400],
        episodes: makeEpisodes(16, '第', '集', 2880),
      },
    ],
  },

  // ---- 《白昼海岸线》 (Bright Scene Test Movie) ----
  {
    entryId: 'src-jiguang-sunlit',
    siteId: 'site-jiguang',
    siteName: '极光直连站',
    workId: 'tmdb-sunlit',
    sectionHint: 'drama',
    title: '白昼海岸线',
    cleanTitle: '白昼海岸线',
    matchKeywords: ['白昼海岸线', '白昼', 'bzhax'],
    matchLevel: 3,
    year: '2025',
    remarks: 'HD 1080p · 中法双字',
    cover: `${MEDIA_BASE}/drama-sunlit.jpg`,
    backdrop: `${MEDIA_BASE}/drama-sunlit.jpg`,
    brightScene: true,
    lines: [
      {
        id: 'line-jg-sunlit',
        name: '极光高清线 · 明亮场景字幕校验',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '1080p',
        decodedRes: '1920×1080',
        codec: 'H.264 · 24fps',
        audioCodec: 'AAC · 法语原声',
        hwDecode: '硬解',
        bitrateMbps: 7.4,
        speedRangeKB: [1600, 3100],
        episodes: [{ ep: 1, label: '正片全长', durationSec: 6720 }],
      },
    ],
  },

  // ---- 《夜行北纬四十二度》 ----
  {
    entryId: 'src-xinghai-train',
    siteId: 'site-xinghai',
    siteName: '星海影视站',
    workId: 'tmdb-silent-train',
    sectionHint: 'drama',
    title: '夜行北纬四十二度',
    cleanTitle: '夜行北纬四十二度',
    matchKeywords: ['夜行北纬四十二度', '夜行', 'yxbwsed'],
    matchLevel: 3,
    year: '2024',
    remarks: '正片 · 1080p',
    cover: `${MEDIA_BASE}/drama-silent-train.jpg`,
    backdrop: `${MEDIA_BASE}/drama-silent-train.jpg`,
    brightScene: false,
    lines: [
      {
        id: 'line-xh-train',
        name: '星海主线',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '自动 · 当前 1080p',
        decodedRes: '1920×1080',
        codec: 'H.264 · 24fps',
        audioCodec: 'AAC · 日/国双语',
        hwDecode: '硬解',
        bitrateMbps: 6.8,
        speedRangeKB: [1400, 2900],
        episodes: [{ ep: 1, label: '正片全长', durationSec: 8040 }],
      },
    ],
  },

  // ---- 《极地回声：冰川纪事》 ----
  {
    entryId: 'src-jiguang-glacier',
    siteId: 'site-jiguang',
    siteName: '极光直连站',
    workId: 'tmdb-glacier',
    sectionHint: 'drama',
    title: '极地回声：冰川纪事',
    cleanTitle: '极地回声：冰川纪事',
    matchKeywords: ['极地回声', '冰川', 'jdhsbcjs'],
    matchLevel: 3,
    year: '2025',
    remarks: '全 6 集 · 4K HDR',
    cover: `${MEDIA_BASE}/drama-glacier.jpg`,
    backdrop: `${MEDIA_BASE}/drama-glacier.jpg`,
    brightScene: false,
    lines: [
      {
        id: 'line-jg-glacier',
        name: '极光 4K 纪录片专线',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '4K HDR',
        decodedRes: '3840×2160',
        codec: 'HEVC · 50fps',
        audioCodec: 'EAC3 5.1 · 英语/国语解说',
        hwDecode: '硬解',
        bitrateMbps: 16.5,
        speedRangeKB: [3000, 5800],
        episodes: makeEpisodes(6, '第', '集', 3120),
      },
    ],
  },

  // ---- 《星穹观测部的午后》 (Anime across Site A & Site B) ----
  {
    entryId: 'src-xinghai-starlight',
    siteId: 'site-xinghai',
    siteName: '星海影视站',
    workId: 'bgm-starlight',
    sectionHint: 'anime',
    title: '星穹观测部的午后 [简繁内封]',
    cleanTitle: '星穹观测部的午后',
    matchKeywords: ['星穹观测部的午后', '星穹', 'xqgcbwh'],
    matchLevel: 2,
    year: '2026',
    remarks: '更新至 09 话 · 1080p',
    cover: `${MEDIA_BASE}/anime-starlight.jpg`,
    backdrop: `${MEDIA_BASE}/anime-starlight.jpg`,
    brightScene: false,
    lines: [
      {
        id: 'line-xh-star-1',
        name: '星海番剧线 A',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '1080p 60帧',
        decodedRes: '1920×1080',
        codec: 'HEVC · 23.976fps',
        audioCodec: 'FLAC · 日语原声',
        hwDecode: '硬解',
        bitrateMbps: 5.8,
        speedRangeKB: [1100, 2400],
        episodes: makeEpisodes(9, '第', '话', 1440),
      },
      {
        id: 'line-xh-star-2',
        name: '星海备用线 B',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '画质档位：超清',
        decodedRes: null, // Demonstrates tier-only label when decoder dimensions unavailable!
        codec: 'H.264',
        audioCodec: 'AAC · 日语',
        hwDecode: '硬解',
        bitrateMbps: 4.1,
        speedRangeKB: [820, 1500],
        episodes: makeEpisodes(9, '第', '话', 1440),
      },
    ],
  },
  {
    entryId: 'src-jiguang-starlight',
    siteId: 'site-jiguang',
    siteName: '极光直连站',
    workId: 'bgm-starlight',
    sectionHint: 'anime',
    title: '星穹观测部的午后',
    cleanTitle: '星穹观测部的午后',
    matchKeywords: ['星穹观测部的午后', '星穹', 'xqgcbwh'],
    matchLevel: 3,
    year: '2026',
    remarks: '更新至 09 话 · 弹幕源',
    cover: `${MEDIA_BASE}/anime-starlight.jpg`,
    backdrop: `${MEDIA_BASE}/anime-starlight.jpg`,
    brightScene: false,
    lines: [
      {
        id: 'line-jg-star',
        name: '极光高速线',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '1080p',
        decodedRes: '1920×1080',
        codec: 'H.264 · 24fps',
        audioCodec: 'AAC · 日语',
        hwDecode: '硬解',
        bitrateMbps: 4.9,
        speedRangeKB: [1300, 2500],
        episodes: makeEpisodes(9, '第', '话', 1440),
      },
    ],
  },

  // ---- 《发条钟楼与第七位魔女》 ----
  {
    entryId: 'src-jiguang-clockwork',
    siteId: 'site-jiguang',
    siteName: '极光直连站',
    workId: 'bgm-clockwork',
    sectionHint: 'anime',
    title: '发条钟楼与第七位魔女',
    cleanTitle: '发条钟楼与第七位魔女',
    matchKeywords: ['发条钟楼与第七位魔女', '发条钟楼', 'ftzlydqwmn'],
    matchLevel: 3,
    year: '2026',
    remarks: '更新至 14 话',
    cover: `${MEDIA_BASE}/anime-clockwork.jpg`,
    backdrop: `${MEDIA_BASE}/anime-clockwork.jpg`,
    brightScene: false,
    lines: [
      {
        id: 'line-jg-cw',
        name: '极光番剧主线',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '1080p',
        decodedRes: '1920×1080',
        codec: 'HEVC · 24fps',
        audioCodec: 'AAC · 日语',
        hwDecode: '硬解',
        bitrateMbps: 5.2,
        speedRangeKB: [1100, 2100],
        episodes: makeEpisodes(14, '第', '话', 1440),
      },
    ],
  },

  // ---- 无资料库短剧：《城南旧事·七日回响》 (Unclassified -> belongs to 追剧 continue watching!) ----
  {
    entryId: 'src-xinghai-shortdrama',
    siteId: 'site-xinghai',
    siteName: '星海影视站',
    workId: null, // No TMDB/Bangumi metadata!
    sectionHint: null, // Unclassified -> contract says falls back to 'drama' continue watching
    title: '城南旧事·七日回响（竖屏短剧）',
    cleanTitle: '城南旧事·七日回响',
    matchKeywords: ['城南旧事', '七日回响', '短剧', 'cnjsqrhx'],
    matchLevel: 2,
    year: '2026',
    remarks: '全 68 集 · 无资料库长篇短剧',
    cover: null, // Tests designed placeholder cover!
    backdrop: null,
    brightScene: false,
    lines: [
      {
        id: 'line-xh-short',
        name: '短剧直连线',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '1080p',
        decodedRes: '1080×1920',
        codec: 'H.264 · 30fps',
        audioCodec: 'AAC · 国语',
        hwDecode: '硬解',
        bitrateMbps: 3.2,
        speedRangeKB: [760, 1420],
        episodes: makeEpisodes(68, '第', '集', 180),
      },
    ],
  },
  // ---- Slow site exact match for niche/cold title ----
  {
    entryId: 'src-manbo-shortdrama-exact',
    siteId: 'site-manbo',
    siteName: '慢波典藏站',
    workId: null,
    sectionHint: null,
    title: '城南旧事·七日回响',
    cleanTitle: '城南旧事·七日回响',
    matchKeywords: ['城南旧事', '七日回响', '短剧', 'cnjsqrhx'],
    matchLevel: 3, // Exact match arriving late!
    year: '2026',
    remarks: '全 68 集未删减 · 慢站精准命中',
    cover: null,
    backdrop: null,
    brightScene: false,
    lines: [
      {
        id: 'line-mb-short',
        name: '慢波高码线',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '1080p 高码',
        decodedRes: '1080×1920',
        codec: 'HEVC · 30fps',
        audioCodec: 'AAC · 国语',
        hwDecode: '硬解',
        bitrateMbps: 4.5,
        speedRangeKB: [900, 1800],
        episodes: makeEpisodes(68, '第', '集', 180),
      },
    ],
  },
  // ---- Additional realistic multi-site hits for 《潮汐之镜》 to test high-density search lists ----
  {
    entryId: 'src-jiguang-beacon-1080',
    siteId: 'site-jiguang',
    siteName: '极光直连站',
    workId: 'tmdb-beacon',
    sectionHint: 'drama',
    title: '潮汐之镜 [国粤双语 · 极光秒播]',
    cleanTitle: '潮汐之镜',
    matchKeywords: ['潮汐之镜', '潮汐', 'cxzj'],
    matchLevel: 2,
    year: '2025',
    remarks: '更新至 16 集 · 1080p 秒播',
    cover: `${MEDIA_BASE}/drama-beacon.jpg`,
    backdrop: `${MEDIA_BASE}/drama-harbor.jpg`,
    brightScene: false,
    lines: [
      {
        id: 'line-jg-bc-1',
        name: '极光 CDN 1080p',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '1080p 高清',
        decodedRes: '1920×1080',
        codec: 'H.264 · 24fps',
        audioCodec: 'AAC · 国粤双语',
        hwDecode: '硬解',
        bitrateMbps: 6.4,
        speedRangeKB: [1500, 2800],
        episodes: makeEpisodes(16, '第', '集', 2880),
      },
    ],
  },
  {
    entryId: 'src-xinghai-beacon-sp',
    siteId: 'site-xinghai',
    siteName: '星海影视站',
    workId: 'tmdb-beacon',
    sectionHint: 'drama',
    title: '潮汐之镜：东海灯塔幕后纪实特辑',
    cleanTitle: '潮汐之镜：东海灯塔幕后纪实特辑',
    matchKeywords: ['潮汐之镜', '潮汐', 'cxzj'],
    matchLevel: 1,
    year: '2025',
    remarks: '全 4 期特辑 · 1080p',
    cover: `${MEDIA_BASE}/drama-harbor.jpg`,
    backdrop: `${MEDIA_BASE}/drama-harbor.jpg`,
    brightScene: false,
    lines: [
      {
        id: 'line-xh-bc-sp',
        name: '花絮专线',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '1080p',
        decodedRes: '1920×1080',
        codec: 'H.264 · 25fps',
        audioCodec: 'AAC Stereo',
        hwDecode: '硬解',
        bitrateMbps: 4.6,
        speedRangeKB: [1100, 2100],
        episodes: makeEpisodes(4, '特辑 ', '', 1260),
      },
    ],
  },
  // ---- Cold cross-language query: Frieren ----
  {
    entryId: 'src-jiguang-frieren-loose',
    siteId: 'site-jiguang',
    siteName: '极光直连站',
    workId: null,
    sectionHint: 'anime',
    title: '芙莉莲特别篇合集',
    cleanTitle: '芙莉莲特别篇合集',
    matchKeywords: ['frieren', '芙莉莲', '葬送的芙莉莲'],
    matchLevel: 1,
    year: '2025',
    remarks: '相关结果 · 较快返回',
    cover: `${MEDIA_BASE}/anime-clockwork.jpg`,
    backdrop: `${MEDIA_BASE}/anime-clockwork.jpg`,
    brightScene: false,
    lines: [
      {
        id: 'line-jg-fr',
        name: '极光快线',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '1080p',
        decodedRes: '1920×1080',
        codec: 'H.264 · 24fps',
        audioCodec: 'AAC · 日语',
        hwDecode: '硬解',
        bitrateMbps: 4.8,
        speedRangeKB: [1200, 2100],
        episodes: makeEpisodes(4, 'SP', '', 1440),
      },
    ],
  },
  {
    entryId: 'src-manbo-frieren-exact',
    siteId: 'site-manbo',
    siteName: '慢波典藏站',
    workId: null,
    sectionHint: 'anime',
    title: 'Frieren 葬送的芙莉莲',
    cleanTitle: 'Frieren 葬送的芙莉莲',
    matchKeywords: ['frieren', '芙莉莲', '葬送的芙莉莲'],
    matchLevel: 3, // Slow exact match arrives after 1.45s!
    year: '2024',
    remarks: '全 28 话 BD · 慢站后到精准匹配',
    cover: `${MEDIA_BASE}/anime-starlight.jpg`,
    backdrop: `${MEDIA_BASE}/anime-starlight.jpg`,
    brightScene: false,
    lines: [
      {
        id: 'line-mb-fr',
        name: '典藏 BD 线',
        seekable: true,
        exactEpisodeMap: true,
        qualityTier: '1080p BD',
        decodedRes: '1920×1080',
        codec: 'HEVC 10bit · 24fps',
        audioCodec: 'FLAC · 日语',
        hwDecode: '硬解',
        bitrateMbps: 9.2,
        speedRangeKB: [2100, 3900],
        episodes: makeEpisodes(28, '第', '话', 1440),
      },
    ],
  },
];

export function findSourceEntryById(entryId) {
  return VOD_SOURCE_ENTRIES.find((e) => e.entryId === entryId) || null;
}

/**
 * Computes match tier (3=exact, 2=contains/prefix, 1=related) for sorting rule:
 * Title match level > Site arrival order > Original order within site.
 */
export function computeTitleMatchScore(entry, query) {
  const q = (query || '').trim().toLowerCase();
  if (!q) return 0;
  const clean = (entry.cleanTitle || entry.title).toLowerCase();
  const full = entry.title.toLowerCase();
  if (clean === q || full === q) return 3;
  if (clean.startsWith(q) || full.includes(q)) return 2;
  if ((entry.matchKeywords || []).some((k) => k.toLowerCase().includes(q) || q.includes(k.toLowerCase()))) {
    return entry.matchLevel || 2;
  }
  return 0;
}

/**
 * Shared Episode Range Chunking & Sort Helper for long series (e.g. 28 / 68 / 120+ episodes).
 * Prevents dumping 100+ buttons in a single flat wall on TV, Mobile, or Desktop.
 */
export function paginateEpisodes(episodes = [], { chunkIdx = null, reverse = false, pageSize = 24, activeEp = null } = {}) {
  const total = episodes.length;
  if (total <= pageSize) {
    const items = reverse ? [...episodes].reverse() : episodes;
    return { paged: false, groups: [], activeChunk: 0, items, total };
  }
  const groupCount = Math.ceil(total / pageSize);
  const groups = Array.from({ length: groupCount }, (_, i) => {
    const start = i * pageSize;
    const end = Math.min(total, start + pageSize);
    const firstNum = episodes[start]?.ep ?? start + 1;
    const lastNum = episodes[end - 1]?.ep ?? end;
    return {
      idx: i,
      label: `${String(firstNum).padStart(2, '0')}–${String(lastNum).padStart(2, '0')}`,
      start,
      end,
    };
  });

  let resolvedChunk = chunkIdx;
  if (resolvedChunk == null || resolvedChunk < 0 || resolvedChunk >= groupCount) {
    if (activeEp != null) {
      const pos = episodes.findIndex((e) => e.ep === activeEp);
      resolvedChunk = pos >= 0 ? Math.floor(pos / pageSize) : 0;
    } else {
      resolvedChunk = 0;
    }
  }

  const g = groups[resolvedChunk];
  const slice = episodes.slice(g.start, g.end);
  return {
    paged: true,
    groups,
    activeChunk: resolvedChunk,
    items: reverse ? [...slice].reverse() : slice,
    total,
  };
}
