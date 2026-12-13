"""aT 도매시장 통합홈페이지(at.agromarket.kr) 실시간 경매현황 수집 클라이언트.

폼 GET(/domeinfo/sanRealtime.do?saledate&whsalCd&...)으로 서버 렌더링된
HTML 테이블을 파싱한다. 컬럼:
거래일자 | 경락일시 | 도매시장 | 법인 | 매매구분 | 부류 | 품목 | 품종 | 출하지 | 단량 | 수량 | 단량당경락가

시장 코드는 /common/select/whsalCd.json 체계와 동일하다 (실측 확정).
"""

from __future__ import annotations

import asyncio
import logging
import re

import httpx

logger = logging.getLogger(__name__)

BASE = "https://at.agromarket.kr"
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0 Safari/537.36"

# 전국 공영도매시장 코드 (at.agromarket.kr /common/select/whsalCd.json 실측)
NATIONAL_MARKETS: dict[str, tuple[str, str]] = {
    "SUWON": ("310101", "수원도매시장"),
    "ANYANG": ("310401", "안양도매시장"),
    "ANSAN": ("310901", "안산도매시장"),
    "GURI": ("311201", "구리도매시장"),
    "INCHEON_NAMCHON": ("230001", "인천남촌도매시장"),
    "INCHEON_SAMSAN": ("230003", "인천삼산도매시장"),
    "SUNCHEON": ("360301", "순천도매시장"),
    "GWANGJU_GAKHWA": ("240001", "광주각화도매시장"),
    "GWANGJU_SEOBU": ("240004", "광주서부도매시장"),
    "JEONGEUP": ("350402", "정읍도매시장"),
    "IKSAN": ("350301", "익산도매시장"),
    "JEONJU": ("350101", "전주도매시장"),
    "DAEJEON_OJEONG": ("250001", "대전오정도매시장"),
    "DAEJEON_NOEUN": ("250003", "대전노은도매시장"),
    "CHEONGJU": ("330101", "청주도매시장"),
    "CHEONAN": ("340101", "천안도매시장"),
    "CHUNGJU": ("330201", "충주도매시장"),
    "ANDONG": ("370401", "안동도매시장"),
    "GUMI": ("371501", "구미도매시장"),
    "DAEGU_BUKBU": ("220001", "대구북부도매시장"),
    "JINJU": ("380401", "진주도매시장"),
    "CHANGWON_PALYONG": ("380101", "창원팔용도매시장"),
    "CHANGWON_NAESEO": ("380303", "창원내서도매시장"),
    "BUSAN_EOMGUNG": ("210001", "부산엄궁도매시장"),
    "BUSAN_BANYEO": ("210009", "부산반여도매시장"),
    "ULSAN": ("380201", "울산도매시장"),
    "POHANG": ("370101", "포항도매시장"),
    "WONJU": ("320201", "원주도매시장"),
    "CHUNCHEON": ("320101", "춘천도매시장"),
    "GANGNEUNG": ("320301", "강릉도매시장"),
    # 부산국제수산(210005)은 수산시장이라 농산물 품목 거래가 없어 제외
}

# 가락/강서는 BIX5가 정본이지만 agromarket 코드도 함께 둔다 (폴백/비교용)
AGROMARKET_CODES = {
    "GARAK": ("110001", "서울가락"),
    "GANGSEO": ("110008", "서울강서"),
}
ALL_MARKET_CODES = {**AGROMARKET_CODES, **NATIONAL_MARKETS}


def _clean(text: str) -> str:
    return re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", text)).strip()


def parse_realtime_table(html: str) -> list[dict]:
    """sanRealtime 결과 테이블에서 경매 행들을 추출한다."""
    rows: list[dict] = []
    for table in re.findall(r"<table[^>]*>(.*?)</table>", html, re.S):
        for row_html in re.findall(r"<tr[^>]*>(.*?)</tr>", table, re.S):
            cells = [
                _clean(c)
                for c in re.findall(r"<t[dh][^>]*>(.*?)</t[dh]>", row_html, re.S)
            ]
            if len(cells) < 12:
                continue
            # 헤더 행 제외 (거래일자로 시작하는 데이터 행만)
            if not re.match(r"\d{4}-\d{2}-\d{2}", cells[0]):
                continue
            rows.append(
                {
                    "date": cells[0].replace("-", ""),
                    "datetime": cells[1],
                    "marketName": cells[2],
                    "corpName": cells[3],
                    "tradeType": cells[4],
                    "category": cells[5],
                    "itemName": cells[6],
                    "breedName": cells[7],
                    "origin": cells[8],
                    "spec": cells[9],
                    "quantity": _to_number(cells[10]),
                    "price": _to_number(cells[11]),
                }
            )
    return rows


def _to_number(text: str) -> float:
    cleaned = re.sub(r"[^0-9.\-]", "", text or "")
    try:
        return float(cleaned) if cleaned else 0.0
    except ValueError:
        return 0.0


class AgroMarketClient:
    def __init__(self) -> None:
        self._client: httpx.AsyncClient | None = None
        self._lock = asyncio.Lock()

    async def _http(self) -> httpx.AsyncClient:
        if self._client is None or self._client.is_closed:
            self._client = httpx.AsyncClient(
                timeout=httpx.Timeout(30.0, connect=10.0),
                headers={"User-Agent": UA},
                follow_redirects=True,
            )
        return self._client

    async def aclose(self) -> None:
        if self._client is not None:
            await self._client.aclose()
            self._client = None

    async def fetch_rows(
        self,
        whsal_cd: str,
        date_yyyymmdd: str,
        max_pages: int = 5,
        page_size: int = 100,
        large_cd: str = "",
        mid_cd: str = "",
    ) -> list[dict]:
        """특정 시장·일자의 실시간 경매 행들을 페이지네이션으로 수집한다.

        large_cd/mid_cd로 부류/품목을 필터링할 수 있다 (품목별 조회용).
        """
        http = await self._http()
        all_rows: list[dict] = []
        for page in range(1, max_pages + 1):
            params = {
                "saledate": date_yyyymmdd,
                "whsalCd": whsal_cd,
                "cmpCd": "",
                "largeCd": large_cd,
                "midCd": mid_cd,
                "smallCd": "",
                "pageNo": str(page),
                "pageSize": str(page_size),
            }
            resp = await http.get(f"{BASE}/domeinfo/sanRealtime.do", params=params)
            resp.raise_for_status()
            rows = parse_realtime_table(resp.text)
            if not rows:
                break
            all_rows.extend(rows)
            if len(rows) < page_size:
                break
        return all_rows
