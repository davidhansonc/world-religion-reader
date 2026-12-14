#!/usr/bin/env python3
"""
Build lexicon.db, the open lexicons the app's Reference screen looks words up in.

    bash pipeline/fetch_lexica.sh
    python pipeline/build_lexicon.py --out dist/lexicon.db

Schema (lexicon_schema 1):
    lexicons(id, key, name, languages, license, source, info, entries, ord)
        languages: space-separated codes as in wrr.db (ar sa pi lzh zh grc ...)
    entries(id, lexicon_id, headword, gloss, body)
        body: the entry as light HTML (<b>, <i>, <br> only; everything else escaped)
    forms(key, entry_id)
        key: fold(word) for the headword and, where the lexicon lists them, attested forms.
        fold() must match Lexicon.fold() in the app: NFD, drop marks, lowercase, Hebrew final
        letters to medial, final sigma to sigma, subscript digits to digits, Arabic alef wasla to alef and
        alef maqsura / Persian yeh to yeh, Persian kaf to kaf, tatweel and small waw/yeh dropped, keep letters and digits.
    meta(key, value)
"""
from __future__ import annotations

import argparse
import csv
import datetime as dt
import html
import json
import re
import sqlite3
import sys
import unicodedata
import zipfile
from collections import defaultdict
from pathlib import Path

from lxml import etree

HERE = Path(__file__).resolve().parent
SCHEMA_VERSION = 1

FINALS = str.maketrans({"ך": "כ", "ם": "מ", "ן": "נ", "ף": "פ", "ץ": "צ", "ς": "σ", "ٱ": "ا", "ى": "ي",
                        "ی": "ي", "ک": "ك", "ـ": None, "ۥ": None, "ۦ": None})
SUBDIGITS = str.maketrans("₀₁₂₃₄₅₆₇₈₉ₓ", "0123456789x")


def fold(s: str) -> str:
    s = unicodedata.normalize("NFD", s or "").translate(SUBDIGITS).lower().translate(FINALS)
    return "".join(c for c in s if unicodedata.category(c)[0] == "L" or unicodedata.category(c) == "Nd")


def esc(s: str) -> str:
    return html.escape(s or "", quote=False)


def squash(s: str) -> str:
    return re.sub(r"[ \t\r\n]+", " ", s or "").strip()


# ---------------------------------------------------------------- Beta Code (Perseus Greek)

_BETA_LETTERS = {
    "a": "α", "b": "β", "g": "γ", "d": "δ", "e": "ε", "z": "ζ", "h": "η", "q": "θ", "i": "ι", "k": "κ",
    "l": "λ", "m": "μ", "n": "ν", "c": "ξ", "o": "ο", "p": "π", "r": "ρ", "s": "σ", "t": "τ", "u": "υ",
    "f": "φ", "x": "χ", "y": "ψ", "w": "ω", "v": "ϝ",
}
_BETA_MARKS = {")": "̓", "(": "̔", "/": "́", "\\": "̀", "=": "͂", "+": "̈", "|": "ͅ"}
_BETA_PUNCT = {":": "·", ";": ";", "'": "’", "-": "-", "_": "—", "#": "ʹ"}


