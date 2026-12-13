import asyncio

from app.agromarket_client import AgroMarketClient


async def main() -> None:
    c = AgroMarketClient()
    for label, kwargs in [
        ("no-filter", {}),
        ("carrot-code", {"large_cd": "11", "mid_cd": "03"}),
    ]:
        rows = await c.fetch_rows("310101", "20261211", page_size=100, **kwargs)
        print(label, "rows:", len(rows))
        for r in rows[:3]:
            print(" ", r["itemName"], r["breedName"], r["spec"], r["quantity"], r["price"])
    await c.aclose()


asyncio.run(main())
