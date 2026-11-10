package com.metavitae.impossiblerace.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * A time trial against your own ghost. Call step(dt, input) every frame.
 * The first lap has no ghost and sets the time to beat; every lap after races the best lap so far.
 * Pickups and track hazards sit at the same spots every lap, so the ghost race is fair.
 */
public final class Race {
    public enum Owner { PLAYER, GHOST, TRACK }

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
        public float s, off, v, latV, travelled, age;
        public boolean stopped;
        Thing(Item kind, Owner owner, float s, float off, float v, float latV) {
            this.kind = kind; this.owner = owner; this.s = s; this.off = off; this.v = v; this.latV = latV;
        }
        public boolean isRocket() { return kind == Item.ROCKET; }
    }

    /** A meteorite crossing: at this spot a meteorite flies across the track every few seconds, always at the same moments. */
    public static final class Crossing {
        public final float s, phase; public final int dir; int lastHitPass = -1;
        Crossing(float s, float phase, int dir) { this.s = s; this.phase = phase; this.dir = dir; }
    }

    public static final class Pickup {
        public final Item kind; public final float s; public final int lane; public boolean taken;
        Pickup(Item kind, float s, int lane) { this.kind = kind; this.s = s; this.lane = lane; }
    }

    /** One recorded lap: where the ship was and what it fired. */
    public static final class Lap {
        public final List<float[]> trace = new ArrayList<>(); // t, s, off, spinning(0/1), drop (falling)
        public final List<float[]> fires = new ArrayList<>(); // t, item ordinal, s, off, v, latV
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
    // the ship
    public float s, v, off; public int lane = 0; public Item held;
    /** The chosen speed step, 1 to 3. */
    public int speedStep = 1;
    public float spinT, slickT, glueT, iceT, gripT, warpT, shieldT, skid, overSpeed;
    /** Falling off a ramp: 0 = not falling, 1 = too slow (fell short), 2 = too fast (flew past). */
    public int falling; public float fallT, drop;
    private Track.Segment fallRamp;
    /** Tests only: the autopilot takes the next ramp on the wrong step (to see a fall). Cleared by the fall. */
    public boolean autoMissRamp;
    /** A steering tap waiting for the ship to be able to steer: +1 left, -1 right, 0 none. */
    private int steerWant; private float steerAge;
    // the race
    public float time, lapStart; public int lapsDone;
    public Lap best, current = new Lap();
    public float lastLapTime = -1, ghostDelay, ghostSlowT, ghostSpinT; private int ghostFired;
    public Boolean lastBeatGhost; // null on the first lap
    public final List<Thing> things = new ArrayList<>();
    public final List<Pickup> pickups = new ArrayList<>();
    public final List<Crossing> crossings = new ArrayList<>();
    private final List<Thing> placedHazards = new ArrayList<>();
    public final List<Event> events = new ArrayList<>();
    private int shotsFired;
    private float recordT;

    /** The planet's ground (twists); Terrain.NONE for a plain track. */
    public final Terrain terrain;
    private boolean wasGlue, wasIce; private int eclipsePhase;

    public Race(Track track) { this(track, Terrain.NONE); }
    public Race(Track track, Terrain terrain) {
        this.track = track; this.terrain = terrain == null ? Terrain.NONE : terrain;
        off = Track.laneOffset(lane);
        placeItems();
        resetLapItems();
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
        pick(Item.WARP, "Start straight", 0.40f, 2);
        pick(Item.SLICK, "Long side", 0.35f, 1);
        pick(Item.ICE, "Back straight", 0.25f, 0);
        pick(Item.SHIELD, "Back straight", 0.25f, 2);
        pick(Item.GRIP, "Floor 2 entry", 0.50f, 0);
        pick(Item.GLUE, "Floor 2 straight", 0.30f, 1);
        pick(Item.ROCKET, "Floor 2 straight", 0.30f, 2);
        pick(Item.METEOR, "Top straight", 0.40f, 2);
        pick(Item.SLOW_GHOST, "Top straight", 0.40f, 0);
        hazard(Item.SLICK, "Long side", 0.75f, 2);
        hazard(Item.GLUE, "Back straight", 0.70f, 1);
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
        java.util.List<float[]> spots = new ArrayList<>(); // usable stretches: s0, s1
        for (Track.Segment g : track.segments) {
            if (g.kind != Track.Kind.FLOOR || g.s1 - g.s0 < 0.12f) continue;
            if (g.name.startsWith("Run-up") || g.name.startsWith("Landing") || g.name.startsWith("To the portal")) continue;
            float a = Math.max(g.s0 + 0.04f, 0.30f), b = g.s1 - 0.04f;
            if (b > a) spots.add(new float[]{a, b});
        }
        if (spots.isEmpty()) return;
        float total = 0; for (float[] sp : spots) total += sp[1] - sp[0];
        int nPick = Math.max(4, Math.round(track.length() * 2.2f)), nHaz = Math.max(2, Math.round(track.length() * 0.7f)), nCross = Math.max(2, Math.round(track.length() * 0.6f));
        java.util.List<Float> used = new ArrayList<>();
        // what goes where, mixed: 0 pickup, 1 hazard, 2 crossing
        java.util.List<Integer> kinds = new ArrayList<>();
        for (int k = 0; k < nPick; k++) kinds.add(0); for (int k = 0; k < nHaz; k++) kinds.add(1); for (int k = 0; k < nCross; k++) kinds.add(2);
        java.util.Collections.shuffle(kinds, r);
        for (int kind : kinds) {
            float s = -1;
            for (int tries = 0; tries < 20 && s < 0; tries++) {
                float u = r.nextFloat() * total, c = 0;
                for (float[] sp : spots) { float len = sp[1] - sp[0]; if (u <= c + len) { s = sp[0] + (u - c); break; } c += len; }
                for (float o : used) if (Math.abs(dist(o, s)) < 0.18f) { s = -1; break; }
            }
            if (s < 0) continue;
            used.add(s);
            if (kind == 0) {
                int lane = r.nextInt(Track.LANES);
                if (r.nextFloat() < 0.6f) pickups.add(new Pickup(ammo[r.nextInt(ammo.length)], s, lane));
                else pickups.add(new Pickup(power[r.nextInt(power.length)], s, lane));
                // sometimes a choice: two pickups side by side
                if (r.nextFloat() < 0.35f) pickups.add(new Pickup(ammo[r.nextInt(ammo.length)], s, (lane + 1 + r.nextInt(2)) % Track.LANES));
            } else if (kind == 1) {
                placedHazards.add(new Thing(lying[r.nextInt(lying.length)], Owner.TRACK, s, Track.laneOffset(r.nextInt(Track.LANES)), 0, 0));
            } else crossings.add(new Crossing(s, r.nextFloat() * Physics.METEOR_PERIOD, r.nextBoolean() ? 1 : -1));
        }
    }

    private void resetLapItems() {
        for (Pickup p : pickups) p.taken = false;
        things.removeIf(t -> t.owner == Owner.TRACK || t.owner == Owner.GHOST);
        for (Thing h : placedHazards) { Thing c = new Thing(h.kind, Owner.TRACK, h.s, h.off, 0, 0); c.stopped = true; things.add(c); }
    }

    // ---------- helpers ----------
    private void ev(String type, String detail) { events.add(new Event(type, detail, time)); }

    /** Shortest distance along the track from a to b (can be negative). */
    public float dist(float a, float b) {
        float L = track.length(), d = ((b - a) % L + L) % L;
        return d > L / 2 ? d - L : d;
    }

    public float lapTime() { return time - lapStart; }

    /** The speed the ship is heading for: its step, or warp, slowed by glue. */
    public float targetSpeed() {
        float t = warpT > 0 ? Physics.WARP_V : Physics.STEP_V[speedStep - 1];
        if (glueT > 0) t *= Physics.GLUE_X;
        if (terrain.inGlue(track, s, lane)) t *= Terrain.GLUE_ZONE_X;
        return t;
    }

    /** 1 to 3, or 4 while warp runs. */
    public int speedLevel() { return warpT > 0 ? 4 : speedStep; }
    public boolean airborne() { return falling > 0 || track.segmentAt(s).kind == Track.Kind.JUMP; }

    /** The next ramp ahead within `within` board units: {distance to it, the step it needs}, or null. */
    public float[] rampAhead(float within) {
        for (Track.Segment g : track.segments) {
            if (g.kind != Track.Kind.JUMP) continue;
            float d = dist(s, g.s0);
            if (d < 0) d += track.length();
            if (d <= within && !(s >= g.s0 && s <= g.s1)) return new float[]{d, g.need};
        }
        return null;
    }

    /** The ghost's place on the track, or null when there is no ghost yet. x = s, y = off, z = spinning. */
    public float[] ghost() {
        if (best == null) return null;
        float gt = Math.min(lapTime() - ghostDelay, best.time);
        float[] g = best.at(Math.max(0, gt));
        return new float[]{g[1], g[2], (g[3] > 0 || ghostSpinT > 0) ? 1 : 0, gt >= best.time ? 1 : 0, g[4]};
    }

    /**
     * Seconds behind the ghost (negative = ahead) at the spot where the ship is now, or NaN with no ghost.
     * Compares this lap's time with the moment the ghost passed this same spot (plus its delays).
     */
    public float gapToGhost() {
        if (best == null || best.trace.size() < 2) return Float.NaN;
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
        if (t > Physics.METEOR_CROSS_T) return null;
        float u = t / Physics.METEOR_CROSS_T;
        return new float[]{c.dir * (-Physics.METEOR_START + 2 * Physics.METEOR_START * u), u};
    }

    private void meteorHits() {
        if (airborne()) return;
        for (Crossing c : crossings) {
            float[] m = meteor(c);
            if (m == null) continue;
            int pass = (int) Math.floor((time + c.phase) / Physics.METEOR_PERIOD);
            if (pass == c.lastHitPass) continue;
            if (Math.abs(dist(s, c.s)) < Physics.HIT_DS * 1.2f && Math.abs(off - m[0]) < Physics.HIT_DOFF) {
                c.lastHitPass = pass;
                if (shieldT > 0) { shieldT = 0; ev("SHIELD", "meteor"); continue; }
                knock(c.dir, "METEOR");
            }
        }
    }

    /** Hit by a meteorite: knocked one lane the way it was flying, and slowed. */
    private void knock(int dir, String what) {
        int nl = lane + dir;
        if (nl < 0 || nl >= Track.LANES) { nl = lane; v *= 0.7f; }
        lane = nl; off += dir * 0.02f; v *= 0.6f;
        ev("HIT", what);
    }

    // ---------- one frame ----------
    public void step(float dt, Input in) {
        time += dt;
        if (falling > 0) { stepFalling(dt, in); return; }
        Track.Segment seg = track.segmentAt(s);
        boolean air = seg.kind == Track.Kind.JUMP;
        boolean control = spinT <= 0 && !air;
        float grip = (gripT > 0 ? Physics.GRIP_X : 1f) * terrain.grip(track, s, time);
        boolean ice = terrain.onIce(track, s);

        // speed steps: taps change the step, the ship keeps it; warp is the only way above step 3
        if (in.up) { if (speedStep < Physics.STEP_V.length) { speedStep++; ev("STEP", "up " + speedStep); } else ev("STEP", "top " + speedStep); }
        if (in.down) { if (speedStep > 1) { speedStep--; ev("STEP", "down " + speedStep); } else ev("STEP", "bottom " + speedStep); }
        float target = targetSpeed();
        if (spinT > 0) target = 0;
        // in the air the ship keeps the speed it took off with
        if (!air) {
            if (v < target) v = Math.min(target, v + Physics.ACC * dt * (warpT > 0 ? 2.5f : 1f));
            else if (v > target) v = Math.max(target, v - Physics.BRAKE * (iceT > 0 ? 0.4f : ice ? Terrain.ICE_BRAKE : 1f) * dt);
        }
        if (v < 0) v = 0;

        // corners: too fast for too long and the ship spins out (slot racing)
        float safe = track.safeSpeed(s, off, grip);
        overSpeed = v > safe ? (v - safe) / safe : 0;
        if (overSpeed > 0 && spinT <= 0 && !air) {
            float before0 = skid;
            skid += overSpeed * Physics.SKID_RATE * dt;
            if (before0 < Physics.SKID_WARN && skid >= Physics.SKID_WARN) ev("SKID", "");
            if (skid > 1f) { spin("corner"); }
        } else skid = Math.max(0, skid - 2f * dt);

        // steering: every tap gets an answer. A lane change, a bump on the outer rail, "slipping",
        // or (in the air or a spin) it waits a moment and happens as soon as the ship can steer.
        if (in.left) { steerWant = 1; steerAge = 0; }
        if (in.right) { steerWant = -1; steerAge = 0; }
        if (steerWant != 0) {
            if (slickT > 0 && !air) { ev("SLIPPING", ""); steerWant = 0; }
            else if (control) {
                int nl = lane + steerWant;
                if (nl < 0 || nl >= Track.LANES) { ev("RAIL", steerWant > 0 ? "left" : "right"); off += steerWant * 0.008f; }
                else { lane = nl; ev("LANE", steerWant > 0 ? "left" : "right"); }
                steerWant = 0;
            } else if ((steerAge += dt) > Physics.STEER_WAIT) { ev("LOST", air ? "air" : "spin"); steerWant = 0; }
        }
        float laneAt = Track.laneOffset(lane), d = laneAt - off, mv = Physics.LANE_SPEED * dt;
        off += Math.abs(d) <= mv ? d : Math.signum(d) * mv;

        // use the held item
        if (in.use) { if (held == null) ev("EMPTY", ""); else if (spinT <= 0) use(); }

        // move
        float before = s;
        s += v * dt;
        if (s >= track.length()) { s -= track.length(); finishLap(); }
        Track.Segment now = track.segmentAt(s);
        if (seg.kind != Track.Kind.JUMP && now.kind == Track.Kind.JUMP) takeOff(now);
        if (falling == 0 && track.segmentAt(before).kind == Track.Kind.JUMP && now.kind != Track.Kind.JUMP) ev("LAND", "");

        ground(dt, before, control);
        timers(dt);
        record(dt);
        ghostFires();
        pickups();
        moveThings(dt);
        hits();
        meteorHits();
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
                        if (z.clock >= per) { z.clock = 0; shove(z.dir, "PULLED"); }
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
    /** Did the ship pass point p between `a` and `b` this frame (also across the start line)? */
    private boolean crossedPoint(float a, float b, float p) {
        if (b >= a) return a < p && p <= b;
        return p > a || p <= b;
    }
    /** A push one lane to the ship's left (+1) or right (-1); against the rail it just scrapes. */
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

    private void takeOff(Track.Segment ramp) {
        ev("JUMP", ramp.need > 0 ? "step " + ramp.need : "");
        if (ramp.need <= 0) return;
        float[] w = rampWindow(ramp.need);
        if (v < w[0]) { falling = 1; ev("FALL", "short"); }
        else if (v > w[1]) { falling = 2; ev("FALL", "long"); }
        if (falling > 0) { fallT = 0; drop = 0; fallRamp = ramp; steerWant = 0; skid = 0; autoMissRamp = false; }
    }

    /** Off the ramp: too slow drops short of the landing, too fast flies past it and off the side. Then put back. */
    private void stepFalling(float dt, Input in) {
        if (in.up) { if (speedStep < Physics.STEP_V.length) { speedStep++; ev("STEP", "up " + speedStep); } else ev("STEP", "top " + speedStep); }
        if (in.down) { if (speedStep > 1) { speedStep--; ev("STEP", "down " + speedStep); } else ev("STEP", "bottom " + speedStep); }
        fallT += dt;
        Track.Segment g = fallRamp;
        if (falling == 1) {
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
            s = track.wrap(returnPoint(g)); lane = 1; off = Track.laneOffset(lane); v = 0; drop = 0; falling = 0; fallRamp = null; skid = 0;
            ev("BACK", "");
        }
        timers(dt);
        record(dt);
        ghostFires();
        moveThings(dt);
    }

    /**
     * Where the ship comes back after falling off a ramp: before the ramp AND before the game asks for the ramp's
     * step (RAMP_ASK), with a little room to spare, so the player can choose the step again in time.
     * Never back over the start line (that would count a lap again), never in the air.
     */
    public float returnPoint(Track.Segment ramp) {
        float r = ramp.s0 - Physics.RAMP_ASK - 0.12f;
        if (r < 0.06f) r = Math.min(0.06f, Math.max(0.02f, ramp.s0 - 0.3f));
        while (r > 0.02f && track.segmentAt(r).kind == Track.Kind.JUMP) r -= 0.04f;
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
        lane = 1; off = Track.laneOffset(lane); steerWant = 0;
        things.removeIf(t -> t.owner == Owner.PLAYER);
        for (Pickup p : pickups) p.taken = false;
        ev("BACK", "lesson");
    }

    private void timers(float dt) {
        spinT = Math.max(0, spinT - dt); slickT = Math.max(0, slickT - dt); glueT = Math.max(0, glueT - dt);
        iceT = Math.max(0, iceT - dt); gripT = Math.max(0, gripT - dt);
        if (warpT > 0) { warpT = Math.max(0, warpT - dt); if (warpT == 0) ev("WARP_END", ""); }
        shieldT = Math.max(0, shieldT - dt);
        if (ghostSlowT > 0) { ghostDelay += dt * Physics.SLOW_GHOST_RATE; ghostSlowT = Math.max(0, ghostSlowT - dt); }
        ghostSpinT = Math.max(0, ghostSpinT - dt);
    }

    private void record(float dt) {
        // about 30 times a second is plenty
        recordT += dt;
        if (recordT >= 1 / 30f || current.trace.isEmpty()) { recordT = 0; current.trace.add(new float[]{lapTime(), s, off, spinT > 0 ? 1 : 0, drop}); }
    }

    private void spin(String why) {
        v *= 0.25f; spinT = Physics.SPIN_T; skid = 0; ev("SPIN", why);
    }

    private void use() {
        Item k = held; held = null;
        switch (k) {
            case WARP: warpT = Physics.WARP_T; ev("USE", k.name()); break;
            case SHIELD: shieldT = Physics.SHIELD_T; ev("USE", k.name()); break;
            case GRIP: gripT = Physics.GRIP_T; ev("USE", k.name()); break;
            case SLOW_GHOST: if (best != null) ghostSlowT = Physics.SLOW_GHOST_T; ev("USE", k.name()); break;
            default: fire(k, Owner.PLAYER, s, off, v, (shotsFired++ % 2 == 0 ? 1 : -1) * Physics.SHOT_LAT);
        }
    }

    private void fire(Item k, Owner o, float fs, float foff, float fv, float latV) {
        float sp = k == Item.ROCKET ? fv + Physics.ROCKET_SPEED : fv + Physics.SHOT_SPEED;
        Thing t = new Thing(k, o, track.wrap(fs + 0.035f), foff, sp, k == Item.ROCKET ? 0 : latV);
        things.add(t);
        if (o == Owner.PLAYER) current.fires.add(new float[]{lapTime(), k.ordinal(), fs, foff, fv, latV});
        ev(o == Owner.PLAYER ? "FIRE" : "GHOST_FIRE", k.name());
    }

    private void ghostFires() {
        if (best == null) return;
        float gt = lapTime() - ghostDelay;
        while (ghostFired < best.fires.size() && best.fires.get(ghostFired)[0] <= gt) {
            float[] f = best.fires.get(ghostFired++);
            float[] g = ghost();
            // the ghost fires from where it is now (it may have been delayed), the same shot as before
            fire(Item.values()[(int) f[1]], Owner.GHOST, g[0], f[3], f[4], f[5]);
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
        for (int i = things.size() - 1; i >= 0; i--) {
            Thing t = things.get(i);
            t.age += dt;
            if (t.stopped) continue;
            float step = t.v * dt;
            t.s = track.wrap(t.s + step); t.travelled += step;
            if (track.segmentAt(t.s).kind == Track.Kind.JUMP) {
                things.remove(i); ev(t.isRocket() ? "FIZZLE" : "DROP", t.kind.name()); continue; // DROP = a shot sliding off at a ramp (not the ship falling)
            }
            if (t.isRocket()) {
                if (t.travelled > Physics.ROCKET_RANGE) { things.remove(i); ev("FIZZLE", "rocket"); }
                continue;
            }
            // a shot: slides, is thrown outwards in corners, bumps the side rails, slows and stops
            float k = track.kappa(t.s);
            t.latV += -k * t.v * t.v * 0.5f * dt;
            t.latV *= (1 - 0.5f * dt);
            t.off += t.latV * dt;
            float lim = Track.HALF_W - 0.012f;
            if (Math.abs(t.off) > lim) {
                t.off = Math.signum(t.off) * lim; t.latV = -t.latV * 0.6f; t.v *= 0.85f;
                if (t.owner == Owner.PLAYER) ev("BUMP", t.kind.name());
            }
            t.v -= Physics.SHOT_FRICTION * dt;
            if (t.v < Physics.SHOT_STOP) {
                t.v = 0; t.latV = 0; t.stopped = true; ev("STOP", t.kind.name());
                if (t.owner == Owner.PLAYER) capPlayerHazards();
            }
        }
    }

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
                things.remove(i); ghostDelay += Physics.GHOST_HIT_DELAY; ghostSpinT = 0.9f; ev("HIT_GHOST", "rocket"); continue;
            }
            // a player's own shot can't hit them in the first moment after firing
            if (t.owner == Owner.PLAYER && !t.stopped && t.age < 0.6f) continue;
            if (t.owner == Owner.PLAYER && t.isRocket()) continue;
            if (airborne()) continue;
            if (Math.abs(dist(s, t.s)) < Physics.HIT_DS && Math.abs(off - t.off) < Physics.HIT_DOFF) {
                things.remove(i);
                if (shieldT > 0) { shieldT = 0; ev("SHIELD", t.kind.name()); continue; }
                hitBy(t);
            }
        }
    }

    private void hitBy(Thing t) {
        boolean grip = gripT > 0;
        switch (t.kind) {
            case SLICK:
                if (grip) { ev("GRIP_SAVED", "slick"); return; }
                slickT = Physics.SLICK_T; v *= 0.85f; ev("HIT", "SLICK"); break;
            case ICE:
                if (grip) { ev("GRIP_SAVED", "ice"); return; }
                iceT = Physics.ICE_T;
                // slide one lane toward the outside of the corner (to the right on a straight)
                int dir = track.kappa(s) < 0 ? 1 : -1;
                int nd = lane + dir;
                if (nd >= 0 && nd < Track.LANES) lane = nd; else v *= 0.8f; // already on the edge: scrapes the rail
                ev("HIT", "ICE"); break;
            case GLUE: glueT = Physics.GLUE_T; ev("HIT", "GLUE"); break;
            case METEOR: knock(t.off > off ? -1 : 1, "METEOR"); break;
            case ROCKET: spin("rocket"); break;
            default: break;
        }
    }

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
        current = new Lap();
        lapStart = time; ghostDelay = 0; ghostSlowT = 0; ghostSpinT = 0; ghostFired = 0;
        resetLapItems();
    }

    public static String fmt(float t) { return String.format(java.util.Locale.US, "%.2f", t); }

    // ---------- a simple driver, for tests and the demo ----------
    /** Drives sensibly: picks the highest step that the corners ahead allow, stays on the outer lane, uses items at once. */
    public Input autopilot(Input in) {
        in.clear();
        float grip0 = gripT > 0 ? Physics.GRIP_X : 1f, limit = Float.MAX_VALUE;
        for (float a = 0; a <= 0.25f; a += 0.02f) {
            float sp = track.safeSpeed(s + a, off, grip0 * terrain.grip(track, s + a, time + a / Math.max(v, 0.1f)));
            limit = Math.min(limit, (float) Math.sqrt(sp * sp + 2 * Physics.BRAKE * 0.6f * a));
        }
        int want = 1;
        for (int i = 0; i < Physics.STEP_V.length; i++) if (Physics.STEP_V[i] <= limit * 0.97f) want = i + 1;
        // a ramp coming: be on its step in time
        float[] ramp = rampAhead(0.45f);
        if (ramp != null) { int need = (int) ramp[1]; want = autoMissRamp ? (need == 1 ? 2 : need - 1) : need; }
        if (want > speedStep) in.up = true; else if (want < speedStep) in.down = true;
        in.use = held != null && !(held == Item.WARP && rampAhead(0.9f) != null);
        // glue pools and heat lanes ahead on this lane: move over (the outer lanes first)
        if (!terrain.zones.isEmpty() && !airborne()) {
            boolean bad = false;
            for (float a = 0; a <= 0.3f && !bad; a += 0.03f) for (Terrain.Zone z : terrain.zones)
                if ((z.kind == Cosmos.Twist.GLUE || z.kind == Cosmos.Twist.HEAT) && z.lane == lane && z.covers(track, s + a)) { bad = true; break; }
            if (bad) { if (lane < Track.LANES - 1) in.left = true; else in.right = true; }
        }
        return in;
    }
}
