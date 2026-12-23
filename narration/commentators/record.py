# Records one share of clips.json: up to 5 takes each, listens back (Whisper), keeps the best. usage: record.py share shares
import json, sys, re, difflib, subprocess, os
import torch, numpy as np, soundfile as sf
from chatterbox.tts import ChatterboxTTS
from faster_whisper import WhisperModel
i, n = int(sys.argv[1]), int(sys.argv[2])
M = {"hype": (0.85, 0.35, 0.80), "shout": (1.10, 0.30, 0.80), "tense": (0.70, 0.35, 0.75), "dry": (0.55, 0.40, 0.75), "warm": (0.75, 0.35, 0.80)}
clips = json.load(open("narration/commentators/clips.json"))[i::n]
m = ChatterboxTTS.from_pretrained(device="cpu"); ear = WhisperModel("small.en", device="cpu", compute_type="int8")
NUM = {"1": "one", "2": "two", "3": "three", "4": "four", "5": "five", "6": "six"}
def norm(t): return re.sub(r"[^a-z]", "", " ".join(NUM.get(w, w) for w in re.sub(r"([a-z])(\d)", r"\1 \2", re.sub(r"[^a-z0-9 ]", " ", t.lower())).split()))
os.makedirs("out", exist_ok=True); rep = []
for c in clips:
    e, g, t = M[c["mood"]]; best = None; want = norm(c["text"])
    for k in range(5):
        torch.manual_seed(5000 + k * 77)
        a = m.generate(c["text"], audio_prompt_path=f"/tmp/ref_{c['who']}.wav", exaggeration=e, cfg_weight=g, temperature=t).squeeze(0).cpu().numpy()
        # cut the silence at both ends
        w = int(m.sr * 0.02); r = np.array([np.sqrt(np.mean(a[j:j + w] ** 2)) for j in range(0, len(a) - w, w)]); on = np.where(r > max(0.012, r.max() * 0.04))[0]
        if len(on) == 0: continue
        a = a[max(0, on[0] - 2) * w: min(len(a), (on[-1] + 5) * w)]; d = len(a) / m.sr
        sf.write("/tmp/t.wav", a, m.sr)
        heard = " ".join(s.text for s in ear.transcribe("/tmp/t.wav", language="en", beam_size=3, initial_prompt="Daybreak, Icicle, Anvil, Twinspark, Nightjar, Salamandra.")[0]).strip()
        s = difflib.SequenceMatcher(None, want, norm(heard)).ratio()
        exp = 0.35 + len(c["text"]) * 0.066                      # about how long it should last
        bad = max(0, d / exp - 1.7) + max(0, 0.45 - d / exp)      # far too long = stray sounds; far too short = swallowed
        score = s - bad
        if best is None or score > best[0]: best = (score, a, heard, d, k, s)
        if score >= (0.80 if c["name"] else 0.97): break
    if best is None: rep.append({"id": c["id"], "score": 0}); continue
    sf.write("/tmp/b.wav", best[1], m.sr)
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", "/tmp/b.wav", "-af", "loudnorm=I=-16:TP=-1.5:LRA=11,afade=t=in:d=0.01", "-ar", "24000", "-ac", "1", "-c:a", "libvorbis", "-q:a", "3", f"out/{c['id']}.ogg"], check=True)
    rep.append({"id": c["id"], "text": c["text"], "heard": best[2], "score": round(best[0], 3), "match": round(best[5], 3), "sec": round(best[3], 2), "take": best[4]}); print(rep[-1], flush=True)
json.dump(rep, open(f"out/report_{i}.json", "w"))
