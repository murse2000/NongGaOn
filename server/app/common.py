"""공통 유틸: KST 시간/날짜, 캐시 TTL 정책, 등급 가중평균, 품목 매칭·집계.

시장군 서비스(bix/national/local)가 공유하는 순수 함수 모음.
"""

from __future__ import annotations

import re
from datetime import date, datetime, timedelta, timezone

from .items import ItemMaster

KST = timezone(timedelta(hours=9))

# 캐시 TTL 정책
FRESH_TTL_SECONDS = 30 * 60           # 장중 최신 거래일 캐시 TTL
AFTER_CLOSE_TTL_SECONDS = 6 * 3600    # 장 마감(15:30 KST)~다음날 아침: 재크롤 억제
FINAL_TTL_SECONDS = 12 * 3600         # 최신 거래일이 오늘이 아닌 경우(휴장일 등)
EMPTY_TTL_SECONDS = 120               # 빈 결과는 짧게만 캐시
PAST_TTL_SECONDS = -1                 # 과거 구간: 무기한 캐시

AFTER_CLOSE_MINUTE_OF_DAY = 15 * 60 + 30  # 15:30 KST
DAY_START_MINUTE = 7 * 60                  # 07:00 KST

# BIX5 등급 산출 비중 (웹 공지: 특 5% / 상 35% / 보통 40% / 하 20%)
GRADE_WEIGHTS = {"0": 0.05, "1": 0.35, "2": 0.40, "3": 0.20}
ALL_GRADE_CODE = "ALL"

# 경매결과(도매시장법인별 경매자료)의 출하자 부여 등급을 앱의 특/상/보통/하 4단계로 묶는다.
# 등외(9등)·없음·무등급은 가격 비교 대상에서 제외한다.
AUCTION_GRADE_MAP: dict[str, tuple[str, str]] = {
    "특(1등)": ("0", "특"),
    "상(2등)": ("1", "상"),
    "보통(3등)": ("2", "보통"),
    "4등": ("3", "하"),
    "5등": ("3", "하"),
    "6등": ("3", "하"),
    "7등": ("3", "하"),
    "8등": ("3", "하"),
}
AUCTION_GRADE_ORDER = ("0", "1", "2", "3")
AUCTION_GRADE_NAMES = {"0": "특", "1": "상", "2": "보통", "3": "하"}
# 응답에 표시할 원문 등급 라벨 (하 등급은 4~8등을 묶음)
AUCTION_GRADE_LABELS = {
    "0": "특(1등)",
    "1": "상(2등)",
    "2": "보통(3등)",
    "3": "4등 이하",
}

# 경매결과 법인명 → 화면 표시명. 비교 대상(가락·강서 청과법인)이 아니면 None.
_CORP_NAME_ALIASES = {
    "서울청과(주)": "서울청과",
    "농협공판장(가락)": "농협",
    "(주)중앙청과": "중앙청과",
    "동화청과(주)": "동화",
    "한국청과(주)": "한국청과",
    "대아청과(주)": "대아청과",
    "서부청과": "서부청과",
    "농협강서공판장": "농협강서공판장",
    "강서청과": "강서청과",
}
ALL_CORP_NAME = "ALL"            # 추이 조회 시 등급 전체 평균(법인 구분 없음)
MAX_AUCTION_UNITS = 4            # 단위 선택지 최대 개수(거래수량 상위)
MIN_AUCTION_UNIT_SHARE = 0.02    # 대표 단위 외 단위를 포함할 최소 거래수량 비중


def today_kst() -> date:
    return datetime.now(KST).date()


def fmt(d: date) -> str:
    return d.strftime("%Y%m%d")


def parse(yyyymmdd: str) -> date:
    return datetime.strptime(yyyymmdd, "%Y%m%d").date()


def ttl_for(end_date: str, latest: str | None) -> float:
    """캐시 TTL 정책.

    - 과거 거래일(end_date < latest): 확정 데이터이므로 영구 캐시
    - 최신 거래일이 오늘이 아닌 경우(주말·휴장일): 12시간
    - 장 마감(15:30~다음날 07시) 이후: 6시간 (배치 후 불필요한 재크롤 방지)
    - 장중: 30분
    """
    if latest is not None and end_date < latest:
        return PAST_TTL_SECONDS
    if latest is not None and latest < fmt(today_kst()):
        return FINAL_TTL_SECONDS
    now = datetime.now(KST)
    minute_of_day = now.hour * 60 + now.minute
    if minute_of_day >= AFTER_CLOSE_MINUTE_OF_DAY or minute_of_day < DAY_START_MINUTE:
        return AFTER_CLOSE_TTL_SECONDS
    return FRESH_TTL_SECONDS


