"""Desensitized sample Python Spider for Irisoptic IPC integration testing."""

from __future__ import annotations

import time
from typing import Any, Dict, List

from base.spider import Spider


class SamplePySpider(Spider):
    """Implements all 5 CatVod Spider actions with deterministic mock data."""

    def __init__(self) -> None:
        self._ext = ""

    def init(self, extend: str = "") -> None:
        self._ext = extend

    def getName(self) -> str:
        return "IrisSamplePySpider"

    def homeContent(self, filter: bool) -> Dict[str, Any]:
        # Intentionally print to stdout to verify host redirects print() -> stderr.
        print(f"[sample_py_spider] homeContent filter={filter} ext={self._ext}")
        return {
            "class": [
                {"type_id": "1", "type_name": "科幻"},
                {"type_id": "2", "type_name": "纪录片"},
            ],
            "filters": {
                "1": [
                    {
                        "key": "year",
                        "name": "年份",
                        "value": [
                            {"n": "全部", "v": ""},
                            {"n": "2026", "v": "2026"},
                            {"n": "2025", "v": "2025"},
                        ],
                    }
                ]
            },
            "list": [
                {
                    "vod_id": "py-101",
                    "vod_name": "星穹回响",
                    "vod_pic": "https://img.example.invalid/posters/py-101.jpg",
                    "vod_remarks": "4K HDR",
                    "vod_year": "2026",
                },
                {
                    "vod_id": "py-102",
                    "vod_name": "量子航线",
                    "vod_pic": "https://img.example.invalid/posters/py-102.jpg",
                    "vod_remarks": "更新至08集",
                    "vod_year": "2025",
                },
            ],
        }

    def categoryContent(
        self, tid: str, pg: str, filter: bool, extend: Dict[str, Any]
    ) -> Dict[str, Any]:
        year_filter = str(extend.get("year", "")).strip()
        items = [
            {
                "vod_id": f"py-{tid}-{pg}-1",
                "vod_name": f"星穹回响 ({tid})",
                "vod_pic": "https://img.example.invalid/posters/cat-1.jpg",
                "vod_remarks": "HD",
                "vod_year": year_filter or "2026",
            }
        ]
        return {
            "page": int(pg) if pg.isdigit() else 1,
            "pagecount": 3,
            "limit": 20,
            "total": 42,
            "list": items,
        }

    def searchContent(self, key: str, quick: bool, pg: str = "1") -> Dict[str, Any]:
        if key == "__sleep_timeout__":
            time.sleep(5.0)
        return {
            "page": int(pg) if pg.isdigit() else 1,
            "pagecount": 1,
            "list": [
                {
                    "vod_id": "py-101",
                    "vod_name": f"{key} - 星穹回响",
                    "vod_pic": "https://img.example.invalid/posters/py-101.jpg",
                    "vod_remarks": "4K HDR",
                    "vod_year": "2026",
                }
            ],
        }

    def detailContent(self, ids: List[str]) -> Dict[str, Any]:
        vod_id = ids[0] if ids else "py-101"
        return {
            "list": [
                {
                    "vod_id": vod_id,
                    "vod_name": "星穹回响",
                    "vod_pic": "https://img.example.invalid/posters/py-101.jpg",
                    "vod_remarks": "4K HDR",
                    "vod_year": "2026",
                    "vod_area": "中国大陆",
                    "vod_actor": "林澈, 苏晚",
                    "vod_director": "陈墨",
                    "vod_content": "用于验证 Irisoptic Python 插件宿主的脱敏测试片目。",
                    "vod_play_from": "主线路$$$备用线路",
                    "vod_play_url": "第1集$ep-main-1#第2集$ep-main-2$$$第1集$ep-bak-1",
                }
            ]
        }

    def playerContent(self, flag: str, id: str, vipFlags: List[str]) -> Dict[str, Any]:
        if id.startswith("parse:"):
            return {
                "parse": 1,
                "url": f"https://watch.example.invalid/page/{id.removeprefix('parse:')}",
                "header": {"Referer": "https://watch.example.invalid/"},
            }
        return {
            "parse": 0,
            "url": f"https://stream.example.invalid/{flag}/{id}/master.m3u8",
            "header": {
                "User-Agent": "Irisoptic-PyHost/0.1",
                "Referer": "https://stream.example.invalid/",
            },
            "sub": [
                {
                    "url": "https://stream.example.invalid/subs/zh.vtt",
                    "name": "简体中文",
                    "lang": "zh",
                    "format": "vtt",
                }
            ],
        }

    def destroy(self) -> None:
        self._ext = ""
