package com.metavitae.impossiblerace.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * A time trial against your own ghost. Call step(dt, input) every frame.
 * The first lap has no ghost and sets the time to beat; every lap after races the best lap so far.
 * Pickups and track hazards sit at the same spots every lap, so the ghost race is fair.
 */
public final class Race {
    public enum Owner { PLAYER, GHOST, TRACK, RIVAL }

    /** Input for one frame. */
    public static final class Input {
        /** Taps (each true for one frame): one step faster, one step slower, steer left, steer right, fire / use. */
        public boolean up, down, left, right, use;
        public Input clear() { up = down = left = right = use = false; return this; }
    }

    /** Something the app shows or plays: a sound, a colour flash, a message. */
    public static final class Event {
        public final String type, detail; public final float time;
        Event(String type, String detail, float time) { this.type = type; this.detail = detail; this.time = time; }
        @Override public String toString() { return String.format(java.util.Locale.US, "%.2f %s %s", time, type, detail); }
    }

    /** A shot, a rocket, or a hazard lying on the track. */
    public static final class Thing {
        public final Item kind; public final Owner owner;
        /** dir: where it flies, in radians away from the road's own direction (+ = towards the left lanes). */
        public float s, off, v, dir, travelled, age; final float off0;
        public boolean stopped; public int bounces;
        /** The rival that fired it (its own blast spares it). */
        Rival by;
        Thing(Item kind, Owner owner, float s, float off, float v, float dir) {
            this.kind = kind; this.owner = owner; this.s = s; this.off = off; this.off0 = off; this.v = v; this.dir = dir;
        }
        public boolean isRocket() { return kind == Item.ROCKET; }
    }

    /** A meteorite crossing: at this spot a meteorite flies across the track every few seconds, always at the same moments. */
    public static final class Crossing {
        public final float s, phase; public final int dir; int brokenPass = -1;   // the pass that ended in pieces on a ship
        Crossing(float s, float phase, int dir) { this.s = s; this.phase = phase; this.dir = dir; }
    }

    public static final class Pickup {
        public final Item kind; public final float s; public final int lane; public boolean taken;
        Pickup(Item kind, float s, int lane) { this.kind = kind; this.s = s; this.lane = lane; }
    }

    /** One recorded lap: where the ship was and what it fired. */
    public static final class Lap {
        public final List<float[]> trace = new ArrayList<>(); // t, s, off, spinning(0/1), drop (falling)
        public final List<float[]> fires = new ArrayList<>(); // t, item ordinal, s, off, v
        public float time;
        float[] at(float t) {
            if (trace.isEmpty()) return new float[]{0, 0, 0, 0, 0};
            int lo = 0, hi = trace.size() - 1;
            if (t <= trace.get(0)[0]) return trace.get(0);
            if (t >= trace.get(hi)[0]) return trace.get(hi);
            while (hi - lo > 1) { int m = (lo + hi) >>> 1; if (trace.get(m)[0] <= t) lo = m; else hi = m; }
            float[] a = trace.get(lo), b = trace.get(hi);
            float u = (t - a[0]) / Math.max(1e-6f, b[0] - a[0]);
            float ds = b[1] - a[1];
            return new float[]{t, a[1] + ds * u, a[2] + (b[2] - a[2]) * u, a[3], a[4] + (b[4] - a[4]) * u};
        }
    }

    public final Track track;
    /** A saved race from before the tracks grew (drawn only): its ships fly on the lanes of their time, not on these. */
    public boolean old;
    /** How far the player's ship is from the middle of its lane (the lean of a lane change). */
    public float offLane() { return old ? 0f : off - Track.laneOffset(lane); }
    // the ship
    /** Which of the ship's two pilots the player chose (as Rival.second). */
    public boolean second;
    /** The ship the player flies, 0..5 (0 = Daybreak). */
    public int me;
    /** The player takes ship `who` with one of its two pilots; Daybreak takes that ship's place among the rivals. Call after addRivals. */
    public void fly(int who, boolean second) {
        me = who; this.second = second; homeSun = Rival.sunOf(who);
        for (int i = 0; i < rivals.size(); i++) { Rival r = rivals.get(i); r.become(Rival.swap(who, i + 1)); r.name = Rival.pilot(r.who(), false); }
    }
    public float s, v, off; public int lane = 0; public Item held;
    /** The chosen speed step, 1 to 3. */
    public int speedStep = 1;
    public float spinT, slickT, glueT, iceT, gripT, warpT, shieldT, skid, overSpeed;
    /** Falling off a ramp: 0 = not falling, 1 = too slow (fell short), 2 = too fast (flew past). */
    public int falling; public float fallT, drop;
    private Track.Segment fallRamp;
    /** Tests only: the autopilot takes the next ramp on the wrong step (to see a fall). Cleared by the fall. */
    public boolean autoMissRamp;
    /** Tests only: the autopilot takes the next MOON PASS on the wrong step (ramps unaffected). Cleared by the fall. */
    public boolean autoMissMoon;
    /** A steering tap waiting for the ship to be able to steer: +1 left, -1 right, 0 none. */
    private int steerWant; private float steerAge;
    // the race
    public float time, lapStart; public int lapsDone;
    public Lap best, current = new Lap();
    public float lastLapTime = -1, ghostDelay, ghostSlowT, ghostSpinT; private int ghostFired;
    public Boolean lastBeatGhost; // null on the first lap
    public final List<Thing> things = new ArrayList<>();
    /** A watching phone (the two-phone link) rebuilds the things on the track from what the racing phone sends. */
    public Thing remoteThing(Item k, Owner o, float ts, float toff, boolean stopped, float dir) { Thing t = new Thing(k, o, ts, toff, 0, dir); t.stopped = stopped; t.travelled = 9; return t; }   // (9: where a rocket was fired is not sent; over a hill it is drawn flying)
    /** Rocket blasts for the drawing: {s, off, age}; they last BLAST_T seconds. */
    public final List<float[]> blasts = new ArrayList<>();
    public static final float BLAST_T = 1.2f;   // race seconds (0.6 s on the phone)
    /** Thrown rocks that broke apart, for the drawing: {s, off, age}; the pieces fly for BREAK_T seconds. */
    public final List<float[]> breaks = new ArrayList<>();
    public static final float BREAK_T = 1.6f;
    /** Every thrown rock ends in pieces (founder, Dec 25): on a ship, at the fourth rail, at a ramp, or when it runs out of speed. */
    /** Perils just shot off the road (founder, Dec 25: "shoot down perils like oil or freeze"): {s, off, age, kind}, a puff where each one was. */
    public final List<float[]> pops = new ArrayList<>();
    public static final float POP_T = 1.2f;
    private final List<Thing> toClear = new ArrayList<>();
    private static boolean isPeril(Thing p) { return p.stopped && dropsBehind(p.kind); }
    private boolean meets(Thing t, Thing p) { return isPeril(p) && !over(t) && Math.abs(dist(t.s, p.s)) < Physics.HIT_DS && Math.abs(t.off - p.off) < Physics.HIT_DOFF; }
    /** Take the perils that were shot off the road. (Not on the spot: others are walking the same list.) */
    private void clearShot() {
        for (Thing p : toClear) if (things.remove(p)) { pops.add(new float[]{p.s, p.off, 0f, p.kind.ordinal()}); ev("CLEAR", p.kind.name()); }
        toClear.clear();
    }
    private void breakUp(Thing t) { breaks.add(new float[]{t.s, t.off, 0f}); ev("BREAK", t.kind.name()); }
    private void blast(float bs, float boff) { blasts.add(new float[]{bs, boff, 0f}); ev("BLAST", "rocket"); }
    /** Pickups that come back every lap (founder): Warp and Rockets reload; everything else is gone once taken. */
    public static boolean reloads(Item k) { return k == Item.WARP || k == Item.ROCKET; }
    public final List<Pickup> pickups = new ArrayList<>();
    public final List<Crossing> crossings = new ArrayList<>();
    private final List<Thing> placedHazards = new ArrayList<>();
    public final List<Event> events = new ArrayList<>();
    private float recordT;

    /** The planet's ground (twists); Terrain.NONE for a plain track. */
    public final Terrain terrain;
    private boolean wasGlue, wasIce; private int eclipsePhase;

    // ---------- computer rivals (a race of a few laps; the ghost sits out) ----------
    public final List<Rival> rivals = new ArrayList<>();
    /** Laps in a race against rivals (0 = endless ghost run). */
    public int raceLaps;
    /** How hard the rivals push, 0 (kindest) to 1 (harshest). Later Suns raise it. Sun 1 = 0. */
    public float rivalLevel = 0f;
    /**
     * How far into the Grand Prix this race is, 0 (the first race: rivals as they always were) to 1 (the last race).
     * Founder 2026-12-02, "season grows": each race after the first, rivals are a bit faster, make fewer mistakes,
     * fight back harder when behind and fire more. Outside a Grand Prix it stays 0.
     */
    public float season = 0f;
    /** How fast the computer's pilots fly next to the player's ship (founder, Dec 23: "tougher rivals"; it was 0.975 and 0.04). */
    static final float PACE_KIND = 1.008f, PACE_LEVEL = 0.017f;   // (1.015 until the tracks grew: the same wins and places as then, in races this much longer)
    /** What a whole Grand Prix adds to their speed (0.05 until the tracks grew: in a race this much longer the same edge weighs more). */
    static final float SEASON_PACE = 0.02f;
    /** A rival's skill this race: the season takes away up to 60% of its mistakes. */
    float skillOf(Rival r) { return r.skill + (1f - r.skill) * 0.6f * season; }
    /**
     * The player's bought parts (the Grand Prix marketplace), level 0..3 each:
     * 0 engine (top speed), 1 steering (lane change), 2 weapons (shot and rocket speed), 3 shield (how long), 4 radar (sphere size, drawn by the app).
     */
    public final int[] parts = new int[5];
    public static final String[] PART_NAMES = {"Engine", "Steering", "Weapons", "Shield", "Radar"};
    /** What one level of each part adds (a fraction): engine +2.5%, steering +12%, weapons +10%, shield +25%, radar +20%. */
    public static final float[] PART_STEP = {0.025f, 0.12f, 0.10f, 0.25f, 0.20f};
    /** Each part was made under one Sun (-1 = stock); under that Sun it works 1.5 times as well (founder). */
    public final int[] partSun = {-1, -1, -1, -1, -1};
    /** The Sun this race is under (-1 = none), and the player's home Sun (Auren). */
    public int raceSun = -1, homeSun = 0;
    /** Racing under your own Sun: +3% top speed, +10% steering. */
    public static final float HOME_SPEED = 1.03f, HOME_STEER = 1.10f;
    /** What the Sun does to the whole race (Climate: 0 Auren .. 5 Umbra), or -1 = nothing (tests, the guided lap). */
    public int climate = -1;
    private int pushSeen = -1; private boolean pushWarned; private float tailSaid = -99;
    /** Grip here and now: the ground and the Sun. */
    private float ground(float at, float when) { return terrain.grip(track, at, when) * Climate.grip(climate); }
    /** Slow time (the hourglass) is running: every rival flies slower. */
    public float slowTimeT;
    /** The push of a ramp taken on its own step. */
    public float boostT; private boolean cleanRamp;
    public boolean atHome() { return raceSun >= 0 && raceSun == homeSun; }
    public float partX(int i) { return 1f + PART_STEP[i] * parts[i] * (partSun[i] >= 0 && partSun[i] == raceSun ? 1.5f : 1f); }
    /** When the player crossed the line on the last lap (-1 = not yet), and in which place. */
    public float finishTime = -1; public int finishPlace;
    private int lastPlace = -1; private float blockedSaid = -9;
    /** Damage by part (rival races only): engine, steering, weapons, shield, 0 to 1. */
    public final float[] dmg = new float[4];
    /** Eliminated (too much damage) or just watching: the player's ship is gone, the race goes on. */
    public boolean out;
    public static final String[] PARTS = {"Engine", "Steering", "Weapons", "Shield"};
    public boolean damageOn() { return !rivals.isEmpty(); }
    public float hull() { return dmg[0] + dmg[1] + dmg[2] + dmg[3]; }
    /** How hard hits are: the kindest Sun forgives (0.6), the harshest bites (1.2). */
    private float dmgScale() { return 0.6f + 0.6f * rivalLevel; }
    /** Damage a part of the player's ship (rival races only); may knock the player out. */
    private void damage(int part, float amount) {
        if (!damageOn() || out || finishTime >= 0) return;
        spill(dmg, part, amount * dmgScale());
        ev("DAMAGE", PARTS[part] + " " + Math.round(dmg[part] * 100));
        if (hull() >= Physics.DMG_OUT) { out = true; finishPlace = 0; v = 0; ev("OUT", ""); blasts.add(new float[]{s, off, 0f}); }   // the ship breaks apart
    }
    private void damageRival(Rival r, int part, float amount, boolean byPlayer) {
        if (r.out || r.finished()) return;
        spill(r.dmg, part, amount * dmgScale());
        if (r.hull() >= Physics.DMG_OUT) { r.out = true; r.v = 0; ev("RIVAL_OUT", r.name + (byPlayer ? "|you" : "")); blasts.add(new float[]{r.s, r.off, 0f}); }
    }
    /** Damage one part; what a broken part can't take spills over to the healthiest part. */
    private static void spill(float[] d, int part, float amount) {
        float room = 1f - d[part], take = Math.min(room, amount);
        d[part] += take; amount -= take;
        while (amount > 1e-4f) {
            int best = -1; for (int i = 0; i < 4; i++) if (d[i] < 1f && (best < 0 || d[i] < d[best])) best = i;
            if (best < 0) break;
            float t = Math.min(1f - d[best], amount); d[best] += t; amount -= t;
        }
    }
    /** Watch a race: the player's ship sits out from the start (the rivals race on their own). */
    public void watchOnly() { out = true; finishPlace = 0; }
    /** Tests: knock the player out now. */
    public void eliminateForTest() { for (int i = 0; i < 4; i++) dmg[i] = 0.7f; out = true; finishPlace = 0; v = 0; ev("OUT", "test"); }
    /** The engine's top speed (no loss on the run-up to a ramp or Moon pass: a pass can always be made on its step). */
    private float engineX() {
        if (rampAhead(Physics.RAMP_ASK) != null || airborne()) return 1f;
        return Climate.speed(climate, track, s, time) * partX(0) * (atHome() ? HOME_SPEED : 1f) * (damageOn() ? 1f - Physics.DMG_EFFECT * dmg[0] : 1f);
    }
    /** How long a ship is, nose to tail: ships in the same lane can't come closer than this. */
    public static final float SHIP_LEN = 0.040f;
    /** Closer than this across the road, two ships are in each other's way (ships are 0.03 to 0.07 wide, a lane 0.0735). */
    public static final float SIDE = 0.045f;

