#!/usr/bin/env node
/**
 * Irisoptic v2 Prototype Local Server (Zero Dependencies)
 * Serves all three independent platform entries:
 *   - http://127.0.0.1:4173/mobile/   (Android Phone & Tablet)
 *   - http://127.0.0.1:4173/tv/       (Android TV 10-foot Remote)
 *   - http://127.0.0.1:4173/desktop/  (Windows Desktop Window)
 *   - http://127.0.0.1:4173/          (Quick Entry Index)
 */
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const PORT = Number(process.env.PORT || process.argv[2] || 4173);
const HOST = process.env.HOST || '127.0.0.1';

const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.webp': 'image/webp',
  '.ico': 'image/x-icon',
  '.md': 'text/markdown; charset=utf-8',
  '.txt': 'text/plain; charset=utf-8',
  '.xml': 'application/xml; charset=utf-8',
  '.m3u': 'audio/x-mpegurl; charset=utf-8',
};

function safeResolve(reqUrl) {
  const urlObj = new URL(reqUrl, `http://${HOST}:${PORT}`);
  let pathname = decodeURIComponent(urlObj.pathname);
  if (pathname === '/' || pathname === '') {
    const portal = path.join(__dirname, 'index.html');
    if (fs.existsSync(portal)) return portal;
    return { redirect: '/tv/' };
  }
  // Redirect /mobile -> /mobile/ so relative imports work cleanly
  if (['/mobile', '/tv', '/desktop'].includes(pathname)) {
    return { redirect: `${pathname}/` };
  }
  const normalized = path.normalize(pathname).replace(/^(\.\.[/\\])+/, '');
  let target = path.join(__dirname, normalized);
  if (!target.startsWith(__dirname)) {
    return null;
  }
  if (fs.existsSync(target) && fs.statSync(target).isDirectory()) {
    target = path.join(target, 'index.html');
  }
  return target;
}

const server = http.createServer((req, res) => {
  const resolved = safeResolve(req.url || '/');
  if (!resolved) {
    res.writeHead(403, { 'Content-Type': 'text/plain; charset=utf-8' });
    res.end('Forbidden');
    return;
  }
  if (typeof resolved === 'object' && resolved.redirect) {
    res.writeHead(302, { Location: resolved.redirect });
    res.end();
    return;
  }
  fs.readFile(resolved, (err, data) => {
    if (err) {
      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end(`Not Found: ${req.url}`);
      return;
    }
    const ext = path.extname(resolved).toLowerCase();
    const isStaticAsset = ['.jpg', '.jpeg', '.png', '.webp', '.svg', '.ico'].includes(ext);
    res.writeHead(200, {
      'Content-Type': MIME_TYPES[ext] || 'application/octet-stream',
      'Cache-Control': isStaticAsset ? 'public, max-age=86400, immutable' : 'no-cache',
    });
    res.end(data);
  });
});

server.listen(PORT, HOST, () => {
  console.log(`\n  Irisoptic v2 Interactive Prototypes running at:\n`);
  console.log(`  Portal   http://${HOST}:${PORT}/`);
  console.log(`  Mobile   http://${HOST}:${PORT}/mobile/`);
  console.log(`  TV       http://${HOST}:${PORT}/tv/`);
  console.log(`  Desktop  http://${HOST}:${PORT}/desktop/\n`);
});
