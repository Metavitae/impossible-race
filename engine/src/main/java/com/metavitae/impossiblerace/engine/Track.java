package com.metavitae.impossiblerace.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * A floating track in board units: the board is a 1 x 1 square (x and z from 0 to 1), y is up.
 * The course is drawn like a turtle (straight, arc, spiral, jump) and closed by a PORTAL:
 * the end of the track (s = length) leads back to the start (s = 0), which is also the finish line.
 * Lanes: 4, side by side (3 until Dec 24 2026, 5 for one evening); offset > 0 is the left side of the direction of travel.
 */
public final class Track {
    /**
     * How much bigger every track is than it is laid out (founder, Dec 24: "keep the shapes and still make them as big as needed").
     * Like enlarging a photo: the layout, its numbers and its shapes stay as they always were; the finished track then grows as a
     * whole, and the ships keep their size and their speed.
     */
    public static final float GROW = 1.75f;
    /** Four lanes (founder, Dec 24), each wide enough for the widest ship (Salamandra, 0.0704 as drawn). There is no middle lane: MID is the start lane. */
    public static final int LANES = 4, MID = LANES / 2;
    public static final float LANE_W = 0.0735f;
    /** Half the width between the side rails. */
    public static final float HALF_W = LANE_W * LANES / 2f + 0.004f;
    /** Tracks are still laid out with the road of the three-lane days, so every number keeps the shape it always had (planets, saved races). */
    static final float LAY_W = 0.0755f;
    public static final float DS = 0.004f;

    public enum Kind { FLOOR, SPIRAL, JUMP, ORBIT }

    public static final class Segment {
        public String name; public final Kind kind; public final int floor; // floor -1 = link between floors
        public float s0, s1;
        /** The same two places as the track was laid out, before it grew. */
        float l0, l1;
        /** A ramp's speed window: the step (1 to 3) the ship must be on when it takes off. 0 = not a ramp. */
        public int need;
        /** A Moon pass (ORBIT): where its Moon floats and how big it is (board units). */
        public float mx, my, mz, mr;
        /** A Moon pass straight up (founder, Dec 23): over the top of the Moon, half a roll, and down onto a higher floor, facing back. */
        public boolean vertical; float th0;
        Segment(String name, Kind kind, int floor) { this.name = name; this.kind = kind; this.floor = floor; }
        /** No track under the ship here: a ramp's flight or a Moon pass. */
        public boolean air() { return kind == Kind.JUMP || kind == Kind.ORBIT; }
        public float at(float f) { return s0 + (s1 - s0) * f; }
    }

    // samples every DS along the centre line
    private final List<float[]> pts = new ArrayList<>(); // x, y, z, theta, kappa, segIndex
    public final List<Segment> segments = new ArrayList<>();
    public final float[] floorY;
    public final String name;
    /** The board is sizeX long (x) and 1 wide (z). The first track is 1 x 1. */
    public float sizeX;
    /** The board's short side in track units (1 for the hand-made tracks; bigger for the long generated laps). */
    public float width = 1f;
    /** Generated tracks are designed on a canvas this many times bigger than the old board, then shown shrunk to fit
     *  the board (in miniature) and seen magnified through each ship's radar globe. Founder: laps of at least 45 s. */
    /** Founder, Nov 12: longer tracks in space (only the space perils grow with them, not the crates or traps). */
    public static final float LONGER = 1.35f;
    public static final float CANVAS = 2.4f * LONGER;   // the big canvas for 45 s+ laps (shown at full size; the board view glides along with the ship)
    /** The shortest lap a generated track may have (track units): about 45 s at today's speeds. */
    public static final float MIN_LAP = 14.5f * LONGER;
    /** The number this track was made from (0 = the hand-made first track). */
    public final long seed;
    private float x, y, z, th;
    /** True: the lap closes on itself (the end runs back into the start line), no portal. */
    public boolean closed;
    /** The sample right before the portal when it stands somewhere along the lap (rules 5), -1 = it is at the start line, or there is none. */
    private int joint = -1;
    /** The distance between two samples, and how hard a corner can be taken: both change when the track grows. */
    private float ds = DS, latAcc = Physics.LAT_ACC * GROW;
    /** 1 while the track is laid out, GROW once it is finished. */
    public float grown = 1f;
    /** The lap's length as it was laid out, before it grew. */
    float laid;
    /** The rules it was made by (saved races play on the track of their time). */
    public int rules = RULES;

    /** The finished track, GROW times bigger in every direction. Every corner is taken at the same speed as before. */
    private Track grow() {
        if (grown != 1f) return this;
        float g = GROW; grown = g; ds *= g; latAcc = Physics.LAT_ACC;
        for (float[] p : pts) { p[0] *= g; p[1] *= g; p[2] *= g; p[4] /= g; }
        laid = (pts.size() - 1) * DS;
        for (Segment s : segments) { s.l0 = s.s0; s.l1 = s.s1; s.s0 *= g; s.s1 *= g; s.mx *= g; s.my *= g; s.mz *= g; s.mr *= g; }
        for (Hill b : hills) { b.s0 *= g; b.s1 *= g; b.top *= g; b.h *= g; b.y *= g; }
        for (int i = 0; i < floorY.length; i++) floorY[i] *= g;
        sizeX *= g; width *= g; x *= g; y *= g; z *= g;
        if (fieldS0 >= 0) { fieldS0 *= g; fieldS1 *= g; }
        return this;
    }
    // ---------- the portal, somewhere along the lap (founder, Dec 26: at the start line it hid the finish; "scramble them within the tracks") ----------
    /** Where the lap goes into the portal, and where it comes out. -1 = no portal. */
    public float portalIn() { return closed ? -1 : joint >= 0 ? joint * ds : length() - 0.01f; }
    public float portalOut() { return closed ? -1 : joint >= 0 ? (joint + 1) * ds : 0.005f; }
    /** The portal stands along the lap, away from the start line. */
    public boolean portalAway() { return joint >= 0; }
    /** Is the portal on the stretch that starts at s and goes on for d? (Only when it stands along the lap.) */
    public boolean portalWithin(float s, float d) { return joint >= 0 && d > 0 && wrap((joint + 0.5f) * ds - s) < d; }

