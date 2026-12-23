"""Six Suns GP: the other five ships, built from hard-edged parts like Anvil (founder, Dec 23 2026: yes, rebuild them; no repeated colours).
The Canva drawing gives the outline and the paint from above (its pixels, on a 1800 wide sheet, are the units: nose at x = 0, +y up, z sideways);
side, rear and underside are painted here. Each ship has its own two colours: Daybreak pink + gold, Icicle ice blue + navy,
Twinspark violet + lilac, Nightjar lime + black, Salamandra white + deep red (Anvil: orange + steel, anvil_body.py).
Run: ~/.venvs/cutout/bin/python art/fleet_bodies.py <folder with the drawings> [names]    writes assets/ships/<key>.{mesh,txt,webp}, prints the nozzles"""
import sys, os, numpy as np, cv2
from PIL import Image
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app/src/main/assets/ships"); INK = (24, 20, 36); UP = 0.006
TOP, UND, SID, REA = (0, 1, 0), (0, -1, 0), (0, 0, 1), (-1, 0, 0)
class Ship:
    def __init__(s, L): s.L = L; s.tri = []; s.noz = []; s.glass = []
    def face(s, p, c, k=None):
        """A flat face, turned to look away from c; k = which of the four pictures paints it (none = the one it faces)."""
        p = np.array(p, float); n = np.zeros(3)
        for i in range(1, len(p) - 1): n += np.cross(p[i] - p[0], p[i + 1] - p[0])
        if np.linalg.norm(n) < 1e-6: return
        n /= np.linalg.norm(n)
        if n @ (p.mean(0) - np.array(c, float)) < 0: p = p[::-1]; n = -n
        for i in range(1, len(p) - 1):
            q = p[[0, i, i + 1]]
            if np.linalg.norm(np.cross(q[1] - q[0], q[2] - q[0])) > 1e-6: s.tri.append((q, n, k or tuple(n * [-1, 1, 1])))
    def loft(s, rings, first=True, last=True, k=None):
        rings = [np.array(r, float) for r in rings]; mid = [r.mean(0) for r in rings]
        for a, b, ma, mb in zip(rings, rings[1:], mid, mid[1:]):
            for i in range(len(a)): j = (i + 1) % len(a); s.face([a[i], a[j], b[j], b[i]], (ma + mb) / 2, k)
        if first: s.face(rings[0], mid[1], k)
        if last: s.face(rings[-1], mid[-2], k)
    def canopy(s, x0, x1, w, base, h, n=9):
        """A glass bubble: base(x) = the height it sits at, h = how far it rises."""
        t = np.linspace(.12, np.pi - .12, n); X = (x0 + x1) / 2 - np.cos(t) * (x1 - x0) / 2; a = np.linspace(0, np.pi, 8)
        s.loft([[[x, base(x) - 3 + (h + 3) * np.sin(q) * v, -w * np.cos(q) * v] for q in a] for x, v in zip(X, np.sin(t))])
        s.glass.append([(x, base(x) - 4) for x in (x0, x1)][::1] + [(x, base(x) + h * np.sin(q) + 1.5) for x, q in zip(X[::-1], t[::-1])])
    def wing(s, pts, t):
        """Both wings: outline [(x, z, y)], t = half thickness at each point."""
        t = [t] * len(pts) if np.isscalar(t) else t
        for d in (-1, 1):
            A = [[x, y + q, d * z] for (x, z, y), q in zip(pts, t)]; B = [[x, y - q, d * z] for (x, z, y), q in zip(pts, t)]; c = np.mean(A + B, 0)
            s.face(A, c, TOP); s.face(B, c, UND)
            for i in range(len(A)): j = (i + 1) % len(A); s.face([A[i], A[j], B[j], B[i]], c, TOP)
    def fin(s, pts, t, both=True):
        """Upright blades: outline [(x, y, z)], t = half thickness."""
        for d in ((-1, 1) if both else (1,)):
            A = [[x, y, d * z - t] for x, y, z in pts]; B = [[x, y, d * z + t] for x, y, z in pts]; c = np.mean(A + B, 0)
            s.face(A, c, SID); s.face(B, c, SID)
            for i in range(len(A)): j = (i + 1) % len(A); s.face([A[i], A[j], B[j], B[i]], c, SID)
    def engine(s, prof, y, z, r, deep, N=16):
        """A round engine from (x, radius) steps, with the glow set inside its mouth."""
        for d in ((-1, 1) if z else (1,)):
            ring = lambda x, q: np.array([[x, y + q * np.cos(2 * np.pi * (i + .5) / N), d * z + q * np.sin(2 * np.pi * (i + .5) / N)] for i in range(N)])
            s.loft([ring(*p) for p in prof], True, False); X, R = prof[-1]; o, i0 = ring(X, R), ring(X - deep, r); c0 = np.array([X, y, d * z])
            for i in range(N): j = (i + 1) % N; m = (o[i] + o[j]) / 2; s.face([o[i], o[j], i0[j], i0[i]], c0 + (m - c0) * 2 + [0, 0, 0], REA)
            s.face(i0, [X - 200, y, d * z], REA); s.noz.append((X - deep * .6, y, d * z, r))
