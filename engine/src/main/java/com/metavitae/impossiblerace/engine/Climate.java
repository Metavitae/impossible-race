package com.metavitae.impossiblerace.engine;

/**
 * What each Sun does to the WHOLE race (founder, Dec 23: "really adapt the conditions and feeling of racing for each
 * sun's characteristics"). Everything here is worked out from the race clock and the place on the track, so a friend's
 * phone that only draws the race shows the same wind and the same pull. The same rules hold for every ship.
 *  0 Auren  calm: corners hold a little better (the fair one to learn on)
 *  1 Cobre  spins fast: a wind that slowly turns. Behind you = faster, in your face = slower, from the side = a push
 *  2 Brasa  burning: too long on step 3 overheats the engine; ease off to cool it
 *  3 Cian   frozen: brakes bite late, lane changes slide
 *  4 Albor  twin Suns: the pull swaps sides on a steady beat
 *  5 Umbra  dying: long darkness (Terrain's eclipses), you race by the ships' own lights
 */
public final class Climate {
    private Climate() {}
    public static final int CALM = 0, WIND = 1, HEAT = 2, COLD = 3, TWINS = 4, DARK = 5;

    public static final float CALM_GRIP = 1.06f;
    /** Cobre: seconds for the wind to go once round, how much it helps or slows, how often it blows hard, the warning, how much from the side it must come. */
    public static final float WIND_TURN = 66f, WIND_SPEED = 0.08f, BLOW_EVERY = 16f, WARN = 2.2f, SIDE_MIN = 0.55f;
    /** Brasa: seconds on step 3 until the engine overheats, seconds to cool on step 2 and on step 1, how long it is down, how slow it is then. */
    public static final float HEAT_FULL = 18f, COOL_2 = 9f, COOL_1 = 4.5f, OVER_T = 3f, OVER_X = 0.6f, HOT_AT = 0.7f, COOL_AT = 0.35f;
    /** Cian: corners, brakes and sideways speed (1 = normal). */
    public static final float COLD_GRIP = 0.95f, COLD_BRAKE = 0.55f, COLD_STEER = 0.6f;
    /** Albor: the pull comes every so many seconds, once to each side. */
    public static final float TWIN_EVERY = 18f;

    public static float grip(int sun) { return sun == CALM ? CALM_GRIP : sun == COLD ? COLD_GRIP : 1f; }
    public static float brake(int sun) { return sun == COLD ? COLD_BRAKE : 1f; }
    public static float steer(int sun) { return sun == COLD ? COLD_STEER : 1f; }

    /** Where the wind blows to, in radians, the same way the track's heading is measured. */
    public static float windAngle(float time) { return (float) (2 * Math.PI) * time / WIND_TURN + 0.6f; }
    /** How much the wind is behind a ship here: 1 = right behind, -1 = right in its face. */
    public static float tail(Track t, float s, float time) { return (float) Math.cos(windAngle(time) - t.pose(s, 0)[3]); }
    /** How much it blows across: 1 = pushes hard to the ship's left, -1 = to its right. */
    public static float side(Track t, float s, float time) { return (float) Math.sin(windAngle(time) - t.pose(s, 0)[3]); }
    /** The top speed the wind leaves (1 = normal). */
    public static float speed(int sun, Track t, float s, float time) { return sun == WIND ? 1f + WIND_SPEED * tail(t, s, time) : 1f; }

    /** The beat of the Sun that pushes (Cobre's hard gusts, Albor's twins); 0 = this Sun has none. */
    public static float beat(int sun) { return sun == WIND ? BLOW_EVERY : sun == TWINS ? TWIN_EVERY : 0f; }
    /** Seconds until the next push. */
    public static float untilPush(int sun, float time) { float b = beat(sun); return b == 0 ? 99f : b - (time % b); }
    /** Which push this is (0, 1, 2...): it changes at the moment of the push. */
    public static int push(int sun, float time) { float b = beat(sun); return b == 0 ? 0 : (int) Math.floor(time / b); }
    /** Albor: the side the twins pull to at push number n (+1 = the ship's left). */
    public static int twinDir(int n) { return n % 2 == 0 ? 1 : -1; }
    /** The way the next push goes for a ship here: +1 left, -1 right, 0 = none (Cobre: the wind is not across). */
    public static int nextDir(int sun, Track t, float s, float time) {
        if (sun == TWINS) return twinDir(push(sun, time) + 1);
        if (sun == WIND) { float d = side(t, s, time); return Math.abs(d) < SIDE_MIN ? 0 : d > 0 ? 1 : -1; }
        return 0;
    }
    /** The engine's heat after dt seconds on a speed step (4 = warp). */
    public static float heat(float h, int step, float dt) {
        return Math.max(0f, Math.min(1f, h + (step >= 3 ? dt / HEAT_FULL : step == 2 ? -dt / COOL_2 : -dt / COOL_1)));
    }
}