    /** Put `n` rivals (1 to 5) on the start grid for a race of `laps` laps. Two start ahead of the player, two behind. */
    public void addRivals(int n, int laps, long seed) {
        raceLaps = laps; float L = track.length();
        float[][] grid = {{0.11f, 3}, {0.07f, 1}, {-0.05f, 3}, {-0.09f, 0}, {-0.13f, 1}};   // six pilots: two ahead, three behind
        lane = Track.MID; off = Track.laneOffset(lane);
        for (int i = 0; i < Math.min(n, Rival.ROSTER_TEMPLATE.length); i++) {
            Rival r = Rival.ROSTER_TEMPLATE[i].copy(seed * 31L + i);
            float gs = grid[i][0];
            if (gs < 0) { r.s = L + gs; r.lapsDone = -1; } else r.s = gs;
            r.lane = (int) grid[i][1]; r.off = Track.laneOffset(r.lane); r.homeSun = Rival.HOME_SUN[i];
            r.pull = gravity(); rivals.add(r);
        }
    }
    public boolean raceDone() { return finishTime >= 0 || out; }
    /** Every rival has finished or is out (the race is over for everyone). */
    public boolean allDone() { for (Rival r : rivals) if (!r.finished() && !r.out) return false; return true; }
    /** How far the player has come in the race. */
    public float progress() { return lapsDone * track.length() + s; }
    /** 1 = in front. After the line the place is kept. */
    public int place() {
        if (out) return finishPlace;
        // the same rule as order(): the title, the list, the podium and the season's points must never disagree (founder, Dec 23)
        if (finishTime >= 0) { int q = 1; for (Rival r : rivals) if (!r.out && r.finished() && r.finishTime < finishTime) q++; return q; }
        int p = 1; float me = progress();
        for (Rival r : rivals) if (!r.out && (r.finished() || r.progress(track) > me)) p++;
        return p;
    }
    /**
     * The nearest rival still racing just ahead (dir = 1) or just behind (dir = -1) in race distance, or null.
     * Only while the player is racing (not finished, not out).
     */
    public Rival neighbour(int dir) {
        if (finishTime >= 0 || out) return null;
        float me = progress(); Rival best = null; float bestD = Float.MAX_VALUE;
        for (Rival r : rivals) {
            if (r.out || r.finished()) continue;
            float d = (r.progress(track) - me) * dir;
            if (d >= 0 && d < bestD) { bestD = d; best = r; }
        }
        return best;
    }
    /** Seconds between the player and that rival at the player's speed (never below step 1, so it doesn't blow up when slow). */
    public float gapSeconds(Rival r) {
        return Math.abs(r.progress(track) - progress()) / Math.max(v, Physics.STEP_V[0]);
    }
    /** Everyone in race order: the player is null in the list, rivals are themselves. */
    public List<Rival> order() {
        List<Rival> all = new ArrayList<>(rivals); all.add(null);
        all.sort((a, b) -> {
            boolean oa = a == null ? out : a.out, ob = b == null ? out : b.out;
            if (oa != ob) return oa ? 1 : -1;   // the eliminated come last
            float fa = a == null ? finishTime : a.finishTime, fb = b == null ? finishTime : b.finishTime;
            if (fa >= 0 && fb >= 0) { int c = Float.compare(fa, fb); return c != 0 ? c : a == null ? -1 : b == null ? 1 : 0; }   // a dead heat goes to the player, as in place()
            if (fa >= 0) return -1; if (fb >= 0) return 1;
            float pa = a == null ? progress() : a.progress(track), pb = b == null ? progress() : b.progress(track);
            return Float.compare(pb, pa);
        });
        return all;
    }

    /** The people only, best first: this phone's own ship (null) and the friends'. */
    public List<Rival> friendsOrder() { List<Rival> f = new ArrayList<>(); for (Rival r : order()) if (r == null || r.friend) f.add(r); return f; }
    /** Racing friends for fun, the celebration is theirs even when the computer was faster; a Grand Prix celebrates the real winner (founder, Dec 23). */
    public List<Rival> celebrated(boolean fun) { List<Rival> f = friendsOrder(); return fun && f.size() > 1 ? f : order(); }
    /** The ship to celebrate the moment it crosses: -1 = this phone's own, i = rival i, -2 = nobody yet. */
    public int firstHome(boolean fun) {
        boolean only = fun && friendsOrder().size() > 1; float best = Float.MAX_VALUE; int who = -2;
        if (finishTime >= 0) { best = finishTime; who = -1; }
        for (int i = 0; i < rivals.size(); i++) { Rival r = rivals.get(i); if (r.finished() && r.finishTime < best && (!only || r.friend)) { best = r.finishTime; who = i; } }
        return who;
    }
    /** After the podium, the pit garage: a broken ship, whoever is off the podium, and the last of the friends. */
    public boolean toGarage(boolean fun) { List<Rival> c = celebrated(fun); int p = c.indexOf(null) + 1; return out || p > 3 || fun && c.size() < rivals.size() + 1 && p == c.size(); }

    private void stepRivals(float dt) {
        if (rivals.isEmpty()) return;
        lockT = Math.max(0, lockT - 1.25f * dt); for (Rival r : rivals) r.lockT = Math.max(0, r.lockT - 1.25f * dt);   // a warning fades; whoever still aims renews it
        for (Rival r : rivals) if (!r.out) stepRival(r, dt);
        blockShips();
        rivalHits();
        if (atLine) finishNow();
        int p = place();
        if (p != lastPlace) { if (lastPlace > 0 && finishTime < 0 && !out && time > 1f) ev(p < lastPlace ? "PASS" : "PASSED", String.valueOf(p)); lastPlace = p; }
    }

    private Track.Segment rampAt(float from, float within) {
        for (Track.Segment g : track.segments) {
            if (g.kind != Track.Kind.ORBIT || g.need <= 0) continue;   // only a Moon asks for a speed; a ramp always lands
            if (from >= g.s0 - 1e-4f && from <= g.s1) return g;   // in it (or at its launch line): keep the plan
            float d = dist(from, g.s0); if (d < 0) d += track.length();
            if (d <= within && !(from >= g.s0 && from <= g.s1)) return g;
        }
        return null;
    }

    /** A friend's taps for the ship they fly (racing together): faster, slower, a lane to the left / right, fire. */
    public void humanTaps(Rival r, Input in) {
        if (in.up && r.humanStep < Physics.STEP_V.length) r.humanStep++;
        if (in.down && r.humanStep > 1) r.humanStep--;
        if (r.falling == 0 && r.spinT <= 0) {
            if (in.left && r.lane + 1 < Track.LANES) r.lane++;     // the game's left = one lane up, as for the player
            if (in.right && r.lane > 0) r.lane--;
        }
        if (in.use) r.humanFire = true;
    }
    /** What a friend can pick up and fire (the rest of the pickups are for the host's own ship). */
    private static boolean humanCanFire(Item k) { return k == Item.SHIELD || k == Item.ROCKET || k == Item.SLICK || k == Item.ICE || k == Item.GLUE || k == Item.METEOR; }