    /** Moves the start line of a grown track to a straight in the middle of the lap: the course stays as it is, its two ends (the portal) now lie along the way. */
    private Track portalAlong() {
        if (closed || joint >= 0) return this;
        int n = pts.size() - 1, best = -1; float bestSc = 0; java.util.Random r = new java.util.Random(seed * 3571L + 11);
        for (int ease = 0; ease < 2 && best < 0; ease++) for (int k = Math.round(n * (ease == 0 ? 0.22f : 0.15f)); k <= n * (ease == 0 ? 0.80f : 0.85f); k += 6 - 4 * ease) { float sc = startAt(k, ease == 1); if (sc <= 0) continue; sc *= 0.55f + 0.45f * r.nextFloat(); if (sc > bestSc) { bestSc = sc; best = k; } }
        if (best < 0) return this;
        int k = best, m = segments.size(), from = (int) pts.get(k)[5]; float cut = k * ds, on = (n - k + 1) * ds, u = DS / ds;   // u: grown to laid
        List<float[]> old = new ArrayList<>(pts); List<Segment> was = new ArrayList<>(segments); pts.clear(); segments.clear();
        for (int i = k; i <= n; i++) { float[] p = old.get(i).clone(); p[5] -= from; pts.add(p); }
        for (int i = 0; i <= k; i++) { float[] p = old.get(i).clone(); p[5] += m - from; pts.add(p); }
        Segment g = was.get(from), a = new Segment("Start straight", g.kind, g.floor), b = new Segment("To the line", g.kind, g.floor);
        a.s1 = g.s1 - cut; b.s0 = g.s0 + on; b.s1 = length(); segments.add(a);
        for (int i = from + 1; i < m; i++) { Segment q = was.get(i); q.s0 -= cut; q.s1 -= cut; segments.add(q); }
        for (int i = 0; i < from; i++) { Segment q = was.get(i); q.s0 += on; q.s1 += on; if (i == 0) q.name = "Out of the portal"; segments.add(q); }
        segments.add(b); for (Segment q : segments) { q.l0 = q.s0 * u; q.l1 = q.s1 * u; }
        for (Hill h : hills) { float d = h.s0 >= cut ? -cut : on; h.s0 += d; h.s1 += d; h.top += d; }
        hills.sort((p, q) -> Float.compare(p.top, q.top));
        if (fieldS0 >= 0) { float d = fieldS0 >= cut ? -cut : on; fieldS0 += d; fieldS1 += d; }
        joint = n - k; laid = (pts.size() - 1) * DS; return this;
    }
    /** How good a place for the start line sample k is (0 = none): flat straight road under the grid and after the line, no ramp or Moon near, no road close above. ease = a crowded track: less room will do. */
    private float startAt(int k, boolean ease) {
        float s = k * ds, g = grown; Segment at = segments.get((int) pts.get(k)[5]);
        if (at.kind != Kind.FLOOR || s - at.s0 < 0.04f * g || at.s1 - s < 0.04f * g) return 0;
        if (fieldS0 >= 0 && s > fieldS0 - (ease ? 0.01f : 0.2f) * g && s < fieldS1 + (ease ? 0.01f : 0.2f) * g) return 0;
        for (Hill h : hills) if (h.s1 > s - (ease ? 0.09f : 0.30f) * g && h.s0 < s + (ease ? 0.17f : 0.30f) * g) return 0;
        for (Segment q : segments) {
            if (q.kind == Kind.FLOOR) continue;
            if (q.kind == Kind.ORBIT && q.s0 > s - 0.01f && q.s0 - s < 1.10f * g) return 0;
            if (q.s1 > s - (ease ? 0.09f : 0.20f) * g && q.s0 < s + (ease ? 0.17f : q.kind == Kind.JUMP ? 0.45f : 0.30f) * g) return 0;
        }
        int back = 0, on = 0, most = Math.round(0.60f / DS), i = k;   // straight road behind and ahead, in samples
        while (i > 0 && back < most && Math.abs(pts.get(i)[4]) < 1e-3f) { i--; back++; }
        i = k + 1; while (i < pts.size() && on < most && Math.abs(pts.get(i)[4]) < 1e-3f) { i++; on++; }
        float b = back * DS, a = on * DS; if (b < 0.09f || a < 0.16f) return 0;
        float sc = Math.min(b, 0.25f) + Math.min(a, 0.55f); float[] p = pts.get(k);
        for (int j = 0; j < pts.size(); j += 6) { if (Math.abs(j - k) < Math.round(0.6f / DS)) continue; float[] q = pts.get(j); float dx = q[0] - p[0], dz = q[2] - p[2]; if (q[1] > p[1] + 0.01f && dx * dx + dz * dz < 0.09f * g * g) return sc * 0.35f; }
        return sc;
    }
    /** How long the board is for its width before it grew, in board units: what a size in metres is measured with, so a track keeps its size in the room. */
    public float roomLength() { return sizeX / Math.max(1f, width / grown); }

    /** An asteroid field the track runs through (scenery only, nothing to hit): from s, to s. -1 = none. */
    public float fieldS0 = -1, fieldS1 = -1;

    private Track(String name, float[] floorY, float x0, float z0, float th0) { this(name, floorY, x0, z0, th0, 1f, 0); }

    private Track(String name, float[] floorY, float x0, float z0, float th0, float sizeX, long seed) {
        this.name = name; this.floorY = floorY; x = x0; z = z0; th = th0; y = floorY[0]; this.sizeX = sizeX; this.seed = seed;
        pts.add(new float[]{x, y, z, th, 0, 0});
    }

    public float length() { return (pts.size() - 1) * ds; }
    public int floors() { return floorY.length; }

    // ---------- the turtle ----------
    private Segment seg(String name, Kind k, int floor) { Segment s = new Segment(name, k, floor); s.s0 = length(); segments.add(s); return s; }

    private void step(float kappa, float dy) {
        float mid = th + kappa * DS / 2f;
        x += (float) Math.cos(mid) * DS; z += (float) Math.sin(mid) * DS;
        th += kappa * DS; y += dy;
        pts.add(new float[]{x, y, z, th, kappa, segments.size() - 1});
    }

    private Track straight(String name, int floor, float len) {
        Segment s = seg(name, Kind.FLOOR, floor);
        int n = Math.round(len / DS); for (int i = 0; i < n; i++) step(0, 0);
        s.s1 = length(); return this;
    }

    /** angle in degrees, positive = turn left. */
    private Track arc(String name, int floor, float r, float deg) {
        Segment s = seg(name, Kind.FLOOR, floor);
        float a = (float) Math.toRadians(deg), k = Math.signum(a) / r;
        int n = Math.round(Math.abs(a) * r / DS); for (int i = 0; i < n; i++) step(k, 0);
        s.s1 = length(); return this;
    }

    /** A spiral (helix) that climbs from the current height to floor `to`. */
    private Track spiral(String name, int to, float r, float deg) {
        Segment s = seg(name, Kind.SPIRAL, -1);
        float a = (float) Math.toRadians(deg), k = Math.signum(a) / r;
        int n = Math.round(Math.abs(a) * r / DS); float dy = (floorY[to] - y) / n;
        for (int i = 0; i < n; i++) step(k, dy);
        y = floorY[to]; s.s1 = length(); return this;
    }

    /** A climb (or dive): a wide rising (or falling) sweeper to floor `to`, not a tight helix. */
    private Track climb(String name, int to, float r, float deg) {
        Segment s = seg(name, Kind.SPIRAL, -1);
        float a = (float) Math.toRadians(deg), k = Math.signum(a) / r;
        int n = Math.round(Math.abs(a) * r / DS); float dy = (floorY[to] - y) / n;
        for (int i = 0; i < n; i++) step(k, dy);
        y = floorY[to]; s.s1 = length(); return this;
    }

    /** An arc that ends where it is told: `deg` of turn over `len`. */
    private Track bend(String name, int floor, float len, float rad) {
        Segment s = seg(name, Kind.FLOOR, floor);
        int n = Math.max(1, Math.round(len / DS)); float k = rad / (n * DS);
        for (int i = 0; i < n; i++) step(k, 0);
        s.s1 = length(); return this;
    }

    /**
     * A Moon pass (founder's idea): off a launch ramp, the ship flies free round a Moon, held in an orbit by its
     * gravity, and lands on the far side (maybe on another floor). `deg` of turn (sign = which way round), radius r.
     * Too slow and the Moon pulls it in; too fast and it flies off into space. `need` = the step to launch at.
     */
    private Track orbit(String name, int to, float r, float deg, int need) {
        Segment s = seg(name, Kind.ORBIT, -1); s.need = need;
        float a = (float) Math.toRadians(deg), k = Math.signum(a) / r, sg = Math.signum(a);
        // the Moon sits at the centre of the turn, a little above the flight, half the orbit's size
        s.mx = x - (float) Math.sin(th) * r * sg; s.mz = z + (float) Math.cos(th) * r * sg;
        float y0 = y, y1 = floorY[to], peak = 0.025f;
        s.my = (y0 + y1) / 2 + peak * 0.5f; s.mr = r * 0.48f;
        int n = Math.round(Math.abs(a) * r / DS);
        for (int i = 1; i <= n; i++) {
            float u = i / (float) n, e = u * u * (3 - 2 * u);
            float ny = y0 + (y1 - y0) * e + 4f * peak * u * (1 - u);
            step(k, ny - y);
        }
        y = y1; s.s1 = length(); return this;
    }

