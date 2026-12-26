package com.metavitae.impossiblerace.engine;

import java.util.ArrayList;
import java.util.List;

/** Plain checks of the race rules. Run with: java ... Tests (exits 1 if any check fails). */
public final class Tests {
    static int pass, fail;
    static final List<String> out = new ArrayList<>();

    static void check(String name, boolean ok, String info) {
        if (ok) pass++; else fail++;
        out.add((ok ? "PASS " : "FAIL ") + name + (info.isEmpty() ? "" : "  (" + info + ")"));
    }

    static final float DT = 1 / 60f;

    static boolean has(Race r, String type, String detail) {
        for (Race.Event e : r.events) if (e.type.equals(type) && (detail == null || e.detail.startsWith(detail))) return true;
        return false;
    }

    /** Drive with the autopilot until n laps are done (or a time limit). Items are not used unless `use`. */
    static void drive(Race r, int laps, boolean use) {
        Race.Input in = new Race.Input();
        int guard = 0;
        while (r.lapsDone < laps && guard++ < 60 * 400) { r.autopilot(in); if (!use) in.use = false; r.step(DT, in); }
    }

    /** A hill gives a ship one flight at most (Dec 26: on Lava ships hopped up to five times on one slope). Lava, Miel, Viento, where it was worst. */
    /** Rules 5 (founder, Dec 26): the portal stands somewhere along the lap; start and finish are plain straight road. */
    static void portalChecks() {
        int open = 0, away = 0, smooth = 0, clear = 0, straight = 0, same = 0, segs = 0, hills = 0, laps = 0, raced = 0; float lo = 1, hi = 0; java.util.TreeSet<Integer> where = new java.util.TreeSet<>(); String bad = "";
        java.util.List<Long> seeds = new java.util.ArrayList<>(); for (int k = 0; k < 30; k++) seeds.add(Cosmos.planet(k).seed); for (long k = 1; k <= 24; k++) seeds.add(k);
        for (long seed : seeds) {
            Track o = Track.generate(seed, 2f, 0.11f, 4), t = Track.generate(seed, 2f, 0.11f); if (t.closed) { if (t.portalIn() < 0 && !t.portalAway()) continue; bad += " loop" + seed; continue; }
            open++; if (!t.portalAway()) { bad += " stays" + seed; continue; } away++;
            float L = t.length(), u = t.portalIn() / L, w = t.portalOut() - t.portalIn(); lo = Math.min(lo, u); hi = Math.max(hi, u); where.add((int) (u * 10));
            boolean ok = true; float[] p = t.pose(0, 0); for (float s = 0.005f; s < L + 0.2f; s += 0.005f) { float[] q = t.pose(s, 0); float d = (float) Math.sqrt((q[0] - p[0]) * (q[0] - p[0]) + (q[1] - p[1]) * (q[1] - p[1]) + (q[2] - p[2]) * (q[2] - p[2]));
                float gone = s % L - t.portalIn(); if (d > 0.02f && !(gone > -0.001f && gone < w + 0.006f)) ok = false; p = q; }
            if (ok) smooth++; else bad += " jump" + seed;
            float cut = L - t.portalIn(); float[] a = t.pose(t.portalOut() + 1f, 0), b = o.pose(1f, 0), c = t.pose(t.portalIn() - 1f, 0), d = o.pose(o.length() - 1f, 0);
            if (Math.hypot(a[0] - b[0], a[2] - b[2]) < 0.01 && Math.hypot(c[0] - d[0], c[2] - d[2]) < 0.01 && Math.abs(L - o.length()) < 0.01f) same++; else bad += " shape" + seed;
            boolean st = true; for (float s = -0.14f; s < 0.27f; s += 0.01f) st &= Math.abs(t.kappa(t.wrap(s))) < 1e-3f && !t.segmentAt(t.wrap(s)).air() && t.hillAt(s) == null; if (st) straight++; else bad += " bent" + seed;
            boolean sg = true; for (int i = 0; i < t.segments.size(); i++) { Track.Segment g = t.segments.get(i); sg &= t.segmentAt(g.at(0.5f)) == g && g.s1 > g.s0 && (i == 0 ? g.s0 == 0 : g.s0 - t.segments.get(i - 1).s1 < w + 0.001f); } if (sg) segs++; else bad += " parts" + seed;
            boolean hl = t.hills.size() == o.hills.size(); for (Track.Hill h : t.hills) hl &= Math.abs(t.pose(h.top, 0)[1] - h.y) < 0.004f; if (hl) hills++; else bad += " hills" + seed;
            Race r = new Race(t); boolean cl = true;
            for (Race.Pickup k : r.pickups) cl &= !(Math.abs(k.s - t.portalIn()) < 0.09f) && k.s < L - 0.2f && !(k.s > t.portalOut() && k.s - t.portalOut() < 0.4f);
            if (cl) clear++; else bad += " box" + seed;
            if (away % 3 != 1) continue; raced++;   // whole races are slow: on every third track
            Race q = new Race(t); q.addRivals(5, 1, 3); Race.Input still = new Race.Input(); for (int i = 0; i < 60 * 240 && !q.allDone(); i++) q.step(1 / 60f, still); int fin = 0; for (Rival v : q.rivals) if (v.finished() || v.out) fin++; if (fin == 5) laps++; else bad += " stuck" + seed;
        }
        check("the portal stands along the lap on every track that has one", away == open && open > 15, away + " of " + open + bad);
        check("it stands at different places, never near the line", lo > 0.15f && hi < 0.85f && where.size() >= 4, Race.fmt(lo) + " to " + Race.fmt(hi) + " of the lap, tenths " + where);
        check("no gap in the road anywhere but at the portal, not at the finish line either", smooth == away, smooth + "/" + away + bad);
        check("the course keeps its shape and its length", same == away, same + "/" + away + bad);
        check("straight flat road under the grid and after the line", straight == away, straight + "/" + away + bad);
        check("the parts and the hills moved along with it", segs == away && hills == away, segs + " " + hills + "/" + away + bad);
        check("clean road at both ends of the portal and under the grid", clear == away, clear + "/" + away + bad);
        check("five rivals fly a whole lap through the portal", laps == raced && raced > 6, laps + "/" + raced + bad);
    }
    static void hopChecks() {
        int flights = 0, again = 0;
        for (int k : new int[]{11, 12, 1, 2, 3}) { Cosmos.Planet p = Cosmos.planet(k); Track t = Track.generate(p.seed, 2f, 0.11f); Race r = new Race(t); r.addRivals(5, 3, 7); Race.Input in = new Race.Input();
            int n = r.rivals.size(); boolean[] was = new boolean[n + 1]; Track.Hill[] last = new Track.Hill[n + 1]; float[] at = new float[n + 1];
            for (int i = 0; i < 60 * 200 && r.lapsDone < 1; i++) { r.autopilot(in); r.step(DT, in);
                for (int q = 0; q <= n; q++) { Rival v = q == 0 ? null : r.rivals.get(q - 1); float s = q == 0 ? r.s : v.s; boolean air = (q == 0 ? r.falling : v.falling) == 0 && !t.segmentAt(s).air() && (q == 0 ? r.airborne() : v.airborne(t));
                    if (air && !was[q]) { Track.Hill h = null; for (Track.Hill b : t.hills) if (b.top <= t.wrap(s)) h = b; flights++; if (h == last[q] && r.time - at[q] < 8) again++; last[q] = h; at[q] = r.time; }
                    was[q] = air; } } }
        // coming down on a ship: close behind somebody in their lane at the top, I land on them; they on me; a tap in the air saves me; a shield too
        int on = 0, onMe = 0, saved = 0, held = 0, roof = 0, n = 0; float hi = 0; int flew = 0; float[] air = new float[3], hills = new float[3];
        for (int k = 0; k < 30; k++) { Cosmos.Planet p = Cosmos.planet(k); Track t = Track.generate(p.seed, 2f, 0.11f); if (t.hills.isEmpty()) continue; n++;
            Track.Hill h = t.hills.get(0); float g = p.gravity();
            for (int c = 0; c < 4; c++) { Race r = new Race(t); r.addRivals(1, 3, 1); r.things.clear(); r.crossings.clear(); r.pickups.clear(); Rival v = r.rivals.get(0); v.human = true; v.humanStep = 3; v.spinT = 0; r.speedStep = 3; r.time = 5;
                float a = h.top - 0.02f, b = a - 0.075f; r.s = c == 0 ? b : a; v.s = c == 0 ? a : b; v.lapsDone = 0; r.v = v.v = Physics.STEP_V[2]; r.lane = v.lane = 1; r.off = v.off = Track.laneOffset(1); if (c == 3) r.shieldT = 9;
                for (int i = 0; i < 150; i++) { in(r, c == 2 && i == 20); if (c == 0 && r.flight.flying) hi = Math.max(hi, -r.low()); }
                if (c == 0 && has(r, "STOMP", null) && r.v > v.v) on++; if (c == 1 && has(r, "STOMPED", null) && has(r, "SPIN", "stomp")) onMe++; if (c == 2 && !has(r, "STOMPED", null)) saved++; if (c == 3 && has(r, "SHIELD", "SHIP") && !has(r, "SPIN", "stomp")) held++; }
            for (Track.Hill q : t.hills) { boolean ok = true; for (float d = 0.01f, y; d < 2.2f && (y = t.lift(q.top + d, Physics.STEP_V[2], g)) >= 0; d += 0.01f) { if (y > Physics.LIFTED) air[g < 0.6f ? 0 : g > 1.15f ? 1 : 2] += 0.01f; else if (d > 0.1f) break; } hills[g < 0.6f ? 0 : g > 1.15f ? 1 : 2]++;
                for (float vv : new float[]{Physics.STEP_V[2], Physics.WARP_V}) for (float d = 0.02f; d < 2.2f && q.top + d < t.length(); d += 0.05f) { float y = t.lift(q.top + d, vv, g); if (y <= 0) continue; float[] u = t.pose(q.top + d, 0); float top = u[1] + y; for (float o = 0; o < t.length(); o += 0.05f) { if (Math.abs(o - q.top - d) < 0.9f) continue; float[] w = t.pose(o, 0); if (w[1] > u[1] + 0.01f && w[1] < top + 0.02f && Math.hypot(u[0] - w[0], u[2] - w[2]) < Track.HALF_W) ok = false; } } flew++; if (ok) roof++; } }
        check("landing on a ship: close behind in the same lane at the top, I come down on it and it spins", on >= n * 0.8f, on + "/" + n + ", highest " + Race.fmt(hi));
        check("landing on a ship: a rival behind me does the same to me", onMe >= n * 0.8f, onMe + "/" + n);
        check("landing on a ship: a lane change tapped in the air saves me", saved == n, saved + "/" + n);
        check("landing on a ship: a shield takes it", held >= n * 0.8f, held + "/" + n);
        { float light = air[0] / hills[0], heavy = air[1] / hills[1]; check("hills: on the lightest planets a jump lasts about twice as long as on the heaviest", light > heavy * 1.7f && light < heavy * 2.4f, Race.fmt(light / heavy) + " times"); }
        check("hills: no jump goes through the road above", roof == flew, roof + "/" + flew);
        check("hills: one flight at most from each hill, for every ship", flights > 50 && again == 0, flights + " flights, " + again + " second ones");
    }

    static void in(Race r, boolean left) { Race.Input in = new Race.Input(); in.left = left; r.step(DT, in); }

