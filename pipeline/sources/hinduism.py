"""Hindu scriptures.

- Rigveda from VedaWeb (vedaweb-data TEI): Devanagari (Eichler), Latin (Aufrecht), Griffith and Müller in English.
- From DharmicData (ODbL): Bhagavad Gita (Sanskrit, Purohit Swami's English), Valmiki Ramayana (Sanskrit,
  English of the IIT Kanpur edition), Mahabharata (critical edition, Devanagari and IAST), Atharvaveda,
  Yajurveda (Sanskrit), Samaveda (Griffith's English), Ramcharitmanas (Awadhi).
"""
from __future__ import annotations

import json
import re
from pathlib import Path

from lxml import etree

from db import ENGLISH, ORIGINAL, Writer

TOP = "Hinduism"
DHARMIC = "github.com/bhavykhatri/DharmicData"
DHARMIC_LICENSE = "Open Database License (DharmicData)"
TEI = "{http://www.tei-c.org/ns/1.0}"
XML_ID = "{http://www.w3.org/XML/1998/namespace}id"

DEVA_DIGITS = str.maketrans("०१२३४५६७८९", "0123456789")
_NAT = re.compile(r"(\d+)")


def natkey(s: str):
    return [int(p) if p.isdigit() else p for p in _NAT.split(s)]


def load(w: Writer, corpora: Path):
    w.group((TOP,), info={TOP: "The Vedas, the epics, the Bhagavad Gita and other Hindu scriptures."})
    load_rigveda(w, corpora / "vedaweb/rigveda/TEI")
    d = corpora / "dharmic"
    for fn in (load_gita, load_ramayana, load_mahabharata, load_atharva, load_yajur, load_sama, load_manas):
        try:
            fn(w, d)
        except Exception as e:  # noqa: BLE001 - one broken file should not stop the build
            print(f"  ! {fn.__name__}: {e}")


# ---- Rigveda --------------------------------------------------------------------------------------
RV_SOURCES = {
    # source -> (version key, label, language, kind, license)
    "eichler": ("deva", "Sanskrit · Devanagari (with accents)", "sa", ORIGINAL, "CC BY 4.0 (VedaWeb)"),
    "aufrecht": ("latn", "Sanskrit · Latin transliteration (Aufrecht)", "sa", ORIGINAL, "CC BY 4.0 (VedaWeb)"),
    "griffith": ("griffith", "English · Griffith 1896", "en", ENGLISH, "Public domain"),
    "mueller": ("mueller", "English · Max Müller (some hymns)", "en", ENGLISH, "Public domain"),
}


def load_rigveda(w: Writer, tei_dir: Path):
    gid = w.group((TOP, "Vedas"))
    work = w.work(gid, "rigveda", "Rigveda", title_native="ऋग्वेद", citation="maṇḍala.hymn.stanza",
                  info="The oldest Veda: 1,028 hymns in ten books (maṇḍalas).")
    vids = {}
    for f in sorted(tei_dir.glob("rv_book_*.tei")):
        tree = etree.parse(str(f))
        for lg in tree.iter(f"{TEI}lg"):
            src = lg.get("source")
            if src not in RV_SOURCES:
                continue
            m = re.match(r"b(\d+)_h(\d+)_(\d+)_", lg.get(XML_ID) or "")
            if not m:
                continue
            book, hymn, st = (int(x) for x in m.groups())
            lines = [" ".join("".join(l.itertext()).split()) for l in lg.iter(f"{TEI}l")]
            text = "\n".join(x for x in lines if x)
            if not text:
                continue
            key, label, lang, kind, lic = RV_SOURCES[src]
            if key not in vids:
                vids[key] = w.version(work, key, label, lang, kind, license=lic, source="github.com/VedaWebProject/vedaweb-data")
            w.passage(work, vids[key], f"{book}.{hymn}", f"Maṇḍala {book}, Hymn {hymn}", str(st), text, "hinduism")


# ---- DharmicData ------------------------------------------------------------------------------------
def _split_verses(text: str):
    """Split a Devanagari hymn on its verse numbers (॥१॥, ।। २ ।।); yields (n, text). Text before the
    first number (title, seer, metre) comes as n = '0'."""
    parts = re.split(r"(?:॥|।।)\s*([०-९0-9]+)\s*(?:॥|।।)+", text)
    out = []
    for i in range(0, len(parts) - 1, 2):
        body = parts[i].strip()
        n = parts[i + 1].translate(DEVA_DIGITS)
        if body:
            out.append((n, body))
    tail = parts[-1].strip() if len(parts) % 2 == 1 else ""
    if tail:
        out.append((str(int(out[-1][0]) + 1) if out and out[-1][0].isdigit() else ("end" if out else "1"), tail))
    if out and re.search(r"[॒॑]", out[0][1]):
        n0, first = out[0]
        lines = first.split("\n")
        head = []
        # Heading lines (title, seer, deity, metre) carry no accents: keep them apart as verse 0.
        while len(lines) > 1 and not re.search(r"[॒॑]", lines[0]):
            head.append(lines.pop(0))
        if head:
            out[0] = (n0, "\n".join(lines))
            out.insert(0, ("0", "\n".join(head)))
    return out