    private static Item arm(java.util.Random q) { float x = q.nextFloat(); return x < 0.35f ? Item.ROCKET : x < 0.6f ? Item.METEOR : x < 0.75f ? Item.SLICK : x < 0.88f ? Item.ICE : Item.GLUE; }
    /** Somebody is coming down on this pilot: they see it or they don't, once for each flight. */
    private boolean dodges(Rival r, float sk) {
        int me = rivals.indexOf(r); Track.Flight f = null; for (int w = -1; w < rivals.size() && f == null; w++) if (landsOn(w) == me) f = flightOf(w);
        if (f == null) { r.dodged = null; return false; }
        if (r.dodged == f) return false;
        r.dodged = f; return r.rnd.nextFloat() < 0.35f * sk;
    }
    private void stepRival(Rival r, float dt) {
        r.spinT = Math.max(0, r.spinT - dt); r.slowT = Math.max(0, r.slowT - dt); r.shieldT = Math.max(0, r.shieldT - dt); r.guardT = Math.max(0, r.guardT - dt); r.fireWait -= dt;
        if (r.falling > 0) {
            r.fallT += dt; Track.Segment g = r.fallRamp;
            if (r.falling == 1) {
                float stopAt = g.s0 + (g.s1 - g.s0) * 0.75f;
                if (r.s < stopAt) r.s = Math.min(stopAt, r.s + r.v * 0.7f * dt);
                float t = Math.max(0, r.fallT - 0.12f); r.drop = 0.5f * Physics.FALL_G * t * t;
            } else {
                r.s = Math.min(g.s1 + 0.2f, r.s + r.v * dt); r.off += (r.off >= 0 ? 1 : -1) * 0.35f * dt;
                float t = Math.max(0, r.fallT - 0.30f); r.drop = 0.5f * Physics.FALL_G * t * t;
            }
            if (r.fallT >= Physics.FALL_T) {
                r.s = track.wrap(returnPoint(g)); r.v = 0;
                // put back in a free lane (two ships that failed together must not land on the same spot)
                r.lane = Track.MID; for (int ln : new int[]{2, 1, 3, 0}) if (!laneTaken(ln, r.s, r)) { r.lane = ln; break; }
                r.off = Track.laneOffset(r.lane); r.drop = 0; r.falling = 0; r.fallRamp = null; r.skid = 0; r.plannedRamp = null; // a new try: it decides the step again
            }
            return;
        }
        float L = track.length();
        Track.Segment seg = track.segmentAt(r.s);
        r.pull = gravity();
        r.flight.note(track, r.s, r.v, r.pull);
        boolean air = r.airborne(track) && (r.bounceT <= 0 || seg.air());
        // a little catch-up when far behind, a little ease-off when far ahead (never enough to beat a good player)
        if (finishTime < 0 && !out && !r.human) {
            float diff = progress() - r.progress(track), want = diff > 0.5f * L ? 0.045f + 0.045f * season : diff < -0.5f * L ? -0.05f * (1f - 0.7f * season) : 0f;
            r.catchUp += (want - r.catchUp) * Math.min(1f, dt * 0.5f);
        } else r.catchUp = 0;
        // speed: the highest step the corners ahead allow (now and then too bold), the ramp's step near a ramp
        float limit = Float.MAX_VALUE;
        for (float a = 0; a <= 0.25f; a += 0.02f) {
            float sp = track.safeSpeed(r.s + a, r.off, r.cornerX * ground(r.s + a, time));
            limit = Math.min(limit, (float) Math.sqrt(sp * sp + 2 * Physics.BRAKE * Climate.brake(climate) * 0.6f * a));
        }
        float sk = skillOf(r);
        if (time > r.boldUntil + 2f && r.rnd.nextFloat() < (1 - sk) * 0.30f * dt) r.boldUntil = time + 1.0f;
        float margin = time < r.boldUntil ? 1.15f : 0.96f;
        int want = 1;
        for (int i = 0; i < Physics.STEP_V.length; i++) if (Physics.STEP_V[i] * r.topX <= limit * margin) want = i + 1;
        Track.Segment ramp = rampAt(r.s, 0.6f);
        boolean rampMode = false;
        if (ramp != null) {
            if (r.plannedRamp != ramp) { r.plannedRamp = ramp; r.plannedStep = r.rnd.nextFloat() < sk + 0.06f ? ramp.need : (ramp.need == 1 ? 2 : ramp.need - 1); }
            want = r.plannedStep; rampMode = true;
        }
        if (r.human) { want = r.humanStep; rampMode = false; r.catchUp = 0; }
        r.step = want;
        float pace = r.human ? r.humanSpeedX / r.topX : PACE_KIND + PACE_LEVEL * rivalLevel + SEASON_PACE * season + r.partX(0) - 1f; // kindest Sun: a touch faster than a plain ship; harshest: a little more
        float target = Physics.STEP_V[r.step - 1] * (rampMode ? 1f : r.topX * pace * (1 + r.catchUp) * (1f - Physics.DMG_EFFECT * r.dmg[0]) * (r.homeSun >= 0 && r.homeSun == raceSun ? HOME_SPEED : 1f));
        // a friend's ship too: its plain step on the run-up to a ramp or Moon, so a hurt engine can't hang it there (like engineX for the player)
        if (r.human && rampAt(r.s, Physics.RAMP_ASK) != null) target = Physics.STEP_V[r.step - 1];
        if (!rampMode && rampAt(r.s, Physics.RAMP_ASK) == null) target *= Climate.speed(climate, track, r.s, time);
        if (slowTimeT > 0 && ramp == null) target *= Physics.SLOW_TIME_X;
        if (r.boostT > 0) { r.boostT -= dt; if (!rampMode) target *= Physics.BOOST_X; }
        if (r.slowT > 0) target *= Physics.GLUE_X;
        if (terrain.inGlue(track, r.s, r.lane)) target *= Terrain.GLUE_ZONE_X;
        target *= hillX(r.s);
        if (r.spinT > 0) target = 0;
        if (!air) {
            if (r.v < target) r.v = Math.min(target, r.v + Physics.ACC * dt);
            else if (r.v > target) r.v = Math.max(target, r.v - Physics.BRAKE * Climate.brake(climate) * dt);
        }
        // corners: too fast for too long and it spins, like the player
        float safe = track.safeSpeed(r.s, r.off, r.cornerX * ground(r.s, time)) * (r.boostT > 0 ? Physics.BOOST_X : 1f);
        if (!air && r.spinT <= 0 && r.v > safe) { r.skid += (r.v - safe) / safe * Physics.SKID_RATE * dt; if (r.skid > 1f) { r.spinT = Physics.CORNER_SPIN_T; r.v = 0; r.skid = 0; } }
        else r.skid = Math.max(0, r.skid - 2f * dt);
        // lanes: away from danger ahead (seen sooner by better pilots), around a slower ship ahead
        if (!r.human && !air && r.spinT <= 0 && Math.abs(r.off - Track.laneOffset(r.lane)) < 0.004f) {
            float look = 0.08f + 0.17f * sk;
            boolean danger = laneDanger(r.lane, r.s, look), slow = shipAhead(r.lane, r.s, 0.10f, r.v, r);
            if (danger || slow) {
                int best = -1;
                for (int d : new int[]{1, -1}) {
                    int nl = r.lane + d;
                    if (nl < 0 || nl >= Track.LANES || laneDanger(nl, r.s, look) || laneTaken(nl, r.s, r)) continue;
                    if (best < 0 || Math.abs(Track.laneOffset(nl)) < Math.abs(Track.laneOffset(best))) best = nl;
                }
                if (best >= 0) r.lane = best;
            }
        }
        if (!r.human && r.spinT <= 0 && !seg.air() && r.bounceT <= 0 && dodges(r, sk))   // on the road or in the air, as the player
            for (int nl : new int[]{r.lane + 1, r.lane - 1}) if (nl >= 0 && nl < Track.LANES && !laneTaken(nl, r.s, r)) { r.lane = nl; break; }
        float d = Track.laneOffset(r.lane) - r.off, mv = Physics.LANE_SPEED * Climate.steer(climate) * (r.human ? r.humanSteerX : r.partX(1)) * dt;
        r.off += Math.abs(d) <= mv ? d : Math.signum(d) * mv;
        // ammo: rolling over a pickup spot fills its hold (more likely when behind the player)
        if (r.human) {
            if (r.held == null) for (Pickup p : pickups) {
                if (!p.taken && humanCanFire(p.kind) && crossedPoint(r.s, r.s + r.v * dt, p.s) && p.lane == r.lane) { p.taken = true; r.held = p.kind; break; }
            }
            if (r.humanFire) {
                r.humanFire = false;
                if (r.held == Item.SHIELD) { r.shieldT = Physics.SHIELD_T * r.humanShieldX * (damageOn() ? 1f - Physics.DMG_EFFECT * r.dmg[3] : 1f); r.held = null; ev("RIVAL_USE", "SHIELD"); }
                else if (r.held != null && !air && r.spinT <= 0) { fire(r.held, Owner.RIVAL, r.s, r.off, r.v, r.humanWeaponX * (damageOn() ? 1f - Physics.DMG_EFFECT * r.dmg[2] : 1f)); things.get(things.size() - 1).by = r; r.held = null; }
            }
        } else if (r.held == null) for (Pickup p : pickups) {
            if (crossedPoint(r.s, r.s + r.v * dt, p.s) && p.lane == r.lane && r.rnd.nextFloat() < (r.progress(track) < progress() ? 0.8f : 0.45f)) {
                r.held = p.kind.ammo ? p.kind : arm(r.rnd); break;
            }
        }
        if (!r.human) fight(r, dt);
        // move, laps, the finish
        float before = r.s;
        r.s += r.v * (r.flight.flying && !seg.air() ? glide(rivals.indexOf(r)) : 1f) * dt;
        if (r.s >= L) {
            r.s -= L; r.lapsDone++;
            for (int i = 0; i < 4; i++) r.dmg[i] *= 1f - Physics.REPAIR;   // the repair strip
            if (raceLaps > 0 && r.lapsDone >= raceLaps && !r.finished()) { r.finishTime = crossed(r.s, r.v); ev("RIVAL_FINISH", r.name); }
        }
        Track.Segment now = track.segmentAt(r.s);
        if (r.cleanRamp && !now.air()) { r.cleanRamp = false; r.boostT = Physics.BOOST_T; if (track.isLeap(seg)) r.leaps++; }
        if (!seg.air() && now.kind == Track.Kind.JUMP) { float[] w = rampWindow(now.need); r.cleanRamp = r.v >= w[0] && r.v <= w[1] && (r.human || r.rnd.nextFloat() < sk); }
        if (!seg.air() && now.kind == Track.Kind.ORBIT && now.need > 0 && !track.segmentAt(before).air()) {
            float[] w = moonWindow(now.need);
            if (r.v < w[0]) r.falling = 1; else if (r.v > w[1]) r.falling = 2;
            if (r.falling > 0) { r.fallT = 0; r.drop = 0; r.fallRamp = now; r.skid = 0; ev("RIVAL_FALL", r.name); }
        }
    }

    /** A hazard lying in this lane, or a glue pool / heat lane, within `look` ahead. */
    private boolean laneDanger(int ln, float from, float look) {
        float o = Track.laneOffset(ln);
        for (Thing t : things) if (t.stopped) { float a = dist(from, t.s); if (a > 0 && a < look && Math.abs(t.off - o) < Physics.HIT_DOFF) return true; }
        for (Terrain.Zone z : terrain.zones)
            if ((z.kind == Cosmos.Twist.GLUE || z.kind == Cosmos.Twist.HEAT) && z.lane == ln)
                for (float a = 0; a <= look; a += 0.03f) if (z.covers(track, from + a)) return true;
        return false;
    }
    /** A slower ship ahead in this lane within `look`. */
    private boolean shipAhead(int ln, float from, float look, float myV, Rival me) {
        float o = Track.laneOffset(ln);
        if (falling == 0 && !out) { float a = dist(from, s); if (a > 0 && a < look && Math.abs(off - o) < SIDE && v < myV + 0.01f) return true; }
        for (Rival r : rivals) { if (r == me || r.falling > 0 || r.out) continue; float a = dist(from, r.s); if (a > 0 && a < look && Math.abs(r.off - o) < SIDE && r.v < myV + 0.01f) return true; }
        return false;
    }
    /** Another ship right beside, in that lane (no room to move over). */
    private boolean laneTaken(int ln, float at, Rival me) {
        float o = Track.laneOffset(ln);
        if (falling == 0 && !out && Math.abs(dist(at, s)) < SHIP_LEN * 1.3f && Math.abs(off - o) < 0.050f) return true;
        for (Rival r : rivals) if (r != me && r.falling == 0 && !r.out && Math.abs(dist(at, r.s)) < SHIP_LEN * 1.3f && Math.abs(r.off - o) < 0.050f) return true;
        return false;
    }

    /** Ships block each other in a lane: the one behind can't drive through, it has to wait or move over. */
    private void blockShips() {
        int n = rivals.size();
        for (int i = -1; i < n; i++) for (int j = -1; j < n; j++) {
            if (i == j) continue;
            boolean iP = i < 0, jP = j < 0;
            if ((iP || jP) && out) continue;
            if ((!iP && rivals.get(i).out) || (!jP && rivals.get(j).out)) continue;
            float bs = iP ? s : rivals.get(i).s, bo = iP ? off : rivals.get(i).off;      // the one behind
            float fs = jP ? s : rivals.get(j).s, fo = jP ? off : rivals.get(j).off;      // the one in front
            boolean bAir = iP ? airborne() : rivals.get(i).airborne(track), fAir = jP ? airborne() : rivals.get(j).airborne(track);
            if (bAir || fAir || Math.abs(bo - fo) > SIDE) continue;
            float gap = dist(bs, fs);
            if (gap <= 0 || gap >= SHIP_LEN) continue;
            float fv = jP ? v : rivals.get(j).v;
            boolean canPush = bs >= SHIP_LEN; // never push a ship back over the start line (it would count a lap twice)
            if (iP) { v = Math.min(v, fv * 0.95f); if (canPush) s = track.wrap(fs - SHIP_LEN); if (time - blockedSaid > 1.2f) { blockedSaid = time; ev("BLOCKED", rivals.get(j).name); } }
            else { Rival r = rivals.get(i); r.v = Math.min(r.v, fv * 0.95f); if (canPush) r.s = track.wrap(fs - SHIP_LEN); }
        }
    }

    /** Shots, rockets, hazards and meteorites hit the rivals too. */
    private void rivalHits() {
        for (Rival r : rivals) {
            if (r.out || r.airborne(track) || r.spinT > 0) continue;
            if (r.slowT <= 0) for (Crossing c : crossings) {
                float[] m = meteor(c);
                if (m != null && r.guardT <= 0 && Math.abs(dist(r.s, c.s)) < Physics.HIT_DS * 1.2f && Math.abs(r.off - m[0]) < Physics.HIT_DOFF) {
                    breakOn(c, m[0]);
                    if (r.shieldT > 0) { r.shieldT = 0; r.guardT = 0.8f; damageRival(r, 3, 0.10f, false); break; }   // as the player's shield: it takes the meteor, a little shield damage
                    int nl = r.lane + c.dir; if (nl >= 0 && nl < Track.LANES) r.lane = nl;
                    r.v *= 0.6f; r.slowT = 0.8f; damageRival(r, 3, 0.15f, false); damageRival(r, 0, 0.08f, false); break;
                }
            }
            for (int i = things.size() - 1; i >= 0; i--) {
                Thing t = things.get(i);
                if (t.by == r && !t.stopped && (t.isRocket() || t.age < 0.6f) || over(t)) continue;   // its own shot, or one passing overhead
                if (Math.abs(dist(r.s, t.s)) >= Physics.HIT_DS || Math.abs(r.off - t.off) >= Physics.HIT_DOFF) continue;
                if (t.owner == Owner.TRACK && r.slowT > 0) continue;
                things.remove(i);
                boolean byP = t.owner == Owner.PLAYER; grudge(r, t);
                if (r.shieldT > 0) { r.shieldT = 0; if (byP) ev("SHIELD_RIVAL", r.name); if (t.isRocket()) explode(t, r, false); break; }   // a friend's shield takes the hit
                if (t.kind == Item.ROCKET) { explode(t, r, false); r.spinT = Physics.SPIN_T; r.v *= 0.25f; damageRival(r, 0, 0.25f, byP); damageRival(r, 2, 0.08f, byP); }
                else if (t.kind == Item.METEOR) { breakUp(t); r.v *= 0.6f; r.slowT = 0.8f; damageRival(r, 3, 0.15f, byP); damageRival(r, 0, 0.08f, byP); }
                else { r.v *= 0.8f; r.slowT = 1.4f; damageRival(r, t.kind == Item.GLUE ? 0 : 1, 0.12f, byP); }
                if (byP) ev("HIT_RIVAL", r.name);
                if (aroundBend(t)) { if (byP) { bends++; ev("BEND", r.name); } else if (t.by != null) t.by.bends++; }
                break;
            }
        }
    }

    /** A rocket that crossed a lane on its way (it was shot into a bend). */
    private static boolean aroundBend(Thing t) { return t.isRocket() && Math.abs(t.off - t.off0) > Track.LANE_W * 0.75f; }

    /** Clean leaps landed this race (founder, Nov 12: bonus credits). */
    public int leaps;
    /** The ground's pull here (the planet's gravity; 1 off the Grand Prix worlds). */
    public float gravity() { return terrain.planet != null ? terrain.planet.gravity() : 1f; }
    public Race(Track track) { this(track, Terrain.NONE); }
    public Race(Track track, Terrain terrain) {
        this.track = track; this.terrain = terrain == null ? Terrain.NONE : terrain;
        off = Track.laneOffset(lane);
        placeItems();
        for (Pickup p : pickups) p.taken = false;
        placeHazards();
    }