    public static void main(String[] a) {
        if (a.length > 0 && a[0].equals("portal")) { portalChecks(); for (String l : out) System.out.println(l); return; }   // just these, quickly
        Track t = Track.first();

        // ---- the track ----
        final float G = Track.GROW;
        check("track length is about 4.4 board sides", t.length() > 3.8f * G && t.length() < 5.2f * G, Race.fmt(t.length()));
        boolean inside = true; for (float[] p : t.points(0, t.length(), 5)) inside &= p[0] > 0 && p[0] < t.sizeX && p[2] > 0 && p[2] < t.width;
        check("whole track inside the board", inside, "");
        float[] a0 = area(t, 0), a1 = area(t, 1), a2 = area(t, 2);
        check("3 floors of different sizes, biggest at the bottom", a0[0] > a1[0] && a1[0] > a2[0], Race.fmt(a0[0]) + " " + Race.fmt(a1[0]) + " " + Race.fmt(a2[0]));
        check("floors get higher", t.floorY[0] < t.floorY[1] && t.floorY[1] < t.floorY[2], "");
        boolean sp = false, jp = false; for (Track.Segment g : t.segments) { sp |= g.kind == Track.Kind.SPIRAL; jp |= g.kind == Track.Kind.JUMP; }
        check("has a spiral and a jump pad", sp && jp, "");
        float[] end = t.pose(t.length() - 0.001f, 0), start = t.pose(0, 0);
        check("the portal links the top floor to the start", Math.abs(end[1] - t.floorY[2]) < 0.01f && Math.abs(start[1] - t.floorY[0]) < 0.01f,
            "end y " + Race.fmt(end[1]) + ", start y " + Race.fmt(start[1]));
        check("inner lane is slower in a corner", t.safeSpeed(t.segment("Turn 1").at(0.5f), Track.laneOffset(Track.LANES - 1), 1) < t.safeSpeed(t.segment("Turn 1").at(0.5f), Track.laneOffset(0), 1), "");

        // ---- hills (founder, Dec 25): every planet its own ----
        {   int some = 0, up = 0, clear = 0, slow = 0, flies = 0, ring = 0, rings = 0, same = 0, land = 0, n = 0; float shortest = 99, longest = 0;
            for (int k = 0; k < 30; k++) { Cosmos.Planet p = Cosmos.planet(k); Track b = Track.generate(p.seed, 2f, 0.11f), c = Track.generate(p.seed, 2f, 0.11f); float g = p.gravity();
                shortest = Math.min(shortest, b.length()); longest = Math.max(longest, b.length()); if (b.hills.size() >= 5) some++;
                boolean eq = b.hills.size() == c.hills.size() && b.length() == c.length(); for (float s = 0; eq && s < b.length(); s += 0.3f) eq = b.pose(s, 0)[1] == c.pose(s, 0)[1]; if (eq) same++;
                Terrain.Zone z = Terrain.make(b, p).road(); if (z != null) { rings++; boolean ok = z.s1 - z.s0 > 0.25f; for (Track.Hill h : b.hills) ok &= h.s1 <= z.s0 || h.s0 >= z.s1; if (ok) ring++; }
                for (Track.Hill h : b.hills) { n++; float y0 = b.pose(h.s0, 0)[1], y = b.pose(h.top, 0)[1]; if (Math.abs(y - y0 - h.h) < 0.02f && Math.abs(b.pose(h.s1, 0)[1] - y0) < 0.02f) up++;
                    boolean free = true; for (float s = h.s0; s < h.s1; s += 0.05f) for (float o = 0; o < b.length(); o += 0.05f) { if (o > h.s0 - 0.6f && o < h.s1 + 0.6f) continue; float[] u = b.pose(s, 0), w = b.pose(o, 0); if (Math.hypot(u[0] - w[0], u[2] - w[2]) < Track.LANE_W && w[1] > u[1] - 0.005f && w[1] - u[1] < 0.05f) free = false; } if (free) clear++;
                    if (b.lift(h.top + 0.3f, Physics.STEP_V[0], g) == 0) slow++;
                    float hi = 0; for (float d = 0; d < 1f; d += 0.02f) hi = Math.max(hi, b.lift(h.top + d, Physics.STEP_V[2], g)); if (hi > Physics.LIFTED) flies++;
                    boolean dn = true; for (float d = 0; d < h.s1 - h.top + 0.9f; d += 0.02f) if (h.top + d + 0.02f < b.length()) dn &= b.pose(h.top + d + 0.02f, 0)[1] + b.lift(h.top + d + 0.02f, 0.5f, g) <= b.pose(h.top + d, 0)[1] + b.lift(h.top + d, 0.5f, g) + 0.02f || b.hillAt(h.top + d) != h; if (dn) land++; } }
            check("hills: every planet has at least five", some == 30, some + "/30");
            check("hills: the same planet always has the same hills", same == 30, same + "/30");
            check("hills: up from the road and back down to it", up == n, up + "/" + n);
            check("hills: never into the road above", clear == n, clear + "/" + n);
            check("hills: step 1 stays on the road, step 3 flies off most of them", slow == n && flies > n * 0.6f, slow + " and " + flies + " of " + n);
            check("hills: a flight only goes down after the top", land == n, land + "/" + n);
            check("hills: the ring road lies on flat road", ring == rings && rings > 0, ring + "/" + rings);
            check("hills: some laps last longer than others", longest > shortest * 1.2f, Race.fmt(shortest) + " to " + Race.fmt(longest));
            check("hills: races saved before them stay flat", Track.generate(1001, 2f, 0.11f, 3).hills.isEmpty(), "");
        }
        // ---- big tracks (founder, Dec 24): the shapes of always, 1.75 times bigger, every ship inside its lane ----
        {   Track b = Track.generate(2, 1.4f + 2 * 0.35f, 0.11f, 3), o = Track.generate(2, 1.4f + 2 * 0.35f, 0.11f, 2); float[] q = b.pose(b.length() * 0.25f, 0);
            check("big tracks: track 2 keeps its shape", Math.abs(b.length() / G - 20.38f) < 0.01f && b.segments.size() == 66 && Math.abs(q[0] / G - 2.50f) < 0.01f && Math.abs(q[2] / G - 2.21f) < 0.01f, Race.fmt(b.length() / G));
            check("big tracks: a saved race of the five-lane days finds its boxes", new Race(o).pickups.size() == 54, "" + new Race(o).pickups.size());
            for (Race.Pickup k : new Race(o).pickups) if (k.lane < 0 || k.lane >= Track.LANES) check("big tracks: old boxes stay on the road", false, "lane " + k.lane);
            java.io.File dir = new java.io.File("app/src/main/assets/ships"); if (!dir.isDirectory()) dir = new java.io.File("../app/src/main/assets/ships"); int fit = 0; float widest = 0;
            for (String k : new String[]{"ship", "rival0", "rival1", "rival2", "rival3", "rival4"}) try { float w = Float.parseFloat(new String(java.nio.file.Files.readAllBytes(new java.io.File(dir, k + ".txt").toPath())).trim().split(" ")[1]) * 1.05f; widest = Math.max(widest, w); if (w < Track.LANE_W) fit++; } catch (java.io.IOException x) { }
            check("big tracks: every ship fits inside its lane", fit == 6, fit + "/6, widest " + widest + ", lane " + Track.LANE_W);
            check("big tracks: the outer lanes stay inside the rails", Track.laneOffset(Track.LANES - 1) + Track.LANE_W / 2 <= Track.HALF_W && Math.abs(Track.laneOffset(0) + Track.laneOffset(Track.LANES - 1)) < 1e-6f, "");
        }

        // ---- driving ----
        Race r = new Race(t); r.crossings.clear(); r.things.clear();   // (nothing that throws it into the inside lane: this hand-made track's last turns are too tight there)
        drive(r, 3, false);
        check("autopilot finishes 3 laps", r.lapsDone == 3, "laps " + r.lapsDone);
        check("a lap takes 20 to 52 s", r.best != null && r.best.time > 20 && r.best.time < 52, r.best == null ? "none" : Race.fmt(r.best.time));
        check("careful driving never spins out", !has(r, "SPIN", "corner"), "");
        check("first lap sets the ghost", has(r, "LAP", "first"), "");

        Race f = new Race(t);
        Race.Input gas = new Race.Input();
        f.speedStep = 3; f.lane = 3; f.off = Track.laneOffset(3);
        for (int i = 0; i < 60 * 20; i++) f.step(DT, gas);
        check("step 3 on the inner lane spins out in a corner (slot race)", has(f, "SPIN", "corner"), "");

        Race d1 = new Race(t), d2 = new Race(t);
        drive(d1, 2, true); drive(d2, 2, true);
        check("same driving, same result", d1.lastLapTime == d2.lastLapTime && d1.events.size() == d2.events.size(), Race.fmt(d1.lastLapTime) + " / " + Race.fmt(d2.lastLapTime));

        // ---- pickups ----
        Race p = new Race(t);
        Race.Input in = new Race.Input();
        while (p.held == null && p.time < 10) { p.autopilot(in); in.use = false; p.step(DT, in); }
        check("the first pickup on lane 1 is a rocket", p.held == Item.ROCKET, String.valueOf(p.held));

        // ---- a rocket fizzles if it hits nothing, and does not stay ----
        in.use = true; p.step(DT, in); in.use = false;
        check("rocket fired", has(p, "FIRE", "ROCKET"), "");
        for (int i = 0; i < 60 * 6; i++) { p.autopilot(in); in.use = false; p.step(DT, in); }
        boolean rocketLeft = false; for (Race.Thing th : p.things) rocketLeft |= th.isRocket();
        check("rocket blows up at the end of its range (a blast, then gone)", has(p, "BLAST", null) && !rocketLeft, "");

        // ---- a shot slides, bumps, stops and stays ----
        Race s = new Race(t);
        s.speedStep = 3;
        for (int i = 0; i < 60 * 2; i++) s.step(DT, gas);
        s.held = Item.SLICK; in.use = true; s.step(DT, in); in.use = false;
        float firedAt = s.s;
        Race.Input coast = new Race.Input();
        // steer out of the way, slow down, and watch the shot
        Race.Input steer = new Race.Input(); steer.left = true; s.step(DT, steer); s.speedStep = 1;
        for (int i = 0; i < 60 * 5; i++) s.step(DT, coast);
        Race.Thing slick = null; for (Race.Thing th : s.things) if (th.owner == Race.Owner.PLAYER) slick = th;
        check("slick shot stops and stays on the track", slick != null && slick.stopped, slick == null ? "gone" : "at " + Race.fmt(slick.s));
        check("oil plasma is dropped behind the ship, not shot ahead", slick != null && s.dist(firedAt, slick.s) < -0.03f, slick == null ? "" : Race.fmt(s.dist(firedAt, slick.s)));

        // ---- hazard effects ----
        Race h = new Race(t);
        h.speedStep = 3;
        for (int i = 0; i < 30; i++) h.step(DT, gas);
        h.things.clear();
        Race.Thing slk = new Race.Thing(Item.SLICK, Race.Owner.TRACK, h.s + 0.05f, h.off, 0, 0); slk.stopped = true; h.things.add(slk);
        h.speedStep = 3;
        for (int i = 0; i < 30; i++) h.step(DT, gas);
        int laneBefore = h.lane; Race.Input left = new Race.Input(); left.left = true; h.step(DT, left);
        check("slick blocks lane change", has(h, "HIT", "SLICK") && h.lane == laneBefore, "lane " + h.lane);

        Race sh = new Race(t);
        sh.speedStep = 3;
        for (int i = 0; i < 30; i++) sh.step(DT, gas);
        sh.things.clear(); sh.shieldT = 5;
        Race.Thing g2 = new Race.Thing(Item.GLUE, Race.Owner.TRACK, sh.s + 0.05f, sh.off, 0, 0); g2.stopped = true; sh.things.add(g2);
        sh.speedStep = 3;
        for (int i = 0; i < 30; i++) sh.step(DT, gas);
        check("shield stops a hit", has(sh, "SHIELD", null) && sh.glueT == 0, "");

        Race gr = new Race(t);
        gr.speedStep = 3;
        for (int i = 0; i < 30; i++) gr.step(DT, gas);
        gr.things.clear(); gr.gripT = 5;
        Race.Thing ic = new Race.Thing(Item.ICE, Race.Owner.TRACK, gr.s + 0.05f, gr.off, 0, 0); ic.stopped = true; gr.things.add(ic);
        gr.speedStep = 3;
        for (int i = 0; i < 30; i++) gr.step(DT, gas);
        check("grip tires save you from ice", has(gr, "GRIP_SAVED", "ice") && gr.iceT == 0, "");

        // ---- the ghost ----
        Race g = new Race(t);
        drive(g, 1, false);
        float lap1 = g.best.time;
        // lap 2: hold back 1.5 s so the ghost gets ahead on the same lane, then fire a rocket at it
        for (int i = 0; i < 90; i++) { g.autopilot(in); in.use = false; if (i < 60) { in.up = false; in.down = false; g.speedStep = 1; } g.step(DT, in); }
        g.off = g.ghost()[1]; g.lane = Math.round(g.off / Track.LANE_W + (Track.LANES - 1) / 2f);   // on the ghost's lane
        g.held = Item.ROCKET; in.use = true; g.step(DT, in); in.use = false;
        for (int i = 0; i < 60 * 3; i++) { g.autopilot(in); in.use = false; g.step(DT, in); }
        check("a rocket hit delays the ghost", has(g, "HIT_GHOST", null) && g.ghostDelay >= Physics.GHOST_HIT_DELAY - 0.01f, "delay " + Race.fmt(g.ghostDelay));
        drive(g, 2, false);
        check("lap 2 is a race against the ghost", g.lastBeatGhost != null, "");

        Race rf = new Race(t);
        // lap 1: fire a glue shot early, then drive the lap
        rf.speedStep = 3;
        for (int i = 0; i < 60; i++) rf.step(DT, gas);
        rf.held = Item.GLUE; in.use = true; rf.step(DT, in); in.use = false;
        drive(rf, 1, false);
        int before = rf.events.size();
        for (int i = 0; i < 60 * 4; i++) { rf.autopilot(in); in.use = false; rf.step(DT, in); }
        boolean ghostFired = false; for (int i = before; i < rf.events.size(); i++) ghostFired |= rf.events.get(i).type.equals("GHOST_FIRE");
        check("the ghost fires its recorded shot again", ghostFired, "");

        Race slow = new Race(t);
        drive(slow, 1, false);
        slow.held = Item.SLOW_GHOST; in.use = true; slow.step(DT, in); in.use = false;
        for (int i = 0; i < 60 * 3; i++) slow.step(DT, coast);
        check("slow the ghost holds it back", slow.ghostDelay > 1f, Race.fmt(slow.ghostDelay));

        Race fx = new Race(t);
        drive(fx, 1, true);   // uses what it picks up, so it can take more than one
        int placed = 0; for (Race.Thing th : fx.things) if (th.owner == Race.Owner.TRACK) placed++;
        boolean reloaded = true, othersGone = false;
        for (Race.Pickup pk : fx.pickups) { if (Race.reloads(pk.kind)) reloaded &= !pk.taken; else othersGone |= pk.taken; }
        check("after a lap only Warp and Rocket pickups are back; the rest stay taken; perils don't come back", reloaded && othersGone && placed <= 3, "perils " + placed + ", reloaded " + reloaded + ", others taken " + othersGone);
        {   // marketplace parts: a better engine is faster on a straight, better steering changes lane sooner
            Race base = new Race(Track.generate(5, 2f, 0.11f)), up = new Race(Track.generate(5, 2f, 0.11f)); up.parts[0] = 3; up.parts[1] = 3;
            Race.Input gp = new Race.Input();
            for (int i = 0; i < 60 * 3; i++) { base.step(DT, gp); up.step(DT, gp); }
            check("marketplace: engine level 3 is faster than the stock engine", up.s > base.s + 0.01f, Race.fmt(up.s) + " vs " + Race.fmt(base.s));
            Race hs = new Race(Track.generate(5, 2f, 0.11f)); hs.parts[0] = 2; hs.partSun[0] = 2;
            hs.raceSun = 1; float away = hs.partX(0); hs.raceSun = 2; float under = hs.partX(0); hs.raceSun = 0;
            check("each part is best under the Sun it was made for (1.5 times); the player is at home under Auren", Math.abs(away - 1.05f) < 1e-4f && Math.abs(under - 1.075f) < 1e-4f && hs.atHome(), Race.fmt(away) + " / " + Race.fmt(under));
            check("marketplace: part factors (engine 3 = +7.5%, radar 2 = +40%)", Math.abs(up.partX(0) - 1.075f) < 1e-4f && Math.abs(1f + Race.PART_STEP[4] * 2 - 1.4f) < 1e-4f, "");
        }
        {   // a rival going through a peril clears it
            Race rc = new Race(t); rc.addRivals(1, 1, 3);
            Race.Thing hz = null; for (Race.Thing th : rc.things) if (th.owner == Race.Owner.TRACK) { hz = th; break; }
            Rival rv = rc.rivals.get(0); rv.s = hz.s - 0.005f; rv.off = hz.off; rv.v = 0.1f;
            rc.s = hz.s + 0.5f; rc.step(DT, new Race.Input());
            check("a peril a rival goes through is gone", !rc.things.contains(hz), "");
        }


        // ---- one-tap controls: three steps, warp is the fourth level ----
        Race c = new Race(t); Race.Input none = new Race.Input(), up = new Race.Input(), down = new Race.Input();
        up.up = true; down.down = true;
        int maxStep = 0; for (int i = 0; i < 5; i++) { c.step(DT, up); for (int k = 0; k < 30; k++) c.step(DT, none); maxStep = Math.max(maxStep, c.speedStep); }
        check("gas taps go 1, 2, 3 and never higher", maxStep == 3 && has(c, "STEP", "top"), "max " + maxStep);
        for (int k = 0; k < 120; k++) c.step(DT, none);
        check("the ship keeps step 3 without holding anything", Math.abs(c.v - Physics.STEP_V[2]) < 0.01f || c.spinT > 0, Race.fmt(c.v));
        int minStep = 9; for (int i = 0; i < 5; i++) { c.step(DT, down); minStep = Math.min(minStep, c.speedStep); }
        check("brake taps go down to 1 and never lower", minStep == 1 && has(c, "STEP", "bottom"), "min " + minStep);

        Race w = new Race(t); w.speedStep = 2;
        for (int k = 0; k < 120; k++) w.step(DT, none);
        w.held = Item.WARP; Race.Input use = new Race.Input(); use.use = true; w.step(DT, use);
        float peak = 0; int peakLevel = 0;
        for (int k = 0; k < 60 * 2; k++) { w.step(DT, none); peak = Math.max(peak, w.v); peakLevel = Math.max(peakLevel, w.speedLevel()); }
        for (int k = 0; k < 60 * 3; k++) w.step(DT, none);
        check("warp reaches the fourth level, faster than step 3", peakLevel == 4 && peak > Physics.STEP_V[2] + 0.02f, "peak " + Race.fmt(peak));
        check("after warp the ship returns to its chosen step", has(w, "WARP_END", null) && w.speedStep == 2 && Math.abs(w.v - Physics.STEP_V[1]) < 0.02f, Race.fmt(w.v));

        Race e = new Race(t); e.step(DT, use);
        check("firing with no ammo says it is empty", has(e, "EMPTY", null), "");

        boolean steerOk = true;
        for (int st = 1; st <= 3; st++) {
            Race sr = new Race(t); sr.speedStep = st;
            for (int k = 0; k < 60; k++) sr.step(DT, none);
            Race.Input l = new Race.Input(); l.left = true; sr.step(DT, l);
            for (int k = 0; k < 30; k++) sr.step(DT, none);
            steerOk &= sr.lane == 1 && Math.abs(sr.off - Track.laneOffset(1)) < 0.002f;
        }
        check("steering works at every step", steerOk, "");

        // ---- a shot fired into a corner is thrown outwards and bumps the side rail ----
        Race bc = new Race(t);
        bc.s = t.segment("Turn 1").s0 - 0.05f; bc.speedStep = 3; bc.v = Physics.STEP_V[2];
        bc.held = Item.METEOR; bc.step(DT, use);
        bc.lane = 3; // steer away so the ship does not run into its own shot
        for (int k = 0; k < 60 * 4; k++) { bc.step(DT, none); bc.speedStep = 1; }
        check("a thrown meteor rock in a corner bumps the side rail", has(bc, "BUMP", "METEOR"), "");

        // ---- meteorites crossing the track ----
        Race mt = new Race(t);
        Race.Crossing cr = mt.crossings.get(0);
        float[] first = null;
        // park the ship right on the crossing and wait through two passes
        for (int k = 0; k < 60 * 6; k++) { mt.s = cr.s; mt.v = 0; mt.speedStep = 1; mt.step(DT, none); float[] mm = mt.meteor(cr); if (first == null && mm != null) first = mm; }
        check("a meteorite starts outside the track, so it can be seen coming", first != null && Math.abs(first[0]) > Track.HALF_W * 2, first == null ? "none" : Race.fmt(first[0]));
        check("a meteorite hits a ship waiting on its path", has(mt, "HIT", "METEOR"), "");
        // a ship passing the crossing between two meteorites gets through: find a moment when none is on the track there
        Race ok = new Race(t); Race.Crossing c0 = ok.crossings.get(0);
        float clear = -1;
        for (float tt = 0; tt < Physics.METEOR_PERIOD; tt += 0.02f) { ok.time = tt; float[] mm = ok.meteor(c0); if (mm == null) { clear = tt; break; } }
        ok.time = clear; ok.s = c0.s - 0.01f; ok.v = Physics.STEP_V[2]; ok.speedStep = 3;
        for (int k = 0; k < 10; k++) ok.step(DT, none);
        check("timing it right (speed up or slow down) gets you past a meteorite", !has(ok, "HIT", "METEOR") && ok.dist(c0.s, ok.s) > 0, "clear at " + Race.fmt(clear) + " s");

        String part = a.length > 0 ? a[0] : "";   // "a" to "e" = one part (they can run at the same time), nothing = everything
        if (part.isEmpty() || part.equals("a")) newChecks(t, none);
        for (String q : new String[]{"b", "d", "e"}) if (part.isEmpty() || part.equals(q)) rivalChecks(q);
        if (part.isEmpty() || part.equals("f")) { twinChecks(); portalChecks(); }
        if (part.isEmpty() || part.equals("c")) { hopChecks(); tutorialChecks(); shotChecks(); fightChecks(); togetherChecks(); smoothChecks(); moonChecks(); damageChecks(); climateChecks(); pullUpChecks(); }

        for (String line : out) System.out.println(line);
        System.out.println("SUMMARY " + pass + " passed, " + fail + " failed. Lap 1 by autopilot: " + Race.fmt(lap1) + " s");
        if (fail > 0) System.exit(1);
    }

