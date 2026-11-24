import os, re, subprocess, sys
import numpy as np

SR = 44100
L = float(sys.argv[2])
S = os.path.expanduser("~/SoundPortrait/www/samples")
FAM = {"piano": "salsa/piano", "strings": "cinematic/strings", "cello": "cinematic/cello", "harp": "cinematic/harp",
       "horn": "winds/horn_l", "trumpet": "winds/trumpet_l", "trombone": "winds/trombone_l", "tuba": "winds/tuba",
       "organ": "reggae/organ", "flute": "winds/flute_l"}
NOTE = {"C": 0, "Cs": 1, "Db": 1, "D": 2, "Ds": 3, "Eb": 3, "E": 4, "F": 5, "Fs": 6, "Gb": 6, "G": 7, "Gs": 8, "Ab": 8, "A": 9, "As": 10, "Bb": 10, "B": 11}

def midi(n):
    m = re.fullmatch(r"([A-G](?:s|b)?)(-?\d)", n); return 12 * (int(m.group(2)) + 1) + NOTE[m.group(1)]

_cache = {}
def load(rel):
    if rel not in _cache:
        raw = subprocess.run(["ffmpeg", "-v", "error", "-i", f"{S}/{rel}", "-f", "f32le", "-ac", "2", "-ar", str(SR), "-"], capture_output=True, check=True).stdout
        _cache[rel] = np.frombuffer(raw, dtype=np.float32).reshape(-1, 2).copy()
    return _cache[rel]

def samples_of(fam):
    d, pre = FAM[fam].split("/"); out = []
    for f in os.listdir(f"{S}/{d}"):
        m = re.fullmatch(re.escape(pre) + r"_([A-G]s?\d)\.ogg", f)
        if m: out.append((midi(m.group(1)), f"{d}/{f}"))
    return out

buf = np.zeros((int(SR * (L + 6)), 2), dtype=np.float32)

def place(x, t, v, dur=None, attack=0.0, pan=0.0):
    x = x.copy()
    if dur is not None:
        n = int(dur * SR); rel = int(0.25 * SR)
        x = x[: n + rel]
        if len(x) > n: x[n:] *= np.linspace(1, 0, len(x) - n)[:, None]
    if attack > 0:
        a = min(len(x), int(attack * SR)); x[:a] *= np.linspace(0, 1, a)[:, None]
    x[:, 0] *= (1 - pan) if pan > 0 else 1; x[:, 1] *= (1 + pan) if pan < 0 else 1
    i = int(t * SR); j = min(len(buf), i + len(x)); buf[i:j] += v * x[: j - i]

def note(fam, n, t, v, dur=None, attack=0.0, pan=0.0):
    target = midi(n) if isinstance(n, str) else n
    m0, rel = min(samples_of(fam), key=lambda p: abs(p[0] - target))
    x = load(rel); r = 2 ** ((target - m0) / 12)
    if r != 1:
        idx = np.arange(0, len(x) - 1, r); x = np.stack([np.interp(idx, np.arange(len(x)), x[:, c]) for c in (0, 1)], 1).astype(np.float32)
    place(x, t, v, dur, attack, pan)

def hit(rel, t, v, pan=0.0): place(load(rel), t, v, pan=pan)

def chord(fam, notes, t, v, dur=None, attack=0.0):
    for k, n in enumerate(notes): note(fam, n, t, v, dur, attack, pan=(k - (len(notes) - 1) / 2) * 0.25)
# Six Suns GP: the winners' fanfares (founder, Nov 23: "a great celebration for the winners on each race").
# Run: python score_fanfare.py OUT.ogg LENGTH KIND   (KIND = track 3.5 s · podium 7 s · final 10 s). Real samples, our own notes.
KIND = sys.argv[3]; B = 0.4
def stab(ch, t, v=0.5, d=0.35):
    for fam, vv in (("trumpet", v), ("horn", v * 0.85)): chord(fam, ch, t, vv, dur=d, attack=0.01)
def fin(ch, t, d, big=1.0):
    for fam, v in (("trumpet", 0.55), ("horn", 0.5), ("strings", 0.4)): chord(fam, ch, t, v * big, dur=d, attack=0.02)
    note("trombone", midi(ch[0]) - 12, t, 0.5 * big, dur=d); note("tuba", midi(ch[0]) - 24, t, 0.5 * big, dur=d)
    hit("rock/crash_1.ogg", t, 0.5 * big); hit("cinematic/timpani_1.ogg", t, 0.85 * big)
if KIND == "track":   # the moment the winner crosses: da-da-da-DAAA
    for k, n in enumerate(["G4", "G4", "G4"]): note("trumpet", n, 0.05 + k * 0.16, 0.5, dur=0.12, attack=0.01); hit("shared/snare_1.ogg", 0.05 + k * 0.16, 0.35)
    fin(["C5", "E5", "G5"], 0.55, 2.6)
    for t in np.arange(0.55, 2.4, B): hit("shared/hat_1.ogg", t, 0.12)
else:   # the podium: a drum-roll, the 3rd and 2nd places step up, then the winner's call and a big chord
    final = KIND == "final"
    for t in np.arange(0.0, 1.2, 0.07): hit("shared/snare_1.ogg", t, 0.1 + 0.25 * t)
    stab(["E4", "G4", "C5"], 1.2, 0.4); hit("cinematic/timpani_2.ogg", 1.2, 0.4)      # third place
    stab(["F4", "A4", "D5"], 1.8, 0.45); hit("cinematic/timpani_2.ogg", 1.8, 0.45)    # second place
    for t in np.arange(1.9, 2.4, 0.06): hit("shared/snare_1.ogg", t, 0.3)
    for k, n in enumerate(["G4", "C5", "E5", "G5"]): note("trumpet", n, 2.4 + k * 0.14, 0.5, dur=0.13 if k < 3 else 1.2, attack=0.01)
    fin(["C4", "E4", "G4", "C5"], 2.4, 2.4)
    for k in range(8): t = 2.4 + k * B; hit("shared/kick_1.ogg", t, 0.4 if k % 2 == 0 else 0.0); hit("shared/snare_1.ogg", t + B / 2, 0.25)
    if final:   # the Final: the call rises again a step higher and lands on a bigger, longer chord
        for k, n in enumerate(["A4", "D5", "Fs5", "A5"]): note("trumpet", n, 5.6 + k * 0.14, 0.55, dur=0.13 if k < 3 else 1.4, attack=0.01)
        for t in np.arange(5.0, 5.6, 0.05): hit("shared/snare_1.ogg", t, 0.35)
        fin(["D4", "Fs4", "A4", "D5"], 5.6, 3.8, 1.15)
        for i, n in enumerate(["D3", "A3", "D4"]): note("cello", n, 5.6, 0.3, dur=3.8)
out = buf[: int(SR * L)]
peak = float(np.abs(out).max()); out = out / peak * 0.8
fade = int(0.8 * SR); out[-fade:] *= np.linspace(1, 0, fade)[:, None]
tmp = sys.argv[1] + ".raw.f32"
out.astype(np.float32).tofile(tmp)
subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(SR), "-ac", "2", "-i", tmp,
                "-af", "aecho=0.8:0.7:60|140:0.2|0.1,lowpass=f=11000,loudnorm=I=-14:TP=-1.5:LRA=11", "-ar", str(SR), "-c:a", "libvorbis", "-q:a", "5", sys.argv[1]], check=True)
os.remove(tmp)
