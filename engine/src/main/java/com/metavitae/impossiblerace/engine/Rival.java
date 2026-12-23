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

    public String name; public final float[] color; public final int ship;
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
    /** Brasa: this ship's engine heat, how long it is down after overheating, and whether its pilot is cooling it. */
    public float heat, overT; boolean cool;
    /** A push from a ramp taken on its own step. */
    public float boostT; boolean cleanRamp;
    /** Home Suns of the roster, in order: Kessa Cian, Bram Cobre, Ilse Albor, Tavo Umbra, Mira Brasa (the player is from Auren). */
    public static final int[] HOME_SUN = {3, 1, 4, 5, 2};
    public float hull() { return dmg[0] + dmg[1] + dmg[2] + dmg[3]; }
    /** The ammo it carries (a slick shot or a rocket), or null. */
    public Item held;
    // decisions it has made (once per ramp / corner, so it doesn't change its mind every frame)
    Track.Segment plannedRamp; int plannedStep; float boldUntil; float fireWait = 3f;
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
    public boolean human; public int humanStep = 2; boolean humanFire;
    /** A friend's ship racing together: their own Engine and Steering parts from their own Grand Prix (founder's pick, Nov 15: each phone keeps its own season). */
    public float humanSpeedX = 1f, humanSteerX = 1f;
    /** ...and their own Weapons (shot and rocket speed) and Shield (how long it lasts) parts (Nov 16). */
    public float humanWeaponX = 1f, humanShieldX = 1f;
    /** Bought parts to show on the ship (engine, steering, weapons, shield, 0..3): the computer's own, and a friend's. Only for the eyes. */
    public final int[] kit = new int[4], friendKit = new int[4];
    public int[] look() { return human ? friendKit : kit; }
    /** A friend's shield up (seconds left); guardT: a meteor it just took, so the same pass can't hit again. */
    public float shieldT, guardT;

    public boolean finished() { return finishTime >= 0; }
    public boolean active() { return !out; }
    public boolean airborne(Track t) { return falling > 0 || t.segmentAt(s).air(); }
    /** How far it has come in the race (laps x lap length + distance this lap). */
    public float progress(Track t) { return lapsDone * t.length() + s; }
}