    /** Races run side by side, one per processor (each has its own track and ships), and come back in order. */
    interface Job { int[] run(int k); }
    static int[][] many(int n, Job j) { return java.util.stream.IntStream.range(0, n).parallel().mapToObj(j::run).toArray(int[][]::new); }
    /** Planet k's Grand Prix race, flown at step 3 with no hands. */
    static int[] flatOut(int k) {
        Cosmos.Planet p = Cosmos.planet(k); Track t = Track.generate(p.seed, 2f, 0.11f); Race r = new Race(t, Terrain.make(t, p)); r.addRivals(5, 3, p.seed);
        r.rivalLevel = k / 5 / 5f; r.season = k / 29f; r.climate = k / 5; Race.Input in = new Race.Input();
        for (int i = 0; i < 60 * 700 && r.finishTime < 0 && !r.out; i++) { in.clear(); in.up = r.speedStep < 3; r.step(DT, in); r.events.clear(); }
        return new int[]{r.out || r.finishTime < 0 ? 9 : r.place()};
    }
    /** One race against the 5 rivals; mode 0 = the autopilot, 1 = lazy (never step 3, never steers). {place, rivals finished, overlaps, rival fires, rival falls}. */
    static int[] rivalRace(Track t, Terrain g, long seed, int mode, float level) { return rivalRace(t, g, seed, mode, level, 0f); }
    static int[] rivalRace(Track t, Terrain g, long seed, int mode, float level, float season) {
        Race r = g == null ? new Race(t) : new Race(t, g); r.addRivals(5, 3, seed); r.rivalLevel = level; r.season = season;
        Race.Input in = new Race.Input(); int overlaps = 0, fires = 0, falls = 0;
        for (int i = 0; i < 60 * 900; i++) {   // 3 long laps (up to 62 long since the hills, 0.86) and the last rival home
            boolean all = r.raceDone(); for (Rival x : r.rivals) all &= x.finished(); if (all) break;
            r.events.clear(); r.autopilot(in);
            if (mode == 1) { in.left = in.right = false; if (r.speedStep >= 2) in.up = false; if (r.speedStep > 2) in.down = true; }
            r.step(DT, in);
            for (Race.Event e : r.events) { if (e.type.equals("RIVAL_FIRE")) fires++; if (e.type.equals("RIVAL_FALL")) falls++; }
            for (Rival a : r.rivals) for (Rival b : r.rivals)
                if (a != b && a.falling == 0 && b.falling == 0 && !a.airborne(t) && !b.airborne(t) && Math.abs(a.off - b.off) < 0.01f && Math.abs(r.dist(a.s, b.s)) < 0.02f) overlaps++;
        }
        int done = 0; for (Rival x : r.rivals) if (x.finished() || x.out) done++;   // knocked out by damage counts as done
        return new int[]{r.raceDone() ? (r.out ? 6 : r.finishPlace) : 9, done, overlaps, fires, falls};
    }

