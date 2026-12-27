# The five spectator ships of the drive-in (the founder's Leonardo sheets of Dec 27: camper, roadster, popcorn, saucer, tug), sculpted in code.
# x forward (nose), y up, z to starboard; about 2 long. Two versions of each: near (fine) and far (few triangles).
#   python make.py              -> assets/spectators.bin
#   python make.py OUT [SHEETS] -> also comparison pictures, next to the drawings
import sys, os, struct, math
import numpy as np
H = os.path.dirname(os.path.abspath(__file__)); OUT = os.path.join(H, "../../app/src/main/assets/spectators.bin")
hexc = lambda s: tuple(int(s[i:i + 2], 16) / 255 for i in (0, 2, 4))
V = lambda *a: np.array(a, float)

class Hull:
    """A body along x: at each station a bottom, a belt and a top height and a half width; rounded above and below the belt."""
    def __init__(s, x, bot, belt, top, hw, e=2.4): s.x, s.bot, s.belt, s.top, s.hw, s.e = [np.array(v, float) if np.ndim(v) else v for v in (x, bot, belt, top, hw, e)]
    def at(s, x):
        o = np.argsort(s.x); f = lambda v: np.interp(x, s.x[o], v[o] if np.ndim(v) else np.full(len(o), v)); return f(s.bot), f(s.belt), f(s.top), f(s.hw)
    def p(s, x, a):   # a: 0 = starboard belt, pi/2 = top, pi = port, -pi/2 = bottom
        b, m, t, w = s.at(x); c, d = math.cos(a), math.sin(a); g = lambda v: math.copysign(abs(v) ** (2 / s.e), v)
        return V(x, m + g(d) * ((t - m) if d > 0 else (m - b)), g(c) * w)
    def inside(s, q):
        if not s.x.min() <= q[0] <= s.x.max(): return False
        b, m, t, w = s.at(q[0]); h = (t - m) if q[1] > m else (m - b)
        return w > 1e-6 and h > 1e-6 and (abs(q[2]) / w) ** s.e + (abs(q[1] - m) / h) ** s.e < 1
class Stack:
    """A rounded box going up: at each height its back x, front x and half width."""
    def __init__(s, y, x0, x1, hw, r=0.06): s.y, s.x0, s.x1, s.hw, s.r = np.array(y, float), np.array(x0, float), np.array(x1, float), np.array(hw, float), r
    def at(s, y): return [np.interp(y, s.y, v) for v in (s.x0, s.x1, s.hw)]
    def ring(s, y, n):
        a, b, w = s.at(y); r = min(s.r, w * .9, (b - a) * .45); o = []
        for cx, cz, st in ((b - r, w - r, 0), (a + r, w - r, 1), (a + r, r - w, 2), (b - r, r - w, 3)):
            for k in range(n + 1): t = (st + k / n) * math.pi / 2; o.append(V(cx + r * math.cos(t), y, cz + r * math.sin(t)))
        return o
    def inside(s, q):
        if not s.y[0] <= q[1] <= s.y[-1]: return False
        a, b, w = s.at(q[1]); return a < q[0] < b and abs(q[2]) < w

