package com.metavitae.impossiblerace.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * A floating track in board units: the board is a 1 x 1 square (x and z from 0 to 1), y is up.
 * The course is drawn like a turtle (straight, arc, spiral, jump) and closed by a PORTAL:
 * the end of the track (s = length) leads back to the start (s = 0), which is also the finish line.
 * Lanes: 3, side by side; offset > 0 is the left side of the direction of travel.
 */
public final class Track {
    public static final int LANES = 3;
    public static final float LANE_W = 0.045f;
    /** Half the width between the side rails. */
    public static final float HALF_W = LANE_W * 1.5f + 0.008f;
    public static final float DS = 0.004f;

    public enum Kind { FLOOR, SPIRAL, JUMP }

    public static final class Segment {
        public final String name; public final Kind kind; public final int floor; // floor -1 = link between floors
        public float s0, s1;
        /** A ramp's speed window: the step (1 to 3) the ship must be on when it takes off. 0 = not a ramp. */
        public int need;
        Segment(String name, Kind kind, int floor) { this.name = name; this.kind = kind; this.floor = floor; }
        public float at(float f) { return s0 + (s1 - s0) * f; }
    }

    // samples every DS along the centre line
    private final List<float[]> pts = new ArrayList<>(); // x, y, z, theta, kappa, segIndex
    public final List<Segment> segments = new ArrayList<>();
    public final float[] floorY;
    public final String name;
    /** The board is sizeX long (x) and 1 wide (z). The first track is 1 x 1. */
    public final float sizeX;
    /** The number this track was made from (0 = the hand-made first track). */
    public final long seed;
    private float x, y, z, th;

    private Track(String name, float[] floorY, float x0, float z0, float th0) { this(name, floorY, x0, z0, th0, 1f, 0); }

    private Track(String name, float[] floorY, float x0, float z0, float th0, float sizeX, long seed) {
        this.name = name; this.floorY = floorY; x = x0; z = z0; th = th0; y = floorY[0]; this.sizeX = sizeX; this.seed = seed;
        pts.add(new float[]{x, y, z, th, 0, 0});
    }