def parse_price(text: object) -> float:
    if text is None:
        return 0.0
    cleaned = re.sub(r"[^0-9.\-]", "", str(text))
    try:
        return float(cleaned) if cleaned else 0.0
    except ValueError:
        return 0.0


def hint_kg(item: ItemMaster) -> float | None:
    match = re.search(r"(\d+(?:\.\d+)?)\s*kg", item.unit_hint, re.I)
    return float(match.group(1)) if match else None


def normalize_point(row: dict, item: ItemMaster, market_code: str) -> dict:
    """BIX5 품종별가격 원본 행을 앱 계약 형태로 정규화한다."""
    def num(key: str, default: float = 0.0) -> float:
        value = row.get(key)
        try:
            return float(value) if value not in (None, "") else default
        except (TypeError, ValueError):
            return default

    return {
        "date": str(row.get("INVEST_DT", "")),
        "market": "GARAK" if market_code == "1" else "GANGSEO",
        "source": "서울시농수산식품공사 유통정보",
        "itemId": item.item_id,
        "itemName": row.get("RPTV_ITM_NM") or item.name,
        "breedName": row.get("ITM_NM") or item.name,
        "unitName": row.get("UNIT_NM", ""),
        "unitQty": num("UNIT_QTY"),
        "gradeCode": str(row.get("GRD_CD", "")),
        "gradeName": row.get("GRD_NM", ""),
        "avgPrice": num("AVG_PRICE"),
        "maxPrice": num("MAX_PRICE"),
        "lowPrice": num("LOW_PRICE"),
        "dayGap": num("AVG_PRICE_J_1_GAP"),
        "dayRate": num("AVG_PRICE_J_1_RATE"),
        "weekGap": num("AVG_PRICE_J_7_GAP"),
        "weekRate": num("AVG_PRICE_J_7_RATE"),
        "yearGap": num("AVG_PRICE_J_365_GAP"),
        "yearRate": num("AVG_PRICE_J_365_RATE"),
        "lowDayRate": num("LOW_PRICE_J_1_RATE"),
        "maxDayRate": num("MAX_PRICE_J_1_RATE"),
    }


def weighted_average_points(points: list[dict]) -> list[dict]:
    """같은 (일자, 단위)의 등급별 행들을 등급 비중 가중평균 행으로 합친다.

    grdCd="0"은 특 등급 단독이며 전체 평균이 아니다. 전체 평균 행은
    특/상/보통/하 평균가의 비중 가중합으로 합성한다 (웹 산출 방식 역적용).
    """
    groups: dict[tuple, list[dict]] = {}
    for p in points:
        groups.setdefault((p["date"], p["unitName"]), []).append(p)

    merged: list[dict] = []
    for group in groups.values():
        by_grade = {p["gradeCode"]: p for p in group}
        present = [g for g in GRADE_WEIGHTS if g in by_grade]
        if not present:
            continue
        weight_sum = sum(GRADE_WEIGHTS[g] for g in present) or 1.0

        def wavg(key: str) -> float:
            return sum(
                float(by_grade[g].get(key, 0) or 0) * GRADE_WEIGHTS[g] for g in present
            ) / weight_sum

        first = by_grade[present[0]]
        merged.append(
            {
                **first,
                "gradeCode": ALL_GRADE_CODE,
                "gradeName": "전체 평균",
                "avgPrice": round(wavg("avgPrice"), 1),
                "maxPrice": max(float(by_grade[g].get("maxPrice", 0) or 0) for g in present),
                "lowPrice": min(float(by_grade[g].get("lowPrice", 0) or 0) for g in present),
                "dayGap": round(wavg("dayGap"), 1),
                "dayRate": round(wavg("dayRate"), 2),
                "weekGap": round(wavg("weekGap"), 1),
                "weekRate": round(wavg("weekRate"), 2),
                "yearGap": round(wavg("yearGap"), 1),
                "yearRate": round(wavg("yearRate"), 2),
                "lowDayRate": round(wavg("lowDayRate"), 2),
                "maxDayRate": round(wavg("maxDayRate"), 2),
            }
        )
    merged.sort(key=lambda p: (p["date"], -float(p.get("unitQty", 0))))
    return merged


