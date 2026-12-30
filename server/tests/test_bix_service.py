"""법인별·등급별·단위별 가격 집계, 전일 대비, 추이, BixService 날짜 폴백 단위 테스트."""

import tempfile
import unittest

from app.bix_service import BixService
from app.cache import SqliteCache
from app.common import (
    aggregate_auction_grades,
    auction_breakdown,
    auction_grade,
    normalize_corp_name,
    trend_point,
    with_unit_changes,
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
            # 다른 단위(전체 수량의 2% 이상이면 단위 선택지에 포함)
            _row("한국청과(주)", "10kg", "특(1등)", 100, 6000),
            # 다른 품목(빨간양배추) — 품목명 정확 일치만 사용
            _row("한국청과(주)", "20kg", "특(1등)", 999, 1, item="빨간양배추"),
        ]
        result = aggregate_auction_grades(rows, "당근", GARAK_ORDER)
        self.assertEqual(result["unitName"], "20kg")
        self.assertEqual([u["unitName"] for u in result["units"]], ["20kg", "10kg"])
        self.assertEqual(result["grades"], result["units"][0]["grades"])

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
        # 전일 대비 기본값은 0
        self.assertEqual(teuk["dayRate"], 0.0)
        self.assertEqual(teuk["dayGap"], 0.0)
        corps = {c["corpName"]: c for c in teuk["corporations"]}
        self.assertEqual([c["corpName"] for c in teuk["corporations"]], ["동화", "한국청과"])
        self.assertEqual(
            corps["한국청과"]["avgPrice"], round((150 * 47000 + 108 * 63000) / 258.0, 1)
        )
        self.assertEqual(corps["한국청과"]["quantity"], 258.0)
        self.assertEqual(corps["한국청과"]["dayRate"], 0.0)

        self.assertEqual(grades["1"]["quantity"], 54.0)
        self.assertEqual(grades["1"]["avgPrice"], 56000.0)
        # 거래가 없는 등급은 avgPrice=0, corporations=[]
        self.assertEqual(grades["2"]["avgPrice"], 0.0)
        self.assertEqual(grades["2"]["corporations"], [])
        # 하 등급은 4등만 포함하고 9등(등외)은 제외
        self.assertEqual(grades["3"]["quantity"], 10.0)
        self.assertEqual(grades["3"]["avgPrice"], 30000.0)
        self.assertEqual(grades["3"]["gradeLabel"], "4등 이하")

        # 두 번째 단위(10kg)는 그 단위 거래만 집계
        ten_kg = result["units"][1]["grades"]
        self.assertEqual(ten_kg[0]["avgPrice"], 6000.0)
        self.assertEqual(ten_kg[0]["quantity"], 100.0)
        self.assertEqual([c["corpName"] for c in ten_kg[0]["corporations"]], ["한국청과"])
        self.assertEqual(ten_kg[1]["avgPrice"], 0.0)

    def test_returns_empty_when_no_comparable_rows(self):
        rows = [_row("한국청과(주)", "20kg", "9등(등외)", 10, 1000)]
        result = aggregate_auction_grades(rows, "당근", GARAK_ORDER)
        self.assertEqual(result, {"unitName": "", "grades": [], "units": []})

    def test_small_units_are_excluded_except_main_unit(self):
        rows = [
            _row("한국청과(주)", "20kg", "특(1등)", 10000, 1000),
            _row("한국청과(주)", "10kg", "특(1등)", 100, 600),  # 0.98% < 2%
            _row("한국청과(주)", "5kg", "특(1등)", 50, 300),
        ]
        result = aggregate_auction_grades(rows, "당근", GARAK_ORDER)
        self.assertEqual([u["unitName"] for u in result["units"]], ["20kg"])
        self.assertEqual(result["unitName"], "20kg")

    def test_units_are_limited_to_top_four_by_quantity(self):
        rows = [
            _row("한국청과(주)", "20kg", "특(1등)", 5000, 1000),
            _row("한국청과(주)", "15kg", "특(1등)", 4000, 1000),
            _row("한국청과(주)", "12kg", "특(1등)", 3000, 1000),
            _row("한국청과(주)", "10kg", "특(1등)", 2000, 1000),
            _row("한국청과(주)", "8kg", "특(1등)", 1000, 1000),
        ]
        result = aggregate_auction_grades(rows, "당근", GARAK_ORDER)
        self.assertEqual(
            [u["unitName"] for u in result["units"]],
            ["20kg", "15kg", "12kg", "10kg"],
        )

    def test_gangseo_corps_order(self):
        rows = [
            _row("강서청과", "10kg", "특(1등)", 10, 13000, item="고구마"),
            _row("서부청과", "10kg", "특(1등)", 20, 24000, item="고구마"),
        ]
        result = aggregate_auction_grades(rows, "고구마", ["서부청과", "농협강서공판장", "강서청과"])
        corps = result["grades"][0]["corporations"]
        self.assertEqual([c["corpName"] for c in corps], ["서부청과", "강서청과"])


