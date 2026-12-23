# Six Suns GP promo score, 60 s (founder, Nov 19: "like Chariots of Fire mixed with 2001's space opera").
# Real recorded instruments only (VSCO-2-CE CC0 samples in ~/SoundPortrait/www/samples), never synth/MIDI.
# Chariots of Fire = FEEL only (piano eighth pulse in D-flat, a slow rising heroic tune; the tune here is our own).
# 2001 = Strauss, "Also sprach Zarathustra" opening (1896, public domain): C pedal, trumpets C-G-C, major/minor hit,
#        timpani pounding. Played by us from samples; no recording of anyone's is used.
# Sections (match the edit): A table 0-12 · B room 12-24 · C street + sunrise 24-40 (in C) · D ship level 40-55 · E logo 55-60
# Run: ~/.venvs/cutout/bin/python score_promo.py OUT.wav
import os, re, subprocess, sys
import numpy as np

SR = 44100
L = 60.0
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

# chords in D-flat (sections A, B, D): I IV I V, one per 2-s bar
PROG = [("Db", ["Db4", "F4", "Ab4"], "Db2"), ("Gb", ["Db4", "Gb4", "Bb4"], "Gb2"), ("Db", ["Db4", "F4", "Ab4"], "Db2"), ("Ab", ["C4", "Eb4", "Ab4"], "Ab1")]
def bass_of(b): return PROG[b % 4][2]

