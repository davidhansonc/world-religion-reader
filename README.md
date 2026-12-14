# World Religion Reader

An Android and Mac reader for the scriptures of the world's religions (besides Judaism and Christianity,
which have their own reader) in their original languages, with open English translations side by side.
Where there is no English, Claude (with your own Anthropic API key) translates a passage or a whole
chapter into English or first-century Koine Greek, and the translations are saved on the device.
Bookmarks (with notes) are kept on the device too, and can be exported and imported.

## What's in the library

- Islam: the Qur'an (Arabic, transliteration; Pickthall, Yusuf Ali 1934, Palmer, Rodwell, Sale) and the
  hadith collections (Bukhari, Muslim, Abu Dawud, Tirmidhi, Nasa'i, Ibn Majah, Muwatta, forty-hadith books)
  in Arabic and English.
- Latter-day Saints: Book of Mormon, Doctrine and Covenants, Pearl of Great Price.
- Buddhism: the Pali Canon with Sujato's and Brahmali's English (CC0), and the Chinese Agamas.
- Hinduism: Rigveda (Devanagari, Latin, Griffith), Atharvaveda, Yajurveda, Samaveda (Griffith), Bhagavad Gita,
  Valmiki Ramayana, Mahabharata (critical edition), Ramcharitmanas.
- Sikhism: Guru Granth Sahib, Dasam Granth, Sarbloh Granth, Bhai Gurdas, Bhai Nand Lal, with English.
- Confucianism and Daoism: Analects (with Legge), Mencius, Great Learning, Doctrine of the Mean, Book of Odes,
  Daodejing (with Legge).

Each version shows its source and license in the reader's Versions panel.

## How it is built

- `pipeline/` downloads the sources (`fetch.sh`) and builds one SQLite file (`build_db.py`).
  The **Build library** workflow runs it monthly and publishes `wrr.db.gz` and `manifest.json`
  to the `library` release. The app downloads the library from there on first launch.
- `app/` is the Android app (Kotlin, Jetpack Compose). The **Android build** workflow builds a
  debug APK and publishes it to the `app` release (`world-religion-reader.apk`).
- `desktop/` is the Mac app: the same screens on Compose for Desktop (see `desktop/README.md`).
  The **Mac build** workflow publishes `world-religion-reader-mac.dmg` to the `app` release.