_ITEM_BREED_RE_CACHE: dict[str, re.Pattern[str]] = {}


def matches_item(row: dict, item: ItemMaster) -> bool:
    """경매 행이 품목에 해당하는지 판정한다 (전 시장 공통 매칭 정책).

    품목명이 정확히 같거나 품종명이 "품목(품종)" / "품목 ..." 형태일 때만 포함한다.
    ("고구마" ↔ "고구마순", "마늘" ↔ "마늘쫑" 같은 별개 품목이 섞이지 않도록)
    """
    if str(row.get("itemName", "")).strip() == item.name:
        return True
    pattern = _ITEM_BREED_RE_CACHE.get(item.name)
    if pattern is None:
        pattern = re.compile(rf"^{re.escape(item.name)}(?:$|[\s(])")
        _ITEM_BREED_RE_CACHE[item.name] = pattern
    return pattern.match(str(row.get("breedName", "")).strip()) is not None


def representative_point(points: list[dict], item: ItemMaster) -> dict | None:
    """대표 거래단위 행 선택: 품목 단위 힌트(kg)와 일치하는 행 우선, 없으면 최대 단위."""
    if not points:
        return None
    hint = hint_kg(item)
    if hint is not None:
        matched = [p for p in points if abs(float(p.get("unitQty", 0)) - hint) < 0.01]
        if matched:
            return matched[0]
    return max(points, key=lambda p: float(p.get("unitQty", 0)))


def aggregate_item(
    rows: list[dict],
    item: ItemMaster,
    market: str,
    date_str: str,
    source: str,
) -> list[dict]:
    """경매 행들을 품목 매칭 후 단량(spec)별 수량 가중평균 행으로 집계한다.

    반환 행에는 대표 단위 선택용 내부 키 `_totalQty`가 포함된다.
    응답 직전에 `_`로 시작하는 키를 제거해야 한다.
    """
    matched = [r for r in rows if matches_item(r, item)]
    groups: dict[str, list[dict]] = {}
    for r in matched:
        if float(r.get("quantity", 0) or 0) <= 0:
            continue  # 취소/정정 행 제외
        groups.setdefault(str(r.get("spec", "")), []).append(r)

    points: list[dict] = []
    for spec, grows in groups.items():
        total_qty = sum(float(r["quantity"]) for r in grows)
        if total_qty <= 0:
            continue
        avg = sum(float(r["price"]) * float(r["quantity"]) for r in grows) / total_qty
        qty_match = re.search(r"(\d+(?:\.\d+)?)\s*kg", spec, re.I)
        points.append(
            {
                "date": date_str,
                "market": market,
                "source": source,
                "itemId": item.item_id,
                "itemName": item.name,
                "breedName": grows[0].get("breedName", item.name),
                "unitName": spec,
                "unitQty": float(qty_match.group(1)) if qty_match else 0.0,
                "gradeCode": ALL_GRADE_CODE,
                "gradeName": "전체 평균",
                "avgPrice": round(avg, 1),
                "maxPrice": max(float(r["price"]) for r in grows),
                "lowPrice": min(float(r["price"]) for r in grows),
                "dayGap": 0.0,
                "dayRate": 0.0,
                "weekGap": 0.0,
                "weekRate": 0.0,
                "yearGap": 0.0,
                "yearRate": 0.0,
                "lowDayRate": 0.0,
                "maxDayRate": 0.0,
                "_totalQty": total_qty,
            }
        )
    points.sort(key=lambda p: -float(p.get("unitQty", 0)))
    return points


def public_points(points: list[dict]) -> list[dict]:
    """내부 키(_totalQty 등)를 제거한 공개용 행 목록."""
    return [{k: v for k, v in p.items() if not k.startswith("_")} for p in points]


# -- 경매결과(법인별·등급별) 집계 ------------------------------------------


def normalize_corp_name(name: object) -> str | None:
    """경매결과의 법인명을 화면 표시명으로 정규화한다.

    수산 법인·기타 법인처럼 청과법인 비교 대상이 아니면 None을 반환한다.
    """
    text = str(name or "").strip()
    if not text:
        return None
    if text in _CORP_NAME_ALIASES:
        return _CORP_NAME_ALIASES[text]
    return text if text in _CORP_NAME_ALIASES.values() else None


