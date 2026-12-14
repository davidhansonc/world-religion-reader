"""The Pali Canon (Mahāsaṅgīti edition) with Sujato's and Brahmali's English, and the Chinese Āgamas,
from SuttaCentral's bilara-data (all CC0).

Each folder of texts is a work (DN, MN, each saṃyutta of SN, each nipāta of AN, each book of KN...),
each file a book (a sutta or a range of short suttas), and each HTML paragraph a passage, referred to
by its first segment number."""
from __future__ import annotations

import json
import re
from pathlib import Path

from db import ENGLISH, ORIGINAL, Writer

TOP = "Buddhism"
SOURCE = "github.com/suttacentral/bilara-data (SuttaCentral)"
LICENSE = "CC0 1.0 (public domain dedication)"

# folder -> (name, English name)
NAMES = {
    "sutta": ("Sutta Piṭaka", "Discourses"), "vinaya": ("Vinaya Piṭaka", "Monastic Law"),
    "abhidhamma": ("Abhidhamma Piṭaka", "Higher Teaching"),
    "dn": ("Dīgha Nikāya", "Long Discourses"), "mn": ("Majjhima Nikāya", "Middle Discourses"),
    "sn": ("Saṁyutta Nikāya", "Linked Discourses"), "an": ("Aṅguttara Nikāya", "Numbered Discourses"),
    "kn": ("Khuddaka Nikāya", "Minor Collection"),
    "kp": ("Khuddakapāṭha", "Minor Passages"), "dhp": ("Dhammapada", "Sayings of the Dhamma"),
    "ud": ("Udāna", "Heartfelt Sayings"), "iti": ("Itivuttaka", "So It Was Said"),
    "snp": ("Sutta Nipāta", "The Anthology of Discourses"), "vv": ("Vimānavatthu", "Stories of the Mansions"),
    "pv": ("Petavatthu", "Stories of the Ghosts"), "thag": ("Theragāthā", "Verses of the Senior Monks"),
    "thig": ("Therīgāthā", "Verses of the Senior Nuns"), "tha-ap": ("Therāpadāna", "Legends of the Monks"),
    "thi-ap": ("Therīapadāna", "Legends of the Nuns"), "bv": ("Buddhavaṁsa", "Chronicle of Buddhas"),
    "cp": ("Cariyāpiṭaka", "Basket of Conduct"), "ja": ("Jātaka", "Birth Stories"),
    "mnd": ("Mahāniddesa", "Great Exposition"), "cnd": ("Cūḷaniddesa", "Lesser Exposition"),
    "ps": ("Paṭisambhidāmagga", "Path of Discrimination"), "ne": ("Nettippakaraṇa", "Guide"),
    "pe": ("Peṭakopadesa", "Pitaka Disclosure"), "mil": ("Milindapañha", "Questions of King Milinda"),
    "ds": ("Dhammasaṅgaṇī", "Enumeration of Phenomena"), "vb": ("Vibhaṅga", "Book of Analysis"),
    "dt": ("Dhātukathā", "Discourse on Elements"), "pp": ("Puggalapaññatti", "Designation of Persons"),
    "kv": ("Kathāvatthu", "Points of Controversy"), "ya": ("Yamaka", "Book of Pairs"),
    "patthana": ("Paṭṭhāna", "Conditional Relations"),
    "pli-tv-bu-vb": ("Bhikkhu Vibhaṅga", "Monks' Rules and Analysis"),
    "pli-tv-bi-vb": ("Bhikkhunī Vibhaṅga", "Nuns' Rules and Analysis"),
    "pli-tv-kd": ("Khandhaka", "Chapters"), "pli-tv-pvr": ("Parivāra", "Compendium"),
    "pli-tv-bu-pm": ("Bhikkhu Pātimokkha", "Monks' Code"), "pli-tv-bi-pm": ("Bhikkhunī Pātimokkha", "Nuns' Code"),
    # Chinese
    "da": ("Dīrghāgama 長阿含經", "Long Discourses"), "ma": ("Madhyamāgama 中阿含經", "Middle Discourses"),
    "sa": ("Saṁyuktāgama 雜阿含經", "Linked Discourses"), "ea": ("Ekottarikāgama 增壹阿含經", "Numbered Discourses"),
    "lzh-minor": ("Minor sutras", "Other early sutras"),
    "lzh-dk": ("Dharmaskandha 阿毘達磨法蘊足論", "Abhidharma"),
    "sag": ("Saṅgītiparyāya", "Abhidharma"), "sg": ("Saṅgītiparyāya", "Abhidharma"),
}

_NAT = re.compile(r"(\d+)")


def natkey(s: str):
    return [int(p) if p.isdigit() else p for p in _NAT.split(s)]


def _name(folder: str) -> str:
    if folder in NAMES:
        pali, en = NAMES[folder]
        return f"{pali} ({en})"
    m = re.fullmatch(r"(sn|an)(\d+)", folder)
    if m:
        return ("Saṁyutta " if m.group(1) == "sn" else "Nipāta ") + m.group(2)
    return folder.upper()


