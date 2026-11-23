import os, re, subprocess, sys
import numpy as np

SR = 44100
L = 29.8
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
# Six Suns GP, the PRESENTATION score (founder, Nov 23: "something more upbeat"). 150 beats a minute (a beat = 0.4 s).
# Feeling of a 1960s cartoon opening (driving snare, bright brass stabs on each name). Our own notes; real samples only.
# Cues (IntroActivity, full version): 0-8.6 Kithe's K eclipse · 8.6-23.0 six pilots, 2.4 s each, name at +0.4 ·
# 24.4.. the six Suns appear one per beat · 26.85 SIX SUNS GP · 29.8 end.
B = 0.4
# A: the K eclipse, a pulse that grows (timpani heartbeat, rising strings), a snare roll into the first pilot
for k, t in enumerate(np.arange(1.2, 8.2, 2 * B)):
    hit("cinematic/timpani_2.ogg", t, 0.25 + 0.03 * k); hit("cinematic/timpani_1.ogg", t + B, 0.18 + 0.02 * k)
for i, (n, t) in enumerate((("C4", 1.0), ("E4", 3.0), ("G4", 5.0), ("C5", 6.6))): chord("strings", [n], t, 0.25 + 0.05 * i, dur=2.2, attack=0.6)
note("cello", "C2", 1.0, 0.3, dur=7.4, attack=1.0)
for t in np.arange(7.4, 8.6, 0.1): hit("shared/snare_1.ogg", t, 0.12 + 0.18 * (t - 7.4))
# B: the six pilots: kick 1 and 3, snare 2 and 4, eighth hats, bass pulse, a brass stab on the name and a short call
PROG = [("C", ["C4", "E4", "G4"], "C2"), ("F", ["F4", "A4", "C5"], "F2"), ("Am", ["A3", "C4", "E4"], "A1"),
        ("G", ["G3", "B3", "D4"], "G1"), ("F", ["F4", "A4", "C5"], "F2"), ("D", ["D4", "Fs4", "A4"], "D2")]
CALL = [["G4", "C5", "E5"], ["A4", "C5", "F5"], ["E4", "A4", "C5"], ["D4", "G4", "B4"], ["C5", "F5", "A5"], ["D5", "Fs5", "A5"]]
for p, (name, ch, bass) in enumerate(PROG):
    t0 = 8.6 + p * 6 * B
    for b in range(6):
        t = t0 + b * B
        hit("shared/kick_1.ogg", t, 0.55 if b % 2 == 0 else 0.0)
        if b % 2 == 1: hit("shared/snare_1.ogg", t, 0.45)
        hit("shared/hat_1.ogg", t, 0.16, pan=0.3); hit("shared/hat_2.ogg", t + B / 2, 0.11, pan=0.3)
        note("tuba", bass, t, 0.4, dur=B * 0.45); note("trombone", midi(bass) + 12, t + B / 2, 0.22, dur=B * 0.4)
    hit("rock/crash_1.ogg" if p % 2 == 0 else "rock/crash_2.ogg", t0 + B, 0.28)
    for fam, v in (("trumpet", 0.5), ("horn", 0.42)): chord(fam, ch, t0 + B, v, dur=0.35, attack=0.01)   # the stab on the name
    for k, n in enumerate(CALL[p]): note("trumpet", n, t0 + 2 * B + k * B / 2, 0.42, dur=B * 0.42 if k < 2 else B * 1.6, attack=0.02)
    chord("strings", ch, t0 + 2 * B, 0.18, dur=4 * B, attack=0.2)
# C: back to the ring: a snare roll, then the six Suns one per beat (a rising brass line), then the name, one big hit
for t in np.arange(23.0, 24.4, 0.1): hit("shared/snare_1.ogg", t, 0.15 + 0.2 * (t - 23.0))
for i, n in enumerate(["C4", "D4", "E4", "G4", "A4", "B4"]):
    t = 24.4 + i * B; note("trumpet", n, t, 0.45, dur=B * 0.8, attack=0.02); note("horn", midi(n) - 12, t, 0.35, dur=B * 0.8)
    hit("cinematic/timpani_2.ogg", t, 0.3 + 0.04 * i)
for t in np.arange(26.45, 26.85, 0.05): hit("shared/snare_1.ogg", t, 0.35)
FIN = ["C4", "E4", "G4", "C5"]
for fam, v in (("trumpet", 0.55), ("horn", 0.5), ("strings", 0.4)): chord(fam, FIN, 26.85, v, dur=2.6, attack=0.02)
note("trombone", "C3", 26.85, 0.5, dur=2.6); note("tuba", "C2", 26.85, 0.5, dur=2.6); note("cello", "C2", 26.85, 0.35, dur=2.6)
hit("rock/crash_1.ogg", 26.85, 0.5); hit("cinematic/timpani_1.ogg", 26.85, 0.85); hit("shared/kick_1.ogg", 26.85, 0.6)
out = buf[: int(SR * L)]
peak = float(np.abs(out).max()); out = out / peak * 0.8
fade = int(1.2 * SR); out[-fade:] *= np.linspace(1, 0, fade)[:, None]
tmp = sys.argv[1] + ".raw.f32"
out.astype(np.float32).tofile(tmp)
subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(SR), "-ac", "2", "-i", tmp,
                "-af", "aecho=0.8:0.7:60|140:0.2|0.1,lowpass=f=11000,loudnorm=I=-15:TP=-1.5:LRA=11", "-ar", str(SR), "-c:a", "libvorbis", "-q:a", "5", sys.argv[1]], check=True)
os.remove(tmp)
