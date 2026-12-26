package com.metavitae.impossiblerace.engine;

/**
 * A computer rival: a pilot with a name, a team colour, its own ship and a few strengths of its own.
 * It races by the same rules as the player (speed steps, corners, ramps with a speed window, lanes),
 * but makes human mistakes now and then, so a good player can always win.
 */
public final class Rival {
    /** The four pilots of the Grand Prix: name, team colour (r, g, b), ship shape 0..3, and how they differ. */
    public static final Rival[] ROSTER_TEMPLATE = {
        //                 name            colour                       ship top    corner  skill  aggression
        new Rival("Kessa Vane",   new float[]{0.20f, 0.85f, 0.95f}, 0, 0.97f, 1.03f, 0.88f, 0.35f), // smooth in corners
        new Rival("Bram Okoro",   new float[]{1.00f, 0.62f, 0.15f}, 1, 1.00f, 0.94f, 0.82f, 0.55f), // fast on straights, wide in corners
        new Rival("Ilse Maru",    new float[]{0.62f, 0.45f, 1.00f}, 2, 0.96f, 0.99f, 0.92f, 0.20f), // steady, rarely wrong
        new Rival("Tavo Rennick", new float[]{0.55f, 0.95f, 0.30f}, 3, 0.98f, 0.97f, 0.78f, 0.80f), // takes risks, fires a lot
        new Rival("Mira Doshan",  new float[]{0.88f, 0.90f, 1.00f}, 4, 0.99f, 1.00f, 0.85f, 0.45f), // all-rounder, brakes late (silver: red was too close to the player pink)
    };

    public String name; public float[] color; public int ship;
    // ---------- the six ships and their twelve pilots (founder, Dec 24: any of them can be the player's) ----------
    /** By ship: 0 Daybreak (Auren), 1 Icicle (Cian), 2 Anvil (Cobre), 3 Twinspark (Albor), 4 Nightjar (Umbra), 5 Salamandra (Brasa). */
    private static final float[] PINK = {1.0f, 0.32f, 0.62f};
    private static final String[] FIRST = {"Nica Aurel", "Kessa Vane", "Bram Okoro", "Ilse Maru", "Tavo Rennick", "Mira Doshan"};
    private static final String[] SECOND = {"Leo Aurel", "Ren Halvar", "Zuri Tamm", "Lio Serrat", "Vex Moray", "Idris Kohl"};
    public static float[] colorOf(int who) { return who == 0 ? PINK : ROSTER_TEMPLATE[who - 1].color; }
    public static int sunOf(int who) { return who == 0 ? 0 : HOME_SUN[who - 1]; }
    public static String pilot(int who, boolean second) { return (second ? SECOND : FIRST)[who]; }
    /** Which ship stands in a rival's place when the player flies ship `me`: the player's old ship takes the place of the one they took. */
    public static int swap(int me, int who) { return who == me ? 0 : who == 0 ? me : who; }
    /** The ship this rival flies, 0..5. */
    public int who() { return ship + 1; }
    /** Put this rival in ship `who` (its look and home Sun; the driving stays its own). */
    public void become(int who) { ship = who - 1; color = colorOf(who); homeSun = sunOf(who); }
    /** Top speed (never above the player's ship, 1) and corner grip, near 1. Skill = chance of getting a ramp or a corner right. */
    public final float topX, cornerX, skill, aggression;

