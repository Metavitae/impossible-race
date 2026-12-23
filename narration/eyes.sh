#!/bin/bash
# eyes.sh ACTIVITY SECONDS TAG : films one scene on the virtual phone (used by .github/workflows/eyes.yml)
K=com.metavitae.impossiblerace.beta; C=com.metavitae.impossiblerace; mkdir -p shots
adb install -r apk/*beta*.apk | tail -1; adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
adb root >/dev/null; sleep 3; adb wait-for-device; adb logcat -c; adb shell am start -W -n $K/$C.$1 --ez quiet true --ez alone true "${@:4}"; s=$(date +%s.%N)
while :; do t=$(echo "$(date +%s.%N) - $s" | bc); [ "$(echo "$t > $2" | bc)" = 1 ] && break; adb exec-out screencap -p > "shots/$3_$(printf %05.1f $t).png"; sleep 0.6; done
adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime|ImpossibleRace" | head -30
if [ "$3" = rivalstart ]; then for f in 1.2 3 5 7; do adb shell am force-stop $K; adb shell am start -W -n $K/$C.$1 --ei who 1 --ez quiet true --ez alone true --ef from $f >/dev/null; for k in 1 2 3 4 5 6 7 8 9 10; do adb exec-out screencap -p > "shots/from_${f}_$k.png"; sleep 0.4; done; done; fi
if [ "$1" = NamesActivity ]; then   # type real names, then look where they must appear
  shot(){ adb exec-out screencap -p > "shots/names_$1.png"; }
  tapon(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null; b=$(adb shell cat /sdcard/u.xml | tr '>' '\n' | grep -F "$1" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]*' | tr '\n' ' '); set -- $b; echo "tap $1 $b"; [ -z "$b" ] && { echo "NOT FOUND"; return 0; }; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 1.5; }
  tapon 'Name for Kessa Vane'; adb shell input text Ana; sleep 1; shot 90a_typing; adb shell input keyevent 4; sleep 1
  tapon 'Your name'; adb shell input text Luis; sleep 1; adb shell input keyevent 4; sleep 1; shot 90b_typed
  adb shell am force-stop $K   # a fresh start must still know them
  adb shell am start -W -n $K/$C.StarCaptainActivity --ez quiet true --ez alone true --ef from 26 >/dev/null; for k in 1 2 3 4 5 6 7 8; do sleep 1; shot 91_salute_$k; done
  adb shell am force-stop $K; adb shell am start -W -n $K/$C.EndingActivity --ez quiet true --ez alone true --ef from 12 >/dev/null; sleep 2; shot 93_credits
  adb shell am force-stop $K; adb shell am start -W -n $K/$C.HomeActivity | grep -i time; sleep 20; shot 94_home; tapon 'text="MORE'; shot 95_more; tapon 'PILOTS'; shot 96_pilots
  tapon 'character names back'; shot 97_reset
  # a friend who played Brann or whoever sits third: the credits must show the person as the character
  adb shell am force-stop $K; adb shell input keyevent 3; adb shell am start -W -n $K/$C.HomeActivity | grep -i time; sleep 20; tapon 'RACE A FRIEND'; shot 98a_friend; adb shell input swipe 1200 800 1200 300; sleep 1; shot 98b_friend
  adb shell am force-stop $K; P=/data/data/$K/shared_prefs/gp.xml; adb shell "[ -f $P ] || echo '<map></map>' > $P; sed -i -e 's#<map />#<map></map>#' -e 's#</map>#<string name=\"cast2\">Marta|Pepe</string></map>#' $P; chmod 666 $P; chown \$(stat -c %u:%g /data/data/$K) $P; restorecon $P"
  adb shell am start -W -n $K/$C.EndingActivity --ez quiet true --ez alone true --ef from 12 >/dev/null; sleep 2; shot 99_cast
  adb logcat -d | grep -E "ANR in|Reason:|Skipped [0-9]+ frames|Davey" | tail -15; adb shell 'cat /data/anr/* 2>/dev/null' | grep -A14 '"main" prio' | head -40
  adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime" | head -20
fi
