# Narration (founder Dec 21: voice "am_onyx"). Kokoro-82M, Apache 2.0 = free for commercial use (Piper "ryan" was CC BY-NC-SA, dropped).
# Run: ~/.venvs/kokoro/bin/python -I make.py [keys...]   (model files in ~/.venvs/kokoro/models: kokoro-v1.0.int8.onnx, voices-v1.0.bin)
import json, re, subprocess, os, sys
import soundfile as sf
from kokoro_onnx import Kokoro
M = os.path.expanduser("~/.venvs/kokoro/models")
K = Kokoro(f"{M}/kokoro-v1.0.int8.onnx", f"{M}/voices-v1.0.bin")
VOICE, SPEED, LANG = "am_onyx", 0.95, "en-us"
W = os.path.expanduser("~/ImpossibleRace/narration/work"); OUT = os.path.expanduser("~/ImpossibleRace/app/src/main/assets/narration")
os.makedirs(W, exist_ok=True)
PAUSE = 0.45
ONLY = set(sys.argv[1:])
timing = json.load(open(f"{OUT}/timing.json")) if ONLY else {}
for line in open(os.path.expanduser("~/ImpossibleRace/narration/scripts.txt")):
    key, text = line.rstrip("\n").split("|", 1)
    if ONLY and key not in ONLY: continue
    sents = [s.strip() for s in re.split(r'(?<=[.!?])\s+', text) if s.strip()]
    parts = []; t = 0.0; cues = []
    for i, s in enumerate(sents):
        a, sr = K.create(s, voice=VOICE, speed=SPEED, lang=LANG)   # one sentence at a time: nothing gets cut
        g = f"{W}/{key}_{i}_n.wav"; sf.write(g, a, sr)
        d2 = len(a) / sr
        cues.append([round(t, 2), round(t + d2, 2), s]); parts.append(g); t += d2 + PAUSE
    sil = f"{W}/sil_{sr}.wav"
    if not os.path.exists(sil): subprocess.run(["ffmpeg","-nostdin","-loglevel","error","-y","-f","lavfi","-i",f"anullsrc=r={sr}:cl=mono","-t",str(PAUSE),sil], check=True)
    lst = f"{W}/{key}.txt"
    with open(lst, "w") as L:
        for g in parts: L.write(f"file '{g}'\nfile '{sil}'\n")
    subprocess.run(["ffmpeg","-nostdin","-loglevel","error","-y","-f","concat","-safe","0","-i",lst,"-af","loudnorm=I=-16:TP=-1.5","-ar",str(sr),"-c:a","libvorbis","-q:a","4","-ac","1",f"{OUT}/{key}.ogg"], check=True)
    timing[key] = {"length": round(t, 2), "cues": cues}
    print(key, round(t, 1), "s", len(cues), "lines", flush=True)
json.dump(timing, open(f"{OUT}/timing.json", "w"), indent=0, ensure_ascii=False)