class PrevDayChangeTest(unittest.TestCase):
    def test_changes_are_applied_per_unit_grade_and_corp(self):
        today = aggregate_auction_grades(
            [
                _row("한국청과(주)", "20kg", "특(1등)", 100, 5000),
                _row("한국청과(주)", "20kg", "특(1등)", 100, 5200),
                _row("한국청과(주)", "20kg", "상(2등)", 50, 4000),
                _row("한국청과(주)", "10kg", "특(1등)", 10, 2500),
            ],
            "당근",
            GARAK_ORDER,
        )
        previous = aggregate_auction_grades(
            [
                _row("한국청과(주)", "20kg", "특(1등)", 100, 4600),
                _row("한국청과(주)", "20kg", "상(2등)", 50, 3800),
                _row("한국청과(주)", "10kg", "특(1등)", 10, 2300),
            ],
            "당근",
            GARAK_ORDER,
        )
        merged = with_unit_changes(today["units"], previous["units"])
        by_unit = {u["unitName"]: {g["gradeCode"]: g for g in u["grades"]} for u in merged}

        teuk20 = by_unit["20kg"]["0"]
        self.assertEqual(teuk20["avgPrice"], 5100.0)
        self.assertEqual(teuk20["prevAvgPrice"], 4600.0)
        self.assertEqual(teuk20["dayGap"], 500.0)
        self.assertEqual(teuk20["dayRate"], 110.87)
        corp = teuk20["corporations"][0]
        self.assertEqual(corp["prevAvgPrice"], 4600.0)
        self.assertEqual(corp["dayGap"], 500.0)
        self.assertEqual(corp["dayRate"], 110.87)

        sang20 = by_unit["20kg"]["1"]
        self.assertEqual(sang20["dayGap"], 200.0)
        self.assertEqual(sang20["dayRate"], 105.26)
        # 보통: 당일 거래 없음
        self.assertEqual(by_unit["20kg"]["2"]["dayRate"], 0.0)
        # 10kg 단위는 같은 단위 전일 값과 비교
        teuk10 = by_unit["10kg"]["0"]
        self.assertEqual(teuk10["dayGap"], 200.0)
        self.assertEqual(teuk10["dayRate"], 108.7)

        # 원본 집계(캐시 저장본)는 변경되지 않는다
        self.assertEqual(today["units"][0]["grades"][0]["dayRate"], 0.0)
        self.assertEqual(today["units"][0]["grades"][0]["corporations"][0]["dayGap"], 0.0)

    def test_missing_previous_leaves_changes_zero(self):
        today = aggregate_auction_grades(
            [_row("한국청과(주)", "20kg", "특(1등)", 10, 5100)], "당근", GARAK_ORDER
        )
        merged = with_unit_changes(today["units"], None)
        grade = merged[0]["grades"][0]
        self.assertEqual(grade["prevAvgPrice"], 0.0)
        self.assertEqual(grade["dayGap"], 0.0)
        self.assertEqual(grade["dayRate"], 0.0)
        self.assertEqual(grade["corporations"][0]["dayRate"], 0.0)

    def test_previous_unit_mismatch_is_not_compared(self):
        today = aggregate_auction_grades(
            [_row("한국청과(주)", "10kg", "특(1등)", 10, 5100)], "당근", GARAK_ORDER
        )
        previous = aggregate_auction_grades(
            [_row("한국청과(주)", "20kg", "특(1등)", 10, 4000)], "당근", GARAK_ORDER
        )
        merged = with_unit_changes(today["units"], previous["units"])
        self.assertEqual(merged[0]["grades"][0]["dayRate"], 0.0)


