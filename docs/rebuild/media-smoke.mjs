// Node 20+, standard library only. Serves synthetic data on loopback.
import http from 'node:http';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { once } from 'node:events';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const hash = data => createHash('sha256').update(data).digest('hex');
const marker = 'synthetic-session';
const pixels = Buffer.concat([Buffer.from('YUV4MPEG2 W16 H16 F2:1 Ip A1:1 C420jpeg\n'),
  ...[32, 160, 64, 210].flatMap(y => [Buffer.from('FRAME\n'), Buffer.alloc(256, y), Buffer.alloc(128, 128)])]);
const segment = Buffer.from('transport-contract-fixture'); // For routing checks only.
const master = '#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=8000\nlow/variant.m3u8\n';
const variant = '#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXTINF:2,\nsample.ts\n#EXT-X-ENDLIST\n';

function serveMedia(req, res, bytes, type) {
  if (req.headers['x-iris-fixture'] !== marker) { res.writeHead(403).end(); return; }
  const headers = {'Content-Type':type, 'Accept-Ranges':'bytes'};
  let start = 0, end = bytes.length - 1, status = 200;
  if (req.headers.range) {
    const match = /^bytes=(\d+)-(\d*)$/.exec(req.headers.range);
    start = match ? Number(match[1]) : -1;
    end = match?.[2] ? Math.min(Number(match[2]), end) : end;
    if (start < 0 || start > end) { res.writeHead(416, {'Content-Range':`bytes */${bytes.length}`}).end(); return; }
    status = 206; headers['Content-Range'] = `bytes ${start}-${end}/${bytes.length}`;
  }
  res.writeHead(status, {...headers,'Content-Length':end-start+1});
  res.end(req.method === 'HEAD' ? undefined : bytes.subarray(start,end+1));
}

async function fixture() {
  const siteText = JSON.stringify({sites:[{key:'sample',name:'联调站',searchable:true}]});
  const contract = readFileSync(new URL('../development/source-pack-contract.md',import.meta.url),'utf8');
  const template = contract.match(/```javascript\r?\n([\s\S]*?)\r?\n```/)[1];
  let bundle, manifest;
  const routes = new Map([['/test.y4m',[pixels,'application/octet-stream']],['/media/master.m3u8',[Buffer.from(master),'application/vnd.apple.mpegurl']],['/media/low/variant.m3u8',[Buffer.from(variant),'application/vnd.apple.mpegurl']],['/media/low/sample.ts',[segment,'video/mp2t']]]);
  const server=http.createServer((req,res)=>{
    const path=new URL(req.url,'http://localhost').pathname;
    if(routes.has(path)) { serveMedia(req,res,...routes.get(path)); return; }
    if(path==='/manifest.json' && req.headers['if-none-match']==='"demo-1"') { res.writeHead(304).end(); return; }
    const text=path==='/manifest.json'?manifest:path==='/bundle.js'?bundle:path==='/sites.json'?siteText:null;
    if(text===null) { res.writeHead(404).end(); return; }
    res.writeHead(200,{'Content-Type':path.endsWith('.js')?'application/javascript':'application/json','ETag':'"demo-1"'}).end(text);
  });
  server.listen(0,'127.0.0.1'); await once(server,'listening');
  const origin=`http://127.0.0.1:${server.address().port}`;
  const example='return { parse: 0, url: `https://media.example.invalid/${episodeToken}.m3u8`, format: \'hls\' };';
  assert.ok(template.includes(example),'update fixture mapping when the contract example changes');
  bundle=template.replace(example,`return {parse:0,url:'${origin}/test.y4m',header:{'X-Iris-Fixture':'${marker}'}};`);
  manifest=JSON.stringify({packId:'community.example',name:'离线验收',version:'smoke-1',requires:[],bundle:{url:'./bundle.js',size:Buffer.byteLength(bundle),sha256:hash(bundle)},sitesConfig:{url:'./sites.json',sha256:hash(siteText),version:'1'}});
  return {origin, close:()=>server.close()};
}

