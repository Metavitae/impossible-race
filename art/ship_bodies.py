"""Six Suns GP, new look (Dec 23 2026): a solid 3D body for each ship, carved from its own drawing.
Each Canva sheet has three views on light grey: TOP (nose up), SIDE (nose left), REAR. The body is the shape that has
exactly those three outlines (rounded between them), and each face takes its paint from the view it looks at.
Writes app/src/main/assets/ships/<key>.mesh (float32 LE x y z nx ny nz lx ly lz, triangles; nose +x, up +y, about 0.076 long)
and <key>.webp (the four panels: top, underside, side, rear).
Run: ~/.venvs/cutout/bin/python art/ship_bodies.py [ship ...]"""
import sys, os, numpy as np, cv2, trimesh, fast_simplification
from scipy import ndimage as nd
from skimage import measure
from PIL import Image
SRC = os.path.expanduser("~/SixSuns-newlook-2026-12-23/canva/"); OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app/src/main/assets/ships")
LEN = 0.076; UP = 0.006; SOFT = 3.0                                             # the ship's middle rides this high above its own zero
# key -> (sheet, triangles, roundness p: 2 = round, 4 = boxy)
SHIPS = {"ship": ("daybreak", 3600, 2.4), "rival0": ("icicle", 2600, 2.2), "rival1": ("anvil", 3200, 4.0),
         "rival2": ("twinspark", 3000, 3.0), "rival3": ("nightjar", 3800, 2.4), "rival4": ("salamandra", 3000, 2.6)}

def views(name):
    im = cv2.imread(SRC + name + ".png"); bg = np.median(im[:40].reshape(-1, 3), 0)
    d = np.abs(im.astype(int) - bg).max(2); m = (d > 34).astype(np.uint8)
    m = cv2.morphologyEx(m, cv2.MORPH_CLOSE, np.ones((9, 9), np.uint8))
    m = nd.binary_fill_holes(m); m = cv2.morphologyEx(m.astype(np.uint8), cv2.MORPH_OPEN, np.ones((3, 3), np.uint8))
    n, lab, st, _ = cv2.connectedComponentsWithStats(m); big = sorted(1 + np.argsort(-st[1:, 4])[:3], key=lambda k: st[k, 0])
    out = []
    for k in big:
        x, y, w, h = st[k, :4]; out.append((im[y:y+h, x:x+w, ::-1].copy(), (lab[y:y+h, x:x+w] == k)))
    return out                                                     # top, side, rear as (rgb, mask)

def bleed(rgb, mask):
    """Paint spreads past the outline, so an edge face never picks up the paper."""
    inner = nd.binary_erosion(mask, iterations=11)
    i = nd.distance_transform_edt(~inner, return_distances=False, return_indices=True); return rgb[i[0], i[1]]

def half(mask):  return mask | mask[:, ::-1]                        # both sides the same
def field(mask, nx, ny):
    """0 on the middle line of the shape, 1 on its outline, above 1 outside."""
    m = cv2.resize(mask.astype(np.float32), (nx, ny), interpolation=cv2.INTER_AREA)
    big = cv2.resize(mask.astype(np.uint8), (nx * 2, ny * 2), interpolation=cv2.INTER_AREA)
    din = nd.distance_transform_edt(big)[::2, ::2] / 2; dout = nd.distance_transform_edt(1 - big)[::2, ::2] / 2
    # how thick the shape is around here: the deepest point nearby, spread along the shape
    loc = din.copy()
    for _ in range(int(max(nx, ny))):
        g = np.maximum(loc, nd.maximum_filter(loc, 3) - 1.0) * (din > 0)
        if np.abs(g - loc).max() < 1e-3: break
        loc = g
    loc = np.maximum(nd.gaussian_filter(loc, 1.0), 1.0)
    return np.where(din > 0, 1 - np.clip(din / loc, 0, 1), 1 + dout / 3)

