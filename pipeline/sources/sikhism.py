"""Sikh scriptures from the Shabad OS database (github.com/shabados/shabados, MIT): Guru Granth Sahib,
Dasam Granth, Vaaran and Kabit of Bhai Gurdas, the writings of Bhai Nand Lal and others, in Gurmukhi
with the English translations the database carries.

Each source is a work, each of its sections (rāgs, banīs) a book, and each line group (shabad, paurī,
stanza) a passage."""
from __future__ import annotations

import re
import tomllib
from pathlib import Path

from db import ENGLISH, ORIGINAL, Writer

TOP = "Sikhism"
SOURCE = "github.com/shabados/shabados (Shabad OS database)"
LICENSE = "Shabad OS database (MIT); translations as published by their translators"

# source id -> (work key, title)
SOURCES = [
    ("SGGS", "sggs", "Guru Granth Sahib"),
    ("SDGR", "dasam", "Dasam Granth"),
    ("SRBL", "sarbloh", "Sarbloh Granth"),
    ("VBGJ", "vaaran", "Vaaran Bhai Gurdas"),
    ("KSBG", "kabit", "Kabit Savaiye Bhai Gurdas"),
    ("GZNL", "nandlal.ghazals", "Bhai Nand Lal · Divan-e-Goya and other poems"),
    ("JBNL", "nandlal.jot", "Bhai Nand Lal · Jot Bigas"),
    ("ZNNL", "nandlal.zindagi", "Bhai Nand Lal · Zindagi Nama"),
    ("GJNL", "nandlal.ganj", "Bhai Nand Lal · Ganj Nama"),
    ("ARDS", "ardas", "Ardas"),
]


def _toml(path: Path) -> dict:
    return tomllib.loads(path.read_text(encoding="utf-8"))


def _clean(t: str) -> str:
    # The database marks pauses (vishraams) with . , ; in the Gurmukhi; readers do not show them.
    return re.sub(r"(?<=\S)[.,;](?=\s|$)", "", t).strip()


def load(w: Writer, corpora: Path, limit: int | None = None):
    c = corpora / "shabados/database/collections"
    assets = {}
    for f in (c / "assets").glob("*.toml"):
        a = _toml(f)
        name = a.get("name", {}).get("en", f.stem)
        authors = a.get("reference", {}).get("authors") or []
        who = ", ".join(" ".join(x for x in (p.get("first"), p.get("last")) if x) for p in authors)
        assets[f.stem] = f"{who} · {name}" if who else name
    gid = w.group((TOP,), info={TOP: "Sikh scripture in Gurmukhi, with English translations."})
    for sid, wkey, title in SOURCES:
        sf = c / "sources" / f"{sid}.toml"
        if not sf.exists():
            continue
        src = _toml(sf)
        native = src.get("name", {}).get("Guru")
        work = w.work(gid, f"sikh.{wkey}", title, title_native=native, citation="section · shabad")
        orig = w.version(work, "gurmukhi", "Gurmukhi", "pa", ORIGINAL, license=LICENSE, source=SOURCE)
        eng: dict[str, int] = {}
        for si, sec_id in enumerate(src.get("sections", []), 1):
            secf = c / "sections" / f"{sec_id}.toml"
            if not secf.exists():
                continue
            sec = _toml(secf)
            sname = sec.get("name", {}).get("Latn") or sec.get("name", {}).get("en") or f"Section {si}"
            sname = sname[:1].upper() + sname[1:]
            book = str(si)
            for gi, lg_id in enumerate(sec.get("lineGroups", []), 1):
                lgf = c / "line-groups" / lg_id[0] / f"{lg_id}.toml"
                if not lgf.exists():
                    continue
                lg = _toml(lgf)
                gur: list[str] = []
                tr: dict[str, list[str]] = {}
                page = None
                for line_id in lg.get("lines", []):
                    lf = c / "lines" / line_id[0] / line_id[:2] / f"{line_id}.toml"
                    if not lf.exists():
                        continue
                    for x in _toml(lf).get("content", []):
                        if x["type"] == "primary":
                            gur.append(_clean(x["data"]))
                            page = page or x.get("page")
                        elif x["type"] == "translation" and x.get("language") == "en":
                            for a in x.get("assets", []):
                                tr.setdefault(a, []).append(x["data"].strip())
                if not gur:
                    continue
                label = sname
                ref = str(gi)
                w.passage(work, orig, book, label, ref, "\n".join(gur), "sikhism")
                for a, lines in tr.items():
                    if a not in eng:
                        eng[a] = w.version(work, f"en.{a.lower()}", f"English · {assets.get(a, a)}", "en", ENGLISH,
                                           license=LICENSE, source=SOURCE)
                    w.passage(work, eng[a], book, label, ref, " ".join(lines), "sikhism")
            if limit and si >= limit:
                break
