"""시세 집계·품목 매칭·TTL 정책 단위 테스트."""

import unittest
from datetime import timedelta

from app.agromarket_client import parse_realtime_table
from app.items import ITEM_MAP
from app.pricing import (
    ALL_GRADE_CODE,
    FINAL_TTL_SECONDS,
    GRADE_WEIGHTS,
    PAST_TTL_SECONDS,
    PricingService,
    fmt,
    matches_item,
    today_kst,
    weighted_average_points,
)


def _point(date: str, unit: str, grade: str, avg: float, max_p: float, low_p: float) -> dict:
    return {
        "date": date,
        "market": "GARAK",
        "source": "test",
        "itemId": "onion",
        "itemName": "양파",
        "breedName": "양파",
        "unitName": unit,
        "unitQty": float("".join(ch for ch in unit if ch.isdigit()) or 0),
        "gradeCode": grade,
        "gradeName": grade,
        "avgPrice": avg,
        "maxPrice": max_p,
        "lowPrice": low_p,
        "dayGap": avg - 1000,
        "dayRate": 110.0,
        "weekGap": 0.0,
        "weekRate": 100.0,
        "yearGap": 0.0,
        "yearRate": 100.0,
        "lowDayRate": 100.0,
        "maxDayRate": 100.0,
    }


class MatchesItemTest(unittest.TestCase):
    def test_exact_item_name_matches(self):
        row = {"itemName": "당근", "breedName": "아무품종"}
        self.assertTrue(matches_item(row, ITEM_MAP["carrot"]))

    def test_breed_with_item_prefix_in_parens_matches(self):
        row = {"itemName": "수입", "breedName": "당근(일반)"}
        self.assertTrue(matches_item(row, ITEM_MAP["carrot"]))

    def test_other_item_sharing_prefix_does_not_match(self):
        # 고구마순은 고구마가 아니다
        row = {"itemName": "고구마순", "breedName": "고구마순"}
        self.assertFalse(matches_item(row, ITEM_MAP["sweet_potato"]))
        # 마늘쫑은 마늘이 아니다
        row = {"itemName": "마늘쫑", "breedName": "마늘쫑수입"}
        self.assertFalse(matches_item(row, ITEM_MAP["garlic"]))


class WeightedAverageTest(unittest.TestCase):
    def test_full_grades_weighted_by_notice_ratio(self):
        points = [
            _point("20261211", "20kg", "0", 40000.0, 42000.0, 39000.0),
            _point("20261211", "20kg", "1", 30000.0, 33000.0, 28000.0),
            _point("20261211", "20kg", "2", 20000.0, 22000.0, 18000.0),
            _point("20261211", "20kg", "3", 10000.0, 12000.0, 9000.0),
        ]
        merged = weighted_average_points(points)
        self.assertEqual(len(merged), 1)
        row = merged[0]
        self.assertEqual(row["gradeCode"], ALL_GRADE_CODE)
        expected = (
            GRADE_WEIGHTS["0"] * 40000
            + GRADE_WEIGHTS["1"] * 30000
            + GRADE_WEIGHTS["2"] * 20000
            + GRADE_WEIGHTS["3"] * 10000
        )
        self.assertAlmostEqual(row["avgPrice"], round(expected, 1))
        self.assertEqual(row["maxPrice"], 42000.0)
        self.assertEqual(row["lowPrice"], 9000.0)

    def test_missing_grade_is_renormalized(self):
        points = [
            _point("20261211", "10kg", "1", 30000.0, 30000.0, 30000.0),
            _point("20261211", "10kg", "2", 20000.0, 20000.0, 20000.0),
        ]
        merged = weighted_average_points(points)
        # 0.35 : 0.40 비율을 정규화 → (0.35*30000 + 0.4*20000) / 0.75
        expected = (0.35 * 30000 + 0.40 * 20000) / 0.75
        self.assertAlmostEqual(merged[0]["avgPrice"], round(expected, 1))

    def test_different_units_are_kept_separate_and_sorted(self):
        points = [
            _point("20261211", "10kg", "2", 10000.0, 11000.0, 9000.0),
            _point("20261211", "20kg", "2", 20000.0, 21000.0, 19000.0),
        ]
        merged = weighted_average_points(points)
        self.assertEqual([p["unitName"] for p in merged], ["20kg", "10kg"])


