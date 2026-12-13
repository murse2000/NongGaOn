"""시세 조회 비즈니스 로직: 기준일 탐색, 품종 보정, 캐시 정책."""

from __future__ import annotations

import logging
import re
from datetime import date, datetime, timedelta, timezone
from typing import TYPE_CHECKING

from .agromarket_client import ALL_MARKET_CODES, NATIONAL_MARKETS, AgroMarketClient
from .cache import SqliteCache
from .garak_client import GarakBixClient, GarakBixError
from .items import CORP_BIX_ID, ITEMS, ITEM_MAP, MARKETS, ItemMaster

if TYPE_CHECKING:
    from .hkck_client import HkckClient

logger = logging.getLogger(__name__)

KST = timezone(timedelta(hours=9))
FRESH_TTL_SECONDS = 30 * 60       # 기준일(최신 거래일) 포함 구간 캐시 TTL
PAST_TTL_SECONDS = -1             # 과거 구간: 무기한 캐시


def today_kst() -> date:
    return datetime.now(KST).date()


def fmt(d: date) -> str:
    return d.strftime("%Y%m%d")


def parse(yyyymmdd: str) -> date:
    return datetime.strptime(yyyymmdd, "%Y%m%d").date()


def normalize_point(row: dict, item: ItemMaster, market_code: str) -> dict:
    def num(key: str, default: float = 0.0) -> float:
        value = row.get(key)
        try:
            return float(value) if value not in (None, "") else default
        except (TypeError, ValueError):
            return default

    return {
        "date": str(row.get("INVEST_DT", "")),
        "market": "GARAK" if market_code == "1" else "GANGSEO",
        "source": "서울시농수산식품공사 유통정보",
        "itemId": item.item_id,
        "itemName": row.get("RPTV_ITM_NM") or item.name,
        "breedName": row.get("ITM_NM") or item.name,
        "unitName": row.get("UNIT_NM", ""),
        "unitQty": num("UNIT_QTY"),
        "gradeCode": str(row.get("GRD_CD", "")),
        "gradeName": row.get("GRD_NM", ""),
        "avgPrice": num("AVG_PRICE"),
        "maxPrice": num("MAX_PRICE"),
        "lowPrice": num("LOW_PRICE"),
        "dayGap": num("AVG_PRICE_J_1_GAP"),
        "dayRate": num("AVG_PRICE_J_1_RATE"),
        "weekGap": num("AVG_PRICE_J_7_GAP"),
        "weekRate": num("AVG_PRICE_J_7_RATE"),
        "yearGap": num("AVG_PRICE_J_365_GAP"),
        "yearRate": num("AVG_PRICE_J_365_RATE"),
        "lowDayRate": num("LOW_PRICE_J_1_RATE"),
        "maxDayRate": num("MAX_PRICE_J_1_RATE"),
    }


CORP_COLUMNS = ["서울청과", "농협", "중앙청과", "동화", "한국청과", "대아청과"]


def _parse_price(text: object) -> float:
    if text is None:
        return 0.0
    cleaned = re.sub(r"[^0-9.\-]", "", str(text))
    try:
        return float(cleaned) if cleaned else 0.0
    except ValueError:
        return 0.0


def _hint_kg(item: ItemMaster) -> float | None:
    match = re.search(r"(\d+(?:\.\d+)?)\s*kg", item.unit_hint, re.I)
    return float(match.group(1)) if match else None


# BIX5 등급 산출 비중 (웹 공지: 특 5% / 상 35% / 보통 40% / 하 20%)
GRADE_WEIGHTS = {"0": 0.05, "1": 0.35, "2": 0.40, "3": 0.20}
ALL_GRADE_CODE = "ALL"


