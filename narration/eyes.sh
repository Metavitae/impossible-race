#!/bin/bash
# eyes.sh ACTIVITY SECONDS TAG : films one scene on the virtual phone (used by .github/workflows/eyes.yml)
K=com.metavitae.impossiblerace.beta; C=com.metavitae.impossiblerace; mkdir -p shots
adb install -r apk/*beta*.apk | tail -1; adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
adb logcat -c; adb shell am start -W -n $K/$C.$1 --ez quiet true --ez alone true $4 $5 $6; s=$(date +%s.%N)
while :; do t=$(echo "$(date +%s.%N) - $s" | bc); [ "$(echo "$t > $2" | bc)" = 1 ] && break; adb exec-out screencap -p > "shots/$3_$(printf %05.1f $t).png"; sleep 0.6; done
adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime|ImpossibleRace" | head -30