class AggregateItemTest(unittest.TestCase):
    def setUp(self):
        # 집계는 순수 계산이므로 클라이언트 없이 인스턴스 생성
        self.service = PricingService(None, None)

    def test_weighted_by_quantity_and_excludes_other_items(self):
        rows = [
            {"itemName": "고구마", "breedName": "고구마", "spec": "10kg 상자", "quantity": 10, "price": 30000},
            {"itemName": "고구마", "breedName": "고구마", "spec": "10kg 상자", "quantity": 30, "price": 10000},
            {"itemName": "고구마순", "breedName": "고구마순", "spec": "10kg 상자", "quantity": 99, "price": 5000},
        ]
        points = self.service._aggregate_item(rows, ITEM_MAP["sweet_potato"], "TEST", "20261211")
        self.assertEqual(len(points), 1)
        self.assertAlmostEqual(points[0]["avgPrice"], (10 * 30000 + 30 * 10000) / 40)
        self.assertEqual(points[0]["maxPrice"], 30000.0)
        self.assertEqual(points[0]["lowPrice"], 10000.0)

    def test_non_positive_quantity_is_excluded(self):
        rows = [
            {"itemName": "당근", "breedName": "당근", "spec": "20kg 상자", "quantity": -20, "price": 99999},
            {"itemName": "당근", "breedName": "당근", "spec": "20kg 상자", "quantity": 0, "price": 88888},
            {"itemName": "당근", "breedName": "당근", "spec": "20kg 상자", "quantity": 5, "price": 15000},
        ]
        points = self.service._aggregate_item(rows, ITEM_MAP["carrot"], "TEST", "20261211")
        self.assertEqual(points[0]["avgPrice"], 15000.0)


class TtlPolicyTest(unittest.TestCase):
    def setUp(self):
        self.service = PricingService(None, None)

    def test_past_date_is_cached_permanently(self):
        today = fmt(today_kst())
        yesterday = fmt(today_kst() - timedelta(days=1))
        self.assertEqual(self.service._ttl_for(yesterday, today), PAST_TTL_SECONDS)

    def test_latest_date_not_today_gets_final_ttl(self):
        today = fmt(today_kst())
        latest = fmt(today_kst() - timedelta(days=1))
        self.assertEqual(self.service._ttl_for(latest, latest), FINAL_TTL_SECONDS)


class ParseRealtimeTableTest(unittest.TestCase):
    def test_parses_data_rows_and_skips_header_and_bad_rows(self):
        html = """
        <table>
          <tr><th>거래일자</th><th>경락일시</th><th>도매시장</th><th>법인</th><th>매매구분</th>
              <th>부류</th><th>품목</th><th>품종</th><th>출하지</th><th>단량</th><th>수량</th><th>단량당경락가</th></tr>
          <tr><td>2026-12-11</td><td>2026-12-11 10:09:42</td><td>서울가락</td><td>서울청과</td><td>경매</td>
              <td>과실류</td><td>사과</td><td>사과(일반)</td><td>국내산</td><td>5.5kg 상자</td><td>22</td><td>45,000</td></tr>
          <tr><td>합계</td><td colspan="11"></td></tr>
        </table>
        """
        rows = parse_realtime_table(html)
        self.assertEqual(len(rows), 1)
        self.assertEqual(rows[0]["date"], "20261211")
        self.assertEqual(rows[0]["itemName"], "사과")
        self.assertEqual(rows[0]["spec"], "5.5kg 상자")
        self.assertEqual(rows[0]["quantity"], 22.0)
        self.assertEqual(rows[0]["price"], 45000.0)


if __name__ == "__main__":
    unittest.main()