def beta(s: str) -> str:
    """Perseus Beta Code (lowercase letters, *capitals, diacritics after the letter or after * for capitals)."""
    out: list[str] = []
    i, n = 0, len(s)
    while i < n:
        ch = s[i]
        lo = ch.lower()
        if ch == "*":                       # capital: *)/a -> Ἄ (marks come before the letter)
            j = i + 1
            marks = ""
            while j < n and s[j] in _BETA_MARKS:
                marks += _BETA_MARKS[s[j]]
                j += 1
            if j < n and s[j].lower() in _BETA_LETTERS:
                out.append(_BETA_LETTERS[s[j].lower()].upper() + marks)
                i = j + 1
                continue
            i += 1
            continue
        if lo in _BETA_LETTERS:
            letter = _BETA_LETTERS[lo]
            j = i + 1
            marks = ""
            while j < n and s[j] in _BETA_MARKS:
                marks += _BETA_MARKS[s[j]]
                j += 1
            if lo == "s":
                if j < n and s[j] in "123":
                    letter = "σ" if s[j] == "1" else "ς" if s[j] == "2" else "ϲ"
                    j += 1
                elif j >= n or not (s[j].isalpha() or s[j] in "*"):
                    letter = "ς"
            out.append(letter + marks)
            i = j
            continue
        if ch in _BETA_MARKS:               # stray mark
            out.append(_BETA_MARKS[ch])
        elif ch in _BETA_PUNCT:
            out.append(_BETA_PUNCT[ch])
        elif ch in "^":
            pass
        else:
            out.append(ch)
        i += 1
    return unicodedata.normalize("NFC", "".join(out))


# ---------------------------------------------------------------- XML to light HTML

def local(tag) -> str:
    return tag.rsplit("}", 1)[-1] if isinstance(tag, str) else ""


def render(el, rules: dict, greek_beta: bool = False, in_greek: bool = False) -> str:
    """rules: tag -> 'b' | 'i' | 'skip' | 'br' (line break before) | 'brb' (line break, bold number n=) | 'text'."""
    tag = local(el.tag)
    rule = rules.get(tag, "text")
    if rule == "skip":
        return esc(el.tail or "") if False else ""
    lang = el.get("lang") or el.get("{http://www.w3.org/XML/1998/namespace}lang") or ""
    g = in_greek or (greek_beta and lang in ("greek", "grc"))
    conv = beta if g else (lambda t: t)
    parts = [esc(conv(el.text or ""))]
    for ch in el:
        if not isinstance(ch.tag, str):          # comment / PI
            parts.append(esc(conv(ch.tail or "")))
            continue
        parts.append(render(ch, rules, greek_beta, g))
        parts.append(esc(conv(ch.tail or "")))
    inner = "".join(parts)
    if rule == "b":
        return f"<b>{inner}</b>" if inner.strip() else inner
    if rule == "i":
        return f"<i>{inner}</i>" if inner.strip() else inner
    if rule == "br":
        return "<br>" + inner
    if rule == "brb":
        n = (el.get("n") or "").rstrip(".")
        return "<br>" + (f"<b>{esc(n)}.</b> " if n and n != "0" else "") + inner
    return inner


def tidy(h: str) -> str:
    h = re.sub(r"[ \t\r\n]+", " ", h)
    h = re.sub(r"\s*<br>\s*", "<br>", h)
    h = re.sub(r"(<br>){2,}", "<br>", h)
    h = re.sub(r"^(<br>)+|(<br>)+$", "", h.strip())
    return h.strip()


def plain(el) -> str:
    return squash("".join(el.itertext())) if el is not None else ""


# ---------------------------------------------------------------- writer

