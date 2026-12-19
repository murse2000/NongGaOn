"""법인별·등급별 가격 집계와 BixService.corporations 날짜 폴백 단위 테스트."""

import tempfile
import unittest

from app.bix_service import BixService
from app.cache import SqliteCache
from app.common import (
    aggregate_auction_grades,
    auction_grade,
    normalize_corp_name,
)
from app.items import ITEM_MAP


class GradeMappingTest(unittest.TestCase):
    def test_normalize_corp_name(self):
        self.assertEqual(normalize_corp_name("한국청과(주)"), "한국청과")
        self.assertEqual(normalize_corp_name("(주)중앙청과"), "중앙청과")
        self.assertEqual(normalize_corp_name("농협공판장(가락)"), "농협")
        self.assertEqual(normalize_corp_name("동화청과(주)"), "동화")
        self.assertEqual(normalize_corp_name("서부청과"), "서부청과")
        self.assertEqual(normalize_corp_name("농협강서공판장"), "농협강서공판장")
        self.assertEqual(normalize_corp_name("강서청과"), "강서청과")
        self.assertIsNone(normalize_corp_name("강동수산(주)"))
        self.assertIsNone(normalize_corp_name(""))

    def test_auction_grade(self):
        self.assertEqual(auction_grade("특(1등)"), ("0", "특"))
        self.assertEqual(auction_grade("상(2등)"), ("1", "상"))
        self.assertEqual(auction_grade("보통(3등)"), ("2", "보통"))
        for raw in ["4등", "5등", "6등", "7등", "8등"]:
            self.assertEqual(auction_grade(raw), ("3", "하"))
        for raw in ["9등(등외)", "없음", "무등급", ""]:
            self.assertIsNone(auction_grade(raw))


def _row(corp, unit, grade, qty, price, item="당근"):
    return {
        "CORP_NM": corp,
        "RPTV_ITM_NM": item,
        "CORP_VRTS_NM": item,
        "UNIT_NM": unit,
        "GRD_NM": grade,
        "DEAL_QTY": qty,
        "GARK_PRCE": price,
    }


GARAK_ORDER = ["서울청과", "농협", "중앙청과", "동화", "한국청과", "대아청과"]


class AggregateAuctionGradesTest(unittest.TestCase):
    def test_weighted_average_by_grade_and_corp(self):
        rows = [
            _row("한국청과(주)", "20kg", "특(1등)", 150, 47000),
            _row("한국청과(주)", "20kg", "특(1등)", 108, "63,000"),
            _row("동화청과(주)", "20kg", "특(1등)", 92, 50000),
            _row("한국청과(주)", "20kg", "상(2등)", 54, 56000),
            _row("동화청과(주)", "20kg", "4등", 10, 30000),
            _row("(주)중앙청과", "20kg", "9등(등외)", 500, 1000),
            _row("(주)중앙청과", "20kg", "없음", 50, 9000),
            _row("강동수산(주)", "20kg", "특(1등)", 100, 99999),
            # 다른 단위(대표 단위 20kg에서 제외)
            _row("한국청과(주)", "10kg", "특(1등)", 100, 6000),
            # 다른 품목(빨간양배추) — 품목명 정확 일치만 사용
            _row("한국청과(주)", "20kg", "특(1등)", 999, 1, item="빨간양배추"),
        ]
        result = aggregate_auction_grades(rows, "당근", GARAK_ORDER)
        self.assertEqual(result["unitName"], "20kg")
        grades = {g["gradeCode"]: g for g in result["grades"]}
        self.assertEqual([g["gradeCode"] for g in result["grades"]], ["0", "1", "2", "3"])

        teuk = grades["0"]
        self.assertEqual(teuk["gradeName"], "특")
        self.assertEqual(teuk["gradeLabel"], "특(1등)")
        self.assertEqual(teuk["quantity"], 350.0)
        expected_avg = round((150 * 47000 + 108 * 63000 + 92 * 50000) / 350.0, 1)
        self.assertEqual(teuk["avgPrice"], expected_avg)
        self.assertEqual(teuk["maxPrice"], 63000.0)
        self.assertEqual(teuk["lowPrice"], 47000.0)
        corps = {c["corpName"]: c for c in teuk["corporations"]}
        self.assertEqual([c["corpName"] for c in teuk["corporations"]], ["동화", "한국청과"])
        self.assertEqual(
            corps["한국청과"]["avgPrice"], round((150 * 47000 + 108 * 63000) / 258.0, 1)
        )
        self.assertEqual(corps["한국청과"]["quantity"], 258.0)

        self.assertEqual(grades["1"]["quantity"], 54.0)
        self.assertEqual(grades["1"]["avgPrice"], 56000.0)
        # 거래가 없는 등급은 avgPrice=0, corporations=[]
        self.assertEqual(grades["2"]["avgPrice"], 0.0)
        self.assertEqual(grades["2"]["corporations"], [])
        # 하 등급은 4등만 포함하고 9등(등외)은 제외
        self.assertEqual(grades["3"]["quantity"], 10.0)
        self.assertEqual(grades["3"]["avgPrice"], 30000.0)
        self.assertEqual(grades["3"]["gradeLabel"], "4등 이하")

    def test_returns_empty_when_no_comparable_rows(self):
        rows = [_row("한국청과(주)", "20kg", "9등(등외)", 10, 1000)]
        result = aggregate_auction_grades(rows, "당근", GARAK_ORDER)
        self.assertEqual(result, {"unitName": "", "grades": []})

    def test_gangseo_corps_order(self):
        rows = [
            _row("강서청과", "10kg", "특(1등)", 10, 13000, item="고구마"),
            _row("서부청과", "10kg", "특(1등)", 20, 24000, item="고구마"),
        ]
        result = aggregate_auction_grades(rows, "고구마", ["서부청과", "농협강서공판장", "강서청과"])
        corps = result["grades"][0]["corporations"]
        self.assertEqual([c["corpName"] for c in corps], ["서부청과", "강서청과"])


