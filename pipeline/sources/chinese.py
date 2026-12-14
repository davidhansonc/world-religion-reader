"""Chinese classics: Confucian (Analects, Mencius, Great Learning, Doctrine of the Mean, Book of Odes) and
Daoist (Daodejing), from chinese-poetry (MIT) and openbilly/daodejing_json, with James Legge's English
from Project Gutenberg (public domain).

The Analects come from Gutenberg #4094, which prints Legge's English beside the Chinese chapter by chapter."""
from __future__ import annotations

import json
import re
from pathlib import Path

import pg
import db
from db import ENGLISH, ORIGINAL, Writer

CONF = "Confucianism"
DAO = "Daoism"
CP = "github.com/chinese-poetry/chinese-poetry"
CP_LICENSE = "MIT (chinese-poetry); the classical text is public domain"

CN_DIGITS = {"〇": 0, "零": 0, "一": 1, "二": 2, "三": 3, "四": 4, "五": 5, "六": 6, "七": 7, "八": 8, "九": 9}


def cn_int(s: str) -> int | None:
    """Chinese numeral (up to the hundreds) -> int."""
    if s.isdigit():
        return int(s)
    s = s.replace("廿", "二十").replace("卅", "三十").replace("卌", "四十")
    if "十" not in s and "百" not in s and len(s) > 1 and all(c in CN_DIGITS for c in s):
        return int("".join(str(CN_DIGITS[c]) for c in s))  # 四一 = 41
    total, cur = 0, 0
    for ch in s:
        if ch in CN_DIGITS:
            cur = CN_DIGITS[ch]
        elif ch == "十":
            total += (cur or 1) * 10
            cur = 0
        elif ch == "百":
            total += (cur or 1) * 100
            cur = 0
        else:
            return None
    return total + cur


ROMAN = {"I": 1, "V": 5, "X": 10, "L": 50, "C": 100}


def roman(s: str) -> int:
    n = 0
    for i, c in enumerate(s):
        v = ROMAN[c]
        n += -v if i + 1 < len(s) and ROMAN[s[i + 1]] > v else v
    return n


_CJK = re.compile(r"[㐀-鿿豈-﫿]")


def load(w: Writer, corpora: Path):
    w.group((CONF,), info={CONF: "The Four Books and the Book of Odes, in Chinese with Legge's English."})
    w.group((DAO,), info={DAO: "The Daodejing and other Daoist classics."})
    for fn in (load_analects, load_four_books, load_shijing, load_daodejing):
        try:
            fn(w, corpora)
        except Exception as e:  # noqa: BLE001
            print(f"  ! {fn.__name__}: {e}")


# ---- Analects -------------------------------------------------------------------------------------
def parse_analects(text: str):
    """-> {book: ({chapter: chinese}, {chapter: english})} from Gutenberg #4094."""
    books: dict[int, tuple[dict[int, str], dict[int, str]]] = {}
    body = pg.strip_boilerplate(text)
    parts = re.split(r"^\s*BOOK ([IVXLC]+)\.[^\n]*$", body, flags=re.M)
    for i in range(1, len(parts) - 1, 2):
        b = roman(parts[i])
        zh_lines, en_lines = [], []
        for line in parts[i + 1].split("\n"):
            (zh_lines if _CJK.search(line) else en_lines).append(line.strip())
        zh = "".join(zh_lines)
        zh_ch: dict[int, str] = {}
        pieces = re.split(r"【第?([〇零一二三四五六七八九十百廿卅卌]+)章】", zh)
        for j in range(1, len(pieces) - 1, 2):
            n = cn_int(pieces[j])
            t = re.sub(r"【[^】]*節】", " ", pieces[j + 1]).strip()
            if n and t:
                zh_ch[n] = re.sub(r"\s+", "", t)
        en = "\n".join(en_lines)
        en_ch: dict[int, str] = {}
        pieces = re.split(r"(?:CHAPTER|CHAP\.)\s+([IVXLC]+)\.", en)
        for j in range(1, len(pieces) - 1, 2):
            t = " ".join(pieces[j + 1].split())
            if t:
                en_ch[roman(pieces[j])] = t
        if zh_ch or en_ch:
            books[b] = (zh_ch, en_ch)
    return books


LUNYU_BOOKS = ["學而", "為政", "八佾", "里仁", "公冶長", "雍也", "述而", "泰伯", "子罕", "鄉黨", "先進", "顏淵",
               "子路", "憲問", "衛靈公", "季氏", "陽貨", "微子", "子張", "堯曰"]