class TrendPointTest(unittest.TestCase):
    def setUp(self):
        self.data = aggregate_auction_grades(
            [
                _row("한국청과(주)", "20kg", "특(1등)", 10, 4000),
                _row("동화청과(주)", "20kg", "특(1등)", 30, 4200),
                _row("한국청과(주)", "20kg", "상(2등)", 10, 3000),
            ],
            "당근",
            GARAK_ORDER,
        )

    def test_corp_point(self):
        point = trend_point(self.data, "20kg", "0", "한국청과")
        self.assertEqual(point, {"avgPrice": 4000.0, "maxPrice": 4000.0, "lowPrice": 4000.0, "quantity": 10.0})

    def test_all_corp_returns_grade_average(self):
        point = trend_point(self.data, "20kg", "0", "ALL")
        self.assertEqual(point["avgPrice"], 4150.0)  # (10*4000 + 30*4200) / 40
        self.assertEqual(point["quantity"], 40.0)

    def test_missing_grade_corp_or_unit_returns_none(self):
        self.assertIsNone(trend_point(self.data, "20kg", "0", "대아청과"))
        self.assertIsNone(trend_point(self.data, "20kg", "3", "ALL"))
        self.assertIsNone(trend_point(self.data, "10kg", "0", "ALL"))
        self.assertIsNone(trend_point(None, "20kg", "0", "ALL"))
        self.assertIsNone(trend_point({"units": []}, "20kg", "0", "ALL"))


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
    def __init__(
        self,
        corp_rows=None,
        auction_rows=None,
        fail_auction=False,
        fail_auction_dates=None,
    ):
        self.corp_rows = corp_rows or {}
        self.auction_rows = auction_rows or {}
        self.fail_auction = fail_auction
        self.fail_auction_dates = set(fail_auction_dates or ())
        self.corp_dates: list[str] = []
        self.auction_dates: list[str] = []

    async def query(self, bix_id, params):
        self.corp_dates.append(params["stdDate"])
        return self.corp_rows.get(params["stdDate"], [])

    async def query_datasource(self, bix_id, datasource_id, params):
        date = params["selectedDate"]
        if self.fail_auction or date in self.fail_auction_dates:
            raise RuntimeError("auction upstream error")
        self.auction_dates.append(date)
        return self.auction_rows.get(date, [])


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
        self.assertEqual(client.auction_dates[0], "20261218")
        self.assertEqual(result["todayAvg"], 45000.0)
        self.assertEqual(result["dayRate"], 101.5)
        self.assertEqual(result["corporations"][0]["corpName"], "서울청과")
        self.assertEqual(result["corporations"][0]["avgPrice"], 44000.0)
        self.assertEqual(result["gradeUnit"], "20kg")
        self.assertEqual(result["gradeUnits"][0]["unitName"], "20kg")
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
        self.assertEqual(result["gradeUnits"], [])
        self.assertEqual(result["gradeUnit"], "")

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
        dates_before = list(client.corp_dates)
        auction_before = list(client.auction_dates)
        await svc.corporations("GARAK", ITEM_MAP["carrot"], "20261219", allow_fallback=True)
        await svc.corporations("GARAK", ITEM_MAP["carrot"], "20261219", allow_fallback=False)
        self.assertEqual(client.corp_dates, dates_before)
        self.assertEqual(client.auction_dates, auction_before)

    async def test_grade_units_and_previous_day_changes(self):
        client = FakeBixClient(
            corp_rows={"20261218": _corp_board("20261218")},
            auction_rows={
                "20261218": [
                    _row("한국청과(주)", "20kg", "특(1등)", 100, 5000),
                    _row("한국청과(주)", "20kg", "특(1등)", 100, 5200),
                    _row("한국청과(주)", "20kg", "상(2등)", 50, 4000),
                    _row("한국청과(주)", "10kg", "특(1등)", 10, 2500),
                ],
                "20261217": [
                    _row("한국청과(주)", "20kg", "특(1등)", 100, 4600),
                    _row("한국청과(주)", "20kg", "상(2등)", 50, 3800),
                    _row("한국청과(주)", "10kg", "특(1등)", 10, 2300),
                ],
            },
        )
        svc = BixService(client, self._cache, None)
        result = await svc.corporations("GARAK", ITEM_MAP["carrot"], "20261218")
        self.assertEqual(result["date"], "20261218")
        self.assertEqual(client.auction_dates, ["20261218", "20261217"])
        self.assertEqual(
            [u["unitName"] for u in result["gradeUnits"]],
            ["20kg", "10kg"],
        )
        self.assertEqual(result["gradeUnit"], "20kg")
        by_unit = {
            u["unitName"]: {g["gradeCode"]: g for g in u["grades"]}
            for u in result["gradeUnits"]
        }
        teuk = by_unit["20kg"]["0"]
        self.assertEqual(teuk["avgPrice"], 5100.0)
        self.assertEqual(teuk["dayGap"], 500.0)
        self.assertEqual(teuk["dayRate"], 110.87)
        self.assertEqual(teuk["corporations"][0]["dayGap"], 500.0)
        self.assertEqual(teuk["corporations"][0]["dayRate"], 110.87)
        self.assertEqual(by_unit["20kg"]["1"]["dayRate"], 105.26)
        self.assertEqual(by_unit["10kg"]["0"]["dayGap"], 200.0)
        self.assertEqual(by_unit["10kg"]["0"]["dayRate"], 108.7)
        # result["grades"]는 대표 단위(20kg) 등급 목록과 동일
        self.assertEqual(result["grades"], result["gradeUnits"][0]["grades"])

    async def test_grade_unit_cache_avoids_repeat_upstream(self):
        client = FakeBixClient(
            auction_rows={"20261218": [_row("한국청과(주)", "20kg", "특(1등)", 10, 47000)]},
        )
        svc = BixService(client, self._cache, None)
        first = await svc._auction_grades_on("GARAK", ITEM_MAP["carrot"], "20261218")
        second = await svc._auction_grades_on("GARAK", ITEM_MAP["carrot"], "20261218")
        self.assertEqual(client.auction_dates, ["20261218"])
        self.assertEqual(first, second)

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
        self.assertEqual(result["gradeUnits"], [])
        self.assertEqual(result["gradeUnit"], "")
        self.assertEqual(result["corporations"][0]["avgPrice"], 44000.0)


class CorpTrendServiceTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self._cache = SqliteCache(self._tmp.name + "/cache.db")
        self.auction_rows = {
            "20261212": [
                _row("한국청과(주)", "20kg", "특(1등)", 10, 4000),
                _row("동화청과(주)", "20kg", "특(1등)", 10, 4200),
            ],
            "20261215": [
                _row("한국청과(주)", "20kg", "특(1등)", 10, 4400),
                _row("동화청과(주)", "20kg", "특(1등)", 10, 4300),
            ],
            "20261217": [_row("한국청과(주)", "20kg", "특(1등)", 10, 4800)],
        }

    def tearDown(self):
        self._tmp.cleanup()

    async def test_points_for_corp_and_all_sorted_by_date(self):
        client = FakeBixClient(auction_rows=self.auction_rows)
        svc = BixService(client, self._cache, None)
        result = await svc.corp_trend(
            "GARAK", ITEM_MAP["carrot"], "한국청과", "0", "20kg", 7, "20261218"
        )
        self.assertEqual(
            [(p["date"], p["avgPrice"]) for p in result["points"]],
            [("20261212", 4000.0), ("20261215", 4400.0), ("20261217", 4800.0)],
        )
        self.assertEqual(result["gradeName"], "특")
        self.assertEqual(result["unitName"], "20kg")
        self.assertEqual(result["days"], 7)
        self.assertEqual(result["endDate"], "20261218")

        all_result = await svc.corp_trend(
            "GARAK", ITEM_MAP["carrot"], "ALL", "0", "20kg", 7, "20261218"
        )
        self.assertEqual(
            [(p["date"], p["avgPrice"]) for p in all_result["points"]],
            [("20261212", 4100.0), ("20261215", 4350.0), ("20261217", 4800.0)],
        )

        donghwa = await svc.corp_trend(
            "GARAK", ITEM_MAP["carrot"], "동화", "0", "20kg", 7, "20261218"
        )
        self.assertEqual(
            [(p["date"], p["avgPrice"]) for p in donghwa["points"]],
            [("20261212", 4200.0), ("20261215", 4300.0)],
        )

    async def test_empty_unit_resolves_latest_main_unit(self):
        client = FakeBixClient(auction_rows=self.auction_rows)
        svc = BixService(client, self._cache, None)
        result = await svc.corp_trend(
            "GARAK", ITEM_MAP["carrot"], "ALL", "0", "", 7, "20261218"
        )
        self.assertEqual(result["unitName"], "20kg")
        self.assertEqual(len(result["points"]), 3)

    async def test_unknown_unit_or_grade_returns_empty_points(self):
        client = FakeBixClient(auction_rows=self.auction_rows)
        svc = BixService(client, self._cache, None)
        no_unit = await svc.corp_trend(
            "GARAK", ITEM_MAP["carrot"], "ALL", "0", "10kg", 7, "20261218"
        )
        self.assertEqual(no_unit["points"], [])
        no_grade = await svc.corp_trend(
            "GARAK", ITEM_MAP["carrot"], "ALL", "3", "20kg", 7, "20261218"
        )
        self.assertEqual(no_grade["points"], [])

    async def test_failed_date_is_skipped(self):
        client = FakeBixClient(auction_rows=self.auction_rows, fail_auction_dates={"20261215"})
        svc = BixService(client, self._cache, None)
        result = await svc.corp_trend(
            "GARAK", ITEM_MAP["carrot"], "한국청과", "0", "20kg", 7, "20261218"
        )
        self.assertEqual([p["date"] for p in result["points"]], ["20261212", "20261217"])

    async def test_all_dates_failing_returns_empty_points(self):
        client = FakeBixClient(auction_rows=self.auction_rows, fail_auction=True)
        svc = BixService(client, self._cache, None)
        result = await svc.corp_trend(
            "GARAK", ITEM_MAP["carrot"], "한국청과", "0", "20kg", 7, "20261218"
        )
        self.assertEqual(result["points"], [])
        self.assertEqual(result["unitName"], "20kg")


