# patch_lines.py: repairs to the finished narration without rendering everything again (founder, Dec 22).
#  mute KEY LINE_START FROM : silence a stray sound at the end of a line, FROM seconds after the line begins (timing stays)
#  swap KEY INDEX WAV TEXT [LIKE] : (as loud as line LIKE, else as the old one) put a new recording and text in place of line INDEX; everything after it moves
import json, os, re, subprocess, sys
import numpy as np, soundfile as sf
R = os.path.expanduser("~/ImpossibleRace"); OUT = f"{R}/app/src/main/assets/narration"; W = f"{R}/narration/work_cb"; T = f"{OUT}/timing.json"
tj = json.load(open(T)); cmd, key = sys.argv[1:3]; x, sr = sf.read(f"{W}/{key}.wav", dtype="float32"); cues = tj[key]["cues"]
if cmd == "mute":
    i = next(k for k, c in enumerate(cues) if c[2].startswith(sys.argv[3])); a, b, _ = cues[i]; f = a + float(sys.argv[4])
    n = int(.04 * sr); p, q = int(f * sr), int((b + .3) * sr); q = min(q, int(cues[i + 1][0] * sr) if i + 1 < len(cues) else len(x)); x[p:p + n] *= np.linspace(1, 0, n); x[p + n:q] = 0; cues[i][1] = round(f, 2)
else:
    i = int(sys.argv[3]); y, s2 = sf.read(sys.argv[4], dtype="float32"); assert s2 == sr
    k = np.where(np.abs(y) > .01)[0]; y = y[max(0, k[0] - int(.05 * sr)):k[-1] + int(.12 * sr)]
    q = int(sys.argv[6]) if len(sys.argv) > 6 else i; old = x[int(cues[q][0] * sr):int(cues[q][1] * sr)]; r = lambda v: np.sqrt((v[np.abs(v) > .02] ** 2).mean()); y = y * (r(old) / r(y))
    d = round(len(y) / sr - (cues[i][1] - cues[i][0]), 2); x = np.concatenate([x[:int(cues[i][0] * sr)], y, x[int(cues[i][1] * sr):]])
    cues[i][1] = round(cues[i][1] + d, 2); cues[i][2] = sys.argv[5]
    for c in cues[i + 1:]: c[0] = round(c[0] + d, 2); c[1] = round(c[1] + d, 2)
    tj[key]["length"] = round(tj[key]["length"] + d, 2)
sf.write(f"{W}/{key}.wav", x, sr)
subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-y", "-i", f"{W}/{key}.wav", "-af", "loudnorm=I=-16:TP=-1.5", "-ar", str(sr), "-c:a", "libvorbis", "-q:a", "4", "-ac", "1", f"{OUT}/{key}.ogg"], check=True)
json.dump(tj, open(T, "w"), indent=0, ensure_ascii=False); print(key, tj[key]["length"], cues[i])