    // ---------- the fixed spots (same every lap) ----------
    private void pick(Item k, String seg, float f, int lane) { pickups.add(new Pickup(k, track.segment(seg).at(f), lane)); }
    private void hazard(Item k, String seg, float f, int lane) {
        placedHazards.add(new Thing(k, Owner.TRACK, track.segment(seg).at(f), Track.laneOffset(lane), 0, 0));
    }

    private void placeItems() {
        if (track.seed < 0) return; // the guided lap places its own pieces
        if (track.seed != 0) { placeAuto(); return; }
        pick(Item.ROCKET, "Start straight", 0.40f, 0);
        pick(Item.WARP, "Start straight", 0.40f, 3);
        pick(Item.SLICK, "Long side", 0.35f, 2);
        pick(Item.ICE, "Back straight", 0.25f, 0);
        pick(Item.SHIELD, "Back straight", 0.25f, 3);
        pick(Item.GRIP, "Floor 2 entry", 0.50f, 0);
        pick(Item.GLUE, "Floor 2 straight", 0.30f, 2);
        pick(Item.ROCKET, "Floor 2 straight", 0.30f, 3);
        pick(Item.METEOR, "Top straight", 0.40f, 3);
        pick(Item.SLOW_GHOST, "Top straight", 0.40f, 0);
        hazard(Item.SLICK, "Long side", 0.75f, 3);
        hazard(Item.GLUE, "Back straight", 0.70f, 2);
        hazard(Item.ICE, "Floor 2 straight", 0.75f, 0);
        crossings.add(new Crossing(track.segment("Back straight").at(0.45f), 0.0f, 1));
        crossings.add(new Crossing(track.segment("Floor 2 straight").at(0.55f), 1.1f, -1));
        crossings.add(new Crossing(track.segment("Top straight").at(0.80f), 2.0f, 1));
    }


    /** Random tracks: pickups, hazards and meteorite crossings on the floors, never on a ramp's run-up. */
    private void placeAuto() {
        java.util.Random r = new java.util.Random(track.seed * 31 + 5);
        Item[] ammo = {Item.ROCKET, Item.SLICK, Item.ICE, Item.GLUE, Item.METEOR, Item.ROCKET};
        Item[] power = {Item.WARP, Item.SHIELD, Item.GRIP, Item.SLOW_GHOST};
        Item[] lying = {Item.SLICK, Item.GLUE, Item.ICE};
        // worked out on the track as it was laid out, then moved to the grown one: everything keeps its place on the shape
        final float G = track.grown, len0 = track.laid;
        java.util.List<float[]> spots = new ArrayList<>(); // usable stretches: s0, s1
        for (Track.Segment g : track.segments) {
            if (g.kind != Track.Kind.FLOOR || g.l1 - g.l0 < 0.12f) continue;
            if (g.name.startsWith("Landing") || g.name.startsWith("To the portal")) continue;
            float a = Math.max(g.l0 + 0.04f, 0.30f), b = g.l1 - 0.04f;
            if (track.portalAway()) {   // clean road on both sides of the portal, and under the grid
                float in = track.portalIn() / G, out = track.portalOut() / G; if (a < in) b = Math.min(b, in - 0.06f); else a = Math.max(a, out + 0.30f); b = Math.min(b, len0 - 0.16f);
            }
            // a Moon pass needs a clean run from where a fallen ship is put back to the launch: nothing lies there
            // (before a ramp there are boxes since Dec 23: it asks for no speed any more; only traps stay away from it, below)
            for (Track.Segment j : track.segments) if (j.kind == Track.Kind.ORBIT) {
                float c0 = j.l0 - 0.90f, c1 = j.l0;
                if (b > c0 && a < c1) { if (a < c0) b = Math.min(b, c0); else a = Math.max(a, c1); }
            }
            if (b > a) spots.add(new float[]{a, b});
        }
        if (spots.isEmpty()) return;
        float total = 0; for (float[] sp : spots) total += sp[1] - sp[0];
        // founder, Nov 12: the same number of crates, power-ups and traps as before the tracks grew; only the space perils grow
        float before = track.width / G > 1.01f ? len0 / Track.LONGER : len0;
        int nPick = Math.max(4, Math.round(before * 2.5f)), nHaz = Math.max(2, Math.round(before * 0.7f)), nCross = Math.max(2, Math.round(len0 * 0.6f));
        java.util.List<Float> used = new ArrayList<>();
        // what goes where, mixed: 0 pickup, 1 hazard, 2 crossing
        java.util.List<Integer> kinds = new ArrayList<>();
        for (int k = 0; k < nPick; k++) kinds.add(0); for (int k = 0; k < nHaz; k++) kinds.add(1); for (int k = 0; k < nCross; k++) kinds.add(2);
        java.util.Collections.shuffle(kinds, r);
        // every track gets at least a crossing, a hazard and four pickups first (short laps have little room)
        java.util.List<Integer> first = java.util.Arrays.asList(2, 1, 0, 0, 0, 0);
        for (int k : first) kinds.remove(Integer.valueOf(k));
        kinds.addAll(0, first);
        for (int kind : kinds) {
            float s = -1;
            for (int tries = 0; tries < 40 && s < 0; tries++) {
                float u = r.nextFloat() * total, c = 0;
                for (float[] sp : spots) { float len = sp[1] - sp[0]; if (u <= c + len) { s = sp[0] + (u - c); break; } c += len; }
                float gap = tries < 20 ? 0.18f : 0.12f;   // crowded: a little closer together
                for (float o : used) if (Math.abs(near(o, s, len0)) < gap) { s = -1; break; }
                if (kind != 0 && s >= 0) for (Track.Segment j : track.segments) if (j.kind == Track.Kind.JUMP) { float d = near(s, j.l0, len0); if (d > 0 && d < 0.35f) { s = -1; break; } }
            }
            if (s < 0) continue;
            used.add(s); s *= G;
            if (kind == 0) {
                int lane = r.nextInt(3);   // (spread() gives the real lanes; these draws stay so every spot stays where it was)
                if (r.nextFloat() < 0.6f) pickups.add(new Pickup(ammo[r.nextInt(ammo.length)], s, lane));
                else pickups.add(new Pickup(power[r.nextInt(power.length)], s, lane));
                // sometimes a choice: two pickups side by side
                if (r.nextFloat() < 0.35f) pickups.add(new Pickup(ammo[r.nextInt(ammo.length)], s, (lane + 1 + r.nextInt(2)) % 3));
            } else if (kind == 1) {
                placedHazards.add(new Thing(lying[r.nextInt(lying.length)], Owner.TRACK, s, Track.laneOffset(r.nextInt(3)), 0, 0));
            } else crossings.add(new Crossing(s, r.nextFloat() * Physics.METEOR_PERIOD, r.nextBoolean() ? 1 : -1));
        }
        spread(r);
    }

    /**
     * Boxes and perils over the whole width of the road (founder, Dec 24). In the order they come up, each takes the lane that
     * has been empty the longest among those far enough from what lies just before it, so there is always a clear way through.
     */
    private void spread(java.util.Random r) {
        final int n = track.rules < 3 ? 5 : Track.LANES;   // a saved race: the five lanes of its time
        java.util.List<float[]> all = new ArrayList<>();   // s, 0 = box / 1 = peril, its place in its list
        for (int i = 0; i < pickups.size(); i++) all.add(new float[]{pickups.get(i).s, 0, i});
        for (int i = 0; i < placedHazards.size(); i++) all.add(new float[]{placedHazards.get(i).s, 1, i});
        all.sort((a, b) -> a[0] != b[0] ? Float.compare(a[0], b[0]) : a[1] != b[1] ? Float.compare(a[1], b[1]) : Float.compare(a[2], b[2]));
        float[] last = new float[n]; java.util.Arrays.fill(last, -9f); float ps = -9f; int pl = -9;
        for (float[] x : all) {
            int best = 0; float top = -99f;
            for (int ln = 0; ln < n; ln++) {
                float free = Math.min(1.5f, x[0] - last[ln]) + r.nextFloat() * 0.35f;
                if (x[0] - ps < SPREAD && Math.abs(ln - pl) < 2) free -= 3f;   // never right beside, or right behind, its neighbour
                if (free > top) { top = free; best = ln; }
            }
            last[best] = x[0]; ps = x[0]; pl = best; if (n > Track.LANES) best = best * (Track.LANES - 1) / (n - 1); int i = (int) x[2];
            if (x[1] == 0) { Pickup p = pickups.get(i); pickups.set(i, new Pickup(p.kind, p.s, best)); }
            else { Thing h = placedHazards.get(i); placedHazards.set(i, new Thing(h.kind, Owner.TRACK, h.s, Track.laneOffset(best), 0, 0)); }
        }
    }
    /** Two things closer than this along the road lie at least two lanes apart. */
    public static final float SPREAD = 0.20f;

    /** A new lap: only Warp and Rocket pickups come back; the track's perils stay as they are (once a ship goes through one, it is gone). */
    private void resetLapItems() {
        for (Pickup p : pickups) if (reloads(p.kind)) p.taken = false;
        things.removeIf(t -> t.owner == Owner.GHOST);
    }
    private void placeHazards() {
        things.removeIf(t -> t.owner == Owner.TRACK);
        for (Thing h : placedHazards) { Thing c = new Thing(h.kind, Owner.TRACK, h.s, h.off, 0, 0); c.stopped = true; things.add(c); }
    }

    // ---------- helpers ----------
    private void ev(String type, String detail) { events.add(new Event(type, detail, time)); }

    /** Shortest distance along the track from a to b (can be negative). */
    public float dist(float a, float b) { return near(a, b, track.length()); }
    private static float near(float a, float b, float L) {
        float d = ((b - a) % L + L) % L;
        return d > L / 2 ? d - L : d;
    }

    public float lapTime() { return time - lapStart; }

    /** The speed the ship is heading for: its step, or warp, slowed by glue. */
    public float targetSpeed() {
        float t = (warpT > 0 ? Physics.WARP_V : Physics.STEP_V[speedStep - 1]) * engineX();
        if (boostT > 0) t *= Physics.BOOST_X;
        if (glueT > 0) t *= Physics.GLUE_X;
        if (terrain.inGlue(track, s, lane)) t *= Terrain.GLUE_ZONE_X;
        return t * hillX(s);
    }

    /** 1 to 3, or 4 while warp runs. */
    public int speedLevel() { return warpT > 0 ? 4 : speedStep; }
    public boolean airborne() { return falling > 0 || bounceT > 0 || track.segmentAt(s).air() || lifted(); }
    /** For drawing: how far under the road's own height my ship is (falling), or over it (minus: flying off a hill). */
    public float low() { return falling > 0 ? drop : drop - flight.lift(track, s, v, gravity()); }
    /** Flying off the top of a hill. */
    private boolean lifted() { return flight.lift(track, s, v, gravity()) > Physics.LIFTED; }
    public final Track.Flight flight = new Track.Flight();
    /** A phone that only draws the race: call after every new set of positions, so its ships fly off the hills as on the host's. */
    public void noteFlights() { flight.note(track, s, v, gravity()); for (Rival r : rivals) { r.pull = gravity(); r.flight.note(track, r.s, r.v, r.pull); } for (int w = -1; w < rivals.size(); w++) glide(w); }

