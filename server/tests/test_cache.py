"""SQLite 캐시 단위 테스트."""

import os
import tempfile
import time
import unittest

from app.cache import SqliteCache


class SqliteCacheTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.cache = SqliteCache(os.path.join(self.tmp.name, "cache.db"))

    def tearDown(self):
        self.tmp.cleanup()

    def test_set_and_get_roundtrip(self):
        payload = {"items": [{"name": "양파", "price": 28600}], "ok": True}
        self.cache.set("k1", payload, 60)
        self.assertEqual(self.cache.get("k1"), payload)

    def test_expired_entry_returns_none_and_is_removed(self):
        self.cache.set("k1", {"v": 1}, 0.01)
        time.sleep(0.05)
        self.assertIsNone(self.cache.get("k1"))
        self.assertEqual(self.cache.keys_with_prefix("k1"), [])

    def test_negative_ttl_is_kept_forever(self):
        self.cache.set("k1", [1, 2, 3], -1)
        self.assertEqual(self.cache.get("k1"), [1, 2, 3])

    def test_keys_with_prefix_filters_by_prefix(self):
        self.cache.set("local_rows|v2|20261218", [{"a": 1}], -1)
        self.cache.set("local_rows|v2|20261217", [{"a": 2}], -1)
        self.cache.set("summary|v3|GARAK|20261218", {}, 60)
        keys = sorted(self.cache.keys_with_prefix("local_rows|v2|"))
        self.assertEqual(keys, ["local_rows|v2|20261217", "local_rows|v2|20261218"])

    def test_delete_and_clear(self):
        self.cache.set("k1", 1, 60)
        self.cache.set("k2", 2, 60)
        self.cache.delete("k1")
        self.assertIsNone(self.cache.get("k1"))
        self.assertEqual(self.cache.clear(), 1)
        self.assertIsNone(self.cache.get("k2"))


if __name__ == "__main__":
    unittest.main()
