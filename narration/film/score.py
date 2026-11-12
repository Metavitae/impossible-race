# The Suns' film scores (founder, Nov 12): real recorded instruments only (VSCO-2-CE, CC0, via SoundPortrait samples),
# the feeling of a muse, never their melodies. Muses: Cobre Morricone, Brasa Vangelis, Cian Rota, Albor Vangelis,
# Umbra Morricone, and at its Final, Williams. (Auren keeps its own score: score_auren.py, the Villeneuve swell.)
# Usage: python3 score.py 1 2 3 4 5   -> assets/film/<sun>_score.ogg, timed to the narrator (same plan as FilmActivity).
import json, os, subprocess, sys, unicodedata
S = os.path.expanduser("~/SoundPortrait/www/samples")
A = os.path.expanduser("~/ImpossibleRace/app/src/main/assets")
PRE = 3.0
NAMES = ["auren", "cobre", "brasa", "cian", "albor", "umbra"]
PLANETS = [["Lumen", "Miel", "Escarcha", "Roca", "Anillo"], ["Polvo", "Charco", "Vidrio", "Iman", "Aro"], ["Ceniza", "Lava", "Viento", "Horno", "Corona"],
           ["Hielo", "Bruma", "Cristal", "Ancla", "Halo"], ["Abismo", "Llama", "Nieve", "Aceite", "Orbita"], ["Sombra", "Noche", "Tormenta", "Fragua", "Final"]]

def plain(s): return "".join(c for c in unicodedata.normalize("NFD", s) if unicodedata.category(c) != "Mn").lower()

def plan(sun):
    """The film's plan from the narrator's cues: {table, visits[5], system, end} in film seconds (same rule as FilmActivity.Plan)."""
    t = json.load(open(f"{A}/narration/timing.json"))[f"sun{sun}"]; cues = t["cues"]
    pc = []
    for name in PLANETS[sun]:
        pc.append(next(i for i, c in enumerate(cues) if (plain(c[2])[4:] if plain(c[2]).startswith("and ") else plain(c[2])).startswith(plain(name))))
    table = cues[pc[0] - 1][0] + PRE
    visits = [cues[i][0] + PRE for i in pc]
    after = len(cues) - 1 - pc[4]
    system = cues[len(cues) - 2][0] + PRE if after >= 2 else cues[pc[4]][1] + PRE + 0.3
    end = max(PRE + t["length"] + 7.0, system + 8.5)
    return {"table": table, "visits": visits, "system": system, "end": end, "cues": [(c[0] + PRE, c[1] + PRE) for c in cues], "pc": pc}

