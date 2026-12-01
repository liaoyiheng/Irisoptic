#!/usr/bin/env python3
"""Irisoptic Desktop Python Spider Host (NDJSON over stdio).

Implements a zero-dependency CatVod-compatible Python Spider runtime that
communicates with `iris-plugin-ipc` over line-delimited JSON (NDJSON).
All plugin `print()` output is redirected to `stderr` so `stdout` carries
strictly NDJSON response frames.
"""

from __future__ import annotations

import importlib.util
import inspect
import json
import os
import sys
import traceback
import types
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple


class Spider:
    """CatVod-compatible Python Spider base class."""

    def init(self, extend: str = "") -> None:
        pass

    def getName(self) -> str:
        return self.__class__.__name__

    def isVideoFormat(self, url: str) -> bool:
        return False

    def manualVideoCheck(self) -> bool:
        return False

    def homeContent(self, filter: bool) -> Any:
        return {}

    def homeVideoContent(self) -> Any:
        return {}

    def categoryContent(
        self, tid: str, pg: str, filter: bool, extend: Dict[str, Any]
    ) -> Any:
        return {}

    def detailContent(self, ids: List[str]) -> Any:
        return {}

    def searchContent(self, key: str, quick: bool, pg: str = "1") -> Any:
        return {}

    def playerContent(self, flag: str, id: str, vipFlags: List[str]) -> Any:
        return {}

    def destroy(self) -> None:
        pass


def _install_base_spider_shim() -> None:
    """Expose `base.spider.Spider` and `spider.Spider` for third-party plugins."""
    if "base" not in sys.modules:
        base_pkg = types.ModuleType("base")
        base_pkg.__path__ = []  # type: ignore[attr-defined]
        sys.modules["base"] = base_pkg

    spider_mod = types.ModuleType("base.spider")
    spider_mod.Spider = Spider  # type: ignore[attr-defined]
    sys.modules["base.spider"] = spider_mod
    setattr(sys.modules["base"], "spider", spider_mod)

    if "spider" not in sys.modules:
        sys.modules["spider"] = spider_mod


class SpiderRegistry:
    """Loads and caches Python Spider instances by (path, class_name, ext)."""

    def __init__(self) -> None:
        self._instances: Dict[Tuple[str, str, str], Any] = {}
        self._module_counter = 0

    def get_or_load(
        self, plugin_path: str, class_name: Optional[str], ext: str
    ) -> Tuple[Any, str]:
        resolved = str(Path(plugin_path).resolve())
        if not os.path.isfile(resolved):
            raise FileNotFoundError(f"python spider file not found: {resolved}")

        cache_key = (resolved, class_name or "", ext)
        if cache_key in self._instances:
            inst = self._instances[cache_key]
            return inst, inst.__class__.__name__

        self._module_counter += 1
        module_name = f"iris_py_plugin_{self._module_counter}"
        spec = importlib.util.spec_from_file_location(module_name, resolved)
        if spec is None or spec.loader is None:
            raise ImportError(f"unable to create module spec for: {resolved}")

        plugin_dir = str(Path(resolved).parent)
        added_path = False
        if plugin_dir not in sys.path:
            sys.path.insert(0, plugin_dir)
            added_path = True

        try:
            module = importlib.util.module_from_spec(spec)
            sys.modules[module_name] = module
            spec.loader.exec_module(module)
        finally:
            if added_path and plugin_dir in sys.path:
                sys.path.remove(plugin_dir)

        spider_cls = self._resolve_spider_class(module, class_name)
        instance = spider_cls()
        if hasattr(instance, "init"):
            instance.init(ext)

        self._instances[cache_key] = instance
        return instance, spider_cls.__name__

    def _resolve_spider_class(
        self, module: types.ModuleType, class_name: Optional[str]
    ) -> type:
        if class_name:
            candidate = getattr(module, class_name, None)
            if inspect.isclass(candidate):
                return candidate
            raise LookupError(f"spider class '{class_name}' not found in plugin")

        for _, obj in inspect.getmembers(module, inspect.isclass):
            if obj is Spider:
                continue
            if issubclass(obj, Spider) and obj.__module__ == module.__name__:
                return obj

        direct = getattr(module, "Spider", None)
        if inspect.isclass(direct) and direct is not Spider:
            return direct

        raise LookupError("no Spider subclass found in python plugin")

    def destroy_all(self) -> None:
        for instance in self._instances.values():
            try:
                if hasattr(instance, "destroy"):
                    instance.destroy()
            except Exception:
                traceback.print_exc(file=sys.stderr)
        self._instances.clear()


def _normalize_payload(result: Any) -> str:
    if result is None:
        return "{}"
    if isinstance(result, str):
        return result
    return json.dumps(result, ensure_ascii=False)


def _call_home(spider: Any, params: Dict[str, Any]) -> str:
    use_filter = bool(params.get("filter", True))
    home_data = spider.homeContent(use_filter)
    if isinstance(home_data, str):
        try:
            home_data = json.loads(home_data)
        except json.JSONDecodeError:
            return home_data

    if isinstance(home_data, dict) and "list" not in home_data:
        if hasattr(spider, "homeVideoContent"):
            video_data = spider.homeVideoContent()
            if isinstance(video_data, str):
                try:
                    video_data = json.loads(video_data)
                except json.JSONDecodeError:
                    video_data = None
            if isinstance(video_data, dict) and isinstance(video_data.get("list"), list):
                home_data = dict(home_data)
                home_data["list"] = video_data["list"]

    return _normalize_payload(home_data)


