# The recordings downloaded from the voice workflow -> the game. usage: import_clips.py es|en <folder with the bank_* folders>
# out/usual/*.ogg -> assets/voices[_es], out/final/*.ogg -> assets/voices[_es]_final, and the bank. Files of the same name are replaced; prints what is missing or weak.
import sys, os, glob, json, shutil
lang, src = sys.argv[1:3]; H = os.path.dirname(os.path.abspath(__file__)); A = os.path.join(H, "..", "..", "app", "src", "main", "assets"); e = "_es" if lang == "es" else ""
clips = [c for c in json.load(open(f"{H}/clips{e}.json", encoding="utf-8")) if c["who"] != "N"]
rep = [r for f in glob.glob(src + "/**/report_*.json", recursive=True) for r in json.load(open(f))]
for kind, folder in (("usual", "voices" + e), ("final", f"voices{e}_final")):
    files = {os.path.basename(f): f for f in glob.glob(f"{src}/**/{kind}/*.ogg", recursive=True)}
    if not files: print(kind, "nothing downloaded, left as it is"); continue
    want = {c["id"] + ".ogg" for c in clips if c[kind]}; print(kind, len(files), "files, missing:", sorted(want - set(files)))
    os.makedirs(f"{A}/{folder}", exist_ok=True)
    for n, f in files.items(): shutil.copyfile(f, f"{A}/{folder}/{n}")
    old = [n for n in os.listdir(f"{A}/{folder}") if n.endswith(".ogg") and n not in want]; print("  in the game but not in the bank (to remove):", len(old), old[:4])
shutil.copyfile(f"{H}/bank{e}.json", f"{A}/voices{e}/bank.json")
for r in sorted(rep, key=lambda r: r["clear"]):
    if r["clear"] < .93: print(r["clear"], r["ver"], r.get("mid"), r["id"], "|", r["text"], "|", r.get("heard"))
print(len(rep), "recordings; middle pitch by voice:", {(w, v): round(sorted(x)[len(x) // 2], 1) for w in "ld" for v in "AB" if (x := [r["mid"] for r in rep if r["id"][0] == w and r["ver"] == v and r.get("mid")])})
