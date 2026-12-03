import http from 'node:http';
import fs from 'node:fs/promises';
import path from 'node:path';
import { FAVICON_SVG, resolveStaticRoute } from './preview-data.mjs';

const WORKSPACE_ROOT = path.resolve(import.meta.dirname, '..');
const PORT = Number(process.env.PORT) || 3000;
const HOST = '0.0.0.0';

function sendJson(res, statusCode, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(statusCode, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-cache',
    'Content-Length': Buffer.byteLength(body),
  });
  res.end(body);
}

const server = http.createServer(async (req, res) => {
  const method = req.method || 'GET';
  if (method !== 'GET' && method !== 'HEAD') {
    sendJson(res, 405, { error: 'Method Not Allowed' });
    return;
  }

  let pathname = '/';
  try {
    const parsed = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`);
    pathname = parsed.pathname;
  } catch {
    sendJson(res, 400, { error: 'Bad Request' });
    return;
  }

  if (pathname === '/health' || pathname === '/api/health') {
    sendJson(res, 200, {
      status: 'ok',
      project: 'Irisoptic',
      mode: 'static-showcase',
    });
    return;
  }

  if (pathname === '/favicon.ico' || pathname === '/favicon.svg') {
    res.writeHead(200, {
      'Content-Type': 'image/svg+xml; charset=utf-8',
      'Cache-Control': 'public, max-age=3600',
    });
    res.end(method === 'HEAD' ? undefined : FAVICON_SVG);
    return;
  }

  const resolved = resolveStaticRoute(pathname, WORKSPACE_ROOT);
  if (!resolved) {
    // Fallback to showcase HTML for browser navigation paths without file extensions
    const hasExtension = path.extname(pathname) !== '';
    if (!hasExtension) {
      const indexRoute = resolveStaticRoute('/', WORKSPACE_ROOT);
      if (indexRoute) {
        try {
          const html = await fs.readFile(indexRoute.fullPath);
          res.writeHead(200, {
            'Content-Type': indexRoute.contentType,
            'Cache-Control': 'no-cache',
            'Content-Length': html.length,
          });
          res.end(method === 'HEAD' ? undefined : html);
          return;
        } catch {
          // Fall through to 404
        }
      }
    }
    sendJson(res, 404, { error: 'Not Found' });
    return;
  }

  try {
    const data = await fs.readFile(resolved.fullPath);
    res.writeHead(200, {
      'Content-Type': resolved.contentType,
      'Cache-Control': resolved.isImmutable ? 'public, max-age=86400' : 'no-cache',
      'Content-Length': data.length,
    });
    res.end(method === 'HEAD' ? undefined : data);
  } catch {
    sendJson(res, 404, { error: 'Asset Unavailable' });
  }
});

server.listen(PORT, HOST, () => {
  console.log(`Irisoptic static showcase listening on http://${HOST}:${PORT}`);
});
