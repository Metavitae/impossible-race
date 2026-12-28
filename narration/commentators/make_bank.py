# lines.txt -> bank.json (what the game reads: groups of sentences) and clips.json (every recording: id, who, mood, what to say)
import json, re, os
from final_common import lines
H = os.path.dirname(os.path.abspath(__file__))
SHIPS = ["Daybreak", "Icicle", "Anvil", "Twinspark", "Nightjar", "Salamandra"]
PL = {"Lumen":"Loomen","Miel":"Mee-ell","Escarcha":"Escarcha","Roca":"Roca","Anillo":"Aneeyo","Polvo":"Polvo","Charco":"Charco","Vidrio":"Veedrio","Imán":"Eemahn","Aro":"Ahro",
 "Ceniza":"Seneesa","Lava":"Lava","Viento":"Vee-ento","Horno":"Orno","Corona":"Corona","Hielo":"Yellow","Bruma":"Brooma","Cristal":"Cristal","Ancla":"Ankla","Halo":"Ahlo",
 "Abismo":"Abeesmo","Llama":"Yahma","Nieve":"Nee-eveh","Aceite":"Assay-teh","Órbita":"Orbeeta","Sombra":"Sombra","Noche":"Nocheh","Tormenta":"Tormenta","Fragua":"Frahgwa","Final":"Feenahl"}
PL["Hielo"] = "Yeh-lo"
NUM = ["zero", "one", "two", "three", "four", "five", "six"]
def slug(who, t):
    import unicodedata
    t = unicodedata.normalize("NFD", t.lower()).encode("ascii", "ignore").decode()
    return who.lower() + "_" + re.sub(r"[^a-z0-9]+", "_", t).strip("_")
bank, clips = {}, {}
for g, a, b, who, mood, text, usual, final in lines(H, "lines.txt", "lines_final.txt"):
    parts = text.split(" / "); bank.setdefault(g, []).append({"w": who, "p": parts})
    for p in parts:
        for s in (SHIPS if "{s}" in p else [""]):
            for pl in (PL if "{pl}" in p else [""]):
                for n in (range(a, b + 1) if "{n}" in p else [0]):
                    shown = p.replace("{s}", s).replace("{pl}", pl).replace("{n}", str(n))
                    said = p.replace("{s}", s).replace("{pl}", PL.get(pl, "")).replace("P{n}", "P " + NUM[n]).replace("{n}", NUM[n])
                    c = clips.setdefault(slug(who, shown), {"id": slug(who, shown), "who": who, "mood": mood, "text": said, "name": pl, "usual": False, "final": False})
                    c["usual"] |= usual; c["final"] |= final and pl in ("", "Final")
json.dump(bank, open(H + "/bank.json", "w"), ensure_ascii=False, indent=0)
json.dump(list(clips.values()), open(H + "/clips.json", "w"), ensure_ascii=False, indent=0)
from collections import Counter
print(len(clips), Counter(c["who"] for c in clips.values()), max(len(c) for c in clips), "usual", sum(c["usual"] for c in clips.values()), "Final", sum(c["final"] for c in clips.values()))