    /**
     * A Moon pass straight up (founder, Dec 23: "the vertical pull-up"): the ship pulls up round the Moon until it is on its
     * back over the run-up, makes half a roll so it is the right way up again, and glides down onto a higher floor,
     * going back the way it came. Every sample also keeps how far the nose has pulled up (6) and the roll (7), in radians.
     */
    private Track pullUp(String name, int to, float r, float glide, int need) {
        Segment s = seg(name, Kind.ORBIT, -1); s.need = need; s.vertical = true; s.th0 = th;
        float x0 = x, z0 = z, y0 = y, y1 = floorY[to], fx = (float) Math.cos(th), fz = (float) Math.sin(th), pi = (float) Math.PI;
        s.mx = x0; s.my = y0 + r; s.mz = z0; s.mr = r * 0.48f;
        java.util.List<float[]> way = new ArrayList<>();   // forward, up, nose
        int n = Math.round(pi * r / DS);
        for (int i = 1; i <= n; i++) { float a = pi * i / n; way.add(new float[]{r * (float) Math.sin(a), y0 + r * (1 - (float) Math.cos(a)), a}); }
        float top = y0 + 2 * r, g = 0;
        while (g < glide) {
            float u = g / glide, sl = (y1 - top) * 6 * u * (1 - u) / glide; g = Math.min(glide, g + DS / (float) Math.sqrt(1 + sl * sl));
            u = g / glide; sl = (y1 - top) * 6 * u * (1 - u) / glide;
            way.add(new float[]{-g, top + (y1 - top) * u * u * (3 - 2 * u), pi - (float) Math.atan(sl)});
        }
        int all = way.size(); float roll0 = n * 0.80f, roll1 = n + (all - n) * 0.55f;
        for (int i = 0; i < all; i++) {
            float[] w = way.get(i); float u = (i + 1) / (float) all, q = Math.max(0, Math.min(1, (i + 1 - roll0) / (roll1 - roll0)));
            x = x0 + fx * w[0]; z = z0 + fz * w[0]; y = w[1];
            // the heading turns round slowly over the whole pass: the camera swings with it
            pts.add(new float[]{x, y, z, s.th0 + pi * u * u * (3 - 2 * u), 0, segments.size() - 1, w[2], pi * q * q * (3 - 2 * q)});
        }
        x = x0 - fx * glide; z = z0 - fz * glide; y = y1; th = s.th0 + pi; s.s1 = length(); return this;
    }

    /** A jump pad: a straight flight up (or down) to floor `to`, over a gap with no rails. `need` = the step to take it at. */
    private Track jump(String name, int to, float len, float peak, int need) {
        Segment s = seg(name, Kind.JUMP, -1); s.need = need;
        int n = Math.round(len / DS); float y0 = y, y1 = floorY[to];
        for (int i = 1; i <= n; i++) {
            float u = i / (float) n, ny = y0 + (y1 - y0) * u + 4f * peak * u * (1 - u);
            step(0, ny - y);
        }
        y = y1; s.s1 = length(); return this;
    }

    // ---------- the first track (hand-made, scaled to the board by the two taps) ----------
    /** Three floors of different sizes, joined by a spiral, a jump pad and a portal. */
    public static Track first() {
        Track t = new Track("First track", new float[]{0.05f, 0.16f, 0.27f}, 0.20f, 0.15f, 0f);
        t.straight("Start straight", 0, 0.60f)
         .arc("Turn 1", 0, 0.12f, 90)
         .straight("Long side", 0, 0.50f)
         .arc("Turn 2", 0, 0.12f, 90)
         .straight("Back straight", 0, 0.45f)
         .arc("Turn 3", 0, 0.12f, 90)
         .straight("Into the spiral", 0, 0.15f)
         .spiral("Spiral up", 1, 0.10f, 360)
         .straight("Floor 2 entry", 1, 0.15f)
         .arc("Turn 4", 1, 0.10f, 90)
         .straight("Floor 2 straight", 1, 0.30f)
         .arc("Turn 5", 1, 0.10f, 90)
         .straight("Run-up", 1, 0.10f)
         .jump("Jump pad", 2, 0.15f, 0.05f, 2)
         .arc("Turn 6", 2, 0.08f, 90)
         .straight("Top straight", 2, 0.12f)
         .arc("Turn 7", 2, 0.08f, 90)
         .straight("To the portal", 2, 0.05f);
        return t.grow();
    }


    // ---------- the guided lap ----------
    /**
     * The training track for the guided lap: a long, easy course on a 2.4 x 1 board where each piece comes up in turn
     * (lane changes and speed on the long start straight, a rocket, a tight turn, slick, a ramp to floor 2, Warp,
     * a shield and a meteorite crossing, a spiral to floor 3, the portal). seed -1 = no random pieces.
     */
    public static Track tutorial() {
        Track t = new Track("Guided lap", new float[]{0.05f, 0.16f, 0.27f}, 0.20f, 0.15f, 0f, 2.4f, -1);
        t.straight("Start straight", 0, 1.80f)
         .arc("Tight turn", 0, 0.12f, 180)
         .straight("Slick straight", 0, 0.50f)
         .straight("Run-up", 0, 0.30f)
         .jump("Ramp", 1, rampLength(2), 0.05f, 2)
         .straight("Landing", 1, 0.12f)
         .straight("Warp straight", 1, 0.60f)
         .arc("Big turn", 1, 0.20f, -180)
         .straight("Meteor straight", 1, 1.20f)
         .straight("Into the spiral", 1, 0.06f)
         .spiral("Spiral up", 2, 0.12f, -360)
         .arc("Top turn", 2, 0.20f, -180)
         .straight("To the portal", 2, 1.40f); // ends above the start, so the portal is near the start line
        return t.grow();
    }

    // ---------- random tracks ----------
    /** How long a ramp flight is for each step (a faster step flies further). */
    /** A LEAP (founder, Nov 12): a step-3 long jump that lands back on the same floor, on a straight. The track's shape stays;
     *  only the flight changes with the planet's gravity. */
    public boolean isLeap(Segment g) {
        return g.kind == Kind.JUMP && g.need == 3 && g.s1 > g.s0 && Math.abs(pose(g.s0, 0)[1] - pose(g.s1 - 0.0005f, 0)[1]) < 0.01f;
    }
    /** Extra height in a leap from the planet's gravity (track units): light worlds float higher, heavy ones a little lower. */
    public float hop(float s, float gravity) {
        Segment g = segmentAt(s);
        if (!isLeap(g)) return 0f;
        float u = (s - g.s0) / (g.s1 - g.s0);
        return 4f * 0.07f * grown * (1f / Math.max(0.4f, gravity) - 1f) * u * (1 - u);
    }
    public static float rampLength(int need) { return need == 1 ? 0.10f : need == 2 ? 0.15f : 0.21f; }

