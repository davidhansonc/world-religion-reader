"""Latter-day Saint scriptures from bcbooks/scriptures-json: Book of Mormon, Doctrine and Covenants, Pearl of Great Price."""
from __future__ import annotations

import json
from pathlib import Path

from db import ORIGINAL, Writer

TOP = "Latter-day Saints"
LICENSE = "Public domain (text of the 2013 edition, without copyrighted introductions)"
SOURCE = "github.com/bcbooks/scriptures-json"


def _version(w, work):
    return w.version(work, "en", "English (original)", "en", ORIGINAL, license=LICENSE, source=SOURCE)


def _slug(name: str) -> str:
    return "".join(c if c.isalnum() else "-" for c in name.lower()).strip("-")


def load(w: Writer, corpora: Path):
    d = corpora / "lds"
    w.group((TOP,), info={TOP: "Scriptures of the Church of Jesus Christ of Latter-day Saints (the standard works besides the Bible)."})

    bom = json.loads((d / "book-of-mormon.json").read_text())
    gid = w.group((TOP, "Book of Mormon"))
    for b in bom["books"]:
        work = w.work(gid, f"bom.{_slug(b['book'])}", b["book"], info=b.get("full_title"), citation="chapter.verse")
        vid = _version(w, work)
        for c in b["chapters"]:
            ch = str(c["chapter"])
            for v in c["verses"]:
                w.passage(work, vid, ch, f"Chapter {ch}", str(v["verse"]), v["text"], "lds")

    dc = json.loads((d / "doctrine-and-covenants.json").read_text())
    gid = w.group((TOP, "Doctrine and Covenants"))
    work = w.work(gid, "dc", "Doctrine and Covenants", info=dc.get("subtitle"), citation="section.verse")
    vid = _version(w, work)
    for s in dc["sections"]:
        sec = str(s["section"])
        for v in s["verses"]:
            w.passage(work, vid, sec, f"Section {sec}", str(v["verse"]), v["text"], "lds")

    pgp = json.loads((d / "pearl-of-great-price.json").read_text())
    gid = w.group((TOP, "Pearl of Great Price"))
    for b in pgp["books"]:
        work = w.work(gid, f"pgp.{_slug(b['book'])}", b["book"], info=b.get("full_title"), citation="chapter.verse")
        vid = _version(w, work)
        for c in b["chapters"]:
            ch = str(c["chapter"])
            for v in c["verses"]:
                w.passage(work, vid, ch, f"Chapter {ch}", str(v["verse"]), v["text"], "lds")