class LexWriter:
    def __init__(self, path: Path):
        self.con = sqlite3.connect(path)
        self.con.executescript("""
            PRAGMA journal_mode=OFF; PRAGMA synchronous=OFF;
            CREATE TABLE lexicons (id INTEGER PRIMARY KEY, key TEXT NOT NULL UNIQUE, name TEXT NOT NULL,
                languages TEXT NOT NULL, license TEXT NOT NULL, source TEXT, info TEXT,
                entries INTEGER NOT NULL DEFAULT 0, ord INTEGER NOT NULL);
            CREATE TABLE entries (id INTEGER PRIMARY KEY, lexicon_id INTEGER NOT NULL, headword TEXT NOT NULL,
                gloss TEXT, body TEXT NOT NULL);
            CREATE TABLE forms (key TEXT NOT NULL, entry_id INTEGER NOT NULL);
            CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
        """)
        self.counts: dict[str, int] = {}
        self.keys: dict[int, str] = {}

    def lexicon(self, key, name, languages, license, source, info=None) -> int:
        ord_ = self.con.execute("SELECT COUNT(*) FROM lexicons").fetchone()[0]
        cur = self.con.execute(
            "INSERT INTO lexicons (key, name, languages, license, source, info, ord) VALUES (?,?,?,?,?,?,?)",
            (key, name, languages, license, source, info, ord_))
        self.counts[key] = 0
        self.keys[cur.lastrowid] = key
        return cur.lastrowid

    def entry(self, lex_id: int, headword: str, gloss: str | None, body: str, forms=()) -> int | None:
        headword = squash(headword)
        body = tidy(body)
        if not headword or not body:
            return None
        cur = self.con.execute("INSERT INTO entries (lexicon_id, headword, gloss, body) VALUES (?,?,?,?)",
                               (lex_id, headword, squash(gloss or "")[:200] or None, body))
        eid = cur.lastrowid
        keys = {fold(headword)}
        for f in forms:
            keys.add(fold(f))
        keys.discard("")
        self.con.executemany("INSERT INTO forms (key, entry_id) VALUES (?,?)", [(k, eid) for k in keys])
        self.counts[self.keys[lex_id]] += 1
        return eid

    def add_forms(self, eid: int, forms):
        keys = {fold(f) for f in forms} - {""}
        self.con.executemany("INSERT INTO forms (key, entry_id) VALUES (?,?)", [(k, eid) for k in keys])

    def finish(self, meta: dict):
        for key, n in self.counts.items():
            self.con.execute("UPDATE lexicons SET entries = ? WHERE key = ?", (n, key))
        self.con.executescript("""
            CREATE INDEX forms_key ON forms(key);
            CREATE INDEX entries_lexicon ON entries(lexicon_id);
        """)
        meta = {"lexicon_schema": str(SCHEMA_VERSION), **meta}
        self.con.executemany("INSERT INTO meta VALUES (?,?)", list(meta.items()))
        self.con.commit()
        self.con.execute("VACUUM")
        self.con.close()


# ---------------------------------------------------------------- Greek (for Koine translations)

def load_abbott_smith(w: LexWriter, root: Path):
    f = root / "abbott-smith" / "abbott-smith.tei.xml"
    if not f.exists():
        return print("  missing Abbott-Smith")
    lid = w.lexicon("abbott-smith", "Abbott-Smith, A Manual Greek Lexicon of the New Testament", "grc",
                    "Public domain (1922), including the digital edition.",
                    "github.com/translatable-exegetical-tools/Abbott-Smith",
                    "New Testament Greek, with the Hebrew words each renders in the Septuagint.")
    rules = {"orth": "b", "gloss": "i", "emph": "i", "sense": "brb", "note": "skip", "etym": "br", "form": "text"}
    for _, e in etree.iterparse(str(f), recover=True, huge_tree=True):
        if local(e.tag) != "entry":
            continue
        o = next((x for x in e.iter() if local(x.tag) == "orth"), None)
        head = plain(o) if o is not None else (e.get("n") or "").split("|")[0]
        g = next((x for x in e.iter() if local(x.tag) == "gloss"), None)
        w.entry(lid, head, plain(g), render(e, rules))
        e.clear()


def load_dodson(w: LexWriter, root: Path):
    f = root / "dodson" / "dodson.xml"
    if not f.exists():
        return print("  missing Dodson")
    lid = w.lexicon("dodson", "Dodson, Greek Lexicon of the New Testament", "grc",
                    "Public domain.", "github.com/biblicalhumanities/Dodson-Greek-Lexicon")
    for e in etree.parse(str(f)).iter():
        if local(e.tag) != "entry":
            continue
        o = next((x for x in e if local(x.tag) == "orth"), None)
        defs = {x.get("role"): plain(x) for x in e if local(x.tag) == "def"}
        if o is None:
            continue
        orth = plain(o)
        w.entry(lid, orth, defs.get("brief"), f"<b>{esc(orth)}</b>: {esc(defs.get('full') or defs.get('brief') or '')}",
                forms=[orth.split(",")[0]])


