"""일일 배치 수집기.

장 마감 후(KST 15:30) 전국 시장 요약 데이터를 미리 수집해 날짜별 캐시에 저장한다.
앱 요청은 캐시에서 즉시 응답하므로 상류 API 호출 횟수와 응답 지연을 모두 줄인다.

- 가락/강서(BIX5): 최신 거래일 요약
- 전국 공영도매시장(aT 실시간 경매): 시장별 최신 거래일 + 직전 거래일 요약
  (휴장일에는 시장별 최신 거래일을 1회만 탐색해 품목×역탐색 폭증을 막는다)
- 산지공판장(aT localSale, 일 100건 제한): 최신 거래일 + 직전 거래일만 수집
"""

from __future__ import annotations

import asyncio
import logging
from datetime import datetime, timedelta, timezone

from .agromarket_client import NATIONAL_MARKETS
from .bix_service import BixService
from .common import fmt, parse, today_kst
from .items import MARKETS
from .local_service import LocalService
from .national_service import NationalService

logger = logging.getLogger(__name__)

KST = timezone(timedelta(hours=9))
BATCH_HOUR = 15
BATCH_MINUTE = 30


async def _collect_national_market(
    national: NationalService, market: str, semaphore: asyncio.Semaphore
) -> None:
    async with semaphore:
        try:
            effective = await national.latest_trade_date(market)
            await national.summary(market, effective)
            prev = await national.prev_trade_date(market, effective)
            if prev:
                await national.summary(market, prev)
        except Exception as exc:
            logger.warning("수집 실패 %s: %s", market, exc)


async def _collect_local(local: LocalService, date_str: str) -> None:
    """산지공판장: 최신 거래일을 찾아 당일+직전 거래일 저장본을 만든다."""
    found_day: str | None = None
    cursor = parse(date_str)
    for _ in range(5):
        day = fmt(cursor)
        collected = await local.collect_day(day)
        if collected:
            found_day = day
            logger.info("산지공판장 수집: %s (%d행)", day, collected)
            break
        cursor -= timedelta(days=1)
    if not found_day:
        logger.info("산지공판장 수집: %s 최근 5일 데이터 없음", date_str)
        return
    prev_cursor = parse(found_day) - timedelta(days=1)
    for _ in range(4):
        prev_day = fmt(prev_cursor)
        prev_collected = await local.collect_day(prev_day)
        if prev_collected:
            logger.info("산지공판장 직전 거래일 수집: %s (%d행)", prev_day, prev_collected)
            break
        prev_cursor -= timedelta(days=1)
    await local.summary(found_day)


async def collect_day(
    bix: BixService, national: NationalService, local: LocalService, date_str: str
) -> None:
    """특정 날짜의 전 시장 요약을 수집해 캐시에 저장한다 (캐시 워밍)."""
    logger.info("배치 수집 시작: %s", date_str)
    # 가락/강서 (BIX5)
    for market in MARKETS:
        try:
            await bix.summary(market, date_str)
        except Exception as exc:
            logger.warning("수집 실패 %s %s: %s", market, date_str, exc)

    # 전국 공영도매시장 (aT 실시간 경매) — 시장별 최신/직전 거래일
    semaphore = asyncio.Semaphore(4)
    await asyncio.gather(
        *(
            _collect_national_market(national, market, semaphore)
            for market in NATIONAL_MARKETS
        )
    )

    # 산지공판장 (일 100건 제한 → 하루 1회 배치에서만 수집)
    try:
        await _collect_local(local, date_str)
    except Exception as exc:
        logger.warning("수집 실패 SANJI %s: %s", date_str, exc)
    logger.info("배치 수집 완료: %s", date_str)


def _next_run_delay(now: datetime) -> float:
    """다음 수집 시각(매일 KST 15:30)까지의 대기 초를 구한다."""
    target = now.replace(hour=BATCH_HOUR, minute=BATCH_MINUTE, second=0, microsecond=0)
    if target <= now:
        target += timedelta(days=1)
    return (target - now).total_seconds()


async def collector_loop(
    bix: BixService, national: NationalService, local: LocalService
) -> None:
    """기동 시 최신 거래일 수집 + 매일 15:30 KST 정기 수집."""
    try:
        latest = await bix.latest_trade_date("GARAK")
        await collect_day(bix, national, local, latest)
    except Exception as exc:
        logger.warning("기동 수집 실패: %s", exc)

    while True:
        delay = _next_run_delay(datetime.now(KST))
        logger.info("다음 배치 수집까지 %.0f초 대기", delay)
        await asyncio.sleep(delay)
        try:
            await collect_day(bix, national, local, fmt(today_kst()))
        except Exception as exc:
            logger.warning("정기 수집 실패: %s", exc)
