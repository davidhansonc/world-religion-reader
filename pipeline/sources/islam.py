"""The Qur'an and the hadith collections, from fawazahmed0/quran-api and fawazahmed0/hadith-api (GitHub)."""
from __future__ import annotations

import net
from db import ENGLISH, ORIGINAL, Writer

TOP = "Islam"
QURAN = "https://raw.githubusercontent.com/fawazahmed0/quran-api/1"
HADITH = "https://raw.githubusercontent.com/fawazahmed0/hadith-api/1"

# edition -> (version key, label, language, kind, license)
QURAN_EDITIONS = [
    ("ara-quranuthmanihaf", "uthmani", "Arabic · Uthmani script (Hafs)", "ar", ORIGINAL, "Tanzil Project text, CC BY 3.0 (unmodified)"),
    ("ara-quransimple", "simple", "Arabic · Simple script", "ar", ORIGINAL, "Tanzil Project text, CC BY 3.0 (unmodified)"),
    ("ara-quran-la", "translit", "Arabic · Transliteration", "ar", ORIGINAL, "Tanzil Project"),
    ("eng-mohammedmarmadu", "pickthall", "English · Pickthall 1930", "en", ENGLISH, "Public domain"),
    ("eng-yusufaliorig", "yusufali", "English · Yusuf Ali 1934 (original edition)", "en", ENGLISH, "Public domain (1934 edition)"),
    ("eng-edwardhenrypalm", "palmer", "English · Palmer 1880", "en", ENGLISH, "Public domain"),
    ("eng-johnmedowsrodwe", "rodwell", "English · Rodwell 1861", "en", ENGLISH, "Public domain"),
    ("eng-georgesale", "sale", "English · Sale 1734", "en", ENGLISH, "Public domain"),
]

# collection -> (title, native title, short description)
HADITH_COLLECTIONS = [
    ("bukhari", "Sahih al-Bukhari", "صحيح البخاري", "The collection of al-Bukhari (d. 870), the most respected Sunni hadith collection."),
    ("muslim", "Sahih Muslim", "صحيح مسلم", "The collection of Muslim ibn al-Hajjaj (d. 875)."),
    ("abudawud", "Sunan Abu Dawud", "سنن أبي داود", "The collection of Abu Dawud al-Sijistani (d. 889)."),
    ("tirmidhi", "Jami' at-Tirmidhi", "جامع الترمذي", "The collection of al-Tirmidhi (d. 892)."),
    ("nasai", "Sunan an-Nasa'i", "سنن النسائي", "The collection of al-Nasa'i (d. 915)."),
    ("ibnmajah", "Sunan Ibn Majah", "سنن ابن ماجه", "The collection of Ibn Majah (d. 887)."),
    ("malik", "Muwatta Malik", "موطأ مالك", "The Muwatta of Malik ibn Anas (d. 795), the earliest surviving collection."),
    ("nawawi", "Forty Hadith of an-Nawawi", "الأربعون النووية", "Forty-two hadith gathered by al-Nawawi (d. 1277)."),
    ("qudsi", "Forty Hadith Qudsi", "الأحاديث القدسية", "Sayings in which the Prophet relates the words of God."),
    ("dehlawi", "Forty Hadith of Shah Waliullah", "الأربعون للدهلوي", "Forty hadith gathered by Shah Waliullah Dehlawi (d. 1762)."),
]
HADITH_LICENSE = "From the hadith-api collection (sunnah.com texts); Arabic public domain"


def load_quran(w: Writer):
    info = net.fetch_json(f"{QURAN}/info.json")
    chapters = {c["chapter"]: c for c in info["chapters"]} if info else {}
    gid = w.group((TOP,), info={TOP: "The Qur'an, the hadith collections and other texts of Islam."})
    work = w.work(gid, "quran", "The Qur'an", title_native="القرآن الكريم", citation="surah.ayah",
                  info="The scripture of Islam in 114 surahs. Arabic text of the Tanzil Project, with public-domain English translations.")
    for edition, key, label, lang, kind, lic in QURAN_EDITIONS:
        data = net.fetch_json(f"{QURAN}/editions/{edition}.min.json")
        if not data:
            continue
        vid = w.version(work, key, label, lang, kind, license=lic, source="github.com/fawazahmed0/quran-api",
                        rtl=lang == "ar" and key != "translit")
        for v in data["quran"]:
            c = v["chapter"]
            ch = chapters.get(c, {})
            name = f"{c}. {ch.get('name', '')}" + (f" ({ch['englishname']})" if ch.get("englishname") else "")
            w.passage(work, vid, str(c), name.strip(), str(v["verse"]), v["text"], "quran")


def load_hadith(w: Writer):
    gid = w.group((TOP, "Hadith"))
    for coll, title, native, about in HADITH_COLLECTIONS:
        ara = net.fetch_json(f"{HADITH}/editions/ara-{coll}.min.json")
        eng = net.fetch_json(f"{HADITH}/editions/eng-{coll}.min.json")
        if not ara and not eng:
            continue
        meta = (ara or eng)["metadata"]
        sections = meta.get("sections", {})
        work = w.work(gid, f"hadith.{coll}", title, title_native=native, info=about, citation="book.hadith")
        for data, key, label, lang, kind in ((ara, "ar", "Arabic", "ar", ORIGINAL),
                                             (eng, "en", "English", "en", ENGLISH)):
            if not data:
                continue
            vid = w.version(work, key, label, lang, kind, license=HADITH_LICENSE,
                            source="github.com/fawazahmed0/hadith-api")
            for h in data["hadiths"]:
                book = str(h.get("reference", {}).get("book") or 0)
                if book == "0" and len(sections) > 2:
                    continue
                name = sections.get(book) or ""
                label_b = f"Book {book}" + (f" · {name}" if name else "") if len(sections) > 2 else title
                text = h["text"]
                grades = ", ".join(f"{g['name']}: {g['grade']}" for g in h.get("grades") or [] if g.get("grade"))
                if grades and key == "en":
                    text = f"{text}\n[{grades}]"
                num = h["hadithnumber"]
                ref = str(int(num)) if float(num).is_integer() else str(num)
                w.passage(work, vid, book, label_b, ref, text, "hadith")
