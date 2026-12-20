"""산지공판장(aT localSale OpenAPI) 시세 서비스.

일일 API 호출 한도(100건) 보호를 위해 상류 호출은 배치(`collect_day`)에서만 하고,
앱 요청 경로는 날짜별 저장본만 조회한다.
"""

from __future__ import annotations

import logging
from datetime import timedelta

from .agromarket_client import AgroMarketClient
from .cache import SqliteCache
from .common import (
    EMPTY_TTL_SECONDS,
    PAST_TTL_SECONDS,
    aggregate_item,
    fmt,
    matches_item,
    parse,
    public_points,
    today_kst,
)
from .items import NATIONAL_ITEMS, ItemMaster

logger = logging.getLogger(__name__)

MARKET = "SANJI"
SOURCE = "aT 산지공판장"
ROWS_PREFIX = "local_rows|v2|"


class LocalService:
    def __init__(self, agro: AgroMarketClient | None, cache: SqliteCache) -> None:
        self._agro = agro
        self._cache = cache

    # -- 저장본 관리 -----------------------------------------------------
    def latest_date(self) -> str:
        """저장된 산지공판장 데이터 중 '비어 있지 않은' 최신 날짜 (상류 호출 없음)."""
        dates = sorted(
            (
                key[len(ROWS_PREFIX) :]
                for key in self._cache.keys_with_prefix(ROWS_PREFIX)
                if len(key) > len(ROWS_PREFIX)
            ),
            reverse=True,
        )
        for date in dates:
            stored = self._cache.get(ROWS_PREFIX + date)
            if stored:
                return date
        return fmt(today_kst())

    async def collect_day(self, date_str: str) -> int:
        """배치 전용: 하루 전체를 수집해 날짜별로 저장한다.

        페이지 2회 내외(행 1000건×N)로 하루 전체를 받는다. 이미 비어 있지 않은
        저장본이 있으면 재수집하지 않는다. 빈 결과는 영구 캐시하지 않는다.
        반환값은 해당 날짜의 저장 행 수(이미 저장돼 있으면 그 행 수).
        """
        if self._agro is None:
            return 0
        cache_key = ROWS_PREFIX + date_str
        existing = self._cache.get(cache_key)
        if existing:
            return len(existing)
        rows = await self._agro.fetch_local_sale(date_str)
        if rows:
            # 수집된 날짜는 확정 데이터라 무기한 캐시
            self._cache.set(cache_key, rows, PAST_TTL_SECONDS)
        else:
            self._cache.delete(cache_key)
        return len(rows)

    async def rows(self, date_str: str) -> list[dict]:
        """저장된 산지공판장 행만 조회한다 (상류 호출 없음)."""
        cached = self._cache.get(ROWS_PREFIX + date_str)
        return cached if cached is not None else []

    # -- 집계 -----------------------------------------------------------
    async def summary(self, date_str: str | None) -> dict:
        if not date_str:
            date_str = self.latest_date()
        cache_key = f"local_summary|v3|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]

        items_out = []
        for item in NATIONAL_ITEMS:
            # 품목별로 거래일이 다를 수 있어 최대 7일 거슬러 품목 최신 거래일을 찾는다 (캐시만 조회)
            points: list[dict] = []
            found_date = date_str
            for back in range(7):
                try_date = fmt(parse(date_str) - timedelta(days=back))
                rows = await self.rows(try_date)
                points = aggregate_item(rows, item, MARKET, try_date, SOURCE)
                if points:
                    found_date = try_date
                    break
            if not points:
                continue
            rep = max(points, key=lambda p: float(p.get("_totalQty", 0)))
            # 전일(직전 거래일) 대비: 휴장일을 건너뛰도록 최대 4일 전까지 저장본을 찾는다
            for back_prev in range(1, 5):
                prev_date = fmt(parse(found_date) - timedelta(days=back_prev))
                prev_rows = await self.rows(prev_date)
                if not prev_rows:
                    continue
                prev_points = aggregate_item(prev_rows, item, MARKET, prev_date, SOURCE)
                if not prev_points:
                    continue
                prev_rep = max(prev_points, key=lambda p: float(p.get("_totalQty", 0)))
                prev_avg = float(prev_rep.get("avgPrice", 0) or 0)
                if prev_avg > 0:
                    gap = float(rep["avgPrice"]) - prev_avg
                    rep = {
                        **rep,
                        "dayGap": round(gap, 1),
                        "dayRate": round(float(rep["avgPrice"]) / prev_avg * 100, 2),
                    }
                break
            rep_with_units = {k: v for k, v in rep.items() if not k.startswith("_")}
            rep_with_units["units"] = public_points(points)
            items_out.append(rep_with_units)

        result = {"market": MARKET, "date": date_str, "items": items_out}
        # 저장본에서 계산하므로 비어 있을 때만 짧게 캐시해 배치 반영 지연을 줄인다
        ttl = PAST_TTL_SECONDS if items_out else EMPTY_TTL_SECONDS
        self._cache.set(cache_key, result, ttl)
        return result

    def cached_latest_summary(self) -> dict | None:
        """배치가 저장한 최근 요약 캐시만 조회한다 (상류 호출 없음, 시장 비교용)."""
        today = today_kst()
        for offset in range(8):
            date_str = fmt(today - timedelta(days=offset))
            cached = self._cache.get(f"local_summary|v3|{date_str}")
            if isinstance(cached, dict) and cached.get("items"):
                return cached
        return None

    async def series(
        self, item: ItemMaster, start_date: str, end_date: str
    ) -> list[dict]:
        cache_key = f"local_series|v2|{item.item_id}|{start_date}|{end_date}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        points: list[dict] = []
        cursor = parse(start_date)
        end_d = parse(end_date)
        while cursor <= end_d:
            date_str = fmt(cursor)
            rows = await self.rows(date_str)
            day_points = aggregate_item(rows, item, MARKET, date_str, SOURCE)
            points.extend(public_points(day_points))
            cursor += timedelta(days=1)
        points.sort(key=lambda p: (p["date"], -float(p.get("unitQty", 0))))
        self._cache.set(cache_key, points, PAST_TTL_SECONDS)
        return points

    async def auctions(self, item: ItemMaster, date_str: str) -> dict:
        cache_key = f"local_auctions|v2|{item.item_id}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        rows = await self.rows(date_str)
        out_rows = [
            {
                "itemName": item.name,
                "breedName": r.get("breedName", ""),
                "spec": r.get("spec", ""),
                "grade": r.get("grade", ""),
                "quantity": float(r.get("quantity", 0) or 0),
                "price": float(r.get("price", 0) or 0),
            }
            for r in rows
            if matches_item(r, item)
        ]
        result = {
            "market": MARKET,
            "itemId": item.item_id,
            "date": date_str,
            "source": SOURCE,
            "rows": out_rows,
        }
        self._cache.set(cache_key, result, PAST_TTL_SECONDS)
        return result
