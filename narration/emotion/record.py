# Records one share of the livelier commentators (founder, Dec 27: A for normal races, B for the Final). usage: record.py es|en share shares [A|B]
# A = the usual voice, the liveliest clear take. B = the voice learned from its own shouted sample (hot_*.wav), the one the founder heard.
import json, sys, os, re, difflib, subprocess, unicodedata
import torch, numpy as np, soundfile as sf
from huggingface_hub import hf_hub_download as get
from faster_whisper import WhisperModel
lang, share, shares = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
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
CAP = {"es": {"L": 17, "D": 12}, "en": {"L": 18, "D": 13}}[lang]; FLOOR = {"es": {"L": 10.5, "D": 5.5}, "en": {"L": 13, "D": 8}}[lang]     # semitones over 100 Hz: under the floor it is flat, over the ceiling a squeak
NUM = {"1": "uno", "2": "dos", "3": "tres", "4": "cuatro", "5": "cinco", "6": "seis"} if lang == "es" else {"1": "one", "2": "two", "3": "three", "4": "four", "5": "five", "6": "six"}
_norm = norm
def norm(t):
    t = t.lower()
    if lang == "es": t = re.sub(r"\b1er\b", "primer", t); t = re.sub(r"\b3er\b", "tercer", t); t = re.sub(r"\b([245])[ºo°]\b", lambda x: {"2": "segundo", "4": "cuarto", "5": "quinto"}[x[1]], t)
    if lang == "en": t = re.sub(r"\bp ?-?([1-6])\b", r"p \1", t)
    return _norm(re.sub(r"\b[1-6]\b", lambda x: NUM[x[0]], t))
def best(text, who, ver, mood):
    ref = f"/tmp/ref_{lang}_{who}.wav" if ver == "A" else f"narration/emotion/hot_{lang}_{who}.wav"; up = 2 if ver == "B" else 0; calm = mood in ("dry", "warm")
    cap, floor = CAP[who] + up, FLOOR[who] + (3 if ver == "B" else 0) - (2 if calm else 0)
    # the jokes and the warm lines stay a little calmer than the shouts, or they stop being funny
    top = 1.3 if lang == "es" else 1.1; sets = [(.85, .35, .80), (1.0, .30, .80)] if calm else [(1.0, .30, .80), (top, .30, .85)]; res = []
    for k in range(6):
        e, g, t = sets[k % 2]; torch.manual_seed(7000 + k * 77)
        a = m.generate(text, audio_prompt_path=ref, exaggeration=e, cfg_weight=g, temperature=t, **kw).squeeze(0).cpu().numpy()
        w = int(m.sr * .02); r = np.array([np.sqrt(np.mean(a[j:j + w] ** 2)) for j in range(0, len(a) - w, w)]); on = np.where(r > max(.012, r.max() * .04))[0] if len(r) else []
        if len(on) == 0: continue
        a = a[max(0, on[0] - 2) * w: min(len(a), (on[-1] + 5) * w)]; d = len(a) / m.sr; sf.write("/tmp/t.wav", a, m.sr)
        heard = " ".join(s.text for s in ear.transcribe("/tmp/t.wav", language=lang, beam_size=3, initial_prompt="Daybreak, Icicle, Anvil, Twinspark, Nightjar, Salamandra, Lyra, Dex, Auren, Cobre, Brasa, Cian, Albor, Umbra.")[0]).strip()
        exp = .35 + len(text) * .07; clear = difflib.SequenceMatcher(None, norm(text), norm(heard)).ratio() - max(0, d / exp - 1.8) - max(0, .45 - d / exp); mid, move = pitch(a, m.sr)
        res.append({"a": a, "clear": round(clear, 3), "mid": round(mid, 1), "move": round(move, 1), "heard": heard, "sec": round(d, 2), "take": k})
        good = [r for r in res if r["clear"] >= .95 and (floor <= r["mid"] <= cap or r["mid"] == 0)]
        if len(good) >= 2 or (good and k >= 3): break      # two good ones are enough to pick from
    if not res: return None
    ok = [r for r in res if r["clear"] >= min(.93, max(r["clear"] for r in res))]
    return max([r for r in ok if r["mid"] <= cap] or [min(ok, key=lambda r: r["mid"])], key=lambda r: r["mid"] + .6 * r["move"])
os.makedirs("out/usual", exist_ok=True); os.makedirs("out/final", exist_ok=True); rep = []
jobs = [(c, v) for c in json.load(open(f"narration/emotion/clips_{lang}.json")) if c["who"] != "N" for v in (sys.argv[4] if len(sys.argv) > 4 else "AB") if c["usual" if v == "A" else "final"]]
for c, v in jobs[share::shares]:
    b = best(c["text"], c["who"], v, c["mood"]); row = {"id": c["id"], "ver": v, "mood": c["mood"], "text": c["text"], "clear": 0}
    if b:
        sf.write("/tmp/b.wav", b["a"], m.sr); row.update({q: x for q, x in b.items() if q != "a"})
        subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-y", "-i", "/tmp/b.wav", "-af", "loudnorm=I=-16:TP=-1.5:LRA=11,afade=t=in:d=0.01", "-ar", "24000", "-ac", "1", "-c:a", "libvorbis", "-q:a", "3", f"out/{'usual' if v == 'A' else 'final'}/{c['id']}.ogg"], check=True)
    rep.append(row); print(row, flush=True); json.dump(rep, open(f"out/report_{share}.json", "w"), ensure_ascii=False, indent=0)