    /**
     * A random track from a number: the same number always makes the same track.
     * sizeX = how long the board is (its width is 1), floorGap = height between floors (board units).
     * The course is laid piece by piece (straights, sweeping curves, tight turns, hairpins, chicanes,
     * spirals between floors, ramps); a piece that would leave the board or touch the track already laid
     * is taken back and another is tried. The end leads through the portal back to the start.
     */
    public static Track generate(long seed, float sizeX, float floorGap) { return generate(seed, sizeX, floorGap, RULES); }
    /** How tracks are made: 1 = up to 0.64 (saved races of that time), 2 = with Moon passes straight up, every Moon at full speed, 3 = the same shapes with four wide lanes (0.76), 4 = hills, and laps of different lengths (0.86), 5 = the portal somewhere along the lap, not at the start line (0.89). */
    public static final int RULES = 5;
    public static Track generate(long seed, float sizeX, float floorGap, int rules) {
        // make up to 3 tracks and keep the one whose end portal is closest to the start line
        // (AR: the player should not have to swing round to the far side); stop early when one ends close
        Track best = null; float bestD = 99; int found = 0;
        // whether this track has ramps is decided once for its number, before the tries
        // (otherwise the pick below favours no-ramp tracks, which fit more easily)
        long z = seed * 0x9E3779B97F4A7C15L + 0x632BE59BD9B4E019L;   // mixed: neighbouring numbers must not all agree
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L; z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL; z ^= z >>> 31;
        boolean noRamp = ((z >>> 40) / (float) (1L << 24)) < 0.22f;
        for (int attempt = 0; attempt < 240 && found < 3; attempt++) {
            Track t = Gen.make(new java.util.Random(seed * 7919L + attempt * 104729L), seed, sizeX * CANVAS, floorGap, noRamp, CANVAS, rules);
            if (t == null) continue;
            found++;
            float d = t.portalGap();
            if (rules >= 4) {   // hills matter most: the try with the best ones wins, a far portal counts against it
                t.layHills(gravityOf(seed), new java.util.Random(seed * 6151L + 17)); float sum = 0; for (Hill h : t.hills) sum += h.h;
                float sc = (t.closed ? 0 : 0.15f * d) - sum; if (sc < bestD) { best = t; bestD = sc; }
                continue;
            }
            if (d < bestD) { best = t; bestD = d; }
            if (d <= Gen.HOME) break;
        }
        if (best == null) return first();
        best.rules = rules; best.grow(); return rules >= 5 ? best.portalAlong() : best;
    }

    // ---------- hills (founder, Dec 25: "we're missing hills on those tracks"; each planet has its own) ----------
    /** A hill on a floor: from s0 up to its top and down to s1, h high. Only ever upward, clear of the road above. */
    public static final class Hill { public float s0, top, s1, h, y; }
    public final List<Hill> hills = new ArrayList<>();
    /** The ground's pull on the planet this track belongs to (1 = a track of no planet). */
    static float gravityOf(long seed) { return seed >= 1001 && seed <= 1030 ? Cosmos.planet((int) (seed - 1001)).gravity() : 1f; }
    /** How much longer than the shortest lap this track's lap is meant to be: 1 to 1.3 (founder: "some tracks will last longer than others"). */
    static float lapX(long seed) { long z = (seed + 77) * 0x9E3779B97F4A7C15L; z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L; z ^= z >>> 27; return 1f + 0.3f * ((z >>> 40) / (float) (1L << 24)); }

    /** Lays the hills over a finished layout, before it grows. Light worlds: low and many. Heavy worlds: tall and long. */
    private void layHills(float g, java.util.Random r) {
        float heavy = Math.max(0, Math.min(1, (g - 0.55f) / 0.65f)), s = 0.45f, end = length() - 0.20f;
        while (s < end) {
            float len = 0.42f + 0.18f * heavy + r.nextFloat() * 0.14f, want = 0.045f + 0.045f * heavy + r.nextFloat() * 0.025f;
            float h = s + len > end ? 0 : room(s, s + len, Math.min(want, len * 0.17f));
            if (h < 0.032f) { s += 0.05f; continue; }
            Hill b = new Hill(); b.s0 = s; b.s1 = s + len; b.top = s + len / 2; b.h = h; hills.add(b);
            for (int i = Math.round(b.s0 / DS); i <= Math.round(b.s1 / DS); i++) pts.get(i)[1] += h * wave((i * DS - b.s0) / len);
            b.y = pts.get(Math.round(b.top / DS))[1];
            s += len + (r.nextFloat() < 0.3f ? 0.02f : 0.40f + r.nextFloat() * 0.90f);   // sometimes two in a row
        }
    }
    private static float wave(float u) { return u <= 0 || u >= 1 ? 0 : 0.5f - 0.5f * (float) Math.cos(2 * Math.PI * u); }
    /** How high a hill may be from a to b (0 = none here): plain road only, no hard corner, nothing to land from or take off to near it, clear of all other road. */
    private float room(float a, float b, float want) {
        for (float q = a - 0.08f; q < b + 0.40f; q += 0.02f) {
            if (q < 0 || q >= length()) { if (q < b) return 0; else break; }
            Segment g = segmentAt(q); boolean on = q >= a && q <= b;
            if (g.air() || on && (g.kind != Kind.FLOOR || g.name.contains("un-up") || Math.abs(kappa(q)) > 1f / 0.30f)) return 0;
        }
        float h = want, clear = 2 * LAY_W + 0.02f, gap = floorY.length > 1 ? floorY[1] - floorY[0] : 0.1f, keep = Math.max(0.6f * gap, 0.045f);
        int i0 = Math.round(a / DS), i1 = Math.round(b / DS), near = Math.round(0.30f / DS);
        for (int i = i0; i <= i1; i += 4) {
            float[] p = pts.get(i); float w = wave((i - i0) / (float) (i1 - i0));
            for (Segment m : segments) if (m.kind == Kind.ORBIT) { float dx = p[0] - m.mx, dz = p[2] - m.mz, lim = m.mr + LAY_W + 0.05f; if (dx * dx + dz * dz < lim * lim && m.my > p[1] - m.mr) return 0; }
            for (int j = 0; j < pts.size(); j += 4) {
                if (j >= i0 - near && j <= i1 + near) continue;
                float[] q = pts.get(j); float dx = p[0] - q[0], dz = p[2] - q[2];
                if (q[1] < p[1] - 0.01f || dx * dx + dz * dz >= clear * clear) continue;
                float free = q[1] - p[1] - keep; if (free <= 0) { if (w > 0.02f) return 0; continue; }
                if (w > 0.02f) h = Math.min(h, free / w);
            }
        }
        return h;
    }
    /** The hill at s (its foot to its foot), or null. */
    public Hill hillAt(float s) { s = wrap(s); for (Hill b : hills) if (s >= b.s0 && s <= b.s1) return b; return null; }
    /** How steep the hill is at s: + going up, - going down, 0 off the hills. */
    public float hillSlope(float s) { Hill b = hillAt(s); return b == null ? 0 : (float) (Math.PI * b.h / (b.s1 - b.s0) * Math.sin(2 * Math.PI * (wrap(s) - b.s0) / (b.s1 - b.s0))); }
    /**
     * How high over the road a ship at s flies after the top of a hill, going v: the hill throws it up a little (founder, Dec 26: "I never
     * felt like I was jumping too much"), then it falls with the planet's pull, twice over: on the lightest planets
     * a ship floats twice as long as on the heaviest (founder, Dec 26). Only from where and how fast it is, so a friend's phone sees the same flight.
     */
    public float lift(float s, float v, float gravity) { Hill h = passed(s); return h == null ? 0 : lift(h, s, v, gravity); }
    private float lift(Hill h, float s, float v, float gravity) {
        s = wrap(s); float d = s - h.top; if (d < 0) { if (!closed && joint < 0) return 0; d += length(); }
        if (portalWithin(h.top, d)) return 0;
        if (d > 2.2f || v < 0.05f || segmentAt(s).air()) return 0;
        float fast = Math.max(0, Math.min(1, (v - Physics.KICK_FROM) / 0.06f)), pull = gravity * (1 + (gravity - 1) * fast);   // step 1 stays on the road everywhere
        float t = d / v, up = Physics.HILL_KICK * Math.max(0, Math.min(v, Physics.KICK_MAX) - Physics.KICK_FROM) * (float) Math.sqrt(gravity);
        return Math.max(0, h.y + up * t - 0.5f * Physics.HILL_G * pull * t * t - sample(s, new float[6])[1]);
    }
    /** The last hill whose top lies behind s, or null. */
    private Hill passed(float s) { s = wrap(s); Hill last = null; for (Hill b : hills) if (b.top <= s) last = b; else break; return last != null && portalWithin(last.top, s - last.top) ? null : last; }
    /**
     * One ship's flight off a hill: it goes with the speed it had at the top, so a hill gives one flight at most. (With the speed of
     * the moment, a ship that landed and sped up down the slope took off again and again: tiny hops, founder's race on Lava, Dec 26.)
     */
    public static final class Flight {
        private Hill hill; private float top, was;
        /** While it flies: where it will come down. Coming down = past the highest point. used = it has already landed on somebody. */
        public float land; public boolean flying, down, used;
        /** The ship it is gliding onto (as in Race: -1 = the player), or Rival.NOBODY. */
        public int prey = Rival.NOBODY;
        /** Once a step, before anything asks: a new top sets the speed, going slower than that brings the ship down sooner. */
        void note(Track t, float s, float v, float gravity) {
            Hill h = t.passed(s);
            if (h != hill && !(hill != null && t.lift(hill, s, Math.min(top, v), gravity) > Physics.LIFTED)) { hill = h; top = v; } else top = Math.min(top, v);
            float y = hill == null ? 0 : t.lift(hill, s, top, gravity); boolean up = y > Physics.LIFTED;
            if (up && !flying) { used = false; land = s; for (int i = 0; i < 200 && t.lift(hill, land, top, gravity) > (i < 4 ? 0 : Physics.LIFTED); i++) land += 0.01f; land = t.wrap(land); }
            down = up && y < was; was = y; flying = up; if (!up) prey = Rival.NOBODY;
        }
        float lift(Track t, float s, float v, float gravity) { Hill h = t.passed(s); return h == hill || flying ? hill == null ? 0 : t.lift(hill, s, Math.min(top, v), gravity) : t.lift(s, v, gravity); }
    }
    /** How high over the road a rocket flies that came over the top of a hill: it goes straight on, then comes down to the foot. */
    public float shotLift(float s, float travelled) {
        Hill b = hillAt(s); s = wrap(s); if (b == null || s <= b.top || travelled < s - b.top + 0.01f) return 0;
        float u = (s - b.top) / (b.s1 - b.top); return Math.max(0, b.y - sample(s, new float[6])[1]) * (1 - u * u * u);
    }

