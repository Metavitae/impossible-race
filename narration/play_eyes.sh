#!/bin/bash
# play_eyes.sh LANG PART : the Google Play edition on a virtual phone, from its first start; pictures 1920x1080 (used by eyes.yml on this branch)
K=com.kithe.sixsunsgp; C=com.metavitae.impossiblerace; L=$1; mkdir -p shots; N=0
shot(){ N=$((N+1)); adb exec-out screencap -p > "shots/$L-$2$(printf %02d $N)_$1.png"; }
dump(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | tr '>' '\n'; }
tapon(){ local b; b=$(dump | grep -F "$1" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]*' | tr '\n' ' '); set -- "$1" $b; echo "tap '$1' at $2 $3 $4 $5"; [ -z "$2" ] && { echo "NOT FOUND: $1"; return 0; }; adb shell input tap $((($2+$4)/2)) $((($3+$5)/2)); sleep 2; }
go(){ adb shell am force-stop $K; adb shell am start -W -n $K/$C.$1 "${@:2}" | grep -iE "error|exception"; }
adb install -r apk/*Play*.apk | tail -1; adb shell wm size 1080x1920; adb shell wm density 420
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
echo "== installed:"; adb shell dumpsys package $K | grep -E "versionName|targetSdk|flags=" | head -4; adb shell dumpsys package $K | sed -n '/requested permissions/,/install permissions/p'
echo "== may another app open a screen inside the game? (must be denied)"; adb shell am start -n $K/$C.HomeActivity 2>&1 | grep -iE "denial|not exported|Starting"
adb root >/dev/null; sleep 3; adb wait-for-device; adb logcat -c
adb shell "mkdir -p /data/data/$K/shared_prefs; echo '<map><string name=\"language\">$L</string></map>' > /data/data/$K/shared_prefs/settings.xml; chown -R \$(stat -c %u:%g /data/data/$K) /data/data/$K/shared_prefs; restorecon -R /data/data/$K"
if [ "$2" = start ]; then
  adb shell monkey -p $K -c android.intent.category.LAUNCHER 1 >/dev/null; for i in 1 2 3 4 5 6; do sleep 4; shot intro; done
  adb shell input tap 960 540; sleep 4; shot after_tap; adb shell input tap 960 540; sleep 5; shot age
  tapon 'text="2"'; tapon 'text="5"'; [ $L = es ] && tapon 'text="SIGUIENTE"' || tapon 'text="NEXT"'; sleep 5; shot home
  echo "== words on Home:"; dump | grep -o 'text="[^"]\+"' | sort -u; adb shell input swipe 1100 200 1100 200 1500; sleep 2; shot home_held
  for a in SettingsActivity ScenesActivity GpActivity; do go $a; sleep 7; shot $a; done
  go FilmActivity --ei sun 2; for i in 1 2 3 4 5 6; do sleep 5; shot film; done
elif [ "$2" = first ]; then   # the very first race: nothing may start before "Got it"
  adb shell "echo '<map><boolean name=\"tutorial\" value=\"true\"/></map>' > /data/data/$K/shared_prefs/app.xml; chown \$(stat -c %u:%g /data/data/$K) /data/data/$K/shared_prefs/app.xml; restorecon /data/data/$K/shared_prefs/app.xml"
  go RaceActivity --ez space true --ei gp 0; for i in $(seq 1 8); do sleep 3; shot card; done
  [ $L = es ] && tapon 'text="Entendido"' || tapon 'text="Got it"'; for i in $(seq 1 10); do sleep 1; shot after; done
  go FilmActivity --ei sun 2; sleep 24; for i in $(seq 1 14); do sleep 1; shot film; done
else
  adb shell "echo '<map><boolean name=\"howto\" value=\"true\"/><boolean name=\"tutorial\" value=\"true\"/><boolean name=\"moonSeen\" value=\"true\"/></map>' > /data/data/$K/shared_prefs/app.xml; chown \$(stat -c %u:%g /data/data/$K) /data/data/$K/shared_prefs/app.xml; restorecon /data/data/$K/shared_prefs/app.xml"
  if [ $2 = party ]; then go RaceActivity --ez party true --ez space true; else go RaceActivity --ez space true --ez auto true --ei gp $2; fi
  sleep 6; for i in $(seq 1 6); do sleep 1; shot table; done
  adb shell input tap 150 130; for i in $(seq 1 16); do sleep 1.2; shot chase; done
  adb shell input keyevent 4; sleep 6; shot after_back
  adb shell 'ls -l /data/anr; for f in /data/anr/*; do grep -A28 "\"main\" prio" $f | head -45; done' 
fi
echo "== files left where other apps can see them (must be none):"; adb shell 'find /sdcard/Download /sdcard/Documents /sdcard/Movies /sdcard/Pictures -type f'
echo "== crashes (must be none):"; adb logcat -d | grep -E "FATAL EXCEPTION|ANR in|E AndroidRuntime" | head -30
echo "== end"