# ---------------------------------------------------------------- light HTML from simple HTML

_KEEP = re.compile(r"<\s*(/?)\s*(b|strong|i|em|dfn|br|p|dt|dd|li|div)\b[^>]*>", re.I)


def light(h: str) -> str:
    """HTML fragment -> light HTML: <b>/<i>/<br> kept (strong, dfn -> b; em -> i; p, dt, dd, li, div -> br),
    other tags dropped, text escaped."""
    out: list[str] = []
    pos = 0
    for m in _KEEP.finditer(h or ""):
        out.append(esc(html.unescape(re.sub(r"<[^>]*>", "", h[pos:m.start()]))))
        close, tag = m.group(1), m.group(2).lower()
        if tag in ("b", "strong", "dfn"):
            out.append(f"<{close}b>")
        elif tag in ("i", "em"):
            out.append(f"<{close}i>")
        elif not close:
            out.append("<br>")
        pos = m.end()
    out.append(esc(html.unescape(re.sub(r"<[^>]*>", "", (h or "")[pos:]))))
    s = "".join(out)
    s = re.sub(r"<b>\s*</b>|<i>\s*</i>", "", s)
    return s


def strip_tags(h: str) -> str:
    return squash(html.unescape(re.sub(r"<[^>]*>", " ", h or "")))


def _as_list(v) -> list:
    if v is None:
        return []
    return v if isinstance(v, list) else [v]


# ---------------------------------------------------------------- Pali (SuttaCentral sc-data)

SC_DICT = "sc-data/dictionaries"


def load_pali(w: LexWriter, root: Path):
    base = root / SC_DICT
    if not base.exists():
        return print("  missing sc-data dictionaries")
    f = base / "simple/en/pli2en_ncped.json"
    if f.exists():
        lid = w.lexicon("ncped", "New Concise Pali-English Dictionary (NCPED)", "pi",
                        "SuttaCentral edition, free to use.", "github.com/suttacentral/sc-data",
                        "SuttaCentral's main Pali dictionary: Buddhadatta's Concise Pali-English Dictionary, "
                        "updated after Cone's Dictionary of Pali.")
        for e in json.load(open(f, encoding="utf-8")):
            head = e.get("entry") or ""
            gram = "; ".join(_as_list(e.get("grammar")))
            defs = _as_list(e.get("definition"))
            xr = ", ".join(_as_list(e.get("xr")))
            body = f"<b>{esc(head)}</b>" + (f" <i>{esc(gram)}</i>" if gram else "")
            body += "<br>" + "<br>".join(light(d) for d in defs)
            if xr:
                body += f"<br><i>See also:</i> {esc(xr)}"
            w.entry(lid, head, strip_tags("; ".join(defs)), body)
    f = base / "simple/en/pli2en_dpd.json"
    if f.exists():
        lid = w.lexicon("dpd", "Digital Pāḷi Dictionary (DPD)", "pi",
                        "CC BY-NC 4.0, Bodhirasa (digitalpalidictionary.github.io).", "github.com/suttacentral/sc-data",
                        "Lists inflected forms as they appear in the texts, each with its dictionary word, "
                        "part of speech, meaning and construction.")
        for e in json.load(open(f, encoding="utf-8")):
            head = e.get("entry") or ""
            defs = _as_list(e.get("definition"))
            w.entry(lid, head, strip_tags(defs[0]) if defs else None,
                    f"<b>{esc(head)}</b><br>" + "<br>".join(light(d) for d in defs))
    for key, fn, name, lic, info in [
        ("pts", "complex/en/pli2en_pts.json", "Pali Text Society Pali-English Dictionary (Rhys Davids & Stede)",
         "Public domain (1921-25); SuttaCentral edition.", "The classic large Pali dictionary."),
        ("dppn", "complex/en/pli2en_dppn.json", "Dictionary of Pali Proper Names (Malalasekera)",
         "SuttaCentral edition (revised), free to use.", "People, places and other proper names in the Pali texts."),
    ]:
        f = base / fn
        if not f.exists():
            print(f"  missing {fn}")
            continue
        lid = w.lexicon(key, name, "pi", lic, "github.com/suttacentral/sc-data", info)
        for e in json.load(open(f, encoding="utf-8")):
            head = e.get("word") or ""
            body = light(e.get("text") or "")
            gloss = strip_tags(re.sub(r"<dt>.*?</dt>", "", e.get("text") or "", flags=re.S))
            w.entry(lid, head, gloss, body)