def auction_grade(raw_grade: object) -> tuple[str, str] | None:
    """출하자 부여 등급명을 (등급코드, 등급명)으로 변환. 등외·없음·무등급은 None."""
    return AUCTION_GRADE_MAP.get(str(raw_grade or "").strip())


def _empty_grade(grade_code: str) -> dict:
    return {
        "gradeCode": grade_code,
        "gradeName": AUCTION_GRADE_NAMES[grade_code],
        "gradeLabel": AUCTION_GRADE_LABELS[grade_code],
        "avgPrice": 0.0,
        "maxPrice": 0.0,
        "lowPrice": 0.0,
        "quantity": 0.0,
        "prevAvgPrice": 0.0,
        "dayGap": 0.0,
        "dayRate": 0.0,
        "corporations": [],
    }


def _aggregate_auction_unit(
    matched: list[tuple[str, str, str, float, float, str]],
    unit_name: str,
    ordered_corps: list[str],
) -> list[dict]:
    """한 거래단위의 등급별·법인별 수량 가중평균(4등급 항상 반환)."""
    by_grade_corp: dict[tuple[str, str], list[float]] = {}
    grade_totals: dict[str, list[float]] = {}
    for gcode, corp, unit, qty, price in matched:
        if unit != unit_name:
            continue
        acc = by_grade_corp.setdefault((gcode, corp), [0.0, 0.0, price, price])
        acc[0] += qty
        acc[1] += qty * price
        acc[2] = min(acc[2], price)
        acc[3] = max(acc[3], price)
        total = grade_totals.setdefault(gcode, [0.0, 0.0, price, price])
        total[0] += qty
        total[1] += qty * price
        total[2] = min(total[2], price)
        total[3] = max(total[3], price)

    grades: list[dict] = []
    for gcode in AUCTION_GRADE_ORDER:
        total = grade_totals.get(gcode)
        grade = _empty_grade(gcode)
        if total is not None:
            grade.update(
                {
                    "avgPrice": round(total[1] / total[0], 1) if total[0] else 0.0,
                    "maxPrice": total[3],
                    "lowPrice": total[2],
                    "quantity": round(total[0], 1),
                }
            )
            corporations = []
            for corp in ordered_corps:
                acc = by_grade_corp.get((gcode, corp))
                if acc is None:
                    continue
                corporations.append(
                    {
                        "corpName": corp,
                        "avgPrice": round(acc[1] / acc[0], 1) if acc[0] else 0.0,
                        "maxPrice": acc[3],
                        "lowPrice": acc[2],
                        "quantity": round(acc[0], 1),
                        "prevAvgPrice": 0.0,
                        "dayGap": 0.0,
                        "dayRate": 0.0,
                    }
                )
            grade["corporations"] = corporations
        grades.append(grade)
    return grades


def aggregate_auction_grades(
    rows: list[dict],
    item_name: str,
    corp_order: list[str] | None = None,
) -> dict:
    """경매결과 원본 행을 단위별·등급별·법인별 수량 가중평균으로 집계한다.

    - 대표품목명(RPTV_ITM_NM)이 품목명과 정확히 일치하는 행만 사용
    - 출하자 등급을 특·상·보통·하로 묶고 등외·없음·무등급은 제외
    - 단위: 거래수량 내림차순 상위 MAX_AUCTION_UNITS개. 두 번째 이후 단위는
      전체 수량의 MIN_AUCTION_UNIT_SHARE 이상인 것만 포함(잡다한 소수 단위 제외)
    - 각 단위의 등급은 특·상·보통·하 4개를 항상 반환(거래가 없으면 avgPrice=0)
    반환: {"unitName": 대표 단위, "grades": 대표 단위 등급 목록,
           "units": [{"unitName": str, "grades": [...]}, ...]}
    """
    matched: list[tuple[str, str, str, float, float]] = []
    unit_qty: dict[str, float] = {}
    seen_corps: list[str] = []
    for row in rows:
        if str(row.get("RPTV_ITM_NM", "")).strip() != item_name:
            continue
        grade = auction_grade(row.get("GRD_NM"))
        corp = normalize_corp_name(row.get("CORP_NM"))
        unit = str(row.get("UNIT_NM", "")).strip()
        if grade is None or corp is None or not unit:
            continue
        qty = parse_price(row.get("DEAL_QTY"))
        price = parse_price(row.get("GARK_PRCE"))
        if qty <= 0 or price <= 0:
            continue
        matched.append((grade[0], corp, unit, qty, price))
        unit_qty[unit] = unit_qty.get(unit, 0.0) + qty
        if corp not in seen_corps:
            seen_corps.append(corp)
    if not matched:
        return {"unitName": "", "grades": [], "units": []}

    total_qty = sum(unit_qty.values())
    ranked_units = sorted(unit_qty, key=lambda u: (-unit_qty[u], u))
    unit_names = [
        unit
        for index, unit in enumerate(ranked_units)
        if index == 0
        or (
            index < MAX_AUCTION_UNITS
            and unit_qty[unit] >= total_qty * MIN_AUCTION_UNIT_SHARE
        )
    ]

    order = list(corp_order or [])
    ordered_corps = sorted(
        seen_corps,
        key=lambda c: (order.index(c) if c in order else len(order), c),
    )
    units = [
        {
            "unitName": unit_name,
            "grades": _aggregate_auction_unit(matched, unit_name, ordered_corps),
        }
        for unit_name in unit_names
    ]
    return {
        "unitName": unit_names[0],
        "grades": units[0]["grades"],
        "units": units,
    }


