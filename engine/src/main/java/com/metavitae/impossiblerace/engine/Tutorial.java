package com.metavitae.impossiblerace.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * The guided lap: one training lap where each piece comes up in turn.
 * As a lesson's piece comes near, the race slows down, one line says what to do, and the lesson waits for the
 * player to do it. If the ship goes past without doing it, it is put back a little before and tries again.
 * Call after(race, events) after every race step; use timeScale() to slow the race.
 */
public final class Tutorial {
    /** What the screen should point at for a lesson. */
    public enum Point { NONE, STEER, UP, DOWN, FIRE }

    public static final class Lesson {
        public final String id, text; public final Point point;
        final float s0, s1; // the lesson is on between these spots
        boolean done; int tries;
        Lesson(String id, float s0, float s1, Point point, String text) { this.id = id; this.s0 = s0; this.s1 = s1; this.point = point; this.text = text; }
    }

    /** The one lane without slick in its lesson: not the lane the ship starts in, so there is something to do. */
    static final int FREE = 1;
    public final List<Lesson> lessons = new ArrayList<>();
    private final Track track;
    private int at = 0;              // the lesson now (or next)
    private boolean on;              // inside the current lesson's stretch, not done yet
    private int lanesSince, hitsSince; private boolean fellSince;
    private float scale = 1f;
    /** A short line to show for a moment after a lesson ("Nice!", "Let's try that again"). */
    public String flash; public int flashSerial;
    public boolean finished;
    public int retries;

    public Tutorial(Race r) {
        track = r.track;
        Track.Segment st = seg("Start straight"), turn = seg("Tight turn"), sl = seg("Slick straight"), up = seg("Run-up"),
            warp = seg("Warp straight"), met = seg("Meteor straight"), spi = seg("Spiral up"), end = seg("To the portal");
        // pieces
        for (int l = 0; l < Track.LANES; l++) r.addPickup(Item.ROCKET, st.at(0.72f), l);
        for (int l = 0; l < Track.LANES; l++) if (l != FREE) r.addHazard(Item.SLICK, sl.at(0.6f), l);
        for (int l = 0; l < Track.LANES; l++) r.addPickup(Item.WARP, warp.at(0.18f), l);
        for (int l = 0; l < Track.LANES; l++) r.addPickup(Item.SHIELD, met.at(0.10f), l);
        r.addCrossing(met.at(0.62f), 0f, 1);
        // lessons, in the order they come up
        lessons.add(new Lesson("steer", st.at(0.05f), st.at(0.32f), Point.STEER, "Tap the LEFT or RIGHT half of the screen to change lane. Try both!"));
        lessons.add(new Lesson("speed", st.at(0.34f), st.at(0.58f), Point.UP, "Tap ▲ to go faster. Get up to STEP 3."));
        lessons.add(new Lesson("rocket", st.at(0.62f), st.at(0.95f), Point.FIRE, "A rocket! Drive through it to grab it, then tap FIRE."));
        lessons.add(new Lesson("corner", st.at(0.955f), turn.at(0.15f), Point.DOWN, "Tight turn ahead! Tap ▼ down to STEP 2 or you will spin out."));
        lessons.add(new Lesson("slick", sl.at(0.05f), sl.at(0.75f), Point.STEER, "Purple slick! Only one lane is free: steer into it."));
        lessons.add(new Lesson("ramp", up.s0 - Physics.RAMP_ASK + 0.30f, seg("Landing").s1, Point.NONE, "RAMP! Just fly: you always land. Good speed gives you a push when you touch down."));
        lessons.add(new Lesson("warp", warp.at(0.04f), warp.at(0.95f), Point.FIRE, "This is WARP (blue). Grab it and tap FIRE: a burst faster than step 3."));
        lessons.add(new Lesson("shield", met.at(0.02f), met.at(0.85f), Point.FIRE, "SHIELD: grab it and tap FIRE. It takes one hit, like the meteorite crossing ahead."));
        lessons.add(new Lesson("spiral", spi.at(0.05f), spi.at(0.60f), Point.NONE, "Spirals take you to another floor. The floor you are on glows brightest."));
        lessons.add(new Lesson("portal", end.at(0.10f), track.length(), Point.NONE, "The portal takes you back to the start line. Fly through it to finish the lap!"));
    }

