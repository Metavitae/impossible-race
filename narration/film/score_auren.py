# Auren sample film score (Nov 12): real recorded instruments only (VSCO-2-CE, CC0, via SoundPortrait samples).
# Villeneuve feel: silence, a low brass swell ("braaam") at each movement, a cello drone, soft timpani heartbeats.
import subprocess, os, sys
sys.dont_write_bytecode = True
from score import plan   # timed to the narrator's cues, like the other five (Dec 21: it had the old voice's times typed in)
S = os.path.expanduser("~/SoundPortrait/www/samples")
OUT = os.path.expanduser("~/ImpossibleRace/app/src/main/assets/film/auren_score.ogg")
os.makedirs(os.path.dirname(OUT), exist_ok=True)
PRE = 3.0          # silence and the first swell before the narrator
P = plan(0); LEN = P["end"]
ev = []            # (file, start s, volume)
for t in (0.4, P["table"] - 0.4, P["system"] - 0.5):          # the movements: the Sun, the table, the system
    ev += [("winds/trombone_l_Ds2.ogg", t, 0.9), ("winds/horn_l_F2.ogg", t + 0.05, 0.8), ("winds/tuba_F2.ogg", t, 0.9), ("cinematic/timpani_1.ogg", t, 0.5)]
t = PRE
while t < LEN - 4:                                             # the drone, low and slow
    ev.append(("cinematic/cello_C2.ogg", t, 0.30)); ev.append(("cinematic/cello_G2.ogg", t + 2.5, 0.18)); t += 5.0
for v in P["visits"]:                   # one soft heartbeat per planet
    ev.append(("cinematic/timpani_2.ogg", v - 0.15, 0.28))
ev.append(("cinematic/harp_G4.ogg", P["cues"][-1][0] + 1.2, 0.35))   # a last glint
args = ["ffmpeg", "-loglevel", "error", "-y"]
for f, _, _ in ev: args += ["-i", f"{S}/{f}"]
parts = []
for i, (f, st, vol) in enumerate(ev):
    ms = int(st * 1000)
    parts.append(f"[{i}:a]aformat=channel_layouts=stereo,volume={vol},adelay={ms}|{ms},apad=whole_dur={LEN}[a{i}]")
mix = "".join(f"[a{i}]" for i in range(len(ev)))
fc = ";".join(parts) + f";{mix}amix=inputs={len(ev)}:normalize=0,aecho=0.8:0.85:120|260:0.35|0.22,lowpass=f=4200,afade=t=out:st={LEN-4}:d=4,volume=0.9,atrim=0:{LEN}[out]"
args += ["-filter_complex", fc, "-map", "[out]", "-c:a", "libvorbis", "-q:a", "4", OUT]
subprocess.run(args, check=True)
print("score", OUT)