def oval(x, w, t, b, n=10, p=1.0):
    """A cross-section: half width w, from height b to t; p < 1 = boxier."""
    a = 2 * np.pi * (np.arange(n) + .5) / n; f = lambda v: np.sign(v) * np.abs(v) ** p
    return [[x, (t + b) / 2 + (t - b) / 2 * f(np.cos(q)) / f(np.cos(np.pi / n)), w * f(np.sin(q)) / f(np.sin(a).max())] for q in a]
class Panel:
    def __init__(s, bw, bh, fx, fy, base): s.a = np.full((bh * 4, bw * 4, 3), base, np.uint8); s.fx, s.fy, s.w, s.h = fx, fy, bw, bh
    def pt(s, p): return np.array([[s.fx(u) * s.w * 4, s.fy(v) * s.h * 4] for u, v in p], np.int32)
    def poly(s, p, c, line=0): cv2.fillPoly(s.a, [s.pt(p)], c, cv2.LINE_AA); (line and cv2.polylines(s.a, [s.pt(p)], True, INK, int(line * 4), cv2.LINE_AA))
    def line(s, p, c=INK, t=1.5): cv2.polylines(s.a, [s.pt(p)], False, c, int(t * 4), cv2.LINE_AA)
    def disc(s, x, y, r, c): a = np.linspace(0, 2 * np.pi, 48); s.poly([(x + r * np.cos(q), y + r * np.sin(q)) for q in a], c)
    def out(s): return cv2.resize(s.a, (s.w, s.h), interpolation=cv2.INTER_AREA)
def above(f, wide, recolour):
    """The drawing from above, nose to the right; its paint carried a little past the outline so no grey ever shows."""
    im = cv2.imread(f)[..., ::-1]; im = im[:, :int(im.shape[1] * wide)]; bg = np.median(im[:40].reshape(-1, 3), 0)
    m = (np.abs(im.astype(int) - bg).max(2) > 34).astype(np.uint8); n, lb, st, _ = cv2.connectedComponentsWithStats(m); big = 1 + np.argmax(st[1:, 4]); m = (lb == big).astype(np.uint8)
    hole = cv2.floodFill(np.pad(m, 1), None, (0, 0), 2)[1][1:-1, 1:-1]; m = (hole != 2).astype(np.uint8)
    ys, xs = np.where(m); y0, y1, x0, x1 = ys.min(), ys.max() + 1, xs.min(), xs.max() + 1; im = im[y0:y1, x0:x1]; m = cv2.erode(np.pad(m[y0:y1, x0:x1], 9), np.ones((13, 13), np.uint8))[9:-9, 9:-9]
    _, lab = cv2.distanceTransformWithLabels(1 - m, cv2.DIST_L2, 5, labelType=cv2.DIST_LABEL_PIXEL); look = np.zeros((lab.max() + 1, 3), np.uint8); look[lab[m > 0]] = im[m > 0]; a = look[lab]; b = cv2.medianBlur(cv2.medianBlur(a, 41), 41); a[m == 0] = b[m == 0]   # calm past the outline, no streaks
    return np.rot90(recolour(a), -1)
