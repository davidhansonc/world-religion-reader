"""Cached HTTP downloads for the pipeline (corpora/cache/...)."""
from __future__ import annotations

import hashlib
import json
import time
import urllib.parse
import urllib.request
from pathlib import Path

UA = "world-religion-reader-pipeline/1.0 (+https://github.com/davidhansonc/world-religion-reader)"
CACHE: Path = Path("corpora/cache")
_last: dict[str, float] = {}


def fetch(url: str, *, delay: float = 0.0, retries: int = 3, cache: bool = True, timeout: int = 120) -> bytes | None:
    """GET url, cached on disk by URL. Returns None on 404. Waits `delay` s between calls to one host."""
    key = hashlib.sha1(url.encode()).hexdigest()
    path = CACHE / key[:2] / key
    if cache and path.exists():
        data = path.read_bytes()
        return None if data == b"\x00404" else data
    host = urllib.parse.urlparse(url).netloc
    wait = _last.get(host, 0) + delay - time.time()
    if wait > 0:
        time.sleep(wait)
    err = None
    for attempt in range(retries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=timeout) as r:
                data = r.read()
            _last[host] = time.time()
            if cache:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(data)
            return data
        except urllib.error.HTTPError as e:
            _last[host] = time.time()
            if e.code == 404:
                if cache:
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_bytes(b"\x00404")
                return None
            err = e
            if e.code == 429:
                time.sleep(30 * (attempt + 1))
        except Exception as e:  # noqa: BLE001 - network errors of every kind
            err = e
        time.sleep(2 ** attempt * 3)
    print(f"  ! failed {url}: {err}")
    return None


def fetch_json(url: str, **kw):
    data = fetch(url, **kw)
    return json.loads(data) if data else None
