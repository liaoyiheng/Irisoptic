import http from 'node:http';

const PORT = Number(process.env.PORT || 3000);
const HOST = '0.0.0.0';

const HTML = `<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>Irisoptic — 原生项目预览占位页</title>
  <style>
    :root { color-scheme: dark; }
    * { box-sizing: border-box; margin: 0; padding: 0; }
    body {
      min-height: 100vh;
      display: grid;
      place-items: center;
      background: #0b0d12;
      color: #e6eaf2;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
      padding: 24px;
    }
    main {
      width: 100%;
      max-width: 560px;
      border: 1px solid #1f2633;
      border-radius: 14px;
      background: #121620;
      padding: 28px;
    }
    h1 { font-size: 20px; font-weight: 600; letter-spacing: -0.01em; margin-bottom: 10px; }
    p { font-size: 14px; line-height: 1.65; color: #9aa4b6; margin-bottom: 18px; }
    pre {
      background: #0a0d14;
      border: 1px solid #1d2432;
      border-radius: 10px;
      padding: 14px 16px;
      font-size: 12.5px;
      line-height: 1.6;
      color: #cfd8e8;
      overflow-x: auto;
    }
  </style>
</head>
<body>
  <main>
    <h1>Irisoptic 原生客户端工作区</h1>
    <p>
      当前仓库为 Rust 核心（shared/）+ Android（apps/android/）+ Windows Qt/C++（apps/desktop/）原生项目，无 Web 运行界面。此页面仅用于占位以保持预览服务正常启动。
    </p>
    <pre>cargo test -p iris-net -p iris-pan -p iris-core
./gradlew :player:testDebugUnitTest :feature-state:testDebugUnitTest</pre>
  </main>
</body>
</html>`;

const server = http.createServer((req, res) => {
  if (req.url === '/healthz') {
    res.writeHead(200, { 'Content-Type': 'text/plain; charset=utf-8' });
    res.end('ok');
    return;
  }
  res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
  res.end(HTML);
});

server.listen(PORT, HOST, () => {
  console.log(`Irisoptic preview placeholder listening on http://${HOST}:${PORT}`);
});