def load_gita(w, d: Path):
    gid = w.group((TOP, "Epics", "Mahabharata"))
    work = w.work(gid, "gita", "Bhagavad Gita", title_native="श्रीमद्भगवद्गीता", citation="chapter.verse",
                  info="Krishna's teaching to Arjuna, Mahabharata book 6, chapters 25-42.")
    sa = w.version(work, "sa", "Sanskrit", "sa", ORIGINAL, license=DHARMIC_LICENSE, source=DHARMIC)
    en = w.version(work, "purohit", "English · Shri Purohit Swami 1935", "en", ENGLISH, license=DHARMIC_LICENSE, source=DHARMIC)
    for f in sorted(d.glob("SrimadBhagvadGita/*.json"), key=lambda p: natkey(p.name)):
        for v in json.loads(f.read_text())["BhagavadGitaChapter"]:
            c, n = str(v["chapter"]), str(v["verse"])
            text = re.sub(r"\s*।।[\d.]+।।\s*$", "", v["text"]).replace("\n\n", "\n")
            w.passage(work, sa, c, f"Chapter {c}", n, text, "hinduism")
            t = (v.get("translations") or {}).get("shri purohit swami")
            if t:
                t = re.sub(r"^\s*[\d.\s-]+", "", t).strip()
                w.passage(work, en, c, f"Chapter {c}", n, t, "hinduism")


RAMAYANA_KANDAS = {"balakanda": "Bāla Kāṇḍa", "ayodhyakanda": "Ayodhyā Kāṇḍa", "aranyakanda": "Araṇya Kāṇḍa",
                   "kishkindhakanda": "Kiṣkindhā Kāṇḍa", "sundarakanda": "Sundara Kāṇḍa",
                   "yudhhakanda": "Yuddha Kāṇḍa", "uttarakanda": "Uttara Kāṇḍa"}


def load_ramayana(w, d: Path):
    gid = w.group((TOP, "Epics"))
    work = w.work(gid, "ramayana", "Valmiki Ramayana", title_native="वाल्मीकि रामायण", citation="kāṇḍa.sarga.śloka",
                  info="The epic of Rama in seven books (kāṇḍas).")
    sa = w.version(work, "sa", "Sanskrit", "sa", ORIGINAL, license=DHARMIC_LICENSE, source=DHARMIC)
    en = w.version(work, "en", "English · IIT Kanpur Valmiki Ramayana project", "en", ENGLISH,
                   license=DHARMIC_LICENSE, source=DHARMIC)
    for f in sorted(d.glob("ValmikiRamayana/*.json"), key=lambda p: natkey(p.name)):
        k = int(f.name.split("_")[0])
        for v in json.loads(f.read_text()):
            name = RAMAYANA_KANDAS.get(v.get("kaanda"), str(v.get("kaanda")))
            book, label = f"{k}.{v['sarg']}", f"{name}, Sarga {v['sarg']}"
            n = str(v["shloka"])
            text = re.sub(r"\s*॥[०-९\-]+॥\s*$", "", v.get("text") or "")
            w.passage(work, sa, book, label, n, text, "hinduism")
            if v.get("translation"):
                w.passage(work, en, book, label, n, v["translation"], "hinduism")


PARVANS = ["Ādi", "Sabhā", "Āraṇyaka", "Virāṭa", "Udyoga", "Bhīṣma", "Droṇa", "Karṇa", "Śalya", "Sauptika",
           "Strī", "Śānti", "Anuśāsana", "Āśvamedhika", "Āśramavāsika", "Mausala", "Mahāprasthānika", "Svargārohaṇa"]


def load_mahabharata(w, d: Path):
    gid = w.group((TOP, "Epics", "Mahabharata"))
    for f in sorted(d.glob("Mahabharata/Critical Edition/MBh??.json")):
        p = int(f.stem[3:])
        name = PARVANS[p - 1] if p <= len(PARVANS) else str(p)
        work = w.work(gid, f"mbh.{p}", f"Mahabharata {p}: {name} Parvan", citation="adhyāya.verse",
                      info="Mahabharata, critical edition (Bhandarkar Oriental Research Institute).")
        deva = w.version(work, "deva", "Sanskrit · Devanagari", "sa", ORIGINAL, license=DHARMIC_LICENSE, source=DHARMIC)
        iast = w.version(work, "iast", "Sanskrit · IAST", "sa", ORIGINAL, license=DHARMIC_LICENSE, source=DHARMIC)
        verses: dict[tuple[int, int], list[tuple[str, str]]] = {}
        order = []
        for key, v in json.loads(f.read_text()).items():
            m = re.match(r"(\d\d)(\d\d\d)(\d\d\d)", key)
            if not m:
                continue
            k = (int(m.group(2)), int(m.group(3)))
            if k not in verses:
                verses[k] = []
                order.append(k)
            t = v.get("text", {})
            verses[k].append((t.get("ud", "").strip(), t.get("ur", "").strip()))
        for (ch, vs) in order:
            lines = verses[(ch, vs)]
            ref = str(vs)
            w.passage(work, deva, str(ch), f"Adhyāya {ch}", ref, "\n".join(x[0] for x in lines if x[0]), "hinduism")
            w.passage(work, iast, str(ch), f"Adhyāya {ch}", ref, "\n".join(x[1] for x in lines if x[1]), "hinduism")