    /** How far apart (along the floor) the end portal and the start line are. */
    public float portalGap() {
        float[] a = pts.get(0), b = pts.get(pts.size() - 1);
        return (float) Math.hypot(a[0] - b[0], a[2] - b[2]);
    }

    /** The parts of a random track, in board units. */
    static final class Gen {
        static final float CLEAR = 2 * LAY_W + 0.02f;      // closest two pieces of track may come (side by side)
        static final int NEAR = Math.round(0.30f / DS);      // samples this close along the track never count as touching
        final Track t; final java.util.Random r; final float gap;
        final java.util.HashMap<Long, java.util.ArrayList<Integer>> grid = new java.util.HashMap<>();
        int floor = 0, ramps = 0, spirals = 0, pieceN = 0, moons = 0;
        boolean loop, noRamp; int rules = RULES;
        public static float share(Track t) { return fastShare(t); }

        Gen(Track t, java.util.Random r, float gap) { this.t = t; this.r = r; this.gap = gap; }

        static Track make(java.util.Random r, long seed, float sizeX, float gap, boolean noRamp, float W, int rules) {
            int floors = r.nextFloat() < 0.7f ? 3 : 2;
            float[] fy = new float[floors];
            for (int i = 0; i < floors; i++) fy[i] = 0.05f + i * gap;
            float m = LAY_W + 0.05f;
            // the start line sits in the middle of the board: wherever the lap ends, the start portal is never far (AR: no swinging round)
            Track t = new Track("Track " + seed, fy, sizeX * 0.5f - 0.25f, r.nextBoolean() ? W / 2 - LAY_W - 0.06f : W / 2 + LAY_W + 0.06f, 0f, sizeX, seed);
            t.width = W;
            Gen g = new Gen(t, r, gap); g.rules = rules;
            // kinds of track: some close into a loop (no portal), some have no ramp, some cross an asteroid field
            g.loop = r.nextFloat() < 0.45f;
            g.noRamp = noRamp; r.nextFloat(); // (the draw that used to decide it stays, so the rest of the track is unchanged)
            boolean field = r.nextFloat() < 0.45f;
            // small boards get a shorter lap (there is only so much room on them)
            float roomy = Math.min(1f, 0.72f + (sizeX - 1.25f) * 0.5f);
            float target = sizeX * (2.3f + r.nextFloat() * 1.5f) * (floors == 3 ? 1f : 0.85f) * roomy; g.target = target;
            if (g.loop) { target *= 0.7f; g.target = target; } // leave room on the board for the way back to the start
            // a lap of at least about 45 s (the way back of a loop adds the rest)
            target = Math.max(target, MIN_LAP * (g.loop ? 0.92f : 1f) * (rules >= 4 ? lapX(seed) : 1f)); g.target = target;
            t.straight("Start straight", 0, 0.30f + r.nextFloat() * 0.25f);
            g.addGrid(0);
            if (!g.ok(0)) return null;
            java.util.ArrayList<int[]> marks = new java.util.ArrayList<>(); // pts size, segments size
            java.util.ArrayList<float[]> poses = new java.util.ArrayList<>(); // x, y, z, th, floor, ramps, spirals
            int fails = 0, pops = 0;
            while (t.length() < target || (!g.noRamp && g.ramps == 0) || (floors > 1 && g.spirals == 0) || (g.loop && g.floor != 0)) {
                if (t.length() > target * 1.6f) return null;
                int mark = t.pts.size(), segMark = t.segments.size();
                float[] pose = {t.x, t.y, t.z, t.th, g.floor, g.ramps, g.spirals, g.tightLen, g.tight ? 1 : 0};
                g.piece();
                if (g.ok(mark)) { g.addGrid(mark); marks.add(new int[]{mark, segMark}); poses.add(pose); fails = 0; continue; }
                g.undo(mark, segMark, pose);
                if (++fails > 14) {
                    if (marks.isEmpty() || ++pops > 40) return null;
                    int[] mk = marks.remove(marks.size() - 1); float[] ps = poses.remove(poses.size() - 1);
                    g.undo(mk[0], mk[1], ps); fails = 0;
                }
            }
            if (g.loop) {
                if (!g.closeLoop()) return null;
                t.closed = true;
            } else {
                int mark = t.pts.size();
                t.straight("To the portal", g.floor, 0.06f);
                if (!g.ok(mark)) return null;
            }
            if (field) g.placeField();
            // not too twisty: most of the lap must be fast
            if (fastShare(t) < 0.70f) return null;
            return t;
        }

        void undo(int mark, int segMark, float[] pose) {
            while (t.pts.size() > mark) t.pts.remove(t.pts.size() - 1);
            while (t.segments.size() > segMark) t.segments.remove(t.segments.size() - 1);
            t.x = pose[0]; t.y = pose[1]; t.z = pose[2]; t.th = pose[3];
            floor = (int) pose[4]; ramps = (int) pose[5]; spirals = (int) pose[6]; moons = 0; for (Segment g : t.segments) if (g.kind == Kind.ORBIT) moons++; tightLen = pose[7]; tight = pose[8] > 0;
            if (!t.segments.isEmpty()) t.segments.get(t.segments.size() - 1).s1 = t.length();
        }

        float rnd(float a, float b) { return a + r.nextFloat() * (b - a); }
        /** Near the end, the course heads back toward the start, so the end portal is close to the start line (AR: no swinging round). */
        boolean homing; float homeX, homeZ;
        static final float HOME = 0.40f;
        boolean farFromStart(float x0, float z0) { homeX = x0; homeZ = z0; float dx = t.x - x0, dz = t.z - z0; return dx * dx + dz * dz > HOME * HOME; }

