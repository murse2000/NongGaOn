import unittest
from datetime import date
from types import SimpleNamespace

from app.research import lots, market_days


class PurchaseTest(unittest.IsolatedAsyncioTestCase):
    def test_price_buckets(self):
        row = dict(RPTV_ITM_NM="당근", GRD_NM="특(1등)", CORP_NM="서울청과(주)",
                   UNIT_NM="20kg", GARK_PRCE=30000, DEAL_QTY=5, CORP_ORGN_NM="제주시")
        result = lots([row, row, dict(row, UNIT_NM="10kg", CORP_VRTS_NM="당근(수입)"),
                       dict(row, GARK_PRCE=0), dict(row, RPTV_ITM_NM="감자")], "당근")
        self.assertEqual([(it["unit"], it["qty"], it["origin"]) for it in result],
                         [("20kg", 10, "국내산"), ("10kg", 5, "수입산")])

    async def test_failure_is_not_empty_trade(self):
        class Source:
            async def _auction_rows_on(self, market, item, day):
                if market == "GARAK":
                    raise TimeoutError()
                return []
        with self.assertLogs("app.research"):
            days = await market_days(Source(), SimpleNamespace(name="당근"), date(2026, 1, 1), 2)
        self.assertEqual([d["failed"] for d in days], [True, False, True, False])
        self.assertEqual(days[-1]["date"], "20251231")
