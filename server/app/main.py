"""농가온 시세 API 서버.

가락·강서시장(BIX5)과 전국 공영도매시장·산지공판장(aT) 경매 시세를 앱에 공급한다.
앱 자동 업데이트용 GitHub 릴리즈 정보도 프록시한다.
"""

from __future__ import annotations

import asyncio
import logging
import os
from contextlib import asynccontextmanager
from datetime import datetime, timedelta

import httpx
from fastapi import FastAPI, HTTPException, Query, Request
from fastapi.responses import Response

from .agromarket_client import ALL_MARKET_CODES, AgroMarketClient
from .bix_service import BixService
from .cache import SqliteCache
from .collector import collector_loop
from .common import fmt, parse, today_kst
from .garak_client import GarakBixClient, GarakBixError
from .hkck_client import HkckClient
from .items import CORPORATIONS, ITEMS, ITEM_MAP, MARKETS
from .local_service import MARKET as LOCAL_MARKET
from .local_service import LocalService
from .national_service import NationalService
from .release_proxy import build_release_summary
from .research import market_days

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
# httpx는 INFO 레벨에서 요청 URL(쿼리스트링 포함)을 로깅한다.
# 산지공판장 OpenAPI 키(serviceKey)가 로그에 남지 않도록 WARNING 이상만 기록한다.
logging.getLogger("httpx").setLevel(logging.WARNING)
logging.getLogger("httpcore").setLevel(logging.WARNING)
logger = logging.getLogger(__name__)

DATA_DIR = os.environ.get("NONGKAON_DATA_DIR", "./data")
GITHUB_OWNER = os.environ.get("GITHUB_OWNER", "murse2000")
GITHUB_REPO = os.environ.get("GITHUB_REPO", "NongGaOn")
ADMIN_TOKEN = os.environ.get("ADMIN_TOKEN", "")

client = GarakBixClient()
hkck_client = HkckClient()
agro_client = AgroMarketClient()
cache = SqliteCache(os.path.join(DATA_DIR, "cache.db"))
bix = BixService(client, cache, hkck_client)
national = NationalService(agro_client, cache)
local = LocalService(agro_client, cache)


@asynccontextmanager
async def lifespan(_app: FastAPI):
    # 기동 시 최신 거래일 수집 + 매일 15:30 KST 정기 수집 (일 100건 API 한도 보호)
    collector_task = asyncio.create_task(collector_loop(bix, national, local))
    try:
        yield
    finally:
        collector_task.cancel()
        await client.aclose()
        await hkck_client.aclose()
        await agro_client.aclose()


app = FastAPI(title="NongGaOn Sise API", version="1.0.0", lifespan=lifespan)

BIX_MARKETS = set(MARKETS)


def _upstream_error(exc: Exception) -> HTTPException:
    # 예외 원문(업스트림 URL·파라미터 포함 가능)은 서버 로그에만 남기고 클라이언트에는 일반 메시지
    logger.exception("upstream error")
    return HTTPException(status_code=502, detail="시세 데이터를 불러오지 못했습니다. 잠시 후 다시 시도해주세요.")


def _date_or_400(date: str | None) -> str | None:
    """yyyyMMdd 형식 검증. 잘못된 값이면 400."""
    if date is None:
        return None
    try:
        datetime.strptime(date, "%Y%m%d")
    except ValueError:
        raise HTTPException(status_code=400, detail="날짜 형식은 yyyyMMdd 입니다")
    return date


def _item_or_404(item_id: str):
    item = ITEM_MAP.get(item_id)
    if item is None:
        raise HTTPException(status_code=404, detail=f"알 수 없는 품목: {item_id}")
    return item


def _is_national(market: str) -> bool:
    return market not in BIX_MARKETS and market in ALL_MARKET_CODES


def _check_market(market: str) -> str:
    if market not in BIX_MARKETS and market not in ALL_MARKET_CODES and market != LOCAL_MARKET:
        raise HTTPException(status_code=400, detail=f"알 수 없는 시장: {market}")
    return market