        /** Which way to turn: mostly toward the middle of the board (or, at the end, toward the start), so the course stays on it. */
        float sgn() {
            float cx = (homing ? homeX : t.sizeX / 2) - t.x, cz = (homing ? homeZ : t.width / 2) - t.z;
            float left = -(float) Math.sin(t.th) * cx + (float) Math.cos(t.th) * cz;
            float toward = left >= 0 ? 1f : -1f;
            return r.nextFloat() < 0.75f ? toward : -toward;
        }
        int otherFloor() {
            if (loop && floor != 0 && t.length() > target * 0.75f) return r.nextFloat() < 0.7f ? 0 : floor - 1;
            int n = t.floors(); int f = r.nextInt(n - 1); return f >= floor ? f + 1 : f; }
        String nm(String k) { return k + " " + (++pieceN); }

        /** True after a tight piece: the next one is a straight or a sweeper, so there is room to speed up again. */
        boolean tight = false;
        /** Tight pieces may make up at most about a fifth of the lap. */
        float target = 1, tightLen = 0;

        /**
         * Lay one random piece. Most of a track is straights and sweepers you can take at step 3;
         * tight turns, hairpins and spirals are the spice, never two in a row.
         * Small boards get shorter straights and tighter sweepers so they still fit.
         */
        void piece() {
            float u = r.nextFloat();
            boolean canLink = t.floors() > 1;
            // a loop must end on floor 1: late in the lap, head down (a dive, a spiral down, or a ramp down)
            boolean goDown = loop && floor != 0 && t.length() > target * 0.75f;
            if (goDown && r.nextFloat() < 0.6f) u = 0.80f + r.nextFloat() * (noRamp ? 0.10f : 0.20f);
            float k = Math.min(1f, 0.65f + (t.sizeX - 1f) * 0.6f);
            boolean noTight = tight || tightLen > target * 0.18f;
            if (noTight && u >= 0.55f && u < 0.73f) u = r.nextFloat() * 0.55f;
            if (noTight && u >= 0.80f && u < 0.90f) u = 0.95f; // a ramp (or a wide climb) instead of a spiral
            tight = false;
            float len0 = t.length();
            // now and then a Moon pass: the most dangerous piece (never two on one lap, not on small boards)
            if (moons == 0 && !noRamp && t.sizeX >= 1.3f && r.nextFloat() < (rules >= 2 ? 0.05f : 0.022f)) {
                if (canPullUp() && r.nextFloat() < 0.75f) { pullUp(otherFloor()); return; }
                int to = canLink && r.nextFloat() < 0.5f ? otherFloor() : floor;
                int need = r.nextFloat() < 0.6f ? 3 : 2;
                t.straight(nm("Moon run-up"), floor, rnd(0.30f, 0.38f));
                t.orbit(nm("Moon pass"), to, rnd(0.13f, 0.17f), sgn() * rnd(170f, 200f), rules >= 2 ? 3 : need);
                floor = to; moons++;
                t.straight(nm("Landing"), floor, 0.12f);
                return;
            }
            // a long open stretch for the hills
            if (rules >= 4 && r.nextFloat() < 0.20f) { if (r.nextFloat() < 0.6f) t.straight(nm("Hills"), floor, rnd(0.50f, 0.85f)); else t.arc(nm("Hills"), floor, rnd(0.50f, 0.80f), sgn() * rnd(45f, 80f)); return; }
            if (u < 0.25f) t.straight(nm("Straight"), floor, rnd(0.15f, 0.55f * k + 0.05f));
            else if (u < 0.55f) t.arc(nm("Sweeper"), floor, rnd(0.22f, Math.max(0.24f, 0.45f * k)), sgn() * rnd(30f, 110f));
            else if (u < 0.68f) { t.arc(nm("Turn"), floor, rnd(0.11f, 0.16f), sgn() * rnd(60f, 110f)); tight = true; }
            else if (u < 0.73f) { t.arc(nm("Hairpin"), floor, rnd(0.10f, 0.12f), sgn() * rnd(150f, 180f)); tight = true; }
            else if (u < 0.80f) { float a = sgn() * rnd(20f, 40f), rr = rnd(0.22f, 0.28f); t.arc(nm("Chicane"), floor, rr, a); t.arc(nm("Chicane"), floor, rr, -a); }
            else if (u < 0.90f && canLink) {
                int to = otherFloor();
                // the way up is often a Moon pass straight up instead of a spiral (still one Moon a lap at most)
                if (canPullUp() && r.nextFloat() < 0.6f) { pullUp(to); return; }
                if (r.nextFloat() < 0.45f) { link(to); return; }
                t.straight(nm("Into the spiral"), floor, 0.06f);
                t.spiral(nm(to > floor ? "Spiral up" : "Spiral down"), to, rnd(0.11f, 0.14f), sgn() * (Math.abs(to - floor) > 1 ? 540f : 360f));
                floor = to; spirals++; tight = true;
                t.straight(nm("Floor " + (to + 1) + " entry"), floor, 0.08f);
            } else if (noRamp) {
                // no ramps on this track: a wide climb or dive instead (or a sweeper on a one-floor stretch)
                if (canLink) link(otherFloor());
                else t.arc(nm("Sweeper"), floor, rnd(0.22f, Math.max(0.24f, 0.45f * k)), sgn() * rnd(30f, 110f));
            } else {
                // a ramp: a straight run-up, the flight (to another floor or over a gap on this one), a landing straight.
                // Mostly step 3 (fly fast), sometimes step 2, rarely the slow step 1.
                float q = r.nextFloat();
                int need = q < 0.5f ? 3 : q < 0.85f ? 2 : 1;
                int to = canLink && r.nextFloat() < 0.65f ? otherFloor() : floor;
                t.straight(nm("Run-up"), floor, rnd(0.22f, 0.22f + 0.18f * k));
                t.jump(nm(need == 3 ? "Long jump" : "Ramp"), to, rampLength(need) + rnd(0f, 0.02f), rnd(0.03f, 0.06f), need);
                floor = to; ramps++;
                t.straight(nm("Landing"), floor, 0.11f);
            }
            if (tight) tightLen += t.length() - len0;
        }

        /** Room for a Moon pass straight up: a floor above, the lap well under way and not yet heading home. */
        boolean canPullUp() { return rules >= 2 && moons == 0 && !noRamp && t.floors() > floor + 1 && t.length() > 1.6f && !(loop && t.length() > target * 0.7f); }
        void pullUp(int to) {
            to = to > floor ? to : floor + 1;
            t.straight(nm("Moon run-up"), floor, rnd(0.34f, 0.42f));
            t.pullUp(nm("Moon pass"), to, rnd(0.13f, 0.155f), rnd(0.34f, 0.42f), 3);
            floor = to; moons++; spirals++;
            t.straight(nm("Landing"), floor, 0.14f);
        }

        /** A wide climb or dive to floor `to` (a sweeper that rises or falls, not a tight helix). */
        void link(int to) {
            int n = Math.abs(to - floor);
            t.climb(nm(to > floor ? "Climb" : "Dive"), to, rnd(0.24f, 0.34f), sgn() * rnd(110f, 160f) * (n > 1 ? 1.6f : 1f));
            floor = to; spirals++;
            t.straight(nm("Floor " + (to + 1) + " entry"), floor, 0.06f);
        }

