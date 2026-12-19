"""aT 실시간 경매 페이지네이션 단위 테스트 (사이트 실제 페이지 크기 50행 기준)."""

import unittest

import httpx

from app.agromarket_client import AgroMarketClient


def _table(count: int, start: int) -> str:
    rows = "".join(
        f"<tr><td>2026-12-18</td><td>2026-12-18 10:00:{i % 60:02d}</td><td>수원</td><td>수원농협</td>"
        f"<td>경매</td><td>과채류</td><td>당근</td><td>당근</td><td>국내산</td>"
        f"<td>20kg 상자</td><td>{i}</td><td>{1000 + i}</td></tr>"
        for i in range(start, start + count)
    )
    return f"<table><tr><th>header</th></tr>{rows}</table>"


class FetchRowsPaginationTest(unittest.IsolatedAsyncioTestCase):
    async def test_fetches_next_page_when_first_page_is_full(self):
        requested_pages: list[int] = []

        def handler(request: httpx.Request) -> httpx.Response:
            page = int(request.url.params.get("pageNo", "1"))
            requested_pages.append(page)
            if page == 1:
                return httpx.Response(200, text=_table(50, 1))
            if page == 2:
                return httpx.Response(200, text=_table(7, 51))
            return httpx.Response(200, text="<table></table>")

        client = AgroMarketClient()
        client._client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        try:
            rows = await client.fetch_rows("310101", "20261218")
        finally:
            await client.aclose()

        self.assertEqual(len(rows), 57)
        self.assertEqual(requested_pages, [1, 2])
        self.assertEqual(rows[0]["price"], 1001.0)
        self.assertEqual(rows[0]["quantity"], 1.0)
        self.assertEqual(rows[-1]["quantity"], 57.0)

    async def test_requests_page_size_not_above_site_cap(self):
        seen_sizes: list[str] = []

        def handler(request: httpx.Request) -> httpx.Response:
            seen_sizes.append(request.url.params.get("pageSize", ""))
            return httpx.Response(200, text=_table(3, 1))

        client = AgroMarketClient()
        client._client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        try:
            rows = await client.fetch_rows("310101", "20261218", page_size=100)
        finally:
            await client.aclose()

        self.assertEqual(len(rows), 3)
        self.assertEqual(seen_sizes, ["50"])

    async def test_max_pages_caps_requests(self):
        requested_pages: list[int] = []

        def handler(request: httpx.Request) -> httpx.Response:
            page = int(request.url.params.get("pageNo", "1"))
            requested_pages.append(page)
            return httpx.Response(200, text=_table(50, (page - 1) * 50 + 1))

        client = AgroMarketClient()
        client._client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        try:
            rows = await client.fetch_rows("310101", "20261218", max_pages=2)
        finally:
            await client.aclose()

        self.assertEqual(len(rows), 100)
        self.assertEqual(requested_pages, [1, 2])


if __name__ == "__main__":
    unittest.main()