def mix(a, k, c): return np.clip(a * (1 - k[..., None]) + np.array(c, float) * k[..., None], 0, 255)
def hsv(a): h = cv2.cvtColor(a, cv2.COLOR_RGB2HSV).astype(float); return h[..., 0] * 2, h[..., 1] / 255, h[..., 2] / 255
def whites(to):                                                     # white and pale grey become the ship's own second colour
    def f(a): h, s, v = hsv(a); k = np.clip((.28 - s) / .1, 0, 1) * np.clip((v - .5) / .1, 0, 1); return (mix(a, k, (0, 0, 0)) + (np.array(to, float) * np.clip(v / .95, 0, 1)[..., None]) * k[..., None]).clip(0, 255).astype(np.uint8)
    return f
def write(key, s, top, base_u, base_s, base_r, paint):
    q = np.array([t[0] for t in s.tri]); n = np.array([t[1] for t in s.tri]); kk = np.array([t[2] for t in s.tri], float); lo, hi = q.reshape(-1, 3).min(0), q.reshape(-1, 3).max(0); L = s.L; K = 0.076 / L
    ym = (lo[1] + hi[1]) / 2; H = hi[1] - lo[1]; W = hi[2] - lo[2]
    P = np.stack([(L / 2 - q[..., 0]) * K, (q[..., 1] - ym) * K + UP, q[..., 2] * K], -1)[:, ::-1]; n = np.repeat((n * [-1, 1, 1])[:, None], 3, 1); kk = np.repeat(kk[:, None], 3, 1)
    np.concatenate([P, n, kk], -1).reshape(-1, 9).astype("<f4").tofile(f"{OUT}/{key}.mesh"); open(f"{OUT}/{key}.txt", "w").write(f"{H * K:.5f} {W * K:.5f}\n")
    fx = lambda x: 1 - x / L; fz = lambda z: .5 + z / W; fy = lambda y: .5 - (y - ym) / H
    u = Panel(1024, 368, fx, lambda z: .5 - z / W, base_u); d = Panel(640, 288, fx, fy, base_s); r = Panel(384, 288, fz, fy, base_r); t = Panel(1024, 368, fx, fz, (0, 0, 0)); t.a = cv2.resize(np.ascontiguousarray(top), (4096, 1472), interpolation=cv2.INTER_AREA)
    paint(t, u, d, r)
    A = np.zeros((1024, 1024, 3), np.uint8); A[:368] = t.out(); A[368:736] = u.out(); A[736:, :640] = d.out(); A[736:, 640:] = r.out(); Image.fromarray(A).save(f"{OUT}/{key}.webp", "WEBP", quality=92, method=6)
    print(key, len(s.tri), "triangles, W", round(W), "H", round(H), "->", ", ".join("floatArrayOf(%.4ff, %.4ff, %.4ff, %.4ff)" % ((L / 2 - x) * K, (y - ym) * K + UP, z * K, r * K) for x, y, z, r in s.noz))
def glass(p, s, dark, shine):
    for g in s.glass:
        p.poly(g, dark, 3); x0, x1 = g[0][0], g[1][0]; y = max(v for _, v in g); b = g[0][1]; m = (x0 + x1) / 2; w = x1 - x0; p.poly([(m - w * .28, b + (y - b) * .55), (m - w * .05, b + (y - b) * .84), (m + w * .06, b + (y - b) * .84), (m - w * .16, b + (y - b) * .5)], shine)
def glow(r, x, y, R, rim, a, b): [r.disc(x, y, R * k, c) for k, c in ((1.5, rim), (1.08, INK), (1.0, a), (.68, b), (.38, (255, 255, 250)))]

