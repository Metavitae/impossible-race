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
go 01home 9 HomeActivity; go 02settings 4 SettingsActivity; adb shell input swipe 1200 900 1200 200 200; sleep 1; shot 03settings2
go 04choose 5 ChooseActivity; go 05phones 4 PhonesActivity; go 06gp 6 GpActivity; go 07scenes 5 ScenesActivity
go 08race 12 RaceActivity --ez space true --ei ship 3; for i in 1 2 3 4 5; do sleep 3; shot 09race$i; done
adb shell am force-stop $P; go 10credits 20 EndingActivity; go 11film 14 CinemaActivity --es mode origin
adb shell am force-stop $P; pref settings "<string name=\"language\">en</string>"; go 12homeEN 9 HomeActivity; go 13settingsEN 4 SettingsActivity
adb logcat -d | grep -E "FATAL|AndroidRuntime|es.txt" | head -40 > shots/crash.txt; cat shots/crash.txt; true