async function verify(playUrl, playlistUrl, viaProxy) {
  const headers=viaProxy?{}:{'X-Iris-Fixture':marker};
  let res=await fetch(playUrl,{method:'HEAD',headers}); assert.equal(res.status,200); assert.equal(Number(res.headers.get('content-length')),pixels.length);
  res=await fetch(playUrl,{headers:{...headers,Range:'bytes=4-11'}}); assert.equal(res.status,206);assert.equal(res.headers.get('content-range'),`bytes 4-11/${pixels.length}`);assert.deepEqual(Buffer.from(await res.arrayBuffer()),pixels.subarray(4,12));
  res=await fetch(playUrl,{headers});assert.equal(res.status,200);assert.equal(hash(Buffer.from(await res.arrayBuffer())),hash(pixels));
  let url=new URL(playlistUrl);
  for(let level=0;level<2;level++){
    res=await fetch(url,{headers});assert.equal(res.status,200);
    const lines=(await res.text()).split(/\r?\n/);assert.equal(lines[0],'#EXTM3U');
    const child=lines.find(line=>line && !line.startsWith('#'));assert.ok(child);
    url=new URL(child,url);if(viaProxy) assert.equal(url.origin,new URL(playlistUrl).origin,'subresources must remain at the proxy');
  }
  res=await fetch(url,{headers});assert.equal(res.status,200);assert.deepEqual(Buffer.from(await res.arrayBuffer()),segment);
  console.log(`PASS ${viaProxy?'target proxy':'fixture origin'}: HEAD, Range 206 and bytes, complete video, master -> variant -> segment`);
}

async function main(){
  const [mode='self-test',a,b]=process.argv.slice(2);
  if(mode==='check-proxy'){if(!a||!b) throw Error('usage: check-proxy VIDEO_PROXY_URL HLS_PROXY_URL');await verify(a,b,true);return;}
  assert.ok(['serve','self-test'].includes(mode),'use self-test, serve, or check-proxy');
  const f=await fixture();
  if(mode==='serve'){console.log(`manifest ${f.origin}/manifest.json\nvideo ${f.origin}/test.y4m\nhls ${f.origin}/media/master.m3u8\nupstream header X-Iris-Fixture: ${marker}`);return;}
  try{
    const manifestURL=f.origin+'/manifest.json';const r=await fetch(manifestURL);assert.equal(r.status,200);const manifest=await r.json();
    assert.equal((await fetch(manifestURL,{headers:{'If-None-Match':r.headers.get('etag')}})).status,304);
    const bundle=Buffer.from(await (await fetch(new URL(manifest.bundle.url,manifestURL))).arrayBuffer());
    const sites=await (await fetch(new URL(manifest.sitesConfig.url,manifestURL))).text();
    assert.equal(hash(bundle),manifest.bundle.sha256);assert.equal(bundle.length,manifest.bundle.size);assert.equal(hash(sites),manifest.sitesConfig.sha256);
    const ctx=vm.createContext({});vm.runInContext(bundle.toString(),ctx,{timeout:500});const api=ctx.__IRIS_SOURCES__;
    api.init(sites);const site=api.getSites()[0].key;assert.equal(api.home(site,false).class[0].type_id,'tv');assert.equal(api.category(site,'tv',2,false,{}).list.length,0);
    const card=api.search(site,'样本剧',1,false).list[0];const d=api.detail(site,[card.vod_id]).list[0];const episode=d.vod_play_url.split('$$$')[0].split('#')[1].split('$')[1];assert.equal(episode,'ep2');
    const result=api.play(site,d.vod_play_from.split('$$$')[0],episode);assert.equal((await fetch(result.url)).status,403);assert.equal(result.header['X-Iris-Fixture'],marker);
    await verify(result.url,f.origin+'/media/master.m3u8',false);
    console.log('PASS: manifest 200/304, artifact bytes/hash, seven source methods, selected ep2, missing-header 403');
  }finally{f.close();}
}
main().catch(e=>{console.error(e.message);process.exitCode=1;});
