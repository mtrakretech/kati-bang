#!/usr/bin/env bash
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd -- "$root"
version="$(sed -n 's/^version = "\(.*\)"$/\1/p' Cargo.toml)"
name="kati-bang-$version-linux-$(uname -m)"
temporary="$(mktemp -d)"
trap 'rm -rf -- "$temporary"' EXIT
staging="$temporary/$name"
mkdir -p "$staging"/{assets,linux,scripts,target/release} dist
install -m755 target/release/kati-bang "$staging/target/release/kati-bang"
install -m755 linux/install.sh linux/uninstall.sh "$staging/linux/"
install -m755 scripts/scrape_prayer_times.py "$staging/scripts/scrape_prayer_times.py"
install -m644 assets/{kati-bang.png,OFL.txt,Zain-OFL.txt,Zain-Regular.ttf,Zain-Bold.ttf} "$staging/assets/"
cp -R linux/extension "$staging/linux/extension"
tar -czf "dist/$name.tar.gz" -C "$temporary" "$name"
(
    cd dist
    sha256sum "$name.tar.gz" > "$name.tar.gz.sha256"
)
printf '%s\n' "dist/$name.tar.gz"
