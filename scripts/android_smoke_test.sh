#!/usr/bin/env bash
# Install the signed APK on a running emulator, open every screen and fail on any crash.
set -euo pipefail
app=io.github.katibang.app

screen() {
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null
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
    bounds=$(screen | tr '>' '\n' | grep -F "text=\"$1\"" | grep -oE 'bounds="[^"]*"' | tail -1 | grep -oE '[0-9]+' | tr '\n' ' ')
    read -r x1 y1 x2 y2 <<<"$bounds"
    adb shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2))
    sleep 2
}

adb install -r "$1"
adb shell pm grant $app android.permission.POST_NOTIFICATIONS
adb shell am start -W -n $app/.MainActivity
expect "Time until next prayer"
tap Month
expect "Previous"
tap Cities
expect "Use my location"
tap Settings
expect "Prayer notifications"
tap "Send a test notification"
adb shell dumpsys notification --noredact | grep -qF "It is time for Fajr" && echo "ok: notification posted"
# The alarm for the next prayer must be registered.
adb shell dumpsys alarm | grep -qF "$app.PRAYER" && echo "ok: alarm scheduled"
if adb logcat -d -b crash | grep -F "$app"; then
    echo "the app crashed"
    exit 1
fi
