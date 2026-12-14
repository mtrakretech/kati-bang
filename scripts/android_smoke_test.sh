#!/usr/bin/env bash
# Install the signed APK on a running emulator, open every screen and fail on any crash.
set -euo pipefail
app=io.github.katibang.app

screen() {
    # A dump fails while the screen is still moving; never read a stale one.
    adb shell rm -f /sdcard/ui.xml
    for _ in 1 2 3 4 5; do
        adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
        adb shell test -f /sdcard/ui.xml && break
        sleep 2
    done
    adb shell cat /sdcard/ui.xml
}
expect() {
    for _ in 1 2 3 4 5 6; do
        if screen | grep -qF "$1"; then
            echo "ok: $1"
            return
        fi
        sleep 3
    done
    echo "missing on screen: $1"
    screen
    adb logcat -d -b crash
    exit 1
}
tap() {
    local bounds
    screen | grep -qF "text=\"$1\"" || { echo "nothing to tap: $1"; screen; exit 1; }
    bounds=$(screen | tr '>' '\n' | grep -F "text=\"$1\"" | grep -oE 'bounds="[^"]*"' | tail -1 | grep -oE '[0-9]+' | tr '\n' ' ')
    read -r x1 y1 x2 y2 <<<"$bounds"
    adb shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2))
    sleep 2
}

has() { adb shell "$1" | grep -qF "$2"; }
wait_for() { # command, text, description
    for _ in $(seq 1 40); do
        if has "$1" "$2"; then
            echo "ok: $3"
            return
        fi
        sleep 3
    done
    echo "failed: $3"
    adb logcat -d -b crash
    exit 1
}
scroll_to() {
    for _ in 1 2 3 4 5 6 7 8; do
        screen | grep -qF "text=\"$1\"" && return
        adb shell input swipe 500 1500 500 500 300
        sleep 1
    done
    echo "could not scroll to $1"
    exit 1
}

# Upgrading over the released 0.6.0 must work (same signing key).
curl -sSfL -o /tmp/old.apk https://github.com/mtrakretech/kati-bang/releases/download/v0.6.0/kati-bang-0.6.0.apk
adb install /tmp/old.apk
adb install -r "$1"
echo "ok: upgraded from 0.6.0"
adb shell pm grant $app android.permission.POST_NOTIFICATIONS
adb shell am start -W -n $app/.MainActivity

# First-run setup.
expect "Welcome to Kati Bang"
tap Next
expect "Use my location"
tap Next
expect "Make alarms reliable"
tap Start
expect "Time until next prayer"
wait_for "dumpsys notification --noredact" "id=2" "pinned notification"
wait_for "dumpsys alarm" "$app.PRAYER" "alarm scheduled"

# Every tab.
tap Calendar
expect "Tap for all times"
tap Alarms
expect "All alerts"
tap Quran
expect "Surahs"
tap Tools
expect "Qibla"
tap Settings
scroll_to "Language"

# A full alarm from the editor rings in a foreground service and can be stopped.
tap Today
scroll_to Asr
tap Asr
tap "Add alarm"
scroll_to "Test it now"
tap "Test it now"
wait_for "dumpsys activity services $app" "RingService" "alarm is ringing"
wait_for "dumpsys audio" "USAGE_ALARM" "playing on the alarm stream"
adb root
adb wait-for-device
adb shell am startservice -n $app/.RingService -a stop
sleep 2
scroll_to Save
tap Save

# The real thing: move the clock to just before a prayer and let the app's own alarm fire.
before() { # prayer id
    python3 - "$1" <<'PY'
import datetime, json, sys
data = json.load(open("data/prayer-times.json"))
erbil = next(c for c in data["cities"] if c["id"] == "Erbil")
day = next(d for m in erbil["months"] for d in m["days"] if d["date"] == "2026-12-20")
at = datetime.datetime.fromisoformat("2026-12-20T" + day["times"][sys.argv[1]] + ":00+03:00")
print(int(at.timestamp()) - 40)
PY
}
set_clock() {
    adb shell "date @$1"
    adb shell am broadcast -a android.intent.action.TIME_SET -n $app/.BootReceiver
}
adb shell settings put global auto_time 0
set_clock "$(before dhuhr)"
wait_for "dumpsys notification --noredact" "It is time for Dhuhr" "scheduled prayer notification fired"

# The saved full alarm, with the screen off, must open the full-screen page.
set_clock "$(before asr)"
adb shell input keyevent KEYCODE_SLEEP
wait_for "dumpsys activity activities" "RingActivity" "full-screen alarm opened"
sleep 3
tap Stop
sleep 3
if has "dumpsys activity services $app" "RingService"; then
    echo "failed: the alarm kept ringing after Stop"
    exit 1
fi
echo "ok: Stop ends the alarm"

if adb logcat -d -b crash | grep -F "$app"; then
    echo "the app crashed"
    exit 1
fi
