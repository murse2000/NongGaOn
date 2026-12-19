"""GitHub 릴리즈 응답을 앱 자동 업데이트 계약(JSON)으로 변환한다."""

from __future__ import annotations


def build_release_summary(release: dict) -> dict:
    """GitHub `releases/latest` 응답에서 태그·노트·APK 에셋 정보를 추출한다."""
    apk = next(
        (a for a in (release.get("assets") or []) if str(a.get("name", "")).endswith(".apk")),
        None,
    )
    return {
        "tagName": release.get("tag_name"),
        "name": release.get("name"),
        "body": release.get("body") or "",
        "publishedAt": release.get("published_at"),
        "htmlUrl": release.get("html_url"),
        "apk": (
            {
                "name": apk.get("name"),
                "url": apk.get("browser_download_url"),
                "size": apk.get("size"),
            }
            if apk
            else None
        ),
    }
