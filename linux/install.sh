#!/usr/bin/env bash
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
prefix="$HOME/.local"
data_home="${XDG_DATA_HOME:-$prefix/share}"
app_id=io.github.katibang.KatiBang
extension=kati-bang@katibang.github.io
binary="${1:-$root/target/release/kati-bang}"

install -Dm755 "$binary" "$prefix/bin/kati-bang"
install -Dm755 "$root/scripts/scrape_prayer_times.py" "$prefix/share/kati-bang/scrape_prayer_times.py"
install -Dm644 "$root/assets/kati-bang.png" "$data_home/icons/hicolor/256x256/apps/$app_id.png"
install -Dm644 "$root/assets/OFL.txt" "$prefix/share/kati-bang/OFL.txt"
install -Dm644 "$root/assets/Zain-OFL.txt" "$prefix/share/kati-bang/Zain-OFL.txt"
# Zain is used by the panel label (the app embeds its own copy).
install -Dm644 "$root/assets/Zain-Regular.ttf" "$data_home/fonts/Zain/Zain-Regular.ttf"
install -Dm644 "$root/assets/Zain-Bold.ttf" "$data_home/fonts/Zain/Zain-Bold.ttf"
command -v fc-cache >/dev/null && fc-cache -f "$data_home/fonts" >/dev/null || true

mkdir -p "$data_home/applications"
escaped="${prefix//\\/\\\\}"
escaped="${escaped//\"/\\\"}"
escaped="${escaped//%/%%}"
cat > "$data_home/applications/$app_id.desktop" <<DESKTOP
[Desktop Entry]
Type=Application
Name=Kati Bang
Name[ckb]=کاتەکانی بانگ
Comment=Prayer times and next prayer countdown
Exec="$escaped/bin/kati-bang"
Icon=$app_id
Categories=Utility;
StartupNotify=true
Terminal=false
DESKTOP

# Start hidden at login so the panel countdown is always available.
mkdir -p "${XDG_CONFIG_HOME:-$HOME/.config}/autostart"
cat > "${XDG_CONFIG_HOME:-$HOME/.config}/autostart/$app_id.desktop" <<DESKTOP
[Desktop Entry]
Type=Application
Name=Kati Bang
Exec="$escaped/bin/kati-bang" --background
Icon=$app_id
DESKTOP

if [[ ${XDG_CURRENT_DESKTOP:-} == *GNOME* ]] && command -v gnome-extensions >/dev/null; then
    temporary="$(mktemp -d)"
    trap 'rm -rf -- "$temporary"' EXIT
    gnome-extensions pack "$root/linux/extension" --out-dir="$temporary"
    gnome-extensions install --force "$temporary/$extension.shell-extension.zip"
    # A previous "gnome-extensions disable" puts the UUID on the disabled list, which
    # overrides enabled-extensions; take it off so the panel item actually loads.
    gjs -c '
        const settings = new imports.gi.Gio.Settings({schema_id: "org.gnome.shell"});
        const uuid = ARGV[0];
        const disabled = settings.get_strv("disabled-extensions");
        if (disabled.includes(uuid))
            settings.set_strv("disabled-extensions", disabled.filter(item => item !== uuid));
        imports.gi.Gio.Settings.sync();
    ' "$extension" || true
    if ! gnome-extensions enable "$extension"; then
        gjs -c '
            const settings = new imports.gi.Gio.Settings({schema_id: "org.gnome.shell"});
            const uuid = ARGV[0];
            const enabled = settings.get_strv("enabled-extensions");
            if (!enabled.includes(uuid))
                settings.set_strv("enabled-extensions", [...enabled, uuid]);
            imports.gi.Gio.Settings.sync();
        ' "$extension"
        printf '%s\n' 'GNOME needs a new login session to discover the panel extension.'
    fi
fi
