"""일일 배치 수집기.

장 마감 후(KST 15:30) 전국 시장 요약 데이터를 미리 수집해 날짜별 캐시에 저장한다.
앱 요청은 캐시에서 즉시 응답하므로 상류 API 호출 횟수와 응답 지연을 모두 줄인다.
"""

from __future__ import annotations

import asyncio
import logging
from datetime import datetime, timedelta, timezone

from .agromarket_client import NATIONAL_MARKETS
from .items import ITEMS, MARKETS
from .pricing import PricingService, fmt, parse, today_kst

logger = logging.getLogger(__name__)

KST = timezone(timedelta(hours=9))
BATCH_HOUR = 15
BATCH_MINUTE = 30


async def collect_day(pricing: PricingService, date_str: str) -> None:
    """특정 날짜의 전 시장 요약을 수집해 캐시에 저장한다 (캐시 워밍)."""
    logger.info("배치 수집 시작: %s", date_str)
    # 가락/강서 (BIX)
    for market in MARKETS:
        try:
            await pricing.summary(market, date_str)
        except Exception as exc:
            logger.warning("수집 실패 %s %s: %s", market, date_str, exc)
    # 전국 공영도매시장 (aT 실시간 경매)
    semaphore = asyncio.Semaphore(4)

    async def one(market: str) -> None:
        async with semaphore:
            try:
                await pricing.national_summary(market, date_str)
            except Exception as exc:
                logger.warning("수집 실패 %s %s: %s", market, date_str, exc)

    await asyncio.gather(*(one(m) for m in NATIONAL_MARKETS))
    # 산지공판장: 일 100건 제한 하에서 하루 1회만 수집해 날짜별로 저장한다.
    # 앱 요청은 이 저장본만 조회하므로 상류 호출은 배치에서만 발생한다.
    # 해당 날짜에 거래가 없으면(휴장일 등) 최대 4일 전까지 최신 거래일을 찾아 수집하고,
    # 전일 대비 계산을 위해 직전 거래일(최대 4일 전)도 함께 수집한다.
    try:
        found_day: str | None = None
        cursor = parse(date_str)
        for _ in range(5):
            day = fmt(cursor)
            collected = await pricing.collect_local_day(day)
            if collected:
                found_day = day
                logger.info("산지공판장 수집: %s (%d행)", day, collected)
                break
            cursor -= timedelta(days=1)
        if found_day:
            prev_cursor = parse(found_day) - timedelta(days=1)
            for _ in range(4):
                prev_day = fmt(prev_cursor)
                prev_collected = await pricing.collect_local_day(prev_day)
                if prev_collected:
                    logger.info("산지공판장 직전 거래일 수집: %s (%d행)", prev_day, prev_collected)
                    break
                prev_cursor -= timedelta(days=1)
            await pricing.local_summary(found_day)
        else:
            logger.info("산지공판장 수집: %s 최근 5일 데이터 없음", date_str)
    except Exception as exc:
        logger.warning("수집 실패 SANJI %s: %s", date_str, exc)
    logger.info("배치 수집 완료: %s", date_str)


def _next_run_delay(now: datetime) -> float:
    """다음 수집 시각(매일 KST 15:30)까지의 대기 초를 구한다."""
    target = now.replace(hour=BATCH_HOUR, minute=BATCH_MINUTE, second=0, microsecond=0)
    if target <= now:
        target += timedelta(days=1)
    return (target - now).total_seconds()


async def collector_loop(pricing: PricingService) -> None:
    """기동 시 최신 거래일 수집 + 매일 15:30 KST 정기 수집."""
    # 기동 직후: 최신 거래일 수집 (이미 수집돼 있으면 캐시 히트로 즉시 종료)
    try:
        latest = await pricing.latest_trade_date("GARAK")
        await collect_day(pricing, latest)
    except Exception as exc:
        logger.warning("기동 수집 실패: %s", exc)

    while True:
        delay = _next_run_delay(datetime.now(KST))
        logger.info("다음 배치 수집까지 %.0f초 대기", delay)
        await asyncio.sleep(delay)
        try:
            await collect_day(pricing, fmt(today_kst()))
        except Exception as exc:
            logger.warning("정기 수집 실패: %s", exc)