def daybreak(D):
    s = Ship(686); PK, DP, GO, PL = (255, 14, 122), (150, 0, 84), (250, 178, 40), (52, 12, 48)
    B = [(0, 1, 1, -1), (60, 14, 15, -10), (124, 27, 27, -18), (200, 40, 34, -28), (270, 50, 42, -34), (350, 48, 46, -34), (430, 43, 46, -30), (520, 29, 42, -20), (618, 4, 22, 4)]; s.loft([oval(x, w, t, b) for x, w, t, b in B])
    s.canopy(180, 436, 36, lambda x: np.interp(x, [180, 270, 436], [28, 38, 42]), 40)
    s.wing([(262, 44, 2), (532, 204, -46), (588, 211, -48), (520, 40, -4)], [7, 3, 3, 7])
    s.engine([(484, 14), (496, 34), (520, 46), (560, 48), (561, 50), (570, 50), (571, 47), (612, 47), (613, 50), (624, 48), (625, 34), (686, 34)], -8, 72, 26, 14)
    s.fin([(548, 30, 68), (622, 30, 68), (664, 112, 82), (634, 112, 82)], 4)
    def paint(t, u, d, r):
        [t.poly([(625, z * 30), (625, z * 112), (690, z * 112), (690, z * 30)], (92, 84, 104)) for z in (-1, 1)]
        u.poly([(0, -20), (150, -30), (150, 30), (0, 20)], PK); d.poly([(130, 2), (330, 8), (560, 14), (560, -60), (130, -60)], DP); d.poly([(130, 2), (330, 8), (470, 12), (470, 19), (330, 16), (130, 8)], GO)
        for a, b, c in ((484, 556, PK), (556, 571, GO), (571, 602, DP), (602, 625, GO), (625, 660, (92, 84, 104)), (660, 690, (255, 120, 190))): u.poly([(a, -125), (a, 125), (b, 125), (b, -125)], c); d.poly([(a, 40), (b, 40), (b, -70), (a, -70)], c); d.line([(b, 40), (b, -70)], t=1)
        d.poly([(540, 40), (640, 40), (680, 118), (620, 118)], DP); d.poly([(560, 90), (690, 90), (690, 120), (560, 120)], GO); d.line([(560, 90), (690, 90)]); glass(d, s, PL, (190, 150, 200))
        for z in (-1, 1): glow(r, z * 72, -8, 28, GO, (255, 60, 150), (255, 170, 215)); r.poly([(z * 60, 90), (z * 100, 90), (z * 100, 120), (z * 60, 120)], GO)
    write("ship", s, above(D + "/daybreak.png", .245, lambda a: tint(whites(DP)(a), PL)), DP, PK, PK, paint)
def tint(a, c):                                                     # black glass takes the ship's own dark colour
    h, s, v = hsv(a); k = np.clip((.45 - s) / .15, 0, 1) * np.clip((.45 - v) / .1, 0, 1); return mix(a, k * .75, c).astype(np.uint8)