    // ---------- coming down on a ship (founder's pick, Dec 26) ----------
    /** Bouncing off a ship I came down on: seconds left. */
    public float bounceT;
    private Track.Flight flightOf(int w) { return w < 0 ? flight : rivals.get(w).flight; }
    private boolean below(int w) { if (w < 0) return !out && finishTime < 0 && !airborne(); Rival x = rivals.get(w); return !x.out && !x.finished() && !x.airborne(track); }
    /** How much faster ship w flies to come down on the ship just ahead in its lane, 1 = nobody there; flight.prey says who. */
    private float glide(int w) {
        Track.Flight f = flightOf(w); f.prey = Rival.NOBODY; float at = sOf(w), left = dist(at, f.land), near = Physics.GLIDE_REACH, x = 1f; if (!f.flying || f.used || left <= 0.02f) return 1f;
        for (int k = -1; k < rivals.size(); k++) {
            if (k == w || (k < 0 ? out || finishTime >= 0 || falling > 0 || bounceT > 0 : rivals.get(k).out || rivals.get(k).finished() || rivals.get(k).falling > 0 || rivals.get(k).bounceT > 0) || Math.abs(offOf(k) - offOf(w)) >= SIDE) continue;
            float gap = dist(at, sOf(k)); if (gap <= 0 || gap >= near) continue;
            float t = (left - gap + Physics.GLIDE_GAP) / Math.max(0.05f, vOf(k)), need = t <= 0 ? 9 : left / t / Math.max(0.05f, vOf(w)); if (need > Physics.GLIDE_X || need < 0.8f) continue;
            near = gap; x = Math.max(1f, need); f.prey = k;
        }
        return x;
    }
    /** The ship (-1 = the player) that ship w will come down on if nobody does anything, or Rival.NOBODY. */
    public int landsOn(int w) {
        Track.Flight f = flightOf(w); if (!f.flying || f.used || w < 0 && out || w >= 0 && rivals.get(w).out) return Rival.NOBODY;
        if (f.prey != Rival.NOBODY) return f.prey;
        float t = dist(sOf(w), f.land) / Math.max(0.05f, vOf(w)); if (t < 0) return Rival.NOBODY;
        for (int k = -1; k < rivals.size(); k++) if (k != w && below(k) && Math.abs(offOf(k) - offOf(w)) < SIDE && Math.abs(dist(f.land, track.wrap(sOf(k) + vOf(k) * t))) < Physics.STOMP_DS * 1.3f) return k;
        return Rival.NOBODY;
    }
    /** The rival about to come down on the player, or -1: move over! */
    public int overMe() { for (int w = 0; w < rivals.size(); w++) if (landsOn(w) == -1) return w; return -1; }
    private void stomps(float dt) {
        for (int w = -1; w < rivals.size(); w++) {
            Rival r = w < 0 ? null : rivals.get(w); float b = w < 0 ? bounceT : r.bounceT;
            if (b > 0) {   // the bounce: a small arc over the ship below
                b = Math.max(0, b - dt); boolean off = (w < 0 ? falling : r.falling) > 0 || track.segmentAt(sOf(w)).air(); if (off) b = 0;
                float u = b / Physics.BOUNCE_T, y = -Physics.BOUNCE_H * 4 * u * (1 - u);
                if (w < 0) { bounceT = b; if (!off) drop = y; else if (falling == 0) drop = 0; } else { r.bounceT = b; if (!off) r.drop = y; else if (r.falling == 0) r.drop = 0; }
                continue;
            }
            Track.Flight f = flightOf(w); if (!f.down || f.used || (w < 0 ? out : r.out) || f.lift(track, sOf(w), vOf(w), gravity()) > Physics.STOMP_H) continue;
            for (int k = -1; k < rivals.size(); k++) {
                if (k == w || !below(k) || (k < 0 ? spinT : rivals.get(k).spinT) > 0 || Math.abs(offOf(k) - offOf(w)) >= SIDE || Math.abs(dist(sOf(w), sOf(k))) >= Physics.STOMP_DS) continue;
                f.used = true; stomp(w, k); break;
            }
        }
    }
    /** Ship w comes down on ship k. */
    private void stomp(int w, int k) {
        if (w < 0) { bounceT = Physics.BOUNCE_T; boostT = Physics.BOOST_T; ev("STOMP", rivals.get(k).name); }
        else { Rival r = rivals.get(w); r.bounceT = Physics.BOUNCE_T; r.boostT = Physics.BOOST_T; if (k < 0) ev("STOMPED", r.name); }
        if (k < 0) {
            if (shieldT > 0) { shieldT = 0; ev("SHIELD", "SHIP"); return; }
            v *= 0.4f; spinT = Physics.STOMP_SPIN; skid = 0; ev("SPIN", "stomp"); damage(3, 0.10f); return;
        }
        Rival x = rivals.get(k); if (x.shieldT > 0) { x.shieldT = 0; if (w < 0) ev("SHIELD_RIVAL", x.name); return; }
        x.v *= 0.4f; x.spinT = Physics.STOMP_SPIN; x.skid = 0; damageRival(x, 3, 0.10f, w < 0);
        if (!x.human) { x.grudge = w; x.grudgeT = Physics.GRUDGE_T; x.fireWait = Math.min(x.fireWait, 1f); }
    }
    /** Hills: slower up, faster down, more so where the planet pulls hard. */
    private float hillX(float at) { return Math.max(Physics.HILL_UP, Math.min(Physics.HILL_DOWN, 1f - Physics.HILL_X * track.hillSlope(at) * gravity())); }
    /** A rocket that came over a hill flies over whoever hides right behind it. */
    private boolean over(Thing t) { return t.isRocket() && track.shotLift(t.s, t.travelled) > Physics.SHOT_OVER; }
    private boolean wasLifted;

    /** The next Moon pass ahead within `within` board units: {distance to it, the step it needs, 1}, or null. (Ramps ask for nothing.) */
    public float[] rampAhead(float within) {
        for (Track.Segment g : track.segments) {
            if (g.kind != Track.Kind.ORBIT) continue;
            // right at the launch line (or just past it) it still counts as ahead: no last-moment change of step
            if (s >= g.s0 - 1e-4f && s <= g.s0 + 0.03f) return new float[]{0f, g.need, g.kind == Track.Kind.ORBIT ? 1 : 0};
            float d = dist(s, g.s0);
            if (d < 0) d += track.length();
            if (d <= within && !(s >= g.s0 && s <= g.s1)) return new float[]{d, g.need, g.kind == Track.Kind.ORBIT ? 1 : 0};
        }
        return null;
    }

    /** The ghost's place on the track, or null when there is no ghost yet. x = s, y = off, z = spinning. */
    public float[] ghost() {
        if (best == null || !rivals.isEmpty()) return null;
        float gt = Math.min(lapTime() - ghostDelay, best.time);
        float[] g = best.at(Math.max(0, gt));
        return new float[]{g[1], g[2], (g[3] > 0 || ghostSpinT > 0) ? 1 : 0, gt >= best.time ? 1 : 0, g[4]};
    }

    /**
     * Seconds behind the ghost (negative = ahead) at the spot where the ship is now, or NaN with no ghost.
     * Compares this lap's time with the moment the ghost passed this same spot (plus its delays).
     */
    public float gapToGhost() {
        if (best == null || best.trace.size() < 2 || !rivals.isEmpty()) return Float.NaN;
        float ghostAt = Float.NaN;
        for (float[] p : best.trace) if (p[1] >= s) { ghostAt = p[0]; break; }
        if (Float.isNaN(ghostAt)) ghostAt = best.time;
        return lapTime() - (ghostAt + ghostDelay);
    }

    /**
     * Where a crossing's meteorite is now: {off (sideways, 0 = track centre), progress 0..1} or null between passes.
     * It starts well outside the track so it can be seen coming.
     */
    public float[] meteor(Crossing c) {
        float t = (time + c.phase) % Physics.METEOR_PERIOD;
        if (t > Physics.METEOR_CROSS_T || pass(c, time) == c.brokenPass) return null;
        float u = t / Physics.METEOR_CROSS_T;
        return new float[]{c.dir * (-Physics.METEOR_START + 2 * Physics.METEOR_START * u), u};
    }

    /** A crossing meteorite that has just flown out of sight: {off, how long ago}, while its pieces fly; else null (only drawn). */
    public float[] meteorEnd(Crossing c) {
        float a = (time + c.phase) % Physics.METEOR_PERIOD - Physics.METEOR_CROSS_T;
        return a <= 0 || pass(c, time) == c.brokenPass ? null : new float[]{c.dir * Physics.METEOR_START, a};
    }
    private static int pass(Crossing c, float at) { return (int) Math.floor((at + c.phase) / Physics.METEOR_PERIOD); }
    /** A crossing meteorite breaks apart on the first ship it hits (founder, Dec 25). */
    private void breakOn(Crossing c, float mOff) { c.brokenPass = pass(c, time); breaks.add(new float[]{c.s, mOff, 0f}); }
    /** A watching phone gets only the pieces: it finds the meteorite they came from, so that one stops flying there too. */
    public void matchBreaks() { for (float[] b : breaks) for (Crossing c : crossings) if (Math.abs(c.s - b[0]) < 1e-4f) c.brokenPass = pass(c, time - b[2]); }
    private void meteorHits() {
        if (airborne()) return;
        for (Crossing c : crossings) {
            float[] m = meteor(c);
            if (m == null) continue;
            if (Math.abs(dist(s, c.s)) < Physics.HIT_DS * 1.2f && Math.abs(off - m[0]) < Physics.HIT_DOFF) {
                breakOn(c, m[0]);
                if (shieldT > 0) { shieldT = 0; ev("SHIELD", "meteor"); damage(3, 0.10f); continue; }
                knock(c.dir, "METEOR"); damage(3, 0.15f); damage(0, 0.08f);
            }
        }
    }

    /** Hit by a meteorite: knocked one lane the way it was flying, and slowed. */
    private void knock(int dir, String what) {
        int nl = lane + dir;
        if (nl < 0 || nl >= Track.LANES) { nl = lane; v *= 0.7f; }
        lane = nl; off += dir * 0.04f; v *= 0.6f;
        ev("HIT", what);
    }

    // ---------- one frame ----------
    public void step(float dt, Input in) {
        time += dt;
        if (out) { moveThings(dt); stepRivals(dt); return; }   // the player watches: the race goes on without them
        if (falling > 0) { stepFalling(dt, in); return; }
        Track.Segment seg = track.segmentAt(s);
        boolean air = seg.air();
        flight.note(track, s, v, gravity());
        boolean hop = !air && lifted();   // over the top of a hill: as in any flight, the speed stays and steering waits
        if (hop != wasLifted) { ev(hop ? "HOP" : "LAND", hop ? "" : "hill"); wasLifted = hop; }
        air |= hop;
        boolean control = spinT <= 0 && (!air || hop && (in.left || in.right || steerWant != 0) && overMe() >= 0);   // somebody coming down on me: I can slip aside in the air too
        float grip = (gripT > 0 ? Physics.GRIP_X : 1f) * ground(s, time) * (damageOn() ? 1f - 0.5f * Physics.DMG_EFFECT * dmg[1] : 1f);
        boolean ice = terrain.onIce(track, s);

        // speed steps: taps change the step, the ship keeps it; warp is the only way above step 3
        if (in.up) { if (speedStep < Physics.STEP_V.length) { speedStep++; ev("STEP", "up " + speedStep); } else ev("STEP", "top " + speedStep); }
        if (in.down) { if (speedStep > 1) { speedStep--; ev("STEP", "down " + speedStep); } else ev("STEP", "bottom " + speedStep); }
        float target = targetSpeed();
        if (spinT > 0) target = 0;
        // in the air the ship keeps the speed it took off with
        if (!air) {
            if (v < target) v = Math.min(target, v + Physics.ACC * dt * (warpT > 0 ? 2.5f : 1f));
            else if (v > target) v = Math.max(target, v - Physics.BRAKE * (iceT > 0 ? 0.4f : ice ? Terrain.ICE_BRAKE : Climate.brake(climate)) * dt);
        }
        if (v < 0) v = 0;

        // corners: too fast for too long and the ship spins out (slot racing)
        float safe = track.safeSpeed(s, off, grip) * (boostT > 0 ? Physics.BOOST_X : 1f);   // the push of a ramp never throws you off a corner
        overSpeed = v > safe ? (v - safe) / safe : 0;
        if (overSpeed > 0 && spinT <= 0 && !air) {
            float before0 = skid;
            skid += overSpeed * Physics.SKID_RATE * dt;
            if (before0 < Physics.SKID_WARN && skid >= Physics.SKID_WARN) ev("SKID", "");
            if (skid > 1f) { spin("corner"); damage(1, 0.06f); }
        } else skid = Math.max(0, skid - 2f * dt);

        // steering: every tap gets an answer. A lane change, a bump on the outer rail, "slipping",
        // or (in the air or a spin) it waits a moment and happens as soon as the ship can steer.
        if (in.left) { steerWant = 1; steerAge = 0; }
        if (in.right) { steerWant = -1; steerAge = 0; }
        if (steerWant != 0) {
            if (slickT > 0 && !air) { ev("SLIPPING", ""); steerWant = 0; }
            else if (control) {
                int nl = lane + steerWant;
                if (nl < 0 || nl >= Track.LANES) { ev("RAIL", steerWant > 0 ? "left" : "right"); off += steerWant * 0.008f; damage(1, 0.02f); }
                else { lane = nl; ev("LANE", steerWant > 0 ? "left" : "right"); }
                steerWant = 0;
            } else if (!hop && (steerAge += dt) > Physics.STEER_WAIT) { ev("LOST", air ? "air" : "spin"); steerWant = 0; }
        }
        float laneAt = Track.laneOffset(lane), d = laneAt - off, mv = Physics.LANE_SPEED * Climate.steer(climate) * partX(1) * (atHome() ? HOME_STEER : 1f) * (damageOn() ? 1f - Physics.DMG_EFFECT * dmg[1] : 1f) * dt;
        off += Math.abs(d) <= mv ? d : Math.signum(d) * mv;

        // use the held item
        if (in.use) { if (held == null) ev("EMPTY", ""); else if (spinT <= 0) use(); }

        // move
        float before = s;
        s += v * (hop ? glide(-1) : 1f) * dt;
        if (s >= track.length()) { s -= track.length(); finishLap(); }
        Track.Segment now = track.segmentAt(s);
        if (!seg.air() && now.air()) takeOff(now);
        if (falling == 0 && track.segmentAt(before).air() && !now.air()) {
            Track.Segment was = track.segmentAt(before);
            ev("LAND", was.kind == Track.Kind.ORBIT ? "moon" : "");
            if (cleanRamp) { cleanRamp = false; boostT = Physics.BOOST_T; ev("BOOST", ""); }
            if (track.isLeap(was) && boostT > 0) { leaps++; ev("LEAP", "" + leaps); }   // a clean leap: bonus credits in the Grand Prix
        }

        ground(dt, before, control);
        climate(dt);
        timers(dt);
        record(dt);
        ghostFires();
        pickups();
        moveThings(dt);
        hits();
        meteorHits();
        stepRivals(dt);
        stomps(dt);
    }