    // where it is
    public float s, v, off, drop; public int lane = 1, step = 1, lapsDone;
    public float spinT, slowT, skid, fallT, finishTime = -1, catchUp;
    public int falling; Track.Segment fallRamp;
    /** Damage by part: engine, steering, weapons, shield (0 = fine, 1 = broken). Out = eliminated. */
    public final float[] dmg = new float[4]; public boolean out;
    /** The Sun this pilot comes from (founder: each is perfected for its own Sun): faster there. -1 = none. */
    public int homeSun = -1;
    /** A push from a ramp taken on its own step. */
    public float boostT; boolean cleanRamp;
    /** Home Suns of the roster, in order: Kessa Cian, Bram Cobre, Ilse Albor, Tavo Umbra, Mira Brasa (the player is from Auren). */
    public static final int[] HOME_SUN = {3, 1, 4, 5, 2};
    public float hull() { return dmg[0] + dmg[1] + dmg[2] + dmg[3]; }
    /** The ammo it carries (a slick shot or a rocket), or null. */
    public Item held;
    // decisions it has made (once per ramp / corner, so it doesn't change its mind every frame)
    Track.Segment plannedRamp; int plannedStep; float boldUntil; float fireWait = 3f;
    /** Being aimed at: 0 no, up to 1 = the shot can come any moment; and by which rival. */
    public float lockT; public int lockBy = -1;
    /** Clean leaps and rockets round a bend this race, as the player's (Race.leaps, Race.bends): a friend's phone pays its own bonuses from these. */
    public int leaps, bends;
    /** The ship it aims at / is after (-1 = the player, a rival's index, NOBODY), and for how long. */
    static final int NOBODY = -9; int aimAt = NOBODY, grudge = NOBODY; float aimT, grudgeT;
    java.util.Random rnd;

    Rival(String name, float[] color, int ship, float topX, float cornerX, float skill, float aggression) {
        this.name = name; this.color = color; this.ship = ship; this.topX = topX; this.cornerX = cornerX; this.skill = skill; this.aggression = aggression;
    }
    Rival copy(long seed) {
        Rival r = new Rival(name, color, ship, topX, cornerX, skill, aggression);
        r.rnd = new java.util.Random(seed); return r;
    }

    /**
     * Racing together (two phones): a friend on another phone flies this ship. Their taps set its speed step and lane
     * and fire its ammo; the same rules as everyone (corners, ramps' speed windows, hits). No catch-up help.
     */
    /** A real friend's ship (or the host's), on any phone: their own name, no character's face. */
    public boolean friend;
    /** Which of the ship's two pilots flies it: false = the first, true = the second (each player chooses one, founder, Dec 24). */
    public boolean second;
    public boolean human; public int humanStep = 2; boolean humanFire;
    /** A friend's ship racing together: their own Engine and Steering parts from their own Grand Prix (founder's pick, Nov 15: each phone keeps its own season). */
    public float humanSpeedX = 1f, humanSteerX = 1f;
    /** ...and their own Weapons (shot and rocket speed) and Shield (how long it lasts) parts (Nov 16). */
    public float humanWeaponX = 1f, humanShieldX = 1f;
    /** Parts a computer pilot bought in the Grand Prix (Shop): engine, steering, weapons, as the player's own. All 0 outside it. */
    public final int[] parts = new int[4];
    float partX(int i) { return 1f + Race.PART_STEP[i] * parts[i]; }
    /** Bought parts to show on the ship (engine, steering, weapons, shield, 0..3): the computer's own, and a friend's. Only for the eyes. */
    public final int[] kit = new int[4], friendKit = new int[4];
    public int[] look() { return human ? friendKit : kit; }
    /** A friend's shield up (seconds left); guardT: a meteor it just took, so the same pass can't hit again. */
    public float shieldT, guardT;

    public boolean finished() { return finishTime >= 0; }
    public boolean active() { return !out; }
    public boolean airborne(Track t) { return falling > 0 || bounceT > 0 || t.segmentAt(s).air() || flight.lift(t, s, v, pull) > Physics.LIFTED; }
    public final Track.Flight flight = new Track.Flight();
    /** Bouncing off a ship it came down on: seconds left. */
    public float bounceT; Object dodged;
    /** For drawing, as Race.low(). */
    public float low(Track t) { return falling > 0 ? drop : drop - flight.lift(t, s, v, pull); }
    /** The planet's pull (set by the race): how far it flies off a hill. */
    float pull = 1f;
    /** How far it has come in the race (laps x lap length + distance this lap). */
    public float progress(Track t) { return lapsDone * t.length() + s; }
}