def weighted_average_points(points: list[dict]) -> list[dict]:
    """같은 (일자, 단위)의 등급별 행들을 등급 비중 가중평균 행으로 합친다.

    grdCd="0"은 특 등급 단독이며 전체 평균이 아니다. 전체 평균 행은
    특/상/보통/하 평균가의 비중 가중합으로 합성한다 (웹 산출 방식 역적용).
    """
    groups: dict[tuple, list[dict]] = {}
    for p in points:
        groups.setdefault((p["date"], p["unitName"]), []).append(p)

    merged: list[dict] = []
    for group in groups.values():
        by_grade = {p["gradeCode"]: p for p in group}
        present = [g for g in GRADE_WEIGHTS if g in by_grade]
        if not present:
            continue
        weight_sum = sum(GRADE_WEIGHTS[g] for g in present) or 1.0

        def wavg(key: str) -> float:
            return sum(float(by_grade[g].get(key, 0) or 0) * GRADE_WEIGHTS[g] for g in present) / weight_sum

        first = by_grade[present[0]]
        merged.append(
            {
                **first,
                "gradeCode": ALL_GRADE_CODE,
                "gradeName": "전체 평균",
                "avgPrice": round(wavg("avgPrice"), 1),
                "maxPrice": max(float(by_grade[g].get("maxPrice", 0) or 0) for g in present),
                "lowPrice": min(float(by_grade[g].get("lowPrice", 0) or 0) for g in present),
                "dayGap": round(wavg("dayGap"), 1),
                "dayRate": round(wavg("dayRate"), 2),
                "weekGap": round(wavg("weekGap"), 1),
                "weekRate": round(wavg("weekRate"), 2),
                "yearGap": round(wavg("yearGap"), 1),
                "yearRate": round(wavg("yearRate"), 2),
                "lowDayRate": round(wavg("lowDayRate"), 2),
                "maxDayRate": round(wavg("maxDayRate"), 2),
            }
        )
    merged.sort(key=lambda p: (p["date"], -float(p.get("unitQty", 0))))
    return merged


def representative_point(points: list[dict], item: ItemMaster) -> dict | None:
    """대표 거래단위 행 선택: 품목 단위 힌트(kg)와 일치하는 행 우선, 없으면 최대 단위."""
    if not points:
        return None
    hint = _hint_kg(item)
    if hint is not None:
        matched = [p for p in points if abs(float(p.get("unitQty", 0)) - hint) < 0.01]
        if matched:
            return matched[0]
    return max(points, key=lambda p: float(p.get("unitQty", 0)))


