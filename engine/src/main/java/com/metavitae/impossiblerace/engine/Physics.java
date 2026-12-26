package com.metavitae.impossiblerace.engine;

/** All the feel numbers in one place (board units: the board's side = 1). */
public final class Physics {
    private Physics() {}
    /** The three speed steps (gas and brake taps move between them; the ship keeps its step). */
    public static final float[] STEP_V = {0.17f, 0.26f, 0.34f};
    /** Warp, from a pickup only: the fourth level, above step 3. */
    public static final float WARP_V = 0.46f;
    public static final float V_MAX = WARP_V;
    public static final float ACC = 0.38f;        // how fast the ship reaches a higher step
    public static final float BRAKE = 0.9f;       // how fast it drops to a lower step
    public static final float LAT_ACC = 0.75f / Track.GROW;    // how hard a corner can be taken (corners grew with the track: each is still taken at the speed it always was)
    public static final float LANE_SPEED = 0.95f; // sideways speed of a lane change (0.60 on the narrow lanes)
    /** A steering tap that comes while the ship can't steer (in the air, spinning) waits this long, then is dropped. */
    public static final float STEER_WAIT = 0.85f;
    /** Ramps: how far below / above the step's own speed still counts as the right speed. */
    public static final float RAMP_LOW = 0.025f, RAMP_HIGH = 0.025f;
    /** A ramp always lands (founder, Dec 23: too many things to watch). Taken on its own step it gives a push for a moment. */
    public static final float BOOST_T = 1.2f, BOOST_X = 1.18f;
    /** A Moon pass is stricter: how far below / above the step's speed still makes the orbit. */
    public static final float MOON_LOW = 0.02f, MOON_HIGH = 0.04f;
    /** Nothing lies on the last stretch before a Moon pass (from where a fallen ship is put back to the launch). */
    public static final float MOON_CLEAN = 0.90f;
    /** Damage by part (rival races only): how much a fully broken part costs (engine top speed, steering, weapons, shield). */
    public static final float DMG_EFFECT = 0.30f;
    /** A ship is out when its four parts add up to this much damage (out of 4). */
    public static final float DMG_OUT = 2.4f;
    /** Crossing the start line repairs this share of every part's damage. */
    public static final float REPAIR = 0.35f;
    /** How far before a ramp the game starts asking for its step (the RAMP sign). After a fall the ship comes back behind this. */
    public static final float RAMP_ASK = 0.60f;
    /** Falling off a ramp: how fast the ship drops (board units/s^2) and how long until it is put back. */
    public static final float FALL_G = 1.4f, FALL_T = 1.5f;

    /** Hills: how fast a ship falls back to the road after a top (track units/s^2, times the planet's pull squared). */
    public static final float HILL_G = 0.17f;
    /** Hills: how much a climb slows a ship and a descent speeds it up (times the slope and the planet's pull), and the most of each. */
    public static final float HILL_X = 0.45f, HILL_UP = 0.70f, HILL_DOWN = 1.22f;
    /** Hills: how hard a top throws a ship up, from this speed on (step 1 stays on the road) and no harder than at the second speed. */
    public static final float HILL_KICK = 0.35f, KICK_FROM = 0.20f, KICK_MAX = 0.38f;
    /** Coming down on a ship (founder's pick, Dec 26): under this height it touches, this far along the road; the one below spins, the one above bounces on. */
    public static final float STOMP_H = 0.020f, STOMP_DS = 0.055f, STOMP_SPIN = 0.7f, BOUNCE_T = 0.6f, BOUNCE_H = 0.022f;
    /** Taking off this close behind a ship in the same lane, the flight glides onto it: at most this much faster, down this far behind it (so a lane change made in the air still saves it). */
    public static final float GLIDE_REACH = 0.16f, GLIDE_X = 1.4f, GLIDE_GAP = 0.035f;
    /** Hills: from this height over the road a ship is flying (no steering, nothing on the road touches it); a rocket this high passes over ships. */
    public static final float LIFTED = 0.006f, SHOT_OVER = 0.040f;

    public static final float WARP_T = 2.0f;
    public static final float SHIELD_T = 8f, GRIP_T = 6f, GRIP_X = 1.6f;
    /** The hourglass in a race with rivals: how long time runs slow for them, and how slow. */
    public static final float SLOW_TIME_T = 5f, SLOW_TIME_X = 0.65f;
    public static final float SLOW_GHOST_T = 2.5f, SLOW_GHOST_RATE = 0.6f;
    public static final float SLICK_T = 1.6f, GLUE_T = 1.8f, GLUE_X = 0.55f, ICE_T = 1.2f;
    public static final float SPIN_T = 1.0f;
    /** Spinning out of a corner stops the ship, for this long (founder, Dec 25: a ship at full speed that never steered won 8 races of 30; now 1). Every ship pays it. */
    public static final float CORNER_SPIN_T = 3.0f;
    public static final float GHOST_HIT_DELAY = 1.2f;

    public static final float SHOT_SPEED = 0.30f, SHOT_FRICTION = 0.20f, SHOT_STOP = 0.03f;
    /** How many times a thrown rock bounces off the side rails before it breaks apart (founder, Dec 25). */
    public static final int ROCK_BOUNCES = 3;
    public static final float ROCKET_SPEED = 0.55f, ROCKET_RANGE = 1.1f;
    /** How far a rocket's blast reaches: the lanes next to it, not two lanes away. Those ships take half of a direct hit. */
    /** Rivals aim for this long before a shot ahead (1.2 s on the phone), so the ship they aim at can get out of the way. */
    public static final float LOCK_T = 2.5f;
    /** After a shot at the player (or a pool dropped for them) nobody aims at them for this long; less towards the season's end. */
    public static final float QUIET_T = 9f;
    /** How long a pilot goes after whoever hit them. */
    public static final float GRUDGE_T = 25f;
    public static final float SPLASH = Track.LANE_W * 1.5f;
    public static final float HIT_DS = 0.024f, HIT_DOFF = 0.040f;   // (across: about half a ship and half a box, less than a lane)
    public static final int MAX_PLAYER_HAZARDS = 8;
    /** Meteorites crossing the track: how often one comes, how long it takes to fly across, how far out it starts. */
    public static final float METEOR_PERIOD = 2.8f, METEOR_CROSS_T = 1.6f, METEOR_START = 0.45f;
    /** How fast corner skid builds up (lower = more forgiving) and when the warning sounds. */
    public static final float SKID_RATE = 3.6f / Track.GROW, SKID_WARN = 0.45f;
}
