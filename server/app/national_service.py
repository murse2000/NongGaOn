"""전국 공영도매시장(aT 도매유통정보 실시간 경매) 시세 서비스."""

from __future__ import annotations

import logging
from datetime import timedelta

from .agromarket_client import ALL_MARKET_CODES, AgroMarketClient
from .cache import SqliteCache
from .common import (
    EMPTY_TTL_SECONDS,
    FRESH_TTL_SECONDS,
    PAST_TTL_SECONDS,
    aggregate_item,
    fmt,
    matches_item,
    parse,
    public_points,
    today_kst,
    ttl_for,
)
from .garak_client import GarakBixError
from .items import NATIONAL_ITEMS, ItemMaster

logger = logging.getLogger(__name__)

SOURCE = "aT 도매유통정보 실시간 경매"

# 품목별 aT 부류/품목 코드 (large.json/mid.json 실측)
ITEM_AGRO_CODES = {
    "carrot": ("11", "03"),
    "potato": ("05", "01"),
    "sweet_potato": ("05", "02"),
    "cabbage": ("10", "04"),
    "garlic": ("12", "09"),
    "onion": ("12", "01"),
}


class NationalService:
    def __init__(self, agro: AgroMarketClient | None, cache: SqliteCache) -> None:
        self._agro = agro
        self._cache = cache

    # -- 거래일 판별 -----------------------------------------------------
    async def has_data(self, market: str, date_str: str) -> bool:
        """해당 시장·일자에 경매 데이터가 있는지 (일자별 결과 캐시)."""
        cache_key = f"national_day|v1|{market}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return bool(cached)
        if self._agro is None:
            return False
        whsal_cd = ALL_MARKET_CODES[market][0]
        rows = await self._agro.fetch_rows(whsal_cd, date_str, max_pages=1)
        ok = bool(rows)
        ttl = FRESH_TTL_SECONDS if date_str >= fmt(today_kst()) else PAST_TTL_SECONDS
        self._cache.set(cache_key, ok, ttl)
        return ok

    async def latest_trade_date(self, market: str) -> str:
        cache_key = f"national_latest|{market}"
        cached = self._cache.get(cache_key)
        if cached:
            return str(cached)
        cursor = today_kst()
        for _ in range(14):
            if await self.has_data(market, fmt(cursor)):
                self._cache.set(cache_key, fmt(cursor), FRESH_TTL_SECONDS)
                return fmt(cursor)
            cursor -= timedelta(days=1)
        raise GarakBixError(f"{market} 기준 거래일을 찾지 못함")

    async def prev_trade_date(self, market: str, date_str: str) -> str | None:
        """date_str 이전 가장 가까운 거래일 (휴장일을 건너뛰어 최대 7일 전까지 탐색)."""
        cursor = parse(date_str)
        for _ in range(7):
            cursor -= timedelta(days=1)
            candidate = fmt(cursor)
            if await self.has_data(market, candidate):
                return candidate
        return None

    # -- 원본 행 ---------------------------------------------------------
    async def rows(
        self, market: str, date_str: str, item: ItemMaster | None = None
    ) -> list[dict]:
        """시장·일자(+선택 품목) 경매 행. 품목 지정 시 aT 코드 필터로 조회한다."""
        cache_key = (
            f"national_rows|v3|{market}|{date_str}|{item.item_id if item else 'ALL'}"
        )
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        if self._agro is None:
            return []
        whsal_cd = ALL_MARKET_CODES[market][0]
        if item is not None:
            large_cd, mid_cd = ITEM_AGRO_CODES.get(item.item_id, ("", ""))
            rows = await self._agro.fetch_rows(
                whsal_cd, date_str, large_cd=large_cd, mid_cd=mid_cd
            )
        else:
            rows = await self._agro.fetch_rows(whsal_cd, date_str, max_pages=1)
        latest: str | None = None
        try:
            latest = await self.latest_trade_date(market)
        except Exception:
            pass
        self._cache.set(cache_key, rows, ttl_for(date_str, latest))
        return rows

    # -- 집계 -----------------------------------------------------------
    async def summary(self, market: str, date_str: str | None) -> dict:
        if not date_str:
            date_str = await self.latest_trade_date(market)
        cache_key = f"national_summary|v4|{market}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]

        items_out = []
        for item in NATIONAL_ITEMS:
            # 품목별로 거래일이 다를 수 있어 최대 7일 거슬러 품목 최신 거래일을 찾는다
            points: list[dict] = []
            found_date = date_str
            for back in range(7):
                try_date = fmt(parse(date_str) - timedelta(days=back))
                rows = await self.rows(market, try_date, item)
                points = aggregate_item(rows, item, market, try_date, SOURCE)
                if points:
                    found_date = try_date
                    break
            if not points:
                continue
            rep = max(points, key=lambda p: float(p.get("_totalQty", 0)))
            # 전일 대비: 휴장일을 건너뛰어 직전 거래일(최대 5일 전)과 비교한다
            for back_prev in range(1, 6):
                prev_date = fmt(parse(found_date) - timedelta(days=back_prev))
                prev_rows = await self.rows(market, prev_date, item)
                if not prev_rows:
                    continue
                prev_points = aggregate_item(prev_rows, item, market, prev_date, SOURCE)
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

        result = {"market": market, "date": date_str, "items": items_out}
        latest: str | None = None
        try:
            latest = await self.latest_trade_date(market)
        except Exception:
            pass
        ttl = ttl_for(date_str, latest) if items_out else EMPTY_TTL_SECONDS
        self._cache.set(cache_key, result, ttl)
        return result

    def cached_latest_summary(self, market: str) -> dict | None:
        """배치가 저장한 최근 요약 캐시만 조회한다 (상류 호출 없음, 시장 비교용)."""
        today = today_kst()
        for offset in range(8):
            date_str = fmt(today - timedelta(days=offset))
            cached = self._cache.get(f"national_summary|v4|{market}|{date_str}")
            if isinstance(cached, dict) and cached.get("items"):
                return cached
        return None

    async def series(
        self, market: str, item: ItemMaster, start_date: str, end_date: str
    ) -> list[dict]:
        """기간 내 날짜별·단위별 집계 행 목록."""
        cache_key = f"national_series|v3|{market}|{item.item_id}|{start_date}|{end_date}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        points: list[dict] = []
        cursor = parse(start_date)
        end_d = parse(end_date)
        while cursor <= end_d:
            date_str = fmt(cursor)
            rows = await self.rows(market, date_str, item)
            day_points = aggregate_item(rows, item, market, date_str, SOURCE)
            points.extend(public_points(day_points))
            cursor += timedelta(days=1)
        points.sort(key=lambda p: (p["date"], -float(p.get("unitQty", 0))))
        latest: str | None = None
        try:
            latest = await self.latest_trade_date(market)
        except Exception:
            pass
        self._cache.set(cache_key, points, ttl_for(end_date, latest))
        return points

    async def auctions(self, market: str, item: ItemMaster, date_str: str) -> dict:
        """전국 시장 개별 낙찰 행 (상세 낙찰 내역용)."""
        cache_key = f"national_auctions|v3|{market}|{item.item_id}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        rows = await self.rows(market, date_str, item)
        out_rows = [
            {
                "itemName": item.name,
                "breedName": r.get("breedName", ""),
                "spec": r.get("spec", ""),
                "grade": "",
                "quantity": float(r.get("quantity", 0) or 0),
                "price": float(r.get("price", 0) or 0),
            }
            for r in rows
            if matches_item(r, item)
        ]
        result = {
            "market": market,
            "itemId": item.item_id,
            "date": date_str,
            "source": SOURCE,
            "rows": out_rows,
        }
        latest: str | None = None
        try:
            latest = await self.latest_trade_date(market)
        except Exception:
            pass
        self._cache.set(cache_key, result, ttl_for(date_str, latest))
        return result
