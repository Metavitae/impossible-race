"""Cuts the race takes into pieces that repeat without a bump (Dec 23: the founder's picks, surf 1 loved, surf 2 and drumline 2 ok).
   python race_loops.py TAKES_DIR   -> app/src/main/assets/race_music/{name}.ogg
The end of the loop is a place that sounds like the start (same notes, same beat); the join is a short crossfade there."""
import subprocess, sys, os
import numpy as np
SR = 44100; HOP = 512; N = 2048
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../app/src/main/assets/race_music")
TAKES = {"surf_1": "race_surf_1", "surf_2": "race_surf_2", "drum_2": "race_drum_2",
         **{f"sun_{n}": f"race_sun_{n}" for n in ("cobre", "brasa", "cian", "albor", "umbra")}}   # one surf piece for each Sun (founder, Dec 24: "all five")
LOUD = -17.0   # every piece equally loud (LUFS); the game turns it down under the voices

def read(f):
    return np.frombuffer(subprocess.run(["ffmpeg", "-v", "error", "-i", f, "-f", "f32le", "-ar", str(SR), "-ac", "2", "-"], capture_output=True, check=True).stdout, np.float32).reshape(-1, 2).copy()
def lufs(x):
    e = subprocess.run(["ffmpeg", "-hide_banner", "-nostats", "-f", "f32le", "-ar", str(SR), "-ac", "2", "-i", "-", "-af", "ebur128=framelog=quiet", "-f", "null", "-"], input=x.astype(np.float32).tobytes(), capture_output=True).stderr.decode()
    return float([l for l in e.splitlines() if l.strip().startswith("I:")][-1].split()[1])
def feats(m):
    n = (len(m) - N) // HOP; w = np.hanning(N).astype(np.float32); edges = np.geomspace(60, 9000, 41) / (SR / N); F = np.zeros((n, 40), np.float32)
    for i in range(n):
        s = np.abs(np.fft.rfft(m[i * HOP:i * HOP + N] * w)); F[i] = [np.log1p(s[int(a):max(int(a) + 1, int(b))].mean()) for a, b in zip(edges[:-1], edges[1:])]
    return (F - F.mean(0)) / (F.std(0) + 1e-6)

def beat(F, bpm):
    """The real beat (s) near the asked tempo: how the hits line up with themselves over long distances."""
    on = np.maximum(0, np.diff(F, axis=0)).sum(1); on = on - on.mean(); n = len(on); fps = SR / HOP
    ac = np.fft.irfft(np.abs(np.fft.rfft(on, 2 * n)) ** 2)[:n]; ac /= ac[0]
    def score(p): return sum(np.interp(p * 4 * k * fps, np.arange(n), ac) for k in range(1, 17))
    ps = 60 / np.linspace(bpm * 0.93, bpm * 1.07, 1401); return float(ps[int(np.argmax([score(p) for p in ps]))])
os.makedirs(OUT, exist_ok=True)
BPM = {"surf_1": 168, "surf_2": 168, "drum_2": 160, "sun_cobre": 160, "sun_brasa": 174, "sun_cian": 166, "sun_albor": 170, "sun_umbra": 172}
for name, take in TAKES.items():
    if len(sys.argv) > 2 and name not in sys.argv[2:]: continue
    x = read(f"{sys.argv[1]}/{take}/{take}.ogg"); m = x.mean(1); F = feats(m); fps = SR / HOP
    lvl = np.array([np.sqrt((m[int(t * SR):int((t + 1) * SR)] ** 2).mean()) for t in range(int(len(m) / SR))])
    print(name, "level each second (dB):", " ".join(str(int(round(20 * np.log10(v + 1e-6)))) for v in lvl))
    med = np.median(lvl); good = [t for t in range(len(lvl)) if lvl[t] > med * 0.5]; last = good[-1]      # where a fade or a last hit begins
    W = int(3 * fps); best = None; bt = beat(F, BPM[name])
    for a in range(int(0.5 * fps), int(16 * fps), 2):
        A = F[a - 20:a - 20 + W].ravel() if a >= 20 else F[a:a + W].ravel(); A = A / np.linalg.norm(A); o = 20 if a >= 20 else 0
        for b in (a + int(round(j * 4 * bt * fps)) + d for j in range(int(40 / (4 * bt)), int(75 / (4 * bt))) for d in (-2, -1, 0, 1, 2)):   # whole bars only
            if b > (last - 3) * fps: break
            B = F[b - o:b - o + W].ravel(); c = float(A @ B) / float(np.linalg.norm(B)) + 0.004 * (b - a) / fps
            if best is None or c > best[0]: best = (c, a, b)
    c, a, b = best; a *= HOP; b *= HOP
    # to the sample: slide b until the two waves lie on each other
    k = int(0.35 * SR); ref = m[a:a + k]; r = 2 * HOP
    b += max(range(-r, r + 1, 2), key=lambda d: float(ref @ m[b + d:b + d + k]) / float(np.linalg.norm(m[b + d:b + d + k]) + 1e-6))
    f = int(0.06 * SR); y = x[a:b].copy(); t = np.linspace(0, np.pi / 2, f)[:, None].astype(np.float32)
    y[-f:] = x[b - f:b] * np.cos(t) + x[a - f:a] * np.sin(t)       # the last 60 ms become what comes just before the start
    y *= 10 ** ((LOUD - lufs(y)) / 20); pk = np.abs(y).max()
    if pk > 0.95: y = np.where(np.abs(y) > 0.7, np.sign(y) * (0.7 + 0.25 * np.tanh((np.abs(y) - 0.7) / 0.25)), y)
    p = f"{OUT}/{name}.ogg"
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(SR), "-ac", "2", "-i", "-", "-c:a", "libvorbis", "-q:a", "4", "-metadata", "ANDROID_LOOP=true", p], input=y.astype(np.float32).tobytes(), check=True)
    z = read(p); jump = abs(z[0] - z[-1]).max()
    print(f"{name}: from {a / SR:.2f} s to {b / SR:.2f} s = {(b - a) / SR:.1f} s, match {c:.2f}, {60 / bt:.1f} bpm, {(b - a) / SR / bt / 4:.2f} bars, peak before {pk:.2f}, jump at the join {jump:.3f}, decoded {len(z) - len(y):+d} samples, {os.path.getsize(p) // 1024} KB, {lufs(z):.1f} LUFS")
