#!/bin/bash
# go.sh <label> <planet> <shot:time:camera>...   real game drawing code -> pictures
H=~/SixSuns-newlook-2026-12-23/rig; R=~/ImpossibleRace; J=app/src/main/java/com/metavitae/impossiblerace; cd $R; mkdir -p $H/pics $H/out/k
L=$1; shift
X=$(ls $R/$J/Toon*.kt 2>/dev/null)
if [ -z "$NOBUILD" ]; then ~/tools-kotlin-2026-11-06/kotlinc/bin/kotlinc $J/Scene.kt $J/Models.kt $J/Sky.kt $J/SunPainter.kt $X $H/Shot.kt $H/Hook.kt engine/src/main/java -cp $H/out/stub -d $H/out/k -Xno-call-assertions 2>&1 | grep -E "error" | head -20; [ ${PIPESTATUS[0]} = 0 ] || exit 1
[ -d $H/out/e ] || { mkdir -p $H/out/e; }; javac -nowarn -d $H/out/e $(find engine/src/main/java -name "*.java") 2>&1 | grep error; fi
java -Xmx900m -cp $H/out/k:$H/out/e:$H/out/stub:$HOME/tools-kotlin-2026-11-06/kotlinc/lib/kotlin-stdlib.jar com.metavitae.impossiblerace.ShotKt $H/out/f "$@" && cd $H && timeout 90 node shoot.js $L