    // ---------- the planet's ground ----------
    /** Pull, gusts, heat, rings, glue and ice signs, eclipses: what the terrain does this frame. */
    private void ground(float dt, float before, boolean control) {
        if (terrain.zones.isEmpty()) return;
        boolean air = airborne();
        boolean glue = terrain.inGlue(track, s, lane), ice = terrain.onIce(track, s);
        if (glue && !wasGlue) ev("GLUE_ZONE", ""); wasGlue = glue;
        if (ice && !wasIce) ev("ICE_ZONE", ""); wasIce = ice;
        if (terrain.eclipses) {
            int ph = terrain.eclipseStage(time);
            if (ph != eclipsePhase) { if (ph == 1) ev("ECLIPSE_SOON", ""); else if (ph == 2) ev("ECLIPSE", ""); else if (ph == 3) ev("ECLIPSE_END", ""); eclipsePhase = ph; }
        }
        for (Terrain.Zone z : terrain.zones) {
            switch (z.kind) {
                case PULL:
                    if (!air && z.covers(track, s)) {
                        float per = z.signature ? Terrain.PULL_PERIOD_SIGNATURE : Terrain.PULL_PERIOD;
                        // the first push comes soon after you enter (you can see the arrows), then one every period
                        if (z.clock < 0) z.clock = per - Terrain.PULL_FIRST;
                        z.clock += dt;
                        if (z.clock >= per) { z.clock = 0; shove(pullDir(z), "PULLED"); }
                    } else z.clock = -1;
                    break;
                case GUST: {
                    if (air) break;
                    boolean crossed = crossedPoint(before, s, z.s0) || Math.abs(dist(s, z.s0)) < Physics.HIT_DS;
                    int pass = Terrain.pass(z, time);
                    if (crossed && Terrain.gustState(z, time) >= 2f && pass != z.lastPass) {
                        z.lastPass = pass;
                        if (shieldT > 0) { shieldT = 0; ev("SHIELD", "gust"); } else shove(z.dir, "GUST");
                    }
                    break;
                }
                case HEAT: {
                    if (air || z.lane != lane || !z.covers(track, s)) break;
                    int pass = Terrain.pass(z, time);
                    if (Terrain.heatState(z, time) >= 2f && pass != z.lastPass) {
                        z.lastPass = pass;
                        if (shieldT > 0) { shieldT = 0; ev("SHIELD", "heat"); }
                        else { v *= Terrain.HEAT_SLOW; skid = Math.min(0.9f, skid + 0.35f); ev("HEAT", ""); }
                    }
                    break;
                }
                case RINGS: {
                    if (z.lane < 0) {   // the ring road: the planet's ring carries the ship along the straight (step 2 or 3)
                        if (air || !z.covers(track, s)) break;
                        if (speedStep >= 2) { warpT = Math.max(warpT, Terrain.ROAD_PUSH_T); if (z.lastPass != lapsDone) { z.lastPass = lapsDone; ev("RING_ROAD", ""); } }
                        else if (z.lastPass != lapsDone) { z.lastPass = lapsDone; ev("RING_SLOW", ""); }
                        break;
                    }
                    if (z.lane != lane || !crossedPoint(before, s, z.s0)) break;
                    if (z.lastPass == lapsDone) break;
                    z.lastPass = lapsDone;
                    if (speedStep >= 2 && v >= Physics.STEP_V[0] + 0.02f) { warpT = Math.max(warpT, Terrain.RING_BOOST_T); ev("SLING", ""); }
                    else ev("RING_SLOW", "");
                    break;
                }
                default: break;
            }
        }
    }
    // ---------- the Sun over the whole race ----------
    /** Wind and twins for the player's ship, and the pushes on every other ship. */
    private void climate(float dt) {
        if (climate < 0) return;
        if (climate == Climate.WIND && !airborne()) {
            float k = Climate.tail(track, s, time);
            if (Math.abs(k) > 0.9f && speedStep == 3 && time - tailSaid > 24f) { tailSaid = time; ev(k > 0 ? "TAILWIND" : "HEADWIND", ""); }
        }
        if (Climate.beat(climate) == 0) return;
        String what = climate == Climate.WIND ? "WIND" : "TWINS";
        int n = Climate.push(climate, time);
        if (pushSeen < 0) pushSeen = n;
        boolean busy = airborne() || rampAhead(Physics.RAMP_ASK) != null || spinT > 0;
        if (!pushWarned && Climate.untilPush(climate, time) < Climate.WARN) { pushWarned = true; int d = Climate.nextDir(climate, track, s, time); if (d != 0 && !busy) ev(what + "_SOON", d > 0 ? "left" : "right"); }
        if (n == pushSeen) return;
        pushSeen = n; pushWarned = false;
        int dir = climate == Climate.TWINS ? Climate.twinDir(n) : Climate.nextDir(climate, track, s, time);
        if (dir != 0 && !busy) { if (shieldT > 0) { shieldT = 0; ev("SHIELD", what); } else shove(dir, what); }
        // the others feel it too: a friend always, the computer's pilots when they don't hold their line
        for (Rival r : rivals) {
            if (r.out || r.finished() || r.falling > 0 || r.spinT > 0 || track.segmentAt(r.s).air() || rampAt(r.s, Physics.RAMP_ASK) != null) continue;
            if (!r.human && r.rnd.nextFloat() < 0.35f + 0.4f * skillOf(r)) continue;
            int d = climate == Climate.TWINS ? Climate.twinDir(n) : Climate.nextDir(climate, track, r.s, time);
            int nl = r.lane + d; if (d == 0) continue;
            if (nl < 0 || nl >= Track.LANES) r.v *= 0.92f; else if (r.human || !laneTaken(nl, r.s, r)) r.lane = nl;
        }
    }
    /** Did the ship pass point p between `a` and `b` this frame (also across the start line)? */
    private boolean crossedPoint(float a, float b, float p) {
        if (b >= a) return a < p && p <= b;
        return p > a || p <= b;
    }
    /** A push one lane to the ship's left (+1) or right (-1); against the rail it just scrapes. */
    /** Which way a pull zone pulls now: under Albor's twins every zone swaps with them. */
    public int pullDir(Terrain.Zone z) { return climate == Climate.TWINS ? Climate.twinDir(Climate.push(climate, time)) : z.dir; }
    private void shove(int dir, String what) {
        int nl = lane + dir;
        if (nl < 0 || nl >= Track.LANES) { off += dir * 0.006f; v *= 0.92f; ev(what, "rail"); }
        else { lane = nl; ev(what, dir > 0 ? "left" : "right"); }
    }

    /** The speed window of a ramp: {lowest, highest} speed that lands. */
    public static float[] rampWindow(int need) {
        float lo = Physics.STEP_V[need - 1] - Physics.RAMP_LOW;
        float hi = need < Physics.STEP_V.length ? Physics.STEP_V[need] - Physics.RAMP_HIGH : Physics.WARP_V - Physics.RAMP_HIGH;
        return new float[]{lo, hi};
    }

    /** A Moon pass is stricter than a ramp: a narrower speed window round the step's own speed. */
    public static float[] moonWindow(int need) {
        float lo = Physics.STEP_V[need - 1] - Physics.MOON_LOW;
        float hi = need < Physics.STEP_V.length ? Physics.STEP_V[need] - Physics.MOON_HIGH : 9f;   // full speed: nothing is too fast, not even Warp
        return new float[]{lo, hi};
    }

    private void takeOff(Track.Segment ramp) {
        boolean moon = ramp.kind == Track.Kind.ORBIT;
        ev(moon ? "MOON" : "JUMP", ramp.need > 0 ? "step " + ramp.need : "");
        if (ramp.need <= 0) return;
        float[] w = moon ? moonWindow(ramp.need) : rampWindow(ramp.need);
        if (!moon) { cleanRamp = v >= w[0] && v <= w[1]; return; }   // a ramp always lands
        if (v < w[0]) { falling = 3; ev("FALL", "moon_in"); }
        else if (v > w[1]) { falling = 4; ev("FALL", "moon_out"); }
        if (falling > 0) { fallT = 0; drop = 0; fallRamp = ramp; steerWant = 0; skid = 0; autoMissRamp = false; if (moon) autoMissMoon = false; }
    }

    /** Off the ramp: too slow drops short of the landing, too fast flies past it and off the side. Then put back. */
    private void stepFalling(float dt, Input in) {
        if (in.up) { if (speedStep < Physics.STEP_V.length) { speedStep++; ev("STEP", "up " + speedStep); } else ev("STEP", "top " + speedStep); }
        if (in.down) { if (speedStep > 1) { speedStep--; ev("STEP", "down " + speedStep); } else ev("STEP", "bottom " + speedStep); }
        fallT += dt;
        Track.Segment g = fallRamp;
        if (falling >= 3) {
            // a Moon pass gone wrong. The Moon is on the inside of the turn (+off = the game's left)
            float inward = track.kappa(g.s0 + 0.01f) >= 0 ? 1f : -1f;
            if (g.vertical) {
                // straight up: too slow and the ship climbs a little, then drops back
                float stopAt = g.s0 + (g.s1 - g.s0) * 0.22f;
                if (s < stopAt) s = Math.min(stopAt, s + v * 0.8f * dt);
                float t = Math.max(0, fallT - 0.45f); drop = 0.5f * Physics.FALL_G * 0.6f * t * t;
            } else if (falling == 3) {
                // too slow: the orbit shrinks, the ship spirals into the Moon
                float stopAt = g.s0 + (g.s1 - g.s0) * 0.45f;
                if (s < stopAt) s = Math.min(stopAt, s + v * 0.8f * dt);
                off += inward * 0.21f * dt * (1f + fallT);
                if (fallT > 0.9f && fallT - dt <= 0.9f) ev("CRASH", "moon");
            } else {
                // too fast: it breaks out of the orbit and drifts off into space
                s = Math.min(g.s1 + 0.15f, s + v * dt);
                off -= inward * 0.50f * dt; drop = -0.05f * fallT;
            }
        } else if (falling == 1) {
            // carries on along the flight, slower, then can't reach the landing
            float stopAt = g.s0 + (g.s1 - g.s0) * 0.75f;
            if (s < stopAt) s = Math.min(stopAt, s + v * 0.7f * dt);
            float t = Math.max(0, fallT - 0.12f); drop = 0.5f * Physics.FALL_G * t * t;
        } else {
            // flies over the landing and off the side of the track
            s = track.wrap(s + v * dt);
            off += (off >= 0 ? 1 : -1) * 0.35f * dt;
            float t = Math.max(0, fallT - 0.30f); drop = 0.5f * Physics.FALL_G * t * t - 0.04f * Math.min(fallT, 0.3f) / 0.3f;
        }
        if (fallT >= Physics.FALL_T) {
            // put back before the ramp, at the start of its run-up, standing still: time to pick the right step and get up to speed
            s = track.wrap(returnPoint(g)); lane = Track.MID; off = Track.laneOffset(lane); v = 0; drop = 0; falling = 0; fallRamp = null; skid = 0;
            ev("BACK", "");
        }
        timers(dt);
        record(dt);
        ghostFires();
        moveThings(dt);
        stepRivals(dt);
    }

    /**
     * Where the ship comes back after falling off a ramp: before the ramp AND before the game asks for the ramp's
     * step (RAMP_ASK), with a little room to spare, so the player can choose the step again in time.
     * Never back over the start line (that would count a lap again), never in the air.
     */
    public float returnPoint(Track.Segment ramp) {
        float r = ramp.s0 - Physics.RAMP_ASK - 0.12f;
        if (r < 0.06f) r = Math.min(0.06f, Math.max(0.02f, ramp.s0 - 0.3f));
        while (r > 0.02f && track.segmentAt(r).air()) r -= 0.04f;
        return Math.max(0.02f, r);
    }

    /** Tests and the guided lap: put a hazard lying on the track (it comes back every lap). */
    public void addHazard(Item k, float at, int lane) {
        placedHazards.add(new Thing(k, Owner.TRACK, at, Track.laneOffset(lane), 0, 0));
        Thing c = new Thing(k, Owner.TRACK, at, Track.laneOffset(lane), 0, 0); c.stopped = true; things.add(c);
    }
    public void addPickup(Item k, float at, int lane) { pickups.add(new Pickup(k, at, lane)); }
    public void addCrossing(float at, float phase, int dir) { crossings.add(new Crossing(at, phase, dir)); }

    /** Put the ship back at `at` standing still (the guided lap uses this to try a lesson again). */
    public void putBack(float at) {
        s = track.wrap(at); v = 0; spinT = 0; slickT = 0; glueT = 0; iceT = 0; skid = 0; falling = 0; drop = 0; fallRamp = null;
        lane = Track.MID; off = Track.laneOffset(lane); steerWant = 0;
        things.removeIf(t -> t.owner == Owner.PLAYER);
        for (Pickup p : pickups) p.taken = false;
        ev("BACK", "lesson");
    }