    /** Racing together: a friend's taps fly a rival ship (speed step, lanes); the computer no longer decides for it. */
    /** Dec 25: rockets fly straight, their blast reaches the lanes beside at half strength, thrown rocks bounce three times. */
    static void shotChecks() {
        Track t = Track.first(); Race.Input none = new Race.Input();
        Track.Segment turn = t.segment("Turn 1"); float side = Math.signum(t.kappa(turn.at(0.5f)));   // + = the inside is on the left
        int in = side > 0 ? Track.LANES - 1 : 0, outer = Track.LANES - 1 - in;
        Race r = new Race(t); r.things.clear(); r.s = 0; r.v = 0; float o0 = Track.laneOffset(in);
        Race.Thing k = new Race.Thing(Item.ROCKET, Race.Owner.PLAYER, turn.s0 - 0.25f, o0, 1.4f, 0); r.things.add(k);
        float[] p0 = t.pose(k.s, k.off); float atTurn = 9, far = 0; int lanes = 0; float[] last = p0;
        while (r.things.contains(k)) { r.step(DT, none); if (!r.things.contains(k)) break; if (r.dist(k.s, turn.s0) > 0) atTurn = k.off;
            last = t.pose(k.s, k.off); float c = (float) Math.cos(p0[3]), n = (float) Math.sin(p0[3]); far = Math.max(far, Math.abs(-(last[0] - p0[0]) * n + (last[2] - p0[2]) * c)); lanes = Math.max(lanes, Math.round(Math.abs(k.off - o0) / Track.LANE_W)); }
        check("a rocket stays in its lane on a straight", Math.abs(atTurn - o0) < 0.002f, "off " + atTurn);
        check("a rocket flies a straight line over the board through a corner", far < 0.012f, "strays " + far);
        check("fired into a corner it crosses the lanes and blows up at the outside rail", lanes >= 2 && has(r, "BLAST", "rocket"), lanes + " lanes");

        // a ship on another lane, standing where the straight line crosses it
        Race h = new Race(t); h.addRivals(3, 3, 1); h.things.clear(); h.s = 0; h.v = 0; h.time = 1;
        Race.Thing f = new Race.Thing(Item.ROCKET, Race.Owner.PLAYER, turn.s0 - 0.1f, o0, 1.4f, 0), probe = new Race.Thing(Item.ROCKET, Race.Owner.PLAYER, f.s, o0, 1.4f, 0);
        Race pr = new Race(t); pr.things.clear(); pr.things.add(probe); while (Math.abs(probe.off - o0) < 1.8f * Track.LANE_W && pr.things.contains(probe)) pr.step(DT, none);
        Rival a = h.rivals.get(0), b = h.rivals.get(1), c = h.rivals.get(2); int la = in + (outer > in ? 2 : -2);
        h.things.add(f); boolean hit = false;
        for (int i = 0; i < 90 && !hit; i++) { hold(a, probe.s, la); hold(b, probe.s, outer); hold(c, probe.s, in); h.step(DT, none); hit = a.spinT > 0; }
        check("a rocket fired into a corner hits a ship two lanes away", hit, "");
        check("its blast reaches the lane beside at half strength", b.spinT > 0 && b.spinT <= Physics.SPIN_T / 2 + 0.001f && Math.abs(b.hull() - a.hull() / 2) < 0.01f, "hull " + b.hull() + " of " + a.hull() + ", spin " + b.spinT + " of " + a.spinT);
        check("its blast does not reach two lanes away", c.spinT <= 0 && c.hull() == 0, "hull " + c.hull());

        // the player beside a rival's blast; and beside their own
        for (Race.Owner w : new Race.Owner[]{Race.Owner.RIVAL, Race.Owner.PLAYER}) {
            Race q = new Race(t); q.addRivals(1, 3, 1); q.things.clear(); q.s = 1f; q.lane = 1; q.off = Track.laneOffset(1); q.v = 0.5f; hold(q.rivals.get(0), 1.01f, 2);
            Race.Thing z = new Race.Thing(Item.ROCKET, w, 1.01f, Track.laneOffset(2), 0, 0); z.age = 1; q.things.add(z); q.step(DT, none);
            if (w == Race.Owner.RIVAL) check("the player beside a blast spins half as long", q.spinT > 0 && q.spinT <= Physics.SPIN_T / 2 && has(q, "SPIN", "blast"), "spin " + q.spinT);
            else check("a player's own blast spares them", q.spinT <= 0 && q.hull() == 0, "spin " + q.spinT);
        }

        // rocks
        int most = 0, least = 9; boolean rest = true, inside = true;
        for (int seed = 1; seed <= 12; seed++) { Track g = Track.generate(seed, 2f, 0.11f); Race m = new Race(g); m.things.clear(); m.s = 0;
            for (int j = 0; j < 8; j++) { Race.Thing z = new Race.Thing(Item.METEOR, Race.Owner.PLAYER, g.length() * j / 8f, Track.laneOffset(j % Track.LANES), 1.3f, 0); if (g.segmentAt(z.s).air()) continue; m.things.clear(); m.things.add(z); m.events.clear();
                for (int i = 0; i < 900 && m.things.contains(z) && !z.stopped; i++) { m.s = g.wrap(z.s + g.length() / 2); m.v = 0; m.spinT = 1; m.step(DT, none); inside &= Math.abs(z.off) <= Track.HALF_W; }
                int n = 0; for (Race.Event e : m.events) if (e.type.equals("BUMP")) n++; most = Math.max(most, n); rest &= !m.things.contains(z) && has(m, "BREAK", "METEOR") && !has(m, "STOP", "METEOR"); } }
        check("a thrown rock bounces three times at most, stays on the road and always ends in pieces", most == Physics.ROCK_BOUNCES && rest && inside, "most " + most + ", rest " + rest + ", inside " + inside);
        Race bh = new Race(t); bh.addRivals(1, 3, 1); bh.things.clear(); bh.s = 0; Rival hr = bh.rivals.get(0); hold(hr, 1f, 1);
        Race.Thing bz = new Race.Thing(Item.METEOR, Race.Owner.PLAYER, 1f, Track.laneOffset(1), 0.5f, 0); bz.age = 1; bh.things.add(bz); bh.step(DT, none);
        check("a rock that hits a ship breaks apart on it", hr.slowT > 0 && has(bh, "BREAK", "METEOR") && bh.breaks.size() == 1, "");
        // a crossing meteorite: gone after the first ship it hits, back on its next pass; a watching phone sees the same
        Race cm = new Race(t); Race.Crossing cx = cm.crossings.get(0); int hits = 0, flying = 0, returns = 0; boolean gone = false, same = true; Race wa = new Race(t);
        for (int i = 0; i < 60 * 9; i++) { cm.s = cx.s; cm.v = 0; cm.spinT = 0; cm.events.clear(); cm.step(DT, none); if (has(cm, "HIT", "METEOR")) { hits++; gone = true; flying = 0; same &= cm.breaks.size() == 1; }
            wa.time = cm.time; wa.breaks.clear(); wa.breaks.addAll(cm.breaks); wa.matchBreaks(); same &= (wa.meteor(wa.crossings.get(0)) == null) == (cm.meteor(cx) == null);
            boolean now = cm.meteor(cx) != null; if (gone && now) { returns++; gone = false; } if (has(cm, "HIT", "METEOR") && now) flying++; if (flying > 0) same = false; }
        check("a crossing meteorite breaks apart on the ship it hits, and comes again on its next pass", hits >= 2 && returns >= 1 && same, hits + " hits, " + returns + " returns, same on a watching phone " + same);
        boolean boom = true; for (int seed = 1; seed <= 12; seed++) { Track g = Track.generate(seed, 2f, 0.11f); Race m = new Race(g);
            for (int j = 0; j < 8; j++) { Race.Thing z = new Race.Thing(Item.ROCKET, Race.Owner.PLAYER, g.length() * j / 8f, Track.laneOffset(j % Track.LANES), 1.4f, 0); if (g.segmentAt(z.s).air()) continue; m.things.clear(); m.things.add(z); m.events.clear();
                for (int i = 0; i < 300 && m.things.contains(z); i++) { m.s = g.wrap(z.s + g.length() / 2); m.v = 0; m.spinT = 1; m.step(DT, none); } boom &= !m.things.contains(z) && has(m, "BLAST", "rocket"); } }
        check("every rocket ends in an explosion", boom, "");
        Race s = new Race(t); s.things.clear(); s.s = 0; Race.Thing z = new Race.Thing(Item.METEOR, Race.Owner.PLAYER, turn.s0 - 0.1f, o0, 1.2f, 0); s.things.add(z); s.step(DT, none);
        check("a rock on a straight keeps its lane", Math.abs(z.off - o0) < 0.002f, "off " + z.off);
    }
    /** Dec 25: rivals that fight back, and the player's aiming line. */
    static void fightChecks() {
        Race.Input in = new Race.Input(); int atMe = 0, warned = 0, each = 0, kinds = 0; float gapMin = 99; java.util.Set<String> used = new java.util.HashSet<>();
        for (int seed = 1; seed <= 6; seed++) {
            Race r = new Race(Track.generate(seed, 2f, 0.11f)); r.addRivals(5, 3, seed); float since = -1, last = -99;
            for (int i = 0; i < 60 * 400 && !r.raceDone(); i++) { r.events.clear(); r.autopilot(in); r.step(DT, in);
                if (r.lockT <= 0) since = -1; else if (since < 0) since = r.time;
                boolean ahead = false; for (Race.Event e : r.events) if (e.type.equals("RIVAL_FIRE")) { used.add(e.detail); ahead = e.detail.equals("ROCKET") || e.detail.equals("METEOR"); }
                for (Race.Event e : r.events) { if (e.type.equals("RIVAL_HITS")) each++; if (e.type.equals("AT_ME")) { atMe++; gapMin = Math.min(gapMin, r.time - last); last = r.time; if (!ahead || since >= 0 && r.time - since >= Physics.LOCK_T - 0.1f) warned++; } } } }
        check("fight: rivals shoot at the player and at each other", atMe >= 3 && each >= 6, atMe + " at me, " + each + " hits on each other in 6 races");
        check("fight: rivals use every weapon", used.size() == 5, used.toString());
        check("fight: a shot from behind always comes after a full warning", warned == atMe, warned + " of " + atMe);
        check("fight: the player gets a rest between shots", gapMin >= Physics.QUIET_T * 0.9f, "shortest " + gapMin);

        // the lock on a straight road: stay and be hit, change lanes and be missed
        Track t = Track.first(); float at = t.segment("Start straight").s0; boolean[] got = new boolean[2];
        for (int d = 0; d < 2; d++) { Race q = new Race(t); q.addRivals(1, 3, 2); q.pickups.clear(); q.things.clear(); q.crossings.clear(); Rival r = q.rivals.get(0); r.held = Item.ROCKET; r.fireWait = 0; Race.Input none = new Race.Input();
            for (int i = 0; i < 60 * 14; i++) { int ln = d == 1 && q.lockT > 0.6f ? 3 : 1; q.s = at + 0.25f; q.v = 0; q.lane = ln; q.off = Track.laneOffset(ln); hold(r, at + 0.02f, 1); q.events.clear(); q.step(DT, none); got[d] |= has(q, "SPIN", "rocket"); } }
        check("fight: staying in the lane gets hit, changing lanes gets away", got[0] && !got[1], got[0] + " / " + got[1]);

        Race g = new Race(t); g.addRivals(2, 3, 1); g.things.clear(); Rival v = g.rivals.get(0); hold(v, at + 0.1f, 1); Race.Thing z = new Race.Thing(Item.ROCKET, Race.Owner.PLAYER, v.s, v.off, 0, 0); z.age = 1; g.things.add(z); g.step(DT, in.clear());
        check("fight: a rival I hit comes after me", v.grudge == -1 && has(g, "GRUDGE", v.name), "grudge " + v.grudge);

        // a friend's bonuses are counted like the player's: a rocket that crossed a lane, on another ship and on the host; one that flew straight earns nothing
        int[] paid = new int[4];
        for (int d = 0; d < 4; d++) { Race h = new Race(t); h.addRivals(2, 3, 1); h.things.clear(); h.crossings.clear(); h.pickups.clear(); Rival f = h.rivals.get(0), o = h.rivals.get(1); f.human = true; f.humanStep = 1; hold(f, at + 0.05f, 3); hold(o, at + 0.15f, 1);
            h.s = at + (d % 2 == 0 ? 0.3f : 0.15f); if (d % 2 == 1) hold(o, at + 0.3f, 1); h.lane = 1; h.off = Track.laneOffset(1); h.v = 0;
            Race.Thing y = new Race.Thing(Item.ROCKET, Race.Owner.RIVAL, at + 0.15f, Track.laneOffset(d < 2 ? 2 : 1), 0, 0); y.age = 1; y.by = f; y.off = Track.laneOffset(1); h.things.add(y); h.step(DT, in.clear()); paid[d] = f.bends + 10 * h.bends + 100 * o.bends; }
        check("score: a friend's rocket round a bend counts for the friend, a straight one for nobody", paid[0] == 1 && paid[1] == 1 && paid[2] == 0 && paid[3] == 0, java.util.Arrays.toString(paid));
        int fl = 0, pl = 0;
        for (int seed = 1; seed <= 40 && (fl == 0 || pl == 0); seed++) { Track w = Track.generate(seed, 2f, 0.11f); Track.Segment lp = null; for (Track.Segment q : w.segments) if (w.isLeap(q)) lp = q; if (lp == null) continue;
            Race h = new Race(w); h.addRivals(1, 3, 1); h.things.clear(); h.crossings.clear(); h.pickups.clear(); Rival f = h.rivals.get(0); f.human = true; f.humanStep = 3; hold(f, w.wrap(lp.s0 - 0.05f), 1); f.v = Physics.STEP_V[2]; f.step = 3; h.s = w.wrap(lp.s0 - 0.05f); h.lane = 2; h.off = Track.laneOffset(2); h.v = Physics.STEP_V[2]; h.speedStep = 3;
            for (int i = 0; i < 240; i++) h.step(DT, in.clear()); fl += f.leaps; pl += h.leaps; }
        check("score: a friend's clean leap counts as the player's does", fl >= 1 && pl >= 1 && fl == pl, "friend " + fl + ", player " + pl);

        // perils can be shot: a rocket goes off on the first and clears those around it, a rock sweeps every one on its way; the line says which
        for (Item k : new Item[]{Item.ROCKET, Item.METEOR}) { Race h = new Race(t); h.addRivals(1, 3, 1); h.things.clear(); h.crossings.clear(); h.pickups.clear(); Rival o = h.rivals.get(0); h.s = at + 0.02f; h.lane = 1; h.off = Track.laneOffset(1); h.v = Physics.STEP_V[2]; h.held = k;
            float[][] put = {{0.12f, 1}, {0.17f, 2}, {0.32f, 1}, {0.32f, 3}}; Race.Thing[] pr = new Race.Thing[4]; Item[] kd = {Item.SLICK, Item.ICE, Item.GLUE, Item.SLICK};
            for (int i = 0; i < 4; i++) { pr[i] = new Race.Thing(kd[i], Race.Owner.TRACK, at + put[i][0], Track.laneOffset((int) put[i][1]), 0, 0); pr[i].stopped = true; h.things.add(pr[i]); }
            hold(o, at + 0.45f, 1); h.aimLine(); java.util.Set<Race.Thing> said = new java.util.HashSet<>(h.aimPerils); boolean seen = h.aimNear == 0, blocked = h.aimHit < 0; Race.Input use = new Race.Input(); use.use = true; int clears = 0; boolean rivalHit = false;
            for (int i = 0; i < 150; i++) { hold(o, at + 0.45f, 1); if (i > 0) h.v = 0; h.s = at + 0.02f; h.events.clear(); h.step(DT, i == 0 ? use : in.clear()); for (Race.Event e : h.events) if (e.type.equals("CLEAR")) clears++; rivalHit |= has(h, "HIT_RIVAL", o.name); }
            String left = ""; for (int i = 0; i < 4; i++) left += h.things.contains(pr[i]) ? "1" : "0"; boolean asSaid = true; for (Race.Thing z2 : pr) asSaid &= said.contains(z2) != h.things.contains(z2);
            boolean rk = k == Item.ROCKET;
            check("perils: a " + (rk ? "rocket goes off on the first and clears its blast" : "rock sweeps its lane and rolls on to the ship"), left.equals(rk ? "0011" : "0101") && clears == 2 && asSaid && seen && rivalHit != rk && blocked == rk, "left " + left + ", cleared " + clears + ", the line told it " + asSaid + ", ship seen " + seen + ", ship hit " + rivalHit); }

        // rivals buy parts too: never more than their money, more as they win more, all the shelf only for the best near the end
        boolean fair = true, grows = true; int[] cost = {0, 500, 1500, 3200};
        for (int who = 0; who < 6; who++) for (int k = 0; k <= 30; k++) for (int p = k; p <= 10 * k; p += 3) { int[] lv = Shop.parts(who, p, k); int c = 0, n = 0, m = 0; for (int x : lv) { c += cost[x]; n += x; } for (int x : Shop.parts(who, p + 3, k)) m += x; fair &= c <= Shop.earned(p, k) && lv[3] == 0; grows &= m >= n; }
        check("shop: rivals never spend more than they won, and winning buys more", fair && grows, "fair " + fair + ", grows " + grows);
        check("shop: nobody starts with parts; a front runner has them all by the end", java.util.Arrays.stream(Shop.parts(3, 0, 0)).sum() == 0 && java.util.Arrays.stream(Shop.parts(3, 170, 29)).sum() == 9, java.util.Arrays.toString(Shop.parts(3, 170, 29)));
        float[] went = new float[2];
        for (int d = 0; d < 2; d++) { Race h = new Race(t); h.addRivals(1, 3, 1); h.things.clear(); h.crossings.clear(); h.pickups.clear(); Rival f = h.rivals.get(0); if (d == 1) f.parts[0] = 3; h.s = at + 0.02f; float p0 = f.progress(t); for (int i = 0; i < 240; i++) { h.step(DT, in.clear()); } went[d] = f.progress(t) - p0; }
        check("shop: a bought engine really makes a rival faster", went[1] > went[0] * 1.02f, went[0] + " / " + went[1]);

        // the aiming line is the shot's real flight, and the marked ship is the one that gets hit
        float worst = 0; int marks = 0, right = 0, points = 0, bent = 0;
        for (int seed = 1; seed <= 10; seed++) for (Item k : new Item[]{Item.ROCKET, Item.METEOR}) { Track w = Track.generate(seed, 2f, 0.11f);
            for (int j = 0; j < 12; j++) { Race a = new Race(w); a.addRivals(1, 3, 1); a.things.clear(); a.pickups.clear(); a.crossings.clear(); a.s = w.length() * j / 12f; a.lane = j % 4; a.off = Track.laneOffset(a.lane); a.v = Physics.STEP_V[2]; Rival o = a.rivals.get(0); o.human = true; o.humanStep = 1;
                hold(o, w.wrap(a.s + 0.35f), (j + seed) % 4); a.held = k; List<float[]> l = a.aimLine(); if (l == null) continue; int hit = a.aimHit;
                if (hit >= 0) { marks++; Race.Input use = new Race.Input(); use.use = true; boolean ok = false; for (int i = 0; i < 240; i++) { hold(o, w.wrap(o.s), o.lane); o.spinT = Math.min(o.spinT, 0); a.events.clear(); a.step(DT, i == 0 ? use : in.clear()); if (has(a, "HIT_RIVAL", o.name)) { ok = true; break; } } if (ok) right++; }
                else { Race.Thing f = new Race.Thing(k, Race.Owner.PLAYER, l.get(0)[0], l.get(0)[1], a.v + (k == Item.ROCKET ? Physics.ROCKET_SPEED : Physics.SHOT_SPEED), 0); Race b = new Race(w); b.things.clear(); b.things.add(f); b.s = w.wrap(f.s + w.length() / 2);
                    for (int i = 1; i < l.size() - 1; i++) { b.v = 0; b.spinT = 1; b.step(DT, in.clear()); b.v = 0; b.spinT = 1; b.step(DT, in.clear()); if (!b.things.contains(f)) break; points++; if (Math.abs(f.off - l.get(0)[1]) > 0.03f) bent++; worst = Math.max(worst, Math.max(Math.abs(b.dist(f.s, l.get(i)[0])), Math.abs(f.off - l.get(i)[1]))); } } } }
        check("aim: the line is the real flight", worst < 0.004f && points > 500 && bent > 100, "worst " + worst + " over " + points + " places, " + bent + " of them off the lane");
        check("aim: the marked ship is the one that gets hit", marks >= 8 && right >= marks * 0.9f, right + " of " + marks);
    }
    private static void hold(Rival r, float s, int lane) { r.s = s; r.lane = lane; r.off = Track.laneOffset(lane); r.v = 0; }

