#!/bin/bash
# make.sh: the founder's chosen takes (Dec 22) -> the game's scores. Celebration = captain 2, credits = captain 1, the two roads = roads 3.
cd "$(dirname "$0")"; F=../../app/src/main/assets/film; L="alimiter=limit=0.95:level=false"; O="-ar 44100 -c:a libvorbis -q:a 5"
ffmpeg -v error -y -i chosen/captain_2.ogg -t 48.5 -af "volume=-0.6dB,$L" $O $F/captain_score.ogg &
ffmpeg -v error -y -i chosen/captain_1.ogg -t 49.5 -af "volume=-0.6dB,$L" $O $F/credits_score.ogg &
# the two roads: the take's own low opening first, so that its two great swells fall on "You will not see them." and "The enemy is not one of ours."
ffmpeg -v error -y -i chosen/roads_3.ogg -filter_complex "[0]asplit[a][b];[a]atrim=0:8,afade=in:d=2[p];[b]atrim=0:59.5[q];[p][q]acrossfade=d=1.1:c1=qsin:c2=qsin,volume=3dB,$L" $O $F/roads_score.ogg &
wait