def _call_list(spider: Any, params: Dict[str, Any]) -> str:
    tid = str(params.get("tid") or params.get("category_id") or "")
    pg = str(params.get("pg") or params.get("page") or "1")
    extend = params.get("extend") or params.get("filters") or {}
    if not isinstance(extend, dict):
        extend = {}
    use_filter = bool(params.get("filter", bool(extend)))
    return _normalize_payload(spider.categoryContent(tid, pg, use_filter, extend))


def _call_search(spider: Any, params: Dict[str, Any]) -> str:
    key = str(params.get("key") or params.get("keyword") or "")
    quick = bool(params.get("quick", False))
    pg = str(params.get("pg") or params.get("page") or "1")
    sig = inspect.signature(spider.searchContent)
    if len(sig.parameters) >= 3:
        res = spider.searchContent(key, quick, pg)
    else:
        res = spider.searchContent(key, quick)
    return _normalize_payload(res)


def _call_detail(spider: Any, params: Dict[str, Any]) -> str:
    raw_ids = params.get("ids")
    if isinstance(raw_ids, list):
        ids = [str(item) for item in raw_ids]
    else:
        single = params.get("id") or params.get("item_id") or ""
        ids = [str(single)] if single else []
    return _normalize_payload(spider.detailContent(ids))


def _call_play(spider: Any, params: Dict[str, Any]) -> str:
    flag = str(params.get("flag") or params.get("line_key") or "")
    play_id = str(params.get("id") or params.get("token") or "")
    vip_flags = params.get("vipFlags") or params.get("vip_flags") or []
    if not isinstance(vip_flags, list):
        vip_flags = []
    return _normalize_payload(spider.playerContent(flag, play_id, vip_flags))


def _make_response(
    req_id: int,
    ok: bool,
    data: Optional[str] = None,
    error_code: Optional[str] = None,
    error: Optional[str] = None,
) -> Dict[str, Any]:
    return {
        "id": req_id,
        "ok": ok,
        "data": data,
        "error_code": error_code,
        "error": error,
    }


def _handle_request(
    registry: SpiderRegistry, request: Dict[str, Any]
) -> Tuple[Dict[str, Any], bool]:
    req_id = int(request.get("id", 0))
    op = str(request.get("op", "")).strip().lower()
    params = request.get("params")
    if not isinstance(params, dict):
        params = {}

    if op == "ping":
        return _make_response(req_id, True, data="pong"), False

    if op == "shutdown":
        registry.destroy_all()
        return _make_response(req_id, True, data="bye"), True

    plugin_path = str(
        request.get("plugin_path") or request.get("jar_path") or ""
    ).strip()
    if not plugin_path:
        return (
            _make_response(
                req_id,
                False,
                error_code="INVALID_INPUT",
                error="missing plugin_path",
            ),
            False,
        )

    class_name_raw = request.get("class_name")
    class_name = str(class_name_raw).strip() if class_name_raw else None
    ext = str(request.get("ext") or "")

    spider, resolved_class = registry.get_or_load(plugin_path, class_name, ext)

    if op == "inspect":
        info = {
            "plugin_path": str(Path(plugin_path).resolve()),
            "class_name": resolved_class,
            "name": spider.getName() if hasattr(spider, "getName") else resolved_class,
            "status": "ok",
        }
        return _make_response(req_id, True, data=json.dumps(info, ensure_ascii=False)), False

    if op == "home":
        return _make_response(req_id, True, data=_call_home(spider, params)), False
    if op == "list":
        return _make_response(req_id, True, data=_call_list(spider, params)), False
    if op == "search":
        return _make_response(req_id, True, data=_call_search(spider, params)), False
    if op == "detail":
        return _make_response(req_id, True, data=_call_detail(spider, params)), False
    if op == "play":
        return _make_response(req_id, True, data=_call_play(spider, params)), False

    return (
        _make_response(
            req_id,
            False,
            error_code="UNSUPPORTED_OP",
            error=f"unsupported op: {op}",
        ),
        False,
    )


def main() -> int:
    _install_base_spider_shim()

    if hasattr(sys.stdin, "reconfigure"):
        sys.stdin.reconfigure(encoding="utf-8")
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    if hasattr(sys.stderr, "reconfigure"):
        sys.stderr.reconfigure(encoding="utf-8")

    # Reserve the real stdout exclusively for NDJSON frames.
    ipc_out = sys.stdout
    sys.stdout = sys.stderr

    registry = SpiderRegistry()

    try:
        for raw_line in sys.stdin:
            line = raw_line.strip()
            if not line:
                continue

            req_id = 0
            try:
                request = json.loads(line)
                if not isinstance(request, dict):
                    raise ValueError("request must be a JSON object")
                req_id = int(request.get("id", 0))
                response, should_exit = _handle_request(registry, request)
            except FileNotFoundError as exc:
                response = _make_response(
                    req_id, False, error_code="PLUGIN_NOT_FOUND", error=str(exc)
                )
                should_exit = False
            except Exception as exc:
                traceback.print_exc(file=sys.stderr)
                response = _make_response(
                    req_id, False, error_code="HOST_ERROR", error=str(exc)
                )
                should_exit = False

            ipc_out.write(json.dumps(response, ensure_ascii=False) + "\n")
            ipc_out.flush()

            if should_exit:
                break
    finally:
        registry.destroy_all()

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