    static void togetherChecks() {
        Race r = new Race(Track.generate(5, 2f, 0.11f)); r.addRivals(5, 3, 5); Race.Input none = new Race.Input();
        Rival f = r.rivals.get(0); f.human = true; f.humanStep = 1;
        Race.Input up = new Race.Input(); up.up = true; r.humanTaps(f, up); r.humanTaps(f, up); r.humanTaps(f, up);
        check("together: a friend's taps set the speed step (top 3)", f.humanStep == 3, "step " + f.humanStep);
        int before = f.lane; Race.Input left = new Race.Input(); left.left = true; r.humanTaps(f, left);
        check("together: a friend's left tap moves one lane", f.lane == Math.min(before + 1, Track.LANES - 1), before + " -> " + f.lane);
        int lane = f.lane; float s0 = f.progress(r.track);
        for (int i = 0; i < 300; i++) { r.events.clear(); r.autopilot(none); r.step(DT, none); }
        check("together: the friend's ship keeps its lane and moves (no computer steering)", f.lane == lane && f.progress(r.track) > s0 + 0.1f, "lane " + f.lane + ", moved " + (f.progress(r.track) - s0));
        // Nov 16: a friend's own Weapons and Shield parts
        Race.Input fire = new Race.Input(); fire.use = true;
        f.humanShieldX = 1.5f; f.held = Item.SHIELD; r.humanTaps(f, fire); r.events.clear(); r.step(DT, none);
        check("together: a friend can raise a shield, as long as their Shield part says", f.held == null && Math.abs(f.shieldT - Physics.SHIELD_T * 1.5f) < 0.2f, "shield " + f.shieldT);
        f.spinT = 0; Race.Thing rk = new Race.Thing(Item.ROCKET, Race.Owner.PLAYER, f.s, f.off, 0, 0); rk.age = 1f; r.things.add(rk);
        r.events.clear(); r.step(DT, none);
        check("together: a friend's shield takes a rocket (no spin, shield gone)", f.spinT == 0 && f.shieldT == 0 && !r.things.contains(rk), "spin " + f.spinT + ", shield " + f.shieldT);
        float[] rv = new float[2]; float[] wx = {1f, 1.3f};
        for (int k = 0; k < 2; k++) {
            f.humanWeaponX = wx[k]; f.held = Item.ROCKET; f.spinT = 0; r.things.clear(); r.humanTaps(f, fire); r.events.clear(); r.step(DT, none);
            for (Race.Thing t : r.things) if (t.owner == Race.Owner.RIVAL && t.kind == Item.ROCKET) rv[k] = t.v - f.v;
        }
        check("together: a friend's Weapons part makes their rockets faster", rv[0] > 0 && rv[1] > rv[0] * 1.15f, rv[0] + " -> " + rv[1]);
    }
    static void rivalChecks(String q) {
        if (q.equals("b")) {
        int wins = 0, top2 = 0, lazyLast = 0, finishedAll = 0, overlaps = 0, fires = 0, falls = 0, n = 30;
        int[][] runs = many(n * 2, k -> rivalRace(Track.generate(k / 2 + 1, 2f, 0.11f), null, k / 2 + 1, k % 2, 0f));
        for (int k = 0; k < n; k++) {
            int[] a = runs[k * 2];
            if (a[0] == 1) wins++; if (a[0] <= 2) top2++; if (a[1] == 5) finishedAll++; overlaps += a[2]; fires += a[3]; falls += a[4];
            int[] b = runs[k * 2 + 1];
            if (b[0] >= 5 || b[0] == 9) lazyLast++;
        }
        check("rivals: every rival finishes the 3 laps on 30 random tracks", finishedAll == n, finishedAll + "/" + n);
        // 60 tracks: on 240 this driver wins 45% (0.78) and 47% (0.79) and is 1st or 2nd in 61% and 60%; the first 30 alone gave 17 and 14 wins
        int[][] more = many(n, k -> rivalRace(Track.generate(k + n + 1, 2f, 0.11f), null, k + n + 1, 0, 0f)); int w2 = wins, t2 = top2;
        for (int[] m : more) { if (m[0] == 1) w2++; if (m[0] <= 2) t2++; }
        check("rivals: always beatable (a good driver wins about half the races on the kindest Sun)", w2 >= n * 2 * 0.38f && t2 >= n * 2 * 0.5f, w2 + " wins, " + t2 + " top-2 of " + n * 2);
        check("rivals: not a pushover (a lazy driver, never on step 3, comes last)", lazyLast >= n * 0.8f, lazyLast + "/" + n);
        check("rivals: ships block, never drive through each other in a lane", overlaps == 0, overlaps + "");
        check("rivals: they fire at the player and sometimes miss a Moon pass", fires > n && falls > 0 && falls < n * 8, fires + " shots, " + falls + " falls");
        }
        if (q.equals("d")) {
        int planetsOk = 0;
        for (int[] a : many(30, k -> { Cosmos.Planet p = Cosmos.SUNS[k / 5].planets[k % 5]; Track t = Track.generate(p.seed, 2f, 0.11f); return rivalRace(t, Terrain.make(t, p), p.seed, 0, k / 5 / 5f); })) {
            if (a[1] == 5 && a[0] != 9) planetsOk++;
        }
        check("rivals: a full race finishes on every planet (rivals harder Sun by Sun)", planetsOk == 30, planetsOk + "/30");
        }
        if (q.equals("d")) {   // Dec 25: full speed, no hands on the phone, must not be a way to win
            int flat = 0; for (int[] a : many(30, k -> flatOut(k))) if (a[0] == 1) flat++;
            check("corners: full speed without ever steering or braking hardly ever wins", flat <= 4, flat + " wins on the 30 planets");
        }
        if (!q.equals("e")) return;
        {   // founder 2026-12-02 "season grows": the last race of a Grand Prix is a real fight, the first stays as it was
            // the last race over 48 tracks: a win there is about 1 in 10, and 20 tracks can miss them all (Dec 25)
            int w0 = 0, w1 = 0, fin = 0, m = 48, m0 = 20;
            for (int[] z : many(m0, k -> rivalRace(Track.generate(k + 1, 2f, 0.11f), null, k + 1, 0, 0, 0))) if (z[0] == 1) w0++;
            for (int[] z : many(m, k -> rivalRace(Track.generate(k + 1, 2f, 0.11f), null, k + 1, 0, 1, 1))) { if (z[0] == 1) w1++; if (z[1] == 5 && z[0] != 9) fin++; }
            check("season grows: the last race is much harder than the first", w1 / (float) m < w0 / (float) m0 && w1 <= m * 0.6f, w0 + " of " + m0 + " won in the first race, " + w1 + " of " + m + " in the last");
            check("season grows: the last race still finishes and can be won", fin == m && w1 > 0, fin + " finished, " + w1 + " wins");
        }
        {   // the ghost sits out, places add up, the finish order has everyone
            Race r = new Race(Track.generate(5, 2f, 0.11f)); r.addRivals(5, 3, 5);
            check("rivals: start grid, six pilots, the player is 3rd of 6, no ghost", r.place() == 3 && r.ghost() == null && r.order().size() == 6, "place " + r.place());
            Rival a = r.neighbour(1), b = r.neighbour(-1);
            check("rivals: the ship just ahead and just behind on the grid, gaps in seconds", a == r.rivals.get(1) && b == r.rivals.get(2)
                && Math.abs(r.gapSeconds(a) - 0.07f / Physics.STEP_V[0]) < 0.01f && Math.abs(r.gapSeconds(b) - 0.05f / Physics.STEP_V[0]) < 0.01f,
                (a == null ? "-" : a.name) + " / " + (b == null ? "-" : b.name));
        }
        {   // founder 2026-12-23: friends racing for fun celebrate the best friend, a Grand Prix the real winner
            boolean all = true, home = true;
            for (int w = 0; w < 6; w++) { Race fl = new Race(Track.generate(5, 2f, 0.11f)); fl.addRivals(5, 3, 5); fl.fly(w, true); int seen = 1 << w;
                for (Rival v : fl.rivals) { seen |= 1 << v.who(); if (v.homeSun != Rival.sunOf(v.who()) || !v.name.equals(Rival.pilot(v.who(), false)) || v.color != Rival.colorOf(v.who())) home = false; }
                if (seen != 63 || fl.homeSun != Rival.sunOf(w)) all = false; for (int k = 0; k < 6; k++) if (Rival.swap(w, Rival.swap(w, k)) != k) all = false; }
            check("pilots: whichever ship the player takes, all six ships race once", all, ""); check("pilots: each rival has its own ship's name, colour and home Sun", home, "");
            Race r = new Race(Track.generate(5, 2f, 0.11f)); r.addRivals(5, 3, 5); Rival bram = r.rivals.get(1), ana = r.rivals.get(3); ana.friend = true; r.time = 140f;
            bram.finishTime = 120f; check("celebration: the computer crosses first: nobody yet among friends, itself in a Grand Prix", r.firstHome(true) == -2 && r.firstHome(false) == 1, r.firstHome(true) + " / " + r.firstHome(false));
            ana.finishTime = 125f; r.finishTime = 130f;
            check("celebration: the best friend stands first on a friends' podium", r.firstHome(true) == 3 && r.celebrated(true).equals(java.util.Arrays.asList(ana, null)), "home " + r.firstHome(true));
            check("celebration: a Grand Prix keeps the real top three", r.celebrated(false).subList(0, 3).equals(java.util.Arrays.asList(bram, ana, null)) && r.firstHome(false) == 1, "");
            check("celebration: the friend who lost sees the garage, the real place stays 3rd; not in a Grand Prix", r.toGarage(true) && !r.toGarage(false) && r.place() == 3, "place " + r.place());
            r.finishTime = 122f; check("celebration: the best friend doesn't", !r.toGarage(true) && r.firstHome(true) == -1, "");
            ana.friend = false; check("celebration: alone against the computer nothing changes", r.firstHome(true) == 1 && r.celebrated(true).size() == 6 && !r.toGarage(true), "");
            for (Rival x : r.rivals) x.finishTime = 100f; check("celebration: alone and last: the garage", r.toGarage(true) && r.toGarage(false), "place " + r.place());
        }
        {   // founder 2026-12-23: "Place 5 of 6 said the title, yet the place on the list was 6th": two ships over the line in the same step
            Track t = Track.generate(5, 2f, 0.11f); int agree = 0, fair = 0, same = 0, said = 0, m = 400; java.util.Random dice = new java.util.Random(9); Race.Input in = new Race.Input();
            for (int k = 0; k < m; k++) {
                Race r = new Race(t); r.addRivals(5, 3, 5); float L = t.length(); r.time = 60f;
                for (Rival x : r.rivals) { x.s = 0.3f; x.lapsDone = 0; }
                Rival a = r.rivals.get(2); a.lapsDone = r.lapsDone = r.raceLaps - 1; a.step = r.speedStep = 3; a.v = r.v = Physics.STEP_V[2];
                a.lane = -1; a.off = Track.laneOffset(-1); r.lane = 1; r.off = Track.laneOffset(1);
                float my = dice.nextFloat() * r.v * DT, his = dice.nextFloat() * a.v * DT; r.s = L - my; a.s = L - his;
                int told = -1; for (int i = 0; i < 12; i++) { r.step(DT, in); for (Race.Event e : r.events) if (e.type.equals("FINISH")) told = Integer.parseInt(e.detail); r.events.clear(); }
                if (r.finishTime < 0 || !a.finished()) continue;
                int inList = r.order().indexOf(null) + 1;
                if (Math.abs(r.finishTime - a.finishTime) <= DT) same++;
                if (r.place() == inList) agree++; if (told == inList && r.finishPlace == inList) said++;
                if (Math.abs(my - his) < 1e-4f || (my < his) == (inList == 1)) fair++;
            }
            check("photo finish: the title and the list always give the same place", agree == m && said == m && same == m, agree + " agree, " + said + " announced right, " + same + " within one step, of " + m);
            check("photo finish: whoever reached the line first is ahead", fair >= m * 0.97f, fair + "/" + m);
        }
        {   // the player's rocket hits a rival in its lane
            Race r = new Race(Track.generate(5, 2f, 0.11f)); r.addRivals(5, 3, 5);
            Rival k = r.rivals.get(1); r.lane = k.lane; r.off = k.off; r.held = Item.ROCKET;
            Race.Input in = new Race.Input(); boolean hit = false;
            in.use = true; r.step(DT, in); in.use = false;
            for (int i = 0; i < 120 && !hit; i++) { r.events.clear(); r.step(DT, in); hit = has(r, "HIT_RIVAL", null); }
            check("rivals: the player's rocket hits a rival (it spins)", hit, "");
        }
    }

    /** The Moon pass straight up: smooth all the way, higher floor, the other way, the right way up, lanes never cross or touch. */
    static void pullUpChecks() {
        int found = 0, smooth = 0, up = 0, back = 0, upright = 0, lanes = 0, land = 0, one = 0, falls = 0, tracks = 0;
        for (long seed = 1; seed <= 40; seed++) {
            Track t = Track.generate(seed, 2f, 0.11f); tracks++; int m = 0;
            for (Track.Segment g : t.segments) if (g.kind == Track.Kind.ORBIT) m++;
            if (m <= 1) one++;
            for (Track.Segment g : t.segments) if (g.vertical) {
                found++; boolean sm = true, ln = true;
                for (float s = g.s0 - 0.05f; s < g.s1 + 0.05f; s += Track.DS) for (int l = 0; l < Track.LANES; l++) {
                    float[] a = t.pose(s, Track.laneOffset(l)), b = t.pose(s + Track.DS, Track.laneOffset(l)); double d = Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
                    if (d > Track.DS * 2.2 ) sm = false;
                    if (l < Track.LANES - 1) { float[] c = t.pose(s, Track.laneOffset(l + 1)); double w = Math.sqrt((a[0] - c[0]) * (a[0] - c[0]) + (a[1] - c[1]) * (a[1] - c[1]) + (a[2] - c[2]) * (a[2] - c[2])); if (Math.abs(w - Track.LANE_W) > 0.003) ln = false; }
                }
                if (sm) smooth++; if (ln) lanes++;
                float[] p = t.pose(g.s0 - 0.01f, 0), q = t.pose(g.s1 + 0.01f, 0), at = t.attitude(g.s1 - 0.0005f);
                if (q[1] > p[1] + 0.05f) up++;
                if (Math.cos(q[3] - p[3]) < -0.99) back++;
                if (Math.cos(at[1]) < -0.98 && Math.cos(at[2]) < -0.98) upright++;   // turned right over twice: nose over and rolled = upright, facing back
                Race r = new Race(t); r.s = g.s0 - 0.3f; r.speedStep = 3; r.v = Physics.STEP_V[2]; Race.Input in = new Race.Input();
                for (int i = 0; i < 60 * 6 && !has(r, "LAND", "moon"); i++) r.step(DT, in);
                if (has(r, "LAND", "moon") && !has(r, "FALL", null)) land++;
            }
        }
        check("moon straight up: random tracks have them", found >= 8, found + " on " + tracks + " tracks");
        check("moon: never more than one a lap", one == tracks, one + "/" + tracks);
        check("moon straight up: smooth in every lane, no jumps", smooth == found, smooth + "/" + found);
        check("moon straight up: the lanes stay side by side all the way over", lanes == found, lanes + "/" + found);
        check("moon straight up: ends on a higher floor, facing back, right way up", up == found && back == found && upright == found, up + " " + back + " " + upright + " of " + found);
        check("moon straight up: full speed lands it", land == found, land + "/" + found);
    }