def _corp_board(date, item_code="23200", item_name="당근  20키로상자"):
    return [
        {
            "날짜": date,
            "품목코드": item_code,
            "품목": item_name,
            "분류": "평균",
            "금일가격": "45,000",
            "평균": "101.5",
            "서울청과": "44,000",
            "농협": "46,000",
            "중앙청과": "47,000",
            "동화": "43,000",
            "한국청과": "45,000",
            "대아청과": None,
        },
        {
            "날짜": date,
            "품목코드": item_code,
            "품목": item_name,
            "분류": "최고",
            "금일가격": "50,000",
            "서울청과": "50,000",
            "농협": "52,000",
            "중앙청과": "53,000",
            "동화": "49,000",
            "한국청과": "51,000",
            "대아청과": None,
        },
        {
            "날짜": date,
            "품목코드": item_code,
            "품목": item_name,
            "분류": "최저",
            "금일가격": "20,000",
            "서울청과": "22,000",
            "농협": "23,000",
            "중앙청과": "24,000",
            "동화": "21,000",
            "한국청과": "20,000",
            "대아청과": None,
        },
    ]


class FakeBixClient:
    def __init__(self, corp_rows=None, auction_rows=None, fail_auction=False):
        self.corp_rows = corp_rows or {}
        self.auction_rows = auction_rows or {}
        self.fail_auction = fail_auction
        self.corp_dates: list[str] = []
        self.auction_dates: list[str] = []

    async def query(self, bix_id, params):
        self.corp_dates.append(params["stdDate"])
        return self.corp_rows.get(params["stdDate"], [])

    async def query_datasource(self, bix_id, datasource_id, params):
        if self.fail_auction:
            raise RuntimeError("auction upstream error")
        self.auction_dates.append(params["selectedDate"])
        return self.auction_rows.get(params["selectedDate"], [])


class CorporationsServiceTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self._cache = SqliteCache(self._tmp.name + "/cache.db")

    def tearDown(self):
        self._tmp.cleanup()

    async def test_falls_back_to_previous_trade_date_when_latest_has_no_data(self):
        client = FakeBixClient(
            corp_rows={"20261218": _corp_board("20261218")},
            auction_rows={
                "20261218": [
                    _row("한국청과(주)", "20kg", "특(1등)", 150, 47000),
                    _row("한국청과(주)", "20kg", "상(2등)", 54, 56000),
                ]
            },
        )
        svc = BixService(client, self._cache, None)
        result = await svc.corporations("GARAK", ITEM_MAP["carrot"], "20261219", allow_fallback=True)
        self.assertEqual(result["date"], "20261218")
        self.assertEqual(client.corp_dates, ["20261219", "20261218"])
        self.assertEqual(client.auction_dates, ["20261218"])
        self.assertEqual(result["todayAvg"], 45000.0)
        self.assertEqual(result["dayRate"], 101.5)
        self.assertEqual(result["corporations"][0]["corpName"], "서울청과")
        self.assertEqual(result["corporations"][0]["avgPrice"], 44000.0)
        self.assertEqual(result["gradeUnit"], "20kg")
        self.assertEqual(result["grades"][0]["gradeName"], "특")
        self.assertEqual(result["grades"][0]["avgPrice"], 47000.0)
        self.assertEqual(result["grades"][1]["avgPrice"], 56000.0)

    async def test_explicit_date_does_not_fall_back(self):
        client = FakeBixClient(
            corp_rows={"20261218": _corp_board("20261218")},
            auction_rows={"20261218": [_row("한국청과(주)", "20kg", "특(1등)", 10, 47000)]},
        )
        svc = BixService(client, self._cache, None)
        result = await svc.corporations("GARAK", ITEM_MAP["carrot"], "20261219", allow_fallback=False)
        self.assertEqual(result["date"], "20261219")
        self.assertEqual(client.corp_dates, ["20261219"])
        self.assertEqual(result["todayAvg"], 0.0)
        self.assertEqual(result["grades"], [])

    async def test_fallback_and_explicit_results_are_cached_separately(self):
        client = FakeBixClient(
            corp_rows={"20261218": _corp_board("20261218")},
            auction_rows={"20261218": [_row("한국청과(주)", "20kg", "특(1등)", 10, 47000)]},
        )
        svc = BixService(client, self._cache, None)
        fallback = await svc.corporations("GARAK", ITEM_MAP["carrot"], "20261219", allow_fallback=True)
        explicit = await svc.corporations("GARAK", ITEM_MAP["carrot"], "20261219", allow_fallback=False)
        self.assertEqual(fallback["date"], "20261218")
        self.assertEqual(explicit["date"], "20261219")
        # 두 번째 호출은 캐시에서 반환되어야 한다 (상류 재호출 없음)
        dates_before = list(client.corp_dates)
        await svc.corporations("GARAK", ITEM_MAP["carrot"], "20261219", allow_fallback=True)
        await svc.corporations("GARAK", ITEM_MAP["carrot"], "20261219", allow_fallback=False)
        self.assertEqual(client.corp_dates, dates_before)

    async def test_gangseo_uses_real_corporation_names(self):
        board = [
            {
                "날짜": "20261218",
                "품목코드": "15100",
                "품목": "고구마  10키로상자",
                "분류": "평균",
                "금일가격": "18,231",
                "평균": "117.42",
                "서울청과": "24,099",
                "농협": "20,049",
                "중앙청과": "12,937",
                "동화": None,
                "한국청과": None,
                "대아청과": None,
            }
        ]
        auction = [
            _row("서부청과", "10kg", "특(1등)", 100, 24000, item="고구마"),
            _row("농협강서공판장", "10kg", "특(1등)", 80, 20000, item="고구마"),
            _row("강서청과", "10kg", "특(1등)", 60, 13000, item="고구마"),
        ]
        client = FakeBixClient(
            corp_rows={"20261218": board},
            auction_rows={"20261218": auction},
        )
        svc = BixService(client, self._cache, None)
        result = await svc.corporations("GANGSEO", ITEM_MAP["sweet_potato"], "20261218")
        self.assertEqual(
            [c["corpName"] for c in result["corporations"]],
            ["서부청과", "농협강서공판장", "강서청과"],
        )
        self.assertEqual(result["corporations"][0]["avgPrice"], 24099.0)
        self.assertEqual(
            [c["corpName"] for c in result["grades"][0]["corporations"]],
            ["서부청과", "농협강서공판장", "강서청과"],
        )

    async def test_auction_failure_keeps_corporation_prices(self):
        client = FakeBixClient(
            corp_rows={"20261218": _corp_board("20261218")},
            fail_auction=True,
        )
        svc = BixService(client, self._cache, None)
        result = await svc.corporations("GARAK", ITEM_MAP["carrot"], "20261218")
        self.assertEqual(result["todayAvg"], 45000.0)
        self.assertEqual(result["grades"], [])
        self.assertEqual(result["gradeUnit"], "")
        self.assertEqual(result["corporations"][0]["avgPrice"], 44000.0)


if __name__ == "__main__":
    unittest.main()