    public float length() { return (pts.size() - 1) * DS; }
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
        return t;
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
        return t;
    }

    // ---------- random tracks ----------
    /** How long a ramp flight is for each step (a faster step flies further). */
    public static float rampLength(int need) { return need == 1 ? 0.10f : need == 2 ? 0.15f : 0.21f; }

    /**
     * A random track from a number: the same number always makes the same track.
     * sizeX = how long the board is (its width is 1), floorGap = height between floors (board units).
     * The course is laid piece by piece (straights, sweeping curves, tight turns, hairpins, chicanes,
     * spirals between floors, ramps); a piece that would leave the board or touch the track already laid
     * is taken back and another is tried. The end leads through the portal back to the start.
     */
    public static Track generate(long seed, float sizeX, float floorGap) {
        // make up to 3 tracks and keep the one whose end portal is closest to the start line
        // (AR: the player should not have to swing round to the far side); stop early when one ends close
        Track best = null; float bestD = 99; int found = 0;
        for (int attempt = 0; attempt < 240 && found < 3; attempt++) {
            Track t = Gen.make(new java.util.Random(seed * 7919L + attempt * 104729L), seed, sizeX, floorGap);
            if (t == null) continue;
            found++;
            float d = t.portalGap();
            if (d < bestD) { best = t; bestD = d; }
            if (d <= Gen.HOME) break;
        }
        return best != null ? best : first();
    }

    /** How far apart (along the floor) the end portal and the start line are. */
    public float portalGap() {
        float[] a = pts.get(0), b = pts.get(pts.size() - 1);
        return (float) Math.hypot(a[0] - b[0], a[2] - b[2]);
    }

    /** The parts of a random track, in board units. */
    static final class Gen {
        static final float CLEAR = 2 * HALF_W + 0.02f;      // closest two pieces of track may come (side by side)
        static final int NEAR = Math.round(0.30f / DS);      // samples this close along the track never count as touching
        final Track t; final java.util.Random r; final float gap;
        final java.util.HashMap<Long, java.util.ArrayList<Integer>> grid = new java.util.HashMap<>();
        int floor = 0, ramps = 0, spirals = 0, pieceN = 0;
        public static float share(Track t) { return fastShare(t); }

        Gen(Track t, java.util.Random r, float gap) { this.t = t; this.r = r; this.gap = gap; }

        static Track make(java.util.Random r, long seed, float sizeX, float gap) {
            int floors = r.nextFloat() < 0.7f ? 3 : 2;
            float[] fy = new float[floors];
            for (int i = 0; i < floors; i++) fy[i] = 0.05f + i * gap;
            float m = HALF_W + 0.05f;
            // the start line sits in the middle of the board: wherever the lap ends, the start portal is never far (AR: no swinging round)
            Track t = new Track("Track " + seed, fy, sizeX * 0.5f - 0.25f, r.nextBoolean() ? 0.5f - Track.HALF_W - 0.06f : 0.5f + Track.HALF_W + 0.06f, 0f, sizeX, seed);
            Gen g = new Gen(t, r, gap);
            // small boards get a shorter lap (there is only so much room on them)
            float roomy = Math.min(1f, 0.72f + (sizeX - 1.25f) * 0.5f);
            float target = sizeX * (2.3f + r.nextFloat() * 1.5f) * (floors == 3 ? 1f : 0.85f) * roomy; g.target = target;
            t.straight("Start straight", 0, 0.30f + r.nextFloat() * 0.25f);
            g.addGrid(0);
            if (!g.ok(0)) return null;
            java.util.ArrayList<int[]> marks = new java.util.ArrayList<>(); // pts size, segments size
            java.util.ArrayList<float[]> poses = new java.util.ArrayList<>(); // x, y, z, th, floor, ramps, spirals
            int fails = 0, pops = 0;
            while (t.length() < target || g.ramps == 0 || (floors > 1 && g.spirals == 0)) {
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
            int mark = t.pts.size();
            t.straight("To the portal", g.floor, 0.06f);
            if (!g.ok(mark)) return null;
            // not too twisty: most of the lap must be fast
            if (fastShare(t) < 0.70f) return null;
            return t;
        }

        void undo(int mark, int segMark, float[] pose) {
            while (t.pts.size() > mark) t.pts.remove(t.pts.size() - 1);
            while (t.segments.size() > segMark) t.segments.remove(t.segments.size() - 1);
            t.x = pose[0]; t.y = pose[1]; t.z = pose[2]; t.th = pose[3];
            floor = (int) pose[4]; ramps = (int) pose[5]; spirals = (int) pose[6]; tightLen = pose[7]; tight = pose[8] > 0;
            if (!t.segments.isEmpty()) t.segments.get(t.segments.size() - 1).s1 = t.length();
        }

        float rnd(float a, float b) { return a + r.nextFloat() * (b - a); }
        /** Near the end, the course heads back toward the start, so the end portal is close to the start line (AR: no swinging round). */
        boolean homing; float homeX, homeZ;
        static final float HOME = 0.40f;
        boolean farFromStart(float x0, float z0) { homeX = x0; homeZ = z0; float dx = t.x - x0, dz = t.z - z0; return dx * dx + dz * dz > HOME * HOME; }

        /** Which way to turn: mostly toward the middle of the board (or, at the end, toward the start), so the course stays on it. */
        float sgn() {
            float cx = (homing ? homeX : t.sizeX / 2) - t.x, cz = (homing ? homeZ : 0.5f) - t.z;
            float left = -(float) Math.sin(t.th) * cx + (float) Math.cos(t.th) * cz;
            float toward = left >= 0 ? 1f : -1f;
            return r.nextFloat() < 0.75f ? toward : -toward;
        }
        int otherFloor() { int n = t.floors(); int f = r.nextInt(n - 1); return f >= floor ? f + 1 : f; }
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
            float k = Math.min(1f, 0.65f + (t.sizeX - 1f) * 0.6f);
            boolean noTight = tight || tightLen > target * 0.18f;
            if (noTight && u >= 0.55f && u < 0.73f) u = r.nextFloat() * 0.55f;
            if (noTight && u >= 0.80f && u < 0.90f) u = 0.95f; // a ramp instead of a spiral
            tight = false;
            float len0 = t.length();
            if (u < 0.25f) t.straight(nm("Straight"), floor, rnd(0.15f, 0.55f * k + 0.05f));
            else if (u < 0.55f) t.arc(nm("Sweeper"), floor, rnd(0.22f, Math.max(0.24f, 0.45f * k)), sgn() * rnd(30f, 110f));
            else if (u < 0.68f) { t.arc(nm("Turn"), floor, rnd(0.11f, 0.16f), sgn() * rnd(60f, 110f)); tight = true; }
            else if (u < 0.73f) { t.arc(nm("Hairpin"), floor, rnd(0.10f, 0.12f), sgn() * rnd(150f, 180f)); tight = true; }
            else if (u < 0.80f) { float a = sgn() * rnd(20f, 40f), rr = rnd(0.22f, 0.28f); t.arc(nm("Chicane"), floor, rr, a); t.arc(nm("Chicane"), floor, rr, -a); }
            else if (u < 0.90f && canLink) {
                int to = otherFloor();
                t.straight(nm("Into the spiral"), floor, 0.06f);
                t.spiral(nm(to > floor ? "Spiral up" : "Spiral down"), to, rnd(0.11f, 0.14f), sgn() * (Math.abs(to - floor) > 1 ? 540f : 360f));
                floor = to; spirals++; tight = true;
                t.straight(nm("Floor " + (to + 1) + " entry"), floor, 0.08f);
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
            float m = HALF_W + 0.03f;
            for (int i = from; i < t.pts.size(); i += (i + EVERY < t.pts.size() ? EVERY : 1)) {
                float[] p = t.pts.get(i);
                if (p[0] < m || p[0] > t.sizeX - m || p[2] < m || p[2] > 1 - m) return false;
                boolean air = t.segments.get((int) p[5]).kind == Kind.JUMP;
                int cx = (int) Math.floor(p[0] / CLEAR), cz = (int) Math.floor(p[2] / CLEAR);
                for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
                    java.util.ArrayList<Integer> l = grid.get(key(cx + a, cz + b));
                    if (l == null) continue;
                    for (int j : l) {
                        if (j >= t.pts.size() || j > i - NEAR) continue;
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
        float f = s / DS; int i = (int) f; if (i >= pts.size() - 1) i = pts.size() - 2;
        float u = f - i; float[] a = pts.get(i), b = pts.get(i + 1);
        for (int k = 0; k < 5; k++) out[k] = a[k] + (b[k] - a[k]) * u;
        out[5] = a[5];
        return out;
    }

    public float wrap(float s) { float L = length(); return ((s % L) + L) % L; }

    /** Position for distance s and side offset: x, y, z, heading (radians), slope (dy/ds). */
    public float[] pose(float s, float off) {
        float[] p = sample(s, new float[6]);
        float th = p[3];
        float[] q = sample(s + DS, new float[6]);
        float slope = (q[1] - p[1]) / DS;
        return new float[]{p[0] - (float) Math.sin(th) * off, p[1], p[2] + (float) Math.cos(th) * off, th, slope};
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
        int i0 = Math.max(0, Math.round(s0 / DS)), i1 = Math.min(pts.size() - 1, Math.round(s1 / DS));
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
        return (float) Math.sqrt(Physics.LAT_ACC * grip * Math.max(r, 0.02f));
    }

    public static float laneOffset(int lane) { return (lane - 1) * LANE_W; }
}