    /** What each Sun does to the whole race. */
    static void climateChecks() {
        Track t = Track.generate(5, 2f, 0.11f); Race.Input in = new Race.Input();
        String[] must = {null, "WIND", null, null, "TWINS", null}; boolean all = true; StringBuilder info = new StringBuilder(); int done = 0;
        for (int c = 0; c < 6; c++) {
            Race r = new Race(t, Terrain.make(t, Cosmos.SUNS[c])); r.climate = c; r.addRivals(5, 3, 7); r.rivalLevel = c / 5f; boolean seen = must[c] == null; int push = 0;
            for (int i = 0; i < 60 * 500 && !r.raceDone(); i++) { r.events.clear(); r.autopilot(in); r.step(DT, in); if (must[c] != null) seen |= has(r, must[c], null); if (has(r, "WIND", null) || has(r, "TWINS", null)) push++; }
            if (r.raceDone()) done++; all &= seen; info.append(push).append(' ');
        }
        check("Suns: a full race comes to its end under each of the six", done == 6, done + "/6");
        check("Suns: the wind blows, the twins pull", all, "pushes per race " + info);
        check("Suns: the wind helps from behind and slows in the face, never more than 8%", Math.abs(Climate.speed(1, t, 0.5f, 3f) - 1) <= 0.081f && Climate.speed(0, t, 0.5f, 3f) == 1f, "");
        Race fl = new Race(t), no = new Race(t); fl.climate = Climate.HEAT; for (int i = 0; i < 60 * 60; i++) { fl.speedStep = no.speedStep = 3; }
        check("Suns: Brasa asks nothing of the engine", fl.targetSpeed() == no.targetSpeed(), "");
        int things = 0, close = 0, side = 0; int[] per = new int[Track.LANES];
        for (int k = 0; k < 30; k++) { Track pt = Track.generate(1001 + k, 2f, 0.11f); Race pr = new Race(pt); java.util.List<float[]> l = new java.util.ArrayList<>();
            for (Race.Pickup p : pr.pickups) { l.add(new float[]{p.s, Track.laneOffset(p.lane)}); per[p.lane]++; } for (Race.Thing h : pr.things) if (h.stopped) l.add(new float[]{h.s, h.off});
            l.sort((x, y) -> Float.compare(x[0], y[0])); things += l.size();
            for (int i = 1; i < l.size(); i++) if (l.get(i)[0] - l.get(i - 1)[0] < Race.SPREAD) { close++; if (Math.abs(l.get(i)[1] - l.get(i - 1)[1]) < Track.LANE_W * 1.5f) side++; } }
        int lo = 9999, hi = 0; for (int x : per) { lo = Math.min(lo, x); hi = Math.max(hi, x); }
        check("four lanes: neighbours lie at least two lanes apart", side == 0 && close > 50, side + " of " + close + " close pairs, " + things + " things");
        check("four lanes: every lane gets its share of boxes", lo > hi * 0.6f, java.util.Arrays.toString(per));
        Race a = new Race(t), b = new Race(t); a.addRivals(5, 3, 7); b.addRivals(5, 3, 7); b.held = Item.SLOW_GHOST; Race.Input use = new Race.Input(); use.use = true; b.step(DT, use); a.step(DT, new Race.Input());
        for (int i = 0; i < 240; i++) { a.step(DT, new Race.Input()); b.step(DT, new Race.Input()); } float pa = 0, pb = 0; for (Rival x : a.rivals) pa += x.progress(t); for (Rival x : b.rivals) pb += x.progress(t);
        check("the hourglass slows every rival", pb < pa * 0.9f, Race.fmt(pa) + " -> " + Race.fmt(pb));
        Race pl = new Race(t); check("no Sun set: nothing changes (tests, the guided lap)", pl.climate == -1, "");
    }

    /** Find a random track with a Moon pass (and its segment). */
    static Object[] moonTrack() {
        for (long seed = 1; seed <= 400; seed++) { Track t = Track.generate(seed, 2f, 0.11f); for (Track.Segment g : t.segments) if (g.kind == Track.Kind.ORBIT) return new Object[]{t, g}; }
        return null;
    }
    static void moonChecks() {
        int withMoon = 0, n = 60, clear = 0, moons = 0;
        for (long seed = 1; seed <= n; seed++) {
            Track t = Track.generate(seed, 2f, 0.11f); boolean has = false;
            for (Track.Segment g : t.segments) if (g.kind == Track.Kind.ORBIT) {
                has = true; moons++;
                // nothing else comes near the Moon
                boolean ok = true; int si = t.segments.indexOf(g);
                for (float s = 0; s < t.length(); s += 0.01f) { Track.Segment h = t.segmentAt(s); int hi = t.segments.indexOf(h); if (Math.abs(hi - si) <= 1) continue;
                    float[] q = t.pose(s, 0); float dx = q[0] - g.mx, dy = q[1] - g.my, dz = q[2] - g.mz; if (dx * dx + dy * dy + dz * dz < (g.mr + Track.HALF_W) * (g.mr + Track.HALF_W)) ok = false; }
                if (ok) clear++;
            }
            if (has) withMoon++;
        }
        check("moon pass: many random tracks have one, not all", withMoon > n * 0.3f && withMoon < n * 0.85f, withMoon + "/" + n);
        check("moon pass: no other track comes near a Moon", clear == moons, clear + "/" + moons);
        Object[] mt = moonTrack();
        check("moon pass: a track with one can be found", mt != null, "");
        if (mt == null) return;
        Track t = (Track) mt[0]; Track.Segment g = (Track.Segment) mt[1];
        for (int mode = 0; mode < 3; mode++) {   // 0 = right step, 1 = too slow, 2 = too fast (warp)
            Race r = new Race(t); r.s = Math.max(0.02f, g.s0 - 0.25f); r.lane = 1; r.off = Track.laneOffset(1);
            r.speedStep = mode == 1 ? Math.max(1, g.need - 1) : g.need; r.v = Physics.STEP_V[r.speedStep - 1];
            if (mode == 2) { r.warpT = 5f; r.v = Physics.WARP_V; r.speedStep = 3; }
            Race.Input in = new Race.Input(); boolean landed = false, in_ = false, out = false, back = false;
            for (int i = 0; i < 60 * 8; i++) {
                r.events.clear(); r.step(DT, in);
                if (has(r, "LAND", "moon")) landed = true; if (has(r, "FALL", "moon_in")) in_ = true; if (has(r, "FALL", "moon_out")) out = true; if (has(r, "BACK", null)) back = true;
                if (mode == 2) r.warpT = Math.max(r.warpT, 0.5f);
            }
            if (mode == 0) check("moon pass: on the right step the ship orbits the Moon and lands", landed && !in_ && !out, "step " + g.need);
            if (mode == 1) check("moon pass: too slow, the Moon pulls the ship in (then put back before it)", in_ && back && !landed, "");
            if (mode == 2 && g.need < 3) check("moon pass: too fast, the ship flies off into space (then put back)", out && back && !landed, "");
            check("moon pass: Warp makes it too (full speed is never too fast)" , mode != 2 || landed && !in_ && !out, "");
        }
    }

    static void damageChecks() {
        Track t = Track.generate(5, 2f, 0.11f);
        {   // only in rival races
            Race g = new Race(t); g.held = Item.ROCKET;
            check("damage: none in a ghost run", !g.damageOn() && g.hull() == 0f, "");
        }
        {   // a rocket hurts the engine; the engine's damage lowers the top speed (not on a ramp's run-up)
            Race r = new Race(t); r.addRivals(5, 3, 5); r.rivalLevel = 1f;
            float s0 = 0.5f; while (r.track.segmentAt(s0).air() || r.rampAhead(Physics.RAMP_ASK) != null) s0 += 0.05f;
            r.s = s0; r.speedStep = 3; float before = r.targetSpeed();
            Race.Thing rk = null;
            for (int i = 0; i < 3; i++) { r.things.add(new Race.Thing(Item.ROCKET, Race.Owner.RIVAL, r.s, r.off, 0, 0)); r.things.get(r.things.size() - 1).age = 1f; r.events.clear(); r.step(DT, new Race.Input()); r.spinT = 0; }
            float after = r.targetSpeed();
            check("damage: rockets hurt the engine, the top speed drops", r.dmg[0] > 0.3f && after < before * 0.95f, "engine " + Math.round(r.dmg[0] * 100) + "%, top " + Race.fmt(before) + " -> " + Race.fmt(after));
            // on the run-up to a ramp or Moon pass the engine gives full power (a pass can always be made)
            {   // founder, Dec 24: a friend's ship with a hurt engine hung at a Moon for ever, on the right step
                Object[] fm = moonTrack(); Track ft = (Track) fm[0]; Track.Segment orb = null; for (Track.Segment g : ft.segments) if (g.kind == Track.Kind.ORBIT) orb = g;
                boolean ok = true; for (float hurt : new float[]{0f, 0.5f, 0.95f}) for (float part : new float[]{1f, 1.15f}) {
                    Race fr = new Race(ft); fr.addRivals(5, 3, 5); fr.out = true; Rival f = fr.rivals.get(3); f.human = true; f.humanStep = orb.need; f.humanSpeedX = part; f.dmg[0] = hurt; f.lane = Track.MID; f.off = Track.laneOffset(f.lane);
                    f.s = ft.wrap(orb.s0 - 0.8f); f.v = Physics.STEP_V[orb.need - 1] * 0.8f; for (Rival o : fr.rivals) if (o != f) o.out = true;
                    Race.Input none = new Race.Input(); boolean fell = false, flew = false; for (int i = 0; i < 60 * 8; i++) { fr.step(1 / 60f, none); fell |= f.falling > 0; flew |= f.airborne(ft); }
                    ok &= flew && !fell; }
                check("a friend's ship on the right step always makes the Moon, however hurt its engine or good its parts", ok, "");
            }
            Object[] mt = moonTrack(); r = new Race((Track) mt[0]); r.addRivals(5, 3, 5); r.dmg[0] = 0.6f; r.s = ((Track.Segment) mt[1]).s0 - 0.2f;
            r.speedStep = 3;
            check("damage: full power on a Moon pass's run-up (the pass stays possible)", Math.abs(r.targetSpeed() - Physics.STEP_V[2]) < 1e-4f, "");
        }
        {   // the repair strip: a lap repairs part of the damage
            Race r = new Race(t); r.addRivals(5, 3, 5); r.dmg[0] = 0.5f; r.dmg[1] = 0.4f; r.s = t.length() - 0.25f;   // just before the line
            Race.Input in = new Race.Input(); float h0 = r.hull(); boolean rep = false;
            for (int i = 0; i < 60 * 60 && !rep; i++) { r.events.clear(); r.autopilot(in); r.step(DT, in); rep = has(r, "REPAIR", null); }
            check("damage: crossing the start line repairs every part", rep && r.hull() < h0 * 0.8f, Race.fmt(h0) + " -> " + Race.fmt(r.hull()));
        }
        {   // too much damage: out; the race goes on without the player and finishes
            Race r = new Race(t); r.addRivals(5, 3, 5); r.rivalLevel = 1f;
            Race.Input in = new Race.Input(); boolean outEv = false;
            for (int i = 0; i < 12 && !r.out; i++) { r.things.add(new Race.Thing(Item.ROCKET, Race.Owner.RIVAL, r.s, r.off, 0, 0)); r.things.get(r.things.size() - 1).age = 1f; r.events.clear(); r.step(DT, in); outEv |= has(r, "OUT", null); r.spinT = 0; }
            check("damage: too much and the ship is out (eliminated)", r.out && outEv && r.raceDone(), "hull " + Race.fmt(r.hull()));
            for (int i = 0; i < 60 * 600 && !r.allDone(); i++) { r.events.clear(); r.step(DT, in); }
            check("damage: after the player is out, the race goes on to the end (spectator)", r.allDone() && r.order().get(r.order().size() - 1) == null, "");
        }
        {   // watch a race: only the rivals race
            Race r = new Race(t); r.addRivals(5, 3, 7); r.watchOnly(); Race.Input in = new Race.Input();
            for (int i = 0; i < 60 * 600 && !r.allDone(); i++) { r.events.clear(); r.step(DT, in); }
            int fin = 0; for (Rival x : r.rivals) if (x.finished()) fin++;
            check("watch a race: the four rivals race on their own to the end", r.allDone() && fin >= 3, fin + " finished");
        }
        {   // the player's rockets can knock a rival out
            Race r = new Race(t); r.addRivals(5, 3, 5); r.rivalLevel = 1f; Rival k = r.rivals.get(0); boolean outEv = false;
            for (int i = 0; i < 12 && !k.out; i++) { r.things.add(new Race.Thing(Item.ROCKET, Race.Owner.PLAYER, k.s, k.off, 0, 0)); r.things.get(r.things.size() - 1).age = 1f; r.events.clear(); r.step(DT, new Race.Input()); k.spinT = 0; outEv |= has(r, "RIVAL_OUT", null); }
            check("damage: rivals can be knocked out too", k.out && outEv, "");
        }
        {   // a normal race on the kindest Sun rarely knocks the good driver out
            int outs = 0;
            for (long seed = 1; seed <= 20; seed++) { Race r = new Race(Track.generate(seed, 2f, 0.11f)); r.addRivals(5, 3, seed); Race.Input in = new Race.Input();
                for (int i = 0; i < 60 * 300 && !r.raceDone(); i++) { r.events.clear(); r.autopilot(in); r.step(DT, in); } if (r.out) outs++; }
            check("damage: on the kindest Sun a good driver is (almost) never knocked out", outs <= 1, outs + "/20");
        }
    }

    static void tutorialChecks() {
        Track tt = Track.tutorial();
        boolean in = true; for (float[] p : tt.points(0, tt.length(), 3)) in &= p[0] > 0.14f && p[0] < tt.sizeX - 0.14f && p[2] > 0.14f && p[2] < tt.width - 0.14f;
        check("the guided lap's track stays on its board", in, Race.fmt(tt.length()) + " long");
        // following every line: all 10 lessons done, one lap
        Race r = new Race(tt); Tutorial tu = new Tutorial(r); Race.Input in2 = new Race.Input(); int g = 0;
        while (!tu.finished && g++ < 60 * 300) {
            float dt = DT * tu.timeScale();
            tu.helper(r, in2); r.step(dt, in2);
            java.util.List<Race.Event> evs = new java.util.ArrayList<>(r.events); r.events.clear(); tu.after(r, evs, DT);
        }
        check("the guided lap can be finished by doing what each line says", tu.finished && tu.doneCount() == tu.lessons.size(),
            tu.doneCount() + "/" + tu.lessons.size() + " lessons, " + tu.retries + " retries, " + Race.fmt(g / 60f) + " s");
        check("following the lines needs no retries", tu.retries == 0, tu.retries + "");
        // doing nothing: the steering lesson puts you back and waits
        Race n = new Race(tt); Tutorial tn = new Tutorial(n); Race.Input no = new Race.Input(); int g2 = 0;
        no.up = false;
        while (g2++ < 60 * 40) { n.autopilot(no); no.left = no.right = false; no.use = false; n.step(DT * tn.timeScale(), no);
            java.util.List<Race.Event> evs = new java.util.ArrayList<>(n.events); n.events.clear(); tn.after(n, evs, DT); }
        check("ignoring a line: the lesson waits (put back, tried again)", tn.doneCount() == 0 && tn.retries >= 1 && n.s < tt.segment("Start straight").at(0.35f), tn.retries + " retries");
        check("the race slows down during a lesson", tn.timeScale() < 0.7f, Race.fmt(tn.timeScale()));
    }

