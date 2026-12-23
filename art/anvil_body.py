"""Six Suns GP: ANVIL, built from hard-edged parts (founder, Dec 23 2026: the carved one "looks more like a turd than a ship").
The drawing (Canva, new Anvil) gives the outline from above and its paint; the side and rear are painted here, because the drawing's
side view shows the engines at other heights than its rear view. Units: 270 = the ship's length, nose at x = 0, +y up.
Run: ~/.venvs/cutout/bin/python art/anvil_body.py <the drawing.png>      writes assets/ships/rival1.{mesh,txt,webp}"""
import sys, os, numpy as np, cv2
from PIL import Image
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app/src/main/assets/ships"); L = 270.0; K = 0.076 / L; UP = 0.006
EZ, EY = 37.0, -11.0                                               # the engines: how far out, how low
tri = []                                                           # (3 corners, outward normal)
def face(p, c):
    """A flat face (its corners in order), turned to look away from c."""
    p = np.array(p, float); n = np.zeros(3)
    for i in range(1, len(p) - 1): n += np.cross(p[i] - p[0], p[i + 1] - p[0])
    if np.linalg.norm(n) < 1e-6: return
    n /= np.linalg.norm(n)
    if n @ (p.mean(0) - np.array(c, float)) < 0: p = p[::-1]; n = -n
    for i in range(1, len(p) - 1):
        q = p[[0, i, i + 1]]
        if np.linalg.norm(np.cross(q[1] - q[0], q[2] - q[0])) > 1e-6: tri.append((q, n))
def loft(rings, first=True, last=True):
    mid = [np.mean(r, 0) for r in rings]
    for a, b, ma, mb in zip(rings, rings[1:], mid, mid[1:]):
        for i in range(len(a)): j = (i + 1) % len(a); face([a[i], a[j], b[j], b[i]], (ma + mb) / 2)
    if first: face(rings[0], mid[1])
    if last: face(rings[-1], mid[-2])
def slab(x, w, t, b, c=0.42, e=0.45):
    """Cross-section of the armour: flat deck, bevelled shoulders, a sharp side edge, narrower belly."""
    m = b + (t - b) * e
    return [[x, t, -w * (1 - c)], [x, t, w * (1 - c)], [x, m, w], [x, b, w * 0.62], [x, b, -w * 0.62], [x, m, -w]]
# the body: a long horn, the narrow waist, the wide square deck
loft([slab(x, w, t, b) for x, w, t, b in ((0, .6, .5, -.5), (52, 13, 7, -6), (78, 24, 13, -11), (104, 27, 16, -14), (143, 27, 17, -16), (156, 37, 19, -16), (178, 50, 20, -14), (222, 55, 20, -12), (230, 52, 17, -10))])
loft([slab(x, w, t, b, .3) for x, w, t, b in ((228, 14, 14, -10), (246, 11, 9, -7))], False)
# the glass
loft([[[x, h, -w * .45], [x, h, w * .45], [x, b, w], [x, b, -w]] for x, w, h, b in ((60, 3, 10, 8), (78, 11, 24, 11), (98, 13, 28, 14), (118, 10, 25, 15), (130, 4, 18, 15))])
for s in (-1, 1):
    # wings: flat blades with a bevel
    a = [(92, 24), (134, 66), (146, 66), (150, 25)]; mid = np.array([128, -1, s * 45.])
    top = [[x, 1.5 - .02 * z, s * z] for x, z in a]; bot = [[x, -4 + .02 * z, s * z] for x, z in a]
    face(top, mid); face(bot, mid)
    for i in range(4): j = (i + 1) % 4; face([top[i], top[j], bot[j], bot[i]], mid)
    # deck fins, leaning out
    f = [(186, 40, 18), (214, 52, 34), (228, 52, 34), (230, 42, 16)]; mid = np.array([212, 25, s * 46.])
    A = [[x, y, s * (z - 1.6)] for x, z, y in f]; B = [[x, y, s * (z + 1.6)] for x, z, y in f]; face(A, mid); face(B, mid)
    for i in range(4): j = (i + 1) % 4; face([A[i], A[j], B[j], B[i]], mid)
    # engines: round (16 sides), stepped steel rings, the glow set inside
    N = 16; ring = lambda x, r: [[x, EY + r * np.cos(2 * np.pi * (i + .5) / N), s * EZ + r * np.sin(2 * np.pi * (i + .5) / N)] for i in range(N)]
    loft([ring(x, r) for x, r in ((186, 7), (200, 16), (224, 18), (224.1, 21.5), (240, 21.5), (240.1, 19.5), (245, 19.5), (245.1, 22), (264, 21), (270, 18))], True, False)
    o, i0 = ring(270, 18), ring(262, 14)
    for i in range(N): j = (i + 1) % N; face([o[i], o[j], i0[j], i0[i]], np.array([266, 0, 0]) + np.array([0, *((np.array(o[i]) + o[j])[1:] / 2 - [EY, s * EZ]) * 2 + [EY, s * EZ]]))
    face(i0, [200, EY, s * EZ])