class PricingService:
    def __init__(
        self,
        client: GarakBixClient,
        cache: SqliteCache,
        hkck: HkckClient | None = None,
        agro: AgroMarketClient | None = None,
    ) -> None:
        self._client = client
        self._cache = cache
        self._hkck = hkck
        self._agro = agro

    @staticmethod
    def is_national(market: str) -> bool:
        return market in NATIONAL_MARKETS

    # -- 품종 코드 보정 -------------------------------------------------
    async def resolve_itm_cd(
        self,
        item: ItemMaster,
        market: str = "GARAK",
        std_date: str | None = None,
    ) -> str:
        market_code = int(MARKETS[market])
        cache_key = f"breed|{market}|{item.item_id}"
        cached = self._cache.get(cache_key)
        if cached:
            return str(cached)
        itm_cd = item.default_itm_cd
        try:
            # 품종목록은 거래일 기준이므로 휴장일에는 결과가 비어올 수 있다
            rows = await self._client.search_breeds(
                item.name, std_date or fmt(today_kst()), mrkt_div=market_code
            )
            exact = [r for r in rows if str(r.get("itmNm", "")) == item.name]
            # '깐마늘' 같은 가공품 품종은 대표 품종에서 제외한다
            non_processed = [r for r in rows if "깐" not in str(r.get("itmNm", ""))]
            chosen = exact[0] if exact else (non_processed[0] if non_processed else None)
            if chosen:
                itm_cd = str(chosen.get("itmCd") or itm_cd)
            self._cache.set(cache_key, itm_cd, 24 * 3600)
        except Exception as exc:  # 보정 실패 시 정적 코드로 폴백
            logger.warning("품종 보정 실패(%s/%s): %s", market, item.item_id, exc)
        return itm_cd

    # -- 기준 거래일 탐색 ----------------------------------------------
    async def latest_trade_date(self, market: str) -> str:
        market_code = MARKETS[market]
        cache_key = f"latest|{market}"
        cached = self._cache.get(cache_key)
        if cached:
            return str(cached)
        probe = ITEM_MAP["onion"]
        probe_itm = await self.resolve_itm_cd(probe, market)
        cursor = today_kst()
        for _ in range(14):
            rows = await self._client.price_series(
                market_code,
                probe.handl_clss_cd,
                probe.rptv_itm_cd,
                probe_itm,
                fmt(cursor),
                fmt(cursor),
                grd_cd="0",
            )
            if rows:
                self._cache.set(cache_key, fmt(cursor), 30 * 60)
                return fmt(cursor)
            cursor -= timedelta(days=1)
        raise GarakBixError(f"{market} 기준 거래일을 찾지 못함")

    # -- 가격 시계열 ----------------------------------------------------
    def _ttl_for(self, end_date: str, latest: str | None) -> float:
        if latest is not None and end_date >= latest:
            return FRESH_TTL_SECONDS
        return PAST_TTL_SECONDS

    async def series(
        self,
        market: str,
        item: ItemMaster,
        start_date: str,
        end_date: str,
        grade_cd: str = ALL_GRADE_CODE,
    ) -> list[dict]:
        """grade_cd="ALL"이면 등급 비중 가중평균(전체 평균) 시계열을 반환한다.

        "0"=특, "1"=상, "2"=보통, "3"=하 등급 단독 조회도 지원한다.
        """
        market_code = MARKETS[market]
        latest = await self.latest_trade_date(market)
        itm_cd = await self.resolve_itm_cd(item, market, std_date=min(end_date, latest))
        cache_key = f"price|v3|{market}|{itm_cd}|{grade_cd}|{start_date}|{end_date}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        if grade_cd == ALL_GRADE_CODE:
            # 빈 grdCd = 전 등급 행 일괄 조회 후 가중평균으로 합성
            rows = await self._client.price_series(
                market_code,
                item.handl_clss_cd,
                item.rptv_itm_cd,
                itm_cd,
                start_date,
                end_date,
                grd_cd="",
            )
            points = weighted_average_points(
                [normalize_point(r, item, market_code) for r in rows]
            )
        else:
            rows = await self._client.price_series(
                market_code,
                item.handl_clss_cd,
                item.rptv_itm_cd,
                itm_cd,
                start_date,
                end_date,
                grd_cd=grade_cd,
            )
            points = [normalize_point(r, item, market_code) for r in rows]
            points.sort(key=lambda p: (p["date"], -float(p.get("unitQty", 0))))

        if not points:
            points = await self._hkck_series(market, item, start_date, end_date)
        latest = None
        try:
            latest = await self.latest_trade_date(market)
        except Exception:
            pass
        self._cache.set(cache_key, points, self._ttl_for(end_date, latest))
        return points

    async def summary(self, market: str, date_str: str | None) -> dict:
        market_code = MARKETS[market]
        if not date_str:
            date_str = await self.latest_trade_date(market)
        cache_key = f"summary|v3|{market}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        items_out = []
        # 품목별로 거래일이 다를 수 있어 최근 14일 구간에서 품목별 최신 거래일을 찾는다
        end_d = parse(date_str)
        start_str = fmt(end_d - timedelta(days=13))
        for item in ITEMS:
            points = await self.series(market, item, start_str, date_str, grade_cd=ALL_GRADE_CODE)
            if not points:
                continue
            latest_date = max(p["date"] for p in points)
            day_points = [p for p in points if p["date"] == latest_date]
            rep = representative_point(day_points, item)
            if rep:
                # 사이즈(거래단위)별 가격이 모두 다르므로 대표행 외 전체 단위를 함께 내려준다
                rep_with_units = dict(rep)
                rep_with_units["units"] = sorted(
                    day_points, key=lambda p: -float(p.get("unitQty", 0))
                )
                items_out.append(rep_with_units)
        result = {
            "market": market,
            "date": date_str,
            "items": items_out,
        }
        self._cache.set(cache_key, result, self._ttl_for(date_str, date_str))
        return result

    async def grades(self, market: str, item: ItemMaster, date_str: str) -> list[dict]:
        """기준일의 등급별(특/상/보통/하) 가격.

        grdCd 매핑(BIX5 실측): 0=특, 1=상, 2=보통, 3=하.
        각 등급에서 대표 거래단위(힌트 kg 우선) 행만 수집한다.
        """
        results: list[dict] = []
        for grd_cd in ["0", "1", "2", "3"]:
            points = await self.series(market, item, date_str, date_str, grade_cd=grd_cd)
            if points:
                rep = representative_point(points, item)
                if rep:
                    results.append(rep)
        return results

    async def _hkck_series(
        self,
        market: str,
        item: ItemMaster,
        start_date: str,
        end_date: str,
    ) -> list[dict]:
        """BIX에 데이터가 없는 품목(마늘)을 한국청과 당일시세로 폴백.

        다른 품목은 시장별 BIX5가 정본이므로 폴백하지 않는다.
        """
        if self._hkck is None or item.item_id != "garlic":
            return []
        try:
            start_d, end_d = parse(start_date), parse(end_date)
        except ValueError:
            return []
        if (end_d - start_d).days > 31:
            return []
        points: list[dict] = []
        cursor = start_d
        while cursor <= end_d:
            date_str = fmt(cursor)
            try:
                avg = await self._hkck.daily_average(date_str, item.name)
            except Exception as exc:
                logger.warning("hkck 조회 실패(%s %s): %s", item.item_id, date_str, exc)
                avg = None
            if avg:
                points.append(
                    {
                        "date": date_str,
                        "market": market,
                        "source": "한국청과 당일시세" if market == "GARAK" else "한국청과 당일시세(가락법인 폴백)",
                        "itemId": item.item_id,
                        "itemName": item.name,
                        "breedName": item.name,
                        "unitName": avg["unitName"],
                        "unitQty": 0.0,
                        "gradeCode": "0",
                        "gradeName": "전체",
                        "avgPrice": float(avg["avgPrice"]),
                        "maxPrice": float(avg["maxPrice"]),
                        "lowPrice": float(avg["lowPrice"]),
                        "dayGap": 0.0,
                        "dayRate": 0.0,
                        "weekGap": 0.0,
                        "weekRate": 0.0,
                        "yearGap": 0.0,
                        "yearRate": 0.0,
                        "lowDayRate": 0.0,
                        "maxDayRate": 0.0,
                    }
                )
            cursor += timedelta(days=1)
        return points

    async def auctions(
        self,
        market: str,
        item: ItemMaster,
        date_str: str,
    ) -> dict:
        """개별 낙찰 내역 (한국청과 당일시세 행 단위 경락가).

        가락 BIX5 품종별가격은 집계(평균/최고/최저)만 제공하므로,
        행 단위 낙찰가는 한국청과 당일시세현황에서 수집한다.
        """
        cache_key = f"auctions|{item.item_id}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        result: dict = {
            "market": market,
            "itemId": item.item_id,
            "date": date_str,
            "source": "한국청과 당일시세",
            "rows": [],
        }
        if self._hkck is not None:
            try:
                rows = await self._hkck.fetch_rows(date_str, item.name)
            except Exception as exc:
                logger.warning("hkck 낙찰내역 조회 실패(%s %s): %s", item.item_id, date_str, exc)
                rows = []
            result["rows"] = [r for r in rows if r.get("itemName") == item.name]
        self._cache.set(cache_key, result, self._ttl_for(date_str, date_str))
        return result

    # ── 전국 공영도매시장 (aT 도매유통정보 실시간 경매) ──────────────

    async def national_latest_date(self, market: str) -> str:
        cache_key = f"national_latest|{market}"
        cached = self._cache.get(cache_key)
        if cached:
            return str(cached)
        whsal_cd = ALL_MARKET_CODES[market][0]
        cursor = today_kst()
        for _ in range(10):
            rows = await self._agro.fetch_rows(whsal_cd, fmt(cursor), max_pages=1, page_size=10) if self._agro else []
            if rows:
                self._cache.set(cache_key, fmt(cursor), 30 * 60)
                return fmt(cursor)
            cursor -= timedelta(days=1)
        raise GarakBixError(f"{market} 기준 거래일을 찾지 못함")

    # 품목별 aT 부류/품목 코드 (large.json/mid.json 실측)
    ITEM_AGRO_CODES = {
        "carrot": ("11", "03"),
        "potato": ("05", "01"),
        "sweet_potato": ("05", "02"),
        "cabbage": ("10", "04"),
        "garlic": ("12", "09"),
        "onion": ("12", "01"),
    }

    async def national_rows(
        self, market: str, date_str: str, item: ItemMaster | None = None
    ) -> list[dict]:
        """시장·일자(+선택 품목) 경매 행. 품목 지정 시 코드 필터로 조회한다."""
        cache_key = f"national_rows|v2|{market}|{date_str}|{item.item_id if item else 'ALL'}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        if self._agro is None:
            return []
        whsal_cd = ALL_MARKET_CODES[market][0]
        if item is not None:
            large_cd, mid_cd = self.ITEM_AGRO_CODES.get(item.item_id, ("", ""))
            rows = await self._agro.fetch_rows(
                whsal_cd, date_str, large_cd=large_cd, mid_cd=mid_cd
            )
        else:
            rows = await self._agro.fetch_rows(whsal_cd, date_str)
        latest = None
        try:
            latest = await self.national_latest_date(market)
        except Exception:
            pass
        self._cache.set(cache_key, rows, self._ttl_for(date_str, latest))
        return rows

    def _aggregate_item(
        self, rows: list[dict], item: ItemMaster, market: str, date_str: str
    ) -> list[dict]:
        """행들을 품목 매칭 후 단량(spec)별 가중평균 행으로 집계한다."""
        matched = [
            r for r in rows
            if item.name in str(r.get("itemName", "")) or item.name in str(r.get("breedName", ""))
        ]
        groups: dict[str, list[dict]] = {}
        for r in matched:
            if float(r.get("quantity", 0) or 0) <= 0:
                continue  # 취소/정정 행 제외
            groups.setdefault(str(r.get("spec", "")), []).append(r)

        points: list[dict] = []
        for spec, grows in groups.items():
            total_qty = sum(float(r["quantity"]) for r in grows)
            if total_qty <= 0:
                continue
            avg = sum(float(r["price"]) * float(r["quantity"]) for r in grows) / total_qty
            qty_match = re.search(r"(\d+(?:\.\d+)?)\s*kg", spec, re.I)
            points.append(
                {
                    "date": date_str,
                    "market": market,
                    "source": "aT 도매유통정보 실시간 경매",
                    "itemId": item.item_id,
                    "itemName": item.name,
                    "breedName": grows[0].get("breedName", item.name),
                    "unitName": spec,
                    "unitQty": float(qty_match.group(1)) if qty_match else 0.0,
                    "gradeCode": ALL_GRADE_CODE,
                    "gradeName": "전체 평균",
                    "avgPrice": round(avg, 1),
                    "maxPrice": max(float(r["price"]) for r in grows),
                    "lowPrice": min(float(r["price"]) for r in grows),
                    "dayGap": 0.0,
                    "dayRate": 0.0,
                    "weekGap": 0.0,
                    "weekRate": 0.0,
                    "yearGap": 0.0,
                    "yearRate": 0.0,
                    "lowDayRate": 0.0,
                    "maxDayRate": 0.0,
                    "_totalQty": total_qty,
                }
            )
        points.sort(key=lambda p: -float(p.get("unitQty", 0)))
        return points

    async def national_summary(self, market: str, date_str: str | None) -> dict:
        if not date_str:
            date_str = await self.national_latest_date(market)
        cache_key = f"national_summary|v1|{market}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]

        # 전일 대비 계산을 위해 전날 집계도 구한다 (캐시 활용)
        prev_date = fmt(parse(date_str) - timedelta(days=1))

        items_out = []
        for item in ITEMS:
            # 품목별로 거래일이 다를 수 있어 최대 7일 거슬러 품목 최신 거래일을 찾는다
            points: list[dict] = []
            found_date = date_str
            for back in range(7):
                try_date = fmt(parse(date_str) - timedelta(days=back))
                rows = await self.national_rows(market, try_date, item)
                points = self._aggregate_item(rows, item, market, try_date)
                if points:
                    found_date = try_date
                    break
            if not points:
                continue
            prev_date = fmt(parse(found_date) - timedelta(days=1))
            rep = max(points, key=lambda p: float(p.get("_totalQty", 0)))
            prev_rows = await self.national_rows(market, prev_date, item)
            prev_points = self._aggregate_item(prev_rows, item, market, prev_date)
            if prev_points:
                prev_rep = max(prev_points, key=lambda p: float(p.get("_totalQty", 0)))
                prev_avg = float(prev_rep.get("avgPrice", 0) or 0)
                if prev_avg > 0:
                    gap = float(rep["avgPrice"]) - prev_avg
                    rep = {
                        **rep,
                        "dayGap": round(gap, 1),
                        "dayRate": round(float(rep["avgPrice"]) / prev_avg * 100, 2),
                    }
            rep_with_units = {
                k: v for k, v in rep.items() if not k.startswith("_")
            }
            rep_with_units["units"] = [
                {k: v for k, v in p.items() if not k.startswith("_")} for p in points
            ]
            items_out.append(rep_with_units)

        result = {"market": market, "date": date_str, "items": items_out}
        self._cache.set(cache_key, result, self._ttl_for(date_str, date_str))
        return result

    async def national_series(
        self, market: str, item: ItemMaster, start_date: str, end_date: str
    ) -> list[dict]:
        """기간 내 날짜별 단위별 집계 행들을 반환한다."""
        cache_key = f"national_series|v1|{market}|{item.item_id}|{start_date}|{end_date}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        points: list[dict] = []
        cursor = parse(start_date)
        end_d = parse(end_date)
        while cursor <= end_d:
            date_str = fmt(cursor)
            rows = await self.national_rows(market, date_str, item)
            day_points = self._aggregate_item(rows, item, market, date_str)
            points.extend(
                {k: v for k, v in p.items() if not k.startswith("_")} for p in day_points
            )
            cursor += timedelta(days=1)
        points.sort(key=lambda p: (p["date"], -float(p.get("unitQty", 0))))
        latest = None
        try:
            latest = await self.national_latest_date(market)
        except Exception:
            pass
        self._cache.set(cache_key, points, self._ttl_for(end_date, latest))
        return points

    async def national_auctions(self, market: str, item: ItemMaster, date_str: str) -> dict:
        """전국 시장 개별 낙찰 행 (상세 낙찰 내역용)."""
        cache_key = f"national_auctions|v1|{market}|{item.item_id}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        rows = await self.national_rows(market, date_str, item)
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
            if item.name in str(r.get("itemName", "")) or item.name in str(r.get("breedName", ""))
        ]
        result = {
            "market": market,
            "itemId": item.item_id,
            "date": date_str,
            "source": "aT 도매유통정보 실시간 경매",
            "rows": out_rows,
        }
        self._cache.set(cache_key, result, self._ttl_for(date_str, date_str))
        return result

    # ── 산지공판장 (aT localSale OpenAPI, 일 100건 제한 → 배치 수집 후 캐시 제공) ──

    def local_latest_date(self) -> str:
        """캐시에 저장된 산지공판장 데이터의 최신 날짜 (상류 호출 없이 캐시만 조회)."""
        prefix = "local_rows|v1|"
        dates = [
            key[len(prefix) :]
            for key in self._cache.keys_with_prefix(prefix)
            if len(key) > len(prefix)
        ]
        return max(dates) if dates else fmt(today_kst())

    async def collect_local_day(self, date_str: str) -> int:
        """배치 전용: 산지공판장 하루 전체를 수집해 날짜별로 저장한다.

        일일 API 한도(100건) 안에서 페이지 2회(행 1000건×2)로 하루 전체를 받는다.
        앱 요청 경로는 이 저장본만 조회하며 상류를 호출하지 않는다.
        """
        if self._agro is None:
            return 0
        cache_key = f"local_rows|v1|{date_str}"
        if self._cache.get(cache_key) is not None:
            return 0
        rows = await self._agro.fetch_local_sale(date_str)
        if rows:
            # 수집된 날짜는 확정 데이터라 무기한 캐시
            self._cache.set(cache_key, rows, -1)
        return len(rows)

    async def local_rows(self, date_str: str) -> list[dict]:
        """저장된 산지공판장 행만 조회한다 (상류 호출 없음)."""
        cache_key = f"local_rows|v1|{date_str}"
        cached = self._cache.get(cache_key)
        return cached if cached is not None else []

    async def local_summary(self, date_str: str | None) -> dict:
        if not date_str:
            date_str = self.local_latest_date()
        cache_key = f"local_summary|v1|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]

        items_out = []
        for item in ITEMS:
            # 품목별로 거래일이 다를 수 있어 최대 7일 거슬러 품목 최신 거래일을 찾는다 (캐시만 조회)
            points: list[dict] = []
            found_date = date_str
            for back in range(7):
                try_date = fmt(parse(date_str) - timedelta(days=back))
                rows = await self.local_rows(try_date)
                points = self._aggregate_item(rows, item, "SANJI", try_date)
                if points:
                    found_date = try_date
                    break
            if not points:
                continue
            for p in points:
                p["source"] = "aT 산지공판장"
            prev_date = fmt(parse(found_date) - timedelta(days=1))
            rep = max(points, key=lambda p: float(p.get("_totalQty", 0)))
            prev_rows = await self.local_rows(prev_date)
            prev_points = self._aggregate_item(prev_rows, item, "SANJI", prev_date)
            if prev_points:
                prev_rep = max(prev_points, key=lambda p: float(p.get("_totalQty", 0)))
                prev_avg = float(prev_rep.get("avgPrice", 0) or 0)
                if prev_avg > 0:
                    gap = float(rep["avgPrice"]) - prev_avg
                    rep = {
                        **rep,
                        "dayGap": round(gap, 1),
                        "dayRate": round(float(rep["avgPrice"]) / prev_avg * 100, 2),
                    }
            rep_with_units = {k: v for k, v in rep.items() if not k.startswith("_")}
            rep_with_units["units"] = [
                {k: v for k, v in p.items() if not k.startswith("_")} for p in points
            ]
            items_out.append(rep_with_units)

        result = {"market": "SANJI", "date": date_str, "items": items_out}
        self._cache.set(cache_key, result, self._ttl_for(date_str, date_str))
        return result

    async def local_series(
        self, item: ItemMaster, start_date: str, end_date: str
    ) -> list[dict]:
        cache_key = f"local_series|v1|{item.item_id}|{start_date}|{end_date}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        points: list[dict] = []
        cursor = parse(start_date)
        end_d = parse(end_date)
        while cursor <= end_d:
            date_str = fmt(cursor)
            rows = await self.local_rows(date_str)
            day_points = self._aggregate_item(rows, item, "SANJI", date_str)
            for p in day_points:
                p["source"] = "aT 산지공판장"
            points.extend(
                {k: v for k, v in p.items() if not k.startswith("_")} for p in day_points
            )
            cursor += timedelta(days=1)
        points.sort(key=lambda p: (p["date"], -float(p.get("unitQty", 0))))
        self._cache.set(cache_key, points, self._ttl_for(end_date, end_date))
        return points

    async def local_auctions(self, item: ItemMaster, date_str: str) -> dict:
        cache_key = f"local_auctions|v1|{item.item_id}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        rows = await self.local_rows(date_str)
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
            if item.name in str(r.get("itemName", "")) or item.name in str(r.get("breedName", ""))
        ]
        result = {
            "market": "SANJI",
            "itemId": item.item_id,
            "date": date_str,
            "source": "aT 산지공판장",
            "rows": out_rows,
        }
        self._cache.set(cache_key, result, self._ttl_for(date_str, date_str))
        return result

    async def raw_all(
        self,
        market: str,
        item: ItemMaster,
        date_str: str,
    ) -> dict:
        """정규화 전 원본 데이터 묶음 (Raw 탭 조회용).

        - BIX5 품종별가격 원본 행
        - 한국청과 당일시세 원본 행 (파싱 후 행 단위)
        - 법인별가격 원본 행 (해당 품목코드 필터)
        """
        if market == "SANJI":
            rows = await self.local_rows(date_str)
            matched = [
                r for r in rows
                if item.name in str(r.get("itemName", "")) or item.name in str(r.get("breedName", ""))
            ]
            return {
                "market": market,
                "itemId": item.item_id,
                "itemName": item.name,
                "date": date_str,
                "sources": [
                    {
                        "name": "aT 산지공판장 원본 (localSale)",
                        "url": "https://at.agromarket.kr/openApi/price/localSale.do",
                        "rows": matched,
                    }
                ],
            }
        if self.is_national(market):
            rows = await self.national_rows(market, date_str, item)
            matched = [
                r for r in rows
                if item.name in str(r.get("itemName", "")) or item.name in str(r.get("breedName", ""))
            ]
            return {
                "market": market,
                "itemId": item.item_id,
                "itemName": item.name,
                "date": date_str,
                "sources": [
                    {
                        "name": "aT 도매유통정보 실시간 경매 원본",
                        "url": "https://at.agromarket.kr/domeinfo/sanRealtime.do",
                        "rows": matched,
                    }
                ],
            }
        market_code = MARKETS[market]
        cache_key = f"raw|v1|{market}|{item.item_id}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]

        itm_cd = await self.resolve_itm_cd(item, market, std_date=date_str)
        sources: list[dict] = []

        # 1) BIX5 품종별가격 원본
        try:
            bix_rows = await self._client.price_series(
                market_code,
                item.handl_clss_cd,
                item.rptv_itm_cd,
                itm_cd,
                date_str,
                date_str,
                grd_cd="0",
            )
        except Exception as exc:
            logger.warning("raw BIX 조회 실패: %s", exc)
            bix_rows = []
        sources.append(
            {"name": "BIX5 품종별가격 원본", "url": f"{'https://db.garak.co.kr:9443'}/shares/{'423d5275f3c941269c2f2ef5280c6b4e'}", "rows": bix_rows}
        )

        # 2) 한국청과 당일시세 원본 행
        hkck_rows: list[dict] = []
        if self._hkck is not None:
            try:
                hkck_rows = [
                    r
                    for r in await self._hkck.fetch_rows(date_str, item.name)
                    if r.get("itemName") == item.name
                ]
            except Exception as exc:
                logger.warning("raw hkck 조회 실패: %s", exc)
        sources.append(
            {"name": "한국청과 당일시세 원본", "url": "https://www.hkck.co.kr/price/today_pum.aspx", "rows": hkck_rows}
        )

        # 3) 법인별가격 원본 (품목코드 필터)
        try:
            corp_rows_all = await self._client.query(
                CORP_BIX_ID,
                {
                    "mrktDiv": market_code,
                    "startDate": date_str,
                    "stdDate": date_str,
                    "endDate": date_str,
                    "handlClssCd": "2",
                    "selectedItmCd": "",
                    "selectedRptvItmCd": "",
                    "selectedItmNm": "",
                    "unitQty": "",
                },
            )
            corp_rows = [
                r for r in corp_rows_all if str(r.get("품목코드", "")) == item.rptv_itm_cd
            ]
        except Exception as exc:
            logger.warning("raw 법인별 조회 실패: %s", exc)
            corp_rows = []
        sources.append(
            {"name": "법인별가격 원본", "url": "https://db.garak.co.kr:9443/shares/4a0df2d884b8af00bf113c84a1bc84f3", "rows": corp_rows}
        )

        result = {
            "market": market,
            "itemId": item.item_id,
            "itemName": item.name,
            "date": date_str,
            "sources": sources,
        }
        self._cache.set(cache_key, result, self._ttl_for(date_str, date_str))
        return result

    async def corporations(
        self,
        market: str,
        item: ItemMaster,
        date_str: str,
    ) -> dict:
        """법인별가격: 전체 행에서 품목코드로 필터링해 법인별 평균/최고/최저가 정규화."""
        market_code = MARKETS[market]
        cache_key = f"corp|{market}|{item.item_id}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        rows = await self._client.query(
            CORP_BIX_ID,
            {
                "mrktDiv": market_code,
                "startDate": date_str,
                "stdDate": date_str,
                "endDate": date_str,
                # 법인별 대시보드는 취급분류 "2"(채소류 부류)로 전체 조회된다
                "handlClssCd": "2",
                "selectedItmCd": "",
                "selectedRptvItmCd": "",
                "selectedItmNm": "",
                "unitQty": "",
            },
        )
        # 품목코드 일치 행만, 대표 단위(힌트 kg) 품목명 그룹 선택
        matched = [r for r in rows if str(r.get("품목코드", "")) == item.rptv_itm_cd]
        avg_rows = [r for r in matched if r.get("분류") == "평균"]
        hint = _hint_kg(item)

        def _row_kg(row: dict) -> float | None:
            m = re.search(r"(\d+(?:\.\d+)?)\s*키", str(row.get("품목", "")))
            return float(m.group(1)) if m else None

        chosen_name = None
        if hint is not None:
            for row in avg_rows:
                if _row_kg(row) is not None and abs(_row_kg(row) - hint) < 0.01:  # type: ignore[arg-type]
                    chosen_name = row.get("품목")
                    break
        if chosen_name is None and avg_rows:
            chosen_name = avg_rows[0].get("품목")

        by_class = {
            r.get("분류"): r
            for r in matched
            if r.get("품목") == chosen_name and r.get("분류") in ("최고", "최저", "평균")
        }
        avg_row = by_class.get("평균", {})
        corporations = []
        for corp in CORP_COLUMNS:
            corporations.append(
                {
                    "corpName": corp,
                    "avgPrice": _parse_price(by_class.get("평균", {}).get(corp)),
                    "maxPrice": _parse_price(by_class.get("최고", {}).get(corp)),
                    "lowPrice": _parse_price(by_class.get("최저", {}).get(corp)),
                }
            )
        result = {
            "market": market,
            "itemId": item.item_id,
            "date": date_str,
            "itemName": chosen_name or item.name,
            "todayAvg": _parse_price(avg_row.get("금일가격")),
            "todayMax": _parse_price(by_class.get("최고", {}).get("금일가격")),
            "todayLow": _parse_price(by_class.get("최저", {}).get("금일가격")),
            "dayRate": _parse_price(avg_row.get("평균")),
            "corporations": corporations,
        }
        self._cache.set(cache_key, result, self._ttl_for(date_str, date_str))
        return result