    static void newChecks(Track t, Race.Input none) {
        // ---- steering always answers ----
        Race st = new Race(t);
        for (int k = 0; k < 30; k++) st.step(DT, none);
        Race.Input sl = new Race.Input(); sl.left = true;
        int lanes0 = st.lane; st.step(DT, sl); for (int k = 0; k < 10; k++) st.step(DT, none);
        for (int n = 1; n < Track.LANES; n++) { st.step(DT, sl); for (int k = 0; k < 10; k++) st.step(DT, none); }
        check("a lane change is quick (under 0.15 s)", Math.abs(st.off - Track.laneOffset(st.lane)) < 0.002f, "");
        check("a tap on the outer lane bumps the rail (never silent)", has(st, "RAIL", "left") && st.lane == Track.LANES - 1, "lane " + st.lane + " from " + lanes0);
        Race sp2 = new Race(t);
        for (int k = 0; k < 30; k++) sp2.step(DT, none);
        sp2.spinT = 0.3f; int ln = sp2.lane; Race.Input rr = new Race.Input(); rr.left = true;
        sp2.step(DT, rr);
        for (int k = 0; k < 40; k++) sp2.step(DT, none);
        check("a tap during a spin happens right after it", sp2.lane == ln + 1 && has(sp2, "LANE", "left"), "lane " + sp2.lane);

        // ---- ramps: every step lands, the ramp's own step gives a push (founder, Dec 23) ----
        Track.Segment ramp = null; for (Track.Segment g : t.segments) if (g.kind == Track.Kind.JUMP) ramp = g;
        for (int stp = 1; stp <= 3; stp++) {
            Race j = new Race(t); j.s = ramp.s0 - 0.05f; j.speedStep = stp; j.v = Physics.STEP_V[stp - 1];
            for (int k = 0; k < 180; k++) j.step(DT, none);
            check("a ramp always lands: step " + stp + (stp == ramp.need ? " with a push" : " without a push"), !has(j, "FALL", null) && has(j, "LAND", null) && has(j, "BOOST", null) == (stp == ramp.need), "");
        }
        { Race j = new Race(t); check("a ramp asks for no speed (only a Moon does)", j.rampAhead(99f) == null, ""); }

        // ---- random tracks ----
        int made = 0, okIn = 0, okRamp = 0, okFloors = 0, okLaps = 0, okSame = 0, longer = 0, falls = 0;
        float minL = 99, maxL = 0; StringBuilder lapInfo = new StringBuilder();
        for (long seed = 1; seed <= 30; seed++) {
            float sx = 1.4f + (seed % 4) * 0.35f;
            Track g = Track.generate(seed, sx, 0.11f);
            if (g.seed != seed) continue;
            made++;
            boolean in = true; for (float[] p : g.points(0, g.length(), 3)) in &= p[0] > 0 && p[0] < g.sizeX && p[2] > 0 && p[2] < g.width;
            if (in) okIn++;
            boolean hasRamp = false; for (Track.Segment q : g.segments) hasRamp |= q.kind == Track.Kind.JUMP && q.need >= 1 && q.need <= 3;
            if (hasRamp) okRamp++;
            if (g.floors() >= 2) okFloors++;
            if (sx > 1.5f && g.length() > 5f) longer++;
            minL = Math.min(minL, g.length()); maxL = Math.max(maxL, g.length());
            Race gr = new Race(g); drive(gr, 2, false);
            if (gr.lapsDone == 2) okLaps++;
            if (has(gr, "FALL", null)) falls++;
            if (seed <= 3) lapInfo.append(Race.fmt(g.length())).append("u/").append(gr.best == null ? "-" : Race.fmt(gr.best.time)).append("s ");
            Track g2 = Track.generate(seed, sx, 0.11f);
            if (g2.length() == g.length() && g2.segments.size() == g.segments.size()) okSame++;
        }
        check("30 random tracks can be made", made == 30, made + " made");
        check("every random track stays on its board", okIn == made, okIn + "/" + made);
        check("most random tracks have a ramp, some have none", okRamp >= made / 2 && okRamp < made, okRamp + "/" + made);
        {   // the new kinds of track
            int loops = 0, loopsMeet = 0, climbs = 0, dives = 0, spiralDown = 0, fields = 0, portals = 0;
            for (long seed = 1; seed <= 40; seed++) {
                Track g = Track.generate(seed, 2f, 0.11f);
                if (g.closed) { loops++;
                    float[] a0 = g.pose(0, 0), a1 = g.pose(g.length() - 0.0005f, 0);
                    double dh = Math.abs(Math.IEEEremainder(a1[3] - a0[3], 2 * Math.PI));
                    if (Math.hypot(a1[0] - a0[0], a1[2] - a0[2]) < 0.01 && Math.abs(a1[1] - a0[1]) < 0.002 && dh < 0.08) loopsMeet++;
                } else portals++;
                for (Track.Segment sg : g.segments) { if (sg.name.startsWith("Climb")) climbs++; if (sg.name.startsWith("Dive")) dives++; if (sg.name.startsWith("Spiral down")) spiralDown++; }
                if (g.fieldS0 >= 0) fields++;
            }
            check("some tracks close into a loop (no portal), others keep the portal", loops > 0 && portals > 0, loops + " loops, " + portals + " with a portal");
            check("a loop's end runs exactly into its start (place, height, heading)", loopsMeet == loops, loopsMeet + "/" + loops);
            check("some tracks climb in a wide sweeper, some dive, some spiral down", climbs > 0 && dives > 0 && spiralDown > 0, climbs + " climbs, " + dives + " dives, " + spiralDown + " spirals down");
            check("some tracks run through an asteroid field", fields > 0 && fields < 40, fields + "/40");
        }
        check("every random track has 2 or 3 floors", okFloors == made, okFloors + "/" + made);
        int near = 0; float worst = 0;
        for (long seed = 1; seed <= 30; seed++) { Track g = Track.generate(seed, 1.4f + (seed % 4) * 0.35f, 0.11f); float d = g.portalGap() / g.width; worst = Math.max(worst, d); if (d <= 0.40f) near++; }   // in board widths (the lap is shown shrunk to the board)
        check("the end portal is near the start (most within 0.4, never across the board)", near >= 18 && worst <= 0.9f, near + "/30 within 0.4, farthest " + Race.fmt(worst));
        { Track tt = Track.tutorial(); float[] a0 = tt.pose(0, 0), a1 = tt.pose(tt.length() - 0.001f, 0);
          check("the guided lap ends near its start too", Math.hypot(a0[0] - a1[0], a0[2] - a1[2]) <= 0.40f * Track.GROW, Race.fmt((float) Math.hypot(a0[0] - a1[0], a0[2] - a1[2]))); }
        check("the same number makes the same track", okSame == made, okSame + "/" + made);
        check("long boards make long laps", longer > 0, "length " + Race.fmt(minL) + " to " + Race.fmt(maxL));
        check("the autopilot drives 2 laps on every random track", okLaps == made, okLaps + "/" + made + "  " + lapInfo);
        check("the autopilot takes every Moon pass at the right step", falls == 0, falls + " tracks with a fall");
        Track big = Track.generate(5, 2.4f, 0.05f);
        float shareMin = 1; for (long seed = 1; seed <= 30; seed++) shareMin = Math.min(shareMin, Track.Gen.share(Track.generate(seed, 1.4f + (seed % 4) * 0.35f, 0.11f)));
        check("no track is too twisty: at least 70% of every lap allows step 3", shareMin >= 0.70f, "lowest " + Math.round(shareMin * 100) + "%");
        check("a very long, low track can be made too", big.seed == 5 && big.length() > 5f, Race.fmt(big.length()));
        int itemsOk = 0; String itemsInfo = "";
        for (long seed = 1; seed <= 10; seed++) { Race items = new Race(Track.generate(seed, 1.5f + (seed % 3) * 0.3f, 0.11f));
            if (items.pickups.size() >= 4 && items.crossings.size() >= 1 && items.things.size() >= 1) itemsOk++;
            if (seed == 2) itemsInfo = items.pickups.size() + " pickups, " + items.things.size() + " hazards, " + items.crossings.size() + " crossings on track 2"; }
        check("random tracks get pickups, hazards and meteorites", itemsOk == 10, itemsOk + "/10; " + itemsInfo);

        planets();

    }

    /** The Six Suns: 30 planet tracks, each with its twist, all drivable, every twist doing what it says. */
    static void planets() {
        int made = 0, okLaps = 0, withZones = 0, twistSeen = 0; StringBuilder bad = new StringBuilder();
        java.util.Set<Long> seeds = new java.util.HashSet<>();
        for (Cosmos.Sun sun : Cosmos.SUNS) for (Cosmos.Planet p : sun.planets) {
            Track t = Track.generate(p.seed, 1.4f + (p.seed % 5) * 0.25f, 0.11f); made++; seeds.add(p.seed);
            Terrain g = Terrain.make(t, p);
            boolean own = p.twist == Cosmos.Twist.NONE; for (Terrain.Zone z : g.zones) own |= z.kind == p.twist;
            if (own) twistSeen++;
            if (!g.zones.isEmpty()) withZones++;
            boolean clean = true; for (Terrain.Zone z : g.zones) if (z.s1 > z.s0 || z.kind != Cosmos.Twist.ECLIPSE) clean &= z.s0 >= Terrain.CLEAN_START - 1e-4f;
            Race r = new Race(t, g); drive(r, 2, true);
            if (r.lapsDone >= 2 && clean) okLaps++; else bad.append(p.title()).append(clean ? "" : " (zone at start)").append("; ");
        }
        check("30 planets, 5 per Sun, each its own fixed track", made == 30 && seeds.size() == 30, made + " planets, " + seeds.size() + " numbers");
        check("every planet has its own twist on its track", twistSeen == 30, twistSeen + "/30");
        check("planets have ground twists (Auren's and Umbra's all, the other Suns work on the whole race)", withZones >= 24, withZones + "/30");
        check("the autopilot drives 2 laps on every planet (with twists)", okLaps == 30, okLaps + "/30 " + bad);
        check("the same planet always makes the same ground", Terrain.make(Track.generate(1003, 2f, 0.11f), Cosmos.planet(2)).zones.size() == Terrain.make(Track.generate(1003, 2f, 0.11f), Cosmos.planet(2)).zones.size(), "");

        // each twist on its own, on a plain track
        Track t = Track.generate(7, 2f, 0.11f);
        {   // pull: stay in a pull zone and get moved a lane
            Race r = zoneRace(t, Cosmos.Twist.PULL); Terrain.Zone pz = r.terrain.zones.get(0);
            r.s = t.wrap(pz.s0 - 0.1f);   // start just before it (long laps: it can be far from the start line)
            boolean pulled = runUntil(r, "PULLED", 30f);
            check("pull: inside a pull zone the ship is moved a lane", pulled, "");
        }
        {   // ice: grip is lower on ice
            Race r = zoneRace(t, Cosmos.Twist.ICE); Terrain.Zone z = r.terrain.zones.get(0);
            check("ice: corners hold less on ice", r.terrain.grip(t, (z.s0 + z.s1) / 2, 0) < 0.8f && r.terrain.grip(t, z.s0 - 0.05f, 0) == 1f, "");
            r.s = r.track.wrap(z.s0 - 0.3f); r.time = 0;
            check("ice: driving onto ice says so (for the sound and look)", runUntil(r, "ICE_ZONE", 60f), "");
        }
        {   // glue: slower top speed in the pool's lane only
            Race r = zoneRace(t, Cosmos.Twist.GLUE); Terrain.Zone z = r.terrain.zones.get(0);
            r.s = (z.s0 + z.s1) / 2; r.lane = z.lane; float in = r.targetSpeed(); r.lane = (z.lane + 1) % Track.LANES; float out = r.targetSpeed();
            check("glue: a glue pool slows only its own lane", in < out * 0.7f, Race.fmt(in) + " vs " + Race.fmt(out));
        }
        {   // gust: blows on a cycle, warns before
            Race r = zoneRace(t, Cosmos.Twist.GUST); Terrain.Zone z = r.terrain.zones.get(0);
            boolean warn = false, blow = false, calm = false;
            for (float tt = 0; tt < Terrain.GUST_PERIOD; tt += 0.05f) { float g = Terrain.gustState(z, tt); warn |= g > 0 && g < 1; blow |= g >= 2; calm |= g == 0; }
            check("gust: calm, a warning, then it blows (every few seconds)", warn && blow && calm, "");
            // arrive at the gust line exactly while it blows (no waiting for a lucky moment)
            r.speedStep = 2; r.v = Physics.STEP_V[1]; r.s = t.wrap(z.s0 - 0.05f); r.lane = 1; r.off = Track.laneOffset(1);
            float arrive = 0.05f / r.v, at = -1;
            for (float tt = 0; tt < Terrain.GUST_PERIOD * 2 && at < 0; tt += 0.01f) if (Terrain.gustState(z, tt + arrive) >= 2f) at = tt;
            r.time = at;
            boolean pushed = false; Race.Input none = new Race.Input();
            for (int i = 0; i < 60 && !pushed; i++) { r.events.clear(); r.step(DT, none); pushed = has(r, "GUST", null); }
            check("gust: crossing the gust line while it blows moves the ship", pushed, "");
        }
        {   // heat: glows then flares; the flare slows you in its lane
            Race r = zoneRace(t, Cosmos.Twist.HEAT); Terrain.Zone z = r.terrain.zones.get(0);
            boolean glow = false, flare = false; for (float tt = 0; tt < Terrain.HEAT_PERIOD; tt += 0.05f) { float h = Terrain.heatState(z, tt); glow |= h > 0 && h < 1; flare |= h >= 2; }
            check("heat: a lane glows first, then flares", glow && flare, "");
            // park the ship in the lane while it flares
            r.lane = z.lane; r.off = Track.laneOffset(z.lane); r.s = z.s0 + 0.01f; r.v = 0.05f; r.speedStep = 1;
            boolean hit = false; Race.Input in = new Race.Input();
            for (int i = 0; i < 60 * 6 && !hit; i++) { r.events.clear(); r.s = z.s0 + 0.01f; r.step(DT, in.clear()); hit = has(r, "HEAT", null); }
            check("heat: being in the lane when it flares slows the ship", hit, "");
        }
        {   // the ring road (Nov 23): a ringed planet's ring lies along the longest straight; step 2 or 3 is carried, step 1 is not
            Race r = zoneRace(t, Cosmos.Twist.RINGS); Terrain.Zone z = r.terrain.road();
            check("ring road: a Rings planet's ring lies along a straight (the small rings are gone)", z != null && z.s1 - z.s0 > 0.08f && r.terrain.zones.size() == 1, z == null ? "none" : Race.fmt(z.s1 - z.s0));
            if (z != null) {
                r.lane = 1; r.off = Track.laneOffset(1); r.s = z.s0 + 0.01f; r.speedStep = 3; r.v = Physics.STEP_V[2];
                Race.Input in = new Race.Input(); r.events.clear(); r.step(DT, in.clear());
                check("ring road: on step 3 the ring carries the ship (warp)", has(r, "RING_ROAD", null) && r.warpT > 0, "");
                Race r1 = zoneRace(t, Cosmos.Twist.RINGS); Terrain.Zone z1 = r1.terrain.road();
                r1.lane = 0; r1.off = Track.laneOffset(0); r1.s = z1.s0 + 0.01f; r1.speedStep = 1; r1.v = Physics.STEP_V[0];
                r1.events.clear(); r1.step(DT, in.clear());
                check("ring road: on step 1 the ring gives nothing (and says so)", has(r1, "RING_SLOW", null) && r1.warpT == 0, "");
            }
            int roads = 0, ringed = 0; for (Cosmos.Sun sun : Cosmos.SUNS) for (Cosmos.Planet p : sun.planets) if (p.rings) { ringed++; if (Terrain.make(t, p).road() != null) roads++; }
            check("ring road: every ringed planet has one", roads == ringed && ringed > 0, roads + "/" + ringed);
        }
        {   // eclipse: announced, then dark, then light again; grip a little lower in the dark
            Terrain g = Terrain.make(t, Cosmos.SUNS[5].planets[0]);
            float before = g.eclipseLevel(Terrain.ECLIPSE_FIRST - Terrain.ECLIPSE_WARN - 0.5f), soon = g.eclipseLevel(Terrain.ECLIPSE_FIRST - 1f), dark = g.eclipseLevel(Terrain.ECLIPSE_FIRST + 2f), after = g.eclipseLevel(Terrain.ECLIPSE_FIRST + Terrain.ECLIPSE_T + 2f);
            check("eclipse: light, announced (dimming), dark, light again", before == 0 && soon > 0 && soon < 1 && dark == 1 && after == 0, Race.fmt(soon));
            Race r = new Race(t, g); boolean saw = runUntil(r, "ECLIPSE_SOON", 20f) && runUntil(r, "ECLIPSE", 10f) && runUntil(r, "ECLIPSE_END", 12f);
            check("eclipse: the race announces it, goes dark and ends it", saw, "");
        }
    }
    /** A race on a track with ONE twist zone of the given kind (from the first planet that has it). */
    static Race zoneRace(Track t, Cosmos.Twist k) {
        for (Cosmos.Sun sun : Cosmos.SUNS) for (Cosmos.Planet p : sun.planets) if (p.twist == k) {
            Terrain g = Terrain.make(t, p);
            java.util.List<Terrain.Zone> keep = new java.util.ArrayList<>(); for (Terrain.Zone z : g.zones) if (z.kind == k && !z.signature) { keep.add(z); break; }
            g.zones.retainAll(keep);
            return new Race(t, g);
        }
        throw new IllegalStateException("no planet with " + k);
    }
    /** Drive with the autopilot (steering off) until an event shows up, or `secs` pass. */
    static boolean runUntil(Race r, String type, float secs) {
        Race.Input in = new Race.Input();
        for (int i = 0; i < (int) (secs * 60); i++) { r.events.clear(); r.autopilot(in); in.left = false; in.right = false; r.step(DT, in); if (has(r, type, null)) return true; }
        return false;
    }