q = np.array([t[0] for t in tri]); n = np.array([t[1] for t in tri]); lo, hi = q.reshape(-1, 3).min(0), q.reshape(-1, 3).max(0)
ym = (lo[1] + hi[1]) / 2; H = hi[1] - lo[1]; W = hi[2] - lo[2]
P = np.stack([(L / 2 - q[..., 0]) * K, (q[..., 1] - ym) * K + UP, q[..., 2] * K], -1); n = n * [-1, 1, 1]
# mirrored along x, so the corners go the other way round
P = P[:, ::-1]; nn = np.repeat(n[:, None], 3, 1)
np.concatenate([P, nn, nn], -1).reshape(-1, 9).astype("<f4").tofile(f"{OUT}/rival1.mesh"); open(f"{OUT}/rival1.txt", "w").write(f"{H * K:.5f} {W * K:.5f}\n")
# ---------- paint
im = cv2.imread(sys.argv[1])[..., ::-1]; h, w = im.shape[:2]; s0 = im[:, :int(w * .245)]; m = (np.abs(s0.astype(int) - np.median(im[:40].reshape(-1, 3), 0)).max(2) > 34)
ys, xs = np.where(m); T = np.rot90(s0[ys.min():ys.max() + 1, xs.min():xs.max() + 1], -1)          # nose to the right
OR, LT, DK, ST, SD, GL, GH, INK = (255, 164, 10), (255, 192, 60), (232, 132, 0), (206, 216, 226), (150, 164, 182), (40, 150, 240), (150, 215, 255), (24, 20, 36)
class Panel:
    def __init__(s, bw, bh, fx, fy, base): s.S = 4; s.a = np.full((bh * 4, bw * 4, 3), base, np.uint8); s.fx, s.fy, s.w, s.h = fx, fy, bw, bh
    def pt(s, p): return np.array([[s.fx(u) * s.w * 4, s.fy(v) * s.h * 4] for u, v in p], np.int32)
    def poly(s, p, c, line=0): cv2.fillPoly(s.a, [s.pt(p)], c, cv2.LINE_AA); (line and cv2.polylines(s.a, [s.pt(p)], True, INK, line * 4, cv2.LINE_AA))
    def line(s, p, c=INK, t=1.5): cv2.polylines(s.a, [s.pt(p)], False, c, int(t * 4), cv2.LINE_AA)
    def out(s): return cv2.resize(s.a, (s.w, s.h), interpolation=cv2.INTER_AREA)
def symbol(p, cx, cy, k, sx=1, sy=1):                               # a blacksmith's anvil, horn to the left
    p.poly([(cx + sx * k * a, cy + sy * k * b) for a, b in ((-1.05, .42), (-.55, .5), (1, .5), (1, .3), (.55, .2), (.28, -.05), (.32, -.3), (.6, -.42), (.6, -.6), (-.6, -.6), (-.6, -.42), (-.32, -.3), (-.28, 0), (-.5, .15))], INK)
