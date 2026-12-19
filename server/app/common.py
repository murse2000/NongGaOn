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


def aggregate_auction_grades(
    rows: list[dict],
    item_name: str,
    corp_order: list[str] | None = None,
) -> dict:
    """경매결과 원본 행을 대표 단위 기준 등급별·법인별 수량 가중평균으로 집계한다.

    - 대표품목명(RPTV_ITM_NM)이 품목명과 정확히 일치하는 행만 사용
    - 출하자 등급을 특·상·보통·하로 묶고 등외·없음·무등급은 제외
    - 대표 단위: 유효 행의 거래수량(DEAL_QTY) 합이 가장 큰 단위 하나
    - 등급은 특·상·보통·하 4개를 항상 반환(거래가 없으면 avgPrice=0, corporations=[])
    """
    matched: list[tuple[str, str, str, float, float]] = []
    unit_qty: dict[str, float] = {}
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
    if not matched:
        return {"unitName": "", "grades": []}

    unit_name = max(unit_qty, key=unit_qty.get)
    by_grade_corp: dict[tuple[str, str], list[float]] = {}
    grade_totals: dict[str, list[float]] = {}
    seen_corps: list[str] = []
    for gcode, corp, unit, qty, price in matched:
        if unit != unit_name:
            continue
        if corp not in seen_corps:
            seen_corps.append(corp)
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

    def _corp_rank(corp: str) -> tuple[int, str]:
        if corp_order and corp in corp_order:
            return corp_order.index(corp), corp
        return len(corp_order or []), corp

    ordered_corps = sorted(seen_corps, key=_corp_rank)
    grades: list[dict] = []
    for gcode in AUCTION_GRADE_ORDER:
        total = grade_totals.get(gcode)
        corporations = []
        if total is not None:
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
                    }
                )
        grades.append(
            {
                "gradeCode": gcode,
                "gradeName": AUCTION_GRADE_NAMES[gcode],
                "gradeLabel": AUCTION_GRADE_LABELS[gcode],
                "avgPrice": round(total[1] / total[0], 1) if total and total[0] else 0.0,
                "maxPrice": total[3] if total else 0.0,
                "lowPrice": total[2] if total else 0.0,
                "quantity": round(total[0], 1) if total else 0.0,
                "corporations": corporations,
            }
        )
    return {"unitName": unit_name, "grades": grades}