def build(sun):
    p = plan(sun); L = p["end"]; ev = []
    def add(f, t, v): ev.append((f, max(0.0, t), v))
    hits = [0.4, p["table"] - 0.3, p["system"] - 0.4]
    if sun == 1:   # COBRE · Morricone: a lone trumpet calling across a wide sky, a low string drone, harp like a guitar
        t = PRE
        while t < L - 3: add("cinematic/strings_D4.ogg", t, 0.22); add("cinematic/cello_D3.ogg", t + 2.5, 0.25); t += 5
        for h in hits: add("cinematic/timpani_1.ogg", h, 0.45); add("cinematic/harp_A2.ogg", h, 0.5)
        for h in hits[:2]: add("winds/trumpet_l_A3.ogg", h + 0.3, 0.55); add("winds/trumpet_l_D5.ogg", h + 2.0, 0.5)
        for v in p["visits"]: add("cinematic/harp_G3.ogg", v - 0.1, 0.35); add("winds/mtrumpet_G4.ogg", v + 1.6, 0.22)
        add("winds/trumpet_l_D5.ogg", p["system"], 0.6); add("winds/horn_l_D3.ogg", p["system"], 0.55); add("cinematic/strings_A4.ogg", p["system"] + 0.2, 0.35)
    elif sun in (2, 4):   # BRASA / ALBOR · Vangelis: big slow warm pads that breathe, horns swelling under them
        t = PRE - 1; k = 0
        pads = ["cinematic/strings_G3.ogg", "cinematic/strings_D4.ogg"] if sun == 2 else ["cinematic/strings_A4.ogg", "cinematic/strings_D4.ogg"]
        while t < L - 3:
            wave = 0.26 if sun == 2 else (0.16 + 0.12 * (k % 2))   # Albor: its pull comes in waves
            add(pads[k % 2], t, wave); add("cinematic/cello_G2.ogg" if sun == 2 else "cinematic/cello_D3.ogg", t + 1.0, 0.2); t += 3.5; k += 1
        for h in hits: add("winds/horn_l_D3.ogg", h, 0.6); add("winds/horn_l_A3.ogg", h + 0.4, 0.45); add("cinematic/timpani_2.ogg", h, 0.35)
        if sun == 4:
            for v in p["visits"]: add("winds/flute_l_E5.ogg", v + 0.3, 0.25)
        else:
            for v in p["visits"]: add("cinematic/timpani_1.ogg", v - 0.1, 0.22)
        add("cinematic/strings_E5.ogg", p["system"] + 0.5, 0.35); add("winds/horn_l_A3.ogg", p["system"] + 1.5, 0.5)
    elif sun == 3:   # CIAN · Rota: a small, sad waltz: harp on the beat, clarinet and oboe singing over it
        beat = 0.62; t = PRE; n = 0
        while t < L - 3:
            add("cinematic/harp_G3.ogg" if n % 3 == 0 else "cinematic/harp_G4.ogg", t, 0.32 if n % 3 == 0 else 0.16); t += beat; n += 1
        line = ["winds/clarinet_l_D4.ogg", "winds/oboe_l_F4.ogg", "winds/flute_l_A4.ogg", "winds/clarinet_l_As3.ogg"]
        t = PRE + beat * 3; k = 0
        while t < L - 4: add(line[k % 4], t, 0.34); t += beat * 6; k += 1
        for h in hits: add("cinematic/timpani_2.ogg", h, 0.25)
        add("cinematic/strings_D4.ogg", p["system"], 0.3); add("winds/flute_l_A5.ogg", p["system"] + 1.8, 0.28)
    elif sun == 5:   # UMBRA · Morricone in the dark, then at the Final, Williams: the brass rises into the light
        t = PRE
        while t < L - 3: add("winds/tuba_A1.ogg", t, 0.35); add("winds/trombone_As1.ogg", t + 2.5, 0.25); add("cinematic/cello_C2.ogg", t + 1.0, 0.22); t += 5
        for h in hits[:2]: add("cinematic/timpani_1.ogg", h, 0.5); add("winds/mtrumpet_As3.ogg", h + 0.8, 0.3)
        for v in p["visits"][:4]: add("cinematic/timpani_2.ogg", v - 0.1, 0.25)
        f = p["visits"][4]   # the Final: the fanfare
        add("cinematic/timpani_1.ogg", f - 0.2, 0.55); add("winds/trumpet_l_C4.ogg", f + 0.2, 0.55); add("winds/trumpet_l_G4.ogg", f + 1.2, 0.55)
        add("winds/horn_l_C4.ogg", f + 1.2, 0.5); add("winds/trombone_l_C4.ogg", f + 1.2, 0.45)
        s = p["system"]
        for d in (0.0, 0.25): add("cinematic/timpani_1.ogg", s - 0.4 + d, 0.5)
        add("winds/trumpet_l_C4.ogg", s, 0.6); add("winds/trumpet_l_G4.ogg", s, 0.55); add("winds/horn_l_C4.ogg", s, 0.55); add("winds/trombone_l_C4.ogg", s, 0.5)
        add("winds/tuba_D3.ogg", s, 0.4); add("cinematic/strings_G3.ogg", s + 0.3, 0.35); add("winds/trumpet_l_D5.ogg", s + 2.4, 0.5)
    out = f"{A}/film/{NAMES[sun]}_score.ogg"
    args = ["ffmpeg", "-loglevel", "error", "-y"]
    for f, _, _ in ev: args += ["-i", f"{S}/{f}"]
    parts = [f"[{i}:a]aformat=channel_layouts=stereo,volume={v},adelay={int(t*1000)}|{int(t*1000)},apad=whole_dur={L}[a{i}]" for i, (f, t, v) in enumerate(ev)]
    fc = ";".join(parts) + ";" + "".join(f"[a{i}]" for i in range(len(ev))) + f"amix=inputs={len(ev)}:normalize=0,aecho=0.8:0.85:120|260:0.35|0.22,lowpass=f=5200,afade=t=out:st={L-4}:d=4,volume=0.9,atrim=0:{L}[out]"
    subprocess.run(args + ["-filter_complex", fc, "-map", "[out]", "-c:a", "libvorbis", "-q:a", "4", out], check=True)
    print(NAMES[sun], round(L, 1), "s,", len(ev), "notes, plan", {k: (round(v, 1) if isinstance(v, float) else v) for k, v in p.items() if k in ("table", "system", "end")})

for a in sys.argv[1:]: build(int(a))
