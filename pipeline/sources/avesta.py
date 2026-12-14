"""Zoroastrian scriptures from avesta.org (Joseph H. Peterson's Avesta archive): the English of the Sacred
Books of the East (Darmesteter, Mills; public domain) and, where the site has it, the Avestan text in
transliteration (Geldner's edition).

The site has no machine-readable layout, so the parser is generic: every page linked from the index whose
link text names a part of the Avesta becomes a book; headings start chapters and numbered paragraphs
("1. ...") become passages. What it found is written to the build report (notes.avesta)."""
from __future__ import annotations

import re
from urllib.parse import urljoin

import lxml.html

import db
import net
from db import ENGLISH, ORIGINAL, Writer

TOP = "Zoroastrianism"
BASE = "https://avesta.org/"
INDEXES = ["https://avesta.org/avesta.html", "https://avesta.org/"]
LICENSE_EN = "Public domain (Sacred Books of the East); digital edition avesta.org"
LICENSE_AV = "Geldner's edition (public domain); digital edition avesta.org"

# Parts of the Avesta, by words in a link's text or URL -> (work key, title, sort)
PARTS = [
    (("yasna",), "yasna", "Yasna", 1),
    (("gatha",), "gathas", "Gathas (Yasna 28-53)", 0),
    (("visperad", "vispered", "visparad"), "visperad", "Visperad", 2),
    (("vendidad", "videvdad", "vidēvdād"), "vendidad", "Vendidad", 3),
    (("yasht", "yast"), "yashts", "Yashts", 4),
    (("nyaish", "niyayesh", "gah", "siroza", "afrinagan", "khorda"), "khorda", "Khorda Avesta", 5),
    (("hadokht", "aogemadaeca", "nirangistan", "fragment", "vishtasp"), "fragments", "Fragments and minor texts", 6),
    (("bundahishn", "bundahis"), "bundahishn", "Bundahishn", 7),
    (("denkard", "dinkard"), "denkard", "Denkard", 8),
    (("dadestan", "dadistan", "menog", "mainyo", "shayast", "zadspram", "arda", "pahlavi"), "pahlavi", "Pahlavi texts", 9),
]


def _part(text: str):
    t = text.lower()
    for words, key, title, sort in PARTS:
        if any(w in t for w in words):
            return key, title, sort
    return None


def _is_avestan(text: str, href: str) -> bool:
    t = (text + " " + href).lower()
    return "avestan" in t or "translit" in t or "/ytext" in t or "geldner" in t


def _pages(index_html: bytes, url: str):
    doc = lxml.html.fromstring(index_html)
    seen = set()
    for a in doc.iter("a"):
        href = a.get("href") or ""
        text = " ".join(a.text_content().split())
        if not href or href.startswith(("mailto:", "#")) or not href.split("#")[0].endswith((".htm", ".html")):
            continue
        full = urljoin(url, href.split("#")[0])
        if not full.startswith(BASE) or full in seen:
            continue
        part = _part(text + " " + href)
        if not part:
            continue
        seen.add(full)
        yield full, text, part, _is_avestan(text, href)


_NUM = re.compile(r"^\s*(\d{1,3}[a-z]?)\s*[.)]\s+(.*)$", re.S)
_HEAD = re.compile(r"^(?:yasna|yasht|yast|fargard|chapter|ha|karde|kardah|section|part|visperad|nyaish|gah|afrinagan|hymn)\b[\s.]*([0-9ivxlc]+)?", re.I)


def _sections(html: bytes):
    """Yield (chapter label, verse number, text) from a page."""
    doc = lxml.html.fromstring(html)
    for bad in doc.xpath("//script|//style|//nav"):
        bad.drop_tree()
    chapter = None
    n_auto = 0
    for el in doc.iter("h1", "h2", "h3", "h4", "p", "dd", "li", "blockquote"):
        text = " ".join(el.text_content().split())
        if not text:
            continue
        if el.tag in ("h1", "h2", "h3", "h4"):
            chapter = text[:80]
            n_auto = 0
            continue
        m = _NUM.match(text)
        if m:
            yield chapter, m.group(1), m.group(2).strip()
        elif _HEAD.match(text) and len(text) < 80:
            chapter = text
            n_auto = 0
        elif chapter is not None and len(text) > 30:
            n_auto += 1
            yield chapter, f"p{n_auto}", text


