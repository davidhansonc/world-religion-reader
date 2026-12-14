"""The Avesta from avesta.org (Joseph H. Peterson's Avesta archive): the Avestan text in transliteration
(Geldner's edition, 1886-96) beside the English of the Sacred Books of the East (Darmesteter, Mills;
public domain): Yasna (with the Gathas), Visperad, Vendidad and the Yashts.

Avestan pages: <h3> chapter headings, then <dt> verse numbers with <dd> text.
English pages: headings with the chapter number, then numbered paragraphs ("1. ..."), as <p> or <dt>/<dd>.
What was parsed is written to the build report (notes.avesta)."""
from __future__ import annotations

import re

import lxml.html

import db
import net
from db import ENGLISH, ORIGINAL, Writer

TOP = "Zoroastrianism"
BASE = "https://avesta.org/"
LICENSE_AV = "Geldner's edition (public domain); digital edition by Joseph H. Peterson, avesta.org"
LICENSE_EN = "Public domain (Sacred Books of the East); digital edition by Joseph H. Peterson, avesta.org"

YASNA_PARTS = ["y0to8", "y9to11", "y12", "y13to27", "y28to34", "y35to42", "y43to46", "y47to50", "y51", "y52", "y53", "y54to72"]

# work key -> (title, info, chapter word, [(avestan page, english page, fixed chapter or None)])
WORKS = [
    ("yasna", "Yasna", "The main liturgy, in 72 chapters (hās); chapters 28-34 and 43-53 are the Gathas of Zarathushtra. "
     "English: L. H. Mills (SBE 31).", "Yasna",
     # the per-part English pages moved into one page, yasna.htm (with anchors per chapter)
     [(None, "yasna/yasna.htm", None)] + [(f"yasna/{p}.htm", "auto", None) for p in YASNA_PARTS]),
    ("visperad", "Visperad", "Additions to the Yasna liturgy. English: L. H. Mills (SBE 31).", "Visperad",
     [("visperad/visperad.htm", "visperad/vrsbe.htm", None)]),
    ("vendidad", "Vendidad", "The law against the demons, in 22 chapters (fargards). English: J. Darmesteter (SBE 4).", "Fargard",
     [("vendidad/vd.htm", None, None)] + [(None, f"vendidad/vd{n}sbe.htm", n) for n in range(1, 23)]),
    ("yashts", "Yashts", "Hymns to the divinities (yazatas). English: J. Darmesteter (SBE 23).", "Yasht",
     [(f"ka/yt{n}.htm", f"ka/yt{n}sbe.htm", n) for n in range(5, 25)]),
]

_INT = re.compile(r"(\d+)")
_NUM = re.compile(r"^\s*\(?(\d{1,3})\)?\s*[.)]\s*(.+)$", re.S)


def _first_int(s: str) -> int | None:
    m = _INT.search(s)
    return int(m.group(1)) if m else None


def _doc(path: str):
    html = net.fetch(BASE + path, delay=1.0)
    if not html:
        return None
    doc = lxml.html.fromstring(html)
    for bad in doc.xpath("//script|//style"):
        bad.drop_tree()
    return doc


def _text(el) -> str:
    return " ".join(el.text_content().split())


def parse_avestan(doc, fixed: int | None):
    """-> [(chapter, verse, text)] from <h3> headings and <dt>/<dd> pairs."""
    out = []
    chapter = fixed
    verse = None
    for el in doc.iter("h2", "h3", "h4", "dt", "dd"):
        t = _text(el)
        if not t:
            continue
        if el.tag in ("h2", "h3", "h4"):
            n = _first_int(t)
            if fixed is None and n is not None:
                chapter = n
                verse = None
            continue
        if el.tag == "dt":
            n = _first_int(t)
            if n is not None:
                verse = str(n)
            continue
        if chapter is None or verse is None:
            continue
        if out and out[-1][0] == chapter and out[-1][1] == verse:
            out[-1] = (chapter, verse, out[-1][2] + " " + t)
        else:
            out.append((chapter, verse, t))
    return out


def _lines(doc) -> list[str]:
    """The page as lines of text, without footnotes (cells of class NOTE) or footnote marks (<sup>);
    headings come as lines starting with '@@H@@'."""
    for bad in doc.xpath("//*[contains(translate(@class,'NOTE','note'),'note')]|//sup"):
        bad.drop_tree()
    for h in doc.iter("h1", "h2", "h3", "h4"):
        h.text = "\n@@H@@ " + (h.text or "")
        h.tail = "\n" + (h.tail or "")
    for el in doc.iter("p", "br", "td", "tr", "dt", "dd", "li", "div", "table", "center"):
        el.tail = "\n" + (el.tail or "")
        el.text = "\n" + (el.text or "")
    text = "".join(doc.body.itertext() if doc.body is not None else doc.itertext())
    out = []
    for line in text.split("\n"):
        line = " ".join(line.split())
        if line:
            out.append(line)
    return out