def build(key):
    name, tris, p = SHIPS[key]; (tc, tm), (sc, sm), (rc, rm) = views(name)
    L = 230                                                         # cells along the length
    W = int(round(L * tm.shape[1] / tm.shape[0])); H = int(round(W * rm.shape[0] / rm.shape[1]))
    T = field(half(tm), W, L)                                       # [x from the nose, z]
    S = field(sm, L, H)                                             # [y from the top, x from the nose]
    R = field(half(rm), W, H)                                       # [y from the top, z]
    a = T[:, None, :] ** p; b = S.T[:, :, None] ** p; c = R[None] ** p
    f = 1 - (a + b + c) ** (1 / p)                                  # > 0 inside
    f = np.pad(f, 3, constant_values=-1.0); f = nd.gaussian_filter(np.clip(f, -0.6, 1), 0.8)
    v, fc, _, _ = measure.marching_cubes(f, 0.03)
    m = trimesh.Trimesh(v - 3, fc); parts = m.split(only_watertight=False); m = trimesh.util.concatenate([q for q in parts if len(q.faces) > 150])
    vv, ff = fast_simplification.simplify(m.vertices.astype(np.float32), m.faces, target_count=tris, agg=6); m = trimesh.Trimesh(vv, ff)
    if m.volume < 0: m.invert()
    x, y, z = m.vertices.T; k = LEN / L
    P = np.stack([0.5 * LEN - x * k, (H / 2 - y) * k, (z - W / 2) * k], 1); F = m.faces   # UP is added when it is written
    q = P[F]; n = np.cross(q[:, 1] - q[:, 0], q[:, 2] - q[:, 0]); n /= np.linalg.norm(n, axis=1, keepdims=True) + 1e-12
    if ((q.mean(1) - P.mean(0)) * n).sum() < 0: F = F[:, ::-1]; n = -n
    w = trimesh.Trimesh(P, F, process=False); vn = w.vertex_normals; q = P[F]
    # which way the ship broadly faces at each corner (from the body blurred a lot): the shader picks the view with it,
    # point by point, so the border between two paints is one clean line
    g = np.stack(np.gradient(nd.gaussian_filter(f, SOFT)), 3); at = np.clip(np.stack([x, y, z], 1) + 3, 0, np.array(f.shape) - 1.001)
    g = np.stack([nd.map_coordinates(g[..., i], at.T, order=1) for i in range(3)], 1); look = np.stack([g[:, 0], g[:, 1], -g[:, 2]], 1); look /= np.linalg.norm(look, axis=1, keepdims=True) + 1e-12
    # four panels in a 1024 x 1024 picture: top 0-368, underside 368-736, side 736-1024 left 640 wide, rear on its right
    A = np.zeros((1024, 1024, 3), np.uint8); B = {0: (0, 0, 1024, 368), 1: (0, 368, 1024, 368), 2: (0, 736, 640, 288), 3: (640, 736, 384, 288)}
    top = np.rot90(bleed(tc, tm), -1)                               # nose right
    und = top[::-1].copy(); g = np.asarray(Image.fromarray(und).resize((64, 24), Image.BOX).resize((und.shape[1], und.shape[0]), Image.BICUBIC)); und = (g * 0.62).astype(np.uint8)
    side = bleed(sc, sm)[:, ::-1]; rear = bleed(rc, rm)
    for i, im in enumerate((top, und, side, rear)): bx, by, bw, bh = B[i]; A[by:by+bh, bx:bx+bw] = cv2.resize(np.ascontiguousarray(im), (bw, bh), interpolation=cv2.INTER_AREA)
    q = q + np.array([0, UP, 0])
    np.concatenate([q.reshape(-1, 3), vn[F].reshape(-1, 3), look[F].reshape(-1, 3)], 1).astype("<f4").tofile(f"{OUT}/{key}.mesh")
    open(f"{OUT}/{key}.txt", "w").write(f"{H * k:.5f} {W * k:.5f}\n")
    Image.fromarray(A).save(f"{OUT}/{key}.webp", "WEBP", quality=90, method=6)
    print(key, name, len(F), "triangles, size", np.round(P.max(0) - P.min(0), 4))
for k in (sys.argv[1:] or SHIPS): build(k)
