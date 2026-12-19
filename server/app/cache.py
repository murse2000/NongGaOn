"""SQLite 기반 응답 캐시.

- 과거 구간 데이터: 영구 캐시 (가격 데이터는 확정 후 불변)
- 기준일 포함 구간: TTL(기본 30분) 후 재조회
"""

from __future__ import annotations

import json
import os
import sqlite3
import threading
import time
from contextlib import closing


class SqliteCache:
    def __init__(self, db_path: str) -> None:
        self._path = db_path
        self._lock = threading.Lock()
        self._init_db()

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(self._path, check_same_thread=False)
        conn.row_factory = sqlite3.Row
        return conn

    def _init_db(self) -> None:
        parent = os.path.dirname(os.path.abspath(self._path))
        os.makedirs(parent, exist_ok=True)
        with self._lock, closing(self._connect()) as conn:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS response_cache (
                    cache_key TEXT PRIMARY KEY,
                    payload   TEXT NOT NULL,
                    expires_at REAL NOT NULL,
                    created_at REAL NOT NULL
                )
                """
            )
            conn.commit()

    def get(self, key: str) -> object | None:
        with self._lock, closing(self._connect()) as conn:
            row = conn.execute(
                "SELECT payload, expires_at FROM response_cache WHERE cache_key = ?",
                (key,),
            ).fetchone()
        if row is None:
            return None
        if row["expires_at"] < time.time():
            self.delete(key)
            return None
        return json.loads(row["payload"])

    def set(self, key: str, payload: object, ttl_seconds: float) -> None:
        expires_at = time.time() + ttl_seconds if ttl_seconds > 0 else float("inf")
        # inf는 SQLite REAL에 그대로 저장 가능
        with self._lock, closing(self._connect()) as conn:
            conn.execute(
                """
                INSERT INTO response_cache(cache_key, payload, expires_at, created_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(cache_key) DO UPDATE SET
                    payload = excluded.payload,
                    expires_at = excluded.expires_at,
                    created_at = excluded.created_at
                """,
                (key, json.dumps(payload, ensure_ascii=False), expires_at, time.time()),
            )
            conn.commit()

    def delete(self, key: str) -> None:
        with self._lock, closing(self._connect()) as conn:
            conn.execute("DELETE FROM response_cache WHERE cache_key = ?", (key,))
            conn.commit()

    def keys_with_prefix(self, prefix: str) -> list[str]:
        with self._lock, closing(self._connect()) as conn:
            rows = conn.execute(
                "SELECT cache_key FROM response_cache WHERE cache_key LIKE ?",
                (prefix + "%",),
            ).fetchall()
        return [r["cache_key"] if isinstance(r, sqlite3.Row) else r[0] for r in rows]

    def clear(self) -> int:
        with self._lock, closing(self._connect()) as conn:
            cur = conn.execute("DELETE FROM response_cache")
            conn.commit()
            return cur.rowcount
