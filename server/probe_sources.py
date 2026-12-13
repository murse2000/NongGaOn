"""전국 도매시장 시세 데이터 소스 탐색."""

import re
import urllib.parse
import urllib.request


def brave(query: str) -> None:
    q = urllib.parse.quote(query)
    req = urllib.request.Request(
        "https://search.brave.com/search?q=" + q,
        headers={"User-Agent": "Mozilla/5.0 Chrome/124"},
    )
    try:
        html = urllib.request.urlopen(req, timeout=30).read().decode("utf-8", "ignore")
    except Exception as e:
        print(query, "ERROR", e)
        return
    urls = re.findall(r'url:"(https?://[^"]+)"', html)
    seen = []
    for u in urls:
        if u not in seen and "brave.com" not in u:
            seen.append(u)
    print("Q:", query)
    for u in seen[:8]:
        print("  ", u)


brave("농산물도매시장 경락가격정보 공공데이터포털 openapi")
brave("전국 도매시장 농산물 경락가격 api at.or.kr 도매유통정보")
brave("고양농산물도매시장 수원농산물도매시장 경매 시세 홈페이지")
