package com.metavitae.impossiblerace.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A planet's ground: where its twists sit on the track, and what they do to the ship.
 * Made from the track and the planet (always the same for the same pair). Every zone is drawn by the app,
 * so nothing acts on the ship that the player can't see coming.
 */
public final class Terrain {
    public static final class Zone {
        public final Cosmos.Twist kind;
        /** Where along the track (s0..s1; a gate or gust line has s0 == s1). */
        public final float s0, s1;
        /** The lane it sits on (0..2), or -1 for the whole width. */
        public final int lane;
        /** Pull and gust: +1 pushes to the ship's left, -1 to its right. */
        public final int dir;
        /** Gusts and heat: the cycle length (s) and where in it this zone starts. */
        public final float period, phase;
        /** True for a Sun's signature force (a bit gentler than a planet's own twist). */
        public final boolean signature;
        public int lastPass = -1; public float clock = -1;
        Zone(Cosmos.Twist kind, float s0, float s1, int lane, int dir, float period, float phase, boolean signature) {
            this.kind = kind; this.s0 = s0; this.s1 = s1; this.lane = lane; this.dir = dir; this.period = period; this.phase = phase; this.signature = signature;
        }
        public boolean covers(Track t, float s) {
            if (s1 <= s0) return false;
            float a = t.wrap(s - s0);
            return a <= (s1 - s0);
        }
    }

    public static final Terrain NONE = new Terrain(null, new ArrayList<Zone>());

    public final Cosmos.Planet planet;
    /** The Sun overhead (also for a free track, which gets only the Sun's signature force). */
    public final Cosmos.Sun sun;
    public final List<Zone> zones;
    /** Eclipse timing (only on eclipse planets): every ECLIPSE_PERIOD s, announced ECLIPSE_WARN s before, lasting ECLIPSE_T s. */
    public final boolean eclipses;

    private Terrain(Cosmos.Planet planet, List<Zone> zones) { this(planet, planet == null ? null : planet.sun, zones); }
    private Terrain(Cosmos.Planet planet, Cosmos.Sun sun, List<Zone> zones) {
        this.planet = planet; this.sun = sun; this.zones = zones;
        boolean e = false; for (Zone z : zones) e |= z.kind == Cosmos.Twist.ECLIPSE;
        eclipses = e;
    }

    // ---- feel numbers ----
    public static final float PULL_PERIOD = 1.3f, PULL_PERIOD_SIGNATURE = 2.2f, PULL_FIRST = 0.2f;
    public static final float ICE_GRIP = 0.72f, ICE_BRAKE = 0.45f;
    public static final float GLUE_ZONE_X = 0.6f;
    public static final float GUST_PERIOD = 3.2f, GUST_T = 0.55f, GUST_WARN = 1.7f;
    public static final float HEAT_PERIOD = 4.0f, HEAT_WARN = 2.0f, HEAT_T = 0.7f, HEAT_SLOW = 0.72f;
    public static final float RING_BOOST_T = 0.7f;
    public static final float ECLIPSE_PERIOD = 30f, ECLIPSE_FIRST = 14f, ECLIPSE_WARN = 4.2f, ECLIPSE_T = 11f, ECLIPSE_GRIP = 0.85f;
    /** No twist this close after the start line (the portal and the run-up stay clean). */
    static final float CLEAN_START = 0.35f;

    /** The ground for a planet on a track: its own twist (2 to 4 places) plus its Sun's signature force (1 to 2 places). */
    public static Terrain make(Track t, Cosmos.Planet p) {
        List<Zone> zs = new ArrayList<>();
        if (p == null) return new Terrain(null, zs);
        Random r = new Random(p.seed * 7919L + t.seed);
        int h = p.sun.harshness;
        List<float[]> free = freeStretches(t);
        // THE RING ROAD (founder, Nov 23): a ringed planet sits beside the track's longest straight and its ring lies along
        // it: on step 2 or 3 the ring carries the ship (a warp push). On a Rings planet it replaces the small rings.
        boolean road = false;
        if (p.rings) {
            float[] st = longestStraight(offHills(t, free));   // flat road only: a ship flying off a hill would miss the ring
            if (st != null) { final float a = st[0], b = st[1]; free.removeIf(c -> c[0] < b && c[1] > a); float mid = (st[0] + st[1]) / 2, half = Math.min(0.3f, (st[1] - st[0]) * 0.3f); zs.add(new Zone(Cosmos.Twist.RINGS, mid - half, mid + half, -1, 1, 0, 0, false)); road = true; }
        }
        if (!(road && p.twist == Cosmos.Twist.RINGS)) add(zs, t, r, free, p.twist, 1 + h, false);
        if (p.sun.signature != p.twist && onTrack(p.sun)) add(zs, t, r, free, p.sun.signature, h >= 3 ? 2 : 1, true);
        return new Terrain(p, zs);
    }