def _structure(html: bytes, n: int = 30) -> list[str]:
    """The first block elements of a page as tag:text, for the build report."""
    doc = lxml.html.fromstring(html)
    out = []
    for el in doc.iter("h1", "h2", "h3", "h4", "p", "dd", "dt", "li", "blockquote", "pre", "td", "div", "br"):
        t = " ".join((el.text_content() if el.tag != "br" else (el.tail or "")).split())
        if t:
            out.append(f"{el.tag}:{t[:70]}")
        if len(out) >= n:
            break
    return out


def survey(index_html: bytes, index_url: str):
    """Section indexes linked from the main index, with their links and page structures (build report)."""
    doc = lxml.html.fromstring(index_html)
    sections = []
    for a in doc.iter("a"):
        href = (a.get("href") or "").split("#")[0]
        if href.endswith("index.html") or href.endswith("/"):
            full = urljoin(index_url, href)
            if full.startswith(BASE) and full != index_url and full not in sections:
                sections.append(full)
    out = {}
    for s in sections[:30]:
        html = net.fetch(s, delay=1.0)
        if not html:
            continue
        d = lxml.html.fromstring(html)
        links = []
        for a in d.iter("a"):
            href = (a.get("href") or "").split("#")[0]
            if href and href.endswith((".htm", ".html")):
                links.append(f"{href} | {' '.join(a.text_content().split())[:50]}")
        pages = {}
        for l in links[:40]:
            full = urljoin(s, l.split(" | ")[0])
            if not full.startswith(s.rsplit("/", 1)[0] + "/"):
                continue
            h = net.fetch(full, delay=1.0)
            if h:
                pages[full] = _structure(h, 18)
            if len(pages) >= 6:
                break
        out[s] = {"links": links[:120], "pages": pages}
    return out


def load(w: Writer, limit: int | None = None):
    notes = db.NOTES.setdefault("avesta", {"pages": [], "index": None})
    index = None
    for url in INDEXES:
        html = net.fetch(url, delay=1.0)
        if html:
            index = (url, html)
            break
    if not index:
        notes["index"] = "unreachable"
        return
    notes["index"] = index[0]
    try:
        notes["survey"] = survey(index[1], index[0])
    except Exception as e:  # noqa: BLE001
        notes["survey"] = str(e)
    pages = list(_pages(index[1], index[0]))
    gid_top = w.group((TOP,), info={TOP: "The Avesta and the Pahlavi books of the Zoroastrian tradition."})
    works = {}
    count = 0
    for url, text, (key, title, _), avestan in pages:
        html = net.fetch(url, delay=1.0)
        if not html:
            continue
        rows = list(_sections(html))
        notes["pages"].append({"url": url, "link": text[:80], "avestan": avestan, "rows": len(rows),
                               "sample": [r[:2] + (r[2][:120],) for r in rows[:3]]})
        if len(rows) < 2:
            continue
        if key not in works:
            work = w.work(gid_top, f"avesta.{key}", title, citation="chapter.paragraph")
            works[key] = work
        work = works[key]
        vkey, label, lang, kind, lic = (("av", "Avestan · transliteration", "ae", ORIGINAL, LICENSE_AV) if avestan
                                        else ("en", "English · Sacred Books of the East", "en", ENGLISH, LICENSE_EN))
        vid = w.version(work, vkey, label, lang, kind, license=lic, source=url.rsplit("/", 1)[0] + "/")
        page_label = re.sub(r"\s+", " ", text)[:60] or url.rsplit("/", 1)[-1]
        for chapter, n, t in rows:
            ch = chapter or page_label
            book_ref = re.sub(r"[^0-9a-z]+", "-", ch.lower()).strip("-")[:40] or "text"
            w.passage(work, vid, book_ref, ch, n, t, "avesta")
        count += 1
        if limit and count >= limit:
            break
