# Irisoptic Desktop Python Spider Host (`py-host`)

Zero-dependency Python 3 host process implementing a CatVod-compatible `Spider`
base class and the Irisoptic NDJSON stdio IPC protocol shared with `jar-host`
and `shared/crates/iris-plugin-ipc`.

## Running

```powershell
python apps/desktop/py-host/iris_py_host.py
```

The host reads one JSON request per line from `stdin` and writes one JSON
response per line to `stdout`. All plugin `print()` calls are redirected to
`stderr` so `stdout` remains strictly valid NDJSON.

## Protocol

Request:
```json
{"id":1,"op":"home","plugin_path":".../sample_py_spider.py","class_name":null,"ext":"","params":{"filter":true}}
```

Response:
```json
{"id":1,"ok":true,"data":"{...}","error_code":null,"error":null}
```

Supported `op` values: `ping`, `inspect`, `home`, `list`, `search`, `detail`,
`play`, `shutdown`.

## Sample Plugin

`sample_py_spider.py` provides a desensitized CatVod `Spider` implementation
covering `homeContent`, `categoryContent`, `searchContent`, `detailContent`,
and `playerContent` for automated Rust ↔ Python integration tests.
