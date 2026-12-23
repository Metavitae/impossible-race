#!/bin/bash
# Six Suns GP · 60 s promo "the sizes of the tracks" (2026-11-19). Footage = founder's REC/screen videos in Drive Art/Videos.
# Story: ON A TABLE -> ACROSS THE BAR -> DOWN THE STREET (the Sun rises, Zarathustra) -> AT SHIP LEVEL -> logo.
# Cinema frame 1920x872 inside 1920x1080 (keeps every game button out of the picture). Music: score_promo.py.
# Usage: build_promo.sh WORKDIR OUT.mp4
set -euo pipefail
W="$1"; OUT="$2"; mkdir -p "$W/seg"
V="/mnt/chromeos/shared/GoogleDrive/MyDrive/One_ring/03_Projects/Impossible Race/Art/Videos"
HERE="$(cd "$(dirname "$0")" && pwd)"
F_T="$W/font/Orbitron.ttf"; F_C="$W/font/Michroma.ttf"
LOGO="$HOME/ImpossibleRace/app/src/main/res/drawable-nodpi/logo_mark.png"
declare -A C=( [c3]="Six Suns GP 2026-11-15 21.21.09.mp4" [c4]="Six Suns GP 2026-11-15 21.37.49.mp4" \
               [c5]="Six Suns GP 2026-11-19 03.22.12.mp4" [c6]="Six Suns GP 2026-11-19 03.29.46.mp4" [c7]="Six Suns GP 2026-11-19 03.32.33.mp4" )
AR_X=570; AR_W=1350; AR_H=614      # camera races: right of the picture-in-picture box
RC="crop=960:436:560:300"          # screen races: below the messages, above the places strip, between the buttons
# start dur clip src kind(ar:y | race) fade(none|white|black)
SEGS="
0.0 2.5 c6 6.6 ar:150 black
2.5 2.0 c6 13.1 ar:150 none
4.5 2.0 c6 16.4 ar:150 none
6.5 2.0 c6 19.7 ar:150 none
8.5 2.0 c6 29.5 ar:150 none
10.5 1.5 c6 32.8 ar:150 none
12.0 5.0 c6 39.3 ar:150 none
17.0 3.5 c6 45.9 ar:150 none
20.5 3.5 c6 52.4 ar:150 none
24.0 3.0 c7 47.5 ar:60 black
27.0 3.0 c7 64.0 ar:60 none
30.0 8.0 c7 100.0 ar:0 none
38.0 2.0 c7 144.9 ar:0 white
40.0 1.5 c5 2.4 race white
41.5 1.5 c3 0.5 race none
43.0 1.5 c4 2.7 race none
44.5 1.5 c3 9.6 race none
46.0 1.5 c5 9.6 race none
47.5 1.5 c4 24.6 race none
49.0 1.5 c4 49.2 race none
50.5 1.5 c5 28.7 race none
52.0 1.5 c3 67.4 race none
53.5 1.5 c4 27.3 race none
"
: > "$W/list.txt"; i=0
while read -r st du cl src kind fd; do
  [ -z "$st" ] && continue; i=$((i+1)); o="$W/seg/$(printf %02d $i).mp4"
  if [ -s "$o" ] && [ "${REDO:-}" != all ]; then echo "file '$o'" >> "$W/list.txt"; continue; fi
  if [[ $kind == ar:* ]]; then crop="crop=$AR_W:$AR_H:$AR_X:${kind#ar:}"; elif [ "$cl" = c3 ]; then crop="crop=880:400:560:310"; else crop="$RC"; fi   # c3 (11-15 21.21) has its gauge further left
  fx=""; [ "$fd" = white ] && fx=",fade=t=in:st=0:d=0.3:color=white"; [ "$fd" = black ] && fx=",fade=t=in:st=0:d=0.35"
  ffmpeg -nostdin -v error -y -ss "$src" -t "$du" -i "$V/${C[$cl]}" -an -vf "$crop,scale=1920:872:flags=lanczos,unsharp=5:5:0.5,fps=60,pad=1920:1080:0:104:black,setsar=1$fx" \
    -c:v libx264 -preset veryfast -crf 17 -pix_fmt yuv420p "$o"
  echo "file '$o'" >> "$W/list.txt"; echo "seg $i $st ${du}s $cl@$src"
done <<< "$SEGS"
# the end card, 55-60: the risen Sun, dimmed and soft, logo + name
i=$((i+1)); o="$W/seg/$(printf %02d $i).mp4"
ffmpeg -nostdin -v error -y -ss 109 -t 5 -i "$V/${C[c7]}" -loop 1 -t 5 -i "$LOGO" -an -filter_complex "
 [0:v]crop=$AR_W:$AR_H:$AR_X:0,scale=1920:872,gblur=sigma=14,eq=brightness=-0.22:saturation=1.2,fps=60,pad=1920:1080:0:104:black,setsar=1[bg];
 [1:v]scale=300:300,format=rgba,fade=t=in:st=0.3:d=0.9:alpha=1[lg];
 [bg][lg]overlay=(W-w)/2:205,
 drawtext=fontfile=$F_T:text='SIX SUNS GP':fontsize=118:fontcolor=white:x=(w-tw)/2:y=540:alpha='min(1,max(0,(t-0.7)/0.6))':shadowcolor=black@0.6:shadowx=0:shadowy=4,
 drawtext=fontfile=$F_C:text='From your table to the whole street.':fontsize=38:fontcolor=0xFFE7B0:x=(w-tw)/2:y=700:alpha='min(1,max(0,(t-1.4)/0.6))',
 drawtext=fontfile=$F_C:text='A KITHE GAME':fontsize=24:fontcolor=white@0.75:x=(w-tw)/2:y=880:alpha='min(1,max(0,(t-2.0)/0.6))',
 fade=t=in:st=0:d=0.35:color=white,fade=t=out:st=4.2:d=0.8[v]" -map "[v]" -c:v libx264 -preset veryfast -crf 17 -pix_fmt yuv420p "$o"
echo "file '$o'" >> "$W/list.txt"; echo "seg $i end card"
ffmpeg -nostdin -v error -y -f concat -safe 0 -i "$W/list.txt" -c copy "$W/cut.mp4"
# captions: big, lower left of the picture, in and out with a slide
cap() { # text start end
  echo "drawtext=fontfile=$F_C:text='$1':fontsize=66:fontcolor=white:shadowcolor=black@0.7:shadowx=0:shadowy=3:x='110-40*max(0,1-(t-$2)/0.35)':y=860:enable='between(t,$2,$3)':alpha='min(1,(t-$2)/0.35)*min(1,($3-t)/0.35)'"
}
VF="$(cap 'ON A TABLE' 0.6 3.8),$(cap 'ACROSS THE BAR' 12.4 16.4),$(cap 'DOWN THE STREET' 24.4 28.6),$(cap 'AT SHIP LEVEL' 40.3 43.4)"
ffmpeg -nostdin -v error -y -i "$W/cut.mp4" -i "$W/score.wav" -vf "$VF" -map 0:v -map 1:a -c:v libx264 -preset medium -crf 19 -pix_fmt yuv420p -r 60 \
  -c:a aac -b:a 192k -shortest -movflags +faststart "$OUT"
ffprobe -v error -show_entries format=duration,size -of compact "$OUT"
