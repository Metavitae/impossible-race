# The finish line call (founder, Dec 29: "record the finish line call in both languages"). usage: meta.py es|en L|D
# The excited voice of each commentator (hot_*.wav), as in the Final. The whole call and the single sentence are both recorded (the double one hung in Spanish on Dec 28).
import sys, signal, os, json
lang, who = sys.argv[1:3]; sys.argv = ["x", lang, "0", "1"]
src = open("narration/emotion/record.py").read(); exec(src[:src.index("def best(")])
TEXT = {"es": ["¡Ahí está la meta! ¡Ahí está la meta!", "¡Ahí está la meta!"], "en": ["There's the line! There's the finish line!", "There's the finish line!"]}[lang]
ref = f"narration/emotion/hot_{lang}_{who}.wav"; top = 1.3 if lang == "es" else 1.1
def late(*_): raise TimeoutError()
signal.signal(signal.SIGALRM, late); os.makedirs("out", exist_ok=True); rep = []
for k in range(14):
    text = TEXT[k % 2]; e, g, t = [(.85, .4, .8), (1.0, .3, .8), (top, .3, .85)][(k // 2) % 3]; torch.manual_seed(4100 + k * 77); signal.alarm(240)
    try:
        a = m.generate(text, audio_prompt_path=ref, exaggeration=e, cfg_weight=g, temperature=t, **kw).squeeze(0).cpu().numpy(); signal.alarm(0)
    except TimeoutError: print(k, "hung", flush=True); continue
    w = int(m.sr * .02); r = np.array([np.sqrt(np.mean(a[j:j + w] ** 2)) for j in range(0, len(a) - w, w)]); on = np.where(r > max(.012, r.max() * .04))[0] if len(r) else []
    if len(on) == 0: continue
    a = a[max(0, on[0] - 2) * w: min(len(a), (on[-1] + 5) * w)]; f = f"{lang}_{who}_{'double' if k % 2 == 0 else 'single'}_{k:02d}"; sf.write(f"out/{f}.wav", a, m.sr)
    heard = " ".join(s.text for s in ear.transcribe(f"out/{f}.wav", language=lang, beam_size=3)[0]).strip(); mid, move = pitch(a, m.sr)
    rep.append({"file": f, "text": text, "heard": heard, "clear": round(difflib.SequenceMatcher(None, norm(text), norm(heard)).ratio(), 3), "mid": round(mid, 1), "move": round(move, 1), "sec": round(len(a) / m.sr, 2), "peak": round(float(abs(a).max()), 2)})
    print(rep[-1], flush=True); json.dump(rep, open(f"out/{lang}_{who}.json", "w"), ensure_ascii=False, indent=0)
