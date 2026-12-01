//! Built-in minimal HTML remote controller served at `GET /`.

use crate::dlna::escape_xml;

/// Renders a self-contained browser remote page for pushing URLs, entering search text,
/// and sending playback control commands over the LAN.
pub fn render_remote_html(device_name: &str) -> String {
    let safe_name = escape_xml(device_name);
    format!(
        r#"<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1" />
<title>{safe_name} - Irisoptic Remote</title>
<style>
  :root {{ color-scheme: dark; font-family: system-ui, -apple-system, sans-serif; }}
  body {{ margin: 0; padding: 20px; background: #101419; color: #e8edf2; max-width: 640px; margin-inline: auto; }}
  h1 {{ font-size: 1.25rem; margin: 0 0 16px; }}
  section {{ background: #182028; border: 1px solid #26323e; border-radius: 10px; padding: 14px; margin-bottom: 14px; }}
  h2 {{ font-size: 0.95rem; margin: 0 0 10px; color: #9db4c8; }}
  input, button {{ font: inherit; border-radius: 8px; border: 1px solid #304152; padding: 8px 12px; }}
  input {{ width: 100%; box-sizing: border-box; background: #0f151b; color: #e8edf2; margin-bottom: 8px; }}
  button {{ background: #235789; color: #fff; cursor: pointer; }}
  button:hover {{ background: #2d6ca8; }}
  .grid {{ display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; }}
  #status {{ min-height: 1.2em; font-size: 0.85rem; color: #7cd4a6; margin-top: 8px; }}
</style>
</head>
<body>
  <h1>{safe_name} · 局域网遥控</h1>
  <section>
    <h2>推送配置 / 媒体链接</h2>
    <input id="push-url" type="url" placeholder="https://example.invalid/config.json 或视频流地址" />
    <input id="push-title" type="text" placeholder="名称 / 标题（可选）" />
    <div class="grid">
      <button onclick="pushUrl('config_url')">推送配置</button>
      <button onclick="pushUrl('media_url')">推送播放</button>
      <button onclick="sendText()">发送搜索词</button>
    </div>
  </section>
  <section>
    <h2>播放控制</h2>
    <div class="grid">
      <button onclick="sendCmd('play')">播放</button>
      <button onclick="sendCmd('pause')">暂停</button>
      <button onclick="sendCmd('toggle')">播放/暂停</button>
      <button onclick="sendCmd('seek_delta_ms', -15000)">快退 15s</button>
      <button onclick="sendCmd('stop')">停止</button>
      <button onclick="sendCmd('seek_delta_ms', 15000)">快进 15s</button>
      <button onclick="sendCmd('volume_delta', -5)">音量 -</button>
      <button onclick="sendCmd('volume_delta', 5)">音量 +</button>
    </div>
  </section>
  <div id="status"></div>
<script>
async function postJson(path, body) {{
  const res = await fetch(path, {{
    method: 'POST',
    headers: {{ 'Content-Type': 'application/json' }},
    body: JSON.stringify(body),
  }});
  const status = document.getElementById('status');
  status.textContent = res.ok ? '已发送: ' + path : '发送失败: HTTP ' + res.status;
}}
function pushUrl(kind) {{
  const url = document.getElementById('push-url').value.trim();
  const title = document.getElementById('push-title').value.trim();
  if (!url) return;
  const payload = kind === 'config_url'
    ? {{ kind: 'config_url', url, name: title || null }}
    : {{ kind: 'media_url', url, title: title || null, headers: [] }};
  postJson('/api/push', payload);
}}
function sendText() {{
  const text = document.getElementById('push-url').value.trim();
  if (!text) return;
  postJson('/api/remote', {{ action: 'input_text', value: text }});
}}
function sendCmd(action, value) {{
  const payload = value === undefined ? {{ action }} : {{ action, value }};
  postJson('/api/remote', payload);
}}
</script>
</body>
</html>
"#
    )
}
