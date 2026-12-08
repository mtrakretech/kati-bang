#!/usr/bin/env bash
# Remove Kati Bang for the current user. --purge also deletes settings and cache.
# The Zain font is kept (it is a normal user font); pass --fonts to remove it too.
set -euo pipefail

prefix="$HOME/.local"
data_home="${XDG_DATA_HOME:-$prefix/share}"
config_home="${XDG_CONFIG_HOME:-$HOME/.config}"
cache_home="${XDG_CACHE_HOME:-$HOME/.cache}"
app_id=io.github.katibang.KatiBang
extension=kati-bang@katibang.github.io
purge=false
fonts=false
for arg in "$@"; do
    case "$arg" in
        --purge) purge=true ;;
        --fonts) fonts=true ;;
        *) printf 'Unknown option: %s\n' "$arg" >&2; exit 2 ;;
    esac
done

# Stop the running app without leaving a "user quit" marker behind.
pkill -x kati-bang 2>/dev/null || true

if command -v gnome-extensions >/dev/null; then
    gnome-extensions disable "$extension" 2>/dev/null || true
    gnome-extensions uninstall "$extension" 2>/dev/null || true
fi
rm -rf -- "$data_home/gnome-shell/extensions/$extension"
rm -f -- "$prefix/bin/kati-bang" \
    "$data_home/applications/$app_id.desktop" \
    "$data_home/icons/hicolor/256x256/apps/$app_id.png" \
    "$config_home/autostart/$app_id.desktop"
rm -rf -- "$prefix/share/kati-bang"
if $purge; then
    rm -rf -- "$config_home/kati-bang" "$cache_home/kati-bang"
fi
if $fonts; then
    rm -f -- "$data_home/fonts/Zain/Zain-Regular.ttf" "$data_home/fonts/Zain/Zain-Bold.ttf"
    command -v fc-cache >/dev/null && fc-cache -f "$data_home/fonts" >/dev/null || true
fi
command -v update-desktop-database >/dev/null && update-desktop-database "$data_home/applications" 2>/dev/null || true
printf "%s\n" "Kati Bang removed."
