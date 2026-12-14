# Kati Bang · کاتەکانی بانگ

Prayer times and a next-prayer countdown for Linux (GNOME) and Android, in Sorani Kurdish and English.

- Official Amozhgary timetables for 51 cities in Iraq and the Kurdistan Region
- 93 more cities in 41 countries with astronomically calculated times
- GNOME panel item showing the next prayer and time remaining (right-click: Show, Quit, Force stop)
- Notifications at each prayer time and reminders minutes before, with its own sounds
- Separate panel settings for each monitor
- Android: unlimited alarms per prayer, own sounds, full-screen alarms, widget, Qibla, tasbih, prayer tracker and JSON timetable upload
- Android: Quran reader with search, juz, bookmarks, translations and recitation; English, Arabic and Kurdish throughout; 16 fonts; updates itself from GitHub releases
- Today view, monthly timetable with Hijri dates, and full control over what is shown
- Kurdish and Arabic text in the Zain font

## Android

Download `kati-bang-*.apk` from [Releases](https://github.com/mtrakretech/kati-bang/releases/latest) and open it on your phone (Android 8 or newer).
Build it with `cd android && ./gradlew assembleRelease`; set `KEYSTORE_FILE`, `KEYSTORE_PASSWORD` and `KEY_ALIAS` to sign it.

## Install on Linux

Download the latest `kati-bang-*-linux-x86_64.tar.gz` from Releases, then:

```bash
tar xzf kati-bang-*-linux-x86_64.tar.gz
cd kati-bang-*-linux-x86_64
./linux/install.sh
```

Log out and back in once so GNOME loads the panel extension.

## Uninstall

```bash
./linux/uninstall.sh          # keep settings
./linux/uninstall.sh --purge  # also remove settings and cache
```

## Build from source

Requires Rust (edition 2024) and `python3` + `curl` for timetable refreshes.

```bash
cargo build --release
./linux/install.sh
./linux/package.sh   # creates dist/kati-bang-<version>-linux-<arch>.tar.gz
```

## Credits

Timetables: [Amozhgary](https://amozhgary.tv/bang).
Quran text: [Tanzil Project](https://tanzil.net) (Simple text, used unchanged under its terms).
Translations (downloaded on request): [quran-api](https://github.com/fawazahmed0/quran-api). Recitations (streamed): [EveryAyah](https://everyayah.com).
Fonts, all under the SIL Open Font License: Zain, IBM Plex Sans and IBM Plex Sans Arabic, Vazirmatn, Noto Kufi Arabic, Noto Naskh Arabic, Cairo, Rubik, Amiri Quran, Scheherazade New, Inter, Poppins, Manrope, Outfit, Plus Jakarta Sans and Lexend.
