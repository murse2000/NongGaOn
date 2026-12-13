"""전국 시장 집계 검증."""

import asyncio

from app.agromarket_client import AgroMarketClient
from app.cache import SqliteCache
from app.garak_client import GarakBixClient
from app.hkck_client import HkckClient
from app.pricing import PricingService


async def main() -> None:
    svc = PricingService(
        GarakBixClient(), SqliteCache("data/testcache3.db"), HkckClient(), AgroMarketClient()
    )
    for market in ["SUWON", "ANYANG"]:
        summary = await svc.national_summary(market, None)
        print(market, summary["date"], "items:", len(summary["items"]))
        for i in summary["items"]:
            print(" ", i["itemName"], i["avgPrice"], i["unitName"], "dayRate", i["dayRate"], "| units:", [(u["unitName"], u["avgPrice"]) for u in i.get("units", [])][:4])
    await svc._client.aclose()
    await svc._agro.aclose()


asyncio.run(main())