def load_analects(w, corpora: Path):
    gid = w.group((CONF, "Four Books"))
    work = w.work(gid, "analects", "Analects of Confucius", title_native="論語", citation="book.chapter",
                  info="Sayings of Confucius and his disciples, in twenty books.")
    text = pg.text(4094)
    books = parse_analects(text) if text else {}
    zh = w.version(work, "zh", "Classical Chinese", "lzh", ORIGINAL, license="Public domain",
                   source="Project Gutenberg #4094" if books else CP)
    en = w.version(work, "legge", "English · James Legge 1861", "en", ENGLISH, license="Public domain",
                   source="Project Gutenberg #4094")
    if not books:
        # Chinese only, from chinese-poetry
        for b, ch in enumerate(json.loads((corpora / "chinese/论语/lunyu.json").read_text()), 1):
            for c, t in enumerate(ch["paragraphs"], 1):
                w.passage(work, zh, str(b), f"Book {b} · {ch['chapter']}", str(c), t, "chinese")
        return
    for b in sorted(books):
        zh_ch, en_ch = books[b]
        label = f"Book {b} · {LUNYU_BOOKS[b - 1]}" if b <= len(LUNYU_BOOKS) else f"Book {b}"
        for c in sorted(set(zh_ch) | set(en_ch)):
            if c in zh_ch:
                w.passage(work, zh, str(b), label, str(c), zh_ch[c], "chinese")
            if c in en_ch:
                w.passage(work, en, str(b), label, str(c), en_ch[c], "chinese")


def load_four_books(w, corpora: Path):
    gid = w.group((CONF, "Four Books"))
    d = corpora / "chinese/四书五经"
    for fname, key, title, native, info in (
        ("daxue.json", "daxue", "Great Learning", "大學", "A short text on self-cultivation and government, from the Book of Rites."),
        ("zhongyong.json", "zhongyong", "Doctrine of the Mean", "中庸", "Attributed to Zisi, grandson of Confucius."),
        ("mengzi.json", "mengzi", "Mencius", "孟子", "Conversations of Mencius (4th century BC) with rulers and disciples."),
    ):
        data = json.loads((d / fname).read_text())
        chapters = data if isinstance(data, list) else [data]
        work = w.work(gid, key, title, title_native=native, citation="book.section", info=info)
        zh = w.version(work, "zh", "Classical Chinese", "lzh", ORIGINAL, license=CP_LICENSE, source=CP)
        for b, ch in enumerate(chapters, 1):
            label = ch.get("chapter") or title
            if len(chapters) == 1:
                label = native
            for i, t in enumerate(ch["paragraphs"], 1):
                w.passage(work, zh, str(b), label, str(i), t, "chinese")


def load_shijing(w, corpora: Path):
    gid = w.group((CONF, "Five Classics"))
    work = w.work(gid, "shijing", "Book of Odes", title_native="詩經", citation="ode.stanza",
                  info="The oldest collection of Chinese poetry: 305 odes.")
    zh = w.version(work, "zh", "Classical Chinese", "lzh", ORIGINAL, license=CP_LICENSE, source=CP)
    for n, ode in enumerate(json.loads((corpora / "chinese/诗经/shijing.json").read_text()), 1):
        label = f"{n}. {ode['title']} ({ode.get('chapter', '')}·{ode.get('section', '')})"
        for i, t in enumerate(ode["content"], 1):
            w.passage(work, zh, str(n), label, str(i), t, "chinese")


# ---- Daodejing ------------------------------------------------------------------------------------
def parse_legge_ddj(text: str) -> dict[int, str]:
    """Legge's Tao Teh King (Gutenberg #216): a chapter starts with its number before its first paragraph
    number ("Ch. 1. 1. The Tao...", "2. 1. All in the world..."), or, for a one-paragraph chapter, with its
    number after two blank lines."""
    body = pg.strip_boilerplate(text)
    out: dict[int, list[str]] = {}
    expected, blanks, cur = 1, 0, None
    for line in body.split("\n"):
        if not line.strip():
            blanks += 1
            continue
        m = re.match(r"^(?:Ch\.\s*)?(\d{1,2})\.\s+(1\.\s+)?(.*)$", line.strip())
        if m and int(m.group(1)) == expected and (m.group(2) or blanks >= 2 or line.lstrip().startswith("Ch.")):
            cur = expected
            out[cur] = [(m.group(2) or "") + m.group(3)]
            expected += 1
        elif cur is not None and cur <= 81 and not re.match(r"^PART\s+\d+\.?$", line.strip()):
            out[cur].append(line.strip())
        blanks = 0
    return {n: re.sub(r"\s+", " ", " ".join(ls)).strip() for n, ls in out.items() if 1 <= n <= 81}


def load_daodejing(w, corpora: Path):
    gid = w.group((DAO,))
    work = w.work(gid, "daodejing", "Daodejing (Tao Te Ching)", title_native="道德經", citation="chapter",
                  info="Attributed to Laozi: 81 short chapters on the Way (dao) and its virtue (de).")
    data = json.loads((corpora / "daodejing/daodejing.json").read_text())
    zh = w.version(work, "zh", "Classical Chinese (Wang Bi text)", "lzh", ORIGINAL, license="Public domain",
                   source="github.com/openbilly/daodejing_json")
    for i, t in enumerate(data[0]["paragraphs"], 1):
        w.passage(work, zh, "1", "Daodejing", str(i), t, "chinese")
    text = pg.text(216)
    if text:
        en = w.version(work, "legge", "English · James Legge 1891", "en", ENGLISH, license="Public domain",
                       source="Project Gutenberg #216")
        for n, t in sorted(parse_legge_ddj(text).items()):
            w.passage(work, en, "1", "Daodejing", str(n), t, "chinese")
