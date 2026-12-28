# The recorder's artifacts -> assets/voices_es (commentators) and assets/narration_es (films). usage: python assemble_es.py <folder with all downloaded files>
# Each Spanish sentence starts where the English one does, so pictures and music hits stay together. One that is too long is sped up a little (12% at most);
# what still does not fit pushes the next ones, which catch up in the pauses. timing.json keeps the ENGLISH sentences (tr() and FilmActivity's plan need them).
import sys, os, json, glob, shutil, subprocess
import numpy as np, soundfile as sf
T = sys.argv[1]; H = os.path.dirname(os.path.abspath(__file__)); A = os.path.join(H, "..", "..", "app/src/main/assets"); SR = 24000
V, N = A + "/voices_es", A + "/narration_es"; os.makedirs(V, exist_ok=True); os.makedirs(N, exist_ok=True)
files = {os.path.basename(f): f for f in glob.glob(T + "/**/*.*", recursive=True)}
clips = json.load(open(H + "/clips_es.json")); missing = [c["id"] for c in clips if c["id"] + (".flac" if c["who"] == "N" else ".ogg") not in files]
assert not missing, missing
for c in clips:
    if c["who"] != "N": shutil.copyfile(files[c["id"] + ".ogg"], f"{V}/{c['id']}.ogg")
shutil.copyfile(H + "/bank_es.json", V + "/bank.json")
def load(f, tempo=1.0):
    raw = subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-i", f, "-af", f"atempo={tempo:.4f}", "-ac", "1", "-ar", str(SR), "-f", "f32le", "-"], capture_output=True, check=True).stdout
    a = np.frombuffer(raw, dtype=np.float32).copy(); return a / max(1e-6, np.sqrt((a[np.abs(a) > .02] ** 2).mean())) * 0.09
en = json.load(open(A + "/narration/timing.json"))
def film(key):
    v = en[key]; cues = v["cues"]; t = 0.0; new = []; parts = []; late = 0; fast = 1; wav = f"{N}/{key}.tmp.wav"
    for i, (a, b, s) in enumerate(cues):
        f = files[f"n_{key}_{i:02d}.flac"]; d = sf.info(f).duration; at = max(a, t)
        slot = (cues[i + 1][0] if i + 1 < len(cues) else v["length"]) - at - 0.30
        k = min(1.12, max(1.0, d / max(slot, 0.1))); x = load(f, k); d = len(x) / SR
        new.append([round(at, 2), round(at + d, 2), s]); parts.append((at, x)); t = at + d + 0.30; late = max(late, at - a); fast = max(fast, k)
    L = max(v["length"], new[-1][1] + (v["length"] - cues[-1][1])); y = np.zeros(int((L + .05) * SR), dtype=np.float32)
    for at, x in parts: p = int(at * SR); x = x[:len(y) - p]; y[p:p + len(x)] += x
    y /= max(1.0, np.abs(y).max() / 0.95); sf.write(wav, y, SR)
    subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-y", "-i", wav, "-af", "loudnorm=I=-16:TP=-1.5", "-ar", str(SR), "-c:a", "libvorbis", "-q:a", "4", "-ac", "1", f"{N}/{key}.ogg"], check=True); os.remove(wav)
    return key, {"length": round(L, 2), "cues": new}, f"{key:7s} {v['length']:6.1f} -> {L:6.1f} s, latest start +{late:.2f} s, fastest x{fast:.2f}"
if __name__ == "__main__":
    from multiprocessing import Pool
    with Pool(4) as p: R = p.map(film, list(en), 1)
    json.dump({k: o for k, o, _ in R}, open(N + "/timing.json", "w"), indent=0, ensure_ascii=False); print("\n".join(l for _, _, l in R))
