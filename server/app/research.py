"""가락·강서 매입 비교용 낙찰 물량. 개별 거래 식별 정보는 전달하지 않는다."""
import asyncio
import logging
import math
from collections import defaultdict
from datetime import timedelta

from .common import auction_grade, fmt, normalize_corp_name, origin_group, parse_price

log = logging.getLogger(__name__)
_slots = asyncio.Semaphore(5)


def lots(rows, name):
    quantities = defaultdict(float)
    for row in rows:
        if str(row.get("RPTV_ITM_NM", "")).strip() != name:
            continue
        grade = auction_grade(row.get("GRD_NM"))
        corp = normalize_corp_name(row.get("CORP_NM"))
        unit = str(row.get("UNIT_NM") or "").strip()
        price = parse_price(row.get("GARK_PRCE"))
        qty = parse_price(row.get("DEAL_QTY"))
        if not grade or not corp or not unit or not (0 < price < math.inf and 0 < qty < math.inf):
            continue
        origin = str(row.get("CORP_ORGN_NM") or "").strip() or "미상"
        breed = str(row.get("CORP_VRTS_NM") or "").strip() or name
        quantities[corp, grade[0], unit, origin, breed, price] += qty
    return [
        dict(corp=c, grade=g, unit=u, place=o, origin=origin_group(o, b),
             breed=b, price=p, qty=q)
        for (c, g, u, o, b, p), q in quantities.items()
    ]


async def market_days(bix, item, end, days):
    async def load(market, day):
        date = fmt(day)
        async with _slots:
            try:
                rows = await bix._auction_rows_on(market, item, date)
                return dict(market=market, date=date, failed=False, lots=lots(rows, item.name))
            except Exception:
                log.exception("매입 시세 조회 실패 %s %s", market, date)
                return dict(market=market, date=date, failed=True, lots=[])

    return await asyncio.gather(*(load(m, end - timedelta(days=i))
                                  for i in range(days) for m in ("GARAK", "GANGSEO")))