def _paragraphs(root: dict, html: dict | None):
    """Group segment ids into passages: one per HTML paragraph/heading, else one per segment."""
    groups: list[list[str]] = []
    cur: list[str] = []
    for seg in root:
        t = (html or {}).get(seg, "{}")
        starts = bool(re.match(r"\s*<(p|h\d|li|blockquote|section|article|header|div)", t)) or ":0." in seg
        if starts and cur:
            groups.append(cur)
            cur = []
        cur.append(seg)
        if re.search(r"</(p|h\d|li|blockquote)>\s*$", t) or ":0." in seg:
            groups.append(cur)
            cur = []
    if cur:
        groups.append(cur)
    return groups


def _join(d: dict, segs: list[str]) -> str:
    return " ".join(d.get(s, "").strip() for s in segs if d.get(s, "").strip())


def _translations(base: Path) -> dict[str, Path]:
    """uid -> translation file, for Sujato (suttas) and Brahmali (vinaya)."""
    out = {}
    for who in ("sujato", "brahmali"):
        for f in (base / "translation/en" / who).rglob("*.json"):
            uid = f.name.split("_translation")[0]
            out.setdefault(uid, f)
    return out


def load(w: Writer, corpora: Path, limit: int | None = None):
    base = corpora / "bilara"
    trans = _translations(base)
    w.group((TOP,), info={TOP: "The Pali Canon with English, and the early Chinese Buddhist scriptures."})
    _load_tree(w, base, base / "root/pli/ms", "pli", "Pali", "pi", (TOP, "Pali Canon"), trans, limit)
    _load_tree(w, base, base / "root/lzh/sct", "lzh", "Classical Chinese", "lzh", (TOP, "Chinese Āgamas"), {}, limit)


def _load_tree(w, base, root_dir: Path, code, lang_label, lang, top, trans, limit):
    top_order = {"sutta": 0, "vinaya": 1, "abhidhamma": 2}
    nikaya_order = {"dn": 0, "mn": 1, "sn": 2, "an": 3, "kn": 4, "da": 0, "ma": 1, "sa": 2, "ea": 3}
    kn_order = {k: i for i, k in enumerate(["kp", "dhp", "ud", "iti", "snp", "vv", "pv", "thag", "thig", "tha-ap",
                                            "thi-ap", "bv", "cp", "ja", "mnd", "cnd", "ps", "ne", "pe", "mil"])}

    def order(p: Path):
        parts = p.relative_to(root_dir).parts
        a = top_order.get(parts[0], 9)
        b = nikaya_order.get(parts[1], 9) if len(parts) > 2 else 0
        c = kn_order.get(parts[2], 99) if len(parts) > 3 and parts[1] == "kn" else 0
        return (a, b, c, natkey(str(p.relative_to(root_dir))))

    files = sorted(root_dir.rglob("*_root-*.json"), key=order)
    by_dir: dict[Path, list[Path]] = {}
    for f in files:
        by_dir.setdefault(f.parent, []).append(f)
    n = 0
    for folder, fs in by_dir.items():
        rel = folder.relative_to(root_dir).parts
        gpath = top + tuple(_name(p) for p in rel[:-1]) if len(rel) > 1 else top
        gid = w.group(gpath)
        wkey = f"{code}.{rel[-1]}"
        work = w.work(gid, wkey, _name(rel[-1]), citation="segment")
        vid = None
        eid = None
        for f in fs:
            uid = f.name.split("_root")[0]
            root = json.loads(f.read_text())
            html_f = base / "html" / f.relative_to(base / "root").parent / f"{uid}_html.json"
            html = json.loads(html_f.read_text()) if html_f.exists() else None
            en = json.loads(trans[uid].read_text()) if uid in trans else None
            title_segs = [s for s in root if ":0." in s]
            title = (en or {}).get(title_segs[-1], "").strip() if title_segs and en else ""
            if not title and title_segs:
                title = root[title_segs[-1]].strip()
            label = f"{uid.upper()} · {title}" if title else uid.upper()
            if vid is None:
                vid = w.version(work, code, lang_label, lang, ORIGINAL, license=LICENSE, source=SOURCE)
            for segs in _paragraphs(root, html):
                ref = segs[0].split(":", 1)[1]
                w.passage(work, vid, uid, label, ref, _join(root, segs), "buddhism")
                if en:
                    t = _join(en, segs)
                    if t:
                        if eid is None:
                            who = "Brahmali" if "brahmali" in str(trans[uid]) else "Sujato"
                            eid = w.version(work, "en", f"English · Bhikkhu {who}", "en", ENGLISH,
                                            license=LICENSE, source=SOURCE)
                        w.passage(work, eid, uid, label, ref, t, "buddhism")
            n += 1
            if limit and n >= limit:
                return