async def _latest_national_rep(market: str, date: str | None, item_id: str) -> dict:
    """법인별 비교가 없는 시장(전국·산지공판장): 요약 행에서 해당 품목 대표값을 뽑는다."""
    if market == LOCAL_MARKET:
        date_str = date or local.latest_date()
        summary = await local.summary(date_str)
    else:
        date_str = date or await national.latest_trade_date(market)
        summary = await national.summary(market, date_str)
    rep = next((i for i in summary["items"] if i["itemId"] == item_id), None)
    return {
        "market": market,
        "itemId": item_id,
        "date": date_str,
        "itemName": rep["itemName"] if rep else ITEM_MAP[item_id].name,
        "todayAvg": rep["avgPrice"] if rep else 0.0,
        "todayMax": rep["maxPrice"] if rep else 0.0,
        "todayLow": rep["lowPrice"] if rep else 0.0,
        "dayRate": rep["dayRate"] if rep else 0.0,
        "corporations": [],
        "grades": [],
        "gradeUnits": [],
        "gradeUnit": "",
        "gradeSource": "",
    }


@app.get("/health")
async def health() -> dict:
    return {"status": "ok", "service": "nonggaon-sise-api"}


@app.get("/api/v1/meta")
async def meta() -> dict:
    dates = {}
    for market in MARKETS:
        try:
            dates[market] = await bix.latest_trade_date(market)
        except Exception:
            dates[market] = None
    return {
        "service": "nonggaon-sise-api",
        "version": "1.0.0",
        "today": fmt(today_kst()),
        "latestTradeDate": dates,
        "markets": [
            {"code": "GARAK", "name": "가락시장"},
            {"code": "GANGSEO", "name": "강서시장"},
        ],
    }


@app.get("/api/v1/items")
async def items() -> dict:
    return {
        "items": [
            {
                "itemId": item.item_id,
                "name": item.name,
                "handlClssCd": item.handl_clss_cd,
                "rptvItmCd": item.rptv_itm_cd,
                "unitHint": item.unit_hint,
            }
            for item in ITEMS
        ]
    }


@app.get("/api/v1/markets")
async def markets() -> dict:
    """지원 도매시장 목록 (가락·강서 + 전국 공영도매시장 + 산지공판장).

    `hasCorporations`가 true인 시장만 법인별 비교를 제공한다.
    앱은 이 목록을 그대로 사용해 시장 선택지를 구성한다.
    """
    result = [
        {"code": "GARAK", "name": "가락시장", "source": "BIX5", "hasCorporations": True},
        {"code": "GANGSEO", "name": "강서시장", "source": "BIX5", "hasCorporations": True},
    ]
    for code, (_whsal_cd, name) in ALL_MARKET_CODES.items():
        if code in BIX_MARKETS:
            continue
        result.append(
            {"code": code, "name": name, "source": "aT도매유통정보", "hasCorporations": False}
        )
    result.append(
        {"code": LOCAL_MARKET, "name": "산지공판장", "source": "aT산지공판장", "hasCorporations": False}
    )
    return {"markets": result}


@app.get("/api/v1/summary")
async def summary(market: str = Query("GARAK"), date: str | None = Query(None)) -> dict:
    _check_market(market)
    date = _date_or_400(date)
    try:
        if market == LOCAL_MARKET:
            return await local.summary(date)
        if _is_national(market):
            return await national.summary(market, date)
        return await bix.summary(market, date)
    except GarakBixError as exc:
        raise _upstream_error(exc) from exc


@app.get("/api/v1/prices")
async def prices(
    market: str = Query("GARAK"),
    item: str = Query(...),
    days: int = Query(30, ge=1, le=92),
    grade: str = Query("ALL"),
) -> dict:
    _check_market(market)
    master = _item_or_404(item)
    try:
        if market == LOCAL_MARKET:
            end = parse(local.latest_date())
            start = end - timedelta(days=days - 1)
            points = await local.series(master, fmt(start), fmt(end))
        elif _is_national(market):
            end = parse(await national.latest_trade_date(market))
            start = end - timedelta(days=days - 1)
            points = await national.series(market, master, fmt(start), fmt(end))
        else:
            end = parse(await bix.latest_trade_date(market))
            start = end - timedelta(days=days - 1)
            points = await bix.series(market, master, fmt(start), fmt(end), grade_cd=grade)
    except GarakBixError as exc:
        raise _upstream_error(exc) from exc
    return {
        "market": market,
        "itemId": item,
        "gradeCode": grade,
        "points": points,
    }