    /** Suns 2 to 5 work on the whole race now (Climate), so they no longer add places of their own: one thing per Sun (founder, Dec 23). */
    static boolean onTrack(Cosmos.Sun s) { return s.index == Climate.CALM || s.index == Climate.DARK; }

    /** A free (random) track under a Sun: only the Sun's signature force, 1 to 2 places. */
    public static Terrain make(Track t, Cosmos.Sun sun) {
        List<Zone> zs = new ArrayList<>();
        if (sun == null) return new Terrain(null, null, zs);
        Random r = new Random(sun.index * 104729L + t.seed);
        if (onTrack(sun)) add(zs, t, r, freeStretches(t), sun.signature, sun.harshness >= 3 ? 2 : 1, true);
        return new Terrain(null, sun, zs);
    }

    /** The longest straight free stretch (or the longest free stretch when there is no straight), null when none. */
    /** The same stretches without the hills, and without the road a fast ship still flies over after one. (No hills: the very same list.) */
    static List<float[]> offHills(Track t, List<float[]> free) {
        if (t.hills.isEmpty()) return free;
        List<float[]> out = new ArrayList<>();
        for (float[] c : free) { float a = c[0];
            for (Track.Hill h : t.hills) { if (h.s1 + HILL_CLEAR <= a || h.s0 >= c[1]) continue; if (h.s0 - a > 0.15f) out.add(new float[]{a, h.s0, c[2]}); a = Math.max(a, h.s1 + HILL_CLEAR); }
            if (c[1] - a > 0.15f) out.add(new float[]{a, c[1], c[2]}); }
        return out;
    }
    static final float HILL_CLEAR = 0.20f;
    static float[] longestStraight(List<float[]> free) {
        float[] best = null;
        for (float[] c : free) if (c[2] == 1 && (best == null || c[1] - c[0] > best[1] - best[0])) best = c;
        if (best == null) for (float[] c : free) if (best == null || c[1] - c[0] > best[1] - best[0]) best = c;
        return best != null && best[1] - best[0] >= 0.15f ? best : null;
    }
    /** The ring road on this track (a ringed planet), or null. */
    public Zone road() { for (Zone z : zones) if (z.kind == Cosmos.Twist.RINGS && z.lane < 0) return z; return null; }
    /** How long the ring's push lasts after the ship leaves it. */
    public static final float ROAD_PUSH_T = 0.15f;

    /** Stretches of flat floor (not ramps, not spirals, not the run-up before a ramp, not the start). {s0, s1, straight?1:0} */
    static List<float[]> freeStretches(Track t) {
        List<float[]> out = new ArrayList<>();
        for (Track.Segment g : t.segments) {
            if (g.kind != Track.Kind.FLOOR) continue;
            float a = Math.max(g.s0, CLEAN_START), b = g.s1;
            // keep the ramp's own run-up clean (the speed window needs a clear head)
            for (Track.Segment j : t.segments) if (j.air() && j.s0 > a) {
                float m = j.kind == Track.Kind.ORBIT ? Physics.MOON_CLEAN : 0.30f;
                if (j.s0 - m < b) b = Math.min(b, j.s0 - m);
            }
            if (b > t.length() - 0.12f) b = t.length() - 0.12f;
            // clean road on both sides of a portal along the lap, and under the grid
            if (t.portalAway()) { float in = t.portalIn(); if (a < in) b = Math.min(b, in - 0.12f); else a = Math.max(a, t.portalOut() + CLEAN_START); b = Math.min(b, t.length() - 0.30f); }
            if (b - a < 0.12f) continue;
            boolean straight = Math.abs(t.kappa((a + b) / 2)) < 1e-3f;
            out.add(new float[]{a, b, straight ? 1 : 0});
        }
        return out;
    }