        /**
         * Close the lap: come down to floor 1 (a dive or a spiral down), head home,
         * then two arcs that run exactly into the start line (heading and all). Tries a few pieces in between.
         */
        boolean closeLoop() {
            int fails = 0;
            while (floor != 0) {
                int mark = t.pts.size(), segMark = t.segments.size();
                float[] pose = {t.x, t.y, t.z, t.th, floor, ramps, spirals, tightLen, tight ? 1 : 0};
                if (r.nextBoolean()) link(0);
                else { t.straight(nm("Into the spiral"), floor, 0.06f);
                    t.spiral(nm("Spiral down"), 0, rnd(0.11f, 0.14f), sgn() * (floor > 1 ? 540f : 360f)); floor = 0; spirals++;
                    t.straight(nm("Floor 1 entry"), 0, 0.08f); }
                if (ok(mark)) { addGrid(mark); break; }
                undo(mark, segMark, pose);
                if (++fails > 30) return false;
                if (fails % 5 == 0) floorPiece(); // no room to come down here: move on a bit and try again
            }
            homing = true; float[] p0 = t.pts.get(0); homeX = p0[0] - 0.30f; homeZ = p0[2];
            closing = true;
            for (int tries = 0; tries < 24; tries++) {
                int mark = t.pts.size(), segMark = t.segments.size();
                float[] pose = {t.x, t.y, t.z, t.th, floor, ramps, spirals, tightLen, tight ? 1 : 0};
                if (join(p0, mark, segMark, pose)) return true;
                undo(mark, segMark, pose);
                // not reachable from here: one more homeward piece on this floor, then try again
                floorPiece();
            }
            return false;
        }
        /** One more straight or sweeper on this floor (turning mostly toward home), kept only if it fits. */
        void floorPiece() {
            for (int f = 0; f < 12; f++) {
                int m2 = t.pts.size(), s2 = t.segments.size();
                float[] p2 = {t.x, t.y, t.z, t.th, floor, ramps, spirals, tightLen, tight ? 1 : 0};
                if (r.nextFloat() < 0.4f) t.straight(nm("Straight"), floor, rnd(0.10f, 0.30f));
                else t.arc(nm("Sweeper"), floor, rnd(0.16f, 0.30f), sgn() * rnd(30f, 120f));
                if (ok(m2)) { addGrid(m2); return; }
                undo(m2, s2, p2);
            }
        }
        boolean closing;

        /**
         * Turn, straight, turn (the shortest such route that fits) from here into point p0 at heading 0, the start line.
         * Tries a few bend sizes, both ways round each bend. Keeps it (true) or leaves the track as it was (false).
         */
        boolean join(float[] p0, int mark, int segMark, float[] pose) {
            java.util.ArrayList<double[]> c = new java.util.ArrayList<>(); // turn1, straight, turn2, radius, total
            for (double R : new double[]{0.16, 0.20, 0.26}) for (int s1 = -1; s1 <= 1; s1 += 2) for (int s2 = -1; s2 <= 1; s2 += 2) {
                double c1x = t.x - s1 * R * Math.sin(t.th), c1z = t.z + s1 * R * Math.cos(t.th);
                double c2x = p0[0] - s2 * R * Math.sin(0), c2z = p0[2] + s2 * R * Math.cos(0);
                double vx = c2x - c1x, vz = c2z - c1z, D = Math.hypot(vx, vz), psi = Math.atan2(vz, vx), phi, L;
                if (s1 == s2) { phi = psi; L = D; }
                else { if (D < 2 * R + 1e-6) continue; phi = psi + Math.asin(2 * s1 * R / D); L = Math.sqrt(D * D - 4 * R * R); }
                double t1 = turn(phi - t.th, s1), t2 = turn(0 - phi, s2);
                if (Math.abs(t1) > Math.toRadians(300) || Math.abs(t2) > Math.toRadians(300)) continue;
                c.add(new double[]{t1, L, t2, R, Math.abs(t1) * R + L + Math.abs(t2) * R});
            }
            c.sort((u, v) -> Double.compare(u[4], v[4]));
            for (double[] k : c) {
                if (Math.abs(k[0]) > 1e-3) t.bend(nm("Home bend"), 0, (float) (Math.abs(k[0]) * k[3]), (float) k[0]);
                if (k[1] > DS) t.straight(nm("Home straight"), 0, (float) k[1]);
                if (Math.abs(k[2]) > 1e-3) t.bend(nm("Into the start"), 0, (float) (Math.abs(k[2]) * k[3]), (float) k[2]);
                float[] last = t.pts.get(t.pts.size() - 1);
                boolean near = Math.hypot(last[0] - p0[0], last[2] - p0[2]) < 0.02;
                if (near && ok(mark)) { last[0] = p0[0]; last[1] = p0[1]; last[2] = p0[2]; return true; }
                undo(mark, segMark, pose);
            }
            return false;
        }
        /** An angle turned the given way round (+1 left, -1 right), 0 to just under a full turn. */
        static double turn(double a, int dir) {
            double tp = 2 * Math.PI, x = ((a % tp) + tp) % tp;
            if (dir < 0) x = x == 0 ? 0 : x - tp;
            return x;
        }
        /** The arc leaving (x, z) along (tx, tz) that passes through (bx, bz): {turn angle, length}. */
        static double[] arcTo(double x, double z, double tx, double tz, double bx, double bz) {
            double cx = bx - x, cz = bz - z, c2 = cx * cx + cz * cz;
            double cross = tx * cz - tz * cx, dot = tx * cx + tz * cz;
            double ang = 2 * Math.atan2(cross, dot);
            double len = Math.abs(ang) < 1e-4 ? Math.sqrt(c2) : Math.abs(ang) * Math.sqrt(c2) / (2 * Math.abs(Math.sin(ang / 2)));
            return new double[]{ang, len};
        }

        /** An asteroid field over one long fast stretch of floor (scenery only). */
        void placeField() {
            Segment best = null; float bestL = 0;
            for (Segment g : t.segments) {
                if (g.kind != Kind.FLOOR || g.s0 < 0.6f) continue;
                float L = g.s1 - g.s0; if (L > bestL) { bestL = L; best = g; }
            }
            if (best == null || bestL < 0.18f) return;
            float mid = (best.s0 + best.s1) / 2, half = Math.max(0.25f, bestL / 2 + 0.10f);
            t.fieldS0 = Math.max(0.4f, mid - half); t.fieldS1 = Math.min(t.length() - 0.1f, mid + half);
        }

        /** How much of the track (middle lane) can be driven at step 3 without skidding. */
        static float fastShare(Track t) {
            int all = 0, fast = 0;
            for (float s = 0; s < t.length(); s += 0.01f) { all++; if (t.safeSpeed(s, 0, 1) >= Physics.STEP_V[2]) fast++; }
            return all == 0 ? 0 : fast / (float) all;
        }

        long key(int cx, int cz) { return ((long) cx << 32) ^ (cz & 0xffffffffL); }
        static final int EVERY = 4; // checking every 3rd sample (1.2 cm apart, the gap allowed is 17 cm) is plenty
        void addGrid(int from) {
            for (int i = from; i < t.pts.size(); i += EVERY) {
                float[] p = t.pts.get(i);
                long k = key((int) Math.floor(p[0] / CLEAR), (int) Math.floor(p[2] / CLEAR));
                grid.computeIfAbsent(k, q -> new java.util.ArrayList<>()).add(i);
            }
        }

