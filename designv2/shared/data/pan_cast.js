/**
 * Irisoptic v2 — Cloud Drive Auth Evidence (9 Drives) & Cast Devices & LAN Mobile Input
 * Strictly grounded in docs/pan-auth-evidence/ and docs/product-behavior.md
 */

export const PAN_PROVIDERS = [
  {
    id: 'quark',
    name: '夸克网盘',
    supportedMethods: ['qr', 'cookie'],
    methodLabels: ['夸克 App 扫码', '手填 Cookie'],
    manualFieldLabel: 'Cookie 字符串',
    evidenceNote: '客户端本机加密保存；支持扫码模拟与手填 Cookie；清理临时副本仅限 IrisopticTemp 归属文件 ID。',
  },
  {
    id: 'aliyun',
    name: '阿里云盘',
    supportedMethods: ['qr', 'oauth'],
    methodLabels: ['阿里云盘 / 微信扫码', 'OAuth 授权码 (PKCE)'],
    manualFieldLabel: null, // Per evidence: no official third-party cookie import contract
    evidenceNote: '官方开放平台支持 OAuth (PKCE) 与手机扫码轮询；不支持违规外部直链导出。',
  },
  {
    id: 'uc',
    name: 'UC 网盘',
    supportedMethods: ['qr', 'cookie'],
    methodLabels: ['UC App 扫码', '手填 Cookie'],
    manualFieldLabel: 'Cookie 字符串',
    evidenceNote: '复用夸克类目转存与按文件 ID 定向临时副本清理机制。',
  },
  {
    id: 'baidu',
    name: '百度网盘',
    supportedMethods: ['qr', 'oauth', 'cookie'],
    methodLabels: ['设备码扫码', 'OAuth 授权', '手填 BDUSS / STOKEN'],
    manualFieldLabel: 'BDUSS / STOKEN',
    evidenceNote: '开放平台支持 OAuth 与设备码；外部分享转存受平台开放范围约束。',
  },
  {
    id: 'p115',
    name: '115 网盘',
    supportedMethods: ['qr', 'oauth', 'cookie'],
    methodLabels: ['115 App 扫码 (PKCE)', 'OAuth 授权', '手填 UID/CID/SEID'],
    manualFieldLabel: 'UID / CID / SEID / KID',
    evidenceNote: '支持扫码 PKCE；空间不足时仅清理本机记录的应用临时副本，绝不清用户自有回收站。',
  },
  {
    id: 'xunlei',
    name: '迅雷云盘',
    supportedMethods: ['token'],
    methodLabels: ['Refresh Token / 凭证手填'],
    manualFieldLabel: 'Refresh Token / 会话凭证',
    evidenceNote: '官方未提供独立第三方云盘 OAuth/设备码，仅提供驱动支持的凭证填写与校验。',
  },
  {
    id: 'p189',
    name: '天翼云盘',
    supportedMethods: ['qr', 'cookie'],
    methodLabels: ['天翼 App 家庭扫码', '手填会话凭证'],
    manualFieldLabel: 'access_token / Cookie',
    evidenceNote: '支持 FAMILY_TV 会话扫码换取 access_token。',
  },
  {
    id: 'p123',
    name: '123 云盘',
    supportedMethods: ['token'],
    methodLabels: ['Token / 账号凭证'],
    manualFieldLabel: 'Bearer Token',
    evidenceNote: '企业 OAuth 需审核；个人演示提供本机令牌验证路径。',
  },
  {
    id: 'p139',
    name: '中国移动云盘',
    supportedMethods: ['oauth', 'cookie'],
    methodLabels: ['移动开放中间页（短信/取号）', '手填会话'],
    manualFieldLabel: 'Authorization / Cookie',
    evidenceNote: '不提供未经证实的消费者网页扫码直出开放令牌。',
  },
];

export const CAST_DEVICES = [
  {
    id: 'dev-iris-tv',
    name: '客厅 · Irisoptic TV',
    kind: 'irisoptic-tv',
    kindLabel: 'Irisoptic 接收端',
    reportsProgress: true,
    supportsTvSwitch: true,
    ip: '192.168.1.42',
    status: 'ready',
  },
  {
    id: 'dev-dlna-sony',
    name: '卧室 · Sony Bravia XR (DLNA)',
    kind: 'dlna',
    kindLabel: 'DLNA 电视',
    reportsProgress: false, // Demonstrates receiver without reliable progress reporting!
    supportsTvSwitch: false,
    ip: '192.168.1.58',
    status: 'ready',
  },
  {
    id: 'dev-iris-win',
    name: '书房 · Windows 桌面（接收端）',
    kind: 'irisoptic-desktop',
    kindLabel: 'Irisoptic Windows 接收端（联调演示）',
    reportsProgress: true,
    supportsTvSwitch: true,
    ip: '192.168.1.16',
    status: 'ready',
  },
  {
    id: 'dev-fail-tv',
    name: '会议室 · 离线测试屏',
    kind: 'dlna',
    kindLabel: 'DLNA（模拟连接失败）',
    reportsProgress: false,
    supportsTvSwitch: false,
    ip: '192.168.1.99',
    status: 'unreachable',
  },
];

export const LAN_MOBILE_INPUT_PRESETS = [
  { label: '中文长片名', text: '潮汐之镜' },
  { label: '无资料短剧', text: '城南旧事·七日回响' },
  { label: '日英混合冷门词', text: 'Frieren 葬送的芙莉莲' },
  { label: '日文原名', text: '星空観測部の午後' },
];
