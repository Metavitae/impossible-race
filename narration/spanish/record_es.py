# Records one share of clips_es.json in the native Spanish voices (founder, Dec 27: B for all three). usage: record_es.py share shares
# Chatterbox Multilingual V3, Latin American Spanish finetune (MIT). Up to 5 takes each, listened back by Whisper, best one kept.
import json, sys, os, re, difflib, shutil, subprocess, unicodedata
import torch, numpy as np, soundfile as sf
from huggingface_hub import hf_hub_download as get
from chatterbox.mtl_tts import ChatterboxMultilingualTTS
from faster_whisper import WhisperModel
share, shares = int(sys.argv[1]), int(sys.argv[2])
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
NUM = {"1": "uno", "2": "dos", "3": "tres", "4": "cuatro", "5": "cinco", "6": "seis", "30": "treinta", "501": "quinientos un"}
def norm(t):
    t = re.sub(r"\b1er\b", "primer", t.lower()); t = re.sub(r"\b3er\b", "tercer", t); t = re.sub(r"\d+", lambda x: NUM.get(x[0], x[0]), t)
    return re.sub(r"[^a-z]", "", unicodedata.normalize("NFD", t))
os.makedirs("out", exist_ok=True); rep = []
redo = json.load(open("narration/spanish/redo.json"))   # ids to record again with other takes; empty = the whole bank
for c in [c for c in json.load(open("narration/spanish/clips_es.json")) if not redo or c["id"] in redo][share::shares]:
    e, g, t = M[c["mood"]]; text = c["text"]; best = None
    for k in range(8 if redo else 5):
        torch.manual_seed((9100 if redo else 5000) + k * 77)
        a = m.generate(text, language_id="es", audio_prompt_path=f"/tmp/ref_{c['who']}.wav", exaggeration=e, cfg_weight=g, temperature=t).squeeze(0).cpu().numpy()
        w = int(m.sr * 0.02); r = np.array([np.sqrt(np.mean(a[j:j + w] ** 2)) for j in range(0, len(a) - w, w)]); on = np.where(r > max(0.012, r.max() * 0.04))[0] if len(r) else []
        if len(on) == 0: continue
        a = a[max(0, on[0] - 2) * w: min(len(a), (on[-1] + 5) * w)]; d = len(a) / m.sr
        sf.write("/tmp/t.wav", a, m.sr)
        heard = " ".join(s.text for s in ear.transcribe("/tmp/t.wav", language="es", beam_size=3, initial_prompt="Daybreak, Icicle, Anvil, Twinspark, Nightjar, Salamandra, Auren, Cobre, Brasa, Cian, Albor, Umbra.")[0]).strip()
        s = difflib.SequenceMatcher(None, norm(text), norm(heard)).ratio(); exp = 0.35 + len(text) * 0.07
        score = s - max(0, d / exp - 1.8) - max(0, 0.45 - d / exp)
        if best is None or score > best[0]: best = (score, a, heard, d, k)
        if score >= 0.995 or (not redo and score >= 0.97): break
    if best is None: rep.append({"id": c["id"], "score": 0, "text": text}); print("NOTHING", c["id"], flush=True); continue
    sf.write("/tmp/b.wav", best[1], m.sr)
    # the narrator's sentences are joined later, so they stay lossless; the commentators' go straight into the game
    if c["who"] == "N": subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-y", "-i", "/tmp/b.wav", "-ac", "1", f"out/{c['id']}.flac"], check=True)
    else: subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-y", "-i", "/tmp/b.wav", "-af", "loudnorm=I=-16:TP=-1.5:LRA=11,afade=t=in:d=0.01", "-ar", "24000", "-ac", "1", "-c:a", "libvorbis", "-q:a", "3", f"out/{c['id']}.ogg"], check=True)
    rep.append({"id": c["id"], "text": text, "heard": best[2], "score": round(best[0], 3), "sec": round(best[3], 2), "take": best[4]}); print(rep[-1], flush=True)
    json.dump(rep, open(f"out/report_{share}.json", "w"), ensure_ascii=False, indent=0)
