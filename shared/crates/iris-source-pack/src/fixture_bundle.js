let sites = [];
const card = { vod_id: 'series-7', vod_name: '样本剧' };
const page = (pg, items, pagecount = 1) => ({ page: pg, pagecount, list: items });
const searchSamples = {
  a: ['极地日记', '星空旅行第二季'],
  b: ['重看星空旅行特辑', '星空旅行（2024）', '星空之旅'],
  c: ['雨夜日记'],
  e: []
};
const shareUrl = 'https://pan.quark.cn/s/fixture-share?pwd=demo';
globalThis.__IRIS_SOURCES__ = {
  init(raw) { sites = JSON.parse(raw).sites; },
  getSites() { return sites; },
  home(siteKey, filter) { return { class: [{ type_id: 'tv', type_name: '剧集' }], list: [card] }; },
  category(siteKey, tid, pg, filter, ext) { return page(pg, pg === 1 && tid === 'tv' ? [card] : []); },
  async search(siteKey, wd, pg, quick) {
    if (siteKey === 'sample') return page(pg, pg === 1 && wd === card.vod_name ? [card] : []);
    if (siteKey === 'd') return { error_code: 'TIMEOUT', message: '模拟超时' };
    if (wd !== '星空旅行' || pg > (siteKey === 'a' ? 2 : 1)) return page(pg, []);
    const items = (searchSamples[siteKey] || []).map((vod_name, i) => ({vod_id: String(i + 1), vod_name}));
    return page(pg, siteKey === 'a' && pg === 2 ? items.slice(1) : items, siteKey === 'a' ? 2 : 1);
  },
  detail(siteKey, ids) {
    if (ids[0] !== card.vod_id) return { error_code: 'SITE_UNAVAILABLE', message: '条目不存在' };
    if (siteKey === 'pan') return { list: [{ ...card, vod_play_from: '网盘',
      vod_play_url: '第1集$E01#第2集$E02', shareUrl }] };
    return { list: [{ ...card, vod_play_from: '主线$$$备用',
      vod_play_url: '第1集$ep1#第2集$ep2$$$第1集$b1#第2集$b2' }] };
  },
  async play(siteKey, flag, episodeToken) {
    if (siteKey !== 'pan') {
      return { parse: 0, url: `https://media.example.invalid/${episodeToken}.m3u8`, format: 'hls' };
    }
    const outcome = await irisHost.pan.resolveShare({pan: 'quark', shareUrl, fileId: episodeToken});
    return outcome.kind === 'media' ? outcome.play : outcome;
  }
};