def _pct_change(today: float, previous: float) -> tuple[float, float, float]:
    """(전일가, 전일 대비 차이, 전일 지수 100=동일). 비교할 데이터가 없으면 모두 0."""
    if today <= 0 or previous <= 0:
        return 0.0, 0.0, 0.0
    return round(previous, 1), round(today - previous, 1), round(today / previous * 100, 2)


def with_unit_changes(
    current_units: list[dict],
    previous_units: list[dict] | None,
) -> list[dict]:
    """현재 단위·등급·법인별 집계에 직전 거래일 대비(dayGap, dayRate)를 채운 새 목록을 반환한다.

    원본 집계(캐시 저장본)는 변경하지 않는다. 같은 단위·등급·법인이 직전 거래일에
    없으면 등락은 0으로 둔다.
    """
    previous_by_unit = {
        u.get("unitName"): u.get("grades") or [] for u in (previous_units or [])
    }
    result: list[dict] = []
    for unit in current_units:
        prev_grades = {
            g.get("gradeCode"): g
            for g in previous_by_unit.get(unit.get("unitName"), [])
        }
        grades: list[dict] = []
        for grade in unit.get("grades", []):
            prev_grade = prev_grades.get(grade.get("gradeCode")) or {}
            prev_corps = {
                c.get("corpName"): c for c in prev_grade.get("corporations", [])
            }
            prev_avg, day_gap, day_rate = _pct_change(
                float(grade.get("avgPrice", 0) or 0),
                float(prev_grade.get("avgPrice", 0) or 0),
            )
            corporations = []
            for corp in grade.get("corporations", []):
                prev_corp = prev_corps.get(corp.get("corpName")) or {}
                corp_prev, corp_gap, corp_rate = _pct_change(
                    float(corp.get("avgPrice", 0) or 0),
                    float(prev_corp.get("avgPrice", 0) or 0),
                )
                corporations.append(
                    {
                        **corp,
                        "prevAvgPrice": corp_prev,
                        "dayGap": corp_gap,
                        "dayRate": corp_rate,
                    }
                )
            grades.append(
                {
                    **grade,
                    "prevAvgPrice": prev_avg,
                    "dayGap": day_gap,
                    "dayRate": day_rate,
                    "corporations": corporations,
                }
            )
        result.append({"unitName": unit.get("unitName", ""), "grades": grades})
    return result


def origin_group(origin: str, breed: str) -> str:
    countries = "중국 미국 일본 태국 베트남 호주 뉴질랜드 필리핀 인도 인도네시아 페루 칠레 멕시코 대만 캐나다 스페인 이탈리아 프랑스 네덜란드 러시아 이집트 브라질 남아프리카공화국".split()
    if "수입" in breed + origin or origin.removesuffix("산") in countries:
        return "수입산"
    regions = ("서울", "부산", "대구", "인천", "광주", "대전", "울산", "세종", "경기", "강원",
               "충북", "충남", "전북", "전남", "경북", "경남", "제주", "충청", "전라", "경상")
    if origin in ("국산", "국내산", "대한민국", "한국") or "국내산" in breed or origin.startswith(regions):
        return "국내산"
    if origin.endswith(("시", "군", "구")) and origin.isalpha() and 2 <= len(origin) <= 5 and origin != "방글라데시":
        return "국내산"
    return "미상"


