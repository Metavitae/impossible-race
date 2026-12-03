"""Six Suns GP: the ship sketches as textures (founder ruling: our designs on the 3D ships).
Each ship gets one 1024x512 picture: rows 0-199 = TOP view, 200-399 = UNDERSIDE, 400-511 = SIDE view,
every panel with the nose pointing RIGHT and the paper made transparent (the hull's silver shows there).
Scene.kt projects the panels onto the hull by the model's bounding box.
Run: ~/.venvs/cutout/bin/python art/ship_textures.py   (reads Drive Art/Source, writes app/src/main/assets/ships/)"""
import os, numpy as np
from PIL import Image, ImageFilter
SRC = "/mnt/chromeos/shared/GoogleDrive/MyDrive/One_ring/03_Projects/Impossible Race/Art/Source/Ship sketches 2026-11-11/"
OUT = os.path.join(os.path.dirname(__file__), "..", "app/src/main/assets/ships")
FORK = SRC + "gpt-image-2_Concept_design_sheet_for_a_small_racing_spaceship_pencil_and_marker_sketch_on_of-0.jpg"
MANTA = SRC + "gpt-image-2_Concept_design_sheet_for_a_small_racing_spaceship_pencil_and_marker_sketch_on_of-0 (1).jpg"
# (file, box, nose direction)   L = nose left, U = up, D = down
SHIPS = {
  "ship":   dict(top=(SRC+"Comet - player ship - Canva sketch.png", (14,2,91,69), "L"),  side=(SRC+"Comet - player ship - Canva sketch.png", (3,69,91,98), "L"),
                 under=(SRC+"Comet - player ship - front and underside.png", (712,140,1272,645), "U")),
  "rival0": dict(top=(SRC+"Needle - Kessa Vane - Canva sketch.png", (16,6,135,46), "L"), side=(SRC+"Needle - Kessa Vane - Canva sketch.png", (4,49,135,77), "L"),
                 under=(SRC+"Needle - Kessa Vane - underside.png", (600,0,1200,940), "U")),
  "rival1": dict(top=(SRC+"Brick - Bram Okoro - Canva sketch.png", (39,3,126,63), "L"),  side=(SRC+"Brick - Bram Okoro - Canva sketch.png", (4,75,108,103), "L"),
                 under=(SRC+"Brick - Bram Okoro - underside.png", (400,20,1400,1010), "U")),
  "rival2": dict(top=(SRC+"Arrow - Ilse Maru - Canva sketch.png", (29,3,84,69), "D"),    side=(SRC+"Arrow - Ilse Maru - Canva sketch.png", (89,4,171,31), "L"),
                 under=(SRC+"Arrow - Ilse Maru - underside.png", (440,30,1360,860), "U")),
  "rival3": dict(top=(FORK, (270,25,800,360), "L"), side=(FORK, (272,378,805,530), "L"),
                 under=(SRC+"Fork - Tavo Rennick - underside (front came out as rear).png", (770,112-85,1265,555-85), "U")),
  "rival4": dict(top=(MANTA, (112,45,828,485), "U"), side=(MANTA, (722,85,1250,215), "L"),
                 under=(SRC+"Manta - Mira Doshan - underside (front came out as top).png", (678,250,1320,720), "U")),
}
# 2026-12-02: Needle, Brick and Arrow now cut from the full-size Canva sheets (1680x944, same layout as the
# 199x112 previews the boxes above were measured on): the same boxes, scaled up.
FULL = {"rival0": "Needle - Kessa Vane", "rival1": "Brick - Bram Okoro", "rival2": "Arrow - Ilse Maru"}
for key, name in FULL.items():
    for view in ("top", "side"):
        f, (x0, y0, x1, y1), nose = SHIPS[key][view]
        sx, sy = 1680 / 199, 944 / 112
        SHIPS[key][view] = (SRC + name + " - full sheet from Canva (1680x944).png", (round(x0*sx), round(y0*sy), round(x1*sx), round(y1*sy)), nose)
# Arrow's side view runs further right on the full sheet than the preview box showed (its engines were cut off)
f, b, n = SHIPS["rival2"]["side"]; SHIPS["rival2"]["side"] = (f, (b[0], b[1], 1500, b[3] + 20), n)
W, ROWS = 1024, [(0,200), (200,400), (400,512)]

def cut(spec, side_view):
    f, box, nose = spec
    im = Image.open(f).convert("RGB").crop(box)
    if nose == "L": im = im.transpose(Image.FLIP_LEFT_RIGHT) if side_view else im.rotate(180)
    elif nose == "U": im = im.rotate(-90, expand=True)
    elif nose == "D": im = im.rotate(90, expand=True)
    a = np.asarray(im).astype(np.float32)
    edge = np.concatenate([a[0], a[-1], a[:,0], a[:,-1]]); paper = np.median(edge, 0)
    d = np.sqrt(((a - paper) ** 2).sum(2)); sat = a.max(2) - a.min(2)
    alpha = np.clip((d - 18) / 30, 0, 1); alpha = np.maximum(alpha, np.clip((sat - 40) / 30, 0, 1))
    # keep only the drawing itself: the biggest connected blob (labels and notes nearby are dropped)
    import cv2
    m = (alpha > 0.35).astype(np.uint8)
    k = max(3, int(min(m.shape) * 0.03)) | 1
    md = cv2.dilate(m, np.ones((k, k), np.uint8))
    n, lab, st, _ = cv2.connectedComponentsWithStats(md)
    big = 1 + int(np.argmax(st[1:, cv2.CC_STAT_AREA]))
    keep = (lab == big); alpha = alpha * keep
    x0, y0, w, h = st[big, 0], st[big, 1], st[big, 2], st[big, 3]; x1, y1 = x0 + w, y0 + h
    rgba = np.dstack([a, alpha * 255])[y0:y1, x0:x1].astype(np.uint8)
    out = Image.fromarray(rgba, "RGBA")
    # soften the alpha so the hull's silver blends in at the drawing's edge
    r, g, b, al = out.split(); out = Image.merge("RGBA", (r, g, b, al.filter(ImageFilter.GaussianBlur(1))))
    return out

os.makedirs(OUT, exist_ok=True)
for key, s in SHIPS.items():
    atlas = Image.new("RGBA", (W, 512), (0, 0, 0, 0))
    top = cut(s["top"], False); side = cut(s["side"], True)
    if "under" in s: under = cut(s["under"], False)
    else:   # no underside drawing yet: the top view, darker (CC, Nov 23: Needle/Brick/Arrow wait for Leonardo)
        under = top.copy(); px = np.asarray(under).astype(np.float32); px[..., :3] *= 0.72; under = Image.fromarray(px.astype(np.uint8), "RGBA")
    for img, (r0, r1) in zip((top, under, side), ROWS):
        atlas.paste(img.resize((W, r1 - r0), Image.LANCZOS), (0, r0))
    p = os.path.join(OUT, key + ".webp"); atlas.save(p, "WEBP", quality=88, method=6); print(key, os.path.getsize(p) // 1024, "KB")
