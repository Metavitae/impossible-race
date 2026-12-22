# Builds assets/narration/*.ogg + timing.json from the Chatterbox takes rendered on Colab (chatterbox.ipynb / chatterbox_all.ipynb).
# Founder Dec 21: Chatterbox (MIT) with onyx timbre, mood from the voice's own dials, NO effects (only loudness levelling + silences).
# For each sentence, whisper transcribes every take; the take whose words match the script best wins (ties: take 1).
# Run: ~/.venvs/kokoro/bin/python -I assemble_chatterbox.py <takes dir: all/> <sample lines dir: lines/>
import sys, os, re, io, json, glob, difflib, subprocess
import numpy as np, soundfile as sf
from faster_whisper import WhisperModel
ALL, LINES = sys.argv[1], sys.argv[2]
R = os.path.expanduser("~/ImpossibleRace"); OUT = f"{R}/app/src/main/assets/narration"; W = f"{R}/narration/work_cb"; os.makedirs(W, exist_ok=True)
PAUSE = 0.55
ORIGIN = [("Six Suns gave life to six peoples, and bound each one to its light.",0.7),("The peoples learned their Suns.",0.5),
  ("Then learned to fight over them.",0.8),("The wars were long. And ended nothing.",1.2),("So the rivals made a bargain. Race, instead.",0.7),
  ("Every old anger poured into ships, and into pilots like you.",0.8),
  ("Five hundred and one years on, the Grand Prix still stands. And one title is prized above all.",1.0),("The Star Captain.",1.0),("This is the Six Suns Grand Prix!",1.5)]
M = WhisperModel("small.en", device="cpu", compute_type="int8")
NUM = {"501":"five hundred and one","sons":"suns","son":"sun"}
def words(t): return [NUM.get(w,w) for w in re.sub(r"[^a-z0-9' ]"," ",t.lower()).split()]
def load(f):
    raw = subprocess.run(["ffmpeg","-nostdin","-loglevel","error","-i",f,"-ac","1","-f","wav","-"],capture_output=True,check=True).stdout
    return sf.read(io.BytesIO(raw), dtype="float32")
def heard(a, sr):
    raw = subprocess.run(["ffmpeg","-nostdin","-loglevel","error","-f","f32le","-ar",str(sr),"-ac","1","-i","-","-ar","16000","-f","f32le","-"],input=a.tobytes(),capture_output=True,check=True).stdout
    segs,_ = M.transcribe(np.frombuffer(raw,dtype=np.float32), language="en", beam_size=5)
    return " ".join(s.text.strip() for s in segs)
def trim(a, sr, thr=0.01):
    i = np.where(np.abs(a) > thr)[0]
    return a[max(0, i[0]-int(0.05*sr)) : i[-1]+int(0.12*sr)] if len(i) else a
def pick(text, files):
    best = None
    for f in files:
        a, sr = load(f); h = heard(a, sr)
        s = difflib.SequenceMatcher(None, words(text), " ".join(words(h)).split()).ratio()
        if best is None or s > best[0] + 1e-6: best = (s, f, a, sr, h)
    return best
def sents(t): return [s.strip() for s in re.split(r'(?<=[.!?])\s+', t) if s.strip()]
script = [l.rstrip("\n").split("|",1) for l in open(f"{R}/narration/scripts.txt")]
timing = {}; report = []
for key, text in script:
    if key == "origin": items = [(s, p, [f"{LINES}/{i:02d}_" + ["soft","soft","severe","severe","assertive","assertive","assertive","pride","pride"][i] + "_take1.wav"]) for i,(s,p) in enumerate(ORIGIN)]
    else: items = [(s, PAUSE, sorted(glob.glob(f"{ALL}/{key}_{i:02d}_take*.wav"))) for i, s in enumerate(sents(text))]
    parts = []; cues = []; t = 0.0; sr0 = None
    for s, p, files in items:
        if not files: sys.exit(f"missing takes: {key} '{s}'")
        sc, f, a, sr, h = pick(s, files); sr0 = sr0 or sr
        a = trim(a, sr); d = len(a)/sr
        cues.append([round(t,2), round(t+d,2), s]); parts += [a, np.zeros(int(sr*p), dtype=np.float32)]; t += d + p
        report.append(f"{sc:.2f} {key} {os.path.basename(f)} | {s} | heard: {h}")
    sf.write(f"{W}/{key}.wav", np.concatenate(parts), sr0)
    subprocess.run(["ffmpeg","-nostdin","-loglevel","error","-y","-i",f"{W}/{key}.wav","-af","loudnorm=I=-16:TP=-1.5","-ar",str(sr0),"-c:a","libvorbis","-q:a","4","-ac","1",f"{OUT}/{key}.ogg"], check=True)
    timing[key] = {"length": round(t,2), "cues": cues}
    print(key, round(t,1), "s", flush=True)
json.dump(timing, open(f"{OUT}/timing.json","w"), indent=0, ensure_ascii=False)
open(f"{W}/report.txt","w").write("\n".join(sorted(report)))
print("weak takes (<0.9):"); print("\n".join(r for r in sorted(report) if float(r.split()[0]) < 0.9))
