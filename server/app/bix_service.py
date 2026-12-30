"""가락·강서시장(서울시농수산식품공사 유통정보 BIX5) 시세 서비스."""

from __future__ import annotations

import asyncio
import logging
import re
from datetime import timedelta
from typing import TYPE_CHECKING

from .cache import SqliteCache
from .common import (
    ALL_CORP_NAME,
    ALL_GRADE_CODE,
    AUCTION_GRADE_LABELS,
    AUCTION_GRADE_NAMES,
    EMPTY_TTL_SECONDS,
    FRESH_TTL_SECONDS,
    aggregate_auction_grades,
    auction_breakdown,
    fmt,
    hint_kg,
    normalize_point,
    parse,
    parse_price,
    representative_point,
    today_kst,
    trend_point,
    ttl_for,
    weighted_average_points,
    with_unit_changes,
)
from .garak_client import GarakBixClient, GarakBixError
from .items import (
    AUCTION_MARKET_DIV,
    AUCTION_RESULT_BIX_ID,
    AUCTION_RESULT_DATASOURCE_ID,
    CORP_BIX_ID,
    ITEMS,
    ITEM_MAP,
    MARKETS,
    ItemMaster,
)

if TYPE_CHECKING:
    from .hkck_client import HkckClient

logger = logging.getLogger(__name__)

CORP_COLUMNS = ["서울청과", "농협", "중앙청과", "동화", "한국청과", "대아청과"]
# 강서시장 법인별가격 대시보드는 가락 컬럼명을 재사용하므로(서울청과=서부청과,
# 농협=농협강서공판장, 중앙청과=강서청과) 시장별 실제 법인명으로 바꿔 표시한다.
CORP_DISPLAY_NAMES: dict[str, dict[str, str]] = {
    "GARAK": {name: name for name in CORP_COLUMNS},
    "GANGSEO": {
        "서울청과": "서부청과",
        "농협": "농협강서공판장",
        "중앙청과": "강서청과",
    },
}
# 경매결과 등급별 집계 시 법인 정렬 순서
AUCTION_CORP_ORDER: dict[str, list[str]] = {
    "GARAK": CORP_COLUMNS,
    "GANGSEO": ["서부청과", "농협강서공판장", "강서청과"],
}
# 날짜 미지정 조회 시 직전 거래일 탐색 범위(주말·연휴·품목 미거래 대응)
CORP_FALLBACK_DAYS = 7
# 등급별 전일 대비 비교용 직전 거래일 탐색 범위
CORP_PREV_LOOKBACK_DAYS = 7
# 추이 조회 시 날짜별 경매결과 동시 호출 수
TREND_FETCH_CONCURRENCY = 5


