# World Religion Reader

An Android and Mac reader for ancient Near Eastern texts in their original languages, with their ancient
translations and modern English translations where open ones exist, read side by side.
Where there is no English, Claude (with your own Anthropic API key) translates a passage or a whole
chapter into English or first-century Koine Greek, and the translations are saved on the device.

## What's in the library

- Hebrew Bible: Westminster Leningrad Codex, with the Septuagint, Vulgate, Peshitta, Targums
  (Onkelos, Jonathan, Jerusalem, Neofiti and others from Sefaria), Dead Sea Scrolls readings,
  and JPS 1917, Brenton, Douay-Rheims and Etheridge in English. Deuterocanonical books with LXX,
  Vulgate, Peshitta, Brenton and Douay-Rheims.
- Dead Sea Scrolls (non-biblical and biblical), line by line.
- Rabbinic literature from Sefaria: Mishnah, Tosefta, both Talmuds, halakhic midrash, Midrash Rabbah
  and more, with English where an open translation exists.
- Coptic (in Coptic script) from Coptic SCRIPTORIUM: the Sahidic and Bohairic Old Testament as
  versions of the Bible books, the Bohairic New Testament, Shenoute and Besa, the Gospel of Thomas,
  Pistis Sophia, lives of saints and martyrs, homilies and papyri, with English where it exists.
- Cuneiform: ORACC projects (Akkadian, Sumerian and more, with English), the ETCSL corpus of
  Sumerian literature (with translations), and CDLI transliterations. Each text is also shown in
  cuneiform signs, generated from the transliteration with the ORACC Sign List (CC0) and displayed
  with the bundled Noto Sans Cuneiform font.

Each version shows its source and license in the reader's Versions panel. Some sources are
CC BY-NC (non-commercial).

## How it is built

- `pipeline/` downloads the sources (`fetch.sh`) and builds one SQLite file (`build_db.py`).
  The **Build library** workflow runs it monthly and publishes `wrr.db.gz` and `manifest.json`
  to the `library` release. The app downloads the library from there on first launch.
- `app/` is the Android app (Kotlin, Jetpack Compose). The **Android build** workflow builds a
  debug APK and publishes it to the `app` release (`world-religion-reader.apk`).
- `desktop/` is the Mac app: the same screens on Compose for Desktop (see `desktop/README.md`).
  The **Mac build** workflow publishes `world-religion-reader-mac.dmg` to the `app` release.

While this repository is private, the app needs a GitHub token (Settings, or the first-launch
screen) to download the library.