# ---------------------------------------------------------------- Sanskrit (Cologne, SLP1)

_SLP_V = {"a": ("a", "अ", ""), "A": ("ā", "आ", "ा"), "i": ("i", "इ", "ि"), "I": ("ī", "ई", "ी"),
          "u": ("u", "उ", "ु"), "U": ("ū", "ऊ", "ू"), "f": ("ṛ", "ऋ", "ृ"), "F": ("ṝ", "ॠ", "ॄ"),
          "x": ("ḷ", "ऌ", "ॢ"), "X": ("ḹ", "ॡ", "ॣ"), "e": ("e", "ए", "े"), "E": ("ai", "ऐ", "ै"),
          "o": ("o", "ओ", "ो"), "O": ("au", "औ", "ौ")}
_SLP_C = {"k": ("k", "क"), "K": ("kh", "ख"), "g": ("g", "ग"), "G": ("gh", "घ"), "N": ("ṅ", "ङ"),
          "c": ("c", "च"), "C": ("ch", "छ"), "j": ("j", "ज"), "J": ("jh", "झ"), "Y": ("ñ", "ञ"),
          "w": ("ṭ", "ट"), "W": ("ṭh", "ठ"), "q": ("ḍ", "ड"), "Q": ("ḍh", "ढ"), "R": ("ṇ", "ण"),
          "t": ("t", "त"), "T": ("th", "थ"), "d": ("d", "द"), "D": ("dh", "ध"), "n": ("n", "न"),
          "p": ("p", "प"), "P": ("ph", "फ"), "b": ("b", "ब"), "B": ("bh", "भ"), "m": ("m", "म"),
          "y": ("y", "य"), "r": ("r", "र"), "l": ("l", "ल"), "v": ("v", "व"), "S": ("ś", "श"),
          "z": ("ṣ", "ष"), "s": ("s", "स"), "h": ("h", "ह"), "L": ("ḻ", "ळ")}
_SLP_O = {"M": ("ṃ", "ं"), "H": ("ḥ", "ः"), "~": ("m̐", "ँ"), "'": ("'", "ऽ")}
_SLP_DROP = "/\\^="


def slp_iast(s: str) -> str:
    out = []
    for ch in s:
        if ch in _SLP_DROP:
            continue
        if ch in _SLP_V:
            out.append(_SLP_V[ch][0])
        elif ch in _SLP_C:
            out.append(_SLP_C[ch][0])
        elif ch in _SLP_O:
            out.append(_SLP_O[ch][0])
        else:
            out.append(ch)
    return "".join(out)


def slp_deva(s: str) -> str:
    out = []
    prev_cons = False
    for ch in s:
        if ch in _SLP_DROP:
            continue
        if ch in _SLP_V:
            out.append(_SLP_V[ch][2] if prev_cons else _SLP_V[ch][1])
            prev_cons = False
            continue
        if prev_cons:
            out.append("्")
        if ch in _SLP_C:
            out.append(_SLP_C[ch][1])
            prev_cons = True
            continue
        prev_cons = False
        out.append(_SLP_O[ch][1] if ch in _SLP_O else ch)
    if prev_cons:
        out.append("्")
    return "".join(out)


def _cologne_records(path: Path):
    head = None
    body: list[str] = []
    for line in open(path, encoding="utf-8"):
        line = line.rstrip("\n")
        if line.startswith("<L>"):
            head, body = line, []
        elif line.startswith("<LEND>"):
            if head:
                f = dict(re.findall(r"<(\w+)>([^<]*)", head))
                yield f, " ".join(body)
            head = None
        elif head is not None:
            body.append(line)