def icicle(D):
    s = Ship(841); BL, NV, IC = (0, 172, 220), (22, 40, 92), (176, 238, 255)
    B = [(0, 1, 1, -1), (163, 18, 19, -17), (363, 35, 36, -30), (503, 45, 46, -40), (640, 51, 50, -46), (722, 54, 54, -50)]; s.loft([oval(x, w, t, b, 8) for x, w, t, b in B])
    s.engine([(716, 50), (724, 57), (738, 57), (739, 63), (796, 63), (812, 56), (841, 52)], 3, 0, 44, 16, 20)
    s.canopy(368, 464, 20, lambda x: np.interp(x, [368, 464], [34, 42]), 24)
    s.wing([(503, 40, 6), (697, 165, -72), (749, 173, -76), (676, 44, -6)], [6, 3, 3, 6]); s.fin([(590, 46, 0), (728, 50, 0), (800, 120, 0), (752, 118, 0)], 4, False)
    def star(p, x, y, R, sx=1):
        for i in range(8): a = i * np.pi / 4; c = lambda q, k: (x + R * k * np.cos(q) * sx, y + R * k * np.sin(q)); p.poly([c(a, .08), c(a - .2, .6), c(a, 1), c(a + .2, .6)], IC)
    def paint(t, u, d, r):
        t.poly([(739, -70), (739, 70), (812, 70), (812, -70)], NV); t.poly([(812, -70), (812, 70), (845, 70), (845, -70)], (90, 220, 250)); t.line([(812, -70), (812, 70)], t=2)
        u.poly([(300, -14), (300, 14), (716, 30), (716, -30)], BL)
        for z in (-1, 1): u.poly([(503, z * 40), (697, z * 165), (749, z * 173), (676, z * 44)], BL); u.poly([(690, z * 150), (697, z * 180), (760, z * 180), (735, z * 145)], IC)
        d.poly([(0, 5), (163, 14), (363, 26), (722, 34), (722, 60), (0, 40)], IC); d.poly([(300, -14), (560, -20), (716, -24), (716, -60), (300, -60)], NV); d.line([(120, 0), (716, 2)], t=1)
        d.poly([(590, 47), (736, 50), (810, 124), (740, 124)], BL); d.poly([(736, 104), (786, 104), (812, 126), (740, 126)], IC); star(d, 712, 78, 19)
        for a, b, c in ((716, 739, IC), (739, 812, NV), (812, 845, (90, 220, 250))): u.poly([(a, -70), (a, 70), (b, 70), (b, -70)], c); d.poly([(a, 45), (b, 45), (b, -80), (a, -80)], c); d.line([(a, 45), (a, -80)], t=2)
        glass(d, s, (16, 24, 60), IC); glow(r, 0, 3, 44, NV, (30, 200, 240), (150, 240, 255))
    write("rival0", s, above(D + "/icicle.png", .225, whites(IC)), NV, BL, BL, paint)
def twinspark(D):
    s = Ship(652); VI, IN, LI = (112, 56, 220), (54, 36, 132), (216, 184, 255)
    def hexa(x, w, t, b, m, f=.74): return [[x, t, -w * f], [x, t, w * f], [x, m, w], [x, b, w * .5], [x, b, -w * .5], [x, m, -w]]
    s.loft([hexa(*q) for q in ((0, 1, 1, -1, 0), (112, 32, 28, -22, 0), (212, 55, 48, -34, 2), (297, 75, 60, -40, 4), (380, 73, 64, -42, 6), (500, 65, 58, -36, 8), (596, 54, 48, -28, 10))])
    s.canopy(136, 290, 21, lambda x: np.interp(x, [136, 290], [32, 57]), 27)
    s.wing([(297, 62, 8), (497, 224, -16), (572, 224, -18), (502, 50, 4)], [8, 4, 4, 8]); s.fin([(494, -32, 227), (612, -32, 229), (622, 62, 233), (574, 62, 232)], 5)
    s.engine([(560, 24), (578, 32), (606, 32), (607, 29), (622, 29), (623, 25), (652, 24)], 6, 32, 19, 10); s.fin([(430, 58, 0), (560, 78, 0), (616, 78, 0), (606, 44, 0)], 5, False); s.fin([(560, 77, 0), (606, 158, 0), (634, 158, 0), (616, 77, 0)], 4.5, False)
    def spark(p, x, y, R): p.poly([(x + R * k * np.cos(a), y + R * k * np.sin(a)) for a, k in ((i * np.pi / 4, 1 if i % 2 == 0 else .26) for i in range(8))], LI)
    def paint(t, u, d, r):
        for a, b, c in ((600, 623, IN), (623, 640, (92, 60, 180)), (640, 655, (210, 120, 255))): t.poly([(a, -70), (a, 70), (b, 70), (b, -70)], c)
        for z in (-1, 1): u.poly([(297, z * 70), (497, z * 235), (520, z * 235), (340, z * 70)], LI)
        u.poly([(0, -30), (212, -26), (596, -20), (596, 20), (212, 26), (0, 30)], VI)
        d.poly([(0, 1), (297, 4), (600, 10), (600, -50), (0, -50)], IN); d.poly([(20, 1), (240, 2), (240, -8), (60, -6)], LI); 
        d.poly([(430, 62), (560, 80), (606, 165), (640, 165), (640, 62)], VI); d.poly([(440, 60), (560, 79), (604, 160), (614, 160), (572, 74), (470, 56)], LI)
        for a, b, c in ((597, 623, IN), (623, 640, (92, 60, 180)), (640, 655, (210, 120, 255))): d.poly([(a, 42), (b, 42), (b, -30), (a, -30)], c); u.poly([(a, -70), (a, 70), (b, 70), (b, -70)], c)
        glass(d, s, (34, 16, 84), LI); [glow(r, z * 32, 6, 19, IN, (190, 80, 255), (236, 180, 255)) for z in (-1, 1)]; [r.poly([(z * 216, 40), (z * 245, 40), (z * 245, 66), (z * 216, 66)], LI) for z in (-1, 1)]
    write("rival2", s, above(D + "/twinspark.png", .275, lambda a: tint(whites(LI)(a), (34, 16, 84))), IN, VI, IN, paint)