    private void timers(float dt) {
        spinT = Math.max(0, spinT - dt); slickT = Math.max(0, slickT - dt); glueT = Math.max(0, glueT - dt);
        iceT = Math.max(0, iceT - dt); gripT = Math.max(0, gripT - dt);
        if (warpT > 0) { warpT = Math.max(0, warpT - dt); if (warpT == 0) ev("WARP_END", ""); }
        shieldT = Math.max(0, shieldT - dt); slowTimeT = Math.max(0, slowTimeT - dt); boostT = Math.max(0, boostT - dt);
        if (ghostSlowT > 0) { ghostDelay += dt * Physics.SLOW_GHOST_RATE; ghostSlowT = Math.max(0, ghostSlowT - dt); }
        ghostSpinT = Math.max(0, ghostSpinT - dt);
    }

    private void record(float dt) {
        // about 30 times a second is plenty
        recordT += dt;
        if (recordT >= 1 / 30f || current.trace.isEmpty()) { recordT = 0; current.trace.add(new float[]{lapTime(), s, off, spinT > 0 ? 1 : 0, drop}); }
    }

    private void spin(String why) {
        boolean corner = why.equals("corner");
        v = corner ? 0 : v * 0.25f; spinT = corner ? Physics.CORNER_SPIN_T : Physics.SPIN_T; skid = 0; ev("SPIN", why);
    }

    private void use() {
        Item k = held; held = null;
        switch (k) {
            case WARP: warpT = Physics.WARP_T; ev("USE", k.name()); break;
            case SHIELD: shieldT = Physics.SHIELD_T * partX(3) * (damageOn() ? 1f - Physics.DMG_EFFECT * dmg[3] : 1f); ev("USE", k.name()); break;
            case GRIP: gripT = Physics.GRIP_T; ev("USE", k.name()); break;
            case SLOW_GHOST: if (!rivals.isEmpty()) slowTimeT = Physics.SLOW_TIME_T; else if (best != null) ghostSlowT = Physics.SLOW_GHOST_T; ev("USE", k.name()); break;
            default: fire(k, Owner.PLAYER, s, off, v);
        }
    }

    private void fire(Item k, Owner o, float fs, float foff, float fv) { fire(k, o, fs, foff, fv, 1f); }
    /** rivalWx: a friend's ship fires with their own Weapons part (computer rivals: 1). */
    private void fire(Item k, Owner o, float fs, float foff, float fv, float rivalWx) {
        float wx = o == Owner.PLAYER ? myWeapons() : rivalWx, sp = fv + shotSpeed(k) * wx;
        Thing t;
        if (dropsBehind(k)) {
            // oil plasma, ice and glue are dropped on the track behind the ship, for the ones following (founder)
            t = new Thing(k, o, track.wrap(fs - 0.05f), foff, 0, 0); t.stopped = true;
        } else t = new Thing(k, o, track.wrap(fs + 0.035f), foff, sp, 0);
        things.add(t);
        if (o == Owner.PLAYER) current.fires.add(new float[]{lapTime(), k.ordinal(), fs, foff, fv});
        ev(o == Owner.PLAYER ? "FIRE" : o == Owner.RIVAL ? "RIVAL_FIRE" : "GHOST_FIRE", k.name());
        if (t.stopped) { ev("STOP", k.name()); if (o == Owner.PLAYER) capPlayerHazards(); }
    }
    /** Pools are dropped behind; the meteor rock and rockets are thrown ahead. */
    public static boolean dropsBehind(Item k) { return k == Item.SLICK || k == Item.ICE || k == Item.GLUE; }

    private void ghostFires() {
        if (best == null || !rivals.isEmpty()) return;
        float gt = lapTime() - ghostDelay;
        while (ghostFired < best.fires.size() && best.fires.get(ghostFired)[0] <= gt) {
            float[] f = best.fires.get(ghostFired++);
            float[] g = ghost();
            // the ghost fires from where it is now (it may have been delayed), the same shot as before
            fire(Item.values()[(int) f[1]], Owner.GHOST, g[0], f[3], f[4]);
        }
    }

    private void pickups() {
        if (held != null) return;
        for (Pickup p : pickups) {
            if (p.taken) continue;
            if (Math.abs(dist(s, p.s)) < Physics.HIT_DS && Math.abs(off - Track.laneOffset(p.lane)) < Physics.HIT_DOFF) {
                p.taken = true; held = p.kind; ev("PICKUP", p.kind.name()); return;
            }
        }
    }

    private void moveThings(float dt) {
        for (int i = blasts.size() - 1; i >= 0; i--) { float[] b = blasts.get(i); b[2] += dt; if (b[2] > BLAST_T) blasts.remove(i); }
        for (int i = breaks.size() - 1; i >= 0; i--) { float[] b = breaks.get(i); b[2] += dt; if (b[2] > BREAK_T) breaks.remove(i); }
        for (int i = pops.size() - 1; i >= 0; i--) { float[] b = pops.get(i); b[2] += dt; if (b[2] > POP_T) pops.remove(i); }
        for (int i = things.size() - 1; i >= 0; i--) {
            Thing t = things.get(i);
            t.age += dt;
            if (t.stopped) continue;
            int was = t.bounces; boolean end = advance(t, dt);
            if (t.bounces > was && t.owner == Owner.PLAYER) ev("BUMP", t.kind.name());
            // a rocket goes off on the first peril it meets (its blast clears the ones around); a rock rolls on and sweeps them away
            if (t.owner != Owner.GHOST) for (Thing p : things) if (meets(t, p)) { if (t.isRocket()) end = true; else toClear.add(p); }
            if (end) { things.remove(i); if (t.isRocket()) explode(t, null, false); else breakUp(t); }
        }
        clearShot();
    }
    /** A flying rocket or rock, one step on; true when its flight is over (a ramp, the rail, no speed or range left). */
    private boolean advance(Thing t, float dt) {
        fly(t, dt);
        if (track.segmentAt(t.s).air()) return true;
        float side = Math.signum(t.off); boolean rail = Math.abs(t.off) > RAIL; if (rail) t.off = side * RAIL;
        if (t.isRocket()) return rail || t.travelled > Physics.ROCKET_RANGE;
        // a thrown rock: bounces off the side rails three times; a fourth rail, or running out of speed, breaks it apart
        if (rail) {
            if (t.bounces >= Physics.ROCK_BOUNCES) return true;
            t.bounces++; t.dir = -side * Math.max(0.5f, Math.min(1.0f, Math.abs(t.dir))); t.v *= 0.9f;   // never flatter than half a radian: a bounce has to be seen
        }
        t.v -= Physics.SHOT_FRICTION * dt;
        return t.v < Physics.SHOT_STOP;
    }

    // ---------- the player's aim (founder, Dec 25): where the rocket or rock they carry would fly ----------
    /** The ship a shot fired this moment would hit (a rival's index), or -1. Filled by aimLine(). */
    public int aimHit = -1;
    /** The nearest ship ahead that a shot could reach at all (a rival's index), or -1: the line has seen it, the moment may not be right yet. */
    public int aimNear = -1;
    /** The perils that shot would clear. */
    public final List<Thing> aimPerils = new ArrayList<>();
    /** The flight of the shot the player carries, as {s, off} points from the nose on; null when there is nothing to aim. */
    public List<float[]> aimLine() {
        aimHit = -1; aimNear = -1; aimPerils.clear();
        if (held != Item.ROCKET && held != Item.METEOR || airborne() || out || spinT > 0 || finishTime >= 0) return null;
        Thing t = new Thing(held, Owner.PLAYER, track.wrap(s + 0.035f), off, v + shotSpeed(held) * myWeapons(), 0);
        float near = Physics.ROCKET_RANGE;
        for (int k = 0; k < rivals.size(); k++) { Rival r = rivals.get(k); float d = dist(s, r.s); if (!r.out && !r.airborne(track) && d > 0.02f && d < near) { near = d; aimNear = k; } }
        List<float[]> l = new ArrayList<>(); l.add(new float[]{t.s, t.off}); float dt = 1 / 60f;
        for (int i = 1; i < 240; i++) {
            boolean end = advance(t, dt); if (i % 2 == 0 || end) l.add(new float[]{t.s, t.off});
            for (Thing p : things) if (meets(t, p) && !aimPerils.contains(p)) { aimPerils.add(p); if (t.isRocket() && !end) { end = true; if (i % 2 != 0) l.add(new float[]{t.s, t.off}); } }
            if (end || t.travelled > 1.6f) break;
            for (int k = 0; k < rivals.size(); k++) { Rival r = rivals.get(k);
                if (r.out || r.spinT > 0 || r.airborne(track) || over(t) || Math.abs(r.off - t.off) >= Physics.HIT_DOFF || Math.abs(dist(track.wrap(r.s + r.v * dt * i), t.s)) >= Physics.HIT_DS) continue;
                aimHit = k; l.add(new float[]{t.s, t.off}); aimBlast(t); return l; }
        }
        aimBlast(t); return l;
    }
    /** ...and the perils around the place where the rocket goes off. */
    private void aimBlast(Thing t) { if (t.isRocket()) for (Thing p : things) if (isPeril(p) && inBlast(t, p.s, p.off) && !aimPerils.contains(p)) aimPerils.add(p); }
    private static float shotSpeed(Item k) { return k == Item.ROCKET ? Physics.ROCKET_SPEED : Physics.SHOT_SPEED; }
    private float myWeapons() { return partX(2) * (damageOn() ? 1f - Physics.DMG_EFFECT * dmg[2] : 1f); }
    /** Direct hits with a rocket that crossed at least one lane on its way (bonus credits in the Grand Prix, like a clean leap). */
    public int bends;

    // ---------- the rivals' fights ----------
    /** The player being aimed at (as Rival.lockT / lockBy). */
    public float lockT; public int lockBy = -1;
    private float quietUntil;
    /** Aim at, or drop a pool for, any ship; the one that hit this pilot first of all. */
    private void fight(Rival r, float dt) {
        r.grudgeT -= dt; if (r.grudgeT <= 0) r.grudge = Rival.NOBODY;
        boolean can = r.held != null && !r.airborne(track) && r.spinT <= 0 && !r.finished() && !r.out;
        if (!can) { r.aimAt = Rival.NOBODY; return; }
        if (r.aimAt != Rival.NOBODY) {
            int w = r.aimAt; r.aimT += dt; float ahead = open(w) ? dist(r.s, sOf(w)) : 9;
            if (ahead < 0.05f || ahead > 0.60f || r.aimT > Physics.LOCK_T + 3f) { r.aimAt = Rival.NOBODY; r.fireWait = 1.5f; return; }   // out of reach, or it kept out of the line
            mark(w, Math.min(1f, r.aimT / Physics.LOCK_T), rivals.indexOf(r));
            if (r.aimT >= Physics.LOCK_T && Math.abs(offOf(w) - shotOff(r, ahead, vOf(w))) < Physics.HIT_DOFF * 0.8f) { shoot(r, w); r.aimAt = Rival.NOBODY; }
            return;
        }
        boolean angry = r.grudge != Rival.NOBODY;
        if (r.fireWait > 0 || r.rnd.nextFloat() > (0.6f + r.aggression) * (1f + 0.5f * season) * (angry ? 3f : 1f) * dt) return;
        // late in the season they leave each other alone more and more (their fights slow them all down, which made the last races easy)
        boolean onlyMe = r.rnd.nextFloat() < 0.92f * season;
        boolean drop = dropsBehind(r.held); int best = Rival.NOBODY; float near = 9;
        for (int w = -1; w < rivals.size(); w++) {
            if (w >= 0 && rivals.get(w) == r || !open(w) || w < 0 && time < quietUntil || w >= 0 && onlyMe && w != r.grudge) continue;
            float d = drop ? dist(sOf(w), r.s) : dist(r.s, sOf(w));
            if (d < 0.08f || d > (drop ? 0.35f : 0.45f) || drop && Math.abs(offOf(w) - r.off) > Track.LANE_W * 1.1f) continue;
            if (w == r.grudge) d -= 5; if (d < near) { near = d; best = w; }
        }
        if (best == Rival.NOBODY) return;
        if (drop) shoot(r, best); else { r.aimAt = best; r.aimT = 0; if (best < 0) quietUntil = time + quiet(); }
    }
    private float quiet() { return Physics.QUIET_T * (1f - 0.4f * season); }
    private void shoot(Rival r, int w) {
        fire(r.held, Owner.RIVAL, r.s, r.off, r.v, r.partX(2)); things.get(things.size() - 1).by = r; r.held = null; r.fireWait = 6f - 3f * season;
        if (w < 0) { quietUntil = time + quiet(); ev("AT_ME", r.name); }
    }
    private void mark(int w, float k, int by) { if (w < 0) { if (k >= lockT) { lockT = k; lockBy = by; } } else { Rival x = rivals.get(w); if (k >= x.lockT) { x.lockT = k; x.lockBy = by; } } }
    /** Somebody was hit: they go after whoever did it. */
    private void grudge(Rival r, Thing t) {
        int w = t.owner == Owner.PLAYER ? -1 : t.by != null ? rivals.indexOf(t.by) : Rival.NOBODY;
        if (r.human || w == Rival.NOBODY || w >= 0 && rivals.get(w) == r) return;
        r.grudge = w; r.grudgeT = Physics.GRUDGE_T; r.fireWait = Math.min(r.fireWait, 1f); if (w < 0) ev("GRUDGE", r.name); else ev("RIVAL_HITS", t.by.name + " > " + r.name);
    }
    private boolean open(int w) { if (w < 0) return !out && finishTime < 0 && !airborne() && spinT <= 0; Rival x = rivals.get(w); return !x.out && !x.finished() && !x.airborne(track) && x.spinT <= 0; }
    private float sOf(int w) { return w < 0 ? s : rivals.get(w).s; }
    private float offOf(int w) { return w < 0 ? off : rivals.get(w).off; }
    private float vOf(int w) { return w < 0 ? v : rivals.get(w).v; }
    /** How far across this rival's shot will be when it reaches a ship `ahead` that drives at tv; far off the road if it never gets there. */
    private float shotOff(Rival r, float ahead, float tv) {
        Thing t = new Thing(r.held, Owner.RIVAL, track.wrap(r.s + 0.035f), r.off, r.v + shotSpeed(r.held), 0); float gap = ahead - 0.035f;
        for (int i = 0; i < 150 && gap > 0; i++) { float s0 = t.s; if (advance(t, 0.02f)) return 9f; gap -= dist(s0, t.s) - tv * 0.02f; }
        return gap > 0 ? 9f : t.off;
    }
    private static final float RAIL = Track.HALF_W - 0.012f;

