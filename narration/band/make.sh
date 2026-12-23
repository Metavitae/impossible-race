#!/bin/bash
# make.sh: the founder's chosen takes (Dec 22) -> the game's scores. Celebration = captain 2, credits = captain 1, the two roads = roads 3.
cd "$(dirname "$0")"; F=../../app/src/main/assets/film; L="alimiter=limit=0.95:level=false"; O="-ar 44100 -c:a libvorbis -q:a 5"
ffmpeg -v error -y -i chosen/captain_2.ogg -t 48.5 -af "volume=-0.6dB,$L" $O $F/captain_score.ogg &
ffmpeg -v error -y -i chosen/captain_1.ogg -t 49.5 -af "volume=-0.6dB,$L" $O $F/credits_score.ogg &
# the two roads: the take's own low opening twice first, so that its two great swells fall on "You will not see them." and "The enemy is not one of ours."
# (the take itself begins 10.52 s into the film: 6 s, then 6.72 s, each melted 1.1 s into the next)
ffmpeg -v error -y -i chosen/roads_3.ogg -filter_complex "[0]asplit=3[a][b][c];[a]atrim=0:6,afade=in:d=2[p];[b]atrim=0:6.72[r];[c]atrim=0:59.5[q];[p][r]acrossfade=d=1.1:c1=qsin:c2=qsin[pr];[pr][q]acrossfade=d=1.1:c1=qsin:c2=qsin,volume=3dB,$L" $O $F/roads_score.ogg &
wait