_VERSE = re.compile(r"^(\d{1,3})\s*\.\s*(.*)$")


def parse_english(doc, fixed: int | None, word: str):
    """-> [(chapter, verse, text)] from headings naming the chapter and numbered paragraphs."""
    out: list = []
    chapter = fixed
    verse = None
    head = re.compile(rf"\b(?:{word}|chapter|ha|hā)\s*\.?\s*(\d+)", re.I)
    for line in _lines(doc):
        if line.startswith("@@H@@"):
            t = line[5:].strip()
            if fixed is None:
                m = head.search(t) or re.match(r"^\s*(\d+)\b", t)
                if m and int(m.group(1)) != chapter:
                    chapter = int(m.group(1))
                    verse = None
            continue
        m = _VERSE.match(line)
        if m and chapter is not None and (verse is None or int(m.group(1)) > int(verse)):
            verse = m.group(1)
            out.append((chapter, verse, m.group(2)))
        elif chapter is not None and verse is not None and out and out[-1][:2] == (chapter, verse):
            out[-1] = (chapter, verse, (out[-1][2] + " " + line).strip())
    return [r for r in out if r[2]]


def _english_link(doc) -> str | None:
    for a in doc.iter("a"):
        if _text(a).lower() == "english" and a.get("href"):
            return a.get("href")
    return None


def _raw_sample(path: str) -> str:
    html = net.fetch(BASE + path, delay=1.0)
    if not html:
        return "missing"
    t = html.decode("latin-1")
    m = re.search(r">\s*1\.\s", t)
    i = m.start() if m else len(t) // 3
    return t[max(0, i - 600): i + 2400]


def _links(path: str) -> list[str]:
    d = _doc(path)
    if d is None:
        return ["missing"]
    return [f"{a.get('href')} | {_text(a)[:40]}" for a in d.iter("a")][:40]


def load(w: Writer, limit: int | None = None):
    notes = db.NOTES.setdefault("avesta", {})
    gid = w.group((TOP,), info={TOP: "The Avesta in transliteration, with the English of the Sacred Books of the East."})
    for key, title, info, word, pages in WORKS:
        work = w.work(gid, f"avesta.{key}", title, info=info, citation=f"{word.lower()}.verse")
        stats: dict = {"avestan": 0, "english": 0, "missing": []}
        rows_av: list = []
        rows_en: list = []
        for a_path, e_path, fixed in pages:
            if a_path:
                d = _doc(a_path)
                if d is None:
                    stats["missing"].append(a_path)
                    e_path = None if e_path == "auto" else e_path
                else:
                    rows_av += parse_avestan(d, fixed)
                    if e_path == "auto":
                        href = _english_link(d)
                        e_path = a_path.rsplit("/", 1)[0] + "/" + href if href and "/" not in href else None
            if e_path:
                d = _doc(e_path)
                if d is None:
                    stats["missing"].append(e_path)
                else:
                    r = parse_english(d, fixed, word)
                    if not r:
                        stats["missing"].append(e_path + " (no verses)")
                        if len(stats.setdefault("unparsed", {})) < 3:
                            d2 = _doc(e_path)
                            stats["unparsed"][e_path] = _raw_sample(e_path)
                    rows_en += r
            if limit and len(rows_av) + len(rows_en) > limit * 50:
                break
        if rows_av:
            av = w.version(work, "av", "Avestan · transliteration (Geldner)", "ae", ORIGINAL,
                           license=LICENSE_AV, source="avesta.org")
            for ch, v, t in rows_av:
                w.passage(work, av, str(ch), f"{word} {ch}", v, t, "avesta")
        seen: set = set()
        rows_en = [r for r in rows_en if (r[0], r[1]) not in seen and not seen.add((r[0], r[1]))]
        rows_en.sort(key=lambda r: (r[0], int(r[1])))
        if rows_en:
            en = w.version(work, "en", "English · Sacred Books of the East", "en", ENGLISH,
                           license=LICENSE_EN, source="avesta.org")
            for ch, v, t in rows_en:
                w.passage(work, en, str(ch), f"{word} {ch}", v, t, "avesta")
        stats["avestan"], stats["english"] = len(rows_av), len(rows_en)
        stats["chapters_avestan"] = sorted({r[0] for r in rows_av})
        stats["chapters_english"] = sorted({r[0] for r in rows_en})
        stats["sample_en"] = [r[:2] + (r[2][:100],) for r in rows_en[:4]]
        notes[key] = stats