@app.get("/api/v1/prices/range")
async def prices_range(
    market: str = Query("GARAK"),
    item: str = Query(...),
    start: str = Query(...),
    end: str = Query(...),
    grade: str = Query("ALL"),
) -> dict:
    _check_market(market)
    master = _item_or_404(item)
    try:
        start_date, end_date = parse(start), parse(end)
    except ValueError:
        raise HTTPException(status_code=400, detail="날짜 형식은 yyyyMMdd")
    if end_date < start_date or (end_date - start_date).days > 92:
        raise HTTPException(status_code=400, detail="조회 기간은 최대 92일입니다")
    try:
        if market == LOCAL_MARKET:
            points = await local.series(master, start, end)
        elif _is_national(market):
            points = await national.series(market, master, start, end)
        else:
            points = await bix.series(market, master, start, end, grade_cd=grade)
    except GarakBixError as exc:
        raise _upstream_error(exc) from exc
    return {"market": market, "itemId": item, "gradeCode": grade, "points": points}


@app.get("/api/v1/grades")
async def grades(
    market: str = Query("GARAK"),
    item: str = Query(...),
    date: str | None = Query(None),
) -> dict:
    _check_market(market)
    master = _item_or_404(item)
    date = _date_or_400(date)
    try:
        if market == LOCAL_MARKET:
            return {
                "market": market,
                "itemId": item,
                "date": date or local.latest_date(),
                "grades": [],
            }
        if _is_national(market):
            # 전국 시장은 등급별 집계가 없음
            date_str = date or await national.latest_trade_date(market)
            return {"market": market, "itemId": item, "date": date_str, "grades": []}
        date_str = date or await bix.latest_trade_date(market)
        rows = await bix.grades(market, master, date_str)
    except GarakBixError as exc:
        raise _upstream_error(exc) from exc
    return {"market": market, "itemId": item, "date": date_str, "grades": rows}


@app.get("/api/v1/corps")
async def corps(
    market: str = Query("GARAK"),
    item: str = Query(...),
    date: str | None = Query(None),
) -> dict:
    _check_market(market)
    master = _item_or_404(item)
    date = _date_or_400(date)
    try:
        if market == LOCAL_MARKET or _is_national(market):
            return await _latest_national_rep(market, date, item)
        date_str = date or await bix.latest_trade_date(market)
        return await bix.corporations(market, master, date_str, allow_fallback=date is None)
    except GarakBixError as exc:
        raise _upstream_error(exc) from exc


@app.get("/api/v1/corps/trend")
async def corps_trend(
    market: str = Query("GARAK"),
    item: str = Query(...),
    corp: str = Query("ALL"),
    grade: str = Query("0"),
    unit: str = Query(""),
    days: int = Query(7, ge=1, le=30),
    date: str | None = Query(None),
) -> dict:
    """법인·등급·단위 가격 추이 (일별 경매결과 집계).

    corp=ALL이면 등급 전체 평균(시장 평균) 추이. unit이 비면 최근 거래일 대표 단위.
    """
    _check_market(market)
    master = _item_or_404(item)
    date = _date_or_400(date)
    if grade not in ("0", "1", "2", "3"):
        raise HTTPException(status_code=400, detail="등급 코드는 0~3 입니다")
    if market == LOCAL_MARKET or _is_national(market):
        return {
            "market": market,
            "itemId": item,
            "corpName": corp,
            "gradeCode": grade,
            "gradeName": "",
            "unitName": unit,
            "days": days,
            "endDate": date or "",
            "points": [],
        }
    try:
        end_date = date or await bix.latest_trade_date(market)
        return await bix.corp_trend(market, master, corp, grade, unit, days, end_date)
    except GarakBixError as exc:
        raise _upstream_error(exc) from exc


@app.get("/api/v1/corps/breakdown")
async def corps_breakdown(
    market: str = Query("GARAK"),
    item: str = Query(...),
    corp: str = Query("ALL"),
    grade: str = Query("0"),
    unit: str = Query(""),
    date: str | None = Query(None),
) -> dict:
    """낙찰 상세: 산지(출하지)·품종·친환경 구분별 평균 경락가/물량."""
    _check_market(market)
    master = _item_or_404(item)
    date = _date_or_400(date)
    if grade not in ("0", "1", "2", "3", "ALL"):
        raise HTTPException(status_code=400, detail="등급 코드는 0~3 또는 ALL 입니다")
    if market == LOCAL_MARKET or _is_national(market):
        return {
            "market": market,
            "itemId": item,
            "date": date or "",
            "corpName": corp,
            "gradeCode": grade,
            "gradeName": "",
            "gradeLabel": "",
            "unitName": unit,
            "totalQuantity": 0.0,
            "originGroups": [],
            "origins": [],
            "breeds": [],
            "eco": [],
        }
    try:
        date_str = date or await bix.latest_trade_date(market)
        return await bix.corp_breakdown(market, master, corp, grade, unit, date_str)
    except GarakBixError as exc:
        raise _upstream_error(exc) from exc