def load_atharva(w, d: Path):
    gid = w.group((TOP, "Vedas"))
    work = w.work(gid, "atharvaveda", "Atharvaveda (Śaunaka)", title_native="अथर्ववेद", citation="kāṇḍa.sūkta.verse")
    sa = w.version(work, "sa", "Sanskrit", "sa", ORIGINAL, license=DHARMIC_LICENSE, source=DHARMIC)
    rows = []
    for f in d.glob("AtharvaVeda/*.json"):
        rows += json.loads(f.read_text())
    rows.sort(key=lambda r: (int(r["kaanda"]), int(r["sukta"])))
    for r in rows:
        book = f"{r['kaanda']}.{r['sukta']}"
        for n, t in _split_verses(r["text"]):
            w.passage(work, sa, book, f"Kāṇḍa {r['kaanda']}, Sūkta {r['sukta']}", n, t, "hinduism")


def load_yajur(w, d: Path):
    gid = w.group((TOP, "Vedas"))
    for fname, key, title in (("vajasneyi_madhyadina_samhita.json", "yajurveda.vsm", "Yajurveda · Vājasaneyi Mādhyandina Saṁhitā"),
                              ("vajasneyi_kanva_samhita_chapters.json", "yajurveda.vsk", "Yajurveda · Vājasaneyi Kāṇva Saṁhitā")):
        f = d / "Yajurveda" / fname
        if not f.exists():
            continue
        work = w.work(gid, key, title, title_native="यजुर्वेद", citation="adhyāya.verse")
        sa = w.version(work, "sa", "Sanskrit", "sa", ORIGINAL, license=DHARMIC_LICENSE, source=DHARMIC)
        for r in json.loads(f.read_text()):
            ch = str(r.get("adhyaya") or r.get("chapter"))
            for n, t in _split_verses(r["text"]):
                w.passage(work, sa, ch, f"Adhyāya {ch}", n, t, "hinduism")


def load_sama(w, d: Path):
    f = d / "Samaveda/Samaveda.json"
    if not f.exists():
        return
    gid = w.group((TOP, "Vedas"))
    work = w.work(gid, "samaveda", "Samaveda", title_native="सामवेद", citation="part.book.chapter · verse",
                  info="Griffith's English translation (1895). The Sanskrit is not yet in the library; use AI translation from the English for Greek.")
    en = w.version(work, "griffith", "English · Griffith 1895", "en", ENGLISH, license="Public domain", source=DHARMIC)
    for v in json.loads(f.read_text())["verses"]:
        part = "1" if v["part"].startswith("FIRST") else "2"
        bk = re.sub(r"\D", "", v["book"]) or v["book"]
        roman = v["book"].replace("Book ", "")
        book = f"{part}.{roman}.{v['chapter'].replace('Chapter ', '')}"
        label = f"{'First' if part == '1' else 'Second'} Part, Book {roman}, {v['chapter']}"
        dec = (v.get("section") or "").replace("Decade ", "")
        ref = f"{dec}.{v['hymn']}.{v['verse']}" if dec else f"{v['hymn']}.{v['verse']}"
        w.passage(work, en, book, label, ref, v["text"], "hinduism")


def load_manas(w, d: Path):
    gid = w.group((TOP, "Devotional"))
    work = w.work(gid, "ramcharitmanas", "Ramcharitmanas (Tulsidas)", title_native="रामचरितमानस", citation="kāṇḍa · stanza",
                  info="Tulsidas's retelling of the Ramayana in Awadhi (16th century).")
    awa = w.version(work, "awa", "Awadhi", "awa", ORIGINAL, license=DHARMIC_LICENSE, source=DHARMIC)
    for f in sorted(d.glob("Ramcharitmanas/*.json"), key=lambda p: natkey(p.name)):
        k = f.name.split("_")[0]
        name = " ".join(f.stem.split("_")[1:-1])
        for i, r in enumerate(json.loads(f.read_text()), 1):
            text = (r.get("content") or "").replace("\n\n", "\n").strip()
            if r.get("type"):
                text = f"{r['type']}\n{text}"
            w.passage(work, awa, k, name, str(i), text, "hinduism")
