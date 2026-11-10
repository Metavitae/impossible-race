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
        Segment(String name, Kind kind, int floor) { this.name = name; this.kind = kind; this.floor = floor; }
        public float at(float f) { return s0 + (s1 - s0) * f; }
    }

    // samples every DS along the centre line
    private final List<float[]> pts = new ArrayList<>(); // x, y, z, theta, kappa, segIndex
    public final List<Segment> segments = new ArrayList<>();
    public final float[] floorY;
    public final String name;
    private float x, y, z, th;

    private Track(String name, float[] floorY, float x0, float z0, float th0) {
        this.name = name; this.floorY = floorY; x = x0; z = z0; th = th0; y = floorY[0];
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

    /** A jump pad: a straight flight up (or down) to floor `to`, over a gap with no rails. */
    private Track jump(String name, int to, float len, float peak) {
        Segment s = seg(name, Kind.JUMP, -1);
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
         .jump("Jump pad", 2, 0.12f, 0.05f)
         .arc("Turn 6", 2, 0.08f, 90)
         .straight("Top straight", 2, 0.12f)
         .arc("Turn 7", 2, 0.08f, 90)
         .straight("To the portal", 2, 0.05f);
        return t;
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
        float x0 = 9, z0 = 9, x1 = -9, z1 = -9;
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