@app.get("/api/v1/purchase")
async def purchase(item: str, offset: int = Query(0, ge=0, le=364),
                   days: int = Query(7, ge=1, le=7), end: str | None = None):
    master = _item_or_404(item)
    today = today_kst()
    anchor = parse(_date_or_400(end)) if end else today
    if not today - timedelta(days=365) <= anchor <= today:
        raise HTTPException(400, "조회 기준일 범위 오류")
    return {"anchor": fmt(anchor), "days": await market_days(
        bix, master, anchor - timedelta(days=offset), days)}


@app.get("/api/v1/market-compare")
async def market_compare(item: str = Query(...)) -> dict:
    """품목별 가락·강서(도매법인 평균)와 전국 공영도매시장·산지공판장 평균가 비교."""
    master = _item_or_404(item)
    markets: list[dict] = []

    def _pick(summary: dict) -> dict | None:
        return next((i for i in summary.get("items", []) if i.get("itemId") == item), None)

    for code, name in (("GARAK", "가락시장"), ("GANGSEO", "강서시장")):
        try:
            summary = bix.cached_summary(code)
            rep = _pick(summary) if summary else None
            if summary and rep and rep.get("avgPrice", 0) > 0:
                markets.append(
                    {
                        "code": code,
                        "name": name,
                        "source": "BIX5 도매법인 평균",
                        "avgPrice": rep["avgPrice"],
                        "dayRate": rep.get("dayRate", 0.0),
                        "date": summary.get("date", ""),
                    }
                )
        except Exception as exc:  # noqa: BLE001
            logger.warning("시장 비교 조회 실패 %s: %s", code, exc)

    # 전국 시장·산지공판장은 배치가 저장한 요약 캐시만 사용한다 (상류 호출 없음)
    for code, (_whsal, name) in ALL_MARKET_CODES.items():
        try:
            summary = national.cached_latest_summary(code)
            rep = _pick(summary) if summary else None
            if summary and rep and rep.get("avgPrice", 0) > 0:
                markets.append(
                    {
                        "code": code,
                        "name": name,
                        "source": "aT 도매유통정보",
                        "avgPrice": rep["avgPrice"],
                        "dayRate": rep.get("dayRate", 0.0),
                        "date": summary.get("date", ""),
                    }
                )
        except Exception as exc:  # noqa: BLE001
            logger.warning("시장 비교 조회 실패 %s: %s", code, exc)

    try:
        summary = local.cached_latest_summary()
        rep = _pick(summary) if summary else None
        if summary and rep and rep.get("avgPrice", 0) > 0:
            markets.append(
                {
                    "code": LOCAL_MARKET,
                    "name": "산지공판장",
                    "source": "aT 산지공판장",
                    "avgPrice": rep["avgPrice"],
                    "dayRate": rep.get("dayRate", 0.0),
                    "date": summary.get("date", ""),
                }
            )
    except Exception as exc:  # noqa: BLE001
        logger.warning("시장 비교 조회 실패 %s: %s", LOCAL_MARKET, exc)

    markets.sort(key=lambda m: (-m["avgPrice"], m["name"]))
    return {"itemId": item, "itemName": master.name, "markets": markets}


@app.get("/api/v1/auctions")
async def auctions(
    market: str = Query("GARAK"),
    item: str = Query(...),
    date: str | None = Query(None),
) -> dict:
    """일자별 개별 낙찰 내역 (행 단위 경락가)."""
    _check_market(market)
    master = _item_or_404(item)
    date = _date_or_400(date)
    try:
        if market == LOCAL_MARKET:
            return await local.auctions(master, date or local.latest_date())
        if _is_national(market):
            date_str = date or await national.latest_trade_date(market)
            return await national.auctions(market, master, date_str)
        date_str = date or await bix.latest_trade_date(market)
        return await bix.auctions(market, master, date_str)
    except GarakBixError as exc:
        raise _upstream_error(exc) from exc


