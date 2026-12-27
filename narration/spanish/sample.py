# Spanish voice samples. usage: sample.py who version   (A = today's voice speaking Spanish, B = a native Spanish voice)
# Chatterbox Multilingual V3, Latin American Spanish finetune (MIT). Up to 4 takes each, listened back by Whisper, best one kept.
import json, sys, os, re, difflib, shutil, subprocess, unicodedata
import torch, numpy as np, soundfile as sf
from huggingface_hub import hf_hub_download as get
from chatterbox.mtl_tts import ChatterboxMultilingualTTS
from faster_whisper import WhisperModel
who, ver = sys.argv[1], sys.argv[2]
D = "/tmp/ck"; os.makedirs(D, exist_ok=True); ES = "ResembleAI/Chatterbox-Multilingual-es-mx-latam"
for repo, f, to in [("ResembleAI/chatterbox", "ve.pt", "ve.pt"), ("ResembleAI/chatterbox", "conds.pt", "conds.pt"), ("ResembleAI/chatterbox", "Cangjie5_TC.json", "Cangjie5_TC.json"),
                    (ES, "t3_es_mx_latam.safetensors", "t3_es_mx_latam.safetensors"), (ES, "s3gen_v3.pt", "s3gen.pt"), (ES, "grapheme_mtl_merged_expanded_v1.json", "grapheme_mtl_merged_expanded_v1.json")]:
    if not os.path.exists(f"{D}/{to}"): os.symlink(os.path.realpath(get(repo, f)), f"{D}/{to}")
# the V3 speech decoder file leaves out two fixed tables (mel filters, window): the ones made at start-up are kept, anything else missing is an error
import chatterbox.mtl_tts as mt
_load = mt.S3Gen.load_state_dict
def load(self, sd, strict=True, **kw):
    r = _load(self, sd, strict=False, **kw); left = set(r.missing_keys) - {"tokenizer._mel_filters", "tokenizer.window"}
    assert not left and not r.unexpected_keys, (left, r.unexpected_keys)
    return r
mt.S3Gen.load_state_dict = load
m = ChatterboxMultilingualTTS.from_local(D, "cpu", t3_model="t3_es_mx_latam.safetensors")
ear = WhisperModel("small", device="cpu", compute_type="int8")
M = {"hype": (0.85, 0.35, 0.80), "shout": (1.05, 0.30, 0.80), "tense": (0.70, 0.35, 0.75), "dry": (0.55, 0.40, 0.75), "warm": (0.75, 0.35, 0.80), "solemn": (0.45, 0.40, 0.65), "proud": (0.65, 0.35, 0.70)}
ref = "narration/onyx_reference.wav" if (who, ver) == ("narrador", "A") else f"/tmp/ref_{who}_{ver}.wav"
norm = lambda t: re.sub(r"[^a-z]", "", unicodedata.normalize("NFD", t.lower()))
os.makedirs("out", exist_ok=True); rep = []
for n, (name, mood, text) in enumerate(json.load(open("narration/spanish/samples.json"))[who], 1):
    e, g, t = M[mood]; best = None
    if ver == "A": g = 0.0     # an English reference: no guidance, so its accent carries over less
    for k in range(4):
        torch.manual_seed(5000 + k * 77)
        a = m.generate(text, language_id="es", audio_prompt_path=ref, exaggeration=e, cfg_weight=g, temperature=t).squeeze(0).cpu().numpy()
        w = int(m.sr * 0.02); r = np.array([np.sqrt(np.mean(a[j:j + w] ** 2)) for j in range(0, len(a) - w, w)]); on = np.where(r > max(0.012, r.max() * 0.04))[0]
        if len(on) == 0: continue
        a = a[max(0, on[0] - 2) * w: min(len(a), (on[-1] + 5) * w)]; d = len(a) / m.sr
        sf.write("/tmp/t.wav", a, m.sr)
        heard = " ".join(s.text for s in ear.transcribe("/tmp/t.wav", language="es", beam_size=3, initial_prompt="Daybreak, Anvil, Nightjar, Salamandra.")[0]).strip()
        s = difflib.SequenceMatcher(None, norm(text), norm(heard)).ratio(); exp = 0.35 + len(text) * 0.07
        score = s - max(0, d / exp - 1.8) - max(0, 0.45 - d / exp)
        print(name, k, round(score, 3), round(d, 2), heard, flush=True)
        if best is None or score > best[0]: best = (score, a, heard, d)
        if score >= 0.96: break
    assert best, f"no sound for {name}"
    sf.write("/tmp/b.wav", best[1], m.sr); f = f"{who}_{ver}_{n}_{name}"
    subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-y", "-i", "/tmp/b.wav", "-af", "loudnorm=I=-16:TP=-1.5:LRA=11", "-ar", "24000", "-ac", "1", f"out/{f}.wav"], check=True)
    rep.append({"file": f, "text": text, "heard": best[2], "score": round(best[0], 3), "sec": round(best[3], 2)})
json.dump(rep, open(f"out/{who}_{ver}.json", "w"), ensure_ascii=False, indent=1)
