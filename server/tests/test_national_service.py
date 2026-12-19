"""전국 시장 서비스: 휴장일 건너뛰기(전일 대비)·기준일 탐색 단위 테스트."""

import unittest
from datetime import timedelta

from app.cache import SqliteCache
from app.common import fmt, today_kst
from app.national_service import NationalService


class FakeCalendarNationalService(NationalService):
    """has_data/rows를 가짜 거래일·행으로 대체한 서비스."""

    def __init__(self, open_days: set[str], rows_by_date: dict[str, list[dict]] | None = None):
        self._open_days = open_days
        self._rows_by_date = rows_by_date or {}
        # 부모의 _agro/_cache 대신 테스트용 캐시(임시 파일 없이 메모리 대체는 어려워 tmp 사용)
        import tempfile
        self._tmp = tempfile.TemporaryDirectory()
        super().__init__(None, SqliteCache(self._tmp.name + "/cache.db"))

    def cleanup(self):
        self._tmp.cleanup()

    async def has_data(self, market: str, date_str: str) -> bool:
        return date_str in self._open_days

    async def rows(self, market: str, date_str: str, item=None) -> list[dict]:
        return self._rows_by_date.get(date_str, [])


def _carrot_row(date_str: str, price: int, qty: int = 10) -> dict:
    return {
        "date": date_str,
        "market": "SUWON",
        "itemName": "당근",
        "breedName": "당근",
        "spec": "20kg 상자",
        "quantity": qty,
        "price": price,
    }


class PrevTradeDateTest(unittest.IsolatedAsyncioTestCase):
    async def test_prev_skips_closed_days(self):
        # 2026-12-14(월)의 직전 거래일은 12-13(일)·12-12(토 휴장 가정)을 건너뛴 12-11(금)
        svc = FakeCalendarNationalService(open_days={"20261211", "20261214"})
        try:
            prev = await svc.prev_trade_date("SUWON", "20261214")
            self.assertEqual(prev, "20261211")
        finally:
            svc.cleanup()

    async def test_prev_is_none_when_no_open_day_within_window(self):
        svc = FakeCalendarNationalService(open_days=set())
        try:
            self.assertIsNone(await svc.prev_trade_date("SUWON", "20261214"))
        finally:
            svc.cleanup()

    async def test_latest_trade_date_uses_calendar(self):
        latest_open = fmt(today_kst() - timedelta(days=2))
        svc = FakeCalendarNationalService(open_days={latest_open})
        try:
            self.assertEqual(await svc.latest_trade_date("SUWON"), latest_open)
        finally:
            svc.cleanup()


class NationalSummaryPrevDayTest(unittest.IsolatedAsyncioTestCase):
    async def test_day_rate_compares_with_previous_trading_day(self):
        # 월요일(12/14) 양파(당근) 시세가 금요일(12/11)과 비교되어야 한다 (토·일 데이터 없음)
        rows_by_date = {
            "20261214": [_carrot_row("20261214", 20000)],
            "20261211": [_carrot_row("20261211", 10000)],
        }
        svc = FakeCalendarNationalService(
            open_days={"20261211", "20261214"}, rows_by_date=rows_by_date
        )
        try:
            summary = await svc.summary("SUWON", "20261214")
            carrot = next(i for i in summary["items"] if i["itemId"] == "carrot")
            self.assertEqual(carrot["avgPrice"], 20000.0)
            self.assertEqual(carrot["dayRate"], 200.0)
            self.assertEqual(carrot["dayGap"], 10000.0)
        finally:
            svc.cleanup()

    async def test_no_previous_data_leaves_day_rate_zero(self):
        svc = FakeCalendarNationalService(
            open_days={"20261214"}, rows_by_date={"20261214": [_carrot_row("20261214", 20000)]}
        )
        try:
            summary = await svc.summary("SUWON", "20261214")
            carrot = next(i for i in summary["items"] if i["itemId"] == "carrot")
            self.assertEqual(carrot["dayRate"], 0.0)
        finally:
            svc.cleanup()


if __name__ == "__main__":
    unittest.main()
