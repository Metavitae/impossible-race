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
# Six Suns GP: the pit garage (founder, Dec 23). Run: python score_garage.py OUT.ogg 8.6 . Real samples, our own notes.
# It follows the picture: knocks at 0.45, 0.95, 1.45, the wing falls at 2.05, the shrug at 2.4; again 4.3 s later.
FAM.update(clarinet="winds/clarinet", mute="winds/mtrumpet", trombone="winds/trombone_l", sax="winds/sax", tuba="winds/tuba")
def slide(fam, n, t, d, v, drop, wah=True):
    """One note that sags by `drop` semitones and wobbles, like a sad trombone."""
    target = midi(n); m0, rel = min(samples_of(fam), key=lambda p: abs(p[0] - target)); x = load(rel); k = int(d * SR); u = np.linspace(0, 1, k)
    p = target - m0 - drop * u ** 2 + 0.35 * u * np.sin(2 * np.pi * 5.5 * u * d); pos = np.minimum(np.cumsum(2 ** (p / 12)), len(x) - 2)
    y = np.stack([np.interp(pos, np.arange(len(x)), x[:, c]) for c in (0, 1)], 1).astype(np.float32)
    y *= np.minimum(1, np.minimum(np.arange(k) / (0.02 * SR), (k - np.arange(k)) / (0.10 * SR)))[:, None]; place(y, t, v)
for r in (0, 1):
    t = 4.3 * r; up = 2 * r
    tune = ["C4", "E4", "G4", "E4", "A4", "G4"]                      # a proud little work song on the clarinet
    for k, n in enumerate(tune): note("clarinet", midi(n) + up, t + 0.20 + 0.25 * k, 0.55, dur=0.16)
    for k, n in enumerate(["C2", "G2", "C2"]): note("tuba", midi(n) + up, t + 0.20 + 0.5 * k, 0.6, dur=0.2)
    for k in (0.45, 0.95, 1.45): hit("shared/snare_1.ogg", t + k, 0.35)
    note("mute", midi("C5") + up, t + 1.66, 0.5, dur=0.22)            # ta-daa...
    # ...and down it goes
    hit("cinematic/timpani_2.ogg", t + 2.46, 0.7)
    if r == 0:
        for k, n in enumerate(["G3", "Fs3", "F3"]): slide("trombone", n, t + 2.10 + 0.30 * k, 0.26, 0.6, 0.3)
        slide("trombone", "E3", t + 3.0, 0.95, 0.7, 2.2); note("tuba", "C2", t + 3.0, 0.5, dur=0.7)
    else:
        for k, n in enumerate(["A3", "Gs3", "G3"]): slide("trombone", n, t + 2.10 + 0.30 * k, 0.26, 0.6, 0.3)
        note("clarinet", "D5", t + 3.05, 0.5, dur=0.12); note("clarinet", "Fs5", t + 3.2, 0.5, dur=0.12)   # never mind: one cheerful chord
        chord("mute", ["D4", "Fs4", "A4"], t + 3.35, 0.45, dur=0.5); note("tuba", "D2", t + 3.35, 0.6, dur=0.5); hit("shared/kick_1.ogg", t + 3.35, 0.5)
out = buf[: int(SR * L)]
peak = float(np.abs(out).max()); out = out / peak * 0.8
fade = int(0.25 * SR); out[-fade:] *= np.linspace(1, 0, fade)[:, None]
tmp = sys.argv[1] + ".raw.f32"
out.astype(np.float32).tofile(tmp)
subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(SR), "-ac", "2", "-i", tmp,
                "-af", "aecho=0.8:0.7:60|140:0.2|0.1,lowpass=f=11000,loudnorm=I=-14:TP=-1.5:LRA=11", "-ar", str(SR), "-c:a", "libvorbis", "-q:a", "5", sys.argv[1]], check=True)
os.remove(tmp)
