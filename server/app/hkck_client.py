"""한국청과(hkck.co.kr) 당일시세현황 수집 클라이언트 (ASP.NET 포스트백).

가락 BIX에 없는 품목(마늘 등)의 폴백 소스로 사용한다.
구조(실측):
- GET /price/today_pum.aspx -> __VIEWSTATE 등 hidden 필드
- POST (폼): 품종명 검색 cmbSearchType=SRH2, tbxSearchword=검색어, tbxFromDate=yyyyMMdd
- 응답 테이블 컬럼: 품목 | 품종 | 규격 | 등급 | 과수크기 | 반입량(수량) | 경락가(원)
"""

from __future__ import annotations

import asyncio
import logging
import re

import httpx

logger = logging.getLogger(__name__)

HKCK_BASE = "https://www.hkck.co.kr"
TODAY_PUM_URL = f"{HKCK_BASE}/price/today_pum.aspx"
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0 Safari/537.36"

_HIDDEN_FIELDS = (
    "__VIEWSTATE",
    "__VIEWSTATEGENERATOR",
    "__EVENTVALIDATION",
    "__LASTFOCUS",
)


def _hidden_fields(html: str) -> dict:
    fields = {}
    for name in _HIDDEN_FIELDS:
        match = re.search(rf'name="{re.escape(name)}"[^>]*value="([^"]*)"', html)
        fields[name] = match.group(1) if match else ""
    fields["__EVENTTARGET"] = ""
    fields["__EVENTARGUMENT"] = ""
    return fields


def _parse_table(html: str) -> list[list[str]]:
    tables = re.findall(r"<table[^>]*>(.*?)</table>", html, re.S)
    for table in tables:
        rows = []
        for row_html in re.findall(r"<tr[^>]*>(.*?)</tr>", table, re.S):
            cells = [
                re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", cell)).strip()
                for cell in re.findall(r"<t[dh][^>]*>(.*?)</t[dh]>", row_html, re.S)
            ]
            if any(cells):
                rows.append(cells)
        if rows and rows[0] and rows[0][0] == "품목":
            return rows[1:]
    return []


def _to_number(text: str) -> float:
    cleaned = re.sub(r"[^0-9.\-]", "", text or "")
    try:
        return float(cleaned) if cleaned else 0.0
    except ValueError:
        return 0.0


class HkckClient:
    def __init__(self) -> None:
        self._client: httpx.AsyncClient | None = None
        self._lock = asyncio.Lock()

    async def _http(self) -> httpx.AsyncClient:
        if self._client is None or self._client.is_closed:
            self._client = httpx.AsyncClient(
                timeout=httpx.Timeout(30.0, connect=10.0),
                headers={"User-Agent": UA},
                follow_redirects=True,
            )
        return self._client

    async def aclose(self) -> None:
        if self._client is not None:
            await self._client.aclose()
            self._client = None

    async def fetch_rows(self, date_str: str, keyword: str) -> list[dict]:
        """품종명 검색(keyword)으로 해당 일자 경락행 목록 반환."""
        async with self._lock:
            http = await self._http()
            page = await http.get(TODAY_PUM_URL)
            page.raise_for_status()
            payload = _hidden_fields(page.text)
            payload.update(
                {
                    "ctl00$ContentPlaceHolder1$cmbSearchType": "SRH2",
                    "ctl00$ContentPlaceHolder1$tbxSearchword": keyword,
                    "ctl00$ContentPlaceHolder1$tbxFromDate": date_str,
                    "ctl00$ContentPlaceHolder1$btnSearch": "검색",
                }
            )
            resp = await http.post(TODAY_PUM_URL, data=payload)
            resp.raise_for_status()
            raw_rows = _parse_table(resp.text)

        rows: list[dict] = []
        seen: set[tuple] = set()
        for cells in raw_rows:
            if len(cells) < 7:
                continue
            item_name, breed_name, spec, grade, _size, qty_text, price_text = cells[:7]
            key = (item_name, breed_name, spec, grade, qty_text, price_text)
            # 페이징 중복 행 제거 (같은 내용이 연속 반복되는 경우가 있음)
            if key in seen:
                continue
            seen.add(key)
            rows.append(
                {
                    "itemName": item_name,
                    "breedName": breed_name,
                    "spec": spec,
                    "grade": grade,
                    "quantity": _to_number(qty_text),
                    "price": _to_number(price_text),
                }
            )
        return rows

    async def daily_average(self, date_str: str, keyword: str) -> dict | None:
        """반입량 가중평균가, 최고/최저, 대표 규격 계산 (품목명이 정확히 일치하는 행만)."""
        rows = await self.fetch_rows(date_str, keyword)
        keyword_rows = [r for r in rows if r["itemName"] == keyword]
        if not keyword_rows:
            return None
        total_weight = sum(r["quantity"] for r in keyword_rows)
        if total_weight > 0:
            avg = sum(r["quantity"] * r["price"] for r in keyword_rows) / total_weight
        else:
            avg = sum(r["price"] for r in keyword_rows) / len(keyword_rows)
        # 대표 규격: 수량 합이 가장 큰 규격
        spec_qty: dict[str, float] = {}
        for r in keyword_rows:
            spec_qty[r["spec"]] = spec_qty.get(r["spec"], 0.0) + r["quantity"]
        rep_spec = max(spec_qty, key=spec_qty.get) if spec_qty else ""
        return {
            "avgPrice": round(avg),
            "maxPrice": max(r["price"] for r in keyword_rows),
            "lowPrice": min(r["price"] for r in keyword_rows),
            "unitName": rep_spec,
            "rows": keyword_rows,
        }