        /** The new points from `from` on stay on the board and keep clear of the track laid before. */
        boolean ok(int from) {
            // a Moon laid by these new points must keep clear of the track laid before it, too
            int fromSeg = from < t.pts.size() ? (int) t.pts.get(from)[5] : t.segments.size();
            for (int si = fromSeg; si < t.segments.size(); si++) {
                Segment mg = t.segments.get(si);
                if (mg.kind != Kind.ORBIT) continue;
                float lim = mg.mr + LAY_W + 0.02f;
                for (int i = 0; i < from; i += 2) {
                    float[] q = t.pts.get(i); if (Math.abs((int) q[5] - si) <= 1) continue;
                    float dx = q[0] - mg.mx, dy = q[1] - mg.my, dz = q[2] - mg.mz;
                    if (dx * dx + dy * dy + dz * dz < lim * lim) return false;
                }
            }
            float m = LAY_W + 0.03f;
            for (int i = from; i < t.pts.size(); i += (i + EVERY < t.pts.size() ? EVERY : 1)) {
                float[] p = t.pts.get(i);
                if (p[0] < m || p[0] > t.sizeX - m || p[2] < m || p[2] > t.width - m) return false;
                boolean air = t.segments.get((int) p[5]).air();
                // a Moon must keep clear of every other piece of track (and every new piece clear of a Moon)
                for (Segment mg : t.segments) {
                    if (mg.kind != Kind.ORBIT) continue;
                    int si = t.segments.indexOf(mg), pi = (int) p[5];
                    if (Math.abs(pi - si) <= 1) continue;
                    float ddx = p[0] - mg.mx, ddy = p[1] - mg.my, ddz = p[2] - mg.mz, lim = mg.mr + LAY_W + 0.02f;
                    if (ddx * ddx + ddy * ddy + ddz * ddz < lim * lim) return false;
                }
                int cx = (int) Math.floor(p[0] / CLEAR), cz = (int) Math.floor(p[2] / CLEAR);
                for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
                    java.util.ArrayList<Integer> l = grid.get(key(cx + a, cz + b));
                    if (l == null) continue;
                    for (int j : l) {
                        if (j >= t.pts.size() || j > i - NEAR) continue;
                        if (closing && j < NEAR && i > t.pts.size() - NEAR * 2) continue; // the loop runs back into its own start
                        float[] q = t.pts.get(j);
                        float dy = Math.abs(p[1] - q[1]);
                        // a flight may pass over other track, but not through it
                        float needY = air ? 0.03f : gap * 0.6f;
                        if (dy >= needY) continue;
                        float dx = p[0] - q[0], dz = p[2] - q[2];
                        if (dx * dx + dz * dz < CLEAR * CLEAR) return false;
                    }
                }
            }
            return true;
        }
    }

    // ---------- reading the track ----------
    private float[] sample(float s, float[] out) {
        float L = length();
        s = ((s % L) + L) % L;
        float f = s / ds; int i = (int) f; if (i >= pts.size() - 1) i = pts.size() - 2;
        float u = f - i; float[] a = pts.get(i), b = pts.get(i + 1);
        if (i == joint) { if (u < 0.5f) b = a; else a = b; }   // through the portal: on this side of it or on the other, never between
        for (int k = 0; k < 5; k++) out[k] = a[k] + (b[k] - a[k]) * u;
        out[5] = a[5];
        return out;
    }

    public float wrap(float s) { float L = length(); return ((s % L) + L) % L; }

    /** Position for distance s and side offset: x, y, z, heading (radians), slope (dy/ds). */
    public float[] pose(float s, float off) {
        float[] p = sample(s, new float[6]);
        float th = p[3];
        float[] q = sample(s + ds, new float[6]);
        float slope = portalWithin(s, ds) ? 0 : (q[1] - p[1]) / ds;
        Segment g = segments.get((int) p[5]);
        if (g.vertical) {   // the lanes roll over together: side by side all the way, the other way up at the top
            float[] a = roll(s); float k = off * (float) Math.cos(a[1]), u = -off * (float) Math.sin(a[1]), f = -u * (float) Math.sin(a[0]);
            float cx = (float) Math.cos(g.th0), cz = (float) Math.sin(g.th0);
            return new float[]{p[0] - cz * k + cx * f, p[1] + u * (float) Math.cos(a[0]), p[2] + cx * k + cz * f, th, Math.max(-1f, Math.min(1f, slope))};
        }
        return new float[]{p[0] - (float) Math.sin(th) * off, p[1], p[2] + (float) Math.cos(th) * off, th, slope};
    }

    /** In a Moon pass straight up: how far the nose has pulled up and the roll at s (radians). */
    private float[] roll(float s) {
        float f = wrap(s) / ds; int i = Math.min((int) f, pts.size() - 2); float u = f - i; float[] a = pts.get(i), b = pts.get(i + 1);
        if (a.length < 8) return b.length < 8 ? new float[]{0, 0} : new float[]{b[6] * u, b[7] * u};
        if (b.length < 8) return new float[]{a[6], a[7]};
        return new float[]{a[6] + (b[6] - a[6]) * u, a[7] + (b[7] - a[7]) * u};
    }
    /** How a ship sits at s: heading, nose up, roll (radians). Only a Moon pass straight up differs from pose()'s heading and slope. */
    public float[] attitude(float s) {
        Segment g = segmentAt(s);
        if (g.vertical) { float[] a = roll(s); return new float[]{g.th0, a[0], a[1]}; }
        float[] q = pose(s, 0); return new float[]{q[3], (float) Math.atan(q[4]), 0};
    }

    /** Which way is up for a ship at s (straight up everywhere but in a Moon pass straight up). */
    public float[] up(float s) {
        Segment g = segmentAt(s); if (!g.vertical) return new float[]{0, 1, 0};
        float[] a = roll(s); float c = (float) Math.cos(a[1]), n = (float) Math.sin(a[1]), f = -(float) Math.sin(a[0]) * c;
        float cx = (float) Math.cos(g.th0), cz = (float) Math.sin(g.th0);
        return new float[]{f * cx - n * cz, c * (float) Math.cos(a[0]), f * cz + n * cx};
    }

    /** Signed curvature at s (1/radius, positive = turning left). */
    public float kappa(float s) { return sample(s, new float[6])[4]; }

    public Segment segmentAt(float s) {
        float[] p = sample(s, new float[6]); return segments.get((int) p[5]);
    }

    public Segment segment(String name) {
        for (Segment g : segments) if (g.name.equals(name)) return g;
        throw new IllegalArgumentException("no segment " + name);
    }

    /** The floor the track is on at s, or -1 on a link (spiral or jump). */
    public int floorAt(float s) { return segmentAt(s).floor; }

    /** For drawing: which floor a link belongs to (the lower floor it leaves from). */
    public int drawFloorAt(float s) {
        Segment g = segmentAt(s);
        if (g.floor >= 0) return g.floor;
        int i = segments.indexOf(g);
        return i > 0 ? segments.get(i - 1).floor : 0;
    }

    /** Centre-line points between s0 and s1, every `every` samples: x, y, z, theta. */
    public List<float[]> points(float s0, float s1, int every) {
        List<float[]> out = new ArrayList<>();
        int i0 = Math.max(0, Math.round(s0 / ds)), i1 = Math.min(pts.size() - 1, Math.round(s1 / ds));
        for (int i = i0; i <= i1; i += every) out.add(pts.get(i).clone());
        if ((i1 - i0) % every != 0) out.add(pts.get(i1).clone());
        return out;
    }

    /** Bounds of a floor's track (x0, z0, x1, z1), centre line plus the rails. */
    public float[] floorBounds(int floor) {
        float x0 = 99, z0 = 99, x1 = -99, z1 = -99;
        for (float[] p : pts) {
            Segment g = segments.get((int) p[5]);
            if (g.floor != floor) continue;
            x0 = Math.min(x0, p[0]); x1 = Math.max(x1, p[0]); z0 = Math.min(z0, p[2]); z1 = Math.max(z1, p[2]);
        }
        float m = HALF_W + 0.03f;
        return new float[]{x0 - m, z0 - m, x1 + m, z1 + m};
    }

    /** The fastest a ship can take this spot without spinning out, in board units per second. */
    public float safeSpeed(float s, float off, float grip) {
        float k = kappa(s);
        if (Math.abs(k) < 1e-4f) return Float.MAX_VALUE;
        float r = 1f / Math.abs(k) - off * Math.signum(k);
        return (float) Math.sqrt(latAcc * grip * Math.max(r, 0.02f * grown));
    }

    public static float laneOffset(int lane) { return (lane - (LANES - 1) / 2f) * LANE_W; }
}