    private static void add(List<Zone> zs, Track t, Random r, List<float[]> free, Cosmos.Twist k, int n, boolean sig) {
        if (k == Cosmos.Twist.NONE || free.isEmpty()) return;
        if (k == Cosmos.Twist.ECLIPSE) { zs.add(new Zone(k, 0, 0, -1, 0, ECLIPSE_PERIOD, 0, sig)); return; }
        List<float[]> pool = new ArrayList<>(free);
        for (int i = 0; i < n && !pool.isEmpty(); i++) {
            // ice likes corners, pull and gusts like straights; others anywhere
            float[] st = null;
            for (int tries = 0; tries < 6 && st == null; tries++) {
                float[] c = pool.get(r.nextInt(pool.size()));
                boolean wantStraight = k == Cosmos.Twist.PULL || k == Cosmos.Twist.GUST;
                boolean wantCorner = k == Cosmos.Twist.ICE;
                if ((wantStraight && c[2] == 0) || (wantCorner && c[2] == 1)) { if (tries < 5) continue; }
                st = c;
            }
            pool.remove(st);
            float len = st[1] - st[0];
            float s0, s1; int lane = -1, dir = r.nextBoolean() ? 1 : -1;
            switch (k) {
                case PULL: s0 = st[0]; s1 = st[1]; break;
                case ICE: s0 = st[0]; s1 = st[1]; break;
                case GLUE: { float L = Math.min(0.16f, len * 0.6f); s0 = st[0] + r.nextFloat() * (len - L); s1 = s0 + L; lane = r.nextInt(Track.LANES); break; }
                case HEAT: { float L = Math.min(0.30f, len * 0.8f); s0 = st[0] + r.nextFloat() * (len - L); s1 = s0 + L; lane = r.nextInt(Track.LANES); break; }
                case GUST: case RINGS: default: s0 = s1 = st[0] + len * (0.3f + 0.4f * r.nextFloat()); lane = k == Cosmos.Twist.RINGS ? r.nextInt(Track.LANES) : -1; break;
            }
            float period = k == Cosmos.Twist.GUST ? GUST_PERIOD : k == Cosmos.Twist.HEAT ? HEAT_PERIOD : 0;
            zs.add(new Zone(k, s0, s1, lane, dir, period, r.nextFloat() * Math.max(period, 1f), sig));
        }
    }

    // ---- what the ground does (asked by Race every frame) ----
    /** Grip here and now (1 = normal): ice zones and eclipses hold less. */
    public float grip(Track t, float s, float time) {
        float g = 1f;
        for (Zone z : zones) if (z.kind == Cosmos.Twist.ICE && z.covers(t, s)) g = Math.min(g, ICE_GRIP);
        if (eclipses && eclipseLevel(time) >= 1f) g *= ECLIPSE_GRIP;
        return g;
    }
    public boolean onIce(Track t, float s) { for (Zone z : zones) if (z.kind == Cosmos.Twist.ICE && z.covers(t, s)) return true; return false; }
    public boolean inGlue(Track t, float s, int lane) { for (Zone z : zones) if (z.kind == Cosmos.Twist.GLUE && z.lane == lane && z.covers(t, s)) return true; return false; }

    /** A gust line: 0 = calm, 0..1 = warning (streaks building up), 2 = blowing. */
    public static float gustState(Zone z, float time) {
        float u = (time + z.phase) % z.period;
        if (u >= z.period - GUST_T) return 2f;
        if (u >= z.period - GUST_T - GUST_WARN) return (u - (z.period - GUST_T - GUST_WARN)) / GUST_WARN;
        return 0f;
    }
    /** A heat lane: 0 = cool, 0..1 = glowing (warning), 2 = flaring. */
    public static float heatState(Zone z, float time) {
        float u = (time + z.phase) % z.period;
        if (u >= z.period - HEAT_T) return 2f;
        if (u >= z.period - HEAT_T - HEAT_WARN) return (u - (z.period - HEAT_T - HEAT_WARN)) / HEAT_WARN;
        return 0f;
    }
    public static int pass(Zone z, float time) { return (int) Math.floor((time + z.phase) / z.period); }

    /** Eclipse stage: 0 = light, 1 = announced, 2 = dark, 3 = light coming back. */
    public int eclipseStage(float time) {
        if (!eclipses || time < ECLIPSE_FIRST - ECLIPSE_WARN) return 0;
        float u = (time - (ECLIPSE_FIRST - ECLIPSE_WARN)) % ECLIPSE_PERIOD;
        return u < ECLIPSE_WARN ? 1 : u < ECLIPSE_WARN + ECLIPSE_T ? 2 : u < ECLIPSE_WARN + ECLIPSE_T + 1f ? 3 : 0;
    }
    /** Eclipse: 0 = full light, 0..1 = announced and darkening, 1 = dark. */
    public float eclipseLevel(float time) {
        if (!eclipses || time < ECLIPSE_FIRST - ECLIPSE_WARN) return 0f;
        float u = (time - (ECLIPSE_FIRST - ECLIPSE_WARN)) % ECLIPSE_PERIOD;
        if (u < ECLIPSE_WARN) return u / ECLIPSE_WARN * 0.6f;      // announced: the light dims
        if (u < ECLIPSE_WARN + ECLIPSE_T) return 1f;               // dark
        if (u < ECLIPSE_WARN + ECLIPSE_T + 1f) return 1f - (u - ECLIPSE_WARN - ECLIPSE_T); // light comes back
        return 0f;
    }
}