    /**
     * Rockets and thrown rocks fly in a straight line over the board (founder, Dec 25): the road turns away under them, so fired into
     * a corner they cross the lanes towards its outside.
     */
    private void fly(Thing t, float dt) {
        int n = Math.max(1, (int) Math.ceil(t.v * dt / 0.004f)); float step = t.v * dt / n;   // small steps: in a tight corner one big one strays half a lane
        for (int i = 0; i < n; i++) {
            float k = track.kappa(t.s), ds = step * (float) Math.cos(t.dir) / Math.max(0.25f, 1f - k * t.off), mid = t.dir - k * ds / 2;
            ds = step * (float) Math.cos(mid) / Math.max(0.25f, 1f - k * (t.off + step * (float) Math.sin(mid) / 2));
            t.off += step * (float) Math.sin(mid); t.dir -= k * ds; t.s = track.wrap(t.s + ds);
        }
        t.travelled += t.v * dt;
    }

    /** A rocket goes off: the ship it struck (`hit`, or the player) is dealt with by the caller; ships within one lane take half of it. */
    private void explode(Thing t, Rival hit, boolean hitMe) {
        blast(t.s, t.off);
        for (Thing p : things) if (isPeril(p) && inBlast(t, p.s, p.off)) toClear.add(p);
        boolean byP = t.owner == Owner.PLAYER;
        for (Rival r : rivals) {
            if (r == hit || r == t.by || r.out || r.spinT > 0 || r.airborne(track) || !inBlast(t, r.s, r.off)) continue;
            if (r.shieldT > 0) { r.shieldT = 0; if (byP) ev("SHIELD_RIVAL", r.name); continue; }
            grudge(r, t); r.spinT = Physics.SPIN_T / 2; r.v *= 0.625f; damageRival(r, 0, 0.125f, byP); damageRival(r, 2, 0.04f, byP);
            if (byP) ev("HIT_RIVAL", r.name);
        }
        if (hitMe || byP || out || spinT > 0 || airborne() || !inBlast(t, s, off)) return;
        if (shieldT > 0) { shieldT = 0; ev("SHIELD", "ROCKET"); return; }
        v *= 0.625f; spinT = Physics.SPIN_T / 2; skid = 0; ev("SPIN", "blast"); damage(0, 0.125f); damage(2, 0.04f);
    }
    private boolean inBlast(Thing t, float ss, float so) { return Math.abs(dist(t.s, ss)) < Physics.SPLASH && Math.abs(t.off - so) < Physics.SPLASH; }

    private void capPlayerHazards() {
        int n = 0;
        for (Thing t : things) if (t.owner == Owner.PLAYER && t.stopped) n++;
        for (int i = 0; i < things.size() && n > Physics.MAX_PLAYER_HAZARDS; i++) {
            Thing t = things.get(i);
            if (t.owner == Owner.PLAYER && t.stopped) { things.remove(i--); n--; }
        }
    }

    private void hits() {
        float[] g = ghost();
        for (int i = things.size() - 1; i >= 0; i--) {
            Thing t = things.get(i);
            // the player's rockets can hit the ghost
            if (t.owner == Owner.PLAYER && t.isRocket() && g != null && g[3] == 0
                && Math.abs(dist(g[0], t.s)) < Physics.HIT_DS * 1.3f && Math.abs(g[1] - t.off) < Physics.HIT_DOFF * 1.1f) {
                things.remove(i); blast(t.s, t.off); ghostDelay += Physics.GHOST_HIT_DELAY; ghostSpinT = 0.9f; ev("HIT_GHOST", "rocket"); continue;
            }
            // a player's own shot can't hit them in the first moment after firing
            if (t.owner == Owner.PLAYER && !t.stopped && t.age < 0.6f) continue;
            if (t.owner == Owner.PLAYER && t.isRocket()) continue;
            if (airborne() || over(t)) continue;
            if (Math.abs(dist(s, t.s)) < Physics.HIT_DS && Math.abs(off - t.off) < Physics.HIT_DOFF) {
                things.remove(i);
                if (shieldT > 0) { shieldT = 0; ev("SHIELD", t.kind.name()); if (t.isRocket()) explode(t, null, true); continue; }
                hitBy(t);
            }
        }
    }

    private void hitBy(Thing t) {
        boolean grip = gripT > 0;
        switch (t.kind) {
            case SLICK:
                if (grip) { ev("GRIP_SAVED", "slick"); return; }
                slickT = Physics.SLICK_T; v *= 0.85f; ev("HIT", "SLICK"); damage(1, 0.15f); break;
            case ICE:
                if (grip) { ev("GRIP_SAVED", "ice"); return; }
                iceT = Physics.ICE_T;
                // slide one lane toward the outside of the corner (to the right on a straight)
                int dir = track.kappa(s) < 0 ? 1 : -1;
                int nd = lane + dir;
                if (nd >= 0 && nd < Track.LANES) lane = nd; else v *= 0.8f; // already on the edge: scrapes the rail
                ev("HIT", "ICE"); damage(1, 0.12f); break;
            case GLUE: glueT = Physics.GLUE_T; ev("HIT", "GLUE"); damage(0, 0.10f); break;
            case METEOR: breakUp(t); knock(t.off > off ? -1 : 1, "METEOR"); damage(3, 0.15f); damage(0, 0.08f); break;
            case ROCKET: if (aroundBend(t) && t.by != null) t.by.bends++; explode(t, null, true); spin("rocket"); damage(0, 0.25f); damage(2, 0.08f); break;
            default: break;
        }
    }

    /** The exact moment a ship crossed the line, when it is already `past` metres beyond it (two ships can cross within one step). */
    private float crossed(float past, float v) { return v > 0.01f ? time - Math.min(past / v, 0.1f) : time; }
    private boolean atLine;
    private void finishNow() { atLine = false; finishPlace = place(); ev("FINISH", String.valueOf(finishPlace)); }

    private void finishLap() {
        float lt = lapTime();
        current.time = lt;
        lapsDone++;
        lastLapTime = lt;
        if (best == null) { lastBeatGhost = null; best = current; ev("LAP", "first " + fmt(lt)); }
        else {
            boolean beat = lt < best.time + ghostDelay;
            lastBeatGhost = beat;
            ev("LAP", (beat ? "beat " : "lost ") + fmt(lt) + " vs " + fmt(best.time + ghostDelay));
            if (lt < best.time) { best = current; ev("BEST", fmt(lt)); }
        }
        if (raceLaps > 0 && lapsDone >= raceLaps && finishTime < 0) {
            finishTime = crossed(s, v); atLine = true;
            if (rivals.isEmpty()) finishNow();   // with rivals: after they moved too, one may have crossed a hair earlier in this same step
        }
        if (damageOn() && hull() > 0.01f) { for (int i = 0; i < 4; i++) dmg[i] *= 1f - Physics.REPAIR; ev("REPAIR", ""); }
        current = new Lap();
        lapStart = time; ghostDelay = 0; ghostSlowT = 0; ghostSpinT = 0; ghostFired = 0;
        resetLapItems();
    }

    /**
     * How fast the whole race runs (founder, Dec 23 2026: "We need faster ships", 50% faster). The app steps the race this much
     * quicker, so ships, corners, ramps, rivals and hazards keep their balance; every rule and test here stays in race seconds.
     * 1.5 until 0.76; 1.4 times that since the tracks grew ("it needs more speed", Dec 25). Warnings and signs got longer by the same
     * 1.4, so the player has as much time to act on them as before.
     */
    public static final float PACE = 2.1f;
    /** The pace this race was run at (a watched or saved race keeps the one of its time: 1.5 until 0.76). */
    public volatile float pace = PACE;
    /** A race time as the player's own watch shows it. */
    public static String clock(float t) { return fmt(t / PACE); }
    public static String fmt(float t) { return String.format(java.util.Locale.US, "%.2f", t); }

    // ---------- a simple driver, for tests and the demo ----------
    /** Drives sensibly: picks the highest step that the corners ahead allow, stays on the outer lane, uses items at once. */
    public Input autopilot(Input in) {
        in.clear();
        float grip0 = gripT > 0 ? Physics.GRIP_X : 1f, limit = Float.MAX_VALUE;
        for (float a = 0; a <= 0.25f; a += 0.02f) {
            float sp = track.safeSpeed(s + a, off, grip0 * ground(s + a, time + a / Math.max(v, 0.1f)));
            limit = Math.min(limit, (float) Math.sqrt(sp * sp + 2 * Physics.BRAKE * Climate.brake(climate) * 0.6f * a));
        }
        int want = 1;
        for (int i = 0; i < Physics.STEP_V.length; i++) if (Physics.STEP_V[i] * Climate.speed(climate, track, s, time) <= limit * 0.97f) want = i + 1;
        // a ramp coming: be on its step in time
        float[] ramp = rampAhead(0.45f);
        if (ramp != null) { int need = (int) ramp[1]; boolean miss = autoMissRamp || (autoMissMoon && ramp.length > 2 && ramp[2] > 0.5f); want = miss ? (need == 1 ? 2 : need - 1) : need; }
        if (track.segmentAt(s).air()) want = speedStep;   // in the air the step can't help; don't touch it
        if (want > speedStep) in.up = true; else if (want < speedStep) in.down = true;
        in.use = held != null && !(held == Item.WARP && rampAhead(0.9f) != null);
        // glue pools and heat lanes ahead on this lane: move over (the outer lanes first)
        if (!terrain.zones.isEmpty() && !airborne()) {
            boolean bad = false;
            for (float a = 0; a <= 0.3f && !bad; a += 0.03f) for (Terrain.Zone z : terrain.zones)
                if ((z.kind == Cosmos.Twist.GLUE || z.kind == Cosmos.Twist.HEAT) && z.lane == lane && z.covers(track, s + a)) { bad = true; break; }
            if (bad) { if (lane < Track.LANES - 1) in.left = true; else in.right = true; }
        }
        // someone aims at me and their shot would hit: change lanes
        if (lockT > 0.5f && lockBy >= 0 && lockBy < rivals.size() && !airborne() && !in.left && !in.right) {
            Rival r = rivals.get(lockBy);
            if (r.held != null && Math.abs(off - shotOff(r, dist(r.s, s), v)) < Physics.HIT_DOFF * 1.2f) {
                if (lane < Track.LANES - 1 && !laneTaken(lane + 1, s, null) && !laneDanger(lane + 1, s, 0.22f)) in.left = true;
                else if (lane > 0 && !laneTaken(lane - 1, s, null) && !laneDanger(lane - 1, s, 0.22f)) in.right = true;
            }
        }
        // somebody is about to come down on me: move over
        if (!rivals.isEmpty() && !airborne() && !in.left && !in.right && overMe() >= 0) {
            if (lane < Track.LANES - 1 && !laneTaken(lane + 1, s, null) && !laneDanger(lane + 1, s, 0.22f)) in.left = true;
            else if (lane > 0 && !laneTaken(lane - 1, s, null) && !laneDanger(lane - 1, s, 0.22f)) in.right = true;
        }
        // a hazard lying ahead in this lane (only in races with rivals: the ghost tests keep their old driver)
        if (!rivals.isEmpty() && !airborne() && !in.left && !in.right && laneDanger(lane, s, 0.22f)) {
            boolean l = lane < Track.LANES - 1 && !laneDanger(lane + 1, s, 0.22f) && !laneTaken(lane + 1, s, null);
            boolean rt = lane > 0 && !laneDanger(lane - 1, s, 0.22f) && !laneTaken(lane - 1, s, null);
            if (l) in.left = true; else if (rt) in.right = true;
        }
        // a slower ship ahead in this lane: move over to a free lane
        if (!rivals.isEmpty() && !airborne() && !in.left && !in.right) {
            float o = Track.laneOffset(lane);
            for (Rival r : rivals) {
                float a = dist(s, r.s);
                if (r.falling == 0 && a > 0 && a < 0.12f && Math.abs(r.off - o) < SIDE && r.v < v + 0.02f) {
                    boolean l = lane < Track.LANES - 1 && !laneTaken(lane + 1, s, null), rt = lane > 0 && !laneTaken(lane - 1, s, null);
                    if (l && (!rt || lane == 0)) in.left = true; else if (rt) in.right = true;
                    break;
                }
            }
        }
        return in;
    }
}
