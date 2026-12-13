import json
import urllib.parse
import urllib.request

UA = {"User-Agent": "Mozilla/5.0"}


def fetch_json(path, params):
    url = "https://at.agromarket.kr" + path + "?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode("utf-8", "ignore"))


large = fetch_json("/domeinfo/midRealtime/large.json", {"saledate": "20261211", "whsalCd": "110001", "cmpCd": ""})
print("large:", json.dumps(large, ensure_ascii=False)[:800])
