#!/usr/bin/env python3
"""
Compare a new build_report.json with the previous release's, and fail if the
library shrank suspiciously (a sign of a broken download or a parser bug).

Usage: python check_report.py PREVIOUS.json NEW.json [--max-drop 0.03]
Exits 0 if OK (or there is no previous report), 1 if counts dropped too far.
"""
import argparse
import json
import sys
from pathlib import Path


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("previous", type=Path)
    ap.add_argument("new", type=Path)
    ap.add_argument("--max-drop", type=float, default=0.03, help="allowed fractional drop per count")
    args = ap.parse_args(argv)

    new = json.loads(args.new.read_text(encoding="utf-8"))
    if not args.previous.exists():
        print("No previous report; skipping comparison.")
        return 0
    old = json.loads(args.previous.read_text(encoding="utf-8"))

    ok = True
    for key in ("works", "versions", "passages"):
        a, b = old.get("totals", {}).get(key, 0), new.get("totals", {}).get(key, 0)
        change = (b - a) / a if a else 0.0
        flag = ""
        if change < -args.max_drop:
            flag, ok = "  <-- dropped too much", False
        print(f"{key:9} {a:>9} -> {b:>9}  ({change:+.1%}){flag}")
    for name in sorted(set(old.get("works_by_collection", {})) | set(new.get("works_by_collection", {}))):
        a, b = old.get("works_by_collection", {}).get(name, 0), new.get("works_by_collection", {}).get(name, 0)
        print(f"  {name}: {a} -> {b}")
    if not ok:
        print("Library shrank by more than the allowed amount; not publishing.")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