fx = lambda x: 1 - x / L; fz = lambda z: .5 + z / W; fy = lambda y: .5 - (y - ym) / H
top = Panel(1024, 368, fx, fz, OR); top.a = cv2.resize(np.ascontiguousarray(T), (4096, 1472), interpolation=cv2.INTER_CUBIC)
for s in (-1, 1):
    top.poly([(222, s * 12), (222, s * 66), (272, s * 66), (272, s * 12)], ST)
    for a, b, c in ((240, 246, SD), (264, 271, SD)): top.poly([(a, s * 12), (a, s * 66), (b, s * 66), (b, s * 12)], c)
    for x in (224, 240, 245, 264): top.line([(x, s * 12), (x, s * 66)])
und = Panel(1024, 368, fx, fz, DK); und.poly([(0, -20), (52, -20), (52, 20), (0, 20)], SD, 1); und.poly([(222, -70), (271, -70), (271, 70), (222, 70)], SD)
for x in (224, 240, 245, 264): und.line([(x, -70), (x, 70)])
for x in (104, 143, 178): und.line([(x, -60), (x, 60)])
sid = Panel(640, 288, fx, fy, OR); sid.poly([(52, -40), (222, -40), (222, -6), (52, -3)], DK); sid.poly([(0, 40), (52, 40), (46, -40), (0, -40)], ST); sid.poly([(0, 0), (49, 0), (46, -40), (0, -40)], SD); sid.line([(52, 40), (46, -40)], t=2.5)
sid.poly([(56, 8.5), (78, 11.5), (98, 14.5), (131, 15.5), (131, 40), (56, 40)], GL, 2); sid.poly([(82, 18), (100, 26), (108, 26), (90, 16)], GH); sid.line([(104, 14), (106, 40)], t=2)
for x in (143, 178): sid.line([(x, 20), (x, -20)])
sid.poly([(184, 21), (232, 21), (232, 40), (184, 40)], OR); sid.poly([(210, 29), (232, 29), (232, 40), (204, 40)], ST); sid.line([(204, 29), (232, 29)])
symbol(sid, 200, 6, 11); sid.poly([(222, 20), (271, 20), (271, -40), (222, -40)], ST)
for a, b in ((240, 245.5), (264, 271)): sid.poly([(a, 20), (b, 20), (b, -40), (a, -40)], SD)
for x in (224, 240, 245, 264): sid.line([(x, 20), (x, -40)], t=2)
rea = Panel(384, 288, fz, fy, DK); rea.poly([(-60, 21), (60, 21), (60, 40), (-60, 40)], OR); symbol(rea, 0, 1.5, 7)
for s in (-1, 1):
    for r, c in ((25, ST), (18.6, INK), (17.4, SD), (14.2, INK), (13, GL), (8, GH), (4, (235, 250, 255))): t = np.linspace(0, 2 * np.pi, 48); rea.poly([(s * EZ + r * np.cos(a), EY + r * np.sin(a)) for a in t], c)
A = np.zeros((1024, 1024, 3), np.uint8); A[:368] = top.out(); A[368:736] = und.out(); A[736:, :640] = sid.out(); A[736:, 640:] = rea.out()
Image.fromarray(A).save(f"{OUT}/rival1.webp", "WEBP", quality=92, method=6); Image.fromarray(A).save("/tmp/claude-1000/s/310925614755/scratchpad/atlas.png") if os.path.isdir("/tmp/claude-1000/s/310925614755/scratchpad") else None
print("anvil", len(tri), "triangles; nozzles x", round((L / 2 - 266) * K, 4), "y", round((EY - ym) * K + UP, 4), "z", round(EZ * K, 4), "r", round(14 * K, 4))
