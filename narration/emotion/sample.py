# Livelier commentators (founder, Dec 27). usage: sample.py es|en L|D A|B
# A = the same voice, the liveliest of several clear takes. B = first a shouted take of the same voice becomes its reference, then the same.
import json, sys, os, re, difflib, subprocess, unicodedata
import torch, numpy as np, soundfile as sf
from huggingface_hub import hf_hub_download as get
from faster_whisper import WhisperModel
lang, who, ver = sys.argv[1:4]; ref = f"/tmp/ref_{lang}_{who}.wav"
if lang == "es":
    import chatterbox.mtl_tts as mt
    D = "/tmp/ck"; os.makedirs(D, exist_ok=True); ES = "ResembleAI/Chatterbox-Multilingual-es-mx-latam"
    for repo, f, to in [("ResembleAI/chatterbox", "ve.pt", "ve.pt"), ("ResembleAI/chatterbox", "conds.pt", "conds.pt"), ("ResembleAI/chatterbox", "Cangjie5_TC.json", "Cangjie5_TC.json"),
                        (ES, "t3_es_mx_latam.safetensors", "t3_es_mx_latam.safetensors"), (ES, "s3gen_v3.pt", "s3gen.pt"), (ES, "grapheme_mtl_merged_expanded_v1.json", "grapheme_mtl_merged_expanded_v1.json")]:
        if not os.path.exists(f"{D}/{to}"): os.symlink(os.path.realpath(get(repo, f)), f"{D}/{to}")
    _load = mt.S3Gen.load_state_dict     # this file leaves out two fixed tables made at start-up; anything else missing is an error
    def load(self, sd, strict=True, **kw):
        r = _load(self, sd, strict=False, **kw); left = set(r.missing_keys) - {"tokenizer._mel_filters", "tokenizer.window"}
        assert not left and not r.unexpected_keys, (left, r.unexpected_keys)
        return r
    mt.S3Gen.load_state_dict = load
    m = mt.ChatterboxMultilingualTTS.from_local(D, "cpu", t3_model="t3_es_mx_latam.safetensors"); kw = {"language_id": "es"}
else:
    from chatterbox.tts import ChatterboxTTS
    m = ChatterboxTTS.from_pretrained(device="cpu"); kw = {}
ear = WhisperModel("small" if lang == "es" else "small.en", device="cpu", compute_type="int8")
norm = lambda t: re.sub(r"[^a-z]", "", unicodedata.normalize("NFD", t.lower().replace("30", "treinta" if lang == "es" else "thirty")))
def pitch(x, sr):
    """middle pitch in semitones over 100 Hz, and how far it moves (10th to 90th percentile)"""
    n, h = int(sr * .04), int(sr * .015); pk = np.sqrt(np.mean(x ** 2)); out = []
    for i in range(0, len(x) - n, h):
        w = x[i:i + n]
        if np.sqrt(np.mean(w ** 2)) < pk * .4: continue
        w = (w - w.mean()) * np.hanning(n); a = np.fft.irfft(abs(np.fft.rfft(w, 2 * n)) ** 2)[:n]; a = a / (a[0] + 1e-9); lo, hi = sr // 520, sr // 75; k = lo + int(np.argmax(a[lo:hi]))
        if a[k] > .45: out.append(sr / k)
    if len(out) < 8: return 0.0, 0.0
    s = 12 * np.log2(np.array(out) / 100); md = np.median(s); s = s[abs(s - md) < 11]; return float(md), float(np.percentile(s, 90) - np.percentile(s, 10))
def takes(text, ref, sets, n, seed):
    res = []
    for k in range(n):
        e, g, t = sets[k % len(sets)]; torch.manual_seed(seed + k * 77)
        a = m.generate(text, audio_prompt_path=ref, exaggeration=e, cfg_weight=g, temperature=t, **kw).squeeze(0).cpu().numpy()
        w = int(m.sr * .02); r = np.array([np.sqrt(np.mean(a[j:j + w] ** 2)) for j in range(0, len(a) - w, w)]); on = np.where(r > max(.012, r.max() * .04))[0] if len(r) else []
        if len(on) == 0: continue
        a = a[max(0, on[0] - 2) * w: min(len(a), (on[-1] + 5) * w)]; d = len(a) / m.sr; sf.write("/tmp/t.wav", a, m.sr)
        heard = " ".join(s.text for s in ear.transcribe("/tmp/t.wav", language=lang, beam_size=3, initial_prompt="Daybreak, Anvil, Nightjar.")[0]).strip()
        exp = .35 + len(text) * .07; clear = difflib.SequenceMatcher(None, norm(text), norm(heard)).ratio() - max(0, d / exp - 1.8) - max(0, .45 - d / exp); mid, move = pitch(a, m.sr)
        res.append({"a": a, "clear": round(clear, 3), "mid": round(mid, 1), "move": round(move, 1), "live": round(mid + .6 * move, 1), "heard": heard, "sec": round(d, 2), "set": (e, g, t)})
        print({q: v for q, v in res[-1].items() if q != "a"}, flush=True)
    top = max(r["clear"] for r in res); ok = [r for r in res if r["clear"] >= min(.93, top)]
    # too high is a squeak, not excitement: the liveliest take under the ceiling, else the lowest one
    return max([r for r in ok if r["mid"] <= CAP] or [min(ok, key=lambda r: r["mid"])], key=lambda r: r["live"])
CAP = {"es": {"L": 17, "D": 12}, "en": {"L": 18, "D": 13}}[lang][who] + (2 if ver == "B" else 0)     # semitones over 100 Hz
HOT = [(1.0, .30, .80), (1.3, .30, .85), (1.6, .25, .80)]
if lang == "en": HOT = [(.85, .35, .80), (1.0, .30, .80), (1.15, .30, .80)]     # over 1.3 the English voice jumps far too high; os.makedirs("out", exist_ok=True); rep = []
if ver == "B":
    T = {"es": "¡Increíble! ¡Increíble lo que estamos viendo! ¡Se van, se van, se van! ¡Qué carrera, señoras y señores, qué carrera!", "en": "Unbelievable! Unbelievable what we are seeing! There they go, there they go! What a race, ladies and gentlemen, what a race!"}[lang]
    b = takes(T, ref, HOT, 7, 300); ref = "/tmp/hot.wav"; sf.write(ref, b["a"], m.sr); sf.write(f"out/ref_{lang}_{who}.wav", b["a"], m.sr); rep.append({**{q: v for q, v in b.items() if q != "a"}, "text": "REFERENCE"})
for i, (kind, text) in enumerate(json.load(open("narration/emotion/lines.json"))[lang][who]):
    b = takes(text, ref, HOT, 6, 7000); f = f"{lang}_{ver}_{who}_{i}_{kind}"; sf.write("/tmp/b.wav", b["a"], m.sr)
    subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-y", "-i", "/tmp/b.wav", "-af", "loudnorm=I=-16:TP=-1.5:LRA=11", "-ar", "24000", "-ac", "1", f"out/{f}.wav"], check=True)
    rep.append({**{q: v for q, v in b.items() if q != "a"}, "text": text, "file": f})
json.dump(rep, open(f"out/{lang}_{ver}_{who}.json", "w"), ensure_ascii=False, indent=0)
