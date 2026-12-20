"""품목 마스터와 도매법인(청과) 정보.

품목 코드는 서울시농수산식품공사 유통정보시스템(가락시장가격정보)의
품목/품종 코드 체계이며, breedSearchData API로 실측 확인한 값이다.
"""

from dataclasses import dataclass


@dataclass(frozen=True)
class ItemMaster:
    item_id: str          # carrot / onion / sweet_potato / potato / cabbage / garlic
    name: str             # 표시 이름
    handl_clss_cd: str    # 취급분류 코드
    rptv_itm_cd: str      # 대표품목 코드
    default_itm_cd: str   # 기본 품종 코드 (런타임에 품종목록으로 보정)
    unit_hint: str        # 대표 거래단위 안내


ITEMS: list[ItemMaster] = [
    ItemMaster("carrot", "당근", "214", "23200", "23200", "20kg 상자"),
    ItemMaster("onion", "양파", "215", "24400", "24400", "20kg 망"),
    ItemMaster("sweet_potato", "고구마", "211", "15100", "15100", "10kg 상자"),
    ItemMaster("potato", "감자", "211", "15200", "15200", "20kg 상자"),
    ItemMaster("cabbage", "양배추", "212", "21200", "21200", "8kg 상자"),
    ItemMaster("garlic", "마늘", "215", "24300", "24311", "5kg 망"),
    # v1.12.0 품목 확장 (BIX breedSearchData 실측 코드)
    ItemMaster("strawberry", "딸기", "213", "22600", "22600", "2kg 상자"),
    ItemMaster("mandarin", "감귤", "220", "41500", "41500", "5kg 상자"),
    ItemMaster("cucumber", "오이", "213", "22300", "22302", "10kg 상자"),
    ItemMaster("perilla_leaf", "깻잎", "212", "21500", "21500", "4kg 상자"),
    ItemMaster("spinach", "시금치", "212", "21300", "21300", "4kg 상자"),
    ItemMaster("tomato", "토마토", "213", "22500", "22500", "5kg 상자"),
    ItemMaster("green_onion", "대파", "215", "24500", "24501", "10kg 단"),
    ItemMaster("apple", "사과", "220", "41100", "41100", "10kg 상자"),
]

ITEM_MAP = {item.item_id: item for item in ITEMS}

# 전국 공영도매시장·산지공판장(aT) 수집 대상: aT 품목코드 매핑이 있는 기본 6품목.
# 확장 품목은 가락·강서(BIX5) 전용으로 두어 aT 호출 폭증을 막는다.
NATIONAL_ITEMS: list[ItemMaster] = [
    item
    for item in ITEMS
    if item.item_id in {"carrot", "onion", "sweet_potato", "potato", "cabbage", "garlic"}
]

MARKETS = {
    "GARAK": "1",     # 가락시장
    "GANGSEO": "3",   # 강서시장
}

# BIX5 대시보드 식별자 (가락 유통정보시스템 품종별가격 / 법인별가격 / 경매결과)
PRICE_BIX_ID = "423d5275f3c941269c2f2ef5280c6b4e"
PRICE_DATASOURCE_ID = "45ee3e9bf34f0ab9894c3ae618a3b2e5"
CORP_BIX_ID = "4a0df2d884b8af00bf113c84a1bc84f3"
# 경매결과 GRID(법인·품목·단위·등급별 수량/경락가). 대시보드 공유 토큰은 위젯 ID로 받고,
# 데이터는 시장 선택(mrktDiv)·품목명(itmNm) 필터를 지원하는 통합 데이터소스를 직접 호출한다.
AUCTION_RESULT_BIX_ID = "478f1d87c0fd0e43bbd1d4ab5f6c2f10"
AUCTION_RESULT_DATASOURCE_ID = "48fe058a0e6fc8ada20607d76f6b1745"
AUCTION_MARKET_DIV = {"GARAK": "1", "GANGSEO": "3"}

BIX_BASE = "https://db.garak.co.kr:9443"
GARAK_BASE = "https://www.garak.co.kr"


@dataclass(frozen=True)
class CheonggwaCorp:
    corp_id: str
    name: str
    homepage_url: str | None
    note: str


# 가락시장 법인별가격 응답의 법인명에 매핑되는 도매법인(청과) 목록.
# 개별 홈페이지 URL은 실측 확인된 곳만 채우고, 나머지는 검색 링크를 제공한다.
CORPORATIONS: list[CheonggwaCorp] = [
    CheonggwaCorp(
        "hankook",
        "한국청과",
        "https://www.hkck.co.kr",
        "당일시세현황·실시간경매내역 공개",
    ),
    CheonggwaCorp(
        "daeah",
        "대아청과",
        "https://search.naver.com/search.naver?query=%EB%8C%80%EC%95%84%EC%B2%AD%EA%B3%BC",
        "가락시장 도매법인",
    ),
    CheonggwaCorp(
        "dongah",
        "동아청과",
        "https://search.naver.com/search.naver?query=%EB%8F%99%EC%95%84%EC%B2%AD%EA%B3%BC",
        "가락시장 도매법인",
    ),
    CheonggwaCorp(
        "seoul",
        "서울청과",
        "https://search.naver.com/search.naver?query=%EC%84%9C%EC%9A%B8%EC%B2%AD%EA%B3%BC",
        "가락시장 도매법인",
    ),
]
