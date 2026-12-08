# Kati Bang · کاتەکانی بانگ

Prayer times and a next-prayer countdown for Linux (GNOME), in Sorani Kurdish and English.

- Official Amozhgary timetables for 51 cities in Iraq and the Kurdistan Region
- 93 more cities in 41 countries with astronomically calculated times
- GNOME panel item showing the next prayer and time remaining (right-click: Show, Quit, Force stop)
- Notifications at each prayer time and reminders minutes before
- Today view, monthly timetable with Hijri dates, and full control over what is shown
- Kurdish and Arabic text in the Zain font

## Install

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

Timetables: [Amozhgary](https://amozhgary.tv/bang). Fonts: Zain and IBM Plex Sans (SIL Open Font License).
