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
go 01gp 7 GpActivity; adb shell uiautomator dump /sdcard/u.xml >/dev/null
tapon(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | tr '>' '\n' | grep -m1 "text=\"$1" | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' | { read a b c d; [ -n "$a" ] && adb shell input tap $(((a+c)/2)) $(((b+d)/2)); }; sleep 2; }
tapon PREMIOS; shot 02prizes; adb shell input swipe 960 900 960 200 200; sleep 1; tapon MERCADO; shot 03market
adb shell am force-stop $P
adb shell am start -n $P/$C.RaceActivity --ez space true --ei ship 3 >/dev/null; sleep 12; adb shell input tap 960 818; sleep 1; adb shell "input tap 1810 533; input tap 1810 533"; sleep 1; adb shell input tap 264 156; sleep 1
for i in $(seq 10 33); do shot 04race$i; sleep 0.5; [ $((i%4)) = 0 ] && adb shell input tap 155 640; done
adb shell am force-stop $P; adb shell am start -n $P/$C.RaceActivity --ez space true --ez tutorial true >/dev/null; sleep 12; shot 05lesson
adb shell am force-stop $P; go 06home 7 HomeActivity; tapon "RETA AMIGOS"; shot 07friends; adb shell input keyevent BACK; go 06home 5 HomeActivity; tapon PR; shot 08practice
adb logcat -d | grep -E "FATAL|AndroidRuntime|es.txt" | head -40 > shots/crash.txt; cat shots/crash.txt; true