    private Track.Segment seg(String n) { return track.segment(n); }

    /** The lesson showing now, or null between lessons. */
    public Lesson current() { return on && at < lessons.size() ? lessons.get(at) : null; }
    public int doneCount() { int n = 0; for (Lesson l : lessons) if (l.done) n++; return n; }
    public float timeScale() { return scale; }

    /** Call after each race step with the events of that step. */
    public void after(Race r, List<Race.Event> evs, float dt) {
        for (Race.Event e : evs) {
            if (e.type.equals("LAP") && at >= lessons.size() - 1) { if (at < lessons.size()) done(lessons.get(at)); finished = true; }
        }
        if (finished || at >= lessons.size()) { ease(1f, dt); return; }
        Lesson l = lessons.get(at);
        if (!on && r.s >= l.s0 && r.s < l.s1 && r.falling == 0) { on = true; lanesSince = 0; hitsSince = 0; fellSince = false; }
        if (on) {
            for (Race.Event e : evs) {
                if (e.type.equals("LANE")) lanesSince++;
                if (e.type.equals("HIT")) hitsSince++;
                if (e.type.equals("FALL")) fellSince = true;
            }
            boolean ok;
            switch (l.id) {
                case "steer": ok = lanesSince >= 2; break;
                case "speed": ok = r.speedStep == 3; break;
                case "rocket": ok = has(evs, "FIRE", "ROCKET"); break;
                case "corner": ok = r.speedStep <= 2 && r.s >= seg("Tight turn").s0 - 0.02f; break;
                case "slick": ok = r.s >= seg("Slick straight").at(0.68f) && hitsSince == 0; break;
                case "ramp": ok = has(evs, "LAND", null) && !fellSince; break;
                case "warp": ok = has(evs, "USE", "WARP"); break;
                case "shield": ok = has(evs, "USE", "SHIELD"); break;
                default: ok = false; // spiral and portal: shown, then done when passed
            }
            if (ok) { done(l); return; }
            boolean info = l.id.equals("spiral") || l.id.equals("portal");
            if (info) { ease(0.85f, dt); if (r.s >= l.s1) done(l); return; }
            ease(0.45f, dt);
            // went past without doing it (or hit the slick, or fell off the ramp): try again from a little before
            boolean missed = r.s >= l.s1 || (l.id.equals("slick") && hitsSince > 0);
            if (l.id.equals("ramp")) missed = false; // a fall is put back before the ramp sign by the race itself
            if (l.id.equals("ramp") && fellSince && r.falling == 0) { fellSince = false; l.tries++; retries++; say("Let's try that ramp again: step 2!"); on = false; }
            if (missed) {
                l.tries++; retries++;
                r.putBack(Math.max(0.02f, l.s0 - 0.25f));
                on = false; say("Let's try that again");
            }
        } else ease(1f, dt);
    }

    private void done(Lesson l) {
        l.done = true; on = false; at = lessons.indexOf(l) + 1;
        say(l.id.equals("portal") ? "Lap done! You know every piece now." : "✓ Nice!");
    }

    private void say(String s) { flash = s; flashSerial++; }

    private void ease(float want, float dt) { scale += (want - scale) * Math.min(1f, dt * 4f); }

    private static boolean has(List<Race.Event> evs, String type, String detail) {
        for (Race.Event e : evs) if (e.type.equals(type) && (detail == null || e.detail.startsWith(detail))) return true;
        return false;
    }

    /** Does what each lesson asks (for tests and the automatic run): a person following the lines. */
    private int helperN;
    public Race.Input helper(Race r, Race.Input in) {
        helperN++;
        r.autopilot(in);
        in.use = false;
        Lesson l = current();
        // the autopilot alone: speed steps for corners and ramps
        if (l == null) return in;
        switch (l.id) {
            case "steer": if (helperN % 45 == 0) { if (r.lane == 0) in.left = true; else in.right = true; } break;
            case "speed": in.down = false; in.up = r.speedStep < 3; break;
            case "rocket": case "warp": case "shield": in.use = r.held != null; break;
            case "corner": in.up = false; in.down = r.speedStep > 2; break;
            case "slick": if (r.lane != FREE && helperN % 10 == 0) { if (r.lane < FREE) in.left = true; else in.right = true; } break;
            default: break;
        }
        return in;
    }
}
