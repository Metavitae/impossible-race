# Last lap samples (founder, Dec 28: the voices climb through the lap, in every race). usage: lap.py es|en line. Keeps every clear take; the mix picks.
import sys, json
lang, i = sys.argv[1], int(sys.argv[2]); L = json.load(open("narration/lastlap/lines.json"))[lang]; who, level, text = L[i]
sys.argv = ["x", lang, who, "B"]
src = open("narration/emotion/sample.py").read(); exec(src[:src.index("CAP = ")])
CAP = 99
_n = norm; norm = lambda t: re.sub(r'(.)\1+', r'\1', _n(t))     # a stretched word counts as the word
soft, hot = f"/tmp/ref_{lang}_{who}.wav", f"narration/emotion/hot_{lang}_{who}.wav"; hi = 1.6 if lang == "es" else 1.15
SETS = {1: [(soft, .5, .5, .7), (soft, .7, .4, .8)], 2: [(soft, .85, .35, .8), (soft, 1.0, .3, .8)], 3: [(soft, 1.0, .3, .8), (hot, .85, .3, .8)], 4: [(hot, 1.0, .3, .8), (hot, hi, .3, .85)], 5: [(hot, 1.0, .3, .8), (hot, hi, .25, .85)]}[level]
os.makedirs("out", exist_ok=True); rep = []
for k in range(10):
    ref, e, g, t = SETS[k % 2]
    try: b = takes(text, ref, [(e, g, t)], 1, 9000 + k * 131)
    except ValueError: continue      # nothing to hear in this take
    r = b[0] if isinstance(b, list) else b
    f = f"{lang}_{i:02d}_{who}{level}_{k}"; sf.write(f"out/{f}.wav", r["a"], m.sr); rep.append({**{q: v for q, v in r.items() if q != "a"}, "file": f, "text": text})
json.dump(rep, open(f"out/{lang}_{i:02d}.json", "w"), ensure_ascii=False, indent=0)
