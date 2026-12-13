import json
import urllib.parse
import urllib.request

UA = {"User-Agent": "Mozilla/5.0"}
TARGETS = {"당근", "양파", "고구마", "감자", "양배추", "마늘"}


def fetch_json(path, params):
    url = "https://at.agromarket.kr" + path + "?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode("utf-8", "ignore"))


for large_cd in ["11", "14", "13", "05", "10", "12"]:
    mid = fetch_json(
        "/domeinfo/midRealtime/mid.json",
        {"saledate": "20261211", "whsalCd": "110001", "cmpCd": "", "largeCd": large_cd},
    )
    hits = []
    for m in mid:
        name = m.get("midName", "")
        if any(t in name for t in TARGETS):
            hits.append((m.get("midCd"), name))
    print(f"largeCd={large_cd} total={len(mid)} hits={hits}")
