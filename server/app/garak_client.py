"""서울시농수산식품공사 유통정보시스템(BIX5) 경매 시세 클라이언트.

데이터 흐름 (실측 검증 완료):
1. shares 페이지에서 shareToken(JWT) 추출
2. /api/dashboards/{bixId} 로 datasourceId 확인 (법인별 대시보드용)
3. POST /api/datasources/{datasourceId}  Header: Share-Token: Bearer <token>
   Body: 파라미터 JSON -> 응답 {"dataset":[...]}
"""

from __future__ import annotations

import asyncio
import logging
import re
import time

import httpx

from .items import BIX_BASE, GARAK_BASE, PRICE_BIX_ID, PRICE_DATASOURCE_ID

logger = logging.getLogger(__name__)

UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
)

_token_re = re.compile(r'shareToken:\s*"([^"]+)"')


class GarakBixError(RuntimeError):
    pass


class GarakBixClient:
    def __init__(self) -> None:
        self._share_tokens: dict[str, str] = {}
        self._datasources: dict[str, str] = {PRICE_BIX_ID: PRICE_DATASOURCE_ID}
        self._token_fetched_at: dict[str, float] = {}
        self._lock = asyncio.Lock()
        self._client: httpx.AsyncClient | None = None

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

    async def _fetch_share_token(self, bix_id: str) -> str:
        client = await self._http()
        resp = await client.get(f"{BIX_BASE}/shares/{bix_id}")
        resp.raise_for_status()
        match = _token_re.search(resp.text)
        if not match:
            raise GarakBixError(f"shareToken을 찾지 못함: {bix_id}")
        return match.group(1)

    async def _resolve_datasource(self, bix_id: str, share_token: str) -> str:
        if bix_id in self._datasources:
            return self._datasources[bix_id]
        client = await self._http()
        resp = await client.get(
            f"{BIX_BASE}/api/dashboards/{bix_id}",
            headers={"Share-Token": f"Bearer {share_token}"},
        )
        resp.raise_for_status()
        payload = resp.json()
        binding = (payload.get("dashboard") or {}).get("data", {}).get("bindingSources") or []
        for source in binding:
            ds_id = source.get("datasourceId") or source.get("id")
            if ds_id:
                self._datasources[bix_id] = ds_id
                return ds_id
        raise GarakBixError(f"datasourceId를 찾지 못함: {bix_id}")

    async def _token(self, bix_id: str) -> str:
        async with self._lock:
            token = self._share_tokens.get(bix_id)
            fetched_at = self._token_fetched_at.get(bix_id, 0.0)
            # 토큰은 장기 유효(exp 2050년)이나, 페이지 교체에 대비해 6시간마다 갱신
            if token is None or time.time() - fetched_at > 6 * 3600:
                token = await self._fetch_share_token(bix_id)
                self._share_tokens[bix_id] = token
                self._token_fetched_at[bix_id] = time.time()
            return token

    async def _invalidate_token(self, bix_id: str) -> None:
        async with self._lock:
            self._share_tokens.pop(bix_id, None)
            self._token_fetched_at.pop(bix_id, None)

    async def _post_dataset(self, bix_id: str, datasource_id: str, params: dict) -> list[dict]:
        for attempt in range(2):
            token = await self._token(bix_id)
            client = await self._http()
            resp = await client.post(
                f"{BIX_BASE}/api/datasources/{datasource_id}",
                json=params,
                headers={
                    "Share-Token": f"Bearer {token}",
                    "Content-Type": "application/json",
                },
            )
            if resp.status_code == 401 and attempt == 0:
                # 토큰 만료/교체 시 세션 무효화 후 재시도
                await self._invalidate_token(bix_id)
                continue
            resp.raise_for_status()
            payload = resp.json()
            dataset = payload.get("dataset")
            if dataset is None:
                raise GarakBixError(f"dataset 없음: {str(payload)[:200]}")
            return dataset
        raise GarakBixError("BIX 세션 재시도 초과")

    async def query(self, bix_id: str, params: dict) -> list[dict]:
        """BIX 대시보드 데이터 서비스 실행 후 dataset 행 목록 반환."""
        token = await self._token(bix_id)
        datasource_id = await self._resolve_datasource(bix_id, token)
        return await self._post_dataset(bix_id, datasource_id, params)

    async def query_datasource(
        self, bix_id: str, datasource_id: str, params: dict
    ) -> list[dict]:
        """대시보드의 특정 데이터소스를 직접 호출한다 (공유 토큰은 bix_id에서 획득)."""
        return await self._post_dataset(bix_id, datasource_id, params)

    async def price_series(
        self,
        mrkt_div: str,
        clss_cd: str,
        rptv_itm_cd: str,
        itm_cd: str,
        start_date: str,
        end_date: str,
        grd_cd: str = "0",
        unit_qty: str = "",
        unit_cd: str = "",
    ) -> list[dict]:
        """품종별가격(가격추이) 데이터 서비스 호출."""
        return await self.query(
            PRICE_BIX_ID,
            {
                "mrktDiv": mrkt_div,
                "clssCd": clss_cd,
                "startDate": start_date,
                "endDate": end_date,
                "selectedItmCd": itm_cd,
                "selectedRptvItmCd": rptv_itm_cd,
                "unitQty": unit_qty,
                "unitCd": unit_cd,
                "grdCd": grd_cd,
            },
        )

    async def search_breeds(self, keyword: str, std_date: str, mrkt_div: int = 1) -> list[dict]:
        """품종 검색 API로 대표 품종 코드를 동적 보정하기 위한 호출. 시장별 품종코드가 다르다."""
        client = await self._http()
        resp = await client.post(
            f"{GARAK_BASE}/youtong/G1000331/dashboard/breedSearchData.do",
            json={
                "stdDate": std_date,
                "endDate": std_date,
                "mrktDiv": mrkt_div,
                "selectedCategory": keyword,
            },
            headers={"Content-Type": "application/json; charset=utf-8"},
        )
        resp.raise_for_status()
        data = resp.json()
        return data if isinstance(data, list) else []