class Ship:
    def __init__(s, fine): s.f = fine; s.solid = []; s.glass = []; s.lights = []
    def grid(s, rows, col, close=False, em=0.0, glass=False, flat=False):
        """Rows of points -> smooth surface. col = a colour, or f(i, j) for each cell."""
        P = [list(r) + ([r[0]] if close else []) for r in rows]; T = []
        for i in range(len(P) - 1):
            for j in range(len(P[0]) - 1):
                a, b, c, d = P[i][j], P[i + 1][j], P[i + 1][j + 1], P[i][j + 1]; k = col(i, j) if callable(col) else col
                for t in ((a, b, c), (a, c, d)): T.append((t, k))
        s.tris(T, em, glass, flat)
    def tris(s, T, em=0.0, glass=False, flat=False):
        N = {}; L = []; key = lambda p: tuple(np.round(p, 4))
        for t, k in T:
            n = np.cross(t[1] - t[0], t[2] - t[0]); l = np.linalg.norm(n)
            if l < 1e-7: continue
            L.append((t, k, n / l))
            for p in t: N[key(p)] = N.get(key(p), 0) + n
        for t, k, n in L:
            for p in t:
                m = n if flat else N[key(p)]; l = np.linalg.norm(m); m = n if l < 1e-9 else m / l
                (s.glass if glass else s.solid).append((*p, *m, *k, em))
    def hull(s, h, up, low, xs, n=10):
        n = n if s.f else 4; xs = xs if s.f else xs[::3] + ([xs[-1]] if len(xs) % 3 != 1 else [])
        for a0, a1, c in ((0, math.pi, up), (math.pi, 2 * math.pi, low)): s.grid([[h.p(x, a0 + (a1 - a0) * j / n) for j in range(n + 1)] for x in xs], c)
        for x in (xs[0], xs[-1]): m = V(x, h.at(x)[1], 0); s.tris([((m, h.p(x, a0 + (a1 - a0) * j / n), h.p(x, a0 + (a1 - a0) * (j + 1) / n)), c) for a0, a1, c in ((0, math.pi, up), (math.pi, 2 * math.pi, low)) for j in range(n)])
    @staticmethod
    def lift(h, tris):
        """How far painted pieces must rise so that no part of them is under the skin. tris: three (point, way out)."""
        most = 0.0
        for t in tris:
            for w in ((1/3, 1/3, 1/3), (.5, .5, 0), (0, .5, .5), (.5, 0, .5), (.6, .2, .2), (.2, .6, .2), (.2, .2, .6)):
                p = sum(k * q[0] for k, q in zip(w, t)); d = sum(k * q[1] for k, q in zip(w, t)); u = 0.0
                while u < .12 and h.inside(p + d * u): u += .004
                most = max(most, u)
        return most
    def patch(s, h, x0, x1, a0, a1, c, off=.004, nx=5, na=8, least=0.0, **k):
        """A painted piece lying on a hull, between two x and two angles (degrees)."""
        if not s.f: nx, na = max(2, nx // 3), max(2, na // 2)
        g = []
        for i in range(nx + 1):
            row = []
            for j in range(na + 1):
                x = x0 + (x1 - x0) * i / nx; a = math.radians(a0 + (a1 - a0) * j / na); p = h.p(x, a); d = p - V(x, h.at(x)[1], 0); d = d / max(1e-6, np.linalg.norm(d)); e = .01; dw = (h.at(x + e)[3] - h.at(x - e)[3]) / (2 * e) if h.x.min() + e < x < h.x.max() - e else 0
                d = d + V(-dw, 0, 0); row.append((p, d / np.linalg.norm(d)))
            g.append(row)
        up = s.lift(h, [t for i in range(nx) for j in range(na) for t in ((g[i][j], g[i + 1][j], g[i + 1][j + 1]), (g[i][j], g[i + 1][j + 1], g[i][j + 1]))]) + off; up = max(up, least + .006 if least else 0)
        s.grid([[p + d * up for p, d in row] for row in g], c, **k); return up
    def decal(s, h, pts, way, c, off=.004, em=0.0, least=0.0):
        """A flat shape thrown onto a body from the side `way`; pts are where it is aimed."""
        way = V(*way); o = []
        def hit(p):
            lo, hi = 0.0, 3.0   # lo = inside
            if not h.inside(p): return None
            for _ in range(22): m = (lo + hi) / 2; lo, hi = (m, hi) if h.inside(p + way * m) else (lo, m)
            return p + way * lo
        P = [V(*p) for p in pts]; o = [hit(p) for p in P]; mid = hit(sum(P) / len(P))
        if mid is None or any(q is None for q in o): print("  a piece misses the body", c); return 0.0
        T = [(mid, o[i], o[(i + 1) % len(o)]) for i in range(len(o))]; k = max(s.lift(h, [tuple((q, way) for q in t) for t in T]) + off, least + .006 if least else 0); up = way * k
        s.tris([(tuple(q + up for q in t), c) for t in T], em); return k
    def oval(s, h, c0, u, v, way, c, frame=None, wide=1.22, em=0.0):
        n = 12 if s.f else 6; frame = frame if s.f else None; ring = lambda k: [V(*c0) + k * (V(*u) * math.cos(2 * math.pi * i / n) + V(*v) * math.sin(2 * math.pi * i / n)) for i in range(n)]
        k = s.decal(h, ring(wide), way, frame, .003) if frame else 0.0
        s.decal(h, ring(1), way, c, .004, em, k)
    def turn(s, a, d, prof, c, n=10, em=0.0, glass=False):
        """Turned on a lathe: from point a along d; prof = (how far, radius)."""
        n = n if s.f else 5; d = V(*d) / np.linalg.norm(d); u = np.cross(d, V(0, 1, 0) if abs(d[1]) < .9 else V(1, 0, 0)); u /= np.linalg.norm(u); w = np.cross(d, u)
        s.grid([[V(*a) + d * t + (u * math.cos(2 * math.pi * j / n) + w * math.sin(2 * math.pi * j / n)) * r for j in range(n)] for t, r in prof], c, True, em, glass)
    def box(s, x0, x1, y0, y1, z0, z1, c, top=None, r=0.0):
        if r and s.f: st = Stack([y0, y1 - r, y1], [x0, x0, x0 + r], [x1, x1, x1 - r], [(z1 - z0) / 2] * 2 + [(z1 - z0) / 2 - r], r); s.stack(st, c, top or c, [y0, y1 - r, y1], 1, (z0 + z1) / 2); return
        p = lambda i, j, k: V((x0, x1)[i], (y0, y1)[j], (z0, z1)[k])
        for q, k in (((p(0,0,0), p(1,0,0), p(1,1,0), p(0,1,0)), c), ((p(0,0,1), p(1,0,1), p(1,1,1), p(0,1,1)), c), ((p(0,0,0), p(0,0,1), p(0,1,1), p(0,1,0)), c), ((p(1,0,0), p(1,0,1), p(1,1,1), p(1,1,0)), c), ((p(0,1,0), p(1,1,0), p(1,1,1), p(0,1,1)), top or c)):
            s.tris([((q[0], q[1], q[2]), k), ((q[0], q[2], q[3]), k)], flat=True)
    def stack(s, st, c, lid, ys, n=2, z=0.0, floor=None):
        n = n if s.f else 1; R = [[p + V(0, 0, z) for p in st.ring(y, n)] for y in ys]; s.grid(R, c, True)
        for y, k in ((-1, lid), (0, floor)):
            if k: m = sum(R[y]) / len(R[y]); s.tris([((m, R[y][i], R[y][(i + 1) % len(R[y])]), k) for i in range(len(R[y]))], flat=True)
    def bar(s, a, b, r, c): s.turn(a, V(*b) - V(*a), [(0, r), (float(np.linalg.norm(V(*b) - V(*a))), r)], c, 4)
    def slab(s, pts, t, c, edge=None):
        """A thin plate (wing, fin) from its outline; t = half its thickness, as a vector."""
        t = V(*t); P = [V(*p) for p in pts]; m = sum(P) / len(P); n = len(P)
        for g in (1, -1): s.tris([((m + t * g, P[i] + t * g, P[(i + 1) % n] + t * g), c) for i in range(n)], flat=True)
        for i in range(n): a, b = P[i], P[(i + 1) % n]; s.tris([((a + t, b + t, b - t), edge or c), ((a + t, b - t, a - t), edge or c)], flat=True)
    def light(s, p, c, size, kind): s.lights.append((*p, size, *c, kind))
    def jet(s, a, d, r, L, c, dark, glow, size=.016):
        """An engine: a swelling pipe with a glowing mouth."""
        s.turn(a, d, [(0, r * .85), (L * .45, r), (L, r * .88)] if s.f else [(0, r * .9), (L, r * .9)], c); e = V(*a) + V(*d) / np.linalg.norm(d) * L
        
        if not s.f: s.turn(e, d, [(0, r * .9), (.004, 0)], glow, em=1.0); s.light(e + V(*d) / np.linalg.norm(d) * .03, glow, size, 0); return
        s.turn(e, d, [(0, r * .88), (-.02, r * .66)], dark); s.turn(e, d, [(-.02, r * .66), (-.02, r * .30)], glow, em=1.0); s.turn(e, d, [(-.02, r * .30), (-.02, 0)], tuple(min(1, v * .4 + .62) for v in glow), em=1.0)
        s.light(e + V(*d) / np.linalg.norm(d) * .03, glow, size, 0)

FRAME, GLASS, SKY, STEEL, DARK, CHROME = hexc("3a3d46"), hexc("5f86a6"), hexc("a9d4e6"), hexc("8d8684"), hexc("2b2c33"), hexc("c3c8d0")
WARM, WHITE = (1, .78, .40), (1, .95, .80)

def camper(f):
    s = Ship(f); X = lambda px: 1 - (px - 575) / 300; Y = lambda py: (628 - py) / 300; cream, teal = hexc("f1e6cd"), hexc("33bfa6")
    px = [575, 585, 605, 640, 700, 770, 870, 1000, 1090, 1140, 1163, 1172]
    h = Hull([X(p) for p in px], [Y(v) for v in (522, 548, 572, 593, 612, 622, 628, 616, 592, 562, 540, 522)], Y(515), [Y(v) for v in (508, 482, 450, 412, 383, 366, 360, 364, 386, 424, 470, 508)], [.02, .13, .24, .34, .42, .47, .49, .485, .43, .32, .20, .02], 2.5)
    s.hull(h, cream, teal, [X(p) for p in px], 12)
    k = s.patch(h, .945, .61, 16, 164, FRAME, .003) if f else 0.0; k = s.patch(h, .92, .64, 22, 158, GLASS, .004, least=k); 
    if f: s.patch(h, .89, .70, 98, 116, SKY, .004, 3, 2, k)
    for g in (1, -1):
        for p in (773, 912, 1045): s.oval(h, (X(p), Y(455), 0), (.125, 0, 0), (0, .125, 0), (0, 0, g), GLASS, FRAME)
    s.oval(h, (-.6, Y(440), 0), (0, 0, .15), (0, .105, 0), (-1, 0, 0), GLASS, FRAME)
    r = .895
    if f:
     for z in (-.25, .25): s.bar((.18, r + .05, z), (-.52, r + .05, z), .014, CHROME)
     for x in (.18, -.52): s.bar((x, r + .05, -.25), (x, r + .05, .25), .014, CHROME)
    for i, (a, b) in enumerate((("2f63b8", "2f63b8"), ("b5267e", "b5267e"), ("e8b41c", "35c4a4"))):
        for z, c in ((-.12, a), (.12, b)): x = .04 - i * .215; s.box(x - .095, x + .095, r - .04, r + (.17 if i != 1 else .135), z - .105, z + .105, hexc(c), r=.025)
    for z in (-.17, .17): s.jet((-.78, .30, z), (-1, -.16, 0), .135, .36, hexc("6d6e7a"), DARK, hexc("b04cf0"))
    for z in (-.2, .2): s.light((.99, .30, z), WARM, .022, 1)
    return s

def roadster(f):
    s = Ship(f); X = lambda px: 1.05 - (px - 507) / 343; Y = lambda py: (540 - py) / 343; red = hexc("d9202a")
    px = [507, 540, 580, 640, 720, 800, 870, 940, 1000, 1060, 1130, 1226]
    h = Hull([X(p) for p in px], [Y(v) for v in (492, 501, 510, 519, 528, 534, 538, 536, 530, 520, 508, 491)], Y(490), [Y(v) for v in (488, 477, 469, 460, 448, 440, 436, 433, 435, 441, 456, 487)], [.004, .05, .085, .125, .155, .175, .19, .19, .17, .125, .06, .004], 2.1)
    s.hull(h, red, hexc("b3141f"), [X(p) for p in px], 10)
    s.patch(h, X(509), X(548), 0, 180, CHROME, .004, 2, 6); s.patch(h, X(509), X(548), 180, 360, CHROME, .004, 2, 6)
    for g in (0, 180): s.patch(h, X(548), X(1000), g - 7, g + 7, CHROME, .006, 7 if f else 2, 1)
    # the open cockpit, seats, wheel, screen
    s.oval(h, (-.02, .2, 0), (.30, 0, 0), (0, 0, .125), (0, 1, 0), hexc("3a2422"), CHROME, 1.13)
    for x in ((.02, -.22) if f else (-.18,)): s.box(x - .035, x + .035, .29, .40, -.085, .085, hexc("ead9b0"), r=.02); s.box(x + .03, x + .15, .29, .345, -.085, .085, hexc("ead9b0"), r=.015)
    if f: s.bar((.24, .30, 0), (.20, .355, 0), .010, DARK); s.turn((.195, .36, 0), (-1, .7, 0), [(0, .042), (.012, .042)], red, 8)
    w = [[V(.44 - .03 * abs(j) ** 2 * 3 / 4, .275, j * .062), V(.27 - .05 * abs(j) ** 2 / 2, .375 - .012 * abs(j), j * .055)] for j in (-2, -1, 0, 1, 2)]; s.grid(w, SKY, glass=True)
    if f: s.grid([[a[1], a[1] + V(0, .012, 0)] for a in w], CHROME)
    for g in (1, -1):
        s.slab([(-.02, .15, g * .15), (-.42, .10, g * .60), (-.65, .10, g * .60), (-.50, .15, g * .10)], (0, .014, 0), red)
        s.bar((-.01, .152, g * .15), (-.41, .10, g * .60), .017, CHROME)
        s.turn((-.27, .10, g * .61), (-1, 0, 0), [(0, .002), (.12, .026), (.30, .026), (.52, .002)], CHROME, 6)
        s.slab([(-.36, .10, g * .61), (-.58, .30, g * .625), (-.66, .30, g * .625), (-.64, .10, g * .61)], (0, 0, .010), red)
        s.jet((-.36, .125, g * .100), (-1, 0, 0), .100, .46, hexc("a3a9b4"), DARK, hexc("ff8a1c"))
    s.slab([(X(1040), Y(441), 0), (X(1135), Y(336), 0), (X(1180), Y(336), 0), (X(1155), Y(441), 0)], (0, 0, .016), red, CHROME)
    s.turn((X(1125), Y(331), 0), (-1, 0, 0), [(0, .004), (.03, .022), (.15, .018), (.18, .004)], red, 6)
    s.jet((X(1125), Y(449), 0), (-1, 0, 0), .048, .19, hexc("a3a9b4"), DARK, hexc("ff5a2a"), .010)
    for z in (-.06, .06): s.light((.86, .16, z), WARM, .020, 1)
    return s

def popcorn(f):
    s = Ship(f); X = lambda px: .95 - (px - 604) / 288; Y = lambda py: (616 - py) / 288; yel, white, red = hexc("fbd714"), hexc("f7f5ee"), hexc("d81f26")
    px = [604, 612, 632, 665, 715, 780, 860, 950, 1015, 1048, 1062, 1068]
    h = Hull([X(p) for p in px], [Y(v) for v in (556, 572, 586, 598, 607, 613, 616, 616, 613, 603, 588, 572)], Y(568), [Y(v) for v in (545, 512, 480, 452, 429, 416, 413, 413, 423, 443, 475, 520)], [.03, .14, .24, .32, .385, .42, .435, .435, .41, .34, .24, .08], 2.9)
    s.hull(h, yel, hexc("d3d4d8"), [X(p) for p in px], 12)
    s.patch(h, .92, .81, 72, 108, white, .003, 3, 3); s.patch(h, .49, -.62, 74, 106, white, .003, 10 if f else 6, 3)
    for g in (0, 180): e = 1 if g == 0 else -1; s.patch(h, .86, -.60, g + e * 9, g + e * 20, white, .003, 12, 2); s.patch(h, .30, -.60, g + e * 44, g + e * 54, white, .003, 8, 2)
    k = s.patch(h, .80, .50, 30, 150, hexc("a9a489"), .004) if f else 0.0; k = s.patch(h, .775, .53, 36, 144, hexc("444a58"), .004, least=k)
    if f: s.patch(h, .76, .60, 100, 118, hexc("9aa4b5"), .004, 3, 2, k)
    # the bucket on the roof, and its mountain of popcorn
    bx = X(905); n = 16 if f else 8; y0, y1 = Y(414), Y(296); ring = lambda y, r: [V(bx + r * math.cos(2 * math.pi * j / n), y, r * math.sin(2 * math.pi * j / n)) for j in range(n)]
    s.box(bx - .29, bx + .29, y0 - .05, y0 + .045, -.25, .25, hexc("d9c266"), r=.03)
    s.grid([ring(y0, .215), ring(y1, .282)], lambda i, j: red if j % 2 == 0 else white, True); s.grid([ring(y1, .295), ring(y1 + .025, .295), ring(y1 + .025, .25)], white, True)
    corn = (hexc("fff1bf"), hexc("fbe08c"), hexc("fffaf0")); rng = np.random.RandomState(4); m = 10 if f else 6
    s.grid([[V(bx + math.cos(2 * math.pi * j / m) * a, y1 + .01 + b, math.sin(2 * math.pi * j / m) * a) for j in range(m)] for a, b in ((.262, 0), (.215, .10), (.10, .17), (0, .185))], corn[1], True)
    if f:
        for a, b, k in ((.225, .035, 11), (.165, .115, 8), (.075, .175, 4), (0, .195, 1)):
            for j in range(k):
                t = 2 * math.pi * (j + .37 * k) / k; c = V(bx + a * math.cos(t), y1 + b + rng.rand() * .015, a * math.sin(t)); q = .060 + rng.rand() * .014; e = [c + V(*v) * q for v in ((1, 0, 0), (0, 0, 1), (-1, 0, 0), (0, 0, -1), (0, 1, 0))]
                s.tris([((e[u], e[(u + 1) % 4], e[4]), corn[(j + k) % 3]) for u in range(4)])
    # port: the counter with its awning; starboard: the side engine
    x0, x1, ya, yb = X(1000), X(792), Y(550), Y(486)
    g = [[V(x0 + (x1 - x0) * i / 3, y, 0) for i in range(4)] for y in (ya, yb)]; ring4 = lambda k: [V((x0 + x1) / 2 + a * (x1 - x0) / 2 * k, (ya + yb) / 2 + b * (yb - ya) / 2 * k, 0) for a, b in ((-1, -1), (0, -1), (1, -1), (1, 1), (0, 1), (-1, 1))]
    s.decal(h, ring4(1.10), (0, 0, -1), hexc("d9c266"), .006); s.decal(h, ring4(1), (0, 0, -1), hexc("4b4f5a"), .010)
    if f:
        for a, b in ((.25, .16), (.75, .13)): xx = x0 + (x1 - x0) * a; s.decal(h, [V(xx - b, ya + .005, 0), V(xx + b, ya + .005, 0), V(xx + b * .5, ya + .06, 0), V(xx - b * .4, ya + .07, 0)], (0, 0, -1), corn[0], .018)
    k = 10 if f else 1; s.grid([[V(x0 - .03 + (x1 - x0 + .06) * i / k, y, z) for i in range(k + 1)] for y, z in ((Y(470), -.425), (Y(490), -.53), (Y(500), -.535))], (lambda i, j: red if i == 0 or j % 2 == 0 else white))
    s.turn((-.02 - .15, Y(530), .38), (0, 0, 1), [(0, .20), (.06, .20), (.12, .165), (.18, .155)], hexc("b8a560")); s.turn((-.17, Y(530), .56), (0, 0, 1), [(0, .155), (-.03, .11), (-.03, 0)], DARK)
    s.jet((-.60, Y(525), 0), (-1, 0, 0), .20, .32, hexc("b8a560"), DARK, hexc("ffb347"))
    for z in (-.18, .18): s.light((.90, .20, z), WARM, .022, 1)
    return s

def saucer(f):
    s = Ship(f); org, cream, mint = hexc("ee6a17"), hexc("f0e6c8"), hexc("5fd0a4"); k = .85; n = 24 if f else 10
    ring = lambda r, y: [V(r * k * math.cos(2 * math.pi * j / n), y, r * k * math.sin(2 * math.pi * j / n)) for j in range(n)]
    s.grid([ring(0, .0), ring(.40, .0), ring(.46, .03)], hexc("7b8794"), True); s.grid([ring(.46, .03), ring(.54, .055)], cream, True)
    s.grid([ring(.54, .055), ring(.80, .125), ring(.985, .215)], hexc("d9500f"), True); s.grid([ring(.985, .215), ring(1.0, .24), ring(.985, .265)], cream, True)
    s.grid([ring(.985, .265), ring(.80, .345), ring(.56, .41)], org, True); s.grid([ring(.56, .41), ring(.535, .435), ring(.50, .435)], cream, True); s.grid([ring(.50, .42), ring(0, .42)], hexc("9aa7b2"), True)
    d = [(math.cos(a), math.sin(a)) for a in np.linspace(0, math.pi / 2, 5 if f else 3)]; s.grid([ring(.50 * c + 1e-4, .432 + .34 * e) for c, e in d], hexc("a8d6ee"), True, glass=True)
    for z in (-.18, .18):   # two armchairs under the dome, looking forward
        s.box(-.10, .10, .42, .50, z - .10, z + .10, mint, r=.02)
        if f: s.box(-.14, -.06, .42, .665, z - .085, z + .085, mint, r=.03)
        else: s.box(-.14, -.06, .42, .65, z - .085, z + .085, mint)
        if f:
            for g in (-1, 1): s.box(-.11, .10, .44, .555, z + g * .115 - .022, z + g * .115 + .022, hexc("48b88d"), r=.015)
    for j in range(8):
        a = 2 * math.pi * (j + .5) / 8; p = V(.80 * k * math.cos(a), .355, .80 * k * math.sin(a))
        if f: s.turn(p - V(0, .015, 0), (0, 1, 0), [(0, .042), (.018, .042)], hexc("8f949c"), 6); s.turn(p, (0, 1, 0), [(0, .034), (.025, .026), (.036, 0)], hexc("fff6da"), 6, em=1.0)
        if j % 2 == 0: s.light(p + V(0, .03, 0), WHITE, .015, 1)
    s.bar((-.72, .36, 0), (-.80, .60, 0), .010, CHROME); s.turn((-.80, .575, 0), (0, 1, 0), [(0, .004), (.03, .030), (.06, .004)], cream, 6)
    s.jet((-.70, .20, 0), (-1, -.10, 0), .085, .28, hexc("8f949c"), DARK, hexc("ff8a3a"))
    return s

def tug(f):
    s = Ship(f); X = lambda px: 1 - (px - 565) / 320; Y = lambda py: (612 - py) / 320; blue, deep, white, grey = hexc("5aaedb"), hexc("3f8fc0"), hexc("f3f3ee"), hexc("8b817c")
    px = [578, 592, 615, 660, 720, 850, 960, 1010, 1060, 1120]
    h = Hull([X(p) for p in px], [Y(v) for v in (548, 566, 580, 593, 600, 602, 600, 592, 585, 575)], Y(545), [Y(v) for v in (530, 516, 508, 503, 502, 502, 502, 502, 502, 502)], [.20, .33, .39, .42, .43, .43, .42, .38, .30, .28], 3.2)
    s.hull(h, blue, deep, [X(p) for p in px], 10)
    # nose, doors and the sides of the bed, with the white stripe
    body = Stack([Y(504), Y(498), Y(472), Y(458)], [X(1160)] * 4, [X(596), X(594), X(598), X(612)], [.37, .375, .375, .365], .07)
    s.stack(body, lambda i, j: white if i == 1 else blue, None, list(body.y), 3)
    hood = Stack([Y(458), Y(445), Y(428)], [X(760)] * 3, [X(612), X(640), X(700)], [.365, .35, .31], .08); s.stack(hood, blue, blue, list(hood.y), 3)
    cab = Stack([Y(458), Y(425), Y(320), Y(300), Y(293)], [X(884), X(884), X(882), X(874), X(860)], [X(690), X(708), X(752), X(768), X(785)], [.345, .34, .285, .265, .22], .07); s.stack(cab, blue, blue, list(cab.y), 3)
    q = lambda *p: [V(*a) for a in p]
    for g in (1, -1):
        s.decal(cab, q((X(757), Y(418), 0), (X(846), Y(418), 0), (X(846), Y(322), 0), (X(785), Y(322), 0)), (0, 0, g), FRAME, .003); s.decal(cab, q((X(768), Y(411), 0), (X(840), Y(411), 0), (X(840), Y(329), 0), (X(790), Y(329), 0)), (0, 0, g), SKY, .009)
        if f: s.box(X(765), X(748), Y(418), Y(395), g * .37 - .035, g * .37 + .035, DARK); s.box(X(849), X(822), Y(446), Y(437), g * .385 - .008, g * .385 + .008, DARK)
        s.box(X(615), X(601), Y(508), Y(477), g * .29 - .045, g * .29 + .045, hexc("ff9a3c"))
    for e, y0, y1 in ((1, 422, 326), (-1, 412, 330)):
        for c, o, m in ((FRAME, .003, 1.0), (SKY, .009, .90)): a, b = ((Y(y0) + Y(y1)) / 2 - (Y(y1) - Y(y0)) / 2 * m, (Y(y0) + Y(y1)) / 2 + (Y(y1) - Y(y0)) / 2 * m); s.decal(cab, q((X(815), a, -.27 * m), (X(815), a, .27 * m), (X(815), b, .215 * m), (X(815), b, -.215 * m)), (e, 0, 0), c, o)
    # the bed: floor, rails, the striped sofa looking back, the cool box
    fl = Y(490); s.box(X(1158), X(884), fl - .02, fl, -.345, .345, hexc("6b625e"))
    for g in (1, -1): s.box(X(1163), X(880), Y(465), Y(454), g * .355 - .030, g * .355 + .030, grey, r=.008)
    s.box(X(1163), X(1146), Y(465), Y(454), -.38, .38, grey, r=.008)
    stripes = lambda x0, x1, y0, y1, w, N: [s.box(x0, x1, y0, y1, -w + 2 * w * i / N, -w + 2 * w * (i + 1) / N, (hexc("3c84c4"), hexc("a5d3f0"))[i % 2]) for i in range(N)]
    N = 7 if f else 3; stripes(X(925), X(897), fl, Y(400), .215, N); stripes(X(1000), X(920), fl, Y(438), .215, N)
    for g in (1, -1): s.box(X(1005), X(897), fl, Y(424), g * .245 - .035, g * .245 + .035, hexc("4b93cf"), hexc("7fbbe3"), r=.012)
    s.box(X(1112), X(1030), fl, Y(418), -.33, -.09, hexc("1d93cf"), r=.012); s.box(X(1115), X(1027), Y(418), Y(401), -.34, -.08, white, r=.012)
    # bumper, tail and the two engines
    s.box(X(634), X(566), Y(553), Y(515), -.40, .40, hexc("a59a94"), r=.035); s.box(X(1160), X(1110), Y(570), Y(503), -.27, .27, blue); s.box(X(1166), X(1160), Y(530), Y(512), -.06, .06, DARK)
    for g in (1, -1):
        s.turn((X(1008), Y(548), g * .41), (-1, 0, 0), [(0, .09), (.05, .14), (.22, .165), (.40, .15), (.46, .125)], grey, 12); s.jet((X(1008) - .42, Y(548), g * .41), (-1, 0, 0), .125, .16, hexc("6f6764"), DARK, hexc("ff8a1c"))
        if f: s.turn((X(1088), Y(590), g * .41), (0, -1, 0), [(0, .09), (.05, .075), (.09, .03), (.09, 0)], hexc("6f6764"), 8)
        s.light((X(598), Y(492), g * .29), WARM, .024, 1)
    return s

SHIPS = [camper, roadster, popcorn, saucer, tug]
def data(s): return np.array(s.solid, np.float32), np.array(s.glass, np.float32).reshape(-1, 10), np.array(s.lights, np.float32)

def shot(sol, gla, right, up, toward, w, h, scale, cx, cy, bg=(.94, .94, .94)):
    """A plain picture with the game's own light. right, up: the picture's axes; toward: from the ship to the eye."""
    im = np.ones((h, w, 3)) * bg; zb = np.full((h, w), -1e9)
    for arr, a in ((sol, 1.0), (gla, .38)):
        P = arr[:, :3]; X = (P @ right) * scale + cx; Yy = cy - (P @ up) * scale; Z = P @ toward
        l = np.abs(arr[:, 3:6] @ V(.30, .85, .43)); C = arr[:, 6:9] * np.where(arr[:, 9:10] > .5, 1.1, (.46 + .58 * l)[:, None])
        for i in range(0, len(arr), 3):
            x, y, z = X[i:i + 3], Yy[i:i + 3], Z[i:i + 3]; x0, x1, y0, y1 = int(max(0, x.min())), int(min(w - 1, x.max() + 1)), int(max(0, y.min())), int(min(h - 1, y.max() + 1)); D = (x[1] - x[0]) * (y[2] - y[0]) - (x[2] - x[0]) * (y[1] - y[0])
            if abs(D) < 1e-9 or x1 < x0 or y1 < y0: continue
            gx, gy = np.meshgrid(np.arange(x0, x1 + 1) + .5, np.arange(y0, y1 + 1) + .5); b = ((gx - x[0]) * (y[2] - y[0]) - (x[2] - x[0]) * (gy - y[0])) / D; c = ((x[1] - x[0]) * (gy - y[0]) - (gx - x[0]) * (y[1] - y[0])) / D
            zz = z[0] + b * (z[1] - z[0]) + c * (z[2] - z[0]); ok = (b >= 0) & (c >= 0) & (b + c <= 1) & (zz > zb[y0:y1 + 1, x0:x1 + 1]); co = (C[i] * (1 - b - c)[..., None] + C[i + 1] * b[..., None] + C[i + 2] * c[..., None]); v = im[y0:y1 + 1, x0:x1 + 1]; v[ok] = v[ok] * (1 - a) + co[ok] * a
            if a == 1: zb[y0:y1 + 1, x0:x1 + 1][ok] = zz[ok]
    return np.clip(im, 0, 1)
def view(sol, gla, yaw, pitch, w, h, scale, cy=.55, bg=(.94, .94, .94)):
    a, b = math.radians(yaw), math.radians(pitch); t = V(math.cos(a) * math.cos(b), math.sin(b), math.sin(a) * math.cos(b)); r = np.cross(V(0, 1, 0), t); r /= np.linalg.norm(r); return shot(sol, gla, r, np.cross(t, r), t, w, h, scale, w / 2, h * cy + scale * .4, bg)

def one(fn):
    out = b""; say = []
    for fine in (True, False):
        so, gl, li = data(fn(fine)); say.append(f"{fn.__name__:9s} {'near' if fine else 'far ':4s} {len(so) // 3:4d} triangles + {len(gl) // 3} glass, {len(li)} lights, size {np.round(np.ptp(so[:, :3], axis=0), 2)}"); assert np.isfinite(so).all()
        out += struct.pack("<3i", len(so), len(gl), len(li))
        for arr in (so, gl):   # place 3 floats; direction 3 signed bytes + glow; colour 3 bytes + spare
            for v in arr: out += struct.pack("<3f4b4B", *v[:3], *[int(round(max(-1, min(1, q)) * 127)) for q in v[3:6]], int(v[9] * 127), *[int(round(max(0, min(1, q)) * 255)) for q in v[6:9]], 0)
        out += li.astype("<f4").tobytes()
        if len(sys.argv) > 1:
            from PIL import Image; k = 200; W = [(340, 460), (460, 460), (340, 460)]
            if fine: rows = [np.concatenate([shot(so, gl, V(0, 0, 1), V(1, 0, 0), V(0, 1, 0), 400, 460, k, 200, 225), shot(so, gl, V(-1, 0, 0), V(0, 1, 0), V(0, 0, -1), 480, 460, k, 240, 330), shot(so, gl, V(0, 0, 1), V(0, 1, 0), V(-1, 0, 0), 320, 460, k, 160, 330)], 1), np.concatenate([view(so, gl, y, p, 400, 330, 165) for y, p in ((-50, 24), (-145, 26), (40, 30))], 1)]
            else: rows.append(np.concatenate([view(so, gl, y, p, 400, 200, 60, bg=(.10, .10, .16)) for y, p in ((-50, 24), (-145, 26), (40, 30))], 1))
    if len(sys.argv) > 1:
        im = Image.fromarray((np.concatenate(rows, 0) * 255).astype(np.uint8))
        if len(sys.argv) > 2: d = Image.open(f"{sys.argv[2]}/{fn.__name__}.jpg").convert("RGB").resize((1200, 686)).crop((0, 50, 1200, 610)); t = Image.new("RGB", (1200, im.height + d.height)); t.paste(d, (0, 0)); t.paste(im, (0, d.height)); im = t
        im.save(f"{sys.argv[1]}/{fn.__name__}.jpg", quality=88)
    return out, say
if __name__ == "__main__":
    from multiprocessing import Pool
    with Pool(min(4, os.cpu_count() or 1)) as p: R = p.map(one, SHIPS, 1)
    open(OUT, "wb").write(b"".join(o for o, _ in R)); print("\n".join(l for _, y in R for l in y)); print(sum(len(o) for o, _ in R), "bytes")