def _cologne_body(b: str) -> str:
    b = re.sub(r"<s>(.*?)</s>", lambda m: "\x01" + slp_iast(m.group(1)) + "\x02", b)
    b = re.sub(r"\{#(.*?)#\}", lambda m: "\x01" + slp_iast(m.group(1)) + "\x02", b)
    b = re.sub(r"\{%(.*?)%\}", lambda m: "\x03" + m.group(1) + "\x04", b)
    b = re.sub(r"\{@(.*?)@\}", lambda m: "\x06" + m.group(1) + "\x07", b)
    b = re.sub(r"<s1[^>]*>(.*?)</s1>", r"\1", b)
    b = re.sub(r"<info[^>]*/>|<pc>[^<]*|\{\{[^}]*\}\}|🞄", "", b)
    b = re.sub(r"<div[^>]*>", "\x05", b)
    b = re.sub(r"<hom>(.*?)</hom>", "\x06\\1\x07", b)
    b = re.sub(r"<[^>]*>", "", b)
    b = esc(b)
    b = (b.replace("\x01", "<i>").replace("\x02", "</i>").replace("\x03", "<i>").replace("\x04", "</i>")
         .replace("\x05", "<br>").replace("\x06", "<b>").replace("\x07", "</b>").replace("¦", "—"))
    return squash(b)


def _load_cologne(w: LexWriter, lid: int, path: Path):
    by_l: dict[str, int] = {}
    later: list[tuple[str, str]] = []
    for f, body in _cologne_records(path):
        k1 = f.get("k1", "")
        m = re.match(r"\s*\{\{Lbody=([\d.]+)\}\}\s*$", body)
        if m:
            later.append((m.group(1), k1))
            continue
        head = slp_iast(f.get("k2") or k1).replace("—", "-")
        h = _cologne_body(body)
        gloss = strip_tags(h.split("—", 1)[-1])
        eid = w.entry(lid, head, gloss, h, forms=[slp_iast(k1), slp_deva(k1)])
        if eid:
            by_l[f.get("L", "")] = eid
    for target, k1 in later:
        eid = by_l.get(target)
        if eid:
            w.add_forms(eid, [slp_iast(k1), slp_deva(k1)])


def load_sanskrit(w: LexWriter, root: Path):
    d = root / "csl-orig" / "v02"
    for key, name, lic, info in [
        ("mw", "Monier-Williams, A Sanskrit-English Dictionary (1899)",
         "Public domain (1899); digital text: Cologne Digital Sanskrit Dictionaries (CC BY-SA).",
         "The standard large Sanskrit-English dictionary, Vedic and classical."),
        ("md", "Macdonell, A Practical Sanskrit Dictionary (1924)",
         "Public domain; digital text: Cologne Digital Sanskrit Dictionaries (CC BY-SA).",
         "A concise dictionary of classical Sanskrit."),
        ("ap90", "Apte, The Practical Sanskrit-English Dictionary (1890)",
         "Public domain (1890); digital text: Cologne Digital Sanskrit Dictionaries (CC BY-SA).",
         "Strong on classical and philosophical Sanskrit."),
    ]:
        f = d / key / f"{key}.txt"
        if not f.exists():
            print(f"  missing {f}")
            continue
        lid = w.lexicon(key, name, "sa", lic, "github.com/sanskrit-lexicon/csl-orig", info)
        _load_cologne(w, lid, f)


# ---------------------------------------------------------------- Arabic (Lane, Perseus XML)