@app.get("/api/v1/sources")
async def sources() -> dict:
    return {
        "sources": [
            {
                "name": "서울시농수산식품공사 유통정보 (가락·강서시장)",
                "url": "https://www.garak.co.kr/youtong/index.do",
                "description": "가락시장·강서시장 경매제 품종별가격, 전일까지 거래 완료 기준",
            },
            {
                "name": "한국청과",
                "url": "https://www.hkck.co.kr",
                "description": "당일시세현황·실시간경매내역 공개",
            },
            {
                "name": "aT 도매시장 통합홈페이지",
                "url": "https://at.agromarket.kr",
                "description": "전국 공영도매시장 실시간 경매현황, 산지공판장 거래내역",
            },
        ],
        "corporations": [
            {
                "corpId": corp.corp_id,
                "name": corp.name,
                "homepageUrl": corp.homepage_url,
                "note": corp.note,
            }
            for corp in CORPORATIONS
        ],
    }


RELEASE_CACHE_KEY = "github_latest_release|v2"
RELEASE_META_TTL_SECONDS = 30 * 24 * 3600  # ETag 재검증용 보관 (응답은 매 요청 최신 여부 확인)
_release_lock = asyncio.Lock()


@app.get("/api/app/latest")
async def app_latest() -> dict:
    """GitHub 최신 릴리즈 프록시 (앱 자동 업데이트용).

    매 요청마다 ETag 조건부 요청(If-None-Match)으로 GitHub에 최신 여부를 확인한다.
    - 변경 없음(304): 캐시된 결과를 즉시 반환 (조건부 요청은 GitHub 호출 한도에 미산입)
    - 새 릴리즈(200): 즉시 갱신해 반환 → 새 버전 릴리즈가 캐시 지연 없이 앱에 노출
    - GitHub 장애: 캐시된 결과로 폴백 (캐시도 없으면 502)
    """
    cached_entry = cache.get(RELEASE_CACHE_KEY)
    cached_result: dict | None = None
    cached_etag: str | None = None
    if isinstance(cached_entry, dict) and "result" in cached_entry:
        cached_result = cached_entry.get("result")
        cached_etag = cached_entry.get("etag")

    url = f"https://api.github.com/repos/{GITHUB_OWNER}/{GITHUB_REPO}/releases/latest"
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "nonggaon-sise-api",
    }
    if cached_etag:
        headers["If-None-Match"] = cached_etag

    async with _release_lock:
        # 락 대기 중 다른 요청이 갱신했을 수 있어 캐시를 다시 읽는다
        cached_entry = cache.get(RELEASE_CACHE_KEY)
        if isinstance(cached_entry, dict) and "result" in cached_entry:
            cached_result = cached_entry.get("result")
            cached_etag = cached_entry.get("etag")
            headers["If-None-Match"] = cached_etag

        try:
            async with httpx.AsyncClient(timeout=10.0) as http:
                resp = await http.get(url, headers=headers)
            if resp.status_code == 304 and cached_result is not None:
                return cached_result
            resp.raise_for_status()
            release = resp.json()
        except (httpx.HTTPError, ValueError) as exc:
            logger.warning("GitHub 릴리즈 조회 실패: %s", exc)
            if cached_result is not None:
                return cached_result
            raise HTTPException(
                status_code=502, detail="릴리즈 정보를 조회하지 못했습니다."
            ) from exc

        result = build_release_summary(release)
        cache.set(
            RELEASE_CACHE_KEY,
            {"etag": resp.headers.get("etag"), "result": result},
            RELEASE_META_TTL_SECONDS,
        )
        return result


@app.middleware("http")
async def add_server_header(request: Request, call_next) -> Response:
    response: Response = await call_next(request)
    response.headers["X-Service"] = "nonggaon-sise-api"
    return response


@app.post("/api/admin/cache/clear")
async def clear_cache(request: Request) -> dict:
    if not ADMIN_TOKEN or request.headers.get("X-Admin-Token") != ADMIN_TOKEN:
        raise HTTPException(status_code=403, detail="관리자 토큰이 필요합니다")
    deleted = cache.clear()
    return {"deleted": deleted}
