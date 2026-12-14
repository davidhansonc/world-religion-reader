# World Religion Reader for Mac

The Mac app is the Android app's screens running on Compose for Desktop. It compiles the shared
code in `app/src/main/java` together with its own platform layer in `desktop/src/main/kotlin`
(the Android one is in `app/src/androidMain/java`). Both implement `PlatformApi.kt`: settings
files, SQLite (sqlite-jdbc here), file dialogs, the selection menu and opening links.

- Data lives in `~/Library/Application Support/World Religion Reader` (library, lexicons, chats,
  translations, settings).
- Select text in the reader and Control-click (right-click) it for Translate, Parse, Define,
  Explain and Lexicon.
- `religionreader://open?...` and `religionreader://goto?...` links open in the app.

## Build

The **Mac build** workflow builds an Apple Silicon disk image and publishes it to the `app`
release as `world-religion-reader-mac.dmg`. On a Mac with JDK 17:

    ./gradlew :desktop:run -PdesktopOnly=true             # run it
    ./gradlew :desktop:packageDmg -PdesktopOnly=true      # make a .dmg

The build is not notarized: the first time, Control-click the app and choose Open (or allow it in
System Settings > Privacy & Security).
