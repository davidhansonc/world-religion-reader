"""Build wrr.db from the corpora (see fetch.sh) and the online sources (Qur'an and hadith editions,
Project Gutenberg, avesta.org).

    python pipeline/build_db.py                          # everything
    python pipeline/build_db.py --only quran lds          # some sources
    python pipeline/build_db.py --limit 20 --out dev.db   # quick dev build
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import net  # noqa: E402
from db import Writer  # noqa: E402

SOURCES = ["quran", "hadith", "lds", "buddhism", "hinduism", "sikhism", "chinese", "avesta", "gutenberg"]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=str(HERE.parent / "app/src/main/assets/wrr.db"))
    ap.add_argument("--corpora", default=str(HERE.parent / "corpora"))
    ap.add_argument("--only", nargs="*", choices=SOURCES)
    ap.add_argument("--limit", type=int, help="max texts per source/project, for dev builds")
    ap.add_argument("--report", default=str(HERE / "build_report.json"))
    a = ap.parse_args()

    corpora = Path(a.corpora)
    net.CACHE = corpora / "cache"
    out = Path(a.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    tmp = out.with_suffix(".tmp")
    if tmp.exists():
        tmp.unlink()
    w = Writer(str(tmp))
    only = set(a.only or SOURCES)
    timings = {}
    errors: list[str] = []

    def step(name, fn):
        if name not in only:
            return None
        t = time.time()
        print(f"== {name}", flush=True)
        try:
            return fn()
        except Exception:  # noqa: BLE001 - one broken source must not sink the whole library
            import traceback
            traceback.print_exc()
            errors.append(name)
            return None
        finally:
            timings[name] = round(time.time() - t)
            print(f"   {name}: {timings[name]}s, {sum(w.counts.values())} passages so far", flush=True)

    from sources import avesta, buddhism, chinese, gutenberg, hinduism, islam, lds, sikhism

    step("quran", lambda: islam.load_quran(w))
    step("hadith", lambda: islam.load_hadith(w))
    step("lds", lambda: lds.load(w, corpora))
    step("buddhism", lambda: buddhism.load(w, corpora, a.limit))
    step("hinduism", lambda: hinduism.load(w, corpora))
    step("sikhism", lambda: sikhism.load(w, corpora, a.limit))
    step("chinese", lambda: chinese.load(w, corpora))
    step("avesta", lambda: avesta.load(w, a.limit))
    step("gutenberg", lambda: gutenberg.load(w))
    links = {}

    con = w.con
    totals = {
        "groups": con.execute("SELECT COUNT(*) FROM groups").fetchone()[0],
        "works": con.execute("SELECT COUNT(*) FROM works").fetchone()[0],
        "versions": con.execute("SELECT COUNT(*) FROM versions").fetchone()[0],
        "passages": con.execute("SELECT COUNT(*) FROM passages").fetchone()[0],
    }
    by_top = {}
    for name, n in con.execute(
        """SELECT g.name, COUNT(w.id) FROM works w JOIN groups g0 ON g0.id = w.group_id
           JOIN groups g ON g.key = substr(g0.key, 1, CASE WHEN instr(g0.key, '/') > 0 THEN instr(g0.key, '/') - 1 ELSE length(g0.key) END)
           GROUP BY g.name"""):
        by_top[name] = n
    built = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
    sources_line = ", ".join(f"{k}: {v}" for k, v in sorted(w.counts.items()))
    w.finish({"built_at": built, "corpus_versions": sources_line})
    os.replace(tmp, out)
    report = {"built_at": built, "totals": totals, "works_by_collection": by_top,
              "passages_by_source": w.counts, "links": links, "seconds": timings, "errors": errors,
              "notes": __import__("db").NOTES}
    Path(a.report).write_text(json.dumps(report, indent=1, ensure_ascii=False))
    print(json.dumps(report, indent=1, ensure_ascii=False))
    print(f"wrote {out} ({out.stat().st_size / 1e6:.1f} MB)")


if __name__ == "__main__":
    main()