def auction_breakdown(
    rows: list[dict],
    item_name: str,
    grade_code: str,
    corp_name: str,
    unit_name: str,
    top_n: int = 8,
) -> dict:
    """경매결과 원본 행을 산지(출하지)·품종·친환경 구분별로 집계한다.

    grade_code가 ALL이 아니면 해당 등급(0~3), corp_name이 ALL이 아니면 해당 법인만 사용.
    반환: {"totalQuantity": float, "origins": [...], "breeds": [...], "eco": [...]}
    각 항목: name, avgPrice(수량 가중평균), maxPrice, lowPrice, quantity, share(%)
    """
    matched: list[tuple[str, str, str, float, float]] = []
    for row in rows:
        if str(row.get("RPTV_ITM_NM", "")).strip() != item_name:
            continue
        if str(row.get("UNIT_NM", "")).strip() != unit_name:
            continue
        grade = auction_grade(row.get("GRD_NM"))
        if grade is None:
            continue
        if grade_code != ALL_GRADE_CODE and grade[0] != grade_code:
            continue
        corp = normalize_corp_name(row.get("CORP_NM"))
        if corp is None:
            continue
        if corp_name not in ("", ALL_CORP_NAME) and corp != corp_name:
            continue
        qty = parse_price(row.get("DEAL_QTY"))
        price = parse_price(row.get("GARK_PRCE"))
        if qty <= 0 or price <= 0:
            continue
        origin = str(row.get("CORP_ORGN_NM", "")).strip() or "미상"
        breed = str(row.get("CORP_VRTS_NM", "")).strip() or item_name
        eco = str(row.get("INJUNG_GUBUN", "")).strip() or "미표기"
        matched.append((origin, breed, eco, qty, price, origin_group(origin, breed)))

    total_qty = sum(m[3] for m in matched)

    def group(index: int) -> list[dict]:
        buckets: dict[str, list[float]] = {}
        for m in matched:
            name = m[index]
            acc = buckets.setdefault(name, [0.0, 0.0, m[4], m[4]])
            acc[0] += m[3]
            acc[1] += m[3] * m[4]
            acc[2] = min(acc[2], m[4])
            acc[3] = max(acc[3], m[4])
        result = [
            {
                "name": name,
                "avgPrice": round(acc[1] / acc[0], 1) if acc[0] else 0.0,
                "maxPrice": acc[3],
                "lowPrice": acc[2],
                "quantity": round(acc[0], 1),
                "share": round(acc[0] / total_qty * 100, 1) if total_qty else 0.0,
            }
            for name, acc in buckets.items()
        ]
        result.sort(key=lambda r: (-r["quantity"], r["name"]))
        return result if index == 5 else result[:top_n]

    return {
        "totalQuantity": round(total_qty, 1),
        "originGroups": group(5),
        "origins": group(0) if matched else [],
        "breeds": group(1) if matched else [],
        "eco": group(2) if matched else [],
    }


def trend_point(
    data: dict | None,
    unit_name: str,
    grade_code: str,
    corp_name: str = ALL_CORP_NAME,
) -> dict | None:
    """날짜별 집계 결과에서 특정 단위·등급·법인(ALL이면 등급 평균)의 가격 포인트를 꺼낸다."""
    if not data:
        return None
    unit = next(
        (u for u in data.get("units", []) if u.get("unitName") == unit_name), None
    )
    if unit is None:
        return None
    grade = next(
        (g for g in unit.get("grades", []) if g.get("gradeCode") == grade_code), None
    )
    if grade is None or float(grade.get("avgPrice", 0) or 0) <= 0:
        return None
    if not corp_name or corp_name == ALL_CORP_NAME:
        source = grade
    else:
        source = next(
            (c for c in grade.get("corporations", []) if c.get("corpName") == corp_name),
            None,
        )
        if source is None or float(source.get("avgPrice", 0) or 0) <= 0:
            return None
    return {
        "avgPrice": float(source.get("avgPrice", 0) or 0),
        "maxPrice": float(source.get("maxPrice", 0) or 0),
        "lowPrice": float(source.get("lowPrice", 0) or 0),
        "quantity": float(source.get("quantity", 0) or 0),
    }