    /** The lag fix (Nov 23): a friend's phone fed 15 packets a second by a host racing at 60 frames. */
    static void copyShips(Race from, Race to) {
        to.time = from.time; to.s = from.s; to.off = from.off; to.v = from.v; to.lane = from.lane; to.speedStep = from.speedStep; to.spinT = from.spinT; to.falling = from.falling; to.out = from.out;
        for (int i = 0; i < from.rivals.size(); i++) { Rival a = from.rivals.get(i), b = to.rivals.get(i); b.s = a.s; b.off = a.off; b.v = a.v; b.lane = a.lane; b.falling = a.falling; b.out = a.out; }
    }
    static void smoothChecks() {
        Track t = Track.generate(5, 2f, 0.11f);
        Race h = new Race(t); h.addRivals(5, 3, 5); Race j = new Race(t); j.addRivals(5, 3, 5);
        Race.Input none = new Race.Input(); Smooth sm = new Smooth();
        for (int i = 0; i < 120; i++) { h.events.clear(); h.autopilot(none); none.left = false; none.right = false; h.step(DT, none); }
        int frozen = 0; float worst = 0;
        for (int f = 0; f < 240; f++) {
            h.events.clear(); h.autopilot(none); none.left = false; none.right = false; h.step(DT, none);
            float before = j.s;
            if (f % 4 == 0) { sm.beforePacket(j); copyShips(h, j); sm.afterPacket(j); }
            sm.advance(j, DT);
            if (f > 8 && j.v > 0.05f && j.s == before) frozen++;
            if (f > 8) worst = Math.max(worst, Math.abs(j.dist(h.s, j.s)));
        }
        check("lag fix: between packets the ship keeps moving (no frozen frames)", frozen == 0, frozen + " frozen");
        check("lag fix: the friend's picture stays close to the host's (under 1.5 cm of track)", worst < 0.015f, Race.fmt(worst));
        // a big jump (a ship put back on the track) is taken as it is, not slid
        sm.beforePacket(j); copyShips(h, j); j.s = t.wrap(h.s + 1f); sm.afterPacket(j); sm.advance(j, DT);
        check("lag fix: a big jump is not slid across the track", Math.abs(j.dist(t.wrap(h.s + 1f), j.s)) < 0.02f, Race.fmt(j.dist(t.wrap(h.s + 1f), j.s)));
        // my own lane tap shows at once, holds until the host agrees, then the host decides
        sm.beforePacket(j); copyShips(h, j); j.lane = 1; j.spinT = 0; j.falling = 0; sm.afterPacket(j);
        sm.steer(j, true);
        check("lag fix: my lane tap shows at once", j.lane == 2, "lane " + j.lane);
        sm.beforePacket(j); j.lane = 1; sm.afterPacket(j);
        check("lag fix: my tap waits for the host's answer", j.lane == 2, "lane " + j.lane);
        for (float w = 0; w < Smooth.PREDICT_T + 0.1f; w += DT) sm.advance(j, DT);
        sm.beforePacket(j); j.lane = 1; sm.afterPacket(j);
        check("lag fix: after a third of a second (PREDICT_T) the host's lane wins", j.lane == 1, "lane " + j.lane);
        sm.speed(j, true); int st = j.speedStep;
        check("lag fix: my speed tap shows at once", st >= 2 || j.speedStep == Physics.STEP_V.length, "step " + st);
    }
    /** Two ends of a cable; what `spy` does to each message is the attacker. */
    static java.io.InputStream[] ins = new java.io.InputStream[2]; static java.io.OutputStream[] outs = new java.io.OutputStream[2];
    static void cable() { try { java.io.PipedInputStream a = new java.io.PipedInputStream(1 << 18), b = new java.io.PipedInputStream(1 << 18); ins[0] = a; ins[1] = b; outs[1] = new java.io.PipedOutputStream(a); outs[0] = new java.io.PipedOutputStream(b); } catch (java.io.IOException e) { throw new RuntimeException(e); } }
    interface End<T> { T run() throws Exception; }
    @SuppressWarnings("unchecked") static <T> T[] both(End<T> x, End<T> y) { Object[] r = new Object[2]; Thread t = new Thread(() -> { try { r[1] = y.run(); } catch (Exception e) { } }), u = new Thread(() -> { try { r[0] = x.run(); } catch (Exception e) { } }); t.start(); u.start(); try { t.join(8000); u.join(8000); } catch (InterruptedException e) { } return (T[]) r; }
    /** Founder 2026-12-23: "one owner of several devices", one shared season. */
    static void twinChecks() {
        String[] code = new String[2]; cable();
        Object[] p = both(() -> Twin.link(ins[0], outs[0], true, 8, "8T", c -> { code[0] = c; return true; }), () -> Twin.link(ins[1], outs[1], false, 9, "POCO", c -> { code[1] = c; return true; }));
        Twin.Peer a = (Twin.Peer) p[0], b = (Twin.Peer) p[1];
        check("my phones: both show the same six digits and know each other", a != null && b != null && code[0].equals(code[1]) && code[0].length() == 6 && a.id == 9 && b.id == 8 && a.name.equals("POCO") && java.util.Arrays.equals(a.key, b.key), "");
        cable(); p = both(() -> Twin.link(ins[0], outs[0], true, 8, "8T", c -> true), () -> Twin.link(ins[1], outs[1], false, 9, "POCO", c -> false));
        check("my phones: a no on one phone links neither", p[0] == null && p[1] == null, "");
        // somebody in the middle links to each phone as if they were the other: the digits differ
        String[] m = new String[4]; cable(); both(() -> Twin.link(ins[0], outs[0], true, 8, "8T", c -> { m[0] = c; return false; }), () -> Twin.link(ins[1], outs[1], false, 9, "POCO", c -> { m[1] = c; return false; }));
        cable(); both(() -> Twin.link(ins[0], outs[0], true, 8, "8T", c -> { m[2] = c; return false; }), () -> Twin.link(ins[1], outs[1], false, 9, "POCO", c -> { m[3] = c; return false; }));
        check("my phones: someone in the middle shows different digits", !m[0].equals(m[3]), "");
        StringBuilder big = new StringBuilder(); for (int i = 0; i < 6000; i++) big.append("Ñandú "); String save = big.toString();
        cable(); p = both(() -> Twin.swap(ins[0], outs[0], true, 8, 9, id -> id == 9 ? a.key : null, save), () -> Twin.swap(ins[1], outs[1], false, 9, 0, id -> id == 8 ? b.key : null, "hers"));
        check("my phones: linked phones swap their saves", p[0] != null && p[1] != null && ((Twin.Said) p[0]).text.equals("hers") && ((Twin.Said) p[1]).text.equals(save) && ((Twin.Said) p[1]).id == 8, "");
        byte[] wrong = a.key.clone(); wrong[3] ^= 1; cable(); p = both(() -> Twin.swap(ins[0], outs[0], true, 8, 9, id -> wrong, "x"), () -> { Object r = Twin.swap(ins[1], outs[1], false, 9, 0, id -> b.key, "y"); outs[1].close(); return r; });
        check("my phones: a stranger with a wrong key gets nothing", p[0] == null && p[1] == null, "");
        cable(); p = both(() -> Twin.swap(ins[0], outs[0], true, 77, 9, id -> a.key, "x"), () -> { Object r = Twin.swap(ins[1], outs[1], false, 9, 0, id -> id == 8 ? b.key : null, "y"); outs[1].close(); return r; });
        check("my phones: an unknown phone gets nothing", p[1] == null, "");
        Twin.Verdict S = Twin.Verdict.SAME, M = Twin.Verdict.MINE, T = Twin.Verdict.THEIRS, G = Twin.Verdict.MERGE, Q = Twin.Verdict.ASK;
        check("one season: the phone that raced last is newer, on both phones alike", Twin.decide("8:3,9:2", "x", false, "8:3,9:1", "y", false) == M && Twin.decide("8:3,9:1", "y", false, "8:3,9:2", "x", false) == T, "");
        check("one season: both raced apart: ask, never guess", Twin.decide("8:4,9:1", "x", false, "8:3,9:2", "y", false) == Q && Twin.decide("8:1", "x", false, "9:1", "y", false) == Q, "");
        check("one season: a new phone takes the season it meets", Twin.decide("8:1", "x", true, "9:1", "y", false) == T && Twin.decide("9:1", "y", false, "8:1", "x", true) == M, "");
        check("one season: starting over on purpose is never undone in silence", Twin.decide("8:4,9:1", "x", true, "8:3,9:2", "y", false) == Q && Twin.decide("8:4,9:1", "x", true, "8:3,9:1", "y", false) == M, "");
        check("one season: the same season on both needs no question", Twin.decide("8:4,9:1", "x", false, "8:3,9:2", "x", false) == G && Twin.decide("8:1", "x", false, "8:1", "x", false) == S, "");
        // two phones, 3000 random days: races played here and there, meeting now and then. No race may vanish without a question.
        java.util.Random r = new java.util.Random(4); String[] ck = {"", ""}; java.util.TreeSet<Integer>[] had = new java.util.TreeSet[]{new java.util.TreeSet<Integer>(), new java.util.TreeSet<Integer>()}; int lost = 0, asked = 0, apart = 0;
        for (int d = 1; d <= 3000; d++) {
            if (r.nextInt(3) > 0) { int k = r.nextInt(2); had[k].add(d); ck[k] = Twin.bump(ck[k], 8 + k); continue; }
            Twin.Verdict v = Twin.decide(ck[0], Twin.hash(had[0].toString()), had[0].isEmpty(), ck[1], Twin.hash(had[1].toString()), had[1].isEmpty()), w = Twin.decide(ck[1], Twin.hash(had[1].toString()), had[1].isEmpty(), ck[0], Twin.hash(had[0].toString()), had[0].isEmpty());
            if ((v == M) != (w == T) || (v == Q) != (w == Q)) lost++;
            int keep = v == M ? 0 : v == T ? 1 : v == Q ? r.nextInt(2) : -1; if (keep < 0) continue;
            if (v == Q) { asked++; ck[keep] = Twin.bump(Twin.join(ck[0], ck[1]), 8 + keep); } else if (!had[keep].containsAll(had[1 - keep])) lost++;
            ck[1 - keep] = ck[keep]; had[1 - keep] = new java.util.TreeSet<>(had[keep]);
            if (Twin.decide(ck[0], Twin.hash(had[0].toString()), false, ck[1], Twin.hash(had[1].toString()), false) != S) apart++;
        }
        check("one season: 3000 random days, no race lost without asking", lost == 0 && apart == 0 && asked > 50, asked + " questions, " + lost + " lost");
    }
    static float[] area(Track t, int floor) { float[] b = t.floorBounds(floor); return new float[]{(b[2] - b[0]) * (b[3] - b[1])}; }
}
