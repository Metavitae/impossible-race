import json, re, subprocess, wave, os, sys
from piper import PiperVoice
V = PiperVoice.load(os.path.expanduser("~/.venvs/piper-voices/en_US-ryan-high.onnx"))
W = os.path.expanduser("~/ImpossibleRace/narration/work"); OUT = os.path.expanduser("~/ImpossibleRace/app/src/main/assets/narration")
PAUSE = 0.45
ONLY = set(sys.argv[1:])
timing = json.load(open(f"{OUT}/timing.json")) if ONLY else {}
for line in open(os.path.expanduser("~/ImpossibleRace/narration/scripts.txt")):
    key, text = line.rstrip("\n").split("|", 1)
    if ONLY and key not in ONLY: continue
    sents = [s.strip() for s in re.split(r'(?<=[.!?])\s+', text) if s.strip()]
    parts = []; t = 0.0; cues = []
    for i, s in enumerate(sents):
        f = f"{W}/{key}_{i}.wav"
        with wave.open(f, "wb") as wf: V.synthesize_wav(s, wf)
        with wave.open(f) as wf: d = wf.getnframes() / wf.getframerate(); sr = wf.getframerate()
        # deeper and slower: rate x0.92 (pitch and pace down together), a little room around it
        g = f"{W}/{key}_{i}_n.wav"
        subprocess.run(["ffmpeg","-loglevel","error","-y","-i",f,"-af",f"asetrate={sr}*0.92,aresample={sr},aecho=0.8:0.6:45|80:0.18|0.10,volume=1.15",g], check=True)
        with wave.open(g) as wf: d2 = wf.getnframes() / wf.getframerate()
        cues.append([round(t,2), round(t+d2,2), s]); parts.append(g); t += d2 + PAUSE
    lst = f"{W}/{key}.txt"
    sil = f"{W}/sil.wav"
    if not os.path.exists(sil): subprocess.run(["ffmpeg","-loglevel","error","-y","-f","lavfi","-i",f"anullsrc=r={sr}:cl=mono","-t",str(PAUSE),sil], check=True)
    with open(lst,"w") as L:
        for g in parts: L.write(f"file '{g}'\nfile '{sil}'\n")
    subprocess.run(["ffmpeg","-loglevel","error","-y","-f","concat","-safe","0","-i",lst,"-c:a","libvorbis","-q:a","4","-ac","1",f"{OUT}/{key}.ogg"], check=True)
    timing[key] = {"length": round(t,2), "cues": cues}
    print(key, round(t,1), "s", len(cues), "lines", flush=True)
json.dump(timing, open(f"{OUT}/timing.json","w"), indent=0, ensure_ascii=False)