_LANE = {
    "A": "ا", "b": "ب", "t": "ت", "v": "ث", "j": "ج", "H": "ح", "x": "خ", "d": "د", "c": "ذ", "r": "ر",
    "z": "ز", "s": "س", "X": "ش", "S": "ص", "D": "ض", "T": "ط", "Z": "ظ", "E": "ع", "g": "غ", "f": "ف",
    "q": "ق", "k": "ك", "l": "ل", "m": "م", "n": "ن", "h": "ه", "w": "و", "y": "ي", "p": "ة", "I": "ى",
    "O": "أ", "U": "إ", "M": "آ", "W": "ؤ", "Y": "ئ", "C": "ء", "Q": "ٱ", "L": "ٓ", "P": "پ", "G": "گ",
    "V": "ڤ", "a": "َ", "i": "ِ", "u": "ُ", "o": "ْ", "R": "ّ", "F": "ً", "N": "ٌ", "K": "ٍ", "e": "ٰ",
    "↓": "", "^": "",
}


def lane_ar(s: str) -> str:
    return "".join(_LANE.get(c, c) for c in s or "")


def _lane_render(el) -> str:
    tag = local(el.tag)
    if tag in ("pb", "dictScrap", "iType"):
        return ""
    ar = el.get("lang") == "ar"
    conv = lane_ar if ar else (lambda t: t)
    parts = [esc(conv(el.text or ""))]
    for ch in el:
        if isinstance(ch.tag, str):
            parts.append(_lane_render(ch))
        parts.append(esc(conv(ch.tail or "")))
    inner = "".join(parts)
    if tag == "orth" and el.getparent() is not None and local(el.getparent().tag) == "form":
        return f"<b>{inner}</b> "
    if tag == "hi":
        return f"<i>{inner}</i>"
    if tag == "sense":
        return "<br>" + inner
    if tag == "hom":
        return "<br>" + inner
    if tag == "span" and el.get("type") == "dis":
        return "<br>"
    return inner


def load_arabic(w: LexWriter, root: Path):
    d = root / "lane"
    files = sorted(d.glob("*.xml")) if d.exists() else []
    if not files:
        return print("  missing Lane")
    lid = w.lexicon("lane", "Lane, An Arabic-English Lexicon (1863-93)", "ar",
                    "Public domain; text provided by Perseus Digital Library, with funding from The U.S. Department "
                    "of Education and The Max Planck Society; corrections by quranic-research.net and lanelexicon.com.",
                    "github.com/quranic-research/lexicon_xml",
                    "The great classical Arabic dictionary, arranged by root. Lane finished the letters alif to qāf; "
                    "the rest are the shorter supplement edited by Lane-Poole.")
    for f in files:
        for _, se in etree.iterparse(str(f), tag="{*}superEntry", recover=True, huge_tree=True):
            title = next((x for x in se.iter() if local(x.tag) == "title"), None)
            root_ar = lane_ar(squash("".join(title.itertext()))) if title is not None else ""
            first = True
            for e in se:
                if local(e.tag) != "entry":
                    continue
                o = next((x for x in e.iter() if local(x.tag) == "orth"), None)
                head = lane_ar(squash("".join(o.itertext()))) if o is not None else root_ar
                body = (f"<i>Root</i> <b>{esc(root_ar)}</b><br>" if root_ar else "") + _lane_render(e)
                gl = next((x for x in e.iter() if local(x.tag) == "hi"), None)
                forms = [head.split(" ")[0]]
                if first and root_ar:
                    forms.append(root_ar)
                w.entry(lid, head, squash("".join(gl.itertext())) if gl is not None else None, body, forms=forms)
                first = False
            se.clear()
            while se.getprevious() is not None:
                del se.getparent()[0]


# ---------------------------------------------------------------- Chinese (CC-CEDICT, Unihan)