def nightjar(D):
    s = Ship(612); LM, DL, BK, GY = (166, 232, 24), (108, 170, 10), (38, 40, 44), (84, 88, 94)
    top = lambda z: 40 - 27 * min(abs(z) / 147, 1) ** 1.3; R = []
    for z in (-150, -75, 0, 75, 150): t = top(z); e = 432 - 24 * (1 - abs(z) / 150); R.append([[180, t * .25, z], [215, t, z], [e - 60, t, z], [e, 4, z], [e - 12, -16, z], [200, -20, z]])
    s.loft(R); s.canopy(92, 246, 56, lambda x: 12, 78); s.loft([oval(x, w, t, b, 12) for x, w, t, b in ((86, 34, 14, -14), (120, 56, 22, -24), (180, 60, 32, -28), (244, 48, 42, -26), (262, 20, 40, -16))])
    s.engine([(6, 38), (44, 47), (45, 57), (58, 59), (98, 57), (108, 45), (300, 46), (535, 40), (548, 38), (549, 31), (580, 29), (612, 27)], -8, 181, 21, 12)
    for d in (-1, 1): N = 16; s.face([[7, -8 + 30 * np.cos(i * np.pi / 8), d * 181 + 30 * np.sin(i * np.pi / 8)] for i in range(N)], [200, -8, d * 181], TOP)
    s.fin([(366, 32, 0), (424, 8, 0), (504, 172, 0), (464, 172, 0)], 5, False)
    def paint(t, u, d, r):
        for z in (-1, 1): u.poly([(108, z * 150), (108, z * 215), (540, z * 215), (540, z * 150)], LM); u.poly([(150, z * 172), (150, z * 190), (480, z * 190), (480, z * 172)], BK)
        for p, y0, y1 in ((u, -240, 240), (d, -70, 52)):
            for a, b, c in ((0, 44, BK), (44, 108, LM), (549, 616, BK)): p.poly([(a, y0), (a, y1), (b, y1), (b, y0)], c)
            for x in (44, 108, 549, 580): p.line([(x, y0), (x, y1)], t=2)
        d.poly([(140, -22), (480, -22), (500, -34), (480, -60), (140, -60)], BK); d.poly([(230, 10), (330, 14), (440, 10), (424, -10), (250, -10)], BK, 2); d.line([(300, 13), (306, -10)], GY)
        d.poly([(350, 28), (440, 18), (515, 185), (450, 185)], LM); d.poly([(424, 60), (442, 60), (488, 158), (470, 158)], DL, 1.5); glass(d, s, (26, 28, 32), (220, 236, 200))
        r.poly([(-150, 30), (150, 30), (150, 20), (-150, 20)], LM); [glow(r, z * 181, -8, 23, BK, (150, 220, 10), (214, 255, 90)) for z in (-1, 1)]
    write("rival3", s, above(D + "/nightjar.png", .285, lambda a: a), DL, LM, DL, paint)
