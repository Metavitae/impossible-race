#!/usr/bin/env python3
# cut.py: the founder's picks (Dec 22) -> the game's scores, each cut so that its hits fall on the picture. Run: ~/.venvs/cutout/bin/python narration/band/cut.py
# jump(x, at, L): leaves out L seconds from `at` (L < 0: plays them again), at the exact spot where the two beats line up.
import os, subprocess, numpy as np
B = os.path.dirname(os.path.abspath(__file__)); A = B + "/../../app/src/main/"; SR = 44100
def load(n): return np.frombuffer(subprocess.run(["ffmpeg","-v","error","-i",f"{B}/chosen/{n}.ogg","-ar",str(SR),"-ac","2","-f","f32le","-"],capture_output=True,check=True).stdout,np.float32).reshape(-1,2).copy()
def env(m): e = np.sqrt(np.convolve(m*m, np.ones(441)/441, "same")[::44]); return e - e.mean()
def jump(x, at, L, fade=.05):
    m = x.mean(1); a = int(at*SR); W = int(1.2*SR); e0 = env(m[max(0,a-W):a+W]); best = (-9, 0)
    for d in range(-1764, 1765, 44):
        s = max(0,a-W)+int(L*SR)+d
        if s < 0: continue
        e1 = env(m[s:s+len(m[max(0,a-W):a+W])]); n = min(len(e0),len(e1)); c = (e0[:n]*e1[:n]).sum()/np.sqrt((e0[:n]**2).sum()*(e1[:n]**2).sum()+1e-9); best = max(best,(c,d))
    if best[0] < .35 or fade > .1: best = (best[0], 0)   # no clear beat there: trust the plan
    b = a + int(L*SR) + best[1]; F = int(fade*SR); u = np.linspace(0,np.pi/2,F)[:,None]
    print(f"   jump at {at:.2f} by {L:+.2f}: beats alike {best[0]:.2f}, nudged {best[1]/44.1:+.0f} ms")
    return np.concatenate([x[:a], x[a:a+F]*np.cos(u)+x[b:b+F]*np.sin(u), x[b+F:]])
def shift(x, s): return x[int(-s*SR):] if s < 0 else np.concatenate([np.zeros((int(s*SR),2),np.float32), x])
def out(x, path, length, fin=.02, fout=.6, lufs=None):
    x = x[:int(length*SR)].copy(); i, o = int(fin*SR), int(fout*SR); x[:i] *= np.linspace(0,1,i)[:,None]; x[-o:] *= np.cos(np.linspace(0,np.pi/2,o))[:,None]; g = 0.
    if lufs is not None:
        r = subprocess.run(["ffmpeg","-hide_banner","-f","f32le","-ar",str(SR),"-ac","2","-i","-","-af","ebur128","-f","null","-"],input=x.astype(np.float32).tobytes(),capture_output=True).stderr.decode(); g = lufs - float(r.split("I:")[-1].split("LUFS")[0])
    subprocess.run(["ffmpeg","-v","error","-y","-f","f32le","-ar",str(SR),"-ac","2","-i","-","-af",f"volume={g:.2f}dB,alimiter=limit=0.95:level=false","-c:a","libvorbis","-q:a","5",A+path],input=x.astype(np.float32).tobytes(),check=True)
    print(f"{path}: {len(x)/SR:.2f} s, gain {g:+.1f} dB")
# the Presentation: bursts in with the first pilot (8.6), last hit on SIX SUNS GP (27.0). 150 bpm, a bar = 1.6 s
p = load("presentation_4"); T = 6.27; HIT = 32.67
x = jump(p, 11.86, 8.0); x = jump(x, 2.67, -1.6); out(shift(x, 8.6-T-1.6), "res/raw/sixsuns_presentation.ogg", 29.95, .8, 1.2, -13)
x = jump(p, 11.78, 20.8); out(shift(x, 12.45-(HIT-20.8)), "res/raw/sixsuns_intro.ogg", 15.4, .5, 1.0, -13)
# podiums: the three places land on 1.2 / 1.8 / 2.4, already on the take's own pulse (0.3 s); the middle is shortened so that it really ends
out(jump(load("fanfare_podium_1"), 2.60, 4.2, .03), "res/raw/fanfare_podium.ogg", 7.0, .01, .3, -13.5)
out(jump(load("fanfare_final_3"), 2.60, 4.8, .03), "res/raw/fanfare_final.ogg", 10.0, .01, .4, -13.5)
out(load("fanfare_track_1"), "res/raw/fanfare_track.ogg", 6.2, .003, .6, -13.5)   # without the leftover at the end (founder)
# the six Suns: the great swell comes with the whole system at the end of the film
F = "assets/film/%s_score.ogg"
out(jump(load("auren_2"), 20.98, -4.78, .9), F % "auren", 52.5, .5, 2, -16)
out(load("cobre_1"), F % "cobre", 46.9, .3, 1.5, -16)
out(jump(load("brasa_1"), 13.44, -7.2, .9), F % "brasa", 49.6, .5, 2, -16)
out(load("cian_2"), F % "cian", 47.5, .3, 1.5, -16)
out(load("albor_2"), F % "albor", 54.2, .3, 2, -16)
out(jump(load("umbra_2"), 41.98, -3.08, .6), F % "umbra", 49.6, .5, 2, -16)
out(load("origin_3"), F % "origin", 38.0, .3, 1.5, -16)