def load_chinese(w: LexWriter, root: Path):
    f = root / "cedict_ts.u8"
    if f.exists():
        lid = w.lexicon("cedict", "CC-CEDICT Chinese-English Dictionary", "lzh zh",
                        "CC BY-SA 4.0, MDBG and the CC-CEDICT contributors.", "mdbg.net/chinese/dictionary?page=cc-cedict",
                        "Modern Chinese words and phrases, many also used in classical texts; traditional and simplified forms.")
        line_re = re.compile(r"^(\S+) (\S+) \[([^\]]*)\] /(.*)/\s*$")
        for line in open(f, encoding="utf-8"):
            if line.startswith("#"):
                continue
            m = line_re.match(line)
            if not m:
                continue
            trad, simp, pin, defs = m.groups()
            dl = [d for d in defs.split("/") if d]
            head = trad if trad == simp else f"{trad} ({simp})"
            body = f"<b>{esc(head)}</b> <i>{esc(pin)}</i><br>" + "<br>".join(esc(d) for d in dl)
            w.entry(lid, head, "; ".join(dl), body, forms=[trad, simp])
    else:
        print("  missing CC-CEDICT")
    d = root / "unihan"
    fields: dict[str, dict[str, str]] = defaultdict(dict)
    for p in sorted(d.glob("*.txt")) if d.exists() else []:
        for line in open(p, encoding="utf-8"):
            if line.startswith("U+"):
                parts = line.rstrip("\n").split("\t")
                if len(parts) >= 3 and parts[1] in ("kDefinition", "kMandarin", "kHanyuPinyin", "kSimplifiedVariant",
                                                     "kTraditionalVariant", "kCantonese"):
                    fields[parts[0].split()[0]][parts[1]] = parts[2]
    if not fields:
        return print("  missing Unihan")
    lid = w.lexicon("unihan", "Unihan character definitions (Unicode)", "lzh zh",
                    "Unicode License v3.", "unicode.org/charts/unihan.html",
                    "A short English definition and reading for each Chinese character; useful for classical "
                    "texts, where most words are single characters.")

    def ch(cp: str) -> str:
        return chr(int(cp[2:].split("<")[0], 16))

    for cp, f_ in sorted(fields.items(), key=lambda x: int(x[0][2:], 16)):
        if "kDefinition" not in f_:
            continue
        c = ch(cp)
        var = [ch(v) for k in ("kSimplifiedVariant", "kTraditionalVariant") for v in f_.get(k, "").split() if v.startswith("U+")]
        var = [v for v in dict.fromkeys(var) if v != c]
        read = f_.get("kMandarin", "")
        body = f"<b>{esc(c)}</b>" + (f" <i>{esc(read)}</i>" if read else "")
        if f_.get("kCantonese"):
            body += f" (Cantonese {esc(f_['kCantonese'])})"
        body += "<br>" + esc(f_["kDefinition"])
        if var:
            body += "<br><i>Variants:</i> " + esc(" ".join(var))
        w.entry(lid, c, f_["kDefinition"], body, forms=var)


STEPS = {
    "arabic": load_arabic,
    "sanskrit": load_sanskrit,
    "pali": load_pali,
    "chinese": load_chinese,
    "greek": lambda w, r: (load_abbott_smith(w, r), load_dodson(w, r)),
}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="dist/lexicon.db")
    ap.add_argument("--lexica", default=str(HERE.parent / "lexica"))
    ap.add_argument("--only", nargs="*", choices=list(STEPS))
    a = ap.parse_args()
    out = Path(a.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    tmp = out.with_suffix(".tmp")
    tmp.unlink(missing_ok=True)
    w = LexWriter(tmp)
    root = Path(a.lexica)
    for name, fn in STEPS.items():
        if a.only and name not in a.only:
            continue
        print(f"== {name}", flush=True)
        fn(w, root)
        print("  ", {k: v for k, v in w.counts.items()}, flush=True)
    built = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
    counts = dict(w.counts)
    w.finish({"built_at": built, "lexicons": json.dumps(counts)})
    tmp.replace(out)
    print(json.dumps(counts, indent=1))
    print(f"wrote {out} ({out.stat().st_size / 1e6:.1f} MB)")
    if not counts or min(counts.values()) == 0:
        print("a lexicon came out empty", file=sys.stderr)


if __name__ == "__main__":
    main()