def salamandra(D):
    s = Ship(612); WH, RD, MA = (246, 244, 246), (206, 14, 40), (72, 8, 24)
    X = (0, 40, 100, 140, 200, 260, 320, 380, 410, 440, 510, 560); W = (1, 28, 43, 54, 84, 130, 188, 238, 260, 270, 267, 252); T = (1, 16, 32, 42, 52, 56, 54, 50, 47, 44, 38, 32); Bt = (-1, -8, -16, -22, -28, -30, -28, -26, -25, -24, -23, -22)
    f = ((-1, .06), (-.8, .24), (-.55, .42), (-.28, .74), (0, 1), (.28, .74), (.55, .42), (.8, .24), (1, .06)); R = []
    for x, w, t, b in zip(X, W, T, Bt): R.append([[x, t * h, w * z] for z, h in f] + [[x, b, w * .92], [x, b, -w * .92]])
    s.loft(R, True, False)
    # the long slot at the back, glow set inside a dark lip
    o = np.array(R[-1]); c = o.mean(0); g = np.array([[556, 9, -226], [556, 9, 226], [556, -17, 226], [556, -17, -226]]); lip = np.array([[574, 13, -234], [574, 13, 234], [574, -21, 234], [574, -21, -234]])
    s.face(o, [300, 0, 0], REA); out = np.array([[560, 15, -240], [560, 15, 240], [560, -23, 240], [560, -23, -240]])
    for i in range(4): j = (i + 1) % 4; s.face([out[i], out[j], lip[j], lip[i]], [567, -4, 0], TOP); m = (lip[i] + lip[j]) / 2; s.face([lip[i], lip[j], g[j] + [6, 0, 0], g[i] + [6, 0, 0]], [570, m[1] * 3, m[2] * 3], REA)
    s.face(g + [6, 0, 0], [300, -4, 0], REA); s.noz += [(568, -4, z, 13) for z in (0, 150, -150)]
    s.canopy(105, 258, 44, lambda x: np.interp(x, [105, 258], [30, 52]), 40); s.fin([(484, 8, 206), (566, 8, 206), (612, 88, 218), (580, 88, 218)], 4)
    def paint(t, u, d, r):
        t.poly([(556, -238), (556, 238), (576, 238), (576, -238)], MA); u.poly([(100, 0), (300, -90), (520, -200), (520, -150), (300, -40), (300, 40), (520, 150), (520, 200), (300, 90)], RD)
        d.poly([(0, 2), (100, 2), (560, 2), (560, -40), (0, -40)], MA); d.poly([(90, 14), (260, 22), (420, 18), (420, 10), (260, 11), (90, 6)], RD); d.poly([(0, 20), (26, 20), (22, -20), (0, -20)], MA)
        d.poly([(470, 5), (580, 5), (620, 95), (570, 95)], RD); d.poly([(530, 50), (570, 92), (620, 95), (602, 70), (590, 70), (570, 66), (548, 40)], MA); glass(d, s, (44, 8, 22), (240, 200, 210))
        r.poly([(-300, 13), (300, 13), (300, -40), (-300, -40)], MA); r.poly([(-228, 9), (228, 9), (228, -17), (-228, -17)], (255, 66, 20)); r.poly([(-218, 5), (218, 5), (218, -13), (-218, -13)], (255, 160, 50)); r.poly([(-206, 0), (206, 0), (206, -8), (-206, -8)], (255, 244, 200))
        r.poly([(-12, 60), (12, 60), (4, 14), (-4, 14)], RD); [r.poly([(z * 200, 8), (z * 226, 8), (z * 226, 60), (z * 200, 60)], RD) for z in (-1, 1)]; [r.poly([(z * 200, 60), (z * 230, 60), (z * 230, 95), (z * 200, 95)], MA) for z in (-1, 1)]
    def red(a):
        h, sa, v = hsv(a); k = np.clip((sa - .45) / .15, 0, 1) * ((h < 35) | (h > 340)) * np.clip((v - .4) / .1, 0, 1); return tint(mix(a, k, RD).astype(np.uint8), MA)
    write("rival4", s, above(D + "/salamandra.png", .312, red), MA, WH, WH, paint)
if __name__ == "__main__":
    for n in sys.argv[2:] or ("daybreak", "icicle", "twinspark", "nightjar", "salamandra"): globals()[n](sys.argv[1])
