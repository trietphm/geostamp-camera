#!/usr/bin/env bash
# Drives the debug build on a running emulator and saves store screenshots into ./screenshots.
# Used by .github/workflows/screenshots.yml, also works locally with one emulator attached.
set -euo pipefail

PKG=io.github.trietphm.geostamp
APK=${APK:-app/build/outputs/apk/debug/app-debug.apk}
OUT=${OUT:-screenshots}
NOTE=${NOTE:-Site A: roof inspection}
# Demo location: Golden Gate Bridge viewpoint (longitude latitude altitude).
LNG=${LNG:--122.4783}
LAT=${LAT:-37.8199}
ALT=${ALT:-67}

mkdir -p "$OUT"

shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "saved $OUT/$1.png"; }

# Tap the center of the first UI node whose text or content-desc equals $1.
tap() {
  local xy
  for _ in 1 2 3 4 5; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    xy=$(adb exec-out cat /sdcard/ui.xml | python3 -c '
import re, sys
want = sys.argv[1]
for node in re.findall(r"<node [^>]*>", sys.stdin.read()):
    attrs = dict(re.findall(r"([\w-]+)=\"([^\"]*)\"", node))
    if want in (attrs.get("text"), attrs.get("content-desc")):
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", attrs["bounds"]))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
' "$1")
    if [ -n "$xy" ]; then adb shell input tap $xy; return 0; fi
    sleep 2
  done
  echo "Could not find \"$1\" on screen" >&2
  return 1
}

gps() { adb emu geo fix "$LNG" "$LAT" "$ALT" >/dev/null; }

# Match the device time zone to the demo location (emulator images allow adb root).
TZ_ID=${TZ_ID:-America/Los_Angeles}
adb root >/dev/null && adb wait-for-device
adb shell settings put global auto_time_zone 0
adb shell setprop persist.sys.timezone "$TZ_ID"
adb shell date

# Clean status bar.
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
demo enter
demo clock -e hhmm "$(adb shell date +%H%M | tr -d "\r")"
demo battery -e level 100 -e plugged false
demo network -e wifi show -e level 4 -e fully true
demo network -e mobile show -e datatype none -e level 4 -e fully true
demo notifications -e visible false

# Install with all runtime permissions granted, then seed the note before first launch.
adb install -r -g "$APK"
PREFS="<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name=\"note\">$NOTE</string></map>"
B64=$(printf '%s' "$PREFS" | base64 -w0)
adb shell "echo $B64 | base64 -d | run-as $PKG sh -c 'mkdir -p shared_prefs && cat > shared_prefs/settings.xml'"

gps
adb shell am start -W -n "$PKG/.MainActivity" >/dev/null
# Keep feeding fixes while the app warms up and reverse geocodes the address.
for _ in $(seq 1 10); do gps; sleep 2; done

# 1: camera screen with the live stamp
shot 1

# 2: the saved photo with the stamp burned in
tap "Take photo"
sleep 6
PHOTO=$(adb shell ls -t /sdcard/Pictures/GeoStamp/ | tr -d '\r' | head -1)
adb pull "/sdcard/Pictures/GeoStamp/$PHOTO" "$OUT/2.jpg" >/dev/null
echo "saved $OUT/2.jpg ($PHOTO)"

# 3: editing the note
tap "Edit note"
sleep 2
shot 3
adb shell input keyevent KEYCODE_BACK
