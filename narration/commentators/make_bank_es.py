# lines_es.txt + lines_final_es.txt + the narrator's sentences (timing.json through es.txt) -> bank_es.json (what the game reads) and clips_es.json (every Spanish recording)
import json, re, os, unicodedata
from collections import Counter
from final_common import lines
H = os.path.dirname(os.path.abspath(__file__)); R = os.path.join(H, "..", "..")
SHIPS = ["Daybreak", "Icicle", "Anvil", "Twinspark", "Nightjar", "Salamandra"]
PL = ["Lumen","Miel","Escarcha","Roca","Anillo","Polvo","Charco","Vidrio","Imán","Aro","Ceniza","Lava","Viento","Horno","Corona","Hielo","Bruma","Cristal","Ancla","Halo","Abismo","Llama","Nieve","Aceite","Órbita","Sombra","Noche","Tormenta","Fragua","Final"]
NUM = ["cero", "uno", "dos", "tres"]; ORD = ["", "primer", "segundo", "tercer", "cuarto", "quinto", "sexto"]
def slug(who, t):   # the same rule as Commentary.file()
    t = unicodedata.normalize("NFD", t.lower()).encode("ascii", "ignore").decode()
    return who.lower() + "_" + re.sub(r"[^a-z0-9]+", "_", t).strip("_")
bank, clips = {}, {}
for g, a, b, who, mood, text, usual, final in lines(H, "lines_es.txt", "lines_final_es.txt"):
    parts = text.split(" / "); bank.setdefault(g, []).append({"w": who, "p": parts})
    for p in parts:
        for s in (SHIPS if "{s}" in p else [""]):
            for pl in (PL if "{pl}" in p else [""]):
                for n in (range(a, b + 1) if "{n}" in p else [0]):
                    f = lambda x: x.replace("{s}", s).replace("{pl}", pl)
                    shown = f(p).replace("{n}", str(n)); said = f(p)
                    if "P{n}" in said: said = said.replace("P{n}", ORD[n] + " lugar"); said = re.sub(r"^(¡?)([a-z])", lambda m: m[1] + m[2].upper(), said)
                    elif "{n}" in said: said = said.replace("{n}", NUM[n])
                    c = clips.setdefault(slug(who, shown), {"id": slug(who, shown), "who": who, "mood": mood, "text": said, "usual": False, "final": False})
                    c["usual"] |= usual; c["final"] |= final and pl in ("", "Final")
es = {}
for l in open(R + "/app/src/main/resources/es.txt", encoding="utf-8"):
    if " => " in l and l[0] != "#": k, v = l.rstrip("\n").split(" => ", 1); es[k] = v
t = json.load(open(R + "/app/src/main/assets/narration/timing.json")); names = []
for key, v in t.items():
    for i, (_, _, s) in enumerate(v["cues"]):
        if s not in es: names.append(s)
        clips[f"n_{key}_{i:02d}"] = {"id": f"n_{key}_{i:02d}", "who": "N", "mood": "proud" if (key == "origin" and i >= 7) or key == "end" else "solemn", "text": es.get(s, s), "usual": True, "final": False}
json.dump(bank, open(H + "/bank_es.json", "w"), ensure_ascii=False, indent=0)
json.dump(list(clips.values()), open(H + "/clips_es.json", "w"), ensure_ascii=False, indent=0)
print(len(clips), Counter(c["who"] for c in clips.values()), "usual", sum(c["usual"] and c["who"] != "N" for c in clips.values()), "Final", sum(c["final"] for c in clips.values()), "longest name", max(map(len, clips))); print("said as they are:", names)