class BixService:
    def __init__(
        self,
        client: GarakBixClient,
        cache: SqliteCache,
        hkck: HkckClient | None = None,
    ) -> None:
        self._client = client
        self._cache = cache
        self._hkck = hkck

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
            # '호박 고구마'·'방울토마토'처럼 검색어가 다른 대표품목에도 걸리는 경우를
            # 대비해 rptvItmCd가 품목 마스터와 일치하는 행만 우선 사용한다.
            in_item = [
                r
                for r in rows
                if str(r.get("rptvItmCd", "")) == item.rptv_itm_cd
            ]
            candidates = in_item or rows
            exact = [r for r in candidates if str(r.get("itmNm", "")) == item.name]
            # '깐마늘' 같은 가공품 품종은 대표 품종에서 제외한다
            non_processed = [r for r in candidates if "깐" not in str(r.get("itmNm", ""))]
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
                self._cache.set(cache_key, fmt(cursor), FRESH_TTL_SECONDS)
                return fmt(cursor)
            cursor -= timedelta(days=1)
        raise GarakBixError(f"{market} 기준 거래일을 찾지 못함")

    # -- 가격 시계열 ----------------------------------------------------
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
        latest: str | None = None
        try:
            latest = await self.latest_trade_date(market)
        except Exception as exc:
            logger.warning("기준 거래일 조회 실패(%s): %s", market, exc)
        itm_cd = await self.resolve_itm_cd(
            item, market, std_date=min(end_date, latest) if latest else end_date
        )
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
        self._cache.set(cache_key, points, ttl_for(end_date, latest))
        return points

    async def summary(self, market: str, date_str: str | None) -> dict:
        if not date_str:
            date_str = await self.latest_trade_date(market)
        cache_key = f"summary|v4|{market}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        items_out = []
        # 품목별로 거래일이 다를 수 있어 최근 14일 구간에서 품목별 최신 거래일을 찾는다
        end_d = parse(date_str)
        start_str = fmt(end_d - timedelta(days=13))
        for item in ITEMS:
            points = await self.series(
                market, item, start_str, date_str, grade_cd=ALL_GRADE_CODE
            )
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
        latest: str | None = None
        try:
            latest = await self.latest_trade_date(market)
        except Exception:
            pass
        ttl = ttl_for(date_str, latest) if items_out else EMPTY_TTL_SECONDS
        self._cache.set(cache_key, result, ttl)
        return result

    def cached_summary(self, market: str) -> dict | None:
        """배치가 저장한 최근 요약 캐시만 조회한다 (상류 호출 없음, 시장 비교용)."""
        today = today_kst()
        for offset in range(8):
            date_str = fmt(today - timedelta(days=offset))
            cached = self._cache.get(f"summary|v4|{market}|{date_str}")
            if isinstance(cached, dict) and cached.get("items"):
                return cached
        return None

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
                        "source": "한국청과 당일시세"
                        if market == "GARAK"
                        else "한국청과 당일시세(가락법인 폴백)",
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

    async def auctions(self, market: str, item: ItemMaster, date_str: str) -> dict:
        """개별 낙찰 내역 (한국청과 당일시세 행 단위 경락가).

        가락 BIX5 품종별가격은 집계(평균/최고/최저)만 제공하므로,
        행 단위 낙찰가는 한국청과 당일시세현황에서 수집한다.
        """
        cache_key = f"auctions|v2|{market}|{item.item_id}|{date_str}"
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
                logger.warning(
                    "hkck 낙찰내역 조회 실패(%s %s): %s", item.item_id, date_str, exc
                )
                rows = []
            result["rows"] = [r for r in rows if r.get("itemName") == item.name]
        latest: str | None = None
        try:
            latest = await self.latest_trade_date(market)
        except Exception:
            pass
        self._cache.set(cache_key, result, ttl_for(date_str, latest))
        return result

    async def _auction_rows_on(
        self, market: str, item: ItemMaster, date_str: str
    ) -> list[dict]:
        """경매결과 원본 행을 날짜별로 캐시한다 (집계·낙찰 상세 공용)."""
        cache_key = f"auction_rows|v1|{market}|{item.item_id}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        rows = await self._client.query_datasource(
            AUCTION_RESULT_BIX_ID,
            AUCTION_RESULT_DATASOURCE_ID,
            {
                "mrktDiv": AUCTION_MARKET_DIV[market],
                "corpCd": "",
                "orgnNm": "",
                "itmNm": item.name,
                "selectedDate": date_str,
            },
        )
        latest: str | None = None
        try:
            latest = await self.latest_trade_date(market)
        except Exception:
            pass
        self._cache.set(cache_key, rows, ttl_for(date_str, latest))
        return rows

    async def _auction_grades_on(
        self, market: str, item: ItemMaster, date_str: str
    ) -> dict:
        """경매결과를 날짜별로 단위·등급·법인 집계해 캐시한다.

        반환: aggregate_auction_grades() 결과
        ({"unitName", "grades", "units": [{"unitName", "grades"}]})
        """
        cache_key = f"auction_grades|v1|{market}|{item.item_id}|{date_str}"
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]
        rows = await self._auction_rows_on(market, item, date_str)
        data = aggregate_auction_grades(
            rows, item.name, AUCTION_CORP_ORDER.get(market)
        )
        latest: str | None = None
        try:
            latest = await self.latest_trade_date(market)
        except Exception:
            pass
        self._cache.set(cache_key, data, ttl_for(date_str, latest))
        return data

    async def corp_breakdown(
        self,
        market: str,
        item: ItemMaster,
        corp_name: str,
        grade_code: str,
        unit_name: str,
        date_str: str,
    ) -> dict:
        """낙찰 상세: 경매결과 원본을 산지(출하지)·품종·친환경 구분별로 집계."""
        rows = await self._auction_rows_on(market, item, date_str)
        target_corp = (corp_name or ALL_CORP_NAME).strip() or ALL_CORP_NAME
        resolved_unit = unit_name.strip()
        if not resolved_unit:
            agg = aggregate_auction_grades(
                rows, item.name, AUCTION_CORP_ORDER.get(market)
            )
            resolved_unit = agg.get("unitName", "")
        data = auction_breakdown(rows, item.name, grade_code, target_corp, resolved_unit)
        grade_name = (
            AUCTION_GRADE_NAMES.get(grade_code, "")
            if grade_code != ALL_GRADE_CODE
            else "전체"
        )
        return {
            "market": market,
            "itemId": item.item_id,
            "date": date_str,
            "corpName": target_corp,
            "gradeCode": grade_code,
            "gradeName": grade_name,
            "gradeLabel": AUCTION_GRADE_LABELS.get(grade_code, ""),
            "unitName": resolved_unit,
            "totalQuantity": data["totalQuantity"],
            "originGroups": data["originGroups"],
            "origins": data["origins"],
            "breeds": data["breeds"],
            "eco": data["eco"],
        }

    async def _previous_auction_grades(
        self, market: str, item: ItemMaster, date_str: str
    ) -> dict | None:
        """기준일 직전의 경매결과가 있는 거래일 집계(최대 CORP_PREV_LOOKBACK_DAYS일 전)."""
        start = parse(date_str)
        for offset in range(1, CORP_PREV_LOOKBACK_DAYS + 1):
            candidate = fmt(start - timedelta(days=offset))
            try:
                data = await self._auction_grades_on(market, item, candidate)
            except Exception as exc:
                logger.warning(
                    "직전 거래일 경매결과 조회 실패(%s/%s %s): %s",
                    market,
                    item.item_id,
                    candidate,
                    exc,
                )
                continue
            if data.get("grades"):
                return data
        return None

    async def _corp_board_rows(self, market: str, date_str: str) -> list[dict]:
        return await self._client.query(
            CORP_BIX_ID,
            {
                "mrktDiv": MARKETS[market],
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

    @staticmethod
    def _select_corp_rows(
        rows: list[dict], item: ItemMaster
    ) -> tuple[str | None, dict[str, dict]]:
        """품목코드 일치 행 중 대표 단위(힌트 kg 우선) 품목명의 분류별 행을 고른다."""
        matched = [r for r in rows if str(r.get("품목코드", "")) == item.rptv_itm_cd]
        avg_rows = [r for r in matched if r.get("분류") == "평균"]
        hint = hint_kg(item)

        def _row_kg(row: dict) -> float | None:
            m = re.search(r"(\d+(?:\.\d+)?)\s*키", str(row.get("품목", "")))
            return float(m.group(1)) if m else None

        chosen_name = None
        if hint is not None:
            for row in avg_rows:
                kg = _row_kg(row)
                if kg is not None and abs(kg - hint) < 0.01:
                    chosen_name = row.get("품목")
                    break
        if chosen_name is None and avg_rows:
            chosen_name = avg_rows[0].get("품목")
        if chosen_name is None:
            return None, {}
        by_class = {
            r.get("분류"): r
            for r in matched
            if r.get("품목") == chosen_name and r.get("분류") in ("최고", "최저", "평균")
        }
        return chosen_name, by_class

    async def corporations(
        self,
        market: str,
        item: ItemMaster,
        date_str: str,
        allow_fallback: bool = False,
    ) -> dict:
        """법인별가격: 전체 행에서 품목코드로 필터링해 법인별 평균/최고/최저가 정규화.

        추가로 도매시장법인 경매결과(법인·단위·등급별 경락가)를 집계해 등급별
        법인 가격(`grades`)을 함께 내려준다.
        - `allow_fallback=True`(날짜 미지정)이면 해당 날짜에 품목 데이터가 없을 때
          최대 7일 전까지 직전 거래일을 찾는다 (휴장일·일부 품목 미거래 대응).
        """
        # fallback/explicit 결과가 섞이지 않도록 캐시 키를 분리한다
        cache_key = (
            f"corp|v3|{market}|{item.item_id}|{date_str}|fb{1 if allow_fallback else 0}"
        )
        cached = self._cache.get(cache_key)
        if cached is not None:
            return cached  # type: ignore[return-value]

        chosen_date = date_str
        chosen_name: str | None = None
        by_class: dict[str, dict] = {}
        max_offset = CORP_FALLBACK_DAYS if allow_fallback else 0
        start = parse(date_str)
        for offset in range(max_offset + 1):
            candidate = fmt(start - timedelta(days=offset))
            rows = await self._corp_board_rows(market, candidate)
            chosen_name, by_class = self._select_corp_rows(rows, item)
            if chosen_name is not None:
                chosen_date = candidate
                break
        if chosen_name is None:
            chosen_date = date_str

        avg_row = by_class.get("평균", {})
        display_names = CORP_DISPLAY_NAMES.get(market, {name: name for name in CORP_COLUMNS})
        columns = [col for col in CORP_COLUMNS if col in display_names]
        corporations = []
        for col in columns:
            corporations.append(
                {
                    "corpName": display_names[col],
                    "avgPrice": parse_price(by_class.get("평균", {}).get(col)),
                    "maxPrice": parse_price(by_class.get("최고", {}).get(col)),
                    "lowPrice": parse_price(by_class.get("최저", {}).get(col)),
                }
            )

        current: dict = {"unitName": "", "grades": [], "units": []}
        try:
            current = await self._auction_grades_on(market, item, chosen_date)
        except Exception as exc:  # 등급별 조회 실패 시 법인별 평균은 그대로 제공
            logger.warning(
                "경매결과 등급 조회 실패(%s/%s %s): %s",
                market,
                item.item_id,
                chosen_date,
                exc,
            )

        grade_units: list[dict] = []
        if current["grades"]:
            previous_units: list[dict] | None = None
            try:
                previous = await self._previous_auction_grades(market, item, chosen_date)
                previous_units = previous["units"] if previous else None
            except Exception as exc:
                logger.warning(
                    "직전 거래일 경매결과 조회 실패(%s/%s %s): %s",
                    market,
                    item.item_id,
                    chosen_date,
                    exc,
                )
            grade_units = with_unit_changes(current["units"], previous_units)

        result = {
            "market": market,
            "itemId": item.item_id,
            "date": chosen_date,
            "itemName": chosen_name or item.name,
            "todayAvg": parse_price(avg_row.get("금일가격")),
            "todayMax": parse_price(by_class.get("최고", {}).get("금일가격")),
            "todayLow": parse_price(by_class.get("최저", {}).get("금일가격")),
            "dayRate": parse_price(avg_row.get("평균")),
            "corporations": corporations,
            "grades": grade_units[0]["grades"] if grade_units else [],
            "gradeUnits": grade_units,
            "gradeUnit": current["unitName"] if grade_units else "",
            "gradeSource": "도매시장법인 경매결과(출하자 부여 등급)",
        }
        latest: str | None = None
        try:
            latest = await self.latest_trade_date(market)
        except Exception:
            pass
        self._cache.set(cache_key, result, ttl_for(date_str, latest))
        return result

    async def corp_trend(
        self,
        market: str,
        item: ItemMaster,
        corp_name: str,
        grade_code: str,
        unit_name: str,
        days: int,
        end_date: str,
    ) -> dict:
        """법인(ALL이면 등급 평균)·등급·단위의 최근 N일 가격 추이.

        날짜별 경매결과 집계(`_auction_grades_on`)를 최대 TREND_FETCH_CONCURRENCY개씩
        병렬 조회하고, 데이터가 없는 날짜(휴장일·미거래)는 건너뛴다.
        """
        target_corp = (corp_name or ALL_CORP_NAME).strip() or ALL_CORP_NAME
        end = parse(end_date)
        dates = [fmt(end - timedelta(days=offset)) for offset in range(days - 1, -1, -1)]
        semaphore = asyncio.Semaphore(TREND_FETCH_CONCURRENCY)

        async def load(date_str: str) -> tuple[str, dict | None]:
            async with semaphore:
                try:
                    return date_str, await self._auction_grades_on(market, item, date_str)
                except Exception as exc:
                    logger.warning(
                        "추이 경매결과 조회 실패(%s/%s %s): %s",
                        market,
                        item.item_id,
                        date_str,
                        exc,
                    )
                    return date_str, None

        loaded = await asyncio.gather(*(load(date_str) for date_str in dates))

        resolved_unit = unit_name.strip()
        if not resolved_unit:
            for _date_str, data in reversed(loaded):
                if data and data.get("unitName"):
                    resolved_unit = data["unitName"]
                    break

        points: list[dict] = []
        for date_str, data in loaded:
            point = trend_point(data, resolved_unit, grade_code, target_corp)
            if point is not None:
                points.append({"date": date_str, **point})

        return {
            "market": market,
            "itemId": item.item_id,
            "corpName": target_corp,
            "gradeCode": grade_code,
            "gradeName": AUCTION_GRADE_NAMES.get(grade_code, ""),
            "unitName": resolved_unit,
            "days": days,
            "endDate": fmt(end),
            "points": points,
        }