class BreakdownTest(unittest.TestCase):
    def _rows(self):
        def row(corp, unit, grade, qty, price, origin, breed, eco, item="당근"):
            r = _row(corp, unit, grade, qty, price, item=item)
            r.update({"CORP_ORGN_NM": origin, "CORP_VRTS_NM": breed, "INJUNG_GUBUN": eco})
            return r

        return [
            row("한국청과(주)", "10kg", "특(1등)", 100, 5000, "제주시", "당근(수입)", "일반"),
            row("한국청과(주)", "10kg", "특(1등)", 50, 5600, "제주시", "당근(수입)", "일반"),
            row("한국청과(주)", "10kg", "특(1등)", 50, 6200, "제주시", "당근(수입)", "GAP인증"),
            row("서울청과(주)", "10kg", "특(1등)", 100, 4400, "평창군", "당근", "일반"),
            row("한국청과(주)", "10kg", "상(2등)", 40, 4000, "평창군", "당근", "일반"),
            row("한국청과(주)", "20kg", "특(1등)", 999, 47000, "평창군", "당근", "일반"),
            row("한국청과(주)", "10kg", "9등(등외)", 100, 1000, "평창군", "당근", "일반"),
            row("강동수산(주)", "10kg", "특(1등)", 100, 9999, "부산", "어류", "일반"),
            row("한국청과(주)", "10kg", "특(1등)", 100, 5000, "제주시", "당근", "일반", item="빨간양배추"),
        ]

    def test_groups_origins_breeds_eco_by_quantity(self):
        data = auction_breakdown(self._rows(), "당근", "0", "ALL", "10kg")
        self.assertEqual(data["totalQuantity"], 300.0)
        origins = {o["name"]: o for o in data["origins"]}
        self.assertEqual({g["name"]: g["quantity"] for g in data["originGroups"]},
                         {"수입산": 200.0, "국내산": 100.0})
        self.assertEqual(list(origins), ["제주시", "평창군"])
        jeju = origins["제주시"]
        self.assertEqual(jeju["quantity"], 200.0)
        self.assertEqual(jeju["avgPrice"], round((100 * 5000 + 50 * 5600 + 50 * 6200) / 200, 1))
        self.assertEqual(jeju["maxPrice"], 6200.0)
        self.assertEqual(jeju["lowPrice"], 5000.0)
        self.assertEqual(jeju["share"], 66.7)
        breeds = {b["name"]: b for b in data["breeds"]}
        self.assertEqual(list(breeds), ["당근(수입)", "당근"])
        self.assertEqual(breeds["당근(수입)"]["share"], 66.7)
        eco = {e["name"]: e for e in data["eco"]}
        self.assertEqual(eco["일반"]["quantity"], 250.0)
        self.assertEqual(eco["GAP인증"]["avgPrice"], 6200.0)
        self.assertEqual(eco["GAP인증"]["share"], 16.7)

    def test_filters_grade_corp_unit(self):
        by_corp = auction_breakdown(self._rows(), "당근", "0", "서울청과", "10kg")
        self.assertEqual(by_corp["totalQuantity"], 100.0)
        self.assertEqual([o["name"] for o in by_corp["origins"]], ["평창군"])
        sang = auction_breakdown(self._rows(), "당근", "1", "ALL", "10kg")
        self.assertEqual(sang["totalQuantity"], 40.0)
        self.assertEqual(sang["origins"][0]["avgPrice"], 4000.0)
        none = auction_breakdown(self._rows(), "당근", "3", "ALL", "10kg")
        self.assertEqual(none, {"totalQuantity": 0.0, "originGroups": [], "origins": [], "breeds": [], "eco": []})
        big = auction_breakdown(self._rows(), "당근", "0", "ALL", "20kg")
        self.assertEqual(big["totalQuantity"], 999.0)


class CorpBreakdownServiceTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self._cache = SqliteCache(self._tmp.name + "/cache.db")

    def tearDown(self):
        self._tmp.cleanup()

    async def test_breakdown_resolves_default_unit_and_caches_raw_rows(self):
        rows = BreakdownTest()._rows()
        client = FakeBixClient(auction_rows={"20261219": rows})
        svc = BixService(client, self._cache, None)
        result = await svc.corp_breakdown(
            "GARAK", ITEM_MAP["carrot"], "ALL", "0", "", "20261219"
        )
        # 10kg(300) vs 20kg(999) → 대표 단위는 20kg
        self.assertEqual(result["unitName"], "20kg")
        self.assertEqual(result["totalQuantity"], 999.0)
        self.assertEqual(result["gradeName"], "특")
        self.assertEqual(result["corpName"], "ALL")

        ten = await svc.corp_breakdown(
            "GARAK", ITEM_MAP["carrot"], "한국청과", "0", "10kg", "20261219"
        )
        self.assertEqual(ten["unitName"], "10kg")
        self.assertEqual(ten["totalQuantity"], 200.0)
        self.assertEqual([o["name"] for o in ten["origins"]], ["제주시"])

        all_grade = await svc.corp_breakdown(
            "GARAK", ITEM_MAP["carrot"], "ALL", "ALL", "10kg", "20261219"
        )
        self.assertEqual(all_grade["gradeName"], "전체")
        self.assertEqual(all_grade["totalQuantity"], 340.0)
        self.assertEqual(client.auction_dates, ["20261219"])


if __name__ == "__main__":
    unittest.main()
