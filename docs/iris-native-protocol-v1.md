# Irisoptic 自建源协议规范（IrisNative v1）

本文只描述 `SourceProtocol::IrisNative` v1 的 HTTP/JSON 适配器。用户在产品中填写的点播源包订阅遵循独立的 [Source Pack manifest 与宿主契约](integrations/playback-services.md)。实现资料搜索、直播或电视订阅请从[外部接入开发手册](integrations/README.md)进入。
设计原则：**服务端负责抓取、解析与鉴权，客户端零第三方代码执行、零正则猜测，Android 与 Windows 两端通过统一 `SourceAdapter` 接入。**

## 1. 通用约定

- **编码**：所有响应均为 UTF-8（无 BOM）JSON，`Content-Type: application/json; charset=utf-8`。
- **协议版本头**：客户端所有请求均携带请求头 `X-Iris-Protocol: 1`。
- **路径前缀**：所有端点均相对于源配置的 `base_url`（末尾 `/` 会被客户端自动归一化）。
- **版本兼容性**：
  - `protocol_version` 为协议大版本号，当前客户端支持 `1`。
  - 当服务端返回 `protocol_version == 0` 或 `protocol_version > 1` 时，客户端拒绝接入并返回 `IrisError::NotSupported`。

## 2. 端点清单

| 方法与路径 | 说明 |
| --- | --- |
| `GET /v1/manifest` | 返回协议版本、源标识与能力声明 |
| `GET /v1/home` | 返回首页分类、筛选组与推荐列表 |
| `GET /v1/list?category=<id>&page=<n>&filters=<urlencoded_json>` | 返回分页分类列表 |
| `GET /v1/search?q=<kw>&page=<n>` | 返回分页搜索结果 |
| `GET /v1/detail/<item_id>` | 返回详情、多线路、剧集与可选片头片尾跳过时长 |
| `GET /v1/resolve?item=<id>&line=<line_key>&episode=<ep_key>&token=<token>` | 解析单集播放直链、请求头、字幕、弹幕与鉴权状态 |

## 3. 请求参数与响应 JSON 结构

### 3.1 `GET /v1/manifest`

```json
{
  "protocol_version": 1,
  "source_id": "iris-demo-source",
  "name": "Irisoptic Demo Native Source",
  "base_url": "https://native.example.invalid/api",
  "capabilities": {
    "home": true,
    "list": true,
    "search": true,
    "filters": true,
    "danmaku": true,
    "subtitles": true,
    "skip_intro_outro": true,
    "auth_mode": "optional"
  }
}
```

- `capabilities.auth_mode` 取值：`"none"` | `"optional"` | `"required"`。

### 3.2 `GET /v1/home`

```json
{
  "categories": [
    { "id": "movie", "name": "电影" }
  ],
  "filters": {
    "movie": [
      {
        "key": "year",
        "name": "年份",
        "options": [
          { "label": "2026", "value": "2026" }
        ]
      }
    ]
  },
  "recommendations": [
    {
      "id": "m1",
      "title": "星际归航",
      "poster_url": "https://cdn.example.invalid/poster/m1.jpg",
      "remarks": "4K",
      "year": "2026",
      "is_folder": false
    }
  ]
}
```

### 3.3 `GET /v1/list`

查询参数：
- `category`（必填）：分类 ID。
- `page`（必填）：页码，从 `1` 开始。
- `filters`（必填）：URL 编码后的 JSON 对象（如 `{}` 或 `{"year":"2026","area":"中国"}`）。

响应：
```json
{
  "page": 2,
  "page_count": 5,
  "items": [
    {
      "id": "m2",
      "title": "深海回响",
      "poster_url": null,
      "remarks": "HD",
      "year": "2026",
      "is_folder": false
    }
  ]
}
```

### 3.4 `GET /v1/search`

查询参数：
- `q`（必填）：搜索关键词（URL 编码）。
- `page`（必填）：页码，从 `1` 开始。

响应结构同 `/v1/list`。

### 3.5 `GET /v1/detail/<item_id>`

路径参数：
- `<item_id>`：媒体唯一 ID（URL 路径段编码）。

响应：
```json
{
  "id": "m1",
  "title": "星际归航",
  "poster_url": "https://cdn.example.invalid/poster/m1.jpg",
  "remarks": "更新至第12集",
  "year": "2026",
  "area": "中国",
  "actors": "演员A, 演员B",
  "director": "导演A",
  "description": "简介文本",
  "lines": [
    {
      "key": "main",
      "name": "主线路",
      "episodes": [
        { "key": "ep1", "name": "第1集", "token": "tok-1" }
      ]
    }
  ],
  "skip_intro_ms": 90000,
  "skip_outro_ms": 120000
}
```

- `skip_intro_ms` 与 `skip_outro_ms` 均为可选字段（单位毫秒）。

### 3.6 `GET /v1/resolve`

查询参数：
- `item`（必填）：媒体 ID。
- `line`（必填）：线路 `key`。
- `episode`（必填）：剧集 `key`。
- `token`（必填）：剧集 `token`。

响应：
```json
{
  "url": "https://cdn.example.invalid/v/m1.m3u8",
  "headers": {
    "Referer": "https://native.example.invalid/"
  },
  "subtitles": [
    {
      "url": "https://cdn.example.invalid/sub/zh.vtt",
      "title": "中文",
      "language": "zh",
      "format": "vtt"
    }
  ],
  "format_hint": "hls",
  "danmaku_url": "https://native.example.invalid/dm/m1.xml",
  "requires_auth": false
}
```

- 若 `requires_auth == true`，客户端不会尝试播放 `url`，而是返回 `ResolveOutcome::Unsupported { reason: "auth_required" }`，由上层触发按需授权流程。
- `format_hint` 可选（如 `"hls"`、`"mp4"`、`"dash"`、`"flv"`）；省略时客户端按 URL 后缀自动推断。
- `danmaku_url` 可选；提供时供上层弹幕加载器消费。

## 4. 错误码约定

服务端出错时返回非 `2xx` HTTP 状态码，建议携带统一错误 JSON：

```json
{
  "code": "AUTH_REQUIRED",
  "message": "access token expired or missing"
}
```

| HTTP 状态码 | 建议 `code` | 含义与客户端处理 |
| --- | --- | --- |
| `400` | `INVALID_PARAM` | 请求参数缺失或格式错误；客户端上报网络/请求错误 |
| `401` / `403` | `AUTH_REQUIRED` | 需鉴权或权限不足；`/v1/resolve` 推荐返回 `200` + `requires_auth: true` 触发平滑授权 |
| `404` | `NOT_FOUND` | 媒体或剧集不存在 |
| `429` | `RATE_LIMITED` | 触发限流，建议配合 `Retry-After` |
| `500` / `502` / `503` | `UPSTREAM_ERROR` | 服务端内部或上游抓取失败 |
