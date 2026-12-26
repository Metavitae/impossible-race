#!/bin/bash
# Spanish screens on a virtual phone
P=com.metavitae.impossiblerace.beta; C=com.metavitae.impossiblerace; mkdir -p shots
adb install -r app/build/outputs/apk/beta/debug/app-beta-debug.apk
adb shell wm size 1080x2400; adb shell wm density 400; adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
pref(){ echo "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map>$2</map>" | adb shell "run-as $P sh -c 'mkdir -p shared_prefs; cat > shared_prefs/$1.xml'"; }
adb shell am start -n $P/$C.IntroActivity >/dev/null; sleep 8; adb shell am force-stop $P
pref settings "<string name=\"language\">es</string>"; pref age "<int name=\"age\" value=\"40\" /><long name=\"at\" value=\"$(date +%s)000\" />"; pref app "<boolean name=\"tutorial\" value=\"true\" />"
shot(){ adb exec-out screencap -p > shots/$1.png; }
go(){ n=$1; w=$2; shift 2; adb shell am start -n $P/$C."$@" >/dev/null; sleep $w; shot $n; }
Z='<int name="pilotShip" value="0" /><int name="race" value="6" /><string name="points">52,60,41,33,20,12</string><int name="money" value="1800" /><string name="parts">1,0,2,0,0</string><string name="partSun">0,-1,1,-1,-1</string><int name="lastPrize" value="400" /><int name="lastLeapBonus" value="120" /><int name="lastBendBonus" value="60" /><string name="result">1,1,151.2;0,2,153.4;2,3,155.0;3,4,158.1;4,5,160.2;5,6,-1.0</string>'
pref gp "$Z"
tapon(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | tr '>' '\n' | grep -m1 "text=\"$1" | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' | { read a b c d; [ -n "$a" ] && adb shell input tap $(((a+c)/2)) $(((b+d)/2)); }; sleep 2; }
adb shell wm density 440
for pl in "2 0 heavy" "2 4 light"; do set -- $pl; adb shell am force-stop $P; pref app "<boolean name=\"howto\" value=\"true\" /><boolean name=\"tutorial\" value=\"true\" /><int name=\"sun\" value=\"$1\" /><int name=\"planetIdx\" value=\"$2\" /><float name=\"sizeM\" value=\"2.0\" />"
adb shell am start -n $P/$C.RaceActivity --ez space true --ez auto true --ei ship 3 >/dev/null; sleep 12; shot ${3}00; adb shell input tap 420 250; sleep 1
for i in $(seq 10 45); do shot $3$i; sleep 0.3; done; adb shell input tap 420 250; sleep 2; for i in 50 51 52 53 54 55; do shot $3$i; sleep 1; done; done
adb logcat -d | grep -E "FATAL|es.txt|impossiblerace.*Exception" | head -40 > shots/crash.txt; cat shots/crash.txt; true
