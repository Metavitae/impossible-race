package com.metavitae.impossiblerace.engine;

/**
 * The lag fix (founder, Nov 23: "1, build it"). A friend's phone (and a watching phone) never runs the race: it shows
 * what the host sends. Before this, each frame showed the last packet as it was, so ships jumped 15 times a second, and
 * the friend's own taps came back only with the host's next packet (0.1 to 0.2 s).
 * Now, between packets every ship keeps flying on at its own speed and slides toward its lane; when a packet comes, the
 * gap between what was showing and the host's truth fades out over SETTLE seconds instead of jumping (a big gap, a new
 * lap or a ship put back on the track, is taken as it is). And the friend's own lane and speed-step taps show at once;
 * the host's answer takes over when it arrives (or after PREDICT_T, whatever the host says).
 * Ship 0 = the race's own ship (on a friend's phone, their ship: Link.apply swaps it in), 1.. = the rivals.
 */
public final class Smooth {
    public static final float SETTLE = 0.17f;
    public static final float SNAP_S = 0.3f, SNAP_OFF = 0.20f;
    public static final float PREDICT_T = 0.7f;

    private float[] tS = new float[0], tOff = new float[0], eS = new float[0], eOff = new float[0], dS = new float[0], dOff = new float[0];
    private boolean have;
    private int predLane = -1, predStep = -1; private float predT, predStepT;

    private void size(int n) {
        if (tS.length == n) return;
        tS = new float[n]; tOff = new float[n]; eS = new float[n]; eOff = new float[n]; dS = new float[n]; dOff = new float[n]; have = false;
    }
    private static float s(Race r, int i) { return i == 0 ? r.s : r.rivals.get(i - 1).s; }
    private static float off(Race r, int i) { return i == 0 ? r.off : r.rivals.get(i - 1).off; }
    private static float v(Race r, int i) { return i == 0 ? r.v : r.rivals.get(i - 1).v; }
    private static int lane(Race r, int i) { return i == 0 ? r.lane : r.rivals.get(i - 1).lane; }
    private static boolean still(Race r, int i) { return i == 0 ? (r.out || r.falling > 0) : (r.rivals.get(i - 1).out || r.rivals.get(i - 1).falling > 0); }
    private static void put(Race r, int i, float s, float off) { if (i == 0) { r.s = s; r.off = off; } else { Rival rv = r.rivals.get(i - 1); rv.s = s; rv.off = off; } }

    /** Just before a new packet is put into the race: remember what this phone was showing. */
    public void beforePacket(Race r) {
        size(1 + r.rivals.size());
        for (int i = 0; i < tS.length; i++) { dS[i] = s(r, i); dOff[i] = off(r, i); }
    }

    /** Just after the packet: the host's truth is in the race; keep it, and the gap to what was showing (to fade out). */
    public void afterPacket(Race r) {
        size(1 + r.rivals.size());
        for (int i = 0; i < tS.length; i++) {
            tS[i] = s(r, i); tOff[i] = off(r, i);
            float gs = have ? r.dist(tS[i], dS[i]) : 0, go = have ? dOff[i] - tOff[i] : 0;
            if (Math.abs(gs) > SNAP_S || Math.abs(go) > SNAP_OFF || still(r, i)) { gs = 0; go = 0; }
            eS[i] = gs; eOff[i] = go;
        }
        // my own taps the host hasn't answered yet keep showing
        if (predLane >= 0) { if (r.lane == predLane || predT <= 0 || r.falling > 0 || r.spinT > 0) predLane = -1; else r.lane = predLane; }
        if (predStep >= 0) { if (r.speedStep == predStep || predStepT <= 0) predStep = -1; else r.speedStep = predStep; }
        have = true;
        show(r);
    }

    /** Every frame: ships fly on between packets, the gaps fade. */
    public void advance(Race r, float dt) {
        if (!have || tS.length != 1 + r.rivals.size()) return;
        float k = (float) Math.exp(-dt / SETTLE);
        for (int i = 0; i < tS.length; i++) {
            if (still(r, i)) { eS[i] = 0; eOff[i] = 0; continue; }
            tS[i] = r.track.wrap(tS[i] + v(r, i) * dt);
            float d = r.old ? 0 : Track.laneOffset(lane(r, i)) - tOff[i], mv = Physics.LANE_SPEED * dt;
            tOff[i] += Math.abs(d) <= mv ? d : Math.signum(d) * mv;
            eS[i] *= k; eOff[i] *= k;
        }
        r.time += dt;
        predT -= dt; predStepT -= dt;
        show(r);
    }

    private void show(Race r) {
        for (int i = 0; i < tS.length; i++) if (!still(r, i)) put(r, i, r.track.wrap(tS[i] + eS[i]), tOff[i] + eOff[i]);
    }

    /** The friend's own steering tap (the game's left = one lane up, as in Race.step), shown at once. */
    public void steer(Race r, boolean gameLeft) {
        if (r.falling > 0 || r.spinT > 0 || r.out) return;
        int nl = r.lane + (gameLeft ? 1 : -1);
        if (nl < 0 || nl >= Track.LANES) return;   // the rail: the host answers that one
        r.lane = nl; predLane = nl; predT = PREDICT_T;
    }

    /** The friend's own speed-step tap, shown at once. */
    public void speed(Race r, boolean up) {
        int st = Math.max(1, Math.min(Physics.STEP_V.length, r.speedStep + (up ? 1 : -1)));
        r.speedStep = st; predStep = st; predStepT = PREDICT_T;
    }
}