# ---------- A + B: 0-24, the Chariots feel ----------
t = 0.0; k = 0
while t < 23.5:
    b = int(t // 2); root = midi(bass_of(b))
    vel = 0.55 if k % 2 == 0 else 0.4
    note("piano", root, t, vel * (0.4 + 0.6 * min(1, t / 14)), dur=0.45); note("piano", root + 12, t, vel * 0.6 * (0.4 + 0.6 * min(1, t / 14)), dur=0.45)
    t += 0.5; k += 1
for b in range(12):
    tb = b * 2.0; name, tones, bass = PROG[b % 4]
    note("piano", tones[0], tb, 0.22, dur=1.9); note("piano", tones[1], tb + 0.02, 0.2, dur=1.9); note("piano", tones[2], tb + 0.04, 0.2, dur=1.9)
    if tb >= 4: chord("strings", tones, tb, 0.16 if tb < 12 else 0.22, dur=2.1, attack=0.5)
    if tb >= 8: note("cello", midi(bass) + 12, tb, 0.22, dur=2.1, attack=0.3)
hit("cinematic/harp_G3.ogg", 10.6, 0.3); hit("cinematic/harp_G4.ogg", 10.9, 0.25); hit("cinematic/harp_G5.ogg", 11.2, 0.2)
hit("cinematic/timpani_2.ogg", 12.0, 0.4)
# the tune (ours): horn alone, trumpet joins at bar 4
TUNE = [(0.0, "Ab3", 1.0), (1.0, "Db4", 1.0), (2.0, "Eb4", 0.5), (2.5, "F4", 1.5), (4.0, "Eb4", 1.0), (5.0, "Db4", 1.0),
        (6.0, "Ab4", 2.0), (8.0, "Gb4", 0.5), (8.5, "F4", 0.5), (9.0, "Eb4", 1.0), (10.0, "Db4", 2.0)]
for (o, n, d) in TUNE:
    note("horn", n, 12 + o, 0.55, dur=d, attack=0.06)
    if o >= 6: note("trumpet", n, 12 + o, 0.3, dur=d, attack=0.05)

# ---------- C: 24-40, the sunrise (Zarathustra opening, in C) ----------
for tp in np.arange(24.0, 38.0, 1.8):
    note("organ", "C3", tp, 0.3, dur=2.2, attack=0.6); note("cello", "C2", tp, 0.3, dur=2.2, attack=0.6); note("tuba", "C2", tp, 0.25, dur=2.2, attack=0.5)
note("strings", "C4", 26.0, 0.08, dur=4.0, attack=2.0)
note("trumpet", "C4", 30.0, 0.6, dur=1.5, attack=0.05)
note("trumpet", "G4", 31.6, 0.62, dur=1.5, attack=0.05)
note("trumpet", "C5", 33.2, 0.66, dur=0.75, attack=0.03)
MAJ = ["C4", "E4", "G4"]; MIN = ["C4", "Eb4", "G4"]
for fam, v in (("trumpet", 0.45), ("horn", 0.45), ("strings", 0.3)): chord(fam, MAJ, 34.0, v, dur=0.55)
note("trombone", "C3", 34.0, 0.45, dur=1.1); hit("cinematic/timpani_1.ogg", 34.0, 0.6)
for fam, v in (("trumpet", 0.48), ("horn", 0.48), ("strings", 0.34)): chord(fam, MIN, 34.6, v, dur=0.8)
for i, tp in enumerate(np.arange(35.6, 37.8, 0.25)):   # timpani pounding, C-G
    hit("cinematic/timpani_1.ogg" if i % 2 == 0 else "cinematic/timpani_2.ogg", tp, 0.38 + 0.03 * i, pan=0.2 if i % 2 else -0.2)
for fam, v in (("trumpet", 0.5), ("horn", 0.5), ("strings", 0.36)): chord(fam, ["C4", "E4", "G4", "C5"], 38.0, v, dur=1.7, attack=0.03)
note("trombone", "C3", 38.0, 0.5, dur=1.7); note("tuba", "C2", 38.0, 0.45, dur=1.7)
hit("rock/crash_1.ogg", 38.0, 0.35); hit("cinematic/timpani_1.ogg", 38.0, 0.7)
hit("shared/roll_1.ogg", 39.0, 0.3)

# ---------- D: 40-55, ship level (back up a half step to D-flat, double-time pulse, drums) ----------
t = 40.0; k = 0
while t < 54.9:
    b = int((t - 40) // 2); root = midi(bass_of(b))
    note("piano", root, t, 0.5 if k % 2 == 0 else 0.35, dur=0.22); note("piano", root + 12, t, 0.3, dur=0.22)
    if k % 2 == 0: hit("cinematic/timpani_2.ogg" if k % 4 else "cinematic/timpani_1.ogg", t, 0.32 if k % 4 else 0.45)
    if k % 4 == 2: hit("rock/tomlo_1.ogg", t, 0.3, pan=-0.3)
    if k % 8 == 7: hit("rock/tomhi_1.ogg", t, 0.25, pan=0.3)
    t += 0.25; k += 1
for b in range(7):
    tb = 40 + b * 2.0; name, tones, bass = PROG[b % 4]
    chord("strings", tones, tb, 0.24, dur=2.1, attack=0.2); note("cello", midi(bass) + 12, tb, 0.28, dur=2.1, attack=0.1)
    note("trombone", midi(bass) + 12, tb, 0.25, dur=1.0)
hit("rock/crash_1.ogg", 40.0, 0.4); hit("rock/crash_2.ogg", 48.0, 0.3)
for (o, n, d) in TUNE:
    if 41 + o + d > 53.2: d = 53.2 - 41 - o
    note("trumpet", midi(n) + 12 if o < 6 else n, 41 + o, 0.5, dur=d, attack=0.04)
    note("horn", n, 41 + o, 0.5, dur=d, attack=0.05)
for tp in np.arange(53.0, 55.0, 0.5): hit("shared/roll_1.ogg", tp, 0.25 + 0.08 * (tp - 53))
for tp in np.arange(53.0, 55.0, 0.125): hit("cinematic/timpani_2.ogg", tp, 0.2 + 0.12 * (tp - 53))

# ---------- E: 55-60, the final D-flat chord ----------
FIN = ["Db4", "F4", "Ab4", "Db5"]
for tp, v in ((55.0, 1.0), (56.6, 0.7)):
    for fam, vv in (("trumpet", 0.5), ("horn", 0.5), ("strings", 0.38)): chord(fam, FIN, tp, vv * v, dur=2.2, attack=0.03)
    note("trombone", "Db3", tp, 0.5 * v, dur=2.2); note("tuba", "Db2", tp, 0.45 * v, dur=2.2); note("cello", "Db2", tp, 0.35 * v, dur=2.2)
    note("piano", "Db2", tp, 0.5 * v); note("piano", "Db3", tp, 0.4 * v)
hit("rock/crash_1.ogg", 55.0, 0.45); hit("cinematic/timpani_1.ogg", 55.0, 0.8); hit("cinematic/harp_G5.ogg", 57.5, 0.2)

out = buf[: int(SR * L)]
peak = float(np.abs(out).max()); out = out / peak * 0.8
fade = int(2.5 * SR); out[-fade:] *= np.linspace(1, 0, fade)[:, None]
tmp = sys.argv[1] + ".raw.f32"
out.astype(np.float32).tofile(tmp)
subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(SR), "-ac", "2", "-i", tmp,
                "-af", "aecho=0.8:0.82:90|210|370:0.3|0.2|0.12,lowpass=f=9000,loudnorm=I=-15:TP=-1.5:LRA=11", "-ar", str(SR), sys.argv[1]], check=True)
os.remove(tmp)
print("score", L, "s, peak before norm", round(peak, 2))
