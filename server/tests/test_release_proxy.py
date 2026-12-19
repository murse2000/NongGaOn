"""GitHub 릴리즈 응답 변환 단위 테스트."""

import unittest

from app.release_proxy import build_release_summary


class ReleaseSummaryTest(unittest.TestCase):
    def test_maps_tag_notes_and_apk_asset(self):
        release = {
            "tag_name": "v1.7.1",
            "name": "v1.7.1",
            "body": "변경 사항",
            "published_at": "2026-12-19T08:00:00Z",
            "html_url": "https://github.com/murse2000/NongGaOn/releases/tag/v1.7.1",
            "assets": [
                {"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt", "size": 10},
                {"name": "nonggaon-v1.7.1.apk", "browser_download_url": "https://example.com/a.apk", "size": 1234},
            ],
        }
        summary = build_release_summary(release)
        self.assertEqual(summary["tagName"], "v1.7.1")
        self.assertEqual(summary["body"], "변경 사항")
        self.assertEqual(summary["apk"]["name"], "nonggaon-v1.7.1.apk")
        self.assertEqual(summary["apk"]["url"], "https://example.com/a.apk")
        self.assertEqual(summary["apk"]["size"], 1234)

    def test_no_apk_asset_returns_none(self):
        summary = build_release_summary({"tag_name": "v1.0.0", "assets": []})
        self.assertIsNone(summary["apk"])
        self.assertEqual(summary["body"], "")


if __name__ == "__main__":
    unittest.main()
